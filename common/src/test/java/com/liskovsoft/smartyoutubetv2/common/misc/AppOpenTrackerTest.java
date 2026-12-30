package com.liskovsoft.smartyoutubetv2.common.misc;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;

import com.liskovsoft.smartyoutubetv2.common.app.views.AppDialogView;
import com.liskovsoft.smartyoutubetv2.common.app.views.SplashView;
import com.liskovsoft.smartyoutubetv2.common.app.views.ViewManager;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The screen the app is opened on is told from one gone back to: Home was loaded again, from its top, after every video (#286). The
 * calls are in Android's order: the screen left pauses, the next one starts and resumes, and the one left stops.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class AppOpenTrackerTest {
    public static class HomeActivity extends Activity {}

    public static class PlayerActivity extends Activity {}

    public static class DialogActivity extends Activity {}

    public static class SplashScreenActivity extends Activity implements SplashView {
        @Override
        public Intent getNewIntent() {
            return getIntent();
        }

        @Override
        public void finishView() {
            finish();
        }
    }

    private Application mApp;

    @Before
    public void setUp() {
        mApp = RuntimeEnvironment.getApplication();
        AppOpenTracker.resetForTesting();
        AppOpenTracker.init(mApp);
        ViewManager.instance(mApp).register(AppDialogView.class, DialogActivity.class);
    }

    @After
    public void tearDown() {
        ViewManager.instance(mApp).unregister(AppDialogView.class);
        AppOpenTracker.resetForTesting();
    }

    @Test
    public void openedFromTheLauncher() {
        openHomeFromLauncher();

        assertTrue(AppOpenTracker.isJustOpened());
    }

    @Test
    public void goneBackToFromThePlayerIsntOpened() {
        ActivityController<HomeActivity> home = openHomeFromLauncher();

        ActivityController<PlayerActivity> player = Robolectric.buildActivity(PlayerActivity.class).create();
        home.pause();
        player.start().resume();
        home.stop();
        assertFalse(AppOpenTracker.isJustOpened());

        player.pause();
        home.restart().resume();
        assertFalse(AppOpenTracker.isJustOpened());
        player.stop();
        assertFalse(AppOpenTracker.isJustOpened());
    }

    @Test
    public void leftAndOpenedAgain() {
        ActivityController<HomeActivity> home = openHomeFromLauncher();

        home.pause().stop();
        assertFalse(AppOpenTracker.isJustOpened());

        home.restart().resume();
        assertTrue(AppOpenTracker.isJustOpened());
    }

    @Test
    public void theAppLeftAndOpenedAgainOnThePlayerIsntOpenedOnHome() {
        ActivityController<HomeActivity> home = openHomeFromLauncher();
        ActivityController<PlayerActivity> player = Robolectric.buildActivity(PlayerActivity.class).create();
        home.pause();
        player.start().resume();
        home.stop();

        player.pause().stop();
        player.restart().resume();
        assertTrue(AppOpenTracker.isJustOpened());

        player.pause();
        home.restart().resume();
        assertFalse(AppOpenTracker.isJustOpened());
    }

    @Test
    public void aDialogClosedOverItIsntOpened() {
        ActivityController<HomeActivity> home = openHomeFromLauncher();
        ActivityController<DialogActivity> dialog = Robolectric.buildActivity(DialogActivity.class).create();

        // Seen through the dialog: it doesn't stop
        home.pause();
        dialog.start().resume();
        dialog.pause();
        home.resume();

        assertFalse(AppOpenTracker.isJustOpened());
    }

    @Test
    public void openedThroughADialog() {
        ActivityController<SplashScreenActivity> splash = Robolectric.buildActivity(SplashScreenActivity.class).create().start().resume();
        ActivityController<DialogActivity> dialog = Robolectric.buildActivity(DialogActivity.class).create();
        splash.pause();
        dialog.start().resume();

        ActivityController<HomeActivity> home = Robolectric.buildActivity(HomeActivity.class).create();
        dialog.pause();
        home.start().resume();

        assertTrue(AppOpenTracker.isJustOpened());
    }

    /**
     * The splash screen starts Home, and stops after it: not one of the app's screens
     */
    private static ActivityController<HomeActivity> openHomeFromLauncher() {
        ActivityController<SplashScreenActivity> splash = Robolectric.buildActivity(SplashScreenActivity.class).create().start().resume();
        ActivityController<HomeActivity> home = Robolectric.buildActivity(HomeActivity.class).create();

        splash.pause();
        home.start().resume();
        splash.stop();

        return home;
    }
}
