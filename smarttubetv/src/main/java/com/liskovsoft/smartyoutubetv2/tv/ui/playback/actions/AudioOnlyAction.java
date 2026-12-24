package com.liskovsoft.smartyoutubetv2.tv.ui.playback.actions;

import android.content.Context;

import com.liskovsoft.smartyoutubetv2.tv.R;

/**
 * Turns the video track off and on for every video: its formats aren't downloaded while it's off (see PlayerUIController#applyAudioOnly).
 * On: audio only.
 */
public class AudioOnlyAction extends TwoStateAction {
    public AudioOnlyAction(Context context) {
        // Nothing on a long press
        super(context, R.id.action_audio_only, R.drawable.action_audio_only, false);

        String label = context.getString(R.string.option_background_playback_only_audio);
        String[] labels = new String[2];
        // Note, labels denote the action taken when clicked
        labels[INDEX_OFF] = label;
        labels[INDEX_ON] = label;
        setLabels(labels);
    }
}
