package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import com.liskovsoft.mediaserviceinterfaces.MediaItemService;
import com.liskovsoft.mediaserviceinterfaces.ServiceManager;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata;
import com.liskovsoft.mediaserviceinterfaces.data.SponsorSegment;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.BasePlayerController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerUI;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.SeekBarSegment;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.SponsorBlockSettingsPresenter;
import com.liskovsoft.smartyoutubetv2.common.prefs.SponsorBlockData;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;
import io.reactivex.Observable;
import io.reactivex.disposables.Disposable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

public class SponsorBlockController extends BasePlayerController {
    private static final String TAG = SponsorBlockController.class.getSimpleName();
    private static final long POLL_INTERVAL_MS = 1_000;
    private static final int CONTENT_BLOCK_ID = 144;
    /**
     * A segment that ends this near the video's end runs to it (see #getSkipToEndStartMs)
     */
    private static final long SKIP_TO_END_SLACK_MS = 2_000;
    /**
     * A skip goes on through the next segment when it begins this soon after the skip's end (see #findMatchedSegments)
     */
    private static final long CHAIN_GAP_MS = 3_000;
    /**
     * How long the button that undoes a skip shows (see #undoableSkip)
     */
    private static final long UNDO_SHOWN_MS = 5_000;
    private MediaItemService mMediaItemService;
    private List<SponsorSegment> mActiveSegments;
    private long mLastSkipPosMs;
    private boolean mSkipExclude;
    private String mToggledVideoId;
    private boolean mIsToggledVideoEnabled;
    private Disposable mSegmentsAction;
    private Observable<List<SponsorSegment>> mCachedSegmentsAction;
    private String mVideoId;
    /**
     * The segments of the last skip the undo button can take back, and the video they're of (see #undoableSkip). Null for none.
     */
    private List<SponsorSegment> mUndoSegments;
    private String mUndoVideoId;
    /**
     * Of the video playing, the segments a skip of was undone: they play, not skipped again, its reloads too (see #undoSkip)
     */
    private final List<String> mUndoneSegments = new ArrayList<>();

    public static class SegmentAction {
        public String segmentCategory;
        public int actionType;

        public static SegmentAction from(String spec) {
            if (spec == null) {
                return null;
            }

            String[] split = spec.split(",");

            if (split.length != 2) {
                return null;
            }

            String name = Helpers.parseStr(split[0]);
            int action = Helpers.parseInt(split[1]);

            return from(name, action);
        }

        public static SegmentAction from(String name, int action) {
            SegmentAction blockedSegment = new SegmentAction();
            blockedSegment.segmentCategory = name;
            blockedSegment.actionType = action;

            return blockedSegment;
        }

        @NonNull
        @Override
        public String toString() {
            return String.format("%s,%s", segmentCategory, actionType);
        }
    }

    @Override
    public void onInit() {
        ServiceManager service = YouTubeServiceManager.instance();
        mMediaItemService = service.getMediaItemService();
    }

    @Override
    public void onNewVideo(Video item) {
        mSkipExclude = false;
        // The toggle lasts until a different video is played. Reloads of the same video keep it.
        if (item == null || !Helpers.equals(mToggledVideoId, item.videoId)) {
            mToggledVideoId = null;
        }
        // An undo is of the video before. The skips undone stay undone for the reloads of the same video.
        if (mUndoSegments != null) {
            mUndoSegments = null;
            closeTransparentDialog();
        }
        if (item == null || !Helpers.equals(mVideoId, item.videoId)) {
            mUndoneSegments.clear();
        }
        if (getPlayer() != null) {
            getPlayer().setSeekBarSegments(null); // reset colors
        }
    }

    @Override
    public void onVideoLoaded(Video item) {
        disposeActions();

        if (getPlayer() == null) {
            return;
        }

        boolean enabled = isSponsorBlockEnabled(item, item != null ? item.channelId : null);
        getPlayer().setButtonState(R.id.action_content_block, enabled ? PlayerUI.BUTTON_ON : PlayerUI.BUTTON_OFF);

        if (enabled) {
            updateSponsorSegmentsAndWatch(item);
        }
    }

    @Override
    public void onMetadata(MediaItemMetadata metadata) {
        // Disable sponsor for the live streams.
        // Fix when using remote control.
        // Got channel id. Check the exclusions.
        if (!isSponsorBlockEnabled(getVideo(), metadata.getChannelId())) {
            if (getPlayer() != null) {
                getPlayer().setButtonState(R.id.action_content_block, PlayerUI.BUTTON_OFF);
            }
            disposeActions();
        }
    }

    @Override
    public void onEngineReleased() {
        disposeActions();
    }

    @Override
    public void onButtonClicked(int buttonId, int buttonState) {
        if (getPlayer() == null) {
            return;
        }

        if (buttonId == R.id.action_content_block) {
            Video video = getVideo();

            // Toggle for the current video only
            if (video != null && video.videoId != null) {
                mToggledVideoId = video.videoId;
                mIsToggledVideoEnabled = buttonState != PlayerUI.BUTTON_ON;
            }

            onVideoLoaded(video);
        }
    }

    @Override
    public void onButtonLongClicked(int buttonId, int buttonState) {
        if (buttonId == R.id.action_content_block) {
            SponsorBlockSettingsPresenter.instance(getContext()).show(() -> {
                if (getPlayer() != null) {
                    onVideoLoaded(getVideo());
                }
            });
        }
    }

    private boolean checkVideo(Video video) {
        //return video != null && !video.isLive && !video.isUpcoming;
        return video != null;
    }

    /**
     * The per-video toggle wins over the channel exclusion, which wins over the global switch
     */
    private boolean isSponsorBlockEnabled(Video video, String channelId) {
        if (!checkVideo(video)) {
            return false;
        }

        if (mToggledVideoId != null && mToggledVideoId.equals(video.videoId)) {
            return mIsToggledVideoEnabled;
        }

        return getSponsorBlockData().isSponsorBlockEnabled() && !isChannelExcluded(channelId);
    }

    private void updateSponsorSegmentsAndWatch(Video item) {
        if (item == null || item.videoId == null || item.isLive || getSponsorBlockData().getEnabledCategories().isEmpty()) {
            mActiveSegments = null;
            mCachedSegmentsAction = null;
            return;
        }

        if (!Helpers.equals(mVideoId, item.videoId) || mCachedSegmentsAction == null) {
            // NOTE: SponsorBlock (when happened java.net.SocketTimeoutException) could block whole application with Schedulers.io()
            // Because Schedulers.io() reuses blocked threads in RxJava 2: https://github.com/ReactiveX/RxJava/issues/6542
            mCachedSegmentsAction = mMediaItemService.getSponsorSegmentsObserve(item.videoId, getSponsorBlockData().getEnabledCategories())
                    .cache();
            mVideoId = item.videoId;
        }

        mSegmentsAction = mCachedSegmentsAction
                .flatMap(this::startSponsorWatcher)
                .subscribe(
                        this::skipSegment,
                        error -> Log.d(TAG, "It's ok. Nothing to block in this video. Error msg: %s", error.getMessage())
                );
    }

    private Observable<Long> startSponsorWatcher(List<SponsorSegment> segments) {
        if (getPlayer() == null || segments == null || segments.isEmpty()) {
            mActiveSegments = null;
            return Observable.empty();
        }

        mActiveSegments = new ArrayList<>(segments);
        removeUndoneSegments(mActiveSegments);

        if (getSponsorBlockData().isColorMarkersEnabled()) {
            getPlayer().setSeekBarSegments(toSeekBarSegments(segments));
        }
        if (getSponsorBlockData().isActionsEnabled()) {
            // A skip to the end may end the video sooner: when the next one's formats are fetched (see #getSkipToEndStartMs). Once the
            // watch below runs.
            Utils.post(this::onSkipsChanged);
            // Warn. Try to not access player object here.
            // Or you'll get "Player is accessed on the wrong thread" error.
            return RxHelper.interval(POLL_INTERVAL_MS, TimeUnit.MILLISECONDS);
        } else {
            return Observable.empty();
        }
    }

    /**
     * Where a skip the app makes by itself (SKIP_ONLY, SKIP_WITH_TOAST) that runs to the video's end begins: the video ends there for what
     * plays next (see VideoLoaderController#prefetchNextIfNeeded). -1 for none, and when the segments aren't watched.
     */
    public long getSkipToEndStartMs() {
        List<SponsorSegment> segments = mActiveSegments;
        Video video = getVideo();

        if (segments == null || getPlayer() == null || video == null || !Helpers.equals(mVideoId, video.videoId)
                || !RxHelper.isAnyActionRunning(mSegmentsAction)) {
            return -1;
        }

        long durationMs = getPlayer().getDurationMs();

        if (durationMs <= 0) {
            return -1;
        }

        List<SponsorSegment> all = new ArrayList<>(segments);
        SponsorSegment first = null;

        for (SponsorSegment segment : all) {
            if (isAutoSkip(segment) && segment.getEndMs() >= durationMs - SKIP_TO_END_SLACK_MS
                    && (first == null || segment.getStartMs() < first.getStartMs())) {
                first = segment;
            }
        }

        // The segments a skip goes on from into it, one after another (see #findMatchedSegments): the skip begins at the first of them.
        // On the emulator, XkELKJA4qpA's self-promo at 14:24.9 went on into its outro at 14:40.9, 2.4 s after it, in one skip to the end.
        for (boolean isChained = first != null; isChained; ) {
            isChained = false;

            for (SponsorSegment segment : all) {
                if (isAutoSkip(segment) && segment.getStartMs() < first.getStartMs()
                        && isPositionInsideSegment(segment.getEndMs() + CHAIN_GAP_MS, first)) {
                    first = segment;
                    isChained = true;
                    break;
                }
            }
        }

        return first != null ? first.getStartMs() : -1;
    }

    /**
     * The app skips the segment by itself (SKIP_ONLY, SKIP_WITH_TOAST, SKIP_WITH_UNDO)
     */
    private boolean isAutoSkip(SponsorSegment segment) {
        return isSkipAction(getSponsorBlockData().getAction(segment.getCategory()));
    }

    private static boolean isSkipAction(int action) {
        return action == SponsorBlockData.ACTION_SKIP_ONLY || action == SponsorBlockData.ACTION_SKIP_WITH_TOAST
                || action == SponsorBlockData.ACTION_SKIP_WITH_UNDO;
    }

    private void onSkipsChanged() {
        VideoLoaderController loader = getController(VideoLoaderController.class);

        if (loader != null) {
            loader.onVideoEndChanged();
        }
    }

    private void disposeActions() {
        RxHelper.disposeActions(mSegmentsAction);

        // Note, removes all segments at once
        //getPlayer().setSeekBarSegments(null); // reset colors

        // Reset previously found segment (fix no dialog popup)
        mLastSkipPosMs = 0;
    }

    private void skipSegment(long interval) {
        if (mActiveSegments == null || mActiveSegments.isEmpty() || getVideo() == null || !Helpers.equals(mVideoId, getVideo().videoId)) {
            disposeActions();
            return;
        }

        // Fix looping messages at the end of the video (playback mode: pause at the end of the video)
        if (!getPlayer().isPlaying()) {
            return;
        }

        long positionMs = getPlayer().getPositionMs();

        List<SponsorSegment> foundSegments = findMatchedSegments(positionMs, mActiveSegments);

        applyActions(foundSegments);

        // Skip each segment only once
        if (foundSegments != null && getSponsorBlockData().isDontSkipSegmentAgainEnabled()) {
            mActiveSegments.removeAll(foundSegments);
        }
    }

    private boolean isPositionInsideSegment(long positionMs, SponsorSegment segment) {
        // NOTE: in case of using Player.setSeekParameters (inaccurate seeking) increase sponsor segment window
        // int seekShift = 1_000;
        // return positionMs >= (segment.getStartMs() - seekShift) && positionMs <= (segment.getEndMs() + seekShift);

        long windowSizeMs = (long) (2_000 * getPlayer().getSpeed());
        return positionMs >= segment.getStartMs() && positionMs <= Math.min(segment.getStartMs() + windowSizeMs, segment.getEndMs());
    }

    private void simpleSkip(long skipPosMs) {
        if (mLastSkipPosMs == skipPosMs) {
            return;
        }

        setPositionMs(skipPosMs);
        closeTransparentDialog();
    }

    private void messageSkip(long skipPosMs, String category) {
        if (mLastSkipPosMs == skipPosMs) {
            return;
        }

        MessageHelpers.showMessage(getContext(),
                String.format("%s: %s", getContext().getString(R.string.content_block_provider), getContext().getString(R.string.msg_skipping_segment, category)));
        setPositionMs(skipPosMs);
        closeTransparentDialog();
    }

    private void confirmSkip(long skipPosMs, String category) {
        if (mLastSkipPosMs == skipPosMs) {
            return;
        }

        AppDialogPresenter dialogPresenter = AppDialogPresenter.instance(getContext());

        if (dialogPresenter.isDialogShown() || getPlayer().isSuggestionsShown()) {
            // Another dialog is opened. Don't distract a user.
            return;
        }

        getPlayer().showControls(false);

        OptionItem acceptOption = UiOptionItem.from(
                getContext().getString(R.string.confirm_segment_skip, category),
                option -> {
                    // return to previous dialog or close if no other dialogs in stack
                    dialogPresenter.goBack();
                    setPositionMs(skipPosMs);
                }
        );

        dialogPresenter.appendSingleButton(acceptOption);
        dialogPresenter.setCloseTimeoutMs((long) ((skipPosMs - getPlayer().getPositionMs()) * getPlayer().getSpeed()));

        dialogPresenter.enableTransparent(true);
        dialogPresenter.enableOverlay(true);
        dialogPresenter.enableExpandable(false);
        dialogPresenter.setId(CONTENT_BLOCK_ID);
        dialogPresenter.showDialog(getContext().getString(R.string.content_block_provider));
    }

    /**
     * Skips, then a button goes back to where the skip began (the start of its first segment) for a few seconds: the segments play then,
     * not skipped again. A skip to the end has none: the next video comes (see #getSkipToEndStartMs), it says what was skipped instead.
     * Not over another dialog or the suggestions, as the confirmation (see #confirmSkip): the skip alone then.
     */
    private void undoableSkip(List<SponsorSegment> segments, long skipPosMs, String category) {
        if (mLastSkipPosMs == skipPosMs) {
            return;
        }

        if (skipPosMs >= getPlayer().getDurationMs() - SKIP_TO_END_SLACK_MS) {
            messageSkip(skipPosMs, category);
            return;
        }

        AppDialogPresenter dialogPresenter = AppDialogPresenter.instance(getContext());

        setPositionMs(skipPosMs);

        if ((dialogPresenter.isDialogShown() && dialogPresenter.getId() != CONTENT_BLOCK_ID) || getPlayer().isSuggestionsShown()) {
            // Another dialog is opened. Don't distract a user.
            mUndoSegments = null;
            return;
        }

        // In place of one still shown (e.g. the undo of a skip just before): shown again, its contents and timeout replaced
        mUndoSegments = new ArrayList<>(segments);
        mUndoVideoId = mVideoId;

        getPlayer().showControls(false);

        OptionItem undoOption = UiOptionItem.from(
                getContext().getString(R.string.undo_segment_skip, category),
                option -> {
                    // return to previous dialog or close if no other dialogs in stack
                    dialogPresenter.goBack();
                    undoSkip();
                }
        );

        dialogPresenter.appendSingleButton(undoOption);
        dialogPresenter.setCloseTimeoutMs(UNDO_SHOWN_MS);

        dialogPresenter.enableTransparent(true);
        dialogPresenter.enableOverlay(true);
        dialogPresenter.enableExpandable(false);
        dialogPresenter.setId(CONTENT_BLOCK_ID);
        dialogPresenter.showDialog(getContext().getString(R.string.content_block_provider));
    }

    /**
     * Back to where the last skip began: its segments play this time, and in the reloads of the video (see #removeUndoneSegments)
     */
    private void undoSkip() {
        List<SponsorSegment> segments = mUndoSegments;
        mUndoSegments = null;
        Video video = getVideo();

        if (segments == null || segments.isEmpty() || getPlayer() == null || video == null || !Helpers.equals(mUndoVideoId, video.videoId)) {
            return;
        }

        for (SponsorSegment segment : segments) {
            mUndoneSegments.add(toUndoneKey(segment));
        }

        // Before the seek: the watch would skip them again at once
        if (mActiveSegments != null) {
            removeUndoneSegments(mActiveSegments);
        }

        setPositionMs(segments.get(0).getStartMs());
        // A skip to the end may be gone with them (see #getSkipToEndStartMs)
        onSkipsChanged();
    }

    private void removeUndoneSegments(List<SponsorSegment> segments) {
        if (mUndoneSegments.isEmpty()) {
            return;
        }

        for (int i = segments.size() - 1; i >= 0; i--) {
            if (mUndoneSegments.contains(toUndoneKey(segments.get(i)))) {
                segments.remove(i);
            }
        }
    }

    /**
     * The same segment in another answer of SponsorBlock (a reload's)
     */
    private static String toUndoneKey(SponsorSegment segment) {
        return segment.getCategory() + "," + segment.getStartMs() + "," + segment.getEndMs();
    }

    private List<SeekBarSegment> toSeekBarSegments(List<SponsorSegment> segments) {
        if (segments == null) {
            return null;
        }

        List<SeekBarSegment> result = new ArrayList<>();

        for (SponsorSegment sponsorSegment : segments) {
            if (!getSponsorBlockData().isColorMarkerEnabled(sponsorSegment.getCategory())) {
                continue;
            }

            SeekBarSegment seekBarSegment = new SeekBarSegment();
            float startRatio = (float) sponsorSegment.getStartMs() / getPlayer().getDurationMs(); // Range: [0, 1]
            float endRatio = (float) sponsorSegment.getEndMs() / getPlayer().getDurationMs(); // Range: [0, 1]
            seekBarSegment.startProgress = startRatio;
            seekBarSegment.endProgress = endRatio;
            seekBarSegment.color = ContextCompat.getColor(getContext(), getSponsorBlockData().getColorRes(sponsorSegment.getCategory()));
            result.add(seekBarSegment);
        }

        return result;
    }

    /**
     * Sponsor block fix. Position may exceed real media length.
     */
    private void setPositionMs(long positionMs) {
        long durationMs = getPlayer().getDurationMs();

        // Sponsor block fix. Position may exceed real media length.
        getPlayer().setPositionMs(Math.min(positionMs, durationMs));
    }

    /**
     * Matches only the beginning of the segment
     */
    private List<SponsorSegment> findMatchedSegments(long positionMs, List<SponsorSegment> segments) {
        if (segments == null) {
            return null;
        }

        List<SponsorSegment> foundSegment = null;

        for (SponsorSegment segment : segments) {
            boolean isSkipAction = isSkipAction(getSponsorBlockData().getAction(segment.getCategory()));
            if (foundSegment == null) {
                if (isPositionInsideSegment(positionMs, segment)) {
                    foundSegment = new ArrayList<>();
                    foundSegment.add(segment);

                    // Action grouping aren't supported for dialogs
                    if (!isSkipAction) {
                        break;
                    }
                }
            } else {
                SponsorSegment lastSegment = foundSegment.get(foundSegment.size() - 1);
                if (isSkipAction && isPositionInsideSegment(lastSegment.getEndMs() + CHAIN_GAP_MS, segment)) {
                    foundSegment.add(segment);
                }
            }
        }

        return foundSegment;
    }

    private void applyActions(List<SponsorSegment> foundSegments) {
        if (getPlayer() == null || foundSegments == null) {
            mLastSkipPosMs = 0;
            return;
        }

        SponsorSegment lastSegment = foundSegments.get(foundSegments.size() - 1);

        Integer resId = getSponsorBlockData().getLocalizedRes(lastSegment.getCategory());
        String skipMessage = resId != null ? getContext().getString(resId) : lastSegment.getCategory();

        int type = getSponsorBlockData().getAction(lastSegment.getCategory());

        long skipPosMs = lastSegment.getEndMs();
        // Fix infinite skip loop by ignoring short segments. TextureView has a seek bug.
        long skipDurationMs = Math.min(skipPosMs, getPlayer().getDurationMs()) - getPlayer().getPositionMs();
        boolean isDurationIgnored = (skipDurationMs < 10_000 && getPlayerTweaksData().isTextureViewEnabled())
                || (skipDurationMs < getSponsorBlockData().getIgnoredDurationMs());

        if (!isDurationIgnored) {
            if (type == SponsorBlockData.ACTION_SKIP_ONLY || getPlayer().isInPIPMode() || Utils.isScreenOff(getContext()) || isEmbedPlayer()) {
                simpleSkip(skipPosMs);
            } else if (type == SponsorBlockData.ACTION_SKIP_WITH_TOAST) {
                messageSkip(skipPosMs, skipMessage);
            } else if (type == SponsorBlockData.ACTION_SKIP_WITH_UNDO) {
                undoableSkip(foundSegments, skipPosMs, skipMessage);
            } else if (type == SponsorBlockData.ACTION_SHOW_DIALOG) {
                confirmSkip(skipPosMs, skipMessage);
            }
        }

        mLastSkipPosMs = skipPosMs;
    }

    private void closeTransparentDialog() {
        AppDialogPresenter dialogPresenter = AppDialogPresenter.instance(getContext());

        if (dialogPresenter.isDialogShown() && dialogPresenter.getId() == CONTENT_BLOCK_ID) {
            dialogPresenter.closeDialog();
        }
    }

    private boolean isChannelExcluded(String channelId) {
        return !mSkipExclude && getSponsorBlockData().isChannelExcluded(channelId);
    }
}
