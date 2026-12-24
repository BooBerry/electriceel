package com.liskovsoft.smartyoutubetv2.tv.ui.modern.common;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class ColorGridTest {
    private static final int HUES = 12;
    private static final int SHADES = 4;

    /**
     * 12 hues, 30° apart, of 4 shades each, given in their loop: a hue's shades, darker to lighter, then the next hue's
     */
    private static int[] huesAndShades() {
        int[] colors = new int[HUES * SHADES];

        for (int hue = 0; hue < HUES; hue++) {
            for (int shade = 0; shade < SHADES; shade++) {
                colors[hue * SHADES + shade] = hsv(hue * 360f / HUES, 0.8f, 0.4f + 0.18f * shade);
            }
        }

        return colors;
    }

    /**
     * HSV to an opaque RGB color, by hand: a plain unit test has no android.graphics.Color
     */
    private static int hsv(float hue, float saturation, float value) {
        float chroma = value * saturation;
        float x = chroma * (1 - Math.abs((hue / 60f) % 2 - 1));
        float m = value - chroma;
        float[][] sectors = {{chroma, x, 0}, {x, chroma, 0}, {0, chroma, x}, {0, x, chroma}, {x, 0, chroma}, {chroma, 0, x}};
        float[] rgb = sectors[(int) (hue / 60f) % 6];
        return 0xFF000000 | Math.round((rgb[0] + m) * 255) << 16 | Math.round((rgb[1] + m) * 255) << 8 | Math.round((rgb[2] + m) * 255);
    }

    private static double[][] distance(int[] colors) {
        double[][] distance = new double[colors.length][colors.length];

        for (int i = 0; i < colors.length; i++) {
            for (int j = 0; j < colors.length; j++) {
                distance[i][j] = DeltaE.between(colors[i], colors[j]);
            }
        }

        return distance;
    }

    @Test
    public void eachColorOnceTheFirstFirst() {
        int[] colors = huesAndShades();

        for (int columns : new int[] {5, 12, 16}) {
            int[] cells = ColorGrid.layout(colors, columns);
            Set<Integer> placed = new HashSet<>();

            for (int index : cells) {
                assertTrue(columns + " columns: " + index, placed.add(index));
            }

            assertEquals(colors.length, placed.size());
            assertEquals(0, cells[0]);
        }
    }

    /**
     * A hue to a column, its shades down it: no layout has neighbors less different, the sort finds one as good
     */
    @Test
    public void huesAndShadesComeOutAsAGridOfThem() {
        int[] colors = huesAndShades();
        double[][] distance = distance(colors);
        int[][] neighbors = ColorGrid.neighbors(colors.length, HUES);
        int[] grid = new int[colors.length];

        for (int hue = 0; hue < HUES; hue++) {
            for (int shade = 0; shade < SHADES; shade++) {
                grid[shade * HUES + hue] = hue * SHADES + shade;
            }
        }

        double sorted = ColorGrid.difference(ColorGrid.layout(colors, HUES), distance, neighbors);
        assertTrue(sorted + " > " + ColorGrid.difference(grid, distance, neighbors),
                sorted <= ColorGrid.difference(grid, distance, neighbors) + 1e-6);
    }

    /**
     * Sorted: swapping the colors of any two cells (the first's aside) makes the neighbors no less different
     */
    @Test
    public void noSwapMakesNeighborsLessDifferent() {
        int[] colors = huesAndShades();
        double[][] distance = distance(colors);

        for (int columns : new int[] {5, 16}) {
            int[][] neighbors = ColorGrid.neighbors(colors.length, columns);
            int[] cells = ColorGrid.layout(colors, columns);
            double difference = ColorGrid.difference(cells, distance, neighbors);

            for (int a = 1; a < cells.length; a++) {
                for (int b = a + 1; b < cells.length; b++) {
                    int[] swapped = cells.clone();
                    swapped[a] = cells[b];
                    swapped[b] = cells[a];
                    assertTrue(columns + " columns: " + a + " and " + b,
                            ColorGrid.difference(swapped, distance, neighbors) >= difference - 1e-6);
                }
            }
        }
    }

    /**
     * A grey, unlike every color of the hues, is put beside the one pale color it looks like, not where it has the fewest
     * neighbors (the end of the last row, the corners)
     */
    @Test
    public void aGreyGoesBesideWhatItLooksLike() {
        int[] hues = huesAndShades();
        int[] colors = Arrays.copyOf(hues, hues.length + 2);
        int pale = 0xFFB0C0E0;
        int grey = 0xFFE4E4E4;
        colors[hues.length] = pale;
        colors[hues.length + 1] = grey;
        int columns = 16;
        int[] cells = ColorGrid.layout(colors, columns);
        int greyCell = -1;

        for (int cell = 0; cell < cells.length; cell++) {
            if (cells[cell] == hues.length + 1) {
                greyCell = cell;
            }
        }

        boolean besidePale = false;

        for (int neighbor : ColorGrid.neighbors(colors.length, columns)[greyCell]) {
            besidePale |= colors[cells[neighbor]] == pale;
        }

        assertTrue("grey in cell " + greyCell, besidePale);
    }

    @Test
    public void neighborsOfAGridWithAShortLastRow() {
        // 3 columns, 7 cells: 0 1 2 / 3 4 5 / 6
        int[][] neighbors = ColorGrid.neighbors(7, 3);
        assertEquals("[1, 3]", Arrays.toString(neighbors[0]));
        assertEquals("[1, 5]", Arrays.toString(neighbors[2]));
        assertEquals("[3, 5, 1]", Arrays.toString(neighbors[4]));
        assertEquals("[4, 2]", Arrays.toString(neighbors[5]));
        assertEquals("[3]", Arrays.toString(neighbors[6]));
    }
}
