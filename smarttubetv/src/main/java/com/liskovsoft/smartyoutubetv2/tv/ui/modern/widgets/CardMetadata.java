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

    public static CardMetadata parse(CharSequence secondTitle) {
        return parse(secondTitle, null);
    }

    /**
     * @param badges the video's own (see Video.descBadges): chips wherever they are, whatever the parts. YouTube's first one may
     *               start the subtitle too, it isn't the author then. Else a leading part of a full subtitle is a chip too.
     */
    public static CardMetadata parse(CharSequence secondTitle, @Nullable List<String> badges) {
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

        if (!parts.isEmpty() && labels.contains(parts.get(0))) {
            parts.remove(0);
        } else if (parts.size() >= 4) {
            labels.add(0, parts.remove(0));
        }

        if (parts.isEmpty()) {
            return new CardMetadata(labels, null, null);
        }

        if (startsWithDigit(parts.get(0))) {
            return new CardMetadata(labels, null, join(parts, 0));
        }

        return new CardMetadata(labels, parts.get(0), parts.size() > 1 ? join(parts, 1) : null);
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
