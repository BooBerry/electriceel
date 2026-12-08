package com.liskovsoft.smartyoutubetv2.tv.ui.modern.common;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.util.SparseArray;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.liskovsoft.smartyoutubetv2.tv.R;

import com.liskovsoft.smartyoutubetv2.common.prefs.GradientThemes.GradientTheme;

import java.lang.ref.WeakReference;

/**
 * The gradient of a color scheme (GradientThemes), drawn as CSS's linear-gradient: the angle points from where the first color
 * starts (0 up, 90 to the right), the gradient line long enough for the corners to take the first and last colors.<br/>
 * Behind the screens and on their panels black lies over it, the higher the panel the less (see ModernColorScheme.Layer), so
 * white text stays readable. The tiles of the settings show it bare, with round corners.<br/>
 * A panel's gradient spans the window, not the panel (see #anchorToWindow): the gradient stays still under the panels, one
 * across the screen, as CSS's fixed backgrounds of Discord's themes.<br/>
 * A scheme with a picture (GradientTheme#imageResId, e.g. Moon) draws it instead of the gradient, covering the same area (CSS's
 * background-size: cover, centered).
 */
public class ModernGradientDrawable extends Drawable {
    /**
     * The pictures of the schemes, decoded once: every panel draws the same one (their drawables keep it alive)
     */
    private static final SparseArray<WeakReference<Bitmap>> sImages = new SparseArray<>();
    private final GradientTheme mTheme;
    /**
     * The scheme's picture, null for a gradient
     */
    private final Bitmap mImage;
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
    public ModernGradientDrawable(Resources resources, GradientTheme theme, int scrimColor, float cornerRadius) {
        this(theme, image(resources, theme), scrimColor, cornerRadius);
    }

    private ModernGradientDrawable(GradientTheme theme, Bitmap image, int scrimColor, float cornerRadius) {
        mTheme = theme;
        mImage = image;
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
        anchorTo(view, null);
    }

    /**
     * As {@link #anchorToWindow(View)}, the gradient spanning a view around this one instead of the window (e.g. the screen in
     * miniature of the custom theme editor's preview, its side menu over it)
     *
     * @param frame null: the window
     */
    public static void anchorTo(View view, @Nullable View frame) {
        boolean listening = view.getTag(R.id.modern_window_gradient) != null;
        // What the gradient spans: where the listener finds it
        view.setTag(R.id.modern_window_gradient, frame != null ? frame : Boolean.TRUE);
        updateFrame(view);

        // Once per view: the listener finds whichever gradient the view has then
        if (!listening) {
            view.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> updateFrame(v));
        }
    }

    private static void updateFrame(View view) {
        Object anchor = view.getTag(R.id.modern_window_gradient);
        View frame = anchor instanceof View ? (View) anchor : view.getRootView();

        // Not by isLaidOut(): the view is laid out only after its layout listeners (View#layout), the first frame would be missed
        if (!(view.getBackground() instanceof ModernGradientDrawable) || view.getWidth() == 0 || frame.getWidth() == 0) {
            return;
        }

        // The window's at (0, 0)
        int[] location = new int[2];
        view.getLocationInWindow(location);
        int[] origin = new int[2];
        frame.getLocationInWindow(origin);
        int left = origin[0] - location[0];
        int top = origin[1] - location[1];
        ((ModernGradientDrawable) view.getBackground()).setFrame(
                new Rect(left, top, left + frame.getWidth(), top + frame.getHeight()));
    }

    private static Bitmap image(Resources resources, GradientTheme theme) {
        if (theme.imageResId == 0) {
            return null;
        }

        WeakReference<Bitmap> cached = sImages.get(theme.imageResId);
        Bitmap image = cached != null ? cached.get() : null;

        if (image == null) {
            image = BitmapFactory.decodeResource(resources, theme.imageResId);
            sImages.put(theme.imageResId, new WeakReference<>(image));
        }

        return image;
    }

    private Shader createShader(Rect bounds) {
        if (mImage != null) {
            return createImageShader(bounds);
        }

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

    /**
     * The picture covering the area, centered, as CSS's background-size: cover
     */
    private Shader createImageShader(Rect bounds) {
        BitmapShader shader = new BitmapShader(mImage, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        float scale = Math.max((float) bounds.width() / mImage.getWidth(), (float) bounds.height() / mImage.getHeight());
        Matrix matrix = new Matrix();
        matrix.setScale(scale, scale);
        matrix.postTranslate(bounds.exactCenterX() - mImage.getWidth() * scale / 2, bounds.exactCenterY() - mImage.getHeight() * scale / 2);
        shader.setLocalMatrix(matrix);
        return shader;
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
                ModernGradientDrawable drawable = new ModernGradientDrawable(mTheme, mImage, mScrimColor, mCornerRadius);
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
