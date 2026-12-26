package com.liskovsoft.leanbackassistant.channels;

import android.graphics.Bitmap;
import android.graphics.Bitmap.Config;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.GraphicsMode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

/**
 * electriceel #260: the bar as a part of a card's picture. The module has no tests of its own: here, in its package.
 */
@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.Config(sdk = 28)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ProgressPictureTest {
    private static final int GREEN = 0xFF00FF00;
    private static final int LAST_ROW = ProgressPicture.HEIGHT - 1;
    private static final int FIRST_BAR_ROW = ProgressPicture.HEIGHT - ProgressPicture.BAR_HEIGHT;

    @Test
    public void theBarEndsAtTheProgress() {
        Bitmap picture = ProgressPicture.create(filled(1_280, 720, Color.BLACK), 250);

        for (int y : new int[]{FIRST_BAR_ROW, LAST_ROW}) {
            assertEquals(Color.WHITE, picture.getPixel(0, y));
            assertEquals(Color.WHITE, picture.getPixel(319, y));
            assertGrey(picture.getPixel(320, y));
            assertGrey(picture.getPixel(ProgressPicture.WIDTH - 1, y));
        }

        assertEquals("nothing above the bar", Color.BLACK, picture.getPixel(0, FIRST_BAR_ROW - 1));
    }

    @Test
    public void aFullBarFillsTheCard() {
        Bitmap picture = ProgressPicture.create(filled(1_280, 720, Color.BLACK), ProgressPicture.MAX_PROGRESS);

        assertEquals(Color.WHITE, picture.getPixel(ProgressPicture.WIDTH - 1, LAST_ROW));
        assertEquals(ProgressPicture.WIDTH, ProgressPicture.getBarWidth(ProgressPicture.MAX_PROGRESS + 1));
        assertEquals(0, ProgressPicture.getBarWidth(-1));
    }

    /**
     * Measured on the screen: the launcher's own is 8 px of a card 229.5 px high. A card added to Play Next has both for a while, one over
     * the other.
     */
    @Test
    public void theBarIsAsHighAsTheLaunchers() {
        assertEquals(8, ProgressPicture.BAR_HEIGHT * 229.5 / ProgressPicture.HEIGHT, 0.1);
    }

    @Test
    public void thePictureIsAsItWasAboveTheBar() {
        Bitmap picture = ProgressPicture.create(filled(1_280, 720, GREEN), 1);

        for (int y = 0; y < FIRST_BAR_ROW; y++) {
            assertEquals(GREEN, picture.getPixel(640, y));
        }

        assertNotEquals("the bar's track", GREEN, picture.getPixel(640, FIRST_BAR_ROW));
    }

    /**
     * Any thumbnail makes the same card. A 4:3 one loses its bars, as the launcher would cut them off: the progress bar with them, if it
     * was at the bottom of the whole.
     */
    @Test
    public void onlyTheMiddleOfAnotherShapeIsThere() {
        Bitmap letterboxed = filled(640, 480, Color.RED);
        fill(letterboxed, 0, 60, 640, 420, GREEN);

        assertAllGreen(ProgressPicture.create(letterboxed, 500));

        Bitmap wide = filled(1_000, 360, Color.RED);
        fill(wide, 180, 0, 820, 360, GREEN);

        assertAllGreen(ProgressPicture.create(wide, 500));
        assertAllGreen(ProgressPicture.create(filled(320, 180, GREEN), 500));
    }

    private static void assertAllGreen(Bitmap picture) {
        assertEquals(ProgressPicture.WIDTH, picture.getWidth());
        assertEquals(ProgressPicture.HEIGHT, picture.getHeight());

        for (int x : new int[]{2, ProgressPicture.WIDTH / 2, ProgressPicture.WIDTH - 3}) {
            assertEquals(GREEN, picture.getPixel(x, 2));
            assertEquals(GREEN, picture.getPixel(x, ProgressPicture.HEIGHT / 2));
        }

        assertEquals(Color.WHITE, picture.getPixel(ProgressPicture.WIDTH / 2 - 1, LAST_ROW));
    }

    /**
     * The launcher's own track on a black picture
     */
    private static void assertGrey(int color) {
        assertEquals(0x36, Color.red(color), 1);
        assertEquals(Color.red(color), Color.blue(color));
    }

    private static Bitmap filled(int width, int height, int color) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Config.ARGB_8888);
        bitmap.eraseColor(color);
        return bitmap;
    }

    private static void fill(Bitmap bitmap, int left, int top, int right, int bottom, int color) {
        Paint paint = new Paint();
        paint.setColor(color);
        new Canvas(bitmap).drawRect(left, top, right, bottom, paint);
    }
}
