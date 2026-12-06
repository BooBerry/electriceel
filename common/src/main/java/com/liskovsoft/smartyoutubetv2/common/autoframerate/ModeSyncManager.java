package com.liskovsoft.smartyoutubetv2.common.autoframerate;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.DisplayHolder.Mode;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.UhdHelper;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

public class ModeSyncManager {
    private static ModeSyncManager sInstance;
    private FormatItem mFormatItem;
    private AutoFrameRateHelper mFrameRateHelper;
    private LegacyAutoFrameRateHelper mLegacyFrameRateHelper;
    /**
     * The app's screens other than the player (see register)
     */
    private final List<WeakReference<Activity>> mActivities = new ArrayList<>();
    /**
     * The video's mode the app's other screens ask for after the player, as the user chose (see PlayerData#isAfrKeepModeEnabled)
     */
    private Mode mKeptMode;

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
        // Not the legacy's
        clearKeptMode();
    }

    /**
     * A screen of the app other than the player's: it asks for the kept mode, if any (see keepMode). Not the player's: its mode is the
     * AFR's own.
     */
    public void register(Activity activity) {
        if (activity == null) {
            return;
        }

        removeActivity(activity);
        mActivities.add(new WeakReference<>(activity));

        if (mKeptMode != null) {
            applyMode(activity, mKeptMode);
        }
    }

    public void unregister(Activity activity) {
        removeActivity(activity);
    }

    /**
     * The app's other screens ask for the mode too: the display stays in it after the player, with no switch back and no black screen.
     * Based on afr-keep-mode by Dewi Jones.
     */
    public void keepMode(@Nullable Mode mode) {
        if (mode == null) {
            clearKeptMode();
            return;
        }

        mKeptMode = mode;
        applyToAll(mode);
    }

    /**
     * The app's other screens ask for no mode again: the display's own
     */
    public void clearKeptMode() {
        if (mKeptMode == null) {
            return;
        }

        mKeptMode = null;
        applyToAll(null);
    }

    public boolean isKeepingMode() {
        return mKeptMode != null;
    }

    @Nullable
    public Mode getKeptMode() {
        return mKeptMode;
    }

    private void applyToAll(@Nullable Mode mode) {
        for (Activity activity : getActivities()) {
            applyMode(activity, mode);
        }
    }

    private void applyMode(Activity activity, @Nullable Mode mode) {
        // The mode's id now: ids may be given again (e.g. the HDMI link made again). Not listed any more: none.
        int modeId = mode != null ? UhdHelper.findListedModeId(activity, mode) : 0;
        UhdHelper.setWindowMode(activity.getWindow(), modeId);
    }

    private List<Activity> getActivities() {
        List<Activity> result = new ArrayList<>();
        Iterator<WeakReference<Activity>> iterator = mActivities.iterator();

        while (iterator.hasNext()) {
            Activity activity = iterator.next().get();

            if (activity == null || activity.isDestroyed()) {
                iterator.remove();
            } else {
                result.add(activity);
            }
        }

        return result;
    }

    private void removeActivity(Activity activity) {
        Iterator<WeakReference<Activity>> iterator = mActivities.iterator();

        while (iterator.hasNext()) {
            Activity item = iterator.next().get();

            if (item == null || item == activity) {
                iterator.remove();
            }
        }
    }
}
