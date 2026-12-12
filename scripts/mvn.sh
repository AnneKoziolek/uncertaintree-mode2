#!/usr/bin/env bash
# Maven for this repository with the Mode-2 JDK (21 since 2026-11-09) and the separate Maven
# repository of this branch (vitruv4-migration: /workspace/.m2-v4, a copy of the Bell stack's .m2-bell
# plus Vitruvius 4.0.2 and VitruvOCL), e.g.  scripts/mvn.sh verify   or   scripts/mvn.sh -Dit.test=Mode2EngineITCase#scenarioCps3 verify
# MODE2_JAVA_HOME and MODE2_REPO override the defaults.
set -euo pipefail
cd "$(dirname "$0")/.."
export JAVA_HOME="${MODE2_JAVA_HOME:-/opt/microsoft-jdk-21.0.10}"
export PATH="$JAVA_HOME/bin:$PATH"
# The Mode-2 core (core/, Vitruvius-independent) is installed first, unless MODE2_SKIP_CORE=1.
# The brake case on Vitruvius 4 (brakecase-v4/) is installed with it.
REPO="${MODE2_REPO:-/workspace/.m2-v4}"
if [ "${MODE2_SKIP_CORE:-0}" != 1 ]; then
    mvn -B -q -Dmaven.repo.local="$REPO" -f core/pom.xml install
    mvn -B -q -Dmaven.repo.local="$REPO" -f brakecase-v4/pom.xml install -DskipTests
fi
exec mvn -B -Dmaven.repo.local="$REPO" "$@"
