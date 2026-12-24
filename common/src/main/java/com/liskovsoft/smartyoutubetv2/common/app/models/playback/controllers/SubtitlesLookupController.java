package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.mediaserviceinterfaces.data.MediaSubtitle;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.BasePlayerController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.BusyState;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.VideoStart;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;
import com.liskovsoft.youtubeapi.videoinfo.V2.VideoInfoService;

import java.util.List;

import io.reactivex.Observable;
import io.reactivex.disposables.Disposable;

/**
 * Asks VISIONOS for the subtitles of a video whose client's answer had none at all (see MediaItemService#getSubtitlesObserve): TV
 * leaves out the captions of some videos, e.g. UyZ2OXwtpI0's styled ones (#174), and the player listed only "Subtitles disabled".
 * <br/>
 * Till VISIONOS has answered, "Subtitles disabled" is tentative: its rows in the subtitle lists show a spinner (see getBusyState).
 * Found, the video is loaded again with them, where it was (see VideoStart#REASON_SUBTITLES_FOUND), the spinner on till the player
 * has them; a subtitle list shown then is shown again with them (see PlayerUIController#onSubtitlesFound). The video's later loads
 * (e.g. the error fixer's reloads) take them at once, with no request.
 */
public class SubtitlesLookupController extends BasePlayerController {
    private static final String TAG = SubtitlesLookupController.class.getSimpleName();
    /**
     * How long the subtitles found serve the loads of the video: their URLs expired 7 h after VISIONOS's answer, the streams 6 h
     * after (2026-12-09). Past that, they're asked for again.
     */
    @VisibleForTesting
    static final long FOUND_MAX_AGE_MS = 6 * 60 * 60 * 1_000L;
    private final BusyState mBusyState = new BusyState();
    private String mVideoId;
    /**
     * Of mVideoId, VISIONOS's: null while not known (not asked yet, asked, or the request failed), empty for none
     */
    @Nullable
    private List<MediaSubtitle> mFound;
    /**
     * When mFound came, elapsed realtime
     */
    private long mFoundMs;
    /**
     * The load of the video running was given mFound (see onFormatInfo): the spinner till the player has them (see onVideoLoaded)
     */
    private boolean mIsLoadPending;
    /**
     * The load running has loaded (see onVideoLoaded): its position is in place (see VideoStateController#onVideoLoaded)
     */
    private boolean mIsLoaded;
    /**
     * Found before the load running had loaded: it's loaded again with them once it has (see onVideoLoaded). A reload before that
     * kept the position the player had before the start's own (UyZ2OXwtpI0&t=10 went on from 0:05, its answer came 0.44 s in).
     */
    private boolean mIsReloadDue;
    private Disposable mLookupAction;

    /**
     * On while it isn't known yet whether the video has subtitles its client's answer left out: "Subtitles disabled" is tentative
     * (see PlayerUIController#onSubtitleLongClicked). One for every video: off while none is looked for.
     */
    public BusyState getBusyState() {
        return mBusyState;
    }

    /**
     * Call before the player opens the video: the subtitles found before are put in its format info, or asked for
     *
     * @param client the name of the client the formats came from (see VideoLoaderController#getClientName), null when not known
     */
    public void onFormatInfo(Video video, MediaItemFormatInfo formatInfo, @Nullable String client) {
        if (!Helpers.equals(mVideoId, video.videoId)) {
            reset(video.videoId);
        }

        mIsLoadPending = false;
        mIsLoaded = false;
        // This load takes the ones found, if any (see below)
        mIsReloadDue = false;

        // Put in by a load before (the format info cached is fetched again, see FormatInfoWrapper): looked at as its client gave it
        if (mFound != null && formatInfo.getSubtitles() == mFound) {
            formatInfo.setSubtitles(null);
        }

        if (!isLookupNeeded(formatInfo, client)) {
            // Its client's answer has them (e.g. VISIONOS's own), or there's no video to show them with
            RxHelper.disposeActions(mLookupAction);
            mBusyState.setBusy(false);
            return;
        }

        if (mFound != null && !isFresh(mFoundMs, SystemClock.elapsedRealtime())) {
            mFound = null;
        }

        if (mFound != null) {
            if (!mFound.isEmpty()) {
                formatInfo.setSubtitles(mFound);
                mIsLoadPending = true;
            }

            mBusyState.setBusy(mIsLoadPending);
            return;
        }

        // Before it's asked: an answer that's there at once (e.g. cached) turns it off
        mBusyState.setBusy(true);

        // Still asking (e.g. the error fixer reloaded the video meanwhile): its answer serves this load
        if (!RxHelper.isAnyActionRunning(mLookupAction)) {
            lookUp(video.videoId);
        }
    }

    @Override
    public void onNewVideo(Video item) {
        if (item == null) {
            return;
        }

        // Another video: the spinner isn't left on in its lists till its formats come
        if (!Helpers.equals(item.videoId, mVideoId)) {
            reset(null);
            return;
        }

        // The same video loaded again (e.g. the error fixer's reload): subtitles found meanwhile are its load's (see onFormatInfo),
        // not a reload of their own
        mIsLoaded = false;
    }

    @Override
    public void onVideoLoaded(Video item) {
        if (item == null || !Helpers.equals(item.videoId, mVideoId)) {
            return;
        }

        mIsLoaded = true;

        if (mIsReloadDue) {
            mIsReloadDue = false;

            if (!reloadVideo()) {
                mBusyState.setBusy(false);
            }

            return;
        }

        if (!mIsLoadPending) {
            return;
        }

        mIsLoadPending = false;
        mBusyState.setBusy(false);
        notifySubtitlesFound();
    }

    @Override
    public void onEngineReleased() {
        // The video's next load asks again, unless they're known by then
        RxHelper.disposeActions(mLookupAction);
        mIsLoadPending = false;
        mIsLoaded = false;
        mIsReloadDue = false;
        mBusyState.setBusy(false);
    }

    /**
     * The client's answer had no captions at all (see MediaItemFormatInfo#getSubtitles), and the player shows subtitles with what
     * it plays: not a live stream's (YouTube doesn't list its captions) nor the URL list's (a single file). Not when the client is
     * the one asked: its answer is the one there would be.
     */
    @VisibleForTesting
    static boolean isLookupNeeded(MediaItemFormatInfo formatInfo, @Nullable String client) {
        return formatInfo.getSubtitles() == null && !formatInfo.isUnplayable() && !formatInfo.isLive()
                && (formatInfo.containsSabrFormats() || formatInfo.containsDashFormats())
                && !VideoInfoService.SUBTITLES_CLIENT.name().equals(client);
    }

    /**
     * @param foundMs when they came, elapsed realtime
     */
    @VisibleForTesting
    static boolean isFresh(long foundMs, long nowMs) {
        return nowMs - foundMs < FOUND_MAX_AGE_MS;
    }

    private void lookUp(String videoId) {
        Log.d(TAG, "%s: no captions in the answer, asking %s", videoId, VideoInfoService.SUBTITLES_CLIENT);

        mLookupAction = getSubtitlesObserve(videoId)
                .subscribe(subtitles -> onLookupDone(videoId, subtitles), error -> {
                    Log.e(TAG, "%s: can't look up the subtitles: %s", videoId, ErrorMessages.describe(error));
                    onLookupDone(videoId, null);
                });
    }

    /**
     * @param subtitles null when the request failed: not kept, the video's next load asks again
     */
    private void onLookupDone(String videoId, @Nullable List<MediaSubtitle> subtitles) {
        if (!Helpers.equals(videoId, mVideoId)) {
            return;
        }

        if (subtitles == null) {
            mBusyState.setBusy(false);
            return;
        }

        mFound = subtitles;
        mFoundMs = SystemClock.elapsedRealtime();
        Log.d(TAG, "%s: %s subtitles from %s", videoId, subtitles.size(), VideoInfoService.SUBTITLES_CLIENT);

        if (subtitles.isEmpty()) {
            mBusyState.setBusy(false);
            return;
        }

        // The player has the tracks of the source it opened: one with them is opened where the video is (see onFormatInfo), once
        // the load running has its position
        if (!mIsLoaded) {
            mIsReloadDue = true;
        } else if (!reloadVideo()) {
            mBusyState.setBusy(false);
        }
    }

    /**
     * VISIONOS's subtitles of the video (see MediaItemService#getSubtitlesObserve)
     */
    @VisibleForTesting
    protected Observable<List<MediaSubtitle>> getSubtitlesObserve(String videoId) {
        return getMediaItemService().getSubtitlesObserve(videoId);
    }

    /**
     * The video loaded again, with the subtitles found (see onFormatInfo)
     *
     * @return false when there's no player to load it
     */
    @VisibleForTesting
    protected boolean reloadVideo() {
        VideoLoaderController loader = getController(VideoLoaderController.class);

        if (loader == null || getPlayer() == null) {
            return false;
        }

        loader.reloadVideo(0, VideoStart.REASON_SUBTITLES_FOUND);

        return true;
    }

    /**
     * The player has the subtitles found: a subtitle list shown is shown again with them (see PlayerUIController#onSubtitlesFound)
     */
    @VisibleForTesting
    protected void notifySubtitlesFound() {
        PlayerUIController uiController = getController(PlayerUIController.class);

        if (uiController != null) {
            uiController.onSubtitlesFound();
        }
    }

    private void reset(@Nullable String videoId) {
        RxHelper.disposeActions(mLookupAction);
        mVideoId = videoId;
        mFound = null;
        mFoundMs = 0;
        mIsLoadPending = false;
        mIsLoaded = false;
        mIsReloadDue = false;
        mBusyState.setBusy(false);
    }
}
