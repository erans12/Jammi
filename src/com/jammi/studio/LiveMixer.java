package com.jammi.studio;

/**
 * Stereo mixer shared by playback, overdubbing and offline export. Unity gain staging: a centred track at
 * gain 1.0 reaches each channel at its recorded level; sends feed one shared reverb bus.
 */
final class LiveMixer {
    interface Source {
        /** Legacy array access; sources may implement {@link #audio()} instead. */
        default short[] pcm() { return null; }

        default Pcm audio() {
            short[] p = pcm();
            return p == null ? Pcm.EMPTY : Pcm.of(p);
        }

        float gain();

        boolean muted();

        int offsetMs();

        default float pan() { return 0; }

        default float reverb() { return 0; }

        /** Jammi Smart Mix: when true the mixer adds position pan and a static balance gain (nothing else). */
        default boolean smart() { return false; }

        default float smartPan() { return 0; }

        default float smartGainDb() { return 0; }

        default double loudnessLufs() { return Double.NaN; }

        default double noiseFloorDb() { return Double.NaN; }
    }

    final Source[] tracks;
    final Pcm[] audio;
    final float[] gains, pans;
    final StudioAudio bus = new StudioAudio();
    float left, right;
    int bpm = 90;

    LiveMixer(Source[] tracks) {
        this.tracks = tracks;
        audio = new Pcm[tracks.length];
        gains = new float[tracks.length];
        pans = new float[tracks.length];
        for (int i = 0; i < tracks.length; i++) {
            audio[i] = tracks[i].audio();
            gains[i] = targetGain(tracks[i]);
            pans[i] = targetPan(tracks[i]);
        }
    }

    static float clampPan(float p) { return Math.max(-1, Math.min(1, p)); }

    static float targetGain(Source t) {
        if (t.muted()) return 0;
        return t.smart() ? t.gain() * (float) Math.pow(10, t.smartGainDb() / 20) : t.gain();
    }

    /** A manual pan always wins; otherwise Smart Mix places the take where it is in the picture. */
    static float targetPan(Source t) {
        float manual = clampPan(t.pan());
        return t.smart() && Math.abs(manual) < 0.01f ? clampPan(t.smartPan()) : manual;
    }

    void render(long frame, String preset, float amount) {
        float sumL = 0, sumR = 0, send = 0;
        for (int k = 0; k < tracks.length; k++) {
            Source t = tracks[k];
            gains[k] += (targetGain(t) - gains[k]) * .002f;
            pans[k] += (targetPan(t) - pans[k]) * .002f;
            long index = frame - t.offsetMs() * 48L;
            Pcm pcm = audio[k];
            if (index < 0 || index >= pcm.length() || gains[k] == 0) continue;
            float value = pcm.get((int) index) * gains[k];
            // Constant-power pan normalised to unity in the centre (+3 dB on one side when hard panned).
            double angle = (pans[k] + 1) * Math.PI / 4;
            sumL += value * (float) (Math.cos(angle) * Math.sqrt(2));
            sumR += value * (float) (Math.sin(angle) * Math.sqrt(2));
            // Only the musician's own reverb setting feeds the reverb bus (no automatic room since the 0.11 sprint).
            float amountSend = Math.max(0, Math.min(1, t.reverb()));
            if (amountSend > 0) send += value * amountSend;
        }
        bus.bpm = bpm;
        bus.process(sumL, sumR, send, preset, amount);
        left = bus.left;
        right = bus.right;
    }

    float sample(long frame, String preset, float amount) {
        render(frame, preset, amount);
        return (left + right) * .5f;
    }
}
