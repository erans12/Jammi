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
