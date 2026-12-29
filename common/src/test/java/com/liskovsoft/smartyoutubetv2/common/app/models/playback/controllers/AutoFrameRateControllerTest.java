package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import android.app.Activity;
import android.content.Intent;

import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerUI;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.FrameRateMeter;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.ExoFormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.AutoFrameRateHelper;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.ModeSyncManager;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.DisplaySyncHelper;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.DisplayHolder.Mode;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.UhdHelper;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.AfrStatus;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import static org.robolectric.Shadows.shadowOf;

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
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class AutoFrameRateControllerTest {
    private static final Mode MODE_50HZ = new Mode(2, 3840, 2160, 50f);
    private static final Mode MODE_60HZ = new Mode(1, 3840, 2160, 60f);
    private final List<Boolean> mPlayWhenReady = new ArrayList<>();
    private final List<Boolean> mShowOverlay = new ArrayList<>();
    private int mSavedPauseMs;
    private boolean mSavedAfrEnabled;
    private boolean mSavedKeepMode;
    private boolean mSavedDoubleRate;
    private boolean mSavedVideoOff;
    private boolean mSavedFpsCorrection;
    private FormatItem mVideoFormat;
    private Video mVideo;
    private long mDurationMs = 600_000; // not a Short
    private boolean mIsInPip;
    private Integer mAfrButton;

    @Before
    public void setUp() {
        mSavedPauseMs = getPlayerData().getAfrPauseMs();
        mSavedAfrEnabled = getPlayerData().isAfrEnabled();
        mSavedKeepMode = getPlayerData().isAfrKeepModeEnabled();
        mSavedDoubleRate = getPlayerData().isDoubleRefreshRateEnabled();
        mSavedVideoOff = getPlayerData().isVideoOff();
        mSavedFpsCorrection = getPlayerData().isAfrFpsCorrectionEnabled();
        getPlayerData().setAfrPauseMs(0);
    }

    @After
    public void tearDown() throws Exception {
        getPlayerData().setAfrPauseMs(mSavedPauseMs);
        getPlayerData().setAfrEnabled(mSavedAfrEnabled);
        getPlayerData().setAfrKeepModeEnabled(mSavedKeepMode);
        getPlayerData().setAfrKeepModeMinRate(0);
        getPlayerData().setAfrSkipFrameRate(48_000, false);
        getPlayerData().setAfrSkipFrameRate(60_000, false);
        getPlayerData().setAfrSkipRefreshRate(60_000, false);
        getPlayerData().setAfrSkipRefreshRate(30_000, false);
        getPlayerData().setDoubleRefreshRateEnabled(mSavedDoubleRate);
        getPlayerData().setVideoOff(mSavedVideoOff);
        getPlayerData().setAfrFpsCorrectionEnabled(mSavedFpsCorrection);
        AfrStatus.onBackend(null);
        ModeSyncManager.instance().clearKeptMode();
        setOriginalMode(null);
        AutoFrameRateHelper.resetInstance(); // a display read (see aSkippedRefreshRateIsToldAsTheRefreshRate) isn't left to the next tests
        Utils.sHandler.removeCallbacksAndMessages(null);
        AfrStatus.onModeSwitch(null); // what the overlay was told isn't left to the next tests
        FrameRateMeter.setOnMeasured(null); // set by onInit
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
     * The player's pause event for the AFR's own pause, as the video loaded again during the hold: not the user's. Taken as it, the
     * play state restored once the hold let go paused the video and showed the controls, and the AFR played it on under them.
     */
    @Test
    public void theAfrsOwnPauseDuringAReloadDoesntShowTheControls() throws Exception {
        TestController controller = new TestController(true);
        controller.onModeStart(MODE_50HZ, false);
        controller.getStateController().restorePlayState(); // the reload's, while held
        controller.getStateController().onPause(); // the player's, for the hold's setPlayWhenReady(false)
        mPlayWhenReady.clear();

        controller.onModeEnd(true);

        assertFalse(mShowOverlay.toString(), mShowOverlay.contains(true));
        assertFalse(mPlayWhenReady.toString(), mPlayWhenReady.contains(false));
        assertTrue(mPlayWhenReady.toString(), mPlayWhenReady.contains(true));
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
    public void aSwitchOfThePreviousVideoIsntToldForTheNext() throws Exception {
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

        switchUnreported(controller);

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

        switchUnreported(controller);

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

        switchUnreported(controller);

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
            controller.onModeEnd(false); // not counted at the switch's end either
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

        switchUnreported(controller);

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
     * The AFR pause "Automatic": held till the display reports the switch, then a moment more for the TV
     */
    @Test
    public void theAutomaticPauseWaitsForTheReportThenTheMargin() throws Exception {
        getPlayerData().setAfrPauseMs(PlayerData.AFR_PAUSE_AUTO);
        TestController controller = new TestController(true);

        controller.onModeStart(MODE_50HZ, false);
        controller.onModeEnd(true);
        ShadowLooper.idleMainLooper(AutoFrameRateController.AUTO_PAUSE_MARGIN_MS - 1, TimeUnit.MILLISECONDS);

        assertEquals(Collections.singletonList(false), mPlayWhenReady);

        ShadowLooper.idleMainLooper(1, TimeUnit.MILLISECONDS);

        assertEquals(Arrays.asList(false, true), mPlayWhenReady);
    }

    /**
     * The pause list: "Never", "Automatic", then the times
     */
    @Test
    public void automaticIsListedUnderNever() {
        PlayerData playerData = getPlayerData();
        playerData.setAfrPauseMs(PlayerData.AFR_PAUSE_AUTO);

        OptionCategory list = AutoFrameRateController.createAutoFrameRatePauseCategory(RuntimeEnvironment.getApplication(), playerData);

        assertEquals("Never", list.options.get(0).getTitle().toString());
        assertEquals("Automatic", list.options.get(1).getTitle().toString());
        assertTrue(list.options.get(1).isSelected());
        assertEquals("0.25 sec", list.options.get(2).getTitle().toString());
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
        controller.onModeEnd(true);
        controller.onModeStart(MODE_50HZ, false);
        ShadowLooper.idleMainLooper(AutoFrameRateController.AUTO_PAUSE_MARGIN_MS, TimeUnit.MILLISECONDS);

        assertEquals(Collections.singletonList(false), mPlayWhenReady);

        controller.onModeEnd(true);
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

    /**
     * Chosen by the user: the mode switched to is kept after the player (see ModeSyncManager#keepMode)
     */
    @Test
    public void theModeSwitchedToIsKeptWhenChosen() throws Exception {
        keepModeSetUp(true);
        TestController controller = new TestController(true);

        controller.onModeStart(MODE_50HZ, false);
        controller.onModeEnd(true);

        assertSame(MODE_50HZ, ModeSyncManager.instance().getKeptMode());
    }

    @Test
    public void theModeSwitchedToIsntKeptByDefault() throws Exception {
        keepModeSetUp(false);
        TestController controller = new TestController(true);

        controller.onModeStart(MODE_50HZ, false);
        controller.onModeEnd(true);

        assertFalse(ModeSyncManager.instance().isKeepingMode());
    }

    /**
     * Back in the original mode: the display's own again, nothing kept
     */
    @Test
    public void theOriginalModeIsntKept() throws Exception {
        keepModeSetUp(true);
        TestController controller = new TestController(true);
        controller.onModeStart(MODE_50HZ, false);
        controller.onModeEnd(true);

        controller.onModeStart(new Mode(7, 3840, 2160, 60f), false);
        controller.onModeEnd(true);

        assertFalse(ModeSyncManager.instance().isKeepingMode());
    }

    /**
     * The AFR not applied for a video (e.g. turned off): the mode kept is let go with the original restored
     */
    @Test
    public void theKeptModeIsLetGoWhenTheAfrIsntApplied() throws Exception {
        keepModeSetUp(true);
        TestController controller = new TestController(true);
        controller.onModeStart(MODE_50HZ, false);
        controller.onModeEnd(true);
        getPlayerData().setAfrEnabled(false);

        controller.applyAfr();

        assertFalse(ModeSyncManager.instance().isKeepingMode());
    }

    /**
     * Not with the original mode taken as the one kept: the next video's player keeps the one before
     */
    @Test
    public void theOriginalModeStaysWhileAModeIsKept() throws Exception {
        keepModeSetUp(true);
        TestController controller = new TestController(true);
        controller.onModeStart(MODE_50HZ, false);
        controller.onModeEnd(true);

        controller.onInit();

        assertSame(MODE_60HZ, AutoFrameRateHelper.instance(null).getOriginalMode());
    }

    /**
     * A switch that failed: the mode kept isn't the one a switch before was made to any more
     */
    @Test
    public void aFailedSwitchDoesntLeaveAStaleModeKept() throws Exception {
        keepModeSetUp(true);
        TestController controller = new TestController(true);
        controller.onModeStart(MODE_50HZ, false);
        controller.onModeEnd(true);

        controller.onModeStart(new Mode(8, 3840, 2160, 24f), false);
        controller.onModeError(null);

        assertTrue(ModeSyncManager.instance().getKeptMode() != MODE_50HZ);
    }

    /**
     * The previous video's switch reported late isn't this video's: it's neither kept nor said switched
     */
    @Test
    public void aSwitchOfThePreviousVideoIsForgottenForTheNext() throws Exception {
        keepModeSetUp(true);
        TestController controller = new TestController(true);
        controller.onModeStart(MODE_50HZ, false);

        controller.onNewVideo(null);
        controller.onModeEnd(true);

        assertFalse(ModeSyncManager.instance().isKeepingMode());
    }

    /**
     * A card's preview with the AFR on: the mode kept after the player stays, and the preview isn't held for a switch back
     */
    @Test
    public void aCardPreviewLeavesTheKeptMode() throws Exception {
        keepModeSetUp(true);
        TestController controller = new TestController(true);
        controller.onModeStart(MODE_50HZ, false);
        controller.onModeEnd(true);
        controller.mIsEmbed = true;
        mPlayWhenReady.clear();

        controller.applyAfr();

        assertSame(MODE_50HZ, ModeSyncManager.instance().getKeptMode());
        assertEquals(Collections.emptyList(), mPlayWhenReady);
    }

    /**
     * No switch made (e.g. "Keep refresh rate" turned on during the video): the mode the display is in is kept
     */
    @Test
    public void theModeIsKeptWithNoSwitchMade() throws Exception {
        keepModeSetUp(true);
        TestController controller = new TestController(true);
        controller.mIsAppAfrActive = true;
        controller.mCurrentMode = MODE_50HZ;

        controller.onModeCancel("it matches");

        assertSame(MODE_50HZ, ModeSyncManager.instance().getKeptMode());
    }

    /**
     * With the app's AFR not switching for the video (e.g. a Short), a cancel doesn't touch the mode kept
     */
    @Test
    public void aCancelWithTheAfrSkippedLeavesTheKeptMode() throws Exception {
        keepModeSetUp(true);
        TestController controller = new TestController(true);
        controller.onModeStart(MODE_50HZ, false);
        controller.onModeEnd(true);

        controller.onModeCancel("in original mode");

        assertSame(MODE_50HZ, ModeSyncManager.instance().getKeptMode());
    }

    @Test
    public void theKeepOptionIsASubMenuOfMinimumRates() {
        String any = RuntimeEnvironment.getApplication().getString(com.liskovsoft.smartyoutubetv2.common.R.string.auto_frame_rate_keep_mode_any);
        OptionCategory list = AutoFrameRateController.createAutoFrameRateKeepModeCategory(RuntimeEnvironment.getApplication(),
                getPlayerData());

        assertTrue(hasOption(list, any));
        assertTrue(hasOption(list, "50 Hz and above"));
        assertEquals(7, list.options.size()); // Disabled, Any, 30, 40, 48, 50, 60
    }

    /**
     * With a lowest rate kept of 50 Hz: a 24 Hz mode lets the display go back to its own, a 50 Hz one is kept
     */
    @Test
    public void aModeBelowTheLowestRateKeptIsntKept() throws Exception {
        keepModeSetUp(true);
        getPlayerData().setAfrKeepModeMinRate(50);
        TestController controller = new TestController(true);

        controller.onModeStart(new Mode(8, 3840, 2160, 24f), false);
        controller.onModeEnd(true);

        assertFalse(ModeSyncManager.instance().isKeepingMode());

        controller.onModeStart(MODE_50HZ, false);
        controller.onModeEnd(true);

        assertSame(MODE_50HZ, ModeSyncManager.instance().getKeptMode());
    }

    @Test
    public void theKeptRateAllowsForNtscRates() {
        assertTrue(ModeSyncManager.isKeptRate(24f, 0));
        assertTrue(ModeSyncManager.isKeptRate(50f, 50));
        assertTrue(ModeSyncManager.isKeptRate(49.95f, 50));
        assertTrue(ModeSyncManager.isKeptRate(59.94f, 60));
        assertTrue(ModeSyncManager.isKeptRate(47.952f, 48));
        assertTrue(ModeSyncManager.isKeptRate(60f, 50));
        assertFalse(ModeSyncManager.isKeptRate(23.976f, 30));
        assertFalse(ModeSyncManager.isKeptRate(50f, 60));
        assertFalse(ModeSyncManager.isKeptRate(47.952f, 50));
    }

    @Test
    public void aSkippedFrameRateMatchesItsNtscTwin() {
        List<Integer> rates = Collections.singletonList(48_000);

        assertTrue(AutoFrameRateController.isListedFrameRate(48f, rates));
        assertTrue(AutoFrameRateController.isListedFrameRate(47.952f, rates));
        assertFalse(AutoFrameRateController.isListedFrameRate(24f, rates));
        assertFalse(AutoFrameRateController.isListedFrameRate(50f, rates));
    }

    @Test
    public void aSkippedRefreshRateIsThatRateOnly() {
        List<Integer> rates = Collections.singletonList(47_952);

        assertTrue(AutoFrameRateController.isListedRefreshRate(48_000f / 1_001f, rates));
        assertFalse(AutoFrameRateController.isListedRefreshRate(48f, rates));
    }

    @Test
    public void theDisplaysRatesAreListedOnceLowestFirst() {
        Mode[] modes = {MODE_60HZ, new Mode(4, 1920, 1080, 60f), new Mode(5, 3840, 2160, 48_000f / 1_001f), MODE_50HZ};

        assertEquals(Arrays.asList(47_952, 50_000, 60_000), AutoFrameRateController.getModeRates(modes));
    }

    /**
     * A video of a frame rate the user chose to skip: the AFR isn't applied for it, and the overlay says why
     */
    @Test
    public void aVideoOfASkippedFrameRateIsntSwitchedFor() throws Exception {
        keepModeSetUp(false);
        getPlayerData().setAfrSkipFrameRate(48_000, true);
        TestController controller = new TestController(true);
        mVideoFormat = ExoFormatItem.fromVideoSpec("1920,1080,48,avc1", false);
        mVideo = new Video();

        controller.applyAfr();

        assertEquals("None (skipped for 48 fps)", AfrStatus.getBackend());
    }

    /**
     * A video YouTube tells as 59 fps is played at 59.94 Hz: it got no mode, and the AFR wasn't engaged
     */
    @Test
    @Config(sdk = 31) // the display's mode switching supported in Robolectric (see AutoFrameRateHintTest)
    public void aVideoToldAs59FpsIsSwitchedTo5994Hz() throws Exception {
        keepModeSetUp(false);
        AutoFrameRateHelper helper = setDisplayRates(60f, 60_000f / 1_001f);
        mVideoFormat = ExoFormatItem.fromVideoSpec("1920,1080,59,avc1", false);

        assertEquals(60_000f / 1_001f, helper.getTargetMode(mVideoFormat).getRefreshRate(), 0.001f);
    }

    /**
     * And skipped with 60 fps chosen to skip, as 59.94 fps is
     */
    @Test
    public void aVideoToldAs59FpsIsSkippedWith60FpsChosen() throws Exception {
        keepModeSetUp(false);
        getPlayerData().setAfrSkipFrameRate(60_000, true);
        TestController controller = new TestController(true);
        mVideoFormat = ExoFormatItem.fromVideoSpec("1920,1080,59,avc1", false);
        mVideo = new Video();

        controller.applyAfr();

        assertEquals("None (skipped for 59.94 fps)", AfrStatus.getBackend());
    }

    /**
     * Skipped for the refresh rate the display would have: the overlay says that rate, not the video's frame rate
     */
    @Test
    @Config(sdk = 31) // the display's mode switching supported in Robolectric (see AutoFrameRateHintTest)
    public void aSkippedRefreshRateIsToldAsTheRefreshRate() throws Exception {
        keepModeSetUp(false);
        getPlayerData().setAfrSkipRefreshRate(60_000, true);
        // The display the app's AFR switches (one mode, 60 Hz, in Robolectric)
        AutoFrameRateHelper.instance(RuntimeEnvironment.getApplication());
        TestController controller = new TestController(true);
        mVideoFormat = ExoFormatItem.fromVideoSpec("1920,1080,30,avc1", false);
        mVideo = new Video();

        controller.applyAfr();

        assertEquals("None (skipped for 60 Hz)", AfrStatus.getBackend());
    }

    /**
     * A refresh rate skipped with another rate of the display left for the video: the AFR isn't skipped, the display switched to that
     * rate (see DisplaySyncHelper#setSkippedRefreshRates). It was skipped for the rate alone.
     */
    @Test
    @Config(sdk = 31)
    public void aSkippedRefreshRateGivesWayToAnotherRateOfTheDisplay() throws Exception {
        keepModeSetUp(false);
        getPlayerData().setDoubleRefreshRateEnabled(false);
        getPlayerData().setAfrSkipRefreshRate(30_000, true);
        AutoFrameRateHelper helper = setDisplayRates(60f, 30f);
        helper.setDoubleRefreshRateEnabled(false);
        TestController controller = new TestController(true);
        mVideoFormat = ExoFormatItem.fromVideoSpec("1920,1080,30,avc1", false);
        mVideo = new Video();

        controller.applyAfr();

        assertEquals("None (app AFR skipped for this video)", AfrStatus.getBackend()); // not active in the test controller only
        assertEquals(60f, helper.getTargetMode(mVideoFormat).getRefreshRate(), 0.01f);
    }

    /**
     * The double rate the same: 30 fps with 60 Hz skipped is played at 30 Hz, not skipped for 60 Hz
     */
    @Test
    @Config(sdk = 31)
    public void aSkippedDoubleRateGivesWayToTheSingleRate() throws Exception {
        keepModeSetUp(false);
        getPlayerData().setDoubleRefreshRateEnabled(true);
        getPlayerData().setAfrSkipRefreshRate(60_000, true);
        AutoFrameRateHelper helper = setDisplayRates(60f, 30f);
        helper.setDoubleRefreshRateEnabled(true);
        TestController controller = new TestController(true);
        mVideoFormat = ExoFormatItem.fromVideoSpec("1920,1080,30,avc1", false);
        mVideo = new Video();

        controller.applyAfr();

        assertEquals("None (app AFR skipped for this video)", AfrStatus.getBackend()); // not active in the test controller only
        assertEquals(30f, helper.getTargetMode(mVideoFormat).getRefreshRate(), 0.01f);
    }

    /**
     * A video told as 60 fps, its rate being timed, on a display of 60 and 59.94 Hz: the AFR waits for the rate, one switch, not to
     * 59.94 Hz then back to 60. Applied once it's timed.
     */
    @Test
    @Config(sdk = 31)
    public void theAfrWaitsForTheFrameRateTimed() throws Exception {
        TestController controller = frameRateTimedSetUp(60f, 60f, 60_000f / 1_001f);

        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);

        assertNull(AfrStatus.getBackend()); // not applied

        ((ExoFormatItem) mVideoFormat).setMeasuredFrameRate(59.94f);
        controller.onFrameRateMeasured();

        assertNotNull(AfrStatus.getBackend());
    }

    /**
     * The rate not timed (e.g. a variable one): applied 2 s after the load, as YouTube tells it
     */
    @Test
    @Config(sdk = 31)
    public void theAfrWaitsForTheFrameRateTimed2SecondsAtMost() throws Exception {
        frameRateTimedSetUp(60f, 60f, 60_000f / 1_001f);

        ShadowLooper.idleMainLooper(1_900, TimeUnit.MILLISECONDS);

        assertNull(AfrStatus.getBackend());

        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);

        assertNotNull(AfrStatus.getBackend());
    }

    /**
     * A display with one of 59.94 and 60 Hz only: the rate timed makes no other mode, the AFR is applied without waiting for it
     */
    @Test
    @Config(sdk = 31)
    public void theAfrDoesntWaitForAFrameRateThatMakesNoOtherMode() throws Exception {
        frameRateTimedSetUp(60f, 60f, 50f);

        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);

        assertNotNull(AfrStatus.getBackend());
    }

    /**
     * The rate timed after the AFR was applied, of another mode: the display is switched to it, the video held for it as at a load
     */
    @Test
    public void aFrameRateTimedLateOfAnotherModeIsSwitchedTo() throws Exception {
        TestController controller = lateFrameRateSetUp();
        controller.mIsVideoModeMissing = true;

        controller.onFrameRateMeasured();
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);

        assertEquals(Collections.singletonList(false), mPlayWhenReady);
        assertEquals(2, controller.mAfrApplied);
    }

    @Test
    public void aFrameRateTimedLateOfTheModeChangesNothing() throws Exception {
        TestController controller = lateFrameRateSetUp();

        controller.onFrameRateMeasured();
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);

        assertEquals(Collections.emptyList(), mPlayWhenReady);
        assertEquals(1, controller.mAfrApplied);
    }

    /**
     * Android doesn't switch the display for a player hidden (e.g. background playback after Home): applied once it's shown again
     * (see AutoFrameRateController#onPlayerShown)
     */
    @Test
    public void aFrameRateTimedLateIsntSwitchedToWithThePlayerHidden() throws Exception {
        TestController controller = lateFrameRateSetUp();
        controller.mIsVideoModeMissing = true;
        controller.mIsPlayerShown = false;

        controller.onFrameRateMeasured();
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);

        assertEquals(1, controller.mAfrApplied);
    }

    /**
     * Timed after the switch made, in the margin of "Automatic": switched to its mode once the video is let go, not left in the mode of
     * the rate told for the whole video
     */
    @Test
    public void aFrameRateTimedLateDuringTheMarginIsSwitchedToOnceLetGo() throws Exception {
        getPlayerData().setAfrPauseMs(PlayerData.AFR_PAUSE_AUTO);
        TestController controller = lateFrameRateSetUp();
        controller.onModeStart(MODE_50HZ, false);
        controller.onModeEnd(true);
        controller.mIsVideoModeMissing = true;

        controller.onFrameRateMeasured();

        assertEquals(1, controller.mAfrApplied);

        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS);

        assertEquals(2, controller.mAfrApplied);
    }

    /**
     * The same in the pause chosen by the user: once it ends
     */
    @Test
    public void aFrameRateTimedLateDuringThePauseIsSwitchedToOnceItEnds() throws Exception {
        getPlayerData().setAfrPauseMs(1_000);
        TestController controller = lateFrameRateSetUp();
        controller.onModeStart(MODE_50HZ, false);
        controller.onModeEnd(true);
        controller.mIsVideoModeMissing = true;

        controller.onFrameRateMeasured();

        assertEquals(1, controller.mAfrApplied);

        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS);

        assertEquals(2, controller.mAfrApplied);
    }

    /**
     * On a display that doesn't report its switches (held for less), the hold at a load waits for the video's frame rate timed too: both
     * took 2 s, and the hold could end first, the video played a moment, then was held again for the switch
     */
    @Test
    @Config(sdk = 31)
    public void theHoldAtALoadWaitsForTheFrameRateTimedToo() throws Exception {
        keepModeSetUp(false);
        AutoFrameRateHelper helper = setDisplayRates(60f, 60_000f / 1_001f);
        ExoFormatItem format = ExoFormatItem.fromVideoSpec("1920,1080,60,avc1", false);
        format.setMeasuredFrameRate(0);
        // Not reported to the video's mode: they're counted for each (see getUnconfirmedKey)
        switchUnreported(new TestController(true), helper.getTargetMode(format));

        TestController controller = new TestController(true);
        controller.mIsAppAfrActive = true;
        controller.mIsModeSwitchComing = true;
        controller.mSkipApply = true; // the AFR applied (counted only), no switch: the hold times out
        mVideoFormat = format;
        mVideo = new Video();
        mPlayWhenReady.clear();
        controller.onVideoLoaded(mVideo);

        ShadowLooper.idleMainLooper(2_500, TimeUnit.MILLISECONDS);

        assertEquals(Collections.singletonList(false), mPlayWhenReady);

        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS);

        assertEquals(Arrays.asList(false, true), mPlayWhenReady);
    }

    /**
     * Timed during the switch to the mode of the rate told: switched to its own instead (see AutoFrameRateHelper#apply)
     */
    @Test
    @Config(sdk = 31)
    public void aFrameRateTimedDuringASwitchToAnotherModeIsSwitchedToInstead() throws Exception {
        TestController controller = switchInProgressSetUp();

        ((ExoFormatItem) mVideoFormat).setMeasuredFrameRate(60f);
        controller.onFrameRateMeasured();

        assertEquals(2, controller.mAfrApplied);
    }

    @Test
    @Config(sdk = 31)
    public void aFrameRateTimedDuringASwitchToItsModeChangesNothing() throws Exception {
        TestController controller = switchInProgressSetUp();

        ((ExoFormatItem) mVideoFormat).setMeasuredFrameRate(59.94f);
        controller.onFrameRateMeasured();

        assertEquals(1, controller.mAfrApplied);
    }

    /**
     * A video told at the rate, being timed, loaded on a display of these refresh rates, in the first one
     */
    private TestController frameRateTimedSetUp(float frameRate, float... refreshRates) throws Exception {
        keepModeSetUp(false);
        setDisplayRates(refreshRates);
        TestController controller = new TestController(true);
        controller.mIsAppAfrActive = true;
        ExoFormatItem format = ExoFormatItem.fromVideoSpec("1920,1080," + Math.round(frameRate) + ",avc1", false);
        format.setMeasuredFrameRate(0);
        mVideoFormat = format;
        mVideo = new Video();
        controller.onVideoLoaded(mVideo);
        AfrStatus.onBackend(null); // told at the load: told again once the AFR is applied

        return controller;
    }

    /**
     * A video loaded, the AFR applied (counted only), the rate not timed then
     */
    private TestController lateFrameRateSetUp() throws Exception {
        TestController controller = new TestController(true);
        controller.mIsAppAfrActive = true;
        controller.mSkipApply = true;
        controller.onVideoLoaded(null);
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
        assertEquals(1, controller.mAfrApplied);
        mPlayWhenReady.clear();

        return controller;
    }

    /**
     * A video told as 60 fps, not timed, on a display of 60 and 59.94 Hz, switching to 59.94 Hz (the fps correction's)
     */
    private TestController switchInProgressSetUp() throws Exception {
        keepModeSetUp(false);
        AutoFrameRateHelper helper = setDisplayRates(60f, 60_000f / 1_001f);
        helper.setFpsCorrectionEnabled(true);
        TestController controller = new TestController(true);
        controller.mIsAppAfrActive = true;
        controller.mSkipApply = true;
        mVideoFormat = ExoFormatItem.fromVideoSpec("1920,1080,60,avc1", false);
        mVideo = new Video();
        controller.onVideoLoaded(mVideo);
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
        Mode ntscMode = helper.getTargetMode(mVideoFormat);
        assertEquals(60_000f / 1_001f, ntscMode.getRefreshRate(), 0.001f);
        controller.onModeStart(ntscMode, false);
        assertEquals(1, controller.mAfrApplied);

        return controller;
    }

    /**
     * The display the app's AFR switches, with modes of these refresh rates at its size, in the first one
     */
    private static AutoFrameRateHelper setDisplayRates(float... refreshRates) throws Exception {
        AutoFrameRateHelper helper = AutoFrameRateHelper.instance(RuntimeEnvironment.getApplication());
        Mode current = helper.getCurrentMode();
        android.view.Display.Mode[] modes = new android.view.Display.Mode[refreshRates.length];

        for (int i = 0; i < refreshRates.length; i++) {
            modes[i] = displayMode(current.getModeId() + i, current.getPhysicalWidth(), current.getPhysicalHeight(), refreshRates[i]);
        }

        org.robolectric.shadows.ShadowDisplayManager.setSupportedModes(android.view.Display.DEFAULT_DISPLAY, modes);
        // The display's mode found: not passing for nothing
        assertEquals(refreshRates[0], helper.getCurrentMode().getRefreshRate(), 0.01f);

        return helper;
    }

    /**
     * A refresh rate chosen to skip lets go of a mode kept at it: the app's screens stayed in it till a video played
     */
    @Test
    public void aKeptModeAtARefreshRateChosenToSkipIsLetGo() throws Exception {
        keepModeSetUp(true);
        OptionCategory category = AutoFrameRateController.createAutoFrameRateSkipRefreshRatesCategory(RuntimeEnvironment.getApplication(),
                getPlayerData());
        int rateMilli = Math.round(new com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.UhdHelper(
                RuntimeEnvironment.getApplication()).getSupportedModes()[0].getRefreshRate() * 1000);
        ModeSyncManager.instance().keepMode(new Mode(9, 3840, 2160, rateMilli / 1000f));

        category.options.get(0).onSelect(true);

        assertFalse(ModeSyncManager.instance().isKeepingMode());
        getPlayerData().setAfrSkipRefreshRate(rateMilli, false);
    }

    private static android.view.Display.Mode displayMode(int id, int width, int height, float refreshRate) throws Exception {
        java.lang.reflect.Constructor<android.view.Display.Mode> constructor = android.view.Display.Mode.class.getDeclaredConstructor(
                int.class, int.class, int.class, float.class);
        constructor.setAccessible(true);
        return constructor.newInstance(id, width, height, refreshRate);
    }

    /**
     * The keep mode chosen stays the one chosen with the AFR off, for when it's on
     */
    @Test
    public void theKeepOptionIsShownWithTheAfrOff() throws Exception {
        keepModeSetUp(true);
        getPlayerData().setAfrEnabled(false);

        OptionCategory list = AutoFrameRateController.createAutoFrameRateKeepModeCategory(RuntimeEnvironment.getApplication(),
                getPlayerData());

        assertFalse(list.options.get(0).isSelected());
        assertTrue(list.options.get(1).isSelected());
    }

    /**
     * The AFR turned off came back on with any pause chosen, "Never" and the one already chosen too
     */
    @Test
    public void aPauseChosenLeavesTheAfrOff() {
        getPlayerData().setAfrEnabled(false);
        OptionCategory list = AutoFrameRateController.createAutoFrameRatePauseCategory(RuntimeEnvironment.getApplication(),
                getPlayerData());

        for (int option : new int[] {0, 1, 2}) {
            list.options.get(option).onSelect(true);
            assertFalse("Option " + option, getPlayerData().isAfrEnabled());
        }

        assertEquals(250, getPlayerData().getAfrPauseMs());

        getPlayerData().setAfrEnabled(true);
        list.options.get(0).onSelect(true);
        assertTrue(getPlayerData().isAfrEnabled());
    }

    @Test
    public void aKeepModeChosenLeavesTheAfrOff() throws Exception {
        keepModeSetUp(false);
        getPlayerData().setAfrEnabled(false);
        OptionCategory list = AutoFrameRateController.createAutoFrameRateKeepModeCategory(RuntimeEnvironment.getApplication(),
                getPlayerData());

        for (com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem item : list.options) {
            item.onSelect(true);
            assertFalse(item.getTitle().toString(), getPlayerData().isAfrEnabled());
        }

        assertTrue(getPlayerData().isAfrKeepModeEnabled());
        assertEquals(60, getPlayerData().getAfrKeepModeMinRate());
    }

    /**
     * The AFR turned off with the player's button: its list in the player's menu, made when the player was shown, had it still on
     */
    @Test
    public void thePlayersMenuShowsTheAfrAsItIsNow() throws Exception {
        getPlayerData().setAfrEnabled(true);
        List<com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem> menu = new TestController(true).createMenuOptions();

        getPlayerData().setAfrEnabled(false);
        menu.get(0).onSelect(true);

        List<OptionCategory> shown = com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter
                .instance(RuntimeEnvironment.getApplication()).getCategories();
        assertEquals(1, shown.size());
        assertFalse(shown.get(0).options.get(0).isSelected());
        assertTrue(shown.get(0).isMasterOff());
    }

    private static boolean hasOption(OptionCategory category, String title) {
        for (com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem item : category.options) {
            if (title.equals(String.valueOf(item.getTitle()))) {
                return true;
            }
        }

        return false;
    }

    /**
     * Switches the display didn't report: each hold times out, then the switch's own timeout (15 s) finds it made (see
     * DisplaySyncHelper#onModeChanged)
     */
    private void switchUnreported(TestController controller) {
        switchUnreported(controller, MODE_50HZ);
    }

    private void switchUnreported(TestController controller, Mode mode) {
        for (int i = 0; i < AutoFrameRateController.UNCONFIRMED_SWITCHES; i++) {
            controller.onModeStart(mode, false);
            ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);
            controller.onModeEnd(false);
        }
    }

    /**
     * Audit 1: the system switched the display for the surface's frame rate (seamless, e.g. HDMI QMS) as the video loaded: the AFR is
     * applied then, not half a second on, and the switch is told as made, not as "No switch: ... matches"
     */
    @Test
    public void aSwitchTheSystemMakesIsAppliedForAtOnce() throws Exception {
        TestController controller = new TestController(true);
        controller.mIsModeSwitchComing = true;
        controller.mSkipApply = true;
        controller.mHintTarget = MODE_50HZ;
        controller.mHintSent = true;
        controller.mCurrentMode = MODE_60HZ;
        controller.onVideoLoaded(null);
        mPlayWhenReady.clear();

        controller.mCurrentMode = MODE_50HZ; // the system's switch
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);

        assertEquals(1, controller.mAfrApplied);

        controller.onModeCancel("3840x2160@50 matches"); // the display in the video's mode already (see DisplaySyncHelper#syncDisplayMode)

        assertEquals("Switched to " + UhdHelper.toShortResolution(MODE_50HZ) + " (seamless per Android)", AfrStatus.getModeSwitch());
        assertEquals(Collections.singletonList(true), mPlayWhenReady);

        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);

        assertEquals(1, controller.mAfrApplied); // not again at the delay
    }

    /**
     * No switch of the system's: applied at the delay, as before
     */
    @Test
    public void withoutASwitchOfTheSystemsTheAfrWaitsForTheDelay() throws Exception {
        TestController controller = new TestController(true);
        controller.mIsModeSwitchComing = true;
        controller.mSkipApply = true;
        controller.mHintTarget = MODE_50HZ;
        controller.mHintSent = true;
        controller.mCurrentMode = MODE_60HZ;
        controller.onVideoLoaded(null);

        ShadowLooper.idleMainLooper(400, TimeUnit.MILLISECONDS);

        assertEquals(0, controller.mAfrApplied);

        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);

        assertEquals(1, controller.mAfrApplied);
    }

    /**
     * Audit 2: loaded again during the hold, without the engine released (e.g. the same video): the play state the hold saved, not the
     * player's pause event for it, is restored. The video stayed paused.
     */
    @Test
    public void aVideoLoadedAgainDuringTheHoldPlays() throws Exception {
        TestController controller = new TestController(true);
        controller.mIsModeSwitchComing = true;
        controller.mSkipApply = true;
        controller.onVideoLoaded(null);
        controller.getStateController().setPlayEnabled(false); // the player's pause event, from the hold
        controller.getStateController().restorePlayState(); // the load again: waits for the hold
        mPlayWhenReady.clear();
        controller.mIsModeSwitchComing = false;

        controller.onVideoLoaded(null);

        assertEquals(Collections.singletonList(true), mPlayWhenReady);
    }

    /**
     * Audit 2: loaded again during the hold, for a switch again: held on, not played a moment between the two holds
     */
    @Test
    public void aVideoLoadedAgainForASwitchIsntPlayedBetweenTheHolds() throws Exception {
        TestController controller = new TestController(true);
        controller.mIsModeSwitchComing = true;
        controller.mSkipApply = true;
        controller.onVideoLoaded(null);
        controller.getStateController().restorePlayState(); // the load again: waits for the hold
        mPlayWhenReady.clear();

        controller.onVideoLoaded(null);

        assertEquals(Collections.singletonList(false), mPlayWhenReady);
    }

    /**
     * Audit 2: paused by the user during the hold: stays paused once it's let go. The hold played over the pause.
     */
    @Test
    public void aPausePressedDuringTheHoldIsKept() throws Exception {
        TestController controller = new TestController(true);
        controller.onModeStart(MODE_50HZ, false);

        controller.onPauseClicked();
        controller.onModeEnd(true);

        assertEquals(Arrays.asList(false, false), mPlayWhenReady);
    }

    @Test
    public void aPausePressedDuringThePauseIsKept() throws Exception {
        getPlayerData().setAfrPauseMs(3_000);
        TestController controller = new TestController(true);
        controller.onModeStart(MODE_50HZ, false);

        controller.onPauseClicked();
        ShadowLooper.idleMainLooper(3, TimeUnit.SECONDS);

        assertEquals(Arrays.asList(false, false), mPlayWhenReady);
    }

    @Test
    public void aPlayPressedDuringTheHoldIsKept() throws Exception {
        TestController controller = new TestController(false);
        controller.onModeStart(MODE_50HZ, false);

        controller.onPlayClicked();
        controller.onModeEnd(true);

        assertEquals(Arrays.asList(false, true), mPlayWhenReady);
    }

    /**
     * Audit 2: the player closed during the hold: its block of the play state isn't left for the next player's load
     */
    @Test
    public void thePlayerClosedDuringTheHoldLeavesNoBlock() throws Exception {
        TestController controller = new TestController(true);
        controller.mIsModeSwitchComing = true;
        controller.mSkipApply = true;
        controller.onVideoLoaded(null);

        controller.onFinish();
        controller.getStateController().restorePlayState(); // the next load

        assertEquals(Arrays.asList(false, true), mPlayWhenReady);
    }

    /**
     * Audit 3: a card's preview stopped isn't the player's: no stop for the AFR daemon (see TvQuickActions#sendStopAFR)
     */
    @Test
    public void aCardPreviewStoppedDoesntStopTheAfrDaemon() throws Exception {
        getPlayerData().setAfrEnabled(true);
        TestController controller = new TestController(true);
        controller.mIsEmbed = true;

        controller.onEngineReleased();
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);

        assertFalse(isAfrStopSent());
    }

    /**
     * Audit 3: the stop for the engine released isn't sent once a video is loaded: it undid the start for the video
     */
    @Test
    public void theAfrDaemonIsntStoppedForAVideoLoadedSoon() throws Exception {
        getPlayerData().setAfrEnabled(true);
        TestController controller = new TestController(true);
        controller.mSkipApply = true;
        mVideo = new Video();

        controller.onEngineReleased();
        controller.onVideoLoaded(mVideo);
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);

        assertFalse(isAfrStopSent());
    }

    /**
     * The player's engine released, no video after: the stop is sent, as before
     */
    @Test
    public void thePlayerLeftStopsTheAfrDaemon() throws Exception {
        getPlayerData().setAfrEnabled(true);
        TestController controller = new TestController(true);

        controller.onEngineReleased();
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);

        assertTrue(isAfrStopSent());
    }

    private static boolean isAfrStopSent() {
        return countSent(".STOP_AFR") > 0;
    }

    private static int countSent(String action) {
        int count = 0;

        for (Intent intent : shadowOf(RuntimeEnvironment.getApplication()).getBroadcastIntents()) {
            if (intent.getAction() != null && intent.getAction().endsWith(action)) {
                count++;
            }
        }

        return count;
    }

    /**
     * AFR-06: the daemon started for a video is stopped as the AFR is turned off, once
     */
    @Test
    public void theAfrTurnedOffStopsTheAfrDaemon() throws Exception {
        TestController controller = appliedSetUp(60);
        assertEquals(1, countSent(".START_AFR"));

        getPlayerData().setAfrEnabled(false);
        controller.applyAfr();
        controller.applyAfr();
        controller.onEngineReleased();
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);

        assertEquals(1, countSent(".STOP_AFR"));
    }

    /**
     * AFR-06: turned off in the settings, and the player left without the AFR applied again
     */
    @Test
    public void thePlayerLeftWithTheAfrTurnedOffStopsTheAfrDaemon() throws Exception {
        TestController controller = appliedSetUp(60);

        getPlayerData().setAfrEnabled(false);
        controller.onEngineReleased();
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);

        assertEquals(1, countSent(".STOP_AFR"));
    }

    /**
     * AFR-06: the next video is one the AFR skips: it takes no pending stop back
     */
    @Test
    public void aVideoSkippedNextStopsTheAfrDaemon() throws Exception {
        getPlayerData().setAfrSkipFrameRate(48_000, true);
        TestController controller = appliedSetUp(60);
        mVideoFormat = ExoFormatItem.fromVideoSpec("1920,1080,48,avc1", false);

        controller.onEngineReleased();
        controller.onVideoLoaded(mVideo);
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS);

        assertEquals(1, countSent(".STOP_AFR"));

        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);

        assertEquals(1, countSent(".STOP_AFR"));
        assertEquals(1, countSent(".START_AFR"));
    }

    /**
     * AFR-06: Audio only on: no frames to match
     */
    @Test
    public void audioOnlyStopsTheAfrDaemon() throws Exception {
        TestController controller = appliedSetUp(60);

        getPlayerData().setVideoOff(true);
        controller.applyAfr();

        assertEquals(1, countSent(".STOP_AFR"));
    }

    /**
     * AFR-05: a track of a frame rate skipped: the AFR applied for it at once, the daemon stopped, though the display shows it evenly.
     * Then one that isn't skipped: started again.
     */
    @Test
    public void aTrackSkippedAndNotAnyMoreIsAppliedFor() throws Exception {
        TestController controller = appliedSetUp(60);
        controller.mPlayedEvenly = true;
        controller.mHintSent = true;
        controller.mIsAppAfrActive = true;
        getPlayerData().setAfrSkipFrameRate(48_000, true);
        controller.mAfrApplied = 0;

        mVideoFormat = ExoFormatItem.fromVideoSpec("1920,1080,48,avc1", false);
        controller.onTrackChanged(mVideoFormat);
        controller.onTrackChanged(mVideoFormat);

        assertEquals(1, controller.mAfrApplied);
        assertEquals(1, countSent(".STOP_AFR"));

        mVideoFormat = ExoFormatItem.fromVideoSpec("1920,1080,60,avc1", false);
        controller.onTrackChanged(mVideoFormat);

        assertEquals(2, controller.mAfrApplied);
        assertEquals(2, countSent(".START_AFR"));
    }

    /**
     * AFR-05: the track changed to a skipped one during a hold: looked at once let go
     */
    @Test
    public void aTrackSkippedDuringTheHoldIsAppliedForOnceLetGo() throws Exception {
        TestController controller = appliedSetUp(60);
        controller.mPlayedEvenly = true;
        getPlayerData().setAfrSkipFrameRate(48_000, true);
        controller.onModeStart(MODE_60HZ, false);
        mVideoFormat = ExoFormatItem.fromVideoSpec("1920,1080,48,avc1", false);

        controller.onTrackChanged(mVideoFormat);

        assertEquals(0, countSent(".STOP_AFR"));

        controller.onModeEnd(true);
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);

        assertEquals(1, countSent(".STOP_AFR"));
    }

    /**
     * AFR-05: the track changed in PIP: applied for once shown full screen
     */
    @Test
    public void aTrackSkippedInPipIsAppliedForOnceShown() throws Exception {
        TestController controller = appliedSetUp(60);
        getPlayerData().setAfrSkipFrameRate(48_000, true);
        enterPip(controller);
        mVideoFormat = ExoFormatItem.fromVideoSpec("1920,1080,48,avc1", false);
        controller.onTrackChanged(mVideoFormat);
        assertNull(ReflectionHelpers.getField(controller, "mRateSkipped"));

        leavePip(controller);

        assertNotNull(ReflectionHelpers.getField(controller, "mRateSkipped"));
        assertEquals(1, countSent(".START_AFR"));
        assertEquals("into PIP", 1, countSent(".STOP_AFR"));
    }

    /**
     * AFR-07: into PIP while the AFR waits for the frame rate: timed in PIP it isn't applied, and once shown it is, once
     */
    @Test
    @Config(sdk = 31)
    public void aFrameRateTimedInPipIsAppliedOnceShown() throws Exception {
        TestController controller = frameRateTimedSetUp(60f, 60f, 60_000f / 1_001f);
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS); // applied, and waiting for the rate
        enterPip(controller);
        controller.mAfrApplied = 0;

        ((ExoFormatItem) mVideoFormat).setMeasuredFrameRate(59.94f);
        controller.onFrameRateMeasured();
        ShadowLooper.idleMainLooper(3, TimeUnit.SECONDS);

        assertEquals(0, controller.mAfrApplied);
        assertEquals(0, countSent(".START_AFR"));

        leavePip(controller);
        controller.onPlayerShown(); // resumed too

        assertEquals(1, controller.mAfrApplied);
        assertEquals(1, countSent(".START_AFR"));
    }

    /**
     * AFR-07: a video loaded in PIP: the daemon isn't started till it's shown full screen
     */
    @Test
    public void aVideoLoadedInPipIsAppliedOnceShown() throws Exception {
        TestController controller = appliedSetUp(60);
        enterPip(controller);

        controller.onNewVideo(mVideo);
        controller.onVideoLoaded(mVideo);
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);

        assertEquals(1, countSent(".START_AFR"));

        leavePip(controller);

        assertEquals(2, countSent(".START_AFR"));
    }

    /**
     * The engine released, then a video loaded in PIP before the stop was sent: it's sent still, once, and the video starts the daemon
     * once shown
     */
    @Test
    public void aVideoLoadedSoonInPipDoesntKeepTheAfrDaemonOn() throws Exception {
        TestController controller = appliedSetUp(60);
        controller.onEngineReleased();
        mIsInPip = true; // told as hidden before, with no player: nothing was sent then
        controller.mIsPlayerShown = false;

        controller.onNewVideo(mVideo);
        controller.onVideoLoaded(mVideo);
        assertEquals(0, countSent(".STOP_AFR"));
        ShadowLooper.idleMainLooper(3, TimeUnit.SECONDS);

        assertEquals(1, countSent(".START_AFR"));
        assertEquals(1, countSent(".STOP_AFR"));

        leavePip(controller);

        assertEquals(2, countSent(".START_AFR"));
        assertEquals(1, countSent(".STOP_AFR"));
    }

    /**
     * The same, into PIP once the video is loaded, before the AFR is applied for it
     */
    @Test
    public void pipRightAfterTheLoadDoesntKeepTheAfrDaemonOn() throws Exception {
        TestController controller = appliedSetUp(60);
        controller.onEngineReleased();
        controller.onNewVideo(mVideo);
        controller.onVideoLoaded(mVideo);
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS);
        assertEquals(0, countSent(".STOP_AFR"));

        enterPip(controller);
        ShadowLooper.idleMainLooper(3, TimeUnit.SECONDS);

        assertEquals(1, countSent(".START_AFR"));
        assertEquals(1, countSent(".STOP_AFR"));

        leavePip(controller);
        assertEquals(2, countSent(".START_AFR"));
    }

    /**
     * Into PIP while the video plays: the daemon is stopped, once, and started again once it's shown full screen
     */
    @Test
    public void theAfrDaemonIsStoppedInPip() throws Exception {
        TestController controller = appliedSetUp(60);

        for (int i = 1; i <= 2; i++) {
            enterPip(controller);
            ShadowLooper.idleMainLooper(3, TimeUnit.SECONDS);
            controller.applyAfr(); // e.g. from the AFR's settings
            assertEquals(i, countSent(".START_AFR"));
            assertEquals(i, countSent(".STOP_AFR"));

            leavePip(controller);
            controller.onPlayerShown(); // resumed too
            assertEquals(i + 1, countSent(".START_AFR"));
            assertEquals(i, countSent(".STOP_AFR"));
        }
    }

    @Test
    public void theAfrDaemonNotStartedIsntStoppedInPip() throws Exception {
        TestController controller = new TestController(true);
        mVideo = new Video();
        getPlayerData().setAfrEnabled(false);
        controller.onVideoLoaded(mVideo);
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);

        enterPip(controller);
        leavePip(controller);
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);

        assertEquals(0, countSent(".START_AFR"));
        assertEquals(0, countSent(".STOP_AFR"));
    }

    /**
     * Turned off, with no switch back to make: the window asks for no mode at once, not with the next video
     */
    @Test
    @Config(sdk = 31)
    public void theAfrTurnedOffWithoutASwitchLetsTheModeGo() throws Exception {
        TestController controller = windowSetUp(24f, 60f, 50f);
        controller.applyAfr();
        assertEquals(2, getWindowMode(controller));
        setOriginalMode(new Mode(9, 1280, 720, 75f)); // not listed any more

        getPlayerData().setAfrEnabled(false);
        controller.applyAfr();

        assertEquals(0, getWindowMode(controller));
    }

    /**
     * The same, with the video's format not known
     */
    @Test
    public void aVideoLoadedSoonOfNoFormatDoesntKeepTheAfrDaemonOn() throws Exception {
        TestController controller = appliedSetUp(60);
        controller.onEngineReleased();
        mVideoFormat = null;

        controller.onNewVideo(mVideo);
        controller.onVideoLoaded(mVideo);
        ShadowLooper.idleMainLooper(3, TimeUnit.SECONDS);
        controller.applyAfr();
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);

        assertEquals(1, countSent(".START_AFR"));
        assertEquals(1, countSent(".STOP_AFR"));
    }

    private void enterPip(TestController controller) {
        mIsInPip = true;
        controller.mIsPlayerShown = false;
        controller.onPlayerHidden();
    }

    private void leavePip(TestController controller) {
        mIsInPip = false;
        controller.mIsPlayerShown = true;
        controller.onPlayerShown();
    }

    /**
     * AFR-04: turned off, the original mode is asked for once, then the window asks for none
     */
    @Test
    @Config(sdk = 31)
    public void theAfrTurnedOffRestoresTheDisplayOnce() throws Exception {
        // In Robolectric the display stays in its first mode, of id 0, which a window asks for none with
        TestController controller = windowSetUp(24f, 60f, 50f);
        Mode firstMode = AutoFrameRateHelper.instance(null).getOriginalMode();
        setOriginalMode(new Mode(1, firstMode.getPhysicalWidth(), firstMode.getPhysicalHeight(), 60f));
        controller.applyAfr();
        assertEquals(2, getWindowMode(controller));

        getPlayerData().setAfrEnabled(false);
        controller.applyAfr();

        assertEquals(1, getWindowMode(controller));

        controller.onModeEnd(true);
        controller.applyAfr(); // the next video's

        assertEquals(0, getWindowMode(controller));
    }

    /**
     * AFR-04: turned off away from the player, and the display's mode changed in the system: the next video leaves it
     */
    @Test
    @Config(sdk = 31)
    public void aVideoWithTheAfrOffLeavesTheDisplay() throws Exception {
        TestController controller = windowSetUp(60f, 50f);
        controller.applyAfr();
        getPlayerData().setAfrEnabled(false);
        controller.mActivity = Robolectric.buildActivity(Activity.class).setup().get(); // the player opened again
        setDisplayRates(50f, 60f);

        controller.applyAfr();
        controller.applyAfr();

        assertEquals(0, getWindowMode(controller));
        assertNull(AfrStatus.getModeSwitch());
    }

    /**
     * AFR-04: on again: the display's mode now is the original
     */
    @Test
    @Config(sdk = 31)
    public void theAfrTurnedOnAgainTakesTheDisplaysModeAsTheOriginal() throws Exception {
        TestController controller = windowSetUp(60f, 50f);
        getPlayerData().setAfrEnabled(false);
        controller.applyAfr();
        setDisplayRates(50f, 60f);

        getPlayerData().setAfrEnabled(true);
        controller.applyAfr();

        assertEquals(50f, AutoFrameRateHelper.instance(null).getOriginalMode().getRefreshRate(), 0.01f);
    }

    /**
     * A 25 fps video in a player opened with the AFR on, on a display of these refresh rates, in the first one
     */
    private TestController windowSetUp(float... refreshRates) throws Exception {
        setDisplayRates(refreshRates);
        getPlayerData().setAfrEnabled(true);
        TestController controller = new TestController(true);
        controller.mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        mVideoFormat = ExoFormatItem.fromVideoSpec("1920,1080,25,avc1", false);
        mVideo = new Video();
        controller.onInit();
        restoreStateController(controller);

        return controller;
    }

    private static void restoreStateController(TestController controller) throws Exception {
        Field field = AutoFrameRateController.class.getDeclaredField("mStateController");
        field.setAccessible(true);

        if (field.get(controller) == null) { // none to find in onInit
            field.set(controller, new VideoStateController() {
                @Override
                public PlaybackView getPlayer() {
                    return controller.getPlayer();
                }
            });
        }
    }

    private static int getWindowMode(TestController controller) {
        return controller.mActivity.getWindow().getAttributes().preferredDisplayModeId;
    }

    /**
     * AFR-10: a duration not known isn't a Short's; one known is
     */
    @Test
    public void aDurationNotKnownIsntSkipped() throws Exception {
        TestController controller = appliedSetUp(60);
        assertEquals(1, countSent(".START_AFR"));

        mDurationMs = -1;
        controller.applyAfr();

        assertEquals(2, countSent(".START_AFR"));
        assertEquals(0, countSent(".STOP_AFR"));

        mDurationMs = 20_000;
        controller.applyAfr();

        assertEquals(1, countSent(".STOP_AFR"));
    }

    /**
     * AFR-08: the player's button shows the AFR as it is, turned on or off elsewhere (e.g. in the player's menu)
     */
    @Test
    public void theButtonShowsTheAfrAsItIs() throws Exception {
        TestController controller = appliedSetUp(60);
        assertEquals(Integer.valueOf(PlayerUI.BUTTON_ON), mAfrButton);

        getPlayerData().setAfrEnabled(false);
        controller.applyAfr();

        assertEquals(Integer.valueOf(PlayerUI.BUTTON_OFF), mAfrButton);
    }

    /**
     * AFR-09: the rate the display tells a little otherwise since is shown skipped, and let go of
     */
    @Test
    public void aSkippedRateToldOtherwiseIsShownAndLetGo() throws Exception {
        int rateMilli = Math.round(new UhdHelper(RuntimeEnvironment.getApplication()).getSupportedModes()[0].getRefreshRate() * 1000);
        getPlayerData().setAfrSkipRefreshRate(rateMilli - 1, true);

        OptionItem option = AutoFrameRateController.createAutoFrameRateSkipRefreshRatesCategory(RuntimeEnvironment.getApplication(),
                getPlayerData()).options.get(0);

        assertTrue(option.isSelected());

        option.onSelect(false);

        assertEquals(Collections.emptyList(), getPlayerData().getAfrSkipRefreshRates());
    }

    @Test
    public void ratesToldALittleApartAreListedOnce() {
        assertEquals(Arrays.asList(23_976, 24_000, 59_939, 60_000), AutoFrameRateController.getModeRates(new Mode[] {
                new Mode(1, 3840, 2160, 60f), new Mode(2, 3840, 2160, 59.939f), new Mode(3, 1920, 1080, 59.94f),
                new Mode(4, 3840, 2160, 24f), new Mode(5, 3840, 2160, 23.976f)}));
    }

    /**
     * A video of the frame rate loaded, the AFR applied for it
     */
    private TestController appliedSetUp(int frameRate) throws Exception {
        getPlayerData().setAfrEnabled(true);
        TestController controller = new TestController(true);
        mVideoFormat = ExoFormatItem.fromVideoSpec("1920,1080," + frameRate + ",avc1", false);
        mVideo = new Video();
        controller.onVideoLoaded(mVideo);
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);

        return controller;
    }

    /**
     * Audit 5: into PIP during the hold: let go, the switch called off. The PIP video stayed still till the timeout (5 s).
     */
    @Test
    public void theHoldIsLetGoInPip() throws Exception {
        TestController controller = new TestController(true);
        controller.onModeStart(MODE_50HZ, false);
        controller.mSwitchesCancelled = 0;

        controller.onPlayerHidden();

        assertEquals(Arrays.asList(false, true), mPlayWhenReady);
        assertEquals(1, controller.mSwitchesCancelled);
    }

    @Test
    public void thePauseIsLetGoInPip() throws Exception {
        getPlayerData().setAfrPauseMs(3_000);
        TestController controller = new TestController(true);
        controller.onModeStart(MODE_50HZ, false);

        controller.onPlayerHidden();

        assertEquals(Arrays.asList(false, true), mPlayWhenReady);
    }

    /**
     * Audit 6: the video's track changed to one the display's mode doesn't show evenly (e.g. Audio only turned off, another quality):
     * held for and switched again
     */
    @Test
    public void aTrackOfAnotherModeIsSwitchedFor() throws Exception {
        TestController controller = trackSetUp();

        controller.onTrackChanged(ExoFormatItem.fromVideoSpec("3840,2160,25,vp9", false));

        assertEquals(Collections.singletonList(false), mPlayWhenReady);

        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);

        assertEquals(1, controller.mAfrApplied);
    }

    /**
     * One the display's mode shows evenly (e.g. 30 fps on 60 Hz): no switch for it
     */
    @Test
    public void aTrackPlayedEvenlyIsntSwitchedFor() throws Exception {
        TestController controller = trackSetUp();
        controller.mPlayedEvenly = true;

        controller.onTrackChanged(ExoFormatItem.fromVideoSpec("3840,2160,30,vp9", false));
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);

        assertEquals(Collections.emptyList(), mPlayWhenReady);
        assertEquals(0, controller.mAfrApplied);
    }

    @Test
    public void aTrackOfTheModeIsntSwitchedFor() throws Exception {
        TestController controller = trackSetUp();
        controller.mTargetMode = MODE_60HZ;

        controller.onTrackChanged(ExoFormatItem.fromVideoSpec("3840,2160,60,vp9", false));
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);

        assertEquals(0, controller.mAfrApplied);
    }

    /**
     * Changed during the hold: looked at once it's let go
     */
    @Test
    public void aTrackChangedDuringTheHoldIsSwitchedForOnceLetGo() throws Exception {
        TestController controller = trackSetUp();
        FormatItem track = ExoFormatItem.fromVideoSpec("3840,2160,25,vp9", false);
        mVideoFormat = track;
        controller.onModeStart(MODE_60HZ, false);

        controller.onTrackChanged(track);
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);

        assertEquals(0, controller.mAfrApplied);

        controller.onModeEnd(true);
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);

        assertEquals(1, controller.mAfrApplied);
    }

    /**
     * Changed during a switch nothing was held for (e.g. Audio only turned on, then off before the display reported it): looked at
     * once the switch ends. It was dropped, and the video played in the mode of the switch till the next one.
     */
    @Test
    public void aTrackChangedDuringASwitchNotHeldForIsSwitchedForOnceItEnds() throws Exception {
        TestController controller = trackSetUp();
        FormatItem track = ExoFormatItem.fromVideoSpec("3840,2160,25,vp9", false);
        mVideoFormat = track;
        getPlayerData().setVideoOff(true);
        controller.onModeStart(MODE_60HZ, false); // Audio only: not held
        getPlayerData().setVideoOff(false);

        controller.onTrackChanged(track);
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);

        assertEquals(0, controller.mAfrApplied);

        controller.onModeEnd(true);
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);

        assertEquals(1, controller.mAfrApplied);
    }

    /**
     * The video loaded, the AFR applied, the display in 60 Hz, a 50 Hz mode for the next track
     */
    private TestController trackSetUp() throws Exception {
        getPlayerData().setAfrEnabled(true);
        TestController controller = new TestController(true);
        controller.mSkipApply = true;
        controller.onVideoLoaded(null);
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        controller.mAfrApplied = 0;
        mPlayWhenReady.clear();
        controller.mIsAppAfrActive = true;
        controller.mCurrentMode = MODE_60HZ;
        controller.mTargetMode = MODE_50HZ;

        return controller;
    }

    /**
     * Audit 6: Audio only: nothing to see, the sound isn't stopped for the display's switch
     */
    @Test
    public void audioOnlyIsntHeldForASwitch() throws Exception {
        getPlayerData().setVideoOff(true);
        TestController controller = new TestController(true);

        controller.onModeStart(MODE_50HZ, false);

        assertEquals(Collections.emptyList(), mPlayWhenReady);
    }

    /**
     * Audit 6: the video's format gone by the time the AFR is applied: told as no switch, the hold let go. It waited out its 5 s.
     */
    @Test
    public void aFormatUnknownAtTheApplyLetsTheHoldGo() throws Exception {
        getPlayerData().setAfrEnabled(true);
        TestController controller = new TestController(true);
        controller.mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        controller.mIsModeSwitchComing = true;
        mVideo = new Video();
        controller.onVideoLoaded(mVideo);

        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);

        assertEquals(Arrays.asList(false, true), mPlayWhenReady);
        assertEquals("No switch: format unknown", AfrStatus.getModeSwitch());
    }

    /**
     * Audit 8: a hold timed out while the switch goes on (5 s against its 15 s) is counted as not reported once the switch ends so
     */
    @Test
    public void aHoldTimedOutIsCountedOnceTheSwitchEndsUnreported() throws Exception {
        TestController controller = new TestController(true);
        controller.onModeStart(MODE_50HZ, false);
        ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);

        assertEquals(0, controller.getUnconfirmedSwitches());

        controller.onModeEnd(false);

        assertEquals(1, controller.getUnconfirmedSwitches());
    }

    /**
     * Audit 8: a switch the display refused isn't one it didn't report: two of a broken mode cut the holds of the modes that switch
     */
    @Test
    public void aSwitchRefusedAfterTheHoldIsntCounted() throws Exception {
        TestController controller = new TestController(true);
        controller.onModeStart(MODE_50HZ, false);
        ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);

        controller.onModeError(MODE_50HZ); // as DisplaySyncHelper#onModeChanged tells it
        controller.onModeEnd(false);

        assertEquals(0, controller.getUnconfirmedSwitches());
    }

    /**
     * Ended unreported while still held (e.g. for the video loaded again): counted once
     */
    @Test
    public void aSwitchEndedUnreportedDuringAHoldIsCountedOnce() throws Exception {
        TestController controller = new TestController(true);
        controller.onModeStart(MODE_50HZ, false);
        ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);
        controller.mIsModeSwitchComing = true;
        controller.mSkipApply = true;
        controller.onVideoLoaded(null); // held again, the switch going on

        controller.onModeEnd(false);

        assertEquals(1, controller.getUnconfirmedSwitches());
    }

    /**
     * Audit 8: another display (e.g. another TV or AVR) reports its switches or not on its own: the count starts again
     */
    @Test
    public void theSwitchesNotReportedAreForgottenOnAnotherDisplay() throws Exception {
        TestController controller = new TestController(true);
        controller.mModesSignature = "3840x2160@60";
        switchUnreported(controller);

        assertEquals(AutoFrameRateController.UNCONFIRMED_SWITCHES, controller.getUnconfirmedSwitches());

        controller.mModesSignature = "1920x1080@60";

        assertEquals(0, controller.getUnconfirmedSwitches());
    }

    /**
     * Audit 9: Amazon's overlay shown before the switch (see UhdHelper#getSwitchStartDelayMs) isn't taken from the hold
     */
    @Test
    public void theHoldWaitsForAmazonsOverlayToo() throws Exception {
        TestController controller = new TestController(true);
        controller.mSwitchStartDelayMs = 2_000;
        controller.onModeStart(MODE_50HZ, false);

        ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);

        assertEquals(Collections.singletonList(false), mPlayWhenReady);

        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS);

        assertEquals(Arrays.asList(false, true), mPlayWhenReady);
    }

    @Test
    public void thePauseWaitsForAmazonsOverlayToo() throws Exception {
        getPlayerData().setAfrPauseMs(3_000);
        TestController controller = new TestController(true);
        controller.mSwitchStartDelayMs = 2_000;
        controller.onModeStart(MODE_50HZ, false);

        ShadowLooper.idleMainLooper(3, TimeUnit.SECONDS);

        assertEquals(Collections.singletonList(false), mPlayWhenReady);

        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS);

        assertEquals(Arrays.asList(false, true), mPlayWhenReady);
    }

    /**
     * Audit 11: a setting changed in the AFR panel of the player's button applies with the AFR as it closes
     */
    @Test
    public void aSettingChangedInThePanelIsAppliedWithTheAfr() throws Exception {
        TestController controller = new TestController(true);
        AutoFrameRateHelper helper = AutoFrameRateHelper.instance(null);
        helper.setFpsCorrectionEnabled(mSavedFpsCorrection);
        getPlayerData().setAfrFpsCorrectionEnabled(!mSavedFpsCorrection);

        controller.applyAfr();

        assertEquals(!mSavedFpsCorrection, helper.isFpsCorrectionEnabled());
    }

    /**
     * Audit 11: the AFR turned off while the player was away: applied as it's back, the display restored
     */
    @Test
    public void theAfrTurnedOffWhileAwayIsAppliedOnResume() throws Exception {
        getPlayerData().setAfrEnabled(true);
        TestController controller = new TestController(true);
        controller.onVideoLoaded(null);
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        getPlayerData().setAfrEnabled(false);
        controller.mAfrApplied = 0;

        controller.onViewResumed();

        assertEquals(1, controller.mAfrApplied);
    }

    @Test
    public void withTheAfrOffAllAlongNothingIsAppliedOnResume() throws Exception {
        getPlayerData().setAfrEnabled(false);
        TestController controller = new TestController(true);
        controller.onVideoLoaded(null);
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
        controller.mAfrApplied = 0;

        controller.onViewResumed();

        assertEquals(0, controller.mAfrApplied);
    }

    /**
     * Audit 17: with the AFR off the display isn't read at the player's start, nor the boot resolution written
     */
    @Test
    public void theDisplayIsntReadAtTheStartWithTheAfrOff() throws Exception {
        setDisplayRates(60f, 50f);
        getPlayerData().setAfrEnabled(false);
        TestController controller = new TestController(true);
        controller.mActivity = Robolectric.buildActivity(Activity.class).setup().get();

        controller.onInit();

        assertNull(AutoFrameRateHelper.instance(null).getOriginalMode());
    }

    @Test
    public void theDisplayIsReadAtTheStartWithTheAfrOn() throws Exception {
        setDisplayRates(60f, 50f);
        getPlayerData().setAfrEnabled(true);
        TestController controller = new TestController(true);
        controller.mActivity = Robolectric.buildActivity(Activity.class).setup().get();

        controller.onInit();

        assertNotNull(AutoFrameRateHelper.instance(null).getOriginalMode());
    }

    /**
     * Audit 17: turned on after the player started: the display's mode before the first switch is saved as the original
     */
    @Test
    public void theOriginalModeIsSavedWithTheAfrTurnedOnLater() throws Exception {
        setDisplayRates(60f, 50f);
        getPlayerData().setAfrEnabled(true);
        TestController controller = new TestController(true);
        controller.mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        mVideo = new Video();

        controller.applyAfr();

        assertNotNull(AutoFrameRateHelper.instance(null).getOriginalMode());
    }

    /**
     * Audit 2: loaded again during the hold, for a pause of the user's this time (the setting changed): the pause's block is taken
     * before the hold's is let go, not played a moment between
     */
    @Test
    public void aVideoLoadedAgainFromTheHoldToThePauseIsntPlayedBetween() throws Exception {
        TestController controller = new TestController(true);
        controller.mIsModeSwitchComing = true;
        controller.mSkipApply = true;
        controller.onVideoLoaded(null);
        controller.getStateController().restorePlayState(); // the load again: waits for the hold
        getPlayerData().setAfrPauseMs(3_000);
        mPlayWhenReady.clear();

        controller.onVideoLoaded(null);

        assertFalse(mPlayWhenReady.contains(true));
    }

    /**
     * Audit 8: another switch asked for (here with the player hidden): the hold timed out before is forgotten, not counted at its end
     */
    @Test
    public void aSwitchAskedForAgainForgetsTheHoldTimedOutBefore() throws Exception {
        TestController controller = new TestController(true);
        controller.onModeStart(MODE_50HZ, false);
        ShadowLooper.idleMainLooper(5, TimeUnit.SECONDS);
        controller.mIsPlayerShown = false;

        controller.onModeStart(MODE_60HZ, false);
        controller.onModeEnd(false);

        assertEquals(0, controller.getUnconfirmedSwitches());
    }

    /**
     * Audit fix: onInit() gives AutoFrameRateHelper the app context even when AFR starts off (without reading the display),
     * so isSupportedAsRead() / HQ dialog AFR options and enabling AFR later work on the first video.
     */
    @Test
    public void afrIsSupportedAfterOnInitWithAfrOff() throws Exception {
        AutoFrameRateHelper.resetInstance();
        setDisplayRates(60f, 50f);
        getPlayerData().setAfrEnabled(false);
        TestController controller = new TestController(true);
        controller.mActivity = Robolectric.buildActivity(Activity.class).setup().get();

        controller.onInit();

        assertNull(AutoFrameRateHelper.instance(null).getOriginalMode());
        assertTrue(AutoFrameRateHelper.instance(null).isSupportedAsRead());
    }

    /**
     * Audit fix: dropping playback blocks on player close does not restore a pending play state from the previous load.
     */
    @Test
    public void droppingPlaybackBlocksOnFinishDoesNotRestorePendingPlayState() throws Exception {
        TestController controller = new TestController(true);
        controller.mIsModeSwitchComing = true;
        controller.mSkipApply = true;
        controller.onVideoLoaded(null);
        controller.getStateController().restorePlayState();
        mPlayWhenReady.clear();

        controller.onFinish();

        assertTrue(mPlayWhenReady.isEmpty());
    }

    /**
     * Audit fix: dropping playback blocks on video switch does not restore the previous video's pending play state.
     */
    @Test
    public void droppingPlaybackBlocksOnNewVideoDoesNotRestorePendingPlayState() throws Exception {
        TestController controller = new TestController(true);
        controller.mIsModeSwitchComing = true;
        controller.mSkipApply = true;
        controller.onVideoLoaded(null);
        controller.getStateController().restorePlayState();
        mPlayWhenReady.clear();

        controller.onNewVideo(new Video());

        assertTrue(mPlayWhenReady.isEmpty());
    }

    private void keepModeSetUp(boolean keepMode) throws Exception {
        getPlayerData().setAfrEnabled(true);
        getPlayerData().setAfrKeepModeEnabled(keepMode);
        setOriginalMode(MODE_60HZ);
    }

    private static void setOriginalMode(Mode mode) throws Exception {
        Field helperField = AutoFrameRateHelper.class.getDeclaredField("mSyncHelper");
        helperField.setAccessible(true);
        Object syncHelper = helperField.get(AutoFrameRateHelper.instance(null));
        Field modeField = DisplaySyncHelper.class.getDeclaredField("mOriginalMode");
        modeField.setAccessible(true);
        modeField.set(syncHelper, mode);
    }

    private class TestController extends AutoFrameRateController {
        private final PlaybackView mPlayer = recordingPlayer();
        private boolean mIsModeSwitchComing;
        private boolean mIsVideoModeMissing;
        private boolean mIsAppAfrActive;
        private boolean mIsEmbed;
        private Mode mCurrentMode;
        private int mAfrApplied;
        private boolean mSkipApply;
        private boolean mIsPlayerShown = true;
        private int mSwitchesCancelled;
        /**
         * Overrides the mode worked out at a load (see updateHintAndBackend) when set
         */
        private Mode mHintTarget;
        private Boolean mHintSent;
        private Mode mTargetMode;
        private boolean mPlayedEvenly;
        private long mSwitchStartDelayMs;
        private String mModesSignature;
        private Activity mActivity;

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
        boolean isAppAfrActive() {
            return mIsAppAfrActive;
        }

        @Override
        protected boolean isEmbedPlayer() {
            return mIsEmbed;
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
        Mode updateHintAndBackend() {
            Mode targetMode = super.updateHintAndBackend();

            return mHintTarget != null ? mHintTarget : targetMode;
        }

        @Override
        boolean isFrameRateHintSent() {
            return mHintSent != null ? mHintSent : super.isFrameRateHintSent();
        }

        @Override
        Mode getTargetMode(FormatItem format) {
            return mTargetMode;
        }

        @Override
        boolean isPlayedEvenly(FormatItem format) {
            return mPlayedEvenly;
        }

        @Override
        long getSwitchStartDelayMs() {
            return mSwitchStartDelayMs;
        }

        @Override
        String getModesSignature() {
            return mModesSignature;
        }

        @Override
        public Activity getActivity() {
            return mActivity != null ? mActivity : super.getActivity();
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
                    } else if (method.getName().equals("getVideoFormat")) {
                        return mVideoFormat;
                    } else if (method.getName().equals("getVideo")) {
                        return mVideo;
                    } else if (method.getName().equals("getDurationMs") && mVideo != null) {
                        return mDurationMs;
                    } else if (method.getName().equals("isInPIPMode")) {
                        return mIsInPip;
                    } else if (method.getName().equals("setButtonState") && (Integer) args[0] == R.id.action_afr) {
                        mAfrButton = (Integer) args[1];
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
