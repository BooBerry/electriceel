package com.liskovsoft.smartyoutubetv2.tv.ui.modern.common;

import android.widget.ImageView;

import com.liskovsoft.smartyoutubetv2.tv.R;

/**
 * The Videos/Shorts toggle (modern_kind_toggle): the kind a grid shows, its videos or its shorts, by its icon. On the main screen (see
 * BrowsePresenter.toggleKind) and on a playlist's screen (see ChannelUploadsPresenter.toggleKind).
 */
public final class ModernKindToggle {
    private ModernKindToggle() {
    }

    /**
     * The kind the grid shows, by its icon. Its name only for what reads the screen aloud.
     */
    public static void show(ImageView toggle, boolean isShorts) {
        toggle.setImageResource(isShorts ? R.drawable.modern_ic_shorts : R.drawable.modern_ic_smart_display);
        toggle.setContentDescription(toggle.getContext().getString(isShorts ? R.string.header_shorts : R.string.context_menu_videos));
    }
}
