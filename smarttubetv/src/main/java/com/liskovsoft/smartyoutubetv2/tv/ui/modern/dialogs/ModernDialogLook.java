package com.liskovsoft.smartyoutubetv2.tv.ui.modern.dialogs;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.Layout;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.DimenRes;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;
import androidx.core.widget.TextViewCompat;

import com.liskovsoft.smartyoutubetv2.common.utils.DialogLook;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.modern.common.ModernColorScheme;
import com.liskovsoft.smartyoutubetv2.tv.ui.modern.common.ModernColorScheme.Layer;

/**
 * The app's own dialogs in the modern skins (SimpleEditDialog, WebProxyDialog, see DialogLook) as the custom theme editor's
 * controls, in the colors of the scheme: a floating panel with round corners (the top surface of a gradient scheme, Layer#HIGHEST,
 * else a surface over the background of the screens), its fields as the editor's code badge, a row of choices as its Dark/Light
 * pills, its buttons as the editor's (the white pill on the focused one, OK in the accent as Apply). At the top of the screen,
 * out of the keyboard's way (see modern_edit_dialog_top).
 */
public class ModernDialogLook implements DialogLook {
    private final boolean mLight;
    private final int mAccent;
    private final int mBackground;
    @DimenRes
    private final int mWidth;
    // The editor's (see CustomThemeActivity.renderButtonStates)
    private final int mPrimary;
    private final int mSecondary;
    private final int mSurface10;
    private final int mPill;
    private final int mOnPill;
    private final int mBorder;
    private final float mCorner;
    private final int mLine;
    private final int mRing;

    /**
     * In the colors of the color scheme applied, whatever the theme of the screen it's shown on (e.g. the splash screen's)
     */
    public static ModernDialogLook ofScheme(Context context) {
        Context scheme = ModernColorScheme.schemeThemed(context);
        return new ModernDialogLook(context, ModernColorScheme.isLight(context), ModernColorScheme.accent(scheme),
                ModernColorScheme.shelfBackground(scheme), R.dimen.modern_edit_dialog_width);
    }

    /**
     * @param background of the screens behind it, opaque: under the panel's gradient, or under its surface (a scheme without a
     *                   gradient)
     */
    protected ModernDialogLook(Context context, boolean light, int accent, int background, @DimenRes int width) {
        Resources res = context.getResources();
        mLight = light;
        mAccent = accent;
        mBackground = background;
        mWidth = width;
        mPrimary = ContextCompat.getColor(context, light ? R.color.modern_on_light : R.color.modern_text_primary);
        mSecondary = ContextCompat.getColor(context, light ? R.color.modern_text_secondary_light : R.color.modern_text_secondary);
        mSurface10 = ContextCompat.getColor(context, light ? R.color.modern_black_10 : R.color.modern_white_10);
        mPill = ContextCompat.getColor(context, light ? R.color.modern_on_light : R.color.modern_rail_selected_pill);
        mOnPill = ContextCompat.getColor(context, light ? R.color.modern_text_primary : R.color.modern_on_light);
        mBorder = ModernColorScheme.borderSubtle(light);
        mCorner = res.getDimension(R.dimen.modern_edit_dialog_corner);
        mLine = Math.round(res.getDisplayMetrics().density);
        mRing = 2 * mLine;
    }

    @Override
    public int getTheme() {
        return mLight ? R.style.Modern_EditDialog_Light : R.style.Modern_EditDialog;
    }

    @Override
    public void apply(AlertDialog dialog, ViewGroup content) {
        Context context = dialog.getContext();
        Resources res = context.getResources();
        Window window = dialog.getWindow();

        if (window != null) {
            float radius = res.getDimension(R.dimen.modern_edit_dialog_radius);
            Drawable gradient = gradient(context, radius);
            // Opaque, so the panel's shadow takes its round corners
            Drawable panel = roundedRect(gradient != null ? mBackground : ColorUtils.compositeColors(mSurface10, mBackground), radius, 0, 0);
            Drawable edge = roundedRect(Color.TRANSPARENT, radius, mLine, mBorder);
            window.setBackgroundDrawable(new LayerDrawable(gradient != null ? new Drawable[] {panel, gradient, edge}
                    : new Drawable[] {panel, edge}));
            window.setLayout(res.getDimensionPixelSize(mWidth), WindowManager.LayoutParams.WRAP_CONTENT);
            // Over the keyboard, whose space isn't given to the windows (see modern_edit_dialog_top)
            WindowManager.LayoutParams attrs = window.getAttributes();
            attrs.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            attrs.y = res.getDimensionPixelSize(R.dimen.modern_edit_dialog_top);
            window.setAttributes(attrs);
        }

        // Under the title, as far in
        int padding = res.getDimensionPixelSize(R.dimen.modern_edit_dialog_padding);
        content.setPaddingRelative(padding, res.getDimensionPixelSize(R.dimen.modern_edit_dialog_gap), padding, 0);
        styleViews(content, res);

        for (int which : new int[] {AlertDialog.BUTTON_NEUTRAL, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_POSITIVE}) {
            Button button = dialog.getButton(which);

            if (button == null) {
                continue;
            }

            // Every button alike, OK too: the focused pill when focused, else the surface. Never the accent: in some schemes it's as
            // light as the focus (Dark Grey (monochrome)'s light grey), an OK in it looked focused (see CustomThemeActivity.Chrome).
            button.setBackground(byFocus(roundedRect(mPill, mCorner, 0, 0), roundedRect(mSurface10, mCorner, 0, 0)));
            ViewCompat.setBackgroundTintList(button, null);
            button.setTextColor(byFocus(mOnPill, mPrimary));
        }
    }

    /**
     * The panel's gradient, as round as it: the scheme's top surface (Layer#HIGHEST). Null for a scheme without a gradient.
     */
    @Nullable
    protected Drawable gradient(Context context, float radius) {
        return ModernColorScheme.layerDrawable(context, Layer.HIGHEST, radius);
    }

    /**
     * A field to type in: the editor's code badge, in a ring of the focused pill's color (white, dark when light) when it has
     * the focus, its text staying on its surface
     */
    protected void styleField(EditText field, Resources res) {
        field.setBackground(byFocus(roundedRect(mSurface10, mCorner, mRing, mPill), roundedRect(mSurface10, mCorner, mLine, mBorder)));
        // The layout's tint (AppDialog's text color) would paint it over
        ViewCompat.setBackgroundTintList(field, null);
        field.setTextColor(mPrimary);
        field.setHintTextColor(mSecondary);
        field.setHighlightColor(ColorUtils.setAlphaComponent(mAccent, 0x66));
        field.setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.modern_edit_dialog_field_size));
        int fieldH = res.getDimensionPixelSize(R.dimen.modern_edit_dialog_field_padding_h);
        int fieldV = res.getDimensionPixelSize(R.dimen.modern_edit_dialog_field_padding_v);
        field.setPaddingRelative(fieldH, fieldV, fieldH, fieldV);
        field.setMinHeight(0);
        field.setMinimumHeight(0);
    }

    /**
     * The check before the name of what's picked (a choice here, Dark or Light in the custom theme editor) and its gap
     */
    public static final float CHECK_SIZE_DP = 14f;
    public static final float CHECK_GAP_DP = 6f;

    /**
     * A view's icon at its start (as a TextView draws it, at its padding) and its text centered together: as much room at the
     * start as at the end. Call it at each layout, its width known.
     *
     * @param icon the icon and its gap
     * @param minPadding the least room at either end
     */
    public static void centerWithStartIcon(TextView view, int icon, int minPadding) {
        int width = view.getWidth();

        if (width == 0) {
            return;
        }

        float content = icon + Layout.getDesiredWidth(view.getText(), view.getPaint());
        // Rounded down, a pixel more on each side for the text: left just as wide as it measures, its last letter could go to a
        // line it doesn't show (Light read "Ligh")
        int side = Math.max(minPadding, (int) Math.floor((width - content) / 2f) - 1);

        if (view.getPaddingStart() != side || view.getPaddingEnd() != side) {
            view.setPaddingRelative(side, view.getPaddingTop(), side, view.getPaddingBottom());
        }
    }

    protected int textPrimary() {
        return mPrimary;
    }

    protected int textSecondary() {
        return mSecondary;
    }

    protected int accent() {
        return mAccent;
    }

    /**
     * The views of the layout, by what they are: the fields, the choices (e.g. a RadioGroup's), the other texts. In a column,
     * a field or a group under another view is as far under it as the fields of a column are apart.
     */
    private void styleViews(ViewGroup group, Resources res) {
        boolean isColumn = group instanceof LinearLayout && ((LinearLayout) group).getOrientation() == LinearLayout.VERTICAL;
        boolean isRow = group instanceof LinearLayout && !isColumn;

        for (int i = 0; i < group.getChildCount(); i++) {
            View view = group.getChildAt(i);

            if (view instanceof EditText) {
                styleField((EditText) view, res);
            } else if (view instanceof CompoundButton) {
                styleChoice((CompoundButton) view, isRow, i > 0, res);
            } else if (view instanceof TextView) {
                styleText((TextView) view, res);
            } else if (view instanceof ViewGroup) {
                styleViews((ViewGroup) view, res);
            }

            if (isColumn && i > 0 && (view instanceof EditText || view instanceof ViewGroup)) {
                ViewGroup.LayoutParams params = view.getLayoutParams();

                if (params instanceof ViewGroup.MarginLayoutParams) {
                    ((ViewGroup.MarginLayoutParams) params).topMargin = res.getDimensionPixelSize(R.dimen.modern_edit_dialog_field_gap);
                    view.setLayoutParams(params);
                }
            }
        }
    }

    /**
     * A choice (e.g. a radio button) as the editor's Dark/Light pills: the accent's when it's the one checked, the white pill
     * with the accent's ring when it has the focus. A row of them shares the row, as far apart as the buttons.
     *
     * @param isRow in a row of choices
     * @param isAfter after another choice of the row
     */
    private void styleChoice(CompoundButton choice, boolean isRow, boolean isAfter, Resources res) {
        // Its state is the pill's
        choice.setButtonDrawable(null);
        choice.setGravity(Gravity.CENTER);
        int buttonHeight = res.getDimensionPixelSize(R.dimen.modern_edit_dialog_button_height);
        choice.setMinHeight(buttonHeight);
        choice.setMinimumHeight(buttonHeight);
        int paddingH = res.getDimensionPixelSize(R.dimen.modern_edit_dialog_field_padding_h);
        choice.setPaddingRelative(paddingH, 0, paddingH, 0);
        choice.setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.modern_edit_dialog_choice_size));
        choice.setTypeface(Typeface.DEFAULT_BOLD);

        // The focused pill when focused, the surface otherwise; the one checked has a check before its name, as the settings'
        // radio rows (the accent marks nothing: see the buttons in apply)
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[] {android.R.attr.state_focused}, roundedRect(mPill, mCorner, 0, 0));
        background.addState(new int[] {}, roundedRect(mSurface10, mCorner, 0, 0));
        choice.setBackground(background);
        ViewCompat.setBackgroundTintList(choice, null);
        ColorStateList text = new ColorStateList(new int[][] {{android.R.attr.state_focused}, {}}, new int[] {mOnPill, mPrimary});
        choice.setTextColor(text);
        float dp = res.getDisplayMetrics().density;
        int checkSize = Math.round(CHECK_SIZE_DP * dp);
        int checkGap = Math.round(CHECK_GAP_DP * dp);
        Drawable check = ContextCompat.getDrawable(choice.getContext(), R.drawable.modern_ic_check);
        StateListDrawable checkState = new StateListDrawable();

        if (check != null) {
            checkState.addState(new int[] {android.R.attr.state_checked}, check.mutate());
        }

        // Its room kept when it isn't checked: the name doesn't move
        checkState.addState(new int[] {}, new ColorDrawable(Color.TRANSPARENT));
        checkState.setBounds(0, 0, checkSize, checkSize);
        TextViewCompat.setCompoundDrawablesRelative(choice, checkState, null, null, null);
        TextViewCompat.setCompoundDrawableTintList(choice, text);
        choice.setCompoundDrawablePadding(checkGap);
        choice.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
                centerWithStartIcon((TextView) v, checkSize + checkGap, paddingH));

        if (isRow && choice.getLayoutParams() instanceof LinearLayout.LayoutParams) {
            LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) choice.getLayoutParams();
            params.width = 0;
            params.weight = 1;
            params.height = buttonHeight;
            params.setMarginStart(isAfter ? res.getDimensionPixelSize(R.dimen.modern_edit_dialog_button_gap) : 0);
            choice.setLayoutParams(params);
        }
    }

    /**
     * A text that isn't typed in (e.g. a caption, a status): as the explanation of the editor's code, from the panel's edge
     */
    private void styleText(TextView text, Resources res) {
        text.setTextColor(mSecondary);
        text.setTextSize(TypedValue.COMPLEX_UNIT_PX, res.getDimension(R.dimen.modern_edit_dialog_text_size));
        text.setPaddingRelative(0, 0, 0, 0);
    }

    private static StateListDrawable byFocus(Drawable focused, Drawable other) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {android.R.attr.state_focused}, focused);
        states.addState(new int[] {}, other);
        return states;
    }

    private static ColorStateList byFocus(int focused, int other) {
        return new ColorStateList(new int[][] {{android.R.attr.state_focused}, {}}, new int[] {focused, other});
    }

    private static GradientDrawable roundedRect(int fill, float radius, int strokeWidth, int strokeColor) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setCornerRadius(radius);
        drawable.setColor(fill);

        if (strokeWidth > 0 && strokeColor != 0) {
            drawable.setStroke(strokeWidth, strokeColor);
        }

        return drawable;
    }
}
