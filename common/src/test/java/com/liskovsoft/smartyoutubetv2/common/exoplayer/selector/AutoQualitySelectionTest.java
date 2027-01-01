package com.liskovsoft.smartyoutubetv2.common.exoplayer.selector;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.util.Pair;
import android.view.Display;

import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.source.TrackGroup;
import com.google.android.exoplayer2.source.TrackGroupArray;
import com.google.android.exoplayer2.trackselection.DefaultTrackSelector;
import com.google.android.exoplayer2.trackselection.TrackSelection.Definition;
import com.google.android.exoplayer2.util.MimeTypes;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.MediaTrack;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlaybackRules;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowBuild;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * The Auto preset always selects a video track when the stream has one: no selection disables the video renderer (see
 * RestoreTrackSelector#selectVideoTrack), sound over a black screen
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class AutoQualitySelectionTest {
    private TrackSelectorManager mManager;

    @Before
    public void setUp() {
        mManager = new TrackSelectorManager(RuntimeEnvironment.getApplication());
        mManager.selectTrack(FormatItem.VIDEO_AUTO_QUALITY.getTrack());
    }

    @Test
    public void tracksOfUnknownSize() {
        Format unsized = Format.createVideoSampleFormat("999", MimeTypes.VIDEO_H264, "avc1.4d401f", 2_000_000, Format.NO_VALUE,
                Format.NO_VALUE, Format.NO_VALUE, 30, null, null);

        Pair<Definition, MediaTrack> selection = select(new TrackGroupArray(new TrackGroup(unsized)));

        assertNotNull(selection);
        assertSame(unsized, selection.second.format);
    }

    /**
     * All the formats unlocked, only HDR, and no decoder plays it as HDR (a test's device has none): Auto's own filter leaves none, one
     * of them played rather than none
     */
    @Test
    public void allFilteredOut() {
        PlayerTweaksData tweaks = PlayerTweaksData.instance(RuntimeEnvironment.getApplication());
        boolean wasUnlocked = tweaks.isAllFormatsUnlocked();
        tweaks.setAllFormatsUnlocked(true);

        try {
            assertHdrOnlyIsPlayed();
        } finally {
            tweaks.setAllFormatsUnlocked(wasUnlocked);
        }
    }

    private void assertHdrOnlyIsPlayed() {
        Format hdr = Format.createVideoSampleFormat("337", MimeTypes.VIDEO_VP9, "vp09.02.51.10.01.09.16.09.00", 30_000_000,
                Format.NO_VALUE, 3840, 2160, 60, null, null);
        assertFalse(com.liskovsoft.smartyoutubetv2.common.utils.Utils.isFormatSupported(track(hdr)));

        Pair<Definition, MediaTrack> selection = select(new TrackGroupArray(new TrackGroup(hdr)));

        assertNotNull(selection);
        assertSame(hdr, selection.second.format);
    }

    /**
     * A Fire TV Cube (gazelle): its glitch (see TrackSelectorManager#hasPlaybackGlitch) is never picked, not even as the last resort
     */
    @Test
    public void aLoneGlitchTrackIsNeverPicked() {
        unlocked(() -> {
            gazelle();
            Pair<Definition, MediaTrack> selection = select(new TrackGroupArray(new TrackGroup(portraitAv1())));

            assertNull(selection);
        });
    }

    /**
     * A glitch track, one the device doesn't play and one it does: the one it plays
     */
    @Test
    public void ofGlitchUnsupportedAndUsable_theUsable() {
        unlocked(() -> {
            gazelle();
            Format usable = Format.createVideoSampleFormat("136", MimeTypes.VIDEO_H264, "avc1.4d401f", 2_000_000, Format.NO_VALUE, 1280,
                    720, 30, null, null);
            Pair<Definition, MediaTrack> selection = select(new TrackGroupArray(new TrackGroup(portraitAv1()), new TrackGroup(hdr()),
                    new TrackGroup(usable)));

            assertNotNull(selection);
            assertSame(usable, selection.second.format);
        });
    }

    /**
     * Default settings (the formats not unlocked), nothing the device plays: no selection, and it's told (see
     * ErrorFixerController#onNoPlayableVideo)
     */
    @Test
    public void nothingPlayable_told() {

        Pair<Definition, MediaTrack> selection = select(new TrackGroupArray(new TrackGroup(hdr())));

        assertNull(selection);
        assertTrue(mManager.hasNoPlayableVideo());
    }

    /**
     * A glitch track only: told as nothing playable
     */
    @Test
    public void aGlitchTrackOnly_told() {
        unlocked(() -> {
            gazelle();

            select(new TrackGroupArray(new TrackGroup(portraitAv1())));

            assertTrue(mManager.hasNoPlayableVideo());
        });
    }

    /**
     * Video turned off: no track asked for, nothing told
     */
    @Test
    public void videoOff_notTold() {
        mManager.selectTrack(FormatItem.NO_VIDEO.getTrack());

        select(new TrackGroupArray(new TrackGroup(hdr())));

        assertFalse(mManager.hasNoPlayableVideo());
    }

    /**
     * Something it plays: nothing told
     */
    @Test
    public void somethingPlayable_notTold() {
        Format usable = Format.createVideoSampleFormat("136", MimeTypes.VIDEO_H264, "avc1.4d401f", 2_000_000, Format.NO_VALUE, 1280,
                720, 30, null, null);

        assertNotNull(select(new TrackGroupArray(new TrackGroup(usable))));
        assertFalse(mManager.hasNoPlayableVideo());
    }

    /**
     * The codec chosen for HDR videos (see PlayerData#getAutoHdrCodecOrder), the others' as before
     */
    @Test
    public void hdrInTheCodecChosenForIt() {
        PlayerData data = PlayerData.instance(RuntimeEnvironment.getApplication());
        Format av1Hdr = Format.createVideoSampleFormat("701", MimeTypes.VIDEO_AV1, "av01.0.13M.10.0.110.09.16.09.0", 30_000_000,
                Format.NO_VALUE, 3840, 2160, 60, null, null);
        Format vp9Hdr = hdr();

        unlocked(() -> {
            setHdrDisplay(true);
            data.setAutoMaxSize(3840); // the test's display is smaller

            try {
                TrackGroupArray groups = new TrackGroupArray(new TrackGroup(av1Hdr), new TrackGroup(vp9Hdr));
                assertSame(av1Hdr, select(groups).second.format);

                data.setAutoHdrCodecOrder(AutoQuality.ORDER_VP9_AV1_AVC);
                mManager.invalidate(); // the next video
                mManager.selectTrack(FormatItem.VIDEO_AUTO_QUALITY.getTrack());
                assertSame(vp9Hdr, select(groups).second.format);
            } finally {
                data.setAutoHdrCodecOrder(AutoQuality.HDR_ORDER_SAME);
                data.setAutoMaxSize(AutoQuality.MAX_SIZE_DISPLAY);
                setHdrDisplay(false);
            }
        });
    }

    /**
     * Night mode's Prefer SDR (see PlaybackRules): by the settings, not over a format picked for the video
     */
    @Test
    public void sdrAtNight() {
        Format sdr = Format.createVideoSampleFormat("315", MimeTypes.VIDEO_VP9, "vp9", 20_000_000, Format.NO_VALUE, 3840, 2160, 60, null,
                null);
        TrackGroupArray both = new TrackGroupArray(new TrackGroup(hdr()), new TrackGroup(sdr));
        PlayerData data = PlayerData.instance(RuntimeEnvironment.getApplication());
        PlaybackRules rules = PlaybackRules.instance(RuntimeEnvironment.getApplication());
        MediaTrack preset = ExoFormatItem.fromVideoSpec("3840,2160,60,vp9.2", true).getTrack();
        preset.isSaved = true;

        unlocked(() -> {
            setHdrDisplay(true);
            data.setAutoMaxSize(3840);

            try {
                for (MediaTrack wanted : new MediaTrack[] {FormatItem.VIDEO_AUTO_QUALITY.getTrack(), preset}) {
                    assertTrue(TrackSelectorUtil.isHdrFormat(selectNew(wanted, both)));

                    rules.setNightEnabled(true);
                    rules.setNightStart(0);
                    rules.setNightEnd(0);
                    rules.setNightSdrEnabled(true);
                    rules.onNewVideo(false);
                    rules.setVideo("video", null, null);
                    assertSame(sdr, selectNew(wanted, both));

                    // Smaller or slower than the HDR one
                    for (Format lesser : new Format[] {sdr(3840, 2160, 30), sdr(1920, 1080, 60)}) {
                        assertSame(lesser, selectNew(wanted, new TrackGroupArray(new TrackGroup(hdr()), new TrackGroup(lesser))));
                        assertSame(lesser, selectNew(wanted, new TrackGroupArray(new TrackGroup(lesser), new TrackGroup(hdr()))));
                    }

                    assertNotNull("nothing else", selectNew(wanted, new TrackGroupArray(new TrackGroup(hdr()))));

                    rules.dropNightPicture();
                    assertTrue(TrackSelectorUtil.isHdrFormat(selectNew(wanted, both)));
                    rules.setNightEnabled(false);
                }
            } finally {
                rules.setNightEnabled(false);
                rules.setNightSdrEnabled(false);
                rules.onNewVideo(false);
                data.setAutoMaxSize(AutoQuality.MAX_SIZE_DISPLAY);
                setHdrDisplay(false);
            }
        });
    }

    private Format selectNew(MediaTrack wanted, TrackGroupArray groups) {
        mManager.invalidate();
        mManager.selectTrack(wanted);
        return select(groups).second.format;
    }

    /**
     * Not for a box that plays HDR in one codec or none (e.g. a Shield), nor on an SDR display
     */
    @Test
    public void anHdrCodecToChooseOnlyWithBothOnAnHdrDisplay() {
        try {
            assertHdrCodecChoice(true, true, true, true);
            assertHdrCodecChoice(false, false, true, true);
            assertHdrCodecChoice(false, true, false, true);
            assertHdrCodecChoice(false, false, false, true);
            assertHdrCodecChoice(false, true, true, false);
        } finally {
            ReflectionHelpers.setStaticField(TrackSelectorUtil.class, "sIsAV1HdrDecodable", null);
            ReflectionHelpers.setStaticField(TrackSelectorUtil.class, "sIsVP9HdrDecodable", null);
            setHdrDisplay(false);
        }
    }

    private static void assertHdrCodecChoice(boolean expected, boolean av1, boolean vp9, boolean isHdrDisplay) {
        ReflectionHelpers.setStaticField(TrackSelectorUtil.class, "sIsAV1HdrDecodable", av1);
        ReflectionHelpers.setStaticField(TrackSelectorUtil.class, "sIsVP9HdrDecodable", vp9);
        setHdrDisplay(isHdrDisplay);
        assertEquals(expected, AutoQuality.hasHdrCodecChoice(RuntimeEnvironment.getApplication()));
    }

    private static void setHdrDisplay(boolean isHdr) {
        Display display = ((DisplayManager) RuntimeEnvironment.getApplication().getSystemService(Context.DISPLAY_SERVICE))
                .getDisplay(Display.DEFAULT_DISPLAY);
        int[] types = isHdr ? new int[] {Display.HdrCapabilities.HDR_TYPE_HDR10} : new int[0];
        Shadows.shadowOf(display).setDisplayHdrCapabilities(Display.DEFAULT_DISPLAY, 1000f, 500f, 0.05f, types);
    }

    private static void gazelle() {
        ShadowBuild.setModel("AFTGAZL");
        ShadowBuild.setProduct("gazelle");
    }

    private static Format portraitAv1() {
        return Format.createVideoSampleFormat("399", MimeTypes.VIDEO_AV1, "av01.0.08M.08", 2_000_000, Format.NO_VALUE, 1080, 1920, 30,
                null, null);
    }

    private static Format sdr(int width, int height, int fps) {
        return Format.createVideoSampleFormat("315", MimeTypes.VIDEO_VP9, "vp9", 20_000_000, Format.NO_VALUE, width, height, fps, null, null);
    }

    private static Format hdr() {
        return Format.createVideoSampleFormat("337", MimeTypes.VIDEO_VP9, "vp09.02.51.10.01.09.16.09.00", 30_000_000, Format.NO_VALUE,
                3840, 2160, 60, null, null);
    }

    private static void unlocked(Runnable test) {
        PlayerTweaksData tweaks = PlayerTweaksData.instance(RuntimeEnvironment.getApplication());
        boolean wasUnlocked = tweaks.isAllFormatsUnlocked();
        tweaks.setAllFormatsUnlocked(true);

        try {
            test.run();
        } finally {
            tweaks.setAllFormatsUnlocked(wasUnlocked);
        }
    }

    private static MediaTrack track(Format format) {
        MediaTrack track = MediaTrack.forRendererIndex(TrackSelectorManager.RENDERER_INDEX_VIDEO);
        track.format = format;
        return track;
    }

    private Pair<Definition, MediaTrack> select(TrackGroupArray groups) {
        return mManager.onSelectVideoTrack(groups, DefaultTrackSelector.Parameters.DEFAULT);
    }
}
