package com.liskovsoft.smartyoutubetv2.tv.ui.modern.dialogs;

import android.app.Application;
import android.content.Context;
import android.os.Looper;
import android.view.KeyEvent;

import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.misc.ScreensaverManager;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.util.Arrays;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * Back from a list opened on a settings page (Hybrid and Modern): the page takes the key itself, and it wakes the dimmed screen as any
 * other. The dim stayed over the page under the list, and the second Back, the one that woke it, had left that page too.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w960dp-h540dp-mdpi")
// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ModernDialogBackWakesTest {
    private static final int DIM_TIMEOUT_MS = 5_000;

    private ActivityController<ModernDialogActivity> mController;
    private ModernDialogActivity mActivity;
    private OptionCategory mList;
    private int mTimeoutMs;

    /**
     * A page of two lists, the first one opened on it
     */
    @Before
    public void setUp() {
        GeneralData data = GeneralData.instance(getContext());
        mTimeoutMs = data.getScreensaverTimeoutMs();
        data.setScreensaverTimeoutMs(DIM_TIMEOUT_MS);

        OptionItem choice = UiOptionItem.from("Choice", option -> { }, true);
        mList = OptionCategory.radioList("List", Arrays.asList(choice, UiOptionItem.from("Another choice", option -> { })));
        AppDialogPresenter presenter = AppDialogPresenter.instance(getContext());
        presenter.appendCategory(mList);
        presenter.appendCategory(OptionCategory.radioList("Another list", Arrays.asList(UiOptionItem.from("Its choice", option -> { }))));
        presenter.setFocusedItemMatcher((category, item) -> item == choice);
        presenter.enablePage(true);
        presenter.showDialog("Page");

        mController = Robolectric.buildActivity(ModernDialogActivity.class).setup();
        mActivity = mController.get();
        idle();
        assertTrue("The list is open", presenter.isListShown(mList));
    }

    @After
    public void tearDown() {
        mController.close();
        idle();
        GeneralData.instance(getContext()).setScreensaverTimeoutMs(mTimeoutMs);
    }

    @Test
    public void backFromAListWakesTheScreen() {
        idleFor(DIM_TIMEOUT_MS + 100);
        assertTrue("Idle: dimmed", ScreensaverManager.isDimmed());

        pressBack();

        assertFalse("The list is closed", AppDialogPresenter.instance(getContext()).isListShown(mList));
        assertFalse("The page under it stays", mActivity.isFinishing());
        assertFalse("The first Back wakes the screen", ScreensaverManager.isDimmed());
    }

    /**
     * Not dimmed yet: the timeout starts again, the screen doesn't dim right after the key
     */
    @Test
    public void backFromAListStartsTheTimeoutAgain() {
        idleFor(DIM_TIMEOUT_MS - 1_000);

        pressBack();

        idleFor(DIM_TIMEOUT_MS - 1_000);
        assertFalse("Less than the timeout since the key", ScreensaverManager.isDimmed());

        idleFor(1_100);
        assertTrue("The timeout since the key", ScreensaverManager.isDimmed());
    }

    private void pressBack() {
        mActivity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK));
        mActivity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK));
        idle();
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static void idleFor(long ms) {
        shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS);
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }
}
