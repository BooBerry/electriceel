package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.content.Context;
import android.net.Uri;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.source.chunk.Chunk;
import com.google.android.exoplayer2.upstream.DataSource;
import com.google.android.exoplayer2.upstream.DataSpec;
import com.google.android.exoplayer2.upstream.Loader;
import com.google.android.exoplayer2.upstream.TransferListener;
import com.google.android.exoplayer2.util.MimeTypes;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.ExoFormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TrackSelectorManager;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.MediaTrack;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.youtubeapi.videoinfo.V2.ClientAttempts;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class FormatAttemptsTest {
    private static final FormatItem VP9_4K = ExoFormatItem.fromVideoSpec("3840,2160,60,vp9", false);
    private static final FormatItem AVC_FHD = ExoFormatItem.fromVideoSpec("1920,1080,30,avc", false);
    @Rule
    public TemporaryFolder mFolder = new TemporaryFolder();
    private PlayerFailureLog mLog;
    private int mSavedEngine;

    @Before
    public void setUp() {
        mLog = PlayerFailureLog.useForTesting(mFolder.getRoot());
        FormatAttempts.resetForTesting();
        // Cronet can't load under Robolectric
        mSavedEngine = PlayerTweaksData.instance(getContext()).getPlayerDataSource();
        PlayerTweaksData.instance(getContext()).setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP);
    }

    @After
    public void tearDown() {
        FormatAttempts.sClock = System::currentTimeMillis;
        FormatAttempts.resetForTesting();
        PlaybackSpeed.resetForTesting();
        PlayerFailureLog.useForTesting(null);
        PlayerTweaksData.instance(getContext()).setPlayerDataSource(mSavedEngine);
    }

    /**
     * The fix's fallback is tried after the failure is recorded: the failure still ends with it
     */
    /**
     * Which track ran out and how fast it loads lately, not over all the format played. Of the format tried.
     */
    @Test
    public void aLongStallSaysWhatItCameFrom() throws Exception {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onLoad(100_000_000, 1_000, true, false, 60_000); // fast, long ago
        now[0] += 40_000;
        FormatAttempts.onLoad(1_000_000, 4_000, false, true, 70_000); // 2,000 kbps
        now[0] += 5_000;
        FormatAttempts.onLoad(1_000_000, 4_000, true, false, 65_000);
        now[0] += 7_000;

        PlayerFailure failure = PlayerFailure.create(getContext(), PlayerFailure.KIND_STALL);
        FormatAttempts.addStallDetails(failure, 64_000);
        failure.record();

        org.json.JSONObject details = mLog.readAll().get(0).getJSONObject("details");
        assertEquals(1_000, details.getLong("videoLoadedAheadMs"));
        assertEquals(6_000, details.getLong("audioLoadedAheadMs"));
        assertEquals(7_000, details.getLong("videoLoadAgoMs"));
        assertEquals(12_000, details.getLong("audioLoadAgoMs"));
        assertEquals(2_000, details.getLong("recentThroughputKbps"));
    }

    /**
     * The attempt switched from, as the user left it: its drops and time played, and why the next began (see
     * ErrorFixerController#recordLeftCodecDrops)
     */
    @Test
    public void theAttemptLeftTellsItsDropsAndWhyItWasLeft() throws Exception {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        FormatAttempts.onNewVideo(getContext(), "yVs-o0sfXp4");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onPlaying(true);
        now[0] += 13_000;
        FormatAttempts.onDroppedFrames(168);

        assertEquals(null, FormatAttempts.getLeft());

        FormatAttempts.onSelected(FormatAttempts.REASON_USER_SELECTED);
        FormatAttempts.onTracks(AVC_FHD, FormatItem.AUDIO_HQ_MP4A);

        FormatAttempts.Left left = FormatAttempts.getLeft();
        assertEquals(168, left.droppedFrames);
        assertEquals(13_000, left.playedMs);
        assertEquals(FormatAttempts.REASON_USER_SELECTED, left.nextReason);
    }

    /**
     * The tracks didn't tell the video (C4JB8CZX: a VISIONOS DASH play recorded "video -" next to its VP9 decoder): the decoder's input
     * format is the one reported, and a track change that still tells none isn't another attempt
     */
    @Test
    public void aVideoTheTracksDidntTellIsTheDecoders() throws Exception {
        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onTracks(null, FormatItem.AUDIO_HQ_MP4A);

        FormatAttempts.onVideoFormat(com.google.android.exoplayer2.Format.createVideoSampleFormat(null, "video/x-vnd.on2.vp9", "vp9",
                1_400_000, -1, 1280, 720, 60f, null, null));
        FormatAttempts.onTracks(null, FormatItem.AUDIO_HQ_MP4A);

        failure("video").record();

        org.json.JSONObject formats = mLog.readAll().get(0).getJSONObject("formats");
        assertEquals(1, formats.getJSONArray("attempted").length());
        assertEquals("1280x720 vp9 60fps", formats.getJSONArray("attempted").getJSONObject(0).getString("video"));
    }

    /**
     * A crawling response ended for the rest to be asked for again (see CrawlCutDataSource): counted on the attempt, and a stall in the 2
     * minutes after it tells it, with its server's number as the attempt's hosts
     */
    /**
     * C07Y4AGE #1: the video crawled at 380 kbps and the audio at 69 kbps, both cut on a line proven at 4364 kbps for a 4341 kbps
     * format, and it was lowered to 720p. A crawl the line has proven it beats is its servers', not the line's.
     */
    @Test
    public void aCrawlOnALineProvenFastEnoughIsntTheLines() {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        FormatAttempts.onNewVideo(getContext(), "jWdSvklfZxU");
        FormatAttempts.onTracks(videoOfBitrate(4_341_000), FormatItem.AUDIO_HQ_MP4A);

        assertFalse(FormatAttempts.isCrawlBeatenByLine());

        FormatAttempts.onCrawlCut("video chunk", 380, 4_364, "rr8---sn-test.googlevideo.com", null);
        assertTrue(FormatAttempts.isCrawlBeatenByLine());

        // One cut on a line slower than the format: the line's
        FormatAttempts.onCrawlCut("audio chunk", 69, 3_000, "r5---sn-test.googlevideo.com", null);
        assertFalse(FormatAttempts.isCrawlBeatenByLine());
    }

    /**
     * WJTBS6E6 #2, #4: 4K starts whose first video chunk read at 5.6 and 3.75 Mbps on one server, on a line that had carried 26-46 Mbps
     * hours before, which the crawl cuts' 10-minute line speed no longer knew. The line's speed is kept for hours, as a median.
     */
    @Test
    public void aCrawlOnALineProvenHoursAgoIsTheServers() {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        FormatAttempts.onNewVideo(getContext(), "fL2jPDkS8eY");
        FormatAttempts.onTracks(videoOfBitrate(17_800_000), FormatItem.AUDIO_HQ_MP4A);

        assertEquals(-1, FormatAttempts.getProvenLineKbps());
        assertFalse(FormatAttempts.isReadCrawlOnProvenLine(5_600));

        FormatAttempts.onLineResponse(4_000_000, 1_000); // 32 Mbps
        FormatAttempts.onLineResponse(4_000_000, 700); // 45.7 Mbps
        FormatAttempts.onLineResponse(4_000_000, 1_200); // 26.7 Mbps
        now[0] += 3 * 60 * 60_000;

        assertEquals(32_000, FormatAttempts.getProvenLineKbps());
        // Slower than the format plays and a quarter of the line: its server's
        assertTrue(FormatAttempts.isReadCrawlOnProvenLine(5_600));
        // DC36KVQY #1: faster than the format plays, it keeps up
        assertFalse(FormatAttempts.isReadCrawlOnProvenLine(18_000));
        // Slower than the format, but not a quarter of the line: the line's moment
        assertFalse(FormatAttempts.isReadCrawlOnProvenLine(9_000));

        now[0] += FormatAttempts.PROVEN_LINE_MEMORY_MS;
        assertEquals(-1, FormatAttempts.getProvenLineKbps());
        assertFalse(FormatAttempts.isReadCrawlOnProvenLine(5_600));
    }

    /**
     * PEXQ65WF #12: a live 1080p60 declared at 2056 kbps had run 11.2 Mbps. What a format's segments came at in the video is kept for
     * a raise to it (see ErrorFixerController#checkRaise).
     */
    @Test
    public void whatAFormatRanAtIsKept() {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        FormatItem declared = videoOfBitrate(2_056_000);
        FormatAttempts.onNewVideo(getContext(), "BIFnufgjCzg");
        FormatAttempts.onTracks(declared, FormatItem.AUDIO_HQ_MP4A);

        assertEquals(-1, FormatAttempts.getShownKbps(declared));

        // 14 MB of video holding 10 s of it: 11.2 Mbps
        FormatAttempts.onLoad(7_000_000, 900, true, false, 0, 5_000, true);
        now[0] += 1_000;
        FormatAttempts.onLoad(7_000_000, 900, true, false, 5_000, 10_000, true);

        assertEquals(11_200, FormatAttempts.getShownKbps(declared));
    }

    @Test
    public void aCrawlCutIsCountedAndToldToAStallAfterIt() throws Exception {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        FormatAttempts.onNewVideo(getContext(), "Wr4er9npv5c");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onRequest("rr1---sn-test.googlevideo.com");
        FormatAttempts.onRequest("rr3---sn-test.googlevideo.com");

        FormatAttempts.onCrawlCut("video chunk", 240, 43_617, "rr3---sn-test.googlevideo.com", null);
        now[0] += 30_000;
        Video video = new Video();
        video.videoId = "Wr4er9npv5c";
        PlayerFailure failure = PlayerFailure.create(getContext(), PlayerFailure.KIND_STALL).video(video);
        FormatAttempts.addStallDetails(failure, 64_000);
        failure.record();

        JSONObject event = mLog.readAll().get(0);
        JSONObject cut = event.getJSONObject("details").getJSONArray("crawlCuts").getJSONObject(0);
        assertEquals("video chunk", cut.getString("load"));
        assertEquals(30_000, cut.getLong("agoMs"));
        assertEquals(240, cut.getLong("kbps"));
        assertEquals(43_617, cut.getLong("provenKbps"));
        assertEquals(2, cut.getInt("server"));
        // It did nothing of the stream's session
        assertFalse(cut.has("sessionRenewal"));
        assertEquals(1, event.getJSONObject("formats").getJSONArray("attempted").getJSONObject(0).getInt("crawlCuts"));

        // Over 2 minutes before: not the stall's
        now[0] += 2 * 60_000;
        PlayerFailure later = PlayerFailure.create(getContext(), PlayerFailure.KIND_STALL);
        FormatAttempts.addStallDetails(later, 64_000);
        later.record();
        assertFalse(mLog.readAll().get(1).getJSONObject("details").has("crawlCuts"));
    }

    /**
     * Nothing known yet isn't a buffer of 0
     */
    @Test
    public void aLongStallBeforeAnySegmentSaysNothingOfTheBuffers() throws Exception {
        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);

        PlayerFailure failure = PlayerFailure.create(getContext(), PlayerFailure.KIND_STALL);
        FormatAttempts.addStallDetails(failure, 64_000);
        failure.record();

        org.json.JSONObject details = mLog.readAll().get(0).getJSONObject("details");
        assertTrue(details.isNull("videoLoadedAheadMs"));
        assertTrue(details.isNull("audioLoadedAheadMs"));
        assertTrue(details.isNull("recentThroughputKbps"));
    }

    /**
     * VP4G86E9 #1: reported silent, then the sound came back. Its failure tells how long it had played by then, as the formats
     * written after it are its own (see PlayerFailureLog#mergeFormats).
     */
    @Test
    public void theSoundComingBackIsTheFailedAttempts() throws Exception {
        FormatAttempts.onNewVideo(getContext(), "oL_NZPsIf0c");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onStreamFailed(false);
        failure("oL_NZPsIf0c").record();

        FormatAttempts.onSoundBack(25_300);
        FormatAttempts.onSoundBack(40_000); // once
        FormatAttempts.end(getContext());

        JSONObject attempt = mLog.readAll().get(0).getJSONObject("formats").getJSONArray("attempted").getJSONObject(0);

        assertEquals(25_300, attempt.getLong("soundBackMs"));
        assertEquals(FormatAttempts.STATUS_FAILED, attempt.getString("audioStatus"));
    }

    /**
     * 0HCC641V: a 50 fps format's drops at 1.5x are 75 frames a second's. An attempt says how long it played at each speed, the time
     * going on at the speed it plays at now.
     */
    @Test
    public void anAttemptSaysHowLongItPlayedAtEachSpeed() throws Exception {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        FormatAttempts.onNewVideo(getContext(), "-LPIayq78Zw");
        FormatAttempts.onTracks(AVC_FHD, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onPlaying(true);
        now[0] += 4_000;
        PlaybackSpeed.onChanged(1.5f);
        now[0] += 10_000;
        FormatAttempts.onPlaying(false);
        // Not playing: nothing more at any speed
        now[0] += 5_000;
        PlaybackSpeed.onChanged(1.25f);
        FormatAttempts.onPlaying(true);
        now[0] += 2_000;
        failure("-LPIayq78Zw").record();

        JSONObject attempt = mLog.readAll().get(0).getJSONObject("formats").getJSONArray("attempted").getJSONObject(0);
        JSONArray speeds = attempt.getJSONArray("speeds");

        assertEquals(16_000, attempt.getLong("playedMs"));
        assertEquals(3, speeds.length());
        assertEquals(1.0, speeds.getJSONObject(0).getDouble("speed"), 0);
        assertEquals(4_000, speeds.getJSONObject(0).getLong("playedMs"));
        assertEquals(1.5, speeds.getJSONObject(1).getDouble("speed"), 0);
        assertEquals(10_000, speeds.getJSONObject(1).getLong("playedMs"));
        assertEquals(1.25, speeds.getJSONObject(2).getDouble("speed"), 0);
        assertEquals(2_000, speeds.getJSONObject(2).getLong("playedMs"));
    }

    /**
     * 0HCC641V #1, #2: AV1 to AVC with no failure nor command before it read as a guess. The user's pick in the quality menu, and the
     * app's for the speed, say so; a reason told long before the tracks change, or a pick of the formats playing, isn't the next one's.
     */
    @Test
    public void otherFormatsPickedSayWhoPickedThem() throws Exception {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        FormatAttempts.onNewVideo(getContext(), "nnwnqpQ_Gho");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onSelected(FormatAttempts.REASON_USER_SELECTED);
        FormatAttempts.onTracks(AVC_FHD, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onSelected(FormatAttempts.REASON_SPEED_CODEC);
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onSelected(FormatAttempts.REASON_USER_SELECTED);
        now[0] += 60_000;
        FormatAttempts.onTracks(AVC_FHD, FormatItem.AUDIO_HQ_MP4A);
        failure("nnwnqpQ_Gho").record();

        JSONArray attempted = mLog.readAll().get(0).getJSONObject("formats").getJSONArray("attempted");

        assertEquals(FormatAttempts.REASON_FIRST, attempted.getJSONObject(0).getString("reason"));
        assertEquals(FormatAttempts.REASON_USER_SELECTED, attempted.getJSONObject(1).getString("reason"));
        assertEquals(FormatAttempts.REASON_SPEED_CODEC, attempted.getJSONObject(2).getString("reason"));
        assertEquals(FormatAttempts.REASON_FORMATS_CHANGED, attempted.getJSONObject(3).getString("reason"));
    }

    /**
     * WFPW879H #11: reported at 8 s, it went on, then stalled 17 s till it was left. The failure's formats tell what came after it
     * too, not only how it was when it failed.
     */
    @Test
    public void whatAFailedAttemptPlayedAndStalledAfterItsFailureIsWritten() throws Exception {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        FormatAttempts.onNewVideo(getContext(), "9TJXo63g6JA");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onVideoRendered();
        FormatAttempts.onPlaying(true);
        now[0] += 8_000;
        FormatAttempts.onStreamFailed(true);
        failure("9TJXo63g6JA").record();

        now[0] += 16_000;
        FormatAttempts.onBuffering();
        now[0] += 17_000;
        FormatAttempts.end(getContext());

        JSONObject attempt = mLog.readAll().get(0).getJSONObject("formats").getJSONArray("attempted").getJSONObject(0);

        assertEquals(24_000, attempt.getLong("playedMs"));
        assertEquals(1, attempt.getInt("stalls"));
        assertEquals(17_000, attempt.getLong("stallMs"));
    }

    /**
     * Played on to the end without a pause: its time played since the failure is written too
     */
    @Test
    public void aFailedAttemptStillPlayingAtTheEndIsWritten() throws Exception {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        FormatAttempts.onNewVideo(getContext(), "4-jgd_sKlFo");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onVideoRendered();
        FormatAttempts.onPlaying(true);
        now[0] += 8_000;
        FormatAttempts.onStreamFailed(true);
        failure("4-jgd_sKlFo").record();

        now[0] += 1_992_000;
        FormatAttempts.end(getContext());

        JSONObject attempt = mLog.readAll().get(0).getJSONObject("formats").getJSONArray("attempted").getJSONObject(0);

        assertEquals(2_000_000, attempt.getLong("playedMs"));
    }

    /**
     * Never silent, or silent to its end: nothing to tell
     */
    @Test
    public void anAttemptWhoseSoundDidntComeBackHasNoTime() throws Exception {
        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        failure("video").record();
        FormatAttempts.end(getContext());

        assertFalse(mLog.readAll().get(0).getJSONObject("formats").getJSONArray("attempted").getJSONObject(0).has("soundBackMs"));
    }

    @Test
    public void aFailureEndsWithTheLastFormatTried() throws Exception {
        FormatAttempts.onNewVideo(getContext(), "first");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_51_EC3);
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_51_EC3); // the same again: not another attempt
        failure("first").record();

        // The fallback, then another video
        FormatAttempts.onTracks(AVC_FHD, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onNewVideo(getContext(), "second");

        List<JSONObject> events = mLog.readAll();

        assertEquals(1, events.size());

        JSONObject formats = events.get(0).getJSONObject("formats");
        JSONArray attempted = formats.getJSONArray("attempted");

        assertEquals(2, attempted.length());
        assertEquals(PlayerFailure.describeVideo(VP9_4K), attempted.getJSONObject(0).getString("video"));
        assertEquals(PlayerFailure.describeVideo(AVC_FHD), attempted.getJSONObject(1).getString("video"));
        assertEquals(attempted.getJSONObject(1).toString(), formats.getJSONObject("final").toString());
        assertNotNull(formats.getJSONObject("requested"));

        // Where the device was at: its memory, network and display
        JSONObject state = events.get(0).getJSONObject("state");
        assertTrue(state.has("heapMaxMb"));
        assertTrue(state.has("network"));
        assertTrue(state.has("displayMode"));
    }

    /**
     * The same format reloaded after a stall: which servers each try's segments were asked of, by number. A try's first requests
     * come before its tracks are known: they're its own, not the try's before.
     */
    @Test
    public void eachAttemptSaysWhichServersItsSegmentsCameFrom() throws Exception {
        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onPrepare();
        FormatAttempts.onRequest("rr1---sn-a.googlevideo.com"); // before the tracks are known
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onRequest("rr1---sn-a.googlevideo.com");
        failure("video").record();

        // The reload's source, from another server
        FormatAttempts.onPrepare();
        FormatAttempts.onRequest("rr4---sn-b.googlevideo.com");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onRequest("rr1---sn-a.googlevideo.com"); // the first one again: its number again
        FormatAttempts.end(getContext());

        JSONObject event = mLog.readAll().get(0);
        JSONArray attempted = event.getJSONObject("formats").getJSONArray("attempted");

        assertEquals(2, attempted.length());
        assertEquals("[1]", attempted.getJSONObject(0).getJSONArray("hosts").toString());
        assertEquals("[2,1]", attempted.getJSONObject(1).getJSONArray("hosts").toString());
        // Their numbers only
        assertFalse(event.toString().contains("googlevideo"));
    }

    /**
     * FE3H8Z7Z: a start left before it played is written up once its video ended here. Its servers keep their numbers till the next
     * video asks its own first.
     */
    @Test
    public void aLeftVideosServersKeepTheirNumbersTillTheNextOnesFirstRequest() throws Exception {
        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onPrepare();
        FormatAttempts.onRequest("rr1---sn-a.googlevideo.com");
        FormatAttempts.onRequest("r3---sn-b.googlevideo.com");
        FormatAttempts.end(getContext());

        assertEquals(1, FormatAttempts.getHostNumber("rr1---sn-a.googlevideo.com"));
        assertEquals(2, FormatAttempts.getHostNumber("r3---sn-b.googlevideo.com"));

        FormatAttempts.onNewVideo(getContext(), "next");
        FormatAttempts.onPrepare();
        FormatAttempts.onRequest("r3---sn-b.googlevideo.com");

        assertEquals(1, FormatAttempts.getHostNumber("r3---sn-b.googlevideo.com"));
        assertEquals(-1, FormatAttempts.getHostNumber("rr1---sn-a.googlevideo.com"));
    }

    /**
     * The engine restarted with the same format and nothing failed: the try goes on, with the new source's servers
     */
    @Test
    public void anAttemptThatGoesOnTakesTheNewSourcesServers() throws Exception {
        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onPrepare();
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onRequest("a.example");
        FormatAttempts.onPrepare();
        FormatAttempts.onRequest("b.example");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onRequest("c.example");
        failure("video").record();

        JSONArray attempted = mLog.readAll().get(0).getJSONObject("formats").getJSONArray("attempted");

        assertEquals(1, attempted.length());
        assertEquals("[1,2,3]", attempted.getJSONObject(0).getJSONArray("hosts").toString());
    }

    @Test
    public void aFailureWithNothingTriedAfterItKeepsItsOwn() throws Exception {
        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_51_EC3);
        failure("video").record();
        FormatAttempts.end(getContext());

        List<JSONObject> events = mLog.readAll();

        assertEquals(1, events.size());
        assertEquals(1, events.get(0).getJSONObject("formats").getJSONArray("attempted").length());
        assertEquals(PlayerFailure.describeVideo(VP9_4K), events.get(0).getJSONObject("formats").getJSONObject("final").getString("video"));
    }

    @Test
    public void aFailureBeforeAnyTracksHasNoFinalUntilTheyCome() throws Exception {
        FormatAttempts.onNewVideo(getContext(), "video");
        failure("video").record();

        assertTrue(mLog.readAll().get(0).getJSONObject("formats").isNull("final"));

        FormatAttempts.onTracks(AVC_FHD, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.end(getContext());

        JSONObject formats = mLog.readAll().get(0).getJSONObject("formats");

        assertEquals(PlayerFailure.describeVideo(AVC_FHD), formats.getJSONObject("final").getString("video"));
    }

    @Test
    public void theLastOneIsKeptPastTheCap() throws Exception {
        FormatAttempts.onNewVideo(getContext(), "video");
        failure("video").record();

        for (int i = 0; i <= FormatAttempts.MAX_ATTEMPTS + 4; i++) {
            FormatAttempts.onTracks(ExoFormatItem.fromVideoSpec((1000 + i) + ",720,30,avc", false), FormatItem.AUDIO_HQ_MP4A);
        }

        FormatAttempts.end(getContext());

        JSONObject formats = mLog.readAll().get(0).getJSONObject("formats");

        assertEquals(FormatAttempts.MAX_ATTEMPTS, formats.getJSONArray("attempted").length());
        assertTrue(formats.getJSONObject("final").getString("video").startsWith((1000 + FormatAttempts.MAX_ATTEMPTS + 4) + "x720"));
    }

    @Test
    public void anotherVideosFailureGetsNone() throws Exception {
        FormatAttempts.onNewVideo(getContext(), "playing");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_51_EC3);
        failure("other").record();

        assertTrue(mLog.readAll().get(0).isNull("formats"));
    }

    /**
     * The video plays, the audio's decoder fails: then the fallback audio works with the same video
     */
    @Test
    public void videoAndAudioWorkOrFailApart() throws Exception {
        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_51_EC3);
        FormatAttempts.onVideoRendered();
        FormatAttempts.onStreamFailed(false);
        failure("video").record();

        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onVideoRendered();
        FormatAttempts.onAudioPlayed();
        FormatAttempts.end(getContext());

        JSONObject formats = mLog.readAll().get(0).getJSONObject("formats");
        JSONObject first = formats.getJSONArray("attempted").getJSONObject(0);
        JSONObject last = formats.getJSONObject("final");

        assertEquals(FormatAttempts.STATUS_WORKED, first.getString("videoStatus"));
        assertEquals(FormatAttempts.STATUS_FAILED, first.getString("audioStatus"));
        assertEquals(PlayerFailure.describeAudio(FormatItem.AUDIO_HQ_MP4A), last.getString("audio"));
        assertEquals(FormatAttempts.STATUS_WORKED, last.getString("videoStatus"));
        assertEquals(FormatAttempts.STATUS_WORKED, last.getString("audioStatus"));
    }

    /**
     * The audio plays, the video's decoder fails, and its fallback fails too: the last one tried, not working
     */
    @Test
    public void theFinalOneIsRecordedEvenIfItFailed() throws Exception {
        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onAudioPlayed();
        FormatAttempts.onStreamFailed(true);
        failure("video").record();

        FormatAttempts.onTracks(AVC_FHD, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onStreamFailed(true);
        FormatAttempts.end(getContext());

        JSONObject formats = mLog.readAll().get(0).getJSONObject("formats");
        JSONObject first = formats.getJSONArray("attempted").getJSONObject(0);
        JSONObject last = formats.getJSONObject("final");

        assertEquals(FormatAttempts.STATUS_FAILED, first.getString("videoStatus"));
        assertEquals(FormatAttempts.STATUS_WORKED, first.getString("audioStatus"));
        assertEquals(PlayerFailure.describeVideo(AVC_FHD), last.getString("video"));
        assertEquals(FormatAttempts.STATUS_FAILED, last.getString("videoStatus"));
        assertEquals(FormatAttempts.STATUS_UNKNOWN, last.getString("audioStatus"));
    }

    /**
     * Reloaded with the same formats after a failure (e.g. a 403 of the whole stream): another attempt, and it works
     */
    @Test
    public void theSameFormatsAfterAFailureAreAnotherAttempt() throws Exception {
        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onTracks(AVC_FHD, FormatItem.AUDIO_HQ_MP4A);
        failure("video").record();

        FormatAttempts.onTracks(AVC_FHD, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onVideoRendered();
        FormatAttempts.onAudioPlayed();
        FormatAttempts.end(getContext());

        JSONObject formats = mLog.readAll().get(0).getJSONObject("formats");
        JSONArray attempted = formats.getJSONArray("attempted");

        assertEquals(2, attempted.length());
        assertEquals(FormatAttempts.STATUS_UNKNOWN, attempted.getJSONObject(0).getString("videoStatus"));
        assertEquals(FormatAttempts.STATUS_WORKED, attempted.getJSONObject(1).getString("videoStatus"));
        assertEquals(FormatAttempts.STATUS_WORKED, formats.getJSONObject("final").getString("audioStatus"));
    }

    /**
     * The client was switched after the failure: the format that played says it's the new one's
     */
    @Test
    public void eachAttemptSaysWhichClientItsFormatsCameFrom() throws Exception {
        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onSource("TV", PlayerFailure.PROTOCOL_SABR);
        FormatAttempts.onTracks(AVC_FHD, FormatItem.AUDIO_HQ_MP4A);
        failure("video").record();

        FormatAttempts.onSource("WEB", PlayerFailure.PROTOCOL_DASH);
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onVideoRendered();
        FormatAttempts.end(getContext());

        JSONObject formats = mLog.readAll().get(0).getJSONObject("formats");
        JSONArray attempted = formats.getJSONArray("attempted");

        assertEquals("TV", attempted.getJSONObject(0).getString("client"));
        assertEquals(PlayerFailure.PROTOCOL_SABR, attempted.getJSONObject(0).getString("protocol"));
        assertEquals("WEB", attempted.getJSONObject(1).getString("client"));
        assertEquals(PlayerFailure.PROTOCOL_DASH, formats.getJSONObject("final").getString("protocol"));
    }

    /**
     * Played again after a night's pause, it failed at once (K3F6GAY6 #15): a short stretch, a long stop before it
     */
    @Test
    public void aFailureSaysHowLongItHadntPlayedBeforeIt() throws Exception {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onPlaying(true);
        now[0] += 900_000;
        FormatAttempts.onPlaying(false);
        now[0] += 34_200_000;
        FormatAttempts.onPlaying(true);
        // Playing again while it plays is the same stretch
        FormatAttempts.onPlaying(true);
        now[0] += 120;
        // The error ends it before the failure is recorded
        FormatAttempts.onPlaying(false);
        now[0] += 30;

        failure("video").record();

        JSONObject playing = mLog.readAll().get(0).getJSONObject("playing");
        assertEquals(120, playing.getLong("forMs"));
        assertEquals(30, playing.getLong("stoppedForMs"));
        assertEquals(34_200_000, playing.getLong("stoppedBeforeMs"));
    }

    /**
     * Its first stretch, going on. A reload of the video goes on with it; another video starts over.
     */
    @Test
    public void aFailureInItsFirstStretchHasNoStopBeforeIt() throws Exception {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onPlaying(true);
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onNewVideo(getContext(), "video");
        now[0] += 5_000;

        failure("video").record();

        JSONObject playing = mLog.readAll().get(0).getJSONObject("playing");
        assertEquals(5_000, playing.getLong("forMs"));
        assertTrue(playing.isNull("stoppedForMs"));
        assertTrue(playing.isNull("stoppedBeforeMs"));

        FormatAttempts.onNewVideo(getContext(), "next");
        failure("next").record();
        assertFalse(mLog.readAll().get(1).has("playing"));
    }

    @Test
    public void anAttemptBeforeItsSourceIsKnownHasNoClient() throws Exception {
        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onTracks(AVC_FHD, FormatItem.AUDIO_HQ_MP4A);

        failure("video").record();

        JSONObject attempt = mLog.readAll().get(0).getJSONObject("formats").getJSONObject("final");
        assertTrue(attempt.isNull("client"));
        assertTrue(attempt.isNull("protocol"));
    }

    @Test
    public void theRequestedOnesStatusIsOfTheFirstOneLikeIt() throws Exception {
        PlayerData playerData = PlayerData.instance(getContext());
        FormatItem savedVideo = playerData.getFormat(FormatItem.TYPE_VIDEO);
        FormatItem savedAudio = playerData.getFormat(FormatItem.TYPE_AUDIO);

        try {
            playerData.setFormat(AVC_FHD);
            playerData.setFormat(FormatItem.AUDIO_51_EC3);

            FormatAttempts.onNewVideo(getContext(), "video");
            FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
            FormatAttempts.onStreamFailed(true);
            failure("video").record();
            FormatAttempts.onTracks(ExoFormatItem.fromVideoSpec("1920,800,30,avc", false), FormatItem.AUDIO_HQ_MP4A);
            FormatAttempts.onVideoRendered();
            FormatAttempts.end(getContext());

            JSONObject requested = mLog.readAll().get(0).getJSONObject("formats").getJSONObject("requested");

            assertEquals(PlayerFailure.describeVideo(AVC_FHD), requested.getString("video"));
            // A 1920x800 avc one is 1080p avc
            assertEquals(FormatAttempts.STATUS_WORKED, requested.getString("videoStatus"));
            // No ec-3 was tried
            assertEquals(FormatAttempts.STATUS_NOT_ATTEMPTED, requested.getString("audioStatus"));
        } finally {
            playerData.setFormat(savedVideo);
            playerData.setFormat(savedAudio);
        }
    }

    /**
     * 3FE9JHPQ: every card preview on TV_SAMSUNG's DASH was refused with 403, and nothing told why. A refused preview tells how old its
     * formats were, whether they were made before its load asked (cached), and its fetch's answers.
     */
    @Test
    public void aRefusedPreviewTellsItsFormatsAgeAndFetch() throws Exception {
        ClientAttempts.clear("V1MK9244sE8");
        ClientAttempts.record("V1MK9244sE8", ClientAttempts.Attempt.ok("TV_SAMSUNG"));
        FormatAttempts.onNewVideo(getContext(), "V1MK9244sE8");
        long now = System.currentTimeMillis();
        FormatAttempts.onFormatsMade(now - 12_000, now - 1_000);
        PlayerFailure failure = PlayerFailure.create(getContext(), PlayerFailure.KIND_TRACK_LOAD_ERROR);

        FormatAttempts.addRefusedPreviewDetails(failure, "V1MK9244sE8");
        failure.record();

        JSONObject event = mLog.readAll().get(0);
        assertTrue(event.getJSONObject("details").getLong("formatsAgeMs") >= 12_000);
        assertTrue(event.getJSONObject("details").getBoolean("formatsReused"));
        assertEquals("TV_SAMSUNG", event.getJSONArray("clientAttempts").getJSONObject(0).getString("client"));
    }

    /**
     * The longest stall that ended: a seek's buffering isn't one, one going on isn't over yet
     */
    @Test
    public void theLongestStallThatEndedIsKept() throws Exception {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onPlaying(true);
        now[0] += 10_000;

        FormatAttempts.onBuffering();
        now[0] += 12_800;
        FormatAttempts.onPlaying(true);
        now[0] += 10_000;
        FormatAttempts.onBuffering();
        now[0] += 2_000;
        FormatAttempts.onPlaying(true);
        now[0] += 10_000;
        FormatAttempts.onBuffering();
        now[0] += 20_000;

        assertEquals(12_800, FormatAttempts.getLongestStallMs());
        assertEquals(34_800, FormatAttempts.getStallMs());
    }

    /**
     * RFH1606Q #100: its attempt read 3 stalls of 209 s against its failure's 10.5 s, the third counted on through a pause in it for
     * about 200 s. Paused while it buffers, the stall stops counting; played again while it still buffers, the same one goes on.
     */
    @Test
    public void aStallPausedInStopsCountingTillItPlaysAgain() throws Exception {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onPlaying(true);
        now[0] += 10_000;

        FormatAttempts.onBuffering();
        now[0] += 3_000;
        FormatAttempts.onPausedInBuffering();
        now[0] += 200_000;
        assertEquals(3_000, FormatAttempts.getStallMs());

        FormatAttempts.onBuffering();
        now[0] += 2_000;
        FormatAttempts.onPlaying(true);
        now[0] += 5_000;
        failure("video").record();

        JSONObject attempt = mLog.readAll().get(0).getJSONObject("formats").getJSONObject("final");
        assertEquals(1, attempt.getInt("stalls"));
        assertEquals(5_000, attempt.getLong("stallMs"));
    }

    /**
     * 2B79Y46J #2: 3 stalls of 3.1 s in all over 16m29s played lowered the video a size. The stalls a health check counts are the ones
     * that began in the format's last minutes of playing: the time it didn't play (stalled, paused) isn't in the window.
     */
    @Test
    public void stallsAreCountedOverTheLastMinutesPlayed() {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        FormatAttempts.onNewVideo(getContext(), "SHH5nJxzF9s");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onPlaying(true);
        now[0] += 60_000;

        // Stalled 1 s after 1 min played, and 1.7 s after 7 min
        FormatAttempts.onBuffering();
        now[0] += 1_000;
        FormatAttempts.onPlaying(true);
        now[0] += 360_000;
        FormatAttempts.onBuffering();
        now[0] += 1_700;
        FormatAttempts.onPlaying(true);
        // Paused an hour: not time played
        now[0] += 120_000;
        FormatAttempts.onPaused();
        now[0] += 3_600_000;
        FormatAttempts.onPlaying(true);
        now[0] += 120_000;

        // 11 min played: the first stall is 10 min back, the second 4 min
        assertEquals(2, FormatAttempts.getStalls());
        assertEquals(1, FormatAttempts.getStallsWithin(5 * 60_000));
        assertEquals(1_700, FormatAttempts.getStallMsWithin(5 * 60_000));
        assertEquals(2, FormatAttempts.getStallsWithin(15 * 60_000));
        assertEquals(2_700, FormatAttempts.getStallMsWithin(15 * 60_000));

        // One going on counts with what it has lasted
        FormatAttempts.onBuffering();
        now[0] += 400;

        assertEquals(2, FormatAttempts.getStallsWithin(5 * 60_000));
        assertEquals(2_100, FormatAttempts.getStallMsWithin(5 * 60_000));
    }

    /**
     * A stall paused in and played again while it still buffers is one stall of the window, with all it lasted
     */
    @Test
    public void aStallPausedInIsOneOfTheWindow() {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onPlaying(true);
        now[0] += 10_000;

        FormatAttempts.onBuffering();
        now[0] += 500;
        FormatAttempts.onPausedInBuffering();
        now[0] += 800;
        FormatAttempts.onBuffering();
        now[0] += 2_300;
        FormatAttempts.onPlaying(true);

        assertEquals(1, FormatAttempts.getStallsWithin(5 * 60_000));
        assertEquals(2_800, FormatAttempts.getStallMsWithin(5 * 60_000));
    }

    /**
     * 2B79Y46J #2: the user skipped +90 s, then paused and played twice while it buffered, the last time 4.1 s after the skip: told
     * buffering again past the 2 s a seek's buffering was given, it was counted as the play's third stall. A seek's buffering goes on
     * till it plays again. A buffering that cuts off the playing after that is a stall.
     */
    @Test
    public void aSeeksBufferingPausedAndPlayedInIsNotAStall() {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        FormatAttempts.onNewVideo(getContext(), "SHH5nJxzF9s");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onPlaying(true);
        now[0] += 60_000;

        FormatAttempts.onSeek();
        FormatAttempts.onBuffering();
        now[0] += 600;
        FormatAttempts.onPausedInBuffering();
        now[0] += 900;
        FormatAttempts.onBuffering(); // played again 1.5 s after the seek
        now[0] += 1_700;
        FormatAttempts.onPausedInBuffering();
        now[0] += 900;
        FormatAttempts.onBuffering(); // and 4.1 s after it

        assertFalse(FormatAttempts.isStalling());
        assertEquals(0, FormatAttempts.getStalls());

        now[0] += 700;
        FormatAttempts.onPlaying(true);
        now[0] += 30_000;
        FormatAttempts.onBuffering();

        assertTrue(FormatAttempts.isStalling());
        assertEquals(1, FormatAttempts.getStalls());
    }

    /**
     * Sent elsewhere inside what's buffered, it plays on and nothing tells it plays again: a buffering that cuts it off later is a
     * stall all the same
     */
    @Test
    public void aStallAfterASeekThatPlayedOnIsCounted() {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onPlaying(true);
        now[0] += 60_000;

        FormatAttempts.onSeek();
        now[0] += 30_000;
        FormatAttempts.onBuffering();

        assertTrue(FormatAttempts.isStalling());
        assertEquals(1, FormatAttempts.getStalls());
    }

    /**
     * 6BX0H5B1 kdzde6WEifE: a SABR live stream's head waits brought no media, each with the bounds its request guessed, and its stall
     * read "loaded 5000 ahead" on both tracks with 0 video input buffers. Each track's last load with media is told, and the head waits
     * since.
     */
    @Test
    public void aLiveHeadWaitIsntLoadedMedia() throws Exception {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        FormatAttempts.onNewVideo(getContext(), "kdzde6WEifE");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onLoad(1_000_000, 1_000, true, false, 60_000, 65_000, true);
        FormatAttempts.onLoad(100_000, 500, false, true, 60_000, 65_000, true);
        now[0] += 4_000;
        FormatAttempts.onLoad(0, 2_000, true, false, 65_000, 70_000, false);
        FormatAttempts.onLoad(0, 2_000, false, true, 65_000, 70_000, false);
        now[0] += 2_000;
        FormatAttempts.onLoad(0, 2_000, true, false, 70_000, 75_000, false);

        PlayerFailure failure = PlayerFailure.create(getContext(), PlayerFailure.KIND_STALL);
        FormatAttempts.addStallDetails(failure, 64_000);
        failure.record();

        JSONObject details = mLog.readAll().get(0).getJSONObject("details");
        assertEquals(1_000, details.getLong("videoLoadedAheadMs"));
        assertEquals(1_000, details.getLong("audioLoadedAheadMs"));
        assertEquals(6_000, details.getLong("videoLoadAgoMs"));
        assertEquals(6_000, details.getLong("audioLoadAgoMs"));
        assertEquals(2, details.getInt("videoHeadWaits"));
        assertEquals(1, details.getInt("audioHeadWaits"));
    }

    /**
     * A track's load with media ends its head waits; the other track's go on
     */
    @Test
    public void aLoadWithMediaEndsItsTracksHeadWaits() throws Exception {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        FormatAttempts.onNewVideo(getContext(), "kdzde6WEifE");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onLoad(0, 2_000, true, false, 65_000, 70_000, false);
        FormatAttempts.onLoad(0, 2_000, false, true, 65_000, 70_000, false);
        now[0] += 1_000;
        FormatAttempts.onLoad(1_000_000, 1_000, true, false, 65_000, 67_000, true);

        PlayerFailure failure = PlayerFailure.create(getContext(), PlayerFailure.KIND_STALL);
        FormatAttempts.addStallDetails(failure, 64_000);
        failure.record();

        JSONObject details = mLog.readAll().get(0).getJSONObject("details");
        assertEquals(3_000, details.getLong("videoLoadedAheadMs"));
        assertFalse(details.has("videoHeadWaits"));
        // No audio with media yet: nothing loaded ahead, whatever its head wait guessed
        assertTrue(details.isNull("audioLoadedAheadMs"));
        assertEquals(1, details.getInt("audioHeadWaits"));
    }

    /**
     * VDQAHNWA #1, J987Q2G7 #2, 6BX0H5B1 #7: neither track loaded for seconds while it buffered, and the quality was lowered for a dead
     * link. Loads that stopped aren't a connection too slow for the format: what came before they did doesn't tell.
     */
    @Test
    public void aStallWhoseLoadsStoppedIsntTooSlow() {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        LoadsInFlight.reset();
        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onPrepare();
        FormatAttempts.onTracks(videoOfBitrate(18_000_000), FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onPlaying(true);
        // 8,000 kbps of an 18,000 kbps format
        FormatAttempts.onLoad(1_000_000, 1_000, true, false, -1, 5_000, true);
        assertTrue(FormatAttempts.isTooSlow());

        FormatAttempts.onBuffering();
        now[0] += FormatAttempts.NO_LOAD_MS - 1;
        assertFalse(FormatAttempts.isLoadStopped());
        assertTrue(FormatAttempts.isTooSlow());

        now[0] += 1;
        assertTrue(FormatAttempts.isLoadStopped());
        assertFalse(FormatAttempts.isTooSlow());
    }

    /**
     * A cut that asked for a new SABR session says so: whether the stall after it came with one asked for (see CrawlCutDataSource)
     */
    @Test
    public void aCrawlCutTellsWhatItDidOfTheSession() throws Exception {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        FormatAttempts.onNewVideo(getContext(), "4kQ3C3VtORw");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onRequest("rr1---sn-test.googlevideo.com");

        FormatAttempts.onCrawlCut("video chunk", 1_854, 52_220, "rr1---sn-test.googlevideo.com", "asked");
        PlayerFailure failure = PlayerFailure.create(getContext(), PlayerFailure.KIND_STALL);
        FormatAttempts.addStallDetails(failure, 212_900);
        failure.record();

        JSONObject cut = mLog.readAll().get(0).getJSONObject("details").getJSONArray("crawlCuts").getJSONObject(0);
        assertEquals("asked", cut.getString("sessionRenewal"));
    }

    /**
     * YB67TAES #2: "sessionRenewal: asked" 20.5 s before its stall, and nothing said whether the new session ever came. The cut that
     * asked tells when it was first seen in use, and none so far till then.
     */
    @Test
    public void aCrawlCutThatAskedTellsWhenTheNewSessionCame() throws Exception {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        FormatAttempts.onNewVideo(getContext(), "Jut4AoC40F4");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onRequest("rr3---sn-test.googlevideo.com");
        FormatAttempts.onCrawlCut("video chunk", 338, 23_900, "rr3---sn-test.googlevideo.com", null);
        FormatAttempts.onCrawlCut("video chunk", 1_110, 23_900, "rr3---sn-test.googlevideo.com", "asked");
        now[0] += 20_500;

        PlayerFailure pending = PlayerFailure.create(getContext(), PlayerFailure.KIND_STALL);
        FormatAttempts.addStallDetails(pending, 479_100);
        pending.record();
        JSONArray cuts = mLog.readAll().get(0).getJSONObject("details").getJSONArray("crawlCuts");
        // The first cut asked for none
        assertFalse(cuts.getJSONObject(0).has("sessionCameMs"));
        assertTrue("none so far", cuts.getJSONObject(1).isNull("sessionCameMs"));
        assertEquals(20_500, cuts.getJSONObject(1).getLong("agoMs"));

        FormatAttempts.onSessionRenewed(21_300);
        PlayerFailure came = PlayerFailure.create(getContext(), PlayerFailure.KIND_STALL);
        FormatAttempts.addStallDetails(came, 479_100);
        came.record();
        cuts = mLog.readAll().get(1).getJSONObject("details").getJSONArray("crawlCuts");
        assertEquals(21_300, cuts.getJSONObject(1).getLong("sessionCameMs"));
        assertFalse(cuts.getJSONObject(0).has("sessionCameMs"));
    }

    /**
     * YB67TAES #2: a session was asked for 20.5 s before the stall, and nothing said why none came. The stream's reason is told with the
     * cut that asked (see SabrManifest.SessionRenewalListener).
     */
    @Test
    public void aCrawlCutThatAskedTellsWhyNoSessionCame() throws Exception {
        FormatAttempts.onNewVideo(getContext(), "Jut4AoC40F4");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onRequest("rr3---sn-test.googlevideo.com");
        FormatAttempts.onCrawlCut("video chunk", 338, 23_900, "rr3---sn-test.googlevideo.com", null);
        FormatAttempts.onCrawlCut("video chunk", 1_110, 23_900, "rr3---sn-test.googlevideo.com", "asked");

        FormatAttempts.onSessionRenewalFailed("none came");
        // Another failure with no cut left that waits for one: nothing to tell it with
        FormatAttempts.onSessionRenewalFailed("without the format 313");

        PlayerFailure failure = PlayerFailure.create(getContext(), PlayerFailure.KIND_STALL);
        FormatAttempts.addStallDetails(failure, 479_100);
        failure.record();
        JSONArray cuts = mLog.readAll().get(0).getJSONObject("details").getJSONArray("crawlCuts");
        // The first cut asked for none
        assertFalse(cuts.getJSONObject(0).has("sessionFailure"));
        assertEquals("none came", cuts.getJSONObject(1).getString("sessionFailure"));
        assertTrue(cuts.getJSONObject(1).isNull("sessionCameMs"));
    }

    /**
     * What a cut was found by: over the long window whatever its gaps (a trickle), against the line's speed and not its own source's
     * (a video's first response), and past its session's limit as the buffer ran out
     */
    @Test
    public void aCrawlCutTellsHowItWasFound() throws Exception {
        FormatAttempts.onNewVideo(getContext(), "_j-RYVVmVxs");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onRequest("rr1---sn-test.googlevideo.com");
        FormatAttempts.onCrawlCut("video chunk", 640, 39_000, "rr1---sn-test.googlevideo.com", null, false, true, -1);
        FormatAttempts.onCrawlCut("video chunk", 276, 39_000, "rr1---sn-test.googlevideo.com", "not_asked", false, true, -1);
        FormatAttempts.onCrawlCut("video chunk", 115, 39_000, "rr1---sn-test.googlevideo.com", null, true, false, 4_200);

        PlayerFailure failure = PlayerFailure.create(getContext(), PlayerFailure.KIND_STALL);
        FormatAttempts.addStallDetails(failure, 4_000);
        failure.record();

        JSONArray cuts = mLog.readAll().get(0).getJSONObject("details").getJSONArray("crawlCuts");
        JSONObject first = cuts.getJSONObject(0);
        assertTrue(first.getBoolean("lineProven"));
        assertFalse(first.has("trickle"));
        assertFalse(first.has("bufferAheadMs"));
        assertFalse(first.has("sessionRenewal"));
        assertEquals("not_asked", cuts.getJSONObject(1).getString("sessionRenewal"));
        // No session was asked for: none to come
        assertFalse(cuts.getJSONObject(1).has("sessionCameMs"));
        JSONObject last = cuts.getJSONObject(2);
        assertTrue(last.getBoolean("trickle"));
        assertFalse(last.has("lineProven"));
        assertEquals(4_200, last.getLong("bufferAheadMs"));
    }

    /**
     * F5D7BVNY: 55 stalls said "server 1" of each video's first, and not whether the servers that crawled were the same from video to
     * video. A stall tells the host of each number, and the server its last segment was asked of is the one it's reloaded off.
     */
    @Test
    public void aStallTellsItsServersByNumber() throws Exception {
        FormatAttempts.onNewVideo(getContext(), "nQ4R9j_cp8Y");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        assertEquals(null, FormatAttempts.getLastHost());
        FormatAttempts.onRequest("rr1---sn-first.googlevideo.com");
        FormatAttempts.onRequest("rr5---sn-second.googlevideo.com");
        FormatAttempts.onRequest("rr1---sn-first.googlevideo.com");

        PlayerFailure failure = PlayerFailure.create(getContext(), PlayerFailure.KIND_STALL);
        FormatAttempts.addStallDetails(failure, 12_000);
        failure.record();

        JSONArray servers = mLog.readAll().get(0).getJSONObject("details").getJSONArray("servers");
        assertEquals(2, servers.length());
        assertEquals("rr1---sn-first.googlevideo.com", servers.getString(0));
        assertEquals("rr5---sn-second.googlevideo.com", servers.getString(1));
        assertEquals("rr1---sn-first.googlevideo.com", FormatAttempts.getLastHost());
        assertEquals(2, FormatAttempts.getHostCount());

        // Another video: none asked yet
        FormatAttempts.onNewVideo(getContext(), "_j-RYVVmVxs");
        assertEquals(null, FormatAttempts.getLastHost());
        assertEquals(0, FormatAttempts.getHostCount());
    }

    /**
     * KQTV8EAX #2: 3m32s into a 26.4 Mbps 4K60, a video response crawled at 1.85 Mbps after responses at 52 Mbps, and the loads came at
     * 278 kbps: the line proved fast, its loads crawl, whatever was played (see ErrorFixerController#applyStallStartCrawlReload)
     */
    @Test
    public void aCrawlCutAfterFastResponsesIsACrawlOnAFastLine() {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        LoadsInFlight.reset();
        FormatAttempts.onNewVideo(getContext(), "4kQ3C3VtORw");
        FormatAttempts.onPrepare();
        FormatAttempts.onTracks(videoOfBitrate(26_367_000), FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onPlaying(true);
        // 278 kbps
        FormatAttempts.onLoad(1_015_646, 29_159, true, false, -1, 212_000, true);

        assertFalse("no cut", FormatAttempts.isCrawlOnFastLine());

        // An audio response's line speed isn't the video's to tell
        FormatAttempts.onCrawlCut("audio chunk", 100, 52_220, "rr1---sn-test.googlevideo.com", null);
        assertFalse(FormatAttempts.isCrawlOnFastLine());

        // Responses before it under half again as fast as the format plays: the line may not keep up
        FormatAttempts.onCrawlCut("video chunk", 1_854, 39_000, "rr1---sn-test.googlevideo.com", null);
        assertFalse(FormatAttempts.isCrawlOnFastLine());

        FormatAttempts.onCrawlCut("video chunk", 1_854, 52_220, "rr3---sn-test.googlevideo.com", "asked");
        assertTrue(FormatAttempts.isCrawlOnFastLine());

        // Told for 2 minutes
        now[0] += 2 * 60_000;
        FormatAttempts.onLoad(1_015_646, 29_159, true, false, -1, 213_000, true);
        assertTrue(FormatAttempts.isCrawlOnFastLine());
        now[0] += 1;
        assertFalse(FormatAttempts.isCrawlOnFastLine());
    }

    /**
     * Loads that keep up with the format after a cut: the cut's next host answered, nothing crawls
     */
    @Test
    public void aCrawlCutWithLoadsThatKeepUpIsntACrawlOnAFastLine() {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        LoadsInFlight.reset();
        FormatAttempts.onNewVideo(getContext(), "4kQ3C3VtORw");
        FormatAttempts.onPrepare();
        FormatAttempts.onTracks(videoOfBitrate(26_367_000), FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onPlaying(true);
        FormatAttempts.onCrawlCut("video chunk", 1_854, 52_220, "rr1---sn-test.googlevideo.com", null);
        // 48,000 kbps
        FormatAttempts.onLoad(6_000_000, 1_000, true, false, -1, 212_000, true);

        assertFalse(FormatAttempts.isCrawlOnFastLine());
    }

    /**
     * A format that played and buffers stalls; a seek's buffering doesn't
     */
    @Test
    public void aSeeksBufferingIsntAStall() {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        FormatAttempts.onNewVideo(getContext(), "4kQ3C3VtORw");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);

        assertFalse(FormatAttempts.isStalling());

        FormatAttempts.onPlaying(true);
        FormatAttempts.onSeek();
        FormatAttempts.onBuffering();
        assertFalse(FormatAttempts.isStalling());

        FormatAttempts.onPlaying(true);
        now[0] += 60_000;
        FormatAttempts.onBuffering();
        assertTrue(FormatAttempts.isStalling());

        FormatAttempts.onPlaying(true);
        assertFalse(FormatAttempts.isStalling());
    }

    /**
     * P7RH14PQ #1: 13m28s at 43.6 Mbps of an 18.6 Mbps 4K, then one load crawled and the video was lowered to 360p. Past 10 minutes on
     * loads half again as fast as the format or more (30 Mbps here, under the shorter play's 1.75 times), a crawl is one connection's
     * (see ErrorFixerController#isCrawlAfterFastPlay).
     */
    @Test
    public void aLongPlayOnLoadsHalfAgainAsFastIsFastOverIt() {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        LoadsInFlight.reset();
        FormatAttempts.onNewVideo(getContext(), "Wr4er9npv5c");
        FormatAttempts.onPrepare();
        FormatAttempts.onTracks(videoOfBitrate(18_600_000), FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onPlaying(true);
        // 30,000 kbps of an 18,600 kbps format
        FormatAttempts.onLoad(3_750_000, 1_000, true, false, -1, 5_000, true);

        now[0] += 10 * 60_000 - 1;
        assertFalse(FormatAttempts.isFastOverLongPlay());
        now[0] += 1;
        assertTrue(FormatAttempts.isFastOverLongPlay());
    }

    /**
     * KQTV8EAX #2: 48 Mbps over 3.5 min of a 26.7 Mbps 4K60, then a crawl, lowered to 720p30 for 40 min. A minute on loads 1.75 times as
     * fast as the format or more is fast over it too.
     */
    @Test
    public void aMinutesPlayOnLoadsFarFasterIsFastOverIt() {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        LoadsInFlight.reset();
        FormatAttempts.onNewVideo(getContext(), "4kQ3C3VtORw");
        FormatAttempts.onPrepare();
        FormatAttempts.onTracks(videoOfBitrate(26_700_000), FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onPlaying(true);
        // 48,000 kbps
        FormatAttempts.onLoad(6_000_000, 1_000, true, false, -1, 5_000, true);

        now[0] += 60_000 - 1;
        assertFalse(FormatAttempts.isFastOverLongPlay());
        now[0] += 1;
        assertTrue(FormatAttempts.isFastOverLongPlay());
    }

    /**
     * KQTV8EAX #1: 90 s of a 17.9 Mbps 4K30 on loads of 19.7 Mbps, then two loads cut for crawling on a line proven at 36.4 Mbps: fast
     * over it by the crawl cuts' proven speed, while they're recent
     */
    @Test
    public void aMinutesPlayCutForCrawlingOnALineProvenFarFasterIsFastOverIt() {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        LoadsInFlight.reset();
        FormatAttempts.onNewVideo(getContext(), "V1SjcAQOR54");
        FormatAttempts.onPrepare();
        FormatAttempts.onTracks(videoOfBitrate(17_900_000), FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onPlaying(true);
        // 19,700 kbps
        FormatAttempts.onLoad(2_462_500, 1_000, true, false, -1, 5_000, true);

        now[0] += 90_000;
        assertFalse(FormatAttempts.isFastOverLongPlay());

        FormatAttempts.onCrawlCut("video chunk", 5_300, 36_423, "rr1---sn-a.googlevideo.com", null);
        assertTrue(FormatAttempts.isFastOverLongPlay());

        now[0] += 2 * 60_000 + 1;
        assertFalse(FormatAttempts.isFastOverLongPlay());
    }

    /**
     * Under 1.75 times as fast (30 Mbps of 18.6), a play shorter than 10 minutes isn't fast over it
     */
    @Test
    public void aShortPlayOnLoadsUnder175TimesAsFastIsntFastOverIt() {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        LoadsInFlight.reset();
        FormatAttempts.onNewVideo(getContext(), "Wr4er9npv5c");
        FormatAttempts.onPrepare();
        FormatAttempts.onTracks(videoOfBitrate(18_600_000), FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onPlaying(true);
        FormatAttempts.onLoad(3_750_000, 1_000, true, false, -1, 5_000, true);

        now[0] += 5 * 60_000;
        assertFalse(FormatAttempts.isFastOverLongPlay());
    }

    /**
     * Under half again as fast (27,200 kbps of 18,600): the line may not keep up, lowered as before
     */
    @Test
    public void aLongPlayOnLoadsLessThanHalfAgainAsFastIsntFastOverIt() {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        LoadsInFlight.reset();
        FormatAttempts.onNewVideo(getContext(), "Wr4er9npv5c");
        FormatAttempts.onPrepare();
        FormatAttempts.onTracks(videoOfBitrate(18_600_000), FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onPlaying(true);
        FormatAttempts.onLoad(3_400_000, 1_000, true, false, -1, 5_000, true);

        now[0] += 20 * 60_000;
        assertFalse(FormatAttempts.isFastOverLongPlay());
    }

    /**
     * The buffer doesn't wait for a subtitle's load: one that finished doesn't make the video's and the audio's that stopped go on
     */
    @Test
    public void aSubtitlesLoadDoesntKeepTheLoadsGoing() {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        LoadsInFlight.reset();
        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onPrepare();
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onPlaying(true);
        FormatAttempts.onLoad(1_000_000, 1_000, true, false, -1, 5_000, true);
        FormatAttempts.onBuffering();
        now[0] += 4_000;
        FormatAttempts.onLoad(20_000, 300, false, false, -1, -1, true);
        now[0] += FormatAttempts.NO_LOAD_MS - 4_000;

        assertTrue(FormatAttempts.isLoadStopped());

        // An audio's does
        FormatAttempts.onLoad(100_000, 300, false, true, -1, 10_000, true);
        assertFalse(FormatAttempts.isLoadStopped());
    }

    /**
     * XA3TBZEF #1: no video load finished for 13 s of a stall. A load in flight with no byte for STOPPED_LOAD_MS has stopped, however
     * long it has buffered; a subtitle's in flight isn't waited for.
     */
    @Test
    public void aLoadInFlightWithNoByteForAWhileHasStopped() throws Exception {
        long[] now = {1_000_000};
        VideoStarts.Clock savedClock = LoadsInFlight.sClock;
        FormatAttempts.sClock = () -> now[0];
        LoadsInFlight.sClock = () -> now[0];
        LoadsInFlight.reset();
        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onPrepare();
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onPlaying(true);
        FormatAttempts.onBuffering();
        DataSource subtitle = null;
        DataSource video = null;

        try {
            subtitle = openInFlight(Format.createTextSampleFormat(null, MimeTypes.TEXT_VTT, 0, "en"));
            now[0] += 4_000;
            assertFalse(FormatAttempts.isLoadStopped());

            video = openInFlight(Format.createVideoSampleFormat(null, MimeTypes.VIDEO_VP9, "vp9", Format.NO_VALUE, Format.NO_VALUE,
                    3840, 2160, 60f, null, null));
            now[0] += FormatAttempts.STOPPED_LOAD_MS - 1;
            assertFalse(FormatAttempts.isLoadStopped());

            now[0] += 1;
            assertTrue(FormatAttempts.isLoadStopped());
        } finally {
            if (subtitle != null) {
                subtitle.close();
            }

            if (video != null) {
                video.close();
            }

            LoadsInFlight.sClock = savedClock;
            LoadsInFlight.reset();
        }
    }

    /**
     * Q3NEV0RP #2: a 4K30 at 28 Mbps stalled with a video chunk 41 s in flight at 0.75 Mbps, and none finished lately: its speed wasn't
     * known, and the reload loaded the same 4K the same way. A load in flight counts once it's gone on a while.
     */
    @Test
    public void aLoadCrawlingInFlightIsTooSlow() throws Exception {
        long[] now = {1_000_000};
        VideoStarts.Clock savedClock = LoadsInFlight.sClock;
        FormatAttempts.sClock = () -> now[0];
        LoadsInFlight.sClock = () -> now[0];
        LoadsInFlight.reset();
        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onPrepare();
        FormatAttempts.onTracks(videoOfBitrate(28_000_000), FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onPlaying(true);
        FormatAttempts.onBuffering();
        Format format = Format.createVideoSampleFormat(null, MimeTypes.VIDEO_VP9, "vp9", Format.NO_VALUE, Format.NO_VALUE, 3840, 2160,
                30f, null, null);
        DataSource video = null;

        try {
            video = openInFlight(format, new SomeBytes(4_000_000));
            now[0] += 1_000;
            // Not known yet: no load finished, and the one in flight has only just begun
            assertFalse(FormatAttempts.isTooSlow());

            now[0] += 40_000;
            byte[] buffer = new byte[3_860_000];
            assertEquals(buffer.length, video.read(buffer, 0, buffer.length));

            assertFalse(FormatAttempts.isLoadStopped());
            assertTrue(FormatAttempts.isTooSlow());
            assertTrue(FormatAttempts.isFarTooSlow());
        } finally {
            if (video != null) {
                video.close();
            }

            LoadsInFlight.sClock = savedClock;
            LoadsInFlight.reset();
        }
    }

    @Test
    public void eachAttemptHasItsDecodersFramesStallsAndThroughput() throws Exception {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];

        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onOffered(java.util.Arrays.asList(VP9_4K, AVC_FHD), java.util.Collections.singletonList(FormatItem.AUDIO_HQ_MP4A));
        FormatAttempts.onDecoder(true, "OMX.vendor.vp9.decoder");
        FormatAttempts.onDecoder(false, "c2.android.aac.decoder");
        FormatAttempts.onLoad(1_000_000, 1_000); // 8,000 kbps

        // Buffering before it ever played isn't a stall
        FormatAttempts.onBuffering();
        now[0] += 3_000;
        FormatAttempts.onPlaying(true);
        now[0] += 10_000;
        FormatAttempts.onDroppedFrames(12);

        // A seek's buffering isn't a stall
        FormatAttempts.onSeek();
        FormatAttempts.onBuffering();
        now[0] += 1_000;
        FormatAttempts.onPlaying(true);
        now[0] += 5_000;

        // A stall: 4 s
        now[0] += 3_000;
        FormatAttempts.onBuffering();
        now[0] += 4_000;
        FormatAttempts.onPlaying(true);
        now[0] += 2_000;

        failure("video").record();

        JSONObject formats = mLog.readAll().get(0).getJSONObject("formats");
        JSONObject attempt = formats.getJSONObject("final");

        assertEquals("OMX.vendor.vp9.decoder", attempt.getString("videoDecoder"));
        assertEquals("c2.android.aac.decoder", attempt.getString("audioDecoder"));
        assertEquals(12, attempt.getInt("droppedFrames"));
        assertEquals(1, attempt.getInt("stalls"));
        assertEquals(4_000, attempt.getLong("stallMs"));
        // 10 + 5 + 3 + 2 s playing
        assertEquals(20_000, attempt.getLong("playedMs"));
        assertEquals(8_000, attempt.getLong("throughputKbps"));
        assertEquals(2, formats.getJSONObject("offered").getJSONArray("video").length());
        assertEquals(1, formats.getJSONObject("offered").getJSONArray("audio").length());
    }

    @Test
    public void aFormatThatPlayedIsCountedWhenItsDoneWith() throws Exception {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];

        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onTracks(AVC_FHD, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onVideoRendered();
        FormatAttempts.onPlaying(true);
        now[0] += 30_000;
        // Switched to right away: not counted
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onTracks(AVC_FHD, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.end(getContext());

        org.json.JSONArray formats = mLog.readStats().getJSONArray("formats");

        assertEquals(1, formats.length());
        assertEquals("avc 1080p30", formats.getJSONObject(0).getString("video"));
        assertEquals("mp4a", formats.getJSONObject(0).getString("audio"));
        assertEquals(1, formats.getJSONObject(0).getInt("videoWorked"));
    }

    /**
     * AWHPECZK: ZJMM3fSIykY played, the app went to the background and was killed there: it was never counted. Counted when the app
     * goes to the background, and only the rest when it's done with: one play.
     */
    @Test
    public void aFormatPlayingInTheBackgroundIsCountedThenAndTheRestLater() throws Exception {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onTracks(AVC_FHD, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onVideoRendered();
        FormatAttempts.onPlaying(true);
        now[0] += 30_000;

        FormatAttempts.flush(getContext(), false);

        JSONObject entry = mLog.readStats().getJSONArray("formats").getJSONObject(0);
        assertEquals(1, entry.getInt("plays"));
        assertEquals(30_000, entry.getLong("playedMs"));

        FormatAttempts.flush(getContext(), false); // nothing new
        now[0] += 20_000;
        FormatAttempts.end(getContext());

        org.json.JSONArray formats = mLog.readStats().getJSONArray("formats");
        assertEquals(1, formats.length());
        assertEquals(1, formats.getJSONObject(0).getInt("plays"));
        assertEquals(50_000, formats.getJSONObject(0).getLong("playedMs"));
        assertEquals(1, formats.getJSONObject(0).getInt("videoWorked") + formats.getJSONObject(0).getInt("videoFailed"));
    }

    /**
     * Too short to count when the app went to the background: counted once when it's done with, all of it
     */
    @Test
    public void aShortPlayInTheBackgroundIsCountedWhenItsDoneWith() throws Exception {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onTracks(AVC_FHD, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onVideoRendered();
        FormatAttempts.onPlaying(true);
        now[0] += 5_000;

        FormatAttempts.flush(getContext(), false);

        assertEquals(0, mLog.readStats().getJSONArray("formats").length());

        now[0] += 10_000;
        FormatAttempts.end(getContext());

        JSONObject entry = mLog.readStats().getJSONArray("formats").getJSONObject(0);
        assertEquals(1, entry.getInt("plays"));
        assertEquals(15_000, entry.getLong("playedMs"));
    }

    /**
     * The device refused each AudioTrack and the engine was restarted with the same formats, again and again: one play whose sound
     * failed, not one a restart (FARAJV5R: 885 of 997 plays of vp9 720p24 + mp4a "failed")
     */
    @Test
    public void aLoopOfRetriesAfterFailuresIsOnePlay() throws Exception {
        FormatAttempts.onNewVideo(getContext(), "QQQQmXXTm1g");

        for (int i = 0; i < 5; i++) {
            FormatAttempts.onTracks(AVC_FHD, FormatItem.AUDIO_HQ_MP4A);
            FormatAttempts.onVideoRendered();
            FormatAttempts.onStreamFailed(false);
        }

        FormatAttempts.end(getContext());

        JSONArray formats = mLog.readStats().getJSONArray("formats");
        assertEquals(1, formats.length());
        assertEquals(1, formats.getJSONObject(0).getInt("plays"));
        assertEquals(1, formats.getJSONObject(0).getInt("audioFailed"));
        assertEquals(1, formats.getJSONObject(0).getInt("videoWorked"));
    }

    /**
     * The retry that played in the end: the play's sound worked
     */
    @Test
    public void aLoopThatPlaysInTheEndIsOnePlayThatWorked() throws Exception {
        long[] now = {1_000_000};
        FormatAttempts.sClock = () -> now[0];
        FormatAttempts.onNewVideo(getContext(), "QQQQmXXTm1g");

        for (int i = 0; i < 3; i++) {
            FormatAttempts.onTracks(AVC_FHD, FormatItem.AUDIO_HQ_MP4A);
            FormatAttempts.onStreamFailed(false);
        }

        FormatAttempts.onTracks(AVC_FHD, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onVideoRendered();
        FormatAttempts.onPlaying(true);
        FormatAttempts.onAudioPlayed();
        now[0] += 30_000;
        FormatAttempts.end(getContext());

        JSONObject entry = mLog.readStats().getJSONArray("formats").getJSONObject(0);
        assertEquals(1, entry.getInt("plays"));
        assertEquals(30_000, entry.getLong("playedMs"));
        assertEquals(1, entry.getInt("audioWorked"));
        assertEquals(0, entry.getInt("audioFailed"));
    }

    /**
     * A retry left before anything was known of it: the play's failure stands
     */
    @Test
    public void aRetryLeftBeforeItsKnownKeepsTheFailure() throws Exception {
        FormatAttempts.onNewVideo(getContext(), "QQQQmXXTm1g");
        FormatAttempts.onTracks(AVC_FHD, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onStreamFailed(false);
        FormatAttempts.onTracks(AVC_FHD, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.end(getContext());

        JSONObject entry = mLog.readStats().getJSONArray("formats").getJSONObject(0);
        assertEquals(1, entry.getInt("plays"));
        assertEquals(1, entry.getInt("audioFailed"));
    }

    /**
     * Other formats after the failure (a fallback) are another play
     */
    @Test
    public void otherFormatsAfterAFailureAreAnotherPlay() throws Exception {
        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onStreamFailed(true);
        FormatAttempts.onTracks(AVC_FHD, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onStreamFailed(true);
        FormatAttempts.end(getContext());

        JSONArray formats = mLog.readStats().getJSONArray("formats");
        assertEquals(2, formats.length());
        assertEquals(1, formats.getJSONObject(0).getInt("plays"));
        assertEquals(1, formats.getJSONObject(1).getInt("plays"));
    }

    @Test
    public void statsNamesAreShort() {
        assertEquals("vp9 1080p60", FormatAttempts.getStatsVideo("1920x1080 vp09 60fps"));
        assertEquals("avc 1080p30", FormatAttempts.getStatsVideo("1080x1920 avc1 30fps"));
        assertEquals("opus", FormatAttempts.getStatsAudio("opus 160k"));
    }

    /**
     * YouTube's HDR is counted apart from the SDR of its size: its codec reads as the SDR one's (see PlayerFailure#describeVideo)
     */
    @Test
    public void statsNamesKeepHdr() {
        assertEquals("vp9 hdr 2160p60", FormatAttempts.getStatsVideo("3840x2160 vp09 hdr 60fps"));
        assertEquals("av1 hdr 1080p", FormatAttempts.getStatsVideo("1920x1080 av01 hdr"));
    }

    @Test
    public void hdrIsDescribed() {
        assertEquals("1920x1080 vp9 hdr 30fps", PlayerFailure.describeVideo(ExoFormatItem.fromVideoSpec("1920,1080,30,vp9.2", true)));
        assertEquals("3840x2160 av01 hdr 60fps", PlayerFailure.describeVideo(ExoFormatItem.fromVideoSpec("3840,2160,60,av01.hdr", true)));
        assertEquals("3840x2160 vp9 60fps", PlayerFailure.describeVideo(VP9_4K));
    }

    @Test
    public void formatsAreLikeByTheirLongerSideCodecAndFrameRate() {
        assertTrue(FormatAttempts.isSameVideo("1920x1080 avc 30fps", "1920x800 avc1 30fps"));
        assertTrue(FormatAttempts.isSameVideo("1920x1080 vp9 60fps", "1080x1920 vp09 60fps"));
        assertTrue(FormatAttempts.isSameVideo("3840x2160 av01 60fps", "3840x2160 av01 59fps"));
        assertFalse(FormatAttempts.isSameVideo("1920x1080 avc 30fps", "1920x1080 vp09 30fps"));
        assertFalse(FormatAttempts.isSameVideo("1920x1080 avc 60fps", "1920x1080 avc1 30fps"));
        assertFalse(FormatAttempts.isSameVideo("3840x2160 vp9 60fps", "1920x1080 vp09 60fps"));
        assertTrue(FormatAttempts.isSameVideo("3840x2160 vp9 hdr 60fps", "3840x2160 vp09 hdr 59fps"));
        // An HDR preset the player gave an SDR format for (e.g. on a decoder without VP9 profile 2) wasn't tried
        assertFalse(FormatAttempts.isSameVideo("3840x2160 vp9 hdr 60fps", "3840x2160 vp9 60fps"));
        assertTrue(FormatAttempts.isSameAudio("mp4a", "mp4a 128k"));
        assertFalse(FormatAttempts.isSameAudio("ec-3", "opus 160k"));
    }

    /**
     * The video's bitrate next to the throughput it loaded at: whether the network kept up with the format. Null when the stream
     * doesn't give it.
     */
    @Test
    public void anAttemptHasItsVideosBitrate() throws Exception {
        MediaTrack track = MediaTrack.forRendererIndex(TrackSelectorManager.RENDERER_INDEX_VIDEO);
        track.format = Format.createVideoSampleFormat("313", MimeTypes.VIDEO_VP9, "vp9", 18_000_000, Format.NO_VALUE, 3840, 2160, 30f,
                null, null);
        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onTracks(ExoFormatItem.from(track), FormatItem.AUDIO_HQ_MP4A);

        failure("video").record();

        JSONObject attempt = mLog.readAll().get(0).getJSONObject("formats").getJSONObject("final");
        assertEquals(18_000, attempt.getInt("videoBitrateKbps"));
    }

    @Test
    public void anAttemptWithoutTheVideosBitrateHasNone() throws Exception {
        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onTracks(null, FormatItem.AUDIO_HQ_MP4A);

        failure("video").record();

        JSONObject attempt = mLog.readAll().get(0).getJSONObject("formats").getJSONObject("final");
        assertTrue(attempt.isNull("videoBitrateKbps"));
    }

    /**
     * Why each attempt began: the first formats, others (a fallback), the same again after a failure was recorded (e.g. the stall
     * of 9lKpEOEbr0U, whose second attempt had the same formats as its first)
     */
    @Test
    public void eachAttemptSaysWhyItBegan() throws Exception {
        FormatAttempts.onNewVideo(getContext(), "first");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onTracks(AVC_FHD, FormatItem.AUDIO_HQ_MP4A);
        failure("first").record();
        FormatAttempts.onTracks(AVC_FHD, FormatItem.AUDIO_HQ_MP4A);
        Video video = new Video();
        video.videoId = "first";
        PlayerFailure.create(getContext(), PlayerFailure.KIND_STALL).video(video).record();

        JSONArray attempted = mLog.readAll().get(1).getJSONObject("formats").getJSONArray("attempted");

        assertEquals(3, attempted.length());
        assertEquals(FormatAttempts.REASON_FIRST, attempted.getJSONObject(0).getString("reason"));
        assertEquals(FormatAttempts.REASON_FORMATS_CHANGED, attempted.getJSONObject(1).getString("reason"));
        assertEquals(FormatAttempts.REASON_AFTER_FAILURE, attempted.getJSONObject(2).getString("reason"));
    }

    private static PlayerFailure failure(String videoId) {
        Video video = new Video();
        video.videoId = videoId;

        return PlayerFailure.create(getContext(), PlayerFailure.KIND_ENGINE_ERROR).video(video)
                .error(new IllegalStateException("Decoder init failed"));
    }

    /**
     * A 4K VP9 of the given bitrate, as the player's track has it
     */
    private static FormatItem videoOfBitrate(int bitrate) {
        MediaTrack track = MediaTrack.forRendererIndex(TrackSelectorManager.RENDERER_INDEX_VIDEO);
        track.format = Format.createVideoSampleFormat(null, MimeTypes.VIDEO_VP9, "vp9", bitrate, Format.NO_VALUE, 3840, 2160, 30f, null,
                null);

        return ExoFormatItem.from(track);
    }

    /**
     * A segment's request made by its load (see LoadsInFlight#track), open and with no byte read yet: close it when done
     */
    private static DataSource openInFlight(Format format) throws Exception {
        return openInFlight(format, new NoBytes());
    }

    private static DataSource openInFlight(Format format, DataSource source) throws Exception {
        DataSource request = LoadsInFlight.track(source);
        Loader.setCurrentLoad(new InFlightChunk(format), Thread.currentThread());

        try {
            request.open(new DataSpec(Uri.parse("https://rr1---sn-a.googlevideo.com/videoplayback")));
        } finally {
            Loader.setCurrentLoad(null, null);
        }

        return request;
    }

    private static final class InFlightChunk extends Chunk {
        InFlightChunk(Format format) {
            super(new NoBytes(), new DataSpec(Uri.parse("https://rr1---sn-a.googlevideo.com/videoplayback")), C.DATA_TYPE_MEDIA, format,
                    C.SELECTION_REASON_UNKNOWN, null, 0, 5_000_000);
        }

        @Override
        public void cancelLoad() {
        }

        @Override
        public void load() {
        }
    }

    /**
     * Opens, and has the bytes given to read
     */
    private static final class SomeBytes implements DataSource {
        private int mLeft;

        SomeBytes(int bytes) {
            mLeft = bytes;
        }

        @Override
        public void addTransferListener(TransferListener transferListener) {
        }

        @Override
        public long open(DataSpec dataSpec) {
            return C.LENGTH_UNSET;
        }

        @Override
        public int read(byte[] buffer, int offset, int readLength) {
            if (mLeft <= 0) {
                return C.RESULT_END_OF_INPUT;
            }

            int read = Math.min(readLength, mLeft);
            mLeft -= read;

            return read;
        }

        @Override
        public Uri getUri() {
            return null;
        }

        @Override
        public void close() {
        }
    }

    /**
     * Opens, and has no byte to read
     */
    private static final class NoBytes implements DataSource {
        @Override
        public void addTransferListener(TransferListener transferListener) {
        }

        @Override
        public long open(DataSpec dataSpec) {
            return C.LENGTH_UNSET;
        }

        @Override
        public int read(byte[] buffer, int offset, int readLength) {
            return C.RESULT_END_OF_INPUT;
        }

        @Override
        public Uri getUri() {
            return null;
        }

        @Override
        public void close() {
        }
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }
}
