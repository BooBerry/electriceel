package com.liskovsoft.smartyoutubetv2.common.autoframerate;

import android.app.Activity;
import android.content.Context;
import android.util.Pair;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.DisplayHolder.Mode;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.LegacyDisplaySyncHelper;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.LegacyDisplaySyncHelper.AutoFrameRateListener;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.LegacyUhdHelper;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;

import java.util.HashMap;

public class LegacyAutoFrameRateHelper {
    private static final String TAG = LegacyAutoFrameRateHelper.class.getSimpleName();
    private static LegacyAutoFrameRateHelper sInstance;
    private static final long THROTTLE_INTERVAL_MS = 5_000;
    private final LegacyDisplaySyncHelper mSyncHelper;
    private long mPrevCall;
    private HashMap<Float, Float> mFrameRateMapping;
    private boolean mIsFpsCorrectionEnabled;
    private AutoFrameRateListener mListener;

    private LegacyAutoFrameRateHelper(Context context) {
        mSyncHelper = new LegacyDisplaySyncHelper(context);

        initFrameRateMapping();
    }

    public static LegacyAutoFrameRateHelper instance(Context context) {
        if (sInstance == null) {
            sInstance = new LegacyAutoFrameRateHelper(context);
        }

        if (context != null) {
            sInstance.setContext(context);
        }

        return sInstance;
    }

    public void apply(Activity activity, FormatItem format) {
        apply(activity, format, false);
    }

    /**
     * Whether apply would switch the display mode for the video
     */
    public boolean isModeSwitchNeeded(FormatItem format) {
        return format != null && isSupported() && System.currentTimeMillis() - mPrevCall >= THROTTLE_INTERVAL_MS
                && mSyncHelper.isModeSwitchNeeded(format.getWidth(), correctFrameRate(format.getFrameRate()));
    }

    public boolean isSupported() {
        resetStats();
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

    private void initFrameRateMapping() {
        mFrameRateMapping = new HashMap<>();
        mFrameRateMapping.put(24f, 23.97f);
        mFrameRateMapping.put(30f, 29.97f);
        mFrameRateMapping.put(60f, 59.94f);
    }

    public void apply(Activity activity, FormatItem format, boolean force) {
        setContext(activity);

        if (activity == null) {
            Log.e(TAG, "Activity in null. exiting...");
            if (mListener != null) {
                mListener.onModeCancel();
            }
            return;
        }

        if (format == null) {
            Log.e(TAG, "Can't apply mode change: format is null");
            if (mListener != null) {
                mListener.onModeCancel();
            }
            return;
        }

        if (!isSupported()) {
            Log.e(TAG, "Autoframerate not supported. Exiting...");
            if (mListener != null) {
                mListener.onModeCancel();
            }
            return;
        }

        if (System.currentTimeMillis() - mPrevCall < THROTTLE_INTERVAL_MS) {
            Log.e(TAG, "Throttling afr calls...");
            if (mListener != null) {
                mListener.onModeCancel();
            }
            return;
        } else {
            mPrevCall = System.currentTimeMillis();
        }

        int width = format.getWidth();
        float frameRate = correctFrameRate(format.getFrameRate());

        Pair<Integer, Float> currentFormat = new Pair<>(width, frameRate);

        Log.d(TAG, String.format("Applying mode change... Video fps: %s, width: %s, height: %s", frameRate, width, format.getHeight()));

        syncMode(activity, width, frameRate, force);
    }

    //private void syncMode(int width, float frameRate) {
    //    syncMode(width, frameRate, false);
    //}

    private void syncMode(Activity activity, int width, float frameRate, boolean force) {
        if (activity == null) {
            Log.e(TAG, "Activity in null. exiting...");
            return;
        }

        if (!isSupported()) {
            Log.e(TAG, "Autoframerate not supported. Exiting...");
            return;
        }

        mSyncHelper.syncDisplayMode(activity.getWindow(), width, frameRate, force);
    }

    public void restoreOriginalState(Activity activity) {
        restoreOriginalState(activity, false);
    }

    private void restoreOriginalState(Activity activity, boolean force) {
        if (activity == null) {
            Log.e(TAG, "activity == null");
            return;
        }

        if (!isSupported()) {
            Log.d(TAG, "restoreOriginalState: autoframerate not enabled... exiting...");
            return;
        }

        Log.d(TAG, "Restoring original mode...");

        boolean result = mSyncHelper.restoreOriginalState(activity.getWindow(), force);

        Log.d(TAG, "Restore mode result: " + result);
    }

    /**
     * FIX: the mode asked for a video stays on the player's window after it. A video opened in that player while it was away (a
     * link, a launcher card) brought the window back with it, and the display switched to the old video's mode before apply
     * switched it to the new one's. Released, the display stays as it is until apply.
     *
     * @return true if the window asked for a mode: it's taken back once the window has been laid out
     */
    public boolean releaseMode(Activity activity) {
        if (activity == null || !LegacyUhdHelper.clearPreferredDisplayModeId(activity.getWindow())) {
            return false;
        }

        Log.d(TAG, "Released the display mode of %s", activity.getClass().getSimpleName());

        // The mode of the video that comes next isn't one switch too many
        mPrevCall = 0;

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

    private float correctFrameRate(float frameRate) {
        if (mIsFpsCorrectionEnabled && mFrameRateMapping.containsKey(frameRate)) {
            return mFrameRateMapping.get(frameRate);
        }

        return frameRate;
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
}
