package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.content.Context;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 6BX0H5B1's O_UiaNLmAqQ, a live stream with no sound, wrote an audio_silent failure on each of 40 plays and read "audio 34/57 failed".
 * A video silent through a whole play is remembered by its ID, for KEEP_MS: the player asks whether it's one at its start (its plays
 * then write no failure), adds it once a play found it silent, and drops it once a sound of it is decoded (see
 * ExoPlayerController#checkSilentVideo).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SilentVideosTest {
    private static final long T0 = 1_792_000_000_000L;
    private final long[] mNow = {T0};

    @Before
    public void setUp() {
        clear();
        SilentVideos.sClock = () -> mNow[0];
    }

    @After
    public void tearDown() {
        SilentVideos.sClock = System::currentTimeMillis;
        clear();
    }

    /**
     * MZX5291X's silent live cameras, each play left before a minute: reported silent from the start twice in a run, it's known silent
     */
    @Test
    public void aVideoReportedSilentFromItsStartTwiceIsKnown() {
        assertFalse(SilentVideos.onSilentStart(getContext(), "O_UiaNLmAqQ"));
        assertFalse(SilentVideos.onSilentStart(getContext(), "am0avUfaOBI"));
        assertFalse(SilentVideos.contains(getContext(), "O_UiaNLmAqQ"));

        assertTrue(SilentVideos.onSilentStart(getContext(), "O_UiaNLmAqQ"));
        assertTrue(SilentVideos.contains(getContext(), "O_UiaNLmAqQ"));
        assertFalse(SilentVideos.contains(getContext(), "am0avUfaOBI"));
    }

    @Test
    public void aVideoSilentThroughAPlayIsKnownByItsId() {
        SilentVideos.add(getContext(), "O_UiaNLmAqQ");

        assertTrue(SilentVideos.contains(getContext(), "O_UiaNLmAqQ"));
        assertFalse(SilentVideos.contains(getContext(), "am0avUfaOBI"));
    }

    /**
     * Kept KEEP_MS from the play that found it silent: a stream may get its sound back
     */
    @Test
    public void itIsKnownForKeepMs() {
        SilentVideos.add(getContext(), "O_UiaNLmAqQ");

        mNow[0] = T0 + SilentVideos.KEEP_MS;

        assertTrue(SilentVideos.contains(getContext(), "O_UiaNLmAqQ"));

        mNow[0] = T0 + SilentVideos.KEEP_MS + 1;

        assertFalse(SilentVideos.contains(getContext(), "O_UiaNLmAqQ"));
    }

    /**
     * Found silent again: kept KEEP_MS from then
     */
    @Test
    public void aSilentPlayAgainKeepsItLonger() {
        SilentVideos.add(getContext(), "O_UiaNLmAqQ");
        mNow[0] = T0 + SilentVideos.KEEP_MS - 1;
        SilentVideos.add(getContext(), "O_UiaNLmAqQ");

        mNow[0] = T0 + SilentVideos.KEEP_MS + 60_000;

        assertTrue(SilentVideos.contains(getContext(), "O_UiaNLmAqQ"));
    }

    /**
     * A sound of it was decoded (e.g. a silent intro longer than MIN_PLAYED_MS): not silent after all. The others stay.
     */
    @Test
    public void aSoundHeardForgetsIt() {
        SilentVideos.add(getContext(), "am0avUfaOBI");
        SilentVideos.add(getContext(), "O_UiaNLmAqQ");

        SilentVideos.remove(getContext(), "am0avUfaOBI");

        assertFalse(SilentVideos.contains(getContext(), "am0avUfaOBI"));
        assertTrue(SilentVideos.contains(getContext(), "O_UiaNLmAqQ"));
    }

    /**
     * The player asks with what it has: no context, or a video with no ID, is nothing, and nothing is thrown
     */
    @Test
    public void noContextOrNoIdIsNothing() {
        SilentVideos.add(null, "O_UiaNLmAqQ");
        SilentVideos.add(getContext(), null);
        SilentVideos.remove(null, "O_UiaNLmAqQ");
        SilentVideos.remove(getContext(), null);

        assertFalse(SilentVideos.contains(getContext(), "O_UiaNLmAqQ"));
        assertFalse(SilentVideos.contains(null, "O_UiaNLmAqQ"));
        assertFalse(SilentVideos.contains(getContext(), null));
    }

    /**
     * MAX_VIDEOS kept: the one found longest ago goes first
     */
    @Test
    public void theOneFoundLongestAgoGoesFirst() {
        for (int i = 0; i <= SilentVideos.MAX_VIDEOS; i++) {
            mNow[0] = T0 + i;
            SilentVideos.add(getContext(), "video" + i);
        }

        assertFalse(SilentVideos.contains(getContext(), "video0"));

        for (int i = 1; i <= SilentVideos.MAX_VIDEOS; i++) {
            assertTrue("video" + i, SilentVideos.contains(getContext(), "video" + i));
        }
    }

    /**
     * Its file (see SilentVideos#PREFS), of the test's application
     */
    private static void clear() {
        SilentVideos.resetSilentStarts();
        getContext().getSharedPreferences("silent_videos", Context.MODE_PRIVATE).edit().clear().commit();
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }
}
