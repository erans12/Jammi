# Jammi 0.9.5 — recording, scene and retakes

- CaptureEncoder records camera surface frames with MediaCodec, writes a keyframe-started MP4 with normalized presentation times, and retains the first encoded frame's camera timestamp. On cameras with REALTIME timestamp source it maps elapsed realtime to the audio monotonic clock. UNKNOWN sources use encoder receipt time and still need device verification.
- The first audio take now samples AudioRecord timestamps rather than relying only on API invocation time. Existing recordings retain their original timing metadata; this update does not repair old takes automatically.
- Preview seeks are serialized and use a 180 ms tolerance rather than repeatedly seeking at 50 ms. This reduces seek churn; preview remains approximate rather than frame-locked.
- Retake is offered immediately after saving a take. Original performances remain in History and are excluded from backing while replacing.
- Shared-scene exports use feathering and conservative background color matching by default. TextureView preview has a soft overlap mask. Camera video/optical stabilization is disabled; AE/AWB lock during recording when supported. Cameras supporting both manual sensor and manual post-processing reuse the first take's exposure and color settings per project/camera. Start a new project when lighting changes.
- Phone microphone is the initial choice after this update; it can still be changed in Settings. Source audio remains 48 kHz 16-bit PCM, unprocessed where the phone supports it, with software AGC/noise suppression/echo cancellation disabled where possible. This is not a 24-bit recording upgrade or a guarantee against hardware input clipping.
- MP4 AAC audio target increases from 192 to 320 kb/s. WAV remains uncompressed. Calibration chirps are raised from peak 6500 to 18000 (approximately +8.8 dB); keep earbuds out of ears during calibration.

## Validation
13 host-side regression scripts cover DSP, stereo, original preservation, timing arithmetic, calibration detection, route simulation, recovery and versions. Android compilation and APK signing verified. No physical Android camera/Bluetooth hardware was available: actual first-frame timestamps, preview mask rendering, cross-take camera settings, latency, and encoder lifecycle must be checked on device.

## Device acceptance
Install as an update without deleting app data. Select Phone, use the same listening headphones, and calibrate their delay if requested. Record two short takes against a click, review start and end, export and compare. Verify Retake preserves the previous version; check reopening a project, pause/resume, repeated recording, camera switch and cancelling export. Hardware signal processing and Bluetooth latency can remain device dependent. Feathering cannot reconstruct subjects crossing the seam or correct camera movement.
