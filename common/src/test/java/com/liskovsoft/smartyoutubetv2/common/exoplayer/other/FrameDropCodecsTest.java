package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import android.content.Context;
import android.content.SharedPreferences;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 27XPFNZC and Y36K953Z, runs apart: AV1 and AVC 1080p50 dropped frames on that Sansui at 1.5x, each run paying two videos of drops to
 * learn it again. Kept across runs, by codec, size and the rate it's decoded at (the video's times the speed: none dropped at 1x).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class FrameDropCodecsTest {
    private static final String AV1_1080P50 = FrameDropCodecs.kindOf("av1", 1080, 50, 1);
    private final long[] mNow = {1_800_000_000_000L};

    @Before
    public void setUp() {
        FrameDropCodecs.sClock = () -> mNow[0];
        FrameDropCodecs.resetForTesting();
    }

    @After
    public void tearDown() {
        FrameDropCodecs.sClock = System::currentTimeMillis;
    }

    @Test
    public void aKindIsItsCodecSizeAndFrameRate() {
        assertEquals("av1 1080p50", AV1_1080P50);
        assertEquals("avc 1080p30", FrameDropCodecs.kindOf("avc", 1080, 29.97f, 1));
    }

    /**
     * 0HCC641V: a 1080p50 video at 1.5x is 75 frames a second to decode, its drops aren't the 1x video's (27XPFNZC: none at 1x)
     */
    @Test
    public void aKindIsTheRateItsDecodedAt() {
        assertEquals("av1 1080p75", FrameDropCodecs.kindOf("av1", 1080, 50, 1.5f));
        assertEquals("vp9 1080p63", FrameDropCodecs.kindOf("vp9", 1080, 50, 1.25f));
        // Not known: the normal speed
        assertEquals("av1 1080p50", FrameDropCodecs.kindOf("av1", 1080, 50, 0));
    }

    @Test
    public void theVideosOfAKindAreCounted() {
        assertEquals(0, FrameDropCodecs.count(getContext(), AV1_1080P50));
        FrameDropCodecs.add(getContext(), AV1_1080P50, "1YKvmLD3QW4");
        FrameDropCodecs.add(getContext(), AV1_1080P50, "g1T4NT2f_dA");

        assertEquals(2, FrameDropCodecs.count(getContext(), AV1_1080P50));
        assertEquals(0, FrameDropCodecs.count(null, AV1_1080P50));
    }

    /**
     * What the apps before kept by the video's own frame rate wasn't known to be of 1x: it's cleared, not read
     */
    @Test
    public void theKindsKeptByTheVideosFrameRateAreCleared() {
        SharedPreferences old = getContext().getSharedPreferences("frame_drop_codecs", Context.MODE_PRIVATE);
        old.edit().putString(AV1_1080P50, "1YKvmLD3QW4:" + mNow[0] + ",g1T4NT2f_dA:" + mNow[0]).commit();

        assertFalse(FrameDropCodecs.hasDropped(getContext(), AV1_1080P50));
        assertTrue(old.getAll().isEmpty());
    }

    /**
     * What the apps before kept counted the drops of a device that held too: a start's burst at a 0.5-1.1 s main-thread hold put VP9
     * and AVC 720p60 here (A82ZMX0Z #9-#12, #15). It's cleared once, not read; what's kept since is read in the next run.
     */
    @Test
    public void theKindsKeptWithTheDropsOfADeviceThatHeldAreClearedOnce() {
        SharedPreferences old = getContext().getSharedPreferences("frame_drop_rates", Context.MODE_PRIVATE);
        old.edit().putString(AV1_1080P50, "1YKvmLD3QW4:" + mNow[0] + ",g1T4NT2f_dA:" + mNow[0]).commit();

        assertFalse(FrameDropCodecs.hasDropped(getContext(), AV1_1080P50));
        assertTrue(old.getAll().isEmpty());

        FrameDropCodecs.add(getContext(), AV1_1080P50, "1YKvmLD3QW4");
        // Another run of the app
        FrameDropCodecs.resetForTesting();

        assertTrue(FrameDropCodecs.hasDropped(getContext(), AV1_1080P50));
    }

    @Test
    public void eachVideoCountsOnce() {
        assertEquals(1, FrameDropCodecs.add(getContext(), AV1_1080P50, "1YKvmLD3QW4"));
        assertEquals(1, FrameDropCodecs.add(getContext(), AV1_1080P50, "1YKvmLD3QW4"));
        assertEquals(2, FrameDropCodecs.add(getContext(), AV1_1080P50, "g1T4NT2f_dA"));
        assertTrue(FrameDropCodecs.hasDropped(getContext(), AV1_1080P50));
        assertFalse(FrameDropCodecs.hasDropped(getContext(), FrameDropCodecs.kindOf("vp9", 1080, 50, 1)));
    }

    /**
     * FBHSKBXY #1: VP9 720p dropped at 2.05x, then at 2.15x its kind had no history. A decoder that drops at a rate drops at higher ones,
     * not at lower ones (27XPFNZC: none at 1x).
     */
    @Test
    public void dropsAtARateCountAtHigherRates() {
        FrameDropCodecs.add(getContext(), FrameDropCodecs.kindOf("vp9", 720, 30, 2.05f), "NBePim5sHNQ");

        assertEquals(1, FrameDropCodecs.count(getContext(), FrameDropCodecs.kindOf("vp9", 720, 30, 2.15f)));
        assertEquals(0, FrameDropCodecs.count(getContext(), FrameDropCodecs.kindOf("vp9", 720, 30, 1)));
        assertEquals(0, FrameDropCodecs.count(getContext(), FrameDropCodecs.kindOf("avc", 720, 30, 2.15f)));
        // A bigger size of the codec at a rate no lower drops too (see dropsAtARateCountAtBiggerSizesOfTheCodec)
        assertEquals(1, FrameDropCodecs.count(getContext(), FrameDropCodecs.kindOf("vp9", 1080, 30, 2.15f)));
        assertEquals(0, FrameDropCodecs.count(getContext(), FrameDropCodecs.kindOf("vp9", 480, 30, 2.15f)));
        // The same video at both counts once
        assertEquals(1, FrameDropCodecs.add(getContext(), FrameDropCodecs.kindOf("vp9", 720, 30, 2.15f), "NBePim5sHNQ"));
        assertEquals(2, FrameDropCodecs.add(getContext(), FrameDropCodecs.kindOf("vp9", 720, 30, 2.15f), "djYK6lMheNs"));
    }

    /**
     * QERERR7C: AV1 720p dropped at 2x ("av1 720p120"), and the next run went straight to AV1 1440p at 2x ("av1 1440p120", no history).
     * A bigger size of the codec doesn't keep up at a rate a smaller one dropped at; a smaller size may, and another codec is its own.
     */
    @Test
    public void dropsAtARateCountAtBiggerSizesOfTheCodec() {
        FrameDropCodecs.add(getContext(), FrameDropCodecs.kindOf("av1", 720, 60, 2), "A0pu-h9qjDc");

        assertEquals(1, FrameDropCodecs.count(getContext(), FrameDropCodecs.kindOf("av1", 1440, 60, 2)));
        assertEquals(1, FrameDropCodecs.count(getContext(), FrameDropCodecs.kindOf("av1", 2160, 60, 2.5f)));
        assertEquals(0, FrameDropCodecs.count(getContext(), FrameDropCodecs.kindOf("av1", 480, 60, 2)));
        assertEquals(0, FrameDropCodecs.count(getContext(), FrameDropCodecs.kindOf("av1", 1440, 60, 1)));
        assertEquals(0, FrameDropCodecs.count(getContext(), FrameDropCodecs.kindOf("vp9", 1440, 60, 2)));
        assertTrue(FrameDropCodecs.hasVideo(getContext(), FrameDropCodecs.kindOf("av1", 1440, 60, 2), "A0pu-h9qjDc"));
        assertFalse(FrameDropCodecs.hasVideo(getContext(), FrameDropCodecs.kindOf("av1", 1440, 60, 2), "TIJtak4XU94"));
    }

    /**
     * The latest few of a kind are kept
     */
    @Test
    public void aKindKeepsItsLatestVideos() {
        for (int i = 0; i < FrameDropCodecs.MAX_VIDEOS + 3; i++) {
            mNow[0] += 1_000;
            FrameDropCodecs.add(getContext(), AV1_1080P50, "video" + i);
        }

        assertEquals(FrameDropCodecs.MAX_VIDEOS, FrameDropCodecs.add(getContext(), AV1_1080P50, "video" + (FrameDropCodecs.MAX_VIDEOS + 2)));
    }

    /**
     * Long ago, it's tried again (e.g. a firmware update mended the decoder)
     */
    @Test
    public void dropsLongAgoAreForgotten() {
        FrameDropCodecs.add(getContext(), AV1_1080P50, "1YKvmLD3QW4");
        mNow[0] += FrameDropCodecs.KEEP_MS + 1;

        assertFalse(FrameDropCodecs.hasDropped(getContext(), AV1_1080P50));
        assertEquals(1, FrameDropCodecs.add(getContext(), AV1_1080P50, "g1T4NT2f_dA"));
    }

    /**
     * Past MAX_KINDS, the kind whose latest drops are the oldest goes
     */
    @Test
    public void theStalestKindGoesPastTheLimit() {
        for (int i = 0; i < FrameDropCodecs.MAX_KINDS; i++) {
            mNow[0] += 1_000;
            FrameDropCodecs.add(getContext(), FrameDropCodecs.kindOf("av1", 1080 + i, 50, 1), "video");
        }

        mNow[0] += 1_000;
        FrameDropCodecs.add(getContext(), AV1_1080P50 + " new", "video");

        assertFalse(FrameDropCodecs.hasDropped(getContext(), FrameDropCodecs.kindOf("av1", 1080, 50, 1)));
        assertTrue(FrameDropCodecs.hasDropped(getContext(), FrameDropCodecs.kindOf("av1", 1081, 50, 1)));
        assertTrue(FrameDropCodecs.hasDropped(getContext(), AV1_1080P50 + " new"));
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }
}
