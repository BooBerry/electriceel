package com.liskovsoft.smartyoutubetv2.common.misc;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build.VERSION;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.provider.Settings;

import androidx.annotation.Nullable;

import com.liskovsoft.sharedutils.helpers.DateHelper;
import com.liskovsoft.sharedutils.helpers.FileHelpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.BackupSettingsPresenter;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager.OnError;
import com.liskovsoft.smartyoutubetv2.common.misc.MotherActivity.OnResult;
import com.liskovsoft.smartyoutubetv2.common.utils.IntentExtractor;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class BackupAndRestoreHelper implements OnResult {
    public static final String BACKUP_FOLDER_NAME = "SmartTubeBackup";
    private static final int REQ_PICK_FILES = 1001;
    private static final int REQ_ALL_FILES_ACCESS = 1002;
    // <app_id>_<yyyyMMdd-HHmmss>.zip, or the time in ms: SmartTube's name until 2026-04-29, which it kept for the backups after it.
    // A copy made next to it: "<name> (1).zip".
    private static final Pattern BACKUP_ZIP_PATTERN = Pattern.compile("^([A-Za-z]\\w*(?:\\.[A-Za-z]\\w*)+)_(\\d{8}-\\d{6}|\\d{13})(?: \\(\\d+\\))?\\.zip$");
    // Backup zips of this app id that are kept, so auto backup doesn't fill the storage
    private static final int MAX_BACKUP_ZIPS = 7;
    // In the media folder: the data unpacked last, what a restore reads
    private static final String DATA_DIR_NAME = "data";
    // Next to it, only while a zip is unpacked: the new data, and the old one till the new one is in its place
    private static final String NEW_DATA_DIR_NAME = "data.new";
    private static final String OLD_DATA_DIR_NAME = "data.old";
    private static final Object sUnpackLock = new Object();
    private final Context mContext;
    private volatile boolean mIsCancelled;
    private Runnable mOnSuccess;
    private Runnable mOnAllFilesAccess;
    private final String[] mPreferredFileManagers = {
            "com.ghisler.android.TotalCommander",
            "com.lonelycatgames.Xplore",
            "com.alphainventor.filemanager",
            "pl.solidexplorer2"
    };

    public BackupAndRestoreHelper(Context context) {
        mContext = context;
    }

    public void exportAppMediaFolder() {
        File mediaDir = FileHelpers.getExternalMediaDirectory(mContext);
        File dataDir = new File(mediaDir, "data");
        if (!dataDir.exists() || FileHelpers.isEmpty(dataDir) || VERSION.SDK_INT < 29) return;

        // A new zip every time, named when it's made: the older ones stay, up to MAX_BACKUP_ZIPS
        String backupZipName = createBackupZipName();

        MediaStoreFile file = new MediaStoreFile(mContext, backupZipName, BACKUP_FOLDER_NAME);

        if (file.isWritable()) {
            final File zipFile = new File(mediaDir, backupZipName);
            ZipHelper2.zipDirectory(dataDir, zipFile);

            if (zipFile.exists()) {
                file.copyFrom(zipFile);
                // Delete temporary zip
                zipFile.delete();
                deleteOldBackupZips(backupZipName);
            }
        }

        //Uri uri = FileProvider.getUriForFile(
        //        mContext,
        //        mContext.getPackageName() + ".update_provider",
        //        zipFile
        //);
        //
        //try {
        //    openFileManager(uri);
        //} catch (Exception e) {
        //    // Activity launch may fail if called from background (e.g. WorkManager)
        //    e.printStackTrace();
        //}
    }

    private void openFileManager(Uri uri) {
        Intent intent = new Intent(Intent.ACTION_SEND);
        //intent.setType("application/zip");
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_STREAM, uri);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);

        PackageManager pm = mContext.getPackageManager();

        for (String pkg : mPreferredFileManagers) {
            Intent targeted = new Intent(intent);
            targeted.setPackage(pkg);
            if (targeted.resolveActivity(pm) != null) {
                mContext.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                mContext.startActivity(targeted);
                return;
            }
        }

        mContext.startActivity(Intent.createChooser(intent, mContext.getString(R.string.app_backup)));
    }

    /**
     * NOTE: The file picker relies on apps that support the Storage Access Framework (SAF).
     * At the moment, no known third-party file manager properly supports selecting ZIP
     * archives through this API, so the backup file may not appear in the picker.
     */
    public void importAppMediaFolder(Runnable onSuccess) {
        if (VERSION.SDK_INT < 19 || onSuccess == null) {
            return;
        }

        mOnSuccess = onSuccess;

        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.setType("*/*");
        //intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        //intent.addCategory(Intent.CATEGORY_OPENABLE);
        //intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
        //        "application/zip",
        //        "application/x-zip-compressed"
        //});

        ((MotherActivity) mContext).addOnResult(this);

        ((Activity) mContext).startActivityForResult(intent, REQ_PICK_FILES);
    }

    @Override
    public void onResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_PICK_FILES && resultCode == Activity.RESULT_OK) {
            if (data == null) return;

            Uri uri = data.getData();
            if (uri == null && data.getClipData() != null) {
                uri = data.getClipData().getItemAt(0).getUri();
            }

            unpackTempZip(uri, () -> mOnSuccess.run(), this::showRestoreError, null);
        } else if (requestCode == REQ_ALL_FILES_ACCESS) {
            // The settings page always returns RESULT_CANCELED. Show what we have either way.
            Runnable onDone = mOnAllFilesAccess;
            mOnAllFilesAccess = null;
            if (onDone != null) {
                onDone.run();
            }
        }
    }

    /**
     * Every app id's zips in Documents/SmartTubeBackup are readable as plain files
     */
    public boolean hasBackupDirAccess() {
        return hasAllFilesAccess() || hasLegacyBackupDirAccess();
    }

    /**
     * Android 11+: Settings - Apps - Special app access - All files access
     */
    public boolean hasAllFilesAccess() {
        return VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager();
    }

    /**
     * Opens the "All files access" settings page of this app
     * @return false if the page couldn't be shown (onDone won't be called)
     */
    public boolean requestAllFilesAccess(Runnable onDone) {
        if (VERSION.SDK_INT < 30 || !(mContext instanceof MotherActivity)) {
            return false;
        }

        Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", mContext.getPackageName(), null));

        if (intent.resolveActivity(mContext.getPackageManager()) == null) {
            return false;
        }

        mOnAllFilesAccess = onDone;
        ((MotherActivity) mContext).addOnResult(this);

        try {
            ((Activity) mContext).startActivityForResult(intent, REQ_ALL_FILES_ACCESS);
        } catch (ActivityNotFoundException e) {
            mOnAllFilesAccess = null;
            return false;
        }

        return true;
    }

    /**
     * Legacy storage (targetSdk &lt; 29) + the storage permission
     */
    public boolean hasLegacyBackupDirAccess() {
        return hasLegacyStorage() && (VERSION.SDK_INT < 23 ||
                mContext.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED);
    }

    public boolean hasLegacyStorage() {
        return VERSION.SDK_INT < 29 || Environment.isExternalStorageLegacy();
    }

    /**
     * The zip another app sent or opened with this one, unpacked off the main thread, then the restore dialog
     *
     * @param onDone on the main thread, once the dialog is asked for or the user is told why not
     */
    public void handleIncomingZip(Intent intent, Runnable onDone) {
        if (intent == null) {
            onDone.run();
            return;
        }

        IntentExtractor.dropUnreadableExtras(intent);

        Uri zipUri = null;

        if (Intent.ACTION_VIEW.equals(intent.getAction())) {
            zipUri = intent.getData();
        } else if (Intent.ACTION_SEND.equals(intent.getAction())) {
            zipUri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
        }

        unpackTempZip(
                zipUri,
                () -> BackupSettingsPresenter.instance(mContext).showLocalRestoreDialogApi30(),
                this::showRestoreError,
                onDone
        );
    }

    /**
     * The zip being unpacked isn't wanted any more (the user left): it changes nothing, and its callbacks aren't called
     */
    public void cancel() {
        mIsCancelled = true;
    }

    private void showRestoreError(Throwable error) {
        MessageHelpers.showLongMessage(mContext, "Failed to restore backup: " + error.getMessage());
    }

    /**
     * Unpacks the zip into /Android/media/&lt;package&gt;/data and deletes it. It takes as long as the zip is big: not on the main thread.
     * The data there before is replaced only once the zip is unpacked whole: it was deleted first, and a restore cut off (9V77788Y #1, an
     * ANR the user ended) left neither.
     *
     * @throws IllegalStateException when it can't be unpacked: the data there before stays
     */
    public void unpackTempZip(File tempZip) {
        if (!tempZip.exists()) {
            return;
        }

        synchronized (sUnpackLock) {
            File mediaDir = FileHelpers.getExternalMediaDirectory(mContext);
            File newDir = new File(mediaDir, NEW_DATA_DIR_NAME);
            // Left by one that was cut off
            FileHelpers.delete(newDir);

            try {
                File newDataDir = new File(newDir, DATA_DIR_NAME);
                // Either a zip with the data folder, or it seems we've packed the contents of the data dir not data itself
                boolean isUnpacked = ZipHelper2.unzip(tempZip, ZipHelper2.hasRootDir(tempZip, DATA_DIR_NAME) ? newDir : newDataDir);

                if (mIsCancelled) {
                    return;
                }

                if (!isUnpacked || !newDataDir.isDirectory()) {
                    throw new IllegalStateException("Can't unpack the zip");
                }

                replaceData(mediaDir, newDataDir);
            } finally {
                FileHelpers.delete(newDir);
                // Delete the temporary ZIP
                tempZip.delete();
            }
        }
    }

    private static void replaceData(File mediaDir, File newDataDir) {
        File dataDir = new File(mediaDir, DATA_DIR_NAME);
        File oldDataDir = new File(mediaDir, OLD_DATA_DIR_NAME);
        FileHelpers.delete(oldDataDir);

        if (dataDir.exists() && !dataDir.renameTo(oldDataDir)) {
            FileHelpers.delete(dataDir);
        }

        if (!newDataDir.renameTo(dataDir)) {
            oldDataDir.renameTo(dataDir);
            throw new IllegalStateException("Can't replace " + dataDir);
        }

        FileHelpers.delete(oldDataDir);
    }

    /**
     * Off the main thread: another app may give the zip slowly, from the network even. 9V77788Y #1: copied on the main thread, the app
     * didn't answer till the user closed it.
     *
     * @param onDone on the main thread, after either of the others. Null for none
     */
    private void unpackTempZip(Uri zipUri, Runnable onSuccess, OnError onError, @Nullable Runnable onDone) {
        if (zipUri == null) {
            MessageHelpers.showLongMessage(mContext, "No ZIP received");

            if (onDone != null) {
                onDone.run();
            }

            return;
        }

        RxHelper.execute(RxHelper.fromCallableNow(() -> {
            unpackTempZip(zipUri);
            return true;
        }), unpacked -> onUnpacked(onSuccess, onDone), error -> {
            error.printStackTrace();
            onUnpacked(() -> onError.onError(error), onDone);
        });
    }

    private void onUnpacked(Runnable callback, @Nullable Runnable onDone) {
        if (mIsCancelled) {
            return;
        }

        callback.run();

        if (onDone != null) {
            onDone.run();
        }
    }

    private void unpackTempZip(Uri zipUri) {
        if (zipUri == null) {
            return;
        }

        // Copy ZIP from URI to the temporary file. Not in the media folder: the zips there are taken for ones the user copied (see
        // BackupAndRestoreManager#getBackupNames).
        File tempZip = null;

        try {
            tempZip = File.createTempFile("restore", ".zip", FileHelpers.getCacheDir(mContext));
            copyUriToFile(zipUri, tempZip);
        } catch (IOException | IllegalStateException e) {
            if (tempZip != null) {
                tempZip.delete(); // a part of it
            }

            throw new IllegalStateException(e.getMessage(), e);
        }

        if (mIsCancelled) {
            tempZip.delete();
            return;
        }

        unpackTempZip(tempZip);
    }

    private void copyUriToDir(Uri uri, File targetDir) {
        try {
            String fileName = getFileName(uri);
            if (fileName == null) fileName = "imported_" + DateHelper.createTimestamp();

            File outFile = new File(targetDir, fileName);

            InputStream in = mContext.getContentResolver().openInputStream(uri);
            OutputStream out = new FileOutputStream(outFile);

            byte[] buffer = new byte[8192];
            int len;
            while ((len = in.read(buffer)) != -1) {
                out.write(buffer, 0, len);
            }

            in.close();
            out.close();

        } catch (Exception e) {
            e.printStackTrace();
            throw new IllegalStateException("Failed to copyUriToDir", e);
        }
    }

    private void copyUriToFile(Uri uri, File outFile) {
        try (InputStream in = mContext.getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(outFile)) {
            byte[] buffer = new byte[8192];
            int len;
            while (!mIsCancelled && (len = in.read(buffer)) != -1) {
                out.write(buffer, 0, len);
            }
        } catch (Exception e) {
            e.printStackTrace();
            throw new IllegalStateException("Failed to copyUriToFile", e);
        }
    }

    private String getFileName(Uri uri) {
        Cursor cursor = mContext.getContentResolver().query(uri, null, null, null, null);
        if (cursor != null) {
            int nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
            cursor.moveToFirst();
            String name = cursor.getString(nameIndex);
            cursor.close();
            return name;
        }
        return null;
    }

    /**
     * Backup zips in Documents/SmartTubeBackup named &lt;app_id&gt;_&lt;timestamp&gt;.zip (any app id), newest first
     */
    public List<String> getBackupZipNames() {
        Map<String, Long> zips = new HashMap<>();

        // Direct access (All files access or legacy storage): sees zips of every app id
        File[] files = getBackupZipDir().listFiles();

        if (files != null) {
            for (File file : files) {
                if (isRestorableZip(file.getName())) {
                    zips.put(file.getName(), file.lastModified());
                }
            }
        }

        // MediaStore: always sees zips made by this app id
        if (VERSION.SDK_INT >= 29) {
            String[] projection = { MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.DATE_MODIFIED };
            String selection = MediaStore.MediaColumns.RELATIVE_PATH + "=?";
            String[] selectionArgs = { Environment.DIRECTORY_DOCUMENTS + "/" + BACKUP_FOLDER_NAME + "/" };

            try (Cursor cursor = mContext.getContentResolver().query(
                    MediaStore.Files.getContentUri("external"), projection, selection, selectionArgs, null)) {
                while (cursor != null && cursor.moveToNext()) {
                    String name = cursor.getString(0);
                    if (isRestorableZip(name) && !zips.containsKey(name)) {
                        zips.put(name, cursor.getLong(1) * 1_000);
                    }
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        }

        List<String> result = new ArrayList<>(zips.keySet());
        Collections.sort(result, (a, b) -> Long.compare(zips.get(b), zips.get(a)));

        return result;
    }

    /**
     * Unpack a zip from Documents/SmartTubeBackup into /Android/media/&lt;package&gt;/data. Not on the main thread (see #unpackTempZip).
     *
     * @return false when it can't be read
     */
    public boolean unpackBackupZip(String zipName) {
        File tempZip = new File(FileHelpers.getExternalMediaDirectory(mContext), zipName);
        File source = new File(getBackupZipDir(), zipName);

        if (tempZip.exists()) {
            tempZip.delete();
        }

        try {
            if (source.canRead()) {
                FileHelpers.copy(source, tempZip);
            } else if (VERSION.SDK_INT >= 29) {
                new MediaStoreFile(mContext, zipName, BACKUP_FOLDER_NAME).copyTo(tempZip);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        if (!tempZip.exists()) {
            return false;
        }

        try {
            unpackTempZip(tempZip);
        } catch (IllegalStateException e) {
            e.printStackTrace();
            return false;
        }

        return true;
    }

    /**
     * Zip name format: &lt;app_id&gt;_&lt;timestamp&gt;.zip, e.g. org.smarttube.stable_20260923-211959.zip or
     * org.smarttube.stable_1742700000000.zip
     */
    public static String getZipPackageName(String zipName) {
        if (zipName == null) {
            return null;
        }

        Matcher matcher = BACKUP_ZIP_PATTERN.matcher(zipName);

        return matcher.matches() ? matcher.group(1) : null;
    }

    private static boolean isRestorableZip(String name) {
        return getZipPackageName(name) != null;
    }

    private static File getBackupZipDir() {
        return new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), BACKUP_FOLDER_NAME);
    }

    /**
     * Keeps the zip just made and the newest others of this app id, in the order of the restore list, up to {@link #MAX_BACKUP_ZIPS}
     */
    private void deleteOldBackupZips(String newZipName) {
        int kept = 1; // the zip just made

        for (String name : getBackupZipNames()) {
            if (name.equals(newZipName) || !mContext.getPackageName().equals(getZipPackageName(name))) {
                continue;
            }

            if (kept < MAX_BACKUP_ZIPS) {
                kept++;
            } else {
                deleteBackupZip(name);
            }
        }
    }

    private void deleteBackupZip(String zipName) {
        if (new File(getBackupZipDir(), zipName).delete() || VERSION.SDK_INT < 29) {
            return;
        }

        // Without direct access: MediaStore, which only deletes the zips this install made
        try {
            new MediaStoreFile(mContext, zipName, BACKUP_FOLDER_NAME).delete();
        } catch (SecurityException e) {
            e.printStackTrace();
        }
    }

    /**
     * &lt;app_id&gt;_&lt;yyyyMMdd-HHmmss&gt;.zip, with the current time
     */
    private String createBackupZipName() {
        return mContext.getPackageName() + "_" + DateHelper.createTimestamp() + ".zip";
    }
}
