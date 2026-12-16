package com.jammi.studio;

import java.util.Locale;

/**
 * Sprint P1, recording quality (pure Java, JVM-tested). Picks the camera stream for 720p, 1080p or 4K from the sizes the
 * camera really offers for video, and never pretends: 4K is chosen only when this camera streams a 3840x2160-class
 * size at 30 fps AND the device's H.264 encoder accepts it at 30 fps; otherwise the take is recorded at 1080p and the
 * reason is reported. 1080p keeps the exact choice of 0.9-0.11 (largest ~16:9 size up to 1920x1080).
 */
final class CaptureSize {
    private CaptureSize() {}

    static final String[] QUALITIES = {"720p", "1080p", "4K"};
    /** Longest frame duration that still sustains 30 fps (33.3 ms plus rounding). */
    static final long FRAME_30FPS_NS = 33_400_000L;

    /** Short side in pixels of a quality name (sensor frames are landscape; the take is portrait). */
    static int shortSide(String quality) {
        if ("4K".equals(quality)) return 2160;
        if ("720p".equals(quality)) return 720;
        return 1080;
    }

    static boolean sixteenByNine(int w, int h) {
        int longer = Math.max(w, h), shorter = Math.min(w, h);
        return Math.abs(longer * 9 - shorter * 16) <= longer / 20;
    }

    /**
     * Largest ~16:9 size with short side up to {@code maxShort} (and long side up to 16/9 of it).
     * @param sizes camera video sizes as {width, height, minFrameDurationNs}; a duration of 0 means unknown.
     * @param need30 when true, only sizes whose minimum frame duration allows 30 fps.
     * @return {width, height} or null.
     */
    static int[] largest(int[][] sizes, int maxShort, boolean need30) {
        int maxLong = maxShort * 16 / 9;
        int[] best = null;
        for (int[] z : sizes) {
            int longer = Math.max(z[0], z[1]), shorter = Math.min(z[0], z[1]);
            if (longer > maxLong || shorter > maxShort) continue;
            if (!sixteenByNine(z[0], z[1])) continue;
            if (need30 && z[2] > FRAME_30FPS_NS) continue;
            if (best == null || (long) z[0] * z[1] > (long) best[0] * best[1]) best = new int[]{z[0], z[1]};
        }
        return best;
    }

    /** True when this camera can record genuine 4K (a 2160-line 16:9 stream at 30 fps) and the encoder accepts it. */
    static boolean genuine4k(int[][] sizes, boolean encoder4k30) {
        int[] z = largest(sizes, 2160, true);
        return encoder4k30 && z != null && Math.min(z[0], z[1]) >= 2160;
    }

    /** Why 4K is not offered for this camera, in words for the owner; null when it is. */
    static String why4kMissing(int[][] sizes, boolean encoder4k30) {
        int[] any = largest(sizes, 2160, false), at30 = largest(sizes, 2160, true);
        if (any == null || Math.min(any[0], any[1]) < 2160)
            return "this camera offers video up to " + (any == null ? "?" : any[0] + "x" + any[1]) + ", no 3840x2160 stream";
        if (at30 == null || Math.min(at30[0], at30[1]) < 2160) return "this camera streams 4K below 30 fps only";
        if (!encoder4k30) return "the video encoder does not accept 3840x2160 at 30 fps";
        return null;
    }

    /** The decision for one camera: the stream size, whether it is the quality asked for, and why not. */
    static final class Choice {
        final String wanted;
        final int width, height;
        final boolean genuine;
        final String note;

        Choice(String wanted, int width, int height, boolean genuine, String note) {
            this.wanted = wanted; this.width = width; this.height = height; this.genuine = genuine; this.note = note;
        }

        String quality() { return Math.min(width, height) >= 2160 ? "4K" : Math.min(width, height) >= 1080 ? "1080p" : Math.min(width, height) >= 720 ? "720p" : "low"; }

        public String toString() { return String.format(Locale.US, "%s asked, %dx%d (%s)%s", wanted, width, height, quality(), note == null ? "" : " · " + note); }
    }

    /**
     * Chooses the camera stream for {@code wanted}. 1080p (and any unknown name) behaves exactly as before: largest ~16:9
     * size up to 1920x1080, else 1280x720, else the first size. 4K falls back to that 1080p choice when not genuine.
     */
    static Choice choose(int[][] sizes, String wanted, boolean encoder4k30) {
        if ("4K".equals(wanted)) {
            String missing = why4kMissing(sizes, encoder4k30);
            if (missing == null) { int[] z = largest(sizes, 2160, true); return new Choice(wanted, z[0], z[1], true, null); }
            Choice fallback = choose(sizes, "1080p", encoder4k30);
            return new Choice(wanted, fallback.width, fallback.height, false, "4K not available: " + missing + "; recording " + fallback.quality());
        }
        int[] z = largest(sizes, "720p".equals(wanted) ? 720 : 1080, false);
        if (z == null) for (int[] s : sizes) if (s[0] == 1280 && s[1] == 720) z = new int[]{1280, 720};
        if (z == null && sizes.length > 0) z = new int[]{sizes[0][0], sizes[0][1]};
        if (z == null) z = new int[]{1280, 720};
        boolean genuine = Math.min(z[0], z[1]) >= shortSide("720p".equals(wanted) ? "720p" : "1080p");
        return new Choice("720p".equals(wanted) ? "720p" : "1080p".equals(wanted) ? "1080p" : wanted, z[0], z[1], genuine, genuine ? null : "largest video size of this camera");
    }

    /** Preview stream for a 4K recording: the largest 16:9 preview size up to 1920x1080 (the guaranteed PREVIEW + RECORD pair). */
    static int[] previewFor(Choice c, int[][] previewSizes) {
        if (Math.min(c.width, c.height) <= 1080) return new int[]{c.width, c.height};
        int[] z = largest(previewSizes, 1080, false);
        return z == null ? new int[]{1920, 1080} : z;
    }
}
