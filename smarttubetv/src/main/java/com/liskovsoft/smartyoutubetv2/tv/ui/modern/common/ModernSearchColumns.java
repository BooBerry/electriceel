package com.liskovsoft.smartyoutubetv2.tv.ui.modern.common;

import android.content.res.Resources;
import android.os.Build;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewGroup.MarginLayoutParams;
import android.view.ViewTreeObserver;
import android.widget.TextView;

import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.liskovsoft.smartyoutubetv2.tv.R;

import java.util.Arrays;
import java.util.List;

/**
 * The search bar of the settings screens of the modern skin (see SettingsSearchBar), the same on all of them: the pages
 * (ModernDialogPageView) and the screens of the sections (ModernSettingsView, ModernSettingsCardsFragment). In the start column,
 * with its history button, as wide as the column; as wide as its own (settings_search_width) while it's in use: the keyboard
 * open for its field (before Android 11, whose insets don't tell it: while the field has the focus), or the settings found or
 * the texts searched shown under it, in their full width. The end column is out of its way meanwhile.
 */
public final class ModernSearchColumns {
    private final TextView mField;
    private final View mResults;
    private final View mEmpty;
    private final List<View> mEndColumn;
    /**
     * Of the field as laid out: smaller only for its hint to fit in the narrow field (e.g. in Armenian)
     */
    private final float mTextSize;
    private final int mNarrow;
    private final int mWide;

    /**
     * @param root      the screen, with the bar
     * @param endColumn what's beside the bar, out of its way while it's wide
     */
    public ModernSearchColumns(View root, List<View> endColumn) {
        Resources resources = root.getResources();
        mEndColumn = endColumn;
        mField = root.findViewById(R.id.settings_search_field);
        mResults = root.findViewById(R.id.settings_search_results);
        mEmpty = root.findViewById(R.id.settings_search_empty);
        mTextSize = mField.getTextSize();
        mWide = resources.getDimensionPixelSize(R.dimen.settings_search_width);
        // As high with its text made smaller (see fitHint) as at its size: the bar stays on the same pixels
        mField.measure(View.MeasureSpec.makeMeasureSpec(mWide, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        mField.setMinHeight(mField.getMeasuredHeight());
        // From where the title's text starts to the end of the start column, less the history button and its gap
        mNarrow = resources.getDimensionPixelSize(R.dimen.modern_settings_title_x)
                + resources.getDimensionPixelSize(R.dimen.modern_dialog_page_list_width)
                - resources.getDimensionPixelSize(R.dimen.modern_settings_title_text_x)
                - resources.getDimensionPixelSize(R.dimen.settings_search_history_button_size)
                - resources.getDimensionPixelSize(R.dimen.settings_search_history_button_gap);
        setWide(false);
        // The keyboard opened or closed for the field; the focus, the settings found or the texts searched shown or gone
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            root.post(this::follow);
            return insets;
        });
        // While it's on the window only: a screen made again each time it shows (e.g. Settings in Browse) leaves none behind
        ViewTreeObserver.OnGlobalLayoutListener onLayout = this::follow;
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                v.getViewTreeObserver().addOnGlobalLayoutListener(onLayout);
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                v.getViewTreeObserver().removeOnGlobalLayoutListener(onLayout);
            }
        });

        if (ViewCompat.isAttachedToWindow(root)) {
            root.getViewTreeObserver().addOnGlobalLayoutListener(onLayout);
        }
    }

    /**
     * A screen of a section (see modern_settings_page): its divider beside the bar from its top, as the pages' end column
     *
     * @param divider between the list and the preview
     * @param preview the focused card's
     */
    public static ModernSearchColumns attach(View root, TextView title, View divider, View preview) {
        MarginLayoutParams params = (MarginLayoutParams) divider.getLayoutParams();
        params.topMargin = endColumnTop(title);
        divider.setLayoutParams(params);

        return new ModernSearchColumns(root, Arrays.asList(divider, preview));
    }

    /**
     * The height of a line of the title at its size: the bar under it, and the end column beside the bar, on the same pixels on
     * every screen
     */
    public static int lineHeight(TextView title) {
        TextPaint paint = new TextPaint(title.getPaint());
        paint.setTextSize(title.getTextSize());
        String text = "A";

        return StaticLayout.Builder.obtain(text, 0, text.length(), paint, Integer.MAX_VALUE / 2)
                .setLineSpacing(title.getLineSpacingExtra(), title.getLineSpacingMultiplier())
                .setIncludePad(title.getIncludeFontPadding())
                .build()
                .getHeight();
    }

    /**
     * Where the end column starts: beside the bar, from its top (see SettingsSearchBar.alignWithTitle), under a title of one line
     */
    public static int endColumnTop(TextView title) {
        return ((MarginLayoutParams) title.getLayoutParams()).topMargin + lineHeight(title)
                + title.getResources().getDimensionPixelSize(R.dimen.settings_search_title_gap);
    }

    private void follow() {
        WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(mField);
        boolean isKeyboardShown = Build.VERSION.SDK_INT < 30 || (insets != null && insets.isVisible(WindowInsetsCompat.Type.ime()));
        boolean isListShown = mResults.getVisibility() == View.VISIBLE || mEmpty.getVisibility() == View.VISIBLE;
        setWide((mField.hasFocus() && isKeyboardShown) || isListShown);
    }

    private void setWide(boolean wide) {
        int width = wide ? mWide : mNarrow;
        fitHint(width);

        for (View view : new View[] {mField, mResults, mEmpty}) {
            ViewGroup.LayoutParams params = view.getLayoutParams();

            if (params.width != width) {
                params.width = width;
                view.setLayoutParams(params);
            }
        }

        // Not under the bar: its field and the space around it are see-through
        float alpha = wide ? 0f : 1f;

        for (View view : mEndColumn) {
            view.setAlpha(alpha);
        }
    }

    /**
     * Its hint whole in the field at this width: its text smaller until it fits, never cut
     */
    private void fitHint(int width) {
        CharSequence hint = mField.getHint();
        float size = mTextSize;

        if (hint != null) {
            // Less the paddings and the search icon before the text
            int room = width - mField.getCompoundPaddingLeft() - mField.getCompoundPaddingRight();
            TextPaint paint = new TextPaint(mField.getPaint());
            paint.setTextSize(size);

            while (room > 0 && paint.measureText(hint, 0, hint.length()) > room && size > mTextSize / 2) {
                size--;
                paint.setTextSize(size);
            }
        }

        if (mField.getTextSize() != size) {
            mField.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
        }
    }
}
