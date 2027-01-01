package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.C;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.BasePlayerController;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.Connections;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.FormatAttempts;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.LiveHeadWaits;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.LoadErrors;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlayerFailure;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import java.util.Locale;

/**
 * FIX (fork): the stalls of a live stream near its live position. Stalled again, it's played farther behind (Live stream buffer on Auto
 * only, see LiveEdge#raise), and a longer stall tells whose it is: the stream's, whose server says its next segment isn't there yet, or
 * the loads'. After ErrorFixerController, whose FormatAttempts tells a stall from a seek's or a start's buffering.
 */
public class LiveBufferController extends BasePlayerController {
    /**
     * A second stall this soon after the first raises the buffer
     */
    @VisibleForTesting
    static final long STALL_AGAIN_MS = 2 * 60_000;
    /**
     * A stall this long tells its cause. When it's the stream's, no buffer would have bridged it: it doesn't count for the buffer.
     */
    @VisibleForTesting
    static final long TELL_MS = 8_000;
    /**
     * A wait for the next segment that ended this long ago still counts: the next request is on its way
     */
    private static final long WAIT_MARGIN_MS = 1_000;
    private static final long CONNECTION_ERROR_WINDOW_MS = 30_000;
    private static final long STUCK_CONNECTION_MS = 5_000;
    /**
     * For the stats overlay (see #getStalls)
     */
    private static volatile String sStalls;
    private final Runnable mTellCause = this::tellCause;
    private String mVideoId;
    private long mStallSinceMs = -1;
    /**
     * When the stall that counts for the buffer began, -1 for none
     */
    private long mCountedStallMs = -1;
    private int mStalls;
    private boolean mIsUserSought;
    private boolean mIsStreamTold;
    private boolean mIsLoadingTold;
    private boolean mIsAdBreak;

    /**
     * Of the stream opened last: how many times it stalled, and the last one's cause and length, e.g. "2 / stream late, 4.2s", "3 / slow
     * loading, 6.0s", "1 / ad break, 90.0s". Null for none.
     */
    @Nullable
    public static String getStalls() {
        return sStalls;
    }

    @Override
    public void onNewVideo(Video item) {
        // A card's preview: the live stream left in the background goes on with its buffer, and isn't told as new then
        if (isEmbedPlayer()) {
            return;
        }

        // A reload goes on with the buffer it had
        if (item != null && Helpers.equals(item.videoId, mVideoId)) {
            return;
        }

        mVideoId = item != null ? item.videoId : null;
        dropStall();
        mCountedStallMs = -1;
        mStalls = 0;
        mIsUserSought = false;
        mIsStreamTold = false;
        mIsLoadingTold = false;
        sStalls = null;
        LiveEdge.resetRaised();
    }

    @Override
    public void onBuffering() {
        VideoStateController stateController = getController(VideoStateController.class);
        // It played to the end of its window and was sent back, which FormatAttempts takes for a seek
        boolean isEndReached = stateController != null && stateController.takeSentBackFromEnd() && !mIsUserSought;
        Video video = getVideo();

        if (mStallSinceMs >= 0 || getPlayer() == null || video == null || !video.isLive || video.isLiveEnd || isEmbedPlayer()
                || !isEndReached && !isStalling()) {
            return;
        }

        mStallSinceMs = SystemClock.elapsedRealtime();
        Utils.postDelayed(mTellCause, TELL_MS);

        // Its server holds it: no buffer bridges that
        if (isAdBreak()) {
            return;
        }

        long bufferMs = getPlayerTweaksData().getLiveBufferMs();

        // Far behind live, its segments are there already
        if (bufferMs != LiveEdge.AUTO_BUFFER || LiveEdge.isBehind(getPlayer().getDurationMs(), getPlayer().getPositionMs(), bufferMs)) {
            return;
        }

        // The line doesn't keep up with the quality: that's lowered (see ErrorFixerController), farther back it would stall the same.
        // At the head its loads only come as fast as the stream is made, which reads as slow too.
        if (isLoadingKnown() && !isSegmentWaited(mStallSinceMs - WAIT_MARGIN_MS, mStallSinceMs) && isTooSlow()) {
            return;
        }

        if (mCountedStallMs >= 0 && mStallSinceMs - mCountedStallMs <= STALL_AGAIN_MS) {
            mCountedStallMs = -1;
            raiseBuffer(stateController);
        } else {
            mCountedStallMs = mStallSinceMs;
        }
    }

    @Override
    public void onPlay() {
        mIsUserSought = false;
        endStall();
    }

    @Override
    public void onPause() {
        dropStall();
    }

    @Override
    public void onSeekPositionChanged(long positionMs) {
        mIsUserSought = true;
        dropStall();
    }

    @Override
    public void onSourceChanged(Video item) {
        endStall(); // a reload for it
    }

    @Override
    public void onEngineReleased() {
        dropStall();
    }

    @Override
    public void onFinish() {
        dropStall();
    }

    /**
     * The live stream's server says its next segment isn't there yet: its broadcaster or YouTube is late, not the loads. SABR's servers
     * only tell it. Of the track the picture (or, with the video off, the sound) waits for: the other one may be at the head while this
     * one's loads are slow.
     */
    @VisibleForTesting
    boolean isStreamLate() {
        long nowMs = SystemClock.elapsedRealtime();

        return isSegmentWaited(nowMs - WAIT_MARGIN_MS, nowMs) && !isConnectionFailing();
    }

    private void raiseBuffer(@Nullable VideoStateController stateController) {
        long durationMs = getPlayer().getDurationMs();

        // Played at one position only (see LiveEdge#isRewindRefused): its server keeps it there
        if (getPlayer().isRewindRefused(getPlayer().getPositionMs() - 1_000) || !LiveEdge.raise(durationMs)) {
            return;
        }

        MessageHelpers.showLongMessage(getContext(), getContext().getString(R.string.msg_live_buffer_raised,
                LiveEdge.getBufferMs(LiveEdge.AUTO_BUFFER, durationMs) / 1_000));
        VideoLoaderController loaderController = getController(VideoLoaderController.class);

        // A reload asked for joins it there
        if (stateController != null && (loaderController == null || !loaderController.isFixPending())) {
            stateController.goBackToLiveBuffer();
        }
    }

    private void tellCause() {
        Video video = getVideo();

        if (mStallSinceMs < 0 || getPlayer() == null || !getPlayer().getPlayWhenReady() || getPlayer().isPlaying()
                || video == null || video.isLiveEnd) {
            return;
        }

        if (isAdBreak()) {
            mCountedStallMs = -1; // told by ErrorFixerController
        } else if (isStreamLate()) {
            // Too long for any buffer
            mCountedStallMs = -1;

            if (!mIsStreamTold) {
                mIsStreamTold = true;
                MessageHelpers.showLongMessage(getContext(), R.string.msg_live_stream_late);
                ErrorFixerController fixerController = getController(ErrorFixerController.class);

                if (fixerController != null) {
                    fixerController.onLiveHeadWaitTold(video);
                }
            }
        } else if (isLoadingKnown() && !mIsLoadingTold) {
            mIsLoadingTold = true;
            // Too slow for the quality (it's lowered for it, see ErrorFixerController), or loads that hang
            MessageHelpers.showLongMessage(getContext(),
                    isTooSlow() ? R.string.msg_live_too_slow : R.string.msg_live_slow_loading);
        }
    }

    private void endStall() {
        if (mStallSinceMs < 0) {
            return;
        }

        // As it began: the player may wait at the head to fill its buffer after any stall
        String cause = isAdBreak() ? "ad break, " : isSegmentWaited(mStallSinceMs - WAIT_MARGIN_MS, mStallSinceMs + WAIT_MARGIN_MS) ? "stream late, "
                : isLoadingKnown() ? "slow loading, " : "";
        mStalls++;
        sStalls = String.format(Locale.US, "%d / %s%.1fs", mStalls, cause, (SystemClock.elapsedRealtime() - mStallSinceMs) / 1_000f);
        dropStall();
    }

    private void dropStall() {
        mStallSinceMs = -1;
        mIsAdBreak = false;
        Utils.removeCallbacks(mTellCause);
    }

    /**
     * Once in the stall: the hold isn't known any more as it ends (see LiveAdHolds#clear)
     */
    private boolean isAdBreak() {
        ErrorFixerController fixerController = getController(ErrorFixerController.class);
        mIsAdBreak |= fixerController != null && fixerController.isHeldForAdBreak();

        return mIsAdBreak;
    }

    private boolean isSegmentWaited(long fromMs, long toMs) {
        return LiveHeadWaits.isWaitedWithin(getPlayerData().isVideoOff() ? C.TRACK_TYPE_AUDIO : C.TRACK_TYPE_VIDEO, fromMs, toMs);
    }

    /**
     * Its server would have told that the segment isn't there yet, or its loads failed
     */
    private boolean isLoadingKnown() {
        VideoLoaderController loaderController = getController(VideoLoaderController.class);

        return isConnectionFailing()
                || loaderController != null && PlayerFailure.PROTOCOL_SABR.equals(loaderController.getFormatProtocol());
    }

    private static boolean isConnectionFailing() {
        return LoadErrors.hasConnectionErrorWithin(CONNECTION_ERROR_WINDOW_MS)
                || Connections.getStuckConnection(STUCK_CONNECTION_MS) != null;
    }

    @VisibleForTesting
    boolean isStalling() {
        return FormatAttempts.isStalling();
    }

    @VisibleForTesting
    boolean isTooSlow() {
        return FormatAttempts.isTooSlow();
    }
}
