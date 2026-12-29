package com.liskovsoft.smartyoutubetv2.tv.ui.modern.search;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import androidx.annotation.Nullable;

import com.liskovsoft.sharedutils.helpers.PermissionHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.VoiceErrors;
import com.liskovsoft.smartyoutubetv2.common.prefs.SearchData;
import com.liskovsoft.smartyoutubetv2.common.utils.MicPermission;

import net.gotev.speech.GoogleVoiceTypingDisabledException;
import net.gotev.speech.Speech;
import net.gotev.speech.SpeechDelegate;
import net.gotev.speech.SpeechRecognitionNotAvailable;

import java.util.List;

/**
 * Voice search with the recognizer chosen in the search settings, like the classic search: system (in-app, no extra screen) or
 * Gotev library.<br/>
 * Never the system voice screen (the "External 1" engine): the search is a single instance activity, so Android cancels the
 * result of an activity it starts for one at once, and Google's screen on Android TV refuses the mic of an app behind it. Where
 * neither can listen, the keyboard takes over, with its own voice input where it has one (Gboard's mic, a Fire TV's dictation).
 * Also the mic of the search inside a channel (see ModernChannelFragment).
 */
public final class ModernVoiceSearch {
    private static final String TAG = ModernVoiceSearch.class.getSimpleName();
    private final Context mContext;
    private final Callback mCallback;
    private SpeechRecognizer mRecognizer;
    private boolean mIsGotevActive;

    public interface Callback {
        void onListening(boolean listening);
        void onPartialResult(String text);
        void onResult(String text);
        /**
         * Nothing can listen in the app: the keyboard takes over.
         */
        void onUnavailable();
    }

    public ModernVoiceSearch(Context context, Callback callback) {
        mContext = context;
        mCallback = callback;
    }

    private static Intent createIntent() {
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        return intent;
    }

    public void start() {
        boolean isRestart = mRecognizer != null;
        stop();

        switch (SearchData.instance(mContext).getSpeechRecognizerType()) {
            case SearchData.SPEECH_RECOGNIZER_SYSTEM:
                startSystem(isRestart);
                break;
            case SearchData.SPEECH_RECOGNIZER_GOTEV:
                startGotev();
                break;
            default:
                // The system voice screen can't hand a result back here (see the class)
                mCallback.onUnavailable();
        }
    }

    public void stop() {
        if (mRecognizer != null) {
            SpeechRecognizer recognizer = mRecognizer;
            mRecognizer = null;
            try {
                recognizer.destroy();
            } catch (IllegalArgumentException e) { // Service not registered, as in the classic search (see SearchSupportFragment)
                Log.e(TAG, "Recognizer destroy error: %s", e.getMessage());
            }
        }

        if (mIsGotevActive) {
            mIsGotevActive = false;
            try {
                Speech.getInstance().stopListening();
            } catch (IllegalArgumentException | NoSuchMethodError e) { // Speech service not registered/Android 4
                Log.e(TAG, "Gotev stop error: %s", e.getMessage());
            }
        }

        mCallback.onListening(false);
    }

    /**
     * @param isRestart pressed again as it listens: Android 12+ now and then disconnects the new recognizer along with the one destroyed
     *                  for it, and it's started once more then
     */
    private void startSystem(boolean isRestart) {
        // Same requirement as the classic search bar
        if (!SpeechRecognizer.isRecognitionAvailable(mContext)) {
            mCallback.onUnavailable();
            return;
        }

        // The device has some, but not the one it gives to the apps
        if (VoiceErrors.isRecognizerMissing(mContext)) {
            onSystemError(SpeechRecognizer.ERROR_CLIENT, true);
            return;
        }

        if (!PermissionHelpers.hasMicPermissions(mContext)) {
            // Asked each time it's missing ("Ask every time" gives it for one visit), listening once it's given
            MicPermission.run(mContext, () -> startSystem(false));
            return;
        }

        SpeechRecognizer recognizer = SpeechRecognizer.createSpeechRecognizer(mContext);
        mRecognizer = recognizer;
        recognizer.setRecognitionListener(new RecognitionListener() {
            @Override
            public void onReadyForSpeech(Bundle params) {
                mCallback.onListening(true);
            }

            @Override
            public void onBeginningOfSpeech() {
            }

            @Override
            public void onRmsChanged(float rmsdB) {
            }

            @Override
            public void onBufferReceived(byte[] buffer) {
            }

            @Override
            public void onEndOfSpeech() {
            }

            @Override
            public void onError(int error) {
                // Stopped already (Back, another screen): Android 12+ still delivers an error that was on its way
                if (mRecognizer != recognizer) {
                    return;
                }

                if (isRestart && error == SpeechRecognizer.ERROR_SERVER_DISCONNECTED) {
                    stop();
                    startSystem(false);
                    return;
                }

                onSystemError(error, error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS);
            }

            @Override
            public void onResults(Bundle results) {
                String text = first(results);
                stop();

                if (text != null) {
                    mCallback.onResult(text);
                }
            }

            @Override
            public void onPartialResults(Bundle partialResults) {
                String text = first(partialResults);

                if (text != null) {
                    mCallback.onPartialResult(text);
                }
            }

            @Override
            public void onEvent(int eventType, Bundle params) {
            }
        });

        Intent intent = createIntent();
        intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);

        try {
            recognizer.startListening(intent);
        } catch (SecurityException e) {
            // Not allowed to bind to service Intent { act=android.speech.RecognitionService … }, e.g. a vendor's own. The code is the
            // one Android itself gives for a recognizer it can't bind to.
            Log.e(TAG, "Recognizer refused: %s", e.getMessage());
            onSystemError(SpeechRecognizer.ERROR_CLIENT, true);
        }
    }

    /**
     * The user is told why: the mic only stopped before, as if nothing was said (#268)
     *
     * @param isUnavailable nothing can listen in the app: the keyboard takes over
     */
    private void onSystemError(int error, boolean isUnavailable) {
        stop();
        VoiceErrors.report(mContext, error);

        if (isUnavailable) {
            mCallback.onUnavailable();
        }
    }

    @SuppressWarnings("deprecation")
    private void startGotev() {
        if (!PermissionHelpers.hasMicPermissions(mContext)) {
            MicPermission.run(mContext, this::startGotev);
            return;
        }

        try {
            Speech.init(mContext);
            mIsGotevActive = true;
            Speech.getInstance().startListening(new SpeechDelegate() {
                @Override
                public void onStartOfSpeech() {
                    mCallback.onListening(true);
                }

                @Override
                public void onSpeechRmsChanged(float value) {
                }

                @Override
                public void onSpeechPartialResults(List<String> results) {
                    StringBuilder text = new StringBuilder();
                    for (String result : results) {
                        text.append(result).append(" ");
                    }
                    mCallback.onPartialResult(text.toString().trim());
                }

                @Override
                public void onSpeechResult(String result) {
                    mIsGotevActive = false;
                    mCallback.onListening(false);
                    mCallback.onResult(result);
                }
            });
        } catch (SpeechRecognitionNotAvailable | GoogleVoiceTypingDisabledException | IllegalArgumentException e) {
            Log.e(TAG, "Gotev recognizer not available: %s", e.getMessage());
            mIsGotevActive = false;
            mCallback.onUnavailable();
        }
    }

    @Nullable
    private static String first(Bundle results) {
        List<String> texts = results != null ? results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) : null;
        return texts != null && !texts.isEmpty() && texts.get(0) != null ? texts.get(0) : null;
    }
}
