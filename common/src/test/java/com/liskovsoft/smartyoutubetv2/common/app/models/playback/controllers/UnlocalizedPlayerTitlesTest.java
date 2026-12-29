package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Playlist;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SimpleMediaItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.misc.UnlocalizedTitlesRule;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import io.reactivex.Observable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * #270: the player showed the translated title of a video no card had looked up, e.g. the one autoplay goes on with, or a link's
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class UnlocalizedPlayerTitlesTest {
    @Rule
    public final UnlocalizedTitlesRule mTitles = new UnlocalizedTitlesRule();
    private final List<String> mShown = new ArrayList<>(); // by the player, the video's title or the next one's
    private boolean mIsEmbed;
    private Video mVideo;
    private final PlaybackView mPlayer = (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(),
            new Class<?>[]{PlaybackView.class}, (proxy, method, args) -> {
                switch (method.getName()) {
                    case "setVideo":
                        mVideo = (Video) args[0];
                        mShown.add(mVideo.getTitleFull());
                        return null;
                    case "getVideo":
                        return mVideo;
                    case "setNextTitle":
                        mShown.add(args[0] != null ? ((Video) args[0]).getTitle() : null);
                        return null;
                    case "isEngineInitialized":
                        return true;
                    case "isEmbed":
                        return mIsEmbed;
                }

                Class<?> type = method.getReturnType();

                return type == boolean.class ? (Object) false : type == int.class ? (Object) 0 : type == long.class ? (Object) 0L :
                        type == float.class ? (Object) 0f : null;
            });

    @Before
    public void setUp() {
        Playlist.instance().clear();
    }

    @After
    public void tearDown() {
        Playlist.instance().clear();
    }

    @Test
    public void theVideoPlayingGetsItsOriginalTitle() throws Exception {
        Video video = createVideo("video");

        play(new Loader(), video);
        assertEquals(Collections.singletonList("Translated video"), mShown);

        mTitles.answer("video", "Original video");

        assertEquals(Arrays.asList("Translated video", "Original video"), mShown);
    }

    /**
     * The next title is looked up while the video before plays: the next one starts with it
     */
    @Test
    public void autoplaysNextVideoStartsWithItsOriginalTitle() throws Exception {
        Video current = createVideo("current");
        current.nextMediaItem = SimpleMediaItem.from(createVideo("next"));
        mVideo = current;
        Suggestions suggestions = new Suggestions();

        suggestions.showNextTitle(suggestions.getNext());
        mTitles.answer("next", "Original next");
        assertEquals(Arrays.asList("Translated next", "Original next"), mShown);
        mShown.clear();

        play(new Loader(), suggestions.getNext());

        assertEquals(Collections.singletonList("Original next"), mShown);
    }

    @Test
    public void theTitleOfTheVideoBeforeIsntShown() throws Exception {
        Loader loader = new Loader();
        play(loader, createVideo("first"));
        play(loader, createVideo("second"));
        mShown.clear();

        mTitles.answer("first", "Original first");

        assertTrue(mShown.isEmpty());

        mTitles.answer("second", "Original second");

        assertEquals(Collections.singletonList("Original second"), mShown);
    }

    /**
     * The player closed
     */
    @Test
    public void nothingIsShownOnceTheEngineIsReleased() throws Exception {
        Loader loader = new Loader();
        play(loader, createVideo("video"));
        mShown.clear();

        loader.onEngineReleased();
        mTitles.answer("video", "Original video");

        assertTrue(mShown.isEmpty());
    }

    /**
     * A card's preview plays without a title: its card has it
     */
    @Test
    public void aCardsPreviewAsksForNoTitle() throws Exception {
        mIsEmbed = true;

        play(new Loader(), createVideo("video"));

        assertTrue(mTitles.takeAsked().isEmpty());
    }

    @Test
    public void noNextVideoHasNoTitle() {
        Suggestions suggestions = new Suggestions();

        suggestions.showNextTitle(createVideo("next"));
        suggestions.showNextTitle(null);
        mTitles.answer("next", "Original next");

        assertEquals(Arrays.asList("Translated next", null), mShown);
    }

    /**
     * Its formats are still fetched
     */
    private static void play(Loader loader, Video video) throws Exception {
        setField(loader, "mPrefetchedFormatInfo", Observable.never());
        setField(loader, "mPrefetchVideoId", video.videoId);
        loader.onNewVideo(video);
    }

    private static void setField(VideoLoaderController controller, String name, Object value) throws Exception {
        Field field = VideoLoaderController.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(controller, value);
    }

    private static Video createVideo(String videoId) {
        Video video = new Video();
        video.videoId = videoId;
        video.title = "Translated " + videoId;
        return video;
    }

    private class Loader extends VideoLoaderController {
        private Loader() {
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

    private class Suggestions extends SuggestionsController {
        private Suggestions() {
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
}
