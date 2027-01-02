package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import android.os.Looper;
import android.view.KeyEvent;

import com.google.android.exoplayer2.source.sabr.GoogleVideoHosts;
import com.liskovsoft.mediaserviceinterfaces.ServiceManager;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SimpleMediaItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerConstants;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.FormatAttempts;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlaybackHealth;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlayerFailure;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlayerFailureLog;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.Plays;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.VideoStart;
import com.liskovsoft.smartyoutubetv2.common.misc.VideoClientPicks;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlaybackRules;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.common.helpers.AppClient;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;
import com.liskovsoft.youtubeapi.videoinfo.V2.ClientAttempts;
import com.liskovsoft.youtubeapi.videoinfo.V2.VideoInfoService;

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
import org.robolectric.shadows.ShadowToast;

import io.reactivex.Observable;
import io.reactivex.subjects.PublishSubject;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * A live stream a client answered OK for with nothing to play it from (e.g. TV's for some music channels, SmartTube #6393)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class VideoLoaderControllerTest {
    @Rule
    public TemporaryFolder mFolder = new TemporaryFolder();
    private PlayerFailureLog mLog;
    private int mSavedEngine;

    @Before
    public void setUp() {
        mLog = PlayerFailureLog.useForTesting(mFolder.getRoot());
        // Cronet can't load under Robolectric
        mSavedEngine = PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).getPlayerDataSource();
        PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP);
    }

    @After
    public void tearDown() {
        PlayerFailureLog.useForTesting(null);
        PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).setPlayerDataSource(mSavedEngine);
        YouTubeServiceManager.instance().clearPickedClient();
        YouTubeServiceManager.instance().clearPickedStreamType();
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    /**
     * N888ND4C #9-#15: TV_SAMSUNG's streams answered 403, each video was moved to VISIONOS, which asked for a sign-in every time, and
     * TV_DOWNGRADED played. The one at the bot check is passed; all of them at it: the next one.
     */
    @Test
    public void theNextClientForAVideoIsPastTheOnesAtTheBotCheck() {
        List<String> order = java.util.Arrays.asList("TV", "TV_SAMSUNG", "VISIONOS", "TV_DOWNGRADED");

        assertEquals("VISIONOS", VideoLoaderController.getNextClient(order, 1, client -> false));
        assertEquals("TV_DOWNGRADED", VideoLoaderController.getNextClient(order, 1, "VISIONOS"::equals));
        // Round the order
        assertEquals("TV", VideoLoaderController.getNextClient(order, 2, "TV_DOWNGRADED"::equals));
        assertEquals("VISIONOS", VideoLoaderController.getNextClient(order, 1, client -> true));
    }

    /**
     * Another client is left to move a video to unless every other one of the order is passed over
     */
    @Test
    public void aClientIsLeftUnlessEveryOtherOneIsPassedOver() {
        List<String> order = java.util.Arrays.asList("TV", "TV_SAMSUNG", "VISIONOS", "TV_DOWNGRADED");

        assertTrue(VideoLoaderController.hasClientLeft(order, 1, client -> false));
        assertTrue(VideoLoaderController.hasClientLeft(order, 1, client -> !"TV".equals(client)));
        // The one at the index is the one the video leaves: it doesn't count
        assertFalse(VideoLoaderController.hasClientLeft(order, 1, client -> !"TV_SAMSUNG".equals(client)));
        assertFalse(VideoLoaderController.hasClientLeft(order, 1, client -> true));
        assertFalse(VideoLoaderController.hasClientLeft(Collections.singletonList("TV"), 0, client -> false));
    }

    /**
     * F5D7BVNY #54-#57: four attempts of one video on server 1 at 276-640 kbps, its reloads opening from the formats kept, where the
     * user's pick of another client got 39 Mbps on another server. A reload for loads that crawled skips the server they were asked
     * of, so its stream starts on its next host; when that can't move it, the formats are fetched again too.
     */
    @Test
    public void aReloadForCrawlingLoadsLeavesTheirServer() {
        String first = "rr1---sn-first.googlevideo.com";
        String second = "rr5---sn-second.googlevideo.com";

        try {
            FormatAttempts.onNewVideo(RuntimeEnvironment.getApplication(), "_j-RYVVmVxs");
            PlayingController controller = new PlayingController(video("_j-RYVVmVxs"));
            assertNull("no segment asked yet", controller.leaveCrawlingServer());

            FormatAttempts.onRequest(first);
            assertEquals(VideoLoaderController.LEFT_BY_NEXT_HOST, controller.leaveCrawlingServer());
            assertTrue(GoogleVideoHosts.isNetworkFailed("https://" + first + "/videoplayback"));

            // Its reload came back to the same server (its URL names no other, and the mark was dropped for it): fetched again, and
            // not marked
            GoogleVideoHosts.clearFailedNetworks();
            assertEquals(VideoLoaderController.LEFT_BY_REFETCH, controller.leaveCrawlingServer());
            assertFalse(GoogleVideoHosts.isNetworkFailed("https://" + first + "/videoplayback"));

            // A video on a server skipped already (every host of its URL failed, so the first is asked again)
            GoogleVideoHosts.markNetworkFailed("https://" + first + "/videoplayback");
            FormatAttempts.onNewVideo(RuntimeEnvironment.getApplication(), "nQ4R9j_cp8Y");
            PlayingController skipped = new PlayingController(video("nQ4R9j_cp8Y"));
            FormatAttempts.onRequest(first);
            assertEquals(VideoLoaderController.LEFT_BY_REFETCH, skipped.leaveCrawlingServer());

            // A video that moved to its next host and crawls there too: its next host isn't marked, or with its first one (marked by
            // the move) every host of its URL would be, and both would be forgotten
            GoogleVideoHosts.clearFailedNetworks();
            FormatAttempts.onNewVideo(RuntimeEnvironment.getApplication(), "nyKLYvI8uCQ");
            PlayingController moved = new PlayingController(video("nyKLYvI8uCQ"));
            FormatAttempts.onRequest(first);
            FormatAttempts.onRequest(second);
            assertEquals(VideoLoaderController.LEFT_BY_REFETCH, moved.leaveCrawlingServer());
            assertFalse(GoogleVideoHosts.isNetworkFailed("https://" + second + "/videoplayback"));

            // Not a media server's (e.g. an HLS playlist's): none to leave
            FormatAttempts.onNewVideo(RuntimeEnvironment.getApplication(), "f8LeGV8ZfIc");
            FormatAttempts.onRequest("manifest.example.com");
            assertNull(new PlayingController(video("f8LeGV8ZfIc")).leaveCrawlingServer());
        } finally {
            GoogleVideoHosts.clearFailedNetworks();
            FormatAttempts.end(RuntimeEnvironment.getApplication());
        }
    }

    /**
     * 901AMFKK #5-#13: WEB, WEB_SAFARI and MWEB stopped the video at the wall, and VISIONOS's 403 moved it to WEB again. A client told
     * refused for the video (the wall's lap tells its own, see ErrorFixerController#countWallSwitch) is passed over by its next move;
     * with every other one told, none is left, and a pick asked for all the same gives the next one.
     */
    @Test
    public void aClientToldRefusedIsPassedOverAndNoneMayBeLeft() throws Exception {
        List<String> order = com.liskovsoft.youtubeapi.service.internal.MediaServiceData.instance().getClientOrder();
        PlayingController controller = new PlayingController(video("_uD5ateJ1R0"));
        setField(controller, "mFormatVideoId", "_uD5ateJ1R0");
        setField(controller, "mFormatClient", order.get(0));

        assertFalse(controller.isNoClientLeftForVideo());

        controller.onClientRefused(order.get(1));
        assertFalse(order.get(1).equals(controller.pickNextClientForVideo()));

        for (String client : order.subList(1, order.size())) {
            controller.onClientRefused(client);
        }

        assertTrue(controller.isNoClientLeftForVideo());
        assertEquals(order.get(1), controller.pickNextClientForVideo());
    }

    /**
     * Electriceel #300: a live stream its client's server holds for an ad break is asked of a client by its name. Not of one that isn't in
     * the order, that it plays on already, or that refused it lately.
     */
    @Test
    public void aVideoIsMovedToAClientByItsName() throws Exception {
        PlayingController controller = new PlayingController(video("GTaENpC2aF0"));
        setField(controller, "mFormatVideoId", "GTaENpC2aF0");
        setField(controller, "mFormatClient", "TV");

        assertFalse(controller.moveToClientForVideo("NOT_A_CLIENT", VideoStart.REASON_AD_BREAK));
        assertFalse(controller.moveToClientForVideo("TV", VideoStart.REASON_AD_BREAK));
        controller.onClientRefused("VISIONOS");
        assertFalse(controller.moveToClientForVideo("VISIONOS", VideoStart.REASON_AD_BREAK));
        assertEquals(0, controller.mReloads);
        assertNull(VideoInfoService.instance().getPickedClient("GTaENpC2aF0"));

        // Lately no more
        org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMinutes(11));
        assertTrue(controller.moveToClientForVideo("VISIONOS", VideoStart.REASON_AD_BREAK));
        assertEquals(1, controller.mReloads);
        assertEquals(AppClient.VISIONOS, VideoInfoService.instance().getPickedClient("GTaENpC2aF0"));
        // Not the user's pick
        assertNull(controller.getPickedClient());
    }

    /**
     * 901AMFKK #6, #8: WEB_EMBED and GEO said the video isn't available, and its fetches went on along the order to clients of its
     * own lap. A client that said it can't play the video is passed over as one that refused it; one whose request failed isn't.
     */
    @Test
    public void aClientThatCouldntPlayTheVideoIsPassedOverAsOneThatRefusedIt() throws Exception {
        List<String> order = com.liskovsoft.youtubeapi.service.internal.MediaServiceData.instance().getClientOrder();
        String videoId = "vZIXSQlzJKA";
        PlayingController controller = new PlayingController(video(videoId));
        setField(controller, "mFormatVideoId", videoId);
        setField(controller, "mFormatClient", order.get(0));
        Method note = VideoLoaderController.class.getDeclaredMethod("noteUnplayableClients", String.class);
        note.setAccessible(true);
        ClientAttempts.clear(videoId);

        try {
            for (String client : order.subList(1, order.size())) {
                ClientAttempts.record(videoId, ClientAttempts.Attempt.http(client, 500));
            }

            note.invoke(controller, videoId);
            assertFalse(controller.isNoClientLeftForVideo());

            // The attempts are of one fetch: the ones noted before are kept across the video's fetches
            ClientAttempts.clear(videoId);
            ClientAttempts.record(videoId, ClientAttempts.Attempt.unplayable(order.get(1), "ERROR", "This video is unavailable"));
            note.invoke(controller, videoId);
            ClientAttempts.clear(videoId);

            for (String client : order.subList(2, order.size())) {
                ClientAttempts.record(videoId, ClientAttempts.Attempt.unplayable(client, "ERROR", "This video is unavailable"));
            }

            note.invoke(controller, videoId);
            assertTrue(controller.isNoClientLeftForVideo());
        } finally {
            ClientAttempts.clear(videoId);
        }
    }

    /**
     * EE52, EE55: the volume is set before the formats are asked for, and the line's cap is looked at again with the channel they tell
     */
    @Test
    public void theVolumeBeforeTheFormats_theCapOnceTheChannelIsKnown() throws Exception {
        ToldController controller = new ToldController(video("vZIXSQlzJKA"));
        controller.onInit();
        controller.onEngineInitialized();
        assertEquals(Arrays.asList("volume of vZIXSQlzJKA", "fetch"), controller.mTold);

        Method process = VideoLoaderController.class.getDeclaredMethod("processFormatInfo", MediaItemFormatInfo.class);
        process.setAccessible(true);

        try {
            process.invoke(controller, formatInfo(Collections.<String, Object>singletonMap("getChannelId", "UCone")));
        } catch (java.lang.reflect.InvocationTargetException e) {
            assertEquals("Enough", e.getCause().getMessage());
        } finally {
            PlaybackRules.instance(RuntimeEnvironment.getApplication()).onNewVideo(false);
        }

        assertEquals("channel UCone", controller.mTold.get(2));
    }

    /**
     * 901AMFKK #3: the reload after a refused segment's stop spent 7.0 s on the next client's formats. Fetched ahead while the buffer
     * played out, they're what that reload's load takes, at once; ones fetched for another video aren't taken, and it's reloaded all
     * the same.
     */
    @Test
    public void theReloadOfAPreparedFixTakesTheFormatsFetchedAhead() throws Exception {
        PlayingController controller = new PlayingController(video("vZIXSQlzJKA"));
        Observable<MediaItemFormatInfo> ahead = Observable.just(formatInfo(new HashMap<>()));
        setField(controller, "mReloadPrefetch", ahead);
        setField(controller, "mReloadPrefetchVideoId", "vZIXSQlzJKA");
        setField(controller, "mReloadPrefetchAskedMs", 1_765_000_000_000L);

        assertTrue(controller.reloadWithPrefetch(PlayerFailure.KIND_ENGINE_ERROR));

        assertEquals(1, controller.mReloads);
        assertSame(ahead, getField(controller, "mPrefetchedFormatInfo"));
        assertEquals("vZIXSQlzJKA", getField(controller, "mPrefetchVideoId"));
        assertEquals(1_765_000_000_000L, getField(controller, "mPrefetchAskedMs"));
        assertEquals(true, getField(controller, "mIsPrefetchBeforeStart"));
        assertNull(getField(controller, "mReloadPrefetch"));

        PlayingController other = new PlayingController(video("_uD5ateJ1R0"));
        setField(other, "mReloadPrefetch", ahead);
        setField(other, "mReloadPrefetchVideoId", "vZIXSQlzJKA");

        assertFalse(other.reloadWithPrefetch(PlayerFailure.KIND_ENGINE_ERROR));

        assertEquals(1, other.mReloads);
        assertNull(getField(other, "mPrefetchedFormatInfo"));
        assertNull(getField(other, "mReloadPrefetch"));
    }

    /**
     * Picked in the player (#46): the video's formats are fetched again, asked of it first. Not the other videos'.
     */
    @Test
    public void aClientPickedForTheVideoIsAskedFirstForItOnly() {
        PlayingController controller = new PlayingController(video("bNAlycU0Xzg"));

        controller.pickClient("WEB");

        assertEquals(1, controller.mReloads);
        assertEquals("WEB", controller.getPickedClient());
        assertEquals(AppClient.WEB, VideoInfoService.instance().getPickedClient("bNAlycU0Xzg"));
        assertNull(VideoInfoService.instance().getPickedClient("another"));
    }

    /**
     * Reloaded, it stays. Another video plays on the order of the settings.
     */
    @Test
    public void anotherVideoDropsThePickedClient() throws Exception {
        PlayingController controller = new PlayingController(video("bNAlycU0Xzg"));
        controller.pickClient("WEB");

        resetPickedClient(controller, video("bNAlycU0Xzg"));
        assertEquals(AppClient.WEB, VideoInfoService.instance().getPickedClient("bNAlycU0Xzg"));

        resetPickedClient(controller, video("another"));
        assertNull(getField(controller, "mPickedClientVideoId"));
        assertNull(VideoInfoService.instance().getPickedClient("bNAlycU0Xzg"));
    }

    /**
     * The formats came from another client (the picked one can't play the video): said once. Not when that one can't either: the
     * player's title says why.
     */
    @Test
    public void formatsFromAnotherClientThanThePickedOneAreSaidOnce() throws Exception {
        PlayingController controller = new PickingController(video("bNAlycU0Xzg"));
        MediaItemFormatInfo playable = formatInfo(new HashMap<>());
        controller.pickClient("WEB");

        setField(controller, "mFormatClient", "WEB");
        showPickedClientFallback(controller, playable);
        setField(controller, "mFormatClient", "WEB_SAFARI");
        showPickedClientFallback(controller, formatInfo(Collections.<String, Object>singletonMap("isUnplayable", true)));
        assertEquals(0, ShadowToast.shownToastCount());

        showPickedClientFallback(controller, playable);
        showPickedClientFallback(controller, playable);

        assertEquals(1, ShadowToast.shownToastCount());
        assertEquals("WEB can't play this video. Playing it with WEB_SAFARI", ShadowToast.getTextOfLatestToast());
    }

    /**
     * Picked in the player (#244): the video's formats are fetched again for the stream type. Not the other videos'.
     */
    @Test
    public void aStreamTypePickedForTheVideoIsAskedForItOnly() {
        PlayingController controller = new PlayingController(video("hDr4o_j1k7A"));

        controller.pickStreamType(PlayerFailure.PROTOCOL_DASH);

        assertEquals(1, controller.mReloads);
        assertEquals(PlayerFailure.PROTOCOL_DASH, controller.getPickedStreamType());
        assertEquals(ServiceManager.STREAM_TYPE_DASH, VideoInfoService.instance().getPickedStreamType("hDr4o_j1k7A"));
        assertEquals(0, VideoInfoService.instance().getPickedStreamType("another"));
    }

    /**
     * Neither SABR nor DASH (e.g. HLS): nothing is picked, nothing reloads
     */
    @Test
    public void anotherStreamTypeIsntPicked() {
        PlayingController controller = new PlayingController(video("hDr4o_j1k7A"));

        controller.pickStreamType(PlayerFailure.PROTOCOL_HLS);

        assertEquals(0, controller.mReloads);
        assertNull(controller.getPickedStreamType());
        assertEquals(0, VideoInfoService.instance().getPickedStreamType("hDr4o_j1k7A"));
    }

    /**
     * Reloaded, it stays. Another video plays as the app picks.
     */
    @Test
    public void anotherVideoDropsThePickedStreamType() throws Exception {
        PlayingController controller = new PlayingController(video("hDr4o_j1k7A"));
        controller.pickStreamType(PlayerFailure.PROTOCOL_SABR);

        resetPickedStreamType(controller, video("hDr4o_j1k7A"));
        assertEquals(ServiceManager.STREAM_TYPE_SABR, VideoInfoService.instance().getPickedStreamType("hDr4o_j1k7A"));

        resetPickedStreamType(controller, video("another"));
        assertNull(getField(controller, "mPickedStreamTypeVideoId"));
        assertEquals(0, VideoInfoService.instance().getPickedStreamType("hDr4o_j1k7A"));
    }

    /**
     * The last pick goes: a client picked may not have the stream type, and the stream type picked may not be the client's
     */
    @Test
    public void aStreamTypeAndAClientArentPickedTogether() {
        PlayingController controller = new PlayingController(video("hDr4o_j1k7A"));

        controller.pickClient("WEB");
        controller.pickStreamType(PlayerFailure.PROTOCOL_DASH);

        assertNull(controller.getPickedClient());
        assertNull(VideoInfoService.instance().getPickedClient("hDr4o_j1k7A"));
        assertEquals(PlayerFailure.PROTOCOL_DASH, controller.getPickedStreamType());

        controller.pickClient("WEB");

        assertEquals("WEB", controller.getPickedClient());
        assertNull(controller.getPickedStreamType());
        assertEquals(0, VideoInfoService.instance().getPickedStreamType("hDr4o_j1k7A"));
    }

    /**
     * Played another way than the stream type picked, its answer without it (no client had it): said once, with the way it plays. Not as
     * picked.
     */
    @Test
    public void anotherStreamTypeThanThePickedOneIsSaidOnce() throws Exception {
        PlayingController controller = new PickingController(video("hDr4o_j1k7A"));
        controller.pickStreamType(PlayerFailure.PROTOCOL_DASH);
        // SABR's formats only
        MediaItemFormatInfo sabrOnly = formatInfo(new HashMap<>());

        setField(controller, "mFormatProtocol", PlayerFailure.PROTOCOL_DASH + "+" + PlayerFailure.PROTOCOL_HLS);
        showPickedStreamTypeFallback(controller, sabrOnly);
        assertEquals(0, ShadowToast.shownToastCount());

        setField(controller, "mFormatProtocol", PlayerFailure.PROTOCOL_SABR);
        showPickedStreamTypeFallback(controller, sabrOnly);
        showPickedStreamTypeFallback(controller, sabrOnly);

        assertEquals(1, ShadowToast.shownToastCount());
        assertEquals("DASH can't play this video. Playing it over SABR", ShadowToast.getTextOfLatestToast());
    }

    /**
     * The stream type of each way the player plays a video: the one checked in the player's Stream type
     */
    @Test
    public void eachProtocolHasItsStreamType() {
        assertEquals(PlayerFailure.PROTOCOL_SABR, VideoLoaderController.toStreamType(PlayerFailure.PROTOCOL_SABR));
        assertEquals(PlayerFailure.PROTOCOL_DASH, VideoLoaderController.toStreamType(PlayerFailure.PROTOCOL_DASH));
        assertEquals(PlayerFailure.PROTOCOL_DASH,
                VideoLoaderController.toStreamType(PlayerFailure.PROTOCOL_DASH + "+" + PlayerFailure.PROTOCOL_HLS));
        assertEquals(PlayerFailure.PROTOCOL_DASH, VideoLoaderController.toStreamType(PlayerFailure.PROTOCOL_DASH_LIVE));
        assertNull(VideoLoaderController.toStreamType(PlayerFailure.PROTOCOL_HLS));
        assertNull(VideoLoaderController.toStreamType(PlayerFailure.PROTOCOL_URL_LIST));
        assertNull(VideoLoaderController.toStreamType(null));

        assertEquals("SABR", VideoLoaderController.describeStreamType(PlayerFailure.PROTOCOL_SABR));
        assertEquals("DASH", VideoLoaderController.describeStreamType(PlayerFailure.PROTOCOL_DASH_LIVE));
        assertEquals("HLS", VideoLoaderController.describeStreamType(PlayerFailure.PROTOCOL_HLS));
        assertEquals("URL list", VideoLoaderController.describeStreamType(PlayerFailure.PROTOCOL_URL_LIST));

        assertEquals(ServiceManager.STREAM_TYPE_SABR, VideoLoaderController.toServiceStreamType(PlayerFailure.PROTOCOL_SABR));
        assertEquals(ServiceManager.STREAM_TYPE_DASH, VideoLoaderController.toServiceStreamType(PlayerFailure.PROTOCOL_DASH));
        assertEquals(0, VideoLoaderController.toServiceStreamType(PlayerFailure.PROTOCOL_HLS));
    }

    /**
     * Its attempts begin with the picked client, not the order's first
     */
    @Test
    public void aFailureSaysWhichClientWasPicked() throws Exception {
        PlayingController controller = new PlayingController(video("bNAlycU0Xzg"));
        assertNull(controller.getPickedClient());

        controller.pickClient("WEB");
        controller.addPickedClient(PlayerFailure.create(RuntimeEnvironment.getApplication(), PlayerFailure.KIND_EMPTY_FORMATS)).record();

        assertEquals("WEB", mLog.readAll().get(0).getJSONObject("details").getString("pickedClient"));
    }

    /**
     * KZT4NKF7 #14, V621CS34 #2: moved to VISIONOS, the reload ran TV_SAMSUNG, and its failures didn't say why not VISIONOS. They say
     * which client the video was moved to and what it answered.
     */
    @Test
    public void aFailureAfterAMoveToAClientThatDidntRunSaysWhatItAnswered() throws Exception {
        PlayingController controller = new PlayingController(video("--3Ga7i6XdE"));
        ClientAttempts.clear("--3Ga7i6XdE");
        ClientAttempts.record("--3Ga7i6XdE", ClientAttempts.Attempt.http("VISIONOS", 403));
        ClientAttempts.record("--3Ga7i6XdE", ClientAttempts.Attempt.ok("TV_SAMSUNG"));
        setField(controller, "mFormatVideoId", "--3Ga7i6XdE");
        setField(controller, "mFormatClient", "TV_SAMSUNG");
        setField(controller, "mPendingPick", "VISIONOS");
        setField(controller, "mPendingPickVideoId", "--3Ga7i6XdE");

        try {
            controller.addPickedClient(PlayerFailure.create(RuntimeEnvironment.getApplication(), PlayerFailure.KIND_TRACK_LOAD_ERROR)).record();
            // Where it was moved to ran: nothing more said
            setField(controller, "mFormatClient", "VISIONOS");
            controller.addPickedClient(PlayerFailure.create(RuntimeEnvironment.getApplication(), PlayerFailure.KIND_TRACK_LOAD_ERROR)).record();

            assertEquals("VISIONOS http_403", mLog.readAll().get(0).getJSONObject("details").getString("movedClientFailed"));
            assertFalse(mLog.readAll().get(1).has("details") && mLog.readAll().get(1).getJSONObject("details").has("movedClientFailed"));
        } finally {
            ClientAttempts.clear("--3Ga7i6XdE");
        }
    }

    /**
     * CVA62TES #3, #4: "VISIONOS unplayable" didn't tell a bot check from a stream the client doesn't have. The moved client's answer
     * comes with its status and reason, and a request that couldn't connect with why.
     */
    @Test
    public void theMovedClientsAnswerComesWithItsStatusAndReason() {
        List<ClientAttempts.Attempt> attempts = Arrays.asList(
                ClientAttempts.Attempt.http("TV", 403),
                ClientAttempts.Attempt.unplayable("VISIONOS", "LOGIN_REQUIRED", "Sign in to confirm you're not a bot"),
                ClientAttempts.Attempt.ok("TV_SAMSUNG"));

        assertEquals("VISIONOS unplayable LOGIN_REQUIRED: Sign in to confirm you're not a bot",
                VideoLoaderController.describeClientAttempt("VISIONOS", attempts));
        // As before
        assertEquals("TV http_403", VideoLoaderController.describeClientAttempt("TV", attempts));
        assertEquals("WEB not asked", VideoLoaderController.describeClientAttempt("WEB", attempts));
    }

    /**
     * Its last attempt, when it was asked more than once (e.g. the fetch's second round)
     */
    @Test
    public void theMovedClientsLastAttemptIsTold() {
        List<ClientAttempts.Attempt> attempts = Arrays.asList(
                ClientAttempts.Attempt.unplayable("VISIONOS", "LOGIN_REQUIRED", "Sign in to confirm you're not a bot"),
                ClientAttempts.Attempt.http("VISIONOS", 403));

        assertEquals("VISIONOS http_403", VideoLoaderController.describeClientAttempt("VISIONOS", attempts));
    }

    /**
     * Moved to MWEB, it played there only to stop at the attestation wall: not asked first when it's opened again, and the pick waiting
     * to be confirmed isn't once it plays there. Another video's, or another client's, stays.
     */
    @Test
    public void aClientPickThatStoppedAtTheAttestationWallIsForgotten() throws Exception {
        PlayingController controller = new PickingController(video("Gp_c7blMwZE"));
        setField(controller, "mFormatVideoId", "Gp_c7blMwZE");
        setField(controller, "mFormatClient", "MWEB");
        setField(controller, "mPendingPick", "MWEB");
        setField(controller, "mPendingPickVideoId", "Gp_c7blMwZE");
        VideoClientPicks.remember(RuntimeEnvironment.getApplication(), "Gp_c7blMwZE", "MWEB");
        VideoClientPicks.remember(RuntimeEnvironment.getApplication(), "8aJEcMj1AOg", "MWEB");

        controller.forgetWallClientPick();
        controller.onPlay();

        assertNull(VideoClientPicks.get(RuntimeEnvironment.getApplication(), "Gp_c7blMwZE"));
        assertEquals("MWEB", VideoClientPicks.get(RuntimeEnvironment.getApplication(), "8aJEcMj1AOg"));

        // Moved on to WEB since: its own pick stays
        setField(controller, "mFormatClient", "WEB");
        VideoClientPicks.remember(RuntimeEnvironment.getApplication(), "Gp_c7blMwZE", "IOS");
        controller.forgetWallClientPick();

        assertEquals("IOS", VideoClientPicks.get(RuntimeEnvironment.getApplication(), "Gp_c7blMwZE"));
    }

    /**
     * Moved to TV_SAMSUNG for no playable video, and it has none either: its sound alone played, before the user was told or after. Not
     * asked first when it's opened again either way.
     */
    @Test
    public void aClientPickWithNoPlayableVideoEitherIsntRemembered() throws Exception {
        PlayingController controller = new PickingController(video("Gp_c7blMwZE"));
        setField(controller, "mFormatVideoId", "Gp_c7blMwZE");
        setField(controller, "mFormatClient", "TV_SAMSUNG");

        // Told, then the sound plays (READY)
        setField(controller, "mPendingPick", "TV_SAMSUNG");
        setField(controller, "mPendingPickVideoId", "Gp_c7blMwZE");
        controller.forgetWallClientPick();
        controller.onPlay();
        assertNull(VideoClientPicks.get(RuntimeEnvironment.getApplication(), "Gp_c7blMwZE"));

        // The sound plays first, then it's told
        setField(controller, "mPendingPick", "TV_SAMSUNG");
        setField(controller, "mPendingPickVideoId", "Gp_c7blMwZE");
        controller.onPlay();
        assertEquals("confirmed as it played", "TV_SAMSUNG", VideoClientPicks.get(RuntimeEnvironment.getApplication(), "Gp_c7blMwZE"));
        controller.forgetWallClientPick();
        assertNull(VideoClientPicks.get(RuntimeEnvironment.getApplication(), "Gp_c7blMwZE"));
    }

    /**
     * Moved for no playable video to a client that gives sound alone (no video tracks: nothing told): its sound playing doesn't
     * confirm it, its first video frame does. A frame of another client's formats, or of another video's, doesn't.
     */
    @Test
    public void aClientPickForNoPlayableVideoIsRememberedAtAVideoFrameOnly() throws Exception {
        PlayingController controller = new PickingController(video("q3Rz7mXk2Lw"));
        setField(controller, "mFormatVideoId", "q3Rz7mXk2Lw");
        setField(controller, "mFormatClient", "TV_SAMSUNG");
        setField(controller, "mPendingPick", "TV_SAMSUNG");
        setField(controller, "mPendingPickVideoId", "q3Rz7mXk2Lw");
        controller.markPickNeedsVideoFrame();

        controller.onPlay(); // the sound alone READY
        assertNull("sound alone", VideoClientPicks.get(RuntimeEnvironment.getApplication(), "q3Rz7mXk2Lw"));

        setField(controller, "mFormatClient", "TV");
        controller.onVideoFrameRendered();
        assertNull("another client's formats", VideoClientPicks.get(RuntimeEnvironment.getApplication(), "q3Rz7mXk2Lw"));

        setField(controller, "mFormatClient", "TV_SAMSUNG");
        setField(controller, "mFormatVideoId", "8aJEcMj1AOg");
        controller.onVideoFrameRendered();
        assertNull("another video's formats", VideoClientPicks.get(RuntimeEnvironment.getApplication(), "q3Rz7mXk2Lw"));

        setField(controller, "mFormatVideoId", "q3Rz7mXk2Lw");
        controller.onVideoFrameRendered();
        assertEquals("TV_SAMSUNG", VideoClientPicks.get(RuntimeEnvironment.getApplication(), "q3Rz7mXk2Lw"));
    }

    /**
     * Moved for another reason (e.g. stalls): a frame shown before it plays (paused, buffering) doesn't confirm it, its play does, once
     */
    @Test
    public void anOrdinaryClientPickIsntRememberedAtAFrameBeforeItPlays() throws Exception {
        PlayingController controller = new PickingController(video("q3Rz7mXk2Lw"));
        setField(controller, "mFormatVideoId", "q3Rz7mXk2Lw");
        setField(controller, "mFormatClient", "TV_SAMSUNG");
        setField(controller, "mPendingPick", "TV_SAMSUNG");
        setField(controller, "mPendingPickVideoId", "q3Rz7mXk2Lw");

        controller.onVideoFrameRendered();

        assertNull(VideoClientPicks.get(RuntimeEnvironment.getApplication(), "q3Rz7mXk2Lw"));
        assertTrue("still pending", controller.isMovedForVideo());

        controller.onPlay();

        assertEquals("TV_SAMSUNG", VideoClientPicks.get(RuntimeEnvironment.getApplication(), "q3Rz7mXk2Lw"));
        assertFalse(controller.isMovedForVideo());
    }

    /**
     * Moved to a client that plays its video: remembered once it plays there, as before
     */
    @Test
    public void aClientPickThatPlaysIsRemembered() throws Exception {
        PlayingController controller = new PickingController(video("Gp_c7blMwZE"));
        setField(controller, "mFormatVideoId", "Gp_c7blMwZE");
        setField(controller, "mFormatClient", "TV_SAMSUNG");
        setField(controller, "mPendingPick", "TV_SAMSUNG");
        setField(controller, "mPendingPickVideoId", "Gp_c7blMwZE");

        controller.onPlay();

        assertEquals("TV_SAMSUNG", VideoClientPicks.get(RuntimeEnvironment.getApplication(), "Gp_c7blMwZE"));
    }

    /**
     * The clients after it are tried, a few: then it's only reloaded, as before
     */
    @Test
    public void aLiveStreamWithNothingToPlaySwitchesTheClientAFewTimes() throws Exception {
        TestController controller = new TestController(video("WsDyRAPFBC8"));
        MediaItemFormatInfo live = formatInfo(true, "OK");

        assertTrue(isLiveClientToSwitch(controller, live));
        assertTrue(isLiveClientToSwitch(controller, live));
        assertTrue(isLiveClientToSwitch(controller, live));
        assertFalse(isLiveClientToSwitch(controller, live));

        // Another live stream: its own tries
        assertTrue(isLiveClientToSwitch(new TestController(video("d8Oc90QevaI")), live));
    }

    /**
     * VCKH1W13 #1, Z16EV9TS #1: TV had the live stream, the probe of its head timed out twice, and the app said TV had nothing to
     * play it from and went through three more clients. The answer says the probe's server didn't answer, with its host.
     */
    @Test
    public void aLiveStreamWhoseHeadProbeTimedOutIsntAClientWithNothingToPlay() {
        Map<String, Object> values = new HashMap<>();
        values.put("isLive", true);
        values.put("getPlayabilityStatus", "OK");
        values.put("getLiveHeadFailure", "timed out (rr5---sn-4g5e6nzl.googlevideo.com)");

        assertEquals("timed out (rr5---sn-4g5e6nzl.googlevideo.com)", VideoLoaderController.getLiveHeadFailure(formatInfo(values)));
        // A client with nothing to play, as before
        assertNull(VideoLoaderController.getLiveHeadFailure(formatInfo(true, "OK")));

        // Not a stream the client says doesn't play, nor a video
        values.put("getPlayabilityStatus", "LIVE_STREAM_OFFLINE");
        assertNull(VideoLoaderController.getLiveHeadFailure(formatInfo(values)));
        values.put("getPlayabilityStatus", "OK");
        values.put("isLive", false);
        assertNull(VideoLoaderController.getLiveHeadFailure(formatInfo(values)));
    }

    /**
     * Its head's server didn't answer: another client at once, its stream on other servers. No second try of the same client.
     */
    @Test
    public void aHeadProbeThatTimedOutSwitchesTheClientAtOnce() throws Exception {
        TestController controller = new TestController(video("cyfOotF6cTs"));
        Map<String, Object> values = new HashMap<>();
        values.put("isLive", true);
        values.put("getPlayabilityStatus", "OK");
        values.put("getLiveHeadFailure", "timed out (rr5---sn-4g5e6nzl.googlevideo.com)");
        values.put("isLiveHeadProbed", true);

        assertTrue(isLiveClientToSwitch(controller, formatInfo(values)));
    }

    /**
     * YB67TAES #3: a stall's reload kept the AV1 decoder from before the stall, which took 16 buffers and showed nothing for 10.2 s. A
     * stall's reload has its video decoder made anew; any other reload keeps it.
     */
    @Test
    public void aStallsReloadHasItsVideoDecoderMadeAnew() {
        assertTrue(VideoLoaderController.isStallReason(PlayerFailure.KIND_STALL));
        assertTrue(VideoLoaderController.isStallReason(PlaybackHealth.KIND_STALLS));
        assertFalse(VideoLoaderController.isStallReason(PlayerFailure.KIND_ENGINE_ERROR));
        assertFalse(VideoLoaderController.isStallReason(PlayerFailure.KIND_EMPTY_FORMATS));
        assertFalse(VideoLoaderController.isStallReason(null));
    }

    /**
     * The failure's record says the probe timed out and with which server: it had the formats' kinds only, which read as a client
     * with nothing to play
     */
    @Test
    public void anEmptyFormatsFailureSaysItsHeadProbeTimedOut() {
        assertEquals("timed out (rr5---sn-4g5e6nzl.googlevideo.com)",
                VideoLoaderController.describeHeadProbe("timed out (rr5---sn-4g5e6nzl.googlevideo.com)", true));
        assertEquals("not asked: timed out (rr5---sn-4g5e6nzl.googlevideo.com)",
                VideoLoaderController.describeHeadProbe("timed out (rr5---sn-4g5e6nzl.googlevideo.com)", false));
        assertNull(VideoLoaderController.describeHeadProbe(null, false));
        assertNull(VideoLoaderController.describeHeadProbe(null, true));
    }

    /**
     * Opened again, or another live stream of the channel: straight to the client that came after the first
     */
    @Test
    public void aLiveStreamTheFirstClientHadNothingForStartsOnTheNextOne() throws Exception {
        Map<String, Object> values = new HashMap<>();
        values.put("isLive", true);
        values.put("getPlayabilityStatus", "OK");
        values.put("getChannelId", "channel");
        TestController controller = new TestController(video("WsDyRAPFBC8"));
        assertTrue(isLiveClientToSwitch(controller, formatInfo(values)));

        // Left for another video: the switch is undone, and only that
        Video other = video("regular");
        resetLiveClientSwitch(controller, other);
        assertNull(getField(controller, "mLiveSwitchVideoId"));

        // The same stream, not known as live yet (e.g. a link)
        resetLiveClientSwitch(controller, video("WsDyRAPFBC8"));
        assertEquals("WsDyRAPFBC8", getField(controller, "mLiveSwitchVideoId"));
        assertEquals(1, getField(controller, "mLiveClientSwitches"));

        resetLiveClientSwitch(controller, other);

        // The channel's: only when live, a regular video of it plays on the first client
        Video channelVideo = video("channelVideo");
        channelVideo.channelId = "channel";
        resetLiveClientSwitch(controller, channelVideo);
        assertNull(getField(controller, "mLiveSwitchVideoId"));

        Video channelLive = video("channelLive");
        channelLive.channelId = "channel";
        channelLive.isLive = true;
        resetLiveClientSwitch(controller, channelLive);
        assertEquals("channelLive", getField(controller, "mLiveSwitchVideoId"));
    }

    /**
     * None of them had it: nothing's known to work for the next time
     */
    @Test
    public void aLiveStreamNoClientHadIsNotRemembered() throws Exception {
        TestController controller = new TestController(video("WsDyRAPFBC8"));
        MediaItemFormatInfo live = formatInfo(true, "OK");

        for (int i = 0; i < 4; i++) {
            isLiveClientToSwitch(controller, live);
        }

        assertTrue(((Map<?, ?>) getField(controller, "mLiveSwitches")).isEmpty());
    }

    /**
     * Not live (e.g. a premiere yet to start), or not playable as the client says: no other client has it either
     */
    @Test
    public void onlyALiveStreamThatPlaysSwitchesTheClient() throws Exception {
        TestController controller = new TestController(video("upcoming"));

        assertFalse(isLiveClientToSwitch(controller, formatInfo(false, "OK")));
        assertFalse(isLiveClientToSwitch(controller, formatInfo(true, "LIVE_STREAM_OFFLINE")));
    }

    /**
     * What the answer had, of what the player plays from: tells TV's SABR-only answer from an empty one
     */
    @Test
    public void anEmptyFormatsFailureSaysWhatTheFormatsHad() throws Exception {
        Map<String, Object> values = new HashMap<>();
        values.put("isLive", true);
        values.put("getStartTimeMs", 0L);
        values.put("containsSabrFormats", true);
        values.put("getServerAbrStreamingUrl", "https://rr1---sn-test.googlevideo.com/videoplayback");
        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlayerFailure.KIND_EMPTY_FORMATS);

        Method method = VideoLoaderController.class.getDeclaredMethod("addMediaDetails", PlayerFailure.class, MediaItemFormatInfo.class);
        method.setAccessible(true);
        method.invoke(null, failure, formatInfo(values));
        failure.record();

        JSONObject details = mLog.readAll().get(0).getJSONObject("details");
        assertTrue(details.getBoolean("live"));
        assertEquals(0, details.getLong("startTimeMs"));
        assertTrue(details.getBoolean("sabrFormats"));
        assertFalse(details.getBoolean("dashFormats"));
        assertFalse(details.getBoolean("hlsManifest"));
        assertFalse(details.getBoolean("dashManifest"));
        assertFalse(details.getBoolean("urlFormats"));
        assertTrue(details.getBoolean("serverAbrUrl"));
    }

    /**
     * Played again after its streams expired (e.g. a night's pause, K3F6GAY6 #15): fetched again first, once for those formats
     */
    @Test
    public void playedAgainWithItsStreamsExpiringItsFetchedAgain() throws Exception {
        PlayingController controller = new PlayingController(video("bNAlycU0Xzg"));
        setFormats(controller, "bNAlycU0Xzg", System.currentTimeMillis() + MediaItemFormatInfo.STREAMS_EXPIRE_MARGIN_MS - 1_000);

        controller.onPlay();
        controller.onPlay();

        assertEquals(1, controller.mReloads);
    }

    @Test
    public void playedAgainWithTimeLeftItPlaysOn() throws Exception {
        PlayingController controller = new PlayingController(video("bNAlycU0Xzg"));
        setFormats(controller, "bNAlycU0Xzg", System.currentTimeMillis() + 2 * VideoLoaderController.RESUME_REFRESH_BEFORE_EXPIRY_MS);
        controller.onPlay();

        // Unknown, or of another video
        setFormats(controller, "bNAlycU0Xzg", 0);
        controller.onPlay();
        setFormats(controller, "another", System.currentTimeMillis() - 1_000);
        controller.onPlay();

        // A live stream's manifest is fetched again by the player
        PlayingController live = new PlayingController(video("WsDyRAPFBC8"));
        live.getVideo().isLive = true;
        setFormats(live, "WsDyRAPFBC8", System.currentTimeMillis() - 1_000);
        live.onPlay();

        assertEquals(0, controller.mReloads);
        assertEquals(0, live.mReloads);
    }

    /**
     * Resumed 7.6 min before its streams expired, a video played 8 min and the server stopped it for a reload (FARAJV5R #100): a SABR
     * video's are fetched again while it plays on, once for those formats
     */
    @Test
    public void resumedNearItsStreamsExpiryASabrVideoPlaysOnWithThemFetchedAgain() throws Exception {
        long expireTimeMs = System.currentTimeMillis() + 6 * 60 * 60_000L;
        StreamsController controller = new StreamsController(video("Y_K5gB18npY"), true, true);
        setSabrFormats(controller, "Y_K5gB18npY", System.currentTimeMillis() + 8 * 60_000);
        controller.mFetched = streams("TV", expireTimeMs);

        controller.onPlay();
        controller.onPlay();

        assertEquals(1, controller.mFetches);
        assertEquals(1, controller.mRefreshed.size());
        assertSame(controller.mFetched, controller.mRefreshed.get(0));
        assertEquals(0, controller.mReloads);
        assertEquals(expireTimeMs, getField(controller, "mStreamsExpireTimeMs"));
    }

    /**
     * Of another client, not taken by the player (e.g. other formats), or not fetched: reloaded, as before
     */
    @Test
    public void resumedWithStreamsThatCantBePlayedOnWithItsReloaded() throws Exception {
        StreamsController otherClient = new StreamsController(video("Y_K5gB18npY"), true, true);
        setSabrFormats(otherClient, "Y_K5gB18npY", System.currentTimeMillis() + 8 * 60_000);
        otherClient.mFetched = streams("WEB", System.currentTimeMillis() + 6 * 60 * 60_000L);
        otherClient.onPlay();

        StreamsController notTaken = new StreamsController(video("Y_K5gB18npY"), true, false);
        setSabrFormats(notTaken, "Y_K5gB18npY", System.currentTimeMillis() + 8 * 60_000);
        notTaken.mFetched = streams("TV", System.currentTimeMillis() + 6 * 60 * 60_000L);
        notTaken.onPlay();

        StreamsController notFetched = new StreamsController(video("Y_K5gB18npY"), true, true);
        setSabrFormats(notFetched, "Y_K5gB18npY", System.currentTimeMillis() + 8 * 60_000);
        notFetched.onPlay();

        assertEquals(1, otherClient.mReloads);
        assertTrue(otherClient.mRefreshed.isEmpty());
        assertEquals(1, notTaken.mReloads);
        assertEquals(1, notFetched.mFetches);
        assertEquals(1, notFetched.mReloads);
    }

    /**
     * Less than a minute left, the streams fetched again might come after the ones in use expired: reloaded at once
     */
    @Test
    public void resumedWithinAMinuteOfItsStreamsExpiryASabrVideoIsReloaded() throws Exception {
        StreamsController controller = new StreamsController(video("Y_K5gB18npY"), true, true);
        setSabrFormats(controller, "Y_K5gB18npY", System.currentTimeMillis() + 30_000);
        controller.mFetched = streams("TV", System.currentTimeMillis() + 6 * 60 * 60_000L);

        controller.onPlay();

        assertEquals(0, controller.mFetches);
        assertEquals(1, controller.mReloads);
    }

    /**
     * Played through the time its streams expire (6 h after they were fetched, SmartTube #6478): fetched again 5 min before and played
     * on with. Then again before those expire.
     */
    @Test
    public void aPlayingSabrVideosStreamsAreFetchedAgainBeforeTheyExpire() throws Exception {
        long expireTimeMs = System.currentTimeMillis() + VideoLoaderController.STREAMS_REFRESH_BEFORE_EXPIRY_MS + 10_000;
        StreamsController controller = new StreamsController(video("Y_K5gB18npY"), true, true);
        setSabrFormats(controller, "Y_K5gB18npY", expireTimeMs);
        controller.mFetched = streams("TV", expireTimeMs + 6 * 60 * 60_000L);

        scheduleStreamsRefresh(controller);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(9));
        assertEquals(0, controller.mFetches);

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));
        assertEquals(1, controller.mFetches);
        assertEquals(1, controller.mRefreshed.size());
        assertEquals(0, controller.mReloads);
        assertEquals(expireTimeMs + 6 * 60 * 60_000L, getField(controller, "mStreamsExpireTimeMs"));

        // The next time is the new streams'
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(11));
        assertEquals(1, controller.mFetches);
    }

    /**
     * Paused (onPlay sees to them when it plays again), or not over SABR (a URL's streams are fetched again by a reload): not fetched
     * while it plays. Not played on with, the server's ask for a reload at their expiry reloads it, as before.
     */
    @Test
    public void streamsAreOnlyFetchedAgainWhileASabrVideoPlays() throws Exception {
        long expireTimeMs = System.currentTimeMillis() + VideoLoaderController.STREAMS_REFRESH_BEFORE_EXPIRY_MS + 1_000;
        StreamsController paused = new StreamsController(video("Y_K5gB18npY"), false, true);
        setSabrFormats(paused, "Y_K5gB18npY", expireTimeMs);
        scheduleStreamsRefresh(paused);

        StreamsController dash = new StreamsController(video("Y_K5gB18npY"), true, true);
        setSabrFormats(dash, "Y_K5gB18npY", expireTimeMs);
        setField(dash, "mFormatProtocol", PlayerFailure.PROTOCOL_DASH);
        scheduleStreamsRefresh(dash);

        StreamsController notTaken = new StreamsController(video("Y_K5gB18npY"), true, false);
        setSabrFormats(notTaken, "Y_K5gB18npY", expireTimeMs);
        notTaken.mFetched = streams("TV", expireTimeMs + 6 * 60 * 60_000L);
        scheduleStreamsRefresh(notTaken);

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));

        assertEquals(0, paused.mFetches);
        assertEquals(0, dash.mFetches);
        assertEquals(1, notTaken.mFetches);
        assertEquals(0, notTaken.mReloads);
        assertEquals(expireTimeMs, getField(notTaken, "mStreamsExpireTimeMs"));
    }

    /**
     * A stopped video is left a second before its end. At its length, whole seconds past its media (9lKpEOEbr0U: 1972 s of
     * 1971.719 s), the player never got ready over DASH, and the stall check reloaded it from 0:00
     */
    @Test
    public void aStoppedVideoIsLeftASecondBeforeItsEnd() throws Exception {
        assertEquals(1_971_000L, stopPlayback(video("9lKpEOEbr0U"), 1_972_000));
    }

    @Test
    public void aStoppedLiveStreamIsLeftAtItsEnd() throws Exception {
        Video live = video("WsDyRAPFBC8");
        live.isLive = true;

        assertEquals(7_200_000L, stopPlayback(live, 7_200_000));
    }

    /**
     * Not known yet (unset), or too short to go back from: where it was left before
     */
    @Test
    public void aStoppedVideoWithoutALengthToGoBackFromIsLeftAtItsEnd() throws Exception {
        assertEquals(-1L, stopPlayback(video("unknown"), -1));
        assertEquals(800L, stopPlayback(video("short"), 800));
    }

    /**
     * A live stream that ended (see ErrorFixerController#checkLiveEnd) was left prepared at its end, its loader asking for the segments
     * past it, whose 404s and SABR backoffs were recorded as failures after the end (RFH1606Q #10-#12, #81, #110): its player is
     * stopped, once the other controllers have had the end (e.g. its position saved). Not when it plays again meanwhile.
     */
    @Test
    public void aLiveStreamThatEndedIsStoppedAfterItsEnd() throws Exception {
        LiveEndController controller = new LiveEndController(endedLive("WsDyRAPFBC8"));

        stopPlayback(controller);

        assertFalse(controller.mPlayWhenReady);
        assertEquals(0, controller.mResets);
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(1, controller.mResets);
        // Not sent to its end: nothing's left to load there
        assertTrue(controller.mSeeks.isEmpty());

        LiveEndController playedAgain = new LiveEndController(endedLive("WsDyRAPFBC8"));
        stopPlayback(playedAgain);
        playedAgain.mPlayWhenReady = true;
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(0, playedAgain.mResets);
    }

    /**
     * Stopped, its player has no media to play: a play loads it again, once, as what the server has of it now. Only that stream's, and
     * only while its player has nothing to play.
     */
    @Test
    public void aPlayLoadsTheStoppedLiveStreamAgain() throws Exception {
        Video live = endedLive("WsDyRAPFBC8");
        LiveEndController controller = new LiveEndController(live);
        stopPlayback(controller);
        shadowOf(Looper.getMainLooper()).idle();

        // Another video's play, or one with media: the player's own
        controller.mVideo = video("another");
        controller.onPlayClicked();
        controller.mVideo = live;
        controller.mContainsMedia = true;
        controller.onPlayClicked();
        assertEquals(0, controller.mReloads);

        controller.mContainsMedia = false;
        controller.onPlayClicked();
        controller.onPlayClicked();
        assertEquals(1, controller.mReloads);

        // Not stopped (e.g. an error ended it, see ErrorFixerController): the player's own
        LiveEndController notStopped = new LiveEndController(endedLive("WsDyRAPFBC8"));
        notStopped.mContainsMedia = false;
        notStopped.onPlayClicked();
        assertEquals(0, notStopped.mReloads);
    }

    /**
     * A reload marks the video it opens again: it stays where it was (see VideoStateController)
     */
    @Test
    public void aReloadMarksTheVideoItOpensAgain() {
        Video video = video("9lKpEOEbr0U");
        Video[] opened = {null};
        PlaybackView player = stub(PlaybackView.class, Collections.<String, Object>singletonMap("isEngineInitialized", true));
        TestController controller = new TestController(video) {
            @Override
            public PlaybackView getPlayer() {
                return player;
            }

            @Override
            protected PlayerEventListener getMainController() {
                return (PlayerEventListener) Proxy.newProxyInstance(PlayerEventListener.class.getClassLoader(),
                        new Class<?>[]{PlayerEventListener.class}, (proxy, method, args) -> {
                            if ("onNewVideo".equals(method.getName())) {
                                opened[0] = (Video) args[0];
                            }

                            return method.getReturnType() == boolean.class ? false : null;
                        });
            }
        };

        controller.reloadVideo(0);
        shadowOf(Looper.getMainLooper()).idle();

        assertTrue(opened[0] == video && video.fromReload);
    }

    /**
     * DQCZYZHS #47: a 30 s wait's reload ran 14 s after the video played again, and restarted it. The reload at the end of a wait is
     * dropped when the video plays before it; another reload isn't.
     */
    @Test
    public void aWaitsReloadIsDroppedWhenTheVideoPlaysBeforeIt() {
        Video video = video("_HIVkXSExo4");
        int[] opened = {0};
        PlaybackView player = stub(PlaybackView.class, Collections.<String, Object>singletonMap("isEngineInitialized", true));
        TestController controller = new TestController(video) {
            @Override
            public PlaybackView getPlayer() {
                return player;
            }

            @Override
            protected PlayerEventListener getMainController() {
                return (PlayerEventListener) Proxy.newProxyInstance(PlayerEventListener.class.getClassLoader(),
                        new Class<?>[]{PlayerEventListener.class}, (proxy, method, args) -> {
                            if ("onNewVideo".equals(method.getName())) {
                                opened[0]++;
                            }

                            return method.getReturnType() == boolean.class ? false : null;
                        });
            }
        };

        controller.reloadVideoAfterWait(30_000, PlayerFailure.KIND_STALL);
        idle(16_000);
        assertTrue(controller.isFixPending());
        assertTrue(controller.cancelWaitReload());
        assertFalse(controller.isFixPending());
        idle(30_000);
        assertEquals(0, opened[0]);

        controller.reloadVideo(5_000, PlayerFailure.KIND_STALL);
        assertFalse("not a wait's", controller.cancelWaitReload());
        idle(5_000);
        assertEquals(1, opened[0]);

        // Its time came: run
        controller.reloadVideoAfterWait(5_000, PlayerFailure.KIND_STALL);
        idle(5_000);
        assertEquals(2, opened[0]);
        assertFalse(controller.cancelWaitReload());
    }

    /**
     * A key pressed while the error fixer's engine restart waits puts it off till the keys stop (RESTART_AFTER_KEYS_MS), never sooner
     * than it was due, and it's still a fix pending meanwhile. Cancelled, the fixes that end in restart_engine never ran while the user
     * pressed keys (TZGYENAR #2, D5ZZKPFW #1 and #3, EQ82C19S #1; GJ60PAC4 #2 played on the dropping format 17 min after).
     */
    @Test
    public void aKeyPressPutsTheFixersRestartOffTillTheKeysStop() {
        RestartController controller = new RestartController(video("9TJXo63g6JA"));

        // Due in 5 s, a key 1 s in: at its time
        controller.restartEngine(5_000, PlayerFailure.KIND_STALL);
        idle(1_000);
        controller.onKeyDown(KeyEvent.KEYCODE_DPAD_DOWN);
        assertTrue(controller.isFixPending());
        idle(3_999);
        assertEquals(0, controller.mRestarts);
        idle(1);
        assertEquals(1, controller.mRestarts);

        // Due in 1 s, a key every 0.9 s: once they stop
        controller.restartEngine(1_000, PlayerFailure.KIND_STALL);

        for (int i = 0; i < 3; i++) {
            idle(900);
            controller.onKeyDown(KeyEvent.KEYCODE_DPAD_DOWN);
        }

        idle(VideoLoaderController.RESTART_AFTER_KEYS_MS - 1);
        assertEquals(1, controller.mRestarts);
        assertTrue(controller.isFixPending());
        idle(1);
        assertEquals(2, controller.mRestarts);
        assertFalse(controller.isFixPending());
    }

    /**
     * What a key still cancels: a restart without a reason, as upstream does for the user's navigation. One with a reason the keys put
     * off is cancelled only as the other fixes are (e.g. the live stream it was for ended, see ErrorFixerController#checkLiveEnd).
     */
    @Test
    public void aKeyPressCancelsOnlyARestartWithoutAReason() {
        RestartController controller = new RestartController(video("9TJXo63g6JA"));

        controller.restartEngine(1_000);
        controller.onKeyDown(KeyEvent.KEYCODE_DPAD_DOWN);
        assertFalse(controller.isFixPending());
        idle(10_000);
        assertEquals(0, controller.mRestarts);

        controller.restartEngine(1_000, PlayerFailure.KIND_STALL);
        controller.onKeyDown(KeyEvent.KEYCODE_DPAD_DOWN);
        controller.cancelPendingFixes();
        idle(10_000);
        assertEquals(0, controller.mRestarts);

        controller.restartEngine(1_000, PlayerFailure.KIND_STALL);
        controller.onKeyDown(KeyEvent.KEYCODE_DPAD_DOWN);
        idle(10_000);
        assertEquals(1, controller.mRestarts);
    }

    /**
     * E3RZYG50: "Premieres in 88 minutes" was reloaded every 30 s. Reloaded after half the time left, 10 min at most: the reload after
     * it starts comes 30 s after at most.
     */
    @Test
    public void aPremiereIsReloadedAfterHalfTheTimeLeft() {
        long nowMs = 1_793_975_507_000L; // 2026-11-06T14:31:47Z
        MediaItemFormatInfo inAnHour = premiere("2026-11-06T15:31:47+00:00");
        MediaItemFormatInfo in6Minutes = premiere("2026-11-06T14:37:47+00:00");
        MediaItemFormatInfo inAMinute = premiere("2026-11-06T14:32:47+00:00");

        assertEquals(10 * 60_000, VideoLoaderController.getEmptyFormatsReloadMs(inAnHour, nowMs));
        assertEquals(3 * 60_000, VideoLoaderController.getEmptyFormatsReloadMs(in6Minutes, nowMs));
        assertEquals(30_000, VideoLoaderController.getEmptyFormatsReloadMs(inAMinute, nowMs));
    }

    /**
     * Past its time (it's late), or with none, it's reloaded every 30 s, as one with no formats is
     */
    @Test
    public void aPremiereWithoutTimeLeftIsReloadedEvery30Seconds() {
        long nowMs = 1_793_975_507_000L; // 2026-11-06T14:31:47Z

        assertEquals(30_000, VideoLoaderController.getEmptyFormatsReloadMs(premiere("2026-11-06T14:00:00+00:00"), nowMs));
        assertEquals(30_000, VideoLoaderController.getEmptyFormatsReloadMs(premiere(null), nowMs));
        assertEquals(30_000, VideoLoaderController.getEmptyFormatsReloadMs(premiere("not a time"), nowMs));
    }

    /**
     * The start time of a video that isn't waiting to start doesn't make it wait longer
     */
    @Test
    public void aVideoWithNoFormatsIsReloadedEvery30Seconds() {
        Map<String, Object> values = new HashMap<>();
        values.put("getPlayabilityStatus", "OK");
        values.put("getStartTimestamp", "2026-11-06T15:31:47+00:00");

        assertEquals(30_000, VideoLoaderController.getEmptyFormatsReloadMs(formatInfo(values), 1_793_975_507_000L));
        assertFalse(VideoLoaderController.isUpcoming(formatInfo(values)));
        assertTrue(VideoLoaderController.isUpcoming(premiere(null)));
    }

    /**
     * Repeat one after an error ended the video (see ErrorFixerController#runEngineErrorAction): the player is idle, where a seek
     * doesn't play. Reloaded from its start.
     */
    @Test
    public void repeatOneOfAVideoAnErrorEndedReloadsItFromItsStart() throws Exception {
        RepeatController controller = new RepeatController(video("9TJXo63g6JA"), false);

        applyPlaybackMode(controller, PlayerConstants.PLAYBACK_MODE_ONE);

        assertEquals(1, controller.mReloads);
        assertTrue(controller.mSeeks.isEmpty());
        assertEquals(0, VideoStateService.instance(RuntimeEnvironment.getApplication()).getByVideoId("9TJXo63g6JA").positionMs);
    }

    /**
     * Ended as usual: back to its start in the same player
     */
    @Test
    public void repeatOneOfAVideoThatEndedSeeksToItsStart() throws Exception {
        RepeatController controller = new RepeatController(video("b1Cchyj6bZw"), true);

        applyPlaybackMode(controller, PlayerConstants.PLAYBACK_MODE_ONE);

        assertEquals(0, controller.mReloads);
        assertEquals(Collections.singletonList(0L), controller.mSeeks);
    }

    /**
     * Down on the last of its Shorts group's cards: it waits for the group's next page, never opens YouTube's next video (SmartTube
     * #6490), and opens the next Short once the page has it
     */
    @Test
    public void theLastShortOfItsGroupOpensTheNextOnceTheGroupsNextPageHasIt() throws Exception {
        Video current = video("lastShort");
        current.nextMediaItem = SimpleMediaItem.from(video("regular"));
        NextController controller = new NextController(current, true);

        controller.loadNext();

        assertTrue(controller.mOpened.isEmpty());
        assertEquals(1, controller.mSuggestions.mNextShortCallbacks.size());

        controller.mSuggestions.mNext = video("nextShort");
        controller.mSuggestions.mNextShortCallbacks.get(0).run();

        assertEquals(1, controller.mOpened.size());
        assertEquals("nextShort", controller.mOpened.get(0).videoId);
    }

    /**
     * Another video without a next one yet waits for YouTube's, as before: no Shorts page is loaded
     */
    @Test
    public void anotherVideoWithoutANextLoadsNoShortsPage() throws Exception {
        NextController controller = new NextController(video("regular"), false);

        controller.loadNext();

        assertTrue(controller.mSuggestions.mNextShortCallbacks.isEmpty());
        assertTrue(controller.mOpened.isEmpty());
    }

    /**
     * YFYMBQ6A (electriceel#157): the one load of the video's metadata, which says what plays next, failed behind a proxy, and the end
     * of the video waited for it for good, "Please wait while data is loading…" over the last frame. It's asked again, said why, and
     * the next video opens once it's known.
     */
    @Test
    public void theEndOfAVideoWhoseMetadataFailedAsksAgainAndOpensTheNextOnceKnown() throws Exception {
        NextController controller = new NextController(video("current"), false);
        controller.mSuggestions.mError = "HTTP 429 (www.youtube.com)";
        controller.mSuggestions.mIsPending = true;

        applyPlaybackMode(controller, PlayerConstants.PLAYBACK_MODE_ALL);

        assertEquals(Collections.singletonList(Plays.METADATA_END), controller.mSuggestions.mRequests);
        assertEquals("Can't load the next video: HTTP 429 (www.youtube.com). Trying again…", ShadowToast.getTextOfLatestToast());

        // Still loading: it waits
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3));
        assertTrue(controller.mOpened.isEmpty());

        controller.mSuggestions.mIsPending = false;
        controller.mSuggestions.mNext = video("next");
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));

        assertEquals(1, controller.mOpened.size());
        assertEquals("next", controller.mOpened.get(0).videoId);
    }

    /**
     * Asked again, it still failed: the user is told why, and it no longer waits. Next asks again, and its wait opens the next video
     * too.
     */
    @Test
    public void theWaitForTheNextVideoGivesUpWithWhyAndNextAsksAgain() throws Exception {
        NextController controller = new NextController(video("current"), false);

        applyPlaybackMode(controller, PlayerConstants.PLAYBACK_MODE_ALL);

        assertEquals("Please wait while data is loading…", ShadowToast.getTextOfLatestToast());

        controller.mSuggestions.mError = "refused (www.youtube.com)";
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));

        assertEquals("Can't load the next video: refused (www.youtube.com). Press Next to try again",
                ShadowToast.getTextOfLatestToast());
        int toasts = ShadowToast.shownToastCount();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(30));
        assertEquals("no more waiting", toasts, ShadowToast.shownToastCount());

        controller.mSuggestions.mIsPending = true;
        controller.loadNext();

        assertEquals(Arrays.asList(Plays.METADATA_END, Plays.METADATA_NEXT), controller.mSuggestions.mRequests);
        controller.mSuggestions.mIsPending = false;
        controller.mSuggestions.mNext = video("next");
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));

        assertEquals("next", controller.mOpened.get(0).videoId);
    }

    private static void applyPlaybackMode(TestController controller, int playbackMode) throws Exception {
        Method method = VideoLoaderController.class.getDeclaredMethod("applyPlaybackModeInt", Video.class, int.class);
        method.setAccessible(true);
        method.invoke(controller, controller.getVideo(), playbackMode);
    }

    private static MediaItemFormatInfo premiere(String startTimestamp) {
        Map<String, Object> values = new HashMap<>();
        values.put("getPlayabilityStatus", "LIVE_STREAM_OFFLINE");
        values.put("getPlayabilityReason", "Premieres in 88 minutes");
        values.put("getStartTimestamp", startTimestamp);

        return formatInfo(values);
    }

    /**
     * @return where the player was sent
     */
    private static long stopPlayback(Video video, long durationMs) throws Exception {
        long[] positionMs = {Long.MIN_VALUE};
        PlaybackView player = (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(), new Class<?>[]{PlaybackView.class},
                (proxy, method, args) -> {
                    if ("getDurationMs".equals(method.getName())) {
                        return durationMs;
                    } else if ("setPositionMs".equals(method.getName())) {
                        positionMs[0] = (long) args[0];
                    }

                    return method.getReturnType() == boolean.class ? false : null;
                });
        TestController controller = new TestController(video) {
            @Override
            public PlaybackView getPlayer() {
                return player;
            }
        };

        stopPlayback(controller);

        return positionMs[0];
    }

    private static void stopPlayback(VideoLoaderController controller) throws Exception {
        Method method = VideoLoaderController.class.getDeclaredMethod("stopPlayback");
        method.setAccessible(true);
        method.invoke(controller);
    }

    private static void idle(long ms) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
    }

    /**
     * A live stream whose end came (see Video#isLiveEnd)
     */
    private static Video endedLive(String videoId) {
        Video video = video(videoId);
        video.isLive = true;
        video.isLiveEnd = true;
        return video;
    }

    /**
     * Streams given for 6 h, as YouTube's are
     */
    private static void setFormats(VideoLoaderController controller, String videoId, long streamsExpireTimeMs) throws Exception {
        setField(controller, "mFormatVideoId", videoId);
        setField(controller, "mStreamsExpireTimeMs", streamsExpireTimeMs);
        setField(controller, "mStreamsLifetimeMs", 6 * 60 * 60_000L);
    }

    private static void setSabrFormats(VideoLoaderController controller, String videoId, long streamsExpireTimeMs) throws Exception {
        setFormats(controller, videoId, streamsExpireTimeMs);
        setField(controller, "mFormatProtocol", PlayerFailure.PROTOCOL_SABR);
        setField(controller, "mFormatClient", "TV");
    }

    private static void scheduleStreamsRefresh(VideoLoaderController controller) throws Exception {
        Method method = VideoLoaderController.class.getDeclaredMethod("scheduleStreamsRefresh");
        method.setAccessible(true);
        method.invoke(controller);
    }

    /**
     * Fetched again, of the client: expiring at the time given
     */
    private static MediaItemFormatInfo streams(String client, long streamsExpireTimeMs) {
        Map<String, Object> values = new HashMap<>();
        values.put("getClientInfo", stub(MediaItemFormatInfo.ClientInfo.class, Collections.<String, Object>singletonMap("getClientName", client)));
        values.put("getStreamsExpireTimeMs", streamsExpireTimeMs);

        return formatInfo(values);
    }

    /**
     * XZ10DNFN (7 opens), HSF08C05 (87): the ready formats of an open that starts the player screen waited at the end of the main
     * thread's queue, 8-13 messages and 120-250 ms after the engine was up. They're the queue's next message, after the load returns;
     * the progress bar's show the load queued runs ahead of them, not after (it would show the bar over what they hide it for).
     */
    @Test
    public void prefetchedFormatsAreBroughtAheadOfTheMessagesQueuedBeforeThem() throws Exception {
        List<String> ran = new ArrayList<>();
        ProgressController controller = new ProgressController(video("bNAlycU0Xzg"), ran);
        setField(controller, "mPrefetchedFormatInfo", Observable.just(formatInfo(new HashMap<>())));
        setField(controller, "mPrefetchVideoId", "bNAlycU0Xzg");
        // As the load does before it takes them (see loadFormatInfo), then a message of the screen's start
        queueProgressBar(controller);
        Utils.sHandler.post(() -> ran.add("the screen's message"));

        takeFormatInfoObserve(controller, video("bNAlycU0Xzg")).subscribe(formatInfo -> ran.add("formats"));

        assertEquals(Collections.emptyList(), ran);

        shadowOf(Looper.getMainLooper()).idle();

        assertEquals(Arrays.asList("progress bar true", "formats", "the screen's message"), ran);
        // Taken once: a reload fetches them again
        assertNull(getField(controller, "mPrefetchedFormatInfo"));
    }

    /**
     * A prefetch that failed tells so ahead of the queue as well, the bar's show before it: the load's error hides the bar
     */
    @Test
    public void aFailedPrefetchIsBroughtAheadWithTheProgressBarShownFirst() throws Exception {
        List<String> ran = new ArrayList<>();
        ProgressController controller = new ProgressController(video("bNAlycU0Xzg"), ran);
        setField(controller, "mPrefetchedFormatInfo", Observable.error(new IllegalStateException("no formats")));
        setField(controller, "mPrefetchVideoId", "bNAlycU0Xzg");
        queueProgressBar(controller);
        Utils.sHandler.post(() -> ran.add("the screen's message"));

        takeFormatInfoObserve(controller, video("bNAlycU0Xzg")).subscribe(formatInfo -> ran.add("formats"),
                error -> ran.add(error.getMessage()));
        shadowOf(Looper.getMainLooper()).idle();

        assertEquals(Arrays.asList("progress bar true", "no formats", "the screen's message"), ran);
    }

    /**
     * Not prefetched (e.g. the poToken was still to make), or a prefetch still on its way: they come from the fetch's thread straight
     * to the front of the queue, not through its end first, the bar's show the load queued before them
     */
    @Test
    public void fetchedFormatsAreBroughtAheadOfTheMessagesQueuedBeforeThem() throws Exception {
        List<String> ran = new ArrayList<>();
        ProgressController controller = new ProgressController(video("bNAlycU0Xzg"), ran);
        PublishSubject<MediaItemFormatInfo> fetch = PublishSubject.create();
        controller.mFetch = fetch;
        queueProgressBar(controller);
        Utils.sHandler.post(() -> ran.add("the screen's message"));

        takeFormatInfoObserve(controller, video("bNAlycU0Xzg")).subscribe(formatInfo -> ran.add("formats"));
        fetch.onNext(formatInfo(new HashMap<>()));
        fetch.onComplete();
        shadowOf(Looper.getMainLooper()).idle();

        assertEquals(Arrays.asList("progress bar true", "formats", "the screen's message"), ran);

        // A prefetch still on its way when the load takes it
        ran.clear();
        PublishSubject<MediaItemFormatInfo> prefetch = PublishSubject.create();
        Observable<MediaItemFormatInfo> cached = prefetch.cache();
        cached.subscribe(formatInfo -> {}, error -> {}); // as prefetchFormatInfo starts it
        setField(controller, "mPrefetchedFormatInfo", cached);
        setField(controller, "mPrefetchVideoId", "bNAlycU0Xzg");
        queueProgressBar(controller);
        Utils.sHandler.post(() -> ran.add("the screen's message"));

        takeFormatInfoObserve(controller, video("bNAlycU0Xzg")).subscribe(formatInfo -> ran.add("prefetched formats"));
        prefetch.onNext(formatInfo(new HashMap<>()));
        prefetch.onComplete();
        shadowOf(Looper.getMainLooper()).idle();

        assertEquals(Arrays.asList("progress bar true", "prefetched formats", "the screen's message"), ran);
    }

    /**
     * Formats that took a while: the bar's show the load queued ran long before, and something hid the bar since (e.g. the end of the
     * suggestions' load). It isn't shown again as they arrive.
     */
    @Test
    public void formatsThatTookAWhileDontShowTheBarAgain() throws Exception {
        List<String> ran = new ArrayList<>();
        ProgressController controller = new ProgressController(video("bNAlycU0Xzg"), ran);
        PublishSubject<MediaItemFormatInfo> fetch = PublishSubject.create();
        controller.mFetch = fetch;
        queueProgressBar(controller);

        takeFormatInfoObserve(controller, video("bNAlycU0Xzg")).subscribe(formatInfo -> ran.add("formats"));
        shadowOf(Looper.getMainLooper()).idle();
        controller.getPlayer().showProgressBar(false);
        fetch.onNext(formatInfo(new HashMap<>()));
        fetch.onComplete();
        shadowOf(Looper.getMainLooper()).idle();

        assertEquals(Arrays.asList("progress bar true", "progress bar false", "formats"), ran);
    }

    /**
     * As the load does before it takes the formats (see loadFormatInfo)
     */
    private static void queueProgressBar(VideoLoaderController controller) throws Exception {
        setField(controller, "mIsProgressBarQueued", true);
        Utils.post((Runnable) getField(controller, "mShowProgressBar"));
    }

    @SuppressWarnings("unchecked")
    private static Observable<MediaItemFormatInfo> takeFormatInfoObserve(VideoLoaderController controller, Video video) throws Exception {
        Method method = VideoLoaderController.class.getDeclaredMethod("takeFormatInfoObserve", Video.class);
        method.setAccessible(true);

        return (Observable<MediaItemFormatInfo>) method.invoke(controller, video);
    }

    private static void setField(VideoLoaderController controller, String name, Object value) throws Exception {
        java.lang.reflect.Field field = VideoLoaderController.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(controller, value);
    }

    private static boolean isLiveClientToSwitch(VideoLoaderController controller, MediaItemFormatInfo formatInfo) throws Exception {
        Method method = VideoLoaderController.class.getDeclaredMethod("isLiveClientToSwitch", MediaItemFormatInfo.class);
        method.setAccessible(true);

        return (boolean) method.invoke(controller, formatInfo);
    }

    private static void resetPickedClient(VideoLoaderController controller, Video video) throws Exception {
        Method method = VideoLoaderController.class.getDeclaredMethod("resetPickedClient", Video.class);
        method.setAccessible(true);
        method.invoke(controller, video);
    }

    private static void resetPickedStreamType(VideoLoaderController controller, Video video) throws Exception {
        Method method = VideoLoaderController.class.getDeclaredMethod("resetPickedStreamType", Video.class);
        method.setAccessible(true);
        method.invoke(controller, video);
    }

    private static void showPickedStreamTypeFallback(VideoLoaderController controller, MediaItemFormatInfo formatInfo) throws Exception {
        Method method = VideoLoaderController.class.getDeclaredMethod("showPickedStreamTypeFallback", MediaItemFormatInfo.class);
        method.setAccessible(true);
        method.invoke(controller, formatInfo);
    }

    private static void showPickedClientFallback(VideoLoaderController controller, MediaItemFormatInfo formatInfo) throws Exception {
        Method method = VideoLoaderController.class.getDeclaredMethod("showPickedClientFallback", MediaItemFormatInfo.class);
        method.setAccessible(true);
        method.invoke(controller, formatInfo);
    }

    private static void resetLiveClientSwitch(VideoLoaderController controller, Video video) throws Exception {
        Method method = VideoLoaderController.class.getDeclaredMethod("resetLiveClientSwitch", Video.class);
        method.setAccessible(true);
        method.invoke(controller, video);
    }

    private static Object getField(VideoLoaderController controller, String name) throws Exception {
        java.lang.reflect.Field field = VideoLoaderController.class.getDeclaredField(name);
        field.setAccessible(true);

        return field.get(controller);
    }

    private static MediaItemFormatInfo formatInfo(boolean isLive, String status) {
        Map<String, Object> values = new HashMap<>();
        values.put("isLive", isLive);
        values.put("getPlayabilityStatus", status);

        return formatInfo(values);
    }

    /**
     * By method name; the defaults (false, 0, null) for the others
     */
    private static MediaItemFormatInfo formatInfo(Map<String, Object> values) {
        return stub(MediaItemFormatInfo.class, values);
    }

    /**
     * By method name; the defaults (false, 0, null) for the others
     */
    private static <T> T stub(Class<T> type, Map<String, Object> values) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
            if (values.containsKey(method.getName())) {
                return values.get(method.getName());
            }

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
        }));
    }

    private static Video video(String videoId) {
        Video video = new Video();
        video.videoId = videoId;
        return video;
    }

    private static class TestController extends VideoLoaderController {
        private final Video mVideo;

        private TestController(Video video) {
            mVideo = video;
        }

        @Override
        public Video getVideo() {
            return mVideo;
        }
    }

    /**
     * At the end of a 3:21.8 video: its seeks and reloads are counted, not done
     */
    private static class RepeatController extends TestController {
        private final List<Long> mSeeks = new ArrayList<>();
        private final PlaybackView mPlayer;
        private int mReloads;

        /**
         * @param containsMedia false for a player an error left idle
         */
        private RepeatController(Video video, boolean containsMedia) {
            super(video);
            setAltContext(RuntimeEnvironment.getApplication());
            Map<String, Object> values = new HashMap<>();
            values.put("containsMedia", containsMedia);
            values.put("getDurationMs", 201_800L);
            values.put("getPositionMs", 201_300L);
            values.put("getSpeed", 1.0f);
            PlaybackView stub = stub(PlaybackView.class, values);
            mPlayer = (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(), new Class<?>[]{PlaybackView.class},
                    (proxy, method, args) -> {
                        if ("setPositionMs".equals(method.getName())) {
                            mSeeks.add((long) args[0]);
                        }

                        return method.invoke(stub, args);
                    });
        }

        @Override
        public PlaybackView getPlayer() {
            return mPlayer;
        }

        @Override
        public void reloadVideo(int delayMs) {
            mReloads++;
        }
    }

    /**
     * With a player: its engine restarts are counted, not done
     */
    private static class RestartController extends TestController {
        private final PlaybackView mPlayer;
        private int mRestarts;

        private RestartController(Video video) {
            super(video);
            PlaybackView stub = stub(PlaybackView.class, new HashMap<>());
            mPlayer = (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(), new Class<?>[]{PlaybackView.class},
                    (proxy, method, args) -> {
                        if ("restartEngine".equals(method.getName())) {
                            mRestarts++;
                        }

                        return method.invoke(stub, args);
                    });
        }

        @Override
        public PlaybackView getPlayer() {
            return mPlayer;
        }
    }

    /**
     * A 2 h live stream at its end, playing: what its player is told is recorded, and its reloads are counted, not done
     */
    private static class LiveEndController extends VideoLoaderController {
        private final List<Long> mSeeks = new ArrayList<>();
        private final PlaybackView mPlayer;
        private Video mVideo;
        private boolean mPlayWhenReady = true;
        private boolean mContainsMedia = true;
        private int mResets;
        private int mReloads;

        private LiveEndController(Video video) {
            mVideo = video;
            PlaybackView stub = stub(PlaybackView.class, Collections.<String, Object>singletonMap("getDurationMs", 7_200_000L));
            mPlayer = (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(), new Class<?>[]{PlaybackView.class},
                    (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "setPlayWhenReady":
                                mPlayWhenReady = (boolean) args[0];
                                return null;
                            case "getPlayWhenReady":
                                return mPlayWhenReady;
                            case "containsMedia":
                                return mContainsMedia;
                            case "resetPlayerState":
                                mResets++;
                                mContainsMedia = false;
                                return null;
                            case "setPositionMs":
                                mSeeks.add((long) args[0]);
                                return null;
                        }

                        return method.invoke(stub, args);
                    });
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
        public void reloadVideo(int delayMs) {
            mReloads++;
        }
    }

    /**
     * With a player: its reloads are counted, not done
     */
    private static class ToldController extends PlayingController {
        private final List<String> mTold = new ArrayList<>();
        private final VideoStateController mStates = new VideoStateController() {
            @Override
            void startVolume(Video item) {
                mTold.add("volume of " + item.videoId);
            }
        };
        private final ErrorFixerController mErrorFixer = new ErrorFixerController() {
            @Override
            void onChannelKnown() {
                mTold.add("channel " + PlaybackRules.instance(RuntimeEnvironment.getApplication()).getChannelId());
                throw new IllegalStateException("Enough");
            }
        };

        private ToldController(Video video) {
            super(video);
            setAltContext(RuntimeEnvironment.getApplication());
        }

        @Override
        Observable<MediaItemFormatInfo> fetchFormatInfo(String videoId) {
            mTold.add("fetch");
            return Observable.never();
        }

        @Override
        protected <T extends PlayerEventListener> T getController(Class<T> clazz) {
            return clazz == VideoStateController.class ? clazz.cast(mStates) : clazz == ErrorFixerController.class ? clazz.cast(mErrorFixer) : null;
        }
    }

    private static class PlayingController extends TestController {
        private final PlaybackView mPlayer = stub(PlaybackView.class, new HashMap<>());
        int mReloads;

        private PlayingController(Video video) {
            super(video);
        }

        @Override
        public PlaybackView getPlayer() {
            return mPlayer;
        }

        @Override
        public void reloadVideo(int delayMs) {
            mReloads++;
        }
    }

    /**
     * Playing (or paused) a SABR video: the streams it fetches again are the ones given (none: the fetch fails), and the player plays on
     * with them or not
     */
    private static class StreamsController extends PlayingController {
        private final List<MediaItemFormatInfo> mRefreshed = new ArrayList<>();
        private final PlaybackView mSabrPlayer;
        private MediaItemFormatInfo mFetched;
        private int mFetches;

        private StreamsController(Video video, boolean isPlaying, boolean isTaken) {
            super(video);
            PlaybackView stub = stub(PlaybackView.class, Collections.<String, Object>singletonMap("isPlaying", isPlaying));
            mSabrPlayer = (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(), new Class<?>[]{PlaybackView.class},
                    (proxy, method, args) -> {
                        if ("refreshSabr".equals(method.getName())) {
                            mRefreshed.add((MediaItemFormatInfo) args[0]);
                            return isTaken;
                        }

                        return method.invoke(stub, args);
                    });
        }

        @Override
        public PlaybackView getPlayer() {
            return mSabrPlayer;
        }

        @Override
        Observable<MediaItemFormatInfo> fetchStreams(String videoId) {
            mFetches++;
            return mFetched != null ? Observable.just(mFetched) : Observable.error(new IllegalStateException("offline"));
        }
    }

    /**
     * Asked for the next video: the suggestions give the one set (none: null), and its Shorts group's next page waits (see
     * SuggestionsController.loadNextShort); the videos it opens are recorded, not opened
     */
    private static class NextController extends PlayingController {
        private final List<Video> mOpened = new ArrayList<>();
        private final NextSuggestions mSuggestions;
        private final PlayerEventListener mMain = (PlayerEventListener) Proxy.newProxyInstance(PlayerEventListener.class.getClassLoader(),
                new Class<?>[]{PlayerEventListener.class}, (proxy, method, args) -> {
                    if ("onNewVideo".equals(method.getName())) {
                        mOpened.add((Video) args[0]);
                    }

                    return null;
                });

        private NextController(Video video, boolean isShortsGroupPlaying) throws Exception {
            super(video);
            setAltContext(RuntimeEnvironment.getApplication());
            mSuggestions = new NextSuggestions(isShortsGroupPlaying);
            setField(this, "mSuggestionsController", mSuggestions);
        }

        @Override
        protected PlayerEventListener getMainController() {
            return mMain;
        }
    }

    private static class NextSuggestions extends SuggestionsController {
        private final List<Runnable> mNextShortCallbacks = new ArrayList<>();
        private final boolean mIsShortsGroupPlaying;
        private Video mNext;
        /**
         * What asked for the metadata again (see requestMetadata), in order
         */
        private final List<String> mRequests = new ArrayList<>();
        private boolean mIsPending;
        private String mError;

        @Override
        public void requestMetadata(Video video, String trigger) {
            mRequests.add(trigger);
        }

        @Override
        public boolean isMetadataPending() {
            return mIsPending;
        }

        @Override
        public String getMetadataError() {
            return mError;
        }

        private NextSuggestions(boolean isShortsGroupPlaying) {
            mIsShortsGroupPlaying = isShortsGroupPlaying;
        }

        @Override
        public Video getNext() {
            return mNext;
        }

        @Override
        public boolean isShortsGroupPlaying() {
            return mIsShortsGroupPlaying;
        }

        @Override
        public void loadNextShort(Runnable onNextShort) {
            mNextShortCallbacks.add(onNextShort);
        }
    }

    /**
     * Its player tells each show and hide of the progress bar, in the order of what ran
     */
    private static class ProgressController extends TestController {
        private final PlaybackView mPlayer;
        /**
         * What a fetch of the formats gives (see fetchFormatInfo)
         */
        private Observable<MediaItemFormatInfo> mFetch = Observable.error(new IllegalStateException("not fetched in tests"));

        private ProgressController(Video video, List<String> ran) {
            super(video);
            mPlayer = (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(), new Class<?>[]{PlaybackView.class},
                    (proxy, method, args) -> {
                        if ("showProgressBar".equals(method.getName())) {
                            ran.add("progress bar " + args[0]);
                        }

                        return method.getReturnType() == boolean.class ? false : null;
                    });
        }

        @Override
        public PlaybackView getPlayer() {
            return mPlayer;
        }

        @Override
        Observable<MediaItemFormatInfo> fetchFormatInfo(String videoId) {
            return mFetch;
        }
    }

    /**
     * With the app's context, for what it says (see MessageHelpers)
     */
    private static class PickingController extends PlayingController {
        private PickingController(Video video) {
            super(video);
            setAltContext(RuntimeEnvironment.getApplication());
        }
    }
}
