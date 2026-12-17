# Sync fixes D1–D3 (2026-12-17) — engineering notes

Evidence: `docs/SYNC_INVESTIGATION_2026-12-17.md` (build 0.11.0-click1, versionCode 49). Base: `e665e28`
(branch `claude/nifty-pasteur-jk3moj`). Work branch: `claude/friendly-brahmagupta-19vn6s`. No version bump, no release, no merge.
D4 (Previous-takes level carried into New jam) is untouched, as requested.

| Commit | Defect | Change |
|---|---|---|
| `ee48346` | D2 | Click origin follows the play-from position: Review pause/resume/seek keep the metronome on the session's beat grid |
| `0742ec8` | D1 | A Headphone sync measurement from an earlier Bluetooth stream is never applied or shown as ready; such takes are marked "timing unverified" |
| `f50aa37` | D3 | A Bluetooth measurement is "Checking synchronization" until a later one in the same stream agrees; per-chirp evidence and stream age are logged |

## D2 — metronome after Review pause, resume and seek

**Root cause (deterministic).** The playback loop plays session sample `s` at output frame `prefix + s − startFrame`, but click phase `c`
at `c + clickOrigin` with `clickOrigin = warmup`. Any playback that starts at `startFrame ≠ 0` (Review Pause→Play, seek while playing,
`playAll(fromMs)`) shifted the click by `startFrame mod beat` and moved the bar accent. The visual beat (`beatTick`) had the same error.

**Fix.** `TransportTiming.clickOrigin(warmup, startFrame) = warmup − startFrame`, used by the audio loop and by `beatTick`
(`transportStart`). Recording starts at `startFrame = 0`, so recording, count-in, overdub and export are unchanged.

**Gate.** `tests/test_sync_digital.py` (registered in `build.sh`; `qa/sync/digital_timeline.py` now runs it). The click-origin and
visual-beat expressions are read out of `MainActivity.java` and compiled into the simulation, so the test measures the source as it is.
77/90/120/137 BPM: play from zero, recording with/without count-in, 3 backing layers, Review seek from 1000/7790/12345/30000 ms, two
Pause→Play cycles (hold position computed like `stageClockMs`), 3/4, 4-layer digital overdub, export. Per beat: click, backing and
click-vs-backing within 1 sample, accent on the session's bar start, visual beat changes on the click. Beats that would be rendered before
output frame 0 (inside the 160-frame limiter look-ahead, e.g. beat 0 of a play from zero) are skipped, as in the harness.

| | e665e28 | after `ee48346` |
|---|---|---|
| Scenarios | 30 PASS / **24 FAIL** of 54 | **54 / 54 PASS** |
| Worst click error | 656.69 ms (77 BPM, seek 12345 ms); pause/resume up to −585.33 ms | 1 sample (0.02 ms, beatFrame rounding) |
| Accent / visual beat | wrong bar position even when the click lands (e.g. 120 BPM from 1000 ms) | 0 errors |
| Recording / overdub / export | 0–1 sample | 0–1 sample (unchanged) |

## D1 — no stale Headphone sync

**Policy (`SyncTrust`, pure Java).** One rule for the Record screen, the Record button and the take start:

| Output | Measurement | State | Applied | Take `timing` |
|---|---|---|---|---|
| Bluetooth | from the stream that is playing, confirmed (D3) | READY | yes | `verified` |
| Bluetooth | from the stream that is playing, not confirmed (D3) | CHECKING | yes | `unconfirmed` |
| Bluetooth | from an earlier stream, or none | REQUIRED | **no** | `unverified` |
| Wired / phone | measured | READY | yes | `verified` |
| Wired / phone | not measured | NOT_MEASURED | no (as before) | `not measured` |
| any | take without backing and click | — | trim 0 (as before) | `unmonitored` |

**Trim of an unverified take: timestamps only** (correction 0), exactly what a never-measured route gets. Reason, from the investigation's
section 3 (applied value of each STALE take = the previous stream's Headphone sync measurement):

| STALE take | stale value applied | error with it (measured) | error with timestamps only (derived = residual + applied value) |
|---|---|---|---|
| B2 | +33.00 | −41.61 | −8.61 |
| B3 | −11.81 | +4.54 | −7.27 |
| B4 | −8.54 | +33.17 | +24.63 |
| B5 | +17.94 | −27.87 | −9.93 |
| median \|err\| | | 30.5 | 9.3 |

The stale value is a random value relative to the new stream (between-stream changes up to 48.8 ms); dropping it was better in 3 of 4
cases and in median and maximum. Neither is acceptable for music, so the take is marked and the user is told; Mix → Timing stays available.
The stale value stays visible only as "Last measurement: N ms · not used" in Headphone sync, and in the logs.

**A Bluetooth stream restart during a take** (keep-alive epoch changed between start and stop) also leaves a take that used a same-stream
value `unverified` (`capture/sync-stream-changed`).

**UI (existing places only, CLAUDE.md rule 5).**
- Record screen status line: "Quick calibration required · Bluetooth restarted since Headphone sync" / "… · tap Sync before recording"
  instead of "Ready…", whenever the next take is monitored (metronome on or earlier takes). Refreshed when the keep-alive stream starts,
  stops or is lost (`OutputKeepAlive.onChange`) and after each measurement.
- Footer Sync caption "Sync !" for every state except READY (before: stale showed "Sync").
- Record button: "Quick calibration required" (Calibrate / Record anyway) for REQUIRED; wired never-measured keeps "Calibrate first?".
- Headphone sync sheet: a stale value is "Last measurement: N ms · not used" plus "Quick calibration required: …".
- Take saved sheet: a red line for `unverified` / `unconfirmed`; versions list and Mix card: " · timing unverified" / " · timing not confirmed".
- Status after the take: "Saved · timing unverified · …" / "Saved · timing not confirmed · measure again in Sync".

**Persistence.** New per-take keys `timing`, `timingCorrection` (frames of measured correction inside `trimFrames`) and `timingStream`
(`epoch@streamStartMs`), written next to the old keys and read with `optString/optInt` defaults. No key renamed, no original rewritten,
`trimFrames` semantics unchanged. Older takes load with `timing = ""` (no claim, no mark). Older app versions ignore the new keys.

**Logs.** `capture/sync-decision` (state, applied, stale, stored value, stream, stream age, verdict), `capture/summary` (`syncState`,
`syncApplied`), `take/registered` (`timing`, `timingCorrectionMs`, `stream`), `calibration/pre-record-check`, `calibration/record-screen`.

## D3 — stream settling

**Evidence.** 4 of 5 fresh-calibrated takes 77–123 s after a stream start drifted −14.1, −3.4, −4.7, −7.1 ms/min (B5 +0.1); takes
≥ 7 min after a start ≤ 0.22 ms/min; the owner's measurements 9/43/85 s after a start: +0.04/−3.98/−8.75 ms; Android timestamps did not
follow it (B1: timestamp offset +0.03 ms while the acoustic residual moved −14 ms/min). Mechanism unproven (hypothesis: earbud jitter buffer).

**What changed (detection and honest state, no masking):**
- `LatencyProbe.measureDetailed`: per-chirp delay and correlation score, spread. The correction (median) and the acceptance limits
  (score ≥ 0.40, spread ≤ 8 ms) are unchanged. `calibration/measured` logs `chirpDelaysMs`, `chirpScores`, `chirpSpreadMs`, `streamAgeMs`.
- `SyncTrust.Ledger`: each route key's measurements in its newest stream (a new stream starts over). After each measurement
  `calibration/settle` logs the verdict, the change, the distance in time and the rate.
- Rule: a Bluetooth measurement is trusted (READY) when the latest measurement is precise (chirp spread ≤ 1 ms), agrees with the previous
  one, and agrees with one at least 30 s earlier; "agree" = differ by ≤ max(1 ms, 2 ms/min × distance). Otherwise CHECKING (applied, not
  trusted): SINGLE ("measure once more … 30 s or more later"), MOVING ("delay changed X ms in Y s"), IMPRECISE ("test sounds differed …").
- Limits come from the engineering targets in the investigation (section 7: drift ≤ 2 ms/min; agreement 1 ms → 30 s), not from this phone
  or these earbuds. `SyncTrust` reads no clock and never waits: a still delay is READY as soon as two measurements 30 s apart agree
  (tested 36 s after a stream start); a moving delay is never READY however long the stream has run.
- Every take logs the stream age and the verdict at its start.

**Replay of the investigation's numbers** (`tests/test_musical_alignment.py`, probes measured by the app's `LatencyProbe` through
simulated audio, then `SyncTrust`):

| Series | Verdicts | State |
|---|---|---|
| Owner 13:22: +0.04 / −3.98 / −8.75 ms at 9 / 43 / 85 s | SINGLE, MOVING, MOVING | never READY |
| Epoch 5: −8.15 @289 s, −14.94 @362, −14.96 @390, −14.58 @417, −15.83 @1085 | SINGLE, MOVING, MOVING, CONFIRMED, CONFIRMED | READY from 417 s |
| Drift −14.08 / −3.37 / −4.67 / −7.06 ms/min, two measurements 40 s apart | MOVING | CHECKING |
| Drift +0.14 / +0.22 / +0.11 ms/min | CONFIRMED | READY |
| Still delay at 5 / 20 / 36 s | SINGLE, SINGLE (15 s apart), CONFIRMED | READY at 36 s |

**Cost for the musician (owner decision).** With Bluetooth, "Ready" now needs two Headphone sync measurements at least 30 s apart in the
same connection (about 2 × 6 s of probing), after every stream restart. Recording is never blocked: CHECKING takes use the latest
same-stream value and are marked "timing not confirmed".

**Not done, on purpose:** no fixed wait or settle timer; no device-specific values; probe signal unchanged (6–8 chirps and a stricter
acceptance were recommended, but would change calibration behaviour without phone data: per-chirp logging comes first); no automatic
re-timing (below).

## Not implemented (optional or out of scope)

- **Non-destructive re-timing of a stream's takes from a later same-stream measurement** (optional): not done. `trimFrames` also feeds the
  video lead (`VideoTimeline.leadMs(…, trim)`), so a re-timing must move the video lead with it, and a take recorded early in a stream
  (D3) is not necessarily right with a later measurement. Not small and not phone-verifiable today. The per-take `timing`,
  `timingCorrection` (base trim = `trimFrames − timingCorrection`) and `timingStream` fields make it possible later for takes recorded from
  this build on.
- Keeping the keep-alive stream through Jammi's own system pickers (investigation §6.3), audio source in the route key (§6.7), D4.

## Verified (how)

- **D2:** `tests/test_sync_digital.py`: 24/54 FAIL on `e665e28` (run in a worktree of `e665e28`), 54/54 PASS after the fix; recording,
  count-in, overdub and export still 0–1 sample.
- **D1:** `tests/test_musical_alignment.py` stale-stream session asks `SyncTrust`: the stale value is refused (not applied, never READY,
  take `unverified`, notice "Quick calibration required"), and the take lands where the timestamps put it (76.9 ms for a 77.7 ms
  unreported delay, instead of 83.6 ms with the stale value); a re-measure in the new stream aligns take 2 within 0.33 ms of take 1.
  `tests/test_regressions.py` D1 tripwires (capture gated by the decision, ready text only via `readyText()`, Sync caption, Record
  question, marks, additive JSON with `opt*`). Both fail on `e665e28`.
- **D3:** `tests/test_latency.py` (per-chirp delays/scores/spread reported, median identical to `measure()`); replay table above;
  `tests/test_regressions.py` D3 tripwires (no clock or wait in `SyncTrust`, evidence logged). All fail on `0742ec8` (D1 only).
- **No regressions (JVM):** all 32 `tests/test_*.py` pass and `qa/jvm/compare.sh src/com/jammi/studio v097` prints 26 PASS / 0 FAIL after
  each stage (baseline at `e665e28`: 31/31 files and 26/0).
- **Compiles:** every source file with ECJ 3.38.0 `-8` (the build's flags) against Robolectric `android-all` 15 (API 35 framework
  classes; `dl.google.com` is blocked here, so not the SDK's `android.jar`). `e665e28` compiles the same way.
- **Emulator (no regression, D1 code runs on Android):** run 50102225331, 127 PASS / 0 FAIL, see "Emulator run" below.

## Not verified on the phone

- Everything on the Redmi: the Record screen texts and refresh after Home / shade / save picker, the dialogs, the marks, Review
  pause/seek by ear, install over 0.11.0-click1 with real projects.
- Whether the D3 rule fits real probes: the per-chirp spread on the phone (is 1 ms realistic? the simulated chirps have no spread at
  all), how long settling really lasts, other earbuds. Every limit here is derived from targets, not measured on the device.
- That timestamps-only is the better default for unverified takes beyond the 4 measured STALE takes (derived numbers).
- Bluetooth headset microphone (call mode, SCO) is treated as before (not a media stream, measurement kept).

## Emulator run

`qa/sync-d1-d3` = `f50aa37` (all app code of D1–D3), run 50102225331, attempt 2 (attempt 1 stopped before the build: the ECJ download
from Maven Central returned HTTP 404 on the runner; the same URL answered 200 from here, and attempt 2 downloaded it): **127 PASS,
0 FAIL**, 252 INFO, 0 ANR reports in every mode. Against the last passing run (`qa/sprint-4`, 49866069371: 123 PASS, 1 FAIL) no check got
worse: L-02 (known emulator take-timing flake) and E2E-08d/11d/14d diagnostics-copy are PASS now; every other check has the same status.
Legacy 0.9.6 project open and export (E2E-12/13/14) PASS; lifecycle L-00…L-04 PASS; takes 1–4 with video PASS. The app's own log on the
emulator shows the new decision: `capture/sync-decision` state NOT_MEASURED, not applied (no headphones, never measured), and
`take/registered` with `timing` "unmonitored" (take 1) and "not measured" (take 2).
Not covered there: the emulator has no Bluetooth (no stale / checking / confirmed state), Review by ear, and the UPG install-over chain
installs published release APKs (design8b → sprint1 → rollback2), not this branch's build.

## D3 phone measurement plan (loopback rig of the investigation, ~45 min)

Rig: one earbud fixed at the phone microphone (as in `qa/sync/loopback_adb.sh`), quiet room, normal volume, Diagnostics shared at the end.
1. **Settling curve, 3 streams.** Open Jammi (new stream: note `sync/keepalive-started` epoch). Headphone sync → Measure every ~30 s for
   10 min without leaving Jammi (20 measurements). Then Home for 10 s, back (new stream), repeat; 3 streams in total.
   Read `calibration/measured` (correction, `chirpDelaysMs`, `chirpSpreadMs`, `streamAgeMs`) and `calibration/settle` (verdict, rate).
2. **Analysis.** Per stream: correction vs stream age, rate per minute; settling time = first age after which |rate| ≤ 2 ms/min holds;
   chirp spread P50/P95 (validates the 1 ms precision limit); first READY vs settling time (READY must not come before it).
3. **Takes against the state.** In one fresh stream: a 60 s loopback take while CHECKING (about 1 min old), then measure until READY and
   record a 60 s take. `python3 qa/sync/loopback_analysis.py <ecj> take …` on both: expect the CHECKING take to show the drift and the
   READY take residual ≤ 3 ms median, P95 ≤ 5 ms, drift ≤ 2 ms/min.
4. **Stale path.** After a confirmed stream, press Home and return, record one take with "Record anyway": it must be marked
   `unverified` and its residual should be close to the stream's own Headphone sync value (timestamps only).
5. If available, repeat step 1 with a second earbud model.
Decision afterwards: keep the rule if READY never precedes settling and the spread fits; otherwise revisit the 1 ms / 30 s limits or the
probe (more chirps) with those numbers.

## Phone acceptance checklist (short)

1. Install over 0.11.0-click1: every project opens; old takes show no timing mark.
2. Earbuds on, metronome on, Record screen: "Quick calibration required · tap Sync before recording", footer "Sync !".
3. Sync → Measure: dialog says to measure once more 30 s or more later; Record screen "Checking synchronization · …".
4. ≥ 30 s later measure again: "Confirmed … Ready to record" (or "The delay changed …": measure again). Record screen shows "Ready…".
5. Record a take: "Saved · ready for another layer".
6. Home, return: "Quick calibration required · Bluetooth restarted since Headphone sync"; Record → "Quick calibration required" →
   Record anyway → Take saved shows "Timing unverified …"; Mix card shows "· timing unverified".
7. Review: Play, Pause at an odd moment, Play; and drag the seek bar while playing: the metronome stays on the takes' beat, accent on 1.
8. Wired headphones (if available): no new warnings.
9. Share diagnostics.

## Rollback

Each defect is one commit on top of `e665e28` (`git revert` per commit). The new JSON keys are additive and ignored by older builds; a
rollback build still loads projects saved by this code. A rollback release needs a higher `versionCode`.
