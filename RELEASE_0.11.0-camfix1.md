# Jammi 0.11.0-camfix1 (versionCode 45) — camera released off the main thread

Branch `claude/camera-lifecycle` (from the design8b docs head 5288d0e; app code = design8b 5d71ca4 + this fix). Not merged into
`main`. The design8b checkpoint is untouched on `claude/checkpoint-design8b` (5d71ca4, release `v0.11.0-design8b-build33`).

## The problem (root cause, measured)
Emulator QA run 48799726535 (design8b): the monkey part filed an input-dispatch ANR ("Waited 5000ms for MotionEvent"). The main
thread's stack in the ANR report: `CameraDeviceImpl.close()` ← `VideoCapture.close()` ← `MainActivity.closeCamera()` ← `stopAll()`
← `onPause()`. `CameraDevice.close()` blocks until the camera service has disconnected the device; on the API 34 emulator that
takes 5.3–5.4 s (D-06 measured 5262 / 5345 ms on the main thread to open Preview, which closes the camera first). Every path that
closed the camera did so on the main thread: leaving the app, Preview, export, camera flip / mirror, page changes, a failed open.

## The fix (lifecycle only; audio, sync, DSP, compositor, export and UI unchanged)
- `CameraCloser` (new, pure Java): one serial background thread `JammiCameraClose`. Releases run one at a time in request order.
  `whenIdle()` posts a waiter to the main thread only after every pending release has returned (never inline); if a release hangs
  for 10 s the waiter runs anyway with `timedOut=true` and a `close-timeout` log naming the stuck release. A release that throws
  is logged (`close-failed`) and counted; it never wedges the queue. `awaitIdle()` for background threads.
- `VideoCapture`: `closeAsync()` from the main thread (returns at once; callbacks stop acting immediately), `close()` from the
  capture thread's `stop()` (runs there, counted as pending). Exactly one `release()` per capture, in the old order: session,
  device, encoder (finish if recording, else abandon), preview surface, unfinished file. Device callbacks (`onOpened` after a close,
  `onDisconnected`, `onError`) never close a `CameraDevice` on the main thread. A destroyed preview `SurfaceTexture` is kept until
  its camera has been released, then released on the main thread (returning `true` would free it under a live camera stream). A
  surface destroyed while recording finishes the take on the closer thread (it used to call `stop()` — encoder finish, up to 6 s —
  on the main thread).
- `MainActivity`: `closeCamera()` releases asynchronously. A camera opens only when every earlier camera has been released
  (`prepareCamera` waits through `whenIdle`, one waiter at a time, "Opening camera…" meanwhile) — no reopen race with a device
  that is still closing. Preview opens its decoders only after the release ("Opening preview…", controls locked; leaving the
  screen cancels it). A session export starts its work after the release (`awaitIdle` on the export thread), so "a session
  export runs alone" still holds.
- Not changed: recording start/stop, `CaptureEncoder`, `FrameClock`, audio capture/monitoring, mixing, mastering, composition,
  export, project format, UI layout and colours.

## CAP-03 (investigated separately, evidence)
design8b run 48799726535: `CAP-03-flash-time FAIL`, "flash expected at −96689.34 ms … found in file at −1000 ms".
- `expected = (flashNs − firstFrameNs)/1e9`. −96.69 s is exactly −firstFrameNs if `flashNs` stayed 0, i.e. no flash frame was
  drawn: `firstFrameNs` is in the `System.nanoTime()` base, the emulator's uptime. Uptime check: the emulator reported "Boot
  completed in 38415 ms" at 14:14:01, the harness began at 14:14:15 (~52 s), and the steps before `capture-encoder` took
  0.08 + 36.84 + 5.01 s, so the step ran at ~95–97 s of uptime.
- Why no flash: the flash was a 100 ms time window (1.5–1.6 s after start) checked once per loop iteration. That file's largest
  frame gap was 169.79 ms (normal runs: 89–161 ms) and only 115 frames were drawn (normal 124–156): the drawing thread stalled
  across the whole window, so no iteration fell inside it. The file correctly contains no white frame (`seen = −1`), and the
  step took 58.6 s instead of 33–40 s because the flash search scanned the whole file.
- The encoder and its clock were not at fault: CAP-01 PASS, CAP-02 −619 ms (normal preroll), file length 4.19 s like passing runs.
- Fix (harness only, pass rule unchanged): the flash is the first 3 frames drawn from 1.5 s on, whatever the timing; the expected
  time comes from the first flash frame's own presentation time; a run that draws no flash FAILS with that reason. CAP-05 repeats
  the run with a forced stall across the old window (reproduces design8b's failure for the old rule) and must still find the flash
  within 80 ms. Both log the clock base, boot−monotonic offset and the largest submit gap.
- A second harness error found on the way (camfix run 49015898711, CAP-05 FAIL −94.34 ms): the flash search stepped through the file
  at 1/60 s with `getFrameAtTime(t, OPTION_CLOSEST)`, which returns the frame *nearest* to t, not the frame shown at t. After the
  forced 195 ms gap it therefore "found" the flash half a gap early (2133.33 ms); the expected 2227.67 ms was the flash frame's real
  pts. CAP-03/05 now read every stored frame at its own pts (`flashPts`), which is exact. In normal runs (33 ms frames) the old scan
  was within ±17 ms, which is why it never showed.

## Tests
- JVM (before the change: 25/25 tests, numeric gate 25 PASS / 0 FAIL; after: 26/26, gate 25 / 0):
  - `tests/test_camera_lifecycle.py` (new, in `build.sh`): serial order, the caller never waits (5 closes return in 2 ms),
    waiters only after every close and posted (never inline), a throwing close or an `Error` does not wedge the queue, a hung close
    times out once and is named, `closeHere` counts as pending, `awaitIdle`, a 6-thread × 150-close stress, and a model of the app
    cycle against a camera service that refuses an open while a device is closing: closing on the main thread blocks it for the
    whole close (root cause reproduced), with the closer 0 ms and no reopen raced a closing device.
  - `tests/test_regressions.py`: source guards that fail on the design8b code (checked: "MainActivity never releases a camera on
    the main thread"), plus guards for the harness checks below.
- Emulator (API 34), new or changed checks:
  - `D-06-preview-open` is now a gate: Preview tap < 1000 ms on the main thread and no main-thread stall ≥ 2000 ms while Preview
    opens (design8b: 5262 / 5345 ms). Every Preview window now starts after the camera release (`<id>-camera-release` lines).
  - `lifecycle` mode (opaque `QaCover` activity = leaving Jammi): L-01 8 leave/return cycles (150 ms to 6.5 s away, every second
    one behind an injected 5.4 s release), L-01b a burst of 5 cycles 100 ms apart, L-02 leaving 3 s into a take, L-03 4 camera
    reopens 150 ms apart and 3 page round trips, L-04 two more takes + 3 Preview rounds, L-05 leak check (one open camera, one
    capture, no failed/timed-out release, no stray video file), L-00 no ANR filed. Each return checks a live picture (not black or
    flat), exactly one open camera and the main thread.
  - CAP-03 (flash on frames, exact pts) and CAP-05 (forced stall).
  - L-02's audio check (8042429): every block the capture loop had read before Jammi was left must be in the take's original PCM,
    the saved audio must be exactly that PCM minus the take's head trim, and the input must still have delivered audio in the
    last second before leaving. It replaces a "≥ 1 s saved" threshold of mine that measured the emulator's start latency and the
    count-in trim, not the interruption (run 49019799984: 41344 of 109824 samples saved = the same trim as its normal takes).

## Harness errors found and corrected during the QA (none of them changed the app)
1. `QaActivity.startActivityForResult` swallowed the `QaCover` start, so the first lifecycle run never left Jammi (run 49015898711).
2. CAP-03/05 searched the flash with `getFrameAtTime(OPTION_CLOSEST)`, which returns the *nearest* frame (CAP-05 −94 ms after a gap).
3. L-02's fixed "≥ 1 s saved audio" threshold (above).
4. L-04's Preview rounds expected a picture from every take, also from a take without video (6b42a5a).
5. Lifecycle takes were stopped 2.5 s after `recording`; the emulator needs 0.3–1.8 s before the video starts, so takes 3/4 lost
   their video in runs 49021305509 / 49023533935. A/B with an identical four-take harness and no leave/return: design8b lost
   take 3's video the same way (49026343948), camfix takes 2/4 (49026346694); with 7 s takes (as in the e2e mode) 8/8 were valid
   on both, and the start delay was the same (mean 0.97 s vs 1.10 s). Lifecycle takes now last 7 s (7724a9e).

## Emulator runs (API 34; full list with every failure in docs/QA_HISTORY.md)
| Run | Result | Notes |
|---|---|---|
| 49015898711 | 107 / 11 | harness errors 1 and 2 above |
| 49019104165 | **118 / 0** | |
| 49019799984 | 106 / 6 | export "Decoder stalled" (open issue 2); L-02 threshold (harness error 3) |
| 49021305509 | 116 / 5 | lifecycle take 4 without video (harness error 5) and saved as Partial (open issue 1); Preview rounds (harness error 4) |
| 49023533935 | 115 / 6 | lifecycle takes 3/4 without / with 5 frames of video (harness error 5) |
| 49024326587 | **118 / 0** | |
| 49026343948 / 49026346694 | A/B | four-take harness on design8b / camfix: same video loss at 4 s takes on both, 8/8 valid at 7 s on both |
| 49027346025 | 107 / 5 | every lifecycle check PASS; export "Decoder stalled" again (open issue 2) |
| 49027348471 | **115 / 0** | |

In every run: 0 ANRs in every mode, D-06 ×3 PASS, the legacy (0.9.6-format) project PASS, CAP-03 PASS, and
install-over 43 → 45 → 46 PASS wherever it ran (from 49019799984 on).

## Open issues — found during this work, not caused by it, not fixed (outside the approved scope)
1. **Audio stop race, since 0.10.1 (commit 9d3fc17):** when Stop is pressed, the playback thread releases its `AudioTrack` before
   clearing the shared `output` field; if the capture thread's last read after Stop is a monitor check (every 16th read) at that
   moment, `getPlaybackHeadPosition()` throws "Unable to retrieve AudioTrack pointer for getPosition()". The audio up to Stop is
   kept (only the block read after Stop is dropped), but the take is saved as "Partial" with that message, without the Keep
   sheet, and a Retake ending this way is archived instead of replacing the old take. Seen once (run 49021305509, lifecycle
   take 4). Proposed fix (2 lines, audio thread only, needs the owner's approval): clear `output` before `release()`, and treat
   an `IllegalStateException` in the monitor check as "monitor missing". A regression test can drive the same order.
2. **Export "Decoder stalled: Take 2"** (`SessionExport.Clip.advance`, no decoder output for 15 s) on a recorded emulator take
   file: 2 of the 8 camfix runs (49019799984, 49027346025), and 5 of the 35 saved emulator runs before this fix (0.10.0: 3 of 13,
   design5: 1 of 2, design8: 1 of 2), i.e. with the old camera code. Every camfix occurrence started after a confirmed camera
   release (logged). Export code is unchanged; it needs its own investigation.
3. **Very short takes:** on the emulator a take stopped within ~1–1.5 s of its start may get too little video (the video starts
   after the microphone set-up and the encoder waits for a keyframe). Same on design8b. Not measured on the phone.

## Verified (how)
- The root cause: the design8b ANR stack (`CameraDeviceImpl.close()` ← `VideoCapture.close()` ← `stopAll()` ← `onPause()`) and
  D-06 measuring 5262–5345 ms on the main thread (emulator).
- No camera release on the main thread any more: D-06 Preview tap 67–171 ms in all 8 runs (gate 1000 ms; design8b 5262–5345 ms),
  the release itself 0.2–5.4 s on `JammiCameraClose`, longest main-thread stall while Preview opened 260–504 ms (gate 2000 ms);
  0 ANRs in every mode of every run (L-00, APP-03 monkey + 15 background/foreground cycles).
- Leaving and returning (L-01, 8 cycles + a burst of 5, half of them behind an injected 5.4 s release), leaving while
  recording (L-02: partial take with valid video, no audio lost before leaving), 4 reopens 150 ms apart + page changes (L-03),
  more takes + 3 Preview rounds (L-04), and no leaks (L-05: one open camera, one capture, 0 failed / 0 timed-out releases,
  no stray video file): PASS in runs 49019104165, 49024326587, 49027346025 and 49027348471.
- JVM: `tests/test_camera_lifecycle.py` (ordering, never blocking the caller, exceptions, hung release timeout, 6-thread stress,
  app-cycle model with the reopen race) and source guards that fail on the design8b code; all 26 test files and the numeric
  gate (25 PASS / 0 FAIL) before and after.
- Signed builds (CI): camfix1 build 35 (versionCode 45) and design8b-rollback1 build 36 (versionCode 46), certificate
  `C2C351FC…471877`, package `com.jammi.studio`; install-over 43 → 45 → 46 on the emulator keeps `firstInstallTime`, a recording's
  md5 and the project file (UPG-01/02 PASS in runs 49019799984, 49021305509, 49023533935, 49024326587, 49027346025, 49027348471); Android refuses a
  downgrade (UPG-09).
- Old projects: the `legacy` mode (0.9.6-format project) PASS in every run.

## Not verified on the phone (Redmi Note 15 Pro+)
- Nothing in this build has run on the Redmi. How long the Redmi's `CameraDevice.close()` takes is not measured; the gain on the
  phone (no stall on leaving the app / opening Preview) is expected, not shown.
- The "Opening camera…" / "Opening preview…" waits are visible only when a release is slow; their look on the phone is unchecked.
- Recording, monitoring, sync, mixing, mastering and export are unchanged in code, but not re-measured on the phone with this build.

## Rollback
- This build: `Jammi-0.11.0-camfix1.apk`, release `v0.11.0-camfix1-build35`, versionCode 45, APK sha256
  `06327229e36d98d6f1eb206c96350153fd58e0f8bb2c5d60db351c973349ff7c`.
- From camfix1 (45) back to design8b: install `Jammi-0.11.0-design8b-rollback1.apk` (release `v0.11.0-design8b-rollback1-build36`,
  versionCode 46, APK sha256 `e0dc413ff6a3bb0a2e7eddf62d517355dbc0dcba689b696de793668b8952de8e`) over it — do not uninstall. It is the design8b code (5d71ca4) with only the version raised.
- Going back to 0.10.1 after 45/46 needs a 0.10.1 rebuild with versionCode ≥ 47 (not built). Details: docs/ROLLBACK.md.
- The design8b checkpoint `claude/checkpoint-design8b` (5d71ca4) and its release `v0.11.0-design8b-build33` are untouched.

## Acceptance checklist on the phone
1. Install `Jammi-0.11.0-camfix1.apk` over design8b (Update, no uninstall); open an existing project: takes, mix and video are there.
2. On the Record page press Home, wait 1 s, return; repeat 5 times quickly: the camera comes back each time, no "isn't responding".
3. Start a take, press Home after ~3 s, return: a "Partial" take is kept with picture and sound; the camera comes back.
4. Toggle Mirror several times quickly and switch between Projects and Record: one live camera picture, no black stage.
5. Record two more takes, open Preview, close it, open it again (3 times): Preview opens without a freeze, the camera returns.
6. Export once: the file plays with every take in its slot.
7. If anything misbehaves: Export sheet → Share diagnostics, and (if needed) install the rollback APK above.
