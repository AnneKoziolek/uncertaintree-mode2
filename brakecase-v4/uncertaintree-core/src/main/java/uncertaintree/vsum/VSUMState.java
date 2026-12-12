package uncertaintree.vsum;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public final class VSUMState {

    private final float probability;
    private final List<EObjectStateChoice> choices;
    private final List<VSUMUncertaintyResolution> uncertaintyResolutions;

    public VSUMState(float probability, List<EObjectStateChoice> choices) {
        this(probability, choices, List.of());
    }

    public VSUMState(
            float probability,
            List<EObjectStateChoice> choices,
            List<VSUMUncertaintyResolution> uncertaintyResolutions) {
        this.probability = probability;
        this.choices = Collections.unmodifiableList(new ArrayList<>(choices));
        this.uncertaintyResolutions =
                Collections.unmodifiableList(new ArrayList<>(uncertaintyResolutions));
    }

    public float getProbability() {
        return probability;
    }

    public List<EObjectStateChoice> getChoices() {
        return choices;
    }

    @JsonIgnore
    public List<VSUMUncertaintyResolution> getUncertaintyResolutions() {
        return uncertaintyResolutions;
    }

    @Override
    public String toString() {
        return "VSUMState{" +
                "probability=" + probability +
                ", choices=" + choices +
                '}';
    }

    @Override
    public int hashCode() {
        return Objects.hash(probability, choices);
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof VSUMState other)) return false;
        return Float.compare(probability, other.probability) == 0
                && Objects.equals(choices, other.choices);
    }
}