package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import com.google.android.exoplayer2.video.VideoFrameRateHint;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.AutoFrameRateHelper;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.lang.reflect.Proxy;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * What the video surface tells the display (see AutoFrameRateController#getFrameRateHint)
 */
@RunWith(RobolectricTestRunner.class)
public class AutoFrameRateHintTest {
    private static final long LONG_MS = 10 * 60_000;
    private static final long SHORT_MS = 45_000;
    private boolean mSavedAfrEnabled;
    private boolean mSavedSkipShorts;

    @Before
    public void setUp() {
        mSavedAfrEnabled = getPlayerData().isAfrEnabled();
        mSavedSkipShorts = getPlayerData().isSkipShortsEnabled();
        getPlayerData().setSkipShortsEnabled(false);
        // The display the app's AFR switches (one mode, 60 Hz, in Robolectric)
        AutoFrameRateHelper.instance(RuntimeEnvironment.getApplication());
    }

    @After
    public void tearDown() {
        getPlayerData().setAfrEnabled(mSavedAfrEnabled);
        getPlayerData().setSkipShortsEnabled(mSavedSkipShorts);
    }

    /**
     * The app switches the display itself: on Android 12+ the surface tells the rate it stays in, only for a seamless switch
     */
    @Test
    @Config(sdk = 31)
    public void theAppsAfrTellsItsRateOnlyIfSeamless() {
        getPlayerData().setAfrEnabled(true);

        assertEquals(VideoFrameRateHint.ofRate(60f, VideoFrameRateHint.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS), hint(LONG_MS));
    }

    /**
     * On Android 11 any frame rate told may switch the display a second time (e.g. the Shield's own Match content frame rate)
     */
    @Test
    @Config(sdk = 30)
    public void theAppsAfrTellsNothingOnAndroid11() {
        getPlayerData().setAfrEnabled(true);

        assertNull(hint(LONG_MS));
    }

    /**
     * Without the app's AFR the system matches the display to the video, as the user set it
     */
    @Test
    @Config(sdk = 30)
    public void withoutTheAppsAfrTheVideoIsToldOnAndroid11() {
        getPlayerData().setAfrEnabled(false);

        assertEquals(VideoFrameRateHint.ofVideo(VideoFrameRateHint.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS), hint(LONG_MS));
        // Not for a short one: the switch may be a heavy one
        assertNull(hint(SHORT_MS));
    }

    /**
     * Never a heavy switch for a short video, whatever the user's setting
     */
    @Test
    @Config(sdk = 31)
    public void aShortVideoIsOnlySwitchedSeamlessly() {
        getPlayerData().setAfrEnabled(false);

        assertEquals(VideoFrameRateHint.ofVideo(VideoFrameRateHint.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS), hint(SHORT_MS));
    }

    private static VideoFrameRateHint hint(long durationMs) {
        TestController controller = new TestController(durationMs);

        return controller.getFrameRateHint();
    }

    private static PlayerData getPlayerData() {
        return PlayerData.instance(RuntimeEnvironment.getApplication());
    }

    private static class TestController extends AutoFrameRateController {
        private final PlaybackView mPlayer;

        private TestController(long durationMs) {
            setAltContext(RuntimeEnvironment.getApplication());
            mPlayer = player(durationMs);
        }

        @Override
        public PlaybackView getPlayer() {
            return mPlayer;
        }
    }

    private static PlaybackView player(long durationMs) {
        Video video = new Video();
        FormatItem format = (FormatItem) Proxy.newProxyInstance(FormatItem.class.getClassLoader(), new Class<?>[]{FormatItem.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getWidth":
                            return 1920;
                        case "getHeight":
                            return 1080;
                        case "getFrameRate":
                            return 24f;
                        case "getType":
                            return FormatItem.TYPE_VIDEO;
                        default:
                            return defaultValue(method.getReturnType());
                    }
                });

        return (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(), new Class<?>[]{PlaybackView.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getVideo":
                            return video;
                        case "getDurationMs":
                            return durationMs;
                        case "getVideoFormat":
                            return format;
                        default:
                            return defaultValue(method.getReturnType());
                    }
                });
    }

    private static Object defaultValue(Class<?> type) {
        if (type == boolean.class) {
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
    }
}
