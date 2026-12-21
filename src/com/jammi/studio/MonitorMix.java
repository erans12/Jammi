package com.jammi.studio;

/**
 * Headphone mix while recording or playing: previous takes, click and an overall level are independent,
 * then one true-peak limiter protects the ears and the converter. The limiter's fixed latency is
 * compensated by the caller rendering backing and click {@link #LATENCY} frames ahead, so timing is unchanged.
 */
final class MonitorMix {
    static final int LATENCY = TruePeakLimiter.LATENCY;
    /**
     * ClickTrack peaks at about 23,500 at full volume. The click is set by loudness, not by peak: a 20 ms click at a take's
     * peak level sounds far quieter than the take. 0.5 (until the sprint phone test, 2026-12-17) gave the default 80 % click
     * -31.6 LUFS at 77 BPM against -18 LUFS guitar takes: the owner heard it only at full phone volume, with the previous take
     * too loud. With the fuller ClickTrack decay, 0.9 puts the default click at -5.7 dBFS peak and -24.3 LUFS,
     * 7.3 dB louder (tests/test_click_level.py).
     */
    static final float CLICK_SCALE = 0.9f;

    /** Same loudness target as the export master (Mastering). */
    static final double TARGET_LUFS = -14;

    volatile float backing = 1, click = .8f, master = 1;
    /**
     * Gain staging of the summed previous takes before the limiter (0.10.1). The export lowers the summed mix to
     * -14 LUFS before its limiter; monitoring fed the raw sum (several takes at -5.5 dBFS peak) straight into the
     * limiter, which then reduced gain continuously and distorted the headphone mix while overdubbing. Never above 1:
     * monitoring is only lowered to the export's level, never boosted.
     */
    volatile float backingTrim = 1;
    private final TruePeakLimiter limiter = new TruePeakLimiter(-1.0, 80);

    static float clampLevel(float v) {
        return Float.isFinite(v) ? Math.max(0, Math.min(1.5f, v)) : 1;
    }

    /** @param clickSample raw ClickTrack sample at volume 1, already {@link #LATENCY} frames ahead. */
    void mix(float left, float right, float clickSample) {
        float c = clickSample * CLICK_SCALE * clampLevel(click);
        float b = clampLevel(backing), m = clampLevel(master);
        float t = backingTrim;
        limiter.process((left * b * t + c) * m, (right * b * t + c) * m);
    }

    short left() { return clip(limiter.left); }

    short right() { return clip(limiter.right); }

    short mono() { return clip((limiter.left + limiter.right) * .5f); }

    float gain() { return limiter.gain; }

    /** Lowest limiter gain since this mix started (1 = never limited). */
    float limiterMinGain() { return limiter.minGain; }

    /**
     * Backing trim from the takes' measured loudness and mixer gains: uncorrelated takes add in power, so the mix
     * loudness is estimated as 10*log10(sum 10^(L/10)). Unknown loudness counts as -14 LUFS (conservative).
     */
    static float backingTrim(LiveMixer.Source[] tracks) {
        double mix = mixLufs(tracks);
        if (Double.isNaN(mix)) return 1;
        return (float) Math.min(1, Math.pow(10, (TARGET_LUFS - mix) / 20));
    }

    /** Estimated loudness of the summed takes (power sum of measured take loudness and mixer gains), NaN without audible takes. */
    static double mixLufs(LiveMixer.Source[] tracks) {
        double power = 0;
        for (LiveMixer.Source t : tracks) {
            float g = LiveMixer.targetGain(t);
            if (g <= 0 || t.muted()) continue;
            double l = Double.isFinite(t.loudnessLufs()) ? t.loudnessLufs() : TARGET_LUFS;
            power += Math.pow(10, (l + 20 * Math.log10(g)) / 10);
        }
        return power <= 0 ? Double.NaN : 10 * Math.log10(power);
    }

    /** Highest sample of the whole mix a Review/Play gain may lift to: 1 dB under the limiter's -1 dBTP (inter-sample margin). */
    static final double PLAYBACK_PEAK_DBFS = -2.0;
    static final double MAX_PLAYBACK_BOOST_DB = 12;

    /**
     * audio1: Review and Play (not while recording). One gain for the whole mix, never per take, so the balance between layers
     * is unchanged: up toward the export's loudness, but only as far as the measured mix peak stays at
     * {@link #PLAYBACK_PEAK_DBFS}, so the limiter is not engaged. MIC takes (2026-12-21) are about 5 dB below the clipped
     * UNPROCESSED takes, and Review played them 6.4 dB under the export. Without a measured peak, or when the mix is already
     * at or above the target, this is {@link #backingTrim} (lower only), the behaviour before audio1.
     */
    static float playbackTrim(LiveMixer.Source[] tracks, double mixPeakDbfs) {
        float down = backingTrim(tracks);
        double mix = mixLufs(tracks);
        if (down < 1 || Double.isNaN(mix) || !Double.isFinite(mixPeakDbfs)) return down;
        double boost = Math.max(0, Math.min(MAX_PLAYBACK_BOOST_DB, Math.min(TARGET_LUFS - mix, PLAYBACK_PEAK_DBFS - mixPeakDbfs)));
        return (float) Math.pow(10, boost / 20);
    }

    private static short clip(float v) {
        return (short) Math.max(-32767, Math.min(32767, Math.round(v)));
    }
}
