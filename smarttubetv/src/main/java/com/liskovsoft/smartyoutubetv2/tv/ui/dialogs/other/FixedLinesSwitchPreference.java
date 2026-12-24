package com.liskovsoft.smartyoutubetv2.tv.ui.dialogs.other;

import android.content.Context;
import android.text.TextUtils;
import android.widget.TextView;

import androidx.preference.PreferenceViewHolder;
import androidx.preference.SwitchPreference;

/**
 * A switch whose description takes exactly a number of lines, cut with "…" past them: the row keeps its height whatever the
 * text, so the rows below it never move when the text changes, e.g. a status (see OptionItem.setSummaryLines)
 */
public class FixedLinesSwitchPreference extends SwitchPreference {
    private final int mLines;

    public FixedLinesSwitchPreference(Context context, int lines) {
        super(context);
        mLines = lines;
    }

    @Override
    public void onBindViewHolder(PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);

        TextView summary = (TextView) holder.findViewById(android.R.id.summary);

        if (summary != null) {
            summary.setMinLines(mLines);
            summary.setMaxLines(mLines);
            summary.setEllipsize(TextUtils.TruncateAt.END);
        }
    }
}
