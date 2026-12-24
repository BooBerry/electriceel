package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.upstream.Allocator;
import com.google.android.exoplayer2.upstream.DefaultAllocator;
import com.liskovsoft.sharedutils.rx.RxHelper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * What the app's heap holds, as far as the app can count it, for a failure's and a start's state (see DeviceCapabilities#buildState):
 * the players' buffers, the players and the threads alive, and the rows of videos its screens keep.<br/>
 * A heap that fills said how full it was and nothing of what with: KZT4NKF7 #43-#44 had 277 then 374 of 384 MB four minutes apart
 * with nothing buffered, on videos of 2 Mbit/s whose whole buffer is 25 MB (SmartTube #6630 grows the same 24 MB a minute). The buffers
 * are the one big thing known to be there: with them counted, a heap they don't explain is something else's, and the players, threads
 * and rows are what could be left behind.<br/>
 * Told on the main thread (a player made or released), read on the thread that writes a failure.
 */
public final class HeapContents {
    /**
     * The thread names with the most threads, told with a state (see #buildThreads)
     */
    static final int MAX_THREAD_GROUPS = 8;
    /**
     * A thread's name is told up to this length
     */
    static final int MAX_THREAD_NAME_LENGTH = 40;
    /**
     * The task pool's threads (RxJava's io scheduler, see RxHelper): this many or more, what they wait on is told (see #buildRxPoolWaits)
     */
    static final String RX_POOL_NAME = "RxCachedThreadScheduler";
    @VisibleForTesting
    static final int RX_POOL_TOLD = 40;
    /**
     * The places the pool's threads wait in, the most told (see #buildRxPoolWaits)
     */
    static final int MAX_RX_POOL_WAITS = 5;
    /**
     * The pool's threads whose stacks are read, at most, and how long what they're at is kept: this runs on the main thread (see
     * DeviceCapabilities#buildStartState), and a stack is read by suspending its thread
     */
    static final int MAX_RX_POOL_SAMPLED = 16;
    private static final long RX_POOL_SAMPLE_MS = 30_000;
    @Nullable
    private static List<String> sRxPoolSample;
    private static long sRxPoolSampledMs = -1;
    /**
     * A heap that holds this much is told with a start that played too (see #isHigh): about what the buffer of a 4K video and the
     * rest of the app come to, 137 MB at the 95th percentile of the failures of December 2026
     */
    private static final long HIGH_BYTES = 150 * 1024 * 1024L;
    private static final int MEGABYTE = 1024 * 1024;
    /**
     * Of a thread with no name
     */
    private static final String UNNAMED = "unnamed";
    private static final List<PlayerRef> sPlayers = new ArrayList<>();
    private static int sMade;
    private static int sReleased;
    @Nullable
    private static volatile Rows sRows;
    @VisibleForTesting
    static Threads sThreads = HeapContents::getThreadNames;
    /**
     * Of each of the task pool's threads, where it is, e.g. "WAITING at FormatInfoWrapper.takeLock < FormatInfoWrapper.getFormatInfo"
     * (see #describePoolThreads)
     */
    @VisibleForTesting
    static Threads sRxPoolThreads = HeapContents::describePoolThreads;
    @VisibleForTesting
    static Memory sMemory = HeapContents::getMemory;

    /**
     * The rows of videos the app's screens keep (a section's, the player's suggestions, a search's)
     */
    public interface Rows {
        /**
         * @return the rows alive, and the videos in them
         */
        int[] count();
    }

    @VisibleForTesting
    interface Threads {
        List<String> getNames();
    }

    @VisibleForTesting
    interface Memory {
        /**
         * @return the heap's bytes in use, and the most it may grow to
         */
        long[] get();
    }

    /**
     * A player made, weakly: one the collector took isn't alive
     */
    private static final class PlayerRef {
        final WeakReference<Object> player;
        final WeakReference<Allocator> allocator;
        boolean isReleased;

        PlayerRef(Object player, Allocator allocator) {
            this.player = new WeakReference<>(player);
            this.allocator = new WeakReference<>(allocator);
        }

        /**
         * The player, or its buffer: a load that goes on after its release keeps the buffer
         */
        boolean isAlive() {
            return player.get() != null || allocator.get() != null;
        }
    }

    private HeapContents() {
    }

    /**
     * @param allocator of the player's buffer (see LoadControl#getAllocator)
     */
    public static synchronized void onPlayerMade(Object player, Allocator allocator) {
        prune();
        sMade++;
        sPlayers.add(new PlayerRef(player, allocator));
    }

    /**
     * The player was released: its buffer is let go of (see DefaultLoadControl#onReleased)
     */
    public static synchronized void onPlayerReleased(Object player) {
        for (PlayerRef ref : sPlayers) {
            if (ref.player.get() == player && !ref.isReleased) {
                ref.isReleased = true;
                sReleased++;
                return;
            }
        }
    }

    /**
     * A player made and not released yet
     */
    static synchronized boolean hasOpenPlayer() {
        return sMade > sReleased;
    }

    /**
     * @param rows null for none
     */
    public static void setRows(@Nullable Rows rows) {
        sRows = rows;
    }

    /**
     * Whether the heap holds a lot (see HIGH_BYTES), or half of what it may grow to when that's less: its contents are worth telling
     * with a start that played (see VideoStarts#build), which has no state otherwise
     */
    static boolean isHigh() {
        long[] memory = sMemory.get();

        return memory[0] >= Math.min(HIGH_BYTES, memory[1] / 2);
    }

    /**
     * bufferMb, what the players' buffers hold of media (see Allocator#getTotalBytesAllocated), and pooledMb, what they keep to hold
     * the next (see DefaultAllocator#getTotalBytesPooled): both are the heap's. players: made since the process started, open (made
     * and not released), and alive (not collected yet, released or not: a released one stays till the collector comes, one that
     * stays for good is kept by something). threads, and threadGroups, the names with the most of them (see #buildThreads). rows and
     * rowVideos: the rows of videos the screens keep and the videos in them, left out before the first row is made. rxOverflow: who gave
     * the task pool more than it takes in the last minute (see RxHelper#describeOverflow), left out for none.
     */
    public static JSONObject build() throws JSONException {
        JSONObject result = new JSONObject();
        long allocatedBytes = 0;
        long pooledBytes = 0;
        int alive = 0;
        int made;
        int open;

        synchronized (HeapContents.class) {
            prune();
            made = sMade;
            open = sMade - sReleased;

            for (PlayerRef ref : sPlayers) {
                alive++;
                Allocator allocator = ref.allocator.get();

                if (allocator != null) {
                    allocatedBytes += allocator.getTotalBytesAllocated();
                    pooledBytes += allocator instanceof DefaultAllocator ? ((DefaultAllocator) allocator).getTotalBytesPooled() : 0;
                }
            }
        }

        result.put("bufferMb", allocatedBytes / MEGABYTE);
        result.put("pooledMb", pooledBytes / MEGABYTE);

        JSONObject players = new JSONObject();
        players.put("made", made);
        players.put("open", open);
        players.put("alive", alive);
        result.put("players", players);

        buildThreads(result);

        Rows rows = sRows;
        int[] counts = rows != null ? rows.count() : null;

        if (counts != null && counts.length == 2) {
            result.put("rows", counts[0]);
            result.put("rowVideos", counts[1]);
        }

        return result;
    }

    /**
     * threads, how many the process has, and threadGroups, the MAX_THREAD_GROUPS names with the most as {name, count}, most first: a
     * name is told up to its first space with its numbers as # (see #groupName), so the threads of a pool are one group. Threads left
     * behind (a player's, a load's, a connection's) are many of one name. Only the names told are scrubbed as an error's text is (see
     * Scrubber): a few, where the process has hundreds of threads and this runs on the main thread.
     */
    private static void buildThreads(JSONObject result) throws JSONException {
        List<String> names = sThreads.getNames();
        Map<String, Integer> counts = new HashMap<>();

        for (String name : names) {
            String group = groupName(name);
            Integer count = counts.get(group);
            counts.put(group, count != null ? count + 1 : 1);
        }

        List<Map.Entry<String, Integer>> groups = new ArrayList<>(counts.entrySet());
        // The most first, the ones of as many by name: the same threads give the same list
        Collections.sort(groups, (a, b) -> !a.getValue().equals(b.getValue())
                ? b.getValue() - a.getValue() : a.getKey().compareTo(b.getKey()));

        JSONArray threadGroups = new JSONArray();

        for (int i = 0; i < groups.size() && i < MAX_THREAD_GROUPS; i++) {
            String name = Scrubber.scrub(groups.get(i).getKey());
            JSONObject group = new JSONObject();
            group.put("name", name != null && !name.isEmpty() ? name : UNNAMED);
            group.put("count", groups.get(i).getValue());
            threadGroups.put(group);
        }

        result.put("threads", names.size());
        result.put("threadGroups", threadGroups);
        String overflow = RxHelper.describeOverflow();

        if (overflow != null) {
            result.put("rxOverflow", overflow);
        }

        Integer poolCount = counts.get(groupName(RX_POOL_NAME + "-1"));

        if (poolCount != null && poolCount >= RX_POOL_TOLD) {
            buildRxPoolWaits(result);
        }
    }

    /**
     * rxPoolWaits, of RX_POOL_TOLD of the task pool's threads or more: the MAX_RX_POOL_WAITS places the most of them are at, as {at (its
     * state and the app's first two frames, or the first frame for a thread with none of the app's, e.g. one idle in the pool), count},
     * most first. 7M7S5ZEG #1: 78 RxCachedThreadScheduler threads at a browse screen with no player, KPPJA1QV #2: 68, RD8B8MR7: 46, and
     * nothing told what they waited on.
     */
    private static void buildRxPoolWaits(JSONObject result) throws JSONException {
        Map<String, Integer> counts = new HashMap<>();

        for (String at : sRxPoolThreads.getNames()) {
            Integer count = counts.get(at);
            counts.put(at, count != null ? count + 1 : 1);
        }

        List<Map.Entry<String, Integer>> places = new ArrayList<>(counts.entrySet());
        Collections.sort(places, (a, b) -> !a.getValue().equals(b.getValue())
                ? b.getValue() - a.getValue() : a.getKey().compareTo(b.getKey()));
        JSONArray waits = new JSONArray();

        for (int i = 0; i < places.size() && i < MAX_RX_POOL_WAITS; i++) {
            JSONObject place = new JSONObject();
            place.put("at", Scrubber.scrub(places.get(i).getKey()));
            place.put("count", places.get(i).getValue());
            waits.put(place);
        }

        result.put("rxPoolWaits", waits);
    }

    /**
     * Of the task pool's threads (see RX_POOL_NAME), MAX_RX_POOL_SAMPLED at most, where each is: its state, then the app's first two
     * frames (see #describeFrames), e.g. "WAITING at FormatInfoWrapper.takeLock < FormatInfoWrapper.getFormatInfo". Read only with many
     * of them, and kept RX_POOL_SAMPLE_MS: only their stacks are read, not every thread's. The ones that run or wait for a lock first:
     * KBRKV6MW's and 3VXG8AVE's first ones were all idle in the pool ("Unsafe.park"), and said nothing.
     */
    private static synchronized List<String> describePoolThreads() {
        long nowMs = SystemClock.elapsedRealtime();

        if (sRxPoolSample != null && nowMs - sRxPoolSampledMs < RX_POOL_SAMPLE_MS) {
            return sRxPoolSample;
        }

        List<Thread> threads = new ArrayList<>();
        int busy = 0;

        for (Thread thread : getThreads()) {
            if (thread.getName() != null && thread.getName().startsWith(RX_POOL_NAME)) {
                Thread.State state = thread.getState();
                boolean isBusy = state == Thread.State.RUNNABLE || state == Thread.State.BLOCKED;
                threads.add(isBusy ? busy++ : threads.size(), thread);
            }
        }

        List<String> result = new ArrayList<>();

        for (int i = 0; i < threads.size() && i < MAX_RX_POOL_SAMPLED; i++) {
            Thread thread = threads.get(i);
            result.add(thread.getState() + " at " + describeFrames(thread.getStackTrace()));
        }

        sRxPoolSample = result;
        sRxPoolSampledMs = nowMs;

        return result;
    }

    /**
     * Every thread of the process, from its topmost group down
     */
    private static List<Thread> getThreads() {
        ThreadGroup group = Thread.currentThread().getThreadGroup();

        while (group != null && group.getParent() != null) {
            group = group.getParent();
        }

        List<Thread> result = new ArrayList<>();

        if (group == null) {
            return result;
        }

        Thread[] threads = new Thread[group.activeCount() + 16];
        int count = group.enumerate(threads, true);

        while (count >= threads.length) {
            threads = new Thread[threads.length * 2];
            count = group.enumerate(threads, true);
        }

        for (int i = 0; i < count; i++) {
            result.add(threads[i]);
        }

        return result;
    }

    /**
     * The app's first two frames (com.liskovsoft's, not RxJava's helpers), e.g. "FormatInfoWrapper.takeLock < FormatInfoWrapper
     * .getFormatInfo"; the first frame of all when none is the app's (e.g. a thread idle in the pool)
     */
    @VisibleForTesting
    static String describeFrames(StackTraceElement[] stack) {
        StringBuilder result = new StringBuilder();
        int found = 0;

        for (StackTraceElement frame : stack) {
            String className = frame.getClassName();

            if (!className.startsWith("com.liskovsoft.") || className.startsWith("com.liskovsoft.sharedutils.rx.")) {
                continue;
            }

            String simpleName = className.substring(className.lastIndexOf('.') + 1);
            int inner = simpleName.indexOf('$');
            simpleName = inner > 0 ? simpleName.substring(0, inner) : simpleName;
            result.append(found > 0 ? " < " : "").append(simpleName).append('.').append(frame.getMethodName());

            if (++found == 2) {
                break;
            }
        }

        if (found > 0) {
            return result.toString();
        }

        if (stack.length == 0) {
            return "no frame";
        }

        String className = stack[0].getClassName();

        return className.substring(className.lastIndexOf('.') + 1) + "." + stack[0].getMethodName();
    }

    /**
     * A thread's name without what tells its threads apart, or where it connects to: up to its first space ("OkHttp
     * https://host/..." and "OkHttp ConnectionPool" are OkHttp's), its numbers as # ("pool-3-thread-1" is "pool-#-thread-#"), cut to
     * MAX_THREAD_NAME_LENGTH. Read a character at a time: once for each of the process's threads.
     */
    @VisibleForTesting
    static String groupName(@Nullable String name) {
        String trimmed = name != null ? name.trim() : "";
        StringBuilder result = new StringBuilder();
        boolean isInNumber = false;

        for (int i = 0; i < trimmed.length() && result.length() < MAX_THREAD_NAME_LENGTH; i++) {
            char c = trimmed.charAt(i);

            if (c == ' ') {
                break;
            }

            boolean isDigit = c >= '0' && c <= '9';

            if (!isDigit) {
                result.append(c);
            } else if (!isInNumber) {
                result.append('#');
            }

            isInNumber = isDigit;
        }

        return result.length() > 0 ? result.toString() : UNNAMED;
    }

    /**
     * Of every thread of the process, from its topmost group down
     */
    private static List<String> getThreadNames() {
        ThreadGroup group = Thread.currentThread().getThreadGroup();

        while (group != null && group.getParent() != null) {
            group = group.getParent();
        }

        List<String> result = new ArrayList<>();

        if (group == null) {
            return result;
        }

        Thread[] threads = new Thread[group.activeCount() + 16];
        int count = group.enumerate(threads, true);

        // Some started meanwhile: they filled the array, and the rest was left out
        while (count >= threads.length) {
            threads = new Thread[threads.length * 2];
            count = group.enumerate(threads, true);
        }

        for (int i = 0; i < count; i++) {
            result.add(threads[i].getName());
        }

        return result;
    }

    private static long[] getMemory() {
        Runtime runtime = Runtime.getRuntime();

        return new long[]{runtime.totalMemory() - runtime.freeMemory(), runtime.maxMemory()};
    }

    /**
     * The players the collector took are gone, released or not
     */
    private static void prune() {
        for (Iterator<PlayerRef> it = sPlayers.iterator(); it.hasNext(); ) {
            if (!it.next().isAlive()) {
                it.remove();
            }
        }
    }

    @VisibleForTesting
    static synchronized void resetForTesting() {
        sPlayers.clear();
        sMade = 0;
        sReleased = 0;
        sRows = null;
        sThreads = HeapContents::getThreadNames;
        sRxPoolThreads = HeapContents::describePoolThreads;
        sRxPoolSample = null;
        sRxPoolSampledMs = -1;
        sMemory = HeapContents::getMemory;
    }
}
