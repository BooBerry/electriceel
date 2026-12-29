package com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs;

import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.PackageManager.NameNotFoundException;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.BrowsePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.base.BasePresenter;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

/**
 * SmartTube's bridge older than 3.5, which "Enable global search" installed in the place of the YouTube app before Electric Eel had a bridge
 * of its own (see BridgePresenter), offered to be uninstalled after the app starts: it opens SmartTube only, so a voice search for YouTube
 * ends on its error (#268). Not with a SmartTube installed: the bridge is that one's then, and works. The bridge 3.5 opens Electric Eel
 * too (#86).
 */
public class BridgeRemovalPresenter extends BasePresenter<Void> {
    private static final String[] BRIDGE_PACKAGES = {"com.google.android.youtube.tv", "com.amazon.firetv.youtube"};
    /**
     * Tells the bridge from the YouTube app, whose package name it has
     */
    @VisibleForTesting
    static final String BRIDGE_ACTIVITY = "com.liskovsoft.amazonsmartyoutubetv.LauncherBridgeActivity";
    /**
     * The first version that opens Electric Eel. By name: the code went down, from 10434 (2.4) to 45 (3.5).
     */
    private static final int[] SUPPORTED_VERSION = {3, 5};
    /**
     * What the bridge 3.4 opens, then what the ones before it did
     */
    private static final String[] SMARTTUBE_PACKAGES = {"org.smarttube.stable", "app.smarttube.fdroid", "org.smarttube.beta",
            "com.armanich.youtube", "com.armanych.youtube", "com.teamsmart.videomanager.tv", "com.liskovsoft.smarttubetv.beta"};
    @VisibleForTesting
    static final String SMARTTUBE_ACTIVITY = "com.liskovsoft.smartyoutubetv2.tv.ui.main.SplashActivity";

    private BridgeRemovalPresenter(Context context) {
        super(context);
    }

    public static BridgeRemovalPresenter instance(Context context) {
        return new BridgeRemovalPresenter(context);
    }

    /**
     * Not over the player or another dialog: offered after the next start then
     */
    public void start() {
        Context context = getContext();

        if (context == null || !GeneralData.instance(context).isBridgeCheckEnabled() || getViewManager().isPlayerInForeground()
                || !Utils.isAppInForegroundFixed() || AppDialogPresenter.instance(context).isDialogShown()) {
            return;
        }

        String bridge = findUselessBridge(context);

        if (bridge != null) {
            // The home screen's, in the language picked for the app: the splash screen is gone by now
            show(BrowsePresenter.instance(context).getContext(), bridge);
        }
    }

    /**
     * @return the bridge's package, null when there's none, or it opens this app, or a SmartTube
     */
    @VisibleForTesting
    @Nullable
    static String findUselessBridge(Context context) {
        String bridge = findPackage(context, BRIDGE_PACKAGES, BRIDGE_ACTIVITY);

        return bridge != null && !isAppSupported(context, bridge)
                && findPackage(context, SMARTTUBE_PACKAGES, SMARTTUBE_ACTIVITY) == null ? bridge : null;
    }

    private static boolean isAppSupported(Context context, String bridge) {
        String version;

        try {
            version = context.getPackageManager().getPackageInfo(bridge, 0).versionName;
        } catch (NameNotFoundException e) { // Uninstalled just now: nothing to offer
            return true;
        }

        if (version == null) {
            return false;
        }

        String[] parts = version.split("\\.");
        int major = Helpers.parseInt(parts, 0, 0);
        int minor = Helpers.parseInt(parts, 1, 0);

        return major > SUPPORTED_VERSION[0] || (major == SUPPORTED_VERSION[0] && minor >= SUPPORTED_VERSION[1]);
    }

    /**
     * Android 11+: only the ones the manifest's queries have. The two packages of the bridge are, and any app with a main screen.
     */
    @Nullable
    private static String findPackage(Context context, String[] packages, String activity) {
        PackageManager manager = context.getPackageManager();

        for (String name : packages) {
            try {
                manager.getActivityInfo(new ComponentName(name, activity), 0);
                return name;
            } catch (NameNotFoundException e) {
                // Not this one
            }
        }

        return null;
    }

    @VisibleForTesting
    void show(Context context, String bridge) {
        GeneralData generalData = GeneralData.instance(context);
        AppDialogPresenter presenter = AppDialogPresenter.instance(context);

        presenter.appendSingleButton(UiOptionItem.from(context.getString(R.string.uninstall_search_bridge),
                context.getString(R.string.uninstall_search_bridge_desc), option -> uninstall(bridge)));
        presenter.appendSingleSwitch(UiOptionItem.from(context.getString(R.string.show_again),
                option -> generalData.setBridgeCheckEnabled(option.isSelected()), generalData.isBridgeCheckEnabled()));
        presenter.showDialog(context.getString(R.string.uninstall_search_bridge));
    }

    /**
     * The system asks to confirm it, and tells how it went. The dialog closes for it (see AppDialogActivity.onUserLeaveHint).
     */
    private void uninstall(String bridge) {
        // The dialog's own activity: the application's context can't open a screen
        Context context = AppDialogPresenter.instance(getContext()).getContext();

        try {
            Helpers.removePackage(context, bridge);
        } catch (ActivityNotFoundException e) { // A system without the uninstall screen
            MessageHelpers.showLongMessage(context, e.getMessage());
        }
    }
}
