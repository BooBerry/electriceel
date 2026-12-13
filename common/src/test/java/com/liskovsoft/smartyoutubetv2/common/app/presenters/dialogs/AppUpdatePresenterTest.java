package com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs;

import android.app.Activity;
import android.content.Context;

import com.liskovsoft.appupdatechecker2.AppUpdateChecker;
import com.liskovsoft.appupdatechecker2.AppUpdateCheckerListener;
import com.liskovsoft.appupdatechecker2.UpdateCheckException;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlayerFailureLog;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.UpdateErrors;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;

import java.io.File;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.Collections;
import java.time.Duration;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class AppUpdatePresenterTest {
    @Rule
    public TemporaryFolder mFolder = new TemporaryFolder();
    private Activity mActivity;
    private CountingPresenter mPresenter;

    @Before
    public void setUp() {
        PlayerFailureLog.useForTesting(mFolder.getRoot());
        mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        mPresenter = new CountingPresenter(mActivity);
    }

    @After
    public void tearDown() {
        // Its retries and its network listener (see NetworkReturn), which are static
        mPresenter.stopForceCheck();
        AppUpdatePresenter.unhold();
        PlayerFailureLog.useForTesting(null);
    }

    /**
     * Failing: tried again after 10 s and after 20 s more, then the error is shown
     */
    @Test
    public void forcedCheck_retriedTwice_thenError() {
        mPresenter.start(true);
        fail();

        idle(9_999);
        assertEquals(1, mPresenter.mChecks);
        idle(1);
        assertEquals(2, mPresenter.mChecks);
        fail();

        idle(19_999);
        assertEquals(2, mPresenter.mChecks);
        idle(1);
        assertEquals(3, mPresenter.mChecks);
        assertNull(ShadowToast.getTextOfLatestToast());
        // As the checker fails it: the manifest's URL tried, and why
        mPresenter.onUpdateError(new UpdateCheckException(UpdateCheckException.STAGE_MANIFEST, "can't download the manifest",
                Collections.singletonList(new UpdateCheckException.Try("https://github.com/cygnusx-1-org/electriceel/releases/manifest.json",
                        5_000, -1, null, -1, null, new UnknownHostException("github.com"))), null));

        idle(60_000);
        assertEquals(3, mPresenter.mChecks);
        // Why, and the server's host: "Update error: try again later" said neither
        assertEquals("Update error: name not resolved (github.com), try again later", ShadowToast.getTextOfLatestToast());
    }

    /**
     * A downloaded apk of another package (a test build's update) is a failure, not a check that never ends
     */
    @Test
    public void forcedCheck_rejectedApk_retried() {
        mPresenter.start(true);
        new AppUpdateChecker(mActivity, mPresenter).onApkDownloaded(new File(mActivity.getCacheDir(), "update.apk").getPath());

        idle(10_000);
        assertEquals(2, mPresenter.mChecks);
    }

    /**
     * Up to date on a retry: said so, no more retries
     */
    @Test
    public void forcedCheck_latestVersionOnRetry_noMoreRetries() {
        mPresenter.start(true);
        fail();
        idle(10_000);

        mPresenter.onUpdateError(new IllegalStateException(AppUpdateCheckerListener.LATEST_VERSION));

        idle(60_000);
        assertEquals(2, mPresenter.mChecks);
        assertEquals("You're using the latest version", ShadowToast.getTextOfLatestToast());
    }

    /**
     * Pressed again while waiting to retry: the running check goes on, not a second one
     */
    @Test
    public void forcedCheck_pressedAgainWhileWaiting_ignored() {
        mPresenter.start(true);
        fail();

        mPresenter.start(true);
        mPresenter.start(false);
        assertEquals(1, mPresenter.mChecks);

        idle(10_000);
        assertEquals(2, mPresenter.mChecks);
    }

    /**
     * The app finished while waiting to retry: no retry, no message
     */
    @Test
    public void forcedCheck_appFinishedWhileWaiting_noRetry() {
        mPresenter.start(true);
        fail();
        mPresenter.stopForceCheck(); // by unhold()

        idle(60_000);
        assertEquals(1, mPresenter.mChecks);
        assertNull(ShadowToast.getTextOfLatestToast());
    }

    /**
     * Each failed attempt is recorded for Submit data, with the wait before the next; the last, the one the user is told of, without
     */
    @Test
    public void forcedCheck_eachFailureRecorded() throws Exception {
        mPresenter.start(true);
        fail();
        idle(10_000);
        fail();
        idle(20_000);
        fail();

        List<JSONObject> failures = PlayerFailureLog.instance(mActivity).readAll();

        // The same error again within a minute: the first and the last, the one between counted (see PlayerFailureLog)
        assertEquals(2, failures.size());
        JSONObject first = failures.get(0);
        assertEquals(UpdateErrors.KIND_UPDATE_ERROR, first.getString("kind"));
        assertEquals(UpdateErrors.TRIGGER_MANUAL, first.getJSONObject("details").getString("trigger"));
        assertEquals(1, first.getJSONObject("details").getInt("attempt"));
        assertEquals(10_000, first.getJSONObject("details").getLong("retryInMs"));
        JSONObject last = failures.get(1);
        assertEquals(3, last.getJSONObject("details").getInt("attempt"));
        assertFalse(last.getJSONObject("details").has("retryInMs"));
        assertEquals(1, last.getInt("repeats"));
    }

    /**
     * The check at startup, which says nothing to the user: recorded too, a skipped one not
     */
    @Test
    public void startupCheck_failureRecorded() throws Exception {
        mPresenter.onUpdateError(new IllegalStateException(AppUpdateCheckerListener.UPDATE_CHECK_DISABLED));
        mPresenter.onUpdateError(new UnknownHostException("github.com"));

        List<JSONObject> failures = PlayerFailureLog.instance(mActivity).readAll();

        assertEquals(1, failures.size());
        assertEquals(UpdateErrors.TRIGGER_STARTUP, failures.get(0).getJSONObject("details").getString("trigger"));
        assertEquals(1, failures.get(0).getJSONObject("details").getInt("attempt"));
        assertNull(ShadowToast.getTextOfLatestToast());
    }

    /**
     * 5CA221GC #1, W89EXT2C #1: the check at startup ran before the network reached the internet, and nothing checked again till the
     * next start. Tried once more 5 minutes later (or as soon as the network comes back), recorded with that wait; its retry's failure
     * isn't tried again.
     */
    @Test
    public void startupCheck_failedRetriedOnce() throws Exception {
        mPresenter.start(false);
        assertEquals(1, mPresenter.mStartupChecks);
        fail();

        idle(AppUpdatePresenter.STARTUP_RETRY_MS - 1);
        assertEquals(1, mPresenter.mStartupChecks);
        idle(1);
        assertEquals(2, mPresenter.mStartupChecks);
        mPresenter.onUpdateError(new SocketTimeoutException("timeout"));

        idle(2 * AppUpdatePresenter.STARTUP_RETRY_MS);
        assertEquals(2, mPresenter.mStartupChecks);
        assertEquals(0, mPresenter.mChecks);
        assertNull(ShadowToast.getTextOfLatestToast());

        List<JSONObject> failures = PlayerFailureLog.instance(mActivity).readAll();
        assertEquals(2, failures.size());
        JSONObject first = failures.get(0).getJSONObject("details");
        assertEquals(1, first.getInt("attempt"));
        assertEquals(AppUpdatePresenter.STARTUP_RETRY_MS, first.getLong("retryInMs"));
        JSONObject retry = failures.get(1).getJSONObject("details");
        assertEquals(UpdateErrors.TRIGGER_STARTUP, retry.getString("trigger"));
        assertEquals(2, retry.getInt("attempt"));
        assertFalse(retry.has("retryInMs"));
    }

    /**
     * Up to date at startup, or the check skipped: not tried again
     */
    @Test
    public void startupCheck_upToDateNotRetried() {
        mPresenter.start(false);
        mPresenter.onUpdateError(new IllegalStateException(AppUpdateCheckerListener.LATEST_VERSION));

        idle(2 * AppUpdatePresenter.STARTUP_RETRY_MS);
        assertEquals(1, mPresenter.mStartupChecks);
    }

    /**
     * The app finished while the startup's retry waits: not tried
     */
    @Test
    public void startupCheck_appFinishedBeforeTheRetry_noRetry() {
        mPresenter.start(false);
        fail();
        mPresenter.stopForceCheck(); // by unhold()

        idle(2 * AppUpdatePresenter.STARTUP_RETRY_MS);
        assertEquals(1, mPresenter.mStartupChecks);
    }

    /**
     * Up to date isn't a failure
     */
    @Test
    public void forcedCheck_latestVersionNotRecorded() {
        mPresenter.start(true);
        mPresenter.onUpdateError(new IllegalStateException(AppUpdateCheckerListener.LATEST_VERSION));

        assertTrue(PlayerFailureLog.instance(mActivity).readAll().isEmpty());
    }

    private void fail() {
        mPresenter.onUpdateError(new UnknownHostException("github.com"));
    }

    private static void idle(long ms) {
        ShadowLooper.shadowMainLooper().idleFor(Duration.ofMillis(ms));
    }

    private static class CountingPresenter extends AppUpdatePresenter {
        private int mChecks;
        private int mStartupChecks;

        CountingPresenter(Context context) {
            super(context);
        }

        @Override
        void forceCheck() {
            mChecks++;
        }

        @Override
        void startupCheck() {
            mStartupChecks++;
        }
    }
}
