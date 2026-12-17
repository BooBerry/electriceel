package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerUI;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The mirror is saved, and the player opened again shows the video mirrored and the button on. It wasn't applied when the player opened:
 * the video wasn't mirrored, the button was off, and its first press only turned the saved mirror off.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class FlipButtonTest {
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
    public void click_mirrorsTheVideo() {
        TestController controller = new TestController();

        controller.onButtonClicked(R.id.action_flip, PlayerUI.BUTTON_OFF);

        assertTrue(getData().isVideoFlipEnabled());
        assertEquals(Boolean.TRUE, controller.player.lastFlip());
        assertEquals(PlayerUI.BUTTON_ON, (int) controller.player.buttonStates.get(R.id.action_flip));
    }

    @Test
    public void secondClick_turnsTheMirrorOff() {
        TestController controller = new TestController();

        controller.onButtonClicked(R.id.action_flip, PlayerUI.BUTTON_OFF);
        controller.onButtonClicked(R.id.action_flip, PlayerUI.BUTTON_ON);

        assertFalse(getData().isVideoFlipEnabled());
        assertEquals(Boolean.FALSE, controller.player.lastFlip());
        assertEquals(PlayerUI.BUTTON_OFF, (int) controller.player.buttonStates.get(R.id.action_flip));
    }

    @Test
    public void init_appliesTheSavedMirror() {
        getData().setVideoFlipEnabled(true);
        TestController controller = new TestController();

        controller.onInit();

        assertEquals(Boolean.TRUE, controller.player.lastFlip());
    }

    @Test
    public void init_withTheMirrorOff_appliesNone() {
        TestController controller = new TestController();

        controller.onInit();

        assertEquals(Boolean.FALSE, controller.player.lastFlip());
    }

    /**
     * Mirrored when the player opened again: the first press turns it off. It only turned the saved one off, the video stayed as it
     * was, and the second press mirrored it.
     */
    @Test
    public void firstClickAfterTheInit_turnsTheSavedMirrorOff() {
        getData().setVideoFlipEnabled(true);
        TestController controller = new TestController();
        controller.onInit();

        controller.onButtonClicked(R.id.action_flip, PlayerUI.BUTTON_ON);

        assertFalse(getData().isVideoFlipEnabled());
        assertEquals("mirrored by the init, then turned off", Arrays.asList(true, false), controller.player.flips);
    }

    @Test
    public void videoLoaded_showsTheButtonOn() {
        getData().setVideoFlipEnabled(true);
        TestController controller = new TestController();

        controller.onVideoLoaded(new Video());

        assertEquals(PlayerUI.BUTTON_ON, (int) controller.player.buttonStates.get(R.id.action_flip));
    }

    @Test
    public void videoLoaded_withTheMirrorOff_showsTheButtonOff() {
        TestController controller = new TestController();

        controller.onVideoLoaded(new Video());

        assertEquals(PlayerUI.BUTTON_OFF, (int) controller.player.buttonStates.get(R.id.action_flip));
    }

    private static void reset() {
        getData().setVideoFlipEnabled(false);
        getData().setRotationAngle(0);
    }

    private static PlayerData getData() {
        return PlayerData.instance(RuntimeEnvironment.getApplication());
    }

    private static class TestController extends PlayerUIController {
        private final RecordingPlayer player = new RecordingPlayer();

        private TestController() {
            setAltContext(RuntimeEnvironment.getApplication());
        }

        @Override
        public PlaybackView getPlayer() {
            return player.view;
        }

        @Override
        protected <T extends PlayerEventListener> T getController(Class<T> clazz) {
            return null;
        }
    }

    /**
     * Keeps the mirror set and the button states. Returns the defaults (false, 0, null) for every other call.
     */
    private static class RecordingPlayer {
        private final List<Boolean> flips = new ArrayList<>();
        private final Map<Integer, Integer> buttonStates = new HashMap<>();
        private final PlaybackView view = (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(),
                new Class<?>[]{PlaybackView.class}, (proxy, method, args) -> {
                    if ("setVideoFlipEnabled".equals(method.getName())) {
                        flips.add((Boolean) args[0]);
                    } else if ("setButtonState".equals(method.getName())) {
                        buttonStates.put((Integer) args[0], (Integer) args[1]);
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

        private Boolean lastFlip() {
            return flips.isEmpty() ? null : flips.get(flips.size() - 1);
        }
    }
}
