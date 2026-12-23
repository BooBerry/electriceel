package com.liskovsoft.smartyoutubetv2.common.prefs;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.prefs.HomeRowsData.Row;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class HomeRowsDataTest {
    private static final List<Row> DEFAULT_ORDER = Arrays.asList(
            Row.kind(MediaGroup.ROW_KIND_RECOMMENDED), Row.kind(MediaGroup.ROW_KIND_RECENTLY_UPLOADED),
            Row.kind(MediaGroup.ROW_KIND_CONTINUE_WATCHING), Row.kind(MediaGroup.ROW_KIND_WATCH_LATER), Row.kind(MediaGroup.ROW_KIND_SHOWS),
            Row.kind(MediaGroup.ROW_KIND_TOP_CHANNELS), Row.kind(MediaGroup.ROW_KIND_SEARCH_TOPICS), Row.kind(MediaGroup.ROW_KIND_SHORTS),
            Row.youTube());

    @Before
    public void setUp() {
        getPrefs().onAccountChanged(null); // the anonymous account
        TestAccounts.clearSaved(getPrefs(), HomeRowsData.HOME_ROWS_DATA);
        HomeRowsData.resetInstanceForTesting();
    }

    @After
    public void tearDown() {
        Utils.sHandler.removeCallbacksAndMessages(null);
        getPrefs().onAccountChanged(null);
        TestAccounts.clearSaved(getPrefs(), HomeRowsData.HOME_ROWS_DATA);
        HomeRowsData.resetInstanceForTesting();
    }

    @Test
    public void youTubesRowsInYouTubesOrderByDefault() {
        HomeRowsData data = getData();

        assertEquals(Collections.singletonList(Row.youTube()), data.getRows());
        assertTrue(data.isDefault());
        assertFalse(data.isYouTubeOrdered());
        assertFalse(data.isSubscriptionsAdded());
        assertFalse(data.isChannelAdded("UCfirst"));
        assertFalse(data.isChannelAdded(null));
    }

    /**
     * Set up before signing in (None): the first account signed in starts with them, as with None's sidebar (see
     * AppPrefs.takeNoneHomeRows). One picked from another account starts from YouTube's, and None keeps its own.
     */
    @Test
    public void rowsSetUpBeforeSigningInAreTheNewAccounts() {
        TestAccounts.clearProfiles(getPrefs());
        getData().addChannel("UCfirst", "First");
        List<Row> rows = Arrays.asList(Row.channel("UCfirst", null), Row.youTube());

        getPrefs().onAccountChanged(TestAccounts.FIRST);
        assertEquals(rows, getData().getRows());
        getData().setSubscriptionsAdded(true);

        getPrefs().onAccountChanged(TestAccounts.SECOND);
        assertEquals(Collections.singletonList(Row.youTube()), getData().getRows());
        getPrefs().setSidebarData("its own");

        getPrefs().onAccountChanged(null);
        assertEquals(rows, getData().getRows());

        // An account with settings of its own keeps its rows
        getPrefs().onAccountChanged(TestAccounts.SECOND);
        assertEquals(Collections.singletonList(Row.youTube()), getData().getRows());
        getPrefs().onAccountChanged(TestAccounts.FIRST);
        assertEquals(3, getData().getRows().size());
    }

    /**
     * No account was ever picked, and None is: the rows are None's
     */
    @Test
    public void rowsSetUpBeforeNoneIsPickedAreNones() {
        TestAccounts.clearProfiles(getPrefs());
        getPrefs().putString("last_profile_name", null); // see AppPrefs
        HomeRowsData.resetInstanceForTesting();
        getData().addChannel("UCfirst", "First");

        getPrefs().onAccountChanged(null);

        assertEquals(Arrays.asList(Row.channel("UCfirst", null), Row.youTube()), getData().getRows());
    }

    /**
     * Copying another account's settings leaves the Home rows alone (see AppPrefs.copyProfileData)
     */
    @Test
    public void copiedSettingsLeaveTheRowsAlone() {
        TestAccounts.clearProfiles(getPrefs());
        getPrefs().onAccountChanged(TestAccounts.FIRST);
        getData().addChannel("UCfirst", "First");
        getPrefs().onAccountChanged(TestAccounts.SECOND);
        getData().addChannel("UCsecond", "Second");

        getPrefs().copyProfileData(TestAccounts.FIRST);

        assertEquals(Arrays.asList(Row.channel("UCsecond", null), Row.youTube()), getData().getRows());
    }

    /**
     * At the top, after the ones added before, in the order added
     */
    @Test
    public void addedRowsGoToTheTop() {
        HomeRowsData data = getData();

        data.addChannel("UCfirst", "First");
        data.setSubscriptionsAdded(true);
        data.addChannel("UCsecond", "Second");

        assertEquals(Arrays.asList(Row.channel("UCfirst", null), Row.subscriptions(), Row.channel("UCsecond", null), Row.youTube()),
                data.getRows());
        assertTrue(data.isChannelAdded("UCfirst"));
        assertTrue(data.isSubscriptionsAdded());
        assertFalse(data.isDefault());
    }

    /**
     * Moved below YouTube's rows, the next ones still go to the top
     */
    @Test
    public void addedRowsGoAboveYouTubesRows() {
        HomeRowsData data = getData();

        data.setSubscriptionsAdded(true);
        data.moveRow(Row.subscriptions(), 1);
        data.addChannel("UCfirst", "First");

        assertEquals(Arrays.asList(Row.channel("UCfirst", null), Row.youTube(), Row.subscriptions()), data.getRows());
    }

    @Test
    public void addedAgainKeepsItsPlaceWithTheNewTitle() {
        HomeRowsData data = getData();

        data.addChannel("UCfirst", "First");
        data.addChannel("UCsecond", "Second");
        data.addChannel("UCfirst", "Renamed");

        List<Row> rows = data.getRows();
        assertEquals(Arrays.asList(Row.channel("UCfirst", null), Row.channel("UCsecond", null), Row.youTube()), rows);
        assertEquals("Renamed", rows.get(0).title);
    }

    @Test
    public void addedRowsAreRemoved() {
        HomeRowsData data = getData();

        data.addChannel("UCfirst", "First");
        data.setSubscriptionsAdded(true);
        data.removeChannel("UCfirst");
        data.setSubscriptionsAdded(false);
        data.removeChannel(null);

        assertTrue(data.isDefault());
    }

    /**
     * A subscription group is a row of its own: not a channel with the same id
     */
    @Test
    public void channelGroupsAreAddedAndRemoved() {
        HomeRowsData data = getData();

        data.addChannel("UCfirst", "First");
        data.addChannelGroup("group1", "Music");
        data.addChannelGroup("group1", "Music again");
        data.addChannelGroup(null, "No id");

        assertEquals(Arrays.asList(Row.channel("UCfirst", null), Row.channelGroup("group1", null), Row.youTube()), data.getRows());
        assertEquals("Music", data.getRows().get(1).title);
        assertTrue(data.isChannelGroupAdded("group1"));
        assertFalse(data.isChannelGroupAdded("UCfirst"));
        assertFalse(data.isChannelAdded("group1"));
        assertFalse(data.isChannelGroupAdded(null));

        data.removeChannel("group1");
        assertTrue(data.isChannelGroupAdded("group1"));

        data.removeChannelGroup("group1");
        data.removeChannelGroup(null);
        assertEquals(Arrays.asList(Row.channel("UCfirst", null), Row.youTube()), data.getRows());
    }

    /**
     * YouTube's rows aren't removed, they can only be moved
     */
    @Test
    public void youTubesRowsStay() {
        HomeRowsData data = getData();

        data.orderYouTubeRows();
        data.remove(Row.youTube());
        data.remove(Row.kind(MediaGroup.ROW_KIND_RECOMMENDED));

        assertEquals(DEFAULT_ORDER, data.getRows());
    }

    @Test
    public void youTubesRowsGetPlacesOfTheirOwnWhereYouTubesRowsWere() {
        HomeRowsData data = getData();

        data.setSubscriptionsAdded(true);
        data.orderYouTubeRows();
        data.orderYouTubeRows(); // once

        List<Row> expected = new java.util.ArrayList<>();
        expected.add(Row.subscriptions());
        expected.addAll(DEFAULT_ORDER);
        assertEquals(expected, data.getRows());
        assertTrue(data.isYouTubeOrdered());
    }

    @Test
    public void backToYouTubesOrderKeepsTheAddedRowsInPlace() {
        HomeRowsData data = getData();

        data.addChannel("UCfirst", "First");
        data.orderYouTubeRows();
        data.moveRow(Row.channel("UCfirst", null), DEFAULT_ORDER.size()); // below YouTube's rows
        data.resetYouTubeOrder();

        assertEquals(Arrays.asList(Row.youTube(), Row.channel("UCfirst", null)), data.getRows());
        assertFalse(data.isYouTubeOrdered());
    }

    @Test
    public void movedToItsPlace() {
        HomeRowsData data = getData();

        data.orderYouTubeRows();
        data.moveRow(Row.kind(MediaGroup.ROW_KIND_WATCH_LATER), 0);
        data.moveRow(Row.youTube(), 2);
        // Not there, or no such place: nothing
        data.moveRow(Row.subscriptions(), 0);
        data.moveRow(Row.kind(MediaGroup.ROW_KIND_SHOWS), 20);
        data.moveRow(Row.kind(MediaGroup.ROW_KIND_SHOWS), -1);

        List<Row> rows = data.getRows();
        assertEquals(Row.kind(MediaGroup.ROW_KIND_WATCH_LATER), rows.get(0));
        assertEquals(Row.kind(MediaGroup.ROW_KIND_RECOMMENDED), rows.get(1));
        assertEquals(Row.youTube(), rows.get(2));
        assertEquals(Row.kind(MediaGroup.ROW_KIND_RECENTLY_UPLOADED), rows.get(3));
        assertEquals(DEFAULT_ORDER.size(), rows.size());
    }

    /**
     * As the list put in order with the remote gives them (see MainUISettingsPresenter.showHomeRowsOrder)
     */
    @Test
    public void putInANewOrder() {
        HomeRowsData data = getData();

        data.addChannel("UCfirst", "First");
        data.setSubscriptionsAdded(true);
        data.setRows(Arrays.asList(Row.youTube(), Row.subscriptions(), Row.channel("UCfirst", "First")));

        assertEquals(Arrays.asList(Row.youTube(), Row.subscriptions(), Row.channel("UCfirst", null)), data.getRows());

        HomeRowsData.resetInstanceForTesting();

        assertEquals(Arrays.asList(Row.youTube(), Row.subscriptions(), Row.channel("UCfirst", null)), getData().getRows());
    }

    /**
     * A row was removed since the order was read, or it's there twice: the order isn't of these rows
     */
    @Test
    public void newOrderOfOtherRowsIsLeftOut() {
        HomeRowsData data = getData();

        data.addChannel("UCfirst", "First");
        data.setRows(Arrays.asList(Row.youTube(), Row.subscriptions()));
        data.setRows(Arrays.asList(Row.youTube(), Row.channel("UCfirst", null), Row.youTube()));
        data.setRows(null);

        assertEquals(Arrays.asList(Row.channel("UCfirst", null), Row.youTube()), data.getRows());
    }

    /**
     * The order of the rows in Home: the ones taken out come after them, in their order
     */
    @Test
    public void rowsNotInTheNewOrderComeAfterIt() {
        HomeRowsData data = getData();

        data.orderYouTubeRows();
        data.setYouTubeRowShown(MediaGroup.ROW_KIND_SHOWS, false);
        data.setRows(Arrays.asList(Row.kind(MediaGroup.ROW_KIND_SHORTS), Row.youTube()));

        List<Row> rows = data.getRows();
        assertEquals(Row.kind(MediaGroup.ROW_KIND_SHORTS), rows.get(0));
        assertEquals(Row.youTube(), rows.get(1));
        assertEquals(Row.kind(MediaGroup.ROW_KIND_RECOMMENDED), rows.get(2));
        assertEquals(Row.kind(MediaGroup.ROW_KIND_SHOWS), rows.get(6));
        assertEquals(DEFAULT_ORDER.size(), rows.size());
    }

    @Test
    public void youTubeRowsAreTakenOutOfHome() {
        HomeRowsData data = getData();

        data.setYouTubeRowShown(MediaGroup.ROW_KIND_SHORTS, false);
        data.setYouTubeRowShown(MediaGroup.ROW_KIND_NONE, false);

        assertFalse(data.isYouTubeRowShown(MediaGroup.ROW_KIND_SHORTS));
        assertFalse(data.isShown(Row.youTube()));
        assertTrue(data.isYouTubeRowShown(MediaGroup.ROW_KIND_RECOMMENDED));
        assertTrue(data.isShown(Row.subscriptions()));
        // Not as YouTube shows it anymore
        assertFalse(data.isDefault());

        HomeRowsData.resetInstanceForTesting();

        assertEquals(new java.util.HashSet<>(Arrays.asList(MediaGroup.ROW_KIND_SHORTS, MediaGroup.ROW_KIND_NONE)), getData().getHiddenKinds());

        getData().setYouTubeRowShown(MediaGroup.ROW_KIND_SHORTS, true);
        getData().setYouTubeRowShown(MediaGroup.ROW_KIND_NONE, true);

        assertTrue(getData().isDefault());
    }

    @Test
    public void keptWhenTheAppIsStartedAgain() {
        HomeRowsData data = getData();

        data.addChannel("UCfirst", "First | of all");
        data.setSubscriptionsAdded(true);
        data.addChannelGroup("group1", "Music | live");
        data.orderYouTubeRows();
        data.moveRow(Row.youTube(), 0);
        List<Row> rows = data.getRows();

        HomeRowsData.resetInstanceForTesting();

        assertEquals(rows, getData().getRows());
        assertEquals("First | of all", getData().getRows().get(1).title);
        assertEquals("Music | live", getData().getRows().get(3).title);
        assertEquals("group1", getData().getRows().get(3).channelGroupId);
    }

    @Test
    public void eachAccountHasItsOwn() {
        AppPrefs prefs = getPrefs();
        HomeRowsData data = getData();

        prefs.onAccountChanged(TestAccounts.FIRST);
        data.addChannel("UCfirst", "First");

        prefs.onAccountChanged(TestAccounts.SECOND);
        assertTrue(data.isDefault());
        data.setSubscriptionsAdded(true);

        prefs.onAccountChanged(TestAccounts.FIRST);
        assertEquals(Arrays.asList(Row.channel("UCfirst", null), Row.youTube()), data.getRows());

        prefs.onAccountChanged(TestAccounts.SECOND);
        assertEquals(Arrays.asList(Row.subscriptions(), Row.youTube()), data.getRows());
    }

    /**
     * A row of another version, or broken: left out. YouTube's rows are always there.
     */
    @Test
    public void unreadableRowsAreLeftOut() {
        getPrefs().setProfileData(HomeRowsData.HOME_ROWS_DATA, Helpers.mergeData(Helpers.mergeList(Arrays.asList(
                Row.subscriptions().toString(), Helpers.mergeObj(9, 0, null, null), Helpers.mergeObj(3, 0, null, "No id"),
                Helpers.mergeObj(4, 0, null, "No group id", null), Helpers.mergeObj(4, 0, null, "Saved before groups"), "broken",
                Row.subscriptions().toString()))));
        HomeRowsData.resetInstanceForTesting();

        assertEquals(Arrays.asList(Row.subscriptions(), Row.youTube()), getData().getRows());
    }

    /**
     * Saved before subscription groups could be added: without the group id
     */
    @Test
    public void rowsSavedBeforeChannelGroupsAreRead() {
        getPrefs().setProfileData(HomeRowsData.HOME_ROWS_DATA, Helpers.mergeData(Helpers.mergeList(Arrays.asList(
                Helpers.mergeObj(3, 0, "UCfirst", "First"), Helpers.mergeObj(2, 0, null, null), Helpers.mergeObj(0, 0, null, null)))));
        HomeRowsData.resetInstanceForTesting();

        assertEquals(Arrays.asList(Row.channel("UCfirst", null), Row.subscriptions(), Row.youTube()), getData().getRows());
        assertEquals("First", getData().getRows().get(0).title);
    }

    /**
     * A group row by an id the group had before takes its id now (see ChannelGroupServiceWrapper.normalizeReferences): two rows
     * of one group become one, a row of a group not found stays, and it's saved
     */
    @Test
    public void groupRowsTakeTheGroupsIdsNow() {
        HomeRowsData data = getData();
        data.addChannelGroup("Ab12Cd34Ef56", "Music");
        data.addChannelGroup("t-1111111111111111", "Climbing");
        data.addChannelGroup("Gh78Ij90Kl12", "Music");
        data.addChannelGroup("Mn34Op56Qr78", "Removed");

        Map<String, String> ids = new HashMap<>();
        ids.put("Ab12Cd34Ef56", "t-2222222222222222");
        ids.put("Gh78Ij90Kl12", "t-2222222222222222");
        ids.put("t-1111111111111111", "t-1111111111111111");
        data.normalizeChannelGroupIds(ids::get);

        List<Row> expected = Arrays.asList(Row.channelGroup("t-2222222222222222", null), Row.channelGroup("t-1111111111111111", null),
                Row.channelGroup("Mn34Op56Qr78", null), Row.youTube());
        assertEquals(expected, data.getRows());
        assertEquals("Music", data.getRows().get(0).title);

        HomeRowsData.resetInstanceForTesting();

        assertEquals(expected, getData().getRows());
    }

    private static AppPrefs getPrefs() {
        return AppPrefs.instance(RuntimeEnvironment.application);
    }

    private static HomeRowsData getData() {
        return HomeRowsData.instance(RuntimeEnvironment.application);
    }
}
