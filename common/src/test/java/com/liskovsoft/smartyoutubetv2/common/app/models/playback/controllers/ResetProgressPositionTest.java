package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import android.content.Context;

import com.liskovsoft.leanbackassistant.media.ClipProgress;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService.State;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu.VideoMenuPresenter;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.lang.reflect.Proxy;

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
            assertTrue(durationSec + " s", reset.isOldProgress(createItem(3, durationSec)));

            for (double percent : new double[] {Math.floor(300.0 / durationSec), Math.ceil(300.0 / durationSec)}) {
                Video item = new Video(); // no duration of its own
                item.percentWatched = (float) percent;
                assertTrue(durationSec + " s, " + percent, reset.isOldProgress(item));
            }

            assertFalse(durationSec + " s", reset.isOldProgress(createItem(durationSec * 8 / 10, durationSec)));
        }

        assertFalse(new State(new Video(), 0, 20_000, 1, 60).isOldProgress(createItem(6, 20)));
    }

    /**
     * 6 minutes of 2 hours watched on another device since: little, but a place of its own. Not so the reset, the place before it, nor a
     * card that tells little and no time, as without a reset.
     */
    @Test
    public void aLittleWatchedSinceIsResumed() {
        State reset = new State(new Video(), 0, 7_200_000, 1, 60);

        assertFalse(reset.isOldProgress(createItem(360, 7_200)));
        assertTrue(VideoStateController.isStateOutdated(reset, createItem(360, 7_200)));

        for (Video item : new Video[] {createItem(3, 7_200), createItem(4_320, 7_200), createPercentItem(5), createPercentItem(60)}) {
            assertTrue(reset.isOldProgress(item));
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
                    assertTrue(reset.isOldProgress(item));
                    assertFalse(VideoStateController.isStateOutdated(reset, item));
                }
            }

            for (State reset : new State[] {saved, State.from(saved.toString())}) {
                Video later = createCard(10, place[2], place[1]);
                assertFalse(reset.isOldProgress(later));
                assertTrue(VideoStateController.isStateOutdated(reset, later));
            }
        }
    }

    /**
     * Left at 12 minutes of an hour on YouTube, played here to the 30th with the history paused: neither is resumed, whichever a list
     * tells later (the 30th: a history write that came late), after a restart too. The 42nd is from being watched since.
     */
    @Test
    public void neitherThePlaceHereNorYouTubesIsResumed() {
        for (int[] place : new int[][] {{20, 720, 3_600, 1_800, 2_520}, {10, 165, 3_275, 1_600, 2_500}, {20, 0, 3_600, 1_800, 2_520}}) {
            Video card = createCard(place[0], place[1], place[2]);
            Video played = Video.from(card); // the player's own
            played.sync(new State(played, place[3] * 1_000L, place[2] * 1_000L));
            card.sync(played);

            for (Video video : new Video[] {card, played, played.copy()}) {
                assertTrue(video.percentWatched > 40);

                for (State reset : reset(video, place[2])) {
                    assertReset(reset, createCard(place[0], place[1], place[2]));
                    assertReset(reset, createCard(50, place[3], place[2]));
                    assertReset(reset, createCard(10, 3, place[2]));
                    assertWatchedSince(reset, createCard(70, place[4], place[2]));
                }
            }
        }
    }

    /**
     * YouTube's 5% told as 10%, played here to 10% or next to it: that's the player's, not YouTube's least
     */
    @Test
    public void theLeastPlayedHereIsNotYouTubes() {
        for (int leftSec : new int[] {359, 360, 361}) {
            Video card = createCard(10, 180, 3_600);
            Video played = Video.from(card);
            played.sync(new State(played, leftSec * 1_000L, 3_600_000));
            card.sync(played);

            for (Video video : new Video[] {card, played, played.copy(), Video.from(played)}) {
                for (State reset : reset(video, 3_600)) {
                    assertEquals(leftSec / 36f, reset.resetPercent, 0.01);
                    assertEquals(5, reset.resetServicePercent, 0.01);
                    assertReset(reset, createCard(10, leftSec, 3_600));
                    assertReset(reset, createCard(10, 180, 3_600));
                    assertWatchedSince(reset, createCard(20, 720, 3_600));
                }
            }
        }

        // Not played here
        for (State reset : reset(createCard(10, 180, 3_600), 3_600)) {
            assertEquals(5, reset.resetPercent, 0.01);
            assertWatchedSince(reset, createCard(10, 360, 3_600));
        }
    }

    /**
     * Reset at 10% or next to it, the time known: 3 minutes watched since are told as 10% too
     */
    @Test
    public void aTimeAtTheLeastIsKnownToo() {
        for (int startSec : new int[] {359, 360, 361}) {
            for (State reset : reset(createCard(10, startSec, 3_600), 3_600)) {
                assertReset(reset, createCard(10, startSec, 3_600));
                assertReset(reset, createCard(10, 3, 3_600));
                assertWatchedSince(reset, createCard(10, 180, 3_600));
            }
        }

        // No time told: either may be the one before
        for (State reset : reset(createCard(10, 0, 3_600), 3_600)) {
            assertReset(reset, createCard(10, 180, 3_600));
            assertReset(reset, createCard(10, 360, 3_600));
            assertWatchedSince(reset, createCard(30, 1_080, 3_600));
        }

        // As the version before saved it
        State old = State.from(new State(new Video(), 0, 3_600_000, 1, 10).toString().replace("&sf;-1.0&sf;false", ""));
        assertEquals(10, old.resetPercent, 0);
        assertEquals(-1, old.resetServicePercent, 0);
        assertReset(old, createCard(10, 180, 3_600));
    }

    private static void assertReset(State reset, Video item) {
        assertTrue(reset.isOldProgress(item));
        assertFalse(VideoStateController.isStateOutdated(reset, item));
    }

    private static void assertWatchedSince(State reset, Video item) {
        assertFalse(reset.isOldProgress(item));
        assertTrue(VideoStateController.isStateOutdated(reset, item));
    }

    /**
     * As it's kept, and as read after a restart
     */
    private static State[] reset(Video video, int durationSec) {
        Context context = RuntimeEnvironment.getApplication();
        VideoStateService service = VideoStateService.instance(context);
        service.save(new State(video, 0, durationSec * 1_000L)); // a copy has no duration of its own
        VideoMenuPresenter.resetProgress(context, video);
        State saved = service.getByVideoId(video.videoId);
        service.removeByVideoId(video.videoId);
        return new State[] {saved, State.from(saved.toString())};
    }

    /**
     * As YouTube tells it, the percents and the time each on its own (0: no time), after the states
     */
    private static Video createCard(int percent, int startTimeSeconds, int durationSec) {
        MediaItem item = (MediaItem) Proxy.newProxyInstance(MediaItem.class.getClassLoader(), new Class<?>[] {MediaItem.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "getVideoId":
                    return "resetCard";
                case "getPercentWatched":
                    return percent;
                case "getStartTimeSeconds":
                    return startTimeSeconds > 0 ? startTimeSeconds : -1;
                case "getDurationMs":
                    return durationSec * 1_000L;
                default:
                    Class<?> type = method.getReturnType();
                    return type == boolean.class ? (Object) false : type == int.class ? (Object) 0 : type == long.class ? (Object) 0L : null;
            }
        });
        Video video = Video.from(item);
        ReflectionHelpers.setField(video, "positionTimeMs", System.currentTimeMillis() + 1_000);
        return video;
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
