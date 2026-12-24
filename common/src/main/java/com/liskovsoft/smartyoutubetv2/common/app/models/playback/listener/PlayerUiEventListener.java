package com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener;

import com.liskovsoft.mediaserviceinterfaces.data.EndScreenItem;
import com.liskovsoft.mediaserviceinterfaces.data.InfoCardItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;

public interface PlayerUiEventListener {
    void onSuggestionItemClicked(Video item);
    /**
     * A card of the end screen the creator put over the video (see EndScreenController)
     */
    void onEndScreenItemClicked(EndScreenItem item);
    /**
     * A card the creator put partway through the video, its teaser picked (see InfoCardController)
     */
    void onInfoCardClicked(InfoCardItem item);
    void onSuggestionItemLongClicked(Video item);
    void onScrollEnd(Video item);
    /**
     * Moving toward the end of a row. Its next page is loaded before it's needed, without the loading bar.
     */
    void onScrollNearEnd(Video item);
    boolean onPreviousClicked();
    boolean onNextClicked();
    /**
     * The live indicator clicked (#135): a live stream behind its live position goes to it, as Next does. Unlike Next, at the live
     * position it does nothing, it never opens the next video.
     */
    default void onLiveClicked() {
    }
    void onPlayClicked();
    void onPauseClicked();
    boolean onKeyDown(int keyCode);
    void onButtonClicked(int buttonId, int buttonState);
    void onButtonLongClicked(int buttonId, int buttonState);
    void onControlsShown(boolean shown);
    /**
     * The seek bar and its preview alone (see PlayerUI#isSeekUiShown) came or went, or a seek with them ended: the controls hide
     * after the timeout of what's on the screen now, counted from here
     */
    default void onSeekUiChanged() {
    }
}
