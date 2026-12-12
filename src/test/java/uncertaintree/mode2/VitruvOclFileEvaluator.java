package uncertaintree.mode2;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.resource.Resource;
import tools.vitruv.dsls.vitruvocl.pipeline.BatchValidationResult;
import tools.vitruv.dsls.vitruvocl.pipeline.ConstraintResult;
import tools.vitruv.dsls.vitruvocl.pipeline.VitruvOCL;
import uncertaintree.ocl.OclConstraintResult;
import uncertaintree.ocl.OclErrorDetail;
import uncertaintree.ocl.OclEvaluationResult;
import uncertaintree.ocl.OclEvaluator;
import uncertaintree.vsum.VSUMState;

/**
 * Mode 1's OCL evaluation on Vitruvius 4 (branch vitruv4-migration): VitruvOCL on the committed
 * model files and the metamodels' {@code .ecore} files, the counterpart of UncertainTree's
 * {@code CliOclEvaluator}, which runs MultiModelOCL's CLI ({@code eval-batch}) on the same files.
 * Like that evaluator, it restores the global EMF registries afterwards (VitruvOCL's loader
 * registers the {@code .ecore} files as dynamic packages). One result per invariant, in file
 * order, named as Mode 2 names them ({@link OclPipeline#nameOf}).
 */
final class VitruvOclFileEvaluator implements OclEvaluator {
    private final List<String> invariants;
    private final List<String> names = new ArrayList<>();

    VitruvOclFileEvaluator(Path oclFile) throws Exception {
        this.invariants = Mode2Engine.invariants(oclFile);
        for (int k = 0; k < invariants.size(); k++) {
            names.add(OclPipeline.nameOf(invariants.get(k), k));
        }
    }

    @Override
    public OclEvaluationResult evaluate(VSUMState state, List<Path> ecoreFiles, List<Path> modelFiles, int stateIndex,
            String[] fileEndingList) {
        List<Path> models = modelFiles;
        if (fileEndingList != null && fileEndingList.length > 0) {
            models = modelFiles.stream()
                    .filter(p -> Arrays.stream(fileEndingList).anyMatch(e -> p.getFileName().toString().endsWith(e)))
                    .toList();
        }
        Map<String, Object> factories = new HashMap<>(Resource.Factory.Registry.INSTANCE.getExtensionToFactoryMap());
        Map<String, Object> packages = new HashMap<>(EPackage.Registry.INSTANCE);
        BatchValidationResult batch;
        synchronized (VitruvOclFileEvaluator.class) {
            try {
                batch = VitruvOCL.evaluateConstraints(invariants, ecoreFiles.toArray(Path[]::new),
                        models.toArray(Path[]::new), 1);
            } finally {
                Resource.Factory.Registry.INSTANCE.getExtensionToFactoryMap().clear();
                Resource.Factory.Registry.INSTANCE.getExtensionToFactoryMap().putAll(factories);
                EPackage.Registry.INSTANCE.clear();
                EPackage.Registry.INSTANCE.putAll(packages);
            }
        }
        List<ConstraintResult> results = batch.getResults();
        List<OclConstraintResult> out = new ArrayList<>();
        boolean success = true;
        for (int k = 0; k < names.size(); k++) {
            ConstraintResult r = k < results.size() ? results.get(k) : null;
            boolean ok = r != null && r.isSuccess();
            success &= ok;
            List<OclErrorDetail> errors = new ArrayList<>();
            if (r != null && !ok) {
                System.err.println("[vitruvocl] " + names.get(k) + ": " + r.toDetailedErrorString());
            }
            out.add(new OclConstraintResult(names.get(k), ok, ok && r.isSatisfied(), List.of(), errors));
        }
        return new OclEvaluationResult(success, out);
    }
}
