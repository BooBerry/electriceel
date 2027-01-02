package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.video.VideoFrameRateHint;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.AutoFrameRateHelper;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.DisplaySyncHelper;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.UhdHelper;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;

import java.util.List;
import java.util.Locale;

/**
 * What the auto frame rate (AFR) does for the video playing, for the debug overlay (see DebugInfoManager): the way the display is to
 * follow the video's frame rate (the backend, see AutoFrameRateController#describeBackend) and what the app's own mode switching last
 * did. Whether the display then follows it is told from the display's refresh rate against the frame rate (see #describeMatch). Main
 * thread.
 */
public final class AfrStatus {
    /**
     * The mode switching's (see DisplaySyncHelper#MATCH_TOLERANCE): the overlay says a match where it switches for one
     */
    @VisibleForTesting
    static final float MATCH_TOLERANCE = DisplaySyncHelper.MATCH_TOLERANCE;
    @Nullable
    private static String sBackend;
    @Nullable
    private static String sModeSwitch;

    private AfrStatus() {
    }

    /**
     * @param backend e.g. "App: display mode", null when no video plays
     */
    public static void onBackend(@Nullable String backend) {
        sBackend = backend;
    }

    /**
     * What the app's own mode switching last did for the video, e.g. "Switching to 3840x2160@47.952 (not seamless)". Null when it isn't
     * the app that switches.
     */
    public static void onModeSwitch(@Nullable String modeSwitch) {
        sModeSwitch = modeSwitch;
    }

    @Nullable
    public static String getBackend() {
        return sBackend;
    }

    @Nullable
    public static String getModeSwitch() {
        return sModeSwitch;
    }

    /**
     * Of a start: whether the app's AFR is on, its options, and what it did, e.g. "off", "on, double rate, skip 24 Hz; App: display mode
     * switch; No switch: one mode (1920x1080@60)". 4CPGTKPM: a day's starts had no display switch, with 25 fps on 60 Hz, and nothing
     * told whether the AFR was on.
     */
    static String describeForStart(PlayerData playerData) {
        if (!playerData.isAfrEnabled()) {
            return "off";
        }

        StringBuilder result = new StringBuilder("on");

        if (playerData.isDoubleRefreshRateEnabled()) {
            result.append(", double rate");
        }

        if (playerData.isAfrFpsCorrectionEnabled()) {
            result.append(", fix fps");
        }

        if (playerData.isAfrResSwitchEnabled()) {
            result.append(", switch resolution");
        }

        if (playerData.isSkip24RateEnabled()) {
            result.append(", skip 24 Hz");
        }

        if (playerData.isSkipShortsEnabled()) {
            result.append(", skip shorts");
        }

        appendRates(result, ", skip fps ", playerData.getAfrSkipFrameRates());
        appendRates(result, ", skip Hz ", playerData.getAfrSkipRefreshRates());

        if (playerData.getAfrPauseMs() != 0) {
            result.append(", pause ").append(playerData.getAfrPauseMs() == PlayerData.AFR_PAUSE_AUTO ? "auto"
                    : playerData.getAfrPauseMs() + " ms");
        }

        if (sBackend != null) {
            result.append("; ").append(sBackend);
        }

        if (sModeSwitch != null) {
            result.append("; ").append(sModeSwitch);
        }

        return result.toString();
    }

    /**
     * @param ratesMilli in thousandths (see PlayerData#getAfrSkipFrameRates)
     */
    private static void appendRates(StringBuilder result, String name, List<Integer> ratesMilli) {
        for (int i = 0; i < ratesMilli.size(); i++) {
            result.append(i == 0 ? name : "/").append(UhdHelper.formatRate(ratesMilli.get(i) / 1_000f));
        }
    }

    /**
     * Whether the display follows the video: its refresh rate a whole multiple of the frame rate the video plays at (e.g. "Engaged:
     * 23.976 fps on 47.952 Hz (2x)", "Not engaged: 23.976 fps on 24 Hz (slip every 42 s)"), whatever made it so (the app, the system, the user, or the display was already at it). Null when
     * either isn't known.
     */
    @Nullable
    public static String describeMatch(float frameRate, float refreshRate) {
        if (!(frameRate > 0) || !(refreshRate > 0) || Float.isInfinite(frameRate) || Float.isInfinite(refreshRate)) {
            return null;
        }

        // Short, for the overlay's width: e.g. "23.976 fps on 24 Hz"
        String rates = UhdHelper.formatRate(frameRate) + " fps on " + UhdHelper.formatRate(refreshRate) + " Hz";
        int multiple = Math.round(refreshRate / frameRate);

        if (multiple >= 1 && DisplaySyncHelper.getCadenceError(refreshRate, frameRate) < MATCH_TOLERANCE) {
            return String.format(Locale.US, "Engaged: %s (%dx)", rates, multiple);
        }

        // Each frame shown for the same time on average, but one held a refresh more or less now and then: how often. FIX: in refreshes,
        // not frames: 23.976 fps on 48 Hz slips every 21 s (a refresh over 500 frames), not 42 (a frame, two refreshes).
        float slipPerSecond = multiple >= 1 ? Math.abs(refreshRate - multiple * frameRate) : frameRate;
        float slipEverySeconds = 1 / slipPerSecond;

        if (multiple >= 1 && slipEverySeconds >= 1) {
            return String.format(Locale.US, "Not engaged: %s (slip every %.0f s)", rates, slipEverySeconds);
        }

        return String.format(Locale.US, "Not engaged: %s (judder)", rates);
    }

    /**
     * The frame rate the AFR plays the video at, and what it's from (see AutoFrameRateHelper#getPlayFrameRate): e.g. "59.94 fps (timed)",
     * "60 fps (YouTube)", "59.94 fps (YouTube 60, Fix fps)". Null when not known.
     *
     * @param frameRate the format's
     * @param measuredFrameRate timed from the video's frames (see FrameRateMeter), 0 or less if not
     */
    @Nullable
    public static String describeFrameRate(float frameRate, float measuredFrameRate, boolean isFpsCorrectionEnabled) {
        if (!(frameRate > 0)) {
            return null;
        }

        float playFrameRate = AutoFrameRateHelper.getPlayFrameRate(frameRate, measuredFrameRate, isFpsCorrectionEnabled);
        String rate = UhdHelper.formatRate(playFrameRate) + " fps";

        if (measuredFrameRate > 0 && playFrameRate == measuredFrameRate) {
            return rate + " (timed)";
        }

        if (playFrameRate != AutoFrameRateHelper.toExactFrameRate(frameRate)) {
            return rate + " (YouTube " + UhdHelper.formatRate(frameRate) + ", Fix fps)";
        }

        return rate + " (YouTube)";
    }

    /**
     * Whether the player's window keeps the video's refresh rate while a panel over it closes (Android 14+, see
     * UhdHelper#syncPreferredRefreshRate)
     *
     * @param modeId the display mode the window asks for, 0 for none
     * @param refreshRate the refresh rate the window asks for, 0 for none
     */
    public static String describePanelRefreshRate(int modeId, float refreshRate) {
        if (modeId == 0) {
            return "Not needed";
        }

        if (refreshRate > 0) {
            return "Kept at " + UhdHelper.formatRate(refreshRate) + " Hz";
        }

        // e.g. a 4K mode on a display whose default is 1080p: a rate alone would be the default's size
        return "Not kept: not the default size";
    }

    /**
     * What the video surface last told the display with Surface#setFrameRate (see MediaCodecVideoRenderer#getSurfaceFrameRate), on
     * Android 12+ (the app tells nothing before)
     */
    public static String describeSurfaceFrameRate(float frameRate, int strategy, boolean failed) {
        if (!(frameRate > 0)) {
            return failed ? "None (Android refused the call)" : "None";
        }

        String result = String.format(Locale.US, "%.3f fps", frameRate)
                + (strategy == VideoFrameRateHint.CHANGE_FRAME_RATE_ALWAYS ? ", always" : ", only if seamless");

        return failed ? result + " (Android refused the call)" : result;
    }

    /**
     * The backend's part for the surface's frame rate (see AutoFrameRateController#describeBackend)
     */
    public static final String SURFACE_FRAME_RATE_BACKEND = " + Surface.setFrameRate";

    /**
     * The backend as the debug overlay shows it. FIX: without the surface's frame rate where it can't switch the display (see
     * isSurfaceFrameRateUsable): "+ Surface.setFrameRate" was told over its row's "Not used".
     */
    @Nullable
    public static String describeBackend(@Nullable String backend, boolean isSurfaceFrameRateUsable) {
        return backend != null && !isSurfaceFrameRateUsable ? backend.replace(SURFACE_FRAME_RATE_BACKEND, "") : backend;
    }

    /**
     * The surface frame rate can switch the display (see AutoFrameRateController#getFrameRateHint): the app asks for a seamless
     * switch only, so not on a display without seamless rates, nor with the user's "Match content frame rate" Never, which Android
     * ignores it for. "Not used" otherwise.
     *
     * @param preference the user's "Match content frame rate" (see describeMatchContentPreference), -1 if not known
     * @param hasSeamlessRates a mode of the display has refresh rates it switches to seamlessly (Display.Mode#getAlternativeRefreshRates)
     */
    public static boolean isSurfaceFrameRateUsable(int preference, boolean hasSeamlessRates) {
        return preference != 0 && hasSeamlessRates; // 0: MATCH_CONTENT_FRAMERATE_NEVER
    }

    /**
     * The user's "Match content frame rate" (Android 12+, see DisplayManager#getMatchContentFrameRateUserPreference) as Android TV's
     * settings word it
     */
    public static String describeMatchContentPreference(int preference) {
        switch (preference) {
            case 0: // MATCH_CONTENT_FRAMERATE_NEVER
                return "Never";
            case 1: // MATCH_CONTENT_FRAMERATE_SEAMLESSS_ONLY
                return "Seamless only";
            case 2: // MATCH_CONTENT_FRAMERATE_ALWAYS
                return "Always";
            default:
                return "Unknown";
        }
    }
}
