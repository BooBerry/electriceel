package com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager;

import androidx.annotation.Nullable;

import com.liskovsoft.mediaserviceinterfaces.data.EndScreenItem;
import com.liskovsoft.mediaserviceinterfaces.data.InfoCardItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.SeekBarHeatmap;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.SeekBarSegment;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.ChatReceiver;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.VideoStart;

import java.util.List;

public interface PlayerUI {
    int BUTTON_OFF = 0;
    int BUTTON_ON = 1;
    int BUTTON_DISABLED = -1;
    void updateSuggestions(VideoGroup group);
    void removeSuggestions(VideoGroup group);
    int getSuggestionsIndex(VideoGroup group);
    VideoGroup getSuggestionsByIndex(int index);
    void focusSuggestedItem(int index);
    void focusSuggestedItem(Video video);
    void resetSuggestedPosition();
    boolean isSuggestionsEmpty();
    void clearSuggestions();
    void showOverlay(boolean show);
    boolean isOverlayShown();
    void showSuggestions(boolean show);
    boolean isSuggestionsShown();
    void showControls(boolean show);
    boolean isControlsShown();
    /**
     * Whether the controls on the screen are the seek bar and its preview alone: the rest leave while the arrows seek, till up or
     * down brings them back. Once a seek ends they hide after a timeout of their own (see PlayerData#getSeekUiHideTimeoutMs).
     */
    default boolean isSeekUiShown() {
        return false;
    }
    int getButtonState(int buttonId);
    void setButtonState(int buttonId, int buttonState);
    /**
     * The avatar of the video's channel, the first two of a collaboration's channels as a group. Empty or null: the plain icon.
     */
    void setChannelIcons(List<String> iconUrls);
    void setSeekPreviewTitle(String title);
    void setNextTitle(Video nextVideo);
    void showDebugInfo(boolean show);
    /**
     * Where the time of the video's start went, as a graph (see VideoStarts). Null hides it.
     */
    void showStartGraph(@Nullable VideoStart start);
    void showSubtitles(boolean show);
    void loadStoryboard();
    /**
     * Sharper seek previews in place of loadStoryboard's, once the video plays: they take a request of their own. Once per video,
     * however often it's called.
     */
    void loadLargeStoryboard();
    void setTitle(String title);
    /**
     * Shows the title in place of the video's, kept when the video's details are set again (e.g. its metadata came, see
     * PlaybackView#setVideo), till it's let go with null, which shows the video's again. E.g. why the video stopped (see
     * ErrorFixerController#stopRefusedVideo): set as a plain title, the reload's metadata put the video's back moments later.
     */
    default void holdTitle(@Nullable String title) {
        if (title != null) {
            setTitle(title);
        }
    }
    /**
     * The line of a video yet to start (e.g. "Starts in 5 hours · today at 21:15"), before its own second line, kept when the video's
     * details are set again (see PlaybackView#setVideo), till it's let go with null (see UpcomingCountdown)
     */
    default void setWaitingText(@Nullable CharSequence text) {
    }
    void showProgressBar(boolean show);
    void setSeekBarSegments(List<SeekBarSegment> segments);
    /**
     * YouTube's "Most replayed" graph over the seek bar of the video playing (see SeekBarHeatmap). Null takes it away.
     */
    default void setSeekBarHeatmap(@Nullable SeekBarHeatmap heatmap) {
    }
    /**
     * The cards of the end screen on the screen now (see EndScreenController). Null hides them.
     */
    void setEndScreen(@Nullable List<EndScreenItem> items);
    /**
     * The card whose teaser is on the screen now (see InfoCardController). Null hides it.
     */
    void setInfoCard(@Nullable InfoCardItem item);
    /**
     * Whether the teaser set (see setInfoCard) can be seen now: not while the controls hide it, or in PIP
     */
    boolean isInfoCardShown();
    void updateEndingTime();
    /**
     * Whether the top right corner clocks (the clock and the ending time, those turned on) of the video playing show and hide with
     * the controls, by the clocks button till the next video (see PlayerUIController). Each video starts with the setting (see
     * PlayerClockData).
     */
    void setCornerClocksAutoHide(boolean autoHide);
    void setChatReceiver(ChatReceiver chatReceiver);
}
