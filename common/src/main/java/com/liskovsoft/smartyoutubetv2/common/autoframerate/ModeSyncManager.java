package com.liskovsoft.smartyoutubetv2.common.autoframerate;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;

public class ModeSyncManager {
    private static ModeSyncManager sInstance;
    private FormatItem mFormatItem;
    private AutoFrameRateHelper mFrameRateHelper;
    private LegacyAutoFrameRateHelper mLegacyFrameRateHelper;

    private ModeSyncManager() {
        // NOP
    }

    public static ModeSyncManager instance() {
        if (sInstance == null) {
            sInstance = new ModeSyncManager();
        }

        return sInstance;
    }

    public void save(FormatItem formatItem) {
        mFormatItem = formatItem;
    }

    public void restore(Activity activity) {
        if (mFrameRateHelper == null && mLegacyFrameRateHelper == null) {
            return;
        }

        new Handler(Looper.myLooper()).postDelayed(() -> applyAfr(activity), 1_000);
    }

    private void applyAfr(Activity activity) {
        if (mFormatItem != null) {
            if (mFrameRateHelper != null) {
                mFrameRateHelper.apply(activity, mFormatItem);
            } else {
                mLegacyFrameRateHelper.apply(activity, mFormatItem);
            }
        } else {
            //mFrameRateHelper.restoreOriginalState(activity);
        }
    }

    public void setAfrHelper(AutoFrameRateHelper frameRateHelper) {
        mFrameRateHelper = frameRateHelper;
        mLegacyFrameRateHelper = null;
    }

    /**
     * The legacy auto frame rate's (see LegacyAutoFrameRateController)
     */
    public void setAfrHelper(LegacyAutoFrameRateHelper frameRateHelper) {
        mLegacyFrameRateHelper = frameRateHelper;
        mFrameRateHelper = null;
    }
}
