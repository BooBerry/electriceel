package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import com.google.android.exoplayer2.C;
import com.liskovsoft.youtubeapi.videoinfo.V2.WarmUps;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static com.liskovsoft.smartyoutubetv2.common.diagnostics.VideoStartFixture.T0;
import static com.liskovsoft.smartyoutubetv2.common.diagnostics.VideoStartFixture.VIDEO_ID;
import static com.liskovsoft.smartyoutubetv2.common.diagnostics.VideoStartFixture.openStage;
import static com.liskovsoft.smartyoutubetv2.common.diagnostics.VideoStartFixture.stage;
import static com.liskovsoft.smartyoutubetv2.common.diagnostics.VideoStartFixture.stages;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class VideoStartsTest {
    private VideoStartFixture mFixture;

    @Before
    public void setUp() {
        mFixture = new VideoStartFixture();
        // Of a test before: its renderers' readiness (see RendererWaits#describeReadyOrder) and its process's start (see
        // VideoStarts#addAppStartParts) aren't this one's
        RendererWaits.onPrepare();
        BackgroundWork.resetForTesting();
    }

    @After
    public void tearDown() {
        VideoStarts.resetForTesting();
        BackgroundWork.resetForTesting();
    }

    /**
     * The engine the player was prepared with: a start's network time is that engine's
     */
    @Test
    public void aStartHasTheEngineItWasPreparedWith() throws Exception {
        VideoStart start = mFixture.slowStart();

        assertEquals("okhttp", start.engine);
        assertEquals("okhttp", start.toJson().getString("engine"));
    }

    /**
     * 6EZTNXBF: a start whose requests went over Cronet said okhttp_no_ipv6, what the settings and the IPv6 test gave when the player
     * was prepared. Told the engine its source was built with, that's the one it has.
     */
    @Test
    public void aStartHasTheEngineItsSourceWasBuiltWith() {
        mFixture.at(0);
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(500);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.onPrepare("cronet");
        mFixture.at(900);
        VideoStarts.onFirstFrame();
        VideoStarts.onPlaying(true);

        assertEquals("cronet", last().engine);
    }

    /**
     * 6EZTNXBF: the first frame at 1226 ms, playing at 2882 ms with 30.8 s buffered, and no row between the two. What the player
     * went on loading, and the renderer that couldn't play from its first frame on, are rows of the buffering.
     */
    @Test
    public void aStartThatPlaysLongAfterItsFirstFrameSaysWhatItWaitedFor() {
        VideoStarts.sRendererWaits = (fromMs, toMs) -> Collections.singletonList(
                new VideoStart.Stage(VideoStarts.STAGE_AUDIO_NOT_READY, null, 1, fromMs, toMs - 2));
        mFixture.at(0);
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(250);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.onPrepare();
        VideoStarts.onLoad(false, false, true, T0 + 400, T0 + 560, 160_000);
        VideoStarts.onLoad(false, true, false, T0 + 590, T0 + 1_350, 2_900_000);
        mFixture.at(1_226);
        VideoStarts.onFirstFrame();
        // After the first of each track: the audio's twice, the video's once
        VideoStarts.onLoad(false, false, true, T0 + 1_030, T0 + 1_900, 160_000);
        VideoStarts.onLoad(false, false, true, T0 + 1_900, T0 + 2_400, 320_000);
        VideoStarts.onLoad(false, true, false, T0 + 1_360, T0 + 2_000, 3_000_000);
        mFixture.at(2_882);
        VideoStarts.onPlaying(true);

        VideoStart start = last();

        assertEquals(2_882, start.totalMs);
        assertStage(find(start, VideoStarts.STAGE_AUDIO_NOT_READY), VideoStarts.STAGE_AUDIO_NOT_READY, null, 1, 1_226, 2_880);
        assertStage(find(start, VideoStarts.STAGE_MORE_AUDIO_CHUNKS), VideoStarts.STAGE_MORE_AUDIO_CHUNKS, "2, 480 KB", 1, 1_030, 2_400);
        assertStage(find(start, VideoStarts.STAGE_MORE_VIDEO_CHUNKS), VideoStarts.STAGE_MORE_VIDEO_CHUNKS, "1, 3.0 MB", 1, 1_360, 2_000);
        assertEquals(VideoStart.Category.WAIT, find(start, VideoStarts.STAGE_AUDIO_NOT_READY).getCategory());
        assertEquals(VideoStart.Category.BUFFER, find(start, VideoStarts.STAGE_MORE_AUDIO_CHUNKS).getCategory());
        // The first of each is its own row, as before
        assertStage(find(start, VideoStarts.STAGE_FIRST_AUDIO_CHUNK), VideoStarts.STAGE_FIRST_AUDIO_CHUNK, "160 KB", 1, 400, 560);
    }

    /**
     * 1K88X8R9 #1: a live seek's audio began 4.9 s past its target and the picture stood 4.6 s. Each track's first segment says where in
     * the media it begins, the one still loading too; not known, nothing is said. Not SABR's: its times are guesses when asked for.
     */
    @Test
    public void eachFirstSegmentSaysWhereInTheMediaItBegins() {
        mFixture.at(0);
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(250);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.onProtocol(PlayerFailure.PROTOCOL_DASH);
        VideoStarts.onPrepare();
        VideoStarts.onLoadStarted(false, false, true, T0 + 400, 32_825_000);
        VideoStarts.onLoad(false, false, true, T0 + 400, T0 + 560, 82_000, 32_825_000);
        VideoStarts.onLoadStarted(false, true, false, T0 + 590, 32_820_000);
        mFixture.at(2_500);
        VideoStarts.abandon(VideoStart.OUTCOME_LEFT);

        VideoStart start = last();

        assertStage(find(start, VideoStarts.STAGE_FIRST_AUDIO_CHUNK), VideoStarts.STAGE_FIRST_AUDIO_CHUNK, "82 KB, from 9:07:05.0", 1, 400,
                560);
        assertStage(find(start, VideoStarts.STAGE_FIRST_VIDEO_CHUNK), VideoStarts.STAGE_FIRST_VIDEO_CHUNK,
                "still loading, from 9:07:00.0", 1, 590, 2_500);
    }

    /**
     * A SABR start: its chunks' times are guesses (a video's first is 0:00 whatever the position), left out; the segment's start its media
     * header said is told
     */
    @Test
    public void aSabrFirstSegmentSaysWhereItsMediaHeaderSaidItBegins() {
        mFixture.at(0);
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(250);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.onProtocol(PlayerFailure.PROTOCOL_SABR);
        VideoStarts.onPrepare();
        VideoStarts.onLoadStarted(false, false, true, T0 + 400, 0);
        VideoStarts.onLoad(false, false, true, T0 + 400, T0 + 560, 160_000, 0, false);
        VideoStarts.onLoadStarted(false, true, false, T0 + 590, 0);
        VideoStarts.onLoad(false, true, false, T0 + 590, T0 + 900, 2_900_000, 650_000, true);
        mFixture.at(2_500);
        VideoStarts.abandon(VideoStart.OUTCOME_LEFT);

        VideoStart start = last();

        assertStage(find(start, VideoStarts.STAGE_FIRST_AUDIO_CHUNK), VideoStarts.STAGE_FIRST_AUDIO_CHUNK, "160 KB", 1, 400, 560);
        assertStage(find(start, VideoStarts.STAGE_FIRST_VIDEO_CHUNK), VideoStarts.STAGE_FIRST_VIDEO_CHUNK, "2.9 MB, from 10:50.0", 1, 590,
                900);
    }

    /**
     * Played at its first frame, there was no wait to tell of: no rows for one, whatever it loaded by then
     */
    @Test
    public void aStartThatPlaysAtItsFirstFrameHasNoRowsForAWait() {
        VideoStarts.sRendererWaits = (fromMs, toMs) -> Collections.singletonList(
                new VideoStart.Stage(VideoStarts.STAGE_AUDIO_NOT_READY, null, 1, fromMs, toMs));
        mFixture.at(0);
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(250);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.onPrepare();
        VideoStarts.onLoad(false, true, false, T0 + 300, T0 + 700, 2_900_000);
        VideoStarts.onLoad(false, true, false, T0 + 700, T0 + 900, 2_900_000);
        mFixture.at(1_000);
        VideoStarts.onFirstFrame();
        mFixture.at(1_000 + VideoStarts.AFTER_FRAME_MIN_MS - 1);
        VideoStarts.onPlaying(true);

        VideoStart start = last();

        assertNull(find(start, VideoStarts.STAGE_AUDIO_NOT_READY));
        assertNull(find(start, VideoStarts.STAGE_MORE_VIDEO_CHUNKS));
    }

    /**
     * AWHPECZK NWQCGxvVVeo: open took 1374 ms on the first start after a launch, with nothing to say where the main thread went. Its
     * steps are its stages: the controllers' handling of the formats, the build of the media source, the source change, and in it each
     * controller that takes long.
     */
    @Test
    public void theOpenStagesStepsAreItsStages() {
        mFixture.at(0);
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(160);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.timeOpenStep(VideoStarts.STAGE_CENSORED_WORDS, null, () -> mFixture.at(200));
        VideoStarts.timeOpenStep(VideoStarts.STAGE_END_SCREEN, null, () -> mFixture.at(210));
        assertEquals("source", VideoStarts.timeOpenValue(VideoStarts.STAGE_MEDIA_SOURCE, null, () -> {
            mFixture.at(600);
            return "source";
        }));
        VideoStarts.timeOpenStep(VideoStarts.STAGE_SOURCE_CHANGED, null, () -> {
            VideoStarts.timeOpenStep(VideoStarts.STAGE_CONTROLLER, "SuggestionsController", () -> mFixture.at(900));
            VideoStarts.timeOpenStep(VideoStarts.STAGE_CONTROLLER, "QuickController", () -> mFixture.at(901));
        });
        VideoStarts.onPrepare();
        mFixture.at(1_000);
        VideoStarts.onLoad(false, true, false, T0 + 930, T0 + 1_000, 1_000_000);
        mFixture.at(1_100);
        VideoStarts.onFirstFrame(new VideoStarts.FirstFrame(0, null, -1, 0, -1));
        VideoStarts.onPlaying(true);

        VideoStart start = last();

        assertStage(find(start, VideoStarts.STAGE_OPEN), VideoStarts.STAGE_OPEN, null, 0, 160, 901);
        assertStage(find(start, VideoStarts.STAGE_CENSORED_WORDS), VideoStarts.STAGE_CENSORED_WORDS, null, 1, 160, 200);
        assertStage(find(start, VideoStarts.STAGE_END_SCREEN), VideoStarts.STAGE_END_SCREEN, null, 1, 200, 210);
        assertStage(find(start, VideoStarts.STAGE_MEDIA_SOURCE), VideoStarts.STAGE_MEDIA_SOURCE, null, 1, 210, 600);
        assertStage(find(start, VideoStarts.STAGE_SOURCE_CHANGED), VideoStarts.STAGE_SOURCE_CHANGED, null, 1, 600, 901);
        assertStage(find(start, VideoStarts.STAGE_CONTROLLER), VideoStarts.STAGE_CONTROLLER, "SuggestionsController", 2, 600, 900);
        assertEquals(VideoStart.Category.APP, find(start, VideoStarts.STAGE_MEDIA_SOURCE).getCategory());
        assertEquals(VideoStart.Category.APP, find(start, VideoStarts.STAGE_CONTROLLER).getCategory());

        int controllers = 0;

        for (VideoStart.Stage stage : start.stages) {
            controllers += VideoStarts.STAGE_CONTROLLER.equals(stage.name) ? 1 : 0;
        }

        assertEquals("a controller's 1 ms isn't a stage", 1, controllers);
    }

    /**
     * Outside a start's open stage (e.g. a quality switch rebuilds the source): run, not timed
     */
    @Test
    public void aStepOutsideTheOpenStageIsJustRun() {
        boolean[] ran = {false};

        VideoStarts.timeOpenStep(VideoStarts.STAGE_SOURCE_CHANGED, null, () -> ran[0] = true);

        assertTrue(ran[0]);
    }

    /**
     * A resume 41 s in: 1.7 s on a Shield went by with no row, the frames from the keyframe before decoded first. Where it started,
     * with what, and that time are the start's.
     */
    @Test
    public void aResumeTimesTheFramesDecodedToItsPosition() throws Exception {
        mFixture.at(0);
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(160);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.onPrepare();
        mFixture.at(1_000);
        VideoStarts.onLoad(false, true, false, T0 + 330, T0 + 1_000, 23_300_000);
        mFixture.at(2_740);
        VideoStarts.onFirstFrame(new VideoStarts.FirstFrame(41_200, "3840x2160 vp09 60fps", 25_000, 297, T0 + 1_020));
        VideoStarts.onPlaying(true);

        VideoStart start = last();

        assertStage(find(start, VideoStarts.STAGE_TO_POSITION), VideoStarts.STAGE_TO_POSITION, "297 frames", 1, 1_020, 2_740);
        assertEquals(VideoStart.Category.DECODER, find(start, VideoStarts.STAGE_TO_POSITION).getCategory());
        assertEquals(41_200, start.positionMs);
        assertEquals("open, first of run, TV, from 0:41", start.describe());

        JSONObject json = start.toJson();

        assertEquals(41_200, json.getLong("positionMs"));
        assertEquals("3840x2160 vp09 60fps", json.getString("video"));
        assertEquals(25_000, json.getInt("videoBitrateKbps"));
    }

    /**
     * WFPW879H, OM9zgC2_J8I: opened at its end (38:49), back to 0:00 six seconds later, then skipped to 0:30. Its first frame came at
     * 0:30: the seeks say what it waited for, not a 10.7 s first chunk.
     */
    @Test
    public void seeksWhileItStartsAreMomentsOfItsBuffering() {
        mFixture.at(0);
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(750);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.onPrepare();
        mFixture.at(800);
        VideoStarts.onSeek(2_329_000);
        mFixture.at(7_900);
        VideoStarts.onSeek(0);
        mFixture.at(8_400);
        VideoStarts.onSeek(10_000);
        mFixture.at(8_600);
        VideoStarts.onSeek(20_000);
        mFixture.at(8_800);
        VideoStarts.onSeek(30_000);
        mFixture.at(11_600);
        VideoStarts.onFirstFrame(new VideoStarts.FirstFrame(30_000, null, -1, 0, -1));
        VideoStarts.onPlaying(true);
        // Played: no longer the start's
        VideoStarts.onSeek(40_000);

        List<VideoStart.Stage> seeks = new ArrayList<>();

        for (VideoStart.Stage stage : last().stages) {
            if (VideoStarts.STAGE_SEEK.equals(stage.name)) {
                seeks.add(stage);
            }
        }

        assertEquals(5, seeks.size());
        assertStage(seeks.get(0), VideoStarts.STAGE_SEEK, "to 38:49", 1, 800, 800);
        assertStage(seeks.get(1), VideoStarts.STAGE_SEEK, "to 0:00", 1, 7_900, 7_900);
        assertStage(seeks.get(4), VideoStarts.STAGE_SEEK, "to 0:30", 1, 8_800, 8_800);
        assertEquals(VideoStart.Category.MARK, seeks.get(0).getCategory());
    }

    /**
     * KR3PR5X5 #1: sent to 22:18, it played from 22:10.4, its audio from before the position. Its start says so.
     */
    @Test
    public void aStartThatPlaysFromElsewhereThanItsSeekSaysSo() {
        mFixture.at(0);
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(280);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.onPrepare();
        mFixture.at(296);
        VideoStarts.onSeek(1_338_000);
        mFixture.at(825);
        VideoStarts.onFirstFrame(new VideoStarts.FirstFrame(1_337_500, null, -1, 0, -1));
        mFixture.at(2_323);
        VideoStarts.onPlaying(true, 1_330_400);

        VideoStart.Stage moved = last().stages.stream()
                .filter(stage -> VideoStarts.STAGE_POSITION_MOVED.equals(stage.name)).findFirst().orElse(null);

        assertStage(moved, VideoStarts.STAGE_POSITION_MOVED, "played from 22:10.4, 7.6 s before the seek's 22:18.0", 1, 2_323, 2_323);
        assertEquals(VideoStart.Category.MARK, moved.getCategory());
    }

    /**
     * Played where its seek sent it, or near: no row
     */
    @Test
    public void aStartThatPlaysWhereItsSeekSentItHasNoMovedRow() {
        mFixture.at(0);
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(280);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.onPrepare();
        mFixture.at(296);
        VideoStarts.onSeek(1_338_000);
        mFixture.at(825);
        VideoStarts.onFirstFrame(new VideoStarts.FirstFrame(1_337_500, null, -1, 0, -1));
        VideoStarts.onPlaying(true, 1_337_600);

        assertEquals(0, last().stages.stream().filter(stage -> VideoStarts.STAGE_POSITION_MOVED.equals(stage.name)).count());
    }

    /**
     * A user scrubbing while it starts: the first seeks only
     */
    @Test
    public void aStartsSeeksAreCapped() {
        mFixture.at(0);
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(160);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.onPrepare();

        for (int i = 0; i < VideoStarts.MAX_SEEKS + 5; i++) {
            mFixture.at(200 + i * 10);
            VideoStarts.onSeek(i * 10_000L);
        }

        mFixture.at(900);
        VideoStarts.onFirstFrame(new VideoStarts.FirstFrame(0, null, -1, 0, -1));
        VideoStarts.onPlaying(true);

        assertEquals(VideoStarts.MAX_SEEKS, last().stages.stream().filter(stage -> VideoStarts.STAGE_SEEK.equals(stage.name)).count());
    }

    /**
     * From its start: nothing skipped, no row; what it started with still said
     */
    @Test
    public void aStartFromTheBeginningSkipsNothing() throws Exception {
        mFixture.at(0);
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(160);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.onPrepare();
        mFixture.at(900);
        VideoStarts.onFirstFrame(new VideoStarts.FirstFrame(0, "1920x1080 vp09 30fps", -1, 0, -1));
        VideoStarts.onPlaying(true);

        VideoStart start = last();
        JSONObject json = start.toJson();

        assertTrue(start.stages.stream().noneMatch(stage -> VideoStarts.STAGE_TO_POSITION.equals(stage.name)));
        assertEquals("open, first of run, TV", start.describe());
        assertEquals(0, json.getLong("positionMs"));
        assertFalse(json.has("videoBitrateKbps"));
    }

    /**
     * The renderer counts since its position was set: skips told from before the source was prepared are another source's
     */
    @Test
    public void skipsOfTheSourceBeforeAreNotTheStarts() {
        mFixture.at(0);
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(160);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.onPrepare();
        mFixture.at(900);
        VideoStarts.onFirstFrame(new VideoStarts.FirstFrame(5_000, null, -1, 40, T0 + 100));
        VideoStarts.onPlaying(true);

        assertTrue(last().stages.stream().noneMatch(stage -> VideoStarts.STAGE_TO_POSITION.equals(stage.name)));
    }

    /**
     * No frame (e.g. the sound in the background): where it started isn't known
     */
    @Test
    public void aStartWithNoFrameHasNoPosition() throws Exception {
        mFixture.at(0);
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(160);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.onPrepare();
        mFixture.at(900);
        VideoStarts.onPlaying(false);

        JSONObject json = last().toJson();

        assertFalse(json.has("positionMs"));
        assertFalse(json.has("video"));
    }

    /**
     * Unknown (e.g. Cronet couldn't be checked): left out
     */
    @Test
    public void aStartWithoutAnEngineHasNone() {
        VideoStarts.sEngine = () -> null;

        assertFalse(mFixture.slowStart().toJson().has("engine"));
    }

    /**
     * The audio's first segments came, the video's init never did: that request hangs. Told after the start was given up too.
     */
    @Test
    public void oneTrackLoadedAndTheOtherNotIsStuck() {
        VideoStarts.onPrepare();
        VideoStarts.onLoadStarted(true, true, false, T0);
        VideoStarts.onLoadStarted(true, false, true, T0);
        VideoStarts.onLoad(true, false, true, T0, T0 + 300, 2_000);
        assertFalse(VideoStarts.isOneTrackStuck());

        VideoStarts.onLoadStarted(false, false, true, T0 + 300);
        VideoStarts.onLoad(false, false, true, T0 + 300, T0 + 500, 145_000);
        // The video's init asked MIN_STUCK_LOAD_MS ago: it hangs, not just asked
        mFixture.at(VideoStarts.MIN_STUCK_LOAD_MS);
        assertTrue(VideoStarts.isOneTrackStuck());

        // Prepared again (e.g. reloaded): nothing loading
        mFixture.at(VideoStarts.MIN_STUCK_LOAD_MS + 1_000);
        VideoStarts.onPrepare();
        assertFalse(VideoStarts.isOneTrackStuck());
    }

    /**
     * The video's first segment came, the audio's is still loading: stuck the other way round
     */
    @Test
    public void theAudioStuckIsStuckToo() {
        VideoStarts.onPrepare();
        VideoStarts.onLoadStarted(true, true, false, T0);
        VideoStarts.onLoad(true, true, false, T0, T0 + 300, 2_000);
        VideoStarts.onLoadStarted(false, true, false, T0 + 300);
        VideoStarts.onLoad(false, true, false, T0 + 300, T0 + 500, 900_000);
        VideoStarts.onLoadStarted(true, false, true, T0);
        mFixture.at(VideoStarts.MIN_STUCK_LOAD_MS);

        assertTrue(VideoStarts.isOneTrackStuck());
    }

    /**
     * V6Q9HA5D #3: the video's first chunk came, the audio's init ended in 37 ms with no init segment in it (under 500 bytes of the
     * answer's other parts: the server asked it to wait): asked again, it hasn't loaded
     */
    @Test
    public void anInitThatLoadedNothingIsntLoaded() {
        VideoStarts.onPrepare();
        VideoStarts.onLoadStarted(true, true, false, T0);
        VideoStarts.onLoad(true, true, false, T0, T0 + 100, 2_000);
        VideoStarts.onLoadStarted(false, true, false, T0 + 100);
        VideoStarts.onLoad(false, true, false, T0 + 100, T0 + 400, 2_200_000);
        VideoStarts.onLoadStarted(true, false, true, T0);
        VideoStarts.onLoad(true, false, true, T0, T0 + 37, 185);
        VideoStarts.onLoadStarted(true, false, true, T0 + 37);
        // Of its first ask (T0): asked again, it keeps that time
        mFixture.at(VideoStarts.MIN_STUCK_LOAD_MS);

        assertTrue(VideoStarts.isOneTrackStuck());
    }

    /**
     * No audio track loaded at all (e.g. a muxed URL list's): nothing waits on it
     */
    @Test
    public void aTrackNeverLoadedIsntStuck() {
        VideoStarts.onPrepare();
        VideoStarts.onLoadStarted(true, true, false, T0);
        VideoStarts.onLoad(true, true, false, T0, T0 + 300, 2_000);
        VideoStarts.onLoadStarted(false, true, false, T0 + 300);
        VideoStarts.onLoad(false, true, false, T0 + 300, T0 + 500, 900_000);

        assertFalse(VideoStarts.isOneTrackStuck());
    }

    /**
     * A load of the source before, told after the player was prepared again: not this source's
     */
    @Test
    public void aLoadOfTheSourceBeforeIsntStuck() {
        mFixture.at(1_000);
        VideoStarts.onPrepare();
        VideoStarts.onLoadStarted(true, true, false, T0 + 500);
        VideoStarts.onLoadStarted(true, false, true, T0 + 1_000);
        VideoStarts.onLoad(true, false, true, T0 + 1_000, T0 + 1_300, 2_000);
        VideoStarts.onLoadStarted(false, false, true, T0 + 1_300);
        VideoStarts.onLoad(false, false, true, T0 + 1_300, T0 + 1_500, 145_000);

        assertFalse(VideoStarts.isOneTrackStuck());
    }

    @Test
    public void theProcessAgeIsSinceItStarted() {
        mFixture.at(5_000);
        assertEquals(T0 + 5_000 - 4_000, VideoStarts.getSinceProcessStartMs());

        VideoStarts.sProcessStart = () -> 0;
        assertEquals(-1, VideoStarts.getSinceProcessStartMs());
    }

    /**
     * Its first seconds go to the start that played, once: the start itself ends at the first frame
     */
    @Test
    public void theFramesOfTheFirstSecondsGoToTheStart() {
        List<JSONObject> frames = new ArrayList<>();
        List<Long> times = new ArrayList<>();
        VideoStarts.sFramesRecorder = (ts, result) -> {
            times.add(ts);
            frames.add(result);
        };
        VideoStart start = mFixture.slowStart();
        PlaybackHealth.StartFrames measured = new PlaybackHealth.StartFrames(VIDEO_ID, 10_000, 40, 120, 1, 4_500);

        VideoStarts.onFrames(new PlaybackHealth.StartFrames("another", 10_000, 40, 120, 1, 4_500));
        assertTrue(frames.isEmpty());

        VideoStarts.onFrames(measured);
        VideoStarts.onFrames(measured);

        assertEquals(1, frames.size());
        assertEquals(Long.valueOf(start.ts), times.get(0));
        assertEquals(40, frames.get(0).optInt("rendered"));
        assertEquals(120, frames.get(0).optInt("dropped"));
        assertEquals(1, frames.get(0).optInt("droppedToKeyframes"));
        assertEquals(4_500, frames.get(0).optInt("longestFrozenMs"));
        assertEquals(10_000, frames.get(0).optInt("playedMs"));
        // The player had no audio clock to tell of
        assertFalse(frames.get(0).has("audioHoldReleases"));
    }

    /**
     * Whether the picture waited on an audio timestamp that didn't advance: told even when too little was dropped for a failure
     */
    @Test
    public void theFramesSayWhatTheAudioClockDid() {
        List<JSONObject> frames = new ArrayList<>();
        VideoStarts.sFramesRecorder = (ts, result) -> frames.add(result);
        mFixture.slowStart();

        VideoStarts.onFrames(new PlaybackHealth.StartFrames(VIDEO_ID, 10_000, 250, 9, 0, 0,
                new PlaybackHealth.StartAudioClock(2, 0, 1, 1, 480, 0)));

        JSONObject result = frames.get(0);
        assertEquals(2, result.optInt("audioTimestampState"));
        assertEquals(0, result.optInt("audioFramesMismatches"));
        assertEquals(1, result.optInt("audioClockMismatches"));
        assertEquals(1, result.optInt("audioHoldReleases"));
        assertEquals(480, result.optInt("audioLongestHoldMs"));
    }

    /**
     * The next video played before the one before was measured (it's measured when its format ends): each goes to its own start
     */
    @Test
    public void framesOfAStartLeftEarlyGoToItEvenAfterTheNextOnePlayed() {
        List<Long> times = new ArrayList<>();
        List<JSONObject> frames = new ArrayList<>();
        VideoStarts.sFramesRecorder = (ts, result) -> {
            times.add(ts);
            frames.add(result);
        };
        VideoStart first = mFixture.slowStart();
        mFixture.at(30_000);
        VideoStarts.start("next", VideoStart.TRIGGER_NEXT);
        VideoStarts.onFetch("next");
        VideoStarts.onFormats("next", "TV");
        VideoStarts.onPrepare();
        VideoStarts.onPlaying(false);

        VideoStarts.onFrames(new PlaybackHealth.StartFrames(VIDEO_ID, 4_000, 90, 0, 0, 0));
        VideoStarts.onFrames(new PlaybackHealth.StartFrames("next", 10_000, 240, 0, 0, 0));

        assertEquals(2, frames.size());
        assertEquals(Long.valueOf(first.ts), times.get(0));
        assertEquals(4_000, frames.get(0).optInt("playedMs"));
        assertEquals(240, frames.get(1).optInt("rendered"));
    }

    /**
     * A new connection shows in the buffering: a slow segment without one is the server's answer
     */
    @Test
    public void connectionsAreInTheBuffering() {
        VideoStarts.sConnections = (fromMs, toMs) -> Collections.singletonList(
                new VideoStart.Stage(VideoStarts.STAGE_CONNECT, null, 1, fromMs, fromMs + 40));
        VideoStart start = mFixture.slowStart();
        boolean isFound = false;

        for (VideoStart.Stage stage : start.stages) {
            isFound |= VideoStarts.STAGE_CONNECT.equals(stage.name) && stage.depth == 1 && stage.getDurationMs() == 40;
        }

        assertTrue(isFound);
    }

    /**
     * The waits for the server's answers and the backoffs it asked for are in the buffering, with the connections
     */
    @Test
    public void responsesAndBackoffsAreInTheBuffering() {
        VideoStarts.sConnections = (fromMs, toMs) -> Collections.singletonList(
                new VideoStart.Stage(VideoStarts.STAGE_RESPONSE, null, 1, fromMs, fromMs + 3_500));
        VideoStarts.sBackoffs = (fromMs, toMs) -> Collections.singletonList(
                new VideoStart.Stage(VideoStarts.STAGE_SERVER_BACKOFF, "3000 ms asked", 1, fromMs + 10, fromMs + 3_010));
        VideoStart start = mFixture.slowStart();
        boolean isResponseFound = false;
        boolean isBackoffFound = false;

        for (VideoStart.Stage stage : start.stages) {
            isResponseFound |= VideoStarts.STAGE_RESPONSE.equals(stage.name) && stage.depth == 1 && stage.getDurationMs() == 3_500;
            isBackoffFound |= VideoStarts.STAGE_SERVER_BACKOFF.equals(stage.name) && "3000 ms asked".equals(stage.detail)
                    && stage.getCategory() == VideoStart.Category.WAIT;
        }

        assertTrue(isResponseFound);
        assertTrue(isBackoffFound);
    }

    /**
     * A live stream's wait for its next segment at its head is in the buffering: a live start resumed at the head had 1.25 s with no row
     * between its first frame and its play (AFQQ49Z4 RJFwMQBXPUQ)
     */
    @Test
    public void liveHeadWaitsAreInTheBuffering() {
        VideoStarts.sLiveHeadWaits = (fromMs, toMs) -> Collections.singletonList(
                new VideoStart.Stage(VideoStarts.STAGE_LIVE_HEAD, "video, next asked in 1250 ms", 1, fromMs + 10, fromMs + 1_260));
        VideoStart start = mFixture.slowStart();
        boolean isFound = false;

        for (VideoStart.Stage stage : start.stages) {
            isFound |= VideoStarts.STAGE_LIVE_HEAD.equals(stage.name) && "video, next asked in 1250 ms".equals(stage.detail)
                    && stage.depth == 1 && stage.getDurationMs() == 1_250 && stage.getCategory() == VideoStart.Category.WAIT;
        }

        assertTrue(isFound);
    }

    /**
     * A load that failed is in the buffering: the player's wait before it tried again had no row (S4PGCB6X: 4.4 s with none)
     */
    @Test
    public void loadErrorsAreInTheBuffering() {
        VideoStarts.sLoadErrors = (fromMs, toMs) -> Collections.singletonList(
                new VideoStart.Stage(VideoStarts.STAGE_LOAD_ERROR, "video chunk, timed out", 1, fromMs + 10, fromMs + 4_010));
        VideoStart start = mFixture.slowStart();
        boolean isFound = false;

        for (VideoStart.Stage stage : start.stages) {
            isFound |= VideoStarts.STAGE_LOAD_ERROR.equals(stage.name) && "video chunk, timed out".equals(stage.detail)
                    && stage.depth == 1 && stage.getDurationMs() == 4_000 && stage.getCategory() == VideoStart.Category.NETWORK;
        }

        assertTrue(isFound);
    }

    /**
     * S4PGCB6X #1: a reload 11.5 h after a pause got formats in 13 ms, with no row to say where from. Made before the fetch began,
     * they say how long before.
     */
    @Test
    public void formatsMadeBeforeTheFetchSayHowOld() {
        mFixture.at(0);
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(13);
        VideoStarts.onFormats(VIDEO_ID, "TV", VideoStarts.sWallClock.now() - (11 * 60 + 36) * 60_000L);
        finish();

        VideoStart.Stage reused = find(last(), VideoStarts.STAGE_REUSED);

        assertStage(reused, VideoStarts.STAGE_REUSED, "made 11h36m ago", 1, 13, 13);
        assertEquals(VideoStart.Category.MARK, reused.getCategory());
    }

    /**
     * Made by the fetch: no row
     */
    @Test
    public void formatsTheFetchMadeArentReused() {
        mFixture.at(0);
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(700);
        VideoStarts.onFormats(VIDEO_ID, "TV", VideoStarts.sWallClock.now() - 50);
        finish();

        assertNull(find(last(), VideoStarts.STAGE_REUSED));
    }

    @Test
    public void anAgeIsShort() {
        assertEquals("35s", VideoStarts.formatAge(35_400));
        assertEquals("4m05s", VideoStarts.formatAge(245_000));
        assertEquals("11h36m", VideoStarts.formatAge(41_790_000));
    }

    /**
     * The start goes on to its first frame and plays
     */
    private void finish() {
        VideoStarts.onPrepare();
        mFixture.at(1_000);
        VideoStarts.onLoad(false, true, false, T0 + 930, T0 + 1_000, 1_000_000);
        mFixture.at(1_100);
        VideoStarts.onFirstFrame(new VideoStarts.FirstFrame(0, null, -1, 0, -1));
        VideoStarts.onPlaying(true);
    }

    /**
     * What the server made of the poToken is a moment of the buffering, of the start's video
     */
    @Test
    public void theProtectionStatusIsAMomentOfTheBuffering() {
        String[] videoIds = new String[1];
        VideoStarts.sProtection = (videoId, fromMs, toMs) -> {
            videoIds[0] = videoId;
            return Collections.singletonList(new VideoStart.Stage(VideoStarts.STAGE_PROTECTION, "PENDING", 1, fromMs + 400, fromMs + 400));
        };
        VideoStart start = mFixture.slowStart();
        boolean isFound = false;

        for (VideoStart.Stage stage : start.stages) {
            isFound |= VideoStarts.STAGE_PROTECTION.equals(stage.name) && "PENDING".equals(stage.detail) && stage.depth == 1
                    && stage.startMs == 1859 + 400 && stage.getDurationMs() == 0 && stage.getCategory() == VideoStart.Category.MARK;
        }

        assertTrue(isFound);
        assertEquals(VIDEO_ID, videoIds[0]);
    }

    /**
     * A poToken taken at once is kept: how it was got (e.g. none, kept by a run before) is what it tells. Other stages that short
     * aren't.
     */
    @Test
    public void aPoTokenTakenAtOnceIsKept() {
        mFixture.at(0);
        VideoStarts.start("video", VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch("video");
        mFixture.fetchStages = stages(
                stage("fetch", null, 0, 1, 500),
                stage("TV attempt", "ok", 1, 1, 400),
                stage("poToken", "TV, none: no WebView", 2, 2, 2),
                stage("player JS", null, 2, 2, 2),
                stage("request", null, 2, 2, 400));
        mFixture.at(500);
        VideoStarts.onFormats("video", "TV");
        VideoStarts.onPrepare();
        VideoStarts.onPlaying(false);

        List<String> names = new ArrayList<>();

        for (VideoStart.Stage stage : last().stages) {
            names.add(stage.name);

            if ("poToken".equals(stage.name)) {
                assertEquals("TV, none: no WebView", stage.detail);
                assertEquals(0, stage.getDurationMs());
            }
        }

        assertTrue(names.toString(), names.contains("poToken"));
        assertFalse(names.toString(), names.contains("player JS"));
    }

    /**
     * The formats were fetched while the player started: both rows from the click, the fetch's stages in it
     */
    @Test
    public void aColdOpenTimesThePlayerAndTheFetchSideBySide() {
        VideoStart start = mFixture.slowStart();

        assertEquals(3420, start.totalMs);
        assertEquals(VIDEO_ID, start.videoId);
        assertEquals(VideoStart.TRIGGER_OPEN, start.trigger);
        assertTrue(start.isFirstOfRun);
        assertEquals("TV", start.client);
        assertEquals("sabr", start.protocol);
        assertFalse(start.isCached);
        assertEquals(1_792_100_000_000L + T0, start.ts);
        assertEquals(T0 - 4_000, start.sinceProcessStartMs);

        List<VideoStart.Stage> stages = start.stages;
        int i = 0;
        assertStage(stages.get(i++), "player screen", null, 0, 0, 52);
        assertStage(stages.get(i++), "formats", null, 0, 4, 1844);
        assertStage(stages.get(i++), "queue", null, 1, 4, 9);
        assertStage(stages.get(i++), "lock wait", "warm-up", 1, 9, 219);
        assertStage(stages.get(i++), "sign-in", null, 1, 219, 281);
        assertStage(stages.get(i++), "TV attempt", "ok", 1, 281, 1211);
        assertStage(stages.get(i++), "poToken", "TV", 2, 283, 893);
        // The player JS took no time: not shown
        assertStage(stages.get(i++), "request", null, 2, 951, 1211);
        assertStage(stages.get(i++), "subtitles", "WEB_DUMMY", 1, 1213, 1513);
        assertStage(stages.get(i++), "decipher", null, 1, 1515, 1585);
        assertStage(stages.get(i++), "to the player", null, 1, 1590, 1844);
        assertStage(stages.get(i++), "open", null, 0, 1844, 1859);
        assertStage(stages.get(i++), "buffering", null, 0, 1859, 3420);
        assertStage(stages.get(i++), "first video chunk", "2.1 MB", 1, 1870, 2700);
        assertStage(stages.get(i++), "video decoder", "OMX.Nvidia.vp9.decode", 1, 2731, 2771);
        assertStage(stages.get(i++), "display mode switch", null, 1, 2790, 3410);
        assertStage(stages.get(i++), "first frame", null, 0, 3105, 3105);
        assertEquals(i, stages.size());

        // Shown, and recorded once
        assertEquals(1, mFixture.recorded.size());
        assertEquals(1, mFixture.shown.size());
        assertEquals(1, mFixture.starts);
    }

    @Test
    public void nextInThePlayerHasNoPlayerScreen() {
        mFixture.slowStart();

        mFixture.at(10_000);
        VideoStarts.start("next", VideoStart.TRIGGER_NEXT);
        VideoStarts.onFetch("next");
        mFixture.at(10_600);
        VideoStarts.onFormats("next", "TV");
        VideoStarts.onPrepare();
        VideoStarts.onProtocol("dash");
        mFixture.at(12_000);
        VideoStarts.onFirstFrame();
        mFixture.at(12_100);
        VideoStarts.onPlaying(true);

        VideoStart start = last();
        assertEquals("next", start.videoId);
        assertEquals(VideoStart.TRIGGER_NEXT, start.trigger);
        assertFalse(start.isFirstOfRun);
        assertEquals(2100, start.totalMs);
        assertEquals("formats", start.stages.get(0).name);
        assertEquals(0, start.stages.get(0).startMs);
        assertEquals(600, start.stages.get(0).endMs);
    }

    /**
     * Reloaded before it played (e.g. the server rejected the poToken): the wait is the start's, the fetch again its own row
     */
    @Test
    public void aReloadBeforeItPlayedIsPartOfTheStart() {
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(500);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.onPrepare();
        VideoStarts.onProtocol("sabr");
        mFixture.at(1500);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(1800);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.onPrepare();
        VideoStarts.onProtocol("sabr");
        mFixture.at(2400);
        VideoStarts.onFirstFrame();
        VideoStarts.onPlaying(true);

        VideoStart start = last();
        assertEquals(2400, start.totalMs);
        assertStage(start.stages.get(0), "formats", null, 0, 0, 500);
        assertStage(start.stages.get(1), "open", null, 0, 500, 500);
        assertStage(start.stages.get(2), "buffering", "replaced", 0, 500, 1800);
        assertStage(start.stages.get(3), "formats", "retry", 0, 1500, 1800);
        assertStage(start.stages.get(4), "open", null, 0, 1800, 1800);
        assertStage(start.stages.get(5), "buffering", null, 0, 1800, 2400);
    }

    @Test
    public void everyStartIsRecorded() {
        play("fast", 300);
        assertEquals(1, mFixture.recorded.size());
        assertEquals(1, mFixture.shown.size());
        assertEquals("fast", last().videoId);
        assertEquals(300, last().totalMs);

        play("slow", 2500);
        assertEquals(2, mFixture.recorded.size());
        assertEquals("slow", last().videoId);
    }

    @Test
    public void aNewStartReplacesTheOneGoingOn() {
        VideoStarts.start("first", VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch("first");
        mFixture.at(1000);
        VideoStarts.start("second", VideoStart.TRIGGER_NEXT);
        // The first's formats, late: not the second's
        VideoStarts.onFormats("first", "TV");
        VideoStarts.onFetch("second");
        mFixture.at(3500);
        VideoStarts.onFormats("second", "TV");
        VideoStarts.onPrepare();
        VideoStarts.onFirstFrame();
        VideoStarts.onPlaying(true);

        assertEquals(1, mFixture.recorded.size());
        assertEquals("second", last().videoId);
        assertEquals(2500, last().totalMs);
        assertEquals(2, mFixture.starts);
    }

    /**
     * Left at once (e.g. next pressed twice): skipped by the user, not stuck
     */
    @Test
    public void aStartLeftAtOnceIsNotRecorded() {
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(VideoStarts.MIN_ABANDONED_MS - 1);
        VideoStarts.abandon(VideoStart.OUTCOME_LEFT);

        assertTrue(mFixture.recorded.isEmpty());
        // Nothing to give up any more
        assertNull(mFixture.giveUp);
    }

    /**
     * 6ABPRYGH: a live stream that hadn't begun, opened from the suggestions, was recorded as unplayable, with no why. It's upcoming,
     * recorded however soon: the protocol none after it doesn't make it unplayable.
     */
    @Test
    public void anUpcomingStartIsRecordedAsSuch() {
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(600);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.onUpcoming(VIDEO_ID);
        VideoStarts.onProtocol(null);

        assertEquals(1, mFixture.recorded.size());
        assertEquals(VideoStart.OUTCOME_UPCOMING, last().outcome);
    }

    /**
     * Found unplayable at once (e.g. a live stream's answer with nothing to play from): the app's outcome, not a skip, so recorded
     */
    @Test
    public void anUnplayableStartIsRecordedHoweverSoon() {
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(600);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.onProtocol(null);

        assertEquals(1, mFixture.recorded.size());
        assertEquals(VideoStart.OUTCOME_UNPLAYABLE, last().outcome);
        assertEquals(600, last().totalMs);
    }

    /**
     * The user gave up on the spinner and left: what it was stuck in is recorded, the stages still going up to then
     */
    @Test
    public void aStartLeftWhileItHangsIsRecordedAsItIs() {
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        mFixture.at(4);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.fetchStagesSoFar = stages(
                openStage("fetch", 0, 9),
                stage("sign-in", null, 1, 9, 300),
                openStage("TV attempt", 1, 300),
                openStage("poToken", 2, 302));
        mFixture.at(4950);
        VideoStarts.onEngineReleased(); // leaving the player releases it first
        mFixture.at(5000);
        VideoStarts.abandon(VideoStart.OUTCOME_LEFT);

        VideoStart start = last();
        assertEquals(VideoStart.OUTCOME_LEFT, start.outcome);
        assertFalse(start.isPlayed());
        assertEquals(5000, start.totalMs);
        assertStage(start.stages.get(0), "formats", "still going", 0, 4, 5000);
        assertStage(start.stages.get(1), "queue", null, 1, 4, 9);
        assertStage(start.stages.get(2), "sign-in", null, 1, 9, 300);
        assertStage(start.stages.get(3), "TV attempt", "still going", 1, 300, 5000);
        assertStage(start.stages.get(4), "poToken", "still going", 2, 302, 5000);
        assertEquals(5, start.stages.size());
        // Shown with the stats, as it ended
        assertEquals(1, mFixture.shown.size());
    }

    /**
     * CQ4YADYT #1: an engine restart took 5.2 s, and nothing told what took it. Its release and the next player's build are told apart.
     */
    @Test
    public void anEngineRestartTellsItsReleaseAndBuildApart() {
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        mFixture.at(100);
        VideoStarts.onEngineReleased();
        mFixture.at(3_900);
        VideoStarts.onEngineReleaseEnded();
        mFixture.at(5_300);
        VideoStarts.onEngineInitialized();
        mFixture.at(5_400);
        VideoStarts.abandon(VideoStart.OUTCOME_LEFT);

        VideoStart start = last();
        int restart = -1;

        for (int i = 0; i < start.stages.size(); i++) {
            if ("engine restart".equals(start.stages.get(i).name)) {
                restart = i;
            }
        }

        assertStage(start.stages.get(restart), "engine restart", null, 0, 100, 5_300);
        assertStage(start.stages.get(restart + 1), "release", null, 1, 100, 3_900);
        assertStage(start.stages.get(restart + 2), "build", null, 1, 3_900, 5_300);
    }

    /**
     * Not playing in time, even when nothing happens any more (a request hangs): late at 15 s, given up and recorded a minute in
     */
    @Test
    public void aStartNotPlayingInTimeIsGivenUp() {
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_NEXT);
        VideoStarts.onFetch(VIDEO_ID);
        assertEquals(VideoStarts.MAX_START_MS, mFixture.giveUpDelayMs);

        mFixture.at(VideoStarts.MAX_START_MS);
        mFixture.fireGiveUp();

        assertTrue(mFixture.recorded.isEmpty());
        assertEquals(VideoStarts.MAX_RECORDED_MS - VideoStarts.MAX_START_MS, mFixture.giveUpDelayMs);

        mFixture.at(VideoStarts.MAX_RECORDED_MS);
        mFixture.fireGiveUp();

        assertEquals(VideoStart.OUTCOME_GAVE_UP, last().outcome);
        assertEquals(VideoStarts.MAX_RECORDED_MS, last().totalMs);
        // It plays later: that's not this start any more
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.onPrepare();
        VideoStarts.onFirstFrame();
        VideoStarts.onPlaying(true);
        assertEquals(1, mFixture.recorded.size());
    }

    /**
     * 97Z1YWD3 start 92: ready ~26 s after the click, recorded as given up at 15 s with its last ~11 s left out. R71TW3F4
     * oKgDcmHScsM: gave_up, and played 0.7 s later. Late, a start is timed on till it plays: played, with what it waited for past 15 s.
     */
    @Test
    public void aLateStartThatPlaysIsRecordedAsPlayed() {
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.fetchStagesSoFar = stages(
                openStage("fetch", 0, 0),
                openStage("lock wait", 1, 0));
        mFixture.at(VideoStarts.MAX_START_MS);
        mFixture.fireGiveUp();
        assertTrue(mFixture.recorded.isEmpty());

        // Still going when it's looked at, past the 15 s
        mFixture.at(20_000);
        assertStage(find(VideoStarts.snapshot(), "lock wait"), "lock wait", VideoStarts.DETAIL_GOING, 1, 0, 20_000);

        mFixture.fetchStages = stages(
                stage("fetch", null, 0, 0, 25_400),
                stage("lock wait", "warm-up", 1, 0, 25_000));
        mFixture.at(25_500);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.onPrepare();
        mFixture.at(26_000);
        VideoStarts.onFirstFrame();
        VideoStarts.onPlaying(true);

        VideoStart start = last();

        assertEquals(1, mFixture.recorded.size());
        assertEquals(VideoStart.OUTCOME_PLAYED, start.outcome);
        assertEquals(26_000, start.totalMs);
        assertStage(find(start, "lock wait"), "lock wait", "warm-up", 1, 0, 25_000);
        assertNull(mFixture.giveUp);
    }

    /**
     * Left while it's late: left, then, with how long it ran
     */
    @Test
    public void aLateStartThatIsLeftIsRecordedAsLeft() {
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(VideoStarts.MAX_START_MS);
        mFixture.fireGiveUp();

        mFixture.at(21_000);
        VideoStarts.abandon(VideoStart.OUTCOME_LEFT);

        assertEquals(VideoStart.OUTCOME_LEFT, last().outcome);
        assertEquals(21_000, last().totalMs);
        assertNull(mFixture.giveUp);
    }

    /**
     * Its give-up not run yet when an event comes past the minute (e.g. the main thread busy): given up then
     */
    @Test
    public void aLateStartPastItsMinuteIsGivenUpByItsNextEvent() {
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(VideoStarts.MAX_START_MS);
        mFixture.fireGiveUp();

        mFixture.at(VideoStarts.MAX_RECORDED_MS + 1);
        VideoStarts.onFormats(VIDEO_ID, "TV");

        assertEquals(VideoStart.OUTCOME_GAVE_UP, last().outcome);
        assertNull(VideoStarts.snapshot());
    }

    /**
     * Timed from the start of the process, a link that started the app has that much less of its time left
     */
    @Test
    public void aColdLinksMinuteStartsWithItsProcess() {
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_COLD_INTENT);

        assertEquals(VideoStarts.MAX_START_MS - (T0 - 4_000), mFixture.giveUpDelayMs);
    }

    /**
     * Its formats said it can't be played: the next video is loaded instead
     */
    @Test
    public void anUnplayableStartIsRecorded() {
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(3000);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.onProtocol(null);

        assertEquals(VideoStart.OUTCOME_UNPLAYABLE, last().outcome);
        assertEquals(3000, last().totalMs);
        // Its later events aren't a start's
        VideoStarts.onPrepare();
        VideoStarts.onFirstFrame();
        VideoStarts.onPlaying(true);
        assertEquals(1, mFixture.recorded.size());
    }

    @Test
    public void aStartReplacedBeforeItPlayedIsRecorded() {
        VideoStarts.start("stuck", VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch("stuck");
        mFixture.at(3000);
        VideoStarts.start("next", VideoStart.TRIGGER_NEXT);

        assertEquals("stuck", last().videoId);
        assertEquals(VideoStart.OUTCOME_REPLACED, last().outcome);
        // The new one goes on
        assertEquals(VideoStarts.MAX_START_MS, mFixture.giveUpDelayMs);
        VideoStarts.onFetch("next");
        mFixture.at(4000);
        VideoStarts.onFormats("next", "TV");
        VideoStarts.onPrepare();
        VideoStarts.onFirstFrame();
        VideoStarts.onPlaying(true);
        assertEquals("next", last().videoId);
        assertTrue(last().isPlayed());
    }

    /**
     * Reloaded while its segments hang: the buffering replaced keeps what it waited for
     */
    @Test
    public void aReplacedBufferingKeepsWhatItWaitedFor() {
        start(VIDEO_ID);
        VideoStarts.onLoadStarted(true, true, false, T0 + 50);
        mFixture.at(10_000);
        VideoStarts.onFetch(VIDEO_ID);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.onPrepare();
        mFixture.at(12_000);
        VideoStarts.onFirstFrame();
        VideoStarts.onPlaying(true);

        List<VideoStart.Stage> stages = last().stages;
        int buffering = -1;

        for (int i = 0; i < stages.size(); i++) {
            if (stages.get(i).name.equals("buffering")) {
                buffering = i;
                break;
            }
        }

        assertStage(stages.get(buffering), "buffering", "replaced", 0, 0, 10_000);
        assertStage(stages.get(buffering + 1), "video init chunk", "still loading", 1, 50, 10_000);
    }

    /**
     * A crash's restore isn't the user's: forgotten, not recorded
     */
    @Test
    public void aCancelledStartIsForgotten() {
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        mFixture.at(5000);
        VideoStarts.cancel();

        assertTrue(mFixture.recorded.isEmpty());
        assertNull(mFixture.giveUp);
    }

    /**
     * Looked at while it goes on: what it waits for now, not recorded, and the start goes on as it was
     */
    @Test
    public void aSnapshotShowsWhatTheStartWaitsFor() {
        assertNull(VideoStarts.snapshot());
        start(VIDEO_ID);
        VideoStarts.onLoadStarted(false, true, false, T0 + 100);
        mFixture.at(4000);

        VideoStart snapshot = VideoStarts.snapshot();

        assertEquals(VideoStart.OUTCOME_WAITING, snapshot.outcome);
        assertEquals(4000, snapshot.totalMs);
        assertStage(find(snapshot, "buffering"), "buffering", "still going", 0, 0, 4000);
        assertStage(find(snapshot, "first video chunk"), "first video chunk", "still loading", 1, 100, 4000);
        assertTrue(mFixture.recorded.isEmpty());

        mFixture.at(4500);
        VideoStarts.onFirstFrame();
        VideoStarts.onPlaying(true);

        assertTrue(last().isPlayed());
        assertEquals(4500, last().totalMs);
        assertStage(find(last(), "buffering"), "buffering", null, 0, 0, 4500);
        assertNull(mFixture.giveUp);
    }

    /**
     * Shown but paused (e.g. for the display mode to switch): it starts when it plays. Playing with no frame yet: when the frame is.
     */
    @Test
    public void itStartsWhenAFrameIsShownAndItPlays() {
        start(VIDEO_ID);
        mFixture.at(1000);
        VideoStarts.onFirstFrame();
        mFixture.at(2500);
        VideoStarts.onPlaying(true);
        assertEquals(2500, last().totalMs);
        assertEquals(1000, find(last(), "first frame").startMs);

        start("other");
        mFixture.at(2100);
        VideoStarts.onPlaying(true);
        assertEquals(1, mFixture.recorded.size());
        mFixture.at(2600);
        VideoStarts.onFirstFrame();
        assertEquals(2, mFixture.recorded.size());
        assertEquals(2600, last().totalMs);
    }

    /**
     * The sound plays in the background: no frame is ever shown
     */
    @Test
    public void withNoSurfaceItStartsWhenItPlays() {
        start(VIDEO_ID);
        mFixture.at(2300);
        VideoStarts.onPlaying(false);

        assertEquals(2300, last().totalMs);
        assertNull(find(last(), "first frame"));
    }

    /**
     * After a seek the first frame is rendered again
     */
    @Test
    public void aSecondFirstFrameIsIgnored() {
        start(VIDEO_ID);
        mFixture.at(1000);
        VideoStarts.onFirstFrame();
        mFixture.at(1500);
        VideoStarts.onFirstFrame();
        mFixture.at(2200);
        VideoStarts.onPlaying(true);

        assertEquals(1000, find(last(), "first frame").startMs);
    }

    /**
     * SABR streams a response for long: the video's first one is still loading when a frame from it is shown
     */
    @Test
    public void aFirstChunkStillLoadingIsShownTillItStarted() {
        start(VIDEO_ID);
        VideoStarts.onLoadStarted(false, true, false, T0 - 100); // of the source before
        VideoStarts.onLoadStarted(false, true, false, T0 + 50);
        VideoStarts.onLoadStarted(false, false, true, T0 + 60);
        VideoStarts.onLoadStarted(false, true, false, T0 + 70);
        VideoStarts.onLoad(false, false, true, T0 + 60, T0 + 160, 165_000);
        mFixture.at(2200);
        VideoStarts.onFirstFrame();
        VideoStarts.onPlaying(true);

        assertStage(find(last(), "first video chunk"), "first video chunk", "still loading", 1, 50, 2200);
        assertStage(find(last(), "first audio chunk"), "first audio chunk", "165 KB", 1, 60, 160);
    }

    /**
     * The format's header of each track is a segment of its own, loaded first
     */
    @Test
    public void theInitSegmentsHaveRowsOfTheirOwn() {
        start(VIDEO_ID);
        VideoStarts.onLoadStarted(true, true, false, T0 + 10);
        VideoStarts.onLoad(true, true, false, T0 + 10, T0 + 40, 2_000);
        VideoStarts.onLoad(true, false, true, T0 + 12, T0 + 30, 1_000);
        VideoStarts.onLoadStarted(true, false, false, T0 + 15); // a subtitle's: not timed
        VideoStarts.onLoad(true, true, false, T0 + 40, T0 + 50, 2_000); // not the first
        mFixture.at(2100);
        VideoStarts.onFirstFrame();
        VideoStarts.onPlaying(true);

        assertStage(find(last(), "video init chunk"), "video init chunk", "2 KB", 1, 10, 40);
        assertStage(find(last(), "audio init chunk"), "audio init chunk", "1 KB", 1, 12, 30);
        assertEquals(VideoStart.Category.BUFFER, find(last(), "video init chunk").getCategory());
    }

    /**
     * The player didn't ask for the video's segments (e.g. its buffer was full of the video before): the start waited for it
     */
    @Test
    public void theTimeThePlayerHeldItsLoadingIsARow() {
        mFixture.loadHolds.add(new long[] {-3000, 500}); // from the video before, into this one
        mFixture.loadHolds.add(new long[] {900, 4000}); // past the start's end
        start(VIDEO_ID);
        mFixture.at(2500);
        VideoStarts.onFirstFrame();
        VideoStarts.onPlaying(true);

        List<VideoStart.Stage> held = new java.util.ArrayList<>();

        for (VideoStart.Stage stage : last().stages) {
            if (stage.name.equals("loading held")) {
                held.add(stage);
            }
        }

        assertEquals(2, held.size());
        assertStage(held.get(0), "loading held", "buffered 0.0 s, 37 MB", 1, 0, 500);
        assertStage(held.get(1), "loading held", "buffered 0.0 s, 37 MB", 1, 900, 2500);
        assertEquals(VideoStart.Category.WAIT, held.get(0).getCategory());
    }

    @Test
    public void aLinkThatStartedTheAppIsTimedFromItsProcess() {
        // The process started at 4000: 6 s before
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_COLD_INTENT);
        VideoStarts.onEngineWait(VIDEO_ID);
        VideoStarts.onFetch(VIDEO_ID);
        playOn(1000);

        VideoStart start = last();
        assertEquals(VideoStart.TRIGGER_COLD_INTENT, start.trigger);
        assertEquals(7000, start.totalMs);
        assertEquals(0, start.sinceProcessStartMs);
        assertStage(start.stages.get(0), "app start", null, 0, 0, 6000);
    }

    /**
     * PEXQ65WF 12-18T20:10:06: 14.2 s of "app start" before the video was asked for, and nothing said where. Its parts: before the
     * Application's onCreate, to the process's first component (which), and from it to the video's start.
     */
    @Test
    public void aColdStartsAppStartSaysWhereItWent() {
        // The process started at 4000: 6 s before
        BackgroundWork.sProcessStart = () -> 4_000;
        BackgroundWork.sClock = () -> 5_200;
        BackgroundWork.onApplicationCreated();
        BackgroundWork.sClock = () -> 8_500;
        BackgroundWork.onComponent("activity SplashActivity");
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_COLD_INTENT);
        VideoStarts.onEngineWait(VIDEO_ID);
        VideoStarts.onFetch(VIDEO_ID);
        playOn(1000);

        VideoStart start = last();
        assertStage(start.stages.get(0), "app start", "started by activity SplashActivity", 0, 0, 6000);
        assertStage(find(start, VideoStarts.STAGE_BEFORE_APPLICATION), VideoStarts.STAGE_BEFORE_APPLICATION, null, 1, 0, 1200);
        assertStage(find(start, VideoStarts.STAGE_FIRST_COMPONENT), VideoStarts.STAGE_FIRST_COMPONENT, "activity SplashActivity", 1, 1200,
                4500);
        assertStage(find(start, VideoStarts.STAGE_TO_VIDEO), VideoStarts.STAGE_TO_VIDEO, null, 1, 4500, 6000);
    }

    @Test
    public void aLinkProcessedLongAfterTheProcessStartedIsTimedFromItself() {
        mFixture.at(VideoStarts.MAX_COLD_START_MS);
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_COLD_INTENT);
        VideoStarts.onFetch(VIDEO_ID);
        playOn(VideoStarts.MAX_COLD_START_MS + 2000);

        assertEquals(VideoStart.TRIGGER_INTENT, last().trigger);
        assertEquals(2000, last().totalMs);
        assertEquals("formats", last().stages.get(0).name);
    }

    /**
     * N888ND4C: a reload sat 21.9 s in the queue with "pool 1 of 1 busy, 0 queued, 0 now, still going", nothing told for what. The fetch
     * runs on a thread of its own: a long queue says when it began there, and of one still going, where that thread waits.
     */
    @Test
    public void aLongQueueStillGoingSaysWhereTheFetchsThreadWaits() throws Exception {
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        mFixture.at(4);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(25);
        Object lock = new Object();
        Thread fetch;

        synchronized (lock) {
            fetch = new Thread(() -> {
                VideoStarts.onFetchRunning(VIDEO_ID);
                waitFor(lock);
            });
            fetch.start();

            for (int i = 0; i < 500 && fetch.getState() != Thread.State.BLOCKED; i++) {
                Thread.sleep(10);
            }

            mFixture.at(5000);
            VideoStarts.abandon(VideoStart.OUTCOME_LEFT);
        }

        fetch.join(5_000);
        VideoStart.Stage queue = find(last(), "queue");
        assertTrue(queue.detail, queue.detail.contains("on its thread at 21 ms, BLOCKED in VideoStartsTest.waitFor < VideoStartsTest."));
        assertTrue(queue.detail, queue.detail.endsWith(", " + VideoStarts.DETAIL_GOING));
    }

    /**
     * Waits for its thread: says so. Ended: when its thread began.
     */
    @Test
    public void aLongQueueSaysWhetherTheFetchWaitedForItsThread() {
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        mFixture.at(4);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(5000);
        VideoStarts.abandon(VideoStart.OUTCOME_LEFT);

        String going = find(last(), "queue").detail;
        assertTrue(going, going.endsWith("no thread yet, " + VideoStarts.DETAIL_GOING));

        mFixture.at(6000);
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        mFixture.at(6004);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(6030);
        VideoStarts.onFetchRunning(VIDEO_ID);
        mFixture.fetchStages = stages(stage("fetch", null, 0, 6900, 7000), stage("TV attempt", "ok", 1, 6900, 7000));
        mFixture.at(7000);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.onPrepare();
        mFixture.at(7500);
        VideoStarts.onFirstFrame();
        VideoStarts.onPlaying(true);

        String ended = find(last(), "queue").detail;
        assertTrue(ended, ended.endsWith("on its thread at 26 ms"));
    }

    private static void waitFor(Object lock) {
        synchronized (lock) {
            lock.notifyAll();
        }
    }

    /**
     * Of a fetch before this one (e.g. the history's), they aren't this start's
     */
    @Test
    public void theStagesOfAnEarlierFetchAreLeftOut() {
        mFixture.at(5000);
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.fetchStages = stages(
                stage("fetch", null, 0, 100, 200),
                stage("cached", null, 1, 150, 150),
                stage("fetch", null, 0, 5010, 5020),
                stage("cached", null, 1, 5015, 5015));
        mFixture.at(5100);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.onPrepare();
        mFixture.at(7500);
        VideoStarts.onFirstFrame();
        VideoStarts.onPlaying(true);

        VideoStart start = last();
        assertTrue(start.isCached);
        assertStage(start.stages.get(1), "queue", null, 1, 0, 10);
        assertStage(start.stages.get(2), "cached", null, 1, 15, 15);
        assertStage(start.stages.get(3), "to the player", null, 1, 20, 100);
        assertEquals("open", start.stages.get(4).name);
    }

    @Test
    public void aJsonOfItHasEveryField() throws Exception {
        org.json.JSONObject json = mFixture.slowStart().toJson();

        assertEquals(VIDEO_ID, json.getString("videoId"));
        assertEquals("open", json.getString("trigger"));
        assertTrue(json.getBoolean("firstOfRun"));
        assertEquals(3420, json.getLong("totalMs"));
        assertEquals("TV", json.getString("client"));
        assertEquals("sabr", json.getString("protocol"));
        assertFalse(json.getBoolean("cached"));
        assertEquals(17, json.getJSONArray("stages").length());
        assertEquals("warm-up", json.getJSONArray("stages").getJSONObject(3).getString("detail"));
        assertFalse(json.getJSONArray("stages").getJSONObject(0).has("detail"));
    }

    /**
     * E3RZYG50: the SABR server asked for a reload 26 min in, and nothing told whether the video came back. Reloaded after it played,
     * it's timed from the reload.
     */
    @Test
    public void aReloadOfAVideoThatPlayed_isTimedFromTheReload() {
        play(VIDEO_ID, 1_200);
        int recorded = mFixture.recorded.size();

        mFixture.at(60_000);
        VideoStarts.onReload(VIDEO_ID);
        VideoStarts.onFetch(VIDEO_ID);
        playOn(61_500);

        assertEquals(recorded + 1, mFixture.recorded.size());
        VideoStart start = last();
        assertEquals(VideoStart.TRIGGER_RELOAD, start.trigger);
        assertEquals(VideoStart.OUTCOME_PLAYED, start.outcome);
        assertEquals(1_500, start.totalMs);
    }

    /**
     * Opened again after it played, a reload before it plays is that start's: its formats fetched again (see #onFetch), not a start of
     * its own
     */
    @Test
    public void aReloadBeforeItPlayed_goesOnWithTheStart() {
        play(VIDEO_ID, 1_200);

        start(VIDEO_ID);
        mFixture.at(2_000);
        VideoStarts.onReload(VIDEO_ID);
        VideoStarts.onFetch(VIDEO_ID);
        playOn(3_000);

        VideoStart start = last();
        assertEquals(VideoStart.TRIGGER_OPEN, start.trigger);
        assertEquals(3_000, start.totalMs);
    }

    /**
     * A premiere opened early, reloaded every 30 s, never played: no start for each reload
     */
    @Test
    public void aVideoThatNeverPlayed_isntTimedOnReload() {
        start(VIDEO_ID);
        VideoStarts.abandon(VideoStart.OUTCOME_UNPLAYABLE);
        int recorded = mFixture.recorded.size();

        mFixture.at(30_000);
        VideoStarts.onReload(VIDEO_ID);

        assertNull(VideoStarts.snapshot());
        assertEquals(recorded, mFixture.recorded.size());
    }

    /**
     * An ended live stream that played is reloaded every 30 s: the first reload is timed, the ones after it aren't till it plays again
     */
    @Test
    public void aReloadThatDidntPlay_isntTimedAgain() {
        play(VIDEO_ID, 1_200);

        mFixture.at(60_000);
        VideoStarts.onReload(VIDEO_ID);
        VideoStarts.onFetch(VIDEO_ID);
        VideoStarts.abandon(VideoStart.OUTCOME_UNPLAYABLE);
        int recorded = mFixture.recorded.size();
        assertEquals(VideoStart.TRIGGER_RELOAD, last().trigger);

        mFixture.at(90_000);
        VideoStarts.onReload(VIDEO_ID);

        assertNull(VideoStarts.snapshot());
        assertEquals(recorded, mFixture.recorded.size());
    }

    /**
     * Only the video that played last: another one's reload is for a video the user left
     */
    @Test
    public void anotherVideosReload_isntTimed() {
        play(VIDEO_ID, 1_200);

        VideoStarts.onReload("otherVideoId");

        assertNull(VideoStarts.snapshot());
    }

    /**
     * A start that gave up, a reload that didn't play either, then one that did (QYZPW0FN: four reloads in an outage, none recorded): the
     * one that played is recorded, with how many reloads it took and since when. The one that didn't isn't.
     */
    @Test
    public void theReloadThatRecoversAStartThatGaveUp_isRecordedWithItsCount() {
        start(VIDEO_ID);
        giveUp(0);
        int recorded = mFixture.recorded.size();

        mFixture.at(65_000);
        VideoStarts.onReload(VIDEO_ID, "stall");
        VideoStarts.onFetch(VIDEO_ID);
        giveUp(65_000);
        assertEquals(recorded, mFixture.recorded.size());

        mFixture.at(130_000);
        VideoStarts.onReload(VIDEO_ID, "format_error");
        VideoStarts.onFetch(VIDEO_ID);
        playOn(131_000);

        assertEquals(recorded + 1, mFixture.recorded.size());
        VideoStart start = last();
        assertEquals(VideoStart.TRIGGER_RELOAD, start.trigger);
        assertEquals(VideoStart.OUTCOME_PLAYED, start.outcome);
        VideoStart.Stage recovery = null;

        for (VideoStart.Stage stage : start.stages) {
            if (VideoStarts.STAGE_RECOVERY.equals(stage.name)) {
                recovery = stage;
            }
        }

        assertEquals("reload 2 since a start gave up 130 s before it", recovery.detail);
    }

    /**
     * Another video opened after the start that gave up: the first one's reloads are over
     */
    @Test
    public void anotherVideoEndsTheRecovery() {
        start(VIDEO_ID);
        giveUp(0);
        mFixture.at(65_000);
        VideoStarts.start("otherVideoId", VideoStart.TRIGGER_OPEN);
        VideoStarts.abandon(VideoStart.OUTCOME_LEFT);

        VideoStarts.onReload(VIDEO_ID, "stall");

        assertNull(VideoStarts.snapshot());
    }

    /**
     * A mode switch the playback waited for says what was asked, how it ended, and what the display said (DBRPJG76: 12 holds of 5.5 s
     * that said nothing of why)
     */
    @Test
    public void aModeSwitchSaysWhatWasAskedHowItEndedAndWhatTheDisplaySaid() {
        start(VIDEO_ID);
        mFixture.at(200);
        VideoStarts.onModeSwitchStart();
        VideoStarts.onModeSwitchRequested("3840x2160@48.0");
        VideoStarts.onDisplayModeReported("3840x2160@48.0 id 9", false);
        mFixture.at(5_700);
        VideoStarts.onModeSwitchEnd(VideoStarts.MODE_SWITCH_TIMED_OUT);
        playOn(6_000);

        String detail = null;

        for (VideoStart.Stage stage : last().stages) {
            if (VideoStarts.STAGE_MODE_SWITCH.equals(stage.name)) {
                detail = stage.detail;
            }
        }

        assertEquals("to 3840x2160@48.0, timed out, display said 3840x2160@48.0 id 9, not it", detail);
    }

    /**
     * FBBFGHVH: three "to 3840x2160@59.94" switches of 1.65-1.81 s, from what not said. It names the mode it left.
     */
    @Test
    public void aModeSwitchNamesTheModeItLeft() {
        start(VIDEO_ID);
        mFixture.at(200);
        VideoStarts.onModeSwitchStart();
        VideoStarts.onModeSwitchRequested("3840x2160@59.94", "3840x2160@60.00");
        mFixture.at(1_900);
        VideoStarts.onModeSwitchEnd(VideoStarts.MODE_SWITCH_TIMED_OUT);
        playOn(2_000);

        assertEquals("from 3840x2160@60.00, to 3840x2160@59.94, timed out", find(last(), VideoStarts.STAGE_MODE_SWITCH).detail);
    }

    /**
     * 6Z4EERJW: ~27 s not ready after a scrub, no stall, and nothing said whether it was paused. The user's pause and play are moments.
     */
    @Test
    public void aPauseAndAPlayWhileItStartsAreRows() {
        start(VIDEO_ID);
        VideoStarts.onPlayerState(false, true);
        mFixture.at(1_000);
        VideoStarts.onPlayerState(false, false);
        mFixture.at(4_000);
        VideoStarts.onPlayerState(false, true);
        playOn(5_000);

        VideoStart.Stage pause = find(last(), VideoStarts.STAGE_PAUSE);
        VideoStart.Stage play = find(last(), VideoStarts.STAGE_PLAY);
        assertEquals("not ready", pause.detail);
        assertEquals(VideoStart.Category.MARK, pause.getCategory());
        assertEquals("not ready", play.detail);
    }

    /**
     * RSYE1W4J 11:52: a premiere opened an hour before it began read "ended". One whose start time is after now is yet to start.
     */
    @Test
    public void aStreamWhoseStartIsAheadIsUpcoming() {
        // 2026-12-21T07:00:00Z
        long startMs = 1_797_836_400_000L;

        assertTrue(VideoStarts.isUpcoming("2026-12-21T07:00:00+00:00", startMs - 60_000));
        assertTrue(VideoStarts.isUpcoming("2026-12-21T08:00:00+01:00", startMs - 60_000));
        assertTrue(VideoStarts.isUpcoming("2026-12-21T07:00:00Z", startMs - 60_000));
        assertFalse(VideoStarts.isUpcoming("2026-12-21T07:00:00+00:00", startMs + 60_000));
        assertFalse(VideoStarts.isUpcoming(null, startMs));
        assertFalse(VideoStarts.isUpcoming("yesterday", startMs));
    }

    /**
     * KZQW70NM: nothing said whether a DVR start's formats were still a live stream's. Of a stream that was live, its formats say.
     */
    @Test
    public void theFormatsOfALiveStreamSayWhetherItsLive() {
        assertEquals("live", VideoStarts.describeLiveState(true, true, true));
        assertEquals("ended", VideoStarts.describeLiveState(false, true, false));
        assertEquals("ended", VideoStarts.describeLiveState(false, false, true));
        assertNull(VideoStarts.describeLiveState(false, false, false));

        mFixture.at(0);
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        VideoStarts.onFormats(VIDEO_ID, "TV_SAMSUNG");
        VideoStarts.onLiveState(VIDEO_ID, "ended");
        VideoStarts.onClientReason(VIDEO_ID, "after TV http_403");
        finish();

        assertEquals("ended", find(last(), VideoStarts.STAGE_LIVE_STATE).detail);
        assertEquals("after TV http_403", find(last(), VideoStarts.STAGE_CLIENT_REASON).detail);
    }

    /**
     * PTVE2AZS: four starts of one live stream played from 11.9 s past the position asked, 4.0 s before its end, and nothing said
     * whether its DVR was off or what latency it's made for. A live stream's formats say both.
     */
    @Test
    public void theFormatsOfALiveStreamSayItsDvrAndItsLatencyClass() {
        assertEquals("live, latency normal",
                VideoStarts.describeLiveState(liveFormats(true, false, "MDE_STREAM_OPTIMIZATIONS_RENDERER_LATENCY_NORMAL"), true));
        assertEquals("live, DVR off, latency ultra low",
                VideoStarts.describeLiveState(liveFormats(true, true, "MDE_STREAM_OPTIMIZATIONS_RENDERER_LATENCY_ULTRA_LOW"), true));
        assertEquals("live, DVR off", VideoStarts.describeLiveState(liveFormats(true, true, null), false));
        // The answer says neither: as before
        assertEquals("live", VideoStarts.describeLiveState(liveFormats(true, false, null), true));
        // Not live: nothing of a live stream's to say
        assertEquals("ended", VideoStarts.describeLiveState(liveFormats(false, true, "MDE_STREAM_OPTIMIZATIONS_RENDERER_LATENCY_LOW"), true));
        assertNull(VideoStarts.describeLiveState(liveFormats(false, false, null), false));

        assertEquals("low", VideoStarts.describeLatencyClass("MDE_STREAM_OPTIMIZATIONS_RENDERER_LATENCY_LOW"));
        assertEquals("some other class", VideoStarts.describeLatencyClass("SOME_OTHER_CLASS"));
        assertNull(VideoStarts.describeLatencyClass(null));
        assertNull(VideoStarts.describeLatencyClass(""));
    }

    /**
     * Formats that answer only what a live state is told from
     *
     * @param isLive they're a live stream's; not live, they're of a stream that was when its DVR is said off
     */
    private static com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo liveFormats(boolean isLive, boolean isDvrOff,
                                                                                               String latencyClass) {
        Class<?> type = com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo.class;

        return (com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo) java.lang.reflect.Proxy.newProxyInstance(
                type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "isLive":
                            return isLive;
                        case "isLiveContent":
                            return isLive || isDvrOff;
                        case "isLiveDvrDisabled":
                            return isLive && isDvrOff;
                        case "getLiveLatencyClass":
                            return latencyClass;
                        // Not known: an ended stream isn't taken for one yet to start (see VideoStarts#isUpcoming)
                        case "getStartTimestamp":
                            return null;
                        default:
                            throw new UnsupportedOperationException(method.getName());
                    }
                });
    }

    /**
     * 0X2AC3EJ: a start capped by a lowering for the line's speed read as a lower format with no reason. It says so.
     */
    @Test
    public void aStartCappedForTheLineSaysSo() {
        mFixture.at(0);
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onLineCap(VIDEO_ID, "720p30 vp9, lowered 3 min ago");
        VideoStarts.onLineCap("anotherOne1", "1080p30 vp9, lowered 1 min ago");
        VideoStarts.onFetch(VIDEO_ID);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        finish();

        assertEquals("720p30 vp9, lowered 3 min ago", find(last(), VideoStarts.STAGE_LINE_CAP).detail);
    }

    /**
     * A start's seek names the app's code that made it, past the methods that pass it on (0J159Z0Z: the freezes were the resumes with
     * one seek, what made the second one in the others wasn't known)
     */
    @Test
    public void aSeekNamesWhatMadeIt() {
        assertEquals("VideoStateController.restoreState, resume", VideoStarts.describeSeekCaller(new StackTraceElement[]{
                frame("diagnostics.VideoStarts", "onSeek"),
                frame("exoplayer.controller.ExoPlayerController", "setPositionMs"),
                frame("exoplayer.controller.ExoPlayerController", "setResumePositionMs"),
                new StackTraceElement("com.liskovsoft.smartyoutubetv2.tv.ui.playback.PlaybackFragment", "setResumePositionMs", null, 1),
                frame("app.models.playback.controllers.VideoStateController", "restoreState"),
                new StackTraceElement("android.os.Handler", "dispatchMessage", null, 1)}));
        assertEquals("ExoPlayerController.maybeResumeFromKeyframe", VideoStarts.describeSeekCaller(new StackTraceElement[]{
                frame("diagnostics.VideoStarts", "onSeek"),
                frame("exoplayer.controller.ExoPlayerController", "maybeResumeFromKeyframe"),
                frame("exoplayer.controller.ExoPlayerController", "lambda$onDecodedFromKeyframe$3")}));
        // None of the app's
        assertNull(VideoStarts.describeSeekCaller(new StackTraceElement[]{
                new StackTraceElement("android.os.Handler", "dispatchMessage", null, 1)}));
        // The player's controls (0HCC641V qydG9Ntm-zM: 4 skips of 10 s to 0:40 while it started, its only seek row said 0:00): the
        // skip, not the dispatcher every one of them goes through
        assertEquals("VideoPlayerGlue.fastForward", VideoStarts.describeSeekCaller(new StackTraceElement[]{
                frame("diagnostics.VideoStarts", "onSeek"),
                new StackTraceElement("com.liskovsoft.smartyoutubetv2.tv.ui.playback.PlaybackFragment$3", "dispatchSeekTo", null, 1),
                new StackTraceElement("com.google.android.exoplayer2.ext.leanback.LeanbackPlayerAdapter", "seekTo", null, 1),
                new StackTraceElement("com.liskovsoft.smartyoutubetv2.tv.ui.playback.other.VideoPlayerGlue", "fastForward", null, 1)}));
    }

    /**
     * 0HCC641V gN3LBlDbUjs: a remote's start into a process just begun was left at 2.2 s, and the video played on to its end. Its screen
     * behind another for a moment (as the app came up), the start goes on, the time behind as a row.
     */
    @Test
    public void aScreenBehindAnotherForAMomentDoesntLeaveTheStart() {
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_REMOTE);
        VideoStarts.onEngineWait(VIDEO_ID);
        mFixture.at(2_019);
        VideoStarts.onEngineInitialized();
        mFixture.at(2_222);
        VideoStarts.onViewPaused();
        assertEquals(VideoStarts.VIEW_PAUSED_MS, mFixture.leaveBehindDelayMs);
        mFixture.at(2_300);
        VideoStarts.onViewResumed();
        assertNull(mFixture.leaveBehind);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(3_000);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.onPrepare();
        mFixture.at(4_000);
        VideoStarts.onFirstFrame();
        VideoStarts.onPlaying(true);

        VideoStart start = last();
        assertEquals(VideoStart.OUTCOME_PLAYED, start.outcome);
        assertEquals(4_000, start.totalMs);
        assertStage(find(start, VideoStarts.STAGE_SCREEN_BEHIND), VideoStarts.STAGE_SCREEN_BEHIND, null, 0, 2_222, 2_300);
    }

    /**
     * Behind another screen for VIEW_PAUSED_MS, it was left: as of when its screen went, not when that was known
     */
    @Test
    public void aScreenBehindAnotherLeavesTheStartAsOfWhenItWent() {
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(2_222);
        VideoStarts.onViewPaused();
        mFixture.at(2_222 + VideoStarts.VIEW_PAUSED_MS);
        mFixture.fireLeaveBehind();

        VideoStart start = last();
        assertEquals(1, mFixture.recorded.size());
        assertEquals(VideoStart.OUTCOME_LEFT, start.outcome);
        assertEquals(2_222, start.totalMs);
        assertNull(mFixture.giveUp);
        // Back too late: nothing more of it
        VideoStarts.onViewResumed();
        assertEquals(1, mFixture.recorded.size());
    }

    /**
     * The player closed while its screen was behind another: left as of when it went
     */
    @Test
    public void aStartClosedBehindAnotherScreenIsLeftAsOfWhenItWent() {
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(3_000);
        VideoStarts.onViewPaused();
        mFixture.at(4_000);
        VideoStarts.abandon(VideoStart.OUTCOME_LEFT);

        assertEquals(VideoStart.OUTCOME_LEFT, last().outcome);
        assertEquals(3_000, last().totalMs);
        assertNull(mFixture.leaveBehind);
    }

    /**
     * 2M1DY5CD -BwLZBMKW4g: nothing loaded from 0.96 s to a jump to the live position at 1.76 s, then the first chunks took 2.3-2.6 s
     * on new connections: a load cancelled left nothing. It's a row, and the one still loading after it is timed from its own start.
     */
    @Test
    public void aLoadCancelledWhileItStartsIsARow() {
        start(VIDEO_ID);
        VideoStarts.onLoadStarted(false, true, false, T0 + 960);
        // What cancelled it, when it came just before (PHWFHRH5: 2.5 MB lost, nothing told why)
        mFixture.at(1_750);
        VideoStarts.onLoadCanceller(VideoStarts.CANCELLED_BY_SEEK);
        mFixture.at(1_763);
        VideoStarts.onLoadCanceled(false, true, false, T0 + 960, T0 + 1_763, 36_000);
        VideoStarts.onLoadStarted(false, true, false, T0 + 1_790);
        mFixture.at(4_300);
        VideoStarts.onFirstFrame();
        VideoStarts.onPlaying(true);

        VideoStart start = last();

        assertStage(find(start, VideoStarts.STAGE_LOAD_CANCELLED), VideoStarts.STAGE_LOAD_CANCELLED,
                "video chunk, 36 KB, after a seek 13 ms before", 1, 960, 1_763);
        // None within CANCELLER_MS: not known
        assertEquals("cause not known", VideoStarts.describeCanceller(T0 + 1_750 + VideoStarts.CANCELLER_MS + 1));
        assertStage(find(start, VideoStarts.STAGE_FIRST_VIDEO_CHUNK), VideoStarts.STAGE_FIRST_VIDEO_CHUNK, "still loading", 1, 1_790,
                4_300);
    }

    /**
     * A live stream's seek says where it was and how far from the live end: its jump to the live position is made within 1 s of it
     * (2M1DY5CD -BwLZBMKW4g: jumped there at 1.76 s, 15 s behind it since 0.74 s, by what wasn't known)
     */
    @Test
    public void aLiveSeekSaysWhereItWasAndTheLiveEnd() {
        start(VIDEO_ID);
        mFixture.at(1_763);
        VideoStarts.onSeek(551_000, 550_150, 551_000);
        mFixture.at(4_000);
        VideoStarts.onFirstFrame();
        VideoStarts.onPlaying(true);

        assertStage(find(last(), VideoStarts.STAGE_SEEK), VideoStarts.STAGE_SEEK, "to 9:11, from 9:10, 850 ms before the live end", 1,
                1_763, 1_763);
        assertEquals("to 0:30", VideoStarts.describeSeek(30_000, -1, -1));
        assertEquals("to 9:11, live end 9:12", VideoStarts.describeSeek(551_000, -1, 552_000));
        assertEquals("to 9:11, from 9:12, 300 ms past the live end", VideoStarts.describeSeek(551_000, 552_300, 552_000));
        // NBFFQG45 KpUfCFic_XY: a start's restore, the player at 0:00 of a day-long window. The from's distance was the window's length.
        assertEquals("to 23:59:45, 15054 ms before the live end, from 0:00", VideoStarts.describeSeek(86_385_000, 0, 86_400_054));
        // A resume's re-check says the decision before it
        assertEquals("not worth going back, 408 ms to go; re-checked: gone back to the keyframe",
                VideoStarts.describeKeyframeRecheck(VideoStarts.describeKeyframeNotWorthIt(408, false), VideoStarts.KEYFRAME_GONE_BACK));
        assertEquals("re-checked: decoder there already", VideoStarts.describeKeyframeRecheck(null, VideoStarts.KEYFRAME_DECODER_THERE));
        // DPR56WAW #2: a window made of formats fetched 19m48s before
        assertEquals("to 26:25, live end 4:00:00, window end 19m48s ago", VideoStarts.describeSeek(1_585_000, -1, 14_400_000,
                (19 * 60 + 48) * 1_000));
        assertEquals("to 26:25, live end 4:00:00, window end in 2s", VideoStarts.describeSeek(1_585_000, -1, 14_400_000, -2_000));
        assertEquals("to 0:30", VideoStarts.describeSeek(30_000, -1, -1, com.google.android.exoplayer2.C.TIME_UNSET));
    }

    /**
     * WVE7ZKDD 11-24 22:43:55: a resume decoded 72 4K frames in 1084 ms, not gone back to its keyframe, and why went to the log only.
     * What the resume made of its keyframe is on its "to the position" row.
     */
    @Test
    public void aResumesKeyframeDecisionIsOnItsToThePositionRow() {
        start(VIDEO_ID);
        mFixture.at(300);
        VideoStarts.onKeyframeResume(VideoStarts.KEYFRAME_AUDIO_LOADING);
        mFixture.at(700);
        VideoStarts.onKeyframeResume(VideoStarts.describeKeyframeNotWorthIt(380, true));
        mFixture.at(1_384);
        VideoStarts.onFirstFrame(new VideoStarts.FirstFrame(1_342_000, "3840x2160 vp09 60fps", 25_000, 72, T0 + 300));
        VideoStarts.onPlaying(true);

        assertStage(find(last(), VideoStarts.STAGE_TO_POSITION), VideoStarts.STAGE_TO_POSITION,
                "72 frames, after the audio, not worth going back, 380 ms to go", 1, 300, 1_384);
    }

    /**
     * Sent elsewhere after the resume's decision (e.g. by the user): the frames to the position are another's
     */
    @Test
    public void aSeekEndsTheKeyframeDecision() {
        start(VIDEO_ID);
        mFixture.at(300);
        VideoStarts.onKeyframeResume(VideoStarts.KEYFRAME_DECODER_THERE);
        mFixture.at(400);
        VideoStarts.onSeek(60_000);
        mFixture.at(900);
        VideoStarts.onFirstFrame(new VideoStarts.FirstFrame(60_000, "1920x1080 vp09 30fps", 4_000, 12, T0 + 500));
        VideoStarts.onPlaying(true);

        assertStage(find(last(), VideoStarts.STAGE_TO_POSITION), VideoStarts.STAGE_TO_POSITION, "12 frames", 1, 500, 900);
    }

    /**
     * PQY6RA3A JjqlD2ilHPY 11:21:11: a resume decoded toward its position for 816 ms, then its re-check went back to the keyframe.
     * Its start had the seek's row alone: the first frame's row has the frames since the position was last set, none after going back.
     * The frames decoded before it went back have their row, till then, with the decision before the re-check's (the frames and times
     * here are examples).
     */
    @Test
    public void aResumeThatWentBackOnItsReCheckKeepsItsFirstDecision() {
        start(VIDEO_ID);
        mFixture.at(1_210);
        String first = VideoStarts.describeKeyframeProgress(VideoStarts.describeKeyframeNotWorthIt(328, false), 31, 91);
        VideoStarts.onKeyframeResume(first);
        mFixture.at(2_026);
        // Its seek back, which ends the decision before, then what it was
        VideoStarts.onSeek(2_354_900);
        String back = VideoStarts.describeKeyframeRecheck(first,
                VideoStarts.describeKeyframeProgress(VideoStarts.KEYFRAME_GONE_BACK, 109, 816));
        VideoStarts.onKeyframeGoneBack(back, 109, T0 + 1_210);
        mFixture.at(2_167);
        VideoStarts.onFirstFrame(new VideoStarts.FirstFrame(2_354_900, "1920x1080 avc1 30fps", 4_323, 0, -1));
        VideoStarts.onPlaying(true);

        assertEquals("not worth going back, 328 ms to go, at 31 frames in 91 ms", first);
        assertStage(find(last(), VideoStarts.STAGE_TO_POSITION), VideoStarts.STAGE_TO_POSITION,
                "109 frames, not worth going back, 328 ms to go, at 31 frames in 91 ms; re-checked: gone back to the keyframe, at 109"
                        + " frames in 816 ms", 1, 1_210, 2_026);
        assertEquals(1, last().stages.stream().filter(stage -> VideoStarts.STAGE_TO_POSITION.equals(stage.name)).count());
    }

    /**
     * Gone back with no frame decoded on the way (none of this source's): its seek's row says it, as before
     */
    @Test
    public void aResumeGoneBackWithNoFrameDecodedHasNoRowOfThem() {
        start(VIDEO_ID);
        mFixture.at(500);
        VideoStarts.onSeek(57_900);
        VideoStarts.onKeyframeGoneBack(VideoStarts.KEYFRAME_GONE_BACK, 0, -1);
        mFixture.at(650);
        VideoStarts.onFirstFrame(new VideoStarts.FirstFrame(57_900, "1920x1080 vp09 30fps", 4_000, 0, -1));
        VideoStarts.onPlaying(true);

        assertTrue(last().stages.stream().noneMatch(stage -> VideoStarts.STAGE_TO_POSITION.equals(stage.name)));
    }

    /**
     * 3ZDV41CQ #1: a tunneled resume at 0:32, its keyframe 4474 ms before, froze 2.5 s, and only the freeze told the distance. A
     * tunneled decoder shows no frame on its way, so the start has no "to the position" row: how far before the position its keyframe
     * is, and what the resume made of it, are moments of the start.
     */
    @Test
    public void aTunneledStartSentToAPositionTellsHowFarItsKeyframeIs() {
        start(VIDEO_ID);
        mFixture.at(950);
        VideoStarts.onTunneledKeyframe(4_474, VideoStarts.KEYFRAME_AUDIO_LOADING);
        mFixture.at(1_400);
        VideoStarts.onSeek(27_526);
        VideoStarts.onTunneledKeyframe(4_474, VideoStarts.describeKeyframeDecision(VideoStarts.KEYFRAME_GONE_BACK, true));
        mFixture.at(1_420);
        // The keyframe it went back to: not a resume's anymore
        VideoStarts.onTunneledKeyframe(0, null);
        mFixture.at(1_500);
        VideoStarts.onFirstFrame(new VideoStarts.FirstFrame(27_526, "1920x1080 avc1 30fps", 4_000, 0, -1));
        VideoStarts.onPlaying(true);

        List<VideoStart.Stage> rows = new ArrayList<>();

        for (VideoStart.Stage stage : last().stages) {
            if (VideoStarts.STAGE_TUNNELED_KEYFRAME.equals(stage.name)) {
                rows.add(stage);
            }
        }

        assertEquals(3, rows.size());
        assertStage(rows.get(0), VideoStarts.STAGE_TUNNELED_KEYFRAME, "4474 ms behind, audio still loading", 1, 950, 950);
        assertStage(rows.get(1), VideoStarts.STAGE_TUNNELED_KEYFRAME, "4474 ms behind, after the audio, gone back to the keyframe", 1,
                1_400, 1_400);
        assertStage(rows.get(2), VideoStarts.STAGE_TUNNELED_KEYFRAME, "0 ms behind", 1, 1_420, 1_420);
        assertEquals(VideoStart.Category.MARK, rows.get(0).getCategory());
        assertEquals("320 ms behind, not worth going back",
                VideoStarts.describeTunneledKeyframe(320, VideoStarts.KEYFRAME_NOT_WORTH_IT));
    }

    /**
     * No more of them than a resume tells
     */
    @Test
    public void aStartsTunneledKeyframeRowsAreCapped() {
        start(VIDEO_ID);

        for (int i = 0; i < VideoStarts.MAX_TUNNELED_KEYFRAMES + 3; i++) {
            mFixture.at(500 + i);
            VideoStarts.onTunneledKeyframe(1_000 + i, null);
        }

        mFixture.at(900);
        VideoStarts.onFirstFrame();
        VideoStarts.onPlaying(true);

        assertEquals(VideoStarts.MAX_TUNNELED_KEYFRAMES,
                last().stages.stream().filter(stage -> VideoStarts.STAGE_TUNNELED_KEYFRAME.equals(stage.name)).count());
    }

    /**
     * A ready TV player standing in for a new one being preprocessed is a moment of the player JS: kept, though 0 ms. The web solver's
     * stages are the player JS's work, not the network's.
     */
    @Test
    public void thePlayerJsStagesHaveTheirCategory() {
        mFixture.at(0);
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.fetchStages = stages(
                stage("fetch", null, 0, 0, 900),
                stage("player JS", null, 1, 10, 600),
                stage("player stand-in", "new player", 2, 20, 20),
                stage("player load", null, 2, 20, 300),
                stage("solve", null, 2, 300, 600));
        mFixture.at(1_000);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.onPrepare();
        mFixture.at(1_500);
        VideoStarts.onFirstFrame();
        VideoStarts.onPlaying(true);

        VideoStart start = last();

        assertStage(find(start, "player stand-in"), "player stand-in", "new player", 2, 20, 20);
        assertEquals(VideoStart.Category.MARK, find(start, "player stand-in").getCategory());
        assertEquals(VideoStart.Category.PLAYER_JS, find(start, "player load").getCategory());
        assertEquals(VideoStart.Category.PLAYER_JS, find(start, "solve").getCategory());
    }

    private static StackTraceElement frame(String className, String method) {
        return new StackTraceElement("com.liskovsoft.smartyoutubetv2.common." + className, method, null, 1);
    }

    /**
     * Not playing by its time, nor by MAX_RECORDED_MS: late, then given up
     *
     * @param t0Ms when it started, in ms since T0
     */
    private void giveUp(long t0Ms) {
        mFixture.at(t0Ms + VideoStarts.MAX_START_MS);
        mFixture.fireGiveUp();
        mFixture.at(t0Ms + VideoStarts.MAX_RECORDED_MS);
        mFixture.fireGiveUp();
    }

    private void start(String videoId) {
        mFixture.at(0);
        VideoStarts.start(videoId, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(videoId);
        VideoStarts.onFormats(videoId, "TV");
        VideoStarts.onPrepare();
    }

    private void play(String videoId, long totalMs) {
        start(videoId);
        mFixture.at(totalMs);
        VideoStarts.onFirstFrame();
        VideoStarts.onPlaying(true);
    }

    /**
     * The formats reach the player, and it plays at the time
     */
    private void playOn(long ms) {
        String videoId = VIDEO_ID;
        mFixture.at(ms);
        VideoStarts.onFormats(videoId, "TV");
        VideoStarts.onPrepare();
        VideoStarts.onFirstFrame();
        VideoStarts.onPlaying(true);
    }

    /**
     * K067TC3S, ow0-Y3aPrPw: a suggestion showed its first frame at 3.3 s with 54 s buffered, then waited paused; given up at 15 s as if
     * it were stuck, it played 97 s once the user played it. Ready and paused then, it's paused, timed till it was ready.
     */
    @Test
    public void aStartReadyAndPausedWhenItsTimeIsUpIsPaused() throws Exception {
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_SUGGESTION);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(1_107);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.onPrepare();
        mFixture.at(3_348);
        VideoStarts.onFirstFrame();
        VideoStarts.onPlayerState(true, false);
        mFixture.state = new JSONObject().put("availMemMb", 612);

        mFixture.at(VideoStarts.MAX_START_MS);
        mFixture.fireGiveUp();

        VideoStart start = last();

        assertEquals(VideoStart.OUTCOME_PAUSED, start.outcome);
        assertTrue(start.isReady());
        assertFalse(start.isPlayed());
        assertEquals(3_348, start.totalMs);
        // It got ready: nothing of it was still going
        assertStage(find(start, VideoStarts.STAGE_BUFFERING), VideoStarts.STAGE_BUFFERING, null, 0, 1_107, 3_348);
        assertNull(start.state);
        assertEquals("paused", start.toJson().getString("outcome"));
        assertEquals("suggestion, first of run, TV, paused", start.describe());
        assertNull(mFixture.giveUp);
    }

    /**
     * Paused, then buffering again (e.g. a seek while paused): not ready when its time is up, it's given up
     */
    @Test
    public void aStartPausedThenBufferingAgainIsGivenUp() {
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(900);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.onPrepare();
        mFixture.at(2_000);
        VideoStarts.onPlayerState(true, false);
        mFixture.at(2_500);
        VideoStarts.onPlayerState(false, false);

        giveUp(0);

        assertEquals(VideoStart.OUTCOME_GAVE_UP, last().outcome);
        assertEquals(VideoStarts.MAX_RECORDED_MS, last().totalMs);
    }

    /**
     * Paused a moment while it starts (e.g. prepared paused, then played): it played, timed till then
     */
    @Test
    public void aStartPausedThenPlayedIsPlayed() {
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(900);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.onPrepare();
        mFixture.at(2_000);
        VideoStarts.onFirstFrame();
        VideoStarts.onPlayerState(true, false);
        mFixture.at(5_000);
        VideoStarts.onPlayerState(true, true);
        VideoStarts.onPlaying(true);

        assertEquals(VideoStart.OUTCOME_PLAYED, last().outcome);
        assertEquals(5_000, last().totalMs);
    }

    /**
     * K067TC3S, 2PGGfLc5sq8: given up with its player screen, its request and its n-function load all 5 to 20 times their usual, and
     * nothing said whether the device was starved. One that never played says where it was at; one that played doesn't.
     */
    @Test
    public void aStartThatNeverPlayedHasTheDevicesState() throws Exception {
        mFixture.state = new JSONObject().put("availMemMb", 412).put("lowMemory", true);
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);

        giveUp(0);

        JSONObject json = last().toJson();

        assertEquals(VideoStart.OUTCOME_GAVE_UP, last().outcome);
        assertEquals(412, json.getJSONObject("state").getInt("availMemMb"));
        assertTrue(json.getJSONObject("state").getBoolean("lowMemory"));

        VideoStart played = mFixture.slowStart();

        assertNull(played.state);
        assertFalse(played.toJson().has("state"));
    }

    /**
     * K067TC3S, MqrcTLfOLKo: the run's first video loaded a new player itself for 12 s, and nothing said whether the warm-up had run.
     * Its first start says which warm-ups began before it ended, in its time. One still going then is in the next starts too (see
     * aWarmUpStillGoingEndsInTheNextStart).
     */
    @Test
    public void theRunsFirstStartSaysWhichWarmUpsRan() throws Exception {
        mFixture.warmUps.add(new WarmUps.Run(T0 - 9_400, T0 - 6_100, Arrays.asList(
                new WarmUps.Step("player data", T0 - 9_400, T0 - 6_950, "ready"),
                new WarmUps.Step("poToken", T0 - 6_950, T0 - 6_100, "got"))));
        mFixture.warmUps.add(new WarmUps.Run(T0 + 100, WarmUps.OPEN, Collections.singletonList(
                new WarmUps.Step("player data", T0 + 100, WarmUps.OPEN, null))));
        // After it played: not its
        mFixture.warmUps.add(new WarmUps.Run(T0 + 20_000, WarmUps.OPEN, Collections.emptyList()));

        VideoStart first = mFixture.slowStart();

        assertEquals(2, first.warmUps.size());
        assertEquals(-9_400, first.warmUps.get(0).startMs);
        assertEquals(-6_100, first.warmUps.get(0).endMs);
        assertTrue(first.warmUps.get(1).isOpen());

        JSONObject json = first.toJson();
        JSONObject done = json.getJSONArray("warmUps").getJSONObject(0);
        JSONObject going = json.getJSONArray("warmUps").getJSONObject(1);

        assertEquals(-9_400, done.getLong("startMs"));
        assertEquals(-6_100, done.getLong("endMs"));
        assertEquals("player data", done.getJSONArray("steps").getJSONObject(0).getString("name"));
        assertEquals(-6_950, done.getJSONArray("steps").getJSONObject(0).getLong("endMs"));
        assertEquals("ready", done.getJSONArray("steps").getJSONObject(0).getString("result"));
        assertEquals("got", done.getJSONArray("steps").getJSONObject(1).getString("result"));
        assertEquals(100, going.getLong("startMs"));
        assertFalse(going.has("endMs"));
        assertFalse(going.getJSONArray("steps").getJSONObject(0).has("endMs"));
        assertFalse(going.getJSONArray("steps").getJSONObject(0).has("result"));

    }

    /**
     * Every warm-up had ended by the run's first start's end: the next starts say nothing of them
     */
    @Test
    public void warmUpsThatEndedAreOnlyInTheFirstStart() throws Exception {
        mFixture.warmUps.add(new WarmUps.Run(T0 - 9_400, T0 - 6_100, Collections.singletonList(
                new WarmUps.Step("player data", T0 - 9_400, T0 - 6_950, "ready"))));

        assertEquals(1, mFixture.slowStart().warmUps.size());

        VideoStart next = mFixture.slowStart();

        assertFalse(next.isFirstOfRun);
        assertNull(next.warmUps);
        assertFalse(next.toJson().has("warmUps"));
    }

    /**
     * QJVVSYS7: the run's first start gave up at 15 s, waiting for the warm-up's player preprocess, still going then; when it ended was
     * in no record. The next start has the warm-ups, as they are by its end; the one after, nothing of them.
     */
    @Test
    public void aWarmUpStillGoingEndsInTheNextStart() throws Exception {
        mFixture.warmUps.add(new WarmUps.Run(T0 - 82_000, WarmUps.OPEN, Collections.singletonList(
                new WarmUps.Step("player data", T0 - 82_000, WarmUps.OPEN, null))));

        assertTrue(mFixture.slowStart().warmUps.get(0).isOpen());

        mFixture.warmUps.clear();
        mFixture.warmUps.add(new WarmUps.Run(T0 - 82_000, T0 + 13_000, Collections.singletonList(
                new WarmUps.Step("player data", T0 - 82_000, T0 + 13_000, "ready"))));
        VideoStart next = mFixture.slowStart();

        assertFalse(next.isFirstOfRun);
        assertEquals(13_000, next.warmUps.get(0).endMs);
        assertEquals(13_000, next.toJson().getJSONArray("warmUps").getJSONObject(0).getJSONArray("steps").getJSONObject(0).getLong("endMs"));
        assertNull(mFixture.slowStart().warmUps);
    }

    /**
     * One that never ends isn't in every start: the three after the first at most
     */
    @Test
    public void aWarmUpThatNeverEndsIsFollowedThreeStarts() throws Exception {
        mFixture.warmUps.add(new WarmUps.Run(T0 - 1_000, WarmUps.OPEN, Collections.emptyList()));
        mFixture.slowStart();

        for (int i = 0; i < 3; i++) {
            assertNotNull(mFixture.slowStart().warmUps);
        }

        assertNull(mFixture.slowStart().warmUps);
    }

    /**
     * None ran before the run's first video: it says so, with none
     */
    @Test
    public void theRunsFirstStartWithNoWarmUpHasNone() throws Exception {
        VideoStart first = mFixture.slowStart();

        assertTrue(first.isFirstOfRun);
        assertEquals(0, first.warmUps.size());
        assertEquals(0, first.toJson().getJSONArray("warmUps").length());
    }

    /**
     * No client plays it (a members' video, every client tried in 1.2 s): the start ends there, unplayable, with the fetch's stages, not
     * "left" 9.9 s later with its formats still going
     */
    @Test
    public void aFetchNoClientAnsweredEndsTheStartUnplayable() {
        mFixture.at(0);
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_AUTOPLAY);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.fetchStages = stages(
                stage("fetch", null, 0, 1, 1_200),
                stage("TV attempt", "unplayable UNPLAYABLE members: Join this channel", 1, 1, 1_200),
                stage("request", null, 2, 2, 1_200));
        mFixture.at(1_250);
        VideoStarts.onFormatsFailed(VIDEO_ID, true);

        VideoStart start = last();

        assertEquals(VideoStart.OUTCOME_UNPLAYABLE, start.outcome);
        assertStage(find(start, VideoStarts.STAGE_FORMATS), VideoStarts.STAGE_FORMATS, VideoStarts.DETAIL_FAILED, 0, 0, 1_250);
        assertStage(find(start, "TV attempt"), "TV attempt", "unplayable UNPLAYABLE members: Join this channel", 1, 1, 1_200);

        for (VideoStart.Stage stage : start.stages) {
            assertFalse(stage.name, VideoStarts.DETAIL_GOING.equals(stage.detail));
        }
    }

    /**
     * Another error (e.g. no network) is fetched again: the start goes on
     */
    @Test
    public void aFetchThatFailedOtherwiseGoesOn() {
        mFixture.at(0);
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(800);
        VideoStarts.onFormatsFailed(VIDEO_ID, false);

        assertTrue(mFixture.recorded.isEmpty());
        assertTrue(VideoStarts.snapshot() != null);
    }

    /**
     * 6PYNS53T, 1P5GQ87Z, G58H8T4Y: starts with their first frame up and a full buffer played seconds later, held by auto frame rate's
     * pause setting, and no row said why. The pause is a row of its own, from when it held the playback (asked again, not from then)
     * till it let it go, with how.
     */
    @Test
    public void aStartHeldByTheAfrPauseHasARowOfItsOwn() {
        start(VIDEO_ID);
        mFixture.at(300);
        VideoStarts.onAfrPauseStart(1_500);
        mFixture.at(600);
        VideoStarts.onAfrPauseStart(1_500);
        mFixture.at(900);
        VideoStarts.onFirstFrame();
        mFixture.at(1_800);
        VideoStarts.onAfrPauseEnd("pause over");
        VideoStarts.onPlaying(true);

        VideoStart start = last();
        VideoStart.Stage pause = find(start, VideoStarts.STAGE_AFR_PAUSE);

        assertEquals(1_800, start.totalMs);
        assertStage(pause, VideoStarts.STAGE_AFR_PAUSE, "setting 1.50 s, pause over", 1, 300, 1_800);
        assertEquals(VideoStart.Category.MODE_SWITCH, pause.getCategory());
    }

    /**
     * Left while the pause still held it: the row goes on to the end, still going
     */
    @Test
    public void anAfrPauseHoldingTheStartWhenItsLeftIsStillGoing() {
        start(VIDEO_ID);
        mFixture.at(300);
        VideoStarts.onAfrPauseStart(5_000);
        mFixture.at(4_000);
        VideoStarts.abandon(VideoStart.OUTCOME_LEFT);

        assertStage(find(last(), VideoStarts.STAGE_AFR_PAUSE), VideoStarts.STAGE_AFR_PAUSE, "setting 5.00 s, " + VideoStarts.DETAIL_GOING, 1,
                300, 4_000);
    }

    /**
     * AX3FKJJ1 12-06 07:27 and 08:12: the first frame up, 2.7-2.8 s more before it played, and no row said why. What the player's check
     * to start said while it waited is a row from the first frame, without how long ago it was, till the check said start: what held it
     * from there (e.g. the AFR pause) wasn't the load control.
     */
    @Test
    public void aStartWaitingAfterItsFirstFrameSaysWhatThePlayersCheckSaid() {
        String[] check = {null};
        VideoStarts.sStartCheck = () -> check[0];
        start(VIDEO_ID);
        mFixture.at(1_000);
        VideoStarts.onFirstFrame();
        check[0] = "no start: buffered 1.20 s of 2.50 s needed, loading, not ready: video, 0.30 s ago";
        mFixture.at(1_250);
        mFixture.fireStartCheckPoll();
        check[0] = "start: buffered 2.60 s of 2.50 s needed, loading, 0.10 s ago";
        mFixture.at(2_750);
        mFixture.fireStartCheckPoll();
        mFixture.at(3_400);
        VideoStarts.onPlaying(true);

        VideoStart.Stage stage = find(last(), VideoStarts.STAGE_START_CHECK);

        assertStage(stage, VideoStarts.STAGE_START_CHECK, "no start: buffered 1.20 s of 2.50 s needed, loading, not ready: video", 1,
                1_000, 2_750);
        assertEquals(VideoStart.Category.WAIT, stage.getCategory());
        // Played: not polled anymore
        assertNull(mFixture.startCheckPoll);
    }

    /**
     * The check said start, then no again (e.g. a renderer not ready after all): the row goes on to the play, with what it said last
     */
    @Test
    public void aStartCheckThatSaysNoAgainGoesOnTillThePlay() {
        String[] check = {null};
        VideoStarts.sStartCheck = () -> check[0];
        start(VIDEO_ID);
        mFixture.at(1_000);
        VideoStarts.onFirstFrame();
        check[0] = "no start: buffered 1.20 s of 2.50 s needed, loading, 0.05 s ago";
        mFixture.at(1_250);
        mFixture.fireStartCheckPoll();
        check[0] = "start: buffered 2.60 s of 2.50 s needed, loading, 0.05 s ago";
        mFixture.at(1_500);
        mFixture.fireStartCheckPoll();
        check[0] = "no start: buffered 2.60 s of 2.50 s needed, not loading, not ready: audio, 0.05 s ago";
        mFixture.at(1_750);
        mFixture.fireStartCheckPoll();
        mFixture.at(2_600);
        VideoStarts.onPlaying(true);

        assertStage(find(last(), VideoStarts.STAGE_START_CHECK), VideoStarts.STAGE_START_CHECK,
                "no start: buffered 2.60 s of 2.50 s needed, not loading, not ready: audio", 1, 1_000, 2_600);
    }

    /**
     * RFH1606Q mJMDps9ubhE: 33 s buffered and its first frame up, it didn't play. Left before a poll looked, what the check says then is
     * the row's, till the end.
     */
    @Test
    public void aStartLeftWaitingAfterItsFirstFrameSaysWhatTheCheckSaysThen() {
        VideoStarts.sStartCheck = () -> "no start: buffered 33.00 s of 2.50 s needed, not loading, not ready: video, 1.10 s ago";
        start(VIDEO_ID);
        mFixture.at(1_000);
        VideoStarts.onFirstFrame();
        mFixture.at(4_000);
        VideoStarts.abandon(VideoStart.OUTCOME_LEFT);

        assertStage(find(last(), VideoStarts.STAGE_START_CHECK), VideoStarts.STAGE_START_CHECK,
                "no start: buffered 33.00 s of 2.50 s needed, not loading, not ready: video", 1, 1_000, 4_000);
        assertNull(mFixture.startCheckPoll);
    }

    /**
     * 4S30S8TQ: a heap of 229-246 MB where the same box had 16-50 MB before, its starts slow, and the ones that played said nothing of
     * it. One that played STATE_PLAYED_MIN_MS or more after the user's action says where the device was at, as one that never played
     * does; a quicker one doesn't.
     */
    @Test
    public void aSlowStartThatPlayedHasTheDevicesState() throws Exception {
        mFixture.state = new JSONObject().put("availMemMb", 238);

        play(VIDEO_ID, VideoStarts.STATE_PLAYED_MIN_MS);

        assertEquals(VideoStart.OUTCOME_PLAYED, last().outcome);
        assertEquals(238, last().toJson().getJSONObject("state").getInt("availMemMb"));

        play("quick", VideoStarts.STATE_PLAYED_MIN_MS - 1);

        assertEquals(VideoStart.OUTCOME_PLAYED, last().outcome);
        assertNull(last().state);
    }

    /**
     * KZT4NKF7: a heap at 277 then 374 of 384 MB, told only by the stalls before and after a video that played. While the heap holds
     * a lot, a start that played at once says where the device was at too, so the starts of a process date its heap; a look at one
     * while it goes on doesn't ask.
     */
    @Test
    public void aStartWithAHighHeapHasTheDevicesState() throws Exception {
        mFixture.state = new JSONObject().put("heapUsedMb", 277).put("heap", new JSONObject().put("bufferMb", 12));
        mFixture.isHeapHigh = true;
        start(VIDEO_ID);

        assertNull(VideoStarts.snapshot().state);

        mFixture.at(1_000);
        VideoStarts.onFirstFrame();
        VideoStarts.onPlaying(true);

        assertEquals(VideoStart.OUTCOME_PLAYED, last().outcome);
        assertEquals(12, last().toJson().getJSONObject("state").getJSONObject("heap").getInt("bufferMb"));

        mFixture.isHeapHigh = false;
        play("quick", 1_000);

        assertNull(last().state);
    }

    /**
     * A82ZMX0Z: the process restarted three times, 13-34 s after the user left a video, and nothing said why. The run's first start
     * says how the process before ended; a look at it while it goes on doesn't ask, nor do the next starts.
     */
    @Test
    public void theRunsFirstStartSaysHowTheProcessBeforeEnded() throws Exception {
        int[] reads = {0};
        JSONObject exit = new JSONObject().put("reason", "user_requested").put("agoMs", 34_000);
        VideoStarts.sPreviousExit = () -> {
            reads[0]++;
            return exit;
        };
        start(VIDEO_ID);

        assertNull(VideoStarts.snapshot().previousExit);
        assertEquals(0, reads[0]);

        mFixture.at(1_000);
        VideoStarts.onFirstFrame();
        VideoStarts.onPlaying(true);

        VideoStart first = last();

        assertTrue(first.isFirstOfRun);
        assertEquals("user_requested", first.toJson().getJSONObject("previousExit").getString("reason"));
        assertEquals(34_000, first.previousExit.getLong("agoMs"));

        play("next", 1_000);

        VideoStart next = last();

        assertFalse(next.isFirstOfRun);
        assertNull(next.previousExit);
        assertFalse(next.toJson().has("previousExit"));
        assertEquals(1, reads[0]);
    }

    /**
     * Reading it failed: the start is recorded without it
     */
    @Test
    public void aPreviousExitThatCantBeReadIsLeftOut() {
        VideoStarts.sPreviousExit = () -> {
            throw new IllegalStateException("binder");
        };

        play(VIDEO_ID, 1_000);

        assertEquals(1, mFixture.recorded.size());
        assertTrue(last().isFirstOfRun);
        assertNull(last().previousExit);
    }

    /**
     * Q9Z128AF, MGVXCBXR: the video decoder's init took 0.56-1.9 s on 40 of 77 starts, and its one figure didn't say which call waited.
     * Its row says the create, configure and start times of the video's last init. Times that don't add up to this init's are another
     * init's (one made since): the name alone.
     */
    @Test
    public void theVideoDecoderSaysWhichOfItsCallsTookTheTime() {
        int[] trackTypes = {-1};
        VideoStarts.sCodecInit = trackType -> {
            trackTypes[0] = trackType;
            return new long[]{36, 512, 12};
        };
        start(VIDEO_ID);
        mFixture.at(1_560);
        VideoStarts.onDecoder(true, "OMX.amlogic.vp9.decoder.awesome2", 560);
        mFixture.at(1_600);
        VideoStarts.onFirstFrame();
        VideoStarts.onPlaying(true);

        assertStage(find(last(), VideoStarts.STAGE_VIDEO_DECODER), VideoStarts.STAGE_VIDEO_DECODER,
                "OMX.amlogic.vp9.decoder.awesome2, create 36 ms, configure 512 ms, start 12 ms", 1, 1_000, 1_560);
        assertEquals(C.TRACK_TYPE_VIDEO, trackTypes[0]);

        start("next");
        mFixture.at(1_040);
        VideoStarts.onDecoder(true, "OMX.Nvidia.vp9.decode", 40);
        mFixture.at(1_100);
        VideoStarts.onFirstFrame();
        VideoStarts.onPlaying(true);

        assertStage(find(last(), VideoStarts.STAGE_VIDEO_DECODER), VideoStarts.STAGE_VIDEO_DECODER, "OMX.Nvidia.vp9.decode", 1, 1_000,
                1_040);
    }

    /**
     * YB67TAES #3: a reload's kept AV1 decoder took 16 buffers and showed nothing for 10 s. "video decoder kept" was told with the
     * first frame, so that start had no row for it. Told from when the decoder the player had was given the source's format.
     */
    @Test
    public void aKeptDecoderThatShowsNothingIsTold() {
        start(VIDEO_ID);
        mFixture.at(1_700);
        VideoStarts.onVideoFormat("OMX.MS.AV1.Decoder");
        mFixture.at(10_200);
        VideoStarts.abandon(VideoStart.OUTCOME_LEFT);

        VideoStart.Stage kept = find(last(), VideoStarts.STAGE_DECODER_KEPT);
        assertStage(kept, VideoStarts.STAGE_DECODER_KEPT, "OMX.MS.AV1.Decoder, no frame yet", 1, 1_700, 1_700);
        assertEquals(VideoStart.Category.MARK, kept.getCategory());
    }

    /**
     * One that shows its frame says when it was given the format, and which decoder it is
     */
    @Test
    public void aKeptDecodersFirstFrameSaysWhenItWasKept() {
        start(VIDEO_ID);
        mFixture.at(300);
        VideoStarts.onVideoFormat("OMX.Nvidia.h264.decode");
        // Told again (e.g. the format again): the first time stands
        mFixture.at(500);
        VideoStarts.onVideoFormat("OMX.Nvidia.h264.decode");
        mFixture.at(900);
        VideoStarts.onFirstFrame(new VideoStarts.FirstFrame(0, "1920x1080 avc1 30fps", 4_000, 0, -1));
        VideoStarts.onPlaying(true);

        assertStage(find(last(), VideoStarts.STAGE_DECODER_KEPT), VideoStarts.STAGE_DECODER_KEPT, "OMX.Nvidia.h264.decode", 1, 300, 300);
        assertNull(find(last(), VideoStarts.STAGE_VIDEO_DECODER));
    }

    /**
     * Nothing told of the format (or the player had no decoder then): at its first frame, as before
     */
    @Test
    public void aDecoderKeptWithNothingToldIsToldAtItsFirstFrame() {
        start(VIDEO_ID);
        mFixture.at(300);
        VideoStarts.onVideoFormat(null);
        mFixture.at(900);
        VideoStarts.onFirstFrame(new VideoStarts.FirstFrame(0, "1920x1080 avc1 30fps", 4_000, 0, -1));
        VideoStarts.onPlaying(true);

        assertStage(find(last(), VideoStarts.STAGE_DECODER_KEPT), VideoStarts.STAGE_DECODER_KEPT, null, 1, 900, 900);
    }

    /**
     * The decoder it had couldn't take the format, and another was made: not kept
     */
    @Test
    public void aDecoderMadeAfterTheFormatIsNotKept() {
        VideoStarts.sCodecInit = trackType -> null;
        start(VIDEO_ID);
        mFixture.at(300);
        VideoStarts.onVideoFormat("OMX.Nvidia.h264.decode");
        mFixture.at(700);
        VideoStarts.onDecoder(true, "OMX.Nvidia.vp9.decode", 380);
        mFixture.at(900);
        VideoStarts.onFirstFrame(new VideoStarts.FirstFrame(0, "1920x1080 vp09 30fps", 4_000, 0, -1));
        VideoStarts.onPlaying(true);

        assertNull(find(last(), VideoStarts.STAGE_DECODER_KEPT));
        assertNotNull(find(last(), VideoStarts.STAGE_VIDEO_DECODER));
    }

    /**
     * YB67TAES 03:46:19: a suggestion's 2963 ms start had 1178 ms before its formats were asked for, with no row
     */
    @Test
    public void aStartWithThePlayerUpSaysHowLongBeforeItsFormatsWereAskedFor() {
        mFixture.at(0);
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_SUGGESTION);
        mFixture.at(1_178);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(2_400);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.onPrepare();
        mFixture.at(2_963);
        VideoStarts.onFirstFrame();
        VideoStarts.onPlaying(true);

        VideoStart.Stage before = find(last(), VideoStarts.STAGE_BEFORE_FORMATS);
        assertStage(before, VideoStarts.STAGE_BEFORE_FORMATS, null, 0, 0, 1_178);
        assertEquals(VideoStart.Category.APP, before.getCategory());
    }

    /**
     * Asked for while the player screen opens, the time is that stage's; asked for again (another client), it's the first that counts;
     * and under BEFORE_FORMATS_MIN_MS it isn't told
     */
    @Test
    public void formatsAskedForInAStageOrAtOnceHaveNoRowBefore() {
        mFixture.at(0);
        VideoStarts.start(VIDEO_ID, VideoStart.TRIGGER_OPEN);
        VideoStarts.onEngineWait(VIDEO_ID);
        mFixture.at(400);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(900);
        VideoStarts.onEngineInitialized();
        mFixture.at(1_400);
        VideoStarts.onFetch(VIDEO_ID);
        mFixture.at(1_800);
        VideoStarts.onFormats(VIDEO_ID, "TV");
        VideoStarts.onPrepare();
        mFixture.at(2_300);
        VideoStarts.onFirstFrame();
        VideoStarts.onPlaying(true);

        assertNull(find(last(), VideoStarts.STAGE_BEFORE_FORMATS));

        mFixture.at(20_000);
        VideoStarts.start("next", VideoStart.TRIGGER_NEXT);
        mFixture.at(20_000 + VideoStarts.BEFORE_FORMATS_MIN_MS - 1);
        VideoStarts.onFetch("next");
        VideoStarts.onFormats("next", "TV");
        VideoStarts.onPrepare();
        mFixture.at(20_700);
        VideoStarts.onFirstFrame();
        VideoStarts.onPlaying(true);

        assertEquals("next", last().videoId);
        assertNull(find(last(), VideoStarts.STAGE_BEFORE_FORMATS));
    }

    /**
     * KWBGDHPX 12-15 09:29:14: the first start after an update took 21.5 s (4.9 s parsing a 31 KB answer, its code not compiled yet),
     * and nothing marked it as that one. The first start recorded since an install or an update says so; one looked at while it goes
     * on doesn't take the mark, and the next ones have none.
     */
    @Test
    public void theFirstStartRecordedAfterAnUpdateSaysSo() throws Exception {
        JSONObject[] update = {new JSONObject().put("kind", "update").put("agoMs", 41_000)};
        VideoStarts.sAfterUpdate = () -> {
            JSONObject result = update[0];
            update[0] = null;
            return result;
        };
        start(VIDEO_ID);
        mFixture.at(4_000);

        assertNull(VideoStarts.snapshot().afterUpdate);

        mFixture.at(9_000);
        VideoStarts.onFirstFrame();
        VideoStarts.onPlaying(true);
        VideoStart first = last();

        assertEquals("update", first.afterUpdate.getString("kind"));
        assertEquals(41_000, first.toJson().getJSONObject("afterUpdate").getLong("agoMs"));
        assertTrue(first.describe(), first.describe().contains(", first after update"));

        play("next", 900);

        assertNull(last().afterUpdate);
        assertFalse(last().toJson().has("afterUpdate"));
        assertFalse(last().describe(), last().describe().contains("first after"));
    }

    private VideoStart last() {
        return mFixture.recorded.get(mFixture.recorded.size() - 1);
    }

    private static VideoStart.Stage find(VideoStart start, String name) {
        for (VideoStart.Stage stage : start.stages) {
            if (stage.name.equals(name)) {
                return stage;
            }
        }

        return null;
    }

    private static void assertStage(VideoStart.Stage stage, String name, String detail, int depth, long startMs, long endMs) {
        assertEquals(name, stage.name);
        assertEquals(name, detail, stage.detail);
        assertEquals(name, depth, stage.depth);
        assertEquals(name, startMs, stage.startMs);
        assertEquals(name, endMs, stage.endMs);
    }
}
