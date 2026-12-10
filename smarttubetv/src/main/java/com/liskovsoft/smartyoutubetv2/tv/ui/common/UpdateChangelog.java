package com.liskovsoft.smartyoutubetv2.tv.ui.common;

import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.LeadingMarginSpan;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.liskovsoft.smartyoutubetv2.common.app.models.errors.UpdateFoundData;

import java.util.List;

/**
 * The changelog of the pinned Update section, the same in every skin (ModernStatePage, ErrorDialogFragment): Install update at the
 * top, the version and its changes under it, left-justified, the changes scrolled with Up and Down.
 */
public final class UpdateChangelog {
    private UpdateChangelog() {
    }

    /**
     * The changes, a paragraph each after a dash: a change too long for one line goes on under its own text, not under the dash
     */
    public static void setChanges(TextView view, List<String> changes) {
        int indent = (int) Math.ceil(view.getPaint().measureText(UpdateFoundData.CHANGE_PREFIX));
        SpannableStringBuilder text = new SpannableStringBuilder();

        for (String change : changes) {
            if (text.length() > 0) {
                text.append('\n');
            }

            int start = text.length();
            text.append(UpdateFoundData.CHANGE_PREFIX).append(change);
            text.setSpan(new LeadingMarginSpan.Standard(0, indent), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }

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
