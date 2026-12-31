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

import com.liskovsoft.mediaserviceinterfaces.data.MediaFormat;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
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
    private static final MediaFormat VP9_SDR = format("313", "video/webm; codecs=\"vp9\"", "2160p");
    private static final MediaFormat VP9_HDR = format("337", "video/webm; codecs=\"vp09.02.51.10.01.09.16.09.00\"", "2160p60 HDR");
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

    /**
     * All at once: a card asks for its own video, not told each of the 500
     */
    @Test
    public void aCardIsToldOnce() throws Exception {
        tell("hdr1", "hdr2", "hdr3");
        HdrBadges.reset();
        HdrBadges.sIsHdrDecodable = true;
        List<java.util.Set<String>> loaded = new ArrayList<>();
        HdrBadges.addListener(new HdrBadges.Listener() {
            @Override
            public void onHdrTold(String videoId) {
                throw new AssertionError(videoId);
            }

            @Override
            public void onHdrLoaded(java.util.Set<String> videoIds) {
                loaded.add(videoIds);
            }
        });

        load();

        assertEquals(1, loaded.size());
        assertEquals(3, loaded.get(0).size());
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
     * There and can't be read (a directory in its place): not replaced by one told meanwhile, read again at the next card
     */
    @Test
    public void anUnreadableFileIsKept() throws Exception {
        tell("old");
        java.io.File file = new java.io.File(com.liskovsoft.sharedutils.helpers.FileHelpers.getFilesDir(mContext), "hdr_badges");
        String data = com.liskovsoft.sharedutils.helpers.FileHelpers.getFileContents(file);
        assertTrue(file.delete() && file.mkdirs());
        restart();
        HdrBadges.onTold(mContext, "new", true);
        load();
        assertFalse(HdrBadges.isHdr("old"));

        assertTrue(file.delete());
        com.liskovsoft.sharedutils.helpers.FileHelpers.stringToFileAtomic(data, file);
        load();
        assertTrue(HdrBadges.isHdr("old"));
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

    /**
     * 500 HDR videos, then 1,000 SDR ones, then one HDR: the 500 last HDR ones are saved. The SDR ones pushed the HDR ones out of the
     * videos kept before they were saved: one was left.
     */
    @Test
    public void sdrVideosDontPushOutTheSavedHdrOnes() throws Exception {
        load();

        for (int i = 0; i < HdrBadges.MAX_SAVED; i++) {
            HdrBadges.onTold(mContext, "hdr" + i, true);
        }

        for (int i = 0; i < 1_000; i++) {
            HdrBadges.onTold(mContext, "sdr" + i, false);
        }

        HdrBadges.onTold(mContext, "last", true);
        HdrBadges.awaitDisk();

        restart();

        assertTrue(HdrBadges.isHdr("last"));
        assertFalse(HdrBadges.isHdr("hdr0"));

        for (int i = 1; i < HdrBadges.MAX_SAVED; i++) {
            assertTrue("hdr" + i, HdrBadges.isHdr("hdr" + i));
        }
    }

    /**
     * A focused card's prefetch came back without its formats: not known, not "not HDR". Its playback's formats then tell it HDR.
     */
    @Test
    public void aShortPrefetchThenThePlaybacksFormatsShowTheChip() throws Exception {
        load();

        HdrBadges.onFormats(mContext, "video", formatInfo(Collections.emptyList()));
        HdrBadges.onFormats(mContext, "video", formatInfo(Collections.singletonList(VP9_HDR)));

        assertTrue(HdrBadges.isHdr("video"));
    }

    /**
     * Told not HDR by the formats it had then, HDR by later ones: the chip shows. Told HDR, formats that say less don't take it away.
     */
    @Test
    public void notHdrIsToldAgainHdrStays() throws Exception {
        load();

        HdrBadges.onFormats(mContext, "video", formatInfo(Collections.singletonList(VP9_SDR)));
        assertFalse(HdrBadges.isHdr("video"));

        HdrBadges.onFormats(mContext, "video", formatInfo(Arrays.asList(VP9_SDR, VP9_HDR)));
        assertTrue(HdrBadges.isHdr("video"));

        HdrBadges.onFormats(mContext, "video", formatInfo(Collections.singletonList(VP9_SDR)));
        assertTrue(HdrBadges.isHdr("video"));
    }

    private static MediaItemFormatInfo formatInfo(List<MediaFormat> formats) {
        return (MediaItemFormatInfo) Proxy.newProxyInstance(MediaItemFormatInfo.class.getClassLoader(),
                new Class<?>[]{MediaItemFormatInfo.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getAdaptiveFormats":
                            return formats;
                        case "isUnplayable":
                            return false;
                        default:
                            return defaultValue(method.getReturnType());
                    }
                });
    }

    private static MediaFormat format(String itag, String mimeType, String qualityLabel) {
        return (MediaFormat) Proxy.newProxyInstance(MediaFormat.class.getClassLoader(), new Class<?>[]{MediaFormat.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getITag":
                            return itag;
                        case "getMimeType":
                            return mimeType;
                        case "getQualityLabel":
                            return qualityLabel;
                        default:
                            return defaultValue(method.getReturnType());
                    }
                });
    }

    private static Object defaultValue(Class<?> type) {
        if (type == boolean.class) {
            return false;
        }

        if (type == int.class || type == long.class || type == float.class || type == double.class) {
            return type == int.class ? (Object) 0 : type == long.class ? (Object) 0L : type == float.class ? (Object) 0f : (Object) 0d;
        }

        return null;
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
