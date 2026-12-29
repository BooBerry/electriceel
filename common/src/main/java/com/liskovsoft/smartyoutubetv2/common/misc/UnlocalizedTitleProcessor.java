package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;

import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import io.reactivex.Observable;
import io.reactivex.disposables.CompositeDisposable;

/**
 * Gives the cards shown the titles that weren't known when they were made, as they're found (see UnlocalizedTitleManager)
 */
public class UnlocalizedTitleProcessor implements BrowseProcessor {
    private static final String TAG = UnlocalizedTitleProcessor.class.getSimpleName();
    private final OnItemReady mOnItemReady;
    private final UnlocalizedTitleManager mTitleManager;
    private final CompositeDisposable mActions = new CompositeDisposable();
    // The cards that wait for their title, by reference: a page added to the group processes the ones before it again
    private final Set<Video> mWaiting = Collections.newSetFromMap(new IdentityHashMap<>());

    public UnlocalizedTitleProcessor(Context context, OnItemReady onItemReady) {
        mOnItemReady = onItemReady;
        mTitleManager = UnlocalizedTitleManager.instance(context);
    }

    @Override
    public void process(VideoGroup videoGroup) {
        if (videoGroup == null || videoGroup.isEmpty() || !mTitleManager.isEnabled()) {
            return;
        }

        List<Video> cards = new ArrayList<>();

        for (Video video : videoGroup.getVideos()) {
            if (UnlocalizedTitleManager.isCandidate(video) && !mTitleManager.isSettled(video) && mWaiting.add(video)) {
                cards.add(video);
            }
        }

        if (cards.isEmpty()) {
            return;
        }

        mActions.add(Observable.fromIterable(cards)
                .flatMap(video -> mTitleManager.follow(video).doFinally(() -> mWaiting.remove(video)))
                .subscribe(mOnItemReady::onItemReady,
                        error -> Log.e(TAG, "Can't show the unlocalized titles: %s", error.getMessage())));
    }

    @Override
    public void dispose() {
        mActions.clear();
        mWaiting.clear();
    }
}
