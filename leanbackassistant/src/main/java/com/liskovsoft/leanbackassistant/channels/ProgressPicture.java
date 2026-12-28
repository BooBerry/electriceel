package com.liskovsoft.leanbackassistant.channels;

import android.graphics.Bitmap;
import android.graphics.Bitmap.Config;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;

import androidx.annotation.VisibleForTesting;

/**
 * A card's thumbnail with its progress bar in it, the same as Google's Android TV launcher draws in its Play Next row (measured on the
 * screen, its 7.7.15): a white line at the bottom edge, 4 dp of the card's 114.75 dp high, on a fainter one over the card's width.
 */
final class ProgressPicture {
    /**
     * Of a full progress
     */
    static final int MAX_PROGRESS = 1_000;
    /**
     * The cards are 16:9 (see Playlist). A 4K launcher draws one about 1000 px wide.
     */
    static final int WIDTH = 1_280;
    static final int HEIGHT = 720;
    @VisibleForTesting
    static final int BAR_HEIGHT = Math.round(HEIGHT * 4 / 114.75f);
    private static final int BAR_COLOR = 0xFFFFFFFF;
    private static final int TRACK_COLOR = 0x36FFFFFF;

    private ProgressPicture() {
    }

    /**
     * @param thumbnail of any size and shape: the launcher would show its middle, so the bar is at the bottom of that
     * @param progress of MAX_PROGRESS
     */
    static Bitmap create(Bitmap thumbnail, int progress) {
        Bitmap result = Bitmap.createBitmap(WIDTH, HEIGHT, Config.ARGB_8888);
        Canvas canvas = new Canvas(result);
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);

        canvas.drawBitmap(thumbnail, getMiddle(thumbnail.getWidth(), thumbnail.getHeight()), new Rect(0, 0, WIDTH, HEIGHT), paint);

        paint.setColor(TRACK_COLOR);
        canvas.drawRect(0, HEIGHT - BAR_HEIGHT, WIDTH, HEIGHT, paint);

        paint.setColor(BAR_COLOR);
        canvas.drawRect(0, HEIGHT - BAR_HEIGHT, getBarWidth(progress), HEIGHT, paint);

        return result;
    }

    /**
     * Whole pixels: the bar's end is sharp
     */
    @VisibleForTesting
    static int getBarWidth(int progress) {
        return Math.round(WIDTH * Math.max(0, Math.min(progress, MAX_PROGRESS)) / (float) MAX_PROGRESS);
    }

    /**
     * The largest 16:9 part in the middle
     */
    private static Rect getMiddle(int width, int height) {
        int middleWidth = Math.min(width, Math.round(height * WIDTH / (float) HEIGHT));
        int middleHeight = Math.min(height, Math.round(width * HEIGHT / (float) WIDTH));
        int left = (width - middleWidth) / 2;
        int top = (height - middleHeight) / 2;

        return new Rect(left, top, left + middleWidth, top + middleHeight);
    }
}
