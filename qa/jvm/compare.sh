#!/usr/bin/env bash
# Usage: qa/jvm/compare.sh <source-dir-of-version> <v096|v097> <out-dir>
set -euo pipefail
SRC="$1"; VER="$2"; OUT="$3"; HERE="$(cd "$(dirname "$0")" && pwd)"
rm -rf "$OUT"; mkdir -p "$OUT"
FILES=()
for n in SmartMix StudioAudio LiveMixer ClickTrack Pcm PcmStream Loudness TruePeakLimiter Mastering MonitorMix DriftEstimate Wav Storage; do
  [ -f "$SRC/$n.java" ] && FILES+=("$SRC/$n.java")
done
javac -nowarn -d "$OUT" "${FILES[@]}" "$HERE/$VER/ExportPath.java" "$HERE/QaCompare.java" 2>&1 | grep -v "^Picked up" || true
java -cp "$OUT" com.jammi.studio.QaCompare 2>&1 | grep -v "^Picked up"
java -Xmx192m -cp "$OUT" com.jammi.studio.QaCompare memory 2>&1 | grep -v "^Picked up"
