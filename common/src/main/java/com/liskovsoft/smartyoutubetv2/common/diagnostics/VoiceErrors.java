package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.PackageManager.NameNotFoundException;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.provider.Settings;
import android.speech.RecognitionService;
import android.speech.SpeechRecognizer;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.helpers.PermissionHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.R;

import org.json.JSONArray;

/**
 * The voice inputs (the searches, a keyword to filter) the system's speech recognizer failed, told to the user and recorded as a failure of their own kind. Before, the mic
 * only stopped, whatever the reason, and a submission said nothing of it: "voice search stopped working" (#268) couldn't be told apart
 * from a mic that heard nothing, a recognizer without a network or a device with no recognizer.<br/>
 * Its details: Android's code, whether the app may use the microphone, the recognizer the device uses and all it has, with their
 * versions: it's another app's (Google's on most TVs), and an update of it can break the voice search of every app.
 * <p>
 * A network error doesn't name its host, as the app's own do (see ErrorMessages): the recognizer makes the request, and doesn't tell it.
 */
public final class VoiceErrors {
    public static final String KIND_VOICE_ERROR = "voice_error";
    private static final String TAG = VoiceErrors.class.getSimpleName();
    /**
     * Settings.Secure.VOICE_RECOGNITION_SERVICE, hidden but readable
     */
    private static final String SETTING_RECOGNIZER = "voice_recognition_service";

    private VoiceErrors() {
    }

    /**
     * Tells the user, and records it. Never throws: it's called from the recognizer's callback.
     *
     * @param error one of the ERROR_ constants of SpeechRecognizer
     */
    public static void report(@Nullable Context context, int error) {
        if (context != null) {
            if (isNothingHeard(error)) {
                MessageHelpers.showMessage(context, getMessage(context, error));
            } else {
                MessageHelpers.showLongMessage(context, getMessage(context, error));
            }
        }

        record(context, error);
    }

    /**
     * Only records it, for a caller with a message of its own. Never throws, as report.
     */
    public static void record(@Nullable Context context, int error) {
        Log.e(TAG, "Voice input error %s: %s", error, getReason(error));

        if (context == null) {
            return;
        }

        try {
            create(context, error).record();
        } catch (RuntimeException e) {
            android.util.Log.e("PlayerFailure", "Can't record the voice error: " + e);
        }
    }

    /**
     * E.g. "Voice input failed (error 2): network error"
     */
    @VisibleForTesting
    static String getMessage(Context context, int error) {
        if (isNothingHeard(error)) {
            return context.getString(R.string.voice_search_no_match);
        }

        // Android's code for it is the one of any other failure to start the recognizer
        if (error == SpeechRecognizer.ERROR_CLIENT && !SpeechRecognizer.isRecognitionAvailable(context)) {
            return context.getString(R.string.keyword_filter_voice_unavailable);
        }

        return context.getString(R.string.keyword_filter_voice_error, error) + ": " + getReason(error);
    }

    @VisibleForTesting
    static PlayerFailure create(Context context, int error) {
        return PlayerFailure.createOfApp(context, KIND_VOICE_ERROR)
                .error(new RecognizerException(getReason(error)))
                .detail("code", error)
                .detail("micPermission", PermissionHelpers.hasMicPermissions(context))
                .detail("recognizer", getSelectedRecognizer(context))
                .detail("recognizers", getRecognizers(context));
    }

    /**
     * The user said nothing, or nothing the recognizer understood
     */
    public static boolean isNothingHeard(int error) {
        return error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT;
    }

    /**
     * The device has no speech recognizer, or the one it gives to the apps was never chosen or is gone (uninstalled, disabled). Android has
     * an error for it that the app's listener never gets: it's only set once a recognizer is connected.<br/>
     * On Android 11+ the app's manifest has to query android.speech.RecognitionService, or all are missing.
     */
    public static boolean isRecognizerMissing(@Nullable Context context) {
        if (context == null) {
            return false;
        }

        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            return true;
        }

        try {
            String recognizer = Settings.Secure.getString(context.getContentResolver(), SETTING_RECOGNIZER);
            ComponentName component = recognizer != null ? ComponentName.unflattenFromString(recognizer) : null;

            if (component == null) {
                return true;
            }

            context.getPackageManager().getServiceInfo(component, 0);
            return false;
        } catch (NameNotFoundException e) {
            return true;
        } catch (RuntimeException e) { // e.g. a SecurityException of a vendor's build: not known to be missing
            return false;
        }
    }

    @VisibleForTesting
    static String getReason(int error) {
        switch (error) {
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
                return "network timed out";
            case SpeechRecognizer.ERROR_NETWORK:
                return "network error";
            case SpeechRecognizer.ERROR_AUDIO:
                return "can't record audio";
            case SpeechRecognizer.ERROR_SERVER:
                return "speech server error";
            case SpeechRecognizer.ERROR_CLIENT:
                return "speech recognizer didn't start";
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                return "no speech heard";
            case SpeechRecognizer.ERROR_NO_MATCH:
                return "speech not understood";
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
                return "speech recognizer busy";
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                return "no microphone permission";
            case SpeechRecognizer.ERROR_TOO_MANY_REQUESTS:
                return "too many requests";
            case SpeechRecognizer.ERROR_SERVER_DISCONNECTED:
                return "speech recognizer disconnected";
            case SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED:
                return "language not supported";
            case SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE:
                return "language not downloaded";
            default:
                return "unknown error";
        }
    }

    /**
     * The one the system gives to the apps, e.g. "com.google.android.katniss/com.google.android.voicesearch.serviceapi.
     * GoogleRecognitionService". Null when none is chosen: the voice input fails then, even with some installed.
     */
    @Nullable
    private static String getSelectedRecognizer(Context context) {
        try {
            String recognizer = Settings.Secure.getString(context.getContentResolver(), SETTING_RECOGNIZER);
            return recognizer != null && !recognizer.isEmpty() ? recognizer : null;
        } catch (RuntimeException e) { // e.g. a SecurityException of a vendor's build
            return null;
        }
    }

    /**
     * All on the device, each with its app's version
     */
    private static JSONArray getRecognizers(Context context) {
        JSONArray result = new JSONArray();
        PackageManager manager = context.getPackageManager();

        for (ResolveInfo info : manager.queryIntentServices(new Intent(RecognitionService.SERVICE_INTERFACE), 0)) {
            ServiceInfo service = info.serviceInfo;

            if (service != null) {
                result.put(new ComponentName(service.packageName, service.name).flattenToString() + " " +
                        getVersionName(manager, service.packageName));
            }
        }

        return result;
    }

    private static String getVersionName(PackageManager manager, String packageName) {
        try {
            return manager.getPackageInfo(packageName, 0).versionName;
        } catch (NameNotFoundException e) {
            return "?";
        }
    }

    /**
     * The recognizer gives a code only. Its message is the code's reason, which keeps different errors apart in the log (see
     * PlayerFailure#getSignature). No stack: it's the callback's, the same for each.
     */
    private static final class RecognizerException extends Exception {
        RecognizerException(String message) {
            super(message, null, false, false);
        }
    }
}
