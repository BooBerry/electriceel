package com.liskovsoft.smartyoutubetv2.common.app.presenters.settings;

import android.content.Context;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsRows;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.LegacyAutoFrameRateController;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.AutoFrameRateController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.base.BasePresenter;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;

public class AutoFrameRateSettingsPresenter extends BasePresenter<Void> {
    private final PlayerData mPlayerData;

    public AutoFrameRateSettingsPresenter(Context context) {
        super(context);
        mPlayerData = PlayerData.instance(context);
    }

    public static AutoFrameRateSettingsPresenter instance(Context context) {
        return new AutoFrameRateSettingsPresenter(context);
    }

    public void show() {
        show(() -> {});
    }

    public void show(Runnable onFinish) {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.auto_frame_rate),
                this::appendRows, onFinish);
    }

    /**
     * The rows of the panel show shows (see SettingsPanel)
     */
    public void appendRows(SettingsRows settingsPresenter) {
        appendAutoFrameRateCategory(settingsPresenter);
        appendAutoFrameRatePauseCategory(settingsPresenter);
        appendAutoFrameRateModesCategory(settingsPresenter);
    }

    private void appendAutoFrameRateCategory(SettingsRows settingsPresenter) {
        // The legacy AFR's list has no "Keep the refresh rate after leaving the player" (see ModeSyncManager#keepMode)
        OptionCategory category = PlayerTweaksData.instance(getContext()).isLegacyAfrEnabled()
                ? LegacyAutoFrameRateController.createAutoFrameRateCategory(getContext(), mPlayerData)
                : AutoFrameRateController.createAutoFrameRateCategory(getContext(), mPlayerData);
        settingsPresenter.appendCategory(category);
    }

    private void appendAutoFrameRatePauseCategory(SettingsRows settingsPresenter) {
        // The legacy AFR's list has no "Automatic" (it would be taken as "Never" there, see LegacyAutoFrameRateController#getPauseMs)
        OptionCategory category = PlayerTweaksData.instance(getContext()).isLegacyAfrEnabled()
                ? LegacyAutoFrameRateController.createAutoFrameRatePauseCategory(getContext(), mPlayerData)
                : AutoFrameRateController.createAutoFrameRatePauseCategory(getContext(), mPlayerData);
        settingsPresenter.appendCategory(category);
    }

    private void appendAutoFrameRateModesCategory(SettingsRows settingsPresenter) {
        OptionCategory category = AutoFrameRateController.createAutoFrameRateModesCategory(getContext());
        settingsPresenter.appendCategory(category);
    }
}
