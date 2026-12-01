package com.liskovsoft.smartyoutubetv2.tv.ui.modern.common;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;

import com.liskovsoft.smartyoutubetv2.common.prefs.GradientThemes.GradientTheme;

/**
 * The gradient of a color scheme (GradientThemes), drawn as CSS's linear-gradient: the angle points from where the first color
 * starts (0 up, 90 to the right), the gradient line long enough for the corners to take the first and last colors.<br/>
 * Behind the screens a scrim of the scheme's background lies over it, so white text stays readable. The tiles of the settings
 * show it bare, with round corners.
 */
public class ModernGradientDrawable extends Drawable {
    private final GradientTheme mTheme;
    private final int mScrimColor;
    private final float mCornerRadius;
    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mScrimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mRect = new RectF();
    private final Paint mFrostPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int mFrostColor;
    /**
     * Where the gradient lies, in the drawable's coordinates: e.g. the whole window, for a panel that shows the part of the
     * screen's gradient behind it. Null: the bounds.
     */
    private Rect mFrame;

    /**
     * @param scrimColor over the gradient, with its alpha. 0: none.
     */
    public ModernGradientDrawable(GradientTheme theme, int scrimColor, float cornerRadius) {
        this(theme, scrimColor, 0, cornerRadius);
    }

    /**
     * @param frostColor over the scrim, with its alpha (e.g. a light tint: frosted glass). 0: none.
     */
    public ModernGradientDrawable(GradientTheme theme, int scrimColor, int frostColor, float cornerRadius) {
        mTheme = theme;
        mScrimColor = scrimColor;
        mFrostColor = frostColor;
        mCornerRadius = cornerRadius;
        mScrimPaint.setColor(scrimColor);
        mFrostPaint.setColor(frostColor);
    }

    /**
     * The gradient spans this rectangle (e.g. the window, in the drawable's coordinates) rather than the bounds
     */
    public void setFrame(Rect frame) {
        mFrame = frame != null ? new Rect(frame) : null;
        mPaint.setShader(createShader(mFrame != null ? mFrame : getBounds()));
        invalidateSelf();
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        super.onBoundsChange(bounds);
        mRect.set(bounds);
        mPaint.setShader(createShader(mFrame != null ? mFrame : bounds));
    }

    private Shader createShader(Rect bounds) {
        double angle = Math.toRadians(mTheme.angle);
        float dx = (float) Math.sin(angle);
        float dy = (float) -Math.cos(angle);
        // CSS: the line through the center at the angle, as long as the corners' projections onto it
        float halfLength = (Math.abs(bounds.width() * dx) + Math.abs(bounds.height() * dy)) / 2;
        float cx = bounds.exactCenterX();
        float cy = bounds.exactCenterY();

        return new LinearGradient(
                cx - dx * halfLength, cy - dy * halfLength,
                cx + dx * halfLength, cy + dy * halfLength,
                mTheme.colors, mTheme.positions, Shader.TileMode.CLAMP);
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        if (mCornerRadius > 0) {
            canvas.drawRoundRect(mRect, mCornerRadius, mCornerRadius, mPaint);
        } else {
            canvas.drawRect(mRect, mPaint);
        }

        drawOverlay(canvas, mScrimColor, mScrimPaint);
        drawOverlay(canvas, mFrostColor, mFrostPaint);
    }

    private void drawOverlay(Canvas canvas, int color, Paint paint) {
        if (color == 0) {
            return;
        }

        if (mCornerRadius > 0) {
            canvas.drawRoundRect(mRect, mCornerRadius, mCornerRadius, paint);
        } else {
            canvas.drawRect(mRect, paint);
        }
    }

    @Override
    public void setAlpha(int alpha) {
        mPaint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        mPaint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    /**
     * The background manager draws a copy of the drawable it's given (BackgroundManager.syncWithService)
     */
    @Override
    public ConstantState getConstantState() {
        return new ConstantState() {
            @NonNull
            @Override
            public Drawable newDrawable() {
                ModernGradientDrawable drawable = new ModernGradientDrawable(mTheme, mScrimColor, mFrostColor, mCornerRadius);
                drawable.setFrame(mFrame);
                return drawable;
            }

            @Override
            public int getChangingConfigurations() {
                return 0;
            }
        };
    }

    @Override
    public int getOpacity() {
        return mCornerRadius > 0 ? PixelFormat.TRANSLUCENT : PixelFormat.OPAQUE;
    }
}
