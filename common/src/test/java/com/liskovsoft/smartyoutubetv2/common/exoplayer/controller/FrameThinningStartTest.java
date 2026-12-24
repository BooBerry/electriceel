package com.liskovsoft.smartyoutubetv2.common.exoplayer.controller;

import com.google.android.exoplayer2.ExoPlayerFactory;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.SimpleExoPlayer;
import com.google.android.exoplayer2.util.MimeTypes;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlaybackHealth;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlaybackSpeed;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.FrameThinning;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;

import static org.junit.Assert.assertEquals;

/**
 * The Sansui's AVC 1080p50 at 1.5x dropped 9-19 % of its frames, under what a failure takes (25 %): it got no fix. Fewer of its frames are
 * decoded, with no failure, where the screen gets fewer than 50 new pictures a second.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class FrameThinningStartTest {
    private final PlaybackHealth.Sample mSample = new PlaybackHealth.Sample();
    private ExoPlayerController mController;
    private SimpleExoPlayer mPlayer;
    private PlaybackHealth mHealth;

    @Before
    public void setUp() throws Exception {
        FrameThinning.onNewVideo();
        // Told nothing here
        PlayerEventListener listener = (PlayerEventListener) Proxy.newProxyInstance(PlayerEventListener.class.getClassLoader(),
                new Class<?>[]{PlayerEventListener.class}, (proxy, method, args) -> null);
        mController = new ExoPlayerController(RuntimeEnvironment.getApplication(), listener);
        mPlayer = ExoPlayerFactory.newSimpleInstance(RuntimeEnvironment.getApplication());
        getField(ExoPlayerController.class, "mPlayer").set(mController, mPlayer);
        mHealth = (PlaybackHealth) getField(ExoPlayerController.class, "mHealth").get(mController);
        play(MimeTypes.VIDEO_H264, "avc1.64002a", 1.5f);
        mSample.nowMs = 100_000;
        mSample.attempt = 1;
        mSample.videoId = "EOIkoWmVRBs";
        mSample.isPlaying = true;
        mSample.hasVideo = true;
        mSample.isVideoRendered = true;
        mSample.renderedFrames = 0;
        mSample.droppedFrames = 0;
        mSample.newPictures = 0;
        mSample.refreshRate = 60;
    }

    @After
    public void tearDown() {
        mPlayer.release();
        PlaybackSpeed.onChanged(1f);
        FrameThinning.onNewVideo();
    }

    @Test
    public void aTenthOfTheFramesDroppedThinsThem() {
        drop(12, 33, 4, 24);
        assertEquals(60, FrameThinning.getTarget());

        // Its catch-up first, then what it drops still. With 44 new pictures a second or more, thinned to 45 it would have fewer.
        drop(4, 30, 0, 24);
        drop(12, 27, 4, 23);
        assertEquals(60, FrameThinning.getTarget());
        drop(24, 27, 4, 20);
        assertEquals(45, FrameThinning.getTarget());
    }

    /**
     * The Fire TV Stick 4K: its screen gets 50 or more a second whatever is dropped
     */
    @Test
    public void framesDroppedThatTheScreenDoesntMissDont() {
        drop(12, 33, 4, 26);
        assertEquals(0, FrameThinning.getTarget());

        // Not known
        mSample.refreshRate = -1;
        mSample.newPictures = -1;
        drop(12, 33, 4, 0);
        assertEquals(0, FrameThinning.getTarget());
    }

    @Test
    public void aFewFramesDroppedDont() {
        drop(20, 37, 1, 20);
        assertEquals(0, FrameThinning.getTarget());
    }

    @Test
    public void anotherCodecOrTheNormalSpeedIsntThinned() throws Exception {
        play(MimeTypes.VIDEO_VP9, "vp9", 1.5f);
        drop(12, 33, 4, 20);
        assertEquals(0, FrameThinning.getTarget());

        play(MimeTypes.VIDEO_H264, "avc1.64002a", 1f);
        drop(12, 22, 4, 20);
        assertEquals(0, FrameThinning.getTarget());
    }

    /**
     * A sample 1.2 s late: the main thread was held, and the drops are its catch-up
     */
    @Test
    public void framesDroppedAtAHoldDont() {
        drop(2, 37, 0, 30);
        mSample.tickLateMs = 1_200;
        drop(1, 20, 60, 10);
        mSample.tickLateMs = 0;
        drop(3, 37, 0, 20);
        assertEquals(0, FrameThinning.getTarget());
    }

    private void play(String mimeType, String codecs, float speed) throws Exception {
        PlaybackSpeed.onChanged(speed);
        getField(SimpleExoPlayer.class, "videoFormat").set(mPlayer, Format.createVideoSampleFormat("299", mimeType, codecs, Format.NO_VALUE,
                Format.NO_VALUE, 1920, 1080, 50, null, null));
    }

    /**
     * Half-seconds played, with the frames rendered and dropped, and the new pictures the screen got, in each
     */
    private void drop(int samples, int rendered, int dropped, int newPictures) {
        for (int i = 0; i < samples; i++) {
            mSample.nowMs += 500;
            mSample.positionMs += 750;
            mSample.renderedFrames += rendered;
            mSample.droppedFrames += dropped;
            mSample.newPictures += newPictures;
            mHealth.onSample(mSample);
            mController.maybeThinFrames(mSample);
        }
    }

    private static Field getField(Class<?> type, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);

        return field;
    }
}
