package com.jammi.studio;

import java.util.Arrays;
import java.util.Locale;

/**
 * Pure-Java video decisions and measurements (JVM-tested): target bitrates per resolution, and what a recorded or
 * exported file really contains (average bitrate, frame rate, dropped frames from presentation-time gaps).
 */
final class VideoSpec {
    private VideoSpec() {}

    /** H.264 target bitrate (bit/s) for a frame size at 30 fps: 4K 45, 1080p 16, 720p 8, 480p 4 Mbit/s. */
    static int bitrate(int w, int h) {
        long px = (long) w * h;
        if (px >= 3840L * 2160 * 9 / 10) return 45_000_000;
        if (px >= 1920L * 1080 * 9 / 10) return 16_000_000;
        if (px >= 1280L * 720 * 9 / 10) return 8_000_000;
        return 4_000_000;
    }

    /** Measured facts about a video track. */
    static final class Stats {
        int frames, dropped;
        double fps, mbps, maxGapMs, medianGapMs;
        long durationUs, bytes;

        @Override public String toString() {
            return String.format(Locale.US, "%.2f Mbit/s, %.2f fps, %d frames, %d dropped (largest gap %.0f ms, typical %.1f ms)", mbps, fps, frames, dropped, maxGapMs, medianGapMs);
        }
    }

    /**
     * @param ptsUs presentation times of every video sample (any order)
     * @param bytes total size of the video samples
     * A frame counts as dropped for every whole typical interval missing inside a gap longer than 1.5 intervals.
     */
    static Stats measure(long[] ptsUs, int count, long bytes) {
        Stats s = new Stats();
        s.frames = count;
        s.bytes = bytes;
        if (count < 2) return s;
        long[] p = Arrays.copyOf(ptsUs, count);
        Arrays.sort(p);
        long[] gaps = new long[count - 1];
        for (int i = 1; i < count; i++) gaps[i - 1] = p[i] - p[i - 1];
        long[] sorted = gaps.clone();
        Arrays.sort(sorted);
        double median = sorted[sorted.length / 2];
        s.medianGapMs = median / 1000.0;
        s.maxGapMs = sorted[sorted.length - 1] / 1000.0;
        if (median > 0) for (long g : gaps) if (g > 1.5 * median) s.dropped += (int) Math.round(g / median) - 1;
        s.durationUs = p[count - 1] - p[0] + (long) median;
        if (s.durationUs > 0) {
            s.fps = count * 1e6 / s.durationUs;
            s.mbps = bytes * 8.0 / s.durationUs;
        }
        return s;
    }
}
