package com.liskovsoft.smartyoutubetv2.tv.ui.playback.other;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.os.SystemClock;
import android.view.KeyEvent;

import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.List;

/**
 * The button chosen (OK, or play/pause) held for 2 seconds with the controls hidden: the stats overlay on, held again: off. A tap does
 * what the button does, once let go.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
@LooperMode(LooperMode.Mode.PAUSED)
// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
public class StatsHoldTest {
    private boolean mIsEnabled;
    private int mHoldKey;
    private int mKeyCode;
    private boolean mIsStatsShown;
    private int mToggles;
    private final List<KeyEvent> mTaps = new ArrayList<>();
    private StatsHold mStatsHold;

    @Before
    public void setUp() {
        mIsEnabled = true;
        mHoldKey = PlayerTweaksData.HOLD_STATS_OK;
        mKeyCode = KeyEvent.KEYCODE_DPAD_CENTER;
        mStatsHold = new StatsHold(new StatsHold.Callback() {
            @Override
            public int getHoldKey() {
                return mHoldKey;
            }

            @Override
            public boolean isHoldEnabled(int holdKey) {
                return mIsEnabled;
            }

            @Override
            public void onHeld() {
                mToggles++;
                mIsStatsShown = !mIsStatsShown;
            }

            @Override
            public void onTap(KeyEvent down, KeyEvent up) {
                mTaps.add(down);
                mTaps.add(up);
            }
        });
    }

    @Test
    public void heldForTwoSeconds_theStatsOn_stillHeld() {
        long downTime = down();
        held(1_999, downTime);

        assertFalse(mIsStatsShown);

        held(1, downTime);

        assertTrue(mIsStatsShown); // before it's let go
        assertTrue(up(downTime));
        assertEquals(1, mToggles);
        assertTrue(mTaps.isEmpty()); // no tap after it either
    }

    @Test
    public void heldAgain_theStatsOff() {
        long first = down();
        held(StatsHold.HOLD_MS, first);
        up(first);

        long second = down();
        held(StatsHold.HOLD_MS, second);
        up(second);

        assertFalse(mIsStatsShown);
        assertEquals(2, mToggles);
    }

    @Test
    public void heldOn_once() {
        long downTime = down();
        held(StatsHold.HOLD_MS * 3, downTime);
        up(downTime);

        assertEquals(1, mToggles);
    }

    @Test
    public void aTap_isOKsOwnAction_onceLetGo() {
        long downTime = down();

        assertTrue(mTaps.isEmpty()); // not at once: it could be a hold

        ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS);
        assertTrue(up(downTime));

        assertEquals(2, mTaps.size());
        assertEquals(KeyEvent.ACTION_DOWN, mTaps.get(0).getAction());
        assertEquals(KeyEvent.KEYCODE_DPAD_CENTER, mTaps.get(0).getKeyCode());
        assertEquals(KeyEvent.ACTION_UP, mTaps.get(1).getAction());

        ShadowLooper.idleMainLooper(StatsHold.HOLD_MS * 2, java.util.concurrent.TimeUnit.MILLISECONDS);
        assertEquals(0, mToggles);
    }

    @Test
    public void letGoInBetween_nothing() {
        long downTime = down();
        held(1_000, downTime);
        up(downTime);
        ShadowLooper.idleMainLooper(StatsHold.HOLD_MS * 2, java.util.concurrent.TimeUnit.MILLISECONDS);

        assertEquals(0, mToggles);
        assertTrue(mTaps.isEmpty());
    }

    @Test
    public void offOrWithTheControlsShown_OKAsBefore() {
        mIsEnabled = false;
        long downTime = SystemClock.uptimeMillis();

        assertFalse(mStatsHold.onKeyEvent(new KeyEvent(downTime, downTime, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0)));
        ShadowLooper.idleMainLooper(StatsHold.HOLD_MS * 2, java.util.concurrent.TimeUnit.MILLISECONDS);
        assertFalse(mStatsHold.onKeyEvent(new KeyEvent(downTime, SystemClock.uptimeMillis(), KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_DPAD_CENTER, 1)));
        assertFalse(up(downTime));

        assertEquals(0, mToggles);
    }

    /**
     * Only in the player, during the video, with its controls hidden: the long presses elsewhere (a button's options, menus) as before
     */
    @Test
    public void onlyDuringTheVideo_withTheControlsHidden() {
        int ok = PlayerTweaksData.HOLD_STATS_OK;
        int playPause = PlayerTweaksData.HOLD_STATS_PLAY_PAUSE;

        assertTrue(StatsHold.isAllowed(ok, false, true, false, false));
        assertTrue(StatsHold.isAllowed(playPause, false, true, false, false));

        assertFalse(StatsHold.isAllowed(PlayerTweaksData.HOLD_STATS_OFF, false, true, false, false)); // the setting off
        assertFalse(StatsHold.isAllowed(ok, false, false, false, false)); // no video (loading, an error)
        assertFalse(StatsHold.isAllowed(playPause, false, false, false, false));
        assertFalse(StatsHold.isAllowed(ok, false, true, true, false)); // the controls shown
        assertFalse(StatsHold.isAllowed(playPause, false, true, true, false));
        assertFalse(StatsHold.isAllowed(ok, false, true, false, true)); // picture in picture
        assertFalse(StatsHold.isAllowed(playPause, false, true, false, true));
    }

    /**
     * Disable OK button long press: OK not, play/pause still, the way round it
     */
    @Test
    public void okLongPressOff_playPauseStill() {
        assertFalse(StatsHold.isAllowed(PlayerTweaksData.HOLD_STATS_OK, true, true, false, false));
        assertTrue(StatsHold.isAllowed(PlayerTweaksData.HOLD_STATS_PLAY_PAUSE, true, true, false, false));
    }

    @Test
    public void theButtonChosen_only() {
        assertTrue(StatsHold.isHoldKey(PlayerTweaksData.HOLD_STATS_OK, KeyEvent.KEYCODE_DPAD_CENTER));
        assertTrue(StatsHold.isHoldKey(PlayerTweaksData.HOLD_STATS_OK, KeyEvent.KEYCODE_ENTER));
        assertFalse(StatsHold.isHoldKey(PlayerTweaksData.HOLD_STATS_OK, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE));

        assertTrue(StatsHold.isHoldKey(PlayerTweaksData.HOLD_STATS_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE));
        assertFalse(StatsHold.isHoldKey(PlayerTweaksData.HOLD_STATS_PLAY_PAUSE, KeyEvent.KEYCODE_DPAD_CENTER));

        assertFalse(StatsHold.isHoldKey(PlayerTweaksData.HOLD_STATS_OFF, KeyEvent.KEYCODE_DPAD_CENTER));
        assertFalse(StatsHold.isHoldKey(PlayerTweaksData.HOLD_STATS_OFF, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE));
    }

    @Test
    public void playPause_heldForTwoSeconds_theStatsOn_heldAgainOff() {
        mHoldKey = PlayerTweaksData.HOLD_STATS_PLAY_PAUSE;
        mKeyCode = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;

        long first = down();
        held(StatsHold.HOLD_MS, first);
        assertTrue(mIsStatsShown);
        up(first);

        long second = down();
        held(StatsHold.HOLD_MS, second);
        up(second);

        assertFalse(mIsStatsShown);
        assertTrue(mTaps.isEmpty());
    }

    @Test
    public void playPause_aTap_pausesOnceLetGo() {
        mHoldKey = PlayerTweaksData.HOLD_STATS_PLAY_PAUSE;
        mKeyCode = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;

        long downTime = down();
        assertTrue(mTaps.isEmpty());
        ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS);
        up(downTime);

        assertEquals(2, mTaps.size());
        assertEquals(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, mTaps.get(0).getKeyCode());
        assertEquals(0, mToggles);
    }

    /**
     * Play/pause chosen: OK as before, held too
     */
    @Test
    public void playPauseChosen_OKUntouched() {
        mHoldKey = PlayerTweaksData.HOLD_STATS_PLAY_PAUSE;
        long now = SystemClock.uptimeMillis();

        assertFalse(mStatsHold.onKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0)));
        ShadowLooper.idleMainLooper(StatsHold.HOLD_MS * 2, java.util.concurrent.TimeUnit.MILLISECONDS);
        assertFalse(mStatsHold.onKeyEvent(new KeyEvent(now, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0)));

        assertEquals(0, mToggles);
    }

    @Test
    public void otherKeys_untouched() {
        long now = SystemClock.uptimeMillis();

        assertFalse(mStatsHold.onKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, 0)));
        assertFalse(mStatsHold.onKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT, 0)));
    }

    @Test
    public void thePlayerLeavesTheScreen_nothing() {
        long downTime = down();
        held(500, downTime);
        mStatsHold.cancel();
        ShadowLooper.idleMainLooper(StatsHold.HOLD_MS * 2, java.util.concurrent.TimeUnit.MILLISECONDS);

        assertEquals(0, mToggles);
        assertFalse(up(downTime)); // its release isn't the hold's anymore
    }

    /**
     * Android reuses a key event once dispatched: the tap is played from the press as it was, not from what the event became
     */
    @Test
    public void theTapIsOfThePressAsItWas() throws Exception {
        long downTime = SystemClock.uptimeMillis();
        KeyEvent down = new KeyEvent(downTime, downTime, KeyEvent.ACTION_DOWN, mKeyCode, 0);
        assertTrue(mStatsHold.onKeyEvent(down));
        // Reused for another key
        java.lang.reflect.Field keyCode = KeyEvent.class.getDeclaredField("mKeyCode");
        keyCode.setAccessible(true);
        keyCode.setInt(down, KeyEvent.KEYCODE_BACK);

        ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS);
        assertTrue(up(downTime));

        assertEquals(2, mTaps.size());
        assertEquals(mKeyCode, mTaps.get(0).getKeyCode());
    }

    /**
     * The controls came up (or the video ended, or PiP) within the 2 seconds: no toggle, and the press isn't a tap
     */
    @Test
    public void noLongerAllowedWithinTheHold_noToggle() {
        long downTime = down();
        mIsEnabled = false;
        held(2_000, downTime);

        assertEquals(0, mToggles);
        assertFalse(mIsStatsShown);
        assertTrue(up(downTime));
        assertTrue(mTaps.isEmpty());
    }

    /**
     * A release Android canceled (OK and play/pause): no tap, and no toggle later
     */
    @Test
    public void aCanceledRelease_noTapNoToggle() {
        for (int keyCode : new int[]{KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE}) {
            mKeyCode = keyCode;
            mHoldKey = keyCode == KeyEvent.KEYCODE_DPAD_CENTER ? PlayerTweaksData.HOLD_STATS_OK : PlayerTweaksData.HOLD_STATS_PLAY_PAUSE;
            long downTime = down();
            ShadowLooper.idleMainLooper(100, java.util.concurrent.TimeUnit.MILLISECONDS);

            KeyEvent canceled = new KeyEvent(downTime, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, mKeyCode, 0, 0, 0, 0,
                    KeyEvent.FLAG_CANCELED);
            assertTrue(mStatsHold.onKeyEvent(canceled));
            ShadowLooper.idleMainLooper(StatsHold.HOLD_MS, java.util.concurrent.TimeUnit.MILLISECONDS);

            assertTrue(mTaps.isEmpty());
            assertEquals(0, mToggles);
        }
    }

    private long down() {
        long downTime = SystemClock.uptimeMillis();
        assertTrue(mStatsHold.onKeyEvent(new KeyEvent(downTime, downTime, KeyEvent.ACTION_DOWN, mKeyCode, 0)));
        return downTime;
    }

    /**
     * Held on for ms more: the remote repeats the key meanwhile, each taken too
     */
    private void held(long ms, long downTime) {
        ShadowLooper.idleMainLooper(ms, java.util.concurrent.TimeUnit.MILLISECONDS);
        assertTrue(mStatsHold.onKeyEvent(new KeyEvent(downTime, SystemClock.uptimeMillis(), KeyEvent.ACTION_DOWN, mKeyCode, 1)));
    }

    private boolean up(long downTime) {
        return mStatsHold.onKeyEvent(new KeyEvent(downTime, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, mKeyCode, 0));
    }
}
