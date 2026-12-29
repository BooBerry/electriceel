package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import android.content.Context;

import com.liskovsoft.leanbackassistant.media.ClipProgress;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService.State;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu.VideoMenuPresenter;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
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

    /**
     * As YouTube tells them (MediaServiceCore's channel_payment_sorting_options and empty_subs pages): 10% on the card, the least it
     * draws, the place before that. The same card later, after a restart too, doesn't resume there. One watched since does, though it's
     * told as 10% too.
     */
    @Test
    public void thePlaceUnderYouTubesLeastIsNotResumed() {
        Context context = RuntimeEnvironment.getApplication();

        for (int[] place : new int[][] {{165, 3_275, 300}, {2_229, 34_402, 3_400}}) {
            Video video = createCard(10, place[0], place[1]);
            video.videoId = "underTheLeast";
            VideoMenuPresenter.resetProgress(context, video);
            State saved = VideoStateService.instance(context).getByVideoId(video.videoId);
            VideoStateService.instance(context).removeByVideoId(video.videoId);

            // The 3rd: of a version that saved the 10%
            for (State reset : new State[] {saved, State.from(saved.toString()), new State(video, 0, place[1] * 1_000L, 1, 10)}) {
                for (Video item : new Video[] {createCard(10, place[0], place[1]), createCard(10, 0, place[1])}) {
                    assertTrue(reset.isProgressReset(item));
                    assertFalse(VideoStateController.isStateOutdated(reset, item));
                }
            }

            for (State reset : new State[] {saved, State.from(saved.toString())}) {
                Video later = createCard(10, place[2], place[1]);
                assertFalse(reset.isProgressReset(later));
                assertTrue(VideoStateController.isStateOutdated(reset, later));
            }
        }
    }

    /**
     * Played here since the list came: its card's progress is the player's, not the place told with the list
     */
    @Test
    public void theProgressPlayedSinceIsTheOneReset() {
        assertEquals(50, createCard(50, 165, 3_275).getProgressPercent(), 0);
        assertEquals(-1, new Video().getProgressPercent(), 0);
    }

    private static Video createCard(int percent, int startTimeSeconds, int durationSec) {
        Video item = createItem(startTimeSeconds, durationSec);
        item.percentWatched = percent;
        return item;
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
