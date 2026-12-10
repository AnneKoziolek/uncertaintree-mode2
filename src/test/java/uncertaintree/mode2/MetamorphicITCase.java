package uncertaintree.mode2;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Layer C of docs/mode2-test-plan.md (stack repository): metamorphic relations between Mode-2 runs.
 * This test only produces the runs: base analyses and follow-up analyses on transformed inputs,
 * each written as JSON with a manifest entry. The relations are checked outside this repository
 * (experiments/ecmfa2027/tools/metamorphic.py), with no code of the engine.
 *
 * Relations produced (ids as in the plan): MR1 negated constraints, MR2 equivalent rewrites,
 * MR3 constraints one at a time, MR4 restricted domains, MR5 resolution by an incoming change,
 * MR8 permuted annotations, MR9 another first representative, MR10 another starting point (a
 * snapshot propagated to another diameter, same absolute domain). MR6 and MR7 use existing runs,
 * MR11 is skipped (Anne, 2026-12-10), MR12 is SmtEncodingBenchTest.
 *
 * -Dmode2.mr=MR1,MR4 selects relations (default all), -Dmode2.mr.out the output folder.
 * Skipped unless -Dmode2.mr is set.
 */
public class MetamorphicITCase {
    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private static final String DISC = "http://vitruv.tools/brakesystem/model::BrakeDisk::id3_front_brake_disc";
    private static int port = Integer.getInteger("mode2.solverPort", 9700);
    private static Path out;
    private static Set<String> selected;
    private static final List<Map<String, Object>> MANIFEST = new ArrayList<>();

    @BeforeAll
    static void setUp() throws Exception {
        Scenarios.registerPackages();
        String mr = System.getProperty("mode2.mr", "");
        Assumptions.assumeFalse(mr.isBlank(), "no -Dmode2.mr");
        selected = "all".equals(mr) ? Set.of("MR1", "MR2", "MR3", "MR4", "MR5", "MR8", "MR9", "MR10") : Set.of(mr.split(","));
        out = Path.of(System.getProperty("mode2.mr.out", "target/metamorphic")).toAbsolutePath();
        Files.createDirectories(out);
    }

    /** One analysis: a scenario, optionally with another OCL file, changes to the snapshot, incoming changes, a first input. */
    static final class Run {
        String id;
        String mr;
        String base;
        String scenario;
        Path ocl;
        Consumer<Path> tweak = p -> { };
        List<Mode2Engine.AttributeChange> incoming = List.of();
        Map<String, Number> firstInput;
        Map<String, Object> params = new LinkedHashMap<>();

        Run(String id, String mr, String base, String scenario) {
            this.id = id;
            this.mr = mr;
            this.base = base;
            this.scenario = scenario;
        }
    }

    static Mode2Result analyse(Run run) throws Exception {
        Path file = out.resolve(run.id + ".json");
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("id", run.id);
        entry.put("mr", run.mr);
        entry.put("base", run.base);
        entry.put("scenario", run.scenario);
        entry.put("params", run.params);
        entry.put("file", file.toString());
        Mode2Result r = null;
        long t0 = System.nanoTime();
        try {
            Mode2Engine.Config c = new Mode2Engine.Config();
            c.scenario = run.scenario;
            c.vsumState = Scenarios.prepare(run.scenario, "mr-" + run.id);
            run.tweak.accept(c.vsumState);
            c.cps = Scenarios.cps(run.scenario);
            c.rootTypes = Scenarios.rootTypes(run.scenario);
            c.oclFile = run.ocl != null ? run.ocl : Scenarios.oclFile(run.scenario);
            c.solverPort = port++;
            c.incomingChanges = new ArrayList<>(run.incoming);
            c.firstInput = run.firstInput;
            r = new Mode2Engine(c).analyze();
            JSON.writeValue(file.toFile(), r);
            entry.put("regions", r.regions.size());
            entry.put("executions", r.stats.concreteExecutions);
            entry.put("complete", r.stats.complete);
        } catch (Exception | Error e) {
            entry.put("error", e.getClass().getSimpleName() + ": " + e.getMessage());
            System.out.println("[metamorphic] " + run.id + " failed: " + e);
        }
        entry.put("millis", (System.nanoTime() - t0) / 1_000_000);
        synchronized (MANIFEST) {
            MANIFEST.add(entry);
            JSON.writeValue(out.resolve("manifest.json").toFile(), MANIFEST);
        }
        System.out.println("[metamorphic] " + run.id + " " + entry);
        return r;
    }

    // ------------------------------------------------------------------ OCL transformations

    /** The invariant blocks of an OCL file as (context line, name, body). */
    static List<String[]> blocks(Path ocl) throws Exception {
        List<String[]> out = new ArrayList<>();
        List<String> texts = Mode2Engine.invariants(ocl);
        for (int k = 0; k < texts.size(); k++) {
            String t = texts.get(k);
            int nl = t.indexOf('\n');
            String context = t.substring(0, nl).trim();
            Matcher m = Pattern.compile("\\binv\\s*(\\w*)\\s*:").matcher(t);
            if (!m.find()) {
                throw new IllegalStateException("no inv in " + t);
            }
            out.add(new String[] {context, OclPipeline.nameOf(t, k), t.substring(m.end()).trim()});
        }
        return out;
    }

    static Path write(String id, List<String[]> blocks) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (String[] b : blocks) {
            sb.append(b[0]).append("\ninv ").append(b[1]).append(":\n  ").append(b[2]).append("\n\n");
        }
        Path p = out.resolve(id + ".ocl");
        Files.writeString(p, sb.toString());
        return p;
    }

    // ------------------------------------------------------------------ relations

    static final List<String> BASES = List.of("CPS1", "CPS1C", "CPS3", "CPS4");

    @Test
    void relations() throws Exception {
        for (String b : BASES) {
            Run r = new Run("base-" + b, "base", null, b);
            analyse(r);
        }
        if (selected.contains("MR1")) {
            for (String b : List.of("CPS1", "CPS3", "CPS4")) {
                List<String[]> bl = blocks(Scenarios.oclFile(b));
                bl.replaceAll(x -> new String[] {x[0], x[1], "not (\n" + x[2] + "\n  )"});
                Run r = new Run("MR1-neg-" + b, "MR1", "base-" + b, b);
                r.ocl = write(r.id, bl);
                analyse(r);
            }
        }
        if (selected.contains("MR2")) {
            String vent = "self.diameterInMM >= 336 implies self.ventilated == false";
            Map<String, String> variants = new LinkedHashMap<>();
            variants.put("a", "not (self.diameterInMM >= 336) or self.ventilated == false");
            variants.put("b", "self.diameterInMM > 335 implies self.ventilated == false");
            variants.put("c", "self.ventilated == false or self.diameterInMM < 336");
            variants.put("d", "336 <= self.diameterInMM implies self.ventilated == false");
            for (Map.Entry<String, String> v : variants.entrySet()) {
                List<String[]> bl = blocks(Scenarios.oclFile("CPS1"));
                for (String[] x : bl) {
                    if (x[2].replaceAll("\\s+", " ").trim().equals(vent)) {
                        x[2] = v.getValue();
                    }
                }
                Run r = new Run("MR2-" + v.getKey() + "-CPS1", "MR2", "base-CPS1", "CPS1");
                r.params.put("rewrite", v.getValue());
                r.ocl = write(r.id, bl);
                analyse(r);
            }
            String cmp = "p.oclAsType(cad::Coordinate).x >= radius";
            Map<String, String> v3 = new LinkedHashMap<>();
            v3.put("a", "radius <= p.oclAsType(cad::Coordinate).x");
            v3.put("b", "not (p.oclAsType(cad::Coordinate).x < radius)");
            v3.put("c", "p.oclAsType(cad::Coordinate).x - radius >= 0");
            for (Map.Entry<String, String> v : v3.entrySet()) {
                List<String[]> bl = blocks(Scenarios.oclFile("CPS3"));
                for (String[] x : bl) {
                    x[2] = x[2].replace(cmp, v.getValue());
                }
                Run r = new Run("MR2-" + v.getKey() + "-CPS3", "MR2", "base-CPS3", "CPS3");
                r.params.put("rewrite", v.getValue());
                r.ocl = write(r.id, bl);
                analyse(r);
            }
        }
        if (selected.contains("MR3")) {
            for (String b : List.of("CPS1", "CPS4")) {
                List<String[]> bl = blocks(Scenarios.oclFile(b));
                for (String[] x : bl) {
                    Run r = new Run("MR3-" + x[1] + "-" + b, "MR3", "base-" + b, b);
                    r.params.put("constraint", x[1]);
                    r.ocl = write(r.id, List.<String[]>of(x));
                    analyse(r);
                }
            }
        }
        if (selected.contains("MR4")) { // offsets below/above the current value 330 (base: 5, 7) and 166 (base: 2, 3)
            for (String w : List.of("W-CPS1-2-3", "W-CPS1-0-0", "W-CPS1-5-0", "W-CPS1-0-7", "W-CPS1-1-1", "W-CPS1-0-1",
                    "W-CPS1C-2-3-0-1", "W-CPS1C-5-0-2-0", "W-CPS1C-0-7-1-3")) {
                Run r = new Run("MR4-" + w, "MR4", w.startsWith("W-CPS1C") ? "base-CPS1C" : "base-CPS1", w);
                analyse(r);
            }
        }
        if (selected.contains("MR5")) {
            for (int v : new int[] {325, 329, 330, 331, 333, 335, 336, 337}) {
                Run r = new Run("MR5-d" + v + "-CPS1", "MR5", "base-CPS1", "CPS1");
                r.incoming = List.of(new Mode2Engine.AttributeChange(DISC, "diameterInMM", String.valueOf(v)));
                r.params.put("BrakeDiscDiameterUncertainty_diameterInMM", v);
                analyse(r);
            }
        }
        if (selected.contains("MR8")) {
            for (String b : List.of("CPS1C", "CPS3")) {
                Run r = new Run("MR8-perm-" + b, "MR8", "base-" + b, b);
                r.tweak = MetamorphicITCase::reverseAnnotations;
                analyse(r);
            }
        }
        if (selected.contains("MR9")) {
            int k = 0;
            for (Map<String, Number> first : List.<Map<String, Number>>of(
                    Map.of("BrakeDiscDiameterUncertainty_diameterInMM", 325),
                    Map.of("BrakeDiscDiameterUncertainty_diameterInMM", 337),
                    Map.of("BrakeDiscDiameterUncertainty_diameterInMM", 333))) {
                Run r = new Run("MR9-first" + (k++) + "-CPS1", "MR9", "base-CPS1", "CPS1");
                r.firstInput = first;
                r.params.put("firstInput", first);
                analyse(r);
            }
            Run r = new Run("MR9-first0-CPS3", "MR9", "base-CPS3", "CPS3");
            r.firstInput = Map.of("BrakeDiscDiameterDiameterUncertainty_diameterInMM", 335,
                    "BrakeDiscCenteringDiameterDiameterUncertainty_centeringDiameterInMM", 164,
                    "BrakeCaliperBridgeElementPositionUncertainty_shift", 4.123456789);
            r.params.put("firstInput", r.firstInput);
            analyse(r);
            Run r4 = new Run("MR9-first0-CPS4", "MR9", "base-CPS4", "CPS4");
            r4.firstInput = Map.of("BrakeDiscDiameterUncertainty_diameterInMM", 326,
                    "BrakeCaliperBridgeElementContinousPositionUncertainty_x", 169.87654321);
            r4.params.put("firstInput", r4.firstInput);
            analyse(r4);
        }
        if (selected.contains("MR10")) { // same absolute domain [325, 337], another current value
            for (String s : List.of("W-CPS1-8-4+D333", "W-CPS1-2-10+D327", "W-CPS1-11-1+D336", "W-CPS1-0-12+D325")) {
                Run r = new Run("MR10-" + s.replace('+', '_'), "MR10", "base-CPS1", s);
                analyse(r);
            }
        }
    }

    /** MR8: the annotations of the scenario's uncertainty model in reverse order. */
    static void reverseAnnotations(Path vsumState) {
        try {
            Path f = vsumState.resolve("uncertainties.uncertainty");
            String xml = Files.readString(f);
            Matcher m = Pattern.compile("(?s)\\s*<uncertainties\\b.*?</uncertainties>").matcher(xml);
            List<String> parts = new ArrayList<>();
            int start = -1;
            int end = -1;
            while (m.find()) {
                if (start < 0) {
                    start = m.start();
                }
                end = m.end();
                parts.add(m.group());
            }
            if (parts.size() < 2) {
                throw new IllegalStateException("fewer than two annotations in " + f);
            }
            java.util.Collections.reverse(parts);
            Files.writeString(f, xml.substring(0, start) + String.join("", parts) + xml.substring(end));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
