package com.liskovsoft.smartyoutubetv2.common.autoframerate.internal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.view.Display;
import android.view.Window;
import android.view.WindowManager;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowDisplay;
import org.robolectric.shadows.ShadowDisplayManager;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;

/**
 * The refresh rate that stands for the video's mode while Android 14 ignores the mode (see UhdHelper#syncPreferredRefreshRate)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class UhdHelperRefreshRateTest {
    private static final int UHD_60 = 1;
    private static final int UHD_24 = 2;
    private static final int FHD_24 = 3;
    private static final int UHD_23_976 = 4;

    private Window mWindow;

    @Before
    public void setUp() throws Exception {
        ShadowDisplay display = Shadow.extract(ShadowDisplay.getDefaultDisplay());
        display.setRealWidth(3840);
        display.setRealHeight(2160);
        // The display's mode in Robolectric is id 0: listed too, for the display to find it
        ShadowDisplayManager.setSupportedModes(Display.DEFAULT_DISPLAY, mode(0, 3840, 2160, 60f), mode(UHD_60, 3840, 2160, 60f), mode(UHD_24, 3840, 2160, 24f),
                mode(FHD_24, 1920, 1080, 24f), mode(UHD_23_976, 3840, 2160, 24_000f / 1_001f));
        mWindow = Robolectric.buildActivity(Activity.class).setup().get().getWindow();
    }

    @After
    public void tearDown() throws Exception {
        // Not known again (see UhdHelper#setDefaultModeSize)
        for (String name : new String[]{"sDefaultModeWidth", "sDefaultModeHeight"}) {
            Field field = UhdHelper.class.getDeclaredField(name);
            field.setAccessible(true);
            field.setInt(null, 0);
        }
    }

    @Test
    public void aModeOfTheDisplaysSizeIsAskedForByItsRateToo() {
        askFor(UHD_60);

        UhdHelper.updatePreferredDisplayModeId(mWindow, UHD_24);

        assertEquals(UHD_24, mWindow.getAttributes().preferredDisplayModeId);
        assertEquals(24f, mWindow.getAttributes().preferredRefreshRate, 0);
    }

    @Test
    public void anNtscModeIsAskedForByItsExactRate() {
        askFor(UHD_60);

        UhdHelper.updatePreferredDisplayModeId(mWindow, UHD_23_976);

        assertEquals(24_000f / 1_001f, mWindow.getAttributes().preferredRefreshRate, 0);
    }

    @Test
    public void aModeOfAnotherSizeIsNotAskedForByItsRate() {
        // The rate alone would be the display's size at 24 Hz: another resolution while the mode is ignored
        askFor(UHD_60);

        UhdHelper.updatePreferredDisplayModeId(mWindow, FHD_24);

        assertEquals(FHD_24, mWindow.getAttributes().preferredDisplayModeId);
        assertEquals(0f, mWindow.getAttributes().preferredRefreshRate, 0);
    }

    @Test
    public void theRateGoesWithTheModeWhenItsTakenBack() {
        askFor(UHD_60);
        UhdHelper.updatePreferredDisplayModeId(mWindow, UHD_24);

        assertTrue(UhdHelper.clearPreferredDisplayModeId(mWindow));

        assertEquals(0, mWindow.getAttributes().preferredDisplayModeId);
        assertEquals(0f, mWindow.getAttributes().preferredRefreshRate, 0);
    }

    @Test
    public void syncSetsTheRateOfTheModeAskedFor() {
        askFor(UHD_24);

        UhdHelper.syncPreferredRefreshRate(mWindow);

        assertEquals(24f, mWindow.getAttributes().preferredRefreshRate, 0);
    }

    @Test
    public void theSizeOfTheDefaultModeIsTheOneThatCountsNotTheUis() {
        // The UI drawn at 1080p on a display whose default mode is 4K
        ShadowDisplay display = Shadow.extract(ShadowDisplay.getDefaultDisplay());
        display.setRealWidth(1920);
        display.setRealHeight(1080);
        UhdHelper.setDefaultModeSize(new DisplayHolder.Mode(0, 3840, 2160, 60f));
        askFor(UHD_60);

        UhdHelper.updatePreferredDisplayModeId(mWindow, UHD_24);
        assertEquals(24f, mWindow.getAttributes().preferredRefreshRate, 0);

        UhdHelper.updatePreferredDisplayModeId(mWindow, FHD_24);
        assertEquals(0f, mWindow.getAttributes().preferredRefreshRate, 0);
    }

    @Test
    @Config(sdk = 33)
    public void beforeAndroid14TheRateIsLeftAsItWas() {
        askFor(UHD_60);

        UhdHelper.updatePreferredDisplayModeId(mWindow, UHD_24);
        UhdHelper.syncPreferredRefreshRate(mWindow);

        assertEquals(UHD_24, mWindow.getAttributes().preferredDisplayModeId);
        assertEquals(0f, mWindow.getAttributes().preferredRefreshRate, 0);
    }

    private void askFor(int modeId) {
        WindowManager.LayoutParams params = mWindow.getAttributes();
        params.preferredDisplayModeId = modeId;
        mWindow.setAttributes(params);
    }

    private static Display.Mode mode(int id, int width, int height, float refreshRate) throws Exception {
        Constructor<Display.Mode> constructor = Display.Mode.class.getDeclaredConstructor(int.class, int.class, int.class, float.class);
        constructor.setAccessible(true);
        return constructor.newInstance(id, width, height, refreshRate);
    }
}
