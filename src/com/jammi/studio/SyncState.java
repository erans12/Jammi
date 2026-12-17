package com.jammi.studio;

import java.util.List;

/**
 * sync1 (owner-approved steps 1, 2 and 4 of docs/SYNC_INVESTIGATION_2026-12-17.md). Pure Java, JVM-tested.
 *
 * The earbuds' own delay belongs to one Bluetooth stream (OutputKeepAlive epoch): it changes by up to ~50 ms when a stream restarts
 * (D1) and keeps moving for about two minutes after a stream starts (D3, up to 14 ms/min). So for Bluetooth media outputs:
 * - a calibration is trusted only when two probes of the same stream, at least 20 s apart, agree within 1 ms ({@link #settled});
 * - a take recorded without a trusted calibration of its own stream is "timing unverified", never silently trusted ({@link #state});
 * - a trusted calibration measured later in the same stream re-times the takes of that stream by moving only their trim and video
 *   lead together ({@link #retimeDelta}, {@link #clampedDelta}); the original recordings are never touched.
 * Wired, USB and phone outputs keep their old behaviour: one measurement is enough and nothing is re-timed.
 */
final class SyncState {
    static final String READY = "Ready to record", CHECKING = "Checking synchronization", REQUIRED = "Quick calibration required", UNSTABLE = "Connection unstable";
    /** Two probes of one stream at least this far apart must agree before a Bluetooth calibration is trusted. */
    static final long SETTLE_GAP_MS = 20_000;
    /** Agreement between the two probes: 1 ms at 48 kHz. */
    static final int AGREE_FRAMES = 48;
    /** Probes per Headphone sync before it reports an unstable connection: about 3 min, longer than the ~2 min settling measured. */
    static final int MAX_PROBES = 9;

    /** One accepted acoustic probe: when it ran (ms, any monotonic clock) and the correction it measured (frames). */
    static final class Probe {
        final long atMs; final int correction;
        Probe(long atMs, int correction) { this.atMs = atMs; this.correction = correction; }
    }

    /** The trusted correction (the newest probe) once it agrees within 1 ms with an earlier probe taken at least 20 s before it; else null. */
    static Integer settled(List<Probe> probes) {
        if (probes.size() < 2) return null;
        Probe last = probes.get(probes.size() - 1);
        for (int i = probes.size() - 2; i >= 0; i--) {
            Probe p = probes.get(i);
            if (last.atMs - p.atMs >= SETTLE_GAP_MS && Math.abs(last.correction - p.correction) <= AGREE_FRAMES) return last.correction;
        }
        return null;
    }

    /** Milliseconds to wait before the next probe so that it can settle against the newest one. */
    static long waitBeforeNextMs(List<Probe> probes, long nowMs) {
        if (probes.isEmpty()) return 0;
        return Math.max(0, probes.get(probes.size() - 1).atMs + SETTLE_GAP_MS - nowMs);
    }

    /**
     * What the musician is told for a Bluetooth media output.
     * @param measured a calibration of this route exists in this app session
     * @param sameStream it was measured in the stream that is playing now
     * @param settledInStream two probes of the stream that is playing now agreed
     * @param checking a Headphone sync is running
     * @param unstable the last Headphone sync of this stream gave up because the probes never agreed
     */
    static String state(boolean measured, boolean sameStream, boolean settledInStream, boolean checking, boolean unstable) {
        if (checking) return CHECKING;
        if (measured && sameStream && settledInStream) return READY;
        if (unstable && sameStream) return UNSTABLE;
        return REQUIRED;
    }

    /** Why a calibration is not trusted, in the musician's words. */
    static String reason(boolean measured, boolean sameStream, boolean settledInStream, boolean unstable) {
        if (!measured) return "This headphone connection has not been measured yet.";
        if (!sameStream) return "Bluetooth restarted since the last Headphone sync, so its delay may have changed.";
        if (unstable) return "The earbuds kept changing their delay during the last Headphone sync. Reconnect them and measure again.";
        if (!settledInStream) return "The last Headphone sync was made before the earbuds settled.";
        return "";
    }

    /**
     * Frames to add to a take's trim when a trusted calibration {@code correction} of {@code route} arrives in {@code stream}.
     * 0 for takes of another route or stream, takes without a stream (recorded before sync1, wired outputs, or a stream that
     * restarted during the take) and takes that already use this correction.
     */
    static int retimeDelta(String takeRoute, String takeStream, int takeCorrection, String route, String stream, int correction) {
        if (takeStream == null || takeStream.isEmpty() || stream == null || !takeStream.equals(stream)) return 0;
        if (takeRoute == null || !takeRoute.equals(route)) return 0;
        return correction - takeCorrection;
    }

    /** The part of {@code delta} that keeps the trim inside the recording (0 <= trim < frames). */
    static int clampedDelta(int trim, int delta, long frames) {
        long target = Math.max(0, Math.min(Math.max(0, frames - 1), (long) trim + delta));
        return (int) (target - trim);
    }

    /** The take's video lead moves with its trim: VideoTimeline.leadMs = (audioZero - firstVideo) + trim / 48 ms. */
    static long leadAfter(long leadMs, int appliedDelta) {
        return leadMs + Math.round(appliedDelta / 48.0);
    }
}
