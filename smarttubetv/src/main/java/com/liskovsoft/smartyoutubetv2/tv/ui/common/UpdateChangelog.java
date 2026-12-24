package com.liskovsoft.smartyoutubetv2.tv.ui.common;

import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextDirectionHeuristics;
import android.text.style.LeadingMarginSpan;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.liskovsoft.smartyoutubetv2.common.app.models.errors.UpdateFoundData;

import java.util.List;
import java.util.Map;

/**
 * The changelog of the pinned Update section, the same in every skin (ModernStatePage, ErrorDialogFragment): Install update at the
 * top, the version and its changes under it, left-justified (also on a right-to-left page, along the column's right edge there), the
 * changes scrolled with Up and Down.
 */
public final class UpdateChangelog {
    private UpdateChangelog() {
    }

    /**
     * The changes by version, the newest first: each version's name on a line of its own, its changes under it, an empty line before
     * the next version. A change is a paragraph after a dash: one too long for one line goes on under its own text, not under the dash.
     */
    public static void setChanges(TextView view, Map<String, List<String>> changesByVersion) {
        int indent = (int) Math.ceil(view.getPaint().measureText(UpdateFoundData.CHANGE_PREFIX));
        SpannableStringBuilder text = new SpannableStringBuilder();

        for (Map.Entry<String, List<String>> version : changesByVersion.entrySet()) {
            if (text.length() > 0) {
                text.append("\n\n");
            }

            text.append(version.getKey());

            for (String change : version.getValue()) {
                text.append('\n');
                int start = text.length();
                text.append(UpdateFoundData.CHANGE_PREFIX).append(change);
                text.setSpan(new LeadingMarginSpan.Standard(0, indent), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }

        // In the changelog's own direction, not the page's, all of it one way (a version's name has none of its own): English stays
        // left-justified on a right-to-left page, its block at the column's start (the layouts' ShrinkWrapTextView, textStart)
        view.setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR.isRtl(text, 0, text.length()) ?
                View.TEXT_DIRECTION_RTL : View.TEXT_DIRECTION_LTR);
        view.setText(text);
    }

    /**
     * The changes take the focus only when there's more of them than they show: Down from the button stays on it otherwise.
     * Up from their top goes back to the button, not past it (the classic skin sends Up from anywhere to its title), and the end key
     * stays (the classic skin sends it to the button).
     */
    public static void setupScroll(ScrollView scroll, @Nullable View button) {
        scroll.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
                view.setFocusable(view.canScrollVertically(1) || view.canScrollVertically(-1)));

        scroll.setOnKeyListener((view, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP && button != null && !view.canScrollVertically(-1)) {
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    button.requestFocus();
                }
                return true;
            }

            boolean isRtl = view.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            return keyCode == (isRtl ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT);
        });
    }
}
