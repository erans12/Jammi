# Jammi 0.11.0-sync1 (versionCode 50) — Bluetooth timing you can trust (sync investigation steps 1–6, D4, stop race)

Branch `claude/nifty-pasteur-jk3moj`, on top of 0.11.0-click1 (49). Same package and signing key. The project format gains five
per-take keys with `opt*` defaults (below); older projects load unchanged. Release `v0.11.0-sync1-build40`
(APK sha256 `9391e48f22e34ce1a97066353a1c89726ebb57133d7cc307d6bbb3e836e6a4f4`). Rollback: `v0.11.0-click1-rollback1-build41`
(versionCode 51, click1 code; docs/ROLLBACK.md).

Scope approved by the owner on 2026-12-17: steps 1–6 of docs/SYNC_INVESTIGATION_2026-12-17.md §6, plus D4 and the audio stop race.
Step 7 (route identity with the audio source, one shared stream engine) is not included.

## Findings this fixes (docs/SYNC_INVESTIGATION_2026-12-17.md)
- **D1** The earbuds' own delay belongs to one Bluetooth stream (Redmi Buds 6 Play: −5.9 / +77.7 ms in two streams 23 s apart), but a
  take recorded after a stream restart used the old measurement and was only flagged in the log.
- **D2** Review resume/seek: the click grid started at the play-from position instead of the take's beat grid (the digital harness: up to
  656.7 ms off; the stage beat counter wrong in all 16 seek scenarios).
- **D3** Inside one stream the delay keeps moving for about two minutes after the stream starts (up to 14 ms/min); one probe early in a
  stream is not the delay the take gets.
- **D4** New jam kept the previous project's Previous takes and headphone levels.
- **Stop race** (QA_HISTORY camfix run 49021305509): the playback thread released the shared AudioTrack before unpublishing it; the
  capture thread's post-stop check could hit the released track and the take was saved as Partial.
- Found during this work: **Diag dropped any event with a NaN or infinite value** (Android's org.json refuses them; the exception was
  swallowed). Example: the capture summary when `offsetRangeMs` had no samples.

## Changes
1. **No silent stale timing (step 1).** On a Bluetooth media output, recording (with the click or over earlier takes) without a
   settled calibration of the stream playing now asks first: title *Quick calibration required* or *Connection unstable*, with the
   reason, buttons **Measure now** / **Record anyway** ("Record anyway" is remembered for this stream only). Such takes are saved as
   *timing unverified* (saved message, take sheet, Timing sheet). Wired, USB and phone outputs keep the old "Calibrate first?" prompt.
2. **Re-timing after the take (step 2).** A trusted Headphone sync later in the same stream re-times every take of that stream that used
   another correction: `trimFrames` and `videoLeadMs` move together (the picture stays on its sound), the original PCM and MP4 are
   untouched. New per-take keys: `syncStream` (app process + keep-alive epoch), `syncRoute`, `syncCorrection`, `syncVerified`,
   `retimedFrames` (all `opt*` with defaults; legacy and wired takes have no stream and are never moved). The re-timed trim is stored in
   the existing `trimFrames`, so click1 (rollback) plays re-timed takes correctly.
3. **Keep-alive through Jammi's own screens (step 3).** The silent Bluetooth stream is no longer stopped in `onPause`. Before each of
   Jammi's 8 save pickers / share sheets, `ownUi()` marks them; `onStop` ends the stream when Jammi really leaves, or 10 min after
   one of its own screens if Jammi does not come back. Before: every Save restarted the stream and made the calibration stale.
4. **Settled-stream check (step 4).** On Bluetooth media, Headphone sync probes until two probes of the same stream, at least 20 s
   apart, agree within 1 ms (`SyncState.settled`); at most 9 probes (about 3.5 min), then *Connection unstable*. A stream that is
   already settled is *Ready to record* after two probes (about 35 s). States on the Sync sheet: *Ready to record* · *Checking
   synchronization* · *Quick calibration required* · *Connection unstable*.
5. **Probe confidence (step 5).** `LatencyProbe` plays eight chirps (was three) and locates each one at sub-sample precision (I/Q
   envelope). A probe is accepted only with ≥ 6 chirps heard and all delays within 1 ms; per-chirp delays, scores, spread and drift are
   logged (`calibration measured` / `probe-rejected`, `settle-check`).
6. **D2 (step 6).** `clickOrigin = warmup − startFrame` in the playback loop, and the stage beat counter adds `transportStartFrame`.
7. **D4.** New jam resets Previous takes (`backingLevel`) and headphone level to 100 %.
8. **Stop race.** The shared `output` AudioTrack is unpublished under `outputLock` before it is stopped and released; the capture
   thread reads it under the same lock.
9. **Diag.** Every value passes `DiagText.jsonSafe` (non-finite numbers become strings), so no event is lost.

## Verified (how)
- **JVM tests: 33/33 pass** (31 on click1 before the change, all passing; new: `test_sync_digital`, `test_sync_state`).
  `qa/jvm/compare.sh … v097`: 26 PASS, 0 FAIL before and after. The committed tree is byte-identical to the tested snapshot.
- **New regression tests that fail on the old code:**
  - `tests/test_sync_digital.py` (from `qa/sync/digital_timeline.py`, which now runs it): takes the app's playback/click/beat formulas
    from MainActivity and simulates 40 scenarios sample-exact. New code 40/40; click1 fails 16 (click up to 656.7 ms off, stage beat
    wrong in all seek scenarios).
  - `tests/test_sync_state.py`: settled/not settled rules; a simulated Headphone sync on 50 settling streams (14 ms/min for 2 min,
    ±0.2 ms noise) is trusted in 6–7 probes, never while the delay still moved > 1 ms per 20 s, and within 1 ms of the settled
    delay; a stream that never settles gives *Connection unstable* after 9 probes; an already settled stream is Ready after two probes
    (34 s); 2000 random takes: re-timed trim equals a capture made with the trusted correction (frame-exact) and the video lead stays
    within 1 ms of the capture formula; the owner's D1 case is moved by 83.38 ms; source guards for the prompt, the probe loop, the
    keep-alive lifecycle (8/8 own screens marked) and the five project keys.
  - `tests/test_regressions.py`: every unpublish of the shared output under `outputLock`, before release; capture reads guarded; D4.
  - `tests/test_latency.py` (8 chirps): sub-sample accuracy ≤ 1 frame, a drifting probe rejected as unstable, 2 ms spread rejected,
    0.5 ms accepted, one lost chirp tolerated, three lost refused.
  - `tests/test_diagnostics.py`: NaN / ±Infinity written as strings; Diag source guard.
- **QaJvm LAT probe checks** (not in any script; run by hand): identical to click1 — LAT-01 108/108, LAT-02 near 6/6, LAT-03 2/2,
  LAT-05 0/60 false accepts; LAT-02 late sparse echoes WARN 0/6 and LAT-04 INFO (650 ms outside ±600 ms) as before.
- **test_musical_alignment** (whole timeline with the app's timing classes): calibration error max 0.27 ms (click1 0.25 ms), worst
  take-vs-take-1 0.52 ms (click1 0.48 ms); the stale-stream scenario still shows the 83.5 ms error that steps 1–2 now catch.
- **Signed builds (CI):** `v0.11.0-sync1-build40` (run 50097784668) and `v0.11.0-click1-rollback1-build41` (run 50097818376): both
  signer certificate `c2c351fc…471877`; the downloaded APKs read package `com.jammi.studio`, versionCode 50 / 51.
- **Emulator:** see "Emulator QA" below.

## Emulator QA
Run 50099184764 on `qa/sync1-1` (= 417f3be: the sync1 app code of d1619d5 plus the upgrade tags): **127 PASS, 0 FAIL**, no WARN;
no FATAL EXCEPTION, no ANR, no "Unable to retrieve AudioTrack pointer" (the stop race).
- Upgrade chain with the release-signed APKs: UPG-00 click1 (49) → UPG-01 sync1 (50) → UPG-02 click1-rollback1 (51): each install
  "Success", first install time unchanged, recording md5 kept, project file present, app alive; installing a lower versionCode over
  the rollback is refused (UPG-09 INFO).
- Older projects: E2E-12 the 0.9.6-format project opens (2 takes), E2E-13/14 its exports (6/6 slot checks each, BT.709 tags, 30 fps,
  0 dropped frames) PASS.
- Recording, preview, export, save and share paths: E2E-04 takes with video, E2E-07/08/11/14 export and save checks (MediaStore and
  picker files read back identical, Share diagnostics 103 KB identical), L-01 8/8 background/foreground cycles, CAP-01…05 PASS.
  The one Partial take in the log is L-02 (leaving Jammi during a take, expected) and PASS.
- Not exercised on the emulator: everything Bluetooth (the emulator has no Bluetooth output, the keep-alive never starts:
  `keepAliveEpoch 0` in every resume event), so the Sync states, the probe loop, the prompt and re-timing ran only in the JVM tests.
  The job log holds only an excerpt of the diagnostics; the full `qa-out` artifact could not be downloaded from this environment
  (its storage host is not on the network allowlist), so the `own-ui` / `app stop` events were not read.

## Not verified on the phone
The emulator has no Bluetooth output, so none of the Bluetooth behaviour below has run anywhere but in JVM simulations.
1. Headphone sync on Redmi Buds 6 Play: *Checking synchronization* → *Ready to record*, how many probes it takes right after connecting
   and after a minute in Jammi; whether 8 chirps are heard (≥ 6) at normal volume.
2. Record with the click before measuring: the *Quick calibration required* prompt; Record anyway; the take saved *timing unverified*;
   Headphone sync afterwards without leaving Jammi re-times it ("1 take re-timed"); clap test shows the takes aligned.
3. Save a video or share diagnostics, come back: the Sync sheet still shows *Ready to record* (the stream was not restarted).
4. Leave Jammi (Home) and come back: *Quick calibration required* again.
5. Review: pause, seek into the middle, play: the click lands on the beats (D2).
6. New jam: Previous takes and headphone level back at 100 % (D4).
7. Loopback measurement with `qa/sync/loopback_adb.sh` (its `sync1` now waits for the final status, up to 240 s).

## Rollback
From 50, click1 (49) is lower and would be refused. Install `v0.11.0-click1-rollback1-build41` (versionCode 51, click1 code, version
raised only: `git diff 2bd4686 fab9a00 -- src AndroidManifest.xml` = the three version strings). Do not uninstall: that deletes every
project. click1 ignores the five new per-take keys (and drops them on its next save); re-timed takes keep their re-timed trim.
