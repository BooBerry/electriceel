package com.liskovsoft.leanbackassistant.channels;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.Settings;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.annotation.WorkerThread;

import com.liskovsoft.leanbackassistant.media.ClipProgress;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.okhttp.OkHttpManager;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * The pictures of the home screen cards that were watched, for Google's Android TV launcher. It draws the progress bar of its own Play
 * Next row only, never one on an app's channels, whatever they tell (its 7.7.15, electriceel #260): there the bar is a part of the
 * picture. So the launcher gets the picture from this app (see CardPictureProvider), at an address with the progress in it: another
 * progress is another picture to it. The thumbnails they are made of are kept here while a card has one.
 * <p>
 * A card with its bar in the picture tells no place: the launchers would draw a second one from it, Google's in Play Next (see
 * ChannelsProvider#createValues).
 */
final class CardPictures {
    private static final String TAG = CardPictures.class.getSimpleName();
    static final String GOOGLE_LAUNCHER = "com.google.android.tvlauncher";
    @VisibleForTesting
    static final String AUTHORITY_SUFFIX = ".card_pictures";
    /**
     * The thumbnail's own address, in the one of the picture: for the card without a bar, or another one
     */
    private static final String URL_KEY = "url";
    /**
     * Not in the cache folder: the app's exit empties it (see ViewManager#clearCaches), and that's when the launcher asks for them
     */
    private static final String DIR = "card_pictures";
    private static final String PREFS = "card_pictures";
    private static final String SECRET_KEY = "secret";
    private static final Pattern NAME = Pattern.compile("[0-9a-f-]{36}");
    /**
     * Of a row's downloads (see ThumbnailCheck)
     */
    private static final long WAIT_MS = 10_000;
    /**
     * No downloads for a while after ones that didn't end by WAIT_MS: a run doesn't wait for each of its rows (see UpdateRunLimit)
     */
    @VisibleForTesting
    static final long PAUSE_MS = 10 * 60 * 1_000L;
    /**
     * A younger file may be one being written, or one whose card isn't published yet
     */
    @VisibleForTesting
    static final long MIN_UNUSED_AGE_MS = 60 * 1_000L;
    /**
     * With the app's client: its proxy, its lookups, its connections
     */
    static final CardPictures INSTANCE = new CardPictures(() -> OkHttpManager.instance().getClient(), SystemClock::elapsedRealtime, WAIT_MS);
    private final Supplier<OkHttpClient> mClient;
    private final Clock mClock;
    private final long mWaitMs;
    private volatile long mPausedTillMs;

    @VisibleForTesting
    interface Clock {
        long now();
    }

    @VisibleForTesting
    CardPictures(Supplier<OkHttpClient> client, Clock clock, long waitMs) {
        mClient = client;
        mClock = clock;
        mWaitMs = waitMs;
    }

    /**
     * Gets the thumbnails of the cards with a bar that aren't here yet, all at once. The ones that don't come by mWaitMs are cancelled:
     * their cards have no bar till the next time.
     *
     * @param urls the cards' thumbnails, null for a card without one
     * @param progresses the cards', null for one without
     * @return whether one came
     */
    @WorkerThread
    boolean download(Context context, List<String> urls, List<ClipProgress> progresses) {
        Map<File, HttpUrl> missing = new HashMap<>();

        for (int i = 0; i < urls.size(); i++) {
            String url = urls.get(i);
            HttpUrl httpUrl = url != null && getProgress(progresses.get(i)) > 0 ? HttpUrl.parse(url) : null;
            File file = httpUrl != null ? getFile(context, url) : null;

            if (file != null && !file.isFile()) {
                missing.put(file, httpUrl);
            }
        }

        if (missing.isEmpty() || mClock.now() < mPausedTillMs || !isGoogleLauncher(context)) {
            return false;
        }

        download(context, missing);

        for (File file : missing.keySet()) {
            if (file.isFile()) {
                return true;
            }
        }

        return false;
    }

    /**
     * @param url the card's thumbnail, null for none
     * @param progress null for none
     * @return the card's picture: with a bar for a watched video when Google's launcher is the home screen. Else the thumbnail as it is,
     * also when it isn't here (see #download).
     */
    @Nullable
    static Uri get(Context context, @Nullable String url, @Nullable ClipProgress progress) {
        if (url == null) {
            return null;
        }

        int shown = getProgress(progress);

        return shown > 0 && getFile(context, url).isFile() && isGoogleLauncher(context) ? toUri(context, url, shown) : Uri.parse(url);
    }

    /**
     * @param picture a card's (see #get)
     * @return its thumbnail's address, without a bar
     */
    @Nullable
    static String getUrl(Context context, @Nullable String picture) {
        Uri uri = picture != null ? Uri.parse(picture) : null;

        return hasBar(context, uri) ? uri.getQueryParameter(URL_KEY) : picture;
    }

    /**
     * @param picture a card's (see #get)
     */
    static boolean hasBar(Context context, @Nullable Uri picture) {
        return picture != null && ContentResolver.SCHEME_CONTENT.equals(picture.getScheme())
                && (context.getPackageName() + AUTHORITY_SUFFIX).equals(picture.getAuthority());
    }

    /**
     * @param picture as #get gave it
     * @return its thumbnail, null for an address that isn't one of them
     */
    @Nullable
    static File getThumbnail(Context context, Uri picture) {
        String name = getName(context, picture);
        File file = name != null ? new File(getDir(context), name) : null;

        return file != null && file.isFile() ? file : null;
    }

    /**
     * @param picture as #get gave it
     * @return of ProgressPicture#MAX_PROGRESS
     */
    static int getProgress(Uri picture) {
        try {
            return Integer.parseInt(picture.getLastPathSegment());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * @return for a picture being made. Deleted as unused, if it's left.
     */
    static File createTempFile(Context context) throws IOException {
        File dir = getDir(context);

        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) {
            throw new IOException("Can't create " + dir);
        }

        return File.createTempFile("tmp", null, dir);
    }

    static boolean isEmpty(Context context) {
        String[] files = getDir(context).list();

        return files == null || files.length == 0;
    }

    /**
     * @param pictures of every card there is
     */
    @WorkerThread
    static void deleteUnused(Context context, Collection<String> pictures) {
        File[] files = getDir(context).listFiles();

        if (files == null) {
            return;
        }

        Set<String> used = new HashSet<>();

        for (String picture : pictures) {
            used.add(getName(context, Uri.parse(picture)));
        }

        long now = System.currentTimeMillis();

        for (File file : files) {
            // The clock may have been set back since
            if (!used.contains(file.getName()) && Math.abs(now - file.lastModified()) >= MIN_UNUSED_AGE_MS && !file.delete()) {
                Log.e(TAG, "Can't delete " + file.getName());
            }
        }
    }

    /**
     * Whether Google's is the home screen: Android's, and no other launcher opens at the Home button instead of it, with an accessibility
     * service. That one draws a bar of its own from the card's place.
     */
    private static boolean isGoogleLauncher(Context context) {
        PackageManager packageManager = context.getPackageManager();
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        ResolveInfo launcher = packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);

        if (launcher == null || launcher.activityInfo == null || !GOOGLE_LAUNCHER.equals(launcher.activityInfo.packageName)) {
            return false;
        }

        // As "package/service:package/service"
        String services = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);

        if (services == null || services.isEmpty()) {
            return true;
        }

        for (ResolveInfo other : packageManager.queryIntentActivities(home, 0)) {
            if ((":" + services).contains(":" + other.activityInfo.packageName + "/")) {
                return false;
            }
        }

        return true;
    }

    private static int getProgress(@Nullable ClipProgress progress) {
        long positionMs = progress != null ? progress.getPositionMs() : 0;

        // One just started has its bar too, as the launcher's own
        return positionMs > 0 ? (int) Math.max(1, positionMs * ProgressPicture.MAX_PROGRESS / progress.durationMs) : 0;
    }

    private static Uri toUri(Context context, String url, int progress) {
        return new Uri.Builder()
                .scheme(ContentResolver.SCHEME_CONTENT)
                .authority(context.getPackageName() + AUTHORITY_SUFFIX)
                .appendPath(createName(context, url))
                .appendPath(Integer.toString(progress))
                .appendQueryParameter(URL_KEY, url)
                .build();
    }

    @Nullable
    private static String getName(Context context, Uri picture) {
        List<String> path = hasBar(context, picture) ? picture.getPathSegments() : Collections.emptyList();

        return path.size() == 2 && NAME.matcher(path.get(0)).matches() ? path.get(0) : null;
    }

    /**
     * Not to be guessed from the video: any app can ask the provider, and would learn from the answer whether the video was watched.
     * The launchers know it from the card.
     */
    private static synchronized String createName(Context context, String url) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String secret = prefs.getString(SECRET_KEY, null);

        if (secret == null) {
            secret = UUID.randomUUID().toString();
            prefs.edit().putString(SECRET_KEY, secret).apply();
        }

        return UUID.nameUUIDFromBytes((secret + url).getBytes(StandardCharsets.UTF_8)).toString();
    }

    @VisibleForTesting
    static File getFile(Context context, String url) {
        return new File(getDir(context), createName(context, url));
    }

    private static File getDir(Context context) {
        return new File(context.getNoBackupFilesDir(), DIR);
    }

    private void download(Context context, Map<File, HttpUrl> urls) {
        CountDownLatch ended = new CountDownLatch(urls.size());
        List<Call> calls = new ArrayList<>(urls.size());
        OkHttpClient client = mClient.get();

        for (Map.Entry<File, HttpUrl> entry : urls.entrySet()) {
            Call call = client.newCall(new Request.Builder().url(entry.getValue()).build());
            calls.add(call);

            call.enqueue(new Callback() {
                @Override
                public void onFailure(@NonNull Call call, @NonNull IOException e) {
                    Log.e(TAG, "Thumbnail not downloaded: " + e);
                    ended.countDown();
                }

                @Override
                public void onResponse(@NonNull Call call, @NonNull Response response) {
                    try (Response closed = response) {
                        if (closed.code() == 200) {
                            write(context, closed.body().byteStream(), entry.getKey());
                        } else {
                            Log.e(TAG, "Thumbnail not downloaded: HTTP " + closed.code());
                        }
                    } catch (IOException e) {
                        Log.e(TAG, "Thumbnail not downloaded: " + e);
                    } finally {
                        ended.countDown();
                    }
                }
            });
        }

        try {
            if (!ended.await(mWaitMs, TimeUnit.MILLISECONDS)) {
                mPausedTillMs = mClock.now() + PAUSE_MS;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }

        for (Call call : calls) {
            call.cancel(); // the ones not answered
        }
    }

    /**
     * The file is there once it's whole
     */
    private static void write(Context context, InputStream from, File to) throws IOException {
        File temp = createTempFile(context);

        try {
            try (OutputStream out = new FileOutputStream(temp)) {
                byte[] buffer = new byte[8_192];
                int read;

                while ((read = from.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                }
            }

            if (!temp.renameTo(to)) {
                throw new IOException("Can't rename " + temp.getName());
            }
        } finally {
            temp.delete(); // no longer there once it's renamed
        }
    }
}
