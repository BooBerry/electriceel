package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import com.google.android.exoplayer2.C;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.LiveHeadWaits;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlayerFailure;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;

import java.lang.reflect.Proxy;
import java.time.Duration;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * A low latency live stream (2 s segments: Auto is 6 s behind) that stalls near its live position
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class LiveBufferControllerTest {
    private static final long DURATION_MS = 600_000;
    private long mPositionMs;
    private boolean mIsPlaying;
    private boolean mIsPinned;
    private boolean mIsEmbed;
    private boolean mIsAdBreak;
    private boolean mIsSabr;
    private boolean mIsStall;
    private boolean mIsTooSlow;
    private Video mVideo;
    private TestStateController mState;
    private TestController mController;

    @Before
    public void setUp() {
        LiveHeadWaits.resetForTesting();
        LiveEdge.resetSegmentForTesting();
        ShadowToast.reset();
        getTweaksData().setLiveBufferMs(LiveEdge.AUTO_BUFFER);
        mIsSabr = true;
        mIsStall = true;
        mState = new TestStateController();
        mController = new TestController();
        open("live");
    }

    @After
    public void tearDown() {
        Utils.sHandler.removeCallbacksAndMessages(null);
        LiveHeadWaits.resetForTesting();
        LiveEdge.resetSegmentForTesting();
        getTweaksData().setLiveBufferMs(LiveEdge.AUTO_BUFFER);
    }

    @Test
    public void theSecondStallGoesOneStepFartherBack() {
        stall(1_000);
        assertEquals(6_000, getBufferMs());

        pass(30_000);
        mPositionMs = DURATION_MS - 3_000;
        stall(1_000);

        assertEquals(10_000, getBufferMs());
        long behindMs = DURATION_MS - mPositionMs;
        assertTrue("behind " + behindMs, behindMs >= 9_900 && behindMs < 12_000); // a segment's start
        assertEquals("Buffering: now playing 10 seconds behind live", ShadowToast.getTextOfLatestToast());
        assertTrue(LiveEdge.describeBehind(DURATION_MS, mPositionMs, LiveEdge.AUTO_BUFFER).endsWith("s / 10s (raised)"));

        // Each step takes two more
        stall(1_000);
        assertEquals(10_000, getBufferMs());
        stall(1_000);
        assertEquals(15_000, getBufferMs());
    }

    @Test
    public void toThirtySecondsAtMost() {
        for (int i = 0; i < 20; i++) {
            stall(1_000);
        }

        assertEquals(LiveEdge.MAX_BUFFER_MS, getBufferMs());
    }

    @Test
    public void stallsFarApart_theBufferStays() {
        for (int i = 0; i < 4; i++) {
            stall(1_000);
            pass(LiveBufferController.STALL_AGAIN_MS);
        }

        assertEquals(6_000, getBufferMs());
    }

    /**
     * The user's own choice, a rewind, a seek's or a start's buffering, a video
     */
    @Test
    public void notOthers() {
        getTweaksData().setLiveBufferMs(LiveEdge.LOW_LATENCY_BUFFER_MS);
        stall(1_000);
        stall(1_000);
        getTweaksData().setLiveBufferMs(LiveEdge.AUTO_BUFFER);
        assertEquals(6_000, getBufferMs());

        mPositionMs = DURATION_MS - 300_000;
        stall(1_000);
        stall(1_000);
        assertEquals(6_000, getBufferMs());
        assertEquals(DURATION_MS - 300_000, mPositionMs);

        mPositionMs = DURATION_MS - 6_000;
        mIsStall = false;
        stall(1_000);
        stall(1_000);
        assertEquals(6_000, getBufferMs());

        mIsStall = true;
        mVideo.isLive = false;
        stall(1_000);
        stall(1_000);
        assertEquals(6_000, getBufferMs());
    }

    /**
     * Its server plays it at one position only: no farther back
     */
    @Test
    public void aStreamThatCantBeRewound_theBufferStays() {
        mIsPinned = true;
        stall(1_000);
        stall(1_000);

        assertEquals(6_000, getBufferMs());
        assertEquals(0, ShadowToast.shownToastCount());
    }

    @Test
    public void aReloadKeepsIt_anotherStreamDoesnt() {
        stall(1_000);
        stall(1_000);
        open("live");
        assertEquals(10_000, getBufferMs());

        open("other");
        assertEquals(6_000, getBufferMs());
        assertNull(LiveBufferController.getStalls());
    }

    /**
     * A card's preview while the stream is left in the background: back to it, it isn't told as new
     */
    @Test
    public void aCardsPreviewKeepsIt() {
        stall(1_000);
        stall(1_000);
        Video live = mVideo;

        mIsEmbed = true;
        open("preview");
        mIsEmbed = false;
        mVideo = live;

        assertEquals(10_000, getBufferMs());
        assertEquals("2 / slow loading, 1.0s", LiveBufferController.getStalls());
        open("live"); // a reload
        assertEquals(10_000, getBufferMs());
    }

    /**
     * Sent back from the end by its metadata while paused, whose buffering isn't told: not taken for a stall later
     */
    @Test
    public void sentBackWhilePaused_theNextBufferingIsntAStall() {
        mIsStall = false;

        for (boolean isAnotherOpened : new boolean[] {false, true}) {
            mPositionMs = DURATION_MS - 500;
            mState.onMetadata(null);
            assertTrue("sent back", mPositionMs < DURATION_MS - 500);

            if (isAnotherOpened) {
                open("other", false);
            } else {
                end();
            }

            stall(1_000);
            assertNull(isAnotherOpened + "", LiveBufferController.getStalls());
        }
    }

    /**
     * Caught up with the end of its window: FormatAttempts takes its way back for a seek. Not when the user sought there.
     */
    @Test
    public void theEndReachedIsAStall() {
        mIsStall = false;

        for (int i = 0; i < 2; i++) {
            mPositionMs = DURATION_MS - 500;
            stall(1_000);
        }

        assertEquals(10_000, getBufferMs());

        for (int i = 0; i < 2; i++) {
            mPositionMs = DURATION_MS - 500;
            mController.onSeekPositionChanged(mPositionMs);
            stall(1_000);
        }

        assertEquals(10_000, getBufferMs());
    }

    /**
     * The stream's server has no next segment for long: told so once, the buffer left alone
     */
    @Test
    public void theStreamStopped_toldAndTheBufferStays() {
        for (int i = 0; i < 2; i++) {
            LiveHeadWaits.onWait(C.TRACK_TYPE_VIDEO, 5_000);
            begin();
            pass(4_000);
            assertTrue(mController.isStreamLate());
            assertEquals(i, ShadowToast.shownToastCount());
            LiveHeadWaits.onWait(C.TRACK_TYPE_VIDEO, 5_000);
            pass(5_000);
            end();
        }

        assertEquals(6_000, getBufferMs());
        assertEquals(1, ShadowToast.shownToastCount());
        assertEquals(getString(R.string.msg_live_stream_late), ShadowToast.getTextOfLatestToast());
        assertEquals("2 / stream late, 9.0s", LiveBufferController.getStalls());
    }

    /**
     * Its server holds it for the broadcaster's ad break: ErrorFixerController's message, and no buffer bridges it. The hold is known no
     * more as it ends.
     */
    @Test
    public void anAdBreak_nothingToldAndTheBufferStays() {
        for (int i = 0; i < 3; i++) {
            mIsAdBreak = i != 1; // one told of in the stall only
            LiveHeadWaits.onAdHold(C.TRACK_TYPE_VIDEO, 5_000);
            begin();
            mIsAdBreak = true;
            pass(20_000);
            mIsAdBreak = false;
            end();
            assertEquals((i + 1) + " / ad break, 20.0s", LiveBufferController.getStalls());
        }

        assertEquals(6_000, getBufferMs());
        assertEquals(0, ShadowToast.shownToastCount());
        stall(1_000);
        assertEquals("the connection's again", "4 / slow loading, 1.0s", LiveBufferController.getStalls());
    }

    /**
     * The sound at the head, the video not loaded: its loads are slow
     */
    @Test
    public void slowLoads_told() {
        LiveHeadWaits.onWait(C.TRACK_TYPE_AUDIO, 20_000);
        begin();
        assertFalse(mController.isStreamLate());
        pass(9_000);
        // Its buffer filled up to the head since
        LiveHeadWaits.onWait(C.TRACK_TYPE_VIDEO, 2_000);
        end();

        assertEquals(getString(R.string.msg_live_slow_loading), ShadowToast.getTextOfLatestToast());
        assertEquals("1 / slow loading, 9.0s", LiveBufferController.getStalls());
    }

    /**
     * The quality's fix, not the buffer's. At the head it only reads as slow.
     */
    @Test
    public void aLineTooSlowForTheQuality_theBufferStays() {
        mIsTooSlow = true;
        stall(1_000);
        stall(9_000);
        assertEquals(6_000, getBufferMs());
        assertEquals(getString(R.string.msg_live_too_slow), ShadowToast.getTextOfLatestToast());

        for (int i = 0; i < 2; i++) {
            LiveHeadWaits.onWait(C.TRACK_TYPE_VIDEO, 500);
            stall(1_000);
        }

        assertEquals(10_000, getBufferMs());
    }

    /**
     * Only SABR's servers tell
     */
    @Test
    public void notKnown_nothingTold() {
        mIsSabr = false;
        stall(9_000);

        assertEquals(0, ShadowToast.shownToastCount());
        assertEquals("1 / 9.0s", LiveBufferController.getStalls());
    }

    @Test
    public void pausedInIt_nothingTold() {
        begin();
        mController.onPause();
        pass(20_000);

        assertEquals(0, ShadowToast.shownToastCount());
        assertNull(LiveBufferController.getStalls());
    }

    private void open(String videoId) {
        open(videoId, true);
    }

    private void open(String videoId, boolean isPlayed) {
        mVideo = new Video();
        mVideo.videoId = videoId;
        mVideo.isLive = true;
        mController.onNewVideo(mVideo);
        mState.setLiveSegmentDurationUs(videoId, 2_000_000);
        mState.onSourceChanged(mVideo);
        mController.onSourceChanged(mVideo);
        mPositionMs = DURATION_MS - 6_000;

        if (isPlayed) {
            end();
        }
    }

    private void stall(long ms) {
        begin();
        pass(ms);
        end();
    }

    private void begin() {
        mIsPlaying = false;
        mState.onBuffering();
        mController.onBuffering();
        mController.onBuffering(); // told again
    }

    private void end() {
        mIsPlaying = true;
        mState.onPlay();
        mController.onPlay();
    }

    private static void pass(long ms) {
        ShadowLooper.shadowMainLooper().idleFor(Duration.ofMillis(ms));
    }

    private static long getBufferMs() {
        return LiveEdge.getBufferMs(LiveEdge.AUTO_BUFFER, DURATION_MS);
    }

    private static String getString(int resId) {
        return RuntimeEnvironment.getApplication().getString(resId);
    }

    private static PlayerTweaksData getTweaksData() {
        return PlayerTweaksData.instance(RuntimeEnvironment.getApplication());
    }

    private final PlaybackView mPlayer = (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(),
            new Class<?>[]{PlaybackView.class}, (proxy, method, args) -> {
                switch (method.getName()) {
                    case "setPositionMs":
                        mPositionMs = (Long) args[0];
                        return null;
                    case "getPositionMs":
                        return mPositionMs;
                    case "getDurationMs":
                        return DURATION_MS;
                    case "isPlaying":
                        return mIsPlaying;
                    case "getPlayWhenReady":
                        return true;
                    case "isEmbed":
                        return mIsEmbed;
                    case "isRewindRefused":
                        return mIsPinned;
                }

                Class<?> type = method.getReturnType();

                return type == boolean.class ? false : type == int.class ? 0 : type == long.class ? 0L : type == float.class ? (Object) 0f : null;
            });

    private class TestStateController extends VideoStateController {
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
    }

    private class TestController extends LiveBufferController {
        private final VideoLoaderController mLoader = new VideoLoaderController() {
            @Override
            public String getFormatProtocol() {
                return mIsSabr ? PlayerFailure.PROTOCOL_SABR : PlayerFailure.PROTOCOL_HLS;
            }
        };
        private final ErrorFixerController mFixer = new ErrorFixerController() {
            @Override
            boolean isHeldForAdBreak() {
                return mIsAdBreak;
            }
        };

        private TestController() {
            setAltContext(RuntimeEnvironment.getApplication());
        }

        @Override
        @SuppressWarnings("unchecked")
        protected <T extends PlayerEventListener> T getController(Class<T> clazz) {
            return clazz == VideoStateController.class ? (T) mState : clazz == VideoLoaderController.class ? (T) mLoader
                    : clazz == ErrorFixerController.class ? (T) mFixer : null;
        }

        @Override
        public PlaybackView getPlayer() {
            return mPlayer;
        }

        @Override
        public Video getVideo() {
            return mVideo;
        }

        @Override
        boolean isStalling() {
            return mIsStall;
        }

        @Override
        boolean isTooSlow() {
            return mIsTooSlow;
        }
    }
}
