package uncertaintree.vsum;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.util.EcoreUtil;

public class EMFUriHandleStrategy implements EObjectHandleStrategy {

    @Override
    public String createHandle(EObject eObject) {
        if (eObject == null) {
            throw new IllegalArgumentException("eObject must not be null");
        }
        return EcoreUtil.getURI(eObject).toString();
    }
}