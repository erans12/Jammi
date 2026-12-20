package com.jammi.studio;

import java.util.Locale;

/**
 * Controlled input-source comparison (0.11 audio1, Developer only). Pure Java so it is JVM-tested.
 *
 * The owner's takes clip at exactly +-17381 (-5.5 dBFS) on UNPROCESSED; a 3 s comparison of live playing could not say whether
 * another source has real headroom or only compresses. This stimulus is played through the phone's own loudspeaker (fixed
 * geometry, repeatable) and recorded through each Android source in turn:
 *  - silence (noise floor),
 *  - a 1 kHz staircase from -42 to 0 dBFS in 3 dB steps (gain per step, linearity, the level where flat tops start, THD+N),
 *  - a dynamics probe: -30 dBFS, a -6 dBFS burst, -30 dBFS again. Any AGC/limiter shows as a gain change after the burst.
 * The analysis finds the stimulus in the recording by its envelope, so the input latency of each source does not matter.
 */
final class HeadroomTest {
    static final int RATE = 48000, TONE = 1000;
    static final int SILENCE = RATE / 2, STEP = RATE / 4, GAP = RATE * 3 / 10, FADE = RATE / 100;
    static final double[] STEPS_DB = {-42, -39, -36, -33, -30, -27, -24, -21, -18, -15, -12, -9, -6, -3, 0};
    static final int DYN_LOW = RATE / 2, DYN_BURST = RATE / 2, DYN_AFTER = RATE;
    static final double DYN_LOW_DB = -30, DYN_BURST_DB = -6;

    static int stepStart(int k) { return SILENCE + k * STEP; }

    static int dynStart() { return SILENCE + STEPS_DB.length * STEP + GAP; }

    static int length() { return dynStart() + DYN_LOW + DYN_BURST + DYN_AFTER + GAP; }

    /** The stimulus, 16-bit mono. Each tone segment has 10 ms raised-cosine edges so the speaker does not click. */
    static short[] stimulus() {
        short[] s = new short[length()];
        for (int k = 0; k < STEPS_DB.length; k++) tone(s, stepStart(k), STEP, STEPS_DB[k]);
        int d = dynStart();
        tone(s, d, DYN_LOW, DYN_LOW_DB);
        tone(s, d + DYN_LOW, DYN_BURST, DYN_BURST_DB);
        tone(s, d + DYN_LOW + DYN_BURST, DYN_AFTER, DYN_LOW_DB);
        return s;
    }

    static void tone(short[] s, int from, int n, double db) {
        double amp = 32767 * Math.pow(10, db / 20);
        for (int i = 0; i < n; i++) {
            double edge = Math.min(1, Math.min(i, n - 1 - i) / (double) FADE);
            double w = edge >= 1 ? 1 : 0.5 - 0.5 * Math.cos(Math.PI * edge);
            s[from + i] = (short) Math.round(amp * w * Math.sin(2 * Math.PI * TONE * (from + i) / (double) RATE));
        }
    }

    /** Where the stimulus begins in {@code rec} (envelope cross-correlation on 1 ms blocks, then refined to the sample). */
    static int locate(short[] rec, int recLength) {
        short[] stim = stimulus();
        int block = RATE / 1000;
        double[] es = envelope(stim, stim.length, block), er = envelope(rec, recLength, block);
        // use log envelopes so the quiet staircase steps weigh as much as the loud ones
        for (int i = 0; i < es.length; i++) es[i] = Math.log10(1e-3 + es[i]);
        for (int i = 0; i < er.length; i++) er[i] = Math.log10(1e-3 + er[i]);
        double ms = mean(es, 0, es.length);
        int best = 0; double bestScore = -1e30;
        for (int lag = 0; lag + es.length <= er.length; lag++) {
            double mr = mean(er, lag, es.length), c = 0;
            for (int i = 0; i < es.length; i++) c += (es[i] - ms) * (er[lag + i] - mr);
            if (c > bestScore) { bestScore = c; best = lag; }
        }
        return best * block;
    }

    static double[] envelope(short[] x, int n, int block) {
        double[] e = new double[n / block];
        for (int b = 0; b < e.length; b++) {
            double sum = 0;
            for (int i = 0; i < block; i++) { double v = x[b * block + i] / 32768.0; sum += v * v; }
            e[b] = Math.sqrt(sum / block);
        }
        return e;
    }

    static double mean(double[] x, int from, int n) { double s = 0; for (int i = 0; i < n; i++) s += x[from + i]; return s / n; }

    /** Result for one source. Levels are the fitted 1 kHz amplitude in dBFS (sine peak), so noise does not inflate them. */
    static final class Result {
        String source = "";
        int offset;
        double noiseDbfs;
        final double[] levelDb = new double[STEPS_DB.length], thdDb = new double[STEPS_DB.length];
        final int[] flatTops = new int[STEPS_DB.length], peak = new int[STEPS_DB.length];
        double dynBeforeDb, dynBurstDb, dynAfter50Db, dynAfterEndDb;
        AudioStats whole;

        /** Gain (recorded minus played) at the -30 dBFS step, the reference for linearity. */
        double gainDb() { return levelDb[index(-30)] - (-30); }

        /** First step whose recording has flat tops, or NaN. */
        double firstFlatDb() { for (int k = 0; k < STEPS_DB.length; k++) if (flatTops[k] > 0) return STEPS_DB[k]; return Double.NaN; }

        /** How far the level at step k falls below a straight line through the -30 dBFS step (positive = compression). */
        double compressionDb(int k) { return (STEPS_DB[k] + gainDb()) - levelDb[k]; }

        /** Gain change on the -30 dBFS tone 50 ms after the burst, against before it (negative = something turned the gain down). */
        double pumpDb() { return dynAfter50Db - dynBeforeDb; }

        String summary() {
            StringBuilder b = new StringBuilder(String.format(Locale.US, "%s: gain %+.1f dB · noise %.1f dBFS · flat tops from %s · pump %+.1f dB (end %+.1f) · %s\n",
                    source, gainDb(), noiseDbfs, Double.isNaN(firstFlatDb()) ? "none" : String.format(Locale.US, "%.0f dBFS step", firstFlatDb()), pumpDb(), dynAfterEndDb - dynBeforeDb, whole));
            for (int k = 0; k < STEPS_DB.length; k++)
                b.append(String.format(Locale.US, "  step %+.0f: level %.1f dBFS · peak %d · comp %+.1f dB · THD+N %.1f dB · flat %d\n", STEPS_DB[k], levelDb[k], peak[k], compressionDb(k), thdDb[k], flatTops[k]));
            return b.toString();
        }
    }

    static int index(double db) { for (int k = 0; k < STEPS_DB.length; k++) if (STEPS_DB[k] == db) return k; throw new IllegalArgumentException("" + db); }

    static Result analyze(String source, short[] rec, int recLength) {
        Result r = new Result();
        r.source = source;
        r.offset = locate(rec, recLength);
        r.whole = AudioStats.of(Pcm.of(java.util.Arrays.copyOf(rec, recLength)));
        int o = r.offset;
        r.noiseDbfs = rmsDb(rec, o + SILENCE / 5, SILENCE * 3 / 5);
        // the middle 150 ms of each 250 ms step: whole 1 kHz cycles, clear of the fades and of +-40 ms location error
        int win = RATE * 3 / 20, skip = (STEP - win) / 2;
        for (int k = 0; k < STEPS_DB.length; k++) {
            int from = o + stepStart(k) + skip;
            r.levelDb[k] = toneDb(rec, from, win);
            r.thdDb[k] = thd(rec, from, win);
            short[] seg = java.util.Arrays.copyOfRange(rec, o + stepStart(k), o + stepStart(k) + STEP);
            AudioStats st = AudioStats.of(Pcm.of(seg));
            r.peak[k] = st.peak;
            r.flatTops[k] = st.flatTops;
        }
        int d = o + dynStart(), w = RATE / 20;
        r.dynBeforeDb = toneDb(rec, d + DYN_LOW - 2 * w, w);
        r.dynBurstDb = toneDb(rec, d + DYN_LOW + DYN_BURST - 2 * w, w);
        r.dynAfter50Db = toneDb(rec, d + DYN_LOW + DYN_BURST + w, w);
        r.dynAfterEndDb = toneDb(rec, d + DYN_LOW + DYN_BURST + DYN_AFTER - 2 * w, w);
        return r;
    }

    static double rmsDb(short[] x, int from, int n) {
        double s = 0;
        for (int i = 0; i < n; i++) { double v = x[from + i] / 32768.0; s += v * v; }
        return 10 * Math.log10(Math.max(1e-20, s / n));
    }

    /** Fitted amplitude of the 1 kHz tone as sine-peak dBFS (in-phase/quadrature fit over whole cycles). */
    static double toneDb(short[] x, int from, int n) {
        double a = 0, b = 0, w = 2 * Math.PI * TONE / RATE;
        for (int i = 0; i < n; i++) { double v = x[from + i] / 32768.0; a += v * Math.sin(w * (from + i)); b += v * Math.cos(w * (from + i)); }
        a *= 2.0 / n; b *= 2.0 / n;
        return 20 * Math.log10(Math.max(1e-9, Math.sqrt(a * a + b * b)));
    }

    static double thd(short[] x, int from, int n) {
        float[] f = new float[n];
        for (int i = 0; i < n; i++) f[i] = x[from + i] / 32768f;
        return AudioStats.thdN(f, 0, n, RATE, TONE);
    }
}
