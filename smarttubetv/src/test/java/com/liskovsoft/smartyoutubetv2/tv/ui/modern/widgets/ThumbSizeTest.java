package com.liskovsoft.smartyoutubetv2.tv.ui.modern.widgets;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The sizes the images of the modern tiles are loaded at
 */
public class ThumbSizeTest {
    // The tiles of ModernTiles, in dp: a video of a shelf without and with the focus
    private static final float WIDTH = 264;
    private static final float HEIGHT = 148.5f;
    private static final float FOCUSED_WIDTH = 360;
    private static final float FOCUSED_HEIGHT = 202.5f;
    // The densities of a 720p, 1080p and 2160p screen
    private static final float[] DENSITIES = {1.33125f, 2, 4};
    // The Video grid scale setting
    private static final float[] SCALES = {0.5f, 0.6f, 0.7f, 0.8f, 0.9f, 1.0f, 1.1f, 1.2f, 1.25f, 1.3f, 1.35f, 1.4f, 1.5f};

    @Test
    public void shelfHasOneSizeWithAndWithoutTheFocus() {
        assertSize(720, 405, ThumbSize.of(528, 297));
        assertSize(720, 405, ThumbSize.of(720, 405));
        // The tiles of the player and its chapters
        assertSize(720, 405, ThumbSize.of(552, 309));
        assertSize(720, 405, ThumbSize.of(368, 207));
    }

    @Test
    public void shortsAndChannelsKeepTheirShape() {
        assertSize(360, 640, ThumbSize.of(297, 528));
        assertSize(360, 360, ThumbSize.of(297, 297));
        // The hybrid skin's short: a shape of its own
        assertSize(360, 600, ThumbSize.of(240, 400));
    }

    @Test
    public void isNeverSmallerThanTheTile() {
        assertSize(360, 203, ThumbSize.of(360, 203));
        assertSize(720, 405, ThumbSize.of(361, 203));
        assertSize(1440, 810, ThumbSize.of(1440, 810));
    }

    /**
     * Tiles of the same step have the very same size, whatever their pixels were rounded to: Glide's caches share it
     */
    @Test
    public void roundedTilesOfAStepHaveTheSameSize() {
        for (float density : DENSITIES) {
            for (float scale : SCALES) {
                String message = "Density " + density + ", scale " + scale;
                ThumbSize size = ofTile(WIDTH, HEIGHT, density, scale);
                ThumbSize focused = ofTile(FOCUSED_WIDTH, FOCUSED_HEIGHT, density, scale);

                assertEquals(message, Math.round(size.width * 9 / 16f), size.height);
                assertEquals(message, Math.round(focused.width * 9 / 16f), focused.height);
                assertTrue(message, focused.covers(size));
                assertEquals(message, size.width == focused.width, size.covers(focused));
            }
        }
    }

    @Test
    public void imageOfAnotherShapeIsNotGood() {
        ThumbSize video = ThumbSize.of(720, 405);
        ThumbSize shorts = ThumbSize.of(297, 528);

        assertFalse(shorts.covers(video));
        assertFalse(video.covers(shorts));
        assertTrue(video.covers(video));
        assertTrue(shorts.covers(shorts));
    }

    /**
     * As ModernTiles.size
     */
    private static ThumbSize ofTile(float widthDp, float heightDp, float density, float scale) {
        return ThumbSize.of(Math.round(Math.round(widthDp * density) * scale), Math.round(Math.round(heightDp * density) * scale));
    }

    private static void assertSize(int width, int height, ThumbSize size) {
        assertEquals(width + "x" + height, size.width + "x" + size.height);
    }
}
