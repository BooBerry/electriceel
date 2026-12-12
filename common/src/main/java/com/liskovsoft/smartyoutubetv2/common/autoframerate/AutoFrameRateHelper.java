package com.liskovsoft.smartyoutubetv2.common.autoframerate;

import android.app.Activity;
import android.content.Context;
import android.view.Window;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.DisplayHolder.Mode;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.DisplaySyncHelper;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.DisplaySyncHelper.AutoFrameRateListener;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.UhdHelper;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;

import java.util.HashMap;
import java.util.List;

public class AutoFrameRateHelper {
    private static final String TAG = AutoFrameRateHelper.class.getSimpleName();
    private static AutoFrameRateHelper sInstance;
    private final DisplaySyncHelper mSyncHelper;
    /**
     * The fps correction's: the exact NTSC rates (e.g. 24000/1001), not 23.97. The debug overlay checks the display's 23.976 Hz against
     * it (see AfrStatus#describeMatch), and 23.97 on 23.976 Hz was a frame repeated each 167 s. The mode picked is the same (see
     * DisplaySyncHelper#toRateKey).
     */
    private static final HashMap<Float, Float> FRAME_RATE_MAPPING = new HashMap<>();

    static {
        FRAME_RATE_MAPPING.put(24f, UhdHelper.NTSC_24);
        FRAME_RATE_MAPPING.put(30f, UhdHelper.NTSC_30);
        // As CUT_RATE_MAPPING has 47
        FRAME_RATE_MAPPING.put(48f, UhdHelper.NTSC_48);
        FRAME_RATE_MAPPING.put(60f, UhdHelper.NTSC_60);
    }

    /**
     * The NTSC rates YouTube tells as their whole number cut down: 23, 29, 47 or 59 fps for 23.976, 29.97, 47.952 or 59.94. No video
     * plays at those, so with the fps correction off too (see toExactFrameRate).
     */
    private static final HashMap<Float, Float> CUT_RATE_MAPPING = new HashMap<>();

    static {
        CUT_RATE_MAPPING.put(23f, UhdHelper.NTSC_24);
        CUT_RATE_MAPPING.put(29f, UhdHelper.NTSC_30);
        CUT_RATE_MAPPING.put(47f, UhdHelper.NTSC_48);
        CUT_RATE_MAPPING.put(59f, UhdHelper.NTSC_60);
    }

    /**
     * A rate timed from the frames is the format's this near its at most: 59.94 against 60 is 0.1% (see getPlayFrameRate)
     */
    private static final float MAX_MEASURED_ERROR = 0.002f;

    private boolean mIsFpsCorrectionEnabled;
    private AutoFrameRateListener mListener;

    private AutoFrameRateHelper(Context context) {
        mSyncHelper = new DisplaySyncHelper(context);
    }

    public static AutoFrameRateHelper instance(Context context) {
        if (sInstance == null) {
            sInstance = new AutoFrameRateHelper(context);
        }

        if (context != null) {
            sInstance.setContext(context);
        }

        return sInstance;
    }

    /**
     * Forgets the instance, and with it what was read of the display (its modes, the failed switches) and the settings given: for
     * tests, which share it otherwise
     */
    @VisibleForTesting
    public static void resetInstance() {
        sInstance = null;
        // FIX: the default mode's size read with them (see UhdHelper#setDefaultModeSize): it was left to the next tests
        UhdHelper.resetDefaultModeSize();
    }

    public void apply(Activity activity, FormatItem format) {
        apply(activity, format, false);
    }

    /**
     * Whether apply would switch the display mode for the video
     */
    public boolean isModeSwitchNeeded(FormatItem format) {
        return isModeSwitchNeeded(getTargetMode(format));
    }

    /**
     * Whether apply would switch the display to the mode (see getTargetMode)
     */
    public boolean isModeSwitchNeeded(@Nullable Mode targetMode) {
        return targetMode != null && !targetMode.equals(mSyncHelper.getCurrentMode());
    }

    /**
     * The mode apply would ask for the video, null if none or not known
     */
    @Nullable
    public Mode getTargetMode(FormatItem format) {
        if (format == null || !isSupportedAsRead()) {
            return null;
        }

        return mSyncHelper.getTargetMode(format.getWidth(), correctFrameRate(format));
    }

    /**
     * The mode apply asks for the video depends on its frame rate timed (see getPlayFrameRate): e.g. 59.94 or 60 Hz for 60 fps, not
     * with a display that has one of them only
     */
    public boolean isModeOfMeasuredRate(FormatItem format) {
        if (format == null || !isSupportedAsRead()) {
            return false;
        }

        float exactRate = toExactFrameRate(format.getFrameRate());
        float ntscRate = getCorrectedFrameRate(format.getFrameRate(), true);

        // Of one rate (e.g. 25, or 59 for 59.94)
        if (exactRate == ntscRate) {
            return false;
        }

        Mode exactMode = mSyncHelper.getTargetMode(format.getWidth(), exactRate);
        Mode ntscMode = mSyncHelper.getTargetMode(format.getWidth(), ntscRate);

        return exactMode != null ? !exactMode.equals(ntscMode) : ntscMode != null;
    }

    /**
     * The mode apply would ask for the video if the user skipped no refresh rate (see setSkippedRefreshRates), null if none or not
     * known
     */
    @Nullable
    public Mode getUnskippedTargetMode(FormatItem format) {
        if (format == null || !isSupportedAsRead()) {
            return null;
        }

        return mSyncHelper.getTargetMode(format.getWidth(), correctFrameRate(format), false);
    }

    /**
     * The refresh rates the user skips (see DisplaySyncHelper#setSkippedRefreshRates), in thousandths of Hz. No call to the system.
     */
    public void setSkippedRefreshRates(@Nullable List<Integer> ratesMilli) {
        mSyncHelper.setSkippedRefreshRates(ratesMilli);
    }

    /**
     * The refresh rate of the mode apply would ask for (see getTargetMode), or the one the display is in if none. 0 if not known.
     */
    public float getRefreshRate(@Nullable Mode targetMode) {
        Mode mode = targetMode != null ? targetMode : mSyncHelper.getCurrentMode();

        return mode != null ? mode.getRefreshRate() : 0;
    }

    /**
     * The mode the display is in, null if not known
     */
    @Nullable
    public Mode getCurrentMode() {
        return mSyncHelper.getCurrentMode();
    }

    /**
     * Reads the display's modes again (e.g. after the HDMI link was made again)
     */
    public boolean isSupported() {
        resetStats();
        return mSyncHelper.supportsDisplayModeChangeComplex();
    }

    /**
     * As isSupported last read it, with no call to the system after the first: for the checks made many times a video start, and for
     * apply and the restore, which follow a read (see AutoFrameRateController#updateHintAndBackend)
     */
    public boolean isSupportedAsRead() {
        return mSyncHelper.supportsDisplayModeChangeComplex();
    }

    public boolean isResolutionSwitchEnabled() {
        return mSyncHelper.isResolutionSwitchEnabled();
    }

    public void setResolutionSwitchEnabled(boolean enabled, boolean force) {
        if (force) {
            Mode originalMode = mSyncHelper.getOriginalMode();
            Mode newMode = mSyncHelper.getNewMode();

            if (originalMode != null && newMode != null) {
                if (enabled) {
                    mSyncHelper.setResolutionSwitchEnabled(true);
                    //syncMode(mCurrentFormat.first, mCurrentFormat.second);
                } else {
                    //syncMode(originalMode.getPhysicalWidth(), newMode.getRefreshRate());
                    mSyncHelper.setResolutionSwitchEnabled(false);
                }
            }
        } else {
            mSyncHelper.setResolutionSwitchEnabled(enabled);
        }
    }

    /**
     * How long the switch asked for waits before it starts, in ms (see UhdHelper#getSwitchStartDelayMs)
     */
    public long getSwitchStartDelayMs() {
        return mSyncHelper.getSwitchStartDelayMs();
    }

    /**
     * The display's mode shows the format's frames evenly (see DisplaySyncHelper#MATCH_TOLERANCE), e.g. 30 fps on 60 Hz: false if not
     * known
     */
    public boolean isPlayedEvenly(@Nullable FormatItem format) {
        Mode currentMode = format != null ? mSyncHelper.getCurrentMode() : null;

        return currentMode != null
                && DisplaySyncHelper.getCadenceError(currentMode.getRefreshRate(), correctFrameRate(format)) < DisplaySyncHelper.MATCH_TOLERANCE;
    }

    /**
     * The display's modes, as last read (see isSupported): one string each set of them, null if not read
     */
    @Nullable
    public String getModesSignature() {
        return mSyncHelper.getModesSignature();
    }

    /**
     * Stops waiting for the switch in progress, without a callback (see DisplaySyncHelper#cancelPendingSwitch)
     */
    public void cancelPendingSwitch() {
        mSyncHelper.cancelPendingSwitch();
    }

    /**
     * The display's mode before the app's switches (see saveOriginalState), null if not known
     */
    public Mode getOriginalMode() {
        return mSyncHelper.getOriginalMode();
    }

    public void saveOriginalState(Activity activity) {
        setContext(activity);

        if (activity == null) {
            Log.e(TAG, "Activity in null. exiting...");
            return;
        }

        if (!isSupported()) {
            return;
        }

        mSyncHelper.saveOriginalState();
    }

    public void apply(Activity activity, FormatItem format, boolean force) {
        setContext(activity);

        if (activity == null) {
            Log.e(TAG, "Activity in null. exiting...");
            if (mListener != null) {
                mListener.onModeCancel("no window");
            }
            return;
        }

        if (format == null) {
            Log.e(TAG, "Can't apply mode change: format is null");
            if (mListener != null) {
                mListener.onModeCancel("format unknown");
            }
            return;
        }

        if (!isSupportedAsRead()) {
            Log.e(TAG, "Autoframerate not supported. Exiting...");
            if (mListener != null) {
                mListener.onModeCancel("modes not supported");
            }
            return;
        }

        // FIX: calls were dropped for 5 s after one: a video started within 5 s of the last one's switch (e.g. the next in a playlist)
        // was played in the mode of the last. A call for the mode being switched to already isn't another switch (see
        // DisplaySyncHelper#syncDisplayMode), and one for another mode switches to it instead (see UhdHelper#setPreferredDisplayModeId).
        int width = format.getWidth();
        float frameRate = correctFrameRate(format);

        Log.d(TAG, String.format("Applying mode change... Video fps: %s, width: %s, height: %s", frameRate, width, format.getHeight()));

        // The activity and the support checked above: not again
        mSyncHelper.syncDisplayMode(activity.getWindow(), width, frameRate, force);
    }

    /**
     * @return true if the display is switched back
     */
    public boolean restoreOriginalState(Activity activity) {
        return restoreOriginalState(activity, false);
    }

    private boolean restoreOriginalState(Activity activity, boolean force) {
        if (activity == null) {
            Log.e(TAG, "activity == null");
            return false;
        }

        if (!isSupportedAsRead()) {
            Log.d(TAG, "restoreOriginalState: autoframerate not enabled... exiting...");
            return false;
        }

        Log.d(TAG, "Restoring original mode...");

        boolean result = mSyncHelper.restoreOriginalState(activity.getWindow(), force);

        Log.d(TAG, "Restore mode result: " + result);

        return result;
    }

    /**
     * Whether restoreOriginalState would switch the display back
     */
    public boolean isRestoreNeeded() {
        return isSupportedAsRead() && mSyncHelper.isRestoreNeeded();
    }

    /**
     * FIX: the mode asked for a video stays on the player's window after it. A video opened in that player while it was away (a
     * link, a launcher card) brought the window back with it, and the display switched to the old video's mode before apply
     * switched it to the new one's. Released, the display stays as it is until apply.<br/>
     * FIX: with a mode kept after the player (see ModeSyncManager#keepMode), the display in it, the window asks for that mode: released
     * to none, the player came back asking for none, and the display went to the system's mode and back to the video's, two blank
     * switches.
     *
     * @return true if the window asked for another mode: it's taken back once the window has been laid out
     */
    public boolean releaseMode(Activity activity) {
        if (activity == null) {
            return false;
        }

        Window window = activity.getWindow();
        Mode keptMode = ModeSyncManager.instance().getKeptMode();
        int keptModeId = keptMode != null ? UhdHelper.findListedModeId(activity, keptMode) : 0;
        boolean released = keptModeId != 0 ? UhdHelper.setWindowMode(window, keptModeId) : UhdHelper.clearPreferredDisplayModeId(window);

        // Cancel any pending switch even if window attributes haven't been written yet (e.g. Fire TV interstitial overlay)
        mSyncHelper.cancelPendingSwitch();

        if (!released) {
            return false;
        }

        Log.d(TAG, "Released the display mode of %s", activity.getClass().getSimpleName());

        return true;
    }

    public void setListener(AutoFrameRateListener listener) {
        mListener = listener;
        mSyncHelper.setListener(listener);
    }

    public boolean isFpsCorrectionEnabled() {
        return mIsFpsCorrectionEnabled;
    }

    public void setFpsCorrectionEnabled(boolean enabled) {
        mIsFpsCorrectionEnabled = enabled;
    }

    public void setDoubleRefreshRateEnabled(boolean enabled) {
        mSyncHelper.setDoubleRefreshRateEnabled(enabled);
    }

    public void setSkip24RateEnabled(boolean enabled) {
        mSyncHelper.setSkip24RateEnabled(enabled);
    }

    private void resetStats() {
        mSyncHelper.resetStats();
    }

    /**
     * The format's frame rate, the NTSC one if YouTube tells it cut down (see CUT_RATE_MAPPING), e.g. 59.94 for 59.<br/>
     * FIX: 59 fps got no mode, only 23 fps was taken as 23.976 (see DisplaySyncHelper#toRateKey): the AFR wasn't engaged, and the debug
     * overlay told 59 fps on 60 Hz as judder.
     */
    public static float toExactFrameRate(float frameRate) {
        Float ntscRate = CUT_RATE_MAPPING.get(frameRate);

        return ntscRate != null ? ntscRate : frameRate;
    }

    /**
     * The frame rate the AFR takes the video to play at: the format's (see toExactFrameRate), corrected if the user turned the fps
     * correction on (see PlayerData#isAfrFpsCorrectionEnabled), e.g. 30 to 29.97. Without an instance: for the debug overlay.
     */
    public static float getCorrectedFrameRate(float frameRate, boolean isFpsCorrectionEnabled) {
        frameRate = toExactFrameRate(frameRate);

        if (isFpsCorrectionEnabled && FRAME_RATE_MAPPING.containsKey(frameRate)) {
            return FRAME_RATE_MAPPING.get(frameRate);
        }

        return frameRate;
    }

    /**
     * The frame rate the video plays at: the one timed from its frames if it's the format's (see FrameRateMeter), e.g. 60 or 59.94 for
     * 60, else the format's, corrected if the user turned the fps correction on (see getCorrectedFrameRate). Without an instance: for
     * the debug overlay.<br/>
     * FIX: YouTube tells 59.94 and 60 as 60 alike: the fps correction played a true 60 at 59.94 Hz, without it a 59.94 played at 60 Hz,
     * and either repeated or skipped a frame every 16.7 s.
     */
    public static float getPlayFrameRate(float frameRate, float measuredFrameRate, boolean isFpsCorrectionEnabled) {
        float exactRate = toExactFrameRate(frameRate);

        // Of another rate: of another format, not this one (e.g. 30 for 60)
        if (measuredFrameRate > 0 && Math.abs(measuredFrameRate - exactRate) <= exactRate * MAX_MEASURED_ERROR) {
            return measuredFrameRate;
        }

        return getCorrectedFrameRate(frameRate, isFpsCorrectionEnabled);
    }

    private float correctFrameRate(FormatItem format) {
        return getPlayFrameRate(format.getFrameRate(), format.getMeasuredFrameRate(), mIsFpsCorrectionEnabled);
    }

    ///**
    // * UGOOS mode change fix. DEPRECATED!
    // */
    //private void applyModeChangeFix() {
    //    if (!isSupported()) {
    //        return;
    //    }
    //
    //    mSyncHelper.applyModeChangeFix(mActivity.getWindow());
    //}

    //private void resetState() {
    //    mSyncHelper.resetMode(mActivity.getWindow());
    //}

    private void setContext(Context activity) {
        mSyncHelper.setContext(activity);
    }

    /**
     * The display goes back to the system's mode by itself: the player left, or the mode kept after it let go (see
     * DisplaySyncHelper#onDisplayGoingBack)
     */
    public void onDisplayGoingBack() {
        mSyncHelper.onDisplayGoingBack();
    }
}
