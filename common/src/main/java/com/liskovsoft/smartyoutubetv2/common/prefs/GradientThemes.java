package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.graphics.Color;

import com.liskovsoft.smartyoutubetv2.common.R;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The gradient color schemes (User interface > Color scheme): a linear gradient behind the screens of the modern and hybrid
 * skins, with the panels, rail, accent and cards tinted from it (see modern_schemes_gradient.xml). The classic skin shows them
 * as Dark Grey.<br/>
 * The colors, stops and angles are the dark themes of Discord's client themes, and its limited-time Vice City theme.
 * Generated, see gen_gradients.py.
 */
public final class GradientThemes {
    public static final class GradientTheme {
        public final int id;
        public final int nameResId;
        /**
         * As CSS's linear-gradient: 0 points up, 90 to the right
         */
        public final float angle;
        public final int[] colors;
        /**
         * Of each color, from 0 to 1 along the gradient line
         */
        public final float[] positions;
        /**
         * Discord's overlay opacity multiplier, 1 for most (Vice City: 0.8). Its client themes ignore it (their layers take the
         * opacity mix instead), and so do we (see ModernColorScheme.Layer): kept for the themes that would use it.
         */
        public final float overlayOpacity;

        public GradientTheme(int id, int nameResId, float angle, int[] colors, float[] positions) {
            this(id, nameResId, angle, colors, positions, 1);
        }

        public GradientTheme(int id, int nameResId, float angle, int[] colors, float[] positions, float overlayOpacity) {
            this.id = id;
            this.nameResId = nameResId;
            this.angle = angle;
            this.colors = colors;
            this.positions = positions;
            this.overlayOpacity = overlayOpacity;
        }
    }

    private static final List<GradientTheme> sThemes = new ArrayList<>();

    static {
        // Sunset
        add(20, R.string.color_scheme_sunset, 141.68f,
                new int[] {Color.parseColor("#48288C"), Color.parseColor("#DB7F4B")},
                new float[] {0.2757f, 0.7125f}, 1.0f);
        // Chroma Glow
        add(21, R.string.color_scheme_chroma_glow, 128.92f,
                new int[] {Color.parseColor("#0EB5BF"), Color.parseColor("#4C0CE0"), Color.parseColor("#A308A7"), Color.parseColor("#9A53FF"), Color.parseColor("#218BE0")},
                new float[] {0.0394f, 0.261f, 0.3982f, 0.5689f, 0.7645f}, 1.0f);
        // Forest
        add(22, R.string.color_scheme_forest, 162.27f,
                new int[] {Color.parseColor("#142215"), Color.parseColor("#2D4D39"), Color.parseColor("#454C32"), Color.parseColor("#5A7C58"), Color.parseColor("#A98E4B")},
                new float[] {0.112f, 0.2993f, 0.4864f, 0.6785f, 0.8354f}, 1.0f);
        // Crimson Moon
        add(23, R.string.color_scheme_crimson_moon, 64.92f,
                new int[] {Color.parseColor("#950909"), Color.parseColor("#000000")},
                new float[] {0.1617f, 0.72f}, 1.0f);
        // Midnight Blurple
        add(24, R.string.color_scheme_midnight_blurple, 48.17f,
                new int[] {Color.parseColor("#5348CA"), Color.parseColor("#140730")},
                new float[] {0.1121f, 0.6192f}, 1.0f);
        // Mars
        add(25, R.string.color_scheme_mars, 170.82f,
                new int[] {Color.parseColor("#895240"), Color.parseColor("#8F4343")},
                new float[] {0.1461f, 0.7462f}, 1.0f);
        // Dusk
        add(26, R.string.color_scheme_dusk, 180.0f,
                new int[] {Color.parseColor("#665069"), Color.parseColor("#91A3D1")},
                new float[] {0.1284f, 0.8599f}, 1.0f);
        // Under the Sea
        add(27, R.string.color_scheme_under_the_sea, 179.14f,
                new int[] {Color.parseColor("#647962"), Color.parseColor("#588575"), Color.parseColor("#6A8482")},
                new float[] {0.0191f, 0.4899f, 0.9635f}, 1.0f);
        // Retro Storm
        add(28, R.string.color_scheme_retro_storm, 148.71f,
                new int[] {Color.parseColor("#3A7CA1"), Color.parseColor("#58579A"), Color.parseColor("#58579A"), Color.parseColor("#3A7CA1")},
                new float[] {0.0564f, 0.2638f, 0.4992f, 0.7312f}, 1.0f);
        // Neon Nights
        add(29, R.string.color_scheme_neon_nights, 180.0f,
                new int[] {Color.parseColor("#01A89E"), Color.parseColor("#7D60BA"), Color.parseColor("#B43898")},
                new float[] {0.0f, 0.5f, 1.0f}, 1.0f);
        // Strawberry Lemonade
        add(30, R.string.color_scheme_strawberry_lemonade, 161.03f,
                new int[] {Color.parseColor("#AF1A6C"), Color.parseColor("#C26B20"), Color.parseColor("#E7A525")},
                new float[] {0.1879f, 0.4976f, 0.8072f}, 1.0f);
        // Aurora
        add(31, R.string.color_scheme_aurora, 239.16f,
                new int[] {Color.parseColor("#062053"), Color.parseColor("#191FBB"), Color.parseColor("#13929A"), Color.parseColor("#218573"), Color.parseColor("#051A81")},
                new float[] {0.1039f, 0.2687f, 0.4831f, 0.6498f, 0.925f}, 1.0f);
        // Sepia
        add(32, R.string.color_scheme_sepia, 69.98f,
                new int[] {Color.parseColor("#857664"), Color.parseColor("#5B4421")},
                new float[] {0.1414f, 0.6035f}, 1.0f);
        // Blurple Twilight
        add(33, R.string.color_scheme_blurple_twilight, 47.61f,
                new int[] {Color.parseColor("#2C3FE7"), Color.parseColor("#261D83")},
                new float[] {0.1118f, 0.6454f}, 1.0f);
        // Vice City
        add(34, R.string.color_scheme_vice_city, 135.0f,
                new int[] {Color.parseColor("#4645FF"), Color.parseColor("#AF01F3"), Color.parseColor("#FF6698"), Color.parseColor("#F89A03")},
                new float[] {0.0f, 0.3333f, 0.6667f, 1.0f}, 0.8f);
    }

    private GradientThemes() {
    }

    private static void add(int id, int nameResId, float angle, int[] colors, float[] positions, float overlayOpacity) {
        sThemes.add(new GradientTheme(id, nameResId, angle, colors, positions, overlayOpacity));
    }

    /**
     * In display order. The ids are persisted (MainUIData): never change or reuse one.
     */
    public static List<GradientTheme> getAll() {
        return Collections.unmodifiableList(sThemes);
    }

    /**
     * @return null when the color scheme isn't a gradient one
     */
    public static GradientTheme find(int colorSchemeId) {
        for (GradientTheme theme : sThemes) {
            if (theme.id == colorSchemeId) {
                return theme;
            }
        }

        return null;
    }
}
