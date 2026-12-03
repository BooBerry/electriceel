package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerUI;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The clocks button of the player hides the top right corner clocks for the video playing: shown again for the next video, kept
 * hidden when the same one is reloaded.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class CornerClocksButtonTest {
    @After
    public void tearDown() {
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void click_hidesTheClocks() {
        TestController controller = new TestController(video("dQw4w9WgXcQ"));

        controller.onButtonClicked(R.id.action_clocks, PlayerUI.BUTTON_OFF);

        assertFalse(controller.player.clocksShown);
        assertEquals(PlayerUI.BUTTON_ON, (int) controller.player.buttonStates.get(R.id.action_clocks));
    }

    @Test
    public void secondClick_showsThemAgain() {
        TestController controller = new TestController(video("dQw4w9WgXcQ"));

        controller.onButtonClicked(R.id.action_clocks, PlayerUI.BUTTON_OFF);
        controller.onButtonClicked(R.id.action_clocks, PlayerUI.BUTTON_ON);

        assertTrue(controller.player.clocksShown);
        assertEquals(PlayerUI.BUTTON_OFF, (int) controller.player.buttonStates.get(R.id.action_clocks));
    }

    @Test
    public void anotherVideo_showsThemAgain() {
        TestController controller = new TestController(video("dQw4w9WgXcQ"));
        controller.onButtonClicked(R.id.action_clocks, PlayerUI.BUTTON_OFF);

        controller.onNewVideo(video("jNQXAC9IVRw"));

        assertTrue(controller.player.clocksShown);
        assertEquals(PlayerUI.BUTTON_OFF, (int) controller.player.buttonStates.get(R.id.action_clocks));
    }

    @Test
    public void reload_keepsThemHidden() {
        TestController controller = new TestController(video("dQw4w9WgXcQ"));
        controller.onButtonClicked(R.id.action_clocks, PlayerUI.BUTTON_OFF);

        controller.onNewVideo(video("dQw4w9WgXcQ"));

        assertFalse(controller.player.clocksShown);
        assertEquals(PlayerUI.BUTTON_ON, (int) controller.player.buttonStates.get(R.id.action_clocks));
    }

    @Test
    public void otherButtons_leaveTheClocks() {
        TestController controller = new TestController(video("dQw4w9WgXcQ"));

        controller.onButtonClicked(R.id.action_next_frame, PlayerUI.BUTTON_OFF);

        assertNull(controller.player.clocksShown);
    }

    private static Video video(String videoId) {
        Video video = new Video();
        video.videoId = videoId;
        return video;
    }

    private static class TestController extends PlayerUIController {
        private final RecordingPlayer player = new RecordingPlayer();
        private final Video mVideo;

        private TestController(Video video) {
            mVideo = video;
            setAltContext(RuntimeEnvironment.getApplication());
        }

        @Override
        public PlaybackView getPlayer() {
            return player.view;
        }

        @Override
        public Video getVideo() {
            return mVideo;
        }
    }

    /**
     * Keeps whether the clocks were last shown (null: never set) and the button states set. Returns the defaults (false, 0, null)
     * for every other call.
     */
    private static class RecordingPlayer {
        private Boolean clocksShown;
        private final Map<Integer, Integer> buttonStates = new HashMap<>();
        private final PlaybackView view = (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(),
                new Class<?>[]{PlaybackView.class}, (proxy, method, args) -> {
                    if ("showCornerClocks".equals(method.getName())) {
                        clocksShown = (Boolean) args[0];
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
    }
}
