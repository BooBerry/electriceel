package com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs;

import android.app.Application;

import com.liskovsoft.sharedutils.helpers.Helpers;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Electric Eel's own bridge (#86): each device is offered the one that takes the place of its YouTube app
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class BridgePresenterTest {
    @After
    public void tearDown() {
        setDevice(null, null);
    }

    @Test
    public void anAndroidTVGetsItsBridge() {
        setDevice(true, false);
        Application app = RuntimeEnvironment.getApplication();

        assertTrue(ATVBridgePresenter.instance(app).checkLauncher());
        assertFalse(AmazonBridgePresenter.instance(app).checkLauncher());
    }

    /**
     * With an Android TV launcher installed too (e.g. Projectivy)
     */
    @Test
    public void aFireTVGetsAmazonsOnly() {
        setDevice(true, true);
        Application app = RuntimeEnvironment.getApplication();

        assertFalse(ATVBridgePresenter.instance(app).checkLauncher());
        assertTrue(AmazonBridgePresenter.instance(app).checkLauncher());
    }

    /**
     * Null to look at the device again
     */
    private static void setDevice(Boolean isAndroidTVLauncher, Boolean isFireTV) {
        ReflectionHelpers.setStaticField(Helpers.class, "sIsAndroidTVLauncher", isAndroidTVLauncher);
        ReflectionHelpers.setStaticField(Helpers.class, "sIsAmazonFireTVDevice", isFireTV);
    }
}
