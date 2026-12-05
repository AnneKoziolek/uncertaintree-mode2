package uncertaintree.vsum;

import java.util.Collection;
import java.util.List;

import org.eclipse.emf.ecore.EObject;

import uncertainty.UncertaintyAnnotationRepository;

public interface UncertainEObjectSelector {

    /**
     * Returns the uncertain source EObjects within the given VSUM scope.
     * Only source objects should be returned here, not derived/propagated ones.
     */
    List<EObject> selectUncertainEObjects(
            UncertaintyAnnotationRepository repository,
            Collection<? extends EObject> vsumRoots
    );
}