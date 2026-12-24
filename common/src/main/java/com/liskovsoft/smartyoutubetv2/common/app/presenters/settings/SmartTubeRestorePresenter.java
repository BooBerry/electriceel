package com.liskovsoft.smartyoutubetv2.common.app.presenters.settings;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Environment;

import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.helpers.PermissionHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.prefs.SharedPreferencesBase;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.base.BasePresenter;
import com.liskovsoft.smartyoutubetv2.common.misc.BackupAndRestoreHelper;
import com.liskovsoft.smartyoutubetv2.common.misc.BackupAndRestoreManager;
import com.liskovsoft.smartyoutubetv2.common.misc.BackupPickerActivity;
import com.liskovsoft.smartyoutubetv2.common.misc.MotherActivity;
import com.liskovsoft.smartyoutubetv2.common.misc.SmartTubeBackupImporter;
import com.liskovsoft.smartyoutubetv2.common.misc.SmartTubeBackupImporter.Found;
import com.liskovsoft.smartyoutubetv2.common.misc.SmartTubeBackupImporter.Root;
import com.liskovsoft.smartyoutubetv2.common.utils.AppDialogUtil;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import java.io.File;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.zip.ZipException;

import io.reactivex.disposables.Disposable;

/**
 * Restores a backup of SmartTube (see SmartTubeBackupImporter): the ones found in the storage, or a zip the user picks. On Android 11+
 * SmartTube's backups are its files, which the app reads only with All files access: without it, a zip is picked in a file manager
 * (or opened from one with "Open with", see BackupReceiverActivity).
 */
public class SmartTubeRestorePresenter extends BasePresenter<Void> {
    private static final String TAG = SmartTubeRestorePresenter.class.getSimpleName();
    @SuppressLint("StaticFieldLeak")
    private static SmartTubeRestorePresenter sInstance;
    private Disposable mAction;

    private SmartTubeRestorePresenter(Context context) {
        super(context);
    }

    public static SmartTubeRestorePresenter instance(Context context) {
        if (sInstance == null) {
            sInstance = new SmartTubeRestorePresenter(context);
        }

        sInstance.setContext(context);

        return sInstance;
    }

    public void start() {
        RxHelper.disposeActions(mAction);
        SmartTubeBackupImporter.cleanUp(getContext());

        BackupAndRestoreHelper helper = new BackupAndRestoreHelper(getContext());

        if (helper.hasBackupDirAccess()) {
            findBackups();
        } else if (helper.hasLegacyStorage()) {
            // Android 10 and older: the storage permission is enough
            requestStoragePermissions(this::findBackups);
        } else if (!helper.requestAllFilesAccess(() -> Utils.post(this::findBackups))) {
            // No All files access page (most TVs): a zip picked in a file manager.
            // Posted above: a result listener added while the result is handed out is dropped (see MotherActivity.onActivityResult).
            findBackups();
        }
    }

    private void findBackups() {
        RxHelper.disposeActions(mAction);
        mAction = RxHelper.execute(RxHelper.fromCallable(() -> SmartTubeBackupImporter.findBackups(Environment.getExternalStorageDirectory())),
                this::showBackups, this::showError);
    }

    private void showBackups(List<Found> backups) {
        AppDialogPresenter dialog = AppDialogPresenter.instance(getContext());
        List<OptionItem> options = new ArrayList<>();

        for (Found backup : backups) {
            String title = backup.packageName != null ? backup.packageName : backup.file.getName();
            String description = getSavedTime(backup.timeMs) + "\n" + backup.file.getAbsolutePath();
            options.add(UiOptionItem.from(title, description, option -> {
                if (backup.isDirectory()) {
                    confirmRestore(title, backup.timeMs, () -> restore(backup.file));
                } else {
                    readZip(backup.file);
                }
            }));
        }

        boolean hasAccess = new BackupAndRestoreHelper(getContext()).hasBackupDirAccess();
        String chooseDescription = !hasAccess ? getContext().getString(R.string.smarttube_backup_access_hint) :
                backups.isEmpty() ? getContext().getString(R.string.nothing_found) : null;
        options.add(UiOptionItem.from(getContext().getString(R.string.choose_backup_file), chooseDescription,
                option -> chooseFile(hasAccess)));

        String title = getContext().getString(R.string.restore_smarttube_backup);
        dialog.appendStringsCategory(title, options);
        dialog.showDialog(title);
    }

    /**
     * With access to the storage the app's own file browser, which goes where the backups are; without it a file manager's.
     * Picked from an activity of its own (see BackupPickerActivity), which hands the zip to {@link #onZipPicked}.
     */
    private void chooseFile(boolean hasAccess) {
        Intent intent = new Intent(getContext(), BackupPickerActivity.class)
                .putExtra(BackupPickerActivity.EXTRA_IN_APP, hasAccess);

        if (!(getContext() instanceof Activity)) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }

        getContext().startActivity(intent);
    }

    /**
     * @param name the name of the file picked (the zip can be a copy of it)
     */
    public void onZipPicked(File zip, String name) {
        readZip(zip, name);
    }

    public void onPickFailed(Throwable error, String name) {
        showReadError(error, name);
    }

    private void readZip(File zip) {
        readZip(zip, zip.getName());
    }

    private void readZip(File zip, String name) {
        RxHelper.disposeActions(mAction);
        mAction = RxHelper.execute(RxHelper.fromCallable(() -> SmartTubeBackupImporter.findRoots(zip)),
                roots -> showRoots(zip, name, roots), error -> showReadError(error, name));
    }

    /**
     * A file that isn't a zip: one that has no backup in it, not a failure
     */
    private void showReadError(Throwable error, String name) {
        if (error instanceof ZipException) {
            SmartTubeBackupImporter.cleanUp(getContext());
            MessageHelpers.showLongMessage(getContext(), getContext().getString(R.string.no_backup_in_file, name));
        } else {
            showError(error);
        }
    }

    /**
     * A zip can hold the backups of several apps: SmartTube's and the ones unpacked in its media folder before
     */
    private void showRoots(File zip, String name, List<Root> roots) {
        if (roots.isEmpty()) {
            SmartTubeBackupImporter.cleanUp(getContext());
            MessageHelpers.showLongMessage(getContext(), getContext().getString(R.string.no_backup_in_file, name));
            return;
        }

        if (roots.size() == 1) {
            Root root = roots.get(0);
            confirmRestore(root.packageName, root.timeMs, () -> restore(zip, root));
            return;
        }

        AppDialogPresenter dialog = AppDialogPresenter.instance(getContext());
        List<OptionItem> options = new ArrayList<>();

        for (Root root : roots) {
            options.add(UiOptionItem.from(root.packageName, getSavedTime(root.timeMs),
                    option -> confirmRestore(root.packageName, root.timeMs, () -> restore(zip, root))));
        }

        String title = getContext().getString(R.string.restore_smarttube_backup);
        dialog.appendStringsCategory(title, options);
        dialog.showDialog(title);
    }

    private void confirmRestore(String name, long timeMs, Runnable onConfirm) {
        String title = getContext().getString(R.string.restore_backup_of, name, formatTime(timeMs));
        AppDialogUtil.showConfirmationDialog(getContext(), title, onConfirm);
    }

    private void restore(File zip, Root root) {
        Context context = getContext().getApplicationContext();
        RxHelper.disposeActions(mAction);
        mAction = RxHelper.execute(
                RxHelper.fromCallable(() -> {
                    File backupDir = SmartTubeBackupImporter.extract(zip, root, SmartTubeBackupImporter.getStagingDir(context));
                    // The settings still being written (see PendingSave): waited for here, not on the main thread (see
                    // BackupAndRestoreManager#restoreFromDir)
                    SharedPreferencesBase.awaitWrites();
                    return backupDir;
                }),
                this::restore, this::showError);
    }

    private void restore(File backupDir) {
        new BackupAndRestoreManager(getContext()).restoreFromDir(backupDir);
        SmartTubeBackupImporter.cleanUp(getContext());
    }

    private String getSavedTime(long timeMs) {
        return getContext().getString(R.string.backup_saved_on, formatTime(timeMs));
    }

    private static String formatTime(long timeMs) {
        return DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(new Date(timeMs));
    }

    private void requestStoragePermissions(Runnable onDone) {
        if (PermissionHelpers.hasStoragePermissions(getContext()) || !(getContext() instanceof MotherActivity)) {
            onDone.run();
            return;
        }

        MotherActivity activity = (MotherActivity) getContext();
        // Refused: a zip picked in a file manager
        activity.addOnPermissions((requestCode, permissions, grantResults) -> {
            if (requestCode == PermissionHelpers.REQUEST_EXTERNAL_STORAGE) {
                onDone.run();
            }
        });
        PermissionHelpers.verifyStoragePermissions(activity);
    }

    private void showError(Throwable error) {
        Log.e(TAG, "Restore of SmartTube's backup: %s", error.getMessage());
        MessageHelpers.showLongMessage(getContext(), getContext().getString(R.string.app_restore) + ": " + error.getMessage());
        SmartTubeBackupImporter.cleanUp(getContext());
    }
}
