package uncertaintree.stateextraction;

import java.util.Objects;

public final class PossibleValue {

    private final Object value;
    private final float probability;
    private final Object realizationKey;

    public PossibleValue(Object value, float probability) {
        this(value, probability, value);
    }

    public PossibleValue(Object value, float probability, Object realizationKey) {
        this.value = value;
        this.probability = probability;
        this.realizationKey = realizationKey;
    }

    public Object getValue() {
        return value;
    }

    public float getProbability() {
        return probability;
    }

    public Object getRealizationKey() {
        return realizationKey;
    }

    @Override
    public String toString() {
        return "PossibleValue{" +
                "value=" + value +
                ", probability=" + probability +
                ", realizationKey=" + realizationKey +
                '}';
    }

    @Override
    public int hashCode() {
        return Objects.hash(value, probability, realizationKey);
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof PossibleValue other)) return false;
        return Float.compare(probability, other.probability) == 0
                && Objects.equals(value, other.value)
                && Objects.equals(realizationKey, other.realizationKey);
    }
}
