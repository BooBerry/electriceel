package com.liskovsoft.smartyoutubetv2.tv.ui.playback.previewtimebar;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Color;

import com.liskovsoft.mediaserviceinterfaces.data.MediaItemStoryboard;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;

// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class StoryboardManagerTest {
    private static final int FRAME_MS = 10_000;

    @Test
    public void frameNum_ofAVideo() {
        MediaItemStoryboard.Size size = new TestSize(320, 180, 3);

        assertEquals(0, StoryboardManager.getFrameNum(FRAME_MS - 1, size));
        // Not at the start of the frame: the positions aren't exact multiples of its duration
        assertEquals(7, StoryboardManager.getFrameNum(7 * FRAME_MS + 17, size));
    }

    /**
     * A stream of 10 months, from 24 h ago on: a position a quarter of an hour before its end. Counted with the segment's duration
     * rounded to 4.996 s, it was 2 frames (10 s) further.
     */
    @Test
    public void frameNum_ofALiveStream() {
        MediaItemStoryboard.Size size = new TestSize(159, 90, 3, 4_996_650, 4_907_082);

        assertEquals(4_907_082 + 17_114, StoryboardManager.getFrameNum(85_514_551, size));
        assertEquals(4_907_082, StoryboardManager.getFrameNum(0, size));
    }

    @Test
    public void cropFrame_largeSheet() {
        MediaItemStoryboard.Size size = new TestSize(320, 180, 3);
        Bitmap sheet = createSheet(size, 960, 540);

        for (int frame = 0; frame < 9; frame++) {
            assertFrame(frame, 320, 180, StoryboardManager.cropFrame(sheet, frame, size));
        }
    }

    @Test
    public void cropFrame_smallSheet() {
        MediaItemStoryboard.Size size = new TestSize(160, 90, 5);
        Bitmap sheet = createSheet(size, 800, 450);

        for (int frame = 0; frame < 25; frame++) {
            assertFrame(frame, 160, 90, StoryboardManager.cropFrame(sheet, frame, size));
        }
    }

    /**
     * The last sheet of a video is cut after its last frame
     */
    @Test
    public void cropFrame_lastSheet() {
        MediaItemStoryboard.Size size = new TestSize(320, 180, 3);
        Bitmap sheet = createSheet(size, 960, 360);

        assertFrame(5, 320, 180, StoryboardManager.cropFrame(sheet, 5, size));
        assertNull(StoryboardManager.cropFrame(sheet, 6, size));
    }

    /**
     * Glide draws another image into the sheet's memory later
     */
    @Test
    public void cropFrame_sheetOfOneFrame_isCopied() {
        MediaItemStoryboard.Size size = new TestSize(320, 180, 3);
        Bitmap sheet = createSheet(size, 320, 180).copy(Bitmap.Config.ARGB_8888, false);

        Bitmap frame = StoryboardManager.cropFrame(sheet, 0, size);

        assertNotSame(sheet, frame);
        assertFrame(0, 320, 180, frame);
        assertNull(StoryboardManager.cropFrame(sheet, 1, size));
    }

    /**
     * The first and the last pixel of each frame have its color
     */
    private static Bitmap createSheet(MediaItemStoryboard.Size size, int width, int height) {
        Bitmap sheet = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);

        for (int y = 0; y < height; y += size.getHeight()) {
            for (int x = 0; x < width; x += size.getWidth()) {
                int color = getColor(y / size.getHeight() * size.getColCount() + x / size.getWidth());
                sheet.setPixel(x, y, color);
                sheet.setPixel(x + size.getWidth() - 1, y + size.getHeight() - 1, color);
            }
        }

        return sheet;
    }

    private static int getColor(int frame) {
        return Color.rgb(100 + frame, 10, 20);
    }

    private static void assertFrame(int frame, int width, int height, Bitmap bitmap) {
        assertEquals(width, bitmap.getWidth());
        assertEquals(height, bitmap.getHeight());
        assertEquals(getColor(frame), bitmap.getPixel(0, 0));
        assertEquals(getColor(frame), bitmap.getPixel(width - 1, height - 1));
    }

    private static final class TestSize implements MediaItemStoryboard.Size {
        private final int mWidth;
        private final int mHeight;
        private final int mCount;
        private final long mDurationUs;
        private final int mStartNum;

        TestSize(int width, int height, int count) {
            this(width, height, count, FRAME_MS * 1_000L, 0);
        }

        TestSize(int width, int height, int count, long durationUs, int startNum) {
            mWidth = width;
            mHeight = height;
            mCount = count;
            mDurationUs = durationUs;
            mStartNum = startNum;
        }

        @Override
        public int getDurationEachMS() {
            return (int) (mDurationUs / 1_000);
        }

        @Override
        public long getDurationEachUs() {
            return mDurationUs;
        }

        @Override
        public int getStartNum() {
            return mStartNum;
        }

        @Override
        public int getWidth() {
            return mWidth;
        }

        @Override
        public int getHeight() {
            return mHeight;
        }

        @Override
        public int getRowCount() {
            return mCount;
        }

        @Override
        public int getColCount() {
            return mCount;
        }
    }
}
