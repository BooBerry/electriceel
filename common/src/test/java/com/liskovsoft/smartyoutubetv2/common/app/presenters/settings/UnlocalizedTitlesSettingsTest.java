package com.liskovsoft.smartyoutubetv2.common.app.presenters.settings;

import android.content.Context;
import android.text.TextUtils;

import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsPanel;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.service.SidebarServiceTesting;
import com.liskovsoft.smartyoutubetv2.common.prefs.DeArrowData;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * The unlocalized titles and DeArrow's crowdsourced ones aren't on together: in DeArrow's panel the one off is greyed out while the
 * other is on, in Card options and Misc options the unlocalized titles are, with a note that says where DeArrow's are. Each turned
 * the other off unseen, one from another panel, and Card options' turned on both (SmartTube #6693).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class UnlocalizedTitlesSettingsTest {
    @Before
    public void setUp() {
        reset();
    }

    /**
     * The panels made the sidebar: dropped, or it writes its sidebar into the profiles of the tests run after this one (as
     * SettingsTogglesTest)
     */
    @After
    public void tearDown() {
        reset();
        SidebarServiceTesting.reset();
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    /**
     * Greyed out by the other, as it's changed in the panel (see OptionItem#setDisabledBy)
     */
    @Test
    public void deArrowsPanel_eachIsGreyedOutWhileTheOtherIsOn() {
        List<OptionItem> rows = deArrowRows();
        OptionItem unlocalized = find(rows, R.string.card_unlocalized_titles);
        OptionItem crowdsourced = find(rows, R.string.crowdsoursed_titles);

        assertSame(crowdsourced, unlocalized.getDisabledBy());
        assertSame(unlocalized, crowdsourced.getDisabledBy());

        unlocalized.onSelect(true);

        assertTrue("Crowdsourced titles greyed out", crowdsourced.getDisabledBy().isSelected());
        assertFalse(unlocalized.getDisabledBy().isSelected());
    }

    /**
     * Turned on, neither turns the other off: greyed out, the other isn't turned on while it's on
     */
    @Test
    public void eitherTurnedOn_leavesTheOther() {
        getDeArrow().setReplaceTitlesEnabled(true);
        find(deArrowRows(), R.string.card_unlocalized_titles).onSelect(true);

        assertTrue(getMainUI().isUnlocalizedTitlesEnabled());
        assertTrue("Crowdsourced titles left on", getDeArrow().isReplaceTitlesEnabled());

        reset();
        getMainUI().setUnlocalizedTitlesEnabled(true);
        find(deArrowRows(), R.string.crowdsoursed_titles).onSelect(true);

        assertTrue(getDeArrow().isReplaceTitlesEnabled());
        assertTrue("Unlocalized titles left on", getMainUI().isUnlocalizedTitlesEnabled());

        reset();
        getDeArrow().setReplaceTitlesEnabled(true);
        find(cardStyleRows(), R.string.card_unlocalized_titles).onSelect(true);

        assertTrue("Crowdsourced titles left on", getDeArrow().isReplaceTitlesEnabled());
    }

    /**
     * Both on, from before: neither is greyed out, to be turned off
     */
    @Test
    public void bothOn_neitherIsGreyedOut() {
        getMainUI().setUnlocalizedTitlesEnabled(true);
        getDeArrow().setReplaceTitlesEnabled(true);

        List<OptionItem> rows = deArrowRows();

        assertNull(find(rows, R.string.card_unlocalized_titles).getDisabledBy());
        assertNull(find(rows, R.string.crowdsoursed_titles).getDisabledBy());
        assertTrue(find(cardStyleRows(), R.string.card_unlocalized_titles).isEnabled());
    }

    @Test
    public void cardOptions_greyOutTheUnlocalizedTitlesWhileDeArrowsAreOn_withTheNoteLast() {
        getDeArrow().setReplaceTitlesEnabled(true);
        String note = getContext().getString(R.string.setting_needs_other_off, getContext().getString(R.string.crowdsoursed_titles),
                getContext().getString(R.string.settings_main_ui) + " > " + getContext().getString(R.string.dearrow_provider),
                getContext().getString(R.string.card_unlocalized_titles));

        for (List<OptionItem> rows : Collections.singletonList(cardStyleRows())) {
            assertFalse("Greyed out", find(rows, R.string.card_unlocalized_titles).isEnabled());

            OptionItem last = rows.get(rows.size() - 1);

            assertTrue("A note, last in the list", last.isNote());
            assertEquals(note, String.valueOf(last.getTitle()));
        }
    }

    @Test
    public void deArrowsOff_theUnlocalizedTitlesArentGreyedOut_noNote() {
        for (List<OptionItem> rows : Collections.singletonList(cardStyleRows())) {
            assertTrue(find(rows, R.string.card_unlocalized_titles).isEnabled());
            assertFalse(rows.get(rows.size() - 1).isNote());
        }
    }

    /**
     * It was in both
     */
    @Test
    public void notInTheMiscOptionsToo() {
        for (OptionItem item : miscRows()) {
            assertFalse(TextUtils.equals(getContext().getString(R.string.card_unlocalized_titles), item.getTitle()));
        }
    }

    /**
     * DeArrow's switches, one per category (see DeArrowSettingsPresenter#appendSwitches)
     */
    private static List<OptionItem> deArrowRows() {
        return items(SettingsPanel.collect(rows -> DeArrowSettingsPresenter.instance(getContext()).appendRows(rows)), null);
    }

    private static List<OptionItem> miscRows() {
        return items(SettingsPanel.collect(rows -> MainUISettingsPresenter.instance(getContext()).appendMiscRows(rows)),
                getContext().getString(R.string.settings_misc_options));
    }

    private static List<OptionItem> cardStyleRows() {
        return items(SettingsPanel.collect(rows -> MainUISettingsPresenter.instance(getContext()).appendCardsRows(rows)),
                getContext().getString(R.string.cards_style));
    }

    /**
     * @param title the list's, null for every category's items
     */
    private static List<OptionItem> items(List<OptionCategory> categories, String title) {
        List<OptionItem> result = new ArrayList<>();

        for (OptionCategory category : categories) {
            if (category.options != null && (title == null || TextUtils.equals(title, category.title))) {
                result.addAll(category.options);
            }
        }

        assertFalse(String.valueOf(title), result.isEmpty());

        return result;
    }

    private static OptionItem find(List<OptionItem> rows, int titleId) {
        String title = getContext().getString(titleId);

        for (OptionItem item : rows) {
            if (TextUtils.equals(title, item.getTitle())) {
                return item;
            }
        }

        throw new AssertionError("No row " + title);
    }

    private static void reset() {
        getMainUI().setUnlocalizedTitlesEnabled(false);
        getDeArrow().setReplaceTitlesEnabled(false);
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }

    private static MainUIData getMainUI() {
        return MainUIData.instance(getContext());
    }

    private static DeArrowData getDeArrow() {
        return DeArrowData.instance(getContext());
    }
}
