package com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions;

import android.content.Context;

import com.liskovsoft.smartyoutubetv2.tv.R;

/**
 * Hides the top right corner clocks (the clock and the ending time) for the video playing. On: hidden.
 */
public class ClocksAction extends TwoStateAction {
    public ClocksAction(Context context) {
        // Nothing on a long press
        super(context, R.id.action_clocks, R.drawable.action_clocks, false);

        String[] labels = new String[2];
        // Note, labels denote the action taken when clicked
        labels[INDEX_OFF] = context.getString(R.string.action_hide_clocks);
        labels[INDEX_ON] = context.getString(R.string.action_show_clocks);
        setLabels(labels);
    }
}
