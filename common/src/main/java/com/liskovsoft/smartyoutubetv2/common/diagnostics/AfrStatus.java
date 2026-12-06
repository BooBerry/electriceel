package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.video.VideoFrameRateHint;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.DisplaySyncHelper;

import java.util.Locale;

/**
 * What the auto frame rate (AFR) does for the video playing, for the debug overlay (see DebugInfoManager): the way the display is to
 * follow the video's frame rate (the backend, see AutoFrameRateController#describeBackend) and what the app's own mode switching last
 * did. Whether the display then follows it is told from the display's refresh rate against the frame rate (see #describeMatch). Main
 * thread.
 */
public final class AfrStatus {
    /**
     * The cadence error (see DisplaySyncHelper#getCadenceError) under which the refresh rate is a whole multiple of the frame rate:
     * 23.976 fps on 24 Hz (0.001, a frame repeated every 42 s) is over it, 23.976 fps on 47.952 Hz (rounding only) under
     */
    @VisibleForTesting
    static final float MATCH_TOLERANCE = 0.0002f;
    @Nullable
    private static String sBackend;
    @Nullable
    private static String sModeSwitch;
    private static boolean sIsLegacy;

    private AfrStatus() {
    }

    /**
     * @param backend e.g. "App: display mode", null when no video plays
     */
    public static void onBackend(@Nullable String backend) {
        sBackend = backend;
    }

    /**
     * What the app's own mode switching last did for the video, e.g. "Switching to 3840x2160@47.952 (seamless)". Null when it isn't
     * the app that switches.
     */
    public static void onModeSwitch(@Nullable String modeSwitch) {
        sModeSwitch = modeSwitch;
    }

    /**
     * The legacy AFR plays (see PlaybackPresenter#isLegacyAfr): it never tells the surface a frame rate
     */
    public static void setLegacy(boolean legacy) {
        sIsLegacy = legacy;
    }

    public static boolean isLegacy() {
        return sIsLegacy;
    }

    @Nullable
    public static String getBackend() {
        return sBackend;
    }

    @Nullable
    public static String getModeSwitch() {
        return sModeSwitch;
    }

    public static void reset() {
        sBackend = null;
        sModeSwitch = null;
    }

    /**
     * Whether the display follows the video: its refresh rate a whole multiple of the frame rate the video plays at (e.g. "Engaged:
     * 23.976 fps on 47.952 Hz (2x)"), whatever made it so (the app, the system, the user, or the display was already at it). Null when
     * either isn't known.
     */
    @Nullable
    public static String describeMatch(float frameRate, float refreshRate) {
        if (!(frameRate > 0) || !(refreshRate > 0) || Float.isInfinite(frameRate) || Float.isInfinite(refreshRate)) {
            return null;
        }

        String rates = String.format(Locale.US, "%.3f fps on %.3f Hz", frameRate, refreshRate);
        int multiple = Math.round(refreshRate / frameRate);

        if (multiple >= 1 && DisplaySyncHelper.getCadenceError(refreshRate, frameRate) < MATCH_TOLERANCE) {
            return String.format(Locale.US, "Engaged: %s (%dx)", rates, multiple);
        }

        // Each frame shown for the same time on average, but one repeated or skipped now and then: how often
        float slipPerSecond = multiple >= 1 ? Math.abs(refreshRate / multiple - frameRate) : frameRate;
        float slipEverySeconds = 1 / slipPerSecond;

        if (multiple >= 1 && slipEverySeconds >= 1) {
            return String.format(Locale.US, "Not engaged: %s (a frame repeated or skipped every %.0f s)", rates, slipEverySeconds);
        }

        return String.format(Locale.US, "Not engaged: %s (judder)", rates);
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
            return "Not needed (no mode asked for)";
        }

        if (refreshRate > 0) {
            return String.format(Locale.US, "Kept at %.3f Hz", refreshRate);
        }

        // e.g. a 4K mode on a display whose default is 1080p: a rate alone would be the default's size
        return "Not kept (the mode isn't of the default size: the screen may blank)";
    }

    /**
     * What the video surface last told the display with Surface#setFrameRate (see MediaCodecVideoRenderer#getSurfaceFrameRate)
     *
     * @param sdkInt Build.VERSION.SDK_INT
     */
    public static String describeSurfaceFrameRate(int sdkInt, float frameRate, int strategy, boolean failed) {
        if (sdkInt < 30) {
            return "Not available (Android 10 or older)";
        }

        if (!(frameRate > 0)) {
            return failed ? "None (Android refused the call)" : "None";
        }

        String result = String.format(Locale.US, "%.3f fps", frameRate);

        if (sdkInt >= 31) {
            result += strategy == VideoFrameRateHint.CHANGE_FRAME_RATE_ALWAYS ? ", always" : ", only if seamless";
        }

        return failed ? result + " (Android refused the call)" : result;
    }

    /**
     * The user's "Match content frame rate" (Android 12+, see DisplayManager#getMatchContentFrameRateUserPreference) as Android TV's
     * settings word it
     */
    /**
     * The surface frame rate can switch the display (see AutoFrameRateController#getFrameRateHint): the app asks for a seamless
     * switch only, so not on a display without seamless rates, nor with the user's "Match content frame rate" Never, which Android
     * ignores it for. Not worth a row otherwise.
     *
     * @param preference the user's "Match content frame rate" (see describeMatchContentPreference), -1 if not known
     * @param hasSeamlessRates a mode of the display has refresh rates it switches to seamlessly (Display.Mode#getAlternativeRefreshRates)
     */
    public static boolean isSurfaceFrameRateUsable(int preference, boolean hasSeamlessRates) {
        return preference != 0 && hasSeamlessRates; // 0: MATCH_CONTENT_FRAMERATE_NEVER
    }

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
