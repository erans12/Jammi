package com.jammi.studio;

/**
 * Stereo-linked brickwall limiter with 8x true-peak detection and lookahead. The gain curve reaches its
 * target before the peak arrives (sliding minimum + moving-average ramp), so it never clips and never
 * distorts with an instant gain step. Latency is fixed ({@link #LATENCY} frames) and compensated by callers.
 */
final class TruePeakLimiter {
    static final int LOOKAHEAD = 64; // 1.33 ms attack ramp
    /** Gain is held flat across the interpolation span (+-SPAN samples) so gain changes cannot create new
     * inter-sample peaks next to a limited one. */
    static final int SPAN = 8;
    static final int WINDOW = LOOKAHEAD + 2 * SPAN;
    static final int STAGE_LATENCY = LOOKAHEAD + SPAN + Loudness.TruePeak.DELAY;
    static final int LATENCY = 2 * STAGE_LATENCY;
    /** Two identical stages in series: the second catches the small inter-sample overshoot that fast gain
     * changes in the first can create on very dense material. */
    private final Stage first, second;
    float left, right, gain = 1, minGain = 1;

    TruePeakLimiter(double ceilingDbTp, double releaseMs) {
        first = new Stage(ceilingDbTp, releaseMs);
        second = new Stage(ceilingDbTp, releaseMs);
    }

    void process(float inLeft, float inRight) {
        first.process(inLeft, inRight);
        second.process(first.left, first.right);
        left = second.left;
        right = second.right;
        gain = first.gain * second.gain;
        minGain = Math.min(minGain, gain);
    }

    static final class Stage {
    private static final int AUDIO = STAGE_LATENCY + 1;

    private final float ceiling;
    private final float release;
    private final Loudness.TruePeak detectLeft = new Loudness.TruePeak(), detectRight = new Loudness.TruePeak();
    private final float[] delayLeft = new float[AUDIO], delayRight = new float[AUDIO];
    private int audioWrite;
    // Sliding-window minimum of required gain (monotonic deque in a ring).
    private final float[] dequeValue = new float[WINDOW + 2];
    private final long[] dequeIndex = new long[WINDOW + 2];
    private int head, tail;
    private long index;
    private double envelope = 1, sum = LOOKAHEAD;
    private final double[] ramp = new double[LOOKAHEAD];
    private int rampWrite;
    float left, right, gain = 1, minGain = 1;

        /** @param ceilingDbTp output true-peak ceiling relative to 16-bit full scale. */
        Stage(double ceilingDbTp, double releaseMs) {
        ceiling = (float) (32768 * Math.pow(10, ceilingDbTp / 20));
        release = (float) (1 - Math.exp(-1 / (releaseMs * 0.001 * 48000)));
        java.util.Arrays.fill(ramp, 1.0);
    }

    void process(float inLeft, float inRight) {
        delayLeft[audioWrite] = inLeft;
        delayRight[audioWrite] = inRight;
        audioWrite = (audioWrite + 1) % AUDIO;
        float peak = Math.max(detectLeft.next(inLeft), detectRight.next(inRight));
        float required = peak > ceiling ? ceiling / peak : 1f;
        // Sliding minimum over WINDOW + 1 detection positions.
        while (tail != head && dequeValue[(tail - 1 + dequeValue.length) % dequeValue.length] >= required)
            tail = (tail - 1 + dequeValue.length) % dequeValue.length;
        dequeValue[tail] = required;
        dequeIndex[tail] = index;
        tail = (tail + 1) % dequeValue.length;
        while (dequeIndex[head] <= index - WINDOW - 1) head = (head + 1) % dequeValue.length;
        float windowMin = dequeValue[head];
        index++;
        envelope = windowMin < envelope ? windowMin : envelope + (windowMin - envelope) * release;
        sum += envelope - ramp[rampWrite];
        ramp[rampWrite] = envelope;
        rampWrite = (rampWrite + 1) % LOOKAHEAD;
        gain = (float) Math.min(1.0, sum / LOOKAHEAD);
        minGain = Math.min(minGain, gain);
        left = delayLeft[audioWrite] * gain; // oldest sample = LATENCY frames ago
        right = delayRight[audioWrite] * gain;
    }
}
}
