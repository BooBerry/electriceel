package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import android.content.Context;

import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.lang.reflect.Proxy;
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
    private final Object mActivity = new Object();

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

    /**
     * A player in picture-in-picture is over another app: the app counts as left, its silence isn't mixed into the other app's sound
     */
    @Test
    public void aPlayerInPictureInPictureIsTheAppLeft() {
        AudioKeepAlive.onActivityStarted();

        AudioKeepAlive.onPictureInPictureModeChanged(mActivity, true);

        assertTrue(lastTrack().mIsReleased);
        assertFalse(AudioKeepAlive.isPlaying());

        AudioKeepAlive.onPictureInPictureModeChanged(mActivity, false);

        assertTrue(lastTrack().mIsPlaying);
    }

    /**
     * Another of its activities started meanwhile (e.g. opened from the launcher): the app is open, till that one stops
     */
    @Test
    public void anotherActivityWithPictureInPictureIsTheAppOpenTillItStops() {
        AudioKeepAlive.onActivityStarted();
        AudioKeepAlive.onPictureInPictureModeChanged(mActivity, true);

        AudioKeepAlive.onActivityStarted();

        assertTrue(lastTrack().mIsPlaying);

        AudioKeepAlive.onActivityStopped(false);

        assertTrue(lastTrack().mIsReleased);
        assertFalse(AudioKeepAlive.isPlaying());
    }

    /**
     * The setting is the account's: another account's is applied at once, not once an activity or a player changed. An account
     * with its own (a new one signed in from None takes None's, see AppPrefs.takeNoneSettings).
     */
    @Test
    public void anotherAccountsSettingIsAppliedAtOnce() {
        AudioKeepAlive.onActivityStarted();
        AppPrefs prefs = AppPrefs.instance(getContext());

        try {
            prefs.onAccountChanged(account("AnotherOne"));
            setEnabled(false); // its own: off
            org.robolectric.shadows.ShadowLooper.idleMainLooper(); // saved
            prefs.onAccountChanged(null); // None's: on
            assertTrue(lastTrack().mIsPlaying);

            prefs.onAccountChanged(account("AnotherOne"));

            assertTrue(lastTrack().mIsReleased);
            assertFalse(AudioKeepAlive.isPlaying());
        } finally {
            prefs.onAccountChanged(null);
        }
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

    /**
     * A signed in account: only its name, its profile, matters
     */
    private static Account account(String name) {
        return (Account) Proxy.newProxyInstance(Account.class.getClassLoader(), new Class<?>[]{Account.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getName":
                        case "getProfileName":
                        case "toString":
                            return name;
                        case "getId":
                        case "hashCode":
                            return name.hashCode();
                        case "equals":
                            return proxy == args[0];
                        case "isSelected":
                        case "hasChannel":
                            return true;
                        case "isEmpty":
                            return false;
                        default:
                            return null;
                    }
                });
    }

    @Test
    public void activityRecreatedInPipDoesNotPlaySilence() {
        setEnabled(true);
        Object oldActivity = new Object();
        Object newActivity = new Object();
        AudioKeepAlive.onActivityStarted(oldActivity, false);
        AudioKeepAlive.onPictureInPictureModeChanged(oldActivity, true);
        assertFalse(AudioKeepAlive.isPlaying());

        AudioKeepAlive.onActivityStopped(oldActivity, true);
        AudioKeepAlive.onActivityStarted(newActivity, true);

        assertFalse(AudioKeepAlive.isPlaying());
    }

    @Test
    public void playFailureReleasesTrackAndKeepsIsPlayingFalse() {
        mTracks.clear();
        FakeTrack failingTrack = new FakeTrack();
        failingTrack.mFailPlay = true;
        AudioKeepAlive.sTrackFactory = () -> {
            FakeTrack t = mTracks.isEmpty() ? failingTrack : new FakeTrack();
            mTracks.add(t);
            return t;
        };

        setEnabled(true);
        AudioKeepAlive.onActivityStarted();

        assertFalse(AudioKeepAlive.isPlaying());
        assertTrue(failingTrack.mIsReleased);
        assertEquals(1, mTracks.size());

        // Subsequent updates must not recreate the track until the app is reopened or setting toggled
        AudioKeepAlive.onPlayerState(mPlayer, true);
        AudioKeepAlive.onPlayerState(mPlayer, false);
        assertEquals(1, mTracks.size());
        assertFalse(AudioKeepAlive.isPlaying());

        // Toggling/reapplying setting retries
        AudioKeepAlive.onSettingChanged();
        assertEquals(2, mTracks.size());
        assertTrue(AudioKeepAlive.isPlaying());
    }

    /**
     * For other tests: the app open with its silence playing, till #letGoSilence
     */
    public static void holdSilence() {
        AudioKeepAlive.resetForTesting(getContext());
        AudioKeepAlive.sTrackFactory = FakeTrack::new;
        setEnabled(true);
        AudioKeepAlive.onActivityStarted();
        assertTrue(AudioKeepAlive.isPlaying());
    }

    public static void letGoSilence() {
        setEnabled(false);
        AudioKeepAlive.resetForTesting(null);
    }

    /**
     * AKA-01: a player's track refused lets go of the silence's, playing or paused, and none is made till a player plays sound
     */
    @Test
    public void aPlayersTrackRefusedLetsItGoTillSoundPlays() {
        AudioKeepAlive.onActivityStarted();
        AudioKeepAlive.onPlayerState(mPlayer, true); // paused, held on
        FakeTrack first = lastTrack();

        assertTrue(AudioKeepAlive.onPlayerTrackRefused());

        assertTrue(first.mIsReleased);

        AudioKeepAlive.onPlayerState(mPlayer, false); // the player's error
        AudioKeepAlive.onActivityStarted();

        assertEquals(1, mTracks.size());
        assertFalse(AudioKeepAlive.isPlaying());
        assertFalse(AudioKeepAlive.onPlayerTrackRefused()); // none held any more

        AudioKeepAlive.onPlayerState(mPlayer, true);
        AudioKeepAlive.onPlayerState(mPlayer, false);

        assertEquals(2, mTracks.size());
        assertTrue(lastTrack().mIsPlaying);
    }

    /**
     * AKA-02: opened during background playback, no track is asked for: a refusal then left none for the pause
     */
    @Test
    public void itIsntAskedForWhileAPlayerPlaysSound() {
        AudioKeepAlive.onPlayerState(mPlayer, true);
        mIsRefused = true;
        AudioKeepAlive.onActivityStarted();
        mIsRefused = false;

        assertTrue(mTracks.isEmpty());

        AudioKeepAlive.onPlayerState(mPlayer, false);

        assertTrue(lastTrack().mIsPlaying);
    }

    /**
     * AKA-02: refused, asked again once as an output comes or goes (e.g. HDMI), and once back from picture-in-picture
     */
    @Test
    public void aRefusedTrackIsAskedAgainWithAnotherOutputOrBackFromPip() {
        int[] asked = new int[1];
        AudioKeepAlive.sTrackFactory = () -> {
            asked[0]++;
            return null;
        };
        AudioKeepAlive.onActivityStarted();
        AudioKeepAlive.onActivityStarted();
        assertEquals(1, asked[0]);

        AudioKeepAlive.onOutputChanged();
        AudioKeepAlive.onPlayerState(mPlayer, true);
        AudioKeepAlive.onPlayerState(mPlayer, false);

        assertEquals(2, asked[0]);

        AudioKeepAlive.onActivityStopped(false);
        AudioKeepAlive.onPictureInPictureModeChanged(mActivity, true);
        AudioKeepAlive.onPictureInPictureModeChanged(mActivity, false);

        assertEquals(3, asked[0]);

        setEnabled(false);
        AudioKeepAlive.onOutputChanged();

        assertEquals(3, asked[0]);
    }

    /**
     * AKA-03: one that didn't pause is let go, and another is made for the next pause
     */
    @Test
    public void oneThatDoesntPauseIsLetGo() {
        AudioKeepAlive.onActivityStarted();
        FakeTrack first = lastTrack();
        first.mFailPause = true;

        AudioKeepAlive.onPlayerState(mPlayer, true);

        assertTrue(first.mIsReleased);
        assertFalse(AudioKeepAlive.isPlaying());
        assertEquals(1, mTracks.size());

        AudioKeepAlive.onPlayerState(mPlayer, false);

        assertEquals(2, mTracks.size());
        assertTrue(lastTrack().mIsPlaying);
    }

    private static final class FakeTrack implements AudioKeepAlive.Track {
        private boolean mIsPlaying;
        private boolean mIsReleased;
        private boolean mFailPlay;
        private boolean mFailPause;

        @Override
        public boolean play() {
            if (mFailPlay) {
                return false;
            }
            mIsPlaying = true;
            return true;
        }

        @Override
        public boolean pause() {
            if (mFailPause) {
                return false;
            }

            mIsPlaying = false;
            return true;
        }

        @Override
        public void release() {
            mIsPlaying = false;
            mIsReleased = true;
        }
    }
}
