package uncertaintree.vsum.execution;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import org.eclipse.emf.ecore.EObject;

import uncertainty.UncertaintyAnnotationRepository;
import uncertaintree.ocl.OclEvaluationResult;
import uncertaintree.vsum.VSUMState;
import uncertaintree.vsum.VSUMStateExplorer;

public class VSUMUncertaintyAnalysisService<VIEW_DEFINITION> {

    private final VSUMStateExplorer stateExplorer;
    private final VsumStateExecutor<VIEW_DEFINITION> executor;

    public VSUMUncertaintyAnalysisService(
            VSUMStateExplorer stateExplorer,
            VsumStateExecutor<VIEW_DEFINITION> executor) {
        this.stateExplorer = stateExplorer;
        this.executor = executor;
    }

    public List<VsumStateExecutionResult> analyze(
            UncertaintyAnnotationRepository repository,
            Collection<? extends EObject> vsumRoots,
            VIEW_DEFINITION viewDefinition,
            VsumStateEvaluator<OclEvaluationResult> evaluator) {

        List<VSUMState> states = stateExplorer.exploreStates(repository, vsumRoots);
        List<VsumStateExecutionResult> results = new ArrayList<>(states.size());

        for (VSUMState state : states) {
            OclEvaluationResult evaluation =
                    executor.applyCommitAndEvaluate(viewDefinition, state, evaluator);
            results.add(new VsumStateExecutionResult(state, evaluation));
        }

        return results;
    }
}