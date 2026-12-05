package com.liskovsoft.smartyoutubetv2.common.prefs;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class CollaborationsDataTest {
    @Before
    public void setUp() {
        getPrefs().onAccountChanged(null); // the anonymous account
        clearSaved();
    }

    @After
    public void tearDown() {
        Utils.sHandler.removeCallbacksAndMessages(null);
        getPrefs().onAccountChanged(null);
        clearSaved();
    }

    @Test
    public void markedByDefaultInEverySection() {
        CollaborationsData data = getData();

        assertEquals(CollaborationsData.MODE_MARK, data.getMode());
        assertEquals(AiSListFilterData.MARK_COLOR_GREEN, data.getMarkColor());

        for (int sectionId : new int[] {MediaGroup.TYPE_HOME, MediaGroup.TYPE_SUBSCRIPTIONS, MediaGroup.TYPE_GAMING,
                MediaGroup.TYPE_USER_PLAYLISTS, MediaGroup.TYPE_CHANNEL_UPLOADS, MediaGroup.TYPE_MY_VIDEOS,
                MediaGroup.TYPE_SEARCH, MediaGroup.TYPE_CHANNEL}) {
            assertEquals(CollaborationsData.MODE_MARK, data.getMode(sectionId));
            assertTrue(data.isMarkingEnabled(sectionId));
            assertFalse(data.isHidingEnabled(sectionId));
        }
    }

    /**
     * Not in the Sections menu, so they can't be turned off there
     */
    @Test
    public void localListsAreNeverFiltered() {
        CollaborationsData data = getData();

        data.setMode(CollaborationsData.MODE_HIDE);

        for (int sectionId : new int[] {MediaGroup.TYPE_SETTINGS, MediaGroup.TYPE_PLAYBACK_QUEUE,
                MediaGroup.TYPE_BLOCKED_CHANNELS, MediaGroup.TYPE_BLOCKED_AI_CHANNELS}) {
            data.setMode(sectionId, CollaborationsData.MODE_MARK);

            assertEquals(CollaborationsData.MODE_SHOW, data.getMode(sectionId));
            assertFalse(data.isEnabled(sectionId));
        }
    }

    /**
     * Nothing is hidden from History: the videos are marked there instead, unless History is set to Show
     */
    @Test
    public void historyIsMarkedNotHidden() {
        CollaborationsData data = getData();

        data.setMode(CollaborationsData.MODE_HIDE);

        assertTrue(data.isEnabled(MediaGroup.TYPE_HISTORY));
        assertFalse(data.isHidingEnabled(MediaGroup.TYPE_HISTORY));
        assertTrue(data.isMarkingEnabled(MediaGroup.TYPE_HISTORY));
        assertTrue(data.isHidingEnabled(MediaGroup.TYPE_HOME));

        assertEquals(CollaborationsData.MODE_MARK, data.getMode(MediaGroup.TYPE_HISTORY));

        data.setMode(MediaGroup.TYPE_HISTORY, CollaborationsData.MODE_SHOW);

        assertFalse(data.isEnabled(MediaGroup.TYPE_HISTORY));
        assertFalse(data.isMarkingEnabled(MediaGroup.TYPE_HISTORY));
    }

    @Test
    public void eachSectionHasItsOwnMode() {
        CollaborationsData data = getData();

        data.setMode(MediaGroup.TYPE_HOME, CollaborationsData.MODE_HIDE);
        data.setMode(MediaGroup.TYPE_GAMING, CollaborationsData.MODE_SHOW);

        assertEquals(CollaborationsData.MODE_HIDE, data.getMode(MediaGroup.TYPE_HOME));
        assertTrue(data.isHidingEnabled(MediaGroup.TYPE_HOME));
        assertFalse(data.isMarkingEnabled(MediaGroup.TYPE_HOME));
        assertEquals(CollaborationsData.MODE_SHOW, data.getMode(MediaGroup.TYPE_GAMING));
        assertFalse(data.isEnabled(MediaGroup.TYPE_GAMING));
        // The others keep the default
        assertEquals(CollaborationsData.MODE_MARK, data.getMode(MediaGroup.TYPE_SUBSCRIPTIONS));
        assertTrue(data.isMarkingEnabled(MediaGroup.TYPE_SUBSCRIPTIONS));
        assertFalse(data.isHidingEnabled(MediaGroup.TYPE_SUBSCRIPTIONS));
        // Hidden in one section is the strongest
        assertEquals(CollaborationsData.MODE_HIDE, data.getMode());

        data.setMode(MediaGroup.TYPE_GAMING, CollaborationsData.MODE_MARK);
        data.setMode(MediaGroup.TYPE_HOME, CollaborationsData.MODE_MARK);

        assertTrue(data.isMarkingEnabled(MediaGroup.TYPE_GAMING));
        assertFalse(data.isHidingEnabled(MediaGroup.TYPE_HOME));
        assertEquals(CollaborationsData.MODE_MARK, data.getMode());
    }

    /**
     * Every section gets the mode picked for all of them, the ones set apart before too
     */
    @Test
    public void modeOfAllReplacesEachSectionsMode() {
        CollaborationsData data = getData();

        data.setMode(MediaGroup.TYPE_HOME, CollaborationsData.MODE_SHOW);
        data.setMode(MediaGroup.TYPE_GAMING, CollaborationsData.MODE_HIDE);
        data.setMode(CollaborationsData.MODE_MARK);

        assertEquals(CollaborationsData.MODE_MARK, data.getMode(MediaGroup.TYPE_HOME));
        assertEquals(CollaborationsData.MODE_MARK, data.getMode(MediaGroup.TYPE_GAMING));

        data.setMode(CollaborationsData.MODE_SHOW);

        assertEquals(CollaborationsData.MODE_SHOW, data.getMode());
        assertEquals(CollaborationsData.MODE_SHOW, data.getMode(MediaGroup.TYPE_SEARCH));
    }

    /**
     * Saved before each section had its own mode: the sections picked then have that mode, the others are shown
     */
    @Test
    public void modeOfAllSavedBeforeAppliesToThePickedSections() {
        saveOld(CollaborationsData.MODE_HIDE, (1 << MediaGroup.TYPE_HOME) | (1 << MediaGroup.TYPE_HISTORY));
        CollaborationsData data = getData();

        assertEquals(CollaborationsData.MODE_HIDE, data.getMode(MediaGroup.TYPE_HOME));
        assertEquals(CollaborationsData.MODE_MARK, data.getMode(MediaGroup.TYPE_HISTORY));
        assertEquals(CollaborationsData.MODE_SHOW, data.getMode(MediaGroup.TYPE_GAMING));
        assertEquals(CollaborationsData.MODE_HIDE, data.getMode());

        // One section picked now: the others keep the mode they had
        data.setMode(MediaGroup.TYPE_GAMING, CollaborationsData.MODE_MARK);

        assertEquals(CollaborationsData.MODE_HIDE, data.getMode(MediaGroup.TYPE_HOME));
        assertEquals(CollaborationsData.MODE_MARK, data.getMode(MediaGroup.TYPE_HISTORY));
        assertEquals(CollaborationsData.MODE_MARK, data.getMode(MediaGroup.TYPE_GAMING));
        assertEquals(CollaborationsData.MODE_SHOW, data.getMode(MediaGroup.TYPE_SUBSCRIPTIONS));
    }

    /**
     * Show saved for all of them before: every section is shown, until one is picked
     */
    @Test
    public void showSavedBeforeShowsEverySection() {
        saveOld(CollaborationsData.MODE_SHOW, Integer.MAX_VALUE);
        CollaborationsData data = getData();

        assertEquals(CollaborationsData.MODE_SHOW, data.getMode());
        assertEquals(CollaborationsData.MODE_SHOW, data.getMode(MediaGroup.TYPE_HOME));

        data.setMode(MediaGroup.TYPE_HOME, CollaborationsData.MODE_HIDE);

        assertEquals(CollaborationsData.MODE_HIDE, data.getMode(MediaGroup.TYPE_HOME));
        assertEquals(CollaborationsData.MODE_SHOW, data.getMode(MediaGroup.TYPE_SUBSCRIPTIONS));
    }

    /**
     * Mark saved for all of them before, with the sections never set: every section is marked
     */
    @Test
    public void markSavedBeforeWithoutSectionsMarksEverySection() {
        saveOld(CollaborationsData.MODE_MARK);
        CollaborationsData data = getData();

        data.setMode(MediaGroup.TYPE_SEARCH, CollaborationsData.MODE_HIDE);

        assertEquals(CollaborationsData.MODE_HIDE, data.getMode(MediaGroup.TYPE_SEARCH));
        assertEquals(CollaborationsData.MODE_MARK, data.getMode(MediaGroup.TYPE_HOME));
        assertEquals(CollaborationsData.MODE_MARK, data.getMode(MediaGroup.TYPE_CHANNEL));
    }

    @Test
    public void sectionModesSurviveRestart() {
        CollaborationsData data = getData();

        data.setMode(MediaGroup.TYPE_HOME, CollaborationsData.MODE_HIDE);
        data.setMode(MediaGroup.TYPE_SUBSCRIPTIONS, CollaborationsData.MODE_SHOW);
        data.persistNow();
        ShadowLooper.shadowMainLooper().idle();
        CollaborationsData.resetInstanceForTesting();

        CollaborationsData restored = getData();

        assertEquals(CollaborationsData.MODE_HIDE, restored.getMode(MediaGroup.TYPE_HOME));
        assertEquals(CollaborationsData.MODE_SHOW, restored.getMode(MediaGroup.TYPE_SUBSCRIPTIONS));
        assertEquals(CollaborationsData.MODE_MARK, restored.getMode(MediaGroup.TYPE_GAMING));
    }

    @Test
    public void pinnedItemsAreNeverFiltered() {
        CollaborationsData data = getData();
        int pinnedItemId = "Pinned playlist".hashCode();

        data.setMode(CollaborationsData.MODE_HIDE);
        data.setMode(pinnedItemId, CollaborationsData.MODE_HIDE);

        assertFalse(data.isEnabled(pinnedItemId));
        assertFalse(data.isEnabled(-1));
    }

    @Test
    public void unknownModeIsTheDefault() {
        CollaborationsData data = getData();

        data.setMode(7);

        assertEquals(CollaborationsData.MODE_MARK, data.getMode());
    }

    /**
     * The values not set yet are saved as "null" when a later one is set
     */
    @Test
    public void defaultsSurviveSavingLaterValues() {
        CollaborationsData data = getData();

        data.setMarkColor(AiSListFilterData.MARK_COLOR_RED);
        data.persistNow();
        ShadowLooper.shadowMainLooper().idle();
        CollaborationsData.resetInstanceForTesting();

        CollaborationsData restored = getData();

        assertEquals(CollaborationsData.MODE_MARK, restored.getMode());
        assertEquals(AiSListFilterData.MARK_COLOR_RED, restored.getMarkColor());
        assertEquals(CollaborationsData.MODE_MARK, restored.getMode(MediaGroup.TYPE_MUSIC));
        assertEquals(CollaborationsData.MODE_MARK, restored.getMode(MediaGroup.TYPE_HOME));
    }

    /**
     * Set to Show one by one, the sections stay shown after a restart
     */
    @Test
    public void shownSectionsSurviveRestart() {
        CollaborationsData data = getData();

        for (int sectionId = 0; sectionId <= MediaGroup.TYPE_BLOCKED_AI_CHANNELS; sectionId++) {
            data.setMode(sectionId, CollaborationsData.MODE_SHOW);
        }

        data.persistNow();
        ShadowLooper.shadowMainLooper().idle();
        CollaborationsData.resetInstanceForTesting();

        CollaborationsData restored = getData();

        assertEquals(CollaborationsData.MODE_SHOW, restored.getMode(MediaGroup.TYPE_HOME));
        assertEquals(CollaborationsData.MODE_SHOW, restored.getMode(MediaGroup.TYPE_SUBSCRIPTIONS));
    }

    /**
     * Search and Channel pages came after the sidebar sections: the sections saved before have them as the others
     */
    @Test
    public void searchAndChannelPagesHaveTheModeInSectionsSavedBefore() {
        // Home unchecked: the sections added later have the bits that weren't cleared
        saveOld(CollaborationsData.MODE_HIDE, Integer.MAX_VALUE & ~(1 << MediaGroup.TYPE_HOME));
        CollaborationsData data = getData();

        assertEquals(CollaborationsData.MODE_SHOW, data.getMode(MediaGroup.TYPE_HOME));
        assertEquals(CollaborationsData.MODE_HIDE, data.getMode(MediaGroup.TYPE_SEARCH));
        assertEquals(CollaborationsData.MODE_HIDE, data.getMode(MediaGroup.TYPE_CHANNEL));

        data.setMode(MediaGroup.TYPE_SEARCH, CollaborationsData.MODE_SHOW);
        data.setMode(MediaGroup.TYPE_CHANNEL, CollaborationsData.MODE_MARK);
        data.persistNow();
        ShadowLooper.shadowMainLooper().idle();
        CollaborationsData.resetInstanceForTesting();

        CollaborationsData restored = getData();

        assertEquals(CollaborationsData.MODE_SHOW, restored.getMode(MediaGroup.TYPE_SEARCH));
        assertEquals(CollaborationsData.MODE_MARK, restored.getMode(MediaGroup.TYPE_CHANNEL));
        assertEquals(CollaborationsData.MODE_SHOW, restored.getMode(MediaGroup.TYPE_HOME));
        assertEquals(CollaborationsData.MODE_HIDE, restored.getMode(MediaGroup.TYPE_SUBSCRIPTIONS));
    }

    @Test
    public void valuesSurviveRestart() {
        CollaborationsData data = getData();

        data.setMode(CollaborationsData.MODE_MARK);
        data.setMode(MediaGroup.TYPE_HOME, CollaborationsData.MODE_SHOW);
        data.setMarkColor(AiSListFilterData.MARK_COLOR_BLUE);
        data.persistNow();
        ShadowLooper.shadowMainLooper().idle();
        CollaborationsData.resetInstanceForTesting();

        CollaborationsData restored = getData();

        assertEquals(CollaborationsData.MODE_MARK, restored.getMode());
        assertEquals(CollaborationsData.MODE_SHOW, restored.getMode(MediaGroup.TYPE_HOME));
        assertEquals(CollaborationsData.MODE_MARK, restored.getMode(MediaGroup.TYPE_SUBSCRIPTIONS));
        assertEquals(AiSListFilterData.MARK_COLOR_BLUE, restored.getMarkColor());
    }

    /**
     * Show is saved as 0, apart from the default
     */
    @Test
    public void showSurvivesRestart() {
        CollaborationsData data = getData();

        data.setMode(CollaborationsData.MODE_SHOW);
        data.persistNow();
        ShadowLooper.shadowMainLooper().idle();
        CollaborationsData.resetInstanceForTesting();

        CollaborationsData restored = getData();

        assertEquals(CollaborationsData.MODE_SHOW, restored.getMode());
        assertFalse(restored.isEnabled(MediaGroup.TYPE_HOME));
    }

    /**
     * Off is saved as 0, apart from the default green
     */
    @Test
    public void markColorOffSurvivesRestart() {
        CollaborationsData data = getData();

        data.setMarkColor(AiSListFilterData.MARK_COLOR_OFF);
        data.persistNow();
        ShadowLooper.shadowMainLooper().idle();
        CollaborationsData.resetInstanceForTesting();

        assertEquals(AiSListFilterData.MARK_COLOR_OFF, getData().getMarkColor());
    }

    @Test
    public void eachAccountHasItsOwnValues() {
        AppPrefs prefs = getPrefs();
        CollaborationsData data = getData();

        prefs.onAccountChanged(TestAccounts.FIRST);
        data.setMode(CollaborationsData.MODE_HIDE);
        ShadowLooper.shadowMainLooper().idle(); // saved before the account changes

        prefs.onAccountChanged(TestAccounts.SECOND);

        // Starts from the defaults, not the other account's values
        assertEquals(CollaborationsData.MODE_MARK, data.getMode());

        data.setMode(CollaborationsData.MODE_SHOW);
        ShadowLooper.shadowMainLooper().idle();

        prefs.onAccountChanged(TestAccounts.FIRST);

        assertEquals(CollaborationsData.MODE_HIDE, data.getMode());

        prefs.onAccountChanged(TestAccounts.SECOND);

        assertEquals(CollaborationsData.MODE_SHOW, data.getMode());
    }

    /**
     * Off, the quick toggle marks the videos the filter hides. It counts only while it's enabled.
     */
    @Test
    public void quickToggleOffMarksInsteadOfHiding() {
        CollaborationsData data = getData();

        data.setMode(CollaborationsData.MODE_HIDE);

        assertFalse(data.isQuickToggleEnabled());
        assertTrue(data.isQuickToggleHiding());

        data.setQuickToggleHiding(false);
        assertTrue(data.isHidingEnabled(MediaGroup.TYPE_HOME));
        assertFalse(data.isHidingPaused());

        data.setQuickToggleEnabled(true);
        assertTrue(data.isHidingPaused());
        assertTrue(data.isEnabled(MediaGroup.TYPE_HOME));
        assertFalse(data.isHidingEnabled(MediaGroup.TYPE_HOME));
        assertTrue(data.isMarkingEnabled(MediaGroup.TYPE_HOME));
        // What the filter is set to
        assertTrue(data.isSetToHide(MediaGroup.TYPE_HOME));

        data.setQuickToggleHiding(true);
        assertTrue(data.isHidingEnabled(MediaGroup.TYPE_HOME));
        assertFalse(data.isMarkingEnabled(MediaGroup.TYPE_HOME));
    }

    @Test
    public void setToHideOnlyInSectionsSetToHideOtherThanHistory() {
        CollaborationsData data = getData();

        assertFalse(data.isSetToHide(MediaGroup.TYPE_HOME)); // marked by default

        data.setMode(CollaborationsData.MODE_HIDE);
        data.setMode(MediaGroup.TYPE_GAMING, CollaborationsData.MODE_MARK);

        assertTrue(data.isSetToHide(MediaGroup.TYPE_HOME));
        assertFalse(data.isSetToHide(MediaGroup.TYPE_GAMING));
        assertFalse(data.isSetToHide(MediaGroup.TYPE_HISTORY));
    }

    @Test
    public void quickToggleSurvivesRestart() {
        CollaborationsData data = getData();

        data.setQuickToggleEnabled(true);
        data.setQuickToggleHiding(false);
        ShadowLooper.shadowMainLooper().idle(); // saved right away
        CollaborationsData.resetInstanceForTesting();

        CollaborationsData restored = getData();

        assertTrue(restored.isQuickToggleEnabled());
        assertFalse(restored.isQuickToggleHiding());
    }

    /**
     * Saved before the quick toggle came, or with only the switch set: it's on
     */
    @Test
    public void quickToggleIsOnUntilTurnedOff() {
        CollaborationsData data = getData();

        data.setMarkColor(AiSListFilterData.MARK_COLOR_RED);
        ShadowLooper.shadowMainLooper().idle();
        CollaborationsData.resetInstanceForTesting();

        assertFalse(getData().isQuickToggleEnabled());
        assertTrue(getData().isQuickToggleHiding());

        getData().setQuickToggleEnabled(true);
        ShadowLooper.shadowMainLooper().idle();
        CollaborationsData.resetInstanceForTesting();

        assertTrue(getData().isQuickToggleEnabled());
        assertTrue(getData().isQuickToggleHiding());
    }

    private static void clearSaved() {
        TestAccounts.clearSaved(getPrefs(), CollaborationsData.class.getSimpleName());
        CollaborationsData.resetInstanceForTesting();
    }

    /**
     * The values as saved before each section had its own mode (the mode of all of them, the sections it applied to)
     */
    private static void saveOld(Object... values) {
        getPrefs().setProfileData(CollaborationsData.class.getSimpleName(), Helpers.mergeData(values));
        CollaborationsData.resetInstanceForTesting();
    }

    private static AppPrefs getPrefs() {
        return AppPrefs.instance(RuntimeEnvironment.getApplication());
    }

    private static CollaborationsData getData() {
        return CollaborationsData.instance(RuntimeEnvironment.getApplication());
    }
}
