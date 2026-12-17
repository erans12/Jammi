# QA history: measured findings 0.9.6 → 0.9.8

This document translates and condenses the three reports written for the owner (originally in Hebrew,
kept as Claude Docs):
- 0.9.6 independent QA report: https://claude.ai/artifact/HDF8Bivn8LFUVVAZBYuieg
- 0.9.7 comparison report: https://claude.ai/artifact/UCmDxF2WrrF3wPBhhP24Nb
- 0.9.8 root causes and tests: https://claude.ai/artifact/THDXL4hMoCBHtWipDBGzsw

The bug numbers **B1–B16** come from the 0.9.6 report and are reused everywhere, including
`qa/jvm/QaCompare.java`. The owner made that report the **binding working document** for development.

## 0.9.6 audit (2026-12-02): overall score 58/100, "not ready for commercial release"

The audit used two environments:
- a standalone JVM suite with synthetic DSP measurements (branch `qa/audit`);
- an Android 14 x86_64 emulator on GitHub Actions (run 46900452533).

No real microphone, Bluetooth device, physical camera, heat or battery measurement was available.

| Area | Score | Basis |
|---|---|---|
| Metronome & count-in | 88 | measured: 0-frame error, 0 drift after 1 h, 7 tempos |
| Video/audio sync | 55 | AAC ~43 ms late; no drift tracking; calibration ±1 ms in clean conditions |
| Recording quality | 60 | good design (UNPROCESSED, AGC off) but unverified on hardware |
| Mic selection / Bluetooth | 55 | code only |
| Mixer (pan/gain/effects) | 50 | pan OK; fixed −6 dB; weak reverb (−17 dB); limiter without lookahead |
| Loudness / audio export | 40 | −26.8 LUFS, peak −9 dBFS, no normalisation |
| Camera, Record→Keep→Preview | 55 | emulator OK; full path unverified on a device |
| Previous takes visible while recording | 60 | code + emulator screenshot |
| Video composite quality | 78 | orientation, mirror, placement, seams, colour OK; 36 px feather |
| Export speed | 60 | emulator 1.9× duration (software codec) |
| Memory/CPU/battery/heat | 40 | OOM with 12 × 3-min takes in a 192 MB heap |
| Project save & crash recovery | 80 | journal recovery, truncation, atomic write |
| UX for a pro musician | 55 | English only, no normalisation/EQ/compressor |
| Architecture & maintainability | 40 | very long lines, giant MainActivity, no UI/device tests before |
| Regression prevention | 60 | 13 tests; no device tests of the app itself |

### Bug list (with status as of 0.9.8)

| # | Severity | Problem (0.9.6) | Status |
|---|---|---|---|
| B1 | High | Fixed −6 dB (`dry=input*.5f`), no make-up/normalisation; export −26.8 LUFS | **Fixed 0.9.7**: unity gain + mastering to −14 LUFS |
| B2 | High | Audio ~43 ms behind picture (AAC priming not compensated) | **Fixed 0.9.7**: 2048-frame priming measured and removed, 0.06 ms |
| B3 | High | Recording silently cut at 3:00 | **Fixed 0.9.7**: 30 min, clear stop message |
| B4 | High | All takes as `short[]` in heap → OOM at 12 × 3 min | **Fixed 0.9.7**: mmap `Pcm`, streamed export |
| B5 | Medium | Limiter without lookahead (THD+N −64.7 dB, 212 ms recovery dip) | **Fixed 0.9.7**: 1.3 ms lookahead, 8× detection, two stages, −79 dB |
| B6 | Medium | Click 25 dB louder than previous takes in headphones | **Fixed 0.9.7**: MonitorMix (3 levels), 4.8 dB difference |
| B7 | Medium | Reverb weak (−17 dB), per-track send always Room, echo fixed 520 ms | **Fixed 0.9.7**: FDN, tempo-synced echo, compressor, Warm EQ |
| B8 | Medium | Clock estimated from first 32 observations, no drift tracking | **Fixed 0.9.7**: whole-take drift → `videoScale` |
| B9 | Medium | Latency probe picks a "clean" late echo in reverberant rooms (63 ms error); >600 ms rejected | **Open** |
| B10 | Medium | No foreground service / wake lock; no free-space check | **Partly fixed 0.9.7** (storage limits); foreground service still **open** |
| B11 | Medium | Camera "look" (manual exposure/WB) stored once, never reset; brightness differs between takes | **Open** |
| B12 | Medium | Video start waits for a keyframe (~585 ms emulator, 0.6–1.3 s measured) | **Fixed 0.9.8**: keyframe preroll |
| B13 | Low–Med | Denormals: silent tails 8.6–17.8× slower | **Fixed 0.9.7**: flush to zero, 0.46× |
| B14 | Low–Med | fsync inside the AudioRecord loop | **Fixed 0.9.7**: separate thread (timing on real flash not measured) |
| B15 | Low | Blend reduces brightness gap only 17 %→6 % (±12 % cap); ended take freezes on last frame | **Open** |
| B16 | Low | English-only UI without RTL; deprecated ProgressDialog; huge MainActivity | **Open** (part of the UI/UX redesign backlog) |

The audit confirmed these worked well: the sample-accurate metronome; combined export (orientation,
no mirror flip, correct placement, 180/180 frames at constant 33.33 ms spacing, no black seam, clean
stereo with ≤−107 dB crosstalk, tone level −0.02 dB); constant-power pan; numerical stability; crash
recovery; and 600 monkey events plus 15 background/foreground cycles with no crash or ANR.

## 0.9.7 (2026-12-02): 25/25 numeric checks (0.9.6 fails 19 of the same 25)

`qa/jvm/QaCompare.java` uses its own independent loudness and true-peak meters and runs on both source
trees. It is part of `build.sh`, so the build fails on any `|FAIL|`.

| Measure | 0.9.6 | 0.9.7 | Target |
|---|---|---|---|
| Single track gain 1.0, centre, Dry | −6.02 dB | 0.00 dB | 0 dB |
| Typical export (peak −3 dBFS) | −21.65 LUFS | −14.00 LUFS | −14 ±1 |
| Quiet recording (peak −20 dBFS) | −38.65 LUFS | −14.00 LUFS | −14 ±1 |
| Export true peak (16× meter) | −9.02 dBTP | −1.37 dBTP | ≤ −1.0 |
| Very dynamic raw vocal (PLR 21 dB) | −30.3 LUFS | −16.7 LUFS, PLR 15.6 dB | −18…−13, dynamics kept |
| Overload distortion (6 tracks) | −60.3 dB THD+N | −79.3 dB | < −50 |
| Reverb Room/Hall at 100 %: level | −17.4/−17.0 dB | −4.2/−4.1 dB | −6…0 |
| RT60 Room/Hall | 0.34/0.79 s | 0.76/1.84 s | 0.5–1.2 / 1.4–2.8 |
| Echo at 80/120 BPM | 520/520 ms | 562.5/375 ms | dotted eighth |
| Click vs previous take in headphones | click 17.7 dB louder | 4.8 dB | ±6 dB |
| 100 ppm drift, 10-min take | 60 ms | 0.13 ms | ≤ 3 ms |
| Max take length | 3 min, silent cut | 30 min, clear message | — |
| 12 takes × 3 min in 192 MB heap | OOM | OK, +2.4 MB heap | — |
| Silent tail vs music cost | 17.8× | 0.46× | ≤ 1.5× |

In the emulator, the audio/video offset in export went from +42.7 ms to +0.06 ms. The true peak after
AAC is −1.22 dBTP. Exporting 12 × 3 min plus Hall took 31 s with 2.4 MB of heap, and a 30-minute take
opens with 0 MB of heap.

The owner then tested 0.9.7 on the Redmi and it **failed**: the previous take could be heard but not
seen, Preview played audio without video, and export failed with "Session export failed: No video takes".

## 0.9.8 (2026-12-03): root causes of the 0.9.7 device failures

| Reported failure | Root cause | Evidence | Fix |
|---|---|---|---|
| Previous take audible but invisible; Preview without video; "No video takes" | The camera reports a REALTIME (boot-time) timestamp source, but MediaCodec encoder surfaces receive **MONOTONIC** timestamps by default. Jammi shifted each frame by the boot-to-monotonic offset, so after the phone had slept once every frame looked older than the take start. All frames were dropped, and the empty file was deleted, leaving an audio-only take. | Android `OutputConfiguration` docs: for a MediaCodec/MediaRecorder output "the timestamp base is TIMESTAMP_BASE_MONOTONIC". The emulator measured timestampSource=REALTIME with the encoder on MONOTONIC. In a numeric reproduction of 3 h of sleep, 0.9.7 kept 0/150 frames. | `FrameClock` detects the base from the frames; API 33+ requests MONOTONIC; `VideoProbe` checks before registering; failures are shown and logged. Result: 150/150 frames. |
| Second take with no audio (emulator) | The reverb calibration ran on first use and cleared its delay lines on every silent sample, blocking the recording thread for about 17 s | Diag: video-started at 858.08 s, playback-request at 875.40 s | Fixed constants + one-time clear; the first mixer is created in under 200 ms |
| Preview / Play / single-take review silent | 0.9.7 regression: an empty buffer was treated as "nothing to play" before the streamed mix was considered | Emulator: playing=false, no AudioTrack | The condition considers `liveMix`; regression test added |
| Start of each take without picture | Encoder waited for a new keyframe, 0.6–1.3 s | Diag: first-frame latency 596–1315 ms | Keyframe preroll |
| Performer on the right appears on the left | The front camera image was shown and stored as the sensor sees it, not mirrored | — | Per-project Mirror; one `Composition` for preview and export; no double flip |

### Emulator end-to-end results: first run vs final run (47096950569)

| Step | Before fixes | 0.9.8 |
|---|---|---|
| Take 1 valid video | 13 frames / 1.5 s of a longer take | 54 frames, 7.0 s, video starts before audio |
| Previous take moves during recording | frozen (100→100 ms) | real time (2916→4577 ms) |
| Take 2 audio | "No audio recorded" | recorded, 7.4 s |
| Both takes persisted with video | — | 2/2 |
| Combined preview (both videos moving + audio) | not playing | both moving, audio plays |
| Export 1080×1920 with both regions | — | 6/6 region checks match the right take |
| After process kill and reopen | — | preview + export pass again |
| 0.9.6-format project | — | opens and exports, each colour in its slot |
| Mirror in export | — | slots stay, picture flips |
| Crashes / ANR | 0/0 | 0/0 |

Smart Mix (JVM):
- pan ±15 % with 2 slots, ±20 % with 3, 30 % cap;
- balance toward the median, ±6 dB;
- HPF: −14.9 dB at 30 Hz, −0.06 dB at 200 Hz;
- noise between phrases −4.75 dB, with the music itself changed by 0.09 dB;
- crest factor 13.67 → 13.62 dB;
- Smart Mix off is bit-identical to 0.9.7;
- preview and export samples are identical.

## Real-device status reported by the owner (2026-12-07)

- **Real-device recording works, and combined video export works.** This is the first time the core
  promise has worked on the Redmi.
- **Preview ("Watch all takes") still fails on the device.** The emulator passes it, so the failure is
  device-specific.
- **Video quality and audio quality both need substantial improvement.**

See HANDOVER.md for the next steps.

## 0.9.9 diagnostics stage (2026-12-07)

- JVM: 17/17 `tests/test_*.py` (new `test_diagnostics.py`), numeric gate 25/25.
- Emulator run 47818083191 (branch `claude/nifty-pasteur-jk3moj`, commit e2137b4): **50 PASS, 0 FAIL**. These are
  the 38 checks of 0.9.8, unchanged and still passing, plus 12 new diagnostics checks: report, share provider,
  buttons and copy in e2e1, e2e2 and legacy.
  - The report built in 0.76–1.36 s (72–105 KB full, 40–63 KB clipboard) with every section, one sync line per
    take and the new preview events (`review-open`, `player-prepared`, `first-frame`, `visuals-closed`).
  - The provider returned byte-identical files and refused a project file.
  - Copy and Share are fully visible at the top of the Export sheet. Save diagnostics still needs scrolling (as
    in 0.9.8).
  - Monkey + lifecycle: 0 crashes, 0 ANRs.
- Owner's screen recording (13:55): Preview starts on the Redmi (both pictures moving, mix audible) and then closes
  after 0.7–2.5 s. The Record-page overlay then reports `MediaPlayer` errors for Take 6. The cause is not proven
  yet; the 0.9.9 report logs it. See `RELEASE_0.9.9.md`.

## 0.10.0 stage (2026-12-07, branch `claude/nifty-pasteur-jk3moj`)

JVM: 20/20 `tests/test_*.py` (new: `test_video_quality`, `test_export_plan`, `test_external_input`), numeric gate
25/25. Emulator runs (API 34, `qa-android.yml` dispatched on the branch), each fixing what the previous one found:

| Run | Commit | Result | Found → fixed |
|---|---|---|---|
| 1 (47825817747) | d58843c | many FAIL | preview decoders re-seeked every frame (seek target not remembered) and dropped every late frame → `seekedTo`, show a late frame after 150 ms |
| 2 (47831750222) | 813d6b5 | 58 PASS / 19 FAIL | idle overlay kept decoding and stalled export decoders → idle hold, skip unchanged frames, export closes/restores the overlay; 4-take keyframe re-seek loop → 3 s forward-seek limit; ANR count polluted by the QA app |
| 3 (47839260803) | 67c1372 | 70 PASS / 6 FAIL, 0 crash/ANR | engine harness overlay on an empty stage threw (`addView` index 1 of 0) → `Math.min(1, childCount)` |
| 4 (47847328116) | d0fe263 | 62 PASS / 7 FAIL, 0 crash/ANR | e2e1/e2e2 export "Decoder stalled: Take 2": the camera reopened after Preview and built the overlay while the export ran → overlay deferred until the export ends (regression guard in `test_regressions.py`) |
| 5 (47855134572) | e0e2f12 | 68 PASS / 8 FAIL | export passes (`overlay-deferred` logged); a take's picture jumped back to 0 while playing: the stage clock fell back to the wall clock after a 400 ms AudioTrack stall and AudioTrack then reported less → monotonic picture clock per playback (`TransportTiming.Steady`) |
| 6 (47862380854) | 1cd25e6 | 68 PASS / 5 FAIL | combined Preview and 5/5 repeats pass; paused seek 0.4–0.8 s before its target and idle overlay empty: a late frame was discarded and the next (future) frame held for a clock that does not move → late frames go onto the texture, the first picture is shown even after the target |
| 7 (47869876009) | 3ff8800 | 70 PASS / 3 FAIL | paused seek 0 ms; idle overlay still empty → frame-available latching kept pending (defensive), `first-frame-slow` diagnostics |
| 8 (47876187675) | d5b6c62 | 74 PASS / 2 FAIL | `first-frame-slow` showed decodedPts=-1: the overlay seeked right after `start()`, and a flush before the first output loses SPS/PPS → no flush before feeding, csd resubmitted after an early flush |
| 9 (47883642116) | 2cc9f2b | 74 PASS / 1 FAIL | overlay before take 2 passes; forward catch-up flashed a take back to its keyframe → older frames than the shown picture are released without drawing |
| 10 (47889871515) | 35309fb | 67 PASS / 2 FAIL | preview checks all pass; export "Decoder stalled" again with the overlay closed: the camera and its preroll encoder had reopened beside the export → export closes the camera too; it reopens afterwards |
| 11 (47895541139) | 540ca92 | 71 PASS / 1 FAIL, 0 crash/ANR | every export passes, 3× faster (8 s 1080p: 23–25 s instead of 67–74 s); one 1.5 s movement window too short at 0.9–3 fps → 6 s window, as in the repeated-Preview check |
| **12 (47899278481)** | 2388250 | **75 PASS / 0 FAIL**, 0 crash/ANR | clean run: overlay before take 2, combined Preview, paused seek 0 ms, 5/5 repeats, preview == export 7.9/255, all exports; 8 s 1080p export 17–20 s, 4 takes 24 s, Free 480p 30 s in 32 s, Premium 720p 35 s in 43 s |
| **13 (47911337391)** | 32f3ed9 (= APK `v0.10.0-build15`) | **76 PASS / 0 FAIL**, 0 crash/ANR | owner: a frozen take in 4-take Preview is a failure → lag-first decode order; new mandatory `E2E-16-four-take-moving` PASS 4/4 (`[2033,2000,2000,2033] → [4000,4000,4033,4000]`), 0 decoder errors, no `clip-stalled` |

Measured on the emulator (runs 3–4):
- Preview engine: GL compositor, 0 decoder errors; touch outside keeps it open; restart, pause, Mix over Preview;
  paused seek 58 ms (run 3, e2e2); 5/5 repeated open → play → close rounds.
- Preview == export at 2.0 s: mean difference 7.9 of 255 over 1222 points (worst 15).
- Exports: every take in its slot (6/6, 4-take 4/4), BT.709 / limited / SDR tags, 30.00 fps, 0 dropped frames.
  Bitrate is INFO: the emulator encoder `c2.android.avc.encoder` offers neither CBR nor VBR (≈1–1.5 Mbit/s on the
  static synthetic scene).
- Free plan: 480×854, 30.0 s video / 29.99 s audio of a 32 s session, watermark share 0.068. Premium 720p:
  720×1280, full length, no watermark.
- Export speed (software codecs): 8 s, 2 takes, 1080p blend 67–74 s with the camera open (runs 4–10), 23–25 s with
  the camera closed during export (run 11: 0.32–0.34× real time); 4 takes 35 s; Free 480p 30 s in 41 s; Premium
  720p 35 s in 55 s. Not representative of the phone.
- Preview draws 1–8 fps here (software GL, decode 46–450 ms per frame), so playback A/V sync is INFO only.
- Monkey + lifecycle: 0 crashes, 0 ANRs.

## 0.10.1 (branch `claude/nifty-pasteur-jk3moj`)

Run 14 (commit 957d418: overdub monitoring gain staging, playback buffer, AudioStats, sync diagnostics, export completion
screen): **76 PASS, 0 FAIL**, 65 INFO.
- New: `E2E-08b-completion-screen` PASS (normal export ends on the completion screen), `E2E-08b-stage-timing` PASS
  (`master-analysis 0.7s · open-clips 0.2s · video-frames 23.1s (10.0 fps) · video-finish 0.4s · audio-render-mux 3.1s ·
  verify 0.1s · total 28.0s`), `E2E-08b-gallery-save` PASS (MediaStore size 1436536 of 1436536).
- 4-take Preview: 4/4 moving (mandatory check), decoder errors 0.
- `playback audio-health` on the emulator: buffer 181 ms; render blocks avg 2.3–3.7 ms but max 35–138 ms (a block is
  21.3 ms) with software GL/camera running; underruns 0–2 per playback. The old ≈42 ms buffer had no margin for such
  spikes. Phone values must be read from the owner's diagnostics.

Run 15 (commit eed28d1: + metronome audition, preview clip-ended, camera look after AE/AWB settle, brightness, dev audio
source): **79 PASS, 0 FAIL**, 62 INFO; 0 crashes, 0 ANRs; 4-take Preview 4/4 moving.
- Camera: first take started while AE was `SEARCHING` → `look-not-stored` (the 0.10.0 behaviour would have stored that
  unsettled look for the whole scene); a later take logged `settled:true` with exposure/ISO/AE/AWB/gains. The emulator's
  fake camera has no manual-sensor capability, so a stored look itself is only testable on the phone.

## 0.11 minimal UI redesign (branch `claude/redesign-minimal`, test builds only, not on main)
Emulator runs on API 34 (default 411 dp, 360 dp, 390 dp with font scale 1.3) with the new `design` modes and the
install-over chain (release-signed APKs, `adb install -r`, data checked by md5 / project file / firstInstallTime):

| Run | Build | Result |
|---|---|---|
| 48365104043 | design1 (27) | **launch crash** on every start: `Window.getInsetsController()` before `setContentView` (null DecorView, API 34). UPG-01 app alive=no. Fixed in design2; guarded by `tests/test_design.py`. |
| 48380830844 | design2 (29) | E2E/legacy all PASS, install-over 26→29→30 PASS; design audit FAIL ×6: session name 22 dp tall (`setSingleLine()` resets `setMinHeight`), BPM pill 37 dp (`setBackground()` after `setPadding()` takes the InsetDrawable's padding), stage without a label. |
| 48387835628 #1 | design3 (31) | design audit PASS at all widths; E2E-05/05a/08/11 FAIL: the fake camera delivered take 1's first frame 1752 ms after its audio (42 frames in 3.3 s), so slot 0 was empty at 1.5 s and the idle overlay never got a first frame. |
| 48387835628 #2 | design3 (31), same commit | **94 PASS, 0 FAIL** (take 1 lead +1986 ms) → run #1 was emulator camera timing, not the UI change. |
| 48394574644 | design4 (33) | **94 PASS, 0 FAIL**, 0 crashes, 0 ANRs; D-02 values unchanged after opening every sheet; D-03 48 dp; D-04 labels; install-over 26→33→34 PASS (recording md5 and project kept, firstInstallTime unchanged); 33 over 34 refused (downgrade). Screenshots at 360/390 dp + 1.3 font: no clipped labels. |

Follow-up (engine, not changed by the redesign): if a take's video starts more than ~1 s after its audio, the idle
overlay holds the first decoded frame until the clock reaches it, so that take shows no picture while idle.
Screenshots are also written into the job log between `QASHOTS-BEGIN/END` (base64 tar), because the artifact storage
host is not reachable from every reviewer's network.

### 0.11 colour and touch polish (design5 / design6, on the approved design4 layout)
| Run | Build | Result |
|---|---|---|
| 48600337276 #1 | design5 (35) | design D-02/03/04 PASS at 411/360/390 dp, install-over PASS; E2E-08/11 export FAIL "Decoder stalled: Take 2" (camera and overlay released before the export, as logged; legacy and 4-take exports PASS) |
| 48600337276 #2 | design5 (35), same commit | **94 PASS, 0 FAIL**, export PASS → run #1 was the emulator's software decoder (same symptom as 0.10 runs 4/10) |
| 48606615370 | design6 (37) | **94 PASS, 0 FAIL**, 0 crashes, 0 ANRs; install-over 26→37→38 PASS |

### 0.11 bold solid colours (design7, versionCode 39, release `v0.11.0-design7-build29`; app code identical in every run below)
| Run | Harness | Result |
|---|---|---|
| 48645632562 | design6 harness | **91 PASS, 0 FAIL**, 0 crashes, 0 ANRs; every screenshot covered by "Pixel Launcher isn't responding" (a system ANR from an earlier part) |
| 48650282063 #1, #2 | + `hide_error_dialogs`, launcher restart | 92 PASS / 1 FAIL each: `E2E-DONE-design` did not finish (process gone after Preview opened, no stack) |
| 48660184506 | launcher restart removed, hang evidence | 92 / 1: design390 stopped; logcat `ANR in com.jammi.qa` 1.6 s after Preview opened |
| 48665653122 | + main-thread watchdog, ANR reports | 92 / 1 (design360). ANR reason `Input dispatching timed out … Waited 5004ms for FocusEvent(hasFocus=true)`; main thread in `CameraDeviceImpl.close()` ← `VideoCapture.close()` ← `closeCamera()` ← `reviewSession()` for 5.4–5.5 s |
| 48665658793 | **control: design6 UI**, same harness | 92 / 1 (design390), same ANR reason and stack → not caused by the colour change |
| 48670712843 | + wait for window focus before Preview | 70 / 2 (e2e1: take 2 video started 3.9 s after its audio, see below); design modes finished, 0 ANRs, but D-05 focus=false and the launcher dialog was on every screenshot again |
| 48675421418 | + focus logging | **91 PASS, 0 FAIL**; the launcher's ANR dialog (from before the design modes) held focus all along, so the harness never had focus |
| 48679531587 | + close a leftover system error dialog | 90 / 4: design modes clean (launcher dialog found and closed, D-05 focus=true ×3, 0 ANRs); e2e Pause/export slot checks FAIL with take 2's video starting 238 ms late, see below |
| 48679536167 | same commit | **97 PASS, 0 FAIL**, 0 crashes, 0 ANRs; D-05 focus=true and 0 ANRs at 411/360/390 dp; clean screenshots incl. Preview; install-over 26→39→40 PASS |

Root cause of the design-mode stops: Preview closes the camera on the main thread; on the emulator `CameraDevice.close()` blocks
~5.3–5.5 s in `ICameraDeviceUser.disconnect` (`D-06-preview-open`, every run since design4, unchanged camera code). If a sheet was
dismissed just before, the FocusEvent for the stage window waited > 5 s → input ANR; with `hide_error_dialogs` Android kills an app
with an ANR instead of asking, so the mode never finished. Whether it happened depended on which window had focus (a lingering
launcher ANR dialog hid the race). Harness fixes: wait for the window's focus before Preview (D-05, guarded in `tests/test_design.py`),
close a lingering system error dialog before each design mode, apply the hidden-dialog setting at once (configuration change).

Intermittent e2e checks (3 of 16 runs since design3: 48387835628 #1, 48670712843, 48679531587): when the fake camera starts a take's
video late (lead take 1 −1752 ms; take 2 −3921 / −238 ms; normally +1.8…+3.7 s), the export slot check at 1.5 s and/or the Preview Pause check fail (one
lagging software decoder keeps catching up for 1.2 s after Pause). Preview/compositor/camera code is unchanged since 0.10.1; not
seen on the phone so far, not verified there either.

### 0.11 camera-first stage (design8 / design8b, branch `claude/redesign-minimal`)
design8 = versionCode 41 (`v0.11.0-design8-build31`, commit 51e5ad7); design8b = versionCode 43 (`v0.11.0-design8b-build33`, commit 5d71ca4:
design8 plus dark disabled keys over the camera). Every run is listed, failing ones included. App code is identical within each group.

| Run | Build | Result |
|---|---|---|
| 48789628644 | design8 | **100 PASS, 0 FAIL**, 0 crashes, 0 ANRs; `D-07` camera image 1080×1920 = 100 % of the window at 411 / 360 / 390 dp (font 1.3), 9:16 exact; install-over 39→41→42 PASS |
| 48789682704 | design8 | 89 / 5: every e2e export of one take-2 file failed with "Decoder stalled: Take 2" in `SessionExport.Clip.advance` (camera and overlay released first, as logged; legacy and 4-take exports PASS). `SessionExport` is unchanged since 0.10.1; same symptom as design5 run 48600337276 #1 (emulator software decoder) |
| 48793891929 | design8 | no result: the ECJ download returned HTTP 429 at setup |
| 48795598497 | design8b | 102 / 1: `APP-03` one ANR in the monkey part ("Waited 5001ms for FocusEvent"); `D-07` 100 % ×3, `D-08` 0 of 5 disabled keys light ×3 (fill 73/73/75 over grey 128); install-over 39→43→44 PASS |
| 48795659974 | design8b | **103 PASS, 0 FAIL**, 0 crashes, 0 ANRs |
| 48799726535 | design8b + ANR evidence in the job log | 101 / 2: `APP-03` monkey ANR, main thread in `CameraDeviceImpl.close()` ← `VideoCapture.close()` ← `closeCamera()` ← `stopAll()` ← `onPause()` (pause → resume took 5.2 s after "Share diagnostics" opened the chooser); `CAP-03-flash-time` FAIL in the synthetic encoder test: the 100 ms white flash was not found in the file (largest frame gap 170 ms, host load 8.1; expected value −96.7 s because `nanoTime` and `elapsedRealtime` had diverged); capture code unchanged since 0.9.8, first time seen |
| 48799789684 | design8b + ANR evidence | **103 PASS, 0 FAIL**, 0 crashes, 0 ANRs |

The monkey ANRs (2 of 4 design8b runs) have the documented emulator cause: the app closes the camera on the main thread in `onPause`, and
the emulator's `CameraDevice.close()` takes ~5 s, so a pending input event times out. Camera lifecycle code is unchanged since 0.10.1;
moving the close off the main thread is an engine change that needs the owner's approval. How long the close takes on the Redmi is not measured.

### 0.11 camera released off the main thread (camfix1, branch `claude/camera-lifecycle`, not on main)
versionCode 45, release `v0.11.0-camfix1-build35` (signed from 33c22c7; the app code has not changed since, only the harness and docs).
App code = design8b 5d71ca4 plus `CameraCloser` and the lifecycle changes in `VideoCapture` / `MainActivity` (RELEASE_0.11.0-camfix1.md).
Every emulator run is listed, failing ones included; "harness" is the commit the run tested.

| Run | Harness | Result |
|---|---|---|
| 49015898711 | d0a3cf5 | 107 / 11, harness errors: `startActivityForResult` in QaActivity swallowed the `QaCover` start, so "leaving Jammi" never happened (L-01/L-01b/L-02 FAIL, the L-02 take kept recording, L-03/L-04 and takes 3/4 failed after it); CAP-05 −94.34 ms = `getFrameAtTime(OPTION_CLOSEST)` nearest-frame artefact. D-06 ×3 PASS (Preview tap 74–165 ms; design8b 5262–5345 ms), CAP-03 PASS, 0 ANRs |
| 49019104165 | 33c22c7 | **118 PASS, 0 FAIL** (attempt 2; attempt 1: ECJ download HTTP 429). L-01 8/8 (worst main-thread stall 481 ms), L-02 partial take with valid video, L-05 24 releases / 0 failed / 0 timeouts; the open-waits-for-close path ran 8× (waited 149–5140 ms) |
| 49019799984 | 2106dde | 106 / 6. (a) E2E-08 / 08b / 11 exports: "Decoder stalled: Take 2" (`SessionExport.Clip.advance`) on every export of one take-2 file — the same failure as design8 run 48789682704 (and design5 48600337276); the export started after the camera release (`camera-released` waitedMs 678 / 849, pending 0); `SessionExport`, `CaptureEncoder`, `StageCompositor` unchanged. Pre-existing, open. (b) L-02 failed only on the harness's own "≥ 1 s saved audio" threshold: 41344 of 109824 captured samples were saved, the same head trim (count-in + measured latency, 1.1–1.5 s) as that run's normal takes; replaced by a no-loss check (8042429). Install-over 43 → 45 → 46 PASS |
| 49021305509 | 2106dde | 116 / 5, all from lifecycle take 4: it was stopped 2.5 s after `recording` and registered without video (see the A/B below); it was also saved as "Partial" by the audio stop race below. L-04 then expected 4 pictures in Preview (harness; fixed in 6b42a5a). Exports, upgrade, D-06 ×3, CAP-03/05 PASS, 0 ANRs |
| 49023533935 | 8042429 | 115 / 6. L-02 PASS with the no-loss check (122880 samples read before leaving, all in the PCM; saved 82270 + trim 55970 = PCM). Lifecycle take 3 without video, take 4 5 frames / 340 ms; L-04 Preview as in run 4 |
| 49024326587 | 6b42a5a | **118 PASS, 0 FAIL**. New take-ending dump: lifecycle take 4's video started 1.45 s after `recording`, 1.05 s before the stop → 20 frames / 1403 ms |
| 49026343948 | A/B: design8b 5d71ca4 + four-take mode | 4 s takes: take 3 FAIL (11 frames / 683 ms), takes 2/4 short (2272 / 1200 ms); 7 s takes: 4/4 valid. Video started 0.27–1.59 s after `recording` (mean 0.97 s) |
| 49026346694 | A/B: camfix + the same mode | 4 s takes: takes 2/4 FAIL (7 / 8 frames), take 3 1956 ms; 7 s takes: 4/4 valid. Video started 0.47–1.84 s after `recording` (mean 1.10 s) |
| 49027346025 | 7724a9e (lifecycle takes 7 s) | 107 / 5: every lifecycle check PASS (takes 3/4: 3677 / 5566 ms of video); the 5 FAILs are the e2e exports, "Decoder stalled: Take 2" again (E2E-08 / 08b / 11), each started after the camera release (`camera-released` waitedMs 851 / 1005 / 706, pending 0); the legacy export PASS |
| 49027348471 | 7724a9e | **115 PASS, 0 FAIL** (the 3 clipboard read-backs are INFO: the emulator clipboard refused the 59–108 KB clips) |

Runs 7/8 (and 6): D-06 ×3 PASS (Preview tap 96–170 ms, release 0.26–5.36 s off the main thread, worst main-thread stall 275–372 ms),
CAP-03/05 PASS (error ≤ 0.03 ms), install-over 43 → 45 → 46 PASS, 0 ANRs in every mode, legacy (0.9.6-format project) PASS.

**Export "Decoder stalled: Take N" (pre-existing, open):** in the saved emulator job logs it appears in 5 of 35 runs before the camera
fix (0.10.0: 3 of 13; design5: 1 of 2; design8: 1 of 2) and in 2 of 8 camfix runs (49019799984, 49027346025), always on a recorded
take file in the e2e modes, never on the synthetic legacy/four-take files. Every camfix occurrence started after a confirmed camera release.
`SessionExport` / `CaptureEncoder` are unchanged; it needs its own investigation (the take file, the software decoder, the 15 s watchdog).

**Lifecycle takes without video (runs 4/5):** the harness stopped each lifecycle take 2.5 s after `recording`, while the emulator spends
0.3–1.8 s setting up the microphone before the video starts, and the encoder then waits for a keyframe. The A/B with an identical
four-take harness and no leave/return shows the same loss on design8b, and the same start delay on both (means 0.97 vs 1.10 s, within
the spread); with 7 s takes (as in the e2e mode) 8/8 takes were valid on both. Harness error, fixed in 7724a9e. Product note: a take
stopped within ~1–1.5 s of its start can end up with too little video on the emulator; not measured on the phone.

**Audio stop race (pre-existing since 0.10.1, 9d3fc17; not fixed, needs approval):** run 4's take 4 ended with "Unable to retrieve
AudioTrack pointer for getPosition()". `stopAll()` stops the input and the playback at once; the playback thread's `finally` calls
`at.release()` before `if(output==at)output=null`, and the capture thread's post-stop read 32 (a multiple of 16, a monitor check) called
`getPlaybackHeadPosition()` on the track being released. The capture saved 31 full blocks (126976 bytes = 31 × 4096) — only the block
read after Stop was dropped — but the take was registered as "Partial" (no Keep sheet; a Retake that ends this way is archived instead of
replacing the old take). It is the only occurrence in the 47 emulator job logs saved during the 0.10/0.11 work (they show only part of
each run's diagnostics, so others may have been missed); the camera fix does not touch this code or the stop order.

### 0.11 engine stabilization sprint (sprint1, versionCode 47, branch `claude/nifty-pasteur-jk3moj`, not on main)

| Run | Branch = commit | Result | Notes |
|---|---|---|---|
| 49849098859 | qa/sprint-1 = a17912f (diagnostics fix) | 126 PASS, 1 FAIL | Save checks E2E-08d/11d/14d PASS (96–165 KB read back identical; picker path 3 MB identical; a lost source gives "Save failed … missing"). FAIL L-02: emulator take timing (below). |
| 49856651579 | qa/sprint-2 = e456a02 (+ clean audio, Bluetooth timing, audio evidence) | 127 PASS, 0 FAIL | No crash, no ANR. The in-take offset fields work (`offsetEndMs`, `offsetDriftMs`, `offsetRangeMs`). |
| 49859911685 | qa/sprint-3 = e291945 (+ 4K/camera evidence, release strings, docs) | 126 PASS, 1 FAIL | Upgrade chain PASS: UPG-00 design8b (43) → UPG-01 sprint1 (47) → UPG-02 rollback2 (48), first install time unchanged, project and take md5 kept, app alive; downgrade refused (INFO). No FATAL, no ANR. FAIL E2E-04-take4-video: emulator take timing (below). |
| 49866069371 | qa/sprint-4 = 4f16334 (app code identical to e291945 and to the signed build 14a024b; docs only) | 123 PASS, 1 FAIL | Repeat of sprint-3. E2E-04 takes 1–4 PASS (take 4: 65 frames, 5919 ms). Upgrade chain 43 → 47 → 48 PASS again. No FATAL, no ANR. Save E2E-08d/11d/14d PASS (104–176 KB read back identical); the 3 clipboard read-backs are INFO (63–117 KB clips, emulator bridge). FAIL L-02: 14 frames (needs 15), 1190 ms of video for a take left 3 s in: the same preroll drop as below. |

**Emulator take timing (L-02 on sprint-1 and sprint-4, E2E-04-take4-video on sprint-3).** All are the documented "emulator takes need
time" trap, not a capture regression; with the same code, sprint-3 failed E2E-04 and passed L-02, sprint-4 the other way round:
- sprint-3 Take 4: `recordTake(4, 7000)` stops 5.5 s after `recording` turns true (1.5 s + 7000 − 3000 ms). The video started about
  1.4 s after `recording` (microphone set-up; `capture video-started` 6.46 s after Take 3's `registered`, stop 4.07 s after that).
- The encoder held 23 idle frames (`prerollFrames` 23, 2.3–4.6 s at the emulator's 5–10 fps) but wrote only 20 frames in all. A used
  preroll writes every held frame (`lastPts` starts at −1), so it was dropped, which happens only when its keyframe is 3 s or more older
  than Record. The file therefore starts at the next keyframe: 20 frames, 1939 ms, lead −2047 ms, against
  3.52 s of audio (the check wants video ≥ 60 % of the audio).
- Capture size was "1080p asked, 1920x1080 (1080p)", genuine, preview 1920x1080: the same 1920x1080 as in every earlier run
  (qa/sprint-1 and -2 probes). The Dev-only HQ processing toggle is off by default; `CaptureEncoder` and the encoder format are unchanged
  in the sprint (`EncoderSetup` only gained the `encoderFor` lookup).
- The emulator virtual microphone and output clocks are not locked to each other: `offsetDriftMs` of 14–334 ms per take on the
  emulator is not device evidence. The phone value is the measurement to read.
- The same drop before the sprint: a saved camfix-branch emulator log (camfix code, before any sprint change) has a take with
  `prerollFrames` 24 and `framesWritten` 20. Takes with a dropped preroll in the saved e2e dumps: camfix logs 1 of 34, sprint runs
  2 of 32 (sprint-1 and sprint-3). The L-02 take is not in those dumps; its 10 / 14 frames in 1045 / 1190 ms fit the same drop.
- Why it flips on the emulator: the encoder asks for a keyframe every 1 s at 30 fps (`KEY_I_FRAME_INTERVAL` 1, 30 frames); at the
  emulator's 5–10 fps that is a keyframe every 3–6 s, so whether the newest one is under 3 s old at Record is close to chance.
- Product note (unchanged since 0.10): a take whose camera idled more than 3 s before Record starts at the next keyframe. On a
  30 fps phone with a 1 s keyframe interval this costs at most about 1 s; not measured on the phone.

**Phone test of sprint1 (2026-12-17, Redmi Note 15 Pro+, Redmi Buds 6 Play): see docs/PHONE_TEST_0.11.0-sprint1.md.** Checks 1, 2, 5
and 7 PASS; 3 PASS in the log (same-stream calibration, drift < 0.3 ms) but the owner hears the click too quiet, take 1 too loud while
overdubbing, and click-to-take-1 timing better than before yet not exact; 4 no audible difference, controls clumsy; 6 front camera 4K
blocked with its reason (seen), rear camera 4K available (diagnostics only). Compare sources: only Raw (UNPROCESSED) clips at −5.5 dBFS.

### 0.11.0-sync1 (versionCode 50, branch `claude/nifty-pasteur-jk3moj`, not on main)

| Run | Branch = commit | Result | Notes |
|---|---|---|---|
| 50099184764 | qa/sync1-1 = 417f3be (app code = signed build d1619d5, release `v0.11.0-sync1-build40`) | 127 PASS, 0 FAIL | No FATAL, no ANR, no AudioTrack-pointer error (stop race). Upgrade chain click1 (49) → sync1 (50) → click1-rollback1 (51) PASS (first install time unchanged, recording md5 kept, project present). Legacy 0.9.6 project opens and exports (E2E-12/13/14). No Bluetooth on the emulator: the sync states, probe loop and re-timing are covered by `tests/test_sync_state.py` / `test_sync_digital.py` only. |

JVM before/after: click1 31/31 tests, gate 26/0, digital harness 27/40 sample-exact; sync1 33/33 tests (new `test_sync_digital` 40/40,
`test_sync_state`), gate 26/0. QaJvm LAT checks identical for the 3-chirp and 8-chirp probes.
