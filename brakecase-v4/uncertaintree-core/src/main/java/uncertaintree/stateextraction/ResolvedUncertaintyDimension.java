package uncertaintree.stateextraction;

import java.util.List;


public final class ResolvedUncertaintyDimension {

    private final String attributeName;
    private final Class<?> javaType;
    private final List<PossibleValue> possibleValues;

    public ResolvedUncertaintyDimension(String attributeName, Class<?> javaType, List<PossibleValue> possibleValues) {
        this.attributeName = attributeName;
        this.javaType = javaType;
        this.possibleValues = possibleValues;
    }

    public String getAttributeName() {
        return attributeName;
    }

    public Class<?> getJavaType() {
        return javaType;
    }

    public List<PossibleValue> getPossibleValues() {
        return possibleValues;
    }

    @Override
    public String toString() {
        return "ResolvedUncertaintyDimension{" +
                "attributeName='" + attributeName + '\'' +
                ", javaType=" + javaType +
                ", possibleValues=" + possibleValues +
                '}';
    }
}