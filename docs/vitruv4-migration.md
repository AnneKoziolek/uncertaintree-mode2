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

## Result (2026-12-05)

The UncertainTree backend runs on Vitruvius 4.0.2 with VitruvOCL. All verdicts, regions and extents equal `main`'s on every scenario checked. One CPS constraint needed a VitruvOCL workaround (CPS-3, below). Agent time: about 1.5 h, machine time about 1 h.

### What changed

| Part | Change |
|---|---|
| `brakecase-v4/` (new) | UncertainTree's metamodels, Reactions and `uncertaintree-core` copied from UncertainTreeDev master 7b067a6 and built on Vitruvius 4.0.2 (`brakecase-v4/README.md`: origin, licence). The Reactions 3.1.2 files generate and compile unchanged with the Reactions language 4.0.2. One source change: `VirtualModelBuilder.buildAndInitialize()` declares `IOException` in Vitruvius 4 (`VsumUtils`). The persisted VSUM folders of the CPS scenarios (`models.models`, `uuid.uuid`, Reactions correspondences) load unchanged |
| `pom.xml` | parent `tools.vitruv:parent:4.0.2`; Vitruvius 4.0.2; EMF 2.46/2.43; VitruvOCL `tools.vitruv:tools.vitruv.vitruvocl.language:0.1.0-SNAPSHOT` instead of the MultiModelOCL `system` jar; no dependency on UncertainTreeDev's artifacts; JUnit 6.1.3 and failsafe 3.6.1 (the parent runs surefire with JUnit 6.1.3); `branch.prefixes` = `mir/,tools/vitruv/dsls/vitruvocl/,uncertaintree/mode2/realization/` |
| `OclPipeline`, `InMemoryMetamodelWrapper` | VitruvOCL's stages (lexer, parser, symbol table, type check with token stream, evaluation without transaction) and wrapper interface (enums, source file; no correspondences). Verdict as VitruvOCL renders it: satisfied if no violation record; false on any compile error (as on `main`) |
| `Mode2Engine` | MultiModelOCL's `Value` gone; otherwise unchanged |
| `Mode1BaselineTest`, `SamplingBaselinesTest` | Mode 1 evaluates with VitruvOCL on the committed XMI files (`VitruvOclFileEvaluator`, `VitruvOCL.evaluateConstraints(list, ecores, xmis, 1)`, EMF registries restored afterwards as `CliOclEvaluator` does); metamodels from `brakecase-v4/model` |
| `Cps1ObservedOclITCase` | `VitruvOCLCompiler` instead of `OCLCompiler` |
| `src/test/resources/cps3/overlapping.ocl` | lets reordered (VitruvOCL workaround, below) |
| `scripts/mvn.sh` | default repository `/workspace/.m2-v4`; installs `brakecase-v4` after `core/` |
| `tools/compare_baselines.py`, `tools/compare_results.py` | comparison with `main`'s files |

### Build

`/workspace/.m2-v4` is a copy of `.m2-bell` (2026-12-05) plus Vitruvius 4.0.2 (Maven Central) and VitruvOCL built from a copy of `/workspace/VitruviusOCL` main 1020d24 (2026-11-06) with `-Dvitruv.version=4.0.2 -Dvitruv-change.version=4.0.2` (its pom names 4.0.2-SNAPSHOT; the release has the constraint SPI it needs). Nothing was taken from `.m2-demo`. The Knarr image and Galette agent are unchanged.

```
cp -a /workspace/.m2-bell /workspace/.m2-v4
rsync -a --exclude target --exclude node_modules --exclude .git /workspace/VitruviusOCL/ /tmp/v4work/VitruviusOCL/
cd /tmp/v4work/VitruviusOCL && JAVA_HOME=/opt/microsoft-jdk-21.0.10 mvn -B -Dmaven.repo.local=/workspace/.m2-v4 -pl vitruvocl-allinstances,language -am install -DskipTests -Dcheckstyle.skip=true -Djacoco.skip=true -Dmaven.javadoc.skip=true -Dspotless.check.skip=true -Dvitruv.version=4.0.2 -Dvitruv-change.version=4.0.2
cd /workspace/uncertaintree-mode2-v4 && scripts/mvn.sh verify
```

### Validation against `main`

References: `main` a2e7b93, regression results of `experiments/ecmfa2027/C/nominal-fix` (scenarios CPS-1, CPS-1C, CPS-3 and CPS-1R, then named A to D, copied from `main`'s `target/` right after that run), CPS-2, CPS-8, CPS-8S from `C/nominal-fix/results`, CPS-4 to CPS-7 from `C/combined/results`, Mode-1 baselines from `A/quiet/results` and `C/combined/results`. The branch's results are in `docs/vitruv4-results/` (`run.sh` reproduces the CPS runs, solver port 9600).

| Check | Result |
|---|---|
| Mode-1 baselines A, B, C, CPS-2, CPS-4 to CPS-8S (VitruvOCL on files) | same states, same verdict per state and constraint in all 11 (`tools/compare_baselines.py`); C only after the CPS-3 workaround |
| `Mode2EngineITCase` (A, B, C, D, A with incoming change, resolving change; probe skipped) | 7 run, 0 failures, 1 skipped, as on `main`; every result equal to `main`'s: regions, extents, verdicts, probabilities, nominal check, executions, 0 divergences, and textually identical path conditions (`tools/compare_results.py`) |
| `AblationITCase` full with classification, CPS-2 and CPS-4 to CPS-8S | executions and regions as on `main` (3, 6, 6, 3, 4, 16, 16); 0 states without region, 0 wrong global and 0 wrong per-constraint verdicts of 39, 819, 78, 780, 48, 3840, 768; region contents (extents, verdicts, probabilities) and nominal check equal to `main`'s |
| `Mode2WorkerITCase`, `Cps1ObservedOclITCase`, `Cps1SymbolicDiameterITCase` | 3 run, 0 failures (worker over HTTP, VitruvOCL verdicts become path constraints under Galette) |
| `membership.py` (independent, exact arithmetic; run with `--out` outside the experiment folder) | every state of every CPS scenario in exactly one region, 0 wrong verdicts, the engine's classification agrees on all states |

### Differences and their explanation

1. **CPS-3 constraint: a VitruvOCL scoping bug.** VitruvOCL fails with "Variable not bound: radius" on the original text: a `let` that follows a `let` bound to a `select` result, used inside an iterator over a navigation of that result. Minimal case: `let c = cad::Namespace.allInstances().select(b|true) in let r:Real = 1.0 in c.parameters.forAll(p | r > 0.0)` fails; the same with `c.forAll(...)` or with the `r` let first passes. MultiModelOCL evaluates it. Since a compile error counts as "violated", Mode 1 found all 1008 states of C inconsistent (`main`: 456 consistent). Workaround: the `radius` let moved first, which is semantically equivalent; afterwards all verdicts equal. ⬜ To be reported to the VitruvOCL maintainers with the minimal case.
2. **Path conditions of CPS-4 and CPS-8 differ in text, not in meaning.** Their Box constraint builds `Set{...}` of real coordinates and takes `min()`/`max()`. With the caliper x as a real source, VitruvOCL's set insertion and min/max compare the elements in another order and direction than MultiModelOCL (e.g. `!=(+(x, 10.0), +(x, 0.0))` instead of `!=(x, +(x, 10.0))`, and additional `>=(+(x, 0.0), x)`). Every such atom is an identity over `x` (true or false for all `x`), so regions, extents and verdicts are equal. CPS-8S (without the caliper x) and all other scenarios have textually identical path conditions.
3. **No other difference** in executions, regions, extents, verdicts, probabilities or nominal checks. Run times are of the same order (not compared; machine shared with another run).

### Open

- ⬜ G3 width series (`G3Mode2ITCase`) and the B/D ablations not rerun on this branch.
- ✅ Licence of the later `uncertaintree-core` changes: EPL-2.0, confirmed by Nathan Hagel on 2026-12-07 (`brakecase-v4/README.md`).
- ⬜ The demonstrator backend (`demonstrator-mode2/backend`) still uses the demonstrator's Vitruvius 4.0.0 and VitruvOCL snapshot of 2026-10-29; this branch uses 4.0.2 and VitruvOCL main. Aligning them is a separate step.
- ⬜ The CPS-3 workaround should go away once VitruvOCL accepts the original text.
