package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import android.content.Context;
import android.os.Looper;

import android.view.KeyEvent;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.misc.PlayerKeyTranslator;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlaybackRules;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.util.ReflectionHelpers;

import java.lang.reflect.Proxy;
import java.time.Duration;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * The one-time sleep timer: paused after its minutes or at the end of the video, with the volume faded out and back
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
@LooperMode(LooperMode.Mode.PAUSED)
public class SleepTimerControllerTest {
    private static final int MINUTE = 60;
    private final Video mVideo = new Video();
    private final VideoStateController mStates = new VideoStateController() {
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
            return clazz == SleepTimerController.class ? clazz.cast(mTimer) : null;
        }

        @Override
        void allowSleep(boolean allow) {
            mIsSleepAllowed = allow;
        }
    };
    private final SleepTimerController mTimer = new SleepTimerController() {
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
            return clazz == VideoStateController.class ? clazz.cast(mStates) : null;
        }
    };
    private float mVolume = 0.8f;
    private float mVolumeAtPause = -1;
    private boolean mIsPlaying = true;
    private boolean mIsEmbed;
    private boolean mIsSleepAllowed;
    private long mPositionMs;
    private float mSpeed = 1;
    private String mTitle;
    private final PlaybackView mPlayer = (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(),
            new Class<?>[]{PlaybackView.class}, (proxy, method, args) -> {
                switch (method.getName()) {
                    case "getVolume":
                        return mVolume;
                    case "setVolume":
                        mVolume = (Float) args[0];
                        return null;
                    case "getPlayWhenReady":
                        return mIsPlaying;
                    case "setPlayWhenReady":
                        mIsPlaying = (Boolean) args[0];
                        mVolumeAtPause = mVolume;
                        return null;
                    case "setTitle":
                        mTitle = (String) args[0];
                        return null;
                    case "setVideo":
                        mTitle = null;
                        return null;
                    case "isEngineInitialized":
                        return true;
                    case "isEmbed":
                        return mIsEmbed;
                    case "containsMedia":
                        return true;
                    case "getPositionMs":
                        return mPositionMs;
                    case "getDurationMs":
                        return 600_000L;
                    case "getSpeed":
                        return mSpeed;
                }

                Class<?> type = method.getReturnType();

                return type == boolean.class ? (Object) false : type == int.class ? (Object) 0 : type == long.class ? (Object) 0L
                        : type == float.class ? (Object) 0f : null;
            });

    @After
    public void tearDown() {
        mTimer.setOption(SleepTimerController.OFF);
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void pausedAfterItsMinutes_whateverIsPressed() {
        mTimer.setOption(15);
        pass(14 * MINUTE);
        mTimer.onKeyDown(0);
        assertEquals(0.8f, mVolume, 0);
        pass(29);
        assertEquals(0.8f, mVolume, 0);

        pass(16); // halfway
        assertEquals(0.2f, mVolume, 0.03f);
        assertTrue(mIsPlaying);

        pass(16);
        assertFalse(mIsPlaying);
        assertEquals("silent when paused", 0, mVolumeAtPause, 0.01f);
        assertEquals("back for the next play", 0.8f, mVolume, 0);
        assertEquals("Sleep timer (15 minutes)", mTitle);
        assertTrue(mIsSleepAllowed);
        assertEquals(SleepTimerController.OFF, mTimer.getOption());

        mTimer.onKeyDown(0);
        assertNull(mTitle);

        // Once
        mIsPlaying = true;
        pass(20 * MINUTE);
        assertTrue(mIsPlaying);
    }

    @Test
    public void aKeyWhileItFades_turnsItOff() {
        mTimer.setOption(15);
        pass(15 * MINUTE - 10);
        assertTrue(mVolume < 0.2f);

        mTimer.onKeyDown(0);

        assertEquals(0.8f, mVolume, 0);
        assertEquals(SleepTimerController.OFF, mTimer.getOption());
        pass(MINUTE);
        assertTrue(mIsPlaying);
    }

    /**
     * Night mode's limit, of every volume the player is set to (the phone's and the keys' where the device's own is fixed), and looked
     * at again each minute: a lower one of this video only stays
     */
    @Test
    public void nightVolumeLimit() {
        Context context = RuntimeEnvironment.getApplication();
        PlaybackRules rules = PlaybackRules.instance(context);
        ReflectionHelpers.setStaticField(Utils.class, "sGlobalVolumeFixed", true);

        try {
            mStates.restoreVolume();
            Utils.setVolume(context, mPlayer, 90);
            assertEquals(0.9f, mVolume, 0);
            assertEquals(90, Utils.getVolumeSet(context, mPlayer, 90));

            rules.setNightStart(0);
            rules.setNightEnd(0);
            rules.setNightVolumeLimit(50);
            rules.setNightEnabled(true);
            mStates.restoreVolume();
            assertEquals(0.5f, mVolume, 0);
            Utils.setVolume(context, mPlayer, 90);
            assertEquals(0.5f, mVolume, 0);
            assertEquals("told the phone", 50, Utils.getVolumeSet(context, mPlayer, 90));

            setLimit(rules, 30);
            assertEquals(0.3f, mVolume, 0);
            setLimit(rules, 70);
            assertEquals(0.7f, mVolume, 0);

            Utils.setVolume(context, mPlayer, 40);
            setLimit(rules, 60);
            assertEquals("lower already", 0.4f, mVolume, 0);
            setLimit(rules, 30);
            assertEquals(0.3f, mVolume, 0);
            setLimit(rules, PlaybackRules.NO_VOLUME_LIMIT);
            assertEquals(1, mVolume, 0);

            // While the sleep timer fades
            mTimer.setOption(15);
            pass(15 * MINUTE - 10);
            setLimit(rules, 50);
            assertTrue(mVolume < 0.1f);
            pass(11);
            assertEquals(0.5f, mVolume, 0);
        } finally {
            rules.setNightEnabled(false);
            rules.setNightVolumeLimit(50);
            ReflectionHelpers.setStaticField(Utils.class, "sGlobalVolumeFixed", null);
        }
    }

    /**
     * The phone's volume, where the device's own is fixed
     */
    @Test
    public void thePhonesVolumeWhileItFades() {
        ReflectionHelpers.setStaticField(Utils.class, "sGlobalVolumeFixed", true);

        try {
            for (int muted : new int[] {0, 5}) {
                fadeHalf();
                fromPhone(muted, false);
                assertEquals(muted / 100f, mVolume, 0);
                pass(1);
                assertTrue(mVolume <= muted / 100f);
                pass(20);
                assertFalse(mIsPlaying);
                assertEquals("after it", muted / 100f, mVolume, 0);
            }

            // Of a slider, one step after the other
            fadeHalf();
            fromPhone(Math.round(mVolume * 100) - 5, true);
            float lowered = mVolume;
            pass(1);
            assertTrue(mVolume < lowered && mVolume > lowered / 2);
            fromPhone(0, true);
            pass(1);
            assertEquals(0, mVolume, 0);

            // Louder: the user is there
            fadeHalf();
            fromPhone(60, false);
            assertEquals(0.6f, mVolume, 0);
            assertEquals(SleepTimerController.OFF, mTimer.getOption());
            pass(MINUTE);
            assertEquals(0.6f, mVolume, 0);
            assertTrue(mIsPlaying);

            fadeHalf();
            fromPhone(Math.round(mVolume * 100) + 5, true);
            assertEquals("of the full volume", 0.85f, mVolume, 0.01f);
            assertTrue(mIsPlaying);

            // The end of the video
            mVolume = 0.8f;
            mPositionMs = 585_000;
            mTimer.setOption(SleepTimerController.END_OF_VIDEO);
            assertEquals(0.2f, mVolume, 0.01f);
            fromPhone(0, false);
            mPositionMs = 590_000;
            pass(1);
            assertEquals(0, mVolume, 0);
            mPositionMs = 100_000; // sought back
            pass(1);
            assertEquals(0, mVolume, 0);

            mTimer.setOption(SleepTimerController.OFF);
            mVolume = 0.8f;
            mPositionMs = 585_000;
            mTimer.setOption(SleepTimerController.END_OF_VIDEO);
            fromPhone(10, false);
            mPositionMs = 573_000; // sought back, still in the fade
            pass(1);
            assertEquals("not louder", 0.1f, mVolume, 0);
        } finally {
            ReflectionHelpers.setStaticField(Utils.class, "sGlobalVolumeFixed", null);
        }
    }

    /**
     * A key remapped to an action (the volume) is taken before the player gets it
     */
    @Test
    public void aRemappedKeyWhileItFades_turnsItOff() {
        PlaybackPresenter presenter = PlaybackPresenter.instance(RuntimeEnvironment.getApplication());
        presenter.setView(mPlayer);
        SleepTimerController timer = presenter.getController(SleepTimerController.class);

        try {
            timer.setOption(15);
            pass(15 * MINUTE - 15);
            assertEquals(0.2f, mVolume, 0.03f);

            float[] atAction = {0};
            PlayerKeyTranslator translator = new PlayerKeyTranslator(RuntimeEnvironment.getApplication()) {
                @Override
                protected void initActionMapping() {
                    getActionMapping().put(KeyEvent.KEYCODE_CHANNEL_DOWN, new KeyAction(0, () -> atAction[0] = mVolume));
                }
            };
            translator.apply();
            translator.translate(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN));

            assertEquals("the action starts from it", 0.8f, atAction[0], 0);
            assertEquals(SleepTimerController.OFF, timer.getOption());
            assertEquals(0.8f, mVolume, 0);
        } finally {
            timer.setOption(SleepTimerController.OFF);
            presenter.setView(null);
        }
    }

    /**
     * The same video loaded again (e.g. after a network loss) keeps what the phone set, another one doesn't
     */
    @Test
    public void thePhonesVolumeThroughAReload() {
        ReflectionHelpers.setStaticField(Utils.class, "sGlobalVolumeFixed", true);
        mVideo.videoId = "video";

        try {
            mStates.onVideoLoaded(mVideo);
            assertEquals(1, mVolume, 0);

            for (int volume : new int[] {0, 5}) {
                // No timer
                Utils.setVolume(RuntimeEnvironment.getApplication(), mPlayer, volume);
                reload(false);
                assertEquals(volume / 100f, mVolume, 0);
                reload(true);
                assertEquals(volume / 100f, mVolume, 0);
                reload(true);
                assertEquals(volume / 100f, mVolume, 0);

                // While it fades
                for (boolean isNewPlayer : new boolean[] {false, true}) {
                    mStates.restoreVolume();
                    assertEquals(1, mVolume, 0);
                    mIsPlaying = true;
                    mTimer.setOption(15);
                    pass(15 * MINUTE - 15);
                    fromPhone(volume, false);
                    pass(1);
                    float faded = mVolume;
                    reload(isNewPlayer);
                    assertEquals(faded, mVolume, 0.0001f);
                    pass(1);
                    assertTrue(mVolume <= faded);
                    pass(20);
                    assertFalse(mIsPlaying);
                    assertEquals("after it", volume / 100f, mVolume, 0);
                }
            }

            // Muted while it's loading
            mStates.restoreVolume();
            mStates.onNewVideo(mVideo);
            Utils.setVolume(RuntimeEnvironment.getApplication(), mPlayer, 0);
            mStates.onVideoLoaded(mVideo);
            assertEquals(0, mVolume, 0);

            // Turned up again
            Utils.setVolume(RuntimeEnvironment.getApplication(), mPlayer, 100);
            reload(true);
            assertEquals(1, mVolume, 0);

            // Another video, and this one opened again after the player closed
            Utils.setVolume(RuntimeEnvironment.getApplication(), mPlayer, 0);
            Video next = new Video();
            next.videoId = "next";
            mStates.onNewVideo(next);
            mStates.onVideoLoaded(next);
            assertEquals(1, mVolume, 0);

            Utils.setVolume(RuntimeEnvironment.getApplication(), mPlayer, 0);
            mStates.onEngineReleased();
            mStates.onFinish();
            mVolume = 1;
            mStates.onNewVideo(mVideo);
            mStates.onVideoLoaded(mVideo);
            assertEquals(1, mVolume, 0);

            // Night mode's limit
            PlaybackRules rules = PlaybackRules.instance(RuntimeEnvironment.getApplication());
            rules.setNightStart(0);
            rules.setNightEnd(0);
            rules.setNightVolumeLimit(50);
            rules.setNightEnabled(true);
            reload(false);
            assertEquals(0.5f, mVolume, 0);
            Utils.setVolume(RuntimeEnvironment.getApplication(), mPlayer, 5);
            reload(true);
            assertEquals(0.05f, mVolume, 0);
            rules.setNightVolumeLimit(3);
            reload(true);
            assertEquals(0.03f, mVolume, 0);
        } finally {
            PlaybackRules.instance(RuntimeEnvironment.getApplication()).setNightEnabled(false);
            PlaybackRules.instance(RuntimeEnvironment.getApplication()).setNightVolumeLimit(50);
            ReflectionHelpers.setStaticField(Utils.class, "sGlobalVolumeFixed", null);
        }
    }

    /**
     * EE52: set by the phone while the video loads, in a player made again or another video: not the settings' volume over it
     */
    @Test
    public void thePhonesVolumeWhileItLoads() {
        ReflectionHelpers.setStaticField(Utils.class, "sGlobalVolumeFixed", true);
        mVideo.videoId = "video";

        try {
            for (boolean isNewPlayer : new boolean[] {true, false}) {
                // The phone's before it, and while it loads, a step up or down among them
                for (int[] volumes : new int[][] {{100, 0}, {30, 0}, {0, 20}, {30, 31}, {30, 29}, {30, 100}}) {
                    mStates.restoreVolume();
                    fromPhone(volumes[0], false);

                    if (isNewPlayer) {
                        mStates.onEngineReleased();
                        mVolume = 1;
                        mStates.onEngineInitialized();
                        mStates.startVolume(mVideo);
                        assertEquals("as before it", volumes[0] / 100f, mVolume, 0);
                    } else {
                        Video next = new Video();
                        next.videoId = "next" + volumes[1];
                        mStates.onNewVideo(next);
                        mStates.startVolume(next);
                        assertEquals("the settings'", 1, mVolume, 0);
                    }

                    fromPhone(volumes[1], false);
                    mStates.onVideoLoaded(mVideo);
                    assertEquals(volumes[1] / 100f, mVolume, 0);
                }
            }

            // Not set by the phone: the video's own, once its formats tell it
            PlayerTweaksData tweaks = PlayerTweaksData.instance(RuntimeEnvironment.getApplication());
            boolean isAutoVolume = tweaks.isPlayerAutoVolumeEnabled();
            tweaks.setPlayerAutoVolumeEnabled(true);

            try {
                Video next = new Video();
                next.videoId = "quiet";
                mStates.onNewVideo(next);
                mStates.startVolume(next);
                mVideo.volume = 0.6f;
                mStates.onVideoLoaded(mVideo);
                assertEquals(0.6f, mVolume, 0);
            } finally {
                tweaks.setPlayerAutoVolumeEnabled(isAutoVolume);
            }
        } finally {
            ReflectionHelpers.setStaticField(Utils.class, "sGlobalVolumeFixed", null);
        }
    }

    /**
     * EE53: the phone's volume while it fades is the video's: another one's, the same by chance, isn't faded on from there
     */
    @Test
    public void anotherVideoAtThePhonesVolumeWhileItFades() {
        ReflectionHelpers.setStaticField(Utils.class, "sGlobalVolumeFixed", true);
        mVideo.videoId = "video";

        try {
            mStates.onVideoLoaded(mVideo);
            mTimer.setOption(15);
            pass(15 * MINUTE - 15);
            fromPhone(5, false);
            assertEquals(0.05f, mVolume, 0);

            PlayerTweaksData tweaks = PlayerTweaksData.instance(RuntimeEnvironment.getApplication());
            boolean isAutoVolume = tweaks.isPlayerAutoVolumeEnabled();
            tweaks.setPlayerAutoVolumeEnabled(true);

            try {
                Video next = new Video();
                next.videoId = "next";
                next.volume = 0.05f;
                mStates.onNewVideo(next);
                mStates.startVolume(next);
                float faded = mVolume;
                assertEquals(0.05f * 0.25f, faded, 0.002f);
                mVideo.volume = 0.05f;
                mStates.onVideoLoaded(mVideo);
                assertEquals(faded, mVolume, 0);
            } finally {
                tweaks.setPlayerAutoVolumeEnabled(isAutoVolume);
            }
        } finally {
            ReflectionHelpers.setStaticField(Utils.class, "sGlobalVolumeFixed", null);
        }
    }

    /**
     * @param isNewPlayer the engine restarted: its volume is full until the video is loaded
     */
    private void reload(boolean isNewPlayer) {
        if (isNewPlayer) {
            mStates.onEngineReleased();
            mVolume = 1;
            mStates.onEngineInitialized();
            mStates.startVolume(mVideo);
        }

        mVideo.fromReload = true;
        mStates.onNewVideo(mVideo);
        mStates.onVideoLoaded(mVideo);
    }

    private void fadeHalf() {
        mTimer.setOption(SleepTimerController.OFF);
        mVolume = 0.8f;
        mIsPlaying = true;
        mTimer.setOption(15);
        pass(15 * MINUTE - 15);
        assertEquals(0.2f, mVolume, 0.03f);
    }

    private void fromPhone(int volume, boolean isStep) {
        mTimer.changeVolume(() -> Utils.setVolume(RuntimeEnvironment.getApplication(), mPlayer, volume), isStep);
    }

    private void setLimit(PlaybackRules rules, int percents) {
        rules.setNightVolumeLimit(percents);
        mStates.onTickle();
    }

    /**
     * The next video loaded while it fades sets the settings' volume
     */
    @Test
    public void aVideoLoadedWhileItFades_staysFaded() {
        mTimer.setOption(15);
        pass(15 * MINUTE - 10);

        mStates.restoreVolume();
        assertTrue(mVolume > 0 && mVolume < 0.2f);
        pass(11);
        assertEquals("the one set", 1, mVolume, 0);
        assertFalse(mIsPlaying);
    }

    @Test
    public void changedOrTurnedOff() {
        mTimer.setOption(15);
        pass(10 * MINUTE);
        mTimer.setOption(30);
        pass(20 * MINUTE);
        assertTrue(mIsPlaying);
        mTimer.setOption(SleepTimerController.OFF);
        pass(20 * MINUTE);
        assertTrue(mIsPlaying);
        assertEquals(0.8f, mVolume, 0);
    }

    @Test
    public void pausedAlready_orAPreview_nothingSaid() {
        mIsPlaying = false;
        mTimer.setOption(15);
        pass(16 * MINUTE);
        assertNull(mTitle);

        mIsPlaying = true;
        mIsEmbed = true;
        mTimer.setOption(15);
        pass(16 * MINUTE);
        assertNull(mTitle);
        assertTrue(mIsPlaying);
        assertEquals(0.8f, mVolume, 0);
    }

    /**
     * A card's preview, while it would fade: as loud as set, and the player's volume is back
     */
    @Test
    public void aPreviewIsNotFaded() {
        mTimer.setOption(15);
        pass(15 * MINUTE - 10);
        assertTrue(mVolume < 0.2f);

        mIsEmbed = true;
        mStates.restoreVolume();
        assertEquals(1, mVolume, 0);
        pass(2);
        assertEquals("the volume before the fade", 0.8f, mVolume, 0);
        mVolume = 0.5f;
        pass(5);
        assertEquals(0.5f, mVolume, 0);

        mIsEmbed = false;
        pass(1);
        assertTrue(mVolume < 0.1f);
    }

    @Test
    public void endOfTheVideo_fadesByItsPositionAndSpeed() {
        mTimer.setOption(SleepTimerController.END_OF_VIDEO);
        assertTrue(mTimer.isEndOfVideo());
        mPositionMs = 560_000; // 40 s left
        pass(2);
        assertEquals(0.8f, mVolume, 0);

        mSpeed = 2; // 20 s
        pass(2);
        assertEquals(0.8f * 4 / 9, mVolume, 0.01f);

        mPositionMs = 100_000; // sought back
        pass(2);
        assertEquals(0.8f, mVolume, 0);

        mPositionMs = 599_900;
        pass(2);
        mTimer.onVideoStopped();
        assertEquals(0.8f, mVolume, 0);
        assertEquals("Sleep timer (End of the video)", mTitle);
        assertFalse(mTimer.isEndOfVideo());
    }

    @Test
    public void endOfTheVideo_notOfALiveStreamNorAPreview() {
        mTimer.setOption(SleepTimerController.END_OF_VIDEO);
        mPositionMs = 599_000;
        mVideo.isLive = true;
        pass(2);
        assertEquals(0.8f, mVolume, 0);

        mVideo.isLive = false;
        mIsEmbed = true;
        pass(2);
        assertEquals(0.8f, mVolume, 0);
    }

    @Test
    public void thePlayerClosed() {
        mTimer.setOption(SleepTimerController.END_OF_VIDEO);
        mTimer.onFinish();
        assertEquals(SleepTimerController.OFF, mTimer.getOption());

        mTimer.setOption(30);
        mTimer.onFinish();
        assertEquals("another video may be played till then", 30, mTimer.getOption());
    }

    private static void pass(int seconds) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds));
    }
}
