package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import android.content.Context;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

/**
 * B9RHP23Z #1 lowered a 4K25 to 1440p on a 5.5 Mbps line; the process ended, and HAHBEMM7 #1 started a 4K60 on the same line 22 min
 * later. The line's cap is kept across runs, while it holds, on the network it was measured on.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class LineCapsTest {
    private static final long HOUR_MS = 60 * 60 * 1_000;
    private final long[] mNow = {1_800_000_000_000L};

    @Before
    public void setUp() {
        LineCaps.sClock = () -> mNow[0];
        LineCaps.resetForTesting(getContext());
    }

    @After
    public void tearDown() {
        LineCaps.sClock = System::currentTimeMillis;
    }

    @Test
    public void aCapIsKeptWhileItHoldsOnItsNetwork() {
        assertNull(LineCaps.get(getContext(), "wifi"));

        LineCaps.remember(getContext(), "2560,1440,60,vp9", HOUR_MS, "wifi");
        mNow[0] += 22 * 60 * 1_000;

        LineCaps.Cap cap = LineCaps.get(getContext(), "wifi");
        assertNotNull(cap);
        assertEquals("2560,1440,60,vp9", cap.limit);
        assertEquals(HOUR_MS, cap.keepMs);
        assertEquals(38 * 60 * 1_000, cap.leftMs);
        // Another network (e.g. the box on Ethernet now) has its own speed
        assertNull(LineCaps.get(getContext(), "ethernet"));

        mNow[0] += 38 * 60 * 1_000;
        assertNull(LineCaps.get(getContext(), "wifi"));
    }

    @Test
    public void aForgottenCapIsGone() {
        LineCaps.remember(getContext(), "2560,1440,60,vp9", HOUR_MS, "wifi");
        LineCaps.forget(getContext());

        assertNull(LineCaps.get(getContext(), "wifi"));
    }

    /**
     * A clock set back since gives more than it was kept for: not trusted
     */
    @Test
    public void aClockSetBackIsntTrusted() {
        LineCaps.remember(getContext(), "2560,1440,60,vp9", HOUR_MS, "wifi");
        mNow[0] -= 5 * 60 * 1_000;

        assertNull(LineCaps.get(getContext(), "wifi"));
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }
}
