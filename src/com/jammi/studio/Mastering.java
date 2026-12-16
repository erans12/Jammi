package com.jammi.studio;

import java.util.function.BooleanSupplier;

/**
 * Export mastering: measure the finished mix (BS.1770 loudness and true peak), choose one static gain
 * toward -14 LUFS without squashing dynamics, then a true-peak lookahead limiter at -1 dBTP and TPDF
 * dither to 16 bit. Nothing is time-varying except the limiter, so the musical balance stays intact.
 * Very dynamic material (raw vocal with 20 dB peak-to-loudness) stops a few dB short of -14 LUFS rather than
 * being squashed: at most 6 dB of limiting on the loudest 5 % of passages, 10 dB on the single highest peak.
 */
final class Mastering {
    static final double TARGET_LUFS = -14, CEILING_DBTP = -1.0;
    static final double LIMITER_CEILING_DBTP = -1.3; // margin for 16-bit rounding, dither and AAC
    static final double TYPICAL_LIMIT_DB = 6, MAX_LIMIT_DB = 10, MAX_BOOST_DB = 30;

    /** A restartable source of 48 kHz stereo frames in 16-bit units (unclipped floats). */
    interface Renderer {
        long frames();

        void start();

        void next(float[] stereo);
    }

    static final class Plan {
        double inputLufs, inputTruePeakDb, loudPeakDb, loudWindowDb, gainDb, expectedLufs;
        /** Filled while the mastered stream is read (sprint diagnostics): how much the limiter really did. */
        volatile long framesOut, limitedFrames, limited3dbFrames;
        volatile float limiterMinGain = 1;

        String limiterSummary() {
            return String.format(java.util.Locale.US, "limiter: %.2f %% of frames below -1 dB, %.2f %% below -3 dB, deepest %.1f dB",
                    framesOut == 0 ? 0 : 100.0 * limitedFrames / framesOut, framesOut == 0 ? 0 : 100.0 * limited3dbFrames / framesOut,
                    20 * Math.log10(Math.max(1e-6, limiterMinGain)));
        }

        public String toString() {
            return String.format(java.util.Locale.US, "in %.1f LUFS / %.1f dBTP, gain %+.1f dB -> ~%.1f LUFS",
                    inputLufs, inputTruePeakDb, gainDb, expectedLufs);
        }
    }



    static Plan analyze(Renderer source, BooleanSupplier cancelled) throws java.io.IOException {
        return measure(source, cancelled);
    }

    private static Plan measure(Renderer source, BooleanSupplier cancelled) throws java.io.IOException {
        Loudness meter = new Loudness();
        float[] frame = new float[2];
        source.start();
        long frames = source.frames();
        for (long f = 0; f < frames; f++) {
            if ((f & 0xffff) == 0 && cancelled.getAsBoolean()) throw new java.io.IOException("Export cancelled");
            source.next(frame);
            meter.add(frame[0], frame[1]);
        }
        Plan plan = new Plan();
        plan.inputLufs = meter.integrated();
        plan.inputTruePeakDb = meter.truePeakDb();
        plan.loudPeakDb = meter.peakPercentileDb(0.05);
        plan.loudWindowDb = meter.loudnessPercentile(0.05) + 0.691;
        if (Double.isInfinite(plan.inputLufs)) {
            plan.gainDb = 0;
            plan.expectedLufs = plan.inputLufs;
            return plan;
        }
        double gain = Math.min(MAX_BOOST_DB, TARGET_LUFS - plan.inputLufs);
        // Protect dynamics: the loudest 5 % of passages may be limited by at most TYPICAL_LIMIT_DB and
        // the single highest peak by at most MAX_LIMIT_DB. If the target needs more, stay quieter.
        gain = Math.min(gain, LIMITER_CEILING_DBTP + TYPICAL_LIMIT_DB - plan.loudPeakDb);
        gain = Math.min(gain, LIMITER_CEILING_DBTP + MAX_LIMIT_DB - plan.inputTruePeakDb);
        plan.gainDb = gain;
        plan.expectedLufs = plan.inputLufs + gain;
        return plan;
    }

    /** Streams the mastered result; the source is re-rendered, so memory use is constant. */
    static PcmStream render(final Renderer source, final Plan plan) {
        final float gain = (float) Math.pow(10, plan.gainDb / 20);
        final TruePeakLimiter limiter = new TruePeakLimiter(LIMITER_CEILING_DBTP, 120);
        source.start();
        return new PcmStream() {
            final float[] frame = new float[2];
            final long total = source.frames();
            long produced, fed;
            int seed = 0x9e3779b9;

            public int channels() { return 2; }

            public long frames() { return total; }

            public int read(short[] destination, int maxFrames) {
                int n = 0;
                while (n < maxFrames && produced < total) {
                    if (fed < total) source.next(frame); else { frame[0] = 0; frame[1] = 0; }
                    fed++;
                    limiter.process(frame[0] * gain, frame[1] * gain);
                    if (fed <= TruePeakLimiter.LATENCY) continue;
                    float g = limiter.gain;
                    if (g < 0.891f) plan.limitedFrames++;
                    if (g < 0.708f) plan.limited3dbFrames++;
                    if (g < plan.limiterMinGain) plan.limiterMinGain = g;
                    plan.framesOut++;
                    destination[n * 2] = quantize(limiter.left);
                    destination[n * 2 + 1] = quantize(limiter.right);
                    n++;
                    produced++;
                }
                return n;
            }

            short quantize(float v) {
                seed ^= seed << 13; seed ^= seed >>> 17; seed ^= seed << 5;
                float a = (seed & 0xffff) / 65536f;
                seed ^= seed << 13; seed ^= seed >>> 17; seed ^= seed << 5;
                float b = (seed & 0xffff) / 65536f;
                long q = Math.round(v + a - b); // TPDF, +-1 LSB
                return (short) Math.max(-32768, Math.min(32767, q));
            }
        };
    }

    /** Renderer for a project mix; a fresh mixer per pass gives identical, deterministic passes. */
    static Renderer mix(final LiveMixer.Source[] tracks, final long frames, final String preset, final float amount, final int bpm) {
        return new Renderer() {
            LiveMixer mixer;
            long position;

            public long frames() { return frames; }

            public void start() {
                mixer = new LiveMixer(tracks);
                mixer.bpm = bpm;
                position = 0;
            }

            public void next(float[] stereo) {
                mixer.render(position++, preset, amount);
                stereo[0] = mixer.left;
                stereo[1] = mixer.right;
            }
        };
    }

    /** A single take, centred, no effects: used for "this take" video exports. */
    static Renderer take(final Pcm pcm) {
        return new Renderer() {
            int position;

            public long frames() { return pcm.length(); }

            public void start() { position = 0; }

            public void next(float[] stereo) {
                float v = position < pcm.length() ? pcm.get(position) : 0;
                position++;
                stereo[0] = v;
                stereo[1] = v;
            }
        };
    }
}
