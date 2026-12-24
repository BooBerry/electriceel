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
        stop();

        switch (SearchData.instance(mContext).getSpeechRecognizerType()) {
            case SearchData.SPEECH_RECOGNIZER_SYSTEM:
                startSystem();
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
            mRecognizer.destroy();
            mRecognizer = null;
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

    private void startSystem() {
        // Same requirement as the classic search bar
        if (!SpeechRecognizer.isRecognitionAvailable(mContext)) {
            mCallback.onUnavailable();
            return;
        }

        if (!PermissionHelpers.hasMicPermissions(mContext)) {
            // Asked each time it's missing ("Ask every time" gives it for one visit), listening once it's given
            MicPermission.run(mContext, this::startSystem);
            return;
        }

        mRecognizer = SpeechRecognizer.createSpeechRecognizer(mContext);
        mRecognizer.setRecognitionListener(new RecognitionListener() {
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
                Log.e(TAG, "Recognizer error: %s", error);
                stop();

                if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                    mCallback.onUnavailable();
                }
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
        mRecognizer.startListening(intent);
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
