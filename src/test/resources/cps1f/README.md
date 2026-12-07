# CPS1F: CPS-1 with a snapshot that is consistent with respect to the CPRs

The pre-study snapshot of CPS-1 (`../cps1`) lacks the CAD parameters that the CPRs of
`brakesystem2cad` derive from the brake specification (22 parameters, for example "Diameter" of
the disc). `updateDiameter` creates the parameter on the first change of the diameter, so the
pre-study snapshot is not a state that the CPRs leave behind (Mode 2 reports
`nominal.structureDiffers`).

This snapshot is produced from `../cps1` by `ConsistentSnapshotTest`
(`-Dtest=ConsistentSnapshotTest -Dmode2.consistent=CPS1`, 2026-12-07): every attribute of the
brake specification makes a round trip through the CPRs (one commit changes all 22 attributes, a
second commit restores them). Result: `brake_disc_and_caliper.cad` gains the 22 parameters. The
brake specification, the Simulink model, the correspondences, the geometry, the annotations and
the constraints are unchanged (compared with `diff`).

Used by the incremental analysis (`docs/derived-uncertainty.md`), which assumes a snapshot that is
consistent with respect to the CPRs.
