package com.liskovsoft.smartyoutubetv2.tv.ui.modern.browse;

import com.liskovsoft.smartyoutubetv2.tv.ui.modern.widgets.ModernCardPresenterAccess;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;

/**
 * A shelf that grows on focus decodes its images at one size, focused or not (see ModernRowsView#getDecodeSize): the regular and grown
 * sizes of a grid scale round to different buckets or heights, two decodes and cache entries of an image
 */
public class ShelfDecodeSizeTest {
    // modern_dimens.xml, dp
    private static final float WIDTH = 264;
    private static final float HEIGHT = 148.5f;
    private static final float FOCUSED_WIDTH = 360;
    private static final float FOCUSED_HEIGHT = 202.5f;

    @Test
    public void growingShelf_oneSizeFocusedOrNot() {
        for (float density : new float[] {1f, 1.5f, 2f}) {
            for (float scale : new float[] {0.9f, 1f, 1.1f}) {
                int[] regular = request(false, true, density, scale, false);
                int[] focused = request(false, true, density, scale, true);

                assertArrayEquals("density " + density + ", scale " + scale, focused, regular);
            }
        }
    }

    /**
     * The cards of a Shorts shelf keep their own portrait size
     */
    @Test
    public void shorts_ownSize() {
        assertArrayEquals(new int[] {270, 480}, ModernRowsView.getDecodeSize(true, true, 270, 480, 720, 405));
    }

    /**
     * A shelf that doesn't grow (hybrid skin): the card's size
     */
    @Test
    public void notGrowing_ownSize() {
        assertArrayEquals(new int[] {528, 297}, ModernRowsView.getDecodeSize(false, false, 528, 297, 720, 405));
    }

    /**
     * The bucketed request, the sizes as ModernTiles#size makes them: dimension pixels (rounded) at the grid scale (rounded)
     */
    private static int[] request(boolean shorts, boolean enlarge, float density, float scale, boolean focused) {
        int width = size(WIDTH, density, scale);
        int height = size(HEIGHT, density, scale);
        int focusedWidth = size(FOCUSED_WIDTH, density, scale);
        int focusedHeight = size(FOCUSED_HEIGHT, density, scale);
        int[] decode = ModernRowsView.getDecodeSize(shorts, enlarge, focused ? focusedWidth : width, focused ? focusedHeight : height,
                focusedWidth, focusedHeight);

        return ModernCardPresenterAccess.bucketSize(decode[0], decode[1]);
    }

    private static int size(float dp, float density, float scale) {
        return Math.round(Math.round(dp * density) * scale);
    }
}
