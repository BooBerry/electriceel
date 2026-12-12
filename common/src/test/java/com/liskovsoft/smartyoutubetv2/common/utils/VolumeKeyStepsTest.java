package com.liskovsoft.smartyoutubetv2.common.utils;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Each volume key press (e.g. D-pad up/down mapped to the volume) changes the stream's volume, in the key's direction (see
 * Utils#toStreamVolume). Rounded to the stream's steps by the last volume set, the first press and each one after a change of
 * direction stayed on the same step. Rounded by the stream's volume alone, a press on a stream of 40 to 80 steps could go the other way.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class VolumeKeyStepsTest {
    private static final int[] STEP_COUNTS = {15, 25, 40, 60, 64, 70, 100};

    @Test
    public void eachPressMovesOneStepInItsDirection() {
        for (int max : STEP_COUNTS) {
            for (int volume = 0; volume <= max; volume++) {
                int up = Utils.toStreamVolume(max, volume, true);
                int down = Utils.toStreamVolume(max, volume, false);

                assertEquals("max " + max + ", up from " + volume, Math.min(volume + 1, max), up);
                assertEquals("max " + max + ", down from " + volume, Math.max(volume - 1, 0), down);
            }
        }
    }

    @Test
    public void noDeadOrWrongWayPressesWhateverTheOrder() {
        Random random = new Random(42);

        for (int max : STEP_COUNTS) {
            for (int start = 0; start <= max; start++) {
                for (int run = 0; run < 20; run++) {
                    int volume = start;

                    for (int press = 0; press < 12; press++) {
                        boolean isUp = random.nextBoolean();
                        int newVolume = Utils.toStreamVolume(max, volume, isUp);
                        boolean isAtEdge = isUp ? volume == max : volume == 0;
                        String where = "max " + max + ", " + (isUp ? "up" : "down") + " from " + volume;

                        if (isAtEdge) {
                            assertEquals(where, volume, newVolume);
                        } else {
                            assertTrue(where + " went to " + newVolume, isUp ? newVolume > volume : newVolume < volume);
                        }

                        volume = newVolume;
                    }
                }
            }
        }
    }

    /**
     * A stream of more than 100 steps moves 1% of its range, as the other volume settings do, not a single step
     */
    @Test
    public void aStreamOfMoreThan100StepsMovesOnePercent() {
        assertEquals(52, Utils.toStreamVolume(200, 50, true));
        assertEquals(48, Utils.toStreamVolume(200, 50, false));
        assertEquals(52, Utils.toStreamVolume(150, 50, true));
        assertEquals(48, Utils.toStreamVolume(150, 50, false));
        assertEquals(150, Utils.toStreamVolume(150, 149, true));
        assertEquals(0, Utils.toStreamVolume(150, 1, false));
    }
}
