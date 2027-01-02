package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import android.content.Context;
import android.net.Uri;
import android.os.Looper;
import android.os.SystemClock;

import com.google.android.exoplayer2.C;
import androidx.annotation.Nullable;
import com.google.android.exoplayer2.source.chunk.Chunk;
import com.google.android.exoplayer2.upstream.DataSource;
import com.google.android.exoplayer2.upstream.Loader;
import com.google.android.exoplayer2.upstream.TransferListener;
import com.google.android.exoplayer2.util.MimeTypes;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.LoadsInFlight;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.audio.AudioSink;
import com.google.android.exoplayer2.ext.cronet.CronetDataSource;
import com.google.android.exoplayer2.source.sabr.DefaultSabrChunkSource.LiveAdHold;
import com.google.android.exoplayer2.source.sabr.GoogleVideoHosts;
import com.google.android.exoplayer2.source.sabr.SabrRefusedRequest;
import com.google.android.exoplayer2.source.sabr.parser.exceptions.BrokenPartError;
import com.google.android.exoplayer2.source.sabr.parser.exceptions.PoTokenError;
import com.google.android.exoplayer2.source.sabr.parser.exceptions.SabrProtocolError;
import com.google.android.exoplayer2.source.sabr.parser.exceptions.SabrReloadPlayerError;
import com.google.android.exoplayer2.source.sabr.parser.exceptions.UnknownPartError;
import com.google.android.exoplayer2.source.sabr.parser.parts.PoTokenStatusSabrPart.PoTokenStatus;
import com.google.android.exoplayer2.upstream.DataSpec;
import com.google.android.exoplayer2.upstream.HttpDataSource.HttpDataSourceException;
import com.google.android.exoplayer2.upstream.HttpDataSource.InvalidResponseCodeException;
import com.google.android.exoplayer2.upstream.Loader.UnexpectedLoaderException;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.AudioTracksSinceBoot;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.Connections;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.DeviceCapabilities;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.FormatAttempts;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.LiveAdHolds;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.LiveHeadWaits;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.LoadHolds;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlaybackSpeed;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.LoadErrors;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlaybackHealth;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlayerFailure;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlayerCommands;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlayerFailureLog;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.ProtectionStatuses;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.RendererWaits;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.VideoBuffer;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.VideoDecoderState;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.VideoStarts;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.AudioKeepAlive;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.AudioKeepAliveTest;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.FrameDropCodecs;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.FrameThinning;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.LineCaps;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.SoundCodecs;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.TunnelingFallback;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.renderer.DebugInfoMediaCodecVideoRenderer;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TrackSelectorManager;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TrackSelectorUtil;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.MediaTrack;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.ExoFormatItem;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlaybackRules;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.common.utils.NetworkEngineFallback;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.app.PoTokenGate;
import com.liskovsoft.youtubeapi.service.internal.MediaServiceData;
import com.liskovsoft.youtubeapi.videoinfo.V2.ClientAttempts;

import org.chromium.net.NetworkException;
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
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.shadows.ShadowToast;

import java.io.EOFException;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.net.ssl.SSLHandshakeException;

import io.reactivex.disposables.Disposable;
import io.reactivex.disposables.Disposables;
import okhttp3.Call;
import okhttp3.EventListener;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ErrorFixerControllerTest {
    private static final String HOST = "rr1---sn-test.googlevideo.com";
    private static final List<FormatItem> QUALITIES = Arrays.asList(
            ExoFormatItem.fromVideoSpec("3840,2160,30,vp9", false),
            ExoFormatItem.fromVideoSpec("3840,2160,30,avc", false),
            ExoFormatItem.fromVideoSpec("2560,1440,30,vp9", false),
            ExoFormatItem.fromVideoSpec("1280,720,30,vp9", false));
    /**
     * With their bitrates: VP9 of a 4K video
     */
    private static final List<FormatItem> BITRATES = Arrays.asList(
            videoFormat("vp09.00.51.08", "video/x-vnd.on2.vp9", 18_000_000, 3840, 2160),
            videoFormat("vp09.00.50.08", "video/x-vnd.on2.vp9", 8_900_000, 2560, 1440),
            videoFormat("vp09.00.41.08", "video/x-vnd.on2.vp9", 4_000_000, 1920, 1080),
            videoFormat("vp09.00.31.08", "video/x-vnd.on2.vp9", 2_000_000, 1280, 720),
            videoFormat("vp09.00.30.08", "video/x-vnd.on2.vp9", 1_000_000, 854, 480));
    @Rule
    public TemporaryFolder mFolder = new TemporaryFolder();
    private PlayerFailureLog mLog;
    private int mSavedEngine;
    private int mSavedDns;
    private boolean mSavedDnsFix;
    private boolean mSavedIpv6Test;
    private int mSavedMinVideoHeight;

    @Before
    public void setUp() throws Exception {
        mSavedMinVideoHeight = getPlayerData().getMinVideoHeight();
        getPlayerData().setMinVideoHeight(PlayerData.MIN_VIDEO_HEIGHT_DEFAULT);
        mLog = PlayerFailureLog.useForTesting(mFolder.getRoot());
        // Cronet can't load under Robolectric
        mSavedEngine = getTweaks().getPlayerDataSource();
        getTweaks().setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP);
        mSavedDns = getTweaks().getPreferredDnsType();
        mSavedDnsFix = getTweaks().isDnsFixEnabled();
        getTweaks().setDnsFixEnabled(true);
        mSavedIpv6Test = getGlobalPrefs().isIpv6TestEnabled();
        setTvPotRejected(false);
        setIpv6Working(null);
        getPlayerData().setTempVideoFormat(null);
        getPlayerData().setTempAudioFormat(null);
        // No segment loaded or loading
        VideoStarts.onPrepare();
        // Nor a line proven fast by another test's responses (see FormatAttempts#getProvenLineKbps)
        FormatAttempts.resetForTesting();
        // Nor a server asked of: another test's aren't this one's (see FormatAttempts#getHostNumber)
        FormatAttempts.onNewVideo(RuntimeEnvironment.getApplication(), "noHosts");
        FormatAttempts.onRequest("no.host.invalid");
        LoadErrors.resetForTesting();
        Connections.resetForTesting();
        Connections.onPrepare();
        LiveHeadWaits.resetForTesting();
        LiveAdHolds.resetForTesting();
        ProtectionStatuses.resetForTesting(null);
        NetworkEngineFallback.resetForTesting();
        FrameThinning.onNewVideo();
        ShadowToast.reset();
    }

    @After
    public void tearDown() throws Exception {
        getPlayerData().setMinVideoHeight(mSavedMinVideoHeight);
        PlayerFailureLog.useForTesting(null);
        getTweaks().setPlayerDataSource(mSavedEngine);
        getTweaks().setPreferredDnsType(mSavedDns);
        getTweaks().setDnsFixEnabled(mSavedDnsFix);
        getGlobalPrefs().setIpv6TestEnabled(mSavedIpv6Test);
        Utils.sHandler.removeCallbacksAndMessages(null);
        setTvPotRejected(false);
        setIpv6Working(null);
        VideoStarts.onPrepare();
        LoadErrors.resetForTesting();
        Connections.resetForTesting();
        LiveAdHolds.resetForTesting();
        ProtectionStatuses.resetForTesting(null);
        NetworkEngineFallback.resetForTesting();
        // A test's player played at its own speed (see ErrorFixerController#onPlay)
        PlaybackSpeed.onChanged(1f);
        FrameThinning.onNewVideo();
    }

    /**
     * A 403 of a stream that never played: the next client right away, then the video again
     */
    @Test
    public void aSourceErrorBeforePlayingRecordsTheClientSwitch() throws Exception {
        TestController controller = new TestController(video("dQw4w9WgXcQ"));

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new IOException("Response code: 403"));

        List<JSONObject> events = mLog.readAll();

        assertEquals(1, events.size());

        JSONObject event = events.get(0);
        assertEquals("engine_error", event.getString("kind"));
        assertEquals("dQw4w9WgXcQ", event.getString("videoId"));
        assertEquals(false, event.getBoolean("startedPlaying"));
        assertEquals("SOURCE", event.getJSONObject("error").getString("type"));
        assertEquals(-1, event.getJSONObject("error").getInt("rendererIndex"));
        assertEquals("IOException", event.getJSONObject("error").getString("class"));
        assertEquals("Response code: 403", event.getJSONObject("error").getString("message"));
        assertEquals("okhttp", event.getJSONObject("player").getString("engineSelected"));

        JSONArray actions = event.getJSONArray("actions");
        assertEquals(2, actions.length());
        assertEquals("switch_next_client_now", actions.getString(0));
        assertEquals("reload_video", actions.getString(1));
    }

    /**
     * 35D4G55J #2: TV's stream refused one video before it played, and the next client for all moved every video after it to
     * TV_SAMSUNG, whose DASH refused 9 more. The next client for that video only.
     */
    @Test
    public void aRefusedVideoThatNeverPlayedMovesThatVideoOnly() throws Exception {
        TestController controller = new TestController(video("U_wV-sB0d7s"), "TV");
        controller.mNextClient = "TV_SAMSUNG";

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new IOException("Response code: 403"));

        assertEquals(Arrays.asList("client_for_video:TV_SAMSUNG", "reload_video"), getActions(mLog.readAll().get(0)));
    }

    /**
     * The stream's video has no track this device plays (see TrackSelectorManager#hasNoPlayableVideo): its formats asked of the next
     * client, which may have others. Still none there: the user told, not reloaded again.
     */
    @Test
    public void noPlayableVideoTriesTheNextClientThenTellsTheUser() throws Exception {
        TestController controller = new TestController(video("U_wV-sB0d7s"), "TV");
        controller.mNextClient = "TV_SAMSUNG";

        noPlayableVideo(controller);
        noPlayableVideo(controller);

        List<JSONObject> events = mLog.readAll();
        assertEquals(Arrays.asList("client_for_video:TV_SAMSUNG", "reload_video"), getActions(events.get(0)));
        assertEquals(Collections.singletonList("tell_no_picture"), getActions(events.get(1)));
        assertEquals(1, controller.mReloads.size());
        assertEquals(RuntimeEnvironment.getApplication().getString(R.string.msg_no_playable_video), ShadowToast.getTextOfLatestToast());
        assertEquals("confirmed by a video frame only", 1, controller.mMarkedPicks);
    }

    /**
     * The next video is loading, the player's formats still the one before's: not this one's failure, nothing retried or told
     */
    @Test
    public void noPlayableVideoOfTheFormatsBeforeIsIgnored() throws Exception {
        TestController controller = new TestController(video("U_wV-sB0d7s"), "TV");
        controller.mNextClient = "TV_SAMSUNG";
        controller.mIsFormatOfVideo = false;

        noPlayableVideo(controller);

        assertEquals(0, controller.mReloads.size());
        assertNull(ShadowToast.getTextOfLatestToast());

        // Its own formats came: its first failure asks the next client
        controller.mIsFormatOfVideo = true;
        noPlayableVideo(controller);

        assertEquals(1, controller.mReloads.size());
    }

    /**
     * No other client to ask: the user told at once
     */
    @Test
    public void noPlayableVideoWithNoOtherClientTellsTheUser() throws Exception {
        TestController controller = new TestController(video("U_wV-sB0d7s"), "TV");

        noPlayableVideo(controller);

        assertEquals(Collections.singletonList("tell_no_picture"), getActions(mLog.readAll().get(0)));
        assertEquals(0, controller.mReloads.size());
        assertEquals(RuntimeEnvironment.getApplication().getString(R.string.msg_no_playable_video), ShadowToast.getTextOfLatestToast());
    }

    /**
     * A asked the next client, its reload told the user, B played, A opened again: the next client asked again, once
     */
    @Test
    public void noPlayableVideoOpenedAgainAfterAnotherTriesTheNextClientAgain() throws Exception {
        Video a = video("U_wV-sB0d7s");
        TestController controller = new TestController(a, "TV");
        controller.mNextClient = "TV_SAMSUNG";

        controller.onNewVideo(a);
        noPlayableVideo(controller);
        assertEquals(1, controller.mReloads.size());
        controller.onNewVideo(a); // its reload
        noPlayableVideo(controller);
        assertEquals("the reload's: the user told", 1, controller.mReloads.size());

        Video b = video("o8AoTn6F8As");
        controller.mVideo = b;
        controller.onNewVideo(b);
        controller.mVideo = a;
        controller.onNewVideo(a);
        noPlayableVideo(controller);
        assertEquals("opened again: the next client asked again", 2, controller.mReloads.size());
        noPlayableVideo(controller);
        assertEquals("once", 2, controller.mReloads.size());
    }

    private static void noPlayableVideo(TestController controller) {
        controller.onNoPlayableVideo(false);
    }

    /**
     * The same client refused another video too, soon after: its own (e.g. its n param), the next client for every video as before
     */
    @Test
    public void aClientThatRefusesTwoVideosIsSwitchedForAll() throws Exception {
        TestController controller = new TestController(video("U_wV-sB0d7s"), "TV");
        controller.mNextClient = "TV_SAMSUNG";

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new IOException("Response code: 403"));
        controller.mVideo = video("o8AoTn6F8As");
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new IOException("Response code: 403"));

        List<JSONObject> events = mLog.readAll();
        assertEquals(Arrays.asList("client_for_video:TV_SAMSUNG", "reload_video"), getActions(events.get(0)));
        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(events.get(1)));
    }

    /**
     * A video every client it's moved to refuses: moved a few times, then it stops there and the user is told, the run's client kept.
     * VKTHSY1C #1-#32: the run's client was switched 12 times in 50 s for one video refused on 9 clients. Played again, another lap.
     */
    @Test
    public void aVideoRefusedByEveryClientIsMovedAFewTimesThenStops() throws Exception {
        TestController controller = new TestController(video("9knYNjp95bs"), "TV_SAMSUNG");
        controller.mNextClient = "VISIONOS";

        for (int i = 0; i < 4; i++) {
            controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                    new IOException("Response code: 403"));
        }

        List<JSONObject> events = mLog.readAll();
        assertEquals(Arrays.asList("client_for_video:VISIONOS", "reload_video"), getActions(events.get(0)));
        assertEquals(Arrays.asList("forbidden_stop"), getActions(events.get(events.size() - 1)));
        assertEquals(3, controller.mReloads.size());

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new IOException("Response code: 403"));

        events = mLog.readAll();
        assertEquals(Arrays.asList("client_for_video:VISIONOS", "reload_video"), getActions(events.get(events.size() - 1)));
        assertEquals(4, controller.mReloads.size());
    }

    /**
     * KWBGDHPX #90-#98: TV_SAMSUNG's DASH refused three videos 70 min apart, and each was moved alone, since only a refusal in the last
     * 10 min counted. Whenever the refusal before was, with no video played on the client between: the client's, switched for all at
     * the second, and the failure says which video it refused before.
     */
    @Test
    public void aClientThatRefusesTwoVideosAnHourApartIsSwitchedForAll() throws Exception {
        TestController controller = new TestController(video("U_wV-sB0d7s"), "TV_SAMSUNG");
        controller.mNextClient = "VISIONOS";

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new IOException("Response code: 403"));
        assertEquals(Arrays.asList("client_for_video:VISIONOS", "reload_video"), getActions(getLastEvent()));

        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(70));
        controller.mVideo = video("o8AoTn6F8As");
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new IOException("Response code: 403"));

        JSONObject second = getLastEvent();
        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(second));
        assertEquals("U_wV-sB0d7s", second.getJSONObject("details").getString("clientRefusedBefore"));
    }

    /**
     * A video played on the client between the two refusals: it doesn't refuse them all, the second is moved alone
     */
    @Test
    public void aClientThatPlayedAVideoBetweenTwoRefusalsIsKept() throws Exception {
        TestController controller = new TestController(video("U_wV-sB0d7s"), "TV_SAMSUNG");
        controller.mNextClient = "VISIONOS";

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new IOException("Response code: 403"));
        controller.mVideo = video("dQw4w9WgXcQ");
        controller.onNewVideo(controller.mVideo);
        controller.onPlay();
        controller.mVideo = video("o8AoTn6F8As");
        controller.onNewVideo(controller.mVideo);
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new IOException("Response code: 403"));

        JSONObject second = getLastEvent();
        assertEquals(Arrays.asList("client_for_video:VISIONOS", "reload_video"), getActions(second));
        JSONObject details = second.optJSONObject("details");
        assertTrue(details == null || !details.has("clientRefusedBefore"));
    }

    /**
     * A client the video was moved to by a fix refused another video before: the run's client didn't refuse this one, and stays. The
     * video moves on.
     */
    @Test
    public void aSecondRefusalOnAClientTheVideoWasMovedToKeepsTheRunsClient() throws Exception {
        TestController controller = new TestController(video("U_wV-sB0d7s"), "VISIONOS");
        controller.mNextClient = "TV_DOWNGRADED";

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new IOException("Response code: 403"));
        controller.mVideo = video("o8AoTn6F8As");
        controller.mIsMovedForVideo = true;
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new IOException("Response code: 403"));

        assertEquals(Arrays.asList("client_for_video:TV_DOWNGRADED", "reload_video"), getActions(getLastEvent()));
    }

    /**
     * A video refused on every client it was moved to is the video's (see aVideoRefusedByEveryClientIsMovedAFewTimesThenStops): its
     * refusals say nothing of the client for the next video, which is moved alone
     */
    @Test
    public void aVideoRefusedOnEveryClientDoesntCountAgainstTheClient() throws Exception {
        TestController controller = new TestController(video("9knYNjp95bs"), "TV_SAMSUNG");
        controller.mNextClient = "VISIONOS";

        for (int i = 0; i < 4; i++) {
            controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                    new IOException("Response code: 403"));
        }

        assertEquals(Arrays.asList("forbidden_stop"), getActions(getLastEvent()));

        controller.mVideo = video("o8AoTn6F8As");
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new IOException("Response code: 403"));

        assertEquals(Arrays.asList("client_for_video:VISIONOS", "reload_video"), getActions(getLastEvent()));
    }

    /**
     * KWBGDHPX #1, #2, #67, #68: two films' protected media ("Media requires a DrmSessionManager") went temp_video_avc > reload_video
     * 11 times in 15 s and 14 times in 17 s. It's the video's, AVC's too: no fallback format, no reload, and the user is told it can't
     * be played here.
     */
    @Test
    public void protectedMediaStopsTheVideoWithNoFallbackNorReload() throws Exception {
        TestController controller = new TestController(video("21ex9zU6iWg"), "TV");

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_RENDERER, PlayerEventListener.RENDERER_INDEX_VIDEO,
                new IllegalStateException("Media requires a DrmSessionManager"));

        assertEquals(Arrays.asList("protected_stop"), getActions(getLastEvent()));
        assertEquals(0, controller.mReloads.size());
        assertEquals(0, controller.mRestarts.size());
        // One asked for before it would fail the same way
        assertEquals(1, controller.mCancels);
        assertNull(getPlayerData().getTempVideoFormat());
        assertEquals(RuntimeEnvironment.getApplication().getString(R.string.msg_protected_media), ShadowToast.getTextOfLatestToast());
    }

    /**
     * By the error's text, in the error or its causes: another renderer's error isn't protected media
     */
    @Test
    public void protectedMediaIsToldByItsError() {
        assertTrue(ErrorFixerController.isProtectedMedia(new IllegalStateException("Media requires a DrmSessionManager")));
        assertTrue(ErrorFixerController.isProtectedMedia(
                new RuntimeException("renderer", new IllegalStateException("Media requires a DrmSessionManager"))));
        assertFalse(ErrorFixerController.isProtectedMedia(new IllegalStateException("Buffer too small (3145728 < 3567728)")));
        assertFalse(ErrorFixerController.isProtectedMedia(new IllegalStateException()));
        assertFalse(ErrorFixerController.isProtectedMedia(null));
    }

    /**
     * KWBGDHPX #1, #67: protected media marked the format it was tried in failed (VP9 1080p24, AVC 1080p24), in the device's playback
     * counts too. It's the video's, every format of it fails: its format isn't marked. A renderer's other error still marks it.
     */
    @Test
    public void protectedMediaDoesntMarkItsFormatFailed() throws Exception {
        MediaTrack track = MediaTrack.forRendererIndex(TrackSelectorManager.RENDERER_INDEX_VIDEO);
        track.format = Format.createVideoSampleFormat("248", "video/x-vnd.on2.vp9", "vp9", 2_600_000, Format.NO_VALUE, 1920, 1080, 24,
                null, null);
        FormatItem vp9 = ExoFormatItem.from(track);
        TestController controller = new TestController(video("21ex9zU6iWg"));
        FormatAttempts.onNewVideo(RuntimeEnvironment.getApplication(), "21ex9zU6iWg");

        try {
            FormatAttempts.onTracks(vp9, FormatItem.AUDIO_HQ_MP4A);
            controller.onEngineError(PlayerEventListener.ERROR_TYPE_RENDERER, PlayerEventListener.RENDERER_INDEX_VIDEO,
                    new IllegalStateException("Media requires a DrmSessionManager"));
            FormatAttempts.onTracks(vp9, FormatItem.AUDIO_HQ_MP4A);
            controller.onEngineError(PlayerEventListener.ERROR_TYPE_RENDERER, PlayerEventListener.RENDERER_INDEX_VIDEO,
                    new IllegalStateException());

            List<JSONObject> events = mLog.readAll();
            assertEquals(2, events.size());
            assertEquals(Arrays.asList("protected_stop"), getActions(events.get(0)));
            assertFalse("failed".equals(events.get(0).getJSONObject("formats").getJSONObject("final").optString("videoStatus")));
            assertEquals("failed", events.get(1).getJSONObject("formats").getJSONObject("final").getString("videoStatus"));
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * 901AMFKK #5-#8: WEB, WEB_SAFARI and MWEB each stopped the video at the wall. The loader is told each as the lap counts it, so
     * another fix's move of the video passes over them (see VideoLoaderController#onClientRefused).
     */
    @Test
    public void theWallsLapTellsTheLoaderItsClients() throws Exception {
        TestController controller = new TestController(video("_uD5ateJ1R0"), "WEB", playerStub(atMs(59_917, 600_000)));
        controller.mProtocol = PlayerFailure.PROTOCOL_SABR;

        for (String client : Arrays.asList("WEB", "WEB_SAFARI", "MWEB")) {
            controller.mClient = client;
            controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                    new UnexpectedLoaderException(new PoTokenError(PoTokenStatus.PENDING)));
        }

        assertEquals(Arrays.asList("WEB", "WEB_SAFARI", "MWEB"), controller.mRefusedTold);
    }

    /**
     * A client whose fresh SABR session was refused for the video (901AMFKK #7's IOS) is told to the loader too
     */
    @Test
    public void aSabrRefusalTellsTheLoaderItsClient() throws Exception {
        TestController controller = new TestController(video("_uD5ateJ1R0"), "IOS");
        controller.mNextClient = "GEO";

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(freshSessionRefusal(38)));

        assertEquals(Arrays.asList("client_for_video:GEO", "reload_video"), getActions(getLastEvent()));
        assertEquals(Collections.singletonList("IOS"), controller.mRefusedTold);
    }

    /**
     * 901AMFKK #11-#13, signed out: after WEB, WEB_SAFARI and MWEB at the wall, VISIONOS's 403 moved the video to WEB again, a client
     * of its own lap, and the sign-in message came 6.7 s later. With no client left to move it to, it stops at the 403.
     */
    @Test
    public void aRefusalInAWallLapWithNoClientLeftStopsThere() throws Exception {
        TestController controller = new TestController(video("_uD5ateJ1R0"), "WEB", playerStub(atMs(0, 600_000)));
        controller.mProtocol = PlayerFailure.PROTOCOL_SABR;
        controller.mNextClient = "WEB";

        for (String client : Arrays.asList("WEB", "WEB_SAFARI", "MWEB")) {
            controller.mClient = client;
            controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                    new UnexpectedLoaderException(new PoTokenError(PoTokenStatus.PENDING)));
        }

        controller.mClient = "VISIONOS";
        controller.mProtocol = PlayerFailure.PROTOCOL_DASH;
        controller.mIsNoClientLeft = true;
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new InvalidResponseCodeException(403, "Forbidden", Collections.emptyMap(), dataSpec()));

        JSONObject stop = getLastEvent();
        assertEquals(Arrays.asList("attestation_stop_sign_in"), getActions(stop));
        assertTrue(stop.getJSONObject("details").getBoolean("noClientLeft"));
        assertEquals(Arrays.asList("WEB", "WEB_SAFARI", "MWEB"), toList(stop.getJSONObject("details").getJSONArray("wallClients")));
        assertEquals(Arrays.asList("WEB", "WEB_SAFARI", "MWEB", "VISIONOS"), controller.mRefusedTold);
        // The three walls' reloads, none for the 403
        assertEquals(3, controller.mReloads.size());
        assertEquals(RuntimeEnvironment.getApplication().getString(R.string.msg_attestation_sign_in), ShadowToast.getTextOfLatestToast());
    }

    /**
     * With a client left, the 403 in a wall lap moves the video to it, as before
     */
    @Test
    public void aRefusalInAWallLapWithAClientLeftMovesTheVideoOn() throws Exception {
        TestController controller = new TestController(video("_uD5ateJ1R0"), "WEB", playerStub(atMs(0, 600_000)));
        controller.mProtocol = PlayerFailure.PROTOCOL_SABR;
        controller.mNextClient = "ANDROID_VR";
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new PoTokenError(PoTokenStatus.PENDING)));

        controller.mClient = "VISIONOS";
        controller.mProtocol = PlayerFailure.PROTOCOL_DASH;
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new InvalidResponseCodeException(403, "Forbidden", Collections.emptyMap(), dataSpec()));

        assertEquals(Arrays.asList("client_for_video:ANDROID_VR", "reload_video"), getActions(getLastEvent()));
    }

    /**
     * No wall lap: a video refused with every other client passed over is moved or switched as before, it isn't told a bot check
     */
    @Test
    public void aRefusalWithNoClientLeftOutsideAWallLapIsntTheWalls() throws Exception {
        TestController controller = new TestController(video("U_wV-sB0d7s"), "VISIONOS");
        controller.mNextClient = "TV_DOWNGRADED";
        controller.mIsNoClientLeft = true;

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new InvalidResponseCodeException(403, "Forbidden", Collections.emptyMap(), dataSpec()));

        assertEquals(Arrays.asList("client_for_video:TV_DOWNGRADED", "reload_video"), getActions(getLastEvent()));
    }

    /**
     * A client the video was moved to by a fix stops it at the wall, with no client left to move it to: it stops there, before the lap
     * comes round
     */
    @Test
    public void aWallOnAClientTheVideoWasMovedToWithNoClientLeftStops() throws Exception {
        TestController controller = new TestController(video("8sHlc2tz23w"), "WEB_SAFARI", playerStub(atMs(59_917, 600_000)));
        controller.mProtocol = PlayerFailure.PROTOCOL_SABR;
        controller.mIsMovedForVideo = true;
        controller.mNextClient = "IOS";
        controller.mIsNoClientLeft = true;

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new PoTokenError(PoTokenStatus.PENDING)));

        assertEquals(Arrays.asList("attestation_stop_sign_in"), getActions(getLastEvent()));
        assertEquals(0, controller.mReloads.size());
    }

    /**
     * 901AMFKK #1-#3: VISIONOS's DASH refused a segment 8 s into a play, the video played on 18.5 s to 0:59.9, and the reload after its
     * engine error spent 7.0 s on the next client's formats. The fix is picked when the segment is refused, once for the source, and
     * its formats fetched while the buffer plays out; the engine error only reloads, at once, and switches nothing more.
     */
    @Test
    public void aSegmentRefusedWhileItPlaysHasItsFixPickedAndItsFormatsFetchedThen() throws Exception {
        Video video = video("vZIXSQlzJKA");
        Map<String, Object> answers = atMs(41_000, 600_000);
        answers.put("getBufferedPositionMs", 59_900L);
        TestController controller = new TestController(video, "VISIONOS", playerStub(answers));
        controller.mProtocol = PlayerFailure.PROTOCOL_DASH;
        controller.mSwitchedTo = "TV_DOWNGRADED";
        controller.onNewVideo(video);
        controller.onPlay();
        PlayerFailure audio = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlayerFailure.KIND_TRACK_LOAD_ERROR);

        controller.onMediaRefused(audio);
        audio.record();

        assertEquals(Arrays.asList("switch_next_client:TV_DOWNGRADED", "prefetch_formats"), getActions(getLastEvent()));
        assertEquals(1, controller.mSwitches);
        assertEquals(1, controller.mReloadPrefetches);
        assertEquals(0, controller.mReloads.size());

        // The other track's refusal follows: picked already
        controller.onMediaRefused(PlayerFailure.create(RuntimeEnvironment.getApplication(), PlayerFailure.KIND_TRACK_LOAD_ERROR));
        assertEquals(1, controller.mSwitches);
        assertEquals(1, controller.mReloadPrefetches);

        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMillis(18_500));
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new InvalidResponseCodeException(403, "Forbidden", Collections.emptyMap(), dataSpec()));

        JSONObject stop = getLastEvent();
        assertEquals(Arrays.asList("prepared_fix", "reload_video"), getActions(stop));
        assertTrue(stop.getJSONObject("details").getLong("fixPreparedMsAgo") >= 18_500);
        assertEquals(1, controller.mSwitches);
        assertEquals(Collections.singletonList(0), controller.mReloads);
    }

    /**
     * The video's own client (picked for it, or remembered) refused the segment: dropped then, as its engine error would, not the
     * run's client switched
     */
    @Test
    public void aSegmentRefusedByTheVideosOwnClientDropsThePickThen() throws Exception {
        Video video = video("icZLmzcnF3A");
        TestController controller = new TestController(video, "VISIONOS", playerStub(atMs(41_000, 600_000)));
        controller.mProtocol = PlayerFailure.PROTOCOL_DASH;
        controller.mPickToDrop = "VISIONOS";
        controller.onNewVideo(video);
        controller.onPlay();
        PlayerFailure refusal = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlayerFailure.KIND_TRACK_LOAD_ERROR);

        controller.onMediaRefused(refusal);
        refusal.record();

        assertEquals(Arrays.asList("drop_client_pick:VISIONOS", "prefetch_formats"), getActions(getLastEvent()));
        assertEquals(0, controller.mSwitches);
        assertEquals(1, controller.mReloadPrefetches);
    }

    /**
     * Another source opened since the fix was picked (e.g. the user picked a format, another fix reloaded it): its refusal is its own,
     * fixed as before
     */
    @Test
    public void aFixPickedForTheSourceBeforeIsntThisSourcesFix() throws Exception {
        Video video = video("vZIXSQlzJKA");
        TestController controller = new TestController(video, "VISIONOS", playerStub(atMs(41_000, 600_000)));
        controller.mProtocol = PlayerFailure.PROTOCOL_DASH;
        controller.mSwitchedTo = "TV_DOWNGRADED";
        controller.onNewVideo(video);
        controller.onPlay();
        controller.onMediaRefused(PlayerFailure.create(RuntimeEnvironment.getApplication(), PlayerFailure.KIND_TRACK_LOAD_ERROR));
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofSeconds(5));
        controller.onSourceChanged(video);

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new InvalidResponseCodeException(403, "Forbidden", Collections.emptyMap(), dataSpec()));

        assertEquals(Arrays.asList("switch_next_client:TV_DOWNGRADED", "reload_video"), getActions(getLastEvent()));
        assertEquals(2, controller.mSwitches);
    }

    /**
     * Nothing is picked ahead for a video that never played (its error comes at once, with fixes of its own), nor one whose end is
     * buffered (it ends there). A SABR stream's refusals have a fix of their own: its client stays, and its player response is fetched
     * again while the buffer plays out.
     */
    @Test
    public void aSegmentRefusedIsLeftToItsErrorWhereThatHasItsOwnFix() throws Exception {
        Video video = video("vZIXSQlzJKA");
        Map<String, Object> answers = atMs(41_000, 600_000);
        TestController controller = new TestController(video, "VISIONOS", playerStub(answers));
        controller.mProtocol = PlayerFailure.PROTOCOL_DASH;
        controller.onNewVideo(video);

        // Never played
        controller.onMediaRefused(PlayerFailure.create(RuntimeEnvironment.getApplication(), PlayerFailure.KIND_TRACK_LOAD_ERROR));
        assertEquals(0, controller.mSwitches);

        controller.onPlay();
        answers.put("getBufferedPositionMs", 599_000L);
        controller.onMediaRefused(PlayerFailure.create(RuntimeEnvironment.getApplication(), PlayerFailure.KIND_TRACK_LOAD_ERROR));
        assertEquals(0, controller.mSwitches);
        assertEquals(0, controller.mReloadPrefetches);

        answers.remove("getBufferedPositionMs");
        controller.mProtocol = PlayerFailure.PROTOCOL_SABR;
        controller.onMediaRefused(PlayerFailure.create(RuntimeEnvironment.getApplication(), PlayerFailure.KIND_TRACK_LOAD_ERROR));
        assertEquals(0, controller.mSwitches);
        assertEquals(1, controller.mReloadPrefetches);
    }

    /**
     * The stream's formats came from WEB because TV refused the video: its error says why it's WEB's (EENAQFZF: signed out, autoplay
     * went on WEB after ten videos on TV, and nothing in its 217 errors said what TV had answered)
     */
    @Test
    public void aSourceErrorHasTheClientsTriedBeforeTheOneThatGaveTheFormats() throws Exception {
        ClientAttempts.clear("skippedTv");
        ClientAttempts.record("skippedTv", ClientAttempts.Attempt.unplayable("TV", "LOGIN_REQUIRED", "Sign in to confirm you're not a bot"));
        ClientAttempts.record("skippedTv", ClientAttempts.Attempt.ok("WEB"));
        TestController controller = new TestController(video("skippedTv"));

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new IOException("Response code: 403"));

        JSONArray attempts = mLog.readAll().get(0).getJSONArray("clientAttempts");

        assertEquals(2, attempts.length());
        assertEquals("TV", attempts.getJSONObject(0).getString("client"));
        assertEquals("unplayable", attempts.getJSONObject(0).getString("result"));
        assertEquals("LOGIN_REQUIRED", attempts.getJSONObject(0).getString("status"));
        assertEquals("WEB", attempts.getJSONObject(1).getString("client"));
        assertEquals("ok", attempts.getJSONObject(1).getString("result"));
        ClientAttempts.clear("skippedTv");
    }

    /**
     * The first client tried gave the formats: the player's client says as much, no attempts
     */
    @Test
    public void aSourceErrorOfTheFirstClientTriedHasNoAttempts() throws Exception {
        ClientAttempts.clear("firstTv");
        ClientAttempts.record("firstTv", ClientAttempts.Attempt.ok("TV"));
        TestController controller = new TestController(video("firstTv"));

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new IOException("Response code: 403"));

        assertFalse(mLog.readAll().get(0).has("clientAttempts"));
        ClientAttempts.clear("firstTv");
    }

    /**
     * SABR's read timed out while it played: the same client again (it streams from the same servers), three times a video
     */
    @Test
    public void aReadTimeoutWhilePlayingReloadsWithTheSameClient() throws Exception {
        TestController controller = new TestController(video("eCRhdEua6gE"));
        controller.onPlay();

        for (int i = 0; i < 4; i++) {
            controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                    new UnexpectedLoaderException(new IllegalStateException(new HttpDataSourceException(
                            new SocketTimeoutException("timeout"), dataSpec(), HttpDataSourceException.TYPE_READ))));
        }

        // The same failure again: the first and the last of the repeats
        List<JSONObject> events = mLog.readAll();

        assertEquals(2, events.size());
        assertEquals(Arrays.asList("network_reload 1/3", "reload_video"), getActions(events.get(0)));
        assertEquals(Arrays.asList("switch_next_client:WEB", "reload_video"), getActions(events.get(1)));
    }

    /**
     * SABR's response had bytes no part starts with while it played: broken on the way, not the client's, so the same client
     * again, as for a broken connection
     */
    @Test
    public void aBrokenSabrResponseWhilePlayingReloadsWithTheSameClient() throws Exception {
        TestController controller = new TestController(video("-GLlqOV-qm0"));
        controller.onPlay();

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new UnknownPartError("Unknown part encountered: id=1459, size=1131850, position=5")));

        assertEquals(Arrays.asList("network_reload 1/3", "reload_video"), getActions(mLog.readAll().get(0)));
    }

    /**
     * A part whose payload isn't the protobuf its id says, or whose size can't be skipped: as broken as a part no id starts, not the
     * client's (DMQEWB9B #1 and FVNAAYZD #13, #15 switched the client)
     */
    @Test
    public void aBrokenSabrPartReloadsWithTheSameClient() throws Exception {
        TestController controller = new TestController(video("-GLlqOV-qm0"));
        controller.onPlay();

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new BrokenPartError("com.google.protobuf.InvalidProtocolBufferException$InvalidWireTypeException: "
                        + "Protocol message tag had invalid wire type.")));

        assertEquals(Arrays.asList("network_reload 1/3", "reload_video"), getActions(mLog.readAll().get(0)));
    }

    /**
     * Cronet and the default engine read a SABR response out of step, and OkHttp never did: the video's reload reads with OkHttp, and
     * the engine saved in the settings is the user's. The same video loaded again keeps it, the next goes back to the chosen engine.
     */
    @Test
    public void aBrokenSabrResponseOfAnotherEngineReadsWithOkHttpForThatVideoOnly() throws Exception {
        getTweaks().setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_DEFAULT);
        TestController controller = new TestController(video("-GLlqOV-qm0"));
        controller.onPlay();

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new UnknownPartError("Unknown part encountered: id=1459, size=1131850, position=5")));

        assertEquals(Arrays.asList("network_reload 1/3", "engine_okhttp_for_video", "reload_video"), getActions(mLog.readAll().get(0)));
        assertEquals(Utils.NETWORK_ENGINE_OKHTTP, Utils.getEffectiveNetworkEngine(RuntimeEnvironment.getApplication()));
        assertEquals(PlayerTweaksData.PLAYER_DATA_SOURCE_DEFAULT, getTweaks().getPlayerDataSource());

        controller.onNewVideo(video("-GLlqOV-qm0"));

        assertEquals(Utils.NETWORK_ENGINE_OKHTTP, Utils.getEffectiveNetworkEngine(RuntimeEnvironment.getApplication()));

        controller.onNewVideo(video("dQw4w9WgXcQ"));

        assertEquals(Utils.NETWORK_ENGINE_DEFAULT, Utils.getEffectiveNetworkEngine(RuntimeEnvironment.getApplication()));
    }

    /**
     * N2AZGES8 #1-#2: the reload after an UnknownPartError reused the 3m37s-old formats of the session it broke in, loaded video 209 s
     * behind the position, and never played. A SABR stream's reload fetches its formats again.
     */
    @Test
    public void aBrokenSabrResponseReloadsWithFormatsFetchedAgain() throws Exception {
        TestController controller = new TestController(video("9A4rXmNbN84"), "TV");
        controller.mProtocol = PlayerFailure.PROTOCOL_SABR;
        controller.onPlay();

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new UnknownPartError("Unknown part encountered: id=13793, size=21, position=6")));

        assertEquals(Arrays.asList("network_reload 1/3", "refetch_formats", "reload_video"), getActions(mLog.readAll().get(0)));
    }

    /**
     * OkHttp is in use already: nothing to switch to, and a response broken again says it isn't the engine's
     */
    @Test
    public void aBrokenSabrResponseOfOkHttpIsReloadedAsBefore() throws Exception {
        TestController controller = new TestController(video("-GLlqOV-qm0"));
        controller.onPlay();

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new UnknownPartError("Unknown part encountered: id=1459, size=1131850, position=5")));

        assertEquals(Arrays.asList("network_reload 1/3", "reload_video"), getActions(mLog.readAll().get(0)));
        assertEquals(false, NetworkEngineFallback.isOkHttp());
    }

    /**
     * A broken connection (a read timeout) isn't a response read out of step: the engine stays
     */
    @Test
    public void aBrokenConnectionKeepsTheEngine() throws Exception {
        getTweaks().setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_DEFAULT);
        TestController controller = new TestController(video("-GLlqOV-qm0"));
        controller.onPlay();

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new IllegalStateException(new HttpDataSourceException(
                        new SocketTimeoutException("timeout"), dataSpec(), HttpDataSourceException.TYPE_READ))));

        assertEquals(Arrays.asList("network_reload 1/3", "reload_video"), getActions(mLog.readAll().get(0)));
        assertEquals(false, NetworkEngineFallback.isOkHttp());
    }

    /**
     * SABR's server asked for the player response again, e.g. its session expired in a night's pause (K3F6GAY6 #15): reloaded without
     * a word, as it plays on. Asked again, it's told.
     */
    @Test
    public void aSabrReloadIsOnlyToldWhenItsAskedAgain() throws Exception {
        TestController controller = new TestController(video("bNAlycU0Xzg"));
        controller.onPlay();

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new SabrReloadPlayerError("token")));

        assertEquals(0, ShadowToast.shownToastCount());
        assertEquals(Arrays.asList("sabr_reload 1/3", "reload_video"), getActions(mLog.readAll().get(0)));

        // Which media server asked it (see DefaultSabrChunkSource#onChunkLoadError)
        SabrReloadPlayerError again = new SabrReloadPlayerError("token");
        again.setHost("rr3---sn-4g5e6nzl.googlevideo.com");
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(again));

        assertEquals(1, ShadowToast.shownToastCount());
        assertEquals("SABR server requested a player response reload (rr3---sn-4g5e6nzl.googlevideo.com). Attempt: 2",
                ShadowToast.getTextOfLatestToast());
    }

    /**
     * SABR's server refused the request (e.g. sabr.malformed_config: its ustreamer config no longer applies): the player response is
     * fetched again with the same client, without a word. Refused again soon after, even though it played in between: the next
     * client, and it's told.
     */
    @Test
    public void aSabrErrorFetchesThePlayerResponseAgainThenSwitchesTheClient() throws Exception {
        TestController controller = new TestController(video("tJsJJnhQjro"));
        controller.onPlay();

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new SabrProtocolError("sabr.malformed_config", 2, SabrProtocolError.UNSET)));

        assertEquals(0, ShadowToast.shownToastCount());

        controller.onPlay();
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new SabrProtocolError("sabr.malformed_config", 2, SabrProtocolError.UNSET)));

        assertEquals(1, ShadowToast.shownToastCount());
        assertEquals("SABR Protocol Error: sabr.malformed_config, action 2", ShadowToast.getTextOfLatestToast());

        List<JSONObject> events = mLog.readAll();

        assertEquals(2, events.size());
        assertEquals(Arrays.asList("refetch_player", "reload_video"), getActions(events.get(0)));
        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(events.get(1)));
    }

    /**
     * Refused again long after the player response was fetched again: that one played, so it's fetched again rather than the
     * client switched
     */
    @Test
    public void aSabrErrorLongAfterTheLastFetchesThePlayerResponseAgain() throws Exception {
        TestController controller = new TestController(video("tJsJJnhQjro"));
        controller.onPlay();

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new SabrProtocolError("sabr.malformed_config", 2, SabrProtocolError.UNSET)));
        org.robolectric.shadows.ShadowSystemClock.advanceBy(4, java.util.concurrent.TimeUnit.MINUTES);
        controller.onPlay();
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new SabrProtocolError("sabr.malformed_config", 2, SabrProtocolError.UNSET)));

        assertEquals(Arrays.asList("refetch_player", "reload_video"), getActions(mLog.readAll().get(1)));
    }

    /**
     * Paused while it buffered (QYZPW0FN #2: by the remote's media key, 1 s into a restart's buffering): ExoPlayer tells no pause in
     * that state, so the timer ran on. Not a stall, and nothing plays it again.
     */
    @Test
    public void aLongBufferingWhilePausedIsntAStall() throws Exception {
        TestController controller = new TestController(video("p5miU3x4Sr8"), null, playerStub(false));

        controller.onLongBuffering();

        assertEquals(0, mLog.readAll().size());
        assertEquals(0, controller.mReloads.size());
    }

    /**
     * The new source's lookups still going 6 s on, no load error yet (QYZPW0FN #3: 20 s, and the client was switched on a network that
     * was down): the network's, waited for
     */
    @Test
    public void aStartStuckInItsLookupWaitsForTheNetwork() throws Exception {
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_GOOGLE);
        TestController controller = new TestController(video("p5miU3x4Sr8"));
        Call call = newCall();
        Connections.LISTENER.create(call).dnsStart(call, HOST);
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofSeconds(6));

        controller.onLongBuffering();

        JSONObject event = mLog.readAll().get(0);
        assertEquals(Arrays.asList("network_wait", "reload_video"), getActions(event));
        assertEquals("DNS 6000 ms", event.getJSONObject("details").getString("stuckConnection"));
    }

    /**
     * A stall switched the client as one that hangs, then the video's formats didn't come for the network (QYZPW0FN #3, #4): the
     * switch was the outage's, the first client again
     */
    @Test
    public void aStallsClientSwitchIsUndoneWhenTheNetworkIsDown() throws Exception {
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_GOOGLE);
        TestController controller = new TestController(video("g_jLBnnQuwE"));
        VideoStarts.onLoadStarted(true, true, false, SystemClock.elapsedRealtime());
        VideoStarts.onLoadStarted(true, false, true, SystemClock.elapsedRealtime());
        controller.onLongBuffering();

        controller.runFormatErrorAction(new UnknownHostException("Unable to resolve host \"www.youtube.com\": No address associated with hostname"));

        List<JSONObject> events = mLog.readAll();
        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(events.get(0)));
        assertEquals(Arrays.asList("network_wait", "reset_client", "reload_video"), getActions(events.get(1)));
    }

    /**
     * PEXG2QKG #10: on the default engine (nothing told of its connections), 42 s after the video's network reload for a timeout, the
     * stall moved the video to VISIONOS, which stalled again 19 s later. The network's: waited for. Past NETWORK_TROUBLE_MS, the
     * outage's end once, then the client's again.
     */
    @Test
    public void aStallSoonAfterTheVideosConnectionFailedWaitsForTheNetwork() throws Exception {
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_GOOGLE);
        TestController controller = new TestController(video("KyJbRK5scK8"), "TV");
        controller.mNextClient = "VISIONOS";
        // Its start's connect timed out (#8)
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN, unableToConnect());
        assertEquals("network_reload 1/3", getActions(getLastEvent()).get(0));

        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofSeconds(42));
        controller.onLongBuffering();

        JSONObject event = getLastEvent();
        assertEquals(Arrays.asList("network_wait", "reload_video"), getActions(event));
        assertEquals(42_000, event.getJSONObject("details").getLong("networkErrorAgoMs"));

        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMillis(ErrorFixerController.NETWORK_TROUBLE_MS));
        controller.onLongBuffering();
        assertEquals(Arrays.asList("outage_end_reload", "reload_video"), getActions(getLastEvent()));

        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(1));
        controller.onLongBuffering();
        assertEquals(Arrays.asList("client_for_video:VISIONOS", "reload_video"), getActions(getLastEvent()));
    }

    /**
     * V5MZD2W1 #10: the video waited for the network, then stalled as it came back, its loads crawling: the outage's end, reloaded with
     * the same client once (the stall switched the client, and the next 27 starts went to TV_SAMSUNG). Its next stall is the client's.
     */
    @Test
    public void aStallAtAnOutagesEndIsReloadedWithTheSameClientOnce() throws Exception {
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_GOOGLE);
        TestController controller = new TestController(video("h6ZZdjn2yCE"));
        Call call = newCall();
        Connections.LISTENER.create(call).dnsStart(call, HOST);
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofSeconds(6));
        controller.onLongBuffering();
        assertEquals(Arrays.asList("network_wait", "reload_video"), getActions(getLastEvent()));
        // The reload's source: the lookup before it isn't its own
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofSeconds(1));
        Connections.onPrepare();

        // Each read: the same failure within a minute is a repeat of the line before (see PlayerFailureLog)
        controller.onLongBuffering();
        assertEquals(Arrays.asList("outage_end_reload", "reload_video"), getActions(getLastEvent()));

        controller.onLongBuffering();
        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(getLastEvent()));
    }

    private JSONObject getLastEvent() throws Exception {
        List<JSONObject> events = mLog.readAll();

        return events.get(events.size() - 1);
    }

    /**
     * A stall switched the run's client, with no client to pick for the video alone: the switch was that video's, undone when another
     * one opens (VFTA5QQT #1: one Short's stuck audio moved the run to TV_SAMSUNG for 23 starts overnight)
     */
    @Test
    public void aStallsClientSwitchIsUndoneAtTheNextVideo() throws Exception {
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_GOOGLE);
        Video stalled = video("fYVZ4Cd19TI");
        TestController controller = new TestController(stalled);
        controller.onNewVideo(stalled);
        VideoStarts.onLoadStarted(true, true, false, SystemClock.elapsedRealtime());
        VideoStarts.onLoadStarted(true, false, true, SystemClock.elapsedRealtime());
        controller.onLongBuffering();
        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(mLog.readAll().get(0)));
        Field switched = ErrorFixerController.class.getDeclaredField("mStallSwitchVideoId");
        switched.setAccessible(true);

        controller.onNewVideo(stalled);
        assertEquals("fYVZ4Cd19TI", switched.get(controller));

        controller.mVideo = video("o8AoTn6F8As");
        controller.onNewVideo(controller.mVideo);
        assertNull(switched.get(controller));
    }

    /**
     * The network down without a switch before: nothing to undo
     */
    @Test
    public void aNetworkFailureWithNoSwitchBeforeResetsNothing() throws Exception {
        TestController controller = new TestController(video("g_jLBnnQuwE"));

        controller.runFormatErrorAction(new UnknownHostException("Unable to resolve host \"www.youtube.com\": No address associated with hostname"));

        assertEquals(Arrays.asList("network_wait", "reload_video"), getActions(mLog.readAll().get(0)));
    }

    /**
     * Refused with the player response the stream had just fetched again (89HAAW4J: the server asked for it, the new one was refused):
     * fetched once more, it's refused the same. The next client at once, for this video only, and what was refused is recorded.
     */
    @Test
    public void aSabrErrorWithAFreshSessionMovesTheVideoToTheNextClientAtOnce() throws Exception {
        TestController controller = new TestController(video("t4P-Axqv6GA"), "TV");
        controller.mNextClient = "TV_SAMSUNG";
        SabrProtocolError error = new SabrProtocolError("sabr.no_video_selected", 2, SabrProtocolError.UNSET);
        error.setRequest("init, video 248, audio 140, selected none, session 1", 400);

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(error));

        JSONObject event = mLog.readAll().get(0);
        assertEquals(Arrays.asList("client_for_video:TV_SAMSUNG", "reload_video"), getActions(event));
        assertEquals("init, video 248, audio 140, selected none, session 1", event.getJSONObject("details").getString("sabrRequest"));
        assertEquals(400, event.getJSONObject("details").getLong("sabrSessionAgeMs"));
    }

    /**
     * 0CW972QK: TV played the video between refusals, each one 38-95 ms into a session the stream had just swapped in. Played on the
     * client since the refusal before, it's the stream's: a whole new one on the same client. Refused again before it plays, the client's.
     */
    @Test
    public void aSabrErrorWithAFreshSessionAfterItPlayedStaysOnTheClientOnce() throws Exception {
        TestController controller = new TestController(video("Hf-CqpBeDs0"), "TV");
        controller.mNextClient = "TV_SAMSUNG";
        controller.onPlay();
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofSeconds(15));

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(freshSessionRefusal(62)));
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(freshSessionRefusal(95)));

        List<JSONObject> events = mLog.readAll();
        assertEquals(Arrays.asList("refetch_player", "reload_video"), getActions(events.get(0)));
        assertTrue(events.get(0).getJSONObject("details").getBoolean("sabrPlayedOnClient"));
        assertEquals(Arrays.asList("client_for_video:TV_SAMSUNG", "reload_video"), getActions(events.get(1)));
    }

    /**
     * Played again in between, each refusal is the stream's again
     */
    @Test
    public void aSabrErrorAfterEachPlayStaysOnTheClient() throws Exception {
        TestController controller = new TestController(video("Hf-CqpBeDs0"), "TV");
        controller.mNextClient = "TV_SAMSUNG";

        for (int i = 0; i < 3; i++) {
            controller.onPlay();
            loadsAVideoSegment();
            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofSeconds(20));
            controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                    new UnexpectedLoaderException(freshSessionRefusal(70)));
        }

        for (JSONObject event : mLog.readAll()) {
            assertEquals(Arrays.asList("refetch_player", "reload_video"), getActions(event));
        }
    }

    /**
     * KZT4NKF7 #11-#13: each refetched session was refused 35 ms in, having loaded nothing, and the video played the 5-6 s it had
     * buffered: three refetches in 70 s before the client was left. A play with no segment loaded since the refetch isn't the fresh
     * session's: the next client at the second refusal.
     */
    @Test
    public void aSabrErrorAfterARefetchThatLoadedNothingMovesTheVideo() throws Exception {
        TestController controller = new TestController(video("v_9RpvzsYNw"), "TV");
        controller.mNextClient = "VISIONOS";
        controller.onPlay();
        loadsAVideoSegment();
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofSeconds(20));
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(freshSessionRefusal(70)));

        // The buffered seconds played, nothing loaded
        controller.onPlay();
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofSeconds(6));
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(freshSessionRefusal(35)));

        List<JSONObject> events = mLog.readAll();
        assertEquals(Arrays.asList("refetch_player", "reload_video"), getActions(events.get(0)));
        assertEquals(Arrays.asList("client_for_video:VISIONOS", "reload_video"), getActions(events.get(1)));
    }

    /**
     * 8JH4YXGS #2: paused 7m16s with its loading held and 10.4 s buffered; played again, no load was made, and it stalled 3.8 s in for
     * 20 s. Its loading held since before the play as the buffer runs out: the engine restarted before the stall, and why recorded.
     */
    @Test
    public void aPlayAfterAPauseOfMinutesWhoseLoadingDoesntGoOnRestartsTheEngine() throws Exception {
        Map<String, Object> answers = new HashMap<>();
        answers.put("getPlayWhenReady", true);
        answers.put("getPositionMs", 39_900L);
        answers.put("getBufferedPositionMs", 50_300L);
        answers.put("getDurationMs", 600_000L);
        TestController controller = new TestController(video("fnM715jBiUg"), null, playerStub(answers));
        LoadHolds.onPrepared();
        controller.onPlay();
        LoadHolds.onDecision(false, 10_400_000, 75_000_000);
        controller.onPause();
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofSeconds(436));

        controller.onPlay();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        assertEquals(0, mLog.readAll().size());

        answers.put("getPositionMs", 47_500L);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));

        JSONObject event = getLastEvent();
        assertEquals(Arrays.asList("loads_after_pause", "restart_engine"), getActions(event));
        assertEquals(436_000, event.getJSONObject("details").getLong("pausedMs"));
        assertEquals(2_800, event.getJSONObject("details").getLong("bufferedMs"));
        assertEquals(1, controller.mRestarts.size());
    }

    /**
     * Its loading went on after the play: nothing done
     */
    @Test
    public void aPlayAfterAPauseOfMinutesThatLoadsAgainIsLeftAlone() throws Exception {
        Map<String, Object> answers = new HashMap<>();
        answers.put("getPlayWhenReady", true);
        answers.put("getPositionMs", 47_500L);
        answers.put("getBufferedPositionMs", 50_300L);
        answers.put("getDurationMs", 600_000L);
        TestController controller = new TestController(video("fnM715jBiUg"), null, playerStub(answers));
        LoadHolds.onPrepared();
        controller.onPlay();
        LoadHolds.onDecision(false, 10_400_000, 75_000_000);
        controller.onPause();
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofSeconds(436));

        controller.onPlay();
        LoadHolds.onDecision(true, 10_400_000, 75_000_000);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5));

        assertEquals(0, mLog.readAll().size());
        assertEquals(0, controller.mRestarts.size());
    }

    /**
     * A segment of the video's track brought media (see FormatAttempts#getMediaLoads)
     */
    private static void loadsAVideoSegment() {
        FormatAttempts.onLoad(500_000, 100, true, false, -1, 5_000, true);
    }

    /**
     * Refused a moment after it began to play: its first answer only, it's the client's
     */
    @Test
    public void aSabrErrorRightAfterItBeganToPlayMovesTheVideo() throws Exception {
        TestController controller = new TestController(video("Hf-CqpBeDs0"), "TV");
        controller.mNextClient = "TV_SAMSUNG";
        controller.onPlay();
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofSeconds(2));

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(freshSessionRefusal(70)));

        assertEquals(Arrays.asList("client_for_video:TV_SAMSUNG", "reload_video"), getActions(mLog.readAll().get(0)));
    }

    private static SabrProtocolError freshSessionRefusal(long sessionAgeMs) {
        SabrProtocolError error = new SabrProtocolError("sabr.no_video_selected", 2, SabrProtocolError.UNSET);
        error.setRequest("init, video 248, audio 251, selected 251, session 1", sessionAgeMs);
        return error;
    }

    /**
     * The session the stream started with, refused: its player response may be stale, fetched again first as before
     */
    @Test
    public void aSabrErrorWithTheFirstSessionFetchesThePlayerResponseAgain() throws Exception {
        TestController controller = new TestController(video("t4P-Axqv6GA"), "TV");
        controller.mNextClient = "TV_SAMSUNG";
        SabrProtocolError error = new SabrProtocolError("sabr.malformed_config", 2, SabrProtocolError.UNSET);
        error.setRequest("media, video 248, audio 140, selected 248 140, session 0", SabrProtocolError.UNSET);

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(error));

        assertEquals(Arrays.asList("refetch_player", "reload_video"), getActions(mLog.readAll().get(0)));
    }

    /**
     * Refused again soon after: the video moves to the next client, the order isn't switched for the others
     */
    @Test
    public void aRepeatedSabrErrorMovesTheVideoToTheNextClient() throws Exception {
        TestController controller = new TestController(video("t4P-Axqv6GA"), "TV");
        controller.mNextClient = "TV_SAMSUNG";

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new SabrProtocolError("sabr.no_video_selected", 2, SabrProtocolError.UNSET)));
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new SabrProtocolError("sabr.no_video_selected", 2, SabrProtocolError.UNSET)));

        assertEquals(Arrays.asList("client_for_video:TV_SAMSUNG", "reload_video"), getActions(mLog.readAll().get(1)));
    }

    /**
     * A broken SABR response says how long after a seek it came (15 of 16 came 52-786 ms after one)
     */
    @Test
    public void aBrokenSabrResponseSaysHowLongAfterASeekItCame() throws Exception {
        TestController controller = new TestController(video("-GLlqOV-qm0"));
        controller.onPlay();
        PlayerCommands.onNewVideo("-GLlqOV-qm0");
        PlayerCommands.onSeek(PlayerCommands.SOURCE_APP, 14_352);
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMillis(171));

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new UnknownPartError("Unknown part encountered: id=401141735, size=21, position=6")));

        assertEquals(171, mLog.readAll().get(0).getJSONObject("details").getLong("msSinceSeek"));
    }

    /**
     * The start hangs 20 s on the video's first segment while the audio's came: the request is stuck, not the client or the DNS.
     * Reloaded once; stuck again, the client is switched (the DNS is Google's already).
     */
    @Test
    public void aStartStuckOnOneTracksFirstSegmentIsReloadedOnce() throws Exception {
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_GOOGLE);
        TestController controller = new TestController(video("p5miU3x4Sr8"));
        loadAudioOnly();

        controller.onLongBuffering();
        loadAudioOnly();
        controller.onLongBuffering();

        List<JSONObject> events = mLog.readAll();

        assertEquals(2, events.size());
        assertEquals(Arrays.asList("stuck_load_reload", "reload_video"), getActions(events.get(0)));
        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(events.get(1)));
    }

    /**
     * F5D7BVNY #2: a start stuck on a 4K at 549 kbps was reloaded from the formats kept, onto the same server, at 348 kbps; the user's
     * pick a minute later played at 21.6 Mbps on another. The reload leaves the server its segments were asked of: that server's
     * network is skipped, so the reload's stream starts on its next host, and the stall says which server and how.
     */
    @Test
    public void aStuckLoadsReloadLeavesItsServer() throws Exception {
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_GOOGLE);

        try {
            FormatAttempts.onNewVideo(RuntimeEnvironment.getApplication(), "afp5Bh8ACEU");
            FormatAttempts.onRequest(HOST);
            TestController controller = new TestController(video("afp5Bh8ACEU"));
            loadAudioOnly();

            controller.onLongBuffering();

            JSONObject event = mLog.readAll().get(0);
            assertEquals(Arrays.asList("stuck_load_reload", "reload_video"), getActions(event));
            assertEquals(1, event.getJSONObject("details").getInt("leftServer"));
            assertEquals(VideoLoaderController.LEFT_BY_NEXT_HOST, event.getJSONObject("details").getString("leftServerBy"));
            assertEquals(HOST, event.getJSONObject("details").getJSONArray("servers").getString(0));
            assertTrue(GoogleVideoHosts.isNetworkFailed("https://" + HOST + "/videoplayback"));
        } finally {
            GoogleVideoHosts.clearFailedNetworks();
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * No segment asked of a media server (e.g. none asked yet): nothing to leave, and the stall says nothing of it
     */
    @Test
    public void aStuckLoadsReloadWithNoMediaServerAskedLeavesNone() throws Exception {
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_GOOGLE);
        TestController controller = new TestController(video("p5miU3x4Sr8"));
        loadAudioOnly();

        controller.onLongBuffering();

        JSONObject details = mLog.readAll().get(0).getJSONObject("details");
        assertFalse(details.has("leftServer"));
        assertFalse(details.has("leftServerBy"));
    }

    /**
     * DMSTNYZ2 #1, WJC1078J #1: the audio's first segment came, the video's request hung, and the reload after 20 s played in 0.8 s.
     * Reloaded at 10 s; hung again, the fixes after it wait the 20 s as before.
     */
    @Test
    public void aStartStuckOnOneTracksFirstSegmentIsReloadedAt10Seconds() throws Exception {
        TestController controller = new TestController(video("ijI3OnCuMfg"));
        loadAudioOnly();

        controller.onBuffering();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(9_999));
        assertEquals(0, mLog.readAll().size());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1));

        List<JSONObject> events = mLog.readAll();
        assertEquals(1, events.size());
        assertEquals(Arrays.asList("stuck_load_reload", "reload_video"), getActions(events.get(0)));
        assertEquals(10_000, events.get(0).getJSONObject("details").getLong("hungStartMs"));

        loadAudioOnly();
        controller.onBuffering();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(19_999));
        assertEquals(1, mLog.readAll().size());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1));
        assertEquals(2, mLog.readAll().size());
        assertFalse(mLog.readAll().get(1).getJSONObject("details").has("hungStartMs"));
    }

    /**
     * XJHG3WD3 #1-#3: the start's TLS handshakes to the video's servers hung, and each start waited 20 s. A connection still connecting
     * 8 s on: the network's wait and a reload on new connections, from 10 s.
     */
    @Test
    public void aStartWhoseConnectHangsWaitsForTheNetworkFrom10Seconds() throws Exception {
        TestController controller = new TestController(video("iEmBZwXB5ro"));
        controller.onBuffering();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3));
        connectHangs();

        // At 10 s it has connected for 7 s; at 12 s, for 9 s
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(8_999));
        assertEquals(0, mLog.readAll().size());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1));

        List<JSONObject> events = mLog.readAll();
        assertEquals(1, events.size());
        assertEquals(Arrays.asList("network_wait", "reload_video"), getActions(events.get(0)));
        assertEquals("connect 9000 ms", events.get(0).getJSONObject("details").getString("stuckConnection"));
        assertEquals(12_000, events.get(0).getJSONObject("details").getLong("hungStartMs"));
        // Told which server, the network being up
        assertEquals("timed out (" + HOST + ")", events.get(0).getJSONObject("details").getString("serverUnreachable"));
        assertTrue(ShadowToast.getTextOfLatestToast().contains("timed out (" + HOST + ")"));
    }

    /**
     * XJHG3WD3, CXDK96NY, KZT4NKF7: the start's loads failed on their connection to the video's server again and again, the user told
     * nothing. Told which server, `<why> (<host>)`, once a video; not when the names don't resolve (the network is down).
     */
    @Test
    public void aStartWhoseServerCantBeReachedTellsWhichOnceAVideo() throws Exception {
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_GOOGLE);
        TestController controller = new TestController(video("iEmBZwXB5ro"));
        long now = SystemClock.elapsedRealtime();
        LoadErrors.onLoadError(now - 12_000, now, C.DATA_TYPE_MEDIA_INITIALIZATION, C.TRACK_TYPE_VIDEO,
                new HttpDataSourceException(new javax.net.ssl.SSLHandshakeException("Read timed out"), dataSpec(),
                        HttpDataSourceException.TYPE_OPEN));

        controller.onLongBuffering();
        controller.onLongBuffering();

        List<JSONObject> events = mLog.readAll();
        assertEquals("network_wait", getActions(events.get(0)).get(0));
        assertEquals("TLS failed (rr1---sn-test.googlevideo.com)", events.get(0).getJSONObject("details").getString("serverUnreachable"));
        assertEquals("TLS failed (rr1---sn-test.googlevideo.com)", events.get(1).getJSONObject("details").getString("serverUnreachable"));
        assertEquals(1, ShadowToast.shownToastCount());
        assertTrue(ShadowToast.getTextOfLatestToast().contains("TLS failed (rr1---sn-test.googlevideo.com)"));

        controller.mVideo = video("p5miU3x4Sr8");
        lookupFails();
        controller.onLongBuffering();

        assertFalse(getLastEvent().getJSONObject("details").has("serverUnreachable"));
        assertEquals(1, ShadowToast.shownToastCount());
    }

    /**
     * A lookup that hangs isn't acted on before the 20 s: the DNS fix goes by them as before
     */
    @Test
    public void aStartWhoseLookupHangsWaitsThe20Seconds() throws Exception {
        TestController controller = new TestController(video("p5miU3x4Sr8"));
        controller.onBuffering();
        Call call = newCall();
        Connections.LISTENER.create(call).dnsStart(call, HOST);

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(19_999));
        assertEquals(0, mLog.readAll().size());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1));
        assertEquals(1, mLog.readAll().size());
    }

    /**
     * V621CS34 #2, KZT4NKF7 #14-#17: one track loaded, the other's TLS handshakes to googlevideo timed out, and the stall moved the video
     * to another client, whose DASH failed worse. Connects that time out are the network's: waited for, the client kept.
     */
    @Test
    public void aOneTrackStallWhoseConnectsTimeOutWaitsForTheNetworkWithTheClientKept() throws Exception {
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_GOOGLE);
        TestController controller = new TestController(video("--3Ga7i6XdE"), "TV");
        controller.mNextClient = "VISIONOS";
        loadAudioOnly();

        controller.onLongBuffering();
        loadAudioOnly();
        oneAddressTimesOut();
        controller.onLongBuffering();

        List<JSONObject> events = mLog.readAll();
        assertEquals(Arrays.asList("stuck_load_reload", "reload_video"), getActions(events.get(0)));
        assertEquals(Arrays.asList("network_wait", "reload_video"), getActions(events.get(1)));
        assertTrue(events.get(1).getJSONObject("details").getBoolean("connectTimedOut"));
    }

    /**
     * V6Q9HA5D #3-#5, #7: one track loaded at 100 Mbps each time, the other's init got nothing, and a connection of the fallback
     * host it was sent to had been reset: taken for an outage, the start waited for the network four times in 2m33s and no other
     * client was asked. One track loaded, the network is there: after its one reload, the next client for the video.
     */
    @Test
    public void aStartWithOneTrackLoadedIsntWaitedOutAsAnOutage() throws Exception {
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_GOOGLE);
        TestController controller = new TestController(video("rStorQvO7MQ"), "TV");
        controller.mNextClient = "TV_SAMSUNG";
        loadAudioOnly();

        controller.onLongBuffering();
        loadAudioOnly();
        long now = SystemClock.elapsedRealtime();
        LoadErrors.onLoadError(now - 12, now, C.DATA_TYPE_MEDIA_INITIALIZATION, C.TRACK_TYPE_VIDEO, new SocketTimeoutException("timeout"));
        controller.onLongBuffering();

        List<JSONObject> events = mLog.readAll();
        assertEquals(Arrays.asList("stuck_load_reload", "reload_video"), getActions(events.get(0)));
        assertEquals(Arrays.asList("client_for_video:TV_SAMSUNG", "reload_video"), getActions(events.get(1)));
        assertTrue(events.get(1).getJSONObject("details").getBoolean("oneTrackLoaded"));
    }

    /**
     * RK5CCPXB #1: a 4K60 start's first video chunk still loading at 15.4 s on 1.1 Mbps of a 26.5 Mbps format, reloaded as a stuck load,
     * which loaded the same way. Far too slow for the format: lowered to what the connection keeps up with instead, 480p's 1 Mbps.
     */
    @Test
    public void aStartStuckOnAFarTooSlowConnectionLowersTheQuality() throws Exception {
        // The report's: 360p the least, before the minimum was a setting
        getPlayerData().setMinVideoHeight(360);

        try {
            playingAt(26_519_000, 1_121);
            TestController controller = new TestController(video("cTuU8Bv3Fwk"), BITRATES, BITRATES.get(0));
            loadAudioOnly();

            controller.onLongBuffering();

            assertEquals(Arrays.asList("lower_quality", "restart_engine"), getActions(mLog.readAll().get(0)));
            assertEquals(480, getPlayerData().getTempVideoFormat().getHeight());
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * KWF356ZZ #4-#6: starts that never played crawled at 1.5-2.7 Mbps of a 17.7 Mbps 4K, and the stall switched the run's client three
     * times. A crawl isn't a client that hangs: lowered to what the line keeps up with. The user's own pick in the player isn't lowered:
     * the user's told, and it's tried again later.
     */
    @Test
    public void aStartThatCrawlsIsLoweredNotMovedToAnotherClient() throws Exception {
        try {
            playingAt(18_000_000, 2_500);
            TestController controller = new TestController(video("c7mEkkf9vVo"), BITRATES, BITRATES.get(0));

            controller.onLongBuffering();

            assertEquals(Arrays.asList("lower_quality", "restart_engine"), getActions(mLog.readAll().get(0)));
            assertEquals(720, getPlayerData().getTempVideoFormat().getHeight());
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    @Test
    public void aStartThatCrawlsAtTheUsersPickIsTold() throws Exception {
        try {
            playingAt(18_000_000, 2_500);
            Video video = video("c7mEkkf9vVo");
            TestController controller = new TestController(video, BITRATES, BITRATES.get(0));
            controller.onVideoFormatPicked();

            controller.onLongBuffering();

            assertEquals(Arrays.asList("too_slow_for_pick", "reload_video"), getActions(mLog.readAll().get(0)));
            assertEquals(0, controller.mSwitches);
            assertEquals(RuntimeEnvironment.getApplication().getString(R.string.msg_too_slow_for_format, "2.5 Mbps"),
                    ShadowToast.getTextOfLatestToast());
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * A start that crawls at the user's minimum resolution, with smaller sizes offered: the line, not a client that hangs. Told why it
     * doesn't play and where the minimum is set, tried again later, no client switched.
     */
    @Test
    public void aStartThatCrawlsAtTheMinimumIsTold() throws Exception {
        try {
            playingAt(2_000_000, 500);
            TestController controller = new TestController(video("c7mEkkf9vVo"), BITRATES, BITRATES.get(3));

            controller.onLongBuffering();

            assertEquals(Arrays.asList("too_slow_for_minimum", "reload_video"), getActions(mLog.readAll().get(0)));
            assertEquals(0, controller.mSwitches);
            assertEquals(RuntimeEnvironment.getApplication().getString(R.string.msg_too_slow_for_minimum, "0.5 Mbps", "720p"),
                    ShadowToast.getTextOfLatestToast());
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * The minimum set to 360p: the same start goes down to 480p, the size the line keeps up with, as before the setting
     */
    @Test
    public void aStartThatCrawlsAboveALowerMinimumIsLowered() throws Exception {
        getPlayerData().setMinVideoHeight(360);

        try {
            playingAt(2_000_000, 1_500);
            TestController controller = new TestController(video("c7mEkkf9vVo"), BITRATES, BITRATES.get(3));

            controller.onLongBuffering();

            assertEquals(Arrays.asList("lower_quality", "restart_engine"), getActions(mLog.readAll().get(0)));
            assertEquals(480, getPlayerData().getTempVideoFormat().getHeight());
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * Too slow for the format, but not by far: a stuck request is reloaded as before
     */
    @Test
    public void aStartStuckOnASlowConnectionIsReloaded() throws Exception {
        try {
            playingAt(26_519_000, 9_000);
            TestController controller = new TestController(video("cTuU8Bv3Fwk"), BITRATES, BITRATES.get(0));
            loadAudioOnly();

            controller.onLongBuffering();

            assertEquals(Arrays.asList("stuck_load_reload", "reload_video"), getActions(mLog.readAll().get(0)));
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * Nothing came at all: no track to tell the request is stuck, the fixes as before
     */
    @Test
    public void aStartWithNothingLoadedSwitchesTheClient() throws Exception {
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_GOOGLE);
        TestController controller = new TestController(video("g_jLBnnQuwE"));
        VideoStarts.onLoadStarted(true, true, false, SystemClock.elapsedRealtime());
        VideoStarts.onLoadStarted(true, false, true, SystemClock.elapsedRealtime());

        controller.onLongBuffering();

        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(mLog.readAll().get(0)));
    }

    /**
     * OkHttp for the video whatever is chosen (see NetworkEngineFallback), and its lookups tell. The DNS is switched, the engine chosen
     * isn't.
     */
    @Test
    public void theDnsFixKeepsTheEngineChosenWhenOkHttpIsInUse() throws Exception {
        getTweaks().setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_CRONET);
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_IPV4);
        TestController controller = new TestController(video("p5miU3x4Sr8"));
        NetworkEngineFallback.useOkHttpFor("p5miU3x4Sr8");
        lookupFails();

        controller.onLongBuffering();

        JSONObject event = mLog.readAll().get(0);
        assertEquals("okhttp", event.getJSONObject("player").getString("engineEffective"));
        assertEquals(Arrays.asList("dns_google", "restart_engine"), getActions(event));
        assertEquals(PlayerTweaksData.PLAYER_DATA_SOURCE_CRONET, getTweaks().getPlayerDataSource());
        assertEquals(PlayerTweaksData.DNS_TYPE_GOOGLE, getTweaks().getPreferredDnsType());
    }

    /**
     * The player's lookups failed (the formats came, so the network is up), and the DNS isn't Google's: it's switched, and the
     * engine restarted (the DNS is read at each lookup). What it went by is in the failure.
     */
    @Test
    public void aStartThatHangsSwitchesTheDns() throws Exception {
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_SYSTEM);
        TestController controller = new TestController(video("p5miU3x4Sr8"));
        lookupFails();

        controller.onLongBuffering();

        JSONObject event = mLog.readAll().get(0);
        assertEquals(Arrays.asList("dns_google", "restart_engine"), getActions(event));
        assertEquals("failing", event.getJSONObject("details").getString("lookup"));
        assertEquals(PlayerTweaksData.DNS_TYPE_GOOGLE, getTweaks().getPreferredDnsType());
    }

    /**
     * A DNS the user chose is switched too while the DNS fix is on (the default): it's put back if Google's doesn't help
     */
    @Test
    public void aChosenDnsIsSwitchedWhileTheDnsFixIsOn() throws Exception {
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_CLOUDFLARE);
        TestController controller = new TestController(video("p5miU3x4Sr8"));
        lookupFails();

        controller.onLongBuffering();

        assertEquals(Arrays.asList("dns_google", "restart_engine"), getActions(mLog.readAll().get(0)));
        assertEquals(PlayerTweaksData.DNS_TYPE_GOOGLE, getTweaks().getPreferredDnsType());
    }

    /**
     * The DNS fix turned off in the DNS settings: the DNS chosen stays though the lookups fail (#93). The lookups that fail are the
     * network's, waited for: another client would look the same names up (QYZPW0FN #3).
     */
    @Test
    public void aDnsFixTurnedOffKeepsTheDnsChosen() throws Exception {
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_CLOUDFLARE);
        getTweaks().setDnsFixEnabled(false);
        TestController controller = new TestController(video("p5miU3x4Sr8"));
        lookupFails();

        controller.onLongBuffering();

        JSONObject event = mLog.readAll().get(0);
        assertEquals(Arrays.asList("network_wait", "reload_video"), getActions(event));
        assertEquals("failing", event.getJSONObject("details").getString("lookup"));
        assertEquals(PlayerTweaksData.DNS_TYPE_CLOUDFLARE, getTweaks().getPreferredDnsType());
    }

    /**
     * Every address the lookup gave timed out: the DNS may give dead ones, it's switched
     */
    @Test
    public void aStartWhoseAddressesDontAnswerSwitchesTheDns() throws Exception {
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_SYSTEM);
        TestController controller = new TestController(video("p5miU3x4Sr8"));
        addressesFail();

        controller.onLongBuffering();

        assertEquals(Arrays.asList("dns_google", "restart_engine"), getActions(mLog.readAll().get(0)));
    }

    /**
     * A connection of the player connected: the lookup gave an address that answers, the hang isn't the DNS's. It isn't touched.
     */
    @Test
    public void aStartWhoseConnectionsWorkKeepsTheDns() throws Exception {
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_SYSTEM);
        TestController controller = new TestController(video("p5miU3x4Sr8"));
        addressesFail();
        connectionWorks();

        controller.onLongBuffering();

        JSONObject event = mLog.readAll().get(0);
        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(event));
        assertEquals("working", event.getJSONObject("details").getString("lookup"));
        assertEquals(PlayerTweaksData.DNS_TYPE_SYSTEM, getTweaks().getPreferredDnsType());
    }

    /**
     * No connection of the player told anything (e.g. Cronet's, S4PGCB6X #7): the DNS can't be told to fail, it isn't touched
     */
    @Test
    public void aStartWithNothingToTellKeepsTheDns() throws Exception {
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_SYSTEM);
        TestController controller = new TestController(video("p5miU3x4Sr8"));

        controller.onLongBuffering();

        JSONObject event = mLog.readAll().get(0);
        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(event));
        assertEquals("unknown", event.getJSONObject("details").getString("lookup"));
        assertEquals(PlayerTweaksData.DNS_TYPE_SYSTEM, getTweaks().getPreferredDnsType());
    }

    /**
     * The lookups of the source before (e.g. the video before's) aren't this one's
     */
    @Test
    public void theLookupsOfTheSourceBeforeArentThisOnes() throws Exception {
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_SYSTEM);
        TestController controller = new TestController(video("p5miU3x4Sr8"));
        lookupFails();
        restarted();

        controller.onLongBuffering();

        assertEquals(PlayerTweaksData.DNS_TYPE_SYSTEM, getTweaks().getPreferredDnsType());
    }

    /**
     * A resumed video that hangs, with nothing to tell the DNS failed: the client is switched, the DNS left as it is
     */
    @Test
    public void aResumedVideoThatHangsSwitchesTheClientNotTheDns() throws Exception {
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_SYSTEM);
        TestController controller = new TestController(video("p5miU3x4Sr8"), null, playerStub(null, null, 754_000));

        controller.onLongBuffering();

        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(mLog.readAll().get(0)));
        assertEquals(PlayerTweaksData.DNS_TYPE_SYSTEM, getTweaks().getPreferredDnsType());
    }

    /**
     * A 403 while it played is the client's: switched as before
     */
    @Test
    public void aResponseCodeWhilePlayingSwitchesTheClient() throws Exception {
        TestController controller = new TestController(video("dQw4w9WgXcQ"));
        controller.onPlay();

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new InvalidResponseCodeException(403, "Forbidden", Collections.emptyMap(), dataSpec()));

        assertEquals(Arrays.asList("switch_next_client:WEB", "reload_video"), getActions(mLog.readAll().get(0)));
    }

    /**
     * SABR rejected the TV poToken (e.g. a WebView whose BotGuard makes bad ones): the TV client again, without one. Rejected once
     * more, it has none to go without: the next client.
     */
    @Test
    public void aRejectedTvPoTokenReloadsWithoutIt() throws Exception {
        TestController controller = new TestController(video("dQw4w9WgXcQ"), "TV");
        controller.onPlay();

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new PoTokenError(PoTokenStatus.INVALID)));
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new PoTokenError(PoTokenStatus.INVALID)));

        List<JSONObject> events = mLog.readAll();

        assertEquals(2, events.size());
        assertEquals(Arrays.asList("reject_potoken", "reload_video"), getActions(events.get(0)));
        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(events.get(1)));
    }

    /**
     * 20TP218P #3: paused 4h58m, the server held the media pending the poToken's attestation on resuming, and the client was switched.
     * Once a video, the same client with its poToken made again and new formats first; then the wall's switch as before.
     */
    @Test
    public void aPendingPoTokenAfterALongPauseRefreshesTheSameClientFirst() throws Exception {
        Video video = video("F9bqjkOZHvc");
        TestController controller = new TestController(video, "TV");
        controller.onNewVideo(video);
        controller.onPlay();
        controller.onPause();
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofHours(5));
        controller.onPlay();
        controller.mSwitchedTo = null;

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new PoTokenError(PoTokenStatus.PENDING_MISSING)));
        assertEquals(Arrays.asList("resume_refresh", "reset_potoken:TV", "reload_video"), getActions(getLastEvent()));

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new PoTokenError(PoTokenStatus.PENDING_MISSING)));
        assertFalse(getActions(getLastEvent()).contains("resume_refresh"));
    }

    /**
     * N8TJN6Y6 #4: after a 1h14m pause a decoder took no input for 7.7 s, the picture still with the sound on. Played again after a long
     * pause, it's sent 1 ms on: its decoder fed again. Not after a short one.
     */
    @Test
    public void playedAgainAfterALongPauseItsDecoderIsFedAgain() throws Exception {
        List<Long> seeks = new ArrayList<>();
        PlaybackView stub = playerStub();
        PlaybackView player = (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(), new Class<?>[]{PlaybackView.class},
                (proxy, method, args) -> {
                    if ("setPositionMs".equals(method.getName())) {
                        seeks.add((Long) args[0]);
                        return null;
                    } else if ("getPositionMs".equals(method.getName())) {
                        return 174_000L;
                    } else if ("getDurationMs".equals(method.getName())) {
                        return 600_000L;
                    }

                    return method.invoke(stub, args);
                });
        Video video = video("TNV2E65x2j4");
        TestController controller = new TestController(video, null, player);
        controller.onNewVideo(video);
        controller.onPlay();

        controller.onPause();
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(5));
        controller.onPlay();
        assertEquals(Collections.emptyList(), seeks);

        controller.onPause();
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(74));
        controller.onPlay();
        assertEquals(Collections.singletonList(174_001L), seeks);
    }

    /**
     * Not after a short pause: the wall's switch, as before
     */
    @Test
    public void aPendingPoTokenAfterAShortPauseSwitchesAsBefore() throws Exception {
        Video video = video("F9bqjkOZHvc");
        TestController controller = new TestController(video, "TV");
        controller.onNewVideo(video);
        controller.onPlay();
        controller.onPause();
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(2));
        controller.onPlay();

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new PoTokenError(PoTokenStatus.PENDING_MISSING)));

        assertFalse(getActions(getLastEvent()).contains("resume_refresh"));
    }

    /**
     * SABR requires a poToken the client didn't send: there's none to go without, the next client
     */
    @Test
    public void aMissingPoTokenSwitchesTheClient() throws Exception {
        TestController controller = new TestController(video("dQw4w9WgXcQ"), "TV");
        controller.onPlay();

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new PoTokenError(PoTokenStatus.MISSING)));

        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(mLog.readAll().get(0)));
    }

    /**
     * JP3QJBR5 #1, B4R9NVFV #2: the order's first client sent no poToken where it sends one (its make had failed, or the one it began
     * with was hours old), and the run left it. Once a video, the token made again and the video reloaded on the same client; then
     * the wall's switch as before.
     */
    @Test
    public void aPoTokenTheFirstClientDidntSendIsMadeAgainOnce() throws Exception {
        TestController controller = new TestController(video("bcCP-U1zn7s"), "TV");
        controller.mSwitchedTo = null;
        controller.onPlay();

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new PoTokenError(PoTokenStatus.PENDING_MISSING)));
        assertEquals(Arrays.asList("potoken_refresh", "reset_potoken:TV", "reload_video"), getActions(getLastEvent()));

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new PoTokenError(PoTokenStatus.PENDING_MISSING)));
        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(getLastEvent()));
    }

    /**
     * A client after the order's first that sends none (97Z1YWD3's IOS): the wall's, as before
     */
    @Test
    public void aPoTokenAnotherClientDidntSendIsTheWalls() throws Exception {
        TestController controller = new TestController(video("bcCP-U1zn7s"), "IOS");
        controller.onPlay();

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new PoTokenError(PoTokenStatus.PENDING_MISSING)));

        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(getLastEvent()));
    }

    /**
     * KX3NEPNX #1: WEB, picked in the player for a video TV was playing, hit the wall at once, and the run's client went on from WEB
     * through four more. The pick is dropped and the video asked of the order's clients again, once a video.
     */
    @Test
    public void aWallOnTheVideosOwnClientDropsThePickNotTheRunsClient() throws Exception {
        TestController controller = new TestController(video("R6MlUcmOul8"), "WEB");
        controller.mPickToDrop = "WEB";
        controller.onPlay();

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new PoTokenError(PoTokenStatus.PENDING)));
        assertEquals(Arrays.asList("drop_client_pick:WEB", "reload_video"), getActions(getLastEvent()));

        // Once: failing again, it's fixed as any other
        controller.mPickToDrop = "WEB";
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new PoTokenError(PoTokenStatus.PENDING)));
        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(getLastEvent()));
    }

    /**
     * MB3MT5W3 #3: VISIONOS, remembered for the video since the day before, was refused with 403 after it played 53 s, and the run's
     * client was switched off TV, which had played the videos before
     */
    @Test
    public void aRefusalOfTheVideosOwnClientAfterItPlayedDropsThePick() throws Exception {
        TestController controller = new TestController(video("icZLmzcnF3A"), "VISIONOS");
        controller.mPickToDrop = "VISIONOS";
        controller.onPlay();

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new InvalidResponseCodeException(403, "Forbidden", Collections.emptyMap(), dataSpec()));

        assertEquals(Arrays.asList("drop_client_pick:VISIONOS", "reload_video"), getActions(getLastEvent()));
        assertEquals(0, controller.mSwitches);
    }

    /**
     * JAWT8HYC #11, #13: a client the video was moved to by a fix hit the wall. The next one for the video, the run's client as it is.
     */
    @Test
    public void aWallOnAClientTheVideoWasMovedToMovesTheVideoOn() throws Exception {
        TestController controller = new TestController(video("8sHlc2tz23w"), "WEB_SAFARI");
        controller.mIsMovedForVideo = true;
        controller.mNextClient = "IOS";

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new PoTokenError(PoTokenStatus.PENDING)));

        assertEquals(Arrays.asList("client_for_video:IOS", "reload_video"), getActions(getLastEvent()));
    }

    /**
     * ZM31BP8G #13-#111, signed out: IOS's fresh session was refused, GEO was picked, the fetch came back with IOS, refused again, every
     * 3 s. A client that refused the video come round again, every client had its try: it stops, the user is told to sign in, and
     * the run's client is the order's first again.
     */
    @Test
    public void aSabrRefusalOnAClientThatRefusedItBeforeStopsTheLap() throws Exception {
        TestController controller = new TestController(video("Fij6dvMe8pg"), "IOS");
        controller.mNextClient = "GEO";

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(freshSessionRefusal(38)));
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(freshSessionRefusal(41)));

        List<JSONObject> events = mLog.readAll();
        assertEquals(Arrays.asList("client_for_video:GEO", "reload_video"), getActions(events.get(0)));
        assertEquals(Arrays.asList("reset_client", "attestation_stop_sign_in"), getActions(events.get(1)));
        assertEquals(1, controller.mReloads.size());
    }

    /**
     * Signed in, with no client asking for a sign-in (JAWT8HYC #16: the lap came back to TV): told YouTube refused it, as a video
     * refused with 403 on every client is
     */
    @Test
    public void aSabrRefusalLapSignedInSaysItWasRefused() throws Exception {
        TestController controller = new TestController(video("8sHlc2tz23w"), "TV");
        controller.mNextClient = "TV_SAMSUNG";
        controller.mIsSignedIn = true;

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(freshSessionRefusal(24)));
        // Moved on, the clients after it failed it another way, and it's TV's again
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(freshSessionRefusal(14)));

        assertEquals(Arrays.asList("reset_client", "forbidden_stop"), getActions(getLastEvent()));
    }

    /**
     * SABR stopped sending media with the TV poToken's attestation pending (51AQC7FS: at 0:59): the next client, not the TV one
     * without its poToken. A fresh one was pending too, and without one the server required one (5V8J002W #11).
     */
    @Test
    public void aPendingPoTokenSwitchesTheClient() throws Exception {
        TestController controller = new TestController(video("0IJSLGVTLWs"), "TV");
        controller.onPlay();

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new PoTokenError(PoTokenStatus.PENDING)));

        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(mLog.readAll().get(0)));
        assertEquals(false, isTvPotRejected());
    }

    /**
     * A stall with the poToken's attestation pending, which the SABR stream didn't tell as a PoTokenError: reloaded with the same
     * client, it froze there (51AQC7FS: at 0:59). The next client.
     */
    @Test
    public void aStallWithTheAttestationPendingSwitchesTheClient() throws Exception {
        TestController controller = new TestController(video("0IJSLGVTLWs"), "TV", playerStub(atMs(59_910, 567_217)));
        controller.mProtocol = PlayerFailure.PROTOCOL_SABR;
        controller.onPlay();
        ProtectionStatuses.onStatus("0IJSLGVTLWs", PoTokenStatus.PENDING);

        controller.onLongBuffering();

        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(mLog.readAll().get(0)));
    }

    /**
     * KWBGDHPX #147: woken after 19 h, the attestation pending from the resume, stalled 40 s on, and the run was switched to VISIONOS
     * for a day. As a PoTokenError after a long pause (FQDZE97J #1): the same client with its poToken made again first, once a video,
     * then the wall's switch.
     */
    @Test
    public void aStallWithTheAttestationPendingAfterALongPauseRefreshesTheSameClientFirst() throws Exception {
        Video video = video("opF4-xiCCpQ");
        TestController controller = new TestController(video, "TV", playerStub(atMs(299_887, 1_663_941)));
        controller.mProtocol = PlayerFailure.PROTOCOL_SABR;
        controller.mSwitchedTo = null;
        controller.onNewVideo(video);
        controller.onPlay();
        controller.onPause();
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofHours(19));
        controller.onPlay();
        ProtectionStatuses.onStatus("opF4-xiCCpQ", PoTokenStatus.PENDING);
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofSeconds(58));

        controller.onLongBuffering();
        assertEquals(Arrays.asList("resume_refresh", "reset_potoken:TV", "reload_video"), getActions(getLastEvent()));
        assertEquals(1, controller.mSwitches);

        controller.onLongBuffering();
        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(getLastEvent()));
    }

    /**
     * KWBGDHPX #122: the TV slept while the video played, so its player went with no pause told, and it was reloaded 11 h later. The
     * time its player was gone counts as a pause: the same client first.
     */
    @Test
    public void aStallOfAVideoWhosePlayerWasGoneForHoursRefreshesTheSameClientFirst() throws Exception {
        Video video = video("NDi6AJln6EY");
        TestController controller = new TestController(video, "TV", playerStub(atMs(189_884, 1_307_051)));
        controller.mProtocol = PlayerFailure.PROTOCOL_SABR;
        controller.mSwitchedTo = null;
        controller.onNewVideo(video);
        controller.onPlay();
        controller.onEngineReleased();
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofHours(11));
        controller.onNewVideo(video);
        controller.onPlay();
        ProtectionStatuses.onStatus("NDi6AJln6EY", PoTokenStatus.PENDING);

        controller.onLongBuffering();

        assertEquals(Arrays.asList("resume_refresh", "reset_potoken:TV", "reload_video"), getActions(getLastEvent()));
    }

    /**
     * A player gone for a moment (an engine restart) is no pause: the wall's switch, as before
     */
    @Test
    public void aStallAfterAnEngineRestartIsntAResume() throws Exception {
        Video video = video("NDi6AJln6EY");
        TestController controller = new TestController(video, "TV", playerStub(atMs(189_884, 1_307_051)));
        controller.mProtocol = PlayerFailure.PROTOCOL_SABR;
        controller.onNewVideo(video);
        controller.onPlay();
        controller.onEngineReleased();
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofSeconds(3));
        controller.onNewVideo(video);
        controller.onPlay();
        ProtectionStatuses.onStatus("NDi6AJln6EY", PoTokenStatus.PENDING);

        controller.onLongBuffering();

        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(getLastEvent()));
    }

    /**
     * The server sends on for its grace period and the buffer plays out: the stall of an attestation that went pending at the resume
     * may be told after the resume's two minutes. Still the pause's.
     */
    @Test
    public void aStallToldLongAfterTheResumeThatTurnedItPendingIsStillThePauses() throws Exception {
        Video video = video("opF4-xiCCpQ");
        TestController controller = new TestController(video, "TV", playerStub(atMs(299_887, 1_663_941)));
        controller.mProtocol = PlayerFailure.PROTOCOL_SABR;
        controller.mSwitchedTo = null;
        controller.onNewVideo(video);
        controller.onPlay();
        controller.onPause();
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofHours(19));
        controller.onPlay();
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofSeconds(1));
        ProtectionStatuses.onStatus("opF4-xiCCpQ", PoTokenStatus.PENDING);
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(3));

        controller.onLongBuffering();

        assertEquals(Arrays.asList("resume_refresh", "reset_potoken:TV", "reload_video"), getActions(getLastEvent()));
    }

    /**
     * Pending since before the pause (a client that's always so), and stalled long after the resume: the client's, the wall's switch
     */
    @Test
    public void aStallOfAnAttestationPendingSinceBeforeThePauseIsntThePauses() throws Exception {
        Video video = video("opF4-xiCCpQ");
        TestController controller = new TestController(video, "IOS", playerStub(atMs(299_887, 1_663_941)));
        controller.mProtocol = PlayerFailure.PROTOCOL_SABR;
        controller.onNewVideo(video);
        controller.onPlay();
        ProtectionStatuses.onStatus("opF4-xiCCpQ", PoTokenStatus.PENDING_MISSING);
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofSeconds(10));
        controller.onPause();
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofHours(1));
        controller.onPlay();
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(3));

        controller.onLongBuffering();

        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(getLastEvent()));
    }

    /**
     * KWBGDHPX #103: the first video after boot, TV sent no poToken (PENDING_MISSING from its start), stalled at the wall at 0:59.9,
     * and the run left TV. As the PoTokenError of it: the order's first client's token made again, once a video.
     */
    @Test
    public void aStallWithNoPoTokenSentByTheFirstClientMakesItAgainOnce() throws Exception {
        TestController controller = new TestController(video("JAm6rABvyUQ"), "TV", playerStub(atMs(59_927, 567_217)));
        controller.mProtocol = PlayerFailure.PROTOCOL_SABR;
        controller.mSwitchedTo = null;
        controller.onPlay();
        ProtectionStatuses.onStatus("JAm6rABvyUQ", PoTokenStatus.PENDING_MISSING);

        controller.onLongBuffering();
        assertEquals(Arrays.asList("potoken_refresh", "reset_potoken:TV", "reload_video"), getActions(getLastEvent()));

        controller.onLongBuffering();
        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(getLastEvent()));
    }

    /**
     * A client that makes no poToken (IOS, always PENDING_MISSING) has none to make again: the wall's switch, as before
     */
    @Test
    public void aStallWithNoPoTokenSentByAClientThatMakesNoneIsTheWalls() throws Exception {
        TestController controller = new TestController(video("JAm6rABvyUQ"), "IOS", playerStub(atMs(59_927, 567_217)));
        controller.mProtocol = PlayerFailure.PROTOCOL_SABR;
        controller.onPlay();
        ProtectionStatuses.onStatus("JAm6rABvyUQ", PoTokenStatus.PENDING_MISSING);

        controller.onLongBuffering();

        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(getLastEvent()));
    }

    /**
     * Attested since (OK after pending), the stall is another's: reloaded, as before
     */
    @Test
    public void aStallAfterTheAttestationCameIsReloaded() throws Exception {
        TestController controller = new TestController(video("0IJSLGVTLWs"), "TV", playerStub(atMs(59_910, 567_217)));
        controller.mProtocol = PlayerFailure.PROTOCOL_SABR;
        controller.onPlay();
        ProtectionStatuses.onStatus("0IJSLGVTLWs", PoTokenStatus.PENDING);
        ProtectionStatuses.onStatus("0IJSLGVTLWs", PoTokenStatus.OK);

        controller.onLongBuffering();

        assertEquals(Arrays.asList("reload_video"), getActions(mLog.readAll().get(0)));
    }

    /**
     * Pending was a SABR stream's before, and the video's DASH now (the client switched to VISIONOS): its stall is reloaded, as
     * before
     */
    @Test
    public void anAttestationPendingOfAStreamBeforeIsntThisStreams() throws Exception {
        TestController controller = new TestController(video("0IJSLGVTLWs"), "VISIONOS", playerStub(atMs(59_910, 567_217)));
        controller.mProtocol = PlayerFailure.PROTOCOL_DASH;
        controller.onPlay();
        ProtectionStatuses.onStatus("0IJSLGVTLWs", PoTokenStatus.PENDING);

        controller.onLongBuffering();

        assertEquals(Arrays.asList("reload_video"), getActions(mLog.readAll().get(0)));
    }

    /**
     * A web client can't stream without its poToken: the next client
     */
    @Test
    public void aRejectedWebPoTokenSwitchesTheClient() throws Exception {
        TestController controller = new TestController(video("dQw4w9WgXcQ"), "WEB");
        controller.onPlay();

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new PoTokenError(PoTokenStatus.INVALID)));

        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(mLog.readAll().get(0)));
    }

    /**
     * Every client said it can't be played: unplayable with its why, tried again in 30 s (not each second)
     */
    @Test
    public void unplayableOnEveryClientIsUnplayable() throws Exception {
        ClientAttempts.clear("ended");
        ClientAttempts.record("ended", ClientAttempts.Attempt.unplayable("TV", "UNPLAYABLE", "This live stream recording is not available."));
        ClientAttempts.record("ended", ClientAttempts.Attempt.unplayable("WEB", "ERROR", "This video is unavailable"));
        ClientAttempts.record("ended", ClientAttempts.Attempt.nullResponse("INNERTUBE"));
        TestController controller = new TestController(video("ended"));

        controller.runFormatErrorAction(new IllegalStateException("fromNullable result is null"));

        JSONObject event = mLog.readAll().get(0);
        assertEquals("unplayable", event.getString("kind"));
        assertEquals("UNPLAYABLE", event.getJSONObject("playability").getString("status"));
        assertEquals("This live stream recording is not available.", event.getJSONObject("playability").getString("reason"));
        assertEquals("reload_video_30s", event.getJSONArray("actions").getString(0));
    }

    /**
     * Every client said it's gone (BG2Y27G3: removed by the uploader): it won't be in 30 s either. Opened by the user, it stays with
     * its why.
     */
    @Test
    public void aVideoGoneOnEveryClientIsntTriedAgain() throws Exception {
        ClientAttempts.clear("removed");
        ClientAttempts.record("removed", ClientAttempts.Attempt.unplayable("TV", "ERROR", "This video has been removed by the uploader"));
        ClientAttempts.record("removed", ClientAttempts.Attempt.unplayable("WEB", "ERROR", "Video unavailable"));
        ClientAttempts.record("removed", ClientAttempts.Attempt.nullResponse("INNERTUBE"));
        TestController controller = new TestController(video("removed"));

        controller.runFormatErrorAction(new IllegalStateException("fromNullable result is null"));

        JSONObject event = mLog.readAll().get(0);
        assertEquals("unplayable", event.getString("kind"));
        assertEquals(Arrays.asList("gone_stay"), getActions(event));
    }

    /**
     * Refused for the viewer's age (6ABPRYGH: every client, 5 opens, each tried again every 30 s): it won't play in 30 s either
     */
    @Test
    public void anAgeGatedVideoIsntTriedAgain() throws Exception {
        ClientAttempts.clear("adults");
        ClientAttempts.record("adults", ClientAttempts.Attempt.unplayable("TV", "UNPLAYABLE",
                "Sign in to your primary account to confirm your age."));
        ClientAttempts.record("adults", ClientAttempts.Attempt.unplayable("WEB", "LOGIN_REQUIRED", "Sign in to confirm your age", false,
                null, true));
        ClientAttempts.record("adults", ClientAttempts.Attempt.unplayable("WEB_EMBED", "ERROR", "This video is unavailable"));
        TestController controller = new TestController(video("adults"));

        controller.runFormatErrorAction(new IllegalStateException("fromNullable result is null"));

        assertEquals(Arrays.asList("age_gated_stay"), getActions(mLog.readAll().get(0)));
    }

    /**
     * 21ex9zU6iWg on the emulator: ten clients said it isn't available in the country, WEB_EMBED that it's age-restricted, and the
     * record said age_gated_stay with no client marked age-gated. The attempt the age gate came from says so; the others don't.
     */
    @Test
    public void anAgeGatedAttemptIsMarkedInTheRecord() throws Exception {
        ClientAttempts.clear("21ex9zU6iWg");
        ClientAttempts.record("21ex9zU6iWg", ClientAttempts.Attempt.unplayable("TV", "UNPLAYABLE",
                "The uploader has not made this video available in your country"));
        ClientAttempts.record("21ex9zU6iWg", ClientAttempts.Attempt.unplayable("WEB_EMBED", "UNPLAYABLE",
                "Sorry, this content is age-restricted", false, null, true));
        TestController controller = new TestController(video("21ex9zU6iWg"));

        try {
            controller.runFormatErrorAction(new IllegalStateException("fromNullable result is null"));

            JSONObject event = mLog.readAll().get(0);
            assertEquals(Arrays.asList("age_gated_stay"), getActions(event));
            // As the first client said it
            assertEquals("The uploader has not made this video available in your country",
                    event.getJSONObject("playability").getString("reason"));
            JSONArray attempts = event.getJSONArray("clientAttempts");
            assertFalse(attempts.getJSONObject(0).has("ageGated"));
            assertTrue(attempts.getJSONObject(1).getBoolean("ageGated"));
        } finally {
            ClientAttempts.clear("21ex9zU6iWg");
        }
    }

    /**
     * 21ex9zU6iWg is both: WEB_EMBED's age gate, and WEB's answer listing only AU where the request came from the US. Both are told,
     * and which client said each.
     */
    @Test
    public void aVideoBothAgeGatedAndRegionBlockedIsToldAsBoth() throws Exception {
        ClientAttempts.clear("21ex9zU6iWg");
        ClientAttempts.record("21ex9zU6iWg", ClientAttempts.Attempt.unplayable("TV", "UNPLAYABLE",
                "The uploader has not made this video available in your country"));
        ClientAttempts.record("21ex9zU6iWg", ClientAttempts.Attempt.unplayable("WEB", "UNPLAYABLE", "Video unavailable", false, null,
                false, true));
        ClientAttempts.record("21ex9zU6iWg", ClientAttempts.Attempt.unplayable("WEB_EMBED", "UNPLAYABLE",
                "Sorry, this content is age-restricted", false, null, true));
        TestController controller = new TestController(video("21ex9zU6iWg"));

        try {
            controller.runFormatErrorAction(new IllegalStateException("fromNullable result is null"));

            JSONObject event = mLog.readAll().get(0);
            assertEquals(Arrays.asList("age_gated_region_blocked_stay"), getActions(event));
            JSONArray attempts = event.getJSONArray("clientAttempts");
            assertFalse(attempts.getJSONObject(0).has("regionBlocked"));
            assertTrue(attempts.getJSONObject(1).getBoolean("regionBlocked"));
            assertFalse(attempts.getJSONObject(1).has("ageGated"));
            assertTrue(attempts.getJSONObject(2).getBoolean("ageGated"));
            assertFalse(attempts.getJSONObject(2).has("regionBlocked"));
        } finally {
            ClientAttempts.clear("21ex9zU6iWg");
        }
    }

    /**
     * Region blocked alone: told so where it read unplayable or gone. Whether it's lasting is as without it: a client that didn't
     * answer may still play it.
     */
    @Test
    public void aRegionBlockedVideoIsToldSo() {
        ClientAttempts.Attempt web = ClientAttempts.Attempt.unplayable("WEB", "UNPLAYABLE", "Video unavailable", false, null, false, true);

        assertEquals("region_blocked", ErrorFixerController.getLastingCause(Arrays.asList(
                ClientAttempts.Attempt.unplayable("TV", "UNPLAYABLE", "The uploader has not made this video available in your country"),
                web), null));
        assertEquals("region_blocked", ErrorFixerController.getLastingCause(Arrays.asList(
                ClientAttempts.Attempt.unplayable("WEB_EMBED", "ERROR", "This video is unavailable"),
                ClientAttempts.Attempt.unplayable("WEB", "ERROR", "Video unavailable", false, null, false, true)), null));
        assertEquals(null, ErrorFixerController.getLastingCause(Arrays.asList(web,
                ClientAttempts.Attempt.exception("TV", new java.net.SocketTimeoutException("timeout"))), null));
        // Without it, as before
        assertEquals("unplayable", ErrorFixerController.getLastingCause(Arrays.asList(
                ClientAttempts.Attempt.unplayable("WEB", "UNPLAYABLE", "Video unavailable")), null));
    }

    /**
     * A client asked for a sign-in not for the age (a bot check, LOGIN_REQUIRED too): that may pass, it's tried again
     */
    @Test
    public void anAgeGateWithABotCheckIsTriedAgain() throws Exception {
        ClientAttempts.clear("botcheck");
        ClientAttempts.record("botcheck", ClientAttempts.Attempt.unplayable("TV", "LOGIN_REQUIRED", "Sign in to confirm you're not a bot"));
        ClientAttempts.record("botcheck", ClientAttempts.Attempt.unplayable("WEB", "LOGIN_REQUIRED", "Sign in to confirm your age", false,
                null, true));
        TestController controller = new TestController(video("botcheck"));

        controller.runFormatErrorAction(new IllegalStateException("fromNullable result is null"));

        assertEquals(Arrays.asList("reload_video_30s"), getActions(mLog.readAll().get(0)));
    }

    /**
     * What every client said is the playability's: the error of a fetch that gave no formats is no exception of the player's, and isn't
     * recorded as one (a chain of members-only videos was 19 failures with it, 8E1WXX00)
     */
    @Test
    public void anUnplayableVideosEmptyFetchIsNotAnError() throws Exception {
        ClientAttempts.clear("members");
        ClientAttempts.record("members", ClientAttempts.Attempt.unplayable("TV", "UNPLAYABLE", "This video is available to this channel's members"));
        TestController controller = new TestController(video("members"));

        controller.runFormatErrorAction(new IllegalStateException("fromNullable result is null"));

        JSONObject event = mLog.readAll().get(0);
        assertEquals("unplayable", event.getString("kind"));
        assertEquals(false, event.has("error"));
        assertEquals("UNPLAYABLE", event.getJSONObject("playability").getString("status"));
    }

    /**
     * The player has no video at hand (DMQEWB9B #1: no video ID, position or formats): the failure is of the one the formats tried are
     * of
     */
    @Test
    public void aFailureWithoutAVideoHasTheOneTheFormatsAreOf() throws Exception {
        FormatAttempts.onNewVideo(RuntimeEnvironment.getApplication(), "bjJy8qsTBgw");
        TestController controller = new TestController(null);

        try {
            controller.runFormatErrorAction(new IllegalStateException("boom"));

            assertEquals("bjJy8qsTBgw", mLog.readAll().get(0).getString("videoId"));
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * Every client's request was refused: the player's title says why and by which host, a message too, once a run. It stayed black,
     * saying nothing. Waited for as the network.
     */
    @Test
    public void anEmptyFetchSaysWhyWithItsHost() throws Exception {
        ClientAttempts.clear("refused");
        ClientAttempts.record("refused", ClientAttempts.Attempt.exception("TV", new ConnectException("ECONNREFUSED")));
        ClientAttempts.record("refused", ClientAttempts.Attempt.exception("WEB", new ConnectException("ECONNREFUSED")));
        List<Object> titles = new ArrayList<>();
        TestController controller = new TestController(video("refused"), null, titledPlayerStub(titles));

        controller.runFormatErrorAction(new IllegalStateException("fromNullable result is null: refused (www.youtube.com)"));
        controller.runFormatErrorAction(new IllegalStateException("fromNullable result is null: refused (www.youtube.com)"));

        String shown = "loadFormatInfo error: refused (www.youtube.com)";
        assertEquals(Arrays.asList(shown, shown), titles);
        assertEquals(1, ShadowToast.shownToastCount());
        assertEquals(shown, ShadowToast.getTextOfLatestToast());
        assertEquals("network_wait", getActions(mLog.readAll().get(0)).get(0));
    }

    /**
     * No request failed: there's nothing to say, as before
     */
    @Test
    public void anEmptyFetchWithoutAReasonShowsNothing() throws Exception {
        ClientAttempts.clear("empty");
        ClientAttempts.record("empty", ClientAttempts.Attempt.nullResponse("TV"));
        List<Object> titles = new ArrayList<>();
        TestController controller = new TestController(video("empty"), null, titledPlayerStub(titles));

        controller.runFormatErrorAction(new IllegalStateException("fromNullable result is null"));

        assertEquals(Collections.emptyList(), titles);
        assertEquals(0, ShadowToast.shownToastCount());
    }

    /**
     * What the clients said of the video goes before the request that failed: it's unplayable, not a format error
     */
    @Test
    public void anUnplayableVideosFailedRequestIsntItsReason() throws Exception {
        ClientAttempts.clear("blocked");
        ClientAttempts.record("blocked", ClientAttempts.Attempt.unplayable("TV", "UNPLAYABLE", "This live stream recording is not available."));
        ClientAttempts.record("blocked", ClientAttempts.Attempt.exception("WEB", interpreterTlsFailure()));
        List<Object> titles = new ArrayList<>();
        TestController controller = new TestController(video("blocked"), null, titledPlayerStub(titles));

        controller.runFormatErrorAction(new IllegalStateException("fromNullable result is null: TLS failed (www.google.com)"));

        assertEquals("unplayable", mLog.readAll().get(0).getString("kind"));
        assertEquals(Collections.singletonList("This live stream recording is not available."), titles);
    }

    /**
     * @param titles the player's, in order, as they're set
     */
    private static PlaybackView titledPlayerStub(List<Object> titles) {
        PlaybackView stub = playerStub();

        return (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(), new Class<?>[]{PlaybackView.class},
                (proxy, method, args) -> {
                    if ("setTitle".equals(method.getName())) {
                        titles.add(args[0]);
                    }

                    return method.invoke(stub, args);
                });
    }

    /**
     * One that failed otherwise has its error
     */
    @Test
    public void aFormatErrorKeepsItsError() throws Exception {
        ClientAttempts.clear("offline2");
        ClientAttempts.record("offline2", ClientAttempts.Attempt.exception("WEB", new IllegalStateException("timeout")));
        TestController controller = new TestController(video("offline2"));

        controller.runFormatErrorAction(new IllegalStateException("fromNullable result is null"));

        JSONObject event = mLog.readAll().get(0);
        assertEquals("format_error", event.getString("kind"));
        assertEquals("IllegalStateException", event.getJSONObject("error").getString("class"));
    }

    /**
     * N888ND4C #25-#36: four TV clients said the video is blocked in the country, and WEB's poToken failing TLS to www.google.com made it
     * a network failure, reloaded every 2-30 s. A client that couldn't connect says nothing of the video.
     */
    @Test
    public void aClientThatCouldntConnectSaysNothingOfTheVideo() throws Exception {
        ClientAttempts.clear("qrkIiYAuarM");

        for (String client : Arrays.asList("TV", "TV_SAMSUNG", "VISIONOS", "TV_DOWNGRADED")) {
            ClientAttempts.record("qrkIiYAuarM", ClientAttempts.Attempt.unplayable(client, "UNPLAYABLE",
                    "The uploader has not made this video available in your country"));
        }

        ClientAttempts.record("qrkIiYAuarM", ClientAttempts.Attempt.exception("WEB", interpreterTlsFailure()));
        TestController controller = new TestController(video("qrkIiYAuarM"));

        controller.runFormatErrorAction(new IllegalStateException("fromNullable result is null"));

        JSONObject event = mLog.readAll().get(0);
        assertEquals("unplayable", event.getString("kind"));
        assertFalse(getActions(event).contains("network_wait"));
    }

    /**
     * The fetch failed on a connection after a client answered: YouTube was reached, the network isn't waited for
     */
    @Test
    public void aConnectionErrorAfterAnAnswerIsntTheNetworks() throws Exception {
        ClientAttempts.clear("H8ZP1GPV");
        ClientAttempts.record("H8ZP1GPV", ClientAttempts.Attempt.http("TV", 403));
        ClientAttempts.record("H8ZP1GPV", ClientAttempts.Attempt.exception("WEB", interpreterTlsFailure()));
        TestController controller = new TestController(video("H8ZP1GPV"));

        controller.runFormatErrorAction(interpreterTlsFailure());

        assertFalse(getActions(mLog.readAll().get(0)).contains("network_wait"));
        assertTrue(ErrorFixerController.hasAnyAnswer(ClientAttempts.get("H8ZP1GPV")));
        assertFalse(ErrorFixerController.hasAnyAnswer(Collections.singletonList(ClientAttempts.Attempt.exception("WEB", interpreterTlsFailure()))));
    }

    private static IllegalStateException interpreterTlsFailure() {
        return new IllegalStateException("Interrupted OkHttp request to https://www.google.com/js/th/Q7CpzE9Q6U_GxQJJIXImOSZigJcC3wnpAZVIVfECCbU.js",
                new SSLHandshakeException("Connection closed by peer"));
    }

    /**
     * Its why is the player's title, seen only with the controls: they come up with it
     */
    @Test
    public void unplayableOnEveryClientShowsTheControls() throws Exception {
        ClientAttempts.clear("ended");
        ClientAttempts.record("ended", ClientAttempts.Attempt.unplayable("TV", "UNPLAYABLE", "This live stream recording is not available."));
        ClientAttempts.record("ended", ClientAttempts.Attempt.unplayable("WEB", "UNPLAYABLE", "This live stream recording is not available."));
        List<String> calls = new ArrayList<>();
        PlaybackView stub = playerStub();
        PlaybackView player = (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(), new Class<?>[]{PlaybackView.class},
                (proxy, method, args) -> {
                    if (Arrays.asList("setTitle", "showOverlay", "showControls").contains(method.getName())) {
                        calls.add(method.getName() + "(" + args[0] + ")");
                    }

                    return method.invoke(stub, args);
                });
        TestController controller = new TestController(video("ended"), null, player);

        controller.runFormatErrorAction(new IllegalStateException("fromNullable result is null"));

        assertEquals(Arrays.asList("setTitle(This live stream recording is not available.)", "showOverlay(true)"), calls);
    }

    /**
     * One client failed otherwise (e.g. no network): still a format error
     */
    @Test
    public void unplayableOnSomeClientsIsAFormatError() throws Exception {
        ClientAttempts.clear("offline");
        ClientAttempts.record("offline", ClientAttempts.Attempt.unplayable("TV", "ERROR", "This video is unavailable"));
        ClientAttempts.record("offline", ClientAttempts.Attempt.exception("WEB", new IllegalStateException("timeout")));
        TestController controller = new TestController(video("offline"));

        controller.runFormatErrorAction(new IllegalStateException("fromNullable result is null"));

        assertEquals("format_error", mLog.readAll().get(0).getString("kind"));
    }

    /**
     * Prepared again (e.g. reloaded): the audio's first segments came, the video's init is still loading
     */
    /**
     * Reloading once may clear it (a hung connection). Again soon after, the connection can't keep up: the next size down, for this video
     */
    @Test
    public void aRepeatedStallLowersTheQualityAndRestartsTheEngine() throws Exception {
        TestController controller = new TestController(video("g_jLBnnQuwE"), QUALITIES, QUALITIES.get(0));
        controller.onPlay();

        controller.onLongBuffering();
        controller.onPlay();
        assertEquals(null, getPlayerData().getTempVideoFormat());

        controller.onLongBuffering();

        List<JSONObject> events = mLog.readAll();
        assertEquals(Arrays.asList("reload_video"), getActions(events.get(0)));
        assertEquals(Arrays.asList("lower_quality", "restart_engine"), getActions(events.get(1)));
        assertLowered(getPlayerData().getTempVideoFormat());
    }

    /**
     * Kept when the video's reloaded (the reload clears temp formats), gone with another video
     */
    @Test
    public void theLoweredQualityIsForThisVideoOnly() throws Exception {
        Video video = video("g_jLBnnQuwE");
        TestController controller = new TestController(video, QUALITIES, QUALITIES.get(0));
        controller.onNewVideo(video);
        controller.onPlay();
        controller.onLongBuffering();
        controller.onPlay();
        controller.onLongBuffering();

        getPlayerData().setTempVideoFormat(null);
        controller.onNewVideo(video);
        assertLowered(getPlayerData().getTempVideoFormat());

        getPlayerData().setTempVideoFormat(null);
        controller.onNewVideo(video("other"));
        assertEquals(null, getPlayerData().getTempVideoFormat());
    }

    /**
     * A seek while paused, e.g. a video stopped at its end: no stall check. Paused where it never gets ready, the "stall" reloaded
     * the video from 0:00 (9lKpEOEbr0U over DASH)
     */
    @Test
    public void aSeekWhilePausedIsNoStall() throws Exception {
        TestController controller = new TestController(video("9lKpEOEbr0U"), null, playerStub(false));
        controller.onPlay();
        controller.onPause();

        controller.onSeekEnd();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(30));

        assertEquals(0, mLog.readAll().size());
    }

    /**
     * A seek that ended with the player playing already (ZEWM787N #3: a rewind to 0:00 in the buffer): no play is told after it, and
     * the timer it started reloaded the video 20 s later. No check then.
     */
    @Test
    public void aSeekThatEndsPlayingIsNoStall() throws Exception {
        Map<String, Object> answers = new HashMap<>();
        answers.put("getPlayWhenReady", true);
        answers.put("isPlaying", true);
        TestController controller = new TestController(video("8hjg0TvvaNI"), null, playerStub(answers));
        controller.onPlay();

        controller.onSeekEnd();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(30));

        assertEquals(0, mLog.readAll().size());
        assertEquals(0, controller.mReloads.size());
    }

    /**
     * The timer ran out while it plays (started by anything that no play stopped): not a stall, nothing reloaded
     */
    @Test
    public void aLongBufferingWhilePlayingIsntAStall() throws Exception {
        Map<String, Object> answers = new HashMap<>();
        answers.put("getPlayWhenReady", true);
        answers.put("isPlaying", true);
        TestController controller = new TestController(video("8hjg0TvvaNI"), null, playerStub(answers));

        controller.onLongBuffering();

        assertEquals(0, mLog.readAll().size());
        assertEquals(0, controller.mReloads.size());
    }

    /**
     * KZQW70NM: a DVR resume 32 min behind the live end got empty chunks, then "live head" waits, left at 16.8 s. Far behind the end the
     * segments exist: its formats are fetched again at once.
     */
    @Test
    public void headWaitsFarBehindTheLiveEndRefetchTheFormats() throws Exception {
        Video live = video("-b9jL4vmh00");
        live.isLive = true;
        TestController controller = new TestController(live, null, playerStub(atMs(1_962_000, 3_924_000)));

        try {
            controller.onBuffering();
            LiveHeadWaits.onWait(C.TRACK_TYPE_VIDEO, 1_250);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3));

            List<JSONObject> events = mLog.readAll();
            assertEquals(1, events.size());
            assertEquals(Arrays.asList("behind_head_refetch", "refetch_formats", "reload_video"), getActions(events.get(0)));
            assertEquals(1, controller.mReloads.size());
        } finally {
            LiveHeadWaits.resetForTesting();
        }
    }

    /**
     * Rewound from the head, where its server had told a wait 2 s before (xCLTpcx9aO8, 2026-12-21): a 4K segment that takes over 2 s to
     * load isn't a stream that ended. Reloaded for it, it went back to its live end.
     */
    @Test
    public void aRewindFromTheHeadIsntReloadedForAWaitBeforeIt() throws Exception {
        Video live = video("xCLTpcx9aO8");
        live.isLive = true;
        TestController controller = new TestController(live, null, playerStub(atMs(85_741_000, 86_417_000)));

        try {
            controller.onPlay();
            LiveHeadWaits.onWait(C.TRACK_TYPE_AUDIO, 1_250);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
            controller.onBuffering();
            controller.onSeekEnd();
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5));

            assertEquals(0, mLog.readAll().size());
            assertEquals(0, controller.mReloads.size());

            // One told there since: its segments don't come where they exist
            LiveHeadWaits.onWait(C.TRACK_TYPE_VIDEO, 1_250);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3));

            assertEquals(Arrays.asList("behind_head_refetch", "refetch_formats", "reload_video"), getActions(mLog.readAll().get(0)));
            assertEquals(1, controller.mReloads.size());
        } finally {
            LiveHeadWaits.resetForTesting();
        }
    }

    /**
     * Z7MEBTAK #1: stalled 0.2 s before the end, its video renderer never ready: play_end came at the long stall's 20 s. At the video's
     * end, a few seconds of buffering end it.
     */
    @Test
    public void aStallAtTheVideosEndEndsItSooner() throws Exception {
        TestController controller = new TestController(video("8QJcnYs2B7E"), null, playerStub(atMs(1_222_000, 1_222_200)));
        controller.onPlay();

        controller.onBuffering();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4));

        List<JSONObject> events = mLog.readAll();
        assertEquals(1, events.size());
        assertEquals(Collections.singletonList("play_end"), getActions(events.get(0)));
        assertEquals(1, controller.mPlayEnds);
    }

    /**
     * Not far from its end: the long stall's 20 s, as before
     */
    @Test
    public void aStallBeforeTheVideosEndWaitsAsBefore() throws Exception {
        TestController controller = new TestController(video("8QJcnYs2B7E"), null, playerStub(atMs(600_000, 1_222_200)));
        controller.onPlay();

        controller.onBuffering();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4));

        assertEquals(0, mLog.readAll().size());
    }

    /**
     * A seek while playing that doesn't get ready in 20 s is a stall, as before
     */
    @Test
    public void aSeekWhilePlayingThatHangsIsAStall() throws Exception {
        TestController controller = new TestController(video("9lKpEOEbr0U"), null, playerStub(true));
        controller.onPlay();

        controller.onSeekEnd();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(21));

        List<JSONObject> events = mLog.readAll();

        assertEquals(1, events.size());
        assertEquals("stall", events.get(0).getString("kind"));
        assertEquals(Arrays.asList("reload_video"), getActions(events.get(0)));
    }

    /**
     * A video that played, stalled at its end (over DASH, past its whole-second length): it ended, and isn't reloaded from 0:00
     */
    @Test
    public void aStallAtTheEndOfAVideoEndsIt() throws Exception {
        TestController controller = new TestController(video("9lKpEOEbr0U"), null, playerStub(atMs(1_972_000, 1_972_000)));
        controller.onPlay();

        controller.onLongBuffering();

        assertEquals(Arrays.asList("play_end"), getActions(mLog.readAll().get(0)));
        assertEquals(1, controller.mPlayEnds);
    }

    /**
     * One that never played is stuck, even near its end
     */
    @Test
    public void aStallOfAVideoThatNeverPlayedIsntItsEnd() throws Exception {
        TestController controller = new TestController(video("9lKpEOEbr0U"), null, playerStub(atMs(1_972_000, 1_972_000)));

        controller.onLongBuffering();

        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(mLog.readAll().get(0)));
        assertEquals(0, controller.mPlayEnds);
    }

    /**
     * Further from its end, a stall is reloaded, as before
     */
    @Test
    public void aStallBeforeTheEndOfAVideoIsReloaded() throws Exception {
        TestController controller = new TestController(video("9lKpEOEbr0U"), null, playerStub(atMs(1_960_000, 1_972_000)));
        controller.onPlay();

        controller.onLongBuffering();

        assertEquals(Arrays.asList("reload_video"), getActions(mLog.readAll().get(0)));
        assertEquals(0, controller.mPlayEnds);
    }

    /**
     * A video that played failed half a second before its end (tunneled sound drained at the end of the stream, 9TJXo63g6JA at 3:21.3 of
     * 3:21.8): it ended, without the error's message or a restart where nothing's left to play
     */
    @Test
    public void anEngineErrorAtTheEndOfAVideoEndsIt() throws Exception {
        TestController controller = new TestController(video("9TJXo63g6JA"), null, playerStub(atMs(201_300, 201_800)));
        controller.onPlay();

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_UNEXPECTED, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new IllegalStateException());

        assertEquals(Arrays.asList("play_end"), getActions(mLog.readAll().get(0)));
        assertEquals(1, controller.mPlayEnds);
        assertEquals(0, ShadowToast.shownToastCount());
    }

    /**
     * Further from its end, the same error restarts the engine, as before
     */
    @Test
    public void anEngineErrorBeforeTheEndOfAVideoRestartsTheEngine() throws Exception {
        TestController controller = new TestController(video("9TJXo63g6JA"), null, playerStub(atMs(190_000, 201_800)));
        controller.onPlay();

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_UNEXPECTED, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new IllegalStateException());

        assertEquals(Arrays.asList("restart_engine"), getActions(mLog.readAll().get(0)));
        assertEquals(0, controller.mPlayEnds);
    }

    /**
     * A live stream stalls in the last minutes of its timeline (FVNAAYZD #29: 25 s before its end): it may have ended, so its metadata
     * is read again while the reload goes on. Not live any more, it ended: what the reload would load isn't, and playing ends.
     */
    @Test
    public void aLiveStreamThatStalledNearItsEndIsEndedByItsMetadata() throws Exception {
        Video live = video("pfsI290BV4U");
        live.isLive = true;
        TestController controller = new TestController(live, null, playerStub(atMs(3_601_200, 3_626_700)));
        controller.onPlay();

        controller.onLongBuffering();

        assertEquals(Arrays.asList("live_end_check", "reload_video"), getActions(mLog.readAll().get(0)));
        assertEquals(0, controller.mPlayEnds);

        controller.mOnMetadata.onMetadata(metadata(false));

        assertEquals(1, controller.mPlayEnds);
        assertEquals(1, controller.mCancels);
        assertEquals(true, live.isLiveEnd);
    }

    /**
     * Live still, by what the server says: the stall is a connection's, and the stream is reloaded as before
     */
    @Test
    public void aLiveStreamTheServerCallsLiveIsNotEnded() throws Exception {
        Video live = video("pfsI290BV4U");
        live.isLive = true;
        TestController controller = new TestController(live, null, playerStub(atMs(3_601_200, 3_626_700)));
        controller.onPlay();

        controller.onLongBuffering();
        controller.mOnMetadata.onMetadata(metadata(true));

        assertEquals(0, controller.mPlayEnds);
        assertEquals(0, controller.mCancels);
        assertEquals(false, live.isLiveEnd);
    }

    /**
     * At its head, far from the end of its timeline, a live stream's stall is no end: nothing is asked
     */
    @Test
    public void aLiveStreamThatStalledFarFromItsEndIsNotChecked() throws Exception {
        Video live = video("pfsI290BV4U");
        live.isLive = true;
        TestController controller = new TestController(live, null, playerStub(atMs(1_000_000, 3_626_700)));
        controller.onPlay();

        controller.onLongBuffering();

        assertEquals(Arrays.asList("reload_video"), getActions(mLog.readAll().get(0)));
        assertEquals(null, controller.mOnMetadata);
    }

    /**
     * GWS5HG2H #1-#3: a live stream's head stood still, its server answering each request that the next segment wasn't there yet, and a
     * reload every 21 s got the same from a black screen. Waited in place, the user told once, checked again a stall later; reloaded as
     * before once the server's waits stop. The stand is recorded once, when it ends, with the checks that found it standing after its
     * first (see ErrorFixerController#holdLiveHeadStand).
     */
    @Test
    public void aLiveStallAtAHeadThatStandsStillWaitsInPlace() throws Exception {
        Video live = video("pfsI290BV4U");
        live.isLive = true;
        TestController controller = new TestController(live, null, playerStub(atMs(1_000_000, 3_626_700)));
        controller.onPlay();
        LiveHeadWaits.onWait(C.TRACK_TYPE_VIDEO, 5_000);

        controller.onLongBuffering();

        // Held: recorded when the stand ends
        assertTrue(mLog.readAll().isEmpty());
        assertEquals(1, ShadowToast.shownToastCount());

        // A stall later, the server still waiting
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(15));
        LiveHeadWaits.onWait(C.TRACK_TYPE_AUDIO, 5_000);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6));

        assertTrue(mLog.readAll().isEmpty());
        assertEquals(0, controller.mReloads.size());
        assertEquals(1, ShadowToast.shownToastCount());

        // No wait told since: reloaded, and the stand it ends recorded first
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(21));

        List<JSONObject> events = mLog.readAll();
        assertEquals(2, events.size());
        assertEquals(Arrays.asList("live_head_wait"), getActions(events.get(0)));
        assertEquals(1, events.get(0).getJSONObject("details").getInt("headStandRepeats"));
        assertEquals("other_fix", events.get(0).getJSONObject("details").getString("headStandEnd"));
        assertEquals(Arrays.asList("reload_video"), getActions(events.get(1)));
        assertEquals(1, controller.mReloads.size());
    }

    /**
     * Electriceel #300: TV's server sent no media of a live stream for its broadcaster's ad break. Told as the picture still plays, it goes
     * to VISIONOS, which gets the break's segments. Once a break: back on a held client in it, that one couldn't play it.
     */
    @Test
    public void aLiveStreamHeldForAnAdBreakGoesToVisionOsOnceABreak() throws Exception {
        TestController controller = new TestController(live(), "TV", playerStub(atMs(600_000, 615_000)));
        controller.mIsMovedByName = true;
        controller.onPlay();

        LiveAdHolds.onHold(adHold("break1", 780_000));
        controller.applyAdHold();
        controller.applyAdHold();

        assertEquals(Collections.singletonList("VISIONOS"), controller.mMovedTo);
        List<JSONObject> events = mLog.readAll();
        assertEquals(1, events.size());
        assertEquals(Arrays.asList("client_for_video:VISIONOS", "reload_video"), getActions(events.get(0)));
        assertEquals(190_000, events.get(0).getJSONObject("details").getLong("adBreakMs"));
        assertEquals(1, ShadowToast.shownToastCount());
        assertEquals(liveDashSuggestion(), ShadowToast.getTextOfLatestToast());

        LiveAdHolds.onHold(adHold("break2", 2_000_000));
        controller.applyAdHold();

        assertEquals(Arrays.asList("VISIONOS", "VISIONOS"), controller.mMovedTo);
    }

    /**
     * "Prefer DASH for live streams" isn't suggested to a user who has it on
     */
    @Test
    public void aSettingThatsOnIsntSuggestedInAnAdBreak() throws Exception {
        boolean isPreferred = MediaServiceData.instance().isLiveDashPreferred();
        MediaServiceData.instance().setLiveDashPreferred(true);

        try {
            TestController controller = new TestController(live(), "TV", playerStub(atMs(600_000, 615_000)));
            controller.mIsMovedByName = true;
            controller.onPlay();
            LiveAdHolds.onHold(adHold("break1", 780_000));
            controller.applyAdHold();

            assertEquals(1, controller.mMovedTo.size());
            assertEquals(0, ShadowToast.shownToastCount());

            // It can't be moved: told of the break alone
            controller.mIsMovedByName = false;
            controller.onBuffering();
            holdForSeconds(controller, 4);

            assertEquals(RuntimeEnvironment.getApplication().getString(R.string.msg_live_ad_break), ShadowToast.getTextOfLatestToast());
        } finally {
            MediaServiceData.instance().setLiveDashPreferred(isPreferred);
        }
    }

    /**
     * Another video's hold, or one told while it's paused, moves nothing
     */
    @Test
    public void aPausedLiveStreamOrAnotherVideosAdBreakMovesNothing() throws Exception {
        TestController controller = new TestController(live(), "TV", playerStub(atMs(600_000, 615_000)));
        controller.mIsMovedByName = true;
        controller.onPlay();

        LiveAdHolds.onHold(new LiveAdHold("another", C.TRACK_TYPE_VIDEO, 5_000, "break1", 190_000, 780_000));
        controller.applyAdHold();
        assertTrue(controller.mMovedTo.isEmpty());

        controller.onPause();
        LiveAdHolds.onHold(adHold("break1", 780_000));
        controller.applyAdHold();
        assertTrue(controller.mMovedTo.isEmpty());

        controller.onPlay();
        controller.applyAdHold();
        assertEquals(1, controller.mMovedTo.size());
    }

    /**
     * With no VISIONOS to go to it stands through the break, the user told once. From a place before the break's end its server sends
     * nothing after the break either: once the live position is past the end, it's sent there, and held there all the same, reloaded.
     */
    @Test
    public void aLiveStreamLeftOnAHeldClientIsSentPastTheAdBreakOnceItsOver() throws Exception {
        Map<String, Object> answers = atMs(600_000, 615_000);
        List<Long> sought = new ArrayList<>();
        TestController controller = new TestController(live(), "TV", seekablePlayerStub(answers, sought));
        controller.onPlay();
        controller.onBuffering();

        holdForSeconds(controller, 20);

        assertEquals(1, ShadowToast.shownToastCount());
        assertEquals(RuntimeEnvironment.getApplication().getString(R.string.msg_live_ad_break) + "\n" + liveDashSuggestion(),
                ShadowToast.getTextOfLatestToast());
        assertTrue(sought.isEmpty());
        assertEquals(0, controller.mReloads.size());

        answers.put("getDurationMs", 780_000 + LiveEdge.getBufferMs(getTweaks().getLiveBufferMs(), 780_000));
        holdForSeconds(controller, 4);

        assertEquals(Collections.singletonList(780_500L), sought);
        assertEquals(0, controller.mReloads.size());

        holdForSeconds(controller, 20);

        assertEquals(1, sought.size());
        assertEquals(1, controller.mReloads.size());
        assertEquals(1, ShadowToast.shownToastCount());
    }

    /**
     * A break whose end isn't told is looked past at the live position, now and then
     */
    @Test
    public void aLiveStreamHeldForAnAdBreakWithNoEndIsSentToTheLivePosition() throws Exception {
        List<Long> sought = new ArrayList<>();
        TestController controller = new TestController(live(), "TV", seekablePlayerStub(atMs(600_000, 715_000), sought));
        controller.onPlay();
        controller.onBuffering();

        for (int i = 0; i < 6; i++) {
            LiveAdHolds.onHold(new LiveAdHold("GTaENpC2aF0", C.TRACK_TYPE_VIDEO, 5_000, "break1", -1, -1));
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4));
        }

        assertTrue(sought.isEmpty());

        for (int i = 0; i < 3; i++) {
            LiveAdHolds.onHold(new LiveAdHold("GTaENpC2aF0", C.TRACK_TYPE_VIDEO, 5_000, "break1", -1, -1));
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4));
        }

        assertEquals(Collections.singletonList(715_000 - LiveEdge.getBufferMs(getTweaks().getLiveBufferMs(), 715_000)), sought);
    }

    /**
     * Its long stall in the break isn't reloaded, which goes back to the same place: one record, as it plays
     */
    @Test
    public void aLongStallInAnAdBreakWaitsInPlace() throws Exception {
        TestController controller = new TestController(live(), "TV", playerStub(atMs(600_000, 900_000)));
        controller.onPlay();
        LiveAdHolds.onHold(adHold("break1", 1_000_000));

        controller.onLongBuffering();

        assertTrue(mLog.readAll().isEmpty());
        assertEquals(0, controller.mReloads.size());

        controller.onPlay();

        List<JSONObject> events = mLog.readAll();
        assertEquals(1, events.size());
        assertEquals(Collections.singletonList("ad_break_wait"), getActions(events.get(0)));
        assertEquals(1_000_000 - 900_000 + LiveEdge.getBufferMs(getTweaks().getLiveBufferMs(), 1_000_000),
                events.get(0).getJSONObject("details").getLong("adBreakLeftMs"));
    }

    /**
     * By the setting's own name
     */
    private static String liveDashSuggestion() {
        return RuntimeEnvironment.getApplication().getString(R.string.msg_live_ad_break_dash,
                RuntimeEnvironment.getApplication().getString(R.string.prefer_dash_live_streams));
    }

    private static Video live() {
        Video live = video("GTaENpC2aF0");
        live.isLive = true;
        return live;
    }

    private static LiveAdHold adHold(String breakId, long endPositionMs) {
        return new LiveAdHold("GTaENpC2aF0", C.TRACK_TYPE_VIDEO, 5_000, breakId, 190_000, endPositionMs);
    }

    /**
     * Its server answers each request with the break, one every 4 s
     */
    private static void holdForSeconds(TestController controller, int seconds) {
        for (int i = 0; i < seconds; i += 4) {
            LiveAdHolds.onHold(adHold("break1", 780_000));
            controller.applyAdHold();
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4));
        }
    }

    /**
     * @param answers by method name, read at each call
     */
    private static PlaybackView seekablePlayerStub(Map<String, Object> answers, List<Long> sought) {
        PlaybackView stub = playerStub(answers);

        return (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(), new Class<?>[]{PlaybackView.class},
                (proxy, method, args) -> {
                    if ("setPositionMs".equals(method.getName())) {
                        sought.add((Long) args[0]);
                        return null;
                    }

                    return method.invoke(stub, args);
                });
    }

    /**
     * A load that failed on its connection lately: the network's, not the head's, reloaded as before
     */
    @Test
    public void aLiveStallWithAConnectionErrorIsntTheHeads() throws Exception {
        Video live = video("pfsI290BV4U");
        live.isLive = true;
        TestController controller = new TestController(live, null, playerStub(atMs(1_000_000, 3_626_700)));
        controller.onPlay();
        LiveHeadWaits.onWait(C.TRACK_TYPE_VIDEO, 5_000);
        long now = SystemClock.elapsedRealtime();
        LoadErrors.onLoadError(now - 8_000, now, C.DATA_TYPE_MEDIA, C.TRACK_TYPE_VIDEO, new SocketTimeoutException("timeout"));

        controller.onLongBuffering();

        assertEquals(Arrays.asList("reload_video"), getActions(mLog.readAll().get(0)));
    }

    /**
     * Asked again within a minute it isn't: each stall of a stream that goes on doesn't ask the server
     */
    @Test
    public void aLiveStreamIsCheckedOncePerMinute() throws Exception {
        Video live = video("pfsI290BV4U");
        live.isLive = true;
        TestController controller = new TestController(live, null, playerStub(atMs(3_601_200, 3_626_700)));
        controller.onPlay();

        controller.onLongBuffering();
        controller.onPlay();
        controller.onLongBuffering();

        List<JSONObject> events = mLog.readAll();

        assertEquals(Arrays.asList("live_end_check", "reload_video"), getActions(events.get(0)));
        assertEquals(1, controller.mMetadataLoads);
    }

    /**
     * 97MSK8B6 #2, #4: TV_SAMSUNG's and VISIONOS's DASH answered 503 while the video played, and the client switched for every video
     * after it. The next client for this video only.
     */
    @Test
    public void aServerErrorWhilePlayingMovesTheVideoToTheNextClient() throws Exception {
        TestController controller = new TestController(video("Hf-CqpBeDs0"), "TV_SAMSUNG");
        controller.mNextClient = "VISIONOS";
        controller.onPlay();

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new InvalidResponseCodeException(503, "Service Unavailable", Collections.emptyMap(), dataSpec()));

        assertEquals(Arrays.asList("client_for_video:VISIONOS", "reload_video"), getActions(mLog.readAll().get(0)));
    }

    /**
     * Before it played too: the server's, not the client's poToken or n parameter
     */
    @Test
    public void aServerErrorBeforePlayingMovesTheVideoToTheNextClient() throws Exception {
        TestController controller = new TestController(video("fC86OVoSVJc"), "TV_DOWNGRADED");
        controller.mNextClient = "WEB";

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new InvalidResponseCodeException(503, "Service Unavailable", Collections.emptyMap(),
                        dataSpec())));

        assertEquals(Arrays.asList("client_for_video:WEB", "reload_video"), getActions(mLog.readAll().get(0)));
    }

    /**
     * No other client to pick (e.g. the order has one): switched as before
     */
    @Test
    public void aServerErrorWithNoClientToPickSwitchesTheClient() throws Exception {
        TestController controller = new TestController(video("Hf-CqpBeDs0"), "TV");
        controller.onPlay();

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new InvalidResponseCodeException(503, "Service Unavailable", Collections.emptyMap(), dataSpec()));

        assertEquals(Arrays.asList("switch_next_client:WEB", "reload_video"), getActions(mLog.readAll().get(0)));
    }

    @Test
    public void aServerErrorIsAnHttp5xx() {
        assertTrue(ErrorFixerController.isServerError(new InvalidResponseCodeException(500, null, Collections.emptyMap(), dataSpec())));
        assertTrue(ErrorFixerController.isServerError(new IOException(new InvalidResponseCodeException(503, null, Collections.emptyMap(),
                dataSpec()))));
        assertFalse(ErrorFixerController.isServerError(new InvalidResponseCodeException(403, null, Collections.emptyMap(), dataSpec())));
        assertFalse(ErrorFixerController.isServerError(new InvalidResponseCodeException(429, null, Collections.emptyMap(), dataSpec())));
        assertFalse(ErrorFixerController.isServerError(new IOException("Response code: 503")));
        assertFalse(ErrorFixerController.isServerError(null));
    }

    /**
     * 7QAT714C #1: 4K at 9.9 Mbps of an 18 Mbps format, the first stall's reload didn't play in 5 s. Its loads came slower than it plays
     * and none failed: the next size down at the first stall.
     */
    @Test
    public void theFirstStallOnAConnectionTooSlowLowersTheQuality() throws Exception {
        try {
            playingAt(18_006_000, 9_885);
            TestController controller = new TestController(video("0N4ujc0HJus"), QUALITIES, QUALITIES.get(0));
            controller.onPlay();

            controller.onLongBuffering();

            assertEquals(Arrays.asList("lower_quality", "restart_engine"), getActions(mLog.readAll().get(0)));
            assertLowered(getPlayerData().getTempVideoFormat());
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * APEQH09X #15: the user put 1080p60 back after a lowering to 360p, and the first stall 15 s later lowered it again; put back again, it
     * played 42 min at 14.1 Mbps. The format the user picked isn't lowered: told why, reloaded.
     */
    @Test
    public void theFirstStallOfAFormatTheUserPickedIsntLowered() throws Exception {
        try {
            playingAt(18_006_000, 9_885);
            TestController controller = new TestController(video("pgOV0UmtF6w"), QUALITIES, QUALITIES.get(0));
            controller.onPlay();
            controller.onVideoFormatPicked();

            controller.onLongBuffering();

            assertEquals(Arrays.asList("too_slow_for_pick", "reload_video"), getActions(mLog.readAll().get(0)));
            assertEquals(null, getPlayerData().getTempVideoFormat());
            assertEquals(1, ShadowToast.shownToastCount());
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * 0PH4WF62 #4, #6, #8: each a few seconds after the user's pick of AV1 1080p60 at 2x, the frame-drop fix lowered the pick, three times.
     * Over a pick once a video, told why; the user's pick after it stays.
     */
    @Test
    public void aFrameDropFixGoesOverTheUsersPickOnce() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1920,1080,30,vp9", false),
                ExoFormatItem.fromVideoSpec("1280,720,30,vp9", false));
        FormatItem[] playing = {formats.get(0)};
        TestController controller = new TestController(video("A0pu-h9qjDc"), null, switchingPlayerStub(formats, playing, 1f));
        controller.onPlay();

        controller.onVideoFormatPicked();
        dropFramesAgain(controller);
        assertEquals(Collections.singletonList("lower_quality"), getActions(mLog.readAll().get(0)));
        assertEquals(720, playing[0].getHeight());
        assertEquals(1, ShadowToast.shownToastCount());

        playing[0] = formats.get(0);
        controller.onVideoFormatPicked();
        dropFramesAgain(controller);
        List<JSONObject> events = mLog.readAll();
        assertEquals(Collections.singletonList("drops_for_pick"), getActions(events.get(events.size() - 1)));
        assertEquals(1080, playing[0].getHeight());
        assertEquals(1, ShadowToast.shownToastCount());
    }

    /**
     * KQTV8EAX #2-#3: a one-minute crawl lowered 4K60 to 720p30 on a line proven at 50 Mbps, and it played 40 min there. The line keeping
     * up with 1.5 times the next size's bitrate, it goes back up a size at a time, in the player that plays, to the format it was lowered
     * from, and the lowering's limit goes with it.
     */
    @Test
    public void aLoweringForTheLinesSpeedGoesBackUpAsTheLineKeepsUp() throws Exception {
        FormatItem[] playing = {BITRATES.get(0)};
        TestController controller = new TestController(video("0N4ujc0HJus"), null, playingPlayerStub(BITRATES, playing));

        try {
            playingAt(18_000_000, 2_500);
            controller.onPlay();
            PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_STALLS);
            controller.onHealthFailure(PlaybackHealth.KIND_STALLS, failure);
            failure.record();
            assertEquals(720, playing[0].getHeight());
            assertEquals(720, getPlayerData().getTempVideoFormat().getHeight());

            // Too soon after the lowering, however fast the line
            loadsLatelyAt(18_000_000, 20_000);
            controller.checkRaise();
            assertEquals(720, playing[0].getHeight());

            // Its loads go on as it plays: the throughput is of the last ones
            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(3));
            loadsLatelyAt(18_000_000, 20_000);
            controller.checkRaise();
            assertEquals(1080, playing[0].getHeight());
            assertEquals(1080, getPlayerData().getTempVideoFormat().getHeight());

            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(3));
            loadsLatelyAt(18_000_000, 20_000);
            controller.checkRaise();
            assertEquals(1440, playing[0].getHeight());

            // 4K needs 27 Mbps of a line at 20
            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(3));
            loadsLatelyAt(18_000_000, 20_000);
            controller.checkRaise();
            assertEquals(1440, playing[0].getHeight());

            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(1));
            loadsLatelyAt(18_000_000, 30_000);
            controller.checkRaise();
            assertEquals(2160, playing[0].getHeight());
            assertNull(getPlayerData().getTempVideoFormat());
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * An SDR video stays in SDR as it's lowered and goes back up: the HDR formats have the same codec name and more bits, so they come
     * first. One in HDR stays in HDR.
     */
    @Test
    public void aVideoKeepsItsDynamicRangeAsItsLoweredAndRaised() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                videoFormat("vp9.2", "video/x-vnd.on2.vp9", 20_000_000, 3840, 2160), BITRATES.get(0),
                videoFormat("vp9.2", "video/x-vnd.on2.vp9", 9_500_000, 2560, 1440), BITRATES.get(1),
                videoFormat("vp9.2", "video/x-vnd.on2.vp9", 4_500_000, 1920, 1080), BITRATES.get(2),
                videoFormat("vp9.2", "video/x-vnd.on2.vp9", 2_200_000, 1280, 720), BITRATES.get(3));

        for (int range = 0; range < 2; range++) {
            FormatItem[] playing = {formats.get(range)};
            TestController controller = new TestController(video(range == 0 ? "0N4ujc0HJus" : "jNQXAC9IVRw"), null,
                    playingPlayerStub(formats, playing));

            try {
                playingAt(18_000_000, 2_500);
                controller.onPlay();
                stallAgain(controller);
                assertEquals(formats.get(6 + range), playing[0]);

                for (int step = 2; step >= 0; step--) {
                    org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(3));
                    loadsLatelyAt(18_000_000, 40_000);
                    controller.checkRaise();
                    assertEquals(formats.get(step * 2 + range), playing[0]);
                }
            } finally {
                getPlayerData().setTempVideoFormat(null);
                FormatAttempts.end(RuntimeEnvironment.getApplication());
            }
        }
    }

    /**
     * The last step is to the very format it was lowered from, not the first one of its size and codec
     */
    @Test
    public void aLoweredVideoIsRaisedToTheFormatItWasLoweredFrom() throws Exception {
        FormatItem best = videoFormat("vp09.00.51.08", "video/x-vnd.on2.vp9", 18_000_000, 3840, 2160, 60);
        List<FormatItem> formats = Arrays.asList(videoFormat("vp09.00.51.08", "video/x-vnd.on2.vp9", 12_000_000, 3840, 2160, 30), best,
                BITRATES.get(3));
        FormatItem[] playing = {best};
        TestController controller = new TestController(video("0N4ujc0HJus"), null, playingPlayerStub(formats, playing));

        try {
            playingAt(18_000_000, 2_500);
            controller.onPlay();
            stallAgain(controller);
            assertEquals(720, playing[0].getHeight());

            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(3));
            loadsLatelyAt(18_000_000, 40_000);
            controller.checkRaise();
            assertEquals(best, playing[0]);
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * Not to a size upscaled by YouTube's servers, unless the video was lowered from an upscaled one
     */
    @Test
    public void aLoweredVideoIsntRaisedToAnUpscaledSize() throws Exception {
        FormatItem upscaled1440 = upscaledFormat(8_900_000, 2560, 1440);
        List<FormatItem> formats = Arrays.asList(BITRATES.get(0), upscaled1440, BITRATES.get(3), BITRATES.get(4));
        FormatItem[] playing = {BITRATES.get(0)};
        TestController controller = new TestController(video("0N4ujc0HJus"), null, playingPlayerStub(formats, playing));

        try {
            playingAt(18_000_000, 2_500);
            controller.onPlay();
            stallAgain(controller);
            assertEquals(720, playing[0].getHeight());

            // Enough for the upscaled 1440p, not for the real 4K
            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(3));
            loadsLatelyAt(18_000_000, 20_000);
            controller.checkRaise();
            assertEquals(720, playing[0].getHeight());

            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(1));
            loadsLatelyAt(18_000_000, 30_000);
            controller.checkRaise();
            assertEquals(2160, playing[0].getHeight());
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    @Test
    public void aVideoLoweredFromAnUpscaledSizeIsRaisedToIt() throws Exception {
        FormatItem upscaled1080 = upscaledFormat(4_000_000, 1920, 1080);
        FormatItem[] playing = {upscaled1080};
        TestController controller = new TestController(video("0N4ujc0HJus"), null,
                playingPlayerStub(Arrays.asList(upscaled1080, BITRATES.get(3), BITRATES.get(4)), playing));

        try {
            playingAt(4_000_000, 2_500);
            controller.onPlay();
            stallAgain(controller);
            assertEquals(720, playing[0].getHeight());

            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(3));
            loadsLatelyAt(2_000_000, 20_000);
            controller.checkRaise();
            assertEquals(upscaled1080, playing[0]);
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    private static FormatItem upscaledFormat(int bitrate, int width, int height) {
        MediaTrack track = MediaTrack.forRendererIndex(TrackSelectorManager.RENDERER_INDEX_VIDEO);
        track.format = Format.createVideoSampleFormat(null, "video/x-vnd.on2.vp9", "vp09.00.41.08", bitrate, Format.NO_VALUE, width,
                height, 25, null, null, true);

        return ExoFormatItem.from(track);
    }

    /**
     * Lowered again soon after a raise: the line doesn't keep up after all, and the video stays lowered
     */
    @Test
    public void aLoweringSoonAfterARaiseEndsTheRaises() throws Exception {
        FormatItem[] playing = {BITRATES.get(0)};
        TestController controller = new TestController(video("0N4ujc0HJus"), null, playingPlayerStub(BITRATES, playing));

        try {
            playingAt(18_000_000, 2_500);
            controller.onPlay();
            stallAgain(controller);
            assertEquals(720, playing[0].getHeight());

            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(3));
            loadsLatelyAt(18_000_000, 7_000);
            controller.checkRaise();
            assertEquals(1080, playing[0].getHeight());

            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(1));
            loadsLatelyAt(4_000_000, 1_500);
            stallAgain(controller);
            assertEquals(720, playing[0].getHeight());

            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(3));
            loadsLatelyAt(18_000_000, 30_000);
            controller.checkRaise();
            assertEquals(720, playing[0].getHeight());
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * 7GQ6ESED #2: a 19.5 s stall of TLS handshakes that timed out, told 35 ms after it was over, read as a slow line (the time with
     * nothing that came), and 1080p was lowered to 720p. A stall whose loads failed on their connection lately isn't lowered.
     */
    @Test
    public void aStallOfLoadsThatFailedOnTheirConnectionIsntLowered() throws Exception {
        FormatItem[] playing = {BITRATES.get(0)};
        int height = playing[0].getHeight();
        TestController controller = new TestController(video("0N4ujc0HJus"), null, playingPlayerStub(BITRATES, playing));

        try {
            playingAt(18_000_000, 2_500);
            controller.onPlay();
            long now = SystemClock.elapsedRealtime();
            LoadErrors.onLoadError(now - 12_000, now, C.DATA_TYPE_MEDIA, C.TRACK_TYPE_VIDEO, new SocketTimeoutException("timeout"));
            PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_STALLS);
            controller.onHealthFailure(PlaybackHealth.KIND_STALLS, failure);

            assertEquals(height, playing[0].getHeight());
            assertEquals(Boolean.TRUE, failure.getDetail("loadConnectionError"));
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * Its loads lately at the throughput, none of the loads before (they count for 30 s: of the wall clock, not the shadowed one)
     */
    private static void loadsLatelyAt(int bitrate, long throughputKbps) {
        FormatAttempts.end(RuntimeEnvironment.getApplication());
        playingAt(bitrate, throughputKbps);
    }

    private static void stallAgain(TestController controller) {
        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_STALLS);
        controller.onHealthFailure(PlaybackHealth.KIND_STALLS, failure);
        failure.record();
    }

    /**
     * It plays, with the formats: the one playing is the one set last (see setFormat)
     */
    private static PlaybackView playingPlayerStub(List<FormatItem> videoFormats, FormatItem[] playing) {
        PlaybackView stub = playerStub(videoFormats, null);

        return (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(), new Class<?>[]{PlaybackView.class},
                (proxy, method, args) -> {
                    if ("getSpeed".equals(method.getName())) {
                        return 1f;
                    } else if ("isPlaying".equals(method.getName())) {
                        return true;
                    } else if ("getVideoFormat".equals(method.getName())) {
                        return playing[0];
                    } else if ("setFormat".equals(method.getName())) {
                        playing[0] = (FormatItem) args[0];
                        return null;
                    }

                    return method.invoke(stub, args);
                });
    }

    /**
     * Frame drops reported again after a report with no fix (see PlaybackHealth#onDropsUnfixed)
     */
    private static void dropFramesAgain(TestController controller) {
        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_FRAME_DROPS)
                .detail("dropsAgain", true);
        controller.onHealthFailure(PlaybackHealth.KIND_FRAME_DROPS, failure);
        failure.record();
    }

    /**
     * Its loads came faster than it plays: the connection stopped answering, reloaded as before
     */
    @Test
    public void theFirstStallOnAConnectionFastEnoughReloads() throws Exception {
        try {
            playingAt(18_006_000, 30_000);
            TestController controller = new TestController(video("0N4ujc0HJus"), QUALITIES, QUALITIES.get(0));
            controller.onPlay();

            controller.onLongBuffering();

            assertEquals(Arrays.asList("reload_video"), getActions(mLog.readAll().get(0)));
            assertEquals(null, getPlayerData().getTempVideoFormat());
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * KQTV8EAX #2: 3m32s into a 4K60 at 48 Mbps, its video responses crawled at 5.5 and 1.85 Mbps after responses at 49-52 Mbps, and the
     * buffer ran out: 6.1 s of stall, then 20 s more at 720p. Reloaded on new requests as the stall begins, recorded as a stall then.
     */
    @Test
    public void aStallAfterACrawlOnAFastLineReloadsAsItBegins() throws Exception {
        try {
            crawlingOnAFastLine(52_220);
            TestController controller = new TestController(video("0N4ujc0HJus"), QUALITIES, QUALITIES.get(0));
            controller.onPlay();

            controller.onBuffering();

            JSONObject event = mLog.readAll().get(0);
            assertEquals(PlayerFailure.KIND_STALL, event.getString("kind"));
            assertEquals(Arrays.asList("crawl_reload", "reload_video"), getActions(event));
            assertTrue(event.getJSONObject("details").getBoolean("atStallStart"));
            assertEquals(Collections.singletonList(0), controller.mReloads);

            // Its next stall within 10 minutes is left to the stall's fixes: the line slowed, not a connection
            controller.onPlay();
            FormatAttempts.onPlaying(true);
            controller.onBuffering();
            assertEquals(1, mLog.readAll().size());
            assertEquals(Collections.singletonList(0), controller.mReloads);
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * As above on a line that needed a lowering lately: lowered, but the Auto preset, which starts each video at its best, is reloaded
     */
    @Test
    public void aStallAfterACrawlOnALineLoweredForLatelyIsLoweredButNotUnderAuto() throws Exception {
        FormatItem saved = getPlayerData().getFormat(FormatItem.TYPE_VIDEO);
        Context context = RuntimeEnvironment.getApplication();

        try {
            LineCaps.remember(context, "1280,720,30,vp9", 1, DeviceCapabilities.getNetworkTransport(context));

            for (boolean isAuto : new boolean[] {false, true}) {
                getPlayerData().setFormat(isAuto ? FormatItem.VIDEO_AUTO_QUALITY : ExoFormatItem.fromVideoSpec("3840,2160,60,vp9", false));
                getPlayerData().setTempVideoFormat(null);
                crawlingOnAFastLine(52_220);
                TestController controller = new TestController(video(isAuto ? "jNQXAC9IVRw" : "0N4ujc0HJus"), BITRATES, BITRATES.get(0));
                controller.onPlay();

                controller.onBuffering();

                List<JSONObject> events = mLog.readAll();
                assertEquals(Arrays.asList(isAuto ? "crawl_reload" : "lower_quality", isAuto ? "reload_video" : "restart_engine"),
                        getActions(events.get(events.size() - 1)));
                assertEquals(isAuto, getPlayerData().getTempVideoFormat() == null);
                FormatAttempts.end(context);
            }
        } finally {
            getPlayerData().setFormat(saved);
            getPlayerData().setTempVideoFormat(null);
            FormatAttempts.end(context);
        }
    }

    /**
     * Stalls told once the video was loaded to its end cap the next videos, but not under the Auto preset, which starts each at its best
     */
    @Test
    public void stallsToldAtTheVideosEndCapTheNextVideosButNotUnderAuto() throws Exception {
        FormatItem saved = getPlayerData().getFormat(FormatItem.TYPE_VIDEO);
        Context context = RuntimeEnvironment.getApplication();
        String network = DeviceCapabilities.getNetworkTransport(context);

        try {
            for (boolean isAuto : new boolean[] {false, true}) {
                LineCaps.forget(context);
                getPlayerData().setFormat(isAuto ? FormatItem.VIDEO_AUTO_QUALITY : ExoFormatItem.fromVideoSpec("3840,2160,60,vp9", false));
                getPlayerData().setTempVideoFormat(null);
                playingAt(18_000_000, 20_000);
                Map<String, Object> answers = atMs(140_000, 150_000);
                answers.put("getBufferedPositionMs", 150_000L);
                answers.put("getVideoFormats", BITRATES);
                answers.put("getVideoFormat", BITRATES.get(0));
                TestController controller = new TestController(video("0N4ujc0HJus"), null, playerStub(answers));
                controller.onPlay();
                PlayerFailure failure = PlayerFailure.create(context, PlaybackHealth.KIND_STALLS);

                controller.onHealthFailure(PlaybackHealth.KIND_STALLS, failure);

                assertEquals(isAuto, LineCaps.get(context, network) == null);
                assertNull(getPlayerData().getTempVideoFormat());
                FormatAttempts.end(context);
            }
        } finally {
            LineCaps.forget(context);
            getPlayerData().setFormat(saved);
            getPlayerData().setTempVideoFormat(null);
            FormatAttempts.end(context);
        }
    }

    /**
     * A crawl on a line that never came half again as fast as the format plays: the line may be too slow for it, left to the stall's fixes
     */
    @Test
    public void aStallAfterACrawlOnALineNotProvenFastIsLeftToTheStallsFixes() throws Exception {
        try {
            crawlingOnAFastLine(30_000);
            TestController controller = new TestController(video("0N4ujc0HJus"), QUALITIES, QUALITIES.get(0));
            controller.onPlay();

            controller.onBuffering();

            assertTrue(mLog.readAll().isEmpty());
            assertTrue(controller.mReloads.isEmpty());
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * A seek's buffering after a crawl isn't a stall: nothing to reload for
     */
    @Test
    public void aSeeksBufferingAfterACrawlIsntReloaded() throws Exception {
        try {
            crawlingOnAFastLine(52_220);
            TestController controller = new TestController(video("0N4ujc0HJus"), QUALITIES, QUALITIES.get(0));
            controller.onPlay();
            FormatAttempts.onSeek();

            controller.onBuffering();

            assertTrue(mLog.readAll().isEmpty());
            assertTrue(controller.mReloads.isEmpty());
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * KQTV8EAX #2's stalls report, 3m32s in, lowered the 4K60 to 720p30, whose load crawled at 185 kbps: a crawl on a line that proved
     * fast is reloaded for, whatever was played, not only after 10 minutes
     */
    @Test
    public void stallsAfterACrawlOnAFastLineReloadAfterAShortPlay() throws Exception {
        try {
            crawlingOnAFastLine(52_220);
            TestController controller = new TestController(video("0N4ujc0HJus"), QUALITIES, QUALITIES.get(0));
            controller.onPlay();
            FormatAttempts.onPlaying(true);
            PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_STALLS);

            controller.onHealthFailure(PlaybackHealth.KIND_STALLS, failure);
            failure.record();

            assertEquals(Arrays.asList("crawl_reload", "reload_video"), getActions(mLog.readAll().get(0)));
            assertEquals(null, getPlayerData().getTempVideoFormat());
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * QPQQ7BYA #1: a live stream played 3.4 h behind its head, its loads slower than the stream, 8 stalls in 36 min with no fix. Its
     * segments are there already: lowered, as a video's.
     */
    @Test
    public void stallsOfALiveStreamPlayedBehindItsHeadOnAConnectionTooSlowLowerTheQuality() throws Exception {
        try {
            playingAt(18_006_000, 9_885);
            Video live = video("S6-gFx_WsiQ");
            live.isLive = true;
            TestController controller = new TestController(live, null, livePlayerStub(172_800_000, 12_350_000));
            controller.onPlay();
            PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_STALLS);

            controller.onHealthFailure(PlaybackHealth.KIND_STALLS, failure);
            failure.record();

            assertEquals(Collections.singletonList("lower_quality"), getActions(mLog.readAll().get(0)));
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * 61AE6ETQ #1: at its head, a live stream's loads come as fast as it's made: no fix, as before
     */
    @Test
    public void stallsOfALiveStreamAtItsHeadAreLeftAsBefore() throws Exception {
        try {
            playingAt(18_006_000, 9_885);
            Video live = video("cFLWs0Sn-Lc");
            live.isLive = true;
            TestController controller = new TestController(live, null, livePlayerStub(172_800_000, 172_795_000));
            controller.onPlay();
            PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_STALLS);

            controller.onHealthFailure(PlaybackHealth.KIND_STALLS, failure);
            failure.record();

            assertEquals(Collections.emptyList(), getActions(mLog.readAll().get(0)));
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * 6J5HH7NN #1: a live stream played 15 s behind its end, its video loaded 8.4 s behind the playhead at 609 kbps of a 2.9 Mbps
     * stream, 35.9 s of stalls in 41 s with no fix. What the playhead waits for was made already: lowered, as a video's.
     */
    @Test
    public void stallsOfALiveStreamLoadedBehindItsPlayheadOnAConnectionTooSlowLowerTheQuality() throws Exception {
        try {
            playingAt(2_896_000, 609);
            videoLoadedTo(919_233, 609);
            Video live = video("liveNearEnd1");
            live.isLive = true;
            TestController controller = new TestController(live, null, livePlayerStub(942_617, 927_617));
            controller.onPlay();
            PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_STALLS);

            controller.onHealthFailure(PlaybackHealth.KIND_STALLS, failure);
            failure.record();

            JSONObject event = mLog.readAll().get(0);
            assertEquals(Collections.singletonList("lower_quality"), getActions(event));
            assertEquals(-8_384, event.getJSONObject("details").getLong("videoLoadedAheadMs"));
            // How far behind its end it played, and its video was loaded to
            assertEquals(15_000, event.getJSONObject("details").getLong("liveEndBehindMs"));
            assertEquals(23_384, event.getJSONObject("details").getLong("liveLoadBehindMs"));
            assertEquals(1440, getPlayerData().getTempVideoFormat().getHeight());
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * The same, its server telling that the video's next segment isn't there yet: a lower quality has none either. Waited for. The sound's
     * wait doesn't tell of the video.
     */
    @Test
    public void aLiveStreamThatIsLateIsntLowered() throws Exception {
        for (boolean isLate : new boolean[] {false, true}) {
            for (boolean isLongStall : new boolean[] {false, true}) {
                try {
                    LiveHeadWaits.resetForTesting();
                    playingAt(2_896_000, 609);
                    videoLoadedTo(919_233, 609);
                    Video live = video("liveLate" + isLate + isLongStall);
                    live.isLive = true;
                    TestController controller = new TestController(live, null, livePlayerStub(942_617, 927_617));
                    controller.onPlay();
                    LiveHeadWaits.onWait(isLate ? C.TRACK_TYPE_VIDEO : C.TRACK_TYPE_AUDIO, 2_000);
                    PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_STALLS);

                    if (isLongStall) {
                        controller.onBuffering();
                        controller.onLongBuffering();
                        controller.onPlay(); // a stand at the head is recorded once it's over
                    } else {
                        controller.onHealthFailure(PlaybackHealth.KIND_STALLS, failure);
                        failure.record();
                    }

                    List<JSONObject> events = mLog.readAll();
                    List<String> actions = getActions(events.get(events.size() - 1));
                    assertEquals(isLate + " " + isLongStall + " " + actions, !isLate, actions.contains("lower_quality"));
                    assertEquals(isLate + " " + isLongStall + " " + actions, isLate && isLongStall, actions.contains("live_head_wait"));
                } finally {
                    FormatAttempts.end(RuntimeEnvironment.getApplication());
                }
            }
        }
    }

    /**
     * PTVE2AZS #1: a live stream played 4 s behind its end, 1.7 s of video loaded past the playhead, its loads at 550 kbps of 2 Mbps
     * as the stream made them: it waited for the stream, nothing lower comes sooner. No fix, as before.
     */
    @Test
    public void stallsOfALiveStreamLoadedPastItsPlayheadAreLeftAsBefore() throws Exception {
        try {
            playingAt(2_056_000, 550);
            videoLoadedTo(4_279_698, 550);
            Video live = video("liveAtHead01");
            live.isLive = true;
            TestController controller = new TestController(live, null, livePlayerStub(4_282_015, 4_278_015));
            controller.onPlay();
            PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_STALLS);

            controller.onHealthFailure(PlaybackHealth.KIND_STALLS, failure);
            failure.record();

            assertEquals(Collections.emptyList(), getActions(mLog.readAll().get(0)));
            assertEquals(null, getPlayerData().getTempVideoFormat());
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * Loaded no further than the playhead, its server telling of a wait for the head: the stream's pace, not the line's. No fix.
     */
    @Test
    public void stallsOfALiveStreamWaitingForItsHeadAreLeftAsBefore() throws Exception {
        try {
            playingAt(2_896_000, 609);
            videoLoadedTo(919_233, 609);
            LiveHeadWaits.onWait(C.TRACK_TYPE_VIDEO, 1_250);
            Video live = video("liveNearEnd1");
            live.isLive = true;
            TestController controller = new TestController(live, null, livePlayerStub(942_617, 927_617));
            controller.onPlay();
            PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_STALLS);

            controller.onHealthFailure(PlaybackHealth.KIND_STALLS, failure);
            failure.record();

            assertEquals(Collections.emptyList(), getActions(mLog.readAll().get(0)));
            assertEquals(null, getPlayerData().getTempVideoFormat());
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * The user picked the format in the player for the stream: lowered all the same, unlike a video's (a live stream can't wait for
     * its loads)
     */
    @Test
    public void stallsOfALiveStreamTooSlowForTheUsersPickLowerTheQuality() throws Exception {
        try {
            playingAt(2_896_000, 609);
            videoLoadedTo(919_233, 609);
            Video live = video("liveNearEnd1");
            live.isLive = true;
            TestController controller = new TestController(live, null, livePlayerStub(942_617, 927_617));
            controller.onPlay();
            controller.onVideoFormatPicked();
            PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_STALLS);

            controller.onHealthFailure(PlaybackHealth.KIND_STALLS, failure);
            failure.record();

            assertEquals(Collections.singletonList("lower_quality"), getActions(mLog.readAll().get(0)));
            assertEquals(1440, getPlayerData().getTempVideoFormat().getHeight());
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * At the user's minimum resolution, only smaller sizes offered below it: nothing to lower to, told why it stalls and where the
     * minimum is set, as a start too slow for the minimum is
     */
    @Test
    public void stallsOfALiveStreamTooSlowForTheMinimumAreTold() throws Exception {
        try {
            playingAt(2_000_000, 500);
            videoLoadedTo(919_233, 500);
            Video live = video("liveNearEnd1");
            live.isLive = true;
            TestController controller = new TestController(live, null, livePlayerStub(BITRATES, BITRATES.get(3), 942_617, 927_617));
            controller.onPlay();
            PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_STALLS);

            controller.onHealthFailure(PlaybackHealth.KIND_STALLS, failure);
            failure.record();

            assertEquals(Collections.singletonList("too_slow_for_minimum"), getActions(mLog.readAll().get(0)));
            assertEquals(null, getPlayerData().getTempVideoFormat());
            assertEquals(RuntimeEnvironment.getApplication().getString(R.string.msg_too_slow_for_minimum, "0.5 Mbps", "720p"),
                    ShadowToast.getTextOfLatestToast());
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * Z16EV9TS #2, #3: a live stream's segment openings timed out in TLS, 8 s each, its stalls were reloaded into the same handshakes,
     * and 46 s and 24 s of spinner said nothing. A live start whose loads fail on their connection waits for the network, each wait
     * longer, and the user is told which server, `<why> (<host>)`, once a stream, as a video's start is.
     */
    @Test
    public void aLiveStartWhoseServerCantBeReachedWaitsForTheNetworkAndTellsWhich() throws Exception {
        Video live = video("fuNriNPLr9o");
        live.isLive = true;
        TestController controller = new TestController(live);
        long now = SystemClock.elapsedRealtime();
        LoadErrors.onLoadError(now - 8_000, now, C.DATA_TYPE_MEDIA, C.TRACK_TYPE_VIDEO,
                new HttpDataSourceException(new javax.net.ssl.SSLHandshakeException("Read timed out"), dataSpec(),
                        HttpDataSourceException.TYPE_OPEN));

        controller.onLongBuffering();
        controller.onLongBuffering();

        List<JSONObject> events = mLog.readAll();
        assertEquals(Arrays.asList("network_wait", "reload_video"), getActions(events.get(0)));
        assertEquals("network_wait", getActions(events.get(1)).get(0));
        assertEquals("TLS failed (" + HOST + ")", events.get(0).getJSONObject("details").getString("serverUnreachable"));
        assertTrue(events.get(0).getJSONObject("details").getBoolean("loadConnectionError"));
        assertEquals(1, ShadowToast.shownToastCount());
        assertTrue(ShadowToast.getTextOfLatestToast().contains("TLS failed (" + HOST + ")"));
        // Each wait longer than the last
        assertEquals(2, controller.mReloads.size());
        assertTrue(controller.mReloads.get(1) > controller.mReloads.get(0));
        assertEquals(0, controller.mSwitches);
    }

    /**
     * A live stream that played and stalls is reloaded as before, whatever its loads' errors: the wait is a start's
     */
    @Test
    public void aLiveStreamThatPlayedAndStallsOnItsConnectionIsReloadedAsBefore() throws Exception {
        Video live = video("fuNriNPLr9o");
        live.isLive = true;
        TestController controller = new TestController(live);
        controller.onPlay();
        long now = SystemClock.elapsedRealtime();
        LoadErrors.onLoadError(now - 8_000, now, C.DATA_TYPE_MEDIA, C.TRACK_TYPE_VIDEO,
                new HttpDataSourceException(new javax.net.ssl.SSLHandshakeException("Read timed out"), dataSpec(),
                        HttpDataSourceException.TYPE_OPEN));

        controller.onLongBuffering();

        assertEquals(Collections.singletonList("reload_video"), getActions(mLog.readAll().get(0)));
        assertEquals(0, ShadowToast.shownToastCount());
    }

    /**
     * A live start whose loads haven't failed on their connection, none of them stuck in one: reloaded as before
     */
    @Test
    public void aLiveStartThatStallsWithItsConnectionsWorkingIsReloadedAsBefore() throws Exception {
        Video live = video("fuNriNPLr9o");
        live.isLive = true;
        TestController controller = new TestController(live);

        controller.onLongBuffering();

        assertEquals(Collections.singletonList("reload_video"), getActions(mLog.readAll().get(0)));
        assertEquals(0, ShadowToast.shownToastCount());
    }

    /**
     * Z16EV9TS #2, #3: a live start's TLS handshakes hung 8 s each. A connection still connecting 8 s on is acted on from 10 s, as a
     * video's start is: the network's wait, the server told.
     */
    @Test
    public void aLiveStartWhoseConnectHangsWaitsForTheNetworkFrom10Seconds() throws Exception {
        Video live = video("fuNriNPLr9o");
        live.isLive = true;
        TestController controller = new TestController(live);
        controller.onBuffering();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3));
        connectHangs();

        // At 10 s it has connected for 7 s; at 12 s, for 9 s
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(8_999));
        assertEquals(0, mLog.readAll().size());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1));

        List<JSONObject> events = mLog.readAll();
        assertEquals(1, events.size());
        assertEquals(Arrays.asList("network_wait", "reload_video"), getActions(events.get(0)));
        assertEquals("connect 9000 ms", events.get(0).getJSONObject("details").getString("stuckConnection"));
        assertEquals(12_000, events.get(0).getJSONObject("details").getLong("hungStartMs"));
        assertEquals("timed out (" + HOST + ")", events.get(0).getJSONObject("details").getString("serverUnreachable"));
        assertTrue(ShadowToast.getTextOfLatestToast().contains("timed out (" + HOST + ")"));
    }

    /**
     * A live start with one track's first segment loaded and the other's not isn't acted on before its 20 s: at its head, a track's
     * request is held by its server till the segment exists
     */
    @Test
    public void aLiveStartWithOneTrackLoadedIsntActedOnBeforeItsFullTime() throws Exception {
        Video live = video("fuNriNPLr9o");
        live.isLive = true;
        TestController controller = new TestController(live);
        loadAudioOnly();
        controller.onBuffering();

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(19_999));
        assertEquals(0, mLog.readAll().size());
    }

    /**
     * XZ10DNFN #1, PTVE2AZS #1: a live stall's record didn't say how far behind the stream's end it was, nor what the response in
     * flight had brought. A long stall's says both, with the video track's buffer as last sampled; a video's says neither.
     */
    @Test
    public void aLiveStallTellsHowFarBehindItsEndItIsAndWhatItsLoadsInFlightBrought() throws Exception {
        try {
            playingAt(2_056_000, 563);
            videoLoadedTo(9_182_376, 563);
            // 5.0 s of video buffered past the position, the last finished load ending 90 ms behind it: all of it still in flight
            VideoBuffer.onSample(SystemClock.elapsedRealtime(), 5_032, false);
            Video live = video("liveNearEnd1");
            live.isLive = true;
            TestController controller = new TestController(live, null, livePlayerStub(9_198_566, 9_182_466));
            controller.onPlay();

            controller.onLongBuffering();

            JSONObject details = mLog.readAll().get(0).getJSONObject("details");
            assertEquals(16_100, details.getLong("liveEndBehindMs"));
            assertEquals(16_190, details.getLong("liveLoadBehindMs"));
            assertEquals(5_032, details.getLong("inFlightVideoMs"));

            mLog = PlayerFailureLog.useForTesting(mFolder.newFolder());
            TestController ofVideo = new TestController(video("0N4ujc0HJus"), QUALITIES, QUALITIES.get(0));
            ofVideo.onPlay();

            ofVideo.onLongBuffering();

            details = mLog.readAll().get(0).getJSONObject("details");
            assertFalse(details.has("liveEndBehindMs"));
            assertFalse(details.has("liveLoadBehindMs"));
            assertFalse(details.has("inFlightVideoMs"));
        } finally {
            VideoBuffer.reset();
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * The video's last segment loaded ends there, 2 s of it, loaded at the speed given (see #playingAt)
     */
    private static void videoLoadedTo(long endMs, long throughputKbps) {
        FormatAttempts.onLoad(throughputKbps * 1_000 / 8, 1_000, true, false, endMs - 2_000, endMs);
    }

    /**
     * Of a live stream: its window's end and where it plays, with QUALITIES
     */
    private static PlaybackView livePlayerStub(long durationMs, long positionMs) {
        return livePlayerStub(QUALITIES, QUALITIES.get(0), durationMs, positionMs);
    }

    /**
     * Of a live stream: its window's end and where it plays, with the formats given
     */
    private static PlaybackView livePlayerStub(List<FormatItem> videoFormats, FormatItem videoFormat, long durationMs, long positionMs) {
        PlaybackView stub = playerStub(videoFormats, videoFormat, positionMs);

        return (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(), new Class<?>[]{PlaybackView.class},
                (proxy, method, args) -> "getDurationMs".equals(method.getName()) ? durationMs : method.invoke(stub, args));
    }

    /**
     * N52TDY3Z #4: at ~1.6x the video plays that much faster than its bitrate: loads faster than the bitrate, slower than it plays.
     * Lowered, not reloaded.
     */
    @Test
    public void theFirstStallAtAFasterSpeedOnAConnectionTooSlowForItLowersTheQuality() throws Exception {
        try {
            playingAt(18_006_000, 24_000);
            PlaybackSpeed.onChanged(1.6f);
            TestController controller = new TestController(video("0N4ujc0HJus"), QUALITIES, QUALITIES.get(0));
            controller.onPlay();

            controller.onLongBuffering();

            assertEquals(Arrays.asList("lower_quality", "restart_engine"), getActions(mLog.readAll().get(0)));
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * Too slow, and a load failed on its connection: the connection's, not the format's
     */
    @Test
    public void theFirstStallTooSlowWithAConnectionErrorDoesntLowerTheQuality() throws Exception {
        try {
            playingAt(18_006_000, 9_885);
            TestController controller = new TestController(video("0N4ujc0HJus"), QUALITIES, QUALITIES.get(0));
            controller.onPlay();
            long nowMs = SystemClock.elapsedRealtime();
            LoadErrors.onLoadError(nowMs - 1_000, nowMs, C.DATA_TYPE_MEDIA, C.TRACK_TYPE_VIDEO,
                    new HttpDataSourceException(new SocketTimeoutException("timeout"), dataSpec(), HttpDataSourceException.TYPE_READ));

            controller.onLongBuffering();

            assertEquals(null, getPlayerData().getTempVideoFormat());
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * 7QAT714C #2: a private video, every client asked for a sign-in, VISIONOS too, which had played another video 10 min before. The
     * video's, not a bot check of the session: it stays, not tried every 30 s.
     */
    @Test
    public void aSignInAskedForByTheClientThatJustPlayedIsLasting() throws Exception {
        ClientAttempts.clear("bzi_LJTPFi0");
        ClientAttempts.record("bzi_LJTPFi0", ClientAttempts.Attempt.unplayable("TV", "LOGIN_REQUIRED", "This video is private"));
        ClientAttempts.record("bzi_LJTPFi0", ClientAttempts.Attempt.unplayable("VISIONOS", "LOGIN_REQUIRED", "Please sign in"));
        ClientAttempts.record("bzi_LJTPFi0", ClientAttempts.Attempt.unplayable("WEB", "LOGIN_REQUIRED", "Private video"));
        Video video = video("s26AHc0b_l4");
        TestController controller = new TestController(video, "VISIONOS");
        controller.onPlay();
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(10));
        video.videoId = "bzi_LJTPFi0";

        controller.runFormatErrorAction(new IllegalStateException("fromNullable result is null"));

        assertEquals(Arrays.asList("sign_in_stay"), getActions(mLog.readAll().get(0)));
    }

    /**
     * No video played lately (or long ago): a bot check may refuse every client, tried again as before
     */
    @Test
    public void aSignInAskedForWithNoClientPlayingLatelyIsTriedAgain() throws Exception {
        ClientAttempts.clear("bzi_LJTPFi0");
        ClientAttempts.record("bzi_LJTPFi0", ClientAttempts.Attempt.unplayable("TV", "LOGIN_REQUIRED", "This video is private"));
        ClientAttempts.record("bzi_LJTPFi0", ClientAttempts.Attempt.unplayable("VISIONOS", "LOGIN_REQUIRED", "Please sign in"));
        Video video = video("s26AHc0b_l4");
        TestController controller = new TestController(video, "VISIONOS");
        controller.onPlay();
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(16));
        video.videoId = "bzi_LJTPFi0";

        controller.runFormatErrorAction(new IllegalStateException("fromNullable result is null"));

        assertEquals(Arrays.asList("reload_video_30s"), getActions(mLog.readAll().get(0)));
    }

    /**
     * YYPVQBK7 #1, a private video: the clients that send the account said it's gone, VISIONOS and the web ones (which don't) asked for a
     * sign-in. It stays, not asked of all 11 clients every 30 s.
     */
    @Test
    public void goneForTheAccountWithASignInAskedByTheOthersIsLasting() throws Exception {
        ClientAttempts.clear("g9B88QJ6fn0");
        ClientAttempts.record("g9B88QJ6fn0", ClientAttempts.Attempt.unplayable("TV", "ERROR", "This video is private"));
        ClientAttempts.record("g9B88QJ6fn0", ClientAttempts.Attempt.unplayable("TV_SAMSUNG", "ERROR", "This video is private"));
        ClientAttempts.record("g9B88QJ6fn0", ClientAttempts.Attempt.unplayable("VISIONOS", "LOGIN_REQUIRED", "Please sign in"));
        ClientAttempts.record("g9B88QJ6fn0", ClientAttempts.Attempt.unplayable("TV_DOWNGRADED", "ERROR", "This video is private"));
        ClientAttempts.record("g9B88QJ6fn0", ClientAttempts.Attempt.unplayable("WEB", "LOGIN_REQUIRED", "Private video"));
        ClientAttempts.record("g9B88QJ6fn0", ClientAttempts.Attempt.unplayable("IOS", "LOGIN_REQUIRED", "This video is private"));
        TestController controller = new TestController(video("g9B88QJ6fn0"));

        controller.runFormatErrorAction(new IllegalStateException("fromNullable result is null"));

        assertEquals(Arrays.asList("gone_stay"), getActions(mLog.readAll().get(0)));
    }

    /**
     * A sign-in asked by a client that sends the account, or by the others with none that sends it saying it's gone (WEB_EMBED's ERROR
     * of a video that can't be embedded): may be a bot check, tried again as before
     */
    @Test
    public void aSignInAskedWithoutGoneForTheAccountIsntLasting() {
        assertEquals(null, ErrorFixerController.getLastingCause(Arrays.asList(
                ClientAttempts.Attempt.unplayable("TV", "ERROR", "This video is private"),
                ClientAttempts.Attempt.unplayable("TV_SAMSUNG", "LOGIN_REQUIRED", "Sign in to confirm you're not a bot")), null));
        assertEquals(null, ErrorFixerController.getLastingCause(Arrays.asList(
                ClientAttempts.Attempt.unplayable("WEB_EMBED", "ERROR", "Video unavailable"),
                ClientAttempts.Attempt.unplayable("WEB", "LOGIN_REQUIRED", "Sign in to confirm you're not a bot")), null));
        // Every one said it's gone: as before
        assertEquals("gone", ErrorFixerController.getLastingCause(Arrays.asList(
                ClientAttempts.Attempt.unplayable("WEB_EMBED", "ERROR", "Video unavailable"),
                ClientAttempts.Attempt.unplayable("WEB", "ERROR", "Video unavailable")), null));
    }

    @Test
    public void aSignInIsTheVideosOnlyWhenTheClientThatPlayedAskedForIt() {
        List<ClientAttempts.Attempt> attempts = Arrays.asList(
                ClientAttempts.Attempt.unplayable("TV", "LOGIN_REQUIRED", "Sign in to confirm you're not a bot"),
                ClientAttempts.Attempt.unplayable("TV_SAMSUNG", "LOGIN_REQUIRED", "Sign in to confirm you're not a bot"));

        assertEquals("sign_in", ErrorFixerController.getLastingCause(attempts, "TV"));
        assertEquals(null, ErrorFixerController.getLastingCause(attempts, "VISIONOS"));
        assertEquals(null, ErrorFixerController.getLastingCause(attempts, null));
        // Another answer than a sign-in: not one
        assertEquals(null, ErrorFixerController.getLastingCause(Arrays.asList(attempts.get(0),
                ClientAttempts.Attempt.unplayable("WEB", "UNPLAYABLE", "Video unavailable")), "TV"));
    }

    /**
     * Y36K953Z after 27XPFNZC, a run apart: the drops of a run before count, the second video's drops try another codec at once
     */
    @Test
    public void framesDroppedOnACodecInARunBeforeCount() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1920,1080,50,av01", false),
                ExoFormatItem.fromVideoSpec("1920,1080,50,vp9", false));
        droppedFramesBefore("av01", "1YKvmLD3QW4");
        TestController controller = new TestController(video("EOIkoWmVRBs"), formats, formats.get(0));
        controller.onPlay();

        dropFrames(controller);

        assertEquals(Arrays.asList("other_codec:vp9", "restart_engine"), getActions(mLog.readAll().get(0)));
    }

    /**
     * 27XPFNZC, Y36K953Z: AV1 and AVC 1080p50 both dropped frames (at 1.5x, as found later, 0HCC641V), VP9 none. With AVC first
     * (preferred over VP9), AV1's other codec is VP9: AVC has dropped them too.
     */
    @Test
    public void anotherCodecThatDroppedFramesIsPassedOver() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1920,1080,50,av01", false),
                ExoFormatItem.fromVideoSpec("1920,1080,50,avc", false),
                ExoFormatItem.fromVideoSpec("1920,1080,50,vp9", false));
        droppedFramesBefore("av01", "1YKvmLD3QW4");
        droppedFramesBefore("avc", "EOIkoWmVRBs");
        TestController controller = new TestController(video("g1T4NT2f_dA"), formats, formats.get(0));
        controller.onPlay();

        dropFrames(controller);

        assertEquals(Arrays.asList("other_codec:vp9", "restart_engine"), getActions(mLog.readAll().get(0)));
    }

    /**
     * Every other codec dropped frames too, nothing smaller nor slower offered: no fix. S1AVSRBN: the first of them went VP9 to AVC and
     * back on the same video 8-10 s apart, 13 engine restarts in 4.5 h.
     */
    @Test
    public void everyOtherCodecThatDroppedFramesIsNoFix() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1920,1080,50,av01", false),
                ExoFormatItem.fromVideoSpec("1920,1080,50,avc", false));
        droppedFramesBefore("av01", "1YKvmLD3QW4");
        droppedFramesBefore("avc", "EOIkoWmVRBs");
        TestController controller = new TestController(video("g1T4NT2f_dA"), formats, formats.get(0));
        controller.onPlay();

        dropFrames(controller);

        assertEquals(Collections.emptyList(), getActions(mLog.readAll().get(0)));
        assertEquals(0, controller.mRestarts.size());
    }

    /**
     * S1AVSRBN: at 720p, nothing smaller allowed, VP9 and AVC 720p60 both dropped; VP9 720p30, offered for those 60 fps videos, dropped 1
     * of 327 frames. That one, for the video.
     */
    @Test
    public void everyCodecDroppingAtTheSmallestSizePlaysALowerFrameRate() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1280,720,60,vp9", false),
                ExoFormatItem.fromVideoSpec("1280,720,60,avc", false),
                ExoFormatItem.fromVideoSpec("1280,720,30,avc", false),
                ExoFormatItem.fromVideoSpec("1280,720,30,vp9", false),
                ExoFormatItem.fromVideoSpec("854,480,30,vp9", false));
        FrameDropCodecs.add(RuntimeEnvironment.getApplication(), FrameDropCodecs.kindOf("vp9", 720, 60, 1), "dTYiGoTAJfI");
        FrameDropCodecs.add(RuntimeEnvironment.getApplication(), FrameDropCodecs.kindOf("avc", 720, 60, 1), "gqBxcizpFE4");
        TestController controller = new TestController(video("4AtXfPgWb9c"), formats, formats.get(0));
        controller.onPlay();

        dropFrames(controller);

        // In the player that plays: 0PH4WF62's engine restarts for it reloaded from a network whose connects hung, and never played
        assertEquals(Arrays.asList("lower_fps:30"), getActions(mLog.readAll().get(0)));
        assertEquals(0, controller.mRestarts.size());
        FormatItem limit = getPlayerData().getTempVideoFormat();
        assertEquals(720, limit.getHeight());
        assertEquals(30, Math.round(limit.getFrameRate()));
        // Of the codec playing
        assertEquals("vp9", TrackSelectorUtil.codecNameShort(limit.getTrack().format.codecs));
    }

    /**
     * NNF0PYTN #1, #4, FZC0NPQA #1: at 1.5x every 1080p50 (75 frames a second) dropped 30-40 %, and AVC 720p50 played 15 min twice with
     * 0.2 % dropped. Under 90 frames a second the size goes down first, the rate first only once the next size down at the same rate
     * dropped frames on the device at it. With no AVC of the size to thin (see FrameThinning).
     */
    @Test
    public void dropsAtOneAndAHalfTimesLowerTheSizeFirstWhereItKeptUp() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1920,1080,50,vp9", false),
                ExoFormatItem.fromVideoSpec("1280,720,50,vp9", false),
                ExoFormatItem.fromVideoSpec("1280,720,25,vp9", false),
                ExoFormatItem.fromVideoSpec("854,480,25,vp9", false));
        FormatItem[] playing = {formats.get(0)};
        TestController controller = new TestController(video("Cs5NAZ3ssVY"), null, switchingPlayerStub(formats, playing, 1.5f));
        controller.onPlay();
        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_FRAME_DROPS)
                .detail("dropsAgain", true);

        controller.onHealthFailure(PlaybackHealth.KIND_FRAME_DROPS, failure);
        failure.record();

        assertEquals(Collections.singletonList("lower_quality"), getActions(mLog.readAll().get(0)));
        assertEquals(720, playing[0].getHeight());
        assertEquals(50, Math.round(playing[0].getFrameRate()));
    }

    @Test
    public void dropsAtOneAndAHalfTimesLowerTheRateFirstWhereTheSmallerSizeDropped() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1920,1080,50,vp9", false),
                ExoFormatItem.fromVideoSpec("1280,720,50,vp9", false),
                ExoFormatItem.fromVideoSpec("1280,720,25,vp9", false),
                ExoFormatItem.fromVideoSpec("854,480,25,vp9", false));
        FrameDropCodecs.add(RuntimeEnvironment.getApplication(), FrameDropCodecs.kindOf("vp9", 720, 50, 1.5f), "b5RkeRUGjFU");
        FormatItem[] playing = {formats.get(0)};
        TestController controller = new TestController(video("Cs5NAZ3ssVY"), null, switchingPlayerStub(formats, playing, 1.5f));
        controller.onPlay();
        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_FRAME_DROPS)
                .detail("dropsAgain", true);

        controller.onHealthFailure(PlaybackHealth.KIND_FRAME_DROPS, failure);
        failure.record();

        assertEquals(Collections.singletonList("lower_fps:25"), getActions(mLog.readAll().get(0)));
        assertEquals(720, playing[0].getHeight());
        assertEquals(25, Math.round(playing[0].getFrameRate()));
    }

    /**
     * P48M563T: after 18 lowerings at 2x the user set the minimum to 1080, and the videos offer 1080p at 60 fps only. Nothing the minimum
     * allows keeps up at 2x: not lowered past it, the user told once a video what would play smoothly below it.
     */
    @Test
    public void dropsAtASpeedTheMinimumLeavesNoFixForAreTold() throws Exception {
        getPlayerData().setMinVideoHeight(1080);
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1920,1080,60,vp9", false),
                ExoFormatItem.fromVideoSpec("1280,720,60,vp9", false),
                ExoFormatItem.fromVideoSpec("1280,720,30,vp9", false));
        FormatItem[] playing = {formats.get(0)};
        TestController controller = new TestController(video("IaAnzishGOU"), null, switchingPlayerStub(formats, playing, 2f));
        controller.onPlay();

        for (int i = 0; i < 2; i++) {
            PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_FRAME_DROPS)
                    .detail("dropsAgain", true);
            controller.onHealthFailure(PlaybackHealth.KIND_FRAME_DROPS, failure);
            failure.record();
        }

        assertEquals(Collections.singletonList("drops_at_minimum"), getActions(mLog.readAll().get(0)));
        assertEquals(Collections.emptyList(), getActions(mLog.readAll().get(1)));
        assertEquals(1080, playing[0].getHeight());
        assertEquals(1, ShadowToast.shownToastCount());
        assertTrue(ShadowToast.getTextOfLatestToast().contains("720p30"));
    }

    /**
     * E2S887JN #1-#6: 4K60 at 2x is 120 frames a second, and the drops' fixes went 4K, 1440p, 1080p and 720p at 60 fps, each dropping, before
     * 720p30. The biggest format whose rate at the speed keeps within 60 fps, at once, in the player that plays.
     */
    @Test
    public void dropsAtASpeedThatMakesTheRateTooManyLowerTheFrameRateFirst() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("3840,2160,60,vp9", false),
                ExoFormatItem.fromVideoSpec("2560,1440,60,vp9", false),
                ExoFormatItem.fromVideoSpec("1920,1080,60,vp9", false),
                ExoFormatItem.fromVideoSpec("1280,720,60,vp9", false),
                ExoFormatItem.fromVideoSpec("1280,720,30,vp9", false),
                ExoFormatItem.fromVideoSpec("854,480,30,vp9", false));
        FormatItem[] playing = {formats.get(0)};
        TestController controller = new TestController(video("TIJtak4XU94"), null, switchingPlayerStub(formats, playing, 2f));
        controller.onPlay();
        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_FRAME_DROPS)
                .detail("dropsAgain", true);

        controller.onHealthFailure(PlaybackHealth.KIND_FRAME_DROPS, failure);
        failure.record();

        assertEquals(Collections.singletonList("lower_fps:30"), getActions(mLog.readAll().get(0)));
        assertEquals(720, playing[0].getHeight());
        assertEquals(30, Math.round(playing[0].getFrameRate()));
        assertEquals(30, Math.round(getPlayerData().getTempVideoFormat().getFrameRate()));
        assertEquals(0, controller.mRestarts.size());
    }

    /**
     * At 1x the frame rate isn't the speed's: the size down, as before
     */
    @Test
    public void dropsAtTheNormalSpeedLowerTheSizeFirst() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("3840,2160,60,vp9", false),
                ExoFormatItem.fromVideoSpec("2560,1440,60,vp9", false),
                ExoFormatItem.fromVideoSpec("1280,720,30,vp9", false));
        FormatItem[] playing = {formats.get(0)};
        TestController controller = new TestController(video("TIJtak4XU94"), null, switchingPlayerStub(formats, playing, 1f));
        controller.onPlay();
        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_FRAME_DROPS)
                .detail("dropsAgain", true);

        controller.onHealthFailure(PlaybackHealth.KIND_FRAME_DROPS, failure);
        failure.record();

        assertEquals(Collections.singletonList("lower_quality"), getActions(mLog.readAll().get(0)));
        assertEquals(1440, playing[0].getHeight());
    }

    /**
     * 97MSK8B6 #8: WEB's SABR refused the video 2.4 s before its end, and four clients in 15 s didn't play it. It ended.
     */
    @Test
    public void anEngineErrorSecondsBeforeTheEndOfAVideoEndsIt() throws Exception {
        TestController controller = new TestController(video("fC86OVoSVJc"), "WEB", playerStub(atMs(299_400, 301_800)));
        controller.onPlay();

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(freshSessionRefusal(75)));

        assertEquals(Arrays.asList("play_end"), getActions(mLog.readAll().get(0)));
        assertEquals(1, controller.mPlayEnds);
    }

    /**
     * A stall that far from the end isn't: the end is past what's buffered, it's reloaded
     */
    @Test
    public void aStallSecondsBeforeTheEndOfAVideoIsReloaded() throws Exception {
        TestController controller = new TestController(video("fC86OVoSVJc"), null, playerStub(atMs(299_400, 301_800)));
        controller.onPlay();

        controller.onLongBuffering();

        assertEquals(Arrays.asList("reload_video"), getActions(mLog.readAll().get(0)));
        assertEquals(0, controller.mPlayEnds);
    }

    /**
     * The video dropped frames on the codec at 1080p50, in this run or one before (see FrameDropCodecs)
     */
    private static void droppedFramesBefore(String codec, String videoId) {
        droppedFramesBefore(codec, videoId, 1);
    }

    /**
     * @param speed the playback's: the rate the drops are of is the video's times it
     */
    private static void droppedFramesBefore(String codec, String videoId, float speed) {
        FrameDropCodecs.add(RuntimeEnvironment.getApplication(), FrameDropCodecs.kindOf(TrackSelectorUtil.codecNameShort(codec), 1080, 50,
                speed), videoId);
    }

    /**
     * 0HCC641V: a Sansui's AV1 and AVC 1080p50 dropped frames at 1.5x, none at 1x (27XPFNZC). Drops at 1.5x don't count at 1x.
     */
    @Test
    public void framesDroppedAtASpeedDontCountAtAnother() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1920,1080,50,av01", false),
                ExoFormatItem.fromVideoSpec("1920,1080,50,vp9", false));
        droppedFramesBefore("av01", "1YKvmLD3QW4", 1.5f);
        TestController controller = new TestController(video("EOIkoWmVRBs"), formats, formats.get(0));
        controller.onPlay();

        dropFrames(controller);

        assertEquals(Collections.emptyList(), getActions(mLog.readAll().get(0)));
    }

    /**
     * 0HCC641V #2: the second video whose codec dropped frames at 1.5x went to VP9, which kept up at that rate
     */
    @Test
    public void framesDroppedAtTheSameSpeedCount() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1920,1080,50,av01", false),
                ExoFormatItem.fromVideoSpec("1920,1080,50,vp9", false));
        droppedFramesBefore("av01", "-LPIayq78Zw", 1.5f);
        TestController controller = new TestController(video("nnwnqpQ_Gho"), null,
                speedPlayerStub(formats, formats.get(0), 1.5f, new ArrayList<>()));
        controller.onPlay();

        dropFrames(controller);

        assertEquals(Arrays.asList("other_codec:vp9", "restart_engine"), getActions(mLog.readAll().get(0)));
    }

    /**
     * ZEWM787N #7: one 113-frame jump to a keyframe after 16 min, the second such video, went to another codec with an engine restart.
     * A single skip isn't the codec's drops: no fix, nothing counted.
     */
    @Test
    public void aSingleSkipToAKeyframeIsntTheCodecs() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1920,1080,50,avc", false),
                ExoFormatItem.fromVideoSpec("1920,1080,50,vp9", false));
        droppedFramesBefore("avc", "-LPIayq78Zw", 1.5f);
        TestController controller = new TestController(video("G1Wh_WVd058"), null,
                speedPlayerStub(formats, formats.get(0), 1.5f, new ArrayList<>()));
        controller.onPlay();
        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_FRAME_DROPS)
                .detail("oneSkip", true);

        controller.onHealthFailure(PlaybackHealth.KIND_FRAME_DROPS, failure);
        failure.record();

        assertEquals(Collections.emptyList(), getActions(mLog.readAll().get(0)));
        assertEquals(1, FrameDropCodecs.count(RuntimeEnvironment.getApplication(),
                FrameDropCodecs.kindOf(TrackSelectorUtil.codecNameShort("avc"), 1080, 50, 1.5f)));
    }

    /**
     * E2S887JN #2: VP9 4K60 at 2x, 676 of 735 frames dropped in a re-report after a report with no fix, read as one skip and let go. Drops
     * reported again went on: lowered, one skip or not.
     */
    @Test
    public void dropsReportedAgainAreLoweredEvenAsOneSkip() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("3840,2160,60,vp9", false),
                ExoFormatItem.fromVideoSpec("2560,1440,60,vp9", false));
        FormatItem[] playing = {formats.get(0)};
        TestController controller = new TestController(video("TIJtak4XU94"), null, switchingPlayerStub(formats, playing, 2f));
        controller.onPlay();
        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_FRAME_DROPS)
                .detail("oneSkip", true)
                .detail("dropsAgain", true);

        controller.onHealthFailure(PlaybackHealth.KIND_FRAME_DROPS, failure);
        failure.record();

        assertFalse(getActions(mLog.readAll().get(0)).isEmpty());
        assertEquals(1440, playing[0].getHeight());
    }

    /**
     * 0HCC641V: each 1080p50 video at 1.5x played AV1 for 13-20 s of drops. Known to drop at that rate on two videos, another codec
     * that hasn't plays from the start, for this video, and the attempt says why.
     */
    @Test
    public void aFasterSpeedPlaysACodecThatKeepsUpFromTheStart() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1920,1080,50,av01", false),
                ExoFormatItem.fromVideoSpec("1920,1080,50,vp9", false));
        droppedFramesBefore("av01", "-LPIayq78Zw", 1.5f);
        droppedFramesBefore("av01", "nnwnqpQ_Gho", 1.5f);
        List<FormatItem> selected = new ArrayList<>();
        TestController controller = new TestController(video("EOIkoWmVRBs"), null,
                speedPlayerStub(formats, formats.get(0), 1.5f, selected));
        FormatAttempts.onNewVideo(RuntimeEnvironment.getApplication(), "EOIkoWmVRBs");

        controller.onTrackChanged(formats.get(0));

        assertEquals(Collections.singletonList(formats.get(1)), selected);
        assertEquals("vp9", TrackSelectorUtil.codecNameShort(getPlayerData().getTempVideoFormat().getTrack().format.codecs));
        // Once a video: the user's pick after it stays
        controller.onTrackChanged(formats.get(0));
        controller.onSpeedChanged(1.5f);
        assertEquals(1, selected.size());
        FormatAttempts.end(RuntimeEnvironment.getApplication());
    }

    /**
     * BQJTQQ6T: at 1.6x AV1 1080p50 dropped 168 frames in 13 s, then the user picked AVC by the menu, and the failure was AVC's: AV1's
     * drops were never counted. The codec left after its drops is counted at its rate.
     */
    @Test
    public void aCodecTheUserLeavesAfterDropsAtASpeedIsCounted() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1920,1080,50,av01", false),
                ExoFormatItem.fromVideoSpec("1920,1080,50,avc", false));
        FormatItem[] playing = {formats.get(0)};
        TestController controller = new TestController(video("yVs-o0sfXp4"), null, switchingPlayerStub(formats, playing, 1.6f));
        FormatAttempts.onNewVideo(RuntimeEnvironment.getApplication(), "yVs-o0sfXp4");

        try {
            controller.onTrackChanged(formats.get(0));
            FormatAttempts.onDroppedFrames(168);
            FormatAttempts.onSelected(FormatAttempts.REASON_USER_SELECTED);
            playing[0] = formats.get(1);
            controller.onTrackChanged(formats.get(1));

            assertEquals(1, FrameDropCodecs.count(RuntimeEnvironment.getApplication(),
                    FrameDropCodecs.kindOf(TrackSelectorUtil.codecNameShort("av01"), 1080, 50, 1.6f)));
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * Left by the app (another quality, a fallback), or by the user at 1x: not counted
     */
    @Test
    public void aCodecLeftNotByTheUserIsntCounted() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1920,1080,50,av01", false),
                ExoFormatItem.fromVideoSpec("1920,1080,50,avc", false));
        FormatItem[] playing = {formats.get(0)};
        TestController controller = new TestController(video("yVs-o0sfXp4"), null, switchingPlayerStub(formats, playing, 1.6f));
        FormatAttempts.onNewVideo(RuntimeEnvironment.getApplication(), "yVs-o0sfXp4");

        try {
            controller.onTrackChanged(formats.get(0));
            FormatAttempts.onDroppedFrames(168);
            playing[0] = formats.get(1);
            controller.onTrackChanged(formats.get(1));

            assertEquals(0, FrameDropCodecs.count(RuntimeEnvironment.getApplication(),
                    FrameDropCodecs.kindOf(TrackSelectorUtil.codecNameShort("av01"), 1080, 50, 1.6f)));
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * BQJTQQ6T: at 1.6x AV1, AVC and VP9 1080p50 all dropped frames. Every codec of the size known to drop at that rate: the next size
     * down from the start, for this video, and the attempt says why.
     */
    @Test
    public void aFasterSpeedWhereEveryCodecDropsPlaysTheNextSizeDown() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1920,1080,50,av01", false),
                ExoFormatItem.fromVideoSpec("1920,1080,50,vp9", false),
                ExoFormatItem.fromVideoSpec("1280,720,50,av01", false));
        droppedFramesBefore("av01", "yVs-o0sfXp4", 1.6f);
        droppedFramesBefore("av01", "hgcXz1YNzZM", 1.6f);
        droppedFramesBefore("vp9", "cxRv8roC4uY", 1.6f);
        List<FormatItem> selected = new ArrayList<>();
        TestController controller = new TestController(video("sZl2YfCX8-k"), null,
                speedPlayerStub(formats, formats.get(0), 1.6f, selected));
        FormatAttempts.onNewVideo(RuntimeEnvironment.getApplication(), "sZl2YfCX8-k");

        try {
            controller.onTrackChanged(formats.get(0));

            assertEquals(Collections.singletonList(formats.get(2)), selected);
            assertEquals(720, getPlayerData().getTempVideoFormat().getHeight());
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * BQJTQQ6T #3: 1080p50 at 1.6x went to VP9, which had dropped at that rate too. Every codec of the size dropping, and no AVC of it to
     * thin: the next size down.
     */
    @Test
    public void framesDroppedWhereEveryCodecDropsLowerTheQuality() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1920,1080,50,av01", false),
                ExoFormatItem.fromVideoSpec("1920,1080,50,vp9", false),
                ExoFormatItem.fromVideoSpec("1280,720,50,av01", false));
        droppedFramesBefore("av01", "yVs-o0sfXp4", 1.6f);
        droppedFramesBefore("vp9", "hgcXz1YNzZM", 1.6f);
        TestController controller = new TestController(video("cxRv8roC4uY"), null,
                speedPlayerStub(formats, formats.get(0), 1.6f, new ArrayList<>()));
        controller.onPlay();

        dropFrames(controller);

        assertEquals(Collections.singletonList("lower_quality"), getActions(mLog.readAll().get(0)));
    }

    /**
     * At the speed, with the formats: the one playing is the one set last (see setFormat), as the test switches it
     */
    private static PlaybackView switchingPlayerStub(List<FormatItem> videoFormats, FormatItem[] playing, float speed) {
        PlaybackView stub = playerStub(videoFormats, null);

        return (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(), new Class<?>[]{PlaybackView.class},
                (proxy, method, args) -> {
                    if ("getSpeed".equals(method.getName())) {
                        return speed;
                    } else if ("getVideoFormat".equals(method.getName())) {
                        return playing[0];
                    } else if ("setFormat".equals(method.getName())) {
                        playing[0] = (FormatItem) args[0];
                        return null;
                    }

                    return method.invoke(stub, args);
                });
    }

    /**
     * QERERR7C: a new process re-opened A0pu-h9qjDc at 2x on AV1 1440p60 after the one before had lowered it for its drops (AV1 720p at
     * 2x), and 45,214 frames dropped. The video's own drops at the rate count from its start, and the rate at the speed being too many,
     * the biggest format whose rate keeps within 60 fps plays.
     */
    @Test
    public void aVideoThatDroppedAtTheSpeedBeforeStartsAtAFrameRateThatKeepsUp() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("2560,1440,60,av01", false),
                ExoFormatItem.fromVideoSpec("1280,720,60,av01", false),
                ExoFormatItem.fromVideoSpec("1280,720,30,vp9", false));
        FrameDropCodecs.add(RuntimeEnvironment.getApplication(), FrameDropCodecs.kindOf("av1", 720, 60, 2), "A0pu-h9qjDc");
        List<FormatItem> selected = new ArrayList<>();
        TestController controller = new TestController(video("A0pu-h9qjDc"), null, speedPlayerStub(formats, formats.get(0), 2f, selected));
        FormatAttempts.onNewVideo(RuntimeEnvironment.getApplication(), "A0pu-h9qjDc");

        try {
            controller.onTrackChanged(formats.get(0));

            assertEquals(Collections.singletonList(formats.get(2)), selected);
            assertEquals(30, Math.round(getPlayerData().getTempVideoFormat().getFrameRate()));
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * At 1x the same codecs dropped none (27XPFNZC): the one picked plays
     */
    @Test
    public void theNormalSpeedKeepsTheCodecPicked() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1920,1080,50,av01", false),
                ExoFormatItem.fromVideoSpec("1920,1080,50,vp9", false));
        droppedFramesBefore("av01", "-LPIayq78Zw", 1.5f);
        droppedFramesBefore("av01", "nnwnqpQ_Gho", 1.5f);
        List<FormatItem> selected = new ArrayList<>();
        TestController controller = new TestController(video("EOIkoWmVRBs"), null, speedPlayerStub(formats, formats.get(0), 1f, selected));

        controller.onTrackChanged(formats.get(0));
        controller.onSpeedChanged(1f);

        assertEquals(Collections.emptyList(), selected);
    }

    /**
     * Dropping on one video may be the video's (see FRAME_DROP_VIDEOS); another codec that dropped at the rate too keeps up no better
     */
    @Test
    public void aFasterSpeedKeepsACodecNotKnownToDropOrWithNoBetterOne() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1920,1080,50,av01", false),
                ExoFormatItem.fromVideoSpec("1920,1080,50,avc", false));
        droppedFramesBefore("av01", "-LPIayq78Zw", 1.5f);
        List<FormatItem> selected = new ArrayList<>();
        TestController controller = new TestController(video("EOIkoWmVRBs"), null,
                speedPlayerStub(formats, formats.get(0), 1.5f, selected));

        controller.onTrackChanged(formats.get(0));
        assertEquals(Collections.emptyList(), selected);

        droppedFramesBefore("av01", "nnwnqpQ_Gho", 1.5f);
        FrameThinning.addShort(RuntimeEnvironment.getApplication(), "nnwnqpQ_Gho", "av1", 1080, 50, 1.5f);
        // Thinned too, to both targets
        droppedFramesThinnedBefore(60, 1080, 50, 1.5f, "MP7apWQEHNY");
        droppedFramesThinnedBefore(45, 1080, 50, 1.5f, "MP7apWQEHNY");
        droppedFramesBefore("avc", "MP7apWQEHNY", 1.5f);
        controller.onSpeedChanged(1.5f);
        assertEquals(Collections.emptyList(), selected);
    }

    /**
     * An AVC video dropped frames as it was thinned to the target (see FrameThinning), in this run or one before
     */
    private static void droppedFramesThinnedBefore(int target, int size, int frameRate, float speed, String videoId) {
        FrameDropCodecs.add(RuntimeEnvironment.getApplication(), FrameDropCodecs.kindOf("avc/" + target, size, frameRate, speed), videoId);
    }

    private static List<FormatItem> sixtyFpsFormats() {
        return Arrays.asList(
                ExoFormatItem.fromVideoSpec("3840,2160,60,vp9", false),
                ExoFormatItem.fromVideoSpec("1920,1080,60,vp9", false),
                ExoFormatItem.fromVideoSpec("1920,1080,60,avc", false),
                ExoFormatItem.fromVideoSpec("1280,720,60,avc", false),
                ExoFormatItem.fromVideoSpec("1280,720,30,avc", false),
                ExoFormatItem.fromVideoSpec("1280,720,30,vp9", false));
    }

    /**
     * P48M563T: 720p60 at 1.75-2x dropped 8754 frames in 14 min, then went to 720p30. AVC keeps its size: fewer of its frames are
     * decoded, the first video too, then fewer still. Dropped as thinned as it gets, it's what it was before: a frame rate that keeps up.
     */
    @Test
    public void avcThatDropsAtASpeedIsThinnedBeforeItsLowered() throws Exception {
        List<FormatItem> formats = sixtyFpsFormats();
        FormatItem[] playing = {formats.get(2)};
        TestController controller = new TestController(video("TIJtak4XU94"), null, switchingPlayerStub(formats, playing, 2f));
        controller.onPlay();

        PlayerFailure first = dropShort(controller, false);
        assertEquals(Collections.singletonList("thin_frames:60"), first.getActions());
        assertNull(first.getDetail("thinnedTo"));
        assertEquals(60, FrameThinning.getTarget());
        assertEquals(formats.get(2), playing[0]);

        PlayerFailure second = dropShort(controller, false);
        assertEquals(Collections.singletonList("thin_frames:45"), second.getActions());
        assertEquals(60, second.getDetail("thinnedTo"));
        assertEquals(45, FrameThinning.getTarget());
        assertEquals(formats.get(2), playing[0]);

        // Of the codec playing
        assertEquals(Collections.singletonList("lower_fps:30"), dropShort(controller, false).getActions());
        assertEquals(formats.get(4), playing[0]);
        assertEquals(0, controller.mRestarts.size());
        // Its drops at 2x say nothing of 1x, thinned or not
        assertEquals(0, FrameDropCodecs.count(RuntimeEnvironment.getApplication(), FrameDropCodecs.kindOf("avc", 1080, 60, 1)));
        assertEquals(1, FrameDropCodecs.count(RuntimeEnvironment.getApplication(), FrameDropCodecs.kindOf("avc/short", 1080, 60, 2)));
    }

    /**
     * E2S887JN: 4K60 at 2x went down to 720p30. The biggest AVC keeps up thinned, from its start, in the player that plays.
     */
    @Test
    public void dropsAtASpeedPlayTheBiggestAvcThinned() throws Exception {
        List<FormatItem> formats = sixtyFpsFormats();
        FormatItem[] playing = {formats.get(0)};
        TestController controller = new TestController(video("TIJtak4XU94"), null, switchingPlayerStub(formats, playing, 2f));
        controller.onPlay();

        dropShort(controller, true).record();

        assertEquals(Arrays.asList("other_codec:avc", "lower_quality", "thin_frames:60"), getActions(mLog.readAll().get(0)));
        assertEquals(formats.get(2), playing[0]);
        assertEquals(60, FrameThinning.getTarget());
        assertEquals(1080, getPlayerData().getTempVideoFormat().getHeight());
        assertEquals("avc", codecOf(getPlayerData().getTempVideoFormat()));
        assertEquals(0, controller.mRestarts.size());
    }

    /**
     * The Sansui's 1080p50 at 1.5x dropped up to 19-28 % in AV1, VP9 and AVC alike: the size stays, in AVC, not one codec after another
     */
    @Test
    public void dropsAtOneAndAHalfTimesPlayTheAvcOfTheSizeThinned() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1920,1080,50,av01", false),
                ExoFormatItem.fromVideoSpec("1920,1080,50,vp9", false),
                ExoFormatItem.fromVideoSpec("1920,1080,50,avc", false),
                ExoFormatItem.fromVideoSpec("1280,720,50,av01", false));
        droppedFramesBefore("av01", "-LPIayq78Zw", 1.5f);
        FormatItem[] playing = {formats.get(0)};
        TestController controller = new TestController(video("nnwnqpQ_Gho"), null, switchingPlayerStub(formats, playing, 1.5f));
        controller.onPlay();

        dropShort(controller, false).record();

        assertEquals(Arrays.asList("other_codec:avc", "thin_frames:60"), getActions(mLog.readAll().get(0)));
        assertEquals(formats.get(2), playing[0]);
        assertEquals(0, controller.mRestarts.size());
    }

    /**
     * A format that keeps up with all of its frames before a thinned one of its size: its frames are evenly spaced
     */
    @Test
    public void aRateThatKeepsUpGoesBeforeAThinnedOneOfItsSize() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("2560,1440,60,vp9", false),
                ExoFormatItem.fromVideoSpec("1920,1080,60,avc", false),
                ExoFormatItem.fromVideoSpec("1920,1080,30,vp9", false));
        FormatItem[] playing = {formats.get(0)};
        TestController controller = new TestController(video("TIJtak4XU94"), null, switchingPlayerStub(formats, playing, 2f));
        controller.onPlay();

        dropShort(controller, true).record();

        assertEquals(Collections.singletonList("lower_fps:30"), getActions(mLog.readAll().get(0)));
        assertEquals(formats.get(2), playing[0]);
        assertEquals(0, FrameThinning.getTarget());
    }

    /**
     * AVC known to drop at the rate is thinned from its start, one that dropped thinned to 60 to the next target. The user's pick too:
     * its format stays.
     */
    @Test
    public void avcKnownToDropAtTheSpeedIsThinnedFromItsStart() throws Exception {
        List<FormatItem> formats = sixtyFpsFormats();
        FrameDropCodecs.add(RuntimeEnvironment.getApplication(), FrameDropCodecs.kindOf("avc/short", 1080, 60, 2), "A0pu-h9qjDc");
        List<FormatItem> selected = new ArrayList<>();
        TestController controller = new TestController(video("TIJtak4XU94"), null, speedPlayerStub(formats, formats.get(2), 2f, selected));
        FormatAttempts.onNewVideo(RuntimeEnvironment.getApplication(), "TIJtak4XU94");

        try {
            controller.onTrackChanged(formats.get(2));
            assertEquals(60, FrameThinning.getTarget());

            // Another video
            controller.onNewVideo(video("EOIkoWmVRBs"));
            assertEquals(0, FrameThinning.getTarget());

            droppedFramesThinnedBefore(60, 1080, 60, 2, "A0pu-h9qjDc");
            controller.onVideoFormatPicked();
            controller.onTrackChanged(formats.get(2));
            assertEquals(45, FrameThinning.getTarget());
            assertEquals(Collections.emptyList(), selected);
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * 0HCC641V: known to drop at the speed, AV1 is left before it plays: for AVC of its size, thinned, though AVC dropped there too with
     * all of its frames decoded
     */
    @Test
    public void aFasterSpeedPlaysAvcThinnedFromTheStart() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1920,1080,50,av01", false),
                ExoFormatItem.fromVideoSpec("1920,1080,50,vp9", false),
                ExoFormatItem.fromVideoSpec("1920,1080,50,avc", false));
        droppedFramesBefore("av01", "-LPIayq78Zw", 1.5f);
        droppedFramesBefore("av01", "nnwnqpQ_Gho", 1.5f);
        droppedFramesBefore("avc", "nnwnqpQ_Gho", 1.5f);
        FrameThinning.addShort(RuntimeEnvironment.getApplication(), "nnwnqpQ_Gho", "av1", 1080, 50, 1.5f);
        List<FormatItem> selected = new ArrayList<>();
        TestController controller = new TestController(video("EOIkoWmVRBs"), null,
                speedPlayerStub(formats, formats.get(0), 1.5f, selected));
        FormatAttempts.onNewVideo(RuntimeEnvironment.getApplication(), "EOIkoWmVRBs");

        try {
            controller.onTrackChanged(formats.get(0));

            assertEquals(Collections.singletonList(formats.get(2)), selected);
            assertEquals(60, FrameThinning.getTarget());
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * The speed told is the one to come: the player's own still reads the one before (see ErrorFixerController#onSpeedChanged)
     */
    @Test
    public void aSpeedSetWhileItPlaysCountsAtOnce() throws Exception {
        List<FormatItem> formats = sixtyFpsFormats();
        FrameDropCodecs.add(RuntimeEnvironment.getApplication(), FrameDropCodecs.kindOf("vp9", 2160, 60, 2), "A0pu-h9qjDc");
        FrameDropCodecs.add(RuntimeEnvironment.getApplication(), FrameDropCodecs.kindOf("vp9", 2160, 60, 2), "EOIkoWmVRBs");
        FrameThinning.addShort(RuntimeEnvironment.getApplication(), "EOIkoWmVRBs", "vp9", 2160, 60, 2);
        List<FormatItem> selected = new ArrayList<>();
        TestController controller = new TestController(video("TIJtak4XU94"), null, speedPlayerStub(formats, formats.get(0), 1f, selected));

        controller.onSpeedChanged(2f);

        assertEquals(Collections.singletonList(formats.get(2)), selected);
        assertEquals(60, FrameThinning.getTarget());
    }

    /**
     * AVC that dropped thinned to both targets on the device, on this video or two others: the frame rate that keeps up, from the start
     */
    @Test
    public void avcThatDroppedThinnedStartsAtAFrameRateThatKeepsUp() throws Exception {
        List<FormatItem> formats = sixtyFpsFormats();
        FrameDropCodecs.add(RuntimeEnvironment.getApplication(), FrameDropCodecs.kindOf("avc/short", 1080, 60, 2), "TIJtak4XU94");
        droppedFramesThinnedBefore(60, 1080, 60, 2, "TIJtak4XU94");
        droppedFramesThinnedBefore(45, 1080, 60, 2, "TIJtak4XU94");
        List<FormatItem> selected = new ArrayList<>();
        TestController controller = new TestController(video("TIJtak4XU94"), null, speedPlayerStub(formats, formats.get(2), 2f, selected));

        controller.onTrackChanged(formats.get(2));

        assertEquals(Collections.singletonList(formats.get(4)), selected);
    }

    /**
     * A Fire TV Stick 4K at 3x: 30 % of the frames of AVC 1080p60 dropped late, and a new picture at 92 % of the screen's refreshes, 83 %
     * thinned. Not thinned with 50 a second or more, nor where it isn't known: the fixes there were before.
     */
    @Test
    public void aScreenThatGetsEnoughNewPicturesIsntThinned() throws Exception {
        for (Float newPictures : new Float[] {55.1f, 50f, null}) {
            for (int playingIndex : new int[] {1, 2}) {
                List<FormatItem> formats = sixtyFpsFormats();
                FormatItem[] playing = {formats.get(playingIndex)};
                TestController controller = new TestController(video("TIJtak4XU94"), null, switchingPlayerStub(formats, playing, 2f));
                controller.onPlay();

                assertEquals(Collections.emptyList(), drop(controller, false, newPictures).getActions());
                assertEquals(Collections.singletonList("lower_fps:30"), drop(controller, true, newPictures).getActions());
                assertEquals(30, Math.round(playing[0].getFrameRate()));
                assertEquals(0, FrameThinning.getTarget());
                assertFalse(FrameThinning.wasShort(RuntimeEnvironment.getApplication(), playingIndex == 1 ? "vp9" : "avc", 1080, 60, 2));
                clearDropKinds();
            }
        }
    }

    private static void clearDropKinds() {
        RuntimeEnvironment.getApplication().getSharedPreferences("frame_drop_counts", 0).edit().clear().commit();
    }

    /**
     * At 1x every frame is decoded, whatever dropped
     */
    @Test
    public void avcThatDropsAtTheNormalSpeedIsntThinned() throws Exception {
        List<FormatItem> formats = sixtyFpsFormats();
        FormatItem[] playing = {formats.get(2)};
        TestController controller = new TestController(video("TIJtak4XU94"), null, switchingPlayerStub(formats, playing, 1f));
        controller.onPlay();

        dropFramesAgain(controller);

        assertEquals(0, FrameThinning.getTarget());
        assertEquals(Collections.singletonList("lower_quality"), getActions(mLog.readAll().get(0)));
    }

    /**
     * A live stream isn't sent to AVC to be thinned: most are made with no frames to leave out
     */
    @Test
    public void aLiveStreamIsntSentToAThinnedAvc() throws Exception {
        List<FormatItem> formats = sixtyFpsFormats();
        FormatItem[] playing = {formats.get(1)};
        Video live = video("TIJtak4XU94");
        live.isLive = true;
        TestController controller = new TestController(live, null, switchingPlayerStub(formats, playing, 2f));
        controller.onPlay();

        dropShort(controller, true).record();

        assertEquals(Collections.singletonList("lower_fps:30"), getActions(mLog.readAll().get(0)));
        assertEquals(formats.get(5), playing[0]);
        assertEquals(0, FrameThinning.getTarget());
    }

    /**
     * At the speed, with the formats and the one playing: the formats it's told to play go to selected
     */
    private static PlaybackView speedPlayerStub(List<FormatItem> videoFormats, FormatItem videoFormat, float speed,
            List<FormatItem> selected) {
        PlaybackView stub = playerStub(videoFormats, videoFormat);

        return (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(), new Class<?>[]{PlaybackView.class},
                (proxy, method, args) -> {
                    if ("getSpeed".equals(method.getName())) {
                        return speed;
                    } else if ("setFormat".equals(method.getName())) {
                        selected.add((FormatItem) args[0]);
                        return null;
                    }

                    return method.invoke(stub, args);
                });
    }

    /**
     * The attempt of the video playing: its format's bitrate, and its loads lately at the throughput
     */
    private static void playingAt(int bitrate, long throughputKbps) {
        FormatAttempts.onNewVideo(RuntimeEnvironment.getApplication(), "0N4ujc0HJus");
        MediaTrack track = MediaTrack.forRendererIndex(TrackSelectorManager.RENDERER_INDEX_VIDEO);
        track.format = Format.createVideoSampleFormat("313", "video/x-vnd.on2.vp9", "vp9", bitrate, Format.NO_VALUE, 3840, 2160, 25,
                null, null);
        FormatAttempts.onTracks(ExoFormatItem.from(track), FormatItem.AUDIO_HQ_MP4A);
        FormatAttempts.onLoad(throughputKbps * 1_000 / 8, 1_000);
    }

    /**
     * KQTV8EAX #2: a 26.4 Mbps 4K60 played, its loads at 278 kbps lately, after a video response that crawled at 1.85 Mbps was cut, the
     * responses before it having come at the rate given
     */
    private static void crawlingOnAFastLine(long provenKbps) {
        playingAt(26_367_000, 278);
        FormatAttempts.onPlaying(true);
        FormatAttempts.onCrawlCut(FormatAttempts.LOAD_VIDEO_CHUNK, 1_854, provenKbps, HOST, null);
    }

    /**
     * What the server says of a video, only whether it's live
     */
    private static MediaItemMetadata metadata(boolean isLive) {
        return (MediaItemMetadata) Proxy.newProxyInstance(MediaItemMetadata.class.getClassLoader(), new Class<?>[]{MediaItemMetadata.class},
                (proxy, method, args) -> "isLive".equals(method.getName()) ? isLive : method.getReturnType() == boolean.class ? false : null);
    }

    private static Map<String, Object> atMs(long positionMs, long durationMs) {
        Map<String, Object> answers = new HashMap<>();
        answers.put("getPositionMs", positionMs);
        answers.put("getDurationMs", durationMs);

        return answers;
    }

    @Test
    public void stallsFarApartOnlyReload() throws Exception {
        TestController controller = new TestController(video("g_jLBnnQuwE"), QUALITIES, QUALITIES.get(0));
        controller.onPlay();

        controller.onLongBuffering();
        org.robolectric.shadows.ShadowSystemClock.advanceBy(4, java.util.concurrent.TimeUnit.MINUTES);
        controller.onPlay();
        controller.onLongBuffering();

        assertEquals(Arrays.asList("reload_video"), getActions(mLog.readAll().get(1)));
    }

    /**
     * Not below 720p: reloaded as before
     */
    @Test
    public void aRepeatedStallAt720pOnlyReloads() throws Exception {
        TestController controller = new TestController(video("g_jLBnnQuwE"), QUALITIES, QUALITIES.get(3));
        controller.onPlay();

        controller.onLongBuffering();
        controller.onPlay();
        controller.onLongBuffering();

        assertEquals(Arrays.asList("reload_video"), getActions(mLog.readAll().get(1)));
    }

    /**
     * 27XPFNZC #1, #2: AV1 1080p50 dropped frames on one video, then on the next, with decoders that declare 1080p60 (VP9 1080p50 had
     * dropped none on that device). The first video's may be its own: nothing. The second plays another codec of its size.
     */
    @Test
    public void framesDroppedOnACodecVideoAfterVideoTryAnotherCodec() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1920,1080,30,av01", false),
                ExoFormatItem.fromVideoSpec("1920,1080,30,vp9", false),
                ExoFormatItem.fromVideoSpec("1280,720,30,av01", false));
        Video video = video("1YKvmLD3QW4");
        TestController controller = new TestController(video, formats, formats.get(0));
        controller.onPlay();

        dropFrames(controller);
        video.videoId = "g1T4NT2f_dA";
        dropFrames(controller);

        List<JSONObject> events = mLog.readAll();
        assertEquals(Collections.emptyList(), getActions(events.get(0)));
        assertEquals(Arrays.asList("other_codec:vp9", "restart_engine"), getActions(events.get(1)));
        assertEquals(1, controller.mRestarts.size());
    }

    /**
     * C2TJMVW6 #1, #2: a live stream's VP9 1080p60 on a 720p TV dropped 102 of 182 frames, its first video, with no fix. Lowered to the
     * display's size, for this video only, in the player that plays: CQ4YADYT #1's engine restart for it took 5.2 s.
     */
    @Test
    public void framesDroppedOnAVideoBiggerThanTheDisplayLowerItToTheDisplay() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1920,1080,60,vp9", false),
                ExoFormatItem.fromVideoSpec("1280,720,60,vp9", false),
                ExoFormatItem.fromVideoSpec("854,480,30,vp9", false));
        Video live = video("6J-bqpLI7CQ");
        live.isLive = true;
        List<FormatItem> selected = new ArrayList<>();
        TestController controller = new TestController(live, null, speedPlayerStub(formats, formats.get(0), 1, selected));
        controller.mDisplaySize = 1280;
        controller.onPlay();

        dropFrames(controller);

        assertEquals(Arrays.asList("lower_to_display"), getActions(mLog.readAll().get(0)));
        assertEquals(720, getPlayerData().getTempVideoFormat().getHeight());
        assertEquals(Collections.singletonList(formats.get(1)), selected);
        assertEquals(0, controller.mRestarts.size());
    }

    /**
     * 4K on a 1080p TV: straight to the display's size, not a size at a time
     */
    @Test
    public void framesDroppedOnAVideoBiggerThanTheDisplaySkipTheSizesBetween() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("3840,2160,60,vp9", false),
                ExoFormatItem.fromVideoSpec("2560,1440,60,vp9", false),
                ExoFormatItem.fromVideoSpec("1920,1080,60,vp9", false));
        List<FormatItem> selected = new ArrayList<>();
        TestController controller = new TestController(video("6J-bqpLI7CQ"), null, speedPlayerStub(formats, formats.get(0), 1, selected));
        controller.mDisplaySize = 1920;
        controller.onPlay();

        dropFrames(controller);

        assertEquals(Arrays.asList("lower_to_display"), getActions(mLog.readAll().get(0)));
        assertEquals(1080, getPlayerData().getTempVideoFormat().getHeight());
        assertEquals(Collections.singletonList(formats.get(2)), selected);
    }

    /**
     * CQ4YADYT #1: the clock stood still twice (0.5 s, 0.9 s) and the drops were its catch-up: the device held, not the decoder. Not
     * lowered.
     */
    @Test
    public void framesDroppedAfterTheClockStoodStillArentLoweredToTheDisplay() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1920,1080,30,avc", false),
                ExoFormatItem.fromVideoSpec("1280,720,30,avc", false));
        TestController controller = new TestController(video("_Rx5dddyDbQ"), formats, formats.get(0));
        controller.mDisplaySize = 1280;
        controller.onPlay();
        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_FRAME_DROPS)
                .detail("afterStillClock", true);

        controller.onHealthFailure(PlaybackHealth.KIND_FRAME_DROPS, failure);
        failure.record();

        assertEquals(Collections.emptyList(), getActions(mLog.readAll().get(0)));
        assertEquals(null, getPlayerData().getTempVideoFormat());
    }

    /**
     * No bigger than the display: the drops of a first video are left alone, as before
     */
    @Test
    public void framesDroppedOnAVideoTheDisplayShowsAreLeftAlone() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1920,1080,60,vp9", false),
                ExoFormatItem.fromVideoSpec("1280,720,60,vp9", false));
        TestController controller = new TestController(video("6J-bqpLI7CQ"), formats, formats.get(0));
        controller.mDisplaySize = 1920;
        controller.onPlay();

        dropFrames(controller);

        assertEquals(Collections.emptyList(), getActions(mLog.readAll().get(0)));
        assertEquals(null, getPlayerData().getTempVideoFormat());
    }

    /**
     * The same video's drops again (e.g. after a reload) aren't another video's
     */
    @Test
    public void framesDroppedAgainOnTheSameVideoDontTryAnotherCodec() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1920,1080,30,av01", false),
                ExoFormatItem.fromVideoSpec("1920,1080,30,vp9", false));
        TestController controller = new TestController(video("1YKvmLD3QW4"), formats, formats.get(0));
        controller.onPlay();

        dropFrames(controller);
        dropFrames(controller);

        for (JSONObject event : mLog.readAll()) {
            assertEquals(Collections.emptyList(), getActions(event));
        }
    }

    private static void dropFrames(TestController controller) {
        drop(controller).record();
    }

    /**
     * Not recorded: the ones of a minute are recorded as the first and the last
     */
    private static PlayerFailure drop(TestController controller) {
        return drop(controller, false, null);
    }

    /**
     * With 9 new pictures a second on the screen, as the Fire TV Stick 4K's software decoder left it with
     */
    private static PlayerFailure dropShort(TestController controller, boolean isAgain) {
        return drop(controller, isAgain, 9f);
    }

    /**
     * @param isAgain reported before, with no fix
     * @param newPictures the screen, of 60 Hz, got a second, null when not known
     */
    private static PlayerFailure drop(TestController controller, boolean isAgain, Float newPictures) {
        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_FRAME_DROPS);

        if (isAgain) {
            failure.detail("dropsAgain", true);
        }

        if (newPictures != null) {
            failure.detail("newPicturesPerSecond", newPictures).detail("refreshRate", 59.94);
        }

        controller.onHealthFailure(PlaybackHealth.KIND_FRAME_DROPS, failure);

        return failure;
    }

    /**
     * The sound was silent for all it played (RF6HBNNH #5: a 4 kbps Opus track, 16 s of nothing, no fix): AAC for this video, and the
     * engine restarts
     */
    @Test
    public void aSoundSilentFromTheStartPlaysAacForTheVideo() throws Exception {
        TestController controller = new TestController(video("7uzblA-p8Xo"), null,
                playerStub(Collections.<String, Object>singletonMap("getAudioFormat", ExoFormatItem.fromAudioSpecs("opus,en"))));
        controller.onPlay();
        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_AUDIO_SILENT)
                .detail("silentFromStart", true);

        controller.onHealthFailure(PlaybackHealth.KIND_AUDIO_SILENT, failure);
        failure.record();

        assertEquals(Arrays.asList("audio_fallback:mp4a", "restart_engine"), getActions(mLog.readAll().get(0)));
        assertEquals(1, controller.mRestarts.size());
        assertEquals("mp4a", getPlayerData().getTempAudioFormat().getTrack().format.codecs);
    }

    /**
     * Silent for a stretch of a sound that came (a quiet part of the video): not the stream's, left as it is
     */
    @Test
    public void aSoundThatWentSilentLaterIsLeftAlone() throws Exception {
        TestController controller = new TestController(video("7uzblA-p8Xo"), null,
                playerStub(Collections.<String, Object>singletonMap("getAudioFormat", ExoFormatItem.fromAudioSpecs("opus,en"))));
        controller.onPlay();
        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_AUDIO_SILENT)
                .detail("silentFromStart", false);

        controller.onHealthFailure(PlaybackHealth.KIND_AUDIO_SILENT, failure);
        failure.record();

        assertEquals(Collections.<String>emptyList(), getActions(mLog.readAll().get(0)));
        assertEquals(0, controller.mRestarts.size());
    }

    /**
     * The next size down, 1440p, as a limit of the same codec: not the track of the stream played
     */
    private static void assertLowered(FormatItem format) {
        assertEquals(2560, format.getWidth());
        assertEquals(1440, format.getHeight());
        assertEquals(null, format.getTrack().format.id);
        assertEquals("vp9", com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TrackSelectorUtil.codecNameShort(format.getTrack().format.codecs));
    }

    /**
     * The device refuses every AudioTrack, and the sound is AAC already: nothing left to fall back to (FARAJV5R #17–#35: 40 engine
     * restarts a minute for 10 minutes). Refused again with no track of the app's open, it's the device's: the engine isn't restarted, a
     * track is checked for after a wait twice as long each time, from 2 s up to 30 s, and the user is told once to restart the device.
     */
    @Test
    public void aRefusedAudioTrackLoopWaitsLongerEachTime() throws Exception {
        TestController controller = new TestController(video("QQQQmXXTm1g"));

        for (int i = 0; i < 8; i++) {
            controller.onEngineError(PlayerEventListener.ERROR_TYPE_RENDERER, PlayerEventListener.RENDERER_INDEX_AUDIO,
                    new AudioSink.InitializationException(0, 44_100, 12, 56_720));
        }

        assertEquals(Collections.singletonList(1_000), controller.mReloads);
        assertEquals(Collections.emptyList(), controller.mRestarts);
        List<JSONObject> events = mLog.readAll();
        assertEquals(Arrays.asList("audio_reload", "reload_video"), getActions(events.get(0)));
        assertEquals(Arrays.asList("audio_fallback:none", "device_audio_refused", "audio_check_30s"),
                getActions(events.get(events.size() - 1)));
        // To restart the device, once
        assertEquals(1, ShadowToast.shownToastCount());
    }

    /**
     * QNXHB8CA #1: "AudioTrack write failed: -6" as the TV dropped its HDMI sink, and audio_hq_mp4a saved AAC over the user's Opus for
     * good. A dead track is the output's: reloaded on a new one, the formats kept, the stream not counted failed.
     */
    @Test
    public void aDeadAudioTrackReloadsWithTheFormatsKept() throws Exception {
        FormatItem saved = getPlayerData().getFormat(FormatItem.TYPE_AUDIO);
        TestController controller = new TestController(video("zI9VYkPvXQc"));

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_RENDERER, PlayerEventListener.RENDERER_INDEX_AUDIO,
                new AudioSink.WriteException(-6));
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_RENDERER, PlayerEventListener.RENDERER_INDEX_AUDIO,
                new AudioSink.WriteException(-32));

        List<JSONObject> events = mLog.readAll();
        assertEquals(Arrays.asList("audio_reload", "reload_video"), getActions(events.get(0)));
        assertEquals(Arrays.asList("audio_reload", "reload_video"), getActions(events.get(1)));
        assertEquals(saved, getPlayerData().getFormat(FormatItem.TYPE_AUDIO));
        assertNull(getPlayerData().getTempAudioFormat());
        assertEquals(0, ShadowToast.shownToastCount());
    }

    /**
     * Another write failure (W1PJ6SBR #24: an AC-3 track's) plays AAC for the video, and the user's own format stays in the settings
     */
    @Test
    public void anAudioWriteFailureFallsBackForTheVideoOnly() throws Exception {
        FormatItem saved = getPlayerData().getFormat(FormatItem.TYPE_AUDIO);
        TestController controller = new TestController(video("W1PJ6SBRac3"));

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_RENDERER, PlayerEventListener.RENDERER_INDEX_AUDIO,
                new AudioSink.WriteException(-3));

        assertEquals(Arrays.asList("audio_hq_mp4a", "reload_video"), getActions(mLog.readAll().get(0)));
        assertEquals(saved, getPlayerData().getFormat(FormatItem.TYPE_AUDIO));
        assertEquals(FormatItem.AUDIO_HQ_MP4A, getPlayerData().getTempAudioFormat());
    }

    /**
     * Each player's own: another's refusals don't add to its waits
     */
    @Test
    public void theAudioTrackWaitsAreOfTheVideo() throws Exception {
        TestController first = new TestController(video("QQQQmXXTm1g"));
        TestController controller = new TestController(video("iadNU7fJx6w"));

        for (int i = 0; i < 3; i++) {
            first.onEngineError(PlayerEventListener.ERROR_TYPE_RENDERER, PlayerEventListener.RENDERER_INDEX_AUDIO,
                    new AudioSink.InitializationException(0, 44_100, 12, 56_720));
            controller.onEngineError(PlayerEventListener.ERROR_TYPE_RENDERER, PlayerEventListener.RENDERER_INDEX_AUDIO,
                    new AudioSink.InitializationException(0, 44_100, 12, 56_720));
        }

        List<String> checks = new ArrayList<>();

        for (JSONObject event : mLog.readAll()) {
            List<String> actions = getActions(event);
            checks.add(event.getString("videoId") + " " + actions.get(actions.size() - 1));
        }

        // The second and the third refusal of each are one line, its last check's
        assertEquals(Arrays.asList("QQQQmXXTm1g reload_video", "iadNU7fJx6w reload_video", "QQQQmXXTm1g audio_check_4s",
                "iadNU7fJx6w audio_check_4s"), checks);
    }

    /**
     * A start that hangs while a load fails on its connection (FARAJV5R #46: the network was down; S4PGCB6X #10: a server's reads timed
     * out): another client streams from the same servers. The same client again, later each time.
     */
    @Test
    public void aStartThatHangsOnAFailingConnectionWaitsWithTheSameClient() throws Exception {
        TestController controller = new TestController(video("HWYxNVugkCA"), null, playerStub(null, null, 2_348_311));
        long now = SystemClock.elapsedRealtime();
        LoadErrors.onLoadError(now - 5_000, now, C.DATA_TYPE_MEDIA, C.TRACK_TYPE_VIDEO, new SocketTimeoutException("timeout"));

        controller.onLongBuffering();
        controller.onLongBuffering();
        controller.onLongBuffering();

        assertEquals(Arrays.asList(1_000, 2_000, 4_000), controller.mReloads);
        List<JSONObject> events = mLog.readAll();
        assertEquals(Arrays.asList("network_wait", "reload_video"), getActions(events.get(0)));
        assertEquals(Arrays.asList("network_wait", "reload_video_4s"), getActions(events.get(events.size() - 1)));
    }

    /**
     * Played, the waits start over
     */
    @Test
    public void aStartThatPlayedWaitsTheFirstWaitAgain() throws Exception {
        TestController controller = new TestController(video("HWYxNVugkCA"), null, playerStub(null, null, 2_348_311));
        long now = SystemClock.elapsedRealtime();
        LoadErrors.onLoadError(now - 5_000, now, C.DATA_TYPE_MEDIA, C.TRACK_TYPE_VIDEO, new SocketTimeoutException("timeout"));

        controller.onLongBuffering();
        controller.onLongBuffering();
        controller.onPlay();
        controller.onLongBuffering();

        assertEquals(Arrays.asList(1_000, 2_000, 1_000), controller.mReloads);
    }

    /**
     * A load that failed long before isn't this hang's: the client is switched, as before
     */
    @Test
    public void aConnectionErrorLongBeforeTheHangSwitchesTheClient() throws Exception {
        TestController controller = new TestController(video("HWYxNVugkCA"), null, playerStub(null, null, 2_348_311));
        long now = SystemClock.elapsedRealtime();
        LoadErrors.onLoadError(now - 65_000, now - 60_000, C.DATA_TYPE_MEDIA, C.TRACK_TYPE_VIDEO, new SocketTimeoutException("timeout"));

        controller.onLongBuffering();

        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(mLog.readAll().get(0)));
    }

    /**
     * The lookups fail the same way with Google's DNS: it didn't help (S4PGCB6X #7–#19, and 500 ms more a lookup since). It's put
     * back, and the same client is tried again later: lookups that fail are the connection's, another client's servers are the same.
     */
    @Test
    public void theDnsFixIsUndoneWhenTheLookupsFailWithItToo() throws Exception {
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_SYSTEM);
        TestController controller = new TestController(video("qrLjwKPRw3s"));
        lookupFails();

        controller.onLongBuffering();
        assertEquals(PlayerTweaksData.DNS_TYPE_GOOGLE, getTweaks().getPreferredDnsType());
        restarted();
        lookupFails();
        controller.onLongBuffering();

        List<JSONObject> events = mLog.readAll();
        assertEquals(Arrays.asList("dns_google", "restart_engine"), getActions(events.get(0)));
        assertEquals(Arrays.asList("dns_revert", "network_wait", "reload_video"), getActions(events.get(1)));
        assertEquals(PlayerTweaksData.DNS_TYPE_SYSTEM, getTweaks().getPreferredDnsType());
    }

    /**
     * With Google's DNS the player connects, and the start hangs anyway: the DNS fix may be what made the lookups work, it stays
     */
    @Test
    public void theDnsFixStaysWhenTheLookupsWorkWithIt() throws Exception {
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_SYSTEM);
        TestController controller = new TestController(video("qrLjwKPRw3s"));
        lookupFails();

        controller.onLongBuffering();
        restarted();
        connectionWorks();
        controller.onLongBuffering();

        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(mLog.readAll().get(1)));
        assertEquals(PlayerTweaksData.DNS_TYPE_GOOGLE, getTweaks().getPreferredDnsType());
    }

    /**
     * Nothing told after the switch (no connection of the player): no reason to put it back
     */
    @Test
    public void theDnsFixStaysWithNothingToTell() throws Exception {
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_SYSTEM);
        TestController controller = new TestController(video("qrLjwKPRw3s"));
        lookupFails();

        controller.onLongBuffering();
        restarted();
        controller.onLongBuffering();

        assertEquals(PlayerTweaksData.DNS_TYPE_GOOGLE, getTweaks().getPreferredDnsType());
    }

    /**
     * Undone, it isn't tried again
     */
    @Test
    public void anUndoneDnsFixIsntTriedAgain() throws Exception {
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_SYSTEM);
        TestController controller = new TestController(video("qrLjwKPRw3s"));
        lookupFails();

        controller.onLongBuffering();
        restarted();
        lookupFails();
        controller.onLongBuffering();
        restarted();
        lookupFails();
        controller.onLongBuffering();

        List<JSONObject> events = mLog.readAll();
        // The second wait for the network, with the DNS as it was
        assertEquals(Arrays.asList("network_wait", "reload_video_2s"), getActions(events.get(events.size() - 1)));
        assertEquals(PlayerTweaksData.DNS_TYPE_SYSTEM, getTweaks().getPreferredDnsType());
    }

    /**
     * A video played after it: the DNS fix stays, and the next start whose lookups fail waits for the network
     */
    @Test
    public void aDnsFixThatPlayedStays() throws Exception {
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_SYSTEM);
        TestController controller = new TestController(video("qrLjwKPRw3s"));
        lookupFails();

        controller.onLongBuffering();
        controller.onPlay();
        controller.onNewVideo(video("w2r-ETPghLs"));
        restarted();
        lookupFails();
        controller.onLongBuffering();

        assertEquals(Arrays.asList("network_wait", "reload_video"), getActions(mLog.readAll().get(1)));
        assertEquals(PlayerTweaksData.DNS_TYPE_GOOGLE, getTweaks().getPreferredDnsType());
    }

    /**
     * QYZPW0FN #3: the network was down and a reload's lookups were still going with no load error yet, so the stall into it had
     * nothing to go by: the client was switched, and the videos opened half an hour later still came from it. A lookup that goes on
     * is one that fails: the same client again, later.
     */
    @Test
    public void aStartWhoseLookupsHangWaitsWithTheSameClient() throws Exception {
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_GOOGLE);
        TestController controller = new TestController(video("HWYxNVugkCA"), null, playerStub(null, null, 297_302));
        lookupHangs();

        controller.onLongBuffering();

        JSONObject event = mLog.readAll().get(0);
        assertEquals(Arrays.asList("network_wait", "reload_video"), getActions(event));
        assertEquals("failing", event.getJSONObject("details").getString("lookup"));
        assertEquals(PlayerTweaksData.DNS_TYPE_GOOGLE, getTweaks().getPreferredDnsType());
    }

    /**
     * With another DNS than Google's, lookups that hang get the DNS fix first, as ones that failed do
     */
    @Test
    public void aStartWhoseLookupsHangSwitchesTheDnsFirst() throws Exception {
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_SYSTEM);
        TestController controller = new TestController(video("p5miU3x4Sr8"));
        lookupHangs();

        controller.onLongBuffering();

        JSONObject event = mLog.readAll().get(0);
        assertEquals(Arrays.asList("dns_google", "restart_engine"), getActions(event));
        assertEquals("failing", event.getJSONObject("details").getString("lookup"));
    }

    /**
     * The fetch didn't connect (FARAJV5R #47–#99: 55 a minute for 15 minutes): tried again later each time, up to 30 s, and told once
     */
    @Test
    public void aFetchThatFailsOnTheNetworkIsTriedAgainLaterEachTime() throws Exception {
        TestController controller = new TestController(video("HWYxNVugkCA"));

        for (int i = 0; i < 7; i++) {
            controller.runFormatErrorAction(new IllegalStateException(i % 2 == 0
                    ? new SocketTimeoutException("failed to connect to www.youtube.com after 5000ms")
                    : new SSLHandshakeException("Trust anchor for certification path not found.")));
        }

        assertEquals(Arrays.asList(1_000, 2_000, 4_000, 8_000, 16_000, 30_000, 30_000), controller.mReloads);
        assertEquals(1, ShadowToast.shownToastCount());
        List<JSONObject> events = mLog.readAll();
        assertEquals(Arrays.asList("network_wait", "reload_video"), getActions(events.get(0)));
    }

    /**
     * The poToken's BotGuard request couldn't connect (see PoTokenWebView#keepInitError): the network's, told by its cause. The client
     * isn't switched (FARAJV5R #60, #61).
     */
    @Test
    public void aPoTokenRequestThatCouldntConnectIsTheNetworks() throws Exception {
        TestController controller = new TestController(video("HWYxNVugkCA"));

        controller.runFormatErrorAction(new IllegalStateException("Interrupted OkHttp request to https://www.youtube.com/api/jnn/v1/Create",
                new ConnectException("ECONNREFUSED")));

        assertEquals(Arrays.asList("network_wait", "reload_video"), getActions(mLog.readAll().get(0)));
    }

    /**
     * A name that didn't resolve is the network's: the DNS isn't switched to IPv4 and the app isn't restarted for it. Every DNS type
     * ends in the system's lookup, which had just failed.
     */
    @Test
    public void aNameThatDidntResolveIsTheNetworks() throws Exception {
        getTweaks().setPreferredDnsType(PlayerTweaksData.DNS_TYPE_GOOGLE);
        TestController controller = new TestController(video("HWYxNVugkCA"));

        controller.runFormatErrorAction(new UnknownHostException("Unable to resolve host \"www.youtube.com\": No address associated with hostname"));

        assertEquals(Arrays.asList("network_wait", "reload_video"), getActions(mLog.readAll().get(0)));
        assertEquals(PlayerTweaksData.DNS_TYPE_GOOGLE, getTweaks().getPreferredDnsType());
    }

    /**
     * A broken WebView after a fetch that couldn't connect is still a broken WebView: what failed before tells nothing of it
     */
    @Test
    public void aBrokenWebViewAfterTheNetworkFailedIsTheWebViews() throws Exception {
        TestController controller = new TestController(video("HWYxNVugkCA"));

        controller.runFormatErrorAction(new IllegalStateException(new SocketTimeoutException("failed to connect")));
        controller.runFormatErrorAction(new BadWebViewException("Uncaught SyntaxError: Unexpected token"));

        List<JSONObject> events = mLog.readAll();
        assertEquals(Arrays.asList("switch_next_client:WEB", "reload_video"), getActions(events.get(events.size() - 1)));
    }

    /**
     * Every client failed to connect, and the fetch's error says only that no formats came: the network's (a dead proxy: each
     * attempt refused, which used to read null_response)
     */
    @Test
    public void everyClientThatCouldntConnectIsTheNetworks() throws Exception {
        ClientAttempts.clear("offline");
        ClientAttempts.record("offline", ClientAttempts.Attempt.exception("TV", new ConnectException("ECONNREFUSED")));
        ClientAttempts.record("offline", ClientAttempts.Attempt.exception("WEB", new IllegalStateException(
                new ConnectException("ECONNREFUSED"))));
        TestController controller = new TestController(video("offline"));

        controller.runFormatErrorAction(new IllegalStateException("fromNullable result is null"));

        assertEquals(Arrays.asList("network_wait", "reload_video"), getActions(mLog.readAll().get(0)));
    }

    /**
     * One client got an answer: not the network's, whatever the others did
     */
    @Test
    public void oneClientThatGotAnAnswerIsntTheNetworks() throws Exception {
        ClientAttempts.clear("partly");
        ClientAttempts.record("partly", ClientAttempts.Attempt.exception("TV", new ConnectException("ECONNREFUSED")));
        ClientAttempts.record("partly", ClientAttempts.Attempt.http("WEB", 500));
        TestController controller = new TestController(video("partly"));

        controller.runFormatErrorAction(new IllegalStateException("fromNullable result is null"));

        assertEquals(Collections.singletonList("reload_video"), getActions(mLog.readAll().get(0)));
    }

    /**
     * With the network up, a poToken error is the client's, as before
     */
    @Test
    public void aPoTokenErrorSwitchesTheClient() throws Exception {
        TestController controller = new TestController(video("HWYxNVugkCA"));

        controller.runFormatErrorAction(new BadWebViewException("Error invoking downloadAndRunBotguard"));

        assertEquals(Arrays.asList("switch_next_client:WEB", "reload_video"), getActions(mLog.readAll().get(0)));
    }

    /**
     * Its formats came: a fetch that fails after that is tried again at once
     */
    @Test
    public void theFetchWaitsStartOverWhenTheFormatsCame() throws Exception {
        Video video = video("HWYxNVugkCA");
        TestController controller = new TestController(video);

        controller.runFormatErrorAction(new IllegalStateException(new SocketTimeoutException("failed to connect")));
        controller.runFormatErrorAction(new IllegalStateException(new SocketTimeoutException("failed to connect")));
        controller.onSourceChanged(video);
        controller.runFormatErrorAction(new IllegalStateException(new SocketTimeoutException("failed to connect")));

        assertEquals(Arrays.asList(1_000, 2_000, 1_000), controller.mReloads);
    }

    /**
     * 97Z1YWD3, signed out: the server held back each client's media at 0:59.9 with the attestation pending, and the app went from client
     * to client, a reload each time, for minutes. Once a client comes round again, every client had its try: no reload, and the user is
     * told to sign in.
     */
    @Test
    public void theAttestationWallStopsOnceEveryClientHadItsTry() throws Exception {
        TestController controller = new TestController(video("8aJEcMj1AOg"), "WEB", playerStub(atMs(59_917, 600_000)));
        controller.mProtocol = PlayerFailure.PROTOCOL_SABR;

        for (String client : Arrays.asList("WEB", "WEB_SAFARI", "MWEB", "WEB")) {
            controller.mClient = client;
            controller.onPlay();
            controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                    new UnexpectedLoaderException(new PoTokenError(PoTokenStatus.PENDING)));
        }

        // The same failure again: the first and the last of the repeats
        List<JSONObject> events = mLog.readAll();
        JSONObject first = events.get(0);
        JSONObject last = events.get(events.size() - 1);
        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(first));
        assertEquals("PENDING", first.getJSONObject("details").getString("poTokenStatus"));
        assertEquals(Arrays.asList("attestation_stop_sign_in"), getActions(last));
        assertEquals(Arrays.asList("WEB", "WEB_SAFARI", "MWEB"), toList(last.getJSONObject("details").getJSONArray("wallClients")));
        assertEquals(3, controller.mReloads.size());
        assertEquals(RuntimeEnvironment.getApplication().getString(com.liskovsoft.smartyoutubetv2.common.R.string.msg_attestation_sign_in),
                ShadowToast.getTextOfLatestToast());
    }

    /**
     * Signed in, and no client asked for a sign-in: the wall is told, not a sign-in. A client that asked for one (a bot check) is told
     * to sign in, signed in or not.
     */
    @Test
    public void theAttestationWallSaysToSignInOnlyWhenItWasAskedFor() throws Exception {
        ClientAttempts.clear("Gp_c7blMwZE");
        TestController controller = new TestController(video("Gp_c7blMwZE"), "WEB", playerStub(atMs(59_944, 600_000)));
        controller.mProtocol = PlayerFailure.PROTOCOL_SABR;
        controller.mIsSignedIn = true;

        for (String client : Arrays.asList("WEB", "WEB")) {
            controller.mClient = client;
            controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                    new UnexpectedLoaderException(new PoTokenError(PoTokenStatus.PENDING)));
        }

        List<JSONObject> events = mLog.readAll();
        assertEquals(Arrays.asList("attestation_stop"), getActions(events.get(events.size() - 1)));

        ClientAttempts.record("Gp_c7blMwZE", ClientAttempts.Attempt.unplayable("TV", "LOGIN_REQUIRED",
                "Sign in to confirm you're not a bot"));

        for (String client : Arrays.asList("WEB", "WEB")) {
            controller.mClient = client;
            controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                    new UnexpectedLoaderException(new PoTokenError(PoTokenStatus.PENDING)));
        }

        events = mLog.readAll();
        assertEquals(Arrays.asList("attestation_stop_sign_in"), getActions(events.get(events.size() - 1)));
        ClientAttempts.clear("Gp_c7blMwZE");
    }

    /**
     * A client that played well past where the last one stopped got past the wall: the next stop is a lap of its own
     */
    @Test
    public void aClientThatPlayedPastTheWallStartsAnotherLap() throws Exception {
        Map<String, Object> answers = atMs(59_917, 600_000);
        TestController controller = new TestController(video("8aJEcMj1AOg"), "WEB", playerStub(answers));

        for (String client : Arrays.asList("WEB", "WEB_SAFARI", "MWEB")) {
            controller.mClient = client;
            controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                    new UnexpectedLoaderException(new PoTokenError(PoTokenStatus.PENDING)));
        }

        answers.put("getPositionMs", 300_000L);
        controller.mClient = "WEB";
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new UnexpectedLoaderException(new PoTokenError(PoTokenStatus.PENDING)));

        List<JSONObject> events = mLog.readAll();
        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(events.get(events.size() - 1)));
        assertEquals(4, controller.mReloads.size());
    }

    /**
     * 97Z1YWD3 #13: reloaded at 0:59.9, the picture and the clock stood still with the attestation pending, and nothing was done for
     * 58 s. The next client, as for a stall of it.
     */
    @Test
    public void aStillClockWithTheAttestationPendingSwitchesTheClient() throws Exception {
        TestController controller = new TestController(video("8aJEcMj1AOg"), "WEB", playerStub(atMs(59_921, 600_000)));
        controller.mProtocol = PlayerFailure.PROTOCOL_SABR;
        controller.onPlay();
        ProtectionStatuses.onStatus("8aJEcMj1AOg", PoTokenStatus.PENDING);
        // Its grace period over: pending since the start, at 0:59.9
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMillis(59_921));
        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_VIDEO_FROZEN)
                .detail("clockStill", true);

        controller.onHealthFailure(PlaybackHealth.KIND_VIDEO_FROZEN, failure);
        failure.record();

        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(mLog.readAll().get(0)));
        assertEquals(1, controller.mReloads.size());
    }

    /**
     * 65FDWR9C #1: a SABR read timed out ("Unable to connect") with the attestation pending since the long pause: the next client, as a
     * stall of it gets, not the engine restarted with the same client (it played 0 ms)
     */
    @Test
    public void aSabrTimeoutWithTheAttestationPendingSwitchesTheClient() throws Exception {
        TestController controller = new TestController(video("oKgDcmHScsM"), "WEB");
        controller.mProtocol = PlayerFailure.PROTOCOL_SABR;
        controller.onPlay();
        ProtectionStatuses.onStatus("oKgDcmHScsM", PoTokenStatus.PENDING);
        // Its grace period over: pending 58.6 s before the error
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMillis(58_600));

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN, unableToConnect());

        assertEquals(Arrays.asList("switch_next_client_now", "reload_video"), getActions(mLog.readAll().get(0)));
        assertEquals(0, controller.mRestarts.size());
    }

    /**
     * R71TW3F4 #1-#13: WEB's server timed out every 40 s, after the video played each time, and the engine was restarted 13 times with
     * nothing changed and a toast each. Reloaded without a word, three times for the video, then the next client for it.
     */
    @Test
    public void aConnectionThatBreaksAfterItPlayedIsReloadedThenMovesTheVideo() throws Exception {
        getGlobalPrefs().setIpv6TestEnabled(true);
        setIpv6Working(false);
        TestController controller = new TestController(video("zb6EkKExF_8"), "WEB");
        controller.mNextClient = "TV";

        for (int i = 0; i < 4; i++) {
            controller.onPlay();
            controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN, unableToConnect());
        }

        // The same failure again: the first and the last of the repeats
        List<JSONObject> events = mLog.readAll();
        assertEquals(Arrays.asList("network_reload 1/3", "reload_video"), getActions(events.get(0)));
        assertEquals(Arrays.asList("client_for_video:TV", "reload_video"), getActions(events.get(events.size() - 1)));
        assertEquals(0, ShadowToast.shownToastCount());
        assertEquals(0, controller.mRestarts.size());
        assertEquals(4, controller.mReloads.size());
    }

    /**
     * Q8RKTFP7 #6-#11: a start that never played, its second server resetting every connection. Reloaded three times, 12.7 s, each
     * the same resets, before the client that played it was picked. Once: failing the same way again, the next client.
     */
    @Test
    public void aStartWhoseConnectionFailsAgainAfterItsReloadMovesTheVideo() throws Exception {
        TestController controller = new TestController(video("7OyoIHbcVtE"), "TV");
        controller.mNextClient = "TV_SAMSUNG";

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN, unableToConnect());
        assertEquals(Arrays.asList("network_reload 1/3", "reload_video"), getActions(getLastEvent()));

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN, unableToConnect());
        assertEquals(Arrays.asList("client_for_video:TV_SAMSUNG", "reload_video"), getActions(getLastEvent()));
    }

    /**
     * Q8RKTFP7 #16-#24: on a network that reset every host, the video went round eleven clients in 2.5 min. Moved a few times, it waits
     * for the network where it is, and the user is told why.
     */
    @Test
    public void aVideoWhoseConnectionFailsOnEveryClientWaitsForTheNetwork() throws Exception {
        TestController controller = new TestController(video("d-6kTW8cT3Q"), "TV");
        controller.mNextClient = "TV_SAMSUNG";

        // Its reload, then three clients
        for (int i = 0; i < 4; i++) {
            controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN, unableToConnect());
        }

        assertEquals(Arrays.asList("client_for_video:TV_SAMSUNG", "reload_video"), getActions(getLastEvent()));
        assertEquals(0, ShadowToast.shownToastCount());

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN, unableToConnect());

        assertEquals("network_wait", getActions(getLastEvent()).get(0));
        assertEquals(1, ShadowToast.shownToastCount());
    }

    /**
     * With IPv6 working too, the engine stays (20AMXTSY #1: the first network reload of a video that played set Cronet in the settings
     * for good): only reloaded
     */
    @Test
    public void aConnectionThatBreaksAfterItPlayedKeepsTheEngine() throws Exception {
        getTweaks().setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_DEFAULT);
        TestController controller = new TestController(video("zb6EkKExF_8"), "WEB");

        controller.onPlay();
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN, unableToConnect());
        controller.onPlay();
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN, unableToConnect());

        List<JSONObject> events = mLog.readAll();
        assertEquals(Arrays.asList("network_reload 1/3", "reload_video"), getActions(events.get(0)));
        assertEquals(Arrays.asList("network_reload 2/3", "reload_video"), getActions(events.get(1)));
        assertEquals(PlayerTweaksData.PLAYER_DATA_SOURCE_DEFAULT, getTweaks().getPlayerDataSource());
        assertEquals(0, controller.mRestarts.size());
    }

    /**
     * XPE94F8T #3, #13, #16: a video that never played, its connections reset through a VPN while its audio loaded. The engine was
     * switched each time, saved. Reloaded once with the engine kept, then the next client for the video.
     */
    @Test
    public void aConnectionResetBeforeItPlayedIsReloadedThenMovesTheVideo() throws Exception {
        getTweaks().setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_DEFAULT);
        TestController controller = new TestController(video("vXtlSWvqOdw"), "TV");
        controller.mNextClient = "TV_SAMSUNG";

        for (int i = 0; i < 4; i++) {
            controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                    new HttpDataSourceException("Unable to connect to https://" + HOST + "/videoplayback",
                            new java.net.SocketException("Connection reset"), dataSpec(), HttpDataSourceException.TYPE_OPEN));
        }

        List<JSONObject> events = mLog.readAll();
        assertEquals(Arrays.asList("network_reload 1/3", "reload_video"), getActions(events.get(0)));
        assertEquals(Arrays.asList("client_for_video:TV_SAMSUNG", "reload_video"), getActions(events.get(events.size() - 1)));
        assertEquals(PlayerTweaksData.PLAYER_DATA_SOURCE_DEFAULT, getTweaks().getPlayerDataSource());
        assertEquals(0, controller.mRestarts.size());
        assertEquals(0, ShadowToast.shownToastCount());
    }

    /**
     * Unable to connect with no connection failure among its causes: nothing shows the engine at fault, it's restarted with it
     */
    @Test
    public void anUnableToConnectOfNoConnectionKeepsTheEngine() throws Exception {
        getTweaks().setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_DEFAULT);
        TestController controller = new TestController(video("vXtlSWvqOdw"), "TV");

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new HttpDataSourceException("Unable to connect to https://" + HOST + "/videoplayback", dataSpec(),
                        HttpDataSourceException.TYPE_OPEN));

        assertEquals(Arrays.asList("restart_engine"), getActions(mLog.readAll().get(0)));
        assertEquals(PlayerTweaksData.PLAYER_DATA_SOURCE_DEFAULT, getTweaks().getPlayerDataSource());
    }

    /**
     * 3TKGJY3Z #3: Cronet's request on a Wi-Fi that dropped (ERR_INTERNET_DISCONNECTED) set the default engine for good. The network's:
     * waited out with the engine kept, longer each time till it plays.
     */
    @Test
    public void aCronetRequestWithNoNetworkWaitsWithTheEngineKept() throws Exception {
        TestController controller = new TestController(video("cszzGTz_Fls"), "TV");
        controller.onPlay();

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN, cronetDisconnected());
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN, cronetDisconnected());

        List<JSONObject> events = mLog.readAll();
        assertEquals(Arrays.asList("network_wait", "reload_video"), getActions(events.get(0)));
        assertEquals(Arrays.asList("network_wait", "reload_video_2s"), getActions(events.get(events.size() - 1)));
        assertEquals(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP, getTweaks().getPlayerDataSource());
        assertEquals(Arrays.asList(1_000, 2_000), controller.mReloads);
        assertEquals(0, controller.mRestarts.size());
        assertEquals(0, ShadowToast.shownToastCount());
    }

    /**
     * 3TKGJY3Z #4: with no network, the default engine's name that didn't resolve switched the engine to OkHttp, saved. Waited out: for
     * a network to come back, its reload at the longest wait otherwise (see ErrorFixerController#getNetworkWaitMs). PEXQ65WF #1-#6: a
     * reload at once met no network 3 s later, and recorded a second failure each night.
     */
    @Test
    public void aRequestThatCouldntConnectWithNoNetworkKeepsTheEngine() throws Exception {
        getTweaks().setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_DEFAULT);
        TestController controller = new TestController(video("cszzGTz_Fls"), "TV");
        controller.mHasNetwork = false;
        controller.onPlay();

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new HttpDataSourceException("Unable to connect to https://www.youtube.com/api/timedtext",
                        new UnknownHostException("Unable to resolve host \"www.youtube.com\""), dataSpec(),
                        HttpDataSourceException.TYPE_OPEN));

        assertEquals(Arrays.asList("network_wait", "reload_video_30s"), getActions(mLog.readAll().get(0)));
        assertEquals(PlayerTweaksData.PLAYER_DATA_SOURCE_DEFAULT, getTweaks().getPlayerDataSource());
        assertEquals(0, controller.mRestarts.size());
        assertEquals(Collections.singletonList(30_000), controller.mReloads);
    }

    /**
     * FBHSKBXY #2-#11: a 6 min Wi-Fi outage, 10 reloads ~33 s apart, and it played again up to 30 s after the network came back. The
     * wait's reload runs when a network comes back, once.
     */
    @Test
    public void aNetworkWaitsReloadRunsWhenTheNetworkComesBack() throws Exception {
        TestController controller = new TestController(video("djYK6lMheNs"), "TV");
        controller.mHasNetwork = false;
        controller.onPlay();

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new HttpDataSourceException("Unable to connect", new UnknownHostException("Unable to resolve host"), dataSpec(),
                        HttpDataSourceException.TYPE_OPEN));
        controller.mHasNetwork = true;
        controller.onNetworkReturned();
        controller.onNetworkReturned();

        assertEquals(1, controller.mReloadsNow);
    }

    /**
     * It played since the wait: nothing to reload
     */
    @Test
    public void aNetworkThatComesBackAfterItPlaysReloadsNothing() throws Exception {
        TestController controller = new TestController(video("djYK6lMheNs"), "TV");
        controller.mHasNetwork = false;
        controller.onPlay();
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                new HttpDataSourceException("Unable to connect", new UnknownHostException("Unable to resolve host"), dataSpec(),
                        HttpDataSourceException.TYPE_OPEN));
        controller.onPlay();

        controller.onNetworkReturned();

        assertEquals(0, controller.mReloadsNow);
    }

    /**
     * Cronet's request that timed out with the network up: its connection's, not the engine's (it set the default engine for good).
     * Reloaded with the engine kept.
     */
    @Test
    public void aCronetTimeoutWithTheNetworkUpKeepsTheEngine() throws Exception {
        TestController controller = new TestController(video("cszzGTz_Fls"), "TV");
        controller.onPlay();

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                cronetError(NetworkException.ERROR_TIMED_OUT, "ERR_TIMED_OUT"));

        assertEquals(Arrays.asList("network_reload 1/3", "reload_video"), getActions(mLog.readAll().get(0)));
        assertEquals(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP, getTweaks().getPlayerDataSource());
    }

    /**
     * XPE94F8T #4: QUIC's protocol failed (no connection failure: the protocol's, which another engine hasn't). OkHttp for this video
     * only; the engine saved is the user's.
     */
    @Test
    public void aCronetQuicErrorReadsWithOkHttpForThatVideoOnly() throws Exception {
        getTweaks().setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_DEFAULT);
        TestController controller = new TestController(video("vXtlSWvqOdw"), "TV");

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                cronetError(NetworkException.ERROR_QUIC_PROTOCOL_FAILED, "ERR_QUIC_PROTOCOL_ERROR"));

        assertEquals(Arrays.asList("engine_okhttp_for_video", "restart_engine"), getActions(mLog.readAll().get(0)));
        assertEquals(PlayerTweaksData.PLAYER_DATA_SOURCE_DEFAULT, getTweaks().getPlayerDataSource());
        assertTrue(NetworkEngineFallback.isOkHttp());
    }

    /**
     * A source's error tells what its loads did: the ones that failed since it last played, each try's time and error, and the number
     * of the server its request went to (R71TW3F4 #1-#13 told none of it)
     */
    @Test
    public void aSourceErrorTellsTheLoadsThatFailedSinceItPlayed() throws Exception {
        // No engine to switch to: OkHttp's next is Cronet, which can't load under Robolectric
        getGlobalPrefs().setIpv6TestEnabled(true);
        setIpv6Working(false);

        try {
            FormatAttempts.onNewVideo(RuntimeEnvironment.getApplication(), "zb6EkKExF_8");
            FormatAttempts.onRequest("rr1---sn-other.googlevideo.com");
            FormatAttempts.onRequest(HOST);
            TestController controller = new TestController(video("zb6EkKExF_8"), "WEB");
            controller.onPlay();
            long now = SystemClock.elapsedRealtime();
            LoadErrors.onLoadError(now - 4_000, now, C.DATA_TYPE_MEDIA, C.TRACK_TYPE_VIDEO, new SocketTimeoutException("timeout"));

            controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN, unableToConnect());

            JSONObject details = mLog.readAll().get(0).getJSONObject("details");
            JSONObject loadError = details.getJSONArray("loadErrors").getJSONObject(0);
            assertEquals("video chunk", loadError.getString("load"));
            assertEquals("timed out", loadError.getString("error"));
            assertEquals(4_000, loadError.getLong("ms"));
            assertEquals(2, details.getInt("hostNumber"));
            assertTrue(details.has("bufferedMs"));
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * WVE7ZKDD #2: SABR refused a rewind with a 403, protection OK, and switch_next_client made TV's poToken again (2.2 s of a 5.3 s
     * reload), reading as a switch. Its player response is fetched again first, with the same poToken; refused again soon, the poToken
     * is made again, and the action says so. The refused request is told, as a SabrError's is.
     */
    @Test
    public void aSabrRefusalAfterItPlayedFetchesThePlayerResponseAgainFirst() throws Exception {
        try {
            TestController controller = new TestController(video("dQw4w9WgXcQ"), "TV");
            controller.mProtocol = PlayerFailure.PROTOCOL_SABR;
            controller.mSwitchedTo = null;
            InvalidResponseCodeException refusal = new InvalidResponseCodeException(403, "Forbidden", Collections.emptyMap(), dataSpec());
            Method onLoadError = SabrRefusedRequest.class.getDeclaredMethod("onLoadError", Throwable.class, String.class, long.class);
            onLoadError.setAccessible(true);
            onLoadError.invoke(null, refusal, "media, video 313, audio 251, selected 313, session 0 (first)", 87_000L);

            controller.onPlay();
            controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN, refusal);
            controller.onPlay();
            controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                    new InvalidResponseCodeException(403, "Forbidden", Collections.emptyMap(), dataSpec()));

            List<JSONObject> events = mLog.readAll();
            assertEquals(Arrays.asList("refetch_player", "reload_video"), getActions(events.get(0)));
            assertEquals(Arrays.asList("reset_potoken:TV", "reload_video"), getActions(events.get(events.size() - 1)));
            assertEquals(1, controller.mSwitches);
            JSONObject details = events.get(0).getJSONObject("details");
            assertEquals("media, video 313, audio 251, selected 313, session 0 (first)", details.getString("sabrRequest"));
            assertEquals(87_000, details.getLong("sabrSessionAgeMs"));
        } finally {
            SabrRefusedRequest.resetForTesting();
        }
    }

    /**
     * Y1D66CNW #1: a start's picture stood still 3.5 s through a tunneled decoder after a restore seek, the device's fourth such freeze,
     * and the fallback heard of none of them. It's over: counted, without a restart (the next player is made without it).
     */
    @Test
    public void aTunneledStartFreezeTurnsTunnelingOffWithoutARestart() throws Exception {
        assertTunnelingOffWithoutARestart(PlaybackHealth.KIND_START_FROZEN, PlayerFailure.create(RuntimeEnvironment.getApplication(),
                PlaybackHealth.KIND_START_FROZEN).detail("clockStill", false));
    }

    /**
     * Paused by the user while the picture stood still (see PlaybackHealth): counted, and not restarted, which would play it
     */
    @Test
    public void aTunneledFreezeEndedByAPauseTurnsTunnelingOffWithoutARestart() throws Exception {
        assertTunnelingOffWithoutARestart(PlaybackHealth.KIND_VIDEO_FROZEN, PlayerFailure.create(RuntimeEnvironment.getApplication(),
                PlaybackHealth.KIND_VIDEO_FROZEN).detail("endedByPause", true));
    }

    /**
     * ZN893J9B #44, #50, #53, #84, #97: a tunneled decoder took 110 buffers after a format pick and showed no frame, and nothing was
     * done. Its picture never came: tunneling off, the engine restarted, as for a freeze of it.
     */
    @Test
    public void noPictureFromATunneledDecoderTurnsTunnelingOff() throws Exception {
        TunnelingFallback.reset(RuntimeEnvironment.getApplication());
        VideoDecoderState.onSample(110, 0, true, null);

        try {
            TestController controller = new TestController(video("31GPth14P88"));
            controller.onPlay();
            PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_NO_VIDEO);

            controller.onHealthFailure(PlaybackHealth.KIND_NO_VIDEO, failure);
            failure.record();

            assertEquals(Arrays.asList("tunneling_off", "restart_engine"), getActions(mLog.readAll().get(0)));
            assertEquals(1, controller.mRestarts.size());
        } finally {
            VideoDecoderState.reset();
            TunnelingFallback.reset(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * ZN893J9B #1, #45, #51, #54: the 4K decoder couldn't be made for want of memory right after a client change, and the video went
     * on as AVC 1080p. Once a video, the decoders are released (an engine restart) and the same format tried again; then AVC.
     */
    @Test
    public void aDecoderWithNoMemoryIsReleasedOnceBeforeAvc() throws Exception {
        TestController controller = new TestController(video("31GPth14P88"), "VISIONOS");
        Exception error = new IllegalStateException("Decoder init failed: OMX.MTK.VIDEO.DECODER.VP9",
                new IllegalStateException("Error 0xfffffff4"));

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_RENDERER, PlayerEventListener.RENDERER_INDEX_VIDEO, error);
        assertEquals(Arrays.asList("release_decoders", "restart_engine"), getActions(getLastEvent()));

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_RENDERER, PlayerEventListener.RENDERER_INDEX_VIDEO, error);
        assertEquals("temp_video_avc", getActions(getLastEvent()).get(0));

        assertFalse(ErrorFixerController.isDecoderOutOfMemory(new IllegalStateException("Decoder init failed",
                new IllegalStateException("Error 0x80001001"))));
        assertFalse(ErrorFixerController.isDecoderOutOfMemory(null));
    }

    /**
     * 7QXAA7J8 #36-#38: 4K VP9 failed to start ("CodecException: start failed"), fell back to AVC with the reload that keeps the
     * decoders, and AVC 1080p failed to start 16 times in 17 s, each time falling back to AVC again. A start that failed is released as
     * no memory is, once a video; AVC that fails so is released once too, before falling back to AVC from it.
     */
    @Test
    public void aDecoderThatFailedToStartIsReleasedAndAvcIsntFallenBackToFromAvc() throws Exception {
        Exception error = new IllegalStateException("Decoder init failed: c2.amlogic.vp9.decoder",
                new IllegalStateException("android.media.MediaCodec$CodecException: start failed"));
        TestController vp9 = new TestController(video("91zgVGZj06o"), "TV");

        vp9.onEngineError(PlayerEventListener.ERROR_TYPE_RENDERER, PlayerEventListener.RENDERER_INDEX_VIDEO, error);
        assertEquals(Arrays.asList("release_decoders", "restart_engine"), getActions(getLastEvent()));
        vp9.onEngineError(PlayerEventListener.ERROR_TYPE_RENDERER, PlayerEventListener.RENDERER_INDEX_VIDEO, error);
        assertEquals("temp_video_avc", getActions(getLastEvent()).get(0));

        MediaTrack track = MediaTrack.forRendererIndex(TrackSelectorManager.RENDERER_INDEX_VIDEO);
        track.format = Format.createVideoSampleFormat("137", MimeTypes.VIDEO_H264, "avc1.640028", 4_000_000, Format.NO_VALUE, 1920, 1080,
                30, null, null);
        FormatItem avc = ExoFormatItem.from(track);
        TestController controller = new TestController(video("91zgVGZj06o"), Collections.singletonList(avc), avc);
        Exception avcError = new IllegalStateException("Decoder init failed: c2.amlogic.avc.decoder",
                new IllegalStateException("android.media.MediaCodec$CodecException: start failed"));

        // The first is the video's memory release; then AVC's own, once
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_RENDERER, PlayerEventListener.RENDERER_INDEX_VIDEO, avcError);
        assertEquals(Arrays.asList("release_decoders", "restart_engine"), getActions(getLastEvent()));
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_RENDERER, PlayerEventListener.RENDERER_INDEX_VIDEO, avcError);
        assertEquals(Arrays.asList("release_decoders", "restart_engine"), getActions(getLastEvent()));
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_RENDERER, PlayerEventListener.RENDERER_INDEX_VIDEO, avcError);
        assertEquals("temp_video_avc", getActions(getLastEvent()).get(0));

        assertTrue(ErrorFixerController.isDecoderUnavailable(avcError));
        assertFalse(ErrorFixerController.isDecoderUnavailable(new IllegalStateException("Decoder init failed",
                new IllegalStateException("Error 0x80001001"))));
    }

    private void assertTunnelingOffWithoutARestart(String kind, PlayerFailure failure) throws Exception {
        TunnelingFallback.reset(RuntimeEnvironment.getApplication());
        VideoDecoderState.onSample(317, -1, true, null);

        try {
            TestController controller = new TestController(video("31GPth14P88"));
            controller.onPlay();

            controller.onHealthFailure(kind, failure);
            failure.record();

            assertEquals(Arrays.asList("tunneling_off"), getActions(mLog.readAll().get(0)));
            assertEquals(0, controller.mRestarts.size());
            assertTrue(TunnelingFallback.isOff(RuntimeEnvironment.getApplication()));
        } finally {
            VideoDecoderState.reset();
            TunnelingFallback.reset(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * 93HXRTB5 #1: 3 stalls of a 4K VP9 lowered the quality, and nothing told whether the connection was too slow for it. Told as a long
     * stall's are.
     */
    @Test
    public void healthStallsTellHowFastTheLoadsCame() throws Exception {
        try {
            playingAt(110_468_000, 8_321);
            TestController controller = new TestController(video("0N4ujc0HJus"), QUALITIES, QUALITIES.get(0));
            controller.onPlay();
            PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_STALLS);

            controller.onHealthFailure(PlaybackHealth.KIND_STALLS, failure);
            failure.record();

            JSONObject event = mLog.readAll().get(0);
            assertEquals(8_321, event.getJSONObject("details").getLong("recentThroughputKbps"));
            assertEquals(Collections.singletonList("lower_quality"), getActions(event));
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * 38SJBX4C #1: a 4K VP9 stalled at 479 kbps and was lowered one size, to 1440p at 8.9 Mbps, still ~18 times the connection; its
     * reload hadn't played 18.4 s in when the user left. Down to what the connection keeps up with, below 720p too (YAPGRCMY #109-#110:
     * stalls at 720p on a line too slow for it were reloaded at 720p), the smallest offered when none fits.
     */
    @Test
    public void healthStallsLowerToWhatTheConnectionKeepsUpWith() throws Exception {
        // The report's: 360p the least, before the minimum was a setting
        getPlayerData().setMinVideoHeight(360);
        assertEquals(480, lowerOnHealthStalls(479).getHeight());
        mLog = PlayerFailureLog.useForTesting(mFolder.newFolder());
        assertEquals(720, lowerOnHealthStalls(2_500).getHeight());
        mLog = PlayerFailureLog.useForTesting(mFolder.newFolder());
        assertEquals(1080, lowerOnHealthStalls(5_000).getHeight());
        mLog = PlayerFailureLog.useForTesting(mFolder.newFolder());
        assertEquals(1440, lowerOnHealthStalls(12_000).getHeight());
    }

    /**
     * KWF356ZZ #8: 720p60 at 2.3 Mbps stalled on 1.5 Mbps, at the 720p floor: no fix. Its own size at a lower frame rate first, then the
     * size down.
     */
    @Test
    public void healthStallsAt720pLowerTheFrameRateThenTheSize() throws Exception {
        // The report's: 360p the least, before the minimum was a setting
        getPlayerData().setMinVideoHeight(360);
        List<FormatItem> formats = Arrays.asList(
                videoFormat("vp09.00.31.08", "video/x-vnd.on2.vp9", 2_300_000, 1280, 720, 60),
                videoFormat("vp09.00.31.08", "video/x-vnd.on2.vp9", 1_400_000, 1280, 720, 30),
                videoFormat("vp09.00.30.08", "video/x-vnd.on2.vp9", 900_000, 854, 480, 30),
                videoFormat("vp09.00.21.08", "video/x-vnd.on2.vp9", 500_000, 640, 360, 30));

        FormatItem slower = lowerOnHealthStalls(1_500, formats);
        assertEquals(720, slower.getHeight());
        assertEquals(30, Math.round(slower.getFrameRate()));

        mLog = PlayerFailureLog.useForTesting(mFolder.newFolder());
        assertEquals(480, lowerOnHealthStalls(1_000, formats).getHeight());

        mLog = PlayerFailureLog.useForTesting(mFolder.newFolder());
        assertEquals(360, lowerOnHealthStalls(200, formats).getHeight());
    }

    /**
     * 2M97DBJ5: 26 stalls lowered 4K VP9 on a slow line, each for its video, and the next video started at 4K again (11 in 45 min).
     * The next videos start no higher than the lowering for 10 minutes, in the codec asked for; not one asked for lower already. On a
     * line far below the format (here 2.5 Mbps of 18), for an hour: the Hisense of B9RHP23Z and HAHBEMM7 was capped no more 22 min on.
     */
    @Test
    public void aLoweringForTheLineCapsTheNextVideosForAWhile() throws Exception {
        FormatItem saved = getPlayerData().getFormat(FormatItem.TYPE_VIDEO);
        getPlayerData().setFormat(ExoFormatItem.fromVideoSpec("3840,2160,60,vp9", false));

        try {
            playingAt(18_000_000, 2_500);
            Video first = video("0N4ujc0HJus");
            TestController controller = new TestController(first, BITRATES, BITRATES.get(0));
            controller.onNewVideo(first);
            controller.onPlay();
            PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_STALLS);
            controller.onHealthFailure(PlaybackHealth.KIND_STALLS, failure);
            assertEquals(720, getPlayerData().getTempVideoFormat().getHeight());

            getPlayerData().setTempVideoFormat(null);
            controller.mVideo = video("jNQXAC9IVRw");
            controller.onNewVideo(controller.mVideo);
            assertEquals(720, getPlayerData().getTempVideoFormat().getHeight());
            assertEquals("vp9", TrackSelectorUtil.codecNameShort(getPlayerData().getTempVideoFormat().getTrack().format.codecs));

            // Asked for lower already: left as asked
            getPlayerData().setTempVideoFormat(null);
            getPlayerData().setFormat(ExoFormatItem.fromVideoSpec("854,480,30,vp9", false));
            controller.mVideo = video("dQw4w9WgXcQ");
            controller.onNewVideo(controller.mVideo);
            assertNull(getPlayerData().getTempVideoFormat());

            // A line far below the format: held past 10 minutes
            getPlayerData().setFormat(ExoFormatItem.fromVideoSpec("3840,2160,60,vp9", false));
            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(11));
            controller.mVideo = video("o8AoTn6F8As");
            controller.onNewVideo(controller.mVideo);
            assertEquals(720, getPlayerData().getTempVideoFormat().getHeight());

            // Over after the hour
            getPlayerData().setTempVideoFormat(null);
            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(50));
            controller.mVideo = video("9bZkp7q19f0");
            controller.onNewVideo(controller.mVideo);
            assertNull(getPlayerData().getTempVideoFormat());
        } finally {
            getPlayerData().setFormat(saved);
            getPlayerData().setTempVideoFormat(null);
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * The Auto preset: stalls lower one size, not to what the line keeps up with, and the next video starts at its best again
     */
    @Test
    public void autoStallsLowerOneSizeForThisVideoOnly() throws Exception {
        FormatItem saved = getPlayerData().getFormat(FormatItem.TYPE_VIDEO);
        getPlayerData().setFormat(FormatItem.VIDEO_AUTO_QUALITY);

        try {
            // 6 Mbps: by the line's speed it would be 1080p (4 Mbps)
            playingAt(18_000_000, 6_000);
            Video first = video("0N4ujc0HJus");
            TestController controller = new TestController(first, BITRATES, BITRATES.get(0));
            controller.onNewVideo(first);
            controller.onPlay();
            PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_STALLS);
            controller.onHealthFailure(PlaybackHealth.KIND_STALLS, failure);
            assertEquals(1440, getPlayerData().getTempVideoFormat().getHeight());
            assertEquals("Buffering: lowered to 1440p", ShadowToast.getTextOfLatestToast());

            getPlayerData().setTempVideoFormat(null);
            controller.mVideo = video("jNQXAC9IVRw");
            controller.onNewVideo(controller.mVideo);
            assertNull(getPlayerData().getTempVideoFormat());
        } finally {
            getPlayerData().setFormat(saved);
            getPlayerData().setTempVideoFormat(null);
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * A smaller format picked on a line too slow is the next videos' cap, except under the Auto preset: each video starts at its best
     */
    @Test
    public void pickOnASlowLine_noCapUnderAuto() throws Exception {
        FormatItem saved = getPlayerData().getFormat(FormatItem.TYPE_VIDEO);

        try {
            for (boolean isAuto : new boolean[] {true, false}) {
                getPlayerData().setFormat(isAuto ? FormatItem.VIDEO_AUTO_QUALITY : ExoFormatItem.fromVideoSpec("3840,2160,60,vp9", true));
                FormatAttempts.end(RuntimeEnvironment.getApplication());
                playingAt(18_000_000, 2_000); // far too slow: by the line's speed, Auto too
                Video first = video("0N4ujc0HJus");
                TestController controller = new TestController(first, BITRATES, BITRATES.get(0));
                controller.onNewVideo(first);
                controller.onPlay();
                stallAgain(controller);
                assertEquals(720, getPlayerData().getTempVideoFormat().getHeight());
                assertTrue(ShadowToast.getTextOfLatestToast(), ShadowToast.getTextOfLatestToast().startsWith("Playing at 720p: the connection"));

                assertEquals(!isAuto, controller.onVideoFormatPicked(BITRATES.get(2)));
                getPlayerData().setTempVideoFormat(null);
                controller.mVideo = video("jNQXAC9IVRw");
                controller.onNewVideo(controller.mVideo);
                assertEquals(isAuto ? -1 : 1080, getPlayerData().getTempVideoFormat() != null ? getPlayerData().getTempVideoFormat().getHeight() : -1);
            }
        } finally {
            getPlayerData().setFormat(saved);
            getPlayerData().setTempVideoFormat(null);
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * As pickOnASlowLine_noCapUnderAuto, by the channel's own format rather than the settings'
     */
    @Test
    public void pickOnASlowLine_byTheChannelsFormat() throws Exception {
        FormatItem saved = getPlayerData().getFormat(FormatItem.TYPE_VIDEO);
        FormatItem uhd = ExoFormatItem.fromVideoSpec("3840,2160,60,vp9", true);

        try {
            for (boolean isAuto : new boolean[] {true, false}) {
                getPlayerData().setFormat(isAuto ? uhd : FormatItem.VIDEO_AUTO_QUALITY);
                setChannelFormat(isAuto ? FormatItem.VIDEO_AUTO_QUALITY : uhd);
                FormatAttempts.end(RuntimeEnvironment.getApplication());
                playingAt(18_000_000, 2_000);
                Video first = video("0N4ujc0HJus");
                TestController controller = new TestController(first, BITRATES, BITRATES.get(0));
                controller.onNewVideo(first);
                PlaybackRules.instance(RuntimeEnvironment.getApplication()).setVideo(first.videoId, "UCone", null);
                controller.onPlay();
                stallAgain(controller);
                assertEquals(720, getPlayerData().getTempVideoFormat().getHeight());
                assertEquals(!isAuto, controller.onVideoFormatPicked(BITRATES.get(2)));

                // Another channel's
                getPlayerData().setFormat(uhd);
                assertEquals(isAuto ? -1 : 1080, getStartHeight(controller, "jNQXAC9IVRw", "UCtwo"));
            }
        } finally {
            setChannelFormat(null);
            getPlayerData().setFormat(saved);
            getPlayerData().setTempVideoFormat(null);
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * The cap of the videos before, 1080p here, and a channel known only with the video's formats: its own format is what's capped
     */
    @Test
    public void lineCap_byTheChannelsFormat() throws Exception {
        FormatItem saved = getPlayerData().getFormat(FormatItem.TYPE_VIDEO);
        FormatItem uhd = ExoFormatItem.fromVideoSpec("3840,2160,60,vp9", true);
        FormatItem hd = ExoFormatItem.fromVideoSpec("1280,720,60,vp9", true);
        getPlayerData().setFormat(uhd);

        try {
            playingAt(18_000_000, 2_000);
            Video first = video("0N4ujc0HJus");
            TestController controller = new TestController(first, BITRATES, BITRATES.get(0));
            controller.onNewVideo(first);
            controller.onPlay();
            stallAgain(controller);
            assertTrue(controller.onVideoFormatPicked(BITRATES.get(2)));

            setChannelFormat(hd);
            assertEquals(-1, getStartHeight(controller, "video1", "UCone"));
            assertEquals(hd, getPlayerData().getFormat(FormatItem.TYPE_VIDEO));
            // Its reload too
            controller.onNewVideo(controller.mVideo);
            controller.onChannelKnown();
            assertNull(getPlayerData().getTempVideoFormat());
            // Nor raised to the settings' format
            assertNull(ReflectionHelpers.getField(controller, "mRaiseTo"));

            setChannelFormat(FormatItem.VIDEO_AUTO_QUALITY);
            assertEquals(-1, getStartHeight(controller, "video2", "UCone"));

            setChannelFormat(uhd);
            assertEquals(1080, getStartHeight(controller, "video3", "UCone"));
            assertEquals("no format of its own", 1080, getStartHeight(controller, "video4", "UCtwo"));

            getPlayerData().setFormat(FormatItem.VIDEO_AUTO_QUALITY);
            assertEquals(1080, getStartHeight(controller, "video5", "UCone"));
            assertEquals(-1, getStartHeight(controller, "video6", "UCtwo"));

            // Not over a pick, nor another limit set meanwhile
            getPlayerData().setFormat(uhd);
            setChannelFormat(hd);
            for (boolean isPick : new boolean[] {true, false}) {
                PlaybackRules.instance(RuntimeEnvironment.getApplication()).onNewVideo(false);
                getPlayerData().setTempVideoFormat(null);
                controller.mVideo = video("video7" + isPick);
                controller.onNewVideo(controller.mVideo);
                assertEquals(1080, getPlayerData().getTempVideoFormat().getHeight());

                if (isPick) {
                    controller.onVideoFormatPicked(BITRATES.get(2));
                } else {
                    ReflectionHelpers.setField(controller, "mVideoFallback", BITRATES.get(2));
                }

                getPlayerData().setTempVideoFormat(BITRATES.get(2));
                PlaybackRules.instance(RuntimeEnvironment.getApplication()).setVideo(controller.mVideo.videoId, "UCone", null);
                controller.onChannelKnown();
                assertEquals(BITRATES.get(2), getPlayerData().getTempVideoFormat());
            }
        } finally {
            setChannelFormat(null);
            getPlayerData().setFormat(saved);
            getPlayerData().setTempVideoFormat(null);
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * EE56: the first formats are empty and don't tell the channel, the retry's do. And played without it, lowered since: that stays.
     */
    @Test
    public void lineCap_theChannelToldByARetry() throws Exception {
        FormatItem saved = getPlayerData().getFormat(FormatItem.TYPE_VIDEO);
        FormatItem hd = ExoFormatItem.fromVideoSpec("1280,720,60,vp9", true);
        getPlayerData().setFormat(ExoFormatItem.fromVideoSpec("3840,2160,60,vp9", true));

        try {
            TestController controller = cappedAt1080p();

            for (FormatItem format : new FormatItem[] {hd, FormatItem.VIDEO_AUTO_QUALITY}) {
                setChannelFormat(format);
                assertEquals(1080, getStartHeight(controller, "video" + format.getHeight(), null));
                assertEquals(-1, retry(controller));
                assertEquals(format, getPlayerData().getFormat(FormatItem.TYPE_VIDEO));
                assertNull(ReflectionHelpers.getField(controller, "mRaiseTo"));
            }

            setChannelFormat(hd);
            assertEquals(1080, getStartHeight(controller, "lowered", null));
            FormatItem lowered = ExoFormatItem.fromVideoSpec("854,480,60,vp9", false);
            getPlayerData().setTempVideoFormat(lowered);
            ReflectionHelpers.setField(controller, "mVideoFallback", lowered);
            ReflectionHelpers.setField(controller, "mLineLimit", lowered);
            assertEquals(480, retry(controller));

            assertEquals(1080, getStartHeight(controller, "picked", null));
            controller.onVideoFormatPicked(BITRATES.get(2));
            getPlayerData().setTempVideoFormat(BITRATES.get(2));
            retry(controller);
            assertEquals(BITRATES.get(2), getPlayerData().getTempVideoFormat());
        } finally {
            setChannelFormat(null);
            getPlayerData().setFormat(saved);
            getPlayerData().setTempVideoFormat(null);
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * EE57: a pick is gone once another video opens. Back in the first one, it's capped and lowered as any. Not while it's reloaded.
     */
    @Test
    public void aPickIsOverOnceAnotherVideoOpens() throws Exception {
        FormatItem saved = getPlayerData().getFormat(FormatItem.TYPE_VIDEO);
        FormatItem uhd = ExoFormatItem.fromVideoSpec("3840,2160,60,vp9", true);

        try {
            getPlayerData().setFormat(uhd);
            TestController controller = cappedAt1080p();
            getPlayerData().setFormat(FormatItem.VIDEO_AUTO_QUALITY);
            setChannelFormat(uhd);
            getStartHeight(controller, "A", "UCone");
            controller.onVideoFormatPicked(BITRATES.get(0));
            getPlayerData().setTempVideoFormat(BITRATES.get(0));

            // Reloaded: still picked
            controller.onNewVideo(controller.mVideo);
            loadsLatelyAt(18_000_000, 2_000);
            stallAgain(controller);
            assertEquals(BITRATES.get(0), getPlayerData().getTempVideoFormat());

            getStartHeight(controller, "B", "UCone");
            loadsLatelyAt(18_000_000, 2_000);
            stallAgain(controller);
            assertEquals(720, getPlayerData().getTempVideoFormat().getHeight());
            assertEquals("capped", 720, getStartHeight(controller, "A", "UCone"));

            // And lowered, with no cap
            ReflectionHelpers.setField(controller, "mLineCap", null);
            LineCaps.forget(RuntimeEnvironment.getApplication());
            getStartHeight(controller, "B", "UCone");
            assertEquals(-1, getStartHeight(controller, "A", "UCone"));
            loadsLatelyAt(18_000_000, 2_000);
            stallAgain(controller);
            assertEquals(720, getPlayerData().getTempVideoFormat().getHeight());
        } finally {
            setChannelFormat(null);
            getPlayerData().setFormat(saved);
            getPlayerData().setTempVideoFormat(null);
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * EE58: capped at 1080p30 by the video before, a preset of 1080p60: up to the video's 60 fps as the line keeps up, which ends the cap
     */
    @Test
    public void aCappedFrameRateGoesBackUpToThePresets() throws Exception {
        FormatItem saved = getPlayerData().getFormat(FormatItem.TYPE_VIDEO);
        FormatItem vp9Slow = videoFormat("vp09.00.41.08", "video/x-vnd.on2.vp9", 4_000_000, 1920, 1080, 30);
        FormatItem vp9 = videoFormat("vp09.00.41.08", "video/x-vnd.on2.vp9", 6_000_000, 1920, 1080, 60);
        FormatItem vp9Hdr = videoFormat("vp09.02.41.10.01.09.16.09.00", "video/x-vnd.on2.vp9", 7_000_000, 1920, 1080, 60);
        FormatItem avcSlow = videoFormat("avc1.640028", "video/avc", 5_000_000, 1920, 1080, 30);
        FormatItem avc = videoFormat("avc1.64002a", "video/avc", 9_000_000, 1920, 1080, 60);
        FormatItem small = videoFormat("vp09.00.31.08", "video/x-vnd.on2.vp9", 2_000_000, 1280, 720, 30);

        try {
            // In the player's order, what plays, what it goes up to
            Object[][] cases = {
                    {Arrays.asList(vp9Hdr, avc, vp9, vp9Slow, small), vp9Slow, vp9},
                    {Arrays.asList(vp9Slow, small), vp9Slow, null},
                    {Arrays.asList(avc, vp9Slow, small), vp9Slow, null},
                    {Arrays.asList(avc, avcSlow), avcSlow, avc},
                    {Arrays.asList(vp9Slow, vp9, small), small, vp9},
                    {Arrays.asList(vp9Slow, small), small, vp9Slow}};

            for (Object[] testCase : cases) {
                getPlayerData().setFormat(ExoFormatItem.fromVideoSpec("1920,1080,60,vp9", true));
                @SuppressWarnings("unchecked") List<FormatItem> formats = (List<FormatItem>) testCase[0];
                FormatItem[] playing = {(FormatItem) testCase[1]};
                TestController controller = new TestController(video("A"), null, playingPlayerStub(formats, playing));
                ReflectionHelpers.setField(controller, "mIsLineCapRestored", true);
                ReflectionHelpers.callInstanceMethod(ErrorFixerController.class, controller, "setLineCap",
                        ReflectionHelpers.ClassParameter.from(FormatItem.class, ExoFormatItem.fromVideoSpec("1920,1080,30,vp9", false)),
                        ReflectionHelpers.ClassParameter.from(String.class, "1920,1080,30,vp9"),
                        ReflectionHelpers.ClassParameter.from(boolean.class, false));
                getStartHeight(controller, "B", "UCtwo");
                assertEquals(30, getPlayerData().getTempVideoFormat().getFrameRate(), 0);

                // A line too slow for it
                org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofSeconds(125));
                loadsLatelyAt(4_000_000, 2_500);
                controller.checkRaise();
                assertEquals(testCase[1], playing[0]);

                loadsLatelyAt(4_000_000, 40_000);
                controller.checkRaise();
                boolean isRaised = testCase[2] != null;
                assertEquals(isRaised ? testCase[2] : testCase[1], playing[0]);
                assertEquals(isRaised, ReflectionHelpers.getField(controller, "mLineCap") == null);
                assertEquals(isRaised, getPlayerData().getTempVideoFormat() == null);
            }
        } finally {
            getPlayerData().setFormat(saved);
            getPlayerData().setTempVideoFormat(null);
            LineCaps.forget(RuntimeEnvironment.getApplication());
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * EE59: what the line did to a video is over once another one opens: back in it, a pick is no cap, it may be raised again, and the
     * user's minimum holds. Not while it's reloaded.
     */
    @Test
    public void aStallIsOverOnceAnotherVideoOpens() throws Exception {
        FormatItem saved = getPlayerData().getFormat(FormatItem.TYPE_VIDEO);
        getPlayerData().setFormat(ExoFormatItem.fromVideoSpec("3840,2160,60,vp9", true));

        try {
            for (boolean isLeft : new boolean[] {false, true}) {
                playingAt(18_000_000, 2_000);
                Video first = video("0N4ujc0HJus");
                TestController controller = new TestController(first, BITRATES, BITRATES.get(0));
                controller.onNewVideo(first);
                controller.onPlay();
                stallAgain(controller);
                ReflectionHelpers.setField(controller, "mIsRaiseBlocked", true);
                ReflectionHelpers.setField(controller, "mBelowMinimumVideoId", first.videoId);
                ReflectionHelpers.setField(controller, "mLineCap", null);
                LineCaps.forget(RuntimeEnvironment.getApplication());

                if (isLeft) {
                    getStartHeight(controller, "B", "UCtwo");
                    assertEquals(-1, getStartHeight(controller, first.videoId, "UCtwo"));
                } else {
                    retry(controller);
                }

                assertEquals(!isLeft, ReflectionHelpers.callInstanceMethod(ErrorFixerController.class, controller, "isBelowMinimumAllowed"));
                assertEquals(!isLeft, controller.onVideoFormatPicked(BITRATES.get(2)));
                getPlayerData().setTempVideoFormat(null);
                ReflectionHelpers.setField(controller, "mFormatPickedVideoId", null);
                loadsLatelyAt(18_000_000, 2_000);
                stallAgain(controller);
                assertEquals(!isLeft, ReflectionHelpers.getField(controller, "mIsRaiseBlocked"));
                ReflectionHelpers.setField(controller, "mLineCap", null);
                LineCaps.forget(RuntimeEnvironment.getApplication());
            }
        } finally {
            getPlayerData().setFormat(saved);
            getPlayerData().setTempVideoFormat(null);
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * After a pick of 1080p on a line too slow for 4K, asked for by the settings
     */
    private TestController cappedAt1080p() throws Exception {
        playingAt(18_000_000, 2_000);
        Video first = video("0N4ujc0HJus");
        TestController controller = new TestController(first, BITRATES, BITRATES.get(0));
        controller.onNewVideo(first);
        controller.onPlay();
        stallAgain(controller);
        assertTrue(controller.onVideoFormatPicked(BITRATES.get(2)));

        return controller;
    }

    /**
     * The same video again, of UCone by its formats
     */
    private int retry(TestController controller) {
        controller.onNewVideo(controller.mVideo);
        PlaybackRules.instance(RuntimeEnvironment.getApplication()).setVideo(controller.mVideo.videoId, "UCone", null);
        controller.onChannelKnown();
        FormatItem limit = getPlayerData().getTempVideoFormat();

        return limit != null ? limit.getHeight() : -1;
    }

    /**
     * Another video opened, its formats come: their channel isn't known before
     *
     * @return of its limit, -1 for none
     */
    private int getStartHeight(TestController controller, String videoId, String channelId) {
        PlaybackRules.instance(RuntimeEnvironment.getApplication()).onNewVideo(false);
        getPlayerData().setTempVideoFormat(null);
        controller.mVideo = video(videoId);
        controller.onNewVideo(controller.mVideo);
        PlaybackRules.instance(RuntimeEnvironment.getApplication()).setVideo(videoId, channelId, null);
        controller.onChannelKnown();
        FormatItem limit = getPlayerData().getTempVideoFormat();

        return limit != null ? limit.getHeight() : -1;
    }

    /**
     * Of UCone, null for none: no video is open then
     */
    private static void setChannelFormat(FormatItem format) {
        PlaybackRules rules = PlaybackRules.instance(RuntimeEnvironment.getApplication());
        rules.onNewVideo(false);
        rules.changeChannelRule("UCone", null, rule -> rule.withVideoFormat(format));
    }

    /**
     * Lowered while it stalls: the Auto preset's one size too
     */
    @Test
    public void autoLowersOneSizeWhileItStalls() throws Exception {
        FormatItem saved = getPlayerData().getFormat(FormatItem.TYPE_VIDEO);
        getPlayerData().setFormat(FormatItem.VIDEO_AUTO_QUALITY);

        try {
            playingAt(18_000_000, 6_000);
            Video first = video("0N4ujc0HJus");
            TestController controller = new TestController(first, BITRATES, BITRATES.get(0));
            controller.onNewVideo(first);
            controller.onPlay();
            FormatAttempts.onPlaying(true);
            FormatAttempts.onBuffering();
            controller.onBuffering();
            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofSeconds(1));
            ReflectionHelpers.callInstanceMethod(ErrorFixerController.class, controller, "checkSlowStall");

            assertEquals(1440, getPlayerData().getTempVideoFormat().getHeight());
            assertEquals("Buffering: lowered to 1440p", ShadowToast.getTextOfLatestToast());
        } finally {
            getPlayerData().setFormat(saved);
            getPlayerData().setTempVideoFormat(null);
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * The Auto preset goes back up as the line keeps up, to the very format it was lowered from. Lowered again soon after: no more.
     */
    @Test
    public void autoGoesBackUpAsTheLineKeepsUp() throws Exception {
        FormatItem saved = getPlayerData().getFormat(FormatItem.TYPE_VIDEO);
        getPlayerData().setFormat(FormatItem.VIDEO_AUTO_QUALITY);
        FormatItem best = videoFormat("vp09.00.51.08", "video/x-vnd.on2.vp9", 18_000_000, 3840, 2160, 60);
        List<FormatItem> formats = Arrays.asList(videoFormat("vp09.00.51.08", "video/x-vnd.on2.vp9", 12_000_000, 3840, 2160, 30), best,
                videoFormat("vp09.00.50.08", "video/x-vnd.on2.vp9", 8_900_000, 2560, 1440, 60),
                videoFormat("vp09.00.41.08", "video/x-vnd.on2.vp9", 4_000_000, 1920, 1080, 60));
        FormatItem[] playing = {best};
        TestController controller = new TestController(video("0N4ujc0HJus"), null, playingPlayerStub(formats, playing));

        try {
            playingAt(18_000_000, 6_000);
            controller.onPlay();
            stallAgain(controller);
            assertEquals(1440, playing[0].getHeight());

            // Too soon, however fast the line
            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofSeconds(110));
            loadsLatelyAt(8_900_000, 40_000);
            controller.checkRaise();
            assertEquals(1440, playing[0].getHeight());

            // 1.5 times its 18 Mbps are needed
            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofSeconds(20));
            loadsLatelyAt(8_900_000, 20_000);
            controller.checkRaise();
            assertEquals(1440, playing[0].getHeight());

            loadsLatelyAt(8_900_000, 40_000);
            controller.checkRaise();
            assertEquals(best, playing[0]);
            assertNull(getPlayerData().getTempVideoFormat());

            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(1));
            loadsLatelyAt(18_000_000, 6_000);
            stallAgain(controller);
            assertEquals(1440, playing[0].getHeight());

            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(10));
            loadsLatelyAt(8_900_000, 40_000);
            controller.checkRaise();
            assertEquals(1440, playing[0].getHeight());
        } finally {
            getPlayerData().setFormat(saved);
            getPlayerData().setTempVideoFormat(null);
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * The same, lowered at once to what a line far too slow keeps up with: a size at a time
     */
    @Test
    public void autoLoweredToTheLineGoesBackUp() throws Exception {
        FormatItem saved = getPlayerData().getFormat(FormatItem.TYPE_VIDEO);
        getPlayerData().setFormat(FormatItem.VIDEO_AUTO_QUALITY);
        FormatItem[] playing = {BITRATES.get(0)};
        TestController controller = new TestController(video("0N4ujc0HJus"), null, playingPlayerStub(BITRATES, playing));

        try {
            playingAt(18_000_000, 2_500);
            controller.onPlay();
            stallAgain(controller);
            assertEquals(720, playing[0].getHeight());

            for (int height : new int[] {1080, 1440, 2160}) {
                org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(3));
                loadsLatelyAt(2_000_000, 40_000);
                controller.checkRaise();
                assertEquals(height, playing[0].getHeight());
            }
        } finally {
            getPlayerData().setFormat(saved);
            getPlayerData().setTempVideoFormat(null);
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * Lowered to a lower frame rate of the same size: back to the one before
     */
    @Test
    public void autoLoweredToALowerFrameRateGoesBackUp() throws Exception {
        FormatItem saved = getPlayerData().getFormat(FormatItem.TYPE_VIDEO);
        int savedMinHeight = getPlayerData().getMinVideoHeight();
        getPlayerData().setFormat(FormatItem.VIDEO_AUTO_QUALITY);
        getPlayerData().setMinVideoHeight(720);
        FormatItem best = videoFormat("vp09.00.40.08", "video/x-vnd.on2.vp9", 6_000_000, 1280, 720, 60);
        FormatItem slower = videoFormat("vp09.00.31.08", "video/x-vnd.on2.vp9", 1_000_000, 1280, 720, 30);
        FormatItem[] playing = {best};
        TestController controller = new TestController(video("0N4ujc0HJus"), null, playingPlayerStub(Arrays.asList(slower, best,
                videoFormat("vp09.00.30.08", "video/x-vnd.on2.vp9", 500_000, 854, 480, 30)), playing));

        try {
            playingAt(18_000_000, 1_200);
            controller.onPlay();
            stallAgain(controller);
            assertEquals(slower, playing[0]);

            // 1.5 times its 6 Mbps are needed
            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(3));
            loadsLatelyAt(1_000_000, 8_000);
            controller.checkRaise();
            assertEquals(slower, playing[0]);

            loadsLatelyAt(1_000_000, 40_000);
            controller.checkRaise();
            assertEquals(best, playing[0]);
            assertNull(getPlayerData().getTempVideoFormat());
        } finally {
            getPlayerData().setFormat(saved);
            getPlayerData().setMinVideoHeight(savedMinHeight);
            getPlayerData().setTempVideoFormat(null);
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * The Auto preset on a line far too slow to play the format at all (see FormatAttempts#isFarTooSlow): to what the line keeps up
     * with at once, and still not for the next video
     */
    @Test
    public void autoFarTooSlowLowersToTheLine() throws Exception {
        FormatItem saved = getPlayerData().getFormat(FormatItem.TYPE_VIDEO);
        getPlayerData().setFormat(FormatItem.VIDEO_AUTO_QUALITY);

        try {
            playingAt(18_000_000, 2_500);
            Video first = video("0N4ujc0HJus");
            TestController controller = new TestController(first, BITRATES, BITRATES.get(0));
            controller.onNewVideo(first);
            controller.onPlay();
            PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_STALLS);
            controller.onHealthFailure(PlaybackHealth.KIND_STALLS, failure);
            assertEquals(720, getPlayerData().getTempVideoFormat().getHeight());

            getPlayerData().setTempVideoFormat(null);
            controller.mVideo = video("jNQXAC9IVRw");
            controller.onNewVideo(controller.mVideo);
            assertNull(getPlayerData().getTempVideoFormat());
        } finally {
            getPlayerData().setFormat(saved);
            getPlayerData().setTempVideoFormat(null);
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * A 4K video went to 360p at its first stall, and played at 4K with no stall once the user put it back. The minimum, 720p by
     * default: never lower than it, the smallest of it when the line keeps up with none.
     */
    @Test
    public void healthStallsLowerNoLowerThanTheMinimum() throws Exception {
        assertEquals(720, lowerOnHealthStalls(479).getHeight());
        mLog = PlayerFailureLog.useForTesting(mFolder.newFolder());
        assertEquals(1080, lowerOnHealthStalls(5_000).getHeight());

        mLog = PlayerFailureLog.useForTesting(mFolder.newFolder());
        getPlayerData().setMinVideoHeight(1080);
        assertEquals(1080, lowerOnHealthStalls(479).getHeight());

        mLog = PlayerFailureLog.useForTesting(mFolder.newFolder());
        getPlayerData().setMinVideoHeight(480);
        assertEquals(480, lowerOnHealthStalls(479).getHeight());
    }

    /**
     * At the minimum: its own size at a lower frame rate, then nothing lower. Above 720p too: 1080p60 goes to 1080p30 with a 1080p
     * minimum.
     */
    @Test
    public void healthStallsAtTheMinimumLowerOnlyTheFrameRate() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                videoFormat("vp09.00.41.08", "video/x-vnd.on2.vp9", 4_000_000, 1920, 1080, 60),
                videoFormat("vp09.00.40.08", "video/x-vnd.on2.vp9", 2_600_000, 1920, 1080, 30),
                videoFormat("vp09.00.31.08", "video/x-vnd.on2.vp9", 2_300_000, 1280, 720, 60),
                videoFormat("vp09.00.31.08", "video/x-vnd.on2.vp9", 1_400_000, 1280, 720, 30),
                videoFormat("vp09.00.30.08", "video/x-vnd.on2.vp9", 900_000, 854, 480, 30));

        FormatItem slower = lowerOnHealthStalls(1_000, formats.subList(2, 5));
        assertEquals(720, slower.getHeight());
        assertEquals(30, Math.round(slower.getFrameRate()));

        mLog = PlayerFailureLog.useForTesting(mFolder.newFolder());
        getPlayerData().setMinVideoHeight(1080);
        slower = lowerOnHealthStalls(1_000, formats);
        assertEquals(1080, slower.getHeight());
        assertEquals(30, Math.round(slower.getFrameRate()));

        // At the minimum's lowest frame rate already: nothing lower
        mLog = PlayerFailureLog.useForTesting(mFolder.newFolder());
        getPlayerData().setMinVideoHeight(PlayerData.MIN_VIDEO_HEIGHT_DEFAULT);
        getPlayerData().setTempVideoFormat(null);

        try {
            playingAt(getBitrateOf(formats.get(3)), 500);
            TestController controller = new TestController(video("0N4ujc0HJus"), formats, formats.get(3));
            controller.onPlay();
            PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_STALLS);

            controller.onHealthFailure(PlaybackHealth.KIND_STALLS, failure);
            failure.record();

            // Told why instead (TT9GX87Y #2): 480p is offered below the minimum
            assertEquals(Collections.singletonList("too_slow_for_minimum"), getActions(mLog.readAll().get(0)));
            assertNull(getPlayerData().getTempVideoFormat());
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * The minimum's YouTube quality, whatever the video's shape: a 4:3 video's 960x720 is 720p, a Short's 720x1280 too
     */
    @Test
    public void healthStallsMeasureTheMinimumAsYouTubeNamesIt() throws Exception {
        List<FormatItem> fourThree = Arrays.asList(
                videoFormat("vp09.00.41.08", "video/x-vnd.on2.vp9", 4_000_000, 1440, 1080),
                videoFormat("vp09.00.31.08", "video/x-vnd.on2.vp9", 2_000_000, 960, 720),
                videoFormat("vp09.00.30.08", "video/x-vnd.on2.vp9", 1_000_000, 640, 480));
        assertEquals(720, lowerOnHealthStalls(479, fourThree).getHeight());

        mLog = PlayerFailureLog.useForTesting(mFolder.newFolder());
        List<FormatItem> portrait = Arrays.asList(
                videoFormat("vp09.00.41.08", "video/x-vnd.on2.vp9", 4_000_000, 1080, 1920),
                videoFormat("vp09.00.31.08", "video/x-vnd.on2.vp9", 2_000_000, 720, 1280),
                videoFormat("vp09.00.30.08", "video/x-vnd.on2.vp9", 1_000_000, 480, 854));
        assertEquals(1280, lowerOnHealthStalls(479, portrait).getHeight());
    }

    /**
     * Frame drops on a video bigger than the display: not lowered to the display's size below the user's minimum
     */
    @Test
    public void framesDroppedOnAVideoBiggerThanTheDisplayStayAtTheMinimum() throws Exception {
        getPlayerData().setMinVideoHeight(1440);
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("3840,2160,60,vp9", false),
                ExoFormatItem.fromVideoSpec("2560,1440,60,vp9", false),
                ExoFormatItem.fromVideoSpec("1920,1080,60,vp9", false));
        List<FormatItem> selected = new ArrayList<>();
        TestController controller = new TestController(video("6J-bqpLI7CQ"), null, speedPlayerStub(formats, formats.get(0), 1, selected));
        controller.mDisplaySize = 1920;
        controller.onPlay();

        dropFrames(controller);

        assertFalse(getActions(mLog.readAll().get(0)).contains("lower_to_display"));
        assertFalse(selected.contains(formats.get(2)));
    }

    /**
     * A lowering for the line caps the next videos (see aLoweringForTheLineCapsTheNextVideosForAWhile): not below a minimum the user
     * raised since
     */
    @Test
    public void aLineCapBelowARaisedMinimumIsOver() throws Exception {
        FormatItem saved = getPlayerData().getFormat(FormatItem.TYPE_VIDEO);
        getPlayerData().setFormat(ExoFormatItem.fromVideoSpec("3840,2160,60,vp9", false));

        try {
            playingAt(18_000_000, 2_500);
            Video first = video("0N4ujc0HJus");
            TestController controller = new TestController(first, BITRATES, BITRATES.get(0));
            controller.onNewVideo(first);
            controller.onPlay();
            PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_STALLS);
            controller.onHealthFailure(PlaybackHealth.KIND_STALLS, failure);
            assertEquals(720, getPlayerData().getTempVideoFormat().getHeight());

            getPlayerData().setTempVideoFormat(null);
            getPlayerData().setMinVideoHeight(1080);
            controller.mVideo = video("jNQXAC9IVRw");
            controller.onNewVideo(controller.mVideo);
            assertNull(getPlayerData().getTempVideoFormat());
        } finally {
            getPlayerData().setFormat(saved);
            getPlayerData().setTempVideoFormat(null);
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    private FormatItem lowerOnHealthStalls(long throughputKbps) throws Exception {
        return lowerOnHealthStalls(throughputKbps, BITRATES);
    }

    private FormatItem lowerOnHealthStalls(long throughputKbps, List<FormatItem> formats) throws Exception {
        try {
            playingAt(getBitrateOf(formats.get(0)), throughputKbps);
            TestController controller = new TestController(video("0N4ujc0HJus"), formats, formats.get(0));
            controller.onPlay();
            PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_STALLS);

            controller.onHealthFailure(PlaybackHealth.KIND_STALLS, failure);
            failure.record();

            assertEquals(Collections.singletonList("lower_quality"), getActions(mLog.readAll().get(0)));

            return getPlayerData().getTempVideoFormat();
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * H6ZWKZTQ #1: a high-bitrate 4K60, 45.3 Mbps on average, stalled 4 times in 2 minutes at 55.5 Mbps, with no fix. What it played
     * then needed more: the throughput is to keep up with the segments loaded lately, 80 Mbps here.
     */
    @Test
    public void healthStallsOnSegmentsAboveTheThroughputLowerTheQuality() throws Exception {
        try {
            playingAt(45_322_000, 55_545);
            // 10 s of the video in 100 MB, loaded at 55.5 Mbps
            FormatAttempts.onLoad(50_000_000, 7_200, true, false, 90_000, 95_000);
            FormatAttempts.onLoad(50_000_000, 7_200, true, false, 95_000, 100_000);

            JSONObject event = failHealthStalls();

            assertEquals(80_000, event.getJSONObject("details").getLong("recentVideoBitrateKbps"));
            assertEquals(Collections.singletonList("lower_quality"), getActions(event));
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * Too little of the video loaded lately to tell its bitrate there: the format's own goes, as before
     */
    @Test
    public void healthStallsOnTooLittleOfTheVideoGoByTheFormatsBitrate() throws Exception {
        try {
            playingAt(45_322_000, 55_545);
            FormatAttempts.onLoad(30_000_000, 4_320, true, false, 90_000, 93_000);

            JSONObject event = failHealthStalls();

            assertTrue(event.getJSONObject("details").isNull("recentVideoBitrateKbps"));
            assertEquals(Collections.emptyList(), getActions(event));
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * A health "stalls" failure of a 4K VP9 playing, recorded
     */
    private JSONObject failHealthStalls() throws Exception {
        TestController controller = new TestController(video("0N4ujc0HJus"), QUALITIES, QUALITIES.get(0));
        controller.onPlay();
        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_STALLS);

        controller.onHealthFailure(PlaybackHealth.KIND_STALLS, failure);
        failure.record();

        return mLog.readAll().get(0);
    }

    /**
     * Z6R2NPPX #6: AV1 1080p was lowered to VP9 720p, the list's first, though AV1 720p was offered: the codec playing
     */
    @Test
    public void theQualityLoweredKeepsTheCodecPlaying() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1920,1080,25,av01", false),
                ExoFormatItem.fromVideoSpec("1280,720,25,vp9", false),
                ExoFormatItem.fromVideoSpec("1280,720,25,av01", false));

        assertEquals(codecOf(formats.get(2)), codecOf(lowerOnRepeatedStall(formats)));
    }

    /**
     * Not offered at the next size down: the one of the fewest bits a second there, not the list's first
     */
    @Test
    public void theQualityLoweredToAnotherCodecIsTheSmallest() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                videoFormat("av01.0.08M.08", "video/av01", 2_352_000, 1920, 1080),
                videoFormat("vp09.00.31.08", "video/x-vnd.on2.vp9", 1_213_000, 1280, 720),
                videoFormat("avc1.4d401f", "video/avc", 900_000, 1280, 720));

        assertEquals(codecOf(formats.get(2)), codecOf(lowerOnRepeatedStall(formats)));
    }

    /**
     * The format of the lowered quality, the limit a repeated stall sets (see ErrorFixerController#lowerVideoQuality)
     */
    private FormatItem lowerOnRepeatedStall(List<FormatItem> formats) throws Exception {
        TestController controller = new TestController(video("uiSWOWttNvo"), formats, formats.get(0));
        controller.onPlay();
        controller.onLongBuffering();
        controller.onPlay();
        controller.onLongBuffering();

        FormatItem lowered = getPlayerData().getTempVideoFormat();
        assertEquals(720, lowered.getHeight());

        return lowered;
    }

    private static String codecOf(FormatItem format) {
        return TrackSelectorUtil.codecNameShort(format.getTrack().format.codecs);
    }

    private static FormatItem videoFormat(String codecs, String mimeType, int bitrate, int width, int height) {
        return videoFormat(codecs, mimeType, bitrate, width, height, 25);
    }

    private static FormatItem videoFormat(String codecs, String mimeType, int bitrate, int width, int height, float frameRate) {
        MediaTrack track = MediaTrack.forRendererIndex(TrackSelectorManager.RENDERER_INDEX_VIDEO);
        track.format = Format.createVideoSampleFormat(null, mimeType, codecs, bitrate, Format.NO_VALUE, width, height, frameRate, null,
                null);

        return ExoFormatItem.from(track);
    }

    private static int getBitrateOf(FormatItem format) {
        return format.getTrack().format.bitrate;
    }

    /**
     * CQHM6BGP #1: a 2-minute silent intro was reported silent from its start. On Opus, heard on the device before, it would have been
     * swapped to AAC and the engine restarted for nothing: left as it is.
     */
    @Test
    public void aSilentStartOfACodecHeardBeforeIsLeftAlone() throws Exception {
        MediaTrack track = MediaTrack.forRendererIndex(TrackSelectorManager.RENDERER_INDEX_AUDIO);
        track.format = Format.createAudioSampleFormat("251", "audio/opus", "opus", 146_000, Format.NO_VALUE, 2, 48_000, null, null, 0,
                "en");
        TestController controller = new TestController(video("j1LaXgDlqZs"), null,
                playerStub(Collections.<String, Object>singletonMap("getAudioFormat", ExoFormatItem.from(track))));
        SoundCodecs.onSound(RuntimeEnvironment.getApplication(), "audio/opus");
        controller.onPlay();
        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_AUDIO_SILENT)
                .detail("silentFromStart", true);

        controller.onHealthFailure(PlaybackHealth.KIND_AUDIO_SILENT, failure);
        failure.record();

        JSONObject event = mLog.readAll().get(0);
        assertEquals(Collections.<String>emptyList(), getActions(event));
        assertTrue(event.getJSONObject("details").has("codecHeardAgoMs"));
        assertEquals(0, controller.mRestarts.size());
    }

    /**
     * Another codec heard: this one's silence may be the device's, AAC is tried as before
     */
    @Test
    public void aSilentStartOfACodecNotHeardPlaysAac() throws Exception {
        MediaTrack track = MediaTrack.forRendererIndex(TrackSelectorManager.RENDERER_INDEX_AUDIO);
        track.format = Format.createAudioSampleFormat("251", "audio/opus", "opus", 146_000, Format.NO_VALUE, 2, 48_000, null, null, 0,
                "en");
        TestController controller = new TestController(video("j1LaXgDlqZs"), null,
                playerStub(Collections.<String, Object>singletonMap("getAudioFormat", ExoFormatItem.from(track))));
        SoundCodecs.onSound(RuntimeEnvironment.getApplication(), "audio/mp4a-latm");
        controller.onPlay();
        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_AUDIO_SILENT)
                .detail("silentFromStart", true);

        controller.onHealthFailure(PlaybackHealth.KIND_AUDIO_SILENT, failure);
        failure.record();

        assertEquals(Arrays.asList("audio_fallback:mp4a", "restart_engine"), getActions(mLog.readAll().get(0)));
    }

    /**
     * D5ZZKPFW #2: the user played VP9 720p30 and set 1.5x, and the speed's swap went to AVC 720p60, listed before AVC 720p30, which
     * dropped 43 of 49 frames. The other codec is one of the frame rate playing, not a higher one, and so is its limit.
     */
    @Test
    public void aFasterSpeedSwapsToTheSameFrameRateNotAHigherOne() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1280,720,30,vp9", false),
                ExoFormatItem.fromVideoSpec("1280,720,60,avc", false),
                ExoFormatItem.fromVideoSpec("1280,720,30,avc", false));
        FrameDropCodecs.add(RuntimeEnvironment.getApplication(), FrameDropCodecs.kindOf("vp9", 720, 30, 1.5f), "-LPIayq78Zw");
        FrameDropCodecs.add(RuntimeEnvironment.getApplication(), FrameDropCodecs.kindOf("vp9", 720, 30, 1.5f), "nnwnqpQ_Gho");
        List<FormatItem> selected = new ArrayList<>();
        TestController controller = new TestController(video("h6fcK_fRYaI"), null,
                speedPlayerStub(formats, formats.get(0), 1.5f, selected));
        FormatAttempts.onNewVideo(RuntimeEnvironment.getApplication(), "h6fcK_fRYaI");

        try {
            controller.onTrackChanged(formats.get(0));

            assertEquals(Collections.singletonList(formats.get(2)), selected);
            FormatItem limit = getPlayerData().getTempVideoFormat();
            assertEquals("avc", codecOf(limit));
            assertEquals(30, Math.round(limit.getFrameRate()));
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * Frames dropped on a codec video after video: its other codec of the same frame rate, not a higher one listed first (twice the
     * frames on a device that dropped them), and its limit of that rate, not 60 fps
     */
    @Test
    public void framesDroppedTryAnotherCodecOfTheSameFrameRate() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1280,720,30,vp9", false),
                ExoFormatItem.fromVideoSpec("1280,720,60,avc", false),
                ExoFormatItem.fromVideoSpec("1280,720,30,avc", false));
        FrameDropCodecs.add(RuntimeEnvironment.getApplication(), FrameDropCodecs.kindOf("vp9", 720, 30, 1), "dTYiGoTAJfI");
        TestController controller = new TestController(video("h6fcK_fRYaI"), formats, formats.get(0));
        controller.onPlay();

        dropFrames(controller);

        assertEquals(Arrays.asList("other_codec:avc", "restart_engine"), getActions(mLog.readAll().get(0)));
        FormatItem limit = getPlayerData().getTempVideoFormat();
        assertEquals("avc", codecOf(limit));
        assertEquals(30, Math.round(limit.getFrameRate()));
    }

    /**
     * MZX5291X, E9VB38VG, 20TP218P: auto-translated subtitles answered 429 (the translation's rate limit), and were off on those videos.
     * The video's own captions instead, in the player that plays; whether a translation was refused is told.
     */
    @Test
    public void aRefusedTranslationShowsTheOriginalSubtitles() throws Exception {
        FormatItem original = ExoFormatItem.fromSubtitleParams("English");
        FormatItem translated = ExoFormatItem.fromSubtitleParams("Spanish*");
        List<FormatItem> set = new ArrayList<>();
        PlaybackView stub = playerStub();
        PlaybackView player = (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(), new Class<?>[]{PlaybackView.class},
                (proxy, method, args) -> {
                    if ("getSubtitleFormat".equals(method.getName())) {
                        return translated;
                    } else if ("getSubtitleFormats".equals(method.getName())) {
                        return Arrays.asList(original, translated);
                    } else if ("setFormat".equals(method.getName())) {
                        set.add((FormatItem) args[0]);
                        return null;
                    }

                    return method.invoke(stub, args);
                });
        TestController controller = new TestController(video("34BTqsu1ph8"), null, player);
        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlayerFailure.KIND_TRACK_LOAD_ERROR);

        controller.onSubtitleLoadError(failure, 429, Uri.parse("https://www.youtube.com/api/timedtext?lang=en&tlang=es"));
        failure.record();

        JSONObject event = mLog.readAll().get(0);
        assertEquals(Collections.singletonList("original_subtitles"), getActions(event));
        assertTrue(event.getJSONObject("details").getBoolean("subtitlesTranslated"));
        assertEquals(Collections.singletonList(original), set);
        assertFalse(getPlayerData().isSubtitlesOffFor("34BTqsu1ph8"));
    }

    /**
     * EQ82C19S: timedtext answered 429 219 times in 23 min, retried every ~5.4 s while the player was ready, till a seek made it fatal.
     * Off for the video when it happens, in the player that plays, kept for the video, and the user told why.
     */
    @Test
    public void aSubtitleServerRefusalTurnsThemOffForTheVideoAtOnce() throws Exception {
        List<FormatItem> set = new ArrayList<>();
        TestController controller = new TestController(video("eXUgFSMAd5U"), null, subtitledPlayerStub(set));
        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlayerFailure.KIND_TRACK_LOAD_ERROR);

        try {
            controller.onSubtitleLoadError(failure, 429, Uri.parse("https://www.youtube.com/api/timedtext?lang=en"));
            failure.record();

            assertEquals(Collections.singletonList("disable_subtitles_for_video"), getActions(mLog.readAll().get(0)));
            assertEquals(Collections.singletonList(FormatItem.SUBTITLE_NONE), set);
            assertTrue(getPlayerData().isSubtitlesOffFor("eXUgFSMAd5U"));
            assertEquals(1, ShadowToast.shownToastCount());
            assertEquals(RuntimeEnvironment.getApplication().getString(R.string.msg_subtitles_off_for_video_reason,
                    "HTTP 429 (www.youtube.com)"),
                    ShadowToast.getTextOfLatestToast());
        } finally {
            getPlayerData().clearSubtitlesOffFor("eXUgFSMAd5U");
        }
    }

    /**
     * EQ82C19S: the subtitles came back (most likely the user's CC button) and failed again. Told once a video.
     */
    @Test
    public void subtitlesTurnedOffForTheVideoAreToldOnce() throws Exception {
        TestController controller = new TestController(video("eXUgFSMAd5U"), null, subtitledPlayerStub(new ArrayList<>()));

        try {
            for (int i = 0; i < 2; i++) {
                PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlayerFailure.KIND_TRACK_LOAD_ERROR);
                controller.onSubtitleLoadError(failure, 503, Uri.parse("https://www.youtube.com/api/timedtext?lang=en"));
                failure.record();
            }

            assertEquals(2, mLog.readAll().size());
            assertEquals(1, ShadowToast.shownToastCount());
        } finally {
            getPlayerData().clearSubtitlesOffFor("eXUgFSMAd5U");
        }
    }

    /**
     * A subtitle renderer's 429 that went fatal: off for the video as before, the user told why in place of the error's text
     */
    @Test
    public void aFatalSubtitleErrorTellsWhyTheyreOff() throws Exception {
        TestController controller = new TestController(video("eXUgFSMAd5U"), null, subtitledPlayerStub(new ArrayList<>()));

        try {
            controller.onEngineError(PlayerEventListener.ERROR_TYPE_RENDERER, PlayerEventListener.RENDERER_INDEX_SUBTITLE,
                    new IOException("Response code: 429"));

            assertEquals(Arrays.asList("disable_subtitles_for_video", "reload_video"), getActions(mLog.readAll().get(0)));
            assertEquals(1, ShadowToast.shownToastCount());
            assertEquals(RuntimeEnvironment.getApplication().getString(R.string.msg_subtitles_off_for_video_reason,
                    "Response code: 429"),
                    ShadowToast.getTextOfLatestToast());
        } finally {
            getPlayerData().clearSubtitlesOffFor("eXUgFSMAd5U");
        }
    }

    /**
     * The source's 429 with the subtitles on: off for the video as before, and told, not turned off without a word
     */
    @Test
    public void aSourceRefusalWithSubtitlesOnTellsWhyTheyreOff() throws Exception {
        TestController controller = new TestController(video("eXUgFSMAd5U"), null, subtitledPlayerStub(new ArrayList<>()));

        try {
            controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                    new IOException("Response code: 429"));

            assertEquals(Arrays.asList("disable_subtitles_for_video", "reload_video"), getActions(mLog.readAll().get(0)));
            assertEquals(1, ShadowToast.shownToastCount());
            assertEquals(RuntimeEnvironment.getApplication().getString(R.string.msg_subtitles_off_for_video_reason,
                    "Response code: 429"),
                    ShadowToast.getTextOfLatestToast());
        } finally {
            getPlayerData().clearSubtitlesOffFor("eXUgFSMAd5U");
        }
    }

    /**
     * An unexpected NPE (SABR's extractor throws one on a subtitle error) with the subtitles on: off for the video only. It turned them
     * off in the settings for good, the subtitles per channel with them.
     */
    @Test
    public void anUnexpectedNpeTurnsTheSubtitlesOffForTheVideoOnly() throws Exception {
        boolean savedPerChannel = getPlayerData().isSubtitlesPerChannelEnabled();
        FormatItem savedFormat = getPlayerData().getFormat(FormatItem.TYPE_SUBTITLE);
        getPlayerData().setSubtitlesPerChannelEnabled(true);
        getPlayerData().setFormat(ExoFormatItem.fromSubtitleParams("en"));
        TestController controller = new TestController(video("eXUgFSMAd5U"), null, subtitledPlayerStub(new ArrayList<>()));

        try {
            controller.onEngineError(PlayerEventListener.ERROR_TYPE_UNEXPECTED, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                    new NullPointerException());

            List<String> actions = getActions(mLog.readAll().get(0));
            assertTrue(actions.toString(), actions.contains("disable_subtitles_for_video"));
            assertTrue(getPlayerData().isSubtitlesOffFor("eXUgFSMAd5U"));
            assertTrue(getPlayerData().isSubtitlesPerChannelEnabled());
            assertEquals("en", getPlayerData().getFormat(FormatItem.TYPE_SUBTITLE).getLanguage());
        } finally {
            getPlayerData().clearSubtitlesOffFor("eXUgFSMAd5U");
            getPlayerData().setSubtitlesPerChannelEnabled(savedPerChannel);
            getPlayerData().setFormat(savedFormat);
        }
    }

    /**
     * The same with the subtitles off: nothing of theirs is changed
     */
    @Test
    public void anUnexpectedNpeWithTheSubtitlesOffLeavesTheirSettings() throws Exception {
        boolean savedPerChannel = getPlayerData().isSubtitlesPerChannelEnabled();
        getPlayerData().setSubtitlesPerChannelEnabled(true);
        TestController controller = new TestController(video("eXUgFSMAd5U"), null, playerStub());

        try {
            controller.onEngineError(PlayerEventListener.ERROR_TYPE_UNEXPECTED, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                    new NullPointerException());

            List<String> actions = getActions(mLog.readAll().get(0));
            assertFalse(actions.toString(), actions.contains("disable_subtitles") || actions.contains("disable_subtitles_for_video"));
            assertFalse(getPlayerData().isSubtitlesOffFor("eXUgFSMAd5U"));
            assertTrue(getPlayerData().isSubtitlesPerChannelEnabled());
        } finally {
            getPlayerData().clearSubtitlesOffFor("eXUgFSMAd5U");
            getPlayerData().setSubtitlesPerChannelEnabled(savedPerChannel);
        }
    }

    /**
     * A stall with the subtitles on and none of theirs loading: not theirs, they stay on. MZX5291X #108-#109 and 2M97DBJ5 (8 times)
     * turned them off in the settings for stalls on a video chunk.
     */
    @Test
    public void aStallWithNoSubtitleLoadingLeavesThemOn() throws Exception {
        TestController controller = new TestController(video("eXUgFSMAd5U"), null, subtitledPlayerStub(new ArrayList<>()));

        controller.onLongBuffering();

        List<String> actions = getActions(mLog.readAll().get(0));
        assertFalse(actions.toString(), actions.contains("disable_subtitles") || actions.contains("disable_subtitles_for_video"));
    }

    /**
     * Their chunk still loading holds the start: off for the video only, and the user told why
     */
    @Test
    public void aStallWithASubtitleLoadingTurnsThemOffForTheVideo() throws Exception {
        List<FormatItem> set = new ArrayList<>();
        TestController controller = new TestController(video("eXUgFSMAd5U"), null, subtitledPlayerStub(set));
        DataSource subtitle = openSubtitleLoad();

        try {
            controller.onLongBuffering();

            assertEquals(Arrays.asList("disable_subtitles_for_video", "reload_video"), getActions(mLog.readAll().get(0)));
            assertTrue(set.contains(FormatItem.SUBTITLE_NONE));
            assertEquals(RuntimeEnvironment.getApplication().getString(R.string.msg_subtitles_off_for_video),
                    ShadowToast.getTextOfLatestToast());
        } finally {
            subtitle.close();
            getPlayerData().clearSubtitlesOffFor("eXUgFSMAd5U");
        }
    }

    /**
     * A subtitle chunk's request, opened as the player's load opens it (see LoadsInFlight#track): in flight till it's closed
     */
    private static DataSource openSubtitleLoad() throws IOException {
        DataSpec spec = new DataSpec(Uri.parse("https://www.youtube.com/api/timedtext"));
        Chunk chunk = new Chunk(new BlankDataSource(), spec, C.DATA_TYPE_MEDIA,
                Format.createTextSampleFormat("en", MimeTypes.TEXT_VTT, 0, "en"), C.SELECTION_REASON_UNKNOWN, null, 0, 5_000_000) {
            @Override
            public void cancelLoad() {
            }

            @Override
            public void load() {
            }
        };
        DataSource source = LoadsInFlight.track(new BlankDataSource());
        Loader.setCurrentLoad(chunk, Thread.currentThread());

        try {
            source.open(spec);
        } finally {
            Loader.setCurrentLoad(null, null);
        }

        return source;
    }

    /**
     * Opens to nothing
     */
    private static final class BlankDataSource implements DataSource {
        @Nullable
        private Uri mUri;

        @Override
        public void addTransferListener(TransferListener transferListener) {
        }

        @Override
        public long open(DataSpec dataSpec) {
            mUri = dataSpec.uri;
            return C.LENGTH_UNSET;
        }

        @Override
        public int read(byte[] buffer, int offset, int readLength) {
            return C.RESULT_END_OF_INPUT;
        }

        @Nullable
        @Override
        public Uri getUri() {
            return mUri;
        }

        @Override
        public Map<String, List<String>> getResponseHeaders() {
            return Collections.emptyMap();
        }

        @Override
        public void close() {
        }
    }

    /**
     * With the subtitles on: the formats it's told to play go to set
     */
    private static PlaybackView subtitledPlayerStub(List<FormatItem> set) {
        PlaybackView stub = playerStub();
        FormatItem subtitles = ExoFormatItem.fromSubtitleParams("en");

        return (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(), new Class<?>[]{PlaybackView.class},
                (proxy, method, args) -> {
                    if ("getSubtitleFormat".equals(method.getName())) {
                        return subtitles;
                    } else if ("setFormat".equals(method.getName())) {
                        set.add((FormatItem) args[0]);
                        return null;
                    }

                    return method.invoke(stub, args);
                });
    }

    /**
     * EQ82C19S: the user picked VP9 720p25 in the quality menu, and #20's reload put back #5's other_codec limit: AVC 720p50, 135 frames
     * dropped in 15 min. The user's pick drops the fixer's video fallback for the video, and its reload keeps the pick.
     */
    @Test
    public void theUsersQualityPickDropsTheFixersVideoFallback() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1920,1080,50,av01", false),
                ExoFormatItem.fromVideoSpec("1920,1080,50,vp9", false));
        droppedFramesBefore("av01", "1YKvmLD3QW4");
        Video video = video("EOIkoWmVRBs");
        TestController controller = new TestController(video, formats, formats.get(0));

        try {
            controller.onNewVideo(video);
            controller.onPlay();
            dropFrames(controller);
            // A reload clears the temp formats, and the fallback is put back (see ErrorFixerController#reapplyDecoderErrorFallback)
            getPlayerData().setTempVideoFormat(null);
            controller.onNewVideo(video);
            assertEquals("vp9", codecOf(getPlayerData().getTempVideoFormat()));

            controller.onVideoFormatPicked();
            getPlayerData().setTempVideoFormat(null);
            controller.onNewVideo(video);

            assertEquals(null, getPlayerData().getTempVideoFormat());
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * The AAC put in after a failure stays for the video's reloads, till the user picks an audio format. A new failure puts it in again.
     */
    @Test
    public void theUsersAudioPickDropsTheFallback() throws Exception {
        Video video = video("EOIkoWmVRBs");
        TestController controller = new TestController(video, Collections.emptyList(), null);
        Format opus = Format.createAudioSampleFormat("251", MimeTypes.AUDIO_OPUS, "opus", 140_000, Format.NO_VALUE, 2, 48_000, null, null, 0, "en");

        try {
            controller.onNewVideo(video);

            for (int i = 0; i < 2; i++) {
                Object fallback = ReflectionHelpers.callInstanceMethod(ErrorFixerController.class, controller, "applyAudioFallback",
                        ReflectionHelpers.ClassParameter.from(Format.class, opus));
                assertTrue(fallback != null);
                getPlayerData().setTempAudioFormat(null);
                controller.onNewVideo(video);
                assertEquals(fallback, getPlayerData().getTempAudioFormat());

                controller.onAudioFormatPicked();
                getPlayerData().setTempAudioFormat(null); // e.g. Automatic
                controller.onNewVideo(video);
                assertEquals(null, getPlayerData().getTempAudioFormat());
            }
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * The user's pick at 1.5x isn't swapped for the speed when its tracks are told again (e.g. by its reload, see applySpeedCodec)
     */
    @Test
    public void theUsersQualityPickIsntSwappedForTheSpeed() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1920,1080,50,av01", false),
                ExoFormatItem.fromVideoSpec("1920,1080,50,vp9", false));
        droppedFramesBefore("av01", "-LPIayq78Zw", 1.5f);
        droppedFramesBefore("av01", "nnwnqpQ_Gho", 1.5f);
        List<FormatItem> selected = new ArrayList<>();
        TestController controller = new TestController(video("EOIkoWmVRBs"), null,
                speedPlayerStub(formats, formats.get(0), 1.5f, selected));
        FormatAttempts.onNewVideo(RuntimeEnvironment.getApplication(), "EOIkoWmVRBs");

        try {
            controller.onVideoFormatPicked();
            controller.onTrackChanged(formats.get(0));

            assertEquals(Collections.emptyList(), selected);
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * SQYN4WQX #3: a live stream stood at 1:25:59.9 of a 2:33:09 timeline, at a "head" its server told far behind the end, for 18 min with
     * no fix. Sent to the end of its window, where a stream still live has its media.
     */
    @Test
    public void aLiveStallAtAHeadFarBehindTheEndIsSentToTheEnd() throws Exception {
        Video live = video("SQYN4WQXl1v");
        live.isLive = true;
        List<Long> sought = new ArrayList<>();
        TestController controller = new TestController(live, null, farBehindLivePlayerStub(sought));
        controller.onPlay();

        stallAtHead(controller);

        assertEquals(Collections.singletonList("seek_live_end"), getActions(mLog.readAll().get(0)));
        assertEquals(Collections.singletonList(liveEndMs()), sought);
        assertEquals(0, controller.mReloads.size());
        assertEquals(0, ShadowToast.shownToastCount());
    }

    /**
     * Live stream buffer of 2 s: sent to 2 s behind the end of its window
     */
    @Test
    public void aLiveStallAtAHeadFarBehindTheEndIsSentToTheChosenBuffer() throws Exception {
        int savedBufferMs = getTweaks().getLiveBufferMs();
        getTweaks().setLiveBufferMs(2_000);

        try {
            Video live = video("SQYN4WQXl1v");
            live.isLive = true;
            List<Long> sought = new ArrayList<>();
            TestController controller = new TestController(live, null, farBehindLivePlayerStub(sought));
            controller.onPlay();

            stallAtHead(controller);

            assertEquals(Collections.singletonList(9_189_000L - 2_000), sought);
        } finally {
            getTweaks().setLiveBufferMs(savedBufferMs);
        }
    }

    /**
     * Live stream buffer of 30 s, a 10 min window: played 30 s behind, a stall there waiting for the next segment is the head's, held
     * in place. It was taken for a stand far behind (past 30 s): sent to the end, or its formats fetched again.
     */
    @Test
    public void aLiveStallAtTheHeadOfAThirtySecondBufferWaitsInPlace() throws Exception {
        int savedBufferMs = getTweaks().getLiveBufferMs();
        getTweaks().setLiveBufferMs(30_000);

        try {
            Video live = video("pfsI290BV4U");
            live.isLive = true;
            List<Long> sought = new ArrayList<>();
            TestController controller = new TestController(live, null, livePlayerStub(atMs(600_000 - 32_000, 600_000), sought));
            controller.onPlay();

            stallAtHead(controller);

            assertEquals(Collections.emptyList(), sought);
            assertEquals(0, controller.mReloads.size());
            assertTrue(mLog.readAll().isEmpty());
            assertEquals(RuntimeEnvironment.getApplication().getString(R.string.msg_live_head_wait), ShadowToast.getTextOfLatestToast());
        } finally {
            getTweaks().setLiveBufferMs(savedBufferMs);
        }
    }

    /**
     * Live stream buffer of 30 s: a stand far behind the end (SQYN4WQX's) is still sent to 30 s behind it
     */
    @Test
    public void aLiveStallFarBehindWithAThirtySecondBufferIsStillSentToItsBuffer() throws Exception {
        int savedBufferMs = getTweaks().getLiveBufferMs();
        getTweaks().setLiveBufferMs(30_000);

        try {
            Video live = video("SQYN4WQXl1v");
            live.isLive = true;
            List<Long> sought = new ArrayList<>();
            TestController controller = new TestController(live, null, farBehindLivePlayerStub(sought));
            controller.onPlay();

            stallAtHead(controller);

            assertEquals(Collections.singletonList("seek_live_end"), getActions(mLog.readAll().get(0)));
            assertEquals(Collections.singletonList(9_189_000L - 30_000), sought);
        } finally {
            getTweaks().setLiveBufferMs(savedBufferMs);
        }
    }

    /**
     * Sent to the end, it stood as far behind: its formats fetched again and reloaded. Far behind after that too, the gap is the
     * stream's own: it waits in place, not sought, refetched and reloaded every stall (as GWS5HG2H's reloads went round).
     */
    @Test
    public void aLiveStreamIsSentToTheEndOncePerVideo() throws Exception {
        Video live = video("SQYN4WQXl1v");
        live.isLive = true;
        List<Long> sought = new ArrayList<>();
        TestController controller = new TestController(live, null, farBehindLivePlayerStub(sought));

        try {
            controller.onNewVideo(live);
            controller.onPlay();

            stallAtHead(controller);
            // The seek's buffering, as far behind
            controller.onSeekEnd();
            stallAtHead(controller);
            // The reload's
            controller.onNewVideo(live);
            stallAtHead(controller);

            List<JSONObject> events = mLog.readAll();
            assertEquals(2, events.size());
            assertEquals(Collections.singletonList("seek_live_end"), getActions(events.get(0)));
            assertEquals(Arrays.asList("refetch_formats", "reload_video"), getActions(events.get(1)));
            assertEquals(1, sought.size());
            assertEquals(1, controller.mReloads.size());
            assertEquals(RuntimeEnvironment.getApplication().getString(R.string.msg_live_head_wait), ShadowToast.getTextOfLatestToast());

            // Held as the head's stand (see holdLiveHeadStand): recorded once it plays
            controller.onPlay();

            assertEquals(Collections.singletonList("live_head_wait"), getActions(mLog.readAll().get(2)));
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * SQYN4WQX #3's clock stood still, ready with 1 frame, at the far "head": sent to the end, as its stall is
     */
    @Test
    public void aLiveClockStillAtAHeadFarBehindTheEndIsSentToTheEnd() throws Exception {
        Video live = video("SQYN4WQXl1v");
        live.isLive = true;
        List<Long> sought = new ArrayList<>();
        TestController controller = new TestController(live, null, farBehindLivePlayerStub(sought));
        controller.onPlay();
        LiveHeadWaits.onWait(C.TRACK_TYPE_VIDEO, 5_000);

        stillLiveClock(controller);

        assertEquals(Collections.singletonList("seek_live_end"), getActions(mLog.readAll().get(0)));
        assertEquals(Collections.singletonList(liveEndMs()), sought);
    }

    /**
     * Its seek to the end spent (sought, refetched and reloaded), a clock that stands still at the far "head" isn't sent there again
     */
    @Test
    public void aLiveClockStillAfterTheEndsSeekWasSpentIsLeftToWait() throws Exception {
        Video live = video("SQYN4WQXl1v");
        live.isLive = true;
        List<Long> sought = new ArrayList<>();
        TestController controller = new TestController(live, null, farBehindLivePlayerStub(sought));

        try {
            controller.onNewVideo(live);
            controller.onPlay();
            stallAtHead(controller);
            controller.onSeekEnd();
            stallAtHead(controller);
            controller.onNewVideo(live);
            controller.onPlay();
            LiveHeadWaits.onWait(C.TRACK_TYPE_VIDEO, 5_000);

            stillLiveClock(controller);

            List<JSONObject> events = mLog.readAll();
            assertEquals(3, events.size());
            // The stall the reload answered is written after the freeze: the freeze is found by its kind, not its place
            JSONObject frozen = null;

            for (JSONObject event : events) {
                if (PlaybackHealth.KIND_VIDEO_FROZEN.equals(event.optString("kind"))) {
                    frozen = event;
                }
            }

            assertTrue(frozen != null);
            assertEquals(Collections.emptyList(), getActions(frozen));
            assertEquals(1, sought.size());
            assertEquals(1, controller.mReloads.size());
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * Closed and opened again, the same live stream is another viewing: its end is sought again first
     */
    @Test
    public void aLiveStreamOpenedAgainIsSentToTheEndAgain() throws Exception {
        Video live = video("SQYN4WQXl1v");
        live.isLive = true;
        List<Long> sought = new ArrayList<>();
        TestController controller = new TestController(live, null, farBehindLivePlayerStub(sought));

        try {
            controller.onNewVideo(live);
            controller.onPlay();
            stallAtHead(controller);
            controller.onSeekEnd();
            stallAtHead(controller);

            controller.onFinish();
            controller.onNewVideo(live);
            controller.onPlay();
            stallAtHead(controller);

            List<JSONObject> events = mLog.readAll();
            assertEquals(Collections.singletonList("seek_live_end"), getActions(events.get(events.size() - 1)));
            assertEquals(2, sought.size());
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * Back from another video, past the minute a seek to the end is told sought in (see applyLiveEndSeek): sought again first
     */
    @Test
    public void aLiveStreamComeBackToFromAnotherVideoIsSentToTheEndAgain() throws Exception {
        Video live = video("SQYN4WQXl1v");
        live.isLive = true;
        List<Long> sought = new ArrayList<>();
        TestController controller = new TestController(live, null, farBehindLivePlayerStub(sought));

        try {
            controller.onNewVideo(live);
            controller.onPlay();
            stallAtHead(controller);
            controller.onSeekEnd();
            stallAtHead(controller);

            Video other = video("dQw4w9WgXcQ");
            controller.onNewVideo(other);
            controller.mVideo = other;
            controller.onNewVideo(live);
            controller.mVideo = live;
            org.robolectric.shadows.ShadowSystemClock.advanceBy(61, java.util.concurrent.TimeUnit.SECONDS);
            controller.onPlay();
            stallAtHead(controller);

            List<JSONObject> events = mLog.readAll();
            assertEquals(Collections.singletonList("seek_live_end"), getActions(events.get(events.size() - 1)));
            assertEquals(2, sought.size());
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * SQYN4WQX #3: at 1:25:59.9 of a 2:33:09 timeline. The positions it's sent to go to sought.
     */
    private static PlaybackView farBehindLivePlayerStub(List<Long> sought) {
        return livePlayerStub(atMs(5_159_900, 9_189_000), sought);
    }

    private static PlaybackView livePlayerStub(Map<String, Object> state, List<Long> sought) {
        PlaybackView stub = playerStub(state);

        return (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(), new Class<?>[]{PlaybackView.class},
                (proxy, method, args) -> {
                    if ("setPositionMs".equals(method.getName())) {
                        sought.add((Long) args[0]);
                        return null;
                    }

                    return method.invoke(stub, args);
                });
    }

    /**
     * The end of farBehindLivePlayerStub's window, less the live buffer (see LiveEdge)
     */
    private static long liveEndMs() {
        return 9_189_000 - LiveEdge.getBufferMs(getTweaks().getLiveBufferMs(), 9_189_000);
    }

    /**
     * It buffers, its server telling of a wait for the head, and its stall is called
     */
    private static void stallAtHead(TestController controller) {
        LiveHeadWaits.onWait(C.TRACK_TYPE_VIDEO, 5_000);
        controller.onBuffering();
        controller.onLongBuffering();
    }

    /**
     * Its picture and clock stood still a minute, recorded after the fix
     */
    private static void stillLiveClock(TestController controller) {
        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_VIDEO_FROZEN)
                .detail("clockStill", true)
                .detail("frozenMs", 60_000L);
        controller.onHealthFailure(PlaybackHealth.KIND_VIDEO_FROZEN, failure);
        failure.record();
    }

    /**
     * Each of RFH1606Q's 9 ends froze the picture 20 s before the stall was called. Buffering near its end with its server telling of
     * waits for the head, a live stream's end is checked at once, before a stall.
     */
    @Test
    public void aLiveStreamBufferingNearItsEndAtItsHeadIsCheckedAtOnce() throws Exception {
        Video live = video("pfsI290BV4U");
        live.isLive = true;
        TestController controller = new TestController(live, null, playerStub(atMs(3_601_200, 3_626_700)));
        controller.onPlay();
        LiveHeadWaits.onWait(C.TRACK_TYPE_VIDEO, 5_000);

        controller.onBuffering();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));

        assertEquals(1, controller.mMetadataLoads);
        assertTrue(mLog.readAll().isEmpty());

        controller.mOnMetadata.onMetadata(metadata(false));

        assertEquals(1, controller.mPlayEnds);
        assertEquals(true, live.isLiveEnd);
    }

    /**
     * RFH1606Q #109: the metadata said it ended at the 20 s stall, after the media stopped. A check as it buffered doesn't put the stall's
     * own off a minute; that one is the minute's.
     */
    @Test
    public void aCheckAsItBuffersLeavesTheStallItsOwnCheck() throws Exception {
        Video live = video("pfsI290BV4U");
        live.isLive = true;
        TestController controller = new TestController(live, null, playerStub(atMs(3_601_200, 3_626_700)));
        controller.onPlay();
        LiveHeadWaits.onWait(C.TRACK_TYPE_VIDEO, 5_000);
        controller.onBuffering();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        assertEquals(1, controller.mMetadataLoads);
        controller.mOnMetadata.onMetadata(metadata(true));

        controller.onLongBuffering();

        assertEquals(2, controller.mMetadataLoads);

        controller.onLongBuffering();

        assertEquals(2, controller.mMetadataLoads);

        // The stall at the head is held (see holdLiveHeadStand): recorded once it plays
        controller.onPlay();

        assertEquals(Arrays.asList("live_end_check", "live_head_wait"), getActions(mLog.readAll().get(0)));
    }

    /**
     * The live end's metadata is a load of its own (see ErrorFixerController#loadMetadata): the player closed, it's dropped
     */
    @Test
    public void theLiveEndsMetadataLoadIsDroppedWhenThePlayerCloses() throws Exception {
        TestController controller = new TestController(video("pfsI290BV4U"));
        Disposable load = Disposables.empty();
        Field field = ErrorFixerController.class.getDeclaredField("mLiveEndMetadataAction");
        field.setAccessible(true);
        field.set(controller, load);

        controller.onFinish();

        assertTrue(load.isDisposed());
    }

    /**
     * N888ND4C #25-#36: TV and TV_DOWNGRADED said the video isn't available in the country, then WEB's poToken couldn't reach
     * www.google.com, and the user saw that stack trace, 20 failures over 6 opens. A client that couldn't connect answered nothing: the
     * others' why is shown, not a network wait. Tried again in 30 s: the one that didn't answer may play it.
     */
    @Test
    public void unplayableOnEveryClientThatAnsweredIsUnplayable() throws Exception {
        ClientAttempts.clear("geoBlocked");
        ClientAttempts.record("geoBlocked", ClientAttempts.Attempt.unplayable("TV", "UNPLAYABLE",
                "The uploader has not made this video available in your country"));
        ClientAttempts.record("geoBlocked", ClientAttempts.Attempt.unplayable("TV_DOWNGRADED", "UNPLAYABLE",
                "The uploader has not made this video available in your country"));
        IllegalStateException poTokenError = new IllegalStateException(
                "Interrupted OkHttp request to https://www.google.com/js/th/botguard.js", new ConnectException("ECONNREFUSED"));
        ClientAttempts.record("geoBlocked", ClientAttempts.Attempt.exception("WEB", poTokenError));
        TestController controller = new TestController(video("geoBlocked"));

        try {
            controller.runFormatErrorAction(poTokenError);

            JSONObject event = mLog.readAll().get(0);
            assertEquals("unplayable", event.getString("kind"));
            assertEquals("The uploader has not made this video available in your country",
                    event.getJSONObject("playability").getString("reason"));
            assertEquals(Collections.singletonList("reload_video_30s"), getActions(event));
        } finally {
            ClientAttempts.clear("geoBlocked");
        }
    }

    /**
     * A client got an answer: the network is up, and only the poToken's request couldn't connect. Tried again, not a network wait.
     */
    @Test
    public void aPoTokenRequestThatCouldntConnectAfterAnAnswerIsntTheNetworks() throws Exception {
        ClientAttempts.clear("answered");
        ClientAttempts.record("answered", ClientAttempts.Attempt.http("TV", 403));
        IllegalStateException poTokenError = new IllegalStateException(
                "Interrupted OkHttp request to https://www.google.com/js/th/botguard.js", new ConnectException("ECONNREFUSED"));
        ClientAttempts.record("answered", ClientAttempts.Attempt.exception("WEB", poTokenError));
        TestController controller = new TestController(video("answered"));

        try {
            controller.runFormatErrorAction(poTokenError);

            assertEquals(Collections.singletonList("reload_video"), getActions(mLog.readAll().get(0)));
        } finally {
            ClientAttempts.clear("answered");
        }
    }

    /**
     * 6BX0H5B1 #109: "This live stream recording is not available" on 9 clients, ERROR on WEB_EMBED and GEO, and all 11 were asked again
     * every 30 s. Every client tried answered it can't be played, or it's gone: it won't play in 30 s either, it stays with its why.
     */
    @Test
    public void unplayableOrGoneOnEveryClientIsntTriedAgain() throws Exception {
        ClientAttempts.clear("recording");
        ClientAttempts.record("recording", ClientAttempts.Attempt.unplayable("TV", "UNPLAYABLE",
                "This live stream recording is not available."));
        ClientAttempts.record("recording", ClientAttempts.Attempt.unplayable("TV_DOWNGRADED", "UNPLAYABLE",
                "This live stream recording is not available."));
        ClientAttempts.record("recording", ClientAttempts.Attempt.unplayable("WEB_EMBED", "ERROR", "Video unavailable"));
        TestController controller = new TestController(video("recording"));

        try {
            controller.runFormatErrorAction(new IllegalStateException("fromNullable result is null"));

            JSONObject event = mLog.readAll().get(0);
            assertEquals("unplayable", event.getString("kind"));
            assertEquals(Collections.singletonList("unplayable_stay"), getActions(event));
            assertEquals(0, controller.mReloads.size());
        } finally {
            ClientAttempts.clear("recording");
        }
    }

    /**
     * 5P95ZQRE #1: a new process's first AudioTrack, refused in the boot GCGHXXNM's were, none built since. The device's at its first
     * refusal: no reload refused the same 1.7-1.9 s later before the user was told.
     */
    @Test
    public void anAudioTrackRefusedAfterARefusalThisBootIsTheDevicesAtOnce() throws Exception {
        audioTracksSinceBoot("resetForTesting");
        AudioTracksSinceBoot.init(RuntimeEnvironment.getApplication());

        try {
            // One refused before, this boot, and this one: counted before the player is told of it (see AudioTrackCounts#onFailed)
            audioTracksSinceBoot("onFailed");
            audioTracksSinceBoot("onFailed");
            TestController controller = new TestController(video("QQQQmXXTm1g"));

            controller.onEngineError(PlayerEventListener.ERROR_TYPE_RENDERER, PlayerEventListener.RENDERER_INDEX_AUDIO,
                    new AudioSink.InitializationException(0, 44_100, 12, 56_720));

            JSONObject event = mLog.readAll().get(0);
            assertEquals(Arrays.asList("device_audio_refused", "audio_check_2s"), getActions(event));
            assertEquals("boot", event.getJSONObject("details").getString("deviceAudioRefusal"));
            assertEquals(Collections.emptyList(), controller.mReloads);
            assertEquals(Collections.emptyList(), controller.mRestarts);
            // To restart the device, once
            assertEquals(1, ShadowToast.shownToastCount());
            assertEquals(RuntimeEnvironment.getApplication().getString(R.string.msg_device_refuses_audio),
                    ShadowToast.getTextOfLatestToast());
        } finally {
            audioTracksSinceBoot("resetForTesting");
        }
    }

    /**
     * The same with the app's own silence held (see AudioKeepAlive): it may be what there was no room beside. Reloaded without it
     * first; refused again, it's the device's.
     */
    @Test
    public void anAudioTrackRefusedBesideTheSilenceIsReloadedWithoutItFirst() throws Exception {
        audioTracksSinceBoot("resetForTesting");
        AudioTracksSinceBoot.init(RuntimeEnvironment.getApplication());
        AudioKeepAliveTest.holdSilence();

        try {
            audioTracksSinceBoot("onFailed");
            audioTracksSinceBoot("onFailed");
            TestController controller = new TestController(video("QQQQmXXTm1g"));

            controller.onEngineError(PlayerEventListener.ERROR_TYPE_RENDERER, PlayerEventListener.RENDERER_INDEX_AUDIO,
                    new AudioSink.InitializationException(0, 44_100, 12, 56_720));

            assertFalse(AudioKeepAlive.isPlaying());
            assertEquals(Arrays.asList("audio_reload", "reload_video"), getActions(mLog.readAll().get(0)));
            assertEquals(0, ShadowToast.shownToastCount());

            controller.onEngineError(PlayerEventListener.ERROR_TYPE_RENDERER, PlayerEventListener.RENDERER_INDEX_AUDIO,
                    new AudioSink.InitializationException(0, 44_100, 12, 56_720));

            assertTrue(getActions(mLog.readAll().get(1)).toString(), getActions(mLog.readAll().get(1)).contains("device_audio_refused"));
            assertEquals(1, ShadowToast.shownToastCount());
        } finally {
            AudioKeepAliveTest.letGoSilence();
            audioTracksSinceBoot("resetForTesting");
        }
    }

    /**
     * One of AudioTracksSinceBoot's own, package-private (see AudioTracksSinceBootTest): e.g. "onFailed", a track the device refused
     * past the retries
     */
    private static void audioTracksSinceBoot(String methodName) throws Exception {
        Method method = AudioTracksSinceBoot.class.getDeclaredMethod(methodName);
        method.setAccessible(true);
        method.invoke(null);
    }

    /**
     * AX3FKJJ1 #1: OMX.amlogic.vp9.decoder.awesome2 took 35 buffers and showed nothing in 20 s, while the player held its loading. A
     * reload keeps the decoders, only flushed: the engine is restarted instead, which releases them.
     */
    @Test
    public void aVideoDecoderThatTakesInputAndShowsNothingRestartsTheEngine() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1920,1080,30,vp9", false),
                ExoFormatItem.fromVideoSpec("1920,1080,30,avc", false));
        Video video = video("Qc7_zRjH808");
        TestController controller = new TestController(video, formats, formats.get(0));

        try {
            controller.onNewVideo(video);
            controller.onPlay();
            videoDecoderStuck();

            controller.onLongBuffering();

            assertEquals(Collections.singletonList("restart_engine"), getActions(mLog.readAll().get(0)));
            assertEquals(1, controller.mRestarts.size());
            assertEquals(0, controller.mReloads.size());
        } finally {
            clearVideoDecoderState();
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * Stuck the same way after that restart: the other codec of the size and frame rate, for this video (AX3FKJJ1: avc1 1080p30 was
     * offered)
     */
    @Test
    public void aVideoDecoderStuckAgainAfterItsRestartPlaysTheOtherCodec() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1920,1080,30,vp9", false),
                ExoFormatItem.fromVideoSpec("1920,1080,30,avc", false));
        Video video = video("Qc7_zRjH808");
        TestController controller = new TestController(video, formats, formats.get(0));

        try {
            controller.onNewVideo(video);
            controller.onPlay();
            videoDecoderStuck();
            controller.onLongBuffering();
            // The restart's
            controller.onNewVideo(video);
            controller.onPlay();
            videoDecoderStuck();

            controller.onLongBuffering();

            assertEquals(Arrays.asList("other_codec:avc", "restart_engine"), getActions(mLog.readAll().get(1)));
            FormatItem limit = getPlayerData().getTempVideoFormat();
            assertEquals("avc", codecOf(limit));
            assertEquals(1080, limit.getHeight());
            assertEquals(30, Math.round(limit.getFrameRate()));
        } finally {
            clearVideoDecoderState();
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * AX3FKJJ1 #2: the reload showed 10 frames, then none for 8.3 s while the sound played on, with no fix. After the stuck decoder's
     * restart, a picture that stands still through it (not tunneled) plays the other codec.
     */
    @Test
    public void aPictureFrozenAfterAStuckDecodersRestartPlaysTheOtherCodec() throws Exception {
        List<FormatItem> formats = Arrays.asList(
                ExoFormatItem.fromVideoSpec("1920,1080,30,vp9", false),
                ExoFormatItem.fromVideoSpec("1920,1080,30,avc", false));
        Video video = video("Qc7_zRjH808");
        TestController controller = new TestController(video, formats, formats.get(0));

        try {
            controller.onNewVideo(video);
            controller.onPlay();
            videoDecoderStuck();
            controller.onLongBuffering();
            // The restart's
            controller.onNewVideo(video);
            controller.onPlay();
            PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_VIDEO_FROZEN)
                    .detail("clockStill", false);

            controller.onHealthFailure(PlaybackHealth.KIND_VIDEO_FROZEN, failure);
            failure.record();

            assertEquals(Arrays.asList("other_codec:avc", "restart_engine"), getActions(mLog.readAll().get(1)));
            assertEquals(2, controller.mRestarts.size());
            assertEquals("avc", codecOf(getPlayerData().getTempVideoFormat()));
        } finally {
            clearVideoDecoderState();
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * As AX3FKJJ1 #1's stall: the player prepared, holding its loading back 6 s with its buffer full, its video decoder given 35 buffers
     * with nothing shown and its video renderer not ready
     */
    private static void videoDecoderStuck() {
        LoadHolds.onPrepared();
        RendererWaits.onPrepare();
        VideoDecoderState.onSample(35, 0, false, null);
        RendererWaits.onReadiness(C.TRACK_TYPE_VIDEO, false);
        LoadHolds.onDecision(false, 30_000_000L, 40_000_000L);
        // Robolectric's clock moves on with the main looper
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6));
    }

    /**
     * Static: another test's player has none of it
     */
    private static void clearVideoDecoderState() {
        LoadHolds.onPrepared();
        RendererWaits.onPrepare();
        VideoDecoderState.reset();
    }

    /**
     * YB67TAES #3: a reload's kept AV1 decoder had 16 buffers from 1.7 s and showed nothing, the audio in at 4.0 s and 30 s buffered at
     * 4.4 s. The loading was held 5 s only at 10.2 s, where the engine was restarted. Told by what the decoder has: restarted once it
     * has given nothing out for 3 s with its media loaded and the audio ready, the loading not held at all here.
     */
    @Test
    public void aStartsDecoderThatStandsWithItsMediaLoadedRestartsTheEngineBeforeItsLoadIsHeld() throws Exception {
        Video video = video("Jut4AoC40F4");
        TestController controller = new TestController(video, null, playerStub(true));

        try {
            controller.onNewVideo(video);
            startRenderers(true);
            VideoDecoderState.onSample(16, 0, 0, 30_000, false, null);
            controller.onBuffering();
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));
            // Nothing out since the sample before: it stands from here
            VideoDecoderState.onSample(16, 0, 0, 30_000, false, null);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2_000));
            VideoDecoderState.onSample(16, 0, 0, 30_000, false, null);
            // Asked 3 s in: 2 s of it so far
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1_000));
            assertEquals(0, mLog.readAll().size());
            assertEquals(0, controller.mRestarts.size());

            VideoDecoderState.onSample(16, 0, 0, 30_000, false, null);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600));

            JSONObject event = mLog.readAll().get(0);
            assertEquals(PlayerFailure.KIND_STALL, event.getString("kind"));
            assertEquals(Collections.singletonList("restart_engine"), getActions(event));
            assertEquals(3_000, event.getJSONObject("details").getLong("videoNoOutputMs"));
            assertEquals(1, controller.mRestarts.size());
            assertEquals(0, controller.mReloads.size());
        } finally {
            clearVideoDecoderState();
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * A resume's decoder on its way to the position gives its frames out, however slowly (MR5Y9GWG: 19-21 ms a 1080p frame, 6 s for the
     * 300 frames of a 1080p60 keyframe 5 s before a timecode's position): not stuck, nothing done for it
     */
    @Test
    public void aStartsDecoderOnItsWayToThePositionIsLeftAlone() throws Exception {
        Video video = video("Jut4AoC40F4");
        TestController controller = new TestController(video, null, playerStub(true));

        try {
            controller.onNewVideo(video);
            startRenderers(true);
            controller.onBuffering();

            for (int frames = 0; frames <= 300; frames += 25) {
                VideoDecoderState.onSample(16 + frames, 0, frames, 30_000, false, null);
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));
            }

            assertEquals(0, mLog.readAll().size());
            assertEquals(0, controller.mRestarts.size());
        } finally {
            clearVideoDecoderState();
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * The audio's first segment not in yet: the start waits for it too, and the decoder isn't what holds it alone
     */
    @Test
    public void aStartsDecoderThatStandsWhileItsAudioLoadsIsLeftAlone() throws Exception {
        Video video = video("Jut4AoC40F4");
        TestController controller = new TestController(video, null, playerStub(true));

        try {
            controller.onNewVideo(video);
            startRenderers(false);
            controller.onBuffering();

            for (int sample = 0; sample < 10; sample++) {
                VideoDecoderState.onSample(16, 0, 0, 30_000, false, null);
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));
            }

            assertEquals(0, mLog.readAll().size());
            assertEquals(0, controller.mRestarts.size());
        } finally {
            clearVideoDecoderState();
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * What a start's stuck decoder is told by: the audio ready, the video renderer not, input taken, no frame shown, and nothing out
     * of it for 3 s with its media loaded. Not a tunneled one, whose frames aren't seen.
     */
    @Test
    public void aStartsStuckDecoderIsToldByWhatItHas() {
        assertTrue(ErrorFixerController.isStartDecoderStuck(startDecoderDetails(true, 16, 0L, ErrorFixerController.DECODER_STUCK_MS)));
        // Its audio not ready, or not told
        assertFalse(ErrorFixerController.isStartDecoderStuck(startDecoderDetails(false, 16, 0L, 3_000L)));
        assertFalse(ErrorFixerController.isStartDecoderStuck(startDecoderDetails(null, 16, 0L, 3_000L)));
        // No input taken yet
        assertFalse(ErrorFixerController.isStartDecoderStuck(startDecoderDetails(true, 0, 0L, 3_000L)));
        // A frame shown, or its frames not counted
        assertFalse(ErrorFixerController.isStartDecoderStuck(startDecoderDetails(true, 16, 1L, 3_000L)));
        assertFalse(ErrorFixerController.isStartDecoderStuck(startDecoderDetails(true, 16, null, 3_000L)));
        // Not long enough, or it doesn't stand
        assertFalse(ErrorFixerController.isStartDecoderStuck(
                startDecoderDetails(true, 16, 0L, ErrorFixerController.DECODER_STUCK_MS - 1)));
        assertFalse(ErrorFixerController.isStartDecoderStuck(startDecoderDetails(true, 16, 0L, null)));
        assertFalse(ErrorFixerController.isStartDecoderStuck(startDecoderDetails(true, 16, 0L, 3_000L).detail("tunneled", true)));
    }

    /**
     * KWBGDHPX #39: OMX.realtek.video.decoder showed 9 frames of an AVC start, then its input stood at 54 buffers for 8 s with 6.4 s
     * buffered and the sound on, and nothing was done. Its decoder is fed again from where it is, 1 ms on, once for the video; standing
     * again, the engine is restarted, once for the video too.
     */
    @Test
    public void aFrozenPictureWhoseDecoderTakesNoInputIsFlushedOnceForTheVideo() throws Exception {
        List<Long> seeks = new ArrayList<>();
        Video video = video("SMHbnjVz7uc");
        TestController controller = new TestController(video, null, seekRecordingPlayer(seeks, 14_906, 625_174));

        try {
            controller.onNewVideo(video);
            controller.onPlay();
            VideoDecoderState.onSample(54, 9, false, null);
            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofSeconds(8));
            VideoDecoderState.onSample(54, 9, false, null);

            frozenPicture(controller);

            JSONObject event = mLog.readAll().get(0);
            assertEquals(Collections.singletonList("flush_decoder"), getActions(event));
            assertEquals(8_000, event.getJSONObject("details").getLong("videoInputStillMs"));
            assertEquals(Collections.singletonList(14_907L), seeks);
            assertEquals(0, controller.mRestarts.size());
            assertFalse(event.getJSONObject("details").has("afterDecoderFlush"));

            // Still again, no sample taken: another flush doesn't help it, the engine's restart releases it
            frozenPicture(controller);

            JSONObject again = mLog.readAll().get(1);
            assertEquals(Collections.singletonList("restart_engine"), getActions(again));
            assertTrue(again.getJSONObject("details").getBoolean("afterDecoderFlush"));
            assertEquals(1, seeks.size());
            assertEquals(1, controller.mRestarts.size());

            // And once more: nothing more for the video
            frozenPicture(controller);

            assertEquals(Collections.emptyList(), getActions(mLog.readAll().get(2)));
            assertEquals(1, seeks.size());
            assertEquals(1, controller.mRestarts.size());
        } finally {
            clearVideoDecoderState();
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * Flushed, then the picture stands again with its decoder taking input: not the stuck decoder the restart is for. Left alone, the
     * freeze told as one after the flush.
     */
    @Test
    public void aFrozenPictureAfterAFlushWhoseDecoderTakesInputIsntRestarted() throws Exception {
        List<Long> seeks = new ArrayList<>();
        Video video = video("SMHbnjVz7uc");
        TestController controller = new TestController(video, null, seekRecordingPlayer(seeks, 14_906, 625_174));

        try {
            controller.onNewVideo(video);
            controller.onPlay();
            VideoDecoderState.onSample(54, 9, false, null);
            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofSeconds(8));
            VideoDecoderState.onSample(54, 9, false, null);
            frozenPicture(controller);

            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofSeconds(2));
            VideoDecoderState.onSample(114, 9, false, null);
            frozenPicture(controller);

            JSONObject again = mLog.readAll().get(1);
            assertEquals(Collections.emptyList(), getActions(again));
            assertTrue(again.getJSONObject("details").getBoolean("afterDecoderFlush"));
            assertEquals(0, again.getJSONObject("details").getLong("videoInputStillMs"));
            assertEquals(0, controller.mRestarts.size());
        } finally {
            clearVideoDecoderState();
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * A decoder that takes its input and shows nothing isn't helped by being fed again: left as before, how long its input stood
     * recorded with the freeze
     */
    @Test
    public void aFrozenPictureWhoseDecoderTakesInputIsntFlushed() throws Exception {
        List<Long> seeks = new ArrayList<>();
        Video video = video("SMHbnjVz7uc");
        TestController controller = new TestController(video, null, seekRecordingPlayer(seeks, 14_906, 625_174));

        try {
            controller.onNewVideo(video);
            controller.onPlay();
            VideoDecoderState.onSample(54, 9, false, null);
            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofSeconds(2));
            VideoDecoderState.onSample(114, 9, false, null);

            frozenPicture(controller);

            JSONObject event = mLog.readAll().get(0);
            assertEquals(Collections.emptyList(), getActions(event));
            assertEquals(0, event.getJSONObject("details").getLong("videoInputStillMs"));
            assertEquals(Collections.emptyList(), seeks);
        } finally {
            clearVideoDecoderState();
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * The player prepared, its video renderer not ready and its audio one ready or not, nothing sampled of its decoder yet
     */
    private static void startRenderers(boolean isAudioReady) {
        LoadHolds.onPrepared();
        RendererWaits.onPrepare();
        VideoDecoderState.reset();
        RendererWaits.onReadiness(C.TRACK_TYPE_VIDEO, false);
        RendererWaits.onReadiness(C.TRACK_TYPE_AUDIO, isAudioReady);
    }

    /**
     * A stall's details of a start (see VideoDecoderState#addDetails, RendererWaits#addDetails), null for one not told
     */
    private static PlayerFailure startDecoderDetails(Boolean isAudioReady, long inputBuffers, Long renderedFrames, Long noOutputMs) {
        return PlayerFailure.create(RuntimeEnvironment.getApplication(), PlayerFailure.KIND_STALL)
                .detail("videoRendererReady", false)
                .detail("audioRendererReady", isAudioReady)
                .detail("videoInputBuffers", inputBuffers)
                .detail("videoRenderedFrames", renderedFrames)
                .detail("videoNoOutputMs", noOutputMs);
    }

    /**
     * The picture stands still while the sound plays on (the clock moves), reported and recorded
     */
    private static void frozenPicture(TestController controller) {
        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_VIDEO_FROZEN)
                .detail("clockStill", false);
        controller.onHealthFailure(PlaybackHealth.KIND_VIDEO_FROZEN, failure);
        failure.record();
    }

    /**
     * Plays at the position, and keeps where it's sent
     */
    private static PlaybackView seekRecordingPlayer(List<Long> seeks, long positionMs, long durationMs) {
        PlaybackView stub = playerStub();

        return (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(), new Class<?>[]{PlaybackView.class},
                (proxy, method, args) -> {
                    if ("setPositionMs".equals(method.getName())) {
                        seeks.add((Long) args[0]);
                        return null;
                    } else if ("getPositionMs".equals(method.getName())) {
                        return positionMs;
                    } else if ("getDurationMs".equals(method.getName())) {
                        return durationMs;
                    }

                    return method.invoke(stub, args);
                });
    }

    /**
     * A82ZMX0Z #1: a SABR audio chunk whose media parts ended inside its sample (an EOFException), tried 8 times in 41 s, then fatal. It
     * went to the client switch, which made TV's poToken again: 5.0 s of a 10.3 s reload. Reloaded as a broken response, its formats
     * fetched again, with the poToken kept.
     */
    @Test
    public void aSabrChunkThatEndsInsideASampleIsReloadedAsABrokenResponse() throws Exception {
        TestController controller = new TestController(video("mF8Tq0bWxX4"), "TV");
        controller.mProtocol = PlayerFailure.PROTOCOL_SABR;
        controller.onPlay();

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN, new EOFException());

        assertEquals(Arrays.asList("network_reload 1/3", "refetch_formats", "reload_video"), getActions(mLog.readAll().get(0)));
        assertEquals(0, controller.mSwitches);
    }

    /**
     * A renderer's error resets the renderers (see ExoPlayerImplInternal#stopInternal): the decoder went with it, and the formats played
     * again aren't told they kept it. A source error keeps them.
     */
    @Test
    public void aRendererErrorReleasesTheDecoders() throws Exception {
        MediaTrack track = MediaTrack.forRendererIndex(TrackSelectorManager.RENDERER_INDEX_VIDEO);
        track.format = Format.createVideoSampleFormat("248", "video/x-vnd.on2.vp9", "vp9", 2_600_000, Format.NO_VALUE, 1920, 1080, 30,
                null, null);
        FormatItem vp9 = ExoFormatItem.from(track);
        TestController controller = new TestController(video("Qc7_zRjH808"));
        FormatAttempts.onNewVideo(RuntimeEnvironment.getApplication(), "Qc7_zRjH808");

        try {
            FormatAttempts.onTracks(vp9, FormatItem.AUDIO_HQ_MP4A);
            FormatAttempts.onDecoder(true, "OMX.amlogic.vp9.decoder.awesome2");
            controller.onPlay();

            controller.onEngineError(PlayerEventListener.ERROR_TYPE_SOURCE, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                    new UnexpectedLoaderException(new UnknownPartError("Unknown part encountered: id=1459, size=1131850, position=5")));
            FormatAttempts.onTracks(vp9, FormatItem.AUDIO_HQ_MP4A);
            controller.onEngineError(PlayerEventListener.ERROR_TYPE_RENDERER, PlayerEventListener.RENDERER_INDEX_VIDEO,
                    new IllegalStateException());
            FormatAttempts.onTracks(vp9, FormatItem.AUDIO_HQ_MP4A);
            controller.onPlay();
            controller.onLongBuffering();

            List<JSONObject> events = mLog.readAll();
            assertEquals(3, events.size());
            // Tried again after the source error, with the decoder kept
            assertEquals("OMX.amlogic.vp9.decoder.awesome2",
                    events.get(1).getJSONObject("formats").getJSONObject("final").getString("videoDecoder"));
            // After the renderer's, a new one
            assertTrue(events.get(2).getJSONObject("formats").getJSONObject("final").isNull("videoDecoder"));
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * MZX5291X #67, #126, E9VB38VG #1: a 4K VP9 sample bigger than the decoder's 3 MiB input buffer lowered the video to 1440p. First the
     * decoders get room for it and the engine restarts; again for the video, lowered as before.
     */
    @Test
    public void aSampleTooBigForTheInputBufferRaisesItsSizeOnce() throws Exception {
        TestController controller = new TestController(video("ld3dX8_EkAE"), QUALITIES, QUALITIES.get(0));
        controller.onPlay();

        try {
            controller.onEngineError(PlayerEventListener.ERROR_TYPE_UNEXPECTED, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                    new IllegalStateException("Buffer too small (3145728 < 3567728)"));
            assertEquals(Arrays.asList("raise_input_size:4459660", "restart_engine"), getActions(getLastEvent()));

            controller.onEngineError(PlayerEventListener.ERROR_TYPE_UNEXPECTED, PlayerEventListener.RENDERER_INDEX_UNKNOWN,
                    new IllegalStateException("Buffer too small (4459660 < 5357242)"));
            assertEquals(Arrays.asList("lower_quality", "restart_engine"), getActions(getLastEvent()));
        } finally {
            DebugInfoMediaCodecVideoRenderer.setMinInputSize(null, 0, 0, 0);
        }
    }

    /**
     * The video renderer's error plays AVC through the reload it asks for, which clears the temp formats (see
     * VideoStateController#onNewVideo). MZX5291X #84-#86: 24 reloads of the same VP9 4K30, its decoder out of memory. Not another video.
     */
    @Test
    public void theAvcFallbackOfAVideoRendererErrorOutlivesItsReload() throws Exception {
        Video video = video("ld3dX8_EkAE");
        TestController controller = new TestController(video);
        controller.onNewVideo(video);
        controller.onPlay();

        // Out of memory, its decoders are released first, once a video (see aDecoderWithNoMemoryIsReleasedOnceBeforeAvc): AVC is for
        // the one that fails again
        controller.onEngineError(PlayerEventListener.ERROR_TYPE_RENDERER, PlayerEventListener.RENDERER_INDEX_VIDEO,
                new IllegalStateException("Decoder init failed: OMX.bcm.vdec.vp9, 0xfffffff4"));
        assertEquals(Arrays.asList("release_decoders", "restart_engine"), getActions(getLastEvent()));

        controller.onEngineError(PlayerEventListener.ERROR_TYPE_RENDERER, PlayerEventListener.RENDERER_INDEX_VIDEO,
                new IllegalStateException("Decoder init failed: OMX.bcm.vdec.vp9, 0xfffffff4"));
        assertEquals(Arrays.asList("temp_video_avc", "reload_video"), getActions(getLastEvent()));

        getPlayerData().setTempVideoFormat(null);
        controller.onNewVideo(video);
        assertEquals(FormatItem.VIDEO_FHD_AVC_30, getPlayerData().getTempVideoFormat());

        getPlayerData().setTempVideoFormat(null);
        controller.onNewVideo(video("other"));
        assertEquals(null, getPlayerData().getTempVideoFormat());
    }

    /**
     * "Unable to connect to …" from a read that timed out, as the player fails with it
     */
    private static HttpDataSourceException cronetDisconnected() {
        return cronetError(NetworkException.ERROR_INTERNET_DISCONNECTED, "ERR_INTERNET_DISCONNECTED");
    }

    /**
     * As CronetDataSource throws Cronet's error (3TKGJY3Z #3): its message the cause's, "...: Exception in CronetUrlRequest: ..."
     */
    private static HttpDataSourceException cronetError(int errorCode, String name) {
        NetworkException cause = new NetworkException(String.format(Locale.US,
                "Exception in CronetUrlRequest: net::%s, ErrorCode=%d, InternalErrorCode=-106, Retryable=false", name, errorCode), null) {
            @Override
            public int getErrorCode() {
                return errorCode;
            }

            @Override
            public int getCronetInternalErrorCode() {
                return -106;
            }

            @Override
            public boolean immediatelyRetryable() {
                return false;
            }
        };

        return new CronetDataSource.OpenException(cause, dataSpec(), 0);
    }

    private static HttpDataSourceException unableToConnect() {
        return new HttpDataSourceException("Unable to connect to https://" + HOST + "/videoplayback",
                new SocketTimeoutException("timeout"), dataSpec(), HttpDataSourceException.TYPE_OPEN);
    }

    private static List<String> toList(JSONArray array) throws Exception {
        List<String> result = new ArrayList<>();

        for (int i = 0; i < array.length(); i++) {
            result.add(array.getString(i));
        }

        return result;
    }

    /**
     * Named as the WebView's (see PoTokenWebView): the fix tells it by its name
     */
    private static class BadWebViewException extends RuntimeException {
        BadWebViewException(String message) {
            super(message);
        }
    }

    /**
     * A connection of the player whose name didn't resolve
     */
    private static void lookupFails() {
        Call call = newCall();
        EventListener listener = Connections.LISTENER.create(call);
        listener.dnsStart(call, HOST);
        listener.callFailed(call, new UnknownHostException(HOST));
    }

    /**
     * A connection of the player whose lookup has gone on past the time one answers in (see Connections#LOOKUP_STUCK_MS)
     */
    private static void lookupHangs() {
        Call call = newCall();
        EventListener listener = Connections.LISTENER.create(call);
        listener.dnsStart(call, HOST);
        // Robolectric's clock moves on with the main looper
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6));
    }

    /**
     * A connection of the player where every address the lookup gave timed out
     */
    private static void addressesFail() throws Exception {
        Call call = newCall();
        EventListener listener = Connections.LISTENER.create(call);
        InetSocketAddress address = new InetSocketAddress(InetAddress.getByAddress(new byte[]{(byte) 142, (byte) 250, 1, 1}), 443);
        listener.dnsStart(call, HOST);
        listener.dnsEnd(call, HOST, Collections.singletonList(address.getAddress()));
        listener.connectStart(call, address, java.net.Proxy.NO_PROXY);
        listener.connectFailed(call, address, java.net.Proxy.NO_PROXY, null, new SocketTimeoutException("connect timed out"));
        listener.callFailed(call, new SocketTimeoutException("connect timed out"));
    }

    /**
     * A connection of the player whose IPv6 address timed out, its IPv4 one going
     */
    private static void oneAddressTimesOut() throws Exception {
        Call call = newCall();
        EventListener listener = Connections.LISTENER.create(call);
        InetSocketAddress v6 = new InetSocketAddress(InetAddress.getByName("2a00:1450:4001:80b::200e"), 443);
        InetSocketAddress v4 = new InetSocketAddress(InetAddress.getByAddress(new byte[]{(byte) 142, (byte) 250, 1, 4}), 443);
        listener.dnsStart(call, HOST);
        listener.dnsEnd(call, HOST, Arrays.asList(v6.getAddress(), v4.getAddress()));
        listener.connectStart(call, v6, java.net.Proxy.NO_PROXY);
        listener.connectStart(call, v4, java.net.Proxy.NO_PROXY);
        listener.connectFailed(call, v6, java.net.Proxy.NO_PROXY, null, new SocketTimeoutException("connect timed out"));
    }

    /**
     * A connection of the player whose connect, its TLS handshake, goes on
     */
    private static void connectHangs() throws Exception {
        Call call = newCall();
        EventListener listener = Connections.LISTENER.create(call);
        InetSocketAddress address = new InetSocketAddress(InetAddress.getByAddress(new byte[]{(byte) 142, (byte) 250, 1, 3}), 443);
        listener.dnsStart(call, HOST);
        listener.dnsEnd(call, HOST, Collections.singletonList(address.getAddress()));
        listener.connectStart(call, address, java.net.Proxy.NO_PROXY);
        listener.secureConnectStart(call);
    }

    /**
     * A connection of the player that connected
     */
    private static void connectionWorks() throws Exception {
        Call call = newCall();
        EventListener listener = Connections.LISTENER.create(call);
        InetSocketAddress address = new InetSocketAddress(InetAddress.getByAddress(new byte[]{(byte) 142, (byte) 250, 1, 2}), 443);
        listener.dnsStart(call, HOST);
        listener.dnsEnd(call, HOST, Collections.singletonList(address.getAddress()));
        listener.connectStart(call, address, java.net.Proxy.NO_PROXY);
        listener.connectEnd(call, address, java.net.Proxy.NO_PROXY, Protocol.HTTP_1_1);
        listener.callEnd(call);
    }

    /**
     * The engine restarted (e.g. by the DNS fix): the player is prepared with a new source, its connections are the new ones
     */
    private static void restarted() {
        // Robolectric's clock moves on with the main looper
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        Connections.onPrepare();
    }

    private static Call newCall() {
        return new OkHttpClient().newCall(new Request.Builder().url("https://" + HOST + "/videoplayback").build());
    }

    private static PlayerData getPlayerData() {
        return PlayerData.instance(RuntimeEnvironment.getApplication());
    }

    private static void loadAudioOnly() {
        VideoStarts.onPrepare();
        long now = SystemClock.elapsedRealtime();
        VideoStarts.onLoadStarted(true, true, false, now);
        VideoStarts.onLoadStarted(true, false, true, now);
        VideoStarts.onLoad(true, false, true, now, now + 300, 2_000);
        VideoStarts.onLoadStarted(false, false, true, now + 300);
        VideoStarts.onLoad(false, false, true, now + 300, now + 500, 145_000);
        // The video's init hangs: asked VideoStarts#MIN_STUCK_LOAD_MS before, not just asked
        SystemClock.sleep(3_000);
    }

    private static DataSpec dataSpec() {
        return new DataSpec(Uri.parse("https://rr1---sn-test.googlevideo.com/videoplayback"));
    }

    private static List<String> getActions(JSONObject event) throws Exception {
        JSONArray actions = event.getJSONArray("actions");
        List<String> result = new ArrayList<>();

        for (int i = 0; i < actions.length(); i++) {
            result.add(actions.getString(i));
        }

        return result;
    }

    private static Video video(String videoId) {
        Video video = new Video();
        video.videoId = videoId;
        return video;
    }

    /**
     * Kept by PoTokenGate till the app restarts
     */
    private static void setTvPotRejected(boolean rejected) throws Exception {
        Field field = PoTokenGate.class.getDeclaredField("mTvPotRejected");
        field.setAccessible(true);
        field.setBoolean(null, rejected);
    }

    private static boolean isTvPotRejected() throws Exception {
        Field field = PoTokenGate.class.getDeclaredField("mTvPotRejected");
        field.setAccessible(true);
        return field.getBoolean(null);
    }

    /**
     * As the IPv6 test found it (see Ipv6CheckDns): null not tested
     */
    private static void setIpv6Working(Boolean isWorking) throws Exception {
        Field field = Class.forName("com.liskovsoft.sharedutils.okhttp.Ipv6CheckDns").getDeclaredField("sIsIpv6Working");
        field.setAccessible(true);
        field.set(null, isWorking);
    }

    private static PlayerTweaksData getTweaks() {
        return PlayerTweaksData.instance(RuntimeEnvironment.getApplication());
    }

    private static GlobalPreferences getGlobalPrefs() {
        return GlobalPreferences.instance(RuntimeEnvironment.getApplication());
    }

    /**
     * Returns the defaults (false, 0, null) for every call, and the subtitles off
     */
    private static PlaybackView playerStub() {
        return playerStub(null, null);
    }

    private static PlaybackView playerStub(List<FormatItem> videoFormats, FormatItem videoFormat) {
        return playerStub(videoFormats, videoFormat, 0);
    }

    /**
     * @param playWhenReady it plays, or is to once it's ready
     */
    private static PlaybackView playerStub(boolean playWhenReady) {
        return playerStub(Collections.singletonMap("getPlayWhenReady", playWhenReady));
    }

    /**
     * {@link #playerStub()} with these answers, by method name
     */
    private static PlaybackView playerStub(Map<String, Object> answers) {
        PlaybackView stub = playerStub();

        return (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(), new Class<?>[]{PlaybackView.class},
                (proxy, method, args) -> answers.containsKey(method.getName()) ? answers.get(method.getName()) : method.invoke(stub, args));
    }

    /**
     * @param positionMs where the playback is, e.g. a resumed video's saved position
     */
    private static PlaybackView playerStub(List<FormatItem> videoFormats, FormatItem videoFormat, long positionMs) {
        return (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(), new Class<?>[]{PlaybackView.class},
                (proxy, method, args) -> {
                    Class<?> type = method.getReturnType();

                    if ("getPositionMs".equals(method.getName())) {
                        return positionMs;
                    } else if ("getPlayWhenReady".equals(method.getName())) {
                        // It plays, as a stalled player does (see onLongBuffering): a paused one is asked for by the test
                        return true;
                    } else if ("getVideoFormats".equals(method.getName())) {
                        return videoFormats;
                    } else if ("getVideoFormat".equals(method.getName())) {
                        return videoFormat;
                    } else if ("getSubtitleFormat".equals(method.getName())) {
                        // Off: long loading subtitles have a fix of their own
                        return FormatItem.SUBTITLE_NONE;
                    } else if (type == boolean.class) {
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
    }

    private static class TestController extends ErrorFixerController {
        private final PlaybackView mPlayer;
        /**
         * The video playing: another one opened is set by the test
         */
        private Video mVideo;
        private int mPlayEnds;
        /**
         * The waits of the reloads and the engine restarts asked for, in order
         */
        private final List<Integer> mReloads = new ArrayList<>();
        private final List<Integer> mRestarts = new ArrayList<>();
        /**
         * The reloads and restarts asked for that were taken back (see VideoLoaderController#cancelPendingFixes)
         */
        private int mCancels;
        /**
         * The reloads asked for later that were run at once (see VideoLoaderController#runPendingReloadNow)
         */
        private int mReloadsNow;
        /**
         * The last metadata load asked for, answered by the test (see #loadMetadata), null for none
         */
        private MediaServiceManager.OnMetadata mOnMetadata;
        private int mMetadataLoads;
        /**
         * Of the video's formats (see PlayerFailure.PROTOCOL_ constants), null when it has none
         */
        private String mProtocol;
        /**
         * The client the loader picks for the video when asked to (see VideoLoaderController#pickNextClientForVideo), null for none
         */
        private String mNextClient;
        /**
         * The player's formats are the video's (see VideoLoaderController#isFormatOfVideo)
         */
        private boolean mIsFormatOfVideo = true;
        /**
         * See VideoLoaderController#markPickNeedsVideoFrame
         */
        private int mMarkedPicks;
        /**
         * The client of the video's formats is one a fix moved it to in this opening (see VideoLoaderController#isMovedForVideo)
         */
        private boolean mIsMovedForVideo;
        /**
         * The video's own client the loader drops when asked to (see VideoLoaderController#dropClientPick), null for none
         */
        private String mPickToDrop;
        /**
         * Every other client of the order is passed over for the video (see VideoLoaderController#isNoClientLeftForVideo)
         */
        private boolean mIsNoClientLeft;
        /**
         * The clients the loader was told refused the video, in order (see VideoLoaderController#onClientRefused)
         */
        private final List<String> mRefusedTold = new ArrayList<>();
        /**
         * The fetches of formats ahead of a reload asked for (see VideoLoaderController#prefetchForReload)
         */
        private int mReloadPrefetches;
        /**
         * The clients a move by name was asked for (see VideoLoaderController#moveToClientForVideo), and whether it's made
         */
        private final List<String> mMovedTo = new ArrayList<>();
        private boolean mIsMovedByName;
        /**
         * Of the video's formats, null when it has none
         */
        private String mClient;
        /**
         * The client a switch not forced goes to, null when it stays, its poToken made again (see
         * ErrorFixerController#switchNextClientOrPoToken)
         */
        private String mSwitchedTo = "WEB";
        private int mSwitches;
        private boolean mIsSignedIn;
        /**
         * The device has a network (see ErrorFixerController#hasActiveNetwork)
         */
        private boolean mHasNetwork = true;
        /**
         * The longest side of the display's biggest mode (see ErrorFixerController#getDisplaySize), -1 unknown
         */
        private int mDisplaySize = -1;

        private TestController(Video video) throws Exception {
            this(video, (String) null);
        }

        private TestController(Video video, List<FormatItem> videoFormats, FormatItem videoFormat) throws Exception {
            this(video, null, playerStub(videoFormats, videoFormat));
        }

        /**
         * @param formatClient of the video's formats, null when it has none
         */
        private TestController(Video video, String formatClient) throws Exception {
            this(video, formatClient, playerStub());
        }

        private TestController(Video video, String formatClient, PlaybackView player) throws Exception {
            mVideo = video;
            mPlayer = player;
            mClient = formatClient;
            setAltContext(RuntimeEnvironment.getApplication());

            // Without a player: reloads and restarts do nothing
            Field loader = ErrorFixerController.class.getDeclaredField("mVideoLoaderController");
            loader.setAccessible(true);
            loader.set(this, new VideoLoaderController() {
                @Override
                public String getFormatClient() {
                    return mClient;
                }

                @Override
                public String getFormatProtocol() {
                    return mProtocol;
                }

                @Override
                public void reloadVideo(int delayMs) {
                    mReloads.add(delayMs);
                }

                @Override
                void restartEngine(int delayMs) {
                    mRestarts.add(delayMs);
                }

                @Override
                void cancelPendingFixes() {
                    mCancels++;
                }

                @Override
                boolean runPendingReloadNow() {
                    mReloadsNow++;
                    return true;
                }

                @Override
                public String pickNextClientForVideo() {
                    return mNextClient;
                }

                @Override
                boolean moveToClientForVideo(String client, String reason) {
                    if (mIsMovedByName) {
                        mMovedTo.add(client);
                    }

                    return mIsMovedByName;
                }

                @Override
                boolean isMovedForVideo() {
                    return mIsMovedForVideo;
                }

                @Override
                public boolean isFormatOfVideo() {
                    return mIsFormatOfVideo;
                }

                @Override
                void markPickNeedsVideoFrame() {
                    mMarkedPicks++;
                }

                @Override
                String dropClientPick() {
                    String dropped = mPickToDrop;
                    mPickToDrop = null;
                    return dropped;
                }

                @Override
                boolean isNoClientLeftForVideo() {
                    return mIsNoClientLeft;
                }

                @Override
                public void onClientRefused(@Nullable String client) {
                    mRefusedTold.add(client);
                }

                @Override
                void prefetchForReload() {
                    mReloadPrefetches++;
                }
            });
        }

        @Override
        String switchNextClientOrPoToken() {
            mSwitches++;
            return mSwitchedTo;
        }

        @Override
        boolean isSignedIn() {
            return mIsSignedIn;
        }

        @Override
        boolean hasActiveNetwork() {
            return mHasNetwork;
        }

        @Override
        int getDisplaySize() {
            return mDisplaySize;
        }

        /**
         * Not the server's: the test answers it
         */
        @Override
        void loadMetadata(Video video, MediaServiceManager.OnMetadata onMetadata) {
            mOnMetadata = onMetadata;
            mMetadataLoads++;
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
         * Counts the ends it's told of: the rest does nothing
         */
        @Override
        protected PlayerEventListener getMainController() {
            return (PlayerEventListener) Proxy.newProxyInstance(PlayerEventListener.class.getClassLoader(),
                    new Class<?>[]{PlayerEventListener.class}, (proxy, method, args) -> {
                        if ("onPlayEnd".equals(method.getName())) {
                            mPlayEnds++;
                        }

                        return method.getReturnType() == boolean.class ? false : null;
                    });
        }
    }
}
