# Recording quality investigation (2026-12-20/21, local Mac session)

Owner report: moderate acoustic guitar, Jammi warned "input distorted", the second layer sounded very poor. Sync is better and must
be preserved. Session `Session Dec 20 · 17:30` (`session-c230b045-…`), active takes Take 2 (slot 0) and Take 10 (slot 1).

## Baseline
- Installed before this session: **0.11.0-sync1, versionCode 50 = commit `d1619d5`** (tag `v0.11.0-sync1-build40`). Proven: the APK
  pulled from the phone has SHA-256 `9391e48f…6a4f4`, the hash in RELEASE_0.11.0-sync1.md. `951c089` = same code + docs.
- Not installed: `origin/claude/friendly-brahmagupta-19vn6s` (D1–D3 follow-ups on top of **click1**, versionCode 49, replaces
  SyncState with SyncTrust). It was not merged; this work builds on the sync1 line.
- Baseline tests on `951c089`: 33/33 `tests/test_*.py` pass, `qa/jvm/compare.sh … v097` 26 PASS / 0 FAIL.
- Local tools (no system install): `~/.jammi-tools/env.sh` (Temurin 17, ECJ 3.38.0, android-35 `android.jar`). The full app compiles
  with `java -jar $ECJ_JAR -8 -nowarn -classpath $ANDROID_PLATFORM_JAR -d <out> src/com/jammi/studio/*.java` (no R.java needed).
- Signed builds only on GitHub: terminal git here has no GitHub login. The owner starts **Actions → Build Jammi APK → Run workflow →
  branch** in the browser (or pushes with GitHub Desktop). Job logs need a login; run status/releases are public.

## Evidence so far (proven)
1. **App capture path adds nothing.** `capture()` writes `AudioRecord.read()` shorts as little-endian bytes into the journal; no gain,
   no conversion, no effects (AGC/NS/AEC created and disabled; the phone exposes none). Saved PCM = what Android delivered.
2. **The ceiling is real and exact.** Independent Python analysis of the owner's raw export (`Jammi-original-takes (1).zip`, Take 2 /
   Take 10): mono 16-bit LE 48 kHz; max/min exactly +17381/−17381; plateaus up to 52 samples (1.1 ms) on that exact integer, no
   ringing or tilt after them (the clamp is the LAST stage before the app). Detector replica gives identical counts to the app
   (Take 2: atCeiling 1892, flatTops 81, longest 52; Take 10: 3153 / 162 / 49): **the warning is not a false positive.**
3. **Not an overdub problem.** Take 2 (first layer, only the click) clips the same way (flat tops in 15 different seconds). All ten takes
   of the session hit −5.51 dBFS at −16…−18 LUFS. No backing bleed (correlation with Take 2 ≤ 0.18 at inconsistent lags), no click
   leakage in the pre-roll, quiet-passage floor −47…−50 dBFS. The video shows the guitar close to the phone in Take 10.
4. **Earlier source comparison (12-17, live strum, 3 s each, not level-controlled):** only UNPROCESSED clipped (17381); MIC peaked
   −4.05 dBFS with a −20554 sample (MIC can carry values beyond the clamp), Camcorder −5.8, Performance −6.5, Voice −17.6, no flat tops.
   This alone does not prove MIC is linear (it could compress); hence the controlled test below.
5. **Calibration depends on the source:** `probeOnce` records with `captureSource()`, but `syncKey()` does not include the source.
   Any source change must invalidate (or re-key) calibrations, or sync regresses.

## Built and installed today
- Commit `a497485` on branch `claude/audio1`: **Developer "Source headroom test"** (`HeadroomTest.java`, button in Microphone & sync,
  Developer section). Plays a 1 kHz staircase −42…0 dBFS + a −30/−6/−30 dynamics probe on the phone speaker and records it through
  UNPROCESSED, MIC, CAMCORDER, VOICE_PERFORMANCE, VOICE_RECOGNITION, UNPROCESSED (repeat); per source gain, linearity, first flat-top
  step, THD+N, noise, AGC pumping; WAVs + results.txt to Downloads/Jammi. No capture, sync, mix or project code changed.
  `tests/test_headroom.py` validates the analysis on synthetic paths (linear, 17381 clamp, AGC). 34/34 tests, gate 26/0.
- Release `v0.11.0-audio1-probe-build42` (run 50651107076, all CI tests + cert check passed), APK SHA-256 `557826fa…09b1bb6`.
  **Installed on the phone: 0.11.0-audio1-probe, versionCode 52**, `adb install -r` Success, firstInstallTime unchanged (2026-11-15),
  all projects listed with layer counts and thumbnails.

## First headroom run (18:42) — NOT USABLE
Output was routed to the speaker (type 2), but the phone's **speaker media volume is 0** (`dumpsys audio`: speaker 0, bt_a2dp 100 of
150). Every source measured ~−50…−69 dB "gain": the tone barely reached the mic. Kept at
`~/Jammi-backups/2026-12-20-sync1-vc50/headroom1/`. No phone setting was changed.

## Next steps (tomorrow)
1. Owner raises the phone speaker volume (or approves ADB setting it to ~105/150 and restoring 0), quiet room, rerun the headroom test.
   Need the 0 dBFS step to drive UNPROCESSED into the clamp; if the speaker can't, use a guitar/Mac-speaker stimulus instead.
2. Decide from data: the source with real (linear, no pumping, similar noise/response) headroom above UNPROCESSED's clamp. Only then
   change the default source, with calibrations re-keyed per source (keep the current key for UNPROCESSED so existing calibrations stay
   valid), test guard update in `tests/test_audio_evidence.py` ("default stays Raw"), regression test, versionCode 53.
3. Owner A/B on the phone: same passage, same position, old vs new source; then overdub + Headphone sync check.

## Backups / rollback
- `~/Jammi-backups/2026-12-20-sync1-vc50/`: installed sync1 APK, dumpsys/getprop, full diagnostics 18:07 (1.2 MB), owner's raw take
  exports (Dec 20, click1, run2), headroom run 1. Probe APK in `~/Jammi-backups/builds/`.
- App-private project files cannot be copied (not debuggable, allowBackup=false); `install -r` keeps them.
- Android refuses a lower versionCode: sync1 (50) and click1-rollback1 (51) can no longer be installed over 52. A rollback is the
  sync1 code rebuilt with versionCode ≥ 53 (as click1-rollback1 did). Never uninstall.

## 2026-12-21: controlled headroom test and fix
- Buds in their case (else ADB volume changes hit the earbuds), speaker raised with the volume keys to 100/150 and restored to 0
  afterwards (verified in `dumpsys audio`). Results: `~/Jammi-backups/2026-12-20-sync1-vc50/headroom2/` (WAVs + results.txt).
- Raw: +21.5 dB, clamps at 17381 from the −15 step (repeat identical). MIC = CAMCORDER = PERFORMANCE: +16.9 dB, no flat tops up to
  22954, tracking Raw at a constant −4.6 dB → about +7 dB acoustic headroom. Compression above −30 and the −12 dB "pump" occur on
  every source equally = the speaker's own limit (stimulus), not the inputs.
- Fix `675dece` (0.11.0-audio1, versionCode 53): Auto on the phone mic = MIC; calibrations keyed by source. See RELEASE_0.11.0-audio1.md.
- Build: GitHub run 50814279866 (#43), started by the owner from the browser after pushing with GitHub Desktop.
- Installed 0.11.0-audio1 (53) and verified with the owner's guitar takes: see RELEASE_0.11.0-audio1.md "Verified on the phone".
- Open: the owner's listening judgement; clap test for overdub alignment with MIC.

## 2026-12-21 (afternoon): "better but much quieter" → audio2
- Owner heard Take 4/5 in Review: cleaner but much quieter. Gain staging measured per stage with the real takes, Smart Mix off
  (table in RELEASE_0.11.0-audio2.md): recording −21.5/−25.5 LUFS (MIC) vs −16.1/−16.3 (Raw, clamped); Review −20.5 vs −14.5 LUFS;
  export −14.1 vs −14.0 (unchanged). Review used the lower-only monitor trim.
- Owner's rules (2026-12-21): keep MIC quality, no recording gain or compression, no per-take normalization; at most one transparent
  whole-mix playback gain with headroom; originals untouched; verify with Smart Mix off.
- Fix `5ca6463` (0.11.0-audio2, versionCode 54): Review/Play whole-mix gain up to −14 LUFS but limited by the measured mix peak
  (−2 dBFS), limiter not engaged → MIC session Review −17.5 LUFS (+2.9 dB). Remaining ≈3.4 dB to the export only via limiting or volume.
- Build #44 (run 50823419621) built the OLD commit 675dece (dispatched before the push landed) → `v0.11.0-audio1-build44`, ignore it.
  audio2 = build #45 (run 50824009375).
- Next (owner's order): Review check on the phone (Smart Mix off/on); decide overdub monitoring level; then RØDE Wireless PRO / neck
  mics, USB input, Bluetooth output calibration + overdub sync.
- audio2 on the phone (build #45, APK SHA-256 `b70cb33f…7745`, installed with `adb install -r`, firstInstallTime unchanged):
  Session Dec 21 · 16:03 Play all → `playback level` trimDb +2.92 dB with Smart Mix off and on (JVM: +2.9), mix peak −4.92 dBFS,
  underruns 0. The first Play after a mix change waited 446/543 ms for the peak scan → audio3. With the metronome on, the limiter
  touched −0.61 dB on a click over a peak (before audio2: −0.14 dB), monitoring only.
- Smart Mix was toggled off/on for these checks and left as it was (on). By mistake I first opened the empty
  "Session Dec 20 · 17:28" (0 layers) and toggled its Smart Mix off/on; nothing else changed there.
- audio3 `3163547` (versionCode 55): bit-exact fast Dry scan (6× faster) plus a background prefetch shared with Play. Build #46.
- audio3 on the phone (build #46, 17:10–17:12): prefetch 183 ms on load and 147 ms after a mix change; every Play `cached:true ms:0`,
  +2.92 dB, limiter 0, underruns 0. Waiting for the owner's listening check, then external inputs (RØDE / neck mic, USB) and Bluetooth
  output calibration + overdub sync.

## 2026-12-21 (evening): sync audit and sprint release
- The owner reported a sync regression after sync1. Audit and phone measurements in `docs/SYNC_AUDIT_2026-12-21.md`: no timing code
  changed; MIC and Raw input latency equal within ±0.3 ms; loopback overdubs within |median| ≤ 2.33 ms (sync1 ≤ 2.23 ms). Not reproduced
  by measurement, pending the owner's listening verification.
- The owner asked to finalize the sprint without further changes: release 0.11.0-rc1 (versionCode 56) = audio3 code, version raised only
  (RELEASE_0.11.0-rc1.md).
