package uncertaintree.mode2;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Incoming changes whose CPRs do not read an uncertain value (scenario CPS-1, uncertain disc
 * diameter). The triggering change of a CPR need not touch an uncertainty annotation: an engineer's
 * change to another attribute runs its CPRs in the same transaction as the realization of the
 * diameter. Such a CPR copies a concrete value, so it records no branch and changes no tag.
 * Expected: the same regions (path conditions, extents, verdicts, tagged attributes) as the
 * analysis of the unchanged state, and a complete result.
 *
 * <p>Both changes are propagated by brakesystem2cad, which copies the value into a CAD parameter
 * ({@code RimHoleNumberChanged}, {@code PistonDiameterChanged}); no constraint in overlapping.ocl
 * reads either attribute.
 */
public class UnrelatedChangeITCase {
    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private static final String DISC = "http://vitruv.tools/brakesystem/model::BrakeDisk::id3_front_brake_disc";
    private static final String CALIPER = "http://vitruv.tools/brakesystem/model::BrakeCaliper::id3_front_left_caliper";
    private static final int PORT = Integer.getInteger("mode2.solverPort", 9411) + 20;

    private static Mode2Result baseline;

    @BeforeAll
    static void packages() throws Exception {
        Scenarios.registerPackages();
        baseline = analyze("CPS1", "unrelated-baseline", null);
    }

    private static Mode2Result analyze(String scenario, String suffix, Mode2Engine.AttributeChange change)
            throws Exception {
        Mode2Engine.Config c = new Mode2Engine.Config();
        c.scenario = scenario + (change == null ? "" : "+" + change.attribute + "=" + change.value);
        c.vsumState = Scenarios.prepare(scenario, suffix);
        c.cps = Scenarios.cps();
        c.rootTypes = Scenarios.ROOT_TYPES;
        c.oclFile = Scenarios.oclFile();
        c.solverPort = PORT;
        if (change != null) {
            c.incomingChanges.add(change);
        }
        Mode2Result r = new Mode2Engine(c).analyze();
        JSON.writeValue(Path.of("target", "mode2-result-" + scenario + "-" + suffix + ".json").toFile(), r);
        for (Mode2Result.Region g : r.regions) {
            System.out.println("[mode2-result] " + suffix + ": " + g.pathCondition + " " + g.intervals.values().stream()
                    .map(iv -> "[" + iv[0] + ", " + iv[1] + "]").toList() + " " + g.verdicts);
        }
        return r;
    }

    /** Regions keyed by their path condition, each with what must not change. */
    private static Map<String, String> regions(Mode2Result r) throws Exception {
        Map<String, String> m = new TreeMap<>();
        for (Mode2Result.Region g : r.regions) {
            String key = String.join(" & ", g.pathConditionFull);
            Map<String, Object> value = new TreeMap<>();
            value.put("intervals", g.intervals.entrySet().stream()
                    .map(e -> e.getKey() + "=" + java.util.Arrays.toString(e.getValue())).sorted().toList());
            value.put("verdicts", new TreeMap<>(g.verdicts));
            value.put("consistent", g.consistent);
            value.put("approximate", g.approximate);
            value.put("affected", JSON.writeValueAsString(g.affected));
            Assertions.assertNull(m.put(key, JSON.writeValueAsString(value)), "two regions with one path condition: " + key);
        }
        return m;
    }

    private static void assertUnchanged(Mode2Result r) throws Exception {
        Assertions.assertTrue(baseline.stats.complete, "baseline complete");
        Assertions.assertTrue(r.stats.complete, "complete with the unrelated change");
        Assertions.assertEquals(0, r.stats.divergences);
        Assertions.assertEquals(regions(baseline), regions(r),
                "the unrelated change leaves path conditions, extents, verdicts and tagged attributes unchanged");
        Assertions.assertEquals(baseline.nominal.verdicts, r.nominal.verdicts);
        Assertions.assertEquals(baseline.annotationChecks.get(0).status, r.annotationChecks.get(0).status,
                "the diameter annotation keeps its status");
    }

    /** A change to another attribute of the element that carries the uncertain diameter. */
    @Test
    void unrelatedAttributeOfTheUncertainElement() throws Exception {
        assertUnchanged(analyze("CPS1", "unrelated-rimholes",
                new Mode2Engine.AttributeChange(DISC, "rimHoleNumber", "8")));
    }

    /** A change to an attribute of another element (the caliper's piston diameter, 57 to 60). */
    @Test
    void attributeOfAnotherElement() throws Exception {
        assertUnchanged(analyze("CPS1", "unrelated-piston",
                new Mode2Engine.AttributeChange(CALIPER, "pistonDiameterInMM", "60")));
    }
}
