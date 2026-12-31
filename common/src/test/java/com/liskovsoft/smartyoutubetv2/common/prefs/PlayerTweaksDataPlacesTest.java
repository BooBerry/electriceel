package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.text.TextUtils;

import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.Locale;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The side of the live chat and of the comments: opposite the video's title till one is chosen, the one chosen in every language then
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PlayerTweaksDataPlacesTest {
    private static final Locale ENGLISH = Locale.US;
    private static final Locale ARABIC = new Locale("ar");
    private Locale mLocale;

    @Before
    public void setUp() {
        mLocale = Locale.getDefault();
        getPrefs().onAccountChanged(null); // the anonymous account
        clearSaved();
    }

    @After
    public void tearDown() {
        Locale.setDefault(mLocale);
        Utils.sHandler.removeCallbacksAndMessages(null);
        getPrefs().onAccountChanged(null);
        clearSaved();
    }

    @Test
    public void notChosen_oppositeTheTitle() {
        Locale.setDefault(ENGLISH);
        assertFalse(getData().isChatPlacedLeft());
        assertFalse(getData().isCommentsPlacedLeft());

        Locale.setDefault(ARABIC);
        assertTrue(getData().isChatPlacedLeft());
        assertTrue(getData().isCommentsPlacedLeft());
        // Nothing chosen, nothing saved
        assertTrue(TextUtils.isEmpty(getPrefs().getProfileData(PlayerTweaksData.PLAYER_PLACES_DATA)));
    }

    @Test
    public void right_staysRightInArabic() {
        Locale.setDefault(ARABIC);
        getData().setChatPlacedLeft(false);
        restart();

        assertFalse(getData().isChatPlacedLeft());
        // The other one isn't chosen by it
        assertTrue(getData().isCommentsPlacedLeft());

        getData().setCommentsPlacedLeft(false);
        restart();

        assertFalse(getData().isCommentsPlacedLeft());
        assertFalse(getData().isChatPlacedLeft());
    }

    @Test
    public void left_staysLeftInEnglish() {
        Locale.setDefault(ARABIC);
        getData().setChatPlacedLeft(true);
        getData().setCommentsPlacedLeft(true);
        restart();
        Locale.setDefault(ENGLISH);

        assertTrue(getData().isChatPlacedLeft());
        assertTrue(getData().isCommentsPlacedLeft());
    }

    /**
     * The right, then the left again: the left, not both
     */
    @Test
    public void lastChoiceWins() {
        Locale.setDefault(ENGLISH);
        getData().setCommentsPlacedLeft(false);
        getData().setCommentsPlacedLeft(true);
        restart();
        assertTrue(getData().isCommentsPlacedLeft());

        getData().setCommentsPlacedLeft(false);
        restart();
        assertFalse(getData().isCommentsPlacedLeft());
        Locale.setDefault(ARABIC);
        assertFalse(getData().isCommentsPlacedLeft());
    }

    private static PlayerTweaksData getData() {
        return PlayerTweaksData.instance(RuntimeEnvironment.getApplication());
    }

    private static AppPrefs getPrefs() {
        return AppPrefs.instance(RuntimeEnvironment.getApplication());
    }

    /**
     * The settings read again from what's saved
     */
    private static void restart() {
        ShadowLooper.shadowMainLooper().idle(); // saved a moment later
        getData().onProfileChanged();
    }

    private static void clearSaved() {
        AppPrefs prefs = getPrefs();
        prefs.setProfileData(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA, "");
        prefs.setProfileData(PlayerTweaksData.PLAYER_PLACES_DATA, "");
        getData().onProfileChanged();
    }
}
