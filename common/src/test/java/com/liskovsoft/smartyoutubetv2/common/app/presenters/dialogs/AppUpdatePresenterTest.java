package com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.text.format.Formatter;

import com.liskovsoft.appupdatechecker2.AppUpdateChecker;
import com.liskovsoft.appupdatechecker2.AppUpdateCheckerListener;
import com.liskovsoft.appupdatechecker2.InstallSpace;
import com.liskovsoft.appupdatechecker2.NotEnoughSpaceException;
import com.liskovsoft.appupdatechecker2.UpdateCheckException;
import com.liskovsoft.smartyoutubetv2.common.R;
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
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.shadows.ShadowToast;

import java.io.File;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.Collections;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class AppUpdatePresenterTest {
    private static final long MIB = 1024 * 1024;
    /**
     * The 32.80.9.5 armeabi-v7a apk, and the /data of Android_TV_11 it was measured on (see InstallSpace)
     */
    private static final long APK = 43_095_571;
    private static final long DATA = 6_240_665_600L;
    @Rule
    public TemporaryFolder mFolder = new TemporaryFolder();
    /**
     * Two screens of the app, as the presenter is told of them (see AppUpdatePresenter#onScreenShown)
     */
    private final Object mScreen = new Object();
    private final Object mOtherScreen = new Object();
    private Activity mActivity;
    private CountingPresenter mPresenter;

    @Before
    public void setUp() {
        PlayerFailureLog.useForTesting(mFolder.getRoot());
        mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        mPresenter = new CountingPresenter(mActivity);
        // The one the screens tell
        AppUpdatePresenter.useForTesting(mPresenter);
    }

    @After
    public void tearDown() {
        // Its retries and its network listener (see NetworkReturn), which are static
        mPresenter.stopForceCheck();
        AppUpdatePresenter.unhold();
        AppUpdatePresenter.onScreenHidden(mScreen);
        AppUpdatePresenter.onScreenHidden(mOtherScreen);
        PlayerFailureLog.useForTesting(null);
        InstallSpace.useForTesting(null);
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

    /**
     * The apk's download refused, no room for it: not tried again (it would be the same), and the user is told what's free and
     * what's needed, not "Update error"
     */
    @Test
    public void forcedCheck_notEnoughSpace_notRetried_userTold() throws Exception {
        mPresenter.start(true);
        InstallSpace space = shortSpace();
        mPresenter.onUpdateError(notEnoughSpaceToDownload(space));

        idle(60_000);
        assertEquals(1, mPresenter.mChecks);
        assertEquals(notEnoughSpaceMessage(space), ShadowToast.getTextOfLatestToast());

        List<JSONObject> failures = PlayerFailureLog.instance(mActivity).readAll();
        assertEquals(1, failures.size());
        JSONObject details = failures.get(0).getJSONObject("details");
        assertFalse(details.has("retryInMs"));
        assertEquals(APK, details.getJSONObject("space").getLong("apkBytes"));
    }

    /**
     * At startup too: the update isn't downloaded, so it's never offered, and nothing else would say why
     */
    @Test
    public void startupCheck_notEnoughSpace_notRetried_userTold() {
        mPresenter.start(false);
        InstallSpace space = shortSpace();
        mPresenter.onUpdateError(notEnoughSpaceToDownload(space));

        idle(2 * AppUpdatePresenter.STARTUP_RETRY_MS);
        assertEquals(1, mPresenter.mStartupChecks);
        assertEquals(notEnoughSpaceMessage(space), ShadowToast.getTextOfLatestToast());
    }

    /**
     * SmartTube #6654: Install update with 37 MB free. The installer isn't asked (it would say "App not installed"), the user is told
     * why, and it's recorded with the storage's numbers.
     */
    @Test
    public void install_notEnoughSpace_refused_userTold() throws Exception {
        InstallSpace space = shortSpace();
        mPresenter.onInstallSpace(space, "32.97", Collections.singletonList("New"));

        assertEquals(0, mPresenter.mInstalls);
        assertEquals(notEnoughSpaceMessage(space), ShadowToast.getTextOfLatestToast());

        List<JSONObject> failures = PlayerFailureLog.instance(mActivity).readAll();
        assertEquals(1, failures.size());
        JSONObject details = failures.get(0).getJSONObject("details");
        assertEquals(UpdateErrors.TRIGGER_INSTALL, details.getString("trigger"));
        assertEquals(UpdateCheckException.STAGE_INSTALL, details.getString("stage"));
        assertEquals("32.97", details.getString("version"));
        JSONObject spaceDetail = details.getJSONObject("space");
        assertEquals(37 * MIB, spaceDetail.getLong("freeBytes"));
        assertEquals(0, spaceDetail.getLong("allocatableBytes"));
        assertEquals(space.getNeededBytes(), spaceDetail.getLong("neededBytes"));
        assertEquals(2, spaceDetail.getInt("copies"));
        assertEquals(DATA, spaceDetail.getLong("totalBytes"));
    }

    /**
     * Room for it, or the storage can't be read: installed, as before, and nothing recorded
     */
    @Test
    public void install_roomOrUnknown_installed() {
        mPresenter.onInstallSpace(null, "32.97", Collections.singletonList("New"));
        InstallSpace.useForTesting(new InstallSpace.Disk(1024 * MIB, DATA, 1024 * MIB - 300 * MIB));
        mPresenter.onInstallSpace(InstallSpace.forInstall(mActivity, APK, 0), "32.97", Collections.singletonList("New"));

        assertEquals(2, mPresenter.mInstalls);
        assertNull(ShadowToast.getTextOfLatestToast());
        assertTrue(PlayerFailureLog.instance(mActivity).readAll().isEmpty());
    }

    /**
     * The storage service is asked off the main thread (G1VTVZX2: its calls on the main thread were ANRs), the answer acted on on it
     */
    @Test
    public void install_asksTheStorageOffTheMainThread() throws Exception {
        mPresenter.mSpace = shortSpace();
        mPresenter.install("32.97", Collections.singletonList("New"));
        long endMs = System.currentTimeMillis() + 10_000;

        while (ShadowToast.getTextOfLatestToast() == null && System.currentTimeMillis() < endMs) {
            ShadowLooper.idleMainLooper();
            Thread.sleep(10);
        }

        assertNotNull(mPresenter.mSpaceThread);
        assertNotSame(Looper.getMainLooper().getThread(), mPresenter.mSpaceThread);
        assertEquals(notEnoughSpaceMessage(mPresenter.mSpace), ShadowToast.getTextOfLatestToast());
        assertEquals(0, mPresenter.mInstalls);
    }

    /**
     * Install update with the apk gone (Android cleared it from the cache on the onn 4K Pro, 2026-12-14, and the installer said
     * "There was a problem parsing the package"): not given to the installer, downloaded again by the user's check, and installed as
     * it's back, not offered again
     */
    @Test
    public void install_apkGone_downloadedAgain_thenInstalled() throws Exception {
        mPresenter.mHasApk = false;
        mPresenter.install("32.97", Collections.singletonList("New"));

        await(() -> mPresenter.mChecks == 1);
        assertEquals(mActivity.getString(R.string.update_downloading), ShadowToast.getTextOfLatestToast());
        assertEquals(0, mPresenter.mInstalls);

        mPresenter.mHasApk = true;
        mPresenter.onUpdateFound("32.97", Collections.singletonList("New"), null, "/data/update.apk");

        await(() -> mPresenter.mInstalls == 1);
        assertEquals(1, mPresenter.mChecks);
    }

    /**
     * Gone again right after its download: the installer is asked, as before, not another download in a loop
     */
    @Test
    public void install_apkGoneAgainAfterItsDownload_installerAsked() throws Exception {
        mPresenter.mHasApk = false;
        mPresenter.install("32.97", Collections.singletonList("New"));
        await(() -> mPresenter.mChecks == 1);

        mPresenter.onUpdateFound("32.97", Collections.singletonList("New"), null, "/data/update.apk");

        await(() -> mPresenter.mInstalls == 1);
        assertEquals(1, mPresenter.mChecks);
    }

    /**
     * Its download again found the app up to date: the user is told as for any check, nothing installed, and Install update works
     * as before after it
     */
    @Test
    public void install_apkGone_checkEnded_installWorksAfter() throws Exception {
        mPresenter.mHasApk = false;
        mPresenter.install("32.97", Collections.singletonList("New"));
        await(() -> mPresenter.mChecks == 1);

        mPresenter.onUpdateError(new IllegalStateException(AppUpdateCheckerListener.LATEST_VERSION));
        assertEquals("You're using the latest version", ShadowToast.getTextOfLatestToast());
        assertEquals(0, mPresenter.mInstalls);

        mPresenter.mHasApk = true;
        mPresenter.install("32.97", Collections.singletonList("New"));

        await(() -> mPresenter.mInstalls == 1);
        assertEquals(1, mPresenter.mChecks);
    }

    /**
     * A TV left on the app for hours, never started again (the check at startup was the only one of the app's own): checked again
     * each hour after the last check
     */
    @Test
    public void periodicCheck_screenShown_checkedEachHour() {
        startShownAndUpToDate();

        idle(AppUpdatePresenter.CHECK_PERIOD_MS - 1);
        assertEquals(1, mPresenter.mStartupChecks);
        idle(1);
        assertEquals(2, mPresenter.mStartupChecks);
        upToDate();

        idle(AppUpdatePresenter.CHECK_PERIOD_MS);
        assertEquals(3, mPresenter.mStartupChecks);
        // The app's own: nothing said
        assertEquals(0, mPresenter.mChecks);
        assertNull(ShadowToast.getTextOfLatestToast());
    }

    /**
     * No screen shown (the app in the background): not checked. Checked 20 s after a screen comes back, then an hour after that.
     */
    @Test
    public void periodicCheck_hidden_notChecked_thenCheckedAsAScreenComesBack() {
        startShownAndUpToDate();
        AppUpdatePresenter.onScreenHidden(mScreen);

        idle(3 * AppUpdatePresenter.CHECK_PERIOD_MS);
        assertEquals(1, mPresenter.mStartupChecks);

        AppUpdatePresenter.onScreenShown(mScreen);
        idle(AppUpdatePresenter.SCREEN_BACK_DELAY_MS - 1);
        assertEquals(1, mPresenter.mStartupChecks);
        idle(1);
        assertEquals(2, mPresenter.mStartupChecks);
        upToDate();

        idle(AppUpdatePresenter.CHECK_PERIOD_MS - 1);
        assertEquals(2, mPresenter.mStartupChecks);
        idle(1);
        assertEquals(3, mPresenter.mStartupChecks);
    }

    /**
     * A TV that sleeps with the app on its screen and wakes with it: the timer's clock stopped with the TV, so the timer hasn't
     * fired, and it's checked 20 s after the screen is back all the same
     */
    @Test
    public void periodicCheck_tvSlept_checkedAsItWakes() {
        startShownAndUpToDate();
        AppUpdatePresenter.onScreenHidden(mScreen);
        ShadowSystemClock.simulateDeepSleep(Duration.ofHours(8));
        idle(0);
        assertEquals(1, mPresenter.mStartupChecks);

        AppUpdatePresenter.onScreenShown(mScreen);
        idle(AppUpdatePresenter.SCREEN_BACK_DELAY_MS - 1);
        assertEquals(1, mPresenter.mStartupChecks);
        idle(1);
        assertEquals(2, mPresenter.mStartupChecks);
    }

    /**
     * Asleep for a part of the hour: checked an hour after the last check, not later by the time it slept
     */
    @Test
    public void periodicCheck_tvSleptAPartOfTheHour_checkedOnTheHour() {
        startShownAndUpToDate();
        idle(10 * 60_000);
        AppUpdatePresenter.onScreenHidden(mScreen);
        ShadowSystemClock.simulateDeepSleep(Duration.ofMinutes(30));
        AppUpdatePresenter.onScreenShown(mScreen);

        idle(20 * 60_000 - 1);
        assertEquals(1, mPresenter.mStartupChecks);
        idle(1);
        assertEquals(2, mPresenter.mStartupChecks);
    }

    /**
     * A screen back before the hour is over: not checked for it
     */
    @Test
    public void screenBack_hourNotOver_notChecked() {
        startShownAndUpToDate();
        AppUpdatePresenter.onScreenHidden(mScreen);
        idle(AppUpdatePresenter.CHECK_PERIOD_MS / 2);

        AppUpdatePresenter.onScreenShown(mScreen);
        idle(AppUpdatePresenter.SCREEN_BACK_DELAY_MS);
        assertEquals(1, mPresenter.mStartupChecks);

        // On the hour
        idle(AppUpdatePresenter.CHECK_PERIOD_MS / 2 - AppUpdatePresenter.SCREEN_BACK_DELAY_MS);
        assertEquals(2, mPresenter.mStartupChecks);
    }

    /**
     * The app started again with the hour over, which shows a screen too: the start's own check, 10 s after it, is the only one
     */
    @Test
    public void screenBack_appStartedAgain_checkedOnce() {
        startShownAndUpToDate();
        AppUpdatePresenter.onScreenHidden(mScreen);
        idle(2 * AppUpdatePresenter.CHECK_PERIOD_MS);

        AppUpdatePresenter.onScreenShown(mScreen);
        idle(10_000);
        mPresenter.start(false); // by SplashPresenter
        assertEquals(2, mPresenter.mStartupChecks);
        upToDate();

        idle(AppUpdatePresenter.SCREEN_BACK_DELAY_MS);
        assertEquals(2, mPresenter.mStartupChecks);
    }

    /**
     * A move to another screen while the check of a screen that came back waits: not put off
     */
    @Test
    public void screenBack_anotherScreenShownMeanwhile_notPutOff() {
        startShownAndUpToDate();
        AppUpdatePresenter.onScreenHidden(mScreen);
        idle(2 * AppUpdatePresenter.CHECK_PERIOD_MS);

        AppUpdatePresenter.onScreenShown(mScreen);
        idle(AppUpdatePresenter.SCREEN_BACK_DELAY_MS - 1_000);
        AppUpdatePresenter.onScreenHidden(mScreen);
        AppUpdatePresenter.onScreenShown(mOtherScreen);

        idle(999);
        assertEquals(1, mPresenter.mStartupChecks);
        idle(1);
        assertEquals(2, mPresenter.mStartupChecks);
    }

    /**
     * The next screen shown before the one before it is hidden: a screen is still shown
     */
    @Test
    public void periodicCheck_nextScreenShownBeforeTheOtherIsHidden_stillChecked() {
        startShownAndUpToDate();
        AppUpdatePresenter.onScreenShown(mOtherScreen);
        AppUpdatePresenter.onScreenHidden(mScreen);

        idle(AppUpdatePresenter.CHECK_PERIOD_MS);
        assertEquals(2, mPresenter.mStartupChecks);
    }

    /**
     * An hour after the user's check too
     */
    @Test
    public void periodicCheck_anHourAfterTheUsersCheck() {
        startShownAndUpToDate();
        idle(AppUpdatePresenter.CHECK_PERIOD_MS / 2);
        mPresenter.start(true);
        upToDate();

        idle(AppUpdatePresenter.CHECK_PERIOD_MS - 1);
        assertEquals(1, mPresenter.mStartupChecks);
        idle(1);
        assertEquals(2, mPresenter.mStartupChecks);
    }

    /**
     * An update found and shown: the timer checks no more (each check would download its apk again), nor a screen that comes back
     */
    @Test
    public void periodicCheck_updateShown_noMoreChecks() {
        startShownAndUpToDate();
        idle(AppUpdatePresenter.CHECK_PERIOD_MS);
        assertEquals(2, mPresenter.mStartupChecks);
        mPresenter.onUpdateFound("32.98", Collections.singletonList("New"), null, "/data/update.apk");
        assertEquals(1, mPresenter.mShowTries);

        idle(3 * AppUpdatePresenter.CHECK_PERIOD_MS);
        AppUpdatePresenter.onScreenHidden(mScreen);
        AppUpdatePresenter.onScreenShown(mScreen);
        idle(AppUpdatePresenter.SCREEN_BACK_DELAY_MS);

        assertEquals(2, mPresenter.mStartupChecks);
        assertEquals(1, mPresenter.mShowTries);
    }

    /**
     * Found and not shown (e.g. the dialog of the old notifications with the player in front): the timer shows it, with no check, till
     * it's shown
     */
    @Test
    public void periodicCheck_updateNotShown_shownByTheTimer_notCheckedAgain() {
        AppUpdatePresenter.onScreenShown(mScreen);
        mPresenter.start(false);
        mPresenter.mCanShow = false;
        mPresenter.onUpdateFound("32.98", Collections.singletonList("New"), null, "/data/update.apk");
        assertEquals(1, mPresenter.mShowTries);

        idle(AppUpdatePresenter.CHECK_PERIOD_MS);
        assertEquals(2, mPresenter.mShowTries);

        mPresenter.mCanShow = true;
        idle(AppUpdatePresenter.CHECK_PERIOD_MS);
        assertEquals(3, mPresenter.mShowTries);
        assertEquals("32.98", mPresenter.mShownVersion);

        idle(3 * AppUpdatePresenter.CHECK_PERIOD_MS);
        assertEquals(3, mPresenter.mShowTries);
        assertEquals(1, mPresenter.mStartupChecks);
    }

    /**
     * Up to date after an update was shown (e.g. a release taken back): the timer checks again
     */
    @Test
    public void periodicCheck_upToDateAfterAnUpdateWasShown_checkedAgain() {
        AppUpdatePresenter.onScreenShown(mScreen);
        mPresenter.start(false);
        mPresenter.onUpdateFound("32.98", Collections.singletonList("New"), null, "/data/update.apk");
        mPresenter.start(true);
        upToDate();

        idle(AppUpdatePresenter.CHECK_PERIOD_MS);
        assertEquals(2, mPresenter.mStartupChecks);
    }

    /**
     * Failing, e.g. the network of a TV just woken up not back yet: tried once more as the one at startup, and recorded as the timer's
     */
    @Test
    public void periodicCheck_failed_retriedOnce_recordedAsPeriodic() throws Exception {
        startShownAndUpToDate();
        idle(AppUpdatePresenter.CHECK_PERIOD_MS);
        assertEquals(2, mPresenter.mStartupChecks);
        fail();

        idle(AppUpdatePresenter.STARTUP_RETRY_MS - 1);
        assertEquals(2, mPresenter.mStartupChecks);
        idle(1);
        assertEquals(3, mPresenter.mStartupChecks);
        mPresenter.onUpdateError(new SocketTimeoutException("timeout"));

        idle(2 * AppUpdatePresenter.STARTUP_RETRY_MS);
        assertEquals(3, mPresenter.mStartupChecks);
        assertNull(ShadowToast.getTextOfLatestToast());

        List<JSONObject> failures = PlayerFailureLog.instance(mActivity).readAll();
        assertEquals(2, failures.size());
        JSONObject first = failures.get(0).getJSONObject("details");
        assertEquals(UpdateErrors.TRIGGER_PERIODIC, first.getString("trigger"));
        assertEquals(1, first.getInt("attempt"));
        assertEquals(AppUpdatePresenter.STARTUP_RETRY_MS, first.getLong("retryInMs"));
        JSONObject retry = failures.get(1).getJSONObject("details");
        assertEquals(UpdateErrors.TRIGGER_PERIODIC, retry.getString("trigger"));
        assertEquals(2, retry.getInt("attempt"));
        assertFalse(retry.has("retryInMs"));

        // The next one is an hour after the check that failed
        idle(AppUpdatePresenter.CHECK_PERIOD_MS - 3 * AppUpdatePresenter.STARTUP_RETRY_MS);
        assertEquals(4, mPresenter.mStartupChecks);
    }

    /**
     * No room for the update's apk: the user is told once, not by each of the timer's checks
     */
    @Test
    public void periodicCheck_notEnoughSpace_toldOnce() {
        startShownAndUpToDate();
        idle(AppUpdatePresenter.CHECK_PERIOD_MS);
        InstallSpace space = shortSpace();
        mPresenter.onUpdateError(notEnoughSpaceToDownload(space));
        assertEquals(notEnoughSpaceMessage(space), ShadowToast.getTextOfLatestToast());

        idle(3 * AppUpdatePresenter.CHECK_PERIOD_MS);
        assertEquals(2, mPresenter.mStartupChecks);
    }

    /**
     * The app finished: the timer checks no more
     */
    @Test
    public void periodicCheck_appFinished_noCheck() {
        startShownAndUpToDate();
        mPresenter.stopForceCheck(); // by unhold()

        idle(2 * AppUpdatePresenter.CHECK_PERIOD_MS);
        assertEquals(1, mPresenter.mStartupChecks);
    }

    /**
     * A screen shown, the check at startup made, and the app up to date
     */
    private void startShownAndUpToDate() {
        AppUpdatePresenter.onScreenShown(mScreen);
        mPresenter.start(false);
        assertEquals(1, mPresenter.mStartupChecks);
        upToDate();
    }

    private void upToDate() {
        mPresenter.onUpdateError(new IllegalStateException(AppUpdateCheckerListener.LATEST_VERSION));
    }

    /**
     * Until it holds, at most 10 s: the space is asked on another thread, the answer acted on on the main one
     */
    private static void await(BooleanSupplier condition) throws InterruptedException {
        long endMs = System.currentTimeMillis() + 10_000;

        while (!condition.getAsBoolean() && System.currentTimeMillis() < endMs) {
            ShadowLooper.idleMainLooper();
            Thread.sleep(10);
        }

        assertTrue(condition.getAsBoolean());
    }

    /**
     * 37 MiB free on the measured /data, all of it in the system's reserve: the system says 0 can be written
     */
    private InstallSpace shortSpace() {
        InstallSpace.useForTesting(new InstallSpace.Disk(37 * MIB, DATA, 0));
        InstallSpace space = InstallSpace.forInstall(mActivity, APK, 0);
        assertNotNull(space);
        assertTrue(space.isShort());

        return space;
    }

    /**
     * As AppDownloader fails it: the apk's try refused before its body was read
     */
    private static UpdateCheckException notEnoughSpaceToDownload(InstallSpace space) {
        return new UpdateCheckException(UpdateCheckException.STAGE_APK, "Not enough space for the update", Collections.singletonList(
                new UpdateCheckException.Try("https://github.com/cygnusx-1-org/electriceel/releases/download/32.97/app.apk", 50, 200,
                        "application/vnd.android.package-archive", -1, null, new NotEnoughSpaceException(space))), "32.97");
    }

    private String notEnoughSpaceMessage(InstallSpace space) {
        return mActivity.getString(R.string.update_not_enough_space, Formatter.formatShortFileSize(mActivity, space.getFreeBytes()),
                Formatter.formatShortFileSize(mActivity, space.getNeededBytes()));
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
        private int mInstalls;
        private InstallSpace mSpace;
        private volatile Thread mSpaceThread;
        private volatile boolean mHasApk = true;
        /**
         * The found updates the app's own checks tried to show, whether they can be, and the last one shown
         */
        private int mShowTries;
        private boolean mCanShow = true;
        private String mShownVersion;

        CountingPresenter(Context context) {
            super(context);
        }

        @Override
        boolean hasApk() {
            return mHasApk;
        }

        @Override
        InstallSpace getInstallSpace() {
            mSpaceThread = Thread.currentThread();
            return mSpace;
        }

        @Override
        void installUpdate() {
            mInstalls++;
        }

        @Override
        void forceCheck() {
            mChecks++;
        }

        @Override
        void startupCheck() {
            mStartupChecks++;
        }

        @Override
        boolean showFoundUpdate(String versionName, List<String> changelog, Map<String, List<String>> changelogByVersion, String apkPath) {
            mShowTries++;

            if (mCanShow) {
                mShownVersion = versionName;
            }

            return mCanShow;
        }
    }
}
