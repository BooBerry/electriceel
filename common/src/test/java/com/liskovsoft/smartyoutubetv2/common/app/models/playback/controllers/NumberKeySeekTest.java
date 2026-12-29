package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import android.os.Looper;
import android.view.KeyEvent;

import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * A number key that seeks is consumed: a Sony Bravia switched to the TV channel of a digit the app left, after the seek (SmartTube #6751)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class NumberKeySeekTest {
    private static final long DURATION_MS = 100_000;
    private static final int HIDE_TIMEOUT_SEC = 3;

    @Before
    public void setUp() {
        reset();
    }

    @After
    public void tearDown() {
        reset();
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void digit_seeksAndIsConsumed() {
        TestController controller = new TestController();

        assertTrue(controller.onKeyDown(KeyEvent.KEYCODE_3));

        assertEquals(Collections.singletonList(30_000L), controller.player.seeks);
        assertEquals(Collections.singletonList(30_000L), controller.seeksTold);
    }

    /**
     * Back on a live stream that can't be rewound: nothing moves, and the TV doesn't switch either
     */
    @Test
    public void digitRefused_isConsumed() {
        TestController controller = new TestController();
        controller.player.isRewindRefused = true;

        assertTrue(controller.onKeyDown(KeyEvent.KEYCODE_3));

        assertEquals(Collections.emptyList(), controller.player.seeks);
    }

    @Test
    public void digitWithTheSettingOff_isLeft() {
        getData().setNumberKeySeekEnabled(false);
        TestController controller = new TestController();

        assertFalse(controller.onKeyDown(KeyEvent.KEYCODE_3));

        assertEquals(Collections.emptyList(), controller.player.seeks);
    }

    @Test
    public void digitWithNothingToSeekIn_isLeft() {
        TestController controller = new TestController();
        controller.player.durationMs = 0;

        assertFalse(controller.onKeyDown(KeyEvent.KEYCODE_3));

        assertEquals(Collections.emptyList(), controller.player.seeks);
    }

    /**
     * Every key stops the controls' timer, and one that's consumed didn't start it again: the controls would stay over the video
     */
    @Test
    public void controlsShown_stillHideAfterADigit() {
        assertControlsHideAfterADigit(new TestController());
    }

    @Test
    public void controlsShown_stillHideAfterADigitRefused() {
        TestController controller = new TestController();
        controller.player.isRewindRefused = true;

        assertControlsHideAfterADigit(controller);
    }

    private static void assertControlsHideAfterADigit(TestController controller) {
        controller.onEngineInitialized();
        controller.onControlsShown(true);

        controller.onKeyDown(KeyEvent.KEYCODE_3);
        assertEquals(Collections.emptyList(), controller.player.overlays);

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(HIDE_TIMEOUT_SEC));
        assertEquals(Collections.singletonList(false), controller.player.overlays);
    }

    private static void reset() {
        getData().setNumberKeySeekEnabled(true);
        getData().setUiHideTimeoutSec(HIDE_TIMEOUT_SEC);
    }

    private static PlayerData getData() {
        return PlayerData.instance(RuntimeEnvironment.getApplication());
    }

    private static class TestController extends PlayerUIController {
        private final RecordingPlayer player = new RecordingPlayer();
        private final List<Long> seeksTold = new ArrayList<>();
        private final VideoStateController stateController = new VideoStateController() {
            @Override
            public void onSeekPositionChanged(long positionMs) {
                seeksTold.add(positionMs);
            }
        };

        private TestController() {
            setAltContext(RuntimeEnvironment.getApplication());
        }

        @Override
        public PlaybackView getPlayer() {
            return player.view;
        }

        @Override
        protected <T extends PlayerEventListener> T getController(Class<T> clazz) {
            return clazz.isInstance(stateController) ? clazz.cast(stateController) : null;
        }
    }

    /**
     * A video that plays with the controls shown. Keeps the seeks and what's shown or hidden. Returns the defaults (false, 0, null) for
     * every other call.
     */
    private static class RecordingPlayer {
        private final List<Long> seeks = new ArrayList<>();
        private final List<Boolean> overlays = new ArrayList<>();
        private long durationMs = DURATION_MS;
        private boolean isRewindRefused;
        private final PlaybackView view = (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(),
                new Class<?>[]{PlaybackView.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getDurationMs":
                            return durationMs;
                        case "isRewindRefused":
                            return isRewindRefused;
                        case "isPlaying":
                        case "isOverlayShown":
                        case "isControlsShown":
                            return true;
                        case "setPositionMs":
                            seeks.add((Long) args[0]);
                            return null;
                        case "showOverlay":
                            overlays.add((Boolean) args[0]);
                            return null;
                    }

                    Class<?> type = method.getReturnType();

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
                });
    }
}
