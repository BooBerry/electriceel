package com.liskovsoft.smartyoutubetv2.tv.ui.modern.common;

import android.app.Activity;
import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.View;

import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.DrawableCompat;

import com.liskovsoft.smartyoutubetv2.common.misc.Skins;
import com.liskovsoft.smartyoutubetv2.common.prefs.CustomTheme;
import com.liskovsoft.smartyoutubetv2.common.prefs.GradientThemes;
import com.liskovsoft.smartyoutubetv2.common.prefs.GradientThemes.GradientTheme;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData;
import com.liskovsoft.smartyoutubetv2.tv.R;

/**
 * Color scheme of the modern interface (User interface > Color scheme), see values/modern_schemes.xml.
 * Layouts read the scheme through theme attributes, code through these helpers.
 */
public final class ModernColorScheme {
    /**
     * Discord's opacity mix of its client themes: the gradient's color mix of Appearance, 0.5 the one of its screenshot we took
     * the layers from (from 0.3: the brightest, to 1)
     */
    private static final float LAYER_MIX = 0.5f;
    /**
     * Discord's subtle border (border-subtle, app-frame-border): light grey at 12% on dark themes, black at 12% on light ones
     */
    private static final int BORDER_SUBTLE_DARK = 0x1F97979F;
    private static final int BORDER_SUBTLE_LIGHT = 0x1F000000;

    /**
     * The surfaces of a gradient scheme, as Discord stacks the panels of its client themes: each shows the gradient of the whole
     * window under black (dark themes) or white (light themes), less the higher the surface. Only the scrim differs, the gradient
     * stays one across the screen. Discord's dark client themes: base + mix * 0.4 * factor; light client themes: Discord's
     * light custom-client-theme opacities.<br/>
     * What scrolls (the cards and rows) keeps its colors over them, as Discord's items over its panels.
     */
    public enum Layer {
        /**
         * Discord: the bars over the message box (reply, thread)
         */
        LOWEST(0.54f, 0.9f, 0.51f + LAYER_MIX * 0.4f * 0.85f),
        /**
         * Discord: the header of a channel
         */
        LOWER(0.51f, 0.85f, 0.48f + LAYER_MIX * 0.4f * 0.8f),
        LOW(0.48f, 0.8f, 0.45f + LAYER_MIX * 0.4f * 0.75f),
        /**
         * Behind the screens. Discord: the messages.
         */
        CHAT(0.48f, 0.8f, 0.95f * (0.6f + LAYER_MIX * 0.4f)),
        /**
         * The list of the settings' categories. Discord: the list of channels and conversations.
         */
        HIGH(0.45f, 0.75f, 0.42f + LAYER_MIX * 0.4f * 0.7f),
        /**
         * The open side menu. Discord: the server rail, the top bar (app frame).
         */
        HIGHER(0.42f, 0.7f, 0.325f + LAYER_MIX * 0.5f * 0.65f),
        /**
         * Discord: the message box, the user panel, the floating panels
         */
        HIGHEST(0.39f, 0.65f, 1.0f * (0.8f + LAYER_MIX * 0.2f));

        private final float mOpacity;
        private final float mLightOpacity;

        Layer(float base, float factor, float lightOpacity) {
            mOpacity = base + LAYER_MIX * 0.4f * factor;
            mLightOpacity = lightOpacity;
        }

        /**
         * Of the black (dark) or white (light) scrim over the gradient
         */
        public float getOpacity(boolean light) {
            return light ? mLightOpacity : mOpacity;
        }

        public float getCustomReduction() {
            switch (this) {
                case HIGH:
                    return 0.04f;
                case HIGHER:
                    return 0.08f;
                case HIGHEST:
                    return 0.12f;
                default:
                    return 0f;
            }
        }
    }

    private ModernColorScheme() {
    }

    /**
     * Call right after {@code setTheme()} with one of the modern themes.
     */
    public static void apply(Activity activity) {
        apply(activity, ModernStyle.isHybrid() ? R.style.ThemeOverlay_Modern_Hybrid : R.style.ThemeOverlay_Modern_Window);
    }

    /**
     * The screens over the others, the player and the side panels: the colors of the scheme, the window of their theme
     * in every skin (black behind the video, transparent around a panel so the screen that opened it stays visible).
     * Call right after {@code setTheme()}.
     */
    public static void applyKeepingWindow(Activity activity) {
        apply(activity, 0);
    }

    /**
     * Side panels and settings pages (Theme.Modern.Preferences): scheme colors plus light-theme text/panel attributes when active.
     */
    public static void applyPreferences(Activity activity) {
        applyKeepingWindow(activity);

        if (isLight(activity, MainUIData.instance(activity).getColorScheme().id)) {
            activity.getTheme().applyStyle(R.style.ThemeOverlay_Modern_Light, true);
            activity.getTheme().applyStyle(R.style.ThemeOverlay_Modern_Light_Preferences, true);
        }
    }

    /**
     * @param windowOverlayResId the background of the skin behind the cards (window and shelf), 0 to keep the theme's
     */
    private static void apply(Activity activity, int windowOverlayResId) {
        int schemeId = MainUIData.instance(activity).getColorScheme().id;
        int overlayResId = getOverlayResId(schemeId);

        if (overlayResId > 0) {
            activity.getTheme().applyStyle(overlayResId, true);
        }

        // Light-theme text, icon, and pill overrides apply to screens with a light background, not the dark player overlay
        if (windowOverlayResId != 0 && isLight(activity, schemeId)) {
            activity.getTheme().applyStyle(R.style.ThemeOverlay_Modern_Light, true);
        }

        // The hybrid skin: the classic background behind the cards. The modern one: its own, set again (a screen taking a
        // picked skin keeps its theme, with the hybrid values, see MotherActivity.showNewThemeBackground)
        if (windowOverlayResId != 0) {
            activity.getTheme().applyStyle(windowOverlayResId, true);
        }

        // The window reads its style from the manifest theme before setTheme(): set the background of the scheme
        TypedArray window = activity.obtainStyledAttributes(new int[] {android.R.attr.windowBackground});
        activity.getWindow().setBackgroundDrawable(window.getDrawable(0));
        window.recycle();

        // A gradient scheme: behind the screens of both skins, not the player's or around a side panel (kept windows)
        Drawable gradient = windowOverlayResId != 0 ? backgroundDrawable(activity) : null;

        if (gradient != null) {
            activity.getWindow().setBackgroundDrawable(gradient);
        }
    }

    /**
     * A screen only the classic look has (its activity and theme, see ModernSkin): the background of the skin (the classic one
     * for the hybrid skin), in the color scheme. Call right after the classic theme is set.
     */
    public static void applyToClassicScreen(Activity activity) {
        int overlayResId = getOverlayResId(MainUIData.instance(activity).getColorScheme().id);

        if (overlayResId > 0) {
            activity.getTheme().applyStyle(overlayResId, true);
        }

        // The hybrid skin: the classic background of the scheme, as its own screens
        activity.getTheme().applyStyle(ModernStyle.isHybrid() ? R.style.ThemeOverlay_Modern_Hybrid : R.style.ThemeOverlay_Modern_ClassicScreen, true);

        TypedArray window = activity.obtainStyledAttributes(new int[] {android.R.attr.windowBackground});
        Drawable gradient = layerDrawable(activity, gradient(activity), Layer.CHAT, true);
        activity.getWindow().setBackgroundDrawable(gradient != null ? gradient : window.getDrawable(0));
        window.recycle();
    }

    /**
     * The overlay of a color scheme (MainUIData.ColorScheme.id), 0 for none (the default look)
     */
    public static int getOverlayResId(int colorSchemeId) {
        switch (colorSchemeId) {
            case 0:
                return R.style.ThemeOverlay_Modern_Scheme_Teal;
            case 1:
                return R.style.ThemeOverlay_Modern_Scheme_DarkGrey;
            case 2:
                return R.style.ThemeOverlay_Modern_Scheme_Red;
            case 3:
                return R.style.ThemeOverlay_Modern_Scheme_Oled_DarkGrey;
            case 4:
                return R.style.ThemeOverlay_Modern_Scheme_Oled_Teal;
            case 5:
                return R.style.ThemeOverlay_Modern_Scheme_Monochrome;
            case 6:
                return R.style.ThemeOverlay_Modern_Scheme_Blue;
            case 7:
                return R.style.ThemeOverlay_Modern_Scheme_Oled_Blue;
            case 8:
                return R.style.ThemeOverlay_Modern_Scheme_ElectricBlue;
            // The gradients (GradientThemes, modern_schemes_gradient.xml)
            case 20:
                return R.style.ThemeOverlay_Modern_Scheme_Gradient_Sunset;
            case 21:
                return R.style.ThemeOverlay_Modern_Scheme_Gradient_ChromaGlow;
            case 22:
                return R.style.ThemeOverlay_Modern_Scheme_Gradient_Forest;
            case 23:
                return R.style.ThemeOverlay_Modern_Scheme_Gradient_CrimsonMoon;
            case 24:
                return R.style.ThemeOverlay_Modern_Scheme_Gradient_MidnightBlurple;
            case 25:
                return R.style.ThemeOverlay_Modern_Scheme_Gradient_Mars;
            case 26:
                return R.style.ThemeOverlay_Modern_Scheme_Gradient_Dusk;
            case 27:
                return R.style.ThemeOverlay_Modern_Scheme_Gradient_UnderTheSea;
            case 28:
                return R.style.ThemeOverlay_Modern_Scheme_Gradient_RetroStorm;
            case 29:
                return R.style.ThemeOverlay_Modern_Scheme_Gradient_NeonNights;
            case 30:
                return R.style.ThemeOverlay_Modern_Scheme_Gradient_StrawberryLemonade;
            case 31:
                return R.style.ThemeOverlay_Modern_Scheme_Gradient_Aurora;
            case 32:
                return R.style.ThemeOverlay_Modern_Scheme_Gradient_Sepia;
            case 33:
                return R.style.ThemeOverlay_Modern_Scheme_Gradient_BlurpleTwilight;
            case 34:
                return R.style.ThemeOverlay_Modern_Scheme_Gradient_ViceCity;
            // Ours, a picture instead of the gradient (GradientTheme#imageResId)
            case 35:
                return R.style.ThemeOverlay_Modern_Scheme_Gradient_Moon;
            // Light themes (Discord client themes + Memory Lane)
            case 36:
                return R.style.ThemeOverlay_Modern_Scheme_Gradient_MintApple;
            case 37:
                return R.style.ThemeOverlay_Modern_Scheme_Gradient_CitrusSherbert;
            case 38:
                return R.style.ThemeOverlay_Modern_Scheme_Gradient_RetroRaincloud;
            case 39:
                return R.style.ThemeOverlay_Modern_Scheme_Gradient_Hanami;
            case 40:
                return R.style.ThemeOverlay_Modern_Scheme_Gradient_Sunrise;
            case 41:
                return R.style.ThemeOverlay_Modern_Scheme_Gradient_CottonCandy;
            case 42:
                return R.style.ThemeOverlay_Modern_Scheme_Gradient_LofiVibes;
            case 43:
                return R.style.ThemeOverlay_Modern_Scheme_Gradient_DesertKhaki;
            case 44:
                return R.style.ThemeOverlay_Modern_Scheme_Gradient_MemoryLane;
            case CustomTheme.CUSTOM_SCHEME_ID:
                return R.style.ThemeOverlay_Modern_Scheme_Gradient_Custom;
            default:
                return 0;
        }
    }

    public static int background(Context context) {
        CustomTheme custom = activeCustomTheme(context);
        return custom != null ? custom.palette().background : color(context, R.attr.modernBackground, R.color.modern_bg);
    }

    /**
     * The gradient of the scheme (GradientThemes or CustomTheme) when the skin shows one (modern, hybrid), null for the other schemes
     */
    public static GradientTheme gradient(Context context) {
        if (Skins.getAppliedSkinId() == MainUIData.SKIN_CLASSIC) {
            return null;
        }

        return gradient(context, MainUIData.instance(context).getColorScheme().id);
    }

    public static GradientTheme gradient(Context context, int colorSchemeId) {
        if (colorSchemeId == CustomTheme.CUSTOM_SCHEME_ID) {
            return MainUIData.instance(context).getCustomTheme().toGradientTheme(R.string.color_scheme_custom);
        }

        return GradientThemes.find(colorSchemeId);
    }

    public static boolean isLight(Context context) {
        if (Skins.getAppliedSkinId() == MainUIData.SKIN_CLASSIC) {
            return false;
        }

        return isLight(context, MainUIData.instance(context).getColorScheme().id);
    }

    public static boolean isLight(Context context, int colorSchemeId) {
        if (colorSchemeId == CustomTheme.CUSTOM_SCHEME_ID) {
            return MainUIData.instance(context).getCustomTheme().light;
        }

        return isLight(colorSchemeId);
    }

    public static boolean isLight(int colorSchemeId) {
        GradientTheme theme = GradientThemes.find(colorSchemeId);
        return theme != null && theme.light;
    }

    /**
     * Behind the screens of a gradient scheme: its gradient as Discord's messages (Layer#CHAT). Null for the other schemes.
     */
    public static Drawable backgroundDrawable(Context context) {
        return layerDrawable(context, gradient(context), Layer.CHAT, false);
    }

    /**
     * Behind the screens of any scheme (e.g. the one focused in the settings, see ModernDialogPageView): its gradient
     * (Layer#CHAT), or its background.
     */
    public static Drawable backgroundDrawable(Context context, int colorSchemeId) {
        Drawable layer = layerDrawable(context, gradient(context, colorSchemeId), Layer.CHAT, false);
        return layer != null ? layer : new ColorDrawable(color(themed(context, colorSchemeId), R.attr.modernBackground, R.color.modern_bg));
    }

    /**
     * A surface of a gradient scheme over the screen (e.g. the open side menu): the layer as its background, the gradient
     * spanning the window, so it stays still under the view (see Layer).
     *
     * @return false for the other schemes: the view is left as it is
     */
    public static boolean setLayerBackground(View view, Layer layer) {
        return setLayerBackground(view, gradient(view.getContext()), layer);
    }

    /**
     * As {@link #setLayerBackground(View, Layer)} for any scheme (e.g. the one focused in the settings): the other schemes
     * clear the view's background
     */
    public static boolean setLayerBackground(View view, int colorSchemeId, Layer layer) {
        if (!setLayerBackground(view, gradient(view.getContext(), colorSchemeId), layer)) {
            view.setBackground(null);
            return false;
        }

        return true;
    }

    private static boolean setLayerBackground(View view, GradientTheme gradient, Layer layer) {
        Drawable drawable = layerDrawable(view.getContext(), gradient, layer, false);

        if (drawable == null) {
            return false;
        }

        view.setBackground(drawable);
        ModernGradientDrawable.anchorToWindow(view);
        return true;
    }

    /**
     * Live preview drawable for an unsaved {@link CustomTheme} (e.g. inside the custom theme editor).
     */
    public static ModernGradientDrawable customLayerDrawable(Context context, CustomTheme customTheme, Layer layer) {
        return customLayerDrawable(context, customTheme.toGradientTheme(R.string.color_scheme_custom), customTheme, layer, false);
    }

    /**
     * The edge of a panel over another of a gradient scheme, as Discord's
     */
    public static int borderSubtle(Context context) {
        return isLight(context) ? BORDER_SUBTLE_LIGHT : BORDER_SUBTLE_DARK;
    }

    private static ModernGradientDrawable layerDrawable(Context context, GradientTheme gradient, Layer layer, boolean forceDark) {
        if (gradient == null) {
            return null;
        }

        if (gradient.id == CustomTheme.CUSTOM_SCHEME_ID) {
            return customLayerDrawable(context, gradient, MainUIData.instance(context).getCustomTheme(), layer, forceDark);
        }

        boolean light = gradient.light && !forceDark;
        int scrim = light ? Color.WHITE : Color.BLACK;
        return new ModernGradientDrawable(context.getResources(), gradient,
                Color.argb(Math.round(255 * layer.getOpacity(light)), Color.red(scrim), Color.green(scrim), Color.blue(scrim)), 0);
    }

    private static ModernGradientDrawable customLayerDrawable(Context context, GradientTheme gradient, CustomTheme custom, Layer layer, boolean forceDark) {
        boolean light = custom.light && !forceDark;
        float opacity = forceDark ? layer.getOpacity(false) : custom.getScrimOpacity(layer.getCustomReduction());
        int scrim = light ? Color.WHITE : Color.BLACK;
        int scrimColor = opacity <= 0f ? 0
                : Color.argb(Math.round(255 * opacity), Color.red(scrim), Color.green(scrim), Color.blue(scrim));
        return new ModernGradientDrawable(context.getResources(), gradient, scrimColor, 0);
    }

    /**
     * The tile of a scheme in the settings (see ModernDialogPageView): its bare gradient (or picture), or its colors on a diagonal (the
     * background into the brand, then the accent)
     */
    public static Drawable swatch(Context context, int colorSchemeId, float cornerRadius) {
        GradientTheme gradient = gradient(context, colorSchemeId);

        if (gradient == null) {
            Context scheme = themed(context, colorSchemeId);
            gradient = new GradientTheme(colorSchemeId, 0, 135,
                    new int[] {color(scheme, R.attr.modernBackground, R.color.modern_bg),
                            color(scheme, R.attr.modernBrand, R.color.modern_bg),
                            color(scheme, R.attr.modernAccent, R.color.modern_progress)},
                    new float[] {0, 0.5f, 1});
        }

        return new ModernGradientDrawable(context.getResources(), gradient, 0, cornerRadius);
    }

    private static CustomTheme activeCustomTheme(Context context) {
        if (Skins.getAppliedSkinId() == MainUIData.SKIN_CLASSIC) {
            return null;
        }

        MainUIData data = MainUIData.instance(context);
        return data.getColorScheme().id == CustomTheme.CUSTOM_SCHEME_ID ? data.getCustomTheme() : null;
    }

    /**
     * The modern theme with the scheme's colors
     */
    private static Context themed(Context context, int colorSchemeId) {
        ContextThemeWrapper themed = new ContextThemeWrapper(context, R.style.Theme_Modern);
        int overlayResId = getOverlayResId(colorSchemeId);

        if (overlayResId > 0) {
            themed.getTheme().applyStyle(overlayResId, true);
        }

        return themed;
    }

    /**
     * The text area of a card (hybrid skin): the info field of the classic cards in the scheme.
     */
    public static int cardBackground(Context context, boolean focused) {
        if (focused) {
            return color(context, R.attr.cardSelectedBackground, R.color.card_selected_background_white);
        }

        CustomTheme custom = activeCustomTheme(context);
        return custom != null ? custom.palette().cardBackground
                : color(context, R.attr.cardDefaultBackground, R.color.card_default_background_dark);
    }

    /**
     * Behind the cards: the background of the skin, the one of the classic screens in the scheme for the hybrid skin.
     */
    public static int shelfBackground(Context context) {
        return ModernStyle.isHybrid() ? color(context, R.attr.modernShelfBackground, R.color.shelf_background_dark) : background(context);
    }

    /**
     * Expanded rail, like the headers of the classic interface.
     */
    public static int brand(Context context) {
        CustomTheme custom = activeCustomTheme(context);
        return custom != null ? custom.palette().brand : color(context, R.attr.modernBrand, R.color.modern_bg);
    }

    /**
     * Watch progress, seek bar, live badge, voice search.
     */
    public static int accent(Context context) {
        MainUIData data = MainUIData.instance(context);
        if (Skins.getAppliedSkinId() != MainUIData.SKIN_CLASSIC && data.getColorScheme().id == CustomTheme.CUSTOM_SCHEME_ID) {
            return data.getCustomTheme().palette().accent;
        }
        return color(context, R.attr.modernAccent, R.color.modern_progress);
    }

    /**
     * Logo of the top bar, 0 when the scheme hides it (OLED).
     */
    public static int logo(Context context) {
        TypedValue value = new TypedValue();

        if (context.getTheme().resolveAttribute(R.attr.modernLogo, value, true)) {
            return value.resourceId;
        }

        return R.mipmap.app_logo_semi_red;
    }

    public static int drawable(Context context, int attr, int defaultResId) {
        TypedValue value = new TypedValue();

        if (context.getTheme().resolveAttribute(attr, value, true) && value.resourceId != 0) {
            return value.resourceId;
        }

        return defaultResId;
    }

    /**
     * Live badge of the tiles (also upcoming and new content): dark red as the classic cards (VideoCardPresenter), in every
     * color scheme.
     */
    public static Drawable liveBackground(Context context) {
        Drawable background = DrawableCompat.wrap(ContextCompat.getDrawable(context, R.drawable.modern_live_bg).mutate());
        DrawableCompat.setTint(background, ContextCompat.getColor(context, R.color.dark_red));
        return background;
    }

    /**
     * Voice search button: focused pill when focused, accent while listening.
     */
    public static Drawable micBackground(Context context) {
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[] {android.R.attr.state_focused}, oval(color(context, R.attr.modernFocusedPill, R.color.modern_rail_selected_pill)));
        background.addState(new int[] {android.R.attr.state_activated}, oval(accent(context)));
        background.addState(new int[] {}, oval(color(context, R.attr.modernSurface10, R.color.modern_white_10)));
        return background;
    }

    public static int textPrimary(Context context) {
        return color(context, R.attr.modernTextPrimary, R.color.modern_text_primary);
    }

    public static int textSecondary(Context context) {
        return color(context, R.attr.modernTextSecondary, R.color.modern_text_secondary);
    }

    public static int textHeaderUnfocused(Context context) {
        return color(context, R.attr.modernTextHeaderUnfocused, R.color.modern_text_header_unfocused);
    }

    public static int iconInactive(Context context) {
        return color(context, R.attr.modernIconInactive, R.color.modern_icon_inactive);
    }

    public static int focusedPill(Context context) {
        return color(context, R.attr.modernFocusedPill, R.color.modern_rail_selected_pill);
    }

    public static int onFocusedPill(Context context) {
        return color(context, R.attr.modernOnFocusedPill, R.color.modern_on_light);
    }

    public static int surface10(Context context) {
        return color(context, R.attr.modernSurface10, R.color.modern_white_10);
    }

    public static int surface20(Context context) {
        return color(context, R.attr.modernSurface20, R.color.modern_white_20);
    }

    public static int focusRing(Context context) {
        return color(context, R.attr.modernFocusRing, R.color.modern_focus_ring);
    }

    private static Drawable oval(int color) {
        GradientDrawable oval = new GradientDrawable();
        oval.setShape(GradientDrawable.OVAL);
        oval.setColor(color);
        return oval;
    }

    private static int color(Context context, int attr, int defaultResId) {
        TypedValue value = new TypedValue();

        if (!context.getTheme().resolveAttribute(attr, value, true)) {
            return ContextCompat.getColor(context, defaultResId);
        }

        if (value.type >= TypedValue.TYPE_FIRST_COLOR_INT && value.type <= TypedValue.TYPE_LAST_COLOR_INT) {
            return value.data;
        }

        return ContextCompat.getColor(context, value.resourceId != 0 ? value.resourceId : defaultResId);
    }
}
