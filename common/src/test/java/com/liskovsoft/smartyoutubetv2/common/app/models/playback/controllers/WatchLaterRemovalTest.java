package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import com.liskovsoft.leanbackassistant.media.ClipProgress;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.smartyoutubetv2.common.prefs.WatchLaterData;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/**
 * electriceel #91: a video watched past 95% leaves Watch later while the setting is on (see VideoStateController#syncWithWatchLater)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class WatchLaterRemovalTest {
    private static final long DURATION_MS = 600_000;
    private static final String VIDEO_ID = "9lKpEOEbr0U";
    private final TestStateController mController = new TestStateController();

    @Before
    public void setUp() {
        // Nothing is sent to YouTube. The history paused doesn't keep the video in Watch later: only incognito does.
        getGeneralData().setHistoryState(GeneralData.HISTORY_PAUSED);
        // The list of Watch later isn't known: one an earlier test left (see WatchLaterManager#isListKnown) would send nothing
        WatchLaterData.instance(RuntimeEnvironment.getApplication()).setMode(WatchLaterData.MODE_SHOW);
        getStateService().clear();
    }

    @After
    public void tearDown() {
        getGeneralData().setRemoveWatchedFromWatchLaterEnabled(false);
        getGeneralData().setHistoryState(GeneralData.HISTORY_AUTO);
        ShadowLooper.idleMainLooper(); // it's written: the preferences outlive the test
        getStateService().clear();
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void offByDefault() {
        assertFalse(getGeneralData().isRemoveWatchedFromWatchLaterEnabled());

        watchTo(DURATION_MS);

        assertEquals(Collections.emptyList(), mController.mRemoved);
    }

    @Test
    public void watchedPast95PercentItLeaves() {
        getGeneralData().setRemoveWatchedFromWatchLaterEnabled(true);

        watchTo(DURATION_MS * 96 / 100);

        assertEquals(Collections.singletonList(VIDEO_ID), mController.mRemoved);
    }

    @Test
    public void watchedTo95PercentItStays() {
        getGeneralData().setRemoveWatchedFromWatchLaterEnabled(true);

        watchTo(DURATION_MS * 95 / 100);

        assertEquals(Collections.emptyList(), mController.mRemoved);
    }

    /**
     * The position is saved again at each tick, seek, play end and release: the removal is sent once. Played again (e.g. added
     * back), it's sent again.
     */
    @Test
    public void sentOnceAPlayback() {
        getGeneralData().setRemoveWatchedFromWatchLaterEnabled(true);

        watchTo(DURATION_MS * 96 / 100);
        mController.onPlayEnd();
        mController.onEngineReleased();

        assertEquals(Collections.singletonList(VIDEO_ID), mController.mRemoved);

        watchTo(DURATION_MS);

        assertEquals(Arrays.asList(VIDEO_ID, VIDEO_ID), mController.mRemoved);
    }

    @Test
    public void notIncognito() {
        getGeneralData().setRemoveWatchedFromWatchLaterEnabled(true);
        Video video = video();
        video.incognito = true;

        watchTo(video, DURATION_MS);

        assertEquals(Collections.emptyList(), mController.mRemoved);
    }

    /**
     * A live stream plays at its window's end
     */
    @Test
    public void notALiveStream() {
        getGeneralData().setRemoveWatchedFromWatchLaterEnabled(true);
        Video video = video();
        video.isLive = true;

        watchTo(video, DURATION_MS * 99 / 100);

        assertEquals(Collections.emptyList(), mController.mRemoved);
    }

    /**
     * Its card's progress isn't this playback's: watched to its end on another device, it's opened to be watched again
     */
    @Test
    public void notByItsCardsProgress() {
        getGeneralData().setRemoveWatchedFromWatchLaterEnabled(true);
        Video card = video();
        card.setProgress(ClipProgress.from(DURATION_MS, DURATION_MS, System.currentTimeMillis()));

        mController.open(card);
        mController.onEngineReleased();

        assertEquals(Collections.emptyList(), mController.mRemoved);
    }

    private void watchTo(long positionMs) {
        watchTo(video(), positionMs);
    }

    private void watchTo(Video video, long positionMs) {
        mController.mHasMedia = false;
        mController.open(video);
        mController.mHasMedia = true;
        mController.mPositionMs = positionMs;
        mController.onEngineReleased();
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
     * With a player of a video of {@link #DURATION_MS}, the position at the last one set, and the removals from Watch later kept
     * rather than sent. It returns the defaults (false, 0, null) for every other call.
     */
    private static class TestStateController extends VideoStateController {
        private final List<String> mRemoved = new ArrayList<>();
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

        @Override
        void removeFromWatchLater(Video video) {
            mRemoved.add(video.videoId);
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
