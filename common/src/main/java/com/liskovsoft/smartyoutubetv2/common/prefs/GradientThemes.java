package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.graphics.Color;

import com.liskovsoft.smartyoutubetv2.common.R;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The gradient color schemes (User interface > Theme): a linear gradient behind the screens of the modern and hybrid
 * skins, with the panels, rail, accent and cards tinted from it (see modern_schemes_gradient.xml). The classic skin shows them
 * as Dark Grey.<br/>
 * The colors, stops and angles are the dark and light themes of Discord's client themes (plus its limited-time one, here
 * Synthwave, and Memory Lane), the names that are Discord's own renamed (see gen_gradients.py). Ours follow: Moon, a picture
 * of a lunar surface instead of a gradient (see GradientTheme#imageResId), and Electric Blue Gradient, Electric Blue's colors
 * as a gradient (the default of the modern and hybrid skins, see MainUIData).
 * Generated, see gen_gradients.py.
 */
public final class GradientThemes {
    public static final class GradientTheme {
        public final int id;
        public final int nameResId;
        /**
         * Its colors in a few words (see MainUIData.ColorScheme#getDescriptionResId). 0 for one that isn't in the settings.
         */
        public final int descriptionResId;
        public final boolean light;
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
         * A picture drawn instead of the gradient (e.g. Moon's surface), covering the window as the gradient spans it, the
         * layers' black over it all the same. 0: the gradient.
         */
        public final int imageResId;

        public GradientTheme(int id, int nameResId, float angle, int[] colors, float[] positions) {
            this(id, nameResId, false, angle, colors, positions, 0);
        }

        public GradientTheme(int id, int nameResId, boolean light, float angle, int[] colors, float[] positions, int imageResId) {
            this(id, nameResId, 0, light, angle, colors, positions, imageResId);
        }

        public GradientTheme(int id, int nameResId, int descriptionResId, boolean light, float angle, int[] colors, float[] positions,
                             int imageResId) {
            this.id = id;
            this.nameResId = nameResId;
            this.descriptionResId = descriptionResId;
            this.light = light;
            this.angle = angle;
            this.colors = colors;
            this.positions = positions;
            this.imageResId = imageResId;
        }
    }

    private static final List<GradientTheme> sThemes = new ArrayList<>();

    static {
        // Sunset
        add(20, R.string.color_scheme_sunset, R.string.color_scheme_sunset_desc, false, 141.68f,
                new int[] {Color.parseColor("#48288C"), Color.parseColor("#DB7F4B")},
                new float[] {0.2757f, 0.7125f}, 0);
        // Chroma Glow
        add(21, R.string.color_scheme_chroma_glow, R.string.color_scheme_chroma_glow_desc, false, 128.92f,
                new int[] {Color.parseColor("#0EB5BF"), Color.parseColor("#4C0CE0"), Color.parseColor("#A308A7"), Color.parseColor("#9A53FF"), Color.parseColor("#218BE0")},
                new float[] {0.0394f, 0.261f, 0.3982f, 0.5689f, 0.7645f}, 0);
        // Forest
        add(22, R.string.color_scheme_forest, R.string.color_scheme_forest_desc, false, 162.27f,
                new int[] {Color.parseColor("#142215"), Color.parseColor("#2D4D39"), Color.parseColor("#454C32"), Color.parseColor("#5A7C58"), Color.parseColor("#A98E4B")},
                new float[] {0.112f, 0.2993f, 0.4864f, 0.6785f, 0.8354f}, 0);
        // Crimson Moon
        add(23, R.string.color_scheme_crimson_moon, R.string.color_scheme_crimson_moon_desc, false, 64.92f,
                new int[] {Color.parseColor("#950909"), Color.parseColor("#000000")},
                new float[] {0.1617f, 0.72f}, 0);
        // Midnight Indigo
        add(24, R.string.color_scheme_midnight_indigo, R.string.color_scheme_midnight_indigo_desc, false, 48.17f,
                new int[] {Color.parseColor("#5348CA"), Color.parseColor("#140730")},
                new float[] {0.1121f, 0.6192f}, 0);
        // Mars
        add(25, R.string.color_scheme_mars, R.string.color_scheme_mars_desc, false, 170.82f,
                new int[] {Color.parseColor("#895240"), Color.parseColor("#8F4343")},
                new float[] {0.1461f, 0.7462f}, 0);
        // Dusk
        add(26, R.string.color_scheme_dusk, R.string.color_scheme_dusk_desc, false, 180.0f,
                new int[] {Color.parseColor("#665069"), Color.parseColor("#91A3D1")},
                new float[] {0.1284f, 0.8599f}, 0);
        // Under the Sea
        add(27, R.string.color_scheme_under_the_sea, R.string.color_scheme_under_the_sea_desc, false, 179.14f,
                new int[] {Color.parseColor("#647962"), Color.parseColor("#588575"), Color.parseColor("#6A8482")},
                new float[] {0.0191f, 0.4899f, 0.9635f}, 0);
        // Retro Storm
        add(28, R.string.color_scheme_retro_storm, R.string.color_scheme_retro_storm_desc, false, 148.71f,
                new int[] {Color.parseColor("#3A7CA1"), Color.parseColor("#58579A"), Color.parseColor("#58579A"), Color.parseColor("#3A7CA1")},
                new float[] {0.0564f, 0.2638f, 0.4992f, 0.7312f}, 0);
        // Neon Nights
        add(29, R.string.color_scheme_neon_nights, R.string.color_scheme_neon_nights_desc, false, 180.0f,
                new int[] {Color.parseColor("#01A89E"), Color.parseColor("#7D60BA"), Color.parseColor("#B43898")},
                new float[] {0.0f, 0.5f, 1.0f}, 0);
        // Strawberry Lemonade
        add(30, R.string.color_scheme_strawberry_lemonade, R.string.color_scheme_strawberry_lemonade_desc, false, 161.03f,
                new int[] {Color.parseColor("#AF1A6C"), Color.parseColor("#C26B20"), Color.parseColor("#E7A525")},
                new float[] {0.1879f, 0.4976f, 0.8072f}, 0);
        // Aurora
        add(31, R.string.color_scheme_aurora, R.string.color_scheme_aurora_desc, false, 239.16f,
                new int[] {Color.parseColor("#062053"), Color.parseColor("#191FBB"), Color.parseColor("#13929A"), Color.parseColor("#218573"), Color.parseColor("#051A81")},
                new float[] {0.1039f, 0.2687f, 0.4831f, 0.6498f, 0.925f}, 0);
        // Sepia
        add(32, R.string.color_scheme_sepia, R.string.color_scheme_sepia_desc, false, 69.98f,
                new int[] {Color.parseColor("#857664"), Color.parseColor("#5B4421")},
                new float[] {0.1414f, 0.6035f}, 0);
        // Blue Twilight
        add(33, R.string.color_scheme_blue_twilight, R.string.color_scheme_blue_twilight_desc, false, 47.61f,
                new int[] {Color.parseColor("#2C3FE7"), Color.parseColor("#261D83")},
                new float[] {0.1118f, 0.6454f}, 0);
        // Synthwave
        add(34, R.string.color_scheme_synthwave, R.string.color_scheme_synthwave_desc, false, 135.0f,
                new int[] {Color.parseColor("#4645FF"), Color.parseColor("#AF01F3"), Color.parseColor("#FF6698"), Color.parseColor("#F89A03")},
                new float[] {0.0f, 0.3333f, 0.6667f, 1.0f}, 0);
        // Moon
        add(35, R.string.color_scheme_moon, R.string.color_scheme_moon_desc, false, 135.0f,
                new int[] {Color.parseColor("#8C909C"), Color.parseColor("#2E3038")},
                new float[] {0.0f, 1.0f}, R.drawable.scheme_moon_surface);
        // Electric Blue Gradient
        add(46, R.string.color_scheme_electric_blue_gradient, R.string.color_scheme_electric_blue_gradient_desc, false, 135.0f,
                new int[] {Color.parseColor("#060F30"), Color.parseColor("#0B2862"), Color.parseColor("#025DEE")},
                new float[] {0.0f, 0.5f, 1.0f}, 0);
        // Mint Apple
        add(36, R.string.color_scheme_mint_apple, R.string.color_scheme_mint_apple_desc, true, 180.0f,
                new int[] {Color.parseColor("#56B69F"), Color.parseColor("#63BC61"), Color.parseColor("#9ECA67")},
                new float[] {0.0615f, 0.487f, 0.9307f}, 0);
        // Citrus Sherbet
        add(37, R.string.color_scheme_citrus_sherbet, R.string.color_scheme_citrus_sherbet_desc, true, 180.0f,
                new int[] {Color.parseColor("#F3B336"), Color.parseColor("#EE8558")},
                new float[] {0.311f, 0.6709f}, 0);
        // Retro Raincloud
        add(38, R.string.color_scheme_retro_raincloud, R.string.color_scheme_retro_raincloud_desc, true, 148.71f,
                new int[] {Color.parseColor("#3A7CA1"), Color.parseColor("#7F7EB9"), Color.parseColor("#7F7EB9"), Color.parseColor("#3A7CA1")},
                new float[] {0.0564f, 0.2638f, 0.4992f, 0.7312f}, 0);
        // Hanami
        add(39, R.string.color_scheme_hanami, R.string.color_scheme_hanami_desc, true, 38.08f,
                new int[] {Color.parseColor("#EFAAB3"), Color.parseColor("#EFD696"), Color.parseColor("#A6DAA2")},
                new float[] {0.0356f, 0.3549f, 0.6878f}, 0);
        // Sunrise
        add(40, R.string.color_scheme_sunrise, R.string.color_scheme_sunrise_desc, true, 154.19f,
                new int[] {Color.parseColor("#9F4175"), Color.parseColor("#C49064"), Color.parseColor("#A6953D")},
                new float[] {0.0862f, 0.4807f, 0.7604f}, 0);
        // Cotton Candy
        add(41, R.string.color_scheme_cotton_candy, R.string.color_scheme_cotton_candy_desc, true, 180.14f,
                new int[] {Color.parseColor("#F4ABB8"), Color.parseColor("#B1C2FC")},
                new float[] {0.085f, 0.9428f}, 0);
        // Lofi Vibes
        add(42, R.string.color_scheme_lofi_vibes, R.string.color_scheme_lofi_vibes_desc, true, 179.52f,
                new int[] {Color.parseColor("#A4C0F7"), Color.parseColor("#A9E4E8"), Color.parseColor("#B0E2B8"), Color.parseColor("#CFDFA2")},
                new float[] {0.0708f, 0.3494f, 0.6512f, 0.9623f}, 0);
        // Desert Khaki
        add(43, R.string.color_scheme_desert_khaki, R.string.color_scheme_desert_khaki_desc, true, 38.99f,
                new int[] {Color.parseColor("#E7DBD0"), Color.parseColor("#DFD0B2"), Color.parseColor("#E0D6A3")},
                new float[] {0.1292f, 0.3292f, 0.5211f}, 0);
        // Memory Lane
        add(44, R.string.color_scheme_memory_lane, R.string.color_scheme_memory_lane_desc, true, 180.0f,
                new int[] {Color.parseColor("#7289DA"), Color.parseColor("#4E5D94")},
                new float[] {0.04f, 0.96f}, 0);
    }

    private GradientThemes() {
    }

    private static void add(int id, int nameResId, int descriptionResId, boolean light, float angle, int[] colors, float[] positions,
                            int imageResId) {
        sThemes.add(new GradientTheme(id, nameResId, descriptionResId, light, angle, colors, positions, imageResId));
    }

    /**
     * In display order. The ids are persisted (MainUIData): never change or reuse one.
     */
    public static List<GradientTheme> getAll() {
        return Collections.unmodifiableList(sThemes);
    }

    /**
     * @return null when the color scheme isn't a gradient one (nor a picture)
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
