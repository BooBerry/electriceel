package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * The boost's gain by the volume chosen
 */
public class VolumeBoosterTest {
    @Test
    public void startsAtNone_withoutAJump() {
        assertEquals(0, VolumeBooster.toGainMb(1f));

        for (int percent = 105; percent <= 300; percent += 5) {
            int step = VolumeBooster.toGainMb(percent / 100f) - VolumeBooster.toGainMb((percent - 5) / 100f);
            assertTrue(percent + "%: " + step, step > 0 && step < 100);
        }
    }

    @Test
    public void from200Percent_asBefore() {
        assertEquals(1556, VolumeBooster.toGainMb(2f));
        assertEquals(1750, VolumeBooster.toGainMb(2.5f));
        assertEquals(1908, VolumeBooster.toGainMb(3f));
    }
}
