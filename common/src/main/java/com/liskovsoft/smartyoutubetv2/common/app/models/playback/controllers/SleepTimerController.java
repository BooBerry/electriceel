package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import android.os.SystemClock;

import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.BasePlayerController;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlaybackRules;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import java.lang.ref.WeakReference;

/**
 * FIX (fork): pauses the playback once, after some minutes or at the end of the video, whatever keys are pressed till then (the other
 * sleep timer counts from the last key press, see VideoStateController#checkSleepTimer). The volume fades out before it. A key pressed
 * while it fades turns it off: the user is awake. Not saved.
 */
public class SleepTimerController extends BasePlayerController {
    public static final int OFF = 0;
    public static final int END_OF_VIDEO = -1;
    /**
     * Minutes
     */
    public static final int[] OPTIONS = {OFF, 15, 30, 60, 90, END_OF_VIDEO};
    static final long FADE_MS = 30_000;
    private static final long FADE_STEP_MS = 500;
    private static final long POSITION_CHECK_MS = 1_000;
    /**
     * The delays don't count the device's sleep: the time left is looked at again
     */
    private static final long MAX_DELAY_MS = 60_000;
    /**
     * Later than that the device slept meanwhile: what's played now isn't what the timer was set for
     */
    private static final long MAX_LATE_MS = 2 * 60_000;
    private final Runnable mTick = this::tick;
    private int mOption = OFF;
    private long mEndMs;
    /**
     * 1 for the full volume
     */
    private float mFade = 1;
    /**
     * The player's before the fade
     */
    private float mVolume;
    /**
     * The fade mVolume was set at (see #changeVolume)
     */
    private float mVolumeFade = 1;
    /**
     * The one faded: its volume is back once a card's preview plays instead
     */
    private WeakReference<PlaybackView> mFadedPlayer = new WeakReference<>(null);
    /**
     * The title says so till a key is pressed
     */
    private boolean mIsFired;

    public int getOption() {
        return mOption;
    }

    /**
     * @param option minutes from now, END_OF_VIDEO or OFF
     */
    public void setOption(int option) {
        Utils.removeCallbacks(mTick);
        setFade(1);
        mIsFired = false;
        mOption = option;
        mEndMs = SystemClock.elapsedRealtime() + option * 60_000L;

        if (option != OFF) {
            tick();
        }
    }

    boolean isEndOfVideo() {
        return mOption == END_OF_VIDEO;
    }

    /**
     * The video ended and was stopped for it (see VideoLoaderController#applyPlaybackMode)
     */
    void onVideoStopped() {
        onStopped(getContext().getString(R.string.sleep_timer_end_of_video));
    }

    /**
     * The volume set now, as the fade has it
     */
    float fade(float volume) {
        if (mFade == 1 || isEmbedPlayer()) {
            return volume;
        }

        volume = Math.min(volume, 1);

        // The phone's (see #changeVolume), set again by a reload: it fades on
        if (volume != mVolume) {
            mVolume = volume;
            mVolumeFade = 1;
        }

        mFadedPlayer = new WeakReference<>(getPlayer());

        return getFadedVolume();
    }

    /**
     * Another video: the phone's volume was the one before's. The same one set again fades as any, not on from the phone's.
     */
    void forgetVolume() {
        mVolumeFade = 1;
    }

    /**
     * The volume set, without the fade
     */
    float getUnfadedVolume() {
        return mFade == 1 || isEmbedPlayer() ? getPlayer().getVolume() : mVolume;
    }

    /**
     * The phone changes the player's volume (the device's own isn't faded). While it fades, a lower one fades on from there, and it's the
     * one after it: a mute stays one. A louder one turns the timer off, as a key does.
     *
     * @param isStep up or down, not to a volume
     */
    void changeVolume(Runnable change, boolean isStep) {
        PlaybackView player = getPlayer();

        if (mFade == 1 || isEmbedPlayer() || player == null) {
            change.run();
            return;
        }

        float before = player.getVolume();
        change.run();
        float volume = player.getVolume();

        if (volume < before) {
            mVolume = volume;
            mVolumeFade = mFade;
        } else if (volume > before) {
            // A step up from the full volume, not from the faded one
            mVolume = isStep ? Math.min(mVolume + volume - before, Math.min(PlaybackRules.instance(getContext()).getVolumeLimit(), 1)) : volume;
            cancelFade();
        }
    }

    /**
     * A key was pressed
     *
     * @return false when it doesn't fade
     */
    public boolean cancelFade() {
        if (mFade == 1) {
            return false;
        }

        setOption(OFF);
        MessageHelpers.showMessage(getContext(), R.string.sleep_timer_canceled);

        return true;
    }

    private void tick() {
        if (mOption == OFF) {
            return;
        }

        long leftMs = getLeftMs();

        if (mOption != END_OF_VIDEO && leftMs <= 0) {
            onTimeOut(leftMs);
            return;
        }

        // Not paused either (see onTimeOut)
        setFade(leftMs < FADE_MS && !isEmbedPlayer() ? Math.max(leftMs, 0) / (float) FADE_MS : 1);

        Utils.postDelayed(mTick, mFade < 1 ? FADE_STEP_MS : mOption == END_OF_VIDEO ? POSITION_CHECK_MS
                : Math.min(Math.max(leftMs - FADE_MS, FADE_STEP_MS), MAX_DELAY_MS));
    }

    private long getLeftMs() {
        if (mOption != END_OF_VIDEO) {
            return mEndMs - SystemClock.elapsedRealtime();
        }

        PlaybackView player = getPlayer();
        Video video = getVideo();

        // The end of a live stream isn't known
        if (player == null || isEmbedPlayer() || video == null || video.isLive || !player.containsMedia() || player.getDurationMs() <= 0) {
            return Long.MAX_VALUE;
        }

        float speed = player.getSpeed() > 0 ? player.getSpeed() : 1;

        return (long) ((player.getDurationMs() - player.getPositionMs()) / speed);
    }

    private void onTimeOut(long leftMs) {
        PlaybackView player = getPlayer();
        int minutes = mOption;

        // Paused already, or a card's preview: nothing to stop
        if (leftMs < -MAX_LATE_MS || player == null || isEmbedPlayer() || !player.getPlayWhenReady()) {
            setOption(OFF);
            return;
        }

        player.setPlayWhenReady(false);
        onStopped(getContext().getResources().getQuantityString(R.plurals.minutes, minutes, String.valueOf(minutes)));
    }

    private void onStopped(String reason) {
        PlaybackView player = getPlayer();
        setOption(OFF); // paused first: the volume is back unheard

        if (player == null) {
            return;
        }

        mIsFired = true;
        player.setTitle(getContext().getString(R.string.player_sleep_timer) + " (" + reason + ")");
        player.showOverlay(true);

        VideoStateController stateController = getController(VideoStateController.class);

        if (stateController != null) {
            stateController.allowSleep(true);
        }
    }

    private void setFade(float fade) {
        if (fade == mFade) {
            return;
        }

        PlaybackView player = getPlayer();

        // Not the settings' volume: it may have been changed for this video only (the volume keys)
        if (mFade == 1 && player != null) {
            mVolume = player.getVolume();
            mVolumeFade = 1;
        }

        mFade = fade;

        if (fade < 1) {
            mFadedPlayer = new WeakReference<>(player);
        } else {
            player = mFadedPlayer.get();
        }

        if (player != null) {
            player.setVolume(fade < 1 ? getFadedVolume() : mVolume);
        }
    }

    /**
     * Squared: evenly to the ear
     */
    private float getFadedVolume() {
        float fade = Math.min(mFade / mVolumeFade, 1); // sought back: not louder than set

        return mVolume * fade * fade;
    }

    @Override
    public boolean onKeyDown(int keyCode) {
        if (!cancelFade() && mIsFired) {
            mIsFired = false;

            if (getPlayer() != null) {
                getPlayer().setVideo(getVideo()); // its title
            }
        }

        return false;
    }

    @Override
    public void onNewVideo(Video item) {
        mIsFired = false;
    }

    /**
     * The player is closed: no end of the video to wait for
     */
    @Override
    public void onFinish() {
        if (mOption == END_OF_VIDEO) {
            setOption(OFF);
        }
    }
}
