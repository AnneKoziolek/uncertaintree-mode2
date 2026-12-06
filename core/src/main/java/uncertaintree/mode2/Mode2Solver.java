package uncertaintree.mode2;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.Socket;
import java.util.Map;
import za.ac.sun.cs.green.expr.Expression;

/** Client side of {@link Mode2SolverServer}; also starts and stops the server process. */
public final class Mode2Solver implements AutoCloseable {
    public static final class Result {
        public final String status;
        public final Map<String, String> model;

        Result(String status, Map<String, String> model) {
            this.status = status;
            this.model = model;
        }

        public boolean sat() {
            return "SATISFIABLE".equals(status);
        }

        /** The only answer that proves something: UNKNOWN and ERROR prove neither SAT nor UNSAT. */
        public boolean unsat() {
            return "UNSATISFIABLE".equals(status);
        }

        @Override
        public String toString() {
            return status + (model == null ? "" : " " + model);
        }
    }

    private final Process process;
    private final int port;
    /** One connection for all queries of an analysis (a socket per query cost about 175 ms). */
    private Socket conn;
    private int dumped;
    private ObjectOutputStream out;
    private ObjectInputStream in;
    public int queries;
    public long nanos;
    /** Part of {@link #nanos} spent serializing requests in this (instrumented) JVM. */
    public long writeNanos;
    /** Part of {@link #nanos} spent deserializing the reply's model map in this JVM. */
    public long replyNanos;

    public Mode2Solver(int port) throws Exception {
        this.port = port;
        String plainJava = System.getProperty("mode2.plainJava") + File.separator + "bin" + File.separator + "java";
        java.util.List<String> cmd = new java.util.ArrayList<>(java.util.List.of(plainJava));
        String dump = System.getProperty("mode2.dumpSlowQueries");
        if (dump != null && !dump.isBlank()) {
            cmd.add("-Dmode2.dumpSlowQueries=" + System.getProperty("mode2.dumpSlowQueries"));
        }
        String dumpUnknown = System.getProperty("mode2.dumpUnknown");
        if (dumpUnknown != null && !dumpUnknown.isBlank()) {
            cmd.add("-Dmode2.dumpUnknown=" + dumpUnknown);
        }
        cmd.add("-Dmode2.checkTimeoutMs=" + Integer.getInteger("mode2.checkTimeoutMs", 30000));
        cmd.addAll(java.util.List.of("-cp", System.getProperty("java.class.path"),
                Mode2SolverServer.class.getName(), String.valueOf(port)));
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(true);
        process = pb.start();
        BufferedReader r = new BufferedReader(new InputStreamReader(process.getInputStream()));
        String line;
        while ((line = r.readLine()) != null) {
            if (line.startsWith("MODE2-SOLVER READY")) {
                break;
            }
            System.out.println("[mode2-solver] " + line);
        }
        if (line == null) {
            throw new IllegalStateException("solver process did not start");
        }
        Thread drain = new Thread(() -> {
            try {
                String l;
                while ((l = r.readLine()) != null) {
                    System.out.println("[mode2-solver] " + l);
                }
            } catch (Exception ignored) {
            }
        });
        drain.setDaemon(true);
        drain.start();
    }

    /** Least and greatest value of {@code var} under {@code e}: status SATISFIABLE with model keys "min" and "max". */
    public Result bounds(Expression e, String var) throws Exception {
        return send(new Object[] {"BOUNDS", e, var});
    }

    /** Checks that ended UNKNOWN or ERROR (neither proves SAT nor UNSAT). */
    public int unknowns;
    /** Those checks by reason ("UNKNOWN timeout", "UNKNOWN wall-clock", "ERROR non-finite constant NaN", ...). */
    public final Map<String, Integer> unknownReasons = new java.util.TreeMap<>();

    /**
     * What the next queries are asked for (branch flip, coverage, bound, ...): set by the engine,
     * counted per role in {@link #roles}. Diagnosis only; no query depends on it.
     */
    public String role = "other";
    /** Where in the exploration the next queries are asked (path and flip index); only printed for UNKNOWN answers. */
    public String context = "";

    /** Queries, UNKNOWN or ERROR answers and time of one role. */
    public static final class RoleStats {
        public int queries;
        public int unknowns;
        public long nanos;
    }

    public final Map<String, RoleStats> roles = new java.util.TreeMap<>();
    /** One record per UNKNOWN or ERROR answer: role, reason, ms, context, conjuncts, dump file (written by the solver process). */
    public final java.util.List<Map<String, Object>> unknownRecords = new java.util.ArrayList<>();

    private void record(Object request, Result r, long nanos) {
        RoleStats rs = roles.get(role);
        if (rs == null) {
            rs = new RoleStats();
            roles.put(role, rs);
        }
        rs.queries++;
        rs.nanos += nanos;
        boolean undecided = r.status != null && !r.sat() && !r.unsat();
        String ends = null;
        if (r.sat() && r.model != null && ("unknown".equals(r.model.get("tight"))
                || "unknown".equals(r.model.get("minOpen")) || "unknown".equals(r.model.get("maxOpen")))) {
            // the server-side checks of a bound (tightness, openness of each end) that ended UNKNOWN
            ends = "bound checks undecided: tight=" + r.model.get("tight") + " minOpen=" + r.model.get("minOpen")
                    + " maxOpen=" + r.model.get("maxOpen")
                    + (r.model.get("endsReason") == null ? "" : " (" + r.model.get("endsReason") + ")");
        }
        if (!undecided && ends == null) {
            return;
        }
        rs.unknowns++;
        Map<String, Object> rec = new java.util.LinkedHashMap<>();
        rec.put("role", role);
        rec.put("reason", undecided ? r.status : ends);
        rec.put("millis", nanos / 1_000_000);
        rec.put("context", context);
        rec.put("conjuncts", conjuncts(request));
        rec.put("dump", r.model == null ? null : r.model.get("dump"));
        unknownRecords.add(rec);
        System.out.println("[mode2] UNKNOWN " + rec);
    }

    /** Number of top-level conjuncts of the request's (first) constraint. */
    private static int conjuncts(Object request) {
        Object e = request instanceof Object[] ? ((Object[]) request)[1] : request;
        int n = 0;
        java.util.ArrayDeque<Object> stack = new java.util.ArrayDeque<>();
        stack.push(e);
        while (!stack.isEmpty()) {
            Object x = stack.pop();
            if (x instanceof za.ac.sun.cs.green.expr.Operation
                    && ((za.ac.sun.cs.green.expr.Operation) x).getOperator() == za.ac.sun.cs.green.expr.Operation.Operator.AND) {
                za.ac.sun.cs.green.expr.Operation o = (za.ac.sun.cs.green.expr.Operation) x;
                for (int i = 0; i < o.getArity(); i++) {
                    stack.push(o.getOperand(i));
                }
            } else {
                n++;
            }
        }
        return n;
    }

    private Result count(Result r) {
        if (r.status != null && !r.sat() && !r.unsat()) {
            unknowns++;
            String reason = r.status.length() > 80 ? r.status.substring(0, 80) : r.status;
            unknownReasons.merge(reason, 1, Integer::sum);
        }
        return r;
    }

    /** A check with its own time limit (e.g. bisection steps, which tolerate an UNKNOWN). */
    public Result check(Expression e, int timeoutMs) throws Exception {
        return count(send(new Object[] {"CHECK", e, timeoutMs}));
    }

    public Result check(Expression e) throws Exception {
        return count(send(e));
    }

    /**
     * Bounds of {@code var} under {@code closure}, and, decided by the solver with exact numerals
     * against {@code original}: "tight", "minOpen", "maxOpen" ("true", "false" or "unknown").
     */
    public Result bounds(Expression closure, String var, Expression original) throws Exception {
        return send(new Object[] {"BOUNDS", closure, var, original});
    }

    @SuppressWarnings("unchecked")
    private Result send(Object e) throws Exception {
        long t = System.nanoTime();
        // As in Knarr's Symbolicator: Galette's SerializationMasks append tag wrappers
        // to the stream, which a plain JVM cannot read; disable them for the round trip.
        boolean prev = setSerializationPropagation(false);
        try {
            if (conn == null) {
                conn = new Socket("127.0.0.1", port);
                conn.setTcpNoDelay(true);
                out = new ObjectOutputStream(new java.io.BufferedOutputStream(conn.getOutputStream()));
                out.flush(); // stream header first: the server's ObjectInputStream waits for it
                in = new ObjectInputStream(new java.io.BufferedInputStream(conn.getInputStream()));
            }
            String dumpQueries = System.getProperty("mode2.dumpQueries");
            if (dumpQueries != null && !dumpQueries.isBlank()) {
                // Diagnosis: every request as a serialized object, for offline replay.
                java.nio.file.Path dir = java.nio.file.Path.of(dumpQueries);
                java.nio.file.Files.createDirectories(dir);
                try (ObjectOutputStream f = new ObjectOutputStream(java.nio.file.Files.newOutputStream(
                        dir.resolve(String.format("q%05d.ser", dumped++))))) {
                    f.writeObject(e);
                }
            }
            long w = System.nanoTime();
            out.writeObject(e);
            out.flush();
            out.reset(); // no back references across queries (the table would only grow)
            writeNanos += System.nanoTime() - w;
            String status = (String) in.readObject();
            long r = System.nanoTime();
            Map<String, String> model = (Map<String, String>) in.readObject();
            replyNanos += System.nanoTime() - r;
            Result result = new Result(status, model);
            record(e, result, System.nanoTime() - t);
            return result;
        } finally {
            setSerializationPropagation(prev);
            queries++;
            nanos += System.nanoTime() - t;
        }
    }

    private static boolean setSerializationPropagation(boolean value) {
        try {
            Class<?> cfg = Class.forName("edu.neu.ccs.prl.galette.internal.transform.Configuration");
            java.lang.reflect.Field f = cfg.getDeclaredField("PROPAGATE_THROUGH_SERIALIZATION");
            f.setAccessible(true);
            boolean prev = f.getBoolean(null);
            f.setBoolean(null, value);
            return prev;
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    /**
     * Ends the connection of one analysis; the next query opens a new one. The server keeps one
     * incremental Solver per connection, and one Solver over several analyses made Z3 5-9 times
     * slower on the same queries (2026-11-08: a worker that kept its connection took 6.7 s, then
     * 58, 29 and 19 s for the same request). The solver process and its Z3 context stay warm.
     */
    public void endAnalysis() {
        if (conn == null) {
            return;
        }
        boolean prev = setSerializationPropagation(false);
        try {
            conn.close();
        } catch (Exception ignored) {
        } finally {
            conn = null;
            out = null;
            in = null;
            setSerializationPropagation(prev);
        }
    }

    @Override
    public void close() throws Exception {
        long t = System.nanoTime();
        try {
            shutdown();
        } finally {
            System.out.printf("[mode2-solver] close took %d ms%n", (System.nanoTime() - t) / 1_000_000);
        }
    }

    private void shutdown() throws Exception {
        boolean prev = setSerializationPropagation(false);
        try {
            if (conn == null) {
                conn = new Socket("127.0.0.1", port);
                out = new ObjectOutputStream(conn.getOutputStream());
            }
            out.writeObject("SHUTDOWN");
            out.flush();
        } catch (Exception ignored) {
        } finally {
            try {
                if (conn != null) {
                    conn.close();
                }
            } catch (Exception ignored) {
            }
            setSerializationPropagation(prev);
        }
        process.waitFor(10, java.util.concurrent.TimeUnit.SECONDS);
        process.destroyForcibly();
    }
}
