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
}
