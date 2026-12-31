package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.audio.SonicAudioProcessor;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;

import static org.junit.Assert.assertEquals;

/**
 * A loud low tone keeps its pitch at another speed (see Sonic#findPitchPeriodInRange)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SonicLowTonesTest {
    private static final double TONE_HZ = 73;

    @Test
    public void keepsItsPitch() throws Exception {
        for (int sampleRate : new int[] {44_100, 48_000}) {
            for (int channels = 1; channels <= 2; channels++) {
                for (float speed : new float[] {1.25f, 1.5f, 2f}) {
                    assertEquals(sampleRate + " Hz, " + channels + "ch, " + speed + "x", TONE_HZ, play(sampleRate, channels, speed), 0.5);
                }
            }
        }
    }

    /**
     * @return the loudest frequency of the left channel, played at the speed
     */
    private static double play(int sampleRate, int channels, float speed) throws Exception {
        SonicAudioProcessor processor = new SonicAudioProcessor();
        processor.setSpeed(speed);
        processor.setPitch(1f);
        processor.configure(sampleRate, channels, C.ENCODING_PCM_16BIT);
        processor.flush();

        short[] left = new short[sampleRate * 4];
        int count = 0;
        int position = 0;
        int chunk = 0;

        while (position < sampleRate * 4) {
            int frames = Math.min(chunk++ % 2 == 0 ? 960 : 517, sampleRate * 4 - position);
            ByteBuffer input = ByteBuffer.allocateDirect(frames * channels * 2).order(ByteOrder.nativeOrder());

            for (int i = 0; i < frames; i++, position++) {
                for (int channel = 0; channel < channels; channel++) {
                    input.putShort((short) (29_000 * Math.sin(2 * Math.PI * TONE_HZ * position / sampleRate)));
                }
            }

            input.flip();
            processor.queueInput(input);
            count = read(processor, channels, left, count);
        }

        processor.queueEndOfStream();
        count = read(processor, channels, left, count);

        return getLoudest(left, sampleRate / 10, count - sampleRate / 10, sampleRate);
    }

    private static int read(SonicAudioProcessor processor, int channels, short[] left, int count) {
        for (ByteBuffer output = processor.getOutput(); output.hasRemaining(); output = processor.getOutput()) {
            ShortBuffer samples = output.asShortBuffer();

            for (int i = 0; i < samples.limit(); i += channels) {
                left[count++] = samples.get(i);
            }

            output.position(output.limit());
        }

        return count;
    }

    private static double getLoudest(short[] samples, int from, int to, int sampleRate) {
        double loudest = 0;
        double loudestPower = -1;

        for (double hz = TONE_HZ - 8; hz <= TONE_HZ + 8; hz += 0.1) {
            double real = 0;
            double imaginary = 0;

            for (int i = from; i < to; i += 16) {
                double sample = samples[i] * (0.5 - 0.5 * Math.cos(2 * Math.PI * (i - from) / (to - from)));
                real += sample * Math.cos(2 * Math.PI * hz * i / sampleRate);
                imaginary += sample * Math.sin(2 * Math.PI * hz * i / sampleRate);
            }

            double power = real * real + imaginary * imaginary;

            if (power > loudestPower) {
                loudestPower = power;
                loudest = hz;
            }
        }

        return loudest;
    }
}
