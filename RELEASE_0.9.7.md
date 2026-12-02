# Jammi 0.9.7

Based on the independent QA report for 0.9.6. Every item below has a measured test (qa/jvm/QaCompare.java,
tests/test_regressions.py, qa/android/QaActivity.java on an Android 14 emulator).

## Sound
- Unity gain staging: the fixed -6 dB in the mixer is gone; a track at gain 1.0 plays and exports at its recorded level.
- Export mastering: BS.1770-4 loudness measurement, one static gain toward -14 LUFS, two-stage true-peak lookahead
  limiter at -1 dBTP (with margin), TPDF dither. Very dynamic material keeps its dynamics and may end slightly below -14.
- New effects: 8-line FDN reverb (Room ~0.8 s, Hall ~1.8 s RT60) with a usable level, per-track sends follow the
  master Room/Hall, tempo-synced ping-pong delay (dotted eighth), soft-knee glue compressor, tilt-EQ "Warm".
- Headphone mix: separate levels for previous takes, click and overall headphones; click no longer drowns the takes.

## Sync
- AAC encoder priming is measured on the device and removed: audio no longer lags the picture by ~43 ms.
- Microphone clock drift is measured over the whole take and applied to the video timing (preview and export).

## Reliability
- No 3-minute cap: takes up to 30 minutes, clean stop with a message at the limit or when storage runs low;
  recording refuses to start with less than ~400 MB free.
- Takes are memory-mapped from disk and exports are streamed: memory use no longer grows with project length.
- Journal fsync moved off the microphone thread.

## Still needs a real phone
Microphone/Bluetooth behaviour, camera image quality, heat and battery, fsync timing on flash, AAC alignment in
non-Android players, mastering speed on slower phones.
