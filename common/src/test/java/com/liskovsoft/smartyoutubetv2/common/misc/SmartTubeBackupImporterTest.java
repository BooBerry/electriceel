package com.liskovsoft.smartyoutubetv2.common.misc;

import com.liskovsoft.smartyoutubetv2.common.misc.SmartTubeBackupImporter.Found;
import com.liskovsoft.smartyoutubetv2.common.misc.SmartTubeBackupImporter.Root;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SmartTubeBackupImporterTest {
    private static final String ST_ROOT = "data/org.smarttube.stable/Backup/";
    private static final String EE_ROOT = "data/org.cygnusx1.electriceel.stable/Backup/";
    // 2026-11-17 and 2026-11-29
    private static final long OLDER = 1_763_400_000_000L;
    private static final long NEWER = 1_764_400_000_000L;

    // Not /tmp: the module's build dir
    @Rule
    public TemporaryFolder mFolder = new TemporaryFolder(new File("build/tmp"));

    @Before
    public void setUp() {
        new File("build/tmp").mkdirs();
    }

    @Test
    public void smartTubeZipHasOneBackup() throws IOException {
        File zip = zip("st.zip",
                entry(ST_ROOT + "shared_prefs/org.smarttube.stable_preferences.xml", "<map/>", OLDER),
                entry(ST_ROOT + "shared_prefs/yt_service_prefs.xml", "<map/>", OLDER),
                entry(ST_ROOT + "files/app_prefs/general_data", "data", NEWER));

        List<Root> roots = SmartTubeBackupImporter.findRoots(zip);

        assertEquals(1, roots.size());
        assertEquals(ST_ROOT, roots.get(0).path);
        assertEquals("org.smarttube.stable", roots.get(0).packageName);
        // The newest file's (the zip's times are in 2 s steps)
        assertEquals(NEWER / 2000, roots.get(0).timeMs / 2000);
    }

    /**
     * The media folder zipped holds the backups unpacked there before: one of them is stale (seen in an EE zip of 2026-11-17)
     */
    @Test
    public void backupsOfSeveralAppsAreNewestFirst() throws IOException {
        File zip = zip("both.zip",
                entry(ST_ROOT + "shared_prefs/org.smarttube.stable_preferences.xml", "<map/>", OLDER),
                entry(EE_ROOT + "shared_prefs/org.cygnusx1.electriceel.stable_preferences.xml", "<map/>", NEWER));

        List<Root> roots = SmartTubeBackupImporter.findRoots(zip);

        assertEquals(2, roots.size());
        assertEquals("org.cygnusx1.electriceel.stable", roots.get(0).packageName);
        assertEquals(EE_ROOT, roots.get(0).path);
        assertEquals("org.smarttube.stable", roots.get(1).packageName);
    }

    @Test
    public void backupAtTheZipsRootIsFound() throws IOException {
        File zip = zip("flat.zip",
                entry("shared_prefs/com.teamsmart.videomanager.tv_preferences.xml", "<map/>", OLDER),
                entry("files/app_prefs/general_data", "data", OLDER));

        List<Root> roots = SmartTubeBackupImporter.findRoots(zip);

        assertEquals(1, roots.size());
        assertEquals("", roots.get(0).path);
        assertEquals("com.teamsmart.videomanager.tv", roots.get(0).packageName);
    }

    @Test
    public void windowsSeparatorsAreRead() throws IOException {
        File zip = zip("win.zip",
                entry("data\\org.smarttube.stable\\Backup\\shared_prefs\\org.smarttube.stable_preferences.xml", "<map/>", OLDER));

        List<Root> roots = SmartTubeBackupImporter.findRoots(zip);

        assertEquals(1, roots.size());
        assertEquals(ST_ROOT, roots.get(0).path);
    }

    @Test
    public void zipWithoutAppPreferencesHasNoBackup() throws IOException {
        File zip = zip("other.zip",
                // A library's preferences, not an app's
                entry(ST_ROOT + "shared_prefs/com.liskovsoft.appupdatechecker2.preferences.xml", "<map/>", OLDER),
                // Not directly in shared_prefs
                entry(ST_ROOT + "shared_prefs/old/org.smarttube.stable_preferences.xml", "<map/>", OLDER),
                // No app id
                entry("x/shared_prefs/settings_preferences.xml", "<map/>", OLDER),
                entry("photo.jpg", "jpg", OLDER));

        assertTrue(SmartTubeBackupImporter.findRoots(zip).isEmpty());
    }

    @Test(expected = IOException.class)
    public void fileThatIsNoZipFails() throws IOException {
        File file = mFolder.newFile("notes.zip");
        Files.write(file.toPath(), "not a zip".getBytes(StandardCharsets.UTF_8));

        SmartTubeBackupImporter.findRoots(file);
    }

    @Test
    public void extractTakesOnlyTheBackupPicked() throws IOException {
        File zip = zip("both.zip",
                entry(ST_ROOT + "shared_prefs/org.smarttube.stable_preferences.xml", "<map>st</map>", OLDER),
                entry(ST_ROOT + "files/app_prefs/general_data", "st data", OLDER),
                entry(ST_ROOT + "readme.txt", "not restored", OLDER),
                entry(EE_ROOT + "shared_prefs/org.cygnusx1.electriceel.stable_preferences.xml", "<map>ee</map>", NEWER));
        Root smartTube = findRoot(SmartTubeBackupImporter.findRoots(zip), "org.smarttube.stable");
        File target = new File(mFolder.getRoot(), "staging");

        File backupDir = SmartTubeBackupImporter.extract(zip, smartTube, target);

        assertEquals(target, backupDir);
        assertEquals("<map>st</map>", read(new File(target, "shared_prefs/org.smarttube.stable_preferences.xml")));
        assertEquals("st data", read(new File(target, "files/app_prefs/general_data")));
        assertFalse(new File(target, "readme.txt").exists());
        assertFalse(new File(target, "shared_prefs/org.cygnusx1.electriceel.stable_preferences.xml").exists());
        assertEquals(2, countFiles(target));
    }

    @Test
    public void extractReplacesWhatAnEarlierOneLeft() throws IOException {
        File zip = zip("st.zip", entry(ST_ROOT + "shared_prefs/org.smarttube.stable_preferences.xml", "<map/>", OLDER));
        File target = new File(mFolder.getRoot(), "staging");
        File leftover = new File(target, "shared_prefs/org.smarttube.beta_preferences.xml");
        leftover.getParentFile().mkdirs();
        Files.write(leftover.toPath(), "<map/>".getBytes(StandardCharsets.UTF_8));

        SmartTubeBackupImporter.extract(zip, SmartTubeBackupImporter.findRoots(zip).get(0), target);

        assertFalse(leftover.exists());
        assertTrue(new File(target, "shared_prefs/org.smarttube.stable_preferences.xml").exists());
    }

    @Test
    public void extractBlocksEntriesOutsideTheTarget() throws IOException {
        File zip = zip("slip.zip",
                entry(ST_ROOT + "shared_prefs/org.smarttube.stable_preferences.xml", "<map/>", OLDER),
                entry(ST_ROOT + "files/../../evil.txt", "evil", OLDER));
        File target = new File(mFolder.getRoot(), "staging");

        try {
            SmartTubeBackupImporter.extract(zip, SmartTubeBackupImporter.findRoots(zip).get(0), target);
            fail("The entry out of the target was written");
        } catch (IOException e) {
            // expected
        }

        assertFalse(new File(mFolder.getRoot(), "evil.txt").exists());
    }

    @Test
    public void smartTubeZipNames() {
        assertTrue(SmartTubeBackupImporter.isSmartTubeZipName("org.smarttube.stable_1742700000000.zip"));
        assertTrue(SmartTubeBackupImporter.isSmartTubeZipName("org.smarttube.stable_20260923-211959.zip"));
        assertTrue(SmartTubeBackupImporter.isSmartTubeZipName("org.smarttube.stable_20260923-211959 (1).zip"));
        assertTrue(SmartTubeBackupImporter.isSmartTubeZipName("backup_com.teamsmart.videomanager.tv.zip"));
        assertTrue(SmartTubeBackupImporter.isSmartTubeZipName("com.liskovsoft.smarttubetv.beta_1742700000000.ZIP"));
        assertTrue(SmartTubeBackupImporter.isSmartTubeZipName("SmartTubeBackup.zip"));

        assertFalse(SmartTubeBackupImporter.isSmartTubeZipName("org.cygnusx1.electriceel.stable_20261117-180744.zip"));
        assertFalse(SmartTubeBackupImporter.isSmartTubeZipName("photos.zip"));
        assertFalse(SmartTubeBackupImporter.isSmartTubeZipName("org.smarttube.stable_preferences.xml"));
    }

    @Test
    public void packageNameOfAZipName() {
        assertEquals("org.smarttube.beta", SmartTubeBackupImporter.getPackageName("org.smarttube.beta_1742700000000.zip"));
        assertEquals("com.liskovsoft.smarttubetv.beta",
                SmartTubeBackupImporter.getPackageName("backup_com.liskovsoft.smarttubetv.beta.zip"));
        assertNull(SmartTubeBackupImporter.getPackageName("SmartTubeBackup.zip"));
    }

    @Test
    public void backupsInTheStorageAreSmartTubesNewestFirst() throws IOException {
        File storage = mFolder.newFolder("storage");
        File millisZip = touch(new File(storage, "Documents/SmartTubeBackup/org.smarttube.stable_1742700000000.zip"), OLDER);
        touch(new File(storage, "Documents/SmartTubeBackup/org.cygnusx1.electriceel.stable_20261117-180744.zip"), NEWER);
        File downloaded = touch(new File(storage, "Download/com.teamsmart.videomanager.tv_20260501-101010 (1).zip"), OLDER - 1000);
        File legacyZip = touch(new File(storage, "SmartTubeBackup.zip"), OLDER - 2000);
        File unpacked = new File(storage, "Android/media/org.smarttube.beta/data/org.smarttube.beta/Backup");
        touch(new File(unpacked, "shared_prefs/org.smarttube.beta_preferences.xml"), NEWER);
        // No preferences: no backup
        touch(new File(storage, "data/org.smarttube.stable/Backup/files/app_prefs/general_data"), NEWER);
        touch(new File(storage, "Download/photos.zip"), NEWER);

        List<Found> backups = SmartTubeBackupImporter.findBackups(storage);

        assertEquals(4, backups.size());
        assertEquals(unpacked.getAbsolutePath(), backups.get(0).file.getAbsolutePath());
        assertTrue(backups.get(0).isDirectory());
        assertEquals("org.smarttube.beta", backups.get(0).packageName);
        assertEquals(millisZip.getAbsolutePath(), backups.get(1).file.getAbsolutePath());
        assertEquals("org.smarttube.stable", backups.get(1).packageName);
        assertEquals(downloaded.getAbsolutePath(), backups.get(2).file.getAbsolutePath());
        assertEquals("com.teamsmart.videomanager.tv", backups.get(2).packageName);
        assertEquals(legacyZip.getAbsolutePath(), backups.get(3).file.getAbsolutePath());
        assertNull(backups.get(3).packageName);
    }

    @Test
    public void storageWithoutBackupsHasNone() throws IOException {
        assertTrue(SmartTubeBackupImporter.findBackups(mFolder.newFolder("empty")).isEmpty());
        assertTrue(SmartTubeBackupImporter.findBackups(new File(mFolder.getRoot(), "missing")).isEmpty());
    }

    private static Root findRoot(List<Root> roots, String packageName) {
        for (Root root : roots) {
            if (root.packageName.equals(packageName)) {
                return root;
            }
        }

        throw new AssertionError("No backup of " + packageName);
    }

    private static String[] entry(String name, String content, long timeMs) {
        return new String[] {name, content, String.valueOf(timeMs)};
    }

    private File zip(String name, String[]... entries) throws IOException {
        File zip = new File(mFolder.getRoot(), name);

        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip))) {
            for (String[] entry : entries) {
                ZipEntry zipEntry = new ZipEntry(entry[0]);
                zipEntry.setTime(Long.parseLong(entry[2]));
                out.putNextEntry(zipEntry);
                out.write(entry[1].getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }

        return zip;
    }

    private static File touch(File file, long timeMs) throws IOException {
        file.getParentFile().mkdirs();
        Files.write(file.toPath(), "x".getBytes(StandardCharsets.UTF_8));
        assertTrue(file.setLastModified(timeMs));

        return file;
    }

    private static String read(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static int countFiles(File dir) {
        List<File> pending = new ArrayList<>();
        pending.add(dir);
        int count = 0;

        while (!pending.isEmpty()) {
            File current = pending.remove(pending.size() - 1);
            File[] children = current.listFiles();

            if (children == null) {
                count++;
                continue;
            }

            for (File child : children) {
                pending.add(child);
            }
        }

        return count;
    }
}
