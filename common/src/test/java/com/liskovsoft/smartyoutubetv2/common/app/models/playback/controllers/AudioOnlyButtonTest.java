package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerUI;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.ExoFormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The audio only button of the player turns the video track off for every video, till it's pressed again: the format chosen in the
 * settings stays, and is the one the video plays in again.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class AudioOnlyButtonTest {
    private static final FormatItem AV1_FHD = ExoFormatItem.fromVideoSpec("1920,1080,60,av01", false);

    private boolean mSavedAfrEnabled;

    @Before
    public void setUp() {
        mSavedAfrEnabled = getData().isAfrEnabled();
        reset();
    }

    @After
    public void tearDown() {
        reset();
        getData().setAfrEnabled(mSavedAfrEnabled);
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void click_turnsTheVideoOff() {
        getData().setFormat(AV1_FHD);
        TestController controller = new TestController();

        controller.onButtonClicked(R.id.action_audio_only, PlayerUI.BUTTON_OFF);

        assertTrue(getData().isVideoOff());
        assertEquals(AV1_FHD, getData().getSavedVideoFormat());
        assertTrue(controller.player.lastFormat().isDefault());
        assertEquals(FormatItem.TYPE_VIDEO, controller.player.lastFormat().getType());
        assertEquals(PlayerUI.BUTTON_ON, (int) controller.player.buttonStates.get(R.id.action_audio_only));
    }

    @Test
    public void secondClick_playsTheSavedFormatAgain() {
        getData().setFormat(AV1_FHD);
        TestController controller = new TestController();

        controller.onButtonClicked(R.id.action_audio_only, PlayerUI.BUTTON_OFF);
        controller.onButtonClicked(R.id.action_audio_only, PlayerUI.BUTTON_ON);

        assertFalse(getData().isVideoOff());
        assertEquals(AV1_FHD, controller.player.lastFormat());
        assertEquals(PlayerUI.BUTTON_OFF, (int) controller.player.buttonStates.get(R.id.action_audio_only));
    }

    /**
     * A format picked in the player for the video playing (e.g. with a preset on) is the one it plays in again
     */
    @Test
    public void secondClick_playsTheFormatPickedForTheVideo() {
        getData().setFormat(AV1_FHD);
        TestController controller = new TestController();
        controller.onButtonClicked(R.id.action_audio_only, PlayerUI.BUTTON_OFF);
        getData().setTempVideoFormat(FormatItem.VIDEO_HD_AVC_30);

        controller.onButtonClicked(R.id.action_audio_only, PlayerUI.BUTTON_ON);

        assertEquals(FormatItem.VIDEO_HD_AVC_30, controller.player.lastFormat());
    }

    /**
     * The next video, or the player opened again, shows the button on: it's read from the settings
     */
    @Test
    public void videoLoaded_showsTheButtonOn() {
        getData().setVideoOff(true);
        TestController controller = new TestController();

        controller.onVideoLoaded(new Video());

        assertEquals(PlayerUI.BUTTON_ON, (int) controller.player.buttonStates.get(R.id.action_audio_only));
    }

    /**
     * No frames to match: the AFR goes back to the original mode, and clears the surface's frame rate
     */
    @Test
    public void click_withTheAfr_appliesItForNoVideo() {
        getData().setAfrEnabled(true);
        TestController controller = new TestController();

        controller.onButtonClicked(R.id.action_audio_only, PlayerUI.BUTTON_OFF);

        assertEquals(1, controller.afr.applies);
    }

    @Test
    public void click_withTheAfrOff_leavesTheDisplay() {
        getData().setAfrEnabled(false);
        TestController controller = new TestController();

        controller.onButtonClicked(R.id.action_audio_only, PlayerUI.BUTTON_OFF);

        assertEquals(0, controller.afr.applies);
    }

    /**
     * The video track isn't back yet: the AFR is applied once it is (see AutoFrameRateController#onTrackChanged)
     */
    @Test
    public void secondClick_leavesTheAfrToTheTrack() {
        getData().setAfrEnabled(true);
        TestController controller = new TestController();
        controller.onButtonClicked(R.id.action_audio_only, PlayerUI.BUTTON_OFF);

        controller.onButtonClicked(R.id.action_audio_only, PlayerUI.BUTTON_ON);

        assertEquals("the click before's only", 1, controller.afr.applies);
    }

    /**
     * AFR-08: the AFR button's state is an old one (the AFR turned off in the player's menu): the click turns the AFR on all the same
     */
    @Test
    public void afrClick_goesByTheSetting() {
        getData().setAfrEnabled(false);
        TestController controller = new TestController();

        controller.onButtonClicked(R.id.action_afr, PlayerUI.BUTTON_ON);

        assertTrue(getData().isAfrEnabled());
        assertEquals(1, controller.afr.applies);
        assertEquals(PlayerUI.BUTTON_ON, (int) controller.player.buttonStates.get(R.id.action_afr));

        controller.onButtonClicked(R.id.action_afr, PlayerUI.BUTTON_ON);

        assertFalse(getData().isAfrEnabled());
        assertEquals(PlayerUI.BUTTON_OFF, (int) controller.player.buttonStates.get(R.id.action_afr));
    }

    @Test
    public void otherButtons_leaveTheVideo() {
        TestController controller = new TestController();

        controller.onButtonClicked(R.id.action_next_frame, PlayerUI.BUTTON_OFF);

        assertFalse(getData().isVideoOff());
        assertTrue(controller.player.formats.isEmpty());
    }

    private static void reset() {
        PlayerData data = getData();
        data.setAfrEnabled(false);
        data.setVideoOff(false);
        data.setFormat(data.getDefaultVideoFormat());
        data.setTempVideoFormat(null);
    }

    private static PlayerData getData() {
        return PlayerData.instance(RuntimeEnvironment.getApplication());
    }

    private static class TestController extends PlayerUIController {
        private final RecordingPlayer player = new RecordingPlayer();
        private final RecordingAfr afr = new RecordingAfr();

        private TestController() {
            setAltContext(RuntimeEnvironment.getApplication());
        }

        @Override
        public PlaybackView getPlayer() {
            return player.view;
        }

        @Override
        protected <T extends PlayerEventListener> T getController(Class<T> clazz) {
            return clazz == AutoFrameRateController.class ? clazz.cast(afr) : null;
        }
    }

    /**
     * Counts the applies of the AFR (see AutoFrameRateController#applyAfr)
     */
    private static class RecordingAfr extends AutoFrameRateController {
        private int applies;

        @Override
        public void applyAfr() {
            applies++;
        }
    }

    /**
     * Keeps the formats and the button states set. Returns the defaults (false, 0, null) for every other call.
     */
    private static class RecordingPlayer {
        private final List<FormatItem> formats = new ArrayList<>();
        private final Map<Integer, Integer> buttonStates = new HashMap<>();
        private final PlaybackView view = (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(),
                new Class<?>[]{PlaybackView.class}, (proxy, method, args) -> {
                    if ("setFormat".equals(method.getName())) {
                        formats.add((FormatItem) args[0]);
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

        private FormatItem lastFormat() {
            return formats.get(formats.size() - 1);
        }
    }
}
