# Jammi 0.9.3 — headset recording and calibration

- Enter communication mode before discovering Bluetooth call endpoints; allow delayed discovery.
- Let Android select the corresponding Bluetooth source/output through setCommunicationDevice instead of conflicting per-stream device overrides. Phone/wired inputs remain explicitly selected.
- Wait up to 30 seconds for the actual microphone route, with cancellation and phone-fallback rejection.
- Drain startup samples and require a stable route, then stop/start AudioRecord to reset sample timestamps before saving or emitting the calibration probe. Start video after this preparation.
- Request missing Nearby devices permission at recording, level check and calibration entry points.
- Invalidate old route-v4 measurements; route-v5 uses the corrected capture epoch.
- Temporary SCO endpoint teardown no longer clears a successful measurement; media-device disconnection still invalidates it.
- Do not include timestamps after the calibration output has finished. Keep failed/silent/unstable tests uncalibrated.
- Calibration instructions now specify speaker-to-selected-microphone placement and Bluetooth call volume.

Validation: host audio/DSP/timing/route simulation tests and signed Android build. Delayed Bluetooth routing, cancellation and fresh capture epoch are simulated. No physical Xiaomi/Marley test is possible here; headset firmware may suppress acoustic test sounds even when Android audio effects are disabled. No claim that all Bluetooth devices pass acoustic calibration.

References:
https://developer.android.com/develop/connectivity/bluetooth/ble-audio/audio-manager
https://developer.android.com/reference/android/media/AudioRecord#getTimestamp(android.media.AudioTimestamp,%20int)

## 0.9.4 compatibility update

The Redmi screenshot shows an A2DP output but no Bluetooth input in the idle device inventory; 0.9.3 also reported no available communications headset during preparation. This does not prove a hardware defect. Added a bounded compatibility attempt using startBluetoothSco only when an explicitly selected classic Bluetooth A2DP device has no communication endpoint after normal discovery. Re-enumerate the communication devices, select the discovered call endpoint through the modern API, then retain actual input verification. stopBluetoothSco is paired in cleanup for success, failure and cancellation. BLE/wired/normal modern routes do not use this compatibility path.

The compatibility API is deprecated but remains in the Android SDK. Whether it activates this particular Redmi/Marley pair requires an on-device test. No synthetic call endpoint is fabricated and phone input is never accepted as a successful headset connection.

Diagnostics now include available communication endpoints, Nearby devices permission, mode and app version. Simulation covers A2DP-only inventory revealing the call endpoint after a SCO request and releasing the connection afterwards.
