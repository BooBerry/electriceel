package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import com.google.android.exoplayer2.LoadControl;
import com.google.android.exoplayer2.Renderer;
import com.google.android.exoplayer2.source.TrackGroupArray;
import com.google.android.exoplayer2.trackselection.TrackSelectionArray;
import com.google.android.exoplayer2.upstream.Allocator;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.LoadHolds;

/**
 * The player's load control, whose decisions not to load are told to the timing of video starts (see LoadHolds). A source that loads to
 * be prepared always loads till its tracks are selected (see #shouldContinueLoading).
 */
final class TimedLoadControl implements LoadControl {
    private final LoadControl mLoadControl;
    /**
     * Since the player was prepared or stopped: the tracks were selected, so the byte target is the buffer's (see
     * DefaultLoadControl#onTracksSelected)
     */
    private volatile boolean mIsTracksSelected;

    TimedLoadControl(LoadControl loadControl) {
        mLoadControl = loadControl;
    }

    @Override
    public void onPrepared() {
        mIsTracksSelected = false;
        mLoadControl.onPrepared();
        LoadHolds.onPrepared();
    }

    @Override
    public void onTracksSelected(Renderer[] renderers, TrackGroupArray trackGroups, TrackSelectionArray trackSelections) {
        mLoadControl.onTracksSelected(renderers, trackGroups, trackSelections);
        mIsTracksSelected = true;
    }

    @Override
    public void onStopped() {
        mIsTracksSelected = false;
        mLoadControl.onStopped();
    }

    @Override
    public void onReleased() {
        mIsTracksSelected = false;
        mLoadControl.onReleased();
    }

    @Override
    public Allocator getAllocator() {
        return mLoadControl.getAllocator();
    }

    @Override
    public long getBackBufferDurationUs() {
        return mLoadControl.getBackBufferDurationUs();
    }

    @Override
    public boolean retainBackBufferFromKeyframe() {
        return mLoadControl.retainBackBufferFromKeyframe();
    }

    @Override
    public boolean shouldContinueLoading(long bufferedDurationUs, float playbackSpeed) {
        boolean isLoading = mLoadControl.shouldContinueLoading(bufferedDurationUs, playbackSpeed);

        // Asked before the tracks are selected, the source still preparing: DefaultLoadControl's byte target is 0 till they are (see
        // DefaultLoadControl#reset), reached at 0 bytes, and the high buffers put the bytes before the time (see
        // ExoPlayerInitializer#applyByteLimit), so it says no. A DASH or SABR source is prepared without loading, an HLS one loads
        // its first segment to learn its tracks: with the high-bitrate HLS merged in (dash+hls), it never was. 20TP218P: four starts
        // after its playlists loaded, "loading held, buffered 0.0 s, 0 MB" for 11-59 s each, none played.
        if (!isLoading && !mIsTracksSelected) {
            isLoading = true;
        }
        LoadHolds.onDecision(isLoading, bufferedDurationUs, mLoadControl.getAllocator().getTotalBytesAllocated());

        return isLoading;
    }

    @Override
    public boolean shouldStartPlayback(long bufferedDurationUs, float playbackSpeed, boolean rebuffering) {
        return mLoadControl.shouldStartPlayback(bufferedDurationUs, playbackSpeed, rebuffering);
    }
}
