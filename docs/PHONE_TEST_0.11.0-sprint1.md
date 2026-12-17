# Phone test: Jammi 0.11.0-sprint1 (versionCode 47) on the Redmi Note 15 Pro+ — 2026-12-17

Device: Xiaomi 2510ERA8BG (REDMI Note 15 Pro+ 5G, flourite), Android 16 (SDK 36), Xiaomi OS3.0.308.0, ADB serial `6b2dea2d`.
Headphones: Redmi Buds 6 Play (A2DP). Microphone: phone microphone, source Auto (= Raw / UNPROCESSED).

Checks are the seven in RELEASE_0.11.0-sprint1.md, "Not verified on the phone". Claude ran them over ADB with the owner at the phone
for checks 2–5. No code, phone setting, permission or other app was changed. Inside Jammi, Smart Mix and the audio source were left as
they were (Smart Mix on, source Auto).

## Install
- APK: release `v0.11.0-sprint1-build37`, `Jammi-0.11.0-sprint1.apk`, 442,838 bytes, SHA-256 `5949e766…62da7` (matches docs/ROLLBACK.md).
- Signing certificate SHA-256 read from the APK v2/v3 block: `C2C351FC…471877` (the release key).
- `adb install -r` over design8b (43): Success. `firstInstallTime` unchanged (2026-11-15); all projects listed and the Dec 16 two-take
  project opens and plays. From now on going back means rollback2 (48).

## Results

| # | Check | Result | Evidence (how) |
|---|---|---|---|
| 1 | Save diagnostics · TXT | **PASS** (Copy match not verified) | Two saves: 537,595 and 669,031 bytes in Downloads/Jammi; `file-saved` with `written` = `readBack`, `firstDifference` −1; header and `===== end of report =====` present (files pulled over ADB). The clipboard copy could not be read over ADB, so "matches Copy" is not verified. |
| 2 | Headphone sync twice without leaving Jammi | **PASS** (interval 42 s, not 60 s) | −3.98 ms (spread 1.0 ms) and −8.75 ms (spread 0.5 ms), both `keepAliveEpoch` 3, `sameStream` true; difference 4.8 ms (before the sprint: −5.9 / +77.7 ms). |
| 3 | Overdub at 77 BPM with the Buds | **Log PASS, by ear PARTIAL** | Take 3 and Take 4 (56.0 s / 56.7 s, 1677 / 1700 frames, 1080p, not partial): `calibration: bluetooth, same stream as the measurement (epoch 3)`, `correctionMs` −8.75, `offsetDriftMs` −0.26 / +0.07, `monitorStalls` 0, `underruns` 0. Owner: the click is too quiet, take 1 is too loud while overdubbing, and the click-to-take-1 timing is somewhat better than before but not exact (owner findings A, B, D below). |
| 4 | Smart Mix on/off | **No audible difference** (owner); controls hard to use | The log shows `smart-mix` toggled off/on several times during `Play mix` (Custom Mix, Sound Dry). Owner: "not sure I heard any difference": no hiss change and no added room were heard. The level/pan change was not heard either. Owner finding C below. |
| 5 | Compare sources with a loud strum | **PASS: only Raw clips** (second run) | Run 2 (owner strumming before the start): Raw −5.5 dBFS, 18 flat tops, longest 39, **DISTORTED**; Performance −6.5 / 0; Camcorder −5.8 / 0; Mic −4.1 / 0; Voice −17.6 / 0; app's pick: Mic. Run 1 was not usable (Raw slot −32 dBFS, playing had not started). The −5.5 dBFS (17381) ceiling exists only on the UNPROCESSED path: Mic passed it without flat tops. KEEP CURRENT was pressed; the source is still Auto. |
| 6 | Recording quality 4K | **Front: PASS (seen). Rear: from diagnostics only** | Scene sheet (front camera project): "4K ✕", "4K not available on the front camera: this camera offers video up to 3264x1836, no 3840x2160 stream." Diagnostics, Camera 0 (back): "4K recording: available (3840x2160 at 30 fps)", H.264 encoder `c2.qti.avc.encoder`. The rear camera's sheet was not opened (that would switch the project's camera). |
| 7 | Preview of two 1080p takes | **PASS** | Dec 16 project, Take 2 + Take 4 (1080x1920 decoders): `visuals-closed` `steadyFps` 29.9, 1672 steady frames over 56.1 s, `lateFrames` 4 (`worstLateMs` 439), `worstGapMs` 59, `decoderErrors` 0. |

Errors: Problems in this app session 0 (both diagnostics files); no crash, no ANR. The only E-level logcat lines of the Jammi process are
`AudioEffect … could not create effect 0a8abfe0-654c-11e0-ba26-0002a5d5c51b` during Compare sources (the AGC type: the phone has no AGC
effect to switch off; the mic report shows `effects: ""`).

## Owner findings (2026-12-17, reported in Hebrew, translated)

| Id | Finding (owner's words, translated) | Check |
|---|---|---|
| A | The metronome is very quiet in the headphones; it can only be heard with the volume turned almost all the way up. | 3 (overdub with click at 77 BPM) |
| B | While recording the second take, the first take is too loud in the headphones. | 3 (overdub monitoring) |
| C | Controlling Smart Mix, Auto Mix and the related options feels clumsy and inconvenient. | 4 (Smart Mix on/off) |
| D | The sync between the metronome and the first take was somewhat better this time than in earlier tests, but still not fully accurate. | 3 (and 2, which supplies the correction used) |

None of the owner findings is about check 5. Check 1, 6 and 7 were run without the owner.

### Settings in effect when A, B and D were heard (facts only, no root cause yet)
- Tempo sheet: Click on, 77 BPM, 4 beats per bar, one-bar count-in on, countdown 5 s, **Click level 80 %**, Headphone mix while
  recording: **Previous takes 100 %**, **Headphones overall 100 %**.
- Take 4's playback (`audio-health`): output Redmi Buds 6 Play, `backingTrimDb` 0, `limiterMinDb` 0 (the monitor limiter never
  reduced), 0 underruns.
- Correction applied to both takes: −8.75 ms (the second Headphone sync), same stream. The log shows no timing error over the take
  (`offsetDriftMs` −0.26 / +0.07 ms). Finding D is therefore not explained by the logged values. Where the remaining offset comes from
  is not determined; it needs a measurement, for example of the click against take 1 in the exported or monitored audio.

## Other observations (not fixed)
- The Smart Mix caption still says "Places, balances and **cleans** each take." Since d1e1ce3 Smart Mix no longer cleans (level and pan
  only).
- After Compare sources finishes, the stage status line keeps "Source 5 of 5 · Voice · keep playing loud".

## Not verified on the phone
- Check 1: the saved file against the Copy diagnostics clipboard text.
- Check 2: two measurements a full minute apart (this run: 42 s).
- Check 6: the rear camera's Recording quality sheet (diagnostics only).
- Check 4: the level/pan difference as a measurement (only listening was done).

## Finding D measurement: claps on the click (2026-12-17, 13:56–13:57)

Setup: new jam "Session Dec 17 · 13:54", 77 BPM, 4/4, one-bar count-in, Click level 80 %, Previous takes 100 %, Redmi Buds 6 Play.
The owner clapped on every click: Take 1 over the click alone, Take 2 over the click and Take 1. The untouched takes were exported with
"Developer · original take audio · ZIP" (saved through the picker into Downloads/Jammi: 2,350,593 bytes, `file-saved` read back
identical). Each clap onset (first sample above 25 % of the clap's peak) was placed on the take timeline as raw frame − `trimFrames`
(205078 / 205632, equal to the logged `trimMs`). Click n sits at `ClickTrack.beatFrame(n, 77)` on that timeline (prefix = 0.5 s warm-up +
one count-in bar). Offset = onset − nearest click; negative = early.

| Take | Claps | Mean | Median | SD | Range |
|---|---|---|---|---|---|
| Take 1 (click only) | 24 | −11.2 ms | −8.5 ms | 22.8 ms | −67 … +33 ms |
| Take 2 (click + Take 1) | 32 | −39.6 ms | −42.5 ms | 25.1 ms | −90 … +20 ms |
| Take 2 − Take 1, same beat | 24 pairs | −30.7 ms | −34.0 ms | 25.4 ms | |

- **Calibration was STALE for both takes.** At 13:52:45 Jammi was paused (a Gemini overlay opened over it): `keepalive-stopped`
  epoch 3, "Jammi left the screen", then a new stream, epoch 5. Both takes log `calibration: bluetooth, STALE … (measured in epoch 3, now 5)`
  with correction −8.75 ms. The app detected it as designed. Take 2's save message warns about it; Take 1's message showed the input
  distortion warning instead (that message has priority), so the stale warning was not shown for Take 1.
- A stale calibration error shifts both takes by the same amount against the click, so it does not explain the −31 ms gap between them.
- Take 1's −11 ms mean is within normal human anticipation of a click; it cannot be separated from a calibration error with this test.
- Take 2 lands about 31 ms earlier than Take 1 on the same beats. Over 24 pairs (SD 25 ms) this is well beyond chance (standard error
  about 5 ms). In the mix, the second layer's claps are heard ~30 ms ahead of the first. Whether the cause is the player (following
  Take 1 in the headphones) or the overdub monitoring path is **not determined**.
- The alignment offsets of the two takes differ (`offsetMs` 664.36 vs 675.89 ms in the same stream); trim compensates for both, so this is
  recorded only as a fact.
- Clapping caused flat tops on Take 1 at the −5.5 dBFS Raw ceiling (15 flat tops); onsets are unaffected.

- **Owner's clarification (2026-12-17):** in the headphones Take 1's claps were very loud and the click was quiet, so it was hard not to
  follow the claps instead of the click. This can explain Take 2 being early. The measurement therefore does **not** isolate an internal
  timing problem in the app; it is consistent with findings A and B (quiet click, loud previous take).

Next measurement, owner's conditions: first balance the click against the previous take (or mute the previous take), so the player follows
the click. Headphone sync again in the current stream, then Take 3 with "Previous takes" at 0 % (click only) and Take 4 with the click and
the previous take balanced, without leaving Jammi.

### Other observations during this measurement
- New jam ignored three taps around 13:53 (no log line), then worked at 13:54. `newProject()` returns silently while `active()` is true,
  but the diagnostics saved in between show recording, playing and exporting false; `busy`, `captureWorking` and `playbackWorking` are not
  in the report. Cause not found.
- Opening the Dec 16 project (check 7) changed its list date from Dec 16 to Dec 17.
- Downloads already held `Jammi-original-takes.zip` and `Jammi-diagnostics (1).txt` of 0 B from Dec 16 (the empty-file bug fixed in this
  sprint). They were left untouched.

## Finding D measurement, run 2: balanced levels, fresh calibration (2026-12-17, 14:06–14:08)

Setup: new jam "Session Dec 17 · 14:05", 77 BPM, 4/4, one-bar count-in, countdown 5 s. Levels, fixed for both takes: **Click level 100 %**
(the maximum), **Previous takes 40 %**, Headphones overall 100 %. Headphone sync measured first in this stream: −17.27 ms, spread 0.64 ms,
32 samples, `keepAliveEpoch` 6. Both takes log `calibration: bluetooth, same stream as the measurement (epoch 6)`. Same export and analysis as
run 1 (`Jammi-original-takes-run2.zip`, 2,636,412 bytes, read back identical; `trimFrames` 209561 / 204473).

| Take | Claps | Mean | Median | SD |
|---|---|---|---|---|
| Take 1 (click only) | 36 | −16.8 ms | −17.5 ms | 27.3 ms |
| Take 2 (click + Take 1 at 40 %) | 25 | −29.3 ms | −34.0 ms | 24.7 ms |
| Take 2 − Take 1, same beat | 25 pairs | **−6.5 ms** | −11.0 ms | 23.7 ms (standard error 4.7 ms) |

| Run | Levels | Calibration | Take 2 − Take 1 (mean) |
|---|---|---|---|
| 1 | Click 80 %, Previous takes 100 % | STALE (epoch 3 → 5) | −30.7 ms |
| 2 | Click 100 %, Previous takes 40 % | same stream (epoch 6) | −6.5 ms |

- With the click clearly audible and the previous take lower, the second layer lands within about 7 ms of the first, which is about 1.4
  standard errors: not distinguishable from zero with 25 pairs. Run 1's −31 ms gap followed the levels, as the owner described: the loud
  previous take pulled the claps. Two things changed between the runs (levels and a fresh calibration); a stale calibration shifts both
  takes equally, so the levels are the likely cause.
- No internal take-to-take timing error larger than about 10 ms is visible on the phone in this setup.
- Both takes sit 17–29 ms before the click on average. This is within normal human anticipation of a click and cannot be separated from a
  constant calibration error by clapping. A loopback measurement (no human) would be needed for that.
- Finding D is therefore mostly explained by findings A and B (quiet click, loud previous take). A + B are the fix to make first.

### More observations in run 2
- The "+" icon in the middle of New jam does not respond (5 of 5 taps at the icon), while a tap elsewhere on the same tile opens a jam
  (2 of 2). This explains "New jam ignored three taps" above.
- Problems in this app session: 3 × `composition clip-stalled` (overlay mode, `decodedMs` 0), each the moment the save picker opened over
  Jammi (13:58:23, 14:09:15). Probably the overlay decoders stopping at pause; not investigated.
- The save picker pauses Jammi, so the Bluetooth keep-alive stops and the next take would need a new Headphone sync (epoch 6 → 7).

## Fix A+B (step 1): a louder click in the headphone mix (not built or tested on the phone yet)

Root cause: the click was set by peak, not by loudness. `MonitorMix.CLICK_SCALE` 0.5 was chosen so the default 80 % click peaked "near
-11 dBFS, a typical take level", but a 20 ms click at a take's peak is far quieter than the take. Measured with `SmartMix.loudness` at
77 BPM, the default click was -31.6 LUFS through the monitor mix; the owner's guitar takes were -17.9 / -18.7 LUFS. "Previous takes too
loud" is the same imbalance seen from the other side (`backingTrim` lowers the backing only above -14 LUFS, so one take is never lowered).

Change (monitoring only; export, timing, originals and the project format are untouched; the click is still never in the export):
- `ClickTrack`: decay 340 → 1200 frames inside the same 20 ms (960 frames), amplitude 27000 → 25035 so the peak stays ~23,500
  (the headroom check in test_stereo still holds). +2.3 dB loudness at the same peak.
- `MonitorMix.CLICK_SCALE` 0.5 → 0.9: +5.1 dB.
- "Previous takes" is unchanged (step 2 only if the phone test still finds the take too loud).

Measured (JVM, `tests/test_click_level.py`, new; fails on the old code):

| | Before | After |
|---|---|---|
| Default click (80 %), 77 BPM | -31.6 LUFS, peak -10.8 dBFS | **-24.3 LUFS**, peak -5.7 dBFS |
| Click 100 %, 77 BPM | -29.7 LUFS | -22.4 LUFS |
| Limiter min gain, default click over a sustained full-level chord (-5.5 dBFS) | 0.00 dB | -1.10 dB (77 BPM), -1.35 dB (120 BPM); gate > -1.5 dB |
| Limiter min gain, click 100 % over that chord | 0.00 dB | -2.14 / -2.37 dB (peaks only, not gated) |

Tests: before the change 30/30 tests and gate 26 PASS / 0 FAIL; after it 31/31 (with test_click_level, added to build.sh) and gate
26 PASS / 0 FAIL. test_musical_alignment's timing results moved by at most 0.002 ms.

Not verified on the phone. Phone acceptance (needs a signed build, versionCode 49 or higher):
1. New jam, 77 BPM, Click on, default levels (Click 80 %, Previous takes 100 %): the click is clearly audible at a normal phone volume.
2. Overdub a guitar take on a guitar take: the click stays audible over the previous take; no pumping or distortion on the beats.
3. Repeat the clap measurement (Headphone sync first, default levels): Take 2 − Take 1 within about 10 ms.

## Phone test of 0.11.0-click1 (versionCode 49, run #39, commit 2bd4686), 2026-12-17 15:39-15:51

Install: release asset of run #39 (tag `v0.11.0-click1-build39` → 2bd4686), SHA-256 `7011ce7d…40e2b8` = release digest, certificate
C2C351FC…471877 (keytool), `adb install -r` over 47; firstInstallTime 2026-11-15 kept; all 5 projects listed; app log `version 0.11.0-click1`.

Session "Session Dec 17 · 15:43", 77 BPM, default levels (Click 80 %, Previous takes 100 %), Redmi Buds 6 Play, phone microphone,
two guitar takes. Headphone sync −7.125 ms (spread 0.49 ms, 32 samples), both takes "same stream as the measurement (epoch 3)".

| | Take 1 | Take 2 (overdub) |
|---|---|---|
| Length, loudness | 67.5 s, −20.2 LUFS | 64.4 s, −17.9 LUFS |
| Input | clean | **ceiling-clip** (129 flat tops at −5.5 dBFS; the known device ceiling, not the click) |
| Headphone limiter (`limiterMinDb`) | 0 dB | **0 dB** with the louder click over take 1 |
| `backingTrimDb` | 0 | 0 |
| Underruns | 0 | 1, at 0 ms (stream start) |
| Alignment drift | −0.01 ms | +0.44 ms |

Owner (by ear): **levels reasonable** (A and B acceptable with the defaults). **Sync:** take 1 felt on the metronome; take 2 felt less on it.

Timing measurement from the original audio (ZIP `Jammi-original-takes-click1.zip`, trim 208295 / 211106 frames): **inconclusive**.
Guitar attacks lock only weakly to the 77 BPM grid (phase strength 0.05-0.16 of 1, against near-1 for claps), so the per-beat offset
cannot be read reliably. The dominant periodicity of the attacks is 153.2/min in take 1 (eighths at 76.6 BPM, on tempo) and 147.8/min
in take 2 (eighths at 73.9 BPM): a hint that take 2 ran slower than the click, consistent with the owner's feeling, but not proof.
Nothing in the log points to an app timing fault in take 2 (same calibration stream, drift +0.44 ms, no underruns after the start).

Not verified: the take 2 timing in ms. Next: the clap measurement with the default levels (checklist item 3), which measures reliably.
