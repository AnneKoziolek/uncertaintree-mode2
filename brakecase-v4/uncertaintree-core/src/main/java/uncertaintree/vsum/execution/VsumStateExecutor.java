package uncertaintree.vsum.execution;

import java.util.Map;

import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EReference;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.util.EcoreUtil;

import uncertaintree.stateextraction.EObjectState;
import uncertaintree.stateextraction.UncertaintyDimensionResolver;
import uncertaintree.vsum.EObjectStateChoice;
import uncertaintree.vsum.VSUMState;

public class VsumStateExecutor<VIEW_DEFINITION> {

    private final VsumViewProvider<VIEW_DEFINITION> viewProvider;

    public VsumStateExecutor(VsumViewProvider<VIEW_DEFINITION> viewProvider) {
        this.viewProvider = viewProvider;
    }

    public void applyAndCommit(VIEW_DEFINITION viewDefinition, VSUMState vsumState) {
        try (VsumViewSession session = viewProvider.checkoutIsolated(viewDefinition)) {
            applyState(session, vsumState);
            session.commit();
        }
    }

    public <R> R applyCommitAndEvaluate(
            VIEW_DEFINITION viewDefinition,
            VSUMState vsumState,
            VsumStateEvaluator<R> evaluator) {

        try (VsumViewSession session = viewProvider.checkoutIsolated(viewDefinition)) {
            applyState(session, vsumState);
            session.commit();
            return evaluator.evaluate(session, vsumState);
        }
    }

    private void applyState(VsumViewSession session, VSUMState vsumState) {
        for (EObjectStateChoice choice : vsumState.getChoices()) {
            EObject target = session.resolve(choice.getObjectHandle());
            if (target == null) {
                throw new IllegalStateException(
                        "Could not resolve target EObject for handle: " + choice.getObjectHandle());
            }
            applyEObjectState(session, target, choice.getEObjectState());
        }
    }

    private void applyEObjectState(VsumViewSession session, EObject target, EObjectState eObjectState) {
        Object existenceDecision = eObjectState.getAttributeValues().get(
                UncertaintyDimensionResolver.existenceActionAttributeName());
        if (existenceDecision != null) {
            if (!(existenceDecision instanceof Boolean exists)) {
                throw new IllegalArgumentException(
                        "Existence action must be boolean for " + target.eClass().getName());
            }
            if (!exists) {
                EcoreUtil.delete(target, true);
                return;
            }
        }

        for (Map.Entry<String, Object> entry : eObjectState.getAttributeValues().entrySet()) {
            String attributeName = entry.getKey();
            Object value = entry.getValue();

            if (UncertaintyDimensionResolver.isExistenceActionAttributeName(attributeName)) {
                continue;
            }

            EStructuralFeature feature = target.eClass().getEStructuralFeature(attributeName);
            if (feature == null) {
                throw new IllegalArgumentException(
                        "Feature '" + attributeName + "' not found on " + target.eClass().getName());
            }
            if (!feature.isChangeable()) {
                throw new IllegalArgumentException(
                        "Feature '" + attributeName + "' is not changeable on " + target.eClass().getName());
            }

            if (feature instanceof EAttribute) {
                target.eSet(feature, value);
                continue;
            }
            if (feature instanceof EReference) {
                if (!(value instanceof String handle)) {
                    throw new IllegalArgumentException(
                            "Reference feature '" + attributeName + "' expects a handle String but got: " + value);
                }
                EObject referencedTarget = session.resolve(handle);
                target.eSet(feature, referencedTarget);
                continue;
            }

            throw new IllegalArgumentException(
                    "Feature '" + attributeName + "' is neither EAttribute nor EReference on "
                            + target.eClass().getName());
        }
    }
}