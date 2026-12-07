# Jammi

Latest release: **0.9.8** (see RELEASE_0.9.8.md). Developers and Claude Code: start with **CLAUDE.md** and **HANDOVER.md**; pipelines, build/CI and QA history are in `docs/`.

The sections below are the historical notes of 0.8.x–0.9.1.

# Jammi 0.9.1 — microphone route and portrait-video quality patch

Changes made in this source revision (not yet tested on an Android phone):

- **Headset microphone:** Bluetooth voice/call route is explicitly selected before recording, but device discovery is now deferred until AudioRecord is active, because some Android audio stacks expose the headset input only after recording starts. The app verifies the actual routed input and refuses to use the phone microphone silently when Headphones was selected. Handles headset output duplication between A2DP and SCO, and does not treat a failed pre-start device selection as an immediate error on the Bluetooth route.
- **Headset playback:** During capture using a Bluetooth call microphone, backing and click use a mono voice-communication AudioTrack. Normal phone-mic recording still uses stereo headphone playback. Calibration test audio uses mono in call mode, stereo otherwise.
- **Headset test:** The existing "Check microphone level" path uses the same deferred route verification as capture and calibration. The settings text now explains that Bluetooth headset microphones use a low-bandwidth call profile and may sound worse for music than the phone mic.
- **Native camera:** Prefers a camera-supported 1920×1080 portrait-oriented recording size (with orientation metadata), 30 fps, up to 16 Mbps H.264; falls back to available sizes when necessary.
- **Combined portrait export:** Increased target from 720×1280 @ 24fps / 6Mbps to 1080×1920 @ 30fps / 16Mbps. Fixed same-room areas still retain each original full camera frame, with a narrow feathered overlap (~34 px) instead of a hard central line. Export order is sorted by stage position.

**Honest limits:** This is still fixed-region compositing with feathered seams, not AI person-and-instrument segmentation or automatic shot-by-shot colour matching. The musicians must stay in their assigned area, with a fixed phone and stable lighting. Increasing the encoder resolution does not restore detail missing from an already-recorded 720p original. A future cutout model must preserve instrument strings, hands, outlines, and motion without moving the background.

**Build / verification status:** Route mock tests (including late SCO discovery), SceneLayout Java compile and Java parser checks pass. No APK was generated in this environment because Android SDK platform 35, build-tools 35.0.0, and ECJ are not installed. No claim of successful on-device Bluetooth capture, calibration, GPU blending, camera orientation, thermal behaviour, or export quality is made until testing on the target phone. Use the original development signing key in the source bundle and the documented build variables to install 0.9.1 as an update without wiping existing sessions; do NOT uninstall 0.9.0 before an update.

Recommended on-device acceptance test: (1) connect headphones, select Headphone microphone, and use Check microphone level while tapping the *headset mic* and then the *phone* separately; (2) record a 10-second voice take and play back; (3) record a second layer and verify both audio timing and image edges; (4) export and inspect actual 1080×1920/30fps metadata and sharpness; (5) repeat with phone microphone while still monitoring through headphones; (6) try disconnecting Bluetooth during recording; verify graceful failure and recovery of saved partial audio.

---

## 0.9.0 — reliability and recording workflow

- Original audio is appended to disk during capture, synced periodically, with a recovery journal. Errors retain partial audio; restart imports journals as recovered takes. Recovery after abrupt process death is audio-only, and the final in-flight buffer is not guaranteed. AtomicFile protects session metadata. Existing recordings are not rewritten.
- Retake keeps the old performance as an archived version. Only the chosen version appears/sounds; history restores it. A failed retake keeps the old version active. Panel-mode positions remain independent.
- Microphone/output selection rejects ambiguity and checks actual input. Calibration is keyed by actual pair, transport mode and device identity; only measurements verified in this app connection lifetime apply. Old stored measurements are not silently trusted. Reconnect/restart can require remeasurement.
- Five-second selected-mic level check and recording meter. Compact mixer with pinned playback and channel-detail sheets. Settings icon, shorter calibration steps, 2–5 scene positions, smaller empty take strip.
- Video export cancellation reaches AAC/mux copy; failed private output is removed, finished MP4 is checked for audio and video tracks. WAV rendering and document copying run off UI thread. Display includes elapsed export time. Preview and export hold the final picture through audio tails.
- Tests cover original PCM recovery, partial samples, versions, explicit/ambiguous routes, DSP, timing, stereo and scene geometry. No physical phone or Android UI runtime was available. Seamless person segmentation, measured device drift/export performance, accessibility validation and full engine/UI extraction remain open.

## 0.8.4 — audio settings and route calibration

Global microphone selection and calibration status in Audio settings, accessible from Sessions and the recording microphone control. Separate phone/headset calibration keys. Unmeasured connections prompt before recording (including the first take); Sync ! marks missing calibration. Acoustic measurement now prepares and verifies the selected input and matching communication output, cleans up the route, and saves only a successful measurement. Headset voice processing can prevent measurement: failure leaves calibration unset. Existing takes retain timing. Host regression suite and signed build validated; real Marley/Xiaomi calibration is not device-tested.

## 0.8.3 — metronome icon

Recording screen uses the vector metronome control with a mint active state and compact tempo number. Off state is icon-only. Accessible description and tooltip include on/off and BPM; refresh on settings dismissal and click preview.

## 0.8.2 — visual instrument panel

Custom Canvas vector icons replace font glyphs and word-heavy recording controls. Coral record, mint playback/scene, lavender mixer, gold export, and consistent track colours. Four compact tools reclaim camera space; short captions, content descriptions and long-press tooltips retain discoverability. Touch ripple and haptic feedback, coloured session art, outlined take thumbnails and tinted mixer faders. Session and audio formats unchanged. Signed build and all existing host regression checks pass; physical Android visual/accessibility validation remains necessary (no emulator/device available in this workspace).

# Jammi 0.8.1 — microphone, mirror and stronger click

- Mic button selects Phone or Headphones for new recordings and persists that choice. Phone remains default. Bluetooth headset mode uses AudioManager communication routing; its matching microphone is selected and checked against AudioRecord's actual route. Wired/USB headset inputs are also eligible. Missing/rejected/changed input fails explicitly instead of saving a phone-mic take under a headset label. The status displays the actual input product name. Bluetooth microphones can invoke voice-band audio processing; music quality and latency depend on the device.
- Phone-mic acoustic calibration is not applied to headset-mic recordings. That route still needs device timing verification. Communication mode is released when capture ends. The backing uses the same communication output while the headset mic is active.
- On Android 13+, both preview and recorder Camera2 output configurations explicitly use MIRROR_MODE_NONE. On Android 12 the front preview has a horizontal compensation. Stored clips and export pixels are unchanged. Physical front-camera preview/record/export agreement still needs confirmation; old takes were not rewritten or repositioned.
- Click amplitude rises from 12000 to 27000 before its envelope, with a longer 20 ms pulse and slower decay. The backing receives additional monitoring headroom while the click is enabled. The click never enters audio exports. This does not raise the phone's system volume.
- Validation: Android build/signature, DSP/mixing, timing, stereo, scene geometry and stronger-click headroom tests; simulated input routing tests cover phone/headset selection, rejection, missing headset and cleanup. No physical Xiaomi/Marley test has been performed. Install as an update, retaining sessions.

# Jammi 0.8.0 — Shared scene prototype

## New direction
Portrait multi-performance compositing in a fixed room, matching the user's sofa/studio references. New projects default to Shared scene. Scene offers 2–4 zones with adjustable vertical boundaries. Each clip retains the original full-frame scale and position; only its assigned zone contributes to the result. Existing sessions remain in their old panel mode unless Shared scene is explicitly enabled. Only enable it for clips captured from exactly the same fixed camera.

Workflow: fix the phone on a tripod in portrait, select the number of positions in Scene, frame every instrument fully inside its coloured zone, then record each position without moving the phone. Prior clips loop silently in their assigned regions during preparation, alongside the live front/rear camera. During playback/overdubbing their video follows the audio clock instead. Watch and combined MP4 use the same boundaries. Boundaries can be adjusted after recording; original files are retained. New recordings use the first unoccupied zone. Deleting a take makes its zone available for a replacement.

Limits: hard vertical masks, no person/instrument segmentation, no overlap handling, no automatic camera-motion correction, no cross-take exposure matching. Keep lighting constant and do not cross zone boundaries. Clips that end early leave their area empty in export. Seamless quality depends on capture conditions; real device preview/export orientation and synchronization have not been verified here. This is an initial working implementation, not a guarantee of perfect compositing.

## Included unfinished 0.7 work, now packaged here
Stereo live mixing and stereo WAV/session AAC export; per-take equal-power pan and independent reverb controls; stronger click (old levels migrated once, click gets its own monitoring headroom); teal/violet background and per-channel colours. Individual take exports retain original mono audio.

Overdub backing is mixed as a stream instead of preparing an entire offline mix after starting the mic. Captured PCM is appended in blocks and capture/playback threads use Android audio priority. This removes one potential capture-buffer overrun source but does not prove that Bluetooth timing is now exact. Stereo has a separate headphone-calibration key; perform Sync once for this new output format.

Combined video export now uses sequential MediaCodec decoders into SurfaceTextures, GPU full-frame/masked composition and a surface encoder at 720×1280, 24 fps, followed by stereo AAC muxing. No per-frame MediaMetadataRetriever seeking and no CPU RGB/YUV conversion. Cancel is checked between decode/render operations. Export speed, concurrent decoder limits and GPU orientation need phone testing; no speedup ratio is claimed.

## Verification
Build/signature and host JVM tests passed for stereo separation, per-track reverb isolation, live pan/gain/mute/timing, DSP stability/decay, click headroom, calibration correlation, timestamp handling and shared-scene geometry. No Android device or emulator end-to-end video export test has been completed for this build.

# Jammi 0.6.1 — measured headphone sync

The 0.6.0 device-timestamp alignment did not resolve sync on the user's three-take Bluetooth session. This update adds a measurable correction rather than claiming timestamps alone equal acoustic timing.

- Sync → Measure headphone delay: hold a removed earbud 1–2 cm from the phone mic, at normal listening volume. Three short chirps are recorded via the phone mic. Normalized correlation compares their actual arrivals to timestamp-predicted positions; saves only if all three are detected and agree within 8 ms. Silence, weak matches, route changes and unstable results are rejected. Disable ear detection if removal pauses playback.
- Correction is stored per device type/product name and applies only to newly recorded monitored takes with valid timing. Recalibrate after reconnecting or changing modes; headphones of the same reported model share the key. This is not continuous wireless latency tracking.
- Capture now discards startup timestamps and takes a median of multiple advancing input/output clock observations. If timing is unavailable, the existing approximate path remains explicitly labeled; acoustic correction is not applied to an incompatible fallback clock.
- Before an unmeasured headphone overdub, the app offers measurement or an explicit estimated-timing override.
- Existing takes: Mix → Timing has a live ±2000 ms slider, ±5/20 ms nudges, playback and reset. Both audio and video follow the offset. Keep one reference take and align the others by ear. Existing source PCM and saved trims are not changed, and new calibration never blindly shifts old takes.

Validation: host tests detect synthetic residual delays from −100 to +500 ms with added noise, reject silence/variable delay, reject timestamp warmup/outliers, verify correction direction, and exercise live positive/negative offsets. The Android build and existing audio/transport tests pass. No physical Xiaomi/AirPods calibration or audible three-take test has been run here; device confirmation is still required. The user's screenshot alone cannot establish each take's actual offset.

# Jammi 0.6.0 — audio, live mix and session video

## Changes in this build
- Streaming DSP replaces sparse fixed-tap room/hall echoes with eight damped feedback combs and four all-pass diffusion stages. Wet amount and preset switches are smoothed. This remains mono audio.
- 6 dB fixed mix headroom and a peak gain envelope protect summing; the monitor click is quieter and reserves additional headroom. Originals are never normalized or overwritten. Existing microphone distortion cannot be repaired by lowering the mix.
- Disable AGC, noise suppression and echo cancellation when device effects expose control. Request unprocessed phone-mic capture as before. Near-full-scale input samples trigger an overload warning. This is detection, not hardware gain control; Xiaomi processing still needs device testing.
- Live mixer reads gains/mutes per audio block/sample with smoothing, without regenerating the whole mix or restarting transport. Effects and wet amount update while playing. Mix can be opened during playback; destructive take editing remains locked.
- Previous video layers play silently in the lower camera area while overdubbing, following the AudioTrack presentation timeline. Watch opens all video layers together. Some phones may limit simultaneous video decoders; failed previews report an error.
- Save → All takes together · MP4 renders a 720×1280, 24 fps portrait composition and includes the finished session mix. Individual dry exports remain available. The composition uses separate fitted panels, not background removal or a seamless shared stage. Export is offline and may be slow with long sessions/many layers; keep the app open.
- Video export uses writable YUV420 codec input planes, including their row/pixel strides, then muxes AAC audio. Missing codec support reports an error rather than claiming success.

## Validation and remaining device checks
Build, signature, audio mixing/WAV, metronome, transport boundary, reverb stability/decay, overload, and live gain/mute smoothing tests pass on the host JVM. Android sources compile against API 35. No physical Xiaomi/AirPods test or Android video export round-trip has been run for this build. Verify orientation, multi-decoder playback, real-time mixing responsiveness and exported video/audio sync on the phone. Legacy take offsets remain unchanged; previous incorrectly timed takes still need manual alignment.

# Jammi 0.5.1 — native Android recording studio

English interface; Android 12+; native Java/Camera2 UI, no WebView or network permission.

## Metronome in 0.5.1
- Click off / BPM button beside the session timer opens a bottom sheet.
- 40–240 BPM, tap tempo, ±1 BPM, 2/3/4/6 quarter-note beats per bar, accented first beat, and independent level.
- Optional audible one-bar count-in; when off, the existing 3/5/10-second positioning timer is used.
- Start metronome for practice (up to three minutes), then stop with the playback button.
- Clicks are generated from sample positions and mixed only into monitoring/playback blocks. They never enter the offline mix or WAV/MP4 export methods.
- During overdubbing, click and backing are generated on the same AudioTrack; click continues beyond the end of earlier takes, up to the three-minute take limit.
- Recording with click requires detected headphones. Route loss to a speaker stops recording. Acoustic leakage from headphones remains possible.
- Settings are stored per project. Existing projects default to click off.
- Camera and microphone start before the count-in. One output stream contains a half-second silent warmup, the count-in, and backing starting exactly at the next downbeat. No stop/restart at the boundary.
- New take alignment maps advancing AudioRecord/AudioTrack timestamps onto TIMEBASE_MONOTONIC. Original PCM includes preroll; trimFrames metadata excludes preroll from playback/export and adjusts video lead. Legacy takes retain their previous timing.
- If route timestamps are unavailable, approximate startup timing is used with a visible warning. Bluetooth endpoint latency and clock drift over long takes still need physical testing; this is not acoustic latency calibration.

## Previous UX update
Two main screens: Sessions and the portrait recording workspace. New sessions open directly with an editable automatic name. Removed the template-only page, separate loading screen, mandatory take confirmation and Next buttons. Mix and export are bottom sheets. Take thumbnails open contextual actions and quick instrument/voice naming. Recording uses a large start/stop button and visual 3/5/10-second timer (5 seconds by default). Effects now have an amount control; existing projects retain their previous full effect amount. Original PCM is unchanged. See UX_NOTES.md for research, implemented features and explicitly unimplemented ideas.

## Prior-version audio and export (superseded above)
48 kHz / 16-bit mono PCM sources, preferred built-in microphone, connected headphones for backing playback. Per-take gain, mute and ±2000 ms timing offset. Dry / Room / Echo / Warm / Hall presets modify the mix, never the PCM source. Optional mix peak reduction prevents clipping. Device processing may still apply.

WAV exports the session mix. MP4 exports one camera take with that take's dry audio encoded as AAC; the camera video is copied and rotation metadata retained. Watch previews one selected video with the session mix. Background removal, automatic mastering and acoustic Bluetooth latency calibration are not implemented. Combined-panel video is available in 0.6.0.

## Build
Use SDK platform 35, build-tools 35.0.0, and Eclipse ECJ 3.38.0. Set absolute paths in ANDROID_PLATFORM_JAR, ANDROID_BUILD_TOOLS and ECJ_JAR, then run ./build.sh. No Gradle downloads are required.

The private bundle retains the development signing key solely for update continuity: alias androiddebugkey; store/key password android. This is not a production signing setup.

## Verification
Compilation against Android API 35, Android resource linking, DEX conversion, zip alignment, signature verification and matching the previous certificate passed. Host-JVM tests run the shipping mix/WAV methods and cover unchanged dry PCM, positive/negative timing, mute, gain, the four effect presets, source preservation, clipping protection and WAV metadata.

Physical Xiaomi/AirPods testing is still required for camera orientation, codecs, actual microphone routing and Bluetooth timing. Install as an update, without uninstalling. First check: open the existing project, create a new portrait project, capture guitar, add a voice take with headphones, review and export. Combined-panel composition is now included; seamless shared-stage composition is not.

Metronome host tests: 11,200 beat boundaries across tempos/meters, fractional-tempo drift, accents, silent gaps, zero level, saturation and export-path isolation. These do not verify physical audio routing or device latency.
