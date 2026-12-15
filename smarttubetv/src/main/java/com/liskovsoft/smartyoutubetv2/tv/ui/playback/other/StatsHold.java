package com.liskovsoft.smartyoutubetv2.tv.ui.playback.other;

import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.ViewConfiguration;

import androidx.annotation.Nullable;

import com.liskovsoft.sharedutils.helpers.KeyHelpers;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;

/**
 * A button held down with the player's controls hidden (OK or play/pause, see PlayerTweaksData#getHoldStatsKey): after {@link #HOLD_MS}
 * it turns the stats overlay on or off, at once, still held. A tap does what the button does, once let go: it's played again (see
 * Callback#onTap). Let go in between, or held on past the toggle, nothing: no half done pause or controls.
 */
public class StatsHold {
    /**
     * Long, so it isn't done by mistake
     */
    public static final long HOLD_MS = 2_000;

    public interface Callback {
        /**
         * The button chosen (see PlayerTweaksData#getHoldStatsKey)
         */
        int getHoldKey();

        /**
         * The hold is looked at now (see #isAllowed)
         */
        boolean isHoldEnabled(int holdKey);

        /**
         * Held for {@link #HOLD_MS}
         */
        void onHeld();

        /**
         * A tap: its keys again, to the player as if just pressed
         */
        void onTap(KeyEvent down, KeyEvent up);
    }

    private final Callback mCallback;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mOnHeld = this::onHeld;
    @Nullable
    private KeyEvent mDown;
    private boolean mIsDone;

    /**
     * The key is the button chosen: OK's (as a click) or play/pause, as the remote sends it (before the key remapping)
     */
    public static boolean isHoldKey(int holdKey, int keyCode) {
        switch (holdKey) {
            case PlayerTweaksData.HOLD_STATS_OK:
                return KeyHelpers.isConfirmKey(keyCode);
            case PlayerTweaksData.HOLD_STATS_PLAY_PAUSE:
                return keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
            default:
                return false;
        }
    }

    /**
     * Only in the player, during the video: a button chosen, a video in the player, its controls hidden and the player full screen. OK
     * not with its long presses turned off (play/pause is the way round that). Elsewhere, the long presses (menus, a button's options)
     * are as before.
     */
    public static boolean isAllowed(int holdKey, boolean isOkLongPressDisabled, boolean hasVideo, boolean isControlsShown, boolean isPip) {
        if (holdKey == PlayerTweaksData.HOLD_STATS_OFF || holdKey == PlayerTweaksData.HOLD_STATS_OK && isOkLongPressDisabled) {
            return false;
        }

        return hasVideo && !isControlsShown && !isPip;
    }

    public StatsHold(Callback callback) {
        mCallback = callback;
    }

    /**
     * @return true if consumed: a press of the button held or tapped, its repeats and its release
     */
    public boolean onKeyEvent(KeyEvent event) {
        boolean isHeldKey = mDown != null && mDown.getKeyCode() == event.getKeyCode();

        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (event.getRepeatCount() > 0) {
                return isHeldKey;
            }

            int holdKey = mCallback.getHoldKey();

            if (!isHoldKey(holdKey, event.getKeyCode())) {
                return false;
            }

            // A new press: one whose release went elsewhere is over
            cancel();

            if (!mCallback.isHoldEnabled(holdKey)) {
                return false;
            }

            // FIX: a copy: Android reuses the event it dispatched, and the tap is played from it later
            mDown = new KeyEvent(event);
            mHandler.postDelayed(mOnHeld, HOLD_MS);
            return true;
        }

        if (event.getAction() == KeyEvent.ACTION_UP && isHeldKey) {
            KeyEvent down = mDown;
            // FIX: not a canceled one (e.g. the focus moved): the press is dropped, its toggle too
            boolean isTap = !mIsDone && !event.isCanceled()
                    && event.getEventTime() - down.getDownTime() < ViewConfiguration.getLongPressTimeout();
            cancel();

            if (isTap) {
                mCallback.onTap(down, event);
            }

            return true;
        }

        return false;
    }

    /**
     * Nothing held anymore (e.g. the player left the screen): no toggle, no tap
     */
    public void cancel() {
        mHandler.removeCallbacks(mOnHeld);
        mDown = null;
        mIsDone = false;
    }

    private void onHeld() {
        if (mDown == null || mIsDone) {
            return;
        }

        mIsDone = true;

        // FIX: looked at again: the video ended, the controls came up or the player went into PiP within the hold
        if (mCallback.isHoldEnabled(mCallback.getHoldKey())) {
            mCallback.onHeld();
        }
    }
}
