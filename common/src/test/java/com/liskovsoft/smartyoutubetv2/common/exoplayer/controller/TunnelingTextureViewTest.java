package com.liskovsoft.smartyoutubetv2.common.exoplayer.controller;

import android.content.Context;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.trackselection.DefaultTrackSelector;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.TunnelingFallback;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.lang.reflect.Proxy;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/**
 * A tunneled decoder shows its frames on a SurfaceView only: the video in a TextureView (the mirror, a rotation, the "Ambilight ratio
 * fix" setting) isn't tunneled, with the setting on. The surface the player is made for says it (see ExoPlayerController#setTextureView),
 * not the settings: a rotation back to 0 keeps the TextureView, and the embed player ignores the mirror.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class TunnelingTextureViewTest {
    @Before
    public void setUp() {
        reset();
        getTweaks().setTunneledPlaybackEnabled(true);
        TunnelingFallback.reset(getContext());
    }

    @After
    public void tearDown() {
        reset();
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void surfaceView_isTunneled() {
        assertNotEquals(C.AUDIO_SESSION_ID_UNSET, tunnelingSessionId(false));
    }

    @Test
    public void textureView_isntTunneled() {
        assertEquals(C.AUDIO_SESSION_ID_UNSET, tunnelingSessionId(true));
    }

    @Test
    public void textureViewNeeded() {
        assertFalse(getData().isTextureViewNeeded());

        getData().setVideoFlipEnabled(true);
        assertTrue(getData().isTextureViewNeeded());
        getData().setVideoFlipEnabled(false);

        getData().setRotationAngle(270);
        assertTrue(getData().isTextureViewNeeded());
        getData().setRotationAngle(0);

        getTweaks().setTextureViewEnabled(true);
        assertTrue(getData().isTextureViewNeeded());
    }

    private static int tunnelingSessionId(boolean isTextureView) {
        ExoPlayerController controller = new ExoPlayerController(getContext(), listener());
        DefaultTrackSelector trackSelector = new DefaultTrackSelector();

        controller.setTextureView(isTextureView);
        controller.setTrackSelector(trackSelector);

        return trackSelector.getParameters().tunnelingAudioSessionId;
    }

    private static void reset() {
        getTweaks().setTunneledPlaybackEnabled(false);
        getTweaks().setTextureViewEnabled(false);
        getData().setVideoFlipEnabled(false);
        getData().setRotationAngle(0);
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }

    private static PlayerData getData() {
        return PlayerData.instance(getContext());
    }

    private static PlayerTweaksData getTweaks() {
        return PlayerTweaksData.instance(getContext());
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
}
