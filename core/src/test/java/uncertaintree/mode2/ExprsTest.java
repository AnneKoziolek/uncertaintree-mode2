package uncertaintree.mode2;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import za.ac.sun.cs.green.expr.BinaryOperation;
import za.ac.sun.cs.green.expr.Expression;
import za.ac.sun.cs.green.expr.IntVariable;
import za.ac.sun.cs.green.expr.Operation;
import za.ac.sun.cs.green.expr.RealConstant;
import za.ac.sun.cs.green.expr.UnaryOperation;

/** The unabbreviated prefix form equals the display form wherever that one is not cut. */
class ExprsTest {

    @Test
    void prefixIsTheUncutBriefForm() {
        Expression x = new UnaryOperation(Operation.Operator.BV2R, new IntVariable("d", 0, 400));
        Expression half = new BinaryOperation(Operation.Operator.DIV, x, new RealConstant(2.0));
        Expression e = new UnaryOperation(Operation.Operator.NOT, new BinaryOperation(Operation.Operator.LE,
                new RealConstant(27225.0), new BinaryOperation(Operation.Operator.MUL, half, half)));
        assertEquals(Exprs.brief(e, 100), Exprs.prefix(e));
        assertEquals("!(<=(27225.0, *(/(BV2R(d), 2.0), /(BV2R(d), 2.0))))", Exprs.prefix(e));
    }

    @Test
    void deepExpressionsDoNotOverflow() {
        Expression e = new IntVariable("d", 0, 400);
        for (int i = 0; i < 100_000; i++) {
            e = new UnaryOperation(Operation.Operator.NEG, e);
        }
        assertEquals(100_000 * 2 + 1 + 100_000, Exprs.prefix(e).length());
    }

    @Test
    void writtenExpressionsReadBackEqual() {
        Expression x = new UnaryOperation(Operation.Operator.BV2R, new IntVariable("d", 0, 400));
        Expression half = new BinaryOperation(Operation.Operator.DIV, x, new RealConstant(2.0));
        Expression e = new UnaryOperation(Operation.Operator.NOT, new BinaryOperation(Operation.Operator.LE,
                new RealConstant(27225.0), new BinaryOperation(Operation.Operator.MUL, half, half)));
        Expression back = Exprs.read(Exprs.write(e));
        assertEquals(Exprs.prefix(e), Exprs.prefix(back));
        assertEquals(e, back);
    }

    @Test
    void moderatelyDeepExpressionsSurviveTheRoundTrip() {
        Expression e = new IntVariable("d", 0, 400);
        for (int i = 0; i < 500; i++) {
            e = new BinaryOperation(Operation.Operator.ADD, e, new za.ac.sun.cs.green.expr.IntConstant(i));
        }
        assertEquals(Exprs.prefix(e), Exprs.prefix(Exprs.read(Exprs.write(e))));
    }
}
