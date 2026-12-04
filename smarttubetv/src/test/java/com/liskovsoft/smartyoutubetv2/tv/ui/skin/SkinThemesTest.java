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

import com.liskovsoft.smartyoutubetv2.common.prefs.GradientThemes;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData.ColorScheme;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.modern.common.ModernColorScheme;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.annotation.GraphicsMode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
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
     * Electric Blue), drawn by the window and the background manager.
     */
    @Test
    public void hybridCardScreensHaveTheClassicBackground() {
        for (ColorScheme scheme : MainUIData.instance(getContext()).getColorSchemes()) {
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
     * The modern skin keeps its own background behind the cards (the hybrid skin has the classic one)
     */
    @Test
    public void modernCardScreensKeepTheModernBackground() {
        for (ColorScheme scheme : MainUIData.instance(getContext()).getColorSchemes()) {
            Resources.Theme modern = newTheme(R.style.Theme_Modern);
            modern.applyStyle(ModernColorScheme.getOverlayResId(scheme.id), true);
            int expected = resolve(modern, R.attr.modernBackground).data;

            assertEquals("Scheme " + scheme.id, expected, resolve(modern, R.attr.shelfBackground).data);
            assertEquals("Scheme " + scheme.id, expected, resolve(modern, android.R.attr.windowBackground).data);
        }
    }

    /**
     * The text area of a hybrid card is the info field of the classic cards: its colors in every scheme, in the browse
     * screens and in the player (suggestions)
     */
    @Test
    public void cardTextAreasHaveTheClassicColors() {
        for (ColorScheme scheme : MainUIData.instance(getContext()).getColorSchemes()) {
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
     * The dialog layouts read these attributes: in the classic themes they're the values the layouts had before
     */
    @Test
    public void classicDialogsKeepTheirLook() {
        for (int themeResId : getClassicDialogThemes()) {
            Resources.Theme theme = newTheme(themeResId);
            String name = getContext().getResources().getResourceEntryName(themeResId);

            assertEquals(name, R.color.lb_preference_decor_list_background, resolveResId(theme, R.attr.modernPrefPanelBackground));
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
     * not (but Monochrome's on the focused row), unchecked as in the modern skin, and the size of the modern ones in every
     * state so the titles don't move. The modern skin keeps its white ones.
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
            boolean monochrome = ModernColorScheme.getOverlayResId(scheme.id) == R.style.ThemeOverlay_Modern_Scheme_Monochrome;

            for (int[] state : states) {
                String name = "Scheme " + scheme.id + ", state " + Arrays.toString(state);
                Drawable modernBox = getPanelCheckBox(modern, state);
                Drawable hybridBox = getPanelCheckBox(hybrid, state);
                boolean checked = state.length > 0 && state[0] == android.R.attr.state_checked;
                boolean focused = state.length > 0 && state[state.length - 1] == android.R.attr.state_focused;

                assertEquals(name, modernBox.getIntrinsicWidth(), hybridBox.getIntrinsicWidth());
                assertEquals(name, modernBox.getIntrinsicHeight(), hybridBox.getIntrinsicHeight());

                if (checked) {
                    // The modern skin: primary on the panel, inverted on the focused pill
                    int modernColor = focused ? ModernColorScheme.onFocusedPill(modern) : ModernColorScheme.textPrimary(modern);
                    assertEquals(name, modernColor, getBoxEdgeColor(modernBox));
                    // Monochrome's light grey vanishes on the pill: the focused row has the dark box there
                    int hybridColor = focused && monochrome ? getContext().getColor(R.color.modern_on_light) : accent;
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
