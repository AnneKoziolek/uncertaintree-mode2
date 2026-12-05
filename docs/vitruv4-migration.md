# Migration of the UncertainTree backend to Vitruvius 4 and VitruvOCL

Branch `vitruv4-migration` (worktree `/workspace/uncertaintree-mode2-v4`), started 2026-12-05 at Anne's request. Goal: all Mode-2 code runs on one Vitruvius version. The paper's results (ECMFA 2027) stay on `main`; nothing here changes them.

## Plan (written before the migration)

### What depends on Vitruvius 3.1.2 and MultiModelOCL on `main`

| Part | Dependency |
|---|---|
| `core/` | none (Mode2Analysis, Mode2Backend, result, solver; Knarr/Galette/Green only) |
| `pom.xml` | parent `tools.vitruv:parent:3.2.2`, `vitruv.version` 3.1.2, the brake case and UncertainTree's `uncertaintree-core` / `uncertaintree-ocl` as installed into `.m2-bell` from UncertainTreeDev master 7b067a6, MultiModelOCL as a `system` dependency on `UncertainTreeDev/.../lib/multimodelocl.jar`, `branch.prefixes` = `mir/,tools/vitruv/multimodelocl/,uncertaintree/mode2/realization/` |
| `Mode2Engine` | UncertainTree core (`VsumUtils`, `CopyingVitruvViewProvider`, `IdBasedVsumObjectResolver`, `UncertaintyDimensionResolver`, `IdAttributeHandleStrategy`), Vitruvius views/vsum API, MultiModelOCL `Value` |
| `OclPipeline`, `InMemoryMetamodelWrapper` | MultiModelOCL's stages and wrapper interface |
| `Mode2Worker` | `Mode2Engine` only |
| Tests: `Scenarios`, `cps1util/*` | brake case metamodels, the generated CPRs `mir.reactions.*` (Reactions 3.1.2), the Reactions correspondence package, persisted VSUM folders (`models.models`, `uuid.uuid`, `correspondences.correspondence`) |
| `Mode1BaselineTest`, `G3Mode1Test` | UncertainTree's Mode 1 (state explorer, `VsumStateExecutor`) and its CLI OCL evaluator `CliOclEvaluator` (MultiModelOCL on XMI files) |
| `Mode2EngineITCase`, `AblationITCase`, `G3Mode2ITCase`, `Mode2WorkerITCase`, `Cps1*ITCase`, `SamplingBaselinesTest` | the above; they compare against `target/mode1-baseline-*.json` |

### What has to change

1. **Brake case on Vitruvius 4.** A copy of UncertainTreeDev's `BrakeCaseStudy/Maven_Project/{model,consistency}` (metamodels incl. `uncertainty.ecore`, Reactions) and `shared/uncertaintree-core` into this repository (`brakecase-v4/`), built with Vitruvius 4 (Reactions code generation by the Reactions 4 language). Own Maven coordinates, so nothing collides with the Methodologist-template coordinates used by UncertainTree and the demonstrator. `uncertaintree-ocl` (MultiModelOCL CLI) is not copied.
2. **Engine on VitruvOCL.** `OclPipeline` and `InMemoryMetamodelWrapper` re-targeted to VitruvOCL's `MetamodelWrapperInterface` and compiler (`tools.vitruv.dsls.vitruvocl`), evaluating the live, tagged models of the checkout as before. `branch.prefixes`: `tools/vitruv/multimodelocl/` becomes `tools/vitruv/dsls/vitruvocl/` (as in `demonstrator-mode2/backend`).
3. **Mode-1 baseline on Vitruvius 4.** `Mode1BaselineTest` keeps UncertainTree's Mode 1 (state explorer, isolated execution from the copied core) but evaluates with VitruvOCL on the committed XMI files instead of the MultiModelOCL CLI. The Mode-1 baselines of `main` (`experiments/ecmfa2027/C/combined/results`) serve as the second reference: the new baseline must give the same verdict per state and constraint.
4. **Build.** Vitruvius 4.0.2 (release; VitruviusOCL `main` 1020d24 is built against 4.0.2-SNAPSHOT, whose content went into the release) and VitruvOCL built from a copy of `/workspace/VitruviusOCL` (the clone stays untouched), all into `/workspace/.m2-v4`; JDK 21; the instrumented JDK and Galette agent unchanged (`knarr-bell`).

### Risks

- **VitruvOCL semantics differ from MultiModelOCL** on the CPS constraints (sets of reals, `min()`/`max()`, `oclAsType(Real)`, `flatten`, `if` on reals, string comparisons, the error-to-false rule). A difference changes Mode 1 and Mode 2 together, so the comparison with `main`'s results is the check, per state and constraint.
- **Branch recording inside VitruvOCL.** The evaluator's branches are path conditions (concept 5). VitruvOCL may branch differently (e.g. boxed values, `BigDecimal`, collections), which can change the number of paths, add unsatisfiable flips or lose the exact boundary.
- **Reactions code generation for Vitruvius 4** may reject the 3.1.2 reactions (changed DSL or runtime API), and the persisted VSUM folders of the CPS scenarios (UUIDs, Reactions correspondence model) may not load in Vitruvius 4.
- **Mode-1 baseline.** It moves with the engine; if it cannot be reproduced on Vitruvius 4, the comparison falls back to `main`'s baseline files.
- Galette transformation cache: cleared whenever `branch.prefixes` changes.

### Effort estimate

Brake case build on Vitruvius 4: 1 to 3 h (unknown: Reactions generation, VSUM persistence). Engine on VitruvOCL: 1 h. Mode-1 baseline: 1 h. Regression and the CPS-2 to CPS-8S runs: 3 to 5 h machine time (the ablation runs took up to 90 min each on `main`). Stop criterion: about one working day of agent time.

## Log

(filled in during the migration)
