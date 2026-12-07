package com.jammi.studio;

/** Sequential interleaved 16-bit audio, produced on demand so exports never hold a whole mix in memory. */
interface PcmStream {
    int channels();

    /** Total frames this stream will deliver. */
    long frames();

    /** Fills up to {@code maxFrames} interleaved frames; returns frames written, 0 at the end. */
    int read(short[] destination, int maxFrames);

    /** Array-backed stream, kept for callers that already hold samples. */
    static PcmStream of(final short[] interleaved, final int channels) {
        return new PcmStream() {
            int position;

            public int channels() { return channels; }

            public long frames() { return interleaved.length / channels; }

            public int read(short[] destination, int maxFrames) {
                int n = Math.min(maxFrames, interleaved.length / channels - position);
                if (n <= 0) return 0;
                System.arraycopy(interleaved, position * channels, destination, 0, n * channels);
                position += n;
                return n;
            }
        };
    }

    /** The first {@code frames} frames of {@code in} (Free tier length limit). */
    static PcmStream limit(final PcmStream in, final long frames) {
        if (frames >= in.frames()) return in;
        return new PcmStream() {
            long done;

            public int channels() { return in.channels(); }

            public long frames() { return frames; }

            public int read(short[] destination, int maxFrames) {
                int n = (int) Math.min(maxFrames, frames - done);
                if (n <= 0) return 0;
                n = in.read(destination, n);
                done += n;
                return n;
            }
        };
    }
}
