package com.liskovsoft.smartyoutubetv2.common.autoframerate;

import android.app.Activity;

import androidx.annotation.Nullable;

import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.DisplayHolder.Mode;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.UhdHelper;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

public class ModeSyncManager {
    private static ModeSyncManager sInstance;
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

    /**
     * FIX: a new player's window asks for the kept mode till the AFR asks for the video's (see AutoFrameRateController#applyAfr): it
     * covers the other screens, and asking for none it took the display back to the default mode first, a switch more each video
     */
    public void startPlayer(Activity player) {
        if (player == null || mKeptMode == null || player.getWindow().getAttributes().preferredDisplayModeId != 0) {
            return;
        }

        applyMode(player, mKeptMode);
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
        // FIX: the display goes back from the kept mode now (e.g. the option turned off in the settings, or another account's): a player
        // opened meanwhile saved the kept mode as the original, the guard on it timed from the player left, maybe long ago (see
        // DisplaySyncHelper#saveOriginalState)
        AutoFrameRateHelper.instance(null).onDisplayGoingBack();
    }

    /**
     * Lets go of the kept mode if it's below the lowest rate kept, or of a refresh rate the user skips (see isKeptRate)
     */
    public void clearKeptModeIfNotKept(int minRateHz, @Nullable List<Integer> skippedRatesMilli) {
        if (mKeptMode != null && !isKeptRate(mKeptMode.getRefreshRate(), minRateHz, skippedRatesMilli)) {
            clearKeptMode();
        }
    }

    /**
     * The refresh rate is the lowest kept or above (see PlayerData#getAfrKeepModeMinRate): the NTSC rate of a minimum counts as it
     * (e.g. 59.94 Hz for 60 Hz, 47.952 Hz for 48 Hz). Kept at any rate with no minimum.
     *
     * @param minRateHz 0 for any
     */
    public static boolean isKeptRate(float refreshRate, int minRateHz) {
        return minRateHz <= 0 || refreshRate >= minRateHz * 1000f / 1001f - UhdHelper.RATE_TOLERANCE;
    }

    /**
     * The refresh rate is kept (see isKeptRate), and isn't one the user skips (see PlayerData#getAfrSkipRefreshRates): a mode at it
     * isn't kept, as the display isn't switched to it for a video either
     *
     * @param skippedRatesMilli in thousandths of Hz
     */
    public static boolean isKeptRate(float refreshRate, int minRateHz, @Nullable List<Integer> skippedRatesMilli) {
        return isKeptRate(refreshRate, minRateHz) && !UhdHelper.isListedRate(refreshRate, skippedRatesMilli);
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
