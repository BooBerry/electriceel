package com.liskovsoft.smartyoutubetv2.common.exoplayer.selector;

import android.util.Pair;

import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.source.TrackGroup;
import com.google.android.exoplayer2.source.TrackGroupArray;
import com.google.android.exoplayer2.trackselection.DefaultTrackSelector;
import com.google.android.exoplayer2.trackselection.TrackSelection.Definition;
import com.google.android.exoplayer2.util.MimeTypes;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.MediaTrack;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowBuild;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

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
     * ErrorFixerController#applyNoPlayableVideo)
     */
    @Test
    public void nothingPlayable_told() {
        AtomicInteger told = new AtomicInteger();
        mManager.setOnNoPlayableVideo(groups -> told.incrementAndGet());

        Pair<Definition, MediaTrack> selection = select(new TrackGroupArray(new TrackGroup(hdr())));

        assertNull(selection);
        assertEquals(1, told.get());
    }

    /**
     * A glitch track only: told as nothing playable
     */
    @Test
    public void aGlitchTrackOnly_told() {
        unlocked(() -> {
            gazelle();
            AtomicInteger told = new AtomicInteger();
            mManager.setOnNoPlayableVideo(groups -> told.incrementAndGet());

            select(new TrackGroupArray(new TrackGroup(portraitAv1())));

            assertEquals(1, told.get());
        });
    }

    /**
     * Video turned off: no track asked for, nothing told
     */
    @Test
    public void videoOff_notTold() {
        AtomicInteger told = new AtomicInteger();
        mManager.setOnNoPlayableVideo(groups -> told.incrementAndGet());
        mManager.selectTrack(FormatItem.NO_VIDEO.getTrack());

        select(new TrackGroupArray(new TrackGroup(hdr())));

        assertEquals(0, told.get());
    }

    /**
     * Something it plays: nothing told
     */
    @Test
    public void somethingPlayable_notTold() {
        AtomicInteger told = new AtomicInteger();
        mManager.setOnNoPlayableVideo(groups -> told.incrementAndGet());
        Format usable = Format.createVideoSampleFormat("136", MimeTypes.VIDEO_H264, "avc1.4d401f", 2_000_000, Format.NO_VALUE, 1280,
                720, 30, null, null);

        assertNotNull(select(new TrackGroupArray(new TrackGroup(usable))));
        assertEquals(0, told.get());
    }

    private static void gazelle() {
        ShadowBuild.setModel("AFTGAZL");
        ShadowBuild.setProduct("gazelle");
    }

    private static Format portraitAv1() {
        return Format.createVideoSampleFormat("399", MimeTypes.VIDEO_AV1, "av01.0.08M.08", 2_000_000, Format.NO_VALUE, 1080, 1920, 30,
                null, null);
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
