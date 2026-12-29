package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.Manifest;
import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.provider.Settings;
import android.speech.RecognitionService;
import android.speech.SpeechRecognizer;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowPackageManager;
import org.robolectric.shadows.ShadowToast;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * #268: "voice search stopped working", and neither the user nor a submission could say why: the mic only stopped
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class VoiceErrorsTest {
    private static final ComponentName RECOGNIZER = new ComponentName("com.google.android.katniss",
            "com.google.android.voicesearch.serviceapi.GoogleRecognitionService");
    @Rule
    public TemporaryFolder mFolder = new TemporaryFolder();

    @Before
    public void setUp() {
        PlayerFailureLog.useForTesting(mFolder.getRoot());
        ShadowToast.reset();
    }

    @After
    public void tearDown() {
        PlayerFailureLog.useForTesting(null);
    }

    @Test
    public void theUserIsToldWhy() throws Exception {
        installRecognizer();

        assertEquals("Voice input failed (error 2): network error", VoiceErrors.getMessage(getContext(), SpeechRecognizer.ERROR_NETWORK));
        assertEquals("Voice input failed (error 5): speech recognizer didn't start",
                VoiceErrors.getMessage(getContext(), SpeechRecognizer.ERROR_CLIENT));
        // One of a later Android
        assertEquals("Voice input failed (error 99): unknown error", VoiceErrors.getMessage(getContext(), 99));
    }

    /**
     * The user's silence isn't a failure of the voice input
     */
    @Test
    public void nothingHeardIsntAFailedInput() {
        assertEquals("Didn't catch that", VoiceErrors.getMessage(getContext(), SpeechRecognizer.ERROR_NO_MATCH));
        assertEquals("Didn't catch that", VoiceErrors.getMessage(getContext(), SpeechRecognizer.ERROR_SPEECH_TIMEOUT));
    }

    /**
     * Android gives no code of its own for it
     */
    @Test
    public void noRecognizerIsTold() {
        assertEquals("Voice input isn't available on this device", VoiceErrors.getMessage(getContext(), SpeechRecognizer.ERROR_CLIENT));
    }

    /**
     * In the log, the repeats of an error are one line, told apart by its message (see PlayerFailure#getSignature)
     */
    @Test
    public void eachErrorHasItsReason() {
        Set<String> reasons = new HashSet<>();

        for (int error = SpeechRecognizer.ERROR_NETWORK_TIMEOUT; error <= SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE; error++) {
            assertTrue("error " + error, reasons.add(VoiceErrors.getReason(error)));
        }
    }

    @Test
    public void itsToldAndRecorded() throws Exception {
        installRecognizer();
        Settings.Secure.putString(getContext().getContentResolver(), "voice_recognition_service", RECOGNIZER.flattenToString());
        shadowOf(getContext()).grantPermissions(Manifest.permission.RECORD_AUDIO);

        VoiceErrors.report(getContext(), SpeechRecognizer.ERROR_SERVER);

        assertEquals("Voice input failed (error 4): speech server error", ShadowToast.getTextOfLatestToast());
        List<JSONObject> failures = PlayerFailureLog.instance(getContext()).readAll();
        assertEquals(1, failures.size());
        JSONObject failure = failures.get(0);
        assertEquals(VoiceErrors.KIND_VOICE_ERROR, failure.getString("kind"));
        assertEquals("speech server error", failure.getJSONObject("error").getString("message"));
        // Not of the player: neither its engine nor what it was told
        assertFalse(failure.has("player"));
        assertFalse(failure.has("commands"));
        JSONObject details = failure.getJSONObject("details");
        assertEquals(SpeechRecognizer.ERROR_SERVER, details.getInt("code"));
        assertTrue(details.getBoolean("micPermission"));
        assertEquals(RECOGNIZER.flattenToString(), details.getString("recognizer"));
        JSONArray recognizers = details.getJSONArray("recognizers");
        assertEquals(1, recognizers.length());
        assertEquals(RECOGNIZER.flattenToString() + " 7.2.1", recognizers.getString(0));
    }

    /**
     * A device with nothing to listen with: recorded without a recognizer
     */
    @Test
    public void aDeviceWithoutARecognizerIsRecorded() throws Exception {
        VoiceErrors.report(getContext(), SpeechRecognizer.ERROR_CLIENT);

        JSONObject details = PlayerFailureLog.instance(getContext()).readAll().get(0).getJSONObject("details");
        assertTrue(details.isNull("recognizer"));
        assertEquals(0, details.getJSONArray("recognizers").length());
        assertFalse(details.getBoolean("micPermission"));
    }

    /**
     * The fragment may be gone by the time the recognizer answers
     */
    @Test
    public void withoutAContextNothingHappens() {
        VoiceErrors.report((Context) null, SpeechRecognizer.ERROR_NETWORK);

        assertEquals(0, ShadowToast.shownToastCount());
        assertTrue(PlayerFailureLog.instance(getContext()).readAll().isEmpty());
    }

    private static void installRecognizer() throws Exception {
        PackageInfo app = new PackageInfo();
        app.packageName = RECOGNIZER.getPackageName();
        app.versionName = "7.2.1";
        ShadowPackageManager manager = shadowOf(getContext().getPackageManager());
        manager.installPackage(app);
        manager.addServiceIfNotPresent(RECOGNIZER);
        manager.addIntentFilterForService(RECOGNIZER, new IntentFilter(RecognitionService.SERVICE_INTERFACE));
    }

    private static Application getContext() {
        return RuntimeEnvironment.getApplication();
    }
}
