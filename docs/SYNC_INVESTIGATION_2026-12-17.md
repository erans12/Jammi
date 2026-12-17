# Jammi precision sync investigation — engineering report (2026-12-17)

Build under test: 0.11.0-click1 (versionCode 49, commit 2bd4686). Device: Xiaomi Redmi Note 15 Pro+ (2510ERA8BG, Android 16),
Redmi Buds 6 Play (A2DP), phone microphone (UNPROCESSED). No production code was changed for this investigation.

Harnesses (reproducible, outside the app): `qa/sync/digital_timeline.py` (phase 3), `qa/sync/loopback_analysis.py` (phase 2).
Raw data (original take WAVs in the app's own ZIP exports, the JammiDiag log, result tables): `qa/sync/data/2026-12-17/`
(git-ignored, 52 MB; the ZIPs are also on the phone in Downloads/Jammi).

## 1. Summary

| Question | Answer (measured) |
|---|---|
| Is the internal digital timeline exact? | **Yes** for play-from-zero, recording (count-in on/off), 3 backing layers, 4-layer digital overdub and export: 0-1 sample at 77/90/120/137 BPM. **No** for Review resume/seek with the metronome on (defect D2). |
| With a fresh calibration in a settled Bluetooth stream, how good is the sync? | Residual −1.2 … −2.2 ms, sd ≤ 0.08 ms, P95 \|err\| ≤ 2.3 ms, drift ≤ 0.22 ms/min (5 takes × 60 s, 456 clicks). Meets every engineering target. |
| Does the calibration stay valid across stream restarts? | **No.** The unreported earbud delay changed by up to 48.8 ms between streams; takes recorded with the previous stream's value (STALE) were off by −41.6, +4.5, +33.2, −27.9 ms. Jammi applies them silently (defect D1). |
| Is the delay stable right after a stream starts? | **No.** In the first ~2 min after a stream (re)start the delay keeps falling: 4 of 5 fresh takes drifted −3.4 … −14.1 ms/min (defect D3). Takes ≥ 7 min after the start: +0.1 … +0.2 ms/min. |
| Do the Android timestamps follow these changes? | They track the large per-take start offset (round trip 653-833 ms, compensated to ±2 ms) but **not** the earbud's own changes: B1 drifted −14 ms/min acoustically while the timestamp offset moved +0.03 ms. Timestamp wobble of 2-3 ms inside a take was not real (acoustically flat). |

## 2. Confirmed defects

**D1 — Stale Bluetooth calibration is applied silently (high).** `capture()` applies `correction` whenever the route key was measured in this
app session; the STALE state is only logged and shown after the take. Measured: 4/4 STALE takes off by 4.5-41.6 ms (median \|err\| 30.5 ms).
Anything that pauses Jammi restarts the stream: Home, the notification shade, an assistant overlay, the system file picker used by every
"Save" in Jammi (this investigation's own ZIP export caused the owner's 15:56 take to be STALE). In playback the click and the take come out of
one AudioTrack (D2 aside, sample-exact), so the listener hears exactly this error between take 1 and the metronome — the owner's report.

**D2 — Review resume/seek shifts the metronome (medium, digital).** `MainActivity.java:284-297`: the backing reads `source=frame-prefix+LATENCY+startFrame`,
the click `clickFrame=frame+LATENCY-clickOrigin` with `clickOrigin=warmup=0` in `playAll(fromMs)`. Any start position that is not a whole number of
beats shifts the click by `startFrame mod beat` (measured up to 657 ms; 13 of 16 seek scenarios fail). Triggered by Review Pause→Play
(`reviewPlayFrom(holdMs)`) and dragging the seek bar while playing. Today's playbacks all started at 0 (log), so it did not cause the owner's report.

**D3 — The earbud delay settles for minutes after a stream start (high, acoustic).** Fresh-calibrated takes 77-123 s after a stream start:
B1 −14.1, B2 −3.4, B3 −4.7, B4 −7.1 ms/min (B5 +0.1). The 13:22 owner syncs (+0.04, −3.98, −8.75 ms at 9, 43, 85 s after the start) are the same
effect: the "8.8 ms in 76 s". A calibration taken early in a stream is a transient value; a take that starts at −1 ms ends 30 s later at −5 … −11 ms.

**D4 — "Previous takes" carries over to the next New jam (low, UX).** `newProject()` resets the metronome fields but not `backingLevel` /
`headphoneLevel` (observed: 0 % carried into new projects during this test; restored to 100 % afterwards).

**Code facts with unmeasured impact:** the calibration key (`RecordingRoute.calibrationKey`) does not include the audio source (Raw/Mic/
Performance/Camcorder); calibration uses its own `MODE_STATIC` AudioTrack while monitoring uses `MODE_STREAM` plus the separate keep-alive track;
`LatencyProbe` accepts 3 chirps up to 8 ms apart, takes the median and logs no per-chirp result or correlation score; `ClockEstimate` fixes the trim
from the first 6-32 timestamp pairs of a take (measured: correct not to follow the later wobble).

## 3. Measurements — acoustic loopback (production paths, no performer)

One earbud fixed at the phone microphone; 90 BPM, 4/4, count-in, Previous takes 0 % (no echo of earlier takes). Click located in the original
WAV by I/Q matched filtering against the exact ClickTrack waveform (self-test on a synthetic band-limited take: constant and drift recovered within
~0.1 ms and ~0.2 ms/min). Residual = arrival − (trimFrames + beatFrame(k)): where a perfectly timed performance lands (− = early).
Round trip = arrival − prefix − beatFrame(k) (output frame written → input frame captured, like calibration `totalMs`); applied = trim − prefix.

| Take | Epoch · since stream start | Calibration | Round trip | Applied | Residual median | sd | P95 \|e\| | max \|e\| | Drift ms/min | Begin / mid / end | Timestamp drift / range | Conf. |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| A2 (60 s) | 5 · 545 s | same stream | 767.61 | 769.83 | −2.23 | 0.08 | 2.30 | 2.32 | +0.22 | −2.26 / −2.21 / −2.05 | −2.40 / 2.69 | 0.98 |
| A3 (60 s) | 5 · 663 s | same | 715.44 | 717.21 | −1.77 | 0.04 | 1.84 | 1.87 | +0.12 | −1.81 / −1.76 / −1.71 | 0.00 / 3.67 | 0.98 |
| A4 (60 s) | 5 · 832 s | same | 653.61 | 655.13 | −1.51 | 0.07 | 1.62 | 1.86 | +0.17 | −1.58 / −1.51 / −1.46 | −3.04 / 3.46 | 0.96 |
| A5 (60 s) | 5 · 914 s | same | 724.72 | 726.06 | −1.34 | 0.04 | 1.41 | 1.45 | +0.11 | −1.38 / −1.34 / −1.28 | +0.11 / 4.21 | 0.97 |
| A6 (60 s) | 5 · 996 s | same | 833.27 | 834.44 | −1.17 | 0.04 | 1.23 | 1.25 | +0.11 | −1.20 / −1.16 / −1.12 | +0.08 / 1.19 | 0.98 |
| B1 fresh | 6 · 93 s | same | 784.49 | 792.67 | −8.17 | 2.12 | 11.27 | 11.44 | −14.08 | −5.63 / −8.17 / −10.64 | +0.03 / 2.54 | 0.97 |
| B2 STALE | 7 · 9 s | from 6 | 651.03 | 692.65 | **−41.61** | 1.06 | 43.38 | 43.44 | −7.01 | −40.37 / −41.61 / −42.84 | +0.04 / 0.42 | 0.97 |
| B2 fresh | 7 · 78 s | same | 657.47 | 657.75 | −0.28 | 0.55 | 1.28 | 1.31 | −3.37 | +0.02 / −0.28 / −1.24 | −0.48 / 1.97 | 0.97 |
| B3 STALE | 8 · 9 s | from 7 | 666.41 | 661.88 | **+4.54** | 0.64 | 5.95 | 6.06 | −4.04 | +5.54 / +4.51 / +4.20 | +0.04 / 0.53 | 0.97 |
| B3 fresh | 8 · 79 s | same | 657.43 | 658.31 | −0.89 | 0.75 | 2.31 | 2.44 | −4.67 | −0.20 / −0.89 / −1.87 | −2.48 / 3.10 | 0.98 |
| B4 STALE | 9 · 55 s | from 8 | 690.52 | 657.35 | **+33.17** | 1.86 | 36.28 | 36.66 | −12.54 | +35.56 / +33.17 / +31.24 | +0.04 / 1.94 | 0.97 |
| B4 fresh | 9 · 123 s | same | 708.61 | 712.21 | −3.59 | 1.04 | 5.20 | 5.43 | −7.06 | −2.44 / −3.59 / −4.91 | +0.36 / 3.82 | 0.98 |
| B5 STALE | 10 · 9 s | from 9 | 684.59 | 712.46 | **−27.87** | 0.84 | 28.58 | 28.61 | −5.37 | −26.69 / −27.87 / −28.53 | −0.44 / 0.75 | 0.96 |
| B5 fresh | 10 · 77 s | same | 681.50 | 682.17 | −0.67 | 0.04 | 0.74 | 0.75 | +0.14 | −0.69 / −0.67 / −0.64 | −0.39 / 0.52 | 0.98 |
| C1 | 11 · 98 s | same | 709.35 | 713.25 | −3.90 | 2.77 | 5.73 | 12.39 | −9.83 | −2.86 / −3.98 / −5.26 | +0.26 / 2.88 | 0.70 |

All values in ms. Medians over 40-92 clicks per take (A: 60 s, B/C: 30 s); no click missed except C1 (6) — C1/C2 had low correlation (earbud
likely moved), so the acoustic playback-path test (C2, playback of C1 re-recorded: −16.8 ms, confidence 0.54) is **inconclusive**. Take A1 (80 s)
was archived by an accidental retake and is not in the export.

Headphone sync measurements (same session): epoch 5 −8.15 (289 s after start), −14.94, −14.96, −14.58 (362-417 s), −15.83 (1085 s);
epoch 6 +33.00; 7 −11.81; 8 −8.54; 9 +17.94; 10 −10.79; 11 +14.69. Between-stream range 48.8 ms. Within the settled epoch 5: 1.25 ms over 11 min.

## 4. Root cause of the owner's observations

| Observation | Cause (evidence) |
|---|---|
| Sync "sometimes larger, sometimes smaller" | Each Bluetooth stream has its own earbud delay (−15.8 … +33.0 ms); takes after a restart use the old value silently (D1: −42 … +33 ms); early in a stream the delay is still moving (D3). |
| 8.8 ms change in 76 s within one stream | D3: measured 9-85 s after the stream started. |
| Take 1 audibly off the metronome in playback, before take 2 | The 15:56 take was STALE (stream restarted by the ZIP save picker at 15:50). Playback reproduces the take's residual exactly. Claps: median −44 ms vs −11 … −17 ms with fresh calibration. |
| Better after balancing levels | Musical, not timing: the louder click (A+B) made the reference audible. |

## 5. Hypotheses not verified

- Mechanism of D3: earbud (A2DP sink) jitter buffer adapting after a stream start. Duration beyond ~2 min, and whether other earbuds do it, unknown.
- The settled in-stream residual of −1.2 … −2.2 ms is a small constant bias (static calibration track vs streaming monitor track, or chirp vs click group delay). Not separated.
- Audio source changes reuse a calibration: latency differences between sources unmeasured.
- Passive acoustic monitoring through earbud leakage while worn: not measured; likely too weak at normal volume. Needs a feasibility test first.
- Results are for one phone and one earbud model.

## 6. Recommended architecture (no step until approved)

1. **No silent stale timing (fixes D1).** Record per take the stream epoch and the calibration state. A take recorded without a calibration from
   its own stream is "timing unverified"; the UI says **Quick calibration required** before recording, never a trusted state.
2. **Post-take calibration, non-destructive.** Because the delay belongs to the stream, a quick probe measured later *in the same stream* can re-time
   every take of that stream by changing only `trimFrames` (originals untouched; new per-take fields with `opt*` defaults). This removes the need to
   calibrate before every take: calibrate when convenient, all takes of that stream are corrected.
3. **Fewer stream restarts.** Keep the keep-alive running while Jammi's own system dialogs (save picker, share sheet) are in front, release it only
   when Jammi really leaves (onStop + timeout). Today every "Save" restarts the stream.
4. **Settled-stream check (D3).** Start the stream as soon as the Record screen opens; a calibration is trusted only when two probes ≥ 20 s apart
   agree within 1 ms (≈ 5 s of probing in total); otherwise **Checking synchronization**. Measure how long settling lasts on more devices.
5. **Calibration confidence.** 6-8 chirps instead of 3, per-chirp delay and correlation logged, accept only when the spread is ≤ 1 ms.
6. **Fix D2** (click origin must include `startFrame`), gated by `qa/sync/digital_timeline.py` turned into a test.
7. **Route identity** includes the audio source; one persistent `MODE_STREAM` engine shared by keep-alive, calibration probe and monitoring
   (largest change; only if measurement shows the static/stream bias matters — current bias ≤ 2.2 ms).
8. **Not recommended now:** adaptive resampling (settled drift ≤ 0.22 ms/min, ten times below target); continuous timestamp-based correction
   (timestamp wobble of 2-3 ms was not real; real earbud changes were invisible to timestamps).

User states: **Ready to record** (calibration from this stream, settled) · **Checking synchronization** (probing / settling) ·
**Quick calibration required** (stream restarted, no measurement) · **Connection unstable** (probe spread too large, route changes).

## 7. Feasibility against the targets

| Target | Status on this device |
|---|---|
| Digital alignment within one sample | Met except D2 (fixable, deterministic). |
| Median \|error\| ≤ 3 ms | Met in a settled stream with a fresh calibration (1.2-2.2 ms). Not met with STALE (30 ms) or early-stream takes (up to 8 ms). |
| P95 \|error\| ≤ 5 ms | Met settled (≤ 2.3 ms); not met early-stream (up to 11.3 ms) or STALE. |
| Drift ≤ 2 ms/min | Met settled (≤ 0.22); not met in the first ~2 min of a stream (up to 14 ms/min). |
| No silently applied stale calibration | Not met (D1). |

## 8. Regression prevention and rollback

- Turn `qa/sync/digital_timeline.py` into `tests/test_sync_digital.py` once D2 is fixed (fails today, by design).
- Extend `tests/test_musical_alignment.py` with a stale-stream case that must refuse a trusted state, and a settling case.
- The loopback procedure (`qa/sync/loopback_analysis.py`, one earbud at the mic, ~25 min, fully driven over ADB) becomes the phone acceptance
  test for every sync change: report per take as in section 3.
- Rollback: every change in small commits on top of `2bd4686`; versionCode only increases (a rollback is a rebuild of older code with a higher
  versionCode); new per-take timing fields are additive (`opt*` defaults), originals are never rewritten.

## 9. Test artefacts left on the phone

Projects "Session Dec 17 · 16:22", "16:47", "16:52", "17:00" (loopback test jams) and the ZIPs `Jammi-loopback-*.zip`,
`Jammi-original-takes-click1.zip`, `Jammi-original-takes-stale1555.zip` in Downloads/Jammi. Nothing was deleted.
