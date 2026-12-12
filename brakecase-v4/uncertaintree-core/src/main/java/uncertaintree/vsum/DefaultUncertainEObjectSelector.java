package uncertaintree.vsum;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import org.eclipse.emf.common.util.TreeIterator;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.util.EcoreUtil;

import uncertaintree.stateextraction.EObjectLogicalIdentity;
import uncertainty.Uncertainty;
import uncertainty.UncertaintyAnnotationRepository;
import uncertainty.UncertaintyLocation;

public class DefaultUncertainEObjectSelector implements UncertainEObjectSelector {

    @Override
    public List<EObject> selectUncertainEObjects(
            UncertaintyAnnotationRepository repository,
            Collection<? extends EObject> vsumRoots) {

        if (repository == null) {
            throw new IllegalArgumentException("repository must not be null");
        }
        if (vsumRoots == null) {
            throw new IllegalArgumentException("vsumRoots must not be null");
        }

        List<EObject> result = new ArrayList<>();

        for (Uncertainty uncertainty : repository.getUncertainties()) {
            if (uncertainty == null) {
                continue;
            }

            UncertaintyLocation location = uncertainty.getUncertaintyLocation();
            if (location == null || location.getReferencedComponents() == null) {
                continue;
            }

            for (EObject candidate : location.getReferencedComponents()) {
                if (candidate != null && isInScope(candidate, vsumRoots)) {
                    addIfNotLogicallyPresent(result, candidate);
                }
            }
        }

        return result;
    }

    private static void addIfNotLogicallyPresent(List<EObject> acc, EObject candidate) {
        for (EObject existing : acc) {
            if (EObjectLogicalIdentity.same(existing, candidate)) {
                return;
            }
        }
        acc.add(candidate);
    }

    private boolean isInScope(EObject candidate, Collection<? extends EObject> roots) {
        for (EObject root : roots) {
            if (root == null) {
                continue;
            }
            if (EObjectLogicalIdentity.same(root, candidate)) {
                return true;
            }
            if (EcoreUtil.isAncestor(root, candidate)) {
                return true;
            }
            TreeIterator<EObject> iterator = root.eAllContents();
            while (iterator.hasNext()) {
                if (EObjectLogicalIdentity.same(iterator.next(), candidate)) {
                    return true;
                }
            }
        }
        return false;
    }
}