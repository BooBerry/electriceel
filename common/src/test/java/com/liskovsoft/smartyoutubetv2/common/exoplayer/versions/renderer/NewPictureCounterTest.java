package com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.renderer;

import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertEquals;

/**
 * Of the frames for one refresh only the last is seen: 118 of 120 a second shown at 2x are 60 new pictures on a 60 Hz screen
 */
public class NewPictureCounterTest {
    private static final double REFRESH_MS = 1_000 / 60d;

    @Test
    public void framesMoreThanTheRefreshesAreOneEach() {
        assertEquals(60, countOf(120, 60), 1);
        assertEquals(60, countOf(90, 60), 1);
        assertEquals(60, countOf(75, 60), 1);
        assertEquals(60, countOf(180, 60), 1);
        assertEquals(60, countOf(60, 60), 1);
        assertEquals(50, countOf(75, 50), 1);
    }

    @Test
    public void framesFewerThanTheRefreshesAreEachANewPicture() {
        assertEquals(45, countOf(45, 60), 1);
        assertEquals(30, countOf(30, 60), 1);
        assertEquals(9, countOf(9, 60), 1);
    }

    /**
     * Given for a refresh each, as ExoPlayer does (see VideoFrameReleaseTimeHelper), 60 a second with two for the same one now and then:
     * 5 of 6 refreshes have one, as on the Fire TV Stick 4K. The screen's rate told is off by a little, the times by up to 1 ms.
     */
    @Test
    public void twoFramesForTheSameRefreshAreOne() {
        NewPictureCounter counter = new NewPictureCounter();
        counter.setRefreshRate(59.94f);
        Random random = new Random(1);

        for (int refresh = 0; refresh < 60 * 60; refresh++) {
            int frames = refresh % 6 == 5 ? 0 : refresh % 6 == 4 ? 2 : 1;

            for (int i = 0; i < frames; i++) {
                counter.onFrame(toNs(refresh * REFRESH_MS + random.nextDouble() * 2 - 1));
            }
        }

        assertEquals(50 * 60, counter.getCount(), 30);
    }

    /**
     * A decoder too slow for the rate: 6 frames late, shown at once, then none for 150 ms
     */
    @Test
    public void framesShownAtOnceAreOne() {
        NewPictureCounter counter = new NewPictureCounter();
        counter.setRefreshRate(60);

        for (int burst = 0; burst < 60; burst++) {
            for (int i = 0; i < 6; i++) {
                counter.onFrame(toNs(burst * 150 + i * 0.5));
            }
        }

        assertEquals(60, counter.getCount());
    }

    @Test
    public void nothingIsToldOfAScreenWhoseRateIsntKnown() {
        NewPictureCounter counter = new NewPictureCounter();
        counter.onFrame(toNs(0));
        assertEquals(-1, counter.getCount());

        counter.setRefreshRate(60);
        assertEquals(0, counter.getCount());
        counter.onFrame(toNs(100));
        assertEquals(1, counter.getCount());

        counter.setRefreshRate(-1);
        assertEquals(-1, counter.getCount());
    }

    /**
     * A second, of a minute of frames evenly spaced
     */
    private static double countOf(int framesPerSecond, float refreshRate) {
        NewPictureCounter counter = new NewPictureCounter();
        counter.setRefreshRate(refreshRate);

        for (int i = 0; i < framesPerSecond * 60; i++) {
            counter.onFrame(toNs(i * 1_000d / framesPerSecond));
        }

        return counter.getCount() / 60d;
    }

    private static long toNs(double ms) {
        return Math.round((1_000 + ms) * 1_000_000);
    }
}
