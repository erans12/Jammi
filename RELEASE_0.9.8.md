# Jammi 0.9.8 — real-device fixes

## Root causes found and fixed

1. **Takes saved without video** (previous take invisible, empty preview, "No video takes").
   Camera2 gives MediaCodec input surfaces MONOTONIC timestamps by default, even when the sensor reports
   REALTIME (boot time). Jammi shifted the frames by the boot/monotonic offset, so on any phone that had slept
   every frame looked older than the take start, was dropped, and the empty video file was deleted.
   Fix: `FrameClock` detects the base from the frames themselves, API 33+ also requests MONOTONIC explicitly,
   and every recorded file is probed (frames, size, track) before it is registered. Failures are shown and logged.
2. **Recording thread blocked for seconds on the first overdub.** The reverb calibration ran at first use and
   cleared its delay lines on every silent sample. On the emulator the second take lost all audio.
   Fix: precomputed calibration constants, one-time clear.
3. **Play / Preview / single-take review played nothing** since 0.9.7 (an empty buffer was treated as
   "nothing to play" before the streamed mix was considered). Fixed.
4. **Start of every take had no picture** while the encoder waited for a keyframe (0.6–1.3 s measured).
   The encoder now keeps the frames since the last keyframe and starts the file there.

## New
- Mirror toggle per project (Scene sheet). One coordinate system (`Composition`) for the live camera,
  previous-take overlay, combined preview and export; slots stay where you see them, the picture flips.
- Jammi Smart Mix (Mix sheet, on by default, bypassable): position pan ±15–30 %, loudness balance ±6 dB,
  70 Hz high-pass, soft expander only for noisy takes, light peak control, small shared room.
- Recording details (actual Android input route, source, device format, active pre-processing, microphones).
- Save diagnostics (Export sheet): structured log of camera, encoder, takes, microphone, composition, export.
