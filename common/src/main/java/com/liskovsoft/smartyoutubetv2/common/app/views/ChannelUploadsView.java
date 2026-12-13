package com.liskovsoft.smartyoutubetv2.common.app.views;

import androidx.annotation.Nullable;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;

public interface ChannelUploadsView {
    void update(VideoGroup videoGroup);
    void showProgressBar(boolean show);
    void clear();
    /**
     * The selected card, -1 without one
     */
    int getPosition();
    /**
     * Selects the card, once it's there
     */
    void setPosition(int index);
    /**
     * A playlist that can be searched is shown (see ChannelUploadsPresenter.canSearch)
     */
    void setSearchEnabled(boolean enabled);
    /**
     * The search whose results are shown, or null when the playlist is
     */
    void setSearchQuery(@Nullable String query);
    /**
     * The Videos/Shorts toggle of the playlist shown (see ChannelUploadsPresenter.hasKindToggle), and the kind it shows: its shorts
     * as the Shorts section shows them. Without one (e.g. the uploads of a channel), its videos as they are.
     */
    void setKind(boolean hasToggle, boolean isShorts);
}
