package com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.renderer;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Of a 60 fps AVC video made as YouTube's: two frames nothing refers to between reference ones, which come to the decoder first
 */
public class AvcFrameThinnerTest {
    private static final float FPS = 60;
    /**
     * Frames shown a second at 2x of 60 fps: every other one
     */
    private static final int REFRESH = 60;

    @Test
    public void aFrameNothingRefersToIsToldByItsSlice() {
        // Its SEI first (type 6), then a slice with nal_ref_idc 0
        assertTrue(AvcFrameThinner.isNonReference(data(0, 0, 0, 1, 0x06, 0x05, 0xFF, 0, 0, 1, 0x01, 0x9A)));
        // nal_ref_idc 2, then 3 of an IDR one
        assertFalse(AvcFrameThinner.isNonReference(data(0, 0, 0, 1, 0x41, 0x9A)));
        assertFalse(AvcFrameThinner.isNonReference(data(0, 0, 0, 1, 0x67, 0x64, 0, 0, 0, 1, 0x68, 0xEB, 0, 0, 1, 0x65, 0x88)));
        // No start code, no slice: not told, so not one
        assertFalse(AvcFrameThinner.isNonReference(data(0, 0, 0, 5, 0x01, 0x9A)));
        assertFalse(AvcFrameThinner.isNonReference(data(0, 0, 0, 1, 0x06, 0x05)));
        assertFalse(AvcFrameThinner.isNonReference(data()));
        // Past its position is of the sample before
        ByteBuffer data = data(0, 0, 1, 0x01, 0x9A);
        data.position(3);
        assertFalse(AvcFrameThinner.isNonReference(data));
    }

    @Test
    public void referenceFramesAreNeverLeftOut() {
        AvcFrameThinner thinner = new AvcFrameThinner();

        for (int i = 0; i < 600; i++) {
            assertFalse(thinner.shouldDrop(timeOf(i), true, FPS, 4, 45));
        }

        assertEquals(1, thinner.getKeptShare(), 0);
    }

    /**
     * One between two known ones too, which comes after them (a B-frame others are decoded from)
     */
    @Test
    public void aReferenceFrameBetweenTwoOthersIsKept() {
        AvcFrameThinner thinner = new AvcFrameThinner();

        for (int i = 0; i < 800; i += 8) {
            thinner.shouldDrop(timeOf(i + 8), true, FPS, 4, 45);

            for (int j = 1; j < 8; j++) {
                assertFalse(thinner.shouldDrop(timeOf(i + j), true, FPS, 4, 45));
            }
        }
    }

    @Test
    public void asManyFramesAreDecodedAsTheTarget() {
        assertEquals(60, decodedRate(1.25f, 60), 1.5);
        assertEquals(60, decodedRate(1.5f, 60), 1.5);
        assertEquals(60, decodedRate(2, 60), 1.5);
        assertEquals(45, decodedRate(1.5f, 45), 1.5);
        assertEquals(45, decodedRate(2, 45), 1.5);
        // The reference frames alone are 60
        assertEquals(60, decodedRate(3, 45), 1.5);
    }

    /**
     * Evenly spaced: at 1.5x and 60 a second two of three frames, never two left out in a row
     */
    @Test
    public void theFramesKeptAreEvenlySpaced() {
        List<Integer> kept = keptOf(1_200, 1.5f, REFRESH);
        int widest = 0;

        for (int i = 1; i < kept.size(); i++) {
            widest = Math.max(widest, kept.get(i) - kept.get(i - 1));
        }

        assertEquals(2, widest);
    }

    /**
     * Five frames between, one of them fits: the middle one
     */
    @Test
    public void theFrameKeptIsInTheMiddle() {
        AvcFrameThinner thinner = new AvcFrameThinner();
        thinner.shouldDrop(timeOf(0), true, FPS, 2, 40);
        thinner.shouldDrop(timeOf(6), true, FPS, 2, 40);
        List<Integer> kept = new ArrayList<>();

        for (int i = 1; i < 6; i++) {
            if (!thinner.shouldDrop(timeOf(i), false, FPS, 2, 40)) {
                kept.add(i);
            }
        }

        assertEquals(Arrays.asList(3), kept);
    }

    /**
     * After a seek the frames before aren't its: none is left out till two reference frames are known
     */
    @Test
    public void aFrameNotBetweenTwoKnownOnesIsKept() {
        AvcFrameThinner thinner = new AvcFrameThinner();
        assertFalse(thinner.shouldDrop(timeOf(1), false, FPS, 2, 45));
        thinner.shouldDrop(timeOf(0), true, FPS, 2, 45);
        assertFalse(thinner.shouldDrop(timeOf(1), false, FPS, 2, 45));
        thinner.shouldDrop(timeOf(3), true, FPS, 2, 45);
        assertTrue(thinner.shouldDrop(timeOf(1), false, FPS, 2, 45));

        thinner.reset();
        assertFalse(thinner.shouldDrop(timeOf(1), false, FPS, 2, 45));
    }

    /**
     * Back to an earlier place with no reset
     */
    @Test
    public void anEarlierPlaceStartsOver() {
        AvcFrameThinner thinner = new AvcFrameThinner();
        thinner.shouldDrop(timeOf(6_000), true, FPS, 2, 45);
        thinner.shouldDrop(timeOf(6_003), true, FPS, 2, 45);
        thinner.shouldDrop(timeOf(0), true, FPS, 2, 45);
        assertFalse(thinner.shouldDrop(timeOf(1), false, FPS, 2, 45));
        thinner.shouldDrop(timeOf(3), true, FPS, 2, 45);
        assertTrue(thinner.shouldDrop(timeOf(1), false, FPS, 2, 45));
    }

    private static float decodedRate(float speed, int target) {
        int frames = 3_000;

        return keptOf(frames, speed, target).size() * FPS * speed / frames;
    }

    /**
     * The numbers of the frames kept, in the order they're shown
     */
    private static List<Integer> keptOf(int frames, float speed, int target) {
        AvcFrameThinner thinner = new AvcFrameThinner();
        TreeSet<Integer> kept = new TreeSet<>();
        add(thinner, kept, 0, true, speed, target);

        for (int i = 3; i < frames; i += 3) {
            add(thinner, kept, i, true, speed, target);
            add(thinner, kept, i - 2, false, speed, target);
            add(thinner, kept, i - 1, false, speed, target);
        }

        return new ArrayList<>(kept);
    }

    private static void add(AvcFrameThinner thinner, TreeSet<Integer> kept, int frame, boolean isReference, float speed, int target) {
        if (!thinner.shouldDrop(timeOf(frame), isReference, FPS, speed, target)) {
            kept.add(frame);
        }
    }

    private static long timeOf(int frame) {
        return Math.round(frame * 1_000_000d / FPS);
    }

    /**
     * As a sample's: written up to its position, with room after it
     */
    private static ByteBuffer data(int... bytes) {
        ByteBuffer data = ByteBuffer.allocateDirect(bytes.length + 8);

        for (int value : bytes) {
            data.put((byte) value);
        }

        return data;
    }
}
