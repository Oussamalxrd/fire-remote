#!/usr/bin/env bash
# Builds build/FireKeys-<version>.apk without Gradle: aapt2 -> javac -> d8 -> zipalign -> apksigner.
# Needs JDK 17+, zip, Android build-tools 34.0.0 and platform android-30. Set ANDROID_HOME if the SDK isn't in ~/android-sdk.
#
# Signing: put your key in firekeys/keystore.properties (gitignored):
#   storeFile=my.keystore      (relative to this folder)
#   storePassword=...
#   keyAlias=...
# Without it, a throwaway debug.keystore is made on the first build and reused after that.
set -euo pipefail
cd "$(dirname "$0")"

SDK="${ANDROID_HOME:-${ANDROID_SDK:-$HOME/android-sdk}}"
BT="$SDK/build-tools/34.0.0"
JAR="$SDK/platforms/android-30/android.jar"
VERSION="$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' AndroidManifest.xml)"
OUT="build/FireKeys-$VERSION.apk"

rm -rf build && mkdir -p build/res build/gen build/classes build/dex

"$BT/aapt2" compile --dir res -o build/res/res.zip
"$BT/aapt2" link -o build/base.apk -I "$JAR" --manifest AndroidManifest.xml \
  --java build/gen build/res/res.zip

javac --release 8 -nowarn -Xlint:-options -encoding UTF-8 -classpath "$JAR" -d build/classes \
  $(find src build/gen -name '*.java')

"$BT/d8" --min-api 25 --lib "$JAR" --output build/dex $(find build/classes -name '*.class')

cp build/base.apk build/unsigned.apk
(cd build/dex && zip -q ../unsigned.apk classes.dex)
"$BT/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk

prop() { sed -n "s/^$1=//p" keystore.properties | tr -d '\r'; }
if [ -f keystore.properties ]; then
  STORE="$(prop storeFile)"; ALIAS="$(prop keyAlias)"; KS_PASS="$(prop storePassword)"
else
  STORE=debug.keystore; ALIAS=debug; KS_PASS=android
  [ -f "$STORE" ] || keytool -genkeypair -keystore "$STORE" -storepass "$KS_PASS" -keypass "$KS_PASS" \
    -alias "$ALIAS" -keyalg RSA -keysize 2048 -validity 36500 -dname "CN=FireKeys debug" >/dev/null 2>&1
fi
export KS_PASS
"$BT/apksigner" sign --ks "$STORE" --ks-pass env:KS_PASS --ks-key-alias "$ALIAS" \
  --out "$OUT" build/aligned.apk
"$BT/apksigner" verify "$OUT"
echo "Built: $(pwd)/$OUT"
