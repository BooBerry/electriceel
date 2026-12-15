package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The last HDR videos told are kept on the disk: their cards show the chip again after a restart, before they're focused
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class HdrBadgesCacheTest {
    private final Context mContext = RuntimeEnvironment.getApplication();

    @Before
    public void setUp() {
        HdrBadges.reset();
        HdrBadges.sIsHdrDecodable = true;
    }

    @After
    public void tearDown() {
        HdrBadges.reset();
    }

    @Test
    public void keptOverARestart() throws Exception {
        tell("hdr1", "hdr2");
        HdrBadges.onTold(mContext, "sdr", false);
        // A focused card's prefetch: no context of its own
        HdrBadges.onTold(null, "prefetched", true);
        HdrBadges.awaitDisk();

        restart();

        assertTrue(HdrBadges.isHdr("prefetched"));

        assertTrue(HdrBadges.isHdr("hdr1"));
        assertTrue(HdrBadges.isHdr("hdr2"));
        assertFalse(HdrBadges.isHdr("sdr"));
    }

    /**
     * The cards on screen before the file was read are told
     */
    @Test
    public void theCardsAreTold() throws Exception {
        tell("hdr1");
        HdrBadges.reset();
        HdrBadges.sIsHdrDecodable = true;
        List<String> told = new ArrayList<>();
        HdrBadges.addListener(told::add);

        load();

        assertEquals(1, told.size());
        assertEquals("hdr1", told.get(0));
    }

    @Test
    public void theLast500() throws Exception {
        String[] videoIds = new String[HdrBadges.MAX_SAVED + 1];

        for (int i = 0; i < videoIds.length; i++) {
            videoIds[i] = "hdr" + i;
        }

        tell(videoIds);

        restart();

        assertFalse(HdrBadges.isHdr("hdr0"));
        assertTrue(HdrBadges.isHdr("hdr1"));
        assertTrue(HdrBadges.isHdr("hdr" + HdrBadges.MAX_SAVED));
    }

    /**
     * Told before the file was read: the file's kept with it, not replaced
     */
    @Test
    public void toldBeforeTheReadKeepsTheFile() throws Exception {
        tell("old");
        HdrBadges.reset();
        HdrBadges.sIsHdrDecodable = true;

        // Told before the read is done: the read's posted, not run yet
        HdrBadges.onTold(mContext, "new", true);
        load();

        restart();

        assertTrue(HdrBadges.isHdr("old"));
        assertTrue(HdrBadges.isHdr("new"));
    }

    /**
     * None where no decoder plays HDR (e.g. a Shield)
     */
    @Test
    public void noneWhereHdrIsNotDecoded() throws Exception {
        tell("hdr1");
        HdrBadges.reset();
        HdrBadges.sIsHdrDecodable = false;

        load();

        assertFalse(HdrBadges.isHdr("hdr1"));
    }

    private void tell(String... videoIds) throws Exception {
        load();

        for (String videoId : videoIds) {
            HdrBadges.onTold(mContext, videoId, true);
        }

        HdrBadges.awaitDisk();
    }

    private void restart() throws Exception {
        HdrBadges.reset();
        HdrBadges.sIsHdrDecodable = true;
        load();
    }

    private void load() throws Exception {
        HdrBadges.isHdrShown(mContext, "any");
        HdrBadges.awaitDisk();
        ShadowLooper.idleMainLooper();
        HdrBadges.awaitDisk();
    }
}
