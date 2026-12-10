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
* Emulator API 34 run 48645632562: **91 PASS, 0 FAIL**, 0 crashes, 0 ANRs (the 3 clipboard read-backs were INFO:
  the emulator refuses clips > 48 KB) — recording/preview/export E2E, legacy, 4 takes, D-02/03/04 at 411/360/390 dp,
  install-over 26→39→40. Its screenshots were covered by a system dialog ("Pixel Launcher isn't responding"), so the QA
  script now hides system error dialogs before the screenshots (ANRs are still counted from logcat).
* Run 48650282063: clean screenshots; see `docs/QA_HISTORY.md` for the default-width design mode result.

## Not verified on the phone
* The colours, press feel and record key on the Redmi screen and in daylight.
