#!/bin/bash
# Builds nxr.apk with the Android command-line tools only (no Gradle).
# Needs: JDK 17 or newer on PATH (or JAVA_HOME), Android SDK with build-tools 35.0.0 and platform android-34.
#   ANDROID_SDK=/path/to/Android/Sdk ./build.sh
# Signing: set NXR_KEYSTORE and NXR_KEYPASS_FILE to use your own key; otherwise a throwaway test key is made.
set -e
[ -n "$JAVA_HOME" ] && export PATH=$JAVA_HOME/bin:$PATH
cd "$(dirname "$0")"
SDK=${ANDROID_SDK:-${ANDROID_HOME:-$HOME/Android/Sdk}}; BT=$SDK/build-tools/35.0.0; AJ=$SDK/platforms/android-34/android.jar
rm -rf out && mkdir -p out/gen out/cls
$BT/aapt2 compile --dir res -o out/res.zip
$BT/aapt2 link -o out/base.apk -I $AJ -A assets --manifest AndroidManifest.xml --java out/gen out/res.zip
javac -nowarn --release 8 -cp $AJ -d out/cls $(find src out/gen -name '*.java') 2>&1 | grep -v "^Note\|warning" || true
$BT/d8 --min-api 26 --lib $AJ --output out $(find out/cls -name '*.class')
cp out/base.apk out/app.apk && (cd out && zip -q app.apk classes.dex)
$BT/zipalign -f 4 out/app.apk out/aligned.apk
if [ -n "$NXR_KEYSTORE" ] && [ -f "$NXR_KEYSTORE" ]; then
  $BT/apksigner sign --ks "$NXR_KEYSTORE" --ks-pass file:"$NXR_KEYPASS_FILE" --out nxr.apk out/aligned.apk
else
  [ -f test.jks ] || keytool -genkeypair -keystore test.jks -storepass android -keypass android -alias k -keyalg RSA -keysize 2048 -validity 10000 -dname CN=nxr-test >/dev/null 2>&1
  $BT/apksigner sign --ks test.jks --ks-pass pass:android --out nxr.apk out/aligned.apk
fi
ls -l nxr.apk
