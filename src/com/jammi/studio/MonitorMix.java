package com.jammi.studio;

/**
 * Headphone mix while recording or playing: previous takes, click and an overall level are independent,
 * then one true-peak limiter protects the ears and the converter. The limiter's fixed latency is
 * compensated by the caller rendering backing and click {@link #LATENCY} frames ahead, so timing is unchanged.
 */
final class MonitorMix {
    static final int LATENCY = TruePeakLimiter.LATENCY;
    /** ClickTrack peaks at 23,560 at full volume; this puts the default 80 % click near -11 dBFS, a typical take level. */
    static final float CLICK_SCALE = 0.5f;

    volatile float backing = 1, click = .8f, master = 1;
    private final TruePeakLimiter limiter = new TruePeakLimiter(-1.0, 80);

    static float clampLevel(float v) {
        return Float.isFinite(v) ? Math.max(0, Math.min(1.5f, v)) : 1;
    }

    /** @param clickSample raw ClickTrack sample at volume 1, already {@link #LATENCY} frames ahead. */
    void mix(float left, float right, float clickSample) {
        float c = clickSample * CLICK_SCALE * clampLevel(click);
        float b = clampLevel(backing), m = clampLevel(master);
        limiter.process((left * b + c) * m, (right * b + c) * m);
    }

    short left() { return clip(limiter.left); }

    short right() { return clip(limiter.right); }

    short mono() { return clip((limiter.left + limiter.right) * .5f); }

    float gain() { return limiter.gain; }

    private static short clip(float v) {
        return (short) Math.max(-32767, Math.min(32767, Math.round(v)));
    }
}
