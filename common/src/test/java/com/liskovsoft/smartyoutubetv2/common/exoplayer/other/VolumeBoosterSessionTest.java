package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.ExoPlayerFactory;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.PlaybackParameters;
import com.google.android.exoplayer2.SimpleExoPlayer;
import com.google.android.exoplayer2.audio.AudioListener;
import com.google.android.exoplayer2.audio.AudioProcessor;
import com.google.android.exoplayer2.audio.AudioRendererEventListener;
import com.google.android.exoplayer2.audio.AudioSink;
import com.google.android.exoplayer2.audio.DefaultAudioSink;
import com.google.android.exoplayer2.util.MimeTypes;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * The boost is for stereo: it goes and comes back as the track changes, on the same audio session too
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class VolumeBoosterSessionTest {
    @Test
    public void theBoostFollowsTheTracksChannels() {
        SimpleExoPlayer player = ExoPlayerFactory.newSimpleInstance(RuntimeEnvironment.getApplication());
        VolumeBooster booster = new VolumeBooster(true, 2, player);

        try {
            for (int surroundSession : new int[] {7, 8}) {
                play(player, booster, 2, 7);
                Object effect = getEffect(booster);
                assertNotNull(effect);
                assertTrue(booster.isSupported());

                // Another stereo track
                play(player, booster, 2, 7);
                assertSame(effect, getEffect(booster));

                play(player, booster, 6, surroundSession);
                assertNull(getEffect(booster));
                assertFalse(booster.isSupported());
                booster.setVolume(3);
                assertNull(getEffect(booster));

                play(player, booster, 2, surroundSession);
                assertNotNull(getEffect(booster));
                assertEquals(1908, (int) ReflectionHelpers.getField(booster, "mGainMb"));
                booster.setVolume(2);
            }
        } finally {
            booster.release();
            player.release();
        }
    }

    /**
     * Each audio track made tells its session, the same one too
     */
    @Test
    public void aSessionUsedAgainIsTold() throws Exception {
        List<Integer> sessions = new ArrayList<>();
        DefaultAudioSink sink = new DefaultAudioSink(null, new AudioProcessor[0]);
        sink.setListener(new AudioSink.Listener() {
            @Override
            public void onAudioSessionId(int audioSessionId) {
                sessions.add(audioSessionId);
            }

            @Override
            public void onPositionDiscontinuity() {
            }

            @Override
            public void onUnderrun(int bufferSize, long bufferSizeMs, long elapsedSinceLastFeedMs) {
            }
        });

        try {
            sink.setAudioSessionId(5);

            for (int channels : new int[] {2, 6, 2}) {
                sink.configure(C.ENCODING_PCM_16BIT, channels, 48_000, 0, null, 0, 0);
                sink.setPlaybackParameters(PlaybackParameters.DEFAULT);
                sink.handleBuffer(ByteBuffer.allocateDirect(channels * 2 * 480).order(ByteOrder.nativeOrder()), 0);
                sink.flush(); // as a renderer turned off does
            }

            assertEquals(3, sessions.size());

            // Tunneled: not told, as before
            sink.enableTunnelingV21(9);
            sink.configure(C.ENCODING_PCM_16BIT, 2, 48_000, 0, null, 0, 0);
            sink.handleBuffer(ByteBuffer.allocateDirect(4 * 480).order(ByteOrder.nativeOrder()), 0);
            assertEquals(3, sessions.size());
        } finally {
            sink.reset();
        }
    }

    /**
     * And the player passes it on
     */
    @Test
    public void thePlayerTellsASessionUsedAgain() {
        List<Integer> sessions = new ArrayList<>();
        SimpleExoPlayer player = ExoPlayerFactory.newSimpleInstance(RuntimeEnvironment.getApplication());

        try {
            player.addAudioListener(new AudioListener() {
                @Override
                public void onAudioSessionId(int audioSessionId) {
                    sessions.add(audioSessionId);
                }
            });
            AudioRendererEventListener events = ReflectionHelpers.getField(player, "componentListener");
            events.onAudioSessionId(7);
            events.onAudioSessionId(7);
            events.onAudioSessionId(8);

            assertEquals(Arrays.asList(7, 7, 8), sessions);
        } finally {
            player.release();
        }
    }

    private static void play(SimpleExoPlayer player, VolumeBooster booster, int channels, int session) {
        ReflectionHelpers.setField(player, "audioFormat", Format.createAudioSampleFormat(null, MimeTypes.AUDIO_AAC, null, Format.NO_VALUE,
                Format.NO_VALUE, channels, 48_000, null, null, 0, null));
        booster.onAudioSessionId(session);
    }

    private static Object getEffect(VolumeBooster booster) {
        return ReflectionHelpers.getField(booster, "mBooster");
    }
}
