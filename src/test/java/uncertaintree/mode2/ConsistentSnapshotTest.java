package uncertaintree.mode2;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.eclipse.emf.common.util.TreeIterator;
import org.eclipse.emf.ecore.EAttribute;
import org.eclipse.emf.ecore.EObject;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import uncertaintree.utils.VsumUtils;
import uncertaintree.vsum.execution.CopyingVitruvViewProvider;
import uncertaintree.vsum.execution.IdBasedVsumObjectResolver;
import uncertaintree.vsum.execution.VitruvTestViewDefinition;
import uncertaintree.vsum.execution.VsumViewSession;

/**
 * Produces a snapshot that is consistent with respect to the CPRs from a pre-study snapshot
 * (docs/derived-uncertainty.md): every attribute of the brake specification makes a round trip
 * (commit 1: all attributes changed, commit 2: all restored), so every CPR that reacts to an
 * attribute change has run and has left what it derives (e.g. the CAD parameters, which the
 * pre-study snapshot of CPS-1 lacks). The resulting model files go to
 * target/consistent-<scenario>/. Runs only with -Dmode2.consistent=<scenario>, in the plain JVM.
 */
public class ConsistentSnapshotTest {
    @BeforeAll
    static void packages() {
        Scenarios.registerPackages();
    }

    @Test
    void roundTripOfEveryAttribute() throws Exception {
        String scenario = System.getProperty("mode2.consistent", "");
        Assumptions.assumeFalse(scenario.isBlank(), "set -Dmode2.consistent=<scenario>");
        String root = System.getProperty("mode2.consistent.root",
                "http://vitruv.tools/brakesystem/model::BrakeDisk::id3_front_brake_disc");
        Path vsumState = Scenarios.prepare(scenario, "consistent");
        VitruvTestViewDefinition def = new VitruvTestViewDefinition(vsumState, Scenarios.cps(scenario), Scenarios.rootTypes(scenario));
        Path out = Path.of("target", "consistent-" + scenario).toAbsolutePath();
        try (VsumViewSession session = new CopyingVitruvViewProvider(new VsumUtils(), new IdBasedVsumObjectResolver()).checkoutIsolated(def)) {
            List<String> log = new ArrayList<>();
            // Original values by position in the model (the view is renewed after a commit).
            java.util.Map<String, Object> original = new java.util.LinkedHashMap<>();
            for (int step = 0; step < 2; step++) {
                EObject model = session.resolve(root).eContainer();
                int n = 0;
                for (TreeIterator<EObject> it = model.eAllContents(); it.hasNext(); ) {
                    EObject o = it.next();
                    String at = org.eclipse.emf.ecore.util.EcoreUtil.getURI(o).fragment();
                    for (EAttribute a : o.eClass().getEAllAttributes()) {
                        String key = at + "#" + a.getName();
                        if (step == 0) {
                            if (a.isMany() || !a.isChangeable() || a.isDerived() || "id".equals(a.getName())) {
                                continue;
                            }
                            Object v = o.eGet(a);
                            Object w = away(v);
                            if (w == null) {
                                continue;
                            }
                            original.put(key, v);
                            o.eSet(a, w);
                            n++;
                            log.add(o.eClass().getName() + "." + a.getName() + " = " + v);
                        } else if (original.containsKey(key)) {
                            o.eSet(a, original.get(key));
                            n++;
                        }
                    }
                }
                session.commit();
                System.out.println("[consistent] step " + step + ": " + n + " attributes written and committed");
            }
            log.forEach(l -> System.out.println("[consistent] round trip of " + l));
            if (Files.exists(out)) {
                try (var walk = Files.walk(out)) {
                    walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
                }
            }
            Files.createDirectories(out);
            Path dir = session.getConcreteViewDirectory();
            try (var walk = Files.walk(dir)) {
                for (Path p : walk.filter(Files::isRegularFile).toList()) {
                    Path target = out.resolve(dir.relativize(p));
                    Files.createDirectories(target.getParent());
                    Files.copy(p, target);
                    System.out.println("[consistent] file " + dir.relativize(p) + " " + Files.size(p) + " bytes");
                }
            }
        }
    }

    /** A different value of the same type; null = skip. */
    private static Object away(Object v) {
        if (v instanceof Integer i) {
            return i + 1;
        }
        if (v instanceof Float f) {
            return f + 1f;
        }
        if (v instanceof Double d) {
            return d + 1d;
        }
        if (v instanceof Boolean b) {
            return !b;
        }
        if (v instanceof String s) {
            return s + "~";
        }
        return null;
    }
}
