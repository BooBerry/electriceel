package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import android.content.Context;

import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Playlist;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.prefs.SponsorBlockData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.util.ReflectionHelpers;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import io.reactivex.Observable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * electriceel#262: a card's preview plays through the controllers of the fullscreen player, and isn't a play of its video. Every card
 * the focus rested on was added to the playback queue, between the videos the user added, and became its current one.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PreviewQueueTest {
    private final Playlist mPlaylist = Playlist.instance();
    private Video mWatched;
    private Video mFirst;
    private Video mSecond;
    private boolean mIsPaidContentShown;

    /**
     * A video watched, then two added to the queue from their menus
     */
    @Before
    public void setUp() {
        GlobalPreferences.instance(getContext());
        mIsPaidContentShown = SponsorBlockData.instance(getContext()).isPaidContentNotificationEnabled();

        mWatched = video("watched");
        mFirst = queued("first");
        mSecond = queued("second");

        // It outlives a test
        mPlaylist.clear();
        mPlaylist.add(mWatched);
        mPlaylist.add(mFirst);
        mPlaylist.add(mSecond);
        mPlaylist.setCurrent(mWatched);
    }

    @After
    public void tearDown() {
        mPlaylist.clear();
        SponsorBlockData.instance(getContext()).setPaidContentNotificationEnabled(mIsPaidContentShown);
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void aPreviewStaysOutOfTheQueue() {
        Video previewed = video("previewed");
        QueueController controller = new QueueController(previewed, true);

        controller.onNewVideo(previewed);

        assertEquals("the preview plays", Collections.singletonList(previewed), controller.mLoaded);
        assertQueueKept();
    }

    /**
     * Its place in the queue, and what says it's queued, are left for its play
     */
    @Test
    public void aPreviewOfAQueuedVideoLeavesItQueued() {
        QueueController controller = new QueueController(mSecond, true);

        controller.onNewVideo(mSecond);

        assertEquals("the preview plays", Collections.singletonList(mSecond), controller.mLoaded);
        assertQueueKept();
        assertTrue(mSecond.fromQueue);
        assertTrue(mSecond.isQueued);
    }

    @Test
    public void anOpenedVideoIsAddedToTheQueue() {
        Video opened = video("opened");
        QueueController controller = new QueueController(opened, false);

        controller.onNewVideo(opened);

        assertEquals(Collections.singletonList(opened), controller.mLoaded);
        assertEquals(Arrays.asList(mWatched, mFirst, mSecond, opened), mPlaylist.getAll());
        assertSame(opened, mPlaylist.getCurrent());
    }

    /**
     * The Auto preset's settings that couldn't be read: read before the player picks its format by them, on its own thread
     */
    @Test
    public void anOpenedVideoReadsTheAutoPresetAgain() {
        PlayerData data = PlayerData.instance(getContext());
        ReflectionHelpers.setField(data, "mIsAutoUnread", true);
        Video opened = video("opened");

        new QueueController(opened, false).onNewVideo(opened);

        assertFalse(ReflectionHelpers.getField(data, "mIsAutoUnread"));
    }

    /**
     * Close goes on with a video added to the queue. A preview ends in Close too: the queue would play on in its card.
     */
    @Test
    public void theEndOfAPreviewDoesNotPlayTheQueue() throws Exception {
        Video previewed = video("previewed");
        previewed.finishOnEnded = true; // Close
        QueueController preview = new QueueController(previewed, true);

        preview.onPlayEnd();

        assertTrue(preview.mOpened.isEmpty());
        assertEquals("the preview closes", 1, preview.mFinishes);
        assertQueueKept();

        mWatched.finishOnEnded = true;
        QueueController fullscreen = new QueueController(mWatched, false);

        fullscreen.onPlayEnd();

        assertEquals(Collections.singletonList(mFirst), fullscreen.mOpened);
        assertEquals(0, fullscreen.mFinishes);
    }

    /**
     * The sleep timer set to the end of the video: the queue doesn't play on. A preview's end isn't it.
     */
    @Test
    public void theSleepTimerStopsAtTheEndOfTheVideo() {
        SleepTimerController timer = new SleepTimerController() {
            {
                setAltContext(RuntimeEnvironment.getApplication());
            }
        };
        timer.setOption(SleepTimerController.END_OF_VIDEO);
        mWatched.finishOnEnded = true;

        QueueController preview = new QueueController(mWatched, true);
        preview.mTimer = timer;
        preview.onPlayEnd();
        assertTrue(timer.isEndOfVideo());

        QueueController fullscreen = new QueueController(mWatched, false);
        fullscreen.mTimer = timer;
        fullscreen.onPlayEnd();
        assertTrue(fullscreen.mOpened.isEmpty());
        assertEquals("once", SleepTimerController.OFF, timer.getOption());

        fullscreen.onPlayEnd();
        assertEquals(Collections.singletonList(mFirst), fullscreen.mOpened);
    }

    /**
     * A card previewed again gives the presenter its player with the video it had
     */
    @Test
    public void thePresenterAddsOnlyTheFullscreenPlayersVideo() throws Exception {
        PlaybackPresenter presenter = PlaybackPresenter.instance(getContext());
        Field field = PlaybackPresenter.class.getDeclaredField("mIsEmbedPlayerStarted");
        field.setAccessible(true);
        field.set(presenter, true);

        try {
            Video previewed = video("previewed");
            presenter.setView(new QueueController(previewed, true).getPlayer());

            assertSame(previewed, presenter.getVideo());
            assertQueueKept();

            Video opened = video("opened");
            presenter.setView(new QueueController(opened, false).getPlayer());

            assertSame(opened, presenter.getVideo());
            assertEquals(Arrays.asList(mWatched, mFirst, mSecond, opened), mPlaylist.getAll());
        } finally {
            field.set(presenter, false);
            presenter.setView(null);
        }
    }

    @Test
    public void thePaidPromotionIsSaidOnlyForAnOpenedVideo() throws Exception {
        SponsorBlockData.instance(getContext()).setPaidContentNotificationEnabled(true);
        Method method = VideoLoaderController.class.getDeclaredMethod("showPaidContent", MediaItemFormatInfo.class);
        method.setAccessible(true);
        MediaItemFormatInfo formatInfo = (MediaItemFormatInfo) Proxy.newProxyInstance(MediaItemFormatInfo.class.getClassLoader(),
                new Class<?>[]{MediaItemFormatInfo.class},
                (proxy, called, args) -> "getPaidContentText".equals(called.getName()) ? "Includes paid promotion" : getDefault(called));

        method.invoke(new QueueController(video("previewed"), true), formatInfo);
        assertEquals(0, ShadowToast.shownToastCount());

        method.invoke(new QueueController(video("opened"), false), formatInfo);
        assertEquals("Includes paid promotion", ShadowToast.getTextOfLatestToast());
    }

    private void assertQueueKept() {
        assertEquals(Arrays.asList(mWatched, mFirst, mSecond), mPlaylist.getAll());
        assertSame(mWatched, mPlaylist.getCurrent());
        assertSame(mFirst, mPlaylist.getNext());
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }

    private static Video video(String videoId) {
        Video video = new Video();
        video.videoId = videoId;
        return video;
    }

    /**
     * As its menu adds it (see VideoMenuPresenter)
     */
    private static Video queued(String videoId) {
        Video video = video(videoId);
        video.fromQueue = true;
        video.isQueued = true;
        return video;
    }

    private static Object getDefault(Method method) {
        Class<?> returned = method.getReturnType();

        if (returned == boolean.class) {
            return false;
        } else if (returned == int.class) {
            return 0;
        } else if (returned == long.class) {
            return 0L;
        } else if (returned == float.class) {
            return 0f;
        }

        return null;
    }

    /**
     * Its player is a card's preview or the fullscreen one, its engine up. The videos the player is given, the next ones opened and the
     * player's closes are recorded; no formats are fetched.
     */
    private static class QueueController extends VideoLoaderController {
        private final List<Video> mLoaded = new ArrayList<>();
        private final List<Video> mOpened = new ArrayList<>();
        private final Video mVideo;
        private final PlaybackView mPlayer;
        private final PlayerEventListener mMain;
        private int mFinishes;
        private SleepTimerController mTimer;

        private QueueController(Video video, boolean isPreview) {
            mVideo = video;
            setAltContext(RuntimeEnvironment.getApplication());
            mPlayer = (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(), new Class<?>[]{PlaybackView.class},
                    (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "isEmbed":
                                return isPreview;
                            case "isEngineInitialized":
                                return true;
                            case "getVideo":
                                return video;
                            case "setVideo":
                                mLoaded.add((Video) args[0]);
                                return null;
                            case "finishReally":
                                mFinishes++;
                                return null;
                        }

                        return getDefault(method);
                    });
            mMain = (PlayerEventListener) Proxy.newProxyInstance(PlayerEventListener.class.getClassLoader(),
                    new Class<?>[]{PlayerEventListener.class}, (proxy, method, args) -> {
                        if ("onNewVideo".equals(method.getName())) {
                            mOpened.add((Video) args[0]);
                        }

                        return getDefault(method);
                    });
            // As SuggestionsController.getNext: the queue's next one
            setSuggestions(new SuggestionsController() {
                @Override
                public Video getNext() {
                    return Playlist.instance().getNext();
                }
            });
        }

        private void setSuggestions(SuggestionsController suggestions) {
            try {
                Field field = VideoLoaderController.class.getDeclaredField("mSuggestionsController");
                field.setAccessible(true);
                field.set(this, suggestions);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }

        @Override
        public Video getVideo() {
            return mVideo;
        }

        @Override
        public PlaybackView getPlayer() {
            return mPlayer;
        }

        @Override
        protected <T extends PlayerEventListener> T getController(Class<T> clazz) {
            return clazz == SleepTimerController.class ? clazz.cast(mTimer) : super.getController(clazz);
        }

        @Override
        protected PlayerEventListener getMainController() {
            return mMain;
        }

        @Override
        Observable<MediaItemFormatInfo> fetchFormatInfo(String videoId) {
            return Observable.never();
        }
    }
}
