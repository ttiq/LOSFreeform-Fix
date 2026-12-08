#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
command -v gradle >/dev/null || { echo 'Install Gradle 8.13 and JDK 17 first.' >&2; exit 1; }
bash tests/run.sh
gradle --no-daemon :app:assembleDebug
python3 package.py
