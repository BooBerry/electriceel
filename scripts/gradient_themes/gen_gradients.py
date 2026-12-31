"""Generates Electric Eel's gradient color schemes from the extracted theme data.

Usage: python3 -I gen_gradients.py <discord_themes.json> <electriceel repo>
Writes:
  common/.../prefs/GradientThemes.java
  smarttubetv/src/main/res/values/modern_schemes_gradient.xml
  smarttubetv/src/main/res/values/modern_schemes_custom.xml
  smarttubetv/.../ui/modern/common/CustomSchemeOverlays.java
and prints the strings and the ModernColorScheme switch cases. Each theme has a description too (<its string>_desc), by hand.
"""
import colorsys
import json
import sys

THEMES, REPO = sys.argv[1], sys.argv[2]
FIRST_ID = 20
FIRST_LIGHT_ID = 36
# Renamed: Discord's own coinages (Blurple) and the trademark of its limited-time theme (Vice City) aren't ours to ship;
# Sherbert as it's spelled. Easter Egg is Discord's key for Memory Lane. The ids stay (persisted, see GradientThemes).
KEYS = {"MIDNIGHT_BLURPLE": "MIDNIGHT_INDIGO", "BLURPLE_TWILIGHT": "BLUE_TWILIGHT", "VICE_CITY": "SYNTHWAVE",
        "CITRUS_SHERBERT": "CITRUS_SHERBET", "EASTER_EGG": "MEMORY_LANE"}
NAMES = {"UNDER_THE_SEA": "Under the Sea", "MIDNIGHT_INDIGO": "Midnight Indigo", "BLUE_TWILIGHT": "Blue Twilight",
         "SYNTHWAVE": "Synthwave", "CITRUS_SHERBET": "Citrus Sherbet"}
MODERN_BG = "#131313"
MODERN_BG_LIGHT = "#FFFFFF"
CARD_BG = "#121212"
CARD_BG_LIGHT = "#EDEDED"
# Ours, after Discord's. Moon: a picture instead of the gradient (drawable in common, see gen_moon.py). Its gradient (cool greys)
# is what the scheme falls back to; the colors are picked by hand, a grey has no hue to tint from.
# Electric Blue Gradient: Electric Blue's shelf, background and accent (colors.xml) as a gradient, tinted from it as Discord's
# are, but with Electric Blue's black cards (a color given is taken as it is, the others derived). The default of the modern
# and hybrid skins (MainUIData).
EXTRA = [dict(id=35, key="MOON", name="Moon", camel="Moon", res="color_scheme_moon", light=False, image="scheme_moon_surface", angle=135.0,
              stops=[["#8C909C", 0], ["#2E3038", 100]],
              background="#101216", brand="#3B3F48", accent="#AFC0E0", card="#0F1115"),
         dict(id=46, key="ELECTRIC_BLUE_GRADIENT", name="Electric Blue Gradient", camel="ElectricBlueGradient",
              res="color_scheme_electric_blue_gradient", light=False, angle=135.0,
              stops=[["#060F30", 0], ["#0B2862", 50], ["#025DEE", 100]], card="#000000")]


def rgb(h):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) / 255 for i in (0, 2, 4))


def hexc(c):
    return "#%02X%02X%02X" % tuple(round(max(0, min(1, v)) * 255) for v in c)


def lum(c):
    def ch(v):
        return v / 12.92 if v <= 0.03928 else ((v + 0.055) / 1.055) ** 2.4
    r, g, b = map(ch, c)
    return 0.2126 * r + 0.7152 * g + 0.0722 * b


def hsl(c):
    h, l, s = colorsys.rgb_to_hls(*c)
    return h, s, l


def from_hsl(h, s, l):
    return colorsys.hls_to_rgb(h, l, s)


def mix(a, b, t):
    return tuple(x + (y - x) * t for x, y in zip(a, b))


def derive(stops, is_light):
    # Discord: the first and last stops; dark themes tint from the darker stop (5% lightness), light themes from the
    # lighter stop (90% lightness). Fallback to the other stop if the chosen one has no hue (e.g. black/white).
    first, last = rgb(stops[0][0]), rgb(stops[-1][0])
    light, dark = (first, last) if lum(first) > lum(last) else (last, first)
    if is_light:
        if hsl(light)[1] == 0:
            light = dark
        base = from_hsl(hsl(light)[0], 1, 0.9)
        background = mix(rgb(MODERN_BG_LIGHT), base, 0.5)
        dh, ds, dl = hsl(dark)
        brand = mix(background, light, 0.3)
        accent = from_hsl(dh, max(ds, 0.6), min(max(dl, 0.38), 0.45))
        card = mix(rgb(CARD_BG_LIGHT), base, 0.5)
    else:
        if hsl(dark)[1] == 0:
            dark = light
        base = from_hsl(hsl(dark)[0], 1, 0.05)
        background = mix(rgb(MODERN_BG), base, 0.5)
        lh, ls, ll = hsl(light)
        brand = mix(background, light, 0.3)
        accent = from_hsl(lh, max(ls, 0.6), min(max(ll, 0.45), 0.6))
        card = mix(rgb(CARD_BG), base, 0.5)
    return dict(background=hexc(background), brand=hexc(brand), accent=hexc(accent), card=hexc(card))



all_themes = json.load(open(THEMES))
dark_themes = [t for t in all_themes if not t["light"]]
light_themes = [t for t in all_themes if t["light"]]
rows = []
for i, t in enumerate(dark_themes):
    key = KEYS.get(t["id"], t["id"])
    name = NAMES.get(key, t["name"])
    camel = "".join(w.capitalize() for w in key.split("_"))
    res = "color_scheme_" + key.lower()
    rows.append(dict(id=FIRST_ID + i, key=key, name=name, camel=camel, res=res, light=False, angle=t["angle"],
                     stops=t["stops"], **derive(t["stops"], False)))
rows += [r if "background" in r else dict(derive(r["stops"], r["light"]), **r) for r in EXTRA]
for i, t in enumerate(light_themes):
    key = KEYS.get(t["id"], t["id"])
    name = NAMES.get(key, t["name"])
    camel = "".join(w.capitalize() for w in key.split("_"))
    res = "color_scheme_" + key.lower()
    rows.append(dict(id=FIRST_LIGHT_ID + i, key=key, name=name, camel=camel, res=res, light=True, angle=t["angle"],
                     stops=t["stops"], **derive(t["stops"], True)))

# GradientThemes.java
java = []
java.append("""package com.liskovsoft.smartyoutubetv2.common.prefs;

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

    static {""")
for r in rows:
    colors = ", ".join('Color.parseColor("%s")' % c.upper() for c, _ in r["stops"])
    positions = ", ".join("%sf" % round(p / 100, 4) for _, p in r["stops"])
    image = "R.drawable." + r["image"] if "image" in r else "0"
    java.append('        // %s\n        add(%d, R.string.%s, R.string.%s_desc, %s, %sf,\n                new int[] {%s},\n                new float[] {%s}, %s);'
                % (r["name"], r["id"], r["res"], r["res"], "true" if r["light"] else "false", r["angle"], colors, positions, image))
java.append("""    }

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
""")
open(REPO + "/common/src/main/java/com/liskovsoft/smartyoutubetv2/common/prefs/GradientThemes.java", "w").write("\n".join(java))

# modern_schemes_gradient.xml
xml = ["""<?xml version="1.0" encoding="utf-8"?>
<!--
    The gradient color schemes (GradientThemes): the colors of the modern and hybrid skins tinted from each gradient.
    Generated by gen_gradients.py, as Discord tints its client themes: the base is the darker end of the gradient at full
    saturation and 5% lightness, mixed half and half into the background (panels, pages) and the cards' text area. The
    expanded rail takes 30% of the lighter end, the accent is the lighter end, kept between 45% and 60% lightness.
    The gradient itself is drawn behind the screens in code (ModernColorScheme.gradient). The shelf background stays the one of
    the classic theme they share (Dark Grey), for the screens without the gradient.
-->
<resources>
    <!-- The parent of the gradient schemes (their names make it theirs): the default modern scheme's values -->
    <style name="ThemeOverlay.Modern.Scheme.Gradient" />
"""]
for r in rows:
    key = r["key"].lower()
    # Colors as resources: some attributes take only a reference (e.g. cardDefaultBackground)
    xml.append("""    <!-- %s -->
    <color name="scheme_gradient_%s_background">%s</color>
    <color name="scheme_gradient_%s_brand">%s</color>
    <color name="scheme_gradient_%s_accent">%s</color>
    <color name="scheme_gradient_%s_card_background">%s</color>
    <style name="ThemeOverlay.Modern.Scheme.Gradient.%s">
        <item name="modernBackground">@color/scheme_gradient_%s_background</item>
        <item name="modernBrand">@color/scheme_gradient_%s_brand</item>
        <item name="modernAccent">@color/scheme_gradient_%s_accent</item>
        <item name="modernLogo">@mipmap/app_logo</item>
        <item name="cardDefaultBackground">@color/scheme_gradient_%s_card_background</item>
        <item name="cardSelectedBackground">@color/card_selected_background_white</item>
        <item name="modernShelfBackground">@color/scheme_grey_shelf_background_dark</item>
    </style>
""" % (r["name"], key, r["background"], key, r["brand"], key, r["accent"], key, r["card"], r["camel"], key, key, key, key))
# The user's own (CustomTheme): its colors are the theme's, as the presets', so what reads the theme (the switches, the
# checkboxes, the panels) and what's drawn in code (ModernColorScheme) agree. Over this overlay, one of each hue of its
# gradient in steps of CUSTOM_HUE_STEP degrees and one of grey ends (modern_schemes_custom.xml, see
# CustomTheme#backgroundHueStep), picked through their table (CustomSchemeOverlays.java). These: the default custom theme's.
CUSTOM_HUE_STEP = 10  # CustomTheme.HUE_STEP
CUSTOM_STEPS = 360 // CUSTOM_HUE_STEP
# The accent at one saturation and lightness, within the ranges of the presets' (see derive)
CUSTOM_ACCENT = {False: (0.75, 0.55), True: (0.75, 0.42)}
# Grey ends: the default scheme's
CUSTOM_GREY_ACCENT = "@color/modern_progress"
DEFAULT_CUSTOM = ["#5865F2", "#EB459E"]  # CustomTheme.defaultTheme(), dark


def custom_colors(is_light, step):
    """The background, the cards' text area and the accent of a hue step (CUSTOM_STEPS: grey ends, no accent of its own)."""
    grey = step == CUSTOM_STEPS
    hue = 0 if grey else step * CUSTOM_HUE_STEP / 360
    base = from_hsl(hue, 0 if grey else 1, 0.9 if is_light else 0.05)
    background = mix(rgb(MODERN_BG_LIGHT if is_light else MODERN_BG), base, 0.5)
    card = mix(rgb(CARD_BG_LIGHT if is_light else CARD_BG), base, 0.5)
    sat, lightness = CUSTOM_ACCENT[is_light]
    return hexc(background), hexc(card), None if grey else hexc(from_hsl(hue, sat, lightness))


def custom_step(color, other):
    """CustomTheme.hueStep: the step of the color's hue, of the other's when it's grey"""
    for c in (color, other):
        h, s, _ = hsl(rgb(c))
        if s != 0:
            return int(h * 360 / CUSTOM_HUE_STEP + 0.5) % CUSTOM_STEPS
    return CUSTOM_STEPS


def custom_name(step):
    return "Grey" if step == CUSTOM_STEPS else "H%d" % (step * CUSTOM_HUE_STEP)


lighter, darker = sorted(DEFAULT_CUSTOM[::len(DEFAULT_CUSTOM) - 1], key=lambda c: lum(rgb(c)), reverse=True)
default_background, default_card, _ = custom_colors(False, custom_step(darker, lighter))
default_accent = custom_colors(False, custom_step(lighter, darker))[2]
default_brand = hexc(mix(rgb(default_background), rgb(lighter), 0.3))
xml.append("""    <!-- Custom: the default custom theme's colors, a custom theme's own over them (modern_schemes_custom.xml) -->
    <color name="scheme_gradient_custom_background">%s</color>
    <color name="scheme_gradient_custom_brand">%s</color>
    <color name="scheme_gradient_custom_accent">%s</color>
    <color name="scheme_gradient_custom_card_background">%s</color>
    <style name="ThemeOverlay.Modern.Scheme.Gradient.Custom">
        <item name="modernBackground">@color/scheme_gradient_custom_background</item>
        <item name="modernBrand">@color/scheme_gradient_custom_brand</item>
        <item name="modernAccent">@color/scheme_gradient_custom_accent</item>
        <item name="modernLogo">@mipmap/app_logo</item>
        <item name="cardDefaultBackground">@color/scheme_gradient_custom_card_background</item>
        <item name="cardSelectedBackground">@color/card_selected_background_white</item>
        <item name="modernShelfBackground">@color/scheme_grey_shelf_background_dark</item>
    </style>
""" % (default_background, default_brand, default_accent, default_card))
xml.append("</resources>\n")
open(REPO + "/smarttubetv/src/main/res/values/modern_schemes_gradient.xml", "w").write("\n".join(xml))

# modern_schemes_custom.xml and its table: the overlays of a custom theme, by the hue steps of its gradient
cxml = ["""<?xml version="1.0" encoding="utf-8"?>
<!--
    The user's own color scheme (CustomTheme, Custom): its colors from the hues of its gradient, as the theme's, so what reads
    the theme (the switches, the checkboxes, the panels) and what's drawn in code (ModernColorScheme) take the same ones. Over
    ThemeOverlay.Modern.Scheme.Gradient.Custom, a Base (the background, the cards' text area) and an Accent for each hue in
    steps of %d degrees and for grey ends (see CustomTheme#backgroundHueStep, ModernColorScheme.applyCustomOverlays).
    Generated by gen_gradients.py.
-->
<resources>
""" % CUSTOM_HUE_STEP]
for is_light in (False, True):
    tone = "Light" if is_light else "Dark"
    for step in range(CUSTOM_STEPS + 1):
        name = custom_name(step)
        key = "%s_%s" % (tone.lower(), name.lower())
        background, card, accent = custom_colors(is_light, step)
        cxml.append("""    <color name="scheme_custom_%s_background">%s</color>
    <color name="scheme_custom_%s_card_background">%s</color>
    <style name="ThemeOverlay.Modern.Scheme.Custom.%s.Base.%s" parent="">
        <item name="modernBackground">@color/scheme_custom_%s_background</item>
        <item name="cardDefaultBackground">@color/scheme_custom_%s_card_background</item>
    </style>""" % (key, background, key, card, tone, name, key, key))
        if accent:
            cxml.append("""    <color name="scheme_custom_%s_accent">%s</color>""" % (key, accent))
        cxml.append("""    <style name="ThemeOverlay.Modern.Scheme.Custom.%s.Accent.%s" parent="">
        <item name="modernAccent">%s</item>
    </style>
""" % (tone, name, "@color/scheme_custom_%s_accent" % key if accent else CUSTOM_GREY_ACCENT))
cxml.append("</resources>\n")
open(REPO + "/smarttubetv/src/main/res/values/modern_schemes_custom.xml", "w").write("\n".join(cxml))


def custom_table(kind, tone):
    return ",\n            ".join("R.style.ThemeOverlay_Modern_Scheme_Custom_%s_%s_%s" % (tone, kind, custom_name(step))
                                   for step in range(CUSTOM_STEPS + 1))


open(REPO + "/smarttubetv/src/main/java/com/liskovsoft/smartyoutubetv2/tv/ui/modern/common/CustomSchemeOverlays.java", "w").write(
    """package com.liskovsoft.smartyoutubetv2.tv.ui.modern.common;

import com.liskovsoft.smartyoutubetv2.tv.R;

/**
 * The overlays of the user's own color scheme (Custom), by the hue step of its gradient, grey ends last (see
 * CustomTheme#backgroundHueStep, modern_schemes_custom.xml). Generated, see gen_gradients.py.
 */
public final class CustomSchemeOverlays {
    public static final int[] DARK_BASE = {
            %s
    };
    public static final int[] DARK_ACCENT = {
            %s
    };
    public static final int[] LIGHT_BASE = {
            %s
    };
    public static final int[] LIGHT_ACCENT = {
            %s
    };

    private CustomSchemeOverlays() {
    }
}
""" % (custom_table("Base", "Dark"), custom_table("Accent", "Dark"), custom_table("Base", "Light"), custom_table("Accent", "Light")))

print("=== strings")
for r in rows:
    print('    <string name="%s">%s</string>' % (r["res"], r["name"]))
print("=== cases")
for r in rows:
    print("            case %d:\n                return R.style.ThemeOverlay_Modern_Scheme_Gradient_%s;" % (r["id"], r["camel"]))
print("=== colours")
for r in rows:
    print(r["id"], r["name"], r["background"], r["brand"], r["accent"], r["card"])
