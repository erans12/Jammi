# Jammi 0.11.0-rc1 (versionCode 56) — sprint release of the audio3 code

The sprint's release: the 0.11.0-audio3 code (commit 3163547) unchanged, with only the version raised (versionCode 55 → 56, name
0.11.0-rc1 in the manifest and the two in-app strings). Same package `com.jammi.studio`, same release key, no project format change.
Nothing new was added at this stage.

## What the sprint contains (since sync1, versionCode 50)
- **sync1** (50): Bluetooth sync states, settled-stream calibration, re-timing of unverified takes (RELEASE_0.11.0-sync1.md).
- **audio1** (53): the phone microphone records with `MIC` instead of `UNPROCESSED`. The Xiaomi raw path clamps at ±17381 (−5.5 dBFS);
  MIC is linear with ≈ +7 dB more acoustic headroom. Calibrations are kept per source (RELEASE_0.11.0-audio1.md).
- **audio2** (54): Review/Play raises a quiet MIC mix with one transparent whole-mix gain, limited by the measured mix peak
  (−2 dBFS, at most +12 dB, never per take). Recording, overdub monitoring and export are unchanged (RELEASE_0.11.0-audio2.md).
- **audio3** (55): that peak is measured ahead of time in the background, so Play starts without a wait (RELEASE_0.11.0-audio3.md).

## Verified (how)
- Code: `git diff 3163547` shows only the version strings (AndroidManifest.xml, MainActivity version log + routing text) plus docs and
  the offline QA tool `qa/sync/GridTiming.java` (not part of the APK).
- Tests before and after the version raise: 35/35 `tests/test_*.py`, `qa/jvm/compare.sh … v097` 26 PASS / 0 FAIL
  (`test_diagnostics` checks that the in-app version strings match the manifest).
- Sync audit sync1 → audio3 on the phone (docs/SYNC_AUDIT_2026-12-21.md): acoustic loopback with the audio3 code, overdub residual
  |median| ≤ 2.33 ms and P95 ≤ 2.40 ms (sync1 baseline ≤ 2.23 / ≤ 2.30 ms); MIC and Raw input latency equal within ±0.3 ms; the four
  loopback takes clean (flat tops 0). Preview start and clock health unchanged against sync1.
- Recording quality (audio1, phone, 2026-12-21): MIC = CAMCORDER = VOICE_PERFORMANCE linear without flat tops up to 22954;
  `tests/test_headroom.py` and the audio1 block of `tests/test_regressions.py` guard the source choice and the per-source calibration keys.
- Review level (audio2/3, phone): +2.92 dB with Smart Mix off and on, `cached:true ms:0`, limiter 0, underruns 0
  (`tests/test_playback_level.py`).
- Release build and phone installation: see "Release" below.

## Not verified on the phone
1. **The owner's reported synchronization regression is pending real-world listening verification.** It was not reproduced by
   measurement (see the audit); what exactly is heard (layers, picture against sound, against the click, growing) is still open.
2. The owner's listening judgement of the Review level (≈ 3.4 dB under the export by design: closing that needs limiting).
3. Picture against sound measured acoustically (clap test) with MIC; external inputs (RØDE Wireless PRO, neck mic, USB) and other earbuds.

## Release
Built by `build-apk.yml` from branch `claude/audio1` (workflow_dispatch). Tag, links, APK SHA-256 and the phone installation check are
added after the build (docs/ROLLBACK.md lists the rollback path).
