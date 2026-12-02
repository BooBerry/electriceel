package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;
import android.net.Uri;

import androidx.annotation.Nullable;

import com.liskovsoft.sharedutils.helpers.FileHelpers;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

/**
 * SmartTube's backups, for their restore here (see SmartTubeRestorePresenter). SmartTube keeps them in places and under names
 * the restore of this app's own backups doesn't look for:
 * <ul>
 *     <li>Android 11+: a zip in Documents/SmartTubeBackup named &lt;app_id&gt;_&lt;time&gt;.zip, the time in ms until 2026-04-29 and
 *     yyyyMMdd-HHmmss since, and the name the first backup got is kept for all the ones after it. Another app sees it only with All
 *     files access (it's SmartTube's file).</li>
 *     <li>Android 11+: the same backup unpacked in its media folder, Android/media/&lt;app_id&gt;/data/&lt;app_id&gt;/Backup, and before
 *     2026-03-23 a zip there, backup_&lt;app_id&gt;.zip.</li>
 *     <li>Android 10 and older: the folder data/&lt;app_id&gt;/Backup in the storage, and SmartTubeBackup.zip next to it.</li>
 *     <li>A zip copied by the user, e.g. to Download.</li>
 * </ul>
 * A backup is the folder that holds shared_prefs (with &lt;app_id&gt;_preferences.xml in it) and files. In a zip it's found under
 * whatever folders it is, and a zip can hold several: the media folder zipped holds the backups unpacked there before too.
 */
public class SmartTubeBackupImporter {
    private static final String SHARED_PREFS_DIR = "shared_prefs/";
    private static final String FILES_DIR = "files/";
    private static final String PREFERENCES_SUFFIX = "_preferences.xml";
    private static final String ZIP_EXT = ".zip";
    private static final String BACKUP_DIR = "Backup";
    // The zip the restore reads (a copy of the one picked) and the backup taken out of it
    private static final String TEMP_ZIP_NAME = "smarttube_restore.zip";
    private static final String STAGING_DIR_NAME = "smarttube_restore";

    /**
     * A zip or a backup folder found in the storage
     */
    public static final class Found {
        public final File file;
        /**
         * SmartTube's app id the name tells, null when it doesn't (e.g. SmartTubeBackup.zip): the zip tells it
         */
        @Nullable
        public final String packageName;
        public final long timeMs;

        Found(File file, @Nullable String packageName, long timeMs) {
            this.file = file;
            this.packageName = packageName;
            this.timeMs = timeMs;
        }

        public boolean isDirectory() {
            return file.isDirectory();
        }
    }

    /**
     * A backup in a zip
     */
    public static final class Root {
        /**
         * Where it is in the zip: "" or a path that ends with /, e.g. data/org.smarttube.stable/Backup/
         */
        public final String path;
        /**
         * The app id of its &lt;app_id&gt;_preferences.xml
         */
        public final String packageName;
        /**
         * Its newest file's
         */
        public final long timeMs;

        Root(String path, String packageName, long timeMs) {
            this.path = path;
            this.packageName = packageName;
            this.timeMs = timeMs;
        }
    }

    /**
     * SmartTube's backups in the storage, newest first: the ones the app can read (all of them with All files access or the storage
     * permission of Android 10 and older; on Android 11+ without it, none: they're SmartTube's files)
     *
     * @param storageDir the root of the storage, e.g. /storage/emulated/0
     */
    public static List<Found> findBackups(File storageDir) {
        Map<String, Found> result = new LinkedHashMap<>();
        File documentsDir = new File(storageDir, "Documents");

        addZips(result, new File(documentsDir, BackupAndRestoreHelper.BACKUP_FOLDER_NAME));
        addZips(result, documentsDir);
        addZips(result, new File(storageDir, "Download"));
        addZips(result, storageDir);

        for (String packageName : Utils.KNOWN_PACKAGES) {
            File mediaDir = new File(storageDir, "Android/media/" + packageName);
            addZips(result, mediaDir);
            addDir(result, new File(mediaDir, "data/" + packageName + "/" + BACKUP_DIR), packageName);
            addDir(result, new File(storageDir, "data/" + packageName + "/" + BACKUP_DIR), packageName);
        }

        List<Found> backups = new ArrayList<>(result.values());
        Collections.sort(backups, (a, b) -> Long.compare(b.timeMs, a.timeMs));

        return backups;
    }

    private static void addZips(Map<String, Found> result, File dir) {
        File[] files = dir.listFiles();

        if (files == null) {
            return;
        }

        for (File file : files) {
            String name = file.getName();

            if (file.isFile() && isSmartTubeZipName(name)) {
                result.put(file.getAbsolutePath(), new Found(file, getPackageName(name), file.lastModified()));
            }
        }
    }

    private static void addDir(Map<String, Found> result, File dir, String packageName) {
        if (hasPreferences(dir)) {
            result.put(dir.getAbsolutePath(), new Found(dir, packageName, getNewestTime(dir)));
        }
    }

    /**
     * A zip named after one of SmartTube's app ids (&lt;app_id&gt;_&lt;time&gt;.zip, backup_&lt;app_id&gt;.zip, a copy's "name (1).zip"...) or
     * after SmartTube (SmartTubeBackup.zip)
     */
    static boolean isSmartTubeZipName(String name) {
        String lowerName = name.toLowerCase(Locale.ROOT);

        return lowerName.endsWith(ZIP_EXT) && (getPackageName(name) != null || lowerName.startsWith("smarttube"));
    }

    /**
     * The SmartTube app id in the name, the longest one if several match
     */
    @Nullable
    static String getPackageName(String name) {
        String result = null;

        for (String packageName : Utils.KNOWN_PACKAGES) {
            if (name.contains(packageName) && (result == null || packageName.length() > result.length())) {
                result = packageName;
            }
        }

        return result;
    }

    public static boolean isSmartTubePackage(@Nullable String packageName) {
        for (String knownPackage : Utils.KNOWN_PACKAGES) {
            if (knownPackage.equals(packageName)) {
                return true;
            }
        }

        return false;
    }

    private static boolean hasPreferences(File backupDir) {
        String[] names = new File(backupDir, SHARED_PREFS_DIR).list();

        if (names == null) {
            return false;
        }

        for (String name : names) {
            if (getPreferencesPackage(name) != null) {
                return true;
            }
        }

        return false;
    }

    private static long getNewestTime(File dir) {
        long result = 0;

        for (File file : FileHelpers.listFileTree(dir)) {
            result = Math.max(result, file.lastModified());
        }

        return result;
    }

    /**
     * The backups in the zip, newest first. Empty: none (not a backup, or not a zip).
     */
    public static List<Root> findRoots(File zip) throws IOException {
        // The app id of each root, in the zip's order
        Map<String, String> packages = new LinkedHashMap<>();
        List<String> names = new ArrayList<>();
        List<Long> times = new ArrayList<>();

        try (ZipFile zipFile = new ZipFile(zip)) {
            Enumeration<? extends ZipEntry> entries = zipFile.entries();

            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = normalize(entry.getName());
                names.add(name);
                times.add(entry.getTime());

                int prefsIndex = getSharedPrefsIndex(name);

                if (prefsIndex == -1 || entry.isDirectory()) {
                    continue;
                }

                String fileName = name.substring(prefsIndex + SHARED_PREFS_DIR.length());
                String packageName = fileName.contains("/") ? null : getPreferencesPackage(fileName);

                if (packageName == null) {
                    continue;
                }

                String root = name.substring(0, prefsIndex);
                String current = packages.get(root);

                // SmartTube's own one, if the root has the preferences of several apps
                if (current == null || (!isSmartTubePackage(current) && isSmartTubePackage(packageName))) {
                    packages.put(root, packageName);
                }
            }
        }

        List<Root> result = new ArrayList<>();

        for (Map.Entry<String, String> root : packages.entrySet()) {
            long timeMs = 0;

            for (int i = 0; i < names.size(); i++) {
                if (names.get(i).startsWith(root.getKey())) {
                    timeMs = Math.max(timeMs, times.get(i));
                }
            }

            result.add(new Root(root.getKey(), root.getValue(), timeMs));
        }

        Collections.sort(result, (a, b) -> Long.compare(b.timeMs, a.timeMs));

        return result;
    }

    /**
     * Where shared_prefs/ starts in the entry's path: at the start or after a /. -1: not in it.
     */
    private static int getSharedPrefsIndex(String name) {
        if (name.startsWith(SHARED_PREFS_DIR)) {
            return 0;
        }

        int index = name.indexOf("/" + SHARED_PREFS_DIR);

        return index != -1 ? index + 1 : -1;
    }

    /**
     * The app id of &lt;app_id&gt;_preferences.xml, null for another file
     */
    @Nullable
    private static String getPreferencesPackage(String fileName) {
        if (!fileName.endsWith(PREFERENCES_SUFFIX)) {
            return null;
        }

        String packageName = fileName.substring(0, fileName.length() - PREFERENCES_SUFFIX.length());

        // An app id has a dot, e.g. not the preferences of a library
        return packageName.contains(".") ? packageName : null;
    }

    /**
     * Zips made on Windows can have \ between the folders
     */
    private static String normalize(String name) {
        return name.replace('\\', '/');
    }

    /**
     * Takes the backup out of the zip: its shared_prefs and files, the ones the restore copies (see BackupAndRestoreManager#restoreFromDir)
     *
     * @return the folder of it
     */
    public static File extract(File zip, Root root, File targetDir) throws IOException {
        if (targetDir.exists()) {
            FileHelpers.delete(targetDir);
        }

        if (!targetDir.mkdirs()) {
            throw new IOException("Can't create " + targetDir.getAbsolutePath());
        }

        String canonicalTarget = targetDir.getCanonicalPath() + File.separator;

        try (ZipFile zipFile = new ZipFile(zip)) {
            Enumeration<? extends ZipEntry> entries = zipFile.entries();

            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = normalize(entry.getName());

                if (!name.startsWith(root.path)) {
                    continue;
                }

                String relativeName = name.substring(root.path.length());

                if (!relativeName.startsWith(SHARED_PREFS_DIR) && !relativeName.startsWith(FILES_DIR)) {
                    continue;
                }

                File out = new File(targetDir, relativeName);

                // Zip Slip: a ../ in the name
                if (!out.getCanonicalPath().startsWith(canonicalTarget)) {
                    throw new IOException("Blocked zip entry: " + entry.getName());
                }

                if (entry.isDirectory() || relativeName.endsWith("/")) {
                    out.mkdirs();
                    continue;
                }

                File parent = out.getParentFile();

                if (parent != null) {
                    parent.mkdirs();
                }

                try (InputStream in = zipFile.getInputStream(entry); OutputStream os = new FileOutputStream(out)) {
                    copy(in, os);
                }
            }
        }

        return targetDir;
    }

    /**
     * A zip the user picked (a content:// of a file manager): copied to the cache, as a zip is read from a file
     *
     * @throws ZipException not a zip: it isn't copied (any file can be picked, e.g. a video of GBs)
     */
    public static File copyToCache(Context context, Uri uri) throws IOException {
        File zip = getTempZip(context);

        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) {
                throw new IOException("Can't read " + uri);
            }

            // A zip starts with PK
            int first = in.read();
            int second = first != -1 ? in.read() : -1;

            if (first != 'P' || second != 'K') {
                throw new ZipException("Not a zip: " + uri);
            }

            try (OutputStream out = new FileOutputStream(zip)) {
                out.write(first);
                out.write(second);
                copy(in, out);
            }
        }

        return zip;
    }

    public static File getTempZip(Context context) {
        return new File(context.getCacheDir(), TEMP_ZIP_NAME);
    }

    public static File getStagingDir(Context context) {
        return new File(context.getCacheDir(), STAGING_DIR_NAME);
    }

    /**
     * The copies made for the restore, once it's done or dropped
     */
    public static void cleanUp(Context context) {
        FileHelpers.delete(getTempZip(context));
        FileHelpers.delete(getStagingDir(context));
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[8192];
        int len;

        while ((len = in.read(buffer)) != -1) {
            out.write(buffer, 0, len);
        }
    }
}
