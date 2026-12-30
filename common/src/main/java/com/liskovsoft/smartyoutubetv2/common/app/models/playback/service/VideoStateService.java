package com.liskovsoft.smartyoutubetv2.common.app.models.playback.service;

import android.annotation.SuppressLint;
import android.content.Context;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs.ProfileChangeListener;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static java.nio.charset.StandardCharsets.UTF_8;

public class VideoStateService implements ProfileChangeListener {
    @SuppressLint("StaticFieldLeak")
    private static VideoStateService sInstance;
    private static final int LOW_RAM_STATE_MAX_SIZE = 500;
    private static final int HIGH_RAM_STATE_MAX_SIZE = 5_000;
    private static final long TEST_WRITE_TIMEOUT_MS = 1_000;
    // Don't store state inside Video object.
    // As one video might correspond to multiple Video objects.
    //private final Map<String, State> mStates = Helpers.createLRUMap(MAX_PERSISTENT_STATE_SIZE);
    private final List<State> mStates;
    /**
     * Of mStates, by the video's id: null when they changed since it was made (see getByVideoId)
     */
    @Nullable
    private Map<String, State> mStatesById;
    private final Object mStatesByIdLock = new Object();
    private final int mMaxSize;
    private final AppPrefs mPrefs;
    private static final String DELIM = "&si;";
    private static final byte[] DELIM_BYTES = DELIM.getBytes(UTF_8);
    private static final byte[] STATE_DELIM_BYTES = State.DELIM.getBytes(UTF_8);
    private static final byte[] DATA_DELIM_BYTES = "%OB%".getBytes(UTF_8); // Helpers.mergeData's
    private static final byte[] NULL_BYTES = "null".getBytes(UTF_8);
    private boolean mIsHistoryBroken;
    // The history is written off the main thread, one write at a time, in order
    private final ExecutorService mPersistExecutor = Executors.newSingleThreadExecutor();
    // Reading the history waits for a write of it to finish
    private final Object mFileLock = new Object();
    private final Runnable mPersistStateInt = () -> persistStateInt();

    private VideoStateService(Context context) {
        mPrefs = AppPrefs.instance(context);
        mPrefs.addListener(this);
        mMaxSize = Utils.isEnoughRam() ? HIGH_RAM_STATE_MAX_SIZE : LOW_RAM_STATE_MAX_SIZE;
        mStates = Helpers.createSafeLRUList(mMaxSize);
        restoreState();
    }

    public static VideoStateService instance(Context context) {
        if (sInstance == null && context != null) {
            sInstance = new VideoStateService(context.getApplicationContext());
        }

        return sInstance;
    }

    /**
     * The next instance reads the saved states again. A write under way finishes first, so it can't land in the next test.
     */
    static void resetInstanceForTesting() throws InterruptedException {
        if (sInstance != null) {
            sInstance.mPrefs.removeListener(sInstance);
            sInstance.mPersistExecutor.shutdown();
            sInstance.mPersistExecutor.awaitTermination(TEST_WRITE_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        }

        sInstance = null;
    }

    public List<State> getStates() {
        return mStates;
    }

    public @Nullable State getLastState() {
        if (isEmpty()) {
            return null;
        }

        return mStates.get(mStates.size() - 1);
    }

    /**
     * FIX: by a map: each card of a row looks its video up (see VideoGroup.syncWithApp), and with up to 5,000 states each looked
     * through them, on the main thread: 215 cards filtered again held it for 516 ms, 31 frames dropped (RWE20VR3 #1)
     */
    public State getByVideoId(String videoId) {
        synchronized (mStatesByIdLock) {
            if (mStatesById == null) {
                mStatesById = new HashMap<>(mStates.size() * 2);

                for (State state : mStates) {
                    // The first one of a video, as before (a mix and the video itself have one each, see Video.equals)
                    if (!mStatesById.containsKey(state.video.videoId)) {
                        mStatesById.put(state.video.videoId, state);
                    }
                }
            }

            return mStatesById.get(videoId);
        }
    }

    /**
     * After each change of mStates
     */
    private void onStatesChanged() {
        synchronized (mStatesByIdLock) {
            mStatesById = null;
        }
    }

    public void removeByVideoId(String videoId) {
        Helpers.removeIf(mStates, state -> Helpers.equals(state.video.videoId, videoId));
        onStatesChanged();
        persistState();
    }

    public boolean isEmpty() {
        return mStates.isEmpty();
    }

    /**
     * A place YouTube isn't told, e.g. with the history paused or in incognito: it keeps the one it has (see State#notTold)
     */
    public State createUntoldState(Video video, long positionMs, long durationMs, float speed) {
        return State.notTold(video, positionMs, durationMs, speed, getByVideoId(video.videoId));
    }

    public void save(State state) {
        mStates.add(state);
        onStatesChanged();
        persistState();
    }

    public void clear() {
        mStates.clear();
        onStatesChanged();
        persistState();
    }

    public void setHistoryBroken(boolean isBroken) {
        mIsHistoryBroken = isBroken;
    }

    public boolean isHistoryBroken() {
        return mIsHistoryBroken;
    }

    private void restoreState() {
        mStates.clear();
        mIsHistoryBroken = false;
        byte[] data;

        synchronized (mFileLock) {
            data = mPrefs.getStateUpdaterBytes();
        }

        // Like Helpers.splitData: nothing
        if (data != null && !isBlank(data, 0, data.length)) {
            setStateData(data);
        }

        onStatesChanged();
    }

    /**
     * Takes the states as they are now, on the main thread, and writes them off it
     */
    private void persistStateInt() {
        List<State> states = new ArrayList<>(mStates);
        String key = mPrefs.getStateUpdaterKey();
        boolean isHistoryBroken = mIsHistoryBroken;

        mPersistExecutor.submit(() -> {
            try {
                String data = isHistoryBroken ? Helpers.mergeData(getStateData(states), isHistoryBroken)
                        : getStateData(states); // Eliminate additional string creation with the merge

                synchronized (mFileLock) {
                    mPrefs.setData(key, data);
                }
            } catch (OutOfMemoryError e) {
                // NOP
            }
        });
    }

    /**
     * Writes the states before the app finishes. The exit waits for the write, however long it takes (see awaitWrites): a second at
     * most, it lost where the last video was left on a slow disk.
     */
    public void persistNow() {
        persistState();
    }

    /**
     * Waits for the writes given before (see persistStateInt)
     */
    public void awaitWrites() {
        try {
            // After every write given before: there's one thread
            mPersistExecutor.submit(() -> {}).get();
        } catch (ExecutionException e) {
            e.printStackTrace();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void persistState() {
        // Changes made in one pass of the main thread are written once
        Utils.post(mPersistStateInt);
    }

    public static class State {
        private static final String DELIM = "&sf;";
        private static final float SAME_PLACE_PERCENT = 3; // places this close are taken for the same one
        public final Video video;
        public final long positionMs;
        public final long durationMs;
        public final float speed;
        /**
         * The progress it had when it was reset (see VideoMenuPresenter.resetProgress), or here before it was played without telling
         * YouTube (see notTold), -1 for neither. Saved past the others only when one of the two is known.
         */
        public final float resetPercent;
        /**
         * FIX (fork): the progress YouTube had then, -1 when not known: another one when it was played here with the history paused
         */
        public final float resetServicePercent;
        /**
         * That's by the time YouTube told, not by its card's percents, no less than 10%
         */
        public final boolean isResetPlaceKnown;
        /**
         * When it was saved, 0 when not known: read from the data of a version that didn't keep it
         */
        public final long timestamp;
        /**
         * Saved in this launch, not read from the data. Not told by the time: the clock may be behind (not set yet after a power loss).
         */
        public final boolean isOfThisLaunch;
        public State(Video video, long positionMs) {
            this(video, positionMs, -1);
        }

        public State(Video video, long positionMs, long durationMs) {
            this(video, positionMs, durationMs, 1.0f);
        }

        public State(Video video, long positionMs, long durationMs, float speed) {
            this(video, positionMs, durationMs, speed, -1);
        }

        public State(Video video, long positionMs, long durationMs, float speed, float resetPercent) {
            this(video, positionMs, durationMs, speed, resetPercent, -1, false);
        }

        public State(Video video, long positionMs, long durationMs, float speed, float resetPercent, float resetServicePercent,
                boolean isResetPlaceKnown) {
            this(video, positionMs, durationMs, speed, System.currentTimeMillis(), true, resetPercent, resetServicePercent, isResetPlaceKnown);
        }

        /**
         * Played without telling YouTube, e.g. with the history paused: with the places YouTube may still tell, its own and the one here
         * told before
         *
         * @param before the video's state till now
         */
        public static State notTold(Video video, long positionMs, long durationMs, float speed, @Nullable State before) {
            // Not known, e.g. Play from start in the menu
            long videoMs = durationMs > 0 ? durationMs : before != null && before.durationMs > 0 ? before.durationMs : video.getDurationMs();
            float percent = -1;
            float servicePercent = video.getServicePercent(videoMs);
            boolean isPlaceKnown = video.isServicePlaceKnown(videoMs);

            if (before != null && before.hasOldProgress()) {
                percent = before.resetPercent;

                // Not told, or one before it, the little a reset tells too: both of them stay
                if (servicePercent < 0 || video.isServiceProgressOld(before)) {
                    servicePercent = before.resetServicePercent;
                    isPlaceKnown = before.isResetPlaceKnown;
                }
            } else if (before != null && videoMs > 0) {
                percent = before.positionMs * 100f / videoMs;
            }

            return new State(video, positionMs, durationMs, speed, percent, servicePercent, isPlaceKnown);
        }

        /**
         * @param before the video's state till now
         */
        public static State reset(Video video, long durationMs, @Nullable State before) {
            float speed = before != null ? before.speed : 1.0f;
            float percent = Math.max(video.getProgressPercent(durationMs), 0);

            // FIX (fork): reset again, or played without telling YouTube: it may still tell the places before that
            if (before != null && before.hasOldProgress()) {
                State state = notTold(video, 0, durationMs, speed, before);

                return state.resetPercent >= 0 ? state
                        : new State(video, 0, durationMs, speed, percent, state.resetServicePercent, state.isResetPlaceKnown);
            }

            return new State(video, 0, durationMs, speed, percent, video.getServicePercent(durationMs), video.isServicePlaceKnown(durationMs));
        }

        /**
         * The same place, saved now
         */
        public State withSpeed(float speed) {
            return new State(video, positionMs, durationMs, speed, resetPercent, resetServicePercent, isResetPlaceKnown);
        }

        private State(Video video, long positionMs, long durationMs, float speed, long timestamp, boolean isOfThisLaunch, float resetPercent,
                float resetServicePercent, boolean isResetPlaceKnown) {
            this.resetPercent = resetPercent;
            this.resetServicePercent = resetServicePercent;
            this.isResetPlaceKnown = isResetPlaceKnown;
            this.video = video;
            this.positionMs = positionMs;
            this.durationMs = durationMs;
            this.speed = speed;
            this.timestamp = timestamp;
            this.isOfThisLaunch = isOfThisLaunch;
        }

        /**
         * YouTube's place in the item is newer than this one, e.g. watched on another device since
         */
        public boolean isOutdated(Video item) {
            // Web live position is broken. Ignore it.
            if (item.isLive || item.getPositionMs() <= 0) {
                return false;
            }

            // FIX: YouTube wasn't told this place (the history paused, incognito), or it was reset: a list loaded since told the one from
            // before again, taken for newer, and the video went back to it
            if (isOldProgress(item)) {
                return false;
            }

            float posPercents1 = positionMs * 100f / durationMs;
            float posPercents2 = item.getPositionMs() * 100f / item.getDurationMs();

            return (posPercents2 != 0 && Math.abs(posPercents1 - posPercents2) > SAME_PLACE_PERCENT) && timestamp < item.getPositionTimeMs();
        }

        public static State from(String spec) {
            if (spec == null) {
                return null;
            }

            return from(Helpers.split(spec, DELIM));
        }

        private static State from(String[] split) {
            String videoId = Helpers.parseStr(split, 0);
            long positionMs = Helpers.parseLong(split, 1);
            long durationMs = Helpers.parseLong(split, 2);
            float speed = Helpers.parseFloat(split, 3);
            long timestamp = Math.max(0, Helpers.parseLong(split, 4));

            Video video = Video.fromString(videoId);

            // backward compatibility
            if (video == null) {
                video = new Video();
                video.videoId = videoId;
            }

            if (durationMs == -1) {
                durationMs = video.getDurationMs();
            }

            if (durationMs > 0) {
                video.percentWatched = (positionMs * 100f) / durationMs;
            }

            float resetPercent = Helpers.parseFloat(split, 5, -1); // of upstream's too: the place YouTube still has

            // For a day it was saved where the time is since, e.g. "60.0": the time has no point
            if (split.length == 5 && split[4].contains(".")) {
                resetPercent = Helpers.parseFloat(split, 4, -1);
                timestamp = 0;
            }

            return new State(video, positionMs, durationMs, speed, timestamp, false, resetPercent,
                    Helpers.parseFloat(split, 6, -1), Helpers.parseBoolean(split, 7, false));
        }

        @NonNull
        @Override
        public String toString() {
            return !hasOldProgress() ? Helpers.merge(DELIM, video, positionMs, durationMs, speed, timestamp)
                    : Helpers.merge(DELIM, video, positionMs, durationMs, speed, timestamp, resetPercent, resetServicePercent, isResetPlaceKnown);
        }

        /**
         * Its progress was reset, and the one YouTube gives it is what's left of that: the little it's told (see
         * MediaServiceManager.resetHistoryPosition), or still the one before (e.g. a list not updated yet, or history paused). Any other
         * is from being watched since, on another device. The same for one played without telling YouTube (see notTold).
         */
        public boolean isOldProgress(Video item) {
            return isOldProgress(item.startTimeSeconds, item.percentWatched, item.getDurationMs());
        }

        /**
         * @param startSec 0 or less for not told
         */
        public boolean isOldProgress(int startSec, float percentWatched, long videoMs) {
            if (!hasOldProgress()) {
                return false;
            }

            long itemMs = videoMs > 0 ? videoMs : durationMs;

            if (isResetPosition(startSec, percentWatched, itemMs)) {
                return true;
            }

            float percent = startSec > 0 && itemMs > 0 ? startSec * 100_000f / itemMs : percentWatched;

            // FIX (fork): the little ignored is of a card that tells no time, as the player's (see Video.getPositionMs): a time past the
            // reset's is from being watched since
            if (startSec <= 0 && percent <= Video.MIN_WATCHED_PERCENT) {
                return true;
            }

            // Reset at YouTube's least with no place known, as any was before that: any place told as the least may be the one before
            if (!isResetPlaceKnown && percentWatched == Video.MIN_WATCHED_PERCENT
                    && (resetPercent == Video.MIN_WATCHED_PERCENT || resetServicePercent == Video.MIN_WATCHED_PERCENT)) {
                return true;
            }

            // The place before it here, or YouTube's
            return isOldPercent(percent);
        }

        private boolean isOldPercent(float percent) {
            return resetPercent >= 0 && Math.abs(percent - resetPercent) <= SAME_PLACE_PERCENT
                    || resetServicePercent >= 0 && Math.abs(percent - resetServicePercent) <= SAME_PLACE_PERCENT;
        }

        private boolean hasOldProgress() {
            return resetPercent >= 0 || resetServicePercent >= 0;
        }

        /**
         * FIX (fork): what a reset tells YouTube (see MediaServiceManager.resetHistoryPosition), rounded: of a clip shorter than 30 s
         * it's past the little ignored
         */
        private static boolean isResetPosition(int startSec, float percentWatched, long itemMs) {
            if (startSec > 0) {
                return startSec <= MediaServiceManager.RESET_POSITION_SEC;
            }

            return itemMs > 0 && Math.abs(percentWatched - MediaServiceManager.RESET_POSITION_SEC * 100_000f / itemMs) <= 1;
        }

        @Override
        public boolean equals(@Nullable Object obj) {
            if (obj instanceof State) {
                return Helpers.equals(video, ((State) obj).video);
            }

            return false;
        }

        /**
         * Equal videos have equal hash codes (Video.equals compares them)
         */
        @Override
        public int hashCode() {
            return video != null ? video.hashCode() : 0;
        }
    }

    @Override
    public void onProfileChanged() {
        restoreState();
    }

    /**
     * Read as Helpers.splitData, Helpers.split(DELIM) and State.from read the text, but from the bytes it's decoded from, over the cores:
     * decoding and splitting thousands of states took most of the restore. The delimiters are ASCII, so they split the UTF-8 bytes
     * where they split the text.
     */
    private void setStateData(byte[] data) {
        int chunkCount = Runtime.getRuntime().availableProcessors() * 4;
        int chunkSize = data.length / chunkCount + 1;
        int[][] delims = new int[chunkCount][];
        int[] dataDelims = new int[chunkCount];

        IntStream.range(0, chunkCount).parallel().forEach(i -> {
            int from = Math.min(data.length, i * chunkSize);
            int to = Math.min(data.length, from + chunkSize);
            delims[i] = findAll(data, DELIM_BYTES, from, to);
            dataDelims[i] = indexOf(data, DATA_DELIM_BYTES, from, to);
        });

        // The states, then whether the history is broken
        int end = data.length;

        for (int dataDelim : dataDelims) {
            if (dataDelim != -1) {
                end = dataDelim;
                int flagStart = dataDelim + DATA_DELIM_BYTES.length;
                int flagEnd = indexOf(data, DATA_DELIM_BYTES, flagStart, data.length);
                mIsHistoryBroken = Boolean.parseBoolean(new String(data, flagStart, (flagEnd != -1 ? flagEnd : data.length) - flagStart, UTF_8));
                break;
            }
        }

        // Like Helpers.parseStr and Helpers.split: no states
        if (isBlank(data, 0, end) || (end == NULL_BYTES.length && startsWith(data, NULL_BYTES, 0))) {
            return;
        }

        int count = 1;

        for (int[] chunk : delims) {
            for (int delim : chunk) {
                if (delim < end) {
                    count++;
                }
            }
        }

        int[] starts = new int[count];
        int[] ends = new int[count];
        int index = 0;
        int start = 0;

        for (int[] chunk : delims) {
            for (int delim : chunk) {
                if (delim < end) {
                    starts[index] = start;
                    ends[index++] = delim;
                    start = delim + DELIM_BYTES.length;
                }
            }
        }

        starts[index] = start;
        ends[index] = end;

        // Like String.split: no empty parts at the end
        while (count > 0 && starts[count - 1] == ends[count - 1]) {
            count--;
        }

        State[] parsed = new State[count];

        // Each has its own place, so they stay in order
        IntStream.range(0, count).parallel().forEach(i -> parsed[i] = parseState(data, starts[i], ends[i]));

        List<State> states = new ArrayList<>(parsed.length);

        for (State state : parsed) {
            if (state != null) {
                states.add(state);
            }
        }

        // Adding them one by one compares each with all the states before it, millions of times for thousands of states
        mStates.addAll(getLatestDistinct(states));
    }

    /**
     * State.from of the text in [start, end), split as Helpers.split splits it, so each part is decoded once
     */
    private static State parseState(byte[] data, int start, int end) {
        if (isBlank(data, start, end)) {
            return State.from(new String[0]);
        }

        int[] delims = findAll(data, STATE_DELIM_BYTES, start, end);
        String[] split = new String[delims.length + 1];
        int partStart = start;

        for (int i = 0; i < delims.length; i++) {
            split[i] = new String(data, partStart, delims[i] - partStart, UTF_8);
            partStart = delims[i] + STATE_DELIM_BYTES.length;
        }

        split[delims.length] = new String(data, partStart, end - partStart, UTF_8);
        int count = split.length;

        // Like String.split: no empty parts at the end
        while (count > 0 && split[count - 1].isEmpty()) {
            count--;
        }

        return State.from(count == split.length ? split : Arrays.copyOf(split, count));
    }

    /**
     * Where the target starts in [from, to)
     */
    private static int[] findAll(byte[] data, byte[] target, int from, int to) {
        List<Integer> found = new ArrayList<>();
        int last = Math.min(to, data.length - target.length + 1);
        byte first = target[0];

        for (int i = from; i < last; i++) {
            if (data[i] == first && startsWith(data, target, i)) {
                found.add(i);
                i += target.length - 1; // as String.split, though the delimiter can't overlap itself
            }
        }

        int[] result = new int[found.size()];

        for (int i = 0; i < result.length; i++) {
            result[i] = found.get(i);
        }

        return result;
    }

    /**
     * Where the target starts first in [from, to)
     */
    private static int indexOf(byte[] data, byte[] target, int from, int to) {
        int last = Math.min(to, data.length - target.length + 1);
        byte first = target[0];

        for (int i = from; i < last; i++) {
            if (data[i] == first && startsWith(data, target, i)) {
                return i;
            }
        }

        return -1;
    }

    private static boolean startsWith(byte[] data, byte[] target, int at) {
        for (int i = 0; i < target.length; i++) {
            if (data[at + i] != target[i]) {
                return false;
            }
        }

        return true;
    }

    /**
     * Like String.trim().isEmpty(): no char above a space. UTF-8 bytes of other chars are all above it.
     */
    private static boolean isBlank(byte[] data, int from, int to) {
        for (int i = from; i < to; i++) {
            if ((data[i] & 0xFF) > ' ') {
                return false;
            }
        }

        return true;
    }

    /**
     * The states the list keeps when they're added one by one: the last of the equal ones, in order, the latest that fit.
     * It holds one over its size, as it drops the eldest only when it's over its size before an add.
     */
    private List<State> getLatestDistinct(List<State> states) {
        Set<State> added = new HashSet<>();
        List<State> result = new ArrayList<>();

        for (int i = states.size() - 1; i >= 0 && result.size() <= mMaxSize; i--) {
            State state = states.get(i);

            if (added.add(state)) {
                result.add(state);
            }
        }

        Collections.reverse(result);

        return result;
    }

    private static String getStateData(List<State> states) {
        StringBuilder sb = new StringBuilder();

        for (State state : states) {
            if (sb.length() != 0) {
                sb.append(DELIM);
            }

            sb.append(state);
        }

        return sb.toString();
    }
}
