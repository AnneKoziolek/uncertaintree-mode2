package uncertaintree.vsum.execution;

import java.util.List;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.util.EcoreUtil;

public class IdBasedVsumObjectResolver implements VsumObjectResolver {

    @Override
    public EObject resolve(List<EObject> candidates, String objectHandle) {
        for (EObject candidate : candidates) {
            String candidateHandle = buildHandle(candidate);
            if (objectHandle.equals(candidateHandle)) {
                return candidate;
            }
            if (matchesUriHandle(candidate, objectHandle)) {
                return candidate;
            }
        }
        return null;
    }

    private String buildHandle(EObject eObject) {
        EStructuralFeature feature = eObject.eClass().getEStructuralFeature("id");
        if (!(feature instanceof EAttribute)) {
            return null;
        }

        Object idValue = eObject.eGet(feature);
        if (idValue == null) {
            return null;
        }

        return eObject.eClass().getEPackage().getNsURI()
                + "::" + eObject.eClass().getName()
                + "::" + idValue;
    }

    private boolean matchesUriHandle(EObject eObject, String objectHandle) {
        URI requestedUri = URI.createURI(objectHandle);
        URI candidateUri = EcoreUtil.getURI(eObject);
        if (requestedUri == null || candidateUri == null) {
            return false;
        }

        if (requestedUri.equals(candidateUri)) {
            return true;
        }

        String requestedFragment = requestedUri.fragment();
        String candidateFragment = candidateUri.fragment();
        if (requestedFragment == null || candidateFragment == null) {
            return false;
        }

        String requestedLastSegment = requestedUri.lastSegment();
        String candidateLastSegment = candidateUri.lastSegment();
        return requestedFragment.equals(candidateFragment)
                && requestedLastSegment != null
                && requestedLastSegment.equals(candidateLastSegment);
    }
}