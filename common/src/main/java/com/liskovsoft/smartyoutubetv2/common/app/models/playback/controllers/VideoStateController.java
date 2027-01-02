package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.util.Util;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata;
import com.liskovsoft.mediaserviceinterfaces.data.MediaSubtitle;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Playlist;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.BasePlayerController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerUI;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService.State;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.SubtitleLoads;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.SubtitleTrack;
import com.liskovsoft.smartyoutubetv2.common.misc.HomeScreenProgress;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.smartyoutubetv2.common.misc.ScreensaverManager;
import com.liskovsoft.smartyoutubetv2.common.misc.WatchLaterManager;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlaybackRules;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.common.utils.AppDialogUtil;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.annotation.Nullable;

public class VideoStateController extends BasePlayerController {
    /**
     * The start of the video. Above 0, as a {@link Video#pendingPosMs} of 0 means "none".
     */
    public static final long START_POSITION_MS = 100;
    /**
     * Watched past it, the video leaves Watch later (see syncWithWatchLater): as Hide watched takes a video out of the top row of Home
     * (see VideoGroup.isWatchedSuggestion)
     */
    private static final float WATCH_LATER_WATCHED_PERCENT = 95;
    private static final String TAG = VideoStateController.class.getSimpleName();
    /**
     * A video shorter than this is a short one, e.g. a music video: as long as the setting for them says (see
     * R.string.remember_position_of_short_videos)
     */
    private static final long MUSIC_VIDEO_MAX_DURATION_MS = 5 * 60 * 1000;
    private static final long RESTORE_LIVE_BUFFER_MS = 60_000;
    /**
     * Loaded past the position the live one is restored to (see restoreActualLivePosition): the player's buffer after a rebuffer
     * (DefaultLoadControl#bufferForPlaybackAfterRebufferMs), so it plays at once
     */
    private static final long LIVE_RESTORE_MARGIN_MS = 5_000;
    /**
     * The least a restore of the live position gains (see restoreActualLivePosition): its seek buffers for a moment. After a
     * rebuffer only a second or two is loaded past the margin, after a pause up to the whole buffer (30 s by default).
     */
    private static final long LIVE_RESTORE_MIN_GAIN_MS = 5_000;
    /**
     * Within this of the end of its window, a live stream has caught up with it (see restoreSpeedAndPositionIfNeeded)
     */
    private static final long LIVE_END_MS = 1_000;
    /**
     * Within this of the end of its window, a live stream plays no faster than it's made (see restoreSpeedAndPositionIfNeeded): past
     * LiveEdge's 20 s margin, a start that took more than a few seconds is behind that margin by its first metadata load. Farther behind
     * (the DVR), the saved speed catches up, and is capped at the next load once it's this near.
     */
    private static final long LIVE_NEAR_HEAD_MS = 60_000;
    /**
     * A live stream joined at its live position is played from the start of the segment that has it, when that's this far back at most
     * (see getLiveJoinMs): inside LiveEdge's margin behind its buffer (5 s), with room left for the time the start takes
     */
    private static final long LIVE_JOIN_MAX_BACK_MS = 3_000;
    /**
     * Farther back than that, it's played from the start of the next segment, this far ahead at most (see getLiveJoinMs): what's left of
     * a 5 s segment, the longest of a live stream
     */
    private static final long LIVE_JOIN_MAX_AHEAD_MS = 2_000;
    /**
     * And no nearer to the end of the window than this: two 5 s segments made already. With the buffer on streams off, one segment.
     */
    private static final long LIVE_JOIN_MIN_BUFFER_MS = 10_000;
    /**
     * A live stream's start placed before its tracks were known stays there, though it would be joined up to this far ahead by then (see
     * placeLiveStart): the next segment's start, or more on a line slow to bring the first bytes. It's no farther from its media's end.
     */
    private static final long LIVE_PLACED_MAX_BACK_MS = 10_000;
    /**
     * Past the start of the segment as the timeline has it: the server's first keyframe of it may come a few frames later, and a
     * position before that one is in the segment before, decoded whole to get there
     */
    private static final long LIVE_JOIN_PAST_SEGMENT_MS = 100;
    private static final long BEGIN_THRESHOLD_MS = 10_000;
    /**
     * Left within this of its end, a video was watched to it: opened again, it's played from 0:00 (see resetPositionIfNeeded)
     */
    private static final long VIDEO_END_MS = 3_000;
    private static final long EMBED_THRESHOLD_MS = 30_000;
    private static final int HISTORY_UPDATE_INTERVAL_MINUTES = 3; // Sync history every x minutes
    private boolean mIsPlayEnabled;
    /**
     * What blocks the play state restored at a load (see blockPlay), e.g. the AFR's hold for a mode switch
     */
    private final Set<String> mPlayBlocks = new HashSet<>();
    /**
     * A load's play state, and the controls with it, wait for the blocks to let go (see restorePlayState)
     */
    private boolean mIsPlayStatePending;
    private int mTickleCount;
    private boolean mIncognito;
    private final Runnable mUpdateHistory = this::saveState;
    private long mNewVideoTimeMs;
    /**
     * Its removal from Watch later was sent in this playback (see syncWithWatchLater): not sent again at each save
     */
    @Nullable
    private String mRemovedFromWatchLaterId;
    @Nullable
    private Boolean mIsRestoreActualLive;
    /**
     * The live position is being restored (see restoreActualLivePosition): the play after that seek's buffering isn't a new one
     */
    private boolean mIsRestoringActualLive;
    /**
     * FIX (fork): the live stream caught up with the end of its window and was sent back (see takeSentBackFromEnd)
     */
    private boolean mIsSentBackFromEnd;
    /**
     * The start has played (onPlay since onSourceChanged): before, the position is the one restorePosition placed
     */
    private boolean mIsStartPlayed;
    /**
     * The speed set now is the app's for this video (a live stream near its head, a music video, the live end), not the user's: it isn't
     * saved as theirs (see onSpeedChanged)
     */
    private boolean mIsSpeedForced;
    private long mSleepTimerStartMs;
    /**
     * The sleep timer paused the video since the last key press (see checkSleepTimer)
     */
    private boolean mIsSleepTimerFired;
    /**
     * A card's preview with its sound keeps the screen on (see showHideScreensaver, releasePreviewScreenHold)
     */
    private boolean mIsPreviewHoldingScreen;
    /**
     * Of the live stream in mLiveSegmentsVideoId: how long its segments are on its timeline (see setLiveSegmentDurationUs), -1 when not
     * known
     */
    @Nullable
    private String mLiveSegmentsVideoId;
    private long mLiveSegmentDurationUs = -1;
    /**
     * The live stream whose source began at its live position, and where (see placeLiveStart), null once it's restored there
     */
    @Nullable
    private Video mPlacedLiveVideo;
    private long mPlacedLiveMs;
    /**
     * The subtitles the video offers (see setSubtitles), null for none
     */
    @Nullable
    private String mSubtitlesVideoId;
    @Nullable
    private List<MediaSubtitle> mSubtitles;
    /**
     * Of the video in mMediaDurationVideoId (see setMediaDurationMs), -1 when not known
     */
    @Nullable
    private String mMediaDurationVideoId;
    private long mMediaDurationMs = -1;
    /**
     * Played as another account than the one selected now (see leaveVideo): not saved anymore. Null for none.
     */
    @Nullable
    private Video mLeftVideo;
    /**
     * The live stream whose end came before the end of its window (see onLiveEnded), and where: played from there on, it's fully viewed.
     * Null for none.
     */
    @Nullable
    private Video mEndedLiveVideo;
    private long mLiveEndedMs;
    /**
     * The video being opened goes on where it was: a reload, another source of it, or the app opened again after a crash (see
     * resetPositionIfNeeded, onSourceChanged)
     */
    private boolean mIsPlaceKept;
    /**
     * FIX (fork): the video goes on where it was left, and hasn't gone back from there yet (see goBackOnResume)
     */
    private boolean mIsResumed;
    private long mResumeFromMs = -1;
    private long mResumeToMs;
    /**
     * The volume was set in Night mode
     */
    /**
     * Night mode's limit and the volume, as they were set last (see restoreVolume)
     */
    private float mVolumeLimit = Float.POSITIVE_INFINITY;
    private float mRestoredVolume = -1;
    /**
     * Set lower for this video only (see keepVolume), for its reloads
     */
    private float mKeptVolume = Float.POSITIVE_INFINITY;

    @Override
    public void onInit() {
        mSleepTimerStartMs = System.currentTimeMillis();
    }

    /**
     * Fired after user clicked on video in browse activity<br/>
     * or video is opened from the intent
     */
    @Override
    public void onNewVideo(Video item) {
        // Ensure that we aren't running on presenter init stage
        if (getPlayer() != null && getPlayer().containsMedia()) {
            //if (!item.equals(getVideo())) { // a video might be opened twice (when remote connection enabled). Fix for that.

            // NOTE: even for the same videos it's good to save state (switch from embed, video reload etc)
            // Reset auto-save history timer
            mTickleCount = 0;
            // Save state of the previous video.
            // In case video opened from phone and other stuff.
            saveState();
        }

        mLeftVideo = null;
        // Saved for the one before: played again (e.g. added back), the video is removed again
        mRemovedFromWatchLaterId = null;

        if (item != null && !item.equals(getVideo())) {
            mNewVideoTimeMs = System.currentTimeMillis();
        }

        mIsPlayStatePending = false;
        setPlayEnabled(true); // video just added

        if (item != null && getVideo() != null && Helpers.equals(item.videoId, getVideo().videoId)) {
            keepVolume();
        } else {
            forgetVolume();
        }

        if (item == null || !item.fromReload) {
            PlaybackRules.instance(getContext()).onNewVideo(item != null && item.equals(getVideo()));
        }

        // The formats picked in the player are for that video only. Kept when it's reloaded, the video's as the audio's: a reload dropped
        // the picked video format, and the reload played what the settings ask for. KPPJA1QV #3: the user's 720p30 at 1.5x became
        // 1080p60 after a network reload, which dropped 10 % of its frames (#5); 2APHBAMF #3: the user's VP9 became AV1 after a 403's
        // reload. The fixes' own limits are put back for a reload anyway (see ErrorFixerController#reapplyDecoderErrorFallback).
        if (item == null || getVideo() == null || !Helpers.equals(item.videoId, getVideo().videoId)) {
            getPlayerData().setTempVideoFormat(null);
            getPlayerData().setTempAudioFormat(null);
        }

        enableIncognitoIfNeeded(item);

        // Don't do reset on videoLoaded state because this will influences minimized music videos.
        resetPositionIfNeeded(item);
        resetGlobalSpeedIfNeeded();
    }

    @Override
    public boolean onPreviousClicked() {
        // Seek to the start on prev
        if (getPlayer() != null && getPlayer().getPositionMs() > BEGIN_THRESHOLD_MS) {
            if (refuseRewind(START_POSITION_MS)) {
                return true; // said: not the previous video instead
            }

            saveState(); // in case the user wants to go to previous video
            getPlayer().setPositionMs(START_POSITION_MS);
            mIsRestoreActualLive = false;
            return true;
        }

        // Pass to others handlers
        return false;
    }

    @Override
    public boolean onNextClicked() {
        // Seek to the actual live position on next
        if (seekToActualLivePosition()) {
            return true;
        }

        setPlayEnabled(true);

        saveState();

        clearStateOfNextVideo();

        return false;
    }

    @Override
    public void onLiveClicked() {
        seekToActualLivePosition();
    }

    @Override
    public void onSuggestionItemClicked(Video item) {
        setPlayEnabled(true); // autoplay video from suggestions

        saveState();
    }

    @Override
    public void onEngineInitialized() {
        // Reset auto-save history timer
        mTickleCount = 0;

        // Show user info instead of black screen.
        //if (getPlayer() != null && !getPlayEnabled()) {
        //    getPlayer().showOverlay(true);
        //}

        resetSleepTimer();
    }

    @Override
    public void onEngineReleased() {
        mIsPlayStatePending = false;
        releasePreviewScreenHold();

        if (getPlayer() == null) {
            return;
        }

        keepVolume();
        mRestoredVolume = -1; // the next player's isn't set yet

        // Save previous state
        if (getPlayer().containsMedia()) {
            setPlayEnabled(getPlayer().getPlayWhenReady());
            saveState();
        }

        HomeScreenProgress.show(getContext());
    }

    /**
     * Left while it plays on, e.g. in the background: the engine isn't released, and the home screen's card shows where the video is
     * by now. Not for a dialog over the player.
     */
    @Override
    public void onViewPaused() {
        if (getPlayer() == null || !getPlayer().isEngineBlocked() || getAppDialogPresenter().isDialogShown()
                || isMutedEmbed() || isVideoLeft()) {
            return;
        }

        savePosition();
        HomeScreenProgress.show(getContext());
    }

    /**
     * Another account is about to be selected (see SplashPresenter#selectAccountOf): the video is saved as the one it was played as, now,
     * and not again as the other
     */
    public void leaveVideo() {
        saveState();
        HomeScreenProgress.show(getContext());
        mLeftVideo = getVideo();
    }

    private boolean isVideoLeft() {
        return mLeftVideo != null && mLeftVideo == getVideo();
    }

    @Override
    public boolean onKeyDown(int keyCode) {
        resetSleepTimer();

        // Remove error msg if needed
        if (getPlayer() != null && getPlayerData().getSleepTimerHours() > 0) {
            getPlayer().setVideo(getVideo());
        }

        return false;
    }

    @Override
    public void onTickle() {
        if (getPlayer() == null || !getPlayer().isEngineInitialized()) {
            return;
        }

        if (++mTickleCount > HISTORY_UPDATE_INTERVAL_MINUTES && getPlayer().isPlaying()) {
            mTickleCount = 0;
            saveState();
        }

        checkSleepTimer();

        // Its hours came or are over, or another limit was chosen
        if (mVolumeLimit != PlaybackRules.instance(getContext()).getVolumeLimit()) {
            applyVolumeLimit();
        }
    }

    private void checkSleepTimer() {
        if (getPlayer() == null) {
            return;
        }

        float sleepHours = getPlayerData().getSleepTimerHours();
        boolean isExpired = sleepHours > 0 && System.currentTimeMillis() - mSleepTimerStartMs > sleepHours * 60 * 60 * 1_000;

        // Once, not every minute after it: again only when the video was played since without a key press (e.g. from the phone)
        if (isExpired && (!mIsSleepTimerFired || getPlayer().isPlaying())) {
            mIsSleepTimerFired = true;
            getPlayer().setPlayWhenReady(false);
            getPlayer().setTitle(getContext().getString(R.string.player_sleep_timer)
                    + " (" + getContext().getResources().getQuantityString(R.plurals.hours, (int) sleepHours, Helpers.toString(sleepHours)) + ")");
            getPlayer().showOverlay(true);
            allowSleep(true);
        }
    }

    private void resetSleepTimer() {
        mSleepTimerStartMs = System.currentTimeMillis();
        mIsSleepTimerFired = false;
    }

    /**
     * The screen isn't kept on while allowed: the device goes to its screensaver and standby (see ScreensaverManager#setSleepAllowed)
     */
    void allowSleep(boolean allow) {
        ScreensaverManager screensaverManager = getScreensaverManager();

        if (screensaverManager != null) {
            screensaverManager.setSleepAllowed(allow);
        } else if (allow) {
            Helpers.enableScreensaver(getActivity());
        }
    }

    @Override
    public void onMetadata(MediaItemMetadata metadata) {
        // Channel info should be loaded at this point
        if (getVideo() != null && !getVideo().isRemote) {
            restoreSubtitleFormat();
        }

        // Need to contain channel id
        restoreSpeedAndPositionIfNeeded();

        // NOTE: needed for the restore after oom crash?
        saveState(); // start watching?
    }

    @Override
    public void onSeekPositionChanged(long positionMs) {
        // Need a delay while player internal state changed
        Utils.post(mUpdateHistory);
        mIsRestoreActualLive = false;
    }

    @Override
    public void onEngineError(int type, int rendererIndex, Throwable error) {
        if (getPlayer() == null) {
            return;
        }

        // Oops. Error happens while playing (network lost etc). At the start, before it played, a position of 0 isn't saved over the
        // resume point; once it played, where it is now is (the user's seek to 0:00 too). EMSTDCVP #1: played 3 min, sent back to 0:00
        // by the user and paused there, and the network reload restored 2:54.4, the place saved before the seek.
        if (getPlayer().getPositionMs() > 1_000 || mIsStartPlayed) {
            saveState();
        }
    }

    @Override
    public void onVideoLoaded(Video item) {
        // Actual video that match currently loaded one.
        //mVideo = item;

        // Restore formats again.
        // Maybe this could help with Shield format problem.
        // NOTE: produce multi thread exception:
        // Attempt to read from field 'java.util.TreeMap$TreeMapEntry java.util.TreeMap$TreeMapEntry.left' on a null object reference (TrackSelectorManager.java:181)
        //restoreFormats();

        // In this state video length is not undefined.
        restoreState();
    }

    @Override
    public void onPlay() {
        mIsStartPlayed = true;
        // Sent back while paused, whose buffering isn't told: not the next one's
        mIsSentBackFromEnd = false;
        setPlayEnabled(true);

        // Played again after the sleep timer, e.g. from the phone: the screen is kept on as before. Not by a card's preview without
        // its sound, which doesn't keep it on (see showHideScreensaver)
        if (!isEmbedMuted()) {
            allowSleep(false);
        }

        showHideScreensaver(false);
        // throttle seeking calls
        Utils.removeCallbacks(mUpdateHistory);

        if (mIsRestoringActualLive) {
            mIsRestoringActualLive = false;
        } else if (isRestoreActualLive()) {
            restoreActualLivePosition();
        }

        // Not on the start's buffering: the time it took is taken as the live stream left behind, and seeking to the live position
        // then buffers again
        setRestoreActualLive();
    }

    @Override
    public void onPause() {
        // FIX: not the AFR's own pause, for its hold or pause (see blockPlay): taken as the user's, the play state it restores once let go
        // paused the video and showed the controls, and the AFR played it on under them
        if (mPlayBlocks.isEmpty()) {
            setPlayEnabled(false);
        }

        showHideScreensaver(true);
        // throttle seeking calls
        Utils.postDelayed(mUpdateHistory, 10_000);
    }

    @Override
    public void onTrackSelected(FormatItem track) {
        //if (!getPlayer().isInPIPMode()) {
        //    if (track.getType() == FormatItem.TYPE_VIDEO) {
        //        if (getPlayerData().getFormat(FormatItem.TYPE_VIDEO).isPreset()) {
        //            mTempVideoFormat = track;
        //        } else {
        //            mTempVideoFormat = null;
        //            getPlayerData().setFormat(track);
        //        }
        //    } else {
        //        getPlayerData().setFormat(track);
        //    }
        //}

        //if (!getPlayer().isInPIPMode()) {
        //    if (track.getType() == FormatItem.TYPE_VIDEO) {
        //        mTempVideoFormat = getPlayerData().getFormat(FormatItem.TYPE_VIDEO).isPreset() ? track : null;
        //    }
        //}
    }

    /**
     * The live stream's metadata says it ended (see ErrorFixerController#onLiveEndChecked), told before its play end: where it stands is
     * its end, with some of its window left that never gets any media. Saved as fully viewed from there on, not as left there. J1XWPBMV:
     * left at 57:30.9 of a window of 58:09.9 and opened again as a video of 57:32, it played 0.2 s, "ended", and the next video started.
     */
    void onLiveEnded(Video video) {
        mEndedLiveVideo = video;
        mLiveEndedMs = getPlayer() != null ? getPlayer().getPositionMs() : 0;
    }

    @Override
    public void onPlayEnd() {
        saveState();

        // Don't enable screensaver here, or you'll brake 'screen off' logic.
        showHideScreensaver(true);
    }

    @Override
    public void onBuffering() {
        // Restore speed on LIVE end or after seek
        restoreSpeedAndPositionIfNeeded();

        // Live stream starts to buffer after the end
        showHideScreensaver(true);
    }

    @Override
    public void onSourceChanged(Video item) {
        // At this stage video isn't loaded yet. So format switch isn't take any resources.
        restoreFormats();

        // A new start (see setRestoreActualLive), not the previous video's
        mIsRestoreActualLive = null;
        mIsRestoringActualLive = false;
        mIsStartPlayed = false;
        mIsSentBackFromEnd = false;
        mEndedLiveVideo = null;

        resetEndedPosition(item);
        mIsResumed = !mIsPlaceKept;
        mResumeFromMs = -1;
        // Its next source (e.g. an engine restart's) goes on where this one was
        mIsPlaceKept = true;
        placeStart(item);
    }

    @Override
    public void onSpeedChanged(float speed) {
        // The app's own for this video (see setForcedSpeed): saved, it was the speed of every video after it. On the emulator
        // (2026-12-20) a saved 1.75x became 1x after one live stream played at its head, and after one music video.
        if (getVideo() == null || mIsSpeedForced) {
            return;
        }

        getPlayerData().setSpeed(getVideo().channelId, speed);
    }

    @Override
    public void onButtonClicked(int buttonId, int buttonState) {
        if (buttonId == R.id.action_video_speed) {
            onSpeedClicked(buttonState == PlayerUI.BUTTON_ON);
        }
    }

    @Override
    public void onButtonLongClicked(int buttonId, int buttonState) {
        if (buttonId == R.id.action_video_speed) {
            onSpeedLongClicked(buttonState == PlayerUI.BUTTON_ON);
        }
    }

    private void onSpeedClicked(boolean enabled) {
        if (getPlayer() == null || getVideo() == null) {
            return;
        }

        fitVideoIntoDialog();

        float lastSpeed = getPlayerData().getSpeed(getVideo().channelId);
        if (Helpers.floatEquals(lastSpeed, 1.0f)) {
            lastSpeed = getPlayerData().getLastSpeed();
        }
        State state = getStateService().getByVideoId(getVideo() != null ? getVideo().videoId : null);
        if (state != null && getPlayerData().isSpeedPerVideoEnabled()) {
            lastSpeed = !Helpers.floatEquals(1.0f, state.speed) ? state.speed : lastSpeed;
            getStateService().save(state.withSpeed(enabled ? 1.0f : lastSpeed));
        }

        if (Helpers.floatEquals(lastSpeed, 1.0f) || getPlayerTweaksData().isSpeedButtonOldBehaviorEnabled()) {
            onSpeedLongClicked(enabled);
        } else {
            getPlayer().setSpeed(enabled ? 1.0f : lastSpeed);
        }
    }

    private void onSpeedLongClicked(boolean enabled) {
        fitVideoIntoDialog();

        AppDialogPresenter settingsPresenter = AppDialogPresenter.instance(getContext());

        // suppose live stream if buffering near the end
        // boolean isStream = Math.abs(player.getDuration() - player.getCurrentPosition()) < 10_000;
        settingsPresenter.appendCategory(AppDialogUtil.createSpeedListCategory(getContext(), getPlayer()));

        settingsPresenter.showDialog(getContext().getString(R.string.video_speed), () -> {
            State state = getStateService().getByVideoId(getVideo() != null ? getVideo().videoId : null);
            if (state != null && getPlayerData().isSpeedPerVideoEnabled()) {
                getStateService().save(state.withSpeed(getPlayerData().getSpeed(getVideo().channelId)));
            }
        });
    }

    @Override
    public void onFinish() {
        mIncognito = false;
        mIsPlayStatePending = false;
        mKeptVolume = Float.POSITIVE_INFINITY;
    }

    private void clearStateOfNextVideo() {
        if (getVideo() != null && getVideo().nextMediaItem != null) {
            resetPosition(Video.from(getVideo().nextMediaItem));
        }
    }

    /**
     * Reset position of currently opened music and live videos.
     */
    private void resetPositionIfNeeded(Video item) {
        if (getStateService() == null || item == null) {
            return;
        }

        // A reload stays where it was. "Ended" near its end, it played again from 0:00
        boolean isReload = item.fromReload;
        item.fromReload = false;
        mIsPlaceKept = isReload || item.fromCrashRestorer;

        if (item.fromCrashRestorer) {
            item.fromCrashRestorer = false;
            return;
        }

        State state = getStateService().getByVideoId(item.videoId);

        // As YouTube's: a Short starts from its beginning, opened again too (e.g. from the history after it was played). Not a reload.
        boolean isShorts = item.isShorts && !isReload && !getPlayerTweaksData().isRememberPositionOfShortsEnabled();

        // Reset position of music videos. Not Shorts (see isShorts)
        boolean isShort = !item.isShorts && state != null && state.durationMs < MUSIC_VIDEO_MAX_DURATION_MS
                && !getPlayerTweaksData().isRememberPositionOfShortVideosEnabled();
        boolean isVideoEnded = !isReload && state != null && state.durationMs - state.positionMs < VIDEO_END_MS;
        boolean isLive = item.isLive;

        if (getPlayerTweaksData().isRememberPositionOfLiveVideosEnabled() && item.isFullLive()) {
            isLive = false;
        }

        // Don't reset if doing switch from the embed to the fullscreen one
        boolean sameVideo = item.equals(getVideo());
        if (sameVideo) {
            isShort = false;
        }

        if (isShorts || isShort || isVideoEnded || isLive) {
            resetPosition(item);
        }
    }

    /**
     * Left at what turns out to be its end, once its formats say how long it is: an ended live stream's place was saved with the length of
     * its window, longer than the video made of it (see onLiveEnded). From 0:00, as any video watched to its end (see
     * resetPositionIfNeeded).
     */
    private void resetEndedPosition(@Nullable Video item) {
        if (getStateService() == null || item == null || item.videoId == null || item.isLive || item.pendingPosMs > 0 || mIsPlaceKept
                || !item.videoId.equals(mMediaDurationVideoId) || mMediaDurationMs <= VIDEO_END_MS) {
            return;
        }

        State state = getStateService().getByVideoId(item.videoId);

        if (state != null && !state.isOutdated(item) && state.durationMs - state.positionMs >= VIDEO_END_MS
                && mMediaDurationMs - state.positionMs < VIDEO_END_MS) {
            Log.d(TAG, "Left at %s ms of a video of %s ms: from its beginning", state.positionMs, mMediaDurationMs);
            resetPosition(item);
        }
    }

    private void resetGlobalSpeedIfNeeded() {
        if (!getPlayerData().isAllSpeedEnabled()) {
            getPlayerData().setSpeed(1.0f);
        }
    }

    private void resetPosition(Video video) {
        if (video == null) {
            return;
        }

        State state = getStateService().getByVideoId(video.videoId);
        // YouTube isn't told: where it has the video is kept with the start (see VideoStateService#createUntoldState), read before it's marked below
        State untold = state != null && !video.isLive && !isHistoryUpdated(video)
                ? getStateService().createUntoldState(video, 0, state.durationMs, state.speed) : null;
        video.markNotViewed();

        if (state != null) {
            if (untold != null) {
                getStateService().save(untold);
            } else if (getPlayerData().isSpeedPerVideoEnabled()) {
                getStateService().save(new State(video, 0, state.durationMs, state.speed));
            } else {
                getStateService().removeByVideoId(video.videoId);
            }
        }
    }

    private void enableIncognitoIfNeeded(Video item) {
        if (item == null) {
            return;
        }

        // Enable incognito per session
        // Reset to default when player finished
        if (item.incognito) {
            mIncognito = true;
            item.incognito = false;
        }
    }

    private void restoreVideoFormat() {
        if (getPlayer() == null) {
            return;
        }

        // Audio only (see PlayerData#setVideoOff): over the format picked for this video
        if (getPlayerData().getTempVideoFormat() != null && !getPlayerData().isVideoOff()) {
            getPlayer().setFormat(getPlayerData().getTempVideoFormat());
        } else {
            getPlayer().setFormat(getPlayerData().getFormat(FormatItem.TYPE_VIDEO));
        }
    }

    private void restoreAudioFormat() {
        if (getPlayer() == null) {
            return;
        }

        if (getPlayerData().getTempAudioFormat() != null && !getPlayerData().isSoundOff()) {
            getPlayer().setFormat(getPlayerData().getTempAudioFormat());
        } else {
            getPlayer().setFormat(getPlayerData().getFormat(FormatItem.TYPE_AUDIO));
        }
    }

    private void restoreSubtitleFormat() {
        if (getPlayer() == null) {
            return;
        }

        FormatItem result = getPlayerData().getFormat(FormatItem.TYPE_SUBTITLE);
        Video video = getPlayer().getVideo();

        if (getPlayerData().isSubtitlesPerChannelEnabled()) {
            result = getPlayerData().isSubtitlesPerChannelEnabled(video != null ? video.channelId : null)
                    ? getPlayerData().getLastSubtitleFormat() : FormatItem.SUBTITLE_NONE;
        }

        // Off for this video by the error fixer (e.g. their server answered 429 too many requests), for a while (see
        // PlayerData#setSubtitlesOffFor). Another video's restore, a card's preview among them, no longer turns it back on: it did, and
        // the video's subtitles failed again when it was opened again (EQ82C19S, 5BNBH1NN).
        if (video != null && getPlayerData().isSubtitlesOffFor(video.videoId)) {
            result = FormatItem.SUBTITLE_NONE;
        }

        getPlayer().setFormat(withoutRefusedTranslation(video, result));
    }

    /**
     * YouTube refuses the network's translations for now (see SubtitleLoads#isTranslationsRefused): in place of one, the subtitles the
     * error fixer shows once it's refused, the video's own (see ErrorFixerController#onSubtitleLoadError), with no request of it. The
     * user's pick in the player isn't changed, nor their setting.
     *
     * @param picked by the settings: of each video, the subtitles whose name begins with its language (see SubtitleTrack#inBounds)
     */
    private FormatItem withoutRefusedTranslation(@Nullable Video video, FormatItem picked) {
        if (video == null || mSubtitles == null || !Helpers.equals(video.videoId, mSubtitlesVideoId) || picked == null
                || picked.getLanguage() == null || !SubtitleLoads.isTranslationsRefused()) {
            return picked;
        }

        String language = SubtitleTrack.trim(Util.normalizeLanguageCode(picked.getLanguage()));
        boolean isTranslated = false;

        for (MediaSubtitle subtitle : mSubtitles) {
            // As the tracks are named (see SabrManifestParser, YouTubeMPDBuilder)
            String name = Util.normalizeLanguageCode(subtitle.getName() != null ? subtitle.getName() : subtitle.getLanguageCode());

            if (!Helpers.startsWith(name, language)) {
                continue;
            }

            // The video has its own in the language: shown first
            if (!SubtitleLoads.isTranslated(subtitle.getBaseUrl())) {
                return picked;
            }

            isTranslated = true;
        }

        if (isTranslated) {
            Log.d(TAG, "YouTube refuses the translations for now, the video's own subtitles are shown in place of %s",
                    picked.getLanguage());
            return FormatItem.SUBTITLE_ORIGINAL;
        }

        return picked;
    }

    /**
     * The subtitles the video offers, told with its formats before they're opened (see VideoLoaderController#processFormatInfo)
     */
    void setSubtitles(@Nullable String videoId, @Nullable List<MediaSubtitle> subtitles) {
        mSubtitlesVideoId = videoId;
        mSubtitles = subtitles;
    }

    private void saveState() {
        // Skip mini player, but don't save for the previews (mute enabled)
        if (isMutedEmbed() || isVideoLeft()) {
            return;
        }

        savePosition();

        if (!isBeginEmbed()) {
            updateHistory();
            syncWithNotifications();
            syncWithWatchLater();
        }
    }

    private void restoreState() {
        if (getPlayer() == null) {
            return;
        }

        restorePosition();
        restorePendingPosition();
        // Player thinks that subs not enabled if I enable it too early (e.g. on source change event).
        //restoreSubtitleFormat();

        // FIX (fork): a reload set the settings' volume again over the phone's (a mute too)
        keepVolume();
        restoreVolume(getVideo(), isEmbedPlayer() ? Float.POSITIVE_INFINITY : mKeptVolume);
        restorePitch();
    }

    //private void persistState() {
    //    // Skip mini player, but don't save for the previews (mute enabled)
    //    if (isMutedEmbed() || isBeginEmbed()) {
    //        return;
    //    }
    //
    //    getStateService().persistState();
    //}

    private void savePosition() {
        Video video = getVideo();

        if (video == null || getPlayer() == null || !getPlayer().containsMedia()) {
            return;
        }

        // Exceptional cases:
        // 1) Track is ended
        // 2) Pause on end enabled
        // 3) Watching live stream in real time
        long durationMs = getPlayer().getDurationMs();
        long positionMs = getPlayer().getPositionMs();
        long remainsMs = durationMs - positionMs;
        boolean isPositionActual = remainsMs > 1_000;
        boolean isLiveBroken = video.isLive && durationMs <= 30_000; // live without a history
        // Where its media ended, short of its window's end. Played again from before it (e.g. the user's seek back), it isn't.
        boolean isLiveEnded = video == mEndedLiveVideo && positionMs >= mLiveEndedMs;
        if (isPositionActual && !isLiveBroken && !isLiveEnded) { // partially viewed
            State state = createState(video, positionMs, durationMs);
            getStateService().save(state);
            // Sync video. You could safely use it later to restore state.
            video.sync(state);
            addToHomeScreen(video, positionMs, durationMs);
        } else { // fully viewed
            // Mark video as fully viewed. This could help to restore proper progress marker on the video card later.
            getStateService().save(createState(video, durationMs, durationMs));
            video.markFullyViewed();
            addToHomeScreen(video, durationMs, durationMs);
        }

        Playlist.instance().sync(video);
    }

    /**
     * Where the video is, told to YouTube (see updateHistory) or not
     */
    private State createState(Video video, long positionMs, long durationMs) {
        float speed = getPlayer().getSpeed();
        // YouTube's place of a live stream isn't used (see State#isOutdated)
        boolean isTold = video.isLive || (isHistoryUpdated(video) && !isBeginEmbed());

        return isTold ? new State(video, positionMs, durationMs, speed)
                : getStateService().createUntoldState(video, positionMs, durationMs, speed);
    }

    /**
     * Its cards on the launcher's home screen show it as the player is left (see HomeScreenProgress#show)
     */
    private void addToHomeScreen(Video video, long positionMs, long durationMs) {
        if (!mIncognito && durationMs > 0) {
            HomeScreenProgress.add(getContext(), video, positionMs, durationMs);
        }
    }

    /**
     * How long the media of the video is, told with its formats before they're opened (see VideoLoaderController#processFormatInfo)
     *
     * @param durationMs -1 when not known
     */
    void setMediaDurationMs(@Nullable String videoId, long durationMs) {
        mMediaDurationVideoId = videoId;
        mMediaDurationMs = durationMs;
    }

    /**
     * The video is loaded from where it goes on (see PlayerEngine#setStartPositionMs), not from 0:00 till its tracks are known and
     * restoreState sends it there.
     */
    private void placeStart(@Nullable Video item) {
        mPlacedLiveVideo = null;

        if (getPlayer() == null || getStateService() == null || item == null || item.videoId == null) {
            return;
        }

        if (item.isLive) {
            placeLiveStart(item);
            return;
        }

        if (!item.videoId.equals(mMediaDurationVideoId) || mMediaDurationMs <= 0) {
            return;
        }

        State state = item.pendingPosMs > 0 ? null : getStateToRestore(item, mMediaDurationMs);
        long positionMs = item.pendingPosMs > 0 ? item.pendingPosMs : state != null ? state.positionMs : 0;

        // At its end it's placed once the player tells where that is (see getBeforeEndMs)
        if (positionMs > 0 && positionMs < mMediaDurationMs - VideoLoaderController.STOP_BEFORE_END_MS) {
            getPlayer().setStartPositionMs(positionMs, item.pendingPosMs <= 0);
        }
    }

    /**
     * As #placeStart, where restorePosition sends a live stream: its live position, or the place in its window it was left at. Its window
     * is known with its formats when the manifest is made of them (see setLiveSegmentDurationUs): from the start of its first segment till
     * now. CSVJSWNZ: 13 of 17 live starts asked for the media at the window's beginning first, up to 1.4 MB, thrown away as they were
     * sent on 0.25-0.75 s later. Another's (a DASH or HLS URL's) is told by its own manifest: placed with its tracks.
     */
    private void placeLiveStart(Video item) {
        long durationMs = getLiveSegmentDurationUs(item) > 0 && item.pendingPosMs <= 0 ? item.getLiveDurationMs() : -1;

        if (durationMs <= 0) {
            return;
        }

        State state = getStateToRestore(item, durationMs);
        boolean isLiveJoin = state == null || isAtLiveHead(state, durationMs);
        long positionMs = isLiveJoin ? getLiveJoinMs(item, durationMs - getLiveBuffer(durationMs), durationMs) : getLiveSegmentStartMs(item, state.positionMs);

        if (positionMs <= 0 || positionMs >= durationMs) {
            return;
        }

        if (isLiveJoin) {
            mPlacedLiveVideo = item;
            mPlacedLiveMs = positionMs;
        }

        getPlayer().setStartPositionMs(positionMs, !isLiveJoin);
    }

    /**
     * Before its formats come: the furthest in the video may start, by what is known of it (see placeStart). It may start before that,
     * e.g. from 0:00 when it was watched to its end.
     */
    long getExpectedStartMs(Video item) {
        if (item.pendingPosMs > 0) {
            return item.pendingPosMs;
        }

        State state = getStateService() != null && item.videoId != null ? getStateService().getByVideoId(item.videoId) : null;

        return Math.max(state != null ? state.positionMs : 0, item.getPositionMs());
    }

    /**
     * Where the video was left, here or in the user's history (e.g. on another device)
     *
     * @param durationMs of the video
     */
    @Nullable
    private State getStateToRestore(Video item, long durationMs) {
        State state = getStateService().getByVideoId(item.videoId);
        State savedState = state;

        boolean stateIsOutdated = state == null || state.isOutdated(item);
        if (stateIsOutdated) { // check that the user logged in
            // Web state is buggy on short videos (e.g. video clips)
            boolean isLongVideo = durationMs > MUSIC_VIDEO_MAX_DURATION_MS;
            if (isLongVideo) {
                state = new State(item, item.getPositionMs());
            }
        }

        // When it was left on another device isn't known
        return goBackOnResume(item, state, state == savedState && state != null ? state.timestamp : 0);
    }

    /**
     * FIX (fork): some seconds before the place it was left at (see PlayerTweaksData#getResumeBackMs). Once for a video opened: the place
     * may be saved again before the video is loaded.
     *
     * @param leftMs when it was left, 0 when not known
     */
    @Nullable
    private State goBackOnResume(Video item, @Nullable State state, long leftMs) {
        if (state == null || item.isLive || item.isShorts || state.positionMs <= START_POSITION_MS) {
            return state;
        }

        if (mIsResumed) {
            mIsResumed = false;
            long backMs = getResumeBackMs(getPlayerTweaksData().getResumeBackMs(), leftMs > 0 ? System.currentTimeMillis() - leftMs : -1);

            if (backMs > 0) {
                mResumeFromMs = state.positionMs;
                mResumeToMs = Math.max(state.positionMs - backMs, START_POSITION_MS);
            }
        }

        return state.positionMs == mResumeFromMs ? new State(item, mResumeToMs, state.durationMs, state.speed) : state;
    }

    /**
     * @param awayMs since it was left, below 0 when not known
     */
    @VisibleForTesting
    static long getResumeBackMs(int option, long awayMs) {
        // Not left: e.g. a card's preview opened in the player
        if (awayMs >= 0 && awayMs < 10_000) {
            return 0;
        }

        if (option != PlayerTweaksData.RESUME_BACK_BY_TIME) {
            return option;
        }

        return awayMs < 0 ? 10_000 : awayMs < 5 * 60_000 ? 0 : awayMs < 60 * 60_000 ? 5_000 : awayMs < 24 * 60 * 60_000 ? 10_000 : 20_000;
    }

    private void restorePosition() {
        Video item = getVideo();

        if (getPlayer() == null || item == null) {
            return;
        }

        State state = getStateToRestore(item, getPlayer().getDurationMs());

        // Set actual position for live videos with uncommon length. At 0 its position was reset with its speed kept (see resetPosition):
        // it played from the start of its window.
        boolean isLiveJoin = false;

        if (item.isLive && isAtLiveHead(state, getPlayer().getDurationMs())) {
            // Add buffer. The start of the segment that has it is joined (see getLiveJoinMs).
            state = new State(item, getPlayer().getDurationMs() - getLiveBuffer());
            isLiveJoin = true;
        }

        // The time picked is next (see restorePendingPosition), where it may be already (see placeStart): not sent here on the way
        boolean isTimePicked = !item.isLive && item.pendingPosMs > 0 && item.pendingPosMs <= getPlayer().getDurationMs();

        // Do I need to check that item isn't live? (state != null && !item.isLive)
        if (state != null && !isTimePicked) {
            if (isLiveJoin) {
                // The start of a segment: a keyframe
                long joinMs = getLiveJoinMs(item, state.positionMs, getPlayer().getDurationMs());

                // Loaded from there since its source was opened (see placeLiveStart): the live end went on meanwhile, its place needn't
                if (item == mPlacedLiveVideo && joinMs >= mPlacedLiveMs && joinMs - mPlacedLiveMs <= LIVE_PLACED_MAX_BACK_MS) {
                    joinMs = mPlacedLiveMs;
                }

                getPlayer().setPositionMs(joinMs);
            } else {
                // From the keyframe before it, without decoding every frame to it first. A live stream's place in its window too:
                // JKNY4QKW 19:27:52 decoded 132 frames in 3.8 s to a live restore 15.9 s before the end, from a chunk 1.6 s before it.
                // That one from its segment's start: it needs no exact place, and the go-back comes only once the decoder is on its way
                // (EHAN719X, 84XTSEC8, 36TPTSHD: 122-249 frames, 1.0-1.5 s of 2.0-3.6 s starts 4-5 s into a segment).
                getPlayer().setResumePositionMs(
                        item.isLive ? getLiveSegmentStartMs(item, state.positionMs) : getBeforeEndMs(state.positionMs));
            }
        }

        mPlacedLiveVideo = null;
        restorePlayState();
    }

    /**
     * A live stream's start gets nothing at its head, where the server has no segment yet (see
     * ErrorFixerController#checkLiveStart): sent back to where it has some, the start of the one before the newest the server told of, or
     * of the second before where it stands.
     *
     * @param headMs where the newest segment begins (see LiveHeadWaits#getHeadPositionMs), -1 when not known
     * @return whether it was sent back
     */
    boolean goBackFromLiveHead(long headMs) {
        Video video = getVideo();
        long segmentMs = video != null ? getLiveSegmentDurationUs(video) / 1_000 : -1;

        if (getPlayer() == null || segmentMs <= 0) {
            return false;
        }

        long positionMs = getPlayer().getPositionMs();
        long backMs = positionMs - 2 * segmentMs;
        long targetMs = headMs >= 0 ? Math.min(headMs - segmentMs, backMs) : backMs;

        if (targetMs <= 0) {
            return false;
        }

        // Within the segment, its start is found below: the numbers are rounded
        getPlayer().setPositionMs(getLiveSegmentStartMs(video, targetMs + segmentMs / 2));

        // Not made on a stream its server plays at one position only (see LiveEdge#isRewindRefused)
        return getPlayer().getPositionMs() < positionMs;
    }

    /**
     * A live stream left near its head, or never played: joined at its live position. By the end of its window as saved, and by the one it
     * has now: one that slides (no DVR, or a limited one) can end before the place saved. KQJRZY6Y #8: left at 24:01:14 and opened the
     * next day, its window ending at 24:00:00, it was sent 74 s past its live end, and stood without a picture for 21 s.
     *
     * @param durationMs the end of its window as the player has it, 0 or less when not known
     */
    private boolean isAtLiveHead(@Nullable State state, long durationMs) {
        long headMs = Math.max(RESTORE_LIVE_BUFFER_MS, getLiveThreshold(durationMs));

        return state == null || state.positionMs <= 0 || state.durationMs - state.positionMs < headMs
                || durationMs > 0 && durationMs - state.positionMs < headMs;
    }

    /**
     * The play state of the video loaded, and the controls if it's paused. While blocked (see blockPlay), once the last block lets go.
     */
    @VisibleForTesting
    void restorePlayState() {
        if (!mPlayBlocks.isEmpty()) {
            mIsPlayStatePending = true;
            return;
        }

        if (getPlayer() == null) {
            return;
        }

        boolean playEnabled = isPlayEnabled();
        getPlayer().setPlayWhenReady(playEnabled);
        if (!getPlayer().isOverlayShown()) {
            getPlayer().showOverlay(!playEnabled);
        }
    }

    /**
     * How long the segments of the live stream are on its timeline: one begins every segment duration from its start, as the manifest made
     * of its formats has them (see SabrManifestParser#parseSegmentTemplate, DashManifestParser2#parseSegmentTemplate), anchored at the
     * server's head (see MediaItemFormatInfo#getStartSegmentTimeUs). Told with its formats (see VideoLoaderController#processFormatInfo).
     *
     * @param segmentDurationUs -1 when not known (e.g. a DASH or HLS URL's manifest)
     */
    void setLiveSegmentDurationUs(@Nullable String videoId, long segmentDurationUs) {
        mLiveSegmentsVideoId = videoId;
        mLiveSegmentDurationUs = segmentDurationUs;
        LiveEdge.setSegmentDurationMs(segmentDurationUs / 1_000);
    }

    /**
     * -1 when not known
     */
    private long getLiveSegmentDurationUs(Video video) {
        return video.videoId != null && video.videoId.equals(mLiveSegmentsVideoId) ? mLiveSegmentDurationUs : -1;
    }

    /**
     * The start of the live stream's segment that has the position, just past it (see LIVE_JOIN_PAST_SEGMENT_MS). The position itself
     * when the segments aren't known, or it's there already.
     */
    private long getLiveSegmentStartMs(Video video, long positionMs) {
        long segmentUs = getLiveSegmentDurationUs(video);

        if (segmentUs <= 0 || positionMs <= 0) {
            return positionMs;
        }

        // Rounded up to the ms: rounded down, it's in the segment before
        long startMs = (positionMs * 1_000 / segmentUs * segmentUs + 999) / 1_000 + LIVE_JOIN_PAST_SEGMENT_MS;

        return Math.min(startMs, positionMs);
    }

    /**
     * Where the live stream is joined at its live position: from the start of the segment that has it, when that's within
     * LIVE_JOIN_MAX_BACK_MS, rather than mid-segment. There the decoder first decoded every frame from the segment's keyframe to the
     * position, unseen: 0.3-3.7 s for 37-287 frames (6BX0H5B1's 17 head starts; X1VT1GQG and MN33MSW2, 16 of 20 joins, e.g. a segment
     * from 15:00.6 joined at 15:01.8, 72 frames in 402 ms). A resume's keyframe go-back can't do it: it goes back from 500 ms saved
     * (see KeyframeResume), more than most of these. The position as it is when the segments aren't known.
     * <p>
     * From the start of the next segment when its own is farther back: JHX5G8QQ w8eTbPpaY6M, joined 4.1 s into its segment, decoded 247
     * frames in 2.4 s of a 4.3 s start, PYFF31BJ c660thEPeeY 121 in 0.5 s, each 0.9 s before the next one's start.
     *
     * @param durationMs the end of its window (see #getLiveBuffer(long))
     */
    private long getLiveJoinMs(Video video, long positionMs, long durationMs) {
        long segmentUs = getLiveSegmentDurationUs(video);

        if (segmentUs <= 0 || positionMs <= 0) {
            return positionMs;
        }

        long segmentStartUs = positionMs * 1_000 / segmentUs * segmentUs;
        // Rounded up to the ms: rounded down, it's in the segment before
        long joinMs = (segmentStartUs + 999) / 1_000 + LIVE_JOIN_PAST_SEGMENT_MS;
        long backMs = positionMs - joinMs;

        if (backMs <= LIVE_JOIN_MAX_BACK_MS) {
            return backMs > 0 ? joinMs : positionMs;
        }

        long nextJoinMs = (segmentStartUs + segmentUs + 999) / 1_000 + LIVE_JOIN_PAST_SEGMENT_MS;
        long aheadMs = nextJoinMs - positionMs;
        // As near as the stream can be played (see LiveEdge#getBufferMs), with the buffer on streams off or lower than that
        long minBufferMs = LiveEdge.getChosenMs(getPlayerTweaksData().getLiveBufferMs()) < getLiveBuffer(durationMs)
                ? segmentUs / 1_000 - LIVE_JOIN_PAST_SEGMENT_MS : LIVE_JOIN_MIN_BUFFER_MS;

        return aheadMs > 0 && aheadMs <= LIVE_JOIN_MAX_AHEAD_MS && getLiveBuffer(durationMs) - aheadMs >= minBufferMs
                ? nextJoinMs : positionMs;
    }

    /**
     * A video's position, no later than a second before its end (as a stopped one is left, see VideoLoaderController): at its
     * length, past its media, the player doesn't get ready
     */
    private long getBeforeEndMs(long positionMs) {
        long lastMs = getPlayer().getDurationMs() - VideoLoaderController.STOP_BEFORE_END_MS;

        return lastMs > 0 && positionMs > lastMs ? lastMs : positionMs;
    }

    private void updateHistory() {
        Video video = getVideo();

        if (video == null || getPlayer() == null || !getPlayer().containsMedia() || !isHistoryUpdated(video)) {
            return;
        }

        MediaServiceManager.instance().updateHistory(video, Math.max(getPlayer().getPositionMs(), 3_000)); // 0 == fully watched
    }

    /**
     * YouTube is told where the video is
     */
    private boolean isHistoryUpdated(Video video) {
        return !mIncognito && !(video.isRemote && getRemoteControlData().isRemoteHistoryDisabled()) && !getGeneralData().isHistoryPaused();
    }

    /**
     * Restore position from description time code
     */
    private void restorePendingPosition() {
        if (getPlayer() == null || getVideo() == null) {
            return;
        }

        Video item = getVideo();

        if (item.pendingPosMs > 0) {
            getPlayer().setPositionMs(item.pendingPosMs);
            item.pendingPosMs = 0;

            // The user picked this position: don't jump back to the live edge on play
            if (item.isLive) {
                mIsRestoreActualLive = false;
            }
        }
    }

    private void restoreSpeedAndPositionIfNeeded() {
        if (getPlayer() == null || getVideo() == null) {
            return;
        }

        Video item = getVideo();

        boolean liveEnd = isLiveEnd();

        // Position: back to the live position from the end the playback caught up with. Not before the start has played:
        // restorePosition has just placed it, and each such seek cancelled the loads in flight (MD8RQZM2: 6 live starts with 2-3
        // seeks each). Nor with the live position at the end itself (the buffer on streams off, as it was before LiveEdge kept a segment
        // for it): the position was at the end again straight away, and each call sent it to the end as it was by then (2M1DY5CD
        // -BwLZBMKW4g: placed at the end at 0.74 s, sent there again 26 ms and 1.02 s later, the last cutting off its first media loads;
        // 4961 ms).
        if (liveEnd && mIsStartPlayed && getLiveBuffer() > LIVE_END_MS) {
            mIsSentBackFromEnd = true;
            getPlayer().setPositionMs(getPlayer().getDurationMs() - getLiveBuffer());
        }

        // Speed
        if (liveEnd || isMusicVideo()) {
            setForcedSpeed(1.0f);
        } else {
            State state = getStateService().getByVideoId(item.videoId);
            float speed = getPlayerData().getSpeed(item.channelId);
            float restored = state != null && getPlayerData().isSpeedPerVideoEnabled() ? state.speed :
                    getPlayerData().isAllSpeedEnabled() || item.channelId != null ? speed : 1.0f;

            // A live stream near its head (see LIVE_NEAR_HEAD_MS) plays no faster than it's made: faster, it reaches its head in seconds
            // and stalls there, at the bitrate times the speed meanwhile. W19QGGWQ #1: a 4K60 live stream opened 15 s behind its head
            // played at the saved 1.75x (456 of 540 frames dropped, 31.5 Mbps on a 5-12 Mbps line) and stalled 33 s behind its end; this
            // restore runs again at each of its minute-by-minute metadata loads. Played farther behind, it keeps its speed. Not saved as
            // the user's speed (see setForcedSpeed).
            // FIX (fork): with a 60 s buffer the join itself is past LIVE_NEAR_HEAD_MS
            boolean isNearHead = item.isLive && LiveEdge.isNearHead(getPlayer().getDurationMs(), getPlayer().getPositionMs(),
                    getPlayerTweaksData().getLiveBufferMs(), LIVE_NEAR_HEAD_MS);

            if (restored > 1.0f && isNearHead) {
                setForcedSpeed(1.0f);
            } else {
                getPlayer().setSpeed(restored);
            }
        }
    }

    /**
     * The player's speed for this video, the app's choice and not the user's: the speed they saved stays (see onSpeedChanged)
     */
    private void setForcedSpeed(float speed) {
        mIsSpeedForced = true;

        try {
            getPlayer().setSpeed(speed);
        } finally {
            mIsSpeedForced = false;
        }
    }

    /**
     * Blocks the play state restored at a load (see restorePlayState) for the owner, e.g. the AFR's hold for a mode switch, or lets go.
     * Each owner's block is its own: one let go doesn't end another's. The play state skipped meanwhile, and the controls with it, are
     * restored once the last lets go.<br/>
     * FIX: a reload during the AFR's pause with the video paused came back without the controls: the load skipped them while blocked,
     * and the AFR restored the play state only
     */
    public void blockPlay(String owner, boolean block) {
        if (block) {
            mPlayBlocks.add(owner);
        } else if (mPlayBlocks.remove(owner) && mPlayBlocks.isEmpty() && mIsPlayStatePending) {
            mIsPlayStatePending = false;
            restorePlayState();
        }
    }

    /**
     * Drops the owner's block without restoring a pending play state (e.g. when leaving the player or switching videos).
     */
    public void dropPlayBlock(String owner) {
        if (mPlayBlocks.remove(owner) && mPlayBlocks.isEmpty()) {
            mIsPlayStatePending = false;
        }
    }

    public boolean isPlayEnabled() {
        return mIsPlayEnabled;
    }

    public void setPlayEnabled(boolean isPlayEnabled) {
        Log.d(TAG, "setPlayEnabled %s", isPlayEnabled);
        mIsPlayEnabled = isPlayEnabled;
    }

    /**
     * The volume of the settings, with the video's normalization and the Shorts' half
     */
    public void restoreVolume() {
        mKeptVolume = Float.POSITIVE_INFINITY;
        restoreVolume(getVideo(), Float.POSITIVE_INFINITY);
    }

    /**
     * FIX (fork): as the video begins to load, its formats still to come: what the phone sets meanwhile is kept by #restoreState then, as
     * in a reload. It was lost in another video, or in a player made again.
     *
     * @param item not the player's yet (see PlaybackPresenter#onNewVideo)
     */
    void startVolume(Video item) {
        if (mRestoredVolume < 0 && !isEmbedPlayer()) {
            restoreVolume(item, mKeptVolume);
        }
    }

    /**
     * FIX (fork): a volume set lower for this video only (the volume keys, the phone) stays
     */
    private void applyVolumeLimit() {
        // Not set yet: the video's load does (see restoreState)
        if (getVideo() == null || getPlayer() == null || mRestoredVolume < 0) {
            return;
        }

        restoreVolume(getVideo(), getLoweredVolume());
    }

    private float getLoweredVolume() {
        SleepTimerController sleepTimer = getController(SleepTimerController.class);
        float volume = sleepTimer != null ? sleepTimer.getUnfadedVolume() : getPlayer().getVolume();
        boolean isLowered = mRestoredVolume >= 0 && volume < Math.min(mRestoredVolume, 1) - 0.005f;

        return isLowered ? volume : Float.POSITIVE_INFINITY;
    }

    /**
     * As it is now. What was kept stays while the player is a new one, whose volume isn't set yet.
     */
    private void keepVolume() {
        if (mRestoredVolume >= 0 && getPlayer() != null && !isEmbedPlayer()) {
            mKeptVolume = getLoweredVolume();
        }
    }

    private void forgetVolume() {
        mKeptVolume = Float.POSITIVE_INFINITY;
        mRestoredVolume = -1;
        SleepTimerController sleepTimer = getController(SleepTimerController.class);

        if (sleepTimer != null) {
            sleepTimer.forgetVolume();
        }
    }

    /**
     * @param lowered no louder than this
     */
    private void restoreVolume(@Nullable Video video, float lowered) {
        if (video == null || getPlayer() == null) {
            return;
        }

        mVolumeLimit = PlaybackRules.instance(getContext()).getVolumeLimit();
        float newVolume = getPlayerData().getPlayingVolume();

        if (getPlayerTweaksData().isPlayerAutoVolumeEnabled()) {
            //newVolume *= video.volume;
            //newVolume = video.volume;
            if (newVolume < 1f) {
                newVolume *= video.volume;
            } else {
                newVolume = video.volume;
            }
        }

        if (video.isShorts) {
            newVolume /= 2;
        }

        mRestoredVolume = newVolume;
        newVolume = Math.min(newVolume, lowered);

        SleepTimerController sleepTimer = getController(SleepTimerController.class);

        getPlayer().setVolume(sleepTimer != null ? sleepTimer.fade(newVolume) : newVolume);
    }

    private void restorePitch() {
        if (getPlayer() == null) {
            return;
        }

        getPlayer().setPitch(getPlayerData().getPitch());
    }

    private void restoreFormats() {
        restoreVideoFormat();
        restoreAudioFormat();
        // We don't know yet do we really need a subs.
        // NOTE: Some subs can hang the app.
        restoreSubtitleFormat();
    }

    private void showHideScreensaver(boolean show) {
        ScreensaverManager screensaverManager = getScreensaverManager();

        // Card previews without their sound shouldn't keep the screen on. One with its sound is watched as the player is
        if (screensaverManager == null || isEmbedMuted()) {
            return;
        }

        if (show) {
            screensaverManager.enableChecked();
            mIsPreviewHoldingScreen = false;
        } else {
            screensaverManager.disableChecked();
            mIsPreviewHoldingScreen = isEmbedPlayer();
        }
    }

    /**
     * A card's preview with its sound held the screen on while it played (see showHideScreensaver). Stopped before its end with no
     * key pressed (e.g. its row is loaded again), nothing lets go of it: no pause or end comes, and its card mutes it first (see
     * ModernVideoCard#stopPreview), so those wouldn't be taken for one that holds it. The screen stayed on till the next key press.
     */
    private void releasePreviewScreenHold() {
        if (!mIsPreviewHoldingScreen) {
            return;
        }

        mIsPreviewHoldingScreen = false;
        ScreensaverManager screensaverManager = getScreensaverManager();

        if (screensaverManager != null) {
            screensaverManager.enableChecked();
        }
    }

    private boolean isMusicVideo() {
        if (getVideo() == null) {
            return false;
        }

        Video item = getVideo();
        return item.belongsToMusic();
    }

    //private void setPositionMs(long positionMs) {
    //    boolean samePositions = Math.abs(positionMs - getPlayer().getPositionMs()) < BEGIN_THRESHOLD_MS;
    //    if (!samePositions) {
    //        getPlayer().setPositionMs(positionMs);
    //    }
    //}

    private void syncWithNotifications() {
        Video video = getVideo();

        if (video == null) {
            return;
        }

        if (getGeneralData().isHideWatchedFromNotificationsEnabled()) { // remove any watched length
            MediaServiceManager.instance().hideNotification(video);
        }
    }

    /**
     * Watched past {@link #WATCH_LATER_WATCHED_PERCENT} in this playback, the video leaves the account's Watch later while the
     * setting is on (see GeneralData#isRemoveWatchedFromWatchLaterEnabled), wherever it's played from (#91). Once a playback:
     * the position is saved at each tick, seek, play end and release. Not a live stream, whose window's end is where it plays, nor
     * incognito. Not sent when the list the app keeps fresh hasn't it (see WatchLaterManager#isListKnown).
     */
    private void syncWithWatchLater() {
        Video video = getVideo();

        // Its progress is this playback's once the player has it and knows its length (see savePosition), the card's before. Left
        // before its length is known (e.g. at once), it's saved as watched to its end.
        if (video == null || video.videoId == null || video.isLive || mIncognito || getPlayer() == null || !getPlayer().containsMedia()
                || getPlayer().getDurationMs() <= 0 || video.percentWatched <= WATCH_LATER_WATCHED_PERCENT || video.videoId.equals(mRemovedFromWatchLaterId)
                || !getGeneralData().isRemoveWatchedFromWatchLaterEnabled()) {
            return;
        }

        WatchLaterManager watchLater = WatchLaterManager.instance(getContext());

        if (watchLater.isListKnown() && !watchLater.isInWatchLater(video.videoId)) {
            return;
        }

        mRemovedFromWatchLaterId = video.videoId;
        removeFromWatchLater(video);
    }

    /**
     * Sends the removal of the watched video from Watch later (see syncWithWatchLater)
     */
    @VisibleForTesting
    void removeFromWatchLater(Video video) {
        // Signed out, nothing is sent. The failure is logged.
        MediaServiceManager.instance().addRemoveFromWatchLaterPlaylist(video, false, error -> {});
    }

    private boolean isLiveEnd() {
        if (getPlayer() == null || getVideo() == null || !getVideo().isLive) {
            return false;
        }

        return getPlayer().getDurationMs() - getPlayer().getPositionMs() <= LIVE_END_MS;
    }

    private long getLiveThreshold() {
        return getLiveThreshold(getPlayer() != null ? getPlayer().getDurationMs() : -1);
    }

    private long getLiveThreshold(long durationMs) {
        return LiveEdge.getThresholdMs(getPlayerTweaksData().getLiveBufferMs(), durationMs);
    }

    private long getLiveBuffer() {
        return getLiveBuffer(getPlayer() != null ? getPlayer().getDurationMs() : -1);
    }

    /**
     * FIX (fork): of a window told by the stream's formats: the player's is the source's before it, or none, till its tracks are known
     * (see placeLiveStart)
     */
    private long getLiveBuffer(long durationMs) {
        return LiveEdge.getBufferMs(getPlayerTweaksData().getLiveBufferMs(), durationMs);
    }

    private boolean isMutedEmbed() {
        return isEmbedPlayer() && getPlayer() != null && Helpers.floatEquals(getPlayer().getVolume(), 0);
    }

    private boolean isBeginEmbed() {
        return isEmbedPlayer() && System.currentTimeMillis() - mNewVideoTimeMs <= EMBED_THRESHOLD_MS &&
                getPlayer() != null && getPlayer().getPositionMs() < getPlayer().getDurationMs();
    }

    private boolean seekToActualLivePosition() {
        if (getPlayer() != null && isBehindActualLive()) {
            getPlayer().setPositionMs(getPlayer().getDurationMs() - getLiveBuffer());
            mIsRestoreActualLive = true;
            return true;
        } else {
            return false;
        }
    }

    /**
     * Back toward the live position after the playback fell behind (buffered or paused), within what's loaded: the live position by
     * the clock may not exist yet (a broadcaster behind real time), and seeking past what's loaded buffers again
     */
    private void restoreActualLivePosition() {
        if (getPlayer() == null) {
            return;
        }

        long targetMs = Math.min(getPlayer().getDurationMs() - getLiveBuffer(), getPlayer().getBufferedPositionMs() - LIVE_RESTORE_MARGIN_MS);

        if (targetMs - getPlayer().getPositionMs() >= LIVE_RESTORE_MIN_GAIN_MS) {
            mIsRestoringActualLive = true;
            getPlayer().setPositionMs(targetMs);
        }
    }

    /**
     * The live stream stalled (see LiveBufferController): back to the live position of the buffer it has now, at the start of a segment.
     * Not when it's that far behind already.
     */
    void goBackToLiveBuffer() {
        if (getPlayer() == null || getVideo() == null) {
            return;
        }

        long targetMs = getLiveSegmentStartMs(getVideo(), getPlayer().getDurationMs() - getLiveBuffer());

        if (targetMs > 0 && getPlayer().getPositionMs() - targetMs >= LIVE_END_MS) {
            getPlayer().setPositionMs(targetMs);
        }
    }

    /**
     * Once each time it was
     */
    boolean takeSentBackFromEnd() {
        boolean result = mIsSentBackFromEnd;
        mIsSentBackFromEnd = false;

        return result;
    }

    private boolean isRestoreActualLive() {
        return mIsRestoreActualLive != null && mIsRestoreActualLive && isBehindActualLive();
    }

    private void setRestoreActualLive() {
        if (mIsRestoreActualLive == null) {
            mIsRestoreActualLive = isInsideActualLive();
        }
    }

    private boolean isBehindActualLive() {
        return getVideo() != null && getPlayer() != null && getVideo().isLive
                && LiveEdge.isBehind(getPlayer().getDurationMs(), getPlayer().getPositionMs(), getPlayerTweaksData().getLiveBufferMs());
    }

    private boolean isInsideActualLive() {
        return getVideo() != null && getPlayer() != null && getVideo().isLive && (getPlayer().getDurationMs() - getPlayer().getPositionMs() < Math.max(RESTORE_LIVE_BUFFER_MS, getLiveThreshold()));
    }
}
