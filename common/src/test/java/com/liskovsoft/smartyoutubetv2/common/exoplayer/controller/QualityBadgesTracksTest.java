package com.liskovsoft.smartyoutubetv2.common.exoplayer.controller;

import static org.junit.Assert.assertEquals;

import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.source.TrackGroup;
import com.google.android.exoplayer2.source.TrackGroupArray;
import com.google.android.exoplayer2.trackselection.FixedTrackSelection;
import com.google.android.exoplayer2.trackselection.TrackSelection;
import com.google.android.exoplayer2.trackselection.TrackSelectionArray;
import com.google.android.exoplayer2.util.MimeTypes;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The badges of the tracks played given to the player at each change of its tracks (see ExoPlayerController#onTracksChanged)
 */
@RunWith(RobolectricTestRunner.class)
public class QualityBadgesTracksTest {
    private static final Format VIDEO_4K_HDR = Format.createVideoSampleFormat("337", MimeTypes.VIDEO_VP9, "vp9.2", Format.NO_VALUE,
            Format.NO_VALUE, 3840, 2160, 59.94f, null, null);
    private static final Format VIDEO_1080 = Format.createVideoSampleFormat("137", MimeTypes.VIDEO_H264, "avc1.640028", Format.NO_VALUE,
            Format.NO_VALUE, 1920, 1080, 23.976f, null, null);
    private static final Format AUDIO_OPUS = Format.createAudioSampleFormat("251", MimeTypes.AUDIO_OPUS, "opus", Format.NO_VALUE,
            Format.NO_VALUE, 2, 48_000, null, null, 0, null);
    private static final Format AUDIO_AAC = Format.createAudioSampleFormat("140", MimeTypes.AUDIO_AAC, "mp4a.40.2", Format.NO_VALUE,
            Format.NO_VALUE, 2, 44_100, null, null, 0, null);

    private ExoPlayerController mController;
    private final List<List<String>> mBadges = new ArrayList<>();

    @Before
    public void setUp() {
        PlayerEventListener listener = (PlayerEventListener) Proxy.newProxyInstance(PlayerEventListener.class.getClassLoader(),
                new Class<?>[] {PlayerEventListener.class}, (proxy, method, args) -> defaultValue(method.getReturnType()));
        mController = new ExoPlayerController(RuntimeEnvironment.getApplication(), listener);
        mController.setPlayerView(new PlayerView() {
            @Override
            public void setQualityInfo(String info) {
            }

            @Override
            public void setQualityBadges(List<String> badges) {
                mBadges.add(badges);
            }

            @Override
            public void setVideo(Video video) {
            }

            @Override
            public void setFramePositionMs(long positionMs) {
            }
        });
    }

    @Test
    public void theTracksPlayedAreTheBadges() {
        play(VIDEO_4K_HDR, AUDIO_OPUS);

        assertEquals(Collections.singletonList(Arrays.asList("4K", "HDR", "60 FPS", "VP9", "OPUS")), mBadges);
    }

    @Test
    public void anotherTrackChangesTheBadges() {
        play(VIDEO_4K_HDR, AUDIO_OPUS);
        play(VIDEO_1080, AUDIO_AAC);

        assertEquals(Arrays.asList("1080p", "24 FPS", "AVC", "MP4A"), last());
    }

    @Test
    public void noVideoTrackNoVideoBadges() {
        play(VIDEO_4K_HDR, AUDIO_OPUS);
        play(null, AUDIO_OPUS);

        assertEquals("audio only: the video's left out, not kept", Collections.singletonList("OPUS"), last());
    }

    @Test
    public void theAudioTrackIsntTakenForTheVideos() {
        play(AUDIO_AAC, VIDEO_1080);

        assertEquals("in either order", Arrays.asList("1080p", "24 FPS", "AVC", "MP4A"), last());
    }

    private void play(Format first, Format second) {
        mController.onTracksChanged(new TrackGroupArray(group(first), group(second)), new TrackSelectionArray(select(first), select(second)));
    }

    private static TrackGroup group(Format format) {
        return new TrackGroup(format != null ? format : AUDIO_AAC);
    }

    private static TrackSelection select(Format format) {
        return format != null ? new FixedTrackSelection(new TrackGroup(format), 0) : null;
    }

    private List<String> last() {
        return mBadges.get(mBadges.size() - 1);
    }

    private static Object defaultValue(Class<?> type) {
        if (type == boolean.class) {
            return false;
        }

        if (type == int.class || type == long.class || type == float.class || type == double.class || type == short.class
                || type == byte.class || type == char.class) {
            return type == int.class ? 0 : type == long.class ? 0L : type == float.class ? 0f : type == double.class ? 0d
                    : type == short.class ? (short) 0 : type == byte.class ? (byte) 0 : (char) 0;
        }

        return null;
    }
}
