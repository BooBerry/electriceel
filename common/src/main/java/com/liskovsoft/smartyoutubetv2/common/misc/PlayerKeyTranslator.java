package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;
import android.view.KeyEvent;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.HQDialogController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.SleepTimerController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerUI;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import java.util.Arrays;
import java.util.Map;

public class PlayerKeyTranslator extends GlobalKeyTranslator {
    private final GeneralData mGeneralData;
    private final Context mContext;
    private final KeyAction likeAction = new KeyAction(R.string.action_like,
            () -> pressRatingButton(R.id.action_thumbs_up, R.string.action_liked, R.string.action_like_unset));
    private final KeyAction dislikeAction = new KeyAction(R.string.action_dislike,
            () -> pressRatingButton(R.id.action_thumbs_down, R.string.action_disliked, R.string.action_dislike_unset));
    private final KeyAction speedUpAction = new KeyAction(R.string.key_action_speed_up, () -> speedUp(true));
    private final KeyAction speedDownAction = new KeyAction(R.string.key_action_speed_down, () -> speedUp(false));
    private final KeyAction volumeUpAction = new KeyAction(R.string.key_action_volume_up, () -> volumeUp(true));
    private final KeyAction volumeDownAction = new KeyAction(R.string.key_action_volume_down, () -> volumeUp(false));
    private final KeyAction formatUpAction = new KeyAction(R.string.key_action_format_up, () -> stepVideoFormat(true));
    private final KeyAction formatDownAction = new KeyAction(R.string.key_action_format_down, () -> stepVideoFormat(false));
    private final KeyAction speedToggleAction = new KeyAction(R.string.player_toggle_speed, () -> {
        PlaybackPresenter playbackPresenter = getPlaybackPresenter();
        if (playbackPresenter != null && playbackPresenter.getView() != null) {
            float currentSpeed = playbackPresenter.getView().getSpeed();
            playbackPresenter.onButtonClicked(R.id.action_video_speed, currentSpeed != 1.0f ? PlayerUI.BUTTON_ON : PlayerUI.BUTTON_OFF);
        }
    });

    public PlayerKeyTranslator(Context context) {
        super(context);
        mContext = context;
        mGeneralData = GeneralData.instance(context);
    }

    @Override
    protected void initKeyMapping() {
        super.initKeyMapping();

        Map<Integer, Integer> globalKeyMapping = getKeyMapping();

        // Reset global mapping to default
        globalKeyMapping.remove(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
        globalKeyMapping.remove(KeyEvent.KEYCODE_MEDIA_REWIND);
        globalKeyMapping.remove(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD);

        if (mGeneralData.getFastForwardRewindAction() == GeneralData.ACTION_NEXT_PREVIOUS) {
            globalKeyMapping.put(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_NEXT);
            globalKeyMapping.put(KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_PREVIOUS);
        }

        if (mGeneralData.getNextPreviousAction() == GeneralData.ACTION_FAST_FORWARD_REWIND) {
            globalKeyMapping.put(KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD);
            globalKeyMapping.put(KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_REWIND);
        }

        if (mGeneralData.getPageUpDownAction() == GeneralData.ACTION_NEXT_PREVIOUS) {
            globalKeyMapping.put(KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_MEDIA_NEXT);
            globalKeyMapping.put(KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS);
        }

        if (mGeneralData.getChannelUpDownAction() == GeneralData.ACTION_NEXT_PREVIOUS) {
            globalKeyMapping.put(KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_MEDIA_NEXT);
            globalKeyMapping.put(KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS);
        }
        
        if (!PlaybackPresenter.instance(mContext).isInPipMode() && mGeneralData.isRemapPlayToOKEnabled()) {
            globalKeyMapping.put(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_DPAD_CENTER);
        } else {
            globalKeyMapping.remove(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
        }

        globalKeyMapping.put(KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_0); // reset position of the video (if enabled number key handling in the settings)

        // Toggle playback on PLAY/PAUSE. NOTE: cause troubles with IoT handlers!!!
        //globalKeyMapping.put(KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
        //globalKeyMapping.put(KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
    }

    @Override
    protected void initActionMapping() {
        super.initActionMapping();

        Map<Integer, KeyAction> actionMapping = getActionMapping();

        if (mGeneralData.isRemapSToSpeedToggleEnabled()) { // New mapping check
            actionMapping.put(KeyEvent.KEYCODE_S, speedToggleAction);
        }

        if (mGeneralData.getPageUpDownAction() == GeneralData.ACTION_LIKE_DISLIKE) {
            actionMapping.put(KeyEvent.KEYCODE_PAGE_UP, likeAction);
            actionMapping.put(KeyEvent.KEYCODE_PAGE_DOWN, dislikeAction);
        } else if (mGeneralData.getPageUpDownAction() == GeneralData.ACTION_SPEED_UP_DOWN) {
            actionMapping.put(KeyEvent.KEYCODE_PAGE_UP, speedUpAction);
            actionMapping.put(KeyEvent.KEYCODE_PAGE_DOWN, speedDownAction);
        } else if (mGeneralData.getPageUpDownAction() == GeneralData.ACTION_SPEED_DOWN_UP) {
            actionMapping.put(KeyEvent.KEYCODE_PAGE_UP, speedDownAction);
            actionMapping.put(KeyEvent.KEYCODE_PAGE_DOWN, speedUpAction);
        }

        if (mGeneralData.getChannelUpDownAction() == GeneralData.ACTION_LIKE_DISLIKE) {
            actionMapping.put(KeyEvent.KEYCODE_CHANNEL_UP, likeAction);
            actionMapping.put(KeyEvent.KEYCODE_CHANNEL_DOWN, dislikeAction);
        } else if (mGeneralData.getChannelUpDownAction() == GeneralData.ACTION_SPEED_UP_DOWN) {
            actionMapping.put(KeyEvent.KEYCODE_CHANNEL_UP, speedUpAction);
            actionMapping.put(KeyEvent.KEYCODE_CHANNEL_DOWN, speedDownAction);
        } else if (mGeneralData.getChannelUpDownAction() == GeneralData.ACTION_VOLUME_UP_DOWN) {
            actionMapping.put(KeyEvent.KEYCODE_CHANNEL_UP, volumeUpAction);
            actionMapping.put(KeyEvent.KEYCODE_CHANNEL_DOWN, volumeDownAction);
        } else if (mGeneralData.getChannelUpDownAction() == GeneralData.ACTION_SPEED_TOGGLE) {
            actionMapping.put(KeyEvent.KEYCODE_CHANNEL_UP, speedToggleAction);
            actionMapping.put(KeyEvent.KEYCODE_CHANNEL_DOWN, speedToggleAction);
        } else if (mGeneralData.getChannelUpDownAction() == GeneralData.ACTION_FORMAT_UP_DOWN) {
            actionMapping.put(KeyEvent.KEYCODE_CHANNEL_UP, formatUpAction);
            actionMapping.put(KeyEvent.KEYCODE_CHANNEL_DOWN, formatDownAction);
        }

        if (mGeneralData.getFastForwardRewindAction() == GeneralData.ACTION_SPEED_TOGGLE) {
            actionMapping.put(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, speedToggleAction);
            actionMapping.put(KeyEvent.KEYCODE_MEDIA_REWIND, speedToggleAction);
        } else if (mGeneralData.getFastForwardRewindAction() == GeneralData.ACTION_SPEED_UP_DOWN) {
            actionMapping.put(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, speedUpAction);
            actionMapping.put(KeyEvent.KEYCODE_MEDIA_REWIND, speedDownAction);
        }

        if (mGeneralData.getNextPreviousAction() == GeneralData.ACTION_SPEED_UP_DOWN) {
            actionMapping.put(KeyEvent.KEYCODE_MEDIA_NEXT, speedUpAction);
            actionMapping.put(KeyEvent.KEYCODE_MEDIA_PREVIOUS, speedDownAction);
        }

        if (mGeneralData.getDpadUpDownAction() == GeneralData.ACTION_SPEED_UP_DOWN) {
            actionMapping.put(KeyEvent.KEYCODE_DPAD_UP, speedUpAction);
            actionMapping.put(KeyEvent.KEYCODE_DPAD_DOWN, speedDownAction);
        } else if (mGeneralData.getDpadUpDownAction() == GeneralData.ACTION_VOLUME_UP_DOWN) {
            actionMapping.put(KeyEvent.KEYCODE_DPAD_UP, volumeUpAction);
            actionMapping.put(KeyEvent.KEYCODE_DPAD_DOWN, volumeDownAction);
        }

        if (mGeneralData.isRemapNumbersToSpeedEnabled()) {
            actionMapping.put(KeyEvent.KEYCODE_3, speedUpAction);
            actionMapping.put(KeyEvent.KEYCODE_1, speedDownAction);
        }

        if (mGeneralData.isRemapDpadLeftToVolumeEnabled()) {
            actionMapping.put(KeyEvent.KEYCODE_DPAD_LEFT, volumeDownAction);
            actionMapping.put(KeyEvent.KEYCODE_DPAD_RIGHT, volumeUpAction);
        }
    }

    private void speedUp(boolean up) {
        PlayerTweaksData data = PlayerTweaksData.instance(mContext);
        float[] speedSteps = data.isLongSpeedListEnabled() ? Utils.SPEED_LIST_LONG :
                data.isExtraLongSpeedListEnabled() ? Utils.SPEED_LIST_EXTRA_LONG : Utils.SPEED_LIST_SHORT;

        PlaybackPresenter playbackPresenter = getPlaybackPresenter();

        if (playbackPresenter != null && playbackPresenter.getView() != null) {
            float currentSpeed = playbackPresenter.getView().getSpeed();
            int currentIndex = Arrays.binarySearch(speedSteps, currentSpeed);

            if (currentIndex < 0) {
                currentIndex = Arrays.binarySearch(speedSteps, 1.0f);
            }

            int newIndex = up ? currentIndex + 1 : currentIndex - 1;

            float speed = newIndex >= 0 && newIndex < speedSteps.length ? speedSteps[newIndex] : speedSteps[currentIndex];

            PlayerData.instance(mContext).setSpeed(speed);
            playbackPresenter.getView().setSpeed(speed);
            MessageHelpers.showMessage(mContext, String.format("%sx", speed));
        }
    }

    /**
     * The video's format a resolution up or down, in the codec that plays (see HQDialogController#stepVideoFormat). Nothing without
     * the player.
     */
    private void stepVideoFormat(boolean up) {
        HQDialogController controller = getPlaybackPresenter().getController(HQDialogController.class);

        if (controller != null) {
            controller.stepVideoFormat(up);
        }
    }

    /**
     * FIX (fork): a remapped key doesn't come to the player (see SleepTimerController#onKeyDown)
     */
    @Override
    protected void onActionKey() {
        PlaybackPresenter playbackPresenter = getPlaybackPresenter();
        SleepTimerController sleepTimer = playbackPresenter != null ? playbackPresenter.getController(SleepTimerController.class) : null;

        if (sleepTimer != null) {
            sleepTimer.cancelFade();
        }
    }

    private void volumeUp(boolean up) {
        PlaybackPresenter playbackPresenter = getPlaybackPresenter();

        if (playbackPresenter != null && playbackPresenter.getView() != null) {
            Utils.volumeUp(mContext, playbackPresenter.getView(), up);
        }
    }

    /**
     * Presses the like or dislike button and tells what it did. Only when the button changed: else nothing was sent, and the
     * player's own message of why (e.g. signed out, or the video not loaded yet) stays on the screen.
     */
    private void pressRatingButton(int buttonId, int setResId, int unsetResId) {
        PlaybackPresenter playbackPresenter = getPlaybackPresenter();

        if (playbackPresenter == null || playbackPresenter.getView() == null) {
            return;
        }

        int currentState = playbackPresenter.getView().getButtonState(buttonId);
        playbackPresenter.onButtonClicked(buttonId, currentState);

        if (playbackPresenter.getView() == null) {
            return;
        }

        int newState = playbackPresenter.getView().getButtonState(buttonId);

        if (newState != currentState) {
            MessageHelpers.showMessage(getContext(), newState == PlayerUI.BUTTON_ON ? setResId : unsetResId);
        }
    }

    private PlaybackPresenter getPlaybackPresenter() {
        return PlaybackPresenter.instance(mContext);
    }

    /**
     * Keys that pause and show the next frame: the media step key, and '.' like on youtube.com.<br/>
     * Handled by the player itself rather than mapped here, so '.' still types in dialogs.
     */
    public static boolean isNextFrameKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_MEDIA_STEP_FORWARD || keyCode == KeyEvent.KEYCODE_PERIOD;
    }

    private Context getContext() {
        return mContext;
    }
}