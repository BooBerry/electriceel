package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

/**
 * Whether the clock of a start moves. It's the AudioTrack's playhead, and the picture waits for it: a track whose output doesn't take its
 * sound keeps the first frame on the screen with the media loaded. DMXQ7KWJ #7, #38, the sound on Bluetooth and 56-58 s buffered: the
 * playhead moved 20-40 ms in 4.5 s, then went on by itself at 5.0 s, and 40 ms in 5 s, then the user left after 7 s with the clock never
 * having moved; the next video had sound. The track is made again, once a start (see ExoPlayerController#rebuildSound), and how long
 * after it the clock moved is told with the start (see VideoStarts#onFrames), as that isn't proven to wake such an output.
 */
public final class StartClock {
    /**
     * The clock stood still this long while it played: over the 2.1 s an output takes to begin at times (see PlaybackHealth#isSwitchWait)
     */
    @VisibleForTesting
    static final long STILL_MS = 2_500;
    /**
     * Moved less than this, the position and the playhead stand still: a track's first buffers, 20-40 ms of them above
     */
    @VisibleForTesting
    static final long MOVED_MS = 110;
    /**
     * Of the video's media loaded ahead: the clock has something to play
     */
    private static final long LOADED_MS = 1_000;

    private boolean mIsWaiting;
    private long mPositionMs = -1;
    private long mLastPlayingMs = -1;
    private long mStillMs;
    /**
     * Of this start, or of the one before till this one plays: a start left sooner than its first 10 s is told after the next is prepared
     */
    @Nullable
    private Rebuild mRebuild;
    private boolean mIsRebuildOfBefore;
    /**
     * When the sound of this start began (see #takeSoundAtMs), till it's taken: -1 for not known
     */
    private long mSoundAtMs = -1;

    /**
     * The sound made again for a start's clock that stood still
     */
    public static final class Rebuild {
        @Nullable
        private final String videoId;
        private final long atMs;
        /**
         * How long the clock had stood still
         */
        public final long afterMs;
        /**
         * How long after it the clock moved, -1 when it hasn't
         */
        public long movedAfterMs = -1;

        private Rebuild(@Nullable String videoId, long atMs, long afterMs) {
            this.videoId = videoId;
            this.atMs = atMs;
            this.afterMs = afterMs;
        }
    }

    /**
     * A source is prepared: another start
     */
    public void onPrepare() {
        mIsWaiting = true;
        mPositionMs = -1;
        mLastPlayingMs = -1;
        mStillMs = 0;
        mSoundAtMs = -1;
        mIsRebuildOfBefore = mRebuild != null;
    }

    /**
     * @return the clock hasn't moved for STILL_MS of this start: its sound is to be made again now. Once a start.
     */
    public boolean onSample(PlaybackHealth.Sample sample) {
        if (!mIsWaiting) {
            return false;
        }

        // Buffering, paused or with no sound: the clock has nothing to go by
        if (!sample.isPlaying || !sample.hasAudio) {
            mLastPlayingMs = -1;
            mStillMs = 0;
            return false;
        }

        long elapsedMs = mLastPlayingMs >= 0 ? sample.nowMs - mLastPlayingMs : 0;
        long movedMs = mPositionMs >= 0 ? sample.positionMs - mPositionMs : 0;
        mLastPlayingMs = sample.nowMs;

        // The first one that plays, a seek since, or no sample for a while
        if (mPositionMs < 0 || movedMs < -MOVED_MS || movedMs > 2 * elapsedMs + PlaybackHealth.MAX_TICK_GAP_MS
                || elapsedMs > PlaybackHealth.MAX_TICK_GAP_MS) {
            mPositionMs = sample.positionMs;
            mStillMs = 0;
            return false;
        }

        if (mIsRebuildOfBefore) {
            mIsRebuildOfBefore = false;
            mRebuild = null;
        }

        // A live stream's position moves with its window: told by the playhead alone, when it's known
        boolean isStill = sample.audioPlayheadMs < MOVED_MS && (sample.isLive ? sample.audioPlayheadMs >= 0 : movedMs < MOVED_MS);

        if (!isStill) {
            mIsWaiting = false;

            // The playhead counts from where the sound began, whenever it's looked at: a seek or a rebuild since starts it over
            if (sample.audioPlayheadMs >= 0) {
                mSoundAtMs = sample.nowMs - sample.audioPlayheadMs;
            }

            if (mRebuild != null) {
                mRebuild.movedAfterMs = sample.nowMs - mRebuild.atMs;
            }

            return false;
        }

        mStillMs += elapsedMs;

        if (mRebuild != null || mStillMs < STILL_MS || sample.videoBufferedAheadMs < LOADED_MS) {
            return false;
        }

        mRebuild = new Rebuild(sample.videoId, sample.nowMs, mStillMs);

        return true;
    }

    /**
     * When the start's sound began to leave the output, in the samples' time: once, when it's known, -1 otherwise. An output that
     * begins its stream late (e.g. a Bluetooth speaker, whose own stream no app is told of) shows here.
     */
    public long takeSoundAtMs() {
        long result = mSoundAtMs;
        mSoundAtMs = -1;

        return result;
    }

    /**
     * The sound made again in the video's start, null when it wasn't
     */
    @Nullable
    public Rebuild getRebuild(@Nullable String videoId) {
        return mRebuild != null && videoId != null && videoId.equals(mRebuild.videoId) ? mRebuild : null;
    }
}
