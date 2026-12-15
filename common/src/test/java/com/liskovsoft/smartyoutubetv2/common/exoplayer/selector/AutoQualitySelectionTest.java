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

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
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

    private static MediaTrack track(Format format) {
        MediaTrack track = MediaTrack.forRendererIndex(TrackSelectorManager.RENDERER_INDEX_VIDEO);
        track.format = format;
        return track;
    }

    private Pair<Definition, MediaTrack> select(TrackGroupArray groups) {
        return mManager.onSelectVideoTrack(groups, DefaultTrackSelector.Parameters.DEFAULT);
    }
}
