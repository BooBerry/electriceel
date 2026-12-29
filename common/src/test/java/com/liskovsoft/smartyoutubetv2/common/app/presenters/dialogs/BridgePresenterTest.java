package com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs;

import android.app.Application;

import com.liskovsoft.sharedutils.helpers.Helpers;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Global search is off till Electric Eel has a bridge of its own: SmartTube's isn't installed on the devices it's for either (#268)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class BridgePresenterTest {
    @Before
    public void setUp() {
        setDevice(true);
    }

    @After
    public void tearDown() {
        setDevice(null);
    }

    @Test
    public void noBridgeIsInstalled() {
        Application app = RuntimeEnvironment.getApplication();
        assertTrue(Helpers.isAndroidTVLauncher(app));
        assertTrue(Helpers.isAmazonFireTVDevice());

        assertFalse(ATVBridgePresenter.instance(app).checkLauncher());
        assertFalse(AmazonBridgePresenter.instance(app).checkLauncher());
    }

    /**
     * @param isSupported one a bridge is for, null to look at the device again
     */
    private static void setDevice(Boolean isSupported) {
        ReflectionHelpers.setStaticField(Helpers.class, "sIsAndroidTVLauncher", isSupported);
        ReflectionHelpers.setStaticField(Helpers.class, "sIsAmazonFireTVDevice", isSupported);
    }
}
