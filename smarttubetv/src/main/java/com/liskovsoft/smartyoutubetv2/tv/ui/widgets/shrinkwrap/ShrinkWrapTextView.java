package com.liskovsoft.smartyoutubetv2.tv.ui.widgets.shrinkwrap;

import android.annotation.SuppressLint;
import android.content.Context;
import android.text.Layout;
import android.util.AttributeSet;
import android.widget.TextView;

/**
 * A wrap_content text as wide as its widest line. A plain TextView takes all of its width as soon as a line wraps, so the space a
 * wrapped line leaves stays in it: in a right-to-left page its left-justified lines didn't reach the column's edge (the changelog of
 * the Update section, see UpdateChangelog).
 */
@SuppressLint("AppCompatCustomView")
public class ShrinkWrapTextView extends TextView {
    public ShrinkWrapTextView(Context context) {
        super(context);
    }

    public ShrinkWrapTextView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public ShrinkWrapTextView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);

        Layout layout = getLayout();

        // One line is already as wide as it is, and an exact width is the parent's
        if (layout == null || layout.getLineCount() < 2 || MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY) {
            return;
        }

        float widest = 0;

        for (int i = 0; i < layout.getLineCount(); i++) {
            // With its leading margin (a wrapped change's indent), without the space it wrapped at
            widest = Math.max(widest, layout.getLineMax(i));
        }

        int width = (int) Math.ceil(widest) + getCompoundPaddingLeft() + getCompoundPaddingRight();

        // Measured again at that width, so the text is laid out in the width it's shown in: every line fits it
        if (width < getMeasuredWidth()) {
            super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightMeasureSpec);
        }
    }
}
