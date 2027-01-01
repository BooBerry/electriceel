package com.liskovsoft.smartyoutubetv2.tv.ui.skin;

import android.app.Application;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.ImageView;

import androidx.core.graphics.ColorUtils;

import com.liskovsoft.smartyoutubetv2.common.prefs.CustomTheme;
import com.liskovsoft.smartyoutubetv2.common.prefs.GradientThemes;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData.ColorScheme;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.modern.common.CustomSchemeOverlays;
import com.liskovsoft.smartyoutubetv2.tv.ui.modern.common.ModernColorScheme;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLog;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * Every color scheme works in every skin, and the classic dialogs look as they always did
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, application = Application.class)
// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
// The checkboxes are drawn to read their colors
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class SkinThemesTest {
    private static final int DARK_GREY_SCHEME_ID = 1;
    private static final int RED_SCHEME_ID = 2;
    private static final int DARK_GREY_MONOCHROME_SCHEME_ID = 5;
    private static final int BLACK_MONOCHROME_SCHEME_ID = 47;
    private static final int BLACK_SCHEME_ID = 48;
    private static final int GRAPHITE_SCHEME_ID = MainUIData.COLOR_SCHEME_GRAPHITE;

    /**
     * A new color scheme can't ship without its look in the modern skin
     */
    @Test
    public void everyColorSchemeHasAModernOverlay() {
        for (ColorScheme scheme : MainUIData.instance(getContext()).getColorSchemes()) {
            assertNotEquals("Scheme " + scheme.id, 0, ModernColorScheme.getOverlayResId(scheme.id));
        }
    }

    @Test
    public void modernOverlaysDiffer() {
        List<Integer> overlays = new ArrayList<>();

        for (ColorScheme scheme : MainUIData.instance(getContext()).getColorSchemes()) {
            int overlay = ModernColorScheme.getOverlayResId(scheme.id);
            assertFalse("Scheme " + scheme.id, overlays.contains(overlay));
            overlays.add(overlay);
        }
    }

    /**
     * Behind the cards the hybrid skin has the background of the classic screens in every scheme (e.g. the blue of
     * Electric Blue), drawn by the window and the background manager. But Graphite's, which has no classic look: its own (see
     * graphiteIsTheModernThemesDarkGrey).
     */
    @Test
    public void hybridCardScreensHaveTheClassicBackground() {
        for (ColorScheme scheme : MainUIData.instance(getContext()).getColorSchemes()) {
            if (scheme.id == GRAPHITE_SCHEME_ID) {
                continue;
            }

            int classicThemeResId = scheme.browseThemeResId > 0 ? scheme.browseThemeResId : R.style.App_Theme_Leanback_Browse;
            int expected = resolve(newTheme(classicThemeResId), R.attr.shelfBackground).data;

            Resources.Theme hybrid = newTheme(R.style.Theme_Modern);
            hybrid.applyStyle(ModernColorScheme.getOverlayResId(scheme.id), true);
            hybrid.applyStyle(R.style.ThemeOverlay_Modern_Hybrid, true);

            assertEquals("Scheme " + scheme.id, expected, resolve(hybrid, R.attr.shelfBackground).data);
            assertEquals("Scheme " + scheme.id, expected, resolve(hybrid, android.R.attr.windowBackground).data);
        }
    }

    /**
     * The flat schemes have the background and the side menu of the classic skin in every skin: their names say these two colors.
     * Not Graphite, which is only in the other skins.
     */
    @Test
    public void flatSchemesHaveTheClassicColors() {
        for (ColorScheme scheme : MainUIData.instance(getContext()).getColorSchemes()) {
            if (scheme.isModernOnly()) {
                continue;
            }

            Resources.Theme classic = newTheme(scheme.browseThemeResId > 0 ? scheme.browseThemeResId : R.style.App_Theme_Leanback_Browse);
            Resources.Theme modern = newModernTheme(scheme.id);
            String name = "Scheme " + scheme.id;

            assertEquals(name, resolve(classic, R.attr.shelfBackground).data, resolve(modern, R.attr.modernBackground).data);
            assertEquals(name, resolve(classic, R.attr.shelfBackground).data, resolve(modern, R.attr.modernShelfBackground).data);
            assertEquals(name, resolve(classic, R.attr.brandColor).data, resolve(modern, R.attr.modernBrand).data);
        }
    }

    /**
     * What covers the player's picture and the channel's artwork ends in the background, without an edge
     */
    @Test
    public void flatSchemesScrimsEndInTheBackground() {
        for (ColorScheme scheme : MainUIData.instance(getContext()).getColorSchemes()) {
            if (scheme.isGradient()) {
                continue;
            }

            Resources.Theme modern = newModernTheme(scheme.id);
            int background = resolve(modern, R.attr.modernBackground).data;

            for (int attr : new int[] {R.attr.modernPlayerScrimControls, R.attr.modernPlayerScrimSuggestions, R.attr.modernChannelScrim}) {
                Bitmap bitmap = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888);
                Drawable scrim = getContext().getResources().getDrawable(resolveResId(modern, attr), modern);
                scrim.setBounds(0, 0, 960, 540);
                scrim.draw(new Canvas(bitmap));
                String name = "Scheme " + scheme.id + " " + getContext().getResources().getResourceEntryName(attr);
                int color = bitmap.getPixel(0, 539);

                // The gradient's last row is a hair from its end
                assertEquals(name, 0xFF, Color.alpha(color), 3);
                assertEquals(name, Color.red(background), Color.red(color), 2);
                assertEquals(name, Color.green(background), Color.green(color), 2);
                assertEquals(name, Color.blue(background), Color.blue(color), 2);
            }
        }
    }

    /**
     * The modern skin has the background of the scheme's screens behind the cards
     */
    @Test
    public void modernCardScreensHaveTheModernBackground() {
        for (ColorScheme scheme : MainUIData.instance(getContext()).getColorSchemes()) {
            Resources.Theme modern = newTheme(R.style.Theme_Modern);
            modern.applyStyle(ModernColorScheme.getOverlayResId(scheme.id), true);
            int expected = resolve(modern, R.attr.modernBackground).data;

            assertEquals("Scheme " + scheme.id, expected, resolve(modern, R.attr.shelfBackground).data);
            assertEquals("Scheme " + scheme.id, expected, resolve(modern, android.R.attr.windowBackground).data);
        }
    }

    /**
     * The text area of a hybrid card is the info field of the classic cards: its colors in every scheme of a classic one, in the
     * browse screens and in the player (suggestions). Not a gradient scheme's (Custom's too): its own, tinted from its gradient
     * (see gen_gradients.py), the classic skin showing it as Dark Grey.
     */
    @Test
    public void cardTextAreasHaveTheClassicColors() {
        for (ColorScheme scheme : MainUIData.instance(getContext()).getColorSchemes()) {
            if (scheme.isGradient()) {
                continue;
            }

            int classicThemeResId = scheme.browseThemeResId > 0 ? scheme.browseThemeResId : R.style.App_Theme_Leanback_Browse;
            Resources.Theme classic = newTheme(classicThemeResId);

            for (int modernThemeResId : new int[] {R.style.Theme_Modern, R.style.Theme_Modern_Player}) {
                Resources.Theme modern = newTheme(modernThemeResId);
                modern.applyStyle(ModernColorScheme.getOverlayResId(scheme.id), true);

                for (int attr : new int[] {R.attr.cardDefaultBackground, R.attr.cardSelectedBackground}) {
                    assertEquals("Scheme " + scheme.id, resolve(classic, attr).data, resolve(modern, attr).data);
                }
            }
        }
    }

    /**
     * The dialog layouts read these attributes: in the classic themes they're the values the layouts had before. But the panel of
     * the Black schemes, which is black (see blackIsBlackOnEveryClassicSurface).
     */
    @Test
    public void classicDialogsKeepTheirLook() {
        for (int themeResId : getClassicDialogThemes()) {
            Resources.Theme theme = newTheme(themeResId);
            String name = getContext().getResources().getResourceEntryName(themeResId);

            boolean black = themeResId == R.style.App_Theme_Black_Preferences || themeResId == R.style.App_Theme_Black_Monochrome_Preferences;

            assertEquals(name, black ? R.color.scheme_black : R.color.lb_preference_decor_list_background,
                    resolveResId(theme, R.attr.modernPrefPanelBackground));
            assertEquals(name, R.color.lb_preference_item_primary_text_color, resolveResId(theme, R.attr.modernPrefItemTextColor));
            assertEquals(name, R.color.comments_bg, resolveResId(theme, R.attr.modernPrefChatBubble));
            assertEquals(name, R.color.comments_bg_pressed, resolveResId(theme, R.attr.modernPrefChatBubbleFocused));
            assertSameValue(name, theme, R.attr.defaultBrandColor, R.attr.modernPrefTitleBackground);
            assertSameValue(name, theme, android.R.attr.listChoiceIndicatorMultiple, R.attr.modernPrefCheckBox);
            assertSameValue(name, theme, android.R.attr.listChoiceIndicatorSingle, R.attr.modernPrefRadioButton);
            // The list rows take the theme's own radio button and checkbox, as the library's rows do
            assertSameValue(name, theme, android.R.attr.radioButtonStyle, R.attr.modernPrefRadioButtonStyle);
            assertSameValue(name, theme, android.R.attr.checkboxStyle, R.attr.modernPrefCheckBoxStyle);

            TypedValue duplicateState = resolve(theme, R.attr.modernPrefDuplicateState);
            assertEquals(name, TypedValue.TYPE_INT_BOOLEAN, duplicateState.type);
            assertEquals(name, 0, duplicateState.data);
        }
    }

    /**
     * The Black schemes are black in the classic skin: behind the cards, the cards, the side panels, and the two sides of Sign in
     * and Add device, whose theme the scheme's goes over (see MotherActivity.initTheme). Black (monochrome) all over: its sidebar
     * and the title of its side panels too, which are red in Black (see blackHasTheRedOfRed).
     */
    @Test
    public void blackIsBlackOnEveryClassicSurface() {
        for (int id : new int[] {BLACK_SCHEME_ID, BLACK_MONOCHROME_SCHEME_ID}) {
            ColorScheme black = getScheme(id);
            Resources.Theme guidedStep = newTheme(R.style.App_Theme_Leanback_GuidedStep);
            guidedStep.applyStyle(black.browseThemeResId, true);

            assertBlack(newTheme(black.browseThemeResId), android.R.attr.windowBackground, R.attr.shelfBackground,
                    R.attr.cardDefaultBackground);
            assertBlack(newTheme(black.playerThemeResId), android.R.attr.windowBackground, R.attr.shelfBackground,
                    R.attr.cardDefaultBackground);
            assertBlack(newTheme(black.settingsThemeResId), R.attr.modernPrefPanelBackground);
            assertBlack(guidedStep, android.R.attr.windowBackground, R.attr.guidedStepBackground, R.attr.guidedActionsBackground);
        }

        ColorScheme monochrome = getScheme(BLACK_MONOCHROME_SCHEME_ID);
        assertBlack(newTheme(monochrome.browseThemeResId), R.attr.brandColor);
        assertBlack(newTheme(monochrome.settingsThemeResId), R.attr.modernPrefTitleBackground);
        assertBlack(newModernTheme(BLACK_MONOCHROME_SCHEME_ID), R.attr.modernBackground, R.attr.modernBrand);
    }

    /**
     * Black is black and red, as Red is dark grey and red (#285): the sidebar and the title of the side panels of the classic
     * skin, and the expanded rail of the others
     */
    @Test
    public void blackHasTheRedOfRed() {
        ColorScheme black = getScheme(BLACK_SCHEME_ID);
        ColorScheme red = getScheme(RED_SCHEME_ID);

        assertSameValues(red.browseThemeResId, black.browseThemeResId, R.attr.brandColor);
        assertSameValues(red.settingsThemeResId, black.settingsThemeResId, R.attr.modernPrefTitleBackground);
        assertEquals(getContext().getColor(R.color.dark_red), resolve(newTheme(black.browseThemeResId), R.attr.brandColor).data);

        Resources.Theme modern = newModernTheme(BLACK_SCHEME_ID);
        assertBlack(modern, R.attr.modernBackground, R.attr.modernShelfBackground);
        assertEquals(resolve(newModernTheme(RED_SCHEME_ID), R.attr.modernBrand).data, resolve(modern, R.attr.modernBrand).data);
    }

    /**
     * What's colored in Black's classic screens has the red of Dark Grey (#285): the search button, the watched part of the cards,
     * the seek bar, the player's buttons that are on, and the radio buttons and the checkboxes of the side panels. Its logo and
     * its white focused cards too: it isn't an OLED scheme.
     */
    @Test
    public void blackHasTheRedOfDarkGrey() {
        ColorScheme black = getScheme(BLACK_SCHEME_ID);
        ColorScheme darkGrey = getScheme(DARK_GREY_SCHEME_ID);

        assertSameValues(darkGrey.browseThemeResId, black.browseThemeResId, R.attr.brandAccentColor, R.attr.cardProgressStyle,
                R.attr.appLogo, R.attr.cardSelectedBackground, android.R.attr.colorAccent);
        assertSameValues(darkGrey.playerThemeResId, black.playerThemeResId, R.attr.playbackProgressPrimaryColor,
                R.attr.playbackProgressSecondaryColor, R.attr.playbackControlsIconHighlightColor, R.attr.cardProgressStyle,
                R.attr.cardSelectedBackground, android.R.attr.colorAccent);
        assertSameValues(darkGrey.settingsThemeResId, black.settingsThemeResId, android.R.attr.colorAccent);
        assertEquals(getContext().getColor(R.color.semi_red), resolve(newTheme(black.browseThemeResId), android.R.attr.colorAccent).data);
    }

    /**
     * A classic scheme has the same accent (#285) on Home and the other screens with cards (their loading circle) as in its side
     * panels (the radio buttons and the checkboxes). Not the default scheme's teal, nor Dark Grey's red in Dark Grey (monochrome).
     */
    @Test
    public void classicAccentIsTheSameOnHomeAsInThePanels() {
        for (ColorScheme scheme : MainUIData.instance(getContext()).getColorSchemes()) {
            Resources.Theme browse = newTheme(scheme.browseThemeResId > 0 ? scheme.browseThemeResId : R.style.App_Theme_Leanback_Browse);
            Resources.Theme panel = newTheme(scheme.settingsThemeResId > 0 ? scheme.settingsThemeResId : R.style.App_Theme_Leanback_Preferences);

            assertEquals("Scheme " + scheme.id, Integer.toHexString(resolve(panel, android.R.attr.colorAccent).data),
                    Integer.toHexString(resolve(browse, android.R.attr.colorAccent).data));
        }

        Resources.Theme monochrome = newTheme(getScheme(DARK_GREY_MONOCHROME_SCHEME_ID).settingsThemeResId);
        assertEquals(getContext().getColor(R.color.light_grey), resolve(monochrome, android.R.attr.colorAccent).data);
    }

    /**
     * The Black schemes have the logos of the Dark Grey ones in every skin, red and grey: only the OLED schemes have none
     */
    @Test
    public void blackHasTheLogosOfDarkGrey() {
        int[][] pairs = {{DARK_GREY_SCHEME_ID, BLACK_SCHEME_ID}, {DARK_GREY_MONOCHROME_SCHEME_ID, BLACK_MONOCHROME_SCHEME_ID}};

        for (int[] pair : pairs) {
            ColorScheme black = getScheme(pair[1]);
            Resources.Theme modern = newModernTheme(pair[1]);
            int logo = resolveResId(newTheme(getScheme(pair[0]).browseThemeResId), R.attr.appLogo);

            assertNotEquals("Scheme " + pair[0], 0, logo);
            assertEquals("Scheme " + pair[1], logo, resolveResId(newTheme(black.browseThemeResId), R.attr.appLogo));
            assertEquals("Scheme " + pair[1], logo, resolveResId(modern, R.attr.modernLogo));
        }
    }

    /**
     * What's colored in Black (monochrome)'s classic screens is light grey, and still told apart: the played part of the seek bar
     * from the buffered one and the track (SeekBar's grey), and a player button that's on from one that's off (white icons)
     */
    @Test
    public void blackMonochromeKeepsThePlayersStatesApart() {
        Resources.Theme player = newTheme(getScheme(BLACK_MONOCHROME_SCHEME_ID).playerThemeResId);
        int played = resolve(player, R.attr.playbackProgressPrimaryColor).data;
        int buffered = resolve(player, R.attr.playbackProgressSecondaryColor).data;

        assertEquals(getContext().getColor(R.color.light_grey), played);
        assertTrue(ColorUtils.calculateLuminance(played) > ColorUtils.calculateLuminance(buffered));
        assertTrue(ColorUtils.calculateLuminance(buffered) > ColorUtils.calculateLuminance(Color.GRAY));
        assertTrue(ColorUtils.calculateContrast(resolve(player, R.attr.playbackControlsIconHighlightColor).data, Color.WHITE) >= 3);
    }

    /**
     * The icons of the rows of Electric Eel (menu arrow, reorder handle) stay their white drawables in the classic themes, and take
     * the text color in the modern one
     */
    @Test
    public void rowIconsAreTintedInTheModernSkinOnly() {
        for (int themeResId : getClassicDialogThemes()) {
            String name = getContext().getResources().getResourceEntryName(themeResId);
            assertNull(name, getMenuArrow(themeResId).getImageTintList());
            assertNull(name, getReorderHandle(themeResId).getImageTintList());
        }

        assertNotNull(getMenuArrow(R.style.Theme_Modern_Preferences).getImageTintList());
        assertNotNull(getReorderHandle(R.style.Theme_Modern_Preferences).getImageTintList());
    }

    /**
     * The checkboxes of the side panels (context menus) in the hybrid skin: checked in the accent of every scheme, focused or
     * not (but the light grey of the monochrome schemes on the focused row), unchecked as in the modern skin, and the size of the
     * modern ones in every state so the titles don't move. The modern skin keeps its white ones.
     */
    @Test
    public void hybridPanelCheckBoxesAreCheckedInTheAccent() {
        int[][] states = {
                {android.R.attr.state_checked},
                {android.R.attr.state_checked, android.R.attr.state_focused},
                {},
                {android.R.attr.state_focused},
        };

        for (ColorScheme scheme : MainUIData.instance(getContext()).getColorSchemes()) {
            Context modern = newPanelContext(scheme, false);
            Context hybrid = newPanelContext(scheme, true);
            int accent = ModernColorScheme.accent(hybrid);
            boolean lightGrey = accent == getContext().getColor(R.color.light_grey);

            for (int[] state : states) {
                String name = "Scheme " + scheme.id + ", state " + Arrays.toString(state);
                Drawable modernBox = getPanelCheckBox(modern, state);
                Drawable hybridBox = getPanelCheckBox(hybrid, state);
                boolean checked = state.length > 0 && state[0] == android.R.attr.state_checked;
                boolean focused = state.length > 0 && state[state.length - 1] == android.R.attr.state_focused;

                assertEquals(name, modernBox.getIntrinsicWidth(), hybridBox.getIntrinsicWidth());
                assertEquals(name, modernBox.getIntrinsicHeight(), hybridBox.getIntrinsicHeight());

                if (checked) {
                    // The modern skin: white, dark on the white pill of the focused row. A light scheme the other way round.
                    int modernColor = ModernColorScheme.isLight(scheme.id)
                            ? getContext().getColor(focused ? R.color.modern_text_primary : R.color.modern_on_light)
                            : focused ? getContext().getColor(R.color.modern_on_light) : Color.WHITE;
                    assertEquals(name, modernColor, getBoxEdgeColor(modernBox));
                    // Light grey (the monochrome schemes) vanishes on the pill: the focused row has the dark box there
                    int hybridColor = focused && lightGrey ? getContext().getColor(R.color.modern_on_light) : accent;
                    assertEquals(name, hybridColor, getBoxEdgeColor(hybridBox));
                } else {
                    assertEquals(name, getBoxEdgeColor(modernBox), getBoxEdgeColor(hybridBox));
                }
            }
        }
    }

    /**
     * Light gradient schemes invert browse and panel text/pills to dark, while keeping the player dark.
     */
    @Test
    public void lightSchemesInvertChromeButKeepPlayerDark() {
        int lightPrimary = getContext().getColor(R.color.modern_on_light);
        int darkPrimary = getContext().getColor(R.color.modern_text_primary);
        int lightCount = 0;

        for (GradientThemes.GradientTheme theme : GradientThemes.getAll()) {
            Resources.Theme modern = newTheme(R.style.Theme_Modern);
            modern.applyStyle(ModernColorScheme.getOverlayResId(theme.id), true);

            if (theme.light) {
                lightCount++;
                modern.applyStyle(R.style.ThemeOverlay_Modern_Light, true);
                assertEquals("Light scheme " + theme.id, lightPrimary, resolve(modern, R.attr.modernTextPrimary).data);
            } else {
                assertEquals("Dark scheme " + theme.id, darkPrimary, resolve(modern, R.attr.modernTextPrimary).data);
            }

            Resources.Theme player = newTheme(R.style.Theme_Modern_Player);
            player.applyStyle(ModernColorScheme.getOverlayResId(theme.id), true);
            assertEquals("Player " + theme.id, darkPrimary, resolve(player, R.attr.modernTextPrimary).data);
        }

        assertEquals(9, lightCount);
    }

    /**
     * Custom's colors are the theme's (modern_schemes_custom.xml): what reads them from the theme (a checked switch, the panel's
     * background) takes the ones drawn in code (accent, background), for gradients of other hues and of grey ends
     */
    @Test
    public void customColorsAreTheThemes() {
        assertEquals(CustomTheme.HUE_STEPS + 1, CustomSchemeOverlays.DARK_BASE.length);
        assertEquals(CustomTheme.HUE_STEPS + 1, CustomSchemeOverlays.DARK_ACCENT.length);
        assertEquals(CustomTheme.HUE_STEPS + 1, CustomSchemeOverlays.LIGHT_BASE.length);
        assertEquals(CustomTheme.HUE_STEPS + 1, CustomSchemeOverlays.LIGHT_ACCENT.length);

        int[] checked = {android.R.attr.state_enabled, android.R.attr.state_checked};
        Set<Integer> accents = new HashSet<>();
        CustomTheme[] customs = {
                CustomTheme.defaultTheme(),
                // One off Sunset's: Sunset's are Sunset (see customInASchemesColorsIsTheScheme)
                new CustomTheme(false, new int[] {0xFF48288C, 0xFFDB7F4C}, 141f, 50),
                new CustomTheme(true, new int[] {0xFFEFAAB3, 0xFFA6DAA2}, 38f, 50),
                new CustomTheme(false, new int[] {0xFF808080, 0xFF202020}, 90f, 50)
        };

        for (CustomTheme custom : customs) {
            // A side panel as ModernDialogActivity themes it (see ModernColorScheme.applySchemeOverlays)
            ContextThemeWrapper panel = new ContextThemeWrapper(getContext(), R.style.Theme_Modern_Preferences);
            panel.getTheme().applyStyle(ModernColorScheme.getOverlayResId(CustomTheme.CUSTOM_SCHEME_ID), true);
            ModernColorScheme.applyCustomOverlays(getContext().getResources(), panel.getTheme(), custom);
            String name = custom.encode();
            int accent = ModernColorScheme.accent(panel);

            assertEquals(name, accent, panel.getColorStateList(R.color.modern_switch_thumb).getColorForState(checked, 0));
            assertEquals(name, accent, panel.getColorStateList(R.color.modern_switch_track).getColorForState(checked, 0));
            assertEquals(name, ModernColorScheme.background(panel), resolve(panel.getTheme(), R.attr.modernPrefPanelBackground).data);
            accents.add(accent);
        }

        // Each gradient its own: the overlays of its hues are applied, not Custom's alone
        assertEquals(customs.length, accents.size());
    }

    /**
     * A custom theme in a gradient scheme's colors (as the editor starts on the scheme picked) looks as the scheme: its colors as
     * a side panel reads them, its rail, and each layer's scrim at 50% (see CustomTheme#preset)
     */
    @Test
    public void customInASchemesColorsIsTheScheme() {
        int[] attrs = {R.attr.modernBackground, R.attr.modernBrand, R.attr.modernAccent, R.attr.cardDefaultBackground,
                R.attr.modernPrefPanelBackground};

        for (GradientThemes.GradientTheme scheme : GradientThemes.getAll()) {
            CustomTheme custom = new CustomTheme(scheme.light, scheme.colors, scheme.positions, scheme.angle,
                    CustomTheme.DEFAULT_INTENSITY);
            ContextThemeWrapper customPanel = new ContextThemeWrapper(getContext(), R.style.Theme_Modern_Preferences);
            customPanel.getTheme().applyStyle(ModernColorScheme.getOverlayResId(CustomTheme.CUSTOM_SCHEME_ID), true);
            ModernColorScheme.applyCustomOverlays(getContext().getResources(), customPanel.getTheme(), custom);
            ContextThemeWrapper schemePanel = new ContextThemeWrapper(getContext(), R.style.Theme_Modern_Preferences);
            schemePanel.getTheme().applyStyle(ModernColorScheme.getOverlayResId(scheme.id), true);
            String name = "Scheme " + scheme.id;

            for (int attr : attrs) {
                assertEquals(name + " " + getContext().getResources().getResourceEntryName(attr),
                        resolve(schemePanel.getTheme(), attr).data, resolve(customPanel.getTheme(), attr).data);
            }

            assertEquals(name, ModernColorScheme.brand(schemePanel), ModernColorScheme.customBrand(customPanel, custom));

            for (ModernColorScheme.Layer layer : ModernColorScheme.Layer.values()) {
                float opacity = layer.getOpacity(scheme.light);
                assertEquals(name + " " + layer, opacity, custom.getScrimOpacity(opacity), 0f);
            }
        }
    }

    /**
     * Customize on a flat scheme starts flat, in its background, side menu and accent, and that is the scheme, exactly: its own
     * overlay, as a side panel reads it (see ModernColorScheme.flatScheme); its code gives it back. Dark Grey (OLED) and Dark Blue
     * (OLED) have the colors of the ones with a logo, and become them.
     */
    @Test
    public void customOfAFlatSchemeIsTheScheme() {
        int[] attrs = {R.attr.modernBackground, R.attr.modernBrand, R.attr.modernAccent, R.attr.cardDefaultBackground,
                R.attr.modernPrefPanelBackground};
        int flatSchemes = 0;

        for (ColorScheme scheme : MainUIData.instance(getContext()).getColorSchemes()) {
            if (scheme.isGradient()) {
                continue;
            }

            flatSchemes++;
            CustomTheme custom = ModernColorScheme.customTheme(getContext(), scheme.id);
            String name = "Scheme " + scheme.id + " " + custom.encode();
            assertTrue(name, custom.flat);
            int expected = scheme.id == 3 ? 1 : scheme.id == 7 ? 6 : scheme.id;
            assertEquals(name, expected, ModernColorScheme.flatScheme(getContext().getResources(), custom));
            assertEquals(name, custom, CustomTheme.decode(custom.encode()));

            ContextThemeWrapper customPanel = new ContextThemeWrapper(getContext(), R.style.Theme_Modern_Preferences);
            ModernColorScheme.applyCustomScheme(getContext().getResources(), customPanel.getTheme(), custom);
            Context schemePanel = newPanelContext(scheme, false);

            for (int attr : attrs) {
                assertEquals(name + " " + getContext().getResources().getResourceEntryName(attr),
                        resolve(schemePanel.getTheme(), attr).data, resolve(customPanel.getTheme(), attr).data);
            }
        }

        assertEquals(12, flatSchemes);
    }

    /**
     * Graphite is the modern theme's own dark grey (#296): its background and side menu, the expanded rail, the same dark grey,
     * its red accent and logo, and the regular scrims, as the modern skin's Dark Grey had them before #285. The hybrid skin has
     * that dark grey behind the cards too, and the text area of the cards of Dark Grey (its classic themes).
     */
    @Test
    public void graphiteIsTheModernThemesDarkGrey() {
        Resources.Theme graphite = newModernTheme(GRAPHITE_SCHEME_ID);
        Resources.Theme modern = newTheme(R.style.Theme_Modern);
        int darkGrey = getContext().getColor(R.color.modern_bg);

        assertEquals(0xFF131313, darkGrey);
        assertEquals(0xFFFF0033, resolve(graphite, R.attr.modernAccent).data);
        assertEquals(darkGrey, resolve(graphite, R.attr.modernBackground).data);
        assertEquals(darkGrey, resolve(graphite, R.attr.modernShelfBackground).data);
        assertEquals(darkGrey, resolve(graphite, R.attr.modernBrand).data);

        for (int attr : new int[] {R.attr.modernBackground, R.attr.modernBrand, R.attr.modernAccent}) {
            assertEquals(getContext().getResources().getResourceEntryName(attr), resolve(modern, attr).data,
                    resolve(graphite, attr).data);
        }

        assertEquals(R.mipmap.app_logo_semi_red, resolveResId(graphite, R.attr.modernLogo));
        assertEquals(R.drawable.modern_player_scrim_controls, resolveResId(graphite, R.attr.modernPlayerScrimControls));
        assertEquals(R.drawable.modern_player_scrim_suggestions, resolveResId(graphite, R.attr.modernPlayerScrimSuggestions));
        assertEquals(R.drawable.modern_channel_scrim, resolveResId(graphite, R.attr.modernChannelScrim));

        Resources.Theme hybrid = newModernTheme(GRAPHITE_SCHEME_ID);
        hybrid.applyStyle(R.style.ThemeOverlay_Modern_Hybrid, true);
        assertEquals(darkGrey, resolve(hybrid, R.attr.shelfBackground).data);
        assertEquals(darkGrey, resolve(hybrid, android.R.attr.windowBackground).data);

        int darkGreyClassic = getScheme(DARK_GREY_SCHEME_ID).browseThemeResId;
        assertEquals(darkGreyClassic, getScheme(GRAPHITE_SCHEME_ID).browseThemeResId);

        for (int attr : new int[] {R.attr.cardDefaultBackground, R.attr.cardSelectedBackground}) {
            assertEquals(getContext().getResources().getResourceEntryName(attr), resolve(newTheme(darkGreyClassic), attr).data,
                    resolve(graphite, attr).data);
        }
    }

    /**
     * The custom theme #296 made Graphite's colors with is Graphite, exactly: its side panels too, in its dark grey rather than
     * the nearest dark grey of the custom themes (#101010)
     */
    @Test
    public void customInGraphitesColorsIsGraphite() {
        CustomTheme custom = CustomTheme.decode("DF:131313,131313,FF0033");
        assertNotNull(custom);
        assertEquals(GRAPHITE_SCHEME_ID, ModernColorScheme.flatScheme(getContext().getResources(), custom));

        ContextThemeWrapper panel = new ContextThemeWrapper(getContext(), R.style.Theme_Modern_Preferences);
        ModernColorScheme.applyCustomScheme(getContext().getResources(), panel.getTheme(), custom);
        assertEquals(0xFF131313, resolve(panel.getTheme(), R.attr.modernPrefPanelBackground).data);
    }

    /**
     * A flat custom theme's accents (the theme's colors only come from the app's styles): each once, as many as the editor's grid
     * holds (4 rows of 16), and each picked is the theme's accent, as the switches and the code read it
     */
    @Test
    public void flatAccentsAreTheThemes() {
        Resources res = getContext().getResources();

        for (boolean light : new boolean[] {false, true}) {
            List<ModernColorScheme.Accent> accents = ModernColorScheme.accents(res, light);
            Set<Integer> colors = new HashSet<>();
            assertTrue(accents.size() + " accents", accents.size() <= 64);

            for (ModernColorScheme.Accent accent : accents) {
                String name = (light ? "Light " : "Dark ") + String.format("#%06X", accent.color & 0xFFFFFF);
                assertTrue(name, colors.add(accent.color));
                assertSame(name, accent, ModernColorScheme.nearestAccent(res, light, accent.color));

                CustomTheme flat = CustomTheme.flat(light, new int[] {light ? 0xFFF4F4F4 : 0xFF202020, light ? 0xFFDDDDDD : 0xFF303030,
                        accent.color}, CustomTheme.DEFAULT_ANGLE, CustomTheme.DEFAULT_INTENSITY);
                ContextThemeWrapper panel = new ContextThemeWrapper(getContext(), R.style.Theme_Modern_Preferences);
                ModernColorScheme.applyCustomScheme(res, panel.getTheme(), flat);
                int[] checked = {android.R.attr.state_enabled, android.R.attr.state_checked};
                assertEquals(name, accent.color, ModernColorScheme.accent(panel));
                assertEquals(name, accent.color, panel.getColorStateList(R.color.modern_switch_thumb).getColorForState(checked, 0));
            }
        }

        // Electric Blue's among the dark ones
        assertEquals(0xFF025DEE, ModernColorScheme.nearestAccent(res, false, 0xFF025DEE).color);
    }

    /**
     * A tone's accents are in hue order, the app's red #FF0033 (348°) first with the reds, the greys last; the editor's grid has
     * each of them once, sorted across and down (ModernColorScheme.accentGrid, ColorGrid): the app's red in the first cell and
     * the pinks, nearly red, come round beside it in the grid's first half, not at its other end. A grey sits beside what it
     * looks most like, not among the oranges, reds and pinks: the dark tone's light grey beside Moon's pale blue, the light
     * tone's dark grey among the blues and teals.
     */
    @Test
    public void flatAccentGridIsSortedAcrossAndDown() {
        Resources res = getContext().getResources();
        int columns = 16;
        float[] hsl = new float[3];

        for (boolean light : new boolean[] {false, true}) {
            List<ModernColorScheme.Accent> accents = ModernColorScheme.accents(res, light);
            List<ModernColorScheme.Accent> grid = ModernColorScheme.accentGrid(res, light, columns);
            String tone = light ? "Light" : "Dark";
            float previous = -Float.MAX_VALUE;
            boolean greys = false;

            for (ModernColorScheme.Accent accent : accents) {
                String name = tone + String.format(" #%06X", accent.color & 0xFFFFFF);
                ColorUtils.colorToHSL(accent.color, hsl);

                if (hsl[1] < 0.1f) {
                    greys = true;
                } else {
                    assertFalse(name + " after a grey", greys);
                    float hue = hsl[0] >= 345f ? hsl[0] - 360f : hsl[0];
                    assertTrue(name + " at " + hue + "° after " + previous + "°", hue >= previous);
                    previous = hue;
                }
            }

            assertEquals(tone, accents.size(), grid.size());
            assertTrue(tone, new HashSet<>(grid).containsAll(accents));
            assertEquals(tone, 0xFFFF0033, grid.get(0).color);

            for (int cell = 0; cell < grid.size(); cell++) {
                int color = grid.get(cell).color;
                ColorUtils.colorToHSL(color, hsl);

                if (hsl[1] >= 0.1f && hsl[0] >= 300f && hsl[0] < 345f) {
                    assertTrue(tone + String.format(" pink #%06X in column %d", color & 0xFFFFFF, cell % columns),
                            cell % columns < columns / 2);
                }
            }

            int grey = light ? 0xFF4D4D4D : 0xFFE4E4E4;
            List<Integer> besideGrey = new ArrayList<>();

            for (int cell = 0; cell < grid.size(); cell++) {
                if (grid.get(cell).color != grey) {
                    continue;
                }

                int column = cell % columns;

                for (int neighbor : new int[] {column > 0 ? cell - 1 : -1, column < columns - 1 ? cell + 1 : -1, cell - columns,
                        cell + columns}) {
                    if (neighbor >= 0 && neighbor < grid.size()) {
                        besideGrey.add(grid.get(neighbor).color);
                    }
                }
            }

            assertFalse(tone + " grey", besideGrey.isEmpty());

            if (light) {
                for (int color : besideGrey) {
                    ColorUtils.colorToHSL(color, hsl);
                    assertTrue(tone + String.format(" grey beside #%06X", color & 0xFFFFFF), hsl[0] >= 140f && hsl[0] < 260f);
                }
            } else {
                assertTrue(tone + " grey beside " + besideGrey, besideGrey.contains(0xFFAFC0E0));
            }
        }

        List<Integer> dark = new ArrayList<>();

        for (ModernColorScheme.Accent accent : ModernColorScheme.accentGrid(res, false, columns)) {
            dark.add(accent.color);
        }

        for (ColorScheme scheme : MainUIData.instance(getContext()).getColorSchemes()) {
            if (!scheme.isGradient()) {
                int accent = ModernColorScheme.customTheme(getContext(), scheme.id).colors[CustomTheme.FLAT_ACCENT];
                assertTrue("Scheme " + scheme.id + String.format(" #%06X", accent & 0xFFFFFF), dark.contains(accent));
            }
        }
    }

    /**
     * A flat theme switched to the other tone keeps its accent's hue (ModernColorScheme.toneAccent), not the nearest by RGB:
     * Dark Grey (monochrome)'s light grey turns the light tone's grey (it was Desert Khaki's yellow), and back; an accent the
     * tone has stays; a color takes its hue step's
     */
    @Test
    public void toneSwitchKeepsTheAccentsHue() {
        Resources res = getContext().getResources();
        float[] hsl = new float[3];

        int grey = ModernColorScheme.toneAccent(res, true, 0xFFE4E4E4).color;
        ColorUtils.colorToHSL(grey, hsl);
        assertTrue(String.format("#%06X", grey & 0xFFFFFF), hsl[1] < 0.1f && hsl[2] < 0.5f);
        assertEquals(0xFFE4E4E4, ModernColorScheme.toneAccent(res, false, grey).color);

        assertEquals(0xFFFF0033, ModernColorScheme.toneAccent(res, true, 0xFFFF0033).color);

        int blue = ModernColorScheme.toneAccent(res, true, 0xFF025DEE).color;
        ColorUtils.colorToHSL(blue, hsl);
        assertEquals(String.format("#%06X", blue & 0xFFFFFF), 220f, hsl[0], 5f);
    }

    /**
     * The AppCompat widgets of the modern layouts (AppCompatImageView, for app:tint) under each modern theme: AppCompat takes
     * the theme as its own (windowActionBar), it logs no error for each of them (ThemeUtils)
     */
    @Test
    public void modernThemesPassAppCompatsCheck() {
        for (int themeResId : new int[] {R.style.Theme_Modern, R.style.Theme_Modern_Player, R.style.Theme_Modern_Preferences}) {
            ShadowLog.clear();
            Context context = new ContextThemeWrapper(getContext(), themeResId);
            View state = LayoutInflater.from(context).inflate(R.layout.modern_state, null, false);

            assertNotNull(state.findViewById(R.id.modern_state_icon));
            assertTrue(getContext().getResources().getResourceEntryName(themeResId) + ": " + ShadowLog.getLogsForTag("ThemeUtils"),
                    ShadowLog.getLogsForTag("ThemeUtils").isEmpty());
        }
    }

    /**
     * The theme of a side panel as ModernDialogActivity sets it
     */
    private static Context newPanelContext(ColorScheme scheme, boolean hybrid) {
        ContextThemeWrapper context = new ContextThemeWrapper(getContext(), R.style.Theme_Modern_Preferences);
        context.getTheme().applyStyle(ModernColorScheme.getOverlayResId(scheme.id), true);

        if (ModernColorScheme.isLight(scheme.id)) {
            context.getTheme().applyStyle(R.style.ThemeOverlay_Modern_Light, true);
            context.getTheme().applyStyle(R.style.ThemeOverlay_Modern_Light_Preferences, true);
        }

        if (hybrid) {
            context.getTheme().applyStyle(R.style.ThemeOverlay_Modern_HybridPanels, true);
        }

        return context;
    }

    /**
     * The checkbox of a row of a checkbox list in a side panel, in the given state
     */
    private static Drawable getPanelCheckBox(Context context, int[] state) {
        View row = LayoutInflater.from(context).inflate(R.layout.leanback_list_preference_item_multi, null, false);
        Drawable box = ((CompoundButton) row.findViewById(R.id.button)).getButtonDrawable();
        assertNotNull(box);
        box.setState(state);
        return box.getCurrent();
    }

    /**
     * The color in the middle of the start edge of the box (x 160 of the 960 viewport, the edge is 120 to 200)
     */
    private static int getBoxEdgeColor(Drawable box) {
        Bitmap bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
        box.setBounds(0, 0, 96, 96);
        box.draw(new Canvas(bitmap));
        return bitmap.getPixel(17, 48);
    }

    private static ImageView getMenuArrow(int themeResId) {
        ViewGroup row = (ViewGroup) LayoutInflater.from(new ContextThemeWrapper(getContext(), themeResId))
                .inflate(R.layout.dialog_list_preference_item_menu, null, false);
        return (ImageView) row.getChildAt(row.getChildCount() - 1);
    }

    private static ImageView getReorderHandle(int themeResId) {
        View row = LayoutInflater.from(new ContextThemeWrapper(getContext(), themeResId))
                .inflate(R.layout.dialog_list_preference_item_reorder, null, false);
        return row.findViewById(R.id.reorder_handle);
    }

    private static List<Integer> getClassicDialogThemes() {
        List<Integer> result = new ArrayList<>();
        result.add(R.style.App_Theme_Leanback_Preferences);
        result.add(R.style.App_Theme_Leanback_Preferences_Opaque);

        for (ColorScheme scheme : MainUIData.instance(getContext()).getColorSchemes()) {
            if (scheme.settingsThemeResId > 0 && !result.contains(scheme.settingsThemeResId)) {
                result.add(scheme.settingsThemeResId);
            }
        }

        return result;
    }

    private static ColorScheme getScheme(int id) {
        for (ColorScheme scheme : MainUIData.instance(getContext()).getColorSchemes()) {
            if (scheme.id == id) {
                return scheme;
            }
        }

        throw new AssertionError("No scheme " + id);
    }

    private static void assertBlack(Resources.Theme theme, int... attrs) {
        for (int attr : attrs) {
            assertEquals(getContext().getResources().getResourceEntryName(attr), Color.BLACK, resolve(theme, attr).data);
        }
    }

    private static Resources.Theme newModernTheme(int schemeId) {
        Resources.Theme theme = newTheme(R.style.Theme_Modern);
        theme.applyStyle(ModernColorScheme.getOverlayResId(schemeId), true);
        return theme;
    }

    private static void assertSameValues(int expectedThemeResId, int themeResId, int... attrs) {
        for (int attr : attrs) {
            TypedValue expected = resolve(newTheme(expectedThemeResId), attr);
            TypedValue actual = resolve(newTheme(themeResId), attr);
            String name = getContext().getResources().getResourceEntryName(attr);

            assertEquals(name, expected.type, actual.type);
            assertEquals(name, expected.data, actual.data);
        }
    }

    private static void assertSameValue(String name, Resources.Theme theme, int expectedAttr, int attr) {
        TypedValue expected = resolve(theme, expectedAttr);
        TypedValue actual = resolve(theme, attr);

        assertEquals(name, expected.type, actual.type);
        assertEquals(name, expected.data, actual.data);
        assertEquals(name, expected.resourceId, actual.resourceId);
    }

    private static int resolveResId(Resources.Theme theme, int attr) {
        return resolve(theme, attr).resourceId;
    }

    private static TypedValue resolve(Resources.Theme theme, int attr) {
        TypedValue value = new TypedValue();
        assertTrue(theme.resolveAttribute(attr, value, true));
        return value;
    }

    private static Resources.Theme newTheme(int themeResId) {
        Resources.Theme theme = getContext().getResources().newTheme();
        theme.applyStyle(themeResId, true);
        return theme;
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }
}
