package com.liskovsoft.smartyoutubetv2.common.autoframerate.internal;

import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.DisplayHolder.Mode;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class DisplaySyncHelperTest {
    // As displays report them: calculated, e.g. 48000/1001
    private static final Mode MODE_23_976 = mode(1, 24_000f / 1_001f);
    private static final Mode MODE_24 = mode(2, 24f);
    private static final Mode MODE_47_952 = mode(3, 48_000f / 1_001f);
    private static final Mode MODE_48 = mode(4, 48f);
    private static final Mode MODE_59_94 = mode(5, 60_000f / 1_001f);
    private static final Mode MODE_60 = mode(6, 60f);
    private static final Mode MODE_50 = mode(7, 50f);
    private DisplaySyncHelper mHelper;

    @Before
    public void setUp() {
        mHelper = new DisplaySyncHelper(RuntimeEnvironment.getApplication());
        mHelper.setDoubleRefreshRateEnabled(true);
    }

    /**
     * 47.952 Hz was 4795, never the 4794 asked for 23.976 fps: the video was played at 48 Hz, one frame dropped each 42 s
     */
    @Test
    public void ntscFilmIsPlayedAtTheDoubleNtscRate() {
        List<Mode> modes = Arrays.asList(MODE_60, MODE_59_94, MODE_48, MODE_47_952, MODE_24, MODE_23_976);

        assertSame(MODE_47_952, mHelper.findCloserMode(modes, 24_000f / 1_001f, null));
        // The frame rate correction's 23.97
        assertSame(MODE_47_952, mHelper.findCloserMode(modes, 23.97f, null));
    }

    @Test
    public void filmIsPlayedAtTheDoubleRate() {
        List<Mode> modes = Arrays.asList(MODE_60, MODE_59_94, MODE_48, MODE_47_952, MODE_24, MODE_23_976);

        assertSame(MODE_48, mHelper.findCloserMode(modes, 24f, null));
    }

    @Test
    public void filmIsPlayedAtItsRateWithoutTheDoubleRate() {
        mHelper.setDoubleRefreshRateEnabled(false);
        List<Mode> modes = Arrays.asList(MODE_60, MODE_59_94, MODE_48, MODE_47_952, MODE_24, MODE_23_976);

        assertSame(MODE_23_976, mHelper.findCloserMode(modes, 24_000f / 1_001f, null));
        assertSame(MODE_24, mHelper.findCloserMode(modes, 24f, null));
    }

    /**
     * A 24 Hz mode reported as 23.999998 Hz was 2399, taken for 23.976
     */
    @Test
    public void aRateReportedJustBelowIsTheSame() {
        Mode mode24 = mode(8, 23.999998f);
        List<Mode> modes = Arrays.asList(MODE_60, MODE_23_976, mode24);

        assertSame(mode24, mHelper.findCloserMode(modes, 24f, null));
        assertSame(mode24, mHelper.findCloserMode(modes, 23.999998f, null));
    }

    @Test
    public void fortyEightFpsIsPlayedAtFortyEightHz() {
        List<Mode> modes = Arrays.asList(MODE_60, MODE_48, MODE_24);

        assertSame(MODE_48, mHelper.findCloserMode(modes, 48f, null));
    }

    @Test
    public void noModeForTheRate() {
        List<Mode> modes = Arrays.asList(MODE_50);

        assertNull(mHelper.findCloserMode(modes, 24f, null));
    }

    /**
     * Of the rates that show the frames as evenly, the one the display switches to seamlessly (e.g. HDMI QMS)
     */
    @Test
    public void aSeamlessModeOfTheSameCadenceGoesFirst() {
        List<Mode> modes = Arrays.asList(MODE_60, MODE_48, MODE_24);
        Predicate<Mode> isSeamless = mode -> mode == MODE_60 || mode == MODE_24;

        assertSame(MODE_24, mHelper.findCloserMode(modes, 24f, isSeamless));
    }

    /**
     * But not one that shows them less evenly: 3:2 pulldown at 60 Hz for 24 fps, or 24 Hz for 23.976 fps
     */
    @Test
    public void aSeamlessModeOfAWorseCadenceDoesntGoFirst() {
        mHelper.setDoubleRefreshRateEnabled(false);
        Predicate<Mode> isSeamless = mode -> mode == MODE_60 || mode == MODE_24;

        assertSame(MODE_24, mHelper.findCloserMode(Arrays.asList(MODE_60, MODE_24), 24f, isSeamless));
        assertSame(MODE_23_976, mHelper.findCloserMode(Arrays.asList(MODE_60, MODE_24, MODE_23_976), 24_000f / 1_001f, isSeamless));
    }

    @Test
    public void cadenceError() {
        assertEquals(0, DisplaySyncHelper.getCadenceError(48f, 24f), 1e-6);
        assertEquals(0, DisplaySyncHelper.getCadenceError(24_000f / 1_001f, 24_000f / 1_001f), 1e-6);
        assertEquals(0.001f, DisplaySyncHelper.getCadenceError(24f, 24_000f / 1_001f), 1e-5);
        assertEquals(1 / 6f, DisplaySyncHelper.getCadenceError(60f, 24f), 1e-5); // 2.5 frames each: 3:2 pulldown
    }

    @Test
    public void sameRate() {
        assertTrue(UhdHelper.isSameRate(48_000f / 1_001f, DisplaySyncHelper.toRefreshRate(4794)));
        assertTrue(UhdHelper.isSameRate(59.94f, DisplaySyncHelper.toRefreshRate(5994)));
        assertFalse(UhdHelper.isSameRate(24f, DisplaySyncHelper.toRefreshRate(2397)));
        assertFalse(UhdHelper.isSameRate(48f, DisplaySyncHelper.toRefreshRate(4794)));
    }

    private static Mode mode(int id, float refreshRate) {
        return new Mode(id, 3840, 2160, refreshRate);
    }
}
