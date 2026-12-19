package com.liskovsoft.smartyoutubetv2.tv.ui.modern.widgets;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertNull;

/**
 * A thumbnail is decoded at its card's size rounded up to a bucket: one cached copy whether its shelf is enlarged or not (see
 * ModernCardPresenter#bucketSize)
 */
public class ThumbSizeBucketTest {
    @Test
    public void focusedAndUnfocused_sameSize() {
        assertArrayEquals(new int[] {720, 405}, ModernCardPresenter.bucketSize(528, 297));
        assertArrayEquals(new int[] {720, 405}, ModernCardPresenter.bucketSize(640, 360));
    }

    @Test
    public void shapeKept() {
        // A short's portrait tile
        assertArrayEquals(new int[] {360, 640}, ModernCardPresenter.bucketSize(270, 480));
    }

    @Test
    public void beyondLargest_ownSize() {
        assertArrayEquals(new int[] {3000, 1688}, ModernCardPresenter.bucketSize(3000, 1688));
    }

    @Test
    public void sizeNotSet_measured() {
        assertNull(ModernCardPresenter.bucketSize(0, 297));
        assertNull(ModernCardPresenter.bucketSize(528, -1));
    }
}
