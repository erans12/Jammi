package com.jammi.studio;

import java.io.IOException;
import java.io.OutputStream;

/** Streams a 16-bit PCM WAV file with a correct header for the stream's known length. */
final class Wav {
    static void write(PcmStream audio, OutputStream out) throws IOException {
        int channels = audio.channels();
        long dataBytes = audio.frames() * channels * 2;
        if (dataBytes > 0xffffffffL - 36) throw new IOException("Mix is too long for a WAV file");
        java.nio.ByteBuffer h = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        h.put(new byte[]{'R', 'I', 'F', 'F'}).putInt((int) (36 + dataBytes)).put(new byte[]{'W', 'A', 'V', 'E', 'f', 'm', 't', ' '})
                .putInt(16).putShort((short) 1).putShort((short) channels).putInt(48000).putInt(48000 * channels * 2)
                .putShort((short) (channels * 2)).putShort((short) 16).put(new byte[]{'d', 'a', 't', 'a'}).putInt((int) dataBytes);
        out.write(h.array());
        short[] block = new short[4096 * channels];
        byte[] bytes = new byte[block.length * 2];
        long written = 0;
        int n;
        while ((n = audio.read(block, 4096)) > 0) {
            for (int i = 0; i < n * channels; i++) {
                bytes[i * 2] = (byte) block[i];
                bytes[i * 2 + 1] = (byte) (block[i] >> 8);
            }
            out.write(bytes, 0, n * channels * 2);
            written += n;
        }
        if (written != audio.frames()) throw new IOException("Mix ended early (" + written + " of " + audio.frames() + " frames)");
    }
}
