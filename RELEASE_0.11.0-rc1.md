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
4. rc1's own acoustic loopback residual: Take 5 was recorded on rc1 but not exported or analysed (testing stopped by the owner).
   The identical audio3 code was measured (see the audit).

## Release
- GitHub Actions run #47 (id 50847567151), branch `claude/audio1`, commit a7edb76 → release `v0.11.0-rc1-build47`:
  https://github.com/erans12/Jammi/releases/tag/v0.11.0-rc1-build47
- APK: https://github.com/erans12/Jammi/releases/download/v0.11.0-rc1-build47/Jammi-0.11.0-rc1.apk
  (475,606 bytes, SHA-256 `5cc00061ebcc3360769f922b1319c9eee6cbc722d526d887551e50895d4274ad`).
- Signing certificate read from the APK's v2 and v3 signature blocks: `C2C351FC…471877` (the release key; CI checked it too).
  `classes.dex` differs from audio3's only in the two version strings.
- Rollback checkpoint: branch `checkpoint/stable-0.11.0-rc1` = a7edb76 on GitHub, plus the release tag. Rollback path: docs/ROLLBACK.md.

## Verified on the phone (2026-12-21 18:42–18:51)
- `adb install -r` over audio3: Success (Android accepts an update only with the same key); versionCode 56, versionName 0.11.0-rc1,
  firstInstallTime 2026-11-15 18:31:14 unchanged; diagnostics `app start` version 0.11.0-rc1.
- Projects: every session read from the list before the install (47 entries, a partial read) is listed afterwards with the same layer
  count; the complete list afterwards has 61 distinct name/layer entries with 87 layers.
- Session Dec 21 · 16:03 → Play all: `playback level` trimDb +2.92, `cached:true ms:0`, mix peak −4.92 dBFS (Smart Mix on, as found),
  underruns 0, video seeks 0, 11 clock back-steps of at most 35 ms (sync1: 10–11, 31–39 ms).
- Headphone sync on a new Bluetooth stream: the first run's probes moved −1.04 → −8.31 ms in the stream's first 6 minutes and probe 5
  was rejected (5 of 8 test sounds heard); the second run settled at −8.71 / −9.12 ms. A 30 s MIC loopback take (Take 5 of the test
  session; platform source MIC, same-stream calibration, timestamp offset drift 0.06 ms) was recorded.
- **Testing was stopped by the owner** during the export of Take 5, so its loopback residual was not measured. The stopped export may
  have left Jammi's Export sheet or the save picker open, or saved `Jammi-syncAB-rc1-20261221.zip` in Download/Jammi; this was not checked.
