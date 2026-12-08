package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import android.content.Context;

import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

/**
 * Silence while the app is open and no player plays sound, with the setting on: a soundbar or receiver after the output (e.g. over eARC)
 * doesn't go idle, and the first seconds of a video resumed after a pause didn't hitch while it locked on again. Nothing with it off.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class AudioKeepAliveTest {
    private final List<FakeTrack> mTracks = new ArrayList<>();
    private boolean mIsRefused;
    private final Object mPlayer = new Object();
    private final Object mPreview = new Object();

    @Before
    public void setUp() {
        AudioKeepAlive.resetForTesting(getContext());
        AudioKeepAlive.sTrackFactory = () -> {
            if (mIsRefused) {
                return null;
            }

            FakeTrack track = new FakeTrack();
            mTracks.add(track);
            return track;
        };
        setEnabled(true);
    }

    @After
    public void tearDown() {
        setEnabled(false);
        AudioKeepAlive.resetForTesting(null);
    }

    @Test
    public void offNothingRuns() {
        setEnabled(false);

        AudioKeepAlive.onActivityStarted();
        AudioKeepAlive.onPlayerState(mPlayer, true);
        AudioKeepAlive.onPlayerState(mPlayer, false);

        assertTrue(mTracks.isEmpty());
        assertFalse(AudioKeepAlive.isPlaying());
    }

    @Test
    public void theAppOpenedPlaysSilence() {
        AudioKeepAlive.onActivityStarted();

        assertEquals(1, mTracks.size());
        assertTrue(lastTrack().mIsPlaying);
        assertTrue(AudioKeepAlive.isPlaying());
    }

    @Test
    public void aPlayerPlayingSoundPausesItTillItsPaused() {
        AudioKeepAlive.onActivityStarted();

        AudioKeepAlive.onPlayerState(mPlayer, true);

        assertFalse(lastTrack().mIsPlaying);
        assertFalse(AudioKeepAlive.isPlaying());

        AudioKeepAlive.onPlayerState(mPlayer, false);

        assertTrue(lastTrack().mIsPlaying);
        // The same track: none built for each pause
        assertEquals(1, mTracks.size());
    }

    @Test
    public void itPlaysAgainOnceNoPlayerPlaysSound() {
        AudioKeepAlive.onActivityStarted();
        AudioKeepAlive.onPlayerState(mPlayer, true);
        AudioKeepAlive.onPlayerState(mPreview, true);

        AudioKeepAlive.onPlayerState(mPreview, false);

        assertFalse(lastTrack().mIsPlaying);

        AudioKeepAlive.onPlayerState(mPlayer, false);

        assertTrue(lastTrack().mIsPlaying);
    }

    @Test
    public void theAppLeftLetsItGoTillItsOpenedAgain() {
        AudioKeepAlive.onActivityStarted();
        FakeTrack first = lastTrack();

        AudioKeepAlive.onActivityStopped(false);

        assertTrue(first.mIsReleased);
        assertFalse(AudioKeepAlive.isPlaying());

        AudioKeepAlive.onActivityStarted();

        assertNotSame(first, lastTrack());
        assertTrue(lastTrack().mIsPlaying);
    }

    @Test
    public void oneActivityAfterAnotherIsntTheAppLeft() {
        AudioKeepAlive.onActivityStarted();
        // The next one starts before the one it covers stops
        AudioKeepAlive.onActivityStarted();
        AudioKeepAlive.onActivityStopped(false);

        assertEquals(1, mTracks.size());
        assertFalse(lastTrack().mIsReleased);
        assertTrue(lastTrack().mIsPlaying);
    }

    @Test
    public void anActivityBuiltAgainIsntTheAppLeft() {
        AudioKeepAlive.onActivityStarted();

        AudioKeepAlive.onActivityStopped(true);
        AudioKeepAlive.onActivityStarted();

        assertEquals(1, mTracks.size());
        assertFalse(lastTrack().mIsReleased);
        assertTrue(lastTrack().mIsPlaying);
    }

    @Test
    public void openedAgainDuringBackgroundPlaybackItWaitsForThePause() {
        AudioKeepAlive.onActivityStarted();
        AudioKeepAlive.onPlayerState(mPlayer, true);
        AudioKeepAlive.onActivityStopped(false);

        AudioKeepAlive.onActivityStarted();

        assertFalse(lastTrack().mIsPlaying);

        AudioKeepAlive.onPlayerState(mPlayer, false);

        assertTrue(lastTrack().mIsPlaying);
    }

    @Test
    public void theSettingTurnedOffLetsItGoAtOnce() {
        AudioKeepAlive.onActivityStarted();

        setEnabled(false);
        AudioKeepAlive.onSettingChanged();

        assertTrue(lastTrack().mIsReleased);
        assertFalse(AudioKeepAlive.isPlaying());

        setEnabled(true);
        AudioKeepAlive.onSettingChanged();

        assertEquals(2, mTracks.size());
        assertTrue(lastTrack().mIsPlaying);
    }

    @Test
    public void aRefusedTrackIsntAskedAgainTillTheAppIsOpenedAgain() {
        mIsRefused = true;
        AudioKeepAlive.onActivityStarted();
        mIsRefused = false;

        AudioKeepAlive.onPlayerState(mPlayer, true);
        AudioKeepAlive.onPlayerState(mPlayer, false);

        assertTrue(mTracks.isEmpty());
        assertFalse(AudioKeepAlive.isPlaying());

        AudioKeepAlive.onActivityStopped(false);
        AudioKeepAlive.onActivityStarted();

        assertEquals(1, mTracks.size());
        assertTrue(lastTrack().mIsPlaying);
    }

    @Test
    public void aRefusedTrackIsAskedAgainWhenTheSettingIsSetAgain() {
        mIsRefused = true;
        AudioKeepAlive.onActivityStarted();
        mIsRefused = false;

        AudioKeepAlive.onSettingChanged();

        assertEquals(1, mTracks.size());
        assertTrue(lastTrack().mIsPlaying);
    }

    private FakeTrack lastTrack() {
        return mTracks.get(mTracks.size() - 1);
    }

    private static void setEnabled(boolean enabled) {
        PlayerTweaksData.instance(getContext()).setKeepAudioAliveEnabled(enabled);
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }

    private static final class FakeTrack implements AudioKeepAlive.Track {
        private boolean mIsPlaying;
        private boolean mIsReleased;

        @Override
        public void play() {
            mIsPlaying = true;
        }

        @Override
        public void pause() {
            mIsPlaying = false;
        }

        @Override
        public void release() {
            mIsPlaying = false;
            mIsReleased = true;
        }
    }
}
