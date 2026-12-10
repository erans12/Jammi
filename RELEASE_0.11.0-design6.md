# Jammi 0.11.0-design6 — colour and touch polish on the approved design4 (GitHub Release `v0.11.0-design6-build27`, versionCode 37)

**Not on main.** Branch `claude/redesign-minimal`; checkpoint before the polish: branch `claude/checkpoint-design4` (b8c8eb5,
release `v0.11.0-design4-build23`). APK `Jammi-0.11.0-design6.apk`, sha256
`6e07e39c53726317af6216234e6bec91cd83a552dd8f9fae6f8e748000d2a1c5`, certificate SHA-256 `C2C351FC…471877`.
Rollback: `v0.10.1-rollback6-build28` (versionCode 38, the 0.10.1 code unchanged) — `docs/ROLLBACK.md`.

## What changed (visual only: no layout, navigation or engine change)
Files: `MainActivity` (button helpers and the colour of specific controls), `JamIcon` (record key, icon strokes), manifest.
* One colour family per function — pastel fill with a richer ink of the same hue, or a solid fill when selected:
  record coral `#E0503C`, playback blue `#2F6CC9`, mixer lavender `#6B54C9`, tempo amber (`#9A5B00` ink, `#F2B54A`
  selected fill with dark text), keep/confirm mint `#1B8159`, effects pink `#BF3F78`. Contrast ≥ 4.1:1 ink on pastel,
  ≥ 4.8:1 white on the solids.
* Record: a white key with a 3.5 dp coral rim and a coral disc, 2 dp shadow; while recording a pastel-coral key with a
  rounded stop square.
* Every button and icon: key-like press (dips to 94 %, springs back), disabled fill/text, a deeper fill when active
  (e.g. Tempo while the metronome is on). Switches and sliders take their function colour.
* Secondary controls neutral: white keys with a hairline (Scene, Sync, Mic, header icons), grey list actions.
* Home: the New jam tile in pastel coral. Icons: 1.8 stroke, softened play/stop, play optically centred. No gradients.

## Verified (how)
* 24/24 JVM tests (+ 12 new guards in `tests/test_design.py`, failing on design4) and the numeric gate 25 PASS / 0 FAIL.
* Emulator API 34 run 48606615370: **94 PASS, 0 FAIL**, 0 crashes, 0 ANRs — recording/preview/export E2E, legacy,
  4 takes, sheets change no value, 48 dp targets and labels at 411/360/390 dp + font 1.3, install-over 26→37→38.
* Screenshots of Home, Stage, Mix (Auto/Custom), Tempo (+Custom), Scene, Take saved, Preview, Export, 360/390 dp.

## Not verified on the phone
* The colours, press feel and record key on the real screen; the recording state of the record key (no screenshot:
  the design mode does not record).
