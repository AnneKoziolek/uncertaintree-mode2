package uncertaintree.mode2;

import edu.gmu.swe.knarr.runtime.OverflowMonitor;
import edu.gmu.swe.knarr.runtime.PathConstraintListener;
import edu.gmu.swe.knarr.runtime.PathUtils;
import edu.gmu.swe.knarr.runtime.Symbolicator;
import edu.neu.ccs.prl.galette.internal.runtime.mask.BigDecimalSymbolicMasks;
import edu.neu.ccs.prl.galette.internal.runtime.symbolic.SymbolicListener;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.eclipse.emf.common.util.TreeIterator;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.resource.Resource;
import za.ac.sun.cs.green.expr.IntConstant;
import za.ac.sun.cs.green.expr.IntVariable;
import za.ac.sun.cs.green.expr.RealConstant;
import za.ac.sun.cs.green.expr.RealVariable;
import edu.neu.ccs.prl.galette.internal.runtime.Tag;
import edu.neu.ccs.prl.galette.internal.runtime.Tainter;
import za.ac.sun.cs.green.expr.BinaryOperation;
import za.ac.sun.cs.green.expr.Expression;
import za.ac.sun.cs.green.expr.Operation.Operator;
import za.ac.sun.cs.green.expr.UnaryOperation;

/**
 * Mode 2 of UncertainTree: symbolic execution of consistency preservation, independent of the
 * VSUM framework (see {@link Mode2Backend}).
 *
 * <p>Per path: check out an isolated copy of the nominal models, set every uncertain attribute
 * to a symbolic value with the annotation's domain, commit (the framework propagates through
 * the real CPRs), evaluate the OCL constraints on the live model. Branches of the CPRs and of
 * the evaluator form the path condition (requires the Galette branch scope, e.g.
 * {@code -Dgalette.symbolic.branchPrefixes=mir/,tools/vitruv/multimodelocl/,uncertaintree/mode2/realization/}; the last package holds the branches on structural decision variables).
 *
 * <p>Exploration: DART-style flips; Z3 in a separate plain JVM ({@link Mode2SolverServer}).
 * Representatives differ from the nominal value wherever the domain allows it: setting
 * the current value is an EMF touch, which Vitruvius does not propagate. Points that are
 * only reachable at the nominal value are executed with that attribute left unchanged and
 * recorded with an explicit {@code x == nominal} constraint. Supported: int-valued
 * discrete ranges and real intervals; other uncertainties stay at their nominal value and are reported.
 */
public final class Mode2Analysis {

    /** Analysis options that do not depend on the backend. */
    public static class Options {
        public String scenario;
        public int solverPort = 9411;
        /** Solver process shared across analyses (the worker's); null = start one for this analysis. */
        public Mode2Solver solver;
        /** Bound on the number of concrete executions; the same default for every caller (tool and evaluation). */
        public int maxPaths = DEFAULT_MAX_PATHS;
        /**
         * Changes that come in on the uncertain model (e.g. from a demonstrator). Applied after
         * the realization of the uncertain values and propagated in the same commit, so every
         * CPR they trigger reads the tagged values (see docs/mode2-concepts.md, entry 4).
         */
        public List<AttributeChange> incomingChanges = new ArrayList<>();
        /** Optional first input (variable label → value) instead of the default representative; diagnosis. */
        public Map<String, Number> firstInput;
        /**
         * How representatives are chosen and written (docs/mode2-concepts.md, entry 3). The tool
         * always uses {@link RepresentativePolicy#RULE}; the field is an extension point for
         * evaluating the rule against alternatives.
         */
        public RepresentativePolicy representatives = RepresentativePolicy.RULE;
        /**
         * Points to classify after the exploration (variable label → value; missing labels take the
         * nominal value), e.g. the candidates of a design study: each gets the region whose path
         * condition it satisfies, decided by the solver (exact also for non-box regions).
         */
        public List<Map<String, Number>> points = new ArrayList<>();
        /**
         * Whether region extents (intervals, slices, probabilities) are computed. A design study
         * needs only the regions' verdicts and the classification of its points, which uses the
         * path conditions directly; on nonlinear path conditions with several real sources the
         * bounds can take hours (demonstrator, 2026-11-11).
         */
        public boolean extents = true;
        /**
         * Whether the result lists derived annotations: for every attribute that some path left
         * with a symbolic value, its whole expression per region, with the region's path
         * condition, both also as read-back data (docs/derived-uncertainty.md).
         */
        public boolean derivedAnnotations = false;
        /**
         * Derived annotations of an earlier analysis of the current state (with
         * derivedAnnotations). On a path whose input is the current (nominal) realization, every
         * source and every derived value is written with its unchanged value and its tag (the
         * variable, or the stored expression of the nominal region), so no CPR runs for the
         * realization; only the incoming changes trigger CPRs. The stored path condition of
         * the nominal region is part of the path condition (docs/derived-uncertainty.md, 3).
         */
        public Mode2Result derivedFrom;
        /**
         * Round trip (docs/nominal-state-problem.md in the stack repository): a source whose
         * representative equals its current value is first set to another value (plain, commit),
         * then back with its tag (commit), so that the CPRs recompute the derived values with
         * tags. The models after the round trip are compared with those before. On by default
         * (-Dmode2.roundTrip=false switches it off).
         */
        public boolean roundTrip = !"false".equals(System.getProperty("mode2.roundTrip"));
        /**
         * False (default): a path that used a round trip gets the condition "source = current
         * value" for each round-tripped source. True (-Dmode2.roundTripRegion=full): the region is
         * the one the tagged run records, which can overlap the region of a path that changed the
         * source directly (seen on the brake demonstrator, 2026-12-08).
         */
        public boolean roundTripFullRegion = "full".equals(System.getProperty("mode2.roundTripRegion"));
    }

    /** Default bound on the number of concrete executions (two real sources on the brake demonstrator need 41). */
    public static final int DEFAULT_MAX_PATHS = 60;

    /**
     * Choice and writing of representatives. {@link #RULE} is the representative rule: the first
     * path starts away from the nominal value, and a source whose representative equals its
     * nominal value is left unchanged (setting it would be an EMF touch without a change
     * notification) and recorded as {@code x == nominal}.
     */
    public interface RepresentativePolicy {
        /** The first input of the exploration, given the nominal input and the default input away from it. */
        Map<String, Number> firstInput(Map<String, Number> nominal, Map<String, Number> awayFromNominal);

        /** Whether a source at its nominal value is written with its tag (true) or left unchanged (false). */
        boolean writeNominalValues();

        RepresentativePolicy RULE = new RepresentativePolicy() {
            @Override
            public Map<String, Number> firstInput(Map<String, Number> nominal, Map<String, Number> awayFromNominal) {
                return awayFromNominal;
            }

            @Override
            public boolean writeNominalValues() {
                return false;
            }
        };
    }

    /** An attribute assignment on an element, identified by the backend's handle. */
    public static class AttributeChange {
        public String element;
        public String attribute;
        /** Value in EMF's literal form for the attribute type (EcoreUtil.createFromString). */
        public String value;

        public AttributeChange() {}

        public AttributeChange(String element, String attribute, String value) {
            this.element = element;
            this.attribute = attribute;
            this.value = value;
        }
    }

    private static void apply(Mode2Backend.Session session, List<? extends AttributeChange> changes) {
        for (AttributeChange c : changes) {
            EObject o = session.resolve(c.element);
            EStructuralFeature f = o.eClass().getEStructuralFeature(c.attribute);
            if (!(f instanceof EAttribute)) {
                throw new IllegalArgumentException("not an attribute: " + c.element + "." + c.attribute);
            }
            o.eSet(f, org.eclipse.emf.ecore.util.EcoreUtil.createFromString(((EAttribute) f).getEAttributeType(), c.value));
        }
    }

    private static final class PathRun {
        final Map<String, Number> input;
        final List<Expression> branches = new ArrayList<>();
        final Map<String, Boolean> verdicts = new LinkedHashMap<>();
        final List<Mode2Result.Affected> affected = new ArrayList<>();
        /** Whole expressions of the affected attributes (element#attribute), for derived annotations. */
        final Map<String, Expression> derived = new LinkedHashMap<>();
        /** Per annotated attribute (index into annotated): status and expression after propagation. */
        final Map<Integer, String[]> annotationStates = new LinkedHashMap<>();
        /** Expressions behind "rewritten" states, for the identity check. */
        final Map<Integer, Expression> annotationExprs = new LinkedHashMap<>();
        Map<String, Integer> structure = Map.of();
        /** Digest of every attribute value without a symbolic expression after the path (for mergedRegions). */
        String plainState = "";
        /** Text attributes that contain a number (model#element#attribute to text), compared pairwise by mergedRegions. */
        Map<String, String> texts = Map.of();
        /** Value of each tagged attribute after the path, with its expression (the smallest in text order). */
        Map<Double, String> taggedValues = Map.of();
        long millis;
        int overflows;
        String overflow;
        /** Exceptions swallowed in Galette's listener hooks on this path (GAPS.md D3). */
        int hookFailures;
        String hookFailure;
        /** BigDecimal tags lost from Galette's identity table on this path (GAPS.md D6). */
        int bigDecimalEvictions;

        PathRun(Map<String, Number> input) {
            this.input = input;
        }
    }

    private final Mode2Backend backend;
    private final Options config;
    private final List<UncertaintySource> sources = new ArrayList<>();
    private final Mode2Result result = new Mode2Result();
    /** Every annotated attribute dimension (symbolic or not), for the dependency checks. */
    private final List<Mode2Result.AnnotationCheck> annotated = new ArrayList<>();
    /** For each entry of annotated: the source it is (or null if not symbolic). */
    private final List<UncertaintySource> annotatedSource = new ArrayList<>();
    private Map<String, Integer> nominalStructure = Map.of();
    private Mode2Solver solver;

    public Mode2Analysis(Mode2Backend backend, Options options) {
        this.backend = backend;
        this.config = options;
    }

    private void phase(String name, long startNanos) {
        result.stats.phaseMillis.merge(name, (System.nanoTime() - startNanos) / 1_000_000, Long::sum);
    }

    /** Timing sink for invariant evaluation: "&lt;prefix&gt;ocl.&lt;invariant&gt;" and "ocl.&lt;prefix&gt;&lt;invariant&gt;.&lt;stage&gt;". */
    private Mode2Backend.Timing timing(String prefix) {
        return new Mode2Backend.Timing() {
            @Override
            public void invariant(String invariant, long nanos) {
                result.stats.phaseMillis.merge("path.ocl." + invariant, nanos / 1_000_000, Long::sum);
            }

            @Override
            public void stage(String invariant, String stage, long nanos) {
                result.stats.phaseMillis.merge("ocl." + prefix + invariant + "." + stage, nanos / 1_000_000, Long::sum);
            }
        };
    }

    private Mode2Backend.Timing nominalTiming() {
        Mode2Backend.Timing t = timing("nominal.");
        return new Mode2Backend.Timing() {
            @Override
            public void invariant(String invariant, long nanos) {
                // the nominal evaluation had no per-invariant phase before the backend split
            }

            @Override
            public void stage(String invariant, String stage, long nanos) {
                t.stage(invariant, stage, nanos);
            }
        };
    }

    public List<UncertaintySource> sources() {
        return sources;
    }

    /**
     * Incremental analysis of the incoming changes on a snapshot with a stored analysis
     * (docs/derived-uncertainty.md): every stored region's representative is executed again with
     * the incoming changes. If each takes its stored path, the stored regions (path conditions,
     * extents, coverage) still partition the domain, and only the verdicts are new: no solver
     * query is needed. The current state is executed in place (tags from the stored derived
     * annotations, no realization change). Otherwise {@code revalidation.reused} is false and
     * the caller runs {@link #analyze()}. Reuse without execution would be unsound: an incoming
     * change can alter the verdict of a region whose path condition it leaves unchanged.
     */
    public Mode2Result revalidate(Mode2Result stored) throws Exception {
        long t0 = System.nanoTime();
        result.scenario = config.scenario;
        discoverSources();
        if (config.derivedFrom == null) {
            config.derivedFrom = stored;
        }
        Mode2Result.Revalidation v = new Mode2Result.Revalidation();
        result.revalidation = v;
        if (stored.nominal.region < 0 || !stored.nominal.fixpointConfirmed || !stored.stats.complete) {
            v.reason = "the stored analysis is incomplete or its nominal state is not a fixpoint";
            return result;
        }
        for (int i = 0; i < stored.regions.size(); i++) {
            Mode2Result.Region old = stored.regions.get(i);
            Map<String, Number> input = new LinkedHashMap<>();
            for (UncertaintySource s : sources) {
                Number n = old.representative.get(s.label);
                if (n == null) {
                    v.reason = "stored region " + (i + 1) + " has no representative for " + s.label;
                    return result;
                }
                input.put(s.label, s.real ? (Number) n.doubleValue() : (Number) n.intValue());
            }
            if (inPlace(input)) {
                v.reason = "the representative of stored region " + (i + 1) + " is the current state";
                return result;
            }
            PathRun p = runPath(input);
            v.executions++;
            List<String> pc = new ArrayList<>();
            for (Expression b : p.branches) {
                pc.add(Exprs.prefix(b));
            }
            System.out.println("[mode2] revalidate region " + (i + 1) + " " + input + ": " + p.millis + " ms, "
                    + p.branches.size() + " branches, " + (pc.equals(old.pathConditionFull) ? "same path" : "other path"));
            if (!pc.equals(old.pathConditionFull)) {
                v.changedRegion = i + 1;
                v.reason = "the representative of stored region " + (i + 1) + " takes another path";
                v.millis = (System.nanoTime() - t0) / 1_000_000;
                result.regions.clear();
                return result;
            }
            Mode2Result.Region r = new Mode2Result.Region();
            for (java.lang.reflect.Field f : Mode2Result.Region.class.getFields()) {
                f.set(r, f.get(old)); // the stored region; verdicts and affected values are replaced below
            }
            r.verdicts = new LinkedHashMap<>(p.verdicts);
            r.consistent = p.verdicts.values().stream().allMatch(Boolean::booleanValue);
            r.affected = new ArrayList<>(p.affected);
            if (!r.verdicts.equals(old.verdicts)) {
                v.regionsWithNewVerdicts.add(i + 1);
            }
            result.regions.add(r);
        }
        // The current state, in place: tags from the stored derived annotations, only the incoming changes committed.
        PathRun current = runPath(nominalInput());
        v.executions++;
        Mode2Result.Nominal n = result.nominal;
        n.values.putAll(nominalInput());
        n.verdicts.putAll(current.verdicts);
        n.consistent = current.verdicts.values().stream().allMatch(Boolean::booleanValue);
        n.region = stored.nominal.region;
        n.fixpointConfirmed = result.regions.get(n.region).verdicts.equals(current.verdicts);
        v.reused = n.fixpointConfirmed;
        if (!v.reused) {
            v.reason = "the current state, executed in place, has other verdicts than its region";
        }
        result.stats.concreteExecutions = v.executions;
        result.stats.coverage = stored.stats.coverage;
        result.stats.complete = v.reused && stored.stats.complete;
        v.millis = (System.nanoTime() - t0) / 1_000_000;
        result.stats.totalMillis = v.millis;
        return result;
    }

    public Mode2Result analyze() throws Exception {
        long t0 = System.nanoTime();
        result.scenario = config.scenario;
        long ts = System.nanoTime();
        discoverSources();
        phase("discoverSources", ts);
        ts = System.nanoTime();

        List<PathRun> paths = new ArrayList<>();
        Map<Map<String, Number>, Expression> expected = new LinkedHashMap<>();
        Set<String> issuedFlips = new HashSet<>();
        Deque<Map<String, Number>> work = new ArrayDeque<>();
        work.add(config.firstInput != null ? new LinkedHashMap<>(config.firstInput)
                : config.representatives.firstInput(nominalInput(), initialInput()));
        // A solver process started per analysis runs Green's translation and Z3's Java API
        // cold (about 130 ms per query); the worker passes one process for its lifetime.
        Mode2Solver own = config.solver == null ? new Mode2Solver(config.solverPort) : null;
        Mode2Solver s = own != null ? own : config.solver;
        int queries0 = s.queries;
        int unknowns0 = s.unknowns;
        Map<String, Integer> reasons0 = new LinkedHashMap<>(s.unknownReasons);
        long nanos0 = s.nanos;
        long write0 = s.writeNanos;
        long reply0 = s.replyNanos;
        Map<String, long[]> roles0 = new LinkedHashMap<>();
        s.roles.forEach((k, v) -> roles0.put(k, new long[] {v.queries, v.unknowns, v.nanos}));
        int records0 = s.unknownRecords.size();
        try {
            phase("solverStart", ts);
            solver = s;
            while (paths.size() < config.maxPaths) {
                if (work.isEmpty()) {
                    Map<String, Number> uncovered = uncoveredPoint(paths);
                    if (uncovered == null) {
                        result.stats.coverage = lastProvedUnsat ? "UNSAT" : "UNKNOWN";
                        break;
                    }
                    result.stats.coverage = "SAT";
                    if (covered(paths, uncovered)) {
                        // The solver's point outside every region, with its reals as truncated
                        // decimals, lies inside an explored region: what is left uncovered is a
                        // sliver at a boundary, which this exploration cannot hit. Without this
                        // check the same query repeated forever (2.4 million queries, 2026-11-11).
                        result.stats.coverageGaps++;
                        break;
                    }
                    work.add(uncovered);
                }
                Map<String, Number> input = work.poll();
                if (covered(paths, input)) {
                    continue;
                }
                PathRun p = runPath(input);
                paths.add(p);
                System.out.println("[mode2] path " + paths.size() + " " + input + ": " + p.millis + " ms, "
                        + p.branches.size() + " branches");
                Expression predicted = expected.remove(input);
                solver.role = "divergence";
                solver.context = "path=" + paths.size();
                if (predicted != null && sat(and(domain(), and(pc(p), not(predicted))))) {
                    result.stats.divergences++;
                }
                for (int i = 0; i < p.branches.size(); i++) {
                    String key = Exprs.brief(conj(p.branches, i), 40) + " | NOT " + Exprs.brief(p.branches.get(i), 40);
                    if (!issuedFlips.add(key)) {
                        continue;
                    }
                    Expression flip = and(conj(p.branches, i), not(p.branches.get(i)));
                    rolePrefix = "flip";
                    solver.context = "path=" + paths.size() + " flip=" + i + "/" + p.branches.size();
                    Map<String, Number> next = solvePreferringNonNominal(and(domain(), flip));
                    if (next != null && !covered(paths, next) && !work.contains(next)) {
                        work.add(next);
                        expected.put(next, flip);
                    }
                }
            }
            result.stats.pathBoundReached = paths.size() >= config.maxPaths;
            if (!work.isEmpty()) {
                result.stats.coverage = "NOT ASKED"; // stopped at the path bound with inputs left
            }
            long tr = System.nanoTime();
            for (PathRun p : paths) {
                long tg = System.nanoTime();
                solver.context = "region=" + (result.regions.size() + 1);
                result.regions.add(region(p));
                System.out.println("[mode2] region " + result.regions.size() + " of " + paths.size() + ": "
                        + (System.nanoTime() - tg) / 1_000_000 + " ms");
                result.stats.pathMillis.add(p.millis);
            }
            phase("regions", tr);
            long tn = System.nanoTime();
            solver.role = "nominal";
            solver.context = "";
            nominalCheck(paths);
            phase("nominalCheck", tn);
            for (int i = 0; i < paths.size(); i++) {
                diffStructure(result.regions.get(i), paths.get(i).structure);
            }
            varyingStructure(paths);
            solver.role = "dependency";
            summarizeAnnotations(paths);
            if (config.derivedAnnotations) {
                derivedAnnotations(paths);
            }
            verdictClasses();
            mergedRegions(paths);
            long tp = System.nanoTime();
            solver.role = "classify";
            classify(paths);
            solver.role = "other";
            phase("classify", tp);
            result.stats.concreteExecutions = paths.size();
            result.stats.solverQueries = solver.queries - queries0;
            result.stats.solverUnknowns = solver.unknowns - unknowns0;
            // Complete iff the final coverage query proved that no realization of the domain lies
            // outside the explored regions. A flip that ended UNKNOWN can only hide a path whose
            // realizations this query would then find, so UNKNOWN flips do not make the result
            // incomplete; they are reported per role (solverRoles, unknownRecords).
            // A divergence (a flip's input ran a path outside the flip's region) shows that the
            // recorded path conditions are incomplete or imprecise somewhere, so the regions need
            // not partition the domain as claimed (GAPS.md D5, 2026-12-07).
            result.stats.complete = "UNSAT".equals(result.stats.coverage) && result.stats.coverageGaps == 0
                    && !result.stats.pathBoundReached && result.stats.divergences == 0;
            solver.unknownReasons.forEach((reason, n) -> {
                int d = n - reasons0.getOrDefault(reason, 0);
                if (d > 0) {
                    result.stats.solverUnknownReasons.put(reason, d);
                }
            });
            solver.roles.forEach((k, v) -> {
                long[] before = roles0.getOrDefault(k, new long[3]);
                if (v.queries - before[0] > 0) {
                    Map<String, Long> m = new LinkedHashMap<>();
                    m.put("queries", v.queries - before[0]);
                    m.put("unknowns", v.unknowns - before[1]);
                    m.put("millis", (v.nanos - before[2]) / 1_000_000);
                    result.stats.solverRoles.put(k, m);
                }
            });
            result.stats.unknownRecords.addAll(solver.unknownRecords.subList(records0, solver.unknownRecords.size()));
            result.stats.solverMillis = (solver.nanos - nanos0) / 1_000_000;
            result.stats.phaseMillis.put("solver.write", (solver.writeNanos - write0) / 1_000_000);
            result.stats.phaseMillis.put("solver.readReply", (solver.replyNanos - reply0) / 1_000_000);
        } finally {
            solver = null;
            if (own != null) {
                own.close();
            }
        }
        result.stats.totalMillis = (System.nanoTime() - t0) / 1_000_000;
        phase("analyze.total", t0);
        return result;
    }

    // ---------------------------------------------------------------- sources

    private void discoverSources() throws Exception {
        Set<String> labels = new HashSet<>();
        // annotations grouped by uncertainty, in order (real members of one uncertainty form one source)
        Map<String, List<Mode2Backend.Annotation>> byUncertainty = new LinkedHashMap<>();
        for (Mode2Backend.Annotation a : backend.annotations()) {
            byUncertainty.computeIfAbsent(a.uncertainty, k -> new ArrayList<>()).add(a);
        }
        for (Map.Entry<String, List<Mode2Backend.Annotation>> group : byUncertainty.entrySet()) {
            String uncertaintyId = group.getKey();
            List<UncertaintySource.Member> realMembers = new ArrayList<>();
            List<Mode2Result.AnnotationCheck> realChecks = new ArrayList<>();
            double realLo = Double.POSITIVE_INFINITY;
            double realHi = Double.NEGATIVE_INFINITY;
            for (Mode2Backend.Annotation dim : group.getValue()) {
                EObject element = dim.element;
                String what = uncertaintyId + " on " + safeHandle(element);
                if (dim.structural != null) {
                    structuralSource(dim, what, labels);
                    continue;
                }
                if (dim.attribute == null) {
                    result.unsupported.add(what + ": not an attribute dimension (kept nominal)");
                    continue;
                }
                Class<?> type = dim.type;
                Mode2Result.AnnotationCheck check = new Mode2Result.AnnotationCheck();
                check.uncertainty = uncertaintyId;
                check.element = safeHandle(element);
                check.attribute = dim.attribute;
                annotated.add(check);
                if (type == float.class || type == Float.class || type == double.class || type == Double.class) {
                    // Real-valued: collected per annotation; several elements form one
                    // shift variable (Mode 1's grouped dimension with a synchronized offset).
                    EStructuralFeature f = element.eClass().getEStructuralFeature(dim.attribute);
                    double nominal = ((Number) element.eGet(f)).doubleValue();
                    double lo = Double.POSITIVE_INFINITY;
                    double hi = Double.NEGATIVE_INFINITY;
                    for (Number v : dim.possibleValues) {
                        double x = v.doubleValue();
                        lo = Math.min(lo, x);
                        hi = Math.max(hi, x);
                    }
                    realMembers.add(new UncertaintySource.Member(backend.handle(element), dim.attribute, nominal));
                    realChecks.add(check);
                    // as offsets from the member's nominal value (identical for every member of a group)
                    realLo = Math.min(realLo, lo - nominal);
                    realHi = Math.max(realHi, hi - nominal);
                    annotatedSource.add(null); // replaced below once the source exists
                    continue;
                }
                if (type != int.class && type != Integer.class) {
                    result.unsupported.add(what + ": type " + type + " not yet symbolic (kept nominal)");
                    annotatedSource.add(null);
                    continue;
                }
                int min = Integer.MAX_VALUE;
                int max = Integer.MIN_VALUE;
                for (Number v : dim.possibleValues) {
                    int x = v.intValue();
                    min = Math.min(min, x);
                    max = Math.max(max, x);
                }
                EStructuralFeature f = element.eClass().getEStructuralFeature(dim.attribute);
                int nominal = ((Number) element.eGet(f)).intValue();
                String label = uniqueLabel(uncertaintyId + "_" + dim.attribute, labels);
                UncertaintySource src = new UncertaintySource(
                        label, uncertaintyId, backend.handle(element), dim.attribute, min, max, nominal);
                sources.add(src);
                check.symbolic = true;
                annotatedSource.add(src);
                Mode2Result.Source rs = new Mode2Result.Source();
                rs.variable = label;
                rs.uncertainty = uncertaintyId;
                rs.element = src.handle;
                rs.attribute = src.attribute;
                rs.min = min;
                rs.max = max;
                rs.nominal = nominal;
                rs.members.add(src.handle + "#" + src.attribute);
                result.sources.add(rs);
            }
            if (!realMembers.isEmpty()) {
                boolean offset = realMembers.size() > 1;
                UncertaintySource.Member m0 = realMembers.get(0);
                String label = uniqueLabel(uncertaintyId + "_" + (offset ? "shift" : m0.attribute), labels);
                UncertaintySource src = offset
                        ? new UncertaintySource(label, uncertaintyId, realMembers, true, realLo, realHi)
                        : new UncertaintySource(label, uncertaintyId, realMembers, false, m0.nominal + realLo, m0.nominal + realHi);
                sources.add(src);
                for (Mode2Result.AnnotationCheck c : realChecks) {
                    c.symbolic = true;
                    annotatedSource.set(annotated.indexOf(c), src);
                }
                Mode2Result.Source rs = new Mode2Result.Source();
                rs.variable = label;
                rs.uncertainty = uncertaintyId;
                rs.element = src.handle;
                rs.attribute = src.attribute;
                rs.type = "real";
                rs.offset = offset;
                rs.minReal = src.minReal;
                rs.maxReal = src.maxReal;
                rs.nominalReal = src.nominalReal;
                rs.min = src.min;
                rs.max = src.max;
                rs.nominal = src.nominal;
                for (UncertaintySource.Member m : realMembers) {
                    rs.members.add(m.handle + "#" + m.attribute);
                }
                result.sources.add(rs);
            }
        }
    }

    /**
     * An existence decision or a choice as an integer decision variable (docs/mode2-concepts.md,
     * entry 13): existence p in {0, 1} with nominal 1 (the element is in the nominal model), a
     * choice c in [0, k) with the index of the nominal value as nominal. Realized in
     * {@link #realizeStructure} by branching on the tagged variable.
     */
    private void structuralSource(Mode2Backend.Annotation dim, String what, Set<String> labels) {
        EObject element = dim.element;
        boolean existence = "existence".equals(dim.structural);
        int nominal;
        boolean reference = false;
        List<Object> choices = new ArrayList<>();
        if (existence) {
            // the domain {absent, exists}; an annotation that allows only one of them has no alternative
            if (!dim.choices.contains(Boolean.TRUE) || !dim.choices.contains(Boolean.FALSE)) {
                result.unsupported.add(what + ": existence domain " + dim.choices + " without alternative (kept nominal)");
                return;
            }
            nominal = 1;
        } else {
            EStructuralFeature f = element.eClass().getEStructuralFeature(dim.attribute);
            if (f == null || f.isMany()) {
                result.unsupported.add(what + ": choice on " + dim.attribute + " is not a single-valued feature (kept nominal)");
                return;
            }
            reference = f instanceof org.eclipse.emf.ecore.EReference;
            choices.addAll(dim.choices);
            Object current = element.eGet(f);
            String currentKey = reference
                    ? (current == null ? null : safeHandle((EObject) current))
                    : String.valueOf(current);
            nominal = -1;
            for (int i = 0; i < choices.size(); i++) {
                String c = String.valueOf(choices.get(i));
                if (c.equals(currentKey) || (reference && current != null && c.equals(
                        org.eclipse.emf.ecore.util.EcoreUtil.getURI((EObject) current).toString()))) {
                    nominal = i;
                }
            }
            if (nominal < 0) {
                result.unsupported.add(what + ": nominal value " + currentKey + " of " + dim.attribute
                        + " is none of the choices " + choices + " (kept nominal)");
                return;
            }
        }
        Mode2Result.AnnotationCheck check = new Mode2Result.AnnotationCheck();
        check.uncertainty = dim.uncertainty;
        check.element = safeHandle(element);
        check.attribute = dim.attribute;
        String label = uniqueLabel(dim.uncertainty + (existence ? "_exists" : "_" + dim.attribute), labels);
        UncertaintySource src = new UncertaintySource(label, dim.uncertainty, backend.handle(element), dim.attribute,
                dim.structural, choices, nominal, reference);
        sources.add(src);
        check.symbolic = true;
        annotated.add(check);
        annotatedSource.add(src);
        Mode2Result.Source rs = new Mode2Result.Source();
        rs.variable = label;
        rs.uncertainty = dim.uncertainty;
        rs.element = src.handle;
        rs.attribute = src.attribute;
        rs.type = existence ? "existence" : reference ? "referenceChoice" : "choice";
        rs.min = src.min;
        rs.max = src.max;
        rs.nominal = nominal;
        for (Object c : choices) {
            rs.choices.add(String.valueOf(c));
        }
        rs.members.add(src.handle + "#" + src.attribute);
        result.sources.add(rs);
    }

    /**
     * Realizes the structural sources of one path on the fresh copy, before the value sources:
     * existence decisions first (a deleted element takes its value sources with it), then choices.
     * A decision at its nominal value is left unchanged and recorded as {@code x == nominal}
     * (representative rule, entry 3); otherwise the tagged variable goes through
     * {@link uncertaintree.mode2.realization.StructuralDecisions}, whose branch becomes the path
     * condition atom, and the element is deleted (as Mode 1's VsumStateExecutor does) or the
     * chosen alternative is set.
     */
    private void realizeStructure(Mode2Backend.Session session, Map<String, Number> input, List<Expression> fixed) {
        for (boolean existencePass : new boolean[] {true, false}) {
            for (UncertaintySource src : sources) {
                if (!src.structural() || "existence".equals(src.kind) != existencePass) {
                    continue;
                }
                int v = input.get(src.label).intValue();
                EObject element = resolveAlive(session, src.handle);
                if (element == null) {
                    continue; // inside a deleted element: the decision does not matter on this path
                }
                if (v == src.nominal) {
                    fixed.add(new BinaryOperation(Operator.EQ, var(src), new IntConstant(v)));
                    continue;
                }
                int tagged = Symbolicator.symbolicInRange(src.label, v, src.min, src.max);
                if (existencePass) {
                    if (!uncertaintree.mode2.realization.StructuralDecisions.exists(tagged)) {
                        org.eclipse.emf.ecore.util.EcoreUtil.delete(element, true);
                    }
                    continue;
                }
                int i = uncertaintree.mode2.realization.StructuralDecisions.choose(tagged, src.choices.size());
                EStructuralFeature f = element.eClass().getEStructuralFeature(src.attribute);
                Object choice = src.choices.get(i);
                element.eSet(f, src.reference ? session.resolve(String.valueOf(choice)) : choice);
            }
        }
    }

    /** The element with this handle in the session, or null if it was deleted on this path. */
    private static EObject resolveAlive(Mode2Backend.Session session, String handle) {
        try {
            EObject o = session.resolve(handle);
            return o == null || o.eResource() == null ? null : o;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private String safeHandle(EObject o) {
        try {
            return backend.handle(o);
        } catch (RuntimeException e) {
            return o.eClass().getName();
        }
    }

    private static String uniqueLabel(String raw, Set<String> used) {
        String base = raw.replaceAll("[^A-Za-z0-9_]", "_");
        String l = base;
        for (int i = 2; !used.add(l); i++) {
            l = base + "_" + i;
        }
        return l;
    }


    // ---------------------------------------------------------------- one path

    /** Thrown when the models after a round trip differ from the models before it. */
    private static final class RoundTripFailed extends RuntimeException {
        private static final long serialVersionUID = 1L;
    }

    /** False once a round trip did not restore the given state: later paths keep the current values untagged. */
    private boolean roundTripUsable = true;

    private PathRun runPath(Map<String, Number> input) {
        try {
            return runPathOnce(input);
        } catch (RoundTripFailed e) {
            // The round trip is not justified for this state: execute the path again on a fresh
            // copy, with the sources at their current values left unchanged (condition x == current).
            roundTripUsable = false;
            result.roundTrip.fallbacks++;
            return runPathOnce(input);
        }
    }

    private PathRun runPathOnce(Map<String, Number> input) {
        PathRun p = new PathRun(input);
        long t0 = System.nanoTime();
        long tc = System.nanoTime();
        try (Mode2Backend.Session session = backend.checkout()) {
            phase("path.checkout", tc);
            tc = System.nanoTime();
            SymbolicListener.resetFailures();
            BigDecimalSymbolicMasks.reset();
            Set<String> roundTripped = roundTrip(session, input);
            SymbolicListener.setListener(new PathConstraintListener());
            List<Expression> fixed = new ArrayList<>();
            EObject any = null;
            realizeStructure(session, input, fixed);
            for (UncertaintySource src : sources) {
                if (src.structural()) {
                    any = any != null ? any : resolveAlive(session, src.handle);
                    continue;
                }
                boolean inVsum = inPlace(input);
                EObject element = inVsum ? session.resolveInVsum(src.handle) : resolveAlive(session, src.handle);
                if (element == null) {
                    continue; // deleted by an existence decision: the value leaves the path condition
                }
                any = element;
                Number v = input.get(src.label);
                if (roundTripped.contains(src.label)) {
                    // At its current value, with its tag, since the round trip. The recorded
                    // conditions describe changes from the away value, so the path is limited to
                    // the current value unless roundTripRegion is "full" (needs history ignorance
                    // of the execution, see docs/nominal-state-problem.md in the stack repository).
                    if (!config.roundTripFullRegion) {
                        fixed.add(new BinaryOperation(Operator.EQ, var(src), constant(src, v)));
                    }
                    continue;
                }
                if (v.doubleValue() == src.nominalReal && !config.representatives.writeNominalValues()
                        && !inPlace(input)) {
                    // EMF touch: no change, no propagation. Leave the value and record x == nominal.
                    fixed.add(new BinaryOperation(Operator.EQ, var(src), constant(src, v)));
                    continue;
                }
                if (!src.real) {
                    EStructuralFeature f = element.eClass().getEStructuralFeature(src.attribute);
                    element.eSet(f, Symbolicator.symbolicInRange(src.label, v.intValue(), src.min, src.max));
                    continue;
                }
                // Real source: every member gets its value with the tag "nominal_i + δ" (shift) or "x".
                for (UncertaintySource.Member m : src.members) {
                    EObject target = inVsum ? session.resolveInVsum(m.handle) : resolveAlive(session, m.handle);
                    if (target == null) {
                        continue; // member deleted by an existence decision
                    }
                    EStructuralFeature f = target.eClass().getEStructuralFeature(m.attribute);
                    double value = src.memberValue(m, v.doubleValue());
                    Tag tag = Tag.of(memberExpression(src, m));
                    Class<?> type = f.getEType().getInstanceClass();
                    target.eSet(f, type == float.class || type == Float.class
                            ? (Object) Tainter.setTag((float) value, tag)
                            : (Object) Tainter.setTag(value, tag));
                }
            }
            if (inPlace(input)) {
                tagDerivedInPlace(session, fixed);
            }
            apply(session, config.incomingChanges);
            session.commit();
            phase("path.setAndCommit", tc);
            Collection<Resource> resources = any == null ? List.of() : session.resources();
            p.verdicts.putAll(session.evaluate(resources, timing("")));
            SymbolicListener.setListener(null);
            p.branches.addAll(fixed);
            p.branches.addAll(PathUtils.getCurPC().branchConstraints);
            long tt = System.nanoTime();
            List<String> plain = new ArrayList<>();
            Map<String, String> textsOfPath = new java.util.HashMap<>();
            Map<Double, String> taggedOfPath = new java.util.HashMap<>();
            p.affected.addAll(affected(resources, p.derived, plain, textsOfPath, taggedOfPath));
            p.plainState = digest(plain);
            p.texts = textsOfPath;
            p.taggedValues = taggedOfPath;
            checkAnnotations(p, session);
            p.structure = structure(resources);
            phase("path.tagScan", tt);
            p.overflows = OverflowMonitor.count();
            p.overflow = OverflowMonitor.first();
            p.hookFailures = SymbolicListener.failures();
            Throwable failure = SymbolicListener.firstFailure();
            p.hookFailure = failure == null ? null : String.valueOf(failure);
            p.bigDecimalEvictions = BigDecimalSymbolicMasks.evictions();
        } finally {
            SymbolicListener.setListener(null);
            Symbolicator.reset();
        }
        p.millis = (System.nanoTime() - t0) / 1_000_000;
        phase("path.total", t0);
        return p;
    }

    /**
     * Round trip for the sources whose representative equals their current value (option
     * roundTrip): commit 1 sets them to another value without a tag and without recording,
     * commit 2 sets them back with their tag, recorded. Returns the labels of these sources.
     * The models after commit 2 are compared with the models before (the assumption that the
     * round trip restores the given state); differences go to result.roundTrip.
     */
    private Set<String> roundTrip(Mode2Backend.Session session, Map<String, Number> input) {
        Set<String> labels = new java.util.LinkedHashSet<>();
        if (!config.roundTrip || !roundTripUsable || inPlace(input)) {
            return labels;
        }
        for (UncertaintySource src : sources) {
            if (!src.structural() && input.get(src.label).doubleValue() == src.nominalReal
                    && resolveAlive(session, src.handle) != null) {
                labels.add(src.label);
            }
        }
        if (labels.isEmpty()) {
            return labels;
        }
        long t = System.nanoTime();
        if (result.roundTrip == null) {
            result.roundTrip = new Mode2Result.RoundTrip();
        }
        List<String> before = values(session.resources());
        SymbolicListener.setListener(null);
        for (UncertaintySource src : sources) { // commit 1: away, plain
            if (!labels.contains(src.label)) {
                continue;
            }
            double away = src.real ? (src.minReal != src.nominalReal ? src.minReal : src.maxReal)
                    : (src.min != src.nominal ? src.min : src.max != src.nominal ? src.max : src.nominal + 1);
            for (UncertaintySource.Member m : src.members) {
                EObject target = resolveAlive(session, m.handle);
                if (target == null) {
                    continue;
                }
                EStructuralFeature f = target.eClass().getEStructuralFeature(m.attribute);
                Class<?> type = f.getEType().getInstanceClass();
                double value = src.real ? src.memberValue(m, away) : away;
                target.eSet(f, type == float.class || type == Float.class ? (Object) (float) value
                        : type == double.class || type == Double.class ? (Object) value : (Object) (int) value);
            }
        }
        session.commitAndContinue();
        SymbolicListener.resetFailures(); // the plain commit is not part of the recorded path
        BigDecimalSymbolicMasks.reset();
        SymbolicListener.setListener(new PathConstraintListener());
        for (UncertaintySource src : sources) { // commit 2: back, with the tag
            if (!labels.contains(src.label)) {
                continue;
            }
            Number v = input.get(src.label);
            if (!src.real) {
                EObject element = resolveAlive(session, src.handle);
                EStructuralFeature f = element.eClass().getEStructuralFeature(src.attribute);
                element.eSet(f, Symbolicator.symbolicInRange(src.label, v.intValue(), src.min, src.max));
                continue;
            }
            for (UncertaintySource.Member m : src.members) {
                EObject target = resolveAlive(session, m.handle);
                if (target == null) {
                    continue;
                }
                EStructuralFeature f = target.eClass().getEStructuralFeature(m.attribute);
                double value = src.memberValue(m, v.doubleValue());
                Tag tag = Tag.of(memberExpression(src, m));
                Class<?> type = f.getEType().getInstanceClass();
                target.eSet(f, type == float.class || type == Float.class
                        ? (Object) Tainter.setTag((float) value, tag)
                        : (Object) Tainter.setTag(value, tag));
            }
        }
        session.commitAndContinue();
        SymbolicListener.setListener(null); // the comparison reads tagged values and records nothing
        List<String> after = values(session.resources());
        result.roundTrip.paths++;
        if (!before.equals(after)) {
            result.roundTrip.restores = false;
            List<String> gone = new ArrayList<>(before);
            for (String a : after) {
                gone.remove(a);
            }
            List<String> added = new ArrayList<>(after);
            for (String b : before) {
                added.remove(b);
            }
            for (String g : gone) {
                if (result.roundTrip.differences.size() < 20) {
                    result.roundTrip.differences.add("before only: " + g);
                }
            }
            for (String a : added) {
                if (result.roundTrip.differences.size() < 20) {
                    result.roundTrip.differences.add("after only: " + a);
                }
            }
        }
        phase("path.roundTrip", t);
        if (!result.roundTrip.restores) {
            throw new RoundTripFailed();
        }
        return labels;
    }

    /** Every single-valued attribute value of the models, as sorted "element#attribute=value" (numbers as doubles). */
    private List<String> values(Collection<Resource> resources) {
        List<String> list = new ArrayList<>();
        for (Resource r : resources) {
            for (TreeIterator<EObject> it = r.getAllContents(); it.hasNext(); ) {
                EObject o = it.next();
                String element;
                try {
                    element = PathHandles.create(o, backend::handle);
                } catch (RuntimeException noHandle) {
                    element = safeHandle(o);
                }
                for (EAttribute a : o.eClass().getEAllAttributes()) {
                    if (a.isMany() || a.isDerived() || a.isTransient()) {
                        continue;
                    }
                    Object v = o.eGet(a);
                    String text = v instanceof Number ? Double.toString(((Number) v).doubleValue()) : String.valueOf(v);
                    list.add(element + "#" + a.getName() + "=" + text);
                }
            }
        }
        java.util.Collections.sort(list);
        return list;
    }

    /** True if this path realizes the current state in place, from stored derived annotations. */
    private boolean inPlace(Map<String, Number> input) {
        return config.derivedFrom != null && config.derivedFrom.nominal != null
                && config.derivedFrom.nominal.region >= 0 && sameValues(input, nominalInput());
    }

    private static boolean sameValues(Map<String, Number> a, Map<String, Number> b) {
        if (!a.keySet().equals(b.keySet())) {
            return false;
        }
        for (Map.Entry<String, Number> e : a.entrySet()) {
            if (e.getValue().doubleValue() != b.get(e.getKey()).doubleValue()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Writes every derived value of the stored nominal region with its current value and its
     * stored expression as tag, in the VSUM's own models (in the view, an unchanged value is no
     * change and never reaches the VSUM; experiment 1), and adds the region's stored path
     * condition to the path condition.
     */
    private void tagDerivedInPlace(Mode2Backend.Session session, List<Expression> fixed) {
        int region = config.derivedFrom.nominal.region;
        for (String b : config.derivedFrom.regions.get(region).pathConditionData) {
            fixed.add(Exprs.read(b));
        }
        int tagged = 0;
        for (Mode2Result.DerivedAnnotation d : config.derivedFrom.derived) {
            for (Mode2Result.DerivedPiece piece : d.pieces) {
                if (piece.region != region + 1 || piece.expressionData == null) {
                    continue;
                }
                EObject target = session.resolveInVsum(d.element);
                EStructuralFeature f = target == null ? null : target.eClass().getEStructuralFeature(d.attribute);
                if (f == null) {
                    System.out.println("[mode2] derived annotation not found: " + d.element + "#" + d.attribute);
                    continue;
                }
                Tag tag = Tag.of(Exprs.read(piece.expressionData));
                Object v = target.eGet(f);
                Object tv;
                if (v instanceof Integer i) {
                    tv = Tainter.setTag(i.intValue(), tag);
                } else if (v instanceof Float x) {
                    tv = Tainter.setTag(x.floatValue(), tag);
                } else if (v instanceof Double x) {
                    tv = Tainter.setTag(x.doubleValue(), tag);
                } else if (v instanceof Long x) {
                    tv = Tainter.setTag(x.longValue(), tag);
                } else {
                    System.out.println("[mode2] derived annotation of unsupported type: " + d.element + "#" + d.attribute);
                    continue;
                }
                target.eSet(f, tv);
                tagged++;
            }
        }
        System.out.println("[mode2] in place: " + tagged + " derived values tagged, "
                + config.derivedFrom.regions.get(region).pathConditionData.size() + " stored branch decisions");
    }

    /** Attributes whose current value carries a symbolic expression (dependence on an uncertain variable). */
    private List<Mode2Result.Affected> affected(Collection<Resource> resources, Map<String, Expression> whole) {
        return affected(resources, whole, null, null, null);
    }

    /**
     * As above. If plain is given, it receives "model#element#attribute=value" for every
     * single-valued attribute without an expression, except text attributes that contain a
     * number: those go to texts, and tagged receives the value and expression of every tagged
     * attribute (both for the pairwise comparison in mergedRegions).
     */
    private List<Mode2Result.Affected> affected(Collection<Resource> resources, Map<String, Expression> whole,
            List<String> plain, Map<String, String> texts, Map<Double, String> tagged) {
        List<Mode2Result.Affected> list = new ArrayList<>();
        Set<String> sourceKeys = new HashSet<>();
        for (UncertaintySource s : sources) {
            for (UncertaintySource.Member m : s.members) {
                sourceKeys.add(m.handle + "#" + m.attribute);
            }
        }
        for (Resource r : resources) {
            for (TreeIterator<EObject> it = r.getAllContents(); it.hasNext(); ) {
                EObject o = it.next();
                for (EAttribute a : o.eClass().getEAllAttributes()) {
                    if (a.isMany()) {
                        continue;
                    }
                    Object v = o.eGet(a);
                    Expression e = null;
                    if (v instanceof Integer) {
                        e = Symbolicator.getExpression(((Integer) v).intValue());
                    } else if (v instanceof Float) {
                        e = Symbolicator.getExpression(((Float) v).floatValue());
                    } else if (v instanceof Double) {
                        e = Symbolicator.getExpression(((Double) v).doubleValue());
                    } else if (v instanceof Long) {
                        e = Symbolicator.getExpression(((Long) v).longValue());
                    }
                    if (e == null) {
                        if (plain != null && !a.isDerived() && !a.isTransient()) {
                            String key = r.getURI().lastSegment() + "#" + r.getURIFragment(o) + "#" + a.getName();
                            if (v instanceof String && NUMBER.matcher((String) v).find()) {
                                texts.put(key, (String) v);
                            } else {
                                plain.add(key + "=" + (v instanceof Number
                                        ? Double.toString(((Number) v).doubleValue()) : String.valueOf(v)));
                            }
                        }
                        continue;
                    }
                    if (plain != null) {
                        tagged.merge(((Number) v).doubleValue(), Exprs.prefix(e), (x, y) -> x.compareTo(y) <= 0 ? x : y);
                    }
                    String element = safeHandle(o);
                    if (sourceKeys.contains(element + "#" + a.getName())) {
                        continue;
                    }
                    Mode2Result.Affected af = new Mode2Result.Affected();
                    af.element = element;
                    af.attribute = a.getName();
                    af.expression = Exprs.brief(e, 8);
                    list.add(af);
                    String stable;
                    try { // a handle that names the element also without an id (derived annotations)
                        stable = PathHandles.create(o, backend::handle);
                    } catch (RuntimeException noHandle) {
                        stable = element;
                    }
                    whole.put(stable + "#" + a.getName(), e);
                }
            }
        }
        return list;
    }

    // ---------------------------------------------------------------- annotations and structure

    /** Records, for every annotated attribute, what its value carries after this path's propagation. */
    private void checkAnnotations(PathRun p, Mode2Backend.Session session) {
        for (int i = 0; i < annotated.size(); i++) {
            Mode2Result.AnnotationCheck c = annotated.get(i);
            UncertaintySource own = annotatedSource.get(i);
            if (own != null && own.structural()) {
                continue; // a decision, not a value: its effect shows in the structural comparison
            }
            if (own != null && p.input.get(own.label).doubleValue() == own.nominalReal) {
                continue; // not realized on this path (left at its nominal value, untagged)
            }
            EObject element;
            try {
                element = session.resolve(c.element);
            } catch (RuntimeException e) {
                continue; // no handle or element deleted: shows up in the structural comparison
            }
            EStructuralFeature f = element == null ? null : element.eClass().getEStructuralFeature(c.attribute);
            if (f == null) {
                continue;
            }
            Expression e = expressionOf(element.eGet(f));
            java.util.Set<String> vars = Exprs.variables(e);
            String status;
            if (e == null) {
                status = own != null ? "resolved" : "untouched";
            } else if (own != null && vars.equals(java.util.Set.of(own.label))) {
                status = Exprs.brief(e, 12).equals(Exprs.brief(expectedExpression(own, c.element), 12))
                        ? "independent" : "rewritten";
            } else {
                status = "derived";
            }
            p.annotationStates.put(i, new String[] {status, e == null ? null : Exprs.brief(e, 8), String.join(",", vars)});
            if ("rewritten".equals(status)) {
                p.annotationExprs.put(i, e);
            }
        }
    }

    private void summarizeAnnotations(List<PathRun> paths) throws Exception {
        List<String> order = List.of("derived", "resolved", "rewritten", "independent", "untouched");
        for (int i = 0; i < annotated.size(); i++) {
            Mode2Result.AnnotationCheck c = annotated.get(i);
            for (PathRun p : paths) {
                String[] st = p.annotationStates.get(i);
                if (st == null) {
                    continue;
                }
                c.paths.merge(st[0], 1, Integer::sum);
                if (st.length > 2 && !st[2].isEmpty()) {
                    c.dependsOn.addAll(List.of(st[2].split(",")));
                }
                if (c.expression == null && st[1] != null && ("derived".equals(st[0]) || "rewritten".equals(st[0]))) {
                    c.expression = st[1];
                }
            }
            c.status = order.stream().filter(c.paths::containsKey).findFirst().orElse("untouched");
            if ("rewritten".equals(c.status)) {
                // Cheap check (one query per path): is the rewritten value the variable itself
                // on the path's part of the domain? Then the rules wrote it back unchanged.
                UncertaintySource own = annotatedSource.get(i);
                boolean identity = true;
                for (PathRun p : paths) {
                    Expression e = p.annotationExprs.get(i);
                    if (e != null) {
                        identity &= unsat(and(and(domain(), pc(p)),
                                new BinaryOperation(Operator.NE, e, expectedExpression(own, c.element))));
                    }
                }
                c.identityOnDomain = identity;
            }
            result.annotationChecks.add(c);
        }
    }

    /**
     * Derived annotations: one per attribute with a symbolic value on some path, with one piece
     * per such path (= region, same index). The region's branch decisions are stored one by one
     * (each shallow; their conjunction can be too deep for recursive serialization).
     */
    private void derivedAnnotations(List<PathRun> paths) {
        Map<String, Mode2Result.DerivedAnnotation> byKey = new LinkedHashMap<>();
        for (int i = 0; i < paths.size(); i++) {
            PathRun p = paths.get(i);
            Mode2Result.Region r = result.regions.get(i);
            if (!p.derived.isEmpty() && r.pathConditionData.isEmpty()) {
                for (Expression b : p.branches) {
                    r.pathConditionData.add(writeOrNull(b));
                }
            }
            for (Map.Entry<String, Expression> e : p.derived.entrySet()) {
                Mode2Result.DerivedAnnotation d = byKey.computeIfAbsent(e.getKey(), k -> {
                    Mode2Result.DerivedAnnotation n = new Mode2Result.DerivedAnnotation();
                    int h = k.lastIndexOf('#');
                    n.element = k.substring(0, h);
                    n.attribute = k.substring(h + 1);
                    return n;
                });
                Mode2Result.DerivedPiece piece = new Mode2Result.DerivedPiece();
                piece.region = i + 1;
                piece.expression = Exprs.prefix(e.getValue());
                piece.expressionData = writeOrNull(e.getValue());
                d.sources.addAll(Exprs.variables(e.getValue()));
                d.pieces.add(piece);
            }
        }
        result.derived.addAll(byKey.values());
    }

    /** Serialized form, or null if the expression is too deep for Java serialization. */
    private static String writeOrNull(Expression e) {
        try {
            return Exprs.write(e);
        } catch (StackOverflowError deep) {
            return null;
        }
    }

    /** The tag the realization gave this annotated element's attribute (variable, or nominal_i + δ). */
    private static Expression expectedExpression(UncertaintySource s, String handle) {
        if (!s.real) {
            return var(s);
        }
        for (UncertaintySource.Member m : s.members) {
            if (m.handle.equals(handle)) {
                return memberExpression(s, m);
            }
        }
        return var(s);
    }

    private static Expression expressionOf(Object v) {
        if (v instanceof Integer) {
            return Symbolicator.getExpression(((Integer) v).intValue());
        } else if (v instanceof Float) {
            return Symbolicator.getExpression(((Float) v).floatValue());
        } else if (v instanceof Double) {
            return Symbolicator.getExpression(((Double) v).doubleValue());
        } else if (v instanceof Long) {
            return Symbolicator.getExpression(((Long) v).longValue());
        }
        return null;
    }

    /** Multiset of the elements of the models, keyed by "EClass handle" (uncertainty model excluded). */
    private Map<String, Integer> structure(Collection<Resource> resources) {
        Map<String, Integer> m = new java.util.TreeMap<>();
        for (Resource r : resources) {
            for (TreeIterator<EObject> it = r.getAllContents(); it.hasNext(); ) {
                EObject o = it.next();
                if (!backend.inStructure(o)) {
                    continue;
                }
                String h = safeHandle(o);
                String key = h.equals(o.eClass().getName()) ? h : o.eClass().getName() + " " + h;
                m.merge(key, 1, Integer::sum);
            }
        }
        return m;
    }

    private void diffStructure(Mode2Result.Region r, Map<String, Integer> path) {
        if (nominalStructure.isEmpty()) {
            return;
        }
        Set<String> keys = new java.util.TreeSet<>(path.keySet());
        keys.addAll(nominalStructure.keySet());
        for (String k : keys) {
            int d = path.getOrDefault(k, 0) - nominalStructure.getOrDefault(k, 0);
            for (int j = 0; j < Math.abs(d); j++) {
                (d > 0 ? r.elementsAdded : r.elementsRemoved).add(k);
            }
        }
    }

    /** Elements whose count differs between the paths' committed models (UCM10 step 2). */
    private void varyingStructure(List<PathRun> paths) {
        Set<String> keys = new java.util.TreeSet<>();
        for (PathRun p : paths) {
            keys.addAll(p.structure.keySet());
        }
        for (String k : keys) {
            Set<Integer> counts = new HashSet<>();
            for (PathRun p : paths) {
                counts.add(p.structure.getOrDefault(k, 0));
            }
            if (counts.size() > 1) {
                result.elementsVaryingBetweenRegions.add(k);
            }
        }
        int n = result.nominal.region;
        if (n >= 0 && n < paths.size()) {
            Mode2Result.Region r = result.regions.get(n);
            result.nominal.structureDiffers = !r.elementsAdded.isEmpty() || !r.elementsRemoved.isEmpty();
        }
    }

    /** Probability of the single nominal point: 0 as soon as one variable is real (measure zero). */
    private double nominalPointProbability() {
        return sources.stream().anyMatch(x -> x.real) ? 0.0 : 1 / domainSize();
    }

    private double domainSize() {
        double n = 1;
        for (UncertaintySource s : sources) {
            n *= s.max - s.min + 1;
        }
        return n;
    }

    // ---------------------------------------------------------------- regions and solver

    /** The region of a path; marked approximate if a check of its extent ended UNKNOWN or ERROR. */
    private Mode2Result.Region region(PathRun p) throws Exception {
        int u0 = solver.unknowns;
        Mode2Result.Region r = regionChecked(p);
        int u = solver.unknowns - u0;
        if (u > 0) {
            r.approximate = true;
            String why = u + " solver check(s) of the extent ended UNKNOWN or ERROR (no claim made from them)";
            r.approximateReason = r.approximateReason == null ? why : r.approximateReason + "; " + why;
        }
        return r;
    }

    private Mode2Result.Region regionChecked(PathRun p) throws Exception {
        solver.role = "region.box";
        Mode2Result.Region r = new Mode2Result.Region();
        r.representative.putAll(p.input);
        r.verdicts.putAll(p.verdicts);
        r.consistent = p.verdicts.values().stream().allMatch(Boolean::booleanValue);
        for (Expression b : p.branches) {
            r.pathCondition.add(Exprs.brief(b, 10));
            r.pathConditionFull.add(Exprs.prefix(b));
        }
        r.affected.addAll(p.affected);
        if (!config.extents) {
            r.extentType = "none";
            markApproximate(r, p);
            return r;
        }
        Expression pc = and(domain(), pc(p));
        Expression box = null;
        for (UncertaintySource s : sources) {
            if (s.real) {
                Mode2Result.RealInterval iv = realBounds(pc, s);
                r.realIntervals.put(s.label, iv);
                box = and(box, realBox(s, iv));
                continue;
            }
            int lo;
            int hi;
            // Default: binary search. On a warm solver it beat Z3 Optimize in our measurements
            // (1.3 s vs 2.5 s for all queries; Optimize is slow on the nonlinear path conditions);
            // Optimize needs two calls whatever the width, so it wins for wide domains.
            boolean search = !"optimize".equals(System.getProperty("mode2.bounds"));
            solver.role = "bound.intOptimize";
            Mode2Solver.Result b = search ? null : solver.bounds(pc, s.label);
            solver.role = "bound.intSearch";
            if (b != null && b.sat()) {
                lo = Integer.parseInt(b.model.get("min"));
                hi = Integer.parseInt(b.model.get("max"));
            } else {
                // optimizer failed (an ERROR status): binary search with plain checks
                if (b != null) {
                    System.out.println("[mode2] optimizer bounds failed (" + b.status + "), binary search for " + s.label);
                }
                lo = bound(pc, s, true);
                hi = bound(pc, s, false);
            }
            r.intervals.put(s.label, new int[] {lo, hi});
            box = and(box, and(ge(s, lo), le(s, hi)));
        }
        solver.role = "region.box";
        boolean pcInBox = box == null || unsat(and(pc, not(box)));
        boolean boxInPc = box == null || unsat(and(and(domain(), box), not(pc)));
        r.extentType = pcInBox && boxInPc ? "box" : "predicate";
        if ("box".equals(r.extentType)) {
            double share = 1;
            for (UncertaintySource s : sources) {
                share *= s.real ? r.realIntervals.get(s.label).length() / (s.maxReal - s.minReal)
                        : (double) (r.intervals.get(s.label)[1] - r.intervals.get(s.label)[0] + 1) / (s.max - s.min + 1);
            }
            r.probability = share;
        } else if (!r.realIntervals.isEmpty() && !r.intervals.isEmpty()) {
            solver.role = "region.slice";
            slices(r, pc, p);
        }
        markApproximate(r, p);
        return r;
    }

    /**
     * Marks the region approximate if its path condition may be incomplete or imprecise: an
     * overflow on a symbolic value, an exception swallowed in a listener hook (GAPS.md D3), or a
     * BigDecimal tag lost from Galette's identity table (GAPS.md D6).
     */
    private static void markApproximate(Mode2Result.Region r, PathRun p) {
        List<String> reasons = new ArrayList<>();
        if (p.overflows > 0) {
            reasons.add(p.overflows + " overflow(s) on symbolic values, first: " + p.overflow);
        }
        if (p.hookFailures > 0) {
            reasons.add(p.hookFailures + " exception(s) in listener hooks, first: " + p.hookFailure);
        }
        if (p.bigDecimalEvictions > 0) {
            reasons.add(p.bigDecimalEvictions + " BigDecimal tag(s) evicted from Galette's table");
        }
        if (!reasons.isEmpty()) {
            r.approximate = true;
            r.approximateReason = String.join("; ", reasons);
        }
    }

    /**
     * Bounds of a real variable within pc, with open or closed ends: Z3 Optimize (exact for linear
     * path conditions); if it fails (nonlinear), bisection to a tolerance, marked approximate. The
     * bounds only serve display and probabilities; exploration uses the path condition (concepts 16).
     */
    private Mode2Result.RealInterval realBounds(Expression pc, UncertaintySource s) throws Exception {
        if (!Exprs.variables(pc).contains(s.label)) {
            // the variable does not occur (e.g. a CPR overwrote the attribute): whole domain
            return new Mode2Result.RealInterval(s.minReal, false, s.maxReal, false);
        }
        if (Exprs.nonlinear(pc)) {
            // Optimize is unreliable or hangs on nonlinear conditions (observed 2026-11-09)
            double tol = (s.maxReal - s.minReal) * Double.parseDouble(System.getProperty("mode2.bisectTolerance", "1e-5"));
            Mode2Result.RealInterval iv = new Mode2Result.RealInterval(
                    bisect(pc, s, true, tol), false, bisect(pc, s, false, tol), false);
            iv.approximate = true;
            return iv;
        }
        // Optimize on the closure (Exprs.closure: Z3 4.8.14 gets strict real suprema wrong), then
        // verify on the original condition and decide each end's openness there.
        // Tightness and openness are decided by the solver with Z3's exact optimum: the decimal
        // (e.g. 0.3333333333 for 1/3) lies inside the interval (concept 21).
        solver.role = "bound.realOptimize";
        Mode2Solver.Result b = solver.bounds(Exprs.closure(pc), s.label, pc);
        if (b != null && b.sat() && b.model.get("min") != null && b.model.get("max") != null) {
            String minText = b.model.get("min");
            String maxText = b.model.get("max");
            double lo = Double.parseDouble(minText.replace("?", "")); // "?" marks a truncated decimal
            double hi = Double.parseDouble(maxText.replace("?", ""));
            if ("true".equals(b.model.get("tight"))) {
                Mode2Result.RealInterval iv = new Mode2Result.RealInterval(lo, "true".equals(b.model.get("minOpen")),
                        hi, "true".equals(b.model.get("maxOpen")));
                iv.rounded = minText.contains("?") || maxText.contains("?");
                if ("unknown".equals(b.model.get("minOpen")) || "unknown".equals(b.model.get("maxOpen"))) {
                    iv.approximate = true; // openness not decided (UNKNOWN); reported closed
                }
                return iv;
            }
            System.out.println("[mode2] optimizer bounds not tight for " + s.label + ", bisection");
        } else {
            System.out.println("[mode2] optimizer bounds failed (" + (b == null ? "null" : b.status) + "), bisection for " + s.label);
        }
        double tol = (s.maxReal - s.minReal) * Double.parseDouble(System.getProperty("mode2.bisectTolerance", "1e-5"));
        Mode2Result.RealInterval iv = new Mode2Result.RealInterval(
                bisect(pc, s, true, tol), false, bisect(pc, s, false, tol), false);
        iv.approximate = true;
        return iv;
    }

    /**
     * Smallest (lower) or largest real value of s within pc, to tolerance tol. Each step has its
     * own time limit ({@code mode2.bisectTimeoutMs}, default 2 s); an UNKNOWN step keeps the outer
     * bound, so the extent is over-approximated, never cut (the interval is marked approximate).
     */
    private double bisect(Expression pc, UncertaintySource s, boolean lower, double tol) throws Exception {
        int limit = Integer.getInteger("mode2.bisectTimeoutMs", 2000);
        solver.role = "bound.bisect";
        double a = s.minReal;
        double b = s.maxReal;
        while (b - a > tol) {
            double m = (a + b) / 2;
            if (lower) {
                if (!"UNSATISFIABLE".equals(solver.check(and(pc, cmp(s, Operator.LE, m)), limit).status)) {
                    b = m;
                } else {
                    a = m;
                }
            } else {
                if (!"UNSATISFIABLE".equals(solver.check(and(pc, cmp(s, Operator.GE, m)), limit).status)) {
                    a = m;
                } else {
                    b = m;
                }
            }
        }
        return lower ? a : b;
    }

    private static Expression realBox(UncertaintySource s, Mode2Result.RealInterval iv) {
        return and(cmp(s, iv.loOpen ? Operator.GT : Operator.GE, iv.lo), cmp(s, iv.hiOpen ? Operator.LT : Operator.LE, iv.hi));
    }

    /**
     * Exact description of a predicate region over integer and real variables: for every
     * combination of integer values in the region's hull that the path condition admits, the
     * real intervals. Exact if each slice is the product of its intervals (checked); then the
     * region's probability is the sum over slices of their real shares, weighted by the integer
     * combinations' share. Skipped above 2000 combinations.
     */
    private void slices(Mode2Result.Region r, Expression pc, PathRun p) throws Exception {
        // Slice only over integer variables that share a branch constraint with a real variable
        // (an integer variable that only occurs in comparisons without a real variable is not sliced);
        // the exactness check below covers the others over their whole domain.
        Set<String> realLabels = new HashSet<>();
        sources.stream().filter(x -> x.real).forEach(x -> realLabels.add(x.label));
        Set<String> coupled = new HashSet<>();
        for (Expression b : p.branches) {
            Set<String> vars = Exprs.variables(b);
            if (vars.stream().anyMatch(realLabels::contains)) {
                coupled.addAll(vars);
            }
        }
        List<UncertaintySource> ints = sources.stream().filter(x -> !x.real && coupled.contains(x.label)).toList();
        long combinations = 1;
        for (UncertaintySource s : ints) {
            combinations *= r.intervals.get(s.label)[1] - r.intervals.get(s.label)[0] + 1;
        }
        if (combinations > 2000) {
            return;
        }
        double intDomain = 1;
        for (UncertaintySource s : ints) {
            intDomain *= s.max - s.min + 1;
        }
        double probability = 0;
        boolean exact = true;
        int[] at = new int[ints.size()];
        for (int k = 0; k < ints.size(); k++) {
            at[k] = r.intervals.get(ints.get(k).label)[0];
        }
        for (long c = 0; c < combinations; c++) {
            Expression fixedPc = pc;
            Mode2Result.Slice sl = new Mode2Result.Slice();
            for (int k = 0; k < ints.size(); k++) {
                fixedPc = and(fixedPc, new BinaryOperation(Operator.EQ, var(ints.get(k)), new IntConstant(at[k])));
                sl.at.put(ints.get(k).label, at[k]);
            }
            if (sat(fixedPc)) {
                Expression box = null;
                double share = 1;
                for (UncertaintySource s : sources) {
                    if (s.real) {
                        Mode2Result.RealInterval iv = realBounds(fixedPc, s);
                        sl.real.put(s.label, iv);
                        box = and(box, realBox(s, iv));
                        share *= iv.length() / (s.maxReal - s.minReal);
                        exact &= !iv.approximate;
                    }
                }
                Expression fixedDomain = domain();
                for (int k = 0; k < ints.size(); k++) {
                    fixedDomain = and(fixedDomain, new BinaryOperation(Operator.EQ, var(ints.get(k)), new IntConstant(at[k])));
                }
                exact &= unsat(and(and(fixedDomain, box), not(pc))); // the slice is exactly its intervals
                probability += share / intDomain;
                r.slices.add(sl);
            }
            for (int k = ints.size() - 1; k >= 0; k--) { // next combination
                if (++at[k] <= r.intervals.get(ints.get(k).label)[1]) {
                    break;
                }
                at[k] = r.intervals.get(ints.get(k).label)[0];
            }
        }
        if (exact) {
            r.probability = probability;
        } else {
            r.slices.clear(); // not exact: the reported intervals would claim more than they are
        }
    }

    /**
     * Evaluates the nominal state on the unchanged model and compares it with the region that
     * contains the nominal point. Different verdicts mean the nominal state is not a fixpoint of
     * the CPRs; the nominal point then becomes a region of its own. A nominal point outside the
     * annotated domain is only reported in {@link Mode2Result.Nominal#outsideDomain}.
     */
    private void nominalCheck(List<PathRun> paths) throws Exception {
        Map<String, Number> nominal = new LinkedHashMap<>();
        for (UncertaintySource s : sources) {
            nominal.put(s.label, s.nominalValue());
        }
        Map<String, Boolean> verdicts = new LinkedHashMap<>();
        try (Mode2Backend.Session session = backend.checkout()) {
            if (!config.incomingChanges.isEmpty()) {
                // nominal realization plus the incoming change
                apply(session, config.incomingChanges);
                session.commit();
            }
            Collection<Resource> resources = sources.isEmpty() ? List.of() : session.resources();
            verdicts.putAll(session.evaluate(resources, nominalTiming()));
            nominalStructure = structure(resources);
        }
        Mode2Result.Nominal n = result.nominal;
        n.values.putAll(nominal);
        n.verdicts.putAll(verdicts);
        n.consistent = verdicts.values().stream().allMatch(Boolean::booleanValue);
        if (!sat(and(domain(), point(nominal)))) {
            // The nominal state is not a realization of the uncertainty: no region, no probability.
            n.outsideDomain = true;
            n.fixpointConfirmed = false;
            return;
        }
        for (int i = 0; i < paths.size(); i++) {
            if (sat(and(and(domain(), pc(paths.get(i))), point(nominal)))) {
                n.region = i;
                break;
            }
        }
        n.fixpointConfirmed = n.region >= 0 && result.regions.get(n.region).verdicts.equals(verdicts);
        if (!n.fixpointConfirmed) {
            if (n.region >= 0) {
                Mode2Result.Region from = result.regions.get(n.region);
                from.excludesNominal = true;
                from.extentType = "predicate"; // a box minus one point
                if (from.probability != null) {
                    from.probability -= nominalPointProbability();
                }
            }
            Mode2Result.Region point = new Mode2Result.Region();
            point.extentType = "box";
            for (UncertaintySource s : sources) {
                if (s.real) {
                    point.realIntervals.put(s.label, new Mode2Result.RealInterval(s.nominalReal, false, s.nominalReal, false));
                } else {
                    point.intervals.put(s.label, new int[] {s.nominal, s.nominal});
                }
            }
            point.representative.putAll(nominal);
            point.verdicts.putAll(verdicts);
            point.consistent = n.consistent;
            point.pathCondition.add("nominal state (unchanged model)");
            point.probability = nominalPointProbability();
            result.regions.add(point);
            n.region = result.regions.size() - 1;
        }
    }

    /** Smallest (lower) or largest value of s within pc, by binary search with the solver. */
    private int bound(Expression pc, UncertaintySource s, boolean lower) throws Exception {
        int a = s.min;
        int b = s.max;
        while (a < b) {
            if (lower) {
                int m = Math.floorDiv(a + b, 2);
                if (possible(and(pc, le(s, m)))) { // UNKNOWN keeps the outer bound
                    b = m;
                } else {
                    a = m + 1;
                }
            } else {
                int m = Math.floorDiv(a + b + 1, 2);
                if (possible(and(pc, ge(s, m)))) {
                    a = m;
                } else {
                    b = m - 1;
                }
            }
        }
        return a;
    }

    private boolean covered(List<PathRun> paths, Map<String, Number> input) throws Exception {
        Expression point = point(input);
        String role = solver.role;
        solver.role = "covered";
        try {
            for (PathRun p : paths) {
                if (sat(and(and(domain(), pc(p)), point))) {
                    return true;
                }
            }
            return false;
        } finally {
            solver.role = role;
        }
    }

    /** A domain point outside all explored regions, or null if the regions cover the domain. */
    private Map<String, Number> uncoveredPoint(List<PathRun> paths) throws Exception {
        Expression outside = domain();
        for (PathRun p : paths) {
            outside = and(outside, not(pc(p)));
        }
        rolePrefix = "coverage";
        solver.context = "paths=" + paths.size();
        return solvePreferringNonNominal(outside);
    }

    /**
     * A solution of q whose variables differ from their nominal values wherever q allows it
     * (representative rule, entry 3). First all variables at once; if q pins one of them to its
     * nominal value (a structural decision fixed at "exists" by the flipped path's prefix, or a
     * value recorded as {@code x == nominal}), the others are still kept away from theirs,
     * greedily one by one. Before the structural sources this fell back to any solution, which
     * re-ran the unchanged nominal model as a path of its own (CPS-5, 2026-12-05).
     * <p>
     * The greedy step is skipped when q itself is proved unsatisfiable, the common case for a
     * flipped branch that its prefix already decides: there it only repeated UNSAT queries
     * (2 instead of k+2 queries per such flip, experiment H, 2026-12-06). UNKNOWN and ERROR prove
     * nothing, so they still take the greedy step as before; the returned input is the same in
     * every case.
     */
    private Map<String, Number> solvePreferringNonNominal(Expression q) throws Exception {
        lastProvedUnsat = false;
        Expression prefer = preferNonNominal();
        if (prefer == null) {
            solver.role = rolePrefix + ".plain";
            Mode2Solver.Result r = solver.check(q);
            lastProvedUnsat = r.unsat();
            return r.sat() ? input(r) : null;
        }
        solver.role = rolePrefix + ".nonNominal";
        Mode2Solver.Result first = solver.check(and(q, prefer));
        if (first.sat()) {
            return input(first);
        }
        solver.role = rolePrefix + ".plain";
        if (first.unsat() && unsat(q)) {
            lastProvedUnsat = true;
            return null;
        }
        Expression acc = q;
        solver.role = rolePrefix + ".greedy";
        for (UncertaintySource s : sources) {
            if (s.hasAlternatives()) {
                Expression t = and(acc, new BinaryOperation(Operator.NE, var(s), constant(s, s.nominalValue())));
                if (sat(t)) {
                    acc = t;
                }
            }
        }
        solver.role = rolePrefix + ".final";
        Mode2Solver.Result last = solver.check(acc);
        lastProvedUnsat = acc == q && last.unsat();
        return last.sat() ? input(last) : null;
    }

    /** Role prefix of the queries of {@link #solvePreferringNonNominal}: "flip" or "coverage". */
    private String rolePrefix = "flip";
    /** Whether the last call of {@link #solvePreferringNonNominal} proved its query unsatisfiable (null alone also follows from UNKNOWN). */
    private boolean lastProvedUnsat;

    private Map<String, Number> nominalInput() {
        Map<String, Number> in = new LinkedHashMap<>();
        for (UncertaintySource s : sources) {
            in.put(s.label, s.nominalValue());
        }
        return in;
    }

    private Map<String, Number> initialInput() {
        Map<String, Number> in = new LinkedHashMap<>();
        for (UncertaintySource s : sources) {
            if (s.real) {
                in.put(s.label, s.nominalReal != s.minReal ? s.minReal : s.maxReal);
            } else {
                in.put(s.label, s.nominal != s.min ? s.min : s.max);
            }
        }
        return in;
    }

    private Map<String, Number> solve(Expression q) throws Exception {
        Mode2Solver.Result r = solver.check(q);
        return r.sat() ? input(r) : null;
    }

    /** The input that a SAT answer's model assigns; sources missing from the model keep their nominal value. */
    private Map<String, Number> input(Mode2Solver.Result r) {
        Map<String, Number> in = new LinkedHashMap<>();
        for (UncertaintySource s : sources) {
            String v = r.model.get(s.label);
            if (v == null) {
                in.put(s.label, s.nominalValue());
            } else if (s.real) {
                in.put(s.label, Double.parseDouble(v.replace("?", ""))); // RatNum.toDecimalString marks truncation
            } else {
                in.put(s.label, Integer.parseInt(v));
            }
        }
        return in;
    }

    /** Regions grouped by identical verdicts, in order of first occurrence (for display). */
    /** A decimal number inside a text, not directly after a letter, digit, dot or underscore (so not inside an identifier). */
    private static final java.util.regex.Pattern NUMBER = java.util.regex.Pattern.compile(
            "(?<![\\w.])[-+]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][-+]?\\d+)?(?![\\w.])");

    private static String digest(List<String> lines) {
        java.util.Collections.sort(lines);
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            for (String l : lines) {
                md.update(l.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                md.update((byte) 0);
            }
            return java.util.HexFormat.of().formatHex(md.digest());
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Regions that map every realization to the target models in the same way: equal verdicts,
     * equal expressions of the affected attributes, equal values of all other attributes and equal
     * structure. Their path conditions differ only in branches without an effect on the models,
     * for example the branch of a CPR that writes a value only if it differs from the stored one.
     * The comparison of the expressions is textual, so equal mappings written differently stay apart.
     */
    private void mergedRegions(List<PathRun> paths) {
        int n = result.regions.size();
        int[] group = new int[n];
        String[] key = new String[n];
        for (int i = 0; i < n; i++) {
            group[i] = i;
            if (i < paths.size()) {
                PathRun p = paths.get(i);
                List<String> parts = new ArrayList<>();
                for (Map.Entry<String, Expression> e : p.derived.entrySet()) {
                    parts.add(e.getKey() + "=" + Exprs.prefix(e.getValue()));
                }
                java.util.Collections.sort(parts);
                key[i] = new java.util.TreeMap<>(result.regions.get(i).verdicts) + "|" + parts + "|" + p.plainState + "|"
                        + new java.util.TreeMap<>(p.structure);
            }
        }
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < i; j++) {
                if (group[j] == j && key[i] != null && key[i].equals(key[j]) && sameTexts(paths.get(i), paths.get(j))) {
                    group[i] = j; // j is the first member of its group
                    break;
                }
            }
        }
        Map<Integer, Mode2Result.MergedRegion> merged = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            Mode2Result.Region r = result.regions.get(i);
            Mode2Result.MergedRegion m = merged.computeIfAbsent(group[i], k -> {
                Mode2Result.MergedRegion fresh = new Mode2Result.MergedRegion();
                fresh.verdicts.putAll(r.verdicts);
                fresh.consistent = r.consistent;
                return fresh;
            });
            m.regions.add(i);
            if (m.probability != null || m.regions.size() == 1) {
                m.probability = r.probability == null ? null : (m.probability == null ? 0 : m.probability) + r.probability;
            }
        }
        result.mergedRegions.addAll(merged.values());
    }

    /**
     * Text attributes of two paths: equal, or different only in numbers that show the value of
     * a tagged attribute with the same expression in both paths (a number stored as text, for
     * example a Simulink parameter "0.15" or a label "Radius: 0.15"). Matched by value, and only
     * where the texts differ, so that a constant that happens to equal a tagged value of one
     * path does not count.
     */
    private static boolean sameTexts(PathRun p, PathRun q) {
        if (!p.texts.keySet().equals(q.texts.keySet())) {
            return false;
        }
        for (Map.Entry<String, String> e : p.texts.entrySet()) {
            String other = q.texts.get(e.getKey());
            if (!e.getValue().equals(other)
                    && !template(e.getValue(), p.taggedValues).equals(template(other, q.taggedValues))) {
                return false;
            }
        }
        return true;
    }

    private static String template(String text, Map<Double, String> tagged) {
        java.util.regex.Matcher m = NUMBER.matcher(text);
        StringBuilder template = new StringBuilder();
        while (m.find()) {
            String expression = null;
            try {
                expression = tagged.get(Double.valueOf(m.group()));
            } catch (NumberFormatException notANumber) {
                // keep the text
            }
            m.appendReplacement(template, java.util.regex.Matcher.quoteReplacement(
                    expression != null ? "<" + expression + ">" : m.group()));
        }
        m.appendTail(template);
        return template.toString();
    }

    private void verdictClasses() {
        Map<Map<String, Boolean>, Mode2Result.VerdictClass> classes = new LinkedHashMap<>();
        for (int i = 0; i < result.regions.size(); i++) {
            Mode2Result.Region r = result.regions.get(i);
            Mode2Result.VerdictClass c = classes.computeIfAbsent(new LinkedHashMap<>(r.verdicts), v -> {
                Mode2Result.VerdictClass n = new Mode2Result.VerdictClass();
                n.verdicts.putAll(v);
                n.consistent = r.consistent;
                return n;
            });
            c.regions.add(i);
            if (c.probability != null || c.regions.size() == 1) {
                c.probability = r.probability == null ? null : (c.probability == null ? 0 : c.probability) + r.probability;
            }
        }
        result.verdictClasses.addAll(classes.values());
    }

    /** Region of every requested point (see {@link Options#points}); -1 outside the annotated domain. */
    private void classify(List<PathRun> paths) throws Exception {
        Expression dom = domain();
        Map<String, Number> nominal = new LinkedHashMap<>();
        for (UncertaintySource s : sources) {
            nominal.put(s.label, s.nominalValue());
        }
        for (Map<String, Number> requested : config.points) {
            Map<String, Number> full = new LinkedHashMap<>();
            for (UncertaintySource s : sources) {
                Number v = requested.get(s.label);
                full.put(s.label, v == null ? s.nominalValue() : v);
            }
            Mode2Result.PointRegion pr = new Mode2Result.PointRegion();
            pr.values.putAll(full);
            for (String k : requested.keySet()) {
                if (!full.containsKey(k)) {
                    pr.ignored.add(k);
                }
            }
            if (!result.nominal.fixpointConfirmed && full.equals(nominal)) {
                pr.region = result.nominal.region;
            } else if (sat(and(dom, point(full)))) {
                int u0 = solver.unknowns;
                for (int i = 0; i < paths.size(); i++) {
                    if (sat(and(and(dom, pc(paths.get(i))), point(full)))) {
                        pr.region = i;
                        break;
                    }
                }
                pr.undecided = pr.region < 0 && solver.unknowns > u0; // a region check ended UNKNOWN or ERROR
                pr.unexplored = pr.region < 0 && !pr.undecided; // in the domain, but the exploration stopped before reaching it
            }
            pr.consistent = pr.region >= 0 && result.regions.get(pr.region).consistent;
            result.points.add(pr);
        }
    }

    /** Proved unsatisfiable; UNKNOWN and ERROR prove nothing (concept 21). */
    private boolean unsat(Expression e) throws Exception {
        return solver.check(e).unsat();
    }

    /** Not proved unsatisfiable: SAT, UNKNOWN or ERROR (searches keep the outer bound on it). */
    private boolean possible(Expression e) throws Exception {
        return !unsat(e);
    }

    private boolean sat(Expression e) throws Exception {
        return solver.check(e).sat();
    }

    private Expression domain() {
        Expression d = null;
        for (UncertaintySource s : sources) {
            d = s.real ? and(d, and(ge(s, s.minReal), le(s, s.maxReal))) : and(d, and(ge(s, s.min), le(s, s.max)));
        }
        return d == null ? new BinaryOperation(Operator.EQ, new IntConstant(0), new IntConstant(0)) : d;
    }

    private Expression preferNonNominal() {
        Expression d = null;
        for (UncertaintySource s : sources) {
            if (s.hasAlternatives()) {
                d = and(d, new BinaryOperation(Operator.NE, var(s), constant(s, s.nominalValue())));
            }
        }
        return d;
    }

    private Expression point(Map<String, Number> input) {
        Expression d = null;
        for (UncertaintySource s : sources) {
            d = and(d, new BinaryOperation(Operator.EQ, var(s), constant(s, input.get(s.label))));
        }
        return d;
    }

    private static Expression pc(PathRun p) {
        return conj(p.branches, p.branches.size());
    }

    /** Bounded integer variable (Z3 Int with the annotation's domain), as Knarr's symbolicInRange creates it. */
    private static Expression var(UncertaintySource s) {
        return s.real ? new RealVariable(s.label, s.minReal, s.maxReal) : new IntVariable(s.label, s.min, s.max);
    }

    private static Expression constant(UncertaintySource s, Number v) {
        return s.real ? new RealConstant(v.doubleValue()) : new IntConstant(v.intValue());
    }

    /** Tag expression of a real source's member: {@code nominal_i + δ} for a shift, else the variable. */
    private static Expression memberExpression(UncertaintySource s, UncertaintySource.Member m) {
        return s.offset ? new BinaryOperation(Operator.ADD, new RealConstant(m.nominal), var(s)) : var(s);
    }

    private static Expression ge(UncertaintySource s, Number v) {
        return new BinaryOperation(Operator.GE, var(s), constant(s, v));
    }

    private static Expression cmp(UncertaintySource s, Operator op, double v) {
        return new BinaryOperation(op, var(s), constant(s, v));
    }

    private static Expression le(UncertaintySource s, Number v) {
        return new BinaryOperation(Operator.LE, var(s), constant(s, v));
    }

    private static Expression not(Expression e) {
        return e == null ? null : new UnaryOperation(Operator.NOT, e);
    }

    private static Expression and(Expression a, Expression b) {
        return a == null ? b : (b == null ? a : new BinaryOperation(Operator.AND, a, b));
    }

    private static Expression conj(List<Expression> es, int upTo) {
        Expression acc = null;
        for (int i = 0; i < upTo; i++) {
            acc = and(acc, es.get(i));
        }
        return acc;
    }
}
