package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.content.Context;
import android.speech.SpeechRecognizer;

import com.google.android.exoplayer2.source.sabr.parser.parts.PoTokenStatusSabrPart.PoTokenStatus;
import com.liskovsoft.appupdatechecker2.InstallSpace;
import com.liskovsoft.appupdatechecker2.NotEnoughSpaceException;
import com.liskovsoft.appupdatechecker2.UpdateCheckException;
import com.liskovsoft.googlecommon.common.helpers.ConnectionErrors;
import com.liskovsoft.leanbackassistant.channels.UpdateRunLimit;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.ExoFormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.prefs.DebuggingData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.youtubeapi.videoinfo.V2.ClientAttempts;
import com.liskovsoft.youtubeapi.videoinfo.V2.WarmUps;
import com.liskovsoft.youtubeapi.videoinfo.V2.WebStoryboardLookup;
import com.liskovsoft.youtubeapi.videoinfo.V2.WebStoryboardLookup.Lookup;

import org.json.JSONArray;
import org.json.JSONException;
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

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

/**
 * The report the app sends against the contract: ElectricEelDataRestAPI/schema/submission.schema.json, from the server's repo
 * cloned next to this one (skipped when it isn't). Every field the report has must be declared there, with its type: a field
 * added here and not there fails.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class DiagnosticsContractTest {
    private static final FormatItem VP9_4K = ExoFormatItem.fromVideoSpec("3840,2160,60,vp9", false);
    private static final FormatItem AVC_FHD = ExoFormatItem.fromVideoSpec("1920,1080,30,avc", false);
    @Rule
    public TemporaryFolder mFolder = new TemporaryFolder();
    private PlayerFailureLog mLog;
    private VideoStartLog mVideoStarts;
    private int mSavedEngine;
    private String mSavedLastId;
    private long mSavedLastTime;
    private long mSavedLastFailureTs;
    private long mSavedLastStartTs;

    @Before
    public void setUp() {
        mLog = PlayerFailureLog.useForTesting(mFolder.getRoot());
        mVideoStarts = VideoStartLog.useForTesting(mFolder.getRoot());
        FormatAttempts.resetForTesting();
        PlayerCommands.resetForTesting();
        ProtectionStatuses.resetForTesting(null);
        // Cronet can't load under Robolectric
        mSavedEngine = PlayerTweaksData.instance(getContext()).getPlayerDataSource();
        PlayerTweaksData.instance(getContext()).setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP);
        DebuggingData debuggingData = DebuggingData.instance(getContext());
        mSavedLastId = debuggingData.getLastSubmissionId();
        mSavedLastTime = debuggingData.getLastSubmissionTime();
        mSavedLastFailureTs = debuggingData.getLastSubmittedFailureTs();
        mSavedLastStartTs = debuggingData.getLastSubmittedStartTs();
        // The players' tracks since the device booted, in each failure's state, one refused past the retries
        AudioTracksSinceBoot.resetForTesting();
        AudioTracksSinceBoot.init(getContext());
        AudioTracksSinceBoot.onBuilt();
        AudioTracksSinceBoot.onRefused();
        AudioTracksSinceBoot.onFailed();
    }

    @After
    public void tearDown() {
        FormatAttempts.sClock = System::currentTimeMillis;
        FormatAttempts.resetForTesting();
        PlayerCommands.resetForTesting();
        PlaybackSpeed.resetForTesting();
        Plays.resetForTesting();
        ProtectionStatuses.resetForTesting(null);
        PlayerFailureLog.useForTesting(null);
        VideoStartLog.useForTesting(null);
        VideoStarts.resetForTesting();
        AudioTracksSinceBoot.resetForTesting();
        // And the workers told with it (see BackgroundWork)
        LastState.resetForTesting(getContext());
        PlayerTweaksData.instance(getContext()).setPlayerDataSource(mSavedEngine);
        DebuggingData.instance(getContext()).setLastSubmission(mSavedLastId, mSavedLastFailureTs, mSavedLastStartTs, mSavedLastTime);
    }

    /**
     * Every kind of failure and every part of the report, as the app builds them
     */
    @Test
    public void theAppsReportIsTheContract() throws Exception {
        JsonSchemaValidator validator = new JsonSchemaValidator(readSchema());
        // The failures have their process's age
        VideoStarts.sProcessStart = () -> 4_000;
        VideoStarts.sClock = () -> 94_000;
        // Before the failures: the crash among them tells the same workers
        saveLastStateOfTheProcessBefore();
        recordEveryKind();
        recordVideoStarts();
        // One was sent before: the submission it follows
        DebuggingData.instance(getContext()).setLastSubmission("Q447CKS5", 0, 0, System.currentTimeMillis() - 60_000);

        // One signed in to the VR app too, whose authorization failed last
        JSONObject report = DiagnosticsReport.build(getContext(), account(), 2, 1, "AuthError: invalid_grant (www.youtube.com)",
                mLog.readAll(), mVideoStarts.readAll(), System.currentTimeMillis());

        assertEquals(Collections.emptyList(), validator.validate(report));

        // It's all there: a part missing would pass unchecked
        for (String part : Arrays.asList("schema", "submittedAt", "previousSubmission", "app", "system", "device", "playbackStats",
                "playerFailures", "videoStarts")) {
            assertTrue(part, report.has(part));
        }

        Set<String> kinds = new HashSet<>();
        JSONArray failures = report.getJSONArray("playerFailures");
        boolean hasProtection = false;

        for (int i = 0; i < failures.length(); i++) {
            kinds.add(failures.getJSONObject(i).getString("kind"));
            hasProtection |= failures.getJSONObject(i).has("protection");
        }

        // What the server made of the poToken, with a failure and in a start: checked against the schema
        assertTrue(hasProtection);
        // What the player was told and did, why an attempt began, the playback mode and where the sound goes: checked too
        assertTrue(failures.toString().contains("\"commands\""));
        // What told the media session, in a command and in a start's play, and whether the player has one
        assertTrue(failures.toString().contains("\"sender\":\"com.android.bluetooth\""));
        assertTrue(report.getJSONObject("app").getJSONObject("settings").has("mediaSession"));
        assertTrue(failures.toString().contains("\"embed\":true"));
        assertTrue(failures.toString().contains("\"" + FormatAttempts.REASON_AFTER_FAILURE + "\""));
        assertTrue(failures.toString().contains("\"playbackMode\""));
        assertTrue(report.getJSONObject("app").getJSONObject("settings").has("playbackMode"));
        assertTrue(report.getJSONObject("device").getJSONObject("audioOutput").has("mediaOutput"));
        // The tracks since the device booted, and the firmware: checked too
        assertTrue(failures.toString().contains("\"sinceBoot\""));
        assertTrue(failures.toString().contains("\"builtBeforeFirstFailure\":1"));
        assertTrue(report.getJSONObject("system").has("buildId"));
        assertTrue(report.getJSONArray("videoStarts").toString().contains("\"" + VideoStarts.STAGE_PROTECTION + "\""));

        assertEquals(new HashSet<>(Arrays.asList(PlayerFailure.KIND_ENGINE_ERROR, PlayerFailure.KIND_FORMAT_ERROR,
                PlayerFailure.KIND_UNPLAYABLE, PlayerFailure.KIND_EMPTY_FORMATS, PlayerFailure.KIND_STALL,
                PlayerFailure.KIND_TRACK_LOAD_ERROR, PlaybackHealth.KIND_NO_VIDEO, PlaybackHealth.KIND_VIDEO_FROZEN, PlaybackHealth.KIND_START_FROZEN,
                PlaybackHealth.KIND_FRAME_DROPS, PlaybackHealth.KIND_STALLS, PlaybackHealth.KIND_AUDIO_SILENT, PlaybackHealth.KIND_CLOCK_CRAWL, AppExits.KIND_CRASH,
                AppExits.KIND_APP_EXIT, UpdateErrors.KIND_UPDATE_ERROR, VoiceErrors.KIND_VOICE_ERROR, BrowseErrors.KIND_BROWSE_ERROR)), kinds);
        // The E-AC3 that failed and the AAC that played
        assertEquals(2, report.getJSONObject("playbackStats").getJSONArray("formats").length());
        // Counted by the client too: TV's, over SABR, signed in
        JSONObject clientPlays = report.getJSONObject("playbackStats").getJSONArray("clients").getJSONObject(0);
        assertEquals("TV", clientPlays.getString("client"));
        assertEquals(clientPlays.getLong("plays"), clientPlays.getLong("sabrPlays"));
        assertEquals(clientPlays.getLong("plays"), clientPlays.getLong("signedInPlays"));
        JSONObject accounts = report.getJSONObject("app").getJSONObject("accounts");
        assertEquals(1, accounts.getInt("vrSignedIn"));
        assertEquals("AuthError: invalid_grant (www.youtube.com)", accounts.getString("vrSignInError"));
        assertTrue(report.getJSONArray("videoStarts").toString().contains("\"signedIn\":true"));
        assertTrue(failures.toString().contains("\"signedIn\":true"));
        assertEquals(5, report.getJSONArray("videoStarts").length());
        // The run's first start's warm-ups, where a start that never played had the device, one paused: checked too
        String starts = report.getJSONArray("videoStarts").toString();
        assertTrue(starts.contains("\"warmUps\""));
        // What a warm-up's step ran
        assertTrue(starts.contains("\"detail\":\"player JS load (first of run) 2.4 s"));
        assertTrue(starts.contains("\"availMemMb\""));
        assertTrue(starts.contains("\"" + VideoStart.OUTCOME_PAUSED + "\""));
        // How a start's play went on: its pauses and how it ended
        assertTrue(starts.contains("\"play\""));
        // Its comments' loads and its /next requests: checked too
        assertTrue(starts.contains("\"comments\""));
        assertTrue(starts.contains("\"nextRequests\""));
        assertTrue(starts.contains("\"largePreviews\""));
        assertTrue(starts.contains("\"unauthorizedMs\""));
        assertTrue(starts.contains("\"pauseCounts\""));
        assertTrue(starts.contains("\"sender\":\"android KEYCODE_MEDIA_PAUSE\""));
        assertTrue(starts.contains("\"resumedBy\""));
        assertTrue(starts.contains("\"end\":\"" + Plays.END_REPLACED + "\""));
        // A load's track by its type, its server's domain, and the subtitles' settings
        assertTrue(failures.toString().contains("\"" + PlayerFailure.TRACK_TEXT + "\""));
        assertTrue(failures.toString().contains("\"host\""));
        assertTrue(report.getJSONObject("app").getJSONObject("settings").has("subtitles"));
        // The playback speed: of the failure, of the time each attempt and each play played, of a start's first seconds
        assertEquals(1.5, failures.getJSONObject(0).getJSONObject("settings").getDouble("speed"), 0);
        assertTrue(failures.toString().contains("\"speeds\":[{\"speed\":1.5,\"playedMs\":"));
        assertTrue(starts.contains("\"speeds\":[{\"speed\":1.5,\"playedMs\":"));
        assertTrue(starts.contains("\"speed\":1.5,\"rendered\""));
        // A command to play other formats
        assertTrue(failures.toString().contains("\"event\":\"format\""));
        // A resume: where it started, with what, and the frames decoded to get there
        assertTrue(report.getJSONArray("videoStarts").toString().contains("\"positionMs\""));
        assertTrue(report.getJSONArray("videoStarts").toString().contains("\"" + VideoStarts.STAGE_TO_POSITION + "\""));
        // A failed update check: each URL tried, with the answer or the error, and the check's attempt
        assertTrue(failures.toString().contains("\"tries\""));
        assertTrue(failures.toString().contains("\"connectionError\":\"" + ConnectionErrors.NO_ADDRESS + "\""));
        assertTrue(failures.toString().contains("\"retryInMs\":20000"));
        assertTrue(failures.toString().contains("\"version\":\"32.90.1\""));
        // An install refused for want of storage: the storage's numbers
        assertTrue(failures.toString().contains("\"trigger\":\"" + UpdateErrors.TRIGGER_INSTALL + "\""));
        assertTrue(failures.toString().contains("\"space\":{\"apkBytes\":43095571"));
        // A crash's process: what it was started for, the worker running, the last one's heap, and its other threads
        JSONObject crash = null;

        for (int i = 0; i < failures.length(); i++) {
            if (AppExits.KIND_CRASH.equals(failures.getJSONObject(i).getString("kind"))) {
                crash = failures.getJSONObject(i).getJSONObject("details");
            }
        }

        assertEquals("worker UpdateChannelsWorker", crash.getString("startedBy"));
        assertEquals("GDriveBackupWorker", crash.getJSONArray("workers").getJSONObject(0).getString("name"));
        assertEquals(UpdateRunLimit.REACHED_TIME_LIMIT, crash.getJSONObject("lastWork").getString("ended"));
        assertEquals(352, crash.getJSONObject("lastWork").getInt("heapUsedMb"));
        // The test's own thread runs code that isn't the platform's
        assertTrue(crash.getJSONArray("threads").length() > 0);
        assertTrue(crash.getJSONArray("threads").getJSONObject(0).getJSONArray("frames").length() > 0);
        assertTrue(crash.has("threadsIdle"));
        // The process before's last state, with the run's first start: what ran in it and its memory by kind, checked against the
        // schema (a field of it not declared there fails, see aFieldNotInTheContractFails)
        JSONObject lastState = null;
        JSONArray videoStarts = report.getJSONArray("videoStarts");

        for (int i = 0; i < videoStarts.length(); i++) {
            JSONObject previousExit = videoStarts.getJSONObject(i).optJSONObject("previousExit");

            if (previousExit != null) {
                lastState = previousExit.getJSONObject("lastState");
            }
        }

        assertEquals("worker UpdateChannelsWorker", lastState.getString("startedBy"));
        assertTrue(lastState.has("startedByAfterMs"));
        assertEquals("GDriveBackupWorker", lastState.getJSONArray("workers").getJSONObject(0).getString("name"));
        assertEquals(7, lastState.getJSONObject("lastWork").getInt("rows"));
        assertEquals(384, lastState.getJSONObject("lastWork").getInt("heapMaxMb"));
        assertEquals(391, lastState.getJSONObject("memory").getInt("pssMb"));
        assertEquals(53, lastState.getJSONObject("memory").getInt("javaMb"));
        assertEquals(41, lastState.getJSONObject("memory").getInt("graphicsMb"));
        assertTrue(lastState.has("savedAgoMs"));
    }

    /**
     * A process before this one with no screen (3VJH4Y29 #1): one worker ended at its time limit, another runs, and its last state is
     * saved with them and its memory by kind (9XMZ646Y #1), taken for the worker's start or end. The run's first start tells it (see
     * AppExits#describePreviousExit).
     */
    private void saveLastStateOfTheProcessBefore() throws JSONException {
        LastState.resetForTesting(getContext());
        LastState.sPid = () -> 4242;
        JSONObject memory = new JSONObject().put("pssMb", 391).put("javaMb", 53).put("nativeMb", 210).put("codeMb", 62)
                .put("stackMb", 1).put("graphicsMb", 41).put("privateOtherMb", 14).put("systemMb", 10);
        LastState.sMemorySummary = () -> memory;
        BackgroundWork.sHeap = () -> new long[]{352, 384};
        BackgroundWork.start(null, "UpdateChannelsWorker").end(UpdateRunLimit.REACHED_TIME_LIMIT, 7);
        BackgroundWork.start(null, "GDriveBackupWorker");
        LastState.onBackgroundWork(getContext());
        // This process's from here
        LastState.sPid = android.os.Process::myPid;
    }

    /**
     * Each way of starting a video in the schema is one the app records, and the other way round
     */
    @Test
    public void theSchemasTriggersAreTheAppsTriggers() throws Exception {
        JSONArray triggers = readSchema().getJSONObject("$defs").getJSONObject("VideoStart").getJSONObject("properties")
                .getJSONObject("trigger").getJSONArray("enum");
        Set<String> schemaTriggers = new HashSet<>();

        for (int i = 0; i < triggers.length(); i++) {
            schemaTriggers.add(triggers.getString(i));
        }

        assertEquals(new HashSet<>(Arrays.asList(VideoStart.TRIGGER_OPEN, VideoStart.TRIGGER_INTENT, VideoStart.TRIGGER_COLD_INTENT,
                VideoStart.TRIGGER_REMOTE, VideoStart.TRIGGER_NEXT, VideoStart.TRIGGER_PREVIOUS, VideoStart.TRIGGER_SUGGESTION,
                VideoStart.TRIGGER_AUTOPLAY, VideoStart.TRIGGER_QUEUE, VideoStart.TRIGGER_RELOAD)), schemaTriggers);
    }

    /**
     * Each kind in the schema is one the app records, and the other way round
     */
    @Test
    public void theSchemasKindsAreTheAppsKinds() throws Exception {
        JSONArray kinds = readSchema().getJSONObject("$defs").getJSONObject("FailureKind").getJSONArray("enum");
        Set<String> schemaKinds = new HashSet<>();

        for (int i = 0; i < kinds.length(); i++) {
            schemaKinds.add(kinds.getString(i));
        }

        assertEquals(new HashSet<>(Arrays.asList(PlayerFailure.KIND_ENGINE_ERROR, PlayerFailure.KIND_FORMAT_ERROR,
                PlayerFailure.KIND_UNPLAYABLE, PlayerFailure.KIND_EMPTY_FORMATS, PlayerFailure.KIND_STALL,
                PlayerFailure.KIND_TRACK_LOAD_ERROR, PlaybackHealth.KIND_NO_VIDEO, PlaybackHealth.KIND_VIDEO_FROZEN, PlaybackHealth.KIND_START_FROZEN,
                PlaybackHealth.KIND_FRAME_DROPS, PlaybackHealth.KIND_STALLS, PlaybackHealth.KIND_AUDIO_SILENT, PlaybackHealth.KIND_CLOCK_CRAWL, AppExits.KIND_CRASH,
                AppExits.KIND_APP_EXIT, UpdateErrors.KIND_UPDATE_ERROR, VoiceErrors.KIND_VOICE_ERROR, BrowseErrors.KIND_BROWSE_ERROR)), schemaKinds);
    }

    /**
     * The server's example (its tests post it) keeps to the contract too
     */
    @Test
    public void theServersExampleIsTheContract() throws Exception {
        File example = new File(getServerRepo(), "examples/submission.json");
        assumeTrue(example.isFile());

        JsonSchemaValidator validator = new JsonSchemaValidator(readSchema());

        assertEquals(Collections.emptyList(), validator.validate(new JSONObject(read(example))));
    }

    /**
     * The schema's own check catches what it should
     */
    @Test
    public void aFieldNotInTheContractFails() throws Exception {
        JsonSchemaValidator validator = new JsonSchemaValidator(readSchema());
        JSONObject report = DiagnosticsReport.build(getContext(), null, 0, Collections.emptyList(), Collections.emptyList(),
                System.currentTimeMillis());
        report.getJSONObject("app").put("somethingNew", 1);
        report.getJSONObject("system").put("sdkInt", "34");

        List<String> errors = validator.validate(report);

        assertTrue(errors.toString(), errors.contains("$.app.somethingNew: not in the schema"));
        assertTrue(errors.toString(), errors.stream().anyMatch(error -> error.startsWith("$.system.sdkInt:")));
    }

    /**
     * As the player records them: one with every kind of stage, one with as little as there can be (no client, protocol or
     * frame), one that never played, and a resume (where it started, with what, and the frames decoded to get there)
     */
    private void recordVideoStarts() {
        VideoStartFixture fixture = new VideoStartFixture();
        VideoStarts.sRecorder = start -> {
            fixture.recorded.add(start);
            mVideoStarts.record(start);
        };
        VideoStarts.sFramesRecorder = mVideoStarts::addFrames;
        // How a start's play went on, added to it as its frames are, timed on the starts' clock
        Plays.sWriter = mVideoStarts::addPlay;
        Plays.sClock = () -> fixture.now;
        // What the server made of the poToken, in the buffering
        VideoStarts.sProtection = (videoId, fromMs, toMs) -> Collections.singletonList(
                new VideoStart.Stage(VideoStarts.STAGE_PROTECTION, PoTokenStatus.OK.name(), 1, fromMs + 400, fromMs + 400));
        // The run's first: the warm-ups before it, one done and one still going
        fixture.warmUps.add(new WarmUps.Run(VideoStartFixture.T0 - 9_400, VideoStartFixture.T0 - 6_100, Arrays.asList(
                new WarmUps.Step("player data", VideoStartFixture.T0 - 9_400, VideoStartFixture.T0 - 6_950, "ready",
                        "player JS load (first of run) 2.4 s, player preprocess (912 KB) 1.9 s"),
                new WarmUps.Step("poToken", VideoStartFixture.T0 - 6_950, VideoStartFixture.T0 - 6_100, "got"))));
        fixture.warmUps.add(new WarmUps.Run(VideoStartFixture.T0 + 100, WarmUps.OPEN, Collections.singletonList(
                new WarmUps.Step("translation languages", VideoStartFixture.T0 + 100, WarmUps.OPEN, null))));
        // The device's, as a start that never played has it
        VideoStarts.sState = () -> DeviceCapabilities.buildStartState(getContext());
        // The process before's last state, as the run's first start has it (see #saveLastStateOfTheProcessBefore)
        VideoStarts.sPreviousExit = () -> AppExits.describePreviousExit(getContext());
        fixture.slowStart();
        VideoStarts.sProtection = (videoId, fromMs, toMs) -> Collections.emptyList();
        VideoStarts.onFrames(new PlaybackHealth.StartFrames(VideoStartFixture.VIDEO_ID, 10_000, 40, 120, 1, 4_500,
                new PlaybackHealth.StartAudioClock(1, 1, 0, 1, 480, 0)));
        // Its play: paused by the media session, played on by the user, till the next video's start plays
        PlayerCommands.onPlayWhenReady(false, PlayerCommands.SOURCE_MEDIA_SESSION, "android KEYCODE_MEDIA_PAUSE", 29_234);
        PlayerCommands.onPlayWhenReady(true, PlayerCommands.SOURCE_APP, 29_240);
        // Its metadata failed, asked again; the end waited for the next video, gave up, and Next waits again
        Plays.onMetadataAsked(VideoStartFixture.VIDEO_ID, Plays.METADATA_START);
        Plays.onMetadataDone(VideoStartFixture.VIDEO_ID, Plays.METADATA_FAILED, "HTTP 429 (www.youtube.com)");
        Plays.onMetadataAsked(VideoStartFixture.VIDEO_ID, Plays.METADATA_END);
        Plays.onNextWait(Plays.METADATA_END);
        Plays.onMetadataDone(VideoStartFixture.VIDEO_ID, Plays.METADATA_FAILED, "timed out (www.youtube.com)");
        Plays.onNextWaitEnd(Plays.NEXT_WAIT_GAVE_UP);
        Plays.onMetadataAsked(VideoStartFixture.VIDEO_ID, Plays.METADATA_NEXT);
        Plays.onNextWait(Plays.METADATA_NEXT);
        // Its comments failed and loaded on their next try; one page had none. Its /next refused after a 401 and a new token
        Plays.onCommentsAsked(VideoStartFixture.VIDEO_ID, Plays.COMMENTS_OPEN);
        Plays.onCommentsDone(VideoStartFixture.VIDEO_ID, Plays.COMMENTS_FAILED, -1, null, "HTTP 403 (www.youtube.com)");
        Plays.onCommentsAsked(VideoStartFixture.VIDEO_ID, Plays.COMMENTS_RETRY);
        Plays.onCommentsDone(VideoStartFixture.VIDEO_ID, Plays.COMMENTS_OK, 20, null, null);
        Plays.onCommentsAsked(VideoStartFixture.VIDEO_ID, Plays.COMMENTS_MORE);
        Plays.onCommentsDone(VideoStartFixture.VIDEO_ID, Plays.COMMENTS_EMPTY, 0, "no itemSectionContinuation", null);
        // Its larger seek previews: each way a lookup goes
        for (Lookup lookup : Arrays.asList(
                new Lookup(VideoStartFixture.VIDEO_ID, VideoStartFixture.T0, 249, WebStoryboardLookup.RESULT_OK, "320x180", null, null),
                new Lookup(VideoStartFixture.VIDEO_ID, VideoStartFixture.T0, 147, WebStoryboardLookup.RESULT_NONE, null,
                        "LOGIN_REQUIRED: Sign in to confirm your age", null),
                new Lookup(VideoStartFixture.VIDEO_ID, VideoStartFixture.T0, 190, WebStoryboardLookup.RESULT_REFUSED, null,
                        "HTTP 429 (www.youtube.com)", null),
                new Lookup(VideoStartFixture.VIDEO_ID, VideoStartFixture.T0, 20_000, WebStoryboardLookup.RESULT_FAILED, null, null,
                        new IllegalStateException(new UnknownHostException("www.youtube.com"))),
                new Lookup(VideoStartFixture.VIDEO_ID, VideoStartFixture.T0, -1, WebStoryboardLookup.RESULT_PAUSED, null, null, null))) {
            Plays.onLargePreviews(VideoStartFixture.VIDEO_ID, LargePreviews.toJson(lookup), LargePreviews.isFailure(lookup));
        }

        NextRequests.Request refused = new NextRequests.Request(VideoStartFixture.T0 + 1_000, "metadata", VideoStartFixture.VIDEO_ID,
                NextRequests.RESULT_HTTP_ERROR);
        refused.ms = 9_704;
        refused.code = 403;
        refused.protocol = "h2";
        refused.contentType = "application/json";
        refused.bytes = 120;
        refused.reused = false;
        refused.dnsMs = 7;
        refused.connectMs = 90;
        refused.tlsMs = 60;
        refused.waitMs = 8_400;
        refused.headersMs = 9_700;
        refused.bodyMs = 4;
        refused.unauthorizedMs = 1_100;
        refused.tokenMs = 150;
        refused.tokenMade = true;
        refused.body = "{ \"error\": { \"code\": 403, \"message\": \"The caller does not have permission\" } }";
        Plays.onNextRequest(refused);
        NextRequests.Request failed = new NextRequests.Request(VideoStartFixture.T0 + 12_000, "comments", null,
                NextRequests.RESULT_FAILED);
        failed.ms = 10_000;
        failed.error = "timed out (www.youtube.com)";
        Plays.onNextRequest(failed);

        fixture.at(20_000);
        VideoStarts.start("bare", VideoStart.TRIGGER_REMOTE);
        VideoStarts.onFetch("bare");
        fixture.at(23_000);
        VideoStarts.onFormats("bare", null);
        VideoStarts.onPrepare();
        VideoStarts.onPlaying(false);

        fixture.at(50_000);
        VideoStarts.start("resumed", VideoStart.TRIGGER_OPEN);
        VideoStarts.onFetch("resumed");
        fixture.at(50_200);
        VideoStarts.onFormats("resumed", "TV");
        VideoStarts.onSignedIn("resumed", true);
        VideoStarts.onPrepare();
        fixture.at(52_700);
        VideoStarts.onFirstFrame(new VideoStarts.FirstFrame(41_200, "3840x2160 vp09 60fps", 25_000, 297, VideoStartFixture.T0 + 51_000));
        VideoStarts.onPlaying(true);

        // Ready and paused when its time was up
        fixture.at(60_000);
        VideoStarts.start("paused", VideoStart.TRIGGER_SUGGESTION);
        VideoStarts.onFetch("paused");
        fixture.at(61_100);
        VideoStarts.onFormats("paused", "TV");
        VideoStarts.onPrepare();
        fixture.at(63_300);
        VideoStarts.onFirstFrame();
        VideoStarts.onPlayerState(true, false);
        fixture.at(75_000);
        fixture.fireGiveUp();

        // Not playing a minute after its action: given up (15 s after it, it was only late)
        fixture.at(80_000);
        VideoStarts.start("stuck", VideoStart.TRIGGER_NEXT);
        VideoStarts.onFetch("stuck");
        fixture.at(95_000);
        fixture.fireGiveUp();
        fixture.at(140_000);
        fixture.fireGiveUp();
    }

    /**
     * Each reason an attempt began the schema has is one the app records, and the other way round
     */
    @Test
    public void theSchemasAttemptReasonsAreTheAppsReasons() throws Exception {
        JSONArray reasons = readSchema().getJSONObject("$defs").getJSONObject("FormatPair").getJSONObject("properties")
                .getJSONObject("reason").getJSONArray("enum");
        Set<String> schemaReasons = new HashSet<>();

        for (int i = 0; i < reasons.length(); i++) {
            schemaReasons.add(reasons.getString(i));
        }

        assertEquals(new HashSet<>(Arrays.asList(FormatAttempts.REASON_FIRST, FormatAttempts.REASON_FORMATS_CHANGED,
                FormatAttempts.REASON_AFTER_FAILURE, FormatAttempts.REASON_USER_SELECTED, FormatAttempts.REASON_SPEED_CODEC,
                FormatAttempts.REASON_SPEED_QUALITY, FormatAttempts.REASON_DROPPED_LATELY, FormatAttempts.REASON_DISPLAY_SIZE,
                FormatAttempts.REASON_LOWERED, FormatAttempts.REASON_RAISED, FormatAttempts.REASON_PREVIEW)),
                schemaReasons);
    }

    /**
     * Each trigger and result of a load of a play's metadata, and each outcome of its wait for the next video, the schema has is one the
     * app records, and the other way round
     */
    @Test
    public void theSchemasMetadataLoadsAndNextWaitsAreTheApps() throws Exception {
        JSONObject play = readSchema().getJSONObject("$defs").getJSONObject("VideoStart").getJSONObject("properties")
                .getJSONObject("play").getJSONObject("properties");
        JSONObject load = play.getJSONObject("metadata").getJSONObject("properties").getJSONObject("loads").getJSONObject("items")
                .getJSONObject("properties");
        JSONObject wait = play.getJSONObject("nextWait").getJSONObject("properties");

        assertEquals(new HashSet<>(Arrays.asList(Plays.METADATA_START, Plays.METADATA_RETRY, Plays.METADATA_END, Plays.METADATA_NEXT,
                Plays.METADATA_OTHER)), toSet(load.getJSONObject("trigger").getJSONArray("enum")));
        assertEquals(new HashSet<>(Arrays.asList(Plays.METADATA_OK, Plays.METADATA_FAILED, Plays.METADATA_CANCELLED)),
                toSet(load.getJSONObject("result").getJSONArray("enum")));
        assertEquals(new HashSet<>(Arrays.asList(Plays.METADATA_END, Plays.METADATA_NEXT)),
                toSet(wait.getJSONObject("by").getJSONArray("enum")));
        assertEquals(new HashSet<>(Arrays.asList(Plays.NEXT_WAIT_OPENED, Plays.NEXT_WAIT_GAVE_UP, Plays.NEXT_WAIT_NONE, Plays.NEXT_WAIT_ROW)),
                toSet(wait.getJSONObject("outcome").getJSONArray("enum")));
    }

    /**
     * Each wait of a load of Home the schema has is one the app times, and the other way round. All of them, so one added to the app
     * alone fails.
     */
    @Test
    public void theSchemasHomeWaitsAreTheApps() throws Exception {
        JSONArray names = readSchema().getJSONObject("properties").getJSONObject("homeLoads").getJSONObject("items")
                .getJSONObject("properties").getJSONObject("waits").getJSONObject("items").getJSONObject("properties")
                .getJSONObject("name").getJSONArray("enum");
        Set<String> appNames = new HashSet<>();

        for (Field field : HomeLoads.class.getFields()) {
            if (field.getName().startsWith("WAIT_")) {
                appNames.add((String) field.get(null));
            }
        }

        assertTrue(appNames.contains(HomeLoads.WAIT_UNLOCALIZED_TITLES));
        assertEquals(appNames, toSet(names));
    }

    private static Set<String> toSet(JSONArray values) throws Exception {
        Set<String> result = new HashSet<>();

        for (int i = 0; i < values.length(); i++) {
            result.add(values.getString(i));
        }

        return result;
    }

    /**
     * Each outcome of a start the schema has is one the app records, and the other way round
     */
    @Test
    public void theSchemasOutcomesAreTheAppsOutcomes() throws Exception {
        JSONArray outcomes = readSchema().getJSONObject("$defs").getJSONObject("VideoStart").getJSONObject("properties")
                .getJSONObject("outcome").getJSONArray("enum");
        Set<String> schemaOutcomes = new HashSet<>();

        for (int i = 0; i < outcomes.length(); i++) {
            schemaOutcomes.add(outcomes.getString(i));
        }

        // Waiting is a look at a start going on: never recorded
        assertEquals(new HashSet<>(Arrays.asList(VideoStart.OUTCOME_PLAYED, VideoStart.OUTCOME_GAVE_UP, VideoStart.OUTCOME_LEFT,
                VideoStart.OUTCOME_REPLACED, VideoStart.OUTCOME_UNPLAYABLE, VideoStart.OUTCOME_PAUSED, VideoStart.OUTCOME_UPCOMING)),
                schemaOutcomes);
    }

    private void recordEveryKind() throws Exception {
        long[] now = {1_792_000_000_000L};
        FormatAttempts.sClock = () -> now[0];
        Video video = video("video");

        // A video playing: formats tried, offered, decoders, frames, a stall, segments loaded
        FormatAttempts.onNewVideo(getContext(), "video");
        FormatAttempts.onPrepare();
        FormatAttempts.onSource("TV", PlayerFailure.PROTOCOL_SABR, true);
        FormatAttempts.onRequest("rr1---sn-a.googlevideo.com");
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_51_EC3);
        FormatAttempts.onOffered(Arrays.asList(VP9_4K, AVC_FHD), Collections.singletonList(FormatItem.AUDIO_HQ_MP4A));
        FormatAttempts.onDecoder(true, "OMX.vendor.vp9.decoder");
        FormatAttempts.onDecoder(false, "c2.android.eac3.decoder");
        FormatAttempts.onVideoRendered();
        FormatAttempts.onLoad(500_000, 100);
        // At 1.5x: the time at each speed, in the attempts, the failures' settings, a start's frames and its play
        PlaybackSpeed.onChanged(1.5f);
        FormatAttempts.onPlaying(true);
        now[0] += 15_000;
        FormatAttempts.onDroppedFrames(4);
        FormatAttempts.onBuffering();
        now[0] += 2_000;
        FormatAttempts.onPlaying(true);
        FormatAttempts.onStreamFailed(false);
        // The same formats again, after the failure; then what the player was told and did
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_51_EC3);
        PlayerCommands.onNewVideo("video");
        PlayerCommands.onSeek(PlayerCommands.SOURCE_APP, 211_000);
        PlayerCommands.onState(com.google.android.exoplayer2.Player.STATE_BUFFERING, 211_000);
        PlayerCommands.onState(com.google.android.exoplayer2.Player.STATE_ENDED, 212_000);
        PlayerCommands.onPlayWhenReady(true, PlayerCommands.SOURCE_MEDIA_SESSION, "com.android.bluetooth", 212_000);
        // Told to play other formats (the user's pick in the quality menu), with what and why; the user picked the player's engine
        PlayerCommands.onFormat(PlayerCommands.SOURCE_APP, FormatAttempts.REASON_USER_SELECTED, VP9_4K, 212_000);
        PlayerCommands.onEngine("cronet", PlayerCommands.SOURCE_APP, 212_000);
        // Streamed by SABR: the server took the poToken, then wanted it again
        ProtectionStatuses.onStatus("video", PoTokenStatus.OK);
        ProtectionStatuses.onStatus("video", PoTokenStatus.PENDING);

        PlayerFailure.create(getContext(), PlayerFailure.KIND_ENGINE_ERROR)
                .video(video)
                .playback(17_000, 212_000, true)
                .formats(VP9_4K, FormatItem.AUDIO_51_EC3)
                .source("TV", PlayerFailure.PROTOCOL_SABR)
                .engineError(PlayerEventListener.ERROR_TYPE_RENDERER, PlayerEventListener.RENDERER_INDEX_AUDIO,
                        new IllegalStateException("AudioTrack init failed", new IOException("timeout")))
                .action("audio_hq_mp4a")
                .action("reload_video")
                .record();

        // The fallback works
        FormatAttempts.onTracks(VP9_4K, FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onVideoRendered();
        FormatAttempts.onAudioPlayed();

        // A card's preview's: its flag is in the schema
        PlayerFailure.create(getContext(), PlayerFailure.KIND_TRACK_LOAD_ERROR)
                .video(video)
                .embed(true)
                .position(30_000, 212_000)
                .http(404, "audio", null)
                .action("select_other_codec")
                .record();
        // A subtitle's, with its server's domain
        PlayerFailure.create(getContext(), PlayerFailure.KIND_TRACK_LOAD_ERROR)
                .video(video)
                .position(31_000, 212_000)
                .http(429, PlayerFailure.TRACK_TEXT, PlayerFailure.describeHost("www.youtube.com"), null)
                .record();
        PlayerFailure.create(getContext(), PlayerFailure.KIND_STALL).video(video).playback(40_000, 212_000, true)
                .action("reload_video").record();

        for (String kind : Arrays.asList(PlaybackHealth.KIND_NO_VIDEO, PlaybackHealth.KIND_VIDEO_FROZEN, PlaybackHealth.KIND_START_FROZEN, PlaybackHealth.KIND_FRAME_DROPS,
                PlaybackHealth.KIND_STALLS, PlaybackHealth.KIND_AUDIO_SILENT, PlaybackHealth.KIND_CLOCK_CRAWL)) {
            PlayerFailure.create(getContext(), kind).video(video).position(50_000, 212_000).formats(VP9_4K, FormatItem.AUDIO_HQ_MP4A)
                    .detail("renderedFrames", 1_200L).detail("droppedFrames", 40L).detail("silentMs", 15_000L).detail("stalls", 3)
                    .record();
        }

        now[0] += 20_000;
        FormatAttempts.onNewVideo(getContext(), "other"); // the first video is left: its formats are written

        // Another video's fetch: clients' answers
        Video other = video("other");
        List<ClientAttempts.Attempt> attempts = Arrays.asList(ClientAttempts.Attempt.http("TV", 403),
                ClientAttempts.Attempt.unplayable("WEB", "LOGIN_REQUIRED", "Sign in to confirm your age"),
                ClientAttempts.Attempt.exception("IOS", new IllegalStateException("timeout")),
                ClientAttempts.Attempt.nullResponse("INNERTUBE"), ClientAttempts.Attempt.noRegularFormats("MWEB"),
                ClientAttempts.Attempt.ok("ANDROID_VR_PICO").withSignedIn(true));
        PlayerFailure.create(getContext(), PlayerFailure.KIND_FORMAT_ERROR).video(other).playback(0, 0, false)
                .error(new IllegalStateException("fromNullable result is null")).clientAttempts(attempts).action("reload_video").record();
        PlayerFailure.create(getContext(), PlayerFailure.KIND_UNPLAYABLE).video(other).playability("LOGIN_REQUIRED", "Sign in")
                .clientAttempts(attempts).action("reload_video_30s").record();
        PlayerFailure.create(getContext(), PlayerFailure.KIND_EMPTY_FORMATS).video(other).playability("OK", null)
                .source("TV", null).action("reload_video").record();

        AppExits.recordCrash(getContext(), new Thread("main"), new IllegalStateException("Boom"));
        PlayerFailure.create(getContext(), AppExits.KIND_APP_EXIT).at(now[0] - 60_000).withoutState()
                .detail("reason", "anr").detail("description", "Input dispatching timed out").detail("process", getContext().getPackageName())
                .detail("foreground", true).detail("importance", 100).detail("status", 0).detail("lowMemoryKillReport", true)
                .detail("pssMb", 300L).detail("rssMb", 400L)
                .detail("mainThread", new JSONArray().put("\"main\" prio=5 tid=1 Blocked"))
                .record();

        // An update check that failed: a manifest that wasn't read, then an apk that wasn't one
        UpdateErrors.create(getContext(), new UpdateCheckException(UpdateCheckException.STAGE_MANIFEST, "Update manifest not read",
                Arrays.asList(new UpdateCheckException.Try("https://raw.githubusercontent.com/m.json", 31, -1, null, -1, null,
                                new IllegalStateException("Interrupted OkHttp request", new UnknownHostException("raw.githubusercontent.com"))),
                        new UpdateCheckException.Try("https://example.com/m.json", 400, 200, "text/html", 1_234, "<html>",
                                new JSONException("Value <html> cannot be converted to JSONObject"))), null),
                UpdateErrors.TRIGGER_STARTUP, 1, -1, false).record();
        UpdateErrors.create(getContext(), new UpdateCheckException(UpdateCheckException.STAGE_APK, "Update apk not downloaded",
                Collections.singletonList(new UpdateCheckException.Try("https://github.com/app.apk", 60_000, 200,
                        "application/vnd.android.package-archive", 5_000_000, null, new IllegalStateException("Cut after 60 s"))), "32.90.1"),
                UpdateErrors.TRIGGER_MANUAL, 2, 20_000, true).record();
        // Install update refused: 37 MiB free, all of it in the system's reserve
        InstallSpace.useForTesting(new InstallSpace.Disk(37L * 1024 * 1024, 6_240_665_600L, 0));
        InstallSpace space = InstallSpace.forInstall(getContext(), 43_095_571, 21_068_332);
        InstallSpace.useForTesting(null);
        UpdateErrors.create(getContext(), new UpdateCheckException(UpdateCheckException.STAGE_INSTALL, "Not enough space to install the update",
                Collections.emptyList(), "32.97", new NotEnoughSpaceException(space)), UpdateErrors.TRIGGER_INSTALL, 1, -1, true).record();

        VoiceErrors.create(getContext(), SpeechRecognizer.ERROR_NETWORK).record();
        // Home didn't load
        BrowseErrors.create(getContext(), new IllegalStateException("fromNullable result is null: HTTP 429 (www.youtube.com)"),
                new BrowseSection(MediaGroup.TYPE_HOME, "Home", BrowseSection.TYPE_ROW, -1)).record();

        FormatAttempts.end(getContext());
    }

    private static JSONObject readSchema() throws Exception {
        File schema = new File(getServerRepo(), "schema/submission.schema.json");
        assumeTrue("The server's repo isn't cloned next to this one: " + schema, schema.isFile());

        return new JSONObject(read(schema));
    }

    /**
     * ElectricEelDataRestAPI next to the repo this test runs in
     */
    private static File getServerRepo() {
        File dir = new File(System.getProperty("user.dir")).getAbsoluteFile();

        while (dir != null && !new File(dir, "settings.gradle").isFile()) {
            dir = dir.getParentFile();
        }

        return new File(dir != null ? dir.getParentFile() : new File("."), "ElectricEelDataRestAPI");
    }

    private static String read(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static Video video(String videoId) {
        Video video = new Video();
        video.videoId = videoId;
        return video;
    }

    private static Account account() {
        return (Account) Proxy.newProxyInstance(Account.class.getClassLoader(), new Class<?>[]{Account.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "getProfileName":
                    return "Contract_Profile";
                case "hashCode":
                    return System.identityHashCode(proxy);
                case "equals":
                    return proxy == args[0];
                default:
                    Class<?> type = method.getReturnType();
                    return type == boolean.class ? false : type == int.class ? 0 : null;
            }
        });
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }
}
