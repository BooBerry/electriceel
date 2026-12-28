package com.liskovsoft.smartyoutubetv2.common.misc;

import com.liskovsoft.mediaserviceinterfaces.ContentService;
import com.liskovsoft.mediaserviceinterfaces.MediaItemService;
import com.liskovsoft.mediaserviceinterfaces.SignInService;
import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

import io.reactivex.subjects.PublishSubject;

import static org.junit.Assert.assertEquals;

/**
 * Reset progress and the positions of the account's history are sent one after another: the last one told is the last one sent
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class HistoryWriteOrderTest {
    private static final Account FIRST = account("First");
    private static final Account SECOND = account("Second");
    private final MediaServiceManager mManager = MediaServiceManager.instance();
    private final List<String> mSent = new ArrayList<>();
    private final List<PublishSubject<Void>> mRunning = new ArrayList<>();
    private Object mItemService;
    private Object mSignInService;
    private Object mContentService;
    private Account mAccount = FIRST;
    private int mErrors;

    @Before
    public void setUp() {
        ReflectionHelpers.setField(mManager, "mHistoryAction", null);
        setHistoryState(GeneralData.HISTORY_AUTO);
        mContentService = replace("mContentService", ContentService.class, (proxy, method, args) -> null); // the account's isn't paused
        mItemService = replace("mItemService", MediaItemService.class, (proxy, method, args) -> {
            mSent.add(args[0] + " " + args[1] + " " + mAccount.getName());
            PublishSubject<Void> running = PublishSubject.create();
            mRunning.add(running);
            return running;
        });
        mSignInService = replace("mSignInService", SignInService.class, (proxy, method, args) ->
                method.getName().equals("isSigned") ? (Object) true : method.getName().equals("getSelectedAccount") ? mAccount : null);
    }

    @After
    public void tearDown() {
        for (int i = 0; i < mRunning.size(); i++) {
            mRunning.get(i).onComplete();
        }

        ReflectionHelpers.setField(mManager, "mItemService", mItemService);
        ReflectionHelpers.setField(mManager, "mSignInService", mSignInService);
        ReflectionHelpers.setField(mManager, "mContentService", mContentService);
        setHistoryState(GeneralData.HISTORY_AUTO);
    }

    @Test
    public void aResetIsSentAfterThePositionBefore() {
        mManager.updateHistory(video("a"), 360_000);
        reset("a");
        assertSent("a 360.0 %1");

        mRunning.get(0).onComplete();
        assertSent("a 360.0 %1", "a 3.0 %1");
    }

    /**
     * The one before failed: the reset is sent all the same. The reset failed: told, and the next goes on.
     */
    @Test
    public void afterAFailureToo() {
        mManager.updateHistory(video("a"), 360_000);
        reset("a");
        reset("b");
        mRunning.get(0).onError(new IllegalStateException());
        assertEquals(0, mErrors);
        mRunning.get(1).onError(new IllegalStateException());

        assertEquals(1, mErrors);
        assertSent("a 360.0 %1", "a 3.0 %1", "b 3.0 %1");
    }

    /**
     * Played again since the reset: its position is the last, and one of another video isn't dropped
     */
    @Test
    public void aPlayAfterTheResetIsTheLast() {
        reset("a");
        mManager.updateHistory(video("a"), 20_000);
        mManager.updateHistory(video("b"), 50_000);
        mManager.updateHistory(video("a"), 30_000);
        mRunning.get(0).onComplete();
        mRunning.get(1).onComplete();

        assertSent("a 3.0 %1", "b 50.0 %1", "a 30.0 %1");
    }

    /**
     * Without a reset one is dropped while another is sent, as before
     */
    @Test
    public void theOthersAsBefore() {
        mManager.updateHistory(video("a"), 20_000);
        mManager.updateHistory(video("a"), 30_000);
        mRunning.get(0).onComplete();

        assertSent("a 20.0 %1");
    }

    /**
     * Another account waits for the reset to be sent, the one waiting too
     */
    @Test
    public void anotherAccountWaitsForTheReset() {
        mManager.updateHistory(video("a"), 360_000);
        reset("a");
        mManager.runAfterHistoryUpdate(() -> mAccount = SECOND);

        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
        mRunning.get(0).onComplete();
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
        assertEquals(FIRST, mAccount);

        mRunning.get(1).onComplete();
        assertEquals(SECOND, mAccount);
        assertSent("a 360.0 %1", "a 3.0 %1");
    }

    /**
     * Given up on: the reset isn't sent as the other account
     */
    @Test
    public void notToAnotherAccount() {
        mManager.updateHistory(video("a"), 360_000);
        reset("a");
        mManager.runAfterHistoryUpdate(() -> mAccount = SECOND);
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS);
        assertEquals(SECOND, mAccount);

        mRunning.get(0).onComplete();

        assertSent("a 360.0 %1");
    }

    /**
     * Paused or turned off meanwhile: neither a reset nor a position waiting is sent, on again before their turn or not, and another
     * account doesn't wait for them
     */
    @Test
    public void notOnceTheHistoryIsPaused() {
        for (int state : new int[] {GeneralData.HISTORY_PAUSED, GeneralData.HISTORY_DISABLED}) {
            for (boolean isOnAgain : new boolean[] {false, true}) {
                for (boolean isReset : new boolean[] {false, true}) {
                    mSent.clear();
                    mRunning.clear();
                    mAccount = FIRST;

                    if (isReset) {
                        mManager.updateHistory(video("a"), 360_000);
                        reset("a");
                    } else {
                        reset("a");
                        mManager.updateHistory(video("a"), 360_000);
                    }

                    mManager.runAfterHistoryUpdate(() -> mAccount = SECOND);
                    mManager.applyHistoryState(RuntimeEnvironment.getApplication(), state);

                    if (isOnAgain) {
                        mManager.applyHistoryState(RuntimeEnvironment.getApplication(), GeneralData.HISTORY_AUTO);
                    }

                    mRunning.get(0).onComplete();

                    assertSent(isReset ? "a 360.0 %1" : "a 3.0 %1");
                    assertEquals(SECOND, mAccount);
                    setHistoryState(GeneralData.HISTORY_AUTO);
                }
            }
        }
    }

    /**
     * Paused by the storage sync: not picked here. After a failure too.
     */
    @Test
    public void notOnceTheHistoryIsPausedElsewhere() {
        mManager.updateHistory(video("a"), 360_000);
        reset("a");
        setHistoryState(GeneralData.HISTORY_PAUSED);
        mRunning.get(0).onError(new IllegalStateException());

        assertSent("a 360.0 %1");
    }

    /**
     * Signed out meanwhile
     */
    @Test
    public void notSignedOut() {
        mManager.updateHistory(video("a"), 360_000);
        reset("a");
        mAccount = null;
        mRunning.get(0).onComplete();

        assertSent("a 360.0 %1");
    }

    /**
     * Each one in time, but all of them too long: another account waits for 4 s at most
     */
    @Test
    public void anotherAccountWaitsNoLongerThanForAll() {
        reset("a");

        for (String videoId : new String[] {"b", "c", "d", "e"}) {
            reset(videoId);
        }

        mManager.runAfterHistoryUpdate(() -> mAccount = SECOND);

        for (int i = 0; i < 3; i++) {
            ShadowLooper.idleMainLooper(1_200, TimeUnit.MILLISECONDS);
            mRunning.get(i).onComplete();
        }

        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS);
        assertEquals(FIRST, mAccount);
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS);
        assertEquals(SECOND, mAccount);

        // The one after isn't the other account's
        mRunning.get(3).onComplete();
        assertEquals(4, mSent.size());
    }

    private static void setHistoryState(int state) {
        GeneralData.instance(RuntimeEnvironment.getApplication()).setHistoryState(state);
    }

    private void reset(String videoId) {
        mManager.resetHistoryPosition(RuntimeEnvironment.getApplication(), video(videoId), error -> mErrors++);
    }

    private void assertSent(String... sent) {
        for (int i = 0; i < sent.length; i++) {
            sent[i] = sent[i].replace("%1", FIRST.getName());
        }

        assertEquals(Arrays.asList(sent), mSent);
    }

    private static Account account(String name) {
        return (Account) Proxy.newProxyInstance(Account.class.getClassLoader(), new Class<?>[]{Account.class}, (proxy, method, args) ->
                method.getName().equals("equals") ? (Object) (proxy == args[0]) : method.getReturnType() == String.class ? name
                        : method.getName().equals("hashCode") ? (Object) name.hashCode() : method.getReturnType() == boolean.class ? (Object) false
                        : method.getReturnType() == int.class ? (Object) 0 : null);
    }

    private static Video video(String videoId) {
        Video video = new Video();
        video.videoId = videoId;
        return video;
    }

    private Object replace(String name, Class<?> type, InvocationHandler handler) {
        Object previous = ReflectionHelpers.getField(mManager, name);
        ReflectionHelpers.setField(mManager, name, Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
        return previous;
    }
}
