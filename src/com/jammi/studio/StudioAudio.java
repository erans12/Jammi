package com.jammi.studio;

/**
 * Master bus shared by live playback and export. Unity gain: "Dry" passes audio through bit-exactly, per-track
 * reverb sends included (0.11 sprint: they used to feed the Room reverb even in Dry); level
 * control and peak safety live in {@link TruePeakLimiter} / {@link Mastering}, not here.
 *
 * Effects: an 8-line feedback-delay-network reverb (Room / Hall, also fed by per-track sends), a tempo
 * synced ping-pong delay with filtered feedback, a soft-knee bus compressor and a tilt EQ ("Warm").
 * Input originals are never modified.
 */
final class StudioAudio {
    static final int RATE = 48000;

    final Reverb room = new Reverb(false), hall = new Reverb(true);
    final PingPong echo = new PingPong();
    final Compressor glue = new Compressor();
    final Shelf warmLowL = Shelf.low(220, 2.5), warmLowR = Shelf.low(220, 2.5);
    final Shelf warmHighL = Shelf.high(4500, -3), warmHighR = Shelf.high(4500, -3);
    float wet, roomWeight, hallWeight, echoWeight, warmWeight, sendWeight;
    float left, right;
    int bpm = 90;

    StudioAudio() {}

    StudioAudio(int unusedSpread) {}

    /**
     * @param send  mono sum of the per-track reverb sends (goes to the Room or Hall reverb)
     * @param amount master effect amount 0..1
     */
    void process(float inLeft, float inRight, float send, String preset, float amount) {
        wet = flush(wet + (clamp(amount) - wet) * .002f);
        boolean isHall = "Hall".equals(preset);
        roomWeight = smooth(roomWeight, "Room".equals(preset));
        hallWeight = smooth(hallWeight, isHall);
        echoWeight = smooth(echoWeight, "Echo".equals(preset));
        warmWeight = smooth(warmWeight, "Warm".equals(preset));
        // Dry is dry: per-track sends are heard with any space preset and silenced in Dry (starts at 0, so a Dry
        // render never contains reverb, not even in its first milliseconds).
        sendWeight = smooth(sendWeight, !"Dry".equals(preset));

        float l = inLeft, r = inRight;
        if (warmWeight > 1e-4f) {
            float w = warmWeight * wet;
            float wl = warmHighL.run(warmLowL.run(l)), wr = warmHighR.run(warmLowR.run(r));
            l += (wl - l) * w;
            r += (wr - r) * w;
        }
        float mono = (inLeft + inRight) * .5f;
        // Per-track sends use the room the master preset suggests (Hall when Hall is chosen).
        float live = send * sendWeight;
        float sendHall = live * hallWeight, sendRoom = live - sendHall;
        float roomIn = sendRoom + mono * wet * roomWeight, hallIn = sendHall + mono * wet * hallWeight;
        if (roomIn != 0 || room.active()) {
            room.process(roomIn);
            l += room.left;
            r += room.right;
        }
        if (hallIn != 0 || hall.active()) {
            hall.process(hallIn);
            l += hall.left;
            r += hall.right;
        }
        float echoIn = mono * wet * echoWeight;
        if (echoIn != 0 || echo.active()) {
            echo.process(echoIn, bpm);
            l += echo.left;
            r += echo.right;
        }
        // Gentle glue compression on any coloured preset; Dry stays untouched.
        float squeeze = wet * (roomWeight + hallWeight + echoWeight + warmWeight * 2.5f);
        if (squeeze > 1e-4f) {
            glue.process(l, r, 1 + squeeze);
            l *= glue.gain;
            r *= glue.gain;
        }
        left = l;
        right = r;
    }

    /** Mono convenience used by older callers and tests. */
    float process(float input, String preset, float amount) {
        process(input, input, 0, preset, amount);
        return (left + right) * .5f;
    }

    /** One-pole 10 ms crossfade toward 0 or 1 that snaps to the end value instead of creeping forever. */
    static float smooth(float value, boolean on) {
        float target = on ? 1 : 0;
        float next = value + (target - value) * .002f;
        return Math.abs(next - target) < 1e-6f ? target : next;
    }

    static float clamp(float v) { return Math.max(0, Math.min(1, v)); }

    static float flush(float v) { return Math.abs(v) < 1e-18f ? 0 : v; }

    /** Stereo 8-line FDN with Householder feedback, pre-delay, input diffusion and frequency-dependent decay. */
    static final class Reverb {
        static final int[] ROOM = {1201, 1373, 1559, 1709, 1873, 2003, 2161, 2311};
        static final int[] HALL = {2111, 2473, 2797, 3203, 3571, 3863, 4217, 4603};
        final float[][] line = new float[8][];
        final int[] pos = new int[8];
        final float[] decay = new float[8], lowpass = new float[8];
        final float damping, outputScale;
        final float[] pre;
        int prePos;
        final Allpass diffuseA, diffuseB;
        float left, right, energy;
        private final float[] out = new float[8];
        /** Results of {@link #calibrate} (checked by tests/test_regressions.py): constants, so the first playback
         * never waits for a calibration run (0.9.7 computed them at first use, which could block for seconds). */
        static final float ROOM_SCALE = 0.41095164f, HALL_SCALE = 0.44094712f;

        Reverb(boolean hall) {
            this(hall, hall ? HALL_SCALE : ROOM_SCALE);
        }

        private Reverb(boolean hall, float scale) {
            int[] lengths = hall ? HALL : ROOM;
            double rt60 = hall ? 2.2 : 0.9; // seconds at mid frequencies
            for (int i = 0; i < 8; i++) {
                line[i] = new float[lengths[i]];
                decay[i] = (float) Math.pow(10, -3.0 * lengths[i] / (rt60 * RATE));
            }
            damping = hall ? .42f : .55f; // one-pole low-pass in the loop: highs die first
            pre = new float[(hall ? 24 : 9) * RATE / 1000];
            diffuseA = new Allpass(hall ? 211 : 142, .62f);
            diffuseB = new Allpass(hall ? 557 : 379, .6f);
            outputScale = scale;
        }

        private int hold;

        /** True while anything can still come out: pre-delay content or a decaying tail. */
        private double stored; // sum of squares of everything held in the delay lines
        private boolean cleared;

        boolean active() { return hold > 0 || stored > 1e-3; }

        void process(float input) {
            if (input != 0) hold = pre.length + 1024; else if (hold > 0) hold--;
            float x = pre[prePos];
            pre[prePos] = input;
            prePos = (prePos + 1) % pre.length;
            x = diffuseB.run(diffuseA.run(x));
            float[] out = this.out;
            float sum = 0;
            for (int i = 0; i < 8; i++) {
                float v = line[i][pos[i]];
                lowpass[i] = flush(lowpass[i] + damping * (v - lowpass[i]));
                out[i] = lowpass[i] * decay[i];
                sum += out[i];
            }
            float householder = sum * .25f; // 2/N for N=8: orthogonal, lossless mixing
            float e = 0;
            for (int i = 0; i < 8; i++) {
                float feed = flush(out[i] - householder + ((i & 1) == 0 ? x : -x));
                float old = line[i][pos[i]];
                stored += (double) feed * feed - (double) old * old;
                line[i][pos[i]] = feed;
                pos[i] = (pos[i] + 1) % line[i].length;
                e += feed * feed;
            }
            energy = e + Math.abs(input);
            if (stored < 1e-3 && hold == 0) { if (!cleared) { for (float[] l : line) java.util.Arrays.fill(l, 0f); java.util.Arrays.fill(lowpass, 0f); cleared = true; } stored = 0; } else cleared = false; // clear once, not every sample
            left = (out[0] - out[1] + out[2] - out[3] + out[4] + out[5] - out[6] - out[7]) * outputScale;
            right = (out[0] + out[1] - out[2] - out[3] + out[4] - out[5] + out[6] - out[7]) * outputScale;
        }

        /** Sets the return so steady white noise at 100 % send comes back 3 dB below the dry level. */
        static float calibrate(boolean hall) {
            Reverb probe = new Reverb(hall, 1f);
            double e = 0;
            int n = (int) (RATE * (hall ? 4.0 : 2.0));
            for (int i = 0; i < n; i++) {
                probe.process(i == 0 ? 1 : 0);
                e += probe.left * probe.left;
            }
            return (float) Math.sqrt(Math.pow(10, -0.3) / e);
        }
    }

    static final class Allpass {
        final float[] buffer;
        final float g;
        int pos;

        Allpass(int length, float g) {
            buffer = new float[length];
            this.g = g;
        }

        float run(float x) {
            float delayed = buffer[pos];
            float v = x + g * delayed;
            buffer[pos] = flush(v);
            pos = (pos + 1) % buffer.length;
            return delayed - g * v;
        }
    }

    /** Ping-pong delay: dotted eighth at the session tempo, band-limited repeats. */
    static final class PingPong {
        final float[] a = new float[RATE * 2], b = new float[RATE * 2];
        int pos;
        float hpA, hpB, lpA, lpB, left, right, level;
        static final float FEEDBACK = .42f, SEND = .62f;

        static int delayFrames(int bpm) {
            int tempo = bpm <= 0 ? 90 : bpm;
            return Math.max(RATE / 10, Math.min(RATE * 2 - 1, Math.round(RATE * 60f / tempo * .75f)));
        }

        private int hold;

        private double stored;
        private boolean cleared;

        boolean active() { return hold > 0 || stored > 1e-3; }

        void process(float input, int bpm) {
            int d = delayFrames(bpm);
            if (input != 0) hold = d + 1; else if (hold > 0) hold--;
            int read = (pos - d + a.length) % a.length;
            float outA = a[read], outB = b[read];
            // Feedback path: low cut ~150 Hz, high cut ~4.5 kHz, so repeats stay clear of the vocal.
            hpA += .0194f * (outA - hpA);
            hpB += .0194f * (outB - hpB);
            lpA += .45f * ((outA - hpA) - lpA);
            lpB += .45f * ((outB - hpB) - lpB);
            float na = flush(input * SEND + lpB * FEEDBACK), nb = flush(lpA * FEEDBACK);
            stored += (double) na * na + (double) nb * nb - (double) a[pos] * a[pos] - (double) b[pos] * b[pos];
            a[pos] = na;
            b[pos] = nb;
            pos = (pos + 1) % a.length;
            left = outA;
            right = outB;
            level = Math.abs(outA) + Math.abs(outB) + Math.abs(input);
            if (stored < 1e-3 && hold == 0) { if (!cleared) { java.util.Arrays.fill(a, 0f); java.util.Arrays.fill(b, 0f); hpA = hpB = lpA = lpB = 0; cleared = true; } stored = 0; } else cleared = false;
        }
    }

    /** Stereo-linked feed-forward compressor, -20 dBFS threshold, 6 dB soft knee, 10 ms / 150 ms. */
    static final class Compressor {
        static final float THRESHOLD_DB = -20, KNEE_DB = 6;
        static final float DETECT = (float) (1 - Math.exp(-1 / (0.005 * RATE)));
        static final float ATTACK = (float) (1 - Math.exp(-1 / (0.010 * RATE)));
        static final float RELEASE = (float) (1 - Math.exp(-1 / (0.150 * RATE)));
        float meanSquare, reductionDb, gain = 1;

        void process(float l, float r, float ratio) {
            float peak = Math.max(l * l, r * r) / (32768f * 32768f);
            meanSquare = flush(meanSquare + DETECT * (peak - meanSquare));
            float level = 10 * (float) Math.log10(meanSquare + 1e-12f);
            float target = staticReduction(level, ratio);
            reductionDb = flush(reductionDb + (target - reductionDb) * (target > reductionDb ? ATTACK : RELEASE));
            gain = (float) Math.pow(10, -reductionDb / 20);
        }

        /** Gain reduction (positive dB) for a detector level, standard soft-knee curve. */
        static float staticReduction(float levelDb, float ratio) {
            float over = levelDb - THRESHOLD_DB;
            float slope = 1 - 1 / ratio;
            if (over <= -KNEE_DB / 2) return 0;
            if (over >= KNEE_DB / 2) return over * slope;
            float x = over + KNEE_DB / 2;
            return slope * x * x / (2 * KNEE_DB);
        }
    }

    /** RBJ shelving filter. */
    static final class Shelf {
        final float b0, b1, b2, a1, a2;
        float z1, z2;

        private Shelf(double b0, double b1, double b2, double a0, double a1, double a2) {
            this.b0 = (float) (b0 / a0); this.b1 = (float) (b1 / a0); this.b2 = (float) (b2 / a0);
            this.a1 = (float) (a1 / a0); this.a2 = (float) (a2 / a0);
        }

        static Shelf low(double hz, double db) { return make(hz, db, true); }

        static Shelf high(double hz, double db) { return make(hz, db, false); }

        private static Shelf make(double hz, double db, boolean low) {
            double A = Math.pow(10, db / 40), w = 2 * Math.PI * hz / RATE, cos = Math.cos(w);
            double alpha = Math.sin(w) / 2 * Math.sqrt(2), s = 2 * Math.sqrt(A) * alpha;
            if (low) return new Shelf(A * ((A + 1) - (A - 1) * cos + s), 2 * A * ((A - 1) - (A + 1) * cos), A * ((A + 1) - (A - 1) * cos - s),
                    (A + 1) + (A - 1) * cos + s, -2 * ((A - 1) + (A + 1) * cos), (A + 1) + (A - 1) * cos - s);
            return new Shelf(A * ((A + 1) + (A - 1) * cos + s), -2 * A * ((A - 1) + (A + 1) * cos), A * ((A + 1) + (A - 1) * cos - s),
                    (A + 1) - (A - 1) * cos + s, 2 * ((A - 1) - (A + 1) * cos), (A + 1) - (A - 1) * cos - s);
        }

        float run(float x) {
            float y = b0 * x + z1;
            z1 = flush(b1 * x - a1 * y + z2);
            z2 = flush(b2 * x - a2 * y);
            return y;
        }
    }
}
