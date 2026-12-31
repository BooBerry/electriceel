package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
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

/**
 * The volume chosen in the player is set as a video's start sets it (see VideoStateController#restoreVolume)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class VolumeMenuTest {
    private final Video mVideo = new Video();
    private float mVolume = -1;
    private final PlaybackView mPlayer = (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(),
            new Class<?>[]{PlaybackView.class}, (proxy, method, args) -> {
                if ("setVolume".equals(method.getName())) {
                    mVolume = (Float) args[0];
                }

                Class<?> type = method.getReturnType();

                return type == boolean.class ? (Object) false : type == int.class ? (Object) 0 : type == long.class ? (Object) 0L
                        : type == float.class ? (Object) 0f : null;
            });

    @Before
    @After
    public void reset() {
        getData().setPlayerVolume(1f);
        PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).setPlayerAutoVolumeEnabled(false);
        PlaybackPresenter.instance(RuntimeEnvironment.getApplication()).setView(null);
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void aRegularVideo() {
        pick("50%");
        assertEquals(0.5f, mVolume, 0);

        pick("200%"); // over 100% is the boost's (see ExoPlayerInitializer#updateVolumeBoost)
        assertEquals(2f, mVolume, 0);
        assertEquals(2f, getData().getPlayerVolume(), 0);
    }

    @Test
    public void aShort_isHalved() {
        mVideo.isShorts = true;

        pick("100%");

        assertEquals(0.5f, mVolume, 0);
    }

    @Test
    public void theNormalizationStays() {
        PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).setPlayerAutoVolumeEnabled(true);
        mVideo.volume = 0.4f;

        pick("100%");
        assertEquals(0.4f, mVolume, 0);

        pick("50%");
        assertEquals(0.2f, mVolume, 0.001);
    }

    private void pick(String title) {
        PlaybackPresenter.instance(RuntimeEnvironment.getApplication()).setView(mPlayer); // the pitches' (see AppDialogUtil)
        VideoStateController state = new VideoStateController() {
            {
                setAltContext(RuntimeEnvironment.getApplication());
            }

            @Override
            public PlaybackView getPlayer() {
                return mPlayer;
            }

            @Override
            public Video getVideo() {
                return mVideo;
            }
        };
        PlayerUIController controller = new PlayerUIController() {
            {
                setAltContext(RuntimeEnvironment.getApplication());
            }

            @Override
            public PlaybackView getPlayer() {
                return mPlayer;
            }

            @Override
            public Video getVideo() {
                return mVideo;
            }

            @Override
            protected <T extends PlayerEventListener> T getController(Class<T> clazz) {
                return clazz == VideoStateController.class ? clazz.cast(state) : null;
            }
        };
        controller.onButtonLongClicked(R.id.action_sound_off, 0);

        for (OptionItem option : AppDialogPresenter.instance(RuntimeEnvironment.getApplication()).getCategories().get(0).options) {
            if (title.contentEquals(option.getTitle())) {
                option.onSelect(true);
                return;
            }
        }

        throw new AssertionError(title);
    }

    private static PlayerData getData() {
        return PlayerData.instance(RuntimeEnvironment.getApplication());
    }
}
