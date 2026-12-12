package uncertaintree.stateextraction;

import java.util.List;

import org.eclipse.emf.ecore.EObject;

import uncertainty.UncertaintyAnnotationRepository;

public interface EObjectStateSpaceExplorer {

    /**
     * Explores all possible concrete states of the given EObject under the provided uncertainty model.
     *
     * For now:
     * - exact support for discrete numeric ranges
     * - continuous ranges are detected but not enumerated exactly
     */
    List<EObjectState> exploreStates(UncertaintyAnnotationRepository uncertaintyModel, EObject eObject);
}