package uncertaintree.vsum.execution;

import uncertaintree.ocl.OclEvaluationResult;
import uncertaintree.vsum.VSUMState;

public final class VsumStateExecutionResult {

    private final VSUMState state;
    private final OclEvaluationResult evaluation;

    public VsumStateExecutionResult(VSUMState state, OclEvaluationResult evaluation) {
        this.state = state;
        this.evaluation = evaluation;
    }

    public VSUMState getState() {
        return state;
    }

    public OclEvaluationResult getEvaluation() {
        return evaluation;
    }

    public boolean isConsistent() {
        return evaluation != null && evaluation.isGloballyConsistent();
    }
}