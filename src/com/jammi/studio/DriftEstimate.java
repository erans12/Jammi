package com.jammi.studio;

/**
 * Measures how fast the microphone clock really runs against the system clock (which also stamps camera
 * frames) by least-squares fitting (frame, time) observations over the whole take. Robust to jitter: a
 * first pass fits, observations further than 3 ms from the line are dropped, then it refits.
 */
final class DriftEstimate {
    static final double MAX_PPM = 500;
    static final double MIN_SPAN_SECONDS = 20;
    private final java.util.ArrayList<long[]> points = new java.util.ArrayList<>();
    private long lastFrame = -1;

    void add(long frame, long nanoTime) {
        if (frame <= lastFrame || frame < 12000) return;
        lastFrame = frame;
        if (points.size() < 20000) points.add(new long[]{frame, nanoTime});
    }

    /** Measured frames per second of the input clock, or 48000 when there is not enough evidence. */
    double rate() {
        if (points.size() < 30) return 48000;
        long[] first = points.get(0), last = points.get(points.size() - 1);
        if ((last[1] - first[1]) / 1e9 < MIN_SPAN_SECONDS) return 48000;
        double[] fit = fit(Double.POSITIVE_INFINITY, null);
        fit = fit(3e6, fit);
        double rate = 1e9 / fit[0];
        double ppm = (rate / 48000 - 1) * 1e6;
        return Math.abs(ppm) > MAX_PPM ? 48000 : rate;
    }

    /** Video time per audio time: >1 when the microphone clock runs slow. 1.0 when unmeasured. */
    double videoScale() {
        return sane(48000 / rate());
    }

    static double sane(double scale) {
        return Double.isFinite(scale) && Math.abs(scale - 1) <= MAX_PPM * 1e-6 ? scale : 1;
    }

    /** Fits time = slope * frame + intercept (ns per frame); ignores points further than {@code band} ns. */
    private double[] fit(double band, double[] previous) {
        long f0 = points.get(0)[0], t0 = points.get(0)[1];
        double mx = 0, my = 0;
        int n = 0;
        for (long[] p : points) {
            double x = p[0] - f0, y = p[1] - t0;
            if (previous != null && Math.abs(y - (previous[0] * x + previous[1])) > band) continue;
            mx += x; my += y; n++;
        }
        if (n < 10) return previous != null ? previous : new double[]{1e9 / 48000, 0};
        mx /= n; my /= n;
        double sxx = 0, sxy = 0;
        for (long[] p : points) {
            double x = p[0] - f0, y = p[1] - t0;
            if (previous != null && Math.abs(y - (previous[0] * x + previous[1])) > band) continue;
            sxx += (x - mx) * (x - mx);
            sxy += (x - mx) * (y - my);
        }
        double slope = sxy / sxx;
        return new double[]{slope, my - slope * mx};
    }
}
