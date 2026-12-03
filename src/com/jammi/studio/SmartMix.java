package com.jammi.studio;

/**
 * Jammi Smart Mix: a non-destructive per-take chain computed from what Jammi knows about each take, applied
 * inside {@link LiveMixer} so the combined preview, overdub monitoring and the export sound the same.
 *
 *  - Position: gentle pan from the take's place in the picture (at most +-30 %).
 *  - Balance: static gain toward the median loudness of all takes (at most +-6 dB).
 *  - Clean-up: 2nd-order 70 Hz high-pass (rumble, DC), and only when hiss is within 40 dB of the music a soft downward expander
 *    (1:1.6, at most 6 dB, slow release) that lowers hiss between phrases without gating.
 *  - Control: a light 1.6:1 soft-knee compressor that only touches peaks well above the take's own level.
 *  - Space: a small shared room send.
 * Every stage is static gain or slow and smooth; no spectral processing, so no metallic artefacts.
 */
final class SmartMix {
    static final float MAX_PAN = 0.3f, ROOM_SEND = 0.12f;
    static final double MAX_BALANCE_DB = 6, MIN_SNR_DB = 40, MAX_EXPANSION_DB = 6;

    /** Pan from the slot centre in screen coordinates (-1 left .. 1 right), scaled to +-MAX_PAN. */
    static float pan(float[] cuts, int slot, boolean shared, int slots) {
        if (!shared || cuts == null || cuts.length < 2) {
            if (slots <= 1) return 0;
            float c = (slot + .5f) / slots;
            return (c - .5f) * 2 * MAX_PAN;
        }
        int s = Math.max(0, Math.min(cuts.length - 2, slot));
        float centre = (cuts[s] + cuts[s + 1]) / 2;
        return (centre - .5f) * 2 * MAX_PAN;
    }

    /** K-weighted, gated loudness of a mono take (LUFS as if played on both speakers); -inf when silent. */
    static double loudness(Pcm pcm) {
        Loudness.Biquad k1 = new Loudness.Biquad(1.53512485958697, -2.69169618940638, 1.19839281085285, -1.69065929318241, 0.73248077421585);
        Loudness.Biquad k2 = new Loudness.Biquad(1.0, -2.0, 1.0, -1.99004745483398, 0.99007225036621);
        java.util.ArrayList<Double> blocks = new java.util.ArrayList<>();
        double[] hop = new double[4];
        double acc = 0;
        int fill = 0, hops = 0, n = pcm.length();
        for (int i = 0; i < n; i++) {
            double v = k2.run(k1.run(pcm.get(i) / 32768.0));
            acc += 2 * v * v;
            if (++fill == 4800) {
                hop[hops % 4] = acc / 4800;
                hops++;
                acc = 0;
                fill = 0;
                if (hops >= 4) blocks.add((hop[0] + hop[1] + hop[2] + hop[3]) / 4);
            }
        }
        double s = 0;
        int c = 0;
        for (double b : blocks) if (lufs(b) > -70) { s += b; c++; }
        if (c == 0) return Double.NEGATIVE_INFINITY;
        double gate = lufs(s / c) - 10;
        s = 0;
        c = 0;
        for (double b : blocks) if (lufs(b) > -70 && lufs(b) > gate) { s += b; c++; }
        return c == 0 ? Double.NEGATIVE_INFINITY : lufs(s / c);
    }

    /** Level statistics of a finished take (dBFS): peak, clipped samples and noise floor (10th percentile of 100 ms RMS). */
    static double[] levels(Pcm pcm) {
        int n = pcm.length(), win = 4800, clipped = 0, peak = 0;
        java.util.ArrayList<Double> rms = new java.util.ArrayList<>();
        double acc = 0;
        for (int i = 0; i < n; i++) {
            int v = Math.abs(pcm.get(i));
            if (v > peak) peak = v;
            if (v >= 32700) clipped++;
            acc += (double) v * v;
            if ((i + 1) % win == 0) { rms.add(Math.sqrt(acc / win)); acc = 0; }
        }
        double floor = -120;
        if (!rms.isEmpty()) {
            java.util.Collections.sort(rms);
            floor = 20 * Math.log10(Math.max(1e-9, rms.get(rms.size() / 10) / 32768));
        }
        return new double[]{20 * Math.log10(Math.max(1, peak) / 32768.0), clipped, floor};
    }

    static double lufs(double z) { return -0.691 + 10 * Math.log10(Math.max(1e-30, z)); }

    /** Balance gains (dB) toward the median loudness of the given takes; NaN/-inf entries get 0. */
    static double[] balance(double[] loudness) {
        java.util.ArrayList<Double> valid = new java.util.ArrayList<>();
        for (double l : loudness) if (Double.isFinite(l)) valid.add(l);
        double[] out = new double[loudness.length];
        if (valid.size() < 2) return out;
        java.util.Collections.sort(valid);
        int m = valid.size();
        double median = m % 2 == 1 ? valid.get(m / 2) : (valid.get(m / 2 - 1) + valid.get(m / 2)) / 2;
        for (int i = 0; i < loudness.length; i++)
            if (Double.isFinite(loudness[i])) out[i] = Math.max(-MAX_BALANCE_DB, Math.min(MAX_BALANCE_DB, median - loudness[i]));
        return out;
    }

    /** Per-track processing chain. */
    static final class Chain {
        private final double b0, b1, b2, a1, a2; // 70 Hz Butterworth high-pass
        private double z1, z2;
        private final boolean expand;
        private final float expandBelow, compressAbove; // linear RMS thresholds (16-bit units)
        private final float detect = (float) (1 - Math.exp(-1 / (0.020 * 48000)));
        private final float attack = (float) (1 - Math.exp(-1 / (0.008 * 48000)));
        private final float release = (float) (1 - Math.exp(-1 / (0.200 * 48000)));
        private float meanSquare, reductionDb;
        float lastReductionDb;

        /**
         * @param loudnessLufs take loudness (sets the compressor threshold relative to the take)
         * @param noiseFloorDb take noise floor in dBFS (10th percentile of 100 ms RMS); NaN when unknown
         */
        Chain(double loudnessLufs, double noiseFloorDb) {
            double w = Math.tan(Math.PI * 70 / 48000), q = Math.sqrt(0.5), norm = 1 / (1 + w / q + w * w);
            b0 = norm; b1 = -2 * norm; b2 = norm;
            a1 = 2 * (w * w - 1) * norm; a2 = (1 - w / q + w * w) * norm;
            double level = Double.isFinite(loudnessLufs) ? loudnessLufs : -23;
            // Noise matters relative to the music (mastering raises both): expand only when hiss is within 40 dB.
            expand = Double.isFinite(noiseFloorDb) && noiseFloorDb > -85 && level - noiseFloorDb < MIN_SNR_DB
                    && level - noiseFloorDb > 15; // a floor within 15 dB of the music is music without pauses, not noise
            expandBelow = (float) (32768 * Math.pow(10, (Double.isFinite(noiseFloorDb) ? noiseFloorDb : -90) / 20 + 8 / 20.0));
            compressAbove = (float) (32768 * Math.pow(10, (level + 9) / 20));
        }

        boolean expanding() { return expand; }

        float process(float x) {
            double y = b0 * x + z1;
            z1 = b1 * x - a1 * y + z2;
            z2 = b2 * x - a2 * y;
            if (Math.abs(z1) < 1e-15) z1 = 0;
            if (Math.abs(z2) < 1e-15) z2 = 0;
            float v = (float) y;
            meanSquare += detect * (v * v - meanSquare);
            if (meanSquare < 1e-12f) meanSquare = 0;
            float rms = (float) Math.sqrt(meanSquare);
            float target = 0;
            if (expand && rms < expandBelow) {
                double under = 20 * Math.log10(expandBelow / Math.max(1e-3f, rms));
                target = (float) Math.min(MAX_EXPANSION_DB, under * 0.6); // 1:1.6 below threshold, capped
            } else if (rms > compressAbove) {
                double over = 20 * Math.log10(rms / compressAbove);
                target = (float) (over * (1 - 1 / 1.6)); // 1.6:1 on peaks only
            }
            reductionDb += (target - reductionDb) * (target > reductionDb ? attack : release);
            if (Math.abs(reductionDb) < 1e-6f) reductionDb = 0;
            lastReductionDb = reductionDb;
            return reductionDb == 0 ? v : v * (float) Math.exp(-reductionDb * 0.11512925);
        }
    }
}
