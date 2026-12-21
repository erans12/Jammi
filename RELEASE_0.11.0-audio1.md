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

## Not verified on the phone (yet)
1. A real guitar take at the owner's normal level through MIC: no flat tops, sound judged by ear vs Take 10.
2. Low-frequency noise of MIC vs Raw (a short noise snapshot suggested more 50–100 Hz on MIC; single 0.2 s window, inconclusive).
3. Headphone sync with MIC reaching *Ready to record*; an overdub aligned by ear.
