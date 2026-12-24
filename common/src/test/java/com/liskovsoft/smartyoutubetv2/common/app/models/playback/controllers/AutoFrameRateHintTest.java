package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import com.google.android.exoplayer2.video.VideoFrameRateHint;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.AutoFrameRateHelper;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.AfrStatus;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * What the video surface tells the display (see AutoFrameRateController#getFrameRateHint), as the player is given it at a load and
 * an apply (see AutoFrameRateController#updateHintAndBackend)
 */
@RunWith(RobolectricTestRunner.class)
public class AutoFrameRateHintTest {
    private static final long LONG_MS = 10 * 60_000;
    private static final long SHORT_MS = 45_000;
    private static final long TOO_SHORT_MS = 20_000;
    private boolean mSavedAfrEnabled;
    private boolean mSavedSkipShorts;

    @Before
    public void setUp() {
        mSavedAfrEnabled = getPlayerData().isAfrEnabled();
        mSavedSkipShorts = getPlayerData().isSkipShortsEnabled();
        getPlayerData().setSkipShortsEnabled(false);
        // The display the app's AFR switches (one mode, 60 Hz, in Robolectric), read afresh: not as another test left it
        AutoFrameRateHelper.resetInstance();
        AutoFrameRateHelper.instance(RuntimeEnvironment.getApplication());
    }

    @After
    public void tearDown() {
        getPlayerData().setAfrEnabled(mSavedAfrEnabled);
        getPlayerData().setSkipShortsEnabled(mSavedSkipShorts);
        // FIX: the shared state these tests leave (the display read, what the overlay was told) isn't left to the next tests
        AutoFrameRateHelper.resetInstance();
        AfrStatus.onBackend(null);
        AfrStatus.onModeSwitch(null);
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
     * With the app's AFR off nothing is told, on any Android version: the playback is as it was before Surface#setFrameRate was used
     */
    @Test
    @Config(sdk = 30)
    public void withoutTheAppsAfrNothingIsToldOnAndroid11() {
        getPlayerData().setAfrEnabled(false);

        assertNull(hint(LONG_MS));
        assertNull(hint(SHORT_MS));
    }

    @Test
    @Config(sdk = 31)
    public void withoutTheAppsAfrNothingIsToldOnAndroid12() {
        getPlayerData().setAfrEnabled(false);

        assertNull(hint(LONG_MS));
        assertNull(hint(SHORT_MS));
    }

    /**
     * With the app's AFR off the player isn't even given a hint of none: nothing reaches the renderer or the surface
     */
    @Test
    @Config(sdk = 31)
    public void withoutTheAppsAfrThePlayerIsGivenNothing() {
        getPlayerData().setAfrEnabled(false);
        TestController controller = new TestController(LONG_MS);

        controller.updateHintAndBackend();
        controller.updateHintAndBackend();

        assertTrue(controller.mHints.isEmpty());
    }

    /**
     * The AFR turned off after a hint was given: the hint is cleared once, then nothing more is given
     */
    @Test
    @Config(sdk = 31)
    public void aHintIsClearedOnceWhenTheAppsAfrIsTurnedOff() {
        getPlayerData().setAfrEnabled(true);
        TestController controller = new TestController(LONG_MS);
        controller.updateHintAndBackend();

        getPlayerData().setAfrEnabled(false);
        controller.updateHintAndBackend();
        controller.updateHintAndBackend();

        assertEquals(2, controller.mHints.size());
        assertEquals(VideoFrameRateHint.ofRate(60f, VideoFrameRateHint.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS), controller.mHints.get(0));
        assertNull(controller.mHints.get(1));
    }

    /**
     * The debug overlay's backend (see AutoFrameRateController#reportBackend)
     */
    @Test
    @Config(sdk = 31)
    public void theBackendOnAndroid12() {
        getPlayerData().setAfrEnabled(true);
        assertEquals("App: display mode switch + Surface.setFrameRate", backend(LONG_MS));
        // Under 30 s the app's AFR skips the video
        assertEquals("None (app AFR skipped for this video)", backend(TOO_SHORT_MS));

        getPlayerData().setAfrEnabled(false);
        assertEquals("None (app AFR off)", backend(LONG_MS));
    }

    @Test
    @Config(sdk = 30)
    public void theBackendOnAndroid11() {
        getPlayerData().setAfrEnabled(true);
        assertEquals("App: display mode switch", backend(LONG_MS));

        getPlayerData().setAfrEnabled(false);
        assertEquals("None (app AFR off)", backend(LONG_MS));
    }

    /**
     * Audit 3: a card's preview (see BasePlayerController#isEmbedPlayer) isn't given a hint of none: its clear stood for the player's,
     * whose surface, kept with its activity, told the frame rate of before on
     */
    @Test
    @Config(sdk = 31)
    public void aCardPreviewDoesntClearThePlayersHint() {
        getPlayerData().setAfrEnabled(true);
        TestController controller = new TestController(LONG_MS);
        controller.updateHintAndBackend();

        controller.mIsEmbed = true;
        controller.updateHintAndBackend();

        assertEquals(1, controller.mHints.size());

        // The player's next video without the app's AFR: its hint cleared
        controller.mIsEmbed = false;
        getPlayerData().setAfrEnabled(false);
        controller.updateHintAndBackend();

        assertEquals(2, controller.mHints.size());
        assertNull(controller.mHints.get(1));
    }

    /**
     * Audit 5: in PIP nothing is told: the PIP window's surface switched the display seamlessly under the Home screen
     */
    @Test
    @Config(sdk = 31)
    public void nothingIsToldInPip() {
        getPlayerData().setAfrEnabled(true);
        TestController controller = new TestController(LONG_MS);
        controller.mIsInPip[0] = true;

        controller.updateHintAndBackend();

        assertTrue(controller.mHints.isEmpty());
    }

    /**
     * Audit 5: cleared as the player goes into PIP, told again once it's full screen
     */
    @Test
    @Config(sdk = 31)
    public void theHintIsClearedInPipAndToldAgainOutOfIt() throws Exception {
        getPlayerData().setAfrEnabled(true);
        TestController controller = new TestController(LONG_MS);
        controller.updateHintAndBackend();
        Field loaded = AutoFrameRateController.class.getDeclaredField("mIsVideoLoaded");
        loaded.setAccessible(true);
        loaded.set(controller, true);

        controller.mIsInPip[0] = true;
        controller.onPlayerHidden();

        assertEquals(2, controller.mHints.size());
        assertNull(controller.mHints.get(1));

        controller.mIsInPip[0] = false;
        controller.onPlayerShown();

        assertEquals(3, controller.mHints.size());
        assertEquals(controller.mHints.get(0), controller.mHints.get(2));
    }

    private static String backend(long durationMs) {
        new TestController(durationMs).updateHintAndBackend();

        return AfrStatus.getBackend();
    }

    /**
     * @return the hint the player was given, null for none (or none given)
     */
    private static VideoFrameRateHint hint(long durationMs) {
        TestController controller = new TestController(durationMs);
        controller.updateHintAndBackend();

        return controller.mHints.isEmpty() ? null : controller.mHints.get(controller.mHints.size() - 1);
    }

    private static PlayerData getPlayerData() {
        return PlayerData.instance(RuntimeEnvironment.getApplication());
    }

    private static class TestController extends AutoFrameRateController {
        private final PlaybackView mPlayer;
        /**
         * The hints given to the player, in order
         */
        private final List<VideoFrameRateHint> mHints = new ArrayList<>();
        private final boolean[] mIsInPip = new boolean[1];
        private boolean mIsEmbed;

        private TestController(long durationMs) {
            setAltContext(RuntimeEnvironment.getApplication());
            mPlayer = player(durationMs, mHints, mIsInPip);
        }

        @Override
        public PlaybackView getPlayer() {
            return mPlayer;
        }

        @Override
        protected boolean isEmbedPlayer() {
            return mIsEmbed;
        }
    }

    private static PlaybackView player(long durationMs, List<VideoFrameRateHint> hints, boolean[] isInPip) {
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
                        case "setVideoFrameRateHint":
                            hints.add((VideoFrameRateHint) args[0]);
                            return null;
                        case "isInPIPMode":
                            return isInPip[0];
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
