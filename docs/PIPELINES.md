# Jammi pipelines (state at 0.9.8, commit c454b0d)

This file describes how data flows today. It describes the current code, not a proposal for what it
should be. All audio inside Jammi is **48 kHz, 16-bit**. Recorded takes are mono; the mix is stereo.

```
            ┌─────────────── record (MainActivity.capture) ───────────────┐
 mic ──► AudioRecord ──► CaptureJournal (.pcm on disk, append-only) ──► Take.file / Take.data (Pcm, mmap)
 camera ─► VideoCapture ─► CaptureEncoder (H.264 MP4) ─► VideoProbe ─► Take.video, videoLeadMs, videoScale
 backing ◄── LiveMixer(previous takes) + ClickTrack ──► MonitorMix ──► AudioTrack (headphones)
            └──────────────────────────────────────────────────────────────┘
 preview:  LiveMixer ─► AudioTrack ; AudioTrack clock ─► SessionVisuals.sync() ─► MediaPlayer per take
 export:   LiveMixer ─► Mastering ─► PcmStream ─► AAC ┐
           MediaExtractor/decoder per take ─► GL (Composition) ─► H.264 encoder ┴► MediaMuxer ─► MP4
```

## 1. Audio capture

- **Entry point:** `MainActivity.capture()`. It runs on its own audio-priority thread, entered from
  `begin()` after the count-in.
- **Route:** `RecordingRoute` prepares the phone microphone (default), a wired headset or a Bluetooth
  headset microphone. Bluetooth uses communication mode / `setCommunicationDevice`, with a compatibility
  fallback to `startBluetoothSco` (0.9.4). The route actually in use is checked against
  `AudioRecord.getRoutedDevice()`. Jammi never silently falls back to the phone microphone when the headset
  was chosen.
- **Audio source:** `UNPROCESSED` when the phone declares support
  (`PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED`), otherwise `VOICE_RECOGNITION`. Bluetooth uses
  `VOICE_COMMUNICATION`. Jammi disables AGC, noise suppression and echo cancellation where it can.
  `InputReport` logs what the platform really applied: source, device format, silenced state, active
  pre-processing effects and microphones. The user sees this under **Microphone → Recording details**.
- **Persistence:** samples are appended to a journal file. `fsync` runs on its own thread about once a
  second. If the app dies, `recoverCaptures()` imports the journal as a recovered take.
- **Limits** (`Storage`): a take can last up to 30 minutes. Recording refuses to start with less than
  400 MB free and stops cleanly below 150 MB. The budget is about 2.1 MB per second of take.
- **Per-take statistics** are computed on the capture thread after Stop: `SmartMix.loudness`
  (K-weighted, gated) and `SmartMix.levels` (peak, clipped samples, noise floor at the 10th percentile of
  100 ms RMS). They are saved as `lufs` and `noiseFloorDb`, with −999 meaning unknown. Projects from
  before 0.9.8 are measured in the background by `measureMissing()`.
- **Timing:** `ClockEstimate` takes the median of several `AudioRecord` timestamps. Acoustic calibration
  (`LatencyProbe`, eight chirps since sync1; a probe is accepted only with ≥ 6 chirps heard and all delays within 1 ms) measures the
  output→input latency per route and device pair. On Bluetooth media outputs Headphone sync repeats the probe until two probes of the
  same keep-alive stream, ≥ 20 s apart, agree within 1 ms (`SyncState`); only then is the stream "Ready to record", and only then
  are the takes of that stream re-timed (trim and video lead, originals untouched; per-take `syncStream`/`syncRoute`/`syncCorrection`/
  `syncVerified`/`retimedFrames`). The
  calibration key is in `syncKey()` (route-v5 epoch). `DriftEstimate` measures the microphone clock over
  the whole take, and that becomes `videoScale`.

## 2. Monitoring while recording (overdub)

- `startPlayback(..., prefix, warmup)` renders the earlier takes through **the same `LiveMixer`** used
  for preview and export, with the same Smart Mix chain.
- `MonitorMix` balances previous takes, click and overall headphone level. These are the
  `backingLevel` and `headphoneLevel` settings. The click comes from `ClickTrack` and is **never**
  exported.
- **One output stream** carries count-in, backing and click (`TransportTiming`). Capture uses the same
  monotonic clock base, which is how takes line up.
- The previous takes' **video** is shown live in the overlay (`SessionVisuals` with `overlay=true`). Its
  position follows the output clock through `visualTick()`. If the output position stalls for more than
  400 ms, it falls back to wall-clock time.

## 3. Mixer and DSP (`LiveMixer`, `StudioAudio`, `SmartMix`)

Per-track chain, in order:

1. **Smart Mix `Chain`**, only when the take's `smart` flag is set:
   - 70 Hz 2nd-order Butterworth high-pass;
   - a soft downward expander (1:1.6, at most 6 dB), active only when 15 dB < (take level − noise floor)
     < 40 dB and the floor is above −85 dBFS;
   - a 1.6:1 compressor on peaks more than 9 dB above the take's loudness (attack 8 ms, release 200 ms).
2. **Gain:** `gain × 10^(smartGain/20)`. `smartGain` moves each take toward the median loudness of all
   takes, by at most ±6 dB.
3. **Pan:** constant-power pan, normalised to unity in the centre. A manual pan of at least 0.01 always
   wins. Otherwise the Smart pan comes from the take's slot position, at most ±30 %.
4. **Reverb send:** `max(take.reverb, 0.12 if Smart Mix)`. All sends go to one shared bus.

The bus is `StudioAudio`:

- 8-line FDN reverb, Room (about 0.8 s RT60) or Hall (about 1.8 s), with fixed calibration constants
  `ROOM_SCALE` and `HALL_SCALE`;
- tempo-synced ping-pong **Echo** (dotted eighth);
- soft-knee **glue compressor** (−20 dB threshold, 6 dB knee);
- **Warm** tilt EQ.

The preset is chosen in the Mix sheet (`preset`, `effectMix`). Mixer gains and pans glide (coefficient
0.002 per sample), so changes cause no clicks. `MainActivity.applySmartMix()` refreshes each take's Smart
parameters before every render. The project setting `smartMix` (default true, toggled in the Mix sheet)
switches Smart Mix on or off for all takes.

## 4. Mastering (export only)

`Mastering`:

1. Analyses the whole mix (BS.1770-4 loudness plus true peak).
2. Applies one static gain toward **−14 LUFS**, with at most 30 dB of boost.
3. Runs a two-stage true-peak lookahead limiter with an internal ceiling of −1.3 dBTP, which guarantees
   −1 dBTP after AAC.
4. Adds TPDF dither to 16 bit.

Very dynamic material stops short of −14 LUFS instead of being squashed (typically at most 6 dB of
limiting, at most 10 dB). The output is a `PcmStream` that re-renders on demand, so memory stays
constant. `exportMix()` writes a WAV.

## 5. Camera capture

- **`VideoCapture`** (Camera2):
  - preview TextureView plus the encoder input surface;
  - prefers a 1920×1080 sensor size at 30 fps;
  - video and optical stabilisation are switched off;
  - AE/AWB are locked during recording where supported;
  - `MIRROR_MODE_NONE` on API 33+;
  - the preview transform adds a horizontal flip when the project's `mirror` is on.
- **`CaptureEncoder`:** H.264 at 16 Mbit/s for 1080p (8 Mbit/s for smaller sizes), 30 fps, one-second
  keyframe interval.
- **Frame time:** `FrameClock.toMonotonic()` locks the clock base on the first frame. On API 33+ the
  video output also requests `TIMESTAMP_BASE_MONOTONIC` explicitly.
- **Preroll:** frames since the last keyframe are kept (window of 3 s, at most 12 MB) and written when
  recording starts. The file therefore begins before the Record press, so the start of a take is not
  blank. The difference is stored as `videoLeadMs`.
- **Encoder that never recorded:** `abandon()` releases it without waiting for end-of-stream.
- **Validation:** `VideoProbe.check()` confirms the MP4 exists and has a video track, frames and
  dimensions. Only then is the file registered as `Take.video`. If the video fails, the audio is kept and
  the user sees "Audio saved, but the video of this take failed: … Share diagnostics from Export".

## 6. Composition geometry (`Composition`, `SceneLayout`)

- **Shared stage** (default for new projects): every take keeps its **full 9:16 frame**, fitted to the
  canvas. Only the region of its slot is shown. Slot boundaries are `sceneCuts`, with 2–5 slots. Each
  region has a soft feather edge, `max(2, min(frameW/24, regionW/4))` pixels wide.
- **Mirror:** the picture is flipped horizontally. The slot assignment stays in screen coordinates, so a
  performer stays on the side where they sat. New projects use `mirror = frontCamera`. Legacy projects
  default to `false`.
- **Not shared** (old "panel" projects): the takes are placed in a grid.
- `SessionVisuals` (preview) and `SessionExport` (export, through the shader's `mirror` uniform) both
  take their placement from `Composition.shared(...)`. Keep it that way.

## 7. Synchronisation model

For each take:

- `offset` is the audio start in ms relative to the session.
- `videoLeadMs` is how far the MP4 starts before the take's audio.
- `videoScale` is the video-time/audio-time ratio from drift measurement, clamped by
  `DriftEstimate.sane`.

The video time for session time `ms` is `videoLeadMs + (ms - offset) × videoScale`, the formula used by
both `SessionVisuals.sync` and `SessionExport`. AAC encoder priming (2048 samples, measured on the
device) is compensated in export. The measured audio/video offset in export is 0.06 ms in emulator tests.

## 8. Preview ("Watch all takes": `reviewSession()`), the current weak point

1. `closeCamera()` frees the hardware codecs.
2. A dialog opens with a `FeatherStage`.
3. `prepareVisuals(view, overlay=false)` creates one `MediaPlayer` per take, each on a `FeatherPreview`
   TextureView sized and clipped by `Composition`.
4. `playAll()` streams the mix through `LiveMixer` (`liveMix=true`) to an `AudioTrack`.
5. `visualTick()` runs every 100 ms. It reads the AudioTrack timestamp and calls
   `SessionVisuals.sync(ms)`, which seeks a player with `SEEK_CLOSEST` when it drifts more than 180 ms.
   A stuck seek is released after 700 ms.

`review(Take)` plays a single take's video in a `VideoView` together with the session mix.

**On the real Redmi (2026-12-07) Preview still fails, while combined export works.** Export uses a
completely different decode path (MediaExtractor + MediaCodec + GL), so the recorded files are fine. The
problem is in the live `MediaPlayer`/TextureView path. See HANDOVER.md, "Known issues", for the evidence
to collect first.

## 9. Export

- **Combined session** (`exportSession(blend)`):
  1. `masteredMix()` builds the mastered `PcmStream`.
  2. `SessionExport.write(...)` decodes each take sequentially and composes it on the GPU at
     1080×1920, 30 fps, H.264 16 Mbit/s.
  3. Audio is AAC 320 kbit/s.
  4. The result is checked for audio and video tracks.
  5. The user saves it through `ACTION_CREATE_DOCUMENT`.

  "Smooth scene" (`blend=true`) adds wider smoothstep feathering and conservative colour matching
  (`BlendColor`, at most ±12 %). Takes without a usable video are skipped and listed. The export fails
  with an explicit message only when none is usable.
- **Single take** (`exportVideo`): `VideoExport.write` (remux plus AAC), or `SessionExport` with one
  solo take when mirror is on.
- **Audio only:** WAV through `exportMix()`.
- **Not yet implemented:** a choice of export resolution, or a watermark (see the backlog).

## 10. Persistence

The project is a JSON file `session-<uuid>.json` in `getFilesDir()`, written atomically with
`AtomicFile`. Media files sit next to it. The keys are: `sharedStage`, `sceneSlots`, `sceneCuts`,
`frontCamera`, `mirror`, `smartMix`, `name`, `template`, `serial`, `preset`, `effectMix`, `metroOn`,
`metroCountIn`, `bpm`, `beatsPerBar`, `clickVolume`, `clickGainVersion`, `backingLevel`, `headphoneLevel`,
and `takes[]`. Each take has `archived`, `partial`, `file`, `name`, `gain`, `offset`, `mute`, `video`,
`videoLeadMs`, `videoScale`, `lufs`, `noiseFloorDb`, `trimFrames`, `pan`, `reverb`, `sceneSlot`.
`load()` reads every key with a default value, so projects from 0.9.x keep opening. Retakes keep the old
version as `archived`.

## 11. Diagnostics

`Diag.log(area, event, k, v, …)` appends JSON lines to `files/diagnostics.log` (rotated at 512 kB, one older file
`diagnostics.1.log`) and writes to logcat with the tag `JammiDiag`. `Diag.error(...)` adds a bounded stack trace.
`Diag.installCrashHandler()` (in `onCreate`) records any uncaught exception as `app crash` before Android ends the
process. The areas are `app`, `camera`, `encoder`, `capture`, `input`, `take`, `playback`, `composition`,
`export`, `project`, `mix`.

Since 0.9.9 the owner sends a report without a computer:

- **Copy diagnostics** puts a report of at most 120,000 characters on the clipboard. It keeps the summary and the
  newest log lines.
- **Share diagnostics** writes the full report to `cache/diagnostics/Jammi-diagnostics-<time>.txt` and shares it
  through `DiagnosticsProvider` (authority `<package>.diagnostics`, not exported, read-only, one-time URI grant,
  serves only those file names).
- **Save diagnostics · TXT** saves the same full report through `ACTION_CREATE_DOCUMENT`.

Copy and Share sit at the top of the Export sheet and at the bottom of Microphone & sync, which also opens from
the Projects page. `DiagReport.build` runs on a worker thread. It contains device/OS, session and every take with a
video probe and A/V coverage (`DiagText.syncSummary`, the same formula as §7), problems, the Preview/playback
timeline, cameras, audio devices and the last input report, H.264/HEVC codecs with max instances, recent
`ApplicationExitInfo` exits, the app's own logcat warnings and media lines, and the full Diag log.

Preview events to read first: `composition review-open / review-closed reason=… / review-refused`, per player
`player-prepared`, `first-frame`, `player-error what/extra`, `surface-destroyed`, `visual-sync`, `visuals-closed`
(mode `overlay` = Record page, `review` = Watch all takes), plus `app pause/resume/stop-all caller=…` and
`playback started/ended/failed`.
