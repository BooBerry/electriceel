package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * ZEWM787N, 671PQG5E: an open's first lookup took 0.7-2.75 s, and nothing told whether the name had been looked up before
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class HostRecencyTest {
    private final long[] mNow = {1_800_000_000_000L};

    @After
    public void tearDown() {
        HostRecency.resetForTesting();
    }

    @Test
    public void aNameIsNewThenSeen() {
        HostRecency.init(RuntimeEnvironment.getApplication());
        HostRecency.sClock = () -> mNow[0];

        assertEquals("host new", HostRecency.onLookup("rr3---sn-5go7yner.googlevideo.com"));

        mNow[0] += 2 * 60 * 60_000L;

        assertEquals("host seen 2 h ago", HostRecency.onLookup("rr3---sn-5go7yner.googlevideo.com"));
    }

    /**
     * Kept across runs: another run reads the names the one before looked up
     */
    @Test
    public void namesAreKeptAcrossRuns() throws Exception {
        HostRecency.init(RuntimeEnvironment.getApplication());
        HostRecency.sClock = () -> mNow[0];
        HostRecency.onLookup("rr1---sn-test.googlevideo.com");
        // Another run: nothing in memory
        java.lang.reflect.Field prefs = HostRecency.class.getDeclaredField("sPrefs");
        prefs.setAccessible(true);
        prefs.set(null, null);
        java.lang.reflect.Field seen = HostRecency.class.getDeclaredField("sSeen");
        seen.setAccessible(true);
        ((java.util.Map<?, ?>) seen.get(null)).clear();

        mNow[0] += 40 * 60_000L;

        assertEquals("host seen 40 min ago", HostRecency.onLookup("rr1---sn-test.googlevideo.com"));
    }

    @Test
    public void notKnownBeforeInit() {
        assertNull(HostRecency.onLookup("rr1---sn-test.googlevideo.com"));
    }

    @Test
    public void theOldestAreDroppedPastTheMost() {
        HostRecency.init(RuntimeEnvironment.getApplication());
        HostRecency.sClock = () -> mNow[0];

        for (int i = 0; i <= HostRecency.MAX_HOSTS; i++) {
            mNow[0] += 1_000;
            HostRecency.onLookup("rr" + i + "---sn-test.googlevideo.com");
        }

        assertEquals("host new", HostRecency.onLookup("rr0---sn-test.googlevideo.com"));
    }

    @Test
    public void agesAreReadable() {
        assertEquals("40 s", HostRecency.describeAgo(40_000));
        assertEquals("12 min", HostRecency.describeAgo(12 * 60_000));
        assertEquals("30 h", HostRecency.describeAgo(30 * 60 * 60_000L));
        assertEquals("3 d", HostRecency.describeAgo(3 * 24 * 60 * 60_000L));
    }
}
