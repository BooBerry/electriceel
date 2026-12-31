package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import android.media.audiofx.LoudnessEnhancer;

import com.google.android.exoplayer2.DefaultLoadControl;
import com.google.android.exoplayer2.DefaultRenderersFactory;
import com.google.android.exoplayer2.Renderer;
import com.google.android.exoplayer2.SimpleExoPlayer;
import com.google.android.exoplayer2.audio.AudioListener;
import com.google.android.exoplayer2.source.TrackGroupArray;
import com.google.android.exoplayer2.trackselection.DefaultTrackSelector;
import com.google.android.exoplayer2.trackselection.TrackSelectionArray;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.CopyOnWriteArraySet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * The buffer's limits by the user's buffer size (see ExoPlayerInitializer#createLoadControl)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ExoPlayerInitializerTest {
    private int mSavedBufferType;

    @Before
    public void setUp() {
        mSavedBufferType = getPlayerData().getVideoBufferType();
    }

    @After
    public void tearDown() {
        getPlayerData().setVideoBufferType(mSavedBufferType);
    }

    /**
     * HD8DF2S4 #2: High kept 50 s ahead and 50 s behind with no byte limit, and a 4K60 video at 44 Mbps ran a 384 MB heap out of
     * memory. Held to the heap's bytes, below the minimum duration too, with only the keyframe behind.
     */
    @Test
    public void highIsHeldToTheHeapsBytes() throws Exception {
        getPlayerData().setVideoBufferType(PlayerData.BUFFER_HIGH);
        ExoPlayerInitializer initializer = new ExoPlayerInitializer(RuntimeEnvironment.getApplication());

        DefaultLoadControl control = createLoadControl(initializer);

        assertEquals(getMaxBufferBytes(initializer), getField(control, "targetBufferBytesOverwrite"));
        assertFalse((Boolean) getField(control, "prioritizeTimeOverSizeThresholds"));
        assertEquals(0L, control.getBackBufferDurationUs());
        assertTrue(control.retainBackBufferFromKeyframe());
        assertEquals(50_000_000L, getField(control, "minBufferVideoUs"));
    }

    /**
     * Highest's limit applied only past 50 s: now below it too, with only the keyframe behind
     */
    @Test
    public void highestIsHeldToTheHeapsBytesBelowItsMinimumToo() throws Exception {
        getPlayerData().setVideoBufferType(PlayerData.BUFFER_HIGHEST);
        ExoPlayerInitializer initializer = new ExoPlayerInitializer(RuntimeEnvironment.getApplication());

        DefaultLoadControl control = createLoadControl(initializer);

        assertEquals(getMaxBufferBytes(initializer), getField(control, "targetBufferBytesOverwrite"));
        assertFalse((Boolean) getField(control, "prioritizeTimeOverSizeThresholds"));
        assertEquals(0L, control.getBackBufferDurationUs());
        assertEquals(100_000_000L, getField(control, "maxBufferUs"));
    }

    /**
     * 30 s of a 4K60 scene of 100 Mbps are 375 MB. The responses asked for ahead load such scenes faster than before, and count toward
     * the same bytes (see SabrVodPrefetcher).
     */
    @Test
    public void mediumIsHeldToTheHeapsBytesToo() throws Exception {
        getPlayerData().setVideoBufferType(PlayerData.BUFFER_MEDIUM);
        ExoPlayerInitializer initializer = new ExoPlayerInitializer(RuntimeEnvironment.getApplication());

        DefaultLoadControl control = createLoadControl(initializer);

        assertEquals(getMaxBufferBytes(initializer), getField(control, "targetBufferBytesOverwrite"));
        assertFalse((Boolean) getField(control, "prioritizeTimeOverSizeThresholds"));
        assertEquals(0L, control.getBackBufferDurationUs());
        assertEquals(30_000_000L, getField(control, "maxBufferUs"));
    }

    /**
     * KWBGDHPX: with min = max = 5 s, a SABR answer with no media read as 5 s buffered and the loading was held on it at once (47
     * stalls). Low still loads below 5 s, and holds from a segment more: the load goes on after such an answer with under 5 s of media
     * ahead.
     */
    @Test
    public void lowHasASegmentsRoomAboveItsMinimum() throws Exception {
        getPlayerData().setVideoBufferType(PlayerData.BUFFER_LOW);
        ExoPlayerInitializer initializer = new ExoPlayerInitializer(RuntimeEnvironment.getApplication());

        DefaultLoadControl control = createLoadControl(initializer);

        assertEquals(5_000_000L, getField(control, "minBufferVideoUs"));
        assertEquals(10_000_000L, getField(control, "maxBufferUs"));
        assertTrue((Boolean) getField(control, "prioritizeTimeOverSizeThresholds"));
        // As with its tracks selected: their byte target isn't reached (it's 0 with none, reached at once)
        Field targetBufferSize = DefaultLoadControl.class.getDeclaredField("targetBufferSize");
        targetBufferSize.setAccessible(true);
        targetBufferSize.setInt(control, 16_000_000);
        // Loading, an answer with no media adds a segment's guess to 4.9 s: still under the 10 s, the same is asked again
        assertTrue(control.shouldContinueLoading(4_900_000L, 1f));
        assertTrue(control.shouldContinueLoading(9_900_000L, 1f));
        assertFalse(control.shouldContinueLoading(10_000_000L, 1f));
        // Held till under the minimum again
        assertFalse(control.shouldContinueLoading(5_000_000L, 1f));
        assertTrue(control.shouldContinueLoading(4_999_000L, 1f));
    }

    private static PlayerData getPlayerData() {
        return PlayerData.instance(RuntimeEnvironment.getApplication());
    }

    /**
     * 20TP218P: with the highest buffer, a dash+hls source never loaded the HLS segment it needs to be prepared ("loading held,
     * buffered 0.0 s, 0 MB" for up to 59 s): DefaultLoadControl's byte target is 0 till the tracks are selected, and the high buffers
     * put the bytes first. It loads till they are, then the byte target holds as before.
     */
    @Test
    public void aSourceStillPreparingLoadsWithTheHighBuffers() throws Exception {
        getPlayerData().setVideoBufferType(PlayerData.BUFFER_HIGHEST);
        ExoPlayerInitializer initializer = new ExoPlayerInitializer(RuntimeEnvironment.getApplication());
        DefaultLoadControl control = createLoadControl(initializer);
        TimedLoadControl timed = new TimedLoadControl(control);

        timed.onPrepared();

        assertFalse(control.shouldContinueLoading(0, 1f));
        assertTrue(timed.shouldContinueLoading(0, 1f));

        timed.onTracksSelected(new Renderer[0], TrackGroupArray.EMPTY, new TrackSelectionArray());

        assertTrue(timed.shouldContinueLoading(0, 1f));
        // Past the longest duration: held, as before
        assertFalse(timed.shouldContinueLoading(101_000_000L, 1f));

        timed.onStopped();

        assertTrue(timed.shouldContinueLoading(0, 1f));
    }

    /**
     * The player's volume chosen while it plays, over 100% and back
     */
    @Test
    public void theBoostFollowsTheVolumeChosen() {
        float saved = getPlayerData().getPlayerVolume();
        getPlayerData().setPlayerVolume(2f);
        ExoPlayerInitializer initializer = new ExoPlayerInitializer(RuntimeEnvironment.getApplication());
        initializer.updateVolumeBoost(); // no player yet
        SimpleExoPlayer player = initializer.createPlayer(RuntimeEnvironment.getApplication(),
                new DefaultRenderersFactory(RuntimeEnvironment.getApplication()), new DefaultTrackSelector());

        try {
            CopyOnWriteArraySet<AudioListener> listeners = ReflectionHelpers.getField(player, "audioListeners");
            int count = listeners.size();
            VolumeBooster booster = getBooster(initializer);
            booster.onAudioSessionId(7);
            LoudnessEnhancer effect = ReflectionHelpers.getField(booster, "mBooster");
            assertNotNull(effect);
            assertEquals(1556, (int) ReflectionHelpers.getField(booster, "mGainMb"));

            getPlayerData().setPlayerVolume(3f);
            initializer.updateVolumeBoost();
            assertSame(booster, getBooster(initializer));
            assertSame(effect, ReflectionHelpers.getField(booster, "mBooster"));
            assertEquals(1908, (int) ReflectionHelpers.getField(booster, "mGainMb"));
            assertEquals(3f, initializer.getVolumeBoost(), 0);

            getPlayerData().setPlayerVolume(1f);
            initializer.updateVolumeBoost();
            assertNull(getBooster(initializer));
            assertNull(ReflectionHelpers.getField(booster, "mBooster")); // let go
            assertEquals(count - 1, listeners.size());
            assertEquals(1f, initializer.getVolumeBoost(), 0);

            // The session playing, not only the next one
            ReflectionHelpers.setField(player, "audioSessionId", 7);
            getPlayerData().setPlayerVolume(2f);
            initializer.updateVolumeBoost();
            assertNotNull(ReflectionHelpers.getField(getBooster(initializer), "mBooster"));
            assertEquals(count, listeners.size());

            initializer.release();
            assertEquals(count - 1, listeners.size());
        } finally {
            player.release();
            getPlayerData().setPlayerVolume(saved);
        }
    }

    private static VolumeBooster getBooster(ExoPlayerInitializer initializer) {
        return ReflectionHelpers.getField(initializer, "mVolumeBooster");
    }

    private static DefaultLoadControl createLoadControl(ExoPlayerInitializer initializer) throws Exception {
        Method method = ExoPlayerInitializer.class.getDeclaredMethod("createLoadControl");
        method.setAccessible(true);

        return (DefaultLoadControl) method.invoke(initializer);
    }

    private static int getMaxBufferBytes(ExoPlayerInitializer initializer) throws Exception {
        return (Integer) getField(initializer, "mMaxBufferBytes");
    }

    private static Object getField(Object object, String name) throws Exception {
        Field field = object.getClass().getDeclaredField(name);
        field.setAccessible(true);

        return field.get(object);
    }
}
