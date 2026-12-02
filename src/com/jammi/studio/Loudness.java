package com.jammi.studio;

/**
 * ITU-R BS.1770-4 / EBU R128 integrated loudness for 48 kHz stereo (K-weighting, 400 ms blocks with
 * 75 % overlap, absolute gate -70 LUFS, relative gate -10 LU) plus 8x oversampled true peak.
 */
final class Loudness {
    private final Biquad[] shelf = {k1(), k1()}, highpass = {k2(), k2()};
    private final double[] hop = new double[4]; // mean-square energy of the last four 100 ms hops
    private double hopEnergy;
    private int hopFill, hops;
    private final java.util.ArrayList<Double> blocks = new java.util.ArrayList<>();
    private final TruePeak[] peak = {new TruePeak(), new TruePeak()};
    private double truePeak, hopPeak;
    final java.util.ArrayList<Float> hopPeaks = new java.util.ArrayList<>(), hopLoudness = new java.util.ArrayList<>();

    void add(float left, float right) {
        double l = highpass[0].run(shelf[0].run(left / 32768.0));
        double r = highpass[1].run(shelf[1].run(right / 32768.0));
        hopEnergy += l * l + r * r;
        if (++hopFill == 4800) {
            hop[hops % 4] = hopEnergy / 4800;
            hops++;
            hopEnergy = 0;
            hopFill = 0;
            hopPeaks.add((float) hopPeak);
            hopLoudness.add((float) lufs(hop[(hops - 1) % 4]));
            hopPeak = 0;
            if (hops >= 4) blocks.add((hop[0] + hop[1] + hop[2] + hop[3]) / 4);
        }
        float p = Math.max(peak[0].next(left), peak[1].next(right));
        truePeak = Math.max(truePeak, p);
        hopPeak = Math.max(hopPeak, p);
    }

    /** Integrated loudness in LUFS, or -Infinity for silence. */
    double integrated() {
        double sum = 0;
        int count = 0;
        for (double z : blocks) if (lufs(z) > -70) { sum += z; count++; }
        if (count == 0) return Double.NEGATIVE_INFINITY;
        double gate = lufs(sum / count) - 10;
        sum = 0;
        count = 0;
        for (double z : blocks) if (lufs(z) > -70 && lufs(z) > gate) { sum += z; count++; }
        return count == 0 ? Double.NEGATIVE_INFINITY : lufs(sum / count);
    }

    /** Largest inter-sample peak seen, in dBTP relative to 16-bit full scale. */
    double truePeakDb() {
        return 20 * Math.log10(Math.max(1e-9, truePeak / 32768.0));
    }

    /** Peak level (dBTP) exceeded by only the loudest {@code fraction} of 100 ms windows. */
    double peakPercentileDb(double fraction) {
        if (hopPeaks.isEmpty()) return truePeakDb();
        float[] sorted = new float[hopPeaks.size()];
        for (int i = 0; i < sorted.length; i++) sorted[i] = hopPeaks.get(i);
        java.util.Arrays.sort(sorted);
        float v = sorted[Math.min(sorted.length - 1, (int) Math.floor(sorted.length * (1 - fraction)))];
        return 20 * Math.log10(Math.max(1e-9, v / 32768.0));
    }

    /** Loudness of 100 ms windows exceeded by only the loudest {@code fraction} of them. */
    double loudnessPercentile(double fraction) {
        if (hopLoudness.isEmpty()) return Double.NEGATIVE_INFINITY;
        float[] sorted = new float[hopLoudness.size()];
        for (int i = 0; i < sorted.length; i++) sorted[i] = hopLoudness.get(i);
        java.util.Arrays.sort(sorted);
        return sorted[Math.min(sorted.length - 1, (int) Math.floor(sorted.length * (1 - fraction)))];
    }

    private static double lufs(double meanSquare) {
        return -0.691 + 10 * Math.log10(Math.max(1e-30, meanSquare));
    }

    private static Biquad k1() {
        return new Biquad(1.53512485958697, -2.69169618940638, 1.19839281085285, -1.69065929318241, 0.73248077421585);
    }

    private static Biquad k2() {
        return new Biquad(1.0, -2.0, 1.0, -1.99004745483398, 0.99007225036621);
    }

    static final class Biquad {
        final double b0, b1, b2, a1, a2;
        double z1, z2;

        Biquad(double b0, double b1, double b2, double a1, double a2) {
            this.b0 = b0; this.b1 = b1; this.b2 = b2; this.a1 = a1; this.a2 = a2;
        }

        double run(double x) {
            double y = b0 * x + z1;
            z1 = b1 * x - a1 * y + z2;
            z2 = b2 * x - a2 * y;
            return y;
        }
    }

    /** 8x polyphase interpolator: reports the largest absolute value between the last input samples. */
    static final class TruePeak {
        static final int PHASES = 8, TAPS = 16; // 128-tap windowed sinc
        static final float[][] COEF = design();
        private final float[] history = new float[TAPS * 2];
        private int write;

        /** Feeds one sample; returns the peak of the interval that ends {@link #DELAY} samples earlier. */
        float next(float x) {
            history[write] = x;
            history[write + TAPS] = x;
            write = (write + 1) % TAPS;
            float peak = Math.abs(history[(write + TAPS / 2 - 1) % TAPS]);
            for (int p = 1; p < PHASES; p++) {
                float[] c = COEF[p];
                float acc = 0;
                for (int t = 0; t < TAPS; t++) acc += c[t] * history[write + t];
                peak = Math.max(peak, Math.abs(acc));
            }
            return peak;
        }

        static final int DELAY = TAPS / 2;

        private static float[][] design() {
            // Tap t holds x[n-15+t]; phase p interpolates at n-8+p/8, i.e. distance 7-t+p/8 from tap t.
            float[][] c = new float[PHASES][TAPS];
            for (int p = 0; p < PHASES; p++) {
                double sum = 0;
                for (int t = 0; t < TAPS; t++) {
                    double d = 7 - t + p / (double) PHASES;
                    double sinc = Math.abs(d) < 1e-9 ? 1 : Math.sin(Math.PI * d) / (Math.PI * d);
                    c[p][t] = (float) (sinc * kaiser(d / 8.0, 7.0));
                    sum += c[p][t];
                }
                for (int t = 0; t < TAPS; t++) c[p][t] /= sum;
            }
            return c;
        }

        private static double kaiser(double x, double beta) {
            if (Math.abs(x) >= 1) return 0;
            return bessel(beta * Math.sqrt(1 - x * x)) / bessel(beta);
        }

        private static double bessel(double x) {
            double sum = 1, term = 1;
            for (int k = 1; k < 40; k++) {
                term *= (x / (2 * k)) * (x / (2 * k));
                sum += term;
            }
            return sum;
        }
    }
}
