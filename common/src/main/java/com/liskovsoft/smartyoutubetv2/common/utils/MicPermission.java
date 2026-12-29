package com.liskovsoft.smartyoutubetv2.common.utils;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.provider.Settings;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.lifecycle.Lifecycle;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.helpers.PermissionHelpers;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.misc.MotherActivity;

/**
 * The microphone for voice input, asked for each time it's missing: "Ask every time" in the system settings gives it for one
 * visit only. Voice input starts once it's given.<br/>
 * When the system turns it down without asking (refused for good, e.g. "Don't allow" twice, or by a policy), the app's page in
 * the system settings opens: the only place it can be given then.
 */
public final class MicPermission {
    private MicPermission() {
    }

    /**
     * @param onGranted runs at once when the microphone is allowed, otherwise once the prompt allows it
     */
    public static void run(Context context, Runnable onGranted) {
        run(context, onGranted, null);
    }

    /**
     * @param onBack runs after a prompt, whatever its answer, before onGranted or the message: e.g. opens the settings closed for
     *               the prompt again. When the app's page in the system settings opens instead, once the screen that asked is back.
     */
    public static void run(Context context, Runnable onGranted, @Nullable Runnable onBack) {
        if (PermissionHelpers.hasMicPermissions(context)) {
            onGranted.run();
            return;
        }

        // A view's context can be a wrapper of its activity (e.g. a themed one)
        Activity found = Utils.findActivity(context);
        MotherActivity activity = found instanceof MotherActivity ? (MotherActivity) found : null;

        if (activity == null) {
            MessageHelpers.showLongMessage(context, R.string.mic_permission_needed);
            return;
        }

        // False before the first prompt and once it's refused for good, true after a refusal it can still be asked after
        boolean wasAskable = ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.RECORD_AUDIO);

        activity.addOnPermissions((requestCode, permissions, grantResults) -> {
            if (requestCode != PermissionHelpers.REQUEST_MIC) {
                return;
            }

            // Cancelled (e.g. a prompt was open already)
            boolean isCancelled = grantResults.length == 0;
            boolean isGranted = !isCancelled && grantResults[0] == PackageManager.PERMISSION_GRANTED;

            // Turned down without a prompt
            if (!isCancelled && !isGranted && !wasAskable
                    && !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.RECORD_AUDIO)) {
                openAppSettings(activity, onBack);
                return;
            }

            if (onBack != null) {
                onBack.run();
            }

            if (isGranted) {
                // Once the activity is back from the prompt
                Utils.post(onGranted);
            } else if (!isCancelled) {
                MessageHelpers.showMessage(activity, R.string.mic_permission_needed);
            }
        });
        PermissionHelpers.verifyMicPermissions(activity);
    }

    private static void openAppSettings(MotherActivity activity, @Nullable Runnable onBack) {
        MessageHelpers.showLongMessage(activity, R.string.mic_permission_settings);

        try {
            activity.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", activity.getPackageName(), null)));
        } catch (ActivityNotFoundException e) {
            // The message says where it is
            e.printStackTrace();

            if (onBack != null) {
                onBack.run();
            }
            return;
        }

        if (onBack != null) {
            // Posted: the activity still resumes for the answer first, before the page takes its place
            Utils.post(() -> MotherActivity.runWhenScreenBack(() -> {
                // Not over another screen: Home from the page, then e.g. a video opened from the launcher
                if (activity.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)) {
                    onBack.run();
                }
            }));
        }
    }
}
