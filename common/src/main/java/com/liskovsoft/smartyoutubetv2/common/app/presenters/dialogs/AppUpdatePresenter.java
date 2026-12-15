package com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.format.Formatter;

import androidx.annotation.Nullable;

import com.liskovsoft.appupdatechecker2.AppUpdateChecker;
import com.liskovsoft.appupdatechecker2.AppUpdateCheckerListener;
import com.liskovsoft.appupdatechecker2.InstallSpace;
import com.liskovsoft.appupdatechecker2.NotEnoughSpaceException;
import com.liskovsoft.appupdatechecker2.UpdateCheckException;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.errors.UpdateFoundData;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.BusyState;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.BrowsePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.base.BasePresenter;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.UpdateErrors;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;
import com.liskovsoft.smartyoutubetv2.common.utils.NetworkReturn;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public class AppUpdatePresenter extends BasePresenter<Void> implements AppUpdateCheckerListener {
    @SuppressLint("StaticFieldLeak")
    private static AppUpdatePresenter sInstance;
    // Waits before the second and the third attempt of a forced check
    private static final long[] RETRY_DELAYS_MS = {10_000, 20_000};
    /**
     * A check at startup that failed is tried once more: when the network comes back (see NetworkReturn), or after this long if it
     * doesn't. 5CA221GC #1 and W89EXT2C #1 checked before the network reached the internet (networkValidated false), DA5VWJ06 #14 and
     * J6KE16NP #1 in an outage; nothing checked again till the app was started again.
     */
    static final long STARTUP_RETRY_MS = 5 * 60_000;
    /**
     * The user's check running, the waits of its retries included: the rows of its button show a spinner (see createCheckButton).
     * Of whichever instance runs it, so a button made before an instance is replaced (see unhold) still shows the one running.
     */
    private static final BusyState sForceCheckBusy = new BusyState();
    private final AppUpdateChecker mUpdateChecker;
    private final AppDialogPresenter mSettingsPresenter;
    private final String[] mUpdateManifestUrls;
    /**
     * The failures are recorded with it (see UpdateErrors): the presenter's may be gone by the time a check fails
     */
    private final Context mAppContext;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mRetryCheck = this::forceCheck;
    private final Runnable mStartupRetry = this::retryStartupCheck;
    private final NetworkReturn.Listener mStartupNetworkReturn = this::retryStartupCheck;
    /**
     * Of the check at startup: 1, 2 for its retry (see #STARTUP_RETRY_MS)
     */
    private int mStartupAttempt = 1;
    private boolean mIsForceCheck;
    /**
     * Of the check last started, kept when the app finishes (see #stopForceCheck): an attempt still running then is the user's
     */
    private String mTrigger = UpdateErrors.TRIGGER_STARTUP;
    private boolean mIsForceCheckRunning;
    private int mFailedAttempts;
    /**
     * Install update found the apk gone and the user's check is downloading it again (see #downloadAgain): it's installed as it's
     * back, not offered again
     */
    private boolean mInstallWhenFound;

    public AppUpdatePresenter(Context context) {
        super(context);
        mAppContext = context.getApplicationContext();
        mUpdateChecker = new AppUpdateChecker(context, this);
        mSettingsPresenter = AppDialogPresenter.instance(context);
        mUpdateManifestUrls = context.getResources().getStringArray(R.array.update_urls);
    }

    public static AppUpdatePresenter instance(Context context) {
        if (sInstance == null) {
            sInstance = new AppUpdatePresenter(context);
        }

        sInstance.setContext(context);

        return sInstance;
    }

    /**
     * The Check for updates button (Settings - Updates, About, the menu of a section): its row shows a spinner while the check it
     * starts runs, also when it's shown again during the check. In the row, not the screen's loading spinner (LoadingManager):
     * the dialog the button is in covers the screen under it.
     */
    public static OptionItem createCheckButton(Context context) {
        OptionItem item = UiOptionItem.from(context.getString(R.string.check_for_updates), option -> instance(context).start(true));
        item.setBusyState(sForceCheckBusy);
        return item;
    }

    public static void unhold() {
        if (sInstance != null) {
            sInstance.stopForceCheck();
        }

        sInstance = null;
    }

    /**
     * After the app is finished: no retries and no messages
     */
    void stopForceCheck() {
        mIsForceCheck = false;
        mInstallWhenFound = false;
        setForceCheckRunning(false);
        mHandler.removeCallbacks(mRetryCheck);
        cancelStartupRetry();
    }

    private void setForceCheckRunning(boolean isRunning) {
        mIsForceCheckRunning = isRunning;
        sForceCheckBusy.setBusy(isRunning);
    }

    public void start(boolean forceCheck) {
        // The running forced check reports back, after its retries
        if (mIsForceCheckRunning) {
            return;
        }

        // A build with no update channel (the beta flavor, see its update_urls.xml): nothing to check, and a check of no manifest
        // would only record an error (M6W1A8VB #1 and ~45 beta submissions after it read a 404 at every start)
        if (mUpdateManifestUrls == null || mUpdateManifestUrls.length == 0) {
            if (forceCheck) {
                MessageHelpers.showMessage(getContext(), R.string.update_no_channel);
            }

            return;
        }

        mIsForceCheck = forceCheck;
        mTrigger = forceCheck ? UpdateErrors.TRIGGER_MANUAL : UpdateErrors.TRIGGER_STARTUP;
        // A check now: the startup's retry would be another
        cancelStartupRetry();
        mStartupAttempt = 1;

        if (forceCheck) {
            setForceCheckRunning(true);
            mFailedAttempts = 0;
            forceCheck();
        } else {
            startupCheck();
        }
    }

    void startupCheck() {
        mUpdateChecker.checkForUpdates(mUpdateManifestUrls);
    }

    void forceCheck() {
        mUpdateChecker.forceCheckForUpdates(mUpdateManifestUrls);
    }

    private void finishForceCheck() {
        setForceCheckRunning(false);
        mHandler.removeCallbacks(mRetryCheck);
    }

    /**
     * Without each version's changes apart (the checker gives them, see the other onUpdateFound): all of them under the new version
     * (see pinUpdateSection)
     */
    @Override
    public void onUpdateFound(String versionName, List<String> changelog, String apkPath) {
        onUpdateFound(versionName, changelog, null, apkPath);
    }

    /**
     * @param changelogByVersion the changes of each version newer than the installed one under its name, the newest first; null when
     *                           they aren't apart
     */
    @Override
    public void onUpdateFound(String versionName, List<String> changelog, Map<String, List<String>> changelogByVersion,
                              String apkPath) {
        if (mInstallWhenFound) {
            // Downloaded again for the user's Install update (see #downloadAgain)
            mInstallWhenFound = false;
            finishForceCheck();
            install(versionName, changelog, true);
        } else if (mIsForceCheck) {
            finishForceCheck();
            showUpdateDialog(versionName, changelog, apkPath);
        } else if (GeneralData.instance(getContext()).isOldUpdateNotificationsEnabled()) {
            showUpdateDialog(versionName, changelog, apkPath);
        } else {
            pinUpdateSection(versionName, changelog, changelogByVersion, apkPath);
        }
    }

    /**
     * Of the last URL tried (the manifest or the apk): the server's HTTP code or the connection's failure, and its host
     */
    private static String describeUpdateError(Exception error) {
        if (error instanceof UpdateCheckException) {
            List<UpdateCheckException.Try> tries = ((UpdateCheckException) error).getTries();
            UpdateCheckException.Try last = tries.isEmpty() ? null : tries.get(tries.size() - 1);

            if (last != null) {
                return ErrorMessages.describe(last.error != null ? last.error : error, last.url, last.httpCode);
            }
        }

        return ErrorMessages.describe(error);
    }

    @Override
    public void onUpdateError(Exception error) {
        // The apk's download refused, no room for it (see AppDownloader): not tried again, it would be the same, and the user is told
        // whichever check it was, or the update never shows and nothing says why
        NotEnoughSpaceException noSpace = NotEnoughSpaceException.find(error);

        if (mIsForceCheck) {
            boolean isLatestVersion = AppUpdateCheckerListener.LATEST_VERSION.equals(error.getMessage());

            if (!isLatestVersion && noSpace == null && mFailedAttempts < RETRY_DELAYS_MS.length) {
                long retryInMs = RETRY_DELAYS_MS[mFailedAttempts];
                UpdateErrors.record(mAppContext, error, UpdateErrors.TRIGGER_MANUAL, mFailedAttempts + 1, retryInMs);
                mFailedAttempts++;
                // The spinner of the button stays while waiting
                mHandler.postDelayed(mRetryCheck, retryInMs);
                return;
            }

            UpdateErrors.record(mAppContext, error, UpdateErrors.TRIGGER_MANUAL, mFailedAttempts + 1, -1);

            finishForceCheck();
            // A download again for Install update ended here too: the user is told below
            mInstallWhenFound = false;

            Context context = getContext();

            if (isLatestVersion) {
                MessageHelpers.showMessage(context, R.string.update_not_found);
            } else if (noSpace != null) {
                showNotEnoughSpace(noSpace.getSpace());
            } else if (context != null) {
                // Why, and the host of the server it failed with, e.g. "Update error: HTTP 404 (raw.githubusercontent.com), try again
                // later": "Update error: try again later" said neither, which UpdateErrors kept for the diagnostics only
                MessageHelpers.showMessage(context, String.format("%s: %s, %s", context.getString(R.string.update_error),
                        describeUpdateError(error), context.getString(R.string.update_try_again_later)));
            }
        } else if (UpdateErrors.TRIGGER_STARTUP.equals(mTrigger)) {
            boolean isRetried = mStartupAttempt == 1 && UpdateErrors.isFailure(error) && noSpace == null;
            UpdateErrors.record(mAppContext, error, mTrigger, mStartupAttempt, isRetried ? STARTUP_RETRY_MS : -1);

            if (isRetried) {
                mHandler.postDelayed(mStartupRetry, STARTUP_RETRY_MS);
                NetworkReturn.addListener(mAppContext, mStartupNetworkReturn);
            }

            if (noSpace != null) {
                showNotEnoughSpace(noSpace.getSpace());
            }
        } else {
            UpdateErrors.record(mAppContext, error, mTrigger, mFailedAttempts + 1, -1);
        }

        onFinish();
    }

    /**
     * The check at startup that failed, once more (see #STARTUP_RETRY_MS): not while the user's runs
     */
    private void retryStartupCheck() {
        cancelStartupRetry();

        if (mIsForceCheckRunning) {
            return;
        }

        mIsForceCheck = false;
        mTrigger = UpdateErrors.TRIGGER_STARTUP;
        mStartupAttempt = 2;
        startupCheck();
    }

    private void cancelStartupRetry() {
        mHandler.removeCallbacks(mStartupRetry);
        NetworkReturn.removeListener(mStartupNetworkReturn);
    }

    private void showUpdateDialog(String versionName, List<String> changelog, String apkPath) {
        // Don't show update dialog if the player opened or the app is collapsed
        if (getContext() == null || getViewManager().isPlayerInForeground() || !Utils.isAppInForegroundFixed()) {
            return;
        }

        mSettingsPresenter.appendSingleButton(
                UiOptionItem.from(getContext().getString(R.string.install_update), optionItem -> install(versionName, changelog), false));
        mSettingsPresenter.appendStringsCategory(getContext().getString(R.string.update_changelog), createChangelogOptions(changelog));
        //mSettingsPresenter.appendSingleSwitch(UiOptionItem.from(getContext().getString(R.string.show_again), optionItem -> {
        //    mUpdateChecker.enableUpdateCheck(optionItem.isSelected());
        //}, mUpdateChecker.isUpdateCheckEnabled()));

        //mSettingsPresenter.setOnFinish(getOnFinish());
        mSettingsPresenter.showDialog(String.format("%s %s", getContext().getString(R.string.app_name), versionName), AppUpdatePresenter::unhold);
    }

    private void pinUpdateSection(String versionName, List<String> changelog, Map<String, List<String>> changelogByVersion,
                                  String apkPath) {
        // Don't show update dialog if the player opened or the app is collapsed
        if (getContext() == null) {
            return;
        }

        // All of them, each version's under its name (all under the new one when they aren't apart): the section scrolls them in every
        // skin
        Map<String, List<String>> changes = changelogByVersion != null ? changelogByVersion :
                Collections.singletonMap(versionName, changelog != null ? changelog : Collections.emptyList());

        BrowsePresenter.instance(getContext()).pinItem(getContext().getString(R.string.update_found), R.drawable.action_info, new UpdateFoundData() {
            @Override
            public void onAction() {
                install(versionName, changelog);
            }

            @Override
            public String getTitle() {
                return String.format("%s %s %s", getContext().getString(R.string.app_name), versionName,
                        getContext().getString(R.string.update_changelog));
            }

            @Override
            public Map<String, List<String>> getChangesByVersion() {
                return changes;
            }

            @Override
            public String getActionText() {
                return getContext().getString(R.string.install_update);
            }
        });
    }

    /**
     * Install update: the apk given to the system's installer when there's room for its copies (see InstallSpace), and when there
     * isn't, the user told so instead: the installer only says "App not installed" (SmartTube #6654, a Shield with 37 MB free). The
     * storage service is asked off the main thread (see AppUpdateChecker's constructor).
     */
    void install(String versionName, List<String> changelog) {
        install(versionName, changelog, false);
    }

    /**
     * @param isDownloadedAgain the apk was found gone and downloaded again for it (see #downloadAgain): gone again, the installer is
     *                          asked anyway, as before, rather than downloading in a loop
     */
    private void install(String versionName, List<String> changelog, boolean isDownloadedAgain) {
        boolean[] hasApk = {true};
        InstallSpace[] space = new InstallSpace[1];
        // Installed when it can't be told, as before
        RxHelper.runAsyncUser(() -> {
                    hasApk[0] = hasApk();
                    space[0] = hasApk[0] ? getInstallSpace() : null;
                }, error -> onInstallSpace(null, versionName, changelog),
                () -> {
                    if (!hasApk[0] && !isDownloadedAgain) {
                        downloadAgain();
                    } else {
                        onInstallSpace(space[0], versionName, changelog);
                    }
                });
    }

    /**
     * The apk downloaded is there (see AppUpdateChecker#hasApk). Reads it: not on the main thread.
     */
    boolean hasApk() {
        return mUpdateChecker.hasApk();
    }

    /**
     * Of the apk downloaded, null when it can't be told
     */
    @Nullable
    InstallSpace getInstallSpace() {
        return mUpdateChecker.getInstallSpace();
    }

    /**
     * Install update with the apk gone, e.g. Clear storage, or the apk an older version kept in the cache, which Android clears when
     * the storage runs low (see AppDownloader#APK_DIR): the installer would say "There was a problem parsing the package" (the onn 4K
     * Pro, 2026-12-14). Downloaded again by a check of the user's, with the space checked before it (see AppDownloader), and installed
     * as it's back (see #onUpdateFound); a failure is told as the check's.
     */
    private void downloadAgain() {
        mInstallWhenFound = true;
        MessageHelpers.showMessage(getContext() != null ? getContext() : mAppContext, R.string.update_downloading);
        start(true);
    }

    void onInstallSpace(@Nullable InstallSpace space, String versionName, List<String> changelog) {
        if (space != null && space.isShort()) {
            UpdateErrors.record(mAppContext, new UpdateCheckException(UpdateCheckException.STAGE_INSTALL,
                    "Not enough space to install the update", Collections.emptyList(), versionName, new NotEnoughSpaceException(space)),
                    UpdateErrors.TRIGGER_INSTALL, 1, -1);
            showNotEnoughSpace(space);
            return;
        }

        GeneralData.instance(mAppContext).setChangelog(changelog, versionName);
        installUpdate();
    }

    void installUpdate() {
        mUpdateChecker.installUpdate();
    }

    /**
     * E.g. "Not enough storage for the update: 39 MB free, about 590 MB needed. …": what to free, in the sizes Settings - Storage shows
     */
    private void showNotEnoughSpace(InstallSpace space) {
        Context context = getContext() != null ? getContext() : mAppContext;

        MessageHelpers.showLongMessage(context, context.getString(R.string.update_not_enough_space,
                Formatter.formatShortFileSize(context, space.getFreeBytes()), Formatter.formatShortFileSize(context, space.getNeededBytes())));
    }

    private List<OptionItem> createChangelogOptions(List<String> changelog) {
        List<OptionItem> options = new ArrayList<>();

        for (String change : changelog) {
            options.add(UiOptionItem.from(change));
        }

        return options;
    }
}
