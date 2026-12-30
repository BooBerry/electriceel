package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import com.liskovsoft.leanbackassistant.media.ClipProgress;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService.State;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.lang.reflect.Proxy;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * electriceel #260: a video opened from a home screen card started from 0:00 when it was watched on another device
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class HomeScreenCardResumeTest {
    private static final long DURATION_MS = 1_972_000;
    private static final String VIDEO_ID = "9lKpEOEbr0U";
    private final TestStateController mController = new TestStateController();

    @Before
    public void setUp() {
        getGeneralData().setHistoryState(GeneralData.HISTORY_PAUSED); // nothing is sent to YouTube
        getStateService().clear();
    }

    @After
    public void tearDown() {
        getGeneralData().setHistoryState(GeneralData.HISTORY_AUTO);
        ShadowLooper.idleMainLooper(); // it's written: the preferences outlive the test
        getStateService().clear();
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void neverPlayedHereItResumesFromTheCards() {
        mController.open(card(600_000, System.currentTimeMillis()));

        assertEquals(600_000, mController.mPositionMs);
    }

    @Test
    public void watchedToTheEndItStartsAgain() {
        mController.open(card(DURATION_MS, System.currentTimeMillis()));

        assertEquals(0, mController.mPositionMs);
    }

    /**
     * Watched on another device after it was here
     */
    @Test
    public void aNewerCardWins() {
        getStateService().save(new State(video(), 60_000, DURATION_MS, 1.0f));

        mController.open(card(600_000, System.currentTimeMillis() + 60_000));

        assertEquals(600_000, mController.mPositionMs);
    }

    /**
     * Watched on here since the card was published: not sent back to its place
     */
    @Test
    public void anOlderCardDoesNot() throws InterruptedException {
        getStateService().save(new State(video(), 1_200_000, DURATION_MS, 1.0f));
        Thread.sleep(5); // the video opened is newer than the place saved, its card isn't

        mController.open(card(600_000, System.currentTimeMillis() - 60_000));

        assertEquals(1_200_000, mController.mPositionMs);
    }

    /**
     * The history is paused (see setUp): left at 20:00, a list loaded after that still has YouTube's place from before
     */
    @Test
    public void thePlaceYouTubeStillHasDoesNotWinWithTheHistoryPaused() {
        mController.open(card(600_000, System.currentTimeMillis()));
        mController.mHasMedia = true;
        mController.mPositionMs = 1_200_000;
        mController.onEngineReleased();

        mController.open(card(600_000, System.currentTimeMillis() + 60_000));
        assertEquals(1_200_000, mController.mPositionMs);

        // Watched on another device since
        mController.open(card(1_600_000, System.currentTimeMillis() + 60_000));
        assertEquals(1_600_000, mController.mPositionMs);
    }

    /**
     * The same, watched to its end and again from its start
     */
    @Test
    public void thePlaceYouTubeStillHasDoesNotWinAfterTheEndEither() {
        mController.open(card(600_000, System.currentTimeMillis()));
        mController.mHasMedia = true;
        mController.mPositionMs = DURATION_MS;
        mController.onEngineReleased();

        mController.open(card(600_000, System.currentTimeMillis() + 60_000));
        assertEquals(0, mController.mPositionMs);
        mController.mPositionMs = 1_200_000;
        mController.onEngineReleased();

        mController.open(card(600_000, System.currentTimeMillis() + 60_000));
        assertEquals(1_200_000, mController.mPositionMs);
    }

    /**
     * YouTube tells no place, e.g. with the history paused
     */
    @Test
    public void aCardWithoutAPlaceDoesNot() {
        getStateService().save(new State(video(), 1_200_000, DURATION_MS, 1.0f));

        mController.open(card(0, System.currentTimeMillis() + 60_000));

        assertEquals(1_200_000, mController.mPositionMs);
    }

    /**
     * Another account is about to be selected: saved once, as the account the video was played as
     */
    @Test
    public void aVideoLeftIsNotSavedAgain() {
        mController.open(video());
        mController.mHasMedia = true;
        mController.mPositionMs = 300_000;

        mController.leaveVideo();
        assertEquals(300_000, getStateService().getByVideoId(VIDEO_ID).positionMs);

        // The other account's from here
        getStateService().clear();
        mController.mPositionMs = 310_000;
        Video next = video();
        next.videoId = "dQw4w9WgXcQ";
        mController.onNewVideo(next);
        assertNull(getStateService().getByVideoId(VIDEO_ID));

        // The next one is saved again
        mController.mVideo = next;
        mController.mPositionMs = 20_000;
        mController.onEngineReleased();
        assertEquals(20_000, getStateService().getByVideoId("dQw4w9WgXcQ").positionMs);
    }

    /**
     * The same video opened from the other account's card
     */
    @Test
    public void theSameVideoIsSavedAsTheOtherAccountOnceOpened() {
        mController.open(video());
        mController.mHasMedia = true;
        mController.mPositionMs = 300_000;
        mController.leaveVideo();
        getStateService().clear();

        mController.open(card(600_000, System.currentTimeMillis()));
        assertEquals(600_000, mController.mPositionMs);

        mController.onEngineReleased();
        assertEquals(600_000, getStateService().getByVideoId(VIDEO_ID).positionMs);
    }

    private static Video card(long positionMs, long timeMs) {
        Video video = video();
        video.setProgress(ClipProgress.from(positionMs, DURATION_MS, timeMs));
        return video;
    }

    private static Video video() {
        Video video = new Video();
        video.videoId = VIDEO_ID;
        return video;
    }

    private static GeneralData getGeneralData() {
        return GeneralData.instance(RuntimeEnvironment.getApplication());
    }

    private static VideoStateService getStateService() {
        return VideoStateService.instance(RuntimeEnvironment.getApplication());
    }

    /**
     * With a player of a video of {@link #DURATION_MS}, the position at the last one set. It returns the defaults (false, 0, null) for
     * every other call.
     */
    private static class TestStateController extends VideoStateController {
        private long mPositionMs;
        private boolean mHasMedia;
        private Video mVideo;
        private final PlaybackView mPlayer = (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(),
                new Class<?>[]{PlaybackView.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "setPositionMs":
                        case "setResumePositionMs":
                            mPositionMs = (Long) args[0];
                            return null;
                        case "getPositionMs":
                            return mPositionMs;
                        case "getDurationMs":
                            return DURATION_MS;
                        case "containsMedia":
                            return mHasMedia;
                    }

                    Class<?> type = method.getReturnType();

                    if (type == boolean.class) {
                        return false;
                    } else if (type == int.class) {
                        return 0;
                    } else if (type == long.class) {
                        return 0L;
                    } else if (type == float.class) {
                        return 0f;
                    } else if (type == double.class) {
                        return 0d;
                    }

                    return null;
                });

        private TestStateController() {
            setAltContext(RuntimeEnvironment.getApplication());
        }

        @Override
        public PlaybackView getPlayer() {
            return mPlayer;
        }

        @Override
        public Video getVideo() {
            return mVideo;
        }

        /**
         * The player's calls when a video is opened: the new video, then the loaded stream
         */
        private void open(Video video) {
            onNewVideo(video);
            mVideo = video;
            mPositionMs = 0;
            onVideoLoaded(video);
        }
    }
}
