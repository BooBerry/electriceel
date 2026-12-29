package com.liskovsoft.smartyoutubetv2.common.app.presenters.settings;

import android.content.Context;

import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.SettingsCardsPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.base.BasePresenter;

import java.util.ArrayList;
import java.util.List;

/**
 * The System section of the settings (was General), as cards on its own screen. General is a screen of cards too: the general settings panel,
 * broken up.
 */
public class SystemSectionSettingsPresenter extends BasePresenter<Void> implements SettingsCardsPresenter.Cards {
    private SystemSectionSettingsPresenter(Context context) {
        super(context);
    }

    public static SystemSectionSettingsPresenter instance(Context context) {
        return new SystemSectionSettingsPresenter(context);
    }

    public void show() {
        SettingsCardsPresenter.instance(getContext()).show(this);
    }

    @Override
    public String getTitle(Context context) {
        return context.getString(R.string.settings_system);
    }

    @Override
    public List<SettingsItem> getItems(Context context) {
        List<SettingsItem> items = new ArrayList<>();
        items.add(new SettingsItem(context.getString(R.string.settings_general),
                () -> SystemGeneralSettingsPresenter.instance(context).show(), R.drawable.settings_general)
                .setCards(SystemGeneralSettingsPresenter.instance(context)));
        items.add(new SettingsItem(context.getString(R.string.settings_network),
                () -> GeneralSettingsPresenter.instance(context).showNetwork(), R.drawable.settings_network)
                .setPanel(rows -> GeneralSettingsPresenter.instance(context).appendNetworkRows(rows)).setRebuildable());
        items.add(new SettingsItem(context.getString(R.string.settings_remote_control),
                () -> RemoteControlSettingsPresenter.instance(context).show(), R.drawable.settings_cast)
                .setPanel(rows -> RemoteControlSettingsPresenter.appendRows(context, rows))
                .setDescription(context.getString(R.string.card_desc_remote_control)).setRebuildable());
        items.add(new SettingsItem(context.getString(R.string.app_backup_restore),
                () -> BackupSettingsPresenter.instance(context).show(), R.drawable.settings_backup)
                .setPanel(rows -> BackupSettingsPresenter.appendRows(context, rows)));
        items.add(new SettingsItem(context.getString(R.string.storage_sync),
                () -> StorageSettingsPresenter.instance(context).show(), R.drawable.settings_storage_sync)
                .setPanel(rows -> StorageSettingsPresenter.instance(context).appendRows(rows))
                .setDescription(context.getString(R.string.storage_sync_desc)));
        items.add(new SettingsItem(context.getString(R.string.screenshots),
                () -> ScreenshotsSettingsPresenter.instance(context).show(), R.drawable.settings_screenshots)
                .setPanel(rows -> ScreenshotsSettingsPresenter.appendRows(context, rows))
                .setDescription(context.getString(R.string.screenshots_desc)));
        items.add(new SettingsItem(context.getString(R.string.settings_bridge),
                () -> BridgeSettingsPresenter.instance(context).show(), R.drawable.settings_bridge)
                .setPanel(rows -> BridgeSettingsPresenter.instance(context).appendRows(rows))
                .setDescription(context.getString(R.string.enable_voice_search_desc)));

        return items;
    }
}
