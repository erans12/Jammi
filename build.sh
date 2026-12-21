#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_PLATFORM_JAR:?Set ANDROID_PLATFORM_JAR to platform 35 android.jar}"
: "${ANDROID_BUILD_TOOLS:?Set ANDROID_BUILD_TOOLS to build-tools 35 directory}"
: "${ECJ_JAR:?Set ECJ_JAR to ecj 3.38.0 jar}"
mkdir -p build/classes build/gen build/dex
"$ANDROID_BUILD_TOOLS/aapt2" compile --dir res -o build/res.zip
"$ANDROID_BUILD_TOOLS/aapt2" link -o build/base.apk --manifest AndroidManifest.xml -I "$ANDROID_PLATFORM_JAR" --java build/gen build/res.zip
java -jar "$ECJ_JAR" -8 -nowarn -classpath "$ANDROID_PLATFORM_JAR" -d build/classes src/com/jammi/studio/*.java build/gen/com/jammi/studio/R.java
"$ANDROID_BUILD_TOOLS/d8" --lib "$ANDROID_PLATFORM_JAR" --min-api 31 --output build/dex build/classes/com/jammi/studio/*.class
cp build/base.apk build/unsigned.apk
python3 - <<'PY'
import zipfile
with zipfile.ZipFile('build/unsigned.apk','a') as z:z.write('build/dex/classes.dex','classes.dex')
PY
"$ANDROID_BUILD_TOOLS/zipalign" -f 4 build/unsigned.apk build/aligned.apk
VERSION=$(grep -o 'versionName="[^"]*"' AndroidManifest.xml | cut -d'"' -f2)
APK="Jammi-$VERSION.apk"
: "${JAMMI_KEYSTORE:?Set JAMMI_KEYSTORE to the signing keystore file}"
: "${JAMMI_KS_PASS:?Set JAMMI_KS_PASS}"
JAMMI_KS_PASS="$(printf %s "$JAMMI_KS_PASS" | LC_ALL=C tr -cd "[:graph:]")"
for candidate in "$JAMMI_KS_PASS" android; do
 if keytool -list -keystore "$JAMMI_KEYSTORE" -storepass "$candidate" >/dev/null 2>&1; then JAMMI_KS_PASS="$candidate"; break; fi
done
export JAMMI_KS_PASS
"$ANDROID_BUILD_TOOLS/apksigner" sign --ks "$JAMMI_KEYSTORE" --ks-pass env:JAMMI_KS_PASS --key-pass env:JAMMI_KS_PASS --out "$APK" build/aligned.apk
"$ANDROID_BUILD_TOOLS/apksigner" verify --verbose --print-certs "$APK"
python3 tests/test_audio.py "$ECJ_JAR"

python3 tests/test_metronome.py "$ECJ_JAR"

python3 tests/test_transport.py "$ECJ_JAR"

python3 tests/test_dsp.py "$ECJ_JAR"

python3 tests/test_live_mix.py "$ECJ_JAR"

python3 tests/test_latency.py "$ECJ_JAR"

python3 tests/test_stereo.py "$ECJ_JAR"

python3 tests/test_scene.py "$ECJ_JAR"

python3 tests/test_routes.py "$ECJ_JAR"

python3 tests/test_recovery.py "$ECJ_JAR"

python3 tests/test_versions.py "$ECJ_JAR"

python3 tests/test_routes_deferred.py "$ECJ_JAR"

python3 tests/test_video_timing.py "$ECJ_JAR"

python3 tests/test_regressions.py "$ECJ_JAR"
python3 tests/test_smartmix.py "$ECJ_JAR"
python3 tests/test_composition.py "$ECJ_JAR"
python3 tests/test_diagnostics.py "$ECJ_JAR"
python3 tests/test_diagnostics_save.py "$ECJ_JAR"
python3 tests/test_video_quality.py "$ECJ_JAR"
python3 tests/test_export_plan.py "$ECJ_JAR"
python3 tests/test_external_input.py "$ECJ_JAR"
python3 tests/test_monitor_mix.py "$ECJ_JAR"
python3 tests/test_click_level.py "$ECJ_JAR"
python3 tests/test_sync_digital.py "$ECJ_JAR"
python3 tests/test_sync_state.py "$ECJ_JAR"
python3 tests/test_headroom.py "$ECJ_JAR"
python3 tests/test_playback_level.py "$ECJ_JAR"
python3 tests/test_musical_alignment.py "$ECJ_JAR"
python3 tests/test_audio_evidence.py "$ECJ_JAR"
python3 tests/test_capture_quality.py "$ECJ_JAR"
python3 tests/test_audio_chain.py "$ECJ_JAR"
python3 tests/test_export_timeline.py "$ECJ_JAR"
python3 tests/test_camera_stage.py "$ECJ_JAR"
python3 tests/test_design.py "$ECJ_JAR"
python3 tests/test_camera_lifecycle.py "$ECJ_JAR"

# Numeric acceptance gate for the QA-report bugs (independent meters, see qa/jvm/QaCompare.java).
qa/jvm/compare.sh src/com/jammi/studio v097 build/qa-compare | tee build/qa-compare.txt
if grep -q "|FAIL|" build/qa-compare.txt; then echo "Numeric regression gate failed"; exit 1; fi
