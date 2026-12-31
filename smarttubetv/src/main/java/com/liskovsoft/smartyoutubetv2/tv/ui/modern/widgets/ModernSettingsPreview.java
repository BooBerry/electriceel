package com.liskovsoft.smartyoutubetv2.tv.ui.modern.widgets;

import android.content.Context;
import android.graphics.Paint.FontMetricsInt;
import android.text.Layout;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.liskovsoft.smartyoutubetv2.tv.R;

/**
 * The preview of the focused card (see modern_settings_preview): its icon, title and description, one under the other. In the middle
 * as with a title of one line and a description of its minimum lines, whatever they take: the lines past those go on under them, and
 * the icon and the title stay on the same pixels whichever card has the focus.<br/>
 * With the largest interface sizes the middle has less room: the icon is nearer to the title, under the clock (see modern_top_bar), a
 * title too long for one line is smaller, and so is a description that would go on under the screen.
 */
public class ModernSettingsPreview extends LinearLayout {
    private View mIcon;
    private TextView mTitle;
    private TextView mDescription;
    /**
     * The texts' sizes as laid out: they're made smaller only to fit
     */
    private float mTitleSize;
    private float mDescriptionSize;
    /**
     * Of a line of the title and of the description's minimum lines, at those sizes
     */
    private int mTitleHeight;
    private int mTitleAscent;
    private int mDescriptionHeight;
    /**
     * As last measured: a title set again while the screen is laid out has none till it's drawn
     */
    private int mTitleBaseline;
    private int mTitleLines;
    /**
     * Where all of it starts
     */
    private int mTop;

    public ModernSettingsPreview(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();

        mIcon = findViewById(R.id.modern_settings_preview_circle);
        mTitle = findViewById(R.id.modern_settings_preview_title);
        mDescription = findViewById(R.id.modern_settings_preview_description);
        mTitleSize = mTitle.getTextSize();
        mTitleHeight = getHeight(mTitle, 1);
        mTitleAscent = mTitle.getPaint().getFontMetricsInt().ascent;
        mDescriptionSize = mDescription.getTextSize();
        mDescriptionHeight = getHeight(mDescription, mDescription.getMinLines());
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setTextSize(mTitle, mTitleSize);
        setTextSize(mDescription, mDescriptionSize);
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);

        // In one line, to two thirds of its size at the least, as the title of the screen (see ModernSettingsTitle)
        for (float size = mTitleSize - 1; mTitle.getLineCount() > 1 && size >= mTitleSize * 2 / 3; size--) {
            setTextSize(mTitle, size);
            measureChildWithMargins(mTitle, widthMeasureSpec, 0, heightMeasureSpec, 0);
        }

        if (mTitle.getLayout() != null) {
            mTitleBaseline = mTitle.getBaseline();
            mTitleLines = mTitle.getLineCount();
        }

        // As high as its lines are: it was measured in the room left under the title before that was made smaller
        measureChildWithMargins(mDescription, widthMeasureSpec, 0, heightMeasureSpec, 0);

        mTop = (getMeasuredHeight() - getTitleOffset() - mTitleHeight - getTopMargin(mDescription) - mDescriptionHeight) / 2;
        int room = getMeasuredHeight() - getResources().getDimensionPixelSize(R.dimen.settings_bottom_margin) - getDescriptionTop();

        for (float size = mDescriptionSize - 1; getDescriptionHeight() > room && size >= mDescriptionSize / 2; size--) {
            setTextSize(mDescription, size);
            measureChildWithMargins(mDescription, widthMeasureSpec, 0, heightMeasureSpec, 0);
        }

        // More than the smallest makes fit (a page of the most buttons at the largest interface size): all of it goes up
        mTop -= Math.max(0, getDescriptionHeight() - room);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);

        moveTo(mIcon, Math.max(mTop, getResources().getDimensionPixelSize(R.dimen.modern_settings_list_top)));
        moveTo(mTitle, getTitleTop());
        moveTo(mDescription, getDescriptionTop());
    }

    /**
     * By its letters: a character of another font (e.g. a "●" before them) makes the line higher, a smaller text lower
     */
    private int getTitleTop() {
        return mTop + getTitleOffset() - mTitleAscent - mTitleBaseline;
    }

    private int getDescriptionTop() {
        int titleBottom = mTop + getTitleOffset() + mTitleHeight + mTitle.getLineHeight() * (Math.max(1, mTitleLines) - 1);

        return Math.max(getTitleTop() + mTitle.getMeasuredHeight(), titleBottom + getTopMargin(mDescription));
    }

    /**
     * To the end of its text: fewer lines than its minimum are in the middle of them (see modern_settings_preview)
     */
    private int getDescriptionHeight() {
        int height = mDescription.getMeasuredHeight();
        Layout text = mDescription.getLayout();

        return text != null ? (height + Math.min(height, text.getHeight()) + 1) / 2 : height;
    }

    /**
     * From where all of it starts
     */
    private int getTitleOffset() {
        return mIcon.getMeasuredHeight() + getTopMargin(mTitle);
    }

    private static void setTextSize(TextView view, float size) {
        if (view.getTextSize() != size) {
            view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
        }
    }

    private static void moveTo(View view, int top) {
        view.offsetTopAndBottom(top - view.getTop());
    }

    private static int getTopMargin(View view) {
        return ((LayoutParams) view.getLayoutParams()).topMargin;
    }

    /**
     * What this many lines of a text take, whatever its text
     */
    private static int getHeight(TextView view, int lines) {
        FontMetricsInt font = view.getPaint().getFontMetricsInt();
        int last = view.getIncludeFontPadding() ? font.bottom - font.top : font.descent - font.ascent;

        return view.getLineHeight() * (lines - 1) + last;
    }
}
