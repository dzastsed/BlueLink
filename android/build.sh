#!/usr/bin/env bash
# Builds the Android APK with the plain Android SDK command-line tools (no Gradle, nothing downloaded).
#
#   ./build.sh              personal build: uses ../local/ artwork + keystore if present
#   DCR_PUBLIC=1 ./build.sh     public build: neutral placeholder icon only
#   KEYSTORE=... KS_PASS=... KEY_ALIAS=... ./build.sh   sign with your own release key
#
# Needs: Android SDK (platform + build-tools), a JDK 17+, Python 3 on PATH. Output: ../release/
set -euo pipefail
cd "$(dirname "$0")"
ROOT=".."
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$LOCALAPPDATA/Android/Sdk}}"
BT="$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)"
JAR="$(ls -d "$SDK"/platforms/android-* | sort -V | tail -1)/android.jar"
JDK="${JAVA_HOME:-$(ls -d "/c/Program Files/Eclipse Adoptium/jdk-"* | sort -V | tail -1)}"
JAVAC="$JDK/bin/javac"; JAVA="$JDK/bin/java"; KEYTOOL="$JDK/bin/keytool"
EXE=""; [ -f "$BT/aapt2.exe" ] && EXE=".exe"

VARIANT=public; [ -z "${DCR_PUBLIC:-}" ] && [ -f "$ROOT/local/ic_launcher_foreground.png" ] && VARIANT=personal
OUT=build; rm -rf $OUT; mkdir -p $OUT/classes $OUT/res "$ROOT/release"

cp -r res/. $OUT/res/
[ "$VARIANT" = personal ] && cp "$ROOT/local/ic_launcher_foreground.png" $OUT/res/mipmap-xxxhdpi/ic_launcher_foreground.png

"$BT/aapt2$EXE" compile --dir $OUT/res -o $OUT/res.zip
"$BT/aapt2$EXE" link $OUT/res.zip --manifest AndroidManifest.xml -I "$JAR" --min-sdk-version 29 --target-sdk-version 34 \
    --version-code 1 --version-name 1.0 -o $OUT/base.apk
"$JAVAC" --release 11 -Xlint:-options -cp "$JAR" -d $OUT/classes $(find src -name '*.java')
"$JAVA" -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --lib "$JAR" --min-api 29 --output $OUT $(find $OUT/classes -name '*.class')
python - <<PY
import zipfile
z = zipfile.ZipFile("$OUT/base.apk", "a", zipfile.ZIP_DEFLATED)
z.write("$OUT/classes.dex", "classes.dex"); z.close()
PY
"$BT/zipalign$EXE" -f -p 4 $OUT/base.apk $OUT/aligned.apk

if [ -n "${KEYSTORE:-}" ]; then   # your own release key
    KS="$KEYSTORE"; PASS="${KS_PASS:?set KS_PASS}"; ALIAS="${KEY_ALIAS:?set KEY_ALIAS}"
else                              # throw-away debug key, kept out of git
    mkdir -p "$ROOT/local"; KS="$ROOT/local/debug.keystore"; PASS=android; ALIAS=debug
    [ -f "$KS" ] || "$KEYTOOL" -genkeypair -keystore "$KS" -storepass $PASS -keypass $PASS -alias $ALIAS \
        -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=DCR Remote Debug"
fi
DEST="$ROOT/release/DCR-Remote-$VARIANT.apk"
"$JAVA" --enable-native-access=ALL-UNNAMED -jar "$BT/lib/apksigner.jar" sign --ks "$KS" --ks-pass pass:"$PASS" --key-pass pass:"$PASS" \
    --ks-key-alias "$ALIAS" --v4-signing-enabled false --out "$DEST" $OUT/aligned.apk 2>/dev/null
"$JAVA" --enable-native-access=ALL-UNNAMED -jar "$BT/lib/apksigner.jar" verify "$DEST" 2>/dev/null && echo "built + signature OK: $DEST"
