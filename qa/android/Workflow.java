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
        // main-thread stall evidence: an ANR kills the process when error dialogs are hidden, so the stack is logged here first
        long start = SystemClock.elapsedRealtime(); int dumps = 0;
        while (!done.await(500, TimeUnit.MILLISECONDS)) {
            long waited = SystemClock.elapsedRealtime() - start;
            if (waited >= 20000) throw new IOException("UI thread blocked");
            if (waited >= 1500 + dumps * 2000L && dumps < 4) { dumps++; log("UI-STALL", "INFO", "main thread busy for " + waited + " ms in one UI action: " + mainStack()); }
        }
        if (dumps > 0) log("UI-STALL", "INFO", "main thread free again after " + (SystemClock.elapsedRealtime() - start) + " ms");
        if (err[0] != null) throw new IOException("UI action failed: " + err[0], err[0]);
    }

    static String mainStack() {
        StringBuilder b = new StringBuilder();
        for (StackTraceElement e : android.os.Looper.getMainLooper().getThread().getStackTrace()) { if (b.length() > 2500) break; b.append(e).append(" < "); }
        return b.toString();
    }

    <T> T onUi(Callable<T> c) throws Exception {
        Object[] box = new Object[1];
        ui(() -> { try { box[0] = c.call(); } catch (Exception e) { throw new RuntimeException(e); } });
        @SuppressWarnings("unchecked") T t = (T) box[0];
        return t;
    }

    /** Like waitFor, without the WAIT FAIL line: for checks whose own line decides PASS / INFO / FAIL. */
    boolean waitQuiet(long ms, Callable<Boolean> cond) throws Exception {
        long end = SystemClock.elapsedRealtime() + ms;
        while (SystemClock.elapsedRealtime() < end) { if (onUi(cond)) return true; Thread.sleep(200); }
        return false;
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
            else if (mode.startsWith("design")) design();
            else if (mode.equals("lifecycle")) lifecycle();
        } catch (Throwable t) {
            StringWriter w = new StringWriter();
            t.printStackTrace(new PrintWriter(w));
            log("E2E-ERROR-" + mode, "FAIL", w.toString().replace('\n', ' '));
        }
        log("E2E-DONE-" + mode, "INFO", "finished");
    }

    // ---------------------------------------------------------------- 0.11 minimal UI: screenshots, unchanged values, 48 dp targets, labels
    String values() throws Exception {
        return onUi(() -> { StringBuilder b = new StringBuilder("smart=" + a.smartMix + " preset=" + a.preset + " fx=" + a.effectMix + " bpm=" + a.bpm + " meter=" + a.beatsPerBar + " metro=" + a.metroOn + " countIn=" + a.countIn + " click=" + a.clickVolume + " backing=" + a.backingLevel + " phones=" + a.headphoneLevel + " shared=" + a.sharedStage + " slots=" + a.sceneSlots + " mirror=" + a.mirror + " cuts=" + java.util.Arrays.toString(a.sceneCuts));
            for (MainActivity.Take t : a.takes) b.append(" | ").append(t.name).append(" g=").append(t.gain).append(" p=").append(t.pan).append(" r=").append(t.reverb).append(" m=").append(t.mute).append(" s=").append(t.solo).append(" o=").append(t.offset).append(" a=").append(t.archived);
            return b.toString(); });
    }
    final StringBuilder small = new StringBuilder(), unlabelled = new StringBuilder();
    void audit(String where, android.view.View v) {
        if (v == null || !v.isShown()) return;
        float d = v.getResources().getDisplayMetrics().density;
        if (v.isClickable() && v.isEnabled() && !(v instanceof android.widget.SeekBar)) {
            String name = v.getContentDescription() != null ? v.getContentDescription().toString() : v instanceof android.widget.TextView ? ((android.widget.TextView) v).getText().toString() : "";
            if (v.getWidth() < Math.round(47.5f * d) || v.getHeight() < Math.round(47.5f * d)) small.append(where).append(":").append(name.isEmpty() ? v.getClass().getSimpleName() : name).append(" ").append(Math.round(v.getWidth() / d)).append("x").append(Math.round(v.getHeight() / d)).append("dp; ");
            if (name.trim().isEmpty()) unlabelled.append(where).append(":").append(v.getClass().getSimpleName()).append("; ");
        }
        if (v instanceof android.view.ViewGroup) for (int i = 0; i < ((android.view.ViewGroup) v).getChildCount(); i++) audit(where, ((android.view.ViewGroup) v).getChildAt(i));
    }
    void shot(String name, boolean sheet) throws Exception {
        Thread.sleep(900);
        ui(() -> audit(name, sheet && a.sheet != null ? a.sheet.getWindow().getDecorView() : a.getWindow().getDecorView()));
        log("SHOT", "READY", name);
        Thread.sleep(3500);
        focus("after shot " + name);
    }
    /** Which of the harness's windows holds input focus (the host samples the system's focused window in parallel). */
    void focus(String where) throws Exception { log("FOCUS", "INFO", where + ": activity=" + onUi(() -> a.hasWindowFocus()) + " sheet=" + onUi(() -> a.sheet == null ? "none" : a.sheet.isShowing() + "/" + a.sheet.getWindow().getDecorView().hasWindowFocus()) + " review=" + onUi(() -> a.reviewDialog == null ? "none" : String.valueOf(a.reviewDialog.isShowing()))); }
    void sheet(String name, Runnable open) throws Exception { ui(open); shot(name, true); ui(() -> { if (a.sheet != null) a.sheet.dismiss(); }); Thread.sleep(400); focus("after dismissing " + name); }

    void design() throws Exception {
        android.util.DisplayMetrics m = a.getResources().getDisplayMetrics();
        log("D-00-display", "INFO", Math.round(m.widthPixels / m.density) + " dp wide, density " + m.density + ", font scale " + a.getResources().getConfiguration().fontScale);
        // the session with the most takes (the legacy run leaves a 4-take project)
        File[] files = a.getFilesDir().listFiles((dir, n) -> n.equals("session.json") || (n.startsWith("session-") && n.endsWith(".json")));
        String best = null; int most = -1;
        if (files != null) for (File f : files) try { int n = new org.json.JSONObject(new String(java.nio.file.Files.readAllBytes(f.toPath()), "UTF-8")).getJSONArray("takes").length(); if (n > most) { most = n; best = f.getName(); } } catch (Exception ignored) {}
        ui(() -> a.go("Projects"));
        shot("home", false);
        if (best == null) { log("D-01-project", "FAIL", "no project found to open"); return; }
        final String file = best;
        ui(() -> a.openProject(file));
        waitFor("design-camera", 25000, () -> a.cameraReady);
        Thread.sleep(1500);
        focus("stage open");
        log("D-01-project", onUi(() -> a.takes.size()) >= 3 ? "PASS" : "INFO", "opened " + file + " with " + onUi(() -> a.takes.size()) + " takes");
        shot("stage", false);
        // design8 (owner brief): measure the CAMERA IMAGE, not its container - the preview TextureView's transform maps the camera
        // buffer onto the screen; >= 95 % of the window width where a complete 9:16 frame fits, aspect 9:16, nothing outside the stage
        String geo = onUi(() -> {
            android.view.TextureView tv = null;
            for (int i = 0; i < a.stage.getChildCount(); i++) if (a.stage.getChildAt(i) instanceof android.view.TextureView && tv == null) tv = (android.view.TextureView) a.stage.getChildAt(i);
            if (tv == null) return "no camera view";
            android.graphics.RectF r = new android.graphics.RectF(0, 0, tv.getWidth(), tv.getHeight()); tv.getTransform(null).mapRect(r);
            int[] at = new int[2]; tv.getLocationInWindow(at);
            android.view.View area = (android.view.View) ((android.view.View) a.stage.getParent()).getParent();
            int win = a.getWindow().getDecorView().getWidth();
            return Math.round(r.width()) + " " + Math.round(r.height()) + " " + Math.round(at[0] + r.left) + " " + Math.round(at[1] + r.top) + " " + win + " " + area.getWidth() + " " + area.getHeight() + " " + a.stage.getWidth() + " " + a.stage.getHeight();
        });
        if (geo.startsWith("no")) log("D-07-camera-image-width", "FAIL", geo);
        else {
            String[] g = geo.split(" "); int iw = Integer.parseInt(g[0]), ih = Integer.parseInt(g[1]), ix = Integer.parseInt(g[2]), win = Integer.parseInt(g[4]), aw = Integer.parseInt(g[5]), ah = Integer.parseInt(g[6]);
            boolean feasible = Math.round(aw * 16f / 9) <= ah;
            boolean wide = iw >= Math.round(win * .95f), aspect = Math.abs(iw * 16L - ih * 9L) <= 32, inside = iw <= Integer.parseInt(g[7]) + 1 && ih <= Integer.parseInt(g[8]) + 1 && ix >= -1;
            log("D-07-camera-image-width", aspect && inside && (wide || !feasible) ? "PASS" : "FAIL", "camera image " + iw + "x" + ih + " px at x=" + ix + " = " + Math.round(1000.0 * iw / win) / 10.0 + "% of the " + win + " px window (aspect " + (ih == 0 ? "?" : String.format(java.util.Locale.US, "%.4f", iw / (double) ih)) + ", 9:16 = 0.5625); stage " + g[7] + "x" + g[8] + " in an area of " + aw + "x" + ah + (feasible ? "" : " - a complete full-width 9:16 frame does not fit this area: limited by height"));
        }
        // 0.11 bold colour: the record key in its recording look and a pressed key (visual states only, nothing records)
        // design8: while recording the other keys are disabled; over the camera they must turn dark glass, not the light grey of the light pages
        final java.util.Map<android.view.View, Boolean> was = onUi(() -> { java.util.Map<android.view.View, Boolean> st = new java.util.HashMap<>(); for (android.view.View v : a.editControls) st.put(v, v.isEnabled()); return st; });
        ui(() -> { a.transportIcon(a.record, "stop"); a.play.setEnabled(false); for (android.view.View v : a.editControls) v.setEnabled(false); });
        Thread.sleep(300);
        String keys = onUi(() -> { StringBuilder d = new StringBuilder(); int light = 0, n = 0; java.util.List<android.view.View> l = new ArrayList<>(); l.add(a.play); for (android.view.View v : a.editControls) if (v instanceof JamIcon && !((JamIcon) v).caption.isEmpty()) l.add(v);
            for (android.view.View v : l) { int[] c = keyFill(v); double y = .2126 * c[0] + .7152 * c[1] + .0722 * c[2]; n++; if (y >= 110) light++; d.append(v == a.play ? "play" : ((JamIcon) v).caption).append(' ').append(QaActivity.rgb(c)).append("; "); }
            return light + " " + n + " " + d; });
        String[] kk = keys.split(" ", 3);
        log("D-08-camera-disabled-keys", kk[0].equals("0") && Integer.parseInt(kk[1]) >= 5 ? "PASS" : "FAIL", kk[0] + " of " + kk[1] + " disabled keys over the camera are light (fill sampled over mid grey 128, light = luma >= 110): " + kk[2]);
        shot("stage-recording-look", false);
        ui(() -> { for (java.util.Map.Entry<android.view.View, Boolean> e : was.entrySet()) e.getKey().setEnabled(e.getValue()); });
        ui(() -> { a.transportIcon(a.record, "record"); a.play.setEnabled(true); a.play.setPressed(true); });
        Thread.sleep(300);
        shot("stage-pressed", false);
        ui(() -> a.play.setPressed(false));
        final android.content.SharedPreferences prefs = a.getPreferences(0);
        final java.util.Map<String, ?> before = new java.util.HashMap<>(prefs.getAll());
        String v0 = values();
        prefs.edit().putBoolean("mixCustom", false).commit();
        sheet("mix-auto", () -> a.mixSheet());
        prefs.edit().putBoolean("mixCustom", true).commit();
        sheet("mix-custom", () -> a.mixSheet());
        prefs.edit().putBoolean("tempoCustom", false).commit();
        sheet("tempo", () -> a.metronomeSheet());
        prefs.edit().putBoolean("tempoCustom", true).commit();
        sheet("tempo-custom", () -> a.metronomeSheet());
        prefs.edit().putBoolean("sceneCustom", false).commit();
        sheet("scene", () -> a.sceneSheet());
        prefs.edit().putBoolean("sceneCustom", true).commit();
        sheet("scene-custom", () -> a.sceneSheet());
        sheet("sync", () -> a.syncSheet());
        sheet("microphone", () -> a.microphoneSheet());
        sheet("take", () -> { for (MainActivity.Take t : a.takes) if (!t.archived) { a.takeSheet(t); break; } });
        sheet("take-saved", () -> { for (MainActivity.Take t : a.takes) if (!t.archived) { a.takeFinished(t); break; } });
        prefs.edit().putBoolean("exportCustom", true).commit();
        sheet("export", () -> a.exportSheet());
        // the disclosure toggles themselves, clicked like a finger would
        ui(() -> a.mixSheet());
        Thread.sleep(700);
        ui(() -> { android.view.View t = a.sheet.getWindow().getDecorView().findViewWithTag("mix-mode-auto"); if (t != null) t.performClick(); });
        Thread.sleep(700);
        ui(() -> { if (a.sheet != null) a.sheet.dismiss(); });
        String v1 = values();
        log("D-02-sheets-change-nothing", v0.equals(v1) ? "PASS" : "FAIL", v0.equals(v1) ? "mix, tempo, scene and take values identical after opening every sheet and both Auto/Custom states: " + v0 : "before: " + v0 + " after: " + v1);
        // restore the owner's disclosure preferences exactly
        android.content.SharedPreferences.Editor e = prefs.edit();
        for (String k : new String[]{"mixCustom", "tempoCustom", "sceneCustom", "exportCustom", "takeCustom"}) { Object o = before.get(k); if (o instanceof Boolean) e.putBoolean(k, (Boolean) o); else e.remove(k); }
        e.commit();
        // Preview closes the camera on the main thread first; the emulator's CameraDevice.close() takes ~5.4 s there (UI-STALL lines,
        // design6 and design7 alike). The window must have its focus back from the last sheet before that, otherwise the pending
        // FocusEvent waits > 5 s, Android files an input ANR and (error dialogs hidden) kills the harness (runs 48665653122 / 48665658793).
        // A finger tap on Preview always comes from the focused stage window, so this is the real-use order.
        focus("before the focus wait");
        boolean focused = waitQuiet(6000, () -> a.hasWindowFocus());
        focus("before Preview");
        Thread.sleep(500);
        log("D-05-focus-before-preview", focused ? "PASS" : "INFO", "stage window has input focus again after the last sheet: " + focused);
        // 0.11 camfix: the camera is released off the main thread; the tap and the whole Preview start must leave the main thread free
        // (design8b: 5262-5345 ms here, the emulator's CameraDevice.close() on the main thread).
        long opening = SystemClock.elapsedRealtime();
        MainProbe probe = new MainProbe();
        ui(() -> a.reviewSession());
        long call = SystemClock.elapsedRealtime() - opening;
        long release = cameraRelease("D-06");
        Thread.sleep(1500);
        long worst = probe.stop();
        log("D-06-preview-open", call < 1000 && worst < 2000 ? "PASS" : "FAIL", "Preview tap " + call + " ms on the main thread (gate 1000 ms; 5262-5345 ms when the camera was closed there); camera released off the main thread and Preview open after " + release + " ms; longest main-thread stall while Preview opened " + worst + " ms (gate 2000 ms; input ANR at 5000 ms)");
        Thread.sleep(1000);
        log("SHOT", "READY", "preview");
        Thread.sleep(3500);
        ui(() -> { if (a.reviewDialog != null) a.reviewDialog.dismiss(); a.stopAll(); });
        Thread.sleep(800);
        log("D-03-touch-targets", small.length() == 0 ? "PASS" : "FAIL", small.length() == 0 ? "every visible enabled control is at least 48 x 48 dp (sliders excluded)" : "smaller than 48 dp: " + small);
        log("D-04-labels", unlabelled.length() == 0 ? "PASS" : "FAIL", unlabelled.length() == 0 ? "every visible control has text or a content description" : "no label: " + unlabelled);
    }

    // ---------------------------------------------------------------- phase 1
    // ---------------------------------------------------------------- 0.11 camfix: camera lifecycle
    // The camera is released on VideoCapture.closer, off the main thread (design8b: an input ANR from onPause, the emulator's
    // CameraDevice.close() takes ~5.4 s). Leaving and returning, an interrupted recording, rapid reopening, Preview rounds and several
    // takes in a row; every step checks the main thread, the reopened picture and that no camera, capture or file is left behind.
    void lifecycle() throws Exception {
        File dir = a.getFilesDir();
        Set<String> filesBefore = videoFiles(dir);
        ui(() -> { a.countIn = 1; a.newProject(); a.sceneSlots = 4; a.sceneCuts = SceneLayout.equal(4); a.save(); a.screen(); });
        if (!waitFor("L-camera-0", 25000, () -> a.cameraReady)) return;
        // Takes last 7 s from 'recording' (5.5 s of performance), as in the e2e mode. The 4 s takes used up to camfix run 6 left
        // 0.7-2.2 s of video once the emulator's microphone set-up had run (0.3-1.8 s): takes 3/4 lost their video in runs 4/5, and
        // the same harness lost take 3's video on design8b too (A/B runs 49026343948 / 49026346694; with 7 s takes 8/8 valid on both)
        recordTake(1, 7000);
        checkTake(0);
        if (!waitFor("L-camera-1", 25000, () -> a.cameraReady)) return;

        // L-01: leave Jammi and come back; pauses shorter and longer than the emulator's 5.4 s camera release
        // Odd cycles also queue a 5.4 s job on the camera closer first: the emulator's own release took 0.1-0.8 s in this mode but
        // 5.2-5.3 s in the design modes (camfix run 49015898711); the closer is serial, so the app's release then waits behind it as
        // behind a slow camera, and the return must wait for it without blocking the main thread.
        long[] pauses = {300, 2500, 300, 6500, 150, 1200, 300, 4000};
        int good = 0; long worstMain = 0; StringBuilder d = new StringBuilder();
        for (int k = 0; k < pauses.length; k++) {
            MainProbe probe = new MainProbe();
            boolean slow = k % 2 == 1;
            if (slow) slowRelease();
            boolean away = cover(true);
            Thread.sleep(pauses[k]);
            boolean back = cover(false);
            long t0 = SystemClock.elapsedRealtime();
            String cam = cameraBack();
            long worst = probe.stop(); worstMain = Math.max(worstMain, worst);
            boolean ok = away && back && cam.startsWith("ok") && worst < 2000;
            if (ok) good++;
            d.append(" #").append(k + 1).append(slow ? " (slow release)" : "").append(" away ").append(pauses[k]).append(" ms: ").append(away && back ? "" : "COVER-FAILED ").append(cam).append(", ready after ").append(SystemClock.elapsedRealtime() - t0).append(" ms, main ").append(worst).append(" ms;");
        }
        log("L-01-background-foreground", good == pauses.length ? "PASS" : "FAIL", good + "/" + pauses.length + " cycles: camera back with a live picture, exactly one open camera, main thread never stalled 2 s (worst " + worstMain + " ms; design8b closed the camera in onPause: 5.3-5.4 s):" + d);

        // L-01b: a burst of five quick leave/return cycles, then one reopen
        MainProbe burst = new MainProbe();
        boolean covers = true;
        slowRelease();
        for (int k = 0; k < 5; k++) { covers &= cover(true); Thread.sleep(100); covers &= cover(false); Thread.sleep(100); }
        String camBurst = cameraBack();
        long worstBurst = burst.stop();
        log("L-01b-burst", covers && camBurst.startsWith("ok") && worstBurst < 2000 ? "PASS" : "FAIL", "5 leave/return cycles 100 ms apart: " + camBurst + "; longest main-thread stall " + worstBurst + " ms; " + VideoCapture.closer.stats());

        // L-02: leave Jammi while recording: the take is kept as a partial take with a complete, valid video; the camera comes back
        int before = onUi(() -> a.takes.size());
        ui(() -> a.begin(true));
        if (waitFor("L-02-recording", 15000, () -> a.recording)) {
            // Audio criterion (camfix run 3): every block the capture loop had read before the interruption must be in the take's
            // original PCM, and the saved take must be that PCM minus the same head trim normal takes get. A fixed minimum length
            // (was >= 1 s saved) measured the emulator's audio start latency and count-in trim, not the interruption: run 3 saved
            // 41344 of 109824 captured samples, the same head trim (1.1-1.5 s) as its normal takes. captureReads is incremented
            // before each blocking 2048-sample read and the block is appended before the next increment, so at count r at least
            // (r - 1) * 2048 samples are in the journal.
            Thread.sleep(2000);
            int reads2s = a.captureReads;
            Thread.sleep(1000);
            int readsAtCover = a.captureReads;
            MainProbe probe = new MainProbe();
            boolean away = cover(true);
            boolean ended = waitQuiet(20000, () -> !a.captureWorking && !a.recording);
            Thread.sleep(1500);
            boolean back = cover(false);
            String cam = cameraBack();
            long worst = probe.stop();
            List<MainActivity.Take> takes = onUi(() -> new ArrayList<>(a.takes));
            MainActivity.Take t = takes.size() > before ? takes.get(takes.size() - 1) : null;
            VideoProbe vp = t == null || t.video.isEmpty() ? null : VideoProbe.check(new File(dir, t.video));
            double[] st = vp != null && vp.ok ? frameStats(new File(dir, t.video), vp.durationUs / 2) : new double[]{-1, -1};
            long pcmSamples = t == null || t.file == null ? -1 : new File(dir, t.file).length() / 2;
            long beforeCover = Math.max(0, readsAtCover - 1) * 2048L;
            boolean live = readsAtCover - reads2s >= 15; // 1 s is 23.4 blocks: the input was still delivering when Jammi was left
            boolean audio = t != null && t.data.length() > 0 && t.data.length() + (long) t.trimFrames == pcmSamples && pcmSamples >= beforeCover && live;
            boolean take = t != null && t.partial && vp != null && vp.ok && vp.frames >= 15 && st[1] > 4 && audio;
            log("L-02-recording-interrupted", away && ended && back && take && cam.startsWith("ok") && worst < 2000 ? "PASS" : "FAIL", "left Jammi 3 s into a take: capture ended=" + ended + "; " + (t == null ? "NO TAKE SAVED" : t.name + " partial=" + t.partial + ", audio: original PCM " + pcmSamples + " samples (" + f2(pcmSamples / 48000.0) + " s), " + beforeCover + " read before leaving (blocks " + reads2s + " -> " + readsAtCover + " in the last second), saved " + t.data.length() + " + head trim " + t.trimFrames + (audio ? " = PCM" : " (MISMATCH or loss)") + "; video '" + t.video + "' " + (vp == null ? "MISSING" : vp.toString()) + ", middle frame spread " + f2(st[1])) + "; back: " + cam + "; longest main-thread stall " + worst + " ms");
            Thread.sleep(800);
            ui(() -> { if (a.sheet != null) a.sheet.dismiss(); });
        }
        if (onUi(() -> a.recording || a.captureWorking)) { log("L-02b-cleanup", "INFO", "a recording was still running: stopped before the next check"); ui(() -> a.stopAll()); waitQuiet(20000, () -> !a.captureWorking && !a.recording); }
        if (!waitQuiet(25000, () -> a.cameraReady && !a.active())) log("L-02c-ready", "FAIL", "camera not ready / app busy before the reopen checks: " + message());

        // L-03: rapid reopening - four mirror toggles 150 ms apart (each one closes and reopens the camera), then page changes
        MainProbe rapid = new MainProbe();
        slowRelease();
        for (int k = 0; k < 4; k++) { ui(() -> { a.mirror = !a.mirror; a.save(); a.closeCamera(); a.screen(); }); Thread.sleep(150); }
        String camToggle = cameraBack();
        for (int k = 0; k < 3; k++) { ui(() -> a.go("Projects")); Thread.sleep(200); ui(() -> a.go("Record")); Thread.sleep(200); }
        String camPages = cameraBack();
        long worstRapid = rapid.stop();
        log("L-03-rapid-reopen", camToggle.startsWith("ok") && camPages.startsWith("ok") && worstRapid < 2000 ? "PASS" : "FAIL", "4 camera reopens 150 ms apart: " + camToggle + "; 3 page round trips: " + camPages + "; longest main-thread stall " + worstRapid + " ms; " + VideoCapture.closer.stats());

        // L-04: two more takes after the stress (multi-take), each checked; then Preview -> close -> camera, three rounds
        recordTake(3, 7000);
        checkTake(2);
        if (!waitFor("L-camera-3", 25000, () -> a.cameraReady)) return;
        recordTake(4, 7000);
        checkTake(3);
        if (!waitFor("L-camera-4", 25000, () -> a.cameraReady)) return;
        // Preview shows the takes that have a picture; a take without video is already a FAIL (E2E-04) and must not also fail the
        // Preview rounds (camfix run 4: 4 takes, Partial 4 had no video, the compositor correctly opened 3 clips)
        int visible = onUi(() -> { int n = 0; for (MainActivity.Take t : a.takes) if (!t.archived && !t.video.isEmpty()) n++; return n; });
        int activeTakes = onUi(() -> a.activeTakeCount());
        if (visible != activeTakes) log("L-04-takes-with-video", "INFO", visible + " of " + activeTakes + " takes have a video; the Preview rounds expect " + visible + " pictures");
        repeatedPreview("L-04", visible, 3);
        String camAfter = cameraBack();
        log("L-04b-camera-after-preview", camAfter.startsWith("ok") ? "PASS" : "FAIL", "camera after the Preview rounds: " + camAfter);

        // L-05: nothing left behind - one open camera, one capture, no failed or timed-out release, no stray video file
        boolean idle = VideoCapture.closer.awaitIdle(15000);
        Thread.sleep(500);
        int devices = VideoCapture.openDevices.size(), live = VideoCapture.liveCaptures.get();
        Set<String> used = new HashSet<>();
        for (MainActivity.Take t : onUi(() -> new ArrayList<>(a.takes))) used.add(t.video);
        String current = onUi(() -> a.videoCapture == null || a.videoCapture.file == null ? "" : a.videoCapture.file.getName());
        List<String> stray = new ArrayList<>();
        for (String f : videoFiles(dir)) if (!filesBefore.contains(f) && !used.contains(f) && !f.equals(current)) stray.add(f);
        String stats = VideoCapture.closer.stats();
        boolean clean = idle && devices == 1 && live == 1 && stray.isEmpty() && stats.contains("failed 0,") && stats.contains("timeouts 0,");
        log("L-05-no-leaks", clean ? "PASS" : "FAIL", "after all cycles: closer idle=" + idle + " (" + stats + "), open cameras " + devices + " (expected 1), live captures " + live + " (expected 1), stray video files " + stray + ", takes " + onUi(() -> a.takes.size()));
        ui(() -> a.stopAll());
    }

    /** Queues a 5.4 s job on the camera closer (as long as the emulator's slowest measured CameraDevice.close()). */
    static void slowRelease() { VideoCapture.closer.close("qa: slow camera release 5.4 s", () -> SystemClock.sleep(5400)); }

    static Set<String> videoFiles(File dir) {
        Set<String> s = new HashSet<>();
        File[] all = dir.listFiles();
        if (all != null) for (File f : all) if (f.getName().startsWith("video-") && f.getName().endsWith(".mp4")) s.add(f.getName());
        return s;
    }

    /** Starts (true) or finishes (false) the opaque QaCover activity: Jammi goes through onPause/onStop, then onStart/onResume. */
    boolean cover(boolean on) throws Exception {
        if (on) {
            ui(() -> a.startActivity(new android.content.Intent(a, QaCover.class)));
            return waitQuiet(10000, () -> QaCover.resumed != null && !a.foreground);
        }
        ui(() -> { QaCover c = QaCover.resumed; if (c != null) c.finish(); });
        return waitQuiet(10000, () -> a.foreground && QaCover.resumed == null);
    }

    /** After a return or reopen: the camera is ready, its picture is live (not black, not flat), exactly one camera device is open and
     * one capture exists. Starts with "ok" when all hold. */
    String cameraBack() throws Exception {
        boolean ready = waitQuiet(25000, () -> a.cameraReady);
        double[] pic = {-1, -1};
        long end = SystemClock.elapsedRealtime() + 5000;
        while (ready && SystemClock.elapsedRealtime() < end) { pic = cameraPicture(); if (pic[1] > 4) break; Thread.sleep(250); }
        boolean idle = VideoCapture.closer.awaitIdle(10000);
        int devices = VideoCapture.openDevices.size(), live = VideoCapture.liveCaptures.get();
        boolean ok = ready && pic[1] > 4 && idle && devices == 1 && live == 1;
        return (ok ? "ok" : "BAD") + " (ready=" + ready + ", picture luma " + f2(pic[0]) + " spread " + f2(pic[1]) + ", open cameras " + devices + ", captures " + live + ", closer idle=" + idle + ")";
    }

    /** Mean luma and spread of the live camera picture (the stage's TextureView), {-1,-1} without one. */
    double[] cameraPicture() throws Exception {
        Bitmap b = onUi(() -> {
            for (int i = 0; i < a.stage.getChildCount(); i++) if (a.stage.getChildAt(i) instanceof android.view.TextureView) {
                android.view.TextureView tv = (android.view.TextureView) a.stage.getChildAt(i);
                return tv.isAvailable() ? tv.getBitmap(90, 160) : null;
            }
            return null;
        });
        if (b == null) return new double[]{-1, -1};
        double sum = 0, sq = 0; int n = 0;
        for (int y = 0; y < b.getHeight(); y += 2) for (int x = 0; x < b.getWidth(); x += 2) { int c = b.getPixel(x, y); double l = (Color.red(c) + Color.green(c) + Color.blue(c)) / 3.0; sum += l; sq += l * l; n++; }
        b.recycle();
        double mean = sum / n;
        return new double[]{mean, Math.sqrt(Math.max(0, sq / n - mean * mean))};
    }

    void phase1() throws Exception {
        ui(() -> { a.countIn = 1; a.newProject(); });
        log("E2E-01-new-project", "PASS", "project " + onUi(() -> a.projectFile) + ", mirror " + onUi(() -> a.mirror) + ", front camera " + onUi(() -> a.frontCamera));
        if (!waitFor("camera-1", 25000, () -> a.cameraReady)) return;
        recordTake(1, 7000);
        if (!checkTake(0)) return;
        if (!waitFor("camera-2", 25000, () -> a.cameraReady)) return;
        // previous take must be on screen (overlay) before and during the second recording
        boolean overlayReady = waitFor("overlay-ready", 20000, () -> visReady(1));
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
        completion("E2E-08b");
        diagnostics("E2E-08d");
    }

    void recordTake(int n, long ms) throws Exception { recordTake(n, ms, false); }

    void recordTake(int n, long ms, boolean checkOverlayDuringRecording) throws Exception {
        ui(() -> a.begin(true));
        if (!waitFor("recording-" + n, 15000, () -> a.recording)) return;
        Thread.sleep(1500);
        if (checkOverlayDuringRecording) {
            Thread.sleep(1500); // the backing transport starts after the microphone is verified
            long p0 = onUi(() -> { long[] q = positions(); return q.length > 0 ? q[0] : -1L; });
            Thread.sleep(1500);
            long p1 = onUi(() -> { long[] q = positions(); return q.length > 0 ? q[0] : -1L; });
            boolean visible = onUi(() -> { android.view.View v = visView(); return v != null && v.getVisibility() == android.view.View.VISIBLE && v.isAttachedToWindow(); });
            log("E2E-05-previous-take-visible-while-recording", visible && p1 - p0 >= 300 && p1 - p0 <= 3000 ? "PASS" : "FAIL", "overlay view visible=" + visible + ", previous take's video position advanced " + p0 + " -> " + p1 + " ms while recording take " + n);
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
        review(id);
        boolean ready = waitFor(id + "-preview-ready", 10000, () -> visReady(2) && a.playing);
        Thread.sleep(1500);
        long[] p0 = onUi(() -> positions());
        Thread.sleep(1500);
        // 0.4-8 fps software GL: after a forward catch-up a take holds its picture until the decoder passes it; allow up to 6 s
        waitQuiet(4500, () -> advancing(p0, positions()));
        long[] p1 = onUi(() -> positions());
        boolean moving = p0.length == 2 && onUi(() -> advancing(p0, p1));
        log(id + "-combined-preview", ready && moving ? "PASS" : "FAIL", "preview players ready=" + ready + ", both videos advancing: take1 " + p0[0] + "->" + p1[0] + " ms, take2 " + (p0.length > 1 ? p0[1] + "->" + p1[1] : "-") + " ms, audio playing=" + onUi(() -> a.playing));
        log("SHOT", "READY", "preview");
        Thread.sleep(2500);
        previewTransport(id);
        ui(() -> { a.stopAll(); for (android.app.Dialog d : openDialogs()) d.dismiss(); });
        Thread.sleep(800);
    }

    /** Preview engine under test: the GL compositor (0.10) or, after a GL failure, the MediaPlayer fallback. */
    /** Opens Preview like the button and waits for the camera release that comes first (0.11 camfix), so the windows that follow
     * still measure Preview itself, as when the release ran inside the tap. */
    void review(String id) throws Exception {
        ui(() -> a.reviewSession());
        cameraRelease(id);
    }

    /** 0.11 camfix: Preview opens once the camera was released off the main thread (the emulator's CameraDevice.close() takes ~5.4 s). */
    long cameraRelease(String id) throws Exception {
        long t0 = SystemClock.elapsedRealtime();
        boolean released = VideoCapture.closer.awaitIdle(15000);
        boolean open = waitQuiet(4000, () -> a.reviewOpen);
        long ms = SystemClock.elapsedRealtime() - t0;
        log(id + "-camera-release", released && open ? "INFO" : "FAIL", "camera released off the main thread, Preview open after " + ms + " ms (released=" + released + ", open=" + open + "; " + VideoCapture.closer.stats() + ")");
        return ms;
    }

    /** Main-thread responsiveness: a background thread posts a no-op every 50 ms; worst delay, including a stall still running at stop(). */
    static final class MainProbe implements Runnable {
        final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        volatile boolean run = true; volatile long worst, sentAt; final Thread t;
        MainProbe() { t = new Thread(this, "qa-main-probe"); t.start(); }
        public void run() {
            while (run) {
                final CountDownLatch done = new CountDownLatch(1);
                sentAt = SystemClock.elapsedRealtime(); h.post(done::countDown);
                try { while (!done.await(50, TimeUnit.MILLISECONDS)) if (!run) return; } catch (InterruptedException e) { return; }
                worst = Math.max(worst, SystemClock.elapsedRealtime() - sentAt); sentAt = 0;
                try { Thread.sleep(50); } catch (InterruptedException e) { return; }
            }
        }
        long stop() { run = false; long s = sentAt; if (s != 0) worst = Math.max(worst, SystemClock.elapsedRealtime() - s); try { t.join(2000); } catch (InterruptedException ignored) { } return worst; }
    }

    long[] positions() {
        StageCompositor c = a.stageCompositor;
        if (c != null) return c.positions();
        if (a.sessionVisuals == null) return new long[0];
        long[] p = new long[a.sessionVisuals.players.size()];
        for (int i = 0; i < p.length; i++) try { p[i] = a.sessionVisuals.players.get(i).getCurrentPosition(); } catch (Exception e) { p[i] = -1; }
        return p;
    }

    /** Every clip whose video has not ended moves forward, and at least one moves (a take's picture holds its last frame after its video ends, as in export). */
    boolean advancing(long[] p0, long[] p1) {
        StageCompositor c = a.stageCompositor;
        if (p0.length == 0 || p0.length != p1.length) return false;
        int moved = 0;
        for (int i = 0; i < p0.length; i++) {
            boolean ended = c != null && c.durationMs[i] > 0 && p0[i] >= c.durationMs[i] - 150;
            if (p1[i] > p0[i]) moved++; else if (!ended) return false;
        }
        return moved > 0;
    }

    boolean visReady(int n) {
        StageCompositor c = a.stageCompositor;
        if (c != null) return c.clips.size() == n && c.allReady();
        SessionVisuals v = a.sessionVisuals;
        if (v == null || v.clips.size() != n || v.ready.size() != n) return false;
        for (int i = 0; i < n; i++) if (!v.ready.get(i)) return false;
        return true;
    }

    android.view.View visView() {
        StageCompositor c = a.stageCompositor;
        if (c != null) return c.view;
        return a.sessionVisuals != null && a.sessionVisuals.views.size() > 0 ? a.sessionVisuals.views.get(0) : null;
    }

    /** design8: a key's fill colour, drawn over mid grey and sampled beside its glyph (left tenth, middle height). */
    static int[] keyFill(android.view.View v) {
        android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(Math.max(1, v.getWidth()), Math.max(1, v.getHeight()), android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas c = new android.graphics.Canvas(b); c.drawColor(0xff808080); v.draw(c);
        int px = b.getPixel(Math.max(1, v.getWidth() / 10), v.getHeight() / 2); b.recycle();
        return new int[]{(px >> 16) & 255, (px >> 8) & 255, px & 255};
    }

    List<android.app.Dialog> openDialogs() { List<android.app.Dialog> l = new ArrayList<>(); if (a.reviewDialog != null) l.add(a.reviewDialog); return l; }

    /** 0.10.1 P0 export: a normal export ends on the completion screen with stage timing; Save to Gallery is verified through MediaStore. */
    void completion(String id) throws Exception {
        ui(() -> { a.pendingExport = null; a.exportSession(false); });
        boolean done = waitFor(id + "-export", 300000, () -> !a.exporting && a.pendingExport != null);
        File out = onUi(() -> a.pendingExport);
        boolean shown = done && waitFor(id + "-shown", 8000, () -> a.completeDialog != null && a.completeDialog.isShowing());
        String summary = onUi(() -> a.getSharedPreferences("export", 0).getString("lastSummary", ""));
        log(id + "-completion-screen", shown ? "PASS" : "FAIL", "export finished on the completion screen: " + shown + "; file " + (out == null ? null : out.getName() + " " + out.length() + " bytes") + "; app message: " + message());
        log(id + "-stage-timing", summary.contains("master-analysis") && summary.contains("video-frames") && summary.contains("audio-render-mux") ? "PASS" : "FAIL", "stages: " + summary);
        if (out == null || !out.isFile()) return;
        final android.net.Uri[] uri = {null}; final String[] err = {null}; final boolean[] fin = {false};
        ui(() -> a.saveToGallery(out, (u, e) -> { uri[0] = u; err[0] = e; fin[0] = true; }));
        waitFor(id + "-gallery", 60000, () -> fin[0]);
        long size = -1;
        if (uri[0] != null) try (android.os.ParcelFileDescriptor fd = a.getContentResolver().openFileDescriptor(uri[0], "r")) { size = fd.getStatSize(); }
        log(id + "-gallery-save", uri[0] != null && size == out.length() ? "PASS" : "FAIL", "MediaStore " + uri[0] + " size " + size + " of " + out.length() + (err[0] == null ? "" : "; error " + err[0]));
        if (uri[0] != null) try { a.getContentResolver().delete(uri[0], null, null); } catch (Exception ignored) {}
        ui(() -> { if (a.completeDialog != null) a.completeDialog.dismiss(); });
        waitFor(id + "-idle", 15000, () -> !a.busy && !a.exporting);
    }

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
        // 0.10 video quality: the export must reach its bitrate (0.9.8 delivered 3.8 of 16 Mbit/s on the Redmi) and carry BT.709 SDR tags
        boolean rate = p.ok && p.stats.mbps >= 16 * 0.7 && p.stats.mbps <= 16 * 1.3;
        String mode = EncoderSetup.mode(1080, 1920);
        log(id + "-export-bitrate", rate ? "PASS" : mode.equals("default") ? "INFO" : "FAIL", "export video track measured " + p.stats + " (target 16 Mbit/s, accepted 11.2-20.8); encoder bitrate mode " + mode + (mode.equals("default") ? " (this encoder offers neither CBR nor VBR, so the rate cannot be enforced here; measure on the phone)" : ""));
        log(id + "-export-colour", "standard 1 range 2 transfer 3".equals(p.colour) ? "PASS" : "FAIL", "export colour tags: " + p.colour + " (expected BT.709=1, limited=2, SDR video=3)");
        log(id + "-export-frames", p.ok && p.stats.dropped == 0 && Math.abs(p.stats.fps - 30) < 0.5 ? "PASS" : "FAIL", "export frame timing: " + p.stats);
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
        repeatedPreview("E2E-11r", 2, 5);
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
        previewMatchesExport("E2E-15", out);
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
        fourTakes();
        tiers();
    }

    static void pcm(File f, int seconds, double step) throws Exception {
        try (FileOutputStream o = new FileOutputStream(f)) {
            byte[] b = new byte[48000 * 2 * seconds];
            for (int i = 0; i < b.length; i += 2) { short v = (short) (4000 * Math.sin(i * step)); b[i] = (byte) v; b[i + 1] = (byte) (v >> 8); }
            o.write(b);
        }
    }

    static String takeJson(String name, String pcm, String video, int slot) {
        return "{\"file\":\"" + pcm + "\",\"name\":\"" + name + "\",\"gain\":1,\"pan\":0,\"reverb\":0,\"offset\":0,\"mute\":false,\"archived\":false,\"partial\":false,\"sceneSlot\":" + slot + ",\"video\":\"" + video + "\",\"videoLeadMs\":0,\"trimFrames\":0}";
    }

    /** Session export without the 1080p assertions of verifyExport (quality presets). */
    File exportFile(String id) throws Exception {
        ui(() -> { a.pendingExport = null; a.exportSession(true); });
        boolean done = waitFor(id + "-export", 600000, () -> !a.exporting && (a.pendingExport != null || !a.busy));
        File out = onUi(() -> a.pendingExport);
        if (!done || out == null || !out.exists()) { log(id + "-export", "FAIL", "no exported file; app message: " + message()); return null; }
        File copy = new File(a.out, id + "-session.mp4");
        QaActivity.copy(out, copy);
        ui(() -> { if (a.reviewingVideo != null) a.reviewingVideo.stopPlayback(); for (android.app.Dialog d : openDialogs()) d.dismiss(); });
        return copy;
    }

    // ---------------------------------------------------------------- 4 takes: preview and export (0.10)
    void fourTakes() throws Exception {
        File dir = a.getFilesDir();
        int[][] walls = {{150, 140, 130}, {40, 90, 200}, {60, 170, 80}, {210, 190, 60}};
        StringBuilder takes = new StringBuilder();
        for (int k = 0; k < 4; k++) {
            int[] w = walls[k];
            QaActivity.synth(new File(dir, "four-" + k + ".mp4"), 1280, 720, 90, 150, (i, p) -> QaActivity.scene(p, false, w[0], w[1], w[2], 60, 70, 80, 600, i));
            pcm(new File(dir, "four-" + k + ".pcm"), 5, .01 * (k + 1));
            if (k > 0) takes.append(',');
            takes.append(takeJson("Take " + (k + 1), "four-" + k + ".pcm", "four-" + k + ".mp4", k));
        }
        String json = "{\"sharedStage\":true,\"sceneSlots\":4,\"sceneCuts\":[0,0.25,0.5,0.75,1],\"frontCamera\":true,\"name\":\"Four takes\",\"template\":\"Solo portrait\",\"serial\":4,\"preset\":\"Room\",\"effectMix\":0.3,\"metroOn\":false,\"bpm\":90,\"beatsPerBar\":4,\"takes\":[" + takes + "]}";
        try (FileOutputStream o = new FileOutputStream(new File(dir, "session-four.json"))) { o.write(json.getBytes("UTF-8")); }
        ui(() -> a.openProject("session-four.json"));
        if (!waitFor("four-open", 15000, () -> a.takes.size() == 4 && !a.busy)) return;
        review("four");
        boolean ready = waitFor("four-ready", 15000, () -> visReady(4) && a.playing);
        long[] p0 = onUi(this::positions);
        // Mandatory (owner, 0.10): every one of the 4 takes must show a later frame while playing, at any frame rate.
        // Up to 6 s for software GL at 0.4-8 fps; a take that never advances is a functional failure, never INFO.
        waitQuiet(6000, () -> advancing(p0, positions()));
        long[] p1 = onUi(this::positions);
        int moving = 0;
        for (int i = 0; i < Math.min(p0.length, p1.length); i++) if (p1[i] > p0[i]) moving++;
        long dev = avDeviation(4);
        log("E2E-16-four-take-moving", ready && moving == 4 ? "PASS" : "FAIL", "every take advances in 4-take Preview: " + moving + "/4 (" + Arrays.toString(p0) + " -> " + Arrays.toString(p1) + "), decoder errors " + onUi(() -> a.stageCompositor == null ? -1 : a.stageCompositor.decoderErrors) + fpsNote());
        log("E2E-16-four-take-preview", !ready || moving < 4 ? "FAIL" : syncStatus(dev), "4 takes in Preview: ready=" + ready + ", " + moving + "/4 videos advancing (" + Arrays.toString(p0) + " -> " + Arrays.toString(p1) + "), largest A/V deviation " + dev + " ms, decoder errors " + onUi(() -> a.stageCompositor == null ? -1 : a.stageCompositor.decoderErrors) + fpsNote());
        log("SHOT", "READY", "preview-4");
        Thread.sleep(1500);
        ui(() -> { a.stopAll(); for (android.app.Dialog d : openDialogs()) d.dismiss(); });
        Thread.sleep(800);
        File out = exportFile("E2E-17-four");
        if (out == null) return;
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        r.setDataSource(out.getAbsolutePath());
        Bitmap f = r.getFrameAtTime(2000000, MediaMetadataRetriever.OPTION_CLOSEST);
        r.release();
        int ok = 0; StringBuilder d = new StringBuilder();
        for (int k = 0; f != null && k < 4; k++) {
            int[] c = QaActivity.px(f, 135 + 270 * k, 260);
            if (QaActivity.near(c, walls[k][0], walls[k][1], walls[k][2], 45)) ok++;
            d.append(" slot ").append(k).append(' ').append(QaActivity.rgb(c)).append(" (want ").append(walls[k][0]).append('/').append(walls[k][1]).append('/').append(walls[k][2]).append(')');
        }
        log("E2E-17-four-take-export", ok == 4 ? "PASS" : "FAIL", ok + "/4 slots show their own take:" + d);
    }

    // ---------------------------------------------------------------- export plans: Free / Premium (0.10, no billing)
    static double whiteShare(Bitmap b, int[] rect) {
        int n = 0, white = 0;
        for (int y = rect[1]; y < rect[1] + rect[3]; y += 2) for (int x = rect[0]; x < rect[0] + rect[2]; x += 2) { int[] c = QaActivity.px(b, x, y); n++; if (c[0] > 200 && c[1] > 200 && c[2] > 200) white++; }
        return n == 0 ? 0 : white / (double) n;
    }

    void tiers() throws Exception {
        File dir = a.getFilesDir();
        pcm(new File(dir, "long-a.pcm"), 32, .02);
        pcm(new File(dir, "long-b.pcm"), 32, .05);
        String json = "{\"sharedStage\":true,\"sceneSlots\":2,\"sceneCuts\":[0,0.5,1],\"frontCamera\":true,\"name\":\"Long\",\"template\":\"Solo portrait\",\"serial\":2,\"preset\":\"Room\",\"effectMix\":0.3,\"metroOn\":false,\"bpm\":90,\"beatsPerBar\":4,\"takes\":[" + takeJson("Take 1", "long-a.pcm", "legacy-a.mp4", 0) + "," + takeJson("Take 2", "long-b.pcm", "legacy-b.mp4", 1) + "]}";
        try (FileOutputStream o = new FileOutputStream(new File(dir, "session-long.json"))) { o.write(json.getBytes("UTF-8")); }
        ui(() -> a.openProject("session-long.json"));
        if (!waitFor("long-open", 15000, () -> a.takes.size() == 2 && !a.busy)) return;
        android.content.SharedPreferences prefs = a.getSharedPreferences("export", 0);
        String[][] cases = {{"FREE", "1080p"}, {"PREMIUM", "720p"}};
        for (String[] c : cases) {
            prefs.edit().putString("tier", c[0]).putString("preset", c[1]).commit();
            ExportPlan plan = onUi(() -> a.exportPlan());
            File out = exportFile("E2E-18-" + c[0].toLowerCase(Locale.US));
            if (out == null) continue;
            VideoProbe p = VideoProbe.check(out);
            int[] info = new int[2];
            short[] audio = QaActivity.decodeAudio(out, info);
            double audioS = audio.length / (double) Math.max(1, info[0]) / 48000.0;
            MediaMetadataRetriever r = new MediaMetadataRetriever();
            r.setDataSource(out.getAbsolutePath());
            Bitmap f = r.getFrameAtTime(2000000, MediaMetadataRetriever.OPTION_CLOSEST);
            r.release();
            double mark = f == null ? -1 : whiteShare(f, ExportPlan.watermarkRect(p.width, p.height));
            boolean free = c[0].equals("FREE");
            int wantW = free ? 480 : c[1].equals("720p") ? 720 : 480, wantH = free ? 854 : c[1].equals("720p") ? 1280 : 854;
            boolean size = p.ok && p.width == wantW && p.height == wantH;
            boolean length = free ? audioS <= 30.05 && audioS >= 29.9 && p.durationUs <= 30_100_000 : audioS >= 31.5;
            boolean watermark = free ? mark > .03 : mark >= 0 && mark < .005;
            double target = VideoSpec.bitrate(wantW, wantH) / 1e6;
            String mode = EncoderSetup.mode(wantW, wantH);
            boolean rateMeasured = p.ok && p.stats.mbps >= target * .7 && p.stats.mbps <= target * 1.3;
            // Only constant bitrate promises the rate; VBR (and an encoder with no mode) legitimately undershoots on the synthetic, nearly static picture.
            boolean rate = rateMeasured || !mode.equals("CBR");
            log("E2E-18-" + c[0].toLowerCase(Locale.US) + "-plan", size && length && watermark && rate ? "PASS" : "FAIL", "plan " + plan + ": file " + p.width + "x" + p.height + " (want " + wantW + "x" + wantH + "), video " + p.durationUs / 1000 + " ms, audio " + String.format(Locale.US, "%.2f", audioS) + " s (session 32 s" + (free ? ", Free limit 30 s" : "") + "), watermark white share " + String.format(Locale.US, "%.3f", mark) + (free ? " (want > 0.03)" : " (want < 0.005)") + ", " + p.stats + " (target " + target + " Mbit/s, encoder mode " + mode + (rateMeasured ? "" : ", rate not enforced by this emulator encoder: measure on the phone") + ")");
        }
        prefs.edit().putString("tier", "DEVELOPER").putString("preset", "1080p").commit();
        log("E2E-18-estimate", "INFO", "Export sheet estimate for this 32 s project at 1080p: " + ExportPlan.megabytes(ExportPlan.choose(ExportPlan.Tier.DEVELOPER, "1080p", 1280, 1920).estimateBytes(32000)));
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
        boolean events = full.contains("\"review-open\"") && (full.contains("\"decoder-open\"") || full.contains("\"player-prepared\"")) && full.contains("\"visuals-closed\"");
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
        boolean copied = waitQuiet(30000, () -> { if (a.diagWorking) return false; android.content.ClipboardManager cb = (android.content.ClipboardManager) a.getSystemService(android.content.Context.CLIPBOARD_SERVICE); android.content.ClipData c = cb.getPrimaryClip(); return c != null && c.getItemCount() > 0 && String.valueOf(c.getItemAt(0).getText()).startsWith("===== Jammi diagnostics report"); });
        boolean emulatorPipe = !copied && onUi(() -> a.message != null && a.message.getText().toString().startsWith("Diagnostics copied")) && android.os.Build.HARDWARE.contains("ranchu");
        // The emulator's host clipboard bridge rejects clips over ~48 KB ("ClipboardPipe: guest clipboard size too large") and the read-back fails;
        // that is the emulator, not the app, so it is reported as INFO and must be checked on the phone.
        log(id + "-diagnostics-copy", copied ? "PASS" : emulatorPipe ? "INFO" : "FAIL", "Copy diagnostics put the report on the clipboard: " + copied + (emulatorPipe ? " (emulator clipboard bridge refuses large clips; app reported success; verify on the phone)" : "") + "; message: " + message());
        saveChecks(id);
    }

    /**
     * 0.11 sprint P0: diagnostics files were empty on the phone. Presses Save diagnostics for real (MediaStore Downloads, no dialog),
     * finds the stored file through MediaStore as any file manager would, and reads it back; then drives the folder-dialog save path
     * (onActivityResult) with a stored destination and checks every byte, and checks that a lost source never reports success.
     */
    void saveChecks(String id) throws Exception {
        long since = System.currentTimeMillis() - 2000;
        ui(() -> a.saveDiagnostics());
        boolean done = waitQuiet(60000, () -> !a.diagWorking && message().startsWith("Diagnostics saved") || message().startsWith("Downloads refused"));
        String msg = message();
        android.content.ContentResolver cr = a.getContentResolver();
        String name = "?", head = "", tail = ""; long size = -1, read = 0;
        android.net.Uri found = null;
        try (android.database.Cursor c = cr.query(android.provider.MediaStore.Downloads.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY), new String[]{android.provider.MediaStore.Downloads._ID, android.provider.MediaStore.Downloads.DISPLAY_NAME, android.provider.MediaStore.Downloads.SIZE, android.provider.MediaStore.Downloads.RELATIVE_PATH}, android.provider.MediaStore.Downloads.DISPLAY_NAME + " LIKE 'Jammi-diagnostics-%' AND " + android.provider.MediaStore.Downloads.DATE_ADDED + " >= ?", new String[]{String.valueOf(since / 1000)}, android.provider.MediaStore.Downloads.DATE_ADDED + " DESC")) {
            if (c != null && c.moveToFirst()) { found = android.content.ContentUris.withAppendedId(android.provider.MediaStore.Downloads.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY), c.getLong(0)); name = c.getString(3) + c.getString(1); size = c.getLong(2); }
        }
        if (found != null) {
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            try (InputStream in = cr.openInputStream(found)) { byte[] b = new byte[65536]; int n; while ((n = in.read(b)) > 0) all.write(b, 0, n); }
            String text = all.toString("UTF-8"); read = all.size();
            head = text.substring(0, Math.min(40, text.length())).replace('\n', ' '); tail = text.substring(Math.max(0, text.length() - 30)).replace('\n', ' ');
        }
        boolean ok = done && msg.startsWith("Diagnostics saved") && found != null && read == size && read > 20000 && head.startsWith("===== Jammi diagnostics report") && tail.contains("===== end of report =====");
        log(id + "-diagnostics-save", ok ? "PASS" : "FAIL", "Save diagnostics stored " + name + ": MediaStore size " + size + ", read back " + read + " bytes, starts '" + head + "', ends '" + tail + "'; message: " + msg);
        if (found != null) try { cr.delete(found, null, null); } catch (Exception ignored) {}
        // Folder-dialog path (MP4/WAV/ZIP and the diagnostics fallback): the destination a document picker would return.
        File source = new File(a.getCacheDir(), "qa-save-source.bin");
        byte[] data = new byte[3 * 1024 * 1024 + 17]; new java.util.Random(11).nextBytes(data);
        try (FileOutputStream o = new FileOutputStream(source)) { o.write(data); }
        android.content.ContentValues v = new android.content.ContentValues();
        v.put(android.provider.MediaStore.Downloads.DISPLAY_NAME, "qa-save-" + System.currentTimeMillis() + ".bin");
        v.put(android.provider.MediaStore.Downloads.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS + "/Jammi");
        android.net.Uri dest = cr.insert(android.provider.MediaStore.Downloads.getContentUri(android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY), v);
        // a longer older file at the destination must be truncated, not left with a stale tail
        try (OutputStream o = cr.openOutputStream(dest)) { o.write(new byte[data.length + 4096]); }
        ui(() -> { a.pendingExport = source; a.onActivityResult(11, android.app.Activity.RESULT_OK, new android.content.Intent().setData(dest)); });
        waitQuiet(30000, () -> !a.exporting && (message().startsWith("Saved ·") || message().startsWith("Save failed")));
        String m2 = message();
        ByteArrayOutputStream back = new ByteArrayOutputStream();
        try (InputStream in = cr.openInputStream(dest)) { byte[] b = new byte[65536]; int n; while ((n = in.read(b)) > 0) back.write(b, 0, n); }
        boolean same = java.util.Arrays.equals(back.toByteArray(), data);
        log(id + "-save-dialog-path", same && m2.startsWith("Saved ·") ? "PASS" : "FAIL", "picked destination holds " + back.size() + " of " + data.length + " bytes (identical " + same + ", older longer file truncated " + (back.size() == data.length) + "); message: " + m2);
        // Lost source (activity recreated while the dialog was open, before 0.11 sprint): must report failure, never "Saved".
        ui(() -> { a.pendingExport = null; a.onActivityResult(11, android.app.Activity.RESULT_OK, new android.content.Intent().setData(dest)); });
        waitQuiet(15000, () -> !a.exporting && (message().startsWith("Saved ·") || message().startsWith("Save failed")));
        String m3 = message();
        log(id + "-save-lost-source", m3.startsWith("Save failed") && m3.contains("missing") ? "PASS" : "FAIL", "save with no source file reports: " + m3);
        try { cr.delete(dest, null, null); } catch (Exception ignored) {}
        source.delete();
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

    // ---------------------------------------------------------------- Preview transport, repeated preview, preview == export (0.10)
    android.view.View reviewControl(String tag) throws Exception { return onUi(() -> a.reviewDialog == null ? null : a.reviewDialog.getWindow().getDecorView().findViewWithTag(tag)); }

    /** Frames per second the compositor drew during the last avDeviation call. */
    double lastFps = -1;

    /** Largest |video position - position the audio clock asks for| over a few samples (ms); -1 if no sample. */
    final StringBuilder detail = new StringBuilder();
    final java.util.HashMap<String, long[]> frameTimes = new java.util.HashMap<>();

    /** The picture a correct preview shows for wantMs: the last frame at or before it (+20 ms, the compositor's
     *  tolerance). Emulator camera files run at 5-10 fps with uneven gaps, so the exact time is often between frames. */
    long frameAt(String video, long wantMs) {
        long[] pts = frameTimes.get(video);
        if (pts == null) {
            java.util.ArrayList<Long> list = new java.util.ArrayList<>();
            android.media.MediaExtractor x = new android.media.MediaExtractor();
            try {
                x.setDataSource(new File(a.getFilesDir(), video).getAbsolutePath());
                for (int i = 0; i < x.getTrackCount(); i++) if (x.getTrackFormat(i).getString(android.media.MediaFormat.KEY_MIME).startsWith("video/")) { x.selectTrack(i); break; }
                while (x.getSampleTime() >= 0) { list.add(x.getSampleTime() / 1000); x.advance(); }
            } catch (Exception e) { return wantMs; } finally { x.release(); }
            pts = new long[list.size()];
            for (int i = 0; i < pts.length; i++) pts[i] = list.get(i);
            Arrays.sort(pts);
            frameTimes.put(video, pts);
        }
        long best = pts.length > 0 ? pts[0] : wantMs;
        for (long p : pts) if (p <= wantMs + 20) best = p;
        return best;
    }
    long avDeviation(int samples) throws Exception {
        long worst = -1;
        int f0 = onUi(() -> a.stageCompositor == null ? 0 : a.stageCompositor.framesDrawn);
        long n0 = System.nanoTime();
        for (int k = 0; k < samples; k++) {
            Thread.sleep(300);
            long[] d = onUi(() -> {
                StageCompositor c = a.stageCompositor;
                if (c == null) return new long[0];
                detail.setLength(0); detail.append("session ").append(a.holdMs).append(" ms: ");
                long session = a.holdMs; long[] pos = c.positions(); long[] out = new long[pos.length];
                for (int i = 0; i < pos.length; i++) { MainActivity.Take t = c.clips.get(i); long want = t.videoLeadMs + Math.round((session - t.offset) * DriftEstimate.sane(t.videoScale)); if (c.durationMs[i] > 0) want = Math.max(0, Math.min(want, c.durationMs[i] - 40)); want = frameAt(t.video, want); out[i] = pos[i] < 0 || session < t.offset ? -1 : Math.abs(pos[i] - want); detail.append(t.name).append(" shown ").append(pos[i]).append(" want ").append(want).append("; "); }
                return out;
            });
            for (long v : d) worst = Math.max(worst, v);
        }
        int f1 = onUi(() -> a.stageCompositor == null ? 0 : a.stageCompositor.framesDrawn);
        lastFps = (f1 - f0) / ((System.nanoTime() - n0) / 1e9);
        return worst;
    }

    /** Playback A/V lock can only be judged when the compositor draws near real time; the emulator's software GL draws a few fps. */
    String syncStatus(long dev) { return dev >= 0 && dev <= 250 ? "PASS" : lastFps < 15 ? "INFO" : "FAIL"; }

    String fpsNote() { return String.format(Locale.US, "; preview drew %.1f fps during the samples", lastFps) + (lastFps < 15 ? " (emulator software GL; below 15 fps playback sync is not judged here: the paused seek and preview==export checks test the clock-to-frame mapping, the phone must confirm playback)" : ""); }

    void previewTransport(String id) throws Exception {
        boolean gl = onUi(() -> a.stageCompositor != null && !a.legacyVisuals);
        log(id + "e-engine", gl ? "PASS" : "FAIL", "preview drawn by " + (gl ? "the GL compositor on the export decode path" : "the MediaPlayer fallback (GL compositor failed: " + onUi(() -> a.stageCompositor == null ? "none" : a.stageCompositor.status) + ")") + "; decoder errors " + onUi(() -> a.stageCompositor == null ? -1 : a.stageCompositor.decoderErrors));
        // a touch outside the window must not close Preview (0.9.8/0.9.9 hypothesis for the self-closing dialog)
        android.app.Dialog d = onUi(() -> a.reviewDialog);
        if (d != null) {
            ui(() -> { long t = SystemClock.uptimeMillis(); for (int action : new int[]{android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_OUTSIDE}) { android.view.MotionEvent e = android.view.MotionEvent.obtain(t, t + 40, action, -40, -60, 0); d.onTouchEvent(e); e.recycle(); } });
            Thread.sleep(700);
        }
        boolean open = onUi(() -> d != null && d.isShowing() && a.reviewOpen);
        log(id + "o-outside-touch-keeps-open", open ? "PASS" : "FAIL", "Preview still open after a touch outside its window: " + open);
        // restart from 0 (playback of the opening run may already have ended), then measure sync against the audio clock
        android.view.View restart = reviewControl("review-restart");
        if (restart != null) ui(restart::performClick);
        boolean restarted = waitFor(id + "-restart", 5000, () -> a.playing);
        Thread.sleep(1000);
        long restartAt = onUi(() -> a.holdMs);
        log(id + "t-restart", restarted && restartAt < 2200 ? "PASS" : "FAIL", "Restart: playing=" + restarted + ", clock " + restartAt + " ms about 1 s after restart");
        long dev = avDeviation(5);
        // emulator camera delivers 5-10 fps, so one frame interval (100-200 ms) is the resolution of this measurement
        log(id + "s-av-sync", syncStatus(dev), "largest |video position - audio clock position| over 5 samples during playback: " + dev + " ms (limit 250 ms on the emulator's 5-10 fps camera files)" + fpsNote());
        // pause: picture and audio stop, position holds
        android.view.View toggle = reviewControl("review-toggle");
        if (toggle != null) ui(toggle::performClick);
        Thread.sleep(800);
        for (int k = 0; k < 10; k++) { long[] x = onUi(this::positions); Thread.sleep(400); if (Arrays.equals(x, onUi(this::positions))) break; }
        long[] q0 = onUi(this::positions);
        Thread.sleep(1200);
        long[] q1 = onUi(this::positions);
        boolean held = q0.length > 0 && Arrays.equals(q0, q1) && !onUi(() -> a.playing) && onUi(() -> a.reviewOpen);
        log(id + "p-pause", held ? "PASS" : "FAIL", "after Pause: audio playing=" + onUi(() -> a.playing) + ", video positions " + Arrays.toString(q0) + " -> " + Arrays.toString(q1) + " over 1.2 s");
        // seek while paused: the picture follows the scrubbed position
        ui(() -> a.holdMs = 3000);
        Thread.sleep(1200);
        int stable = 0; for (int k = 0; k < 20 && stable < 2; k++) { long[] x = onUi(this::positions); Thread.sleep(400); stable = Arrays.equals(x, onUi(this::positions)) ? stable + 1 : 0; }
        long seekDev = avDeviation(1);
        log(id + "k-seek-paused", seekDev >= 0 && seekDev <= 250 ? "PASS" : "FAIL", "scrubbed to 3.0 s while paused: largest picture deviation " + seekDev + " ms (" + detail + "seeks " + onUi(() -> a.stageCompositor == null ? -1 : a.stageCompositor.seeks) + ")");
        // play again from there, then restart from 0
        if (toggle != null) ui(toggle::performClick);
        boolean resumed = waitFor(id + "-resume", 5000, () -> a.playing);
        Thread.sleep(1200);
        long resumedAt = onUi(() -> a.holdMs);
        long resumeDev = avDeviation(3);
        log(id + "r-resume", !resumed || resumedAt < 3000 ? "FAIL" : syncStatus(resumeDev), "Play after pause at 3.0 s: playing=" + resumed + ", clock " + resumedAt + " ms after 1.2 s, deviation " + resumeDev + " ms" + fpsNote());
        // Mix opens over Preview without closing it; mixer changes are heard live (shared LiveMixer)
        android.view.View mix = reviewControl("review-mix");
        if (mix != null) ui(mix::performClick);
        Thread.sleep(900);
        boolean both = onUi(() -> a.sheet != null && a.sheet.isShowing() && a.reviewOpen && a.mixerOpen);
        log(id + "m-mix-over-preview", both ? "PASS" : "FAIL", "Mix sheet open on top of the running Preview: " + both + ", audio playing=" + onUi(() -> a.playing));
        log("SHOT", "READY", "preview-mix");
        Thread.sleep(1500);
        ui(() -> { if (a.sheet != null) a.sheet.dismiss(); });
        Thread.sleep(500);
    }

    void repeatedPreview(String id, int takes, int rounds) throws Exception {
        int good = 0; StringBuilder detail = new StringBuilder();
        for (int k = 1; k <= rounds; k++) {
            review(id + "-" + k);
            boolean ready = waitFor(id + "-" + k, 10000, () -> visReady(takes) && a.playing);
            long[] p0 = onUi(this::positions);
            // the emulator draws 0.4-8 fps in software GL: allow up to 6 s for every take to show a later frame
            boolean moving = p0.length == takes && waitQuiet(6000, () -> advancing(p0, positions()));
            int errors = onUi(() -> a.stageCompositor == null ? -1 : a.stageCompositor.decoderErrors);
            android.view.View close = reviewControl("review-close");
            if (close != null) ui(close::performClick); else ui(() -> { for (android.app.Dialog d : openDialogs()) d.dismiss(); });
            boolean closed = waitFor(id + "-close-" + k, 4000, () -> !a.reviewOpen && !a.playing && !a.playbackWorking);
            if (ready && moving && errors == 0 && closed) good++;
            detail.append(" #").append(k).append(ready ? " ready" : " NOT-READY").append(moving ? " moving" : " STILL").append(" errors=").append(errors).append(closed ? " closed" : " NOT-CLOSED").append(';');
            Thread.sleep(600);
        }
        log(id + "-repeated-preview", good == rounds ? "PASS" : "FAIL", good + "/" + rounds + " open -> play -> close rounds clean:" + detail);
    }

    /** The paused Preview frame must show the same picture as the export at the same session time. */
    void previewMatchesExport(String id, File export) throws Exception {
        review(id);
        boolean ready = waitFor(id + "-ready", 10000, () -> visReady(2));
        android.view.View toggle = reviewControl("review-toggle");
        if (toggle != null) ui(toggle::performClick);
        waitFor(id + "-paused", 4000, () -> !a.playing && !a.playbackWorking);
        ui(() -> a.holdMs = 2000);
        Thread.sleep(1500);
        Bitmap shot = onUi(() -> a.stageCompositor == null ? null : ((android.view.TextureView) a.stageCompositor.view).getBitmap());
        int[] fr = onUi(() -> a.stageCompositor == null ? new int[4] : a.stageCompositor.frame.clone());
        MediaMetadataRetriever r = new MediaMetadataRetriever();
        r.setDataSource(export.getAbsolutePath());
        Bitmap ex = r.getFrameAtTime(2000000, MediaMetadataRetriever.OPTION_CLOSEST);
        r.release();
        if (shot == null || ex == null || fr[2] <= 0) { log(id + "-preview-equals-export", "FAIL", "no preview frame (" + (shot != null) + ") or export frame (" + (ex != null) + "), ready=" + ready); }
        else {
            // export-frame coordinates -> preview pixels (frame[] has y from the bottom, GL style)
            int top = shot.getHeight() - fr[1] - fr[3];
            double sum = 0; int n = 0, worst = 0;
            for (int gy = 1; gy < 48; gy++) for (int gx = 1; gx < 27; gx++) {
                int ex0 = gx * 40, ey0 = gy * 40;
                int[] e = QaActivity.px(ex, ex0, ey0), v = QaActivity.px(shot, fr[0] + ex0 * fr[2] / 1080, top + ey0 * fr[3] / 1920);
                int dv = (Math.abs(e[0] - v[0]) + Math.abs(e[1] - v[1]) + Math.abs(e[2] - v[2])) / 3;
                sum += dv; n++; worst = Math.max(worst, dv);
            }
            double mae = sum / n;
            int[] l = QaActivity.px(shot, fr[0] + 270 * fr[2] / 1080, top + 150 * fr[3] / 1920), rr = QaActivity.px(shot, fr[0] + 810 * fr[2] / 1080, top + 150 * fr[3] / 1920);
            boolean identity = QaActivity.near(l, 150, 140, 130, 45) && QaActivity.near(rr, 40, 90, 200, 45);
            log(id + "-preview-equals-export", identity && mae <= 12 ? "PASS" : "FAIL", "paused Preview at 2.0 s vs export frame at 2.0 s: mean abs difference " + f2(mae) + " (limit 12 of 255) over 1222 grid points, worst point " + worst + " (feather edges and encoder blur); slot walls in preview " + QaActivity.rgb(l) + " / " + QaActivity.rgb(rr) + " (take A 150/140/130, take B 40/90/200); preview frame " + fr[2] + "x" + fr[3]);
            try (FileOutputStream o = new FileOutputStream(new File(a.out, id + "-preview.png"))) { shot.compress(Bitmap.CompressFormat.PNG, 100, o); }
        }
        ui(() -> { a.stopAll(); for (android.app.Dialog d : openDialogs()) d.dismiss(); });
        Thread.sleep(800);
    }
}
