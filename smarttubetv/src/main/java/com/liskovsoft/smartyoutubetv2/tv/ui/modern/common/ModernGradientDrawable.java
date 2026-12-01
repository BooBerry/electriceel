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
import android.view.View;

import androidx.annotation.NonNull;

import com.liskovsoft.smartyoutubetv2.tv.R;

import com.liskovsoft.smartyoutubetv2.common.prefs.GradientThemes.GradientTheme;

/**
 * The gradient of a color scheme (GradientThemes), drawn as CSS's linear-gradient: the angle points from where the first color
 * starts (0 up, 90 to the right), the gradient line long enough for the corners to take the first and last colors.<br/>
 * Behind the screens and on their panels black lies over it, the higher the panel the less (see ModernColorScheme.Layer), so
 * white text stays readable. The tiles of the settings show it bare, with round corners.<br/>
 * A panel's gradient spans the window, not the panel (see #anchorToWindow): the gradient stays still under the panels, one
 * across the screen, as CSS's fixed backgrounds of Discord's themes.
 */
public class ModernGradientDrawable extends Drawable {
    private final GradientTheme mTheme;
    private final int mScrimColor;
    private final float mCornerRadius;
    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mScrimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mRect = new RectF();
    /**
     * Where the gradient spans, in the bounds' coordinates. Null: the bounds.
     */
    private Rect mFrame;

    /**
     * @param scrimColor over the gradient, with its alpha. 0: none.
     */
    public ModernGradientDrawable(GradientTheme theme, int scrimColor, float cornerRadius) {
        mTheme = theme;
        mScrimColor = scrimColor;
        mCornerRadius = cornerRadius;
        mScrimPaint.setColor(scrimColor);
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        super.onBoundsChange(bounds);
        mRect.set(bounds);
        mPaint.setShader(createShader(mFrame != null ? mFrame : bounds));
    }

    /**
     * @param frame where the gradient spans, in the bounds' coordinates (e.g. the window around a panel), null for the bounds
     */
    public void setFrame(Rect frame) {
        if (frame == null ? mFrame == null : frame.equals(mFrame)) {
            return;
        }

        mFrame = frame != null ? new Rect(frame) : null;
        mPaint.setShader(createShader(mFrame != null ? mFrame : getBounds()));
        invalidateSelf();
    }

    /**
     * The gradient of the view's background (this drawable) spans the window, kept as the view moves or resizes.
     */
    public static void anchorToWindow(View view) {
        updateFrame(view);

        // Once per view: the listener finds whichever gradient the view has then
        if (view.getTag(R.id.modern_window_gradient) == null) {
            view.setTag(R.id.modern_window_gradient, Boolean.TRUE);
            view.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> updateFrame(v));
        }
    }

    private static void updateFrame(View view) {
        View root = view.getRootView();

        // Not by isLaidOut(): the view is laid out only after its layout listeners (View#layout), the first frame would be missed
        if (!(view.getBackground() instanceof ModernGradientDrawable) || view.getWidth() == 0 || root.getWidth() == 0) {
            return;
        }

        int[] location = new int[2];
        view.getLocationInWindow(location);
        ((ModernGradientDrawable) view.getBackground()).setFrame(
                new Rect(-location[0], -location[1], root.getWidth() - location[0], root.getHeight() - location[1]));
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

        if (mScrimColor != 0) {
            if (mCornerRadius > 0) {
                canvas.drawRoundRect(mRect, mCornerRadius, mCornerRadius, mScrimPaint);
            } else {
                canvas.drawRect(mRect, mScrimPaint);
            }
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
                ModernGradientDrawable drawable = new ModernGradientDrawable(mTheme, mScrimColor, mCornerRadius);
                drawable.mFrame = mFrame != null ? new Rect(mFrame) : null;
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
