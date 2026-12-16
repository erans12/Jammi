package com.jammi.studio;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraMetadata;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.os.BatteryManager;
import android.os.Build;
import android.os.PowerManager;
import android.os.StatFs;
import android.os.SystemClock;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;

/**
 * Builds the text report behind Copy / Share / Save diagnostics. {@link #project} runs on the UI thread (it reads
 * the open session); {@link #build} runs on a worker thread (it probes video files, lists codecs and cameras,
 * reads the app's own logcat and the Diag log). Read-only: it never changes a project or a recording.
 */
final class DiagReport {
    private DiagReport() {}

    /** Characters kept for the clipboard; the shared/saved file has no limit. */
    static final int CLIPBOARD_CHARS = 120_000;

    /** Snapshot of the open session, taken on the UI thread. */
    static final class Snapshot {
        final StringBuilder text = new StringBuilder();
        final ArrayList<MainActivity.Take> takes = new ArrayList<>();
        String lastInput;
    }

    static Snapshot project(MainActivity a) {
        Snapshot s = new Snapshot();
        s.takes.addAll(a.takes);
        s.lastInput = a.lastInputReport;
        StringBuilder p = s.text;
        p.append("Page: ").append(a.page).append(" · project file ").append(a.projectFile).append(" · name \"").append(a.projectName).append("\"\n");
        p.append("Scene: shared stage ").append(a.sharedStage).append(" · slots ").append(a.sceneSlots).append(" · cuts ").append(Arrays.toString(a.sceneCuts))
            .append(" · mirror ").append(a.mirror).append(" · front camera ").append(a.frontCamera).append(" · template ").append(a.template).append("\n");
        p.append("Mix: Smart Mix ").append(a.smartMix).append(" · preset ").append(a.preset).append(" · effect ").append(a.effectMix)
            .append(" · backing ").append(a.backingLevel).append(" · headphones ").append(a.headphoneLevel).append("\n");
        p.append("Solo: ").append(MainActivity.Take.soloActive).append(" · input choice: ").append(a.inputChoice().isEmpty() ? (a.headsetMic ? "headphone microphone" : "phone microphone") : RecordingRoute.name(a.inputChoice()) + " (explicit USB/wired)").append("\n");
        try { p.append("Export plan: ").append(a.exportTier().label).append(" · chosen ").append(a.exportPreset()).append(" · encoder max height ").append(a.encoderMaxHeight).append("\n"); } catch (Exception e) { p.append("Export plan: unavailable (").append(e).append(")\n"); }
        StageCompositor c = a.stageCompositor;
        p.append("Preview engine: ").append(c != null ? "GL compositor (" + c.mode + ", " + c.status + ", frames " + c.framesDrawn + ", seeks " + c.seeks + ", decoder errors " + c.decoderErrors + ")" : a.sessionVisuals != null ? "MediaPlayer fallback" : "closed").append(a.legacyVisuals ? " · GL failed earlier, fallback active" : "").append("\n");
        p.append("Metronome: ").append(a.metroOn ? "on" : "off").append(" · ").append(a.bpm).append(" BPM ").append(a.beatsPerBar).append("/4 · count-in ").append(a.countIn).append(" s\n");
        p.append("State now: recording ").append(a.recording).append(" · playing ").append(a.playing).append(" · exporting ").append(a.exporting)
            .append(" · camera ready ").append(a.cameraReady).append(" · preview open ").append(a.reviewOpen)
            .append(" · overlay players ").append(a.sessionVisuals == null ? 0 : a.sessionVisuals.players.size()).append("\n");
        p.append("Microphone requested: ").append(a.headsetMic ? "headphone microphone" : "phone microphone").append("\n");
        return s;
    }

    static String build(Context c, Snapshot snap, boolean clipboard) {
        TimeZone zone = TimeZone.getDefault();
        List<String> log = readLog(c);
        StringBuilder h = new StringBuilder();
        h.append("===== Jammi diagnostics report =====\n");
        h.append("Generated ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(new Date())).append(" · ").append(clipboard ? "clipboard (shortened)" : "full").append("\n");
        h.append("App: ").append(appVersion(c)).append(" · uptime ").append(SystemClock.elapsedRealtime() / 60000).append(" min\n\n");

        section(h, "Device");
        safe(h, () -> device(c));
        section(h, "Session and takes");
        h.append(snap.text);
        safe(h, () -> takes(c, snap.takes));
        // 0.11 sprint: this app session (since the last "app start") apart from older sessions, so old errors are not read as new ones.
        int start = DiagText.sessionStart(log);
        List<String> earlier = log.subList(0, start), current = log.subList(start, log.size());
        String since = current.isEmpty() ? "?" : DiagText.readable(current.get(0), zone).split("  ")[0];
        section(h, "Problems (this app session: " + DiagText.count(current, DiagText::isProblem) + ", since " + since + ", newest last)");
        for (String l : DiagText.newest(current, DiagText::isProblem, clipboard ? 25 : 200)) h.append(DiagText.readable(l, zone)).append('\n');
        section(h, "Problems from earlier app sessions (" + DiagText.count(earlier, DiagText::isProblem) + " in the log, newest last)");
        for (String l : DiagText.newest(earlier, DiagText::isProblem, clipboard ? 10 : 60)) h.append(DiagText.readable(l, zone)).append('\n');
        section(h, "Preview / playback timeline (newest last)");
        for (String l : DiagText.newest(log, DiagText::isPreviewTimeline, clipboard ? 60 : 150)) h.append(DiagText.readable(l, zone)).append('\n');
        section(h, "Camera");
        safe(h, () -> cameras(c));
        for (String l : DiagText.newest(log, x -> DiagText.area(x).equals("camera") || DiagText.area(x).equals("encoder"), 8)) h.append(DiagText.readable(l, zone)).append('\n');
        section(h, "Microphone and audio");
        safe(h, () -> audio(c, snap.lastInput));
        for (String l : DiagText.newest(log, x -> { String a = DiagText.area(x); return a.equals("capture") || a.equals("input") || a.equals("take"); }, 10)) h.append(DiagText.readable(l, zone)).append('\n');
        section(h, "Take input analysis (clipping at full scale or at a lower flat ceiling)");
        for (String l : DiagText.newest(log, x -> { String e = DiagText.event(x); return e.equals("input-analysis") || e.equals("ceiling-detected") || e.equals("levels") || e.equals("raw-take"); }, clipboard ? 12 : 40)) h.append(DiagText.readable(l, zone)).append('\n');
        section(h, "Video codecs (decoders and encoders)");
        safe(h, DiagReport::codecs);
        section(h, "Recent app exits (Android)");
        safe(h, () -> exits(c, clipboard));
        section(h, "Android log of this app (warnings, errors, media)");
        safe(h, () -> logcat(clipboard ? 120 : 500));

        StringBuilder tail = new StringBuilder();
        section(tail, "Jammi diagnostics log of earlier app sessions (" + earlier.size() + " events, newest last)");
        for (String l : earlier) tail.append(DiagText.readable(l, zone)).append('\n');
        section(tail, "Jammi diagnostics log (this app session: " + current.size() + " events since " + since + ", newest last)");
        for (String l : current) tail.append(DiagText.readable(l, zone)).append('\n');
        tail.append("===== end of report =====\n");
        return clipboard ? DiagText.fit(h.toString(), tail.toString(), CLIPBOARD_CHARS) : h + tail.toString();
    }

    interface Part { String make() throws Exception; }

    static void safe(StringBuilder out, Part p) {
        try { out.append(p.make()); } catch (Throwable t) { out.append("(not available: ").append(t).append(")\n"); }
    }

    static void section(StringBuilder out, String title) { out.append("\n----- ").append(title).append(" -----\n"); }

    static List<String> readLog(Context c) {
        ArrayList<String> lines = new ArrayList<>();
        for (String n : new String[]{"diagnostics.1.log", "diagnostics.log"}) {
            File f = new File(c.getFilesDir(), n);
            try { if (f.exists()) for (String l : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) if (!l.isEmpty()) lines.add(l); } catch (Exception ignored) {}
        }
        return lines;
    }

    static String appVersion(Context c) {
        try {
            android.content.pm.PackageInfo i = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return "Jammi " + i.versionName + " (versionCode " + i.getLongVersionCode() + ", " + c.getPackageName() + ")";
        } catch (Exception e) {
            return "Jammi (" + c.getPackageName() + ")";
        }
    }

    static String device(Context c) {
        StringBuilder s = new StringBuilder();
        s.append("Model: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(" (").append(Build.DEVICE).append(", brand ").append(Build.BRAND).append(")");
        String market = prop("ro.product.marketname");
        if (!market.isEmpty()) s.append(" · ").append(market);
        s.append("\nSoC: ").append(Build.SOC_MANUFACTURER).append(' ').append(Build.SOC_MODEL).append(" · ABI ").append(Arrays.toString(Build.SUPPORTED_ABIS)).append("\n");
        s.append("Android ").append(Build.VERSION.RELEASE).append(" (SDK ").append(Build.VERSION.SDK_INT).append(") · patch ").append(Build.VERSION.SECURITY_PATCH).append(" · build ").append(Build.DISPLAY).append("\n");
        String os = prop("ro.mi.os.version.name"), miui = prop("ro.miui.ui.version.name");
        if (!os.isEmpty() || !miui.isEmpty()) s.append("Xiaomi OS: ").append(os).append(' ').append(prop("ro.mi.os.version.incremental")).append(" · MIUI ").append(miui).append("\n");
        s.append("Fingerprint: ").append(Build.FINGERPRINT).append("\n");
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        Runtime rt = Runtime.getRuntime();
        s.append("Memory: RAM ").append(mi.totalMem >> 20).append(" MB, available ").append(mi.availMem >> 20).append(" MB").append(mi.lowMemory ? " (LOW)" : "")
            .append(" · app heap limit ").append(am.getMemoryClass()).append(" MB, used ").append((rt.totalMemory() - rt.freeMemory()) >> 20).append(" MB\n");
        StatFs fs = new StatFs(c.getFilesDir().getAbsolutePath());
        s.append("Storage free: ").append(fs.getAvailableBytes() >> 20).append(" MB of ").append(fs.getTotalBytes() >> 20).append(" MB\n");
        try {
            Intent battery = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (battery != null) s.append("Battery: ").append(battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)).append("% · ").append(battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f).append(" °C · ");
        } catch (Exception e) { s.append("Battery: ? · "); }
        try {
            PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            s.append("thermal status ").append(pm.getCurrentThermalStatus()).append(" (0 none … 6 shutdown) · power saver ").append(pm.isPowerSaveMode());
        } catch (Exception e) { s.append("thermal status ?"); }
        android.util.DisplayMetrics dm = c.getResources().getDisplayMetrics();
        s.append("\nScreen: ").append(dm.widthPixels).append('x').append(dm.heightPixels).append(" px, density ").append(dm.density);
        try { if (c.getDisplay() != null) s.append(", ").append(c.getDisplay().getRefreshRate()).append(" Hz"); } catch (Exception ignored) {}
        return s.append("\n").toString();
    }

    static String takes(Context c, List<MainActivity.Take> takes) {
        StringBuilder s = new StringBuilder();
        s.append("Takes: ").append(takes.size()).append(" (including history versions)\n");
        for (MainActivity.Take t : takes) {
            long audioMs = t.data.length() * 1000L / MainActivity.RATE;
            s.append("• ").append(t.name).append(t.archived ? " [history]" : "").append(t.partial ? " [partial]" : "").append(t.mute ? " [muted]" : "")
                .append(" · slot ").append(t.sceneSlot).append(" · audio ").append(t.file);
            File a = t.file == null ? null : new File(c.getFilesDir(), t.file);
            s.append(a == null || !a.exists() ? " (MISSING)" : " (" + a.length() / 1024 + " KiB)").append(", ").append(DiagText.seconds(audioMs)).append(" s\n");
            s.append("   level ").append(Double.isNaN(t.lufs) ? "?" : String.format(Locale.US, "%.1f LUFS", t.lufs)).append(" · noise floor ")
                .append(Double.isNaN(t.noiseFloorDb) ? "?" : String.format(Locale.US, "%.1f dBFS", t.noiseFloorDb)).append(" · gain ").append(t.gain).append(" · pan ").append(t.pan)
                .append(" · reverb ").append(t.reverb).append(" · smart ").append(t.smart).append(String.format(Locale.US, " (pan %.2f, %+.1f dB)", t.smartPan, t.smartGain)).append(" · trim ").append(t.trimFrames).append(" frames\n");
            if (t.video.isEmpty()) { s.append("   video: NONE (audio-only take)\n"); continue; }
            VideoProbe p = VideoProbe.check(new File(c.getFilesDir(), t.video));
            s.append("   video ").append(t.video).append(": ").append(p).append("\n");
            double scale = DriftEstimate.sane(t.videoScale);
            s.append("   sync: ").append(DiagText.syncSummary(t.offset, t.videoLeadMs, scale, audioMs, p.ok ? p.durationUs / 1000 : 0));
            if (scale != t.videoScale) s.append(" (stored scale ").append(t.videoScale).append(" was clamped)");
            s.append("\n");
        }
        return s.toString();
    }

    static String cameras(Context c) throws Exception {
        StringBuilder s = new StringBuilder();
        CameraManager cm = (CameraManager) c.getSystemService(Context.CAMERA_SERVICE);
        boolean encoder4k = EncoderSetup.encoderFor(3840, 2160) != null;
        for (String id : cm.getCameraIdList()) {
            CameraCharacteristics ch = cm.getCameraCharacteristics(id);
            Integer facing = ch.get(CameraCharacteristics.LENS_FACING), level = ch.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL), orient = ch.get(CameraCharacteristics.SENSOR_ORIENTATION), ts = ch.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE);
            s.append("Camera ").append(id).append(": ").append(facing == null ? "?" : facing == CameraMetadata.LENS_FACING_FRONT ? "front" : facing == CameraMetadata.LENS_FACING_BACK ? "back" : "external")
                .append(" · level ").append(level).append(" (0 limited, 1 full, 2 legacy, 3 level-3, 4 external)").append(" · sensor orientation ").append(orient)
                .append(" · timestamp source ").append(ts == null ? "?" : ts == CameraMetadata.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME ? "REALTIME" : "UNKNOWN").append("\n");
            StreamConfigurationMap map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            boolean fhd = false;
            if (map != null) for (android.util.Size z : map.getOutputSizes(MediaCodec.class)) if (z.getWidth() == 1920 && z.getHeight() == 1080) fhd = true;
            s.append("   1920x1080 for video: ").append(fhd).append(" · AE fps ranges ").append(Arrays.toString(ch.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)))
                .append(" · video stabilisation ").append(Arrays.toString(ch.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)))
                .append(" · OIS ").append(Arrays.toString(ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION))).append("\n");
            // Sprint P1: what this camera streams for video (16:9, >= 720 lines, top fps), genuine 4K, and its image-processing modes.
            if (map != null) {
                int[][] video = VideoCapture.sizeTable(map, android.media.MediaRecorder.class), view = VideoCapture.sizeTable(map, android.graphics.SurfaceTexture.class);
                String missing = CaptureSize.why4kMissing(video, encoder4k);
                int[] pv = CaptureSize.largest(view, 1080, false);
                s.append("   video 16:9 ").append(VideoCapture.videoSizes(video)).append("\n   4K recording: ").append(missing == null ? "available (3840x2160 at 30 fps)" : "not available: " + missing)
                    .append(" · preview up to ").append(pv == null ? "?" : pv[0] + "x" + pv[1]).append("\n");
            }
            s.append("   noise reduction ").append(Arrays.toString(ch.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES)))
                .append(" · edge ").append(Arrays.toString(ch.get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES)))
                .append(" · tonemap ").append(Arrays.toString(ch.get(CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES)))
                .append(" · AF ").append(Arrays.toString(ch.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)))
                .append(" · pixel array ").append(ch.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)).append("\n");
        }
        s.append("H.264 encoder for 3840x2160 at 30 fps: ").append(encoder4k ? EncoderSetup.encoderFor(3840, 2160) : "none").append("\n");
        return s.toString();
    }

    static String audio(Context c, String lastInput) {
        StringBuilder s = new StringBuilder();
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        s.append("Mode ").append(am.getMode()).append(" · output ").append(am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)).append(" Hz, ")
            .append(am.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)).append(" frames/buffer · UNPROCESSED source supported: ").append(am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED))
            .append(" · music volume ").append(am.getStreamVolume(AudioManager.STREAM_MUSIC)).append('/').append(am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).append("\n");
        AudioDeviceInfo comm = am.getCommunicationDevice();
        if (comm != null) s.append("Communication device: ").append(comm.getProductName()).append(" (type ").append(comm.getType()).append(")\n");
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_ALL))
            s.append(d.isSource() ? "IN  · " : "OUT · ").append(d.getProductName()).append(" · type ").append(d.getType()).append(" · id ").append(d.getId())
                .append(" · rates ").append(Arrays.toString(d.getSampleRates())).append(" · channels ").append(Arrays.toString(d.getChannelCounts())).append("\n");
        s.append("Last recording input (as Android delivered it):\n").append(lastInput == null ? "(no recording in this app session yet)" : lastInput).append("\n");
        return s.toString();
    }

    static String codecs() {
        StringBuilder s = new StringBuilder();
        for (MediaCodecInfo info : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
            for (String type : info.getSupportedTypes()) {
                if (!type.equalsIgnoreCase("video/avc") && !type.equalsIgnoreCase("video/hevc")) continue;
                MediaCodecInfo.CodecCapabilities caps = info.getCapabilitiesForType(type);
                MediaCodecInfo.VideoCapabilities v = caps.getVideoCapabilities();
                s.append(info.isEncoder() ? "ENC " : "DEC ").append(type).append(" · ").append(info.getName()).append(info.isHardwareAccelerated() ? " · hardware" : " · software").append(info.isVendor() ? " vendor" : "")
                    .append(" · max instances ").append(caps.getMaxSupportedInstances());
                if (v != null) {
                    s.append(" · 1080x1920@30 ").append(v.areSizeAndRateSupported(1080, 1920, 30)).append(" · 1920x1080@30 ").append(v.areSizeAndRateSupported(1920, 1080, 30));
                    try { s.append(" · measured fps at 1920x1080 ").append(v.getAchievableFrameRatesFor(1920, 1080)); } catch (Exception ignored) {}
                }
                s.append("\n");
            }
        }
        return s.toString();
    }

    static final String[] EXIT_REASONS = {"unknown", "exit-self", "signaled", "low-memory", "crash", "native-crash", "ANR", "initialization-failure", "permission-change",
        "excessive-resource-usage", "user-requested", "user-stopped", "dependency-died", "other", "freezer", "package-state-change", "package-updated"};

    static String exits(Context c, boolean clipboard) throws Exception {
        StringBuilder s = new StringBuilder();
        ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        boolean traced = false;
        SimpleDateFormat f = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US);
        for (ApplicationExitInfo e : am.getHistoricalProcessExitReasons(c.getPackageName(), 0, 8)) {
            int r = e.getReason();
            s.append(f.format(new Date(e.getTimestamp()))).append(" · ").append(r >= 0 && r < EXIT_REASONS.length ? EXIT_REASONS[r] : "reason " + r).append(" · status ").append(e.getStatus())
                .append(" · importance ").append(e.getImportance()).append(" · memory ").append(e.getPss() / 1024).append(" MB · ").append(e.getDescription()).append("\n");
            if (!traced && (r == ApplicationExitInfo.REASON_ANR || r == ApplicationExitInfo.REASON_CRASH_NATIVE)) {
                try (InputStream in = e.getTraceInputStream()) {
                    if (in != null) {
                        byte[] b = new byte[clipboard ? 3000 : 12000];
                        int n = 0, k;
                        while (n < b.length && (k = in.read(b, n, b.length - n)) > 0) n += k;
                        s.append("   trace (first ").append(n).append(" bytes):\n").append(new String(b, 0, n, StandardCharsets.UTF_8)).append("\n");
                        traced = true;
                    }
                } catch (Exception ignored) {}
            }
        }
        return s.length() == 0 ? "(none recorded)\n" : s.toString();
    }

    /** The app may read its own log entries (no permission needed): warnings, errors and media-framework lines. */
    static String logcat(int max) throws Exception {
        Process p = new ProcessBuilder("logcat", "-d", "-v", "threadtime", "-t", "6000").redirectErrorStream(true).start();
        ArrayList<String> keep = new ArrayList<>();
        long end = SystemClock.elapsedRealtime() + 4000;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String l;
            while ((l = r.readLine()) != null && SystemClock.elapsedRealtime() < end) if (DiagText.logcatRelevant(l)) keep.add(l);
        } finally {
            p.waitFor(1, TimeUnit.SECONDS);
            p.destroy();
        }
        StringBuilder s = new StringBuilder();
        for (int i = Math.max(0, keep.size() - max); i < keep.size(); i++) s.append(keep.get(i)).append('\n');
        return keep.isEmpty() ? "(no matching lines)\n" : s.toString();
    }

    static String prop(String key) {
        try {
            Process p = new ProcessBuilder("getprop", key).start();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String v = r.readLine();
                p.waitFor(1, TimeUnit.SECONDS);
                return v == null ? "" : v.trim();
            } finally {
                p.destroy();
            }
        } catch (Exception e) {
            return "";
        }
    }
}
