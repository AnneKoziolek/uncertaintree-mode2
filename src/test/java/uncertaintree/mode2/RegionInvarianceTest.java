package uncertaintree.mode2;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import tools.vitruv.framework.views.View;
import tools.vitruv.framework.vsum.VirtualModel;
import uncertainty.UncertaintyAnnotationRepository;
import uncertaintree.ocl.OclConstraintResult;
import uncertaintree.ocl.OclEvaluationResult;
import uncertaintree.stateextraction.DefaultEObjectStateSpaceExplorer;
import uncertaintree.utils.VsumUtils;
import uncertaintree.vsum.DefaultUncertainEObjectSelector;
import uncertaintree.stateextraction.EObjectState;
import uncertaintree.vsum.EObjectStateChoice;
import uncertaintree.vsum.VSUMState;
import uncertaintree.vsum.VSUMStateExplorer;
import uncertaintree.vsum.execution.CopyingVitruvViewProvider;
import uncertaintree.vsum.execution.IdBasedVsumObjectResolver;
import uncertaintree.vsum.execution.VitruvTestViewDefinition;
import uncertaintree.vsum.execution.VsumStateExecutor;

/**
 * Layer B of docs/mode2-test-plan.md (stack repository), executor side: realizes given points of the
 * uncertainty domain on a scenario's snapshot in the plain JVM, with UncertainTree's own executor
 * (as Mode 1 does), commits through the CPRs, evaluates the OCL constraints and reads the values of
 * the affected attributes. The points and the comparison with Mode 2's regions are made by
 * experiments/ecmfa2027/tools/points.py and compare_points.py, which use no code of this repository.
 *
 * Input: -Dmode2.points=file1.json,file2.json, each {"scenario", "affected": ["handle#attr"],
 * "points": [{"id", "attributes": {"handle#attr": value}}]}, with a value for every annotated
 * attribute of the scenario. Output: file.observed.json beside each input.
 * Skipped without -Dmode2.points.
 */
public class RegionInvarianceTest {

    @Test
    void executePoints() throws Exception {
        String files = System.getProperty("mode2.points", "");
        Assumptions.assumeFalse(files.isBlank(), "no -Dmode2.points");
        ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
        for (String f : files.split(",")) {
            Path in = Path.of(f.trim()).toAbsolutePath();
            @SuppressWarnings("unchecked")
            Map<String, Object> doc = json.readValue(in.toFile(), Map.class);
            Map<String, Object> out = run(doc);
            Path outFile = Path.of(in.toString().replaceAll("\\.json$", "") + ".observed.json");
            json.writeValue(outFile.toFile(), out);
            System.out.println("[region-invariance] " + doc.get("scenario") + ": " + ((List<?>) out.get("observations")).size()
                    + " points, " + out.get("millis") + " ms -> " + outFile);
        }
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> run(Map<String, Object> doc) throws Exception {
        String scenario = (String) doc.get("scenario");
        Scenarios.registerPackages();
        Path vsumState = Scenarios.prepare(scenario, "invariance");
        VsumUtils util = new VsumUtils();
        VirtualModel vsum = util.createDefaultVirtualModel(vsumState, Scenarios.cps(scenario));
        List<Class<?>> rootTypes = Scenarios.rootTypes(scenario);
        View view = util.getDefaultView(vsum, rootTypes);
        UncertaintyAnnotationRepository repo =
                view.getRootObjects(UncertaintyAnnotationRepository.class).iterator().next();
        List<EObject> roots = new ArrayList<>();
        roots.addAll(view.getRootObjects(brakesystem.Brakesystem.class));
        roots.addAll(view.getRootObjects(cad.CAD_Model.class));
        if (rootTypes.contains(simulink.SimulinkModel.class)) {
            roots.addAll(view.getRootObjects(simulink.SimulinkModel.class));
        }
        VSUMState template = new VSUMStateExplorer(new DefaultEObjectStateSpaceExplorer(),
                new DefaultUncertainEObjectSelector(), Mode1BaselineTest::handle).exploreStates(repo, roots).get(0);
        // Current values of annotated attributes that Mode 2 does not take as sources (e.g. CPS6's
        // Simulink parameter): the point leaves them at their value in the given state.
        Map<String, Object> current = new LinkedHashMap<>();
        for (EObject root : roots) {
            for (var it = root.eAllContents(); it.hasNext(); ) {
                EObject o = it.next();
                String h;
                try {
                    h = Mode1BaselineTest.handle(o);
                } catch (RuntimeException e) {
                    continue;
                }
                for (EStructuralFeature f : o.eClass().getEAllAttributes()) {
                    if (!f.isMany()) {
                        current.put(h + "#" + f.getName(), o.eGet(f));
                    }
                }
            }
        }

        VitruvOclFileEvaluator ocl = new VitruvOclFileEvaluator(Scenarios.oclFile(scenario));
        VsumStateExecutor<VitruvTestViewDefinition> executor =
                new VsumStateExecutor<>(new CopyingVitruvViewProvider(util, new IdBasedVsumObjectResolver()));
        VitruvTestViewDefinition def = new VitruvTestViewDefinition(vsumState, Scenarios.cps(scenario), rootTypes);
        List<Path> ecores = List.of(Mode1BaselineTest.ECORE_DIR.resolve("cad.ecore"),
                Mode1BaselineTest.ECORE_DIR.resolve("brakesystem.ecore"));
        List<String> names = new ArrayList<>();
        List<String> texts = Mode2Engine.invariants(Scenarios.oclFile(scenario));
        for (int k = 0; k < texts.size(); k++) {
            names.add(OclPipeline.nameOf(texts.get(k), k));
        }
        List<String> affected = (List<String>) doc.getOrDefault("affected", List.of());

        long t0 = System.nanoTime();
        List<Map<String, Object>> observations = new ArrayList<>();
        int idx = 0;
        for (Map<String, Object> p : (List<Map<String, Object>>) doc.get("points")) {
            Map<String, Object> attrs = (Map<String, Object>) p.get("attributes");
            Map<String, Object> obs = new LinkedHashMap<>();
            obs.put("id", p.get("id"));
            try {
                VSUMState state = realize(template, attrs, current);
                Scenarios.registerPackages();
                final int i = idx++;
                Map<String, Object> read = new LinkedHashMap<>();
                OclEvaluationResult r = executor.applyCommitAndEvaluate(def, state, (session, applied) -> {
                    for (String a : affected) {
                        int hash = a.lastIndexOf('#');
                        EObject o = session.resolve(a.substring(0, hash));
                        if (o == null) {
                            read.put(a, null);
                            continue;
                        }
                        EStructuralFeature feat = o.eClass().getEStructuralFeature(a.substring(hash + 1));
                        Object v = feat == null ? null : o.eGet(feat);
                        read.put(a, v instanceof Number n ? (Object) n.doubleValue() : (v == null ? null : v.toString()));
                    }
                    return ocl.evaluate(applied, ecores, session.getConcreteModelFiles(), i, new String[] {".cad", ".brakesystem"});
                });
                Map<String, Boolean> verdicts = new LinkedHashMap<>();
                List<OclConstraintResult> cs = r.getConstraints();
                for (int k = 0; k < cs.size(); k++) {
                    String name = cs.get(k).getName();
                    if ((name == null || "unknown".equals(name)) && cs.size() == names.size()) {
                        name = names.get(k);
                    }
                    verdicts.put(name, cs.get(k).isSatisfied());
                }
                obs.put("verdicts", verdicts);
                obs.put("consistent", r.isGloballyConsistent());
                obs.put("attributes", read);
            } catch (Exception | Error e) {
                obs.put("error", e.getClass().getSimpleName() + ": " + e.getMessage());
            }
            observations.add(obs);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("scenario", scenario);
        out.put("millis", (System.nanoTime() - t0) / 1_000_000);
        out.put("observations", observations);
        return out;
    }

    /** The template state with every annotated attribute set from the point, in the template's Java type. */
    static VSUMState realize(VSUMState template, Map<String, Object> attrs, Map<String, Object> current) {
        List<EObjectStateChoice> choices = new ArrayList<>();
        for (EObjectStateChoice c : template.getChoices()) {
            Map<String, Object> values = new LinkedHashMap<>(c.getEObjectState().getAttributeValues());
            for (String attr : new ArrayList<>(values.keySet())) {
                String key = c.getObjectHandle() + "#" + attr;
                if (attrs.containsKey(key)) {
                    values.put(attr, coerce(values.get(attr), attrs.get(key)));
                } else if (current.containsKey(key) && current.get(key) != null) {
                    values.put(attr, current.get(key));
                } else {
                    throw new IllegalArgumentException("point has no value for " + key + " and no current value is known");
                }
            }
            choices.add(new EObjectStateChoice(c.getObjectHandle(),
                    new EObjectState(c.getEObjectState().getProbability(), values)));
        }
        return new VSUMState(template.getProbability(), choices);
    }

    /** A value of the point in the Java type the explorer used for this attribute. */
    static Object coerce(Object template, Object v) {
        if (template instanceof Boolean) {
            return v instanceof Boolean b ? b : Boolean.parseBoolean(String.valueOf(v));
        }
        if (template instanceof Number) {
            double d = ((Number) v).doubleValue();
            if (template instanceof Integer) {
                return (int) Math.round(d);
            }
            if (template instanceof Long) {
                return Math.round(d);
            }
            if (template instanceof Float) {
                return (float) d;
            }
            return d;
        }
        if (template instanceof String) {
            return String.valueOf(v);
        }
        return v;
    }
}
