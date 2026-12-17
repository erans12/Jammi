package com.jammi.studio;

import java.io.File;
import java.io.FileOutputStream;

/**
 * Structured diagnostics: one JSON object per line in files/diagnostics.log (rotated at 512 kB) and logcat
 * tag "JammiDiag". Areas: app, camera, encoder, capture, input, take, playback, composition, export, project, mix. Never throws.
 */
final class Diag {
    private static File file;

    static synchronized void init(File dir) {
        file = new File(dir, "diagnostics.log");
    }

    static File file() { return file; }

    /** Logs an exception with a bounded stack trace (cause chain included). */
    static void error(String area, String event, Throwable t, Object... keyValues) {
        Object[] all = java.util.Arrays.copyOf(keyValues, keyValues.length + 2);
        all[keyValues.length] = "stack";
        all[keyValues.length + 1] = DiagText.stack(t, 14);
        log(area, event, all);
    }

    /** Records uncaught exceptions (any thread) before the platform handler ends the process. */
    static void installCrashHandler() {
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        if (previous instanceof Recorder) return;
        Thread.setDefaultUncaughtExceptionHandler(new Recorder(previous));
    }

    private static final class Recorder implements Thread.UncaughtExceptionHandler {
        final Thread.UncaughtExceptionHandler previous;
        Recorder(Thread.UncaughtExceptionHandler previous) { this.previous = previous; }
        public void uncaughtException(Thread thread, Throwable t) {
            error("app", "crash", t, "thread", thread.getName());
            if (previous != null) previous.uncaughtException(thread, t);
        }
    }

    /** One diagnostics line. sync1: Android's org.json refuses NaN and infinite numbers ("Forbidden numeric value") and the whole
     * event used to vanish in log()'s catch; such values are written as text ("NaN") instead. */
    static String line(long t, String area, String event, Object... keyValues) throws org.json.JSONException {
        org.json.JSONObject o = new org.json.JSONObject();
        o.put("t", t);
        o.put("area", area);
        o.put("event", event);
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            Object v = DiagText.jsonSafe(keyValues[i + 1]);
            o.put(String.valueOf(keyValues[i]), v == null ? org.json.JSONObject.NULL : v);
        }
        return o.toString();
    }

    static void log(String area, String event, Object... keyValues) {
        try {
            String line = line(System.currentTimeMillis(), area, event, keyValues);
            android.util.Log.i("JammiDiag", line);
            synchronized (Diag.class) {
                if (file == null) return;
                if (file.length() > 512 * 1024) {
                    File old = new File(file.getParentFile(), "diagnostics.1.log");
                    old.delete();
                    file.renameTo(old);
                }
                try (FileOutputStream out = new FileOutputStream(file, true)) {
                    out.write((line + "\n").getBytes("UTF-8"));
                }
            }
        } catch (Throwable ignored) {
        }
    }
}
