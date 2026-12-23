package com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions;

import android.content.Context;
import android.graphics.drawable.Drawable;
import androidx.core.content.ContextCompat;
import androidx.leanback.widget.Action;
import com.liskovsoft.smartyoutubetv2.tv.R;

/**
 * Picks SABR or DASH for the video playing, the one it plays with checked (see HQDialogController#onStreamTypeClicked)
 */
public class StreamTypeAction extends Action {
    public StreamTypeAction(Context context) {
        super(R.id.action_stream_type);
        Drawable uncoloredDrawable = ContextCompat.getDrawable(context, R.drawable.action_stream_type);

        setIcon(uncoloredDrawable);
        setLabel1(context.getString(R.string.player_stream_type));
    }
}
