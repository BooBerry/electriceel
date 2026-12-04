"""Generates Electric Eel's gradient color schemes from the extracted theme data.

Usage: python3 -I gen_gradients.py <discord_themes.json> <electriceel repo>
Writes:
  common/.../prefs/GradientThemes.java
  smarttubetv/src/main/res/values/modern_schemes_gradient.xml
and prints the strings and the ModernColorScheme switch cases.
"""
import colorsys
import json
import sys

THEMES, REPO = sys.argv[1], sys.argv[2]
FIRST_ID = 20
FIRST_LIGHT_ID = 36
NAMES = {"UNDER_THE_SEA": "Under the Sea"}
MODERN_BG = "#131313"
MODERN_BG_LIGHT = "#FFFFFF"
CARD_BG = "#121212"
CARD_BG_LIGHT = "#EDEDED"
# Ours, after Discord's: a picture instead of the gradient (drawable in common, see gen_moon.py). Its gradient (cool greys) is
# what the scheme falls back to; the colors are picked by hand, a grey has no hue to tint from.
EXTRA = [dict(id=35, key="MOON", name="Moon", camel="Moon", res="color_scheme_moon", light=False, image="scheme_moon_surface", angle=135.0,
              stops=[["#8C909C", 0], ["#2E3038", 100]], overlay=1.0,
              background="#101216", brand="#3B3F48", accent="#AFC0E0", card="#0F1115")]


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
    key = t["id"]
    name = NAMES.get(key, t["name"])
    camel = "".join(w.capitalize() for w in key.split("_"))
    res = "color_scheme_" + key.lower()
    rows.append(dict(id=FIRST_ID + i, key=key, name=name, camel=camel, res=res, light=False, angle=t["angle"],
                     stops=t["stops"], overlay=t.get("overlay", 1.0), **derive(t["stops"], False)))
rows += EXTRA
for i, t in enumerate(light_themes):
    key = "MEMORY_LANE" if t["id"] == "EASTER_EGG" else t["id"]
    name = NAMES.get(key, t["name"])
    camel = "".join(w.capitalize() for w in key.split("_"))
    res = "color_scheme_" + key.lower()
    rows.append(dict(id=FIRST_LIGHT_ID + i, key=key, name=name, camel=camel, res=res, light=True, angle=t["angle"],
                     stops=t["stops"], overlay=t.get("overlay", 1.0), **derive(t["stops"], True)))

# GradientThemes.java
java = []
java.append("""package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.graphics.Color;

import com.liskovsoft.smartyoutubetv2.common.R;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The gradient color schemes (User interface > Color scheme): a linear gradient behind the screens of the modern and hybrid
 * skins, with the panels, rail, accent and cards tinted from it (see modern_schemes_gradient.xml). The classic skin shows them
 * as Dark Grey.<br/>
 * The colors, stops and angles are the dark and light themes of Discord's client themes (plus Vice City and Memory Lane). Ours
 * follow: Moon, a picture of a lunar surface instead of a gradient (see GradientTheme#imageResId).
 * Generated, see gen_gradients.py.
 */
public final class GradientThemes {
    public static final class GradientTheme {
        public final int id;
        public final int nameResId;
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
         * Discord's overlay opacity multiplier, 1 for most (Vice City: 0.8). Its client themes ignore it (their layers take the
         * opacity mix instead), and so do we (see ModernColorScheme.Layer): kept for the themes that would use it.
         */
        public final float overlayOpacity;
        /**
         * A picture drawn instead of the gradient (e.g. Moon's surface), covering the window as the gradient spans it, the
         * layers' black over it all the same. 0: the gradient.
         */
        public final int imageResId;

        public GradientTheme(int id, int nameResId, float angle, int[] colors, float[] positions) {
            this(id, nameResId, false, angle, colors, positions, 1, 0);
        }

        public GradientTheme(int id, int nameResId, boolean light, float angle, int[] colors, float[] positions, float overlayOpacity, int imageResId) {
            this.id = id;
            this.nameResId = nameResId;
            this.light = light;
            this.angle = angle;
            this.colors = colors;
            this.positions = positions;
            this.overlayOpacity = overlayOpacity;
            this.imageResId = imageResId;
        }
    }

    private static final List<GradientTheme> sThemes = new ArrayList<>();

    static {""")
for r in rows:
    colors = ", ".join('Color.parseColor("%s")' % c.upper() for c, _ in r["stops"])
    positions = ", ".join("%sf" % round(p / 100, 4) for _, p in r["stops"])
    image = "R.drawable." + r["image"] if "image" in r else "0"
    java.append('        // %s\n        add(%d, R.string.%s, %s, %sf,\n                new int[] {%s},\n                new float[] {%s}, %sf, %s);'
                % (r["name"], r["id"], r["res"], "true" if r["light"] else "false", r["angle"], colors, positions, r["overlay"], image))
java.append("""    }

    private GradientThemes() {
    }

    private static void add(int id, int nameResId, boolean light, float angle, int[] colors, float[] positions, float overlayOpacity, int imageResId) {
        sThemes.add(new GradientTheme(id, nameResId, light, angle, colors, positions, overlayOpacity, imageResId));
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
xml.append("</resources>\n")
open(REPO + "/smarttubetv/src/main/res/values/modern_schemes_gradient.xml", "w").write("\n".join(xml))

print("=== strings")
for r in rows:
    print('    <string name="%s">%s</string>' % (r["res"], r["name"]))
print("=== cases")
for r in rows:
    print("            case %d:\n                return R.style.ThemeOverlay_Modern_Scheme_Gradient_%s;" % (r["id"], r["camel"]))
print("=== colours")
for r in rows:
    print(r["id"], r["name"], r["background"], r["brand"], r["accent"], r["card"])
