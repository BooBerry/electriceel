package com.liskovsoft.smartyoutubetv2.common.exoplayer.controller;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.ExoPlaybackException;
import com.google.android.exoplayer2.ExoPlayerFactory;
import com.google.android.exoplayer2.SimpleExoPlayer;
import com.google.android.exoplayer2.mediacodec.MediaCodecSelector;
import com.google.android.exoplayer2.video.VideoFrameRateHint;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.renderer.DebugInfoMediaCodecVideoRenderer;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.lang.reflect.Proxy;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * The surface's frame rate hint is sent to the playback thread once a change: the same hint again (e.g. the AFR applied again) isn't
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class FrameRateHintSendTest {
    private static final int SEAMLESS = VideoFrameRateHint.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS;
    private final AtomicInteger mHints = new AtomicInteger();
    private final CountDownLatch mSynced = new CountDownLatch(1);
    private SimpleExoPlayer mPlayer;

    @After
    public void tearDown() {
        if (mPlayer != null) {
            mPlayer.release();
        }
    }

    @Test(timeout = 10_000)
    public void theSameHintAgainIsntSent() throws Exception {
        ExoPlayerController controller = new ExoPlayerController(RuntimeEnvironment.getApplication(), listener());
        mPlayer = ExoPlayerFactory.newSimpleInstance(RuntimeEnvironment.getApplication());
        controller.setPlayer(mPlayer);
        CountingRenderer renderer = new CountingRenderer();
        controller.setVideoRenderer(renderer);

        controller.setVideoFrameRateHint(VideoFrameRateHint.ofRate(24f, SEAMLESS));
        controller.setVideoFrameRateHint(VideoFrameRateHint.ofRate(24f, SEAMLESS));
        controller.setVideoFrameRateHint(VideoFrameRateHint.ofRate(25f, SEAMLESS));
        // Messages to one target arrive in order: this one after the hints
        mPlayer.createMessage(renderer).setType(C.MSG_CUSTOM_BASE).send();

        assertTrue(mSynced.await(5, TimeUnit.SECONDS));
        assertEquals(2, mHints.get());
    }

    private static PlayerEventListener listener() {
        return (PlayerEventListener) Proxy.newProxyInstance(PlayerEventListener.class.getClassLoader(),
                new Class<?>[]{PlayerEventListener.class}, (proxy, method, args) -> {
                    Class<?> type = method.getReturnType();
                    if (type == boolean.class) {
                        return false;
                    } else if (type == int.class) {
                        return 0;
                    } else if (type == long.class) {
                        return 0L;
                    } else if (type == float.class) {
                        return 0f;
                    }
                    return null;
                });
    }

    private class CountingRenderer extends DebugInfoMediaCodecVideoRenderer {
        CountingRenderer() {
            super(RuntimeEnvironment.getApplication(), MediaCodecSelector.DEFAULT, 0, null, false, false, null, null, 0);
        }

        @Override
        public void handleMessage(int messageType, Object message) throws ExoPlaybackException {
            if (messageType == C.MSG_SET_VIDEO_FRAME_RATE_HINT) {
                mHints.incrementAndGet();
            } else if (messageType == C.MSG_CUSTOM_BASE) {
                mSynced.countDown();
                return;
            }

            super.handleMessage(messageType, message);
        }
    }
}
