package com.liskovsoft.smartyoutubetv2.common.app.presenters.service;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.MainUISettingsPresenter;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SidebarServiceTest {
    @Before
    public void setUp() {
        resetSidebar();
    }

    @After
    public void tearDown() {
        Utils.sHandler.removeCallbacksAndMessages(null);
        SidebarService.resetInstanceForTesting();
        AppPrefs.instance(RuntimeEnvironment.getApplication()).setSidebarData("");
        AppPrefs.instance(RuntimeEnvironment.getApplication()).setProfileData(AppPrefs.SIDEBAR_OPTIONS_DATA, "");
    }

    /**
     * A new sidebar starts with Home: Notifications is after Watch later
     */
    @Test
    public void newSidebarHasNotificationsAfterWatchLater() {
        List<Integer> ids = getSectionIds();

        assertEquals(MediaGroup.TYPE_HOME, (int) ids.get(0));
        assertEquals(ids.indexOf(MediaGroup.TYPE_WATCH_LATER) + 1, ids.indexOf(MediaGroup.TYPE_NOTIFICATIONS));
    }

    /**
     * Put in order without Settings (see MainUISettingsPresenter.showSidebarOrder): the others keep theirs after them, Settings
     * last, and it's kept
     */
    @Test
    public void orderedItemsFirstOthersAfterThemSettingsLast() {
        List<Integer> before = getSectionIds();

        getService().setPinnedItemsOrder(Arrays.asList(section(MediaGroup.TYPE_SUBSCRIPTIONS), section(MediaGroup.TYPE_HISTORY)));

        List<Integer> expected = new ArrayList<>();
        expected.add(MediaGroup.TYPE_SUBSCRIPTIONS);
        expected.add(MediaGroup.TYPE_HISTORY);
        for (int id : before) {
            if (!expected.contains(id)) {
                expected.add(id);
            }
        }

        assertEquals(expected, getSectionIds());
        assertEquals(MediaGroup.TYPE_SETTINGS, (int) expected.get(expected.size() - 1));

        getService().onProfileChanged(); // read again

        assertEquals(expected, getSectionIds());
    }

    /**
     * Put in order with Settings first, and with a section that isn't in the sidebar (disabled while the order was open):
     * Settings stays last, the other isn't added
     */
    @Test
    public void settingsStaysLastAndMissingSectionNotAdded() {
        List<Integer> before = getSectionIds();

        getService().setPinnedItemsOrder(Arrays.asList(section(MediaGroup.TYPE_SETTINGS), section(MediaGroup.TYPE_PLAYBACK_QUEUE)));

        assertEquals(before, getSectionIds());
    }

    /**
     * First section isn't a section, but it's kept like one (not Home, as for a section that isn't there anymore)
     */
    @Test
    public void firstSectionBootKept() {
        getService().setBootSectionId(SidebarService.BOOT_SECTION_FIRST);
        getService().onProfileChanged(); // read again

        assertEquals(SidebarService.BOOT_SECTION_FIRST, getService().getBootSectionId());
    }

    private static Video section(int sectionId) {
        Video item = new Video();
        item.sectionId = sectionId;
        return item;
    }

    /**
     * A subscription group is known by its id, whatever its title (it can be renamed): out of the sidebar once unpinned
     */
    @Test
    public void groupIsPinnedByItsId() {
        getService().addPinnedItem(group("group1", "Climbing"));

        assertTrue(getService().isPinned(group("group1", "Bouldering")));
        assertFalse(getService().isPinned(group("group2", "Climbing")));

        getService().removePinnedItem(group("group1", "Climbing"));

        assertFalse(getService().isPinned(group("group1", "Climbing")));
    }

    /**
     * A pinned group by an id the group had before takes its id now (see ChannelGroupServiceWrapper.normalizeReferences), the boot
     * section with it; two of one group become one; saved
     */
    @Test
    public void pinnedGroupTakesTheGroupsIdNow() {
        getService().addPinnedItem(group("Ab12Cd34Ef56", "Music"));
        getService().addPinnedItem(group("Gh78Ij90Kl12", "Music"));
        getService().addPinnedItem(group("t-1111111111111111", "Climbing"));
        getService().setBootSectionId(group("Ab12Cd34Ef56", "Music").getId());

        int oldSectionId = group("Ab12Cd34Ef56", "Music").getId();
        Map<String, String> ids = new HashMap<>();
        ids.put("Ab12Cd34Ef56", "t-2222222222222222");
        ids.put("Gh78Ij90Kl12", "t-2222222222222222");
        Map<Integer, Integer> sectionIds = getService().normalizeGroupIds(ids::get, id -> null);

        assertEquals(group("t-2222222222222222", "Music").getId(), (int) sectionIds.get(oldSectionId));

        for (int i = 0; i < 2; i++) {
            assertEquals(Arrays.asList("t-1111111111111111", "t-2222222222222222"), getGroupIds());
            assertFalse(getService().isPinned(group("Ab12Cd34Ef56", "Music")));
            assertEquals(group("t-2222222222222222", "Music").getId(), getService().getBootSectionId());

            getService().onProfileChanged(); // read again
        }
    }

    /**
     * Sorted: where a group goes depends on its hash (see SidebarService.addPinnedItem)
     */
    /**
     * A pinned playlist kept on the device by its old random id takes the playlist's id now, as its playlist id and its channel id
     * (see BrowseService2Wrapper.getCachedPlaylists); a YouTube playlist keeps its own
     */
    @Test
    public void pinnedPlaylistTakesThePlaylistsIdNow() {
        getService().addPinnedItem(playlist("Ab12Cd34Ef56", "Climbing"));
        getService().addPinnedItem(playlist("PLyoutubeplaylist", "Music"));
        int oldSectionId = playlist("Ab12Cd34Ef56", "Climbing").getId();

        Map<String, String> ids = new HashMap<>();
        ids.put("Ab12Cd34Ef56", "p-3333333333333333");
        ids.put("PLyoutubeplaylist", "PLyoutubeplaylist");
        Map<Integer, Integer> sectionIds = getService().normalizeGroupIds(id -> null, ids::get);

        assertEquals(Collections.singletonMap(oldSectionId, playlist("p-3333333333333333", "Climbing").getId()), sectionIds);
        assertTrue(getService().isPinned(playlist("p-3333333333333333", "Climbing")));
        assertTrue(getService().isPinned(playlist("PLyoutubeplaylist", "Music")));
        assertFalse(getService().isPinned(playlist("Ab12Cd34Ef56", "Climbing")));

        for (Video item : getService().getPinnedItems()) {
            if ("p-3333333333333333".equals(item.playlistId)) {
                assertEquals("p-3333333333333333", item.channelId);
            }
        }
    }

    private static Video playlist(String playlistId, String title) {
        Video item = new Video();
        item.playlistId = playlistId;
        item.channelId = playlistId;
        item.title = title;
        return item;
    }

    private static List<String> getGroupIds() {
        List<String> result = new ArrayList<>();

        for (Video item : getService().getPinnedItems()) {
            if (item.channelGroupId != null) {
                result.add(item.channelGroupId);
            }
        }

        Collections.sort(result);
        return result;
    }

    private static Video group(String channelGroupId, String title) {
        Video item = new Video();
        item.channelGroupId = channelGroupId;
        item.title = title;
        return item;
    }

    private static List<Integer> getSectionIds() {
        List<Integer> result = new ArrayList<>();

        for (Video item : getService().getPinnedItems()) {
            result.add(item.sectionId);
        }

        return result;
    }

    /**
     * A new sidebar (see SidebarService.initPinnedItems)
     */
    private static void resetSidebar() {
        AppPrefs.instance(RuntimeEnvironment.getApplication()).setSidebarData(""); // not null: it isn't written, the old data stays
        getService().onProfileChanged();
    }

    /**
     * Settings hidden on another device: taken as it is (it used to be shown again at once in memory while the data said hidden,
     * so the open settings showed it shown and a change back here wasn't sent). Shown again at the next start, and saved so.
     */
    @Test
    public void syncedHiddenSettingsKeptUntilTheNextStart() {
        SidebarService service = getService();
        assertTrue(service.isSettingsSectionEnabled());
        service.persistState();
        AppPrefs prefs = AppPrefs.instance(RuntimeEnvironment.getApplication());
        String hidden = prefs.getSidebarData().replaceFirst("%OB%true$", "%OB%false");
        assertTrue(hidden.endsWith("%OB%false"));

        prefs.setSidebarData(hidden);
        service.onProfileDataSynced(Collections.singleton(AppPrefs.SIDEBAR_DATA));
        assertFalse(service.isSettingsSectionEnabled());
        assertTrue(prefs.getSidebarData().endsWith("%OB%false"));
        assertTrue(getSectionIds().contains(MediaGroup.TYPE_SETTINGS));

        // The next start: shown again (prevent Settings lock), the data saying so
        SidebarService.resetInstanceForTesting();
        assertTrue(getService().isSettingsSectionEnabled());
        assertTrue(prefs.getSidebarData().endsWith("%OB%true"));
    }

    /**
     * Settings moved, as the other sections, and kept there: by a restart, a section turned on, an item pinned, and a sync of either
     * data. Turned off: last again.
     */
    @Test
    public void movableSettingsStaysWhereItsPut() {
        getService().setSettingsMovable(true);
        assertSettingsLast(); // till it's moved
        getService().addPinnedItem(group("group1", "Climbing"));
        getService().enableSection(MediaGroup.TYPE_PLAYBACK_QUEUE, true);
        assertSettingsLast();

        getService().setPinnedItemsOrder(Arrays.asList(section(MediaGroup.TYPE_HOME), section(MediaGroup.TYPE_SETTINGS)));
        assertEquals(1, getSectionIds().indexOf(MediaGroup.TYPE_SETTINGS));
        getService().moveSectionDown(MediaGroup.TYPE_SETTINGS);
        assertEquals(2, getSectionIds().indexOf(MediaGroup.TYPE_SETTINGS));

        getService().addPinnedItem(group("group2", "Cooking"));
        getService().enableSection(MediaGroup.TYPE_BLOCKED_CHANNELS, true);
        assertEquals(2, getSectionIds().indexOf(MediaGroup.TYPE_SETTINGS));

        SidebarService.resetInstanceForTesting();
        assertTrue(getService().isSettingsMovable());
        assertEquals(2, getSectionIds().indexOf(MediaGroup.TYPE_SETTINGS));

        // The default order
        getService().sortSectionsByDefault();
        assertSettingsLast();

        getService().moveSectionUp(MediaGroup.TYPE_SETTINGS);
        assertEquals(getSectionIds().size() - 2, getSectionIds().indexOf(MediaGroup.TYPE_SETTINGS));
        getService().setSettingsMovable(false);
        assertSettingsLast();
        getService().onProfileChanged(); // read again
        assertSettingsLast();
    }

    /**
     * The order and the option from another device, together: the order isn't undone
     */
    @Test
    public void syncedMovedSettingsIsKept() {
        AppPrefs prefs = AppPrefs.instance(RuntimeEnvironment.getApplication());
        getService().setSettingsMovable(true);
        getService().setPinnedItemsOrder(Arrays.asList(section(MediaGroup.TYPE_SETTINGS)));
        String moved = prefs.getSidebarData();
        String options = prefs.getProfileData(AppPrefs.SIDEBAR_OPTIONS_DATA);
        getService().setSettingsMovable(false);
        assertSettingsLast();

        prefs.setSidebarData(moved);
        prefs.setProfileData(AppPrefs.SIDEBAR_OPTIONS_DATA, options);
        getService().onProfileDataSynced(new java.util.HashSet<>(Arrays.asList(AppPrefs.SIDEBAR_DATA, AppPrefs.SIDEBAR_OPTIONS_DATA)));

        assertTrue(getService().isSettingsMovable());
        assertEquals(0, getSectionIds().indexOf(MediaGroup.TYPE_SETTINGS));

        // The option alone, off
        prefs.setProfileData(AppPrefs.SIDEBAR_OPTIONS_DATA, "");
        getService().onProfileDataSynced(Collections.singleton(AppPrefs.SIDEBAR_OPTIONS_DATA));
        assertSettingsLast();
    }

    @Test
    public void iconsMoveByDefault_keptOverARestart() {
        assertFalse(getService().isIconsKept());
        assertFalse(getService().isSettingsMovable());
        getService().setIconsKept(true);
        SidebarService.resetInstanceForTesting();
        assertTrue(getService().isIconsKept());
        assertFalse(getService().isSettingsMovable());
    }

    /**
     * In the order of the sidebar once it can be moved, and the icons' switch only in a skin with a rail
     */
    @Test
    public void theSettingsOfTheSidebar() {
        List<OptionCategory> rows = new ArrayList<>();
        MainUISettingsPresenter presenter = MainUISettingsPresenter.instance(RuntimeEnvironment.getApplication());
        presenter.appendSidebarRows(rows::add);
        assertNull(option(rows, R.string.sidebar_icons_kept)); // the classic look

        for (boolean isMovable : new boolean[] {true, false}) {
            option(rows, R.string.sidebar_settings_movable).onSelect(isMovable);
            assertEquals(isMovable, getService().isSettingsMovable());
            List<OptionCategory> order = new ArrayList<>();
            option(rows, R.string.sidebar_order).getPanel().appendRows(order::add);
            assertEquals(isMovable, option(order, R.string.header_settings) != null);
        }
    }

    private static OptionItem option(List<OptionCategory> rows, int titleResId) {
        String title = RuntimeEnvironment.getApplication().getString(titleResId);

        for (OptionCategory row : rows) {
            for (OptionItem item : row.options) {
                if (title.contentEquals(item.getTitle())) {
                    return item;
                }
            }
        }

        return null;
    }

    private static void assertSettingsLast() {
        List<Integer> ids = getSectionIds();
        assertEquals(MediaGroup.TYPE_SETTINGS, (int) ids.get(ids.size() - 1));
    }

    private static SidebarService getService() {
        return SidebarService.instance(RuntimeEnvironment.getApplication());
    }
}
