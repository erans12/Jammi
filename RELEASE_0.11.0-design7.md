# Jammi 0.11.0-design7 — bold solid function colours on the approved design4 layout (GitHub Release `v0.11.0-design7-build29`, versionCode 39)

**Not on main.** Branch `claude/redesign-minimal`. Checkpoints: `claude/checkpoint-design4` (b8c8eb5, the approved
layout) and `claude/checkpoint-design6` (1c662f5, the pastel version). APK `Jammi-0.11.0-design7.apk`, sha256
`c88fb2a11934fedd30ae7936d68d2695df67811ad0fa59f751f0b106e55d511a`, certificate SHA-256 `C2C351FC…471877`.
Rollback: `v0.10.1-rollback7-build30` (versionCode 40, the 0.10.1 code unchanged) — `docs/ROLLBACK.md`.

## What changed (visual only: layout, navigation, engines and project format unchanged)
Primary controls are the owner's solid colours as the **whole background in their normal state**:

| Function | Colour | Ink (contrast) | Controls |
|---|---|---|---|
| Record | `#FF453A` | white 3.4:1 | record key (solid disc, white ring; white stop square while recording), Home "New jam" |
| Play | `#3478F6` | white 4.1:1 | stage play, the Mix sheet play bar, Listen together, Watch all takes, Preview Pause |
| Mixer | `#8957E5` | white 4.6:1 | stage mixer, Preview Mix, the selected Auto/Custom Mix tab, Smart Mix switch |
| Tempo | `#F9BF36` | dark 10.7:1 | Tempo tool, − / +, Tap tempo, Play click, selected countdown and beats, Click switch, BPM slider |
| Keep | `#20B981` | dark 7.1:1 | Keep · next layer, Apply scene |
| Effects | `#EC4899` | white 3.5:1 | selected sound, Amount slider |

White ink where it reaches ≥ 3:1 (labels on solid keys are bold), dark ink on tempo and keep (white would be 1.7:1 and
2.5:1). Play and mixer keys 56 dp (were 48) in the same row; corners 16–18 dp; 2 dp shadow on solid keys; key-like press;
disabled keys turn light grey. Choice groups (sound, countdown, beats, quality, positions) keep only the selected chip
solid so the choice stays readable. Secondary controls (Scene, Sync, Mic, header icons, list actions) stay neutral.

## Verified (how)
* 24/24 JVM tests and the numeric gate 25 PASS / 0 FAIL. `tests/test_design.py`: the six colours, solid normal state of
  16 primary controls, no pastel fills, ink contrast ≥ 3:1 computed from the colours; 20 of these guards fail on design6.
* Emulator API 34, final run **48679536167: 97 PASS, 0 FAIL**, 0 crashes, 0 ANRs — recording/preview/export E2E, legacy
  0.9.6 project, 4 takes, D-02 (sheets change no values), D-03 (48 dp), D-04 (labels), D-05 at 411/360/390 dp (font 1.3),
  install-over 26→39→40 (recordings md5, project file and firstInstallTime kept). Clean screenshots of every surface incl. Preview.
* App source (`src`, `res`, manifest) is identical to the signed build29 (commit 1dc7583) in every run; only the QA harness changed (`docs/QA_HISTORY.md`, design7 table).
* Design-mode stops in earlier runs: root cause found and fixed **in the harness**. Preview closes the camera on the main thread and
  the emulator's `CameraDevice.close()` takes ~5.3–5.5 s; a FocusEvent pending from the just-dismissed sheet then timed out (input
  ANR) and, with error dialogs hidden, Android killed the harness. A control run with the design6 UI stopped the same way.
  The harness now waits for the window's focus before Preview (guarded in `tests/test_design.py`, fails without the fix) and
  closes a lingering system ANR dialog ("Pixel Launcher isn't responding") before the screenshots.
* Run 48679531587 (same commit): 90 PASS / 4 FAIL — e2e Preview Pause and export slot checks when the fake camera started take 2's
  video late; the same class as design3 run #1 (engine code unchanged since 0.10.1). Design modes clean there too.

* Test change to disclose: in `tests/test_regressions.py` the brightness-control guard now asserts that
  `cameraLookRows(` is called exactly once inside `sceneSheet()` (the redesign moved it into the Scene sheet's Custom part with
  another container variable) instead of matching the literal `cameraLookRows(box);` anywhere.

## Not verified on the phone
* How long opening Preview blocks the screen on the Redmi (emulator: ~5.3 s in `CameraDevice.close()` on the main thread; a phone
  camera usually closes much faster). If it is slow there too, moving the camera close off the main thread is an engine change
  for the owner to approve.
* The colours, press feel and record key on the Redmi screen and in daylight.
