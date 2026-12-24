package com.liskovsoft.smartyoutubetv2.common.app.presenters.settings;

import android.app.Application;

import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsPanel;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.AutoFrameRateController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.service.SidebarServiceTesting;
import com.liskovsoft.smartyoutubetv2.common.misc.AppDataSourceManager;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.utils.AppDialogUtil;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertTrue;

/**
 * The checked lists of the settings are switches, one per setting, but for the lists of what to hide (Content Filtering: Hide
 * content, Hide or mark content, AI filtering) and Home rows: there a checkbox picks where or what, and only the quick toggles are switches.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SettingsTogglesTest {
    /**
     * Menus open menus: the rows of Hide content's Shorts, of Hide or mark content's Collaborations and their Sections
     */
    private static final int MAX_MENU_DEPTH = 3;

    /**
     * The panels made the sidebar: dropped, or it writes its sidebar into the profiles of the tests run after this one (e.g.
     * AppPrefsSharedProfilesTest)
     */
    @After
    public void tearDown() {
        SidebarServiceTesting.reset();
    }

    @Test
    public void checkedLists_areSwitches_butTheHideLists() {
        Application app = RuntimeEnvironment.getApplication();
        Set<String> hideCards = new HashSet<>(Arrays.asList(app.getString(R.string.hide_unwanted_content),
                app.getString(R.string.content_filtering_filtering), app.getString(R.string.ai_filtering)));
        // Picked from what can be in Home: checkboxes too
        Set<String> checkboxLists = new HashSet<>(Arrays.asList(app.getString(R.string.home_rows)));
        Walk walk = new Walk(app.getString(R.string.quick_toggle), hideCards, checkboxLists);

        walk.cards(app, AppDataSourceManager.instance().getSettingItems(app), "", false);

        assertTrue(walk.wrong.toString(), walk.wrong.isEmpty());
        // Each kind was looked at: the sweep can't pass on nothing found
        assertTrue("Switches: " + walk.switches, walk.switches > 100);
        assertTrue("Checkboxes: " + walk.checkboxes, walk.checkboxes > 20);
    }

    /**
     * The lists the player shows too, and the speed list's, opened from a button (not a declared panel)
     */
    @Test
    public void sharedLists_areSwitches() {
        Application app = RuntimeEnvironment.getApplication();
        List<OptionCategory> lists = Arrays.asList(
                AutoFrameRateController.createAutoFrameRateCategory(app, PlayerData.instance(app)),
                AppDialogUtil.createAudioDelayCategory(app),
                AppDialogUtil.createSpeedMiscCategory(app));

        for (OptionCategory list : lists) {
            assertTrue(list.title.toString(), list.type == OptionCategory.TYPE_CHECKBOX_LIST && !list.options.isEmpty());

            for (OptionItem item : list.options) {
                assertTrue(list.title + ": " + item.getTitle(), item.isToggle());
            }
        }
    }

    private static final class Walk {
        private final String mQuickToggle;
        private final Set<String> mHideCards;
        private final Set<String> mCheckboxLists;
        private final List<String> wrong = new ArrayList<>();
        private int switches;
        private int checkboxes;

        private Walk(String quickToggle, Set<String> hideCards, Set<String> checkboxLists) {
            mQuickToggle = quickToggle;
            mHideCards = hideCards;
            mCheckboxLists = checkboxLists;
        }

        private void cards(Application app, List<SettingsItem> cards, String path, boolean isHide) {
            for (SettingsItem card : cards) {
                String cardPath = path + "/" + card.title;
                boolean isHideCard = isHide || mHideCards.contains(card.title);

                if (card.getCards() != null) {
                    cards(app, card.getCards().getItems(app), cardPath, isHideCard);
                } else if (card.getPanel() != null) {
                    panel(card.getPanel(), cardPath, isHideCard, 0);
                }
            }
        }

        private void panel(SettingsPanel panel, String path, boolean isHide, int depth) {
            for (OptionCategory category : SettingsPanel.collect(panel)) {
                if (category.options == null) {
                    continue;
                }

                for (OptionItem item : category.options) {
                    if (item.isMenu() && item.getPanel() != null && depth < MAX_MENU_DEPTH) {
                        panel(item.getPanel(), path + "/" + item.getTitle(), isHide, depth + 1);
                    }

                    if (category.type != OptionCategory.TYPE_CHECKBOX_LIST || !isCheckable(item)) {
                        continue;
                    }

                    String where = path + "/" + category.title + ": " + item.getTitle();
                    boolean isCheckboxList = isHide || mCheckboxLists.contains(String.valueOf(category.title));

                    if (item.isToggle()) {
                        switches++;

                        // Only the quick toggles are switches among what to hide
                        if (isCheckboxList && !mQuickToggle.contentEquals(item.getTitle())) {
                            wrong.add("switch " + where);
                        }
                    } else {
                        checkboxes++;

                        if (!isCheckboxList) {
                            wrong.add("checkbox " + where);
                        }
                    }
                }
            }
        }

        private static boolean isCheckable(OptionItem item) {
            return !item.isNote() && !item.isSeparator() && !item.isLabel() && !item.isMenu() && item.getRadio() == null;
        }
    }
}
