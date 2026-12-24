#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p build
T=$(mktemp -d "$PWD/build/tests.XXXXXXXX")
trap 'rm -rf "$T"' EXIT
javac --release 8 -encoding UTF-8 -d "$T" src/com/sgmwstarlight/starrange/{Sample,RangeModel,Reading,RecentEnergy,EnergyHistory,BatteryFlow,BarVisibility,TripLog,Journey,AdbShell}.java tests/RangeTest.java
java -cp "$T" com.sgmwstarlight.starrange.RangeTest "$@"
