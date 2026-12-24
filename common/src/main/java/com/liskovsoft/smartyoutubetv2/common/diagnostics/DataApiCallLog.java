package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.annotation.SuppressLint;
import android.content.Context;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.youtubeapi.videocategory.DataApiCalls;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * The YouTube Data API requests made with the user's own key (see DataApiCalls), the ones that worked and the ones that didn't, kept over
 * app restarts and updates for Submit data: JSON Lines next to the player failures. The last {@link #MAX_OK} that worked and the last
 * {@link #MAX_FAILED} that didn't are kept apart, so a busy Home's lookups don't push the failures out. Written on a thread of its own,
 * in the order made.<br/>
 * Never the key nor the video ids: a request's URL is without its query. Before, nothing told whether a user had a key nor whether its
 * lookups worked: the 591 submissions analyzed by 2026-12-15 had no trace of them.
 */
public final class DataApiCallLog {
    private static final String TAG = "DataApiCallLog";
    static final String FILE = "data_api_calls.jsonl";
    static final int MAX_OK = 100;
    static final int MAX_FAILED = 100;
    /**
     * Past it, each kind is cut to its last ones: the file isn't rewritten for each request
     */
    static final int MAX_LINES = MAX_OK + MAX_FAILED + 40;
    /**
     * Of an error's text, at most: Google's messages are a sentence or three (its API not enabled is 326 characters scrubbed)
     */
    static final int MAX_ERROR_CHARS = 500;
    /**
     * Of the host at the end of an error's text, at most (see RetrofitHelper#withHost): a cut keeps it
     */
    private static final int MAX_HOST_CHARS = 100;
    /**
     * The number of the user's Google Cloud project, in Google's message of an API not enabled ("YouTube Data API v3 has not been used in
     * project 123456789012 before or it is disabled"): it's the user's own
     */
    private static final Pattern PROJECT_NUMBER = Pattern.compile("(?i)\\b(project )\\d+");
    @SuppressLint("StaticFieldLeak")
    private static DataApiCallLog sInstance;
    private final File mFile;
    private final ExecutorService mExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "DataApiCallLog");
        thread.setDaemon(true);
        return thread;
    });
    /**
     * In the file, -1 till it's read. Used on mExecutor only.
     */
    private int mLines = -1;

    @VisibleForTesting
    DataApiCallLog(File dir) {
        mFile = new File(dir, FILE);
    }

    public static synchronized DataApiCallLog instance(Context context) {
        if (sInstance == null) {
            Context appContext = context.getApplicationContext();
            sInstance = new DataApiCallLog(new File(appContext.getFilesDir(), PlayerFailureLog.DIR));
        }

        return sInstance;
    }

    /**
     * The one {@link #instance} returns: in the directory, null for the app's own again
     */
    @VisibleForTesting
    public static DataApiCallLog useForTesting(File dir) {
        sInstance = dir != null ? new DataApiCallLog(dir) : null;

        return sInstance;
    }

    /**
     * Each request made from now on is kept (see DataApiCalls): from the app's start, Home's category lookups come before any video
     */
    public static void init(Context context) {
        Context appContext = context.getApplicationContext();
        DataApiCalls.setListener(call -> instance(appContext).record(call));
    }

    /**
     * Made into text here, on the request's thread, then written in the background
     */
    public void record(DataApiCalls.Call call) {
        String line = toJson(call).toString();

        mExecutor.execute(() -> append(line));
    }

    @VisibleForTesting
    static JSONObject toJson(DataApiCalls.Call call) {
        JSONObject result = new JSONObject();

        try {
            result.put("ts", call.getTs());
            result.put("time", formatUtc(call.getTs()));
            result.put("purpose", call.getPurpose());
            result.put("url", call.getUrl());
            result.put("ids", call.getIds());
            result.put("ms", call.getMs());
            result.put("result", call.getResult());

            if (call.getCode() >= 0) {
                result.put("code", call.getCode());
            }

            if (call.getItems() >= 0) {
                result.put("items", call.getItems());
            }

            putOpt(result, "reason", call.getReason());
            putOpt(result, "error", scrubError(call.getError()));
            putOpt(result, "connectionError", call.getConnectionError());

            if (call.isLate()) {
                result.put("late", true);
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }

        return result;
    }

    /**
     * Oldest first. Blocks till the ones recorded before are written: not on the main thread.
     */
    public List<JSONObject> readAll() {
        try {
            return mExecutor.submit(this::read).get();
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    @Nullable
    private static String scrubError(@Nullable String error) {
        String result = Scrubber.scrub(error);

        if (result == null) {
            return null;
        }

        result = PROJECT_NUMBER.matcher(result).replaceAll("$1<number>");

        if (result.length() <= MAX_ERROR_CHARS) {
            return result;
        }

        // The server's host at its end stays: an error names it, e.g. "… (www.googleapis.com)"
        int hostStart = result.endsWith(")") ? result.lastIndexOf(" (") : -1;
        String host = hostStart > 0 && result.length() - hostStart <= MAX_HOST_CHARS ? result.substring(hostStart) : "";

        return result.substring(0, MAX_ERROR_CHARS - host.length()) + "…" + host;
    }

    private void append(String line) {
        boolean isTailCut = false;

        if (mLines < 0) {
            mLines = readLines().size();
            isTailCut = isTailCut();
        }

        File dir = mFile.getParentFile();

        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) {
            return;
        }

        try (OutputStream out = new FileOutputStream(mFile, true)) {
            // A line cut by a kill while writing is ended, not joined to this one
            out.write(((isTailCut ? "\n" : "") + line + "\n").getBytes(StandardCharsets.UTF_8));
            mLines++;
        } catch (IOException e) {
            android.util.Log.e(TAG, "Can't write " + mFile + ": " + e.getMessage());
            return;
        }

        if (mLines > MAX_LINES) {
            rewrite(trim(readLines()));
        }
    }

    /**
     * The last MAX_OK that worked and the last MAX_FAILED that didn't, in the order made. A line cut by a kill while writing is dropped.
     */
    @VisibleForTesting
    static List<String> trim(List<String> lines) {
        boolean[] keep = new boolean[lines.size()];
        int ok = 0;
        int failed = 0;

        for (int i = lines.size() - 1; i >= 0; i--) {
            String result;

            try {
                result = new JSONObject(lines.get(i)).optString("result");
            } catch (JSONException e) {
                continue;
            }

            if (DataApiCalls.RESULT_OK.equals(result) ? ok++ < MAX_OK : failed++ < MAX_FAILED) {
                keep[i] = true;
            }
        }

        List<String> result = new ArrayList<>();

        for (int i = 0; i < lines.size(); i++) {
            if (keep[i]) {
                result.add(lines.get(i));
            }
        }

        return result;
    }

    private boolean isTailCut() {
        if (!mFile.exists() || mFile.length() == 0) {
            return false;
        }

        try (RandomAccessFile file = new RandomAccessFile(mFile, "r")) {
            file.seek(file.length() - 1);
            return file.read() != '\n';
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * As trimmed: the file has more between its trims
     */
    private List<JSONObject> read() {
        List<JSONObject> result = new ArrayList<>();

        for (String line : trim(readLines())) {
            try {
                result.add(new JSONObject(line));
            } catch (JSONException e) {
                // A line cut by a kill while writing
            }
        }

        return result;
    }

    private List<String> readLines() {
        List<String> result = new ArrayList<>();

        if (!mFile.exists()) {
            return result;
        }

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(mFile), StandardCharsets.UTF_8))) {
            String line;

            while ((line = reader.readLine()) != null) {
                if (!line.trim().isEmpty()) {
                    result.add(line);
                }
            }
        } catch (IOException e) {
            android.util.Log.e(TAG, "Can't read " + mFile + ": " + e.getMessage());
        }

        return result;
    }

    /**
     * Whole or not at all: a kill while writing leaves the file as it was
     */
    private void rewrite(List<String> lines) {
        File temp = new File(mFile.getParentFile(), FILE + ".tmp");

        try (OutputStream out = new FileOutputStream(temp)) {
            for (String line : lines) {
                out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            android.util.Log.e(TAG, "Can't write " + temp + ": " + e.getMessage());
            return;
        }

        if (temp.renameTo(mFile)) {
            mLines = lines.size();
        } else {
            android.util.Log.e(TAG, "Can't replace " + mFile);
        }
    }

    /**
     * E.g. 2026-12-15T07:31:53.013Z
     */
    private static String formatUtc(long ms) {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));

        return format.format(new Date(ms));
    }

    private static void putOpt(JSONObject json, String name, @Nullable Object value) throws JSONException {
        if (value != null) {
            json.put(name, value);
        }
    }
}
