package com.liskovsoft.smartyoutubetv2.tv.ui.modern.widgets;

import android.content.Context;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;

import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatTextView;

import com.liskovsoft.smartyoutubetv2.tv.ui.modern.common.ModernSearchColumns;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The title of the settings screens of the modern skin: the whole way to the screen. It ends where a line at its size does, whatever
 * its text: a smaller one is at the bottom of that line, and what a higher one takes (two lines, or a font with higher ones, e.g.
 * Georgian) goes up. The search bar and the columns under it stay on the same pixels on every screen.
 */
public class ModernSettingsTitle extends AppCompatTextView {
    /**
     * Between two sections, e.g. "Settings - Player - General"
     */
    public static final String SEPARATOR = " - ";
    /**
     * As laid out: it's made smaller only to fit
     */
    private final float mSize;
    private List<CharSequence> mSections = Collections.emptyList();
    /**
     * The width its sections are fitted to, 0 when they aren't yet
     */
    private int mFittedWidth;

    public ModernSettingsTitle(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);

        mSize = getTextSize();
        setMinHeight(ModernSearchColumns.lineHeight(this));
        setGravity(Gravity.BOTTOM | Gravity.START);
    }

    /**
     * Fitted once its width is known (see fit)
     */
    public void setSections(List<? extends CharSequence> sections) {
        mSections = new ArrayList<>();

        for (CharSequence section : sections) {
            if (section != null) {
                mSections.add(section);
            }
        }

        mFittedWidth = 0;
        setText(TextUtils.join(SEPARATOR, mSections));
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);

        if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED && width > 0 && width != mFittedWidth && !mSections.isEmpty()) {
            mFittedWidth = width;
            fit(width);
        }

        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    @Override
    public void layout(int l, int t, int r, int b) {
        int past = Math.max(0, b - t - getMinHeight());

        super.layout(l, t - past, r, b - past);
    }

    /**
     * In one line, its text smaller until it fits. Two lines only when one would be too small (e.g. the deepest pages in Armenian),
     * broken between its sections, never inside one; never cut.
     */
    private void fit(int width) {
        // In one line: a pixel smaller at a time until it fits, to two thirds of its size at the least
        float size = mSize;
        List<CharSequence> lines = getLines(size, width);

        while ((lines == null || lines.size() > 1) && size > mSize * 2 / 3) {
            size--;
            lines = getLines(size, width);
        }

        // Too long for one even then (e.g. the deepest pages in Armenian): two lines broken between sections, smaller from there
        // until they fit, to half its size at the least
        while (lines == null && size > mSize / 2) {
            size--;
            lines = getLines(size, width);
        }

        // Even then too long: as it wraps, in more lines
        CharSequence text = lines != null ? TextUtils.join("\n", lines) : TextUtils.join(SEPARATOR, mSections);

        if (!TextUtils.equals(getText(), text)) {
            setText(text);
        }

        if (getTextSize() != size) {
            setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
        }
    }

    /**
     * @return its lines at this size, a section never cut between two (the line before ends with the separator), null when they
     * aren't two at most
     */
    private List<CharSequence> getLines(float size, int width) {
        List<CharSequence> lines = new ArrayList<>();
        String line = null;

        for (CharSequence section : mSections) {
            if (line == null) {
                line = section.toString();
                continue;
            }

            String joined = line + SEPARATOR + section;

            if (getLineCount(joined, size, width) == 1) {
                line = joined;
            } else {
                lines.add(line + SEPARATOR.substring(0, SEPARATOR.length() - 1));
                line = section.toString();
            }
        }

        lines.add(line);

        // Each one on one line, as it lays them out
        return lines.size() <= 2 && getLineCount(TextUtils.join("\n", lines), size, width) == lines.size() ? lines : null;
    }

    /**
     * As it lays out its text: same breaks, same padding
     */
    private int getLineCount(CharSequence text, float size, int width) {
        TextPaint paint = new TextPaint(getPaint());
        paint.setTextSize(size);

        return StaticLayout.Builder.obtain(text, 0, text.length(), paint, width)
                .setBreakStrategy(getBreakStrategy())
                .setHyphenationFrequency(getHyphenationFrequency())
                .setLineSpacing(getLineSpacingExtra(), getLineSpacingMultiplier())
                .setIncludePad(getIncludeFontPadding())
                .build()
                .getLineCount();
    }
}
