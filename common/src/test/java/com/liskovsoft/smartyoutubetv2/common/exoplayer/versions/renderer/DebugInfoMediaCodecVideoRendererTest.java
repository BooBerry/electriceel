package com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.renderer;

import android.graphics.SurfaceTexture;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Surface;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.ExoPlaybackException;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.FormatHolder;
import com.google.android.exoplayer2.RendererConfiguration;
import com.google.android.exoplayer2.decoder.DecoderInputBuffer;
import com.google.android.exoplayer2.mediacodec.MediaCodecInfo;
import com.google.android.exoplayer2.mediacodec.MediaCodecSelector;
import com.google.android.exoplayer2.source.EmptySampleStream;
import com.google.android.exoplayer2.source.SampleStream;
import com.google.android.exoplayer2.util.MimeTypes;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.FrameThinning;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowMediaCodec;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Of a tunneled decoder, what it was given against the position: it shows the frames itself, so processOutputBuffer, which tells the
 * frames decoded to get there, never runs
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class DebugInfoMediaCodecVideoRendererTest {
    private static final Format FORMAT = Format.createVideoSampleFormat(
            null, MimeTypes.VIDEO_VP9, null, Format.NO_VALUE, Format.NO_VALUE, 1920, 1080, 60, null, null);
    private static final Format AVC_FORMAT = Format.createVideoSampleFormat(
            null, MimeTypes.VIDEO_H264, null, Format.NO_VALUE, Format.NO_VALUE, 1920, 1080, 60, null, null);

    /**
     * H5B64KBE, Y1D66CNW: 4 of 7 tunneled starts sent to a position froze, and how far each decoder had to decode to get there
     * couldn't be told. The first sample given after the position is set is the keyframe before it.
     */
    @Test
    public void howFarATunneledDecoderHadToGetToThePositionIsTold() throws ExoPlaybackException {
        DebugInfoMediaCodecVideoRenderer renderer = newRenderer();
        renderer.enable(new RendererConfiguration(1), new Format[] {FORMAT}, new EmptySampleStream(), 1_285_300_000, false, 0);

        assertNull(renderer.getTunneledFrames().keyframeBehindMs);

        renderer.onQueueInputBuffer(sample(1_280_000_000));
        renderer.onQueueInputBuffer(sample(1_280_016_000));
        assertEquals(Long.valueOf(5_300), renderer.getTunneledFrames().keyframeBehindMs);

        // Sent elsewhere: from the keyframe before that
        renderer.resetPosition(60_000_000);
        assertNull(renderer.getTunneledFrames().keyframeBehindMs);

        renderer.onQueueInputBuffer(sample(58_000_000));
        assertEquals(Long.valueOf(2_000), renderer.getTunneledFrames().keyframeBehindMs);
    }

    /**
     * AVC faster than 1x, while it plays, with a target (see FrameThinning): only then is a frame left out, and only one nothing refers to
     */
    @Test
    public void avcFramesAreLeftOutOnlyWhileItPlaysFasterWithATarget() throws Exception {
        FrameThinning.onNewVideo();
        FrameThinning.start(RuntimeEnvironment.getApplication(), 1080, 60, 2);

        try {
            // A secure decoder, no surface: the format is read, and no codec is made
            DebugInfoMediaCodecVideoRenderer renderer = new DebugInfoMediaCodecVideoRenderer(RuntimeEnvironment.getApplication(),
                    decoders("test.decoder.secure", true), 0, null, false, false, null, null, 0);
            renderer.enable(new RendererConfiguration(0), new Format[] {AVC_FORMAT}, new EmptySampleStream(), 0, false, 0);
            renderer.setOperatingRate(2);
            renderer.onInputFormatChanged(AVC_FORMAT);

            // Not playing yet (e.g. paused, a frame step shows each frame)
            assertEquals(0, countLeftOut(renderer, 0));
            renderer.start();
            assertEquals(30, countLeftOut(renderer, 1_000_000), 1);
            renderer.stop();
            assertEquals(0, countLeftOut(renderer, 2_000_000));

            renderer.start();
            renderer.setOperatingRate(1);
            assertEquals(0, countLeftOut(renderer, 3_000_000));

            renderer.setOperatingRate(2);
            FrameThinning.onNewVideo();
            assertEquals(0, countLeftOut(renderer, 4_000_000));

            FrameThinning.start(RuntimeEnvironment.getApplication(), 1080, 60, 2);
            renderer.onInputFormatChanged(FORMAT);
            assertEquals(0, countLeftOut(renderer, 5_000_000));
        } finally {
            FrameThinning.onNewVideo();
        }
    }

    /**
     * Read from the stream and given to a decoder, as it plays: the frames left out never get to it, the others do whole and in order
     */
    @Test
    public void theDecoderIsntGivenTheFramesLeftOut() throws Exception {
        List<Long> decodedUs = Collections.synchronizedList(new ArrayList<>());
        ShadowMediaCodec.addDecoder("test.decoder", new ShadowMediaCodec.CodecConfig(1_024, 1_024, (in, out) -> {
            // Each its own time after the slice's header (see SliceStream)
            assertEquals(SliceStream.SAMPLE_SIZE, in.remaining());
            in.position(in.position() + 6);
            decodedUs.add(in.getLong());
        }));
        FrameThinning.onNewVideo();
        CountingRenderer renderer = new CountingRenderer(decoders("test.decoder", false));
        SliceStream stream = new SliceStream();
        Surface surface = new Surface(new SurfaceTexture(0));

        try {
            renderer.handleMessage(C.MSG_SET_SURFACE, surface);
            renderer.enable(new RendererConfiguration(0), new Format[] {AVC_FORMAT}, stream, 0, false, 0);
            renderer.setOperatingRate(2);
            renderer.start();
            FrameThinning.start(RuntimeEnvironment.getApplication(), 1080, 60, 2);

            for (long positionUs = 0; stream.mRead < SliceStream.FRAMES && positionUs < 20_000_000; positionUs += 20_000) {
                renderer.render(positionUs, SystemClock.elapsedRealtime() * 1_000);
            }

            assertEquals(SliceStream.FRAMES, stream.mRead);
            int leftOut = renderer.getSkippedInputBuffers();
            assertEquals(SliceStream.FRAMES / 2, leftOut, 3);
            assertEquals(SliceStream.FRAMES - leftOut, decodedUs.size());
            // Every reference frame
            assertTrue(decodedUs.containsAll(stream.mReferencesUs));
            assertEquals(decodedUs.size(), new HashSet<>(decodedUs).size());

            // The frames after the one shown were left out: a step decodes them again (see FrameStepper)
            long shownUs = renderer.getFrameBeforeLeftOutUs();
            assertTrue(String.valueOf(shownUs), shownUs >= 0 && shownUs < SliceStream.FRAMES * 16_667L);
            renderer.stop();
            renderer.resetPosition(shownUs);
            assertEquals(C.TIME_UNSET, renderer.getFrameBeforeLeftOutUs());
            renderer.start();
        } finally {
            FrameThinning.onNewVideo();
            renderer.stop();
            renderer.disable();
            surface.release();
            ShadowMediaCodec.clearCodecs();
        }
    }

    private static final class CountingRenderer extends DebugInfoMediaCodecVideoRenderer {
        CountingRenderer(MediaCodecSelector decoders) {
            super(RuntimeEnvironment.getApplication(), decoders, 0, null, false, false, new Handler(Looper.getMainLooper()), null, 0);
        }

        int getSkippedInputBuffers() {
            return decoderCounters.skippedInputBufferCount;
        }
    }

    /**
     * 60 fps AVC of 5 s in the decoder's order, two frames nothing refers to between reference ones, each with its time in it
     */
    private static final class SliceStream implements SampleStream {
        static final int FRAMES = 301;
        static final int SAMPLE_SIZE = 14;
        final List<Long> mReferencesUs = new ArrayList<>();
        int mRead;
        private boolean mIsFormatRead;

        @Override
        public int readData(FormatHolder formatHolder, DecoderInputBuffer buffer, boolean formatRequired) {
            if (formatRequired || !mIsFormatRead) {
                mIsFormatRead = true;
                formatHolder.format = AVC_FORMAT;
                return C.RESULT_FORMAT_READ;
            }

            if (mRead >= FRAMES) {
                return C.RESULT_NOTHING_READ;
            }

            // 0, 3, 1, 2, 6, 4, 5...
            int inGroup = (mRead - 1) % 3;
            int frame = mRead == 0 ? 0 : inGroup == 0 ? mRead + 2 : mRead - 1;
            boolean isReference = mRead == 0 || inGroup == 0;
            buffer.timeUs = frame * 16_667L;
            buffer.setFlags(mRead == 0 ? C.BUFFER_FLAG_KEY_FRAME : 0);
            buffer.ensureSpaceForWrite(SAMPLE_SIZE);
            buffer.data.put(new byte[] {0, 0, 0, 1, (byte) (isReference ? 0x41 : 0x01), (byte) 0x9A});
            buffer.data.putLong(buffer.timeUs);
            mRead++;

            if (isReference) {
                mReferencesUs.add(buffer.timeUs);
            }

            return C.RESULT_BUFFER_READ;
        }

        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public void maybeThrowError() {
        }

        @Override
        public int skipData(long positionUs) {
            return 0;
        }
    }

    /**
     * Of a second of 60 fps from the time, two frames nothing refers to between reference ones
     */
    private static int countLeftOut(DebugInfoMediaCodecVideoRenderer renderer, long fromUs) {
        int result = renderer.shouldDropInputBuffer(avcSample(fromUs, true)) ? 1 : 0;

        for (int i = 3; i <= 60; i += 3) {
            result += renderer.shouldDropInputBuffer(avcSample(fromUs + i * 16_667L, true)) ? 1 : 0;
            result += renderer.shouldDropInputBuffer(avcSample(fromUs + (i - 2) * 16_667L, false)) ? 1 : 0;
            result += renderer.shouldDropInputBuffer(avcSample(fromUs + (i - 1) * 16_667L, false)) ? 1 : 0;
        }

        return result;
    }

    private static DecoderInputBuffer avcSample(long timeUs, boolean isReference) {
        DecoderInputBuffer buffer = new DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_DISABLED);
        buffer.timeUs = timeUs;
        buffer.data = ByteBuffer.allocateDirect(16);
        buffer.data.put(new byte[] {0, 0, 0, 1, (byte) (isReference ? 0x41 : 0x01), (byte) 0x9A});

        return buffer;
    }

    /**
     * The one decoder, of whatever type is asked for
     */
    private static MediaCodecSelector decoders(String name, boolean isSecure) {
        return new MediaCodecSelector() {
            @Override
            public List<MediaCodecInfo> getDecoderInfos(String mimeType, boolean requiresSecureDecoder, boolean requiresTunnelingDecoder) {
                return Collections.singletonList(MediaCodecInfo.newInstance(name, mimeType, mimeType, null, false, isSecure));
            }

            @Override
            public MediaCodecInfo getPassthroughDecoderInfo() {
                return null;
            }
        };
    }

    private static DebugInfoMediaCodecVideoRenderer newRenderer() {
        return new DebugInfoMediaCodecVideoRenderer(RuntimeEnvironment.getApplication(), MediaCodecSelector.DEFAULT, 0, null, false, false,
                null, null, 0);
    }

    private static DecoderInputBuffer sample(long timeUs) {
        DecoderInputBuffer buffer = new DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_DISABLED);
        buffer.timeUs = timeUs;
        buffer.setFlags(C.BUFFER_FLAG_KEY_FRAME);

        return buffer;
    }
}
