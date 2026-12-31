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
 * The live indicator clicked (#135): a live stream behind its live position goes to it, as Next does, also when it was opened where
 * it was left ("Remember live stream position"). At the live position it stays where it is (Next would open the next video).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class LiveButtonTest {
    /**
     * Two hours of the stream since it began: the end of its window
     */
    private static final long DURATION_MS = 2 * 60 * 60 * 1_000;
    private static final String LIVE_ID = "jfKfPfyJRdk";
    private boolean mIsRememberLivePositionEnabled;

    @Before
    public void setUp() {
        LiveEdge.resetSegmentForTesting();
        getStateService().clear();
        mIsRememberLivePositionEnabled = getTweaksData().isRememberPositionOfLiveVideosEnabled();
    }

    @After
    public void tearDown() {
        getStateService().clear();
        getTweaksData().setLiveBufferMs(LiveEdge.NORMAL_LATENCY_BUFFER_MS);
        getTweaksData().setRememberPositionOfLiveVideosEnabled(mIsRememberLivePositionEnabled);
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void aStreamBehindItsLivePositionGoesToIt() {
        TestStateController controller = playing(live());
        controller.player.positionMs = DURATION_MS - 60_000;

        controller.onLiveClicked();

        assertEquals(DURATION_MS - LiveEdge.getBufferMs(LiveEdge.NORMAL_LATENCY_BUFFER_MS, DURATION_MS), controller.player.positionMs);
    }

    /**
     * #135: the stream opened where it was left, ten minutes behind its live position
     */
    @Test
    public void aStreamOpenedWhereItWasLeftGoesToItsLivePosition() {
        getTweaksData().setRememberPositionOfLiveVideosEnabled(true);
        Video live = live();
        getStateService().save(new State(live, DURATION_MS - 600_000, DURATION_MS));
        TestStateController controller = new TestStateController();
        controller.open(live);
        assertEquals(DURATION_MS - 600_000, controller.player.positionMs);

        controller.onLiveClicked();

        assertEquals(DURATION_MS - LiveEdge.getBufferMs(LiveEdge.NORMAL_LATENCY_BUFFER_MS, DURATION_MS), controller.player.positionMs);
    }

    /**
     * Without the buffer on streams the live position is the end of the window itself
     */
    @Test
    public void aStreamBehindWithoutTheBufferGoesToTheEnd() {
        getTweaksData().setLiveBufferMs(0);
        TestStateController controller = playing(live());
        controller.player.positionMs = DURATION_MS - 60_000;

        controller.onLiveClicked();

        assertEquals(DURATION_MS, controller.player.positionMs);
    }

    /**
     * The farthest behind the end that's still at the live position (see LiveEdge#isBehind): the indicator's dot is red, nothing to do
     */
    @Test
    public void aStreamAtItsLivePositionStaysWhereItIs() {
        TestStateController controller = playing(live());
        long positionMs = DURATION_MS - LiveEdge.getThresholdMs(LiveEdge.NORMAL_LATENCY_BUFFER_MS, DURATION_MS);
        controller.player.positionMs = positionMs;
        int seeks = controller.player.seeks;

        controller.onLiveClicked();

        assertEquals(seeks, controller.player.seeks);
        assertEquals(positionMs, controller.player.positionMs);
    }

    @Test
    public void aVideoThatIsntLiveStaysWhereItIs() {
        Video video = live();
        video.isLive = false;
        TestStateController controller = playing(video);
        controller.player.positionMs = DURATION_MS - 60_000;
        int seeks = controller.player.seeks;

        controller.onLiveClicked();

        assertEquals(seeks, controller.player.seeks);
        assertEquals(DURATION_MS - 60_000, controller.player.positionMs);
    }

    private static TestStateController playing(Video video) {
        TestStateController controller = new TestStateController();
        controller.open(video);
        controller.onPlay();
        return controller;
    }

    private static Video live() {
        Video video = new Video();
        video.videoId = LIVE_ID;
        video.isLive = true;
        return video;
    }

    private static VideoStateService getStateService() {
        return VideoStateService.instance(RuntimeEnvironment.getApplication());
    }

    private static PlayerTweaksData getTweaksData() {
        return PlayerTweaksData.instance(RuntimeEnvironment.getApplication());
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
         * The player's calls when a video is opened: the new video, its source, then the loaded stream
         */
        private void open(Video video) {
            onNewVideo(video);
            mVideo = video;
            player.positionMs = 0;
            player.seeks = 0;
            onSourceChanged(video);
            onVideoLoaded(video);
        }
    }

    /**
     * A stream whose window ends at {@link #DURATION_MS}, the position at the last one set, the seeks counted. Returns the defaults
     * (false, 0, null) for every other call.
     */
    private static class RecordingPlayer {
        private long positionMs;
        private int seeks;
        private final PlaybackView view = (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(),
                new Class<?>[]{PlaybackView.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "setPositionMs":
                        case "setResumePositionMs": // a resume (see ExoPlayerController#setResumePositionMs)
                            positionMs = (Long) args[0];
                            seeks++;
                            return null;
                        case "getPositionMs":
                            return positionMs;
                        case "getDurationMs":
                            return DURATION_MS;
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
