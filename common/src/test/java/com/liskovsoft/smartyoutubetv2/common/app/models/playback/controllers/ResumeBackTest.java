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
import org.robolectric.util.ReflectionHelpers;

import java.lang.reflect.Proxy;

import static org.junit.Assert.assertEquals;

/**
 * Go back on resume: some seconds before the place the video was left at, once
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ResumeBackTest {
    private static final long DURATION_MS = 3_600_000;
    private static final long LEFT_AT_MS = 1_000_000;
    private static final long HOUR_MS = 3_600_000;

    @Before
    public void setUp() {
        getStateService().clear();
    }

    @After
    public void tearDown() {
        getStateService().clear();
        setBack(0);
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void offByDefault() {
        assertEquals(0, PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).getResumeBackMs());
        assertEquals(LEFT_AT_MS, open(video(), 2 * HOUR_MS).positionMs);
    }

    @Test
    public void startsBefore() {
        setBack(5_000);
        TestStateController controller = open(video(), 2 * HOUR_MS);

        assertEquals("loaded from there", LEFT_AT_MS - 5_000, controller.startMs);
        assertEquals(LEFT_AT_MS - 5_000, controller.positionMs);
    }

    /**
     * The place is saved again before the video is loaded (its metadata came first): not back twice
     */
    @Test
    public void onlyOnce() {
        setBack(5_000);
        save(video(), LEFT_AT_MS, 2 * HOUR_MS);
        TestStateController controller = new TestStateController();
        Video video = video();
        controller.load(video);
        controller.positionMs = controller.startMs;
        save(video, controller.positionMs, 0);
        controller.onVideoLoaded(video);
        assertEquals(LEFT_AT_MS - 5_000, controller.positionMs);

        // Its next source, e.g. the engine restarted hours later
        save(video, LEFT_AT_MS, 2 * HOUR_MS);
        controller.onSourceChanged(video);
        controller.onVideoLoaded(video);
        assertEquals(LEFT_AT_MS, controller.positionMs);
    }

    @Test
    public void notAReload() {
        setBack(5_000);
        Video video = video();
        video.fromReload = true;
        assertEquals(LEFT_AT_MS, open(video, 2 * HOUR_MS).positionMs);
    }

    @Test
    public void notATimePicked() {
        setBack(5_000);
        Video video = video();
        video.pendingPosMs = 50_000;
        assertEquals(50_000, open(video, 2 * HOUR_MS).positionMs);
    }

    /**
     * A card's preview with its sound, opened in the player
     */
    @Test
    public void notLeft() {
        setBack(5_000);
        assertEquals(LEFT_AT_MS, open(video(), 1_000).positionMs);
    }

    @Test
    public void notBeforeTheBeginning() {
        setBack(10_000);
        save(video(), 4_000, 2 * HOUR_MS);
        TestStateController controller = new TestStateController();
        Video video = video();
        controller.load(video);
        controller.onVideoLoaded(video);
        assertEquals(VideoStateController.START_POSITION_MS, controller.positionMs);
    }

    @Test
    public void byTheTimeAway() {
        int byTime = PlayerTweaksData.RESUME_BACK_BY_TIME;
        assertEquals(0, VideoStateController.getResumeBackMs(byTime, 4 * 60_000));
        assertEquals(5_000, VideoStateController.getResumeBackMs(byTime, 5 * 60_000));
        assertEquals(10_000, VideoStateController.getResumeBackMs(byTime, HOUR_MS));
        assertEquals(20_000, VideoStateController.getResumeBackMs(byTime, 24 * HOUR_MS));
        assertEquals("not known", 10_000, VideoStateController.getResumeBackMs(byTime, -1));

        setBack(byTime);
        assertEquals(LEFT_AT_MS - 10_000, open(video(), 2 * HOUR_MS).positionMs);
    }

    private static TestStateController open(Video video, long agoMs) {
        save(video, LEFT_AT_MS, agoMs);
        TestStateController controller = new TestStateController();
        controller.load(video);
        controller.onVideoLoaded(video);
        return controller;
    }

    private static void save(Video video, long positionMs, long agoMs) {
        State state = new State(video, positionMs, DURATION_MS, 1.0f);
        ReflectionHelpers.setField(state, "timestamp", System.currentTimeMillis() - agoMs);
        getStateService().save(state);
    }

    private static void setBack(int backMs) {
        PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).setResumeBackMs(backMs);
    }

    private static Video video() {
        Video video = new Video();
        video.videoId = "aLongVideo1";
        return video;
    }

    private static VideoStateService getStateService() {
        return VideoStateService.instance(RuntimeEnvironment.getApplication());
    }

    private static class TestStateController extends VideoStateController {
        private long positionMs;
        private long startMs = -1;
        private Video mVideo;
        private final PlaybackView mPlayer = (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(),
                new Class<?>[]{PlaybackView.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "setPositionMs":
                        case "setResumePositionMs":
                            positionMs = (Long) args[0];
                            return null;
                        case "setStartPositionMs":
                            startMs = (Long) args[0];
                            return null;
                        case "getPositionMs":
                            return positionMs;
                        case "getDurationMs":
                            return DURATION_MS;
                    }

                    Class<?> type = method.getReturnType();

                    return type == boolean.class ? (Object) false : type == int.class ? (Object) 0 : type == long.class ? (Object) 0L
                            : type == float.class ? (Object) 0f : null;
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

        private void load(Video video) {
            onNewVideo(video);
            mVideo = video;
            setMediaDurationMs(video.videoId, DURATION_MS);
            onSourceChanged(video);
        }
    }
}
