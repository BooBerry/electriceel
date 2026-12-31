package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.os.Build.VERSION;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.ExoPlayerFactory;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.SimpleExoPlayer;
import com.google.android.exoplayer2.source.TrackGroup;
import com.google.android.exoplayer2.trackselection.FixedTrackSelection;
import com.google.android.exoplayer2.trackselection.TrackSelection;
import com.google.android.exoplayer2.trackselection.TrackSelectionArray;
import com.google.android.exoplayer2.util.MimeTypes;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.LiveEdge;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.UhdHelper;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.controller.ExoPlayerController;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The rows of the stats overlay (#222): each there without a video too, their names and the form of their values
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class DebugInfoManagerRowsTest {
    private Activity mActivity;
    private SimpleExoPlayer mPlayer;
    private DebugInfoManager mManager;
    private int mSavedEngine;

    @Before
    public void setUp() {
        mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        // The ExoPlayer row asks for Cronet's engine when it's chosen (see Utils#getEffectiveNetworkEngine): made with another test's
        // application, it fails Cronet's check that the application stays the same
        mSavedEngine = PlayerTweaksData.instance(mActivity).getPlayerDataSource();
        PlayerTweaksData.instance(mActivity).setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP);
        PlayerData.instance(mActivity).setAfrEnabled(false);
        mPlayer = ExoPlayerFactory.newSimpleInstance(mActivity);
        mManager = new DebugInfoManager(new FrameLayout(mActivity), mPlayer, new ExoPlayerInitializer(mActivity));
    }

    @After
    public void tearDown() {
        mPlayer.release();
        PlayerTweaksData.instance(mActivity).setPlayerDataSource(mSavedEngine);
    }

    /**
     * A row without a value isn't there, e.g. the video's without formats. One that had a value stays (e.g. while the next video loads):
     * it went, and the rows under it moved up.
     */
    @Test
    public void aRowWithoutAValue_isThereOnlyOnceItHadOne() throws Exception {
        update();

        for (String value : column("column2")) {
            assertFalse(value, value.matches("(?i)none( / none)*"));
        }

        List<String> before = column("column1");
        assertFalse(before.contains("Video resolution"));
        assertFalse(before.contains("Boot resolution"));
        assertEquals("none / none / 0s", valueOf("Dropped / Rendered / Buffer"));

        Format audio = Format.createAudioSampleFormat("251", MimeTypes.AUDIO_OPUS, "opus", 130_000, Format.NO_VALUE, 2, 48_000, null, null,
                0, null);
        ReflectionHelpers.setField(mPlayer, "audioFormat", audio);
        update();
        assertEquals("none / opus(251)", valueOf("Video / Audio codecs"));
        assertEquals("48000 Hz / 2", valueOf("Audio sample rate / channels"));

        ReflectionHelpers.setField(mPlayer, "audioFormat", null);
        update();
        assertEquals("none / none", valueOf("Video / Audio codecs"));
        assertEquals("none / none", valueOf("Audio sample rate / channels"));
        assertFalse(column("column1").contains("Video resolution"));
    }

    /**
     * Of the tracks selected, by their type: Opus in WebM beside a video in MP4
     */
    @Test
    public void theContainers() {
        Player player = playing("video/mp4", "audio/webm");
        assertEquals("mp4", DebugInfoManager.describeContainer(player, C.TRACK_TYPE_VIDEO));
        assertEquals("webm", DebugInfoManager.describeContainer(player, C.TRACK_TYPE_AUDIO));

        player = playing(null, "application/x-mpegURL");
        assertEquals("none", DebugInfoManager.describeContainer(player, C.TRACK_TYPE_VIDEO));
        assertEquals("hls", DebugInfoManager.describeContainer(player, C.TRACK_TYPE_AUDIO));
    }

    private static Player playing(String videoContainer, String audioContainer) {
        TrackSelectionArray selections = new TrackSelectionArray(select(audioContainer), null, select(videoContainer));
        int[] types = {C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_TEXT, C.TRACK_TYPE_VIDEO};

        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[] {Player.class}, (proxy, method, args) ->
                method.getName().equals("getCurrentTrackSelections") ? selections
                        : method.getName().equals("getRendererCount") ? (Object) types.length : types[(Integer) args[0]]);
    }

    private static TrackSelection select(String container) {
        return new FixedTrackSelection(new TrackGroup(Format.createContainerFormat("1", null, container, null, null, 1, 0, 0, null)), 0);
    }

    /**
     * Subtitles have a row only while they show: none without a video
     */
    @Test
    public void noSubtitles_noSubtitleRows() throws Exception {
        update();

        assertFalse(column("column1").contains("Subtitles"));
        assertFalse(column("column1").contains("Second subtitles"));
    }

    /**
     * On a live stream only, under the buffer
     */
    @Test
    public void theLiveRow() throws Exception {
        Video video = new Video();
        PlayerEventListener listener = (PlayerEventListener) Proxy.newProxyInstance(PlayerEventListener.class.getClassLoader(),
                new Class<?>[] {PlayerEventListener.class}, (proxy, method, args) -> method.getReturnType() == boolean.class ? false : null);
        ExoPlayerController controller = new ExoPlayerController(mActivity, listener) {
            @Override
            public Video getVideo() {
                return video;
            }
        };
        mManager.setPlayerController(controller);
        String name = "Live (Type / Now / Set)";

        update();
        assertFalse(column("column1").contains(name));

        video.isLive = true;
        ReflectionHelpers.setStaticField(LiveEdge.class, "sLatency", "low (2s)");
        update();
        ReflectionHelpers.setStaticField(LiveEdge.class, "sLatency", null);
        assertEquals(column("column1").indexOf("Dropped / Rendered / Buffer") + 1, column("column1").indexOf(name));
        assertEquals("low (2s) / none", valueOf(name)); // nothing plays yet
    }

    @Test
    public void theDeviceRows() throws Exception {
        update();
        List<String> names = column("column1");

        for (String name : names) {
            assertTrue(name, name.length() <= 28);
        }

        int device = names.indexOf("Device name");
        String memory = "Memory (App / Free / Cache)";
        String app = mActivity.getString(R.string.app_name) + " / Android";
        assertEquals(Arrays.asList(app, "Device name", memory), names.subList(device - 1, device + 2));
        assertTrue(valueOf(app), valueOf(app).endsWith(" / " + VERSION.RELEASE + " (" + VERSION.SDK_INT + ")"));
        assertTrue(valueOf("Playback / Volume"), valueOf("Playback / Volume").matches("paused, idle / [\\d.]+ / [\\d.]+"));
        assertTrue(valueOf(memory), valueOf(memory).matches("\\d+ of \\d+mb / (none|[\\d.]+ of [\\d.]+gb) / (…|\\d+mb)"));
        assertTrue(valueOf("UI resolution / DPI"), valueOf("UI resolution / DPI").matches(".+ / \\d+"));
        assertEquals("3840x2160@60", DebugInfoManager.describeResolution(3840, 2160, 60.000004f));
        assertEquals("1920x1080@59.94", DebugInfoManager.describeResolution(1920, 1080, 59.940063f));
        assertEquals("1920x1080@23.976", DebugInfoManager.describeResolution(1920, 1080, 23.976025f));
    }

    /**
     * Each value on its own row, also without a value, in upstream's order. Turned on or off while it shows too.
     */
    @Test
    public void theFullOverlay() throws Exception {
        PlayerTweaksData data = PlayerTweaksData.instance(mActivity);
        ReflectionHelpers.setField(mManager, "mUhdHelper", new UhdHelper(mActivity)); // as shown
        update();
        List<String> compact = column("column1");
        data.setFullStatsEnabled(true);

        try {
            update();
            List<String> names = column("column1");
            assertEquals(Arrays.asList("Video id", "Video resolution"), names.subList(0, 2));
            int frames = names.indexOf("Dropped / Rendered frames");
            assertEquals(Arrays.asList("Dropped / Rendered frames", "Buffer size (seconds)", "Playback info", "Volume", "Display DPI",
                    "UI resolution", "Boot resolution", "Display mode (ID / Length)", "ExoPlayer", "Network",
                    mActivity.getString(R.string.app_name) + " version", "Device name", "Android (Version / SDK)", "Disk cache",
                    "Memory (Use / Max)", "System memory (Free / Total)"), names.subList(frames, frames + 16));
            assertEquals("AFR status", names.get(names.size() - 1));
            assertEquals("Disabled", valueOf("AFR status"));
            assertEquals("none", valueOf("Dropped / Rendered frames"));
            assertEquals("0", valueOf("Buffer size (seconds)"));
            assertEquals("paused=true, state=idle", valueOf("Playback info"));
            assertEquals("none", valueOf("Boot resolution"));
            assertEquals("engine=OkHttp, protocol=NONE", valueOf("ExoPlayer"));
        } finally {
            data.setFullStatsEnabled(false);
        }

        update();
        assertEquals(compact, column("column1"));
    }

    /**
     * The network's kind of address after the engine and the protocol
     */
    @Test
    public void theEngineTheProtocolAndTheNetwork() throws Exception {
        update();
        String value = valueOf("Engine / Protocol / Network");

        assertTrue(value, value.matches("OkHttp / NONE / (none|IPv4|IPv6|IPv4/IPv6)"));
    }

    @Test
    public void theWebInfoTellsThePoToken() throws Exception {
        update();

        assertTrue(valueOf("Web info"), valueOf("Web info").matches("client=.+, poToken=(true|false)"));
    }

    @Test
    public void theClientsPlaceInTheOrder() {
        List<String> order = Arrays.asList("TV", "VISIONOS", "TV_SAMSUNG");

        assertEquals("TV (1 / 3)", DebugInfoManager.describeClient("TV", order));
        assertEquals("TV_SAMSUNG (3 / 3)", DebugInfoManager.describeClient("TV_SAMSUNG", order));
        // Not in the order: the client alone
        assertEquals("default", DebugInfoManager.describeClient("default", order));
        assertEquals("TV", DebugInfoManager.describeClient("TV", null));
    }

    @Test
    public void theNetworkType() {
        assertEquals("IPv4/IPv6", DebugInfoManager.describeNetworkType(true, true));
        assertEquals("IPv4", DebugInfoManager.describeNetworkType(true, false));
        assertEquals("IPv6", DebugInfoManager.describeNetworkType(false, true));
        assertEquals("none", DebugInfoManager.describeNetworkType(false, false));
    }

    @Test
    public void theBrandBeforeTheDeviceName() {
        assertEquals("NVIDIA SHIELD Android TV (darcy)", DebugInfoManager.describeDeviceName("NVIDIA", "SHIELD Android TV",
                "SHIELD Android TV (darcy)"));
        // Once when the model starts with it
        assertEquals("Google TV Streamer (kirkwood)", DebugInfoManager.describeDeviceName("google", "Google TV Streamer",
                "Google TV Streamer (kirkwood)"));
        assertEquals("AFTKRT (kara)", DebugInfoManager.describeDeviceName("", "AFTKRT", "AFTKRT (kara)"));
        assertEquals("AFTKRT (kara)", DebugInfoManager.describeDeviceName(null, "AFTKRT", "AFTKRT (kara)"));
    }

    /**
     * Rows that fit keep the size. More rows than fit (e.g. 35 where 32 do): a smaller size at which they all fit.
     */
    @Test
    public void theTextShrinksToFit() {
        // A row 1.4 times its text's size, in whole pixels, as a font's heights are
        DebugInfoManager.RowHeight rowHeight = size -> (int) Math.ceil(size * 1.4f);
        // 32 rows at 24 px: 34 px each
        int screen = 32 * 34;

        assertEquals(24f, DebugInfoManager.fitTextSize(rowHeight, 24f, 32, screen), 0f);

        float size = DebugInfoManager.fitTextSize(rowHeight, 24f, 35, screen);
        assertTrue("size " + size, size < 24f);
        assertTrue("size " + size, 35 * rowHeight.at(size) <= screen);
        // No smaller than it needs: half a pixel more doesn't fit
        assertTrue("size " + size, 35 * rowHeight.at(size + 0.5f) > screen);
    }

    @Test
    public void theSystemMemoryInGb() {
        // 1.2 and 3 GiB
        assertEquals("1.2gb / 3.0gb", DebugInfoManager.describeSystemMemory(1_288_490_189L, 3_221_225_472L));
        assertEquals("none", DebugInfoManager.describeSystemMemory(0, 0));
    }

    /**
     * The whole overlay, as each refresh makes it
     */
    private void update() throws Exception {
        Method update = DebugInfoManager.class.getDeclaredMethod("updateAndPost");
        update.setAccessible(true);
        update.invoke(mManager);
    }

    private String valueOf(String name) throws Exception {
        int index = column("column1").indexOf(name);
        assertTrue(name + " isn't a row", index >= 0);

        return column("column2").get(index);
    }

    private List<String> column(String name) throws Exception {
        Field field = DebugInfoManager.class.getDeclaredField(name);
        field.setAccessible(true);
        ViewGroup column = (ViewGroup) field.get(mManager);
        List<String> texts = new ArrayList<>();

        for (int i = 0; i < column.getChildCount(); i++) {
            texts.add(((TextView) column.getChildAt(i)).getText().toString());
        }

        return texts;
    }
}
