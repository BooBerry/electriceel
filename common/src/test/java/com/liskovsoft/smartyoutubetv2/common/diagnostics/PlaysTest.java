package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * How a video's play went on from its start, kept with the start whether or not anything failed: QYZPW0FN's video was paused by the
 * media session six times in 13 minutes, and 6EZTNXBF's five plays ended 10 to 381 s in with nothing recorded
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PlaysTest {
    private static final long WALL_OFFSET_MS = 1_795_125_600_000L;
    private static final long START_TS = WALL_OFFSET_MS + 47_000;
    private final AtomicLong mNow = new AtomicLong(50_000);
    private final List<Long> mStarts = new ArrayList<>();
    private final List<JSONObject> mPlays = new ArrayList<>();

    @Before
    public void setUp() {
        Plays.resetForTesting();
        PlayerCommands.resetForTesting();
        usePlaysHooks();
    }

    @After
    public void tearDown() {
        VideoStarts.resetForTesting();
        Plays.resetForTesting();
        PlayerCommands.resetForTesting();
        PlaybackSpeed.resetForTesting();
    }

    /**
     * 0HCC641V -LPIayq78Zw: 33 min of video played to its end in 20 min 45 s, at 1.5x, which nothing said. A play says how long it
     * played at each speed.
     */
    @Test
    public void aPlaySaysHowLongItPlayedAtEachSpeed() throws Exception {
        Plays.onStarted("-LPIayq78Zw", START_TS, true);
        mNow.addAndGet(3_000);
        PlaybackSpeed.onChanged(1.5f);
        mNow.addAndGet(60_000);
        Plays.onEnded(1_996_000);

        JSONArray speeds = mPlays.get(mPlays.size() - 1).getJSONArray("speeds");

        assertEquals(2, speeds.length());
        assertEquals(1.0, speeds.getJSONObject(0).getDouble("speed"), 0);
        assertEquals(3_000, speeds.getJSONObject(0).getLong("playedMs"));
        assertEquals(1.5, speeds.getJSONObject(1).getDouble("speed"), 0);
        assertEquals(60_000, speeds.getJSONObject(1).getLong("playedMs"));
        // A speed that's the same, rounded to the hundredth, isn't another
        PlaybackSpeed.onChanged(1.500001f);
        assertEquals(1.5f, PlaybackSpeed.get(), 0);
    }

    /**
     * A pause the app didn't ask for is written when it comes, with what asked for it, and how long till it was played on
     */
    @Test
    public void aPauseFromOutsideTheAppIsKeptWithThePlay() throws Exception {
        Plays.onStarted("video", START_TS, true);
        mNow.addAndGet(29_234);
        PlayerCommands.onPlayWhenReady(false, PlayerCommands.SOURCE_MEDIA_SESSION, "android", 29_234);
        Plays.onPlaying(false, 29_234);

        assertEquals(1, mPlays.size());
        assertEquals(Long.valueOf(START_TS), mStarts.get(0));
        JSONObject first = mPlays.get(0);
        assertEquals(29_234, first.getLong("playedMs"));
        assertFalse("it goes on", first.has("end"));
        assertEquals(1, first.getJSONObject("pauseCounts").getInt(PlayerCommands.SOURCE_MEDIA_SESSION));
        JSONObject pause = first.getJSONArray("pauses").getJSONObject(0);
        assertEquals(WALL_OFFSET_MS + 50_000 + 29_234, pause.getLong("ts"));
        assertEquals(29_234, pause.getLong("positionMs"));
        assertEquals(PlayerCommands.SOURCE_MEDIA_SESSION, pause.getString("source"));
        assertEquals("android", pause.getString("sender"));
        assertFalse(pause.has("resumedAfterMs"));

        // The user plays it on, and it comes again a minute later
        mNow.addAndGet(4_639);
        PlayerCommands.onPlayWhenReady(true, PlayerCommands.SOURCE_APP, 29_240);
        Plays.onPlaying(true, 29_240);
        mNow.addAndGet(59_931);
        PlayerCommands.onPlayWhenReady(false, PlayerCommands.SOURCE_MEDIA_SESSION, "android", 89_235);

        assertEquals(2, mPlays.size());
        JSONObject second = mPlays.get(1);
        assertEquals(29_234 + 59_931, second.getLong("playedMs"));
        assertEquals(2, second.getJSONObject("pauseCounts").getInt(PlayerCommands.SOURCE_MEDIA_SESSION));
        JSONArray pauses = second.getJSONArray("pauses");
        assertEquals(2, pauses.length());
        assertEquals(4_639, pauses.getJSONObject(0).getLong("resumedAfterMs"));
        assertEquals(PlayerCommands.SOURCE_APP, pauses.getJSONObject(0).getString("resumedBy"));
        // A fixed time apart: a device's, not a person's
        assertEquals(64_570, pauses.getJSONObject(1).getLong("ts") - pauses.getJSONObject(0).getLong("ts"));
    }

    /**
     * The app's own pause (the user's) is counted, and written when the play ends: with where it ended and how long it played
     */
    @Test
    public void aPauseOfTheAppsIsWrittenWithTheEnd() throws Exception {
        Plays.onStarted("video", START_TS, true);
        mNow.addAndGet(10_000);
        PlayerCommands.onPlayWhenReady(false, PlayerCommands.SOURCE_APP, 10_000);
        Plays.onPlaying(false, 10_000);

        assertTrue(mPlays.isEmpty());

        mNow.addAndGet(5_000);
        Plays.onFinish(-1);

        assertEquals(1, mPlays.size());
        JSONObject play = mPlays.get(0);
        assertEquals(Plays.END_LEFT, play.getString("end"));
        assertEquals(10_000, play.getLong("playedMs"));
        assertEquals(10_000, play.getLong("endPositionMs"));
        assertEquals(1, play.getJSONObject("pauseCounts").getInt(PlayerCommands.SOURCE_APP));
        assertFalse(play.getJSONArray("pauses").getJSONObject(0).has("sender"));
        assertFalse(play.getJSONArray("pauses").getJSONObject(0).has("resumedAfterMs"));
    }

    /**
     * It ends when its video does, when another one is loaded, or when its video starts again: once
     */
    @Test
    public void aPlayEndsOnceWithHow() throws Exception {
        Plays.onStarted("first", START_TS, true);
        // A reload of the video goes on with it
        Plays.onNewVideo("first");
        assertTrue(mPlays.isEmpty());

        Plays.onNewVideo("second");
        assertEquals(Plays.END_REPLACED, mPlays.get(0).getString("end"));
        assertEquals(Long.valueOf(START_TS), mStarts.get(0));
        assertFalse("no pause, nothing of them", mPlays.get(0).has("pauseCounts"));
        assertFalse(mPlays.get(0).has("pauses"));

        Plays.onStarted("second", START_TS + 1, true);
        Plays.onStarted("second", START_TS + 2, true);
        assertEquals(Plays.END_RESTARTED, mPlays.get(1).getString("end"));
        assertEquals(Long.valueOf(START_TS + 1), mStarts.get(1));

        mNow.addAndGet(300_000);
        Plays.onEnded(300_500);
        assertEquals(Plays.END_ENDED, mPlays.get(2).getString("end"));
        assertEquals(300_000, mPlays.get(2).getLong("playedMs"));
        assertEquals(300_500, mPlays.get(2).getLong("endPositionMs"));

        // The player closed after it: it ended at its video's end still, and nothing more of it after
        Plays.onFinish(300_500);
        assertEquals(Plays.END_ENDED, mPlays.get(3).getString("end"));
        assertEquals(300_000, mPlays.get(3).getLong("playedMs"));
        Plays.onViewPaused(300_500);
        assertEquals(4, mPlays.size());
    }

    /**
     * 6EZTNXBF: a play that ended 44.2 s in, as the player's screen went behind another. Written there, the app may be closed: that's
     * how it ended unless it's seen again.
     */
    @Test
    public void aPlayWhoseScreenWentBehindAnotherEndedThereUnlessItsSeenAgain() throws Exception {
        Plays.onStarted("video", START_TS, true);
        mNow.addAndGet(44_213);
        Plays.onViewPaused(123_250);

        assertEquals(1, mPlays.size());
        assertEquals(Plays.END_BACKGROUND, mPlays.get(0).getString("end"));
        assertEquals(44_213, mPlays.get(0).getLong("playedMs"));
        assertEquals(123_250, mPlays.get(0).getLong("endPositionMs"));

        // Cleared away there (the player closed in the background)
        Plays.onPlaying(false, -1);
        Plays.onFinish(-1);
        assertEquals(Plays.END_BACKGROUND, mPlays.get(1).getString("end"));

        // Back in front, it goes on: left when the player is closed
        Plays.onStarted("other", START_TS + 1, true);
        Plays.onViewPaused(5_000);
        Plays.onViewResumed();
        mNow.addAndGet(20_000);
        Plays.onFinish(25_000);

        assertEquals(Plays.END_LEFT, mPlays.get(mPlays.size() - 1).getString("end"));
        assertEquals(25_000, mPlays.get(mPlays.size() - 1).getLong("endPositionMs"));
    }

    /**
     * Ready and paused when its start was recorded: nothing played till it's played
     */
    @Test
    public void aStartThatWasPausedPlaysOnceItsPlayed() throws Exception {
        Plays.onStarted("video", START_TS, false);
        mNow.addAndGet(30_000);
        Plays.onPlaying(true, 0);
        mNow.addAndGet(7_000);
        Plays.onPlaying(false, 7_000);
        mNow.addAndGet(60_000);
        Plays.onFinish(-1);

        assertEquals(7_000, mPlays.get(0).getLong("playedMs"));
        assertEquals(7_000, mPlays.get(0).getLong("endPositionMs"));
    }

    @Test
    public void onlyTheLastPausesAreKeptOneByOne() throws Exception {
        Plays.onStarted("video", START_TS, true);

        for (int i = 0; i < Plays.MAX_PAUSES + 3; i++) {
            PlayerCommands.onPlayWhenReady(false, PlayerCommands.SOURCE_APP, i);
            PlayerCommands.onPlayWhenReady(true, PlayerCommands.SOURCE_APP, i);
        }

        Plays.onFinish(-1);

        JSONObject play = mPlays.get(0);
        assertEquals(Plays.MAX_PAUSES + 3, play.getJSONObject("pauseCounts").getInt(PlayerCommands.SOURCE_APP));
        assertEquals(Plays.MAX_PAUSES, play.getJSONArray("pauses").length());
        assertEquals(3, play.getJSONArray("pauses").getJSONObject(0).getLong("positionMs"));
    }

    /**
     * QNXHB8CA: the player was made again three times in a play, each followed by a seek to where it was, and nothing said why. A play
     * keeps why each time and how long it was without one.
     */
    @Test
    public void aPlaySaysWhyItsPlayerWasMadeAgain() throws Exception {
        Plays.onStarted("zI9VYkPvXQc", START_TS, true);
        Plays.onPlaying(true, 0);
        mNow.addAndGet(90_000);
        Plays.onPlaying(false, 90_000);
        Plays.onPlayerRemade(Plays.REMADE_SCREEN_STOPPED, 4_200);
        mNow.addAndGet(1_000);
        Plays.onPlaying(true, 90_000);
        Plays.onFinish(100_200);

        JSONObject play = mPlays.get(mPlays.size() - 1);
        assertEquals(1, play.getInt("remakeCount"));
        JSONObject remake = play.getJSONArray("remakes").getJSONObject(0);
        assertEquals(WALL_OFFSET_MS + 140_000, remake.getLong("ts"));
        assertEquals("screen stopped", remake.getString("why"));
        assertEquals(4_200, remake.getLong("goneMs"));
        assertEquals(90_000, remake.getLong("positionMs"));
    }

    /**
     * XF9KYTK1 0zujjiTyeiA: a resume from 0:07 was left at 0:00.711, and nothing said what had sent it back. A play's seeks are kept with
     * it, the last ones one by one; one without any has none.
     */
    @Test
    public void aPlaysSeeksAreKeptWithIt() throws Exception {
        Plays.onStarted("video", START_TS, true);
        mNow.addAndGet(150);
        Plays.onSeek(PlayerCommands.SOURCE_APP, 100);

        for (int i = 0; i < Plays.MAX_SEEKS; i++) {
            Plays.onSeek(PlayerCommands.SOURCE_MEDIA_SESSION, 1_000 + i);
        }

        Plays.onFinish(711);
        Plays.onStarted("other", START_TS + 1, true);
        Plays.onFinish(5_000);

        JSONObject play = mPlays.get(0);
        assertEquals(Plays.MAX_SEEKS + 1, play.getInt("seekCount"));
        JSONArray seeks = play.getJSONArray("seeks");
        assertEquals(Plays.MAX_SEEKS, seeks.length());
        JSONObject first = seeks.getJSONObject(0);
        assertEquals(WALL_OFFSET_MS + 50_000 + 150, first.getLong("ts"));
        assertEquals(1_000, first.getLong("positionMs"));
        assertEquals(PlayerCommands.SOURCE_MEDIA_SESSION, first.getString("source"));
        assertFalse("a test's, not the app's code", first.has("caller"));
        assertFalse(mPlays.get(1).has("seekCount"));
        assertFalse(mPlays.get(1).has("seeks"));
    }

    /**
     * No start played (e.g. a card's preview, which isn't timed): nothing to add to
     */
    @Test
    public void withNoStartNothingIsWritten() {
        PlayerCommands.onPlayWhenReady(false, PlayerCommands.SOURCE_MEDIA_SESSION, "android", 1_000);
        Plays.onPlaying(false, 1_000);
        Plays.onViewPaused(1_000);
        Plays.onEnded(1_000);
        Plays.onFinish(1_000);

        assertTrue(mPlays.isEmpty());
    }

    /**
     * A start that played begins its play: what's written of it is that start's
     */
    @Test
    public void aStartThatPlayedBeginsItsPlay() throws Exception {
        VideoStartFixture fixture = new VideoStartFixture();
        // The fixture reset them
        usePlaysHooks();
        VideoStart start = fixture.slowStart();
        mNow.addAndGet(12_000);

        Plays.onFinish(12_000);

        assertEquals(1, mPlays.size());
        assertEquals(Long.valueOf(start.ts), mStarts.get(0));
        assertEquals(12_000, mPlays.get(0).getLong("playedMs"));
        assertEquals(Plays.END_LEFT, mPlays.get(0).getString("end"));
    }

    /**
     * YFYMBQ6A (electriceel#157): 10 of 22 videos played to their end never went on to the next one, and nothing recorded why. A play
     * has its metadata's loads, the one asked as the video loaded (before the play began) too, and a failure is written when it comes.
     */
    @Test
    public void aPlayHasItsMetadatasLoadsTheOneBeforeItsStartToo() throws Exception {
        Plays.onMetadataAsked("video", Plays.METADATA_START);
        mNow.addAndGet(300);
        Plays.onStarted("video", START_TS, true);
        mNow.addAndGet(1_700);
        Plays.onMetadataDone("video", Plays.METADATA_FAILED, "HTTP 429");

        assertEquals("a failure is written at once", 1, mPlays.size());
        JSONObject metadata = mPlays.get(0).getJSONObject("metadata");
        assertEquals(1, metadata.getInt("loadCount"));
        JSONObject load = metadata.getJSONArray("loads").getJSONObject(0);
        assertEquals(WALL_OFFSET_MS + 50_000, load.getLong("ts"));
        assertEquals(Plays.METADATA_START, load.getString("trigger"));
        assertEquals(2_000, load.getLong("ms"));
        assertEquals(Plays.METADATA_FAILED, load.getString("result"));
        assertEquals("HTTP 429", load.getString("error"));

        // Asked again, still going when the play ends
        mNow.addAndGet(2_000);
        Plays.onMetadataAsked("video", Plays.METADATA_RETRY);
        Plays.onFinish(10_000);

        JSONArray loads = mPlays.get(mPlays.size() - 1).getJSONObject("metadata").getJSONArray("loads");
        assertEquals(2, loads.length());
        assertEquals(Plays.METADATA_RETRY, loads.getJSONObject(1).getString("trigger"));
        assertFalse("going on", loads.getJSONObject(1).has("result"));
    }

    /**
     * Another video's loads aren't the play's; another load of the video drops the one going on
     */
    @Test
    public void anotherVideosLoadsArentThePlaysAndANewLoadDropsTheOneGoingOn() throws Exception {
        Plays.onMetadataAsked("other", Plays.METADATA_START);
        Plays.onStarted("video", START_TS, true);
        Plays.onMetadataAsked("video", Plays.METADATA_RETRY);
        Plays.onMetadataAsked("video", Plays.METADATA_END);
        mNow.addAndGet(800);
        Plays.onMetadataDone("video", Plays.METADATA_OK, null);
        Plays.onMetadataDone("other", Plays.METADATA_FAILED, "can't connect");
        Plays.onFinish(1_000);

        JSONObject metadata = mPlays.get(mPlays.size() - 1).getJSONObject("metadata");
        assertEquals(2, metadata.getInt("loadCount"));
        JSONArray loads = metadata.getJSONArray("loads");
        assertEquals(Plays.METADATA_CANCELLED, loads.getJSONObject(0).getString("result"));
        assertEquals(Plays.METADATA_OK, loads.getJSONObject(1).getString("result"));
        assertEquals(800, loads.getJSONObject(1).getLong("ms"));
    }

    /**
     * The end of the video waiting for the next one: written when it begins and when it ends, how long it waited and how it ended; one
     * still going when another video opened has no outcome
     */
    @Test
    public void theWaitForTheNextVideoIsWrittenWithHowItEnded() throws Exception {
        Plays.onStarted("video", START_TS, true);
        mNow.addAndGet(60_000);
        Plays.onEnded(60_000);
        Plays.onNextWait(Plays.METADATA_END);

        JSONObject wait = mPlays.get(mPlays.size() - 1).getJSONObject("nextWait");
        assertEquals(WALL_OFFSET_MS + 110_000, wait.getLong("ts"));
        assertEquals(Plays.METADATA_END, wait.getString("by"));
        assertEquals(0, wait.getLong("waitedMs"));
        assertFalse(wait.has("outcome"));

        mNow.addAndGet(23_000);
        Plays.onNextWaitEnd(Plays.NEXT_WAIT_GAVE_UP);
        wait = mPlays.get(mPlays.size() - 1).getJSONObject("nextWait");
        assertEquals(23_000, wait.getLong("waitedMs"));
        assertEquals(Plays.NEXT_WAIT_GAVE_UP, wait.getString("outcome"));

        // The Next button waits again; the user opens another video meanwhile
        mNow.addAndGet(5_000);
        Plays.onNextWait(Plays.METADATA_NEXT);
        mNow.addAndGet(9_000);
        Plays.onNewVideo("another");

        JSONObject last = mPlays.get(mPlays.size() - 1);
        wait = last.getJSONObject("nextWait");
        assertEquals(Plays.METADATA_NEXT, wait.getString("by"));
        assertEquals(9_000, wait.getLong("waitedMs"));
        assertFalse(wait.has("outcome"));
        assertEquals(2, wait.getInt("count"));
        assertEquals(Plays.END_ENDED, last.getString("end"));
    }

    /**
     * NBFFQG45: the comments panel said "Oops! Nothing here" over "130 comments" while YouTube's /next refused the app, and nothing of
     * it was recorded. A play has its comments' loads: what asked for each, how it ended and why; a failure is written when it comes.
     */
    @Test
    public void aPlayHasItsCommentsLoads() throws Exception {
        Plays.onStarted("video", START_TS, true);
        Plays.onCommentsAsked("video", Plays.COMMENTS_OPEN);
        mNow.addAndGet(9_000);
        Plays.onCommentsDone("video", Plays.COMMENTS_FAILED, -1, null, "HTTP 403 (www.youtube.com)");

        assertEquals("a failure is written at once", 1, mPlays.size());
        JSONObject comments = mPlays.get(0).getJSONObject("comments");
        assertEquals(1, comments.getInt("loadCount"));
        JSONObject load = comments.getJSONArray("loads").getJSONObject(0);
        assertEquals(WALL_OFFSET_MS + 50_000, load.getLong("ts"));
        assertEquals(Plays.COMMENTS_OPEN, load.getString("trigger"));
        assertEquals(9_000, load.getLong("ms"));
        assertEquals(Plays.COMMENTS_FAILED, load.getString("result"));
        assertEquals("HTTP 403 (www.youtube.com)", load.getString("error"));
        assertFalse(load.has("count"));

        // Its next try loads, a page more has none, and the replies asked drop a load going on
        mNow.addAndGet(2_000);
        Plays.onCommentsAsked("video", Plays.COMMENTS_RETRY);
        mNow.addAndGet(700);
        Plays.onCommentsDone("video", Plays.COMMENTS_OK, 20, null, null);
        Plays.onCommentsAsked("video", Plays.COMMENTS_MORE);
        Plays.onCommentsDone("video", Plays.COMMENTS_EMPTY, 0, "no itemSectionContinuation", null);
        Plays.onCommentsAsked("video", Plays.COMMENTS_MORE);
        Plays.onCommentsAsked("video", Plays.COMMENTS_REPLIES);
        // Another video's aren't the play's
        Plays.onCommentsAsked("other", Plays.COMMENTS_OPEN);
        Plays.onCommentsDone("other", Plays.COMMENTS_FAILED, -1, null, "refused (www.youtube.com)");
        Plays.onFinish(30_000);

        comments = mPlays.get(mPlays.size() - 1).getJSONObject("comments");
        assertEquals(5, comments.getInt("loadCount"));
        JSONArray loads = comments.getJSONArray("loads");
        assertEquals(5, loads.length());
        assertEquals(Plays.COMMENTS_RETRY, loads.getJSONObject(1).getString("trigger"));
        assertEquals(20, loads.getJSONObject(1).getInt("count"));
        assertEquals(700, loads.getJSONObject(1).getLong("ms"));
        assertEquals(Plays.COMMENTS_EMPTY, loads.getJSONObject(2).getString("result"));
        assertEquals("no itemSectionContinuation", loads.getJSONObject(2).getString("empty"));
        assertEquals(Plays.COMMENTS_CANCELLED, loads.getJSONObject(3).getString("result"));
        assertEquals(Plays.COMMENTS_REPLIES, loads.getJSONObject(4).getString("trigger"));
        assertFalse("going on", loads.getJSONObject(4).has("result"));
    }

    /**
     * A refusal showed only as blurrier seek previews. A play has the lookups of its larger ones, also one told before its first frame;
     * a failure is written when it comes.
     */
    @Test
    public void aPlayHasItsLargePreviewsLookups() throws Exception {
        Plays.onLargePreviews("other", new JSONObject().put("result", "refused"), true);
        Plays.onLargePreviews("video", new JSONObject().put("result", "ok"), false);
        Plays.onStarted("video", START_TS, true);
        assertTrue("it goes with the play", mPlays.isEmpty());

        Plays.onLargePreviews("video", new JSONObject().put("result", "failed"), true);
        assertEquals("a failure is written at once", 1, mPlays.size());

        // Another video's isn't the play's
        Plays.onLargePreviews("other", new JSONObject().put("result", "failed"), true);
        assertEquals(1, mPlays.size());

        for (int i = 0; i < Plays.MAX_LARGE_PREVIEWS; i++) {
            Plays.onLargePreviews("video", new JSONObject().put("result", "paused"), false);
        }

        Plays.onFinish(30_000);

        JSONObject first = mPlays.get(0).getJSONObject("largePreviews");
        assertEquals(2, first.getInt("count"));
        assertEquals("ok", first.getJSONArray("lookups").getJSONObject(0).getString("result"));
        assertEquals("failed", first.getJSONArray("lookups").getJSONObject(1).getString("result"));
        JSONObject last = mPlays.get(mPlays.size() - 1).getJSONObject("largePreviews");
        assertEquals(2 + Plays.MAX_LARGE_PREVIEWS, last.getInt("count"));
        assertEquals(Plays.MAX_LARGE_PREVIEWS, last.getJSONArray("lookups").length());
    }

    @Test
    public void aPlayWithNoLargePreviewsLookupHasNone() {
        Plays.onStarted("video", START_TS, true);
        Plays.onFinish(30_000);

        assertFalse(mPlays.get(mPlays.size() - 1).has("largePreviews"));
    }

    /**
     * NBFFQG45: every /next got HTTP 403 after 8-9.7 s, and the report said only "HTTP 403 (www.youtube.com)". A play has its /next
     * requests as they went, the one of its video before its play began too; a continuation's (comments) is the play's; a failure is
     * written when it comes.
     */
    @Test
    public void aPlayHasItsNextRequestsTheOneBeforeItsStartToo() throws Exception {
        NextRequests.Request metadata = request(1_000, "metadata", "video", NextRequests.RESULT_HTTP_ERROR);
        metadata.code = 403;
        metadata.ms = 9_704;
        metadata.waitMs = 9_600;
        metadata.unauthorizedMs = 1_100;
        metadata.tokenMs = 150;
        metadata.tokenMade = true;
        metadata.reused = true;
        metadata.body = "{ \"error\": { \"code\": 403 } }";
        Plays.onNextRequest(metadata);
        // Another video's
        Plays.onNextRequest(request(1_500, "metadata", "other", NextRequests.RESULT_OK));
        Plays.onStarted("video", START_TS, true);

        assertTrue("written with the play", mPlays.isEmpty());
        NextRequests.Request comments = request(3_000, "comments", null, NextRequests.RESULT_FAILED);
        comments.error = "timed out (www.youtube.com)";
        Plays.onNextRequest(comments);

        assertEquals("a failure is written at once", 1, mPlays.size());
        JSONObject next = mPlays.get(0).getJSONObject("nextRequests");
        assertEquals(2, next.getInt("count"));
        JSONArray requests = next.getJSONArray("requests");
        JSONObject refused = requests.getJSONObject(0);
        assertEquals("metadata", refused.getString("purpose"));
        assertEquals(NextRequests.RESULT_HTTP_ERROR, refused.getString("result"));
        assertEquals(403, refused.getInt("code"));
        assertEquals(9_704, refused.getLong("ms"));
        assertEquals(9_600, refused.getLong("waitMs"));
        assertEquals(1_100, refused.getLong("unauthorizedMs"));
        assertEquals(150, refused.getLong("tokenMs"));
        assertTrue(refused.getBoolean("tokenMade"));
        assertTrue(refused.getBoolean("reused"));
        assertEquals("{ \"error\": { \"code\": 403 } }", refused.getString("body"));
        assertFalse("not known", refused.has("bytes"));
        assertFalse("the play's video isn't written again", refused.has("videoId"));
        assertEquals("timed out (www.youtube.com)", requests.getJSONObject(1).getString("error"));
    }

    /**
     * Over the most kept, the oldest that didn't fail goes first: a play's failures stay
     */
    @Test
    public void aPlaysFailedNextRequestsAreKeptBeforeTheOthers() throws Exception {
        Plays.onStarted("video", START_TS, true);
        Plays.onNextRequest(request(1_000, "metadata", "video", NextRequests.RESULT_HTTP_ERROR));

        for (int i = 0; i < Plays.MAX_NEXT_REQUESTS; i++) {
            Plays.onNextRequest(request(2_000 + i, "comments", null, NextRequests.RESULT_OK));
        }

        Plays.onFinish(10_000);

        JSONObject next = mPlays.get(mPlays.size() - 1).getJSONObject("nextRequests");
        assertEquals(Plays.MAX_NEXT_REQUESTS + 1, next.getInt("count"));
        JSONArray requests = next.getJSONArray("requests");
        assertEquals(Plays.MAX_NEXT_REQUESTS, requests.length());
        assertEquals(NextRequests.RESULT_HTTP_ERROR, requests.getJSONObject(0).getString("result"));
        assertEquals(WALL_OFFSET_MS + 2_001, requests.getJSONObject(1).getLong("ts"));
    }

    /**
     * A body is whole the first time its start comes in the play, its start only after that: YA5NJ51X's play got the same refusal
     * page up to 5 times, and 100 plays of 20 whole pages would be 6 MB
     */
    @Test
    public void aPlaysBodyIsWholeTheFirstTimeItsStartComes() throws Exception {
        StringBuilder page = new StringBuilder("We're sorry...");

        while (page.length() < NextRequests.MAX_BODY_CHARS + 100) {
            page.append(" automated queries");
        }

        Plays.onStarted("video", START_TS, true);

        // Like a "Sorry" page with its time in it: the same start, not the same end
        for (int i = 0; i < 2; i++) {
            NextRequests.Request refused = request(1_000 + i, "metadata", "video", NextRequests.RESULT_HTTP_ERROR);
            refused.body = page + " Time: " + i;
            Plays.onNextRequest(refused);
        }

        NextRequests.Request other = request(2_000, "comments", null, NextRequests.RESULT_HTTP_ERROR);
        other.body = "{ \"error\": { \"code\": 429 } }";
        Plays.onNextRequest(other);

        JSONArray requests = mPlays.get(mPlays.size() - 1).getJSONObject("nextRequests").getJSONArray("requests");
        assertEquals(page + " Time: 0", requests.getJSONObject(0).getString("body"));
        assertEquals(NextRequests.shortBody(page + " Time: 1"), requests.getJSONObject(1).getString("body"));
        assertTrue(requests.getJSONObject(1).getString("body").endsWith("…"));
        assertEquals("{ \"error\": { \"code\": 429 } }", requests.getJSONObject(2).getString("body"));
    }

    private static NextRequests.Request request(long ts, String purpose, String videoId, String result) {
        return new NextRequests.Request(WALL_OFFSET_MS + ts, purpose, videoId, result);
    }

    private void usePlaysHooks() {
        Plays.sClock = mNow::get;
        Plays.sWallClock = () -> WALL_OFFSET_MS + mNow.get();
        Plays.sWriter = (startTs, play) -> {
            mStarts.add(startTs);
            mPlays.add(play);
        };
    }
}
