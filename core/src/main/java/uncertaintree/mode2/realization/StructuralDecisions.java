package uncertaintree.mode2.realization;

/**
 * Branches on the tagged decision variables of structural uncertainty (existence, reference,
 * string and Boolean choices; docs/mode2-concepts.md, entry 13). This package is in Galette's
 * branch-recording scope ({@code -Dbranch.prefixes=...,uncertaintree/mode2/realization/}), so
 * each comparison of a tagged decision becomes a path-condition atom ({@code p == 0},
 * {@code c == 2}) and the decision is part of the region like a value branch of a CPR.
 *
 * <p>The comparisons are an explicit chain of {@code if}s on purpose: Knarr does not fork on a
 * symbolic array index, so {@code choices[c]} would read the element concretely without
 * recording anything. Everything else in the engine stays outside the scope.
 */
public final class StructuralDecisions {
    private StructuralDecisions() {}

    /** Whether the element exists in this realization; {@code p} is 0 (absent) or 1 (exists). */
    public static boolean exists(int p) {
        if (p == 0) {
            return false;
        }
        return true;
    }

    /** Index of the chosen alternative among k, decided by comparing the tagged c with 0, 1, ..., k-2. */
    public static int choose(int c, int k) {
        for (int i = 0; i < k - 1; i++) {
            if (c == i) {
                return i;
            }
        }
        return k - 1;
    }
}
