# Jammi roadmap after 0.9.8 (owner's requirements, 2026-12-07)

This is the owner's requirement list, in their priority order. It is the working document for the next releases,
next to the 0.9.6 QA report (`docs/QA_HISTORY.md`). Each item has a status and the evidence it rests on. Rules for
all stages: root cause before fix, no regressions, a measurable test for every fix, an emulator E2E run for
camera/preview/export/persistence changes, signed APKs that install over the previous version, Hebrew to the
owner, and "verified on the phone" only when the owner has verified it.

The ultimate goal is music videos that musicians are proud to publish: exceptional sound, professional video
quality and an effortless creative experience.

## 0.10.0 status (2026-12-07, branch `claude/nifty-pasteur-jk3moj`, not merged)

Details and the verified / not-verified lists are in `RELEASE_0.10.0.md`.

| Item | Status |
|---|---|
| Preview: one GL compositor on the export decode path, audio clock, transport (restart, pause, seek, Mix), outside touch ignored | Done; emulator verified (preview == export 7.9/255, 5/5 repeated rounds, 0 decoder errors). **Phone pending** |
| Video: CBR/VBR + High profile + BT.709 tags + fixed 30 fps range, measured bitrate/fps/dropped frames in diagnostics | Done; tags, fps and 0 dropped frames emulator verified. **Real bitrate only measurable on the phone** |
| Export presets 480p/720p/1080p/4K, Free/Premium/Dev test tiers, watermark | Done, no billing and no prices. Emulator verified |
| USB / wired microphone with BT or wired headphones, never a silent fallback, detach keeps the take | Done; JVM verified with stub devices. **Phone pending** |
| Smart Mix per-track Solo and Reset to automatic | Done (Mute, Volume, Pan, Reverb, Smart Mix on/off existed) |
| Smart Mix adaptive NR / corrective EQ | Not started: needs listening tests on the owner's takes |
| Stereo USB capture, foreground service, 4K capture | Not started; stereo changes the take format and needs approval |
| UI: design system, screen map, splash | Restyle + splash done; screen restructuring per `docs/DESIGN.md` not started |

## Owner decisions after 0.10.0 (2026-12-07)

- **Dev test** stays the default export tier for the owner's private testing builds.
- **No real payments and no subscription pricing** (unchanged; billing stays off).
- **USB stereo recording: approved**, on condition that existing mono recordings and all older projects stay fully
  compatible (rule 6: new keys read with `opt*` defaults, mono PCM takes keep loading, mixing, previewing and
  exporting exactly as before). Planned after the owner's real-device test of 0.10.0.
- **Do not merge into `main` yet.**
- A 4-take Preview in which not every take moves is a **functional failure**, never INFO: mandatory E2E check
  `E2E-16-four-take-moving` plus the JVM simulation in `tests/test_video_quality.py`.
- Next step: the owner tests the signed 0.10.0 APK on the Redmi before further development.

Requirements that stay open (preserved, not dropped):
- **Professional audio quality**: measure the real input chain on the Redmi (`InputReport`, raw takes), best
  microphone/source, calibrated input level, no AGC pumping; "louder is not better".
- **Smart Mix**: subtle adaptive noise reduction, transparent corrective EQ, a strength control; validated by ear on
  the owner's takes; non-destructive, bypassable, identical in preview and export.
- **Native 4K capture** (export already offers 4K only for 4K recordings, so it never upscales).
- **Complete UX redesign**: the screen restructuring of `docs/DESIGN.md` (0.10 only restyled the existing screens).

## v0.9.9: P0 Preview & playback, P0 diagnostics

### Diagnostics. Status: done in 0.9.9 (emulator/JVM verified, phone pending)
- Root cause of "Save diagnostics missing": the button was the last item of the Export sheet, below the fold
  (see `RELEASE_0.9.9.md`).
- Copy / Share / Save diagnostics, a full report (device, camera, microphone, decoder errors, preview errors, A/V
  sync, take metadata, export errors, exceptions, Android exit reasons, own logcat).

### Preview ("Watch all takes"). Status: evidence collection; fix after the root cause is known
Requirements:
- all performers visible together in one continuous composition;
- audio and video in sync;
- previous takes visible and audible while recording;
- repeated playback without freezing, black frames or decoder errors;
- mixer changes audible in real time;
- preview == export (composition and mix);
- 2, 3 and 4 takes reliably.

No static thumbnails, and no hiding of errors.

Evidence so far (owner's screen recording, analysed in `RELEASE_0.9.9.md`):
- Preview starts on the Redmi (both pictures move, the mix plays) but the dialog closes after 0.7–2.5 s.
- The Record-page overlay then reports `MediaPlayer` errors for Take 6, repeatedly.
- The dialogs use `Theme.Material`, where a touch outside the window cancels the dialog. The Preview window is 85 %
  high and centred, so the top band with the ▶ button is outside it.

Next steps:
1. The owner reproduces it with 0.9.9 and taps **Share diagnostics**. Read `review-closed reason`,
   `player-error what/extra`, `players`, the codec `max instances`, `app pause/stop-all caller` and `app start`
   (activity recreated?).
2. Fix the proven cause with a regression test, plus E2E steps for repeated preview (open → play → close ×5),
   3 and 4 takes, and Preview after recording.
3. If the cause is decoder capacity or MediaPlayer seeking (one hardware decoder per take, `SEEK_CLOSEST`
   re-seeks, overlay players running while the camera and preroll encoder are open), propose with that evidence
   **one GL compositor for preview built on the export decode path** (MediaExtractor + MediaCodec → the same
   shader as `SessionExport`, driven by the AudioTrack clock). Preview would then equal export by construction.
   This is an architectural change and needs the owner's approval before it starts.

## Next milestones (P1, after v0.9.9)

### Professional video quality
Measured: the owner's export is H.264 High@4.0 at **3.84 Mbit/s** average, although 16 Mbit/s is requested.
The encoder's default bitrate mode undershoots. Capture uses the same request.

Requirements:
- maximise real capture quality;
- native 1080×1920 portrait at a stable 30 fps where supported;
- an H.264 export target of 12–16 Mbit/s that is actually reached (explicit bitrate mode, profile and level;
  measure the actual rate on the phone);
- sharpness, fine detail and natural skin tones;
- correct SDR colour conversion and metadata (BT.709 / limited range in capture and export);
- no unnecessary scaling or repeated compression;
- exposure, white balance and focus locked between takes where supported (B11);
- consistent framing, orientation and mirroring;
- better automatic colour and exposure matching between takes (B15);
- seamless blending: no visible seams, ghosting or abrupt lighting changes.

The result should look like one camera filming several musicians in one room.

First step: the take files' real bitrate and frame timing (now in the report), sample frames from the owner,
and a comparison with the phone's own camera app under the same conditions.

### Professional audio recording
Investigate the whole chain:
- actual microphone selection and routing;
- raw PCM quality;
- AGC / AEC / NS;
- Bluetooth limits;
- clipping, distortion, noise floor and gain staging;
- resampling and unwanted processing;
- frequency response and dynamic range.

Prefer UNPROCESSED where supported, at 48 kHz, with originals untouched. Loudness normalisation is not
recording quality. Compare against the phone's native camera app under equivalent conditions.

First step: the Recording-details / `InputReport` section of the report, plus a raw take (WAV/PCM) and a
native-camera recording of the same performance.

### Jammi Smart Mix
Default automatic processing:
- gentle panning from the performer's real position in the video;
- intelligent balance between instruments;
- subtle adaptive noise reduction;
- transparent corrective EQ;
- a natural shared stereo room;
- gentle compression where needed;
- transients and dynamics preserved;
- controlled mastering loudness with true-peak protection.

No metallic NR artefacts, unnatural reverb or over-limiting. Everything non-destructive, adjustable and
bypassable, and identical in preview and export.

0.9.8 already has position pan, ±6 dB balance, a 70 Hz HPF, a soft expander, light peak control, a shared room
and mastering to −14 LUFS / −1 dBTP. Missing: adaptive NR, corrective EQ, and a strength control. Validate by ear
on the owner's recordings.

## P2: performance & reliability
- Faster export at the same quality.
- CPU / GPU / memory / battery use, and overheating (not measured on the phone yet).
- Sync over long recordings.
- Existing projects and signing preserved.
- No regressions in recording, overdub or export.
- Foreground service (B10).

## Deferred backlog (do not implement in the current critical-fix sprint)

### Complete UI/UX redesign
- A full screen map and user journey.
- Redesigned opening and project-selection screens.
- Replace the generic "AI-generated" look with a colourful, playful, distinctive, premium identity.
- Jammi should feel like a musical instrument and a creative playground, not a technical video editor.
- Also B16: Hebrew/RTL, replacing `ProgressDialog`, and splitting `MainActivity`, protected by the E2E workflow.

### Subscription model
- **Free:** 480p export, at most 30 seconds, Jammi watermark.
- **Premium:** 720p, 1080p and 4K export where supported (4K requires 4K capture first), no duration limit, no
  watermark.
- Open points: prices; distribution and billing (Google Play Billing needs Play distribution with signing
  continuity for the existing key); watermark design (position, size, opacity; it must never cover a performer's
  slot centre).
