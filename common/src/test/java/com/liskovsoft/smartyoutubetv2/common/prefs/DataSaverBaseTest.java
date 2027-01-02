package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.content.Context;

import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.sharedutils.helpers.FileHelpers;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.prefs.SharedPreferencesBase;
import com.liskovsoft.smartyoutubetv2.common.prefs.common.DataChangeBase.OnDataChange;
import com.liskovsoft.smartyoutubetv2.common.prefs.common.DataSaverBase;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

/**
 * The values are the saved ones of the account in use: when they can't be read at first, and whatever thread they're read on
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class DataSaverBaseTest {
    private static final String KEY = NumberData.class.getSimpleName();
    private static final String FIRST_KEY = TestAccounts.FIRST.getName() + "_" + KEY;
    private static final String SECOND_KEY = TestAccounts.SECOND.getName() + "_" + KEY;
    private static final int FIRST_NUMBER = 11;
    private static final int SECOND_NUMBER = 22;
    private static final int ROUNDS = 300;
    private static final int MADE_ROUNDS = 100;
    private static final int LONG_VALUE_LENGTH = 1_000_000;

    private static final class NumberData extends DataSaverBase {
        private static final int NUMBER_INDEX = 0;
        private static final int FLAG_INDEX = 1;

        NumberData(Context context) {
            super(context, true, true);
        }

        int getNumber() {
            return getInt(NUMBER_INDEX, 0);
        }

        boolean isFlagSet() {
            return getBoolean(FLAG_INDEX);
        }

        void setFlag(boolean isSet) {
            setBoolean(FLAG_INDEX, isSet);
        }
    }

    private final AtomicInteger mChanges = new AtomicInteger();
    private final OnDataChange mOnChange = mChanges::incrementAndGet; // held here: the data keeps it weakly

    @Before
    public void setUp() {
        reset();
    }

    @After
    public void tearDown() {
        getPrefs().getDataFile(FIRST_KEY).setReadable(true);
        Utils.sHandler.removeCallbacksAndMessages(null);
        reset();
    }

    /**
     * Read when it can be, not at the next start
     */
    @Test
    public void valuesThatCouldNotBeReadAreReadLater() {
        save(FIRST_KEY, FIRST_NUMBER, true);
        getPrefs().onAccountChanged(TestAccounts.FIRST);
        setFirstReadable(false);

        NumberData data = createData();
        data.setOnChange(mOnChange);

        assertEquals(0, data.getNumber());
        assertFalse(data.isFlagSet());

        setFirstReadable(true);

        assertEquals(FIRST_NUMBER, data.getNumber());
        assertTrue(data.isFlagSet());

        ShadowLooper.shadowMainLooper().idle();

        assertEquals(1, mChanges.get());
    }

    /**
     * A value set meanwhile isn't saved over the ones that couldn't be read
     */
    @Test
    public void aSaveKeepsTheValuesThatCouldNotBeRead() {
        save(FIRST_KEY, FIRST_NUMBER, false);
        getPrefs().onAccountChanged(TestAccounts.FIRST);
        setFirstReadable(false);

        NumberData data = createData();
        data.setFlag(true);
        ShadowLooper.shadowMainLooper().idle();
        SharedPreferencesBase.awaitWrites();
        setFirstReadable(true);

        assertEquals(Helpers.mergeData(FIRST_NUMBER, false), FileHelpers.getFileContents(getPrefs().getDataFile(FIRST_KEY)));

        // The save waited
        ShadowLooper.shadowMainLooper().idleFor(Duration.ofSeconds(10));
        SharedPreferencesBase.awaitWrites();

        assertEquals(Helpers.mergeData(FIRST_NUMBER, true), FileHelpers.getFileContents(getPrefs().getDataFile(FIRST_KEY)));
        assertEquals(FIRST_NUMBER, data.getNumber());
        assertTrue(data.isFlagSet());
    }

    /**
     * Nothing saved is still the defaults, and saved as before
     */
    @Test
    public void nothingSavedIsTheDefaults() {
        getPrefs().onAccountChanged(TestAccounts.FIRST);
        NumberData data = createData();

        assertEquals(0, data.getNumber());

        data.setFlag(true);
        ShadowLooper.shadowMainLooper().idle();

        assertTrue(createData().isFlagSet());
    }

    /**
     * The account the shared settings were made with takes them when it has none of its own, not when its own can't be read
     */
    @Test
    public void unreadableSettingsAreNotReplacedWithTheSharedOnes() {
        AppPrefs prefs = getPrefs();
        prefs.onAccountChanged(TestAccounts.FIRST);
        prefs.resetSharedSettingsProfileForTesting();
        prefs.initSharedSettingsProfile();
        save(KEY, SECOND_NUMBER, false);
        save(FIRST_KEY, FIRST_NUMBER, true);
        setFirstReadable(false);

        assertNull(prefs.getProfileData(KEY));
        assertEquals(0, createData().getNumber());

        setFirstReadable(true);

        assertEquals(Helpers.mergeData(FIRST_NUMBER, true), prefs.getProfileData(KEY));

        prefs.setData(FIRST_KEY, "");

        assertEquals(Helpers.mergeData(SECOND_NUMBER, false), prefs.getProfileData(KEY));
    }

    /**
     * The data itself is the listener of the account. One in a field of its own worked in the tests and the debug builds alone: R8 removed
     * the field from the releases, and the values stayed those of the account before.
     */
    @Test
    public void listensToTheAccountItself() {
        save(FIRST_KEY, FIRST_NUMBER, false);
        save(SECOND_KEY, SECOND_NUMBER, false);
        select(0);
        NumberData data = createData();

        select(1);

        assertEquals(SECOND_NUMBER, data.getNumber());

        // It listens with nothing else
        getPrefs().removeListener(data);
        select(0);

        assertEquals(SECOND_NUMBER, data.getNumber());
    }

    /**
     * Made on another thread while an account is picked. The values of the account before are long: the other one is picked while
     * they're read.
     */
    @Test
    public void madeWhileTheAccountChangesHasItsValues() throws Exception {
        char[] longValue = new char[LONG_VALUE_LENGTH];
        Arrays.fill(longValue, 'a');
        getPrefs().setData(FIRST_KEY, Helpers.mergeData(FIRST_NUMBER, false, new String(longValue)));
        save(SECOND_KEY, SECOND_NUMBER, false);
        ExecutorService executor = Executors.newSingleThreadExecutor();

        try {
            for (int i = 0; i < MADE_ROUNDS; i++) {
                getPrefs().onAccountChanged(TestAccounts.FIRST);
                CountDownLatch start = new CountDownLatch(1);
                Future<NumberData> made = executor.submit(() -> {
                    start.countDown();
                    return createData();
                });

                start.await();
                LockSupport.parkNanos(i * 20_000L); // into the read, wherever it starts
                getPrefs().onAccountChanged(TestAccounts.SECOND);

                assertEquals("round " + i, SECOND_NUMBER, made.get(10, TimeUnit.SECONDS).getNumber());
            }
        } finally {
            executor.shutdownNow();
        }
    }

    /**
     * Read on another thread while an account is picked: neither fails nor puts back a value of the account before
     */
    @Test
    public void readWhileTheAccountChangesKeepsNoValueOfTheOneBefore() throws Exception {
        save(FIRST_KEY, FIRST_NUMBER, false);
        save(SECOND_KEY, SECOND_NUMBER, false);
        select(0);
        NumberData data = createData();
        AtomicBoolean isDone = new AtomicBoolean();
        AtomicInteger reads = new AtomicInteger();
        ExecutorService executor = Executors.newSingleThreadExecutor();

        try {
            Future<?> reader = executor.submit(() -> {
                while (!isDone.get()) {
                    int number = data.getNumber();
                    reads.incrementAndGet();

                    if (number != FIRST_NUMBER && number != SECOND_NUMBER) {
                        throw new IllegalStateException("Not a saved value: " + number);
                    }
                }
            });

            for (int i = 0; i < ROUNDS && !reader.isDone(); i++) {
                select(i);
                int before = reads.get();

                // The read going on is over
                while (reads.get() < before + 2 && !reader.isDone()) {
                    Thread.yield();
                }

                assertEquals("round " + i, getNumber(i), data.getNumber());
            }

            isDone.set(true);
            reader.get(10, TimeUnit.SECONDS);
        } finally {
            isDone.set(true);
            executor.shutdownNow();
        }
    }

    private static void select(int round) {
        Account account = round % 2 == 0 ? TestAccounts.FIRST : TestAccounts.SECOND;
        getPrefs().onAccountChanged(account);
    }

    private static int getNumber(int round) {
        return round % 2 == 0 ? FIRST_NUMBER : SECOND_NUMBER;
    }

    private static void save(String key, int number, boolean isFlagSet) {
        getPrefs().setData(key, Helpers.mergeData(number, isFlagSet));
    }

    /**
     * As when too many files are open: it's there, and opening it fails
     */
    private static void setFirstReadable(boolean isReadable) {
        File file = getPrefs().getDataFile(FIRST_KEY);

        assertTrue(file.setReadable(isReadable));

        // Root reads it all the same
        assumeFalse(!isReadable && canOpen(file));
    }

    private static boolean canOpen(File file) {
        try {
            return FileHelpers.readFileBytes(file) != null;
        } catch (IOException e) {
            return false;
        }
    }

    private static void reset() {
        getPrefs().onAccountChanged(null); // the anonymous account
        getPrefs().resetSharedSettingsProfileForTesting();
        TestAccounts.clearSaved(getPrefs(), KEY);
    }

    private static NumberData createData() {
        return new NumberData(RuntimeEnvironment.getApplication());
    }

    private static AppPrefs getPrefs() {
        return AppPrefs.instance(RuntimeEnvironment.getApplication());
    }
}
