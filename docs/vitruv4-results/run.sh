#!/usr/bin/env bash
# Ablation "full" with solver classification on CPS-2..CPS-8S, as experiments/ecmfa2027/C/combined/run.sh, on vitruv4-migration.
set -uo pipefail
OUT=${OUT:-/tmp/v4work/abl}
cd /workspace/uncertaintree-mode2-v4
for s in CPS2 CPS4 CPS5 CPS6 CPS7 CPS8 CPS8S; do
  timeout 5400 env MODE2_SKIP_CORE=1 nice -n 10 scripts/mvn.sh -o -Dtest=NoSuchTest -Dsurefire.failIfNoSpecifiedTests=false \
    -Dit.test=AblationITCase -Dmode2.ablation=full -Dmode2.ablation.scenarios=$s -Dmode2.ablation.classify=true \
    -Dmode2.solverPort=9600 verify > $OUT/$s.log 2>&1
  echo "$s exit $?" >> $OUT/status.txt
  cp target/ablation-full.json $OUT/ablation-full-$s.json 2>/dev/null
  cp target/mode2-result-$s-ablation-full.json $OUT/ 2>/dev/null
done
echo done >> $OUT/status.txt
