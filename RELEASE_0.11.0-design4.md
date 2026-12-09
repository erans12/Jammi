# Jammi 0.11.0-design4 — minimal UI redesign, test build for approval (GitHub Release `v0.11.0-design4-build23`, versionCode 33)

**Not on main.** Branch `claude/redesign-minimal`. APK `Jammi-0.11.0-design4.apk`, sha256
`1eb75b74ae10e4a49e95d4f6d9c5cb4a3121e1777c567276f294fec0c0b6b6e2`, certificate SHA-256 `C2C351FC…471877` (checked by CI).
Installs over 0.10.1 (26) and keeps all projects. Rollback: `v0.10.1-rollback4-build24` (versionCode 34, the 0.10.1 code
unchanged) — see `docs/ROLLBACK.md`. Do **not** install design1 (27): it crashes at launch.

## What changed (UI only)
Changed files: `MainActivity` (UI), `JamIcon`, `res/values/styles.xml`, manifest version. Audio, recording, sync,
camera, compositing and export engines are untouched; the project JSON format is unchanged (only UI preferences
`mixCustom`, `tempoCustom`, `sceneCustom`, `exportCustom`, `takeCustom` were added).
* Light minimal palette (#F8F8F7 / #171719 / #686870 / #E4E4E7, red #F04444 only for record), light system bars.
* Home: wordmark, "New jam" tile, "Your jams" rows with a cover frame from the first take.
* Stage: time and BPM pills on the picture, colour-dot take chips, ring record button, Scene / Tempo / Sync / Mic.
* Sheets with a title and close button. Auto by default, **Custom** is a disclosure only (never changes values):
  Mix (Auto Mix / Custom Mix; sounds Dry, Natural = Room, Warm, Hall, Echo), Tempo, Scene, Take, Export.
* Every earlier control is still reachable (guarded by `tests/test_design.py`).

## Verified (how)
* 24/24 JVM tests and the numeric gate (25 PASS, 0 FAIL) after every step.
* Emulator API 34, run 48394574644: **94 PASS, 0 FAIL**, 0 crashes, 0 ANRs — full recording/preview/export E2E,
  legacy 0.9.6 project, 4-take preview and export, opening every sheet changes no value (D-02), every control ≥ 48 dp
  (D-03) and labelled (D-04) at 411 dp, 360 dp and 390 dp with font scale 1.3.
* Install over 0.10.1 → design4 → rollback4 with the release-signed APKs: recording md5, project file and
  firstInstallTime kept; installing the lower versionCode is refused (why the rollback has a higher one).
* Screenshots reviewed: Home, Stage, Auto Mix, Custom Mix, Tempo (+Custom), Scene (+Custom), Preview, Export, Take,
  Take saved, Sync, Microphone, at three widths.

## Not verified on the phone
* Look, readability and touch comfort on the Redmi Note 15 Pro+ (real screen, real fonts, gesture bar).
* Recording, monitoring, preview and export on the phone with this UI (engines unchanged, but not re-tested there).
* Installing over the owner's real 0.10.1 with real projects, and the rollback on the phone.
* TalkBack in practice (labels exist; not listened through).
