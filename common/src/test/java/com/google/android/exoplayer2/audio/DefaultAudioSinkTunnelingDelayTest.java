package com.google.android.exoplayer2.audio;

import static org.junit.Assert.assertEquals;

import android.media.AudioTrack;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.mediacodec.MediaCodecSelector;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.renderer.DelayMediaCodecAudioRenderer;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowAudioTrack;
import org.robolectric.util.ReflectionHelpers;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Tunneled, the decoder shows the video by the times the audio is written with: the audio delay is in them, the player's position is
 * of no use to it. Here, not with the vendored ExoPlayer: that module's tests don't compile.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, shadows = DefaultAudioSinkTunnelingDelayTest.ShadowTimedAudioTrack.class)
public class DefaultAudioSinkTunnelingDelayTest {
    private static final List<Long> sTimesUs = new ArrayList<>();

    private int mBuilt;

    @Before
    public void setUp() {
        sTimesUs.clear();
        mBuilt = AudioTrackCounts.getBuilt();
    }

    /**
     * The sinks' tracks are never released: they would be open ones to the tests run after this one
     */
    @After
    public void tearDown() {
        ReflectionHelpers.<AtomicInteger>getStaticField(AudioTrackCounts.class, "built").set(mBuilt);
    }

    @Test
    public void theDelayIsInTheAudiosTimes() throws Exception {
        DefaultAudioSink sink = new DefaultAudioSink(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES, new AudioProcessor[0]);
        DelayMediaCodecAudioRenderer renderer = new DelayMediaCodecAudioRenderer(RuntimeEnvironment.getApplication(),
                MediaCodecSelector.DEFAULT, null, false, false, null, null, sink);
        sink.enableTunnelingV21(1);
        sink.configure(C.ENCODING_PCM_16BIT, 2, 48_000, 0, null, 0, 0);

        write(sink, 5_000_000);
        renderer.setAudioDelayMs(250);
        write(sink, 5_010_000);
        renderer.setAudioDelayMs(-250);
        write(sink, 5_020_000);
        renderer.setAudioDelayMs(0);
        write(sink, 5_030_000);

        assertEquals(Arrays.asList(5_000_000L, 5_260_000L, 4_770_000L, 5_030_000L), sTimesUs);
    }

    /**
     * The first frames of a video, the audio before them
     */
    @Test
    public void noTimeBelowZero() throws Exception {
        DefaultAudioSink sink = new DefaultAudioSink(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES, new AudioProcessor[0]);
        sink.setTunnelingAudioDelayUs(-250_000);
        sink.enableTunnelingV21(1);
        sink.configure(C.ENCODING_PCM_16BIT, 2, 48_000, 0, null, 0, 0);

        write(sink, 100_000);

        assertEquals(Collections.singletonList(0L), sTimesUs);
    }

    /**
     * 10 ms of 48 kHz stereo 16-bit silence
     */
    private static void write(DefaultAudioSink sink, long timeUs) throws Exception {
        sink.handleBuffer(ByteBuffer.allocateDirect(480 * 4).order(ByteOrder.nativeOrder()), timeUs);
    }

    @Implements(AudioTrack.class)
    public static final class ShadowTimedAudioTrack extends ShadowAudioTrack {
        @Implementation
        protected int write(ByteBuffer audioData, int sizeInBytes, int writeMode, long timestamp) {
            sTimesUs.add(timestamp / 1_000);
            audioData.position(audioData.position() + sizeInBytes);
            return sizeInBytes;
        }
    }
}
