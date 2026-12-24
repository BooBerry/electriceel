package com.liskovsoft.smartyoutubetv2.tv.ui.modern.common;

import androidx.core.graphics.ColorUtils;

/**
 * How different two colors look, CIEDE2000 in CIELAB (Sharma, Wu and Dalal, "The CIEDE2000 Color-Difference Formula", 2005): under
 * 1 they can't be told apart, under about 2.3 barely. Unlike a distance in RGB, a step counts the same in every hue: two greens
 * 10° of hue apart look all but the same, two oranges as far apart don't.
 */
public final class DeltaE {
    private static final double POW_25_7 = Math.pow(25, 7);

    private DeltaE() {
    }

    /**
     * Of two colors (ARGB, the alpha ignored)
     */
    public static double between(int color1, int color2) {
        return cie2000(lab(color1), lab(color2));
    }

    /**
     * Its channels by hand, not ColorUtils.colorToLAB's android.graphics.Color: a plain unit test has no Android
     */
    private static double[] lab(int color) {
        double[] lab = new double[3];
        ColorUtils.RGBToLAB((color >> 16) & 0xFF, (color >> 8) & 0xFF, color & 0xFF, lab);
        return lab;
    }

    /**
     * Of two colors in CIELAB ({L, a, b})
     */
    public static double cie2000(double[] lab1, double[] lab2) {
        double l1 = lab1[0];
        double a1 = lab1[1];
        double b1 = lab1[2];
        double l2 = lab2[0];
        double a2 = lab2[1];
        double b2 = lab2[2];

        double cBar7 = Math.pow((Math.hypot(a1, b1) + Math.hypot(a2, b2)) / 2, 7);
        double g = 0.5 * (1 - Math.sqrt(cBar7 / (cBar7 + POW_25_7)));
        double a1p = a1 * (1 + g);
        double a2p = a2 * (1 + g);
        double c1p = Math.hypot(a1p, b1);
        double c2p = Math.hypot(a2p, b2);
        double h1p = hue(a1p, b1);
        double h2p = hue(a2p, b2);
        boolean achromatic = c1p * c2p == 0;

        double dLp = l2 - l1;
        double dCp = c2p - c1p;
        double dhp = 0;

        if (!achromatic) {
            dhp = h2p - h1p;

            if (dhp > 180) {
                dhp -= 360;
            } else if (dhp < -180) {
                dhp += 360;
            }
        }

        double dHp = 2 * Math.sqrt(c1p * c2p) * Math.sin(Math.toRadians(dhp / 2));

        double lBarP = (l1 + l2) / 2;
        double cBarP = (c1p + c2p) / 2;
        double hBarP;

        if (achromatic) {
            hBarP = h1p + h2p;
        } else if (Math.abs(h1p - h2p) <= 180) {
            hBarP = (h1p + h2p) / 2;
        } else if (h1p + h2p < 360) {
            hBarP = (h1p + h2p + 360) / 2;
        } else {
            hBarP = (h1p + h2p - 360) / 2;
        }

        double t = 1 - 0.17 * cos(hBarP - 30) + 0.24 * cos(2 * hBarP) + 0.32 * cos(3 * hBarP + 6) - 0.20 * cos(4 * hBarP - 63);
        double dTheta = 30 * Math.exp(-Math.pow((hBarP - 275) / 25, 2));
        double cBarP7 = Math.pow(cBarP, 7);
        double rc = 2 * Math.sqrt(cBarP7 / (cBarP7 + POW_25_7));
        double lBarP50 = (lBarP - 50) * (lBarP - 50);
        double sl = 1 + 0.015 * lBarP50 / Math.sqrt(20 + lBarP50);
        double sc = 1 + 0.045 * cBarP;
        double sh = 1 + 0.015 * cBarP * t;
        double rt = -Math.sin(Math.toRadians(2 * dTheta)) * rc;

        double l = dLp / sl;
        double c = dCp / sc;
        double h = dHp / sh;
        return Math.sqrt(l * l + c * c + h * h + rt * c * h);
    }

    /**
     * In degrees, 0 to 360
     */
    private static double hue(double a, double b) {
        if (a == 0 && b == 0) {
            return 0;
        }

        double degrees = Math.toDegrees(Math.atan2(b, a));
        return degrees < 0 ? degrees + 360 : degrees;
    }

    private static double cos(double degrees) {
        return Math.cos(Math.toRadians(degrees));
    }
}
