# Jammi 0.10.1 — clean overdub monitoring, audio/sync/export evidence, export completion screen (GitHub Release `v0.10.1-build16`, versionCode 26)

Answers the 0.10.0 real-device QA report (Redmi Note 15 Pro+, Dec 8–9) and the owner's clarification that the
**export sounds good but the overdub headphone mix distorts**. Installs over 0.10.0 (same ID, same key, versionCode 26);
project JSON unchanged (no new or renamed keys; new settings live in app preferences).

## What changed, compared with 0.10.0

### P0 audio — overdub monitoring (root cause found and fixed, measured)
* **Root cause:** the live headphone mix sent the raw sum of the previous takes straight into the monitor limiter.
  The export lowers the summed mix to −14 LUFS *before* its limiter. With 3+ takes at the phone's take level
  (−5.5 dBFS peaks) the monitor limiter cut 4–7 dB continuously: THD+N −12 … −23 dB in monitoring versus ≈ −80 dB in the
  export of the same project (`tests/test_monitor_mix.py`, 1–6 takes).
* **Fix:** `MonitorMix.backingTrim` gain-stages the previous takes to the export's loudness (estimated from the takes'
  measured LUFS, only ever lowers). After the fix monitoring measures ≈ −84 dB THD+N for 1–6 takes, limiter idle.
  The export chain is unchanged (same measurements before/after).
* Headphone playback buffer raised to ≥ 160 ms (was ≈ 42 ms) against camera/GL/GC pauses; alignment uses audio
  timestamps, so timing is unaffected.
* New per-playback evidence: `playback audio-health` (underruns, slow render blocks, max/avg render time, buffer,
  limiter minimum gain, backing trim, output device, call mode) and `playback underrun` events.

### P0 audio — the identical −5.5 dBFS ceiling (investigated, not yet explained)
* `AudioStats`: detects flat tops at the take's extreme even below full scale (the 0.10.0 counter only counted ≥ 32700).
  Used live while recording (red meter + message), at take registration (`take levels` with verdict, ± peaks, flat tops,
  top-10% histogram) and for every take of a loaded project (`take input-analysis`) — old projects too.
* Chain THD+N tests (sine, multitone, two-take sum, transients): raw/dry mix/Smart Mix ≈ −93 dB, master ≈ −79 dB (dither
  floor at −14 LUFS, no harmonics), limiter never flat-tops. A waveform clamped at 17381 measures −16 dB and is detected.
* Developer test mode: **Export → Developer · original take audio · ZIP** (untouched, untrimmed PCM as WAV + analysis.txt)
  and **Microphone & sync → Developer · audio source** (Raw / Mic / Camcorder / Voice) to locate the ceiling on the phone.

### P0 sync
* Root cause of "playbackWorking=false, outputHead 0/−1, aligned=true": `stopAll()` flushes the AudioTrack before the
  capture thread wrote its summary, so those were after-Stop values. Monitoring health is now sampled during the take
  (`monitorHeadMaxWhileRecording`, `monitorStalls`, `monitorMissing`); after-stop values are labelled as such.
* Every take names its alignment method (`audio-timestamps`, `FALLBACK start times …`, …) with confidence (`alignSpreadMs`),
  offset, correction and trim components; a `capture aligned` event is logged at the moment of alignment.
* Preview clock: no longer runs ahead on the wall clock while the audio route starts (the 489 ms backsteps); a real
  mid-playback stall continues from the stalled position.
* Calibration: a cancellation (e.g. Jammi left the screen) is recorded with its reason, shown, and offered again on return;
  the sync sheet shows the last status; calibration errors are logged as `calibration`, not `playback`.

### P0 export
* Per-stage timing (`ExportTimeline`): master-analysis, open-clips, video-frames (with fps), video-finish, audio-render-mux,
  verify — in `export stage` events and in `session-done`.
* **Completion screen:** preview, **Save to Gallery** (MediaStore Movies/Jammi, size verified, partial copies removed),
  **Share**, Save as file…, Export again, Close. The last export can be reopened from the Export sheet.
* Failures open a dialog (reason, Try again, Share diagnostics) instead of a short message.
* An export interrupted by Android (process ended) is reported on the next start with its stage and percent.

### P1
* Metronome: Play/Stop inside the sheet; tempo, beats and level change while it plays.
* Preview: a take that reached its end logs `clip-ended`, not `clip-stalled`; active vs idle compositor fps.
* Camera: the scene look is stored only after AE/AWB converge (take start waits ≤ 600 ms); exposure, ISO, AE/AWB state,
  compensation and WB gains logged per take; real AE-compensation brightness slider + Reset + Measure light again.
* Smooth scene: compact "✦ Smooth seams" tool control; blend screen labelled After / Before.

### Plans for approval (not implemented)
* `docs/SHARED_STAGE_ARCHITECTURE.md` — performers sharing one room without columns (clean-plate mattes incl. instruments,
  depth order, overlap), Android performance, validation plan; the current compositor stays until validated.
* `docs/PLANS_0.11.md` — UX redesign concepts/screen map/journey, professional Smart Mix, native 4K, USB stereo.

## Verified (how)
* JVM: 23 test files pass (new: `test_audio_chain`, `test_monitor_mix`, `test_export_timeline`; extended: latency,
  transport, regressions); numeric gate `qa/jvm/compare.sh … v097`: 25 PASS / 0 FAIL.
* Emulator E2E run 14 (957d418): 76 PASS / 0 FAIL — new: completion screen, per-stage timing, Gallery save via MediaStore
  (size verified); 4-take Preview 4/4 moving. Run 15 (eed28d1, released code): 79 PASS / 0 FAIL, 0 crashes, 0 ANRs;
  camera refused to store an unsettled look (AE `SEARCHING`).
* Signed build `v0.10.1-build16`: certificate SHA-256 C2C351FC…71877, package `com.jammi.studio`, versionCode 26,
  all tests and the gate passed in CI.

## Not verified on the phone (the emulator cannot show these)
* That the overdub headphone mix now sounds clean on the Redmi (the root cause is measured in the JVM; real ears decide).
* Underrun counts and render times on the phone during overdub with camera + overlay running.
* The origin of the 17381 ceiling (needs the raw ZIP export and the audio-source A/B on the phone).
* Camera look after AE/AWB settle and the brightness slider (the emulator camera is fake).
* Export benchmarks at 30 / 60 / 120 s with repeats; Gallery save and Share on HyperOS.
* Calibration cancellation flow on the phone.

## Not done in this release (and why)
* Shared stage without columns, UX redesign, professional Smart Mix, 4K, USB stereo: proposals for owner approval first.
