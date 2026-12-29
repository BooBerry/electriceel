package com.liskovsoft.leanbackassistant.media;

import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;
import androidx.annotation.WorkerThread;

import com.liskovsoft.googlecommon.common.helpers.ConnectionErrors;
import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.okhttp.OkHttpManager;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Which images of i.ytimg.com are there (see WidescreenThumbnail#ofHighRes): a HEAD request each, all at once, whose answers are kept
 * while the process lives, so a video is asked of once and not at each update of the channels (every few minutes). A missing one is
 * asked again after MISSING_RECHECK_MS: a new video gets its hq720 once YouTube has made its HD.
 * <p>
 * A request that tells neither (no connection, no answer by WAIT_MS, an error answer) pauses the requests for PAUSE_MS, the images
 * taken as missing meanwhile: a run doesn't wait for each of its rows (see UpdateRunLimit), and the tiles get the thumbnail they had
 * before.
 */
public final class ThumbnailCheck implements WidescreenThumbnail.Check {
    private static final String TAG = ThumbnailCheck.class.getSimpleName();
    /**
     * About 25 rows of 40 videos
     */
    private static final int MAX_URLS = 1_000;
    @VisibleForTesting
    static final long MISSING_RECHECK_MS = 6 * 60 * 60 * 1_000L;
    /**
     * Longer than a run (see UpdateRunLimit#MAX_RUN_MS), and than the time to the next one: with no answer lately, that one doesn't ask
     */
    @VisibleForTesting
    static final long PAUSE_MS = 10 * 60 * 1_000L;
    /**
     * Of a row's requests: OkHttp makes five at a time to a host
     */
    private static final long WAIT_MS = 10_000;
    /**
     * Of mChecked: the image is there. Otherwise its value is when it was found missing.
     */
    private static final long FOUND = -1;
    /**
     * With the app's client: its proxy, its lookups, its connections
     */
    public static final ThumbnailCheck INSTANCE =
            new ThumbnailCheck(() -> OkHttpManager.instance().getClient(), SystemClock::elapsedRealtime, WAIT_MS);
    private final Map<String, Long> mChecked = new LinkedHashMap<String, Long>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
            return size() > MAX_URLS;
        }
    };
    private final Supplier<OkHttpClient> mClient;
    private final Clock mClock;
    private final long mWaitMs;
    private long mPausedTillMs;

    @VisibleForTesting
    interface Clock {
        long now();
    }

    @VisibleForTesting
    ThumbnailCheck(Supplier<OkHttpClient> client, Clock clock, long waitMs) {
        mClient = client;
        mClock = clock;
        mWaitMs = waitMs;
    }

    @WorkerThread
    @Override
    public Set<String> existing(Set<String> urls) {
        Set<String> result = new HashSet<>();
        Map<String, HttpUrl> toAsk = new HashMap<>();

        synchronized (this) {
            long now = mClock.now();

            for (String url : urls) {
                Long checked = mChecked.get(url);

                if (checked != null && (checked == FOUND || now - checked < MISSING_RECHECK_MS)) {
                    if (checked == FOUND) {
                        result.add(url);
                    }
                } else if (now >= mPausedTillMs) {
                    HttpUrl httpUrl = HttpUrl.parse(url);

                    if (httpUrl != null) {
                        toAsk.put(url, httpUrl);
                    }
                }
            }
        }

        if (!toAsk.isEmpty()) {
            result.addAll(request(toAsk));
        }

        return result;
    }

    /**
     * Each answer is kept (see mChecked). The requests not answered by mWaitMs are cancelled.
     *
     * @return the ones that are there
     */
    private Set<String> request(Map<String, HttpUrl> urls) {
        Set<String> found = Collections.synchronizedSet(new HashSet<>());
        Set<String> missing = Collections.synchronizedSet(new HashSet<>());
        CountDownLatch ended = new CountDownLatch(urls.size());
        List<Call> calls = new ArrayList<>(urls.size());
        OkHttpClient client = mClient.get();

        for (Map.Entry<String, HttpUrl> entry : urls.entrySet()) {
            String url = entry.getKey();
            HttpUrl httpUrl = entry.getValue();
            Call call = client.newCall(new Request.Builder().url(httpUrl).head().build());
            calls.add(call);

            call.enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {
                    if (!call.isCanceled()) {
                        String why = ConnectionErrors.describe(e);
                        onUnknown(RetrofitHelper.withHost(why != null ? why : e.getClass().getSimpleName(), httpUrl.host()));
                    }

                    ended.countDown();
                }

                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) {
                    int code = response.code();
                    response.close(); // it has no body: the connection goes back to the pool

                    if (code == 200) {
                        found.add(url);
                    } else if (code == 404) {
                        missing.add(url);
                    } else {
                        onUnknown(RetrofitHelper.withHost("HTTP " + code, httpUrl.host()));
                    }

                    ended.countDown();
                }
            });
        }

        try {
            ended.await(mWaitMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        for (Call call : calls) {
            call.cancel(); // the ones not answered: of no use now
        }

        Set<String> foundNow;
        Set<String> missingNow;

        synchronized (found) {
            foundNow = new HashSet<>(found);
        }

        synchronized (missing) {
            missingNow = new HashSet<>(missing);
        }

        synchronized (this) {
            long now = mClock.now();

            for (String url : foundNow) {
                mChecked.put(url, FOUND);
            }

            for (String url : missingNow) {
                mChecked.put(url, now);
            }

            if (foundNow.size() + missingNow.size() < urls.size()) {
                mPausedTillMs = now + PAUSE_MS;
            }
        }

        return foundNow;
    }

    private static void onUnknown(String why) {
        Log.e(TAG, "Thumbnail checks paused: " + why);
    }
}
