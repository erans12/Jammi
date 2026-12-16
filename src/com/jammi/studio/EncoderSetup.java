package com.jammi.studio;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.view.Surface;

/**
 * Creates and configures the H.264 surface encoders for capture and export with explicit quality settings:
 * constant bitrate where the encoder supports it (0.9.8's default mode delivered 3.8 of 16 Mbit/s on the owner's
 * Redmi), High profile, one keyframe per second, and BT.709 limited-range SDR colour tags for export. If the
 * encoder refuses the extra keys it is configured again with the 0.9.9 format, and the fallback is logged.
 */
final class EncoderSetup {
    final MediaCodec codec;
    final Surface surface;
    final String description;

    private EncoderSetup(MediaCodec codec, Surface surface, String description) { this.codec = codec; this.surface = surface; this.description = description; }

    static MediaFormat base(int w, int h, int bitrate, int fps) {
        MediaFormat f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h);
        f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
        f.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
        f.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
        f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
        return f;
    }

    /** Sprint 4K: the H.264 encoder that accepts this size at 30 fps and its target bitrate, or null when none does. */
    static String encoderFor(int w, int h) {
        try { return new MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(base(w, h, VideoSpec.bitrate(w, h), 30)); } catch (Exception e) { return null; }
    }

    /** Bitrate mode the device's H.264 encoder supports for this size: "CBR", "VBR" or "default" (neither can be requested). */
    static String mode(int w, int h) {
        try {
            String name = new MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(base(w, h, VideoSpec.bitrate(w, h), 30));
            for (MediaCodecInfo info : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) if (info.getName().equals(name)) {
                MediaCodecInfo.EncoderCapabilities enc = info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).getEncoderCapabilities();
                if (enc.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)) return "CBR";
                if (enc.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)) return "VBR";
            }
        } catch (Exception ignored) { }
        return "default";
    }

    /** Configured and started-ready (not started) encoder with its input surface. */
    static EncoderSetup create(String purpose, int w, int h, int bitrate, int fps, boolean colourTags) throws Exception {
        MediaFormat plain = base(w, h, bitrate, fps);
        MediaFormat tuned = base(w, h, bitrate, fps);
        String name = null, mode = "default";
        boolean high = false;
        try {
            name = new MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(plain);
            if (name != null) {
                MediaCodecInfo.CodecCapabilities caps = null;
                for (MediaCodecInfo info : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) if (info.getName().equals(name)) caps = info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC);
                if (caps != null) {
                    MediaCodecInfo.EncoderCapabilities enc = caps.getEncoderCapabilities();
                    if (enc != null && enc.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)) { tuned.setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR); mode = "CBR"; }
                    else if (enc != null && enc.isBitrateModeSupported(MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)) { tuned.setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR); mode = "VBR"; }
                    for (MediaCodecInfo.CodecProfileLevel pl : caps.profileLevels) if (pl.profile == MediaCodecInfo.CodecProfileLevel.AVCProfileHigh) high = true;
                    if (high) tuned.setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileHigh);
                }
            }
        } catch (Exception e) {
            Diag.error("encoder", "capabilities-unavailable", e, "purpose", purpose);
        }
        if (colourTags) {
            tuned.setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709);
            tuned.setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED);
            tuned.setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO);
        }
        String what = w + "x" + h + " " + bitrate / 1_000_000.0 + " Mbit/s " + mode + (high ? " High" : "") + (colourTags ? " BT.709" : "");
        MediaCodec codec = null;
        try {
            codec = name != null ? MediaCodec.createByCodecName(name) : MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
            codec.configure(tuned, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            Surface s = codec.createInputSurface();
            Diag.log("encoder", "configured", "purpose", purpose, "codec", codec.getName(), "format", what);
            return new EncoderSetup(codec, s, codec.getName() + " " + what);
        } catch (Exception e) {
            Diag.error("encoder", "tuned-format-refused", e, "purpose", purpose, "codec", name, "format", what);
            if (codec != null) try { codec.release(); } catch (Exception ignored) { }
        }
        codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC);
        try {
            codec.configure(plain, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            Surface s = codec.createInputSurface();
            String d = codec.getName() + " " + w + "x" + h + " " + bitrate / 1_000_000.0 + " Mbit/s default mode (fallback)";
            Diag.log("encoder", "configured", "purpose", purpose, "codec", codec.getName(), "format", d);
            return new EncoderSetup(codec, s, d);
        } catch (Exception e) {
            codec.release();
            throw e;
        }
    }
}
