package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.source.SampleQueue;
import com.google.android.exoplayer2.upstream.DefaultAllocator;
import com.google.android.exoplayer2.util.MimeTypes;
import com.google.android.exoplayer2.util.ParsableByteArray;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class FrameRateMeterTest {
    private static final float NTSC_60 = 60_000f / 1_001f;
    private static final float NTSC_30 = 30_000f / 1_001f;
    private static final float NTSC_24 = 24_000f / 1_001f;
    /**
     * Told as 60 fps, as YouTube tells 59.94 too
     */
    private static final Format FORMAT_60 = videoFormat("299", 60);
    private static final Format FORMAT_30 = videoFormat("134", 30);
    /**
     * A keyframe every this many frames
     */
    private static final int GOP = 120;

    @After
    public void tearDown() {
        FrameRateMeter.setOnMeasured(null);
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    /**
     * A WebM's frame times are whole ms: 59.94 against 60 is 3 ms in 3 s, so it's timed over 3 s
     */
    @Test
    public void a5994VideoOfWholeMsIsTimedOver3Seconds() {
        FrameRateMeter meter = new FrameRateMeter();

        queue(meter, FORMAT_60, NTSC_60, 0, 170, true, false);

        assertEquals(0, meter.getFrameRate("299", 60), 0); // 2.8 s

        queue(meter, FORMAT_60, NTSC_60, 170, 200, true, false);

        assertEquals(59.94f, meter.getFrameRate("299", 60), 0);
    }

    @Test
    public void a60VideoOfWholeMsIsTimedAs60() {
        FrameRateMeter meter = new FrameRateMeter();

        queue(meter, FORMAT_60, 60, 0, 200, true, false);

        assertEquals(60f, meter.getFrameRate("299", 60), 0);
    }

    /**
     * Finer times (e.g. an MP4's) are timed over 1 s, B-frames coming before the frames they're shown after
     */
    @Test
    public void a5994VideoWithBFramesIsTimedOverASecond() {
        FrameRateMeter meter = new FrameRateMeter();

        queue(meter, FORMAT_60, NTSC_60, 0, 50, false, true);

        assertEquals(0, meter.getFrameRate("299", 60), 0);

        queue(meter, FORMAT_60, NTSC_60, 50, 80, false, true);

        assertEquals(59.94f, meter.getFrameRate("299", 60), 0);
    }

    /**
     * Over a long run the frames a B-frame is shown before aren't missed either: 2 of 2,000 missed took 60 fps for 59.94, then back
     */
    @Test
    public void a60VideoWithBFramesStays60OverALongRun() {
        List<Float> told = new ArrayList<>();
        FrameRateMeter meter = new FrameRateMeter();
        FrameRateMeter.setOnMeasured(() -> told.add(meter.getFrameRate("299", 60)));

        for (int i = 0; i < 3_000; i += 100) {
            queue(meter, FORMAT_60, 60, i, i + 100, false, true);
            ShadowLooper.idleMainLooper();
        }

        assertEquals(java.util.Collections.singletonList(60f), told);
    }

    @Test
    public void theFilmAndTvRatesAreTimed() {
        float[] rates = {NTSC_24, 24, 25, NTSC_30, 30, 50, 60};
        float[] expected = {23.976f, 24, 25, 29.97f, 30, 50, 60};

        for (int i = 0; i < rates.length; i++) {
            FrameRateMeter meter = new FrameRateMeter();
            queue(meter, FORMAT_60, rates[i], 0, Math.round(rates[i] * 3.5f), true, true);

            assertEquals(expected[i], meter.getFrameRate("299", 60), 0);
        }
    }

    /**
     * Frames before the first keyframe (e.g. ones a frame shown after it came before) aren't timed
     */
    @Test
    public void theTimingStartsAtAKeyframe() {
        FrameRateMeter meter = new FrameRateMeter();
        // Before the keyframe at 0: would be 2 frames too many
        meter.onSampleQueued(500_000, 0, FORMAT_60);
        meter.onSampleQueued(600_000, 0, FORMAT_60);

        queue(meter, FORMAT_60, NTSC_60, 0, 80, false, false);

        assertEquals(59.94f, meter.getFrameRate("299", 60), 0);
    }

    @Test
    public void eachFormatIsTimedOnItsOwn() {
        FrameRateMeter meter = new FrameRateMeter();

        for (int i = 0; i < 80; i++) {
            queue(meter, FORMAT_60, NTSC_60, i, i + 1, false, false);

            if (i < 40) {
                queue(meter, FORMAT_30, 30, i, i + 1, false, false);
            }
        }

        assertEquals(59.94f, meter.getFrameRate("299", 60), 0);
        assertEquals(30f, meter.getFrameRate("134", 30), 0);
    }

    /**
     * The frames of the format after a gap (e.g. it loaded again from later on) aren't timed with the ones before: 0.6 s, then from 10 s
     */
    @Test
    public void aGapStartsTheTimingAgain() {
        FrameRateMeter meter = new FrameRateMeter();
        queue(meter, FORMAT_60, NTSC_60, 0, 36, false, false);

        queue(meter, FORMAT_60, NTSC_60, 600, 680, false, false); // from 10 s

        assertEquals(59.94f, meter.getFrameRate("299", 60), 0);
    }

    /**
     * After a seek, or frames let go to be loaded again, the timing starts again: the frames loaded again aren't counted twice
     */
    @Test
    public void aResetStartsTheTimingAgain() {
        FrameRateMeter meter = new FrameRateMeter();
        queue(meter, FORMAT_60, NTSC_60, 0, 50, false, false);

        meter.onReset();
        queue(meter, FORMAT_60, NTSC_60, 0, 80, false, false);

        assertEquals(59.94f, meter.getFrameRate("299", 60), 0);
    }

    /**
     * The rates known stay: the formats', whatever time they're played from
     */
    @Test
    public void aResetKeepsTheRatesKnown() {
        FrameRateMeter meter = new FrameRateMeter();
        queue(meter, FORMAT_60, NTSC_60, 0, 80, false, false);

        meter.onReset();

        assertEquals(59.94f, meter.getFrameRate("299", 60), 0);
    }

    /**
     * Frames 13 to 17 ms apart: about 66.7 fps, of no common rate (e.g. a variable one)
     */
    @Test
    public void aRateOfNoCommonOneIsntDecided() {
        FrameRateMeter meter = new FrameRateMeter();
        Random random = new Random(1);
        long timeUs = 0;

        for (int i = 0; i < 400; i++) {
            meter.onSampleQueued(timeUs, i % GOP == 0 ? C.BUFFER_FLAG_KEY_FRAME : 0, FORMAT_60);
            timeUs += 13_000 + random.nextInt(4_000);
        }

        assertEquals(0, meter.getFrameRate("299", 60), 0);
    }

    /**
     * A video's formats are made from one source: the rate timed for one told as 60 fps is the one of another told as 60 (e.g. the
     * 720p of the 1080p), not of one told as 30, nor of one of unknown rate
     */
    @Test
    public void aRateTimedIsTakenForAnotherFormatToldAtTheSameRate() {
        FrameRateMeter meter = new FrameRateMeter();
        queue(meter, FORMAT_60, NTSC_60, 0, 80, false, false);

        assertEquals(59.94f, meter.getFrameRate("298", 60), 0);
        assertEquals(0, meter.getFrameRate("134", 30), 0);
        assertEquals(0, meter.getFrameRate("160", -1), 0);
    }

    @Test
    public void theListenerIsToldOnceARateIsKnown() {
        List<Boolean> told = new ArrayList<>();
        FrameRateMeter.setOnMeasured(() -> told.add(true));
        FrameRateMeter meter = new FrameRateMeter();

        queue(meter, FORMAT_60, NTSC_60, 0, 80, false, false);
        ShadowLooper.idleMainLooper();
        queue(meter, FORMAT_60, NTSC_60, 80, 300, false, false);
        ShadowLooper.idleMainLooper();

        assertEquals(1, told.size());
    }

    @Test
    public void aRateIsSnappedToACommonOneNearIt() {
        assertEquals(59.94f, FrameRateMeter.snap(59.95f), 0);
        assertEquals(60f, FrameRateMeter.snap(59.99f), 0);
        assertEquals(23.976f, FrameRateMeter.snap(23.98f), 0);
        // 59.97: as near 59.94 as 60, not taken for either
        assertEquals(0, FrameRateMeter.snap(59.97f), 0);
        assertEquals(0, FrameRateMeter.snap(55f), 0);
    }

    /**
     * The seam the meter is told by: each sample queued, of its format, not one the queue drops (before a keyframe), and each reset or
     * samples let go
     */
    @Test
    public void theSampleQueueTellsEachSampleQueuedAndEachReset() {
        List<String> told = new ArrayList<>();
        SampleQueue queue = new SampleQueue(new DefaultAllocator(true, 1024));
        queue.setSampleListener(new SampleQueue.SampleListener() {
            @Override
            public void onSampleQueued(long timeUs, int flags, Format format) {
                told.add(timeUs + " " + flags + " " + format.id);
            }

            @Override
            public void onReset() {
                told.add("reset");
            }
        });
        queue.format(FORMAT_60);

        queueSample(queue, 0, 0); // dropped: before a keyframe
        queueSample(queue, 1_000, C.BUFFER_FLAG_KEY_FRAME);
        queueSample(queue, 2_000, 0);
        queue.discardUpstreamSamples(1);
        queue.reset();

        assertEquals(java.util.Arrays.asList("1000 1 299", "2000 0 299", "reset", "reset"), told);
    }

    /**
     * Queues frames from..until (not it) of the rate, a keyframe every GOP of them
     *
     * @param wholeMs the times in whole ms, as a WebM's
     * @param bFrames each two frames after a keyframe or P-frame come after the next P-frame, as AVC's B-frames
     */
    private static void queue(FrameRateMeter meter, Format format, float rate, int from, int until, boolean wholeMs, boolean bFrames) {
        for (int i = from; i < until; i++) {
            int frame = i;

            if (bFrames && i % GOP != 0) {
                // Decode order 0, 3, 1, 2, 6, 4, 5, ...: within a GOP, the P-frame first
                int group = (i - 1) % GOP / 3 * 3 + 1 + i / GOP * GOP;
                int index = (i - 1) % GOP % 3;
                frame = index == 0 ? Math.min(group + 2, i / GOP * GOP + GOP - 1) : group + index - 1;
            }

            double timeUs = frame * 1_000_000d / rate;
            long time = wholeMs ? Math.round(timeUs / 1_000) * 1_000 : Math.round(timeUs);
            meter.onSampleQueued(time, frame % GOP == 0 ? C.BUFFER_FLAG_KEY_FRAME : 0, format);
        }
    }

    private static void queueSample(SampleQueue queue, long timeUs, int flags) {
        queue.sampleData(new ParsableByteArray(4), 4);
        queue.sampleMetadata(timeUs, flags, 4, 0, null);
    }

    private static Format videoFormat(String id, float frameRate) {
        return Format.createVideoSampleFormat(id, MimeTypes.VIDEO_H264, null, Format.NO_VALUE, Format.NO_VALUE, 1920, 1080, frameRate,
                null, null);
    }
}
