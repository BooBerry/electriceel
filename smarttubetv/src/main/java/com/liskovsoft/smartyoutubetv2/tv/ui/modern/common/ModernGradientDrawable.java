package com.liskovsoft.smartyoutubetv2.tv.ui.modern.common;

import android.annotation.SuppressLint;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.ColorSpace;
import android.graphics.ComposeShader;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.util.Half;
import android.util.SparseArray;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.core.graphics.ColorUtils;

import com.liskovsoft.smartyoutubetv2.tv.R;

import com.liskovsoft.smartyoutubetv2.common.prefs.GradientThemes.GradientTheme;

import java.lang.ref.WeakReference;
import java.nio.ShortBuffer;

/**
 * The gradient of a color scheme (GradientThemes), drawn as CSS's linear-gradient: the angle points from where the first color
 * starts (0 up, 90 to the right), the gradient line long enough for the corners to take the first and last colors.<br/>
 * Behind the screens and on their panels black lies over it, the higher the panel the less (see ModernColorScheme.Layer), so
 * white text stays readable. The tiles of the settings show it bare, with round corners.<br/>
 * A panel's gradient spans the window, not the panel (see #anchorToWindow): the gradient stays still under the panels, one
 * across the screen, as CSS's fixed backgrounds of Discord's themes.<br/>
 * A scheme with a picture (GradientTheme#imageResId, e.g. Moon) draws it instead of the gradient, covering the same area (CSS's
 * background-size: cover, centered).<br/>
 * The gradient is dithered: a dark one spans few 8-bit levels, each a band tens of pixels wide (behind the screens on a Shield,
 * blue went from 52 to 79 across the right half of the window, a step every 30 pixels). The scrim is in the same shader, not a
 * second rect over it: a second draw would round the dithered gradient again and lose the dither. Where the shader dithers, the
 * gradient is in pieces the GPU computes (see #exactGradient): Android 9's Skia draws the others from a table of 8-bit colors,
 * rounded before the dither is added.
 */
public class ModernGradientDrawable extends Drawable {
    /**
     * The side of the Bayer matrix of the dither: 256 thresholds, one for each fraction of an 8-bit level
     */
    private static final int BAYER_SIZE = 16;
    /**
     * The thresholds of the dither are this apart, in levels: (n - 127.5) times it for the Bayer matrix's n, 0 to 255. Centered:
     * the dither averages to the gradient and a color on a level stays on it (black stays black), rounded to the nearest level.
     * 3/4 of a level in all, within 3/8 of the color: the rest is margin for the GPU adding in half floats, up to 1/16 of a level
     * off near white.
     */
    private static final float THRESHOLD_STEP = 0.75f / 256;
    /**
     * The slope of sRGB's curve near black, linear to encoded. The dither's bitmap is linear (a half-float bitmap is, before API
     * 29), the GPU encodes its texels for the screen: they're all on that part of the curve, so each comes out times this.
     */
    private static final float SRGB_LINEAR_SLOPE = 12.92f;
    /**
     * The pictures of the schemes, decoded once: every panel draws the same one (their drawables keep it alive)
     */
    private static final SparseArray<WeakReference<Bitmap>> sImages = new SparseArray<>();
    private static Bitmap sDither;
    /**
     * See #isSkiaRenderer, read once: HWUI reads it once per process
     */
    private static Boolean sSkiaRenderer;
    private final GradientTheme mTheme;
    /**
     * The scheme's picture, null for a gradient
     */
    private final Bitmap mImage;
    /**
     * Over the gradient or the picture, in their shader (see #createShader)
     */
    private final int mScrimColor;
    private final float mCornerRadius;
    /**
     * The gradient's shader dithers (see #dither): an opaque gradient from API 28, where Skia renders (see #isSkiaRenderer).
     * Skia ignores the paint's dither flag (measured on a Shield, Android 11, and on Android 9). Otherwise the flag: the legacy GL
     * renderer, which Android 9 can still be switched to, dithers its gradients itself, flat colors too (measured on Android 9's
     * emulator: 3/5 of a level, 1 pixel in 4 to 8 of a flat color a level off), and the shader's would only add to it. The
     * dither is opaque, a translucent gradient would lose its alpha.
     */
    private final boolean mShaderDither;
    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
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
        mShaderDither = Build.VERSION.SDK_INT >= 28 && image == null && isOpaque(theme.colors) && isSkiaRenderer();
        // Not both: where Skia honors the flag, its dither over the shader's would be twice the noise
        mPaint.setDither(!mShaderDither);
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

        float x0 = cx - dx * halfLength;
        float y0 = cy - dy * halfLength;
        float x1 = cx + dx * halfLength;
        float y1 = cy + dy * halfLength;

        int[] colors = colorsUnderScrim();
        Shader gradient = mShaderDither ? exactGradient(x0, y0, x1, y1, colors, mTheme.positions) : null;

        if (gradient == null) {
            gradient = new LinearGradient(x0, y0, x1, y1, colors, mTheme.positions, Shader.TileMode.CLAMP);
        }

        // The API check again for lint, which doesn't follow the field
        if (Build.VERSION.SDK_INT >= 28 && mShaderDither) {
            return new ComposeShader(gradient, dither(bounds), PorterDuff.Mode.ADD);
        }

        return gradient;
    }

    /**
     * The gradient from (x0, y0) to (x1, y1) as shaders Android 9's Skia computes on the GPU. Any other it draws from a table of
     * 256 8-bit colors: across a window an entry is 8 or 9 pixels wide, a dark gradient's levels bands hundreds of pixels wide,
     * and the dither can't bring back what the table rounded (measured on its emulator). It computes 2 colors, 3 from 0 to 1, and
     * a hard stop between two pairs; most of ours start or end inside the line, where Skia adds a stop. So each piece of up to 3
     * colors spans its own line, from its first stop to its last (its clamp the flat ends), and from the 4th color a hard stop's
     * mask picks the piece each side of the stop they share. The same gradient, computed by the later Skias as well.
     *
     * Skia's only (see #mShaderDither): the legacy GL renderer composes no more than a gradient and a bitmap.
     *
     * @return null when the stops don't go strictly up (a custom theme's hard stop): the gradient as given
     */
    @Nullable
    private static Shader exactGradient(float x0, float y0, float x1, float y1, int[] colors, @Nullable float[] positions) {
        int last = colors.length - 1;

        // Not a gradient LinearGradient takes: it throws as it did
        if (last < 1 || (positions != null && positions.length != colors.length)) {
            return null;
        }

        float[] stops = positions != null ? positions : evenStops(colors.length);

        for (int i = 1; i <= last; i++) {
            if (!(stops[i] > stops[i - 1])) {
                return null;
            }
        }

        Shader gradient = null;

        // From the last piece back: the one before shown up to its last stop, the gradient so far after it
        for (int first = (last - 1) / 2 * 2; first >= 0; first -= 2) {
            int end = Math.min(first + 2, last);
            Shader piece = piece(x0, y0, x1, y1, colors, stops, first, end);

            if (gradient == null) {
                gradient = piece;
                continue;
            }

            Shader mask = new LinearGradient(x0, y0, x1, y1,
                    new int[] {Color.BLACK, Color.BLACK, Color.TRANSPARENT, Color.TRANSPARENT},
                    new float[] {0, stops[end], stops[end], 1}, Shader.TileMode.CLAMP);
            gradient = new ComposeShader(new ComposeShader(piece, mask, PorterDuff.Mode.DST_IN),
                    new ComposeShader(gradient, mask, PorterDuff.Mode.DST_OUT), PorterDuff.Mode.ADD);
        }

        return gradient;
    }

    /**
     * The colors from first to end (2 or 3) on the part of the line between their stops
     */
    private static Shader piece(float x0, float y0, float x1, float y1, int[] colors, float[] stops, int first, int end) {
        float from = stops[first];
        float to = stops[end];
        float fromX = x0 + (x1 - x0) * from;
        float fromY = y0 + (y1 - y0) * from;
        float toX = x0 + (x1 - x0) * to;
        float toY = y0 + (y1 - y0) * to;

        if (end - first == 1) {
            return new LinearGradient(fromX, fromY, toX, toY, colors[first], colors[end], Shader.TileMode.CLAMP);
        }

        return new LinearGradient(fromX, fromY, toX, toY, new int[] {colors[first], colors[first + 1], colors[end]},
                new float[] {0, (stops[first + 1] - from) / (to - from), 1}, Shader.TileMode.CLAMP);
    }

    /**
     * The stops of colors without them, as LinearGradient spreads them
     */
    private static float[] evenStops(int count) {
        float[] stops = new float[count];

        for (int i = 0; i < count; i++) {
            stops[i] = i / (float) (count - 1);
        }

        return stops;
    }

    /**
     * Whether Skia draws the views: from API 29 the only renderer. Android 9 draws with it unless switched to the legacy GL one,
     * read from debug.hwui.renderer as HWUI reads it (unset is Skia's). Before, the legacy one is the default.
     */
    private static boolean isSkiaRenderer() {
        if (sSkiaRenderer == null) {
            if (Build.VERSION.SDK_INT >= 29) {
                sSkiaRenderer = true;
            } else if (Build.VERSION.SDK_INT < 28) {
                sSkiaRenderer = false;
            } else {
                String renderer;

                try {
                    @SuppressLint("PrivateApi")
                    Class<?> systemProperties = Class.forName("android.os.SystemProperties");
                    renderer = (String) systemProperties.getMethod("get", String.class).invoke(null, "debug.hwui.renderer");
                } catch (Exception e) {
                    // Not known: as the legacy one, the gradient as given
                    renderer = null;
                }

                sSkiaRenderer = renderer != null
                        && (renderer.isEmpty() || renderer.equals("skiagl") || renderer.equals("skiavk"));
            }
        }

        return sSkiaRenderer;
    }

    /**
     * Ordered dither, added to the gradient in its shader before the color is rounded to 8 bits: the centered thresholds of a
     * Bayer matrix (see #THRESHOLD_STEP), half of them negative, in a half-float bitmap. A gradient and a bitmap in one
     * ComposeShader, a pair every renderer composes. Anchored to the frame as the gradient: the panels over the window continue
     * its pattern.
     */
    @RequiresApi(26)
    private static Shader dither(Rect frame) {
        BitmapShader dither = new BitmapShader(ditherBitmap(), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        Matrix matrix = new Matrix();
        matrix.setTranslate(frame.left, frame.top);
        dither.setLocalMatrix(matrix);
        return dither;
    }

    /**
     * The thresholds as an opaque half-float bitmap (its alpha added to the gradient's stays 1). From API 29 in extended sRGB, the
     * thresholds as they are. Before, a half-float bitmap is linear extended sRGB whatever it's given: the thresholds divided by
     * #SRGB_LINEAR_SLOPE, which the GPU's encoding for the screen gives back.
     */
    @RequiresApi(26)
    private static Bitmap ditherBitmap() {
        if (sDither != null) {
            return sDither;
        }

        boolean linear = Build.VERSION.SDK_INT < 29;
        float scale = THRESHOLD_STEP / 255 / (linear ? SRGB_LINEAR_SLOPE : 1);
        int[] matrix = bayer();
        short opaque = Half.toHalf(1f);
        short[] pixels = new short[matrix.length * 4];

        for (int i = 0; i < matrix.length; i++) {
            short threshold = Half.toHalf((matrix[i] - 127.5f) * scale);
            pixels[i * 4] = threshold;
            pixels[i * 4 + 1] = threshold;
            pixels[i * 4 + 2] = threshold;
            pixels[i * 4 + 3] = opaque;
        }

        Bitmap dither = Bitmap.createBitmap(BAYER_SIZE, BAYER_SIZE, Bitmap.Config.RGBA_F16, true,
                ColorSpace.get(linear ? ColorSpace.Named.LINEAR_EXTENDED_SRGB : ColorSpace.Named.EXTENDED_SRGB));
        dither.copyPixelsFromBuffer(ShortBuffer.wrap(pixels));
        sDither = dither;
        return sDither;
    }

    /**
     * The Bayer matrix, its values 0 to 255, row by row. Built by doubling: each value of the half-size matrix, times 4, plus 0, 2,
     * 3 and 1 in the four quadrants.
     */
    private static int[] bayer() {
        int[] matrix = {0};

        for (int size = 1; size < BAYER_SIZE; size *= 2) {
            int doubled = size * 2;
            int[] next = new int[doubled * doubled];

            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    int threshold = matrix[y * size + x] * 4;
                    next[y * doubled + x] = threshold;
                    next[y * doubled + x + size] = threshold + 2;
                    next[(y + size) * doubled + x] = threshold + 3;
                    next[(y + size) * doubled + x + size] = threshold + 1;
                }
            }

            matrix = next;
        }

        return matrix;
    }

    private static boolean isOpaque(int[] colors) {
        for (int color : colors) {
            if (Color.alpha(color) != 255) {
                return false;
            }
        }

        return true;
    }

    /**
     * The stops with the scrim over each. Source over is the same at the stops and between them: the gradient of these is the
     * gradient under the scrim.
     */
    private int[] colorsUnderScrim() {
        if (mScrimColor == 0) {
            return mTheme.colors;
        }

        int[] colors = new int[mTheme.colors.length];

        for (int i = 0; i < colors.length; i++) {
            colors[i] = underScrim(mTheme.colors[i]);
        }

        return colors;
    }

    /**
     * A stop under the scrim, source over. An opaque one rounded to the nearest level, as the dither is centered on it
     * (ColorUtils truncates, up to a level darker).
     */
    private int underScrim(int color) {
        if (Color.alpha(color) != 255) {
            return ColorUtils.compositeColors(mScrimColor, color);
        }

        float alpha = Color.alpha(mScrimColor) / 255f;
        return Color.rgb(
                Math.round(Color.red(color) * (1 - alpha) + Color.red(mScrimColor) * alpha),
                Math.round(Color.green(color) * (1 - alpha) + Color.green(mScrimColor) * alpha),
                Math.round(Color.blue(color) * (1 - alpha) + Color.blue(mScrimColor) * alpha));
    }

    /**
     * The picture covering the area, centered, as CSS's background-size: cover. The scrim over it in the same shader.
     */
    private Shader createImageShader(Rect bounds) {
        BitmapShader shader = new BitmapShader(mImage, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        float scale = Math.max((float) bounds.width() / mImage.getWidth(), (float) bounds.height() / mImage.getHeight());
        Matrix matrix = new Matrix();
        matrix.setScale(scale, scale);
        matrix.postTranslate(bounds.exactCenterX() - mImage.getWidth() * scale / 2, bounds.exactCenterY() - mImage.getHeight() * scale / 2);
        shader.setLocalMatrix(matrix);

        if (mScrimColor == 0) {
            return shader;
        }

        // The scrim as a shader of one color: a bitmap and a gradient, the pair the legacy GL renderer composes too
        Shader scrim = new LinearGradient(0, 0, 0, 1, mScrimColor, mScrimColor, Shader.TileMode.CLAMP);
        return new ComposeShader(shader, scrim, PorterDuff.Mode.SRC_OVER);
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        if (mCornerRadius > 0) {
            canvas.drawRoundRect(mRect, mCornerRadius, mCornerRadius, mPaint);
        } else {
            canvas.drawRect(mRect, mPaint);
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
