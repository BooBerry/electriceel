package com.liskovsoft.smartyoutubetv2.tv.ui.widgets.cardcheck;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.misc.CardSelection;
import com.liskovsoft.smartyoutubetv2.tv.ui.modern.common.ModernColorScheme;

/**
 * The check of a card while cards are being chosen (see CardSelection), over its thumbnail, which it covers: a circle in the top right
 * corner, filled with a check mark on a chosen card, whose thumbnail is dimmed too. The same view on the classic and the modern cards.
 * <br/>
 * It has its place on every card, invisible while none are being chosen, so nothing of a card moves. It draws itself again as the
 * choice changes: the card isn't bound again for it.
 */
public class CardCheckView extends View implements CardSelection.Listener {
    // Parts of the shorter side of the thumbnail: the cards come in several sizes (UI scale, shorts)
    private static final float SIZE = 0.24f;
    private static final float MARGIN = 0.06f;
    // Parts of the circle
    private static final float RING = 0.08f;
    private static final float MARK = 0.11f;
    private static final int DIM_COLOR = 0x80000000;
    private static final int UNCHECKED_COLOR = 0x80000000;
    private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mMark = new Path();
    // Of the check mark's circle and of the mark on it, 0 until a check is shown (see initColors)
    private int mAccent;
    private int mOnAccent;
    @Nullable
    private Video mVideo;
    private boolean mIsChecked;

    public CardCheckView(Context context) {
        this(context, null);
    }

    public CardCheckView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);

        mStroke.setStyle(Paint.Style.STROKE);
        mStroke.setStrokeCap(Paint.Cap.ROUND);
        mStroke.setStrokeJoin(Paint.Join.ROUND);
        setVisibility(INVISIBLE);
    }

    /**
     * @param video the one the card shows, null when it's recycled
     */
    public void setVideo(@Nullable Video video) {
        mVideo = video;
        onCardSelectionChanged();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        CardSelection.instance().addListener(this);
        // Changed while it was off the screen
        onCardSelectionChanged();
    }

    @Override
    protected void onDetachedFromWindow() {
        CardSelection.instance().removeListener(this);
        super.onDetachedFromWindow();
    }

    @Override
    public void onCardSelectionChanged() {
        boolean isSelectable = CardSelection.instance().isSelectable(mVideo);
        boolean isChecked = CardSelection.instance().isChosen(mVideo);

        if (isSelectable) {
            initColors();
        }

        if (mIsChecked != isChecked) {
            mIsChecked = isChecked;
            invalidate();
        }

        setVisibility(isSelectable ? VISIBLE : INVISIBLE);
    }

    /**
     * The accent of the color scheme. Not of the context's theme: the classic screens' has none, and the check was red in every scheme.
     * Not for each card made, most of which never show a check.
     */
    private void initColors() {
        if (mAccent != 0) {
            return;
        }

        // Opaque: it's drawn over any thumbnail
        mAccent = ColorUtils.setAlphaComponent(ModernColorScheme.accent(ModernColorScheme.schemeThemed(getContext())), 255);
        // Dark on a light accent, as on the color dots (see ModernColorScheme.onAccent)
        mOnAccent = ColorUtils.calculateLuminance(mAccent) > 0.45 ? 0xFF0F0F0F : Color.WHITE;
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setCheckable(true);
        info.setChecked(mIsChecked);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        float side = Math.min(getWidth(), getHeight());
        float size = side * SIZE;
        float left = getWidth() - side * MARGIN - size;
        float top = side * MARGIN;
        float centerX = left + size / 2;
        float centerY = top + size / 2;
        float ring = size * RING;

        if (mIsChecked) {
            // Not the whole canvas, which a parent that doesn't clip its children leaves larger
            mFill.setColor(DIM_COLOR);
            canvas.drawRect(0, 0, getWidth(), getHeight(), mFill);
        }

        mFill.setColor(mIsChecked ? mAccent : UNCHECKED_COLOR);
        canvas.drawCircle(centerX, centerY, size / 2, mFill);
        mStroke.setColor(Color.WHITE);
        mStroke.setStrokeWidth(ring);
        canvas.drawCircle(centerX, centerY, (size - ring) / 2, mStroke);

        if (mIsChecked) {
            mMark.reset();
            mMark.moveTo(left + size * 0.29f, top + size * 0.52f);
            mMark.lineTo(left + size * 0.44f, top + size * 0.67f);
            mMark.lineTo(left + size * 0.71f, top + size * 0.37f);
            mStroke.setColor(mOnAccent);
            mStroke.setStrokeWidth(size * MARK);
            canvas.drawPath(mMark, mStroke);
        }
    }
}
