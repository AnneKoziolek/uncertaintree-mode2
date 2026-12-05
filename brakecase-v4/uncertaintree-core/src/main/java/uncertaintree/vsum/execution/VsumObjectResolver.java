package uncertaintree.vsum.execution;

import java.util.List;

import org.eclipse.emf.ecore.EObject;

public interface VsumObjectResolver {
    EObject resolve(List<EObject> candidates, String objectHandle);
}