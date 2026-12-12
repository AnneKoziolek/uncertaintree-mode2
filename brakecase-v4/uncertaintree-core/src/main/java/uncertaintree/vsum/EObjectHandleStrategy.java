package uncertaintree.vsum;

import org.eclipse.emf.ecore.EObject;

public interface EObjectHandleStrategy {

    /**
     * Creates a stable handle for an EObject that can later be resolved
     * inside a checked-out view.
     */
    String createHandle(EObject eObject);
}
