package com.liskovsoft.smartyoutubetv2.common.autoframerate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import android.app.Activity;
import android.view.Display;
import android.view.Window;

import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.DisplayHolder.Mode;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowDisplay;
import org.robolectric.shadows.ShadowDisplayManager;

import java.lang.reflect.Constructor;

/**
 * The video's mode kept after the player by the app's other screens (see ModeSyncManager#keepMode)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ModeSyncManagerTest {
    private static final Mode UHD_24 = new Mode(2, 3840, 2160, 24f);

    private ModeSyncManager mManager;
    private Activity mBrowse;
    private Activity mPlayer;

    @Before
    public void setUp() throws Exception {
        ShadowDisplay display = Shadow.extract(ShadowDisplay.getDefaultDisplay());
        display.setRealWidth(3840);
        display.setRealHeight(2160);
        setModes(mode(0, 3840, 2160, 60f), mode(1, 3840, 2160, 60f), mode(2, 3840, 2160, 24f));
        mManager = ModeSyncManager.instance();
        mBrowse = Robolectric.buildActivity(Activity.class).setup().get();
        mPlayer = Robolectric.buildActivity(Activity.class).setup().get();
        mManager.register(mBrowse);
    }

    @After
    public void tearDown() {
        mManager.clearKeptMode();
        mManager.unregister(mBrowse);
    }

    @Test
    public void theOtherScreensAskForTheKeptModeAndItsRate() {
        mManager.keepMode(UHD_24);

        assertEquals(2, mBrowse.getWindow().getAttributes().preferredDisplayModeId);
        assertEquals(24f, mBrowse.getWindow().getAttributes().preferredRefreshRate, 0);
    }

    @Test
    public void thePlayersWindowIsLeftToTheAfr() {
        mManager.keepMode(UHD_24);
        mManager.clearKeptMode();

        assertEquals(0, mPlayer.getWindow().getAttributes().preferredDisplayModeId);
    }

    @Test
    public void clearedTheScreensAskForNoModeAgain() {
        mManager.keepMode(UHD_24);
        mManager.clearKeptMode();

        Window window = mBrowse.getWindow();
        assertEquals(0, window.getAttributes().preferredDisplayModeId);
        assertEquals(0f, window.getAttributes().preferredRefreshRate, 0);
        assertFalse(mManager.isKeepingMode());
    }

    @Test
    public void aScreenOpenedLaterAsksForTheKeptMode() {
        mManager.keepMode(UHD_24);
        Activity search = Robolectric.buildActivity(Activity.class).setup().get();

        mManager.register(search);

        assertEquals(2, search.getWindow().getAttributes().preferredDisplayModeId);
        mManager.unregister(search);
    }

    @Test
    public void theModeIsAskedForByItsIdNow() throws Exception {
        // The display gave its modes other ids (e.g. the HDMI link made again)
        setModes(mode(0, 3840, 2160, 60f), mode(5, 3840, 2160, 60f), mode(9, 3840, 2160, 24f));

        mManager.keepMode(UHD_24);

        assertEquals(9, mBrowse.getWindow().getAttributes().preferredDisplayModeId);
    }

    @Test
    public void aModeNoLongerListedIsntAskedFor() throws Exception {
        setModes(mode(0, 3840, 2160, 60f), mode(1, 3840, 2160, 60f));

        mManager.keepMode(UHD_24);

        assertEquals(0, mBrowse.getWindow().getAttributes().preferredDisplayModeId);
    }

    /**
     * A new player asks for the kept mode till the AFR asks for the video's: it took the display back to the default mode first
     */
    @Test
    public void aNewPlayerStartsOnTheKeptMode() {
        mManager.keepMode(UHD_24);

        mManager.startPlayer(mPlayer);

        assertEquals(2, mPlayer.getWindow().getAttributes().preferredDisplayModeId);
    }

    @Test
    public void aPlayerAskingForAModeIsLeftToTheAfr() {
        mManager.keepMode(UHD_24);
        android.view.WindowManager.LayoutParams params = mPlayer.getWindow().getAttributes();
        params.preferredDisplayModeId = 1;
        mPlayer.getWindow().setAttributes(params);

        mManager.startPlayer(mPlayer);

        assertEquals(1, mPlayer.getWindow().getAttributes().preferredDisplayModeId);
    }

    @Test
    public void aNewPlayerWithNothingKeptAsksForNoMode() {
        mManager.startPlayer(mPlayer);

        assertEquals(0, mPlayer.getWindow().getAttributes().preferredDisplayModeId);
    }

    @Test
    public void aDestroyedScreenIsLetGo() {
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup();
        mManager.register(controller.get());
        controller.destroy();

        mManager.keepMode(UHD_24); // no error
    }

    private static void setModes(Display.Mode... modes) {
        ShadowDisplayManager.setSupportedModes(Display.DEFAULT_DISPLAY, modes);
    }

    private static Display.Mode mode(int id, int width, int height, float refreshRate) throws Exception {
        Constructor<Display.Mode> constructor = Display.Mode.class.getDeclaredConstructor(int.class, int.class, int.class, float.class);
        constructor.setAccessible(true);
        return constructor.newInstance(id, width, height, refreshRate);
    }
}
