package com.liskovsoft.smartyoutubetv2.tv.ui.modern.widgets;

import androidx.annotation.Nullable;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Splits a card subtitle ("label • author • views • age") into the tile lines:<br/>
 * line 1 = author, line 2 = remaining info, labels = leading quality/status marks.
 */
public final class CardMetadata {
    private static final String DELIM = Video.TERTIARY_TEXT_DELIM;
    /**
     * The chips before line 2 ("New", "4K"), in their order, empty without one
     */
    public final List<String> labels;
    public final String line1;
    public final String line2;

    private CardMetadata(List<String> labels, String line1, String line2) {
        this.labels = Collections.unmodifiableList(labels);
        this.line1 = line1;
        this.line2 = line2;
    }

    public static CardMetadata parse(CharSequence secondTitle, @Nullable String channel) {
        return parse(secondTitle, channel, null);
    }

    /**
     * @param channel the channel the subtitle starts with, null when it doesn't or it isn't known (see Video#secondTitleChannel)
     * @param badges the video's own (see Video.descBadges): chips wherever they are, whatever the parts. YouTube's first one may
     *               start the subtitle too, it isn't the author then. Else a leading part of a full subtitle is a chip too.
     */
    public static CardMetadata parse(CharSequence secondTitle, @Nullable String channel, @Nullable List<String> badges) {
        List<String> labels = new ArrayList<>();

        if (badges != null) {
            for (String badge : badges) {
                if (badge != null && !badge.trim().isEmpty()) {
                    labels.add(badge.trim());
                }
            }
        }

        List<String> parts = new ArrayList<>();

        if (secondTitle != null) {
            for (String part : secondTitle.toString().split(DELIM)) {
                String trimmed = part.trim();
                if (!trimmed.isEmpty() && !"LIVE".equals(trimmed)) {
                    parts.add(trimmed);
                }
            }
        }

        if (startsWithChannel(parts, channel, labels)) {
            // FIX (fork): a channel named as a badge ("New", "4K") was taken for it, and one before three parts for a chip
            return new CardMetadata(labels, parts.get(0), parts.size() > 1 ? join(parts, 1) : null);
        } else if (!parts.isEmpty() && labels.contains(parts.get(0))) {
            parts.remove(0);
        } else if (parts.size() >= 4) {
            labels.add(0, parts.remove(0));
        }

        if (parts.isEmpty()) {
            return new CardMetadata(labels, null, null);
        }

        if (startsWithDigit(parts.get(0)) && !isChannel(parts, channel)) {
            return new CardMetadata(labels, null, join(parts, 0));
        }

        return new CardMetadata(labels, parts.get(0), parts.size() > 1 ? join(parts, 1) : null);
    }

    /**
     * Not a badge named as the channel, the channel after it
     */
    private static boolean startsWithChannel(List<String> parts, @Nullable String channel, List<String> labels) {
        if (channel == null || parts.isEmpty() || !parts.get(0).equals(channel.trim())) {
            return false;
        }

        return !(labels.contains(parts.get(0)) && parts.size() > 1 && parts.get(1).equals(parts.get(0)));
    }

    /**
     * The first part is a channel whose name starts with a number ("8K Gamer", "731 Woodworks"), not the views or the age. When the
     * channel isn't known, one of three parts is: without a channel the line has the views and the age alone, after a quality mark
     * ("4K") at most.
     */
    private static boolean isChannel(List<String> parts, @Nullable String channel) {
        String first = parts.get(0);
        return (channel != null && first.equals(channel.trim())) || (parts.size() > 2 && first.length() > 2);
    }

    private static boolean startsWithDigit(String text) {
        return Character.isDigit(text.charAt(0));
    }

    private static String join(List<String> parts, int from) {
        StringBuilder result = new StringBuilder();

        for (int i = from; i < parts.size(); i++) {
            if (result.length() > 0) {
                result.append(' ').append(DELIM).append(' ');
            }
            result.append(parts.get(i));
        }

        return result.toString();
    }
}
