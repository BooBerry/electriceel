package com.liskovsoft.smartyoutubetv2.common.prefs;

import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SecondSubtitlesDataTest {
    private static final Account FIRST_ACCOUNT = TestAccounts.FIRST;
    private static final Account SECOND_ACCOUNT = TestAccounts.SECOND;

    @Before
    public void setUp() {
        getPrefs().onAccountChanged(null); // the anonymous account
        clearSaved();
    }

    @After
    public void tearDown() {
        Utils.sHandler.removeCallbacksAndMessages(null);
        getPrefs().onAccountChanged(null);
        clearSaved();
    }

    @Test
    public void offByDefault() {
        assertNull(getData().getLanguage());
        assertNull(getData().getName());
    }

    @Test
    public void languageSurvivesRestart() {
        getData().setLanguage("zh-Hans", "Chinese (Simplified)");
        getData().persistNow();
        ShadowLooper.shadowMainLooper().idle();
        SecondSubtitlesData.resetInstanceForTesting();

        assertEquals("zh-Hans", getData().getLanguage());
        assertEquals("Chinese (Simplified)", getData().getName());
    }

    @Test
    public void turnedOff_hasNoName() {
        getData().setLanguage("de", "German");
        getData().setLanguage(null, "German");
        getData().persistNow();
        ShadowLooper.shadowMainLooper().idle();
        SecondSubtitlesData.resetInstanceForTesting();

        assertNull(getData().getLanguage());
        assertNull(getData().getName());
    }

    @Test
    public void eachAccountHasItsOwnLanguage() {
        AppPrefs prefs = getPrefs();
        SecondSubtitlesData data = getData();

        prefs.onAccountChanged(FIRST_ACCOUNT);
        data.setLanguage("de", "German");
        ShadowLooper.shadowMainLooper().idle(); // saved before the account changes

        prefs.onAccountChanged(SECOND_ACCOUNT);

        // Starts from the default, not the other account's value
        assertNull(data.getLanguage());

        prefs.onAccountChanged(FIRST_ACCOUNT);

        assertEquals("de", data.getLanguage());
    }

    /**
     * The language before the name: the controller reads the language on the first change (see SecondSubtitlesController)
     */
    @Test
    public void listenersHearTheLanguageFirst() {
        SecondSubtitlesData data = getData();
        String[] heard = {null};
        SecondSubtitlesData.OnDataChange listener = () -> {
            if (heard[0] == null) {
                heard[0] = data.getLanguage();
            }
        };
        data.setOnChange(listener);

        data.setLanguage("fr", "French");

        assertEquals("fr", heard[0]);

        data.removeOnChange(listener);
    }

    private static void clearSaved() {
        TestAccounts.clearSaved(getPrefs(), SecondSubtitlesData.class.getSimpleName());
        SecondSubtitlesData.resetInstanceForTesting();
    }

    private static AppPrefs getPrefs() {
        return AppPrefs.instance(RuntimeEnvironment.getApplication());
    }

    private static SecondSubtitlesData getData() {
        return SecondSubtitlesData.instance(RuntimeEnvironment.getApplication());
    }
}
