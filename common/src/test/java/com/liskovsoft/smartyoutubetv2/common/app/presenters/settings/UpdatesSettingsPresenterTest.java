package com.liskovsoft.smartyoutubetv2.common.app.presenters.settings;

import android.content.Context;
import android.text.TextUtils;

import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.BusyState;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;

/**
 * Settings - Updates: the row of Release notes shows a spinner while its releases load, as the row of Check for updates does
 * while it checks
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class UpdatesSettingsPresenterTest {
    @After
    public void tearDown() {
        // The panel closed: nothing of it is left for the next test (the presenter is one for all)
        AppDialogPresenter.instance(getContext()).onFinish();
    }

    /**
     * No spinner while nothing loads. Its state is the same for every panel: one opened again while the releases load shows it too.
     */
    @Test
    public void releaseNotes_hasTheSpinnerOfItsReleases_offWhileNothingLoads() {
        UpdatesSettingsPresenter.instance(getContext()).show();
        BusyState busy = releaseNotes().getBusyState();

        assertNotNull("Release notes has a spinner", busy);
        assertFalse("Nothing loads", busy.isBusy());

        UpdatesSettingsPresenter.instance(getContext()).show();

        assertSame("The same for the panel opened again", busy, releaseNotes().getBusyState());
    }

    /**
     * The panel closed while the releases load (they're cancelled then): the spinner isn't left on for the panel opened next
     */
    @Test
    public void releaseNotes_spinnerIsOffOnceThePanelCloses() {
        UpdatesSettingsPresenter.instance(getContext()).show();
        BusyState busy = releaseNotes().getBusyState();
        // As while the releases load
        busy.setBusy(true);

        AppDialogPresenter.instance(getContext()).onFinish();

        assertFalse(busy.isBusy());
    }

    /**
     * The row of the panel shown
     */
    private static OptionItem releaseNotes() {
        String title = getContext().getString(R.string.release_notes);
        OptionItem item = AppDialogPresenter.findItem(AppDialogPresenter.instance(getContext()).getCategories(),
                (category, option) -> TextUtils.equals(title, option.getTitle()));

        assertNotNull(title, item);

        return item;
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }
}
