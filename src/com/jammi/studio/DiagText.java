package com.jammi.studio;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Plain-Java text helpers for the diagnostics report (no Android classes, so the JVM tests can measure them):
 * problem detection in Diag JSON lines, readable timestamps, A/V coverage per take, stack traces, and a size
 * limit that keeps the summary and the newest log lines.
 */
final class DiagText {
    private DiagText() {}

    private static final Pattern EVENT = Pattern.compile("\"event\":\"([^\"]*)\"");
    private static final Pattern AREA = Pattern.compile("\"area\":\"([^\"]*)\"");
    private static final Pattern TIME = Pattern.compile("\"t\":(\\d{10,})");
    private static final String[] PROBLEM_WORDS = {"error", "fail", "crash", "stall", "missing", "without-video", "fallback", "exception", "unavailable"};

    static String field(Pattern p, String line) {
        Matcher m = p.matcher(line == null ? "" : line);
        return m.find() ? m.group(1) : "";
    }

    static String event(String line) { return field(EVENT, line); }

    static String area(String line) { return field(AREA, line); }

    /** True for Diag lines that describe a failure: player errors, failed playback/export, crashes, stalls, missing media. */
    static boolean isProblem(String line) {
        String e = event(line).toLowerCase(Locale.US);
        if (e.isEmpty()) return false;
        for (String w : PROBLEM_WORDS) if (e.contains(w)) return true;
        return false;
    }

    /** Preview, playback and lifecycle events: what happened around a Preview failure. */
    static boolean isPreviewTimeline(String line) {
        String a = area(line), e = event(line);
        return a.equals("composition") || a.equals("playback") || (a.equals("app") && (e.equals("pause") || e.equals("resume") || e.equals("stop") || e.equals("stop-all") || e.equals("crash") || e.equals("start")));
    }

    private static final Pattern LOGCAT = Pattern.compile("^\\S+\\s+\\S+\\s+\\d+\\s+\\d+\\s+([VDIWEFA])\\s");
    private static final String[] MEDIA_TAGS = {"MediaPlayer", "MediaCodec", "NuPlayer", "CCodec", "ACodec", "Camera", "AudioTrack", "AudioRecord", "SurfaceTexture", "BufferQueue", "AndroidRuntime", "Jammi"};

    /** Logcat "threadtime" line worth reporting: warning or worse, or any media/camera/audio framework line. Jammi's own Diag lines are already in the report. */
    static boolean logcatRelevant(String line) {
        if (line == null || line.contains("JammiDiag")) return false;
        Matcher m = LOGCAT.matcher(line);
        if (m.find() && "WEFA".indexOf(m.group(1).charAt(0)) >= 0) return true;
        for (String tag : MEDIA_TAGS) if (line.contains(tag)) return true;
        return false;
    }

    /** Report files the share provider may serve: "Jammi-diagnostics-<digits>.txt" only (no paths, no other files). */
    static boolean safeReportName(String name) {
        return name != null && name.matches("Jammi-diagnostics-[0-9]{1,20}\\.txt");
    }

    static String reportName(long timeMs) { return "Jammi-diagnostics-" + timeMs + ".txt"; }

    /** File name for Save diagnostics in Downloads/Jammi: readable local date and time, never two equal names a second apart. */
    static String savedName(long timeMs, TimeZone zone) {
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US);
        f.setTimeZone(zone);
        return "Jammi-diagnostics-" + f.format(new Date(timeMs)) + ".txt";
    }

    /**
     * Share reports to delete before a new one is written: every file that is not a report, and the reports beyond the
     * {@code keep} newest. A share target may read its file after Jammi made the next report (0.11 sprint: every older
     * report was deleted at each share, so a late reader got nothing).
     */
    static List<String> staleReports(List<String> names, int keep) {
        ArrayList<String> reports = new ArrayList<>(), stale = new ArrayList<>();
        for (String n : names) if (safeReportName(n)) reports.add(n); else stale.add(n);
        reports.sort((x, y) -> Long.compare(reportTime(y), reportTime(x)));
        for (int i = keep; i < reports.size(); i++) stale.add(reports.get(i));
        return stale;
    }

    static long reportTime(String name) {
        try { return Long.parseLong(name.substring("Jammi-diagnostics-".length(), name.length() - 4)); } catch (RuntimeException e) { return 0; }
    }

    /** Index of the first line of the current app session (the last "app start" event); 0 when the log has none. */
    static int sessionStart(List<String> lines) {
        for (int i = lines.size() - 1; i >= 0; i--) if (area(lines.get(i)).equals("app") && event(lines.get(i)).equals("start")) return i;
        return 0;
    }

    /** The beginning of a report, cut at a line end, for the message body of a share (the full report is attached). */
    static String firstLines(String text, int maxChars) {
        if (text.length() <= maxChars) return text;
        int nl = text.lastIndexOf('\n', maxChars);
        return text.substring(0, nl > 0 ? nl + 1 : maxChars) + "… (full report attached)\n";
    }

    interface Filter { boolean keep(String line); }

    /** The newest {@code max} lines accepted by the filter, oldest first. */
    static List<String> newest(List<String> lines, Filter f, int max) {
        ArrayList<String> out = new ArrayList<>();
        for (int i = lines.size() - 1; i >= 0 && out.size() < max; i--) if (f.keep(lines.get(i))) out.add(0, lines.get(i));
        return out;
    }

    static int count(List<String> lines, Filter f) {
        int n = 0;
        for (String l : lines) if (f.keep(l)) n++;
        return n;
    }

    /** Prefixes a Diag JSON line with its local wall-clock time, e.g. "13:55:41.207 {...}". */
    static String readable(String line, TimeZone zone) {
        String t = field(TIME, line);
        if (t.isEmpty()) return line;
        try {
            SimpleDateFormat f = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US);
            f.setTimeZone(zone);
            return f.format(new Date(Long.parseLong(t))) + "  " + line;
        } catch (Exception e) {
            return line;
        }
    }

    /**
     * A/V coverage of one take with the formula shared by preview and export:
     * videoTime(sessionMs) = videoLeadMs + (sessionMs - offset) * scale. The take's audio spans
     * [offset, offset + audioMs]; the picture exists for video times [0, videoMs].
     */
    static String syncSummary(long offsetMs, long videoLeadMs, double scale, long audioMs, long videoMs) {
        StringBuilder s = new StringBuilder();
        s.append("audio starts at ").append(signed(offsetMs)).append(" ms in the session, lasts ").append(seconds(audioMs)).append(" s");
        s.append(" · video lead ").append(videoLeadMs).append(" ms");
        s.append(" · drift ").append(String.format(Locale.US, "%+.0f ppm", (scale - 1) * 1e6));
        s.append(String.format(Locale.US, " (%+.1f ms over the take)", audioMs * (scale - 1)));
        if (videoMs <= 0) return s.append(" · no picture").toString();
        long startGap = Math.max(0, -videoLeadMs);
        long needEnd = videoLeadMs + Math.round(audioMs * scale);
        long endGap = Math.max(0, needEnd - videoMs);
        if (startGap == 0 && endGap == 0) s.append(" · picture covers the whole take");
        if (startGap > 0) s.append(" · NO PICTURE for the first ").append(startGap).append(" ms");
        if (endGap > 0) s.append(" · NO PICTURE for the last ").append(endGap).append(" ms");
        return s.toString();
    }

    static String signed(long v) { return (v >= 0 ? "+" : "") + v; }

    static String seconds(long ms) { return String.format(Locale.US, "%.1f", ms / 1000.0); }

    /** One-line exception with up to {@code maxFrames} frames per throwable and its cause chain. */
    static String stack(Throwable t, int maxFrames) {
        StringBuilder s = new StringBuilder();
        int depth = 0;
        while (t != null && depth < 4) {
            if (depth > 0) s.append(" | caused by: ");
            s.append(t.getClass().getName());
            if (t.getMessage() != null) s.append(": ").append(t.getMessage());
            StackTraceElement[] frames = t.getStackTrace();
            for (int i = 0; i < Math.min(maxFrames, frames.length); i++) s.append(" | at ").append(frames[i]);
            if (frames.length > maxFrames) s.append(" | … ").append(frames.length - maxFrames).append(" more");
            t = t.getCause();
            depth++;
        }
        return s.toString();
    }

    /**
     * Joins a summary and a log so the result is at most {@code max} characters. The summary is kept first; when
     * the log does not fit, its oldest lines are dropped (whole lines only) and a marker says how much was left out.
     */
    static String fit(String head, String log, int max) {
        if (head.length() + log.length() <= max) return head + log;
        String marker = "… %d earlier characters of the log omitted here; use Share diagnostics for the full report …\n";
        if (head.length() + 120 >= max) return head.substring(0, Math.max(0, max - 1)) + "…";
        int room = max - head.length() - String.format(Locale.US, marker, log.length()).length();
        int start = log.length() - Math.max(0, room);
        int nl = log.indexOf('\n', start);
        start = nl < 0 ? log.length() : nl + 1;
        return head + String.format(Locale.US, marker, start) + log.substring(start);
    }

    /** sync1: Android's org.json refuses NaN and infinite numbers, and Diag.log used to lose the whole event; such values become text. */
    static Object jsonSafe(Object v) {
        if (v instanceof Double && !Double.isFinite((Double) v)) return String.valueOf(v);
        if (v instanceof Float && !Float.isFinite((Float) v)) return String.valueOf(v);
        return v;
    }
}
