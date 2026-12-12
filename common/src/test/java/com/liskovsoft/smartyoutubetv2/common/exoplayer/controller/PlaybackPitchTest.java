package com.liskovsoft.smartyoutubetv2.common.exoplayer.controller;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;

/**
 * The pitch effect is kept when the speed is set again (as after every seek): without time stretching the pitch follows the speed,
 * the effect on top of it (see ExoPlayerController#setSpeed)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PlaybackPitchTest {
    private static final float DELTA = 0.0001f;

    @Test
    public void withoutTimeStretching_thePitchIsTheSpeedsTimesTheEffect() {
        // It was the speed alone: the effect was gone after a seek
        assertEquals(1.2f, ExoPlayerController.toPlayerPitch(1.5f, 0.8f, false), DELTA);
        assertEquals(1.5f, ExoPlayerController.toPlayerPitch(1.5f, 1.0f, false), DELTA);
    }

    @Test
    public void withTimeStretching_thePitchIsTheEffect() {
        assertEquals(0.8f, ExoPlayerController.toPlayerPitch(1.5f, 0.8f, true), DELTA);
        assertEquals(1.0f, ExoPlayerController.toPlayerPitch(2.0f, 1.0f, true), DELTA);
    }

    /**
     * The pitch menu marks the effect chosen, not the player's pitch the speed is part of
     */
    @Test
    public void theEffectIsReadBackFromThePlayersPitch() {
        for (float speed : new float[] {0.25f, 1.0f, 1.5f, 4.0f}) {
            for (float effect : new float[] {0.5f, 0.8f, 1.0f, 1.75f}) {
                for (boolean isTimeStretching : new boolean[] {false, true}) {
                    float playerPitch = ExoPlayerController.toPlayerPitch(speed, effect, isTimeStretching);
                    assertEquals(effect, ExoPlayerController.toPitchEffect(speed, playerPitch, isTimeStretching), DELTA);
                }
            }
        }
    }
}
