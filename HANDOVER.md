# HANDOVER — Jammi (as of 2026-12-07; current status 2026-12-21 in §0)

This is the full context for continuing Jammi in a new Claude Code session. Read `CLAUDE.md` first for
the rules. This file covers **history, current status, known issues, approaches that failed, and the
backlog**.

## 0. Current status (2026-12-21) — read this before the older sections

| | |
|---|---|
| Active branch | `claude/audio1` (all 0.10/0.11 work; `main` still holds the 0.9.8 handover `649b40d` and is an ancestor of it, not merged) |
| Latest release | **0.11.0-rc1**, versionCode 56, tag `v0.11.0-rc1-build47` (see `RELEASE_0.11.0-rc1.md` for the final tag and APK SHA-256): the audio3 code (commit 3163547) with only the version raised |
| Rollback checkpoint | branch `checkpoint/stable-0.11.0-rc1` = the release commit, plus the release tag; older checkpoints and the rollback procedure in `docs/ROLLBACK.md` |
| On the phone | 0.11.0-rc1 (56) installed 2026-12-21 18:42 over audio3, projects kept; the owner then stopped all phone testing |
| Next versionCode | 57 or higher |
| Sprint docs | `RELEASE_0.11.0-sync1.md`, `-audio1`, `-audio2`, `-audio3`, `-rc1`; `docs/SYNC_INVESTIGATION_2026-12-17.md`, `docs/AUDIO_INVESTIGATION_2026-12-20.md`, `docs/SYNC_AUDIT_2026-12-21.md` |
| Tests | 35 `tests/test_*.py` + numeric gate 26 checks (`qa/jvm/compare.sh … v097`), all run by `build.sh` and CI |

**Open, in the owner's order (no new features until sound and sync are verified together on the phone):**
1. The owner reported a sync regression after sync1. Measured on the phone it was not reproduced (`docs/SYNC_AUDIT_2026-12-21.md`):
   **pending the owner's real-world listening verification**, including which symptom is heard.
2. The owner's listening check of the Review level (audio2/3).
3. Then external inputs (RØDE Wireless PRO, neck microphones, USB microphone) and Bluetooth headphone output calibration + overdub sync.

**Owner's audio rules (2026-12-21):** keep the MIC recording quality and transients; no recording gain or aggressive compression to
win loudness; no automatic per-take normalization; at most one transparent whole-mix playback gain with master headroom; originals
untouched; verify with Smart Mix off (`docs/AUDIO_INVESTIGATION_2026-12-20.md`).

**How releases are made now:** the owner pushes with GitHub Desktop and starts *Actions → Build Jammi APK → Run workflow* on the
branch; the run publishes `v<versionName>-build<run>` with the signed APK (`docs/BUILD_AND_RELEASE.md`). Terminal git on the owner's
Mac has no GitHub credentials, and tag pushes were refused earlier, so checkpoints are branches plus the release tags.

**Set up another machine:** JDK 17 (Temurin), Android SDK platform 35 + build-tools 35.0.0, ECJ 3.38.0
(`https://repo1.maven.org/maven2/org/eclipse/jdt/ecj/3.38.0/ecj-3.38.0.jar`), Python 3. Tests need only `android.jar` and ECJ:
`for t in tests/test_*.py; do python3 "$t" "$ECJ_JAR" || exit 1; done` and `qa/jvm/compare.sh src/com/jammi/studio v097 build/qa-compare`.
Signed builds happen only in CI (the key is a GitHub secret). Phone tools: `adb`; `qa/sync/loopback_adb.sh` (acoustic loopback driver,
tap coordinates from click1, re-check them with `uiautomator dump`), `qa/sync/loopback_analysis.py`, `qa/sync/GridTiming.java`.
The owner's recordings and phone diagnostics from this sprint are backups on the owner's Mac (`~/Jammi-backups/`), not in git.

## 1. Snapshot

| | |
|---|---|
| Repository | https://github.com/erans12/jammi (private), branch `main` |
| Last tested code | commit `c454b0d`: tag `v0.9.8-build12` and branch `checkpoint/stable-0.9.8` (rollback checkpoint) |
| Version | 0.9.8, versionCode 23, released as GitHub Release `v0.9.8-build12` (APK attached). Later: 0.9.9 (24) and 0.10.0 (25) built from branch `claude/nifty-pasteur-jk3moj`, see `docs/BUILD_AND_RELEASE.md` |
| Handover commit | `ebc51f0`, branch `checkpoint/handover-2026-12-07` (adds only CLAUDE.md, HANDOVER.md, docs/, README pointer; no app code changed) |
| Signing | release key of 0.9.5, cert SHA-256 `C2C351FC…1877`; stored only as GitHub secrets `JAMMI_KEYSTORE_B64`, `JAMMI_KS_PASS` |
| Test device | Xiaomi Redmi Note 15 Pro+ (owner); the owner installs APKs from GitHub Releases |
| Tests | 16 python/JVM scripts + 25-check numeric gate (run by build.sh); emulator E2E 38/38 on 0.9.8 |

## 2. The owner and how to work with them

- The owner writes in **Hebrew**, so reply in Hebrew. Give short, concrete answers, and put details in a
  document when there are many.
- The owner's **binding expectations**, stated repeatedly:
  - Treat the 0.9.6 QA report as the work document (see `docs/QA_HISTORY.md`).
  - Prove every fix by measurement, not by "it compiles".
  - No regressions, no temporary workarounds, no unnecessary design changes.
  - Work in stages and run the tests after each stage.
  - Deliver a signed APK for every version, installable over the previous one without losing projects.
  - Always separate what was verified from what was not.
  - Give a short acceptance checklist for the phone.
  - Real-device results override emulator results.
- The owner does **not** want to compile manually. Every push to `main` builds and publishes the APK.
- Product ambition: "Premiere + DAW quality, but simple and intuitive from the phone."

## 3. Development history

- **0.7 – 0.8.0:** Shared-scene prototype. Takes keep their full frame and are clipped to vertical zones
  (2–4, later 2–5) in one fixed room. Prior clips loop in their zones while you prepare the next take.
- **0.8.1 – 0.8.4:** Phone/headset microphone choice with actual-route verification. Mirror handling on
  API 33+ (`MIRROR_MODE_NONE`). Stronger click. Vector icon UI. Per-route acoustic calibration.
- **0.9.0:** Reliability. Disk-backed original PCM with a recovery journal, atomic session metadata,
  non-destructive alternate takes (retake history), level check, export validation.
- **0.9.1:** 1080×1920 at 30 fps and 16 Mbit/s capture/export target; narrow feathered seams; deferred
  Bluetooth discovery.
- **0.9.2:** Experimental "Blend / Smooth scene": wider feather plus conservative colour matching.
- **0.9.3 – 0.9.4:** Bluetooth headset recording and calibration. Communication mode, up to 30 s route
  wait, and a `startBluetoothSco` compatibility path for the owner's Marley headset.
- **0.9.5** (the version the owner first shared, as APK + source): `CaptureEncoder` with MediaCodec;
  REALTIME→monotonic timestamp mapping; serialized preview seeks; Retake; AE/AWB lock; AAC at
  320 kbit/s.
- **CI set-up** (2026-12-01/02): GitHub repo `erans12/jammi`, Actions build with the original key from
  secrets, and a certificate check.
- **0.9.6:** Stability patch. Camera reopen retries after Keep, previous-take visuals reused, tolerant
  phone-mic route check.
- **Independent QA audit of 0.9.6:** 58/100, bugs B1–B16. The owner adopted it as the binding work
  document.
- **0.9.7:** Fixed B1–B8, B10 (partial), B13 and B14 with the numeric gate (25/25). **Then it failed on
  the real phone:** no video in takes, no Preview video, export said "No video takes".
- **0.9.8** (2026-12-03): Root causes found (camera timestamp base, reverb blocking, Play early-return, keyframe
  wait). Added Mirror, Smart Mix, Recording details, Diagnostics and the real-workflow emulator E2E
  (38/38).
- **2026-12-07, owner's device report:** recording on the real device works and combined export works.
  **Preview still fails.** Video and audio quality need substantial improvement. The owner asked for this
  handover before any further development.

Per-version detail is in `RELEASE_0.9.5.md` … `RELEASE_0.9.8.md`, `README.md` (0.8.x–0.9.1),
`BLEND_SCENE.md` (0.9.2), `BLUETOOTH_FIX.md` (0.9.3/0.9.4) and `UX_NOTES.md` (0.9.0 product notes).

## 4. Current status

**Works on the real device** (owner, 2026-12-07):
- recording takes;
- the combined "all takes together" MP4 export.

**Verified on the emulator and JVM, but not yet confirmed on the device:**
- the previous take visible and moving during overdub;
- Mirror;
- Smart Mix by ear;
- reopening old projects;
- AAC sync in non-Android players;
- Recording details content;
- the Save diagnostics flow.

Ask the owner about these.

## 5. Known issues (priority order for the next work)

> **Update 0.10.0 (2026-12-07):** the Preview, video-quality, export-plan and USB-microphone items below were
> worked on in 0.10.0 (branch `claude/nifty-pasteur-jk3moj`, not merged). Read `RELEASE_0.10.0.md` and the 0.10.0
> table in `docs/ROADMAP.md` first; the text below is the 0.9.9 analysis that led to it. The next step is the
> owner's diagnostics from the phone with 0.10.0 (measured export Mbit/s, encoder mode, preview fps/timings).

### P0: Preview ("Watch all takes") fails on the Redmi

- **Facts:**
  - Export works on the same device and the same takes, so the MP4 files and the composition maths are
    fine.
  - Preview uses a different path: `reviewSession()` → `SessionVisuals`, with one `MediaPlayer` per
    take on TextureViews plus `SEEK_CLOSEST` re-seeks every time drift exceeds 180 ms. Audio comes from
    `playAll()` → `LiveMixer` → `AudioTrack`. See `docs/PIPELINES.md` §8.
  - The exact symptom is **not known yet**: black, frozen, no audio, error toast, or crash.
  - **Update 2026-12-07 (owner's screen recording, analysed in `RELEASE_0.9.9.md`):** Preview starts. Both
    pictures move and the mix plays. Then the dialog closes by itself after 0.7–2.5 s, and the Record-page overlay
    repeatedly shows "Video preview unavailable for Take 6" (a `MediaPlayer` error while the camera and preroll
    encoder are open). 0.9.9 logs the close reason and the player error details. Ask the owner to reproduce it
    and tap **Share diagnostics**.
- **First step:** ask the owner for:
  1. a short screen recording of the failure;
  2. Export → **Save diagnostics** right after it happens (look at the `composition` and `playback`
     events: `visuals clips=…`, `player-error what/extra`, `output-clock-stalled`,
     `playback request/thread/started/failed`);
  3. the number of takes, their length, and whether a single-take review (tap a take) works.
- **Hypotheses to test, not fixes to apply blindly:**
  - The Redmi's hardware decoder/MediaPlayer cannot hold several 1080p/16 Mbit/s players plus seeks at
    once.
  - `SEEK_CLOSEST` with a 1 s GOP thrashes on the hardware decoder, causing constant seeking and frozen
    frames.
  - The camera or encoder has not been fully released when Preview opens.
  - AudioTrack timestamps stall on this device, so `visualTick` never advances.
  - A TextureView inside a `Dialog` window behaves differently on MIUI/HyperOS.
- **Direction already preferred by the owner's earlier spec:** "preview and export share composition
  logic". One robust option is a preview renderer built on the **export decode path** (MediaExtractor +
  MediaCodec → GL), driven by the audio clock instead of MediaPlayer seeks. That is an architectural
  change, so propose it with evidence first.

### P1: Video quality needs substantial improvement

- **Current settings:** a Camera2 1920×1080 stream at 30 fps; H.264 at 16 Mbit/s with a 1 s GOP;
  stabilisation off; AE/AWB locked during the take. Export re-encodes to 1080×1920 at 16 Mbit/s.
- **Areas to investigate with device evidence (sample frames from the owner):**
  - the sensor mode and crop (is 1080p a binned/cropped mode on this phone?);
  - bitrate, H.264 profile/level vs HEVC;
  - exposure/ISO noise in indoor light, and the frame rate dropping in low light;
  - focus locking;
  - colour/brightness consistency between takes (B11, B15);
  - generation loss from re-encoding;
  - export scaling filter quality in the GL shader;
  - 10-bit/HDR is out of scope unless asked.
- Don't guess. Measure on frames pulled from the owner's files.

### P1: Audio quality needs substantial improvement

- **Current chain:** `UNPROCESSED` if supported, else `VOICE_RECOGNITION`; mono 16-bit 48 kHz; no
  in-app input gain; Smart Mix and mastering only at render time.
- **First step:** read **Microphone → Recording details** and `InputReport` in the diagnostics from the
  owner's phone. Check the real source, any pre-processing Xiaomi still applies, the device sample rate
  and channels, and which microphone is used. Then get a raw take (the WAV or PCM original) and measure:
  noise floor, clipping, frequency response, and AGC pumping.
- **Candidates:**
  - choose the best built-in microphone and its orientation (`MicrophoneInfo`);
  - stereo capture if the phone has a usable pair;
  - a calibrated input-level workflow (B9 also affects calibration);
  - `MediaRecorder.AudioSource.CAMCORDER` / `MIC` comparisons on this device;
  - keep the originals untouched.
- Remember the owner's rule: **don't confuse louder with better**.

### Other open items

- **B9:** the latency probe can lock onto a late echo in reverberant rooms. Delays over 600 ms are
  rejected, which affects some Bluetooth devices.
- **B10:** there is no foreground service, so recording or export stops when the app goes to the
  background. Partial takes are kept.
- **B11:** the stored camera "look" is never reset. **B15:** blend colour matching is limited, and an
  ended take freezes on its last frame.
- **B16:** the UI is English only with no RTL, uses the deprecated `ProgressDialog`, and `MainActivity`
  is about 96 kB.
- **Bluetooth headset microphones** are limited to the voice-call band. The phone microphone is
  recommended.
- **Compositing** uses static vertical masks. There is no person or instrument segmentation, so a
  performer crossing a seam gets clipped, and camera movement cannot be corrected.
- **Not measured on the device:** heat, battery, mastering and export speed.

## 6. Approaches that failed or were superseded (don't repeat them)

| Approach | Why it failed | Replaced by |
|---|---|---|
| Mapping camera frame times with the **sensor's reported** timestamp source (0.9.5–0.9.7) | Encoder surfaces are MONOTONIC regardless. After sleep every frame was dropped, so takes had no video on the real phone. | `FrameClock` detection + explicit MONOTONIC base (0.9.8) |
| Starting the video file at the next keyframe | 0.6–1.3 s of missing picture at each take start | Keyframe preroll (0.9.8) |
| Closing an idle encoder with `finish()` | Waited about 6 s for end-of-stream | `abandon()` |
| Lazy reverb calibration on first use, clearing lines per silent sample (0.9.7) | Blocked the audio thread for about 17 s, and take 2 lost its audio | Constants + one-time clear (0.9.8) |
| `startPlayback` returning early on an empty buffer (0.9.7) | Streamed Play/Preview played nothing | Check `liveMix` (0.9.8) |
| Fixed −6 dB mixer headroom (≤0.9.6) | Exports too quiet (−26.8 LUFS) | Unity gain + mastering (0.9.7) |
| Whole takes in heap as `short[]` (≤0.9.6) | OOM with long projects | mmap `Pcm` + `PcmStream` (0.9.7) |
| Hard 3-minute cap (≤0.9.6) | Silent data loss | 30-min limit + storage policy (0.9.7) |
| Camera reopen retries + reused visuals (0.9.6) | Treated the symptoms. The real cause of "previous take invisible" was the empty video file (timestamp bug). | 0.9.8 root-cause fix (retries kept) |
| Bluetooth: per-stream device overrides; acoustic calibration through some headsets | Conflicting routes; headset firmware filters the test chirps | `setCommunicationDevice`, explicit failure (never "calibrated"), phone mic recommended |
| Declaring fixes from emulator or JVM results alone (0.9.7) | 25/25 green, but it failed on the phone | Real-workflow E2E + device checklist + Diag; device is authoritative |
| `gh` GraphQL and artifact downloads from some sandboxes | Blocked by the proxy | `gh api` REST for releases and release assets |

## 7. Backlog (preserve; nothing here is started)

The owner's full requirement list after 0.9.8 (P0 Preview/diagnostics, P1 video, audio, Smart Mix, P2
performance, and the deferred redesign and subscription tiers: Free 480p/30 s/watermark, Premium 720p–4K) is in
`docs/ROADMAP.md` and supersedes the tier ideas below where they differ.

1. **Smart Mix improvements.** Today it has position pan, ±6 dB balance, 70 Hz HPF, a gentle expander
   for noisy takes, light peak control, and a shared room.
   - Possible next steps: per-take tonal EQ matching, de-essing for vocals, instrument-aware presets,
     user strength control (subtle/medium/strong), smarter room choice, and loudness-aware monitoring.
   - Must remain non-destructive, bypassable and identical in preview and export.
   - Must avoid gates, pumping and metallic artefacts.
   - Validate by ear on the owner's real recordings, not just numerically.
2. **Complete UI/UX redesign.** This is a full redesign, only when the owner starts it explicitly.
   - Known inputs: few taps for a musician holding an instrument; large controls; clear states for
     Record → Keep → Preview → Export.
   - Fix B16: localisation/RTL, Hebrew support, and replacing `ProgressDialog`.
   - Split up `MainActivity`.
   - Protect behaviour with the E2E workflow before restructuring.
3. **Subscription tiers.** Not designed yet. Open questions for the owner:
   - which tiers and prices;
   - which features are gated (export resolution, watermark removal, number of takes, effects, Smart
     Mix);
   - distribution. Today the app is a sideloaded APK from GitHub Releases. Google Play Billing requires
     Play distribution, which brings a new signing setup (Play App Signing must keep the same upload
     key / certificate continuity).
4. **Export resolutions.** Today there is one fixed combined export at 1080×1920, 30 fps, 16 Mbit/s.
   - Options: 720p (fast/small), 1080p, and possibly higher. Higher than 1080p requires higher-resolution
     **capture** first.
   - Bitrate presets, and maybe 60 fps.
   - Tie the options to tiers.
5. **Watermark.** Not implemented. It is likely a free-tier feature: a Jammi logo burned into
   `SessionExport` (GL overlay) and `VideoExport`. Its position, size and opacity should be decided with
   the owner. It must never cover a performer's slot centre.

## 8. How to continue in Claude Code

**Claude Code on the web / desktop / mobile:**
1. Open https://claude.ai/code.
2. Pick repository `erans12/jammi`, branch `main`.
3. Start with a prompt such as: *"Read CLAUDE.md and HANDOVER.md. Summarise the current status, then
   wait for my next task."*

**Claude Code CLI on a computer:**

```bash
git clone https://github.com/erans12/jammi.git && cd jammi
claude   # Claude Code loads CLAUDE.md automatically
```

Suggested first session, before any new code:
1. Run the full local test suite to establish the baseline (see CLAUDE.md, "Build and test").
2. Ask the owner for the Preview failure evidence (§5 P0) and sample media for the quality work.
3. Propose a plan for the P0 Preview fix with root-cause evidence, then implement it in small stages
   with tests, a `qa/**` emulator run, a version bump to 0.9.9 (versionCode 24) and a device checklist.

## 9. Acceptance checklist template for the phone

- [ ] Install the new APK over the previous version; existing projects open.
- [ ] New project → record a 15 s take → Keep: no "video failed" message.
- [ ] Record take 2 with headphones: take 1 is visible, moving, audible and in sync.
- [ ] You appear on the side where you sat (otherwise use Scene → Mirror).
- [ ] Watch all takes: every take is visible and audible together.
- [ ] Export → All takes together → open in the Gallery: positions correct, lips and fingers in sync.
- [ ] Force-close, reopen the project, repeat Preview and Export.
- [ ] Mix → Smart Mix on/off during playback: better balance without losing naturalness.
- [ ] Microphone → Recording details: note Source and Pre-processing.
- [ ] On any failure: Export → Save diagnostics and send the file.
