package com.liskovsoft.smartyoutubetv2.common.utils;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.Key;
import com.bumptech.glide.load.engine.cache.DiskCache;
import com.bumptech.glide.request.FutureTarget;
import com.bumptech.glide.signature.EmptySignature;
import com.bumptech.glide.signature.ObjectKey;
import com.liskovsoft.googlecommon.common.helpers.YouTubeHelper;
import com.liskovsoft.sharedutils.mylogger.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Checks that an image of Glide's caches is still the one at its url, as a browser does: one that changed there (e.g. a thumbnail its
 * uploader replaced, a live stream's) is downloaded again and replaces it, one that didn't stays. Checked when it's shown and the time
 * the server gave it is over (its max-age: 2 h for a thumbnail, a day for an avatar).<br/>
 * By the url's ETag, of a HEAD request. Glide's fetcher doesn't hand out the headers of its download: a HEAD notes the ETag right after
 * it. An image cached without one (before this, or that HEAD failed) is downloaded again, as it can't be told. One whose server gives
 * none stays as it is.<br/>
 * A changed image is downloaded under a signature of its own (the url's version, see {@link #getVersion}), and shown once it's in:
 * a failed download leaves the cached one. The old one leaves Glide's disk cache by itself, as the least used.<br/>
 * Its notes are in Glide's disk cache too, an entry per url, kept and dropped with the images (see GlideCachingModule).
 */
public final class ImageRefresh {
    private static final String TAG = ImageRefresh.class.getSimpleName();
    private static final Charset CHARSET = Charset.forName("UTF-8");
    private static final String VERSIONS_NAME = "image_refresh_versions";
    // The urls whose image changed, most never do: the ones that changed longest ago are dropped past it (see #setVersion)
    private static final int MAX_VERSIONS = 1000;
    // No max-age: as a thumbnail's
    private static final long DEFAULT_FRESH_MS = TimeUnit.HOURS.toMillis(2);
    // A check that failed (no network, the server's error): not again right away
    private static final long RETRY_MS = TimeUnit.MINUTES.toMillis(10);
    private static final int TIMEOUT_MS = 10_000;
    private static final Handler sHandler = new Handler(Looper.getMainLooper());
    private static final ExecutorService sExecutor = Executors.newFixedThreadPool(2, runnable -> {
        Thread thread = new Thread(() -> {
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
            runnable.run();
        }, TAG);
        thread.setDaemon(true);
        return thread;
    });
    // Main thread only: when each url is to be checked again, and the ones being checked, with what to run when they changed
    private static final Map<String, Long> sFreshUntil = new HashMap<>();
    private static final Map<String, List<Runnable>> sPending = new HashMap<>();
    private static volatile DiskCache sDiskCache;
    private static volatile SharedPreferences sVersions;
    private static volatile OkHttpClient sClient;

    private ImageRefresh() {
    }

    /**
     * Glide's, once it's made (see GlideCachingModule). None (e.g. no storage): no checks, the images aren't kept anyway.
     */
    public static void setDiskCache(@Nullable DiskCache diskCache) {
        sDiskCache = diskCache;
    }

    /**
     * The versions start loading, on a thread of their own (SharedPreferences'): the first card doesn't wait for them on the main one
     */
    public static void init(Context context) {
        getVersions(context);
    }

    /**
     * The version of the url's image: 0 till it changed, a new one each time it did. Every load of an image that's checked has its
     * signature ({@link #getSignature}), and tells it when it's shown ({@link #onShown}).
     */
    public static long getVersion(Context context, @Nullable String url) {
        return url != null ? getVersions(context).getLong(url, 0) : 0;
    }

    /**
     * The signature of a version of an image in Glide's caches: the plain one for the first
     */
    @NonNull
    public static Key getSignature(long version) {
        return version == 0 ? EmptySignature.obtain() : new ObjectKey(version);
    }

    /**
     * An image loaded with its version's signature is shown (a listener's onResourceReady). Just downloaded: its ETag is noted. From the
     * caches: checked when its time is over, and onChanged run when it changed and its new one is in: the load is to be done again, it
     * has the new version. Main thread.
     */
    public static void onShown(Context context, @Nullable Object model, long version, DataSource dataSource, Runnable onChanged) {
        if (!(model instanceof String) || !((String) model).startsWith("http") || dataSource == DataSource.LOCAL) {
            return;
        }

        String url = (String) model;
        Context appContext = context.getApplicationContext();

        // Changed while this one loaded (e.g. the same thumbnail on another card): its new one is in already. Posted: no load can
        // start in Glide's callback.
        if (version != getVersions(appContext).getLong(url, 0)) {
            sHandler.post(onChanged);
            return;
        }

        Long freshUntil = sFreshUntil.get(url);

        if (freshUntil != null && freshUntil > System.currentTimeMillis()) {
            return;
        }

        List<Runnable> pending = sPending.get(url);

        // Its check runs (e.g. the same thumbnail on another card): told too
        if (pending != null) {
            pending.add(onChanged);
            return;
        }

        pending = new ArrayList<>();
        pending.add(onChanged);
        sPending.put(url, pending);

        boolean isDownloaded = dataSource == DataSource.REMOTE;

        sExecutor.execute(() -> {
            Result result;

            try {
                result = isDownloaded ? note(url, version) : check(appContext, url, version);
            } catch (RuntimeException e) { // e.g. a vendor's SecurityException: as a failed check
                Log.e(TAG, "Check of %s failed: %s", url, e);
                result = new Result(false, System.currentTimeMillis() + RETRY_MS);
            }

            Result done = result;
            sHandler.post(() -> onResult(url, done));
        });
    }

    private static void onResult(String url, Result result) {
        sFreshUntil.put(url, result.freshUntil);
        List<Runnable> pending = sPending.remove(url);

        if (result.isChanged && pending != null) {
            for (Runnable onChanged : pending) {
                onChanged.run();
            }
        }
    }

    /**
     * Just downloaded: the ETag it has
     */
    private static Result note(String url, long version) {
        if (sDiskCache == null) {
            return new Result(false, Long.MAX_VALUE);
        }

        Head head = head(url);

        if (head == null) {
            return new Result(false, System.currentTimeMillis() + RETRY_MS);
        }

        if (head.etag != null) {
            writeEntry(url, new Entry(version, head.etag, head.freshUntil));
        }

        return new Result(false, head.freshUntil);
    }

    private static Result check(Context context, String url, long version) {
        long now = System.currentTimeMillis();

        if (sDiskCache == null) {
            return new Result(false, Long.MAX_VALUE);
        }

        Entry entry = readEntry(url);
        // Of the image shown: a version dropped (see #setVersion) has the plain signature again, and its image isn't known
        boolean isKnown = entry != null && entry.version == version;

        // Checked in an earlier run of the app
        if (isKnown && entry.freshUntil > now) {
            return new Result(false, entry.freshUntil);
        }

        Head head = head(url);

        if (head == null) {
            return new Result(false, now + RETRY_MS);
        }

        // Can't be told: the cached one stays
        if (head.etag == null) {
            return new Result(false, head.freshUntil);
        }

        if (isKnown && head.etag.equals(entry.etag)) {
            writeEntry(url, new Entry(version, head.etag, head.freshUntil));
            return new Result(false, head.freshUntil);
        }

        // Changed, or not known: downloaded again, as a new version
        long newVersion = Math.max(now, version + 1);

        if (!download(context, url, newVersion)) {
            return new Result(false, now + RETRY_MS);
        }

        Log.d(TAG, "Changed: %s (%s, was %s)", url, head.etag, isKnown ? entry.etag : "not known");

        // The entry first: a version without its entry isn't known
        writeEntry(url, new Entry(newVersion, head.etag, head.freshUntil));
        setVersion(context, url, newVersion);

        return new Result(true, head.freshUntil);
    }

    /**
     * Its ETag and how long it's fresh. No ETag when it can't be told by it: the server gives none (e.g. another one than YouTube's),
     * or an error (e.g. 404, a thumbnail removed). Null when it couldn't be asked (e.g. no network): asked again sooner.<br/>
     * Asked of the host the image comes from: not one that some regions block (see Ipv6AwareUrlLoader). Its notes stay under the url.
     */
    @Nullable
    private static Head head(String url) {
        String unblockedUrl = YouTubeHelper.avatarBlockFix(url);
        Request request = new Request.Builder().url(unblockedUrl).head().build();

        try (Response response = getClient().newCall(request).execute()) {
            int maxAgeSec = response.cacheControl().maxAgeSeconds();
            long freshMs = maxAgeSec > 0 ? TimeUnit.SECONDS.toMillis(maxAgeSec) : DEFAULT_FRESH_MS;

            return new Head(response.isSuccessful() ? response.header("ETag") : null, System.currentTimeMillis() + freshMs);
        } catch (IOException | IllegalArgumentException e) { // e.g. no network, a url OkHttp doesn't take
            Log.e(TAG, "HEAD of %s failed: %s", unblockedUrl, e);
            return null;
        }
    }

    /**
     * Into Glide's disk cache, with the new signature: the card's load of it reads it from there
     */
    private static boolean download(Context context, String url, long version) {
        FutureTarget<File> target = Glide.with(context).downloadOnly().load(url).signature(new ObjectKey(version)).submit();

        try {
            return target.get(TIMEOUT_MS * 3, TimeUnit.MILLISECONDS) != null;
        } catch (ExecutionException | TimeoutException e) {
            Log.e(TAG, "Download of %s failed: %s", url, e);
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            Glide.with(context).clear(target);
        }
    }

    /**
     * The one that changed longest ago dropped past the max: its old image most likely left the cache already, and one still there is
     * downloaded again when checked
     */
    private static void setVersion(Context context, String url, long version) {
        SharedPreferences versions = getVersions(context);
        SharedPreferences.Editor editor = versions.edit().putLong(url, version);
        Map<String, ?> all = versions.getAll();

        if (all.size() >= MAX_VERSIONS) {
            List<Map.Entry<String, ?>> oldest = new ArrayList<>(all.entrySet());
            Collections.sort(oldest, (a, b) -> Long.compare(toLong(a.getValue()), toLong(b.getValue())));

            for (int i = 0; i < oldest.size() - MAX_VERSIONS / 2; i++) {
                editor.remove(oldest.get(i).getKey());
            }
        }

        editor.apply();
    }

    private static long toLong(Object value) {
        return value instanceof Long ? (Long) value : 0;
    }

    private static SharedPreferences getVersions(Context context) {
        if (sVersions == null) {
            sVersions = context.getApplicationContext().getSharedPreferences(VERSIONS_NAME, Context.MODE_PRIVATE);
        }

        return sVersions;
    }

    private static OkHttpClient getClient() {
        if (sClient == null) {
            synchronized (ImageRefresh.class) {
                if (sClient == null) {
                    sClient = Ipv6AwareUrlLoader.newClient(TIMEOUT_MS);
                }
            }
        }

        return sClient;
    }

    @Nullable
    private static Entry readEntry(String url) {
        DiskCache diskCache = sDiskCache;
        File file = diskCache != null ? diskCache.get(new EntryKey(url)) : null;

        if (file == null) {
            return null;
        }

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), CHARSET))) {
            long version = Long.parseLong(reader.readLine());
            String etag = reader.readLine();
            long freshUntil = Long.parseLong(reader.readLine());

            return etag != null ? new Entry(version, etag, freshUntil) : null;
        } catch (IOException | NumberFormatException e) { // e.g. cut short: as none
            return null;
        }
    }

    /**
     * In place of the one it has: Glide's disk cache doesn't write over an entry
     */
    private static void writeEntry(String url, Entry entry) {
        DiskCache diskCache = sDiskCache;

        if (diskCache == null) {
            return;
        }

        EntryKey key = new EntryKey(url);
        diskCache.delete(key);
        diskCache.put(key, file -> {
            try (Writer writer = new OutputStreamWriter(new FileOutputStream(file), CHARSET)) {
                writer.write(entry.version + "\n" + entry.etag + "\n" + entry.freshUntil + "\n");
                return true;
            } catch (IOException e) {
                return false;
            }
        });
    }

    private static final class Result {
        final boolean isChanged;
        final long freshUntil;

        Result(boolean isChanged, long freshUntil) {
            this.isChanged = isChanged;
            this.freshUntil = freshUntil;
        }
    }

    private static final class Head {
        @Nullable
        final String etag;
        final long freshUntil;

        Head(@Nullable String etag, long freshUntil) {
            this.etag = etag;
            this.freshUntil = freshUntil;
        }
    }

    /**
     * What's known of the cached image of a url: its version (the signature it has), its ETag, and when it's to be checked again
     */
    private static final class Entry {
        final long version;
        final String etag;
        final long freshUntil;

        Entry(long version, String etag, long freshUntil) {
            this.version = version;
            this.etag = etag;
            this.freshUntil = freshUntil;
        }
    }

    /**
     * Its entry in Glide's disk cache, apart from the images' (theirs are of the url as it is)
     */
    private static final class EntryKey implements Key {
        private final String mUrl;

        EntryKey(String url) {
            mUrl = url;
        }

        @Override
        public void updateDiskCacheKey(@NonNull MessageDigest messageDigest) {
            messageDigest.update(("image_refresh:" + mUrl).getBytes(CHARSET));
        }

        @Override
        public boolean equals(Object obj) {
            return obj instanceof EntryKey && mUrl.equals(((EntryKey) obj).mUrl);
        }

        @Override
        public int hashCode() {
            return mUrl.hashCode();
        }
    }
}
