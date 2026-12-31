package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;

import androidx.annotation.Nullable;

import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.HomeLoads;

import java.util.ArrayList;
import java.util.Collection;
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
import io.reactivex.subjects.PublishSubject;
import io.reactivex.subjects.Subject;

/**
 * What AiSList needs to know of a page: its lists, the handles of the channel names and YouTube's AI labels of the videos. And which of
 * its videos are collaborations (see CollaborationManager). The page is held for it (see HiddenVideoResolver), {@value #MAX_HOLD_MS} ms
 * at most: a request per unknown channel, a few at a time, took 24 seconds for a page of search results, and the channel searches
 * YouTube refused over 29 for one of Subscriptions. Then the page is shown with what's known, and the lookups left go on, the ones not
 * started too. The filters are applied again to the cards shown as their answers come (see ShownVideoFilter), a few answers together: a
 * video gets its mark then, or goes where it's hidden.<br/>
 * The pages shown share one queue for the names left, so they never crowd the requests of a page still held.<br/>
 * Ends with its owner (e.g. another search), otherwise once everything is known. A failed lookup leaves its video shown.
 */
final class AiSListLookups implements Disposable {
    private static final String TAG = AiSListLookups.class.getSimpleName();
    static final long MAX_HOLD_MS = 5_000;
    // The answers of this long are applied together: each time goes over every card of every screen
    static final long APPLY_PERIOD_MS = 1_000;
    // The names left of the pages shown, a page after another (see AiSListManager.lookUpHandles for how many names at a time)
    @Nullable
    private static Subject<Observable<String>> sLateNames;
    @Nullable
    private static Disposable sLateNamesAction;
    // The pages with answers the cards don't have yet
    private static final Set<AiSListLookups> sAnswered = new LinkedHashSet<>();
    private static boolean sIsApplyDue;
    private static int sApplyCount;
    @Nullable
    private static Scheduler sScheduler;
    private final Context mContext;
    private final AiSListManager mManager;
    private final boolean mUsesLists;
    private final Map<String, String> mNames;
    private final Collection<String> mLabelIds;
    private final Map<String, String> mAuthors;
    @Nullable
    private final CompositeDisposable mOwner;
    private final AsyncSubject<Boolean> mLabels = AsyncSubject.create();
    private final AsyncSubject<Boolean> mCollaborations = AsyncSubject.create();
    private final BehaviorSubject<Boolean> mEnded = BehaviorSubject.create();
    private final CompositeDisposable mActions = new CompositeDisposable();
    private volatile boolean mAreListsKnown;
    private volatile boolean mIsPageOut;
    @Nullable
    private HomeLoads.Recorder mHomeLoad;
    @Nullable
    private Object mHomePage;
    // Of the lookups that go on after the wait: the lists, the names, the labels, the collaborations
    private int mPartsLeft;
    private boolean mIsFinished;

    /**
     * @param usesLists a list of AiSList applies to the page: known handles are checked against them too, e.g. at the first start
     * @param names the names AiSList alone needs (see AiSListManager.resolveHandles)
     * @param labelIds the videos to ask YouTube's label of (see AiLabelManager.resolve)
     * @param authors the channel names that might be a collaboration's -> a video of theirs (see CollaborationManager.resolve)
     * @param owner ends the lookups that go on after the wait when it's cleared, null: they go on till everything is known
     */
    AiSListLookups(Context context, boolean usesLists, Map<String, String> names, Collection<String> labelIds, Map<String, String> authors,
                   @Nullable CompositeDisposable owner) {
        mContext = context.getApplicationContext();
        mManager = AiSListManager.instance(context);
        mUsesLists = usesLists;
        mNames = names;
        mLabelIds = labelIds;
        mAuthors = authors;
        mOwner = owner;
    }

    /**
     * Times the wait for each of the lookups (see {@link #hold}), not the ones that go on after it
     * @param homeLoad the load of Home the page is of, null when it's of another section
     * @param page as HomeLoads.Recorder#onPage got it
     */
    void timeFor(@Nullable HomeLoads.Recorder homeLoad, Object page) {
        if (homeLoad != null) {
            mHomeLoad = homeLoad;
            mHomePage = page;
        }
    }

    /**
     * Starts the lookups. Emits once they're done, the failed ones too, or after {@link #MAX_HOLD_MS}.
     * @param before looked up before the names: the ones the page is held for whatever it takes
     */
    Observable<Boolean> hold(Observable<Boolean> before) {
        if (!mUsesLists && mNames.isEmpty() && mLabelIds.isEmpty() && mAuthors.isEmpty()) {
            return Observable.just(true);
        }

        return Observable.defer(() -> {
            // Not by the wait: its end would cancel them
            mActions.add(AiLabelManager.instance(mContext).resolve(mLabelIds)
                    .subscribe(mLabels::onNext, mLabels::onError, mLabels::onComplete));
            mActions.add(CollaborationManager.instance(mContext).resolve(mAuthors)
                    .subscribe(mCollaborations::onNext, mCollaborations::onError, mCollaborations::onComplete));

            Observable<Boolean> lists = mUsesLists ? mManager.awaitLists(getScheduler()).doOnNext(ended -> mAreListsKnown = true)
                    : Observable.just(true);
            Observable<Boolean> names = mNames.isEmpty() ? Observable.just(true) : before.concatMap(known -> mManager.resolveHandles(mNames));

            return Observable.zip(
                    HomeLoads.track(mHomeLoad, mHomePage, HomeLoads.WAIT_AI_LISTS, lists),
                    HomeLoads.track(mHomeLoad, mHomePage, HomeLoads.WAIT_AI_NAMES, names),
                    HomeLoads.track(mHomeLoad, mHomePage, HomeLoads.WAIT_AI_LABELS, mLabels),
                    HomeLoads.track(mHomeLoad, mHomePage, HomeLoads.WAIT_COLLABORATIONS, mCollaborations),
                    (listed, named, labelled, collaborated) -> true)
                    // Ends the names' lookups not started too: they start again from where they were (see goOn)
                    .timeout(MAX_HOLD_MS, TimeUnit.MILLISECONDS, getScheduler(), Observable.defer(() -> {
                        goOn();
                        return Observable.just(true);
                    }));
        });
    }

    /**
     * The page is shown: its lookups left, without it waiting
     */
    private void goOn() {
        Log.d(TAG, "The page is shown before all is known of its %s channel names, %s videos and %s possible collaborations",
                mNames.size(), mLabelIds.size(), mAuthors.size());

        if (mOwner != null) {
            mOwner.add(this);
        }

        // The names
        mPartsLeft = 1;

        if (mUsesLists && !mAreListsKnown) {
            goOnWith(mManager.awaitLists(getScheduler()));
        }

        if (!mLabels.hasComplete()) {
            goOnWith(mLabels);
        }

        if (!mCollaborations.hasComplete()) {
            goOnWith(mCollaborations);
        }

        getLateNames().onNext(Observable.defer(() -> isDisposed() ? Observable.<String>empty() : mManager.lookUpHandles(mNames))
                .takeUntil(mEnded)
                .doOnNext(name -> {
                    // Most channels are on no list: their cards stay as they are
                    if (mManager.isListed(name)) {
                        onAnswer();
                    }
                })
                .onErrorResumeNext(error -> {
                    Log.e(TAG, "Can't look up the names left: %s", error.getMessage());
                    return Observable.empty();
                })
                .doOnComplete(this::onPartEnded));
    }

    private void goOnWith(Observable<Boolean> lookup) {
        mPartsLeft++;
        mActions.add(lookup.subscribe(
                found -> onAnswer(),
                error -> {
                    Log.e(TAG, "Can't look up what's left: %s", error.getMessage());
                    onPartEnded();
                },
                this::onPartEnded));
    }

    private void onPartEnded() {
        mPartsLeft--;

        if (mPartsLeft == 0) {
            mIsFinished = true;
            // Once more, whatever was found: nothing looks at the page after that
            onAnswer();
        }
    }

    private void onAnswer() {
        if (isDisposed()) {
            return;
        }

        sAnswered.add(this);

        if (!sIsApplyDue) {
            sIsApplyDue = true;
            getScheduler().scheduleDirect(AiSListLookups::applyAnswers, APPLY_PERIOD_MS, TimeUnit.MILLISECONDS);
        }
    }

    private static void applyAnswers() {
        sIsApplyDue = false;

        // The pages were left meanwhile
        if (sAnswered.isEmpty()) {
            return;
        }

        List<AiSListLookups> pages = new ArrayList<>(sAnswered);
        sAnswered.clear();

        for (AiSListLookups page : pages) {
            if (page.mIsFinished && page.mOwner != null) {
                page.mOwner.delete(page);
            }
        }

        sApplyCount++;
        ShownVideoFilter.apply(pages.get(0).mContext);
    }

    /**
     * How many times the answers were applied to the cards shown: a group made before the last time and shown after it doesn't have them
     * (see VideoGroup.refilterIfMissed)
     */
    static int getApplyCount() {
        return sApplyCount;
    }

    /**
     * The page comes out, before anything is done with it
     */
    void onPageOut() {
        mIsPageOut = true;
    }

    /**
     * The load the page is of is let go: nothing is looked up for a page still held. One that came out may let go of its own load as it's
     * shown (e.g. ChannelUploadsPresenter.update): its lookups left go on, they end with their owner.
     */
    void onLoadDisposed() {
        if (!mIsPageOut) {
            dispose();
        }
    }

    /**
     * The page is gone, or it never came: nothing of it is looked up any more, but the names being asked right now
     */
    @Override
    public void dispose() {
        mActions.dispose();
        mEnded.onNext(true);
        sAnswered.remove(this);
    }

    @Override
    public boolean isDisposed() {
        return mActions.isDisposed();
    }

    private static Subject<Observable<String>> getLateNames() {
        if (sLateNames == null) {
            sLateNames = PublishSubject.create();
            sLateNamesAction = sLateNames
                    .concatMap(names -> names)
                    .subscribe(name -> {}, error -> Log.e(TAG, "Can't look up the names left: %s", error.getMessage()));
        }

        return sLateNames;
    }

    private static Scheduler getScheduler() {
        return sScheduler != null ? sScheduler : AndroidSchedulers.mainThread();
    }

    /**
     * Times the wait and the answers with the given one from now on (null: the main thread), and forgets the pages
     */
    static void resetForTesting(@Nullable Scheduler scheduler) {
        RxHelper.disposeActions(sLateNamesAction);
        sScheduler = scheduler;
        sLateNames = null;
        sAnswered.clear();
        sIsApplyDue = false;
    }
}
