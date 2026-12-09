package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.AutoFrameRateHelper;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.DisplayHolder.Mode;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.AfrStatus;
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
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class AutoFrameRateControllerTest {
    private static final Mode MODE_50HZ = new Mode(2, 3840, 2160, 50f);
    private final List<Boolean> mPlayWhenReady = new ArrayList<>();
    private final List<Boolean> mShowOverlay = new ArrayList<>();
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
        // FIX: the shared state these tests leave (the display read, what the overlay was told) isn't left to the next tests
        AutoFrameRateHelper.resetInstance();
        AfrStatus.onBackend(null);
        AfrStatus.onModeSwitch(null);
    }

    @Test
    public void aModeSwitchHoldsThePlaybackUntilTheDisplayReportsIt() throws Exception {
        TestController controller = new TestController(true);

        controller.onModeStart(MODE_50HZ, false);

        assertEquals(Collections.singletonList(false), mPlayWhenReady);

        controller.onModeEnd(true);

        assertEquals(Arrays.asList(false, true), mPlayWhenReady);
    }

    /**
     * The engine restarted during the hold (e.g. the quality changed): the reloaded video plays, as before the hold
     */
    @Test
    public void aVideoReloadedDuringTheHoldPlays() throws Exception {
        TestController controller = new TestController(true);
        controller.onModeStart(MODE_50HZ, false);
        controller.getStateController().setPlayEnabled(false); // the player's pause event, from the hold

        controller.onEngineReleased();

        assertTrue(controller.getStateController().isPlayEnabled());
    }

    /**
     * The engine restarted during the AFR pause: the reloaded video plays, as before the pause
     */
    @Test
    public void aVideoReloadedDuringThePausePlays() throws Exception {
        getPlayerData().setAfrPauseMs(3_000);
        TestController controller = new TestController(true);
        controller.onModeStart(MODE_50HZ, false);
        controller.getStateController().setPlayEnabled(false);

        controller.onEngineReleased();
        controller.getStateController().restorePlayState(); // the reload's, while blocked
        mPlayWhenReady.clear();
        controller.onVideoLoaded(null);

        assertEquals(Collections.singletonList(true), mPlayWhenReady);
    }

    /**
     * Paused then: it comes back paused with the controls, as a load shows them for a paused video. Without them: the load skipped them
     * for the pause, and the AFR restored the play state only.
     */
    @Test
    public void aPausedVideoReloadedDuringThePauseShowsTheControls() throws Exception {
        getPlayerData().setAfrPauseMs(3_000);
        TestController controller = new TestController(false);
        controller.onModeStart(MODE_50HZ, false);

        controller.onEngineReleased();
        controller.getStateController().restorePlayState(); // the reload's, while blocked
        mPlayWhenReady.clear();
        controller.onVideoLoaded(null);

        assertEquals(Collections.singletonList(false), mPlayWhenReady);
        assertEquals(Collections.singletonList(true), mShowOverlay);
    }

    /**
     * The player left within half a second of a load: the AFR isn't applied for a window going away
     */
    @Test
    public void theAfrIsntAppliedAfterThePlayerLeft() throws Exception {
        TestController controller = new TestController(true);
        controller.mIsModeSwitchComing = true;
        controller.onVideoLoaded(null);

        controller.onEngineReleased();
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);

        assertEquals(0, controller.mAfrApplied);
    }

    /**
     * Paused at load for a switch that never starts (e.g. the format not known): played on after a while all the same
     */
    @Test
    public void aPauseAtLoadForASwitchThatNeverStartsEnds() throws Exception {
        getPlayerData().setAfrPauseMs(3_000);
        TestController controller = new TestController(true);
        controller.mIsModeSwitchComing = true;
        controller.mSkipApply = true;
        controller.onVideoLoaded(null);
        mPlayWhenReady.clear();

        ShadowLooper.idleMainLooper(6, TimeUnit.SECONDS);

        assertEquals(Collections.singletonList(true), mPlayWhenReady);
    }

    /**
     * The previous video's switch reported late isn't this video's: the overlay doesn't say it switched for this one
     */
    @Test
    public void aSwitchOfThePreviousVideoIsForgottenForTheNext() throws Exception {
        TestController controller = new TestController(true);
        controller.onModeStart(MODE_50HZ, false);

        controller.onNewVideo(null);
        AfrStatus.onModeSwitch(null);
        controller.onModeEnd(true);

        assertEquals(null, AfrStatus.getModeSwitch());
    }

    /**
     * Whether or not the switch in progress is known as asked for (a restore that went no further forgot it, see restoreAfr): its late
     * report ended the next video's hold
     */
    @Test
    public void aSwitchInProgressIsntWaitedForByTheNextVideo() throws Exception {
        TestController controller = new TestController(true);
        controller.mSwitchesCancelled = 0;

        controller.onNewVideo(null);

        assertEquals(1, controller.mSwitchesCancelled);
    }

    /**
     * The player left before the display switched: the switch isn't waited for any more, nor told
     */
    @Test
    public void aSwitchIsForgottenWhenThePlayerLeaves() throws Exception {
        TestController controller = new TestController(true);
        controller.onModeStart(MODE_50HZ, false);

        controller.onEngineReleased();
        AfrStatus.onModeSwitch(null);
        controller.onModeEnd(true);

        assertEquals(null, AfrStatus.getModeSwitch());
    }

    /**
     * A display that reports after the hold's timeout reports all the same: held for the whole timeout again
     */
    @Test
    public void aLateReportWaitsTheWholeTimeoutAgain() throws Exception {
        TestController controller = new TestController(true);

        for (int i = 0; i < AutoFrameRateController.UNCONFIRMED_SWITCHES; i++) {
            controller.onModeStart(MODE_50HZ, false);
            ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);
        }

        controller.onModeStart(MODE_50HZ, false);
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS);
        controller.onModeEnd(true); // after the hold
        mPlayWhenReady.clear();
        controller.onModeStart(MODE_50HZ, false);
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS);

        assertEquals(Collections.singletonList(false), mPlayWhenReady);
    }

    /**
     * A switch found made once the wait timed out (DBRPJG76: none reported) isn't a report: still held for less
     */
    @Test
    public void aSwitchFoundMadeAtTheTimeoutIsntAReport() throws Exception {
        TestController controller = new TestController(true);

        for (int i = 0; i < AutoFrameRateController.UNCONFIRMED_SWITCHES; i++) {
            controller.onModeStart(MODE_50HZ, false);
            ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);
        }

        controller.onModeStart(MODE_50HZ, false);
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS);
        controller.onModeEnd(false); // the timeout, 15 s on
        mPlayWhenReady.clear();
        controller.onModeStart(MODE_50HZ, false);
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS);

        assertEquals(Arrays.asList(false, true), mPlayWhenReady);
    }

    /**
     * The player shown again (back from Home, out of PIP) in another mode than the video's: held for the switch Android makes for it
     */
    @Test
    public void aPlayerShownInAnotherModeIsHeldForTheSwitch() throws Exception {
        TestController controller = new TestController(true);
        controller.onVideoLoaded(null);
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        mPlayWhenReady.clear();
        controller.mIsVideoModeMissing = true;

        controller.onPlayerShown();
        controller.onPlayerShown(); // e.g. out of PIP and resumed

        assertEquals(Collections.singletonList(false), mPlayWhenReady);

        controller.onModeStart(MODE_50HZ, false);
        controller.onModeEnd(true);

        assertEquals(Arrays.asList(false, true), mPlayWhenReady);
    }

    /**
     * Shown in the video's mode (e.g. after a dialog): nothing
     */
    @Test
    public void aPlayerShownInTheVideosModeIsLeftAlone() throws Exception {
        TestController controller = new TestController(true);
        controller.onVideoLoaded(null);
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        mPlayWhenReady.clear();

        controller.onPlayerShown();

        assertEquals(Collections.emptyList(), mPlayWhenReady);
    }

    /**
     * Shown before the next video loaded: its format isn't known yet, and the previous video's mode isn't asked for
     */
    @Test
    public void aPlayerShownBeforeTheVideoLoadedIsLeftAlone() throws Exception {
        TestController controller = new TestController(true);
        controller.onVideoLoaded(null);
        controller.onNewVideo(null);
        mPlayWhenReady.clear();
        controller.mIsVideoModeMissing = true;

        controller.onPlayerShown();

        assertEquals(Collections.emptyList(), mPlayWhenReady);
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
     * A hold left to time out with the player hidden (e.g. Home pressed during it) isn't a switch the display didn't report: Android
     * doesn't switch the display for a hidden player. The holds after weren't cut short.
     */
    @Test
    public void aHoldTimedOutWithThePlayerHiddenIsntCounted() throws Exception {
        TestController controller = new TestController(true);

        for (int i = 0; i < AutoFrameRateController.UNCONFIRMED_SWITCHES; i++) {
            controller.onModeStart(MODE_50HZ, false);
            controller.mIsPlayerShown = false;
            ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);
            controller.mIsPlayerShown = true;
        }

        mPlayWhenReady.clear();
        controller.onModeStart(MODE_50HZ, false);
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS);

        assertEquals(Collections.singletonList(false), mPlayWhenReady);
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
        controller.onModeEnd(true);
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
     * Without a switch, the video isn't stopped as it loads
     */
    @Test
    public void thePauseChosenByTheUserDoesntStopAVideoWithoutASwitch() throws Exception {
        getPlayerData().setAfrPauseMs(1_500);
        TestController controller = new TestController(true);

        controller.onVideoLoaded(null);

        assertEquals(Collections.emptyList(), mPlayWhenReady);
    }

    /**
     * With the player hidden (e.g. background playback after Home) the display doesn't switch: the video isn't stopped for it
     */
    @Test
    public void aHiddenPlayerIsntHeldAtLoad() throws Exception {
        TestController controller = new TestController(true);
        controller.mIsPlayerShown = false;
        controller.mIsModeSwitchComing = true;
        controller.mSkipApply = true;

        controller.onVideoLoaded(null);

        assertEquals(Collections.emptyList(), mPlayWhenReady);
    }

    /**
     * Nor held or paused at the switch's start
     */
    @Test
    public void aHiddenPlayerIsntHeldAtTheSwitch() throws Exception {
        getPlayerData().setAfrPauseMs(1_000);
        TestController controller = new TestController(true);
        controller.mIsPlayerShown = false;

        controller.onModeStart(MODE_50HZ, false);
        ShadowLooper.idleMainLooper(6, TimeUnit.SECONDS);

        assertEquals(Collections.emptyList(), mPlayWhenReady);
    }

    /**
     * The AFR applied again with the display still in the mode switched to (e.g. the quality dialog closed): the switch stays told
     */
    @Test
    public void aCancelInTheModeSwitchedToKeepsTheSwitchTold() throws Exception {
        TestController controller = new TestController(true);
        controller.onModeStart(MODE_50HZ, false);
        controller.onModeEnd(true);
        controller.mCurrentMode = MODE_50HZ;

        controller.onModeCancel("3840x2160@50 matches 25 fps");

        assertTrue(AfrStatus.getModeSwitch().startsWith("Switched to"));
    }

    /**
     * In another mode since, the cancel is told
     */
    @Test
    public void aCancelInAnotherModeIsTold() throws Exception {
        TestController controller = new TestController(true);
        controller.onModeStart(MODE_50HZ, false);
        controller.onModeEnd(true);
        controller.mCurrentMode = new Mode(1, 3840, 2160, 60f);

        controller.onModeCancel("no window");

        assertEquals("No switch: no window", AfrStatus.getModeSwitch());
    }

    /**
     * The switch asked for while the player was hidden is asked for again as it's shown: its wait doesn't time out before the display
     * switches
     */
    @Test
    public void aPlayerShownAsksForTheSwitchAgain() throws Exception {
        TestController controller = new TestController(true);
        controller.onVideoLoaded(null);
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        controller.mIsVideoModeMissing = true;
        controller.mSwitchesCancelled = 0;

        controller.onPlayerShown();

        assertEquals(1, controller.mSwitchesCancelled);
    }

    /**
     * A display of one mode, none for the video: no switch failed, the overlay says so
     */
    @Test
    public void aDisplayOfOneModeIsntToldAsAFailure() throws Exception {
        TestController controller = new TestController(true);
        controller.mCurrentMode = new Mode(1, 3840, 2160, 60f);

        controller.onModeError(null);

        assertEquals("No switch: one mode (3840x2160@60)", AfrStatus.getModeSwitch());
    }

    /**
     * Paused for the pause chosen by the user all the same: another app may switch it (e.g. tvQuickActions)
     */
    @Test
    public void aDisplayOfOneModeIsPausedFor() throws Exception {
        getPlayerData().setAfrPauseMs(1_000);
        TestController controller = new TestController(true);

        controller.onModeError(null);
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);

        assertEquals(Arrays.asList(false, true), mPlayWhenReady);
    }

    /**
     * A switch the display didn't make, found as it timed out, doesn't pause the video playing all along for the pause chosen by the
     * user
     */
    @Test
    public void aSwitchNotMadeIsntPausedFor() throws Exception {
        getPlayerData().setAfrPauseMs(1_000);
        TestController controller = new TestController(true);
        controller.onModeStart(MODE_50HZ, false);
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
        mPlayWhenReady.clear();

        controller.onModeError(MODE_50HZ);
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);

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
        controller.onModeEnd(true);

        assertEquals(Arrays.asList(false, false), mPlayWhenReady);
    }

    @Test
    public void aPauseChosenByTheUserIsKept() throws Exception {
        getPlayerData().setAfrPauseMs(1_000);
        TestController controller = new TestController(true);

        controller.onModeStart(MODE_50HZ, false);
        controller.onModeEnd(true);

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
        controller.onModeEnd(true);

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

    /**
     * Next pressed during the pause chosen by the user: the next video isn't blocked by it (it stayed paused)
     */
    @Test
    public void aPauseOfThePreviousVideoDoesntBlockTheNext() throws Exception {
        getPlayerData().setAfrPauseMs(1_500);
        TestController controller = new TestController(true);
        controller.mIsModeSwitchComing = true;
        controller.onVideoLoaded(null);
        controller.onModeStart(MODE_50HZ, false);

        controller.onNewVideo(null);

        assertFalse(isPlayBlocked(controller));
    }

    /**
     * The same video loaded again with a block left over: it plays as its play state says
     */
    @Test
    public void aBlockLeftOverIsLetGoAndTheVideoPlays() throws Exception {
        getPlayerData().setAfrPauseMs(1_500);
        TestController controller = new TestController(true);
        controller.mIsModeSwitchComing = true;
        controller.onVideoLoaded(null);
        controller.mIsModeSwitchComing = false;
        mPlayWhenReady.clear();

        controller.getStateController().restorePlayState(); // the load's, while blocked
        controller.onVideoLoaded(null);

        assertEquals(Collections.singletonList(true), mPlayWhenReady);
        assertFalse(isPlayBlocked(controller));
    }

    /**
     * Held for a switch, the pause chosen meanwhile (the AFR applied again): the report doesn't play the video before the pause's end,
     * and that plays it as it was before the hold
     */
    @Test
    public void theHoldAndThePauseEachKeepTheirBlock() throws Exception {
        TestController controller = new TestController(true);
        controller.onModeStart(MODE_50HZ, false);
        getPlayerData().setAfrPauseMs(1_000);
        controller.onModeStart(MODE_50HZ, false);

        controller.onModeEnd(true);

        assertEquals(Arrays.asList(false, false), mPlayWhenReady);
        assertTrue(isPlayBlocked(controller));

        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);

        assertEquals(Arrays.asList(false, false, true), mPlayWhenReady);
        assertFalse(isPlayBlocked(controller));
    }

    private static boolean isPlayBlocked(AutoFrameRateController controller) throws Exception {
        Field stateField = AutoFrameRateController.class.getDeclaredField("mStateController");
        stateField.setAccessible(true);
        Field blockField = VideoStateController.class.getDeclaredField("mPlayBlocks");
        blockField.setAccessible(true);
        return !((Set<?>) blockField.get(stateField.get(controller))).isEmpty();
    }

    private static PlayerData getPlayerData() {
        return PlayerData.instance(RuntimeEnvironment.getApplication());
    }

    private class TestController extends AutoFrameRateController {
        private final PlaybackView mPlayer = recordingPlayer();
        private boolean mIsModeSwitchComing;
        private boolean mIsVideoModeMissing;
        private int mAfrApplied;
        private boolean mSkipApply;
        private boolean mIsPlayerShown = true;
        private int mSwitchesCancelled;
        private Mode mCurrentMode;

        private TestController(boolean playEnabled) throws Exception {
            setAltContext(RuntimeEnvironment.getApplication());

            // The player's, for the play state and the controls it restores (see VideoStateController#restorePlayState)
            VideoStateController stateController = new VideoStateController() {
                @Override
                public PlaybackView getPlayer() {
                    return mPlayer;
                }
            };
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
        boolean isModeSwitchComing(Mode targetMode) {
            return mIsModeSwitchComing;
        }

        @Override
        boolean isVideoModeMissing() {
            return mIsVideoModeMissing;
        }

        @Override
        boolean isPlayerShown() {
            return mIsPlayerShown;
        }

        @Override
        void cancelPendingSwitch() {
            mSwitchesCancelled++;
            super.cancelPendingSwitch();
        }

        @Override
        Mode getCurrentMode() {
            return mCurrentMode;
        }

        @Override
        public void applyAfr() {
            mAfrApplied++;

            if (!mSkipApply) {
                super.applyAfr();
            }
        }

        private VideoStateController getStateController() throws Exception {
            Field field = AutoFrameRateController.class.getDeclaredField("mStateController");
            field.setAccessible(true);
            return (VideoStateController) field.get(this);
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
                    } else if (method.getName().equals("showOverlay")) {
                        mShowOverlay.add((Boolean) args[0]);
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
