package com.jammi.studio;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.*;
import android.os.SystemClock;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/**
 * Real workflow test: drives the actual MainActivity code paths (new project, camera, count-in, capture, Keep,
 * overdub with the previous take on screen, combined preview, session export, reopen after a process restart,
 * and a project written in the 0.9.6 format). Only the system "save as" dialog is skipped.
 */
final class Workflow {
    final QaActivity a;
    Workflow(QaActivity a) { this.a = a; }

    static void log(String id, String status, String msg) { QaActivity.log(id, status, msg); }

    void ui(Runnable r) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        Throwable[] err = new Throwable[1];
        a.runOnUiThread(() -> { try { r.run(); } catch (Throwable t) { err[0] = t; } done.countDown(); });
        if (!done.await(20, TimeUnit.SECONDS)) throw new IOException("UI thread blocked");
        if (err[0] != null) throw new IOException("UI action failed: " + err[0], err[0]);
    }

    <T> T onUi(Callable<T> c) throws Exception {
        Object[] box = new Object[1];
        ui(() -> { try { box[0] = c.call(); } catch (Exception e) { throw new RuntimeException(e); } });
        @SuppressWarnings("unchecked") T t = (T) box[0];
        return t;
    }

    boolean waitFor(String what, long ms, Callable<Boolean> cond) throws Exception {
        long end = SystemClock.elapsedRealtime() + ms;
        while (SystemClock.elapsedRealtime() < end) {
            if (onUi(cond)) return true;
            Thread.sleep(200);
        }
        log("WAIT-" + what, "FAIL", "timed out after " + ms + " ms; app message: " + message());
        return false;
    }

    String message() {
        try { return onUi(() -> a.message == null ? "" : String.valueOf(a.message.getText())); } catch (Exception e) { return "?"; }
    }

    void run(String mode) {
        try {
            Thread.sleep(2500);
            if (mode.equals("e2e1")) phase1();
            else if (mode.equals("e2e2")) phase2();
            else if (mode.equals("legacy")) legacy();
        } catch (Throwable t) {
            StringWriter w = new StringWriter();
            t.printStackTrace(new PrintWriter(w));
            log("E2E-ERROR-" + mode, "FAIL", w.toString().replace('\n', ' '));
        }
        log("E2E-DONE-" + mode, "INFO", "finished");
    }

    // ---------------------------------------------------------------- phase 1
    void phase1() throws Exception {
        ui(() -> { a.countIn = 1; a.newProject(); });
        log("E2E-01-new-project", "PASS", "project " + onUi(() -> a.projectFile) + ", mirror " + onUi(() -> a.mirror) + ", front camera " + onUi(() -> a.frontCamera));
        if (!waitFor("camera-1", 25000, () -> a.cameraReady)) return;
        recordTake(1, 7000);
        if (!checkTake(0)) return;
        if (!waitFor("camera-2", 25000, () -> a.cameraReady)) return;
        // previous take must be on screen (overlay) before and during the second recording
        boolean overlayReady = waitFor("overlay-ready", 10000, () -> a.sessionVisuals != null && a.sessionVisuals.clips.size() == 1 && a.sessionVisuals.ready.size() == 1 && a.sessionVisuals.ready.get(0));
        log("E2E-05a-overlay-before-take2", overlayReady ? "PASS" : "FAIL", "previous take loaded into the overlay player: " + overlayReady);
        log("SHOT", "READY", "overlay");
        Thread.sleep(2500);
        recordTake(2, 7000, true);
        if (!checkTake(1)) return;
        List<MainActivity.Take> takes = onUi(() -> new ArrayList<>(a.takes));
        log("E2E-06-two-takes-registered", takes.size() == 2 && takes.get(0).sceneSlot != takes.get(1).sceneSlot ? "PASS" : "FAIL",
                takes.size() + " takes, slots " + (takes.size() > 0 ? takes.get(0).sceneSlot : -1) + "/" + (takes.size() > 1 ? takes.get(1).sceneSlot : -1));
        String json = new String(java.nio.file.Files.readAllBytes(new File(a.getFilesDir(), onUi(() -> a.projectFile)).toPath()), "UTF-8");
        int videos = 0;
        for (MainActivity.Take t : takes) if (json.contains("\"video\":\"" + t.video + "\"") && !t.video.isEmpty()) videos++;
        log("E2E-06b-persisted", videos == 2 ? "PASS" : "FAIL", "project file on disk lists " + videos + " of 2 takes with their video file");
        preview("E2E-07");
        export("E2E-08", takes);
        diagnostics("E2E-08d");
    }

    void recordTake(int n, long ms) throws Exception { recordTake(n, ms, false); }

    void recordTake(int n, long ms, boolean checkOverlayDuringRecording) throws Exception {
        ui(() -> a.begin(true));
        if (!waitFor("recording-" + n, 15000, () -> a.recording)) return;
        Thread.sleep(1500);
        if (checkOverlayDuringRecording) {
            Thread.sleep(1500); // the backing transport starts after the microphone is verified
            long p0 = onUi(() -> a.sessionVisuals != null && a.sessionVisuals.players.size() > 0 ? (long) a.sessionVisuals.players.get(0).getCurrentPosition() : -1L);
            Thread.sleep(1500);
            long p1 = onUi(() -> a.sessionVisuals != null && a.sessionVisuals.players.size() > 0 ? (long) a.sessionVisuals.players.get(0).getCurrentPosition() : -1L);
            boolean visible = onUi(() -> a.sessionVisuals != null && a.sessionVisuals.views.size() > 0 && a.sessionVisuals.views.get(0).getVisibility() == android.view.View.VISIBLE && a.sessionVisuals.views.get(0).isAttachedToWindow());
            log("E2E-05-previous-take-visible-while-recording", visible && p1 - p0 >= 700 && p1 - p0 <= 2500 ? "PASS" : "FAIL", "overlay view visible=" + visible + ", previous take's video position advanced " + p0 + " -> " + p1 + " ms while recording take " + n);
            log("SHOT", "READY", "recording2");
            Thread.sleep(2000);
        }
        Thread.sleep(Math.max(0, ms - (checkOverlayDuringRecording ? 4500 : 3000)));
        ui(() -> a.stopAll());
        waitFor("capture-end-" + n, 20000, () -> !a.captureWorking && !a.recording);
        Thread.sleep(800);
        // Keep: dismiss the "Take saved" sheet exactly as the Keep button does
        boolean sheet = onUi(() -> a.sheet != null && a.sheet.isShowing());
        if (sheet) ui(() -> a.sheet.dismiss());
        log("E2E-03-keep-" + n, "INFO", "take " + n + " finished; Keep sheet shown=" + sheet + "; message: " + message());
    }

    boolean checkTake(int index) throws Exception {
        List<MainActivity.Take> takes = onUi(() -> new ArrayList<>(a.takes));
        if (takes.size() <= index) { log("E2E-04-take" + (index + 1), "FAIL", "take not registered; message: " + message()); return false; }
        MainActivity.Take t = takes.get(index);
        File f = new File(a.getFilesDir(), t.video);
        VideoProbe p = t.video.isEmpty() ? null : VideoProbe.check(f);
        double[] stats = p != null && p.ok ? frameStats(f, p.durationUs / 2) : new double[]{-1, -1};
        boolean ok = p != null && p.ok && p.frames >= 15 && p.durationUs >= 0.6 * t.data.length() / 48.0 * 1000 && stats[1] > 4;
        log("E2E-04-take" + (index + 1) + "-video", ok ? "PASS" : "FAIL", t.name + ": video '" + t.video + "' " + (p == null ? "NOT REGISTERED" : p.toString()) + "; middle frame mean luma " + f2(stats[0]) + ", spread " + f2(stats[1]) + " (not black/flat); audio " + t.data.length() + " samples; lead " + t.videoLeadMs + " ms");
        return ok;
    }

    static double[] frameStats(File f, long us) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(f.getAbsolutePath());
            Bitmap b = r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            if (b == null) return new double[]{-1, -1};
            double sum = 0, sq = 0; int n = 0;
            for (int y = 0; y < b.getHeight(); y += 8) for (int x = 0; x < b.getWidth(); x += 8) { int c = b.getPixel(x, y); double l = (Color.red(c) + Color.green(c) + Color.blue(c)) / 3.0; sum += l; sq += l * l; n++; }
            double mean = sum / n;
            return new double[]{mean, Math.sqrt(Math.max(0, sq / n - mean * mean))};
        } catch (Exception e) { return new double[]{-1, -1}; } finally { try { r.release(); } catch (Exception ignored) { } }
    }

    static String f2(double v) { return String.format(Locale.US, "%.1f", v); }

    void preview(String id) throws Exception {
        ui(() -> a.reviewSession());
        boolean ready = waitFor(id + "-preview-ready", 10000, () -> a.sessionVisuals != null && a.sessionVisuals.clips.size() == 2 && a.sessionVisuals.ready.size() == 2 && a.sessionVisuals.ready.get(0) && a.sessionVisuals.ready.get(1) && a.playing);
        Thread.sleep(1500);
        long[] p0 = onUi(() -> positions());
        Thread.sleep(1500);
        long[] p1 = onUi(() -> positions());
        boolean moving = p0.length == 2 && p1[0] > p0[0] && p1[1] > p0[1];
        log(id + "-combined-preview", ready && moving ? "PASS" : "FAIL", "preview players ready=" + ready + ", both videos advancing: take1 " + p0[0] + "->" + p1[0] + " ms, take2 " + (p0.length > 1 ? p0[1] + "->" + p1[1] : "-") + " ms, audio playing=" + onUi(() -> a.playing));
        log("SHOT", "READY", "preview");
        Thread.sleep(2500);
        ui(() -> { a.stopAll(); for (android.app.Dialog d : openDialogs()) d.dismiss(); });
        Thread.sleep(800);
    }

    long[] positions() {
        if (a.sessionVisuals == null) return new long[0];
        long[] p = new long[a.sessionVisuals.players.size()];
        for (int i = 0; i < p.length; i++) try { p[i] = a.sessionVisuals.players.get(i).getCurrentPosition(); } catch (Exception e) { p[i] = -1; }
        return p;
    }

    List<android.app.Dialog> openDialogs() { return new ArrayList<>(); }

    void export(String id, List<MainActivity.Take> takes) throws Exception {
        ui(() -> { a.pendingExport = null; a.exportSession(true); });
        boolean done = waitFor(id + "-export", 240000, () -> !a.exporting && (a.pendingExport != null || !a.busy));
        File out = onUi(() -> a.pendingExport);
        if (!done || out == null || !out.exists()) { log(id + "-export", "FAIL", "no exported file; app message: " + message()); return; }
        File copy = new File(a.out, id + "-session.mp4");
        QaActivity.copy(out, copy);
        verifyExport(id, out, takes, onUi(() -> a.sceneCuts.clone()), onUi(() -> a.mirror));
        ui(() -> { if (a.reviewingVideo != null) a.reviewingVideo.stopPlayback(); });
    }

    /** Decodes the export and checks every take's slot against that take's own recording at the same moment. */
    void verifyExport(String id, File out, List<MainActivity.Take> takes, float[] cuts, boolean mirror) throws Exception {
        VideoProbe p = VideoProbe.check(out);
        int[] info = new int[2];
        short[] audio = QaActivity.decodeAudio(out, info);
        double rms = 0;
        for (short v : audio) rms += (double) v * v;
        rms = Math.sqrt(rms / Math.max(1, audio.length));
        log(id + "-export-file", p.ok && p.width == 1080 && p.height == 1920 && audio.length > 0 ? "PASS" : "FAIL", "export " + p + "; audio " + audio.length / Math.max(1, info[0]) + " frames x " + info[0] + " ch, RMS " + f2(20 * Math.log10(Math.max(1e-9, rms / 32768))) + " dBFS (emulator microphone records near-silence, so audio content is not judged here)");
        MediaMetadataRetriever ex = new MediaMetadataRetriever();
        ex.setDataSource(out.getAbsolutePath());
        int good = 0, checks = 0;
        StringBuilder detail = new StringBuilder();
        for (long ms : new long[]{1500, 2500, 3500}) {
            Bitmap frame = ex.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST);
            if (frame == null) continue;
            for (MainActivity.Take t : takes) {
                Composition.Placement pl = Composition.shared(1080, 1920, cuts, t.sceneSlot, mirror);
                long takeMs = t.videoLeadMs + Math.round((ms - t.offset) * t.videoScale);
                double own = regionDiff(frame, new File(a.getFilesDir(), t.video), takeMs, pl);
                double other = Double.NaN;
                for (MainActivity.Take o : takes) if (o != t) other = regionDiff(frame, new File(a.getFilesDir(), o.video), o.videoLeadMs + Math.round((ms - o.offset) * o.videoScale), pl);
                checks++;
                boolean match = own < 22;
                if (match) good++;
                detail.append(String.format(Locale.US, "[%d ms slot %d: diff to own take %.1f, to other take %.1f] ", ms, t.sceneSlot, own, other));
            }
        }
        ex.release();
        log(id + "-export-both-takes-in-their-slots", checks > 0 && good == checks ? "PASS" : "FAIL", good + "/" + checks + " slot checks match the take recorded for that slot (mean abs pixel difference < 22). " + detail + " If 'other take' is also low, the emulator camera showed the same scene in both takes; identity is then proven by the synthetic-source export test instead.");
    }

    /** Mean absolute RGB difference between the export's slot interior and the take's frame placed the same way. */
    static double regionDiff(Bitmap exportFrame, File takeVideo, long takeMs, Composition.Placement pl) {
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        try {
            r.setDataSource(takeVideo.getAbsolutePath());
            Bitmap src = r.getFrameAtTime(Math.max(0, takeMs) * 1000, MediaMetadataRetriever.OPTION_CLOSEST);
            if (src == null) return 999;
            int x0 = pl.featherWidth > 0 ? pl.featherStart + pl.featherWidth : pl.clipLeft, x1 = pl.clipRight - 20;
            double sum = 0; int n = 0;
            for (int y = pl.frameY + 40; y < pl.frameY + pl.frameH - 40; y += 24) {
                for (int x = x0 + 8; x < x1; x += 24) {
                    float u = (x - pl.frameX) / (float) pl.frameW;
                    if (pl.mirror) u = 1 - u;
                    float v = (y - pl.frameY) / (float) pl.frameH;
                    int sx = Math.min(src.getWidth() - 1, Math.max(0, Math.round(u * src.getWidth())));
                    int sy = Math.min(src.getHeight() - 1, Math.max(0, Math.round(v * src.getHeight())));
                    int c1 = exportFrame.getPixel(x, y), c2 = src.getPixel(sx, sy);
                    sum += (Math.abs(Color.red(c1) - Color.red(c2)) + Math.abs(Color.green(c1) - Color.green(c2)) + Math.abs(Color.blue(c1) - Color.blue(c2))) / 3.0;
                    n++;
                }
            }
            return n == 0 ? 999 : sum / n;
        } catch (Exception e) { return 999; } finally { try { r.release(); } catch (Exception ignored) { } }
    }

    // ---------------------------------------------------------------- phase 2: after a process restart
    void phase2() throws Exception {
        String project = onUi(() -> a.projectFile);
        log("E2E-09-restart", "INFO", "process was force-stopped and relaunched; opening the last project from the Projects page: " + project);
        ui(() -> a.openProject(project));
        if (!waitFor("reopen-load", 15000, () -> a.takes.size() == 2 && !a.busy)) return;
        List<MainActivity.Take> takes = onUi(() -> new ArrayList<>(a.takes));
        int withVideo = 0;
        for (MainActivity.Take t : takes) if (!t.video.isEmpty() && VideoProbe.check(new File(a.getFilesDir(), t.video)).ok) withVideo++;
        log("E2E-10-reopened", withVideo == 2 ? "PASS" : "FAIL", "after force-stop and relaunch: " + takes.size() + " takes, " + withVideo + " with playable video, mirror " + onUi(() -> a.mirror));
        ui(() -> a.go("Record"));
        Thread.sleep(3000);
        preview("E2E-11");
        export("E2E-11", takes);
        diagnostics("E2E-11d");
    }

    // ---------------------------------------------------------------- project from 0.9.6
    void legacy() throws Exception {
        File dir = a.getFilesDir();
        // two synthetic takes with different, recognisable pictures (same generator as the engine harness)
        // Take A: grey wall, blue-grey floor, magenta performer box on the RIGHT of its raw frame (hidden in slot 0
        // unless mirrored). Take B: blue wall, orange floor, box on the LEFT (hidden in slot 1 unless mirrored).
        QaActivity.synth(new File(dir, "legacy-a.mp4"), 1280, 720, 90, 150, (i, p) -> QaActivity.scene(p, false, 150, 140, 130, 60, 70, 80, 420, i));
        QaActivity.synth(new File(dir, "legacy-b.mp4"), 1280, 720, 90, 150, (i, p) -> QaActivity.scene(p, false, 40, 90, 200, 200, 120, 40, 100, i));
        for (String n : new String[]{"legacy-a.pcm", "legacy-b.pcm"}) {
            try (FileOutputStream o = new FileOutputStream(new File(dir, n))) {
                byte[] b = new byte[48000 * 2 * 5];
                for (int i = 0; i < b.length; i += 2) { short v = (short) (4000 * Math.sin(i * (n.contains("a") ? .02 : .05))); b[i] = (byte) v; b[i + 1] = (byte) (v >> 8); }
                o.write(b);
            }
        }
        // exactly the keys 0.9.6 wrote (no mirror, videoScale, backingLevel, headphoneLevel)
        String json = "{\"sharedStage\":true,\"sceneSlots\":2,\"sceneCuts\":[0,0.5,1],\"frontCamera\":true,\"name\":\"From 0.9.6\",\"template\":\"Solo portrait\",\"serial\":2,\"preset\":\"Room\",\"effectMix\":0.5,\"metroOn\":false,\"metroCountIn\":true,\"bpm\":90,\"beatsPerBar\":4,\"clickVolume\":0.8,\"clickGainVersion\":2,"
                + "\"takes\":[{\"file\":\"legacy-a.pcm\",\"name\":\"Take 1\",\"gain\":1,\"pan\":0,\"reverb\":0,\"offset\":0,\"mute\":false,\"archived\":false,\"partial\":false,\"sceneSlot\":0,\"video\":\"legacy-a.mp4\",\"videoLeadMs\":0,\"trimFrames\":0},"
                + "{\"file\":\"legacy-b.pcm\",\"name\":\"Take 2\",\"gain\":1,\"pan\":0,\"reverb\":0.2,\"offset\":0,\"mute\":false,\"archived\":false,\"partial\":false,\"sceneSlot\":1,\"video\":\"legacy-b.mp4\",\"videoLeadMs\":0,\"trimFrames\":0}]}";
        try (FileOutputStream o = new FileOutputStream(new File(dir, "session-legacy096.json"))) { o.write(json.getBytes("UTF-8")); }
        ui(() -> a.openProject("session-legacy096.json"));
        if (!waitFor("legacy-open", 15000, () -> a.takes.size() == 2 && !a.busy)) return;
        log("E2E-12-legacy-open", onUi(() -> a.takes.size()) == 2 ? "PASS" : "FAIL", "0.9.6 project opened: " + onUi(() -> a.takes.size()) + " takes, mirror default " + onUi(() -> a.mirror) + " (unchanged look for old projects)");
        List<MainActivity.Take> takes = onUi(() -> new ArrayList<>(a.takes));
        export("E2E-13-legacy", takes);
        // identity check with distinguishable sources: slot 0 must be take A's wall colour, slot 1 take B's
        File out = new File(a.out, "E2E-13-legacy-session.mp4");
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        r.setDataSource(out.getAbsolutePath());
        Bitmap f = r.getFrameAtTime(2000000, MediaMetadataRetriever.OPTION_CLOSEST);
        r.release();
        if (f != null) {
            int[] left = QaActivity.px(f, 270, 150), right = QaActivity.px(f, 810, 150), leftBody = QaActivity.px(f, 300, 1200), rightBody = QaActivity.px(f, 780, 1200);
            boolean ok = QaActivity.near(left, 150, 140, 130, 45) && QaActivity.near(right, 40, 90, 200, 45) && QaActivity.near(leftBody, 60, 70, 80, 45) && QaActivity.near(rightBody, 200, 120, 40, 45);
            log("E2E-13b-legacy-identity", ok ? "PASS" : "FAIL", "mirror off: slot 0 wall " + QaActivity.rgb(left) + " floor " + QaActivity.rgb(leftBody) + " (take A 150/140/130, 60/70/80); slot 1 wall " + QaActivity.rgb(right) + " floor " + QaActivity.rgb(rightBody) + " (take B 40/90/200, 200/120/40)");
        }
        ui(() -> { a.mirror = true; a.save(); });
        export("E2E-14-legacy-mirror", takes);
        r = new MediaMetadataRetriever();
        r.setDataSource(new File(a.out, "E2E-14-legacy-mirror-session.mp4").getAbsolutePath());
        Bitmap g = r.getFrameAtTime(2000000, MediaMetadataRetriever.OPTION_CLOSEST);
        r.release();
        if (g != null) {
            int[] left = QaActivity.px(g, 270, 150), right = QaActivity.px(g, 810, 150), leftBody = QaActivity.px(g, 300, 1200), rightBody = QaActivity.px(g, 780, 1200);
            boolean ok = QaActivity.near(left, 150, 140, 130, 45) && QaActivity.near(right, 40, 90, 200, 45) && QaActivity.near(leftBody, 200, 40, 200, 50) && QaActivity.near(rightBody, 200, 40, 200, 50);
            log("E2E-14b-mirror-export", ok ? "PASS" : "FAIL", "mirror on: slots keep their take (walls " + QaActivity.rgb(left) + " / " + QaActivity.rgb(right) + ") and each picture is flipped: the performer boxes that sat outside their slots now appear inside them (" + QaActivity.rgb(leftBody) + " / " + QaActivity.rgb(rightBody) + ", magenta 200/40/200 expected)");
        }
        ui(() -> { a.mirror = false; a.save(); });
        diagnostics("E2E-14d");
    }

    // ---------------------------------------------------------------- diagnostics report (0.9.9)
    /** Builds the report the Copy / Share / Save buttons use, reads it back through the share provider, and checks the buttons are on screen. */
    void diagnostics(String id) throws Exception {
        DiagReport.Snapshot snap = onUi(() -> DiagReport.project(a));
        long t0 = SystemClock.elapsedRealtime();
        String full = DiagReport.build(a, snap, false);
        long fullMs = SystemClock.elapsedRealtime() - t0;
        String clip = DiagReport.build(a, snap, true);
        String[] sections = {"----- Device -----", "----- Session and takes -----", "----- Problems (", "----- Preview / playback timeline", "----- Camera -----", "----- Microphone and audio -----",
            "----- Video codecs", "----- Recent app exits", "----- Android log of this app", "----- Jammi diagnostics log (", "===== end of report ====="};
        List<String> missing = new ArrayList<>();
        for (String x : sections) if (!full.contains(x)) missing.add(x);
        int videos = 0, syncLines = 0;
        for (MainActivity.Take t : snap.takes) if (!t.video.isEmpty()) videos++;
        for (int i = full.indexOf("\n   sync: "); i >= 0; i = full.indexOf("\n   sync: ", i + 1)) syncLines++;
        boolean events = full.contains("\"review-open\"") && full.contains("\"player-prepared\"") && full.contains("\"visuals-closed\"");
        boolean device = full.contains(android.os.Build.MODEL) && full.contains("SDK " + android.os.Build.VERSION.SDK_INT);
        boolean codecs = full.contains("DEC video/avc");
        boolean ok = missing.isEmpty() && syncLines == videos && videos > 0 && events && device && codecs && clip.length() <= DiagReport.CLIPBOARD_CHARS && clip.startsWith("===== Jammi diagnostics report");
        log(id + "-diagnostics-report", ok ? "PASS" : "FAIL", "full " + full.length() / 1024 + " KB in " + fullMs + " ms, clipboard " + clip.length() / 1024 + " KB; missing sections " + missing
            + "; sync lines " + syncLines + " for " + videos + " takes with video; preview events " + events + " (first-frame event " + full.contains("\"first-frame\"") + "); device " + device + "; codecs " + codecs);
        // Share path: the same provider and URI the Share button hands to other apps.
        File dir = DiagnosticsProvider.dir(a);
        dir.mkdirs();
        File f = new File(dir, DiagText.reportName(System.currentTimeMillis()));
        try (FileOutputStream o = new FileOutputStream(f)) { o.write(full.getBytes("UTF-8")); }
        android.net.Uri u = DiagnosticsProvider.uri(a, f);
        ByteArrayOutputStream read = new ByteArrayOutputStream();
        try (InputStream in = a.getContentResolver().openInputStream(u)) { byte[] b = new byte[65536]; int n; while ((n = in.read(b)) > 0) read.write(b, 0, n); }
        String name = "?";
        long size = -1;
        try (android.database.Cursor c = a.getContentResolver().query(u, null, null, null, null)) { if (c != null && c.moveToFirst()) { name = c.getString(c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)); size = c.getLong(c.getColumnIndex(android.provider.OpenableColumns.SIZE)); } }
        boolean refused = false;
        try (InputStream in = a.getContentResolver().openInputStream(new android.net.Uri.Builder().scheme("content").authority(DiagnosticsProvider.authority(a)).appendPath(new File(a.projectFile).getName()).build())) { } catch (Exception e) { refused = true; }
        boolean same = java.util.Arrays.equals(read.toByteArray(), full.getBytes("UTF-8"));
        log(id + "-diagnostics-share", same && name.equals(f.getName()) && size == f.length() && refused ? "PASS" : "FAIL", "provider returned " + read.size() + " of " + f.length() + " bytes (identical " + same + "), name " + name + ", size " + size + "; project file refused " + refused);
        f.delete();
        // Buttons: visible at the top of the Export sheet without scrolling; Copy fills the clipboard.
        ui(() -> a.exportSheet());
        Thread.sleep(800);
        String buttons = onUi(() -> { StringBuilder b = new StringBuilder(); if (a.sheet != null) visible(a.sheet.getWindow().getDecorView(), b); return b.toString(); });
        ui(() -> { if (a.sheet != null) a.sheet.dismiss(); });
        log(id + "-diagnostics-buttons", buttons.contains("Copy diagnostics:visible") && buttons.contains("Share diagnostics:visible") && buttons.contains("Save diagnostics") ? "PASS" : "FAIL", "export sheet: " + buttons);
        ui(() -> a.copyDiagnostics());
        boolean copied = waitFor(id + "-copy", 30000, () -> { if (a.diagWorking) return false; android.content.ClipboardManager cb = (android.content.ClipboardManager) a.getSystemService(android.content.Context.CLIPBOARD_SERVICE); android.content.ClipData c = cb.getPrimaryClip(); return c != null && c.getItemCount() > 0 && String.valueOf(c.getItemAt(0).getText()).startsWith("===== Jammi diagnostics report"); });
        log(id + "-diagnostics-copy", copied ? "PASS" : "FAIL", "Copy diagnostics put the report on the clipboard: " + copied + "; message: " + message());
    }

    static void visible(android.view.View v, StringBuilder out) {
        if (v instanceof android.widget.TextView) {
            String t = String.valueOf(((android.widget.TextView) v).getText());
            if (t.contains("diagnostics")) {
                android.graphics.Rect r = new android.graphics.Rect();
                boolean whole = v.isShown() && v.getGlobalVisibleRect(r) && r.height() == v.getHeight();
                out.append(t).append(whole ? ":visible" : ":needs scrolling").append("; ");
            }
        }
        if (v instanceof android.view.ViewGroup) for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) visible(((android.view.ViewGroup) v).getChildAt(i), out);
    }
}
