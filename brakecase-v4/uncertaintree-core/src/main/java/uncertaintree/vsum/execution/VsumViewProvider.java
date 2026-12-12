package uncertaintree.vsum.execution;

public interface VsumViewProvider<VIEW_DEFINITION> {

    /**
     * Creates an isolated checkout of the given view definition.
     * This must not mutate the real baseline VSUM permanently.
     */
    VsumViewSession checkoutIsolated(VIEW_DEFINITION viewDefinition);
}