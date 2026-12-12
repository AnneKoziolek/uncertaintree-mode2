package uncertaintree.vsum;

import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EStructuralFeature;

public class IdAttributeHandleStrategy implements EObjectHandleStrategy {

    @Override
    public String createHandle(EObject eObject) {
        if (eObject == null) {
            throw new IllegalArgumentException("eObject must not be null");
        }

        EStructuralFeature feature = eObject.eClass().getEStructuralFeature("id");
        if (!(feature instanceof EAttribute)) {
            throw new IllegalArgumentException(
                    "EObject " + eObject.eClass().getName() + " has no EAttribute 'id'");
        }

        Object idValue = eObject.eGet(feature);
        if (idValue == null) {
            throw new IllegalArgumentException(
                    "EObject " + eObject.eClass().getName() + " has null id");
        }

        return eObject.eClass().getEPackage().getNsURI()
                + "::" + eObject.eClass().getName()
                + "::" + idValue;
    }
}