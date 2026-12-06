package uncertaintree.mode2;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Evaluation harness: Mode 1's rows ("handle#attribute" to value) as Mode-2 points. Moved out of the core on 2026-12-06. */
final class Mode1Rows {
    private Mode1Rows() {}

    /** The source's variable value in a Mode-1 row; null if the first member is not in the row (then it is nominal). */
    static Double valueIn(UncertaintySource s, Map<String, Object> values) {
        Object v = values.get(s.handle + "#" + s.attribute);
        if (v == null) {
            return null;
        }
        if ("existence".equals(s.kind)) {
            return Boolean.parseBoolean(String.valueOf(v)) ? 1.0 : 0.0;
        }
        if ("choice".equals(s.kind)) {
            for (int i = 0; i < s.choices.size(); i++) {
                if (String.valueOf(s.choices.get(i)).equals(String.valueOf(v))) {
                    return (double) i;
                }
            }
            throw new IllegalArgumentException(s.label + ": " + v + " is none of " + s.choices);
        }
        double x = ((Number) v).doubleValue();
        return s.offset ? x - s.members.get(0).nominal : x;
    }

    /** The Mode-2 point of a Mode-1 row; sources missing from the row take their nominal value. */
    static Map<String, Number> point(List<UncertaintySource> sources, Map<String, Object> values) {
        Map<String, Number> point = new LinkedHashMap<>();
        for (UncertaintySource s : sources) {
            Double v = valueIn(s, values);
            point.put(s.label, v == null ? s.nominalValue() : s.real ? (Number) v : (Number) (int) Math.round(v));
        }
        return point;
    }
}
