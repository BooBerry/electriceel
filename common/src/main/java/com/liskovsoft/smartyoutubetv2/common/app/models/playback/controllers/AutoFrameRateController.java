package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.SystemClock;
import android.view.Window;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.core.util.Supplier;

import com.google.android.exoplayer2.video.VideoFrameRateHint;
import com.google.android.exoplayer2.video.VideoFrameReleaseTimeHelper;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.BasePlayerController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerUI;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.AutoFrameRateHelper;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.SettingsLog;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.AfrStatus;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.DeviceCapabilities;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.VideoStarts;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.FrameRateMeter;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.ModeSyncManager;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.DisplayHolder.Mode;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.DisplaySyncHelper.AutoFrameRateListener;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.UhdHelper;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.utils.TvQuickActions;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class AutoFrameRateController extends BasePlayerController implements AutoFrameRateListener {
    private static final String TAG = AutoFrameRateController.class.getSimpleName();
    private static final long AUTO_FRAME_RATE_DELAY_MS = 500;
    /**
     * The AFR waits for the video's frame rate timed (see isFrameRateAwaited) this long from its load at most
     */
    private static final long FRAME_RATE_WAIT_MS = 2_000;
    private static final int AUTO_FRAME_RATE_ID = 21;
    private static final int AUTO_FRAME_RATE_VIDEO_PAUSE_ID = 22;
    private static final int AUTO_FRAME_RATE_MODES_ID = 23;
    private static final int AUTO_FRAME_RATE_KEEP_MODE_ID = 24;
    private static final int AUTO_FRAME_RATE_SKIP_FRAME_RATES_ID = 25;
    private static final int AUTO_FRAME_RATE_SKIP_REFRESH_RATES_ID = 26;
    /**
     * The lowest refresh rates the keep mode may keep (see PlayerData#getAfrKeepModeMinRate), in Hz
     */
    private static final int[] KEEP_MODE_MIN_RATES = {30, 40, 48, 50, 60};
    /**
     * The video frame rates the AFR may be skipped for (see PlayerData#getAfrSkipFrameRates), in thousandths of fps: each its NTSC
     * twin too (see isListedFrameRate)
     */
    private static final int[] SKIP_FRAME_RATES = {15_000, 24_000, 25_000, 30_000, 48_000, 50_000, 60_000};
    private static final long SHORTS_DURATION_MIN_MS = 30 * 1_000;
    private static final long SHORTS_DURATION_MAX_MS = 61 * 1_000;
    /** The longest wait for the display to report a mode switch */
    private static final long MODE_SWITCH_TIMEOUT_MS = 5_000;
    /**
     * A pause for a switch (see maybePausePlayback) with no pause of the user's to wait for, and the longest one blocked for a switch
     * that never starts (see savePlayback)
     */
    private static final int PLAY_BLOCK_TIMEOUT_MS = 5_000;
    /**
     * The wait for a mode the display didn't report UNCONFIRMED_SWITCHES switches to running: as long as the stall the hold is for (see
     * holdPlayback), not the whole timeout each time (DBRPJG76: 12 starts held 5.5 s, none reported)
     */
    private static final long UNCONFIRMED_MODE_SWITCH_TIMEOUT_MS = 2_000;
    @VisibleForTesting
    static final int UNCONFIRMED_SWITCHES = 2;
    /**
     * With the AFR pause "Automatic" (see PlayerData#AFR_PAUSE_AUTO): the wait after the display reports the switch, for the TV to
     * show the picture. Android reports the box's switch only: the TV takes a moment more to lock on to the new signal.
     */
    @VisibleForTesting
    static final long AUTO_PAUSE_MARGIN_MS = 1_000;
    private static final String PREFS = "afr_mode_switches";
    /**
     * With the mode after it (see getUnconfirmedKey)
     */
    private static final String KEY_UNCONFIRMED = "unconfirmed";
    /**
     * The display's modes the switches not reported were counted for (see getUnconfirmedSwitches)
     */
    private static final String KEY_MODES = "modes";
    /**
     * How often the display is looked at for a switch the system makes before the AFR is applied (see checkSystemSwitch)
     */
    private static final long SYSTEM_SWITCH_CHECK_MS = 100;
    /**
     * The AFR's blocks of the play state restored at a load (see VideoStateController#blockPlay)
     */
    private static final String PLAY_BLOCK_HOLD = "AFR hold";
    private static final String PLAY_BLOCK_PAUSE = "AFR pause";
    /**
     * Why a hold ends (see releasePlayback): the engine, and the video it held with it, let go
     */
    private static final String HOLD_ENDED_ENGINE_RELEASED = "engine released";
    private final AutoFrameRateHelper mAutoFrameRateHelper;
    private final ModeSyncManager mModeSyncManager;
    private final Runnable mApplyAfr = this::applyAfr;
    private final Runnable mOnFrameRateMeasured = this::onFrameRateMeasured;
    private final Runnable mCheckSystemSwitch = this::checkSystemSwitch;
    private final Runnable mCheckTrack = () -> {
        if (getPlayer() != null) {
            onTrackChanged(getPlayer().getVideoFormat());
        }
    };
    /**
     * The display's mode for the video, worked out at its load, which the system may switch to for the surface's frame rate (seamless,
     * e.g. HDMI QMS) before the AFR is applied (see checkSystemSwitch): null for none
     */
    @Nullable
    private Mode mSystemSwitchMode;
    /**
     * The video's track changed while held or paused, or during a switch (see onTrackChanged): looked at again once let go
     */
    private boolean mIsTrackCheckPending;
    /**
     * The hold for a switch timed out while the switch went on (see countModeSwitch): counted as not reported once it ends unreported
     */
    private boolean mIsUnconfirmedPending;
    /**
     * The mode last asked for, or to be asked for the video loaded: the one its switches are counted for (see getUnconfirmedSwitches)
     */
    @Nullable
    private Mode mCountedMode;
    /**
     * The AFR was on when last applied (see applyAfr): turned off since, the display is restored (see onViewResumed)
     */
    private boolean mWasAfrEnabled;
    /**
     * The AFR was off since the original mode was saved: the display may be in another one since (see renewOriginalMode)
     */
    private boolean mIsOriginalModeOld;
    /**
     * The AFR is to be applied for the video (see applyAfrDelayed), and wasn't yet
     */
    private boolean mIsApplyPending;
    /**
     * The AFR wasn't applied for the video as the player was in PIP: applied once it's shown full screen (see onPlayerShown)
     */
    private boolean mIsApplyMissed;
    /**
     * The AFR daemon was sent a start, and no stop since (see TvQuickActions)
     */
    private boolean mIsAfrDaemonStarted;
    /**
     * FIX (fork): the daemon's stop for the engine released was put off for a video loaded since: sent if that one doesn't start it (in
     * PIP, or its format isn't known), else it stayed in the mode of the video before
     */
    private boolean mIsAfrStopOwed;
    /**
     * The AFR waits for the video's frame rate timed till then at most (see SystemClock#uptimeMillis)
     */
    private long mFrameRateWaitEndMs;
    /**
     * The AFR is applied once the video's frame rate is timed (see isFrameRateAwaited)
     */
    private boolean mIsFrameRateAwaited;
    /**
     * The display mode the app last switched the display to in this run, as DeviceCapabilities#describeCurrentMode tells one, and when
     * (elapsed realtime): null and -1 for none (see describeModeOwner)
     */
    @Nullable
    private static String sLastAppMode;
    private static long sLastAppModeAtMs = -1;
    /**
     * The video's frame rate was timed while held or paused (see onFrameRateMeasured): looked at again once let go (see
     * checkFrameRateAgain)
     */
    private boolean mIsFrameRateCheckPending;
    private final Runnable mApplyAfrStop = this::applyAfrStop;
    private boolean mIsPlay;
    /**
     * The playback was blocked for the pause chosen by the user (see savePlayback, maybePausePlayback): restorePlayback undoes it
     */
    private boolean mIsPlayBlocked;
    private boolean mIsHeld;
    /**
     * A frame rate hint other than none was given to the player, and not cleared since (see updateFrameRateHint)
     */
    private boolean mIsFrameRateHintSent;
    /**
     * The mode the app last asked the display for, till it's reported (see onModeEnd), for the debug overlay (see AfrStatus)
     */
    @Nullable
    private Mode mRequestedMode;
    /**
     * Android said the switch to mRequestedMode is seamless (see onModeStart)
     */
    private boolean mIsRequestedSeamless;
    /**
     * Of a switch, for the debug overlay: Android's word, which the display may not keep (see onModeStart)
     */
    // Android's word, from the modes the box lists (Display.Mode#getAlternativeRefreshRates), not the user's "Match content frame rate":
    // the box or the TV may still blank the screen
    private static final String SEAMLESS = " (seamless per Android)";
    private static final String NOT_SEAMLESS = " (not seamless)";
    /**
     * Since when the playback is held (elapsed realtime, see holdPlayback)
     */
    private long mHeldSinceMs;
    private boolean mIsHeldPlay;
    /**
     * The display mode will switch for the video loaded (see isModeSwitchComing), worked out once as it loads
     */
    private boolean mIsSwitchComing;
    /**
     * The switch foreseen (see mIsSwitchComing), for the start's afr pause row (see VideoStarts#onAfrPauseStart): e.g.
     * "1920x1080@60.0 to 1920x1080@25.0", "back to the original mode", "applied again"; null for none told
     */
    @Nullable
    private String mSwitchComingDetail;
    /**
     * The mode the display switched to for the video (see onModeEnd), null if none: a cancel while it's in it doesn't undo it on the
     * overlay (see onModeCancel)
     */
    private Mode mSwitchedMode;
    /**
     * The mode asked for the video loaded that the display answered with another one (see onOtherModeMade), and that one: null for none
     */
    @Nullable
    private Mode mNotMadeMode;
    @Nullable
    private Mode mOtherMode;
    /**
     * The video is loaded (see onVideoLoaded): its format is the one played, not the previous video's (see onPlayerShown)
     */
    private boolean mIsVideoLoaded;
    /**
     * The AFR is skipped for the video's frame rate, or the refresh rate it would have (see getFrameRateSkipped,
     * getRefreshRateSkipped), worked out with the display's modes read (see updateHintAndBackend)
     */
    private String mRateSkipped;
    private final Runnable mReleasePlayback = () -> releasePlayback(VideoStarts.MODE_SWITCH_TIMED_OUT);
    /**
     * How the hold ends after its margin (see mReleasePlaybackAfterMargin): the switch reported, or made by the system
     */
    private String mMarginReleaseHow = VideoStarts.MODE_SWITCH_REPORTED;
    private final Runnable mReleasePlaybackAfterMargin = () -> releasePlayback(mMarginReleaseHow);
    private VideoStateController mStateController;
    private HQDialogController mHQDialogController;
    private final Runnable mPlaybackResumeHandler = () -> {
        if (getPlayer() != null) {
            restorePlayback("pause over");
        }
    };

    public AutoFrameRateController() {
        mAutoFrameRateHelper = AutoFrameRateHelper.instance(null);
        mAutoFrameRateHelper.setListener(this);
        mModeSyncManager = ModeSyncManager.instance();
    }

    @Override
    public void onInit() {
        // Ensure DisplaySyncHelper has the app context even when AFR starts disabled (without reading the display)
        AutoFrameRateHelper.instance(getContext());
        // The display left in the last video's mode (see keepOrClearMode) is not the original: the one before stays. FIX: with the AFR
        // on only: with it off the display was read, and the boot resolution written, at each player start. Saved once it's turned
        // on, before its first switch (see applyAfr).
        if (getPlayerData() != null && getPlayerData().isAfrEnabled()
                && (!mModeSyncManager.isKeepingMode() || mAutoFrameRateHelper.getOriginalMode() == null)) {
            mAutoFrameRateHelper.saveOriginalState(getActivity());
            mIsOriginalModeOld = false;
        }
        updateResample();
        FrameRateMeter.setOnMeasured(mOnFrameRateMeasured);
        mStateController = getController(VideoStateController.class);
        mHQDialogController = getController(HQDialogController.class);
    }

    @Override
    public void onViewResumed() {
        syncSettings();
        addUiOptions();
        updateResample();

        // FIX: the AFR turned off elsewhere (e.g. in the settings) while the player was away: the display stayed in the video's mode,
        // and the surface told its frame rate on, till the next video. With the AFR off all along, nothing.
        if (mIsVideoLoaded && mWasAfrEnabled && getPlayer() != null && !getPlayerData().isAfrEnabled()) {
            applyAfr();
        }

        onPlayerShown();
    }

    /**
     * The AFR's settings, from the user's (see PlayerData): no call to the system
     */
    private void syncSettings() {
        if (getPlayerData() == null) {
            return;
        }

        mAutoFrameRateHelper.setFpsCorrectionEnabled(getPlayerData().isAfrFpsCorrectionEnabled());
        mAutoFrameRateHelper.setResolutionSwitchEnabled(getPlayerData().isAfrResSwitchEnabled(), false);
        mAutoFrameRateHelper.setDoubleRefreshRateEnabled(getPlayerData().isDoubleRefreshRateEnabled());
        mAutoFrameRateHelper.setSkip24RateEnabled(getPlayerData().isSkip24RateEnabled());
        mAutoFrameRateHelper.setSkippedRefreshRates(getPlayerData().getAfrSkipRefreshRates());
    }

    /**
     * FIX: the player shown again (back from Home with background playback, or out of PIP) in another mode than the video's: Android
     * switches the display for it, as its window still asks for the mode, e.g. one not made while it was hidden (see
     * DisplaySyncHelper#onModeChanged). The video played on into the blank screen, and the overlay said the switch failed. It's held
     * for and told as at a video's load (see onVideoLoaded). Nothing when the display is in the video's mode (e.g. after a dialog).
     */
    public void onPlayerShown() {
        if (mIsVideoLoaded && getPlayer() != null && !getPlayer().isInPIPMode() && mStateController != null && !mIsHeld && !mIsPlayBlocked) {
            // FIX (fork): the track changed in PIP to one the AFR skips, or not any more
            if (applyIfSkipChanged()) {
                return;
            }

            // FIX (fork): not applied in PIP (see onPlayerHidden). One that switches is held for, below.
            if (mIsApplyMissed && !isVideoModeMissing()) {
                applyAfr();
                return;
            }
        }

        // FIX: the surface's frame rate cleared in PIP (see onPlayerHidden) is told again
        if (mIsVideoLoaded && getPlayer() != null && !isFrameRateHintSent() && isFrameRateTold()) {
            updateHintAndBackend();
        }

        if (!mIsVideoLoaded || getPlayer() == null || mStateController == null || mIsHeld || mIsPlayBlocked || !isVideoModeMissing()) {
            return;
        }

        Log.d(TAG, "Player shown in another mode than the video's: applying the AFR again");
        applyAfrAgain();
    }

    /**
     * FIX: the player went into PIP: Android doesn't switch the display for it (see isPlayerShown). A hold or pause for a switch kept the
     * PIP video still till its timeout (5 s), and the surface told the video's frame rate on: on Android 12+ a display that follows it
     * seamlessly did, under the Home screen. Let go, the switch called off and the frame rate cleared: applied again once it's shown full
     * screen (see onPlayerShown).
     */
    public void onPlayerHidden() {
        if (getPlayer() == null) {
            return;
        }

        Utils.removeCallbacks(mApplyAfr);
        // FIX (fork): nor once the video's frame rate is timed (see onFrameRateMeasured): it applied the AFR in PIP
        mIsFrameRateAwaited = false;
        mIsApplyMissed |= mIsApplyPending;
        mIsApplyPending = false;
        Utils.removeCallbacks(mCheckSystemSwitch);
        mSystemSwitchMode = null;
        cancelPendingSwitch();
        mRequestedMode = null;
        restorePlayback("player hidden");
        releasePlayback("player hidden");
        updateFrameRateHint(null);

        // FIX (fork): the daemon kept the display in the video's mode under the Home screen and the other apps. Started again once shown.
        if (mIsAfrDaemonStarted) {
            mIsApplyMissed |= mIsVideoLoaded;
            Utils.removeCallbacks(mApplyAfrStop);
            applyAfrStop();
        }

        // The apply that would have sent it is called off: into PIP right after the load
        sendAfrStopOwed();
    }

    /**
     * The AFR applied again for the video loaded, held for as at its load (see onVideoLoaded). A switch asked for before is asked for
     * again, with a wait of its own: it was taken for the one in progress, and its timeout, from when it was asked, could come before the
     * display switched, a switch failed then.
     */
    private void applyAfrAgain() {
        cancelPendingSwitch();
        mSystemSwitchMode = null; // not the load's
        mIsSwitchComing = true;
        mSwitchComingDetail = "applied again";
        savePlayback();
        maybeHoldPlayback();
        applyAfrDelayed();
    }

    /**
     * The player's window is shown full screen: Android switches the display for it (see UhdHelper#isWindowShown). Not with background
     * playback after Home, nor in PIP.
     */
    @VisibleForTesting
    boolean isPlayerShown() {
        Activity activity = getActivity();

        return activity != null && UhdHelper.isWindowShown(activity.getWindow());
    }

    /**
     * The app's AFR is on for the video, and the display isn't in its mode (see onPlayerShown)
     */
    @VisibleForTesting
    boolean isVideoModeMissing() {
        return isAppAfrActive() && mAutoFrameRateHelper.isModeSwitchNeeded(getPlayer().getVideoFormat())
                && (mNotMadeMode == null || !isNotMade(getTargetMode(getPlayer().getVideoFormat())));
    }

    /**
     * The display answered the mode with the one it's in still (see onOtherModeMade): asked for again once the video was let go (see
     * checkFrameRateAgain), it was held for it once more
     */
    private boolean isNotMade(@Nullable Mode mode) {
        return UhdHelper.isSameMode(mode, mNotMadeMode) && UhdHelper.isSameMode(getCurrentMode(), mOtherMode);
    }

    /**
     * FIX: a pause or hold of the previous video's (e.g. Next pressed during it) is let go before this one's restored play state (see
     * VideoStateController#restorePosition): the video stayed paused.
     */
    @Override
    public void onNewVideo(Video item) {
        dropPlaybackBlocks();
        mIsVideoLoaded = false;
        mRateSkipped = null;
        // Asked for the previous video (see onPlayerShown): this one's asked for at its load (see onVideoLoaded)
        Utils.removeCallbacks(mApplyAfr);
        mIsApplyPending = false;
        mIsApplyMissed = false;
        mIsFrameRateAwaited = false;
        mIsFrameRateCheckPending = false;
        mIsTrackCheckPending = false;
        Utils.removeCallbacks(mCheckSystemSwitch);
        mSystemSwitchMode = null;

        // FIX: the previous video's switch, still pending, is no longer waited for: its late report ended this video's hold, and the
        // overlay told it for this video. This video asks for its own (see applyAfr). FIX: whether or not one is known as asked for: a
        // restore that went no further (e.g. no window, see restoreAfr) forgot the one in progress, whose late report ended the hold.
        cancelPendingSwitch();
        mRequestedMode = null;
    }

    /**
     * Stops waiting for the switch in progress, without a callback (see AutoFrameRateHelper#cancelPendingSwitch)
     */
    @VisibleForTesting
    void cancelPendingSwitch() {
        mIsUnconfirmedPending = false; // not known if the display would have reported it
        mAutoFrameRateHelper.cancelPendingSwitch();
    }

    @Override
    public void onVideoLoaded(Video item) {
        // What was done for the previous video isn't for this one: told again once the AFR is applied (see applyAfrDelayed)
        AfrStatus.onModeSwitch(null);
        mSwitchedMode = null;
        mNotMadeMode = null;
        mFrameRateWaitEndMs = SystemClock.uptimeMillis() + FRAME_RATE_WAIT_MS;
        mIsFrameRateCheckPending = false;
        mIsTrackCheckPending = false;
        // Before the first frame: a switch the system makes for the surface's frame rate is made before the video plays
        Mode targetMode = updateHintAndBackend();

        // FIX: the AFR daemon's stop for the engine released (see onEngineReleased) isn't sent once a video is loaded: it switched the
        // display back, and the start (see applyAfr) to the video's mode again. FIX (fork): sent for one the AFR isn't applied for.
        if (getPlayerData().isAfrEnabled() && !skipAfr()) {
            Utils.removeCallbacks(mApplyAfrStop); // still owed, see mIsAfrStopOwed
        }

        // A block left over without a new video (e.g. the same one loaded again): the play state the load skipped for it, and the
        // controls with it, are restored as it's let go (see VideoStateController#blockPlay)
        boolean isBlocked = mIsHeld || mIsPlayBlocked;

        if (isBlocked && mStateController != null) {
            // FIX: the play state the hold or pause saved: the player's pause event for it (see VideoStateController#onPause) took its
            // place, and the video loaded again stayed paused
            mStateController.setPlayEnabled(getSavedPlay());
        }

        mIsVideoLoaded = true;
        // FIX: not with the player hidden (e.g. background playback after Home): Android doesn't switch the display for it, so each video
        // start was paused till the hold's timeout (5 s), and counted as a switch not reported, which cut the hold short after
        mIsSwitchComing = isPlayerShown() && isModeSwitchComing(targetMode);
        mSwitchComingDetail = mIsSwitchComing ? describeSwitchComing(targetMode) : null;

        if (mIsSwitchComing) {
            // Null for a video the AFR skips: back to the original mode (see isModeSwitchComing)
            setCountedMode(targetMode != null ? targetMode : mAutoFrameRateHelper.getOriginalMode());
        }

        // FIX: keep the player's play blocks until maybeHoldPlayback() / updatePlayBlock() below: if a new block is taken,
        // the pending play state isn't restored between blocks; if none is taken, updatePlayBlock() lets go and restores the
        // reload's pending play state (see VideoStateController#blockPlay).
        endPlaybackBlocks();

        savePlayback();
        maybeHoldPlayback();
        updatePlayBlock(); // neither taken again: let go

        // FIX: a switch the system makes for the surface's frame rate (seamless, e.g. HDMI QMS) is looked for till the AFR is applied:
        // the video was held half a second for one made at once, and it was told as no switch (see onModeCancel)
        Utils.removeCallbacks(mCheckSystemSwitch);
        mSystemSwitchMode = mIsSwitchComing && isFrameRateHintSent() && (mIsHeld || mIsPlayBlocked) ? targetMode : null;

        if (mSystemSwitchMode != null) {
            Utils.postDelayed(mCheckSystemSwitch, SYSTEM_SWITCH_CHECK_MS);
        }

        // Sometimes AFR is not working on activity startup. Trying to fix with delay.
        applyAfrDelayed();
        //applyAfr();
    }

    /**
     * The display is in the mode the system may switch to for the surface's frame rate (see mSystemSwitchMode): the AFR is applied
     * now, not once its delay is over (see applyAfrDelayed)
     */
    private void checkSystemSwitch() {
        if (mSystemSwitchMode == null || (!mIsHeld && !mIsPlayBlocked) || getPlayer() == null) {
            return;
        }

        if (UhdHelper.isSameMode(getCurrentMode(), mSystemSwitchMode)) {
            Log.d(TAG, "The system switched the display for the video: applying the AFR now");
            Utils.removeCallbacks(mApplyAfr);
            applyAfr();
        } else {
            Utils.postDelayed(mCheckSystemSwitch, SYSTEM_SWITCH_CHECK_MS);
        }
    }

    /**
     * The system switched the display to the video's mode for the surface's frame rate before the AFR was applied (see
     * mSystemSwitchMode)
     */
    private boolean isSystemSwitchMade() {
        return mSystemSwitchMode != null && mSwitchedMode == null && UhdHelper.isSameMode(getCurrentMode(), mSystemSwitchMode);
    }

    /**
     * Told and let go as a switch reported (see onModeEnd), Android's own being seamless: the user's pause from it, and "Automatic" a
     * moment for the TV
     */
    private void onSystemSwitchMade() {
        Mode mode = getCurrentMode();
        mSystemSwitchMode = null;
        AfrStatus.onModeSwitch("Switched to " + UhdHelper.toShortResolution(mode) + SEAMLESS);
        mRequestedMode = null;
        keepOrClearMode(mode);
        mSwitchedMode = mode;

        if (mIsPlayBlocked) {
            maybePausePlayback();
        }

        if (mIsHeld && getPlayerData().getAfrPauseMs() == PlayerData.AFR_PAUSE_AUTO) {
            postReleaseAfterMargin(VideoStarts.MODE_SWITCH_BY_SYSTEM);
            return;
        }

        releasePlayback(VideoStarts.MODE_SWITCH_BY_SYSTEM);
    }

    /**
     * "Automatic": the hold ends a moment after the switch, for the TV to show the new mode (see AUTO_PAUSE_MARGIN_MS)
     */
    private void postReleaseAfterMargin(String how) {
        Utils.removeCallbacks(mReleasePlayback);
        Utils.removeCallbacks(mReleasePlaybackAfterMargin);
        mMarginReleaseHow = how;
        Utils.postDelayed(mReleasePlaybackAfterMargin, AUTO_PAUSE_MARGIN_MS);
    }

    /**
     * The play state the hold or the pause saved (see holdPlayback, maybePausePlayback): the pause's, which saved the hold's if held
     */
    private boolean getSavedPlay() {
        return mIsPlayBlocked ? mIsPlay : mIsHeldPlay;
    }

    /**
     * FIX: played or paused by the user during a hold or pause for a switch: it's what plays once it's let go. A pause was played over.
     */
    @Override
    public void onPlayClicked() {
        onUserPlay(true);
    }

    @Override
    public void onPauseClicked() {
        onUserPlay(false);
    }

    private void onUserPlay(boolean play) {
        if (mIsHeld) {
            mIsHeldPlay = play;
        }

        if (mIsPlayBlocked) {
            mIsPlay = play;
        }
    }

    /**
     * FIX: the player closed during a pause or hold: its block of the play state (see VideoStateController#blockPlay) was left till the
     * next video
     */
    @Override
    public void onFinish() {
        Utils.removeCallbacks(mCheckSystemSwitch);
        mSystemSwitchMode = null;
        dropPlaybackBlocks();
    }

    /**
     * FIX: the video's track changed (e.g. Audio only turned off, or another quality picked) to one the display's mode doesn't show
     * evenly, and another mode does: the AFR is applied again. It was applied at the load only: Audio only turned off applied it with no
     * track yet, and the display stayed in its mode for the video. Not for one the mode shows evenly, e.g. 30 fps on 60 Hz: no switch
     * for it.
     */
    @Override
    public void onTrackChanged(FormatItem track) {
        if (track == null || track.getType() != FormatItem.TYPE_VIDEO || !mIsVideoLoaded || getPlayer() == null || mStateController == null) {
            return;
        }

        // Held or paused for a switch, or one going on: looked at once let go (see checkFrameRateAgain)
        if (mIsHeld || mIsPlayBlocked || mRequestedMode != null) {
            mIsTrackCheckPending = true;
            return;
        }

        if (!isPlayerShown() || getPlayerData() == null || !getPlayerData().isAfrEnabled()) {
            return;
        }

        // FIX (fork): a track the AFR skips kept the mode and the surface's frame rate of the one before
        if (applyIfSkipChanged()) {
            return;
        }

        // The surface's frame rate and the overlay's backend for the track: e.g. cleared with Audio only on (see skipAfr)
        if (!isFrameRateHintSent()) {
            updateHintAndBackend();
        }

        if (!isAppAfrActive()) {
            return;
        }

        FormatItem format = getPlayer().getVideoFormat();
        Mode targetMode = getTargetMode(format);

        if (targetMode == null || targetMode.equals(getCurrentMode()) || isPlayedEvenly(format) || isNotMade(targetMode)) {
            return;
        }

        Log.d(TAG, "Video track changed: applying the AFR again");
        applyAfrAgain();
    }

    /**
     * The AFR applied for a video it skips now for its rate (see mRateSkipped), the original mode restored, or doesn't skip any more
     *
     * @return true if applied
     */
    private boolean applyIfSkipChanged() {
        String rateSkipped = getFrameRateSkipped();

        if (rateSkipped == null && isRefreshRateSkipChecked()) {
            mAutoFrameRateHelper.setSkippedRefreshRates(getPlayerData().getAfrSkipRefreshRates());
            rateSkipped = getRefreshRateSkipped(mAutoFrameRateHelper.getTargetMode(getPlayer().getVideoFormat()));
        }

        if ((rateSkipped != null) == (mRateSkipped != null)) {
            return false;
        }

        Log.d(TAG, "Rate skipped: %s: applying the AFR again", rateSkipped);
        applyAfr();
        return true;
    }

    /**
     * See AutoFrameRateHelper#getTargetMode
     */
    @Nullable
    @VisibleForTesting
    Mode getTargetMode(@Nullable FormatItem format) {
        return mAutoFrameRateHelper.getTargetMode(format);
    }

    /**
     * See AutoFrameRateHelper#isPlayedEvenly
     */
    @VisibleForTesting
    boolean isPlayedEvenly(@Nullable FormatItem format) {
        return mAutoFrameRateHelper.isPlayedEvenly(format);
    }

    /**
     * The display's mode a start's switch is made from, with who set it: the app (its last switch in this run), or not, e.g.
     * "3840x2160@50.00, not the app's (it set 3840x2160@60.00 340 s before)". F1WH5PF5: seven reopenings of one video each switched
     * from 50 Hz with keep mode on, and nothing told whether the app's keep mode failed or the system took the mode back between them.
     * Null when the display's mode isn't known.
     */
    @Nullable
    private static String describeModeOwner(@Nullable String currentMode) {
        if (currentMode == null) {
            return null;
        }

        if (sLastAppMode == null) {
            return currentMode + ", none set by the app in this run";
        }

        long agoS = (SystemClock.elapsedRealtime() - sLastAppModeAtMs) / 1_000;

        return currentMode.equals(sLastAppMode) ? currentMode + ", the app's (" + agoS + " s before)"
                : currentMode + ", not the app's (it set " + sLastAppMode + " " + agoS + " s before)";
    }

    /**
     * As DeviceCapabilities#describeCurrentMode tells one, e.g. "3840x2160@60.00"
     */
    private static String describeMode(Mode mode) {
        return mode.getPhysicalWidth() + "x" + mode.getPhysicalHeight() + "@" + String.format(Locale.US, "%.2f", mode.getRefreshRate());
    }

    @Override
    public void onModeStart(Mode newMode, boolean seamless) {
        if (getContext() == null || getPlayerData() == null) {
            return;
        }

        AfrStatus.onModeSwitch("Switching to " + UhdHelper.toShortResolution(newMode) + (seamless ? SEAMLESS : NOT_SEAMLESS));
        mRequestedMode = newMode;
        setCountedMode(newMode);
        mIsRequestedSeamless = seamless;
        mIsUnconfirmedPending = false; // the switch before wasn't seen to end: not known if the display would have reported it

        // A switch Android says is seamless (e.g. HDMI QMS) is held or paused for as well: Android says so when the display could make
        // it seamless, and one that doesn't (e.g. a rate out of its QMS range) goes blank all the same. Not held for, the video played
        // on unseen and its first second was lost (MiTV-AFMU0, 60 to 47.952 Hz). A switch that is seamless is reported at once.

        // Ugoos already displays this message on each mode switch
        @SuppressLint("StringFormatMatches")
        String message = getContext().getString(
                R.string.auto_frame_rate_applying,
                newMode.getPhysicalWidth(),
                newMode.getPhysicalHeight(),
                newMode.getRefreshRate());
        Log.d(TAG, message);
        //MessageHelpers.showLongMessage(getActivity(), message);
        if (isPlayerShown() && !getPlayerData().isVideoOff()) {
            maybePausePlayback();
            if (isHoldPause()) {
                holdPlayback();
            }
        } else if (getPlayerData().isVideoOff()) {
            // FIX: Audio only: nothing to see, the sound isn't stopped for the display's switch (e.g. back to the original mode, see
            // applyAfr)
            restorePlayback("audio only");
            releasePlayback("audio only");
        } else {
            // FIX: Android doesn't switch the display for a player hidden (see onVideoLoaded): neither paused for nor counted. Held for once
            // it's shown again in another mode (see onPlayerShown).
            restorePlayback("player hidden");
            releasePlayback("player hidden");
        }
        VideoStarts.onModeSwitchRequested(UhdHelper.toResolution(newMode),
                describeModeOwner(DeviceCapabilities.describeCurrentMode(getContext())));
        sLastAppMode = describeMode(newMode);
        sLastAppModeAtMs = SystemClock.elapsedRealtime();
        getPlayerData().setAfrSwitchTimeMs(System.currentTimeMillis());
    }

    @Override
    public void onModeError(Mode newMode) {
        if (getContext() == null) {
            return;
        }

        // This error could appear even on success.
        String msg = getContext().getString(R.string.msg_mode_switch_error, newMode != null ? UhdHelper.toResolution(newMode) : null);
        Log.e(TAG, msg);
        // The display reported another mode (one of the same size and rate is the one asked for, see UhdHelper#isSameMode): not made.
        // Two of a mode skip it (see DisplaySyncHelper#FAILED_SWITCHES_TO_SKIP). FIX: none, the display has one mode (see
        // DisplaySyncHelper#syncDisplayMode): nothing failed, and it was told as "Failed: mode unknown" for each video.
        if (newMode != null) {
            AfrStatus.onModeSwitch("Failed: " + UhdHelper.toShortResolution(newMode));
        } else {
            Mode currentMode = getCurrentMode();
            AfrStatus.onModeSwitch("No switch: one mode" + (currentMode != null ? " (" + UhdHelper.toShortResolution(currentMode) + ")" : ""));
        }

        mRequestedMode = null;
        // FIX: a switch the display refused isn't one it didn't report: not counted as one (see countModeSwitch)
        mIsUnconfirmedPending = false;

        // FIX: a mode kept is the one the display is in now, not the one a switch before was made to (see keepOrClearMode)
        if (mModeSyncManager.isKeepingMode()) {
            keepOrClearMode(getCurrentMode());
        }

        // Seems that the device doesn't support direct mode switching.
        // Use tvQuickActions instead: paused for its switch (see TvQuickActions#sendStartAFR).
        // FIX: not for a switch the display didn't make: nothing switches, and one timed out (15 s) paused a video playing all along. A
        // pause for its start ends as it would.
        if (newMode == null) {
            maybePausePlayback();
        }

        releasePlayback("error");
    }

    /**
     * The display made the switch its own way (e.g. 25 Hz when asked for 50): over as it reported it, not waited for to the hold's timeout.
     * "Automatic" gives the TV its moment all the same. Counted as one it didn't report: a mode it never makes is held for shortly.
     */
    @Override
    public void onOtherModeMade(Mode requestedMode, Mode madeMode) {
        if (getContext() == null) {
            return;
        }

        Log.e(TAG, "The display made " + UhdHelper.toResolution(madeMode) + " for " + UhdHelper.toResolution(requestedMode));
        AfrStatus.onModeSwitch("Display made " + UhdHelper.toShortResolution(madeMode) + ", not "
                + UhdHelper.toShortResolution(requestedMode));
        mRequestedMode = null;
        mNotMadeMode = requestedMode;
        mOtherMode = madeMode;
        mIsUnconfirmedPending = false;

        // As onModeError
        if (mModeSyncManager.isKeepingMode()) {
            keepOrClearMode(getCurrentMode());
        }

        if (isPlayerShown()) {
            addUnconfirmedSwitch();
        }

        if (mIsHeld && getPlayerData() != null && getPlayerData().getAfrPauseMs() == PlayerData.AFR_PAUSE_AUTO) {
            postReleaseAfterMargin(VideoStarts.MODE_SWITCH_OTHER);
            return;
        }

        releasePlayback(VideoStarts.MODE_SWITCH_OTHER);
    }

    @Override
    public void onModeCancel(String reason) {
        // FIX: the system made the switch for the surface's frame rate before the AFR was applied (see checkSystemSwitch): told and let
        // go as a switch made. It was told as "No switch: ... matches".
        if (isSystemSwitchMade()) {
            onSystemSwitchMade();
            return;
        }

        mIsUnconfirmedPending = false;

        // FIX: the AFR applied again (e.g. the quality dialog closed) with the display still in the mode switched to for the video: no
        // switch needed then, but "No switch: ... matches" took the place of the switch made
        if (mSwitchedMode == null || !UhdHelper.isSameMode(mSwitchedMode, getCurrentMode())) {
            AfrStatus.onModeSwitch("No switch: " + reason);
        }

        mRequestedMode = null;

        // FIX: no switch made (e.g. the display already in the video's mode, or "Keep refresh rate" turned on during it): the mode kept
        // stayed the one of before, or none (see keepOrClearMode)
        if (isAppAfrActive()) {
            keepOrClearMode(getCurrentMode());
        }
        restorePlayback("no mode switch");
        releasePlayback("cancelled");
    }

    @Override
    public void onModeEnd(boolean reported) {
        // FIX: the hold that timed out during the switch is counted now (see countModeSwitch): made, but not reported
        if (!reported && mIsUnconfirmedPending && mRequestedMode != null) {
            mIsUnconfirmedPending = false;

            // Still held (e.g. for the video loaded again): counted as the hold ends below (see countModeSwitch), not twice
            if (!mIsHeld) {
                addUnconfirmedSwitch();
            }
        }

        if (mRequestedMode != null) {
            AfrStatus.onModeSwitch("Switched to " + UhdHelper.toShortResolution(mRequestedMode)
                    + (mIsRequestedSeamless ? SEAMLESS : NOT_SEAMLESS));
            keepOrClearMode(mRequestedMode);
            mSwitchedMode = mRequestedMode;
            mRequestedMode = null;

            // FIX: reported after the hold ended (see holdPlayback), the display reports all the same: it was counted as one that
            // doesn't, and once held for less (UNCONFIRMED_MODE_SWITCH_TIMEOUT_MS), its reports always came after, and it stayed so.
            // Found made once the wait timed out, it wasn't reported: still counted as not.
            if (reported && !mIsHeld) {
                countModeSwitch(VideoStarts.MODE_SWITCH_REPORTED);
            }
        }

        if (reported && mIsHeld && getPlayerData() != null && getPlayerData().getAfrPauseMs() == PlayerData.AFR_PAUSE_AUTO) {
            // "Automatic": the TV is given a moment to show the new mode
            postReleaseAfterMargin(VideoStarts.MODE_SWITCH_REPORTED);
            return;
        }

        releasePlayback(reported ? VideoStarts.MODE_SWITCH_REPORTED : VideoStarts.MODE_SWITCH_TIMED_OUT);
    }

    @Override
    public void onEngineReleased() {
        // FIX: the engine released during a pause or hold (e.g. the quality changed, or the decoder fell back after the switch): the
        // play state saved for the reload (see VideoStateController#onEngineReleased) was the paused player's, and the video stayed
        // paused once loaded again. It's the one the pause or hold saved.
        if (mStateController != null && (mIsPlayBlocked || mIsHeld)) {
            mStateController.setPlayEnabled(getSavedPlay());
        }

        // FIX: asked for after the player left (within half a second of a load): the display switched for a window going away, and
        // back after. The pause is dropped at the reload (see onVideoLoaded), the play state above restored.
        Utils.removeCallbacks(mApplyAfr);
        Utils.removeCallbacks(mPlaybackResumeHandler);
        Utils.removeCallbacks(mCheckSystemSwitch);
        mSystemSwitchMode = null;
        mIsApplyPending = false;
        mIsApplyMissed = false;
        mIsFrameRateAwaited = false;
        mIsFrameRateCheckPending = false;
        mIsTrackCheckPending = false;

        releasePlayback(HOLD_ENDED_ENGINE_RELEASED);
        mIsVideoLoaded = false; // loaded again with the engine

        // FIX: the player left (Back, Home) before the display switched: the switch is never made without its window, and its timeout
        // counted it as one the display refused, two of a mode skipping it till the app restarts (see
        // DisplaySyncHelper#FAILED_SWITCHES_TO_SKIP). The next video asks for its own.
        cancelPendingSwitch();
        mRequestedMode = null;
        // FIX: not for a card's preview (see BasePlayerController#isEmbedPlayer): the display isn't the player's, and each preview
        // stopped put off the original mode's save (see DisplaySyncHelper#saveOriginalState) and sent the AFR daemon a stop
        if (isEmbedPlayer()) {
            return;
        }

        // The display goes back by itself once the player is gone: not to be saved as the original meanwhile (see
        // DisplaySyncHelper#saveOriginalState)
        mAutoFrameRateHelper.onDisplayGoingBack();

        // FIX (fork): one started is stopped with the AFR turned off since too
        if (getPlayerData().isAfrEnabled() || mIsAfrDaemonStarted) {
            applyAfrStopDelayed();
        }
    }

    private void applyAfrStopDelayed() {
        mIsAfrStopOwed = true;
        Utils.postDelayed(mApplyAfrStop, 200);
    }

    /**
     * See mIsAfrStopOwed
     */
    private void sendAfrStopOwed() {
        if (mIsAfrStopOwed) {
            Utils.removeCallbacks(mApplyAfrStop);
            applyAfrStop();
        }
    }

    private void applyAfrStop() {
        mIsAfrStopOwed = false;
        mIsAfrDaemonStarted = false;
        // Send data to AFR daemon via tvQuickActions app
        TvQuickActions.sendStopAFR(getContext());
    }

    private void onFpsCorrectionClick() {
        mAutoFrameRateHelper.setFpsCorrectionEnabled(getPlayerData().isAfrFpsCorrectionEnabled());
    }

    private void onResolutionSwitchClick() {
        mAutoFrameRateHelper.setResolutionSwitchEnabled(getPlayerData().isAfrResSwitchEnabled(), getPlayerData().isAfrEnabled());
    }

    private void onDoubleRefreshRateClick() {
        mAutoFrameRateHelper.setDoubleRefreshRateEnabled(getPlayerData().isDoubleRefreshRateEnabled());
    }

    public void onSkip24RateClick() {
        mAutoFrameRateHelper.setSkip24RateEnabled(getPlayerData().isSkip24RateEnabled());
    }

    private void applyAfrWrapper() {
        if (getPlayerData().isAfrEnabled()) {
            AppDialogPresenter.instance(getContext()).showDialogMessage("Applying AFR...", this::applyAfr, 1_000);
        }
    }

    /**
     * Sometimes AFR is not working on activity startup. Trying to fix with delay.
     */
    private void applyAfrDelayed() {
        mIsApplyPending = true;
        Utils.postDelayed(mApplyAfr, AUTO_FRAME_RATE_DELAY_MS);
    }

    public void applyAfr() {
        if (getPlayer() == null) {
            return;
        }

        Utils.removeCallbacks(mCheckSystemSwitch); // applied now
        // FIX: the user's settings, changed meanwhile: the AFR panel of the player's button (see AutoFrameRateSettingsPresenter) applies
        // the AFR as it closes, and its frame rate correction, resolution switch, double refresh rate and Skip 24 fps waited for the player
        // to be shown again (see onViewResumed)
        syncSettings();
        updateAfrButton();

        // Applied once the video's frame rate is timed, if soon: the display isn't switched for 60 fps, then again for 59.94
        mIsFrameRateAwaited = isFrameRateAwaited();

        if (mIsFrameRateAwaited) {
            mIsApplyPending = true;
            Utils.postDelayed(mApplyAfr, Math.max(0, mFrameRateWaitEndMs - SystemClock.uptimeMillis()));
            return;
        }

        mIsApplyPending = false;
        mIsApplyMissed = false;
        updateHintAndBackend(); // the switch works its mode out again, with the display's mode as it is then
        updateResample();

        // FIX: a card's preview (see BasePlayerController#isEmbedPlayer) plays in the browse screen's window: switching it back to the
        // original mode let go of the mode kept after the player (see keepOrClearMode), and held the preview for the switch. The preview
        // leaves the display as it is, with the AFR off too: turned off since, it's the player's to end (see endAfr).
        if (isEmbedPlayer()) {
            return;
        }

        boolean isEnabled = getPlayerData().isAfrEnabled();
        boolean wasEnabled = mWasAfrEnabled;
        mWasAfrEnabled = isEnabled;

        if (!skipAfr() && isEnabled) {
            // FIX (fork): a video loaded in PIP: neither the display nor the AFR daemon is told, till it's shown full screen
            if (getPlayer().isInPIPMode()) {
                mIsApplyMissed = true;
                restorePlayback("player hidden");
                releasePlayback("player hidden");

                sendAfrStopOwed();
                return;
            }

            // The AFR turned on after the player started (see onInit): the display's mode before its first switch is the original
            if (mAutoFrameRateHelper.getOriginalMode() == null) {
                mAutoFrameRateHelper.saveOriginalState(getActivity());
            }

            FormatItem videoFormat = getPlayer().getVideoFormat();
            applyAfr(videoFormat, false);
            // Send data to AFR daemon via tvQuickActions app
            if (videoFormat != null) {
                Utils.removeCallbacks(mApplyAfrStop);
                TvQuickActions.sendStartAFR(getContext(), videoFormat);
                mIsAfrDaemonStarted = true;
                mIsAfrStopOwed = false;
            } else if (mIsAfrStopOwed) {
                Utils.removeCallbacks(mApplyAfrStop);
                applyAfrStopDelayed(); // its format may be a moment late
            }
        } else {
            // FIX (fork): the AFR turned off, or a video it skips: the daemon stayed in the mode of the video before
            if (mIsAfrDaemonStarted) {
                Utils.removeCallbacks(mApplyAfrStop);
                applyAfrStop();
            }

            // FIX: the video was stopped at load for a switch that isn't made now (e.g. the AFR turned off meanwhile): a restore that
            // switches stops it again (see onModeStart), one that doesn't left it stopped for good with a pause chosen by the user.
            // FIX: let go after the restore asked, not before: a switch back held for at load (see isModeSwitchComing) played on into it.
            if (!(isEnabled ? restoreAfr() : endAfr(wasEnabled))) {
                restorePlayback("no mode switch");
                releasePlayback("cancelled");
            }
        }
    }

    /**
     * With the AFR off: the original mode restored once as it's turned off, if the player's window asks for a mode. Then it asks for
     * none. FIX: each video with the AFR off had the original mode restored, though the display was the user's to set since (e.g. 50 Hz
     * chosen in the system went back to 60).
     *
     * @return true if the display is switched back (see onModeStart)
     */
    private boolean endAfr(boolean wasEnabled) {
        // Not switched back (e.g. in the original mode already), the window would ask for the mode till the next video: let go below
        if (wasEnabled && (mRequestedMode != null || UhdHelper.isModeAsked(getWindow())) && restoreAfr()) {
            return true;
        }

        mModeSyncManager.clearKeptMode();

        if (mRequestedMode == null && UhdHelper.isModeAsked(getWindow())) { // restored before
            mAutoFrameRateHelper.releaseMode(getActivity());
        }

        // Applied again (e.g. the quality dialog closed) while the display is still switching back: held on till it has
        return mRequestedMode != null;
    }

    @Nullable
    private Window getWindow() {
        Activity activity = getActivity();

        return activity != null ? activity.getWindow() : null;
    }

    /**
     * FIX: the AFR on again: the display's mode now is the original, before the video's is told or asked for. The one from before it was
     * turned off was restored. Not a mode kept, nor one the display is still going back from (see DisplaySyncHelper#saveOriginalState).
     */
    private void renewOriginalMode() {
        if (!mIsOriginalModeOld || isEmbedPlayer() || getActivity() == null) {
            return;
        }

        mIsOriginalModeOld = false;

        if (!mModeSyncManager.isKeepingMode() || mAutoFrameRateHelper.getOriginalMode() == null) {
            mAutoFrameRateHelper.saveOriginalState(getActivity());
        }
    }

    /**
     * FIX: the player's button shows the AFR as it is: it kept the state of the video's start when the AFR was turned on or off in the
     * player's menu, and its first click changed nothing
     */
    private void updateAfrButton() {
        if (!isEmbedPlayer()) {
            getPlayer().setButtonState(R.id.action_afr, getPlayerData().isAfrEnabled() ? PlayerUI.BUTTON_ON : PlayerUI.BUTTON_OFF);
        }
    }

    /**
     * The app's AFR, applied for the video loaded, waits for its frame rate timed (see isFrameRateTiming)
     */
    private boolean isFrameRateAwaited() {
        return mIsVideoLoaded && isAppAfrActive() && isFrameRateTiming();
    }

    /**
     * The video's frame rate is being timed (see FrameRateMeter), the display's mode depends on it (e.g. 59.94 or 60 Hz for 60 fps,
     * see AutoFrameRateHelper#getPlayFrameRate), and the video loaded less than FRAME_RATE_WAIT_MS ago
     */
    private boolean isFrameRateTiming() {
        if (SystemClock.uptimeMillis() >= mFrameRateWaitEndMs) {
            return false;
        }

        FormatItem format = getPlayer().getVideoFormat();

        return format != null && format.getMeasuredFrameRate() == 0 && mAutoFrameRateHelper.isModeOfMeasuredRate(format);
    }

    /**
     * FIX: YouTube tells 59.94 and 60 fps alike, and the fps correction took 60 for 59.94: a true 60 played at 59.94 Hz, and without it
     * a 59.94 at 60 Hz, a frame repeated or skipped every 16.7 s. The display's mode is the one of the rate timed from the video's frames
     * (see FrameRateMeter): the AFR waited for it (see isFrameRateAwaited), or, applied before it was known, applied again if it's
     * another mode.
     */
    @VisibleForTesting
    void onFrameRateMeasured() {
        if (!mIsVideoLoaded || getPlayer() == null || mStateController == null) {
            return;
        }

        if (mIsFrameRateAwaited) {
            Utils.removeCallbacks(mApplyAfr);
            applyAfr();
            return;
        }

        if (!isAppAfrActive()) {
            return;
        }

        // A switch in progress: to the mode instead (see AutoFrameRateHelper#apply), held for as it is
        if (mRequestedMode != null) {
            Mode targetMode = mAutoFrameRateHelper.getTargetMode(getPlayer().getVideoFormat());

            if (targetMode != null && !UhdHelper.isSameMode(targetMode, mRequestedMode)) {
                Log.d(TAG, "Video frame rate timed: switching to its mode instead");
                applyAfr();
            }

            return;
        }

        // Held or paused: for the AFR applied soon (see applyAfrDelayed), or a switch made. FIX: a switch made (e.g. in the margin of
        // "Automatic", or the pause chosen by the user): the rate timed was dropped, and the display stayed in the mode of the rate told
        // (e.g. 60 Hz for 59.94) for the whole video. Looked at again once let go.
        if (mIsHeld || mIsPlayBlocked) {
            mIsFrameRateCheckPending = true;
            return;
        }

        // Hidden: applied once shown (see onPlayerShown)
        if (!isPlayerShown() || !isVideoModeMissing()) {
            return;
        }

        Log.d(TAG, "Video frame rate timed: applying the AFR again");
        applyAfrAgain();
    }

    /**
     * The video's frame rate timed while held or paused (see onFrameRateMeasured), looked at once neither is
     */
    private void checkFrameRateAgain() {
        if (mIsFrameRateCheckPending && !mIsHeld && !mIsPlayBlocked) {
            mIsFrameRateCheckPending = false;
            Utils.post(mOnFrameRateMeasured);
        }

        // The video's track changed meanwhile (see onTrackChanged)
        if (mIsTrackCheckPending && !mIsHeld && !mIsPlayBlocked) {
            mIsTrackCheckPending = false;
            Utils.post(mCheckTrack);
        }
    }

    /**
     * The vsync is sampled again at a refresh rate switch (see VideoFrameReleaseTimeHelper) with the app's AFR on only: with it off,
     * as before
     */
    private void updateResample() {
        if (getPlayerData() != null) {
            VideoFrameReleaseTimeHelper.setResampleOnRefreshRateChange(getPlayerData().isAfrEnabled());
        }
    }

    /**
     * FIX: the display was asked for its modes about 15 times a video start, and its mode for the video worked out about 6 times, on
     * the main thread: here once for the hint, the overlay and the switch coming (see AutoFrameRateHelper#isSupported, #getTargetMode),
     * and once more by the switch, with the display as it is then (see DisplaySyncHelper#syncDisplayMode): a few reads of the display
     * each. Not with the AFR off: no call to the system, as before.
     *
     * @return the display's mode for the video (see AutoFrameRateHelper#getTargetMode), for the switch coming (see isModeSwitchComing):
     * null for none, and with the app's AFR off
     */
    @Nullable
    @VisibleForTesting
    Mode updateHintAndBackend() {
        AutoFrameRateHelper.instance(getContext());
        if (getPlayerData() != null && !getPlayerData().isAfrEnabled()) {
            mIsOriginalModeOld = true;
        } else if (getPlayerData() != null) {
            renewOriginalMode();
            mAutoFrameRateHelper.isSupported();
            // No call to the system: the rates the video's mode isn't of (see getRefreshRateSkipped)
            mAutoFrameRateHelper.setSkippedRefreshRates(getPlayerData().getAfrSkipRefreshRates());
        }

        // FIX: worked out once, for the hint and the switch coming: it was worked out again for each. FIX: and for the refresh rates
        // skipped (see getRefreshRateSkipped): it was worked out twice with one chosen.
        Mode targetMode = null;
        boolean isTargetModeFound = false;
        mRateSkipped = getFrameRateSkipped();

        if (mRateSkipped == null && isRefreshRateSkipChecked()) {
            targetMode = mAutoFrameRateHelper.getTargetMode(getPlayer().getVideoFormat());
            isTargetModeFound = true;
            mRateSkipped = getRefreshRateSkipped(targetMode);
        }

        if (!isAppAfrActive()) {
            targetMode = null;
        } else if (!isTargetModeFound) {
            targetMode = mAutoFrameRateHelper.getTargetMode(getPlayer().getVideoFormat());
        }

        // Not while the video's frame rate is timed: the system would switch the display for the rate told (e.g. to 59.94 Hz for 60 fps),
        // and the AFR again for the one timed (see isFrameRateAwaited)
        VideoFrameRateHint hint = targetMode != null && isFrameRateTiming() ? null : getFrameRateHint(targetMode);
        updateFrameRateHint(hint);
        reportBackend(hint);

        return targetMode;
    }

    /**
     * Tells the player what frame rate the video surface is to tell the display (see getFrameRateHint). Nothing at all while there's
     * nothing to tell and nothing was told: with the app's AFR off, the player runs as it did before Surface#setFrameRate was used.
     */
    private void updateFrameRateHint(@Nullable VideoFrameRateHint hint) {
        // FIX: not a card's preview (see BasePlayerController#isEmbedPlayer): it's told none (see skipAfr), and its clear stood for the
        // player's, whose surface, kept with its activity, told the frame rate of before on
        if (getPlayer() == null || Build.VERSION.SDK_INT < 31 || isEmbedPlayer()) {
            return;
        }

        if (hint == null && !mIsFrameRateHintSent) {
            return;
        }

        Log.d(TAG, "Video frame rate hint: %s", hint);
        getPlayer().setVideoFrameRateHint(hint);
        // A null hint clears what the surface was told: none to clear after
        mIsFrameRateHintSent = hint != null;
    }

    /**
     * What the video surface tells the display with Surface#setFrameRate. Only while the app's AFR switches the display
     * itself, with the window's mode (which Android honors whatever the user's "Match content frame rate" is), and only on Android 12+:
     * the surface tells the refresh rate the app chose, only for a seamless switch, so the system doesn't take the display from it (e.g.
     * to the video's 24 fps instead of the 48 Hz or the frame rate correction chosen) or make a second, heavy switch when the setting is
     * "Always". On Android 11 there's no "only if seamless": a frame rate told may switch the display a second time (e.g. the Shield's
     * own "Match content frame rate"), so nothing is told.<br/>
     * With the app's AFR off nothing is told either: the display does what it did before (whatever the system or the device does on its
     * own), and the playback is the same as before Surface#setFrameRate was used.
     *
     * @param targetMode the display's mode for the video, worked out (see AutoFrameRateHelper#getTargetMode): null for none
     * @return null for nothing
     */
    @Nullable
    private VideoFrameRateHint getFrameRateHint(@Nullable Mode targetMode) {
        return isFrameRateTold() ? toFrameRateHint(mAutoFrameRateHelper.getRefreshRate(targetMode)) : null;
    }

    /**
     * A video plays with its frames (see skipAfr). FIX: not in PIP (see onPlayerHidden): the PIP window's surface switched the display
     * seamlessly under the Home screen.
     */
    private boolean isFrameRateTold() {
        return Build.VERSION.SDK_INT >= 31 && isAppAfrActive() && !getPlayer().isInPIPMode();
    }

    /**
     * A frame rate hint other than none was given to the player (see updateFrameRateHint)
     */
    @VisibleForTesting
    boolean isFrameRateHintSent() {
        return mIsFrameRateHintSent;
    }

    @Nullable
    private static VideoFrameRateHint toFrameRateHint(float refreshRate) {
        return refreshRate > 0 ? VideoFrameRateHint.ofRate(refreshRate, VideoFrameRateHint.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS) : null;
    }

    /**
     * The app switches the display mode for the video itself (see applyAfr). With the AFR off, no more than a preference read.
     */
    @VisibleForTesting
    boolean isAppAfrActive() {
        return getPlayerData() != null && getPlayer() != null && getPlayerData().isAfrEnabled() && !skipAfr()
                && mAutoFrameRateHelper.isSupportedAsRead();
    }

    /**
     * For the debug overlay (see AfrStatus): the way the display is to follow the video's frame rate, and what it isn't the app's
     * own mode switching for. Its mode switches are told as they happen (see onModeStart). No call to the system.
     */
    private void reportBackend(@Nullable VideoFrameRateHint hint) {
        AfrStatus.onBackend(describeBackend(hint));

        if (!isAppAfrActive()) {
            AfrStatus.onModeSwitch(null);
        }
    }

    /**
     * The way the display is to follow the video's frame rate, e.g. "App: display mode switch". Null when no video plays.
     *
     * @param hint the one the surface tells (see getFrameRateHint)
     */
    @Nullable
    private String describeBackend(@Nullable VideoFrameRateHint hint) {
        if (getPlayerData() == null || getPlayer() == null || getPlayer().getVideo() == null) {
            return null;
        }

        if (getPlayerData().isVideoOff()) {
            return "None (video off)";
        }

        if (isAppAfrActive()) {
            return "App: display mode switch" + (hint != null ? AfrStatus.SURFACE_FRAME_RATE_BACKEND : "");
        }

        if (!getPlayerData().isAfrEnabled()) {
            return "None (app AFR off)";
        }

        // FIX: told which: a refresh rate skipped was told as the video's frame rate
        if (mRateSkipped != null) {
            return "None (skipped for " + mRateSkipped + ")";
        }

        return mAutoFrameRateHelper.isSupportedAsRead() ? "None (app AFR skipped for this video)" : "None (app AFR not supported here)";
    }

    /**
     * The app's other screens stay in the mode switched to after the player, if the user chose so (see ModeSyncManager#keepMode).
     * The original mode, or the option off, is the display's own again.
     */
    private void keepOrClearMode(Mode mode) {
        PlayerData playerData = getPlayerData();
        Mode originalMode = mAutoFrameRateHelper.getOriginalMode();

        if (mode != null && playerData != null && playerData.isAfrEnabled() && playerData.isAfrKeepModeEnabled()
                && originalMode != null && !UhdHelper.isSameMode(mode, originalMode)
                && ModeSyncManager.isKeptRate(mode.getRefreshRate(), playerData.getAfrKeepModeMinRate(),
                        playerData.getAfrSkipRefreshRates())) {
            mModeSyncManager.keepMode(mode);
        } else {
            mModeSyncManager.clearKeptMode();
        }
    }

    /**
     * The mode the display is in now
     */
    @Nullable
    @VisibleForTesting
    Mode getCurrentMode() {
        return mAutoFrameRateHelper.getCurrentMode();
    }

    /**
     * @return true if the display is switched back (see onModeStart)
     */
    private boolean restoreAfr() {
        String msg = "Restoring original frame rate...";
        Log.d(TAG, msg);
        mModeSyncManager.clearKeptMode();
        mRequestedMode = null;
        boolean switching = mAutoFrameRateHelper.restoreOriginalState(getActivity());

        return switching;
    }

    private void applyAfr(FormatItem videoFormat, boolean force) {
        if (videoFormat != null) {
            String msg = String.format("Applying afr... fps: %s, resolution: %sx%s, activity: %s",
                    videoFormat.getFrameRate(),
                    videoFormat.getWidth(),
                    videoFormat.getHeight(),
                    getContext().getClass().getSimpleName()
            );
            Log.d(TAG, msg);
        }

        // FIX: with no format too (e.g. the video track gone since the load): told as no switch (see AutoFrameRateHelper#apply), the hold
        // or pause let go. A hold for the switch coming waited out its timeout (5 s), counted as a switch not reported.
        mAutoFrameRateHelper.apply(getActivity(), videoFormat, force);
    }

    private void maybePausePlayback() {
        if (getPlayer() == null) {
            return;
        }

        int delayMs = PLAY_BLOCK_TIMEOUT_MS;

        if (getPlayerData().getAfrPauseMs() > 0) {
            if (!mIsPlayBlocked) { // not foreseen by savePlayback
                // FIX: held (see holdPlayback), the player was paused by the hold: the play state is the one it saved
                mIsPlay = mIsHeld ? mIsHeldPlay : mStateController.isPlayEnabled();
                mIsPlayBlocked = true;
                updatePlayBlock();
                VideoStarts.onAfrPauseStart(getPlayerData().getAfrPauseMs(), "not foreseen");
            }
            getPlayer().setPlayWhenReady(false);
            // FIX: from the switch's start: Amazon's overlay shown first took its 2 s from it (see UhdHelper#getSwitchStartDelayMs)
            delayMs = getPlayerData().getAfrPauseMs() + (int) getSwitchStartDelayMs();
        }

        // Posted again: a switch asked for again doesn't end the pause sooner
        Utils.postDelayed(mPlaybackResumeHandler, delayMs);
    }

    /**
     * Holds the playback from the start when the display mode will switch for the video (see holdPlayback)
     */
    private void maybeHoldPlayback() {
        if (isHoldPause() && mIsSwitchComing) {
            holdPlayback();
        }
    }

    /**
     * The playback is held for a switch till the display reports it (see holdPlayback): the AFR pause "Never", or "Automatic" with a
     * margin after the report. Not with a pause of the user's (see maybePausePlayback).
     */
    private boolean isHoldPause() {
        int pauseMs = getPlayerData().getAfrPauseMs();
        return pauseMs == 0 || pauseMs == PlayerData.AFR_PAUSE_AUTO;
    }

    /**
     * The display mode will switch for the video loaded: the AFR is applied for it shortly (see applyAfrDelayed)
     *
     * @param targetMode the display's mode for the video, worked out at its load (see updateHintAndBackend)
     */
    @VisibleForTesting
    /**
     * The switch coming for the video (see isModeSwitchComing): from the display's mode to the one it's asked for, or back to the
     * original mode for a video the AFR skips (e.g. a Short)
     */
    @Nullable
    private String describeSwitchComing(@Nullable Mode targetMode) {
        if (skipAfr()) {
            return "back to the original mode";
        }

        try {
            Mode current = mAutoFrameRateHelper.getCurrentMode();
            String from = UhdHelper.toResolution(current);
            String to = UhdHelper.toResolution(targetMode);

            return to == null ? null : (from != null ? from + " to " + to : "to " + to);
        } catch (RuntimeException e) {
            // Told without it
            return null;
        }
    }

    boolean isModeSwitchComing(@Nullable Mode targetMode) {
        // FIX: not with Audio only: nothing to see, the sound isn't stopped for the display's switch (see onModeStart)
        if (getPlayer() == null || !getPlayerData().isAfrEnabled() || isEmbedPlayer() || getPlayerData().isVideoOff()) {
            return false;
        }

        // FIX: a video the AFR skips (e.g. a Short) switches the display back to the original mode (see applyAfr)
        if (skipAfr()) {
            return mAutoFrameRateHelper.isRestoreNeeded();
        }

        // Null with the app's AFR off for the video too (e.g. the display's modes not known): no switch then, as before
        return mAutoFrameRateHelper.isModeSwitchNeeded(targetMode);
    }

    /**
     * FIX: a mode switch stalls the video for up to 2 seconds while the audio plays on, so the video falls behind. Without a
     * pause chosen by the user, the playback waits for the display to report the new mode instead.
     */
    private void holdPlayback() {
        if (getPlayer() == null) {
            return;
        }

        long nowMs = SystemClock.elapsedRealtime();

        if (!mIsHeld) {
            VideoStarts.onModeSwitchStart(); // a video starting waits for it
            mIsHeld = true;
            mHeldSinceMs = nowMs;
            // The pause below clears it. Paused for the user's pause too: the play state that one saved.
            mIsHeldPlay = mIsPlayBlocked ? mIsPlay : mStateController.isPlayEnabled();
            updatePlayBlock();
            getPlayer().setPlayWhenReady(false);
        }

        Utils.removeCallbacks(mReleasePlayback);
        Utils.removeCallbacks(mReleasePlaybackAfterMargin); // another switch: held till it's reported
        // The display may never report it: for a mode it didn't report the last switches to, no longer than the stall it holds for
        long timeoutMs = getUnconfirmedSwitches() >= UNCONFIRMED_SWITCHES ? UNCONFIRMED_MODE_SWITCH_TIMEOUT_MS : MODE_SWITCH_TIMEOUT_MS;

        // FIX: from the AFR applied, at a load that waits for the video's frame rate timed (see isFrameRateAwaited): on such a display
        // both took 2 s, and the hold could end first, the video played a moment, then was held again for the switch
        if (isFrameRateAwaited()) {
            timeoutMs += mFrameRateWaitEndMs - SystemClock.uptimeMillis();
        }

        // FIX: from the switch's start: Amazon's overlay shown first (see UhdHelper#getSwitchStartDelayMs) took its 2 s from the hold, all
        // of it after a display that didn't report, and the video played as the display switched
        long startDelayMs = getSwitchStartDelayMs();
        long totalTimeoutMs = timeoutMs + startDelayMs;
        // Held already (e.g. from the start, and the switch is asked for now): the timeout is the hold's, not begun again at each
        // call, with the time of a switch's stall left at least. FD9EZWET 5GGmGihSd6s: held at the start, asked again 2 s in, and a
        // switch the display never reported kept a start with its first frame decoded waiting 7.0 s.
        long minLeftMs = UNCONFIRMED_MODE_SWITCH_TIMEOUT_MS + startDelayMs;
        long leftMs = Math.max(minLeftMs, totalTimeoutMs - (nowMs - mHeldSinceMs));
        Utils.postDelayed(mReleasePlayback, Math.min(totalTimeoutMs, leftMs));
    }

    /**
     * @param how why it ends, e.g. VideoStarts#MODE_SWITCH_REPORTED
     */
    private void releasePlayback(String how) {
        Utils.removeCallbacks(mReleasePlayback);
        Utils.removeCallbacks(mReleasePlaybackAfterMargin);

        if (!mIsHeld) {
            // FIX: a switch nothing was held for (e.g. Audio only) ends here too: the track changed during it was never looked at
            checkFrameRateAgain();
            return;
        }

        mIsHeld = false;
        updatePlayBlock();
        VideoStarts.onModeSwitchEnd(how);
        countModeSwitch(how);

        // FIX: still paused for the user's pause (see maybePausePlayback): it plays at its end. FIX: nor with the engine let go: the
        // video played a moment as the player was left, and its start, given up during the hold, was recorded as played (S1TJNCED: two
        // autoplays left after 1.8 and 4.6 s of a switch). Loaded again, it plays by the state kept (see onEngineReleased).
        if (getPlayer() != null && !mIsPlayBlocked && !HOLD_ENDED_ENGINE_RELEASED.equals(how)) {
            getPlayer().setPlayWhenReady(mIsHeldPlay);
        }

        checkFrameRateAgain();
    }

    /**
     * FIX: the hold and the pause block the play state each (see holdPlayback, maybePausePlayback): one ended doesn't end the other's
     */
    private void updatePlayBlock() {
        if (mStateController == null) {
            return;
        }

        // FIX: the block taken before the other's let go: from the hold to the pause (see onVideoLoaded) none was left between, and the
        // play state restored then played the video a moment
        for (boolean block : new boolean[] {true, false}) {
            if (mIsHeld == block) {
                mStateController.blockPlay(PLAY_BLOCK_HOLD, block);
            }

            if (mIsPlayBlocked == block) {
                mStateController.blockPlay(PLAY_BLOCK_PAUSE, block);
            }
        }
    }

    /**
     * The previous video's pause or hold let go, with neither its play state restored nor the hold counted (see countModeSwitch)
     *
     * @return true if there was one
     */
    private boolean dropPlaybackBlocks() {
        boolean isDropped = endPlaybackBlocks();

        if (isDropped && mStateController != null) {
            mStateController.dropPlayBlock(PLAY_BLOCK_HOLD);
            mStateController.dropPlayBlock(PLAY_BLOCK_PAUSE);
        }

        return isDropped;
    }

    /**
     * As dropPlaybackBlocks, with the player's blocks of the play state kept (see VideoStateController#blockPlay): for them taken again
     * at once (see onVideoLoaded)
     *
     * @return true if there was one
     */
    private boolean endPlaybackBlocks() {
        Utils.removeCallbacks(mPlaybackResumeHandler);
        Utils.removeCallbacks(mReleasePlayback);
        Utils.removeCallbacks(mReleasePlaybackAfterMargin);

        if (!mIsHeld && !mIsPlayBlocked) {
            return false;
        }

        if (mIsHeld) {
            VideoStarts.onModeSwitchEnd("next video");
        }

        if (mIsPlayBlocked) {
            VideoStarts.onAfrPauseEnd("next video");
        }

        mIsHeld = false;
        mIsPlayBlocked = false;

        return true;
    }

    private void setCountedMode(@Nullable Mode mode) {
        if (mode != null) {
            mCountedMode = mode;
        }
    }

    /**
     * FIX: the switches are counted for the mode asked for, not for all of them together: XEP8D10X's TV never reported one from 50 to
     * 60 Hz (5 of 5) and always one from 60 to 50 Hz (6 of 6), each of which began the count again, and every start at 60 Hz was held
     * for the whole timeout with its first frame decoded.
     */
    private String getUnconfirmedKey() {
        return mCountedMode != null ? KEY_UNCONFIRMED + " " + UhdHelper.toShortResolution(mCountedMode) : KEY_UNCONFIRMED;
    }

    /**
     * The switches running to the mode asked for (see mCountedMode) that the display didn't report (see holdPlayback): kept over the
     * app's runs, as the display is the same
     */
    @VisibleForTesting
    int getUnconfirmedSwitches() {
        if (getContext() == null) {
            return 0;
        }

        SharedPreferences prefs = getPrefs();
        // FIX: of the display whose modes they're of: another TV (or AVR) reports its switches or not on its own, and two that one didn't
        // report cut the holds of the next short for good
        String modes = getModesSignature();

        if (modes != null && !modes.equals(prefs.getString(KEY_MODES, null))) {
            prefs.edit().clear().putString(KEY_MODES, modes).apply();
            return 0;
        }

        return prefs.getInt(getUnconfirmedKey(), 0);
    }

    private void countModeSwitch(String how) {
        if (getContext() == null) {
            return;
        }

        if (VideoStarts.MODE_SWITCH_REPORTED.equals(how)) {
            mIsUnconfirmedPending = false;
            getPrefs().edit().remove(getUnconfirmedKey()).apply();
        } else if (VideoStarts.MODE_SWITCH_TIMED_OUT.equals(how) && isPlayerShown()) {
            // FIX: not with the player hidden meanwhile (e.g. Home pressed during the hold): Android doesn't switch the display for it
            // (see onVideoLoaded), so it wasn't the display's to report, and two cut the holds after short. FIX: the switch still going
            // on (the hold's 5 s run out before its 15 s): counted once it ends unreported (see onModeEnd). A switch the display
            // refused (see onModeError) was counted as one it didn't report, and two of a broken mode cut the holds of the modes that
            // switch short.
            if (mRequestedMode != null) {
                mIsUnconfirmedPending = true;
            } else {
                addUnconfirmedSwitch();
            }
        }
    }

    /**
     * See AutoFrameRateHelper#getModesSignature
     */
    @Nullable
    @VisibleForTesting
    String getModesSignature() {
        return mAutoFrameRateHelper.getModesSignature();
    }

    private void addUnconfirmedSwitch() {
        if (getContext() != null) {
            getPrefs().edit().putInt(getUnconfirmedKey(), getUnconfirmedSwitches() + 1).apply();
        }
    }

    /**
     * See UhdHelper#getSwitchStartDelayMs
     */
    @VisibleForTesting
    long getSwitchStartDelayMs() {
        return mAutoFrameRateHelper.getSwitchStartDelayMs();
    }

    private SharedPreferences getPrefs() {
        return getContext().getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /**
     * With a pause chosen by the user, blocks the playback from the start when the display mode will switch for the video: not for each
     * video (a switch not needed held each start till the AFR was applied)
     */
    private void savePlayback() {
        mIsPlay = mStateController.isPlayEnabled();

        if (getPlayerData().getAfrPauseMs() > 0 && mIsSwitchComing) {
            mIsPlayBlocked = true;
            updatePlayBlock();
            // The start waits for it: a row of its own. Starts ready with their first frame up and a full buffer played seconds later,
            // and no row said why (6PYNS53T, 1P5GQ87Z, G58H8T4Y).
            VideoStarts.onAfrPauseStart(getPlayerData().getAfrPauseMs(), mSwitchComingDetail);
            // FIX: the play state was restored before (see VideoStateController#restorePosition): the video played till the AFR was
            // applied, up to half a second on, and that part, its sound with it, was lost to the switch, whatever the pause chosen
            getPlayer().setPlayWhenReady(false);
            // FIX: let go by the switch's start, or its cancel or error, once the AFR is applied: with none (e.g. the video's format
            // not known yet), the video stayed paused for good. A switch's start posts it again, for its own pause.
            Utils.postDelayed(mPlaybackResumeHandler, PLAY_BLOCK_TIMEOUT_MS);
        }
    }

    /**
     * FIX: undoes the block of savePlayback or maybePausePlayback, and nothing else: a call when the AFR was applied again (e.g. on the
     * quality dialog closed) played a video the user had paused since it started.
     *
     * @param how why the pause ends, for the start's row (see VideoStarts#onAfrPauseEnd)
     */
    private void restorePlayback(String how) {
        if (!mIsPlayBlocked) {
            return;
        }

        mIsPlayBlocked = false;
        // Before the play: a start that plays at once ends with it. Before the block's let go too: the last one restores the play state
        // (see VideoStateController#blockPlay).
        VideoStarts.onAfrPauseEnd(how);
        updatePlayBlock();

        // FIX: still held for the switch (see holdPlayback): it plays once it's reported
        if (getPlayer() != null && !mIsHeld) {
            getPlayer().setPlayWhenReady(mIsPlay);
        }

        checkFrameRateAgain();
    }

    // Avoid nested dialogs. They have problems with timings. So player controls may hide without user interaction.
    private void addUiOptions() {
        if (mHQDialogController == null) { // not initialized (see onInit)
            return;
        }

        AutoFrameRateHelper.instance(getContext());

        // FIX: as read, not read again at each resume: the modes are read again for each video with the AFR on (see
        // updateHintAndBackend)
        if (mAutoFrameRateHelper.isSupportedAsRead() && getContext() != null) {
            mHQDialogController.addCategory(OptionCategory.from(AUTO_FRAME_RATE_ID, OptionCategory.TYPE_STRING_LIST, getContext().getString(R.string.auto_frame_rate),
                    createMenuOptions()));
            mHQDialogController.addOnDialogHide(mApplyAfr); // Apply NEW Settings on dialog close
        } else {
            mHQDialogController.removeCategory(AUTO_FRAME_RATE_ID);
            mHQDialogController.removeOnDialogHide(mApplyAfr);
        }
    }

    /**
     * FIX: each list is made as it's opened. Made at each resume, it showed the AFR as it was then: still on after it was turned off with
     * the player's button. Two of them read the display's modes too (see createAutoFrameRateSkipRefreshRatesCategory,
     * createAutoFrameRateModesCategory), which each resume waited for.
     */
    @VisibleForTesting
    List<OptionItem> createMenuOptions() {
        List<OptionItem> options = new ArrayList<>();
        options.add(createMenuOption(R.string.auto_frame_rate, () -> {
            PlayerData playerData = PlayerData.instance(getContext());
            SettingsLog.record("Player's menu opened: AFR " + SettingsLog.toOnOff(playerData.isAfrEnabled()));
            return createAutoFrameRateCategory(getContext(), playerData, () -> {}, this::onResolutionSwitchClick,
                    this::onFpsCorrectionClick, this::onDoubleRefreshRateClick, this::onSkip24RateClick);
        }));
        options.add(createMenuOption(R.string.auto_frame_rate_pause,
                () -> createAutoFrameRatePauseCategory(getContext(), PlayerData.instance(getContext()))));
        options.add(createMenuOption(R.string.auto_frame_rate_keep_mode,
                () -> createAutoFrameRateKeepModeCategory(getContext(), PlayerData.instance(getContext()))));
        options.add(createMenuOption(R.string.auto_frame_rate_skip_frame_rates,
                () -> createAutoFrameRateSkipFrameRatesCategory(getContext(), PlayerData.instance(getContext()))));
        options.add(createMenuOption(R.string.auto_frame_rate_skip_refresh_rates,
                () -> createAutoFrameRateSkipRefreshRatesCategory(getContext(), PlayerData.instance(getContext()))));
        options.add(createMenuOption(R.string.auto_frame_rate_modes, () -> createAutoFrameRateModesCategory(getContext())));

        return options;
    }

    private OptionItem createMenuOption(int titleResId, Supplier<OptionCategory> list) {
        return UiOptionItem.from(getContext().getString(titleResId), optionItem -> {
            if (getContext() == null) {
                return;
            }

            OptionCategory category = list.get();
            AppDialogPresenter dialogPresenter = AppDialogPresenter.instance(getContext());
            dialogPresenter.appendCategory(category);
            dialogPresenter.showDialog(category.title);
        });
    }

    public static OptionCategory createAutoFrameRateCategory(Context context, PlayerData playerData) {
        return createAutoFrameRateCategory(context, playerData, () -> {}, () -> {}, () -> {}, () -> {}, () -> {});
    }

    private static OptionCategory createAutoFrameRateCategory(Context context, PlayerData playerData,
            Runnable onAfrCallback, Runnable onResolutionCallback, Runnable onFpsCorrectionCallback,
            Runnable onDoubleRefreshRateCallback, Runnable onSkip24RateCallback) {
        String afrEnable = context.getString(R.string.auto_frame_rate);
        String afrEnableDesc = context.getString(R.string.auto_frame_rate_desc);
        String fpsCorrection = context.getString(R.string.frame_rate_correction, "24->23.97, 30->29.97, 60->59.94");
        String resolutionSwitch = context.getString(R.string.resolution_switch);
        String doubleRefreshRate = context.getString(R.string.double_refresh_rate);
        String skip24Rate = context.getString(R.string.skip_24_rate);
        String skipShorts = context.getString(R.string.skip_shorts);
        List<OptionItem> options = new ArrayList<>();

        OptionItem afrEnableOption = UiOptionItem.from(afrEnable, afrEnableDesc, optionItem -> {
            playerData.setAfrEnabled(optionItem.isSelected());
            if (!optionItem.isSelected()) {
                ModeSyncManager.instance().clearKeptMode();
            }
            onAfrCallback.run();
        }, playerData.isAfrEnabled());
        OptionItem afrResSwitchOption = UiOptionItem.from(resolutionSwitch, optionItem -> {
            playerData.setAfrResSwitchEnabled(optionItem.isSelected());
            onResolutionCallback.run();
        }, playerData.isAfrResSwitchEnabled());
        OptionItem afrFpsCorrectionOption = UiOptionItem.from(fpsCorrection, optionItem -> {
            playerData.setAfrFpsCorrectionEnabled(optionItem.isSelected());
            onFpsCorrectionCallback.run();
        }, playerData.isAfrFpsCorrectionEnabled());
        OptionItem doubleRefreshRateOption = UiOptionItem.from(doubleRefreshRate, optionItem -> {
            playerData.setDoubleRefreshRateEnabled(optionItem.isSelected());
            onDoubleRefreshRateCallback.run();
        }, playerData.isDoubleRefreshRateEnabled());
        OptionItem skip24RateOption = UiOptionItem.from(skip24Rate, optionItem -> {
            playerData.setSkip24RateEnabled(optionItem.isSelected());
            onSkip24RateCallback.run();
        }, playerData.isSkip24RateEnabled());
        OptionItem skipShortsOption = UiOptionItem.from(skipShorts, optionItem -> {
            playerData.setSkipShortsEnabled(optionItem.isSelected());
        }, playerData.isSkipShortsEnabled());

        afrResSwitchOption.setRequired(afrEnableOption);
        afrFpsCorrectionOption.setRequired(afrEnableOption);
        doubleRefreshRateOption.setRequired(afrEnableOption);
        skip24RateOption.setRequired(afrEnableOption);
        skipShortsOption.setRequired(afrEnableOption);

        options.add(afrEnableOption);
        options.add(afrResSwitchOption);
        options.add(afrFpsCorrectionOption);
        options.add(doubleRefreshRateOption);
        options.add(skip24RateOption);
        options.add(skipShortsOption);

        return OptionCategory.toggleList(AUTO_FRAME_RATE_ID, afrEnable, options);
    }

    public static OptionCategory createAutoFrameRatePauseCategory(Context context, PlayerData playerData) {
        String title = context.getString(R.string.auto_frame_rate_pause);

        List<OptionItem> options = new ArrayList<>();

        for (int pauseMs : Helpers.range(0, 15_000, 250)) {
            @SuppressLint("StringFormatMatches")
            String optionTitle = pauseMs == 0 ? context.getString(R.string.option_never) : context.getString(R.string.auto_frame_rate_sec, pauseMs / 1_000f);
            options.add(UiOptionItem.from(optionTitle,
                    optionItem -> {
                        playerData.setAfrPauseMs(pauseMs);
                        warnIfAfrOff(context, playerData);
                    },
                    pauseMs == playerData.getAfrPauseMs()));

            if (pauseMs == 0) {
                // Under "Never": waits for the display to report the switch, then a moment for the TV (see AUTO_PAUSE_MARGIN_MS)
                options.add(UiOptionItem.from(context.getString(R.string.auto_frame_rate_pause_auto),
                        optionItem -> {
                            playerData.setAfrPauseMs(PlayerData.AFR_PAUSE_AUTO);
                            warnIfAfrOff(context, playerData);
                        },
                        playerData.getAfrPauseMs() == PlayerData.AFR_PAUSE_AUTO));
            }
        }

        return OptionCategory.from(AUTO_FRAME_RATE_VIDEO_PAUSE_ID, OptionCategory.TYPE_RADIO_LIST, title, options);
    }

    /**
     * FIX: a pause or a keep mode chosen turned the AFR on, even the one already chosen, with its switch still shown off: the AFR turned
     * off came back on. It's only told now, as the options under the switch do (see OptionItem#setRequired).
     */
    private static void warnIfAfrOff(Context context, PlayerData playerData) {
        if (!playerData.isAfrEnabled()) {
            MessageHelpers.showMessage(context, context.getString(R.string.require_checked, context.getString(R.string.auto_frame_rate)));
        }
    }

    /**
     * "Keep the refresh rate after leaving the player": off, or the lowest refresh rate kept (see PlayerData#getAfrKeepModeMinRate),
     * e.g. 50 Hz and above keeps the 50 Hz of a 25 fps video, and lets the display go back to its own after a 24 Hz one
     */
    public static OptionCategory createAutoFrameRateKeepModeCategory(Context context, PlayerData playerData) {
        String title = context.getString(R.string.auto_frame_rate_keep_mode);
        List<OptionItem> options = new ArrayList<>();
        // With the AFR off nothing is kept, and the one chosen is for when it's on, as the pause
        boolean isKeeping = playerData.isAfrKeepModeEnabled();

        options.add(UiOptionItem.from(context.getString(R.string.option_disabled), optionItem -> {
            playerData.setAfrKeepModeEnabled(false);
            ModeSyncManager.instance().clearKeptMode();
        }, !isKeeping));

        options.add(UiOptionItem.from(context.getString(R.string.auto_frame_rate_keep_mode_any),
                context.getString(R.string.auto_frame_rate_keep_mode_desc),
                optionItem -> setKeepMode(context, playerData, 0), isKeeping && playerData.getAfrKeepModeMinRate() <= 0));

        for (int minRate : KEEP_MODE_MIN_RATES) {
            options.add(UiOptionItem.from(context.getString(R.string.auto_frame_rate_keep_mode_min, minRate),
                    optionItem -> setKeepMode(context, playerData, minRate), isKeeping && playerData.getAfrKeepModeMinRate() == minRate));
        }

        return OptionCategory.from(AUTO_FRAME_RATE_KEEP_MODE_ID, OptionCategory.TYPE_RADIO_LIST, title, options);
    }

    /**
     * The keep mode on with the lowest rate kept. A mode kept below it is let go now.
     */
    private static void setKeepMode(Context context, PlayerData playerData, int minRate) {
        playerData.setAfrKeepModeMinRate(minRate);
        playerData.setAfrKeepModeEnabled(true);
        warnIfAfrOff(context, playerData);

        ModeSyncManager.instance().clearKeptModeIfNotKept(minRate, playerData.getAfrSkipRefreshRates());
    }

    /**
     * The video frame rates the AFR is skipped for (see PlayerData#getAfrSkipFrameRates): several may be chosen
     */
    public static OptionCategory createAutoFrameRateSkipFrameRatesCategory(Context context, PlayerData playerData) {
        String title = context.getString(R.string.auto_frame_rate_skip_frame_rates);
        List<OptionItem> options = new ArrayList<>();

        for (int rateMilli : SKIP_FRAME_RATES) {
            float rate = rateMilli / 1000f;
            // e.g. "24 / 23.976 fps": its NTSC twin is skipped too (see isListedFrameRate)
            String rateTitle = rateMilli % 6_000 == 0 && rateMilli >= 24_000
                    ? UhdHelper.formatRate(rate) + " / " + UhdHelper.formatRate(rate * 1000f / 1001f) + " fps"
                    : UhdHelper.formatRate(rate) + " fps";
            options.add(UiOptionItem.from(rateTitle,
                    optionItem -> playerData.setAfrSkipFrameRate(rateMilli, optionItem.isSelected()),
                    playerData.getAfrSkipFrameRates().contains(rateMilli)));
        }

        return OptionCategory.toggleList(AUTO_FRAME_RATE_SKIP_FRAME_RATES_ID, title, options);
    }

    /**
     * The display refresh rates the AFR doesn't switch to (see PlayerData#getAfrSkipRefreshRates): those of the display's modes, several
     * may be chosen. FIX: a mode kept after the player at a rate chosen is let go now: the app's screens stayed in it till a video
     * played.
     */
    public static OptionCategory createAutoFrameRateSkipRefreshRatesCategory(Context context, PlayerData playerData) {
        String title = context.getString(R.string.auto_frame_rate_skip_refresh_rates);
        List<Integer> rates = getModeRates(new UhdHelper(context).getSupportedModes());

        if (rates.isEmpty()) {
            return OptionCategory.from(AUTO_FRAME_RATE_SKIP_REFRESH_RATES_ID, OptionCategory.TYPE_LONG_TEXT, title,
                    UiOptionItem.from(context.getString(R.string.auto_frame_rate_skip_refresh_rates_none)));
        }

        List<OptionItem> options = new ArrayList<>();

        for (int rateMilli : rates) {
            options.add(UiOptionItem.from(UhdHelper.formatRate(rateMilli / 1000f) + " Hz",
                    optionItem -> {
                        playerData.setAfrSkipRefreshRate(rateMilli, optionItem.isSelected());
                        ModeSyncManager.instance().clearKeptModeIfNotKept(playerData.getAfrKeepModeMinRate(),
                                playerData.getAfrSkipRefreshRates());
                    },
                    isListedRefreshRate(rateMilli / 1000f, playerData.getAfrSkipRefreshRates())));
        }

        return OptionCategory.toggleList(AUTO_FRAME_RATE_SKIP_REFRESH_RATES_ID, title, options);
    }

    /**
     * The refresh rates of the modes, each once (see UhdHelper#isSameRate), lowest first, in thousandths of Hz (e.g. 47952)
     */
    @VisibleForTesting
    static List<Integer> getModeRates(@Nullable Mode[] modes) {
        List<Integer> result = new ArrayList<>();

        if (modes == null) {
            return result;
        }

        for (Mode mode : modes) {
            int rateMilli = Math.round(mode.getRefreshRate() * 1000);

            if (rateMilli > 0 && !isListedRefreshRate(rateMilli / 1000f, result)) {
                result.add(rateMilli);
            }
        }

        Collections.sort(result);

        return result;
    }

    public static OptionCategory createAutoFrameRateModesCategory(Context context) {
        String title = context.getString(R.string.auto_frame_rate_modes);

        UhdHelper uhdHelper = new UhdHelper(context);

        Mode[] supportedModes = uhdHelper.getSupportedModes();
        Arrays.sort(supportedModes);

        StringBuilder result = new StringBuilder();

        for (Mode mode : supportedModes) {
            result.append(String.format("%sx%s@%s\n", mode.getPhysicalWidth(), mode.getPhysicalHeight(), mode.getRefreshRate()));
        }

        return OptionCategory.from(AUTO_FRAME_RATE_MODES_ID, OptionCategory.TYPE_LONG_TEXT, title, UiOptionItem.from(result.toString()));
    }

    private boolean skipAfr() {
        if (getPlayerData() == null || getPlayer() == null || getPlayer().getVideo() == null) {
            return true;
        }

        // NOTE: Avoid detecting shorts by Video.isShorts. Because this is working only in certain places (e.g. Shorts section).
        // Audio only: no frames to match the display to, and no mode switch to hold the playback for (see maybeHoldPlayback)
        return isEmbedPlayer() || isNoLongerThan(SHORTS_DURATION_MIN_MS) || isSkipShortsPrefs()
                || getPlayerData().isVideoOff() || mRateSkipped != null;
    }

    /**
     * The user chose to skip the AFR for the video's frame rate: the display isn't switched for it, the original mode restored as for
     * a Short. No call to the system.
     *
     * @return the rate it's skipped for, e.g. "48 fps", null if not skipped
     */
    @Nullable
    private String getFrameRateSkipped() {
        PlayerData playerData = getPlayerData();

        if (playerData == null || getPlayer() == null || !playerData.isAfrEnabled() || isEmbedPlayer()) {
            return null;
        }

        FormatItem format = getPlayer().getVideoFormat();

        if (format == null) {
            return null;
        }

        // 59 fps as 59.94, skipped with 60 fps chosen (see AutoFrameRateHelper#toExactFrameRate)
        float frameRate = AutoFrameRateHelper.toExactFrameRate(format.getFrameRate());

        return isListedFrameRate(frameRate, playerData.getAfrSkipFrameRates()) ? UhdHelper.formatRate(frameRate) + " fps" : null;
    }

    /**
     * The user chose refresh rates to skip (see getRefreshRateSkipped), and the display's modes can be read
     */
    private boolean isRefreshRateSkipChecked() {
        PlayerData playerData = getPlayerData();

        return playerData != null && getPlayer() != null && playerData.isAfrEnabled() && !isEmbedPlayer()
                && getPlayer().getVideoFormat() != null && !playerData.getAfrSkipRefreshRates().isEmpty()
                && mAutoFrameRateHelper.isSupportedAsRead();
    }

    /**
     * The refresh rates the user chose to skip (e.g. a box that goes black at 48 Hz) aren't switched to: the next rate the display has
     * for the video is (see DisplaySyncHelper#setSkippedRefreshRates). The AFR is skipped, the original mode restored as for a Short,
     * only with none left: the video's mode, or the display's if none, is of a rate skipped.<br/>
     * FIX: it was skipped for the rate alone: with 47.952 Hz skipped, 23.976 fps played at the original 60 Hz, though the display had
     * 23.976 Hz.
     *
     * @param targetMode the video's mode, without the rates skipped (see AutoFrameRateHelper#getTargetMode)
     * @return the rate it's skipped for, e.g. "47.952 Hz", null if not skipped
     */
    @Nullable
    private String getRefreshRateSkipped(@Nullable Mode targetMode) {
        if (targetMode != null) {
            return null;
        }

        Mode unskippedMode = mAutoFrameRateHelper.getUnskippedTargetMode(getPlayer().getVideoFormat());
        float refreshRate = mAutoFrameRateHelper.getRefreshRate(unskippedMode);

        return isListedRefreshRate(refreshRate, getPlayerData().getAfrSkipRefreshRates())
                ? UhdHelper.formatRate(refreshRate) + " Hz" : null;
    }

    /**
     * The video's frame rate is one listed (in thousandths of fps), or its NTSC twin (e.g. 47.952 fps for 48): YouTube tells 24 fps
     * for 23.976
     */
    @VisibleForTesting
    static boolean isListedFrameRate(float frameRate, List<Integer> ratesMilli) {
        for (int rateMilli : ratesMilli) {
            float rate = rateMilli / 1000f;

            if (UhdHelper.isSameRate(frameRate, rate) || UhdHelper.isSameRate(frameRate, rate * 1000f / 1001f)) {
                return true;
            }
        }

        return false;
    }

    /**
     * The refresh rate is one listed (in thousandths of Hz), as the display's modes have them: 47.952 Hz and 48 Hz apart
     */
    @VisibleForTesting
    static boolean isListedRefreshRate(float refreshRate, List<Integer> ratesMilli) {
        return UhdHelper.isListedRate(refreshRate, ratesMilli);
    }

    private boolean isSkipShortsPrefs() {
        return getPlayerData().isSkipShortsEnabled() && (getPlayer().getVideo().isShorts || isNoLongerThan(SHORTS_DURATION_MAX_MS));
    }

    /**
     * FIX (fork): a duration not known (e.g. of a live stream) isn't a short one: the AFR was skipped
     */
    private boolean isNoLongerThan(long maxDurationMs) {
        long durationMs = getPlayer().getDurationMs();

        return durationMs > 0 && durationMs <= maxDurationMs;
    }
}
