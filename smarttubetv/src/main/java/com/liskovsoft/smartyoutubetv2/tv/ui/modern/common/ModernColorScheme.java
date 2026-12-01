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
     * Of the scheme's background over its gradient, behind the screens: the gradient shows, white text stays readable
     */
    private static final float GRADIENT_SCRIM_ALPHA = 0.65f;
    /**
     * The open side menu over a gradient: less of the scrim than the screen (lifted), and a white frost
     */
    private static final float RAIL_SCRIM_FRACTION = 0.55f;
    private static final int RAIL_FROST_ALPHA = 0x1A;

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
     * Behind the screens of a gradient scheme: its gradient under a scrim of its background. Null for the other schemes.
     * The context has the scheme's theme (see #apply).
     */
    public static Drawable backgroundDrawable(Context context) {
        GradientTheme gradient = gradient(context);
        return gradient != null ? new ModernGradientDrawable(gradient, scrim(background(context), gradient), 0) : null;
    }

    /**
     * The open side menu of a gradient scheme (see ModernNavRail): frosted glass over the screen's gradient, which stays where
     * it is (the drawable's frame is set to the window). Null for the other schemes: their brand color.
     */
    public static ModernGradientDrawable railDrawable(Context context) {
        GradientTheme gradient = gradient(context);

        if (gradient == null) {
            return null;
        }

        int background = background(context);
        int scrimAlpha = Math.round(255 * GRADIENT_SCRIM_ALPHA * gradient.overlayOpacity * RAIL_SCRIM_FRACTION);
        int scrim = Color.argb(scrimAlpha, Color.red(background), Color.green(background), Color.blue(background));
        return new ModernGradientDrawable(gradient, scrim, Color.argb(RAIL_FROST_ALPHA, 255, 255, 255), 0);
    }

    /**
     * Behind the screens of any scheme (e.g. the one focused in the settings, see ModernDialogPageView): its gradient
     * under a scrim of its background, or its background.
     */
    public static Drawable backgroundDrawable(Context context, int colorSchemeId) {
        Context scheme = themed(context, colorSchemeId);
        GradientTheme gradient = GradientThemes.find(colorSchemeId);
        int background = background(scheme);
        return gradient != null ? new ModernGradientDrawable(gradient, scrim(background, gradient), 0) : new ColorDrawable(background);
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
     * The scheme's background over its gradient, as opaque as the gradient's overlay takes (e.g. lighter for Vice City)
     */
    private static int scrim(int background, GradientTheme gradient) {
        int alpha = Math.round(255 * GRADIENT_SCRIM_ALPHA * gradient.overlayOpacity);
        return Color.argb(alpha, Color.red(background), Color.green(background), Color.blue(background));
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
