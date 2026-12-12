package uncertaintree.mode2;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Experiment 1 of docs/derived-uncertainty.md: analysis of an incoming change on the current
 * state without a realization change. First a full analysis of CPS-1 stores derived annotations
 * (the CAD radius and parameter as expressions over d). Then the incoming change
 * ventilated := false is analysed on the current state d = 330 only: d and the derived values are
 * written with their unchanged values and their tags, so only the incoming change triggers CPRs.
 * The region of d = 330 must equal that of today's full analysis with the same change.
 */
public class DerivedUncertaintyITCase {
    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private static final String DISC = "http://vitruv.tools/brakesystem/model::BrakeDisk::id3_front_brake_disc";

    @BeforeAll
    static void packages() {
        Scenarios.registerPackages();
    }

    private static Mode2Engine.Config config(String suffix, int port) throws Exception {
        Mode2Engine.Config c = new Mode2Engine.Config();
        c.scenario = "CPS1-" + suffix;
        c.vsumState = Scenarios.prepare("CPS1", "derived-" + suffix);
        c.cps = Scenarios.cps();
        c.rootTypes = Scenarios.ROOT_TYPES;
        c.oclFile = Scenarios.oclFile();
        c.solverPort = Integer.getInteger("mode2.solverPort", 9411) + port;
        return c;
    }

    @Test
    void incomingChangeInPlace() throws Exception {
        Mode2Engine.Config c0 = config("store", 21);
        c0.derivedAnnotations = true;
        Mode2Result stored = new Mode2Engine(c0).analyze();
        JSON.writeValue(Path.of("target", "mode2-result-CPS1-derived-store.json").toFile(), stored);
        for (Mode2Result.DerivedAnnotation d : stored.derived) {
            System.out.println("[derived] " + d.element + "#" + d.attribute + " " + d.sources + " pieces "
                    + d.pieces.stream().map(p -> p.region + ":" + p.expression).toList());
        }
        Assertions.assertFalse(stored.derived.isEmpty(), "the CPRs derive values from d");

        Mode2Engine.Config c1 = config("full", 22);
        c1.incomingChanges.add(new Mode2Engine.AttributeChange(DISC, "ventilated", "false"));
        Mode2Result full = new Mode2Engine(c1).analyze();
        JSON.writeValue(Path.of("target", "mode2-result-CPS1-derived-full.json").toFile(), full);

        Mode2Engine.Config c2 = config("inplace", 23);
        c2.incomingChanges.add(new Mode2Engine.AttributeChange(DISC, "ventilated", "false"));
        c2.derivedFrom = stored;
        c2.maxPaths = 1;
        c2.firstInput = new LinkedHashMap<>(stored.nominal.values);
        Mode2Result inPlace = new Mode2Engine(c2).analyze();
        JSON.writeValue(Path.of("target", "mode2-result-CPS1-derived-inplace.json").toFile(), inPlace);

        // Probe: the same, but without the stored path condition of the nominal region. Every
        // branch decision of this run is then recorded by this run (CPRs of the change, evaluator).
        Mode2Result bare = JSON.readValue(JSON.writeValueAsBytes(stored), Mode2Result.class);
        for (Mode2Result.Region g : bare.regions) {
            g.pathConditionData.clear();
        }
        Mode2Engine.Config c3 = config("inplace-bare", 24);
        c3.incomingChanges.add(new Mode2Engine.AttributeChange(DISC, "ventilated", "false"));
        c3.derivedFrom = bare;
        c3.maxPaths = 1;
        c3.extents = false;
        c3.firstInput = new LinkedHashMap<>(stored.nominal.values);
        Mode2Result probe = new Mode2Engine(c3).analyze();
        JSON.writeValue(Path.of("target", "mode2-result-CPS1-derived-inplace-bare.json").toFile(), probe);
        System.out.println("[derived] recorded in place without stored condition: " + probe.regions.get(0).pathCondition);
        // The tags written into the VSUM's models reach the evaluator: it records the caliper
        // comparison on the radius d/2, with the verdicts of the full analysis.
        Assertions.assertTrue(probe.regions.get(0).pathCondition.stream().anyMatch(b -> b.startsWith("<=(27225.0")),
                "caliper comparison on the tagged radius recorded: " + probe.regions.get(0).pathCondition);
        Assertions.assertEquals(full.regions.get(full.nominal.region).verdicts, probe.regions.get(0).verdicts);
        // The tags written into the VSUM's models reach the evaluator: it records the caliper
        // comparison on the radius d/2 and the bound on d, with the verdicts of the full analysis.
        Assertions.assertTrue(probe.regions.get(0).pathCondition.stream().anyMatch(b -> b.startsWith("<=(27225.0")),
                "caliper comparison on the tagged radius recorded: " + probe.regions.get(0).pathCondition);
        Assertions.assertEquals(full.regions.get(full.nominal.region).verdicts, probe.regions.get(0).verdicts);

        Mode2Result.Region mine = inPlace.regions.get(0);
        Mode2Result.Region reference = full.regions.get(full.nominal.region);
        System.out.println("[derived] in place: " + mine.intervals.values().stream().map(iv -> "[" + iv[0] + ", " + iv[1] + "]").toList()
                + " " + mine.verdicts + " pc " + mine.pathCondition);
        System.out.println("[derived] full:     " + reference.intervals.values().stream().map(iv -> "[" + iv[0] + ", " + iv[1] + "]").toList()
                + " " + reference.verdicts + " pc " + reference.pathCondition);
        Map<String, int[]> a = mine.intervals;
        Map<String, int[]> b = reference.intervals;
        Assertions.assertEquals(b.keySet(), a.keySet());
        for (String k : a.keySet()) {
            Assertions.assertArrayEquals(b.get(k), a.get(k), "interval of " + k);
        }
        Assertions.assertEquals(reference.verdicts, mine.verdicts);
    }
}
