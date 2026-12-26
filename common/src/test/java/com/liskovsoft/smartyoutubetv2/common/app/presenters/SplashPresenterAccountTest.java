package com.liskovsoft.smartyoutubetv2.common.app.presenters;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;

import com.liskovsoft.googlecommon.service.oauth.YouTubeAccount;
import com.liskovsoft.leanbackassistant.utils.AppUtil;
import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.sharedutils.helpers.GlobalConstants;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService.State;
import com.liskovsoft.smartyoutubetv2.common.app.views.SplashView;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.service.YouTubeSignInService;
import com.liskovsoft.youtubeapi.service.internal.YouTubeAccountManager;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * electriceel #260: what's opened from a home screen channel is opened as the channel's account, not as the one selected in the app
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SplashPresenterAccountTest {
    private static final String VIDEO_ID = "dQw4w9WgXcQ";
    private final Account mFirst = account(1, "First", true);
    private final Account mSecond = account(2, "Second", false);
    /**
     * The intents opened, each with the account and its saved place of the video by then
     */
    private final List<String> mOpened = new ArrayList<>();
    private SplashPresenter mPresenter;
    private SplashActivity mView;

    @Before
    public void setUp() throws Exception {
        GlobalPreferences.instance(RuntimeEnvironment.getApplication());
        // Another test's may still run: the clock stands still, so it isn't given up on (see MediaServiceManager#runAfterHistoryUpdate)
        ReflectionHelpers.setField(MediaServiceManager.instance(), "mHistoryAction", null);
        YouTubeAccountManager.instance(YouTubeSignInService.instance()).syncStorage(null); // done: YouTube isn't asked for the accounts
        getAccounts().clear();
        getAccounts().add(mFirst);
        getAccounts().add(mSecond);

        savePosition(null, 10_000);
        savePosition(mSecond, 120_000);
        savePosition(mFirst, 60_000); // selected

        // The intents are recorded instead of opened
        Class<?> processor = Class.forName(SplashPresenter.class.getName() + "$IntentProcessor");
        Object recorder = Proxy.newProxyInstance(processor.getClassLoader(), new Class<?>[]{processor}, (proxy, method, args) -> {
            State state = getStateService().getByVideoId(VIDEO_ID);
            Account selected = MediaServiceManager.instance().getSelectedAccount();
            mOpened.add(((Intent) args[0]).getDataString() + " " + (selected != null ? selected.getName() : null) + " " + state.positionMs);
            return true;
        });

        SplashPresenter.unhold();
        mView = Robolectric.buildActivity(SplashActivity.class).setup().get();
        mPresenter = SplashPresenter.instance(mView);
        ReflectionHelpers.setStaticField(SplashPresenter.class, "sRunOnce", true);
        ReflectionHelpers.setField(mPresenter, "mRunPerInstance", true);
        ReflectionHelpers.<List<Object>>getField(mPresenter, "mIntentChain").add(recorder);
        mPresenter.setView(mView);
    }

    @After
    public void tearDown() {
        GeneralData.instance(RuntimeEnvironment.getApplication()).setMasterPassword(null);
        ShadowLooper.idleMainLooper(); // it's written, or the next test is asked for the password
        SplashPresenter.unhold();
        getAccounts().clear();
        AppPrefs.instance(RuntimeEnvironment.getApplication()).onAccountChanged(null);
        getStateService().clear();
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    /**
     * With the settings and the saved places of the account, not of the one before
     */
    @Test
    public void aCardIsOpenedAsItsAccount() throws Exception {
        open(card("Second", "a"));

        assertEquals("waits for the account", Collections.emptyList(), mOpened);
        waitForOpened(1);

        assertEquals(Arrays.asList("https://example.com/a Second 120000"), mOpened);
        assertEquals("stays selected", mSecond, MediaServiceManager.instance().getSelectedAccount());
        assertNoWait();
    }

    @Test
    public void aCardOfTheSelectedAccountIsOpenedAtOnce() {
        open(card("First", "a"));

        assertEquals(Arrays.asList("https://example.com/a First 60000"), mOpened);
    }

    @Test
    public void aCardOfTheSignedOutRowIsOpenedSignedOut() throws Exception {
        open(card("anonymous", "a"));
        waitForOpened(1);

        assertEquals(Arrays.asList("https://example.com/a null 10000"), mOpened);
    }

    /**
     * Its row stays on the home screen till it's updated
     */
    @Test
    public void aCardOfAnAccountSignedOutOfIsOpenedAsTheSelectedOne() {
        open(card("Third", "a"));

        assertEquals(Arrays.asList("https://example.com/a First 60000"), mOpened);
    }

    @Test
    public void anotherAppsLinkDoesNotSelectAnAccount() {
        open(card("Second", "a").putExtra(GlobalConstants.ATV_INTENT, false));

        assertEquals(Arrays.asList("https://example.com/a First 60000"), mOpened);
    }

    /**
     * Another card opened while the first one waits: the last one is opened, as its own account
     */
    @Test
    public void theLastCardIsOpenedAsItsOwnAccount() throws Exception {
        open(card("Second", "a"));
        open(card("First", "b"));
        waitForOpened(1);
        ShadowLooper.idleMainLooper();

        assertEquals(Arrays.asList("https://example.com/b First 60000"), mOpened);
        assertNoWait();
    }

    /**
     * Opened again after it was: the account may be another one by then
     */
    @Test
    public void theNextCardSelectsItsAccountToo() throws Exception {
        open(card("Second", "a"));
        waitForOpened(1);
        open(card("First", "b"));
        waitForOpened(2);

        assertEquals(Arrays.asList("https://example.com/a Second 120000", "https://example.com/b First 60000"), mOpened);
    }

    @Test
    public void noAccountIsSelectedBeforeTheMasterPassword() {
        GeneralData.instance(RuntimeEnvironment.getApplication()).setMasterPassword("1234");

        open(card("Second", "a"));
        ShadowLooper.idleMainLooper();

        assertEquals(mFirst, MediaServiceManager.instance().getSelectedAccount());
        assertEquals(Collections.emptyList(), mOpened);
    }

    private void open(Intent intent) {
        mView.mNewIntent = intent;
        mPresenter.onViewInitialized();
    }

    /**
     * The app takes the account selected a moment later, by way of another thread
     */
    private void waitForOpened(int size) throws InterruptedException {
        long deadlineMs = System.currentTimeMillis() + 5_000;

        while (mOpened.size() < size && System.currentTimeMillis() < deadlineMs) {
            ShadowLooper.shadowMainLooper().idle(); // not the timeouts: the clock stands still
            Thread.sleep(5);
        }

        assertEquals(mOpened.toString(), size, mOpened.size());
    }

    private void assertNoWait() {
        assertEquals(false, ReflectionHelpers.<Boolean>getField(mPresenter, "mIsPerViewTasksPending"));
        assertNull(ReflectionHelpers.getField(mPresenter, "mWasTopViewVisible"));
    }

    private static Intent card(String accountId, String path) {
        return new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/" + path))
                .putExtra(GlobalConstants.ATV_INTENT, true)
                .putExtra(AppUtil.ATV_ACCOUNT_ID, accountId);
    }

    private static void savePosition(Account account, long positionMs) throws InterruptedException {
        AppPrefs.instance(RuntimeEnvironment.getApplication()).onAccountChanged(account);
        Video video = new Video();
        video.videoId = VIDEO_ID;
        getStateService().clear();
        getStateService().save(new State(video, positionMs, 600_000));
        getStateService().persistNow();
        ShadowLooper.idleMainLooper();
    }

    private static List<Account> getAccounts() {
        return YouTubeSignInService.instance().getAccounts();
    }

    /**
     * Without its token once it's made: nothing is asked of YouTube. Told apart by the page.
     */
    private static Account account(int id, String name, boolean isSelected) {
        YouTubeAccount account = YouTubeAccount.from(
                Helpers.mergeData(id, name, null, isSelected, "token", null, true, "page" + id, null, name));
        account.setRefreshToken(null);

        return account;
    }

    private static VideoStateService getStateService() {
        return VideoStateService.instance(RuntimeEnvironment.getApplication());
    }

    public static class SplashActivity extends Activity implements SplashView {
        private Intent mNewIntent;

        @Override
        public Intent getNewIntent() {
            return mNewIntent;
        }

        @Override
        public void finishView() {
            // Stays, for the next intent
        }
    }
}
