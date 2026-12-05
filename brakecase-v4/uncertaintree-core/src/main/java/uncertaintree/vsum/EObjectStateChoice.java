package uncertaintree.vsum;

import java.util.Objects;

import uncertaintree.stateextraction.EObjectState;

public final class EObjectStateChoice {

    private final String objectHandle;
    private final EObjectState eObjectState;

    public EObjectStateChoice(String objectHandle, EObjectState eObjectState) {
        this.objectHandle = Objects.requireNonNull(objectHandle, "objectHandle");
        this.eObjectState = Objects.requireNonNull(eObjectState, "eObjectState");
    }

    public String getObjectHandle() {
        return objectHandle;
    }

    public EObjectState getEObjectState() {
        return eObjectState;
    }

    @Override
    public String toString() {
        return "EObjectStateChoice{" +
                "objectHandle='" + objectHandle + '\'' +
                ", eObjectState=" + eObjectState +
                '}';
    }

    @Override
    public int hashCode() {
        return Objects.hash(objectHandle, eObjectState);
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof EObjectStateChoice other)) return false;
        return Objects.equals(objectHandle, other.objectHandle)
                && Objects.equals(eObjectState, other.eObjectState);
    }
}