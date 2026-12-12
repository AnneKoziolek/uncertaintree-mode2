package uncertaintree.mode2;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Experiment J (docs/derived-uncertainty.md): incremental analysis of an incoming change.
 * -Dmode2.incremental=<scenario>:<step>[,...], e.g. CPS1:J1,CPS1:J2,CPS1+J1:J2. For each pair:
 * (1) stored: full analysis of the scenario with derived annotations (the state before the change);
 * (2) incremental: revalidation of the stored regions with the step's change, and the full
 *     exploration only if a region's path changed;
 * (3) full: today's analysis with the same change;
 * (4) both compared state by state with Mode 1 on the snapshot after the change
 *     (target/mode1-baseline-<scenario>+<step>.json, from G3Mode1Test with -Dmode2.g3=<scenario>+<step>).
 * Writes target/incremental-summary.json and the three results per pair.
 */
public class IncrementalITCase {
    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    @BeforeAll
    static void packages() {
        Scenarios.registerPackages();
    }

    private static Mode2Engine.Config config(String scenario, String suffix, int port) throws Exception {
        Mode2Engine.Config c = new Mode2Engine.Config();
        c.scenario = scenario;
        c.vsumState = Scenarios.prepare(scenario, suffix);
        c.cps = Scenarios.cps(scenario);
        c.rootTypes = Scenarios.rootTypes(scenario);
        c.oclFile = Scenarios.oclFile(scenario);
        c.solverPort = Integer.getInteger("mode2.solverPort", 9411) + port;
        return c;
    }

    @Test
    void incremental() throws Exception {
        String pairs = System.getProperty("mode2.incremental", "");
        Assumptions.assumeFalse(pairs.isBlank(), "set -Dmode2.incremental=<scenario>:<step>,...");
        List<Map<String, Object>> summary = new ArrayList<>();
        int port = 30;
        for (String pair : pairs.trim().split("\\s*,\\s*")) {
            String scenario = pair.substring(0, pair.lastIndexOf(':'));
            String step = pair.substring(pair.lastIndexOf(':') + 1);
            String after = scenario + "+" + step;
            List<Mode2Engine.AttributeChange> change = Scenarios.change(step);

            Mode2Engine.Config c0 = config(scenario, "inc-stored", port++);
            c0.derivedAnnotations = true;
            Mode2Result stored = new Mode2Engine(c0).analyze();
            JSON.writeValue(Path.of("target", "incremental-" + after + "-stored.json").toFile(), stored);

            Mode2Engine.Config c1 = config(scenario, "inc-revalidate", port++);
            c1.incomingChanges.addAll(change);
            c1.derivedAnnotations = true;
            long t = System.nanoTime();
            Mode2Result incremental = new Mode2Engine(c1).revalidate(stored);
            Mode2Result.Revalidation v = incremental.revalidation;
            boolean reused = v.reused;
            int incExecutions = v.executions;
            int incQueries = 0;
            if (!reused) { // fall back to the full exploration
                Mode2Engine.Config c1b = config(scenario, "inc-fallback", port++);
                c1b.incomingChanges.addAll(change);
                c1b.derivedAnnotations = true;
                incremental = new Mode2Engine(c1b).analyze();
                incremental.revalidation = v;
                incExecutions += incremental.stats.concreteExecutions;
                incQueries = incremental.stats.solverQueries;
            }
            long incMillis = (System.nanoTime() - t) / 1_000_000;
            JSON.writeValue(Path.of("target", "incremental-" + after + "-incremental.json").toFile(), incremental);

            Mode2Engine.Config c2 = config(scenario, "inc-full", port++);
            c2.incomingChanges.addAll(change);
            t = System.nanoTime();
            Mode2Engine fullEngine = new Mode2Engine(c2);
            Mode2Result full = fullEngine.analyze();
            long fullMillis = (System.nanoTime() - t) / 1_000_000;
            JSON.writeValue(Path.of("target", "incremental-" + after + "-full.json").toFile(), full);

            Path baselineFile = Scenarios.baselineFile(after);
            Assertions.assertTrue(Files.exists(baselineFile), "Mode-1 baseline missing: " + baselineFile);
            Map<String, Object> baseline = JSON.readValue(baselineFile.toFile(), Map.class);
            List<UncertaintySource> sources = fullEngine.sources();
            Assertions.assertFalse(sources.isEmpty(), "sources discovered");
            int[] inc = agreement(incremental, baseline, sources);
            int[] ful = agreement(full, baseline, sources);

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("scenario", scenario);
            row.put("step", step);
            row.put("mode1States", baseline.get("states"));
            row.put("mode1Millis", baseline.get("millis"));
            row.put("storedRegions", stored.regions.size());
            row.put("reused", reused);
            row.put("reason", v.reason);
            row.put("regionsWithNewVerdicts", v.regionsWithNewVerdicts);
            row.put("incrementalRegions", incremental.regions.size());
            row.put("incrementalExecutions", incExecutions);
            row.put("incrementalSolverQueries", incQueries);
            row.put("incrementalMillis", incMillis);
            row.put("incrementalStatesAgreeing", inc[0]);
            row.put("incrementalStatesDisagreeing", inc[1]);
            row.put("fullRegions", full.regions.size());
            row.put("fullExecutions", full.stats.concreteExecutions);
            row.put("fullSolverQueries", full.stats.solverQueries);
            row.put("fullMillis", fullMillis);
            row.put("fullStatesAgreeing", ful[0]);
            row.put("fullStatesDisagreeing", ful[1]);
            summary.add(row);
            System.out.println("[incremental] " + row);
            JSON.writeValue(Path.of("target", "incremental-summary.json").toFile(), summary);
        }
        for (Map<String, Object> row : summary) {
            Assertions.assertEquals(0, row.get("fullStatesDisagreeing"), "full analysis against Mode 1: " + row);
            Assertions.assertEquals(0, row.get("incrementalStatesDisagreeing"), "incremental analysis against Mode 1: " + row);
        }
    }

    /** Region.contains, and for a region that is a box without the nominal point: in the box and not that point. */
    private static boolean inside(Mode2Result.Region g, Map<String, Number> point, List<UncertaintySource> sources) {
        Boolean c = g.contains(point);
        if (c != null || !g.excludesNominal) {
            return Boolean.TRUE.equals(c);
        }
        boolean nominal = true;
        for (UncertaintySource s : sources) {
            int[] iv = g.intervals.get(s.label);
            int x = point.get(s.label).intValue();
            if (s.real || iv == null || x < iv[0] || x > iv[1]) {
                return false;
            }
            nominal &= x == s.nominal;
        }
        return !nominal;
    }

    /** States of Mode 1 whose verdicts equal (0) or differ from (1) those of the one box region that contains them. */
    @SuppressWarnings("unchecked")
    private static int[] agreement(Mode2Result r, Map<String, Object> baseline, List<UncertaintySource> sources) {
        int[] n = new int[2];
        for (Map<String, Object> row : (List<Map<String, Object>>) baseline.get("rows")) {
            Map<String, Object> values = (Map<String, Object>) row.get("values");
            Map<String, Number> point = Mode1Rows.point(sources, values);
            List<Mode2Result.Region> covering = r.regions.stream().filter(g -> inside(g, point, sources)).toList();
            boolean ok = covering.size() == 1 && row.get("consistent").equals(covering.get(0).consistent);
            if (ok) {
                for (Map.Entry<String, Boolean> e : ((Map<String, Boolean>) row.get("constraints")).entrySet()) {
                    Boolean mine = covering.get(0).verdicts.get(e.getKey());
                    ok &= mine == null || mine.equals(e.getValue());
                }
            }
            n[ok ? 0 : 1]++;
        }
        return n;
    }
}
