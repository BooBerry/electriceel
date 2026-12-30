package com.liskovsoft.smartyoutubetv2.common.utils;

import android.text.TextUtils;

import androidx.core.text.BidiFormatter;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;

/**
 * The parts the player adds to the end of a video's info line (its likes, its comments), after the ones YouTube has there.<br/>
 * In a right-to-left language each is between two marks of that direction: the letter of "111.1K" is left to right, and it would take
 * the next count to its other side, next to the wrong symbol.
 */
public final class InfoLine {
    private static final String DELIM = " " + Video.TERTIARY_TEXT_DELIM + " ";
    /**
     * Not the embedding BidiFormatter puts around a text (see ServiceHelper.combineItems): in one, Arabic digits and the latin letter
     * after them are two runs of text ("١١١K"), and Android can draw them the other way round.
     */
    private static final String RIGHT_TO_LEFT_MARK = "\u200F";

    private InfoLine() {
    }

    public static CharSequence add(CharSequence line, CharSequence part) {
        return BidiFormatter.getInstance().isRtlContext() ?
                TextUtils.concat(line, DELIM, RIGHT_TO_LEFT_MARK, part, RIGHT_TO_LEFT_MARK) : TextUtils.concat(line, DELIM, part);
    }

    /**
     * Adds a count and its symbol, in one piece also where the count has a space (e.g. "1,1 тыс."). The symbol is after the count in
     * the direction of the line: at its left in a right-to-left language.
     */
    public static CharSequence addCount(CharSequence line, String count, String symbol) {
        return TextUtils.concat(add(line, count.replace(" ", Helpers.NON_BREAKING_SPACE)), Helpers.NON_BREAKING_SPACE, symbol);
    }
}
