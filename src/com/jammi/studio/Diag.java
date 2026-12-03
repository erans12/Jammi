package com.jammi.studio;

import java.io.File;
import java.io.FileOutputStream;

/**
 * Structured diagnostics: one JSON object per line in files/diagnostics.log (rotated at 512 kB) and logcat
 * tag "JammiDiag". Areas: camera, encoder, take, mic, composition, export, project. Never throws.
 */
final class Diag {
    private static File file;

    static synchronized void init(File dir) {
        file = new File(dir, "diagnostics.log");
    }

    static File file() { return file; }

    static void log(String area, String event, Object... keyValues) {
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("t", System.currentTimeMillis());
            o.put("area", area);
            o.put("event", event);
            for (int i = 0; i + 1 < keyValues.length; i += 2) o.put(String.valueOf(keyValues[i]), keyValues[i + 1] == null ? org.json.JSONObject.NULL : keyValues[i + 1]);
            String line = o.toString();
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
