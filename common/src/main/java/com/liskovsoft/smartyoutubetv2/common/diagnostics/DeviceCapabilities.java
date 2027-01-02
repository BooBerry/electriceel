package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;
import android.content.pm.PackageInfo;
import android.hardware.display.DisplayManager;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.MediaCodecInfo;
import android.media.MediaCodecInfo.CodecCapabilities;
import android.media.MediaCodecInfo.CodecProfileLevel;
import android.media.MediaCodecInfo.VideoCapabilities;
import android.media.MediaCodecList;
import android.media.MediaRouter;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.Uri;
import android.net.ProxyInfo;
import android.net.NetworkCapabilities;
import android.os.Build.VERSION;
import android.os.Debug;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.view.Display;

import androidx.annotation.Nullable;
import androidx.webkit.WebViewCompat;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.audio.AudioCapabilities;
import com.google.android.exoplayer2.audio.AudioTrackCounts;
import com.google.android.exoplayer2.mediacodec.VideoDecoderCounts;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

/**
 * What the device can play and output, for the report (see DiagnosticsReport): its decoders, its audio output, its display, its
 * memory, its WebView, its network and its time zone. No names of the devices connected to it. A part that can't be read is
 * {"error": "…"}, the rest is still sent.
 */
public final class DeviceCapabilities {
    private static final String[] VIDEO_MIME_TYPES = {
            "video/x-vnd.on2.vp9", "video/av01", "video/avc", "video/hevc", "video/dolby-vision"
    };
    private static final String[] AUDIO_MIME_TYPES = {
            "audio/opus", "audio/mp4a-latm", "audio/ac3", "audio/eac3", "audio/eac3-joc", "audio/vnd.dts", "audio/vnd.dts.hd"
    };
    /**
     * The sizes and rates YouTube serves, checked against each video decoder
     */
    private static final int[][] VIDEO_CHECKS = {
            {3840, 2160, 60}, {3840, 2160, 30}, {2560, 1440, 60}, {1920, 1080, 60}, {1920, 1080, 30}, {1280, 720, 60}
    };

    private DeviceCapabilities() {
    }

    /**
     * Each part on its own, not on the main thread (the decoders are listed)
     */
    public static JSONObject build(Context context) {
        JSONObject result = new JSONObject();

        put(result, "decoders", DeviceCapabilities::buildDecoders, context);
        put(result, "audioOutput", DeviceCapabilities::buildAudioOutput, context);
        put(result, "display", DeviceCapabilities::buildDisplay, context);
        put(result, "memory", DeviceCapabilities::buildMemory, context);
        // How many tasks run at once: the pool takes as many as 4 (see RxHelper), the player JS is preprocessed on one
        put(result, "cpu", ctx -> {
            JSONObject cpu = new JSONObject();
            cpu.put("cores", Runtime.getRuntime().availableProcessors());
            return cpu;
        }, context);
        put(result, "network", ctx -> {
            JSONObject network = new JSONObject();
            network.put("transport", nullable(getNetworkTransport(ctx)));
            network.put("proxy", nullable(getSystemProxy(ctx)));
            return network;
        }, context);
        put(result, "webView", ctx -> {
            JSONObject webView = new JSONObject();
            webView.put("version", nullable(getWebViewVersion(ctx)));
            return webView;
        }, context);
        // Its offset only: the zone's name (e.g. America/Los_Angeles) tells where the user lives
        put(result, "timeZone", ctx -> {
            JSONObject json = new JSONObject();
            json.put("utcOffsetMinutes", TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000);
            return json;
        }, context);

        return result;
    }

    /**
     * Of a video start that never played, played slowly, or played with a heap that holds a lot (see VideoStart#state): the memory, of
     * the app and the device, what the heap holds (see HeapContents), and the heat. On the main thread: nothing slow.
     */
    public static JSONObject buildStartState(Context context) {
        JSONObject result = new JSONObject();

        try {
            Runtime runtime = Runtime.getRuntime();
            result.put("heapUsedMb", (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024));
            result.put("heapMaxMb", runtime.maxMemory() / (1024 * 1024));
            result.put("heap", HeapContents.build());

            ActivityManager activityManager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);

            if (activityManager != null) {
                ActivityManager.MemoryInfo memoryInfo = new ActivityManager.MemoryInfo();
                activityManager.getMemoryInfo(memoryInfo);
                result.put("availMemMb", memoryInfo.availMem / (1024 * 1024));
                result.put("lowMemory", memoryInfo.lowMemory);
            }

            PowerManager powerManager = (PowerManager) context.getSystemService(Context.POWER_SERVICE);

            if (VERSION.SDK_INT >= 29 && powerManager != null) {
                result.put("thermalStatus", getThermalStatusName(powerManager.getCurrentThermalStatus()));
            }
        } catch (JSONException | RuntimeException e) {
            putError(result, e);
        }

        return result;
    }

    /**
     * Where the player is at, for a failure: the memory left, the network and the display mode
     */
    public static JSONObject buildState(Context context, long afrSwitchTimeMs) {
        JSONObject result = new JSONObject();

        try {
            Runtime runtime = Runtime.getRuntime();
            result.put("heapUsedMb", (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024));
            result.put("heapMaxMb", runtime.maxMemory() / (1024 * 1024));
            // And what of: KZT4NKF7 #44's 374 of 384 MB had nothing buffered, and nothing said what the heap held
            result.put("heap", HeapContents.build());

            ActivityManager activityManager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);

            if (activityManager != null) {
                ActivityManager.MemoryInfo memoryInfo = new ActivityManager.MemoryInfo();
                activityManager.getMemoryInfo(memoryInfo);
                result.put("availMemMb", memoryInfo.availMem / (1024 * 1024));
                result.put("lowMemory", memoryInfo.lowMemory);
            }

            result.put("network", nullable(getNetworkTransport(context)));
            // A heap near its limit collects again and again, the app's threads waiting on it: SVSS1QSG #1-#2, 250 of 256 MB, the main
            // thread held 2.1-2.4 s, and nothing told whether it was the collector
            JSONObject gc = getGcCounts();

            if (gc != null) {
                result.put("gc", gc);
            }

            Display display = getDisplay(context);
            result.put("displayMode", display != null ? describeMode(display.getMode()) : JSONObject.NULL);
            // Auto frame rate switched the display mode this long ago (a switch can blank the picture or drop the sound)
            result.put("displayModeSwitchMsAgo", afrSwitchTimeMs > 0 ? System.currentTimeMillis() - afrSwitchTimeMs : JSONObject.NULL);
            result.put("deviceUpMs", SystemClock.elapsedRealtime());

            result.put("processUpMs", SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime());

            PowerManager powerManager = (PowerManager) context.getSystemService(Context.POWER_SERVICE);

            if (VERSION.SDK_INT >= 29 && powerManager != null) {
                result.put("thermalStatus", getThermalStatusName(powerManager.getCurrentThermalStatus()));
            }

            AudioManager audioManager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);

            if (audioManager != null) {
                // E.g. the HDMI's channels change with the receiver or TV behind it
                result.put("audioOutputs", buildAudioOutputs(audioManager));
                // E.g. a Bluetooth speaker connected
                result.put("mediaOutput", nullable(getMediaOutput(audioManager)));
                // And since when: QNXHB8CA's dead AudioTrack had the built-in speaker as its output, the TV's HDMI gone, and nothing
                // said how long before
                long outputChangeMsAgo = AudioOutputProbe.getOutputChangeMsAgo();
                result.put("outputChangeMsAgo", outputChangeMsAgo >= 0 ? outputChangeMsAgo : JSONObject.NULL);
            }

            // A refused AudioTrack: the ones the app holds, or the device's (FARAJV5R, 9M6NBWN7: refused till the device restarted)
            result.put("audioTracks", buildAudioTracks());
            // The players' video decoders since the process started: made, and the ones still open by name (see VideoDecoderCounts)
            JSONObject videoDecoders = new JSONObject().put("made", VideoDecoderCounts.getMade())
                    .put("open", new JSONArray(VideoDecoderCounts.getOpen()));

            // A flush that took long is a decoder that hangs (see MediaCodecRenderer#flushOrReleaseCodec): left out before the first one
            if (VideoDecoderCounts.getFlushMs() >= 0) {
                videoDecoders.put("flushMs", VideoDecoderCounts.getFlushMs())
                        .put("flushedMsAgo", VideoDecoderCounts.getFlushedAgoMs(SystemClock.elapsedRealtime()))
                        .put("longestFlushMs", VideoDecoderCounts.getLongestFlushMs());
            }

            result.put("videoDecoders", videoDecoders);
        } catch (JSONException | RuntimeException e) {
            putError(result, e);
        }

        return result;
    }

    /**
     * The AudioTracks of the app's players since its process started (see AudioTrackCounts), and since the device booted (see
     * AudioTracksSinceBoot)
     */
    private static JSONObject buildAudioTracks() throws JSONException {
        JSONObject result = new JSONObject();
        result.put("open", AudioTrackCounts.getOpen());
        result.put("releasing", AudioTrackCounts.getReleasing());
        result.put("built", AudioTrackCounts.getBuilt());
        result.put("refused", AudioTrackCounts.getRefused());
        result.put("failed", AudioTrackCounts.getFailed());
        // Null before it counts: left out
        result.putOpt("sinceBoot", AudioTracksSinceBoot.build());

        return result;
    }

    /**
     * By MIME type: each decoder, whether it's hardware, and what it can play
     */
    private static JSONObject buildDecoders(Context context) throws JSONException {
        JSONObject result = new JSONObject();
        MediaCodecInfo[] codecs = new MediaCodecList(MediaCodecList.ALL_CODECS).getCodecInfos();

        for (String mimeType : VIDEO_MIME_TYPES) {
            result.put(mimeType, buildDecoders(codecs, mimeType, true));
        }

        for (String mimeType : AUDIO_MIME_TYPES) {
            result.put(mimeType, buildDecoders(codecs, mimeType, false));
        }

        return result;
    }

    private static JSONArray buildDecoders(MediaCodecInfo[] codecs, String mimeType, boolean isVideo) throws JSONException {
        JSONArray result = new JSONArray();

        for (MediaCodecInfo codec : codecs) {
            if (codec.isEncoder() || !supportsType(codec, mimeType)) {
                continue;
            }

            JSONObject decoder = new JSONObject();
            decoder.put("name", codec.getName());
            decoder.put("hardware", isHardware(codec));

            try {
                CodecCapabilities capabilities = codec.getCapabilitiesForType(mimeType);
                decoder.put("secure", capabilities.isFeatureSupported(CodecCapabilities.FEATURE_SecurePlayback));
                decoder.put("tunneling", capabilities.isFeatureSupported(CodecCapabilities.FEATURE_TunneledPlayback));

                if (isVideo && capabilities.getVideoCapabilities() != null) {
                    VideoCapabilities video = capabilities.getVideoCapabilities();
                    decoder.put("maxSize", video.getSupportedWidths().getUpper() + "x" + video.getSupportedHeights().getUpper());
                    JSONObject supports = new JSONObject();

                    for (int[] check : VIDEO_CHECKS) {
                        supports.put(Math.min(check[0], check[1]) + "p" + check[2],
                                video.areSizeAndRateSupported(check[0], check[1], check[2]));
                    }

                    decoder.put("supports", supports);
                    decoder.put("profiles", buildProfiles(capabilities));
                } else if (!isVideo && capabilities.getAudioCapabilities() != null) {
                    decoder.put("maxChannels", capabilities.getAudioCapabilities().getMaxInputChannelCount());
                }
            } catch (IllegalArgumentException e) {
                // Listed for the type, but its capabilities can't be read
                decoder.put("error", e.getClass().getSimpleName());
            }

            result.put(decoder);
        }

        return result;
    }

    /**
     * The profiles and levels it lists, as CodecProfileLevel's numbers, e.g. "4/256": VP9 profile 2 at level 5. Whether it plays
     * YouTube's HDR: VP9 profile 2 and AV1 Main 10 (see TrackSelectorUtil#isVP9HdrDecodable). A Shield's VP9 one lists "1/512"
     * only, profile 0.
     */
    private static JSONArray buildProfiles(CodecCapabilities capabilities) {
        JSONArray result = new JSONArray();

        if (capabilities.profileLevels != null) {
            for (CodecProfileLevel profileLevel : capabilities.profileLevels) {
                result.put(profileLevel.profile + "/" + profileLevel.level);
            }
        }

        return result;
    }

    private static boolean supportsType(MediaCodecInfo codec, String mimeType) {
        for (String type : codec.getSupportedTypes()) {
            if (type.equalsIgnoreCase(mimeType)) {
                return true;
            }
        }

        return false;
    }

    /**
     * Android 10 says, before it the name does (the software ones of Android and of the vendors)
     */
    private static boolean isHardware(MediaCodecInfo codec) {
        if (VERSION.SDK_INT >= 29) {
            return codec.isHardwareAccelerated();
        }

        String name = codec.getName().toLowerCase(Locale.ROOT);

        return !(name.startsWith("omx.google.") || name.startsWith("c2.android.") || name.startsWith("omx.ffmpeg.")
                || name.contains(".sw.") || name.endsWith(".sw"));
    }

    /**
     * The encodings the TV or receiver takes as they are (passthrough), the channels, and the outputs by type
     */
    private static JSONObject buildAudioOutput(Context context) throws JSONException {
        JSONObject result = new JSONObject();
        AudioCapabilities capabilities = AudioCapabilities.getCapabilities(context);

        JSONObject passthrough = new JSONObject();
        passthrough.put("ac3", capabilities.supportsEncoding(C.ENCODING_AC3));
        passthrough.put("eac3", capabilities.supportsEncoding(C.ENCODING_E_AC3));
        passthrough.put("eac3Joc", capabilities.supportsEncoding(C.ENCODING_E_AC3_JOC));
        passthrough.put("ac4", capabilities.supportsEncoding(C.ENCODING_AC4));
        passthrough.put("dts", capabilities.supportsEncoding(C.ENCODING_DTS));
        passthrough.put("dtsHd", capabilities.supportsEncoding(C.ENCODING_DTS_HD));
        passthrough.put("trueHd", capabilities.supportsEncoding(C.ENCODING_DOLBY_TRUEHD));
        result.put("passthrough", passthrough);
        result.put("maxChannels", capabilities.getMaxChannelCount());

        AudioManager audioManager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);

        if (audioManager == null) {
            return result;
        }

        result.put("outputs", buildAudioOutputs(audioManager));

        // Where the sound of a video goes now, by kind (not its name)
        MediaRouter mediaRouter = (MediaRouter) context.getSystemService(Context.MEDIA_ROUTER_SERVICE);
        MediaRouter.RouteInfo route = mediaRouter != null ? mediaRouter.getSelectedRoute(MediaRouter.ROUTE_TYPE_LIVE_AUDIO) : null;
        result.put("currentRoute", route != null ? getRouteTypeName(route.getDeviceType()) : JSONObject.NULL);
        result.put("mediaOutput", nullable(getMediaOutput(audioManager)));

        return result;
    }

    /**
     * See #getMediaOutput(AudioManager): null when it can't be told
     */
    @Nullable
    public static String getMediaOutput(Context context) {
        try {
            AudioManager audioManager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);

            return audioManager != null ? getMediaOutput(audioManager) : null;
        } catch (RuntimeException e) {
            // The audio service died
            return null;
        }
    }

    /**
     * Where the sound of a video goes, by type as the outputs' (e.g. bluetooth_a2dp, hdmi): the route above can't tell HDMI on a
     * TV box. Android 13+ says. Before, it's the output media goes to: a connected Bluetooth one, else wired or USB, else HDMI,
     * else the speaker. Null with none of them
     */
    @Nullable
    static String getMediaOutput(AudioManager audioManager) {
        if (VERSION.SDK_INT >= 33) {
            AudioAttributes media = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build();
            List<AudioDeviceInfo> devices = audioManager.getAudioDevicesForAttributes(media);

            if (!devices.isEmpty()) {
                return getDeviceTypeName(devices.get(0).getType());
            }
        }

        AudioDeviceInfo best = null;

        for (AudioDeviceInfo device : audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            if (getMediaOutputRank(device.getType()) > (best != null ? getMediaOutputRank(best.getType()) : 0)) {
                best = device;
            }
        }

        return best != null ? getDeviceTypeName(best.getType()) : null;
    }

    /**
     * Which output media goes to when several are there: the higher, the more it's preferred. 0 for none that takes it
     */
    private static int getMediaOutputRank(int type) {
        switch (type) {
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
            case 26: // AudioDeviceInfo.TYPE_BLE_HEADSET, API 31
            case 27: // AudioDeviceInfo.TYPE_BLE_SPEAKER, API 31
                return 4;
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
            case AudioDeviceInfo.TYPE_WIRED_HEADSET:
            case AudioDeviceInfo.TYPE_USB_DEVICE:
            case AudioDeviceInfo.TYPE_USB_ACCESSORY:
            case AudioDeviceInfo.TYPE_USB_HEADSET:
                return 3;
            case AudioDeviceInfo.TYPE_HDMI:
            case AudioDeviceInfo.TYPE_HDMI_ARC:
            case 29: // AudioDeviceInfo.TYPE_HDMI_EARC, API 31
                return 2;
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER:
                return 1;
            default:
                return 0;
        }
    }

    private static JSONArray buildAudioOutputs(AudioManager audioManager) throws JSONException {
        JSONArray outputs = new JSONArray();

        for (AudioDeviceInfo device : audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            outputs.put(describeDevice(device));
        }

        return outputs;
    }

    private static String getThermalStatusName(int status) {
        switch (status) {
            case PowerManager.THERMAL_STATUS_NONE:
                return "none";
            case PowerManager.THERMAL_STATUS_LIGHT:
                return "light";
            case PowerManager.THERMAL_STATUS_MODERATE:
                return "moderate";
            case PowerManager.THERMAL_STATUS_SEVERE:
                return "severe";
            case PowerManager.THERMAL_STATUS_CRITICAL:
                return "critical";
            case PowerManager.THERMAL_STATUS_EMERGENCY:
                return "emergency";
            case PowerManager.THERMAL_STATUS_SHUTDOWN:
                return "shutdown";
            default:
                return "unknown";
        }
    }

    private static String getRouteTypeName(int deviceType) {
        switch (deviceType) {
            case MediaRouter.RouteInfo.DEVICE_TYPE_BLUETOOTH:
                return "bluetooth";
            case MediaRouter.RouteInfo.DEVICE_TYPE_SPEAKER:
                return "speaker";
            case MediaRouter.RouteInfo.DEVICE_TYPE_TV:
                return "tv";
            default:
                return "unknown";
        }
    }

    /**
     * Its type, channels and encodings: not its name (e.g. the model of a soundbar or headphones)
     */
    private static JSONObject describeDevice(AudioDeviceInfo device) throws JSONException {
        JSONObject result = new JSONObject();
        result.put("type", getDeviceTypeName(device.getType()));

        JSONArray channels = new JSONArray();
        for (int count : device.getChannelCounts()) {
            channels.put(count);
        }
        result.put("channelCounts", channels);

        JSONArray encodings = new JSONArray();
        for (int encoding : device.getEncodings()) {
            encodings.put(getEncodingName(encoding));
        }
        result.put("encodings", encodings);

        return result;
    }

    private static String getDeviceTypeName(int type) {
        switch (type) {
            case AudioDeviceInfo.TYPE_HDMI:
                return "hdmi";
            case AudioDeviceInfo.TYPE_HDMI_ARC:
                return "hdmi_arc";
            case 29: // AudioDeviceInfo.TYPE_HDMI_EARC, API 31
                return "hdmi_earc";
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
                return "bluetooth_a2dp";
            case AudioDeviceInfo.TYPE_BLUETOOTH_SCO:
                return "bluetooth_sco";
            case 26: // AudioDeviceInfo.TYPE_BLE_HEADSET, API 31
            case 27: // AudioDeviceInfo.TYPE_BLE_SPEAKER, API 31
                return "bluetooth_le";
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER:
                return "builtin_speaker";
            case AudioDeviceInfo.TYPE_USB_DEVICE:
            case AudioDeviceInfo.TYPE_USB_ACCESSORY:
            case AudioDeviceInfo.TYPE_USB_HEADSET:
                return "usb";
            case AudioDeviceInfo.TYPE_LINE_DIGITAL:
                return "line_digital";
            case AudioDeviceInfo.TYPE_LINE_ANALOG:
                return "line_analog";
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
            case AudioDeviceInfo.TYPE_WIRED_HEADSET:
                return "wired_headphones";
            case AudioDeviceInfo.TYPE_AUX_LINE:
                return "aux_line";
            case AudioDeviceInfo.TYPE_TELEPHONY:
                return "telephony";
            default:
                return "type_" + type;
        }
    }

    private static String getEncodingName(int encoding) {
        switch (encoding) {
            case C.ENCODING_PCM_16BIT:
                return "pcm_16bit";
            case C.ENCODING_PCM_FLOAT:
                return "pcm_float";
            case C.ENCODING_AC3:
                return "ac3";
            case C.ENCODING_E_AC3:
                return "eac3";
            case C.ENCODING_E_AC3_JOC:
                return "eac3_joc";
            case C.ENCODING_AC4:
                return "ac4";
            case C.ENCODING_DTS:
                return "dts";
            case C.ENCODING_DTS_HD:
                return "dts_hd";
            case C.ENCODING_DOLBY_TRUEHD:
                return "truehd";
            default:
                return "encoding_" + encoding;
        }
    }

    /**
     * The mode in use and the ones it can switch to (see AutoFrameRateController), the HDR it shows, its density
     */
    private static JSONObject buildDisplay(Context context) throws JSONException {
        JSONObject result = new JSONObject();
        Display display = getDisplay(context);

        if (display == null) {
            return result;
        }

        result.put("mode", describeMode(display.getMode()));

        Set<String> modes = new LinkedHashSet<>();
        for (Display.Mode mode : display.getSupportedModes()) {
            modes.add(describeMode(mode));
        }
        result.put("supportedModes", new JSONArray(modes));

        JSONArray hdr = new JSONArray();
        Display.HdrCapabilities hdrCapabilities = display.getHdrCapabilities();

        if (hdrCapabilities != null) {
            for (int type : hdrCapabilities.getSupportedHdrTypes()) {
                hdr.put(getHdrTypeName(type));
            }
        }

        result.put("hdr", hdr);
        result.put("densityDpi", context.getResources().getDisplayMetrics().densityDpi);

        return result;
    }

    private static String getHdrTypeName(int type) {
        switch (type) {
            case Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION:
                return "dolby_vision";
            case Display.HdrCapabilities.HDR_TYPE_HDR10:
                return "hdr10";
            case Display.HdrCapabilities.HDR_TYPE_HLG:
                return "hlg";
            case 4: // Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS, API 29
                return "hdr10_plus";
            default:
                return "type_" + type;
        }
    }

    /**
     * E.g. 3840x2160@59.94
     */
    private static String describeMode(Display.Mode mode) {
        return mode.getPhysicalWidth() + "x" + mode.getPhysicalHeight() + "@" + String.format(Locale.US, "%.2f", mode.getRefreshRate());
    }

    /**
     * The display's mode now, e.g. "3840x2160@59.94": null when it can't be told
     */
    @Nullable
    public static String describeCurrentMode(@Nullable Context context) {
        if (context == null) {
            return null;
        }

        try {
            Display display = getDisplay(context);

            return display != null ? describeMode(display.getMode()) : null;
        } catch (RuntimeException e) { // a vendor's display service
            return null;
        }
    }

    /**
     * Whether the display is on, and its mode, e.g. "on 3840x2160@59.94", "off 1920x1080@60.00", "doze ...": null when it can't be told
     */
    @Nullable
    static String describeDisplay(Context context) {
        try {
            Display display = getDisplay(context);

            return display != null ? describeDisplayState(display.getState()) + " " + describeMode(display.getMode()) : null;
        } catch (RuntimeException e) { // a vendor's display service
            return null;
        }
    }

    private static String describeDisplayState(int state) {
        switch (state) {
            case Display.STATE_ON:
                return "on";
            case Display.STATE_OFF:
                return "off";
            case Display.STATE_DOZE:
            case Display.STATE_DOZE_SUSPEND:
                return "doze";
            default:
                return "state_" + state;
        }
    }

    /**
     * The longest side of the biggest of the display's modes (see Display#getSupportedModes), e.g. 1280 for a 720p TV: -1 when it can't
     * be told. A 4K TV in a 1080p mode can switch to 4K (see AutoFrameRateController), so it's the biggest mode, not the one in use.
     */
    public static int getLargestModeSize(Context context) {
        try {
            Display display = getDisplay(context);

            if (display == null) {
                return -1;
            }

            int result = -1;

            for (Display.Mode mode : display.getSupportedModes()) {
                result = Math.max(result, Math.max(mode.getPhysicalWidth(), mode.getPhysicalHeight()));
            }

            return result > 0 ? result : -1;
        } catch (RuntimeException e) { // a vendor's display service
            return -1;
        }
    }

    /**
     * The display shows some HDR (see Display#getHdrCapabilities): false when it can't be told
     */
    public static boolean isHdrDisplay(Context context) {
        try {
            Display display = getDisplay(context);
            Display.HdrCapabilities hdrCapabilities = display != null ? display.getHdrCapabilities() : null;

            return hdrCapabilities != null && hdrCapabilities.getSupportedHdrTypes().length > 0;
        } catch (RuntimeException e) { // a vendor's display service
            return false;
        }
    }

    /**
     * Of the screen's mode now, -1 when it can't be told
     */
    public static float getRefreshRate(Context context) {
        try {
            Display display = getDisplay(context);

            return display != null && display.getRefreshRate() > 0 ? display.getRefreshRate() : -1;
        } catch (RuntimeException e) {
            return -1;
        }
    }

    @Nullable
    private static Display getDisplay(Context context) {
        DisplayManager displayManager = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);

        return displayManager != null ? displayManager.getDisplay(Display.DEFAULT_DISPLAY) : null;
    }

    private static JSONObject buildMemory(Context context) throws JSONException {
        JSONObject result = new JSONObject();
        ActivityManager activityManager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);

        if (activityManager != null) {
            ActivityManager.MemoryInfo memoryInfo = new ActivityManager.MemoryInfo();
            activityManager.getMemoryInfo(memoryInfo);
            result.put("lowRamDevice", activityManager.isLowRamDevice());
            result.put("memoryClassMb", activityManager.getMemoryClass());
            result.put("largeMemoryClassMb", activityManager.getLargeMemoryClass());
            result.put("totalMemMb", memoryInfo.totalMem / (1024 * 1024));
            result.put("availMemMb", memoryInfo.availMem / (1024 * 1024));
            result.put("lowMemory", memoryInfo.lowMemory);
        }

        result.put("heapMaxMb", Runtime.getRuntime().maxMemory() / (1024 * 1024));

        return result;
    }

    /**
     * Ethernet, wifi, cellular or none: the one the app's requests go over
     */
    @Nullable
    public static String getNetworkTransport(Context context) {
        ConnectivityManager connectivityManager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);

        if (connectivityManager == null) {
            return null;
        }

        Network network = connectivityManager.getActiveNetwork();
        NetworkCapabilities capabilities = network != null ? connectivityManager.getNetworkCapabilities(network) : null;

        if (capabilities == null) {
            return "none";
        }

        String transport = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ? "ethernet" :
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? "wifi" :
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ? "cellular" : "other";

        return capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ? transport + "+vpn" : transport;
    }

    /**
     * ART's garbage collections since the process began: all of them and the ones that blocked the app's threads, each with their time,
     * and what the app allocated and the collections freed since then (allocatedMb, freedMb): two states of a process tell how fast it
     * allocates, and whether what it allocates stays. The counts alone said a box collected 105 times in the 5.7 min of a SABR play
     * (02RM5P3H #1) and 3 times over the 4 min of a DASH one (7GQ6ESED #5-#6), not how much either allocated. Null when not told.
     */
    @Nullable
    private static JSONObject getGcCounts() throws JSONException {
        JSONObject gc = new JSONObject();
        putRuntimeStat(gc, "count", "art.gc.gc-count");
        putRuntimeStat(gc, "timeMs", "art.gc.gc-time");
        putRuntimeStat(gc, "blockingCount", "art.gc.blocking-gc-count");
        putRuntimeStat(gc, "blockingTimeMs", "art.gc.blocking-gc-time");
        putRuntimeStatMb(gc, "allocatedMb", "art.gc.bytes-allocated");
        putRuntimeStatMb(gc, "freedMb", "art.gc.bytes-freed");

        return gc.length() > 0 ? gc : null;
    }

    /**
     * A stat told in bytes, as megabytes
     */
    private static void putRuntimeStatMb(JSONObject json, String name, String stat) throws JSONException {
        JSONObject bytes = new JSONObject();
        putRuntimeStat(bytes, name, stat);

        if (bytes.has(name)) {
            json.put(name, bytes.getLong(name) / (1024 * 1024));
        }
    }

    private static void putRuntimeStat(JSONObject json, String name, String stat) throws JSONException {
        String value;

        try {
            value = Debug.getRuntimeStat(stat);
        } catch (RuntimeException | LinkageError e) {
            // A runtime without them (e.g. the tests' JVM)
            return;
        }

        if (value == null) {
            return;
        }

        try {
            json.put(name, Long.parseLong(value.trim()));
        } catch (NumberFormatException e) {
            // Not told as a number
        }
    }

    /**
     * The system's HTTP proxy for the app's requests: "none", "host" (one set by its address, which isn't told: it may be a home's), or
     * "pac" (a script picks it). Null when unknown. 5VMCHHND: Cronet's openings said "protocol unknown" and no connection was reused,
     * which a proxy would explain, and nothing told whether there was one.
     */
    @Nullable
    private static String getSystemProxy(Context context) {
        ConnectivityManager connectivityManager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);

        if (connectivityManager == null) {
            return null;
        }

        // The global one too (Settings.Global.HTTP_PROXY), which the network's link properties don't have
        ProxyInfo proxy = connectivityManager.getDefaultProxy();

        if (proxy == null) {
            return "none";
        }

        if (proxy.getPacFileUrl() != null && !Uri.EMPTY.equals(proxy.getPacFileUrl())) {
            return "pac";
        }

        return proxy.getHost() != null && !proxy.getHost().isEmpty() ? "host" : "none";
    }

    /**
     * Its package's version: the PoToken and Botguard checks run in it
     */
    @Nullable
    private static String getWebViewVersion(Context context) {
        PackageInfo webView = WebViewCompat.getCurrentWebViewPackage(context);

        return webView != null ? webView.packageName + " " + webView.versionName : null;
    }

    private interface Part {
        Object build(Context context) throws JSONException;
    }

    private static void put(JSONObject result, String name, Part part, Context context) {
        try {
            result.put(name, part.build(context));
        } catch (JSONException | RuntimeException e) {
            JSONObject error = new JSONObject();
            putError(error, e);

            try {
                result.put(name, error);
            } catch (JSONException ignored) {
                // A name and an object
            }
        }
    }

    private static void putError(JSONObject json, Exception e) {
        try {
            json.put("error", e.getClass().getSimpleName() + ": " + PlayerFailure.scrub(e.getMessage()));
        } catch (JSONException ignored) {
            // A name and a string
        }
    }

    private static Object nullable(@Nullable Object value) {
        return value != null ? value : JSONObject.NULL;
    }
}
