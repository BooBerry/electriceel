package com.liskovsoft.smartyoutubetv2.tv.ui.dialogs.other;

import android.content.Context;
import androidx.preference.ListPreference;

import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.BusyState;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * A radio list with entries that are greyed out and can't be chosen, notes, a line of text, labels and separators that group the
 * entries, and entries with a spinner while their work runs (see LeanbackListPreferenceDialogFragment.AdapterSingle)
 */
public class RadioListPreference extends ListPreference {
    private final Set<String> mDisabled = new HashSet<>(); // entry values
    private final Set<String> mNotes = new HashSet<>(); // entry values shown as a line of text
    private final Set<String> mLabels = new HashSet<>(); // entry values shown as the title of the entries below them
    private final Set<String> mSeparators = new HashSet<>(); // entry values shown as a line between entries
    private final Map<String, BusyState> mBusyStates = new HashMap<>(); // entry values with a spinner while their state is busy
    private CharSequence mSummary;

    public RadioListPreference(Context context) {
        super(context);
    }

    @Override
    public void setSummary(CharSequence summary) {
        mSummary = summary; // Before super: it notifies the change, and a rebind reads getSummary()
        super.setSummary(summary);
    }

    /**
     * The summary as set. ListPreference runs it through String.format, so a value shown as the summary
     * (the modern skin's lists) with a % in it, such as the volume's "100%", threw while its row was bound
     * and the rows after it never showed.
     */
    @Override
    public CharSequence getSummary() {
        return mSummary;
    }

    public void setDisabled(String entryValue) {
        mDisabled.add(entryValue);
    }

    public boolean isDisabled(String entryValue) {
        return mDisabled.contains(entryValue);
    }

    /**
     * Only a line of text: it has no radio button and can't be focused or chosen (e.g. why the HDR formats are missing)
     */
    public void setNote(String entryValue) {
        mNotes.add(entryValue);
    }

    public boolean isNote(String entryValue) {
        return mNotes.contains(entryValue);
    }

    /**
     * Only the title of the entries below it (e.g. Local and Remote in Settings → System → Screenshots): the row of a checked list's
     * label (see DependentListPreference#setLabel). It has no radio button and can't be focused or chosen.
     */
    public void setLabel(String entryValue) {
        mLabels.add(entryValue);
    }

    public boolean isLabel(String entryValue) {
        return mLabels.contains(entryValue);
    }

    /**
     * Only a line between the entries above and below it: the row of a checked list's separator (see
     * DependentListPreference#setSeparator). It can't be focused or chosen.
     */
    public void setSeparator(String entryValue) {
        mSeparators.add(entryValue);
    }

    public boolean isSeparator(String entryValue) {
        return mSeparators.contains(entryValue);
    }

    /**
     * A spinner at the end of the entry's row while the state is busy, e.g. "Subtitles disabled" while subtitles are looked for
     * (see OptionItem#getBusyState). Its room is kept while it isn't.
     */
    public void setBusyState(String entryValue, BusyState state) {
        mBusyStates.put(entryValue, state);
    }

    /**
     * Null for an entry without a spinner
     */
    public BusyState getBusyState(String entryValue) {
        return mBusyStates.get(entryValue);
    }
}
