package com.liskovsoft.smartyoutubetv2.common.autoframerate.internal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.view.Display;
import android.view.Window;
import android.view.WindowManager;

import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.DisplayHolder.Mode;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowApplication;
import org.robolectric.shadows.ShadowBuild;
import org.robolectric.shadows.ShadowDisplay;
import org.robolectric.shadows.ShadowDisplayManager;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * The switch the window asks for (see UhdHelper#setPreferredDisplayModeId): given to the window, Amazon's overlay, and the display
 * it waits for
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class UhdHelperSwitchTest {
    private static final int UHD_60 = 1;
    private static final int UHD_24 = 2;
    private static final int FHD_24 = 3;

    private Activity mActivity;
    private Window mWindow;
    private UhdHelper mHelper;
    private final List<Mode> mCallbacks = new ArrayList<>();
    private int mAttributesChanged;

    @Before
    public void setUp() throws Exception {
        ShadowDisplay display = Shadow.extract(ShadowDisplay.getDefaultDisplay());
        display.setRealWidth(3840);
        display.setRealHeight(2160);
        // The display's mode in Robolectric is id 0: listed too, for the display to find it
        listModes();
        mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        mWindow = mActivity.getWindow();
        Window.Callback callback = mWindow.getCallback();
        // Counts the window given its attributes (see Window#setAttributes)
        InvocationHandler handler = (proxy, method, args) -> {
            if ("onWindowAttributesChanged".equals(method.getName())) {
                mAttributesChanged++;
            }
            return method.invoke(callback, args);
        };
        mWindow.setCallback((Window.Callback) Proxy.newProxyInstance(Window.Callback.class.getClassLoader(),
                new Class<?>[]{Window.Callback.class}, handler));
        mHelper = new UhdHelper(mActivity);
        mHelper.registerModeChangeListener(mCallbacks::add);
    }

    @After
    public void tearDown() {
        mHelper.cancelPendingSwitch();
        UhdHelper.resetDefaultModeSize();
    }

    @Test
    public void aModeTheWindowAskedForAlreadyIsGivenToItAgain() {
        // E.g. a switch before that timed out: the window asks for the mode and its rate, the display stayed where it was
        UhdHelper.pinPreferredDisplayModeId(mWindow, UHD_24);
        assertEquals(UHD_24, mWindow.getAttributes().preferredDisplayModeId);
        assertEquals(24f, mWindow.getAttributes().preferredRefreshRate, 0);
        mAttributesChanged = 0;

        mHelper.setPreferredDisplayModeId(mWindow, UHD_24, false);

        assertEquals("given to the window", 1, mAttributesChanged);
        assertEquals(UHD_24, mWindow.getAttributes().preferredDisplayModeId);
        assertEquals(24f, mWindow.getAttributes().preferredRefreshRate, 0);
        assertTrue(mHelper.isSwitchPending(mWindow, UHD_24));
    }

    @Test
    public void aModeAskedForIsGivenToTheWindowWithItsRate() {
        mHelper.setPreferredDisplayModeId(mWindow, UHD_24, false);

        assertEquals(1, mAttributesChanged);
        assertEquals(UHD_24, mWindow.getAttributes().preferredDisplayModeId);
        assertEquals(24f, mWindow.getAttributes().preferredRefreshRate, 0);
    }

    @Test
    public void theOverlaysStateIsHeardFromAmazonsApp() {
        mHelper.setPreferredDisplayModeId(mWindow, UHD_24, false);

        ShadowApplication.Wrapper receiver = findReceiver(UhdHelper.MODESWITCH_OVERLAY_STATE_CHANGED);

        assertTrue("registered", receiver != null);
        assertTrue("exported: the broadcast is another app's", (receiver.flags & Context.RECEIVER_EXPORTED) != 0);
        assertEquals(0, receiver.flags & Context.RECEIVER_NOT_EXPORTED);
    }

    @Test
    public void onFireTvAUhdSwitchWaitsForTheOverlay() {
        fireTv();

        mHelper.setPreferredDisplayModeId(mWindow, UHD_24, true);

        assertTrue("the overlay asked for", isSent(UhdHelper.MODESWITCH_OVERLAY_ENABLE));
        assertEquals(UhdHelper.SHOW_INTERSTITIAL_TIMEOUT_DELAY_MS, mHelper.getSwitchStartDelayMs());
        assertEquals("not asked for yet", 0, mWindow.getAttributes().preferredDisplayModeId);
        assertTrue(mHelper.isSwitchPending(mWindow, UHD_24));

        idle(UhdHelper.SHOW_INTERSTITIAL_TIMEOUT_DELAY_MS);

        assertEquals("the overlay's broadcast not come: asked for at its timeout", UHD_24, mWindow.getAttributes().preferredDisplayModeId);
        assertEquals(0, mHelper.getSwitchStartDelayMs());
    }

    @Test
    public void onFireTvAnFhdSwitchDoesntWait() {
        fireTv();

        mHelper.setPreferredDisplayModeId(mWindow, FHD_24, true);

        assertFalse(isSent(UhdHelper.MODESWITCH_OVERLAY_ENABLE));
        assertEquals(0, mHelper.getSwitchStartDelayMs());
        assertEquals(FHD_24, mWindow.getAttributes().preferredDisplayModeId);
    }

    @Test
    public void elsewhereThereIsNoOverlay() {
        mHelper.setPreferredDisplayModeId(mWindow, UHD_24, true);

        assertFalse(isSent(UhdHelper.MODESWITCH_OVERLAY_ENABLE));
        assertEquals(0, mHelper.getSwitchStartDelayMs());
        assertEquals(UHD_24, mWindow.getAttributes().preferredDisplayModeId);
    }

    @Test
    public void theOverlayIsTakenDownForASwitchCalledOffBeforeItsState() {
        fireTv();
        mHelper.setPreferredDisplayModeId(mWindow, UHD_24, true);
        clearBroadcasts();

        mHelper.cancelPendingSwitch();

        assertTrue("taken down", isSent(UhdHelper.MODESWITCH_OVERLAY_DISABLE));
        assertEquals(0, mHelper.getSwitchStartDelayMs());
        assertFalse(mHelper.isSwitchPending(mWindow, UHD_24));
    }

    @Test
    public void theOverlayIsTakenDownOnceForASwitchTimedOut() {
        fireTv();
        mHelper.setPreferredDisplayModeId(mWindow, UHD_24, true);
        idle(UhdHelper.SHOW_INTERSTITIAL_TIMEOUT_DELAY_MS);
        clearBroadcasts();

        idle(UhdHelper.SET_MODE_TIMEOUT_DELAY_MS);

        assertEquals(1, countSent(UhdHelper.MODESWITCH_OVERLAY_DISABLE));
        assertEquals("told as timed out", 1, mCallbacks.size());
        assertNull(mCallbacks.get(0));

        // The next switch with no overlay (FHD) called off
        mHelper.setPreferredDisplayModeId(mWindow, FHD_24, true);
        clearBroadcasts();
        mHelper.cancelPendingSwitch();

        assertEquals("not again", 0, countSent(UhdHelper.MODESWITCH_OVERLAY_DISABLE));
    }

    @Test
    public void noOverlayIsTakenDownWhenNoneWasAskedFor() {
        mHelper.setPreferredDisplayModeId(mWindow, UHD_24, false);
        clearBroadcasts();

        mHelper.cancelPendingSwitch();

        assertFalse(isSent(UhdHelper.MODESWITCH_OVERLAY_DISABLE));
    }

    @Test
    public void anotherDisplaysChangeIsntTakenForTheSwitchs() {
        // The display's mode is the size and rate asked for under another id: its change would be the switch done (see MODE_CHANGED_MSG)
        int other = ShadowDisplayManager.addDisplay("w480dp-h270dp");
        mHelper.setPreferredDisplayModeId(mWindow, UHD_60, false);
        idle(0);

        ShadowDisplayManager.changeDisplay(other, "w640dp-h360dp");
        idle(0);

        assertTrue("not told", mCallbacks.isEmpty());
        assertTrue(mHelper.isSwitchPending(mWindow, UHD_60));
    }

    @Test
    public void theDisplaysOwnChangeIsTakenForTheSwitch() throws Exception {
        mHelper.setPreferredDisplayModeId(mWindow, UHD_60, false);
        idle(0);

        // A change of the display (Robolectric's changeDisplay makes another mode of it)
        listModes();
        idle(0);

        assertEquals(1, mCallbacks.size());
        assertEquals(0, mCallbacks.get(0).getModeId());
        assertFalse(mHelper.isSwitchPending(mWindow, UHD_60));
    }

    @Test
    public void theSizeOfTheDefaultModeIsForgottenWhenReset() {
        // The UI drawn at 1080p on a display whose default mode is 4K
        ShadowDisplay display = Shadow.extract(ShadowDisplay.getDefaultDisplay());
        display.setRealWidth(1920);
        display.setRealHeight(1080);
        UhdHelper.setDefaultModeSize(new Mode(0, 3840, 2160, 60f));

        UhdHelper.resetDefaultModeSize();
        // The window asking for a mode, for the next to be asked for instead (see updatePreferredDisplayModeId)
        UhdHelper.pinPreferredDisplayModeId(mWindow, UHD_60);
        UhdHelper.updatePreferredDisplayModeId(mWindow, UHD_24);

        assertEquals(UHD_24, mWindow.getAttributes().preferredDisplayModeId);

        assertEquals("the UI's size again: 4K isn't the display's", 0f, mWindow.getAttributes().preferredRefreshRate, 0);
    }

    /**
     * The display's modes, a change of it once it's read (see ShadowDisplayManager#setSupportedModes)
     */
    private static void listModes() throws Exception {
        ShadowDisplayManager.setSupportedModes(Display.DEFAULT_DISPLAY, mode(0, 3840, 2160, 60f), mode(UHD_60, 3840, 2160, 60f),
                mode(UHD_24, 3840, 2160, 24f), mode(FHD_24, 1920, 1080, 24f));
    }

    private static void fireTv() {
        ShadowBuild.setModel("AFTKA");
        ShadowBuild.setManufacturer("Amazon");
    }

    private static void idle(long ms) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
    }

    private static ShadowApplication.Wrapper findReceiver(String action) {
        for (ShadowApplication.Wrapper wrapper : shadowOf((Application) RuntimeEnvironment.getApplication()).getRegisteredReceivers()) {
            if (wrapper.intentFilter.hasAction(action)) {
                return wrapper;
            }
        }

        return null;
    }

    private static boolean isSent(String action) {
        return countSent(action) > 0;
    }

    private static int countSent(String action) {
        int count = 0;

        for (Intent intent : shadowOf((Application) RuntimeEnvironment.getApplication()).getBroadcastIntents()) {
            if (action.equals(intent.getAction())) {
                count++;
            }
        }

        return count;
    }

    private static void clearBroadcasts() {
        shadowOf((Application) RuntimeEnvironment.getApplication()).clearBroadcastIntents();
    }

    private static Display.Mode mode(int id, int width, int height, float refreshRate) throws Exception {
        Constructor<Display.Mode> constructor = Display.Mode.class.getDeclaredConstructor(int.class, int.class, int.class, float.class);
        constructor.setAccessible(true);
        return constructor.newInstance(id, width, height, refreshRate);
    }
}
