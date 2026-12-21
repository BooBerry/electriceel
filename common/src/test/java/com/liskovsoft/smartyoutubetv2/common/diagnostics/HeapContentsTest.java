package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.upstream.Allocation;
import com.google.android.exoplayer2.upstream.DefaultAllocator;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * KZT4NKF7 #43-#44: a heap at 277 then 374 of 384 MB with nothing buffered, and nothing said what it held. A state says what the
 * app can count of it: the players' buffers, the players and threads alive, the rows of videos kept.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class HeapContentsTest {
    private static final int MEGABYTE = 1024 * 1024;
    /**
     * The players and allocators the test made: kept, or the collector could take them before they're counted
     */
    private final List<Object> mKept = new ArrayList<>();

    @Before
    public void setUp() {
        HeapContents.resetForTesting();
        HeapContents.sThreads = () -> Arrays.asList("main", "FinalizerDaemon");
    }

    @After
    public void tearDown() {
        HeapContents.resetForTesting();
    }

    /**
     * What a player's buffer holds and what it keeps for the next samples are both the heap's
     */
    @Test
    public void thePlayersBuffersAreCounted() throws Exception {
        DefaultAllocator allocator = allocator();
        player(allocator);
        Allocation[] allocations = allocate(allocator, 3 * MEGABYTE);
        // Played past: back to the allocator, which keeps them
        allocator.release(Arrays.copyOf(allocations, allocations.length / 3));

        JSONObject heap = HeapContents.build();

        assertEquals(2, heap.getInt("bufferMb"));
        assertEquals(1, heap.getInt("pooledMb"));
        assertEquals(1, heap.getJSONObject("players").getInt("made"));
        assertEquals(1, heap.getJSONObject("players").getInt("open"));
        assertEquals(1, heap.getJSONObject("players").getInt("alive"));
    }

    /**
     * The buffers of every player alive count, a card's preview beside the player's
     */
    @Test
    public void everyPlayersBufferIsCounted() throws Exception {
        DefaultAllocator first = allocator();
        DefaultAllocator second = allocator();
        player(first);
        player(second);
        allocate(first, 2 * MEGABYTE);
        allocate(second, 5 * MEGABYTE);

        JSONObject heap = HeapContents.build();

        assertEquals(7, heap.getInt("bufferMb"));
        assertEquals(2, heap.getJSONObject("players").getInt("alive"));
    }

    /**
     * A released player isn't open, and is alive till the collector takes it: one that stays is kept by something
     */
    @Test
    public void aReleasedPlayerIsntOpen() throws Exception {
        DefaultAllocator allocator = allocator();
        Object player = player(allocator);

        HeapContents.onPlayerReleased(player);
        // Told twice (e.g. an engine restart's release, then the screen's): one player
        HeapContents.onPlayerReleased(player);

        JSONObject players = HeapContents.build().getJSONObject("players");

        assertEquals(1, players.getInt("made"));
        assertEquals(0, players.getInt("open"));
        assertEquals(1, players.getInt("alive"));
    }

    /**
     * Threads left behind are many of one name: the names with the most are told, a pool's threads as one
     */
    @Test
    public void theThreadsAreToldByTheirNames() throws Exception {
        List<String> names = new ArrayList<>(Arrays.asList("main", "ExoPlayerImplInternal:Handler", "OkHttp ConnectionPool",
                "OkHttp https://rr3---sn-4g5e6nzl.googlevideo.com/...", "OkHttp www.youtube.com"));

        for (int i = 1; i <= 12; i++) {
            names.add("Loader:ChunkSampleStream");
            names.add("RxCachedThreadScheduler-" + i);
        }

        HeapContents.sThreads = () -> names;

        JSONObject heap = HeapContents.build();
        JSONArray groups = heap.getJSONArray("threadGroups");

        assertEquals(29, heap.getInt("threads"));
        assertEquals("Loader:ChunkSampleStream", groups.getJSONObject(0).getString("name"));
        assertEquals(12, groups.getJSONObject(0).getInt("count"));
        assertEquals("RxCachedThreadScheduler-#", groups.getJSONObject(1).getString("name"));
        assertEquals(12, groups.getJSONObject(1).getInt("count"));
        // Whatever host each talks to
        assertEquals("OkHttp", groups.getJSONObject(2).getString("name"));
        assertEquals(3, groups.getJSONObject(2).getInt("count"));
        assertEquals(5, groups.length());
    }

    /**
     * Only the names with the most threads are told
     */
    @Test
    public void theThreadGroupsToldAreFew() throws Exception {
        List<String> names = new ArrayList<>();

        for (char letter = 'a'; letter <= 'z'; letter++) {
            names.add("worker " + letter); // one group
            names.add(letter + "-thread");
        }

        HeapContents.sThreads = () -> names;

        JSONArray groups = HeapContents.build().getJSONArray("threadGroups");

        assertEquals(HeapContents.MAX_THREAD_GROUPS, groups.length());
        assertEquals("worker", groups.getJSONObject(0).getString("name"));
        assertEquals(26, groups.getJSONObject(0).getInt("count"));
        // The ones of as many threads, by name
        assertEquals("a-thread", groups.getJSONObject(1).getString("name"));
    }

    /**
     * A name says neither which of a pool's threads it is, nor an address
     */
    @Test
    public void aThreadsNameIsItsGroups() {
        assertEquals("pool-#-thread-#", HeapContents.groupName("pool-3-thread-12"));
        assertEquals("OkHttp", HeapContents.groupName("OkHttp https://www.youtube.com/..."));
        assertEquals("AsyncTask", HeapContents.groupName("AsyncTask #4"));
        assertEquals("Binder:#_#", HeapContents.groupName("Binder:12345_3"));
        assertEquals("#.#.#.#", HeapContents.groupName("192.168.1.20"));
        assertEquals("unnamed", HeapContents.groupName(""));
        assertEquals("unnamed", HeapContents.groupName(null));
        assertEquals(HeapContents.MAX_THREAD_NAME_LENGTH,
                HeapContents.groupName("a-thread-with-a-name-that-goes-on-and-on-and-on-for-far-too-long").length());
    }

    /**
     * The rows of videos the screens keep, once a screen made one
     */
    @Test
    public void theRowsAreCountedOnceThereAreSome() throws Exception {
        assertFalse(HeapContents.build().has("rows"));

        HeapContents.setRows(() -> new int[]{42, 980});

        JSONObject heap = HeapContents.build();

        assertEquals(42, heap.getInt("rows"));
        assertEquals(980, heap.getInt("rowVideos"));
    }

    /**
     * A heap that holds a lot, or half of a small one: its contents are told with a start that played
     */
    @Test
    public void aHeapIsHighByItsSize() {
        HeapContents.sMemory = () -> new long[]{149L * MEGABYTE, 512L * MEGABYTE};
        assertFalse(HeapContents.isHigh());

        HeapContents.sMemory = () -> new long[]{150L * MEGABYTE, 512L * MEGABYTE};
        assertTrue(HeapContents.isHigh());

        // Half of what it may grow to
        HeapContents.sMemory = () -> new long[]{127L * MEGABYTE, 256L * MEGABYTE};
        assertFalse(HeapContents.isHigh());

        HeapContents.sMemory = () -> new long[]{128L * MEGABYTE, 256L * MEGABYTE};
        assertTrue(HeapContents.isHigh());
    }

    private DefaultAllocator allocator() {
        DefaultAllocator allocator = new DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE);
        mKept.add(allocator);

        return allocator;
    }

    private Object player(DefaultAllocator allocator) {
        Object player = new Object();
        mKept.add(player);
        HeapContents.onPlayerMade(player, allocator);

        return player;
    }

    private static Allocation[] allocate(DefaultAllocator allocator, int bytes) {
        Allocation[] allocations = new Allocation[bytes / C.DEFAULT_BUFFER_SEGMENT_SIZE];

        for (int i = 0; i < allocations.length; i++) {
            allocations[i] = allocator.allocate();
        }

        return allocations;
    }

    /**
     * 7M7S5ZEG #1: 78 RxCachedThreadScheduler threads at a browse screen with no player, and nothing told what they waited on. With
     * RX_POOL_TOLD of them or more, the places the most wait at are told.
     */
    @Test
    public void manyPoolThreadsTellWhereTheyWait() throws Exception {
        java.util.List<String> names = new java.util.ArrayList<>();

        for (int i = 0; i < HeapContents.RX_POOL_TOLD; i++) {
            names.add("RxCachedThreadScheduler-" + i);
        }

        HeapContents.sThreads = () -> names;
        java.util.List<String> places = new java.util.ArrayList<>();

        for (int i = 0; i < 30; i++) {
            places.add("WAITING at FormatInfoWrapper.takeLock < FormatInfoWrapper.getFormatInfo");
        }

        for (int i = 0; i < 10; i++) {
            places.add("TIMED_WAITING at Unsafe.park");
        }

        HeapContents.sRxPoolThreads = () -> places;
        JSONArray waits = HeapContents.build().getJSONArray("rxPoolWaits");

        assertEquals(2, waits.length());
        assertEquals("WAITING at FormatInfoWrapper.takeLock < FormatInfoWrapper.getFormatInfo", waits.getJSONObject(0).getString("at"));
        assertEquals(30, waits.getJSONObject(0).getInt("count"));
        assertEquals(10, waits.getJSONObject(1).getInt("count"));

        // Fewer: not told
        names.remove(0);
        assertFalse(HeapContents.build().has("rxPoolWaits"));
    }

    @Test
    public void framesAreTheAppsFirstTwo() {
        StackTraceElement[] stack = {
                new StackTraceElement("sun.misc.Unsafe", "park", null, -1),
                new StackTraceElement("com.liskovsoft.sharedutils.rx.RxHelper", "lambda$create$0", null, -1),
                new StackTraceElement("com.liskovsoft.youtubeapi.service.internal.FormatInfoWrapper", "takeLock", null, -1),
                new StackTraceElement("com.liskovsoft.youtubeapi.service.internal.FormatInfoWrapper$1", "getFormatInfo", null, -1),
                new StackTraceElement("com.liskovsoft.app.Other", "run", null, -1)};

        assertEquals("FormatInfoWrapper.takeLock < FormatInfoWrapper.getFormatInfo", HeapContents.describeFrames(stack));
        assertEquals("Unsafe.park", HeapContents.describeFrames(new StackTraceElement[]{stack[0]}));
    }
}
