package com.liskovsoft.smartyoutubetv2.common.exoplayer.errors;

import android.net.Uri;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.source.MediaSourceEventListener.MediaLoadData;
import com.google.android.exoplayer2.upstream.DataSpec;
import com.google.android.exoplayer2.upstream.HttpDataSource.InvalidResponseCodeException;
import com.google.android.exoplayer2.util.MimeTypes;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.FormatAttempts;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlayerFailure;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlayerFailureLog;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TrackSelectorManager;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.MediaTrack;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNull;

/**
 * K067TC3S #7–#18: 429s of SABR requests and of subtitles were all "other", since only a DASH segment's URL names its mime type.
 * The track is the load's.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class TrackErrorFixerTrackTest {
    private static final String SABR_URL = "https://rr3---sn-abc.googlevideo.com/videoplayback?sabr=1&rn=3";
    private static final String TIMEDTEXT_URL = "https://www.youtube.com/api/timedtext?v=x&lang=en&tlang=ar";
    @Rule
    public TemporaryFolder mFolder = new TemporaryFolder();

    @Test
    public void aLoadIsOfItsTracksType() {
        assertEquals(PlayerFailure.TRACK_VIDEO, TrackErrorFixer.trackOf(load(C.TRACK_TYPE_VIDEO, null), SABR_URL));
        assertEquals(PlayerFailure.TRACK_AUDIO, TrackErrorFixer.trackOf(load(C.TRACK_TYPE_AUDIO, null), SABR_URL));
        assertEquals(PlayerFailure.TRACK_TEXT, TrackErrorFixer.trackOf(load(C.TRACK_TYPE_TEXT, null), TIMEDTEXT_URL));
        // Muxed (the URL list's)
        assertEquals(PlayerFailure.TRACK_VIDEO, TrackErrorFixer.trackOf(load(C.TRACK_TYPE_DEFAULT, null), SABR_URL));
    }

    /**
     * A sideloaded subtitle's load has no track type (see SingleSampleMediaPeriod), its format has
     */
    @Test
    public void aLoadOfNoTrackTypeIsOfItsFormats() {
        Format vtt = Format.createTextSampleFormat(null, MimeTypes.TEXT_VTT, 0, "ar");

        assertEquals(PlayerFailure.TRACK_TEXT, TrackErrorFixer.trackOf(load(C.TRACK_TYPE_UNKNOWN, vtt), TIMEDTEXT_URL));
    }

    @Test
    public void aLoadNotKnownGoesByItsUrl() {
        assertEquals(PlayerFailure.TRACK_AUDIO, TrackErrorFixer.trackOf(null, "https://x.googlevideo.com/videoplayback/mime/audio%2Fwebm"));
        assertEquals(PlayerFailure.TRACK_OTHER, TrackErrorFixer.trackOf(load(C.TRACK_TYPE_UNKNOWN, null), SABR_URL));
    }

    /**
     * The app's own manifests name it in the query (see YouTubeMPDBuilder): an audio segment's 404 swapped the video (Q19MW058 #2)
     */
    @Test
    public void aLoadNotKnownGoesByItsUrlsQueryToo() {
        assertEquals(PlayerFailure.TRACK_AUDIO, TrackErrorFixer.trackOf(null,
                "https://rr3---sn-abc.googlevideo.com/videoplayback?expire=1&itag=251&mime=audio%2Fwebm&clen=1"));
        assertEquals(PlayerFailure.TRACK_VIDEO, TrackErrorFixer.trackOf(null,
                "https://rr3---sn-abc.googlevideo.com/videoplayback?expire=1&itag=248&mime=video%2Fwebm&clen=1"));
    }

    /**
     * Another family of the same size: AVC's 720p profile isn't another codec of its 1080p one (Q19MW058 #2 got 720p)
     */
    @Test
    public void anotherVideoCodecIsAnotherFamilyOfTheSameSize() {
        Format avc1080 = video("avc1.640028", 1920, 1080);

        assertFalse(TrackErrorFixer.isOtherCodec(avc1080, video("avc1.4d401f", 1280, 720), false));
        assertTrue(TrackErrorFixer.isOtherCodec(avc1080, video("vp9", 1920, 1080), false));
        assertFalse(TrackErrorFixer.isOtherCodec(avc1080, video("av01.0.05M.08", 1280, 720), false));
        assertFalse(TrackErrorFixer.isOtherCodec(video("vp9", 1920, 1080), video("vp09.00.40.08", 1920, 1080), false));
    }

    /**
     * An audio has no size: another codec string, e.g. AAC's HE profile for its LC one, as before
     */
    @Test
    public void anotherAudioCodecIsAnotherCodecString() {
        Format aac = Format.createAudioSampleFormat("140", MimeTypes.AUDIO_AAC, "mp4a.40.2", 128_000, Format.NO_VALUE, 2, 44_100, null,
                null, 0, "en");

        assertTrue(TrackErrorFixer.isOtherCodec(aac, Format.createAudioSampleFormat("139", MimeTypes.AUDIO_AAC, "mp4a.40.5", 48_000,
                Format.NO_VALUE, 2, 22_050, null, null, 0, "en"), true));
        assertFalse(TrackErrorFixer.isOtherCodec(aac, aac, true));
    }

    /**
     * A regular video's 503 (97MSK8B6: every format of it answered 503), or a load of another track (e.g. subtitles), isn't fixed by
     * another codec: nothing's swapped
     */
    @Test
    public void aRegularVideosServerErrorOrASubtitlesErrorSwapsNothing() {
        TrackErrorFixer fixer = new TrackErrorFixer(null);
        fixer.setLiveCheck(() -> false);

        assertFalse(fixer.fixError(httpError(503), PlayerFailure.TRACK_VIDEO));
        assertFalse(fixer.fixError(httpError(500), PlayerFailure.TRACK_AUDIO));
        assertFalse(fixer.fixError(httpError(404), PlayerFailure.TRACK_TEXT));
        assertFalse(fixer.fixError(httpError(404), PlayerFailure.TRACK_OTHER));
        assertFalse(fixer.fixError(httpError(403), PlayerFailure.TRACK_VIDEO));
        assertFalse(fixer.fixError(new java.io.IOException("Response code: 404"), PlayerFailure.TRACK_VIDEO));
    }

    /**
     * RFH1606Q #1-#4: a live stream's server answered 503 every 15-20 s on both codecs, and VP9 and AVC swapped back and forth 20 times
     * in 7 min. VP9 plays, a load of AVC's (e.g. one in flight at a swap from it) 503'd: AVC isn't swapped back to. VP9's then too: every
     * codec failed lately, it's left to the loader's retries.
     */
    @Test
    public void aLiveCodecItsServerFailedLatelyIsntSwappedBackTo() {
        Tracks tracks = new Tracks();
        MediaTrack vp9 = tracks.addVideo(video("vp9", 1920, 1080), true);
        MediaTrack avc = tracks.addVideo(video("avc1.640028", 1920, 1080), false);
        TrackErrorFixer fixer = liveFixer(tracks);

        assertFalse(fixer.fixError(httpError(503), PlayerFailure.TRACK_VIDEO, avc.format));
        assertFalse(fixer.fixError(httpError(500), PlayerFailure.TRACK_VIDEO, vp9.format));
        assertTrue(vp9.isSelected);
        assertFalse(avc.isSelected);
    }

    /**
     * Another codec its server hasn't failed is still swapped to: the one that failed is passed over
     */
    @Test
    public void aCodecItsServerFailedLatelyIsPassedOver() {
        Tracks tracks = new Tracks();
        MediaTrack vp9 = tracks.addVideo(video("vp9", 1920, 1080), true);
        MediaTrack avc = tracks.addVideo(video("avc1.640028", 1920, 1080), false);
        MediaTrack av1 = tracks.addVideo(video("av01.0.08M.08", 1920, 1080), false);

        assertTrue(liveFixer(tracks).fixError(httpError(503), PlayerFailure.TRACK_VIDEO, avc.format));
        assertTrue(av1.isSelected);
        assertFalse(avc.isSelected);
        assertFalse(vp9.isSelected);
    }

    /**
     * Of the video that plays: a codec another video's server failed is swapped to (here for a live edge's segment that isn't there)
     */
    @Test
    public void aCodecAnotherVideosServerFailedIsSwappedTo() {
        Tracks tracks = new Tracks();
        MediaTrack vp9 = tracks.addVideo(video("vp9", 1920, 1080), true);
        MediaTrack avc = tracks.addVideo(video("avc1.640028", 1920, 1080), false);
        TrackErrorFixer fixer = liveFixer(tracks);
        PlayerFailureLog.useForTesting(mFolder.getRoot());

        try {
            FormatAttempts.onNewVideo(RuntimeEnvironment.getApplication(), "jZ5fuS2R0eE");
            assertFalse(fixer.fixError(httpError(503), PlayerFailure.TRACK_VIDEO, avc.format));

            FormatAttempts.onNewVideo(RuntimeEnvironment.getApplication(), "ILQQpgV2bcU");
            assertTrue(fixer.fixError(httpError(404), PlayerFailure.TRACK_VIDEO, vp9.format));
            assertTrue(avc.isSelected);
        } finally {
            FormatAttempts.end(RuntimeEnvironment.getApplication());
            PlayerFailureLog.useForTesting(null);
        }
    }

    private static TrackErrorFixer liveFixer(TrackSelectorManager tracks) {
        TrackErrorFixer fixer = new TrackErrorFixer(tracks);
        fixer.setLiveCheck(() -> true);

        return fixer;
    }

    /**
     * A stream's video tracks, the one selected swapped by the fixer
     */
    private static final class Tracks extends TrackSelectorManager {
        private final Set<MediaTrack> mVideoTracks = new LinkedHashSet<>();

        Tracks() {
            super(RuntimeEnvironment.getApplication());
        }

        MediaTrack addVideo(Format format, boolean isSelected) {
            MediaTrack track = MediaTrack.forRendererIndex(TrackSelectorManager.RENDERER_INDEX_VIDEO);
            track.format = format;
            track.isSelected = isSelected;
            mVideoTracks.add(track);

            return track;
        }

        @Override
        public Set<MediaTrack> getVideoTracks() {
            return mVideoTracks;
        }

        @Override
        public void selectTrack(MediaTrack track) {
            for (MediaTrack videoTrack : mVideoTracks) {
                videoTrack.isSelected = videoTrack == track;
            }
        }
    }

    private static Format video(String codecs, int width, int height) {
        return Format.createVideoSampleFormat(null, MimeTypes.VIDEO_VP9, codecs, Format.NO_VALUE, Format.NO_VALUE, width, height, 30, null,
                null);
    }

    private static InvalidResponseCodeException httpError(int code) {
        return new InvalidResponseCodeException(code, null, Collections.emptyMap(),
                new DataSpec(Uri.parse("https://rr3---sn-abc.googlevideo.com/videoplayback?mime=video%2Fwebm")));
    }

    /**
     * The domain only: a media server's name says where the user is
     */
    @Test
    public void aHostIsItsDomain() {
        assertEquals("googlevideo.com", PlayerFailure.describeHost("rr3---sn-4g5e6nsz.googlevideo.com"));
        assertEquals("youtube.com", PlayerFailure.describeHost("www.youtube.com"));
        assertEquals("other", PlayerFailure.describeHost("example.org"));
        assertEquals("other", PlayerFailure.describeHost("notgooglevideo.com"));
        assertNull(PlayerFailure.describeHost(null));
    }

    private static MediaLoadData load(int trackType, Format format) {
        return new MediaLoadData(C.DATA_TYPE_MEDIA, trackType, format, C.SELECTION_REASON_UNKNOWN, null, 0, 0);
    }
}
