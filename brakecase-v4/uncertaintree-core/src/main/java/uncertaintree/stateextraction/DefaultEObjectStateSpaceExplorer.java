package uncertaintree.stateextraction;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EObject;

import uncertainty.Uncertainty;
import uncertainty.UncertaintyAnnotationRepository;

public class DefaultEObjectStateSpaceExplorer implements EObjectStateSpaceExplorer {

    private final UncertaintyDimensionResolver uncertaintyDimensionResolver = new UncertaintyDimensionResolver();

    @Override
    public List<EObjectState> exploreStates(UncertaintyAnnotationRepository repository, EObject eObject) {
        if (repository == null) {
            throw new IllegalArgumentException("repository must not be null");
        }
        if (eObject == null) {
            throw new IllegalArgumentException("eObject must not be null");
        }

        List<ResolvedUncertaintyDimension> dimensions = resolveRelevantDimensions(repository, eObject);

        if (dimensions.isEmpty()) {
            Map<String, Object> currentState = createCurrentAttributeMap(eObject);
            return List.of(new EObjectState(1.0f, currentState));
        }

        List<ProbabilisticAssignment> concreteAssignments = cartesianProduct(dimensions);
        List<EObjectState> result = new ArrayList<>(concreteAssignments.size());

        for (ProbabilisticAssignment probabilisticAssignment : concreteAssignments) {
            result.add(new EObjectState(probabilisticAssignment.getProbability(), probabilisticAssignment.getValues()));
        }

        return result;
    }

    private List<ResolvedUncertaintyDimension> resolveRelevantDimensions(
            UncertaintyAnnotationRepository repository,
            EObject targetEObject) {

        List<ResolvedUncertaintyDimension> dimensions = new ArrayList<>();

        for (Uncertainty uncertainty : repository.getUncertainties()) {
            ResolvedUncertaintyDimension dimension = uncertaintyDimensionResolver.resolve(uncertainty, targetEObject);
            if (dimension != null) {
                dimensions.add(dimension);
            }
        }

        return dimensions;
    }

    private Map<String, Object> createCurrentAttributeMap(EObject eObject) {
        Map<String, Object> state = new LinkedHashMap<>();

        for (EAttribute attribute : eObject.eClass().getEAllAttributes()) {
            state.put(attribute.getName(), eObject.eGet(attribute));
        }

        return state;
    }

    private List<ProbabilisticAssignment> cartesianProduct(List<ResolvedUncertaintyDimension> dimensions) {
        List<ProbabilisticAssignment> result = new ArrayList<>();
        backtrack(dimensions, 0, new LinkedHashMap<>(), 1.0f, result);
        return result;
    }

    private void backtrack(
        List<ResolvedUncertaintyDimension> dimensions,
        int index,
        Map<String, Object> current,
        float currentProbability,
        List<ProbabilisticAssignment> result) {

        if (index == dimensions.size()) {
            result.add(new ProbabilisticAssignment(current, currentProbability));
            return;
        }

        ResolvedUncertaintyDimension dimension = dimensions.get(index);
        for (PossibleValue possibleValue : dimension.getPossibleValues()) {
            current.put(dimension.getAttributeName(), possibleValue.getValue());
            backtrack(
                    dimensions,
                    index + 1,
                    current,
                    currentProbability * possibleValue.getProbability(),
                    result
            );
        }
        current.remove(dimension.getAttributeName());
    }
}
