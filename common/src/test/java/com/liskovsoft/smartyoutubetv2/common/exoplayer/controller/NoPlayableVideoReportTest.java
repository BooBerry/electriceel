package com.liskovsoft.smartyoutubetv2.common.exoplayer.controller;

import static org.junit.Assert.assertEquals;

import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.analytics.AnalyticsListener;
import com.google.android.exoplayer2.source.TrackGroup;
import com.google.android.exoplayer2.source.TrackGroupArray;
import com.google.android.exoplayer2.util.MimeTypes;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlayerFailure;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlayerFailureLog;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TrackSelectorManager;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

/**
 * The selector's report of no playable video told once the player has the tracks it was of, and only then (see
 * ExoPlayerController#onNoPlayableVideoTracks)
 */
@RunWith(RobolectricTestRunner.class)
public class NoPlayableVideoReportTest {
    private ExoPlayerController mController;
    private final List<String> mTold = new ArrayList<>();
    private int mFrames;
    @Rule
    public TemporaryFolder mFolder = new TemporaryFolder();
    private int mSavedEngine;

    @Before
    public void setUp() {
        PlayerFailureLog.useForTesting(mFolder.getRoot());
        // Cronet can't load under Robolectric
        mSavedEngine = getTweaks().getPlayerDataSource();
        getTweaks().setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP);
        PlayerEventListener listener = (PlayerEventListener) Proxy.newProxyInstance(PlayerEventListener.class.getClassLoader(),
                new Class<?>[] {PlayerEventListener.class}, (proxy, method, args) -> {
                    if ("onHealthFailure".equals(method.getName())) {
                        mTold.add((String) args[0]);
                    }

                    if ("onVideoFrameRendered".equals(method.getName())) {
                        mFrames++;
                    }

                    return defaultValue(method.getReturnType());
                });
        mController = new ExoPlayerController(RuntimeEnvironment.getApplication(), listener);
    }

    @After
    public void tearDown() {
        getTweaks().setPlayerDataSource(mSavedEngine);
        PlayerFailureLog.useForTesting(null);
    }

    @Test
    public void reportOfTheTracksThePlayerHas_toldOnce() throws Exception {
        TrackGroup a = video();

        report(a);
        mController.onNoPlayableVideoTracks(new TrackGroupArray(a, audio()));
        report(a); // selected again, e.g. a setting changed
        mController.onNoPlayableVideoTracks(new TrackGroupArray(a, audio()));

        assertEquals(1, mTold.size());
        assertEquals(PlayerFailure.KIND_NO_PLAYABLE_VIDEO, mTold.get(0));
    }

    @Test
    public void lateReportOfASourceReplaced_dropped_itsOwnStillTold() throws Exception {
        TrackGroup b = video();

        report(video()); // A's selection, done after B opened
        mController.onNoPlayableVideoTracks(new TrackGroupArray(b, audio()));

        assertEquals("A's isn't told as B's", 0, mTold.size());

        report(b); // B's own
        mController.onNoPlayableVideoTracks(new TrackGroupArray(b, audio()));

        assertEquals(1, mTold.size());
    }

    @Test
    public void reportOfTheSameVideoBeforeItsReload_dropped() throws Exception {
        report(video());
        // The reload's manifest: tracks equal to those before, not the same
        mController.onNoPlayableVideoTracks(new TrackGroupArray(video(), audio()));

        assertEquals(0, mTold.size());
    }

    @Test
    public void reportThenReleased_dropped() throws Exception {
        TrackGroup a = video();

        report(a);
        mController.release();
        mController.onNoPlayableVideoTracks(new TrackGroupArray(a, audio()));

        assertEquals(0, mTold.size());
    }

    /**
     * A video frame shown is told on (see VideoLoaderController#onVideoFrameRendered: a pick for no playable video confirmed by it)
     */
    @Test
    public void aVideoFrameShownIsTold() throws Exception {
        Field diagnostics = ExoPlayerController.class.getDeclaredField("mDiagnosticsListener");
        diagnostics.setAccessible(true);

        ((AnalyticsListener) diagnostics.get(mController)).onRenderedFirstFrame(null, null);

        assertEquals(1, mFrames);
    }

    /**
     * As the selector tells it, on the player's thread (see TrackSelectorManager#setOnNoPlayableVideo)
     */
    private void report(TrackGroup videoGroup) throws Exception {
        Field manager = ExoPlayerController.class.getDeclaredField("mTrackSelectorManager");
        manager.setAccessible(true);
        Field listener = TrackSelectorManager.class.getDeclaredField("mOnNoPlayableVideo");
        listener.setAccessible(true);
        ((TrackSelectorManager.OnNoPlayableVideo) listener.get(manager.get(mController))).onNoPlayableVideo(new TrackGroupArray(videoGroup));
    }

    private static TrackGroup video() {
        return new TrackGroup(Format.createVideoSampleFormat("399", MimeTypes.VIDEO_AV1, "av01.0.08M.08", Format.NO_VALUE,
                Format.NO_VALUE, 1920, 1080, 30, null, null));
    }

    private static TrackGroup audio() {
        return new TrackGroup(Format.createAudioSampleFormat("251", MimeTypes.AUDIO_OPUS, "opus", Format.NO_VALUE, Format.NO_VALUE, 2,
                48_000, null, null, 0, null));
    }

    private static PlayerTweaksData getTweaks() {
        return PlayerTweaksData.instance(RuntimeEnvironment.getApplication());
    }

    private static Object defaultValue(Class<?> type) {
        if (type == boolean.class) {
            return false;
        }

        if (type == int.class || type == long.class || type == float.class || type == double.class || type == short.class
                || type == byte.class || type == char.class) {
            return type == int.class ? 0 : type == long.class ? 0L : type == float.class ? 0f : type == double.class ? 0d
                    : type == short.class ? (short) 0 : type == byte.class ? (byte) 0 : (char) 0;
        }

        return null;
    }
}
