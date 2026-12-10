package uncertaintree.mode2.synthetic;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import uncertaintree.mode2.synthetic.prog.Prog;
import uncertaintree.mode2.synthetic.prog.Prog.C;
import uncertaintree.mode2.synthetic.prog.Prog.CK;
import uncertaintree.mode2.synthetic.prog.Prog.I;
import uncertaintree.mode2.synthetic.prog.Prog.IK;
import uncertaintree.mode2.synthetic.prog.Prog.R;
import uncertaintree.mode2.synthetic.prog.Prog.RK;
import uncertaintree.mode2.synthetic.prog.Prog.Stmt;

/**
 * Seeded generator and shrinker of {@link Prog}s. Statement k of the CPR assigns y_k and reads
 * only y_j with j &lt; k, so the CPR is a function of the sources and the nominal model is a
 * fixpoint. jqwik is not used: version 1.9.3 targets JUnit Platform 1.13, this module runs 6.1.3.
 */
final class Gen {

    private final Random rnd;
    /** Constructs that may be generated; null = all. */
    private final java.util.Set<String> only;

    Gen(long seed, java.util.Set<String> only) {
        this.rnd = new Random(seed);
        this.only = only;
    }

    private boolean allowed(Enum<?> k) {
        return only == null || only.contains(k.name());
    }

    Prog program() {
        Prog p = new Prog();
        int n = 1 + rnd.nextInt(3);
        for (int k = 0; k < n; k++) {
            Stmt s = new Stmt();
            s.target = k;
            if (rnd.nextInt(3) == 0) {
                s.cond = cond(2, k);
                s.other = real(2, k);
            }
            s.value = real(3, k);
            p.cpr.add(s);
        }
        int m = 1 + rnd.nextInt(3);
        for (int k = 0; k < m; k++) {
            p.constraints.add(cond(3, n));
        }
        return p;
    }

    private <E extends Enum<E>> E pick(E[] values) {
        for (int t = 0; t < 50; t++) {
            E e = values[rnd.nextInt(values.length)];
            if (allowed(e)) {
                return e;
            }
        }
        return null;
    }

    I leafI() {
        I e = new I();
        int r = rnd.nextInt(5);
        e.k = r < 2 ? IK.VAR0 : r < 4 ? IK.VAR1 : IK.CONST;
        e.c = rnd.nextInt(14) - 4;
        return e;
    }

    I integer(int depth, int ys) {
        if (depth <= 0 || rnd.nextInt(10) < 3) {
            return leafI();
        }
        IK[] inner = {IK.ADD, IK.SUB, IK.MUL, IK.DIV, IK.MOD, IK.ABS, IK.MIN, IK.MAX, IK.TSWITCH, IK.LSWITCH,
            IK.CMP, IK.D2I, IK.ITE, IK.ADD, IK.SUB};
        IK k = pick(inner);
        if (k == null) {
            return leafI();
        }
        I e = new I();
        e.k = k;
        e.c = rnd.nextInt(8) - 2;
        switch (k) {
            case CMP:
                e.ra = real(depth - 1, ys);
                e.rb = real(depth - 1, ys);
                break;
            case D2I:
                e.ra = real(depth - 1, ys);
                break;
            case ITE:
                e.cond = cond(depth - 1, ys);
                e.a = integer(depth - 1, ys);
                e.b = integer(depth - 1, ys);
                break;
            case TSWITCH:
            case LSWITCH:
                e.a = integer(depth - 1, ys);
                e.b = integer(depth - 2, ys);
                e.d = integer(depth - 2, ys);
                e.e = integer(depth - 2, ys);
                break;
            default:
                e.a = integer(depth - 1, ys);
                e.b = integer(depth - 1, ys);
        }
        return e;
    }

    R leafR(int ys) {
        R e = new R();
        int r = rnd.nextInt(ys > 0 ? 6 : 4);
        if (r < 2) {
            e.k = RK.I2D;
            e.i = leafI();
        } else if (r == 2) {
            e.k = RK.RCONST;
            e.c = (rnd.nextInt(13) - 4) * 0.5;
        } else if (r == 3) {
            e.k = RK.R0;
        } else {
            e.k = RK.Y;
            e.y = rnd.nextInt(ys);
        }
        return e;
    }

    R real(int depth, int ys) {
        if (depth <= 0 || rnd.nextInt(10) < 3) {
            return leafR(ys);
        }
        RK[] inner = {RK.I2D, RK.RADD, RK.RSUB, RK.RMUL, RK.RDIV, RK.RMOD, RK.FLOOR, RK.SQRT, RK.RABS, RK.RMIN,
            RK.RITE, RK.RADD, RK.I2D};
        RK k = pick(inner);
        if (k == null) {
            return leafR(ys);
        }
        R e = new R();
        e.k = k;
        switch (k) {
            case I2D:
                e.i = integer(depth - 1, ys);
                break;
            case FLOOR:
            case SQRT:
            case RABS:
                e.a = real(depth - 1, ys);
                break;
            case RITE:
                e.cond = cond(depth - 1, ys);
                e.a = real(depth - 1, ys);
                e.b = real(depth - 1, ys);
                break;
            default:
                e.a = real(depth - 1, ys);
                e.b = real(depth - 1, ys);
        }
        return e;
    }

    C cond(int depth, int ys) {
        C e = new C();
        int r = rnd.nextInt(10);
        if (depth > 1 && r < 2) {
            CK k = pick(new CK[] {CK.AND, CK.OR, CK.NOT});
            if (k != null) {
                e.k = k;
                e.a = cond(depth - 1, ys);
                if (k != CK.NOT) {
                    e.b = cond(depth - 1, ys);
                }
                return e;
            }
        }
        if (r < 6) {
            e.k = new CK[] {CK.ILT, CK.ILE, CK.IEQ, CK.INE}[rnd.nextInt(4)];
            e.ia = integer(depth, ys);
            e.ib = rnd.nextBoolean() ? leafI() : integer(depth - 1, ys);
        } else {
            e.k = new CK[] {CK.RLT, CK.RLE, CK.REQ}[rnd.nextInt(3)];
            e.ra = real(depth, ys);
            e.rb = rnd.nextBoolean() ? leafR(ys) : real(depth - 1, ys);
        }
        return e;
    }

    // ------------------------------------------------------------------ shrinking

    /** Smaller variants of p, simplest first: fewer constraints, fewer statements, smaller subtrees. */
    static List<Prog> shrinks(Prog p) {
        List<Prog> out = new ArrayList<>();
        for (int k = 0; k < p.constraints.size() && p.constraints.size() > 1; k++) {
            Prog q = p.copy();
            q.constraints.remove(k);
            out.add(q);
        }
        // drop the last statement if no later statement or constraint reads its y
        if (p.cpr.size() > 1 && !reads(p, p.cpr.size() - 1)) {
            Prog q = p.copy();
            q.cpr.remove(q.cpr.size() - 1);
            out.add(q);
        }
        for (int k = 0; k < p.cpr.size(); k++) {
            if (p.cpr.get(k).cond != null) {
                Prog q = p.copy();
                q.cpr.get(k).cond = null;
                q.cpr.get(k).other = null;
                out.add(q);
                Prog q2 = p.copy();
                q2.cpr.get(k).cond = null;
                q2.cpr.get(k).value = q2.cpr.get(k).other;
                q2.cpr.get(k).other = null;
                out.add(q2);
            }
        }
        int nodes = count(p);
        for (int pos = 0; pos < nodes; pos++) {
            for (int alt = 0; alt < 6; alt++) {
                Prog q = p.copy();
                int[] counter = {0};
                boolean[] done = {false};
                walk(q, pos, alt, counter, done);
                if (done[0] && !q.toString().equals(p.toString())) {
                    out.add(q);
                }
            }
        }
        return out;
    }

    private static boolean reads(Prog p, int y) {
        String needle = "y" + y;
        for (C c : p.constraints) {
            if (c.toString().matches(".*\\b" + needle + "\\b.*")) {
                return true;
            }
        }
        return false;
    }

    private static int count(Prog p) {
        int[] counter = {0};
        walk(p, -1, 0, counter, new boolean[1]);
        return counter[0];
    }

    private static void walk(Prog p, int pos, int alt, int[] n, boolean[] done) {
        for (Stmt s : p.cpr) {
            if (s.cond != null) {
                s.cond = c(s.cond, pos, alt, n, done);
                s.other = r(s.other, pos, alt, n, done);
            }
            s.value = r(s.value, pos, alt, n, done);
        }
        for (int k = 0; k < p.constraints.size(); k++) {
            p.constraints.set(k, c(p.constraints.get(k), pos, alt, n, done));
        }
    }

    private static I i(I e, int pos, int alt, int[] n, boolean[] done) {
        if (e == null || done[0]) {
            return e;
        }
        if (n[0]++ == pos) {
            List<I> cand = new ArrayList<>();
            for (I x : new I[] {e.a, e.b, e.d, e.e}) {
                if (x != null) {
                    cand.add(x);
                }
            }
            if (e.k != IK.CONST) {
                I z = new I();
                z.k = IK.CONST;
                z.c = 0;
                cand.add(z);
                I one = new I();
                one.k = IK.CONST;
                one.c = 1;
                cand.add(one);
            }
            if (e.k != IK.VAR0 && e.k != IK.VAR1) {
                I v = new I();
                v.k = IK.VAR0;
                cand.add(v);
            }
            if (alt < cand.size()) {
                done[0] = true;
                return cand.get(alt);
            }
            return e;
        }
        e.a = i(e.a, pos, alt, n, done);
        e.b = i(e.b, pos, alt, n, done);
        e.d = i(e.d, pos, alt, n, done);
        e.e = i(e.e, pos, alt, n, done);
        e.ra = r(e.ra, pos, alt, n, done);
        e.rb = r(e.rb, pos, alt, n, done);
        e.cond = c(e.cond, pos, alt, n, done);
        return e;
    }

    private static R r(R e, int pos, int alt, int[] n, boolean[] done) {
        if (e == null || done[0]) {
            return e;
        }
        if (n[0]++ == pos) {
            List<R> cand = new ArrayList<>();
            for (R x : new R[] {e.a, e.b}) {
                if (x != null) {
                    cand.add(x);
                }
            }
            if (e.k != RK.RCONST) {
                R z = new R();
                z.k = RK.RCONST;
                z.c = 0.0;
                cand.add(z);
            }
            if (e.k != RK.I2D || e.i.k != IK.VAR0) {
                R v = new R();
                v.k = RK.I2D;
                v.i = new I();
                v.i.k = IK.VAR0;
                cand.add(v);
            }
            if (alt < cand.size()) {
                done[0] = true;
                return cand.get(alt);
            }
            return e;
        }
        e.a = r(e.a, pos, alt, n, done);
        e.b = r(e.b, pos, alt, n, done);
        e.i = i(e.i, pos, alt, n, done);
        e.cond = c(e.cond, pos, alt, n, done);
        return e;
    }

    private static C c(C e, int pos, int alt, int[] n, boolean[] done) {
        if (e == null || done[0]) {
            return e;
        }
        if (n[0]++ == pos) {
            List<C> cand = new ArrayList<>();
            for (C x : new C[] {e.a, e.b}) {
                if (x != null) {
                    cand.add(x);
                }
            }
            if (e.k != CK.TRUE) {
                C t = new C();
                t.k = CK.TRUE;
                cand.add(t);
            }
            if (alt < cand.size()) {
                done[0] = true;
                return cand.get(alt);
            }
            return e;
        }
        e.a = c(e.a, pos, alt, n, done);
        e.b = c(e.b, pos, alt, n, done);
        e.ia = i(e.ia, pos, alt, n, done);
        e.ib = i(e.ib, pos, alt, n, done);
        e.ra = r(e.ra, pos, alt, n, done);
        e.rb = r(e.rb, pos, alt, n, done);
        return e;
    }
}
