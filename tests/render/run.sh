#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/../.."
D="${1:?用法：./tests/render/run.sh <车机IP:端口> [--pages|--bars]}"
adb_unit() { adb -s "$D" "$@"; }
PKG=com.sgmwstarlight.starrange.screencheck
ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
BT="$ANDROID_HOME/build-tools/34.0.0"
SDK="$ANDROID_HOME/platforms/android-33/android.jar"
S="src/com/sgmwstarlight/starrange"
mkdir -p build
T=$(mktemp -d "$PWD/build/check.XXXXXXXX")
trap 'rm -rf "$T"' EXIT
mkdir "$T/classes" "$T/dex"
"$BT/aapt2" link -I "$SDK" --manifest tests/render/AndroidManifest.xml -o "$T/test.apk"
javac --release 8 -encoding UTF-8 -cp "$SDK" -d "$T/classes" "$S"/{RecentEnergy,Reading,Sample,RangeModel,EnergyHistory,BatteryFlow,GaugeView,SideGauge,StatusContext,BarVisibility,Dashboard,MileageUi,Overlay,BluetoothCalls,Journey,SummaryPage,EnergyPage,EnergyChart}.java tests/render/ScreenCheck.java tests/render/BarCheck.java tests/render/VoiceCheck.java
(cd "$T/classes" && jar cf "$T/check.jar" .)
"$BT/d8" --lib "$SDK" --min-api 29 --output "$T/dex" "$T/check.jar"
(cd "$T/dex" && zip -q "$T/test.apk" classes.dex)
keytool -genkeypair -keystore "$T/key.p12" -storepass passphrase -keyalg RSA -dname "CN=ScreenCheck" -validity 1 -alias check
"$BT/apksigner" sign --ks "$T/key.p12" --ks-pass pass:passphrase "$T/test.apk"
adb_unit shell dumpsys activity service com.sgmwstarlight.starrange/.RangeService | grep -q 'gear=10 '
if adb_unit shell pm list packages "$PKG" | grep -q "$PKG"; then exit 1; fi
adb_unit install "$T/test.apk"
trap 'adb_unit uninstall "$PKG"; rm -rf "$T"' EXIT
ONLY=()
[[ "${2:-}" != "--pages" ]] || ONLY=(-e only pages)
report=$(adb_unit shell am instrument -w ${ONLY[@]+"${ONLY[@]}"} "$PKG/com.sgmwstarlight.starrange.ScreenCheck")
echo "$report"
grep -q 'result=rendered' <<< "$report"
mkdir -p preview/pages
for page in summary energy-trip energy-charge energy-empty settings touch-trip touch-charge; do
  for tone in night day; do
    (
      adb_unit exec-out run-as "$PKG" cat "files/$page-$tone.png" > "$T/$page-$tone.png"
      file "$T/$page-$tone.png" | grep -q '1832 x 912'
      cp "$T/$page-$tone.png" "preview/pages/$page-$tone.png"
    ) &
  done
done
wait
[[ "${2:-}" != "--pages" ]] || exit 0
adb_unit exec-out run-as "$PKG" cat files/states.png > "$T/states.png"
file "$T/states.png" | grep 'PNG image'
mkdir -p preview
cp "$T/states.png" preview/states.png
adb_unit exec-out run-as "$PKG" cat files/sidebar-levels.png > "$T/sidebar-levels.png"
file "$T/sidebar-levels.png" | grep '880 x 1120'
cp "$T/sidebar-levels.png" preview/sidebar-levels.png
if command -v swift >/dev/null && [[ "$(uname -s)" == Darwin ]]; then
  for prefix in "" "sidebar-"; do
    adb_unit exec-out run-as "$PKG" cat "files/${prefix}frames.zip" > "$T/${prefix}frames.zip"
    unzip -q "$T/${prefix}frames.zip" -d "$T/${prefix}frames"
    swift tests/render/Preview.swift "$T/${prefix}frames" "$T/${prefix}charging.gif"
    cp "$T/${prefix}charging.gif" "preview/${prefix}charging.gif"
  done
fi
if [[ "${2:-}" == "--bars" ]]; then
  snapshot=$(adb_unit shell 'lshal debug android.hardware.automotive.vehicle@2.0::IVehicle/default | grep -E "prop = (557842502|557842531|559940320),"')
  for pair in '557842502 10' '557842531 0' '559940320 0.000000'; do
    echo "$snapshot" | grep "prop = ${pair% *}, .status = AVAILABLE," | tail -1 | grep -Fq "[1]{${pair#* }}"
  done
  adb_unit shell 'dumpsys window | grep mCurrentFocus' | grep -q 'com.sgmw.launcher/'
  adb_unit shell 'dumpsys audio | grep "Actual mode"' | grep -q 'MODE_NORMAL'
  adb_unit shell am start -W -n "$PKG/.BarCheck"
  adb_unit shell 'for i in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15; do
    echo "=== $i"
    dumpsys window displays | grep -E "^ *InsetsSource type=ITYPE_(STATUS_BAR|NAVIGATION_BAR|EXTRA_NAVIGATION_BAR) " | head -3
    dumpsys activity service com.sgmwstarlight.starrange/.RangeService | grep "visible="
    dumpsys window windows | grep -A 16 -E "Window #.*(StarRangeGauge|StarRangeBatteryRail|StarDashStatusIcon)" |
      grep -E "Window #.*(StarRangeGauge|StarRangeBatteryRail|StarDashStatusIcon)|mViewVisibility"
    sleep 0.62
  done'
fi
