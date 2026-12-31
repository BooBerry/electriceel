package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.appupdatechecker2.AppUpdateCheckerListener;
import com.liskovsoft.appupdatechecker2.InstallSpace;
import com.liskovsoft.appupdatechecker2.NotEnoughSpaceException;
import com.liskovsoft.appupdatechecker2.UpdateCheckException;
import com.liskovsoft.googlecommon.common.helpers.ConnectionErrors;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The app's update checks that failed (see AppUpdatePresenter), recorded as a failure of their own kind: the update manifest (the JSON of
 * the versions) or the apk it names not downloaded, or not what was asked for. Before, only logcat had them: a check from Settings that
 * failed three times said "Update error: try again later" and nothing else, and one at startup said nothing at all.<br/>
 * Its details have each URL tried and what came back from it: the server's answer (HTTP code, content type, bytes, and the start of a
 * body that wasn't what was asked for, e.g. a captive portal's page), or the exception, with whether it was the connection's (see
 * ConnectionErrors). The device's state at the time has its network and how long it had been up: a check at startup on a TV box that
 * just booted can run before its network is up.<br/>
 * An update refused for want of storage, its download or its install (see InstallSpace), has the storage's numbers (space).
 */
public final class UpdateErrors {
    public static final String KIND_UPDATE_ERROR = "update_error";
    /**
     * The check when the app starts (see BootDialogPresenter): the user isn't told it failed
     */
    public static final String TRIGGER_STARTUP = "startup";
    /**
     * The user's Check for updates: tried again twice, then the user is told it failed
     */
    public static final String TRIGGER_MANUAL = "manual";
    /**
     * The check the app makes again an hour after its last one while one of its screens is shown, or as a screen comes back with the
     * hour over, e.g. the TV woken up (see AppUpdatePresenter#CHECK_PERIOD_MS): as the one at startup, the user isn't told it failed
     */
    public static final String TRIGGER_PERIODIC = "periodic";
    /**
     * The user's Install update, refused before the installer was asked: no room for its copies of the apk (see InstallSpace). Or the
     * app's own install of it failed (see AppUpdateChecker#installUpdate). The user is told.
     */
    public static final String TRIGGER_INSTALL = "install";
    /**
     * Of an exception's causes, as a failure's (see PlayerFailure#error)
     */
    private static final int MAX_CAUSES = 8;

    private UpdateErrors() {
    }

    /**
     * Whether the check's error is one: not the app up to date, or a check skipped (checked a short while ago, or the checks are off)
     */
    public static boolean isFailure(@Nullable Exception error) {
        String message = error != null ? error.getMessage() : null;

        return error != null && !AppUpdateCheckerListener.LATEST_VERSION.equals(message) &&
                !AppUpdateCheckerListener.UPDATE_CHECK_DISABLED.equals(message);
    }

    /**
     * When it's a failure (see #isFailure). Never throws: it's recorded while the check's error is handled.
     *
     * @param trigger TRIGGER_STARTUP, TRIGGER_PERIODIC, TRIGGER_MANUAL or TRIGGER_INSTALL
     * @param attempt of a manual check, 1 for its first, 2 and 3 for its retries; of a check at startup and a periodic one, 1 and 2 for
     *                its retry; 1 for an install
     * @param retryInMs when it's tried again, -1 when it isn't: a manual check's last attempt is told to the user
     */
    public static void record(Context context, @Nullable Exception error, String trigger, int attempt, long retryInMs) {
        if (!isFailure(error)) {
            return;
        }

        try {
            create(context, error, trigger, attempt, retryInMs, isNetworkValidated(context)).record();
        } catch (RuntimeException e) {
            android.util.Log.e("PlayerFailure", "Can't record the update error: " + e);
        }
    }

    /**
     * @param networkValidated Android's check that the network reaches the internet passed (see NetworkCapabilities
     *                         #NET_CAPABILITY_VALIDATED), null when it can't be told
     */
    @VisibleForTesting
    static PlayerFailure create(Context context, Exception error, String trigger, int attempt, long retryInMs,
                                @Nullable Boolean networkValidated) {
        // The updater's requests are made with the app's OkHttp client (see OkHttpManager), not the player's engine
        PlayerFailure failure = PlayerFailure.createOfApp(context, KIND_UPDATE_ERROR).error(error);

        if (error instanceof UpdateCheckException) {
            UpdateCheckException checkError = (UpdateCheckException) error;
            failure.detail("stage", checkError.getStage());

            if (checkError.getVersionName() != null) {
                failure.detail("version", checkError.getVersionName());
            }
        }

        failure.detail("trigger", trigger)
                .detail("attempt", attempt);

        if (retryInMs >= 0) {
            failure.detail("retryInMs", retryInMs);
        }

        if (networkValidated != null) {
            failure.detail("networkValidated", networkValidated);
        }

        NameLookups.addDetails(failure, error);

        if (error instanceof UpdateCheckException) {
            failure.detail("tries", buildTries(((UpdateCheckException) error)));
        }

        NotEnoughSpaceException noSpace = NotEnoughSpaceException.find(error);

        if (noSpace != null) {
            failure.detail("space", buildSpace(noSpace.getSpace()));
        }

        return failure;
    }

    /**
     * Of /data, as the update was refused (see InstallSpace), in bytes: the apk, the copies of it to be written, its native libraries
     * the install counts (0 before its download), what was free, the system's sum of what could be written (Android 8+), the free
     * space needed and the storage's size
     */
    private static JSONObject buildSpace(InstallSpace space) {
        JSONObject result = new JSONObject();

        try {
            result.put("apkBytes", space.getApkBytes());
            result.put("copies", space.getCopies());
            result.put("libBytes", space.getLibBytes());
            result.put("freeBytes", space.getFreeBytes());

            if (space.getAllocatableBytes() >= 0) {
                result.put("allocatableBytes", space.getAllocatableBytes());
            }

            result.put("neededBytes", space.getNeededBytes());
            result.put("totalBytes", space.getTotalBytes());
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }

        return result;
    }

    private static JSONArray buildTries(UpdateCheckException error) {
        JSONArray result = new JSONArray();

        try {
            for (UpdateCheckException.Try aTry : error.getTries()) {
                JSONObject item = new JSONObject();
                item.put("url", Scrubber.scrub(aTry.url));

                // The server a redirect led to, which answered or failed: the error's text names the URL's
                if (aTry.host != null && !aTry.host.equalsIgnoreCase(ErrorMessages.hostOf(aTry.url))) {
                    item.put("host", Scrubber.scrub(aTry.host));
                }

                item.put("ms", aTry.durationMs);

                if (aTry.httpCode >= 0) {
                    item.put("httpCode", aTry.httpCode);
                }

                putOpt(item, "contentType", aTry.contentType);

                if (aTry.bytes >= 0) {
                    item.put("bytes", aTry.bytes);
                }

                putOpt(item, "bodyStart", Scrubber.scrub(aTry.bodyStart));

                if (aTry.error != null) {
                    item.put("error", describe(aTry.error));
                    // It couldn't connect, e.g. "name not resolved", "TLS failed": the network's, not the server's
                    putOpt(item, "connectionError", ConnectionErrors.describe(aTry.error));
                }

                result.put(item);
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }

        return result;
    }

    /**
     * The exception and its causes, outermost first, e.g. ["IllegalStateException: Interrupted OkHttp request to https://…",
     * "UnknownHostException: Unable to resolve host …"]
     */
    private static JSONArray describe(Throwable error) {
        JSONArray result = new JSONArray();
        Throwable previous = null;

        for (Throwable cause = error; cause != null && cause != previous && result.length() <= MAX_CAUSES; cause = cause.getCause()) {
            String message = Scrubber.scrub(cause.getMessage());
            result.put(cause.getClass().getSimpleName() + (message != null ? ": " + message : ""));
            previous = cause;
        }

        return result;
    }

    /**
     * Android's check that the network reaches the internet passed, null when it can't be told
     */
    @Nullable
    static Boolean isNetworkValidated(Context context) {
        try {
            ConnectivityManager manager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);

            if (manager == null) {
                return null;
            }

            Network network = manager.getActiveNetwork();
            NetworkCapabilities capabilities = network != null ? manager.getNetworkCapabilities(network) : null;

            return capabilities != null && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        } catch (RuntimeException e) { // e.g. a SecurityException of a vendor's build
            return null;
        }
    }

    private static void putOpt(JSONObject json, String name, @Nullable Object value) throws JSONException {
        if (value != null) {
            json.put(name, value);
        }
    }
}
