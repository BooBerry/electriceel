package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;

/**
 * 5YFMM1P1: two starts on VISIONOS as "the run's client", the settings saying TV, and nothing told what had switched it
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class RunClientTest {
    private final long[] mNow = {1_000_000};

    @After
    public void tearDown() {
        RunClient.reset();
    }

    @Test
    public void theRunsClientSaysHowAndWhenItLastChanged() {
        RunClient.sClock = () -> mNow[0];
        assertEquals("", RunClient.describe());

        RunClient.onChanged("VISIONOS", "switch_next_client_now");
        mNow[0] += 45_000;
        assertEquals(" (switch_next_client_now to VISIONOS 45 s ago)", RunClient.describe());

        mNow[0] += 12 * 60_000;
        assertEquals(" (switch_next_client_now to VISIONOS 12 min ago)", RunClient.describe());

        RunClient.onChanged("TV", "reset_client");
        mNow[0] += 2 * 3_600_000;
        assertEquals(" (reset_client to TV 2.0 h ago)", RunClient.describe());
    }
}
