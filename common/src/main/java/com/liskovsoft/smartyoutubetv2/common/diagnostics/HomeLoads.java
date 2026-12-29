package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.os.Process;
import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import io.reactivex.Observable;

/**
 * How long Home took to show in this run: when each load began, YouTube's first page was in, the first rows were handed to the screen,
 * and their cards showed with their thumbnails (they're hidden till then, see CardHold). A user said Home took 8 s to load, and the time
 * could only be worked out from the warm-ups that follow the first rows (NP6NAV29).
 * <p>
 * And what the app looked up before it could show the first rows (see {@link #track}): which of them held Home, and for how long.
 * <p>
 * Kept: the run's first load, the one the user waits for from opening the app, and the last {@link #MAX_LAST_LOADS}. Nothing of what the
 * rows have. Any thread.
 */
public final class HomeLoads {
    static final int MAX_LAST_LOADS = 3;
    /**
     * Of a moment that hasn't come
     */
    public static final long NONE = -1;
    public static final String RESULT_OK = "ok";
    /**
     * No row with a video
     */
    public static final String RESULT_EMPTY = "empty";
    /**
     * What failed is a failure of its own (see BrowseErrors)
     */
    public static final String RESULT_ERROR = "error";
    /**
     * Another section, a reload or the end of the screen came first
     */
    public static final String RESULT_LEFT = "left";
    // What a load waits for: homeLoads' waits in ElectricEelDataRestAPI's schema has the same names
    /**
     * The categories of the page's videos (see VideoCategoryManager)
     */
    public static final String WAIT_CATEGORIES = "categories";
    /**
     * AiSList's lists, read or downloaded (see AiSListLookups, as the next two)
     */
    public static final String WAIT_AI_LISTS = "ai_lists";
    /**
     * The handles of the page's channel names, for AiSList. After the ones the blocked channels need.
     */
    public static final String WAIT_AI_NAMES = "ai_names";
    /**
     * YouTube's AI labels of the page's videos
     */
    public static final String WAIT_AI_LABELS = "ai_labels";
    /**
     * The channels of the page's cards that have their name alone, while a channel is blocked with its id (see BlockedChannelManager)
     */
    public static final String WAIT_BLOCKED_CHANNELS = "blocked_channels";
    /**
     * Which of the page's videos are of several channels (see CollaborationManager)
     */
    public static final String WAIT_COLLABORATIONS = "collaborations";
    public static final String WAIT_WATCH_LATER = "watch_later";
    public static final String WAIT_SHORTS_DATES = "shorts_dates";
    /**
     * Which of the page's videos were live (see StreamedManager)
     */
    public static final String WAIT_STREAMED = "streamed";
    public static final String WAIT_MEMBERSHIPS = "memberships";
    public static final String WAIT_SUBSCRIPTIONS = "subscriptions";
    /**
     * The next pages of the rows left short, with the lookups of theirs (see GroupFiller)
     */
    public static final String WAIT_NEXT_PAGES = "next_pages";
    /**
     * The titles of the cards as their channels wrote them, once the short rows have their next pages (see TitleHold)
     */
    public static final String WAIT_UNLOCALIZED_TITLES = "unlocalized_titles";
    /**
     * YouTube's own first page, when Home has rows of the user's or another order (see HomeRowOrderer): a row waits for the ones before it
     */
    public static final String WAIT_YOUTUBE_PAGE = "youtube_page";
    /**
     * The Subscriptions row added to Home
     */
    public static final String WAIT_ROW_SUBSCRIPTIONS = "row_subscriptions";
    /**
     * The row of a channel added to Home
     */
    public static final String WAIT_ROW_CHANNEL = "row_channel";
    /**
     * The row of a subscription group added to Home
     */
    public static final String WAIT_ROW_CHANNEL_GROUP = "row_channel_group";
    @VisibleForTesting
    static VideoStarts.Clock sClock = SystemClock::elapsedRealtime;
    private static final List<Recorder> sLoads = new ArrayList<>();

    /**
     * What a load waited for before its first rows
     */
    public static final class Wait {
        /**
         * One of WAIT_*
         */
        public final String name;
        /**
         * {@link SystemClock#elapsedRealtime()}, as the load's times
         */
        public final long startMs;
        /**
         * {@link #NONE} while it's waited for, and for the ones still waited for when Home was left
         */
        public final long endMs;

        private Wait(RecordedWait wait) {
            name = wait.mName;
            startMs = wait.mStartMs;
            endMs = wait.mEndMs;
        }
    }

    /**
     * A load as it was when looked at. Its times are {@link SystemClock#elapsedRealtime()}, {@link #NONE} for the ones that hadn't come.
     */
    public static final class Load {
        public final long processStartMs;
        public final long startMs;
        public final long pageMs;
        public final long rowsMs;
        public final long thumbnailsMs;
        public final long endMs;
        /**
         * The rows with a video it gave
         */
        public final int rows;
        /**
         * One of RESULT_*, null while it runs
         */
        @Nullable
        public final String result;
        /**
         * Another screen was in front before the thumbnails were in
         */
        public final boolean isPaused;
        /**
         * What its first rows waited for, in the order it began. Several at once: they run side by side.
         */
        public final List<Wait> waits;

        private Load(Recorder recorder) {
            processStartMs = recorder.mProcessStartMs;
            startMs = recorder.mStartMs;
            pageMs = recorder.mPageMs;
            rowsMs = recorder.mRowsMs;
            thumbnailsMs = recorder.mThumbnailsMs;
            endMs = recorder.mEndMs;
            rows = recorder.mRows;
            result = recorder.mResult;
            isPaused = recorder.mIsPaused;

            List<Wait> recorded = new ArrayList<>();

            for (RecordedWait wait : recorder.mWaits) {
                recorded.add(new Wait(wait));
            }

            waits = Collections.unmodifiableList(recorded);
        }
    }

    private static final class RecordedWait {
        /**
         * Of a wait of the whole load, before its first page
         */
        private static final int NO_PAGE = -1;
        private final String mName;
        private final int mPage;
        private final long mStartMs;
        private long mEndMs = NONE;

        private RecordedWait(String name, int page, long startMs) {
            mName = name;
            mPage = page;
            mStartMs = startMs;
        }
    }

    /**
     * The load going on. Each moment counts once, the first time, and none after it's left.
     */
    public static final class Recorder {
        private final long mProcessStartMs;
        private final long mStartMs;
        private long mPageMs = NONE;
        private long mRowsMs = NONE;
        private long mThumbnailsMs = NONE;
        private long mEndMs = NONE;
        private int mRows;
        @Nullable
        private String mResult;
        private boolean mIsPaused;
        private boolean mIsLeft;
        private final List<RecordedWait> mWaits = new ArrayList<>();
        /**
         * The pages that came -> which one it was, till the first rows: they're the ones waited for
         */
        private final Map<Object, Integer> mPages = new IdentityHashMap<>();
        private int mPagesIn;
        private int mPagesOut;

        private Recorder(long processStartMs, long startMs) {
            mProcessStartMs = processStartMs;
            mStartMs = startMs;
        }

        /**
         * A page of rows is in, not shown yet: the app looks up what to mark and hide in it first (see {@link #track})
         */
        public void onPage(Object page) {
            synchronized (HomeLoads.class) {
                if (mIsLeft) {
                    return;
                }

                if (isWaiting()) {
                    mPages.put(page, mPagesIn++);
                }

                if (mPageMs == NONE) {
                    mPageMs = sClock.now();
                    // The rows further down that haven't come: the first page didn't wait for them
                    mWaits.removeIf(wait -> wait.mEndMs == NONE);
                }
            }
        }

        /**
         * The rows of a page were handed to the screen: once for each page, in their order, also for one that gave none
         *
         * @param count the ones with a video
         * @return they're the first: their thumbnails are the ones waited for (see {@link #onThumbnails})
         */
        public boolean onRows(int count) {
            synchronized (HomeLoads.class) {
                int page = mPagesOut++;

                if (count <= 0 || mIsLeft) {
                    return false;
                }

                mRows += count;

                if (mRowsMs != NONE) {
                    return false;
                }

                mRowsMs = sClock.now();
                // The next pages are looked up alongside: the first rows didn't wait for them
                mWaits.removeIf(wait -> wait.mPage > page);
                mPages.clear();

                return true;
            }
        }

        /**
         * The cards of the first screen show: their thumbnails are in, or failed
         */
        public void onThumbnails() {
            synchronized (HomeLoads.class) {
                if (mThumbnailsMs == NONE && !mIsLeft) {
                    mThumbnailsMs = sClock.now();
                }
            }
        }

        /**
         * All of it is loaded
         */
        public void onComplete() {
            end(null);
        }

        public void onError(Throwable error) {
            end(ErrorMessages.isEmptyResult(error) ? null : RESULT_ERROR);
        }

        /**
         * Another screen is in front (e.g. the player, or a dialog): the times that come after have the time it's there
         */
        public void onPaused() {
            synchronized (HomeLoads.class) {
                if (mThumbnailsMs == NONE && !mIsLeft && !isFailed()) {
                    mIsPaused = true;
                }
            }
        }

        /**
         * Its cards go: another section, a reload or the end of the screen. The thumbnails still loading won't be seen.
         */
        public void onLeft() {
            synchronized (HomeLoads.class) {
                end(RESULT_LEFT);
                mIsLeft = true;
            }
        }

        /**
         * @return null when the first rows don't wait for it
         */
        @Nullable
        private RecordedWait beginWait(@Nullable Object page, String name) {
            synchronized (HomeLoads.class) {
                // A page of a load that has its first rows isn't kept, and one of the whole load holds its first page only
                boolean isWaitedFor = page != null ? mPages.containsKey(page) : mPageMs == NONE;

                if (!isWaitedFor || !isWaiting()) {
                    return null;
                }

                RecordedWait wait = new RecordedWait(name, page != null ? mPages.get(page) : RecordedWait.NO_PAGE, sClock.now());
                mWaits.add(wait);

                return wait;
            }
        }

        /**
         * Counts once, the first time. Not after the load ended: what's stopped by leaving Home was still waited for.
         */
        private void endWait(RecordedWait wait) {
            synchronized (HomeLoads.class) {
                if (wait.mEndMs != NONE || mEndMs != NONE) {
                    return;
                }

                wait.mEndMs = sClock.now();

                // Known already, e.g. nothing to look up
                if (wait.mEndMs == wait.mStartMs) {
                    mWaits.remove(wait);
                }
            }
        }

        /**
         * The first rows are still to come
         */
        private boolean isWaiting() {
            return mRowsMs == NONE && mEndMs == NONE;
        }

        /**
         * No thumbnail comes: it ended without a row
         */
        private boolean isFailed() {
            return mEndMs != NONE && mRowsMs == NONE;
        }

        /**
         * @param result one of RESULT_*, null for all of it: ok, or empty without a row
         */
        private void end(@Nullable String result) {
            synchronized (HomeLoads.class) {
                if (mEndMs == NONE) {
                    mEndMs = sClock.now();
                    mResult = result != null ? result : mRowsMs != NONE ? RESULT_OK : RESULT_EMPTY;
                    mPages.clear();
                }
            }
        }
    }

    private HomeLoads() {
    }

    /**
     * A load of Home starts
     */
    public static Recorder begin() {
        return begin(Process.getStartElapsedRealtime());
    }

    @VisibleForTesting
    static synchronized Recorder begin(long processStartMs) {
        Recorder load = new Recorder(processStartMs, sClock.now());
        sLoads.add(load);

        // Not the first one
        while (sLoads.size() > 1 + MAX_LAST_LOADS) {
            sLoads.remove(1);
        }

        return load;
    }

    /**
     * The lookup, timed as something the load's first rows wait for: from its subscription till its first answer, its end, or the end of
     * the wait for it (e.g. AiSListLookups#MAX_HOLD_MS). One known at once isn't kept.
     *
     * @param load null: isn't timed, e.g. in another section
     * @param page the page looked up, as {@link Recorder#onPage} got it, null when it's the load's first page that waits
     * @param name one of WAIT_*
     */
    public static <T> Observable<T> track(@Nullable Recorder load, @Nullable Object page, String name, Observable<T> lookup) {
        if (load == null) {
            return lookup;
        }

        return Observable.defer(() -> {
            RecordedWait wait = load.beginWait(page, name);

            if (wait == null) {
                return lookup;
            }

            return lookup
                    // Before what's done with the answer: the last one of a page shows its rows
                    .doOnNext(answer -> load.endWait(wait))
                    .doOnTerminate(() -> load.endWait(wait))
                    .doOnDispose(() -> load.endWait(wait));
        });
    }

    /**
     * The loads of this run kept, the oldest first, the one going on too
     */
    public static synchronized List<Load> snapshot() {
        List<Load> result = new ArrayList<>();

        for (Recorder load : sLoads) {
            result.add(new Load(load));
        }

        return Collections.unmodifiableList(result);
    }

    @VisibleForTesting
    static synchronized void resetForTesting() {
        sLoads.clear();
        sClock = SystemClock::elapsedRealtime;
    }
}
