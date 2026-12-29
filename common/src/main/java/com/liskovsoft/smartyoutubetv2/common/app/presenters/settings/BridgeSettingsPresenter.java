package com.liskovsoft.smartyoutubetv2.common.app.presenters.settings;

import android.content.Context;

import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsRows;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.base.BasePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.ATVBridgePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.AmazonBridgePresenter;

/**
 * Settings → System → Bridge: the app that takes the place of YouTube's and hands what it's asked for to this one (SmartTube has its
 * install button in About)
 */
public class BridgeSettingsPresenter extends BasePresenter<Void> {
    private BridgeSettingsPresenter(Context context) {
        super(context);
    }

    public static BridgeSettingsPresenter instance(Context context) {
        return new BridgeSettingsPresenter(context);
    }

    public void show() {
        AppDialogPresenter settingsPresenter = AppDialogPresenter.instance(getContext());

        // The panel's only row is a button: it would be pressed right away instead of showing the panel
        settingsPresenter.enableExpandable(false);
        settingsPresenter.showPanel(getContext().getString(R.string.settings_bridge), this::appendRows, null);
    }

    /**
     * The rows of the panel show shows (see SettingsPanel)
     */
    public void appendRows(SettingsRows settingsPresenter) {
        settingsPresenter.appendSingleButton(
                UiOptionItem.from(getContext().getString(R.string.install_bridge), option -> installBridge()));
    }

    /**
     * The one for this device. Each presenter says what it's doing (BridgePresenter#runBridgeInstaller): installing, or why it can't.
     */
    public void installBridge() {
        ATVBridgePresenter atvPresenter = ATVBridgePresenter.instance(getContext());
        atvPresenter.runBridgeInstaller(true);
        atvPresenter.unhold();

        AmazonBridgePresenter amazonPresenter = AmazonBridgePresenter.instance(getContext());
        amazonPresenter.runBridgeInstaller(true);
        amazonPresenter.unhold();
    }
}
