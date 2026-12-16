package com.liskovsoft.smartyoutubetv2.common.app.presenters.settings;

import android.content.Context;

import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsRows;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.base.BasePresenter;
import com.liskovsoft.smartyoutubetv2.common.prefs.AiSListFilterData;

/**
 * AI filtering: what hides or marks AI videos. AiSList tells them by their channel, from its community lists
 * (see AiSListSettingsPresenter). YouTube's AI label tells them one by one, from YouTube's own "made with AI" label
 * (see AiLabelManager). After the label's menu, the switch of its toast in the player. One quick toggle turns the hiding
 * of both off and on.
 */
public class AiFilteringSettingsPresenter extends BasePresenter<Void> {
    private AiFilteringSettingsPresenter(Context context) {
        super(context);
    }

    public static AiFilteringSettingsPresenter instance(Context context) {
        return new AiFilteringSettingsPresenter(context);
    }

    public void show() {
        show(null);
    }

    public void show(Runnable onFinish) {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.ai_filtering), this::appendRows, onFinish);
    }

    /**
     * The rows of the panel show shows (see SettingsPanel)
     */
    public void appendRows(SettingsRows settingsPresenter) {
        AiSListSettingsPresenter aiSListPresenter = AiSListSettingsPresenter.instance(getContext());

        appendAiSListMenu(settingsPresenter);
        aiSListPresenter.appendListMenu(settingsPresenter, AiSListFilterData.LIST_YOUTUBE_LABEL, R.string.youtube_ai_label,
                getContext().getString(R.string.youtube_ai_label_desc));
        aiSListPresenter.appendLabelNoticeSwitch(settingsPresenter);
        aiSListPresenter.appendQuickToggleSwitch(settingsPresenter);
    }

    private void appendAiSListMenu(SettingsRows settingsPresenter) {
        OptionItem aiSListMenu = UiOptionItem.from(getContext().getString(R.string.aislist_provider),
                getContext().getString(R.string.card_desc_aislist),
                option -> AiSListSettingsPresenter.instance(getContext()).show());
        // Opens a panel: its rows are found by the settings search (see setPanel)
        aiSListMenu.setMenu(true);
        aiSListMenu.setPanel(rows -> AiSListSettingsPresenter.instance(getContext()).appendRows(rows));
        settingsPresenter.appendSingleButton(aiSListMenu);
    }
}
