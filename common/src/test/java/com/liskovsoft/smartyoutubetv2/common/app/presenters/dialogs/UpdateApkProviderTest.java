package com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.net.Uri;

import androidx.core.content.FileProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

/**
 * The update's apk is downloaded to no_backup/updates (see AppDownloader#APK_DIR), out of the cache Android clears: the installer
 * reads it through the update provider, whose paths (provider_paths.xml) reach it with a files-path of ../no_backup/updates
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class UpdateApkProviderTest {
    @Test
    public void theInstallerCanReadTheApkDownloaded() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        File dir = new File(context.getNoBackupFilesDir(), "updates");
        dir.mkdirs();
        File apk = new File(dir, "update.apk");
        Files.write(apk.toPath(), new byte[] {42});
        // As the merged manifest has it: its authority is of the test's package, not the app's
        ProviderInfo provider = findUpdateProvider(context);
        Robolectric.buildContentProvider(FileProvider.class).create(provider);

        Uri uri = FileProvider.getUriForFile(context, provider.authority, apk);

        assertEquals("content", uri.getScheme());
        assertEquals("/updates/update.apk", uri.getPath());

        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            assertNotNull(in);
            assertEquals(42, in.read());
        }
    }

    private static ProviderInfo findUpdateProvider(Context context) {
        for (PackageInfo info : context.getPackageManager().getInstalledPackages(PackageManager.GET_PROVIDERS)) {
            if (info.providers == null) {
                continue;
            }

            for (ProviderInfo provider : info.providers) {
                if (provider.authority != null && provider.authority.endsWith(".update_provider")) {
                    return provider;
                }
            }
        }

        throw new AssertionError("No update provider in the manifest");
    }
}
