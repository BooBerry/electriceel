package org.cygnusx1.electriceel.bridge;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.PackageManager.NameNotFoundException;
import android.os.Bundle;
import android.util.Log;
import android.widget.Toast;

/**
 * Takes the place of the YouTube app: each flavor installs under the package name of a YouTube app (build.gradle). Whatever is sent
 * to YouTube (the launcher tile, the remote's YouTube button, YouTube links, Assistant and Alexa searches) is handed on to Electric
 * Eel. Shows nothing and finishes at once.
 */
public final class BridgeActivity extends Activity {
    private static final String TAG = "ElectricEelBridge";
    /**
     * Stable first: a beta installed next to it is the one being tried out
     */
    private static final String[] TARGET_PACKAGES = {"org.cygnusx1.electriceel.stable", "org.cygnusx1.electriceel.beta"};
    /**
     * Electric Eel's entry point, named rather than left to its intent filters: those take a search only with a link, so
     * forwarding by package alone would drop a search sent as text. Android TV channels start it by this name too.
     */
    private static final String TARGET_ACTIVITY = "com.liskovsoft.smartyoutubetv2.tv.ui.main.SplashActivity";
    /**
     * The only incoming flags passed on: access to the content that came with the intent, which only the bridge was granted
     */
    private static final int URI_GRANT_FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        forward(getIntent());
        finish();
    }

    private void forward(Intent incoming) {
        // toString, not toUri: it doesn't read the extras
        Log.d(TAG, "Received " + incoming);

        ComponentName target = findTarget();

        if (target == null) {
            showMessage(R.string.app_missing);
            return;
        }

        Intent outgoing = createForwardIntent(incoming, target);
        // Android 11 and 12 look for an extra of autofill's in the intent of the activity that starts another one, which reads all of its
        // extras: one of a class only the sender knows ended the bridge (BadParcelableException)
        setIntent(new Intent());

        try {
            startActivity(outgoing);
        } catch (ActivityNotFoundException | SecurityException e) {
            Log.e(TAG, "Couldn't start " + target, e);
            showMessage(R.string.app_cannot_open);
        }
    }

    /**
     * The entry point of the first Electric Eel that is installed and enabled, null if there's none
     */
    private ComponentName findTarget() {
        PackageManager manager = getPackageManager();

        for (String targetPackage : TARGET_PACKAGES) {
            ComponentName component = new ComponentName(targetPackage, TARGET_ACTIVITY);

            try {
                // Without MATCH_DISABLED_COMPONENTS, a disabled app or activity isn't found either
                manager.getActivityInfo(component, 0);
                return component;
            } catch (NameNotFoundException e) {
                // Not this one: try the next
            }
        }

        return null;
    }

    /**
     * A copy of what YouTube was sent, addressed to Electric Eel. The copy keeps the action, link, type, categories, extras and
     * attached content as they came. The extras aren't read or added to, so they stay parcelled: one of a class only the sender
     * knows can't break the bridge.<br/>
     * No bridge_package_name extra: with it, Electric Eel would show this package's app_icon as its browse badge
     * (SplashPresenter#applyNewIntent) in place of the theme's logo, so the badge would differ by how the app was opened.
     */
    private Intent createForwardIntent(Intent incoming, ComponentName target) {
        Intent outgoing = new Intent(incoming);

        // Addressed by its component alone: the package (YouTube's) and any selector were for the bridge
        outgoing.setPackage(null);
        outgoing.setSelector(null);
        outgoing.setComponent(target);

        if (outgoing.getAction() == null) {
            outgoing.setAction(Intent.ACTION_MAIN);
        }

        // Not the launcher's task flags: those were for starting the bridge
        outgoing.setFlags((incoming.getFlags() & URI_GRANT_FLAGS) | Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);

        return outgoing;
    }

    private void showMessage(int messageResId) {
        // The application's: the activity is finishing
        Toast.makeText(getApplicationContext(), messageResId, Toast.LENGTH_LONG).show();
    }
}
