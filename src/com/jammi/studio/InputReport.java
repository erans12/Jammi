package com.jammi.studio;

import android.media.*;
import java.util.List;

/**
 * What Android actually delivers to the recorder, read back after capture starts: routed device, the
 * source the platform really uses, the device-side sample rate/channels (resampling), whether the client is
 * silenced, pre-processing effects active on the stream, and the physical microphones in use.
 */
final class InputReport {
    static String sourceName(int source) {
        switch (source) {
            case MediaRecorder.AudioSource.UNPROCESSED: return "UNPROCESSED";
            case MediaRecorder.AudioSource.VOICE_RECOGNITION: return "VOICE_RECOGNITION";
            case MediaRecorder.AudioSource.VOICE_COMMUNICATION: return "VOICE_COMMUNICATION";
            case MediaRecorder.AudioSource.CAMCORDER: return "CAMCORDER";
            case MediaRecorder.AudioSource.MIC: return "MIC";
            default: return "source " + source;
        }
    }

    static String describe(AudioRecord ar, int requestedSource) {
        StringBuilder s = new StringBuilder();
        org.json.JSONObject j = new org.json.JSONObject();
        try {
            j.put("requestedSource", sourceName(requestedSource));
            s.append("Source: ").append(sourceName(requestedSource));
            AudioDeviceInfo d = ar.getRoutedDevice();
            if (d != null) {
                j.put("device", d.getProductName() + " type " + d.getType());
                s.append(" · ").append(d.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC ? "phone microphone" : d.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ? "Bluetooth headset (call quality)" : d.getProductName() + " (type " + d.getType() + ")");
            }
            j.put("clientRate", ar.getSampleRate());
            j.put("channels", ar.getChannelCount());
            AudioRecordingConfiguration c = ar.getActiveRecordingConfiguration();
            if (c != null) {
                AudioFormat device = c.getFormat();
                j.put("platformSource", sourceName(c.getAudioSource()));
                j.put("deviceRate", device.getSampleRate());
                j.put("deviceChannels", device.getChannelCount());
                j.put("silenced", c.isClientSilenced());
                StringBuilder fx = new StringBuilder();
                for (android.media.audiofx.AudioEffect.Descriptor e : c.getEffects()) fx.append(e.name).append(';');
                for (android.media.audiofx.AudioEffect.Descriptor e : c.getClientEffects()) fx.append("client:").append(e.name).append(';');
                j.put("effects", fx.toString());
                s.append("\nDevice format: ").append(device.getSampleRate()).append(" Hz, ").append(device.getChannelCount()).append(" ch");
                if (device.getSampleRate() != ar.getSampleRate()) s.append(" (resampled to ").append(ar.getSampleRate()).append(" Hz)");
                s.append("\nPre-processing: ").append(fx.length() == 0 ? "none" : fx);
                if (c.isClientSilenced()) s.append("\nWARNING: Android is silencing this recording");
            }
            List<MicrophoneInfo> mics = ar.getActiveMicrophones();
            StringBuilder m = new StringBuilder();
            for (MicrophoneInfo mi : mics) m.append(mi.getDescription()).append(" loc ").append(mi.getLocation()).append(" dir ").append(mi.getDirectionality()).append(" sens ").append(mi.getSensitivity()).append(';');
            j.put("microphones", m.toString());
            if (m.length() > 0) s.append("\nMicrophones: ").append(m);
        } catch (Throwable e) {
            s.append("\n(details unavailable: ").append(e.getMessage()).append(')');
        }
        Diag.log("mic", "active", "report", j.toString());
        return s.toString();
    }

}
