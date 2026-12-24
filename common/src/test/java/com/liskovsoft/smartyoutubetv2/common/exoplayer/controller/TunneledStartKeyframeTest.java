package com.liskovsoft.smartyoutubetv2.common.exoplayer.controller;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * A tunneled start sent to a position that isn't a resume (e.g. a timecode's) goes back to its keyframe as a tunneled resume does (see
 * ExoPlayerController#maybeResumeFromKeyframe): the keyframe told is the start's when the decoder was sent where the start's seek sent it
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class TunneledStartKeyframeTest {
    @Test
    public void aTunneledDecoderSentWhereTheStartWasIsTheStarts() {
        assertTrue(ExoPlayerController.isTunneledStartKeyframe(true, 754_000, 754_000_000));
        // The renderer's position in µs, the seek's in ms
        assertTrue(ExoPlayerController.isTunneledStartKeyframe(true, 754_000, 754_000_999));
        assertTrue(ExoPlayerController.isTunneledStartKeyframe(true, 754_000, 753_999_000));
    }

    @Test
    public void notTunneledItStaysExact() {
        assertFalse(ExoPlayerController.isTunneledStartKeyframe(false, 754_000, 754_000_000));
    }

    /**
     * No start's seek (a resume's own, one once it played, or none), a start from 0:00, or the decoder sent elsewhere (e.g. the keyframe
     * gone back to)
     */
    @Test
    public void anotherPositionIsnt() {
        assertFalse(ExoPlayerController.isTunneledStartKeyframe(true, -1, 754_000_000));
        assertFalse(ExoPlayerController.isTunneledStartKeyframe(true, 0, 0));
        assertFalse(ExoPlayerController.isTunneledStartKeyframe(true, 754_000, 751_434_000));
    }
}
