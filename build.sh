#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
BT="$SDK/build-tools/${BUILD_TOOLS:-34.0.0}"
PLAT="$SDK/platforms/android-33"
ANDROID="$PLAT/android.jar"
CAR="$PLAT/optional/android.car.jar"
OUT="dist/StarRange.apk"
mkdir -p build dist
TMP="$(mktemp -d "$PWD/build/run.XXXXXXXX")"
trap 'rm -rf "$TMP"' EXIT
mkdir -p "$TMP"/{classes,dex}
"$BT/aapt2" compile --dir res -o "$TMP/res.zip"
"$BT/aapt2" link -I "$ANDROID" --manifest AndroidManifest.xml --java "$TMP" -o "$TMP/base.apk" "$TMP/res.zip"
javac --release 8 -encoding UTF-8 -cp "$ANDROID:$CAR" -d "$TMP/classes" src/com/sgmwstarlight/starrange/*.java "$TMP/com/sgmwstarlight/starrange/R.java"
(cd "$TMP/classes" && jar cf "$TMP/app.jar" .)
"$BT/d8" --lib "$ANDROID" --lib "$CAR" --min-api 25 --output "$TMP/dex" "$TMP/app.jar"
(cd "$TMP/dex" && zip -q "$TMP/base.apk" classes.dex)
"$BT/zipalign" -f 4 "$TMP/base.apk" "$TMP/aligned.apk"
KEYDIR="${STARRANGE_KEYS:-$HOME/.android/StarRange}"
(
  umask 077
  mkdir -p "$KEYDIR"
  if [[ ! -e "$KEYDIR/release.p12" ]]; then
    if [[ -e "$OUT" ]]; then
      echo "缺少与已有 APK 对应的签名。请先恢复 $KEYDIR 或为新安装另设输出目录。" >&2
      exit 1
    fi
    openssl rand -hex 26 > "$KEYDIR/pass"
    keytool -genkeypair -keystore "$KEYDIR/release.p12" -storetype PKCS12 -storepass:file "$KEYDIR/pass" -alias starrange -keyalg RSA -keysize 3072 -validity 10950 -dname "CN=StarRange"
  fi
)
"$BT/apksigner" sign --ks "$KEYDIR/release.p12" --ks-pass "file:$KEYDIR/pass" --v4-signing-enabled false --out "$TMP/signed.apk" "$TMP/aligned.apk"
"$BT/apksigner" verify "$TMP/signed.apk"
mv "$TMP/signed.apk" "$OUT"
(cd dist && shasum -a 256 StarRange.apk > SHA256SUMS && shasum -a 256 -c SHA256SUMS)
cat dist/SHA256SUMS
