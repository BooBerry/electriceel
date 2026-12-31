package com.liskovsoft.smartyoutubetv2.tv.ui.modern.common;

import android.content.Context;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.liskovsoft.smartyoutubetv2.common.app.models.errors.CategoryEmptyError;
import com.liskovsoft.smartyoutubetv2.common.app.models.errors.ErrorFragmentData;
import com.liskovsoft.smartyoutubetv2.common.app.models.errors.SignInError;
import com.liskovsoft.smartyoutubetv2.common.app.models.errors.UpdateFoundData;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.common.UpdateChangelog;

/**
 * Empty, error and sign in states of a page, built from the error data of the presenters:<br/>
 * - nothing to show (no error, or an empty result): "Nothing found" and "Try again"<br/>
 * - load error: "Can't load content", the tips, the error in one line, "Try again" (and "Sign in" for auth errors, "DNS" when the
 * DNS has no address for YouTube)<br/>
 * - sign in needed: the reason and "Sign in"<br/>
 * - update found (the pinned Update section): "Install update" at the top, the version and its changes under it (createUpdate)
 */
public final class ModernStatePage {
    private ModernStatePage() {
    }

    /**
     * @param retry loads the page again, null to hide "Try again"
     */
    public static View create(Context context, ViewGroup parent, ErrorFragmentData data, @Nullable Runnable retry) {
        if (data instanceof UpdateFoundData) {
            return createUpdate(context, parent, (UpdateFoundData) data);
        }

        View page = LayoutInflater.from(context).inflate(R.layout.modern_state, parent, false);
        ImageView icon = page.findViewById(R.id.modern_state_icon);
        TextView title = page.findViewById(R.id.modern_state_title);
        TextView text = page.findViewById(R.id.modern_state_text);
        TextView details = page.findViewById(R.id.modern_state_details);
        ViewGroup actions = page.findViewById(R.id.modern_state_actions);

        if (data instanceof SignInError) {
            icon.setImageResource(R.drawable.modern_ic_account_circle);
            title.setText(data.getMessage());
            addAction(actions, data.getActionText(), data::onAction);
        } else if (data instanceof CategoryEmptyError && isEmpty(((CategoryEmptyError) data).getError())) {
            icon.setImageResource(R.drawable.modern_ic_video_library);
            title.setText(R.string.nothing_found);
            addAction(actions, retry != null ? context.getString(R.string.modern_try_again) : null, retry);
        } else if (data instanceof CategoryEmptyError) {
            Throwable error = ((CategoryEmptyError) data).getError();
            // Info icon upside down: exclamation mark in a circle
            icon.setImageResource(R.drawable.modern_ic_info);
            icon.setRotation(180);
            // First line: the title, the other lines: what to check
            String[] message = context.getString(R.string.msg_cant_load_content).split("\n", 2);
            title.setText(trimEnd(message[0]));
            String advice = ((CategoryEmptyError) data).getAdvice();
            setText(text, advice != null ? advice : message.length > 1 ? message[1] : null);

            if (advice != null) {
                // A sentence, as the title: only the tips are a list, at its start
                text.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
            }

            // Why, and the server's host when its request failed, e.g. "HTTP 429 (www.youtube.com)" (see ErrorMessages#describe)
            String described = ErrorMessages.describe(error);
            setText(details, described != null && !described.equals(error.getMessage()) ? described
                    : String.format("%s: %s", error.getClass().getSimpleName(), error.getMessage()));
            addAction(actions, retry != null ? context.getString(R.string.modern_try_again) : null, retry);
            addAction(actions, data.getActionText(), data::onAction);
        } else {
            icon.setImageResource(R.drawable.modern_ic_info);
            title.setText(data.getMessage());
            addAction(actions, data.getActionText(), data::onAction);
        }

        if (text.getText().length() == 0) {
            text.setVisibility(View.GONE);
        }

        if (details.getText().length() == 0) {
            details.setVisibility(View.GONE);
        }

        if (actions.getChildCount() == 0) {
            actions.setVisibility(View.GONE);
        }

        return page;
    }

    /**
     * The pinned Update section: Install update at the top, the version and its changes under it, left-justified, the changes
     * scrolled (see UpdateChangelog)
     */
    private static View createUpdate(Context context, ViewGroup parent, UpdateFoundData data) {
        View page = LayoutInflater.from(context).inflate(R.layout.modern_state_update, parent, false);
        TextView title = page.findViewById(R.id.modern_state_title);
        TextView text = page.findViewById(R.id.modern_state_text);
        ScrollView scroll = page.findViewById(R.id.modern_state_scroll);
        ViewGroup actions = page.findViewById(R.id.modern_state_actions);

        title.setText(data.getTitle());
        UpdateChangelog.setChanges(text, data.getChangesByVersion());
        View button = addAction(actions, data.getActionText(), data::onAction);

        if (button != null) {
            // Its start where the version's is: not the gap that parts the buttons of a centered row
            ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) button.getLayoutParams();
            params.setMarginStart(0);
            button.setLayoutParams(params);
        }

        UpdateChangelog.setupScroll(scroll, button);

        return page;
    }

    /**
     * @return true if the page has an action and it took the focus
     */
    public static boolean focus(View page) {
        ViewGroup actions = page.findViewById(R.id.modern_state_actions);
        return actions.getChildCount() > 0 && actions.getChildAt(0).requestFocus();
    }

    private static boolean isEmpty(@Nullable Throwable error) {
        // Not one whose request failed: that one says why (see ErrorMessages#isEmptyResult)
        return error == null || ErrorMessages.isEmptyResult(error);
    }

    /**
     * @return the button, null when there's no action
     */
    @Nullable
    private static View addAction(ViewGroup actions, @Nullable String label, @Nullable Runnable action) {
        if (TextUtils.isEmpty(label) || action == null) {
            return null;
        }

        TextView button = (TextView) LayoutInflater.from(actions.getContext()).inflate(R.layout.modern_state_action, actions, false);
        button.setText(ModernText.sentenceCase(label));
        button.setOnClickListener(v -> action.run());
        actions.addView(button);
        return button;
    }

    private static void setText(TextView view, @Nullable String text) {
        if (!TextUtils.isEmpty(text)) {
            view.setText(text);
        }
    }

    private static String trimEnd(String title) {
        return title.endsWith(".") ? title.substring(0, title.length() - 1) : title;
    }
}
