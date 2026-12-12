#!/usr/bin/env bash
# Builds two throw-away, debug-signed APKs (never the release key): the unmodified app and the QA harness.
set -euo pipefail
cd "$(dirname "$0")/../.."
B=build-qa; rm -rf $B; mkdir -p $B
keytool -genkeypair -keystore $B/qa.jks -storepass qa-pass -keypass qa-pass -alias qa -keyalg RSA -keysize 2048 -validity 3 -dname "CN=qa" >/dev/null 2>&1
build() { # name manifest extra-src rename
  local n=$1 m=$2 extra=$3 ren=$4; mkdir -p $B/$n/classes $B/$n/gen $B/$n/dex
  "$ANDROID_BUILD_TOOLS/aapt2" compile --dir res -o $B/$n/res.zip
  local rn=""; [ -n "$ren" ] && rn="--rename-manifest-package $ren"
  "$ANDROID_BUILD_TOOLS/aapt2" link -o $B/$n/base.apk --manifest "$m" $rn -I "$ANDROID_PLATFORM_JAR" --java $B/$n/gen $B/$n/res.zip
  java -jar "$ECJ_JAR" -8 -nowarn -classpath "$ANDROID_PLATFORM_JAR" -d $B/$n/classes src/com/jammi/studio/*.java $extra $B/$n/gen/com/jammi/studio/R.java
  "$ANDROID_BUILD_TOOLS/d8" --lib "$ANDROID_PLATFORM_JAR" --min-api 31 --output $B/$n/dex $(find $B/$n/classes -name '*.class')
  cp $B/$n/base.apk $B/$n/u.apk
  python3 -c "import zipfile;z=zipfile.ZipFile('$B/$n/u.apk','a');z.write('$B/$n/dex/classes.dex','classes.dex')"
  "$ANDROID_BUILD_TOOLS/zipalign" -f 4 $B/$n/u.apk $B/$n/a.apk
  "$ANDROID_BUILD_TOOLS/apksigner" sign --ks $B/qa.jks --ks-pass pass:qa-pass --key-pass pass:qa-pass --out $B/$n.apk $B/$n/a.apk
}
build app AndroidManifest.xml "" ""
build qa qa/android/AndroidManifest.xml "qa/android/QaActivity.java qa/android/Workflow.java qa/android/QaCover.java" com.jammi.qa
ls -l $B/*.apk
