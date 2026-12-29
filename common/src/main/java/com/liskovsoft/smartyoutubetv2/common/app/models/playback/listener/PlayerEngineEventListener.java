package com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener;

import android.net.Uri;

import androidx.annotation.Nullable;

import com.google.android.exoplayer2.ExoPlaybackException;
import com.google.android.exoplayer2.source.sabr.parser.exceptions.SabrProtocolError;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlayerFailure;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TrackSelectorManager;

public interface PlayerEngineEventListener {
    /**
     * The error occurred loading data
     */
    int ERROR_TYPE_SOURCE = ExoPlaybackException.TYPE_SOURCE;
    /**
     * The error occurred in a renderer.
     */
    int ERROR_TYPE_RENDERER = ExoPlaybackException.TYPE_RENDERER;
    /**
     * The error was an unexpected
     */
    int ERROR_TYPE_UNEXPECTED = ExoPlaybackException.TYPE_UNEXPECTED;
    /**
     * The error occurred in a remote component.
     */
    int ERROR_TYPE_REMOTE = ExoPlaybackException.TYPE_REMOTE;
    /**
     * The error was an {@link OutOfMemoryError}.
     */
    int ERROR_TYPE_OUT_OF_MEMORY = ExoPlaybackException.TYPE_OUT_OF_MEMORY;
    int RENDERER_INDEX_UNKNOWN = TrackSelectorManager.RENDERER_INDEX_UNKNOWN;
    int RENDERER_INDEX_VIDEO = TrackSelectorManager.RENDERER_INDEX_VIDEO;
    int RENDERER_INDEX_AUDIO = TrackSelectorManager.RENDERER_INDEX_AUDIO;
    int RENDERER_INDEX_SUBTITLE = TrackSelectorManager.RENDERER_INDEX_SUBTITLE;
    void onPlay();
    void onPause();
    void onPlayEnd();
    void onBuffering();
    void onSeekEnd();
    void onSeekPositionChanged(long positionMs);
    void onSpeedChanged(float speed);
    void onSourceChanged(Video item);
    void onVideoLoaded(Video item);
    void onEngineInitialized();
    void onEngineReleased();
    void onEngineError(int type, int rendererIndex, Throwable error);
    /**
     * The video's formats were fetched again and their streams swapped in while it played (see SabrSessionRefresher)
     */
    void onStreamsRefreshed(MediaItemFormatInfo formatInfo);
    /**
     * The playback goes wrong without an error (see PlaybackHealth's kinds, e.g. stalls again and again): a fix adds its actions to
     * the failure, recorded after (see ErrorFixerController#onHealthFailure). Nothing by default.
     */
    default void onHealthFailure(String kind, PlayerFailure failure) {
        // NOP
    }
    /**
     * The first video frame of the tracks played is shown (see AnalyticsListener#onRenderedFirstFrame). Nothing by default.
     */
    default void onVideoFrameRendered() {
        // NOP
    }
    /**
     * A live stream's segments answer 404 on both tracks, and none loaded since, for a while (see LiveSegmentsGone): a fix adds its
     * actions to the 404's failure, recorded after (see ErrorFixerController#onLiveSegmentsGone). Nothing by default.
     */
    default void onLiveSegmentsGone(PlayerFailure failure) {
        // NOP
    }
    /**
     * A subtitle segment's server refused it or failed (HTTP 429, 500, 502, 503 or 504): ExoPlayer retries it every few seconds till a
     * seek or a pick makes it fatal (EQ82C19S: 219 requests, 5BNBH1NN: 108 and 5 reloads). A fix adds its actions to the failure,
     * recorded after (see ErrorFixerController#onSubtitleLoadError). Nothing by default.
     *
     * @param responseCode the HTTP code
     * @param uri the refused request's: its server (e.g. www.youtube.com) for the user's message, and whether it was YouTube's
     *            translation (see SubtitleLoads#isTranslated). Null when not known.
     */
    default void onSubtitleLoadError(PlayerFailure failure, int responseCode, @Nullable Uri uri) {
        // NOP
    }
    /**
     * A media segment's server refused it (HTTP 401 or 403), and it isn't asked again (see DashDefaultLoadErrorHandlingPolicy): the
     * player plays what it has buffered, then fails with it. A fix picked now adds its actions to the failure, recorded after (see
     * ErrorFixerController#onMediaRefused). Nothing by default.
     */
    default void onMediaRefused(PlayerFailure failure) {
        // NOP
    }
    /**
     * SABR's server refused a media request with an error of its own (see SabrProtocolError), and it isn't sent again: as onMediaRefused,
     * the player fails with it once it has played what it buffered (see ErrorFixerController#onSabrRefused). Nothing by default.
     */
    default void onSabrRefused(SabrProtocolError error) {
        // NOP
    }
    /**
     * The device decodes none of the video's formats: its sound plays with no picture (see TrackSelectorManager#hasNoPlayableVideo).
     * Once a source. Nothing by default.
     *
     * @param isLocked some of them would be tried with every format unlocked (see PlayerTweaksData#isAllFormatsUnlocked)
     */
    default void onNoPlayableVideo(boolean isLocked) {
        // NOP
    }
    void onTrackChanged(FormatItem track);
    void onTrackSelected(FormatItem track);
}
