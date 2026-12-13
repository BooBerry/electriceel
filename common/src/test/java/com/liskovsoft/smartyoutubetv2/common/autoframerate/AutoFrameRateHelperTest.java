package com.liskovsoft.smartyoutubetv2.common.autoframerate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.view.Display;

import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.DisplayHolder;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.UhdHelper;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.ExoFormatItem;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadows.ShadowDisplayManager;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;

/**
 * What the controller asks the helper of the display (see AutoFrameRateController#isPlayedEvenly, #getModesSignature)
 */
@RunWith(RobolectricTestRunner.class)
public class AutoFrameRateHelperTest {
    private AutoFrameRateHelper mHelper;

    @Before
    public void setUp() {
        AutoFrameRateHelper.resetInstance();
        mHelper = AutoFrameRateHelper.instance(RuntimeEnvironment.getApplication());
    }

    @After
    public void tearDown() {
        AutoFrameRateHelper.resetInstance();
    }

    @Test
    public void theFpsCorrectionMakes48TheNtscRate() {
        assertEquals(UhdHelper.NTSC_48, AutoFrameRateHelper.getCorrectedFrameRate(48f, true), 0);
        assertEquals(48f, AutoFrameRateHelper.getCorrectedFrameRate(48f, false), 0);
    }

    @Test
    public void aVideoOfTheDisplaysCadenceIsPlayedEvenly() throws Exception {
        display(60f);

        assertTrue("2 refreshes a frame", mHelper.isPlayedEvenly(format(30)));
        assertTrue(mHelper.isPlayedEvenly(format(60)));
        assertFalse("3:2", mHelper.isPlayedEvenly(format(24)));
        assertFalse(mHelper.isPlayedEvenly(null));
    }

    @Test
    public void theFpsCorrectionCountsForTheCadence() throws Exception {
        display(UhdHelper.NTSC_60);

        assertFalse("30 on 59.94 Hz: a frame held a refresh more each 33 s", mHelper.isPlayedEvenly(format(30)));

        mHelper.setFpsCorrectionEnabled(true);

        assertTrue(mHelper.isPlayedEvenly(format(30)));
    }

    @Test
    public void with48FpsCorrectedTheNtscModeIsPlayedEvenly() throws Exception {
        display(UhdHelper.NTSC_48);
        mHelper.setFpsCorrectionEnabled(true);

        assertTrue(mHelper.isPlayedEvenly(format(48)));
    }

    @Test
    public void theModesSignatureIsOfTheModesLastRead() throws Exception {
        assertNull("none read yet", mHelper.getModesSignature());

        display(60f);
        mHelper.isSupported();
        String signature = mHelper.getModesSignature();

        assertNotNull(signature);

        // Another display (e.g. another TV on the HDMI): its modes
        ShadowDisplayManager.setSupportedModes(Display.DEFAULT_DISPLAY, mode(0, 3840, 2160, 60f), mode(1, 3840, 2160, 24f));

        assertEquals("not read again by the checks", signature, mHelper.getModesSignature());

        mHelper.isSupported();

        assertNotEquals(signature, mHelper.getModesSignature());
    }

    @Test
    public void theDefaultModesSizeIsForgottenWithTheInstance() throws Exception {
        UhdHelper.setDefaultModeSize(new DisplayHolder.Mode(0, 3840, 2160, 60f));

        AutoFrameRateHelper.resetInstance();

        Field width = UhdHelper.class.getDeclaredField("sDefaultModeWidth");
        width.setAccessible(true);
        assertEquals(0, width.getInt(null));
    }

    /**
     * The display in a 1080p mode of the rate, id 0 as Robolectric's
     */
    private static void display(float refreshRate) throws Exception {
        ShadowDisplayManager.setSupportedModes(Display.DEFAULT_DISPLAY, mode(0, 1920, 1080, refreshRate));
    }

    private static ExoFormatItem format(int frameRate) {
        return ExoFormatItem.fromVideoSpec("1920,1080," + frameRate + ",avc1", false);
    }

    private static Display.Mode mode(int id, int width, int height, float refreshRate) throws Exception {
        Constructor<Display.Mode> constructor = Display.Mode.class.getDeclaredConstructor(int.class, int.class, int.class, float.class);
        constructor.setAccessible(true);
        return constructor.newInstance(id, width, height, refreshRate);
    }
}
