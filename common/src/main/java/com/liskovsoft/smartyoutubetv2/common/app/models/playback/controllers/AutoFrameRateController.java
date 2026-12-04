package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.display.DisplayManager;
import android.os.Build;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.video.VideoFrameRateHint;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.BasePlayerController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.AutoFrameRateHelper;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.AfrStatus;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.VideoStarts;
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
import java.util.List;

public class AutoFrameRateController extends BasePlayerController implements AutoFrameRateListener {
    private static final String TAG = AutoFrameRateController.class.getSimpleName();
    private static final long AUTO_FRAME_RATE_DELAY_MS = 500;
    private static final int AUTO_FRAME_RATE_ID = 21;
    private static final int AUTO_FRAME_RATE_VIDEO_PAUSE_ID = 22;
    private static final int AUTO_FRAME_RATE_MODES_ID = 23;
    private static final long SHORTS_DURATION_MIN_MS = 30 * 1_000;
    private static final long SHORTS_DURATION_MAX_MS = 61 * 1_000;
    /** The longest wait for the display to report a mode switch */
    private static final long MODE_SWITCH_TIMEOUT_MS = 5_000;
    /**
     * The wait on a display that didn't report UNCONFIRMED_SWITCHES switches running: as long as the stall the hold is for (see
     * holdPlayback), not the whole timeout each time (DBRPJG76: 12 starts held 5.5 s, none reported)
     */
    private static final long UNCONFIRMED_MODE_SWITCH_TIMEOUT_MS = 2_000;
    @VisibleForTesting
    static final int UNCONFIRMED_SWITCHES = 2;
    private static final String PREFS = "afr_mode_switches";
    private static final String KEY_UNCONFIRMED = "unconfirmed";
    private final AutoFrameRateHelper mAutoFrameRateHelper;
    private final ModeSyncManager mModeSyncManager;
    private final Runnable mApplyAfr = this::applyAfr;
    private final Runnable mApplyAfrStop = this::applyAfrStop;
    private boolean mIsPlay;
    /**
     * The playback was blocked for the pause chosen by the user (see savePlayback, maybePausePlayback): restorePlayback undoes it
     */
    private boolean mIsPlayBlocked;
    private boolean mIsHeld;
    /**
     * The mode the app last asked the display for, till it's reported (see onModeEnd), for the debug overlay (see AfrStatus)
     */
    @Nullable
    private Mode mRequestedMode;
    private boolean mIsHeldPlay;
    private final Runnable mReleasePlayback = () -> releasePlayback(VideoStarts.MODE_SWITCH_TIMED_OUT);
    private VideoStateController mStateController;
    private HQDialogController mHQDialogController;
    private final Runnable mPlaybackResumeHandler = () -> {
        if (getPlayer() != null) {
            restorePlayback();
        }
    };

    public AutoFrameRateController() {
        mAutoFrameRateHelper = AutoFrameRateHelper.instance(null);
        mAutoFrameRateHelper.setListener(this);
        mModeSyncManager = ModeSyncManager.instance();
        mModeSyncManager.setAfrHelper(mAutoFrameRateHelper);
    }

    @Override
    public void onInit() {
        mAutoFrameRateHelper.saveOriginalState(getActivity());
        mStateController = getController(VideoStateController.class);
        mHQDialogController = getController(HQDialogController.class);
    }

    @Override
    public void onViewResumed() {
        mAutoFrameRateHelper.setFpsCorrectionEnabled(getPlayerData().isAfrFpsCorrectionEnabled());
        mAutoFrameRateHelper.setResolutionSwitchEnabled(getPlayerData().isAfrResSwitchEnabled(), false);
        mAutoFrameRateHelper.setDoubleRefreshRateEnabled(getPlayerData().isDoubleRefreshRateEnabled());
        mAutoFrameRateHelper.setSkip24RateEnabled(getPlayerData().isSkip24RateEnabled());

        addUiOptions();
    }

    @Override
    public void onVideoLoaded(Video item) {
        reportBackend();
        // Before the first frame: a switch the system makes for the surface's frame rate is made before the video plays
        updateFrameRateHint();
        savePlayback();
        maybeHoldPlayback();

        // Sometimes AFR is not working on activity startup. Trying to fix with delay.
        applyAfrDelayed();
        //applyAfr();
    }

    @Override
    public void onModeStart(Mode newMode, boolean seamless) {
        if (getContext() == null || getPlayerData() == null) {
            return;
        }

        AfrStatus.onModeSwitch("Switching to " + UhdHelper.toResolution(newMode) + (seamless ? " (seamless)" : " (screen goes blank)"));
        mRequestedMode = newMode;

        if (seamless) {
            // E.g. HDMI QMS: the picture doesn't stop, so the video isn't held or paused for it, and the end of a pause the user chose
            // undoes the block of savePlayback at once. A hold already running (a switch asked for before) ends as it would.
            Log.d(TAG, "Seamless mode switch to %s", UhdHelper.toResolution(newMode));
            restorePlayback();
            return;
        }

        // Ugoos already displays this message on each mode switch
        @SuppressLint("StringFormatMatches")
        String message = getContext().getString(
                R.string.auto_frame_rate_applying,
                newMode.getPhysicalWidth(),
                newMode.getPhysicalHeight(),
                newMode.getRefreshRate());
        Log.d(TAG, message);
        //MessageHelpers.showLongMessage(getActivity(), message);
        maybePausePlayback();
        if (getPlayerData().getAfrPauseMs() == 0) {
            holdPlayback();
        }
        VideoStarts.onModeSwitchRequested(UhdHelper.toResolution(newMode));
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
        AfrStatus.onModeSwitch("Switch to " + UhdHelper.toResolution(newMode != null ? newMode : mRequestedMode) + " not reported (may still have worked)");
        mRequestedMode = null;

        // Seems that the device doesn't support direct mode switching.
        // Use tvQuickActions instead.
        maybePausePlayback();
        releasePlayback("error");
    }

    @Override
    public void onModeCancel() {
        AfrStatus.onModeSwitch("No switch (current mode kept)");
        mRequestedMode = null;
        restorePlayback();
        releasePlayback("cancelled");
    }

    @Override
    public void onModeEnd() {
        if (mRequestedMode != null) {
            AfrStatus.onModeSwitch("Switched to " + UhdHelper.toResolution(mRequestedMode));
            mRequestedMode = null;
        }

        releasePlayback(VideoStarts.MODE_SWITCH_REPORTED);
    }

    @Override
    public void onEngineReleased() {
        releasePlayback("engine released");

        if (getPlayerData().isAfrEnabled()) {
            applyAfrStopDelayed();
        }
    }

    private void applyAfrStopDelayed() {
        Utils.postDelayed(mApplyAfrStop, 200);
    }

    private void applyAfrStop() {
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
        Utils.postDelayed(mApplyAfr, AUTO_FRAME_RATE_DELAY_MS);
    }

    public void applyAfr() {
        if (getPlayer() == null) {
            return;
        }

        reportBackend();
        updateFrameRateHint();

        if (!skipAfr() && getPlayerData().isAfrEnabled()) {
            FormatItem videoFormat = getPlayer().getVideoFormat();
            applyAfr(videoFormat, false);
            // Send data to AFR daemon via tvQuickActions app
            TvQuickActions.sendStartAFR(getContext(), videoFormat);
        } else {
            restoreAfr();
        }
    }

    /**
     * Tells the player what frame rate the video surface is to tell the display (see getFrameRateHint)
     */
    private void updateFrameRateHint() {
        if (getPlayer() == null || Build.VERSION.SDK_INT < 30) {
            return;
        }

        VideoFrameRateHint hint = getFrameRateHint();
        Log.d(TAG, "Video frame rate hint: %s", hint);
        getPlayer().setVideoFrameRateHint(hint);
    }

    /**
     * What the video surface tells the display with Surface#setFrameRate, which Android 11 brought:<br/>
     * - With the app's AFR on, the app switches the display itself (with the window's mode, which Android honors whatever the user's
     * "Match content frame rate" is). On Android 12+ the surface tells the refresh rate the app chose, and only for a seamless switch:
     * the system doesn't take the display from it (e.g. to the video's 24 fps instead of the 48 Hz or the frame rate correction
     * chosen), and doesn't make a second, heavy switch when the setting is "Always". On Android 11, a frame rate told to the system
     * may switch the display whatever it is (e.g. the Shield's own "Match content frame rate"), a second time: nothing is told.<br/>
     * - Otherwise the system matches the display to the video's frame rate as the user set it: seamlessly (e.g. HDMI QMS) with
     * "Seamless", also with a blank screen with "Always", not at all with "Never". As Android advises, not with a blank screen for a
     * short video (Shorts). On Android 11 the user's setting is the device's own (e.g. the Shield's), and any switch may be a heavy one:
     * nothing is told for a short video.
     *
     * @return null for nothing
     */
    @Nullable
    @VisibleForTesting
    VideoFrameRateHint getFrameRateHint() {
        if (getPlayerData() == null || getPlayer() == null || getPlayer().getVideo() == null || getPlayerData().isVideoOff()) {
            return null;
        }

        if (isAppAfrActive()) {
            if (Build.VERSION.SDK_INT < 31) {
                return null;
            }

            float refreshRate = mAutoFrameRateHelper.getTargetRefreshRate(getPlayer().getVideoFormat());

            return refreshRate > 0 ? VideoFrameRateHint.ofRate(refreshRate, VideoFrameRateHint.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS) : null;
        }

        boolean isShort = isShortVideo();

        if (Build.VERSION.SDK_INT < 31) {
            return isShort ? null : VideoFrameRateHint.ofVideo(VideoFrameRateHint.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS);
        }

        return VideoFrameRateHint.ofVideo(!isShort && getMatchContentFrameRatePreference() == DisplayManager.MATCH_CONTENT_FRAMERATE_ALWAYS
                ? VideoFrameRateHint.CHANGE_FRAME_RATE_ALWAYS : VideoFrameRateHint.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS);
    }

    /**
     * The app switches the display mode for the video itself (see applyAfr)
     */
    private boolean isAppAfrActive() {
        return getPlayerData() != null && getPlayerData().isAfrEnabled() && !skipAfr() && mAutoFrameRateHelper.isSupported();
    }

    /**
     * For the debug overlay (see AfrStatus): the way the display is to follow the video's frame rate, and what it isn't the app's
     * own mode switching for. Its mode switches are told as they happen (see onModeStart).
     */
    private void reportBackend() {
        AfrStatus.onBackend(describeBackend());

        if (!isAppAfrActive()) {
            AfrStatus.onModeSwitch(null);
        }
    }

    /**
     * The way the display is to follow the video's frame rate (see getFrameRateHint), e.g. "App: display mode switch". Null when no
     * video plays.
     */
    @Nullable
    @VisibleForTesting
    String describeBackend() {
        if (getPlayerData() == null || getPlayer() == null || getPlayer().getVideo() == null) {
            return null;
        }

        if (getPlayerData().isVideoOff()) {
            return "None (video off)";
        }

        String backend;

        if (isAppAfrActive()) {
            backend = Build.VERSION.SDK_INT >= 31 && getFrameRateHint() != null
                    ? "App: display mode switch + Surface.setFrameRate (only if seamless)" : "App: display mode switch";
        } else {
            VideoFrameRateHint hint = Build.VERSION.SDK_INT >= 30 ? getFrameRateHint() : null;

            if (hint != null) {
                backend = "System: Surface.setFrameRate";

                if (Build.VERSION.SDK_INT >= 31) {
                    backend += hint.changeFrameRateStrategy == VideoFrameRateHint.CHANGE_FRAME_RATE_ALWAYS ? " (always)" : " (only if seamless)";
                }
            } else {
                backend = Build.VERSION.SDK_INT < 30 ? "None (Android 10 or older)" : "None (short video)";
            }

            if (getPlayerData().isAfrEnabled()) {
                backend += mAutoFrameRateHelper.isSupported() ? "; app AFR skipped for this video" : "; app AFR not supported here";
            }
        }

        if (Build.VERSION.SDK_INT >= 31) {
            backend += "; system setting: " + AfrStatus.describeMatchContentPreference(getMatchContentFrameRatePreference());
        }

        return backend;
    }

    /**
     * A Short, or a video too short for the screen to go blank for (see SHORTS_DURATION_MAX_MS). Not when its length isn't known (e.g.
     * a live stream).
     */
    private boolean isShortVideo() {
        long durationMs = getPlayer().getDurationMs();

        return getPlayer().getVideo().isShorts || (durationMs > 0 && durationMs <= SHORTS_DURATION_MAX_MS);
    }

    /**
     * The user's "Match content frame rate" (Android 12+), DisplayManager#MATCH_CONTENT_FRAMERATE_UNKNOWN if not known
     */
    @TargetApi(31)
    private int getMatchContentFrameRatePreference() {
        DisplayManager displayManager = getContext() != null ? (DisplayManager) getContext().getSystemService(Context.DISPLAY_SERVICE) : null;

        try {
            return displayManager != null ? displayManager.getMatchContentFrameRateUserPreference()
                    : DisplayManager.MATCH_CONTENT_FRAMERATE_UNKNOWN;
        } catch (RuntimeException e) {
            Log.e(TAG, "Can't get the match content frame rate preference: %s", e.getMessage());
            return DisplayManager.MATCH_CONTENT_FRAMERATE_UNKNOWN;
        }
    }

    private void restoreAfr() {
        String msg = "Restoring original frame rate...";
        Log.d(TAG, msg);
        mRequestedMode = null;
        mAutoFrameRateHelper.restoreOriginalState(getActivity());
        mModeSyncManager.save(null);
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

            mAutoFrameRateHelper.apply(getActivity(), videoFormat, force);
        }
    }

    private void maybePausePlayback() {
        if (getPlayer() == null) {
            return;
        }

        int delayMs = 5_000;

        if (getPlayerData().getAfrPauseMs() > 0) {
            if (!mIsPlayBlocked) { // not foreseen by savePlayback
                mIsPlay = mStateController.isPlayEnabled();
                mStateController.blockPlay(true);
                mIsPlayBlocked = true;
            }
            getPlayer().setPlayWhenReady(false);
            delayMs = getPlayerData().getAfrPauseMs();
        }

        Utils.removeCallbacks(mPlaybackResumeHandler); // a switch asked for again doesn't end the pause sooner
        Utils.postDelayed(mPlaybackResumeHandler, delayMs);
    }

    /**
     * Holds the playback from the start when the display mode will switch for the video, with the screen going blank (see holdPlayback)
     */
    private void maybeHoldPlayback() {
        if (getPlayer() != null && getPlayerData().getAfrPauseMs() == 0 && !skipAfr() && getPlayerData().isAfrEnabled()
                && mAutoFrameRateHelper.isHeavyModeSwitchNeeded(getPlayer().getVideoFormat())) {
            holdPlayback();
        }
    }

    /**
     * FIX: a mode switch stalls the video for up to 2 seconds while the audio plays on, so the video falls behind. Without a
     * pause chosen by the user, the playback waits for the display to report the new mode instead.
     */
    private void holdPlayback() {
        if (getPlayer() == null) {
            return;
        }

        if (!mIsHeld) {
            VideoStarts.onModeSwitchStart(); // a video starting waits for it
            mIsHeld = true;
            mIsHeldPlay = mStateController.isPlayEnabled(); // the pause below clears it
            mStateController.blockPlay(true);
            getPlayer().setPlayWhenReady(false);
        }

        Utils.removeCallbacks(mReleasePlayback);
        // The display may never report it: on one that didn't for the last switches, no longer than the stall it holds for
        Utils.postDelayed(mReleasePlayback, getUnconfirmedSwitches() >= UNCONFIRMED_SWITCHES ? UNCONFIRMED_MODE_SWITCH_TIMEOUT_MS
                : MODE_SWITCH_TIMEOUT_MS);
    }

    /**
     * @param how why it ends, e.g. VideoStarts#MODE_SWITCH_REPORTED
     */
    private void releasePlayback(String how) {
        Utils.removeCallbacks(mReleasePlayback);

        if (!mIsHeld) {
            return;
        }

        mIsHeld = false;
        mStateController.blockPlay(false);
        VideoStarts.onModeSwitchEnd(how);
        countModeSwitch(how);

        if (getPlayer() != null) {
            getPlayer().setPlayWhenReady(mIsHeldPlay);
        }
    }

    /**
     * The switches running the display didn't report (see holdPlayback): kept over the app's runs, as the display is the same
     */
    private int getUnconfirmedSwitches() {
        return getContext() != null ? getPrefs().getInt(KEY_UNCONFIRMED, 0) : 0;
    }

    private void countModeSwitch(String how) {
        if (getContext() == null) {
            return;
        }

        if (VideoStarts.MODE_SWITCH_REPORTED.equals(how)) {
            getPrefs().edit().putInt(KEY_UNCONFIRMED, 0).apply();
        } else if (VideoStarts.MODE_SWITCH_TIMED_OUT.equals(how)) {
            getPrefs().edit().putInt(KEY_UNCONFIRMED, getUnconfirmedSwitches() + 1).apply();
        }
    }

    private SharedPreferences getPrefs() {
        return getContext().getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /**
     * With a pause chosen by the user, blocks the playback from the start when the display mode will switch for the video with the
     * screen going blank: not for each video (a switch not needed or seamless held each start till the AFR was applied)
     */
    private void savePlayback() {
        if (mIsPlayBlocked) { // the previous video's, not undone: its play state isn't this one's
            Utils.removeCallbacks(mPlaybackResumeHandler);
            mStateController.blockPlay(false);
            mIsPlayBlocked = false;
        }

        mIsPlay = mStateController.isPlayEnabled();

        if (getPlayer() != null && !skipAfr() && getPlayerData().isAfrEnabled() && getPlayerData().getAfrPauseMs() > 0
                && mAutoFrameRateHelper.isHeavyModeSwitchNeeded(getPlayer().getVideoFormat())) {
            mStateController.blockPlay(true);
            mIsPlayBlocked = true;
        }
    }

    /**
     * FIX: undoes the block of savePlayback or maybePausePlayback, and nothing else: a call when the AFR was applied again (e.g. on the
     * quality dialog closed) played a video the user had paused since it started.
     */
    private void restorePlayback() {
        if (!mIsPlayBlocked) {
            return;
        }

        mIsPlayBlocked = false;
        mStateController.blockPlay(false);

        if (getPlayer() != null) {
            getPlayer().setPlayWhenReady(mIsPlay);
        }
    }

    // Avoid nested dialogs. They have problems with timings. So player controls may hide without user interaction.
    private void addUiOptions() {
        if (mAutoFrameRateHelper.isSupported() && getContext() != null) {
            OptionCategory afrCategory = createAutoFrameRateCategory(
                    getContext(), PlayerData.instance(getContext()),
                    () -> {}, this::onResolutionSwitchClick, this::onFpsCorrectionClick, this::onDoubleRefreshRateClick, this::onSkip24RateClick);

            OptionCategory afrPauseCategory = createAutoFrameRatePauseCategory(
                    getContext(), PlayerData.instance(getContext()));

            OptionCategory modesCategory = createAutoFrameRateModesCategory(getContext());

            // Create nested dialogs

            List<OptionItem> options = new ArrayList<>();
            options.add(UiOptionItem.from(afrCategory.title, optionItem -> {
                AppDialogPresenter dialogPresenter = AppDialogPresenter.instance(getContext());
                dialogPresenter.appendCategory(afrCategory);
                dialogPresenter.showDialog(afrCategory.title);
            }));
            options.add(UiOptionItem.from(afrPauseCategory.title, optionItem -> {
                AppDialogPresenter dialogPresenter = AppDialogPresenter.instance(getContext());
                dialogPresenter.appendCategory(afrPauseCategory);
                dialogPresenter.showDialog(afrPauseCategory.title);
            }));
            options.add(UiOptionItem.from(modesCategory.title, optionItem -> {
                AppDialogPresenter dialogPresenter = AppDialogPresenter.instance(getContext());
                dialogPresenter.appendCategory(modesCategory);
                dialogPresenter.showDialog(modesCategory.title);
            }));

            mHQDialogController.addCategory(OptionCategory.from(AUTO_FRAME_RATE_ID, OptionCategory.TYPE_STRING_LIST, getContext().getString(R.string.auto_frame_rate), options));
            mHQDialogController.addOnDialogHide(mApplyAfr); // Apply NEW Settings on dialog close
        } else {
            mHQDialogController.removeCategory(AUTO_FRAME_RATE_ID);
            mHQDialogController.removeOnDialogHide(mApplyAfr);
        }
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
                        playerData.setAfrEnabled(true);
                    },
                    pauseMs == playerData.getAfrPauseMs()));
        }

        return OptionCategory.from(AUTO_FRAME_RATE_VIDEO_PAUSE_ID, OptionCategory.TYPE_RADIO_LIST, title, options);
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
        return isEmbedPlayer() || getPlayer().getDurationMs() <= SHORTS_DURATION_MIN_MS || isSkipShortsPrefs()
                || getPlayerData().isVideoOff();
    }

    private boolean isSkipShortsPrefs() {
        return getPlayerData().isSkipShortsEnabled() && (getPlayer().getVideo().isShorts || getPlayer().getDurationMs() <= SHORTS_DURATION_MAX_MS);
    }
}
