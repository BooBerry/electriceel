package com.liskovsoft.smartyoutubetv2.common.screenshots;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.annotation.WorkerThread;

import com.liskovsoft.sharedutils.helpers.PermissionHelpers;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * The screenshots kept on the device: Pictures/&lt;the app's name&gt;, e.g. Pictures/Electric Eel, where the system's photo pickers
 * and file managers find them (see Screenshots). Android 10+ writes there through MediaStore with no permission; Android 7-9 needs
 * the storage permission (see #needsPermission).
 */
public final class PicturesFolder {
    static final String MIME_TYPE = "image/png";

    /**
     * A screenshot in the folder
     */
    public static final class Shot {
        public final String name;
        /**
         * When it was saved
         */
        public final long timeMs;
        /**
         * Android 10+
         */
        @Nullable
        final Uri uri;
        /**
         * Android 7-9
         */
        @Nullable
        final File file;

        Shot(String name, long timeMs, @Nullable Uri uri, @Nullable File file) {
            this.name = name;
            this.timeMs = timeMs;
            this.uri = uri;
            this.file = file;
        }
    }

    private PicturesFolder() {
    }

    /**
     * The app's name, e.g. "Electric Eel", "Electric Eel beta"
     */
    public static String getFolderName(Context context) {
        CharSequence label = context.getApplicationInfo().loadLabel(context.getPackageManager());
        // Not a path: a name with a slash would be folders
        String name = label.toString().replace('/', ' ').trim();

        return name.isEmpty() ? context.getPackageName() : name;
    }

    /**
     * As the user sees it, e.g. "Pictures/Electric Eel"
     */
    public static String getPath(Context context) {
        return Environment.DIRECTORY_PICTURES + "/" + getFolderName(context);
    }

    /**
     * Android 7-9 writes to and reads the folder with the storage permission only
     */
    public static boolean needsPermission(Context context) {
        return Build.VERSION.SDK_INT < 29 && !PermissionHelpers.hasStoragePermissions(context);
    }

    /**
     * A copy of the PNG, as name
     */
    @WorkerThread
    static void save(Context context, File png, String name) throws IOException {
        if (Build.VERSION.SDK_INT >= 29) {
            saveToMediaStore(context, png, name);
        } else {
            saveToFolder(context, png, name);
        }
    }

    @RequiresApi(29)
    private static void saveToMediaStore(Context context, File png, String name) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
        values.put(MediaStore.Images.Media.MIME_TYPE, MIME_TYPE);
        values.put(MediaStore.Images.Media.RELATIVE_PATH, getPath(context) + "/");
        // Not seen by other apps till it's written
        values.put(MediaStore.Images.Media.IS_PENDING, 1);

        Uri uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);

        if (uri == null) {
            throw new IOException("Can't create " + getPath(context) + "/" + name);
        }

        try {
            try (InputStream in = new FileInputStream(png); OutputStream out = resolver.openOutputStream(uri)) {
                if (out == null) {
                    throw new IOException("Can't write " + getPath(context) + "/" + name);
                }

                copy(in, out);
            }

            values.clear();
            values.put(MediaStore.Images.Media.IS_PENDING, 0);
            resolver.update(uri, values, null, null);
        } catch (IOException | RuntimeException e) {
            // Not left half written
            resolver.delete(uri, null, null);
            throw e;
        }
    }

    private static void saveToFolder(Context context, File png, String name) throws IOException {
        File folder = getFolder(context);

        if (!folder.isDirectory() && !folder.mkdirs()) {
            throw new IOException("Can't create " + getPath(context));
        }

        File target = new File(folder, name);
        String baseName = name.endsWith(".png") ? name.substring(0, name.length() - ".png".length()) : name;

        // Two in the same second: not one over the other (MediaStore does the same on Android 10+)
        for (int i = 1; target.exists(); i++) {
            target = new File(folder, baseName + " (" + i + ").png");
        }

        try (InputStream in = new FileInputStream(png); OutputStream out = new FileOutputStream(target)) {
            copy(in, out);
        } catch (IOException e) {
            target.delete();
            throw e;
        }

        // Seen by the photo pickers
        MediaScannerConnection.scanFile(context, new String[] {target.getAbsolutePath()}, new String[] {MIME_TYPE}, null);
    }

    /**
     * The newest first. Android 10+ lists the ones this install saved; the ones before a reinstall are another app's to Android.
     */
    @WorkerThread
    public static List<Shot> list(Context context) {
        return Build.VERSION.SDK_INT >= 29 ? listMediaStore(context) : listFolder(context);
    }

    @RequiresApi(29)
    private static List<Shot> listMediaStore(Context context) {
        List<Shot> result = new ArrayList<>();
        Uri collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        String[] projection = {MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.DATE_ADDED};
        String selection = MediaStore.Images.Media.RELATIVE_PATH + " = ?";
        String[] args = {getPath(context) + "/"};

        try (Cursor cursor = context.getContentResolver().query(collection, projection, selection, args,
                MediaStore.Images.Media.DATE_ADDED + " DESC")) {
            if (cursor == null) {
                return result;
            }

            int idColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID);
            int nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME);
            int addedColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED);

            while (cursor.moveToNext()) {
                String name = cursor.getString(nameColumn);

                if (name == null) {
                    continue;
                }

                // Seconds
                long timeMs = cursor.getLong(addedColumn) * 1_000;
                result.add(new Shot(name, timeMs, ContentUris.withAppendedId(collection, cursor.getLong(idColumn)), null));
            }
        } catch (RuntimeException e) {
            // SecurityException, a provider that's gone: nothing to list
        }

        return result;
    }

    private static List<Shot> listFolder(Context context) {
        File[] files = getFolder(context).listFiles(file -> file.isFile() && file.getName().toLowerCase(Locale.ROOT).endsWith(".png"));

        if (files == null) {
            return Collections.emptyList();
        }

        Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        List<Shot> result = new ArrayList<>();

        for (File file : files) {
            result.add(new Shot(file.getName(), file.lastModified(), null, file));
        }

        return result;
    }

    /**
     * A copy in the app's cache, to upload (see Screenshots#getCacheFolder)
     */
    @WorkerThread
    static File copyToCache(Context context, Shot shot) throws IOException {
        // A name of its own: the same screenshot uploaded twice at once would write over the copy the first is uploading
        File copy = File.createTempFile("upload-", ".png", Screenshots.getCacheFolder(context));

        try (InputStream in = open(context, shot); OutputStream out = new FileOutputStream(copy)) {
            copy(in, out);
        } catch (IOException e) {
            copy.delete();
            throw e;
        }

        return copy;
    }

    private static InputStream open(Context context, Shot shot) throws IOException {
        if (shot.uri != null) {
            InputStream in = context.getContentResolver().openInputStream(shot.uri);

            if (in == null) {
                throw new IOException("Can't read " + shot.name);
            }

            return in;
        }

        if (shot.file != null) {
            return new FileInputStream(shot.file);
        }

        throw new IOException("Can't read " + shot.name);
    }

    /**
     * @throws SecurityException Android 10+, for one this install didn't save
     */
    @WorkerThread
    public static void delete(Context context, Shot shot) throws IOException {
        if (shot.uri != null) {
            if (context.getContentResolver().delete(shot.uri, null, null) <= 0) {
                throw new IOException("Can't delete " + shot.name);
            }
            return;
        }

        if (shot.file != null) {
            if (shot.file.exists() && !shot.file.delete()) {
                throw new IOException("Can't delete " + shot.name);
            }

            // Gone from the photo pickers too
            MediaScannerConnection.scanFile(context, new String[] {shot.file.getAbsolutePath()}, null, null);
        }
    }

    @SuppressWarnings("deprecation")
    private static File getFolder(Context context) {
        return new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), getFolderName(context));
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        int read;

        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
    }
}
