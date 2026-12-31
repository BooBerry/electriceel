package com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions;

import android.content.Context;
import android.graphics.drawable.Drawable;
import androidx.core.content.ContextCompat;
import androidx.leanback.widget.Action;
import com.liskovsoft.smartyoutubetv2.tv.R;

/**
 * The audio options of the video playing and the next ones (see HQDialogController#onAudioClicked)
 */
public class AudioAction extends Action {
    public AudioAction(Context context) {
        super(R.id.action_audio);
        Drawable uncoloredDrawable = ContextCompat.getDrawable(context, R.drawable.action_audio);

        setIcon(uncoloredDrawable);
        setLabel1(context.getString(R.string.settings_audio));
    }
}
