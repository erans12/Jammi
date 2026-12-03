package com.jammi.studio;

import android.media.MediaExtractor;
import android.media.MediaFormat;
import java.io.File;

/** Inspects a recorded MP4 before it is registered with a take: exists, has a video track and frames. */
final class VideoProbe {
    boolean ok;
    String reason = "";
    long bytes, durationUs;
    int frames, width, height, rotation;

    static VideoProbe check(File file) {
        VideoProbe p = new VideoProbe();
        if (file == null || !file.exists()) { p.reason = "video file missing"; return p; }
        p.bytes = file.length();
        if (p.bytes < 1024) { p.reason = "video file empty (" + p.bytes + " bytes)"; return p; }
        MediaExtractor ex = new MediaExtractor();
        try {
            ex.setDataSource(file.getAbsolutePath());
            int track = -1;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                if (f.getString(MediaFormat.KEY_MIME).startsWith("video/")) {
                    track = i;
                    p.width = f.getInteger(MediaFormat.KEY_WIDTH);
                    p.height = f.getInteger(MediaFormat.KEY_HEIGHT);
                    if (f.containsKey(MediaFormat.KEY_ROTATION)) p.rotation = f.getInteger(MediaFormat.KEY_ROTATION);
                    if (f.containsKey(MediaFormat.KEY_DURATION)) p.durationUs = f.getLong(MediaFormat.KEY_DURATION);
                }
            }
            if (track < 0) { p.reason = "no video track"; return p; }
            ex.selectTrack(track);
            while (ex.getSampleTime() >= 0) { p.frames++; ex.advance(); }
            p.ok = p.frames > 0;
            if (!p.ok) p.reason = "video track has no frames";
        } catch (Exception e) {
            p.reason = "unreadable video: " + e.getMessage();
        } finally {
            ex.release();
        }
        return p;
    }

    public String toString() {
        return ok ? frames + " frames, " + width + "x" + height + " rot " + rotation + ", " + durationUs / 1000 + " ms, " + bytes / 1024 + " KiB" : reason;
    }
}
