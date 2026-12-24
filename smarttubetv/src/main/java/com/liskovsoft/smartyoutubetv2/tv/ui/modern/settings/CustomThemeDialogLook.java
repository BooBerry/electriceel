package com.liskovsoft.smartyoutubetv2.tv.ui.modern.settings;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Typeface;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.DimenRes;
import androidx.appcompat.app.AlertDialog;

import com.liskovsoft.smartyoutubetv2.common.prefs.CustomTheme;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.modern.common.ModernColorScheme;
import com.liskovsoft.smartyoutubetv2.tv.ui.modern.dialogs.ModernDialogLook;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The custom theme editor's text dialogs (a color's hex, a theme's code, see SimpleEditDialog) in the modern look, in the scheme
 * in use's colors, as the editor's controls (see CustomThemeActivity.Chrome): the theme edited is only in the preview. Its field as
 * the code badge.
 */
final class CustomThemeDialogLook extends ModernDialogLook {
    /**
     * A code's parts (see CustomTheme.encode): the mode, the colors, the angle, the intensity
     */
    private static final Pattern CODE_PARTS = Pattern.compile("^([DL]:)(.+)(@\\d+)(%\\d+)$");
    private static final int[] CODE_PART_LABELS = {
            R.string.custom_theme_code_mode, R.string.custom_theme_code_colors, R.string.custom_theme_code_angle,
            R.string.custom_theme_code_intensity
    };

    private final boolean mShowsCodeParts;
    private final boolean mOpensKeyboard;

    /**
     * As ModernDialogLook.ofScheme, at its width
     *
     * @param showsCodeParts what a code is, under the field (Enter code)
     * @param opensKeyboard the keyboard is up as it opens (Enter code), not once its field is clicked
     */
    CustomThemeDialogLook(Context context, @DimenRes int width, boolean showsCodeParts, boolean opensKeyboard) {
        super(context, ModernColorScheme.isLight(context), ModernColorScheme.accent(ModernColorScheme.schemeThemed(context)),
                ModernColorScheme.shelfBackground(ModernColorScheme.schemeThemed(context)), width);
        mShowsCodeParts = showsCodeParts;
        mOpensKeyboard = opensKeyboard;
    }

    @Override
    public void apply(AlertDialog dialog, ViewGroup content) {
        super.apply(dialog, content);

        Window window = dialog.getWindow();

        // By its window, once it has the focus: the field has it first, too early for the field's own call (see
        // KeyHelpers.fixShowKeyboard), which the keyboard ignores
        if (mOpensKeyboard && window != null) {
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }

        if (mShowsCodeParts) {
            content.addView(codeParts(dialog.getContext(), content));
        }
    }

    @Override
    protected void styleField(EditText field, Resources res) {
        super.styleField(field, res);
        // As the code badge
        field.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
    }

    /**
     * What's needed of a code, then the parts of the default theme's (CustomTheme.encode), each over what it is
     */
    private View codeParts(Context context, ViewGroup content) {
        LayoutInflater inflater = LayoutInflater.from(context);
        View help = inflater.inflate(R.layout.custom_theme_code_parts, content, false);
        TextView about = help.findViewById(R.id.custom_theme_code_about);
        about.setTextColor(textSecondary());
        LinearLayout row = help.findViewById(R.id.custom_theme_code_parts);
        Matcher parts = CODE_PARTS.matcher(CustomTheme.defaultTheme().encode());

        if (!parts.matches()) {
            return help;
        }

        int gap = context.getResources().getDimensionPixelSize(R.dimen.custom_theme_dialog_code_part_gap);

        for (int i = 0; i < CODE_PART_LABELS.length; i++) {
            View part = inflater.inflate(R.layout.custom_theme_code_part, row, false);
            TextView text = part.findViewById(R.id.custom_theme_code_part);
            text.setText(parts.group(i + 1));
            text.setTextColor(textPrimary());
            // In the text's color, not the accent (as dark as the panel in some schemes)
            part.findViewById(R.id.custom_theme_code_part_line).setBackgroundColor(textPrimary());
            TextView label = part.findViewById(R.id.custom_theme_code_part_label);
            label.setText(CODE_PART_LABELS[i]);
            label.setTextColor(textSecondary());

            if (i > 0) {
                ((ViewGroup.MarginLayoutParams) part.getLayoutParams()).setMarginStart(gap);
            }

            row.addView(part);
        }

        return help;
    }
}
