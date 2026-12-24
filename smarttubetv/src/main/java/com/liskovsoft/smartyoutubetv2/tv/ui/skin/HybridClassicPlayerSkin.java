package com.liskovsoft.smartyoutubetv2.tv.ui.skin;

import android.app.Activity;

import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData;
import com.liskovsoft.smartyoutubetv2.tv.R;

/**
 * The hybrid skin with the player of the classic one (its controls and layout)
 */
public class HybridClassicPlayerSkin extends HybridSkin {
    @Override
    public int getId() {
        return MainUIData.SKIN_HYBRID_CLASSIC_PLAYER;
    }

    @Override
    public int getLookId() {
        return MainUIData.SKIN_HYBRID; // the same screens, only the player differs
    }

    @Override
    public int getNameResId() {
        return R.string.skin_hybrid_classic_player;
    }

    @Override
    public Class<? extends Activity> resolve(Class<?> viewClass, Class<? extends Activity> classic) {
        return viewClass == PlaybackView.class ? classic : super.resolve(viewClass, classic);
    }

    @Override
    public boolean hasModernPlayer() {
        return false; // the classic one (see resolve)
    }
}
