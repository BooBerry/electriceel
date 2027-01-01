package com.liskovsoft.smartyoutubetv2.common.settingssearch;

import android.app.Application;

import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.BackupSettingsPresenter;
import com.liskovsoft.smartyoutubetv2.common.misc.AppDataSourceManager;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SettingsCatalogTest {
    @Test
    public void build_findsTheSettings() {
        SettingsCatalog catalog = SettingsCatalog.build(RuntimeEnvironment.getApplication());

        assertTrue("Only " + catalog.getEntries().size(), catalog.getEntries().size() > 150);
    }

    /**
     * Read from what the cards declare: no panel is made by its presenter (e.g. Backup isn't held, its auto-backups wait while it
     * is), no screen started, no message
     */
    @Test
    public void build_opensNothing() {
        Application app = RuntimeEnvironment.getApplication();

        SettingsCatalog.build(app);

        assertFalse(BackupSettingsPresenter.hasInstance());
        assertNull(Shadows.shadowOf(app).getNextStartedActivity());
        assertEquals(0, ShadowToast.shownToastCount());
        assertTrue(AppDialogPresenter.instance(app).isEmpty());
    }

    /**
     * Each card declares what it opens, a section or a panel, so the search finds what's in it. Not the two whose rows are loaded
     * in the background: Accounts, Android channels.
     */
    @Test
    public void cards_declareWhatTheyOpen() {
        Application app = RuntimeEnvironment.getApplication();
        Set<String> loaded = new HashSet<>();
        loaded.add(app.getString(R.string.settings_accounts));
        loaded.add(app.getString(R.string.home_screen_channels));
        List<String> missing = new ArrayList<>();

        checkCards(app, AppDataSourceManager.instance().getSettingItems(app), loaded, missing);

        assertTrue(missing.toString(), missing.isEmpty());
    }

    private static void checkCards(Application app, List<SettingsItem> cards, Set<String> loaded, List<String> missing) {
        for (SettingsItem card : cards) {
            if (card.getCards() != null) {
                checkCards(app, card.getCards().getItems(app), loaded, missing);
            } else if (card.getPanel() == null && !loaded.contains(card.title)) {
                missing.add(card.title);
            }
        }
    }

    /**
     * Not the rows of a menu greyed out in its panel: Categories, without a key of the Data API, can't be opened
     */
    @Test
    public void build_notInGreyedOutMenus() {
        Application app = RuntimeEnvironment.getApplication();
        SettingsCatalog catalog = SettingsCatalog.build(app);
        String categories = app.getString(R.string.hide_content_categories);
        boolean isListed = false;

        for (SettingEntry entry : catalog.getEntries()) {
            assertFalse(entry.toString(), categories.equals(entry.menuItemTitle));
            isListed |= categories.equals(entry.title);
        }

        // The row itself is
        assertTrue(isListed);
    }

    /**
     * It installs Electric Eel's own bridge (#86, see BridgePresenter)
     */
    @Test
    public void build_globalSearchIsListed() {
        Application app = RuntimeEnvironment.getApplication();
        String globalSearch = app.getString(R.string.enable_voice_search);
        boolean isListed = false;

        for (SettingEntry entry : SettingsCatalog.build(app).getEntries()) {
            isListed |= globalSearch.equals(entry.title);
        }

        assertTrue(isListed);
    }

    @Test
    public void search_findsSubtitles() {
        SettingsCatalog catalog = SettingsCatalog.build(RuntimeEnvironment.getApplication());

        List<SettingEntry> found = SettingsSearch.find(catalog.getEntries(), "subtitles", 10);

        assertFalse(found.isEmpty());
        assertTrue(found.get(0).toString(), found.get(0).toString().toLowerCase().contains("subtitle"));
    }

    /**
     * Names that start with the text typed first, any case; the words in any order find the same settings
     */
    @Test
    public void search_matchesTheWordsInAnyOrder() {
        SettingsCatalog catalog = SettingsCatalog.build(RuntimeEnvironment.getApplication());
        List<SettingEntry> entries = catalog.getEntries();

        List<SettingEntry> shorts = SettingsSearch.find(entries, "  HIDE   Shorts ", 50);
        assertFalse(shorts.isEmpty());
        assertTrue(shorts.get(0).title, shorts.get(0).title.toLowerCase().startsWith("hide shorts"));

        List<SettingEntry> all = SettingsSearch.find(entries, "hide shorts", entries.size());
        List<SettingEntry> reversed = SettingsSearch.find(entries, "shorts hide", entries.size());
        assertEquals(new HashSet<>(all), new HashSet<>(reversed));
        assertTrue(SettingsSearch.find(entries, "zzqx", 50).isEmpty());

        // Music isn't a setting's name: a choice of Set-up sections
        assertFalse(SettingsSearch.find(entries, "music", 50).isEmpty());
    }

    /**
     * In the menu a row of a panel opens: Hide content, then Shorts
     */
    @Test
    public void build_rowsOfMenus() {
        SettingsCatalog catalog = SettingsCatalog.build(RuntimeEnvironment.getApplication());
        SettingEntry everywhere = null;

        for (SettingEntry entry : catalog.getEntries()) {
            if (entry.title.equals("Hide shorts everywhere")) {
                everywhere = entry;
            }
        }

        assertNotNull(everywhere);
        assertEquals("Shorts", everywhere.menuItemTitle);
        assertEquals(SettingEntry.KIND_TOGGLE, everywhere.kind);
        assertEquals("Hide shorts everywhere", SettingsSearch.find(catalog.getEntries(), "hide shorts everywhere", 3).get(0).title);
    }

    /**
     * The items of the list a button opens to put in order: Settings isn't one of the Sidebar order, it's always last
     */
    @Test
    public void build_itemsOfOrderLists() {
        SettingsCatalog catalog = SettingsCatalog.build(RuntimeEnvironment.getApplication());
        SettingEntry order = null;

        for (SettingEntry entry : catalog.getEntries()) {
            if (entry.title.equals("Order of the sidebar")) {
                order = entry;
            }
        }

        assertNotNull(order);
        assertFalse(order.choices.isEmpty());
        assertTrue(order.choices.toString(), order.choices.contains("Home"));
        assertFalse(order.choices.contains("Settings"));
    }

    /**
     * The clocks of the player and the time of its controls bar are in the Time options of the player (were in the User interface's
     * Time options and the player's Show options). Home's clock stays in the User interface.
     */
    @Test
    public void build_timeOfThePlayerInItsTimeOptions() {
        Application app = RuntimeEnvironment.getApplication();
        SettingsCatalog catalog = SettingsCatalog.build(app);
        String player = app.getString(R.string.settings_player);
        String ui = app.getString(R.string.settings_main_ui);
        String time = app.getString(R.string.settings_time_options);

        for (int titleId : new int[] {R.string.player_corner_clock, R.string.player_corner_ending_time, R.string.player_corner_clocks_auto_hide,
                R.string.player_corner_clocks_button, R.string.player_show_ending_time}) {
            String title = app.getString(titleId);
            int found = 0;

            for (SettingEntry entry : catalog.getEntries()) {
                if (entry.title.equals(title)) {
                    found++;
                    assertEquals(entry.toString(), player, entry.path.get(0));
                    assertTrue(entry.toString(), entry.path.contains(time));
                    assertFalse(entry.toString(), entry.path.contains(app.getString(R.string.settings_show_options)));
                }
            }

            assertEquals(title, 1, found);
        }

        SettingEntry homeClock = null;

        for (SettingEntry entry : catalog.getEntries()) {
            if (entry.title.equals(app.getString(R.string.app_corner_clock))) {
                homeClock = entry;
            }
        }

        assertNotNull(homeClock);
        assertEquals(homeClock.toString(), ui, homeClock.path.get(0));
        assertTrue(homeClock.toString(), homeClock.path.contains(time));
    }

    /**
     * #91: the removal of the watched videos from Watch later is in a Watch later card of the User interface, not in Hide content
     * or in Content filtering
     */
    @Test
    public void build_removeWatchedInTheWatchLaterCardOfTheUserInterface() {
        Application app = RuntimeEnvironment.getApplication();
        SettingsCatalog catalog = SettingsCatalog.build(app);
        String title = app.getString(R.string.remove_watched_videos_automatically);
        SettingEntry found = null;

        for (SettingEntry entry : catalog.getEntries()) {
            if (entry.title.equals(title)) {
                assertNull(entry.toString(), found);
                found = entry;
            }
        }

        assertNotNull(found);
        assertEquals(found.toString(), app.getString(R.string.settings_main_ui), found.path.get(0));
        assertEquals(found.toString(), app.getString(R.string.watch_later), found.path.get(found.path.size() - 1));
    }

    /**
     * The clocks button is in the player buttons too, as the other buttons
     */
    @Test
    public void build_clocksButtonInThePlayerButtons() {
        Application app = RuntimeEnvironment.getApplication();
        SettingsCatalog catalog = SettingsCatalog.build(app);
        SettingEntry button = null;

        for (SettingEntry entry : catalog.getEntries()) {
            if (entry.title.equals(app.getString(R.string.action_auto_hide_clocks))) {
                button = entry;
            }
        }

        assertNotNull(button);
        assertEquals(SettingEntry.KIND_TOGGLE, button.kind);
        assertTrue(button.toString(), button.path.contains(app.getString(R.string.player_buttons)));
    }

    /**
     * The rows of the list a button opens: Music, in Set-up sections of the Sidebar
     */
    @Test
    public void build_rowsOfButtonLists() {
        SettingsCatalog catalog = SettingsCatalog.build(RuntimeEnvironment.getApplication());
        SettingEntry music = null;

        for (SettingEntry entry : catalog.getEntries()) {
            if (entry.title.equals("Music") && entry.path.contains("Set-up sections")) {
                music = entry;
            }
        }

        assertNotNull(music);
        assertEquals("Set-up sections", music.menuItemTitle);
        assertEquals(SettingEntry.KIND_TOGGLE, music.kind);
    }

    /**
     * The app in Russian: a setting is found by its English name too, after the ones found in Russian
     */
    @Test
    @Config(qualifiers = "ru")
    public void search_byTheEnglishName() {
        Application app = RuntimeEnvironment.getApplication();
        List<SettingEntry> entries = SettingsCatalog.build(app).getEntries();
        String buffer = app.getString(R.string.video_buffer);
        String subtitles = app.getString(R.string.subtitle_category_title);
        assertEquals("Видеобуфер", buffer);

        assertTrue(titles(SettingsSearch.find(entries, "buffer", 50)).contains(buffer));
        assertTrue(titles(SettingsSearch.find(entries, "subtitles", 50)).contains(subtitles));
        // In Russian as before
        assertEquals(buffer, SettingsSearch.find(entries, "видеобуф", 50).get(0).title);
        // Two words, one in each language
        assertTrue(titles(SettingsSearch.find(entries, "буфер video", 50)).contains(buffer));
    }

    /**
     * Only read when the app isn't in English
     */
    @Test
    public void englishNames_notInEnglish() {
        Application app = RuntimeEnvironment.getApplication();

        assertNull(SettingsEnglishNames.create(app));

        for (SettingEntry entry : SettingsCatalog.build(app).getEntries()) {
            assertNull(entry.toString(), entry.withEnglish);
        }
    }

    /**
     * A name made of several strings isn't one of the English names: found in Russian
     */
    @Test
    @Config(qualifiers = "ru")
    public void englishNames_namesMadeOfStrings() {
        Application app = RuntimeEnvironment.getApplication();
        SettingsEnglishNames english = SettingsEnglishNames.create(app);
        assertNotNull(english);
        List<SettingEntry> entries = SettingsCatalog.build(app).getEntries();
        SettingEntry exit = null;

        for (SettingEntry entry : entries) {
            if (entry.title.startsWith(app.getString(R.string.player_exit_shortcut) + ":")) {
                exit = entry;
            }
        }

        assertNotNull(exit);
        assertTrue(english.get(exit.texts.titles).isEmpty());
        assertTrue(SettingsSearch.find(entries, exit.title, 50).contains(exit));
    }

    private static Set<String> titles(List<SettingEntry> entries) {
        Set<String> result = new HashSet<>();

        for (SettingEntry entry : entries) {
            result.add(entry.title);
        }

        return result;
    }
}
