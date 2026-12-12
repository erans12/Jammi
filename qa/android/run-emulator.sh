#!/usr/bin/env bash
# Runs inside the emulator job. Prints QA| lines from the harness and a stability report for the real app.
set -u
B=build-qa; OUT=qa-out; mkdir -p $OUT
adb logcat -c
adb install -r $B/qa.apk >/dev/null && adb install -r $B/app.apk >/dev/null
for p in com.jammi.qa com.jammi.studio; do adb shell pm grant $p android.permission.CAMERA; adb shell pm grant $p android.permission.RECORD_AUDIO; adb shell pm grant $p android.permission.BLUETOOTH_CONNECT; done
echo "QA|ENV|INFO|$(adb shell getprop ro.product.model | tr -d '\r') api $(adb shell getprop ro.build.version.sdk | tr -d '\r') abi $(adb shell getprop ro.product.cpu.abi | tr -d '\r') memoryClass $(adb shell getprop dalvik.vm.heapgrowthlimit | tr -d '\r') / heapsize $(adb shell getprop dalvik.vm.heapsize | tr -d '\r')"
# ---- Part 1: engine harness ----
adb logcat -v time JammiQA:I AndroidRuntime:E *:S > $OUT/qa-log.txt &
LC=$!
adb shell am start -n com.jammi.qa/com.jammi.studio.QaActivity >/dev/null
for i in $(seq 1 120); do
  if grep -q "|SHOT|READY" $OUT/qa-log.txt 2>/dev/null && [ ! -f $OUT/shot1.done ]; then sleep 3; adb exec-out screencap -p > $OUT/overlay-preview.png; touch $OUT/shot1.done; fi
  grep -q "QA|DONE|" $OUT/qa-log.txt 2>/dev/null && break
  sleep 5
done
sleep 2; kill $LC 2>/dev/null
adb pull /sdcard/Android/data/com.jammi.qa/files/qa $OUT/device-files >/dev/null 2>&1
echo "=========== QA RESULTS ==========="; grep -o "QA|.*" $OUT/qa-log.txt
grep -q "QA|DONE|" $OUT/qa-log.txt || echo "QA|DONE|FAIL|harness did not finish within 10 min"
grep -A10 "FATAL EXCEPTION" $OUT/qa-log.txt | head -24
# ---- Part 1b: real workflow (record, keep, overdub, preview, export), restart, 0.9.6 project ----
# ANR reports Android filed during one mode (dropbox keeps the reason and every thread's stack, also when the process was killed)
anr_count() { adb shell dumpsys dropbox --print data_app_anr 2>/dev/null | grep -c ' data_app_anr ('; }
anr_report() { # mode entries-before
  adb shell dumpsys dropbox --print data_app_anr 2>/dev/null | tr -d '\r' > $OUT/$1-anr.txt
  awk -v skip="$2" '/ data_app_anr \(/{n++} n>skip' $OUT/$1-anr.txt > $OUT/$1-anr-new.txt
  local c; c=$(grep -c ' data_app_anr (' $OUT/$1-anr-new.txt); ANRNEW=$c; echo "QA|ANR-$1|INFO|$c ANR report(s) filed during this mode"
  [ "$c" -gt 0 ] || return 0
  grep -E "^(Process|Subject|Foreground): " $OUT/$1-anr-new.txt | head -12 | sed "s/^/QA|ANR-$1|INFO|/"
  awk '/^"main"/{f=1} f{print; if(++k>=30) exit}' $OUT/$1-anr-new.txt | sed "s/^/QA|ANR-$1-main|INFO|/"
}
# A system app's ANR dialog from an earlier part (design7 run 48670712843: "Pixel Launcher isn't responding", shown before error
# dialogs were hidden) stays on screen, covers every later screenshot and holds input focus; hiding error dialogs only stops new
# ones. Its app is closed so the dialog goes (Android clears a process's error dialogs when it dies; the launcher restarts as needed).
clear_sys_dialogs() { # label
  # (the dialog is a window of its own; mCurrentFocus kept naming the launcher activity while it was shown, run 48675421418)
  local k f p
  for k in 1 2 3; do
    f=$(adb shell dumpsys window windows | grep -m1 -oE '(Application Not Responding|Application Error): [^ }]+' | tr -d '\r')
    if [ -z "$f" ]; then echo "QA|SYS-DIALOG-$1|INFO|no system error dialog on screen"; return 0; fi
    p=${f#*: }; p=${p%%:*}
    echo "QA|SYS-DIALOG-$1|INFO|'$f' on screen -> force-stop $p"
    adb shell am force-stop "$p"; sleep 3
  done
}
run_mode() { # mode timeout-seconds
  adb shell am force-stop com.jammi.qa; sleep 1
  case $1 in design*) clear_sys_dialogs $1;; esac
  local A0; A0=$(anr_count)
  adb logcat -c
  adb logcat -v time JammiQA:I JammiDiag:I AndroidRuntime:E AudioFlinger:W AudioTrack:W AudioRecord:W AudioSystem:W audio_hw_generic:W APM_AudioPolicyManager:W CCodec:W MediaCodec:W Codec2Client:W ActivityManager:W *:S > $OUT/$1-log.txt &
  local LC=$!
  adb shell am start -n com.jammi.qa/com.jammi.studio.QaActivity --es mode $1 >/dev/null
  # the system's focused window once a second (design modes: Preview's camera close + a pending FocusEvent made input ANRs)
  local FS=""; case $1 in design*) ( while true; do adb shell 'echo $(date +%T) $(dumpsys window | grep -m1 mCurrentFocus=) $(dumpsys window windows | grep -m1 -oE "Application (Not Responding|Error): [^ }]+")' 2>/dev/null; sleep 1; done ) > $OUT/$1-focus.txt & FS=$!;; esac
  local shots=0
  for i in $(seq 1 $(( $2 / 2 ))); do
    n=$(grep -c "|SHOT|READY|" $OUT/$1-log.txt 2>/dev/null); n=${n:-0}
    while [ "$shots" -lt "$n" ]; do shots=$((shots+1)); name=$(grep "|SHOT|READY|" $OUT/$1-log.txt | sed -n "${shots}p" | sed 's/.*READY|//' | tr -d '\r'); sleep 1; adb exec-out screencap -p > "$OUT/$1-$name.png"; done
    grep -q "E2E-DONE-$1" $OUT/$1-log.txt 2>/dev/null && break
    sleep 2
  done
  sleep 1; kill $LC 2>/dev/null
  if [ -n "$FS" ]; then kill $FS 2>/dev/null; tr -d '\r' < $OUT/$1-focus.txt | awk '{f=$0; sub(/^[^ ]+ /,"",f); if(f!=p){print; p=f}}' | head -60 | sed "s/^/QA|FOCUS-$1|INFO|/"; fi
  echo "=========== $1 ==========="; grep -o "QA|.*" $OUT/$1-log.txt | grep -v "|SHOT|"
  if ! grep -q "E2E-DONE-$1" $OUT/$1-log.txt; then echo "QA|E2E-DONE-$1|FAIL|did not finish in $2 s"
    # evidence for a hang: Java stacks of the harness process (main and Jammi threads) and the codec / ANR lines
    P=$(adb shell pidof com.jammi.qa | tr -d '\r'); adb root >/dev/null 2>&1; sleep 2; adb wait-for-device
    [ -n "$P" ] && adb shell debuggerd -j $P > $OUT/$1-stacks.txt 2>&1
    awk '/^"main"/,/^$/' $OUT/$1-stacks.txt | head -40 | sed "s/^/QA|HANG-$1-main|INFO|/"
    grep -E '^"(Jammi|GL|Stage|review|Compositor)' -A12 $OUT/$1-stacks.txt | head -60 | sed "s/^/QA|HANG-$1-thread|INFO|/"
    grep -E "CCodec|MediaCodec|Codec2|ANR in" $OUT/$1-log.txt | tail -20 | sed "s/^/QA|HANG-$1-log|INFO|/"
    grep -A10 "ANR in" $OUT/$1-log.txt | grep ActivityManager | head -12 | sed "s/^/QA|HANG-$1-anr|INFO|/"
  fi
  anr_report $1 "$A0"
  # 0.11 camfix: camera releases and opens (closer queue times, waits before open / Preview / export, timeouts)
  echo "--- camera release / open events ($1) ---"; grep -o "JammiDiag.*" $OUT/$1-log.txt | grep -E '"area":"camera"' | grep -E '"event":"(close-|open-|opened-after)' | cut -c1-260 | tail -40
  grep -A8 "FATAL EXCEPTION" $OUT/$1-log.txt | head -20
  # every take's end: capture summary (reads, error), encoder result and the registered take / video verdict (camfix run 4: a take
  # without video whose reason had scrolled out of the shorter dumps)
  echo "--- take endings ($1) ---"; grep -o "JammiDiag.*" $OUT/$1-log.txt | grep -E '"area":"take","event":"(video|registered)"|"area":"capture","event":"(summary|video-started)"|"area":"encoder","event":"(start|finish)"|"area":"camera","event":"failed"|"area":"app","event":"stop-all"' | sed -E 's/"alignment":.*"alignOffsetMs"/"alignOffsetMs"/' | cut -c1-560 | tail -80
  echo "--- diagnostics ($1) ---"; grep -o "JammiDiag.*" $OUT/$1-log.txt | cut -c1-400 | head -25; echo "--- composition / export events ($1) ---"; grep -o "JammiDiag.*" $OUT/$1-log.txt | grep -E '"area":"(export|composition|encoder)"|"error"' | grep -v visual-sync | cut -c1-400 | tail -60; echo "--- audio health / calibration / input analysis ($1) ---"; grep -o "JammiDiag.*" $OUT/$1-log.txt | grep -E '"event":"(audio-health|underrun|buffer|aligned|summary|input-analysis|ceiling-detected|stage|mediastore|complete-shown|session-done)"' | cut -c1-500 | tail -60; echo "--- audio framework warnings ($1) ---"; grep -E " [WE]/(Audio|audio|APM)" $OUT/$1-log.txt | cut -c1-300 | head -40
}
# A/B only: four takes in a row (2.5 s and 5.5 s each), then stop
run_mode multitake 600
run_mode multitake7 900
echo "QA|AB-DONE|INFO|$(grep -o 'versionName="[^"]*"' AndroidManifest.xml)"
exit 0
run_mode e2e1 420
run_mode e2e2 480
run_mode legacy 1500
# 0.11 camfix: leave/return cycles, a recording interrupted by leaving, rapid camera reopening, Preview rounds and more takes; the
# camera is released off the main thread, so no ANR may be filed (design8b: input ANR from onPause closing the camera, 5.3-5.4 s).
ANRNEW=-1; run_mode lifecycle 600
echo "QA|L-00-no-anr|$([ "$ANRNEW" = "0" ] && echo PASS || echo FAIL)|ANR reports filed by Android during the lifecycle mode: $ANRNEW"
# 0.11 minimal UI: every surface at the default width, at 360 dp, and at 390 dp with large fonts.
# A system app's ANR (design7 run: "Pixel Launcher isn't responding") left its dialog over every screenshot; ANRs are
# still counted from logcat (APP-03), so error dialogs are hidden before the screenshots. With dialogs hidden Android kills an
# app that has an ANR instead of asking: the harness's own input ANR (Preview's ~5.4 s camera close on the main thread while a
# FocusEvent was pending) then ended a design mode early; Workflow waits for the window's focus before Preview (D-05).
adb shell settings put global hide_error_dialogs 1; sleep 1
# the setting is read on the next configuration change: apply one now, so a new system ANR during the design modes is not shown
adb shell wm density 421; sleep 2; adb shell wm density reset; sleep 3
run_mode design 300
adb shell wm density 480; sleep 3; run_mode design360 300
adb shell wm density 443; adb shell settings put system font_scale 1.3; sleep 3; run_mode design390 300
adb shell wm density reset; adb shell settings put system font_scale 1.0; sleep 2
adb pull /sdcard/Android/data/com.jammi.qa/files/qa $OUT/device-files-e2e >/dev/null 2>&1

# ---- Part 2: real app stability ----
adb shell am force-stop com.jammi.qa; sleep 2 # the QA app must not keep exporting in the background while the real app is measured
adb logcat -c; adb logcat -v time > $OUT/app-log.txt &
LC=$!
AA0=$(anr_count)
adb shell am start -n com.jammi.studio/.MainActivity >/dev/null; sleep 6
adb exec-out screencap -p > $OUT/app-start.png
adb shell monkey -p com.jammi.studio --throttle 200 --pct-syskeys 0 --pct-appswitch 0 -s 42 600 > $OUT/monkey.txt 2>&1
echo "QA|APP-01-monkey|INFO|$(grep -c 'Events injected' $OUT/monkey.txt) run finished; $(tail -3 $OUT/monkey.txt | tr '\n' ' ')"
adb exec-out screencap -p > $OUT/app-after-monkey.png
# lifecycle torture: background / foreground / rotate x15
for i in $(seq 1 15); do adb shell input keyevent KEYCODE_HOME; sleep 1; adb shell am start -n com.jammi.studio/.MainActivity >/dev/null; sleep 1; done
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; sleep 2; adb shell settings put system user_rotation 0; sleep 2
adb exec-out screencap -p > $OUT/app-after-lifecycle.png
sleep 2; kill $LC 2>/dev/null
PID=$(adb shell pidof com.jammi.studio | tr -d '\r')
echo "QA|APP-02-alive|$([ -n "$PID" ] && echo PASS || echo FAIL)|process after monkey+lifecycle: ${PID:-dead}"
CR=$(grep -c "FATAL EXCEPTION" $OUT/app-log.txt); ANR=$(grep -c "ANR in com.jammi.studio" $OUT/app-log.txt); grep "ANR in" $OUT/app-log.txt | head -5 | sed "s/^/QA|APP-03a-anr-lines|INFO|/"; grep -A6 "ANR in com.jammi.studio" $OUT/app-log.txt | head -14 | sed "s/^/QA|APP-03b-anr-detail|INFO|/"
echo "QA|APP-03-crashes|$([ "$CR$ANR" = "00" ] && echo PASS || echo FAIL)|fatal exceptions=$CR ANRs=$ANR"
# Evidence for an ANR under monkey input (design8b run 48795598497: "Waited 5001ms for FocusEvent", no stack in the job log and the
# artifact host is not reachable from every reviewer's network): the app's own diagnostics just before it and the main thread's stack.
if [ "$ANR" != "0" ]; then
  awk '/JammiDiag/{buf[n++%14]=$0} /ANR in com.jammi.studio/{for(i=(n>14?n-14:0);i<n;i++)print buf[i%14]; exit}' $OUT/app-log.txt | cut -c1-300 | sed "s/^/QA|APP-03c-diag-before-anr|INFO|/"
  anr_report app "$AA0"
fi
grep -A12 "FATAL EXCEPTION" $OUT/app-log.txt | head -40
adb shell dumpsys meminfo com.jammi.studio 2>/dev/null | grep -E "TOTAL PSS|Java Heap|Native Heap|Graphics" | head -5 | sed 's/^/QA|APP-04-mem|INFO|/'
adb shell dumpsys gfxinfo com.jammi.studio 2>/dev/null | grep -E "Total frames|Janky" | sed 's/^/QA|APP-05-jank|INFO|/'

# ---- Part 3: install over with the release-signed APKs (same key as the owner's phone), data must survive ----
# upgrade/1.apk = the owner's current release, 2.apk = this build, 3.apk = the rollback build (qa/android/upgrade-tags.txt)
U=upgrade; D=/data/data/com.jammi.studio/files
if [ -f $U/1.apk ] && [ -f $U/2.apk ]; then
  adb root >/dev/null 2>&1; sleep 4
  adb uninstall com.jammi.studio >/dev/null 2>&1
  adb install $U/1.apk >/dev/null && echo "QA|UPG-00-install-old|PASS|$(adb shell dumpsys package com.jammi.studio | grep -m1 versionName | tr -d '\r ')" || echo "QA|UPG-00-install-old|FAIL|could not install $U/1.apk"
  adb shell am start -n com.jammi.studio/.MainActivity >/dev/null; sleep 6; adb shell am force-stop com.jammi.studio; sleep 1
  APPUID=$(adb shell stat -c %u $D 2>/dev/null | tr -d '\r')
  adb shell "echo '{\"name\":\"Upgrade check\",\"takes\":[],\"preset\":\"Room\",\"sharedStage\":true,\"sceneSlots\":3,\"sceneCuts\":[0,0.33,0.66,1]}' > $D/session-upgrade.json; head -c 1048576 /dev/urandom > $D/take-upgrade.pcm; chown $APPUID:$APPUID $D/session-upgrade.json $D/take-upgrade.pcm; restorecon $D/session-upgrade.json $D/take-upgrade.pcm" >/dev/null 2>&1
  FIRST=$(adb shell dumpsys package com.jammi.studio | grep -m1 firstInstallTime | tr -d '\r ')
  PCM=$(adb shell md5sum $D/take-upgrade.pcm | cut -d' ' -f1 | tr -d '\r')
  n=0
  for apk in $U/2.apk $U/3.apk; do
    [ -f $apk ] || continue; n=$((n+1))
    R=$(adb install -r $apk 2>&1 | tail -1 | tr -d '\r')
    VC=$(adb shell dumpsys package com.jammi.studio | grep -m1 -o "versionCode=[0-9]*" | tr -d '\r'); VN=$(adb shell dumpsys package com.jammi.studio | grep -m1 -o "versionName=[^ ]*" | tr -d '\r')
    NOW=$(adb shell dumpsys package com.jammi.studio | grep -m1 firstInstallTime | tr -d '\r ')
    adb shell am start -n com.jammi.studio/.MainActivity >/dev/null; sleep 7; adb exec-out screencap -p > $OUT/upgrade-$n.png
    ALIVE=$(adb shell pidof com.jammi.studio | tr -d '\r')
    P2=$(adb shell md5sum $D/take-upgrade.pcm | cut -d' ' -f1 | tr -d '\r'); J=$(adb shell cat $D/session-upgrade.json 2>/dev/null | tr -d '\r')
    ok=FAIL; [ "$R" = "Success" ] && [ "$NOW" = "$FIRST" ] && [ "$P2" = "$PCM" ] && echo "$J" | grep -q '"Upgrade check"' && [ -n "$ALIVE" ] && ok=PASS
    echo "QA|UPG-0$n-install-over|$ok|$R; $VC $VN; $NOW (was $FIRST, unchanged=$([ "$NOW" = "$FIRST" ] && echo yes || echo no)); recording md5 kept=$([ "$P2" = "$PCM" ] && echo yes || echo no); project file present=$(echo "$J" | grep -q '"Upgrade check"' && echo yes || echo no); app alive=${ALIVE:-no}"
    adb shell am force-stop com.jammi.studio
  done
  R=$(adb install -r $U/2.apk 2>&1 | tail -1 | tr -d '\r'); echo "QA|UPG-09-downgrade-refused|INFO|installing the lower versionCode over the rollback: $R (Android refuses a downgrade without uninstalling, which would delete the data; so a rollback ships with a higher versionCode)"
else echo "QA|UPG-00-install-old|INFO|release APKs not provided (qa/android/upgrade-tags.txt), install-over check skipped"; fi
# Design screenshots into the job log as well (the artifact storage host is not reachable from every reviewer's network).
SH=$(ls $OUT/design-*.png $OUT/upgrade-*.png $OUT/e2e1-*.png $OUT/e2e2-*.png $OUT/legacy-*.png $OUT/design360-{home,stage,mix-custom,tempo,scene-custom,export}.png $OUT/design390-{home,stage,mix-custom,tempo,scene-custom,export}.png 2>/dev/null); if [ -n "$SH" ]; then echo "QASHOTS-BEGIN"; tar czf - $SH | base64 -w 120; echo "QASHOTS-END"; fi
