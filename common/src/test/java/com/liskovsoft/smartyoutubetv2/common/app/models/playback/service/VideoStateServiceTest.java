package com.liskovsoft.smartyoutubetv2.common.app.models.playback.service;

import com.liskovsoft.leanbackassistant.media.ClipProgress;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService.State;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class VideoStateServiceTest {
    private static final String DELIM = "&si;"; // VideoStateService.DELIM
    private static final long DURATION_MS = 60_000;

    @Before
    public void setUp() throws InterruptedException {
        clearSaved();
    }

    @After
    public void tearDown() throws InterruptedException {
        Utils.sHandler.removeCallbacksAndMessages(null);
        clearSaved();
    }

    @Test
    public void statesSurviveRestart() throws InterruptedException {
        VideoStateService service = getService();
        service.save(createState("a", 1_000));
        service.save(createState("b", 2_000));
        service.save(createState("c", 3_000));

        restart();

        List<State> restored = getService().getStates();

        assertEquals(Arrays.asList("a", "b", "c"), getVideoIds(restored));
        assertEquals(2_000, restored.get(1).positionMs);
        assertEquals("Title b", restored.get(1).video.title);
    }

    /**
     * What tells it from a newer place on a home screen card (electriceel #260)
     */
    @Test
    public void theTimeSavedSurvivesRestart() throws InterruptedException {
        State saved = createState("a", 1_000);
        getService().save(saved);

        restart();

        assertEquals(saved.timestamp, getService().getStates().get(0).timestamp);
    }

    /**
     * Saved by a version that didn't keep it: older than any place told since
     */
    @Test
    public void anUnknownTimeIsTheOldest() {
        String spec = createState("a", 1_000).toString();
        State old = State.from(spec.substring(0, spec.lastIndexOf("&sf;")));

        assertEquals(1_000, old.positionMs);
        assertEquals(1f, old.speed, 0);
        assertEquals(0, old.timestamp);
    }

    /**
     * The history paused: a list loaded after the place was saved has YouTube's from before it, which isn't newer. One of another device
     * is.
     */
    @Test
    public void thePlaceYouTubeStillHasIsNotNewer() {
        State state = getService().createUntoldState(listed(20_000, 0), 45_000, DURATION_MS, 1f);
        long laterMs = state.timestamp + 60_000;

        assertFalse(state.isOutdated(listed(20_000, laterMs)));
        assertFalse(state.isOutdated(listed(21_000, laterMs))); // told in whole percents
        assertTrue(state.isOutdated(listed(30_000, laterMs)));
        assertFalse(state.isOutdated(listed(30_000, state.timestamp - 60_000)));

        // Told, as before
        assertTrue(new State(listed(20_000, 0), 45_000, DURATION_MS).isOutdated(listed(20_000, laterMs)));
    }

    /**
     * Saved over and over while it plays: the item has the app's place by then
     */
    @Test
    public void thePlaceYouTubeStillHasIsKeptWhileItPlays() {
        Video video = listed(20_000, 0);
        play(video, 30_000);
        play(video, 40_000);
        play(listed(20_000, System.currentTimeMillis() + 60_000), 50_000); // opened again from a list loaded since

        assertTrue(isPlaceYouTubeHas(20_000));
        assertFalse(isPlaceYouTubeHas(30_000));
        assertFalse(isPlaceYouTubeHas(40_000));
    }

    /**
     * Told before the history was paused: YouTube has that place, not the one of the list loaded before
     */
    @Test
    public void aPlaceToldBeforeIsTheOneYouTubeHas() {
        getService().save(new State(listed(20_000, 0), 30_000, DURATION_MS));

        play(listed(20_000, 0), 45_000);

        assertTrue(isPlaceYouTubeHas(30_000));
        assertFalse(isPlaceYouTubeHas(40_000));
    }

    /**
     * Watched on another device since the place saved here
     */
    @Test
    public void aNewerPlaceOfTheListIsTheOneYouTubeHas() {
        getService().save(new State(listed(6_500, 0), 30_000, DURATION_MS));

        play(listed(48_000, System.currentTimeMillis() + 60_000), 54_000);

        assertTrue(isPlaceYouTubeHas(48_000));
        assertFalse(isPlaceYouTubeHas(40_000));
    }

    @Test
    public void thePlaceYouTubeStillHasSurvivesRestartAndASpeedChange() throws InterruptedException {
        getService().save(getService().createUntoldState(listed(20_000, 0), 45_000, DURATION_MS, 1f).withSpeed(1.5f));
        getService().save(createState("told", 1_000));

        restart();

        State untold = getService().getByVideoId("a");
        assertEquals(1.5f, untold.speed, 0);
        assertEquals(45_000, untold.positionMs);
        assertTrue(isPlaceYouTubeHas(20_000));
        assertFalse(getService().getByVideoId("told").isOldProgress(listed(20_000, 0)));
    }

    /**
     * Play from start in the menu, the duration not known there: YouTube's place, and the one here told before, are kept
     */
    @Test
    public void aStartOfNoDurationKeepsThePlaceYouTubeHas() {
        getService().save(new State(listed(20_000, 0), 40_000, DURATION_MS));

        State start = getService().createUntoldState(listed(20_000, 0), 0, -1, 1f);

        assertFalse(start.isOutdated(listed(20_000, start.timestamp + 60_000)));
        assertFalse(start.isOutdated(listed(40_000, start.timestamp + 60_000)));
        assertTrue(start.isOldProgress(listed(40_000, 0)));
        assertFalse(start.isOldProgress(listed(30_000, 0)));
    }

    /**
     * Saved by upstream's app: one place, the one YouTube still has
     */
    @Test
    public void thePlaceUpstreamSavedIsRead() {
        State state = State.from("a&sf;45000&sf;60000&sf;1.0&sf;1000&sf;33.3");

        assertFalse(state.isOutdated(listed(20_000, 2_000)));
        assertTrue(state.isOutdated(listed(30_000, 2_000)));
    }

    private static boolean isPlaceYouTubeHas(long positionMs) {
        return getService().getByVideoId("a").isOldProgress(listed(positionMs, 0));
    }

    /**
     * Its bar on a card is where it resumes from, unless YouTube has a newer place
     */
    @Test
    public void aCardWithThePlaceYouTubeStillHasShowsTheAppsOne() {
        play(listed(20_000, 0), 45_000);

        assertEquals(75, addToGroup(100f / 3).percentWatched, 0.1f);
        assertEquals(50, addToGroup(50).percentWatched, 0);
        assertEquals(100, addToGroup(100).percentWatched, 0);
    }

    @Test
    public void brokenHistorySurvivesRestart() throws InterruptedException {
        VideoStateService service = getService();
        service.setHistoryBroken(true);
        service.save(createState("a", 1_000));

        restart();

        assertTrue(getService().isHistoryBroken());
        assertEquals(Arrays.asList("a"), getVideoIds(getService().getStates()));
    }

    /**
     * Written off the main thread, right after the change: no delay to lose it in
     */
    @Test
    public void changeWrittenRightAway() throws InterruptedException {
        getService().save(createState("instant", 1_000));

        assertFalse(isSaved("instant"));

        ShadowLooper.shadowMainLooper().idle();
        long deadlineMs = System.currentTimeMillis() + 5_000;

        while (!isSaved("instant") && System.currentTimeMillis() < deadlineMs) {
            Thread.sleep(10);
        }

        assertTrue(isSaved("instant"));
    }

    @Test
    public void restoreKeepsLaterCopyOfEqualStates() throws InterruptedException {
        setSaved(Arrays.asList(createState("a", 1_000), createState("b", 2_000), createState("a", 5_000), createState("c", 3_000)));

        List<State> restored = getService().getStates();

        assertEquals(Arrays.asList("b", "a", "c"), getVideoIds(restored));
        assertEquals(5_000, restored.get(1).positionMs);
    }

    /**
     * Restored at once, not one by one, but the same states in the same order
     */
    @Test
    public void restoreKeepsWhatAddingOneByOneKeeps() throws InterruptedException {
        int maxSize = Utils.isEnoughRam() ? 5_000 : 500;
        List<State> saved = new ArrayList<>();

        for (int i = 0; i < maxSize + 50; i++) {
            saved.add(createState("video" + i, i));

            if (i > 0 && i % 100 == 0) {
                saved.add(createState("video" + (i - 50), i)); // watched again
            }
        }

        List<State> oneByOne = Helpers.createSafeLRUList(maxSize);

        for (State state : saved) {
            oneByOne.add(state);
        }

        setSaved(saved);

        List<State> restored = getService().getStates();

        assertEquals(maxSize + 1, restored.size());
        assertEquals(getVideoIds(oneByOne), getVideoIds(restored));
        assertEquals(getPositions(oneByOne), getPositions(restored));
    }

    /**
     * Read from the bytes, but as the text was read: Helpers.splitData, Helpers.split and State.from
     */
    @Test
    public void restoreReadsTheBytesAsTheText() throws InterruptedException {
        String a = createState("a", 1_000).toString();
        String b = createState("b", 2_000).toString();
        String c = createState("c", 3_000).toString();
        String unicode = createState("ünï • 日本 😀", 4_000).toString();
        String[] cases = {
                a + DELIM + b + DELIM + c,
                DELIM + a + DELIM + b,
                a + DELIM + DELIM + b,
                a + DELIM + b + DELIM + DELIM,
                a + DELIM + " " + DELIM + b,
                unicode + DELIM + a,
                a + DELIM + b + "%OB%true",
                a + DELIM + b + "%OB%false",
                a + "%OB%",
                a + "%OB%true%OB%false",
                a + "%OB%%OB%true",
                "%OB%true",
                "null%OB%true",
                "   ",
                "old_video_id&sf;1000",
                "x&sf;5&sf;&sf;",
                " &sf;7",
                "&sf;&sf;",
        };

        for (String data : cases) {
            String[] split = Helpers.splitData(data);
            String states = Helpers.parseStr(split, 0);
            List<String> expected = new ArrayList<>();

            if (states != null) {
                for (String spec : Helpers.split(states, DELIM)) {
                    State state = State.from(spec);

                    if (state != null) {
                        expected.add(state.toString());
                    }
                }
            }

            VideoStateService.resetInstanceForTesting();
            getPrefs().setData(getPrefs().getStateUpdaterKey(), data);
            List<String> restored = new ArrayList<>();

            for (State state : getService().getStates()) {
                restored.add(state.toString());
            }

            assertEquals(data, expected, restored);
            assertEquals(data, Helpers.parseBoolean(split, 1), getService().isHistoryBroken());
        }
    }

    private static Video addToGroup(float percentWatched) {
        Video video = listed(0, 0);
        video.percentWatched = percentWatched;
        VideoGroup.from(new ArrayList<>()).add(video);

        return video;
    }

    /**
     * As VideoStateController#savePosition with the history paused
     */
    private static void play(Video video, long positionMs) {
        State state = getService().createUntoldState(video, positionMs, DURATION_MS, 1f);
        getService().save(state);
        video.sync(state);
    }

    /**
     * The video "a" of a list loaded at the time, with the place YouTube has
     */
    private static Video listed(long positionMs, long timeMs) {
        Video video = createState("a", 0).video;
        video.setProgress(ClipProgress.from(positionMs, DURATION_MS, timeMs));

        return video;
    }

    private static State createState(String videoId, long positionMs) {
        Video video = new Video();
        video.videoId = videoId;
        video.title = "Title " + videoId;

        return new State(video, positionMs, DURATION_MS);
    }

    private static void restart() throws InterruptedException {
        getService().persistNow();
        ShadowLooper.shadowMainLooper().idle();
        VideoStateService.resetInstanceForTesting();
    }

    private static void setSaved(List<State> states) throws InterruptedException {
        VideoStateService.resetInstanceForTesting();
        getPrefs().setData(getPrefs().getStateUpdaterKey(), Helpers.merge(DELIM, states.toArray()));
    }

    private static boolean isSaved(String videoId) {
        String data = getPrefs().getStateUpdaterData();
        return data != null && data.contains(videoId);
    }

    private static List<String> getVideoIds(List<State> states) {
        List<String> result = new ArrayList<>();

        for (State state : states) {
            result.add(state.video.videoId);
        }

        return result;
    }

    private static List<Long> getPositions(List<State> states) {
        List<Long> result = new ArrayList<>();

        for (State state : states) {
            result.add(state.positionMs);
        }

        return result;
    }

    /**
     * AppPrefs outlives the test, so do the saved states
     */
    private static void clearSaved() throws InterruptedException {
        VideoStateService.resetInstanceForTesting();
        getPrefs().setData(getPrefs().getStateUpdaterKey(), "");
    }

    private static AppPrefs getPrefs() {
        return AppPrefs.instance(RuntimeEnvironment.getApplication());
    }

    private static VideoStateService getService() {
        return VideoStateService.instance(RuntimeEnvironment.getApplication());
    }

    /**
     * Reset progress: kept past the time it was saved. As saved before there was one, in its place: read still.
     */
    @Test
    public void theProgressResetIsKeptWithTheTime() {
        Video video = new Video();
        video.videoId = "resetVideo";
        State reset = new State(video, 0, 600_000, 1.5f, 60);
        String spec = reset.toString();

        State read = State.from(spec);
        assertEquals(60, read.resetPercent, 0);
        assertEquals(reset.timestamp, read.timestamp);
        assertEquals(1.5f, read.speed, 0);

        State old = State.from(spec.replace("&sf;" + reset.timestamp, "").replace("&sf;-1.0&sf;false", ""));
        assertEquals(60, old.resetPercent, 0);
        assertEquals(0, old.timestamp);

        State played = State.from(new State(video, 5_000, 600_000).toString());
        assertEquals(-1, played.resetPercent, 0);
        assertTrue(played.timestamp > 0);
    }
}
