#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
javac --release 11 -d "$T" app/src/main/java/io/github/losfreeformfix/LaunchPolicy.java tests/PolicyTest.java
java -cp "$T" io.github.losfreeformfix.PolicyTest
