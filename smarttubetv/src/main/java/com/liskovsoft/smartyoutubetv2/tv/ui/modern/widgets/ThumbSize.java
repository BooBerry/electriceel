package com.liskovsoft.smartyoutubetv2.tv.ui.modern.widgets;

/**
 * The size an image is loaded at for a tile: the tile's, rounded up to a step. The tiles of a shelf with and without the focus
 * (528 and 720 px wide on a 1080p screen), the ones of a grid and of the player get the same one, so they share an image in
 * Glide's caches, and a shelf that takes the focus shows the one it has.
 */
final class ThumbSize {
    // The widths are its multiples: 360, 720, 1080...
    private static final int WIDTH_STEP = 360;
    // Height to width of a video, a short and a channel
    private static final float[] SHAPES = {9 / 16f, 16 / 9f, 1f};
    // Of one shape: sizes in whole pixels are off by a little, e.g. 317x179 px is 16:9
    private static final float SHAPE_TOLERANCE = 0.02f;
    final int width;
    final int height;

    private ThumbSize(int width, int height) {
        this.width = width;
        this.height = height;
    }

    static ThumbSize of(int tileWidth, int tileHeight) {
        int width = (tileWidth + WIDTH_STEP - 1) / WIDTH_STEP * WIDTH_STEP;
        float shape = (float) tileHeight / tileWidth;

        // The exact one: one size a step, whatever the tile's was rounded to
        for (float exact : SHAPES) {
            if (isSameShape(shape, exact)) {
                shape = exact;
                break;
            }
        }

        return new ThumbSize(width, Math.round(width * shape));
    }

    /**
     * An image of this size is good for a tile of the other one: it isn't enlarged, nor cut to another shape
     */
    boolean covers(ThumbSize other) {
        return width >= other.width && isSameShape((float) height / width, (float) other.height / other.width);
    }

    private static boolean isSameShape(float shape, float other) {
        return Math.abs(shape - other) <= other * SHAPE_TOLERANCE;
    }
}
