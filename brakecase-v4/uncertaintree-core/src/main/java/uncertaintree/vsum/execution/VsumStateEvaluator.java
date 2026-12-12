package uncertaintree.vsum.execution;

import uncertaintree.vsum.VSUMState;

public interface VsumStateEvaluator<R> {

  R evaluate(VsumViewSession session, VSUMState appliedState);
}
