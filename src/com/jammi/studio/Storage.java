package com.jammi.studio;

import java.io.File;

/** Disk-space policy for recording: refuse to start when space is short and stop cleanly before it runs out. */
final class Storage {
    /** Camera H.264 at up to 16 Mbit/s + 96 kB/s PCM: about 2.1 MB per second of take. */
    static final long BYTES_PER_SECOND = 2_100_000L;
    static final long MIN_START_BYTES = 400L * 1024 * 1024;   // ~3 minutes of headroom before starting
    static final long MIN_RUNNING_BYTES = 150L * 1024 * 1024; // stop and save before the disk is full
    /** MP4 files from the platform muxer stay below 4 GB at this length; the take ends with a clear message. */
    static final int MAX_TAKE_MINUTES = 30;
    static final long MAX_TAKE_FRAMES = 48000L * 60 * MAX_TAKE_MINUTES;

    static long freeBytes(File dir) {
        try {
            return new android.os.StatFs(dir.getAbsolutePath()).getAvailableBytes();
        } catch (Throwable e) {
            return dir.getUsableSpace();
        }
    }
}
