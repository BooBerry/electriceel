package com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;

// is paused, position, tracks (audio, video, subs), codecs, aspect, speed
// title, subtitle (description), subscribed/liked nums, published date, toggle buttons, simple buttons
public interface PlayerManager extends PlayerEngine, PlayerUI {
    void setVideo(Video item);
    Video getVideo();
    void finish();
    void finishReally();
    void showBackground(String url);
    void showBackgroundColor(int colorResId);
    void resetPlayerState();
    /**
     * The next reset (see #resetPlayerState) releases the video decoder as well, not kept for the next source: a reload after a stall
     * (see VideoLoaderController#reloadVideo). Nothing for a player that keeps none.
     */
    default void releaseVideoDecoderOnReset() {
    }
    boolean isEmbed();
    /**
     * A card's preview played without its sound: it doesn't keep the screen on. One with its sound does, as the player does.
     */
    boolean isEmbedMuted();
}
