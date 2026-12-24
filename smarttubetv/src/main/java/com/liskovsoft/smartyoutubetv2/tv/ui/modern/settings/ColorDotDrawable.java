package com.liskovsoft.smartyoutubetv2.tv.ui.modern.settings;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.core.view.ViewCompat;

import com.liskovsoft.smartyoutubetv2.tv.R;

/**
 * A color dot of the custom theme editor (a gradient's color, a quick swatch, an accent, a flat theme's color), as the Color
 * scheme page's tiles (ModernDialogPageView.SwatchHolder): its color in a ring, and when it's the one picked, a check out of its
 * top end corner, a quarter of it out (its parents don't clip it). The check is in the text's color, not the accent: it shows on
 * any dot and any background (see CustomThemeActivity.styleDot). It keeps showing what's picked when the focus takes the ring.
 */
final class ColorDotDrawable extends Drawable {
    private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mRing = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mBadge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mBadgeEdge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float mRingWidth;
    private final float mBadgeSize;
    private final float mBadgeEdgeWidth;
    @Nullable
    private final Drawable mCheck;

    /**
     * @param ringWidth 0 for none
     * @param checkBadge the check's circle (the text's color), 0 for none: not the one picked
     * @param badgeEdge around the check, to part it from the dot (the screen's darkest, its lightest when light)
     * @param badgeSize the check's circle, across
     */
    ColorDotDrawable(Context context, int color, int ring, float ringWidth, int checkBadge, int badgeEdge, float badgeSize) {
        float dp = context.getResources().getDisplayMetrics().density;
        mFill.setColor(color);
        mRing.setStyle(Paint.Style.STROKE);
        mRing.setColor(ring);
        mRing.setStrokeWidth(ringWidth);
        mRingWidth = ringWidth;
        mBadge.setColor(checkBadge);
        mBadgeEdge.setColor(badgeEdge);
        mBadgeSize = badgeSize;
        mBadgeEdgeWidth = 1.5f * dp;

        if (checkBadge != 0) {
            Drawable check = ContextCompat.getDrawable(context, R.drawable.modern_ic_check);
            mCheck = check != null ? DrawableCompat.wrap(check.mutate()) : null;

            if (mCheck != null) {
                // Dark on a light circle (the light text of a dark scheme), light on a dark one
                DrawableCompat.setTint(mCheck, ColorUtils.calculateLuminance(checkBadge) > 0.45 ? 0xFF0F0F0F : Color.WHITE);
            }
        } else {
            mCheck = null;
        }
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        Rect bounds = getBounds();
        float cx = bounds.exactCenterX();
        float cy = bounds.exactCenterY();
        float radius = Math.min(bounds.width(), bounds.height()) / 2f;
        canvas.drawCircle(cx, cy, radius, mFill);

        if (mRingWidth > 0) {
            canvas.drawCircle(cx, cy, radius - mRingWidth / 2f, mRing);
        }

        if (mCheck == null) {
            return;
        }

        boolean rtl = DrawableCompat.getLayoutDirection(this) == ViewCompat.LAYOUT_DIRECTION_RTL;
        float out = mBadgeSize / 4f;
        float left = rtl ? bounds.left - out : bounds.right + out - mBadgeSize;
        float top = bounds.top - out;
        float half = mBadgeSize / 2f;
        canvas.drawCircle(left + half, top + half, half + mBadgeEdgeWidth, mBadgeEdge);
        canvas.drawCircle(left + half, top + half, half, mBadge);
        int padding = Math.round(mBadgeSize / 6f);
        mCheck.setBounds(Math.round(left) + padding, Math.round(top) + padding, Math.round(left + mBadgeSize) - padding,
                Math.round(top + mBadgeSize) - padding);
        mCheck.draw(canvas);
    }

    @Override
    public void setAlpha(int alpha) {
        mFill.setAlpha(alpha);
        mRing.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
        mFill.setColorFilter(colorFilter);
        mRing.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
