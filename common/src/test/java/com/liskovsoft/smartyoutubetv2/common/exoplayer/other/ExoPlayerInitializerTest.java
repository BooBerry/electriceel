package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import com.google.android.exoplayer2.DefaultLoadControl;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
     * Medium is as before: the time first, ExoPlayer's default bytes
     */
    @Test
    public void mediumIsAsBefore() throws Exception {
        getPlayerData().setVideoBufferType(PlayerData.BUFFER_MEDIUM);
        ExoPlayerInitializer initializer = new ExoPlayerInitializer(RuntimeEnvironment.getApplication());

        DefaultLoadControl control = createLoadControl(initializer);

        assertTrue((Boolean) getField(control, "prioritizeTimeOverSizeThresholds"));
        assertEquals(0L, control.getBackBufferDurationUs());
        assertEquals(30_000_000L, getField(control, "maxBufferUs"));
    }

    private static PlayerData getPlayerData() {
        return PlayerData.instance(RuntimeEnvironment.getApplication());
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
