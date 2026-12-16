package com.jammi.studio;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.opengl.GLES20;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.Surface;
import android.view.TextureView;
import android.widget.FrameLayout;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Live preview built on the export pipeline: one TextureView, one GL context, one MediaCodec decoder per take
 * (MediaExtractor -> decoder surface -> the export shader via {@link SessionExport#drawClip}). The session clock
 * (the AudioTrack position while audio plays) decides which frame every take shows; late frames update the texture only,
 * early frames are held, and a jump backwards or far ahead seeks the decoder. Replaces one MediaPlayer per take
 * plus SEEK_CLOSEST re-seeks (0.9.8), which failed on the owner's phone while export of the same files worked.
 */
final class StageCompositor implements TextureView.SurfaceTextureListener {
    /** Session time in ms, or {@link #IDLE} when nothing drives the picture (overlay loops, review holds). */
    interface Clock { long sessionMs(); }
    interface Failure { void failed(String why); }
    static final long IDLE = Long.MIN_VALUE;

    final TextureView view;
    final File dir;
    final boolean overlay, shared, mirror;
    final float[] cuts;
    final Clock clock;
    final String mode;
    /** Takes with a usable video, in slot order; same meaning as in SessionVisuals (used by the QA harness). */
    final ArrayList<MainActivity.Take> clips = new ArrayList<>();
    final List<Boolean> ready = Collections.synchronizedList(new ArrayList<>());
    final long[] positionMs;
    /** Video duration of each clip in ms (0 until its decoder opens), for the QA harness. */
    final long[] durationMs;
    final long created = SystemClock.elapsedRealtime();
    volatile boolean closed = false;
    volatile Failure onFailure;
    volatile String status = "starting";
    volatile int framesDrawn = 0, seeks = 0, decoderErrors = 0, latchWaits = 0;
    /** Time spent per drawn frame (ns, summed): decoding, drawing, handing the frame to the view. */
    long decodeNs, drawNs, swapNs;
    volatile int idleFrames = 0;
    /** 0.10.1: frames and time while the clock runs (playback/recording), separate from the idle overlay. */
    volatile int activeFrames = 0;
    volatile long activeMs = 0, activeSince = -1;
    /** Sprint P1: playback after every visible take shows a picture (start-up excluded), frames whose picture lags its target by more than two video frames, and the longest gap between drawn frames. */
    volatile int steadyFrames = 0, lateFrames = 0;
    volatile long steadyMs = 0, steadySince = -1, worstLateMs = 0, worstGapMs = 0;
    String steadyFps() { long ms = steadyMs + (steadySince >= 0 ? SystemClock.elapsedRealtime() - steadySince : 0); return ms < 500 ? "n/a" : String.valueOf(Math.round(steadyFrames * 10000.0 / ms) / 10.0); }
    String activeFps() { long ms = activeMs + (activeSince >= 0 ? SystemClock.elapsedRealtime() - activeSince : 0); return ms < 500 ? "n/a" : String.valueOf(Math.round(activeFrames * 10000.0 / ms) / 10.0); }
    String timing() { int n = Math.max(1, framesDrawn); return String.format(java.util.Locale.US, "decode %.1f ms, draw %.1f ms, swap %.1f ms per frame", decodeNs / 1e6 / n, drawNs / 1e6 / n, swapNs / 1e6 / n); }
    private final Object lock = new Object();
    private SurfaceTexture texture;
    private int width, height;
    private boolean released = true;
    private Thread thread;
    /** Last drawn export frame inside the view (x, y from the bottom, width, height) — the QA harness compares it with the export. */
    volatile int[] frame = new int[4];

    StageCompositor(Context context, FrameLayout host, File dir, ArrayList<MainActivity.Take> takes, boolean overlay, boolean shared, float[] cuts, boolean mirror, Clock clock) {
        this.dir = dir;
        this.overlay = overlay;
        this.shared = shared;
        this.cuts = cuts.clone();
        this.mirror = mirror;
        this.clock = clock;
        this.mode = overlay ? "overlay" : "review";
        for (MainActivity.Take t : takes) {
            if (t.archived || t.excluded) continue;
            if (t.video.isEmpty()) { Diag.log("composition", "take-without-video", "name", t.name); continue; }
            File vf = new File(dir, t.video);
            if (!vf.exists() || vf.length() < 1024) { Diag.log("composition", "video-file-missing", "name", t.name, "file", t.video, "bytes", vf.length()); continue; }
            clips.add(t);
            ready.add(false);
        }
        Collections.sort(clips, (a, b) -> Integer.compare(a.sceneSlot, b.sceneSlot));
        positionMs = new long[clips.size()];
        durationMs = new long[clips.size()];
        java.util.Arrays.fill(positionMs, -1);
        view = new TextureView(context);
        view.setOpaque(!overlay);
        view.setSurfaceTextureListener(this);
        // Overlay sits just above the camera view when there is one; an empty stage (no camera view) must not throw.
        host.addView(view, overlay ? Math.min(1, host.getChildCount()) : 0, new FrameLayout.LayoutParams(-1, -1));
        Diag.log("composition", "compositor", "mode", mode, "clips", clips.size(), "shared", shared, "mirror", mirror);
        thread = new Thread(this::run, "Jammi-stage-" + mode);
        thread.start();
    }

    long since() { return SystemClock.elapsedRealtime() - created; }

    /** Current video position of each clip in ms (-1 before its first frame). */
    long[] positions() { synchronized (positionMs) { return positionMs.clone(); } }

    boolean allReady() { if (clips.isEmpty()) return false; for (int i = 0; i < ready.size(); i++) if (!ready.get(i)) return false; return true; }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) { synchronized (lock) { texture = s; width = w; height = h; released = false; lock.notifyAll(); } }

    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) { synchronized (lock) { width = w; height = h; } }

    /** The render thread must stop drawing into the surface before Android destroys it (0.9.8 kept a player bound to a destroyed surface). */
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) {
        synchronized (lock) {
            texture = null;
            lock.notifyAll();
            long until = SystemClock.elapsedRealtime() + 1000;
            while (!released && SystemClock.elapsedRealtime() < until) try { lock.wait(50); } catch (InterruptedException e) { break; }
        }
        Diag.log("composition", "surface-destroyed", "mode", mode, "closed", closed, "ms", since());
        return true;
    }

    @Override public void onSurfaceTextureUpdated(SurfaceTexture s) {}

    void close() {
        if (closed) return;
        closed = true;
        synchronized (lock) { lock.notifyAll(); }
        Thread t = thread;
        if (t != null) try { t.join(1500); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        if (t != null && t.isAlive()) Diag.log("composition", "close-timeout", "mode", mode, "ms", since(), "status", status);
        if (view.getParent() instanceof android.view.ViewGroup) ((android.view.ViewGroup) view.getParent()).removeView(view);
        Diag.log("composition", "visuals-closed", "mode", mode, "ms", since(), "frames", framesDrawn, "fps", Math.round(framesDrawn * 10000.0 / Math.max(1, since())) / 10.0, "activeFrames", activeFrames, "activeFps", activeFps(), "steadyFrames", steadyFrames, "steadyFps", steadyFps(), "lateFrames", lateFrames, "worstLateMs", worstLateMs, "worstGapMs", worstGapMs, "idleFrames", framesDrawn - activeFrames, "timing", timing(), "unchangedSkipped", idleFrames, "seeks", seeks, "decoderErrors", decoderErrors, "latchWaits", latchWaits, "status", status);
    }

    private void run() {
        HandlerThread callbacks = new HandlerThread("Jammi-stage-frames");
        callbacks.start();
        try {
            while (!closed) {
                SurfaceTexture st;
                synchronized (lock) {
                    while (!closed && texture == null) lock.wait(200);
                    if (closed) break;
                    st = texture;
                }
                session(st, new Handler(callbacks.getLooper()));
            }
        } catch (Throwable t) {
            fail("preview stopped: " + t);
            Diag.error("composition", "compositor-failed", t, "mode", mode);
        } finally {
            callbacks.quitSafely();
            synchronized (lock) { released = true; lock.notifyAll(); }
        }
    }

    /** One GL session on one surface: open decoders, draw at ~30 fps until the surface goes away or close(). */
    private void session(SurfaceTexture st, Handler handler) throws Exception {
        Surface surface = new Surface(st);
        SessionExport.GL gl = null;
        SessionExport.Clip[] live = new SessionExport.Clip[clips.size()];
        try {
            gl = new SessionExport.GL(surface);
            int opened = 0;
            for (int i = 0; i < clips.size(); i++) {
                MainActivity.Take t = clips.get(i);
                SessionExport.Clip c = new SessionExport.Clip();
                try {
                    c.open(new File(dir, t.video), t, handler);
                    live[i] = c;
                    durationMs[i] = c.duration / 1000;
                    opened++;
                    Diag.log("composition", "decoder-open", "name", t.name, "mode", mode, "size", c.width + "x" + c.height, "ms", since());
                } catch (Exception e) {
                    decoderErrors++;
                    c.close();
                    Diag.error("composition", "decoder-unavailable", e, "name", t.name, "mode", mode, "opened", opened, "of", clips.size());
                }
            }
            status = opened == clips.size() ? "playing" : "decoders " + opened + "/" + clips.size();
            boolean[] slowReported = new boolean[live.length], stallReported = new boolean[live.length];
            long[] lastShown = new long[live.length], lastMoveMs = new long[live.length];
            int stallReports = 0;
            java.util.Arrays.fill(lastShown, Long.MIN_VALUE);
            long lastHeld = 0, lastDrawnMs = Long.MIN_VALUE, lastSteadyDraw = 0;
            int lastW = -1, lastH = -1;
            int idleReports = 0;
            while (!closed) {
                int w, h;
                synchronized (lock) { if (texture != st) break; w = width; h = height; }
                long frameStart = SystemClock.elapsedRealtime();
                long ms = clock.sessionMs();
                boolean active = ms != IDLE;
                if (active && activeSince < 0) activeSince = frameStart; else if (!active && activeSince >= 0) { activeMs += frameStart - activeSince; activeSince = -1; }
                // Idle (nothing playing or recording): hold the current pictures, as 0.9.9's paused players did; no decoding while the camera waits.
                if (ms == IDLE) ms = lastHeld;
                else lastHeld = ms;
                boolean changed = ms != lastDrawnMs || w != lastW || h != lastH;
                long budget = Math.max(4, 24 / Math.max(1, clips.size()));
                long t0 = System.nanoTime();
                long[] wantUs = new long[live.length], shownUs = new long[live.length];
                for (int i = 0; i < live.length; i++) {
                    SessionExport.Clip c = live[i];
                    if (c == null) { wantUs[i] = Long.MIN_VALUE; continue; }
                    MainActivity.Take t = c.take;
                    long time = t.videoLeadMs + Math.round((ms - t.offset) * DriftEstimate.sane(t.videoScale));
                    wantUs[i] = ms < t.offset || time < 0 ? Long.MIN_VALUE : time * 1000;
                    shownUs[i] = c.shownPts;
                }
                // The take furthest behind its target decodes first: with decoders slower than real time, a fixed order
                // left the last takes frozen (0.10 E2E: 4-take Preview, takes 3 and 4 not moving).
                for (int i : VideoSpec.decodeOrder(wantUs, shownUs)) {
                    SessionExport.Clip c = live[i];
                    if (c == null || wantUs[i] == Long.MIN_VALUE) continue;
                    MainActivity.Take t = c.take;
                    long time = wantUs[i] / 1000;
                    try {
                        long before = c.shownPts;
                        if (c.advanceLive(time * 1000, budget)) changed = true;
                        if (c.shownPts >= 0 && before >= 0 && c.shownPts < before) seeks++;
                        if (!c.hasImage && !slowReported[i] && since() > 5000) { slowReported[i] = true; Diag.log("composition", "first-frame-slow", "name", t.name, "mode", mode, "ms", since(), "targetMs", time, "decodedPts", c.pts, "heldPts", c.heldPts, "seekedTo", c.seekedTo, "pendingPts", c.pendingPts, "latchWaits", c.latchWaits, "lateShown", c.lateShown, "inputEnd", c.inputEnd, "outputEnd", c.outputEnd); }
                        if (c.hasImage && !ready.get(i)) { ready.set(i, true); Diag.log("composition", "first-frame", "name", t.name, "mode", mode, "ms", since()); }
                        synchronized (positionMs) { positionMs[i] = c.shownPts < 0 ? -1 : c.shownPts / 1000; }
                        if (c.shownPts != lastShown[i]) { lastShown[i] = c.shownPts; lastMoveMs[i] = ms; stallReported[i] = false; }
                        else if (c.hasImage && c.outputEnd && !stallReported[i]) { stallReported[i] = true; Diag.log("composition", "clip-ended", "name", t.name, "mode", mode, "sessionMs", ms, "targetMs", time, "lastFrameMs", c.shownPts / 1000, "durationMs", c.duration / 1000); }
                        else if (c.hasImage && !c.outputEnd && ms - lastMoveMs[i] > 2000 && time * 1000 > c.shownPts + 500000 && !stallReported[i] && stallReports < 12) { stallReported[i] = true; stallReports++; Diag.log("composition", "clip-stalled", "name", t.name, "mode", mode, "sessionMs", ms, "targetMs", time, "shownMs", c.shownPts / 1000, "decodedMs", c.pts / 1000, "seekedTo", c.seekedTo, "heldPts", c.heldPts, "pendingPts", c.pendingPts, "sinceSeekMs", (System.nanoTime() - c.seekNs) / 1000000, "lateShown", c.lateShown, "dropped", c.dropped, "inputEnd", c.inputEnd, "outputEnd", c.outputEnd, "fps", Math.round(framesDrawn * 10000.0 / Math.max(1, since())) / 10.0); }
                    } catch (Exception e) {
                        decoderErrors++;
                        Diag.error("composition", "decoder-error", e, "name", t.name, "mode", mode, "sessionMs", ms);
                        c.close();
                        live[i] = null;
                        ready.set(i, false);
                    }
                }
                long t1 = System.nanoTime();
                decodeNs += t1 - t0;
                boolean allShown = active;
                for (int i = 0; i < live.length && allShown; i++) if (live[i] != null && wantUs[i] != Long.MIN_VALUE && !live[i].hasImage) allShown = false;
                if (allShown && steadySince < 0) steadySince = frameStart; else if (!allShown && steadySince >= 0) { steadyMs += frameStart - steadySince; steadySince = -1; }
                if (!changed && framesDrawn > 0) { idleFrames++; Thread.sleep(33); continue; }
                lastDrawnMs = ms; lastW = w; lastH = h;
                GLES20.glViewport(0, 0, w, h);
                if (overlay) GLES20.glClearColor(0, 0, 0, 0);
                else GLES20.glClearColor(SessionExport.BACKDROP[0], SessionExport.BACKDROP[1], SessionExport.BACKDROP[2], 1);
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
                int count = 0;
                for (SessionExport.Clip c : live) if (c != null) count++;
                // Review shows exactly the export frame: 9:16, letterboxed into the dialog (the overlay must instead match the camera preview, which fills the stage).
                int fx = 0, fy = 0, fw = w, fh = h;
                if (!overlay) { if (w * 16L > h * 9L) { fw = h * 9 / 16; fx = (w - fw) / 2; } else { fh = w * 16 / 9; fy = (h - fh) / 2; } }
                frame = new int[]{fx, fy, fw, fh};
                int index = 0;
                for (int i = 0; i < live.length; i++) {
                    SessionExport.Clip c = live[i];
                    if (c == null) continue;
                    MainActivity.Take t = c.take;
                    long time = t.videoLeadMs + Math.round((ms - t.offset) * DriftEstimate.sane(t.videoScale));
                    boolean visible = ms >= t.offset && time >= 0 && c.hasImage;
                    if (visible) {
                        if (shared || !overlay) SessionExport.drawClip(gl, c, fx, fy, fw, fh, shared, cuts, mirror, index, count, false);
                        else SessionExport.drawClip(gl, c, 0, 0, w, (int) (h * .34f), false, cuts, mirror, index, count, true);
                    }
                    index++;
                }
                long t2 = System.nanoTime();
                drawNs += t2 - t1;
                gl.swap();
                swapNs += System.nanoTime() - t2;
                framesDrawn++;
                if (active) activeFrames++;
                if (steadySince >= 0) {
                    steadyFrames++;
                    long now = SystemClock.elapsedRealtime();
                    if (lastSteadyDraw > 0) worstGapMs = Math.max(worstGapMs, now - lastSteadyDraw);
                    lastSteadyDraw = now;
                    long late = 0;
                    for (int i = 0; i < live.length; i++) if (live[i] != null && wantUs[i] != Long.MIN_VALUE && live[i].shownPts >= 0) late = Math.max(late, (wantUs[i] - live[i].shownPts) / 1000);
                    if (late > 66) { lateFrames++; worstLateMs = Math.max(worstLateMs, late); }
                } else lastSteadyDraw = 0;
                if (framesDrawn % 150 == 0 && (!overlay || idleReports++ < 3)) Diag.log("composition", "visual-sync", "mode", mode, "sessionMs", ms, "steadyFps", steadyFps(), "lateFrames", lateFrames, "positions", java.util.Arrays.toString(positions()), "seeks", seeks, "frames", framesDrawn, "fps", Math.round(framesDrawn * 10000.0 / Math.max(1, since())) / 10.0, "timing", timing());
                long spent = SystemClock.elapsedRealtime() - frameStart;
                if (spent < 33) Thread.sleep(33 - spent);
            }
        } finally {
            for (SessionExport.Clip c : live) if (c != null) { latchWaits += c.latchWaits; c.close(); }
            if (gl != null) gl.close();
            surface.release();
            for (int i = 0; i < ready.size(); i++) ready.set(i, false);
            synchronized (lock) { released = true; lock.notifyAll(); }
        }
        synchronized (lock) { if (!closed && texture != null) released = false; }
    }

    private void fail(String why) {
        status = why;
        Failure f = onFailure;
        if (f != null && !closed) f.failed(why);
    }
}
