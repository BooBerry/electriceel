package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.content.ComponentCallbacks2;
import android.content.Context;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class LastStateTest {
    private static final long T0 = 1_792_000_000_000L;
    private final long[] mNow = {0};

    @Before
    public void setUp() {
        LastState.resetForTesting(getContext());
        LastState.sClock = () -> mNow[0];
        LastState.sWallClock = () -> T0 + mNow[0];
        LastState.sPid = () -> 100;
    }

    @After
    public void tearDown() {
        LastState.resetForTesting(getContext());
    }

    /**
     * What the process did before it exited: its services, whether a video played, how long before
     */
    @Test
    public void theExitOfAProcessHasWhatItWasDoing() throws Exception {
        LastState.onServiceStarted(getContext(), LastState.SERVICE_REMOTE_CONTROL);
        LastState.onPlayer(getContext(), true, true);

        JSONObject state = LastState.find(getContext(), 100, T0 + 60_000);

        assertNotNull(state);
        assertEquals(LastState.SERVICE_REMOTE_CONTROL, state.getJSONArray("services").getString(0));
        assertTrue(state.getBoolean("player"));
        assertTrue(state.getBoolean("playing"));
        assertEquals(60_000, state.getLong("agoMs"));
        assertTrue(state.has("heapUsedMb"));
        assertTrue(state.has("importance"));
        // Said by agoMs, and of the exit
        assertFalse(state.has("ts"));
        assertFalse(state.has("pid"));
    }

    /**
     * Killed before any activity showed (e.g. started for a job): it says so
     */
    @Test
    public void aProcessWithoutAnActivitySaysSo() throws Exception {
        LastState.onProcessStart(RuntimeEnvironment.getApplication());

        JSONObject state = LastState.find(getContext(), 100, T0 + 1_000);

        assertNotNull(state);
        assertEquals("none", state.getString("activity"));
        assertFalse(state.has("pip"));
    }

    /**
     * The activity on top: one leaving after another came up isn't it anymore
     */
    @Test
    public void theActivityOnTopIsKept() throws Exception {
        LastState.onActivity(getContext(), "ModernBrowseActivity", "resumed", false);
        LastState.onActivity(getContext(), "ModernBrowseActivity", "paused", true);
        LastState.onActivity(getContext(), "ModernPlaybackActivity", "resumed", false);
        LastState.onActivity(getContext(), "ModernBrowseActivity", "stopped", true);

        assertEquals("ModernPlaybackActivity resumed", LastState.find(getContext(), 100, T0 + 1_000).getString("activity"));

        LastState.onActivity(getContext(), "ModernPlaybackActivity", "destroyed", true);

        assertEquals("ModernPlaybackActivity destroyed", LastState.find(getContext(), 100, T0 + 1_000).getString("activity"));
    }

    @Test
    public void pictureInPictureIsKept() throws Exception {
        LastState.onPictureInPicture(getContext(), true);

        assertTrue(LastState.find(getContext(), 100, T0 + 1_000).getBoolean("pip"));

        LastState.onPictureInPicture(getContext(), false);

        assertFalse(LastState.find(getContext(), 100, T0 + 1_000).has("pip"));
    }

    @Test
    public void anotherProcessesStateIsntItsExits() {
        LastState.onPlayer(getContext(), true, true);

        assertNull(LastState.find(getContext(), 200, T0 + 1_000));
    }

    /**
     * The next process saves its own: the exit found on its start is of the one before, kept
     */
    @Test
    public void theProcessBeforesStateIsKept() throws Exception {
        LastState.onPlayer(getContext(), true, true);
        LastState.sPid = () -> 101;
        mNow[0] = 5_000;
        LastState.onServiceStarted(getContext(), LastState.SERVICE_REMOTE_CONTROL);

        assertTrue(LastState.find(getContext(), 100, T0 + 10_000).getBoolean("playing"));
        assertEquals(1, LastState.find(getContext(), 101, T0 + 10_000).getJSONArray("services").length());
    }

    /**
     * Saved after the exit: not of it. Long before it is: nothing changed since, or it would have been saved (e.g. idle for hours
     * with the remote control's service running).
     */
    @Test
    public void anOldStateStillTellsButNotOneAfterTheExit() throws Exception {
        LastState.onServiceStarted(getContext(), LastState.SERVICE_REMOTE_CONTROL);

        assertNull(LastState.find(getContext(), 100, T0 - 1));
        assertEquals(3_600_000, LastState.find(getContext(), 100, T0 + 3_600_000).getLong("agoMs"));
    }

    /**
     * While nothing changes, at most every 30 s: a check of the playback is every 2 s
     */
    @Test
    public void thePlayersStateIsSavedWhenItChangesOrNowAndThen() throws Exception {
        LastState.onPlayer(getContext(), true, false);
        mNow[0] = 10_000;
        LastState.onPlayer(getContext(), true, false);
        assertEquals(20_000, LastState.find(getContext(), 100, T0 + 20_000).getLong("agoMs"));

        LastState.onPlayer(getContext(), true, true);
        assertEquals(10_000, LastState.find(getContext(), 100, T0 + 20_000).getLong("agoMs"));

        mNow[0] = 10_000 + LastState.MIN_INTERVAL_MS;
        LastState.onPlayer(getContext(), true, true);
        assertEquals(0, LastState.find(getContext(), 100, T0 + mNow[0]).getLong("agoMs"));
    }

    /**
     * The run's first start says how the process before ended (see AppExits#describePreviousExit): the last state it saved, with its ts
     * and pid, found before this process saved its own and after
     */
    @Test
    public void theLastStateOfTheProcessBeforeIsFound() throws Exception {
        LastState.onPlayer(getContext(), true, true);
        LastState.sPid = () -> 101;
        mNow[0] = 5_000;

        JSONObject before = LastState.findPrevious(getContext());

        assertEquals(100, before.getInt("pid"));
        assertEquals(T0, before.getLong("ts"));
        assertTrue(before.getBoolean("playing"));

        LastState.onServiceStarted(getContext(), LastState.SERVICE_REMOTE_CONTROL);
        JSONObject after = LastState.findPrevious(getContext());

        assertEquals(100, after.getInt("pid"));
        assertEquals(0, after.getJSONArray("services").length());
    }

    /**
     * The process's own state isn't of one before it: none saved before it, none found
     */
    @Test
    public void aProcesssOwnStateIsntThePreviousOne() {
        assertNull(LastState.findPrevious(getContext()));

        LastState.onPlayer(getContext(), true, true);

        assertNull(LastState.findPrevious(getContext()));
    }

    /**
     * 9XMZ646Y #1: killed for memory at 391 MB of PSS with a 53 MB Java heap, 0.7 s after its browse screen stopped, and nothing said
     * what the other 340 MB were. Android tells the hidden UI's trim as the screen stops: its save has the process's memory by kind.
     */
    @Test
    public void aTrimSavesTheProcesssMemoryByKind() throws Exception {
        int[] summaries = {0};
        LastState.sMemorySummary = () -> memory(53 + summaries[0]++, 210, 391);

        LastState.onActivity(getContext(), "ModernBrowseActivity", "resumed", false);
        mNow[0] += 5_000;
        LastState.onActivity(getContext(), "ModernBrowseActivity", "stopped", true);
        LastState.onTrimMemory(getContext(), ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN);

        JSONObject state = LastState.find(getContext(), 100, T0 + mNow[0] + 747);
        JSONObject memory = state.getJSONObject("memory");

        // Taken for the trim's save only
        assertEquals(1, summaries[0]);
        assertEquals(53, memory.getInt("javaMb"));
        assertEquals(210, memory.getInt("nativeMb"));
        assertEquals(391, memory.getInt("pssMb"));
        assertEquals(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN, state.getInt("trimLevel"));
    }

    /**
     * Taking it reads the process's every mapping: not for every save. The screens' and the player's saves have the cheap reading
     * only (see ProcessMemory#putUsage); a trim and a worker's start or end take it.
     */
    @Test
    public void theMemorysSummaryIsntTakenForEverySave() throws Exception {
        int[] summaries = {0};
        LastState.sMemorySummary = () -> memory(53 + summaries[0]++, 210, 391);

        LastState.onActivity(getContext(), "ModernBrowseActivity", "resumed", false);
        LastState.onActivity(getContext(), "ModernBrowseActivity", "paused", true);
        LastState.onActivity(getContext(), "ModernPlaybackActivity", "resumed", false);
        LastState.onPlayer(getContext(), true, true);
        mNow[0] += 60_000;
        LastState.onPlayer(getContext(), true, false);

        assertEquals(0, summaries[0]);
        assertFalse(LastState.find(getContext(), 100, T0 + mNow[0]).has("memory"));

        LastState.onTrimMemory(getContext(), ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW);
        assertEquals(1, summaries[0]);

        LastState.onBackgroundWork(getContext());
        assertEquals(2, summaries[0]);
        assertEquals(54, LastState.find(getContext(), 100, T0 + mNow[0]).getJSONObject("memory").getInt("javaMb"));
    }

    /**
     * Where it can't be read (e.g. Android doesn't tell it), the state is saved without it
     */
    @Test
    public void aStateIsSavedWithoutAMemoryThatCantBeRead() throws Exception {
        LastState.sMemorySummary = () -> null;

        LastState.onActivity(getContext(), "ModernBrowseActivity", "stopped", false);
        LastState.onTrimMemory(getContext(), ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN);

        JSONObject state = LastState.find(getContext(), 100, T0 + 1_000);
        assertNotNull(state);
        assertEquals(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN, state.getInt("trimLevel"));
        assertFalse(state.has("memory"));
    }

    /**
     * 3VJH4Y29 #1: a process with no screen died 38 minutes after it started, and nothing said what it was started for or what ran
     * in it. Its state has the first component it ran, the workers running and the last one's heap.
     */
    @Test
    public void aProcessWithNoScreenTellsWhatItRan() throws Exception {
        BackgroundWork.sClock = () -> mNow[0];
        BackgroundWork.sProcessStart = () -> -420;
        BackgroundWork.sHeap = () -> new long[]{48, 384};

        BackgroundWork.Run run = BackgroundWork.start(null, "UpdateChannelsWorker");
        mNow[0] += 90_000;
        LastState.onBackgroundWork(getContext());

        JSONObject running = LastState.find(getContext(), 100, T0 + mNow[0]);
        assertEquals("none", running.getString("activity"));
        assertEquals("worker UpdateChannelsWorker", running.getString("startedBy"));
        assertEquals(420, running.getLong("startedByAfterMs"));
        assertEquals("UpdateChannelsWorker", running.getJSONArray("workers").getJSONObject(0).getString("name"));
        assertEquals(90_000, running.getJSONArray("workers").getJSONObject(0).getLong("ms"));
        assertFalse(running.has("lastWork"));

        BackgroundWork.sHeap = () -> new long[]{352, 384};
        run.end("time_limit", 7);
        mNow[0] += 2_000;
        LastState.onBackgroundWork(getContext());

        JSONObject ended = LastState.find(getContext(), 100, T0 + mNow[0]);
        JSONObject lastWork = ended.getJSONObject("lastWork");
        assertFalse(ended.has("workers"));
        assertEquals("UpdateChannelsWorker", lastWork.getString("name"));
        assertEquals("time_limit", lastWork.getString("ended"));
        assertEquals(90_000, lastWork.getLong("tookMs"));
        assertEquals(7, lastWork.getInt("rows"));
        assertEquals(48, lastWork.getLong("heapBeforeMb"));
        assertEquals(352, lastWork.getLong("heapUsedMb"));
        assertEquals(384, lastWork.getLong("heapMaxMb"));
        assertEquals(2_000, lastWork.getLong("agoMs"));
    }

    private static JSONObject memory(int javaMb, int nativeMb, int pssMb) {
        try {
            return new JSONObject().put("javaMb", javaMb).put("nativeMb", nativeMb).put("pssMb", pssMb);
        } catch (org.json.JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }
}
