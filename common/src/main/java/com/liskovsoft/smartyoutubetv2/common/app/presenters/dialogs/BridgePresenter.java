package com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManager.NameNotFoundException;
import android.net.Uri;
import com.liskovsoft.appupdatechecker2.other.downloadmanager.DownloadManagerTask;
import com.liskovsoft.appupdatechecker2.other.downloadmanager.DownloadManagerTask.DownloadListener;
import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.base.BasePresenter;
import com.liskovsoft.smartyoutubetv2.common.misc.MotherActivity;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.smartyoutubetv2.common.utils.LoadingManager;

abstract class BridgePresenter extends BasePresenter<Void> implements MotherActivity.OnResult {
    private static final String TAG = BridgePresenter.class.getSimpleName();
    private final GeneralData mGeneralData;
    private boolean mRemoveOldApkFirst;
    private String mBridgePath;
    private boolean mForceInstall;
    private DownloadManagerTask mDownloadTask;
    private final DownloadListener mListener = new DownloadListener() {
        @Override
        public void onDownloadCompleted(Uri uri) {
            mBridgePath = uri.getPath();

            // The download keeps whatever the server sends, an error page too (e.g. a 404 while the bridge isn't published). Never
            // go on to uninstall the original app for something that isn't the bridge.
            if (!isBridgeApk(mBridgePath)) {
                Log.e(TAG, "Not an APK of %s: %s", getPackageName(), mBridgePath);
                onBridgeNotDownloaded();
                return;
            }

            if (mForceInstall) {
                installBridgeIfNeeded();
            } else {
                startDialog();
            }
        }

        @Override
        public void onDownloadFailed(int status, int error) {
            Log.e(TAG, "Download failed: status %s, error %s", status, error);
            onBridgeNotDownloaded();
        }
    };

    public BridgePresenter(Context context) {
        super(context);

        mGeneralData = GeneralData.instance(context);
    }

    public void start() {
        if (!mGeneralData.isBridgeCheckEnabled()) {
            onFinish();
            return;
        }
        
        runBridgeInstaller(false);
    }

    private void startDialog() {
        AppDialogPresenter settingsPresenter = AppDialogPresenter.instance(getContext());

        OptionItem updateCheckOption = UiOptionItem.from(
                getContext().getString(R.string.enable_voice_search),
                option -> installBridgeIfNeeded());

        settingsPresenter.appendSingleSwitch(
                UiOptionItem.from(getContext().getString(R.string.show_again),
                optionItem -> mGeneralData.setBridgeCheckEnabled(optionItem.isSelected()),
                mGeneralData.isBridgeCheckEnabled())
        );
        settingsPresenter.appendSingleButton(updateCheckOption);

        //settingsPresenter.setOnFinish(getOnFinish());
        settingsPresenter.showDialog(getContext().getString(R.string.enable_voice_search));
    }

    public void runBridgeInstaller(boolean force) {
        mForceInstall = force;

        if (!checkLauncher()) {
            if (mForceInstall) {
                onLauncherNotSupported();
            }

            onFinish();
            return;
        }

        // Nothing could install in its place: don't download what can't, explain instead
        if (isSystemApp(getPackageName())) {
            if (mForceInstall) {
                showBuiltInDialog();
            }

            onFinish();
            return;
        }

        if (mForceInstall) {
            MessageHelpers.showLongMessage(getContext(), R.string.enable_voice_search_desc);
            LoadingManager.showLoading(getContext(), true);
        }

        // Original tube installed
        mRemoveOldApkFirst = isOldApkInstalled();
        // Download apk first and start dialog when download complete
        downloadPackageFromUrl(getContext(), getPackageUrl());
    }

    /**
     * Something other than our bridge holds the package: the original app, or another bridge (SmartTube's). Ours is signed with
     * this app's key (bridge/build.gradle) and installs straight over itself.
     */
    private boolean isOldApkInstalled() {
        int match = getContext().getPackageManager().checkSignatures(getContext().getPackageName(), getPackageName());

        return match != PackageManager.SIGNATURE_MATCH && match != PackageManager.SIGNATURE_UNKNOWN_PACKAGE;
    }

    /**
     * Part of the system image, also when disabled, with its updates uninstalled, or removed for this user (pm uninstall --user 0).
     * Android then refuses any other app under its package name, signed differently.
     */
    private boolean isSystemApp(String pkgName) {
        try {
            ApplicationInfo info = getContext().getPackageManager().getApplicationInfo(pkgName,
                    PackageManager.MATCH_UNINSTALLED_PACKAGES | PackageManager.MATCH_DISABLED_COMPONENTS);

            return (info.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
        } catch (NameNotFoundException e) {
            return false;
        }
    }

    /**
     * Why the bridge can't be installed here, and what works instead: pairing a phone, a button remapper.<br/>
     * The text alone: as the dialog's only category it opens at once, while next to another (e.g. a button) it's a row to open.
     */
    private void showBuiltInDialog() {
        AppDialogPresenter dialogPresenter = AppDialogPresenter.instance(getContext());

        String title = getContext().getString(R.string.bridge_built_in_title);

        dialogPresenter.appendLongTextCategory(title, UiOptionItem.from(getContext().getString(R.string.bridge_built_in_desc)));

        dialogPresenter.showDialog(title);
    }

    /**
     * An APK of the package this presenter installs
     */
    private boolean isBridgeApk(String path) {
        if (path == null) {
            return false;
        }

        PackageInfo info = getContext().getPackageManager().getPackageArchiveInfo(path, 0);

        return info != null && getPackageName().equals(info.packageName);
    }

    private void onBridgeNotDownloaded() {
        LoadingManager.showLoading(getContext(), false);

        if (mForceInstall) {
            // The host of the server that failed, not always the URL's: GitHub redirects to another one
            MessageHelpers.showLongMessage(getContext(),
                    RetrofitHelper.withHost(getContext().getString(R.string.bridge_download_failed), mDownloadTask.getHost()));
        }
    }

    private void downloadPackageFromUrl(Context context, String pkgUrl) {
        Log.d(TAG, "Installing bridge apk");

        mDownloadTask = new DownloadManagerTask(mListener, context, pkgUrl);
        mDownloadTask.execute();
    }

    private void installBridgeFromPath(Context context) {
        Helpers.installPackage(context, mBridgePath);
    }

    @Override
    public void onResult(int requestCode, int resultCode, Intent data) {
        // Every activity result comes here (MotherActivity#onActivityResult), not only the uninstall's
        if (requestCode != Helpers.REMOVE_PACKAGE_CODE) {
            return;
        }

        if (isOldApkInstalled()) {
            MessageHelpers.showMessage(getContext(), R.string.bridge_cannot_uninstall, getPackageName());
        } else {
            installBridgeFromPath(getContext());
        }
    }

    private void installBridgeIfNeeded() {
        LoadingManager.showLoading(getContext(), false);

        if (mRemoveOldApkFirst) {
            if (getContext() instanceof MotherActivity) {
                ((MotherActivity) getContext()).addOnResult(this);

                Helpers.removePackageAndGetResult((Activity) getContext(), getPackageName());
            }
        } else {
            installBridgeFromPath(getContext());
        }
    }

    protected abstract String getPackageName();
    protected abstract String getPackageUrl();
    protected abstract boolean checkLauncher();

    /**
     * The user asked for the bridge, and this one isn't for the device (see #checkLauncher). Each bridge is tried in turn, so the one
     * that says something does it only when no other is for the device either.
     */
    protected void onLauncherNotSupported() {
    }
}
