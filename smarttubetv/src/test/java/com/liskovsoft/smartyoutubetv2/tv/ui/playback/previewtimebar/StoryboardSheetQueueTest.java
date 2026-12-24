package com.liskovsoft.smartyoutubetv2.tv.ui.playback.previewtimebar;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class StoryboardSheetQueueTest {
    private static final int NONE = StoryboardSheetQueue.NONE;
    private static final int FRAMES_PER_SHEET = 9;
    private static final int LAST_SHEET = 39;
    private final StoryboardSheetQueue<String> mQueue = new StoryboardSheetQueue<>();

    @Before
    public void setUp() {
        mQueue.reset(LAST_SHEET);
    }

    @Test
    public void nothingAskedFor_nothingLoads() {
        assertEquals(NONE, mQueue.start());
    }

    @Test
    public void oneSheetLoadsAtATime_thenTheLatest() {
        showSingle(4);
        assertEquals(0, mQueue.start());

        // The seek goes on while the sheet loads
        for (int index = 14; index <= 104; index += 10) {
            showSingle(index);
            assertEquals(NONE, mQueue.start());
        }

        assertEquals("A preview a bit behind, not one that stands still", Collections.singletonList(4), finish(0));
        assertEquals("None of the sheets between them", 104 / FRAMES_PER_SHEET, mQueue.start());
        assertEquals(Collections.singletonList(104), finish(104 / FRAMES_PER_SHEET));
    }

    /**
     * 5 seconds of a key repeating each 50 ms, each time on another sheet, a sheet loading for 200 ms: no more sheets than fit in the time
     */
    @Test
    public void heldKey_loadsNoMoreThanFits() {
        mQueue.reset(1_000);
        int loading = NONE;
        int started = 0;

        for (int step = 0; step < 100; step++) {
            if (step % 4 == 0 && loading != NONE) {
                finish(loading);
                loading = NONE;
            }

            showSingle(step * 20);
            int sheet = mQueue.start();

            if (sheet != NONE) {
                assertEquals("The one of the latest frame", step * 20 / FRAMES_PER_SHEET, sheet);
                loading = sheet;
                started++;
            }
        }

        assertEquals(25, started);
    }

    @Test
    public void carousel_loadsEachSheetOnce() {
        // Frames 6-12: the sheets 0 and 1
        mQueue.setShownFrames(6, 12);
        add(6, 7, 8, 9, 10, 11, 12);

        assertEquals(1, mQueue.start());
        assertEquals(Arrays.asList(9, 10, 11, 12), finish(1));
        assertEquals(0, mQueue.start());
        assertEquals(Arrays.asList(6, 7, 8), finish(0));
    }

    @Test
    public void carousel_keepsTheFramesStillShown() {
        mQueue.setShownFrames(6, 12);
        add(6, 7, 8, 9, 10, 11, 12);
        assertEquals(1, mQueue.start());

        // A step to the right
        mQueue.setShownFrames(8, 14);
        add(13, 14);

        assertEquals(Arrays.asList(9, 10, 11, 12, 13, 14), finish(1));
        assertEquals(0, mQueue.start());
        assertEquals(Collections.singletonList(8), finish(0));
    }

    @Test
    public void loadsAheadToTheRight() {
        load(10);

        assertEquals(Arrays.asList(2, 3, 4), loadAll());
    }

    @Test
    public void loadsAheadToTheLeft() {
        load(100);
        load(50);

        assertEquals(Arrays.asList(4, 3, 2), loadAll());
    }

    @Test
    public void loadsAhead_onlyWhatIsNew() {
        load(10);
        assertEquals(Arrays.asList(2, 3, 4), loadAll());

        load(20);
        assertEquals(Collections.singletonList(5), loadAll());
    }

    @Test
    public void loadsAhead_onlySheetsThatExist() {
        load((LAST_SHEET - 1) * FRAMES_PER_SHEET);
        assertEquals(Collections.singletonList(LAST_SHEET), loadAll());

        mQueue.reset(LAST_SHEET);
        load(2 * FRAMES_PER_SHEET);
        load(FRAMES_PER_SHEET);
        assertEquals(Collections.singletonList(0), loadAll());
    }

    @Test
    public void frameAskedFor_goesBeforeTheSheetsAhead() {
        load(10);
        assertEquals(2, mQueue.start());
        showSingle(200);

        assertTrue(finish(2).isEmpty());
        assertEquals(200 / FRAMES_PER_SHEET, mQueue.start());
    }

    @Test
    public void frameOfASheetLoadingAhead_isGivenWithIt() {
        load(10);
        assertEquals(2, mQueue.start());
        showSingle(18);

        assertEquals(Collections.singletonList(18), finish(2));
    }

    @Test
    public void failedSheet_isTriedAgainOnlyWhenAskedFor() {
        showSingle(10);
        assertEquals(1, mQueue.start());
        finish(1);
        assertEquals(Arrays.asList(2, 3, 4), loadAll());

        showSingle(11);
        assertEquals(1, mQueue.start());
    }

    /**
     * Another storyboard of the same video: they're asked of it
     */
    @Test
    public void framesThatWait_areGiven() {
        mQueue.setShownFrames(6, 12);
        add(6, 7, 8, 9, 10, 11, 12);
        assertEquals(1, mQueue.start());
        finish(1);

        assertEquals(new HashSet<>(Arrays.asList(6, 7, 8)), mQueue.getFrames().keySet());
        assertEquals("They wait still", 0, mQueue.start());
    }

    @Test
    public void reset_forgetsTheVideo() {
        showSingle(200);
        assertEquals(200 / FRAMES_PER_SHEET, mQueue.start());
        mQueue.reset(LAST_SHEET);

        assertEquals(NONE, mQueue.start());
        load(1);
        assertEquals("To the right again", Arrays.asList(1, 2, 3), loadAll());
    }

    private void showSingle(int index) {
        mQueue.setShownFrames(index, index);
        add(index);
    }

    private void add(int... indexes) {
        for (int index : indexes) {
            mQueue.add(index, index / FRAMES_PER_SHEET, "frame" + index);
        }
    }

    private void load(int index) {
        showSingle(index);
        int sheet = index / FRAMES_PER_SHEET;
        assertEquals(sheet, mQueue.start());
        assertEquals(Collections.singletonList(index), finish(sheet));
    }

    /**
     * What else loads, till there's nothing
     */
    private List<Integer> loadAll() {
        List<Integer> result = new ArrayList<>();
        int sheet;

        while ((sheet = mQueue.start()) != NONE) {
            result.add(sheet);
            finish(sheet);
        }

        return result;
    }

    private List<Integer> finish(int sheet) {
        List<Integer> result = new ArrayList<>();

        mQueue.finish(sheet).forEach((index, request) -> {
            assertEquals("frame" + index, request);
            result.add(index);
        });

        return result;
    }
}
