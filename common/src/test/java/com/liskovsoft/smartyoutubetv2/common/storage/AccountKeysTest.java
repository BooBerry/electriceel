package com.liskovsoft.smartyoutubetv2.common.storage;

import com.liskovsoft.googlecommon.service.oauth.YouTubeAccount;
import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.sharedutils.helpers.Helpers;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

/**
 * The keys are written out: they're on the users' servers, so the one of an account may not change
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class AccountKeysTest {
    private static final String EMAIL = "john@example.com";
    private static final String NAME = "John Doe";
    private static final String KEY = "e69667e8d97e664654e4a53fa2ec2a5e";
    /**
     * As older versions made it in Arabic, Hebrew or Persian
     */
    private static final String OLD_KEY = "b0f797d6f345e2c9dfb604e453fc4dc5";
    private static final String HEBREW_NAME = "\u05e9\u05e8\u05d4";
    private static final String HEBREW_NAME_KEY = "ec4837aecf4a3108b8d07857ea86c987";
    private static final String HEBREW_NAME_OLD_KEY_IN_ENGLISH = "196424fb91e97729af346407bd7f10e3";
    private static final String HEBREW_NAME_OLD_KEY_IN_HEBREW = "b9c117aff6d9b7773cf792590cf0158c";

    /**
     * A left-to-right text as the app keeps it in a right-to-left language (see ServiceHelper.combineItems)
     */
    static String inArabic(String text) {
        return "\u200f\u202a" + text + "\u202c\u200f";
    }

    private static String inEnglish(String rightToLeftText) {
        return "\u200e\u202b" + rightToLeftText + "\u202c\u200e";
    }

    private static Account account(String email, String name) {
        return YouTubeAccount.from(Helpers.mergeData(1, name, null, false, "token", email));
    }

    @Test
    public void theKeyIsTheSameInEveryLanguage() {
        assertEquals(KEY, AccountKeys.of(account(EMAIL, NAME)));
        assertEquals(KEY, AccountKeys.of(account(inArabic(EMAIL), inArabic(NAME))));
        assertEquals(KEY, AccountKeys.of(account(inArabic("John@Example.com"), inArabic(NAME))));

        assertEquals(HEBREW_NAME_KEY, AccountKeys.of(account(EMAIL, inEnglish(HEBREW_NAME))));
        assertEquals(HEBREW_NAME_KEY, AccountKeys.of(account(inArabic(EMAIL), HEBREW_NAME)));
    }

    @Test
    public void otherAccountsHaveOtherKeys() {
        assertNotEquals(KEY, AccountKeys.of(account(EMAIL, "John")));
        assertNotEquals(KEY, AccountKeys.of(account("doe@example.com", NAME)));
        assertNotEquals(KEY, AccountKeys.SIGNED_OUT);
        assertEquals(AccountKeys.SIGNED_OUT, AccountKeys.of(null));
    }

    /**
     * Whichever language the account was read in last
     */
    @Test
    public void theOldKeysAreTheOnesOfEachDirection() {
        assertEquals(Collections.singleton(OLD_KEY), AccountKeys.oldOf(account(EMAIL, NAME)));
        assertEquals(Collections.singleton(OLD_KEY), AccountKeys.oldOf(account(inArabic(EMAIL), inArabic(NAME))));

        HashSet<String> oldKeys = new HashSet<>(Arrays.asList(HEBREW_NAME_OLD_KEY_IN_ENGLISH, HEBREW_NAME_OLD_KEY_IN_HEBREW));
        assertEquals(oldKeys, AccountKeys.oldOf(account(EMAIL, inEnglish(HEBREW_NAME))));
        assertEquals(oldKeys, AccountKeys.oldOf(account(inArabic(EMAIL), HEBREW_NAME)));

        assertEquals(Collections.emptySet(), AccountKeys.oldOf(null));
    }
}
