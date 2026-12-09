package com.jammi.studio;

import java.util.ArrayList;
import java.util.Locale;

/**
 * Per-stage export timing (0.10.1). The 0.10.0 phone report showed a 68.5 s export reaching 95% after 501 s and a
 * 3-take export finishing in 96.8 s, with no way to tell which stage took the time. Each stage is started by name; the
 * previous one ends at that moment. Pure Java (clock injected) so it is JVM-tested.
 */
final class ExportTimeline {
    interface Clock { long nowMs(); }

    final Clock clock;
    final ArrayList<String> names = new ArrayList<>();
    final ArrayList<long[]> spans = new ArrayList<>(); // {startMs, endMs or -1}
    final long startedMs;
    int videoFrames;

    ExportTimeline(Clock clock) { this.clock = clock; startedMs = clock.nowMs(); }

    synchronized void stage(String name) {
        long now = clock.nowMs();
        end(now);
        names.add(name);
        spans.add(new long[]{now, -1});
    }

    private void end(long now) { if (!spans.isEmpty() && spans.get(spans.size() - 1)[1] < 0) spans.get(spans.size() - 1)[1] = now; }

    synchronized void finish() { end(clock.nowMs()); }

    /** The stage that is running (or the last one), "" before the first. */
    synchronized String current() { return names.isEmpty() ? "" : names.get(names.size() - 1); }

    synchronized long ms(String name) {
        long total = 0, now = clock.nowMs();
        for (int i = 0; i < names.size(); i++) if (names.get(i).equals(name)) total += (spans.get(i)[1] < 0 ? now : spans.get(i)[1]) - spans.get(i)[0];
        return total;
    }

    synchronized long totalMs() { return clock.nowMs() - startedMs; }

    /** "analysis 9.1s · video-frames 80.2s (25.4 fps) · audio-mux 6.0s · total 96.8s" */
    synchronized String summary() {
        StringBuilder b = new StringBuilder();
        ArrayList<String> seen = new ArrayList<>();
        for (String n : names) {
            if (seen.contains(n)) continue;
            seen.add(n);
            long ms = ms(n);
            b.append(b.length() == 0 ? "" : " · ").append(n).append(String.format(Locale.US, " %.1fs", ms / 1000.0));
            if (n.equals("video-frames") && videoFrames > 0 && ms > 0) b.append(String.format(Locale.US, " (%.1f fps)", videoFrames * 1000.0 / ms));
        }
        return b.append(String.format(Locale.US, "%stotal %.1fs", b.length() == 0 ? "" : " · ", totalMs() / 1000.0)).toString();
    }
}
