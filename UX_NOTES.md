# Jammi — current product notes (0.9.0)

Goal: a musician records portrait performances from a fixed camera and builds an ensemble in one scene, with minimal interaction while holding an instrument.

Implemented: Sessions → Record; icon transport; global phone/headset microphone choice; explicit headphone selection when ambiguous; selected-route acoustic calibration and connection-lifetime validity; short input level check; recording meter; disk-backed original PCM and recovery journals; atomic session metadata; non-destructive alternate takes; fixed playback control in mixer/channel sheets; compact channel levels with on-demand pan/reverb; 2–5 fixed scene positions; prior performances visible for placement; combined video/stereo audio export with cancellation and internal track validation.

UX constraints: English UI, portrait only, no artificial loading steps. Keep a caption on unfamiliar tools. Preserve performances before asking the musician to retry. Only remind about calibration when a click or backing will be monitored. File copying and WAV rendering run outside the UI thread.

Do not promise: automatic person segmentation, overlapping performers without clipping, phase-accurate sync on an untested phone, or faster-than-real-time export. Static masks are still static masks. New five-position layouts may hit decoder limits on some phones. Calibration is conservative and needs rechecking after app restart/connection removal; it is not a guarantee of future timing.

Required device acceptance: Xiaomi + Marley, phone mic and headset mic, plus wired comparison. Record 2/4/5 layers, repeat a take and restore it; disconnect mid-take and recover after restart; compare start/middle/end transients and final exported video; measure export duration and verify all tracks. Test TalkBack, enlarged font and one-handed use. These checks have not been performed here.
