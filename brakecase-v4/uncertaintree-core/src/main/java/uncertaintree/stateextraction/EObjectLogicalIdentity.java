package uncertaintree.stateextraction;

import org.eclipse.emf.common.util.URI;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.emf.ecore.util.EcoreUtil;

/**
 * Compares EMF elements by logical identity (resolved proxy + URI), not only Java reference
 * equality. Needed when the same model element appears as different in-memory instances
 * (e.g. cross-references vs. view navigation).
 */
public final class EObjectLogicalIdentity {

    private EObjectLogicalIdentity() {
    }

    public static boolean same(EObject a, EObject b) {
        if (a == b) {
            return true;
        }
        if (a == null || b == null) {
            return false;
        }
        ResourceSet rs = resourceSetPreferring(a, b);
        EObject ra = resolveIn(rs, a);
        EObject rb = resolveIn(rs, b);
        if (ra == rb) {
            return true;
        }
        URI ua = uriOf(ra);
        URI ub = uriOf(rb);
        return ua != null && ua.equals(ub);
    }

    private static EObject resolveIn(ResourceSet rs, EObject o) {
        if (rs != null) {
            return EcoreUtil.resolve(o, rs);
        }
        Resource resource = o.eResource();
        if (resource != null && resource.getResourceSet() != null) {
            return EcoreUtil.resolve(o, resource.getResourceSet());
        }
        return o;
    }

    private static URI uriOf(EObject o) {
        URI u = EcoreUtil.getURI(o);
        if (u == null || u.isEmpty()) {
            return null;
        }
        return u;
    }

    private static ResourceSet resourceSetPreferring(EObject a, EObject b) {
        Resource ra = a.eResource();
        if (ra != null && ra.getResourceSet() != null) {
            return ra.getResourceSet();
        }
        Resource rb = b.eResource();
        if (rb != null && rb.getResourceSet() != null) {
            return rb.getResourceSet();
        }
        return null;
    }
}
