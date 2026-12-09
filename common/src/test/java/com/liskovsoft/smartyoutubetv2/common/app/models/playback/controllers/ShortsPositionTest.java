package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService.State;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.lang.reflect.Proxy;

import static org.junit.Assert.assertEquals;

/**
 * As YouTube's, a Short starts from its beginning: opened again from the history after it was played, it resumed. Remember position
 * of Shorts keeps where it was left. Only Shorts: a normal video as short is as it was (see Remember position of short videos).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ShortsPositionTest {
    private static final long DURATION_MS = 45_000;
    private static final long LEFT_AT_MS = 20_000;

    @Before
    public void setUp() {
        getStateService().clear();
        setOptions(false, false);
    }

    @After
    public void tearDown() {
        getStateService().clear();
        setOptions(false, false);
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    /**
     * Played to 20 s, then opened again from its card in the history: the player had it still
     */
    @Test
    public void aShortOpenedAgainStartsFromTheBeginning() {
        TestStateController controller = new TestStateController();
        controller.open(shortVideo());
        controller.player.positionMs = LEFT_AT_MS;

        controller.open(shortVideo());

        assertEquals(0, controller.player.positionMs);
    }

    /**
     * Not by Remember position of short videos: that one is for normal videos
     */
    @Test
    public void aShortStartsFromTheBeginningWithTheShortVideosOptionOn() {
        setOptions(false, true);
        getStateService().save(new State(shortVideo(), LEFT_AT_MS, DURATION_MS, 1.0f));
        TestStateController controller = new TestStateController();

        controller.open(shortVideo());

        assertEquals(0, controller.player.positionMs);
    }

    @Test
    public void rememberPositionOfShortsResumesIt() {
        setOptions(true, false);
        getStateService().save(new State(shortVideo(), LEFT_AT_MS, DURATION_MS, 1.0f));
        TestStateController controller = new TestStateController();

        controller.open(shortVideo());

        assertEquals(LEFT_AT_MS, controller.player.positionMs);
    }

    @Test
    public void rememberPositionOfShortsResumesItOpenedAgain() {
        setOptions(true, false);
        TestStateController controller = new TestStateController();
        controller.open(shortVideo());
        controller.player.positionMs = LEFT_AT_MS;

        controller.open(shortVideo());

        assertEquals(LEFT_AT_MS, controller.player.positionMs);
    }

    /**
     * A reload (e.g. after an error) stays where it was
     */
    @Test
    public void aReloadOfAShortStaysWhereItWas() {
        TestStateController controller = new TestStateController();
        controller.open(shortVideo());
        controller.player.positionMs = LEFT_AT_MS;
        Video reloaded = shortVideo();
        reloaded.fromReload = true;

        controller.open(reloaded);

        assertEquals(LEFT_AT_MS, controller.player.positionMs);
    }

    /**
     * A normal video of 45 s, opened again, is as it was: it resumes
     */
    @Test
    public void aShortNormalVideoOpenedAgainIsAsItWas() {
        TestStateController controller = new TestStateController();
        controller.open(normalVideo());
        controller.player.positionMs = LEFT_AT_MS;

        controller.open(normalVideo());

        assertEquals(LEFT_AT_MS, controller.player.positionMs);
    }

    @Test
    public void aShortNormalVideoFollowsTheShortVideosOption() {
        getStateService().save(new State(normalVideo(), LEFT_AT_MS, DURATION_MS, 1.0f));
        TestStateController controller = new TestStateController();
        controller.open(normalVideo());
        assertEquals(0, controller.player.positionMs);

        setOptions(false, true);
        controller.open(otherVideo());
        getStateService().save(new State(normalVideo(), LEFT_AT_MS, DURATION_MS, 1.0f));
        controller.open(normalVideo());
        assertEquals(LEFT_AT_MS, controller.player.positionMs);
    }

    private static void setOptions(boolean shorts, boolean shortVideos) {
        PlayerTweaksData data = PlayerTweaksData.instance(RuntimeEnvironment.getApplication());
        data.setRememberPositionOfShortsEnabled(shorts);
        data.setRememberPositionOfShortVideosEnabled(shortVideos);
    }

    private static Video shortVideo() {
        Video video = new Video();
        video.videoId = "aShortVid01";
        video.isShorts = true;
        return video;
    }

    private static Video normalVideo() {
        Video video = new Video();
        video.videoId = "aNormalVid1";
        return video;
    }

    private static Video otherVideo() {
        Video video = new Video();
        video.videoId = "anotherVid1";
        return video;
    }

    private static VideoStateService getStateService() {
        return VideoStateService.instance(RuntimeEnvironment.getApplication());
    }

    private static class TestStateController extends VideoStateController {
        private final RecordingPlayer player = new RecordingPlayer();
        private Video mVideo;

        private TestStateController() {
            setAltContext(RuntimeEnvironment.getApplication());
        }

        @Override
        public PlaybackView getPlayer() {
            return player.view;
        }

        @Override
        public Video getVideo() {
            return mVideo;
        }

        /**
         * The player's calls when a video is opened: the new video (the one playing saved first), then the loaded stream
         */
        private void open(Video video) {
            onNewVideo(video);
            mVideo = video;
            player.positionMs = 0;
            player.hasMedia = true;
            onVideoLoaded(video);
        }
    }

    /**
     * A video of {@link #DURATION_MS}, the position at the last one set. Returns the defaults (false, 0, null) for every other call.
     */
    private static class RecordingPlayer {
        private long positionMs;
        private boolean hasMedia;
        private final PlaybackView view = (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(),
                new Class<?>[]{PlaybackView.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "setPositionMs":
                        case "setResumePositionMs": // a resume (see ExoPlayerController#setResumePositionMs)
                            positionMs = (Long) args[0];
                            return null;
                        case "getPositionMs":
                            return positionMs;
                        case "getDurationMs":
                            return DURATION_MS;
                        case "containsMedia":
                            return hasMedia;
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
    }
}
