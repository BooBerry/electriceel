package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.DisplayHolder.Mode;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class AutoFrameRateControllerTest {
    private static final Mode MODE_50HZ = new Mode(2, 3840, 2160, 50f);
    private final List<Boolean> mPlayWhenReady = new ArrayList<>();
    private int mSavedPauseMs;

    @Before
    public void setUp() {
        mSavedPauseMs = getPlayerData().getAfrPauseMs();
        getPlayerData().setAfrPauseMs(0);
    }

    @After
    public void tearDown() {
        getPlayerData().setAfrPauseMs(mSavedPauseMs);
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void aModeSwitchHoldsThePlaybackUntilTheDisplayReportsIt() throws Exception {
        TestController controller = new TestController(true);

        controller.onModeStart(MODE_50HZ, false);

        assertEquals(Collections.singletonList(false), mPlayWhenReady);

        controller.onModeEnd();

        assertEquals(Arrays.asList(false, true), mPlayWhenReady);
    }

    @Test
    public void theHoldEndsWhenTheDisplayNeverReportsTheSwitch() throws Exception {
        TestController controller = new TestController(true);

        controller.onModeStart(MODE_50HZ, false);
        ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);

        assertEquals(Arrays.asList(false, true), mPlayWhenReady);
    }

    /**
     * A display that didn't report the last switches (DBRPJG76: 12 holds of 5.5 s, none reported): the hold lasts as long as the stall
     * it's for, not the whole timeout
     */
    @Test
    public void aDisplayThatNeverReportsIsWaitedForLess() throws Exception {
        TestController controller = new TestController(true);

        for (int i = 0; i < AutoFrameRateController.UNCONFIRMED_SWITCHES; i++) {
            controller.onModeStart(MODE_50HZ, false);
            ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);
        }

        mPlayWhenReady.clear();
        controller.onModeStart(MODE_50HZ, false);
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS);

        assertEquals(Arrays.asList(false, true), mPlayWhenReady);
    }

    /**
     * Reported again: the whole timeout again for the next one
     */
    @Test
    public void aReportedSwitchWaitsTheWholeTimeoutAgain() throws Exception {
        TestController controller = new TestController(true);

        for (int i = 0; i < AutoFrameRateController.UNCONFIRMED_SWITCHES; i++) {
            controller.onModeStart(MODE_50HZ, false);
            ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);
        }

        controller.onModeStart(MODE_50HZ, false);
        controller.onModeEnd();
        mPlayWhenReady.clear();
        controller.onModeStart(MODE_50HZ, false);
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS);

        assertEquals(Collections.singletonList(false), mPlayWhenReady);
    }

    /**
     * With a pause chosen by the user, a video loaded for which the display will switch doesn't play till the switch: it played up to
     * half a second (till the AFR was applied), lost to the switch
     */
    @Test
    public void thePauseChosenByTheUserStopsTheVideoAsItLoads() throws Exception {
        getPlayerData().setAfrPauseMs(1_500);
        TestController controller = new TestController(true);
        controller.mIsModeSwitchComing = true;

        controller.onVideoLoaded(null);

        assertEquals(Collections.singletonList(false), mPlayWhenReady);

        // The switch, its pause, and the video plays on
        controller.onModeStart(MODE_50HZ, false);
        ShadowLooper.idleMainLooper(1_500, TimeUnit.MILLISECONDS);

        assertEquals(Arrays.asList(false, false, true), mPlayWhenReady);
    }

    /**
     * The switch foreseen at load isn't made when the AFR is applied (here: the test's player has no video, so the AFR is skipped):
     * the video stopped at load plays on, not stopped for good
     */
    @Test
    public void theVideoStoppedForASwitchNotMadePlaysOn() throws Exception {
        getPlayerData().setAfrPauseMs(1_500);
        TestController controller = new TestController(true);
        controller.mIsModeSwitchComing = true;

        controller.onVideoLoaded(null);
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);

        assertEquals(Arrays.asList(false, true), mPlayWhenReady);
    }

    /**
     * The AFR pause "Automatic": held till the display reports the switch, then a moment more for the TV
     */
    @Test
    public void theAutomaticPauseWaitsForTheReportThenTheMargin() throws Exception {
        getPlayerData().setAfrPauseMs(PlayerData.AFR_PAUSE_AUTO);
        TestController controller = new TestController(true);

        controller.onModeStart(MODE_50HZ, false);
        controller.onModeEnd();
        ShadowLooper.idleMainLooper(AutoFrameRateController.AUTO_PAUSE_MARGIN_MS - 1, TimeUnit.MILLISECONDS);

        assertEquals(Collections.singletonList(false), mPlayWhenReady);

        ShadowLooper.idleMainLooper(1, TimeUnit.MILLISECONDS);

        assertEquals(Arrays.asList(false, true), mPlayWhenReady);
    }

    /**
     * The pause list: "Never", "Automatic", then the times. The legacy AFR's has no "Automatic", and shows it as "Never".
     */
    @Test
    public void automaticIsListedUnderNeverButNotForTheLegacyAfr() {
        PlayerData playerData = getPlayerData();
        playerData.setAfrPauseMs(PlayerData.AFR_PAUSE_AUTO);

        OptionCategory list = AutoFrameRateController.createAutoFrameRatePauseCategory(RuntimeEnvironment.getApplication(), playerData);

        assertEquals("Never", list.options.get(0).getTitle().toString());
        assertEquals("Automatic", list.options.get(1).getTitle().toString());
        assertTrue(list.options.get(1).isSelected());
        assertEquals("0.25 sec", list.options.get(2).getTitle().toString());

        OptionCategory legacyList = LegacyAutoFrameRateController.createAutoFrameRatePauseCategory(RuntimeEnvironment.getApplication(),
                playerData);

        assertEquals("Never", legacyList.options.get(0).getTitle().toString());
        assertTrue(legacyList.options.get(0).isSelected());
        assertEquals("0.25 sec", legacyList.options.get(1).getTitle().toString());
    }

    /**
     * "Automatic" holds from the load, as "Never" does, when a switch is coming
     */
    @Test
    public void theAutomaticPauseHoldsTheVideoAsItLoads() throws Exception {
        getPlayerData().setAfrPauseMs(PlayerData.AFR_PAUSE_AUTO);
        TestController controller = new TestController(true);
        controller.mIsModeSwitchComing = true;

        controller.onVideoLoaded(null);

        assertEquals(Collections.singletonList(false), mPlayWhenReady);
    }

    /**
     * Another switch during the margin is held for till it's reported
     */
    @Test
    public void anotherSwitchDuringTheAutomaticMarginIsWaitedFor() throws Exception {
        getPlayerData().setAfrPauseMs(PlayerData.AFR_PAUSE_AUTO);
        TestController controller = new TestController(true);

        controller.onModeStart(MODE_50HZ, false);
        controller.onModeEnd();
        controller.onModeStart(MODE_50HZ, false);
        ShadowLooper.idleMainLooper(AutoFrameRateController.AUTO_PAUSE_MARGIN_MS, TimeUnit.MILLISECONDS);

        assertEquals(Collections.singletonList(false), mPlayWhenReady);

        controller.onModeEnd();
        ShadowLooper.idleMainLooper(AutoFrameRateController.AUTO_PAUSE_MARGIN_MS, TimeUnit.MILLISECONDS);

        assertEquals(Arrays.asList(false, true), mPlayWhenReady);
    }

    /**
     * Without a switch, the video isn't stopped as it loads
     */
    @Test
    public void thePauseChosenByTheUserDoesntStopAVideoWithoutASwitch() throws Exception {
        getPlayerData().setAfrPauseMs(1_500);
        TestController controller = new TestController(true);

        controller.onVideoLoaded(null);

        assertEquals(Collections.emptyList(), mPlayWhenReady);
    }

    @Test
    public void aCanceledSwitchEndsTheHold() throws Exception {
        TestController controller = new TestController(true);

        controller.onModeStart(MODE_50HZ, false);
        controller.onModeCancel("it matches");

        assertEquals(Arrays.asList(false, true), mPlayWhenReady);
    }

    @Test
    public void aPausedVideoStaysPausedAfterTheSwitch() throws Exception {
        TestController controller = new TestController(false);

        controller.onModeStart(MODE_50HZ, false);
        controller.onModeEnd();

        assertEquals(Arrays.asList(false, false), mPlayWhenReady);
    }

    @Test
    public void aPauseChosenByTheUserIsKept() throws Exception {
        getPlayerData().setAfrPauseMs(1_000);
        TestController controller = new TestController(true);

        controller.onModeStart(MODE_50HZ, false);
        controller.onModeEnd();

        assertEquals(Collections.singletonList(false), mPlayWhenReady);
    }

    /**
     * A switch Android says is seamless (e.g. HDMI QMS) is held as well: a display that doesn't make it so goes blank, and the video
     * played on unseen
     */
    @Test
    public void aSeamlessSwitchHoldsThePlayback() throws Exception {
        TestController controller = new TestController(true);

        controller.onModeStart(MODE_50HZ, true);
        controller.onModeEnd();

        assertEquals(Arrays.asList(false, true), mPlayWhenReady);
    }

    /**
     * And paused for the pause chosen by the user
     */
    @Test
    public void aSeamlessSwitchPausesThePlayback() throws Exception {
        getPlayerData().setAfrPauseMs(1_000);
        TestController controller = new TestController(true);

        controller.onModeStart(MODE_50HZ, true);
        ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);

        assertEquals(Arrays.asList(false, true), mPlayWhenReady);
    }

    /**
     * The end of the pause chosen by the user plays the video as it was
     */
    @Test
    public void thePauseChosenByTheUserEnds() throws Exception {
        getPlayerData().setAfrPauseMs(1_000);
        TestController controller = new TestController(true);

        controller.onModeStart(MODE_50HZ, false);
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);

        assertEquals(Arrays.asList(false, true), mPlayWhenReady);
    }

    /**
     * The AFR applied again with no switch (e.g. the quality dialog closed) doesn't play a video paused by the user
     */
    @Test
    public void aCancelWithoutAPauseDoesntPlayTheVideo() throws Exception {
        getPlayerData().setAfrPauseMs(1_000);
        TestController controller = new TestController(true);

        controller.onModeCancel("it matches");

        assertEquals(Collections.emptyList(), mPlayWhenReady);
    }

    private static PlayerData getPlayerData() {
        return PlayerData.instance(RuntimeEnvironment.getApplication());
    }

    private class TestController extends AutoFrameRateController {
        private final PlaybackView mPlayer = recordingPlayer();
        private boolean mIsModeSwitchComing;

        private TestController(boolean playEnabled) throws Exception {
            setAltContext(RuntimeEnvironment.getApplication());

            VideoStateController stateController = new VideoStateController();
            stateController.setPlayEnabled(playEnabled);
            Field field = AutoFrameRateController.class.getDeclaredField("mStateController");
            field.setAccessible(true);
            field.set(this, stateController);
        }

        @Override
        public PlaybackView getPlayer() {
            return mPlayer;
        }

        @Override
        boolean isModeSwitchComing() {
            return mIsModeSwitchComing;
        }
    }

    /**
     * Records setPlayWhenReady, returns the defaults (false, 0, null) for every call
     */
    private PlaybackView recordingPlayer() {
        return (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(), new Class<?>[]{PlaybackView.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("setPlayWhenReady")) {
                        mPlayWhenReady.add((Boolean) args[0]);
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
