package com.liskovsoft.smartyoutubetv2.tv.ui.modern.common;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Text conventions of the modern interface: labels in sentence case, never all caps.
 */
public final class ModernText {
    /**
     * The acronym that is a title of its own: "DNS", not "Dns"
     */
    private static final String ACRONYM = "DNS";
    private static final Pattern ACRONYM_LOWER = Pattern.compile("\\b" + ACRONYM.toLowerCase(Locale.ROOT) + "\\b");

    private ModernText() {
    }

    /**
     * "LIVE" becomes "Live". Mixed case text ("Watch later", "iPhone") is kept as is, and so is text in a script without cases: the
     * capitals in it are an acronym's (e.g. "DNS 服务器", "AI 过滤").
     */
    public static String sentenceCase(CharSequence text) {
        return sentenceCase(text, Locale.getDefault());
    }

    public static String sentenceCase(CharSequence text, Locale locale) {
        if (text == null) {
            return null;
        }

        String value = text.toString();
        int letters = 0;

        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isLetter(c)) {
                if (Character.isLowerCase(c)) {
                    return value; // already mixed or lower case
                }
                if (Character.getType(c) == Character.OTHER_LETTER) {
                    return value; // no cases (e.g. Chinese, Hebrew, Arabic)
                }
                letters++;
            }
        }

        if (letters < 2) {
            return value;
        }

        // All caps so far: each "dns" was "DNS"
        String lower = ACRONYM_LOWER.matcher(value.toLowerCase(locale)).replaceAll(ACRONYM);

        for (int i = 0; i < lower.length(); i++) {
            if (Character.isLetter(lower.charAt(i))) {
                return lower.substring(0, i) + lower.substring(i, i + 1).toUpperCase(locale) + lower.substring(i + 1);
            }
        }

        return lower;
    }
}
