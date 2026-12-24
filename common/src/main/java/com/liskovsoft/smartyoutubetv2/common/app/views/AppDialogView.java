package com.liskovsoft.smartyoutubetv2.common.app.views;

import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;

import java.util.List;

public interface AppDialogView {
    void show(List<OptionCategory> categories, CharSequence title, boolean isExpandable, boolean isTransparent, boolean isOverlay, int id);
    void finish();
    void goBack();
    void clearBackstack();
    boolean canGoBack();
    boolean isShown();
    boolean isTransparent();
    boolean isOverlay();
    boolean isPaused();
    /**
     * A page of the modern skins (see ModernDialogPageView), not a side panel
     */
    boolean isPage();
    int getViewId();
    /**
     * The shown items' states changed (see OptionItem.setSelected): the rows shown take them, in place, the focus where it is
     */
    void refreshStates();

    /**
     * The list of the category is the one shown, on top (e.g. the subtitles of the video, see PlayerUIController#onSubtitlesFound):
     * not when another list was opened over it, or Back left it
     */
    default boolean isListShown(OptionCategory category) {
        return false;
    }
}
