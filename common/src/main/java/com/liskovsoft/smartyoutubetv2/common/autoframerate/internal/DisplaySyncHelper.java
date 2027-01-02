package com.liskovsoft.smartyoutubetv2.common.autoframerate.internal;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Build.VERSION;
import android.view.Window;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.DisplayHolder.Mode;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.function.Predicate;

// Source: https://developer.amazon.com/docs/fire-tv/4k-apis-for-hdmi-mode-switch.html#amazonextension

public class DisplaySyncHelper implements UhdHelperListener {
    private static final String TAG = DisplaySyncHelper.class.getSimpleName();
    private static final int STATE_ORIGINAL = 1;
    private static final int HD = 1200;
    private static final int FHD = 1900;
    /**
     * Cadence errors closer than this are the same (see getCadenceError)
     */
    private static final float CADENCE_ERROR_TOLERANCE = 0.0001f;
    /**
     * The cadence error (see getCadenceError) under which the refresh rate is a whole multiple of the frame rate, and shows its frames
     * evenly: 23.976 fps on 24 Hz (0.001, a frame repeated every 42 s) is over it, 23.976 fps on 47.952 Hz (rounding only) under. The
     * debug overlay's too (see AfrStatus).
     */
    public static final float MATCH_TOLERANCE = 0.0002f;
    /**
     * The cadence error under which a rate is the multiple of another, or its NTSC one (0.001 apart, see isTwice)
     */
    private static final float NTSC_TOLERANCE = 0.002f;
    protected Context mContext;
    private boolean mDisplaySyncInProgress = false;
    private UhdHelper mUhdHelper;
    protected Mode mOriginalMode;
    /**
     * The mode the app last switched the display to, other than the original (see saveOriginalState), null if none
     */
    private Mode mLastSwitchedMode;
    /**
     * When the display last started back to the original mode, 0 if never: the player left or the mode kept after it let go (see
     * onDisplayGoingBack), the display going back by itself, or the app asked for it (see restoreState). See saveOriginalState.
     */
    private long mGoingBackMs;
    /**
     * The mode syncDisplayMode last asked for a video. Not a restore's (see restoreState): mRequestedMode is the one asked last, of
     * either, and it's what a switch reported is checked against.
     */
    private Mode mNewMode;
    /**
     * The mode the display was last asked to switch to (a video's or the original one), to check the switch the display reports
     */
    private Mode mRequestedMode;
    // switch not only framerate but resolution too
    private boolean mIsResolutionSwitchEnabled;
    private boolean mIsDoubleRefreshRateEnabled = true;
    private boolean mIsSkip24RateEnabled;
    private int mModeLength = -1;
    private AutoFrameRateListener mListener;
    /**
     * Switches to a mode the display lists but didn't make (still in another mode when the switch timed out) before a video's
     * switch skips it (see getCandidateModes)
     */
    @VisibleForTesting
    static final int FAILED_SWITCHES_TO_SKIP = 2;
    /**
     * How long after the player left, or the switch back to the original was asked, the display is taken to be still going back (see
     * saveOriginalState): as long as a switch is waited for
     */
    @VisibleForTesting
    static final long RESTORE_GUARD_MS = UhdHelper.SET_MODE_TIMEOUT_DELAY_MS;
    /**
     * The switches not made, by mode (size and rate, see toKey): till the app restarts or the display's modes change (e.g. another
     * TV), see checkModesChanged
     */
    private final HashMap<String, Integer> mFailedSwitches = new HashMap<>();
    /**
     * Switches to twice the video's frame rate that the display answered with the frame rate itself (e.g. 25 Hz when asked for 50, for 25
     * fps) before that one is asked for instead (see removeHalved)
     */
    @VisibleForTesting
    static final int HALVED_SWITCHES_TO_SKIP = 2;
    private static final String HALVED_PREFS = "afr_halved_modes";
    /**
     * The display's modes the switches were counted for (see checkModesChanged)
     */
    private static final String KEY_MODES = "modes";
    /**
     * These, by mode (see toKey): kept over the app's runs, as the display, or the box's own frame rate setting, is the same. 4CPGTKPM:
     * the box went to 25 or 30 Hz each time it was asked for 50 or 60, in every run.
     */
    private final HashMap<String, Integer> mHalvedSwitches = new HashMap<>();
    /**
     * Of the video mNewMode was asked for
     */
    private float mNewModeFrameRate;
    /**
     * The refresh rates the user skips, in thousandths of Hz (see setSkippedRefreshRates)
     */
    private final List<Integer> mSkippedRates = new ArrayList<>();
    /**
     * The display's modes the failed switches are of (see checkModesChanged)
     */
    private String mModesSignature;
    /**
     * The display's modes as last read (see supportsDisplayModeChangeComplex), null if none read: as mModesSignature, without the failed
     * switches forgotten with it
     */
    private String mReadModesSignature;

    public interface AutoFrameRateListener {
        /**
         * @param seamless the display switches to it without a blank screen (see UhdHelper#isSeamlessSwitch), e.g. HDMI QMS
         */
        void onModeStart(Mode newMode, boolean seamless);
        void onModeError(Mode newMode);
        /**
         * No switch is made for the video
         *
         * @param reason why, for the debug overlay (see AfrStatus), short: e.g. "no mode for 24 fps (50, 60 Hz)"
         */
        void onModeCancel(String reason);
        /**
         * The end of a mode switch
         *
         * @param reported the display reported it, false if it was found made once the wait for it timed out (see UhdHelper)
         */
        void onModeEnd(boolean reported);
        /**
         * The display went to another mode than the one asked for: the end of the switch too
         */
        default void onOtherModeMade(Mode requestedMode, Mode madeMode) {
            onModeError(requestedMode);
            onModeEnd(true);
        }
    }

    public DisplaySyncHelper(Context context) {
        if (context != null) {
            mContext = context.getApplicationContext();
        }
    }

    public Mode getOriginalMode() {
        return mOriginalMode;
    }

    public Mode getNewMode() {
        return mNewMode;
    }

    @VisibleForTesting
    protected long getTimeMs() {
        return android.os.SystemClock.uptimeMillis();
    }

    private List<Mode> filterSameResolutionModes(Mode[] oldModes, Mode currentMode) {
        if (currentMode == null) {
            return Collections.emptyList();
        }

        ArrayList<Mode> newModes = new ArrayList<>();
        int oldModesLen = oldModes.length;

        for (int i = 0; i < oldModesLen; ++i) {
            Mode mode = oldModes[i];
            if (mode == null) {
                continue;
            }

            if (mode.getPhysicalHeight() == currentMode.getPhysicalHeight() && mode.getPhysicalWidth() == currentMode.getPhysicalWidth()) {
                newModes.add(mode);
            }
        }

        return newModes;
    }

    /**
     * Filter all modes except one that match by width.
     */
    private ArrayList<Mode> filterModesByWidthOrigin(Mode[] allModes, int videoWidth) {
        ArrayList<Mode> newModes = new ArrayList<>();

        if (videoWidth == -1) {
            return newModes;
        }

        for (Mode mode : allModes) {
            int width = mode.getPhysicalWidth();
            if (width >= (videoWidth - 100) && width <= (videoWidth + 100)) {
                newModes.add(mode);
            }
        }

        if (newModes.isEmpty()) {
            Log.i(TAG, "MODE CANDIDATES NOT FOUND!! Old modes: " + Arrays.asList(allModes));
        } else {
            Log.i(TAG, "FOUND MODE CANDIDATES! New modes: " + newModes);
        }

        return newModes;
    }

    /**
     * Filter out modes that has same width.<br/>
     * Reverse order is important because of later mapping by fps in other method.
     */
    private ArrayList<Mode> filterModesByWidth(Mode[] allModes, int videoWidth) {
        ArrayList<Mode> newModes = new ArrayList<>();

        if (videoWidth == -1) {
            return newModes;
        }

        // Reverse order. It's important because of later mapping by fps.
        Arrays.sort(allModes, (mode1, mode2) -> {
            int width1 = mode1.getPhysicalWidth();
            int width2 = mode2.getPhysicalWidth();

            return width2 - width1;
        });

        for (Mode mode : allModes) {
            int width = mode.getPhysicalWidth();

            // Use with caution. Non strict match. E.g. 1440p will match 1440p and up
            if (width >= (videoWidth - 100)) {
                newModes.add(mode);
            }

            // Strict match
            //if (Math.abs(width - videoWidth) < 100) {
            //    newModes.add(mode);
            //}
        }

        if (newModes.isEmpty()) {
            Log.i(TAG, "MODE CANDIDATES NOT FOUND!! Old modes: " + Arrays.asList(allModes));
        } else {
            Log.i(TAG, "FOUND MODE CANDIDATES! New modes: " + newModes);
        }

        return newModes;
    }

    private ArrayList<Mode> filterModes(Mode[] oldModes, int minHeight, int maxHeight) {
        ArrayList<Mode> newModes = new ArrayList<>();

        if (minHeight == -1 || maxHeight == -1) {
            return newModes;
        }

        int modesNum = oldModes.length;

        for (int i = 0; i < modesNum; ++i) {
            Mode mode = oldModes[i];
            int height = mode.getPhysicalHeight();
            if (height >= minHeight && height <= maxHeight) {
                newModes.add(mode);
            }
        }

        if (newModes.isEmpty()) {
            Log.i(TAG, "MODE CANDIDATES NOT FOUND!! Old modes: " + Arrays.asList(oldModes));
        } else {
            Log.i(TAG, "FOUND MODE CANDIDATES! New modes: " + newModes);
        }

        return newModes;
    }

    protected Mode findCloserMode(Mode[] modes, float videoFramerate) {
        if (modes == null) {
            return null;
        }

        return findCloserMode(Arrays.asList(modes), videoFramerate, null);
    }

    /**
     * The mode for the video's frame rate: the first refresh rate related to it (see getRateMapping) that a mode has. Of the related
     * rates that show its frames as evenly, one the display switches to seamlessly goes first (see isSeamless).<br/>
     * FIX: rates were matched by their hundredths cut off, so the 47.952 Hz of a display (48000/1001) was 4795, never the 4794 asked
     * for 23.976 fps, and the video was played at 48 Hz, one frame dropped each 42 s. The same for 49.95 Hz, and for a 24 Hz mode
     * reported as 23.999998 Hz (2399). They're matched within {@link UhdHelper#RATE_TOLERANCE} instead.<br/>
     * FIX: not for one that shows each frame fewer times: with the double refresh rate on, 23.976 fps was played at 23.976 Hz, seamless
     * or the display's mode (e.g. kept from the video before), rather than 47.952 Hz. The double rate goes first (see getRepeats).<br/>
     * FIX: a rate that shows the frames evenly goes before an earlier one that doesn't (see MATCH_TOLERANCE): with the double refresh
     * rate on and no 47.952 Hz mode, 23.976 fps was played at 48 Hz, a frame dropped each 42 s, rather than 23.976 Hz.
     *
     * @param isSeamless whether the display switches to a mode seamlessly, null if not known
     */
    @VisibleForTesting
    Mode findCloserMode(List<Mode> modes, float videoFramerate, @Nullable Predicate<Mode> isSeamless) {
        HashMap<Integer, int[]> relatedRates = getRateMapping();

        int myRate = toRateKey(relatedRates, videoFramerate);
        int[] rates = relatedRates.get(myRate);

        if (rates == null) {
            return null;
        }

        float videoRate = toRefreshRate(myRate);
        List<Mode> found = new ArrayList<>();
        int firstIndex = -1;
        float firstError = 0;

        for (int rate : rates) {
            Mode mode = findModeByRate(modes, toRefreshRate(rate));

            if (mode == null) {
                continue;
            }

            float error = getCadenceError(mode.getRefreshRate(), videoRate);

            if (firstIndex == -1 || (firstError >= MATCH_TOLERANCE && error < MATCH_TOLERANCE)) {
                firstIndex = found.size();
                firstError = error;
            }

            found.add(mode);
        }

        if (firstIndex == -1) {
            return null;
        }

        Mode first = found.get(firstIndex);

        if (isSeamless == null || isSeamless.test(first)) {
            return first;
        }

        int firstRepeats = getRepeats(first.getRefreshRate(), videoRate);

        for (Mode mode : found.subList(firstIndex + 1, found.size())) {
            if (getCadenceError(mode.getRefreshRate(), videoRate) <= firstError + CADENCE_ERROR_TOLERANCE
                    && getRepeats(mode.getRefreshRate(), videoRate) >= firstRepeats && isSeamless.test(mode)) {
                Log.i(TAG, "Seamless mode " + mode + " instead of " + first);
                return mode;
            }
        }

        return first;
    }

    /**
     * The key of getRateMapping for the frame rate: the one of the same rate, e.g. 2397 for 23.976 or 23.97 (the frame rate correction),
     * otherwise its hundredths, 23.xx being 23.976
     */
    private static int toRateKey(HashMap<Integer, int[]> relatedRates, float frameRate) {
        for (int key : relatedRates.keySet()) {
            if (UhdHelper.isSameRate(toRefreshRate(key), frameRate)) {
                return key;
            }
        }

        int myRate = (int) (frameRate * 100.0F);

        if (myRate >= 2300 && myRate <= 2399) {
            myRate = 2397;
        }

        return myRate;
    }

    /**
     * The refresh rate in Hz of a getRateMapping one: the NTSC ones are 1000/1001 of the whole one, e.g. 2397 is 24000/1001
     */
    @VisibleForTesting
    static float toRefreshRate(int rate) {
        switch (rate) {
            case 2397:
                return UhdHelper.NTSC_24;
            case 2497:
                return UhdHelper.NTSC_25;
            case 2997:
                return UhdHelper.NTSC_30;
            case 4794:
                return UhdHelper.NTSC_48;
            case 4994:
                return UhdHelper.NTSC_50;
            case 5994:
                return UhdHelper.NTSC_60;
            default:
                return rate / 100f;
        }
    }

    /**
     * Of the modes with the refresh rate, the last: the modes of the resolution switch are sorted from the biggest (see
     * filterModesByWidth), so it's the closest to the video's
     */
    @Nullable
    private static Mode findModeByRate(List<Mode> modes, float refreshRate) {
        Mode result = null;

        for (Mode mode : modes) {
            if (mode != null && UhdHelper.isSameRate(mode.getRefreshRate(), refreshRate)) {
                result = mode;
            }
        }

        return result;
    }

    /**
     * How many times a refresh rate shows each frame of a frame rate: 2 for 47.952 Hz and 23.976 fps, 1 for 23.976 Hz
     */
    private static int getRepeats(float refreshRate, float frameRate) {
        return frameRate > 0 ? Math.round(refreshRate / frameRate) : 0;
    }

    /**
     * How unevenly a refresh rate shows the frames of a frame rate: 0 when it's a multiple of it (e.g. 48 Hz for 24 fps), 0.001 for
     * 24 Hz and 23.976 fps (a frame dropped each 42 s), 0.17 for 60 Hz and 24 fps (3:2 pulldown)
     */
    public static float getCadenceError(float refreshRate, float frameRate) {
        if (frameRate <= 0) {
            return Float.MAX_VALUE;
        }

        float ratio = refreshRate / frameRate;
        int multiple = Math.round(ratio);

        if (multiple < 1) {
            return Float.MAX_VALUE;
        }

        return Math.abs(ratio - multiple) / multiple;
    }

    private HashMap<Integer, int[]> getRateMapping() {
        HashMap<Integer, int[]> rateMapping = mIsDoubleRefreshRateEnabled ? getDoubleRateMapping() : getSingleRateMapping();
        //return apply24RateSkip(rateMapping);
        return rateMapping;
    }

    private HashMap<Integer, int[]> getSingleRateMapping() {
        HashMap<Integer, int[]> relatedRates = new HashMap<>();
        relatedRates.put(1500, new int[]{3000, 6000, 2997, 5994});
        relatedRates.put(2397, new int[]{2397, 2400, 3000, 6000});
        relatedRates.put(2400, new int[]{2400, 2397, 3000, 6000});
        // FIX: as the double rate mapping has them: 24.975 and 49.95 fps (see toRefreshRate) had none, and 59.94 fps no 29.97 Hz
        relatedRates.put(2497, new int[]{2497, 2500, 4994, 5000});
        relatedRates.put(2500, new int[]{2500, 5000});
        relatedRates.put(2997, new int[]{2997, 5994, 3000, 6000});
        relatedRates.put(3000, new int[]{3000, 6000, 2997, 5994});
        relatedRates.put(4794, new int[]{4794, 4800});
        relatedRates.put(4800, new int[]{4800, 4794});
        relatedRates.put(4994, new int[]{4994, 5000, 2497, 2500});
        relatedRates.put(5000, new int[]{5000, 2500});
        relatedRates.put(5994, new int[]{5994, 6000, 2997, 3000});
        relatedRates.put(6000, new int[]{6000, 5994, 3000});
        return relatedRates;
    }

    /**
     * ExoPlayer reports wrong for 60 and 30 fps formats.<br/>
     * Do workarounds: 60 => 59.94, 30 => 59.94
     */
    private HashMap<Integer, int[]> getDoubleRateMapping() {
        HashMap<Integer, int[]> relatedRates = new HashMap<>();
        relatedRates.put(1500, new int[]{6000, 3000, 5994, 2997});
        relatedRates.put(2397, new int[]{4794, 4800, 2397, 2400});
        relatedRates.put(2400, new int[]{4800, 2400, 4794, 2397});
        relatedRates.put(2497, new int[]{4994, 5000, 2497, 2500});
        relatedRates.put(2500, new int[]{5000, 2500});
        relatedRates.put(2997, new int[]{5994, 6000, 2997, 3000});
        relatedRates.put(3000, new int[]{6000, 3000, 5994, 2997});
        relatedRates.put(4794, new int[]{4794, 4800});
        relatedRates.put(4800, new int[]{4800, 4794});
        relatedRates.put(4994, new int[]{4994, 5000, 2497, 2500});
        relatedRates.put(5000, new int[]{5000, 2500});
        relatedRates.put(5994, new int[]{5994, 6000, 2997, 3000});
        relatedRates.put(6000, new int[]{6000, 5994, 3000});
        return relatedRates;
    }

    private HashMap<Integer, int[]> apply24RateSkip(HashMap<Integer, int[]> rateMapping) {
        if (mIsSkip24RateEnabled) {
            rateMapping.remove(2397);
            rateMapping.remove(2400);
            rateMapping.remove(2497);
        }

        return rateMapping;
    }

    /**
     * Utility method to check if device is Amazon Fire TV device
     * @return {@code true} true if device is Amazon Fire TV device.
     */
    public static boolean isAmazonFireTVDevice(){
        String deviceName = Build.MODEL;
        String manufacturerName = Build.MANUFACTURER;
        return (deviceName.startsWith("AFT")
                && "Amazon".equalsIgnoreCase(manufacturerName));
    }

    public boolean supportsDisplayModeChangeComplex() {
        if (mContext == null) {
            return false;
        }

        if (mModeLength == -1) {
            Mode[] supportedModes = null;

            if (VERSION.SDK_INT >= 21) {
                supportedModes = getUhdHelper().getSupportedModes();
            }

            mModeLength = supportedModes == null ? 0 : supportedModes.length;
            String signature = supportedModes != null ? toSignature(supportedModes) : null;

            if (signature != null) {
                mReadModesSignature = signature;
            }
        }

        return mModeLength >= 1 && supportsDisplayModeChange();
    }

    /**
     * Check whether device supports mode change. Also shows toast if no
     * @return mode change supported
     */
    public static boolean supportsDisplayModeChange() {
        boolean supportedDevice = true;

        //We fail for following conditions
        if(VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            supportedDevice = false;
        } else {
            switch (VERSION.SDK_INT) {
                case Build.VERSION_CODES.LOLLIPOP:
                case Build.VERSION_CODES.LOLLIPOP_MR1:
                    if (!isAmazonFireTVDevice()) {
                        supportedDevice = false;
                    }
                    break;
            }
        }

        if (!supportedDevice) {
            Log.i(TAG, "Device doesn't support display mode change");
        }

        return supportedDevice;
    }

    public boolean displayModeSyncInProgress() {
        return mDisplaySyncInProgress;
    }

    @Override
    public void onModeChanged(Mode mode) {
        mDisplaySyncInProgress = false;

        // FIX: the original mode restored was checked against the video's (mNewMode), so its switch was an error
        Mode requestedMode = mRequestedMode;

        if (requestedMode == null) {
            Log.d(TAG, "Ignore mode change. AFR isn't activated.");
            notifyModeEnd(mode != null);
            return;
        }

        UhdHelper uhdHelper = getUhdHelper();
        Mode currentMode = uhdHelper != null ? uhdHelper.getCurrentMode() : null;

        if (currentMode == null) {
            Log.e(TAG, "Mode change failure. Internal error occurred.");
            notifyModeCancel("current mode unknown");
            return;
        } else {
            // The same size and rate under another id is the mode asked for too (see UhdHelper#isSameMode)
            if (currentMode.getModeId() != requestedMode.getModeId() && !UhdHelper.isSameMode(currentMode, requestedMode)) {
                Log.e(TAG, "Mode change failure. Current mode id is %s. Expected mode id is %s", currentMode.getModeId(), requestedMode.getModeId());

                Mode[] modes = uhdHelper.getSupportedModes();

                if (findListedMode(modes, requestedMode) == null) {
                    // Refused before any switch: the display doesn't list it (any more)
                    notifyModeCancel(UhdHelper.toShortResolution(requestedMode) + " not listed");
                    return;
                }

                // Timed out, still in another mode: not made. FIX: not the display's refusal when the player wasn't shown (e.g. Home
                // with background playback: Android doesn't switch for a window not shown), nor for the original mode (a switch back,
                // a mode the display was in): neither counted (it would be skipped for the videos that need it), nor told as failed
                // and paused for (see AutoFrameRateController#onModeError), but as no switch.
                if (mode == null && !uhdHelper.isTargetWindowShown()) {
                    notifyModeCancel("player hidden");
                    return;
                }

                // The original mode's too: it may be twice the video's rate (e.g. 60 Hz for 30 fps)
                countHalved(modes, requestedMode, currentMode);

                if (mode == null && UhdHelper.isSameMode(requestedMode, mOriginalMode)) {
                    // Not a restore only: a video's mode may be the original's size and rate (e.g. 60 fps after a 24 fps video)
                    notifyModeCancel("original mode not made");
                    return;
                }

                if (mode == null) {
                    checkModesChanged(modes);
                    String key = toKey(requestedMode);
                    Integer failures = mFailedSwitches.get(key);
                    mFailedSwitches.put(key, failures != null ? failures + 1 : 1);
                }

                if (mode != null) {
                    // It's in that one: still going back from it as the player opens again, it was saved as the original (see
                    // saveOriginalState)
                    mLastSwitchedMode = UhdHelper.isSameMode(currentMode, mOriginalMode) ? null : currentMode;

                    if (mListener != null) {
                        mListener.onOtherModeMade(requestedMode, currentMode);
                    }

                    return;
                }

                if (mListener != null) {
                    mListener.onModeError(requestedMode);
                }
            } else {
                Log.d(TAG, "Mode changed successfully");
                mFailedSwitches.remove(toKey(requestedMode));
                mLastSwitchedMode = UhdHelper.isSameMode(requestedMode, mOriginalMode) ? null : requestedMode;
            }
        }

        notifyModeEnd(mode != null);
    }

    private void notifyModeEnd(boolean reported) {
        if (mListener != null) {
            mListener.onModeEnd(reported);
        }
    }

    // switch frame rate only
    private boolean getNeedDisplaySync() {
        return true;
    }

    public boolean syncDisplayMode(Window window, int videoWidth, float videoFramerate) {
        return syncDisplayMode(window, videoWidth, videoFramerate, false);
    }

    /**
     * Tries to find best suited display params for the video
     * @param window window object
     * @param videoWidth width of the video material
     * @param videoFramerate framerate of the video
     * @return
     */
    public boolean syncDisplayMode(Window window, int videoWidth, float videoFramerate, boolean force) {
        if (supportsDisplayModeChange() && videoWidth >= 10) {
            UhdHelper uhdHelper = getUhdHelper();

            if (uhdHelper == null || window == null) {
                notifyModeCancel("no window");
                return false;
            }

            Mode[] modes = uhdHelper.getSupportedModes();

            Log.d(TAG, "Modes supported by device:");
            Log.d(TAG, Arrays.asList(modes));

            Mode currentMode = uhdHelper.getCurrentMode();
            Mode closerMode = findMode(modes, currentMode, videoWidth, videoFramerate);

            if (closerMode == null) {
                String msg = "Could not find closer refresh rate for " + videoFramerate + "fps";
                Log.i(TAG, msg);

                // FIX: a mode left on the window from before (e.g. the previous video's, asked for before Next) took the display there
                // under this video, with nothing waiting for it
                if (currentMode != null) {
                    keepCurrentMode(window, uhdHelper, currentMode);
                }

                if (modes.length == 1) { // notify tvQuickActions or other related software
                    if (mListener != null) {
                        mListener.onModeError(null);
                    }
                } else {
                    notifyModeCancel(describeNoMode(videoFramerate, getCandidateModes(modes, currentMode, videoWidth)));
                }
                return false;
            }

            Log.i(TAG, "Found closer mode: " + closerMode + " for fps " + videoFramerate);
            Log.i(TAG, "Current mode: " + currentMode);

            if (!force && closerMode.equals(currentMode)) {
                Mode unskippedMode = findMode(modes, currentMode, videoWidth, videoFramerate, false, true);

                if (unskippedMode != null && !unskippedMode.equals(currentMode)) {
                    // FIX: kept only as the video's mode is skipped (see FAILED_SWITCHES_TO_SKIP): the window isn't pointed back to the
                    // mode reported, as the display may be in the one asked for and report the other (it was counted as not made)
                    // FIX: only if the window asks for the mode skipped: another one (e.g. the previous video's, asked for before Next) took
                    // the display there under this video, with nothing waiting for it
                    Log.i(TAG, "Mode skipped: " + unskippedMode);

                    if (window.getAttributes().preferredDisplayModeId == unskippedMode.getModeId()) {
                        uhdHelper.cancelPendingSwitch();
                        mDisplaySyncInProgress = false;
                    } else {
                        keepCurrentMode(window, uhdHelper, currentMode);
                    }

                    notifyModeCancel(describeKeptForSkipped(currentMode, videoFramerate, modes, videoWidth));
                    return false;
                }

                Log.i(TAG, "Do not need to change mode.");
                keepCurrentMode(window, uhdHelper, closerMode);
                // FIX: the video's mode, made without a switch asked for (e.g. by the system for the surface's frame rate, seamless on HDMI
                // QMS): the window asks for it, as for one asked for, and it's the one switched to (see saveOriginalState)
                if (mOriginalMode != null && !UhdHelper.isSameMode(closerMode, mOriginalMode)) {
                    UhdHelper.pinPreferredDisplayModeId(window, closerMode.getModeId());
                    mLastSwitchedMode = closerMode;
                }
                notifyModeCancel(describeKept(closerMode, videoFramerate, modes, videoWidth));
                return false;
            }

            boolean seamless = uhdHelper.isSeamlessSwitch(closerMode);
            mNewMode = closerMode;
            mNewModeFrameRate = videoFramerate;
            mRequestedMode = closerMode;
            // FIX: as it's asked for, not once made: the player left during the switch (its report never came), and opened again while the
            // display was still in it or going back, saved it as the original (see saveOriginalState), a restore to it after each video
            if (!UhdHelper.isSameMode(closerMode, mOriginalMode)) {
                mLastSwitchedMode = closerMode;
            }

            if (!force && uhdHelper.isSwitchPending(window, closerMode.getModeId())) {
                // Asked for already (e.g. by the previous video): the switch in progress calls back once it's reported
                Log.i(TAG, "Mode switch is already in progress.");
            } else {
                uhdHelper.setPreferredDisplayModeId(window, closerMode.getModeId(), true);
            }

            mDisplaySyncInProgress = true;

            if (mListener != null) {
                mListener.onModeStart(closerMode, seamless);
            }

            return true;
        }

        return false;
    }

    /**
     * The display is in the mode wanted: a switch to another one that's in progress is called off, and a mode left on the window from
     * before (e.g. the previous video's) doesn't take the display elsewhere once the window is laid out
     */
    private void keepCurrentMode(Window window, UhdHelper uhdHelper, Mode currentMode) {
        uhdHelper.cancelPendingSwitch();
        mDisplaySyncInProgress = false;
        UhdHelper.updatePreferredDisplayModeId(window, currentMode.getModeId());
    }

    private void notifyModeCancel(String reason) {
        if (mListener != null) {
            mListener.onModeCancel(reason);
        }
    }

    /**
     * Why the mode the display is in is kept for the video, short: e.g. "3840x2160@48 matches 24 fps". It shows the frames evenly,
     * the user skips 24 fps, or no mode offered does better.
     */
    private String describeKept(Mode mode, float videoFramerate, Mode[] modes, int videoWidth) {
        if (getCadenceError(mode.getRefreshRate(), videoFramerate) < MATCH_TOLERANCE) {
            return UhdHelper.toShortResolution(mode) + " matches " + UhdHelper.formatRate(videoFramerate) + " fps";
        }

        if (isSkip24(videoFramerate, mode)) {
            return "Skip 24 fps on";
        }

        return describeNoMode(videoFramerate, getCandidateModes(modes, mode, videoWidth));
    }

    /**
     * The mode the display is in kept as the video's mode is skipped (see FAILED_SWITCHES_TO_SKIP). FIX: one that shows the frames
     * evenly is told as kept, e.g. "3840x2160@23.976 matches 23.976 fps (failed: 3840x2160@47.952)": it was "no mode for 23.976 fps".
     */
    private String describeKeptForSkipped(Mode mode, float videoFramerate, Mode[] modes, int videoWidth) {
        if (getCadenceError(mode.getRefreshRate(), videoFramerate) < MATCH_TOLERANCE) {
            String skipped = describeSkipped();
            return describeKept(mode, videoFramerate, modes, videoWidth) + (skipped.isEmpty() ? "" : " (" + skipped.substring(2) + ")");
        }

        return describeNoMode(videoFramerate, getCandidateModes(modes, mode, videoWidth));
    }

    /**
     * E.g. "no mode for 24 fps (50, 60 Hz; failed: 3840x2160@24)": the rates the display has, and the modes skipped
     */
    private String describeNoMode(float videoFramerate, List<Mode> candidates) {
        return "no mode for " + UhdHelper.formatRate(videoFramerate) + " fps (" + describeRates(candidates) + describeSkipped() + ")";
    }

    /**
     * The refresh rates of the modes, e.g. "23.976, 60.000 Hz"
     */
    @VisibleForTesting
    static String describeRates(List<Mode> modes) {
        TreeSet<Float> rates = new TreeSet<>();

        for (Mode mode : modes) {
            if (mode != null) {
                rates.add(mode.getRefreshRate());
            }
        }

        if (rates.isEmpty()) {
            return "no modes";
        }

        // The same rate reported twice (e.g. 24 and 23.999998) is written once
        java.util.LinkedHashSet<String> written = new java.util.LinkedHashSet<>();

        for (float rate : rates) {
            written.add(UhdHelper.formatRate(rate));
        }

        return android.text.TextUtils.join(", ", written) + " Hz";
    }

    /**
     * The mode syncDisplayMode would ask for the video, null if none
     */
    @Nullable
    public Mode getTargetMode(int videoWidth, float videoFramerate) {
        return getTargetMode(videoWidth, videoFramerate, true);
    }

    /**
     * @param withoutSkippedRates false for the mode it would ask for if the user skipped no refresh rate (see setSkippedRefreshRates)
     */
    @Nullable
    public Mode getTargetMode(int videoWidth, float videoFramerate, boolean withoutSkippedRates) {
        if (!supportsDisplayModeChange() || videoWidth < 10 || getUhdHelper() == null) {
            return null;
        }

        Mode currentMode = getUhdHelper().getCurrentMode();

        return findMode(getUhdHelper().getSupportedModes(), currentMode, videoWidth, videoFramerate, true, withoutSkippedRates);
    }

    /**
     * The mode the display is in, null if not known
     */
    @Nullable
    public Mode getCurrentMode() {
        return getUhdHelper() != null ? getUhdHelper().getCurrentMode() : null;
    }

    @Nullable
    private Mode findMode(Mode[] modes, Mode currentMode, int videoWidth, float videoFramerate) {
        return findMode(modes, currentMode, videoWidth, videoFramerate, true, true);
    }

    /**
     * @param withoutFailed without the modes the display didn't switch to (see removeSkipped)
     * @param withoutSkippedRates without the refresh rates the user skips (see setSkippedRefreshRates)
     */
    @Nullable
    private Mode findMode(Mode[] modes, Mode currentMode, int videoWidth, float videoFramerate, boolean withoutFailed,
            boolean withoutSkippedRates) {
        List<Mode> resultModes = getCandidateModes(modes, currentMode, videoWidth, withoutFailed, withoutSkippedRates);
        boolean skipFps = isSkip24(videoFramerate, currentMode);

        UhdHelper uhdHelper = getUhdHelper();
        // The first rate for the video that's seamless (e.g. 30 Hz for 30 fps, as before). With the double refresh rate on, the mode
        // the display is in counts as one: a rate that isn't seamless gives way to the mode the display is in, or a seamless one, if
        // they show the frames as evenly and as many times (see findCloserMode): 47.952 Hz not to 23.976 Hz.
        // FIX: not with it off: 30 fps on 60 Hz stayed at 60 Hz, as the single rate mapping has 60 Hz for 30 fps too. With it off the
        // video's own rate goes first, as before, unless another is seamless (e.g. HDMI QMS). FIX: the mode the display is in isn't
        // one then: Android 12+ says it's seamless (nothing to switch, see UhdHelper#isSeamlessSwitch), and it went first all the same.
        Predicate<Mode> isSeamless = null;

        if (uhdHelper != null) {
            Predicate<Mode> seamless = uhdHelper.getSeamlessSwitchTest();
            isSeamless = mIsDoubleRefreshRateEnabled ? mode -> UhdHelper.isSameMode(mode, currentMode) || seamless.test(mode)
                    : mode -> !UhdHelper.isSameMode(mode, currentMode) && seamless.test(mode);
        }

        float rate = skipFps ? getSkip24RefreshRate(currentMode) : videoFramerate;
        resultModes = removeHalved(resultModes, currentMode, rate);

        // FIX: the first rate for the video is the mode the display is in: no switch. With the double refresh rate off, the seamless test
        // above leaves that mode out, so another seamless one took its place, and back for the next video (30 fps: 30 Hz, 60 Hz, 30 Hz).
        if (UhdHelper.isSameMode(findCloserMode(resultModes, rate, null), currentMode)) {
            return currentMode;
        }

        Mode closerMode = findCloserMode(resultModes, rate, isSeamless);

        // The mode the display is in rather than another of the same size and rate (a mode listed twice): no switch
        return UhdHelper.isSameMode(closerMode, currentMode) ? currentMode : closerMode;
    }

    /**
     * The modes the video's is picked from: of the video's size or bigger with the resolution switch, else of the display's
     */
    private List<Mode> getCandidateModes(Mode[] modes, Mode currentMode, int videoWidth) {
        return getCandidateModes(modes, currentMode, videoWidth, true, true);
    }

    private List<Mode> getCandidateModes(Mode[] modes, Mode currentMode, int videoWidth, boolean withoutFailed,
            boolean withoutSkippedRates) {
        checkModesChanged(modes);
        List<Mode> resultModes = new ArrayList<>();

        if (mIsResolutionSwitchEnabled) {
            resultModes = filterModesByWidth(modes, Math.max(videoWidth, HD));
            resultModes = removeSkipped(resultModes, currentMode, withoutFailed, withoutSkippedRates);
        }

        boolean needResolutionSwitch = !resultModes.isEmpty();

        Log.i(TAG, "Need resolution switch: " + needResolutionSwitch);

        if (!needResolutionSwitch) {
            resultModes = filterSameResolutionModes(modes, currentMode);
            resultModes = removeSkipped(resultModes, currentMode, withoutFailed, withoutSkippedRates);
        }

        return resultModes;
    }

    /**
     * Without the modes the display didn't switch to (see FAILED_SWITCHES_TO_SKIP), except the one it's in: it works. Without the
     * refresh rates the user skips (see setSkippedRefreshRates), the one it's in too: as if the display didn't have them.
     */
    private List<Mode> removeSkipped(List<Mode> modes, Mode currentMode, boolean withoutFailed, boolean withoutSkippedRates) {
        boolean removeFailed = withoutFailed && !mFailedSwitches.isEmpty();
        boolean removeSkippedRates = withoutSkippedRates && !mSkippedRates.isEmpty();

        if (!removeFailed && !removeSkippedRates) {
            return modes;
        }

        List<Mode> result = new ArrayList<>();

        for (Mode mode : modes) {
            if (removeSkippedRates && mode != null && UhdHelper.isListedRate(mode.getRefreshRate(), mSkippedRates)) {
                Log.i(TAG, "Skipped " + mode + ": the user skips its refresh rate");
            } else if (removeFailed && isSkipped(mode) && !UhdHelper.isSameMode(mode, currentMode)) {
                Log.i(TAG, "Skipped " + mode + ": the display didn't switch to it before");
            } else {
                result.add(mode);
            }
        }

        return result;
    }

    /**
     * Without the modes of twice the frame rate that the display answered with the frame rate itself (see HALVED_SWITCHES_TO_SKIP), when
     * it has the mode it went to: that one is asked for, and the display reports it. Except the one it's in: it works, with no switch.
     */
    private List<Mode> removeHalved(List<Mode> modes, Mode currentMode, float frameRate) {
        if (mHalvedSwitches.isEmpty()) {
            return modes;
        }

        List<Mode> result = new ArrayList<>();

        for (Mode mode : modes) {
            Integer halved = mode != null && isTwice(mode.getRefreshRate(), frameRate) ? mHalvedSwitches.get(toKey(mode)) : null;

            if (halved != null && halved >= HALVED_SWITCHES_TO_SKIP && !UhdHelper.isSameMode(mode, currentMode)
                    && findHalfMode(modes, mode) != null) {
                Log.i(TAG, "Skipped " + mode + ": the display goes to half its refresh rate instead");
            } else {
                result.add(mode);
            }
        }

        return result;
    }

    @Nullable
    private static Mode findHalfMode(List<Mode> modes, Mode mode) {
        for (Mode other : modes) {
            if (other != null && isHalfOf(other, mode)) {
                return other;
            }
        }

        return null;
    }

    private static boolean isHalfOf(Mode mode, Mode other) {
        return mode.getPhysicalWidth() == other.getPhysicalWidth() && mode.getPhysicalHeight() == other.getPhysicalHeight()
                && isTwice(other.getRefreshRate(), mode.getRefreshRate());
    }

    /**
     * E.g. 50 and 25, 59.94 and 30
     */
    private static boolean isTwice(float rate, float other) {
        return getRepeats(rate, other) == 2 && getCadenceError(rate, other) < NTSC_TOLERANCE;
    }

    /**
     * A video's switch (not a restore's) the display didn't make: counted when it was to twice the video's frame rate, and the display is
     * at half of it
     */
    private void countHalved(Mode[] modes, Mode requestedMode, Mode currentMode) {
        if (requestedMode != mNewMode || !isTwice(requestedMode.getRefreshRate(), mNewModeFrameRate)
                || !isHalfOf(currentMode, requestedMode)) {
            return;
        }

        checkModesChanged(modes);
        String key = toKey(requestedMode);
        Integer halved = mHalvedSwitches.get(key);
        mHalvedSwitches.put(key, halved != null ? halved + 1 : 1);

        if (mContext != null) {
            getHalvedPrefs().edit().putString(KEY_MODES, mModesSignature).putInt(key, mHalvedSwitches.get(key)).apply();
        }
    }

    /**
     * Of the display whose modes these are: none for another
     */
    private void loadHalved() {
        mHalvedSwitches.clear();

        if (mContext == null) {
            return;
        }

        SharedPreferences prefs = getHalvedPrefs();
        String modes = prefs.getString(KEY_MODES, null);

        if (modes == null) {
            return;
        }

        if (!modes.equals(mModesSignature)) {
            prefs.edit().clear().apply();
            return;
        }

        for (java.util.Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
            if (entry.getValue() instanceof Integer) {
                mHalvedSwitches.put(entry.getKey(), (Integer) entry.getValue());
            }
        }
    }

    private SharedPreferences getHalvedPrefs() {
        return mContext.getSharedPreferences(HALVED_PREFS, Context.MODE_PRIVATE);
    }

    private boolean isSkipped(Mode mode) {
        Integer failures = mFailedSwitches.get(toKey(mode));
        return failures != null && failures >= FAILED_SWITCHES_TO_SKIP;
    }

    /**
     * The modes skipped (see removeSkipped), e.g. "; failed: 3840x2160@24". Empty if none.
     */
    private String describeSkipped() {
        TreeSet<String> skipped = new TreeSet<>();

        for (java.util.Map.Entry<String, Integer> entry : mFailedSwitches.entrySet()) {
            if (entry.getValue() >= FAILED_SWITCHES_TO_SKIP) {
                skipped.add(entry.getKey());
            }
        }

        return skipped.isEmpty() ? "" : "; failed: " + android.text.TextUtils.join(", ", skipped);
    }

    /**
     * The failed switches are forgotten when the display's modes change: another TV, or the same with other settings, may switch.
     * FIX: not for no modes: a read that failed (see UhdHelper#getSupportedModes, e.g. during an HDMI renegotiation) forgot them all,
     * and the next videos waited for the timeout again.
     */
    private void checkModesChanged(Mode[] modes) {
        String signature = toSignature(modes);

        if (signature == null) {
            return;
        }

        if (!signature.equals(mModesSignature)) {
            mModesSignature = signature;
            mFailedSwitches.clear();
            loadHalved();
        }
    }

    /**
     * The modes by their sizes and rates (see toKey), e.g. "[3840x2160@24, 3840x2160@60]": null for none
     */
    @Nullable
    private static String toSignature(Mode[] modes) {
        TreeSet<String> keys = new TreeSet<>();

        for (Mode mode : modes) {
            if (mode != null) {
                keys.add(toKey(mode));
            }
        }

        return keys.isEmpty() ? null : keys.toString();
    }

    /**
     * The display's modes as last read (see toSignature), null if none read
     */
    @Nullable
    public String getModesSignature() {
        return mReadModesSignature;
    }

    /**
     * How long the switch asked for waits before it starts, in ms (see UhdHelper#getSwitchStartDelayMs)
     */
    public long getSwitchStartDelayMs() {
        UhdHelper uhdHelper = getUhdHelper();
        return uhdHelper != null ? uhdHelper.getSwitchStartDelayMs() : 0;
    }

    /**
     * A mode by its size and rate, not its id: ids may be given again when the display's modes change
     */
    private static String toKey(Mode mode) {
        return UhdHelper.toShortResolution(mode); // to the thousandth: 24 and 23.976 apart, 24 and 23.999998 the same
    }

    /**
     * The mode among the display's of the same size and rate, the same id first: ids may be given again when the display's modes
     * change (e.g. the HDMI link made again). Null if the display doesn't list it any more.
     */
    @Nullable
    private static Mode findListedMode(Mode[] modes, Mode mode) {
        Mode sameMode = null;

        for (Mode listed : modes) {
            if (listed == null || !UhdHelper.isSameMode(listed, mode)) {
                continue;
            }

            if (listed.getModeId() == mode.getModeId()) {
                return listed;
            }

            if (sameMode == null) {
                sameMode = listed;
            }
        }

        return sameMode;
    }

    /**
     * The refresh rate a 24 fps video plays at with "Skip 24 fps" on: the original mode's. FIX: not the mode the display is in: after a
     * 25 fps video it stayed at 50 Hz, and turned on during a 24 fps one at 24 Hz.
     */
    private float getSkip24RefreshRate(Mode currentMode) {
        return mOriginalMode != null ? mOriginalMode.getRefreshRate() : currentMode.getRefreshRate();
    }

    /**
     * The user skips 24 fps: the display plays it at the original mode's rate (see getSkip24RefreshRate)
     */
    private boolean isSkip24(float videoFramerate, Mode currentMode) {
        // Rate boundaries slightly increased to perfect compare between two floats
        return mIsSkip24RateEnabled && videoFramerate >= 23.96 && videoFramerate <= 24.98 && currentMode != null;
    }

    public void resetMode(Window window) {
        if (getUhdHelper() != null) {
            getUhdHelper().setPreferredDisplayModeId(window, 0, true);
        }
    }

    /**
     * Lazy init of uhd helper.<br/>
     * Convenient when user doesn't use a afr at all.
     * @return helper
     */
    protected UhdHelper getUhdHelper() {
        if (mUhdHelper == null && mContext != null) {
            mUhdHelper = new UhdHelper(mContext);
            mUhdHelper.registerModeChangeListener(this);
        }

        return mUhdHelper;
    }

    public void saveOriginalState() {
        Mode mode = getCurrentMode();

        // FIX: the player opened again while the display is still going back from the last video's mode (1-2 s): that mode isn't the
        // original, the one before stays. FIX: not for good: once the display had its time to go back (see RESTORE_GUARD_MS) it's in
        // that mode for another reason (e.g. the user's new default), saved. Timed from the player left or the mode kept after it let
        // go, as the display goes back by itself then (no restore asked, see onDisplayGoingBack), or from the last restore asked: a
        // restore asked before, long ago, doesn't end it sooner.
        if (mOriginalMode != null && mLastSwitchedMode != null && UhdHelper.isSameMode(mode, mLastSwitchedMode)
                && !UhdHelper.isSameMode(mode, mOriginalMode)
                && mGoingBackMs > 0 && getTimeMs() - mGoingBackMs < RESTORE_GUARD_MS) {
            Log.d(TAG, "Not saving mode: the display is still in the last one switched to, " + mode);
            return;
        }

        saveState(STATE_ORIGINAL);
    }

    public boolean restoreOriginalState(Window window, boolean force) {
        return restoreState(window, STATE_ORIGINAL, force);
    }

    /**
     * The display goes back to the system's mode by itself: the player left (its window going away), or the mode kept after it let go
     * (see ModeSyncManager#clearKeptMode). See saveOriginalState.
     */
    public void onDisplayGoingBack() {
        mGoingBackMs = getTimeMs();
    }

    /**
     * Whether restoreOriginalState would switch the display: it's in another mode than the original
     */
    public boolean isRestoreNeeded() {
        UhdHelper uhdHelper = getUhdHelper();

        if (mOriginalMode == null || uhdHelper == null) {
            return false;
        }

        Mode listedMode = findListedMode(uhdHelper.getSupportedModes(), mOriginalMode);
        Mode mode = uhdHelper.getCurrentMode();

        return listedMode != null && mode != null && !listedMode.equals(mode) && !UhdHelper.isSameMode(listedMode, mode);
    }

    public boolean restoreOriginalState(Window window) {
        return restoreOriginalState(window, false);
    }

    private void saveState(int state) {
        Mode mode = getCurrentMode();

        Log.d(TAG, "Saving mode: " + mode);

        if (mode != null) {
            switch (state) {
                case STATE_ORIGINAL:
                    mOriginalMode = mode;
                    UhdHelper.setDefaultModeSize(mode);

                    AppPrefs.instance(mContext).setBootResolution(UhdHelper.toResolution(mode));
                    break;
            }
        }
    }

    private boolean restoreState(Window window, int state, boolean force) {
        Log.d(TAG, "Beginning to restore state...");

        Mode modeTmp = null;

        switch (state) {
            case STATE_ORIGINAL:
                modeTmp = mOriginalMode;
                break;
        }

        if (modeTmp == null) {
            Log.d(TAG, "Can't restore state. Mode is null.");
            return false;
        }

        UhdHelper uhdHelper = getUhdHelper();

        if (uhdHelper == null || window == null) {
            return false;
        }

        // FIX: the mode saved by its id: the display may give its modes other ids since (e.g. the HDMI link made again), and the id
        // asked for was refused, or another mode's. Found again by its size and rate.
        Mode listedMode = findListedMode(uhdHelper.getSupportedModes(), modeTmp);

        if (listedMode == null) {
            Log.d(TAG, "Can't restore state. The display doesn't list " + modeTmp + " any more.");
            notifyModeCancel("original " + UhdHelper.toShortResolution(modeTmp) + " not listed");
            return false;
        }

        modeTmp = listedMode;

        if (state == STATE_ORIGINAL) {
            mOriginalMode = listedMode;
        }

        Mode mode = uhdHelper.getCurrentMode();

        if (!force && (modeTmp.equals(mode) || UhdHelper.isSameMode(modeTmp, mode))) {
            Log.d(TAG, "Do not need to restore mode. Current mode is the same as new.");
            // FIX: a switch away in progress (e.g. the video left before it) is cancelled here: told, as syncDisplayMode does, or what
            // waits for it (see AutoFrameRateController#holdPlayback) waited for the timeout
            boolean wasSyncing = mDisplaySyncInProgress;
            // FIX: the mode the display is in, not the original's id: a mode listed twice switched to the other for nothing
            keepCurrentMode(window, uhdHelper, mode);
            if (wasSyncing) {
                notifyModeCancel("in original mode");
            }
            return false;
        }

        Log.d(TAG, "Restoring mode: " + modeTmp);

        if (state == STATE_ORIGINAL) {
            mGoingBackMs = getTimeMs();
        }

        boolean seamless = uhdHelper.isSeamlessSwitch(modeTmp);
        mRequestedMode = modeTmp;

        if (force || !uhdHelper.isSwitchPending(window, modeTmp.getModeId())) {
            uhdHelper.setPreferredDisplayModeId(window, modeTmp.getModeId(), true);
        }

        mDisplaySyncInProgress = true;

        if (mListener != null) {
            mListener.onModeStart(modeTmp, seamless);
        }

        return true;
    }

    public void resetStats() {
        mModeLength = -1;
    }

    public void setListener(AutoFrameRateListener listener) {
        mListener = listener;
    }

    /**
     * Set default mode to 1920x1080@50<br/>
     * Because switch not work with some devices running at 60HZ. Like: UGOOS
     */
    public void applyModeChangeFix(Window window) {
        if (mOriginalMode != null) {
            if (mOriginalMode.getRefreshRate() > 55) {
                setDefaultMode(window, mOriginalMode.getPhysicalWidth(), 50);
            } else {
                setDefaultMode(window, mOriginalMode.getPhysicalWidth(), 60);
            }
        } else {
            setDefaultMode(window, 1080, 50);
        }
    }

    private void setDefaultMode(Window window, int width, float frameRate) {
        // FIX: the mode for it, not mNewMode: with no switch needed (the display in it already) that was an earlier video's
        Mode defaultMode = getTargetMode(width, frameRate);
        syncDisplayMode(window, width, frameRate);

        if (defaultMode != null) {
            mOriginalMode = defaultMode;
            AppPrefs.instance(mContext).setBootResolution(UhdHelper.toResolution(mOriginalMode));
        }
    }

    public void setResolutionSwitchEnabled(boolean enabled) {
        mIsResolutionSwitchEnabled = enabled;
    }

    public boolean isResolutionSwitchEnabled() {
        return mIsResolutionSwitchEnabled;
    }

    public void setDoubleRefreshRateEnabled(boolean enabled) {
        // Turned on by the user: asked for again, e.g. the box's own frame rate setting that halved it may be off now
        if (enabled && !mIsDoubleRefreshRateEnabled) {
            mHalvedSwitches.clear();

            if (mContext != null) {
                getHalvedPrefs().edit().clear().apply();
            }
        }

        mIsDoubleRefreshRateEnabled = enabled;
    }

    public void setSkip24RateEnabled(boolean enabled) {
        mIsSkip24RateEnabled = enabled;
    }

    /**
     * The refresh rates the user skips (see PlayerData#getAfrSkipRefreshRates), in thousandths of Hz: a video's mode isn't of one, the
     * next rate the display has for it is taken, as if the display didn't have them. The original mode is restored all the same.
     */
    public void setSkippedRefreshRates(@Nullable List<Integer> ratesMilli) {
        mSkippedRates.clear();

        if (ratesMilli != null) {
            mSkippedRates.addAll(ratesMilli);
        }
    }

    /**
     * FIX: a new UhdHelper was made each time (each video), while the last one went on waiting for its switch: its timeout, 15 s on,
     * ended the hold of whatever video was starting then, and a switch asked for while another was in progress wasn't seen as one.
     * It's made again only for another app context, which it's made with.
     */
    public void setContext(Context context) {
        if (context == null) {
            return;
        }

        Context appContext = context.getApplicationContext() != null ? context.getApplicationContext() : context;

        if (appContext != mContext) {
            if (mUhdHelper != null) {
                mUhdHelper.cancelPendingSwitch();
            }

            mContext = appContext;
            mUhdHelper = null; // uhd helper uses context, so do re-init
        }
    }

    /**
     * Stops waiting for the switch in progress (e.g. the window's mode was taken back), without a callback
     */
    public void cancelPendingSwitch() {
        mDisplaySyncInProgress = false;

        if (mUhdHelper != null) {
            mUhdHelper.cancelPendingSwitch();
        }
    }
}
