# Jammi 0.11.0-audio3 (versionCode 55) — Review/Play gain without the start delay

On top of 0.11.0-audio2 (54). Same package and key, no project format change. Recording, overdub monitoring and export unchanged.

## Found on the phone with audio2 (2026-12-21 16:46, Session Dec 21 · 16:03, `Jammi-diagnostics-20261221-164710.txt`)
- Review/Play gain as designed: `playback level` trimDb **+2.92 dB** with Smart Mix off and on (JVM measurement: +2.9 dB),
  mix peak −4.92 dBFS, `recording:false`, underruns 0.
- **Start delay:** the first Play after a mix change waited **446 / 543 ms** (`cached:false`) while the mix peak was scanned:
  audio2 measured ahead of time only when takes were missing measurements, and `LiveMixer.render` computes cos/sin/sqrt per take
  per frame.
- With the metronome on, the limiter touched −0.61 dB once (a click on top of a peak; the click is not part of the export).
  The same thing happened before audio2 (owner's Review 16:12: −0.14 dB with trim 0).

## Change
- `MonitorMix.mixPeakDb` (pure Java): Dry sums the takes with precomputed pan coefficients. That is bit-exact, because Dry passes
  through StudioAudio untouched and LiveMixer starts at its target gains and pans. Other presets render through LiveMixer with the
  3 s effect tail, as before. 2 real one-minute layers: 13 ms instead of 78 ms on the Mac.
- The scan runs ahead of time in the background when a session opens, when the mixer or a take's channel sheet closes, and after a
  new take. It is shared with Play through one FutureTask, never runs during a recording or capture, runs at background priority,
  and is logged as `playback mix-peak` (ms, layers, preset).

## Verified (how)
- `tests/test_playback_level.py` extended (fails on audio2): fast Dry peak == LiveMixer render bit for bit (gains, manual and Smart
  pans, offsets, muted take); Room/Hall/Echo/Warm through LiveMixer incl. tail; a stop during capture returns NaN (not cached);
  guards for the prefetch hooks, background priority, no prefetch during capture, a shared scan.
- 35/35 `tests/test_*.py`, gate 26 PASS / 0 FAIL.

## Verified on the phone (2026-12-21 17:10–17:12, build #46, APK SHA-256 `ae4ee657…ed1c`, `Jammi-diagnostics-20261221-171201.txt`)
- Installed with `adb install -r` over audio2, versionCode 55, firstInstallTime 2026-11-15 unchanged, projects listed.
- Session Dec 21 · 16:03 loaded → `playback mix-peak` 183 ms in the background (peak −4.92 dBFS, Dry) → Play all: `cached:true`, `ms:0`,
  trimDb +2.92 (Smart Mix on).
- Smart Mix off, mixer closed → prefetch 147 ms → Play: `cached:true`, `ms:0`, trimDb +2.92. Smart Mix on, Play 0.3 s after closing
  the mixer: `cached:true`, `ms:0`. limiterMinDb 0 and underruns 0 in all three runs (output: phone speaker). Smart Mix left on as found.

## Not verified on the phone
1. The owner's listening check with the Buds: Review louder (+2.9 dB), clean, no level jump. Review is still ≈3.4 dB under the export
   (−17.5 vs −14.1 LUFS); closing that gap needs limiting (against the owner's rule) or more headphone volume.
2. Long or many-layer sessions with a non-Dry preset: the LiveMixer scan is ≈3× slower than Dry. It runs in the background, and a
   Play during that scan waits for it.
