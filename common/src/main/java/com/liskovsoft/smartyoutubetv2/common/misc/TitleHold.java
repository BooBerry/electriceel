package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;

import androidx.annotation.Nullable;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.HomeLoads;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import io.reactivex.Completable;
import io.reactivex.Observable;
import io.reactivex.disposables.CompositeDisposable;
import io.reactivex.subjects.AsyncSubject;

/**
 * Holds rows that are filled before they're shown (e.g. Home's, see GroupFiller) for the titles of their cards, with the Unlocalized
 * video titles option (see UnlocalizedTitleManager): once, when all their pages are in. Held for each page in turn, a row of five pages
 * would come seconds later.<br/>
 * The titles of a page are looked up from when it's in, while the next one is read, and it's held for
 * {@value UnlocalizedTitleManager#MAX_HOLD_MS} ms at most from then: the holds of the pages that came together don't add up either.
 */
public class TitleHold {
    private static final String TAG = TitleHold.class.getSimpleName();
    private final Context mContext;
    private final List<MediaGroup> mPage;
    @Nullable
    private final BrowseSection mSection;
    private final CompositeDisposable mLateLookups;
    @Nullable
    private final HomeLoads.Recorder mHomeLoad;
    private final List<Completable> mPagesHeld = new ArrayList<>();

    private TitleHold(Context context, List<MediaGroup> page, @Nullable BrowseSection section, CompositeDisposable lateLookups,
                      @Nullable HomeLoads.Recorder homeLoad) {
        mContext = context;
        mPage = page;
        mSection = section;
        mLateLookups = lateLookups;
        mHomeLoad = homeLoad;
    }

    /**
     * Looks up the titles of a page of rows. What hides some of its videos is known (see HiddenVideoResolver.resolveGroupsWithoutTitles).
     * @param lateLookups the lookups go with it, once the cards are gone (e.g. another section): also the ones left after the hold
     * @param homeLoad the load of Home the page is of, to time how long it's held, null when it's of another section
     */
    public static TitleHold begin(Context context, List<MediaGroup> page, @Nullable BrowseSection section, CompositeDisposable lateLookups,
                                  @Nullable HomeLoads.Recorder homeLoad) {
        TitleHold hold = new TitleHold(context, page, section, lateLookups, homeLoad);
        hold.lookUp(page);

        return hold;
    }

    public List<MediaGroup> getPage() {
        return mPage;
    }

    /**
     * The next page of one of the rows (see HiddenVideoResolver.resolveGroupWithoutTitles)
     */
    public void addNextPage(MediaGroup nextPage) {
        lookUp(Collections.singletonList(nextPage));
    }

    private void lookUp(List<MediaGroup> mediaGroups) {
        // No context before the app is initialized
        if (mContext == null || !UnlocalizedTitleManager.instance(mContext).isEnabled()) {
            return;
        }

        AsyncSubject<Boolean> known = AsyncSubject.create();

        synchronized (mPagesHeld) {
            mPagesHeld.add(known.ignoreElements());
        }

        mLateLookups.add(UnlocalizedTitleManager.instance(mContext)
                .resolve(HiddenVideoResolver.createGroups(mediaGroups, mSection), mLateLookups)
                // Also when the lookups are let go
                .doFinally(known::onComplete)
                .subscribe(unused -> {},
                        error -> Log.e(TAG, "Can't look up the titles: %s", error.getMessage())));
    }

    /**
     * @param rows made of the pages: they get the titles found since. One that a hidden word is in goes before it's shown.
     * @return the rows, once the pages are held no more
     */
    public Observable<List<VideoGroup>> hold(List<VideoGroup> rows) {
        List<Completable> pagesHeld;

        synchronized (mPagesHeld) {
            pagesHeld = new ArrayList<>(mPagesHeld);
        }

        if (pagesHeld.isEmpty()) {
            return Observable.just(rows);
        }

        // The wait alone, not the time the rows take to get the titles
        Observable<Boolean> held = HomeLoads.track(mHomeLoad, mPage, HomeLoads.WAIT_UNLOCALIZED_TITLES,
                Completable.merge(pagesHeld).toSingleDefault(true).toObservable());

        return held.map(unused -> {
            UnlocalizedTitleManager titleManager = UnlocalizedTitleManager.instance(mContext);

            for (VideoGroup row : rows) {
                if (titleManager.hasNewTitle(row)) {
                    row.refilter(null);
                }
            }

            return rows;
        });
    }
}
