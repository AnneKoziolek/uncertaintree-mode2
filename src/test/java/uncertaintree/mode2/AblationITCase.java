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
 * (an EMF touch, concept 3): engine option {@code touchNominal}, which needs the core of this branch
 * (installed into a separate local repository, see experiments/ecmfa2027/B/run.sh).</li>
 * <li>{@code -Dmode2.ablation=blackBoxEvaluator}: run with {@code -Dbranch.prefixes=mir/}, so the
 * OCL evaluator's branches are not recorded (concept 5). The Galette cache must be cleared when the
 * scope changes.</li>
 * <li>{@code -Dmode2.ablation=unscoped}: run with an empty {@code -Dbranch.prefixes=}, branches of
 * every class recorded (concept 7); one path only, size of the path condition and time.</li>
 * </ul>
 * Scenarios from {@code -Dmode2.ablation.scenarios} (default A,C). Writes target/ablation-&lt;name&gt;.json.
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
            if ("unscoped".equals(name)) {
                c.maxPaths = 1;
                c.extents = false;
            }
            // The sources are discovered only in analyze(), so the first input cannot be built here
            // (engine.sources() is still empty); the engine option starts at the nominal values.
            c.touchNominal = "nominalRepresentative".equals(name);
            Mode2Engine engine = new Mode2Engine(c);
            long t0 = System.nanoTime();
            Mode2Result r = engine.analyze();
            long millis = (System.nanoTime() - t0) / 1_000_000;
            JSON.writeValue(Path.of("target", "mode2-result-" + s + "-ablation-" + name + ".json").toFile(), r);

            Map<String, Object> baseline = JSON.readValue(Scenarios.baselineFile(s).toFile(), Map.class);
            List<Map<String, Object>> m1 = (List<Map<String, Object>>) baseline.get("rows");
            int noRegion = 0, severalRegions = 0, wrongGlobal = 0, wrongConstraint = 0, constraintChecks = 0;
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
                if (row.get("structure") instanceof Map<?, ?> st) { // existence decisions (CPS5, CPS8)
                    st.forEach((k, v) -> other.put(String.valueOf(k), v));
                }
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
                        if (!v.equals(e.getValue())) {
                            wrongConstraint++;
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
