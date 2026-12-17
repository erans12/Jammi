package com.jammi.studio;

import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioTrack;

/**
 * 0.11 sprint, Bluetooth timing. Keeps one silent media stream playing to Bluetooth headphones while Jammi is on
 * screen, so Android never puts the Bluetooth output to standby between the Headphone sync measurement, the
 * metronome and the takes.
 *
 * Why: the headphone delay that AudioTrack timestamps do not report (the earbuds' own buffer) is set when a
 * Bluetooth stream starts. Every take opened a new stream after seconds of silence, so it could start with a
 * different delay than the one Headphone sync measured. Owner's Redmi Buds 6 Play: two measurements 23 s apart
 * gave -5.9 ms and +77.7 ms (the acoustic total changed by 72 ms). With one continuous stream every take plays
 * through the same stream state as the measurement.
 *
 * {@link #epoch} changes whenever the stream (re)starts; a calibration measured in another epoch is "stale" for
 * Bluetooth. Silence only: never audible, never requests audio focus, released when Jammi leaves the screen (sync1: not
 * while Jammi's own save picker or share sheet is in front, for at most 10 min; MainActivity.onStop decides).
 */
final class OutputKeepAlive {
    private AudioTrack track;
    private Thread thread;
    private volatile boolean running;
    /** Incremented on every (re)start; 0 = never started. */
    volatile int epoch;
    volatile int deviceId = -1;
    volatile long startedMs;
    volatile String lastStop = "never started";
    /** Start and stop run here, one at a time: never on the main thread (stop waits up to 300 ms for the writer). */
    private final java.util.concurrent.ExecutorService worker = java.util.concurrent.Executors.newSingleThreadExecutor(r -> new Thread(r, "Jammi-bt-keepalive-control"));

    /** sync1: identifies this app process, so a stream saved with a take never matches a stream of a later launch. */
    static final String PROCESS = Long.toHexString(new java.security.SecureRandom().nextLong());

    /** sync1: the stream playing to {@code d} now ("process:epoch"), or "" when no keep-alive stream plays to it. */
    String streamId(AudioDeviceInfo d) { int e = epoch; return holds(d, e) ? PROCESS + ":" + e : ""; }

    /** Outputs whose start-up delay is set by the remote device (Bluetooth classic media and LE Audio). */
    static boolean needed(AudioDeviceInfo d) {
        if (d == null) return false;
        int t = d.getType();
        return t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == AudioDeviceInfo.TYPE_BLE_HEADSET || t == AudioDeviceInfo.TYPE_BLE_SPEAKER || t == AudioDeviceInfo.TYPE_HEARING_AID;
    }

    /** True while the silent stream is playing to {@code d} in the given epoch. */
    boolean holds(AudioDeviceInfo d, int calibrationEpoch) {
        return running && d != null && d.getId() == deviceId && calibrationEpoch == epoch && epoch > 0;
    }

    boolean running() { return running; }

    /** Starts (or keeps) the silent stream for {@code out} in the background; stops it for any non-Bluetooth output. */
    void ensure(AudioDeviceInfo out, String why) { worker.execute(() -> ensureNow(out, why)); }

    /** Releases the silent stream in the background (Jammi left the screen, headset microphone selected). */
    void stop(String why) { worker.execute(() -> stopNow(why)); }

    /** Waits until earlier ensure/stop requests ran (tests, calibration start). */
    void settle(long timeoutMs) {
        try { worker.submit(() -> {}).get(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS); } catch (Exception ignored) {}
    }

    /** Starts (or keeps) the silent stream for {@code out}; stops it for any non-Bluetooth output. Never throws. */
    synchronized void ensureNow(AudioDeviceInfo out, String why) {
        if (!needed(out)) { stopNow(out == null ? "no headphones" : "not Bluetooth"); return; }
        if (running && out.getId() == deviceId && thread != null && thread.isAlive()) return;
        stopNow("restart for " + why);
        try {
            int min = AudioTrack.getMinBufferSize(48000, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
            final AudioTrack at = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(48000).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                    .setBufferSizeInBytes(Math.max(min * 2, 48000 / 10 * 4)).setTransferMode(AudioTrack.MODE_STREAM).build();
            if (!at.setPreferredDevice(out)) { at.release(); Diag.log("sync", "keepalive-failed", "why", why, "error", "preferred device refused"); return; }
            at.play();
            track = at;
            deviceId = out.getId();
            running = true;
            epoch++;
            startedMs = System.currentTimeMillis();
            final int myEpoch = epoch;
            at.addOnRoutingChangedListener(router -> {
                AudioDeviceInfo now = router.getRoutedDevice();
                if (now == null || now.getId() != out.getId()) {
                    Diag.log("sync", "keepalive-rerouted", "epoch", myEpoch, "to", now == null ? null : now.getProductName() + " type " + now.getType());
                    // Only this stream: a late callback of an earlier stream must not stop its successor.
                    worker.execute(() -> { synchronized (OutputKeepAlive.this) { if (epoch == myEpoch && track == at) stopNow("output rerouted"); } });
                }
            }, new android.os.Handler(android.os.Looper.getMainLooper()));
            thread = new Thread(() -> {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
                short[] silence = new short[960 * 2];
                try {
                    while (running && track == at) {
                        int n = at.write(silence, 0, silence.length, AudioTrack.WRITE_BLOCKING);
                        if (n < 0) throw new IllegalStateException("write " + n);
                    }
                } catch (Throwable t) {
                    Diag.log("sync", "keepalive-lost", "epoch", myEpoch, "error", String.valueOf(t));
                    synchronized (OutputKeepAlive.this) { if (track == at) running = false; }
                }
            }, "Jammi-bt-keepalive");
            thread.start();
            Diag.log("sync", "keepalive-started", "epoch", epoch, "device", out.getProductName() + " type " + out.getType(), "why", why, "bufferFrames", at.getBufferSizeInFrames());
        } catch (Throwable t) {
            running = false;
            Diag.log("sync", "keepalive-failed", "why", why, "error", String.valueOf(t));
        }
    }

    synchronized void stopNow(String why) {
        AudioTrack at = track;
        boolean was = running;
        running = false;
        track = null;
        if (at != null) {
            // stop() interrupts a blocking write at once, so the join below is short.
            try { at.stop(); } catch (Throwable ignored) {}
            Thread t = thread;
            if (t != null) try { t.join(300); } catch (InterruptedException ignored) {}
            try { at.release(); } catch (Throwable ignored) {}
        }
        thread = null;
        if (was) {
            lastStop = why;
            Diag.log("sync", "keepalive-stopped", "epoch", epoch, "why", why, "ranMs", System.currentTimeMillis() - startedMs);
        }
    }
}
