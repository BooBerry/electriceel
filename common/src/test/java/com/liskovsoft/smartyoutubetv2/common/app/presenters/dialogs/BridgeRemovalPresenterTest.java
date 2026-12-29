package com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs;

import android.app.Activity;
import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;

import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.robolectric.Shadows.shadowOf;

/**
 * SmartTube's bridge, installed by "Enable global search" before it was off, is offered to be uninstalled when nothing it opens is
 * there (#268)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class BridgeRemovalPresenterTest {
    private static final String YOUTUBE_ATV = "com.google.android.youtube.tv";
    private static final String YOUTUBE_AMAZON = "com.amazon.firetv.youtube";
    private Application mApp;

    public static class HostActivity extends Activity {}

    @Before
    public void setUp() {
        mApp = RuntimeEnvironment.getApplication();
        AppDialogPresenter.instance(mApp).onViewDestroyed(); // The dialog of the test before
    }

    @Test
    public void theBridgeIsFoundUnderEitherName() {
        assertNull(BridgeRemovalPresenter.findUselessBridge(mApp));

        install(YOUTUBE_AMAZON, BridgeRemovalPresenter.BRIDGE_ACTIVITY);
        assertEquals(YOUTUBE_AMAZON, BridgeRemovalPresenter.findUselessBridge(mApp));

        install(YOUTUBE_ATV, BridgeRemovalPresenter.BRIDGE_ACTIVITY);
        assertEquals(YOUTUBE_ATV, BridgeRemovalPresenter.findUselessBridge(mApp));
    }

    /**
     * It has the bridge's package name
     */
    @Test
    public void theYouTubeAppIsNotTheBridge() {
        install(YOUTUBE_ATV, "com.google.android.apps.youtube.tv.activity.ShellActivity");

        assertNull(BridgeRemovalPresenter.findUselessBridge(mApp));
    }

    @Test
    public void aBridgeThatOpensSmartTubeStays() {
        install(YOUTUBE_ATV, BridgeRemovalPresenter.BRIDGE_ACTIVITY);
        install("org.smarttube.stable", BridgeRemovalPresenter.SMARTTUBE_ACTIVITY);

        assertNull(BridgeRemovalPresenter.findUselessBridge(mApp));
    }

    @Test
    public void theDialogUninstallsItAndCanBeTurnedOff() {
        Activity activity = Robolectric.buildActivity(HostActivity.class).create().start().resume().get();

        BridgeRemovalPresenter.instance(activity).show(activity, YOUTUBE_ATV);

        AppDialogPresenter dialog = AppDialogPresenter.instance(activity);
        shadowOf(activity).clearNextStartedActivities();
        dialog.getCategories().get(0).options.get(0).onSelect(true);

        Intent uninstall = shadowOf(activity).getNextStartedActivity();
        assertEquals(Intent.ACTION_UNINSTALL_PACKAGE, uninstall.getAction());
        assertEquals("package:" + YOUTUBE_ATV, uninstall.getDataString());

        dialog.getCategories().get(1).options.get(0).onSelect(false);

        assertFalse(GeneralData.instance(mApp).isBridgeCheckEnabled());
    }

    private void install(String packageName, String activity) {
        shadowOf(mApp.getPackageManager()).addActivityIfNotPresent(new ComponentName(packageName, activity));
    }
}
