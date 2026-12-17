# Jammi 0.11.0-click1 (versionCode 49) — louder click in the headphones (fix A+B, step 1)

Branch `claude/nifty-pasteur-jk3moj`, on top of 0.11.0-sprint1 (47). Same package and signing key; the project format is unchanged.
versionCode 48 is taken by rollback2 (design8b code), so this build is 49.

## Owner findings (sprint phone test, 2026-12-17, Redmi + Redmi Buds 6 Play; docs/PHONE_TEST_0.11.0-sprint1.md)
- A: the metronome is very quiet in the headphones; it is audible only with the phone volume almost at maximum.
- B: while recording the second take, the first take is too loud in the headphones.
- D: click-to-take-1 timing not exact. Measured with claps: Take 2 − Take 1 = −30.7 ms with the default levels, −6.5 ms with Click 100 %
  and Previous takes 40 %, so D followed the levels (A + B), not an internal timing error.

## Root cause
The click was set by peak, not loudness. `MonitorMix.CLICK_SCALE` 0.5 put the default 80 % click "near -11 dBFS, a typical take level",
but a 20 ms click at a take's peak is much quieter than the take: -31.6 LUFS (77 BPM, `SmartMix.loudness`) against the owner's
-17.9 / -18.7 LUFS guitar takes. B is the same imbalance from the other side.

## Change (headphone monitoring only)
- `ClickTrack`: decay 340 → 1200 frames inside the same 20 ms; amplitude 27000 → 25035 so the peak stays ~23,500. Same pitches
  (1760 Hz accent, 1100 Hz), same timing, still silent between clicks.
- `MonitorMix.CLICK_SCALE` 0.5 → 0.9.
- Unchanged: export, mastering, timing, original recordings, project format, the Previous takes level. The click never enters the export.

## Verified (how)
- JVM: new `tests/test_click_level.py` (in build.sh) fails on the old code and passes now: default click −31.6 → −24.3 LUFS (+7.3 dB),
  100 % −29.7 → −22.4 LUFS; default click over a sustained full-level chord (−5.5 dBFS): limiter min gain −1.10 dB (77 BPM) / −1.35 dB
  (120 BPM), gate > −1.5 dB; click 100 % over that chord −2.14 / −2.37 dB (peaks only).
- All 31 `tests/test_*.py` pass (30 before the change, all passing); `qa/jvm/compare.sh … v097` 26 PASS, 0 FAIL before and after.
  test_musical_alignment's timing results moved by at most 0.002 ms.
- Not run: the emulator workflow (no camera, preview, composition, export or persistence change).

## Not verified on the phone
1. The click is clearly audible at a normal phone volume with the default settings (Click 80 %, Previous takes 100 %).
2. Guitar overdub on a guitar take: the click stays audible over the previous take; no pumping or distortion on the beats.
3. Clap measurement repeated with the default levels (Headphone sync first, without leaving Jammi): Take 2 − Take 1 within about 10 ms.
4. Whether B still needs step 2 (a lower default for Previous takes).

## Rollback
From 49, the older builds (47 sprint1, 48 rollback2) are lower and would be refused. Going back needs a rebuild of the wanted code with
versionCode 50 or higher. Do not uninstall: that deletes every project.
