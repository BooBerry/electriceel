package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import android.content.Context;
import android.os.Looper;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlaybackRules;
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
