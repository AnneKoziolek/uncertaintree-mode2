package uncertaintree.mode2.synthetic.prog;

import java.util.ArrayList;
import java.util.List;

/**
 * Generated "consistency preservation" programs for layer D of docs/mode2-test-plan.md (stack
 * repository): a CPR as a list of assignments to the real attributes y0..y2 of one node, and
 * constraints as conditions over x0, x1 (int sources), r0 (real) and the y's.
 *
 * <p>This package is in the branch-recording scope of the test run (branch.prefixes), so the
 * interpreter's own Java branches, switches, conversions and library calls are what Mode 2
 * records. The constructs are chosen after the gaps in experiments/ecmfa2027/proofs/GAPS.md:
 * tableswitch and lookupswitch (D1), double remainder (D2), Double.compare as a value (D4),
 * int division by a variable (G2), Math.abs/floor/sqrt (G12), Math.min/max (G13), d2i (G3).
 * The interpreter works on primitives only, so a value's tag travels with it.
 */
public final class Prog {

    public enum IK { VAR0, VAR1, CONST, ADD, SUB, MUL, DIV, MOD, ABS, MIN, MAX, TSWITCH, LSWITCH, CMP, D2I, ITE }

    public enum RK { I2D, R0, RCONST, Y, RADD, RSUB, RMUL, RDIV, RMOD, FLOOR, SQRT, RABS, RMIN, RITE }

    public enum CK { ILT, ILE, IEQ, INE, RLT, RLE, REQ, AND, OR, NOT, TRUE }

    /** Integer expression. */
    public static final class I {
        public IK k;
        public int c;
        public I a;
        public I b;
        public I d;
        public I e;
        public R ra;
        public R rb;
        public C cond;

        public I copy() {
            I n = new I();
            n.k = k;
            n.c = c;
            n.a = a == null ? null : a.copy();
            n.b = b == null ? null : b.copy();
            n.d = d == null ? null : d.copy();
            n.e = e == null ? null : e.copy();
            n.ra = ra == null ? null : ra.copy();
            n.rb = rb == null ? null : rb.copy();
            n.cond = cond == null ? null : cond.copy();
            return n;
        }

        @Override
        public String toString() {
            switch (k) {
                case VAR0: return "x0";
                case VAR1: return "x1";
                case CONST: return String.valueOf(c);
                case ADD: return "(" + a + " + " + b + ")";
                case SUB: return "(" + a + " - " + b + ")";
                case MUL: return "(" + a + " * " + b + ")";
                case DIV: return "idiv(" + a + ", " + b + ")";
                case MOD: return "imod(" + a + ", " + b + ")";
                case ABS: return "Math.abs(" + a + ")";
                case MIN: return "Math.min(" + a + ", " + b + ")";
                case MAX: return "Math.max(" + a + ", " + b + ")";
                case TSWITCH: return "tswitch(" + a + "; 0:" + b + ", 1:" + d + ", 2:" + e + ", else:" + c + ")";
                case LSWITCH: return "lswitch(" + a + "; -3:" + b + ", 5:" + d + ", 100:" + e + ", else:" + c + ")";
                case CMP: return "Double.compare(" + ra + ", " + rb + ")";
                case D2I: return "(int) " + ra;
                case ITE: return "(" + cond + " ? " + a + " : " + b + ")";
                default: throw new IllegalStateException(String.valueOf(k));
            }
        }
    }

    /** Real expression. */
    public static final class R {
        public RK k;
        public double c;
        public int y;
        public R a;
        public R b;
        public I i;
        public C cond;

        public R copy() {
            R n = new R();
            n.k = k;
            n.c = c;
            n.y = y;
            n.a = a == null ? null : a.copy();
            n.b = b == null ? null : b.copy();
            n.i = i == null ? null : i.copy();
            n.cond = cond == null ? null : cond.copy();
            return n;
        }

        @Override
        public String toString() {
            switch (k) {
                case I2D: return "(double) " + i;
                case R0: return "r0";
                case RCONST: return String.valueOf(c);
                case Y: return "y" + y;
                case RADD: return "(" + a + " + " + b + ")";
                case RSUB: return "(" + a + " - " + b + ")";
                case RMUL: return "(" + a + " * " + b + ")";
                case RDIV: return "rdiv(" + a + ", " + b + ")";
                case RMOD: return "(" + a + " % " + b + ")";
                case FLOOR: return "Math.floor(" + a + ")";
                case SQRT: return "Math.sqrt(" + a + ")";
                case RABS: return "Math.abs(" + a + ")";
                case RMIN: return "Math.min(" + a + ", " + b + ")";
                case RITE: return "(" + cond + " ? " + a + " : " + b + ")";
                default: throw new IllegalStateException(String.valueOf(k));
            }
        }
    }

    /** Condition. */
    public static final class C {
        public CK k;
        public I ia;
        public I ib;
        public R ra;
        public R rb;
        public C a;
        public C b;

        public C copy() {
            C n = new C();
            n.k = k;
            n.ia = ia == null ? null : ia.copy();
            n.ib = ib == null ? null : ib.copy();
            n.ra = ra == null ? null : ra.copy();
            n.rb = rb == null ? null : rb.copy();
            n.a = a == null ? null : a.copy();
            n.b = b == null ? null : b.copy();
            return n;
        }

        @Override
        public String toString() {
            switch (k) {
                case ILT: return ia + " < " + ib;
                case ILE: return ia + " <= " + ib;
                case IEQ: return ia + " == " + ib;
                case INE: return ia + " != " + ib;
                case RLT: return ra + " < " + rb;
                case RLE: return ra + " <= " + rb;
                case REQ: return ra + " == " + rb;
                case AND: return "(" + a + " && " + b + ")";
                case OR: return "(" + a + " || " + b + ")";
                case NOT: return "!(" + a + ")";
                case TRUE: return "true";
                default: throw new IllegalStateException(String.valueOf(k));
            }
        }
    }

    /** y[target] := value, or, with a condition, y[target] := cond ? value : other (as an if statement). */
    public static final class Stmt {
        public int target;
        public C cond;
        public R value;
        public R other;

        public Stmt copy() {
            Stmt s = new Stmt();
            s.target = target;
            s.cond = cond == null ? null : cond.copy();
            s.value = value == null ? null : value.copy();
            s.other = other == null ? null : other.copy();
            return s;
        }

        @Override
        public String toString() {
            if (cond == null) {
                return "y" + target + " = " + value + ";";
            }
            return "if (" + cond + ") y" + target + " = " + value + "; else y" + target + " = " + other + ";";
        }
    }

    public final List<Stmt> cpr = new ArrayList<>();
    public final List<C> constraints = new ArrayList<>();

    public Prog copy() {
        Prog p = new Prog();
        cpr.forEach(s -> p.cpr.add(s.copy()));
        constraints.forEach(c -> p.constraints.add(c.copy()));
        return p;
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("cpr {\n");
        cpr.forEach(s -> sb.append("  ").append(s).append('\n'));
        sb.append("}\n");
        for (int i = 0; i < constraints.size(); i++) {
            sb.append("inv c").append(i).append(": ").append(constraints.get(i)).append('\n');
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ interpreter

    /** The state the interpreter reads and writes: the node's attribute values. */
    public static final class State {
        public int x0;
        public int x1;
        public double r0;
        public final double[] y = new double[3];
    }

    /** Runs the CPR on the state (writes y's). */
    public void runCpr(State s) {
        for (Stmt st : cpr) {
            if (st.cond == null) {
                s.y[st.target] = r(st.value, s);
            } else if (c(st.cond, s)) {
                s.y[st.target] = r(st.value, s);
            } else {
                s.y[st.target] = r(st.other, s);
            }
        }
    }

    /** Verdict of constraint k on the state. */
    public boolean holds(int k, State s) {
        return c(constraints.get(k), s);
    }

    static int i(I e, State s) {
        switch (e.k) {
            case VAR0:
                return s.x0;
            case VAR1:
                return s.x1;
            case CONST:
                return e.c;
            case ADD:
                return i(e.a, s) + i(e.b, s);
            case SUB:
                return i(e.a, s) - i(e.b, s);
            case MUL:
                return i(e.a, s) * i(e.b, s);
            case DIV: {
                int n = i(e.a, s);
                int d = i(e.b, s);
                if (d == 0) {
                    return 0;
                }
                return n / d;
            }
            case MOD: {
                int n = i(e.a, s);
                int d = i(e.b, s);
                if (d == 0) {
                    return 0;
                }
                return n % d;
            }
            case ABS:
                return Math.abs(i(e.a, s));
            case MIN:
                return Math.min(i(e.a, s), i(e.b, s));
            case MAX:
                return Math.max(i(e.a, s), i(e.b, s));
            case TSWITCH:
                switch (i(e.a, s)) {
                    case 0:
                        return i(e.b, s);
                    case 1:
                        return i(e.d, s);
                    case 2:
                        return i(e.e, s);
                    default:
                        return e.c;
                }
            case LSWITCH:
                switch (i(e.a, s)) {
                    case -3:
                        return i(e.b, s);
                    case 5:
                        return i(e.d, s);
                    case 100:
                        return i(e.e, s);
                    default:
                        return e.c;
                }
            case CMP:
                return Double.compare(r(e.ra, s), r(e.rb, s));
            case D2I:
                return (int) r(e.ra, s);
            case ITE:
                if (c(e.cond, s)) {
                    return i(e.a, s);
                }
                return i(e.b, s);
            default:
                throw new IllegalStateException(String.valueOf(e.k));
        }
    }

    static double r(R e, State s) {
        switch (e.k) {
            case I2D:
                return i(e.i, s);
            case R0:
                return s.r0;
            case RCONST:
                return e.c;
            case Y:
                return s.y[e.y];
            case RADD:
                return r(e.a, s) + r(e.b, s);
            case RSUB:
                return r(e.a, s) - r(e.b, s);
            case RMUL:
                return r(e.a, s) * r(e.b, s);
            case RDIV: {
                double n = r(e.a, s);
                double d = r(e.b, s);
                if (d == 0.0) {
                    return 0.0;
                }
                return n / d;
            }
            case RMOD:
                return r(e.a, s) % r(e.b, s);
            case FLOOR:
                return Math.floor(r(e.a, s));
            case SQRT:
                return Math.sqrt(r(e.a, s));
            case RABS:
                return Math.abs(r(e.a, s));
            case RMIN:
                return Math.min(r(e.a, s), r(e.b, s));
            case RITE:
                if (c(e.cond, s)) {
                    return r(e.a, s);
                }
                return r(e.b, s);
            default:
                throw new IllegalStateException(String.valueOf(e.k));
        }
    }

    static boolean c(C e, State s) {
        switch (e.k) {
            case ILT:
                return i(e.ia, s) < i(e.ib, s);
            case ILE:
                return i(e.ia, s) <= i(e.ib, s);
            case IEQ:
                return i(e.ia, s) == i(e.ib, s);
            case INE:
                return i(e.ia, s) != i(e.ib, s);
            case RLT:
                return r(e.ra, s) < r(e.rb, s);
            case RLE:
                return r(e.ra, s) <= r(e.rb, s);
            case REQ:
                return r(e.ra, s) == r(e.rb, s);
            case AND:
                return c(e.a, s) && c(e.b, s);
            case OR:
                return c(e.a, s) || c(e.b, s);
            case NOT:
                return !c(e.a, s);
            case TRUE:
                return true;
            default:
                throw new IllegalStateException(String.valueOf(e.k));
        }
    }
}
