package uncertaintree.stateextraction;

import java.util.LinkedHashMap;
import java.util.Map;

public final class ProbabilisticAssignment {

    private final Map<String, Object> values;
    private final float probability;

    public ProbabilisticAssignment(Map<String, Object> values, float probability) {
        this.values = new LinkedHashMap<>(values);
        this.probability = probability;
    }

    public Map<String, Object> getValues() {
        return values;
    }

    public float getProbability() {
        return probability;
    }
}