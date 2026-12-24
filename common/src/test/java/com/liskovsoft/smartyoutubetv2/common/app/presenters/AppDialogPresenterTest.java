package com.liskovsoft.smartyoutubetv2.common.app.presenters;

import android.app.Activity;
import android.content.Context;
import android.view.View;

import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.views.AppDialogView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class AppDialogPresenterTest {
    public static class HostActivity extends Activity {}

    /**
     * A dialog's view that isn't a fragment, as the page of the modern skins (see ModernDialogPageView)
     */
    private static class DialogView extends View implements AppDialogView {
        private final boolean mIsPage;
        boolean shown = true;
        boolean paused;

        DialogView(Context context, boolean isPage) {
            super(context);
            mIsPage = isPage;
        }

        @Override
        public void show(List<OptionCategory> categories, CharSequence title, boolean isExpandable, boolean isTransparent, boolean isOverlay, int id) {
        }

        @Override
        public void finish() {
        }

        @Override
        public void goBack() {
        }

        @Override
        public void clearBackstack() {
        }

        @Override
        public boolean canGoBack() {
            return false;
        }

        @Override
        public boolean isShown() {
            return shown;
        }

        @Override
        public boolean isTransparent() {
            return false;
        }

        @Override
        public boolean isOverlay() {
            return false;
        }

        @Override
        public boolean isPaused() {
            return paused;
        }

        @Override
        public boolean isPage() {
            return mIsPage;
        }

        @Override
        public int getViewId() {
            return 0;
        }

        @Override
        public void refreshStates() {
        }
    }

    private AppDialogPresenter mPresenter;

    @Before
    public void setUp() {
        mPresenter = new AppDialogPresenter(RuntimeEnvironment.getApplication());
    }

    /**
     * Back from the notes of a release: its row has the focus in the list opened again
     */
    @Test
    public void focusedItem_ofTheDialogShown() {
        OptionItem first = UiOptionItem.from("32.68.3", option -> {});
        OptionItem opened = UiOptionItem.from("32.68.1", option -> {});

        mPresenter.appendSingleButton(first);
        mPresenter.appendSingleButton(opened);
        mPresenter.setFocusedItem(opened);
        mPresenter.showDialog("Release notes");

        assertSame(opened, mPresenter.getFocusedItem());
    }

    /**
     * Of one dialog only: the next one opens on its first row
     */
    @Test
    public void focusedItem_notKeptForTheNextDialog() {
        OptionItem opened = UiOptionItem.from("32.68.1", option -> {});

        mPresenter.appendSingleButton(opened);
        mPresenter.setFocusedItem(opened);
        mPresenter.showDialog("Release notes");

        mPresenter.appendSingleButton(UiOptionItem.from("Check for updates", option -> {}));
        mPresenter.showDialog("Updates");

        assertNull(mPresenter.getFocusedItem());
    }

    /**
     * Closed: the item isn't held (its callback can hold an activity)
     */
    @Test
    public void focusedItem_clearedWhenTheDialogCloses() {
        OptionItem opened = UiOptionItem.from("32.68.1", option -> {});

        mPresenter.appendSingleButton(opened);
        mPresenter.setFocusedItem(opened);
        mPresenter.showDialog("Release notes");
        mPresenter.onFinish();

        assertNull(mPresenter.getFocusedItem());
    }

    @Test
    public void focusedItem_noneByDefault() {
        mPresenter.appendSingleButton(UiOptionItem.from("Check for updates", option -> {}));
        mPresenter.showDialog("Updates");

        assertNull(mPresenter.getFocusedItem());
    }

    /**
     * The Debugging panel built again after a submission: in place of the one shown
     */
    @Test
    public void replace_ofTheDialogShown() {
        mPresenter.appendSingleButton(UiOptionItem.from("Submit data", option -> {}));
        mPresenter.enableReplace(true);
        mPresenter.showDialog("Debugging");

        assertTrue(mPresenter.isReplaceEnabled());
    }

    /**
     * Of one dialog only: the QR code opened next is over the panel
     */
    @Test
    public void replace_notKeptForTheNextDialog() {
        mPresenter.appendSingleButton(UiOptionItem.from("Submit data", option -> {}));
        mPresenter.enableReplace(true);
        mPresenter.showDialog("Debugging");

        mPresenter.appendQrCode("Submitted", "https://github.com");
        mPresenter.showDialog("Submit data");

        assertFalse(mPresenter.isReplaceEnabled());
    }

    @Test
    public void replace_offByDefault() {
        mPresenter.appendSingleButton(UiOptionItem.from("Check for updates", option -> {}));
        mPresenter.showDialog("Updates");

        assertFalse(mPresenter.isReplaceEnabled());
    }

    /**
     * Updates, opened again as a page after the notes of a release: the list of the releases shown in it isn't asked as one
     */
    @Test
    public void page_ofTheDialogShown_notKeptForTheNext() {
        mPresenter.appendSingleButton(UiOptionItem.from("Release notes", option -> {}));
        mPresenter.enablePage(true);
        mPresenter.showDialog("Updates");
        assertTrue(mPresenter.isPageEnabled());

        mPresenter.appendSingleButton(UiOptionItem.from("32.80.9.1", option -> {}));
        mPresenter.showDialog("Release notes");
        assertFalse(mPresenter.isPageEnabled());
    }

    @Test
    public void page_offByDefault() {
        mPresenter.appendSingleButton(UiOptionItem.from("Check for updates", option -> {}));
        mPresenter.showDialog("Updates");

        assertFalse(mPresenter.isPageEnabled());
        // No view yet
        assertFalse(mPresenter.isPage());
    }

    /**
     * Not built: the next dialog isn't a page for it (e.g. a panel that failed while the settings search looked it through)
     */
    @Test
    public void page_forgottenWithThePendingDialog() {
        mPresenter.enablePage(true);
        mPresenter.clearPending();

        mPresenter.appendSingleButton(UiOptionItem.from("Check for updates", option -> {}));
        mPresenter.showDialog("Updates");

        assertFalse(mPresenter.isPageEnabled());
    }

    /**
     * A page is a view, not a fragment: it's shown while it says so and its screen isn't paused. The releases of Release notes,
     * loaded later than a second after Updates opened as a page, were dropped: no dialog was shown to open them over.
     */
    @Test
    public void dialogShown_whileAPageIsShown() {
        DialogView page = new DialogView(Robolectric.buildActivity(HostActivity.class).setup().get(), true);
        mPresenter.setView(page);

        assertTrue(mPresenter.isPage());
        assertTrue(mPresenter.isDialogShown());

        // Under another screen
        page.paused = true;
        assertFalse(mPresenter.isDialogShown());

        page.paused = false;
        page.shown = false;
        assertFalse(mPresenter.isDialogShown());
    }

    /**
     * Its screen closed (e.g. as the notes of a release opened over it): no dialog to open a list over
     */
    @Test
    public void dialogShown_notOnceThePageIsClosed() {
        HostActivity activity = Robolectric.buildActivity(HostActivity.class).setup().get();
        mPresenter.setView(new DialogView(activity, true));
        assertTrue(mPresenter.isDialogShown());

        activity.finish();

        assertFalse(mPresenter.isDialogShown());
        assertFalse(mPresenter.isPage());
    }

    /**
     * Only a page says so itself: a side panel is a fragment, told by its lifecycle (see ViewManager.isVisible)
     */
    @Test
    public void dialogShown_notByAViewThatIsNoPage() {
        DialogView view = new DialogView(Robolectric.buildActivity(HostActivity.class).setup().get(), false);
        mPresenter.setView(view);

        assertFalse(mPresenter.isPage());
        assertFalse(mPresenter.isDialogShown());
    }

    /**
     * Misc options, opened from its card: the card's action builds it again while it's shown
     */
    @Test
    public void rebuild_ofTheDialogShown_notKeptForTheNext() {
        Runnable rebuild = () -> {};
        mPresenter.setRebuild(rebuild);
        mPresenter.appendCheckedCategory("Misc options", new ArrayList<>(Arrays.asList(UiOptionItem.from("Loop Shorts", option -> {}, true))));
        mPresenter.showDialog("Misc options");
        assertSame(rebuild, mPresenter.getRebuild());

        // A dialog opened from inside it isn't its card's
        mPresenter.appendSingleButton(UiOptionItem.from("Reset", option -> {}));
        mPresenter.showDialog("Reset");
        assertNull(mPresenter.getRebuild());

        mPresenter.onFinish();
        assertNull(mPresenter.getRebuild());
    }

    /**
     * Shown later than its card's action returns (e.g. Android channels, after the playlists came): the dialog sets its rebuild
     * itself. Built again unseen, it sets it again: the shown dialog keeps it, and the next dialog isn't given it.
     */
    @Test
    public void rebuild_setByTheDialogItself() {
        Runnable[] build = new Runnable[1];
        boolean[] checked = {false};
        build[0] = () -> {
            mPresenter.appendCheckedCategory("Android channels", new ArrayList<>(Arrays.asList(UiOptionItem.from("Liked videos", option -> {}, checked[0]))));
            mPresenter.setRebuild(build[0]);
            mPresenter.showDialog("Android channels");
        };
        build[0].run();
        assertSame(build[0], mPresenter.getRebuild());

        checked[0] = true;
        List<OptionCategory> built = mPresenter.buildUnseen(mPresenter.getRebuild());
        assertTrue(built.get(0).options.get(0).isSelected());
        assertSame(build[0], mPresenter.getRebuild());

        mPresenter.appendSingleButton(UiOptionItem.from("Next", option -> {}));
        mPresenter.showDialog("Next");
        assertNull(mPresenter.getRebuild());
    }

    /**
     * Built again unseen: its rows come back, the dialog shown and its callbacks stay as they are
     */
    @Test
    public void buildUnseen_keepsTheDialogShown() {
        int[] finished = {0};
        List<OptionItem> shown = new ArrayList<>(Arrays.asList(UiOptionItem.from("Loop Shorts", option -> {}, false)));
        mPresenter.appendCheckedCategory("Misc options", shown);
        mPresenter.showDialog("Misc options");

        List<OptionCategory> built = mPresenter.buildUnseen(() -> {
            mPresenter.appendCheckedCategory("Misc options", new ArrayList<>(Arrays.asList(UiOptionItem.from("Loop Shorts", option -> {}, true))));
            mPresenter.showDialog("Misc options", () -> finished[0]++);
        });

        assertEquals(1, built.size());
        assertTrue(built.get(0).options.get(0).isSelected());
        assertSame(shown, mPresenter.getCategories().get(0).options);

        // The next dialog starts empty, and the unseen one's onFinish isn't the shown one's
        mPresenter.appendSingleButton(UiOptionItem.from("Next", option -> {}));
        mPresenter.showDialog("Next");
        assertEquals(1, mPresenter.getCategories().size());
        mPresenter.onFinish();
        assertEquals(0, finished[0]);
    }

    /**
     * Loop Shorts turned on by another device: the shown row takes it, its callback isn't called (nothing is saved again)
     */
    @Test
    public void copyStates_takesTheNewStatesOfTheSameRows() {
        int[] calls = {0};
        OptionItem loop = UiOptionItem.from("Loop Shorts", option -> calls[0]++, false);
        OptionItem live = UiOptionItem.from("Remember live position", option -> calls[0]++, true);
        List<OptionCategory> shown = Collections.singletonList(OptionCategory.checkedList("Misc options", Arrays.asList(loop, live)));
        List<OptionCategory> built = Collections.singletonList(OptionCategory.checkedList("Misc options", Arrays.asList(
                UiOptionItem.from("Loop Shorts", option -> {}, true), UiOptionItem.from("Remember live position", option -> {}, true))));

        assertTrue(AppDialogPresenter.copyStates(built, shown));
        assertTrue(loop.isSelected());
        assertTrue(live.isSelected());
        assertEquals(0, calls[0]);
        assertFalse(AppDialogPresenter.copyStates(built, shown));
    }

    /**
     * Rows that aren't the same (another title, another count) keep their states
     */
    @Test
    public void copyStates_leavesOtherRows() {
        OptionItem loop = UiOptionItem.from("Loop Shorts", option -> {}, false);
        List<OptionCategory> shown = Collections.singletonList(OptionCategory.checkedList("Misc options", Collections.singletonList(loop)));

        assertFalse(AppDialogPresenter.copyStates(Collections.singletonList(OptionCategory.checkedList("Misc options",
                Collections.singletonList(UiOptionItem.from("Skip Shorts", option -> {}, true)))), shown));
        assertFalse(AppDialogPresenter.copyStates(Collections.singletonList(OptionCategory.checkedList("Other",
                Collections.singletonList(UiOptionItem.from("Loop Shorts", option -> {}, true)))), shown));
        assertFalse(AppDialogPresenter.copyStates(Collections.singletonList(OptionCategory.checkedList("Misc options",
                Arrays.asList(UiOptionItem.from("Loop Shorts", option -> {}, true), UiOptionItem.from("New", option -> {}, true)))), shown));
        assertFalse(loop.isSelected());
    }
}
