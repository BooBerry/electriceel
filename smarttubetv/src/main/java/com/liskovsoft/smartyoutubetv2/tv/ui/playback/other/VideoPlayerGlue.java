package com.liskovsoft.smartyoutubetv2.tv.ui.playback.other;

import android.content.Context;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.view.KeyEvent;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.core.content.ContextCompat;
import androidx.leanback.media.PlaybackGlueHost;
import androidx.leanback.media.PlaybackTransportControlGlue;
import androidx.leanback.media.PlayerAdapter;
import androidx.leanback.widget.Action;
import androidx.leanback.widget.ArrayObjectAdapter;
import androidx.leanback.widget.ObjectAdapter;
import androidx.leanback.widget.PlaybackControlsRow;
import androidx.leanback.widget.PlaybackControlsRow.MultiAction;
import androidx.leanback.widget.PlaybackRowPresenter;
import com.bumptech.glide.Glide;
import com.bumptech.glide.request.target.SimpleTarget;
import com.bumptech.glide.request.transition.Transition;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.misc.PlayerKeyTranslator;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerButtons;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerClockData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerUI;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.mod.leanback.playerglue.tweaks.MaxControlsVideoPlayerGlue;
import com.liskovsoft.smartyoutubetv2.tv.ui.mod.leanback.playerglue.tweaks.PlaybackTransportRowPresenter;
import com.liskovsoft.smartyoutubetv2.tv.ui.mod.leanback.widget.OnActionLongClickedListener;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.AFRAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.ActionHelpers;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.AudioAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.AudioOnlyAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.ChannelAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.ChatAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.ClocksAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.ClosedCaptioningAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.ContentBlockAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.FlipAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.HighQualityAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.HypeAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.NextFrameAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.RotateAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.ScreenDimmingAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.SeekIntervalAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.ShareAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.SoundOffAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.StreamTypeAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.VideoInfoAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.PipAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.PlaybackQueueAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.PlaylistAddAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.PlaybackModeAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.SearchAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.SubscribeAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.TwoStateAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.ThumbsDownAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.ThumbsUpAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.TimestampsAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.VideoLinksAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.VideoSpeedAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.VideoStatsAction;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions.VideoZoomAction;
import com.liskovsoft.smartyoutubetv2.tv.util.ChannelAvatars;
import com.liskovsoft.smartyoutubetv2.tv.util.ViewUtil;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Manages customizing the actions in the {@link PlaybackControlsRow}. Adds and manages the
 * following actions to the primary and secondary controls:
 *
 * <ul>
 *   <li>{@link androidx.leanback.widget.PlaybackControlsRow.RepeatAction}
 *   <li>{@link androidx.leanback.widget.PlaybackControlsRow.ThumbsDownAction}
 *   <li>{@link androidx.leanback.widget.PlaybackControlsRow.ThumbsUpAction}
 *   <li>{@link androidx.leanback.widget.PlaybackControlsRow.SkipPreviousAction}
 *   <li>{@link androidx.leanback.widget.PlaybackControlsRow.SkipNextAction}
 *   <li>{@link androidx.leanback.widget.PlaybackControlsRow.FastForwardAction}
 *   <li>{@link androidx.leanback.widget.PlaybackControlsRow.RewindAction}
 * </ul>
 *
 * Note that the superclass, {@link PlaybackTransportControlGlue}, manages the playback controls
 * row.
 */
public class VideoPlayerGlue extends MaxControlsVideoPlayerGlue<PlayerAdapter> implements OnActionLongClickedListener {
    private static final long TEN_SECONDS = TimeUnit.SECONDS.toMillis(10);
    private static final String TAG = VideoPlayerGlue.class.getSimpleName();
    private final PlaybackControlsRow.SkipPreviousAction mSkipPreviousAction;
    private final PlaybackControlsRow.SkipNextAction mSkipNextAction;
    private final PlaybackControlsRow.FastForwardAction mFastForwardAction;
    private final PlaybackControlsRow.RewindAction mRewindAction;
    private final Map<Integer, Action> mActions = new HashMap<>();
    private final OnActionClickedListener mActionListener;
    private final PlayerTweaksData mPlayerTweaksData;
    private final GeneralData mGeneralData;
    private int mPreviousAction = KeyEvent.ACTION_UP;
    // A load started for an earlier video doesn't replace the avatar of the next one
    private int mChannelIconRequest;

    public VideoPlayerGlue(
            Context context,
            PlayerAdapter playerAdapter,
            OnActionClickedListener actionListener) {
        super(context, playerAdapter);

        mPlayerTweaksData = PlayerTweaksData.instance(getContext());
        mGeneralData = GeneralData.instance(getContext());

        mActionListener = actionListener;

        mSkipPreviousAction = new PlaybackControlsRow.SkipPreviousAction(context);
        mSkipNextAction = new PlaybackControlsRow.SkipNextAction(context);
        mFastForwardAction = new PlaybackControlsRow.FastForwardAction(context);
        mRewindAction = new PlaybackControlsRow.RewindAction(context);

        ThumbsUpAction thumbsUpAction = new ThumbsUpAction(context);
        ThumbsDownAction thumbsDownAction = new ThumbsDownAction(context);
        thumbsUpAction.setBoundAction(thumbsDownAction);
        thumbsDownAction.setBoundAction(thumbsUpAction);
        putAction(thumbsUpAction);
        putAction(thumbsDownAction);

        putAction(new HighQualityAction(context));
        putAction(new PlaybackModeAction(context));
        putAction(new ChannelAction(context));
        putAction(new ClosedCaptioningAction(context));
        putAction(new PlaylistAddAction(context));
        putAction(new SubscribeAction(context));
        putAction(new VideoInfoAction(context));
        putAction(new VideoSpeedAction(context));
        putAction(new VideoStatsAction(context));
        putAction(new SearchAction(context));
        putAction(new PipAction(context));
        putAction(new AFRAction(context));
        putAction(new ScreenDimmingAction(context));
        putAction(new ChatAction(context));
        putAction(new PlaybackQueueAction(context));
        putAction(new ContentBlockAction(context));
        putAction(new ShareAction(context));
        putAction(new SeekIntervalAction(context));
        putAction(new VideoZoomAction(context));
        putAction(new RotateAction(context));
        putAction(new FlipAction(context));
        putAction(new SoundOffAction(context));
        putAction(new AudioOnlyAction(context));
        putAction(new StreamTypeAction(context));
        putAction(new AudioAction(context));
        putAction(new HypeAction(context));
        putAction(new NextFrameAction(context));
        putAction(new TimestampsAction(context));
        putAction(new VideoLinksAction(context));
        putAction(new ClocksAction(context));
    }

    @Override
    protected void onCreatePrimaryActions(ArrayObjectAdapter adapter) {
        List<Action> actions = getShownActions(PlayerButtons.PLAYER_CLASSIC, PlayerButtons.CLASSIC_TOP_ROW);

        // Order matters, super.onCreatePrimaryActions() will create the play / pause action.
        // Will display as follows:
        // play/pause, previous, rewind, fast forward, next
        //   > /||      |<        <<        >>         >|
        if (mPlayerTweaksData.isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_PLAY_PAUSE)) {
            super.onCreatePrimaryActions(adapter);
        }

        // While the row is in its default order, next frame stays where it always was: between play/pause and previous
        Action nextFrame = mActions.get(R.id.action_next_frame);
        if (!mPlayerTweaksData.isPlayerButtonsRowReordered(PlayerButtons.PLAYER_CLASSIC, PlayerButtons.CLASSIC_TOP_ROW)
                && actions.remove(nextFrame)) {
            adapter.add(nextFrame);
        }

        if (mPlayerTweaksData.isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_PREVIOUS)) {
            adapter.add(mSkipPreviousAction);
        }
        //adapter.add(mRewindAction);
        //adapter.add(mFastForwardAction);
        if (mPlayerTweaksData.isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_NEXT)) {
            adapter.add(mSkipNextAction);
        }

        // The others of the row, in their order
        adapter.addAll(adapter.size(), actions);
    }

    @Override
    protected void onCreateSecondaryActions(ArrayObjectAdapter adapter) {
        // Does nothing
        super.onCreateSecondaryActions(adapter);

        // MAX: 7 items. But with custom modification it supports more.
        // Origin: {@link androidx.leanback.widget.ControlBarPresenter#MAX_CONTROLS}
        // Custom mod: {@link com.liskovsoft.smartyoutubetv2.tv.ui.mod.leanback.playerglue.ControlBarPresenter#MAX_CONTROLS}

        adapter.addAll(adapter.size(), getShownActions(PlayerButtons.PLAYER_CLASSIC, PlayerButtons.CLASSIC_BOTTOM_ROW));
    }

    /**
     * The buttons of the player that are on, in its order (Player buttons, see PlayerTweaksData#getPlayerButtonsOrder)
     *
     * @param player {@link PlayerButtons#PLAYER_CLASSIC} or {@link PlayerButtons#PLAYER_MODERN}
     */
    protected List<Action> getShownActions(int player) {
        return getShownActions(player, PlayerButtons.getButtons(player));
    }

    /**
     * The buttons of a row of the player that are on, in its order
     *
     * @param row e.g. {@link PlayerButtons#CLASSIC_TOP_ROW}
     */
    protected List<Action> getShownActions(int player, int row) {
        return getShownActions(player, PlayerButtons.getRows(player).get(row).buttons);
    }

    private List<Action> getShownActions(int player, List<Long> buttons) {
        List<Action> result = new ArrayList<>();

        for (Long button : mPlayerTweaksData.getPlayerButtonsOrder(player)) {
            if (!buttons.contains(button) || !isButtonShown(button)) {
                continue;
            }

            Action action = mActions.get(PlayerButtons.getActionId(button));

            if (action != null) {
                result.add(action);
            }
        }

        return result;
    }

    /**
     * The adapter of the controls row a button of the player is in (see onCreatePrimaryActions, onCreateSecondaryActions)
     */
    @Nullable
    protected ArrayObjectAdapter getActionsAdapter(long button) {
        PlaybackControlsRow controlsRow = getControlsRow();

        if (controlsRow == null) {
            return null;
        }

        ObjectAdapter adapter = isClassicTopRow(button) ? controlsRow.getPrimaryActionsAdapter() : controlsRow.getSecondaryActionsAdapter();

        return adapter instanceof ArrayObjectAdapter ? (ArrayObjectAdapter) adapter : null;
    }

    /**
     * The buttons that are on in the adapter a button of the player is in, in its order (see getActionsAdapter)
     */
    protected List<Action> getShownActionsWith(long button) {
        return getShownActions(PlayerButtons.PLAYER_CLASSIC,
                isClassicTopRow(button) ? PlayerButtons.CLASSIC_TOP_ROW : PlayerButtons.CLASSIC_BOTTOM_ROW);
    }

    private static boolean isClassicTopRow(long button) {
        return PlayerButtons.getRows(PlayerButtons.PLAYER_CLASSIC).get(PlayerButtons.CLASSIC_TOP_ROW).buttons.contains(button);
    }

    private boolean isButtonShown(long button) {
        // The clocks only while there's a corner clock to hide
        return (mPlayerTweaksData.isPlayerButtonEnabled(button) || isVideoOffButton(button))
                && (button != PlayerTweaksData.PLAYER_BUTTON_CLOCKS || hasCornerClocks(getContext()));
    }

    /**
     * Audio only while the video is off, set up or not: else nothing in the player said so, a black picture for every video, and the
     * video came on again only from the video formats of the HQ menu (D0NKKXXQ)
     */
    private boolean isVideoOffButton(long button) {
        return button == PlayerTweaksData.PLAYER_BUTTON_AUDIO_ONLY && PlayerData.instance(getContext()).isVideoOff();
    }

    @VisibleForTesting
    static boolean hasCornerClocks(Context context) {
        PlayerData playerData = PlayerData.instance(context);
        // FIX (fork): the date alone too
        return playerData.isGlobalClockEnabled() || playerData.isGlobalEndingTimeEnabled() || PlayerClockData.instance(context).isDateEnabled();
    }

    @Override
    protected PlaybackRowPresenter onCreateRowPresenter() {
        PlaybackRowPresenter rowPresenter = super.onCreateRowPresenter();

        ((PlaybackTransportRowPresenter) rowPresenter).setOnActionLongClickedListener(this);

        return rowPresenter;
    }

    @Override
    public void onActionClicked(Action action) {
        if (!dispatchAction(action)) {
            // Super class handles play/pause and delegates to abstract methods next()/previous().
            super.onActionClicked(action);
        }
    }

    @Override
    public boolean onActionLongClicked(Action action) {
        return dispatchLongClickAction(action);
    }

    @Override
    public void play() {
        super.play();
    }

    @Override
    public void pause() {
        super.pause();
    }

    @Override
    public void next() {
        mActionListener.onNext();
    }

    @Override
    public void previous() {
        mActionListener.onPrevious();
    }

    public void togglePlayback() {
        if (isPlaying()) {
            pause();
        } else {
            play();
        }
    }

    /** Skips backwards 10 seconds. */
    public void rewind() {
        long newPosition = getCurrentPosition() - TEN_SECONDS;
        newPosition = (newPosition < 0) ? 0 : newPosition;
        getPlayerAdapter().seekTo(newPosition);
    }

    /** Skips forward 10 seconds. */
    public void fastForward() {
        if (getDuration() > -1) {
            long newPosition = getCurrentPosition() + TEN_SECONDS;
            newPosition = Math.min(newPosition, getDuration());
            getPlayerAdapter().seekTo(newPosition);
        }
    }

    public int getButtonState(int buttonId) {
        return getActionIndex(mActions.get(buttonId));
    }

    public void setButtonState(int buttonId, int buttonState) {
        if (buttonId == R.id.action_audio_only) {
            maybeAddVideoOffButton();
        }

        setActionIndex(mActions.get(buttonId), buttonState);
    }

    /**
     * FIX: Audio only turned on after the row was made (e.g. by the background playback Only audio, see
     * PlayerUIController#onBackgroundPlayback): its button, shown while the video is off whether it's set up or not (see
     * isVideoOffButton), wasn't in the row, and no button of the player turned the video on again. Put in its place in the row, and kept
     * there once the video is on again, as in a row made with the video off: the button pressed doesn't go from under the focus.
     */
    private void maybeAddVideoOffButton() {
        long button = PlayerTweaksData.PLAYER_BUTTON_AUDIO_ONLY;
        Action action = mActions.get(R.id.action_audio_only);
        ArrayObjectAdapter adapter = getActionsAdapter(button);

        if (action == null || adapter == null || adapter.indexOf(action) != -1 || !isButtonShown(button)) {
            return;
        }

        // Before the first button after it in the order that's in the row, else at the end
        List<Action> shown = getShownActionsWith(button);
        int position = adapter.size();

        for (int i = shown.indexOf(action) + 1; i < shown.size(); i++) {
            int index = adapter.indexOf(shown.get(i));

            if (index != -1) {
                position = index;
                break;
            }
        }

        adapter.add(position, action);
    }

    /**
     * A collaboration's first two channels as a group, of the size of one avatar (see ChannelAvatars)
     */
    public void setChannelIcons(List<String> iconUrls) {
        ChannelAction channelAction = (ChannelAction) mActions.get(R.id.action_channel);

        if (channelAction == null) {
            return;
        }

        int request = ++mChannelIconRequest;

        if (iconUrls == null || iconUrls.isEmpty()) {
            channelAction.setIcon(ContextCompat.getDrawable(getContext(), R.drawable.action_channel));
            invalidateUi(channelAction);
            return;
        }

        Drawable originIcon = channelAction.getIcon();

        if (iconUrls.size() > 1) {
            ChannelAvatars.loadGroup(getContext(), iconUrls, Math.min(originIcon.getIntrinsicWidth(), originIcon.getIntrinsicHeight()), avatar -> {
                if (avatar != null && request == mChannelIconRequest) {
                    setChannelIcon(channelAction, avatar);
                }
            });
            return;
        }

        Glide.with(getContext())
                .load(iconUrls.get(0))
                .apply(ViewUtil.glideOptions())
                .circleCrop() // resize image
                .into(new SimpleTarget<Drawable>(originIcon.getIntrinsicWidth(), originIcon.getIntrinsicHeight()) {
                    @Override
                    public void onResourceReady(@NonNull Drawable resource, @Nullable Transition<? super Drawable> transition) {
                        if (request == mChannelIconRequest) {
                            setChannelIcon(channelAction, resource);
                        }
                    }
                });
    }

    private void setChannelIcon(ChannelAction channelAction, Drawable avatar) {
        channelAction.setIcon(avatar);
        channelAction.setPadding(3);
        invalidateUi(channelAction);
    }

    public void setNextTitle(CharSequence title) {
        mSkipNextAction.setLabel1(title != null ? title : getContext().getString(R.string.lb_playback_controls_skip_next));
        invalidateUi(mSkipNextAction);
    }

    @Override
    public void setVideo(Video video) {
        super.setVideo(video);

        // The comment count on the label of the comments button (shown on focus with the button tooltips)
        ChatAction chatAction = (ChatAction) mActions.get(R.id.action_chat);

        if (chatAction != null && chatAction.setCount(video != null ? video.commentCount : null)) {
            invalidateUi(chatAction);
        }
    }

    @Override
    public boolean onKey(View v, int keyCode, KeyEvent event) {
        // Holding the key steps frame after frame (slow motion), so its repeats aren't dropped like other keys'
        if (PlayerKeyTranslator.isNextFrameKey(keyCode) && event.getRepeatCount() > 0) {
            return event.getAction() == KeyEvent.ACTION_DOWN && mActionListener.onKeyDown(keyCode);
        }

        if (!isSingleKeyDown(event.getAction())) {
            return false;
        }

        boolean handled = mActionListener.onKeyDown(keyCode);

        if (!handled) {
            Action action = findAction(keyCode);

            handled = dispatchAction(action);
        }

        // Ignore result to give a chance to handle this event in
        // com.liskovsoft.smartyoutubetv2.tv.ui.mod.leanback.playerglue.maxcontrols.PlaybackTransportRowPresenter.ViewHolder
        return handled || super.onKey(v, keyCode, event);
    }

    /**
     * Fixing sticky key press? <br/>
     * Notify key down only when there are paired action available.
     */
    private boolean isSingleKeyDown(int action) {
        boolean result = action == KeyEvent.ACTION_DOWN && mPreviousAction == KeyEvent.ACTION_UP;
        mPreviousAction = action;
        return result;
    }

    private boolean dispatchAction(Action action) {
        if (action == null) {
            return false;
        }

        if (checkShortActionDisabled(action)) {
            return true;
        }

        boolean handled = false;

        // Primary actions are handled manually.
        if (action == mRewindAction) {
            rewind();
            handled = true;
        } else if (action == mFastForwardAction) {
            fastForward();
            handled = true;
        } else if (mActions.containsKey((int) action.getId())) {
            mActionListener.onAction((int) action.getId(), getActionIndex(action));
            handled = true;
        }

        if (handled) {
            invalidateUi(action);

            if (action instanceof TwoStateAction) {
                invalidateUi(((TwoStateAction) action).getBoundAction());
            }
        }

        return handled;
    }

    private boolean dispatchLongClickAction(Action action) {
        if (action == null) {
            return false;
        }

        if (checkLongActionDisabled(action)) {
            return false;
        }

        boolean handled = false;

        if (mActions.containsKey((int) action.getId())) {
            mActionListener.onLongAction((int) action.getId(), getActionIndex(action));
            handled = true;
        }

        return handled;
    }

    private void incrementActionIndex(Action action) {
        if (action instanceof PlaybackControlsRow.MultiAction) {
            PlaybackControlsRow.MultiAction multiAction = (PlaybackControlsRow.MultiAction) action;
            multiAction.nextIndex();
        }
    }

    /**
     * Properly handle ui changes of multi-action buttons
     */
    private void invalidateUi(Action action) {
        if (action != null) {
            // Notify adapter of action changes to handle primary actions, such as, play/pause.
            notifyActionChanged(
                    action,
                    (ArrayObjectAdapter) getControlsRow().getPrimaryActionsAdapter());

            // Notify adapter of action changes to handle secondary actions, such as, thumbs up/down and repeat.
            notifyActionChanged(
                    action,
                    (ArrayObjectAdapter) getControlsRow().getSecondaryActionsAdapter());
        }
    }

    private void notifyActionChanged(
            Action action, ArrayObjectAdapter adapter) {
        if (adapter != null) {
            int index = adapter.indexOf(action);
            if (index >= 0) {
                adapter.notifyArrayItemRangeChanged(index, 1);
            }
        }
    }

    private void removePrimaryAction(Action action) {
        ArrayObjectAdapter adapter = (ArrayObjectAdapter) getControlsRow().getPrimaryActionsAdapter();
        if (adapter != null) {
            adapter.remove(action);
        }
    }

    private void removeSecondaryAction(Action action) {
        ArrayObjectAdapter adapter = (ArrayObjectAdapter) getControlsRow().getSecondaryActionsAdapter();
        if (adapter != null) {
            adapter.remove(action);
        }
    }

    private void addPrimaryAction(Action action, int position) {
        ArrayObjectAdapter adapter = (ArrayObjectAdapter) getControlsRow().getPrimaryActionsAdapter();
        addAction(action, position, adapter);
    }

    private void addSecondaryAction(Action action, int position) {
        ArrayObjectAdapter adapter = (ArrayObjectAdapter) getControlsRow().getSecondaryActionsAdapter();
        addAction(action, position, adapter);
    }

    private void addAction(Action action, int position, ArrayObjectAdapter adapter) {
        if (adapter != null) {
            int index = adapter.indexOf(action);
            if (index == -1) {
                int size = adapter.size();
                adapter.add(Math.min(position, size), action);
            }
        }
    }

    private Action findAction(int keyCode) {
        Action action = null;
        PlaybackControlsRow controlsRow = getControlsRow();

        if (controlsRow != null) {
            final ObjectAdapter primaryActionsAdapter = controlsRow.getPrimaryActionsAdapter();
            action = controlsRow.getActionForKeyCode(primaryActionsAdapter, keyCode);

            if (action == null) {
                action = controlsRow.getActionForKeyCode(controlsRow.getSecondaryActionsAdapter(),
                        keyCode);
            }
        }

        return action;
    }

    private void putAction(Action action) {
        mActions.put((int) action.getId(), action);
    }

    private int getActionIndex(Action action) {
        if (action instanceof PlaybackControlsRow.MultiAction) {
            PlaybackControlsRow.MultiAction multiAction = (PlaybackControlsRow.MultiAction) action;
            return multiAction.getIndex();
        }

        return 0;
    }

    private void setActionIndex(Action action, int actionIndex) {
        if (actionIndex == -1) { // button disabled
            disableAction(action);
        } else if (action instanceof MultiAction) {
            ((MultiAction) action).setIndex(actionIndex);
            invalidateUi(action);

            // TwoStateAction.setIndex(ON) turns its bound action OFF (like/dislike), so redraw that one too.
            // Without it a key remap (e.g. Channel Up/Down -> Like/Dislike) leaves both buttons drawn as on.
            if (action instanceof TwoStateAction) {
                invalidateUi(((TwoStateAction) action).getBoundAction());
            }
        }
    }

    private void disableAction(Action action) {
        Drawable icon = action.getIcon();
        action.setIcon(ActionHelpers.createDrawable(getContext(), (BitmapDrawable) icon, ActionHelpers.getIconGrayedOutColor(getContext())));
        invalidateUi(action);
    }

    /**
     * Long press actions usually more important than short ones. So, try to use it first in case long click is disabled.
     */
    private boolean checkShortActionDisabled(Action action) {
        if (!mGeneralData.isOkButtonLongPressDisabled() && mPlayerTweaksData.isButtonLongClickEnabled()) {
            return false;
        }

        return (action == mActions.get(R.id.lb_control_closed_captioning) || action == mActions.get(R.id.action_video_speed)) &&
                dispatchLongClickAction(action); // replace short with long
    }

    private boolean checkLongActionDisabled(Action action) {
        if (!mGeneralData.isOkButtonLongPressDisabled() && mPlayerTweaksData.isButtonLongClickEnabled()) {
            return false;
        }

        return action.getId() == R.id.action_chat;
    }

    @Override
    protected void onAttachedToHost(PlaybackGlueHost host) {
        super.onAttachedToHost(host);

        Log.d(TAG, "On attached to host");
    }

    @Override
    public void onTopEdgeFocused() {
        mActionListener.onTopEdgeFocused();
    }

    @Override
    public void onSeekUiChanged() {
        mActionListener.onSeekUiChanged();
    }

    @Override
    public void onLiveClicked() {
        mActionListener.onLive();
    }

    /** Listens for when skip to next and previous actions have been dispatched. */
    public interface OnActionClickedListener {
        /** Skip to the previous item in the queue. */
        void onPrevious();

        /** Skip to the next item in the queue. */
        void onNext();

        /**
         * The live indicator clicked: to the live position of a live stream (#135)
         */
        void onLive();

        void onPlay();

        void onPause();

        void onAction(int actionId, int actionIndex);

        void onLongAction(int actionId, int actionIndex);

        void onTopEdgeFocused();

        boolean onKeyDown(int keyCode);

        /**
         * The seek bar and its preview alone came or went, or a seek with them ended (see MaxControlsVideoPlayerGlue#isSeekUiShown)
         */
        default void onSeekUiChanged() {
        }
    }
}
