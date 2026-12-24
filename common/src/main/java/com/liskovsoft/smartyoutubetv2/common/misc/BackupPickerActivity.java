package com.liskovsoft.smartyoutubetv2.common.misc;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.OpenableColumns;

import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.SmartTubeRestorePresenter;

import java.io.File;
import java.util.regex.Pattern;

import arte.programar.materialfile.MaterialFilePicker;
import arte.programar.materialfile.ui.FilePickerActivity;
import io.reactivex.disposables.Disposable;

/**
 * Picks the zip of a backup for SmartTubeRestorePresenter. The settings and their dialogs are singleInstance activities: an activity
 * they start for a result runs in a task of its own, and Android cancels the result at once ("Activity is launching as a new task,
 * so cancelling activity result"), so the zip picked never came back. Started from here, a standard activity, the picker runs in
 * this task and its result comes here.
 */
public class BackupPickerActivity extends Activity {
    /**
     * The app's own file browser (it reads the storage, with All files access), not a file manager's
     */
    public static final String EXTRA_IN_APP = "in_app";
    private static final int REQUEST_CODE = 1;
    private static final Pattern ZIP_PATTERN = Pattern.compile("(?i).*\\.zip$");
    private Disposable mCopyAction;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Created again (e.g. its process was ended while the picker was open): the picker is open, its result comes here
        if (savedInstanceState != null) {
            return;
        }

        if (getIntent().getBooleanExtra(EXTRA_IN_APP, false)) {
            startInAppPicker();
        } else {
            startSystemPicker();
        }
    }

    private void startInAppPicker() {
        File backupDir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                BackupAndRestoreHelper.BACKUP_FOLDER_NAME);
        MaterialFilePicker picker = new MaterialFilePicker()
                .withActivity(this)
                .withTitle(getString(R.string.restore_smarttube_backup))
                .withRootPath(Environment.getExternalStorageDirectory().getAbsolutePath())
                .withFilter(ZIP_PATTERN);

        if (backupDir.isDirectory()) {
            picker.withPath(backupDir.getAbsolutePath());
        }

        picker.start(REQUEST_CODE);
    }

    private void startSystemPicker() {
        // A zip, not any type: Android 14's photo picker takes */* first (a higher priority than the file managers) and closes
        // without showing anything on a TV. File managers take any type, and tell a .zip's by its extension.
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT)
                .setType("application/zip")
                .addCategory(Intent.CATEGORY_OPENABLE);

        try {
            startActivityForResult(intent, REQUEST_CODE);
        } catch (ActivityNotFoundException e) {
            MessageHelpers.showLongMessage(this, R.string.smarttube_backup_access_hint);
            finish();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode != REQUEST_CODE || resultCode != RESULT_OK || data == null) {
            finish();
            return;
        }

        String filePath = data.getStringExtra(FilePickerActivity.RESULT_FILE_PATH);

        if (filePath != null) {
            File zip = new File(filePath);
            SmartTubeRestorePresenter.instance(this).onZipPicked(zip, zip.getName());
            finish();
            return;
        }

        Uri uri = data.getData();

        if (uri == null) {
            finish();
            return;
        }

        String name = getName(uri);

        // Read before this activity finishes: the permission to read it the picker gave is this activity's
        RxHelper.disposeActions(mCopyAction);
        mCopyAction = RxHelper.execute(RxHelper.fromCallable(() -> SmartTubeBackupImporter.copyToCache(getApplicationContext(), uri)),
                zip -> {
                    SmartTubeRestorePresenter.instance(this).onZipPicked(zip, name);
                    finish();
                },
                error -> {
                    SmartTubeRestorePresenter.instance(this).onPickFailed(error, name);
                    finish();
                });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();

        RxHelper.disposeActions(mCopyAction);
    }

    /**
     * The file's name, shown when there's no backup in it
     */
    private String getName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && cursor.getString(0) != null) {
                return cursor.getString(0);
            }
        } catch (Exception e) {
            // Only shown: the one in the uri
        }

        return uri.getLastPathSegment() != null ? uri.getLastPathSegment() : uri.toString();
    }
}
