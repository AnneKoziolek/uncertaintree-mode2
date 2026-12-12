package uncertaintree.mode2.synthetic;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import uncertaintree.mode2.Mode2Analysis;
import uncertaintree.mode2.Mode2Result;
import uncertaintree.mode2.Mode2Solver;
import uncertaintree.mode2.synthetic.prog.Prog;

/**
 * Layer D of docs/mode2-test-plan.md (stack repository): generated CPRs and constraints, Mode 2
 * against an exhaustive oracle on a small integer domain. Property: at every point of the
 * domain, the verdicts of the region Mode 2 assigns equal the concrete verdicts, unless the
 * result says it may be wrong there (incomplete, a divergence, an approximate region, an
 * undecided or unexplored point). A violation is shrunk to a small program.
 *
 * <p>Run (in the instrumented JVM; the interpreter's package must be in the recording scope):
 * {@code -Dit.test=GeneratedProgramsITCase -Dbranch.prefixes=...,uncertaintree/mode2/synthetic/prog/}
 * with -Dmode2.d.seed, -Dmode2.d.count, -Dmode2.d.out, -Dmode2.d.only (comma-separated construct
 * names), -Dmode2.d.shrink=false.
 */
class GeneratedProgramsITCase {

    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    static final SyntheticBackend.Domain D0 = new SyntheticBackend.Domain(0, 7, 3);
    static final SyntheticBackend.Domain D1 = new SyntheticBackend.Domain(-3, 4, 0);
    static final double R0 = 1.5;
    static final String L0 = "u0_x0";
    static final String L1 = "u1_x1";

    private Mode2Solver solver;

    /** Outcome of one program. */
    static final class Outcome {
        public String program;
        public String error;
        public int regions;
        public int points;
        public int agree;
        /** Mismatch where the result flags it may be wrong (or the point is undecided/unexplored). */
        public int flagged;
        public int unsound;
        public int uncovered;
        public int extentMismatch;
        public boolean nominalAgrees = true;
        public boolean complete;
        public int divergences;
        public int unknowns;
        public int approximateRegions;
        public long millis;
        public List<String> examples = new ArrayList<>();

        boolean violation() {
            return error != null || unsound > 0 || uncovered > 0 || !nominalAgrees || extentMismatch > 0;
        }

        String kind() {
            if (error != null) {
                return "error:" + error.split("[:\n]")[0];
            }
            return (unsound > 0 ? "unsound " : "") + (uncovered > 0 ? "uncovered " : "")
                    + (!nominalAgrees ? "nominal " : "") + (extentMismatch > 0 ? "extent" : "");
        }
    }

    @Test
    void generatedPrograms() throws Exception {
        long seed = Long.getLong("mode2.d.seed", 1);
        int count = Integer.getInteger("mode2.d.count", 20);
        boolean shrink = !"false".equals(System.getProperty("mode2.d.shrink"));
        String onlyProp = System.getProperty("mode2.d.only", "");
        Set<String> only = onlyProp.isBlank() ? null : new LinkedHashSet<>(Arrays.asList(onlyProp.split(",")));
        Path out = Path.of(System.getProperty("mode2.d.out", "target/generated")).toAbsolutePath();
        Files.createDirectories(out);
        System.setProperty("mode2.checkTimeoutMs", System.getProperty("mode2.d.timeoutMs", "5000"));
        solver = new Mode2Solver(Integer.getInteger("mode2.d.port", 9810));
        List<Map<String, Object>> summary = new ArrayList<>();
        try {
            for (int n = 0; n < count; n++) {
                long s = seed * 100_000 + n;
                Prog p = new Gen(s, only).program();
                Outcome o = check(p);
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("seed", s);
                row.put("outcome", o);
                System.out.println("[gen] " + s + " regions=" + o.regions + " agree=" + o.agree + " flagged="
                        + o.flagged + " unsound=" + o.unsound + " uncovered=" + o.uncovered + " complete="
                        + o.complete + " " + o.millis + " ms" + (o.violation() ? " VIOLATION " + o.kind() : ""));
                if (o.violation() && shrink) {
                    Prog small = shrink(p, o.kind());
                    Outcome so = check(small);
                    row.put("shrunk", so);
                    System.out.println("[gen] shrunk to:\n" + small);
                }
                summary.add(row);
                JSON.writeValue(out.resolve("summary-" + seed + ".json").toFile(), summary);
            }
        } finally {
            solver.close();
        }
    }

    private Prog shrink(Prog p, String kind) {
        Prog best = p;
        int budget = Integer.getInteger("mode2.d.shrinkBudget", 80);
        boolean progress = true;
        while (progress && budget > 0) {
            progress = false;
            for (Prog q : Gen.shrinks(best)) {
                if (budget-- <= 0) {
                    break;
                }
                Outcome o = check(q);
                if (o.violation() && o.kind().equals(kind)) {
                    best = q;
                    progress = true;
                    break;
                }
            }
        }
        return best;
    }

    Outcome check(Prog p) {
        Outcome o = new Outcome();
        o.program = p.toString();
        long t0 = System.nanoTime();
        try {
            SyntheticBackend backend = new SyntheticBackend(p, D0, D1, R0);
            Mode2Analysis.Options opt = new Mode2Analysis.Options();
            opt.scenario = "generated";
            opt.solver = solver;
            List<int[]> grid = new ArrayList<>();
            for (int a = D0.lo; a <= D0.hi; a++) {
                for (int b = D1.lo; b <= D1.hi; b++) {
                    grid.add(new int[] {a, b});
                    Map<String, Number> pt = new LinkedHashMap<>();
                    pt.put(L0, a);
                    pt.put(L1, b);
                    opt.points.add(pt);
                }
            }
            Mode2Result r;
            try {
                r = new Mode2Analysis(backend, opt).analyze();
            } finally {
                solver.endAnalysis();
            }
            o.regions = r.regions.size();
            o.complete = r.stats.complete;
            o.divergences = r.stats.divergences;
            o.unknowns = r.stats.solverUnknowns;
            boolean resultFlag = !r.stats.complete || r.stats.divergences > 0 || !r.evaluationErrors.isEmpty();
            for (Mode2Result.Region g : r.regions) {
                o.approximateRegions += g.approximate ? 1 : 0;
            }
            Map<String, Boolean> nominalOracle = backend.concrete(D0.nominal, D1.nominal);
            if (!r.nominal.verdicts.isEmpty() && !r.nominal.verdicts.equals(nominalOracle)) {
                o.nominalAgrees = false;
                o.examples.add("nominal: mode2 " + r.nominal.verdicts + " oracle " + nominalOracle);
            }
            for (int k = 0; k < grid.size(); k++) {
                int[] g = grid.get(k);
                o.points++;
                Mode2Result.PointRegion pr = r.points.get(k);
                if (!pr.ignored.isEmpty()) {
                    throw new IllegalStateException("labels not sources: " + pr.ignored);
                }
                Map<String, Boolean> oracle = backend.concrete(g[0], g[1]);
                if (pr.undecided || pr.unexplored) {
                    o.flagged++;
                    continue;
                }
                if (pr.region < 0) {
                    if (resultFlag) {
                        o.flagged++;
                    } else {
                        o.uncovered++;
                        example(o, "x0=" + g[0] + " x1=" + g[1] + " in no region");
                    }
                    continue;
                }
                Mode2Result.Region reg = r.regions.get(pr.region);
                Boolean in = reg.contains(pr.values);
                if (Boolean.FALSE.equals(in)) {
                    o.extentMismatch++;
                    example(o, "x0=" + g[0] + " x1=" + g[1] + " classified into region " + pr.region
                            + " whose extent excludes it");
                }
                if (reg.verdicts.equals(oracle)) {
                    o.agree++;
                } else if (resultFlag || reg.approximate) {
                    o.flagged++;
                } else {
                    o.unsound++;
                    example(o, "x0=" + g[0] + " x1=" + g[1] + ": region " + pr.region + " " + reg.verdicts
                            + ", oracle " + oracle + ", pc " + reg.pathCondition);
                }
            }
        } catch (Throwable e) {
            o.error = e.getClass().getSimpleName() + ": " + e.getMessage();
        }
        o.millis = (System.nanoTime() - t0) / 1_000_000;
        return o;
    }

    private static void example(Outcome o, String s) {
        if (o.examples.size() < 5) {
            o.examples.add(s.length() > 600 ? s.substring(0, 600) + "..." : s);
        }
    }
}
