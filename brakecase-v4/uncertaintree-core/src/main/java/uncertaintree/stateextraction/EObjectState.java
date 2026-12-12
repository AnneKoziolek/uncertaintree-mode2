package uncertaintree.stateextraction;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

public final class EObjectState {

    private final float probability;
    private final Map<String, Object> attributeValues;

    public EObjectState(float probability, Map<String, Object> attributeValues) {
        this.probability = probability;
        this.attributeValues = Collections.unmodifiableMap(new LinkedHashMap<>(attributeValues));
    }

    public float getProbability() {
        return probability;
    }

    public Map<String, Object> getAttributeValues() {
        return attributeValues;
    }

    @Override
    public String toString() {
        return "EObjectState{" +
                "probability=" + probability +
                ", attributeValues=" + attributeValues +
                '}';
    }

    @Override
    public int hashCode() {
        return Objects.hash(probability, attributeValues);
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof EObjectState other)) return false;
        return Float.compare(probability, other.probability) == 0
                && Objects.equals(attributeValues, other.attributeValues);
    }
}