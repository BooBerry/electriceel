package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;

import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import io.reactivex.Observable;
import io.reactivex.subjects.PublishSubject;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The subscribed channels of the signed-in account, read before the first cards that need them are shown (see SubscriptionsManager)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SubscriptionsManagerTest {
    private static final String ACCOUNT = "one@example.com";
    private static final String OTHER_ACCOUNT = "two@example.com";
    private static final long MINUTE_MS = 60 * 1_000;
    private final Context mContext = RuntimeEnvironment.getApplication();
    // The subscriptions of each account: the name of each channel by its id
    private final Map<String, Map<String, String>> mSubscriptions = new HashMap<>();
    private final List<String> mReads = new ArrayList<>(); // the account of each read
    private SubscriptionsManager mManager;
    private String mAccount = ACCOUNT;
    private boolean mIsNetworkDown;
    private PublishSubject<Map<String, String>> mPendingRead; // the next reads end when the test says

    @Before
    public void setUp() {
        GlobalPreferences.instance(mContext);
        Map<String, String> channels = new HashMap<>();
        channels.put("UCfexl", "Fexl");
        channels.put("UCfw", "Forgotten Weapons");
        channels.put("UCnoname", null);
        mSubscriptions.put(ACCOUNT, channels);
        mSubscriptions.put(OTHER_ACCOUNT, Collections.singletonMap("UCother", "Other"));
        mManager = SubscriptionsManager.instance(mContext);
        mManager.resetForTesting(this::read, () -> mAccount);
    }

    @After
    public void tearDown() {
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void nothingIsKnownBeforeTheRead() {
        assertFalse(mManager.contains("UCfexl", "Fexl"));
        assertFalse(mManager.contains(null, "Fexl"));
        assertTrue(mManager.getChannelIds("Fexl").isEmpty());
        assertNull(mManager.getName("UCfexl"));
    }

    @Test
    public void channelIsKnownByItsIdOrItsName() {
        assertTrue(resolve());

        assertTrue(mManager.contains("UCfexl", null));
        assertTrue(mManager.contains(null, "Fexl"));
        assertTrue(mManager.contains("UCnoname", "Anything"));
        assertEquals(Collections.singleton("UCfw"), new HashSet<>(mManager.getChannelIds("Forgotten Weapons")));
        assertEquals("Forgotten Weapons", mManager.getName("UCfw"));
        assertEquals(Collections.singletonList(ACCOUNT), mReads);
    }

    /**
     * Another channel of the same name, or the channel after it was renamed: the id tells
     */
    @Test
    public void idWinsOverTheName() {
        resolve();

        assertFalse(mManager.contains("UCimpostor", "Fexl"));
        assertTrue(mManager.contains("UCfexl", "Fexl Renamed"));
        assertFalse(mManager.contains(null, "fexl"));
    }

    @Test
    public void twoChannelsOfOneNameAreBothKnown() {
        Map<String, String> channels = new HashMap<>(mSubscriptions.get(ACCOUNT));
        channels.put("UCfexl2", "Fexl");
        mSubscriptions.put(ACCOUNT, channels);

        resolve();

        assertEquals(new HashSet<>(Arrays.asList("UCfexl", "UCfexl2")), new HashSet<>(mManager.getChannelIds("Fexl")));
    }

    @Test
    public void readOnceWhileItsFresh() {
        resolve();
        resolve();
        mManager.setLoadedTimeForTesting(29 * MINUTE_MS);
        resolve();

        assertEquals(1, mReads.size());
    }

    /**
     * An old list is used right away and read again in the background
     */
    @Test
    public void oldListIsReadAgainInTheBackground() {
        resolve();
        mSubscriptions.put(ACCOUNT, Collections.singletonMap("UCnew", "New"));
        PublishSubject<Map<String, String>> read = PublishSubject.create();
        mPendingRead = read;
        mManager.setLoadedTimeForTesting(31 * MINUTE_MS);

        assertTrue(resolve());
        assertTrue(mManager.contains(null, "Fexl"));
        assertEquals(2, mReads.size());

        read.onNext(mSubscriptions.get(ACCOUNT));
        read.onComplete();

        assertFalse(mManager.contains(null, "Fexl"));
        assertTrue(mManager.contains(null, "New"));
    }

    /**
     * The cards are shown, the list is read again a minute later
     */
    @Test
    public void failedReadIsRetriedAfterAMinute() {
        mIsNetworkDown = true;

        assertTrue(resolve());
        assertTrue(resolve());
        assertEquals(1, mReads.size());

        mIsNetworkDown = false;
        mManager.setFailedTimeForTesting(MINUTE_MS + 1);

        assertTrue(resolve());
        assertEquals(2, mReads.size());
        assertTrue(mManager.contains(null, "Fexl"));
    }

    /**
     * A failed read keeps the list known before
     */
    @Test
    public void failedRefreshKeepsTheList() {
        resolve();
        mIsNetworkDown = true;
        mManager.setLoadedTimeForTesting(31 * MINUTE_MS);

        resolve();

        assertEquals(2, mReads.size());
        assertTrue(mManager.contains(null, "Fexl"));
    }

    @Test
    public void eachAccountHasItsOwnList() {
        resolve();
        mAccount = OTHER_ACCOUNT;

        assertFalse(mManager.contains(null, "Fexl"));

        resolve();

        assertTrue(mManager.contains(null, "Other"));
        assertFalse(mManager.contains("UCfexl", null));
        assertEquals(Arrays.asList(ACCOUNT, OTHER_ACCOUNT), mReads);
    }

    @Test
    public void signedOutNothingIsRead() {
        mAccount = null;

        assertTrue(resolve());
        assertTrue(mReads.isEmpty());
        assertFalse(mManager.contains(null, "Fexl"));
    }

    /**
     * The list read for an account left meanwhile isn't the one picked now's
     */
    @Test
    public void readOfAnAccountLeftMeanwhileIsDropped() {
        PublishSubject<Map<String, String>> read = PublishSubject.create();
        mPendingRead = read;
        List<Boolean> done = new ArrayList<>();
        mManager.resolve().subscribe(done::add);

        mAccount = OTHER_ACCOUNT;
        read.onNext(mSubscriptions.get(ACCOUNT));
        read.onComplete();

        assertEquals(Collections.singletonList(true), done);
        assertFalse(mManager.contains(null, "Fexl"));
    }

    /**
     * Groups that wait at once share one read
     */
    @Test
    public void groupsWaitingAtOnceShareTheRead() {
        PublishSubject<Map<String, String>> read = PublishSubject.create();
        mPendingRead = read;
        List<Boolean> done = new ArrayList<>();

        mManager.resolve().subscribe(done::add);
        mManager.resolve().subscribe(done::add);

        assertTrue(done.isEmpty());

        read.onNext(mSubscriptions.get(ACCOUNT));
        read.onComplete();

        assertEquals(Arrays.asList(true, true), done);
        assertEquals(1, mReads.size());
    }

    @Test
    public void subscribingInTheAppCountsRightAway() {
        resolve();

        mManager.onSubscriptionChanged("UCnew", "New", true);
        mManager.onSubscriptionChanged("UCfexl", null, false);

        assertTrue(mManager.contains(null, "New"));
        assertTrue(mManager.contains("UCnew", null));
        assertFalse(mManager.contains(null, "Fexl"));
        assertFalse(mManager.contains("UCfexl", null));
        assertEquals(1, mReads.size());
    }

    /**
     * The card of a collaboration names it "X and Y": that's no channel's name. The id still counts.
     */
    @Test
    public void collaborationNameIsNotTakenAsTheChannels() {
        resolve();

        mManager.onSubscriptionChanged("UCjc", "Forgotten Weapons and Jackson Crawford", true);

        assertTrue(mManager.contains("UCjc", null));
        assertTrue(mManager.getChannelIds("Forgotten Weapons and Jackson Crawford").isEmpty());
        assertNull(mManager.getName("UCjc"));
    }

    /**
     * Renamed: the card has the name it has now
     */
    @Test
    public void subscribingAgainTakesTheNameOfNow() {
        resolve();

        mManager.onSubscriptionChanged("UCfexl", "Fexl Science", true);

        assertTrue(mManager.contains(null, "Fexl Science"));
        assertFalse(mManager.contains(null, "Fexl"));
    }

    /**
     * Nothing known yet: the read tells
     */
    @Test
    public void subscribingBeforeTheReadChangesNothing() {
        mManager.onSubscriptionChanged("UCnew", "New", true);

        assertFalse(mManager.contains("UCnew", null));
    }

    /**
     * Kept on disk: a start uses it at once, the channels without a name too
     */
    @Test
    public void listSurvivesRestart() {
        resolve();
        mManager.onSubscriptionChanged("UCnew", "Two\nLines", true);

        mManager.restoreForTesting();
        ShadowLooper.shadowMainLooper().idle(); // the restore is posted to the main thread

        assertTrue(mManager.contains(null, "Fexl"));
        assertTrue(mManager.contains("UCnoname", null));
        assertTrue(mManager.contains("UCnew", null));
        assertTrue(mManager.getChannelIds("Two\nLines").isEmpty());
        assertTrue(resolve());
        assertEquals(1, mReads.size());
    }

    private boolean resolve() {
        List<Boolean> done = new ArrayList<>();
        mManager.resolve().subscribe(done::add);

        return done.size() == 1 && done.get(0);
    }

    private Observable<Map<String, String>> read() {
        mReads.add(mAccount);

        if (mPendingRead != null) {
            return mPendingRead;
        }

        if (mIsNetworkDown) {
            return Observable.error(new IllegalStateException("No network"));
        }

        return Observable.just(mSubscriptions.get(mAccount));
    }
}
