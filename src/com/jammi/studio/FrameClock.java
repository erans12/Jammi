package com.jammi.studio;

/**
 * Converts camera-encoder presentation timestamps to the System.nanoTime() (CLOCK_MONOTONIC) base used for
 * audio. Camera2 documents that MediaCodec/MediaRecorder surfaces receive MONOTONIC timestamps by default,
 * even when SENSOR_INFO_TIMESTAMP_SOURCE is REALTIME (boot time). 0.9.7 and earlier trusted the sensor source
 * and shifted encoder frames by the boot/monotonic offset; on a phone that had ever slept every frame then
 * looked older than the take start, all frames were dropped and the take was saved without video.
 *
 * Here the base is decided from the first frame itself: a frame is at most a few seconds old, so whichever
 * interpretation lands closest to "now" is the real one. The decision is then locked for the whole take.
 */
final class FrameClock {
    enum Base { UNKNOWN, MONOTONIC, BOOTTIME }

    private Base base = Base.UNKNOWN;
    private long bootOffset; // boottime - monotonic, measured when the base was decided

    Base base() { return base; }

    /** @return the frame time in the monotonic base. */
    long toMonotonic(long frameNs, long nowMonotonic, long nowBoot) {
        if (base == Base.UNKNOWN) {
            long offset = nowBoot - nowMonotonic;
            long asMonotonic = Math.abs(nowMonotonic - frameNs);
            long asBoot = Math.abs(nowMonotonic - (frameNs - offset));
            // When boot and monotonic differ by less than 50 ms they are indistinguishable and equivalent.
            base = asMonotonic <= asBoot || Math.abs(offset) < 50_000_000L ? Base.MONOTONIC : Base.BOOTTIME;
            bootOffset = offset;
        }
        return base == Base.BOOTTIME ? frameNs - bootOffset : frameNs;
    }

    /** The predicate 0.9.7 used, kept only so the regression test can demonstrate the failure. */
    static boolean legacyAccepts(long encoderFrameNs, boolean sensorRealtime, long nowMonotonic, long nowBoot, long requestedNs) {
        long clockOffset = nowMonotonic - nowBoot;
        long frameNs = encoderFrameNs + (sensorRealtime ? clockOffset : 0);
        return !sensorRealtime || frameNs >= requestedNs;
    }
}
