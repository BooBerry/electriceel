package com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager;

import androidx.annotation.Nullable;
import com.google.android.exoplayer2.text.Subtitle;
import com.google.android.exoplayer2.video.VideoFrameRateHint;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.CensoredWords.Range;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.DisplayLimit;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;

import java.io.InputStream;
import java.util.List;

public interface PlayerEngine extends PlayerConstants {
    void openSabr(MediaItemFormatInfo formatInfo);
    /**
     * The streams of the SABR video playing, fetched again before they expire: played on with, without a new source
     *
     * @return whether they were put in use (see ExoPlayerController#refreshSabr)
     */
    default boolean refreshSabr(MediaItemFormatInfo formatInfo) {
        return false;
    }
    void openDash(MediaItemFormatInfo formatInfo);
    void openDash(InputStream dashManifest);
    void openDashUrl(String dashManifestUrl);
    void openHlsUrl(String hlsPlaylistUrl);
    void openUrlList(List<String> urlList);
    void openMerged(MediaItemFormatInfo formatInfo, String hlsPlaylistUrl);
    void openMerged(InputStream dashManifest, String hlsPlaylistUrl);
    long getPositionMs();
    void setPositionMs(long positionMs);
    /**
     * A resume's position: played from the keyframe before it (see ExoPlayerController#setResumePositionMs)
     */
    default void setResumePositionMs(long positionMs) {
        setPositionMs(positionMs);
    }
    /**
     * Where the source being opened begins, told as it's changed (see PlayerEventListener#onSourceChanged): its first request is for the
     * media there (see ExoPlayerController#placeStart). Sent there again once its tracks are known, nothing moves.
     *
     * @param isResume as setResumePositionMs's, else as setPositionMs's
     */
    default void setStartPositionMs(long positionMs, boolean isResume) {
    }
    /**
     * A seek to the position would go back on a live stream that can't be rewound: setPositionMs doesn't make it (see
     * ExoPlayerController#isRewindRefused). For a seek the user asked for, to say why nothing moved.
     */
    default boolean isRewindRefused(long positionMs) {
        return false;
    }
    long getDurationMs();
    /**
     * Up to where the media is loaded: a seek before it plays at once
     */
    long getBufferedPositionMs();
    void setPlayWhenReady(boolean play);
    boolean getPlayWhenReady();
    /**
     * Pauses (if playing) and shows the next frame
     */
    void nextFrame();
    boolean isPlaying();
    boolean isLoading();
    List<FormatItem> getVideoFormats();
    /**
     * The video has formats in HDR that getVideoFormats leaves out, as the device can't play them in HDR, and none it shows
     */
    boolean hasHiddenHdrFormats();
    /**
     * The kind of format the next videos don't start at, as it dropped frames on the display, smaller than it (see DisplayLimit)
     *
     * @param limit null for none
     */
    default void setDisplayLimit(@Nullable DisplayLimit limit) {
    }
    List<FormatItem> getAudioFormats();
    List<FormatItem> getSubtitleFormats();
    void setFormat(FormatItem option);
    FormatItem getVideoFormat();
    FormatItem getAudioFormat();
    FormatItem getSubtitleFormat();
    boolean isEngineInitialized();
    void restartEngine();
    void reloadPlayback();
    void blockEngine(boolean block);
    boolean isEngineBlocked();
    boolean isInPIPMode();
    boolean containsMedia();
    void setSpeed(float speed);
    float getSpeed();
    void setPitch(float pitch);
    float getPitch();
    void setVolume(float volume);
    float getVolume();
    /**
     * Mutes the sound during the ranges of the video that's open. Opening another video drops them.
     */
    void setMuteRanges(List<Range> ranges);
    /**
     * A second subtitle file shown under the first subtitles (see SecondSubtitles), null for none: one of the video that's open.
     * Kept till another is set.
     */
    void setSecondSubtitles(@Nullable Subtitle subtitle);
    void setResizeMode(int mode);
    int getResizeMode();
    void setZoomPercents(int percents);
    void setAspectRatio(float ratio);
    void setRotationAngle(int angle);
    void setVideoFlipEnabled(boolean enabled);
    void setVideoGravity(int gravity);
    /**
     * The frame rate the video surface tells the display it plays at (see VideoFrameRateHint), null for none. Kept for the players
     * created after, till the player is released.
     */
    default void setVideoFrameRateHint(@Nullable VideoFrameRateHint hint) {
        // NOP
    }
}
