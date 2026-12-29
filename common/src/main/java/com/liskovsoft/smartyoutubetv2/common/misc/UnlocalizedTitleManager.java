package com.liskovsoft.smartyoutubetv2.common.misc;

import android.annotation.SuppressLint;
import android.content.Context;

import androidx.annotation.Nullable;

import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.sharedutils.helpers.FileHelpers;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import io.reactivex.Observable;
import io.reactivex.Scheduler;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.disposables.CompositeDisposable;
import io.reactivex.disposables.Disposable;
import io.reactivex.subjects.AsyncSubject;
import io.reactivex.subjects.BehaviorSubject;

/**
 * The titles of the videos as their channels wrote them, with the Unlocalized video titles option (see MainUIData): YouTube gives them
 * translated. One store for every card and the player, by the video id, so a video has the same title wherever it's shown (#270).<br/>
 * A page is held for the titles of the cards it shows (see HiddenVideoResolver), {@value #MAX_HOLD_MS} ms at most. The ones found
 * later change their cards then (see UnlocalizedTitleProcessor).<br/>
 * It takes a request per video (two for the few the first tells no title of, see WatchNextService), {@value #MAX_PARALLEL_LOOKUPS}
 * videos at a time, each asked once however many cards wait for it. One that fails leaves the others alone: a lost connection is tried
 * again, and a video that has no title to give (e.g. a private one) isn't for a while.<br/>
 * They're kept on disk. A channel may rename its video: a title found more than 4 hours ago is still shown, and looked up again.
 */
public class UnlocalizedTitleManager {
    private static final String TAG = UnlocalizedTitleManager.class.getSimpleName();
    private static final String TITLES_FILE = "unlocalizedtitles/titles.tsv";
    private static final int MAX_TITLES = 5_000;
    // As the other lookups' (e.g. AiSListManager): the threads are shared with the app's other requests (see RxHelper)
    static final int MAX_PARALLEL_LOOKUPS = 4;
    // About the cards of a row that are on the screen: the ones of each row are asked before the rest of the rows
    private static final int FIRST_CARDS = 6;
    static final long MAX_HOLD_MS = 1_000;
    static final long MAX_AGE_MS = 4 * 60 * 60 * 1_000;
    // Before a video that has no title to give is asked again
    static final long REFUSED_PAUSE_MS = 10 * 60 * 1_000;
    // Before a video is asked again after the server's own trouble (e.g. too many requests)
    static final long BUSY_PAUSE_MS = 60 * 1_000;
    // A lookup whose connection failed is tried again after these, one after another
    static final long[] RETRY_MS = {2_000, 10_000};
    private static final long SAVE_DELAY_MS = 10_000;
    @SuppressLint("StaticFieldLeak")
    private static UnlocalizedTitleManager sInstance;
    private final Context mContext;
    private final File mTitlesFile;
    private Lookup mLookup;
    @Nullable
    private Scheduler mScheduler;
    // Access order, so the least recently seen video is dropped first
    private final Map<String, Title> mTitleById = new LinkedHashMap<String, Title>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Title> eldest) {
            return size() > MAX_TITLES;
        }
    };
    // The titles saved on disk are known
    private final BehaviorSubject<Boolean> mRestored = BehaviorSubject.create();
    private final Runnable mSaveTitles = () -> RxHelper.runAsync(this::saveTitles);
    // The videos being asked, or that wait for their turn or for another try: video id -> its lookup. Guards the three below too.
    private final Map<String, Ask> mAskById = new HashMap<>();
    private final Deque<Ask> mQueue = new ArrayDeque<>();
    private int mRunningCount;
    private Disposable mLastLookup;

    interface Lookup {
        /**
         * Gives the title or an error, on the main thread
         */
        Observable<String> getTitle(String videoId);
    }

    private static final class Title {
        // Null: the video has none to give
        @Nullable
        final String text;
        // When it's looked up again
        final long dueMs;

        Title(@Nullable String text, long dueMs) {
            this.text = text;
            this.dueMs = dueMs;
        }
    }

    private static final class Ask {
        final String videoId;
        // Completes without a title when none was found
        final AsyncSubject<String> answer = AsyncSubject.create();
        int waitingCount;
        int failureCount;

        Ask(String videoId) {
            this.videoId = videoId;
        }
    }

    private UnlocalizedTitleManager(Context context) {
        mContext = context;
        mLookup = YouTubeServiceManager.instance().getMediaItemService()::getUnlocalizedTitleObserve;
        mTitlesFile = new File(FileHelpers.getFilesDir(context), TITLES_FILE);
        RxHelper.runAsync(this::restoreTitles);
    }

    /**
     * Synchronized: the groups may be resolved off the main thread (see HiddenVideoResolver) and built on it (see VideoGroup)
     */
    public static synchronized UnlocalizedTitleManager instance(Context context) {
        if (sInstance == null) {
            sInstance = new UnlocalizedTitleManager(context.getApplicationContext());
        }

        return sInstance;
    }

    /**
     * Not kept: the option is the account's (see MainUIData)
     */
    public boolean isEnabled() {
        return MainUIData.instance(mContext).isUnlocalizedTitlesEnabled();
    }

    /**
     * The card has the title of its video. A mix's or a playlist's card has a video too, the first it plays, and a title of its own.
     */
    public static boolean isCandidate(@Nullable Video video) {
        return hasVideoTitle(video) && !isPlaylistCard(video);
    }

    private static boolean hasVideoTitle(@Nullable Video video) {
        return video != null && video.videoId != null && !video.isChapter;
    }

    private static boolean isPlaylistCard(Video video) {
        return video.itemType == MediaItem.TYPE_PLAYLIST || video.itemType == MediaItem.TYPE_CHANNEL;
    }

    /**
     * As {@link #addTitle}, where there's no context to give: e.g. a card being made (see VideoGroup)
     */
    public static void addKnownTitle(@Nullable Video video) {
        // No context before the app is initialized (GlobalPreferences)
        if (hasVideoTitle(video) && GlobalPreferences.context() != null) {
            instance(GlobalPreferences.context()).addTitle(video);
        }
    }

    /**
     * Gives the video its title when it's known, without a lookup, and takes it off when the option is off
     */
    public void addTitle(@Nullable Video video) {
        if (!hasVideoTitle(video)) {
            return;
        }

        if (!isEnabled()) {
            video.unlocalizedTitle = null;
            video.unlocalizedVideoTitle = null;
            return;
        }

        String title = getKnown(video.videoId);

        // Else it keeps the one it has, e.g. of a video not seen for long
        if (title != null) {
            setTitle(video, title);
        }
    }

    private static void setTitle(Video video, String title) {
        if (isPlaylistCard(video)) {
            video.unlocalizedVideoTitle = title;
        } else {
            video.unlocalizedTitle = title;
        }
    }

    /**
     * The video has the title there is, and it isn't to be looked up now: nothing to follow (see {@link #follow})
     */
    public boolean isSettled(Video video) {
        if (!mRestored.hasValue() || isDue(video.videoId)) {
            return false;
        }

        String title = getKnown(video.videoId);

        return title == null || title.equals(isPlaylistCard(video) ? video.unlocalizedVideoTitle : video.unlocalizedTitle);
    }

    /**
     * One of the cards of the group doesn't have the title known by now: found since it was made
     */
    boolean hasNewTitle(VideoGroup group) {
        if (!isEnabled() || group.getVideos() == null) {
            return false;
        }

        for (Video video : group.getVideos()) {
            String title = isCandidate(video) ? getKnown(video.videoId) : null;

            if (title != null && !title.equals(video.unlocalizedTitle)) {
                return true;
            }
        }

        return false;
    }

    /**
     * Gives a video that's shown its title: the known one, then the one looked up when it's due.
     * @return the video each time that changed what it shows since, on the main thread. Never fails.
     */
    public Observable<Video> follow(@Nullable Video video) {
        return follow(video, false);
    }

    /**
     * As {@link #follow}, before the cards that wait for their turn: the video that plays, or the next one. Also given when the title
     * looked up is the one it had: the player may show the metadata's by then, YouTube's translated one.
     */
    public Observable<Video> followFirst(@Nullable Video video) {
        return follow(video, true);
    }

    private Observable<Video> follow(@Nullable Video video, boolean isFirst) {
        if (!hasVideoTitle(video) || !isEnabled()) {
            return Observable.empty();
        }

        return Observable.defer(() -> {
            // Not what the video had just before: a card and the player may share it, and each has to show the change
            String[] shown = {video.getTitle(), video.getTitleFull()};
            boolean isUnknown = (isPlaylistCard(video) ? video.unlocalizedVideoTitle : video.unlocalizedTitle) == null;

            return find(video.videoId, isFirst)
                    .filter(title -> {
                        // Turned off meanwhile
                        if (!isEnabled()) {
                            return false;
                        }

                        setTitle(video, title);
                        boolean isChanged = (isFirst && isUnknown) || !Helpers.equals(shown[0], video.getTitle())
                                || !Helpers.equals(shown[1], video.getTitleFull());
                        shown[0] = video.getTitle();
                        shown[1] = video.getTitleFull();

                        return isChanged;
                    })
                    .map(title -> video);
        });
    }

    /**
     * Holds until the titles of the cards are known, {@link #MAX_HOLD_MS} at most. The ones with a title already, also one that's to be
     * looked up again, don't hold.
     * @param groups the cards that will be shown
     * @param owner keeps the lookups left after the wait in their place till it's cleared (see HiddenVideoResolver), null: they go on
     *              once the cards are shown (see UnlocalizedTitleProcessor)
     */
    public Observable<Boolean> resolve(List<VideoGroup> groups, @Nullable CompositeDisposable owner) {
        if (!isEnabled()) {
            return Observable.just(true);
        }

        List<String> videoIds = getVideoIds(groups);

        if (videoIds.isEmpty()) {
            return Observable.just(true);
        }

        return mRestored.take(1)
                .concatMap(restored -> {
                    List<String> unknownIds = getUnknownIds(videoIds);

                    return unknownIds.isEmpty() ? Observable.just(true) :
                            findAll(unknownIds).ignoreElements().andThen(Observable.just(true));
                })
                .timeout(MAX_HOLD_MS, TimeUnit.MILLISECONDS, getScheduler(), Observable.defer(() -> {
                    if (owner != null) {
                        owner.add(findAll(getUnknownIds(videoIds)).subscribe(title -> {},
                                error -> Log.e(TAG, "Can't look up the titles left: %s", error.getMessage())));
                    }

                    return Observable.just(true);
                }));
    }

    /**
     * Looks up the titles of cards already shown that don't have one, e.g. since the option was off when they were made (see
     * ShownVideoFilter)
     * @return how many were found, {@link #MAX_HOLD_MS} apart: they're put on the cards together. Never fails.
     */
    public Observable<Integer> findShown(List<VideoGroup> groups) {
        if (!isEnabled()) {
            return Observable.empty();
        }

        List<String> videoIds = getVideoIds(groups);

        return mRestored.take(1)
                .concatMap(restored -> findAll(getUnknownIds(videoIds)))
                .buffer(MAX_HOLD_MS, TimeUnit.MILLISECONDS, getScheduler())
                .map(List::size)
                .filter(count -> count > 0);
    }

    /**
     * The first cards of each group, then the next ones of each: the ones on the screen come first
     */
    private static List<String> getVideoIds(List<VideoGroup> groups) {
        Set<String> result = new LinkedHashSet<>();
        boolean isAnyLeft = true;

        for (int start = 0; isAnyLeft; start += FIRST_CARDS) {
            isAnyLeft = false;

            for (VideoGroup group : groups) {
                List<Video> videos = group.getVideos();
                int size = videos != null ? videos.size() : 0;

                for (int i = start; i < Math.min(start + FIRST_CARDS, size); i++) {
                    if (isCandidate(videos.get(i))) {
                        result.add(videos.get(i).videoId);
                    }
                }

                isAnyLeft |= size > start + FIRST_CARDS;
            }
        }

        return new ArrayList<>(result);
    }

    private List<String> getUnknownIds(Collection<String> videoIds) {
        List<String> result = new ArrayList<>();

        for (String videoId : videoIds) {
            if (getKnown(videoId) == null && isDue(videoId)) {
                result.add(videoId);
            }
        }

        return result;
    }

    @Nullable
    private String getKnown(String videoId) {
        synchronized (mTitleById) {
            Title title = mTitleById.get(videoId);
            return title != null ? title.text : null;
        }
    }

    /**
     * Never looked up, or not for long
     */
    private boolean isDue(String videoId) {
        long nowMs = getNowMs();

        synchronized (mTitleById) {
            Title title = mTitleById.get(videoId);
            // Due later than any title is: the clock was ahead then (e.g. a box without the time yet)
            return title == null || nowMs >= title.dueMs || title.dueMs - nowMs > MAX_AGE_MS;
        }
    }

    private Observable<String> findAll(List<String> videoIds) {
        return Observable.fromIterable(videoIds).flatMap(videoId -> find(videoId, false));
    }

    /**
     * The known title, then the one looked up when it's due. Empty when there's none. Never fails.
     */
    private Observable<String> find(String videoId, boolean isFirst) {
        return mRestored.take(1).concatMap(restored -> {
            String known = getKnown(videoId);
            Observable<String> title = known != null ? Observable.just(known) : Observable.empty();

            return isDue(videoId) ? title.concatWith(ask(videoId, isFirst)) : title;
        });
    }

    private Observable<String> ask(String videoId, boolean isFirst) {
        return Observable.defer(() -> {
            Ask ask;

            synchronized (mAskById) {
                ask = mAskById.get(videoId);

                if (ask == null) {
                    ask = new Ask(videoId);
                    mAskById.put(videoId, ask);
                    mQueue.add(ask);
                }

                // Not when it's being asked, or waits for another try
                if (isFirst && mQueue.remove(ask)) {
                    mQueue.addFirst(ask);
                }

                ask.waitingCount++;
            }

            startNext();

            Ask waited = ask;

            return waited.answer.doFinally(() -> {
                synchronized (mAskById) {
                    waited.waitingCount--;
                }
            });
        });
    }

    private void startNext() {
        while (true) {
            Ask ask;

            synchronized (mAskById) {
                ask = mRunningCount < MAX_PARALLEL_LOOKUPS ? mQueue.poll() : null;

                if (ask == null) {
                    return;
                }

                // Its cards are gone (e.g. another section was opened): they'd hold up the ones shown now
                if (ask.waitingCount == 0) {
                    mAskById.remove(ask.videoId);
                    continue;
                }

                mRunningCount++;
            }

            Ask started = ask;
            // Not cancelled with its cards: the answer is kept for the next ones
            mLastLookup = mLookup.getTitle(started.videoId)
                    .firstOrError()
                    .subscribe(title -> onTitle(started, title), error -> onFailure(started, error));
        }
    }

    private void onTitle(Ask ask, String title) {
        // Kept a line each (see saveTitles)
        String text = title.replaceAll("[\\t\\r\\n]+", " ").trim();

        if (text.isEmpty()) {
            postpone(ask.videoId, REFUSED_PAUSE_MS);
            end(ask, null);
            return;
        }

        synchronized (mTitleById) {
            mTitleById.put(ask.videoId, new Title(text, getNowMs() + MAX_AGE_MS));
        }

        Utils.postDelayed(mSaveTitles, SAVE_DELAY_MS);
        end(ask, text);
    }

    private void onFailure(Ask ask, Throwable error) {
        String reason = ErrorMessages.describe(error);
        boolean isAnswered = reason != null && reason.startsWith("HTTP ");
        Log.e(TAG, "Can't find the title of %s: %s", ask.videoId, reason);

        // The server said so, e.g. "HTTP 403 (www.youtube.com)" of a private video, or gave none
        if (ErrorMessages.isEmptyResult(error) || (isAnswered && reason.startsWith("HTTP 4") && !reason.startsWith("HTTP 429"))) {
            postpone(ask.videoId, REFUSED_PAUSE_MS);
        } else if (isAnswered) {
            postpone(ask.videoId, BUSY_PAUSE_MS);
        } else if (ask.failureCount < RETRY_MS.length) {
            retry(ask, RETRY_MS[ask.failureCount++]);
            return;
        }

        end(ask, null);
    }

    private void retry(Ask ask, long delayMs) {
        synchronized (mAskById) {
            mRunningCount--;
        }

        getScheduler().scheduleDirect(() -> {
            synchronized (mAskById) {
                mQueue.add(ask);
            }

            startNext();
        }, delayMs, TimeUnit.MILLISECONDS);

        startNext();
    }

    /**
     * Not asked again before the pause ends. The title it had stays.
     */
    private void postpone(String videoId, long pauseMs) {
        synchronized (mTitleById) {
            Title known = mTitleById.get(videoId);
            mTitleById.put(videoId, new Title(known != null ? known.text : null, getNowMs() + pauseMs));
        }
    }

    private void end(Ask ask, @Nullable String title) {
        synchronized (mAskById) {
            mAskById.remove(ask.videoId);
            mRunningCount--;
        }

        if (title != null) {
            ask.answer.onNext(title);
        }

        ask.answer.onComplete();
        startNext();
    }

    /**
     * The clock's time: it's kept on disk
     */
    private long getNowMs() {
        return getScheduler().now(TimeUnit.MILLISECONDS);
    }

    private Scheduler getScheduler() {
        return mScheduler != null ? mScheduler : AndroidSchedulers.mainThread();
    }

    /**
     * Looks up with the given one from now on, takes the time from the scheduler (null: the main thread's), and forgets the titles
     */
    void resetForTesting(Lookup lookup, @Nullable Scheduler scheduler) {
        mLookup = lookup;
        mScheduler = scheduler;

        synchronized (mTitleById) {
            mTitleById.clear();
        }

        synchronized (mAskById) {
            mAskById.clear();
            mQueue.clear();
            mRunningCount = 0;
        }

        mRestored.onNext(true);
    }

    File getTitlesFileForTesting() {
        return mTitlesFile;
    }

    void saveTitlesForTesting() {
        saveTitles();
    }

    void restoreTitlesForTesting() {
        synchronized (mTitleById) {
            mTitleById.clear();
        }

        restoreTitles();
    }

    private void restoreTitles() {
        Map<String, Title> restored = new LinkedHashMap<>();

        try {
            String content = FileHelpers.getFileContents(mTitlesFile);

            for (String line : content != null ? content.split("\n") : new String[0]) {
                // Video id, when it's looked up again (ms), title
                String[] fields = line.split("\t", -1);

                if (fields.length == 3 && !fields[0].isEmpty() && !fields[2].isEmpty()) {
                    // Without the time it's looked up again now
                    restored.put(fields[0], new Title(fields[2], Helpers.parseLong(fields[1], 0)));
                }
            }
        } catch (RuntimeException e) {
            Log.e(TAG, "Can't read %s: %s", mTitlesFile, e.getMessage());
        }

        // Always emitted, on the main thread like the lookups: the cards wait for it
        Utils.post(() -> {
            synchronized (mTitleById) {
                // The ones found this session meanwhile are the newer, and the most recently seen
                Map<String, Title> foundSince = new LinkedHashMap<>(mTitleById);
                mTitleById.clear();
                mTitleById.putAll(restored);
                mTitleById.putAll(foundSince);
            }

            mRestored.onNext(true);
        });
    }

    private void saveTitles() {
        Map<String, Title> titles;

        synchronized (mTitleById) {
            titles = new LinkedHashMap<>(mTitleById);
        }

        StringBuilder content = new StringBuilder();

        for (Map.Entry<String, Title> entry : titles.entrySet()) {
            // The videos without a title are asked again next session
            if (entry.getValue().text != null) {
                content.append(entry.getKey()).append('\t').append(entry.getValue().dueMs).append('\t').append(entry.getValue().text).append('\n');
            }
        }

        // Whole or not at all: a title cut short would be shown so
        FileHelpers.stringToFileAtomic(content.toString(), mTitlesFile);
    }
}
