package com.liskovsoft.smartyoutubetv2.tv.ui.modern.common;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class DeltaETest {
    /**
     * Pairs of the formula's test data (Sharma, Wu and Dalal 2005, table 1): {L1, a1, b1, L2, a2, b2, ΔE00}
     */
    private static final double[][] SHARMA = {
            {50, 2.6772, -79.7751, 50, 0, -82.7485, 2.0425},
            {50, 3.1571, -77.2803, 50, 0, -82.7485, 2.8615},
            {50, 2.8361, -74.0200, 50, 0, -82.7485, 3.4412},
            {50, 0, 0, 50, -1, 2, 2.3669},
            {50, 2.49, -0.001, 50, -2.49, 0.0009, 7.1792},
            {50, 2.5, 0, 73, 25, -18, 27.1492},
    };

    @Test
    public void matchesThePublishedTestData() {
        for (double[] pair : SHARMA) {
            double[] lab1 = {pair[0], pair[1], pair[2]};
            double[] lab2 = {pair[3], pair[4], pair[5]};
            assertEquals(pair[6], DeltaE.cie2000(lab1, lab2), 0.0001);
            assertEquals(pair[6], DeltaE.cie2000(lab2, lab1), 0.0001);
        }
    }

    @Test
    public void aColorIsItself() {
        assertEquals(0, DeltaE.between(0xFFFF0033, 0xFFFF0033), 0);
        assertEquals(0, DeltaE.between(0xFF808080, 0xFF808080), 0);
    }
}
