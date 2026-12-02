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
for i in $(seq 1 90); do
  if grep -q "|SHOT|READY" $OUT/qa-log.txt 2>/dev/null && [ ! -f $OUT/shot1.done ]; then sleep 3; adb exec-out screencap -p > $OUT/overlay-preview.png; touch $OUT/shot1.done; fi
  grep -q "QA|DONE|" $OUT/qa-log.txt 2>/dev/null && break
  sleep 5
done
sleep 2; kill $LC 2>/dev/null
adb pull /sdcard/Android/data/com.jammi.qa/files/qa $OUT/device-files >/dev/null 2>&1
echo "=========== QA RESULTS ==========="; grep -o "QA|.*" $OUT/qa-log.txt
grep -q "QA|DONE|" $OUT/qa-log.txt || echo "QA|DONE|FAIL|harness did not finish within 7.5 min"
# ---- Part 2: real app stability ----
adb logcat -c; adb logcat -v time > $OUT/app-log.txt &
LC=$!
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
CR=$(grep -c "FATAL EXCEPTION" $OUT/app-log.txt); ANR=$(grep -c "ANR in" $OUT/app-log.txt)
echo "QA|APP-03-crashes|$([ "$CR$ANR" = "00" ] && echo PASS || echo FAIL)|fatal exceptions=$CR ANRs=$ANR"
grep -A12 "FATAL EXCEPTION" $OUT/app-log.txt | head -40
adb shell dumpsys meminfo com.jammi.studio 2>/dev/null | grep -E "TOTAL PSS|Java Heap|Native Heap|Graphics" | head -5 | sed 's/^/QA|APP-04-mem|INFO|/'
adb shell dumpsys gfxinfo com.jammi.studio 2>/dev/null | grep -E "Total frames|Janky" | sed 's/^/QA|APP-05-jank|INFO|/'
