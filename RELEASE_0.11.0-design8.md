# Jammi 0.11.0-design8b: camera-first stage (GitHub Release `v0.11.0-design8b-build33`, versionCode 43)

**Not on main.** Branch `claude/redesign-minimal`, commit 5d71ca4. APK `Jammi-0.11.0-design8b.apk`, sha256
`38829903a3042d16f6e840c4062aa9afbddc3303227d531c60c6c25ae8abbb57`, certificate SHA-256 `C2C351FC…471877` (checked by CI).
Checkpoint before this work: branch `claude/checkpoint-design7` (d8fc986 = design7, release `v0.11.0-design7-build29`).
Rollback: `v0.10.1-rollback9-build34` (versionCode 44, the 0.10.1 code unchanged), see `docs/ROLLBACK.md`.
`v0.11.0-design8-build31` (versionCode 41, commit 51e5ad7) is superseded. It is the same build except that, while recording,
its disabled keys over the camera turned light grey.

Design target: the owner's mockup and `CLAUDE_DESIGN_BRIEF.md` (Design 8 handoff). Only UI code changed. Camera, audio,
DSP, metronome, synchronization, compositor, export and project format are untouched (`git diff claude/checkpoint-design7 -- src`
lists `MainActivity.java`, `JamIcon.java` and the new pure-Java `StageFrame.java` and `Ink.java`).

## What changed
### Camera geometry (P0)
* The record page has no side padding. The stage view is sized by `StageFrame.place` to the largest complete 9:16 frame:
  the full width when the height allows (it does on the emulator at 360, 390 and 411 dp and on the owner's Redmi
  screenshot), otherwise the full height. Because the stage is exactly 9:16, the existing `SceneLayout.fit` has no bars, so
  the camera preview, the take overlay, the scene guides and the 1080×1920 export keep one geometry. No algorithm changed.
  There is no stretching, extra zoom or crop, and no lens or camera setting changed.
* Over the image, in compact form: the header (Back, session name, Preview, Export) and the strip with elapsed time,
  takes, versions and tempo. At the bottom sit the message pill, the input meter, the transport (Play 56 dp, Record 72 dp,
  Mixer 56 dp) and the tools (Scene, Tempo, Sync, Mic/Phone, 56 dp). The record page is dark (`#0B0B0D`) with light
  system-bar icons. Home and the sheets keep the light design.
* Each new geometry is logged as `ui/stage-frame` (area, frame, x, y, widthPct, screen, density).

| Measured camera image width | Before (design7) | After (design8b) | How |
|---|---|---|---|
| Emulator 1080×2400, 411 dp | 792 px = 73.3 % | 1080 px = 100 %, 9:16 exact | pixels of the QA screenshots; QA `D-07` maps the camera TextureView through its transform |
| Emulator 360 dp (font 1.0) and 390 dp (font 1.3) | not measured | 1080 px = 100 % | QA `D-07` |
| Owner's Redmi screenshot (709 px wide) | 472 px = 66.6 % (the owner's screenshot) | 709 × 1260 at y = 94 = 100 % | `StageFrame.place` applied to that screenshot's proportions in `tests/test_camera_stage.py`; **computed, not measured on the phone** |

### Solid function colours (P0)
Every listed control has its colour as the whole background in its normal state. Ink is chosen by `Ink` from WCAG contrast:
icons need at least 3:1, and labels need 4.5:1 or the better of white and dark.

| Function | Fill | Icon ink | Label ink |
|---|---|---|---|
| Record / New jam | `#FF453A` | white 3.41:1 | dark 5.26:1 |
| Play | `#3478F6` | white 4.07:1 | dark 4.40:1 (4.5:1 not reachable with white or dark; the brief's colour is kept) |
| Mixer | `#8957E5` | white 4.61:1 | white 4.61:1 |
| Scene | `#0891B2` | white 3.68:1 | dark 4.86:1 |
| Tempo | `#F9BF36` | dark 10.68:1 | dark 10.68:1 |
| Sync | `#F97316` | dark 6.39:1 | dark 6.39:1 |
| Microphone / Phone | `#EC4899` | white 3.53:1 | dark 5.08:1 |
| Keep | `#20B981` | dark 7.09:1 | dark 7.09:1 |

* Keep appears only in the "Take saved" sheet after a take, as before.
* Effects keeps `#EC4899` (the brief does not name it), so it shares the Microphone colour.
* Disabled keys over the camera (all but Stop while recording) are dark glass with dim white ink (design8b, QA `D-08`).
  On the light pages the disabled fill stays light grey.

### Tests and harness
* `tests/test_camera_stage.py` (new) sweeps 128,898 viewports. For each it checks that the frame is inside the area, is
  9:16, and is full width when possible, and it checks the header rule. It checks that `SceneLayout.fit` of the frame has
  no bars, that the 1080×1920 camera buffer fills it, and that slot boundaries equal the export's. It also checks the
  Redmi-screenshot viewport and the contrast table above.
* `tests/test_design.py` has 22 new guards: 18 for design8, which fail on design7, and 4 for design8b, which fail on design8.
* `build.sh` now runs all 25 `tests/test_*.py` (5 were missing: monitor mix, audio chain, export timeline, camera stage and
  design). A guard makes every new test file part of the signed build. Build 33 ran all 25, and the numeric gate passed 25/0.
* QA: `D-07` measures the camera image (TextureView rectangle through its transform). `D-08` samples the disabled key fills
  in the recording look. When the monkey part records an ANR, the job log now shows the app's diagnostics and the main
  thread's stack.

## Verified (how)
* JVM: 25/25 tests and the numeric gate 25 PASS / 0 FAIL, locally and in the signed CI build 33.
* Emulator API 34, design8b, four runs: 48795659974 and 48799789684 **103 PASS / 0 FAIL**. Runs 48795598497 (102/1) and 48799726535 (101/2)
  each had one ANR in the monkey part: the app closes the camera on the main thread in `onPause` (stack in the job log), and
  that takes ~5 s on the emulator. Run 48799726535 also failed the synthetic `CAP-03` encoder flash check under host load 8.1.
  Neither involves UI code (camera lifecycle unchanged since 0.10.1, capture code since 0.9.8). Every run, design8's
  included, is in `docs/QA_HISTORY.md`.
* In every design8b run: `D-07` camera image 1080×1920 = 100 % at 411/360/390 dp, `D-08` disabled keys dark, `D-02`
  (sheets change no values), `D-03` (≥ 48 dp), `D-04` (labels), the recording/preview/export end-to-end checks (1080×1920
  export, both takes in their slots, preview equals export), the 0.9.6 project and the 4-take Preview.
* Install-over with the release-signed APKs: 39 → 43 → 44 (design7 → design8b → rollback9). The emulator checked that a
  1 MB recording keeps its md5, that the project file remains, that `firstInstallTime` is unchanged and that the app
  starts (two runs).

## Not verified on the phone
* The camera width on the Redmi itself. On the phone it depends on the real window and insets; the 100 % figure is
  computed from the owner's screenshot proportions, and the emulator measured 100 % at three widths.
* Field of view compared with the native camera app. Jammi records a 1920×1080 stream, and the native app may use another
  sensor crop or lens. This was not investigated on the device, and nothing about the lens or crop was changed.
* How the colours, the dark glass and the overlaid controls look in daylight on the Redmi screen.
* Whether the camera close that blocks the main thread on the emulator (~5.4 s) is noticeable on the Redmi (open item since
  design7; moving it off the main thread is an engine change for the owner to approve).
