# CLAUDE.md — Jammi

Read this file first, then `HANDOVER.md` and `docs/ROADMAP.md` (the owner's prioritised requirements after 0.9.8). Detailed pipeline notes are in `docs/PIPELINES.md`, build/CI notes in
`docs/BUILD_AND_RELEASE.md`, and the measured QA history in `docs/QA_HISTORY.md`.

## What Jammi is

Jammi is an Android phone app (package `com.jammi.studio`) for musicians. The phone stays on a tripod
in portrait. One performer records several takes, for example sitting at different places on the same sofa
with different instruments or voices. Jammi then combines the takes into one music video. The performer's
copies appear side by side in one fixed room, and the takes' audio is mixed into a mastered stereo track.

**Product goal:** a result comparable to Premiere plus a DAW, made simply and intuitively on the phone.
The audience is musicians holding an instrument, so the app needs few taps and big, clear controls. The UI
language is English and the app is portrait only.

The owner (GitHub `erans12`) writes in Hebrew and tests on a **Xiaomi Redmi Note 15 Pro+**. Write
user-facing explanations in Hebrew when talking to the owner. Code, comments and commit messages stay in
English.

## Non-negotiable rules

1. **Real-device findings are authoritative.** Emulator and JVM tests only support a claim. Never report
   a physical-device behaviour as verified unless it was tested on the device. Always state clearly what was
   verified and what is an unverified assumption.
2. **No regressions.** Fixes breaking features that already worked is the owner's main pain point. Before
   changing anything, run the full test suite (below). After the change, run it again and add a regression
   test that fails without the fix.
3. **Prove fixes by measurement.** A fix is not done because the code compiles. Each fix needs a
   measurable test: a numeric gate, a JVM test, or an emulator end-to-end test.
4. **Find the root cause before fixing.** Reproduce the problem where possible. Log evidence through
   `Diag`. No temporary hacks, no silent failures, and no black frames presented as success.
5. **No unnecessary redesign.** Don't add screens or restyle the UI unless the task asks for it. A full
   UI/UX redesign is a backlog item, so do it only when explicitly requested.
6. **Preserve user data.** Every release must install over the previous one without deleting projects:
   - same application ID `com.jammi.studio`;
   - same signing key (certificate SHA-256
     `C2C351FC60CCD37F4ADF19E6B3579AB7E72ABE38F9F2901040A5DB8685471877`);
   - `versionCode` always increases;
   - the session JSON format stays backward compatible. Use `opt*` with defaults, and never rename keys.
7. **Never commit secrets.** No keystore, no passwords, no base64 of the key. `.gitignore` already blocks
   `*.jks`, `*.keystore` and `*.apk`. CI reads the key from GitHub secrets (see `docs/BUILD_AND_RELEASE.md`).
8. **Preview and export must show the same picture.** Both use `Composition` (one coordinate system:
   full 9:16 frame, clip to the slot, feather). Mirror flips the picture, never the slot order.
9. **Original recordings are never rewritten.** PCM and MP4 originals stay untouched. Processing is
   non-destructive: mixer settings, Smart Mix and mastering are all applied at render time.
10. **Ask before large or irreversible work.** Examples: an architecture rewrite, moving to Gradle,
    changing the persistence format. Work in small stages and run the tests after each stage.

## Repository layout

```
AndroidManifest.xml      versionCode / versionName live here (dev branch `claude/audio1`: 56 / 0.11.0-rc1), minSdk 31, targetSdk 35
build.sh                 full build: aapt2 -> ECJ -> d8 -> zipalign -> apksigner, then ALL tests + numeric gate
res/                     icons/resources (UI is built in code, no XML layouts)
src/com/jammi/studio/    all app code (single package, ~34 classes, no external libraries)
tests/                   python-driven JVM regression tests (each compiles the needed classes with ECJ/javac)
qa/jvm/                  QaCompare numeric acceptance gate (25 checks) + ExportPath shims per version
qa/android/              emulator harness: QaActivity (engine), Workflow (real end-to-end UI workflow)
.github/workflows/       build-apk.yml (signed release on main), qa-android.yml (emulator on qa/** branches)
RELEASE_*.md             per-version notes (0.9.5 … 0.10.0); README.md holds older history (0.8.x–0.9.1)
docs/                    PIPELINES.md, BUILD_AND_RELEASE.md, QA_HISTORY.md
```

The build uses no Gradle and has no dependencies beyond the Android SDK. Code style is dense: long
lines, and `MainActivity` (~96 kB) holds all UI and orchestration. Match the surrounding style in small
edits. Don't reformat whole files, because that destroys reviewable diffs.

## Architecture map (who owns what)

| Area | Classes |
|---|---|
| UI, state, orchestration, persistence | `MainActivity` (screens built in code; sheets: Scene, Mix, Microphone, Metronome, Export, Sync; `Take` model; `save()/load()` JSON with `AtomicFile`) |
| Camera capture | `VideoCapture` (Camera2, preview + encoder surface, AE/AWB lock, mirror transform; 0.11 `closeAsync`), `CameraCloser` (0.11 camfix: serial background camera release, `whenIdle`/`awaitIdle`), `CaptureEncoder` (MediaCodec H.264 → MediaMuxer, keyframe preroll, `abandon()`), `FrameClock` (camera timestamp base detection), `VideoTimeline`, `VideoProbe` (validates MP4 before registering) |
| Audio capture & routing | `MainActivity.capture()`, `RecordingRoute` (phone / wired / Bluetooth SCO routes, 0.10 explicit USB/wired input independent of the headphones, actual-route verification, never a silent phone fallback), `InputReport` (what Android really gave us), `CaptureJournal` (append-only PCM + recovery), `ClockEstimate`, `DriftEstimate`, `LatencyProbe` (acoustic calibration), `OutputKeepAlive` (sprint: one silent Bluetooth stream while on screen; calibration stream epoch; sync1: kept through Jammi's own save pickers / share sheets), `SyncState` (sync1: Bluetooth sync states, settled-stream check, post-take re-timing; pure Java), `Storage` (limits) |
| Mixing / DSP | `LiveMixer` (one mixer for monitoring, preview and export), `SmartMix`, `StudioAudio` (FDN reverb Room/Hall, ping-pong Echo, glue compressor, Warm tilt EQ), `MonitorMix` (headphone balance, click), `ClickTrack`, `TransportTiming` |
| Mastering / files | `Mastering` (BS.1770, −14 LUFS, two-stage true-peak limiter −1 dBTP, TPDF dither), `Loudness`, `TruePeakLimiter`, `Pcm` (mmap), `PcmStream`, `Wav` |
| Composition | `Composition` (shared geometry), `SceneLayout`, `StageCompositor` (0.10 live preview / overlay: one TextureView + GL context, one MediaCodec decoder per take through `SessionExport.drawClip`, clocked by the AudioTrack position; review letterboxes the 9:16 export frame), `SessionVisuals` (0.9.x MediaPlayer preview, now only the automatic fallback when GL fails), `SessionExport` (combined export: MediaExtractor/decoder → GL shader → encoder; size/limit/watermark from `ExportPlan`), `VideoExport` (single take), `BlendColor`, `Watermark` (Free-tier GPU mark) |
| Video quality / export plans | `CaptureSize` (sprint: 720p/1080p/genuine-4K stream choice, pure Java), `EncoderSetup` (capture + export H.264: CBR where supported, High profile, BT.709 export tags, logged fallback), `VideoSpec` (target bitrates; measured bitrate/fps/dropped frames, pure Java), `ExportPlan` (480p/720p/1080p/4K, Free/Premium/Developer-test tier without billing, size estimate, pure Java) |
| Diagnostics | `Diag` (JSON lines to `files/diagnostics.log` + logcat tag `JammiDiag`, crash handler), `DiagReport` (report builder), `DiagText` (pure-Java helpers, JVM-tested), `DiagnosticsProvider` (private read-only share), `FileCheck` (sprint: every saved file is read back and compared). Copy / Share diagnostics at the top of the Export sheet and in Microphone & sync; Save diagnostics · TXT at the bottom of Export |

## Build and test

Local prerequisites: JDK 17, Android SDK platform 35, build-tools 35.0.0, and ECJ 3.38.0. A plain
`javac` works for the tests.

```bash
export ANDROID_PLATFORM_JAR=$ANDROID_HOME/platforms/android-35/android.jar
export ANDROID_BUILD_TOOLS=$ANDROID_HOME/build-tools/35.0.0
export ECJ_JAR=/path/to/ecj-3.38.0.jar
# tests only (no signing key needed):
for t in tests/test_*.py; do python3 "$t" "$ECJ_JAR" || exit 1; done
qa/jvm/compare.sh src/com/jammi/studio v097 build/qa-compare   # must print no |FAIL|
# full signed build needs JAMMI_KEYSTORE and JAMMI_KS_PASS (owner only; CI does this):
./build.sh
```

- **Release:** push to `main`. `build-apk.yml` builds, tests, signs, verifies the certificate and
  package, and publishes the GitHub Release `v<versionName>-build<run>` with the APK. Bump `versionCode`
  and `versionName` in `AndroidManifest.xml` and the in-app version string (`"Jammi 0.9.x"` in
  `MainActivity.routing()`) for every release.
- **Emulator end-to-end test:** push the same commit to a `qa/<name>` branch. `qa-android.yml` runs
  `qa/android/run-emulator.sh` on an API 34 emulator. Read the `QA|…|PASS/FAIL` lines in the job log; the
  `qa-out` artifact holds screenshots and logs. The emulator camera is fake (5–10 fps, a static scene) and
  the emulator never sleeps, so the camera clock bug of 0.9.7 could not occur there.
- Use commit messages in the existing style: `fix: …`, `E2E: …`, `diagnostics: …`.

## Regression prevention checklist (every change)

1. Run all `tests/test_*.py`, plus `qa/jvm/compare.sh … v097`. Note the result **before** the change.
2. Make the change. Add or extend a test that fails without it. Use `tests/test_regressions.py` for
   bugs found on the device.
3. Run everything again. For changes to the camera, preview, composition, export or persistence, also run
   the emulator workflow on a `qa/**` branch and read every `QA|` line.
4. Check that old projects still load: the `legacy` mode of `qa/android/Workflow.java` builds a project
   in 0.9.6 format.
5. Write `RELEASE_<version>.md`. Keep "verified (how)" and "not verified on the phone" in separate lists.
6. Give the owner a short acceptance checklist for the phone.

## Known traps (learned the hard way)

- **Camera2 timestamps:** encoder surfaces get `TIMESTAMP_BASE_MONOTONIC` by default, even when the
  sensor reports REALTIME. Never convert frame times with the sensor's reported source. `FrameClock`
  detects the base from the frames. A bug here produced takes with no video on the real phone in 0.9.7.
- **The audio thread must not block:** no lazy calibration, allocation or clearing of large buffers
  inside DSP `process()` calls. The reverb calibration once froze the first overdub for about 17 s.
- **Empty-buffer early returns:** `startPlayback` streams the mix (`liveMix`), so an empty `data` array
  is normal there. 0.9.7 shipped with Play/Preview silent because of exactly this check.
- **Release encoders that never recorded** with `abandon()`, not `finish()`. A finish that waits for
  end-of-stream blocks for about 6 s.
- **Hardware decoders are limited:** release the camera before Preview (0.11: Preview waits for `VideoCapture.closer`), and don't
  open more players than necessary.
- **Preview decoders:** after a seek the decoder needs several frames to reach a picture; measure jumps from the
  seek target until then, or every frame seeks again (0.10 E2E). Never discard a decoded frame: late frames go onto
  the texture so the picture is the last frame at or before the target. A frame after the target is held until the
  clock reaches it, and an idle or paused clock never does, so a dropped late frame left a stale picture (0.10 E2E).
- **MediaCodec flush before the first output** loses the codec-specific data (SPS/PPS): the decoder then never
  outputs a frame. Don't flush a decoder that was not fed; after an early flush resubmit `csd-0`/`csd-1` (0.10 E2E:
  the idle overlay seeked right after `start()` and stayed empty).
- **Preview clock:** monotonic within one playback (`TransportTiming.Steady`). The AudioTrack can report a lower
  position after the wall-clock stall fallback ran ahead; each backward step seeks every decoder.
- **Emulator clipboard:** the host clipboard bridge refuses clips over ~48 KB; the Copy read-back is INFO there.
- **Emulator harness ANRs (0.11):** up to design8b, Preview closed the camera on the main thread; the emulator's `CameraDevice.close()`
  takes ~5.2-5.4 s there. A FocusEvent pending from a just-dismissed sheet then becomes an input ANR, and with `hide_error_dialogs`
  Android kills the ANR'd app instead of asking. Wait for `hasWindowFocus()` before Preview (D-05). A system ANR dialog shown earlier
  in the run stays up and holds focus; `mCurrentFocus` does not name it, so search `dumpsys window windows` (`clear_sys_dialogs`).
- **Never close the camera on the main thread** (0.11 camfix): `CameraDevice.close()` blocks until the camera service disconnects
  (5.2-5.4 s on the emulator; input ANR from `onPause` in design8b). Main-thread code calls `VideoCapture.closeAsync()`; releases run
  one at a time on `VideoCapture.closer`. Open the next camera, start Preview decoders or an export only when the closer is idle
  (`whenIdle` / `awaitIdle`), never while a device is still being released. Keep a destroyed preview `SurfaceTexture` until its camera
  was released (return `false`, release it afterwards). The harness's `startActivityForResult` intercept swallows every activity start
  except `QaCover`; `getFrameAtTime(OPTION_CLOSEST)` returns the frame nearest to t, so time a frame by its own pts (`flashPts`).
- **Emulator takes need time** (0.11 camfix): the video starts only after the microphone set-up (0.3-1.8 s on the emulator) and the
  encoder waits for a keyframe; a harness take stopped 2.5 s after `recording` lost its video on design8b too (A/B 49026343948). Record
  harness takes for 7 s (`recordTake(n, 7000)`), and dump take endings (`--- take endings`) before blaming the camera.
- **Shared AudioTrack `output` (open since 0.10.1, needs approval):** the playback thread calls `at.release()` before clearing `output`;
  the capture thread's post-Stop monitor check can then hit a released track ("Unable to retrieve AudioTrack pointer for getPosition()")
  and the take is saved as Partial (camfix run 49021305509). Unpublish shared audio objects before releasing them.
- **Headphone monitoring is gain-staged like the export** (0.10.1): the export lowers the summed mix to −14 LUFS before its
  limiter; monitoring once fed the raw sum of 3+ takes straight into its limiter (THD+N −12…−23 dB, heard as distortion while
  overdubbing although the export sounded clean). `MonitorMix.backingTrim` + `tests/test_monitor_mix.py` guard this.
- **Clipping below full scale:** a device path can flatten the waveform at a fixed ceiling (all 0.10.0 phone takes peaked at
  exactly 17381 = −5.5 dBFS). Count flat tops (`AudioStats`), not only samples ≥ 32700.
- **Stop order:** `stopAll()` flushes the AudioTrack before the capture thread logs its summary; measure monitoring health
  during the take, never from after-stop values.
- **Camera look:** store exposure/ISO/WB only after AE and AWB converged; it is reused with AE/AWB off for the whole scene.
- **Bluetooth output delay changes per stream** (sprint): the earbuds' own delay, which AudioTrack timestamps do not report, is set
  when a Bluetooth stream starts. Two Headphone sync measurements 23 s apart on Redmi Buds 6 Play: −5.9 / +77.7 ms. A calibration is
  exact only for the stream it was measured in: `OutputKeepAlive` keeps one stream running while on screen, `calibrationEpochs` +
  `calibrationState` flag stale ones. `tests/test_musical_alignment.py` simulates the whole timeline with the app's timing classes.
  sync1: the delay also drifts for about two minutes after a stream starts (up to 14 ms/min, D3), so a Bluetooth calibration is
  trusted only when two probes of the same stream ≥ 20 s apart agree within 1 ms (`SyncState.settled`); a take without one is saved
  "timing unverified" and is re-timed (trim + video lead) by the next trusted Headphone sync of its stream. `onPause` must not end the
  keep-alive: Jammi's own save picker / share sheet pause Jammi too (`ownUi`, `onStop`).
- **Diag values must be finite** (sync1): Android's org.json refuses NaN/Infinity and the whole event was lost silently.
  `DiagText.jsonSafe` writes them as strings; keep every value going through `Diag.line`.
- **No `//` comments inside the long one-line methods:** everything after it on that line is commented out (sync1 build break). Use
  `/* … */`.
- **No automatic processing** (sprint): Smart Mix is a static balance and pan only (it used to high-pass, expand = noise reduction,
  compress and add room); "Dry" is bit-exact even with reverb sends set. Don't add processing the user did not choose.
- **Saved files must be read back** (sprint): the owner's exported diagnostics were empty while the clipboard worked. Every delivery
  path writes with "wt", syncs, reads back and compares (`FileCheck`), and logs `file-saved` / `file-save-failed`.
- **Bluetooth headset microphones** run in 16 kHz voice-call mode, which is a protocol limit. Recommend
  the phone microphone for music.
