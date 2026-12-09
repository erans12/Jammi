# Plans for owner approval (after 0.10.1)

Nothing in this file is implemented yet. Each item lists what it is, why, how it is measured, and what needs your decision.
The shared stage (no columns) has its own document: `docs/SHARED_STAGE_ARCHITECTURE.md`.

## 1. UX redesign — concepts, screen map, journey (approve before any implementation)

Principle: a musician holding an instrument, phone on a tripod 1–2 m away. Few, large, reachable controls; status that
can be read from a distance; no hidden state.

### Screen map (proposed)
```
Projects ──► Studio (one screen, three modes)
               ├─ RECORD  : camera + ghost performers, big Record, count-in, input meter, sync status chip
               ├─ MIX     : takes as horizontal lanes (level, pan, mute/solo, timing nudge), Smart Mix switch, room
               └─ SHARE   : quality, export progress → completion screen (preview, Gallery, Share, file)
Sheets (bottom, large): Microphone & sync · Metronome · Scene (brightness, stage) · Diagnostics
```

### User journey (first project)
1. Open → "New jam" → camera opens on the tripod view, brightness settles (shown as "Light measured ✓").
2. Headphones in → sync chip shows "Sync measured 32 ms ✓" or "Measure sync" (one tap, 6 s).
3. Metronome: play/stop in the sheet, set tempo by tapping.
4. Record take 1 → saved card with level verdict ("clean" / "distorted: lower your level").
5. Take 2: earlier takes play in the headphones (gain-staged like the export), ghost overlay shows where they sit.
6. Mix: Smart Mix on by default; before/after button.
7. Share: completion screen → Gallery / Share.

### Three visual concepts (to choose one; mock-ups to be drawn as screens after you pick)
* **A · Stage** — dark, camera full-bleed, controls in a single bottom bar, amber accent (evolution of today).
* **B · Console** — mixer-first: lanes always visible under a smaller camera, closer to a DAW.
* **C · Coach** — one big next-step button per state ("Measure sync", "Record take 2", "Share"), minimal chrome.

Decision needed: pick A/B/C (or mix), then I produce static screen mock-ups for approval before coding.

## 2. Professional Smart Mix (non-destructive, render-time only)
Today: loudness balance toward the median, 70 Hz high-pass, gentle compressor, position pan, room send.
Next, each with a numeric gate in `tests/`:
* Per-instrument spectral role detection (bass / mid / voice) → complementary EQ dips (−2…−4 dB) to reduce masking;
  gate: masking energy between two synthetic parts reduced ≥ 3 dB without changing each part's loudness by > 0.5 dB.
* De-esser / transient-aware compressor for voice takes; gate: sibilance band reduction, transient crest preserved.
* Bus glue + width with mono compatibility; gate: mono fold-down loss < 1.5 dB.
* A/B "Smart Mix on/off" at equal loudness (so better never means only louder).

## 3. Native 4K capture
* Capture at 3840×2160 when the camera/encoder advertise it at 30 fps (EncoderSetup / VideoSpec already size-aware).
* Costs: ~45–50 Mbit/s capture, 4 × storage, 4K preview decode of 3–4 takes is likely beyond the hardware decoder
  budget → preview would use a 1080p proxy generated after each take (background, non-destructive).
* Gate: measured capture bitrate, dropped frames = 0, proxy generation time, storage check before recording.
* Decision: approve proxy files (extra storage ≈ 25%).

## 4. USB stereo recording (approved in principle; mono must stay compatible)
* New takes may be stereo when the selected USB device offers 2 channels; old mono takes and projects are unchanged.
* Session JSON: new optional key `channels` (default 1 via `opt`), never renamed. PCM journal stays interleaved 16-bit.
* Mixer: stereo sources pan as balance; mono takes unchanged. Export unchanged (already stereo).
* Gates: JVM tests for mixed mono/stereo projects; legacy load test (0.9.6 format) still passes; emulator workflow.
* Needs the real USB interface on the phone for verification (not available in the emulator).
