package com.liskovsoft.smartyoutubetv2.common.misc;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;

import com.liskovsoft.sharedutils.helpers.AppInfoHelpers;
import com.liskovsoft.sharedutils.helpers.PermissionHelpers;
import com.liskovsoft.smartyoutubetv2.common.R;

/**
 * A backup's zip that another app sends or opens with this one. It stays, showing that it works, till the zip is copied and unpacked (see
 * BackupAndRestoreHelper#handleIncomingZip): the app usually has no other screen then, and one without any may be ended by the system.
 * Closed by the user before, the zip is let go.
 */
public class BackupReceiverActivity extends Activity {
    private static final int BACKGROUND_COLOR = 0xCC000000;
    private BackupAndRestoreHelper mRestoreHelper;
    private Runnable mPendingHandler;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        mRestoreHelper = new BackupAndRestoreHelper(this);
        showProgress();

        // Android 11+ (API 30+) removed the need for storage permission
        // when accessing files via content:// URIs. Apps are granted temporary
        // access to the URI by the sender, so you can read the file without
        // READ_EXTERNAL_STORAGE.
        if (PermissionHelpers.hasStoragePermissions(this) || AppInfoHelpers.getRealSdkVersion(this) > 29) {
            restoreData(getIntent());
        } else {
            mPendingHandler = () -> restoreData(getIntent());
            PermissionHelpers.verifyStoragePermissions(this);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);

        restoreData(intent);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();

        // Closed before it was done. Made again (e.g. another display size), the next one starts it over.
        mRestoreHelper.cancel();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        if (requestCode == PermissionHelpers.REQUEST_EXTERNAL_STORAGE) {
            if (grantResults.length >= 1 && grantResults[0] == PackageManager.PERMISSION_GRANTED && mPendingHandler != null) {
                mPendingHandler.run();
                mPendingHandler = null;
            } else {
                finish();
            }
        }
    }

    private void restoreData(Intent intent) {
        mRestoreHelper.handleIncomingZip(intent, this::finish);
    }

    private void showProgress() {
        int padding = Math.round(16 * getResources().getDisplayMetrics().density);
        TextView text = new TextView(this);
        text.setText(R.string.wait_data_loading);
        text.setTextColor(Color.WHITE);
        text.setPadding(padding, padding, padding, padding);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER);
        layout.setBackgroundColor(BACKGROUND_COLOR);
        layout.addView(new ProgressBar(this), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        layout.addView(text, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        setContentView(layout);
    }
}
