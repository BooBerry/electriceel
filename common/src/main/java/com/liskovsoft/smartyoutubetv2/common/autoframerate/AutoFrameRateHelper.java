package com.liskovsoft.smartyoutubetv2.common.autoframerate;

import android.app.Activity;
import android.content.Context;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.DisplayHolder.Mode;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.DisplaySyncHelper;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.DisplaySyncHelper.AutoFrameRateListener;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.UhdHelper;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;

import java.util.HashMap;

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

        return mSyncHelper.getTargetMode(format.getWidth(), correctFrameRate(format.getFrameRate()));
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
        float frameRate = correctFrameRate(format.getFrameRate());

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
     * switched it to the new one's. Released, the display stays as it is until apply.
     *
     * @return true if the window asked for a mode: it's taken back once the window has been laid out
     */
    public boolean releaseMode(Activity activity) {
        if (activity == null) {
            return false;
        }

        boolean released = UhdHelper.clearPreferredDisplayModeId(activity.getWindow());

        // The mode of the video that comes next is asked for again, even if it was being switched to. Even with the window's mode not
        // written yet (e.g. Fire TV's interstitial overlay still shown).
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

    private float correctFrameRate(float frameRate) {
        return getCorrectedFrameRate(frameRate, mIsFpsCorrectionEnabled);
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
     * The player left: the display goes back to the system's mode by itself (see DisplaySyncHelper#onPlayerLeft)
     */
    public void onPlayerLeft() {
        mSyncHelper.onPlayerLeft();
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

        return currentMode != null && DisplaySyncHelper.getCadenceError(currentMode.getRefreshRate(),
                correctFrameRate(format.getFrameRate())) < DisplaySyncHelper.MATCH_TOLERANCE;
    }

    /**
     * The display's modes, as last read (see isSupported): one string each set of them, null if not read
     */
    @Nullable
    public String getModesSignature() {
        return mSyncHelper.getModesSignature();
    }
}
