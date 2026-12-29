package com.liskovsoft.smartyoutubetv2.common.app.presenters.settings;

import android.Manifest;
import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Looper;
import android.provider.Settings;
import android.speech.RecognitionService;
import android.speech.SpeechRecognizer;

import com.liskovsoft.sharedutils.helpers.PermissionHelpers;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsPanel;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlayerFailureLog;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.VoiceErrors;
import com.liskovsoft.smartyoutubetv2.common.misc.MotherActivity;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowPackageManager;
import org.robolectric.shadows.ShadowSpeechRecognizer;
import org.robolectric.shadows.ShadowToast;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * "Say a keyword" tells why it heard nothing, and records it, as the voice searches do (#268)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class KeywordFilterVoiceTest {
    private static final String SETTING_RECOGNIZER = "voice_recognition_service";
    private static final ComponentName RECOGNIZER =
            new ComponentName("com.google.android.katniss", "com.google.android.katniss.RecognitionService");
    @Rule
    public TemporaryFolder mFolder = new TemporaryFolder();
    private Application mApp;
    private ActivityController<HostActivity> mController;

    public static class HostActivity extends MotherActivity {}

    @Before
    public void setUp() {
        mApp = RuntimeEnvironment.getApplication();
        PlayerFailureLog.useForTesting(mFolder.getRoot());
        shadowOf(mApp).grantPermissions(Manifest.permission.RECORD_AUDIO);
        ShadowToast.reset();
        AppDialogPresenter.instance(mApp).onViewDestroyed(); // The menu of the test before
    }

    @After
    public void tearDown() {
        if (mController != null) {
            mController.pause();
            mController.destroy();
            MotherActivity.invalidate();
        }

        PlayerFailureLog.useForTesting(null);
    }

    /**
     * The one the device gives to the apps is uninstalled, or none was chosen: Android itself tells the app nothing
     */
    @Test
    public void aMissingRecognizerIsToldAndRecorded() throws Exception {
        installRecognizer();

        for (String missing : new String[] {"com.gone.recognizer/.Recognizer", ""}) {
            Settings.Secure.putString(mApp.getContentResolver(), SETTING_RECOGNIZER, missing);
            ShadowToast.reset();
            PlayerFailureLog.useForTesting(mFolder.newFolder()); // not counted as a repeat of the one before

            sayKeyword();

            assertEquals("Voice input failed (error 5): speech recognizer didn't start", ShadowToast.getTextOfLatestToast());
            assertRecorded(SpeechRecognizer.ERROR_CLIENT);
        }
    }

    @Test
    public void aDeviceWithoutARecognizerIsTold() throws Exception {
        sayKeyword();

        assertEquals("Voice input isn't available on this device", ShadowToast.getTextOfLatestToast());
        assertRecorded(SpeechRecognizer.ERROR_CLIENT);
    }

    @Test
    public void anErrorIsToldAndRecorded() throws Exception {
        installRecognizer();

        listen().triggerOnError(SpeechRecognizer.ERROR_NETWORK);

        assertEquals("Voice input failed (error 2): network error", ShadowToast.getTextOfLatestToast());
        assertRecorded(SpeechRecognizer.ERROR_NETWORK);
    }

    /**
     * With its own message: a keyword was asked for
     */
    @Test
    public void nothingHeardIsToldAndRecorded() throws Exception {
        installRecognizer();

        listen().triggerOnError(SpeechRecognizer.ERROR_NO_MATCH);

        assertEquals("Didn't catch a keyword", ShadowToast.getTextOfLatestToast());
        assertRecorded(SpeechRecognizer.ERROR_NO_MATCH);
    }

    /**
     * Pressed again as the first one failed: the second one still listens, and its own error is told
     */
    @Test
    public void anErrorOfTheOneBeforeIsntTold() throws Exception {
        installRecognizer();
        ShadowSpeechRecognizer first = listen();
        ShadowSpeechRecognizer second = listen();

        first.triggerOnError(SpeechRecognizer.ERROR_CLIENT);

        assertEquals(0, ShadowToast.shownToastCount());
        assertTrue(PlayerFailureLog.instance(mApp).readAll().isEmpty());

        second.triggerOnError(SpeechRecognizer.ERROR_NETWORK);

        assertRecorded(SpeechRecognizer.ERROR_NETWORK);
    }

    /**
     * Android now and then disconnects the second one along with the first: it's started once more, and told when that fails too
     */
    @Test
    public void disconnectedWithTheOneBeforeStartsOnceMore() throws Exception {
        installRecognizer();
        listen();
        ShadowSpeechRecognizer second = listen();

        second.triggerOnError(SpeechRecognizer.ERROR_SERVER_DISCONNECTED);
        shadowOf(Looper.getMainLooper()).idle();

        ShadowSpeechRecognizer third = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer());
        assertNotSame(second, third);
        assertEquals(0, ShadowToast.shownToastCount());

        third.triggerOnError(SpeechRecognizer.ERROR_SERVER_DISCONNECTED);

        assertEquals("Voice input failed (error 11): speech recognizer disconnected", ShadowToast.getTextOfLatestToast());
        assertRecorded(SpeechRecognizer.ERROR_SERVER_DISCONNECTED);
    }

    /**
     * The menu closed for the prompt opens again, and the message says why nothing listens
     */
    @Test
    public void aRefusedMicIsToldOverTheMenu() {
        installRecognizer();
        HostActivity activity = askForMic();
        shadowOf(mApp.getPackageManager()).setShouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO, true);

        answer(activity, PackageManager.PERMISSION_DENIED);

        assertEquals("Voice input needs the microphone", ShadowToast.getTextOfLatestToast());
        assertTrue(isMenuShown());
        assertNull(shadowOf(activity).getNextStartedActivity());
    }

    /**
     * Turned down without a prompt: the app's page in the system settings opens, and the menu once the user is back from it
     */
    @Test
    public void aMicRefusedForGoodOpensTheAppsPage() {
        installRecognizer();
        HostActivity activity = askForMic();

        answer(activity, PackageManager.PERMISSION_DENIED);

        assertEquals("Voice input needs the microphone: allow it in the app's permissions", ShadowToast.getTextOfLatestToast());
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, shadowOf(activity).getNextStartedActivity().getAction());
        assertFalse(isMenuShown());

        mController.pause().resume();

        assertTrue(isMenuShown());
    }

    @Test
    public void anAllowedMicListensOverTheMenu() {
        installRecognizer();
        HostActivity activity = askForMic();
        shadowOf(mApp).grantPermissions(Manifest.permission.RECORD_AUDIO);

        answer(activity, PackageManager.PERMISSION_GRANTED);

        assertNotNull(ShadowSpeechRecognizer.getLatestSpeechRecognizer());
        assertEquals(0, ShadowToast.shownToastCount());
        assertTrue(isMenuShown());
    }

    /**
     * "Say a keyword" on a screen of the app without the mic permission: the prompt is asked for
     */
    private HostActivity askForMic() {
        shadowOf(mApp).denyPermissions(Manifest.permission.RECORD_AUDIO);
        MotherActivity.invalidate();
        mController = Robolectric.buildActivity(HostActivity.class);
        mController.create().start().resume();
        HostActivity activity = mController.get();

        sayKeyword(activity);

        assertEquals(PermissionHelpers.REQUEST_MIC, shadowOf(activity).getLastRequestedPermission().requestCode);
        shadowOf(activity).clearNextStartedActivities(); // The prompt
        assertFalse(isMenuShown());
        return activity;
    }

    private static void answer(HostActivity activity, int result) {
        activity.onRequestPermissionsResult(PermissionHelpers.REQUEST_MIC, new String[] {Manifest.permission.RECORD_AUDIO}, new int[] {result});
        shadowOf(Looper.getMainLooper()).idle();
    }

    private boolean isMenuShown() {
        return AppDialogPresenter.instance(mApp).getCategories() != null;
    }

    private ShadowSpeechRecognizer listen() {
        sayKeyword();
        return shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer());
    }

    private void sayKeyword() {
        sayKeyword(mApp);
    }

    private void sayKeyword(Context context) {
        String title = mApp.getString(R.string.keyword_filter_voice);

        for (OptionCategory row : SettingsPanel.collect(KeywordFilterSettingsPresenter.instance(context)::appendRows)) {
            for (OptionItem option : row.options) {
                if (title.equals(option.getTitle().toString())) {
                    option.onSelect(true);
                    shadowOf(Looper.getMainLooper()).idle();
                    return;
                }
            }
        }

        throw new AssertionError("No voice input in the menu");
    }

    private void assertRecorded(int error) throws JSONException {
        List<JSONObject> failures = PlayerFailureLog.instance(mApp).readAll();
        assertEquals(1, failures.size());
        assertEquals(VoiceErrors.KIND_VOICE_ERROR, failures.get(0).getString("kind"));
        assertEquals(error, failures.get(0).getJSONObject("details").getInt("code"));
    }

    private void installRecognizer() {
        ShadowPackageManager manager = shadowOf(mApp.getPackageManager());
        manager.addServiceIfNotPresent(RECOGNIZER);
        manager.addIntentFilterForService(RECOGNIZER, new IntentFilter(RecognitionService.SERVICE_INTERFACE));
        Settings.Secure.putString(mApp.getContentResolver(), SETTING_RECOGNIZER, RECOGNIZER.flattenToString());
    }
}
