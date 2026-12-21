# Jammi 0.11.0-audio1 (versionCode 53) — phone microphone records without the −5.5 dBFS clamp

Branch `claude/audio1`, on top of 0.11.0-sync1 (50) + the probe build 0.11.0-audio1-probe (52). Same package and key. No project format
change. Investigation: docs/AUDIO_INVESTIGATION_2026-12-20.md.

## Root cause (measured on the owner's Redmi Note 15 Pro+)
The `UNPROCESSED` input path of this phone flattens every peak at exactly ±17381 (−5.5 dBFS) before Android hands the audio to Jammi.
Jammi's own capture path adds nothing (AudioRecord shorts → journal bytes). All ten takes of 2026-12-20 (first layer and overdubs) clip.

Controlled headroom test 2026-12-21 (phone speaker, 1 kHz staircase, same stimulus for every source, effects off; results in
`~/Jammi-backups/2026-12-20-sync1-vc50/headroom2/`):
- Raw (UNPROCESSED) gain +21.5 dB, flat tops from the −15 dBFS step, peaks stuck at 17381; repeat run identical (+21.5 dB, −15 step).
- MIC / CAMCORDER / VOICE_PERFORMANCE: identical to each other, gain +16.9 dB, **no flat tops**, peaks up to 22954 (−3.1 dBFS);
  level per step tracks Raw at a constant −4.6 dB below the clamp, so no extra compression or AGC was found. Same 20 kHz bandwidth.
  → ≈ **+7 dB acoustic headroom** before any flattening (Raw's clamp = MIC 10300; MIC clean ≥ 22954).
- Voice (VOICE_RECOGNITION): +4.0 dB gain, clean, lower level.
- The −12 dB "pump" and the compression above the −30 step appear equally on every source: they are the phone speaker's own limit,
  not the inputs.

## Changes
1. Auto source on the **built-in phone microphone = MIC** (was UNPROCESSED). USB/wired inputs keep UNPROCESSED; headset mic keeps
   VOICE_COMMUNICATION; phones without UNPROCESSED keep VOICE_RECOGNITION; Developer choices unchanged.
2. **Calibration is keyed by input source** (`RecordingRoute.sourceTag`, `syncKey … #MIC`): a Headphone sync measured on Raw is not
   applied to MIC takes. Legacy sources keep the old (empty) tag, so their stored calibrations stay valid. After this update the phone
   mic needs one Headphone sync (on Bluetooth sync1 already asks for it per stream).
3. Developer "Source headroom test" (from build 52) stays.

## Verified (how)
- JVM: 34/34 `tests/test_*.py` (33 before + `test_headroom`), `qa/jvm/compare.sh … v097` 26 PASS / 0 FAIL, before and after.
- New guards in `tests/test_regressions.py` (audio1): fail on the sync1 code, pass now.
- Phone: headroom test above (build 52).

## Verified on the phone (2026-12-21, owner playing guitar, Redmi Buds 6 Play)
Release `v0.11.0-audio1-build43` (run 50814279866, CI tests + certificate passed), APK SHA-256 `ab45cbee…5931002b`; `adb install -r`
over 52: Success, firstInstallTime unchanged, all projects listed. Session "Session Dec 21 · 16:03", diagnostics
`Jammi-diagnostics-20261221-161332.txt`, original takes `Jammi-original-takes (2).zip` (copies in `~/Jammi-backups/2026-12-21-audio1/`).
- All 5 takes: `requestedSource` = `platformSource` = MIC, effects none; `inputVerdict` clean, 0 flat tops, no `ceiling-detected`.
  Peaks −3.1…−8.3 dBFS, up to 22820, i.e. above the old 17381 clamp.
- Independent analysis of Take 4 / Take 5 (MIC) vs 12-20 Take 2 / Take 10 (Raw): peak-to-p95 (50 ms RMS) 13.4 / 14.7 dB vs 8.2 / 7.5 dB,
  so the pick transients that Raw flattened survive (≈6 dB more crest). Longest identical-sample run 9 / 11 samples, all at |v| ≤ 1049
  (normal slow waveform), vs 52 / 49 on the clamp. Take 4 is played at about Take 10's acoustic level (p95 −18.7 dBFS on MIC = −14.1 on
  the Raw scale vs −13.0); on Raw 3135 of its samples would have been clamped (Take 10: 3153 at the ceiling). Take 5 was played ≈4 dB
  softer (367 samples would have been clamped).
- Pre-roll noise is room-dependent (Take 4 −44.6 / −37.6 dB, Take 5 −54.7 / −60.5 dB below / above 120 Hz): no fixed MIC hum.
- Sync with MIC: Headphone sync re-measured (new key), the delay moved +1.0 → −18.7 ms over 4 min (D3) and was trusted at probe 8
  (8 chirps heard, spread 0.02 ms). Takes 1–5 `same stream as the measurement`, `syncVerified` true, monitor stalls/missing 0,
  offset drift −1.1…+0.2 ms, no capture error.

## Not verified
1. Sound by ear: the owner's listening comparison of Take 4/5 against 12-20 Take 10.
2. Overdub alignment by ear / clap test with MIC (log values only).
3. One playback `audio-health` showed `underruns` 1 (not during a take); not investigated.
4. Emulator E2E run for this commit (no camera/preview/export/persistence code changed).
