package uncertaintree.mode2;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import za.ac.sun.cs.green.expr.BinaryOperation;
import za.ac.sun.cs.green.expr.Expression;
import za.ac.sun.cs.green.expr.IntConstant;
import za.ac.sun.cs.green.expr.Operation.Operator;
import za.ac.sun.cs.green.expr.RealConstant;

/**
 * Groups the regions of an analysis into merged regions: regions whose realizations are mapped
 * to the models in the same way.
 *
 * <p>A region is the set of realizations that follow one path. Two paths can differ in a branch
 * decision that changes neither the models nor the verdicts, for example the branch of a CPR that
 * writes a value only if it differs from the stored one. Such a path leaves the stored value in
 * place (a constant without a tag), where the other path writes the expression.
 *
 * <p>A region m joins a group if the description of the group's describing region d holds on m:
 * equal verdicts, equal structure, equal values of everything that is not a number (texts without
 * numbers, booleans, enumeration literals, multi-valued attributes, reference targets), and for
 * every numeric attribute the value or expression after m equals the value or expression after d
 * for every realization in m. Where the two are written differently, the solver decides
 * (path condition of m and "the two differ" is unsatisfiable). Only a proof counts: an unknown
 * answer keeps the regions apart.
 *
 * <p>A text attribute cannot carry an expression. Where the texts of two paths differ, a number
 * in the text that equals the value of a tagged attribute of its own path stands for that
 * attribute's expression (a number stored as text, "0.15" or "Radius: 0.15"). Matched by value,
 * which is a heuristic.
 */
public final class RegionMerge {

    private RegionMerge() {}

    /** A tagged value of a path: its expression and whether the attribute is an integer. */
    public static final class Tagged implements Serializable {
        private static final long serialVersionUID = 1L;
        public final Expression expression;
        public final boolean integer;
        public final String text;

        public Tagged(Expression expression, boolean integer) {
            this.expression = expression;
            this.integer = integer;
            this.text = Exprs.prefix(expression);
        }
    }

    /** What the merge compares of one path. */
    public static final class PathState implements Serializable {
        private static final long serialVersionUID = 1L;
        public final TreeMap<String, Boolean> verdicts = new TreeMap<>();
        public final TreeMap<String, Integer> structure = new TreeMap<>();
        /** Digest of everything compared by equality (not numeric, or multi-valued, or a reference). */
        public String other = "";
        /** Numeric single-valued attributes (model#element#attribute): a {@link Tagged}, a Long or a Double. */
        public final Map<String, Object> numbers = new LinkedHashMap<>();
        /** Text attributes that contain a number. */
        public final Map<String, String> texts = new LinkedHashMap<>();
        /** Value of each tagged attribute after the path. */
        public final Map<Double, Tagged> tagged = new LinkedHashMap<>();
        /** Domain and path condition (with the limit of a round-trip path). */
        public Expression region;
    }

    /** Solver access: the status of a satisfiability check ("UNSATISFIABLE" proves equality). */
    public interface Checker {
        String check(Expression e) throws Exception;
    }

    /** Counters of one merge, for the result file. */
    public static final class Stats {
        public int queries;
        public int proved;
        public int notProved;
        public final List<String> notes = new ArrayList<>();
    }

    /** A decimal number inside a text, not directly beside a letter, digit, dot or underscore (so not inside an identifier). */
    static final Pattern NUMBER = Pattern.compile("(?<![\\w.])[-+]?(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][-+]?\\d+)?(?![\\w.])");

    /** Relative tolerance when a real expression is compared with a stored floating-point value. */
    static final double TOLERANCE = 1e-9;

    /** For each path the index of the first member of its group. */
    public static int[] merge(List<PathState> paths, Checker checker, Stats stats) throws Exception {
        int n = paths.size();
        int[] first = new int[n];
        List<int[]> describer = new ArrayList<>(); // per group: {describing path}
        List<List<Integer>> groups = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            int joined = -1;
            for (int g = 0; g < groups.size() && joined < 0; g++) {
                List<Integer> members = groups.get(g);
                if (describes(paths.get(describer.get(g)[0]), paths.get(i), checker, stats)) {
                    joined = g;
                } else {
                    boolean all = true; // i may describe the group, e.g. the path that wrote the expression comes later
                    for (int x : members) {
                        if (!describes(paths.get(i), paths.get(x), checker, stats)) {
                            all = false;
                            break;
                        }
                    }
                    if (all) {
                        describer.get(g)[0] = i;
                        joined = g;
                    }
                }
            }
            if (joined < 0) {
                describer.add(new int[] {i});
                groups.add(new ArrayList<>());
                joined = groups.size() - 1;
            }
            groups.get(joined).add(i);
            first[i] = groups.get(joined).get(0);
        }
        return first;
    }

    /** True if, for every realization in m, the models after m equal what d describes. */
    static boolean describes(PathState d, PathState m, Checker checker, Stats stats) throws Exception {
        if (!d.verdicts.equals(m.verdicts) || !d.structure.equals(m.structure) || !d.other.equals(m.other)
                || !d.numbers.keySet().equals(m.numbers.keySet()) || !d.texts.keySet().equals(m.texts.keySet())) {
            return false;
        }
        Map<String, Expression> differ = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : m.numbers.entrySet()) {
            Object a = e.getValue();
            Object b = d.numbers.get(e.getKey());
            boolean ta = a instanceof Tagged;
            boolean tb = b instanceof Tagged;
            if (!ta && !tb) {
                if (!a.equals(b)) {
                    return false;
                }
                continue;
            }
            boolean integer = ta ? ((Tagged) a).integer : ((Tagged) b).integer;
            if (ta && tb && ((Tagged) a).integer != ((Tagged) b).integer) {
                return false;
            }
            if (!difference(a, b, integer, differ)) {
                return false;
            }
        }
        for (Map.Entry<String, String> e : m.texts.entrySet()) {
            String a = e.getValue();
            String b = d.texts.get(e.getKey());
            if (a.equals(b)) {
                continue;
            }
            if (!NUMBER.matcher(a).replaceAll("#").equals(NUMBER.matcher(b).replaceAll("#"))) {
                return false; // the texts differ outside their numbers
            }
            Matcher ma = NUMBER.matcher(a);
            Matcher mb = NUMBER.matcher(b);
            while (ma.find() && mb.find()) {
                Object x = shown(ma.group(), m);
                Object y = shown(mb.group(), d);
                if (x instanceof String && y instanceof String) {
                    if (!x.equals(y)) {
                        return false;
                    }
                    continue;
                }
                Tagged t = x instanceof Tagged ? (Tagged) x : (Tagged) y;
                if (x instanceof Tagged && y instanceof Tagged && ((Tagged) x).integer != ((Tagged) y).integer) {
                    return false;
                }
                Object vx = number(x, t.integer);
                Object vy = number(y, t.integer);
                if (vx == null || vy == null || !difference(vx, vy, t.integer, differ)) {
                    return false;
                }
            }
        }
        if (differ.isEmpty()) {
            return true;
        }
        Expression any = null;
        for (Expression x : differ.values()) {
            any = any == null ? x : new BinaryOperation(Operator.OR, any, x);
        }
        stats.queries++;
        String status = checker.check(new BinaryOperation(Operator.AND, m.region, any));
        if ("UNSATISFIABLE".equals(status)) {
            stats.proved++;
            return true;
        }
        stats.notProved++;
        if (stats.notes.size() < 20) {
            stats.notes.add(status + " for " + differ.size() + " differing descriptions, first: "
                    + abbreviate(differ.keySet().iterator().next()));
        }
        return false;
    }

    /** The tagged value that a number in a text shows, else the number as written. */
    private static Object shown(String token, PathState p) {
        try {
            Tagged t = p.tagged.get(Double.valueOf(token));
            return t != null ? t : token;
        } catch (NumberFormatException e) {
            return token;
        }
    }

    /** A number written in a text as Long or Double; null if an integer is expected and the text is none. */
    private static Object number(Object x, boolean integer) {
        if (x instanceof Tagged) {
            return x;
        }
        double v = Double.parseDouble((String) x);
        if (!integer) {
            return v;
        }
        return v == Math.rint(v) && Math.abs(v) < 1e15 ? (Object) (long) v : null;
    }

    /**
     * Adds "a differs from b" to the disjunction; false if the two are unequal without a solver
     * (two different numbers). Two expressions and integers are compared exactly. A real
     * expression and a stored floating-point value are compared with a relative tolerance,
     * because the expression is evaluated over the reals and the value was computed in floating point.
     */
    private static boolean difference(Object a, Object b, boolean integer, Map<String, Expression> differ) {
        boolean ta = a instanceof Tagged;
        boolean tb = b instanceof Tagged;
        if (!ta && !tb) {
            return ((Number) a).doubleValue() == ((Number) b).doubleValue();
        }
        if (ta && tb) {
            Tagged x = (Tagged) a;
            Tagged y = (Tagged) b;
            if (!x.text.equals(y.text)) {
                differ.putIfAbsent(x.text + " != " + y.text,
                        new BinaryOperation(Operator.NE, x.expression, y.expression));
            }
            return true;
        }
        Tagged t = ta ? (Tagged) a : (Tagged) b;
        Number c = (Number) (ta ? b : a);
        String key = t.text + " != " + c;
        if (differ.containsKey(key)) {
            return true;
        }
        if (integer) {
            if (c.doubleValue() != Math.rint(c.doubleValue()) || Math.abs(c.doubleValue()) > Integer.MAX_VALUE) {
                return false;
            }
            differ.put(key, new BinaryOperation(Operator.NE, t.expression, new IntConstant(c.intValue())));
        } else {
            double v = c.doubleValue();
            if (Double.isNaN(v) || Double.isInfinite(v)) {
                return false;
            }
            double tolerance = TOLERANCE * Math.max(1.0, Math.abs(v));
            differ.put(key, new BinaryOperation(Operator.OR,
                    new BinaryOperation(Operator.GT, t.expression, new RealConstant(v + tolerance)),
                    new BinaryOperation(Operator.LT, t.expression, new RealConstant(v - tolerance))));
        }
        return true;
    }

    private static String abbreviate(String s) {
        return s.length() <= 300 ? s : s.substring(0, 140) + " ... " + s.substring(s.length() - 140);
    }

    // ---------------------------------------------------------------- stored path states

    /** Writes the path states of an analysis, to replay the merge without executing the paths again. */
    public static void write(List<PathState> paths, java.nio.file.Path file) throws Exception {
        deep(() -> {
            try (java.io.ObjectOutputStream out = new java.io.ObjectOutputStream(
                    new java.io.BufferedOutputStream(java.nio.file.Files.newOutputStream(file)))) {
                out.writeObject(new ArrayList<>(paths));
            }
            return null;
        });
    }

    @SuppressWarnings("unchecked")
    static List<PathState> read(java.nio.file.Path file) throws Exception {
        return (List<PathState>) deep(() -> {
            try (java.io.ObjectInputStream in = new java.io.ObjectInputStream(
                    new java.io.BufferedInputStream(java.nio.file.Files.newInputStream(file)))) {
                return in.readObject();
            }
        });
    }

    /** Java serialization is recursive, and path conditions are deep: run it with a large stack. */
    private static Object deep(java.util.concurrent.Callable<Object> work) throws Exception {
        Object[] out = new Object[1];
        Throwable[] failure = new Throwable[1];
        Thread t = new Thread(null, () -> {
            try {
                out[0] = work.call();
            } catch (Throwable e) {
                failure[0] = e;
            }
        }, "region-merge-io", 1L << 30);
        t.start();
        t.join();
        if (failure[0] != null) {
            throw new IllegalStateException(failure[0]);
        }
        return out[0];
    }

    /** Replays the merge on stored path states: {@code RegionMerge <file> [port]} (needs -Dmode2.plainJava). */
    public static void main(String[] args) throws Exception {
        List<PathState> paths = read(java.nio.file.Path.of(args[0]));
        Mode2Solver solver = new Mode2Solver(args.length > 1 ? Integer.parseInt(args[1]) : 7399);
        try {
            Stats stats = new Stats();
            long t0 = System.nanoTime();
            int[] first = merge(paths, e -> solver.check(e).status, stats);
            Map<Integer, List<Integer>> groups = new TreeMap<>();
            for (int i = 0; i < first.length; i++) {
                groups.computeIfAbsent(first[i], k -> new ArrayList<>()).add(i);
            }
            System.out.println("paths " + paths.size() + ", merged regions " + groups.size() + ": " + groups.values());
            System.out.println("queries " + stats.queries + ", proved " + stats.proved + ", not proved "
                    + stats.notProved + ", " + (System.nanoTime() - t0) / 1_000_000 + " ms");
            stats.notes.forEach(s -> System.out.println("  " + s));
        } finally {
            solver.close();
        }
    }
}
