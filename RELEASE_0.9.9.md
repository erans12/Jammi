# Jammi 0.9.9 — diagnostics you can send from the phone (GitHub Release `v0.9.9-build13`)

versionCode 24, same application ID and signing key; installs over 0.9.8 without touching projects. No change to
recording, mixing, Preview playback, export or the project format.

## Why "Save diagnostics" seemed missing in 0.9.8

It was there (checked in the released `v0.9.8-build12` APK: the strings `Save diagnostics` and
`Jammi-diagnostics.txt` are in `classes.dex`). It was the **last** item of the Export sheet, below the list of
individual videos. That list also shows history versions (the owner's session lists Take 3, 4, 6, 7 while only 6
and 7 are active), and the sheet is 72 % of the screen, so the button was below the fold. The owner's screen
recording shows the sheet ending at "All takes together includes the full mix. Individual videos are…", with no
sign that it scrolls.

## New

- **Copy diagnostics** and **Share diagnostics** at the **top** of the Export sheet and at the bottom of
  Microphone & sync. Microphone & sync also opens from the Projects page, so the buttons work even without an open
  session. **Save diagnostics · TXT** stays where it was and writes the same full report.
  - Copy puts a report of up to 120,000 characters on the clipboard. It keeps the summary and the newest log
    lines, ready to paste into a chat.
  - Share sends the full report as a `.txt` file through the Android share sheet (WhatsApp, Gmail, Drive, the
    Claude app…). The file is served by a private, read-only provider. The receiving app gets one-time access to
    that one file only.
- **Report contents:**
  - device, SoC, Android/HyperOS build, memory, storage, battery temperature, thermal state;
  - session settings;
  - every take (including history) with its files, levels, a video probe and **A/V coverage**. Coverage uses the
    preview/export formula: drift in ppm, and missing picture at the start or end;
  - problems found in the log;
  - a Preview/playback timeline;
  - cameras (level, timestamp source, 1080p support, fps ranges);
  - audio devices and the last recording input as Android delivered it;
  - H.264/HEVC decoders and encoders with hardware flag and max instances;
  - recent app exits from Android (crash, ANR, low memory, with an ANR trace excerpt);
  - warnings and errors from the app's own Android log, plus media lines;
  - the full Jammi diagnostics log with readable times.
- **New log events (log only, behaviour unchanged):**
  - Preview: `review-open`, `review-closed` with the reason (close button / back / touch outside the window with
    its screen position / smooth-scene button / dismissed by the app) and how long it was open, `review-refused`
    when the app was still busy;
  - per video player (`mode` overlay or review): `player-prepared`, `first-frame`, `player-info`, and
    `player-error` with what/extra, time since start, readiness, seeks and last drift. Also `surface-destroyed`,
    `visual-sync` drift/seek statistics, and a `visuals-closed` summary;
  - `app` events: `pause`, `resume`, `stop-all` with its caller, and `crash` with the stack trace of any uncaught
    exception;
  - `playback ended` (completed or stopped by the app);
  - `export session-done/session-failed/single-take-failed/mix-failed` with stack traces;
  - `camera failed` and `capture register-failed`.

## Preview investigation (from the owner's screen recording, 2026-12-07 13:55)

Measured in `Screenrecorder-2026-12-07-13-55-34-401.mp4`, 51 s, 720×1280, internal audio track:

- **Preview does start on the Redmi.** Both takes are drawn in the dialog and the picture moves between frames.
  The recording's internal audio carries the session mix (−25 to −36 dBFS) exactly while the dialog is open,
  5.5–8.0 s and 25.0–26.5 s, and is digital silence otherwise.
- **The dialog closes itself after 0.7–2.5 s** with no visible tap on Close. The code closes it only by Close,
  Smooth scene, back, or a touch **outside** the dialog window. The window is 85 % of the screen height and
  centred, so the top ~7 % (status bar and the header with the ▶ button that opened Preview) is "outside".
  **Hypothesis, not yet proven:** a second tap or a touch at the top cancels the dialog. 0.9.9 logs the exact
  reason (`review-closed reason=…`, including the touch position).
- **After every close, "Video preview unavailable for Take 6 on this device" repeats.** It also appeared once for
  Take 7 while Jammi was in the background (the first frame shows it on the home screen). It comes from the
  `MediaPlayer` error callback of the overlay on the Record page. That overlay plays the previous takes while the
  camera and the always-running preroll encoder are open. **Hypothesis:** the phone runs out of hardware
  decoder/encoder capacity (camera + 1080p H.264 encoder + two 1080p decoders), or a player renders into a
  destroyed surface after the app goes to the background (`onSurfaceTextureDestroyed` returns true). The report now
  includes `player-error what/extra`, the codec instance limits and the timeline needed to decide.
- Export works on the same takes (the owner's `Jammi-blended_1.mp4`: 1080×1920, 30 fps, 45.3 s, AAC 48 kHz
  stereo 320 kbit/s).

## Measured side finding for the video-quality work (not changed in 0.9.9)

The owner's export is H.264 High@4.0 at **3.8 Mbit/s on average**, although `SessionExport` asks for 16 Mbit/s.
That is 15.6 KB per frame on average, and 94.5 KB per I-frame, with 46 I-frames in 1359 frames. The phone's
encoder runs in its default bitrate mode and delivers about a quarter of the requested rate. The capture encoder
uses the same request, so takes may be affected the same way (the report shows each take's size and duration).
Candidates for the quality stage: an explicit bitrate mode, a profile and level, and checking the actual bitrate
of the recorded takes.

## Verified (how)

- JVM: all 17 `tests/test_*.py` pass, including the new `tests/test_diagnostics.py`, and the numeric gate passes
  25/25. `test_diagnostics.py` measures:
  - problem detection on 15 failure events, and no false positives on 9 normal events;
  - the preview timeline;
  - A/V coverage numbers (missing first 300 ms, missing last 1000 ms, +100 ppm = +1.0 ms over 10 s);
  - the 120k clipboard limit, keeping whole newest lines;
  - stack traces with their cause chain;
  - the logcat filter (5- and 7-digit pids);
  - share-provider file names (path traversal and project files rejected).

  It also guards the button placement, the private read-only provider, crash recording, version strings, and that
  the Preview sync thresholds (180 ms / 700 ms / SEEK_CLOSEST) are unchanged.
- Compilation of the app and the QA harness against the Android 15 framework classes.
- Emulator E2E on API 34 (`qa-android.yml`, branch `claude/nifty-pasteur-jk3moj`). The diagnostics steps run in
  all three modes:
  - the report builds with every section, one sync line per take with video, and the preview events;
  - the provider returns the identical bytes, name and size, and refuses a project file;
  - Copy and Share are fully visible at the top of the Export sheet without scrolling;
  - Copy fills the clipboard.

  Run 47818083191: **50 PASS, 0 FAIL** (the 38 checks of 0.9.8 plus 12 new). Monkey and lifecycle: 0 crashes,
  0 ANRs.

## Not verified on the phone

- Copy and Share on HyperOS (clipboard size, the share targets offered, the Claude app accepting the `.txt`).
- The content of the report on the Redmi (codec list, exit reasons, logcat access).
- The cause of the Preview dialog closing and of the Take 6 player errors. 0.9.9 only collects the evidence.
