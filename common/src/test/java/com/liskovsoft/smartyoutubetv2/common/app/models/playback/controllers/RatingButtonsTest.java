package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import com.liskovsoft.smartyoutubetv2.common.R;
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

import static org.junit.Assert.assertFalse;

/**
 * The like and dislike buttons change only with a rating sent: pressed before the video's metadata came, nothing is sent, and the
 * button doesn't show a rating YouTube never got. The remapped like key tells what the press did by the button (see
 * PlayerKeyTranslator).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class RatingButtonsTest {
    @After
    public void tearDown() {
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void likeBeforeTheMetadata_leavesTheButton() {
        TestController controller = new TestController();

        controller.onButtonClicked(R.id.action_thumbs_up, PlayerUI.BUTTON_OFF);

        assertFalse(controller.buttonStates.containsKey(R.id.action_thumbs_up));
    }

    @Test
    public void dislikeBeforeTheMetadata_leavesTheButton() {
        TestController controller = new TestController();

        controller.onButtonClicked(R.id.action_thumbs_down, PlayerUI.BUTTON_OFF);

        assertFalse(controller.buttonStates.containsKey(R.id.action_thumbs_down));
    }

    @Test
    public void removingALikeBeforeTheMetadata_leavesTheButton() {
        TestController controller = new TestController();

        controller.onButtonClicked(R.id.action_thumbs_up, PlayerUI.BUTTON_ON);

        assertFalse(controller.buttonStates.containsKey(R.id.action_thumbs_up));
    }

    private static class TestController extends PlayerUIController {
        /**
         * The button states set. Every other call of the player returns the defaults (false, 0, null).
         */
        private final Map<Integer, Integer> buttonStates = new HashMap<>();
        private final PlaybackView player = (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(),
                new Class<?>[]{PlaybackView.class}, (proxy, method, args) -> {
                    if ("setButtonState".equals(method.getName())) {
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

        private TestController() {
            setAltContext(RuntimeEnvironment.getApplication());
        }

        @Override
        public PlaybackView getPlayer() {
            return player;
        }
    }
}
