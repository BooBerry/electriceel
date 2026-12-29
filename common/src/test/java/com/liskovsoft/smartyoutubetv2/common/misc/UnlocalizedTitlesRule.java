package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;

import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.rules.ExternalResource;
import org.robolectric.RuntimeEnvironment;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import io.reactivex.Observable;
import io.reactivex.schedulers.TestScheduler;
import io.reactivex.subjects.PublishSubject;

/**
 * The Unlocalized video titles option on, its titles known to no one yet: YouTube answers when the test says (see answer), or at once
 * with a title set before (see setTitle)
 */
public final class UnlocalizedTitlesRule extends ExternalResource {
    /**
     * What a lookup fails with, as the service gives it (see RxHelper.fromCallable)
     */
    public static final String PRIVATE = RxHelper.NULL_RESULT + ": HTTP 403 (www.youtube.com)";
    public static final String TOO_MANY = RxHelper.NULL_RESULT + ": HTTP 429 (www.youtube.com)";
    public static final String TIMED_OUT = RxHelper.NULL_RESULT + ": timed out (www.youtube.com)";
    private final List<String> mAsked = new ArrayList<>();
    private final Map<String, String> mTitles = new HashMap<>();
    private final Map<String, PublishSubject<String>> mPending = new HashMap<>();
    private TestScheduler mScheduler;

    @Override
    protected void before() {
        mAsked.clear();
        mTitles.clear();
        mPending.clear();
        mScheduler = new TestScheduler();
        GlobalPreferences.instance(getContext());
        setEnabled(true);
        getManager().resetForTesting(this::getTitle, mScheduler);
        deleteFile();
    }

    @Override
    protected void after() {
        setEnabled(false);
        getManager().resetForTesting(videoId -> Observable.never(), null);
        deleteFile();
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    public UnlocalizedTitleManager getManager() {
        return UnlocalizedTitleManager.instance(getContext());
    }

    public void setEnabled(boolean isEnabled) {
        MainUIData.instance(getContext()).setUnlocalizedTitlesEnabled(isEnabled);
    }

    /**
     * YouTube gives it as soon as it's asked
     */
    public void setTitle(String videoId, String title) {
        mTitles.put(videoId, title);
    }

    public void answer(String videoId, String title) {
        PublishSubject<String> pending = mPending.remove(videoId);
        pending.onNext(title);
        pending.onComplete();
    }

    public void fail(String videoId, String message) {
        mPending.remove(videoId).onError(new IllegalStateException(message));
    }

    /**
     * The videos YouTube was asked for since the last time, in order
     */
    public List<String> takeAsked() {
        List<String> result = new ArrayList<>(mAsked);
        mAsked.clear();
        return result;
    }

    /**
     * The time of the hold, of the pauses before another try, and of the titles' age
     */
    public void advance(long ms) {
        mScheduler.advanceTimeBy(ms, TimeUnit.MILLISECONDS);
    }

    private Observable<String> getTitle(String videoId) {
        mAsked.add(videoId);

        if (mTitles.containsKey(videoId)) {
            return Observable.just(mTitles.get(videoId));
        }

        PublishSubject<String> pending = PublishSubject.create();
        mPending.put(videoId, pending);
        return pending;
    }

    private void deleteFile() {
        File file = getManager().getTitlesFileForTesting();

        if (file.exists()) {
            file.delete();
        }
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }
}
