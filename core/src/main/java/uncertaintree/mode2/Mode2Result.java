package uncertaintree.mode2;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Result of one Mode-2 analysis; public fields so that it serializes to JSON as is.
 * This is the contract towards a demonstrator UI (decided 2026-11-08: the UI is built by
 * the demonstrator team).
 */
public final class Mode2Result {
    public String scenario;
    public List<Source> sources = new ArrayList<>();
    /** Uncertainties that Mode 2 does not treat symbolically (kept at their nominal value). */
    public List<String> unsupported = new ArrayList<>();
    /**
     * Constraints the backend could not evaluate (compile or evaluation error), with the message. Such a
     * constraint counts as violated in the verdicts; this list tells the engineer that the verdict is an error.
     */
    public List<String> evaluationErrors = new ArrayList<>();
    public List<Region> regions = new ArrayList<>();
    public Nominal nominal = new Nominal();
    /**
     * How Region#probability is computed. The uncertainty metamodel has no distribution for an
     * integer range, so every integer point of a source's domain is taken as equally likely and the
     * sources as independent (the same weighting as counting Mode 1's states).
     */
    public String probabilityModel = "uniform over each source's integer domain, sources independent";
    /**
     * Elements ("EClass handle") whose number differs between the regions' committed models:
     * candidates for existence annotations (architecture doc, UCM10 step 2). Empty when all
     * regions have the same elements, even if they differ from the nominal state (see
     * Region#elementsAdded).
     */
    public List<String> elementsVaryingBetweenRegions = new ArrayList<>();
    /** Per annotated attribute (symbolic or not): what the rules did with it on the explored paths. */
    public List<AnnotationCheck> annotationChecks = new ArrayList<>();
    /** Set when option roundTrip executed a representative at a current value. */
    public RoundTrip roundTrip;

    public static final class RoundTrip {
        /** Paths that used a round trip. */
        public int paths;
        /** False if the models after a round trip differed from the models before it. */
        public boolean restores = true;
        /** Paths executed again without a round trip, because the round trip did not restore the models. */
        public int fallbacks;
        /** Up to 20 differences ("before only: ..." / "after only: ..."). */
        public List<String> differences = new ArrayList<>();
    }

    /** Set by Mode2Analysis.revalidate: whether the regions of an earlier analysis were reused. */
    public Revalidation revalidation;

    public static final class Revalidation {
        /** True if every stored region's representative took the stored path again: regions and extents are the stored ones, verdicts are new. */
        public boolean reused;
        /** 1-based index of the first stored region whose path condition changed (0 = none). */
        public int changedRegion;
        public String reason;
        /** Concrete executions spent on the revalidation (one per stored region, plus the current state). */
        public int executions;
        public long millis;
        /** Stored regions whose verdicts differ from the stored ones. */
        public List<Integer> regionsWithNewVerdicts = new ArrayList<>();
    }

    /** Derived annotations (option derivedAnnotations; docs/derived-uncertainty.md). */
    public List<DerivedAnnotation> derived = new ArrayList<>();

    /** An attribute whose value depends on symbolic inputs, with its expression per region. */
    public static final class DerivedAnnotation {
        public String element;
        public String attribute;
        /** The symbolic inputs its expressions mention. */
        public java.util.Set<String> sources = new java.util.TreeSet<>();
        /** One piece per region in which the attribute carries an expression. */
        public List<DerivedPiece> pieces = new ArrayList<>();
    }

    public static final class DerivedPiece {
        /** 1-based index into regions; the region's pathConditionData holds its condition. */
        public int region;
        /** The whole expression in prefix form, for reading. */
        public String expression;
        /** The expression as read-back data (Exprs.write), or null if too deep to serialize. */
        public String expressionData;
    }
    /**
     * Regions with identical verdicts, merged for display: paths often differ by branches that
     * change no verdict (a rounding guard, a part the invariants exempt), so several regions can
     * form one verdict class. The regions stay (points refer to their indices).
     */
    public List<VerdictClass> verdictClasses = new ArrayList<>();

    /** Regions with identical verdicts; probability is their sum where every region has one. */
    /**
     * The regions grouped by their mapping to the target models (Mode2Analysis.mergedRegions):
     * the members of a group have equal verdicts, equal expressions of the affected attributes
     * and equal other attribute values. This is the partition reported to the engineer. The
     * regions themselves stay one per executed path.
     */
    public List<MergedRegion> mergedRegions = new ArrayList<>();
    /** Solver checks of the merge: queries, proved equal, not proved (with the first notes). */
    public RegionMerge.Stats mergeChecks;

    public static final class MergedRegion {
        public Map<String, Boolean> verdicts = new LinkedHashMap<>();
        public boolean consistent;
        /** Indices into regions. The extent is the union of their path conditions. */
        public List<Integer> regions = new ArrayList<>();
        /** Sum of the members' probabilities, null if one of them has none. */
        public Double probability;
    }

    public static final class VerdictClass {
        public Map<String, Boolean> verdicts = new LinkedHashMap<>();
        public boolean consistent;
        public List<Integer> regions = new ArrayList<>();
        public Double probability;
    }

    /** The requested points (Mode2Analysis.Options#points) with their regions, in request order. */
    public List<PointRegion> points = new ArrayList<>();
    public Stats stats = new Stats();

    /** A requested point and the region whose path condition it satisfies (-1: outside the annotated domain). */
    public static final class PointRegion {
        public Map<String, Number> values = new LinkedHashMap<>();
        public int region = -1;
        /** Whether that region satisfies every invariant. */
        public boolean consistent;
        /** In the annotated domain but in no explored region (exploration stopped at maxPaths or a coverage gap). */
        public boolean unexplored;
        /** No region found because a check ended UNKNOWN or ERROR: the point may belong to an explored region. */
        public boolean undecided;
        /** Labels of the request that name no source (not part of this analysis). */
        public List<String> ignored = new ArrayList<>();
    }

    /**
     * The nominal state, evaluated on the unchanged model (no propagation: setting the current
     * value is no change for Vitruvius). Its verdicts equal those of the region containing the
     * nominal point iff the nominal state is a fixpoint of the CPRs (see docs/mode2-concepts.md).
     */
    public static final class Nominal {
        public Map<String, Number> values = new LinkedHashMap<>();
        public Map<String, Boolean> verdicts = new LinkedHashMap<>();
        public boolean consistent;
        /** True if the region containing the nominal point has the same verdicts. */
        public boolean fixpointConfirmed;
        /** Index into regions of the region that contains the nominal point (after a split: the point region). */
        public int region = -1;
        /**
         * True if the committed models of the region containing the nominal point have other
         * elements than the unchanged nominal model: propagation of the first change creates or
         * deletes elements, so the nominal state is not a structural fixpoint of the CPRs.
         */
        public boolean structureDiffers;
        /**
         * True if the nominal point lies outside the annotated domain. Then no region contains it,
         * the fixpoint check does not apply, and the nominal state is reported only here (verdicts,
         * consistent), not as a region and without a probability.
         */
        public boolean outsideDomain;
    }

    public static final class Source {
        public String variable;
        public String uncertainty;
        public String element;
        public String attribute;
        public int min;
        public int max;
        public int nominal;
        /**
         * "int" or "real", "existence" (0 = absent, 1 = exists) or "choice" /
         * "referenceChoice" (index into choices). For real sources min, max, nominal are rounded; use the real fields.
         */
        public String type = "int";
        public Double minReal;
        public Double maxReal;
        public Double nominalReal;
        /** True if the variable is a shift added to the nominal value of every member (grouped annotation). */
        public boolean offset;
        /** "handle#attribute" of every attribute the variable sets. */
        public List<String> members = new ArrayList<>();
        /** Alternatives of a choice source (type "choice" or "referenceChoice"); value i is index i. */
        public List<String> choices = new ArrayList<>();
    }

    /** Interval of a real variable; an open end excludes its bound (strict inequality in the path condition). */
    public static final class RealInterval {
        public double lo;
        public double hi;
        public boolean loOpen;
        public boolean hiOpen;
        /** True if a bound could not be computed exactly (nonlinear path condition: bisection), or its openness was not decided. */
        public boolean approximate;
        /** A bound is a truncated decimal of an exact rational (e.g. 1/3); openness is still exact (decided by the solver). */
        public boolean rounded;

        public RealInterval() {}

        public RealInterval(double lo, boolean loOpen, double hi, boolean hiOpen) {
            this.lo = lo;
            this.loOpen = loOpen;
            this.hi = hi;
            this.hiOpen = hiOpen;
        }

        public boolean contains(double x) {
            return (loOpen ? x > lo : x >= lo) && (hiOpen ? x < hi : x <= hi);
        }

        public double length() {
            return Math.max(0, hi - lo);
        }
    }

    /**
     * Exact description of a predicate region that mixes integer and real variables: for one
     * combination of the integer variables, the interval of each real variable that takes this
     * path.
     */
    public static final class Slice {
        public Map<String, Integer> at = new LinkedHashMap<>();
        public Map<String, RealInterval> real = new LinkedHashMap<>();
    }

    /** One explored path: a region of the configuration space with one verdict per constraint. */
    public static final class Region {
        /** "box" if the path condition is exactly the product of the intervals, else "predicate". */
        public String extentType;
        /** Per integer variable: [lo, hi] (exact for "box", the bounding hull for "predicate"). */
        public Map<String, int[]> intervals = new LinkedHashMap<>();
        /** Per real variable: the interval (exact for "box", the hull for "predicate"). */
        public Map<String, RealInterval> realIntervals = new LinkedHashMap<>();
        /** For "predicate" regions over integer and real variables: one slice per integer combination. */
        public List<Slice> slices = new ArrayList<>();
        /** The path condition (depth-limited rendering). */
        public List<String> pathCondition = new ArrayList<>();
        /** The same conjuncts unabbreviated (pathCondition cuts nested terms at depth 10 for display), for independent checks. */
        public List<String> pathConditionFull = new ArrayList<>();
        /** The branch decisions of the path condition as read-back data (Exprs.write), only with derived annotations. */
        public List<String> pathConditionData = new ArrayList<>();
        public boolean consistent;
        public Map<String, Boolean> verdicts = new LinkedHashMap<>();
        /** Model attributes whose value depends on uncertain variables, with their expression. */
        public List<Affected> affected = new ArrayList<>();
        public Map<String, Number> representative = new LinkedHashMap<>();
        /** True if an operation on a symbolic value overflowed on this path (OverflowMonitor). */
        public boolean approximate;
        public String approximateReason;
        /** Set when the nominal point was split off this region (fixpoint check failed). */
        public boolean excludesNominal;
        /**
         * Probability mass of the region under probabilityModel: its integer points over all
         * points of the domain. Exact for "box" regions (also after the nominal point was split
         * off); null for "predicate" regions, whose points are not counted.
         */
        public Double probability;
        /**
         * Elements of the committed models that exist on this region's path and not in the
         * nominal state, and the other way round, as "EClass handle" (multiset difference;
         * elements without an id attribute are keyed by EClass only). Empty when the rules create
         * and delete the same elements everywhere; then the regions differ only in attribute values.
         */
        public List<String> elementsAdded = new ArrayList<>();
        public List<String> elementsRemoved = new ArrayList<>();

        /**
         * Whether the point (variable → value) lies in this region, from the reported extent: the
         * intervals for a box, the slices for a sliced predicate region; null if the extent does not
         * decide it (a predicate region without slices).
         */
        public Boolean contains(Map<String, ? extends Number> point) {
            if (!"box".equals(extentType) && slices.isEmpty()) {
                return null;
            }
            for (Map.Entry<String, int[]> e : intervals.entrySet()) {
                int x = point.get(e.getKey()).intValue();
                if (x < e.getValue()[0] || x > e.getValue()[1]) {
                    return false;
                }
            }
            if ("box".equals(extentType)) {
                for (Map.Entry<String, RealInterval> e : realIntervals.entrySet()) {
                    if (!e.getValue().contains(point.get(e.getKey()).doubleValue())) {
                        return false;
                    }
                }
                return true;
            }
            for (Slice sl : slices) {
                boolean same = true;
                for (Map.Entry<String, Integer> e : sl.at.entrySet()) {
                    same &= point.get(e.getKey()).intValue() == e.getValue();
                }
                if (same) {
                    for (Map.Entry<String, RealInterval> e : sl.real.entrySet()) {
                        if (!e.getValue().contains(point.get(e.getKey()).doubleValue())) {
                            return false;
                        }
                    }
                    return true;
                }
            }
            return false;
        }
    }

    /**
     * What happened to one annotated attribute after propagation, on the paths where its source
     * was realized at a non-nominal value (symbolic sources) or on all paths (others).
     * status: "independent" (still carries exactly its own variable), "rewritten" (an expression
     * over its own variable only, e.g. a round trip through another model; see identityOnDomain), "derived" (an expression over other sources' variables: the
     * rules compute it from other roots, so it is a dependent annotation, concepts 14),
     * "resolved" (concrete after propagation: a rule or the incoming change overwrote it),
     * "untouched" (a non-symbolic annotation that no source reaches).
     */
    public static final class AnnotationCheck {
        public String uncertainty;
        public String element;
        public String attribute;
        /** True if Mode 2 treats this annotation as a symbolic source. */
        public boolean symbolic;
        public String status;
        /** Variables its value depends on after propagation (union over paths). */
        public java.util.Set<String> dependsOn = new java.util.TreeSet<>();
        /** One expression seen (depth-limited), for "rewritten" and "derived". */
        public String expression;
        /**
         * For "rewritten": true if the solver proves the expression equal to the variable on the
         * explored paths' parts of the domain (the rules write the value back unchanged), false if
         * not, null if not checked.
         */
        public Boolean identityOnDomain;
        /** Number of paths per observed status. */
        public Map<String, Integer> paths = new LinkedHashMap<>();
    }

    public static final class Affected {
        public String element;
        public String attribute;
        public String expression;
    }

    public static final class Stats {
        public int concreteExecutions;
        /** Executed inputs whose path differed from the path predicted by the solver. */
        public int divergences;
        public int solverQueries;
        /** The solver found a point outside every region that, rounded to decimals, lies inside one; exploration stopped there (a boundary sliver stays uncovered). */
        public int coverageGaps;
        /** Solver checks that ended UNKNOWN or ERROR (no claim is made from them); by role in solverRoles. */
        public int solverUnknowns;
        /** The exploration stopped because it reached the bound on the number of paths (maxPaths). */
        public boolean pathBoundReached;
        /**
         * True if the final coverage query was proved unsatisfiable (no realization of the domain
         * outside the explored regions, {@link #coverage} = UNSAT), no coverage gap occurred, the
         * path bound was not reached and no divergence was seen: then the regions cover the domain. Solver checks that ended
         * UNKNOWN elsewhere (flips, bounds) do not affect this; see {@link #solverRoles}. A coverage
         * gap is assumed to be a sliver at a boundary of real values; the exploration does not check
         * this assumption.
         */
        public boolean complete;
        /** The solverUnknowns by reason (Z3's reason, "wall-clock", or the ERROR). */
        public Map<String, Integer> solverUnknownReasons = new LinkedHashMap<>();
        /** Per role of a query (flip, coverage, covered, divergence, region, bound, ...): queries, unknowns, millis. The unknowns here include undecided bound checks, which solverUnknowns does not count. */
        public Map<String, Map<String, Long>> solverRoles = new LinkedHashMap<>();
        /** Answer of the final coverage query "a realization outside all explored regions": UNSAT (proved: the regions cover the domain), UNKNOWN, SAT (a gap), or NOT ASKED (path bound). */
        public String coverage = "NOT ASKED";
        /** One record per UNKNOWN or ERROR answer: role, reason, millis, context, conjuncts, dump file. */
        public List<Map<String, Object>> unknownRecords = new ArrayList<>();
        public long solverMillis;
        public long totalMillis;
        public List<Long> pathMillis = new ArrayList<>();
        /** Accumulated time per phase (source discovery, solver start, checkout, commit, OCL per invariant, tag scan, nominal check). */
        public Map<String, Long> phaseMillis = new LinkedHashMap<>();
    }
}
