package com.jammi.studio;

/**
 * Jammi Smart Mix: static mix decisions computed from what Jammi knows about each take, applied inside
 * {@link LiveMixer} so the combined preview, overdub monitoring and the export sound the same.
 *
 *  - Position: gentle pan from the take's place in the picture (at most +-30 %).
 *  - Balance: one static gain per take toward the median loudness of all takes (at most +-6 dB).
 *
 * Nothing else. Until the 0.11 sprint Smart Mix also ran a "clean-up" chain on every take (70 Hz high-pass,
 * a downward expander that lowered hiss between phrases, a 1.6:1 compressor) and a 12 % room-reverb send.
 * The expander is noise reduction and pumped decaying notes; the owner's rule is no noise reduction and no
 * automatic processing. Smart Mix now never filters, compresses, expands or adds reverb: the take keeps the
 * sound the microphone delivered, and effects only come from what the musician chooses in Mix.
 */
final class SmartMix {
    static final float MAX_PAN = 0.3f;
    static final double MAX_BALANCE_DB = 6;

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
}
