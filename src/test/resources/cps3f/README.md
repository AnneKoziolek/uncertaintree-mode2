# CPS3F: the CAD model of CPS-3 in a snapshot that is consistent with respect to the CPRs

Produced from `../cps3` by `ConsistentSnapshotTest` (`-Dtest=ConsistentSnapshotTest
-Dmode2.consistent=CPS3`, 2026-12-08), as described in `../cps1f/README.md`: every attribute of
the brake specification makes a round trip through the CPRs. `brake_disc_and_caliper_plate.cad`
gains 10 parameters (18 instead of 8). The brake specification and the annotations are unchanged
(compared with `cmp`). Used with `-Dmode2.snapshots=consistent`: `Scenarios.prepare` replaces the
CAD file of CPS-3 by this one.
