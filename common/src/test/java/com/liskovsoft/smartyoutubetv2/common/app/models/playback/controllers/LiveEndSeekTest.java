package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerUI;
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
import static org.junit.Assert.assertTrue;

/**
 * A live stream that has caught up with the end of its window goes back to the live position on buffering, but not before its start
 * has played, where restorePosition has just placed it, nor when the live position is the end itself (the buffer on streams off): each
 * such seek cancelled the loads in flight (2M1DY5CD -BwLZBMKW4g: three seeks to the end in its first second, 4961 ms; MD8RQZM2: 6
 * live starts with 2-3 each)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class LiveEndSeekTest {
    /**
     * 9:25 of the stream since it began: the end of its window, as a SABR live stream's is by the clock (PlaybackFragment#getDurationMs)
     */
    private static final long DURATION_MS = 565_000;
    private static final String LIVE_ID = "-BwLZBMKW4g";

    @Before
    public void setUp() {
        LiveEdge.resetSegmentForTesting();
        getStateService().clear();
    }

    @After
    public void tearDown() {
        getStateService().clear();
        getTweaksData().setLiveBufferMs(LiveEdge.NORMAL_LATENCY_BUFFER_MS);
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    /**
     * Of 5 s segments, a buffer lower than one is as near as no buffer: from the start of the newest whole segment
     */
    @Test
    public void aBufferLowerThanASegmentStartsAtTheNewestWholeOne() {
        for (int bufferMs : new int[] {0, 1_000, 2_000}) {
            getTweaksData().setLiveBufferMs(bufferMs);
            TestStateController controller = new TestStateController();
            controller.setLiveSegmentDurationUs(LIVE_ID, 5_000_000);

            controller.open(live());

            assertEquals(560_000, controller.player.positionMs, 100);
        }
    }

    /**
     * 2M1DY5CD -BwLZBMKW4g: placed at the end, then sent to the end again 26 ms later (the clock's end 26 ms on) and 1020 ms later
     * (994 ms after that, still within a second of it: the position stands still while it buffers)
     */
    @Test
    public void aStartAtTheEndWithoutTheBufferIsntSentThereAgainWhileItBuffers() {
        getTweaksData().setLiveBufferMs(0);
        TestStateController controller = new TestStateController();

        controller.open(live());
        assertEquals(DURATION_MS, controller.player.positionMs);
        assertEquals(1, controller.player.seeks);

        controller.player.durationMs += 26;
        controller.onBuffering();
        controller.player.durationMs += 994;
        controller.onBuffering();

        assertEquals(1, controller.player.seeks);
        assertEquals(DURATION_MS, controller.player.positionMs);
    }

    /**
     * Played and caught up with the end: without the buffer there's no live position behind it to go back to, and the end as it is
     * by now is ahead
     */
    @Test
    public void aPlayedStreamAtTheEndWithoutTheBufferIsntSentToTheEnd() {
        getTweaksData().setLiveBufferMs(0);
        TestStateController controller = new TestStateController();
        controller.open(live());
        controller.onPlay();
        int seeks = controller.player.seeks;

        controller.player.durationMs += 500;
        controller.onBuffering();

        assertEquals(seeks, controller.player.seeks);
        assertEquals(DURATION_MS, controller.player.positionMs);
    }

    /**
     * The live position before the start plays is where restorePosition (here, a time code) placed it, even at the end
     */
    @Test
    public void aStartPlacedAtTheEndIsntMovedBeforeItPlays() {
        TestStateController controller = new TestStateController();
        Video live = live();
        live.pendingPosMs = DURATION_MS - 500;

        controller.open(live);
        int seeks = controller.player.seeks;
        controller.onBuffering();

        assertEquals(seeks, controller.player.seeks);
        assertEquals(DURATION_MS - 500, controller.player.positionMs);
    }

    /**
     * As before: played and caught up with the end, it goes back to the live position, the buffer behind the end
     */
    @Test
    public void aPlayedStreamAtTheEndGoesBackToTheLivePosition() {
        TestStateController controller = new TestStateController();
        controller.open(live());
        controller.onPlay();

        controller.player.positionMs = DURATION_MS - 500;
        controller.onBuffering();

        assertEquals(DURATION_MS - LiveEdge.NORMAL_LATENCY_BUFFER_MS, controller.player.positionMs);
    }

    /**
     * Live stream buffer: joined the buffer chosen behind the end, and back there once played to it
     */
    @Test
    public void aStreamWithTwoSecondsIsJoinedAndKeptTwoSecondsBehindTheEnd() {
        getTweaksData().setLiveBufferMs(2_000);
        TestStateController controller = new TestStateController();

        controller.open(live());
        assertEquals(DURATION_MS - 2_000, controller.player.positionMs);

        controller.onPlay();
        controller.player.positionMs = DURATION_MS - 500;
        controller.onBuffering();

        assertEquals(DURATION_MS - 2_000, controller.player.positionMs);
    }

    /**
     * Automatic: by its segments, three behind the end
     */
    @Test
    public void automaticIsJoinedThreeSegmentsBehindTheEnd() {
        getTweaksData().setLiveBufferMs(LiveEdge.AUTO_BUFFER);

        for (long segmentMs : new long[] {5_000, 2_000, 1_000}) {
            TestStateController controller = new TestStateController();
            controller.setLiveSegmentDurationUs(LIVE_ID, segmentMs * 1_000);

            controller.open(live());

            // From the start of a segment, up to one farther
            long behindMs = DURATION_MS - controller.player.positionMs;
            assertTrue("behind " + behindMs, behindMs >= 3 * segmentMs - 100 && behindMs < 4 * segmentMs);
        }
    }

    @Test
    public void aStreamWithThirtySecondsIsJoinedThirtySecondsBehindTheEnd() {
        getTweaksData().setLiveBufferMs(30_000);
        TestStateController controller = new TestStateController();

        controller.open(live());

        assertEquals(DURATION_MS - 30_000, controller.player.positionMs);
    }

    /**
     * Remember position of live streams: a position saved within the buffer and its 5 s past the end is the live one, joined again.
     * At 30 s, 32 s behind the end is.
     */
    @Test
    public void aSavedPositionWithinThirtySecondsAndItsMarginIsJoinedAgain() {
        getTweaksData().setLiveBufferMs(30_000);
        boolean savedRemember = getTweaksData().isRememberPositionOfLiveVideosEnabled();
        getTweaksData().setRememberPositionOfLiveVideosEnabled(true);

        try {
            Video live = live();
            getStateService().save(new VideoStateService.State(live, DURATION_MS - 32_000, DURATION_MS));
            TestStateController controller = new TestStateController();

            controller.open(live);

            assertEquals(DURATION_MS - 30_000, controller.player.positionMs);
        } finally {
            getTweaksData().setRememberPositionOfLiveVideosEnabled(savedRemember);
        }
    }

    /**
     * A stream without a history (a window of 30 s): 30 s behind its end is its start, not sought (see
     * ExoPlayerController#canSeekTo). Half its window, not less than 15 s (the official app's).
     */
    @Test
    public void thirtySecondsOfAShortWindowAreFifteen() {
        getTweaksData().setLiveBufferMs(30_000);
        TestStateController controller = new TestStateController();
        controller.player.durationMs = 30_000;

        controller.open(live());

        assertEquals(30_000 - LiveEdge.OFFICIAL_BUFFER_MS, controller.player.positionMs);
    }

    /**
     * Live indicator as a button: pressed behind the live position, to it (as Next), from an hour back too
     */
    @Test
    public void theLiveButtonPressedBehindGoesToTheLivePosition() {
        TestStateController controller = new TestStateController();
        controller.open(live());
        controller.onPlay();
        controller.player.positionMs = DURATION_MS - 300_000;

        controller.onLiveClicked();

        assertEquals(DURATION_MS - LiveEdge.NORMAL_LATENCY_BUFFER_MS, controller.player.positionMs);
    }

    @Test
    public void theLiveButtonPressedAnHourBackGoesToTheLivePosition() {
        TestStateController controller = new TestStateController();
        controller.player.durationMs = 4 * 60 * 60 * 1_000;
        controller.open(live());
        controller.onPlay();
        controller.player.positionMs = controller.player.durationMs - 60 * 60 * 1_000;

        controller.onLiveClicked();

        assertEquals(controller.player.durationMs - LiveEdge.NORMAL_LATENCY_BUFFER_MS, controller.player.positionMs);
    }

    @Test
    public void theLiveButtonFollowsTheLiveStreamBuffer() {
        getTweaksData().setLiveBufferMs(2_000);
        TestStateController controller = new TestStateController();
        controller.open(live());
        controller.onPlay();
        controller.player.positionMs = DURATION_MS - 300_000;

        controller.onLiveClicked();

        assertEquals(DURATION_MS - 2_000, controller.player.positionMs);
    }

    /**
     * At the live position (the dot red) it's no button, but pressed then (its state not updated yet), nothing: not even a seek
     */
    @Test
    public void theLiveButtonPressedAtTheLivePositionDoesNothing() {
        TestStateController controller = new TestStateController();
        controller.open(live());
        controller.onPlay();
        controller.player.positionMs = DURATION_MS - LiveEdge.NORMAL_LATENCY_BUFFER_MS - 4_000;
        int seeks = controller.player.seeks;

        controller.onLiveClicked();

        assertEquals(seeks, controller.player.seeks);
        assertEquals(DURATION_MS - LiveEdge.NORMAL_LATENCY_BUFFER_MS - 4_000, controller.player.positionMs);
    }

    @Test
    public void theLiveButtonPressedOnAVideoDoesNothing() {
        TestStateController controller = new TestStateController();
        Video video = live();
        video.isLive = false;
        controller.open(video);
        controller.player.positionMs = 60_000;
        int seeks = controller.player.seeks;

        controller.onLiveClicked();

        assertEquals(seeks, controller.player.seeks);
        assertEquals(60_000, controller.player.positionMs);
    }

    /**
     * JKNY4QKW 19:27:52: a live restore 15.9 s before the end decoded 132 frames in 3.8 s to its place. Restored in the window, it's a
     * resume from the keyframe before; joined at the live position, it goes to the start of a segment, a keyframe already.
     */
    @Test
    public void aLiveRestoreInTheWindowIsAResumeAJoinIsnt() {
        Video video = live();
        getStateService().save(new State(video, 310_000, DURATION_MS, 1.0f));
        TestStateController controller = new TestStateController();

        controller.open(video);

        assertEquals(310_000, controller.player.positionMs);
        assertEquals(1, controller.player.resumes);

        getStateService().clear();
        TestStateController joined = new TestStateController();

        joined.open(live());

        assertEquals(0, joined.player.resumes);
        assertEquals(1, joined.player.seeks);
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
     * A live stream whose window ends at durationMs, the position at the last one set, the seeks counted. Returns the defaults
     * (false, 0, null) for every other call.
     */
    private static class RecordingPlayer {
        private long positionMs;
        private long durationMs = DURATION_MS;
        private int seeks;
        /**
         * The seeks that were resumes (see ExoPlayerController#setResumePositionMs)
         */
        private int resumes;
        private final PlaybackView view = (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(),
                new Class<?>[]{PlaybackView.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "setResumePositionMs": // a resume (see ExoPlayerController#setResumePositionMs)
                            resumes++;
                            // fall through
                        case "setPositionMs":
                            positionMs = (Long) args[0];
                            seeks++;
                            return null;
                        case "getPositionMs":
                            return positionMs;
                        case "getDurationMs":
                            return durationMs;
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
