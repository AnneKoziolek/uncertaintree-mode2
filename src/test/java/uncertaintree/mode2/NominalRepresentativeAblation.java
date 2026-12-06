package uncertaintree.mode2;

import java.util.Map;

/**
 * Evaluation harness, ablation "nominalRepresentative" (ECMFA 2027 RQ4, docs/mode2-concepts.md entry 3);
 * wrong by design. The first path runs at the nominal value of every source, and a source at its
 * nominal value is written with its tag anyway (an EMF touch: no change notification, no propagation).
 * Replaces the former engine option touchNominal (until 2026-12-06).
 */
final class NominalRepresentativeAblation implements Mode2Analysis.RepresentativePolicy {
    @Override
    public Map<String, Number> firstInput(Map<String, Number> nominal, Map<String, Number> awayFromNominal) {
        return nominal;
    }

    @Override
    public boolean writeNominalValues() {
        return true;
    }
}
