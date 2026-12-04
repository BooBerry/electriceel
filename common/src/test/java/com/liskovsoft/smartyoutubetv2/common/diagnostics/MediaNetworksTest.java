package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import com.google.android.exoplayer2.source.sabr.GoogleVideoHosts;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.lang.reflect.Field;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 7FK3424J, 3MQRCX39, FE3H8Z7Z: init chunks hung 4 s on a video's first server, some in a new process, and eleven requests were
 * redirected from it, and nothing told whether it was the same network each time
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class MediaNetworksTest {
    private static final String HOST = "rr1---sn-4gxb5u-qo3l.googlevideo.com";
    private static final String URL = "https://" + HOST + "/videoplayback?mn=sn-4gxb5u-qo3l%2Csn-3c27sn7y&fvip=8";
    private final long[] mNow = {1_800_000_000_000L};

    @Before
    public void setUp() {
        GoogleVideoHosts.clearFailedNetworks();
        MediaNetworks.init(RuntimeEnvironment.getApplication());
        MediaNetworks.sClock = () -> mNow[0];
    }

    @After
    public void tearDown() {
        MediaNetworks.resetForTesting();
        GoogleVideoHosts.clearFailedNetworks();
    }

    @Test
    public void aNetworkThatFailedOrRedirectedSaysWhen() {
        assertNull(MediaNetworks.describe(HOST));

        GoogleVideoHosts.markNetworkFailed(URL);
        mNow[0] += 6 * 60_000L;
        MediaNetworks.onRedirected(URL);
        mNow[0] += 40_000L;

        assertEquals("network failed 6 min ago, redirected 40 s ago", MediaNetworks.describe(HOST));
        // Another server of the same network
        assertEquals("network failed 6 min ago, redirected 40 s ago", MediaNetworks.describe("r8---sn-4gxb5u-qo3l.googlevideo.com"));
        assertNull(MediaNetworks.describe("r8---sn-3c27sn7y.googlevideo.com"));
        assertNull(MediaNetworks.describe("www.youtube.com"));
    }

    /**
     * A new process: the network that failed 6 min before is skipped, and still told
     */
    @Test
    public void failuresAreKeptAcrossRuns() throws Exception {
        GoogleVideoHosts.markNetworkFailed(URL);
        anotherRun();
        mNow[0] += 6 * 60_000L;

        assertTrue(GoogleVideoHosts.isNetworkFailed(URL));
        assertEquals("network failed 6 min ago", MediaNetworks.describe(HOST));
    }

    /**
     * Past the 30 min it's skipped, it's asked again, and still told
     */
    @Test
    public void anOldFailureIsntSkippedByANewRun() throws Exception {
        GoogleVideoHosts.markNetworkFailed(URL);
        anotherRun();
        mNow[0] += 31 * 60_000L;

        assertFalse(GoogleVideoHosts.isNetworkFailed(URL));
        assertEquals("network failed 31 min ago", MediaNetworks.describe(HOST));
    }

    @Test
    public void theOldestAreDroppedPastTheMost() {
        for (int i = 0; i <= MediaNetworks.MAX_NETWORKS; i++) {
            mNow[0] += 1_000;
            MediaNetworks.onFailed("sn-test" + i);
        }

        assertNull(MediaNetworks.describe("rr1---sn-test0.googlevideo.com"));
        assertEquals("network failed 31 s ago", MediaNetworks.describe("rr1---sn-test1.googlevideo.com"));
    }

    @Test
    public void notKnownBeforeInit() {
        MediaNetworks.resetForTesting();

        assertNull(MediaNetworks.describe(HOST));
    }

    /**
     * Nothing in memory, the store given to GoogleVideoHosts again
     */
    private void anotherRun() throws Exception {
        Field prefs = MediaNetworks.class.getDeclaredField("sPrefs");
        prefs.setAccessible(true);
        prefs.set(null, null);

        for (String name : new String[]{"sFailed", "sRedirected"}) {
            Field field = MediaNetworks.class.getDeclaredField(name);
            field.setAccessible(true);
            ((Map<?, ?>) field.get(null)).clear();
        }

        GoogleVideoHosts.clearFailedNetworks();
        MediaNetworks.init(RuntimeEnvironment.getApplication());
    }
}
