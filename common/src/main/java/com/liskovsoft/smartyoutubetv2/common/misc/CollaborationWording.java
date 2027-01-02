package com.liskovsoft.smartyoutubetv2.common.misc;

import androidx.annotation.Nullable;

import com.liskovsoft.googlecommon.common.locale.LocaleManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * How YouTube writes the channels of a collaboration on its card, in the language it's asked in: "X and Y" in English, "X und Y" in
 * German. As TV's search had the same cards in each language (2027-01-01). Of more channels only the first is named: "X and 2 more",
 * after the same word in most languages.<br/>
 * Only the language in use is looked for: " a " joins the names in Czech, and is a part of many English ones.
 */
final class CollaborationWording {
    private static final String NAME = "%s";
    private static final char NO_BREAK_SPACE = '\u00a0';
    private static final String RIGHT_TO_LEFT_START = "\u202b"; // before the names in a right-to-left language
    private static final CollaborationWording ENGLISH = new CollaborationWording("%s and %s");
    // The language, with the region or the script where it has its own -> the wording
    private static final Map<String, CollaborationWording> WORDINGS = new HashMap<>();

    static {
        add("%s i %s", "hr", "pl", "ca", "bs", "sr-Latn");
        add("%s и %s", "ru", "sr", "bg", "mk");
        add("%s і %s", "uk", "be");
        add("%s og %s", "nb", "no", "nn", "da", "is");
        add("%s och %s", "sv");
        add("%s ja %s", "et", "fi");
        add("%s y %s", "es");
        add("%s e %s", "pt", "it", "gl");
        add("%s și %s", "ro", "mo");
        add("%s et %s", "fr");
        add("%s en %s", "nl", "af");
        add("%s und %s", "de");
        add("%s a %s", "cs", "sk");
        add("%s in %s", "sl");
        add("%s és %s", "hu");
        add("%s un %s", "lv");
        add("%s ir %s", "lt");
        add("%s dhe %s", "sq");
        add("%s eta %s", "eu");
        add("%s και %s", "el");
        add("%s და %s", "ka");
        add("%s և %s", "hy");
        add("%s ve %s", "tr");
        add("%s və %s", "az");
        add("%s va %s", "uz");
        add("%s және %s", "kk");
        add("%s жана %s", "ky");
        add("%s ба %s", "mn");
        add("%s و%s", "ar");
        add("%s و %s", "fa");
        add("%s اور %s", "ur");
        add("%s ו-%s", "he", "iw");
        add("%s और %s", "hi");
        add("%s আৰু %s", "as");
        add("%s এবং %s", "bn");
        add("%s અને %s", "gu");
        add("%s ಮತ್ತು %s", "kn");
        add("%s, %s എന്നിവ", "ml");
        add("%s आणि %s", "mr");
        add("%s र %s", "ne");
        add("%s ଏବଂ %s", "or");
        add("%s ਅਤੇ %s", "pa");
        add("%s සහ %s", "si");
        add("%s மற்றும் %s", "ta");
        add("%s, %s", "te");
        add("%s และ %s", "th");
        add("%s ແລະ %s", "lo");
        add("%s និង %s", "km");
        add("%s နှင့် %s", "my");
        add("%s và %s", "vi");
        add("%s dan %s", "id", "in", "ms");
        add("%s at %s", "fil", "tl");
        add("%s na %s", "sw");
        add("I-%s ne-%s", "zu");
        add("%s እና %s", "am");
        add("%s和%s", "zh");
        add("「%s」及「%s」", "zh-HK");
        add("%s、%s", "ja");
        add("%s 및 %s", "ko");

        // Another word than a pair's
        addMore("%s ու ևս %s", "hy");
        addMore("%s ועוד %s", "he", "iw");
        addMore("%s以及另外%s", "zh");
        addMore("「%s」及另外%s", "zh-HK");
        addMore("%s 외 %s", "ko");
        addMore("%s และอีก %s", "th");
        addMore("%s, மேலும் %s", "ta");
        addMore("%s എന്നതും മറ്റ് %s", "ml");
        addMore("I-%s nokunye okungu-%s", "zu");
    }

    private final String mStart;
    private final String mSeparator;
    private final String mEnd;
    private CollaborationWording mMore; // of three channels or more, null when it's the same

    private CollaborationWording(String pattern) {
        int first = pattern.indexOf(NAME);
        int second = pattern.lastIndexOf(NAME);
        mStart = pattern.substring(0, first);
        mSeparator = pattern.substring(first + NAME.length(), second);
        mEnd = pattern.substring(second + NAME.length());
    }

    private static void add(String pattern, String... languages) {
        CollaborationWording wording = new CollaborationWording(pattern);

        for (String language : languages) {
            WORDINGS.put(language, wording);
        }
    }

    /**
     * Each of them has its own wording of a pair
     */
    private static void addMore(String pattern, String... languages) {
        CollaborationWording more = new CollaborationWording(pattern);

        for (String language : languages) {
            WORDINGS.get(language).mMore = more;
        }
    }

    /**
     * Of the language YouTube is asked in now
     */
    static CollaborationWording current() {
        LocaleManager localeManager = LocaleManager.instance();

        // None for a moment while the language is changed (see LocaleData)
        return get(localeManager != null ? localeManager.getLanguage() : null);
    }

    /**
     * @param language a BCP 47 tag, e.g. "de", "de-DE" or "zh-Hant-HK"
     */
    static CollaborationWording get(@Nullable String language) {
        if (language == null) {
            return ENGLISH;
        }

        String key;

        if (language.startsWith("zh-") && language.endsWith("-HK")) {
            key = "zh-HK";
        } else if (language.startsWith("sr-Latn")) {
            key = "sr-Latn";
        } else {
            int index = language.indexOf('-');
            key = index != -1 ? language.substring(0, index) : language;
        }

        CollaborationWording wording = WORDINGS.get(key);

        return wording != null ? wording : ENGLISH;
    }

    /**
     * What's before and after each "and", trimmed: one of them may be in a channel's own name. One side may be empty.
     * @return empty when the name has none
     */
    List<String[]> split(@Nullable String author) {
        if (author == null) {
            return Collections.emptyList();
        }

        List<String[]> sides = splitPair(author);

        return sides.isEmpty() && mMore != null ? mMore.splitPair(author) : sides;
    }

    private List<String[]> splitPair(String author) {
        String names = removeDirection(author);
        // The same length. YouTube ties a short word to the next one: the "a" in Czech, a name's last words in Portuguese.
        String plain = names.replace(NO_BREAK_SPACE, ' ');
        int end = plain.length() - mEnd.length();

        if (!plain.startsWith(mStart) || !plain.endsWith(mEnd)) {
            return Collections.emptyList();
        }

        List<String[]> sides = null;

        for (int index = plain.indexOf(mSeparator, mStart.length()); index != -1 && index + mSeparator.length() <= end;
                index = plain.indexOf(mSeparator, index + 1)) {
            if (sides == null) {
                sides = new ArrayList<>(1);
            }

            sides.add(new String[] {
                    names.substring(mStart.length(), index).trim(), names.substring(index + mSeparator.length(), end).trim()});
        }

        return sides != null ? sides : Collections.emptyList();
    }

    /**
     * The name without the mark YouTube puts before it in a right-to-left language
     */
    static String removeDirection(String name) {
        return name.startsWith(RIGHT_TO_LEFT_START) ? name.substring(RIGHT_TO_LEFT_START.length()) : name;
    }
}
