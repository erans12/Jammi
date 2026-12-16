package com.jammi.studio;

import java.io.*;
import java.util.*;

/**
 * Version-neutral regression and comparison suite. Compiled once against 0.9.6 sources and once against
 * 0.9.7 sources (with that version's qa/jvm/vXXX/ExportPath shim). All meters here are independent of the
 * app's own Loudness/limiter code. Prints QA|id|PASS/FAIL|measurement; thresholds are the 0.9.7 acceptance
 * criteria from the QA report, so 0.9.6 is expected to FAIL them.
 */
public class QaCompare {
    static final int R = 48000;

    static void rec(String id, boolean pass, String msg) {
        System.out.println("QA|" + id + "|" + (pass ? "PASS" : "FAIL") + "|" + ExportPath.VERSION + "|" + msg);
    }

    static void info(String id, String msg) {
        System.out.println("QA|" + id + "|INFO|" + ExportPath.VERSION + "|" + msg);
    }

    static String f(double v) { return String.format(Locale.ROOT, "%.2f", v); }

    static double db(double x) { return 20 * Math.log10(Math.max(1e-12, x)); }

    static LiveMixer.Source src(final short[] pcm, final float gain, final float pan, final float rev) {
        return new LiveMixer.Source() {
            public short[] pcm() { return pcm; }
            public float gain() { return gain; }
            public boolean muted() { return false; }
            public int offsetMs() { return 0; }
            public float pan() { return pan; }
            public float reverb() { return rev; }
        };
    }

    // ---------------- independent meters ----------------
    /** BS.1770-4 gated integrated loudness of interleaved stereo shorts. */
    static double lufs(short[] x) {
        double[][] bq = {{1.53512485958697, -2.69169618940638, 1.19839281085285, -1.69065929318241, 0.73248077421585}, {1, -2, 1, -1.99004745483398, 0.99007225036621}};
        double[][] z = new double[4][2];
        int n = x.length / 2;
        double[] hop = new double[4];
        int h = 0, fill = 0;
        double acc = 0;
        ArrayList<Double> blocks = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            double sum = 0;
            for (int c = 0; c < 2; c++) {
                double v = x[i * 2 + c] / 32768.0;
                for (int k = 0; k < 2; k++) {
                    double[] b = bq[k];
                    double[] s = z[c * 2 + k];
                    double y = b[0] * v + s[0];
                    s[0] = b[1] * v - b[3] * y + s[1];
                    s[1] = b[2] * v - b[4] * y;
                    v = y;
                }
                sum += v * v;
            }
            acc += sum;
            if (++fill == 4800) { hop[h % 4] = acc / 4800; h++; acc = 0; fill = 0; if (h >= 4) blocks.add((hop[0] + hop[1] + hop[2] + hop[3]) / 4); }
        }
        double s = 0; int c = 0;
        for (double b : blocks) if (l(b) > -70) { s += b; c++; }
        if (c == 0) return -200;
        double gate = l(s / c) - 10;
        s = 0; c = 0;
        for (double b : blocks) if (l(b) > -70 && l(b) > gate) { s += b; c++; }
        return l(s / c);
    }

    static double l(double z) { return -0.691 + 10 * Math.log10(Math.max(1e-30, z)); }

    /** True peak by 16x windowed-sinc interpolation (32 taps each side), dBTP re 16-bit full scale. */
    static double truePeak(short[] x) {
        int n = x.length / 2;
        double peak = 0;
        for (int c = 0; c < 2; c++) {
            for (int i = 0; i < n; i++) {
                peak = Math.max(peak, Math.abs(x[i * 2 + c]));
                if (Math.abs(x[i * 2 + c]) < 8000 && (i + 1 >= n || Math.abs(x[(i + 1) * 2 + c]) < 8000)) continue; // skip quiet regions
                for (int k = 1; k < 16; k++) {
                    double t = k / 16.0, s = 0;
                    for (int j = -31; j <= 32; j++) {
                        int idx = i + j;
                        if (idx < 0 || idx >= n) continue;
                        double d = t - j;
                        double w = 0.42 + 0.5 * Math.cos(Math.PI * d / 33) + 0.08 * Math.cos(2 * Math.PI * d / 33);
                        s += x[idx * 2 + c] * (Math.sin(Math.PI * d) / (Math.PI * d)) * w;
                    }
                    peak = Math.max(peak, Math.abs(s));
                }
            }
        }
        return db(peak / 32768);
    }

    static double[] channel(short[] x, int c, int from, int to) {
        double[] o = new double[to - from];
        for (int i = from; i < to; i++) o[i - from] = x[i * 2 + c];
        return o;
    }

    /** THD+N (dB) of a sine at f0 by least-squares fit over n samples. */
    static double thdn(double[] x, double f0) {
        double sc = 0, ss = 0, dc = 0;
        int n = x.length;
        for (int i = 0; i < n; i++) dc += x[i];
        dc /= n;
        for (int i = 0; i < n; i++) { double ph = 2 * Math.PI * f0 * i / R; sc += (x[i] - dc) * Math.cos(ph); ss += (x[i] - dc) * Math.sin(ph); }
        sc *= 2.0 / n; ss *= 2.0 / n;
        double res = 0, fund = 0;
        for (int i = 0; i < n; i++) { double ph = 2 * Math.PI * f0 * i / R; double fit = sc * Math.cos(ph) + ss * Math.sin(ph); fund += fit * fit; res += (x[i] - dc - fit) * (x[i] - dc - fit); }
        return 10 * Math.log10(res / fund);
    }

    static short[] vocalLike(int n, long seed, double peakDb) {
        Random rnd = new Random(seed);
        double[] x = new double[n];
        double b0 = 0, b1 = 0, env = 0, pk = 0;
        for (int i = 0; i < n; i++) {
            double w = rnd.nextGaussian();
            b0 = .995 * b0 + w * .1;
            b1 = .9 * b1 + w * .3;
            double phrase = Math.sin(2 * Math.PI * i / (R * 4.7)) > -.3 ? 1 : .15; // phrases and pauses
            double syl = Math.max(0, Math.sin(2 * Math.PI * i / (R * .31)));
            env += (syl * phrase - env) * .002;
            x[i] = (b0 + b1 * .3) * env * (1 + .6 * Math.sin(2 * Math.PI * 196 * i / R));
            pk = Math.max(pk, Math.abs(x[i]));
        }
        short[] s = new short[n];
        double sc = 32768 * Math.pow(10, peakDb / 20) / pk;
        for (int i = 0; i < n; i++) s[i] = (short) Math.round(x[i] * sc);
        return s;
    }

    static short[] sine(double amp, double hz, int n) {
        short[] s = new short[n];
        for (int i = 0; i < n; i++) s[i] = (short) Math.round(amp * Math.sin(2 * Math.PI * hz * i / R));
        return s;
    }

    // ---------------- B1 gain staging and loudness ----------------
    static void gain() {
        short[] in = sine(16384, 1000, R * 2);
        short[] out = ExportPath.export(new LiveMixer.Source[]{src(in, 1, 0, 0)}, R * 2, "Dry", 0, 90);
        LiveMixer m = new LiveMixer(new LiveMixer.Source[]{src(in, 1, 0, 0)});
        double si = 0, so = 0;
        for (int i = R / 2; i < R; i++) { m.render(i, "Dry", 0); si += (double) in[i] * in[i]; so += (double) m.left * m.left; }
        double mixGain = 10 * Math.log10(so / si);
        rec("B1a-mixer-unity-gain", Math.abs(mixGain) < 0.05, "single track, gain 1, centre, Dry: mixer output re input " + f(mixGain) + " dB (0.9.7 target 0 dB)");

        // Typical material: a performance with ~14 dB peak-to-loudness (singer with guitar).
        for (double peakDb : new double[]{-3, -20}) {
            short[] v = moderate(R * 60, 7, peakDb);
            short[] e = ExportPath.export(new LiveMixer.Source[]{src(v, 1, 0, 0)}, v.length, "Dry", 0, 90);
            double lo = lufs(e), tp = truePeak(e);
            short[] st = stereo(v);
            rec("B1b-typical-lufs-peak" + (int) peakDb, Math.abs(lo + 14) <= 1, "60 s performance, recorded peak " + (int) peakDb + " dBFS (" + f(lufs(st)) + " LUFS, PLR " + f(truePeak(st) - lufs(st)) + " dB): export " + f(lo) + " LUFS (target -14 +-1)");
            rec("B1c-typical-truepeak-peak" + (int) peakDb, tp <= -1.0, "same export: true peak " + f(tp) + " dBTP (limit -1.0)");
        }
        // Very dynamic raw vocal: dynamics win over the loudness target, but it must still be loud and safe.
        short[] v = vocalLike(R * 60, 9, -3);
        short[] st = stereo(v);
        short[] e = ExportPath.export(new LiveMixer.Source[]{src(v, 1, 0, 0)}, v.length, "Dry", 0, 90);
        double lo = lufs(e), tp = truePeak(e), plrIn = truePeak(st) - lufs(st), plrOut = tp - lo;
        rec("B1d-dynamic-raw-vocal", lo >= -18 && lo <= -13 && tp <= -1.0 && plrOut >= 11, "raw vocal with " + f(plrIn) + " dB peak-to-loudness, peak -3 dBFS (" + f(lufs(st)) + " LUFS): export " + f(lo) + " LUFS, " + f(tp) + " dBTP, PLR kept at " + f(plrOut) + " dB (accept -18..-13 LUFS and PLR >= 11 dB: dynamics are not squashed to hit -14)");
        rec("B1e-crest-preserved", crest(st) - crest(e) <= 4.5, "95th-percentile 100 ms crest factor " + f(crest(st)) + " -> " + f(crest(e)) + " dB (allowed reduction 4.5 dB)");
    }

    static short[] stereo(short[] v) {
        short[] s = new short[v.length * 2];
        for (int i = 0; i < v.length; i++) { s[i * 2] = v[i]; s[i * 2 + 1] = v[i]; }
        return s;
    }

    /** Strummed-guitar-like chords plus a sung line with gentle phrase dynamics. */
    static short[] moderate(int n, long seed, double peakDb) {
        Random rnd = new Random(seed);
        double[] x = new double[n];
        double pk = 0, env = 0, noise = 0;
        double[] chord = {98, 123.5, 146.8, 196, 246.9};
        for (int i = 0; i < n; i++) {
            double t = i / (double) R;
            double strum = Math.exp(-((t * 2.0) % 1.0) * 3);
            double g = 0;
            for (int k = 0; k < chord.length; k++) g += Math.sin(2 * Math.PI * chord[k] * t + k) / (k + 1);
            noise = .97 * noise + rnd.nextGaussian() * .03;
            double phrase = .6 + .4 * Math.sin(2 * Math.PI * t / 8);
            env += ((Math.sin(2 * Math.PI * t / .45) > -.2 ? 1 : .3) - env) * .003;
            double voice = env * phrase * (Math.sin(2 * Math.PI * 220 * t) + .4 * Math.sin(2 * Math.PI * 440 * t) + .2 * Math.sin(2 * Math.PI * 660 * t) + noise);
            x[i] = g * (.25 + .75 * strum) * .5 + voice * .6;
            pk = Math.max(pk, Math.abs(x[i]));
        }
        short[] s = new short[n];
        double sc = 32768 * Math.pow(10, peakDb / 20) / pk;
        for (int i = 0; i < n; i++) s[i] = (short) Math.round(x[i] * sc);
        return s;
    }

    /** Average of the loudest 5 % of 100 ms windows' peak-to-RMS ratio. */
    static double crest(short[] x) {
        int n = x.length / 2, w = 4800;
        ArrayList<double[]> wins = new ArrayList<>();
        for (int s = 0; s + w <= n; s += w) {
            double pk = 0, e = 0;
            for (int i = s; i < s + w; i++) { double v = x[i * 2]; pk = Math.max(pk, Math.abs(v)); e += v * v; }
            wins.add(new double[]{Math.sqrt(e / w), pk});
        }
        wins.sort((a, b) -> Double.compare(b[0], a[0]));
        int k = Math.max(1, wins.size() / 20);
        double sum = 0;
        for (int i = 0; i < k; i++) sum += db(wins.get(i)[1] / Math.max(1, wins.get(i)[0]));
        return sum / k;
    }

    // ---------------- B5 limiter quality ----------------
    static void limiter() {
        for (int tracks : new int[]{4, 6}) {
            short[] in = sine(26000, 1000, R * 4);
            LiveMixer.Source[] s = new LiveMixer.Source[tracks];
            for (int i = 0; i < tracks; i++) s[i] = src(in, 1, 0, 0);
            short[] e = ExportPath.export(s, R * 4, "Dry", 0, 90);
            double t = thdn(channel(e, 0, R * 2, R * 2 + 48000), 1000);
            rec("B5a-overload-thdn-" + tracks + "tracks", t < -50, "correlated 1 kHz sine x" + tracks + " (" + f(db(26000.0 * tracks / 32768)) + " dB over full scale): export THD+N " + f(t) + " dB (target < -50)");
        }
        int n = R * 3;
        short[] mix = new short[n];
        for (int i = 0; i < n; i++) mix[i] = (short) Math.round((i < R / 2 ? 30000 : 2000) * Math.sin(2 * Math.PI * 300 * i / R));
        LiveMixer.Source[] s = {src(mix, 1, 0, 0), src(mix, 1, 0, 0), src(mix, 1, 0, 0), src(mix, 1, 0, 0)};
        short[] e = ExportPath.export(s, n, "Dry", 0, 90);
        // steady level of the quiet part at the end, then find when it gets within 1 dB after the burst
        double ref = 0;
        for (int i = R * 2; i < R * 2 + 4800; i++) ref = Math.max(ref, Math.abs(e[i * 2]));
        int recovered = -1;
        for (int i = R / 2 + 480; i + 480 < n; i += 480) {
            double a = 0;
            for (int j = i; j < i + 480; j++) a = Math.max(a, Math.abs(e[j * 2]));
            if (Math.abs(db(a / ref)) < 1) { recovered = i; break; }
        }
        double ms = recovered < 0 ? 9999 : (recovered - R / 2) * 1000.0 / R;
        rec("B5b-limiter-recovery", ms <= 300, "after a 0.5 s overload burst the following quiet passage is back within 1 dB after " + f(ms) + " ms (target <= 300 ms)");
    }

    // ---------------- B7 effects ----------------
    static double rt60(double[] ir) {
        int n = ir.length;
        double[] e = new double[n];
        double acc = 0;
        for (int i = n - 1; i >= 0; i--) { acc += ir[i] * ir[i]; e[i] = acc; }
        double t5 = -1, t25 = -1;
        for (int i = 0; i < n; i++) {
            double lv = 10 * Math.log10(e[i] / e[0]);
            if (t5 < 0 && lv <= -5) t5 = i;
            if (t25 < 0 && lv <= -25) { t25 = i; break; }
        }
        return t25 < 0 ? -1 : 3 * (t25 - t5) / R; // T20 extrapolated
    }

    static void effects() {
        Random rnd = new Random(3);
        int n = R * 6;
        short[] noise = new short[n];
        for (int i = 0; i < n; i++) noise[i] = (short) Math.round(rnd.nextGaussian() * 3000);
        for (String preset : new String[]{"Room", "Hall"}) {
            LiveMixer dry = new LiveMixer(new LiveMixer.Source[]{src(noise, 1, 0, 0)}), wet = new LiveMixer(new LiveMixer.Source[]{src(noise, 1, 0, 0)});
            double sd = 0, sw = 0;
            for (int i = 0; i < n; i++) {
                dry.render(i, preset, 0);
                wet.render(i, preset, 1);
                if (i > R * 3) { sd += dry.left * dry.left; sw += (wet.left - dry.left) * (wet.left - dry.left); }
            }
            double ratio = 10 * Math.log10(sw / sd);
            short[] imp = new short[R * 7];
            imp[R / 2] = 20000;
            LiveMixer m = new LiveMixer(new LiveMixer.Source[]{src(imp, 1, 0, 0)});
            double[] ir = new double[R * 6];
            for (int i = 0; i < R * 6 + R / 2; i++) { m.render(i, preset, 1); if (i > R / 2) ir[i - R / 2 - 1] = m.left; }
            for (int i = 0; i < 5; i++) ir[i] = 0; // remove the dry impulse
            double t = rt60(ir);
            boolean rtOk = preset.equals("Room") ? t >= .5 && t <= 1.2 : t >= 1.4 && t <= 2.8;
            rec("B7a-reverb-level-" + preset, ratio >= -6 && ratio <= 0, "master " + preset + " at 100 %: wet return " + f(ratio) + " dB re dry (target -6..0 dB; 0.9.6 was -17)");
            rec("B7b-reverb-rt60-" + preset, rtOk, "RT60 (T20) " + f(t) + " s (target " + (preset.equals("Room") ? "0.5-1.2" : "1.4-2.8") + " s)");
        }
        // per-track send level and type follows the master preset
        LiveMixer a = new LiveMixer(new LiveMixer.Source[]{src(noise, 1, 0, 0)}), b = new LiveMixer(new LiveMixer.Source[]{src(noise, 1, 0, 1)});
        double sd = 0, sw = 0;
        // Natural (Room) at master amount 0: only the per-track send reaches the reverb (0.11 sprint: Dry is dry, sends are silent there).
        for (int i = 0; i < n; i++) { a.render(i, "Room", 0); b.render(i, "Room", 0); if (i > R * 3) { sd += a.left * a.left; sw += (b.left - a.left) * (b.left - a.left); } }
        double send = 10 * Math.log10(sw / sd);
        rec("B7c-track-send-level", send >= -6 && send <= 0, "per-track reverb send at 100 %: return " + f(send) + " dB re dry (target -6..0; 0.9.6 was -17)");
        LiveMixer dryA = new LiveMixer(new LiveMixer.Source[]{src(noise, 1, 0, 0)}), dryB = new LiveMixer(new LiveMixer.Source[]{src(noise, 1, 0, 1)});
        boolean dryExact = true;
        for (int i = 0; i < n + R; i++) { dryA.render(i, "Dry", 1); dryB.render(i, "Dry", 1); dryExact &= dryA.left == dryB.left && dryA.right == dryB.right; }
        rec("B7f-dry-is-dry", dryExact, "Dry with a 100 % track send and master effect 100 %: " + (dryExact ? "bit-identical to the dry track, no tail" : "REVERB HEARD") + " (design8b fed sends into the Room reverb)");
        short[] imp = new short[R * 5];
        imp[R] = 20000; // preset already settled for 1 s, as in normal use
        double[] irH = new double[R * 3];
        LiveMixer h = new LiveMixer(new LiveMixer.Source[]{src(imp, 1, 0, 1)});
        for (int i = 0; i < R * 4; i++) { h.render(i, "Hall", 0); if (i >= R) irH[i - R] = i > R + 10 ? h.left : 0; }
        imp[R] = 0;
        imp[100] = 20000;
        double tH = rt60(irH);
        rec("B7d-send-follows-hall", tH > 1.4, "track send with master preset Hall: RT60 " + f(tH) + " s (0.9.6 always used Room)");
        // echo time follows tempo
        for (int bpm : new int[]{80, 120}) {
            LiveMixer e = new LiveMixer(new LiveMixer.Source[]{src(imp, 1, 0, 0)});
            setBpm(e, bpm);
            double best = 0;
            int at = -1;
            for (int i = 0; i < R * 2; i++) { e.render(i, "Echo", 1); if (i > 2000) { double v = Math.abs(e.left) + Math.abs(e.right); if (v > best) { best = v; at = i - 100; } } }
            double ms = at * 1000.0 / R, want = 60000.0 / bpm * .75;
            rec("B7e-echo-tempo-" + bpm, Math.abs(ms - want) < 25, "Echo at " + bpm + " BPM: first repeat at " + f(ms) + " ms (dotted eighth = " + f(want) + " ms)");
        }
    }

    static void setBpm(LiveMixer m, int bpm) {
        try { LiveMixer.class.getDeclaredField("bpm").setInt(m, bpm); } catch (Exception ignored) { }
    }

    // ---------------- B6 monitor balance ----------------
    static void monitor() {
        short[] v = vocalLike(R * 20, 5, -6);
        LiveMixer.Source[] backing = {src(v, 1, 0, 0)};
        short[] b = ExportPath.monitorBackingOnly(backing, R * 20);
        short[] c = ExportPath.monitorClickOnly(R * 20, 100);
        double bPeak = 0, cPeak = 0, bRms = 0;
        for (int i = 0; i < b.length; i++) { bPeak = Math.max(bPeak, Math.abs(b[i])); cPeak = Math.max(cPeak, Math.abs(c[i])); bRms += (double) b[i] * b[i]; }
        bRms = Math.sqrt(bRms / b.length);
        double diff = db(cPeak) - db(bPeak);
        rec("B6-monitor-balance", Math.abs(diff) <= 6, "previous take recorded at -6 dBFS peak: in the headphones it peaks at " + f(db(bPeak / 32768)) + " dBFS, the default click at " + f(db(cPeak / 32768)) + " dBFS -> click is " + f(diff) + " dB vs backing peaks (target within +-6 dB)");
    }

    // ---------------- B8 drift ----------------
    static void drift() {
        Random rnd = new Random(41);
        for (double ppm : new double[]{20, 100, 300}) {
            double worst = 0;
            for (int trial = 0; trial < 20; trial++) {
                int seconds = 600;
                double rate = 48000 * (1 + ppm * 1e-6);
                ArrayList<long[]> obs = new ArrayList<>();
                long start = 5_000_000_000L;
                for (double t = 0.3; t < seconds; t += 0.17) {
                    long frame = Math.round(t * rate);
                    long ns = start + Math.round(t * 1e9 + rnd.nextGaussian() * 1e6 + (rnd.nextDouble() < .02 ? 20e6 : 0));
                    obs.add(new long[]{frame, ns});
                }
                double est = ExportPath.estimatedScale(obs.toArray(new long[0][]));
                double truth = 48000 / rate;
                worst = Math.max(worst, Math.abs(est - truth) * seconds * 1000);
            }
            rec("B8-drift-" + (int) ppm + "ppm", worst <= 3, "mic clock off by " + (int) ppm + " ppm, 10-minute take, 1 ms timestamp jitter + 2 % outliers: A/V error at the end after correction " + f(worst) + " ms (target <= 3 ms; uncorrected " + f(ppm * 1e-6 * 600 * 1000) + " ms)");
        }
    }

    // ---------------- B3 take length, B13 denormals, CPU ----------------
    static void lengthAndCpu() {
        rec("B3-max-take-length", ExportPath.maxTakeSeconds() >= 30 * 60, "longest take before the app stops recording: " + ExportPath.maxTakeSeconds() / 60.0 + " min (and whether the user is told: see source check)");
        int tracks = 8, n = R * 20;
        Random rnd = new Random(11);
        short[][] pcm = new short[tracks][n];
        for (int t = 0; t < tracks; t++) for (int i = 0; i < n; i++) pcm[t][i] = (short) Math.max(-32768, Math.min(32767, Math.round(rnd.nextGaussian() * 6000)));
        LiveMixer.Source[] s = new LiveMixer.Source[tracks];
        for (int t = 0; t < tracks; t++) s[t] = src(pcm[t], 1, (t - 3.5f) / 3.5f, .6f);
        LiveMixer m = new LiveMixer(s);
        long t0 = System.nanoTime();
        for (int i = 0; i < n; i++) m.render(i, "Hall", .7f);
        double sec = (System.nanoTime() - t0) / 1e9;
        info("CPU-8-tracks", "8 tracks + sends + Hall: " + f(n / sec / R) + "x real time on this server core");
        double active = sec * 1000 / 20, mx = 0;
        for (int k = 0; k < 30; k++) {
            long a = System.nanoTime();
            for (int i = 0; i < R; i++) m.render(n + k * R + i, "Hall", .7f);
            double ms = (System.nanoTime() - a) / 1e6;
            if (k > 2) mx = Math.max(mx, ms);
        }
        rec("B13-denormals", mx <= active * 1.5, "cost per second of audio: with signal " + f(active) + " ms, worst second of the silent tail " + f(mx) + " ms (ratio " + f(mx / active) + "; subnormal floats make silence slower than music; target <= 1.5)");
    }

    // ---------------- B4 memory (run in its own JVM with -Xmx192m) ----------------
    static void memory() throws Exception {
        File dir = java.nio.file.Files.createTempDirectory("jammi-mem").toFile();
        File[] takes = new File[12];
        byte[] block = new byte[96000];
        for (int i = 0; i < block.length; i += 2) { short v = (short) (3000 * Math.sin(i * .01)); block[i] = (byte) v; block[i + 1] = (byte) (v >> 8); }
        for (int t = 0; t < 12; t++) {
            takes[t] = new File(dir, "t" + t + ".pcm");
            try (FileOutputStream o = new FileOutputStream(takes[t])) { for (int s = 0; s < 180; s++) o.write(block); }
        }
        boolean ok;
        String detail;
        long t0 = System.nanoTime();
        try {
            ExportPath.exportWithHeap(takes, R * 183);
            ok = true;
            detail = "completed";
        } catch (OutOfMemoryError e) {
            ok = false;
            detail = "OutOfMemoryError";
        }
        rec("B4-memory-12x3min", ok, "12 takes x 3 min exported (Hall, WAV) with a " + (Runtime.getRuntime().maxMemory() >> 20) + " MiB heap (emulator phone limit 192 MiB): " + detail + " in " + f((System.nanoTime() - t0) / 1e9) + " s");
        for (File f2 : dir.listFiles()) f2.delete();
        dir.delete();
    }

    public static void main(String[] a) throws Exception {
        if (a.length > 0 && a[0].equals("memory")) { memory(); return; }
        gain();
        limiter();
        effects();
        monitor();
        drift();
        lengthAndCpu();
        System.out.println("QA|DONE|INFO|" + ExportPath.VERSION + "|finished");
    }
}
