package com.jammi.studio;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.nio.channels.FileChannel;

/**
 * Mono 16-bit PCM. Recorded takes are memory-mapped from their journal file, so a project of any
 * length never occupies the Java heap; the OS pages audio in on demand. The original file is never written.
 */
abstract class Pcm {
    static final Pcm EMPTY = of(new short[0]);

    abstract int length();

    abstract short get(int index);

    /** Wraps an array without copying (used by tests and synthetic sources). */
    static Pcm of(final short[] samples) {
        return new Pcm() {
            int length() { return samples.length; }
            short get(int index) { return samples[index]; }
        };
    }

    /** Maps a little-endian 16-bit PCM file read-only, skipping {@code trimFrames} leading samples. */
    static Pcm map(File file, long trimFrames) throws IOException {
        long frames = file.length() / 2;
        long start = Math.max(0, Math.min(trimFrames, frames));
        long count = frames - start;
        if (count == 0) return EMPTY;
        if (count * 2 > Integer.MAX_VALUE) throw new IOException("Recording longer than 6 hours cannot be opened.");
        try (RandomAccessFile raf = new RandomAccessFile(file, "r"); FileChannel channel = raf.getChannel()) {
            final ShortBuffer buffer = channel.map(FileChannel.MapMode.READ_ONLY, start * 2, count * 2)
                    .order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
            final int length = buffer.limit();
            return new Pcm() {
                int length() { return length; }
                short get(int index) { return buffer.get(index); }
            };
        }
    }
}
