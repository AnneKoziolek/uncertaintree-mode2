package uncertaintree.mode2;

import brakesystem.Brakesystem;
import cad.CAD_Model;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import mir.reactions.brakesystem2cad.Brakesystem2cadChangePropagationSpecification;
import mir.reactions.cad2brakesystem.Cad2brakesystemChangePropagationSpecification;
import org.eclipse.emf.ecore.EPackage;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.xmi.impl.XMIResourceFactoryImpl;
import simulink.SimuLinkPackage;
import tools.vitruv.change.propagation.ChangePropagationSpecification;
import tools.vitruv.dsls.reactions.runtime.correspondence.CorrespondencePackage;
import uncertainty.UncertaintyAnnotationRepository;
import uncertaintree.mode2.cps1util.CopyCorrespondencesUtils;
import uncertaintree.mode2.cps1util.EnsureTestDirectoryStructureUtils;
import uncertaintree.mode2.cps1util.UuidUtils;
import uncertaintree.mode2.cps1util.VitruviusModelsMapUtils;

/**
 * Scenarios on UncertainTree's brake example, shared by the Mode-1 baseline and Mode 2.
 * CPS1 to CPS8 are the scenarios of the UncertainTree pre-study (CPS-1 to CPS-8). Derived from CPS1:
 * CPS1C = CPS1's model state plus a centering-diameter annotation (src/test/resources/cps1c),
 * CPS1R = CPS1 plus a radius annotation (dependency check, src/test/resources/cps1r).
 * Until 2026-12-07 the ids were A (CPS1), B (CPS1C), C (CPS3) and D (CPS1R).
 * These are the inputs Mode 1 takes; nothing else.
 */
final class Scenarios {
    static final Path CPS1 = Path.of("src/test/resources/cps1");
    static final List<Class<?>> ROOT_TYPES =
            List.of(Brakesystem.class, CAD_Model.class, UncertaintyAnnotationRepository.class);

    private Scenarios() {}

    static List<ChangePropagationSpecification> cps() {
        return List.of(new Cad2brakesystemChangePropagationSpecification(),
                new Brakesystem2cadChangePropagationSpecification());
    }

    /**
     * CPRs of a scenario: {@link #cps()}, plus for CPS1T ("thickness class", experiment I) the rule
     * brakesystem2cadThickness, which selects the disc thickness from the diameter by literal
     * thresholds (a CPR guard on the uncertain value). The rule is a separate reactions segment in
     * a worktree of UncertainTreeDev (branch ecmfa-guarded-cpr) that imports all reactions of
     * brakesystem2cad, so it replaces brakesystem2cad here (Vitruvius accepts one specification per
     * metamodel pair) and the other scenarios run the brake case's rules unchanged.
     */
    static List<ChangePropagationSpecification> cps(String scenario) {
        if ("CPS1T".equals(base(scenario))) {
            return List.of(new Cad2brakesystemChangePropagationSpecification(),
                    new mir.reactions.brakesystem2cadThickness.Brakesystem2cadThicknessChangePropagationSpecification());
        }
        if ("CPS1K".equals(base(scenario))) { // the same classes looked up in a catalogue model (step 2)
            return List.of(new Cad2brakesystemChangePropagationSpecification(),
                    new mir.reactions.brakesystem2cadCatalogue.Brakesystem2cadCatalogueChangePropagationSpecification());
        }
        return cps();
    }

    static void registerPackages() {
        Resource.Factory.Registry.INSTANCE.getExtensionToFactoryMap().put("*", new XMIResourceFactoryImpl());
        var pkgReg = EPackage.Registry.INSTANCE;
        pkgReg.put(cad.CadPackage.eNS_URI, cad.CadPackage.eINSTANCE);
        pkgReg.put(brakesystem.BrakesystemPackage.eNS_URI, brakesystem.BrakesystemPackage.eINSTANCE);
        pkgReg.put(CorrespondencePackage.eNS_URI, CorrespondencePackage.eINSTANCE);
        pkgReg.put(uncertainty.UncertaintyPackage.eNS_URI, uncertainty.UncertaintyPackage.eINSTANCE);
        pkgReg.put(SimuLinkPackage.eNS_URI, SimuLinkPackage.eINSTANCE);
    }

    static Path oclFile() {
        return CPS1.resolve("overlapping.ocl").toAbsolutePath();
    }

    /** Base scenario of an id: "CPS1", "CPS1C", "CPS3", "CPS1R", or the base of a width scenario W-&lt;base&gt;-... */
    static String base(String scenario) {
        String s = scenario.contains("+") ? scenario.substring(0, scenario.indexOf('+')) : scenario;
        return s.startsWith("W-") ? s.split("-")[1] : s;
    }

    static final String DISC = "http://vitruv.tools/brakesystem/model::BrakeDisk::id3_front_brake_disc";

    /**
     * Incoming changes of the incremental experiments (experiment J). A scenario id
     * {@code <scenario>+<step>} is the snapshot of {@code <scenario>} after the step's changes
     * were committed and propagated, e.g. CPS1+J1, CPS1+J1+J2.
     * J1: the disc becomes unventilated (unrelated to the diameter).
     * J2: the caliper box moves outward by 2 mm (origin x 165 to 167): the evaluator compares the
     * radius derived from the diameter with this value.
     */
    static List<Mode2Engine.AttributeChange> change(String step) {
        switch (step) {
            case "J1":
                return List.of(new Mode2Engine.AttributeChange(DISC, "ventilated", "false"));
            case "J2":
                return List.of(new Mode2Engine.AttributeChange(
                        "http://vitruv.tools/cad/model::Coordinate::id3_front_left_caliper_box_origin_coordinate", "x", "167.0"));
            case "J7": // triggers a CPR that does not read the diameter (thickness 23 to 25)
                return List.of(new Mode2Engine.AttributeChange(DISC, "brakeDiskThicknessInMM", "25"));
            default:
                if (step.matches("D\\d+")) { // MR10 (docs/mode2-test-plan.md): the snapshot propagated to another diameter
                    return List.of(new Mode2Engine.AttributeChange(DISC, "diameterInMM", step.substring(1)));
                }
                throw new IllegalArgumentException("unknown step " + step);
        }
    }

    /** Scenarios that take CPS1's model state and constraints with their own annotations. */
    static final List<String> DERIVED_FROM_CPS1 = List.of("CPS1C", "CPS1R");

    /**
     * Model state and constraints of a scenario: the folder of its base id, e.g. cps3 for CPS3
     * (caliper bridge block on the plate CAD model, grouped real-valued x offset, own constraint).
     * CPS1C and CPS1R use CPS1's.
     */
    static Path caseDir(String scenario) {
        String b = base(scenario);
        if (DERIVED_FROM_CPS1.contains(b)) {
            return CPS1;
        }
        return Path.of("src/test/resources/" + b.toLowerCase()); // copied from UncertainTreeDev
    }

    /**
     * View root types of a scenario: {@link #ROOT_TYPES}, plus the Simulink model when the
     * scenario's annotations reference it (CPS6, CPS8), as UncertainTreeDev's tests of these do.
     */
    static List<Class<?>> rootTypes(String scenario) throws java.io.IOException {
        Path annotations = caseDir(scenario).resolve("original_model_state/uncertainties.uncertainty");
        if (Files.exists(annotations) && Files.readString(annotations).contains(".simulink#")) {
            List<Class<?>> types = new java.util.ArrayList<>(ROOT_TYPES);
            types.add(simulink.SimulinkModel.class);
            return types;
        }
        return ROOT_TYPES;
    }

    static Path oclFile(String scenario) {
        return caseDir(scenario).resolve("overlapping.ocl").toAbsolutePath();
    }

    /** Prepares the nominal VSUM folder of a scenario under target/, like CPS1's setup. */
    static Path prepare(String scenario, String suffix) throws Exception {
        Path vsumState = Path.of("target", "scenario" + scenario + "-" + suffix).toAbsolutePath();
        int plus = scenario.lastIndexOf('+');
        if (plus > 0) {
            return prepareAfterChange(scenario.substring(0, plus), scenario.substring(plus + 1), suffix, vsumState);
        }
        Path original = caseDir(scenario).resolve("original_model_state").toAbsolutePath();
        Path meta = vsumState.resolve("vsum");
        EnsureTestDirectoryStructureUtils.ensureDirectoryExistsAndClear(vsumState);
        EnsureTestDirectoryStructureUtils.copyOriginalStateToVsumRoot(original, vsumState);
        String base = base(scenario);
        Path consistentDir = Path.of("src/test/resources/" + caseDir(scenario).getFileName() + "f/original_model_state");
        if ("consistent".equals(System.getProperty("mode2.snapshots", "")) && Files.isDirectory(consistentDir)) {
            // The scenario's CAD model with the parameters the CPRs derive (src/test/resources/cps1f/README.md).
            try (var files = Files.list(consistentDir)) {
                for (Path f : files.filter(x -> x.getFileName().toString().endsWith(".cad")).toList()) {
                    Files.copy(f, vsumState.resolve(f.getFileName()), StandardCopyOption.REPLACE_EXISTING);
                }
            }
            System.out.println("[scenario] " + scenario + ": snapshot consistent with respect to the CPRs (" + consistentDir.getParent().getFileName() + ")");
        }
        if (DERIVED_FROM_CPS1.contains(base)) { // own annotations on CPS1's models
            Path annotations = Path.of("src/test/resources/" + base.toLowerCase() + "/uncertainties.uncertainty");
            Files.copy(annotations, vsumState.resolve("uncertainties.uncertainty"), StandardCopyOption.REPLACE_EXISTING);
        }
        if (scenario.startsWith("W-")) {
            widen(vsumState.resolve("uncertainties.uncertainty"), scenario);
        }
        VitruviusModelsMapUtils.createModelsModelsFile(vsumState);
        UuidUtils.writeUuidFileFromModelDirectory(vsumState, meta.resolve("uuid.uuid"));
        CopyCorrespondencesUtils.copyAndAdjustCorrespondenceFile(original, meta);
        return vsumState;
    }

    /** The snapshot of scenario {@code before} after the step's changes were committed and propagated. */
    private static Path prepareAfterChange(String before, String step, String suffix, Path vsumState) throws Exception {
        registerPackages();
        Path pre = prepare(before, suffix + "-pre" + step);
        Path export = Path.of("target", "snapshot-" + before + "+" + step + "-" + suffix).toAbsolutePath();
        EnsureTestDirectoryStructureUtils.ensureDirectoryExistsAndClear(export);
        uncertaintree.vsum.execution.VitruvTestViewDefinition def =
                new uncertaintree.vsum.execution.VitruvTestViewDefinition(pre, cps(before), rootTypes(before));
        try (uncertaintree.vsum.execution.VsumViewSession session = new uncertaintree.vsum.execution.CopyingVitruvViewProvider(
                new uncertaintree.utils.VsumUtils(), new uncertaintree.vsum.execution.IdBasedVsumObjectResolver()).checkoutIsolated(def)) {
            for (Mode2Engine.AttributeChange c : change(step)) {
                org.eclipse.emf.ecore.EObject o = session.resolve(c.element);
                org.eclipse.emf.ecore.EAttribute a = (org.eclipse.emf.ecore.EAttribute) o.eClass().getEStructuralFeature(c.attribute);
                o.eSet(a, org.eclipse.emf.ecore.util.EcoreUtil.createFromString(a.getEAttributeType(), c.value));
            }
            session.commit();
            Path dir = session.getConcreteViewDirectory();
            try (var files = Files.list(dir)) {
                for (Path f : files.filter(Files::isRegularFile).filter(x -> !x.getFileName().toString().endsWith(".marker_vitruv")).toList()) {
                    Files.copy(f, export.resolve(f.getFileName()), StandardCopyOption.REPLACE_EXISTING);
                }
            }
            String correspondences = Files.readString(dir.resolve("vsum").resolve("correspondences.correspondence"));
            Files.writeString(export.resolve("correspondences.correspondence"), correspondences.replace("href=\"../", "href=\""));
        }
        Path meta = vsumState.resolve("vsum");
        EnsureTestDirectoryStructureUtils.ensureDirectoryExistsAndClear(vsumState);
        EnsureTestDirectoryStructureUtils.copyOriginalStateToVsumRoot(export, vsumState);
        VitruviusModelsMapUtils.createModelsModelsFile(vsumState);
        UuidUtils.writeUuidFileFromModelDirectory(vsumState, meta.resolve("uuid.uuid"));
        CopyCorrespondencesUtils.copyAndAdjustCorrespondenceFile(export, meta);
        System.out.println("[scenario] " + before + "+" + step + ": snapshot after the committed change " + step);
        return vsumState;
    }

    /**
     * G3 width scenarios: {@code W-<CPS1|CPS1C>-<min>-<max>[-<min2>-<max2>]} takes the annotations of
     * A or B and sets the offsets below and above the nominal value of the first (and second)
     * ParameterizedDiscreteRange, e.g. W-CPS1-50-50 = diameter 280..380 (101 states).
     */
    static void widen(Path annotations, String scenario) throws java.io.IOException {
        String[] p = scenario.split("-");
        String xml = Files.readString(annotations);
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(xsi:type=\"uncertainty:ParameterizedDiscreteRange\" min=\")\\d+(\" max=\")\\d+(\")")
                .matcher(xml);
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (m.find()) {
            if (2 + 2 * i + 1 < p.length) {
                m.appendReplacement(out, "$1" + p[2 + 2 * i] + "$2" + p[3 + 2 * i] + "$3");
            }
            i++;
        }
        m.appendTail(out);
        if (i * 2 + 2 < p.length) {
            throw new IllegalArgumentException(scenario + ": more widths than annotations (" + i + ")");
        }
        Files.writeString(annotations, out.toString());
    }

    /** Scenario ids for G3 from -Dmode2.g3 (comma-separated), empty when not set. */
    static List<String> g3Scenarios() {
        String v = System.getProperty("mode2.g3", "");
        return v.isBlank() ? List.of() : List.of(v.trim().split("\\s*,\\s*"));
    }

    static Path baselineFile(String scenario) {
        return Path.of("target", "mode1-baseline-" + scenario + ".json").toAbsolutePath();
    }
}
