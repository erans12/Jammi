package com.jammi.studio;

import java.util.Locale;

/**
 * What one export produces: frame size, duration limit and watermark, decided from the user's choice and the
 * entitlement tier (pure Java, JVM-tested). No billing exists: the tier is a local setting. DEVELOPER is an
 * explicitly labelled test mode that unlocks every quality. Prices are not part of the app until the owner sets them.
 * Exports never change the project or its recordings (non-destructive), so switching tiers cannot damage a project.
 */
final class ExportPlan {
    enum Tier {
        FREE("Free"), PREMIUM("Premium"), DEVELOPER("Developer test mode");
        final String label;
        Tier(String label) { this.label = label; }
        static Tier parse(String s) { for (Tier t : values()) if (t.name().equals(s)) return t; return DEVELOPER; }
    }

    static final String[] PRESETS = {"480p", "720p", "1080p", "4K"};
    static final long FREE_MAX_MS = 30_000;

    final String preset;
    final int width, height;
    final long maxMs;
    final boolean watermark;
    final Tier tier;
    /** Why the requested preset was replaced, or empty. */
    final String note;

    private ExportPlan(String preset, Tier tier, boolean limited, String note) {
        int[] s = size(preset);
        this.preset = preset;
        this.width = s[0];
        this.height = s[1];
        this.tier = tier;
        this.maxMs = limited ? FREE_MAX_MS : Long.MAX_VALUE;
        this.watermark = limited;
        this.note = note;
    }

    /** The 0.9.x export: 1080x1920, full length, no watermark (also used by the QA shims and older call sites). */
    static ExportPlan full() { return new ExportPlan("1080p", Tier.DEVELOPER, false, ""); }

    static int[] size(String preset) {
        switch (preset) {
            case "480p": return new int[]{480, 854};
            case "720p": return new int[]{720, 1280};
            case "4K": return new int[]{2160, 3840};
            default: return new int[]{1080, 1920};
        }
    }

    static boolean allowed(Tier tier, String preset) { return tier != Tier.FREE || "480p".equals(preset); }

    /**
     * @param sourceHeight tallest recorded take (portrait pixels); 4K is offered only for 4K recordings, so export never
     *                     upscales. @param encoderMax largest portrait height the device's H.264 encoder accepts.
     */
    static boolean available(String preset, int sourceHeight, int encoderMax) {
        int h = size(preset)[1];
        if (h > encoderMax) return false;
        return !"4K".equals(preset) || sourceHeight >= 3840;
    }

    static ExportPlan choose(Tier tier, String wanted, int sourceHeight, int encoderMax) {
        String p = wanted == null ? "1080p" : wanted;
        String note = "";
        if (!allowed(tier, p)) { note = p + " needs Premium; exporting 480p"; p = "480p"; }
        if (!available(p, sourceHeight, encoderMax)) {
            String from = p;
            p = "1080p";
            for (int i = PRESETS.length - 1; i >= 0; i--) if (size(PRESETS[i])[1] <= size(from)[1] && available(PRESETS[i], sourceHeight, encoderMax) && allowed(tier, PRESETS[i])) { p = PRESETS[i]; break; }
            note = from + " is not available on this device or recording; exporting " + p;
        }
        return new ExportPlan(p, tier, tier == Tier.FREE, note);
    }

    /** Session length after the Free limit. */
    long lengthMs(long sessionMs) { return Math.min(sessionMs, maxMs); }

    /** Expected file size: video target + 320 kbit/s AAC over the exported length. */
    long estimateBytes(long sessionMs) { return (VideoSpec.bitrate(width, height) + 320_000L) * lengthMs(sessionMs) / 8000; }

    static String megabytes(long bytes) { return String.format(Locale.US, bytes >= 100_000_000 ? "%.0f MB" : "%.1f MB", bytes / 1e6); }

    /** Watermark placement in a W x H frame, top-left origin {x, y, w, h}: bottom-right, 22 % of the width. */
    static int[] watermarkRect(int W, int H) {
        int w = Math.round(W * .22f), h = Math.round(w * .32f), margin = Math.round(W * .035f);
        return new int[]{W - w - margin, H - h - margin, w, h};
    }

    @Override public String toString() {
        return preset + " " + width + "x" + height + (maxMs == Long.MAX_VALUE ? "" : ", max " + maxMs / 1000 + " s") + (watermark ? ", watermark" : "") + " (" + tier.label + ")" + (note.isEmpty() ? "" : "; " + note);
    }
}
