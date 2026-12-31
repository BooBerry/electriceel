package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.app.Application;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.BrowsePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.service.SidebarServiceTesting;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.SearchSettingsPresenter;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.service.YouTubeSignInService;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Search inside the page you're on: the search button, box and mic of History, Subscriptions, Watch later and My videos
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SectionSearchSettingTest {
    private static final int[] SEARCHABLE = {
            MediaGroup.TYPE_HISTORY, MediaGroup.TYPE_SUBSCRIPTIONS, MediaGroup.TYPE_WATCH_LATER, MediaGroup.TYPE_MY_VIDEOS};
    private final Object mAccountManager = ReflectionHelpers.getField(YouTubeSignInService.instance(), "mAccountManager");
    private Object mAccounts;

    @Before
    public void setUp() {
        getPrefs().onAccountChanged(null);
        clearSaved();
        mAccounts = ReflectionHelpers.getField(mAccountManager, "mAccounts");
    }

    @After
    public void tearDown() {
        ReflectionHelpers.setField(mAccountManager, "mAccounts", mAccounts);
        SidebarServiceTesting.reset();
        Utils.sHandler.removeCallbacksAndMessages(null);
        getPrefs().onAccountChanged(null);
        clearSaved();
    }

    @Test
    public void off_searchesYouTubeFromTheTop_theMenuStillThePage() {
        signIn();
        BrowsePresenter browse = BrowsePresenter.instance(context());

        for (int section : SEARCHABLE) {
            assertTrue(browse.isSearchedFromTop(section)); // the default
        }

        assertFalse(browse.isSearchedFromTop(MediaGroup.TYPE_HOME));

        toggle().onSelect(false);

        for (int section : SEARCHABLE) {
            assertFalse(browse.isSearchedFromTop(section));
            assertTrue(browse.isSearchable(section)); // the cards' menu's
        }

        toggle().onSelect(true);
        assertTrue(browse.isSearchedFromTop(MediaGroup.TYPE_HISTORY));
    }

    @Test
    public void signedOut_searchesYouTube() {
        assertFalse(BrowsePresenter.instance(context()).isSearchedFromTop(MediaGroup.TYPE_HISTORY));
    }

    @Test
    public void keptOverARestart_apartFromSmartTubes() {
        getData().setSectionSearchEnabled(false);
        getData().setFocusOnResultsEnabled(false);
        SearchData.resetInstanceForTesting();

        assertFalse(getData().isSectionSearchEnabled());
        assertEquals(12, Helpers.splitData(getPrefs().getProfileData(SearchData.SEARCH_DATA)).length);
    }

    /**
     * Not read at the start: another search setting saved doesn't turn it on again, nor off a default one
     */
    @Test
    public void unreadable_anotherSettingSavedDoesntChangeIt() {
        AppPrefs prefs = getPrefs();

        for (boolean isEnabled : new boolean[] {false, true}) {
            startUnreadable();
            getData().setPopularSearchesDisabled(isEnabled);
            TestAccounts.assertNotSaved(prefs, SearchData.SECTION_SEARCH_DATA);
            TestAccounts.makeReadable(prefs, SearchData.SECTION_SEARCH_DATA, Helpers.mergeData(isEnabled));
            getData().setPopularSearchesDisabled(!isEnabled);
            assertEquals(isEnabled, getData().isSectionSearchEnabled());
            assertRestarted(isEnabled);
        }
    }

    /**
     * The first search after: as saved, or as changed meanwhile
     */
    @Test
    public void unreadable_usedOnceReadable() {
        signIn();
        BrowsePresenter browse = BrowsePresenter.instance(context());
        startUnreadable();
        assertTrue(browse.isSearchedFromTop(MediaGroup.TYPE_HISTORY));
        TestAccounts.makeReadable(getPrefs(), SearchData.SECTION_SEARCH_DATA, Helpers.mergeData(false));
        assertFalse(browse.isSearchedFromTop(MediaGroup.TYPE_HISTORY));

        startUnreadable();
        getData().setSectionSearchEnabled(false);
        TestAccounts.makeReadable(getPrefs(), SearchData.SECTION_SEARCH_DATA, Helpers.mergeData(true));
        assertFalse(browse.isSearchedFromTop(MediaGroup.TYPE_HISTORY));
        getPrefs().persistPendingData();
        assertRestarted(false);
    }

    /**
     * Changed while it can't be read: kept over a sync and the account picked again, saved once it can be. Not another account's.
     */
    @Test
    public void unreadable_changeIsKept() {
        AppPrefs prefs = getPrefs();
        startUnreadable();
        getData().setSectionSearchEnabled(false);
        TestAccounts.assertNotSaved(prefs, SearchData.SECTION_SEARCH_DATA);
        getData().onProfileDataSynced(Collections.singleton(SearchData.SEARCH_DATA));
        prefs.onAccountChanged(null);
        assertFalse(getData().isSectionSearchEnabled());
        TestAccounts.makeReadable(prefs, SearchData.SECTION_SEARCH_DATA, Helpers.mergeData(true));
        prefs.persistPendingData();
        assertRestarted(false);

        startUnreadable();
        getData().setSectionSearchEnabled(false);
        prefs.onAccountChanged(TestAccounts.FIRST);
        assertTrue(getData().isSectionSearchEnabled());
        TestAccounts.makeReadable(prefs, SearchData.SECTION_SEARCH_DATA, Helpers.mergeData(true));
    }

    /**
     * SmartTube's search settings not read: this switch doesn't save their defaults
     */
    @Test
    public void unreadableSmartTubes_notSavedWithIt() {
        AppPrefs prefs = getPrefs();
        SearchData.resetInstanceForTesting();
        TestAccounts.makeUnreadable(prefs, SearchData.SEARCH_DATA);
        getData().setSectionSearchEnabled(false);
        TestAccounts.assertNotSaved(prefs, SearchData.SEARCH_DATA);
        TestAccounts.makeReadable(prefs, SearchData.SEARCH_DATA, "");
        assertRestarted(false);
    }

    private static void startUnreadable() {
        SearchData.resetInstanceForTesting();
        TestAccounts.makeUnreadable(getPrefs(), SearchData.SECTION_SEARCH_DATA);
        getData();
    }

    private static void assertRestarted(boolean isEnabled) {
        com.liskovsoft.sharedutils.prefs.SharedPreferencesBase.awaitWrites();
        SearchData.resetInstanceForTesting();
        assertEquals(isEnabled, getData().isSectionSearchEnabled());
    }

    @Test
    public void eachAccountHasItsOwn() {
        SearchData data = getData();
        getPrefs().onAccountChanged(TestAccounts.FIRST);
        data.setSectionSearchEnabled(false);
        getPrefs().onAccountChanged(TestAccounts.SECOND);
        assertTrue(data.isSectionSearchEnabled());
        getPrefs().onAccountChanged(TestAccounts.FIRST);
        assertFalse(data.isSectionSearchEnabled());

        String[] keys = ReflectionHelpers.getStaticField(AppPrefs.class, "PROFILE_DATA_KEYS");
        assertTrue(java.util.Arrays.asList(keys).contains(SearchData.SECTION_SEARCH_DATA)); // copied with the others
    }

    /**
     * Another device's value: applied at once
     */
    @Test
    public void isSynced() {
        SyncedSettings.Field field = SyncedSettings.get("search.sectionSearch");
        assertNotNull(field);
        assertEquals(SearchData.SECTION_SEARCH_DATA, field.dataKey);
        assertTrue(field.isAccount);

        assertTrue(getData().isSectionSearchEnabled()); // read before
        getPrefs().setProfileData(SearchData.SECTION_SEARCH_DATA, Helpers.mergeData(false));
        getData().onProfileDataSynced(Collections.singleton(SearchData.SECTION_SEARCH_DATA));
        assertFalse(getData().isSectionSearchEnabled());
    }

    private void signIn() {
        ReflectionHelpers.setField(mAccountManager, "mAccounts", new ArrayList<>(Collections.singletonList(TestAccounts.FIRST)));
    }

    private static OptionItem toggle() {
        List<OptionCategory> rows = new ArrayList<>();
        SearchSettingsPresenter.instance(context()).appendGeneralRows(rows::add);

        for (OptionItem item : rows.get(0).options) {
            if (context().getString(R.string.section_search).contentEquals(item.getTitle())) {
                assertEquals(getData().isSectionSearchEnabled(), item.isSelected());
                return item;
            }
        }

        throw new AssertionError("No toggle");
    }

    private static void clearSaved() {
        TestAccounts.clearSaved(getPrefs(), SearchData.SEARCH_DATA);
        TestAccounts.clearSaved(getPrefs(), SearchData.SECTION_SEARCH_DATA);
        SearchData.resetInstanceForTesting();
    }

    private static SearchData getData() {
        return SearchData.instance(context());
    }

    private static AppPrefs getPrefs() {
        return AppPrefs.instance(context());
    }

    private static Application context() {
        return RuntimeEnvironment.getApplication();
    }
}
