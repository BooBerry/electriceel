package com.liskovsoft.smartyoutubetv2.common.autoframerate.internal;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.view.Display;
import android.view.Window;
import android.view.WindowManager;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.core.content.ContextCompat;

import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.DisplayHolder.Mode;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.VideoStarts;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

// Source: https://developer.amazon.com/docs/fire-tv/4k-apis-for-hdmi-mode-switch.html#amazonextension

/**
 * UhdHelper is a convenience class to provide interfaces to query<br/>
 * 1) Supported Display modes.<br/>
 * 2) Get current display mode<br/>
 * 3) Set preferred mode.
 */
public class UhdHelper {
    Context mContext;
    private UhdHelperListener mListener;
    final public static String version = "v1.1";
    private String sPreferredDisplayModeIdFieldName = "preferredDisplayModeId";
    private AtomicBoolean mIsSetModeInProgress;
    private WorkHandler mWorkHandler;
    private OverlayStateChangeReceiver overlayStateChangeReceiver;
    boolean isReceiversRegistered;
    private DisplayHolder mInternalDisplay;
    private boolean showInterstitial = false;
    private boolean isInterstitialFadeReceived = false;
    /**
     * FIX: weak, not to keep the player's window, and its activity, after the player (this helper outlives it, see AutoFrameRateHelper)
     */
    private WeakReference<Window> mTargetWindow = new WeakReference<>(null);
    private int currentOverlayStatus;
    /**
     * Amazon's overlay was asked for (see showOptimizingOverlay), and not taken down since
     */
    private boolean mIsOverlayShown;
    public final static String MODESWITCH_OVERLAY_ENABLE = "com.amazon.tv.notification.modeswitch_overlay.action.ENABLE";
    public final static String MODESWITCH_OVERLAY_DISABLE = "com.amazon.tv.notification.modeswitch_overlay.action.DISABLE";
    public final static String MODESWITCH_OVERLAY_EXTRA_STATE = "com.amazon.tv.notification.modeswitch_overlay.extra.STATE";
    public final static String MODESWITCH_OVERLAY_STATE_CHANGED = "com.amazon.tv.notification.modeswitch_overlay.action.STATE_CHANGED";
    public final static int OVERLAY_STATE_DISMISSED = 0;
    DisplayManager mDisplayManager;
    DisplayManager.DisplayListener mDisplayListener;
    /**
     * Physical height of UHD in pixels ( {@value} )
     */
    public static final int HEIGHT_UHD = 2160;
    /**
     * {@value} ms to wait for broadcast before declaring timeout.
     */
    public static final int SET_MODE_TIMEOUT_DELAY_MS = 15 * 1000;
    /**
     * {@value} ms to wait for Interstitial broadcast before declaring timeout.
     */
    public static final int SHOW_INTERSTITIAL_TIMEOUT_DELAY_MS = 2 * 1000;
    /**
     * {@value} ms from the display's report of another mode than the one asked for to the end of the wait for that one: a display that
     * goes through a mode on its way reports the next one
     */
    public static final int OTHER_MODE_SETTLE_MS = 500;
    /**
     * Refresh rates closer than this, in Hz, are the same (see {@link #isSameRate})
     */
    public static final float RATE_TOLERANCE = 0.01f;
    /**
     * The NTSC rates, 1000/1001 of the whole ones, as displays report them: calculated, e.g. 47.952 Hz for 48000/1001
     */
    public static final float NTSC_24 = 24_000f / 1_001f;
    public static final float NTSC_25 = 25_000f / 1_001f;
    public static final float NTSC_30 = 30_000f / 1_001f;
    public static final float NTSC_48 = 48_000f / 1_001f;
    public static final float NTSC_50 = 50_000f / 1_001f;
    public static final float NTSC_60 = 60_000f / 1_001f;

    private static final String TAG = UhdHelper.class.getSimpleName();
    /**
     * Of the mode the display was in before the AFR switched it (see setDefaultModeSize), 0 if not known
     */
    private static volatile int sDefaultModeWidth;
    private static volatile int sDefaultModeHeight;

    /**
     * Construct a UhdHelper object.
     *
     * @param context Activity context.
     */
    @SuppressLint("NewApi")
    public UhdHelper(Context context) {
        mContext = context;
        mInternalDisplay = new DisplayHolder();
        mIsSetModeInProgress = new AtomicBoolean(false);
        mWorkHandler = new WorkHandler(Looper.getMainLooper());
        overlayStateChangeReceiver = new OverlayStateChangeReceiver();
        mDisplayManager = (DisplayManager) mContext.getSystemService(Context.DISPLAY_SERVICE);
        isReceiversRegistered = false;

    }

    private static final int MODE_CHANGED_MSG = 1;
    private static final int MODE_CHANGE_TIMEOUT_MSG = 2;
    private static final int SEND_CALLBACK_WITH_SUPPLIED_RESULT = 3;
    private static final int INTERSTITIAL_FADED_BROADCAST_MSG = 4;
    private static final int INTERSTITIAL_TIMEOUT_MSG = 5;
    private static final int OTHER_MODE_MSG = 6;

    /**
     * Handler that handles the broadcast or timeout
     * prcoessing and issues callbacks accordingly.
     */
    private class WorkHandler extends Handler {
        private int mRequestedModeId;
        /**
         * Of mRequestedModeId, null when not known
         */
        private Mode mRequestedMode;
        /**
         * The display's mode when it was asked for, null when not known
         */
        private Mode mStartMode;
        /**
         * Of the last switch called off (see cancelPendingSwitch): the display may still report it, null for none
         */
        private Mode mCancelledMode;
        private UhdHelperListener mCallbackListener;

        public WorkHandler(Looper looper) {
            super(looper);
        }

        public void setExpectedMode(int modeId, Mode mode, Mode startMode) {
            mRequestedModeId = modeId;
            mRequestedMode = mode;
            mStartMode = startMode;
        }

        private boolean isExpected(Mode mode) {
            // The requested size and rate under another id is the switch done too (DBRPJG76: none of 12 switches was reported
            // as the id asked for, each start held 5.5 s)
            return mode.getModeId() == mRequestedModeId || isSameMode(mode, mRequestedMode);
        }

        /**
         * The display went to a mode of its own choice: not the one it was in, and not the one of a switch called off, whose report comes
         * late. Nor one it went to before the window asked (see getSwitchStartDelayMs).
         */
        private boolean isOther(Mode mode) {
            return mStartMode != null && getSwitchStartDelayMs() == 0 && !isExpected(mode) && !isSameMode(mode, mStartMode)
                    && !isSameMode(mode, mCancelledMode);
        }

        private void setCallbackListener(UhdHelperListener listener) {
            this.mCallbackListener = listener;
        }

        @Override
        public void handleMessage(Message msg) {
            switch (msg.what) {
                case MODE_CHANGED_MSG:
                    Mode mode = getCurrentMode();
                    if (mode == null) {
                        Log.w(TAG, "Mode query returned null after onDisplayChanged callback");
                        return;
                    }
                    boolean isExpected = isExpected(mode);
                    this.removeMessages(OTHER_MODE_MSG);
                    VideoStarts.onDisplayModeReported(toResolution(mode) + " id " + mode.getModeId(), isExpected);

                    if (isExpected) {
                        Log.i(TAG, "Callback for expected change Id= " + mRequestedModeId);
                        mCancelledMode = null;
                        maybeDoACallback(mode);
                        doPostModeSetCleanup();
                    } else {
                        Log.w(TAG, "Callback received but not expected mode. Mode= " + mode + " expected= " + mRequestedModeId);

                        // FIX: a switch the display made its own way is made: 4CPGTKPM's box went to 25 Hz when asked for 50, 2 s in, and
                        // nine starts were held to the end of their 5 s
                        if (isOther(mode)) {
                            this.sendEmptyMessageDelayed(OTHER_MODE_MSG, OTHER_MODE_SETTLE_MS);
                        }
                    }

                    break;
                case OTHER_MODE_MSG:
                    Mode madeMode = getCurrentMode();

                    if (madeMode != null && (isExpected(madeMode) || isOther(madeMode))) {
                        Log.i(TAG, "The display stays in " + madeMode + ", asked for Id= " + mRequestedModeId);
                        maybeDoACallback(madeMode);
                        doPostModeSetCleanup();
                    }

                    break;
                case MODE_CHANGE_TIMEOUT_MSG:
                    Log.i(TAG, "Time out without mode change");
                    maybeDoACallback(null);
                    doPostModeSetCleanup();
                    break;
                case SEND_CALLBACK_WITH_SUPPLIED_RESULT:
                    maybeDoACallback((Mode) msg.obj);
                    if (msg.arg1 == 1) {
                        doPostModeSetCleanup();
                    }
                    break;
                case INTERSTITIAL_FADED_BROADCAST_MSG:
                    if (!isInterstitialFadeReceived) {
                        Log.i(TAG, "Broadcast for text fade received, Initializing the mode change.");
                        isInterstitialFadeReceived = true;
                        initModeChange(mRequestedModeId, null);
                    }
                    break;
                case INTERSTITIAL_TIMEOUT_MSG:
                    if (!isInterstitialFadeReceived) {
                        Log.w(TAG, "Didn't received any broadcast for interstitial text fade till time out, starting the mode change.");
                        isInterstitialFadeReceived = true; //So we don't do another.
                        initModeChange(mRequestedModeId, null);
                    }
                    break;
                default:
                    break;
            }
        }

        private void maybeDoACallback(Mode mode) {
            if (this.mCallbackListener != null) {
                Log.d(TAG, "Sending callback to listener");
                this.mCallbackListener.onModeChanged(mode);
            } else {
                Log.d(TAG, "Can't issue callback as no listener registered");
            }
        }

        /**
         * Removal of message and unregistering receiver after mode set is done.
         */
        @TargetApi(17)
        private void doPostModeSetCleanup() {
            // FIX: or asked for, its state not told yet: the switch called off in its first 2 s (see cancelPendingSwitch), or its
            // broadcast not come, left Amazon's overlay on the screen
            if (currentOverlayStatus != OVERLAY_STATE_DISMISSED || mIsOverlayShown) {
                Log.i(TAG, "Tearing down the overlay Post mode switch attempt.");
                currentOverlayStatus = OVERLAY_STATE_DISMISSED;
                hideOptimizingOverlay();
            }
            synchronized (mIsSetModeInProgress) {
                // need these to be run in order, tell compiler
                // not to reorder the instructions.
                this.removeMessages(MODE_CHANGE_TIMEOUT_MSG);
                this.removeMessages(INTERSTITIAL_TIMEOUT_MSG);
                this.removeMessages(INTERSTITIAL_FADED_BROADCAST_MSG);
                this.removeMessages(OTHER_MODE_MSG);
                isInterstitialFadeReceived = true;
                showInterstitial = false;
                if (isReceiversRegistered) {
                    mDisplayManager.unregisterDisplayListener(mDisplayListener);
                    unregisterReceiverSilently(overlayStateChangeReceiver);
                    isReceiversRegistered = false;
                }
                this.removeMessages(MODE_CHANGED_MSG);
                mCallbackListener = null;
                mIsSetModeInProgress.set(false);
            }
        }

        /**
         * Simple unregister. If error occurs, then swallow it silently.
         * @param receiver receiver
         */
        private void unregisterReceiverSilently(BroadcastReceiver receiver) {
            try {
                mContext.unregisterReceiver(receiver);
            } catch (IllegalArgumentException e) { // swallow 'Receiver not registered'
                e.printStackTrace();
            }
        }
    }

    /**
     * Private class for receiving the
     * {@link com.amazon.tv.notification.modeswitch_overlay.extra.STATE STATE} events.
     */
    @SuppressWarnings("JavadocReference")
    private class OverlayStateChangeReceiver extends BroadcastReceiver {
        private final int OVERLAY_FADE_COMPLETE_EXTRA = 3;

        @Override
        public void onReceive(Context context, Intent intent) {
            currentOverlayStatus = intent.getIntExtra((MODESWITCH_OVERLAY_EXTRA_STATE), -1);
            if (currentOverlayStatus == OVERLAY_FADE_COMPLETE_EXTRA && !isInterstitialFadeReceived) {
                mWorkHandler.removeMessages(INTERSTITIAL_TIMEOUT_MSG);
                mWorkHandler.sendMessage(mWorkHandler.obtainMessage(INTERSTITIAL_FADED_BROADCAST_MSG));
                Log.i(TAG, "Got the Interstitial text fade broadcast, Starting the mode change");
            }
        }
    }

    /**
     * Returns the current Display mode.
     *
     * @return {@link Mode Mode}
     * that is currently set on the system or NULL if an error occurred.
     */
    public Mode getCurrentMode() {
        Display currentDisplay = getCurrentDisplay();
        if (currentDisplay == null) {
            return null;
        }
        try {
            // Display.Mode is API 23, below the app's lowest: no reflection needed
            return toMode(currentDisplay.getMode());
        } catch (RuntimeException e) { // e.g. IllegalStateException: Unable to locate mode
            Log.e(TAG, "error getting mode", e);
        }
        return null;
    }

    private Mode toMode(Display.Mode mode) {
        return mInternalDisplay.getModeInstance(mode.getModeId(), mode.getPhysicalWidth(), mode.getPhysicalHeight(), mode.getRefreshRate());
    }

    /**
     * Returns all the supported modes.
     *
     * @return An array of
     * {@link Mode Mode} objects, empty if an error occurred.
     */
    public Mode[] getSupportedModes() {
        Display currentDisplay = getCurrentDisplay();
        if (currentDisplay == null) {
            return new Mode[0];
        }
        try {
            Display.Mode[] supportedModes = currentDisplay.getSupportedModes();
            Mode[] returnedSupportedModes = new Mode[supportedModes.length];
            for (int i = 0; i < supportedModes.length; i++) {
                returnedSupportedModes[i] = toMode(supportedModes[i]);
            }
            return returnedSupportedModes;
        } catch (RuntimeException e) {
            Log.e(TAG, "error getting modes", e);
        }
        return new Mode[0];
    }

    /**
     * Returns current {@link Display Display} object.
     * Assumes that the 1st display is the actual display.
     *
     * @return {@link Display Display}
     */
    @TargetApi(17)
    private Display getCurrentDisplay() {
        if (mContext == null) return null;
        // FIX: the default display, as the window's mode and the refresh rate asked for are of it (see getStandInRefreshRate): the
        // first one listed was taken
        Display defaultDisplay = mDisplayManager.getDisplay(Display.DEFAULT_DISPLAY);
        if (defaultDisplay != null) {
            return defaultDisplay;
        }
        Display[] displays = mDisplayManager.getDisplays();
        if (displays == null || displays.length == 0) {
            Log.e(TAG, "ERROR on device to get the display");
            return null;
        }
        //assuming the 1st display is the actual display.
        return displays[0];
    }

    /**
     * The display switched (see getCurrentDisplay): yes if it isn't known
     */
    private boolean isCurrentDisplay(int displayId) {
        Display display = getCurrentDisplay();
        return display == null || display.getDisplayId() == displayId;
    }

    /**
     * Change the display mode to the supplied mode.
     * <p>
     * Note that you must register a {@link UhdHelperListener listener} using
     * {@link UhdHelper#registerModeChangeListener(UhdHelperListener) registerModeChangeListener}
     * to receive the callback for success or failure.
     * Also, note that this method need to be called from Main UI thread.
     * <p>
     * The method will not attempt a mode switch and fail immediately with callback if
     * 1) Device SDK is less than Android L
     * 2) Device is Android L but not Amazon AFT* devices.
     *
     * @param targetWindow        {@link Window Window} to use for setting the display
     *                            and call parameters
     * @param modeId              The desired mode to switch to. Must be a valid mode supported
     *                            by the platform.
     * @param allowOverlayDisplay Flag request to allow display overlay on applicable device.
     */
    @TargetApi(17)
    public void setPreferredDisplayModeId(Window targetWindow, int modeId, boolean allowOverlayDisplay) {
        if (modeId == 0) { // mode is not set
            return;
        }

        /*
         * The Android M preview adds a preferredDisplayModeId to
         * WindowManager.LayoutParams.preferredDisplayModeId API. A PreferredDisplayModeId can be
         * set in the LayoutParams of any Window.
         */
        String deviceName = Build.MODEL;

        if (mIsSetModeInProgress.get()) {
            if (isSwitchPending(targetWindow, modeId)) {
                // The same switch asked for again: the one in progress calls back once the display reports it
                Log.i(TAG, "setPreferredDisplayModeId: mode id " + modeId + " is already being switched to");
                return;
            }

            // FIX: a mode asked for while another was being switched to (e.g. the next video started before the display reported
            // the last one's) was refused with an error, and the display stayed in the wrong mode for the new video. The window asks
            // for the new one instead, and the display goes to whichever it was asked for last.
            Log.i(TAG, "setPreferredDisplayModeId: switching to mode id " + modeId + " instead of " + mWorkHandler.mRequestedModeId);
            cancelPendingSwitch();
        }

        // Drop any stale early-return callback queued by a previous request before installing the new listener
        mWorkHandler.removeMessages(SEND_CALLBACK_WITH_SUPPLIED_RESULT);

        // Let the handler know what listener to use, we will
        // send null callback in case of an error.
        mWorkHandler.setCallbackListener(mListener);

        boolean supportedDevice = DisplaySyncHelper.supportsDisplayModeChange();

        //Some basic failure conditions that need handling
        if (!supportedDevice) {
            Log.i(TAG, "Attempt to set preferred Display mode on an unsupported device: " + deviceName);
            //send and cleanup
            mWorkHandler.sendMessage(mWorkHandler.obtainMessage(SEND_CALLBACK_WITH_SUPPLIED_RESULT, 1, 1, null));
            return;
        } else if (!DisplaySyncHelper.isAmazonFireTVDevice()) {
            //We cannot not show interstitial for Non-Amazon Fire TV devices
            allowOverlayDisplay = false;
        }
        Mode currentMode = getCurrentMode();
        if (currentMode == null || currentMode.getModeId() == modeId) {
            Log.i(TAG, "Current mode id same as mode id requested or is Null. Aborting.");
            if (currentMode != null) {
                // The display is already in it: a mode left on the window from before mustn't take it elsewhere later
                updatePreferredDisplayModeId(targetWindow, modeId);
            }
            //send and cleanup receivers/callback listeners
            mWorkHandler.sendMessage(mWorkHandler.obtainMessage(SEND_CALLBACK_WITH_SUPPLIED_RESULT, 1, 1, currentMode));
            return;
        }
        //Check if the modeId given is even supported by the system.
        Mode[] supportedModes = getSupportedModes();
        boolean isRequestedModeSupported = false;
        boolean isRequestedModeUhd = false;
        Mode requestedMode = null;
        for (Mode mode : supportedModes) {
            if (mode.getModeId() == modeId) {
                isRequestedModeUhd = (mode.getPhysicalHeight() >= HEIGHT_UHD ? true : false);
                isRequestedModeSupported = true;
                requestedMode = mode;
                break;
            }
        }
        if (!isRequestedModeSupported) {
            Log.e(TAG, "Requested mode id not among the supported Mode Id.");
            //send and cleanup receivers/callback listeners
            mWorkHandler.sendMessage(mWorkHandler.obtainMessage(SEND_CALLBACK_WITH_SUPPLIED_RESULT, 1, 1, null));
            return;
        }

        //We are now going to do setMode call and will do callback for it.
        mIsSetModeInProgress.set(true);
        //Let the handler know what modeId onDisplayChanged callback event to look for
        mWorkHandler.setExpectedMode(modeId, requestedMode, currentMode);
        //mContext.registerReceiver(overlayStateChangeReceiver, new IntentFilter(MODESWITCH_OVERLAY_STATE_CHANGED));
        // FIX: exported: the broadcast is Amazon's system app's, another app's. Not exported, Android 13+ dropped it, and each UHD switch
        // waited out the overlay's 2 s (see INTERSTITIAL_TIMEOUT_MSG).
        ContextCompat.registerReceiver(mContext, overlayStateChangeReceiver, new IntentFilter(MODESWITCH_OVERLAY_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED);
        mDisplayListener = new DisplayManager.DisplayListener() {
            @Override
            public void onDisplayAdded(int displayId) {
            }

            @Override
            public void onDisplayRemoved(int displayId) {
            }

            @Override
            public void onDisplayChanged(int displayId) {
                // FIX: the display switched only: another one's change (e.g. a virtual or presentation display) was taken for it, and
                // told as a mode reported that wasn't the one asked for
                if (!isCurrentDisplay(displayId)) {
                    return;
                }

                Display display = mDisplayManager.getDisplay(displayId);
                if (display != null) {
                    Log.i(TAG, "onDisplayChanged. id= " + displayId + " " + display.toString());
                }
                mWorkHandler.obtainMessage(MODE_CHANGED_MSG).sendToTarget();
            }
        };
        mDisplayManager.registerDisplayListener(mDisplayListener, mWorkHandler);
        isReceiversRegistered = true;

        mTargetWindow = new WeakReference<>(targetWindow);
        showInterstitial = (allowOverlayDisplay && isRequestedModeUhd);

        //Also check if flag is available, otherwise fail and return
        WindowManager.LayoutParams mWindowAttributes = targetWindow.getAttributes();
        //Check if the field is available or not. This is for early failure.
        Class<?> cLayoutParams = mWindowAttributes.getClass();
        Field attributeFlags;
        try {
            attributeFlags = cLayoutParams.getDeclaredField(sPreferredDisplayModeIdFieldName);
        } catch (Exception e) {
            Log.e(TAG, "error getting field", e);
            //send and cleanup receivers/callback listeners
            mWorkHandler.sendMessage(mWorkHandler.obtainMessage(SEND_CALLBACK_WITH_SUPPLIED_RESULT, 1, 1, null));
            return;
        }

        if (showInterstitial) {
            isInterstitialFadeReceived = false;
            showOptimizingOverlay();
            mWorkHandler.sendMessageDelayed(mWorkHandler.obtainMessage(INTERSTITIAL_TIMEOUT_MSG), SHOW_INTERSTITIAL_TIMEOUT_DELAY_MS);
        } else {
            initModeChange(modeId, attributeFlags);
        }
    }

    /**
     * How long the switch asked for waits before the window asks for its mode, in ms: Amazon's overlay shown first (see
     * showInterstitial), 0 for none
     */
    public long getSwitchStartDelayMs() {
        return mIsSetModeInProgress.get() && showInterstitial && !isInterstitialFadeReceived ? SHOW_INTERSTITIAL_TIMEOUT_DELAY_MS : 0;
    }

    /**
     * Whether the window is being switched to the mode: asked for, and the display hasn't reported it yet
     */
    public boolean isSwitchPending(Window window, int modeId) {
        // FIX: on Fire TV the window asks for the mode only once Amazon's overlay is shown (see INTERSTITIAL_TIMEOUT_MSG): asked for again
        // meanwhile, the switch was started over, overlay and all
        return mIsSetModeInProgress.get() && window != null && window == mTargetWindow.get() && mWorkHandler.mRequestedModeId == modeId
                && (window.getAttributes().preferredDisplayModeId == modeId || (showInterstitial && !isInterstitialFadeReceived));
    }

    /**
     * The window of the switch (see setPreferredDisplayModeId) is shown full screen: Android switches the display for it. Not after its
     * activity stopped (e.g. Home with background playback), nor in PIP.
     */
    public boolean isTargetWindowShown() {
        return isWindowShown(mTargetWindow.get());
    }

    /**
     * The window is shown full screen: Android switches the display for it. Not after its activity stopped, nor in PIP.
     */
    public static boolean isWindowShown(@Nullable Window window) {
        if (window == null) {
            return false;
        }

        Context context = window.getContext();

        if (Build.VERSION.SDK_INT >= 24 && context instanceof android.app.Activity
                && ((android.app.Activity) context).isInPictureInPictureMode()) {
            return false;
        }

        android.view.View decorView = window.peekDecorView();

        return decorView != null && decorView.isShown();
    }

    /**
     * Stops waiting for the switch in progress, without a callback: nothing is told of it any more
     */
    public void cancelPendingSwitch() {
        // Messages of the old switch (its timeout, a display change, or a queued early-return result) aren't for the next one
        mWorkHandler.removeCallbacksAndMessages(null);
        mWorkHandler.setCallbackListener(null);

        if (!mIsSetModeInProgress.get()) {
            return;
        }

        mWorkHandler.mCancelledMode = mWorkHandler.mRequestedMode;
        mWorkHandler.doPostModeSetCleanup();
    }

    /**
     * Whether the display goes from its current mode to the one without a blank screen: the same size, and a refresh rate Android
     * says it switches to seamlessly (Android 12+, e.g. HDMI QMS). Not known before Android 12: false.
     */
    public boolean isSeamlessSwitch(Mode target) {
        return target != null && getSeamlessSwitchTest().test(target);
    }

    /**
     * isSeamlessSwitch for many modes: the display's mode is read once
     */
    public Predicate<Mode> getSeamlessSwitchTest() {
        if (Build.VERSION.SDK_INT < 31) {
            return target -> false;
        }

        Display display = getCurrentDisplay();

        if (display == null) {
            return target -> false;
        }

        try {
            Display.Mode current = display.getMode();
            return target -> target != null && isSeamlessSwitch(current, target);
        } catch (RuntimeException e) { // e.g. IllegalStateException: Unable to locate mode
            Log.e(TAG, "isSeamlessSwitch: error", e);
            return target -> false;
        }
    }

    /**
     * A mode of the display has refresh rates Android says it switches to seamlessly (Android 12+), e.g. with HDMI QMS
     */
    public boolean hasSeamlessRates() {
        if (Build.VERSION.SDK_INT < 31) {
            return false;
        }

        Display display = getCurrentDisplay();

        if (display == null) {
            return false;
        }

        try {
            for (Display.Mode mode : display.getSupportedModes()) {
                float[] rates = mode.getAlternativeRefreshRates();

                if (rates != null && rates.length > 0) {
                    return true;
                }
            }
        } catch (RuntimeException e) {
            Log.e(TAG, "hasSeamlessRates: error", e);
        }

        return false;
    }

    @TargetApi(31)
    private static boolean isSeamlessSwitch(Display.Mode current, Mode target) {
        if (current == null) {
            return false;
        }

        if (current.getModeId() == target.getModeId()) {
            return true; // nothing to switch
        }

        // Another mode of the same size and rate (listed twice, e.g. in another group) isn't among the alternative rates: not known
        if (current.getPhysicalWidth() != target.getPhysicalWidth() || current.getPhysicalHeight() != target.getPhysicalHeight()) {
            return false;
        }

        float[] alternativeRates = current.getAlternativeRefreshRates();

        if (alternativeRates == null) {
            return false;
        }

        for (float rate : alternativeRates) {
            if (isSameRate(rate, target.getRefreshRate())) {
                return true;
            }
        }

        return false;
    }

    /**
     * The same refresh rate as Android reports them, which are calculated: e.g. 47.952 for 48000/1001. 23.976 and 24 are 0.024 apart.
     */
    public static boolean isSameRate(float rate, float other) {
        return Math.abs(rate - other) < RATE_TOLERANCE;
    }

    /**
     * The refresh rate is one listed (in thousandths of Hz), as the display's modes have them: 47.952 Hz and 48 Hz apart
     */
    public static boolean isListedRate(float refreshRate, @Nullable List<Integer> ratesMilli) {
        if (ratesMilli == null) {
            return false;
        }

        for (int rateMilli : ratesMilli) {
            if (isSameRate(refreshRate, rateMilli / 1000f)) {
                return true;
            }
        }

        return false;
    }

    /**
     * The window asks for the mode instead of another it was asking for. Doesn't make the window ask for a mode it wasn't asking
     * for one (0): the display stays the system's to choose.
     */
    public static void updatePreferredDisplayModeId(Window window, int modeId) {
        if (window == null || modeId == 0) {
            return;
        }

        WindowManager.LayoutParams params = window.getAttributes();

        if (params.preferredDisplayModeId == 0 || params.preferredDisplayModeId == modeId) {
            return;
        }

        Log.i(TAG, "Window asked for mode id " + params.preferredDisplayModeId + ", now " + modeId);
        params.preferredDisplayModeId = modeId;
        setPreferredRefreshRate(window, params);
        window.setAttributes(params);
    }

    /**
     * The window asks for the mode the display is in, whether or not it was asking for one: for a mode the video plays in that the system
     * made for it (see DisplaySyncHelper#syncDisplayMode), as for one asked for
     */
    public static void pinPreferredDisplayModeId(Window window, int modeId) {
        if (window == null || modeId == 0) {
            return;
        }

        WindowManager.LayoutParams params = window.getAttributes();

        if (params.preferredDisplayModeId == modeId) {
            return;
        }

        Log.i(TAG, "Window asked for mode id " + params.preferredDisplayModeId + ", now " + modeId + " (the one the display is in)");
        params.preferredDisplayModeId = modeId;
        setPreferredRefreshRate(window, params);
        window.setAttributes(params);
    }

    /**
     * The window asks for a mode of the display
     */
    public static boolean isModeAsked(@Nullable Window window) {
        return window != null && Build.VERSION.SDK_INT >= 23 && window.getAttributes().preferredDisplayModeId != 0;
    }

    /**
     * Takes back the mode asked for the window (see setPreferredDisplayModeId): the display is the system's to choose again once the
     * window has been laid out
     *
     * @return true if the window asked for one
     */
    public static boolean clearPreferredDisplayModeId(Window window) {
        if (window == null) {
            return false;
        }

        WindowManager.LayoutParams params = window.getAttributes();

        if (params.preferredDisplayModeId == 0) {
            return false;
        }

        params.preferredDisplayModeId = 0;
        setPreferredRefreshRate(window, params);
        window.setAttributes(params);

        return true;
    }

    /**
     * The window asks for the mode, 0 for none (the display the system's to choose), with the refresh rate that stands for it on
     * Android 14+ (see syncPreferredRefreshRate). For the app's windows other than the player's (see ModeSyncManager).
     *
     * @return true if the window was given other params: they're taken with its next layout
     */
    public static boolean setWindowMode(Window window, int modeId) {
        if (window == null || Build.VERSION.SDK_INT < 23) {
            return false;
        }

        WindowManager.LayoutParams params = window.getAttributes();
        boolean changed = params.preferredDisplayModeId != modeId;
        params.preferredDisplayModeId = modeId;

        if (setPreferredRefreshRate(window, params) || changed) {
            window.setAttributes(params);
            return true;
        }

        return false;
    }

    /**
     * The id the display lists the mode under now, by its size and rate: ids may be given again when the display's modes change
     * (e.g. the HDMI link made again). The same id first. 0 if the display doesn't list it.
     */
    public static int findListedModeId(Context context, Mode mode) {
        if (context == null || mode == null || Build.VERSION.SDK_INT < 23) {
            return 0;
        }

        try {
            DisplayManager displayManager = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
            Display display = displayManager != null ? displayManager.getDisplay(Display.DEFAULT_DISPLAY) : null;

            if (display == null) {
                return 0;
            }

            int sameModeId = 0;

            for (Display.Mode listed : display.getSupportedModes()) {
                if (listed.getPhysicalWidth() != mode.getPhysicalWidth() || listed.getPhysicalHeight() != mode.getPhysicalHeight()
                        || !isSameRate(listed.getRefreshRate(), mode.getRefreshRate())) {
                    continue;
                }

                if (listed.getModeId() == mode.getModeId()) {
                    return listed.getModeId();
                }

                if (sameModeId == 0) {
                    sameModeId = listed.getModeId();
                }
            }

            return sameModeId;
        } catch (RuntimeException e) {
            Log.e(TAG, "findListedModeId: error", e);
            return 0;
        }
    }

    /**
     * Android 14+ ignores the mode a window asks for while the window is in a transition, e.g. while a panel opened over the player
     * (comments, settings) closes: the display goes to the system's mode and back, blanking twice. The window's refresh rate is still
     * honoured then, so it's asked for too: the display stays at the video's rate. See SmartTube issue 4449.
     *
     * Only for a mode of the display's default size, and not in PIP. A refresh rate on its own stands for the mode of that rate in the
     * default size: for another size it would switch the resolution during the transition instead, and in PIP it would hold the
     * whole screen at the video's rate.
     *
     * Before Android 14, nothing: the window's refresh rate is left as it was.
     */
    public static void syncPreferredRefreshRate(Window window) {
        if (window == null || Build.VERSION.SDK_INT < 34) {
            return;
        }

        WindowManager.LayoutParams params = window.getAttributes();

        if (setPreferredRefreshRate(window, params)) {
            window.setAttributes(params);
        }
    }

    /**
     * The mode the display is in before the AFR switches it (see DisplaySyncHelper#saveOriginalState): the system's default one, whose
     * size Android gives a refresh rate asked for on its own (see syncPreferredRefreshRate). The UI may be drawn at another size, e.g.
     * 1080p on a display in 4K.
     */
    public static void setDefaultModeSize(Mode mode) {
        if (mode != null) {
            sDefaultModeWidth = mode.getPhysicalWidth();
            sDefaultModeHeight = mode.getPhysicalHeight();
        }
    }

    /**
     * Forgets the size of the default mode (see setDefaultModeSize): for tests, with what was read of the display (see
     * AutoFrameRateHelper#resetInstance)
     */
    @VisibleForTesting
    public static void resetDefaultModeSize() {
        sDefaultModeWidth = 0;
        sDefaultModeHeight = 0;
    }

    /**
     * See syncPreferredRefreshRate. Sets the params only, true if they changed: they're for the window to be given.
     */
    private static boolean setPreferredRefreshRate(Window window, WindowManager.LayoutParams params) {
        if (Build.VERSION.SDK_INT < 34) {
            return false;
        }

        float refreshRate = getStandInRefreshRate(window, params.preferredDisplayModeId);

        if (Float.compare(params.preferredRefreshRate, refreshRate) == 0) {
            return false;
        }

        Log.i(TAG, "Window refresh rate " + params.preferredRefreshRate + ", now " + refreshRate);
        params.preferredRefreshRate = refreshRate;

        return true;
    }

    /**
     * The refresh rate that stands for the mode while Android ignores the mode (see syncPreferredRefreshRate), 0 for none
     */
    @TargetApi(34)
    private static float getStandInRefreshRate(Window window, int modeId) {
        if (modeId == 0) {
            return 0;
        }

        Context context = window.getContext();

        if (context instanceof android.app.Activity && ((android.app.Activity) context).isInPictureInPictureMode()) {
            return 0;
        }

        try {
            DisplayManager displayManager = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
            Display display = displayManager != null ? displayManager.getDisplay(Display.DEFAULT_DISPLAY) : null;

            if (display == null) {
                return 0;
            }

            Point size = new Point(sDefaultModeWidth, sDefaultModeHeight);

            if (size.x <= 0 || size.y <= 0) {
                // Not known: the size the UI is drawn at, the default one's on most devices
                display.getRealSize(size);
            }

            for (Display.Mode mode : display.getSupportedModes()) {
                if (mode.getModeId() == modeId) {
                    return mode.getPhysicalWidth() == size.x && mode.getPhysicalHeight() == size.y ? mode.getRefreshRate() : 0;
                }
            }
        } catch (RuntimeException e) { // e.g. a display gone
            Log.e(TAG, "getStandInRefreshRate: error", e);
        }

        return 0;
    }

    /**
     * Start the mode change by setting the preferredDisplayModeId field of {@link WindowManager.LayoutParams}
     */
    private void initModeChange(int modeId, Field attributeFlagField) {
        Window targetWindow = mTargetWindow.get();

        if (targetWindow == null) { // the player gone meanwhile
            mWorkHandler.sendMessage(mWorkHandler.obtainMessage(SEND_CALLBACK_WITH_SUPPLIED_RESULT, 1, 1, null));
            return;
        }

        WindowManager.LayoutParams mWindowAttributes = targetWindow.getAttributes();
        try {
            if (attributeFlagField == null) {
                Class<?> cLayoutParams = mWindowAttributes.getClass();
                attributeFlagField = cLayoutParams.getDeclaredField(sPreferredDisplayModeIdFieldName);
            }

            // attempt mode switch. FIX: given to the window even if it asked for it already (e.g. a switch before that timed out, or
            // asked for while the player was hidden): the switch waited for its report with nothing asked, till its timeout.
            attributeFlagField.setInt(mWindowAttributes, modeId);
            setPreferredRefreshRate(targetWindow, mWindowAttributes);
            targetWindow.setAttributes(mWindowAttributes);
        } catch (Exception e) {
            Log.e(TAG, "error getting field", e);
            // send and cleanup receivers/callback listeners
            mWorkHandler.sendMessage(mWorkHandler.obtainMessage(SEND_CALLBACK_WITH_SUPPLIED_RESULT, 1, 1, null));
            return;
        }
        // We assume that the mode change is not instantaneous and will send the onDisplayChanged callback.
        // Start the clock on the mode change timeout
        mWorkHandler.sendMessageDelayed(mWorkHandler.obtainMessage(MODE_CHANGE_TIMEOUT_MSG), SET_MODE_TIMEOUT_DELAY_MS);
    }

    /**
     * Send the broadcast to show overlay display
     */
    private void showOptimizingOverlay() {
        mIsOverlayShown = true;
        final Intent overlayIntent = new Intent(MODESWITCH_OVERLAY_ENABLE);
        mContext.sendBroadcast(overlayIntent);
        Log.i(TAG, "Sending the broadcast to display overlay");
    }

    /**
     * Send the broadcast to hide overlay display if showing.
     */
    private void hideOptimizingOverlay() {
        mIsOverlayShown = false;
        final Intent overlayIntent = new Intent(MODESWITCH_OVERLAY_DISABLE);
        mContext.sendBroadcast(overlayIntent);
        Log.i(TAG, "Sending the broadcast to hide display overlay");

    }

    /**
     * Register a {@link UhdHelperListener listener} to be notified of result
     * of the {@link UhdHelper#setPreferredDisplayModeId(Window, int, boolean) setPreferredDisplayModeId}
     * call.
     *
     * @param listener that will receive the result of the callback.
     */
    public void registerModeChangeListener(UhdHelperListener listener) {
        mListener = listener;
    }

    /**
     * Register the {@link UhdHelperListener listener}
     *
     * @param listener
     */
    public void unregisterDisplayModeChangeListener(UhdHelperListener listener) {
        mListener = null;
    }

    /**
     * The same size and refresh rate, whatever the id the display gives it
     */
    public static boolean isSameMode(Mode mode, Mode other) {
        return mode != null && other != null && mode.getPhysicalWidth() == other.getPhysicalWidth()
                && mode.getPhysicalHeight() == other.getPhysicalHeight() && isSameRate(mode.getRefreshRate(), other.getRefreshRate());
    }

    /**
     * For the debug overlay, short: e.g. "3840x2160@59.94", "1920x1080@24"
     */
    public static String toShortResolution(Mode mode) {
        if (mode == null) {
            return null;
        }

        return mode.getPhysicalWidth() + "x" + mode.getPhysicalHeight() + "@" + formatRate(mode.getRefreshRate());
    }

    /**
     * A rate without trailing zeros, to the thousandth: e.g. "24", "59.94", "23.976"
     */
    public static String formatRate(float rate) {
        String result = String.format(Locale.US, "%.3f", rate);
        int point = result.indexOf('.');

        if (point == -1) {
            return result;
        }

        int end = result.length();

        while (end > point + 1 && result.charAt(end - 1) == '0') {
            end--;
        }

        return result.substring(0, end == point + 1 ? point : end);
    }

    public static String toResolution(Mode mode) {
        if (mode == null) {
            return null;
        }

        return String.format("%sx%s@%s", mode.getPhysicalWidth(), mode.getPhysicalHeight(), mode.getRefreshRate());
    }

    public static Mode getCurrentMode(Context context) {
        if (Build.VERSION.SDK_INT < 23) {
            WindowManager wm = (WindowManager) context.getApplicationContext().getSystemService(Context.WINDOW_SERVICE); // the results will be higher than using the activity context object or the getWindowManager() shortcut
            Display display = wm.getDefaultDisplay();

            if (display == null) {
                return null;
            }

            Point size = new Point();
            display.getSize(size);

            return new Mode(0, size.x, size.y, display.getRefreshRate());
        } else {
            Display display = getCurrentDisplay(context);

            if (display == null) {
                return null;
            }

            Display.Mode mode = display.getMode();

            return new Mode(mode.getModeId(), mode.getPhysicalWidth(), mode.getPhysicalHeight(), mode.getRefreshRate());
        }
    }

    @TargetApi(17)
    private static Display getCurrentDisplay(Context context) {
        DisplayManager displayManager = (DisplayManager) context.getSystemService(Context.DISPLAY_SERVICE);
        if (displayManager == null)
            return null;
        Display[] displays = displayManager.getDisplays();
        if (displays == null || displays.length == 0) {
            return null;
        }
        //assuming the 1st display is the actual display.
        return displays[0];
    }
}
