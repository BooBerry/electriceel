package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.mediaserviceinterfaces.data.MediaSubtitle;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.BusyState;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.ExoFormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import io.reactivex.Observable;
import io.reactivex.subjects.PublishSubject;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * TV's answer had no captions for UyZ2OXwtpI0, whose English and Japanese styled captions the other clients listed (#174): VISIONOS
 * is asked for them, "Subtitles disabled" tentative till it has answered, and the video loaded again with the ones found
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SubtitlesLookupControllerTest {
    private static final String VIDEO_ID = "UyZ2OXwtpI0";

    @Test
    public void lookedUpOnlyWhenTheAnswerHadNoCaptionsAndTheVideoShowsThem() {
        assertTrue("TV, SABR, no captions", SubtitlesLookupController.isLookupNeeded(new FakeFormatInfo().info, "TV"));

        FakeFormatInfo ownCaptions = new FakeFormatInfo();
        ownCaptions.subtitles = Collections.singletonList(subtitle());
        assertFalse("Its own captions", SubtitlesLookupController.isLookupNeeded(ownCaptions.info, "TV"));

        FakeFormatInfo noTracks = new FakeFormatInfo();
        noTracks.subtitles = new ArrayList<>();
        assertFalse("A captions block without tracks is the client's answer", SubtitlesLookupController.isLookupNeeded(noTracks.info, "TV"));

        FakeFormatInfo live = new FakeFormatInfo();
        live.isLive = true;
        assertFalse("A live stream", SubtitlesLookupController.isLookupNeeded(live.info, "TV"));

        FakeFormatInfo unplayable = new FakeFormatInfo();
        unplayable.isUnplayable = true;
        assertFalse("Nothing plays", SubtitlesLookupController.isLookupNeeded(unplayable.info, "TV"));

        FakeFormatInfo urlList = new FakeFormatInfo();
        urlList.isSabr = false;
        assertFalse("The URL list shows no subtitles", SubtitlesLookupController.isLookupNeeded(urlList.info, "TV"));

        FakeFormatInfo dash = new FakeFormatInfo();
        dash.isSabr = false;
        dash.isDash = true;
        assertTrue("DASH", SubtitlesLookupController.isLookupNeeded(dash.info, "TV_SAMSUNG"));

        assertFalse("VISIONOS's own answer is the one there would be",
                SubtitlesLookupController.isLookupNeeded(new FakeFormatInfo().info, "VISIONOS"));
    }

    @Test
    public void foundOnesServeTheVideoTillTheirUrlsAreNearExpiry() {
        assertTrue(SubtitlesLookupController.isFresh(1_000, 1_000 + SubtitlesLookupController.FOUND_MAX_AGE_MS - 1));
        assertFalse(SubtitlesLookupController.isFresh(1_000, 1_000 + SubtitlesLookupController.FOUND_MAX_AGE_MS));
    }

    /**
     * VISIONOS has none either: "Subtitles disabled" is final, and the video's next load doesn't ask again
     */
    @Test
    public void noneFound_tentativeTillTheAnswer_notAskedAgain() {
        TestController controller = new TestController();
        Video video = video(VIDEO_ID);

        controller.onFormatInfo(video, new FakeFormatInfo().info, "TV");

        assertTrue("Tentative while VISIONOS is asked", controller.getBusyState().isBusy());
        assertEquals(1, controller.lookups.size());

        controller.lookups.get(0).onNext(new ArrayList<>());

        assertFalse(controller.getBusyState().isBusy());
        assertEquals("Nothing to load again with", 0, controller.reloads);

        controller.onFormatInfo(video, new FakeFormatInfo().info, "TV");

        assertEquals("Known: not asked again", 1, controller.lookups.size());
        assertFalse(controller.getBusyState().isBusy());
    }

    /**
     * Found: the video is loaded again with them, "Subtitles disabled" tentative till the player has them
     */
    @Test
    public void found_reloadedWithThem_tentativeTillThePlayerHasThem() {
        TestController controller = new TestController();
        Video video = video(VIDEO_ID);
        List<MediaSubtitle> found = Arrays.asList(subtitle(), subtitle());

        controller.onFormatInfo(video, new FakeFormatInfo().info, "TV");
        controller.lookups.get(0).onNext(found);

        assertEquals("Not before the load running has its position", 0, controller.reloads);

        controller.onVideoLoaded(video);

        assertEquals(1, controller.reloads);
        assertTrue("Till the player has them", controller.getBusyState().isBusy());

        // The reload: TV's answer fetched again, with no captions again
        controller.onNewVideo(video);
        FakeFormatInfo reloaded = new FakeFormatInfo();
        controller.onFormatInfo(video, reloaded.info, "TV");

        assertSame("The player opens them", found, reloaded.getSubtitles());
        assertEquals("Not asked again", 1, controller.lookups.size());
        assertTrue(controller.getBusyState().isBusy());

        controller.onVideoLoaded(video);

        assertFalse(controller.getBusyState().isBusy());
        assertEquals("A list shown is shown again with them", 1, controller.foundNotices);

        // Another load (e.g. the error fixer's): no notice, no spinner
        controller.onVideoLoaded(video);

        assertEquals(1, controller.foundNotices);
    }

    /**
     * The format info cached is fetched again by the reload: it has them from the load before, and takes them again
     */
    @Test
    public void found_theCachedFormatInfoKeepsThem() {
        TestController controller = new TestController();
        Video video = video(VIDEO_ID);
        List<MediaSubtitle> found = Collections.singletonList(subtitle());
        FakeFormatInfo formatInfo = new FakeFormatInfo();

        controller.onFormatInfo(video, formatInfo.info, "TV");
        controller.lookups.get(0).onNext(found);
        controller.onFormatInfo(video, formatInfo.info, "TV");

        assertSame(found, formatInfo.getSubtitles());

        // Loaded once more (e.g. the error fixer's reload): the same format info, with them
        controller.onFormatInfo(video, formatInfo.info, "TV");

        assertSame(found, formatInfo.getSubtitles());
        assertTrue("Till the player has them", controller.getBusyState().isBusy());
        assertEquals(1, controller.lookups.size());
    }

    /**
     * Another video started before VISIONOS answered: its answer is dropped, the new video's lists aren't tentative
     */
    @Test
    public void anotherVideo_answerDropped() {
        TestController controller = new TestController();

        controller.onFormatInfo(video(VIDEO_ID), new FakeFormatInfo().info, "TV");
        controller.onNewVideo(video("dQw4w9WgXcQ"));

        assertFalse(controller.getBusyState().isBusy());

        controller.lookups.get(0).onNext(Collections.singletonList(subtitle()));

        assertEquals(0, controller.reloads);
        assertFalse(controller.getBusyState().isBusy());
    }

    /**
     * The request failed: "Subtitles disabled" isn't left tentative, and the video's next load asks again
     */
    @Test
    public void failed_askedAgainNextLoad() {
        TestController controller = new TestController();
        Video video = video(VIDEO_ID);

        controller.onFormatInfo(video, new FakeFormatInfo().info, "TV");
        controller.lookups.get(0).onError(new RuntimeException("timed out (www.youtube.com)"));

        assertFalse(controller.getBusyState().isBusy());

        controller.onFormatInfo(video, new FakeFormatInfo().info, "TV");

        assertEquals(2, controller.lookups.size());
    }

    /**
     * Loaded again from a client whose answer has captions while VISIONOS is asked: its answer isn't waited for
     */
    @Test
    public void ownCaptionsMeanwhile_lookupDropped() {
        TestController controller = new TestController();
        Video video = video(VIDEO_ID);
        FakeFormatInfo withCaptions = new FakeFormatInfo();
        withCaptions.subtitles = Collections.singletonList(subtitle());

        controller.onFormatInfo(video, new FakeFormatInfo().info, "TV");
        controller.onFormatInfo(video, withCaptions.info, "VISIONOS");

        assertFalse(controller.getBusyState().isBusy());
        assertFalse("Disposed", controller.lookups.get(0).hasObservers());
    }

    /**
     * Only "Subtitles disabled" shows the spinner, in every list: its room is kept while nothing is looked for
     */
    @Test
    public void onlySubtitlesDisabledIsTentative() {
        BusyState lookup = new BusyState();
        List<FormatItem> formats = Arrays.asList(ExoFormatItem.fromSubtitleParams(null), ExoFormatItem.fromSubtitleParams("en"));
        List<OptionItem> options = UiOptionItem.from(formats, option -> {}, "Subtitles disabled");

        PlayerUIController.markTentative(options, lookup);

        assertSame(lookup, options.get(0).getBusyState());
        assertNull(options.get(1).getBusyState());

        // A list without formats (no player tracks yet)
        PlayerUIController.markTentative(null, lookup);
    }

    private static Video video(String videoId) {
        Video video = new Video();
        video.videoId = videoId;
        return video;
    }

    private static MediaSubtitle subtitle() {
        return (MediaSubtitle) Proxy.newProxyInstance(MediaSubtitle.class.getClassLoader(), new Class<?>[]{MediaSubtitle.class},
                (proxy, method, args) -> method.getName().equals("equals") ? proxy == args[0]
                        : method.getName().equals("hashCode") ? System.identityHashCode(proxy) : null);
    }

    /**
     * VISIONOS's answers as the test gives them, and the reloads and notices asked for
     */
    private static class TestController extends SubtitlesLookupController {
        final List<PublishSubject<List<MediaSubtitle>>> lookups = new ArrayList<>();
        int reloads;
        int foundNotices;

        @Override
        protected Observable<List<MediaSubtitle>> getSubtitlesObserve(String videoId) {
            PublishSubject<List<MediaSubtitle>> lookup = PublishSubject.create();
            lookups.add(lookup);
            return lookup;
        }

        @Override
        protected boolean reloadVideo() {
            reloads++;
            return true;
        }

        @Override
        protected void notifySubtitlesFound() {
            foundNotices++;
        }
    }

    /**
     * A SABR answer of a TV client with no captions, unless set otherwise. The format info's other methods give nothing.
     */
    private static class FakeFormatInfo {
        List<MediaSubtitle> subtitles;
        List<MediaSubtitle> setSubtitles;
        boolean isLive;
        boolean isUnplayable;
        boolean isSabr = true;
        boolean isDash;
        final MediaItemFormatInfo info = (MediaItemFormatInfo) Proxy.newProxyInstance(MediaItemFormatInfo.class.getClassLoader(),
                new Class<?>[]{MediaItemFormatInfo.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getSubtitles":
                            return getSubtitles();
                        case "setSubtitles":
                            @SuppressWarnings("unchecked")
                            List<MediaSubtitle> set = (List<MediaSubtitle>) args[0];
                            setSubtitles = set;
                            return null;
                        case "isLive":
                            return isLive;
                        case "isUnplayable":
                            return isUnplayable;
                        case "containsSabrFormats":
                            return isSabr;
                        case "containsDashFormats":
                            return isDash;
                        case "equals":
                            return proxy == args[0];
                        case "hashCode":
                            return System.identityHashCode(proxy);
                        default:
                            return defaultValue(method.getReturnType());
                    }
                });

        List<MediaSubtitle> getSubtitles() {
            return setSubtitles != null ? setSubtitles : subtitles;
        }

        private static Object defaultValue(Class<?> type) {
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
        }
    }
}
