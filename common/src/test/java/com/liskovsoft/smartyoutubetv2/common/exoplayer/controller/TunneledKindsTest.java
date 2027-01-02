package com.liskovsoft.smartyoutubetv2.common.exoplayer.controller;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.RendererCapabilities;
import com.google.android.exoplayer2.Timeline;
import com.google.android.exoplayer2.source.MediaSource.MediaPeriodId;
import com.google.android.exoplayer2.source.TrackGroup;
import com.google.android.exoplayer2.source.TrackGroupArray;
import com.google.android.exoplayer2.trackselection.AdaptiveTrackSelection;
import com.google.android.exoplayer2.trackselection.TrackSelectorResult;
import com.google.android.exoplayer2.upstream.DefaultBandwidthMeter;
import com.google.android.exoplayer2.util.MimeTypes;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.TunnelingFallback;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TunneledKinds;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.selector.RestoreTrackSelector;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.lang.reflect.Proxy;

import static org.junit.Assert.assertEquals;

/**
 * Tunneled video playback for the kinds of videos chosen (see TunneledKinds): told as the tracks are selected
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class TunneledKindsTest {
    private static final String HDR = "vp09.02.51.10.01.09.16.09.00";
    private static final String SDR = "vp09.00.51.08";

    @Before
    public void setUp() {
        reset();
        TunnelingFallback.reset(RuntimeEnvironment.getApplication());
    }

    @After
    public void tearDown() {
        reset();
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void kindOfEachVideo() {
        assertEquals(TunneledKinds.UHD_60_HDR, TunneledKinds.getKind(format(HDR, 3840, 2160, 60)));
        assertEquals(TunneledKinds.UHD_60_HDR, TunneledKinds.getKind(format(HDR, 3840, 1600, 59.94f)));
        assertEquals(TunneledKinds.UHD_60_HDR, TunneledKinds.getKind(format("av01.0.13M.10.0.110.09.16.09.0", 2160, 3840, 50)));
        assertEquals(TunneledKinds.UHD_HDR, TunneledKinds.getKind(format(HDR, 3840, 2160, 30)));
        assertEquals(TunneledKinds.UHD_60, TunneledKinds.getKind(format(SDR, 3832, 2160, 60)));
        assertEquals(TunneledKinds.OTHER, TunneledKinds.getKind(format(SDR, 7680, 4320, 24)));
        assertEquals(TunneledKinds.OTHER, TunneledKinds.getKind(format(HDR, 2560, 1440, 60)));
        assertEquals(TunneledKinds.OTHER, TunneledKinds.getKind(format(SDR, 1920, 1080, 60)));
        assertEquals(TunneledKinds.OTHER, TunneledKinds.getKind(format(SDR, 2560, 1440, 30)));
        assertEquals(TunneledKinds.OTHER, TunneledKinds.getKind(format(SDR, 1920, 1080, Format.NO_VALUE)));
        assertEquals(TunneledKinds.OTHER, TunneledKinds.getKind(null));
    }

    @Test
    public void onlyTheKindsChosen() throws Exception {
        Format heavy = format(HDR, 3840, 2160, 60);
        Format light = format(SDR, 3840, 2160, 60);
        RestoreTrackSelector selector = new RestoreTrackSelector(new AdaptiveTrackSelection.Factory());

        // Off: none
        createController().setTrackSelector(selector);
        assertTunneled(false, selector, heavy);

        // All by default
        tweaks().setTunneledPlaybackEnabled(true);
        createController().setTrackSelector(selector);
        assertTunneled(true, selector, heavy);
        assertTunneled(true, selector, light);

        for (int kind : TunneledKinds.KINDS) {
            tweaks().setTunneled(kind, kind == TunneledKinds.UHD_60_HDR);
        }

        // In the same player, from video to video
        assertTunneled(true, selector, heavy);
        assertTunneled(false, selector, light);
        assertTunneled(true, selector, heavy);
    }

    private static void assertTunneled(boolean expected, RestoreTrackSelector selector, Format video) throws Exception {
        // The default selection, not the one of the player's formats
        selector.setOnTrackSelectCallback(null);
        selector.init(() -> {}, new DefaultBandwidthMeter.Builder(RuntimeEnvironment.getApplication()).build());
        Format audio = Format.createAudioSampleFormat("251", MimeTypes.AUDIO_OPUS, "opus", 128_000, Format.NO_VALUE, 2, 48_000, null, null, 0,
                null);
        TrackSelectorResult result = selector.selectTracks(
                new RendererCapabilities[] {capabilities(C.TRACK_TYPE_VIDEO), capabilities(C.TRACK_TYPE_AUDIO)},
                new TrackGroupArray(new TrackGroup(video), new TrackGroup(audio)), new MediaPeriodId(new Object()), Timeline.EMPTY);

        for (int i = 0; i < 2; i++) {
            assertEquals(expected, result.rendererConfigurations[i].tunnelingAudioSessionId != C.AUDIO_SESSION_ID_UNSET);
        }
    }

    private static RendererCapabilities capabilities(int type) {
        return new RendererCapabilities() {
            @Override
            public int getTrackType() {
                return type;
            }

            @Override
            public int supportsFormat(Format format) {
                return MimeTypes.getTrackType(format.sampleMimeType) == type ? FORMAT_HANDLED | ADAPTIVE_SEAMLESS | TUNNELING_SUPPORTED
                        : FORMAT_UNSUPPORTED_TYPE;
            }

            @Override
            public int supportsMixedMimeTypeAdaptation() {
                return ADAPTIVE_NOT_SUPPORTED;
            }
        };
    }

    private static Format format(String codecs, int width, int height, float frameRate) {
        return Format.createVideoSampleFormat("1", codecs.startsWith("av01") ? MimeTypes.VIDEO_AV1 : MimeTypes.VIDEO_VP9, codecs, 20_000_000,
                Format.NO_VALUE, width, height, frameRate, null, null);
    }

    private static void reset() {
        tweaks().setTunneledPlaybackEnabled(false);

        for (int kind : TunneledKinds.KINDS) {
            tweaks().setTunneled(kind, true);
        }
    }

    private static ExoPlayerController createController() {
        return new ExoPlayerController(RuntimeEnvironment.getApplication(), (PlayerEventListener) Proxy.newProxyInstance(
                PlayerEventListener.class.getClassLoader(), new Class<?>[] {PlayerEventListener.class}, (proxy, method, args) -> {
                    Class<?> type = method.getReturnType();
                    return type == boolean.class ? (Object) false : type == int.class ? (Object) 0 : type == long.class ? (Object) 0L
                            : type == float.class ? (Object) 0f : null;
                }));
    }

    private static PlayerTweaksData tweaks() {
        return PlayerTweaksData.instance(RuntimeEnvironment.getApplication());
    }
}
