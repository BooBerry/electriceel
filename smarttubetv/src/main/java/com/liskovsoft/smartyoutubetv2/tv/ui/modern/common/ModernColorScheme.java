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
     * Discord's subtle border (border-subtle, app-frame-border): its light grey at 12%, the edge of a panel over another
     */
    private static final int BORDER_SUBTLE = 0x1F97979F;

    /**
     * The surfaces of a gradient scheme, as Discord stacks the panels of its client themes: each shows the gradient of the whole
     * window under black, less the higher the surface (the lowest is the darkest). Only the black differs, the gradient
     * stays one across the screen. Discord's dark client themes: base + mix * 0.4 * factor.<br/>
     * What scrolls (the cards and rows) keeps its colors over them, as Discord's items over its panels.
     */
    public enum Layer {
        /**
         * Discord: the bars over the message box (reply, thread)
         */
        LOWEST(0.54f, 0.9f),
        /**
         * Discord: the header of a channel
         */
        LOWER(0.51f, 0.85f),
        LOW(0.48f, 0.8f),
        /**
         * Behind the screens. Discord: the messages.
         */
        CHAT(0.48f, 0.8f),
        /**
         * The list of the settings' categories. Discord: the list of channels and conversations.
         */
        HIGH(0.45f, 0.75f),
        /**
         * The open side menu. Discord: the server rail, the top bar (app frame).
         */
        HIGHER(0.42f, 0.7f),
        /**
         * Discord: the message box, the user panel, the floating panels
         */
        HIGHEST(0.39f, 0.65f);

        private final float mOpacity;

        Layer(float base, float factor) {
            mOpacity = base + LAYER_MIX * 0.4f * factor;
        }

        /**
         * Of the black over the gradient
         */
        public float getOpacity() {
            return mOpacity;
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
     * @param windowOverlayResId the background of the skin behind the cards (window and shelf), 0 to keep the theme's
     */
    private static void apply(Activity activity, int windowOverlayResId) {
        int overlayResId = getOverlayResId(MainUIData.instance(activity).getColorScheme().id);

        if (overlayResId > 0) {
            activity.getTheme().applyStyle(overlayResId, true);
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
        Drawable gradient = backgroundDrawable(activity);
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
            default:
                return 0;
        }
    }

    public static int background(Context context) {
        return color(context, R.attr.modernBackground, R.color.modern_bg);
    }

    /**
     * The gradient of the scheme (GradientThemes) when the skin shows one (modern, hybrid), null for the other schemes
     */
    public static GradientTheme gradient(Context context) {
        if (Skins.getAppliedSkinId() == MainUIData.SKIN_CLASSIC) {
            return null;
        }

        return GradientThemes.find(MainUIData.instance(context).getColorScheme().id);
    }

    /**
     * Behind the screens of a gradient scheme: its gradient as Discord's messages (Layer#CHAT). Null for the other schemes.
     */
    public static Drawable backgroundDrawable(Context context) {
        return layerDrawable(gradient(context), Layer.CHAT);
    }

    /**
     * Behind the screens of any scheme (e.g. the one focused in the settings, see ModernDialogPageView): its gradient
     * (Layer#CHAT), or its background.
     */
    public static Drawable backgroundDrawable(Context context, int colorSchemeId) {
        Drawable layer = layerDrawable(GradientThemes.find(colorSchemeId), Layer.CHAT);
        return layer != null ? layer : new ColorDrawable(background(themed(context, colorSchemeId)));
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
        if (!setLayerBackground(view, GradientThemes.find(colorSchemeId), layer)) {
            view.setBackground(null);
            return false;
        }

        return true;
    }

    private static boolean setLayerBackground(View view, GradientTheme gradient, Layer layer) {
        Drawable drawable = layerDrawable(gradient, layer);

        if (drawable == null) {
            return false;
        }

        view.setBackground(drawable);
        ModernGradientDrawable.anchorToWindow(view);
        return true;
    }

    /**
     * The edge of a panel over another of a gradient scheme, as Discord's
     */
    public static int borderSubtle() {
        return BORDER_SUBTLE;
    }

    private static ModernGradientDrawable layerDrawable(GradientTheme gradient, Layer layer) {
        if (gradient == null) {
            return null;
        }

        return new ModernGradientDrawable(gradient, Color.argb(Math.round(255 * layer.getOpacity()), 0, 0, 0), 0);
    }

    /**
     * The tile of a scheme in the settings (see ModernDialogPageView): its bare gradient, or its colors on a diagonal (the
     * background into the brand, then the accent)
     */
    public static Drawable swatch(Context context, int colorSchemeId, float cornerRadius) {
        GradientTheme gradient = GradientThemes.find(colorSchemeId);

        if (gradient == null) {
            Context scheme = themed(context, colorSchemeId);
            gradient = new GradientTheme(colorSchemeId, 0, 135,
                    new int[] {background(scheme), brand(scheme), accent(scheme)}, new float[] {0, 0.5f, 1});
        }

        return new ModernGradientDrawable(gradient, 0, cornerRadius);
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
        return focused ? color(context, R.attr.cardSelectedBackground, R.color.card_selected_background_white)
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
        return color(context, R.attr.modernBrand, R.color.modern_bg);
    }

    /**
     * Watch progress, seek bar, live badge, voice search.
     */
    public static int accent(Context context) {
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
     * Voice search button: white when focused, accent while listening.
     */
    public static Drawable micBackground(Context context) {
        StateListDrawable background = new StateListDrawable();
        background.addState(new int[] {android.R.attr.state_focused}, oval(ContextCompat.getColor(context, R.color.modern_rail_selected_pill)));
        background.addState(new int[] {android.R.attr.state_activated}, oval(accent(context)));
        background.addState(new int[] {}, oval(ContextCompat.getColor(context, R.color.modern_white_10)));
        return background;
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
