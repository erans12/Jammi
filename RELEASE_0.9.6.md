# Jammi 0.9.6 — stability patch (preview, previous-take video, microphone route)

Small, targeted changes only; no engine rewrite.

- Camera preview no longer stays black after Keep / Retake / Watch: the camera reopens automatically (up to 4 retries) when Android has not yet released it; tap the picture to retry manually; reopening is delayed 250 ms after a take is saved. Camera is also reopened when playback finishes while the review window is closed.
- Watch (combined preview) releases the live camera and its encoder first, freeing hardware codecs so all takes can decode.
- Previous-take video: visuals are reused when recording starts (no teardown/re-prepare of every player at the record moment); they are rebuilt only for a retake. A stuck seek is released after 700 ms instead of freezing that take forever.
- Microphone: the phone-mic route accepts any built-in microphone as the actual routed device (many phones report a different internal mic id); a null/transient routed device no longer aborts recording (10 consecutive real mismatches are required). Headset route verification is unchanged and still never falls back to the phone.
- Level check uses the same unprocessed source as real recording, so its meter matches recorded levels.
- Version 0.9.6 (versionCode 21); same signing key, installs over 0.9.5.

Verified here: syntax parse of all sources; all 13 host regression scripts pass (run with a javac shim in place of ECJ). Not verified: Android compile, any on-device behaviour. Build with ./build.sh and test on the phone.
