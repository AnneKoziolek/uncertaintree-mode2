#!/usr/bin/env python3
"""Compare two Mode-2 result files (target/mode2-result-<scenario>.json), e.g. main against
vitruv4-migration: executions, regions matched by their (sorted) path condition, and per region
the extents, verdicts, global verdict and probability; the nominal check.
Usage: python3 -I tools/compare_results.py <main.json> <v4.json>"""
import json
import sys


def region_key(g):
    return tuple(sorted(g.get("pathCondition") or []))


def summary(g):
    return {k: g.get(k) for k in ("extentType", "intervals", "realIntervals", "verdicts", "consistent",
                                  "probability", "approximate", "excludesNominal")}


def main(a_path, b_path):
    a = json.load(open(a_path))
    b = json.load(open(b_path))
    ra = {region_key(g): g for g in a["regions"]}
    rb = {region_key(g): g for g in b["regions"]}
    same_pc = set(ra) & set(rb)
    diffs = [k for k in same_pc if summary(ra[k]) != summary(rb[k])]
    # regions compared by content when the path conditions differ in text
    sa = sorted(json.dumps(summary(g), sort_keys=True) for g in a["regions"])
    sb = sorted(json.dumps(summary(g), sort_keys=True) for g in b["regions"])
    na = {k: a["nominal"].get(k) if k != "outsideDomain" else bool(a["nominal"].get(k)) for k in ("verdicts", "consistent", "fixpointConfirmed", "outsideDomain")}
    nb = {k: b["nominal"].get(k) if k != "outsideDomain" else bool(b["nominal"].get(k)) for k in ("verdicts", "consistent", "fixpointConfirmed", "outsideDomain")}
    sta, stb = a["stats"], b["stats"]
    ok = len(ra) == len(rb) and sa == sb and na == nb and not diffs
    print(f"{a['scenario']}: regions {len(a['regions'])} vs {len(b['regions'])}, executions "
          f"{sta.get('concreteExecutions')} vs {stb.get('concreteExecutions')}, divergences {sta.get('divergences')} vs "
          f"{stb.get('divergences')}, UNKNOWN {sta.get('solverUnknowns')} vs {stb.get('solverUnknowns')}, "
          f"identical path conditions {len(same_pc)}/{len(ra)}, region contents equal {sa == sb}, nominal equal {na == nb}"
          f" -> {'SAME' if ok else 'DIFFERENT'}")
    if na != nb:
        print("   nominal", na, nb)
    for k in diffs[:3]:
        print("   ", summary(ra[k]), summary(rb[k]))
    if sa != sb:
        for x in sorted(set(sa) - set(sb))[:3]:
            print("   only first ", x[:300])
        for x in sorted(set(sb) - set(sa))[:3]:
            print("   only second", x[:300])
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1], sys.argv[2]))
