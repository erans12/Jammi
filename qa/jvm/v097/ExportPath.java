package com.jammi.studio;
/** 0.9.7 export / monitor path: the same calls MainActivity makes. */
final class ExportPath {
    static final String VERSION = "0.9.7";
    static short[] export(LiveMixer.Source[] tracks, int frames, String preset, float amount, int bpm) {
        try {
            Mastering.Renderer r = Mastering.mix(tracks, frames, preset, amount, bpm);
            PcmStream s = Mastering.render(r, Mastering.analyze(r, () -> false));
            short[] out = new short[frames * 2];
            short[] block = new short[8192];
            int at = 0, n;
            while ((n = s.read(block, 4096)) > 0) { System.arraycopy(block, 0, out, at * 2, n * 2); at += n; }
            return out;
        } catch (java.io.IOException e) { throw new RuntimeException(e); }
    }
    static short[] monitor(LiveMixer.Source[] tracks, int frames, int bpm) {
        LiveMixer m = new LiveMixer(tracks);
        MonitorMix mon = new MonitorMix();
        short[] out = new short[frames];
        for (int f = 0; f < frames + MonitorMix.LATENCY; f++) {
            m.render(f, "Dry", 0);
            mon.mix(m.left, m.right, ClickTrack.sample(f, bpm, 4, 1f));
            int o = f - MonitorMix.LATENCY;
            if (o >= 0) out[o] = mon.left();
        }
        return out;
    }
    static short[] monitorBackingOnly(LiveMixer.Source[] tracks, int frames) {
        LiveMixer m = new LiveMixer(tracks);
        MonitorMix mon = new MonitorMix();
        mon.click = 0;
        short[] out = new short[frames];
        for (int f = 0; f < frames + MonitorMix.LATENCY; f++) {
            m.render(f, "Dry", 0);
            mon.mix(m.left, m.right, 0);
            int o = f - MonitorMix.LATENCY;
            if (o >= 0) out[o] = mon.left();
        }
        return out;
    }
    static short[] monitorClickOnly(int frames, int bpm) {
        MonitorMix mon = new MonitorMix();
        short[] out = new short[frames];
        for (int f = 0; f < frames + MonitorMix.LATENCY; f++) {
            mon.mix(0, 0, ClickTrack.sample(f, bpm, 4, 1f));
            int o = f - MonitorMix.LATENCY;
            if (o >= 0) out[o] = mon.left();
        }
        return out;
    }
    static double estimatedScale(long[][] observations) {
        DriftEstimate d = new DriftEstimate();
        for (long[] o : observations) d.add(o[0], o[1]);
        return d.videoScale();
    }
    static int maxTakeSeconds() { return Storage.MAX_TAKE_MINUTES * 60; }
    static long exportWithHeap(java.io.File[] takes, int frames) throws Exception {
        LiveMixer.Source[] src = new LiveMixer.Source[takes.length];
        for (int i = 0; i < takes.length; i++) {
            final Pcm p = Pcm.map(takes[i], 0);
            src[i] = new LiveMixer.Source() { public Pcm audio() { return p; } public float gain() { return .5f; } public boolean muted() { return false; } public int offsetMs() { return 0; } };
        }
        Mastering.Renderer r = Mastering.mix(src, frames, "Hall", .5f, 100);
        java.io.File wav = java.io.File.createTempFile("jammi-qa", ".wav");
        try (java.io.OutputStream o = new java.io.BufferedOutputStream(new java.io.FileOutputStream(wav), 1 << 16)) {
            Wav.write(Mastering.render(r, Mastering.analyze(r, () -> false)), o);
        }
        long len = wav.length();
        wav.delete();
        return len;
    }
}
