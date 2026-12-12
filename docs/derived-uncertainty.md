# Derived uncertainty: stored expressions on derived values (design, branch `derived-uncertainty`)

Started 2026-12-07 by Claude (Claude Code, model Opus 5.5) on Anne's request, after her discussion with Nathan Hagel. Idea and conditions: stack repository, `docs/paper-ideas.md`, section "symbolic annotations on derived values, for incremental Mode 2". This note is the design for the implementation. Status: design, nothing implemented.

## Problem

Mode 2 tags only the annotated attributes. Values that earlier transactions derived from them are stored in other models as plain numbers. In CPS-1 the CAD model stores the radius 165 for d = 330, with no link to d. Today Mode 2 therefore realizes every path by a change. It sets d to a representative that differs from the nominal value, so that the CPRs recompute the derived values from the tagged d. This has three consequences:
- the representatives must differ from the nominal values (`Mode2Analysis.runPath`, "EMF touch: no change, no propagation");
- the nominal state needs its own check (fixpoint check, assumption A6);
- a derived value that a CPR computed in an earlier, unrelated transaction stays untagged unless the realization change happens to trigger that CPR again.

## Design

### 1. Derived annotations

A derived annotation belongs to one attribute of one model element (handle as in `Mode2Backend.handle`). It lists the source annotations and, per region of the analysis that produced it:
- the path condition of the region (a Green expression over the symbolic inputs),
- the expression of the attribute on that region (a Green expression over the symbolic inputs).

The pieces come from the analysis as it runs today. After each path, `affected()` lists every attribute whose value carries a tag, with its expression. The current code truncates the expression (`Exprs.brief(e, 8)`). The derived annotation keeps the whole expression.

**Storage.** For the prototype, a JSON sidecar next to the models (`derived-uncertainty.json`). Each expression is stored twice: serialized with Green's `Externalizable` form, in base64, to be read back, and as `Exprs.prefix` text for people and the Python checkers. The prefix text cannot be read back, because it drops the types of constants and the parameters of bit-vector operations. Where the annotations finally live (UncertainTree's uncertainty metamodel, the reporting metamodel, UnCertaGator's propagated annotations) is for Anne and Nathan to decide.

### 2. Bootstrap: a new annotation on a formerly concrete value x

The derived values of x are untagged, and nothing says which path the current value of x takes. One execution with a tagged x has to end in the current state. The **round trip** does this in one transaction:
1. set x to a value v that differs from its current value c (a real change, so the CPRs run);
2. set x back to c, tagged with its symbolic input (again a real change, so the CPRs run again and recompute the derived values from the tagged x);
3. commit, evaluate, and record the path condition and the tagged attributes.

The result is the region of the current value and the expressions of its derived values, computed like every other region. Comparing the end state with the stored current state checks the fixpoint: if a value differs, a CPR depends on history (A5 or A6), and Mode 2 reports it as the fixpoint check does today. The other regions come from the exploration as today. Their representatives are changes anyway.

Open: whether v can be any value of the domain other than c. A guarded CPR (scenario CPS-1T) takes another branch at v, and its effects must be undone by the second step. If they are not undone (for example an element created at v and not deleted at c), the end state differs from the current one, and the round trip reports it.

### 3. Analysis of a later change Δ

Precondition: derived annotations for the current state, and the current realization lies in one of their regions (checked with one solver query per derived annotation; otherwise the annotation is stale, see 4).

**Current realization, no realization change.** In a fresh checkout, Mode 2 writes every annotated attribute and every derived value again, with its current value and its tag (the variable, or the stored expression of the region of the current realization). The value is equal, so Vitruvius records no change and runs no CPR. Mode 2 then applies Δ and commits. Only the CPRs that Δ triggers run, and they and the evaluator read tagged values. The path condition is the conjunction of the stored path condition of the current region and the recorded branch decisions. No representative and no separate nominal check are needed.

**Reuse.** If this execution records no branch decision and Δ writes no tagged value, then Δ does not interact with the uncertainty. The regions stay as they were, with the verdicts re-evaluated on the new state, which needs no further execution if the evaluator recorded no branch.

**Other realizations.** For a representative r in another region, Mode 2 writes the annotated attributes with r and every derived value with its stored expression evaluated at r, all tagged, then applies Δ and commits. These writes are changes, so Vitruvius runs the CPRs they trigger. The values are consistent, so the CPRs write the same values again. This costs as much as today. The gain is correctness for derived values that an earlier, unrelated transaction computed: they are now set for r as well.

### 4. Invalidation

After each transaction (the analysed one and, in a running environment, every committed one), a derived annotation is stale if its attribute was written with a value that carries no tag or a tag over other inputs (the dependency check classifies this today as "resolved" or "derived"). A stale annotation is replaced by the new expression or removed. If an engineer overwrites a derived value by hand, the value no longer depends on the source, and the annotation is removed.

### 5. Limits

- A value that leaves the tracked world cannot carry an expression, for example a number that the Simulink model stores as text (CPS-6). It stays a limitation, as today.
- Multi-valued attributes and structure (existence, choice) are not covered by this design. `affected()` skips multi-valued attributes today as well.
- Assumption A1 (recorded control) still applies.

## Questions to settle by experiment before the main implementation

1. Does writing an equal value with a new tag through `eSet` store the tag in EMF, for generated and dynamic EObjects, while Vitruvius records no change? This decides whether "current realization, no realization change" works. Test: CPS-1, tag d and the radius in place, apply the incoming change "ventilated = false", and check that the recorded path condition equals that of today's region of d = 330.
2. Does the round trip restore the current state for CPS-1, CPS-1T and the demonstrator (E2)?
3. Do Green's serialized expressions read back in a later JVM, and do they evaluate to the stored values?

## Result of experiment 1 (2026-12-07, `DerivedUncertaintyITCase`, commit after 7ec6cbe)

**In-place tagging without a change does not reach the evaluated models.** Analysis of CPS-1 with the incoming change "ventilated := false" on the current state d = 330, d and the radius written with their unchanged values and their tags (the stored expression d/2):
- Without the stored path condition, the run recorded **no branch decision** (`pathCondition: []`). The evaluator compared untagged values, although it evaluates the caliper constraint on the radius, which a normal path records as `27225 <= (d/2)*(d/2)`.
- With the stored path condition, the region [330, 335] and its verdicts equal those of a full analysis with the same change. This holds trivially: the change "ventilated := false" does not touch d, and the region comes only from the stored condition.
- The CAD parameter `NumericParameter#value` could not be tagged: its handle does not resolve (the element has no id). Handles of derived elements need a resolvable form.

**Cause (hypothesis, consistent with the code, not yet verified by inspecting the tag).** The backend checks out a change-recording view (`CopyingVitruvViewProvider`, `withChangeRecordingTrait`). Writing an equal value is an EMF touch. The view records no change, so the VSUM applies nothing to its own models, and the tag stays in the view. The evaluator reads the models after the commit and sees the untagged values. A tag reaches the VSUM's models only through a change that the VSUM applies, that is, through the realization change as in today's Mode 2.

**Consequence for the design.** Section 3, "current realization, no realization change", does not work when the tags are written into the change-recording view (see the second run below, which writes them into the VSUM's models). Options: (a) tag in the models the VSUM evaluates, after the commit of the incoming change and before the evaluation, which covers the evaluator but not the CPRs of the change; (b) a VSUM hook that tags values when the VSUM loads the models; (c) keep the realization change, as UncertainTree does (Nathan Hagel, 2026-12-07: UncertainTree assumes that no reaction is history-sensitive, and analyses each change from the previous stable state by checking out a view with the uncertain elements and committing the realization). Under that assumption, the realization change re-derives every value whose CPR the change of the annotated value triggers. It misses values that a CPR triggered by another element computed from the annotated value earlier; those violate the assumption.

## Experiment 1, second run: tags written into the VSUM's own models (2026-12-07)

Anne asked why the tags cannot be set when a CPR is triggered. The point is where they are written. The view records changes, and on commit Vitruvius passes only the recorded changes to the VSUM, whose models the CPRs change and from which the next view (read by the evaluator) is copied. So Mode 2 now writes the tags on the in-place path into the VSUM's own models (`Mode2Backend.Session.resolveInVsum`, implemented by `CopyingVitruvViewSession` via `InternalVirtualModel.getViewSourceModels()`), and only the incoming change goes through the view. One write before the commit suffices: the tags stay on the objects that every triggered CPR reads.

**Result.** The probe without the stored path condition now records `27225 <= (d/2)*(d/2)` (caliper constraint on the tagged radius) and `d < 336` (constraint on the tagged d), with the verdicts of the full analysis at d = 330. The full analysis records the second decision as `ROUND(d) < 336`, because there d makes a round trip through the CAD parameter, which the in-place path does not execute. For integer d both are equivalent. Status: **verified** for CPS-1 at the current state, with one derived value (the radius). Open: the CAD parameter `NumericParameter#value` has no resolvable handle.

**Previous state (question by Nathan Hagel).** UncertainTree loads VSUM snapshots, which have no history. In Mode 2, the "previous state" is that snapshot (the nominal state). Every path starts from a fresh copy of it.

**What remains broken.** Take a CPR P that reacts to changes of an element X, reads d and writes Y. If P ran before d was annotated, the snapshot holds Y as a plain number, and a realization of d does not trigger P. Mode 1 and Mode 2 then evaluate d = r with Y computed for the nominal d. UncertainTree excludes this by assuming that no reaction is history-sensitive. With derived annotations, every run of P after the annotation exists writes Y with its expression, which is stored and used from then on. Values derived before the annotation remain an assumption (bootstrap), because the snapshot does not record that Y came from d. Whether the brake case has such a CPR is not checked.

## Experiment 1, second run: tags written into the VSUM's own models (2026-12-07)

Anne asked why the tags cannot be set when a CPR is triggered. The point is where they are written. The view records changes, and on commit Vitruvius passes only the recorded changes to the VSUM, whose models the CPRs change and from which the next view (read by the evaluator) is copied. So Mode 2 now writes the tags on the in-place path into the VSUM's own models (`Mode2Backend.Session.resolveInVsum`, implemented by `CopyingVitruvViewSession` via `InternalVirtualModel.getViewSourceModels()`), and only the incoming change goes through the view. One write before the commit suffices: the tags stay on the objects that every triggered CPR reads.

**Result.** The probe without the stored path condition now records `27225 <= (d/2)*(d/2)` (caliper constraint on the tagged radius) and `d < 336` (constraint on the tagged d), with the verdicts of the full analysis at d = 330. The full analysis records the second decision as `ROUND(d) < 336`, because there d makes a round trip through the CAD parameter, which the in-place path does not execute. For integer d both are equivalent. Status: **verified** for CPS-1 at the current state, with one derived value (the radius). Open: the CAD parameter `NumericParameter#value` has no resolvable handle.

**Previous state (question by Nathan Hagel).** UncertainTree loads VSUM snapshots, which have no history. In Mode 2, the "previous state" is that snapshot (the nominal state). Every path starts from a fresh copy of it.

**What remains broken.** Take a CPR P that reacts to changes of an element X, reads d and writes Y. If P ran before d was annotated, the snapshot holds Y as a plain number, and a realization of d does not trigger P. Mode 1 and Mode 2 then evaluate d = r with Y computed for the nominal d. UncertainTree excludes this by assuming that no reaction is history-sensitive. With derived annotations, every run of P after the annotation exists writes Y with its expression, which is stored and used from then on. Values derived before the annotation remain an assumption (bootstrap), because the snapshot does not record that Y came from d. Whether the brake case has such a CPR is not checked.

**Neither the round trip on d nor a diff of end states finds Y** (Anne's question, 2026-12-07). The round trip changes only d and runs only the CPRs that react to d. P reacts to X, so Y is never written and stays untagged. Every realization leaves Y at its old value, so a diff of the end states would wrongly declare Y independent of d. The rule "a value without a tag after the realization does not depend on d" holds only for values that the triggered CPRs recompute.

**Bootstrap extension (design, not implemented).** Trigger P in the bootstrap, so that it reads the tagged d: a round trip on X as well (X to X' and back, with d tagged). P then writes Y with its expression, and Mode 2 stores the annotation. Which X: either statically, from the CPRs whose code reads the annotated attribute and the elements that trigger them, or dynamically, by a round trip on every element type that triggers some CPR. This assumes that P is history-free in X, so that restoring X makes P write the snapshot's Y again, now tagged.

## When Mode 2 runs, and what the derived annotations track (discussion Anne, Nathan Hagel, 2026-12-07)

**Two triggers in the incremental setting.** Assumption: the snapshot is consistent, and every uncertainty is annotated, with derived annotations for the values derived from it.
1. **An incoming change Δ whose CPRs or evaluation read an uncertain or derived value.** Mode 2 tags the annotated and the derived values in the VSUM's models and analyses Δ in place (section 3, verified on CPS-1). "Read" includes computing without a branch: in CPS-1 the CPR writes radius = d/2 without branching, and the branch comes later in the evaluator. Because Mode 2 tags all values and records every branch, both are covered. If no branch on a tagged value is recorded and Δ writes no tagged value, the regions are reused.
2. **An engineer adds or changes an annotation.** Bootstrap (section 2 and its extension).
   - Added: the bootstrap computes the derived annotations.
   - Range of A changed: the stored expressions stay valid (they are functions of A). Only the region pieces for the new part of the domain have to be explored.
   - Removed: derived annotations whose expressions mention only A are removed.

**Dependencies from an uncertainty A to a derived uncertainty B.** The derived annotation of B holds its expression over A's variable, and `sources` lists A. Chains collapse: if C is derived from B and B from A, the tag propagation gives C's expression g(f(A)) over A directly. If an engineer also annotates B on its own, the dependency check reports B as "derived" (as the radius in CPS-1R). The two annotations then conflict. Mode 2 reports this and leaves the decision to the engineer.

**A value Y = f(d, X) that no CPR recomputes after a change of d is usually a gap in the CPR set.** A complete CPR set restores a consistency relation after a change of any element it relates. If only changes of X trigger the CPR P that writes Y, the relation breaks with every change of d, independent of uncertainty. Exceptions:
- f is constant on the domain of d. Then Y is not uncertain. One solver query on the expression (can f(d) differ from f(nominal) on the domain?) decides it, as `identityOnDomain` does today. A diff of end states cannot decide it, because P does not run on the realizations.
- Y is meant to be one-directional, for example a default that P sets once and the engineer may overwrite. Then Y = f(d) is no consistency relation, and Y gets no derived annotation.

**Diagnosis (designed, not implemented).** If the bootstrap round trip on X yields Y = f(d) with an f that varies on the domain, but a realization of d leaves Y untagged, Mode 2 reports "no CPR restores Y = f(d) after a change of d", a finding for the CPR developers.

## A case in the brake case: the catalogue (CPS-1K, checked in the Reactions on 2026-12-07)

Of the Reactions in `brakecase-v4`, only `updateDiameter`, `createAndRegisterBrakeDisk` (on insertion of a disc), `brakesystem2cadThickness` and `brakesystem2cadCatalogue` read `diameterInMM`. Changes of d trigger all of them except the insertion, so the CPR P of the kind "triggered by X, reads d, writes Y" does not occur. The mirror case does: `selectBrakeDiskThicknessFromCatalogue` computes thickness = f(d, catalogue), but only a change of d triggers it. No reaction reacts to a change of the catalogue's "Minimum Diameter", "Maximum Diameter" or "Thickness". After such a change, the thickness no longer satisfies the relation, with or without uncertainty. By the criterion above, this is a gap in the CPR set (or the catalogue is meant to be read only when the diameter changes).

**Consequence for derived annotations.** The stored expression of the thickness is piecewise over d. Its path conditions compare d with the minimum and maximum diameters that the CPR read from the catalogue entries. Those constants are concrete inputs of the derived annotation, and nothing records them as such. If an incoming change Δ edits the catalogue, Mode 2 (in place) sees no CPR run and no tagged read, and reuses the stored pieces, which are stale. Two ways to handle it:
- Record, per piece, the concrete values the CPR read to produce it (its read set), and invalidate the piece when Δ writes one of them.
- Tag the values a CPR reads with "concrete" tags that name their element and attribute, so that the path condition mentions the maximum diameter of the catalogue entry as a named value instead of its number. Then a change of the catalogue is a change of a value in the expression. This generalizes the derived annotation from "expression over uncertain inputs" to "expression over uncertain inputs and named model values".

Status: hypothesis from reading the Reactions. Not run. A test: CPS-1K, Δ = "Maximum Diameter of an entry := another value", compared with a full analysis of the changed snapshot.

## Anne's voice memo (2026-12-07): state of the code and further cases

**Do we diff the result models and store the difference as new annotations?** No, not in Mode 1 and not in Mode 2 on `main` or `vitruv4-migration`.
- Mode 2 finds affected values from the tags, without a diff: per region, every attribute with a symbolic value and its expression (`Region.affected`, depth-limited), plus elements added or removed against the nominal state (`elementsAdded`, `elementsRemoved`) and the elements that vary between regions. All of it goes into the result JSON only.
- UncertainTree's Mode 1 (`VSUMStateExplorer`) and the reporting metamodel (`unifiedReporting.ecore`: `ModelState`, `UncertaintyResolution`, `EffectiveValue`) report verdicts per realized state. Nothing writes an `Uncertainty` back into the uncertainty model.
- The branch `derived-uncertainty` stores derived annotations with whole expressions (option `derivedAnnotations`) and reads them back (`derivedFrom`). They are still in the result JSON, not yet in the uncertainty model.
- The examples with two CPRs (CPS-1T, the chain on the demonstrator, experiment H) work within one transaction: the first CPR writes a tagged value, the second reads it. They do not need stored annotations.

**Can we handle interaction of uncertainties?** Joint effects, yes: several sources are explored together, and the path conditions relate them. CPS-3: 3 sources, 2 regions with predicate extents, 5 decisions over more than one variable. CPS-4: 2 sources, 6 regions, all predicate extents. Demonstrator, two real sources together (`mode2-combined`): 41 regions, 1270 decisions over both variables. A derived annotation may depend on several sources (`sources`). Dependencies between annotations themselves (one uncertainty restricting the domain of another) are not supported: `uncertainty.ecore` has no reference between `Uncertainty` instances and no joint domain (`docs/paper-ideas.md` of the stack, TOSEM idea).

**Further cases from the memo.**
- A change that brings an uncertain value into a new derivation, for example a wheel added in a high-level model that uses a catalogue disc whose thickness is annotated, and a CPR that generates the CAD model from it. This is trigger 1: the CPR reads the tagged thickness, and the CAD value gets a derived annotation.
- Correctness assumption on the CPR set: there is an underlying relation (as in Kramer's mapping languages), and every CPR that touches its elements re-establishes it. This is the condition under which the CPR gap above does not occur.
- A changed annotation: delete the derived annotations whose `sources` contain it and recompute them. If CPRs go both ways (d to the CAD parameter and back), the round trip shows up as status "rewritten" with `identityOnDomain` for d (CPS-1R); the derived annotation still points from the annotated value to the derived one.
- A deleted annotation: remove the derived annotations that mention only it. Where a derived annotation also mentions another source (interaction), recompute it with the deleted one concrete.

## Evaluation plan

CPS-1 with a sequence of changes: annotate d, bootstrap by the round trip, then apply Δ1 "ventilated = false", Δ2 "d's caliper cuboid moves", Δ3 a change that touches no tagged value. For each step compare with a full Mode-2 analysis of the same state (today's engine) and with Mode 1. Measure the executions and the time per step. Then CPS-1T (guarded CPR, piecewise expressions) and E2 on the demonstrator.

## Implementation steps

1. `Exprs`: serialize and read Green expressions (base64 of the `Externalizable` form), unit test.
2. `Mode2Result`: derived annotations (element, attribute, sources, pieces with path condition and expression), filled from the paths that `affected()` already scans, with whole expressions.
3. Experiment 1 above, as an integration test on CPS-1.
4. `Mode2Analysis`: options `bootstrap` (round trip) and `derived` (read derived annotations, tag in place, analyse Δ), the reuse rule, invalidation.
5. Experiments 2 and 3, then the evaluation plan.
