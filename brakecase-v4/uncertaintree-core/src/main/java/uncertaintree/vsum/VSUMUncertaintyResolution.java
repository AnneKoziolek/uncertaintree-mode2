package uncertaintree.vsum;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import org.eclipse.emf.ecore.EObject;

/** One uncertainty realization selected while constructing a VSUM state. */
public final class VSUMUncertaintyResolution {

    private final EObject uncertainty;
    private final Object realizationKey;
    private final List<EObject> affectedComponents;
    private final List<EObjectStateChoice> choices;
    private final List<Object> selectedValues;

    public VSUMUncertaintyResolution(
            EObject uncertainty,
            Object realizationKey,
            List<EObject> affectedComponents,
            List<EObjectStateChoice> choices,
            List<?> selectedValues) {

        this.uncertainty = Objects.requireNonNull(uncertainty, "uncertainty");
        this.realizationKey = realizationKey;
        this.affectedComponents = Collections.unmodifiableList(new ArrayList<>(affectedComponents));
        this.choices = Collections.unmodifiableList(new ArrayList<>(choices));
        this.selectedValues = Collections.unmodifiableList(new ArrayList<>(selectedValues));
        if (this.affectedComponents.size() != this.choices.size()
                || this.choices.size() != this.selectedValues.size()) {
            throw new IllegalArgumentException(
                    "affectedComponents, choices and selectedValues must have the same size");
        }
    }

    public EObject getUncertainty() {
        return uncertainty;
    }

    public Object getRealizationKey() {
        return realizationKey;
    }

    public List<EObject> getAffectedComponents() {
        return affectedComponents;
    }

    public List<EObjectStateChoice> getChoices() {
        return choices;
    }

    public List<Object> getSelectedValues() {
        return selectedValues;
    }
}