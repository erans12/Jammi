#!/bin/bash
# Precision sync investigation: ADB driver used for the acoustic loopback run of 2026-12-17 (docs/SYNC_INVESTIGATION_2026-12-17.md).
# Drives Jammi only (taps on Jammi's own screens); one earbud rests at the phone microphone. Source it, then call the functions:
#   SERIAL=<adb serial> OUT=<results dir> source qa/sync/loopback_adb.sh
#   adb -s $SERIAL logcat -T 1 -s JammiDiag > $LOG &     # keep the Jammi diagnostics stream running (LOG defaults to $OUT/jammidiag.log)
#   sync1; take 60; restart_stream; export_zip Jammi-loopback-A.zip
# Screen coordinates are for the Redmi Note 15 Pro+ (1280x2772, density 3.25) and Jammi 0.11.0-click1; re-check them with `shot NAME`
# on another device or build. Analyse the exported WAVs with qa/sync/loopback_analysis.py.
: "${SERIAL:?set SERIAL to the adb serial of the phone}"; : "${OUT:?set OUT to a results directory}"
ADB=${ADB:-$HOME/Library/Android/sdk/platform-tools/adb}; LOG=${LOG:-$OUT/jammidiag.log}; S=$OUT/shots; mkdir -p "$S"; touch "$LOG"
a(){ "$ADB" -s "$SERIAL" "$@"; }
# screenshot + UI text dump of the current Jammi screen
shot(){ a exec-out screencap -p > "$S/$1.png"; a shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; a exec-out cat /sdcard/ui.xml > "$S/$1.xml"
 python3 -I - "$S/$1.xml" <<'PY'
import re,sys;x=open(sys.argv[1]).read()
for m in re.finditer(r'<node [^>]*>',x):
  n=m.group(0); t=re.search(r' text="([^"]*)"',n).group(1); d=re.search(r'content-desc="([^"]*)"',n).group(1); b=re.search(r'bounds="([^"]*)"',n).group(1)
  if t or d: print(repr(t)[:90],'|',d[:40],b)
PY
}
ui_has(){ a shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; a exec-out cat /sdcard/ui.xml | grep -q "$1"; }
waitfor(){ local n0=$(wc -l < "$LOG") t=0; while [ $t -lt $2 ]; do if tail -n +$((n0+1)) "$LOG" | grep -q -E "$1"; then tail -n +$((n0+1)) "$LOG" | grep -E "$1" | tail -1 | cut -c1-400; return 0; fi; sleep 1; t=$((t+1)); done; echo "TIMEOUT $1"; return 1; }
done_dialog(){ ui_has 'text="DONE"' && { a shell input tap 1053 1660; sleep 1; }; }           # "Headphone delay measured" dialog
keep_sheet(){ ui_has 'Keep · next layer' && { a shell input tap 640 1990; sleep 2; }; }        # "Take saved" sheet
close_review(){ ui_has 'text="Close"' && { a shell input tap 640 2433; sleep 2; }; done_dialog; }
# Headphone sync once (sheet -> Measure headphone delay), waits for the result in the log
# Jammi 0.11.0-sync1: on Bluetooth media one Headphone sync is 2-9 probes 20 s apart (until two agree within 1 ms), so wait for the
# final status event (Ready, Connection unstable, failed or cancelled), not the first "measured" probe; the result dialog's Done may move.
sync1(){ done_dialog; a shell input tap 796 2508; sleep 2; a shell input tap 640 1874; waitfor 'calibration","event":"status"' 240; sleep 1; done_dialog; }
# One take: Record, wait for the video to start, record SECS seconds after the prefix, Stop, wait until registered.
# Turn "Shared scene" off in the test project first, or a full scene opens "Try another performance" and a tap there replaces a take.
take(){ local secs=$1; keep_sheet; done_dialog; local n0=$(wc -l < "$LOG"); a shell input tap 639 2290
 local t=0; until tail -n +$((n0+1)) "$LOG" | grep -q '"video-started"'; do sleep 0.5; t=$((t+1)); [ $t -eq 16 ] && { keep_sheet; done_dialog; a shell input tap 639 2290; }; [ $t -gt 60 ] && { echo "no video-started"; return 1; }; done
 sleep $((secs+4)); a shell input tap 639 2290
 t=0; until tail -n +$((n0+1)) "$LOG" | grep -q '"take","event":"registered"'; do sleep 1; t=$((t+1)); [ $t -gt 40 ] && { echo "no registered"; return 1; }; done
 tail -n +$((n0+1)) "$LOG" | grep -E '"aligned"|"summary"|"registered"|"underrun"|clock-moved' | cut -c60-330; sleep 2; keep_sheet; close_review; }
# New Bluetooth stream: Home, then back to Jammi (the keep-alive stops on pause and starts a new epoch on resume); waits for the camera
restart_stream(){ local n0=$(wc -l < "$LOG"); a shell input keyevent KEYCODE_HOME; sleep 4; a shell monkey -p com.jammi.studio -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
 local t=0; until tail -n +$((n0+1)) "$LOG" | grep -q '"fps-range"'; do sleep 1; t=$((t+1)); [ $t -gt 20 ] && break; done; sleep 3; tail -n +$((n0+1)) "$LOG" | grep -o '"keepalive-[a-z]*","epoch":[0-9]*' | tr '\n' ' '; echo; }
cycle(){ echo "== $1 stale"; take 30; echo "== $1 sync"; sync1; echo "== $1 fresh"; take 30; }
# Export → Developer · original take audio · ZIP → save as NAME in Downloads/Jammi, pull and unpack into $OUT/NAME.d (also restarts the stream)
export_zip(){ local name=$1; keep_sheet; close_review
 ui_has 'original take audio' || { a shell input tap 1176 236; for i in 1 2 3 4 5 6 7 8; do sleep 1; ui_has 'original take audio' && break; done; }
 a shell input tap 640 2099; for i in 1 2 3 4 5 6 7 8 9 10; do sleep 1; ui_has 'text="SAVE"' && break; done
 ui_has 'text="SAVE"' || { echo "no picker"; return 1; }
 a shell input tap 584 2541; sleep 1; a shell input keyevent KEYCODE_MOVE_END; for i in $(seq 1 30); do a shell input keyevent KEYCODE_DEL; done; a shell input text "$name"; sleep 1
 shot zz >/dev/null; local y=$(python3 -I -c "import re;x=open('$S/zz.xml').read();m=re.search(r'text=\"SAVE\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"',x);print((int(m.group(2))+int(m.group(4)))//2)"); a shell input tap 1091 $y; sleep 6
 mkdir -p "$OUT/$name.d"; a pull "/sdcard/Download/Jammi/$name" "$OUT/$name.d/" >/dev/null && (cd "$OUT/$name.d" && unzip -o -q "$name" && cut -c1-80 analysis.txt); }
# "Previous takes" level as shown in the Metronome sheet (sheet must be open)
prev_level(){ a shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; a exec-out cat /sdcard/ui.xml | grep -o 'Previous takes · [0-9]*%' | grep -o '[0-9]*'; }
