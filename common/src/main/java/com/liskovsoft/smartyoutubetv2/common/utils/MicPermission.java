package com.liskovsoft.smartyoutubetv2.common.utils;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.provider.Settings;
import androidx.core.app.ActivityCompat;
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
        if (PermissionHelpers.hasMicPermissions(context)) {
            onGranted.run();
            return;
        }

        MotherActivity activity = findActivity(context);

        if (activity == null) {
            MessageHelpers.showLongMessage(context, R.string.mic_permission_needed);
            return;
        }

        // False before the first prompt and once it's refused for good, true after a refusal it can still be asked after
        boolean wasAskable = ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.RECORD_AUDIO);

        activity.addOnPermissions((requestCode, permissions, grantResults) -> {
            // Another request, or this one cancelled (e.g. a prompt was open already)
            if (requestCode != PermissionHelpers.REQUEST_MIC || grantResults.length == 0) {
                return;
            }

            if (grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                // Once the activity is back from the prompt
                Utils.post(onGranted);
            } else if (!wasAskable && !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.RECORD_AUDIO)) {
                // Turned down without a prompt
                openAppSettings(activity);
            } else {
                MessageHelpers.showMessage(activity, R.string.mic_permission_needed);
            }
        });
        PermissionHelpers.verifyMicPermissions(activity);
    }

    /**
     * A view's context can be a wrapper of its activity (e.g. a themed one)
     */
    private static MotherActivity findActivity(Context context) {
        while (context instanceof ContextWrapper) {
            if (context instanceof MotherActivity) {
                return (MotherActivity) context;
            }

            context = ((ContextWrapper) context).getBaseContext();
        }

        return null;
    }

    private static void openAppSettings(Activity activity) {
        MessageHelpers.showLongMessage(activity, R.string.mic_permission_settings);

        try {
            activity.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", activity.getPackageName(), null)));
        } catch (ActivityNotFoundException e) {
            // The message says where it is
            e.printStackTrace();
        }
    }
}
