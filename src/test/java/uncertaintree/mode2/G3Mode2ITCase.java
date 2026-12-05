package uncertaintree.mode2;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * G3 (NIER Sec. 6.2), Mode-2 half: Mode 2 on the width scenarios of -Dmode2.g3, each
 * compared point by point with G3Mode1Test's baseline (Mode2EngineITCase#run). Writes
 * target/g3-summary.json: states and time of Mode 1, executions, solver queries and time of
 * Mode 2, number of regions.
 */
@EnabledIfSystemProperty(named = "mode2.g3", matches = ".+")
public class G3Mode2ITCase {
    @Test
    @SuppressWarnings("unchecked")
    void widths() throws Exception {
        ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
        Scenarios.registerPackages();
        List<Map<String, Object>> rows = new ArrayList<>();
        int reps = Integer.getInteger("mode2.g3.reps", 1);
        for (int rep = 1; rep <= reps; rep++) {
            for (String s : Scenarios.g3Scenarios()) {
                long cpu0 = Mode1BaselineTest.processCpuNanos();
                Mode2Result r = Mode2EngineITCase.run(s);
                long cpu = (Mode1BaselineTest.processCpuNanos() - cpu0) / 1_000_000;
                Map<String, Object> m1 = json.readValue(Scenarios.baselineFile(s).toFile(), Map.class);
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("scenario", s);
                row.put("repetition", rep);
                row.put("mode1States", m1.get("states"));
                row.put("mode1Millis", m1.get("millis"));
                row.put("mode1CpuMillis", m1.get("cpuMillis"));
                row.put("mode2Executions", r.stats.concreteExecutions);
                row.put("mode2SolverQueries", r.stats.solverQueries);
                row.put("mode2SolverMillis", r.stats.solverMillis);
                row.put("mode2Millis", r.stats.totalMillis);
                row.put("mode2CpuMillis", cpu);
                row.put("mode2PhaseMillis", r.stats.phaseMillis);
                row.put("regions", r.regions.size());
                row.put("approximateRegions", r.regions.stream().filter(g -> g.approximate).count());
                row.put("perConstraintChecks", ((Number) m1.get("states")).longValue()
                        * (r.regions.isEmpty() ? 0 : r.regions.get(0).verdicts.size()));
                row.put("divergences", r.stats.divergences);
                row.put("solverUnknowns", r.stats.solverUnknowns);
                row.put("coverageGaps", r.stats.coverageGaps);
                rows.add(row);
                System.out.println("[g3] " + row);
                json.writeValue(Path.of("target", "g3-summary.json").toFile(), rows);
            }
        }
    }
}
