package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.content.Context;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.okhttp.OkHttpManager;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.prefs.DebuggingData;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.zip.GZIPOutputStream;

import io.reactivex.Observable;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Sends the {@link DiagnosticsReport} to the diagnostics server, gzipped, with the app's own network settings (DNS, IPv6, proxy)
 */
public final class DataSubmitter {
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");
    /**
     * The header a submission's window key goes in (see #submit): the server answers a key it has stored with the ID it gave
     */
    static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    /**
     * The packages whose data the server is for: this app's flavors, and the modules' own of a test. Someone else's build of this code
     * under another name sent theirs too (4BKJDFR7: com.youtube.ikromjon, with changes nobody here knows).
     */
    private static final String[] OWN_PACKAGES = {"org.cygnusx1.electriceel", "com.liskovsoft."};

    /**
     * Refused by the server: why, e.g. "HTTP 413"
     */
    public static final class SubmitException extends IOException {
        public final int code;

        SubmitException(int code, String message) {
            super(message);
            this.code = code;
        }
    }

    /**
     * The player failures, the video starts and the YouTube Data API requests recorded since the last submission: the ones sent before
     * stay in the logs, but aren't sent again
     */
    public static final class Unsent {
        /**
         * Oldest first
         */
        public final List<JSONObject> failures;
        public final List<JSONObject> videoStarts;
        public final List<JSONObject> dataApiCalls;
        /**
         * Of the newest of each, the last submission's when none is newer: where the next submission starts from
         */
        final long newestFailureTs;
        final long newestStartTs;
        final long newestDataApiCallTs;

        private Unsent(List<JSONObject> failures, List<JSONObject> videoStarts, List<JSONObject> dataApiCalls, long newestFailureTs,
                       long newestStartTs, long newestDataApiCallTs) {
            this.failures = failures;
            this.videoStarts = videoStarts;
            this.dataApiCalls = dataApiCalls;
            this.newestFailureTs = newestFailureTs;
            this.newestStartTs = newestStartTs;
            this.newestDataApiCallTs = newestDataApiCallTs;
        }

        /**
         * Blocks till the logs are read: not on the main thread
         */
        public static Unsent read(Context context) {
            DebuggingData debuggingData = DebuggingData.instance(context);

            return read(PlayerFailureLog.instance(context).readAll(), debuggingData.getLastSubmittedFailureTs(),
                    VideoStartLog.instance(context).readAll(), debuggingData.getLastSubmittedStartTs(),
                    DataApiCallLog.instance(context).readAll(), debuggingData.getLastSubmittedDataApiCallTs(), System.currentTimeMillis());
        }

        /**
         * With no Data API requests
         */
        @VisibleForTesting
        static Unsent read(List<JSONObject> allFailures, long lastFailureTs, List<JSONObject> allStarts, long lastStartTs, long nowMs) {
            return read(allFailures, lastFailureTs, allStarts, lastStartTs, Collections.emptyList(), 0, nowMs);
        }

        @VisibleForTesting
        static Unsent read(List<JSONObject> allFailures, long lastFailureTs, List<JSONObject> allStarts, long lastStartTs,
                           List<JSONObject> allCalls, long lastCallTs, long nowMs) {
            List<JSONObject> failures = new ArrayList<>();
            List<JSONObject> starts = new ArrayList<>();
            List<JSONObject> calls = new ArrayList<>();

            return new Unsent(failures, starts, calls, after(allFailures, lastFailureTs, nowMs, failures),
                    after(allStarts, lastStartTs, nowMs, starts), after(allCalls, lastCallTs, nowMs, calls));
        }

        /**
         * The ones newer than the last submission's newest. A clock set back since then (it was ahead) would hold back every
         * one after it till it caught up: they're all sent again instead.
         *
         * @return the time of the newest
         */
        private static long after(List<JSONObject> all, long lastTs, long nowMs, List<JSONObject> result) {
            long cutoff = lastTs > nowMs ? 0 : lastTs;
            long newest = cutoff;

            for (JSONObject item : all) {
                long ts = item.optLong("ts");

                if (ts > cutoff) {
                    result.add(item);
                    newest = Math.max(newest, ts);
                }
            }

            return newest;
        }
    }

    private static final String TAG = DataSubmitter.class.getSimpleName();

    private DataSubmitter() {
    }

    /**
     * Built and sent in the background. Emits the submission's ID, or completes with none when nothing was recorded since the last
     * submission (see #submitIfAnyRecorded).
     */
    public static Observable<String> submitObserve(Context context) {
        Context appContext = context.getApplicationContext();

        // Not fromCallable: a null from it is an error ("fromNullable result is null"), and nothing to send isn't one
        return RxHelper.create(emitter -> {
            String id = submitIfAnyRecorded(appContext);

            if (id != null) {
                emitter.onNext(id);
            }

            emitter.onComplete();
        });
    }

    /**
     * What would be sent now, readable (see the Debugging panel's Preview data)
     */
    public static Observable<String> previewObserve(Context context) {
        Context appContext = context.getApplicationContext();

        return RxHelper.fromCallable(() -> {
            Unsent unsent = Unsent.read(appContext);
            JSONObject report = DiagnosticsReport.build(appContext, unsent.failures, unsent.videoStarts, unsent.dataApiCalls);
            return report.toString(1);
        });
    }

    /**
     * When the app starts, with Settings → Debugging → Submit data on startup on (see AutoSubmitWorker). Turned off: nothing's
     * scheduled anymore. Nor in a build that isn't sent (see OWN_PACKAGES).
     */
    public static void autoSubmit(Context context) {
        if (!isOwnPackage(context.getPackageName())) {
            return;
        }

        try {
            AutoSubmitWorker.schedule(context.getApplicationContext());
        } catch (RuntimeException e) {
            Log.e(TAG, "Can't schedule the submission: " + e.getMessage());
        }
    }

    /**
     * One at a time: the startup and the daily submissions (see AutoSubmitWorker) can run together, and the second is to see
     * what the first sent
     *
     * @param onlyIfNew nothing is sent, and null returned, when no failure was recorded since the last submission
     */
    @Nullable
    static synchronized String submit(Context context, boolean onlyIfNew) throws IOException {
        Unsent unsent = Unsent.read(context);

        // Not the unsent ones: with the clock set back since the last submission they're all of them, every time
        if (onlyIfNew && unsent.newestFailureTs <= DebuggingData.instance(context).getLastSubmittedFailureTs()) {
            return null;
        }

        return send(context, unsent);
    }

    /**
     * Nothing is sent, and null returned, when neither a failure nor a video start was recorded since the last submission: sent again,
     * the same device data made a submission with nothing else in it (96SN9J99, 1 s after J9T6DZWN). The first one is always sent:
     * the device and its settings are what it has to tell. With the clock set back since the last submission, they're all unsent.
     * Data API requests alone don't make one: a key's Home lookups would send one on every start. They go with the next.
     */
    @Nullable
    static synchronized String submitIfAnyRecorded(Context context) throws IOException {
        Unsent unsent = Unsent.read(context);

        if (unsent.failures.isEmpty() && unsent.videoStarts.isEmpty() && DebuggingData.instance(context).getLastSubmissionId() != null) {
            return null;
        }

        return send(context, unsent);
    }

    @VisibleForTesting
    static boolean isOwnPackage(@Nullable String packageName) {
        for (String own : OWN_PACKAGES) {
            if (packageName != null && packageName.startsWith(own)) {
                return true;
            }
        }

        return false;
    }

    private static String send(Context context, Unsent unsent) throws IOException {
        if (!isOwnPackage(context.getPackageName())) {
            throw new IOException("Not sent: " + context.getPackageName() + " isn't one of Electric Eel's own builds");
        }

        DebuggingData debuggingData = DebuggingData.instance(context);
        // The same window sent again gets the ID it was given, its answer lost (see DebuggingData#getSubmissionKey)
        String key = debuggingData.getSubmissionKey(unsent.newestFailureTs + "," + unsent.newestStartTs + "," + unsent.newestDataApiCallTs
                + "," + debuggingData.getLastSubmissionId());
        String id = submit(context.getString(R.string.submit_data_url),
                DiagnosticsReport.build(context, unsent.failures, unsent.videoStarts, unsent.dataApiCalls), key);
        debuggingData.setLastSubmission(id, unsent.newestFailureTs, unsent.newestStartTs, System.currentTimeMillis());
        debuggingData.setLastSubmittedDataApiCallTs(unsent.newestDataApiCallTs);

        return id;
    }

    static String submit(String url, JSONObject report) throws IOException {
        return submit(url, report, null);
    }

    /**
     * @param key the window's (see DebuggingData#getSubmissionKey), sent as its Idempotency-Key: the server answers a key it has with
     *            the ID it gave it. Null for none.
     */
    static String submit(String url, JSONObject report, @Nullable String key) throws IOException {
        Request.Builder builder = new Request.Builder()
                .url(url)
                .header("Content-Encoding", "gzip")
                .post(RequestBody.create(gzip(report.toString()), JSON));

        if (key != null) {
            builder.header(IDEMPOTENCY_KEY, key);
        }

        Request request = builder.build();

        int code;
        String text;

        try (Response response = OkHttpManager.instance().getClient().newCall(request).execute()) {
            ResponseBody body = response.body();
            text = body != null ? body.string() : "";
            code = response.code();
        } catch (IOException e) {
            // With the request's URL: what the user is told names the server, e.g. "timed out (electriceel-data.cygnusx-1.org)"
            throw ErrorMessages.withRequest(e, request.url());
        }

        // The server's host follows each (see ErrorMessages#describe)
        String host = request.url().host();

        if (code < 200 || code >= 300) {
            throw new SubmitException(code, RetrofitHelper.withHost("HTTP " + code + errorOf(text), host));
        }

        String id;

        try {
            id = new JSONObject(text).optString("id", "");
        } catch (JSONException e) {
            throw new IOException(RetrofitHelper.withHost("Invalid response", host), e);
        }

        if (id.isEmpty()) {
            throw new IOException(RetrofitHelper.withHost("No ID in the response", host));
        }

        return id;
    }

    private static String errorOf(String responseText) {
        try {
            String error = new JSONObject(responseText).optString("error", "");
            return error.isEmpty() ? "" : ": " + error;
        } catch (JSONException e) {
            return "";
        }
    }

    static byte[] gzip(String text) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        try (GZIPOutputStream gzip = new GZIPOutputStream(bytes)) {
            gzip.write(text.getBytes(StandardCharsets.UTF_8));
        }

        return bytes.toByteArray();
    }
}
