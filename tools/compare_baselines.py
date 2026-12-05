#!/usr/bin/env python3
"""Compare two Mode-1 baseline files (target/mode1-baseline-<scenario>.json) state by state:
same states (by their values), same global verdict, same verdict per constraint.
Usage: python3 -I tools/compare_baselines.py <main.json> <v4.json>"""
import json
import sys


def key(values):
    # handles of elements without an id are file URIs: drop the checkout folder (main vs worktree)
    return json.dumps(values, sort_keys=True).replace("/workspace/uncertaintree-mode2-v4/", "/").replace(
        "/workspace/uncertaintree-mode2/", "/")


def main(a_path, b_path):
    a = json.load(open(a_path))
    b = json.load(open(b_path))
    ra = {key(r["values"]): r for r in a["rows"]}
    rb = {key(r["values"]): r for r in b["rows"]}
    only_a = set(ra) - set(rb)
    only_b = set(rb) - set(ra)
    diffs = []
    for k in set(ra) & set(rb):
        x, y = ra[k], rb[k]
        if x["consistent"] != y["consistent"] or x["constraints"] != y["constraints"]:
            diffs.append((k, x["constraints"], y["constraints"]))
    checks = sum(len(r["constraints"]) for r in ra.values())
    print(f"{a['scenario']}: states {len(ra)} vs {len(rb)}, only in first {len(only_a)}, only in second {len(only_b)}, "
          f"differing states {len(diffs)}, consistent {sum(r['consistent'] for r in ra.values())} vs "
          f"{sum(r['consistent'] for r in rb.values())}, per-constraint checks {checks}")
    for k, x, y in diffs[:5]:
        print("  ", k, x, y)
    return 0 if not (only_a or only_b or diffs) else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1], sys.argv[2]))
