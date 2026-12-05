package uncertaintree.mode2;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Ablations for the ECMFA 2027 evaluation (RQ4, experiments/ecmfa2027/B). Each run switches off one
 * consistency-specific mechanism and counts, against the Mode-1 baseline, how many states end up
 * in no region and how many global and per-constraint verdicts are wrong. Nothing is asserted.
 *
 * <ul>
 * <li>{@code -Dmode2.ablation=full}: the engine as is (reference row).</li>
 * <li>{@code -Dmode2.ablation=nominalRepresentative}: the first path runs at the nominal value
 * (an EMF touch, concept 3).</li>
 * <li>{@code -Dmode2.ablation=blackBoxEvaluator}: run with {@code -Dbranch.prefixes=mir/}, so the
 * OCL evaluator's branches are not recorded (concept 5). The Galette cache must be cleared when the
 * scope changes.</li>
 * <li>{@code -Dmode2.ablation=unscoped}: run with an empty {@code -Dbranch.prefixes=}, branches of
 * every class recorded (concept 7); one path only, size of the path condition and time.</li>
 * </ul>
 * Scenarios from {@code -Dmode2.ablation.scenarios} (default A,C); {@code -Dmode2.maxPaths} overrides the
 * engine's path limit. Writes target/ablation-&lt;name&gt;.json.
 */
@EnabledIfSystemProperty(named = "mode2.ablation", matches = ".+")
public class AblationITCase {
    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    @Test
    @SuppressWarnings("unchecked")
    void ablation() throws Exception {
        Scenarios.registerPackages();
        String name = System.getProperty("mode2.ablation");
        List<String> scenarios = List.of(System.getProperty("mode2.ablation.scenarios", "A,C").split(","));
        List<Map<String, Object>> rows = new java.util.ArrayList<>();
        for (String s : scenarios) {
            Mode2Engine.Config c = new Mode2Engine.Config();
            c.scenario = s + "-" + name;
            c.vsumState = Scenarios.prepare(s, "ablation-" + name);
            c.cps = Scenarios.cps();
            c.rootTypes = Scenarios.rootTypes(s);
            c.oclFile = Scenarios.oclFile(s);
            c.solverPort = Integer.getInteger("mode2.solverPort", 9411) + 40 + s.charAt(s.length() - 1) % 32;
            if (Integer.getInteger("mode2.maxPaths") != null) {
                c.maxPaths = Integer.getInteger("mode2.maxPaths");
            }
            if ("unscoped".equals(name)) {
                c.maxPaths = 1;
                c.extents = false;
            }
            Mode2Engine engine = new Mode2Engine(c);
            if ("nominalRepresentative".equals(name)) {
                c.firstInput = new LinkedHashMap<>();
                for (UncertaintySource src : engine.sources()) {
                    c.firstInput.put(src.label, src.nominalValue());
                }
            }
            long t0 = System.nanoTime();
            Mode2Result r = engine.analyze();
            long millis = (System.nanoTime() - t0) / 1_000_000;
            JSON.writeValue(Path.of("target", "mode2-result-" + s + "-ablation-" + name + ".json").toFile(), r);

            Map<String, Object> baseline = JSON.readValue(Scenarios.baselineFile(s).toFile(), Map.class);
            List<Map<String, Object>> m1 = (List<Map<String, Object>>) baseline.get("rows");
            int noRegion = 0, severalRegions = 0, wrongGlobal = 0, wrongConstraint = 0, constraintChecks = 0;
            Map<String, int[]> perConstraint = new java.util.TreeMap<>(); // checks, wrong
            // Mode-1 dimensions that are Mode-2 sources (values and, since the structural sources,
            // existence decisions and choices) map to the point; the rest stays nominal.
            // Mode-1 dimensions that are no Mode-2 source (string, Boolean, existence: kept nominal):
            // wrong verdicts per combination of their values (applicability, experiment C).
            Map<String, int[]> byOtherValues = new java.util.TreeMap<>();
            java.util.Set<String> sourceKeys = new java.util.HashSet<>();
            for (UncertaintySource src : engine.sources()) {
                sourceKeys.add(src.handle + "#" + src.attribute);
                src.members.forEach(m -> sourceKeys.add(m.handle + "#" + m.attribute));
            }
            for (Map<String, Object> row : m1) {
                Map<String, Object> values = (Map<String, Object>) row.get("values");
                Map<String, Object> other = new java.util.TreeMap<>();
                values.forEach((k, v) -> {
                    if (!sourceKeys.contains(k)) {
                        other.put(k, v);
                    }
                });
                int[] cnt = byOtherValues.computeIfAbsent(other.toString(), k -> new int[2]);
                cnt[0]++;
                Map<String, Number> point = new LinkedHashMap<>();
                for (UncertaintySource src : engine.sources()) {
                    Double v = src.valueIn(values);
                    point.put(src.label, v == null ? src.nominalValue() : src.real ? (Number) v : (Number) (int) Math.round(v));
                }
                List<Mode2Result.Region> covering = r.regions.stream()
                        .filter(g -> Boolean.TRUE.equals(g.contains(point))).toList();
                if (covering.isEmpty()) {
                    noRegion++;
                    continue;
                }
                if (covering.size() > 1) {
                    severalRegions++;
                }
                Mode2Result.Region g = covering.get(0);
                if (!row.get("consistent").equals(g.consistent)) {
                    wrongGlobal++;
                    cnt[1]++;
                }
                for (Map.Entry<String, Boolean> e : ((Map<String, Boolean>) row.get("constraints")).entrySet()) {
                    Boolean v = g.verdicts.get(e.getKey());
                    if (v != null) {
                        constraintChecks++;
                        int[] pc = perConstraint.computeIfAbsent(e.getKey(), k -> new int[2]);
                        pc[0]++;
                        if (!v.equals(e.getValue())) {
                            wrongConstraint++;
                            pc[1]++;
                        }
                    }
                }
            }
            int pcMax = r.regions.stream().mapToInt(g -> g.pathCondition == null ? 0 : g.pathCondition.size()).max().orElse(0);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("ablation", name);
            row.put("scenario", s);
            row.put("branchPrefixes", System.getProperty("galette.symbolic.branchPrefixes"));
            row.put("mode1States", m1.size());
            row.put("executions", r.stats.concreteExecutions);
            row.put("regions", r.regions.size());
            row.put("statesWithoutRegion", noRegion);
            row.put("statesInSeveralRegions", severalRegions);
            row.put("wrongGlobalVerdicts", wrongGlobal);
            row.put("wrongConstraintVerdicts", wrongConstraint);
            row.put("constraintChecks", constraintChecks);
            Map<String, String> byConstraint = new LinkedHashMap<>();
            perConstraint.forEach((k, v) -> byConstraint.put(k, v[0] + " checks, " + v[1] + " wrong"));
            row.put("byConstraint", byConstraint);
            row.put("sources", engine.sources().stream().map(UncertaintySource::toString).toList());
            row.put("maxPathConditionSize", pcMax);
            row.put("unsupported", r.unsupported);
            Map<String, String> other = new LinkedHashMap<>();
            byOtherValues.forEach((k, v) -> other.put(k, v[0] + " states, " + v[1] + " wrong global verdicts"));
            row.put("byNonSourceValues", other);
            row.put("nominalFixpointConfirmed", r.nominal.fixpointConfirmed);
            row.put("approximateRegions", r.regions.stream().filter(g -> g.approximate).count());
            row.put("divergences", r.stats.divergences);
            row.put("solverQueries", r.stats.solverQueries);
            row.put("solverUnknowns", r.stats.solverUnknowns);
            row.put("phaseMillis", r.stats.phaseMillis);
            row.put("millis", millis);
            rows.add(row);
            System.out.println("[ablation] " + row);
            JSON.writeValue(Path.of("target", "ablation-" + name + ".json").toFile(), rows);
        }
    }
}
