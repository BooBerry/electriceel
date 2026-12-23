package com.liskovsoft.smartyoutubetv2.common.misc;

import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Cards chosen on their grid (see BrowsePresenter.chooseHistoryItems)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class CardSelectionTest {
    private final CardSelection mSelection = new CardSelection();
    private final Video mFirst = video("a");
    private final Video mSecond = video("b");
    private final Video mThird = video("c");
    private VideoGroup mGrid;
    private int mChanges;

    @Before
    public void setUp() {
        GlobalPreferences.instance(RuntimeEnvironment.getApplication());
        mGrid = VideoGroup.from(new ArrayList<>(Arrays.asList(mFirst, mSecond, mThird)));
        mSelection.addListener(() -> mChanges++);
    }

    @Test
    public void nothingIsChosenBeforeItStarts() {
        assertFalse(mSelection.isActive());
        assertFalse(mSelection.isSelectable(mFirst));

        mSelection.toggle(mFirst);
        mSelection.end();

        assertTrue(mSelection.getChosen().isEmpty());
        assertEquals(0, mChanges);
    }

    @Test
    public void startsWithTheCardOfTheMenuAndTogglesTheOthers() {
        mSelection.start(mGrid, mThird);

        assertTrue(mSelection.isActive());
        assertTrue(mSelection.isChosen(mThird));
        assertTrue(mSelection.isSelectable(mFirst));
        assertFalse(mSelection.isChosen(mFirst));

        mSelection.toggle(mFirst);
        mSelection.toggle(mSecond);
        mSelection.toggle(mSecond);

        // In the order of the grid, not the one they were chosen in
        assertEquals(Arrays.asList(mFirst, mThird), mSelection.getChosen());
        assertEquals(4, mChanges);
    }

    /**
     * It goes on with none chosen: only Back, Cancel or the section loaded again ends it
     */
    @Test
    public void uncheckingTheLastOneDoesntEndIt() {
        mSelection.start(mGrid, mFirst);
        mSelection.toggle(mFirst);

        assertTrue(mSelection.getChosen().isEmpty());
        assertTrue(mSelection.isActive());
    }

    @Test
    public void endForgetsTheChosenOnes() {
        mSelection.start(mGrid, mFirst);
        mSelection.end();

        assertFalse(mSelection.isActive());
        assertFalse(mSelection.isChosen(mFirst));
        assertFalse(mSelection.isSelectable(mSecond));

        mSelection.start(mGrid, mSecond);

        assertEquals(Collections.singletonList(mSecond), mSelection.getChosen());
    }

    /**
     * A grid collects its pages in one group (see VideoGroup.from)
     */
    @Test
    public void theCardsOfTheNextPageCanBeChosen() {
        mSelection.start(mGrid, mFirst);
        Video next = video("d");
        mGrid.add(next);

        mSelection.toggle(next);

        assertEquals(Arrays.asList(mFirst, next), mSelection.getChosen());
    }

    /**
     * The same video on another grid (e.g. the section loaded again), and a card without a video
     */
    @Test
    public void onlyTheCardsOfTheGridCanBeChosen() {
        mSelection.start(mGrid, mFirst);
        Video same = video("a");
        VideoGroup other = VideoGroup.from(new ArrayList<>(Collections.singletonList(same)));
        Video deleted = video(null);
        deleted.setGroup(mGrid);

        for (Video video : new Video[] {same, deleted, null}) {
            assertFalse(mSelection.isSelectable(video));
            mSelection.toggle(video);
        }

        assertEquals(1, other.getSize());
        assertEquals(Collections.singletonList(mFirst), mSelection.getChosen());
    }

    /**
     * E.g. hidden by a filter meanwhile: it isn't on the screen, so it isn't removed with the others
     */
    @Test
    public void aCardGoneFromTheGridIsntChosenAnymore() {
        mSelection.start(mGrid, mFirst);
        mSelection.toggle(mSecond);
        mGrid.remove(mFirst);

        assertEquals(Collections.singletonList(mSecond), mSelection.getChosen());
    }

    private static Video video(String videoId) {
        Video video = new Video();
        video.videoId = videoId;
        video.title = "Title of " + videoId;

        return video;
    }
}
