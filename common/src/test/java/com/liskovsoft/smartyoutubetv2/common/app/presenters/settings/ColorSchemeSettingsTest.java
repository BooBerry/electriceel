package com.liskovsoft.smartyoutubetv2.common.app.presenters.settings;

import android.content.Context;
import android.text.TextUtils;

import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsPanel;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.service.SidebarServiceTesting;
import com.liskovsoft.smartyoutubetv2.common.misc.Skins;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData.ColorScheme;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * User interface > Theme: each theme says its colors, as the skin in use shows it (#285)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ColorSchemeSettingsTest {
    private static final int SUNSET_SCHEME_ID = 20;
    private int mSkinId;
    private ColorScheme mColorScheme;

    @Before
    public void setUp() {
        mSkinId = getMainUI().getSkinId();
        // The one picked: with the classic skin applied, as here, Electric Blue Gradient (the default) is given as Electric Blue
        Skins.setProvider((Skins.Provider) Proxy.newProxyInstance(Skins.Provider.class.getClassLoader(),
                new Class<?>[] {Skins.Provider.class}, (proxy, method, args) -> MainUIData.SKIN_HYBRID));
        mColorScheme = getMainUI().getColorScheme();
        Skins.setProvider(null);
    }

    /**
     * The panel made the sidebar: dropped, or it writes its sidebar into the profiles of the tests run after this one (as
     * SettingsTogglesTest)
     */
    @After
    public void tearDown() {
        getMainUI().setSkinId(mSkinId);
        getMainUI().setColorScheme(mColorScheme);
        SidebarServiceTesting.reset();
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    /**
     * Named by the background and the side menu; the black ones that aren't OLED themes come before those
     */
    @Test
    public void classicListsTheThemesInOrder() {
        getMainUI().setSkinId(MainUIData.SKIN_CLASSIC);
        getMainUI().setColorScheme(getScheme(MainUIData.COLOR_SCHEME_ELECTRIC_BLUE));

        assertEquals(Arrays.asList("Navy / Dark Blue (Electric Blue)", "Dark Grey / Red", "Black / Dark Grey", "Dark Grey / Teal",
                "Black / Dark Grey", "Dark Grey / Grey", "Black / Red", "Black", "Black / Dark Grey (OLED)", "Black / Teal (OLED)",
                "Black / Dark Grey (OLED)"), titles(themeRows()));
    }

    @Test
    public void classicThemesEachSayTheirOwnColors() {
        getMainUI().setSkinId(MainUIData.SKIN_CLASSIC);
        getMainUI().setColorScheme(getScheme(MainUIData.COLOR_SCHEME_ELECTRIC_BLUE));
        Set<String> descriptions = new HashSet<>();

        for (OptionItem row : themeRows()) {
            assertFalse(row.getTitle().toString(), TextUtils.isEmpty(row.getDescription()));
            assertTrue(row.getTitle().toString(), descriptions.add(row.getDescription().toString()));
        }
    }

    /**
     * As the other themes with an accent do
     */
    @Test
    public void oledThemesNameTheirAccent() {
        getMainUI().setSkinId(MainUIData.SKIN_CLASSIC);
        getMainUI().setColorScheme(getScheme(MainUIData.COLOR_SCHEME_ELECTRIC_BLUE));
        List<String> descriptions = new ArrayList<>();

        for (OptionItem row : themeRows()) {
            if (row.getTitle().toString().endsWith("(OLED)")) {
                descriptions.add(row.getDescription().toString());
            }
        }

        assertEquals(Arrays.asList("Black and dark grey, red accent, no logo", "Black and teal, teal accent, no logo",
                "Black and dark grey, aqua accent, no logo"), descriptions);
    }

    /**
     * A gradient theme picked in another skin stays in the classic list, which shows it as Dark Grey
     */
    @Test
    public void classicSaysAGradientThemeIsDarkGrey() {
        getMainUI().setSkinId(MainUIData.SKIN_CLASSIC);
        getMainUI().setColorScheme(getScheme(SUNSET_SCHEME_ID));
        List<OptionItem> rows = themeRows();
        OptionItem sunset = rows.get(rows.size() - 1);

        assertEquals(getContext().getString(R.string.color_scheme_sunset), sunset.getTitle());
        assertEquals(getContext().getString(R.string.color_scheme_dark_grey_desc), sunset.getDescription());
    }

    /**
     * All of them there, the gradients and Custom too
     */
    @Test
    public void themesOfTheOtherSkinsEachSayTheirOwnColors() {
        for (int skinId : new int[] {MainUIData.SKIN_MODERN, MainUIData.SKIN_HYBRID, MainUIData.SKIN_HYBRID_CLASSIC_PLAYER}) {
            getMainUI().setSkinId(skinId);
            List<OptionItem> rows = themeRows();
            Set<String> descriptions = new HashSet<>();

            assertEquals(getMainUI().getColorSchemes().size(), rows.size());

            for (OptionItem row : rows) {
                assertFalse(row.getTitle().toString(), TextUtils.isEmpty(row.getDescription()));
                assertTrue(row.getTitle().toString(), descriptions.add(row.getDescription().toString()));
            }
        }
    }

    /**
     * Graphite is only in the other skins (#296): the classic list has it only while it's the one picked, as the gradients, and
     * says it's Black / Dark Grey, which it is there
     */
    @Test
    public void classicListsGraphiteOnlyWhenPicked() {
        getMainUI().setSkinId(MainUIData.SKIN_CLASSIC);
        getMainUI().setColorScheme(getScheme(MainUIData.COLOR_SCHEME_ELECTRIC_BLUE));
        String graphite = getContext().getString(R.string.color_scheme_graphite);

        assertFalse(titles(themeRows()).contains(graphite));

        getMainUI().setColorScheme(getScheme(MainUIData.COLOR_SCHEME_GRAPHITE));
        List<OptionItem> rows = themeRows();
        OptionItem row = rows.get(titles(rows).indexOf(graphite));

        assertTrue(row.isSelected());
        assertEquals(getContext().getString(R.string.color_scheme_dark_grey_desc), row.getDescription());
    }

    /**
     * The other skins list Graphite after Black / Dark Grey, the modern skin's Dark Grey before #285, with its own colors
     */
    @Test
    public void otherSkinsListGraphiteAfterBlackDarkGrey() {
        getMainUI().setColorScheme(getScheme(MainUIData.COLOR_SCHEME_ELECTRIC_BLUE));

        for (int skinId : new int[] {MainUIData.SKIN_MODERN, MainUIData.SKIN_HYBRID, MainUIData.SKIN_HYBRID_CLASSIC_PLAYER}) {
            getMainUI().setSkinId(skinId);
            List<OptionItem> rows = themeRows();
            List<String> titles = titles(rows);
            int graphite = titles.indexOf(getContext().getString(R.string.color_scheme_graphite));

            assertEquals("Skin " + skinId, titles.indexOf("Black / Dark Grey") + 1, graphite);
            assertEquals("Skin " + skinId, "All dark grey, red accent", rows.get(graphite).getDescription());
        }
    }

    /**
     * A flat theme has the same colors in every skin (see SkinThemesTest), and says so. Not Graphite, which is Black / Dark Grey
     * in the classic skin (see classicListsGraphiteOnlyWhenPicked).
     */
    @Test
    public void flatThemesSayTheSameInEverySkin() {
        for (ColorScheme scheme : getMainUI().getColorSchemes()) {
            if (scheme.isModernOnly()) {
                continue;
            }

            int expected = scheme.getDescriptionResId(MainUIData.SKIN_CLASSIC);

            for (int skinId : new int[] {MainUIData.SKIN_MODERN, MainUIData.SKIN_HYBRID, MainUIData.SKIN_HYBRID_CLASSIC_PLAYER}) {
                assertEquals("Scheme " + scheme.id + ", skin " + skinId, expected, scheme.getDescriptionResId(skinId));
            }
        }
    }

    /**
     * Two themes with one name (Dark Grey and Dark Blue are black and dark grey, their accents differ) are both picked: each row
     * sets its own
     */
    @Test
    public void themesWithOneNameArePickedApart() {
        getMainUI().setSkinId(MainUIData.SKIN_CLASSIC);

        for (int id : new int[] {1, 6, 3, 7}) {
            getMainUI().setColorScheme(getScheme(MainUIData.COLOR_SCHEME_ELECTRIC_BLUE));
            ColorScheme scheme = getScheme(id);
            String description = getContext().getString(scheme.getDescriptionResId(MainUIData.SKIN_CLASSIC));

            for (OptionItem row : themeRows()) {
                if (TextUtils.equals(description, row.getDescription())) {
                    row.onSelect(true);
                }
            }

            assertEquals(id, getMainUI().getColorScheme().id);
        }
    }

    private static List<OptionItem> themeRows() {
        String title = getContext().getString(R.string.color_scheme);

        for (OptionCategory category : SettingsPanel.collect(rows -> MainUISettingsPresenter.instance(getContext()).appendColorsRows(rows))) {
            if (TextUtils.equals(title, category.title)) {
                return category.options;
            }
        }

        throw new AssertionError("No list " + title);
    }

    private static List<String> titles(List<OptionItem> rows) {
        List<String> titles = new ArrayList<>();

        for (OptionItem row : rows) {
            titles.add(row.getTitle().toString());
        }

        return titles;
    }

    private static ColorScheme getScheme(int id) {
        for (ColorScheme scheme : getMainUI().getColorSchemes()) {
            if (scheme.id == id) {
                return scheme;
            }
        }

        throw new AssertionError("No scheme " + id);
    }

    private static MainUIData getMainUI() {
        return MainUIData.instance(getContext());
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }
}
