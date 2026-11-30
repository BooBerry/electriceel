package com.liskovsoft.smartyoutubetv2.common.utils;

import android.text.InputType;
import android.widget.EditText;
import androidx.annotation.VisibleForTesting;
import com.liskovsoft.smartyoutubetv2.common.prefs.SearchData;

/**
 * The keyboard's corrections and suggestions while a search is typed: off by default (Settings, Search), in every search field
 * alike — the search screen, the channel search, the channels filter and the settings search
 */
public final class TypingCorrection {
    /**
     * Text that filters a list, without suggestions: the keyboard doesn't correct words, and keeps its mic for voice typing.<br/>
     * Gboard for Android TV (16.1, on a Shield) ignores textNoSuggestions alone: it corrected "teh" to "the" on the space. It
     * doesn't correct in a filter, and shows the mic there (it shows suggestions as the text is typed, applying none). Not a
     * visible password: no keyboard corrects in one either, but they drop the mic in a password field.
     */
    @VisibleForTesting
    static final int OFF_INPUT_TYPE = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_FILTER
            | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;

    private TypingCorrection() {
    }

    /**
     * Turns the keyboard's corrections off in a search field, unless the search setting keeps them
     */
    public static void applySearchSetting(EditText field) {
        if (SearchData.instance(field.getContext()).isTypingCorrectionDisabled()) {
            turnOff(field);
        }
    }

    /**
     * Before the field has the keyboard: the keyboard reads the type when it opens. Only what the keyboard is told changes.
     */
    public static void turnOff(EditText field) {
        field.setRawInputType(OFF_INPUT_TYPE);
    }
}
