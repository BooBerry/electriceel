package com.liskovsoft.smartyoutubetv2.common.misc;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Looper;

import androidx.annotation.Nullable;

import com.liskovsoft.googlecommon.common.helpers.NextExchanges;
import com.liskovsoft.mediaserviceinterfaces.ContentService;
import com.liskovsoft.mediaserviceinterfaces.MediaItemService;
import com.liskovsoft.sharedutils.helpers.FileHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.prefs.CollaborationsData;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;

import io.reactivex.Observable;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.disposables.Disposable;
import io.reactivex.subjects.PublishSubject;
import io.reactivex.subjects.Subject;

/**
 * Tells a collaboration by the channel name on its card. TV shows one as a plain "X and Y", or "X and 2 more", without the channels.<br/>
 * YouTube tells who uploaded the card's video (see MediaItemService#getUploaderNameObserve): one side of the "and" is a collaboration's
 * uploader, the whole name is one channel's (e.g. "Dan and Phil").<br/>
 * It doesn't tell of a few videos. Their names are searched for instead: "X and Y" is taken as a collaboration when X and Y are both
 * channel names but "X and Y" itself isn't. A name is a channel name when a channel search finds a channel called exactly that.<br/>
 * Each name is asked or searched once, signed out (it stays out of the search history), before the cards are shown or, when that takes
 * long, after (see AiSListLookups), and the answer is cached on disk.<br/>
 * YouTube refuses the signed-out searches of a network that sends many: none is sent for a while then (see {@link #REFUSED_PAUSE_MS}).<br/>
 * A "not a channel" is searched again once it's a few days old, in the background (see {@link #RECHECK_MS}): a channel
 * days old isn't found by its name yet (e.g. "Will Tenny", made 4 days before its first collaboration), weeks later it is.<br/>
 * Only the English "and" is known: in another app language no collaboration is found.
 */
public class CollaborationManager {
    private static final String TAG = CollaborationManager.class.getSimpleName();
    private static final String SEPARATOR = " and ";
    private static final String NAMES_FILE = "collaborations/channel_names.tsv";
    private static final String CHANNEL = "1";
    private static final String NOT_CHANNEL = "0";
    private static final String COLLABORATION = "2"; // the versions before the uploaders were asked skip its lines
    private static final int MAX_NAMES = 5_000;
    private static final long SAVE_DELAY_MS = 10_000;
    private static final int MAX_PARALLEL_SEARCHES = 4;
    /**
     * With the uploaders asked, of every page together: as many as the pages held at once have. A page shown before its searches ended
     * (see AiSListLookups) leaves them running while the next pages start theirs, and a refused one takes 6-17 s: they'd fill the pool
     * the rows are loaded on (see RxHelper).
     */
    private static final int MAX_SEARCHES = HiddenVideoResolver.MAX_RESOLVING_EMISSIONS * MAX_PARALLEL_SEARCHES;
    /**
     * A "not a channel" older than that is searched again. A collaboration is in the feeds for a week or two:
     * a channel missed at its first card still gets its mark on the later ones.
     */
    static final long RECHECK_MS = 3 * 24 * 60 * 60 * 1_000L;
    /**
     * No name is searched for that long after YouTube refused a search (HTTP 403 or 429): it refuses the network, not the name, so the
     * others get the same. Each refusal came after 6-17 s: the names of a page of Subscriptions held it for over 29 s (2026-12-29). As
     * long as a client at YouTube's bot check is left out (see VideoInfoService).<br/>
     * The uploaders have a pause of their own: they were told while every search was refused (2026-12-30).
     */
    static final long REFUSED_PAUSE_MS = 10 * 60 * 1_000L;
    private static final long NOT_REFUSED = -1;
    @SuppressLint("StaticFieldLeak")
    private static CollaborationManager sInstance;
    private final Context mContext;
    private final File mNamesFile;
    private ChannelSearch mChannelSearch;
    private Uploaders mUploaders;
    private Clock mClock = System::currentTimeMillis;
    // Name key -> what was told of it. Access order, so the names unused the longest are dropped first.
    private final Map<String, Answer> mAnswers = Collections.synchronizedMap(new LinkedHashMap<String, Answer>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Answer> eldest) {
            return size() > MAX_NAMES;
        }
    });
    // When YouTube refused a search the last time, in the clock's time (see REFUSED_PAUSE_MS)
    private volatile long mRefusedMs = NOT_REFUSED;
    // The same, of an uploader asked
    private volatile long mUploadersRefusedMs = NOT_REFUSED;
    // The search failed, don't repeat it this session
    private final Set<String> mFailedNames = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private final Map<String, Observable<Boolean>> mRunningSearches = new ConcurrentHashMap<>();
    // The videos whose uploader wasn't told, or is on neither side of the card's "and": not asked again this session
    private final Set<String> mUntoldVideoIds = Collections.newSetFromMap(new ConcurrentHashMap<>());
    // By the name key of the card
    private final Map<String, Observable<Boolean>> mRunningAsks = new ConcurrentHashMap<>();
    // The uploaders asked and the searches of every page, each as its turn comes (see inTurn)
    private Subject<Observable<Boolean>> mTurns;
    private Disposable mTurnsAction;
    // Key -> the name, of the answers waiting to be searched again (see #recheck). Guards mRecheckCards and mIsRechecking too.
    private final Map<String, String> mRecheckNames = new LinkedHashMap<>();
    // As #resolve gets them, the cards waiting to be told again: before their names are searched
    private final Map<String, String> mRecheckCards = new LinkedHashMap<>();
    private boolean mIsRechecking;
    private final Runnable mSaveNames = () -> RxHelper.runAsync(this::saveNames);

    interface Clock {
        long now();
    }

    /**
     * What a channel search, or the uploader of a card's video, told about a name, and when
     */
    static final class Answer {
        final boolean isChannel;
        final boolean isCollaboration; // the whole name of a card, told by its uploader. Never a channel's.
        final long checkedMs;

        Answer(boolean isChannel, long checkedMs) {
            this(isChannel, false, checkedMs);
        }

        private Answer(boolean isChannel, boolean isCollaboration, long checkedMs) {
            this.isChannel = isChannel;
            this.isCollaboration = isCollaboration;
            this.checkedMs = checkedMs;
        }

        static Answer collaboration(long checkedMs) {
            return new Answer(false, true, checkedMs);
        }

        /**
         * A "not a channel" to search again. A channel stays one, and a collaboration too. The time is in the future when the clock was
         * wrong then or now: searched again too, rather than kept until then.
         */
        boolean isStale(long nowMs) {
            return !isChannel && !isCollaboration && (nowMs - checkedMs >= RECHECK_MS || nowMs < checkedMs);
        }
    }

    interface ChannelSearch {
        /**
         * @return the names of the channels found, an error when the search failed
         */
        Observable<List<String>> getChannelNames(String query);
    }

    interface Uploaders {
        /**
         * @return the name of the channel that uploaded the video, an error when YouTube doesn't tell
         */
        Observable<String> getUploaderName(String videoId);
    }

    interface NameCheck {
        /**
         * @return null while it isn't known
         */
        Boolean isChannelName(String name);
    }

    /**
     * What the names known so far tell about a card
     */
    static final class Verdict {
        static final Verdict NO = new Verdict(false, null);
        static final Verdict YES = new Verdict(true, null);
        final Boolean isCollaboration; // null while undecided
        final String neededName; // the name to look up next while undecided

        private Verdict(Boolean isCollaboration, String neededName) {
            this.isCollaboration = isCollaboration;
            this.neededName = neededName;
        }

        static Verdict need(String name) {
            return new Verdict(null, name);
        }
    }

    private CollaborationManager(Context context) {
        mContext = context;
        ContentService contentService = YouTubeServiceManager.instance().getContentService();
        MediaItemService mediaItemService = YouTubeServiceManager.instance().getMediaItemService();
        mChannelSearch = contentService::getChannelNamesObserve;
        mUploaders = mediaItemService::getUploaderNameObserve;
        mNamesFile = new File(FileHelpers.getFilesDir(context), NAMES_FILE);
        startTurns();
        RxHelper.runAsync(this::restoreNames);
    }

    /**
     * Synchronized: the groups are resolved off the main thread (see HiddenVideoResolver) and built on it (see VideoGroup)
     */
    public static synchronized CollaborationManager instance(Context context) {
        if (sInstance == null) {
            sInstance = new CollaborationManager(context.getApplicationContext());
        }

        return sInstance;
    }

    /**
     * Collaborations are looked for in the section (MediaGroup.TYPE_*)
     */
    public boolean isEnabled(int sectionId) {
        return getData().isEnabled(sectionId);
    }

    public boolean isHidden(int sectionId) {
        return getData().isHidingEnabled(sectionId);
    }

    public boolean isMarked(int sectionId) {
        return getData().isMarkingEnabled(sectionId);
    }

    /**
     * Not kept, like in OldVideoFilter: after CollaborationsData.resetInstanceForTesting a kept one would be stale
     */
    private CollaborationsData getData() {
        return CollaborationsData.instance(mContext);
    }

    /**
     * The channel name on the card might be a collaboration's. Others are never looked up.
     */
    public static boolean isCandidate(String author) {
        return author != null && author.contains(SEPARATOR);
    }

    /**
     * The sides of each "and" of the channel name on the card, the names its channels might have
     * (e.g. "A", "B and C", "A and B" and "C" for "A and B and C")
     */
    public static List<String> getChannelNames(String author) {
        List<String> names = new ArrayList<>();

        if (!isCandidate(author)) {
            return names;
        }

        for (int index = author.indexOf(SEPARATOR); index != -1; index = author.indexOf(SEPARATOR, index + 1)) {
            String first = author.substring(0, index).trim();
            String second = author.substring(index + SEPARATOR.length()).trim();

            if (!first.isEmpty()) {
                names.add(first);
            }

            if (!second.isEmpty()) {
                names.add(second);
            }
        }

        return names;
    }

    /**
     * @return null while a name it needs hasn't been looked up
     */
    public Boolean getCachedResult(String author) {
        return judgeCard(author, this::getKnown).isCollaboration;
    }

    /**
     * Looks up the cards, a few at a time (see AiSListLookups): the uploader of each one's video is asked, one request, and only when
     * that doesn't tell the names it needs are searched.
     * Every name a card might need is searched at once, its whole name and each side of each "and", rather than one after
     * the other: a search takes about 0.4 s on a Shield. A name the answer doesn't need costs a search, kept like the others
     * (e.g. the sides of "Dan and Phil", one channel).<br/>
     * The cards whose verdict read stale answers are told again in the background, they're shown with them (see {@link #recheck}).<br/>
     * Completes once every card is answered or its lookups failed. The names not searched yet when YouTube refuses one aren't: their
     * cards stay unknown, as the ones that come during the pause (see {@link #REFUSED_PAUSE_MS}).
     * @param cards the channel name on the card -> a video of its, null when the card's own isn't its channel's (e.g. a playlist's)
     */
    public Observable<Boolean> resolve(Map<String, String> cards) {
        Map<String, String> unknownCards = new LinkedHashMap<>();
        Map<String, String> staleCards = new LinkedHashMap<>();

        for (Map.Entry<String, String> card : cards.entrySet()) {
            Map<String, String> staleNames = new LinkedHashMap<>();
            Verdict verdict = judgeCard(card.getKey(), staleNames);

            if (!staleNames.isEmpty()) {
                staleCards.put(card.getKey(), card.getValue());
            }

            if (verdict.isCollaboration == null && (canAskUploader(card.getValue()) || needsSearch(verdict))) {
                unknownCards.put(card.getKey(), card.getValue());
            }
        }

        Observable<Boolean> lookups = unknownCards.isEmpty() ? Observable.just(true) : Observable.fromIterable(unknownCards.entrySet())
                .flatMap(card -> askUploaderInTurn(card.getKey(), card.getValue()).map(asked -> card.getKey()), MAX_PARALLEL_SEARCHES)
                // The uploader didn't tell
                .filter(author -> needsSearch(judgeCard(author, this::getKnown)))
                .flatMapIterable(CollaborationManager::getSearchNames)
                .distinct(CollaborationManager::getKey)
                .filter(name -> !isSearched(name))
                .flatMap(this::searchInTurn, MAX_PARALLEL_SEARCHES)
                .toList()
                .map(results -> true)
                .toObservable()
                // The last turn may have come on another page's thread (see inTurn): off the main one for the cards already shown
                // (see HiddenVideoResolver.resolveShown), and a page is shown on the thread its lookups end on
                .concatMap(known -> Looper.myLooper() == Looper.getMainLooper() ? Observable.just(known) :
                        Observable.just(known).observeOn(AndroidSchedulers.mainThread()));

        // After the searches the cards wait for
        return lookups.doFinally(() -> recheck(staleCards));
    }

    /**
     * Tells the cards again in the background, one request at a time across the loads, after the searches of the cards shown:
     * the rows being filled need the pool more (see RxHelper). The uploader is asked first here too, and the names with a stale answer
     * searched when that doesn't tell. The cards keep the answers they had, the next load gets the new ones.
     * @param cards as {@link #resolve} gets them
     */
    private void recheck(Map<String, String> cards) {
        if (cards.isEmpty()) {
            return;
        }

        synchronized (mRecheckNames) {
            for (Map.Entry<String, String> card : cards.entrySet()) {
                mRecheckCards.putIfAbsent(card.getKey(), card.getValue());
            }

            if (mIsRechecking) {
                return;
            }

            mIsRechecking = true;
        }

        recheckNext();
    }

    private void recheckNext() {
        Observable<Boolean> next;

        synchronized (mRecheckNames) {
            next = pollRecheck();

            if (next == null) {
                mIsRechecking = false;
                return;
            }
        }

        // The lookup returns its error as a result: the queue goes on either way
        RxHelper.execute(next, null, error -> recheckNext(), this::recheckNext);
    }

    /**
     * The names of the last card whose uploader didn't tell, then the next card. The caller holds the lock of mRecheckNames.
     * @return null when nothing is left
     */
    @Nullable
    private Observable<Boolean> pollRecheck() {
        while (true) {
            String name = pollStaleName();

            if (name != null) {
                return search(name);
            }

            Iterator<Map.Entry<String, String>> iterator = mRecheckCards.entrySet().iterator();

            if (!iterator.hasNext()) {
                return null;
            }

            Map.Entry<String, String> card = iterator.next();
            String author = card.getKey();
            String videoId = card.getValue();
            iterator.remove();
            Map<String, String> staleNames = getStaleNames(author);

            // Told since it was queued, or its searches failed this session
            if (staleNames.isEmpty()) {
                continue;
            }

            if (canAskUploader(videoId)) {
                return askUploader(author, videoId).doOnNext(asked -> {
                    synchronized (mRecheckNames) {
                        mRecheckNames.putAll(getStaleNames(author)); // none when it told
                    }
                });
            }

            mRecheckNames.putAll(staleNames);
        }
    }

    @Nullable
    private String pollStaleName() {
        // Their cards queue them again after the pause
        if (isPaused(mRefusedMs)) {
            mRecheckNames.clear();
        }

        Iterator<Map.Entry<String, String>> iterator = mRecheckNames.entrySet().iterator();

        while (iterator.hasNext()) {
            Map.Entry<String, String> entry = iterator.next();
            iterator.remove();
            Answer answer = mAnswers.get(entry.getKey());

            // Searched since it was queued, dropped, or its search failed this session
            if (answer != null && answer.isStale(mClock.now()) && !mFailedNames.contains(entry.getKey())) {
                return entry.getValue();
            }
        }

        return null;
    }

    /**
     * The names the answer for the card might need (see {@link #judge}): the whole name, then each side of each "and"
     */
    private static List<String> getSearchNames(String author) {
        List<String> names = new ArrayList<>();
        names.add(author.trim());
        names.addAll(getChannelNames(author));
        return names;
    }

    /**
     * The same channel name, without case (see {@link #getKey})
     */
    static boolean isSameName(String name, String other) {
        return name != null && other != null && getKey(name).equals(getKey(other));
    }

    /**
     * The other side of the "and" that has the channel on one side, e.g. "Jesser" for "Sidemen and Jesser" and "Sidemen"
     * @return null when no side is that channel
     */
    static String getOtherChannelName(String author, String channelName) {
        if (!isCandidate(author) || channelName == null) {
            return null;
        }

        for (int index = author.indexOf(SEPARATOR); index != -1; index = author.indexOf(SEPARATOR, index + 1)) {
            String first = author.substring(0, index).trim();
            String second = author.substring(index + SEPARATOR.length()).trim();

            if (first.isEmpty() || second.isEmpty()) {
                continue;
            }

            if (isSameName(first, channelName)) {
                return second;
            }

            if (isSameName(second, channelName)) {
                return first;
            }
        }

        return null;
    }

    private boolean needsSearch(Verdict verdict) {
        return verdict.isCollaboration == null && !mFailedNames.contains(getKey(verdict.neededName));
    }

    /**
     * Searches for the name in its turn. Not when a search before it was refused by then, or another page's told the name.
     */
    private Observable<Boolean> searchInTurn(String name) {
        return inTurn(() -> isPaused(mRefusedMs) || isSearched(name) ? Observable.just(true) : search(name));
    }

    /**
     * Asks the card's uploader in its turn. Not when it can't be by then, or another page's told the name.
     */
    private Observable<Boolean> askUploaderInTurn(String author, @Nullable String videoId) {
        if (!canAskUploader(videoId)) {
            return Observable.just(true);
        }

        return inTurn(() -> !canAskUploader(videoId) || getCachedResult(author) != null ? Observable.just(true) :
                askUploader(author, videoId));
    }

    /**
     * Starts the lookup once fewer than {@link #MAX_SEARCHES} run. Not when its page is gone by then.
     */
    private Observable<Boolean> inTurn(Callable<Observable<Boolean>> lookup) {
        return Observable.create(emitter -> mTurns.onNext(
                Observable.defer(() -> emitter.isDisposed() ? Observable.just(true) : lookup.call())
                        .doOnNext(emitter::onNext)
                        .doOnComplete(emitter::onComplete)));
    }

    private void startTurns() {
        mTurns = PublishSubject.<Observable<Boolean>>create().toSerialized();
        mTurnsAction = mTurns.flatMap(turn -> turn, MAX_SEARCHES)
                .subscribe(done -> {}, error -> Log.e(TAG, "Can't search for the channels: %s", error.getMessage()));
    }

    /**
     * One search per name at a time, shared by the cards that need it. A failed one isn't repeated this session, a refused one is after
     * the pause.
     */
    private Observable<Boolean> search(String name) {
        String key = getKey(name);

        return mRunningSearches.computeIfAbsent(key, unused -> mChannelSearch.getChannelNames(name)
                .map(names -> {
                    Answer known = mAnswers.get(key);

                    // Else the uploader told while the search ran: it knows better
                    if (known == null || (!known.isChannel && !known.isCollaboration)) {
                        putAnswer(key, new Answer(containsName(names, name), mClock.now()));
                    }

                    return true;
                })
                .onErrorReturn(error -> {
                    Log.e(TAG, "Can't search for the channel %s: %s", name, error.getMessage());

                    if (isRefusal(error)) {
                        mRefusedMs = mClock.now();
                    } else {
                        mFailedNames.add(key); // a stale answer keeps its old one
                    }

                    return true;
                })
                .doFinally(() -> mRunningSearches.remove(key))
                .cache());
    }

    /**
     * One request per card name at a time, shared by the cards that have it. A video that didn't tell isn't asked again this session, one
     * asked when YouTube refused the network is after the pause.
     */
    private Observable<Boolean> askUploader(String author, String videoId) {
        String key = getKey(author);

        return mRunningAsks.computeIfAbsent(key, unused -> mUploaders.getUploaderName(videoId)
                .map(uploader -> {
                    Answer answer = tell(author, uploader, mClock.now());

                    if (answer != null) {
                        putAnswer(key, answer);
                    } else {
                        mUntoldVideoIds.add(videoId);
                    }

                    return true;
                })
                .onErrorReturn(error -> {
                    Log.e(TAG, "Can't tell the uploader of %s, a video of %s: %s", videoId, author, error.getMessage());

                    if (isUploadersRefusal(error)) {
                        mUploadersRefusedMs = mClock.now();
                    } else {
                        mUntoldVideoIds.add(videoId);
                    }

                    return true;
                })
                .doFinally(() -> mRunningAsks.remove(key))
                .cache());
    }

    private boolean canAskUploader(@Nullable String videoId) {
        return videoId != null && !mUntoldVideoIds.contains(videoId) && !isPaused(mUploadersRefusedMs);
    }

    /**
     * What the uploader of the card's video tells about the card's name: one channel's when it's the uploader's own, a collaboration's
     * when the uploader is on one side of an "and".
     * @return null when it's neither (e.g. the channel was renamed since)
     */
    @Nullable
    static Answer tell(String author, String uploader, long nowMs) {
        if (isSameName(author, uploader)) {
            return new Answer(true, nowMs);
        }

        return getOtherChannelName(author, uploader) != null ? Answer.collaboration(nowMs) : null;
    }

    private void putAnswer(String key, Answer answer) {
        mAnswers.put(key, answer);
        Utils.postDelayed(mSaveNames, SAVE_DELAY_MS);
    }

    /**
     * Of an uploader asked, the server's answer whatever the video. A plain HTTP 403 is about the video, e.g. a private one.
     */
    private static boolean isUploadersRefusal(Throwable error) {
        String reason = ErrorMessages.describe(error);

        return reason != null && (reason.startsWith("HTTP 429") || reason.startsWith(NextExchanges.REFUSED_AS_AUTOMATED));
    }

    /**
     * Of a search, the server's answer, whatever the name: "HTTP 403 (www.youtube.com)" is Google's page on automated queries
     */
    private static boolean isRefusal(Throwable error) {
        String reason = ErrorMessages.describe(error);

        return reason != null && (reason.startsWith("HTTP 403") || reason.startsWith("HTTP 429"));
    }

    /**
     * Not when the refusal is in the future: the clock was wrong then
     */
    private boolean isPaused(long refusedMs) {
        long passedMs = mClock.now() - refusedMs;

        return refusedMs != NOT_REFUSED && passedMs >= 0 && passedMs < REFUSED_PAUSE_MS;
    }

    private boolean isSearched(String name) {
        return getKnown(name) != null || mFailedNames.contains(getKey(name));
    }

    private Boolean getKnown(String name) {
        Answer answer = mAnswers.get(getKey(name));
        return answer != null ? answer.isChannel : null;
    }

    /**
     * As {@link #getKnown(String)}, collects the stale answer to search again
     */
    private Boolean getKnown(String name, long nowMs, Map<String, String> staleNames) {
        String key = getKey(name);
        Answer answer = mAnswers.get(key);

        if (answer != null && answer.isStale(nowMs) && !mFailedNames.contains(key)) {
            staleNames.putIfAbsent(key, name);
        }

        return answer != null ? answer.isChannel : null;
    }

    /**
     * @param staleNames gets the stale answers the verdict read
     */
    private Verdict judgeCard(String author, Map<String, String> staleNames) {
        long nowMs = mClock.now();

        return judgeCard(author, name -> getKnown(name, nowMs, staleNames));
    }

    /**
     * As the uploader told, else by the names (see {@link #judge})
     */
    private Verdict judgeCard(String author, NameCheck check) {
        Answer answer = isCandidate(author) ? mAnswers.get(getKey(author)) : null;

        return answer != null && answer.isCollaboration ? Verdict.YES : judge(author, check);
    }

    private Map<String, String> getStaleNames(String author) {
        Map<String, String> staleNames = new LinkedHashMap<>();
        judgeCard(author, staleNames);

        return staleNames;
    }

    /**
     * The rule, over the names known so far: "X and Y" is a collaboration when it isn't a channel name
     * itself and both sides of one of its "and"s are
     * @return the answer or, while undecided, the name to look up next
     */
    static Verdict judge(String author, NameCheck check) {
        if (!isCandidate(author)) {
            return Verdict.NO;
        }

        String whole = author.trim();
        Boolean isChannel = check.isChannelName(whole);

        if (isChannel == null) {
            return Verdict.need(whole);
        }

        if (isChannel) {
            return Verdict.NO; // one channel with "and" in its name
        }

        // Each "and", in case a collaborator's own name has one
        for (int index = author.indexOf(SEPARATOR); index != -1; index = author.indexOf(SEPARATOR, index + 1)) {
            String first = author.substring(0, index).trim();
            String second = author.substring(index + SEPARATOR.length()).trim();

            if (first.isEmpty() || second.isEmpty()) {
                continue;
            }

            Boolean isFirstChannel = check.isChannelName(first);

            if (isFirstChannel == null) {
                return Verdict.need(first);
            }

            if (!isFirstChannel) {
                continue;
            }

            Boolean isSecondChannel = check.isChannelName(second);

            if (isSecondChannel == null) {
                return Verdict.need(second);
            }

            if (isSecondChannel) {
                return Verdict.YES;
            }
        }

        return Verdict.NO;
    }

    /**
     * A found channel is called exactly that, without case. The rest are only like it (e.g. "Jesser Gaming" for "Jesser").
     */
    static boolean containsName(List<String> names, String name) {
        String key = getKey(name);

        for (String found : names) {
            if (key.equals(getKey(found))) {
                return true;
            }
        }

        return false;
    }

    /**
     * Without case, and the spaces around. YouTube might put a no-break space inside.
     */
    static String getKey(String name) {
        return name != null ? name.replace(' ', ' ').trim().toLowerCase(Locale.ROOT) : null;
    }

    /**
     * Searches with the given one from now on and forgets every name. No uploader is told.
     */
    void resetForTesting(ChannelSearch search) {
        resetForTesting(search,
                videoId -> Observable.error(new IllegalStateException(RxHelper.NULL_RESULT + ": HTTP 401 (www.youtube.com)")),
                System::currentTimeMillis);
    }

    /**
     * As {@link #resetForTesting(ChannelSearch)}, the uploaders are asked of the given ones and the answers are timed by the given clock
     */
    void resetForTesting(ChannelSearch search, Uploaders uploaders, Clock clock) {
        mChannelSearch = search;
        mUploaders = uploaders;
        mClock = clock;
        mAnswers.clear();
        mFailedNames.clear();
        mRunningSearches.clear();
        mUntoldVideoIds.clear();
        mRunningAsks.clear();
        mRefusedMs = NOT_REFUSED;
        mUploadersRefusedMs = NOT_REFUSED;
        mTurnsAction.dispose();
        startTurns();

        synchronized (mRecheckNames) {
            mRecheckNames.clear();
            mRecheckCards.clear();
            mIsRechecking = false;
        }
    }

    private void restoreNames() {
        String content = FileHelpers.getFileContents(mNamesFile);

        if (content != null) {
            readNames(content, mAnswers);
        }
    }

    private void saveNames() {
        String content;

        synchronized (mAnswers) {
            content = writeNames(mAnswers);
        }

        File parent = mNamesFile.getParentFile();

        if (parent != null && (parent.exists() || parent.mkdirs())) {
            FileHelpers.stringToFile(content, mNamesFile);
        }
    }

    /**
     * Lines of the name key, 1, 0 or 2 and the time of the answer (see {@link #writeNames}). A line without the time was saved
     * before the answers had one: as old as can be, so its "not a channel" is searched again.<br/>
     * A search done while the file was read is newer: an answer already there is kept.
     */
    static void readNames(String content, Map<String, Answer> answers) {
        for (String line : content.split("\n")) {
            String[] fields = line.split("\t");

            if ((fields.length != 2 && fields.length != 3) || fields[0].isEmpty()) {
                continue;
            }

            long checkedMs = fields.length == 3 ? parseTime(fields[2]) : 0;

            if (COLLABORATION.equals(fields[1])) {
                answers.putIfAbsent(fields[0], Answer.collaboration(checkedMs));
            } else if (CHANNEL.equals(fields[1]) || NOT_CHANNEL.equals(fields[1])) {
                answers.putIfAbsent(fields[0], new Answer(CHANNEL.equals(fields[1]), checkedMs));
            }
        }
    }

    /**
     * In the order of the map, so the least recently used stay first. The caller holds its lock.
     */
    static String writeNames(Map<String, Answer> answers) {
        StringBuilder content = new StringBuilder();

        for (Map.Entry<String, Answer> entry : answers.entrySet()) {
            if (entry.getKey().contains("\t") || entry.getKey().contains("\n")) {
                continue;
            }

            Answer answer = entry.getValue();
            content.append(entry.getKey())
                    .append('\t').append(answer.isCollaboration ? COLLABORATION : answer.isChannel ? CHANNEL : NOT_CHANNEL)
                    .append('\t').append(answer.checkedMs).append('\n');
        }

        return content.toString();
    }

    /**
     * @return 0 for a broken time: its "not a channel" is searched again
     */
    private static long parseTime(String time) {
        try {
            return Long.parseLong(time);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
