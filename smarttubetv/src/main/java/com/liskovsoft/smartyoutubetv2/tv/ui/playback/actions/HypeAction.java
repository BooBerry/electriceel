package com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions;

import android.content.Context;
import androidx.core.content.ContextCompat;
import androidx.leanback.widget.Action;
import com.liskovsoft.smartyoutubetv2.tv.R;

/**
 * Hypes the video playing, once confirmed (see HypePresenter)
 */
public class HypeAction extends Action {
    public HypeAction(Context context) {
        super(R.id.action_hype);

        setIcon(ContextCompat.getDrawable(context, R.drawable.action_hype));
        setLabel1(context.getString(R.string.hype));
    }
}
