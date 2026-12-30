package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import com.liskovsoft.leanbackassistant.media.ClipProgress;
import com.liskovsoft.mediaserviceinterfaces.MediaItemService;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService.State;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu.VideoMenuPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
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
import org.robolectric.util.ReflectionHelpers;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import io.reactivex.Observable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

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
     * The history paused: played here from 12% to 60%, the card loaded later tells YouTube's 12% still. After a restart, a new speed
     * and a second time too. Not so one watched on another device since.
     */
    @Test
    public void playedWithTheHistoryPausedItsNotSentBack() {
        play(card(240_000, later()), 1_200_000);
        mController.open(card(240_000, later()));
        assertEquals(1_200_000, mController.mPositionMs);

        restart();
        mController.open(card(240_000, later()));
        assertEquals(1_200_000, mController.mPositionMs);

        play(card(240_000, later()), 1_400_000);
        getStateService().save(getStateService().getByVideoId(VIDEO_ID).withSpeed(1.5f));
        mController.open(card(240_000, later()));
        assertEquals(1_400_000, mController.mPositionMs);

        mController.open(card(1_700_000, later()));
        assertEquals("watched since", 1_700_000, mController.mPositionMs);
    }

    /**
     * Left here at 40% and told, then the history paused: YouTube's is that one, not the card's it was opened from
     */
    @Test
    public void thePlaceToldBeforeThePauseIsOldToo() {
        getStateService().save(new State(video(), 800_000, DURATION_MS, 1.0f));

        play(card(240_000, 0), 1_200_000);

        for (long positionMs : new long[] {240_000, 800_000}) {
            mController.open(card(positionMs, later()));
            assertEquals(1_200_000, mController.mPositionMs);
        }
    }

    /**
     * Reset, then played a little with the history paused: neither of the places before the reset is back
     */
    @Test
    public void resetAndPlayedOnItsNotSentBack() {
        getStateService().save(new State(video(), 0, DURATION_MS, 1.0f, 60, 12.2f, true));

        play(card(240_000, later()), 100_000);
        restart();

        for (long positionMs : new long[] {240_000, 1_183_000, 3_000}) {
            mController.open(card(positionMs, later()));
            assertEquals(100_000, mController.mPositionMs);
        }
    }

    /**
     * The card played from tells the 3 s of the reset: the place before it, told by another list still, isn't back. Nor once reset again.
     */
    @Test
    public void playedFromTheResetsCardItsNotSentBack() {
        getStateService().save(new State(video(), 0, DURATION_MS, 1.0f, 50, 20, true));

        for (int i = 0; i < 2; i++) {
            Video card = card(3_000, later());
            card.markNotViewed(); // as its list does (see VideoGroup.syncWithApp)
            play(card, 200_000);
            restart();
            assertStays(200_000);

            VideoMenuPresenter.resetProgress(RuntimeEnvironment.getApplication(), card);
            restart();
            assertStays(0);
        }

        mController.open(card(1_400_000, later()));
        assertEquals("watched since", 1_400_000, mController.mPositionMs);
        play(card(1_400_000, later()), 1_500_000);
        mController.open(card(1_400_000, later()));
        assertEquals("YouTube's is that one now", 1_500_000, mController.mPositionMs);
    }

    private void assertStays(long atMs) {
        for (long positionMs : new long[] {DURATION_MS / 5, DURATION_MS / 2, 3_000}) {
            mController.open(card(positionMs, later()));
            assertEquals(atMs, mController.mPositionMs);
        }
    }

    /**
     * YouTube is told of it: any other place it tells later is from being watched since
     */
    @Test
    public void playedWithTheHistoryOnANewerCardWins() {
        play(card(240_000, later()), 1_200_000);
        MediaServiceManager manager = MediaServiceManager.instance();
        Object itemService = ReflectionHelpers.getField(manager, "mItemService");
        List<Object> told = new ArrayList<>();
        ReflectionHelpers.setField(manager, "mHistoryAction", null); // another test's may be running still
        ReflectionHelpers.setField(manager, "mItemService", Proxy.newProxyInstance(MediaItemService.class.getClassLoader(),
                new Class<?>[] {MediaItemService.class}, (proxy, method, args) -> {
                    told.add(args[1]);
                    return Observable.empty();
                }));

        try {
            getGeneralData().setHistoryState(GeneralData.HISTORY_ENABLED);
            play(card(240_000, later()), 1_300_000);
        } finally {
            getGeneralData().setHistoryState(GeneralData.HISTORY_PAUSED);
            ReflectionHelpers.setField(manager, "mItemService", itemService);
        }

        assertTrue(told.contains(1_300f));
        mController.open(card(240_000, later()));
        assertEquals(240_000, mController.mPositionMs);
    }

    private void play(Video video, long toMs) {
        mController.open(video);
        mController.mHasMedia = true;
        mController.mPositionMs = toMs;
        mController.onEngineReleased();
        mController.mHasMedia = false;
    }

    private static void restart() {
        State state = getStateService().getByVideoId(VIDEO_ID);
        getStateService().clear();
        getStateService().save(State.from(state.toString()));
    }

    private static long later() {
        return System.currentTimeMillis() + 60_000;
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
