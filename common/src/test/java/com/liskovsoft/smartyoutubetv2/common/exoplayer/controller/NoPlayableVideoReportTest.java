package com.liskovsoft.smartyoutubetv2.common.exoplayer.controller;

import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;

import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlayerFailure;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlayerFailureLog;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.LooperMode;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

/**
 * The selector's report of no playable video, queued for the main thread, told of the source it was of only (see
 * ExoPlayerController#postNoPlayableVideo)
 */
@RunWith(RobolectricTestRunner.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class NoPlayableVideoReportTest {
    private ExoPlayerController mController;
    private final List<String> mTold = new ArrayList<>();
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
    public void reportOfThisSource_toldOnce() {
        mController.postNoPlayableVideo();
        mController.postNoPlayableVideo();
        idle();

        assertEquals(1, mTold.size());
        assertEquals(PlayerFailure.KIND_NO_PLAYABLE_VIDEO, mTold.get(0));
    }

    @Test
    public void queuedThenAnotherSourceOpened_dropped_itsOwnStillTold() {
        mController.postNoPlayableVideo(); // A's
        mController.onSourceGone(); // B opened (or A reloaded)
        idle();

        assertEquals("A's isn't told as B's", 0, mTold.size());

        mController.postNoPlayableVideo(); // B's own
        idle();

        assertEquals(1, mTold.size());
    }

    @Test
    public void queuedThenReleased_dropped() {
        mController.postNoPlayableVideo();
        mController.release();
        idle();

        assertEquals(0, mTold.size());
    }

    private static PlayerTweaksData getTweaks() {
        return PlayerTweaksData.instance(RuntimeEnvironment.getApplication());
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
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
