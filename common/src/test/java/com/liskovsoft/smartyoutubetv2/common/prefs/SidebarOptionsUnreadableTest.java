package com.liskovsoft.smartyoutubetv2.common.prefs;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.prefs.SharedPreferencesBase;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.service.SidebarService;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.service.SidebarServiceTesting;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.MainUISettingsPresenter;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The options of the sidebar (Allow moving Settings, Keep the icons in place) there, but not to be read at the start
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SidebarOptionsUnreadableTest {
    private static final String OPTIONS = AppPrefs.SIDEBAR_OPTIONS_DATA;
    private final AppPrefs mPrefs = AppPrefs.instance(RuntimeEnvironment.getApplication());
    private List<Integer> mOrder;

    /**
     * Both on, Settings put first
     */
    @Before
    public void setUp() {
        clear();
        service().setSettingsMovable(true);
        service().setIconsKept(true);
        service().setPinnedItemsOrder(Arrays.asList(section(MediaGroup.TYPE_SETTINGS), section(MediaGroup.TYPE_HISTORY)));
        mOrder = order();
        assertEquals(MediaGroup.TYPE_SETTINGS, (int) mOrder.get(0));
        SidebarServiceTesting.reset();
        TestAccounts.makeUnreadable(mPrefs, OPTIONS);
    }

    @After
    public void tearDown() {
        Utils.sHandler.removeCallbacksAndMessages(null);
        clear();
    }

    private void clear() {
        SidebarServiceTesting.reset();
        mPrefs.onAccountChanged(null);
        TestAccounts.clearSaved(mPrefs, OPTIONS);
        TestAccounts.clearSaved(mPrefs, AppPrefs.SIDEBAR_DATA);
    }

    @Test
    public void readAgain_anotherSaveKeepsAll() {
        assertEquals(mOrder, order());
        makeReadable();

        service().setBootSectionId(MediaGroup.TYPE_HISTORY);

        assertTrue(service().isSettingsMovable());
        assertRestarted(true, true, mOrder);
        assertEquals(MediaGroup.TYPE_HISTORY, service().getBootSectionId());
    }

    @Test
    public void stillUnreadable_anotherSaveKeepsAll() {
        service().setBootSectionId(MediaGroup.TYPE_HISTORY);
        TestAccounts.assertNotSaved(mPrefs, OPTIONS);
        makeReadable();

        assertRestarted(true, true, mOrder);
        assertEquals(MediaGroup.TYPE_HISTORY, service().getBootSectionId());
    }

    /**
     * Each of them as the first one used
     */
    @Test
    public void readAgain_usedAsSaved() {
        assertFalse(service().isIconsKept());
        makeReadable();
        assertTrue(service().isIconsKept());
        assertTrue(service().isSettingsMovable());

        SidebarServiceTesting.reset();
        TestAccounts.makeUnreadable(mPrefs, OPTIONS);
        assertFalse(service().isSettingsMovable());
        makeReadable();
        assertTrue(service().isSettingsMovable());
        assertTrue(service().isIconsKept());
    }

    @Test
    public void readAgain_theChangedOneIsUsedAsChanged() {
        service().setIconsKept(true);
        service().setIconsKept(false);
        makeReadable();

        assertFalse(service().isIconsKept());
        assertTrue(service().isSettingsMovable());
        mPrefs.persistPendingData();
        assertRestarted(true, false, mOrder);
    }

    /**
     * One changed meanwhile: kept over a sync and the account picked again, and saved with the other one as it was
     */
    @Test
    public void changedIconsKept_theOtherAsSaved() {
        service().setIconsKept(false);
        TestAccounts.assertNotSaved(mPrefs, OPTIONS);
        service().onProfileDataSynced(Collections.singleton(AppPrefs.SIDEBAR_DATA));
        mPrefs.onAccountChanged(null);
        makeReadable();
        mPrefs.persistPendingData();

        assertRestarted(true, false, mOrder);
    }

    /**
     * Turned off by the user: last at once, as when the option can be read
     */
    @Test
    public void changedMovable_settingsLast() {
        service().setSettingsMovable(true);
        service().setSettingsMovable(false);
        List<Integer> expected = new ArrayList<>(mOrder);
        expected.add(expected.remove(0));
        assertEquals(expected, order());
        makeReadable();
        mPrefs.onAccountChanged(null);

        assertRestarted(false, true, expected);
    }

    /**
     * Another account: not the changes of the one before
     */
    @Test
    public void changed_notAnotherAccounts() {
        service().setIconsKept(true);
        service().setSettingsMovable(true);
        mPrefs.onAccountChanged(TestAccounts.FIRST);

        assertFalse(service().isIconsKept());
        assertFalse(service().isSettingsMovable());
        List<Integer> order = order();
        assertEquals(MediaGroup.TYPE_SETTINGS, (int) order.get(order.size() - 1));
    }

    /**
     * Read again as the order list opens: Settings is in it
     */
    @Test
    public void reordered_readBeforeTheListOpens() {
        assertEquals(mOrder, order());
        makeReadable();
        OptionCategory list = openOrderList();
        assertEquals(mOrder.size(), list.options.size());

        swap(list, 1, 2);

        Collections.swap(mOrder, 1, 2);
        assertRestarted(true, true, mOrder);
    }

    /**
     * Read again only at the first move: Settings isn't in the list, for the moves after it too
     */
    @Test
    public void reordered_readAfterTheListOpens() {
        OptionCategory list = openOrderList();
        assertEquals(mOrder.size() - 1, list.options.size());
        makeReadable();

        swap(list, 0, 1);
        swap(list, 1, 2);

        Collections.swap(mOrder, 1, 2);
        Collections.swap(mOrder, 2, 3);
        assertRestarted(true, true, mOrder);
    }

    @Test
    public void reordered_stillUnreadable() {
        swap(openOrderList(), 0, 1);
        TestAccounts.assertNotSaved(mPrefs, OPTIONS);
        makeReadable();

        Collections.swap(mOrder, 1, 2);
        assertRestarted(true, true, mOrder);
    }

    /**
     * Read again as not to be moved: last
     */
    @Test
    public void reordered_notMovable_settingsLast() {
        OptionCategory list = openOrderList();
        TestAccounts.makeReadable(mPrefs, OPTIONS, Helpers.mergeData(false, true));

        swap(list, 0, 1);

        Collections.swap(mOrder, 1, 2);
        mOrder.add(mOrder.remove(0));
        assertRestarted(false, true, mOrder);
    }

    /**
     * The list Sidebar order shows
     */
    private static OptionCategory openOrderList() {
        List<OptionCategory> rows = new ArrayList<>();
        MainUISettingsPresenter.instance(RuntimeEnvironment.getApplication()).appendSidebarRows(rows::add);
        String title = RuntimeEnvironment.getApplication().getString(R.string.sidebar_order);

        for (OptionCategory row : rows) {
            if (title.contentEquals(row.options.get(0).getTitle())) {
                List<OptionCategory> order = new ArrayList<>();
                row.options.get(0).getPanel().appendRows(order::add);
                return order.get(0);
            }
        }

        throw new AssertionError("No order list");
    }

    /**
     * As the list tells of a move: all it shows, in the new order
     */
    private static void swap(OptionCategory list, int from, int to) {
        Collections.swap(list.options, from, to);
        list.onReorder.onReorder(new ArrayList<OptionItem>(list.options));
    }

    private void makeReadable() {
        TestAccounts.makeReadable(mPrefs, OPTIONS, Helpers.mergeData(true, true));
    }

    private void assertRestarted(boolean isMovable, boolean isIconsKept, List<Integer> order) {
        SharedPreferencesBase.awaitWrites();
        SidebarServiceTesting.reset();
        assertEquals(isMovable, service().isSettingsMovable());
        assertEquals(isIconsKept, service().isIconsKept());
        assertEquals(order, order());
    }

    private static List<Integer> order() {
        List<Integer> result = new ArrayList<>();

        for (Video item : service().getPinnedItems()) {
            result.add(item.sectionId);
        }

        return result;
    }

    private static Video section(int sectionId) {
        Video item = new Video();
        item.sectionId = sectionId;
        return item;
    }

    private static SidebarService service() {
        return SidebarService.instance(RuntimeEnvironment.getApplication());
    }
}
