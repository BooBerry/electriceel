package com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs;

import android.content.Context;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.smartyoutubetv2.common.R;

public class ATVBridgePresenter extends BridgePresenter {
    private static final String ATV_YOUTUBE_PKG_NAME = "com.google.android.youtube.tv";
    // Our own bridge (bridge/, flavor androidtv), put there by scripts/release-bridge.sh
    private static final String ATV_BRIDGE_PKG_URL = "https://github.com/cygnusx-1-org/electriceel/releases/download/latest/ElectricEel_ATV_Bridge.apk";
    private static ATVBridgePresenter sInstance;

    public ATVBridgePresenter(Context context) {
        super(context);
    }

    public static ATVBridgePresenter instance(Context context) {
        if (sInstance == null) {
            sInstance = new ATVBridgePresenter(context);
        }

        sInstance.setContext(context);

        return sInstance;
    }

    public void unhold() {
        sInstance = null;
    }

    @Override
    protected String getPackageName() {
        return ATV_YOUTUBE_PKG_NAME;
    }

    @Override
    protected String getPackageUrl() {
        return ATV_BRIDGE_PKG_URL;
    }

    /**
     * Not on a Fire TV, even one with an Android TV launcher installed (e.g. Projectivy): Fire OS sends YouTube to Amazon's package,
     * which AmazonBridgePresenter's bridge takes
     */
    @Override
    protected boolean checkLauncher() {
        return Helpers.isAndroidTVLauncher(getContext()) && !Helpers.isAmazonFireTVDevice();
    }

    /**
     * Neither bridge is for this device, unless it's a Fire TV: AmazonBridgePresenter's is then
     */
    @Override
    protected void onLauncherNotSupported() {
        if (!Helpers.isAmazonFireTVDevice()) {
            MessageHelpers.showLongMessage(getContext(), R.string.bridge_no_launcher);
        }
    }
}
