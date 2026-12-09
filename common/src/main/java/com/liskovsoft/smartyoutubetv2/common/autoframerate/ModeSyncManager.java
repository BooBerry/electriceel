package com.liskovsoft.smartyoutubetv2.common.autoframerate;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;

public class ModeSyncManager {
    private static ModeSyncManager sInstance;
    private FormatItem mFormatItem;
    private AutoFrameRateHelper mFrameRateHelper;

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
        // FIX: nothing to apply (only ever saved null, see AutoFrameRateController#restoreAfr): the activity was held by a runnable posted
        // a second at each resume of every screen, for nothing
        if (mFrameRateHelper == null || mFormatItem == null) {
            return;
        }

        new Handler(Looper.myLooper()).postDelayed(() -> applyAfr(activity), 1_000);
    }

    private void applyAfr(Activity activity) {
        if (mFormatItem != null) {
            mFrameRateHelper.apply(activity, mFormatItem);
        } else {
            //mFrameRateHelper.restoreOriginalState(activity);
        }
    }

    public void setAfrHelper(AutoFrameRateHelper frameRateHelper) {
        mFrameRateHelper = frameRateHelper;
    }
}
