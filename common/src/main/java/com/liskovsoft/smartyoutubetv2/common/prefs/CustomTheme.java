package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.graphics.Color;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import com.liskovsoft.smartyoutubetv2.common.prefs.GradientThemes.GradientTheme;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * User-defined gradient theme (up to 5 colors, angle, colour intensity, and dark/light base) with compact shareable codes
 * such as {@code D:5865F2,EB459E@135%50}.
 */
public final class CustomTheme {
    public static final int CUSTOM_SCHEME_ID = 45;
    public static final int MIN_STOPS = 1;
    public static final int MAX_STOPS = 5;
    public static final int DEFAULT_ANGLE = 135;
    public static final int DEFAULT_INTENSITY = 50;

    private static final int MODERN_BG_DARK = 0xFF131313;
    private static final int MODERN_BG_LIGHT = 0xFFFFFFFF;
    private static final int CARD_BG_DARK = 0xFF121212;
    private static final int CARD_BG_LIGHT = 0xFFEDEDED;

    private static final Pattern CODE_PATTERN = Pattern.compile(
            "^(?:([dl]|dark|light)\\s*:\\s*)?(.+?)(?:@\\s*(-?\\d+(?:\\.\\d+)?))?(?:[%#]\\s*(\\d{1,3}))?$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern HEX_PATTERN = Pattern.compile("#?([0-9a-fA-F]{6}|[0-9a-fA-F]{3})\\b");
    private static final Pattern ANGLE_QUERY_PATTERN = Pattern.compile("(?:gradientAngle|angle)\\s*=\\s*(-?\\d+(?:\\.\\d+)?)", Pattern.CASE_INSENSITIVE);
    private static final Pattern COLORS_QUERY_PATTERN = Pattern.compile("colors\\s*=\\s*([^&\\s]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern INTENSITY_QUERY_PATTERN = Pattern.compile("(?:intensity|colorMix|mix)\\s*=\\s*(\\d{1,3})", Pattern.CASE_INSENSITIVE);
    private static final Pattern LINEAR_GRADIENT_PATTERN = Pattern.compile("linear-gradient\\(([^)]+)\\)", Pattern.CASE_INSENSITIVE);

    /**
     * Derived theme colors for surfaces tinted from the gradient stops (mirrors {@code gen_gradients.py}).
     */
    public static final class Palette {
        public final int background;
        public final int brand;
        public final int accent;
        public final int cardBackground;

        public Palette(int background, int brand, int accent, int cardBackground) {
            this.background = background;
            this.brand = brand;
            this.accent = accent;
            this.cardBackground = cardBackground;
        }
    }

    public final boolean light;
    public final int[] colors;
    public final float angle;
    public final int intensity;
    private Palette mPalette;

    public CustomTheme(boolean light, int[] colors, float angle, int intensity) {
        this.light = light;
        this.colors = sanitizeColors(colors);
        this.angle = normalizeAngle(angle);
        this.intensity = clampIntensity(intensity);
    }

    private static final Random RANDOM = new Random();

    public static CustomTheme defaultTheme() {
        return new CustomTheme(false, new int[] {0xFF5865F2, 0xFFEB459E}, DEFAULT_ANGLE, DEFAULT_INTENSITY);
    }

    /**
     * Generates a random harmonious gradient theme (2-4 stops, random angle and intensity) while preserving dark/light mode.
     */
    public static CustomTheme surpriseMe(boolean light) {
        return surpriseMe(light, RANDOM);
    }

    public static CustomTheme surpriseMe(boolean light, Random rng) {
        int count = 2 + rng.nextInt(3); // 2..4 stops
        int[] stops = new int[count];
        float baseHue = rng.nextFloat() * 360f;
        float hueStep = 35f + rng.nextFloat() * 55f;
        if (rng.nextBoolean()) {
            hueStep = -hueStep;
        }

        for (int i = 0; i < count; i++) {
            float hue = ((baseHue + i * hueStep) % 360f + 360f) % 360f;
            float sat = light ? (0.45f + rng.nextFloat() * 0.45f) : (0.65f + rng.nextFloat() * 0.30f);
            float val = light ? (0.72f + rng.nextFloat() * 0.24f) : (0.50f + rng.nextFloat() * 0.45f);
            stops[i] = Color.HSVToColor(new float[] {hue, sat, val});
        }

        float angle = rng.nextInt(24) * 15f; // 0..345 in 15 deg increments
        int intensity = 35 + rng.nextInt(11) * 5; // 35..85%
        return new CustomTheme(light, stops, angle, intensity);
    }

    public CustomTheme withLight(boolean isLight) {
        return new CustomTheme(isLight, colors, angle, intensity);
    }

    public CustomTheme withColors(int[] newColors) {
        return new CustomTheme(light, newColors, angle, intensity);
    }

    public CustomTheme withAngle(float newAngle) {
        return new CustomTheme(light, colors, newAngle, intensity);
    }

    public CustomTheme withIntensity(int newIntensity) {
        return new CustomTheme(light, colors, angle, newIntensity);
    }

    /**
     * Compact shareable theme code, e.g. {@code D:5865F2,EB459E@135%50}.
     */
    @NonNull
    public String encode() {
        StringBuilder sb = new StringBuilder();
        sb.append(light ? 'L' : 'D').append(':');

        for (int i = 0; i < colors.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(String.format(Locale.US, "%06X", colors[i] & 0xFFFFFF));
        }

        sb.append('@').append(Math.round(angle));
        sb.append('%').append(intensity);
        return sb.toString();
    }

    /**
     * Parses a compact Electric Eel code ({@code D:5865F2,EB459E@135%50}), raw hex list ({@code #5865F2,#EB459E}),
     * URL query parameters ({@code colors=...&gradientAngle=...}), or CSS {@code linear-gradient(...)}.
     *
     * @return parsed theme, or {@code null} if no valid color stops were found
     */
    @Nullable
    public static CustomTheme decode(@Nullable String raw) {
        if (raw == null) {
            return null;
        }

        String text = raw.trim();
        if (text.isEmpty()) {
            return null;
        }

        CustomTheme cssOrUrl = decodeCssOrUrl(text);
        if (cssOrUrl != null) {
            return cssOrUrl;
        }

        Matcher matcher = CODE_PATTERN.matcher(text);
        if (!matcher.matches()) {
            return null;
        }

        String modeGroup = matcher.group(1);
        String colorsPart = matcher.group(2);
        String anglePart = matcher.group(3);
        String intensityPart = matcher.group(4);

        boolean isLight = modeGroup != null && (modeGroup.equalsIgnoreCase("l") || modeGroup.equalsIgnoreCase("light"));
        int[] parsedColors = parseHexColors(colorsPart);

        if (parsedColors == null) {
            return null;
        }

        float parsedAngle = anglePart != null ? parseFloatSafe(anglePart, DEFAULT_ANGLE) : DEFAULT_ANGLE;
        int parsedIntensity = intensityPart != null ? parseIntSafe(intensityPart, DEFAULT_INTENSITY) : DEFAULT_INTENSITY;

        return new CustomTheme(isLight, parsedColors, parsedAngle, parsedIntensity);
    }

    @Nullable
    private static CustomTheme decodeCssOrUrl(String text) {
        Matcher lg = LINEAR_GRADIENT_PATTERN.matcher(text);
        if (lg.find()) {
            String inner = lg.group(1);
            String[] parts = inner.split(",");
            float parsedAngle = DEFAULT_ANGLE;
            int startIdx = 0;

            if (parts.length > 0 && parts[0].toLowerCase(Locale.US).contains("deg")) {
                String num = parts[0].replaceAll("[^0-9.-]", "");
                parsedAngle = parseFloatSafe(num, DEFAULT_ANGLE);
                startIdx = 1;
            }

            StringBuilder hexInput = new StringBuilder();
            for (int i = startIdx; i < parts.length; i++) {
                hexInput.append(parts[i]).append(' ');
            }

            int[] parsedColors = parseHexColors(hexInput.toString());
            if (parsedColors != null) {
                boolean isLight = text.toLowerCase(Locale.US).contains("light");
                return new CustomTheme(isLight, parsedColors, parsedAngle, DEFAULT_INTENSITY);
            }
        }

        Matcher colorsQuery = COLORS_QUERY_PATTERN.matcher(text);
        if (colorsQuery.find()) {
            String decodedColors = colorsQuery.group(1).replace("%23", "#").replace("%2C", ",");
            int[] parsedColors = parseHexColors(decodedColors);
            if (parsedColors == null) {
                return null;
            }

            boolean isLight = text.toLowerCase(Locale.US).contains("theme=light")
                    || text.toLowerCase(Locale.US).contains("base=light")
                    || text.toLowerCase(Locale.US).contains("light=true");

            float parsedAngle = DEFAULT_ANGLE;
            Matcher angleQuery = ANGLE_QUERY_PATTERN.matcher(text);
            if (angleQuery.find()) {
                parsedAngle = parseFloatSafe(angleQuery.group(1), DEFAULT_ANGLE);
            }

            int parsedIntensity = DEFAULT_INTENSITY;
            Matcher intensityQuery = INTENSITY_QUERY_PATTERN.matcher(text);
            if (intensityQuery.find()) {
                parsedIntensity = parseIntSafe(intensityQuery.group(1), DEFAULT_INTENSITY);
            }

            return new CustomTheme(isLight, parsedColors, parsedAngle, parsedIntensity);
        }

        return null;
    }

    @Nullable
    private static int[] parseHexColors(@Nullable String input) {
        if (input == null) {
            return null;
        }

        // Only allow whitespace, commas, hyphens, semicolons, and hex tokens so stray text doesn't falsely match
        String cleaned = input.replace(',', ' ').replace(';', ' ').replace('-', ' ').trim();
        if (cleaned.isEmpty()) {
            return null;
        }

        String[] tokens = cleaned.split("\\s+");
        List<Integer> list = new ArrayList<>();

        for (String token : tokens) {
            Matcher m = HEX_PATTERN.matcher(token);
            if (!m.matches()) {
                return null;
            }

            String hex = m.group(1);
            if (hex.length() == 3) {
                hex = "" + hex.charAt(0) + hex.charAt(0)
                        + hex.charAt(1) + hex.charAt(1)
                        + hex.charAt(2) + hex.charAt(2);
            }

            list.add(Color.parseColor("#" + hex));
            if (list.size() == MAX_STOPS) {
                break;
            }
        }

        if (list.isEmpty()) {
            return null;
        }

        int[] result = new int[list.size()];
        for (int i = 0; i < list.size(); i++) {
            result[i] = list.get(i);
        }
        return result;
    }

    /**
     * Converts this custom theme into a {@link GradientTheme} usable by {@code ModernGradientDrawable}.
     * Single-color custom themes duplicate the stop across {@code [0, 1]} so Android's {@code LinearGradient} renders them.
     */
    @NonNull
    public GradientTheme toGradientTheme(int nameResId) {
        int[] gradColors;
        float[] positions;

        if (colors.length == 1) {
            gradColors = new int[] {colors[0], colors[0]};
            positions = new float[] {0f, 1f};
        } else {
            gradColors = Arrays.copyOf(colors, colors.length);
            positions = new float[colors.length];
            for (int i = 0; i < colors.length; i++) {
                positions[i] = i / (float) (colors.length - 1);
            }
        }

        return new GradientTheme(CUSTOM_SCHEME_ID, nameResId, light, angle, gradColors, positions, 1f, 0);
    }

    /**
     * Maps {@link #intensity} (0..100) to the scrim opacity overlaid on the gradient.
     * Higher intensity reveals more of the underlying gradient (lower scrim opacity); 50% aligns with preset Discord themes.
     *
     * @param layerReduction small reduction applied to elevated layers (e.g. sidebar 0.04f, nav rail 0.08f)
     */
    public float getScrimOpacity(float layerReduction) {
        float t = intensity / 100f;
        float chatOpacity;

        if (light) {
            // 0% -> 0.90 white, 50% -> 0.76 white (Discord light), 100% -> 0.00 white (bare gradient)
            chatOpacity = t <= 0.5f
                    ? 0.90f - (0.90f - 0.76f) * (t / 0.5f)
                    : 0.76f * (1f - (t - 0.5f) / 0.5f);
        } else {
            // 0% -> 0.85 black, 50% -> 0.64 black (Discord dark), 100% -> 0.15 black
            chatOpacity = t <= 0.5f
                    ? 0.85f - (0.85f - 0.64f) * (t / 0.5f)
                    : 0.64f - (0.64f - 0.15f) * ((t - 0.5f) / 0.5f);
        }

        return Math.max(0f, Math.min(1f, chatOpacity - layerReduction));
    }

    @NonNull
    public Palette palette() {
        if (mPalette == null) {
            mPalette = derivePalette();
        }
        return mPalette;
    }

    private Palette derivePalette() {
        int first = colors[0];
        int last = colors[colors.length - 1];
        int lightStop = ColorUtils.calculateLuminance(first) > ColorUtils.calculateLuminance(last) ? first : last;
        int darkStop = ColorUtils.calculateLuminance(first) > ColorUtils.calculateLuminance(last) ? last : first;

        float[] hslLight = new float[3];
        float[] hslDark = new float[3];
        ColorUtils.colorToHSL(lightStop, hslLight);
        ColorUtils.colorToHSL(darkStop, hslDark);

        if (light) {
            float[] pickLight = hslLight[1] == 0f ? hslDark : hslLight;
            int base = ColorUtils.HSLToColor(new float[] {pickLight[0], 1f, 0.90f});
            int background = ColorUtils.blendARGB(MODERN_BG_LIGHT, base, 0.5f);
            int brand = ColorUtils.blendARGB(background, hslLight[1] == 0f ? darkStop : lightStop, 0.3f);
            float[] accentHsl = new float[] {
                    hslDark[0],
                    Math.max(hslDark[1], 0.60f),
                    Math.min(Math.max(hslDark[2], 0.38f), 0.45f)
            };
            int accent = ColorUtils.HSLToColor(accentHsl);
            int card = ColorUtils.blendARGB(CARD_BG_LIGHT, base, 0.5f);
            return new Palette(background, brand, accent, card);
        } else {
            float[] pickDark = hslDark[1] == 0f ? hslLight : hslDark;
            int base = ColorUtils.HSLToColor(new float[] {pickDark[0], 1f, 0.05f});
            int background = ColorUtils.blendARGB(MODERN_BG_DARK, base, 0.5f);
            int brand = ColorUtils.blendARGB(background, lightStop, 0.3f);
            float[] accentHsl = new float[] {
                    hslLight[0],
                    Math.max(hslLight[1], 0.60f),
                    Math.min(Math.max(hslLight[2], 0.45f), 0.60f)
            };
            int accent = ColorUtils.HSLToColor(accentHsl);
            int card = ColorUtils.blendARGB(CARD_BG_DARK, base, 0.5f);
            return new Palette(background, brand, accent, card);
        }
    }

    private static int[] sanitizeColors(int[] raw) {
        if (raw == null || raw.length == 0) {
            return new int[] {0xFF5865F2, 0xFFEB459E};
        }

        int len = Math.min(raw.length, MAX_STOPS);
        int[] out = new int[len];
        for (int i = 0; i < len; i++) {
            out[i] = raw[i] | 0xFF000000;
        }
        return out;
    }

    private static float normalizeAngle(float a) {
        float mod = a % 360f;
        return mod < 0 ? mod + 360f : mod;
    }

    private static int clampIntensity(int value) {
        return Math.max(0, Math.min(100, value));
    }

    private static float parseFloatSafe(String s, float fallback) {
        try {
            return Float.parseFloat(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static int parseIntSafe(String s, int fallback) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
