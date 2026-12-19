package com.liskovsoft.smartyoutubetv2.common.screenshots;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Point;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;

import androidx.annotation.Nullable;

import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.misc.MotherActivity;

import java.util.ArrayList;
import java.util.List;

/**
 * What the app shows, as one picture: the window of every screen shown, from the bottom up (e.g. the player under a settings panel,
 * which is an activity of its own over it), each where it is on the display. No permission and no system prompt: only the app's own
 * windows, not the system's (toasts, the status bar).<br/>
 * A video's SurfaceView is a layer of its own under its window, where the window has a hole: it's copied too, and drawn under the
 * window. A TextureView is part of its window. Copied with PixelCopy (Android 8+), as the display shows them; Android 7 draws the
 * windows itself, which leaves out a TextureView's picture (its frame is drawn under the window too).<br/>
 * Tunneled playback and protected (DRM) video leave the video's place black: Android gives no copy of them.<br/>
 * On the main thread.
 */
final class ScreenCapture {
    private static final String TAG = ScreenCapture.class.getSimpleName();

    interface Callback {
        /**
         * @param picture null when nothing could be copied
         * @param error why, when the picture is null
         */
        void onCaptured(@Nullable Bitmap picture, @Nullable String error);
    }

    /**
     * Something on the display to copy: a window, or a video surface under it
     */
    private interface Layer {
        /**
         * @param onCopied with null when it couldn't be copied
         */
        void copy(Handler handler, LayerCallback onCopied);

        View getView();
    }

    private interface LayerCallback {
        void onCopied(@Nullable Bitmap copy);
    }

    private ScreenCapture() {
    }

    static void capture(Callback callback) {
        List<MotherActivity> shown = MotherActivity.getShownInstances();

        if (shown.isEmpty()) {
            callback.onCaptured(null, "nothing shown");
            return;
        }

        MotherActivity top = shown.get(shown.size() - 1);
        Point size = new Point();
        top.getWindowManager().getDefaultDisplay().getRealSize(size);

        if (size.x <= 0 || size.y <= 0) {
            callback.onCaptured(null, "no display size");
            return;
        }

        Bitmap picture;

        try {
            picture = Bitmap.createBitmap(size.x, size.y, Bitmap.Config.ARGB_8888);
        } catch (OutOfMemoryError e) {
            callback.onCaptured(null, "out of memory");
            return;
        }

        Canvas canvas = new Canvas(picture);
        // Where no window draws, as the display shows it
        canvas.drawColor(Color.BLACK);

        List<Layer> layers = new ArrayList<>();

        for (MotherActivity activity : shown) {
            Window window = activity.getWindow();
            View decor = window.getDecorView();

            for (View view : findVideoViews(decor)) {
                if (view instanceof SurfaceView) {
                    layers.add(new SurfaceLayer((SurfaceView) view));
                } else if (Build.VERSION.SDK_INT < 26) {
                    layers.add(new TextureLayer((TextureView) view));
                }
            }

            layers.add(new WindowLayer(window, decor));
        }

        copyNext(layers, 0, canvas, new Handler(Looper.getMainLooper()), () -> callback.onCaptured(picture, null));
    }

    /**
     * One after the other, each drawn as it's copied: a single copy in memory besides the picture
     */
    private static void copyNext(List<Layer> layers, int index, Canvas canvas, Handler handler, Runnable onDone) {
        if (index >= layers.size()) {
            onDone.run();
            return;
        }

        Layer layer = layers.get(index);

        layer.copy(handler, copy -> {
            if (copy != null) {
                int[] location = new int[2];
                layer.getView().getLocationOnScreen(location);
                canvas.drawBitmap(copy, location[0], location[1], null);
                copy.recycle();
            }

            copyNext(layers, index + 1, canvas, handler, onDone);
        });
    }

    /**
     * The SurfaceViews and, on Android 7, the TextureViews shown
     */
    private static List<View> findVideoViews(View root) {
        List<View> result = new ArrayList<>();
        addVideoViews(root, result);
        return result;
    }

    private static void addVideoViews(View view, List<View> result) {
        if (view.getVisibility() != View.VISIBLE || view.getWidth() <= 0 || view.getHeight() <= 0) {
            return;
        }

        if (view instanceof SurfaceView || view instanceof TextureView) {
            result.add(view);
            return;
        }

        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;

            for (int i = 0; i < group.getChildCount(); i++) {
                addVideoViews(group.getChildAt(i), result);
            }
        }
    }

    @Nullable
    private static Bitmap newBitmap(View view) {
        try {
            return Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        } catch (OutOfMemoryError | IllegalArgumentException e) {
            Log.e(TAG, "No bitmap for %s: %s", view.getClass().getSimpleName(), e.getMessage());
            return null;
        }
    }

    private static final class WindowLayer implements Layer {
        private final Window mWindow;
        private final View mDecor;

        WindowLayer(Window window, View decor) {
            mWindow = window;
            mDecor = decor;
        }

        @Override
        public View getView() {
            return mDecor;
        }

        @Override
        public void copy(Handler handler, LayerCallback onCopied) {
            if (!mDecor.isAttachedToWindow()) {
                onCopied.onCopied(null);
                return;
            }

            Bitmap copy = newBitmap(mDecor);

            if (copy == null) {
                onCopied.onCopied(null);
                return;
            }

            if (Build.VERSION.SDK_INT >= 26) {
                try {
                    PixelCopy.request(mWindow, copy, result -> onCopied.onCopied(copied(copy, result)), handler);
                } catch (IllegalArgumentException e) {
                    // No surface (e.g. the window went meanwhile)
                    Log.e(TAG, "Can't copy the window: %s", e.getMessage());
                    copy.recycle();
                    onCopied.onCopied(null);
                }
            } else {
                // No hardware bitmaps before Android 8: the window draws itself in software
                try {
                    mDecor.draw(new Canvas(copy));
                    onCopied.onCopied(copy);
                } catch (RuntimeException e) {
                    Log.e(TAG, "Can't draw the window: %s", e.getMessage());
                    copy.recycle();
                    onCopied.onCopied(null);
                }
            }
        }
    }

    private static final class SurfaceLayer implements Layer {
        private final SurfaceView mSurfaceView;

        SurfaceLayer(SurfaceView surfaceView) {
            mSurfaceView = surfaceView;
        }

        @Override
        public View getView() {
            return mSurfaceView;
        }

        @Override
        public void copy(Handler handler, LayerCallback onCopied) {
            if (!mSurfaceView.isAttachedToWindow() || !mSurfaceView.getHolder().getSurface().isValid()) {
                onCopied.onCopied(null);
                return;
            }

            Bitmap copy = newBitmap(mSurfaceView);

            if (copy == null) {
                onCopied.onCopied(null);
                return;
            }

            try {
                PixelCopy.request(mSurfaceView, copy, result -> onCopied.onCopied(copied(copy, result)), handler);
            } catch (IllegalArgumentException e) {
                // The surface went meanwhile
                Log.e(TAG, "Can't copy the video: %s", e.getMessage());
                copy.recycle();
                onCopied.onCopied(null);
            }
        }
    }

    /**
     * Android 7: the TextureView's frame, under its window (which draws nothing in its place)
     */
    private static final class TextureLayer implements Layer {
        private final TextureView mTextureView;

        TextureLayer(TextureView textureView) {
            mTextureView = textureView;
        }

        @Override
        public View getView() {
            return mTextureView;
        }

        @Override
        public void copy(Handler handler, LayerCallback onCopied) {
            Bitmap copy = null;

            try {
                copy = mTextureView.isAvailable() ? mTextureView.getBitmap() : null;
            } catch (RuntimeException | OutOfMemoryError e) {
                Log.e(TAG, "Can't copy the video: %s", e.getMessage());
            }

            onCopied.onCopied(copy);
        }
    }

    /**
     * Protected or tunneled video, a surface gone meanwhile: no copy
     */
    @Nullable
    private static Bitmap copied(Bitmap copy, int result) {
        if (result == PixelCopy.SUCCESS) {
            return copy;
        }

        Log.e(TAG, "PixelCopy failed: %s", result);
        copy.recycle();

        return null;
    }
}
