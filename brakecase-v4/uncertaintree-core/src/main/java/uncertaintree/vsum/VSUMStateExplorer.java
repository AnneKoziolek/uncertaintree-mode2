package uncertaintree.vsum;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.eclipse.emf.ecore.EObject;

import uncertainty.Uncertainty;
import uncertainty.UncertaintyAnnotationRepository;
import uncertaintree.stateextraction.EObjectLogicalIdentity;
import uncertaintree.stateextraction.EObjectState;
import uncertaintree.stateextraction.EObjectStateSpaceExplorer;
import uncertaintree.stateextraction.PossibleValue;
import uncertaintree.stateextraction.ResolvedUncertaintyDimension;
import uncertaintree.stateextraction.UncertaintyDimensionResolver;

public class VSUMStateExplorer {

    private final EObjectStateSpaceExplorer eObjectStateSpaceExplorer;
    private final UncertainEObjectSelector uncertainEObjectSelector;
    private final EObjectHandleStrategy eObjectHandleStrategy;
    private final UncertaintyDimensionResolver uncertaintyDimensionResolver = new UncertaintyDimensionResolver();

    public VSUMStateExplorer(
            EObjectStateSpaceExplorer eObjectStateSpaceExplorer,
            UncertainEObjectSelector uncertainEObjectSelector,
            EObjectHandleStrategy eObjectHandleStrategy) {

        this.eObjectStateSpaceExplorer = eObjectStateSpaceExplorer;
        this.uncertainEObjectSelector = uncertainEObjectSelector;
        this.eObjectHandleStrategy = eObjectHandleStrategy;
    }

    public List<VSUMState> exploreStates(
            UncertaintyAnnotationRepository repository,
            Collection<? extends EObject> vsumRoots) {

        if (repository == null) {
            throw new IllegalArgumentException("repository must not be null");
        }
        if (vsumRoots == null) {
            throw new IllegalArgumentException("vsumRoots must not be null");
        }

        List<EObject> uncertainEObjects =
                uncertainEObjectSelector.selectUncertainEObjects(repository, vsumRoots);

        if (uncertainEObjects.isEmpty()) {
            return List.of(new VSUMState(1.0f, List.of()));
        }

        List<UncertaintyStateDimension> dimensions = resolveUncertaintyDimensions(repository, uncertainEObjects);
        if (dimensions.isEmpty()) {
            return List.of(new VSUMState(1.0f, List.of()));
        }

        List<VSUMState> result = new ArrayList<>();
        backtrack(dimensions, 0, new LinkedHashMap<>(), List.of(), 1.0f, result);
        return result;
    }

    private List<UncertaintyStateDimension> resolveUncertaintyDimensions(
            UncertaintyAnnotationRepository repository,
            List<EObject> inScopeUncertainObjects) {

        List<UncertaintyStateDimension> dimensions = new ArrayList<>();

        for (Uncertainty uncertainty : repository.getUncertainties()) {
            if (uncertainty == null) {
                continue;
            }

            List<EObject> referencedObjects = collectDistinctReferencedObjectsInScope(uncertainty, inScopeUncertainObjects);
            if (referencedObjects.isEmpty()) {
                continue;
            }

            dimensions.add(resolveUncertaintyDimension(uncertainty, referencedObjects));
        }

        return dimensions;
    }

    private List<EObject> collectDistinctReferencedObjectsInScope(
            Uncertainty uncertainty,
            List<EObject> inScopeUncertainObjects) {

        List<EObject> result = new ArrayList<>();

        if (uncertainty.getUncertaintyLocation() == null
                || uncertainty.getUncertaintyLocation().getReferencedComponents() == null) {
            return result;
        }

        for (EObject referencedObject : uncertainty.getUncertaintyLocation().getReferencedComponents()) {
            if (referencedObject == null) {
                continue;
            }
            if (!isLogicallyContainedIn(referencedObject, inScopeUncertainObjects)) {
                continue;
            }
            addIfNotLogicallyPresent(result, referencedObject);
        }

        return result;
    }

    private UncertaintyStateDimension resolveUncertaintyDimension(
            Uncertainty uncertainty,
            List<EObject> referencedObjects) {

        List<ResolvedObjectDimension> resolvedObjects = new ArrayList<>(referencedObjects.size());

        for (EObject referencedObject : referencedObjects) {
            ResolvedUncertaintyDimension resolvedDimension =
                    uncertaintyDimensionResolver.resolve(uncertainty, referencedObject);

            if (resolvedDimension == null) {
                throw new IllegalArgumentException(
                        "Uncertainty '" + safeUncertaintyId(uncertainty) + "' references EObject "
                        + eObjectHandleStrategy.createHandle(referencedObject)
                        + " but its parameter location cannot be resolved there.");
            }

            resolvedObjects.add(new ResolvedObjectDimension(referencedObject, resolvedDimension));
        }

        if (resolvedObjects.size() == 1) {
            return resolveSingleObjectUncertaintyDimension(uncertainty, resolvedObjects.get(0));
        }

        return resolveGroupedUncertaintyDimension(uncertainty, resolvedObjects);
    }

    private UncertaintyStateDimension resolveSingleObjectUncertaintyDimension(
            Uncertainty uncertainty,
            ResolvedObjectDimension resolvedObject) {

        List<UncertaintyRealization> realizations = new ArrayList<>();

        for (PossibleValue value : resolvedObject.dimension().getPossibleValues()) {
            EObjectStateChoice choice = toSingleAttributeChoice(resolvedObject.object(), resolvedObject.dimension(), value);
            realizations.add(new UncertaintyRealization(
                    uncertainty,
                    value.getRealizationKey(),
                    value.getProbability(),
                    List.of(resolvedObject.object()),
                    List.of(choice),
                    List.of(value.getValue())));
        }

        return new UncertaintyStateDimension(safeUncertaintyId(uncertainty), realizations);
    }

    private UncertaintyStateDimension resolveGroupedUncertaintyDimension(
            Uncertainty uncertainty,
            List<ResolvedObjectDimension> resolvedObjects) {

        LinkedHashMap<Object, GroupedRealizationBuilder> builders = new LinkedHashMap<>();
        int expectedObjectCount = resolvedObjects.size();

        for (ResolvedObjectDimension resolvedObject : resolvedObjects) {
            for (PossibleValue value : resolvedObject.dimension().getPossibleValues()) {
                Object realizationKey = value.getRealizationKey();
                GroupedRealizationBuilder builder = builders.computeIfAbsent(
                        realizationKey,
                        ignored -> new GroupedRealizationBuilder(value.getProbability()));

                builder.assertProbabilityCompatible(value.getProbability(), uncertainty);
                builder.addChoice(
                    resolvedObject.object(),
                    toSingleAttributeChoice(resolvedObject.object(), resolvedObject.dimension(), value),
                    value.getValue());
            }
        }

        List<UncertaintyRealization> realizations = new ArrayList<>(builders.size());
        for (Map.Entry<Object, GroupedRealizationBuilder> entry : builders.entrySet()) {
            GroupedRealizationBuilder builder = entry.getValue();
            builder.assertObjectCount(expectedObjectCount, uncertainty, entry.getKey());
            realizations.add(builder.build(uncertainty, entry.getKey()));
        }

        return new UncertaintyStateDimension(safeUncertaintyId(uncertainty), realizations);
    }

    private EObjectStateChoice toSingleAttributeChoice(
            EObject targetObject,
            ResolvedUncertaintyDimension dimension,
            PossibleValue value) {

        String handle = eObjectHandleStrategy.createHandle(targetObject);
        EObjectState state = new EObjectState(
                value.getProbability(),
                Map.of(dimension.getAttributeName(), value.getValue()));
        return new EObjectStateChoice(handle, state);
    }

    private void backtrack(
            List<UncertaintyStateDimension> dimensions,
            int index,
            LinkedHashMap<String, AccumulatedObjectState> currentStatesByHandle,
            List<UncertaintyRealization> selectedRealizations,
            float currentProbability,
            List<VSUMState> result) {

        if (index == dimensions.size()) {
            result.add(toVsumState(currentStatesByHandle, selectedRealizations, currentProbability));
            return;
        }

        UncertaintyStateDimension dimension = dimensions.get(index);
        for (UncertaintyRealization realization : dimension.realizations()) {
            LinkedHashMap<String, AccumulatedObjectState> mergedStates =
                    merge(currentStatesByHandle, realization);
            List<UncertaintyRealization> nextSelectedRealizations =
                    new ArrayList<>(selectedRealizations);
            nextSelectedRealizations.add(realization);

            backtrack(
                    dimensions,
                    index + 1,
                    mergedStates,
                    nextSelectedRealizations,
                    currentProbability * realization.probability(),
                    result);
        }
    }

    private LinkedHashMap<String, AccumulatedObjectState> merge(
            LinkedHashMap<String, AccumulatedObjectState> baseStates,
            UncertaintyRealization realization) {

        LinkedHashMap<String, AccumulatedObjectState> merged = new LinkedHashMap<>(baseStates);

        for (EObjectStateChoice choice : realization.choices()) {
            String handle = choice.getObjectHandle();
            EObjectState incrementalState = choice.getEObjectState();

            AccumulatedObjectState previous = merged.get(handle);
            LinkedHashMap<String, Object> mergedAttributes = previous == null
                    ? new LinkedHashMap<>()
                    : new LinkedHashMap<>(previous.attributeValues());

            for (Map.Entry<String, Object> entry : incrementalState.getAttributeValues().entrySet()) {
                Object existingValue = mergedAttributes.get(entry.getKey());
                if (existingValue != null && !Objects.equals(existingValue, entry.getValue())) {
                    throw new IllegalArgumentException(
                            "Conflicting assignments for object '" + handle + "' and attribute '"
                            + entry.getKey() + "': " + existingValue + " vs " + entry.getValue());
                }
                mergedAttributes.put(entry.getKey(), entry.getValue());
            }

            float mergedProbability = (previous == null ? 1.0f : previous.probability())
                    * incrementalState.getProbability();

            merged.put(handle, new AccumulatedObjectState(mergedProbability, mergedAttributes));
        }

        return merged;
    }

    private VSUMState toVsumState(
            LinkedHashMap<String, AccumulatedObjectState> statesByHandle,
            List<UncertaintyRealization> selectedRealizations,
            float probability) {

        List<EObjectStateChoice> choices = new ArrayList<>(statesByHandle.size());
        for (Map.Entry<String, AccumulatedObjectState> entry : statesByHandle.entrySet()) {
            EObjectState state = new EObjectState(entry.getValue().probability(), entry.getValue().attributeValues());
            choices.add(new EObjectStateChoice(entry.getKey(), state));
        }
        List<VSUMUncertaintyResolution> uncertaintyResolutions = selectedRealizations.stream()
                .map(realization -> new VSUMUncertaintyResolution(
                        realization.uncertainty(),
                        realization.realizationKey(),
                        realization.affectedComponents(),
                        realization.choices(),
                        realization.selectedValues()))
                .toList();
        return new VSUMState(probability, choices, uncertaintyResolutions);
    }

    private static boolean isLogicallyContainedIn(EObject candidate, Collection<EObject> elements) {
        for (EObject element : elements) {
            if (EObjectLogicalIdentity.same(candidate, element)) {
                return true;
            }
        }
        return false;
    }

    private static void addIfNotLogicallyPresent(List<EObject> acc, EObject candidate) {
        for (EObject existing : acc) {
            if (EObjectLogicalIdentity.same(existing, candidate)) {
                return;
            }
        }
        acc.add(candidate);
    }

    private static String safeUncertaintyId(Uncertainty uncertainty) {
        return uncertainty.getId() == null || uncertainty.getId().isBlank()
                ? "<unnamed-uncertainty>"
                : uncertainty.getId();
    }

    private record ResolvedObjectDimension(EObject object, ResolvedUncertaintyDimension dimension) {
    }

    private record UncertaintyStateDimension(String uncertaintyId, List<UncertaintyRealization> realizations) {
    }

    private record UncertaintyRealization(
            Uncertainty uncertainty,
            Object realizationKey,
            float probability,
            List<EObject> affectedComponents,
            List<EObjectStateChoice> choices,
            List<Object> selectedValues) {
    }

    private record AccumulatedObjectState(float probability, Map<String, Object> attributeValues) {
    }

    private static final class GroupedRealizationBuilder {
        private final float probability;
        private final LinkedHashMap<String, EObject> affectedComponentsByHandle = new LinkedHashMap<>();
        private final LinkedHashMap<String, EObjectStateChoice> choicesByHandle = new LinkedHashMap<>();
        private final LinkedHashMap<String, Object> selectedValuesByHandle = new LinkedHashMap<>();

        private GroupedRealizationBuilder(float probability) {
            this.probability = probability;
        }

        private void addChoice(
            EObject affectedComponent,
            EObjectStateChoice choice,
            Object selectedValue) {
            EObjectStateChoice previous = choicesByHandle.putIfAbsent(choice.getObjectHandle(), choice);
            if (previous != null && !previous.equals(choice)) {
                throw new IllegalArgumentException(
                        "Two grouped choices target the same EObject handle '" + choice.getObjectHandle()
                        + "' with different attribute states.");
            }
            affectedComponentsByHandle.putIfAbsent(choice.getObjectHandle(), affectedComponent);
            selectedValuesByHandle.putIfAbsent(choice.getObjectHandle(), selectedValue);
        }

        private void assertProbabilityCompatible(float candidateProbability, Uncertainty uncertainty) {
            if (Float.compare(probability, candidateProbability) != 0) {
                throw new IllegalArgumentException(
                        "Grouped uncertainty '" + safeUncertaintyId(uncertainty)
                        + "' resolved to incompatible probabilities across referenced EObjects.");
            }
        }

        private void assertObjectCount(int expectedObjectCount, Uncertainty uncertainty, Object realizationKey) {
            if (choicesByHandle.size() != expectedObjectCount) {
                throw new IllegalArgumentException(
                        "Grouped uncertainty '" + safeUncertaintyId(uncertainty)
                        + "' could not build a complete synchronized realization for key '"
                        + realizationKey + "'. Expected " + expectedObjectCount
                        + " referenced EObjects but got " + choicesByHandle.size() + '.');
            }
        }

        private UncertaintyRealization build(Uncertainty uncertainty, Object realizationKey) {
            return new UncertaintyRealization(
                    uncertainty,
                    realizationKey,
                    probability,
                    List.copyOf(affectedComponentsByHandle.values()),
                    List.copyOf(choicesByHandle.values()),
                    List.copyOf(selectedValuesByHandle.values()));
        }
    }
}
