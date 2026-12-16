# Jammi 0.11.0-sprint1 (versionCode 47) — engine stabilization sprint

Branch `claude/nifty-pasteur-jk3moj` (from camfix1 81e85f8 = design8b + camera released off the main thread). Not merged
into `main`. Rollback: `claude/rollback-design8b-2` (design8b 5d71ca4 code, versionCode 48, version strings only), see
docs/ROLLBACK.md. Same package and signing key; the project format is unchanged (new settings are separate preferences).

Commits: a17912f diagnostics files, d1e1ce3 clean audio, 4c384e4 Bluetooth timing, e456a02 audio evidence, a8205d6 4K and
camera evidence, 14a024b version.

## P0 — diagnostics files (a17912f)
- **Confirmed bug (owner):** Copy diagnostics worked, the exported files were empty.
- **Root cause:** not provable from the owner's log, because no save step was logged. The file paths wrote through
  `openOutputStream` without checking what arrived. The save picker's source file lived only in `pendingExport`, which is lost
  when Android recreates the activity behind the picker. Mode "w" can leave an older, longer file's tail.
- **Fix:**
  - "Save diagnostics · TXT" writes straight to Downloads/Jammi through MediaStore.
  - Every delivery path (MediaStore, save picker, export picker) opens with "wt", syncs, reads the file back and compares it
    byte by byte (`FileCheck`).
  - The result is shown ("… N KB, read back and checked" or "Save failed · reason") and logged (`file-saved` /
    `file-save-failed` with bytes written and read back). A failed file is deleted, never left empty.
  - The picker source survives activity recreation.
  - The report separates this app session (problems and log) from earlier sessions. The file report is never truncated;
    only the clipboard copy is cut.
- **Measured (emulator):** E2E-08d/11d/14d save checks PASS in run 49849098859:
  - The saved Downloads file is 96–165 KB, the read-back size is identical, and the header and end marker are present.
  - Picker path: 3 MB identical, an older longer file is truncated.
  - Lost source: "Save failed … missing".
- **Phone:** not verified.

## P0 — clean audio (d1e1ce3)
- **Confirmed (code):** Smart Mix (on by default) applied processing nobody chose:
  - a 70 Hz high-pass;
  - a downward expander, which is noise reduction (it worked on the owner's Take 2);
  - a 1.6:1 compressor;
  - a forced 12 % room send.

  "Dry" still fed each take's reverb send into the Room reverb.
- **Fix:**
  - Smart Mix is now only a static level balance (±6 dB) and position pan (±30 %).
  - Reverb is heard only when the user sets it and picks Room or Hall.
  - Dry is bit-exact even with a send set; the mixer label says "silent while Sound is Dry".
  - Capture, mastering and export are unchanged.
- **Measured (JVM):**
  - A noisy take through Smart Mix is bit-identical. Before, the hiss was reduced by 4.75 dB, and the test fails on the old code.
  - Dry with send 26 % and effect 50 % is bit-identical with no tail.
  - Gate B7f-dry-is-dry passes.
- **Phone:** not verified (listen: Smart Mix on/off now differ only in level and position).

## P0 — musical alignment with Bluetooth monitoring (4c384e4)
- **Audit (code):** one sample timeline.
  - trim = (outputZero − inputZero)·R + prefix + correction.
  - prefix = 0.5 s warm-up + one count-in bar.
  - Click and backing run through the same monitor limiter.
  - The trim/video-lead differences in the owner's log equal the encoder keyframe preroll; they are not a sync error.
  - The calibration correction is stored per route and applied only when measured in this app session.
- **Root cause (owner's log):** two Headphone sync measurements 23 s apart on Redmi Buds 6 Play gave −5.9 ms and +77.7 ms.
  The delay Android does not report (the earbuds' buffer) is set when a Bluetooth stream starts, and every take started a new
  stream after silence.
- **Fix:** `OutputKeepAlive` plays one silent media stream to Bluetooth headphones while Jammi is on screen.
  - It never takes audio focus. It is released on pause, with the headset (call) microphone, and on reroute.
  - Each measurement records the stream it was measured in. Capture logs `calibration` (same stream / STALE / not measured).
  - The sync sheet and the take-saved message say "Bluetooth restarted since Headphone sync · measure again for exact timing".
  - Capture re-samples the output−input offset during the take (`offsetDriftMs`, `clock-moved`).
- **Measured (JVM simulation, `tests/test_musical_alignment.py`, the app's own timing classes):**
  - Setup: 60/77/120/180 BPM, 3/4 and 4/4, takes of 8–120 s, overdubs with and without click and count-in, mastered export.
  - Worst error is 0.48 ms with a same-stream calibration.
  - A calibration from an earlier stream shifts the overdub by exactly the change: 83.5 ms. That is what the owner heard.
- **Phone:** not verified. The keep-alive premise (one stream keeps the delay constant) is the hypothesis to confirm.

## P0 — input clipping evidence (e456a02)
- **Confirmed (owner's log):** every phone take peaked at exactly 17381 (−5.5 dBFS) with flat tops. The signal was clipped
  inside the phone before a fixed gain; no software can undo that.
- **Added (Dev Test builds):**
  - In Microphone & sync, "Compare sources · play loud for 15 s" records 3 s each through Raw, Performance, Camcorder, Mic and
    Voice, with AGC/NS/AEC off and the actual platform source logged. It shows peak and flat tops per source, and you can keep
    the cleanest.
  - Performance (VOICE_PERFORMANCE) can be chosen. The default stays Raw.
- The mastering plan (input loudness, true peak, gain) and what the limiter did (share of limited frames, deepest reduction)
  are now in diagnostics; before, they were only in logcat.
- **Measured (JVM):** a −18 dBFS chord with −5.5 dBFS pick attacks gets +7.9 dB and is limited on 0.40 % of frames by at most
  1.0 dB.
- **Phone:** not verified. The source comparison is the device test.

## P1 — camera, preview, 4K (a8205d6)
- **4K recording** (Scene sheet → scene details → Recording quality: 720p / 1080p / 4K):
  - 4K is used only when the camera streams a 3840×2160 16:9 size at 30 fps and an H.264 encoder accepts 3840×2160 at
    30 fps. It records at 45 Mbit/s with a 1920×1080 preview stream.
  - Otherwise 4K cannot be chosen and the sheet says why, for example "no 3840x2160 stream" on the front camera.
  - Export already offers 4K only for 4K takes, so nothing is ever upscaled and called 4K.
  - 1080p stays the default and picks exactly the old size: the same result on 500 random camera tables.
- **Camera evidence:**
  - Diagnostics list per camera: video sizes with top fps, 4K availability with the reason, preview size,
    noise-reduction/edge/tonemap/AF modes, and pixel array.
  - Every take logs the processing the camera really applied: noise reduction, edge, tonemap, AF and focus distance, crop,
    stabilisation, and stream/preview size.
  - Dev Test A/B: "camera processing: high quality" requests HIGH_QUALITY noise reduction and edge where listed. Default
    requests are unchanged.
- **Preview:**
  - The compositor now logs steady-state fps after every visible take shows a picture, so start-up is excluded. The owner's
    22.3 fps sample was a 1.6 s review that included decoder start-up.
  - It also logs late frames (picture more than two frames behind) and the longest frame gap.
  - The decode loop itself is unchanged; it is the working compositor.
- **Phone:** not verified (4K availability, picture comparison with the Xiaomi camera, steady-state fps).

## Verified (how)
- JVM: all 30 `tests/test_*.py` pass. New ones: test_diagnostics_save, test_musical_alignment, test_audio_evidence and
  test_capture_quality; test_smartmix was rewritten. Gate `qa/jvm/compare.sh … v097`: 26 PASS, 0 FAIL (B7f new).
- Emulator (API 34), qa/sprint-1 = a17912f, run 49849098859: 126 PASS, 1 FAIL.
  - The FAIL is L-02: the take left 3 s in had 10 video frames, and the harness wants 15.
  - The video started 2.25 s before leaving; the emulator camera runs at 5–10 fps and the encoder waits for a keyframe.
  - This is the documented "emulator takes need time" trap. Capture code is unchanged in that commit.
- Emulator, qa/sprint-2 = e456a02, run 49856651579: 127 PASS, 0 FAIL (clean audio, Bluetooth timing, audio evidence).
- Emulator, qa/sprint-3 = e291945 (the code of this build), run 49859911685: 126 PASS, 1 FAIL.
  - Upgrade chain PASS: design8b (43) → sprint1 (47) → rollback2 (48) installed over each other; first install time, project and
    take md5 kept; downgrade refused (INFO).
  - The FAIL is E2E-04-take4-video: the same emulator take timing as L-02 (the video started about 1.4 s after recording began and
    4.1 s before stop; the preroll keyframe was ≥ 3 s old and dropped: 1.9 s of video against 3.5 s of audio). Capture size, encoder and processing defaults are
    unchanged. Details: docs/QA_HISTORY.md.
- Emulator, qa/sprint-4 = 4f16334 (same app code, docs only), run 49866069371: 123 PASS, 1 FAIL. E2E-04 takes 1–4 and the upgrade
  chain PASS. The FAIL is L-02 (14 frames, needs 15): the same emulator preroll drop, which also appears in a camfix log from before
  the sprint.

## Not verified on the phone (all of the above)
1. Save diagnostics · TXT on the Redmi: the file in Downloads/Jammi is not empty and matches Copy.
2. Bluetooth: measure Headphone sync twice a minute apart without leaving Jammi. The corrections should now agree within a
   few ms (before: −5.9 vs +77.7).
3. Overdub at 77 BPM with the Buds: take 2 on take 1. The log shows `calibration: bluetooth, same stream`.
4. Smart Mix on/off: no hiss change, no added room.
5. Compare sources with a loud strum: which source has no flat tops?
6. Recording quality: is 4K offered on the rear camera, and what does the sheet say for the front camera?
7. Preview of two 1080p takes: `steadyFps` in diagnostics.
