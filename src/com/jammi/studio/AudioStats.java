package com.jammi.studio;

/**
 * Clipping evidence for an original (untouched) take, pure Java so it is JVM-tested (0.10.1).
 *
 * A sample counter at full scale (>= 32700) misses a device path that saturates and then applies a fixed
 * attenuation: the waveform is still flat-topped, but at a ceiling below 0 dBFS (the 0.10.0 phone report: six
 * takes, all with the identical peak 17381 = -5.51 dBFS and "0 clipped samples"). This class looks for the
 * signature of such a ceiling instead: long runs of consecutive samples sitting exactly on the take's
 * positive or negative extreme. Clean audio, including a full-amplitude 20 Hz sine, reaches its extreme for
 * at most a few consecutive samples; a clipped waveform stays there for tens of samples per event.
 */
final class AudioStats {
    /** Consecutive samples exactly at the extreme that count as one flat top (a 20 Hz sine gives at most ~6). */
    static final int FLAT_RUN = 8;
    /** Flat tops needed before a ceiling is reported (isolated plateaus can be a held DC offset). */
    static final int FLAT_EVENTS = 3;
    static final int FULL_SCALE = 32700;

    final int length, positivePeak, negativePeak, peak;
    /** Samples exactly at the positive or negative extreme. */
    final int atCeiling;
    /** Plateaus of at least {@link #FLAT_RUN} samples on an extreme, and the longest one. */
    final int flatTops, longestFlat;
    /** Samples at or above full scale (the 0.10.0 counter, kept for comparison). */
    final int fullScale;
    /** Counts of |sample| in ten equal bins from 90% to 100% of the peak (index 9 = the top bin). */
    final int[] topBins = new int[10];

    private AudioStats(int length, int pos, int neg, int atCeiling, int flatTops, int longestFlat, int fullScale) {
        this.length = length; this.positivePeak = pos; this.negativePeak = neg; this.peak = Math.max(pos, -neg);
        this.atCeiling = atCeiling; this.flatTops = flatTops; this.longestFlat = longestFlat; this.fullScale = fullScale;
    }

    static AudioStats of(Pcm pcm) {
        int n = pcm.length(), pos = 0, neg = 0;
        for (int i = 0; i < n; i++) { int v = pcm.get(i); if (v > pos) pos = v; if (v < neg) neg = v; }
        int atCeiling = 0, flatTops = 0, longest = 0, run = 0, runValue = 0, full = 0;
        for (int i = 0; i < n; i++) {
            int v = pcm.get(i);
            if (Math.abs(v) >= FULL_SCALE) full++;
            boolean extreme = v != 0 && (v == pos || v == neg);
            if (extreme) atCeiling++;
            if (extreme && run > 0 && v == runValue) run++;
            else { if (run >= FLAT_RUN) flatTops++; run = extreme ? 1 : 0; runValue = v; }
            if (extreme && run > longest) longest = run;
        }
        if (run >= FLAT_RUN) flatTops++;
        AudioStats s = new AudioStats(n, pos, neg, atCeiling, flatTops, longest, full);
        if (s.peak > 0) for (int i = 0; i < n; i++) {
            int a = Math.abs(pcm.get(i));
            int bin = (int) Math.floor((a - s.peak * 0.9) * 10.0 / Math.max(1e-9, s.peak * 0.1));
            if (bin >= 0) s.topBins[Math.min(9, bin)]++;
        }
        return s;
    }

    static double dbfs(int value) { return 20 * Math.log10(Math.max(1, Math.abs(value)) / 32768.0); }

    double peakDbfs() { return dbfs(peak); }

    /** The take's waveform was flattened: either at digital full scale or at a lower fixed ceiling. */
    boolean clipped() { return fullScale > 0 && flatTops > 0 || flatTops >= FLAT_EVENTS; }

    /** "clean", "full-scale-clip" (0 dBFS) or "ceiling-clip" (flat tops below full scale: saturation before a fixed gain). */
    String verdict() {
        if (!clipped()) return "clean";
        return peak >= FULL_SCALE ? "full-scale-clip" : "ceiling-clip";
    }

    String bins() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < topBins.length; i++) b.append(i == 0 ? "" : ",").append(topBins[i]);
        return b.toString();
    }

    @Override
    public String toString() {
        return String.format(java.util.Locale.US, "%s peak=%.2fdBFS (+%d/%d) atCeiling=%d flatTops=%d longestFlat=%d fullScale=%d top10%%=[%s]",
                verdict(), peakDbfs(), positivePeak, negativePeak, atCeiling, flatTops, longestFlat, fullScale, bins());
    }

    /**
     * THD+N in dB of {@code x[from..from+n)} against the given test tones (integer Hz, so a one-second window
     * holds whole cycles and the sine/cosine fits are exactly orthogonal). Fits DC plus amplitude and phase of
     * every tone; the residual is distortion plus noise. Returns residual RMS relative to the fitted signal RMS.
     */
    static double thdN(float[] x, int from, int n, int rate, int... tonesHz) {
        double dc = 0;
        for (int i = 0; i < n; i++) dc += x[from + i];
        dc /= n;
        double[] fit = new double[n];
        for (int i = 0; i < n; i++) fit[i] = dc;
        double signal = 0;
        for (int f : tonesHz) {
            double a = 0, b = 0, w = 2 * Math.PI * f / rate;
            for (int i = 0; i < n; i++) { double v = x[from + i] - dc; a += v * Math.sin(w * i); b += v * Math.cos(w * i); }
            a *= 2.0 / n; b *= 2.0 / n;
            for (int i = 0; i < n; i++) fit[i] += a * Math.sin(w * i) + b * Math.cos(w * i);
            signal += (a * a + b * b) / 2;
        }
        double residual = 0;
        for (int i = 0; i < n; i++) { double e = x[from + i] - fit[i]; residual += e * e; }
        residual /= n;
        return 10 * Math.log10(Math.max(1e-30, residual) / Math.max(1e-30, signal));
    }

    /**
     * Same detector fed chunk by chunk during recording (no allocation, safe on the capture thread). It counts
     * plateaus at the running extreme; when a new extreme appears the earlier plateaus no longer qualify.
     */
    static final class Live {
        int extreme, run, runValue, flatTops;

        void feed(short[] chunk, int n) {
            for (int i = 0; i < n; i++) {
                int v = chunk[i], a = Math.abs(v);
                if (a > extreme) { extreme = a; flatTops = 0; run = 1; runValue = v; continue; }
                if (a == extreme && a != 0 && run > 0 && v == runValue) { if (++run == FLAT_RUN) flatTops++; }
                else { run = a == extreme && a != 0 ? 1 : 0; runValue = v; }
            }
        }

        boolean clipping() { return flatTops >= FLAT_EVENTS || extreme >= FULL_SCALE && flatTops > 0; }

        void reset() { extreme = 0; run = 0; runValue = 0; flatTops = 0; }
    }
}
