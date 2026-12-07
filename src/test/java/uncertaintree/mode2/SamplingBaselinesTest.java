package uncertaintree.mode2;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import tools.vitruv.framework.views.View;
import tools.vitruv.framework.vsum.VirtualModel;
import uncertainty.UncertaintyAnnotationRepository;
import uncertaintree.ocl.CliOclEvaluator;
import uncertaintree.ocl.OclEvaluationResult;
import uncertaintree.stateextraction.DefaultEObjectStateSpaceExplorer;
import uncertaintree.stateextraction.EObjectState;
import uncertaintree.utils.VsumUtils;
import uncertaintree.vsum.DefaultUncertainEObjectSelector;
import uncertaintree.vsum.EObjectStateChoice;
import uncertaintree.vsum.IdAttributeHandleStrategy;
import uncertaintree.vsum.VSUMState;
import uncertaintree.vsum.VSUMStateExplorer;
import uncertaintree.vsum.execution.CopyingVitruvViewProvider;
import uncertaintree.vsum.execution.IdBasedVsumObjectResolver;
import uncertaintree.vsum.execution.VitruvTestViewDefinition;
import uncertaintree.vsum.execution.VsumStateExecutor;

/**
 * Sampling baselines from the related work (ECMFA 2027 evaluation, experiments/ecmfa2027/baselines):
 * Mode 1 (the unchanged CPRs and OCL evaluator, plain JVM) is the black box that evaluates
 * arbitrary points of the uncertainty domain.
 *
 * <ul>
 * <li>{@code box}: solution-space box sampling after Graff, Harbrecht and Zimmermann (SMO 2016):
 * an exploration phase (grow the box, sample, cut out bad samples) and a consolidation phase
 * (sample until a full sample contains no bad point). Requirements merged into "all constraints
 * hold".</li>
 * <li>{@code random}: N uniform samples over the domain; the boundary is estimated per value of
 * the integer variables (scenario CPS-3: the caliper shift per diameter).</li>
 * </ul>
 *
 * Run: {@code -Dtest=SamplingBaselinesTest -Dmode2.sampling=C} (or A); writes
 * target/sampling-&lt;method&gt;-&lt;scenario&gt;.json with every evaluated point.
 */
@EnabledIfSystemProperty(named = "mode2.sampling", matches = ".+")
class SamplingBaselinesTest {
    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private static final String DISC = "http://vitruv.tools/brakesystem/model::BrakeDisk::id3_front_brake_disc";
    private static final String CAD = "http://vitruv.tools/cad/model::Coordinate::bridge_block_p";

    /** One dimension of the uncertainty domain. */
    record Dim(String name, double lo, double hi, boolean integral) {}

    /** Domain and value mapping of a scenario (from its annotations; see Scenarios and concept 11). */
    static List<Dim> dims(String scenario) {
        return switch (scenario) {
            case "CPS1" -> List.of(new Dim("d", 325, 337, true));
            case "CPS3" -> List.of(new Dim("d", 328, 335, true), new Dim("c", 164, 169, true),
                    new Dim("shift", -5, 5, false));
            default -> throw new IllegalArgumentException(scenario);
        };
    }

    static Map<String, Object> attributeValues(String scenario, double[] p) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put(DISC + "#diameterInMM", (int) Math.round(p[0]));
        if ("CPS3".equals(scenario)) {
            v.put(DISC + "#centeringDiameterInMM", (int) Math.round(p[1]));
            double[] nominal = {165, 175, 165, 175}; // bridge block x coordinates (concept 11)
            for (int i = 0; i < 4; i++) {
                v.put(CAD + (i + 1) + "#x", (float) (nominal[i] + p[2]));
            }
        }
        return v;
    }

    /** Mode 1 as a black box: realize a point, propagate through the CPRs, evaluate the OCL constraints. */
    static final class Mode1Oracle {
        final String scenario;
        final Path vsumState;
        final VsumStateExecutor<VitruvTestViewDefinition> executor;
        final VitruvTestViewDefinition def;
        final CliOclEvaluator ocl;
        final List<Path> ecores;
        final VSUMState template;
        int evaluations;
        long millis;

        Mode1Oracle(String scenario) throws Exception {
            this.scenario = scenario;
            vsumState = Scenarios.prepare(scenario, "sampling");
            VsumUtils util = new VsumUtils();
            VirtualModel vsum = util.createDefaultVirtualModel(vsumState, Scenarios.cps());
            View view = util.getDefaultView(vsum, Scenarios.ROOT_TYPES);
            UncertaintyAnnotationRepository repo =
                    view.getRootObjects(UncertaintyAnnotationRepository.class).iterator().next();
            List<org.eclipse.emf.ecore.EObject> roots = new ArrayList<>();
            roots.addAll(view.getRootObjects(brakesystem.Brakesystem.class));
            roots.addAll(view.getRootObjects(cad.CAD_Model.class));
            template = new VSUMStateExplorer(new DefaultEObjectStateSpaceExplorer(),
                    new DefaultUncertainEObjectSelector(), new IdAttributeHandleStrategy()).exploreStates(repo, roots).get(0);
            Path results = Path.of("target", "sampling-ocl-" + scenario).toAbsolutePath();
            Files.createDirectories(results);
            ocl = new CliOclEvaluator(Scenarios.oclFile(scenario), results);
            executor = new VsumStateExecutor<>(new CopyingVitruvViewProvider(util, new IdBasedVsumObjectResolver()));
            def = new VitruvTestViewDefinition(vsumState, Scenarios.cps(), Scenarios.ROOT_TYPES);
            ecores = List.of(Mode1BaselineTest.ECORE_DIR.resolve("cad.ecore"),
                    Mode1BaselineTest.ECORE_DIR.resolve("brakesystem.ecore"));
        }

        /** The value in the Java type the explorer used for this attribute (Integer, Float or Double). */
        static Object sameType(Object template, double v) {
            if (template instanceof Integer) {
                return (int) Math.round(v);
            }
            if (template instanceof Float) {
                return (float) v;
            }
            if (template instanceof Long) {
                return Math.round(v);
            }
            return v;
        }

        /** All constraints hold at p. */
        boolean good(double[] p) throws Exception {
            Map<String, Object> values = attributeValues(scenario, p);
            List<EObjectStateChoice> choices = new ArrayList<>();
            for (EObjectStateChoice c : template.getChoices()) {
                Map<String, Object> attrs = new LinkedHashMap<>(c.getEObjectState().getAttributeValues());
                for (String attr : new ArrayList<>(attrs.keySet())) {
                    Object v = values.get(c.getObjectHandle() + "#" + attr);
                    if (v != null) {
                        attrs.put(attr, sameType(attrs.get(attr), ((Number) v).doubleValue()));
                    }
                }
                choices.add(new EObjectStateChoice(c.getObjectHandle(),
                        new EObjectState(c.getEObjectState().getProbability(), attrs)));
            }
            VSUMState state = new VSUMState(template.getProbability(), choices);
            long t0 = System.nanoTime();
            Scenarios.registerPackages();
            final int idx = evaluations;
            OclEvaluationResult r = executor.applyCommitAndEvaluate(def, state, (session, applied) ->
                    ocl.evaluate(applied, ecores, session.getConcreteModelFiles(), idx, new String[] {".cad", ".brakesystem"}));
            millis += (System.nanoTime() - t0) / 1_000_000;
            evaluations++;
            return r.isGloballyConsistent();
        }
    }

    record Sample(double[] p, boolean good) {}

    @Test
    void box() throws Exception {
        for (String s : scenarios()) {
            runBox(s);
        }
    }

    @Test
    void random() throws Exception {
        for (String s : scenarios()) {
            for (int n : List.of(10, 100, 1000)) {
                runRandom(s, n);
            }
        }
    }

    static List<String> scenarios() {
        Scenarios.registerPackages();
        return List.of(System.getProperty("mode2.sampling").split(","));
    }

    // ---- solution-space box sampling (Graff et al. 2016) ----

    static void runBox(String scenario) throws Exception {
        int n = Integer.getInteger("mode2.box.samples", 100);
        int exploration = Integer.getInteger("mode2.box.exploration", 15);
        int consolidationMax = Integer.getInteger("mode2.box.consolidation", 20);
        double growth = 0.2;
        List<Dim> dims = dims(scenario);
        Random rnd = new Random(Long.getLong("mode2.seed", 42L));
        Mode1Oracle oracle = new Mode1Oracle(scenario);
        List<Sample> all = new ArrayList<>();

        // start point: the first good point of a uniform random search
        double[] start = null;
        while (start == null) {
            double[] p = uniform(dims, null, rnd);
            boolean g = oracle.good(p);
            all.add(new Sample(p, g));
            if (g) {
                start = p;
            }
        }
        double[] lo = start.clone();
        double[] hi = start.clone();
        List<Map<String, Object>> trace = new ArrayList<>();
        for (int it = 0; it < exploration; it++) {
            for (int k = 0; k < dims.size(); k++) { // grow, at least 5 % of the domain
                Dim d = dims.get(k);
                double w = Math.max(hi[k] - lo[k], 0.05 * (d.hi - d.lo));
                lo[k] = Math.max(d.lo, lo[k] - growth * w);
                hi[k] = Math.min(d.hi, hi[k] + growth * w);
            }
            List<Sample> batch = sample(dims, lo, hi, n, rnd, oracle);
            all.addAll(batch);
            cut(lo, hi, batch);
            trace.add(Map.of("phase", "exploration", "iteration", it, "lo", lo.clone(), "hi", hi.clone(),
                    "bad", batch.stream().filter(b -> !b.good).count()));
        }
        int consolidation = 0;
        boolean clean = false;
        while (!clean && consolidation < consolidationMax) {
            List<Sample> batch = sample(dims, lo, hi, n, rnd, oracle);
            all.addAll(batch);
            clean = batch.stream().allMatch(Sample::good);
            cut(lo, hi, batch);
            trace.add(Map.of("phase", "consolidation", "iteration", consolidation, "lo", lo.clone(), "hi", hi.clone(),
                    "bad", batch.stream().filter(b -> !b.good).count()));
            consolidation++;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("method", "solution-space box sampling (Graff, Harbrecht, Zimmermann 2016)");
        out.put("scenario", scenario);
        out.put("dims", dims);
        out.put("samplesPerIteration", n);
        out.put("explorationIterations", exploration);
        out.put("consolidationIterations", consolidation);
        out.put("lastSampleClean", clean);
        out.put("boxLo", lo);
        out.put("boxHi", hi);
        out.put("evaluations", oracle.evaluations);
        out.put("mode1Millis", oracle.millis);
        out.put("trace", trace);
        out.put("samples", all.stream().map(sm -> Map.of("p", sm.p, "good", sm.good)).toList());
        JSON.writeValue(Path.of("target", "sampling-box-" + scenario + ".json").toFile(), out);
        System.out.printf("[sampling] box %s: lo %s hi %s, %d evaluations, %d ms, clean %s%n", scenario,
                java.util.Arrays.toString(lo), java.util.Arrays.toString(hi), oracle.evaluations, oracle.millis, clean);
    }

    /**
     * Removes every bad sample from the box. For each bad sample (in the order found), cut one
     * side of one dimension just past it, choosing the cut that keeps the most good samples
     * (Graff et al. 2016, Sec. 3: the box is shrunk so that it contains good samples only).
     */
    static void cut(double[] lo, double[] hi, List<Sample> batch) {
        for (Sample bad : batch) {
            if (bad.good || !inside(bad.p, lo, hi)) {
                continue;
            }
            int bestK = -1;
            boolean bestLower = false;
            long bestKept = -1;
            for (int k = 0; k < lo.length; k++) {
                for (boolean lower : new boolean[] {true, false}) {
                    double[] l = lo.clone();
                    double[] h = hi.clone();
                    if (lower) {
                        l[k] = Math.nextUp(bad.p[k]);
                    } else {
                        h[k] = Math.nextDown(bad.p[k]);
                    }
                    if (l[k] > h[k]) {
                        continue;
                    }
                    long kept = batch.stream().filter(s -> s.good && inside(s.p, l, h)).count();
                    if (kept > bestKept) {
                        bestKept = kept;
                        bestK = k;
                        bestLower = lower;
                    }
                }
            }
            if (bestK < 0) {
                continue;
            }
            if (bestLower) {
                lo[bestK] = Math.nextUp(bad.p[bestK]);
            } else {
                hi[bestK] = Math.nextDown(bad.p[bestK]);
            }
        }
    }

    static boolean inside(double[] p, double[] lo, double[] hi) {
        for (int k = 0; k < p.length; k++) {
            if (p[k] < lo[k] || p[k] > hi[k]) {
                return false;
            }
        }
        return true;
    }

    static List<Sample> sample(List<Dim> dims, double[] lo, double[] hi, int n, Random rnd, Mode1Oracle oracle)
            throws Exception {
        List<Sample> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            double[] p = uniform(dims, new double[][] {lo, hi}, rnd);
            out.add(new Sample(p, oracle.good(p)));
        }
        return out;
    }

    /** Uniform point in the box (or the domain); integral dimensions are rounded to integers inside it. */
    static double[] uniform(List<Dim> dims, double[][] box, Random rnd) {
        double[] p = new double[dims.size()];
        for (int k = 0; k < p.length; k++) {
            Dim d = dims.get(k);
            double lo = box == null ? d.lo : box[0][k];
            double hi = box == null ? d.hi : box[1][k];
            if (d.integral) {
                int a = (int) Math.ceil(lo);
                int b = (int) Math.floor(hi);
                p[k] = b < a ? Math.round((lo + hi) / 2) : a + rnd.nextInt(b - a + 1);
            } else {
                p[k] = lo + rnd.nextDouble() * (hi - lo);
            }
        }
        return p;
    }

    // ---- random sampling of the domain ----

    static void runRandom(String scenario, int n) throws Exception {
        List<Dim> dims = dims(scenario);
        Random rnd = new Random(Long.getLong("mode2.seed", 42L) + n);
        Mode1Oracle oracle = new Mode1Oracle(scenario);
        List<Sample> all = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            double[] p = uniform(dims, null, rnd);
            all.add(new Sample(p, oracle.good(p)));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("method", "uniform random sampling");
        out.put("scenario", scenario);
        out.put("dims", dims);
        out.put("n", n);
        out.put("evaluations", oracle.evaluations);
        out.put("mode1Millis", oracle.millis);
        out.put("samples", all.stream().map(sm -> Map.of("p", sm.p, "good", sm.good)).toList());
        JSON.writeValue(Path.of("target", "sampling-random-" + scenario + "-" + n + ".json").toFile(), out);
        System.out.printf("[sampling] random %s n=%d: %d good, %d ms%n", scenario, n,
                all.stream().filter(Sample::good).count(), oracle.millis);
    }
}
