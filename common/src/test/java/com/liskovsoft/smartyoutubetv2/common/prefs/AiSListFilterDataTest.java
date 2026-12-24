package com.liskovsoft.smartyoutubetv2.common.prefs;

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
public class AiSListFilterDataTest {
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
    public void eachAccountHasItsOwnSettings() {
        AppPrefs prefs = getPrefs();
        AiSListFilterData data = getData();

        prefs.onAccountChanged(TestAccounts.FIRST);
        data.setHideEnabled(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.SECTION_HOME, true);
        data.setMarkColor(AiSListFilterData.LIST_WARNLIST, AiSListFilterData.MARK_COLOR_GREEN);
        ShadowLooper.shadowMainLooper().idle(); // saved before the account changes

        prefs.onAccountChanged(TestAccounts.SECOND);

        // Starts from the defaults, not the other account's
        assertFalse(data.isHideEnabled(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.SECTION_HOME));
        assertEquals(AiSListFilterData.MARK_COLOR_OFF, data.getMarkColor(AiSListFilterData.LIST_WARNLIST));

        data.setReportAs(AiSListFilterData.REPORT_AS_ACCOUNT_NAME);
        ShadowLooper.shadowMainLooper().idle();

        prefs.onAccountChanged(TestAccounts.FIRST);

        assertTrue(data.isHideEnabled(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.SECTION_HOME));
        assertEquals(AiSListFilterData.MARK_COLOR_GREEN, data.getMarkColor(AiSListFilterData.LIST_WARNLIST));
        assertEquals(AiSListFilterData.REPORT_AS_ANONYMOUS, data.getReportAs());

        prefs.onAccountChanged(TestAccounts.SECOND);

        assertFalse(data.isHideEnabled(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.SECTION_HOME));
        assertEquals(AiSListFilterData.REPORT_AS_ACCOUNT_NAME, data.getReportAs());
    }

    @Test
    public void valuesSurviveRestart() {
        getData().setBlockOnReportEnabled(true);
        ShadowLooper.shadowMainLooper().idle(); // saved right away
        AiSListFilterData.resetInstanceForTesting();

        assertTrue(getData().isBlockOnReportEnabled());
    }

    @Test
    public void quickToggleIsDisabledAndOnByDefault() {
        AiSListFilterData data = getData();

        assertFalse(data.isQuickToggleEnabled());
        assertTrue(data.isQuickToggleHiding());
        assertFalse(data.isHidingPaused());

        // Off counts only while it's enabled
        data.setQuickToggleHiding(false);
        assertFalse(data.isHidingPaused());

        data.setQuickToggleEnabled(true);
        assertTrue(data.isHidingPaused());
    }

    @Test
    public void quickToggleSurvivesRestart() {
        getData().setQuickToggleEnabled(true);
        getData().setQuickToggleHiding(false);
        ShadowLooper.shadowMainLooper().idle(); // saved right away
        AiSListFilterData.resetInstanceForTesting();

        assertTrue(getData().isQuickToggleEnabled());
        assertFalse(getData().isQuickToggleHiding());
    }

    /**
     * Saved before the quick toggle came, or with only the switch set: it's on
     */
    @Test
    public void quickToggleIsOnUntilTurnedOff() {
        getData().setBlockOnReportEnabled(true);
        ShadowLooper.shadowMainLooper().idle();
        AiSListFilterData.resetInstanceForTesting();

        assertFalse(getData().isQuickToggleEnabled());
        assertTrue(getData().isQuickToggleHiding());

        getData().setQuickToggleEnabled(true);
        ShadowLooper.shadowMainLooper().idle();
        AiSListFilterData.resetInstanceForTesting();

        assertTrue(getData().isQuickToggleEnabled());
        assertTrue(getData().isQuickToggleHiding());
    }

    @Test
    public void setToHideNeedsAListThatHidesSomewhere() {
        AiSListFilterData data = getData();

        assertFalse(data.isSetToHide());

        // Only marks in the mark only sections
        data.setHideEnabled(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.SECTION_HISTORY, true);
        data.setHideEnabled(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.SECTION_CHANNELS, true);
        assertFalse(data.isSetToHide());

        data.setHideEnabled(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.SECTION_SUGGESTIONS, true);
        assertTrue(data.isSetToHide());

        // Marks everywhere
        data.setMarkMode(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.MARK_MODE_ALL);
        assertFalse(data.isSetToHide());

        data.setEverythingEnabled(AiSListFilterData.LIST_WARNLIST, true);
        assertTrue(data.isSetToHide());

        // The quick toggle doesn't change what the lists are set to
        data.setQuickToggleEnabled(true);
        data.setQuickToggleHiding(false);
        assertTrue(data.isSetToHide());
    }

    /**
     * The subscription groups section came after the values saved by index: it moves none of them
     */
    @Test
    public void eachSectionOfEachListHasItsOwnSwitch() {
        AiSListFilterData data = getData();
        int[] lists = {AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.LIST_WARNLIST};

        for (int list : lists) {
            for (int section = 0; section < AiSListFilterData.SECTION_COUNT; section++) {
                data.setHideEnabled(list, section, true);

                for (int otherList : lists) {
                    for (int other = 0; other < AiSListFilterData.SECTION_COUNT; other++) {
                        assertEquals(otherList == list && other == section, data.isSectionChecked(otherList, other));
                    }
                }

                assertFalse(data.isEverythingEnabled(AiSListFilterData.LIST_BLOCKLIST));
                assertFalse(data.isEverythingEnabled(AiSListFilterData.LIST_WARNLIST));
                assertFalse(data.isQuickToggleEnabled());
                assertTrue(data.isQuickToggleHiding());
                assertFalse(data.isBlockOnReportEnabled());

                data.setHideEnabled(list, section, false);
            }
        }
    }

    @Test
    public void subscriptionGroupsSectionIsMarkOnly() {
        AiSListFilterData data = getData();

        assertTrue(AiSListFilterData.isMarkOnly(AiSListFilterData.SECTION_CHANNEL_GROUPS));

        data.setHideEnabled(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.SECTION_CHANNEL_GROUPS, true);
        assertFalse(data.isSetToHide());
        assertTrue(data.isHideEnabled(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.SECTION_CHANNEL_GROUPS));

        ShadowLooper.shadowMainLooper().idle(); // saved right away
        AiSListFilterData.resetInstanceForTesting();

        assertTrue(getData().isSectionChecked(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.SECTION_CHANNEL_GROUPS));
        assertFalse(getData().isSectionChecked(AiSListFilterData.LIST_WARNLIST, AiSListFilterData.SECTION_CHANNEL_GROUPS));
    }

    /**
     * YouTube's AI label came after the values of AiSList's two lists, which are saved by index: it has its own, and moves none of theirs
     */
    @Test
    public void youTubeLabelHasItsOwnValues() {
        AiSListFilterData data = getData();
        int label = AiSListFilterData.LIST_YOUTUBE_LABEL;

        for (int section = 0; section < AiSListFilterData.SECTION_COUNT; section++) {
            data.setHideEnabled(label, section, true);

            for (int other = 0; other < AiSListFilterData.SECTION_COUNT; other++) {
                assertEquals(other == section, data.isSectionChecked(label, other));
            }

            assertFalse(data.isEverythingEnabled(label));
            assertEquals(AiSListFilterData.MARK_MODE_OFF, data.getMarkMode(label));
            assertEquals(AiSListFilterData.MARK_COLOR_OFF, data.getMarkColor(label));
            assertAiSListUntouched(data);

            data.setHideEnabled(label, section, false);
        }

        data.setEverythingEnabled(label, true);
        data.setMarkMode(label, AiSListFilterData.MARK_MODE_MARK_ONLY_SECTIONS);
        data.setMarkColor(label, AiSListFilterData.MARK_COLOR_PURPLE);

        assertTrue(data.isEverythingEnabled(label));
        assertTrue(data.isHideEnabled(label, AiSListFilterData.SECTION_SEARCH));
        assertFalse(data.isSectionChecked(label, AiSListFilterData.SECTION_SEARCH));
        assertEquals(AiSListFilterData.MARK_MODE_MARK_ONLY_SECTIONS, data.getMarkMode(label));
        assertEquals(AiSListFilterData.MARK_COLOR_PURPLE, data.getMarkColor(label));
        assertAiSListUntouched(data);
    }

    /**
     * The other way round: AiSList's lists move none of the label's values
     */
    @Test
    public void aiSListValuesLeaveYouTubeLabelAlone() {
        AiSListFilterData data = getData();
        int label = AiSListFilterData.LIST_YOUTUBE_LABEL;

        for (int list : new int[] {AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.LIST_WARNLIST}) {
            data.setEverythingEnabled(list, true);
            data.setMarkMode(list, AiSListFilterData.MARK_MODE_ALL);
            data.setMarkColor(list, AiSListFilterData.MARK_COLOR_RED);

            for (int section = 0; section < AiSListFilterData.SECTION_COUNT; section++) {
                data.setHideEnabled(list, section, true);
            }
        }

        data.setReportAs(AiSListFilterData.REPORT_AS_ACCOUNT_NAME);
        data.setBlockOnReportEnabled(true);
        data.setQuickToggleEnabled(true);
        data.setQuickToggleHiding(false);

        assertFalse(data.isUsed(label));
        assertFalse(data.isLabelNoticeEnabled());
        assertFalse(data.isEverythingEnabled(label));
        assertEquals(AiSListFilterData.MARK_MODE_OFF, data.getMarkMode(label));
        assertEquals(AiSListFilterData.MARK_COLOR_OFF, data.getMarkColor(label));

        for (int section = 0; section < AiSListFilterData.SECTION_COUNT; section++) {
            assertFalse(data.isSectionChecked(label, section));
        }
    }

    @Test
    public void youTubeLabelSurvivesRestart() {
        AiSListFilterData data = getData();
        int label = AiSListFilterData.LIST_YOUTUBE_LABEL;

        data.setHideEnabled(label, AiSListFilterData.SECTION_CHANNEL_GROUPS, true);
        data.setHideEnabled(label, AiSListFilterData.SECTION_HOME, true);
        data.setMarkMode(label, AiSListFilterData.MARK_MODE_ALL);
        data.setMarkColor(label, AiSListFilterData.MARK_COLOR_BLUE);
        ShadowLooper.shadowMainLooper().idle(); // saved right away
        AiSListFilterData.resetInstanceForTesting();
        AiSListFilterData restored = getData();

        assertTrue(restored.isSectionChecked(label, AiSListFilterData.SECTION_CHANNEL_GROUPS));
        assertTrue(restored.isSectionChecked(label, AiSListFilterData.SECTION_HOME));
        assertFalse(restored.isSectionChecked(label, AiSListFilterData.SECTION_SEARCH));
        assertEquals(AiSListFilterData.MARK_MODE_ALL, restored.getMarkMode(label));
        assertEquals(AiSListFilterData.MARK_COLOR_BLUE, restored.getMarkColor(label));
        // Never set, after the last value that was
        assertFalse(restored.isLabelNoticeEnabled());
        assertAiSListUntouched(restored);
    }

    /**
     * The player's toast of the label (see SuggestionsController) is off until it's turned on, whatever the label is set to
     */
    @Test
    public void labelNoticeIsOffUntilTurnedOn() {
        AiSListFilterData data = getData();
        int label = AiSListFilterData.LIST_YOUTUBE_LABEL;

        assertFalse(data.isLabelNoticeEnabled());

        data.setEverythingEnabled(label, true);
        data.setMarkMode(label, AiSListFilterData.MARK_MODE_ALL);
        data.setMarkColor(label, AiSListFilterData.MARK_COLOR_BLUE);
        assertFalse(data.isLabelNoticeEnabled());

        data.setLabelNoticeEnabled(true);

        assertTrue(data.isLabelNoticeEnabled());
        // Has a value of its own: the label is still on, as it was set
        assertTrue(data.isUsed(label));
        assertTrue(data.isEverythingEnabled(label));
        assertEquals(AiSListFilterData.MARK_MODE_ALL, data.getMarkMode(label));
        assertEquals(AiSListFilterData.MARK_COLOR_BLUE, data.getMarkColor(label));
        assertAiSListUntouched(data);

        data.setLabelNoticeEnabled(false);
        assertFalse(data.isLabelNoticeEnabled());
    }

    @Test
    public void labelNoticeSurvivesRestart() {
        int label = AiSListFilterData.LIST_YOUTUBE_LABEL;

        getData().setLabelNoticeEnabled(true);
        ShadowLooper.shadowMainLooper().idle(); // saved right away
        AiSListFilterData.resetInstanceForTesting();
        AiSListFilterData restored = getData();

        assertTrue(restored.isLabelNoticeEnabled());
        // The values before it were never set: they come back as their defaults
        assertFalse(restored.isUsed(label));
        assertEquals(AiSListFilterData.MARK_MODE_OFF, restored.getMarkMode(label));
        assertEquals(AiSListFilterData.MARK_COLOR_OFF, restored.getMarkColor(label));
        assertAiSListUntouched(restored);

        restored.setLabelNoticeEnabled(false);
        ShadowLooper.shadowMainLooper().idle();
        AiSListFilterData.resetInstanceForTesting();

        assertFalse(getData().isLabelNoticeEnabled());
    }

    /**
     * On somewhere: what the player goes by to say a video is labelled (see SuggestionsController)
     */
    @Test
    public void listIsUsedWithEverythingOrASection() {
        AiSListFilterData data = getData();
        int label = AiSListFilterData.LIST_YOUTUBE_LABEL;

        assertFalse(data.isUsed(label));

        data.setHideEnabled(label, AiSListFilterData.SECTION_HISTORY, true);
        assertTrue(data.isUsed(label));
        assertFalse(data.isUsed(AiSListFilterData.LIST_BLOCKLIST));

        data.setHideEnabled(label, AiSListFilterData.SECTION_HISTORY, false);
        data.setEverythingEnabled(label, true);
        assertTrue(data.isUsed(label));
    }

    @Test
    public void youTubeLabelCountsAsSetToHide() {
        AiSListFilterData data = getData();
        int label = AiSListFilterData.LIST_YOUTUBE_LABEL;

        // Only marks in the mark only sections
        data.setHideEnabled(label, AiSListFilterData.SECTION_WATCH_LATER, true);
        assertFalse(data.isSetToHide());
        assertFalse(data.isSetToHide(label));

        data.setHideEnabled(label, AiSListFilterData.SECTION_SEARCH, true);
        assertTrue(data.isSetToHide());
        assertTrue(data.isSetToHide(label));
        assertFalse(data.isSetToHide(AiSListFilterData.LIST_BLOCKLIST));

        data.setMarkMode(label, AiSListFilterData.MARK_MODE_ALL);
        assertFalse(data.isSetToHide());
    }

    private static void assertAiSListUntouched(AiSListFilterData data) {
        for (int list : new int[] {AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.LIST_WARNLIST}) {
            for (int section = 0; section < AiSListFilterData.SECTION_COUNT; section++) {
                assertFalse(data.isSectionChecked(list, section));
            }

            assertFalse(data.isEverythingEnabled(list));
            assertEquals(AiSListFilterData.MARK_MODE_OFF, data.getMarkMode(list));
            assertEquals(AiSListFilterData.MARK_COLOR_OFF, data.getMarkColor(list));
        }

        assertFalse(data.isQuickToggleEnabled());
        assertTrue(data.isQuickToggleHiding());
        assertFalse(data.isBlockOnReportEnabled());
        assertEquals(AiSListFilterData.REPORT_AS_ANONYMOUS, data.getReportAs());
    }

    private static void clearSaved() {
        TestAccounts.clearSaved(getPrefs(), AiSListFilterData.class.getSimpleName());
        AiSListFilterData.resetInstanceForTesting();
    }

    private static AppPrefs getPrefs() {
        return AppPrefs.instance(RuntimeEnvironment.getApplication());
    }

    private static AiSListFilterData getData() {
        return AiSListFilterData.instance(RuntimeEnvironment.getApplication());
    }
}
