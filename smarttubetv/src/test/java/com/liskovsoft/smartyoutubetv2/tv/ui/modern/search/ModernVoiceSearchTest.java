package com.liskovsoft.smartyoutubetv2.tv.ui.modern.search;

import android.Manifest;
import android.app.Application;
import android.content.ComponentName;
import android.content.IntentFilter;
import android.os.Bundle;
import android.os.Looper;
import android.provider.Settings;
import android.speech.RecognitionService;
import android.speech.SpeechRecognizer;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.shadows.ShadowPackageManager;
import org.robolectric.shadows.ShadowSpeechRecognizer;
import org.robolectric.shadows.ShadowToast;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * The system's recognizer fails: the mic stops and the user is told why (#268: it only stopped)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ModernVoiceSearchTest {
    private static final String SETTING_RECOGNIZER = "voice_recognition_service";
    private final FakeCallback mCallback = new FakeCallback();
    private ModernVoiceSearch mVoice;

    @Before
    public void setUp() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        ComponentName recognizer = new ComponentName("com.google.android.katniss", "com.google.android.katniss.RecognitionService");
        ShadowPackageManager manager = shadowOf(app.getPackageManager());
        manager.addServiceIfNotPresent(recognizer);
        manager.addIntentFilterForService(recognizer, new IntentFilter(RecognitionService.SERVICE_INTERFACE));
        Settings.Secure.putString(app.getContentResolver(), SETTING_RECOGNIZER, recognizer.flattenToString());
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO);
        ShadowToast.reset();
        mVoice = new ModernVoiceSearch(app, mCallback);
    }

    @Test
    public void anErrorIsTold() {
        ShadowSpeechRecognizer recognizer = listen();

        recognizer.triggerOnError(SpeechRecognizer.ERROR_NETWORK);

        assertEquals("Voice input failed (error 2): network error", ShadowToast.getTextOfLatestToast());
        assertFalse(mCallback.isListening);
        // Not the device's voice input: the mic can be tried again
        assertFalse(mCallback.isUnavailable);
    }

    @Test
    public void withoutThePermissionTheKeyboardTakesOver() {
        ShadowSpeechRecognizer recognizer = listen();

        recognizer.triggerOnError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS);

        assertEquals("Voice input failed (error 9): no microphone permission", ShadowToast.getTextOfLatestToast());
        assertTrue(mCallback.isUnavailable);
    }

    /**
     * The one the device gives to the apps is uninstalled, or none was chosen: Android itself tells the app nothing
     */
    @Test
    public void aMissingRecognizerIsTold() {
        for (String missing : new String[] {"com.gone.recognizer/.Recognizer", ""}) {
            Settings.Secure.putString(RuntimeEnvironment.getApplication().getContentResolver(), SETTING_RECOGNIZER, missing);
            mCallback.isUnavailable = false;
            ShadowToast.reset();

            mVoice.start();
            shadowOf(Looper.getMainLooper()).idle();

            assertEquals("Voice input failed (error 5): speech recognizer didn't start", ShadowToast.getTextOfLatestToast());
            assertTrue(mCallback.isUnavailable);
        }
    }

    /**
     * The user left as the recognizer failed: its error comes after, and says nothing
     */
    @Test
    public void anErrorAfterTheStopIsntTold() {
        ShadowSpeechRecognizer recognizer = listen();
        mVoice.stop();

        recognizer.triggerOnError(SpeechRecognizer.ERROR_CLIENT);

        assertEquals(0, ShadowToast.shownToastCount());
        assertFalse(mCallback.isUnavailable);
    }

    /**
     * An error of the recognizer before doesn't stop the one listening now
     */
    @Test
    public void anErrorOfTheOneBeforeDoesntStopTheNext() {
        ShadowSpeechRecognizer first = listen();
        listen();

        first.triggerOnError(SpeechRecognizer.ERROR_CLIENT);

        assertTrue(mCallback.isListening);
        assertEquals(0, ShadowToast.shownToastCount());
    }

    /**
     * Android now and then disconnects the second one along with the first: it's started once more, and told when that fails too
     */
    @Test
    public void disconnectedWithTheOneBeforeStartsOnceMore() {
        listen();
        ShadowSpeechRecognizer second = listen();

        second.triggerOnError(SpeechRecognizer.ERROR_SERVER_DISCONNECTED);
        shadowOf(Looper.getMainLooper()).idle();

        ShadowSpeechRecognizer third = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer());
        assertNotSame(second, third);
        assertEquals(0, ShadowToast.shownToastCount());

        third.triggerOnError(SpeechRecognizer.ERROR_SERVER_DISCONNECTED);

        assertEquals("Voice input failed (error 11): speech recognizer disconnected", ShadowToast.getTextOfLatestToast());
        assertFalse(mCallback.isListening);
    }

    private ShadowSpeechRecognizer listen() {
        mVoice.start();
        shadowOf(Looper.getMainLooper()).idle();
        ShadowSpeechRecognizer recognizer = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer());
        recognizer.triggerOnReadyForSpeech(new Bundle());
        assertTrue(mCallback.isListening);

        return recognizer;
    }

    private static final class FakeCallback implements ModernVoiceSearch.Callback {
        boolean isListening;
        boolean isUnavailable;

        @Override
        public void onListening(boolean listening) {
            isListening = listening;
        }

        @Override
        public void onPartialResult(String text) {
        }

        @Override
        public void onResult(String text) {
        }

        @Override
        public void onUnavailable() {
            isUnavailable = true;
        }
    }
}
