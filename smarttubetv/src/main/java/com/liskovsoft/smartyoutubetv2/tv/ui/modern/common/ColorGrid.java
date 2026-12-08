package com.liskovsoft.smartyoutubetv2.tv.ui.modern.common;

import androidx.core.graphics.ColorUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Colors laid out in a grid, sorted across and down: each beside the ones it looks most like, left, right, above and below (by
 * DeltaE). A sort in one line can't close the loop of the hues: red at its start, pink, nearly red, at its end. In a grid the
 * hues run across, a column of the shades of each, darker to lighter, and the pinks come round beside the reds.
 *
 * The colors are given in their loop, in hue order from the red. A grey has no hue: it goes in the loop after the color it
 * looks most like (Dark Grey (monochrome)'s light grey after Moon's pale blue), not at the loop's end among the pinks. The loop
 * runs across from the red the way back round, through the pinks first: laid across, it has to break somewhere, and so it
 * breaks among the oranges, far from the red, not between the pinks and the red.
 *
 * The layout is the one of the least difference between neighbors found: from each start of the loop, cut into the columns,
 * each column by lightness either way up, colors swapped while that makes the difference smaller. Then each grey is put where
 * its neighbors are most like it on average, the other colors sorted again around it: by the sum, a grey, as unlike all of them
 * as Light's dark grey is (25 to 28 from each), goes where it has the fewest neighbors, whatever they are (the reds and pinks
 * by the first cell, the oranges by the end of a row). The first color given stays in the first cell. No chance in it: the
 * same layout for the same colors.
 */
public final class ColorGrid {
    /**
     * Below this CIELAB chroma a color is a grey, without a hue to place it in the loop by
     */
    private static final double GREY_CHROMA = 5;
    /**
     * Less than this smaller is no smaller: rounding can't turn a swap back and forth
     */
    private static final double EPSILON = 1e-9;

    private ColorGrid() {
    }

    /**
     * The colors, given in their loop (in hue order from the red), in a grid of the columns, row by row, the last row as far as
     * they go: the index of the color in each cell. The first color given stays in the first cell.
     */
    public static int[] layout(int[] colors, int columns) {
        int count = colors.length;

        if (count < 3) {
            int[] cells = new int[count];

            for (int i = 0; i < count; i++) {
                cells[i] = i;
            }

            return cells;
        }

        double[][] distance = new double[count][count];
        double[] lightness = new double[count];
        boolean[] grey = new boolean[count];

        for (int i = 0; i < count; i++) {
            double[] lab = lab(colors[i]);
            lightness[i] = lab[0];
            grey[i] = Math.hypot(lab[1], lab[2]) < GREY_CHROMA;

            for (int j = i + 1; j < count; j++) {
                distance[i][j] = distance[j][i] = DeltaE.between(colors[i], colors[j]);
            }
        }

        int[] loop = loop(grey, distance);
        int[][] neighbors = neighbors(count, columns);
        boolean[] fixed = new boolean[count];
        fixed[0] = true;
        int[] best = null;
        double bestDifference = Double.MAX_VALUE;

        for (int start = 0; start < count; start++) {
            for (boolean lightUp : new boolean[] {false, true}) {
                int[] layout = cut(loop, start, lightUp, columns, lightness);
                polish(layout, distance, neighbors, fixed);
                double difference = difference(layout, distance, neighbors);

                if (difference < bestDifference - EPSILON) {
                    best = layout;
                    bestDifference = difference;
                }
            }
        }

        for (int color = 1; color < count; color++) {
            if (grey[color]) {
                best = placeGrey(best, color, distance, neighbors, fixed);
            }
        }

        return best;
    }

    /**
     * The layout with a grey where its neighbors are most like it on average, of the same the one of the least difference, the
     * other colors sorted again around it; that cell then fixed
     */
    private static int[] placeGrey(int[] layout, int grey, double[][] distance, int[][] neighbors, boolean[] fixed) {
        int from = 0;

        while (layout[from] != grey) {
            from++;
        }

        int[] best = layout;
        int bestCell = from;
        double bestLikeness = Double.MAX_VALUE;
        double bestDifference = Double.MAX_VALUE;

        for (int cell = 0; cell < layout.length; cell++) {
            if (fixed[cell] || neighbors[cell].length == 0) {
                continue;
            }

            int[] placed = layout.clone();
            swap(placed, from, cell);
            fixed[cell] = true;
            polish(placed, distance, neighbors, fixed);
            fixed[cell] = false;
            double likeness = around(placed, cell, distance, neighbors) / neighbors[cell].length;
            double difference = difference(placed, distance, neighbors);

            if (likeness < bestLikeness - EPSILON
                    || (likeness < bestLikeness + EPSILON && difference < bestDifference - EPSILON)) {
                best = placed;
                bestCell = cell;
                bestLikeness = likeness;
                bestDifference = difference;
            }
        }

        fixed[bestCell] = true;
        return best;
    }

    /**
     * The colors in their loop: as given, each grey after the color it looks most like
     */
    private static int[] loop(boolean[] grey, double[][] distance) {
        List<Integer> loop = new ArrayList<>();

        for (int i = 0; i < grey.length; i++) {
            if (!grey[i]) {
                loop.add(i);
            }
        }

        for (int i = 0; i < grey.length; i++) {
            if (!grey[i]) {
                continue;
            }

            // Greys only: in the order given
            if (loop.isEmpty()) {
                loop.add(i);
                continue;
            }

            int after = 0;

            for (int place = 1; place < loop.size(); place++) {
                if (distance[i][loop.get(place)] < distance[i][loop.get(after)]) {
                    after = place;
                }
            }

            loop.add(after + 1, i);
        }

        int[] order = new int[loop.size()];

        for (int i = 0; i < order.length; i++) {
            order[i] = loop.get(i);
        }

        return order;
    }

    /**
     * The loop from a start, the way back round, cut into the columns, the first ones a cell taller when the last row isn't
     * full; each column by lightness, darker or lighter up. The first color is then swapped into the first cell.
     */
    private static int[] cut(int[] loop, int start, boolean lightUp, int columns, double[] lightness) {
        int count = lightness.length;
        int rows = (count + columns - 1) / columns;
        int tall = count % columns == 0 ? columns : count % columns;
        int[] cells = new int[count];
        int next = 0;

        for (int column = 0; column < columns && next < count; column++) {
            int height = column < tall ? rows : rows - 1;
            List<Integer> shades = new ArrayList<>();

            for (int row = 0; row < height; row++, next++) {
                shades.add(loop[(start - next + 2 * count) % count]);
            }

            Collections.sort(shades, (a, b) -> lightUp ? Double.compare(lightness[b], lightness[a])
                    : Double.compare(lightness[a], lightness[b]));

            for (int row = 0; row < height; row++) {
                cells[row * columns + column] = shades.get(row);
            }
        }

        for (int cell = 0; cell < count; cell++) {
            if (cells[cell] == 0) {
                swap(cells, 0, cell);
                break;
            }
        }

        return cells;
    }

    /**
     * The sum of the differences of each two neighbors
     */
    static double difference(int[] cells, double[][] distance, int[][] neighbors) {
        double sum = 0;

        for (int cell = 0; cell < cells.length; cell++) {
            for (int neighbor : neighbors[cell]) {
                if (neighbor > cell) {
                    sum += distance[cells[cell]][cells[neighbor]];
                }
            }
        }

        return sum;
    }

    /**
     * Of each cell of a grid of the columns filled row by row, the cells left, right, above and below it
     */
    static int[][] neighbors(int count, int columns) {
        int[][] neighbors = new int[count][];

        for (int cell = 0; cell < count; cell++) {
            int column = cell % columns;
            int[] around = new int[4];
            int size = 0;

            if (column > 0) {
                around[size++] = cell - 1;
            }

            if (column < columns - 1 && cell + 1 < count) {
                around[size++] = cell + 1;
            }

            if (cell >= columns) {
                around[size++] = cell - columns;
            }

            if (cell + columns < count) {
                around[size++] = cell + columns;
            }

            neighbors[cell] = Arrays.copyOf(around, size);
        }

        return neighbors;
    }

    /**
     * Every swap that makes the difference smaller, till none does; the fixed cells (the first, a grey placed) keep their color
     */
    private static void polish(int[] cells, double[][] distance, int[][] neighbors, boolean[] fixed) {
        boolean smaller;

        do {
            smaller = false;

            for (int a = 0; a < cells.length; a++) {
                if (fixed[a]) {
                    continue;
                }

                for (int b = a + 1; b < cells.length; b++) {
                    if (!fixed[b] && swapChange(cells, a, b, distance, neighbors) < -EPSILON) {
                        swap(cells, a, b);
                        smaller = true;
                    }
                }
            }
        } while (smaller);
    }

    /**
     * How much the difference changes with the colors of two cells swapped
     */
    private static double swapChange(int[] cells, int a, int b, double[][] distance, int[][] neighbors) {
        double before = around(cells, a, distance, neighbors) + around(cells, b, distance, neighbors);
        swap(cells, a, b);
        double after = around(cells, a, distance, neighbors) + around(cells, b, distance, neighbors);
        swap(cells, a, b);
        return after - before;
    }

    private static double around(int[] cells, int cell, double[][] distance, int[][] neighbors) {
        double sum = 0;

        for (int neighbor : neighbors[cell]) {
            sum += distance[cells[cell]][cells[neighbor]];
        }

        return sum;
    }

    private static void swap(int[] cells, int a, int b) {
        int swap = cells[a];
        cells[a] = cells[b];
        cells[b] = swap;
    }

    private static double[] lab(int color) {
        double[] lab = new double[3];
        ColorUtils.RGBToLAB((color >> 16) & 0xFF, (color >> 8) & 0xFF, color & 0xFF, lab);
        return lab;
    }
}
