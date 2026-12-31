package com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.renderer;

import com.google.android.exoplayer2.audio.AudioCapabilities;
import com.google.android.exoplayer2.audio.AudioProcessor;
import com.google.android.exoplayer2.audio.DefaultAudioSink;
import com.google.android.exoplayer2.mediacodec.MediaCodecSelector;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.assertEquals;

/**
 * A delay over 35 minutes was the opposite one: its microseconds didn't fit an int
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class AudioDelayRangeTest {
    @Test
    public void keepsItsSign() {
        DelayMediaCodecAudioRenderer renderer = new DelayMediaCodecAudioRenderer(RuntimeEnvironment.getApplication(), MediaCodecSelector.DEFAULT,
                null, false, false, null, null, new DefaultAudioSink(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES, new AudioProcessor[0]));

        for (int delayMs : new int[] {250, -250, 2_147_483, -2_147_483, 2_147_484, -2_147_484}) {
            renderer.setAudioDelayMs(delayMs);
            assertEquals(delayMs, renderer.getAudioDelayMs());
        }
    }

    /**
     * Saved or imported before the limit
     */
    @Test
    public void restoredOutOfRange_isNone() {
        PlayerData data = PlayerData.instance(RuntimeEnvironment.getApplication());

        try {
            assertEquals(1_500, restore(data, 1_500));
            assertEquals(0, restore(data, 2_148_000));
            assertEquals(0, restore(data, Integer.MIN_VALUE));
        } finally {
            data.setAudioDelayMs(0);
        }
    }

    private static int restore(PlayerData data, int delayMs) {
        data.setAudioDelayMs(delayMs);
        ReflectionHelpers.callInstanceMethod(data, "persistStateInt");
        ReflectionHelpers.callInstanceMethod(data, "restoreState");
        return data.getAudioDelayMs();
    }
}
