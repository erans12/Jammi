package com.jammi.studio;

import android.media.*;
import java.io.*;
import java.nio.*;

/**
 * Copies camera H.264 without re-encoding and encodes the (mastered) audio to AAC-LC 320 kbps.
 * Sync: the AAC encoder's priming delay is measured on this device once and removed from the audio, and
 * video timestamps are rescaled by the take's measured microphone/system clock ratio (drift correction).
 */
final class VideoExport {
    static final int FALLBACK_AAC_DELAY = 2048;
    private static volatile int measuredDelay = -1;

    static void write(File video, short[] pcm, long leadMs, File result) throws Exception {
        write(video, pcm, leadMs, result, 1);
    }

    static void write(File video, short[] pcm, long leadMs, File result, int channels) throws Exception {
        write(video, pcm, leadMs, result, channels, () -> false);
    }

    static void write(File video, short[] pcm, long leadMs, File result, int channels, java.util.function.BooleanSupplier cancelled) throws Exception {
        write(video, PcmStream.of(pcm, channels), leadMs, 1.0, result, cancelled);
    }

    static void write(File video, PcmStream audio, long leadMs, double videoScale, File result, java.util.function.BooleanSupplier cancelled) throws Exception {
        int channels = audio.channels();
        int delay = aacDelayFrames(channels);
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec codec = null;
        MediaMuxer mux = null;
        boolean muxStarted = false, success = false;
        try {
            extractor.setDataSource(video.getAbsolutePath());
            int inputVideo = -1;
            MediaFormat vf = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                if (f.getString(MediaFormat.KEY_MIME).startsWith("video/")) { inputVideo = i; vf = f; break; }
            }
            if (vf == null) throw new IOException("Video track is missing");
            extractor.selectTrack(inputVideo);
            mux = new MediaMuxer(result.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            MediaMetadataRetriever meta = new MediaMetadataRetriever();
            try {
                meta.setDataSource(video.getAbsolutePath());
                String rotation = meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
                if (rotation != null) mux.setOrientationHint(Integer.parseInt(rotation));
            } finally { meta.release(); }
            int videoTrack = mux.addTrack(vf);
            codec = MediaCodec.createEncoderByType("audio/mp4a-latm");
            codec.configure(aacFormat(channels), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec.start();

            // Timeline: leadMs of silence (or trimmed audio when negative), minus the encoder's priming.
            long padding = Math.min(48000L * 5, Math.max(0, leadMs * 48));
            long trim = Math.max(0, -leadMs * 48);
            if (delay <= padding) padding -= delay; else { trim += delay - padding; padding = 0; }
            long skip = Math.min(trim, audio.frames());
            // Silence of the same length at the end keeps audio and video durations equal.
            long total = padding + audio.frames() - skip + delay;
            short[] block = new short[4096 * channels];
            while (skip > 0) { int n = audio.read(block, (int) Math.min(4096, skip)); if (n <= 0) break; skip -= n; }

            int audioTrack = -1;
            long pos = 0;
            boolean inputDone = false, outputDone = false;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            long idle = System.currentTimeMillis();
            short[] pending = new short[0];
            int pendingAt = 0;
            while (!outputDone) {
                if (cancelled.getAsBoolean()) throw new IOException("Export cancelled");
                if (System.currentTimeMillis() - idle > 30000) throw new IOException("Audio encoding stalled");
                if (!inputDone) {
                    int in = codec.dequeueInputBuffer(10000);
                    if (in >= 0) {
                        ByteBuffer b = codec.getInputBuffer(in);
                        b.clear();
                        b.order(ByteOrder.LITTLE_ENDIAN);
                        int frames = (int) Math.min(b.remaining() / 2 / channels, total - pos);
                        for (int j = 0; j < frames; j++) {
                            long at = pos + j;
                            if (at < padding) { for (int c = 0; c < channels; c++) b.putShort((short) 0); continue; }
                            if (pendingAt >= pending.length) {
                                int n = audio.read(block, 4096);
                                pending = n > 0 ? java.util.Arrays.copyOf(block, n * channels) : new short[channels];
                                pendingAt = 0;
                            }
                            for (int c = 0; c < channels; c++) b.putShort(pending[pendingAt++]);
                        }
                        long pts = pos * 1000000L / 48000;
                        pos += frames;
                        boolean end = pos >= total;
                        codec.queueInputBuffer(in, 0, frames * 2 * channels, pts, end ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
                        inputDone = end;
                        idle = System.currentTimeMillis();
                    }
                }
                int out = codec.dequeueOutputBuffer(info, 10000);
                if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    audioTrack = mux.addTrack(codec.getOutputFormat());
                    mux.start();
                    muxStarted = true;
                } else if (out >= 0) {
                    ByteBuffer b = codec.getOutputBuffer(out);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0) {
                        if (!muxStarted) throw new IOException("Missing AAC format");
                        b.position(info.offset);
                        b.limit(info.offset + info.size);
                        mux.writeSampleData(audioTrack, b, info);
                    }
                    outputDone = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    codec.releaseOutputBuffer(out, false);
                    idle = System.currentTimeMillis();
                }
            }
            ByteBuffer buffer = ByteBuffer.allocate(8 * 1024 * 1024);
            MediaCodec.BufferInfo vi = new MediaCodec.BufferInfo();
            long leadUs = leadMs * 1000, lastPts = -1;
            double scale = DriftEstimate.sane(videoScale);
            while (true) {
                if (cancelled.getAsBoolean()) throw new IOException("Export cancelled");
                buffer.clear();
                int n = extractor.readSampleData(buffer, 0);
                if (n < 0) break;
                long pts = extractor.getSampleTime();
                if (scale != 1) pts = Math.max(0, leadUs + Math.round((pts - leadUs) / scale));
                if (pts <= lastPts) pts = lastPts + 1;
                lastPts = pts;
                vi.set(0, n, pts, extractor.getSampleFlags());
                mux.writeSampleData(videoTrack, buffer, vi);
                extractor.advance();
            }
            mux.stop();
            muxStarted = false;
            success = true;
        } finally {
            extractor.release();
            if (codec != null) { try { codec.stop(); } catch (Exception e) {} codec.release(); }
            if (mux != null) { if (muxStarted) try { mux.stop(); } catch (Exception e) {} mux.release(); }
            if (!success) result.delete();
        }
    }

    static MediaFormat aacFormat(int channels) {
        MediaFormat af = MediaFormat.createAudioFormat("audio/mp4a-latm", 48000, channels);
        af.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        af.setInteger(MediaFormat.KEY_BIT_RATE, 320000);
        af.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384);
        return af;
    }

    /**
     * Frames of silence this device's AAC encoder puts in front of the audio (priming). Measured once by
     * encoding a known burst and decoding it again; falls back to the common 2048 if the probe fails.
     */
    static int aacDelayFrames(int channels) {
        int cached = measuredDelay;
        if (cached >= 0) return cached;
        int value = FALLBACK_AAC_DELAY;
        try {
            int measured = measureAacDelay(channels);
            if (measured >= 0 && measured <= 8192) value = measured;
        } catch (Throwable e) {
            android.util.Log.w("Jammi", "AAC delay probe failed; using " + FALLBACK_AAC_DELAY, e);
        }
        measuredDelay = value;
        return value;
    }

    static final int PROBE_AT = 4800, PROBE_FRAMES = 24000;

    static short[] probeSignal() {
        short[] s = new short[PROBE_FRAMES];
        for (int i = 0; i < 480; i++) {
            double w = Math.sin(Math.PI * i / 480);
            s[PROBE_AT + i] = (short) Math.round(20000 * w * w * Math.sin(2 * Math.PI * 1000 * i / 48000.0));
        }
        return s;
    }

    static int measureAacDelay(int channels) throws Exception {
        short[] mono = probeSignal();
        MediaCodec enc = MediaCodec.createEncoderByType("audio/mp4a-latm");
        MediaCodec dec = null;
        try {
            enc.configure(aacFormat(channels), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            enc.start();
            java.util.ArrayList<byte[]> packets = new java.util.ArrayList<>();
            java.util.ArrayList<Long> times = new java.util.ArrayList<>();
            MediaFormat outFormat = null;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            int pos = 0;
            boolean inDone = false, outDone = false;
            long deadline = System.currentTimeMillis() + 5000;
            while (!outDone && System.currentTimeMillis() < deadline) {
                if (!inDone) {
                    int in = enc.dequeueInputBuffer(5000);
                    if (in >= 0) {
                        ByteBuffer b = enc.getInputBuffer(in);
                        b.clear();
                        b.order(ByteOrder.LITTLE_ENDIAN);
                        int n = Math.min(b.remaining() / 2 / channels, mono.length - pos);
                        for (int j = 0; j < n; j++) for (int c = 0; c < channels; c++) b.putShort(mono[pos + j]);
                        long pts = pos * 1000000L / 48000;
                        pos += n;
                        inDone = pos >= mono.length;
                        enc.queueInputBuffer(in, 0, n * 2 * channels, pts, inDone ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
                    }
                }
                int out = enc.dequeueOutputBuffer(info, 5000);
                if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) outFormat = enc.getOutputFormat();
                else if (out >= 0) {
                    if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0) {
                        ByteBuffer b = enc.getOutputBuffer(out);
                        byte[] packet = new byte[info.size];
                        b.position(info.offset);
                        b.get(packet);
                        packets.add(packet);
                        times.add(info.presentationTimeUs);
                    }
                    outDone = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    enc.releaseOutputBuffer(out, false);
                }
            }
            if (outFormat == null || packets.isEmpty()) return -1;
            dec = MediaCodec.createDecoderByType("audio/mp4a-latm");
            dec.configure(outFormat, null, null, 0);
            dec.start();
            short[] decoded = new short[PROBE_FRAMES * 2];
            int decodedFrames = 0, next = 0;
            boolean decIn = false, decOut = false;
            int decChannels = channels;
            deadline = System.currentTimeMillis() + 5000;
            while (!decOut && System.currentTimeMillis() < deadline) {
                if (!decIn) {
                    int in = dec.dequeueInputBuffer(5000);
                    if (in >= 0) {
                        if (next < packets.size()) {
                            ByteBuffer b = dec.getInputBuffer(in);
                            b.clear();
                            b.put(packets.get(next));
                            dec.queueInputBuffer(in, 0, packets.get(next).length, times.get(next), 0);
                            next++;
                        } else {
                            dec.queueInputBuffer(in, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            decIn = true;
                        }
                    }
                }
                int out = dec.dequeueOutputBuffer(info, 5000);
                if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) decChannels = dec.getOutputFormat().getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                else if (out >= 0) {
                    ShortBuffer sb = dec.getOutputBuffer(out).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
                    sb.position(info.offset / 2);
                    int samples = info.size / 2;
                    for (int i = 0; i < samples / decChannels && decodedFrames < decoded.length; i++) {
                        decoded[decodedFrames++] = sb.get(info.offset / 2 + i * decChannels);
                    }
                    decOut = (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    dec.releaseOutputBuffer(out, false);
                }
            }
            return bestLag(mono, decoded, decodedFrames);
        } finally {
            try { enc.stop(); } catch (Exception e) {}
            enc.release();
            if (dec != null) { try { dec.stop(); } catch (Exception e) {} dec.release(); }
        }
    }

    /** Lag (frames) at which the decoded probe best matches the original burst. */
    static int bestLag(short[] original, short[] decoded, int decodedFrames) {
        int best = -1;
        double bestScore = 0;
        for (int lag = 0; lag <= 8192; lag++) {
            double s = 0;
            for (int i = PROBE_AT; i < PROBE_AT + 480; i++) {
                int j = i + lag;
                if (j >= decodedFrames) break;
                s += original[i] * (double) decoded[j];
            }
            if (s > bestScore) { bestScore = s; best = lag; }
        }
        return best;
    }
}
