package com.liskovsoft.smartyoutubetv2.common.exoplayer.controller;

import com.google.android.exoplayer2.ExoPlayerFactory;
import com.google.android.exoplayer2.SimpleExoPlayer;
import com.google.android.exoplayer2.source.MediaSource;
import com.google.android.exoplayer2.source.SilenceMediaSource;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.StartBuffer;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.lang.reflect.Proxy;

import static org.junit.Assert.assertEquals;

/**
 * Buffer before playback is a video's: a live stream, a Short and a card's preview start as soon as they can
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class StartBufferVideoTest {
    private final Video mVideo = new Video(); // the controller holds it weakly
    private ExoPlayerController mController;
    private int mSavedEngine;

    @Before
    public void setUp() {
        // Cronet can't load under Robolectric
        mSavedEngine = getTweaks().getPlayerDataSource();
        getTweaks().setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP);
        getTweaks().setStartBufferMs(10_000);
        mController = new ExoPlayerController(RuntimeEnvironment.getApplication(), (PlayerEventListener) Proxy.newProxyInstance(
                PlayerEventListener.class.getClassLoader(), new Class<?>[] {PlayerEventListener.class}, (proxy, method, args) ->
                method.getReturnType() == boolean.class ? false : null));
        mController.setVideo(mVideo);
    }

    @After
    public void tearDown() {
        getTweaks().setStartBufferMs(0);
        getTweaks().setPlayerDataSource(mSavedEngine);
    }

    @Test
    public void aVideosIsTheOneChosen() {
        assertEquals(10_000, mController.getStartBufferMs());
    }

    @Test
    public void notALiveStreams() {
        mVideo.isLive = true;

        assertEquals(0, mController.getStartBufferMs());
    }

    @Test
    public void notAShorts() {
        mVideo.isShorts = true;

        assertEquals(0, mController.getStartBufferMs());
    }

    @Test
    public void notACardsPreviews() {
        mController.setEmbed(true);

        assertEquals(0, mController.getStartBufferMs());
    }

    @Test
    public void toldAsAVideoIsOpened() {
        SimpleExoPlayer player = ExoPlayerFactory.newSimpleInstance(RuntimeEnvironment.getApplication());

        try {
            mController.setPlayer(player);
            open();
            assertEquals(10_000_000L, (long) ReflectionHelpers.getStaticField(StartBuffer.class, "sVideoUs"));

            mVideo.isLive = true;
            open();
            assertEquals(0L, (long) ReflectionHelpers.getStaticField(StartBuffer.class, "sVideoUs"));
        } finally {
            StartBuffer.onVideo(0);
            player.release();
        }
    }

    private void open() {
        ReflectionHelpers.callInstanceMethod(mController, "openMediaSource",
                ClassParameter.from(MediaSource.class, new SilenceMediaSource(1_000_000)));
    }

    private static PlayerTweaksData getTweaks() {
        return PlayerTweaksData.instance(RuntimeEnvironment.getApplication());
    }
}
