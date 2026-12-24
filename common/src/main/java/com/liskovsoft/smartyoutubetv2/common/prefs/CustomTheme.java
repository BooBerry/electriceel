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
 * User-defined gradient theme (up to 5 colors, each at its stop, angle, color intensity, and dark/light base) with compact
 * shareable codes such as {@code D:5865F2,EB459E@135%50}, or {@code D:48288C:27.57,DB7F4B:71.25@141.68%50} with its stops.
 * In the colors of a gradient scheme it looks as the scheme, see #preset.<br/>
 * Or flat, as the flat schemes (Electric Blue...): a background, a side menu and an accent, as they are
 * ({@code DF:131313,0B2862,025DEE}), see #flat.
 */
public final class CustomTheme {
    public static final int CUSTOM_SCHEME_ID = 45;
    public static final int MIN_STOPS = 1;
    public static final int MAX_STOPS = 5;
    public static final int DEFAULT_ANGLE = 135;
    public static final int DEFAULT_INTENSITY = 50;
    /**
     * The colors of a flat theme, in this order
     */
    public static final int FLAT_BACKGROUND = 0;
    public static final int FLAT_SIDE_MENU = 1;
    public static final int FLAT_ACCENT = 2;
    public static final int FLAT_COLORS = 3;

    /**
     * Its colors are the theme's, as the presets' (modern_schemes_custom.xml, made by gen_gradients.py): an overlay for each hue
     * of its gradient, in steps of this many degrees, and one for grey ends (GREY). So what reads the theme (the switches, the
     * checkboxes, the panels) and what's drawn in code take the same ones (see ModernColorScheme.applyCustomOverlays).
     */
    public static final int HUE_STEP = 10;
    public static final int HUE_STEPS = 360 / HUE_STEP;
    /**
     * The step of ends without a hue (grey): no tint
     */
    public static final int GREY = HUE_STEPS;

    /**
     * Mode (D or L, then F when flat), colors (each with its stop after a {@code :}, in percent, or none: spread evenly), then
     * {@code @angle} and {@code %intensity}. The intensity only after a {@code %}: a short hex color that's all digits
     * ({@code #fff,#000}) is a color, not an intensity.
     */
    private static final Pattern CODE_PATTERN = Pattern.compile(
            "^(?:([dl]f?|dark|light)\\s*:\\s*)?(.+?)(?:@\\s*(-?\\d+(?:\\.\\d+)?))?(?:%\\s*(\\d{1,3}))?$",
            Pattern.CASE_INSENSITIVE);
    /**
     * A color, and its stop in percent ({@code 48288C:27.57})
     */
    private static final Pattern STOP_PATTERN = Pattern.compile("#?([0-9a-fA-F]{6}|[0-9a-fA-F]{3})(?::(\\d{1,3}(?:\\.\\d+)?))?");
    private static final Pattern ANGLE_QUERY_PATTERN = Pattern.compile("(?:gradientAngle|angle)\\s*=\\s*(-?\\d+(?:\\.\\d+)?)", Pattern.CASE_INSENSITIVE);
    private static final Pattern COLORS_QUERY_PATTERN = Pattern.compile("colors\\s*=\\s*([^&\\s]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern INTENSITY_QUERY_PATTERN = Pattern.compile("(?:intensity|colorMix|mix)\\s*=\\s*(\\d{1,3})", Pattern.CASE_INSENSITIVE);
    private static final Pattern LINEAR_GRADIENT_PATTERN = Pattern.compile("linear-gradient\\(([^)]+)\\)", Pattern.CASE_INSENSITIVE);

    public final boolean light;
    /**
     * No gradient: #colors are the background, the side menu and the accent (FLAT_BACKGROUND...), drawn as they are, as the
     * flat schemes'. The accent is one the app has (ModernColorScheme.accents): the theme's colors can only come from its
     * styles. Its angle and intensity aren't used, nor in its code: kept while it's edited, for the gradient it may be turned
     * back into (decoded, a flat code has the default ones).
     */
    public final boolean flat;
    public final int[] colors;
    /**
     * Of each color, from 0 to 1 along the gradient (as GradientTheme#positions), kept while the number of colors stays the same
     * (see #withColors). Null: spread evenly.
     */
    @Nullable
    public final float[] positions;
    public final float angle;
    public final int intensity;
    @Nullable
    private final GradientTheme mPreset;

    public CustomTheme(boolean light, int[] colors, float angle, int intensity) {
        this(light, colors, null, angle, intensity);
    }

    public CustomTheme(boolean light, int[] colors, @Nullable float[] positions, float angle, int intensity) {
        this(light, false, colors, positions, angle, intensity);
    }

    private CustomTheme(boolean light, boolean flat, int[] colors, @Nullable float[] positions, float angle, int intensity) {
        this.light = light;
        this.flat = flat;
        this.colors = flat ? sanitizeFlatColors(colors) : sanitizeColors(colors);
        this.positions = flat ? null : sanitizePositions(positions, this.colors.length);
        this.angle = normalizeAngle(angle);
        this.intensity = clampIntensity(intensity);
        mPreset = flat ? null : findPreset(light, this.colors);
    }

    /**
     * A flat theme (see #flat)
     *
     * @param colors the background, the side menu and the accent
     */
    public static CustomTheme flat(boolean light, int[] colors, float angle, int intensity) {
        return new CustomTheme(light, true, colors, null, angle, intensity);
    }

    /**
     * This theme flat, or a gradient, in these colors (see #flat): the angle and intensity kept
     */
    public CustomTheme withFlat(boolean isFlat, int[] newColors) {
        return new CustomTheme(light, isFlat, newColors, null, angle, intensity);
    }

    private static final Random RANDOM = new Random();

    public static CustomTheme defaultTheme() {
        return new CustomTheme(false, new int[] {0xFF5865F2, 0xFFEB459E}, DEFAULT_ANGLE, DEFAULT_INTENSITY);
    }

    /**
     * Generates a random harmonious gradient theme (2-4 stops, random angle and intensity) while preserving dark/light mode.
     * Readable whatever it picks: the text keeps 4.5:1 or more over each color under the scrim of the layers (see
     * #getScrimOpacity), the secondary text 3:1, as with the presets at their 50%.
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
            // Light: no more than 65%, or the dark text fades on the darkest hues (blue) under the side menu's thin white
            float sat = light ? (0.45f + rng.nextFloat() * 0.20f) : (0.65f + rng.nextFloat() * 0.30f);
            // Dark: no brighter than 80%, or the light text fades on the brightest hues (yellow, cyan)
            float val = light ? (0.72f + rng.nextFloat() * 0.24f) : (0.50f + rng.nextFloat() * 0.30f);
            stops[i] = Color.HSVToColor(new float[] {hue, sat, val});
        }

        float angle = rng.nextInt(24) * 15f; // 0..345 in 15 deg increments
        // Higher, the scrim thins and the gradient shows through the text: 35..50%
        int intensity = 35 + rng.nextInt(4) * 5;
        return new CustomTheme(light, stops, angle, intensity);
    }

    public CustomTheme withLight(boolean isLight) {
        return new CustomTheme(isLight, flat, colors, positions, angle, intensity);
    }

    /**
     * The stops are kept while there are as many colors, spread evenly again when there are more or fewer
     */
    public CustomTheme withColors(int[] newColors) {
        return new CustomTheme(light, flat, newColors, newColors != null && newColors.length == colors.length ? positions : null,
                angle, intensity);
    }

    public CustomTheme withAngle(float newAngle) {
        return new CustomTheme(light, flat, colors, positions, newAngle, intensity);
    }

    public CustomTheme withIntensity(int newIntensity) {
        return new CustomTheme(light, flat, colors, positions, angle, newIntensity);
    }

    /**
     * The gradient scheme this theme is in the colors of, of its tone (e.g. one picked, in the editor, its colors kept): it looks
     * as the scheme, its own colors (the accent, the background..., see ModernColorScheme.applyCustomOverlays) and its picture
     * (Moon's), whatever its stops, angle and intensity. Null for the others: their colors are made from the hues of the
     * gradient (see #backgroundHueStep).
     */
    @Nullable
    public GradientTheme preset() {
        return mPreset;
    }

    /**
     * Compact shareable theme code, e.g. {@code D:5865F2,EB459E@135%50}, or {@code D:48288C:27.57,DB7F4C:71.25@141.68%50}
     * with its stops: only when they aren't what a code without them has (see #decode), the scheme's in a scheme's colors
     * ({@code D:48288C,DB7F4B@141.68%50}, Sunset's), else spread evenly. Exact to 2 decimals (the presets' angles and stops):
     * what it decodes to is this theme.
     */
    @NonNull
    public String encode() {
        StringBuilder sb = new StringBuilder();
        sb.append(light ? 'L' : 'D');

        // Flat: its 3 colors, nothing else (see #flat)
        if (flat) {
            sb.append("F:");

            for (int i = 0; i < colors.length; i++) {
                sb.append(i > 0 ? "," : "").append(String.format(Locale.US, "%06X", colors[i] & 0xFFFFFF));
            }

            return sb.toString();
        }

        sb.append(':');
        float[] stops = Arrays.equals(positions, impliedPositions(mPreset, colors.length)) ? null
                : positions != null ? positions : evenPositions(colors.length);

        for (int i = 0; i < colors.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(String.format(Locale.US, "%06X", colors[i] & 0xFFFFFF));

            if (stops != null) {
                sb.append(':').append(number(stops[i] * 100.0));
            }
        }

        // 359.995° and up print as 360, which reads back as 0: written 0, the same angle
        String degrees = number(angle);
        sb.append('@').append("360".equals(degrees) ? "0" : degrees);
        sb.append('%').append(intensity);
        return sb.toString();
    }

    /**
     * With 2 decimals at most, none when they're zeros (135, 27.5, 141.68)
     */
    private static String number(double value) {
        return String.format(Locale.US, "%.2f", value).replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    /**
     * Parses a compact Electric Eel code ({@code D:5865F2,EB459E@135%50}), raw hex list ({@code #5865F2,#EB459E}),
     * URL query parameters ({@code colors=...&gradientAngle=...}), or CSS {@code linear-gradient(...)}.<br/>
     * A code without stops: in a scheme's colors and tone, the scheme's (a code saved before they were kept too), else spread
     * evenly.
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

        boolean isLight = modeGroup != null && (modeGroup.toLowerCase(Locale.US).startsWith("l"));
        boolean isFlat = modeGroup != null && modeGroup.length() == 2;
        Stops parsedStops = parseStops(colorsPart);

        if (parsedStops == null) {
            return null;
        }

        float parsedAngle = anglePart != null ? parseFloatSafe(anglePart, DEFAULT_ANGLE) : DEFAULT_ANGLE;
        int parsedIntensity = intensityPart != null ? parseIntSafe(intensityPart, DEFAULT_INTENSITY) : DEFAULT_INTENSITY;

        // Flat: a background, a side menu and an accent, no stops
        if (isFlat) {
            return parsedStops.colors.length == FLAT_COLORS && parsedStops.positions == null
                    ? flat(isLight, parsedStops.colors, parsedAngle, parsedIntensity) : null;
        }
        float[] positions = parsedStops.positions != null ? parsedStops.positions
                : impliedPositions(findPreset(isLight, sanitizeColors(parsedStops.colors)), parsedStops.colors.length);

        return new CustomTheme(isLight, parsedStops.colors, positions, parsedAngle, parsedIntensity);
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

            Stops parsedStops = parseStops(hexInput.toString());
            if (parsedStops != null) {
                boolean isLight = text.toLowerCase(Locale.US).contains("light");
                return new CustomTheme(isLight, parsedStops.colors, parsedStops.positions, parsedAngle, DEFAULT_INTENSITY);
            }
        }

        Matcher colorsQuery = COLORS_QUERY_PATTERN.matcher(text);
        if (colorsQuery.find()) {
            String decodedColors = colorsQuery.group(1).replace("%23", "#").replace("%2C", ",");
            Stops parsedStops = parseStops(decodedColors);
            if (parsedStops == null) {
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

            return new CustomTheme(isLight, parsedStops.colors, parsedStops.positions, parsedAngle, parsedIntensity);
        }

        return null;
    }

    /**
     * The colors of a code, and their stops when each has one
     */
    private static final class Stops {
        final int[] colors;
        @Nullable
        final float[] positions;

        Stops(int[] colors, @Nullable float[] positions) {
            this.colors = colors;
            this.positions = positions;
        }
    }

    @Nullable
    private static Stops parseStops(@Nullable String input) {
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
        List<Float> stops = new ArrayList<>();

        for (String token : tokens) {
            Matcher m = STOP_PATTERN.matcher(token);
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

            // As 27.57 is written: 0.2757f, as the presets' (GradientThemes)
            if (m.group(2) != null) {
                stops.add((float) (Double.parseDouble(m.group(2)) / 100));
            }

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

        // A stop for each color, or none: spread evenly
        float[] positions = null;
        if (stops.size() == result.length) {
            positions = new float[result.length];
            for (int i = 0; i < result.length; i++) {
                positions[i] = stops.get(i);
            }
        }

        return new Stops(result, positions);
    }

    /**
     * Converts this custom theme into a {@link GradientTheme} usable by {@code ModernGradientDrawable}: at its stops, in a
     * scheme's colors with its picture (see #preset).
     * Single-color custom themes duplicate the stop across {@code [0, 1]} so Android's {@code LinearGradient} renders them.
     */
    @NonNull
    public GradientTheme toGradientTheme(int nameResId) {
        int[] gradColors;
        float[] gradPositions;

        if (flat) {
            // Its background, the whole of it
            gradColors = new int[] {colors[FLAT_BACKGROUND], colors[FLAT_BACKGROUND]};
            gradPositions = new float[] {0f, 1f};
        } else if (colors.length == 1) {
            gradColors = new int[] {colors[0], colors[0]};
            gradPositions = new float[] {0f, 1f};
        } else if (positions != null) {
            gradColors = Arrays.copyOf(colors, colors.length);
            gradPositions = Arrays.copyOf(positions, positions.length);
        } else {
            gradColors = Arrays.copyOf(colors, colors.length);
            gradPositions = new float[colors.length];
            for (int i = 0; i < colors.length; i++) {
                gradPositions[i] = i / (float) (colors.length - 1);
            }
        }

        return new GradientTheme(CUSTOM_SCHEME_ID, nameResId, light, angle, gradColors, gradPositions,
                mPreset != null ? mPreset.imageResId : 0);
    }

    /**
     * The opacity of the scrim over the gradient of a layer (ModernColorScheme.Layer): the presets' at 50%, so a theme in a
     * scheme's colors looks as it, moved by the intensity as the one behind the screens is. Higher intensity reveals more of the
     * underlying gradient (lower scrim opacity).
     *
     * @param presetOpacity the layer's in the presets of the theme's tone (Layer#getOpacity)
     */
    public float getScrimOpacity(float presetOpacity) {
        // At 50%, the preset's itself: what's added is 0
        float change = chatOpacity(intensity / 100f) - chatOpacity(DEFAULT_INTENSITY / 100f);
        return Math.max(0f, Math.min(1f, presetOpacity + change));
    }

    /**
     * Of the scrim behind the screens (Layer#CHAT) at an intensity from 0 to 1
     */
    private float chatOpacity(float t) {
        if (light) {
            // 0% -> 0.90 white, 50% -> 0.76 white (Discord light), 100% -> 0.00 white (bare gradient)
            return t <= 0.5f
                    ? 0.90f - (0.90f - 0.76f) * (t / 0.5f)
                    : 0.76f * (1f - (t - 0.5f) / 0.5f);
        }

        // 0% -> 0.85 black, 50% -> 0.64 black (Discord dark), 100% -> 0.15 black
        return t <= 0.5f
                ? 0.85f - (0.85f - 0.64f) * (t / 0.5f)
                : 0.64f - (0.64f - 0.15f) * ((t - 0.5f) / 0.5f);
    }

    /**
     * The hue step of the background and the cards' text area (see HUE_STEP): the darker end's hue in a dark theme, the lighter
     * end's in a light one, the other end's when that one is grey
     */
    public int backgroundHueStep() {
        // Flat: its background's
        if (flat) {
            return hueStep(colors[FLAT_BACKGROUND], colors[FLAT_BACKGROUND]);
        }

        return light ? hueStep(lighterStop(), darkerStop()) : hueStep(darkerStop(), lighterStop());
    }

    /**
     * The hue step of the accent (watch progress, the switches and checkboxes): the lighter end's hue in a dark theme, the
     * darker end's in a light one, the other end's when that one is grey
     */
    public int accentHueStep() {
        return light ? hueStep(darkerStop(), lighterStop()) : hueStep(lighterStop(), darkerStop());
    }

    /**
     * What the expanded rail (brand) takes 30% of into the background: the lighter end, the darker one in a light theme whose
     * lighter end is grey
     */
    public int brandStop() {
        return light && isGrey(lighterStop()) ? darkerStop() : lighterStop();
    }

    private int lighterStop() {
        int first = colors[0];
        int last = colors[colors.length - 1];
        return ColorUtils.calculateLuminance(first) > ColorUtils.calculateLuminance(last) ? first : last;
    }

    private int darkerStop() {
        int first = colors[0];
        int last = colors[colors.length - 1];
        return ColorUtils.calculateLuminance(first) > ColorUtils.calculateLuminance(last) ? last : first;
    }

    /**
     * @return the step of the color's hue, of the other's when it's grey, GREY when both are
     */
    private static int hueStep(int color, int other) {
        float[] hsl = new float[3];
        ColorUtils.colorToHSL(isGrey(color) ? other : color, hsl);

        if (hsl[1] == 0f) {
            return GREY;
        }

        return Math.round(hsl[0] / HUE_STEP) % HUE_STEPS;
    }

    private static boolean isGrey(int color) {
        float[] hsl = new float[3];
        ColorUtils.colorToHSL(color, hsl);
        return hsl[1] == 0f;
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

    /**
     * The 3 of a flat theme: missing ones the background's, more left out
     */
    private static int[] sanitizeFlatColors(int[] raw) {
        int[] colors = sanitizeColors(raw);
        int[] out = new int[FLAT_COLORS];

        for (int i = 0; i < FLAT_COLORS; i++) {
            out[i] = i < colors.length ? colors[i] : colors[0];
        }

        return out;
    }

    /**
     * Each from 0 to 1, none before the one before it (as the gradient takes them). Null when they're spread evenly (to the
     * precision of a code: 0.01%), or not one for each color.
     */
    @Nullable
    private static float[] sanitizePositions(@Nullable float[] raw, int count) {
        if (raw == null || raw.length < count || count < 2) {
            return null;
        }

        float[] out = new float[count];
        boolean even = true;

        for (int i = 0; i < count; i++) {
            out[i] = Math.max(i > 0 ? out[i - 1] : 0f, Math.min(1f, raw[i]));
            even &= Math.abs(out[i] - i / (float) (count - 1)) < 0.00005f;
        }

        return even ? null : out;
    }

    /**
     * The stops of a code without them (see #decode): the scheme's, null (spread evenly) without one
     */
    @Nullable
    private static float[] impliedPositions(@Nullable GradientTheme preset, int count) {
        return preset != null ? sanitizePositions(preset.positions, count) : null;
    }

    private static float[] evenPositions(int count) {
        float[] even = new float[count];

        for (int i = 0; i < count; i++) {
            even[i] = count > 1 ? i / (float) (count - 1) : 0f;
        }

        return even;
    }

    @Nullable
    private static GradientTheme findPreset(boolean light, int[] colors) {
        for (GradientTheme theme : GradientThemes.getAll()) {
            if (theme.light == light && Arrays.equals(theme.colors, colors)) {
                return theme;
            }
        }

        return null;
    }

    private static float normalizeAngle(float a) {
        // Too large for a float (a code's @ with 40 digits: Infinity, NaN here): its code would read @NaN, unreadable
        if (Float.isNaN(a) || Float.isInfinite(a)) {
            return DEFAULT_ANGLE;
        }

        float mod = a % 360f;

        if (mod < 0) {
            mod += 360f;
        }

        // Not -0: its code would read @-0. Nor 360, a hair under 0 rounded up (-0.00001 + 360): its code would read back as 0
        return mod == 0f || mod >= 360f ? 0f : mod;
    }

    /**
     * The same look: tone, flat or not, colors, stops, angle and intensity. Flat, its tone and colors only: its angle and
     * intensity aren't used, nor in its code (see #flat).
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }

        if (!(o instanceof CustomTheme)) {
            return false;
        }

        CustomTheme other = (CustomTheme) o;
        return light == other.light && flat == other.flat && Arrays.equals(colors, other.colors)
                && Arrays.equals(positions, other.positions)
                && (flat || Float.compare(angle, other.angle) == 0 && intensity == other.intensity);
    }

    @Override
    public int hashCode() {
        int result = (light ? 1 : 0) + (flat ? 2 : 0);
        result = 31 * result + Arrays.hashCode(colors);
        result = 31 * result + Arrays.hashCode(positions);

        if (flat) {
            return result;
        }

        result = 31 * result + Float.floatToIntBits(angle);
        return 31 * result + intensity;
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
