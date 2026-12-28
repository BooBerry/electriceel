package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import com.liskovsoft.leanbackassistant.media.ClipProgress;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService.State;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Reset progress: a list loaded after it with the position YouTube had before doesn't resume there. One watched since elsewhere does.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ResetProgressPositionTest {
    @Test
    public void thePositionBeforeTheResetIsNotResumed() {
        State reset = new State(new Video(), 0, 600_000, 1, 60);
        State atStart = new State(new Video(), 0, 600_000, 1);
        Video item = createLaterItem(360);

        assertFalse(VideoStateController.isStateOutdated(reset, item));
        // Not reset: YouTube's newer position
        assertTrue(VideoStateController.isStateOutdated(atStart, item));
    }

    @Test
    public void aPositionWatchedSinceIsResumed() {
        State reset = new State(new Video(), 0, 600_000, 1, 60);

        assertTrue(VideoStateController.isStateOutdated(reset, createLaterItem(480)));
    }

    /**
     * The 3 s a reset tells YouTube, however short the video: 15 % of 20 s. Watched since isn't.
     */
    @Test
    public void theResetItselfIsKnownOfAShortVideoToo() {
        for (int durationSec : new int[] {20, 29, 30, 600}) {
            State reset = new State(new Video(), 0, durationSec * 1_000, 1, 60);
            assertTrue(durationSec + " s", reset.isProgressReset(createItem(3, durationSec)));

            for (double percent : new double[] {Math.floor(300.0 / durationSec), Math.ceil(300.0 / durationSec)}) {
                Video item = new Video(); // no duration of its own
                item.percentWatched = (float) percent;
                assertTrue(durationSec + " s, " + percent, reset.isProgressReset(item));
            }

            assertFalse(durationSec + " s", reset.isProgressReset(createItem(durationSec * 8 / 10, durationSec)));
        }

        assertFalse(new State(new Video(), 0, 20_000, 1, 60).isProgressReset(createItem(6, 20)));
    }

    /**
     * 6 minutes of 2 hours watched on another device since: little, but a place of its own. Not so the reset, the place before it, nor a
     * card that tells little and no time, as without a reset.
     */
    @Test
    public void aLittleWatchedSinceIsResumed() {
        State reset = new State(new Video(), 0, 7_200_000, 1, 60);

        assertFalse(reset.isProgressReset(createItem(360, 7_200)));
        assertTrue(VideoStateController.isStateOutdated(reset, createItem(360, 7_200)));

        for (Video item : new Video[] {createItem(3, 7_200), createItem(4_320, 7_200), createPercentItem(5), createPercentItem(60)}) {
            assertTrue(reset.isProgressReset(item));
            assertFalse(VideoStateController.isStateOutdated(reset, item));
        }
    }

    private static Video createPercentItem(int percent) {
        Video item = createItem(0, 7_200);
        item.percentWatched = percent;
        return item;
    }

    /**
     * Of 10 minutes, told a second after the states
     */
    private static Video createLaterItem(int startTimeSeconds) {
        return createItem(startTimeSeconds, 600);
    }

    private static Video createItem(int startTimeSeconds, int durationSec) {
        Video item = new Video();
        item.setProgress(ClipProgress.from(startTimeSeconds * 1_000, durationSec * 1_000, System.currentTimeMillis() + 1_000));
        return item;
    }
}
