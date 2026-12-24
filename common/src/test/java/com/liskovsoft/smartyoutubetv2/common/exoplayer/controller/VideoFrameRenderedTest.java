package com.liskovsoft.smartyoutubetv2.common.exoplayer.controller;

import static org.junit.Assert.assertEquals;

import com.google.android.exoplayer2.analytics.AnalyticsListener;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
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

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;

/**
 * The first video frame told on to the controllers
 */
@RunWith(RobolectricTestRunner.class)
public class VideoFrameRenderedTest {
    private ExoPlayerController mController;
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
