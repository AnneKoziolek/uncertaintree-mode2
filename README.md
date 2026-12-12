# uncertaintree-mode2

Mode 2 of UncertainTree: symbolic execution of consistency preservation with CoCoPath-style concolic exploration on Jon Bell's Galette/Knarr (`knarr-integration`), applied to UncertainTree's brake example.

**Conceptual insights** (what is tainted and why, representative versus nominal value, fixpoint check, filters, library semantics, extents) are recorded in the stack repository's [`docs/mode2-concepts.md`](https://gitlab.kit.edu/anne.koziolek/uncertaintree-stack/-/blob/main/docs/mode2-concepts.md) (KIT GitLab, access on request). Overview and links to all commits: issue #1. Sessions working here add new insights there; paper-writing sessions start from it. Steps and measurements: `docs/mode2-log.md` in the same repository.

**ConCón and the ECMFA 2027 paper.** Mode 2 is called ConCón in the ECMFA 2027 submission "ConCón – Concolic Consistency Analysis under Uncertainty". Since 2026-12-12, `main` holds the evaluated engine on Vitruvius 4.0.2 and VitruvOCL, together with the property-based and metamorphic tests.

| Branch or package | Content |
|---|---|
| `derived-uncertainty` @ `9e1f685` | the engine of the paper's final rerun |
| `final-fix-c14-c15` @ `6ed4569` | `9e1f685` plus two fixes that the paper's results use: the coverage query on a path without branch decisions and unique names of affected elements |
| `vitruv4-migration` | the earlier runs on Vitruvius 4. What changed against Vitruvius 3.1.2 and MultiModelOCL: [`docs/vitruv4-migration.md`](docs/vitruv4-migration.md) |
| [concon-ecmfa-2027-tool](https://gitlab.kit.edu/anne.koziolek/concon-ecmfa-2027-tool) | the sources of this engine and of the Galette, Knarr and Green forks at the commits of the paper, with a build script |
| [concon-ecmfa-2027-replication](https://gitlab.kit.edu/anne.koziolek/concon-ecmfa-2027-replication) | the experiments, raw results, baselines and the scripts that recompute the paper's tables |

The table below was written for the Vitruvius 3.1.2 version. Where it names MultiModelOCL, `main` now uses VitruvOCL.

## Contents

| Path | Role |
|---|---|
| `core/` | **The Mode-2 core, independent of the Vitruvius version and of the OCL evaluator** (since 2026-11-10): `Mode2Analysis` (exploration, symbolic realization, regions, nominal check, classification of requested points, verdict classes; options: `extents` off for classification only, `maxPaths`; solver limits `mode2.checkTimeoutMs`, `mode2.bisectTimeoutMs`, `mode2.bisectTolerance`, a hard wall-clock limit per Z3 call), `Mode2Backend` (what a VSUM framework supplies: annotations, isolated checkouts, commit, verdicts per invariant), `Mode2Result`, `UncertaintySource`, `Exprs`, `Mode2Solver`, `Mode2SolverServer`. Its own Maven project; `scripts/mvn.sh` installs it first. A second backend, for the brake demonstrator (Vitruvius 4, VitruvOCL), lives with the demonstrator integration in the stack repository (`demonstrator-mode2/`) |
| `src/main/java/uncertaintree/mode2/Mode2Engine.java` | The UncertainTree backend (Vitruvius 4.0.2, VitruvOCL): Mode 2 on Mode 1's inputs (VSUM folder, CPRs, root types, OCL file); sources from the uncertainty annotations; API unchanged (`Config`, `AttributeChange`, `analyze()`) |
| `core/.../Mode2Result.java` | JSON result: regions with verdicts, extents, probability (uniform prior, box regions) and elements added or removed against the nominal model; affected attributes; dependency check per annotated attribute (independent, rewritten, derived, resolved, untouched); elements varying between regions; nominal/fixpoint check; statistics |
| `core/.../Mode2SolverServer.java`, `Mode2Solver.java` | Z3 in a separate plain JVM; one connection and one incremental Z3 Solver per analysis (`Mode2Solver.endAnalysis`), `TCP_NODELAY`; the worker keeps one solver process for its lifetime; diagnosis properties `mode2.dumpQueries` (every request, for offline replay) and `mode2.dumpSlowQueries` (SMT-LIB); `mode2.bounds` = `search` (default) or `optimize` for region bounds |
| `OclPipeline.java` | MultiModelOCL's stages (parse, symbol table, type check, evaluation) with the parse tree cached per invariant text; timing per stage in `phaseMillis` |
| `Mode2Worker.java` | Warm worker over HTTP (`POST /analyze`, `GET /health`); start with `scripts/run-worker.sh`, optionally with a warm-up request that also fills the parse cache; for the demo, `scripts/start-demo-worker.sh [A|B|C] [port]` prepares a scenario, writes `target/demo-request-<scenario>.json` and starts the worker warmed up with it |
| `InMemoryMetamodelWrapper.java` | MultiModelOCL on live, tagged models |
| `core/.../UncertaintySource.java`, `Exprs.java` | an annotated attribute as a symbolic source (integer, real, or a shift of several real attributes for a grouped annotation); helpers for Green expressions (variables, closure, nonlinearity) |
| `src/test/.../Mode1BaselineTest.java` | UncertainTree's real Mode 1 (plain JVM), baseline per state; constraint names by position in the OCL file (the CLI evaluator reports `unknown`) |
| `src/test/.../Mode2EngineITCase.java` | Mode 2 on scenarios CPS-1, CPS-1C and CPS-1 with an incoming change (`ventilated := false`), compared with the baseline per state and constraint, probabilities against Mode 1's state shares; scenario CPS-1R (dependent radius annotation), an incoming change that resolves the diameter, and scenario CPS-3 (real-valued shift; exact boundary, slices, 1008 Mode-1 grid points) |
| `src/test/.../G3Mode1Test.java`, `G3Mode2ITCase.java` | G3 width series, only with `-Dmode2.g3=W-CPS1-50-50,...` (see `Scenarios#widen`); summary in `target/g3-summary.json` |
| `src/test/.../Mode2WorkerITCase.java` | the worker over HTTP: scenario CPS-1 cold, then three warm requests; timings per phase |
| `src/test/.../Cps1SymbolicDiameterITCase.java`, `Cps1ObservedOclITCase.java` | probes: the symbolic diameter reaches the CAD radius through the real CPRs; MultiModelOCL's verdict becomes a constraint |
| `src/test/.../Scenarios.java`, `PrepareDemoRequest.java`, `SmtEncodingBenchTest.java` | scenario inputs; a scenario folder and worker request for the demo script; benchmark of the bit-vector and integer encodings on recorded queries |
| `src/test/resources/cps1` to `cps8`, `cps8s`, `cps1c`, `cps1r` | Model states, annotations and OCL constraints of the UncertainTree pre-study scenarios CPS-1 to CPS-8, copied from UncertainTreeDev; the same files are published in the UncertainTree replication package ([Zenodo 21922839](https://doi.org/10.5281/zenodo.21922839), EPL-2.0). CPS3 is scenario CPS-3 (caliper position shift × disc diameter); `cps8s` is CPS-8 without the real-valued annotation of the caliper x coordinate; `scenarioCps1c` and `scenarioCps1r` add the annotations of scenarios CPS-1C (centering diameter) and D (cylinder radius) |

## Build and run

The simplest way to build the engine of the paper from scratch is `build.sh` in the tool package [concon-ecmfa-2027-tool](https://gitlab.kit.edu/anne.koziolek/concon-ecmfa-2027-tool). In the development container:

Requires the stack's Bell builds (Green, Galette, Knarr) in the separate Maven repository `/workspace/.m2-v4` (a copy of the stack's `.m2-bell` plus Vitruvius 4.0.2 and VitruvOCL), UncertainTreeDev's brake case installed there, and Knarr's instrumented JDK (`/workspace/knarr-bell/knarr/target/galette/java`). The stack's `scripts/build-mode2-stack.sh` builds all of it (the stack's devcontainer post-create runs it); manual commands: `docs/mode2-log.md`, section "Reproduce".

```
scripts/mvn.sh verify
```

`scripts/mvn.sh` runs Maven with JDK 21 (since 2026-11-09; `MODE2_JAVA_HOME`) and the Bell stack's repository (`MODE2_REPO`); the worker scripts use the same JDK.

Clear `target/galette-cache` whenever `branch.prefixes` in the pom changes: Galette's transformation cache does not include it in its key.

## Licence

Eclipse Public License 2.0 (`LICENSE`), as the UncertainTree replication package and VitruviusOCL. The scenario files in `src/test/resources` and the four classes in `src/test/java/uncertaintree/mode2/cps1util` come from UncertainTreeDev (Hagel et al.) and are marked as such; they are published under EPL-2.0 in the UncertainTree replication package ([Zenodo 21922839](https://doi.org/10.5281/zenodo.21922839)). Dependencies keep their own licences: Galette and Knarr BSD-3-Clause, Green LGPL-3.0, Vitruvius EPL-1.0, Z3 MIT.
