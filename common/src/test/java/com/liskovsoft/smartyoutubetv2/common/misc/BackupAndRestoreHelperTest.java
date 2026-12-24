package com.liskovsoft.smartyoutubetv2.common.misc;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class BackupAndRestoreHelperTest {
    @Test
    public void zipNamedWithTheTimestampIsListed() {
        assertEquals("org.cygnusx1.electriceel.stable",
                BackupAndRestoreHelper.getZipPackageName("org.cygnusx1.electriceel.stable_20261117-180744.zip"));
    }

    /**
     * SmartTube's name until 2026-04-29, kept for its backups after it
     */
    @Test
    public void zipNamedWithTheTimeInMsIsListed() {
        assertEquals("org.smarttube.stable", BackupAndRestoreHelper.getZipPackageName("org.smarttube.stable_1742700000000.zip"));
    }

    @Test
    public void copyOfAZipIsListed() {
        assertEquals("org.smarttube.stable", BackupAndRestoreHelper.getZipPackageName("org.smarttube.stable_20260923-211959 (1).zip"));
    }

    @Test
    public void otherZipsAreNot() {
        assertNull(BackupAndRestoreHelper.getZipPackageName("org.smarttube.stable_123.zip"));
        assertNull(BackupAndRestoreHelper.getZipPackageName("SmartTubeBackup.zip"));
        assertNull(BackupAndRestoreHelper.getZipPackageName("org.smarttube.stable_20260923-211959.zip.part"));
        assertNull(BackupAndRestoreHelper.getZipPackageName(null));
    }
}
