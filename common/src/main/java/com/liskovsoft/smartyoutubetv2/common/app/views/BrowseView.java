package com.liskovsoft.smartyoutubetv2.common.app.views;

import androidx.annotation.Nullable;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.errors.ErrorFragmentData;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;

public interface BrowseView {
    void addSection(int index, BrowseSection section);
    void removeSection(BrowseSection category);
    void removeAllSections();
    void selectSection(int index, boolean focusOnContent);
    void updateSection(VideoGroup group);
    void updateSection(SettingsGroup group);
    void clearSection(BrowseSection section);
    void selectSectionItem(int index);
    void selectSectionItem(Video item);
    void showError(ErrorFragmentData data);
    void showProgressBar(boolean show);
    boolean isProgressBarShowing();
    void focusOnContent();
    boolean isEmpty();
    /**
     * Runs the action once the cards of the section's rows just given (see updateSection) show: they're hidden till all their thumbnails
     * are in or failed. Never when the section goes first, or isn't one of rows.
     */
    void runWhenCardsShown(BrowseSection section, Runnable action);
    void updateBadge();
    /**
     * The search of the section shown (e.g. History or Subscriptions) whose results are shown in place of its cards, null when its cards
     * are (see BrowsePresenter.searchSection)
     */
    void setSectionSearchQuery(@Nullable String query);
    /**
     * The section shown is made again for its type (e.g. the grid of shorts of the Videos/Shorts toggle, see BrowsePresenter.toggleKind),
     * which loads it
     */
    void recreateSection(BrowseSection section);
    /**
     * The Videos/Shorts toggle of the section shown: the kind it shows, or its place kept on a section without it (see
     * BrowsePresenter.hasKindToggle)
     */
    void updateKindToggle();
    /**
     * The uploads beside the channels of Channels are of the kind of its Videos/Shorts toggle (see BrowsePresenter.toggleKind): the
     * cards of shorts as the Shorts section has them, or of videos, from now on and when the section is made again. Emptied: the
     * presenter loads the uploads of the kind. The channels stay as they are.
     */
    void setChannelUploadsKind(boolean isShorts);
}
