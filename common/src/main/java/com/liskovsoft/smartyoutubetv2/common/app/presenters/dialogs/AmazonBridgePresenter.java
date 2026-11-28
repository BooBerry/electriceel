package com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs;

import android.content.Context;
import com.liskovsoft.sharedutils.helpers.Helpers;

public class AmazonBridgePresenter extends BridgePresenter {
    private static final String AMAZON_YOUTUBE_PKG_NAME = "com.amazon.firetv.youtube";
    // Our own bridge (bridge/, flavor firetv), put there by scripts/release-bridge.sh
    private static final String AMAZON_BRIDGE_PKG_URL = "https://github.com/cygnusx-1-org/electriceel/releases/download/latest/ElectricEel_FireTV_Bridge.apk";
    private static AmazonBridgePresenter sInstance;

    public AmazonBridgePresenter(Context context) {
        super(context);
    }

    public static AmazonBridgePresenter instance(Context context) {
        if (sInstance == null) {
            sInstance = new AmazonBridgePresenter(context);
        }

        sInstance.setContext(context);

        return sInstance;
    }

    public void unhold() {
        sInstance = null;
    }

    @Override
    protected String getPackageName() {
        return AMAZON_YOUTUBE_PKG_NAME;
    }

    @Override
    protected String getPackageUrl() {
        return AMAZON_BRIDGE_PKG_URL;
    }

    @Override
    protected boolean checkLauncher() {
        return Helpers.isAmazonFireTVDevice();
    }
}
