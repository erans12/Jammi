package com.jammi.studio;
/** 0.9.6 behaviour, reproduced exactly from MainActivity.mix() / startPlayback() of that version. */
final class ExportPath {
    static final String VERSION = "0.9.6";
    static short[] export(LiveMixer.Source[] tracks, int frames, String preset, float amount, int bpm) {
        LiveMixer m = new LiveMixer(tracks);
        short[] out = new short[frames * 2];
        for (int f = 0; f < frames; f++) {
            m.render(f, preset, amount);
            out[f * 2] = (short) Math.round(m.left);
            out[f * 2 + 1] = (short) Math.round(m.right);
        }
        return out;
    }
    /** Headphone output while overdubbing with the click on (default click level 0.8). */
    static short[] monitor(LiveMixer.Source[] tracks, int frames, int bpm) {
        LiveMixer m = new LiveMixer(tracks);
        short[] out = new short[frames];
        for (int f = 0; f < frames; f++) {
            m.render(f, "Dry", 0);
            float click = ClickTrack.sample(f, bpm, 4, .8f);
            out[f] = (short) Math.max(-32767, Math.min(32767, Math.round(m.left * .3f + click)));
        }
        return out;
    }
    static short[] monitorBackingOnly(LiveMixer.Source[] tracks, int frames) {
        LiveMixer m = new LiveMixer(tracks);
        short[] out = new short[frames];
        for (int f = 0; f < frames; f++) { m.render(f, "Dry", 0); out[f] = (short) Math.round(m.left * .3f); }
        return out;
    }
    static short[] monitorClickOnly(int frames, int bpm) {
        short[] out = new short[frames];
        for (int f = 0; f < frames; f++) out[f] = (short) Math.round(ClickTrack.sample(f, bpm, 4, .8f));
        return out;
    }
    /** 0.9.6 keeps one offset from the first 32 timestamps: no rate estimate. */
    static double estimatedScale(long[][] observations) { return 1.0; }
    static int maxTakeSeconds() { return 180; }
    /** 0.9.6 loads every take into the heap and renders the mix into one array before writing the WAV. */
    static long exportWithHeap(java.io.File[] takes, int frames) throws Exception {
        java.util.ArrayList<short[]> loaded = new java.util.ArrayList<>();
        LiveMixer.Source[] src = new LiveMixer.Source[takes.length];
        for (int i = 0; i < takes.length; i++) {
            byte[] bytes = java.nio.file.Files.readAllBytes(takes[i].toPath());
            short[] d = new short[bytes.length / 2];
            java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(d);
            final short[] data = d;
            loaded.add(data);
            src[i] = new LiveMixer.Source() { public short[] pcm() { return data; } public float gain() { return .5f; } public boolean muted() { return false; } public int offsetMs() { return 0; } };
        }
        short[] mix = export(src, frames, "Hall", .5f, 100);
        byte[] wav = new byte[44 + mix.length * 2];
        return wav.length + loaded.size();
    }
}
