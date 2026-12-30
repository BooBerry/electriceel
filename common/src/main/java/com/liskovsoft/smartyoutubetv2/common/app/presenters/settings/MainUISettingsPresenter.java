package com.liskovsoft.smartyoutubetv2.common.app.presenters.settings;

import android.content.Context;
import android.os.Build;
import android.text.TextUtils;

import com.liskovsoft.leanbackassistant.media.ClipService;
import com.liskovsoft.mediaserviceinterfaces.data.ItemGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsPanel;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsRows;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.BrowsePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.base.BasePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu.providers.ContextMenuManager;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu.providers.ContextMenuProvider;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu.providers.channelgroup.ChannelGroupServiceWrapper;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.service.SidebarService;
import com.liskovsoft.smartyoutubetv2.common.app.views.CustomThemeView;
import com.liskovsoft.smartyoutubetv2.common.app.views.ViewManager;
import com.liskovsoft.smartyoutubetv2.common.prefs.AccountsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.DeArrowData;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.smartyoutubetv2.common.prefs.WatchLaterData;
import com.liskovsoft.smartyoutubetv2.common.prefs.TopChannelsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.ShowsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.ExploreTopicsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.HomeRowsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.HomeRowsData.Row;
import com.liskovsoft.smartyoutubetv2.common.prefs.HomeScreenPlaylistsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData.ColorScheme;
import com.liskovsoft.smartyoutubetv2.common.misc.HdrBadges;
import com.liskovsoft.smartyoutubetv2.common.misc.MotherActivity;
import com.liskovsoft.smartyoutubetv2.common.misc.Skins;
import com.liskovsoft.smartyoutubetv2.common.utils.AppDialogUtil;
import com.liskovsoft.smartyoutubetv2.common.utils.ClickbaitRemover;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import com.liskovsoft.youtubeapi.service.internal.MediaServiceData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;

public class MainUISettingsPresenter extends BasePresenter<Void> {
    /**
     * See takeColorsOpener
     */
    private static Runnable sColorsOpener;
    private final MainUIData mMainUIData;
    private final GeneralData mGeneralData;
    private final DeArrowData mDeArrowData;
    private final SidebarService mSidebarService;
    private boolean mRestartApp;
    private final Runnable mOnFinish = () -> {
        if (mRestartApp) {
            mRestartApp = false;
            MessageHelpers.showLongMessage(getContext(), R.string.msg_restart_app);
        }
    };

    private MainUISettingsPresenter(Context context) {
        super(context);
        mMainUIData = MainUIData.instance(context);
        mGeneralData = GeneralData.instance(context);
        mDeArrowData = DeArrowData.instance(context);
        mSidebarService = SidebarService.instance(context);
    }

    public static MainUISettingsPresenter instance(Context context) {
        return new MainUISettingsPresenter(context);
    }

    /**
     * The Button options card of the User interface settings, in General: the buttons at the top of the main window (were in General)
     */
    public void showButtons() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.settings_buttons_options),
                this::appendButtonsRows, mOnFinish);
    }

    /**
     * The rows of the panel showButtons shows (see SettingsPanel)
     */
    public void appendButtonsRows(SettingsRows rows) {
        appendTopButtonsCategory(rows);
    }

    /**
     * The Theme card of the User interface settings (was Color scheme options, in General)
     */
    public void showColors() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.color_scheme),
                this::appendColorsRows, mOnFinish);
    }

    /**
     * The rows of the panel showColors shows (see SettingsPanel)
     */
    public void appendColorsRows(SettingsRows rows) {
        appendColorScheme(rows);
        appendCustomThemeButton(rows);
    }

    private void appendCustomThemeButton(SettingsRows rows) {
        if (mMainUIData.getSkinId() == MainUIData.SKIN_CLASSIC) {
            return;
        }

        OptionItem customise = UiOptionItem.from(
                getContext().getString(R.string.settings_custom_theme),
                option -> {
                    sColorsOpener = colorsOpener(option);
                    ViewManager.instance(getContext()).startView(CustomThemeView.class);
                });
        rows.appendSingleButton(customise);
    }

    /**
     * Theme as it's shown now (its titles, see SettingsCatalog), the row focused
     */
    private Runnable colorsOpener(OptionItem row) {
        AppDialogPresenter dialog = AppDialogPresenter.instance(getContext());
        CharSequence prefix = dialog.getTitlePrefix();
        CharSequence path = dialog.getTitlePath();
        boolean nestedTitles = dialog.isNestedTitlesEnabled();
        // As its card opened it: built again unseen when settings change under it (see SettingsItem.setRebuildable)
        Runnable rebuild = dialog.getRebuild();
        CharSequence title = row.getTitle();

        return () -> {
            dialog.setTitlePrefix(prefix);
            dialog.setTitlePath(path);
            dialog.enableNestedTitles(nestedTitles);
            dialog.setRebuild(rebuild);
            dialog.setFocusedItemMatcher((category, item) -> TextUtils.equals(item.getTitle(), title));

            try {
                showColors();
            } finally {
                // Only the panel opened right away
                dialog.setTitlePrefix(null);
                dialog.setTitlePath(null);
                dialog.enableNestedTitles(false);
                // Kept by the panel shown (see AppDialogPresenter.showDialog): never another dialog's
                dialog.setRebuild(null);
            }
        };
    }

    /**
     * Back from the custom theme editor: Theme, as the editor was opened from it (Customize theme). It closed
     * as the editor opened: a dialog doesn't stay under another screen (see AppDialogActivity.onUserLeaveHint).
     *
     * @return null when the editor wasn't opened from it, or was already left
     */
    public static Runnable takeColorsOpener() {
        Runnable opener = sColorsOpener;
        sColorsOpener = null;
        return opener;
    }

    /**
     * The Skins card of the User interface settings: the look and navigation of the app (see Skins), and what's of one skin only
     */
    public void showSkins() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.settings_skins),
                this::appendSkinsRows, mOnFinish);
    }

    /**
     * The rows of the panel showSkins shows (see SettingsPanel)
     */
    public void appendSkinsRows(SettingsRows settingsPresenter) {
        appendSkins(settingsPresenter);
        appendHideNoneAccount(settingsPresenter);
    }

    /**
     * The Scale options card of the User interface settings, in General: the UI scale and the video grid scale (were in General)
     */
    public void showScale() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.settings_scale_options),
                this::appendScaleRows, mOnFinish);
    }

    /**
     * The rows of the panel showScale shows (see SettingsPanel)
     */
    public void appendScaleRows(SettingsRows settingsPresenter) {
        appendScaleUI(settingsPresenter);
        if (Build.VERSION.SDK_INT > 19) {
            appendVideoGridScale(settingsPresenter);
        }
    }

    /**
     * The Card options card of the User interface settings, in General: the cards and where their thumbnails come from (were in General)
     */
    public void showCards() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.settings_cards_options),
                this::appendCardsRows, mOnFinish);
    }

    /**
     * The rows of the panel showCards shows (see SettingsPanel)
     */
    public void appendCardsRows(SettingsRows settingsPresenter) {
        if (Build.VERSION.SDK_INT > 19) {
            appendCardTextScrollSpeed(settingsPresenter);
        }
        appendCardPreviews(settingsPresenter);
        appendCardStyle(settingsPresenter);
        appendThumbSource(settingsPresenter);
    }

    /**
     * The Time options card of the User interface settings, in General: the time format and the clock of Home (were in Misc). The
     * clocks of the player are in its own Time options (see PlayerSettingsPresenter.showTime).
     */
    public void showTime() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.settings_time_options),
                this::appendTimeRows, mOnFinish);
    }

    /**
     * The rows of the panel showTime shows (see SettingsPanel)
     */
    public void appendTimeRows(SettingsRows rows) {
        appendTimeCategory(rows);
    }

    private void appendTimeCategory(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        options.add(UiOptionItem.from(getContext().getString(R.string.time_format_24) + " " + getContext().getString(R.string.time_format),
                option -> {
                    mGeneralData.set24HourLocaleEnabled(option.isSelected());
                    mRestartApp = true;
                },
                mGeneralData.is24HourLocaleEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.app_corner_clock),
                option -> {
                    mGeneralData.setGlobalClockEnabled(option.isSelected());
                    mRestartApp = true;
                },
                mGeneralData.isGlobalClockEnabled()));

        settingsPresenter.appendToggleCategory(getContext().getString(R.string.settings_time_options), options);
    }

    /**
     * The Channel options card of the User interface settings, in General: the options of the Channels section (were in General and
     * Misc). Its sorting is in Sort options (see showSorting).
     */
    public void showChannels() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.settings_channels_options),
                this::appendChannelsRows, mOnFinish);
    }

    /**
     * The rows of the panel showChannels shows (see SettingsPanel)
     */
    public void appendChannelsRows(SettingsRows rows) {
        appendChannelOptionsCategory(rows);
    }

    /**
     * The Sort options card of the User interface settings, in General: the sorting of the Channels section (was in Channel options),
     * of the Playlists section, with whose order a playlist's videos are in, and of the playlists of Add/Remove from playlist
     */
    public void showSorting() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.settings_sort_options),
                this::appendSortingRows, mOnFinish);
    }

    /**
     * The rows of the panel showSorting shows (see SettingsPanel)
     */
    public void appendSortingRows(SettingsRows rows) {
        appendChannelSortingCategory(rows);
        appendPlaylistsSortingCategory(rows);
        appendAddToPlaylistSortingCategory(rows);
    }

    private void appendChannelOptionsCategory(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        options.add(UiOptionItem.from(getContext().getString(R.string.channels_old_look),
                optionItem -> {
                    mMainUIData.setUploadsOldLookEnabled(optionItem.isSelected());
                    mRestartApp = true;
                },
                mMainUIData.isUploadsOldLookEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.channels_filter),
                optionItem -> mMainUIData.setChannelsFilterEnabled(optionItem.isSelected()),
                mMainUIData.isChannelsFilterEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.channel_search_bar),
                optionItem -> mMainUIData.setChannelSearchBarEnabled(optionItem.isSelected()),
                mMainUIData.isChannelSearchBarEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.channels_auto_load),
                optionItem -> mMainUIData.setUploadsAutoLoadEnabled(optionItem.isSelected()),
                mMainUIData.isUploadsAutoLoadEnabled()));

        settingsPresenter.appendToggleCategory(getContext().getString(R.string.settings_channels_options), options);
    }

    /**
     * The Misc options card of the User interface settings, in General (was Misc in the General panel)
     */
    public void showMisc() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.settings_misc_options),
                this::appendMiscRows, mOnFinish);
    }

    /**
     * The rows of the panel showMisc shows (see SettingsPanel)
     */
    public void appendMiscRows(SettingsRows rows) {
        appendMiscCategory(rows);
    }

    /**
     * The Sidebar card of the User interface settings (was the Boot to section and Set-up sections cards of General): its
     * sections, their order and the one booted to
     */
    public void showSidebar() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.sidebar),
                this::appendSidebarRows, null);
    }

    /**
     * The rows of the panel showSidebar shows (see SettingsPanel)
     */
    public void appendSidebarRows(SettingsRows dialog) {
        OptionItem sections = UiOptionItem.from(getContext().getString(R.string.side_panel_sections), option -> showEnabledSections());
        // Opens a list: its rows are found by the settings search (see setPanel)
        sections.setMenu(true);
        sections.setPanel(this::appendEnabledSections);
        dialog.appendSingleButton(sections);
        OptionItem sidebarOrder = UiOptionItem.from(getContext().getString(R.string.sidebar_order), option -> showSidebarOrder());
        // Opens a list: its items are found by the settings search (see setPanel)
        sidebarOrder.setMenu(true);
        sidebarOrder.setPanel(this::appendSidebarOrderRows);
        dialog.appendSingleButton(sidebarOrder);
        OptionItem bootTo = UiOptionItem.from(getContext().getString(R.string.boot_to_section), option -> showBootToSection());
        bootTo.setMenu(true);
        bootTo.setPanel(this::appendBootToSection);
        dialog.appendSingleButton(bootTo);
        dialog.appendSingleSwitch(UiOptionItem.from(getContext().getString(R.string.sidebar_settings_movable),
                getContext().getString(R.string.sidebar_settings_movable_desc),
                option -> BrowsePresenter.instance(getContext()).setSettingsMovable(option.isSelected()),
                mSidebarService.isSettingsMovable()));

        if (Skins.getTraits().hasSidebarRail()) {
            dialog.appendSingleSwitch(UiOptionItem.from(getContext().getString(R.string.sidebar_icons_kept),
                    getContext().getString(R.string.sidebar_icons_kept_desc),
                    option -> mSidebarService.setIconsKept(option.isSelected()),
                    mSidebarService.isIconsKept()));
        }
    }

    private void showBootToSection() {
        showCategory(R.string.boot_to_section, this::appendBootToSection);
    }

    private void showEnabledSections() {
        showCategory(R.string.side_panel_sections, this::appendEnabledSections);
    }

    /**
     * The sections and pinned items of the sidebar put in order with the remote (see OptionCategory.reorderList). Read again
     * each time it's opened. Not Settings, unless it can be moved: it's last (see
     * SidebarService.keepSettingsLast).
     */
    private void showSidebarOrder() {
        AppDialogPresenter dialog = AppDialogPresenter.instance(getContext());
        appendSidebarOrderRows(dialog);
        dialog.showDialog();
    }

    private void appendSidebarOrderRows(SettingsRows dialog) {
        List<OptionItem> options = new ArrayList<>();

        // The ones without a title come after them (see SidebarService.setPinnedItemsOrder)
        for (Video item : mSidebarService.getPinnedItems()) {
            String title = getSectionTitle(item);

            if (title != null && (item.sectionId != MediaGroup.TYPE_SETTINGS || mSidebarService.isSettingsMovable())) {
                options.add(UiOptionItem.from(title, null, false, item));
            }
        }

        dialog.appendReorderCategory(getContext().getString(R.string.sidebar_order), options, items -> {
            List<Video> pinnedItems = new ArrayList<>();

            for (OptionItem item : items) {
                pinnedItems.add((Video) item.getData());
            }

            BrowsePresenter.instance(getContext()).setSectionsOrder(pinnedItems);
        });
    }

    /**
     * As in the sidebar: a section's name (see SidebarService.getDefaultSections), a pinned item's title
     */
    private String getSectionTitle(Video item) {
        if (item == null) {
            return null;
        }

        if (item.sectionId == -1) {
            return item.getTitle();
        }

        for (Entry<Integer, Integer> section : mSidebarService.getDefaultSections().entrySet()) {
            if (section.getValue() == item.sectionId) {
                return getContext().getString(section.getKey());
            }
        }

        return null;
    }

    /**
     * The Home card of the User interface settings: the rows of Home and their order (see HomeRowsData).
     * Home is loaded again once it's closed.
     */
    public void showHome() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.header_home),
                this::appendHomeRows, () -> BrowsePresenter.instance(getContext()).updateHomeRows());
    }

    /**
     * The rows of the panel showHome shows (see SettingsPanel)
     */
    public void appendHomeRows(SettingsRows settingsPresenter) {
        HomeRowsData data = HomeRowsData.instance(getContext());

        OptionItem homeRows = UiOptionItem.from(getContext().getString(R.string.home_rows), option -> showHomeRows());
        // Opens a list: its rows are found by the settings search (see setPanel)
        homeRows.setMenu(true);
        // Without the subscribed channels: they're loaded as it opens
        homeRows.setPanel(rows -> appendHomeRowsMenuRows(rows, null));
        settingsPresenter.appendSingleButton(homeRows);

        settingsPresenter.appendSingleSwitch(UiOptionItem.from(getContext().getString(R.string.home_rows_order_youtube),
                getContext().getString(R.string.home_rows_order_youtube_desc),
                option -> {
                    if (option.isSelected()) {
                        data.orderYouTubeRows();
                    } else {
                        data.resetYouTubeOrder();
                    }
                },
                data.isYouTubeOrdered()));

        OptionItem homeRowsOrder = UiOptionItem.from(getContext().getString(R.string.home_rows_order), option -> showHomeRowsOrder());
        // Opens a list: its items are found by the settings search (see setPanel)
        homeRowsOrder.setMenu(true);
        homeRowsOrder.setPanel(this::appendHomeRowsOrderRows);
        settingsPresenter.appendSingleButton(homeRowsOrder);
    }

    private void showHomeRows() {
        MessageHelpers.showMessage(getContext(), R.string.wait_data_loading);

        RxHelper.execute(
                getContentService().getSubscribedChannelsWithIdsObserve(),
                this::showHomeRows,
                error -> showHomeRows(null) // the added ones still can be removed
        );
    }

    /**
     * Rows: YouTube's rows that are on every load and the rest of them, but the ones Hide content takes out of Home anyway, then
     * Subscriptions. Subscription groups, as in "Add/Remove from subscription group". Channels: the subscribed ones by name, then the ones added
     * that aren't subscribed (e.g. from a video of Recommended).<br/>
     * Each under its label, set apart by a line. One with nothing in it is left out.
     */
    private void showHomeRows(MediaGroup subscribedChannels) {
        MessageHelpers.cancelToasts();

        AppDialogPresenter dialog = AppDialogPresenter.instance(getContext());
        appendHomeRowsMenuRows(dialog, subscribedChannels);
        dialog.showDialog();
    }

    private void appendHomeRowsMenuRows(SettingsRows dialog, MediaGroup subscribedChannels) {
        HomeRowsData data = HomeRowsData.instance(getContext());
        List<OptionItem> rowOptions = new ArrayList<>();
        List<OptionItem> groupOptions = new ArrayList<>();
        List<OptionItem> channelOptions = new ArrayList<>();
        Set<String> listedIds = new HashSet<>();
        Set<String> listedGroupIds = new HashSet<>();
        List<MediaItem> channels = subscribedChannels != null ? subscribedChannels.getMediaItems() : null;
        List<Integer> kinds = new ArrayList<>(HomeRowsData.getYouTubeKinds());
        kinds.add(MediaGroup.ROW_KIND_NONE); // the rest of them

        for (int kind : kinds) {
            if (!isHiddenByHideContent(kind)) {
                rowOptions.add(UiOptionItem.from(getContext().getString(getHomeRowKindTitle(kind)),
                        option -> data.setYouTubeRowShown(kind, option.isSelected()), data.isYouTubeRowShown(kind)));
            }
        }

        rowOptions.add(UiOptionItem.from(getContext().getString(R.string.header_subscriptions),
                option -> data.setSubscriptionsAdded(option.isSelected()), data.isSubscriptionsAdded()));

        for (ItemGroup group : ChannelGroupServiceWrapper.instance(getContext()).getChannelGroups()) {
            if (group != null && group.getId() != null && listedGroupIds.add(group.getId())) {
                groupOptions.add(createHomeRowChannelGroupOption(data, group.getId(), group.getTitle()));
            }
        }

        if (channels != null) {
            for (MediaItem channel : channels) {
                String channelId = channel != null ? channel.getChannelId() : null;

                if (channelId != null && listedIds.add(channelId)) {
                    channelOptions.add(createHomeRowChannelOption(data, channelId, channel.getTitle() != null ? channel.getTitle() : channelId));
                }
            }
        }

        // The added ones not listed above, they still can be removed: a group that's gone, a channel that isn't subscribed
        for (Row row : data.getRows()) {
            if (row.type == Row.TYPE_CHANNEL_GROUP && listedGroupIds.add(row.channelGroupId)) {
                groupOptions.add(createHomeRowChannelGroupOption(data, row.channelGroupId, getHomeRowTitle(row, data)));
            } else if (row.type == Row.TYPE_CHANNEL && listedIds.add(row.channelId)) {
                channelOptions.add(createHomeRowChannelOption(data, row.channelId, getHomeRowTitle(row, data)));
            }
        }

        List<OptionItem> options = new ArrayList<>();
        appendHomeRowsSection(options, R.string.home_rows_section_rows, rowOptions);
        appendHomeRowsSection(options, R.string.subscription_groups, groupOptions);
        appendHomeRowsSection(options, R.string.header_channels, channelOptions);

        // Picked from what can be in Home: checkboxes
        dialog.appendCheckedCategory(getContext().getString(R.string.home_rows), options);
    }

    /**
     * Under its label, after a line when there's a section above it (also the subscription groups of Set-up sections)
     */
    private void appendHomeRowsSection(List<OptionItem> options, int labelResId, List<OptionItem> sectionOptions) {
        if (sectionOptions.isEmpty()) {
            return;
        }

        if (!options.isEmpty()) {
            OptionItem separator = UiOptionItem.from("");
            separator.setSeparator(true);
            options.add(separator);
        }

        OptionItem label = UiOptionItem.from(getContext().getString(labelResId));
        label.setLabel(true);
        options.add(label);
        options.addAll(sectionOptions);
    }

    /**
     * Hide content takes the rows of the kind out of Home: their videos, or the whole row
     */
    private boolean isHiddenByHideContent(int kind) {
        switch (kind) {
            case MediaGroup.ROW_KIND_SHORTS:
                return MediaServiceData.instance().isContentHidden(MediaServiceData.CONTENT_SHORTS_HOME);
            case MediaGroup.ROW_KIND_SHOWS:
                return ShowsData.instance(getContext()).isHidingEnabled(MediaGroup.TYPE_HOME);
            case MediaGroup.ROW_KIND_TOP_CHANNELS:
                return TopChannelsData.instance(getContext()).isHidingEnabled(MediaGroup.TYPE_HOME);
            case MediaGroup.ROW_KIND_SEARCH_TOPICS:
                return ExploreTopicsData.instance(getContext()).isHidingEnabled(MediaGroup.TYPE_HOME);
            case MediaGroup.ROW_KIND_WATCH_LATER:
                return WatchLaterData.instance(getContext()).isHidingEnabled(MediaGroup.TYPE_HOME);
            default:
                return false;
        }
    }

    /**
     * In Home: an added row, or YouTube's not taken out by Home rows or Hide content. YouTube's rows as one (in YouTube's order)
     * are there while one of them is.
     */
    private boolean isHomeRowShown(Row row, HomeRowsData data) {
        if (row.type == Row.TYPE_KIND) {
            return data.isShown(row) && !isHiddenByHideContent(row.kind);
        }

        if (row.type != Row.TYPE_YOUTUBE) {
            return true;
        }

        if (data.isShown(row)) {
            return true;
        }

        if (data.isYouTubeOrdered()) {
            return false;
        }

        for (int kind : HomeRowsData.getYouTubeKinds()) {
            if (data.isYouTubeRowShown(kind) && !isHiddenByHideContent(kind)) {
                return true;
            }
        }

        return false;
    }

    /**
     * Checked, it's added at the top
     */
    private OptionItem createHomeRowChannelOption(HomeRowsData data, String channelId, String title) {
        return UiOptionItem.from(title, option -> {
            if (option.isSelected()) {
                data.addChannel(channelId, title);
            } else {
                data.removeChannel(channelId);
            }
        }, data.isChannelAdded(channelId));
    }

    /**
     * Checked, it's added at the top
     */
    private OptionItem createHomeRowChannelGroupOption(HomeRowsData data, String channelGroupId, String title) {
        return UiOptionItem.from(title, option -> {
            if (option.isSelected()) {
                data.addChannelGroup(channelGroupId, title);
            } else {
                data.removeChannelGroup(channelGroupId);
            }
        }, data.isChannelGroupAdded(channelGroupId));
    }

    /**
     * The rows put in order with the remote (see OptionCategory.reorderList). Read again each time it's opened.
     */
    private void showHomeRowsOrder() {
        AppDialogPresenter dialog = AppDialogPresenter.instance(getContext());
        appendHomeRowsOrderRows(dialog);
        dialog.showDialog();
    }

    private void appendHomeRowsOrderRows(SettingsRows dialog) {
        HomeRowsData data = HomeRowsData.instance(getContext());
        List<OptionItem> options = new ArrayList<>();

        // The rest come after them (see HomeRowsData.setRows)
        for (Row row : data.getRows()) {
            if (isHomeRowShown(row, data)) {
                options.add(UiOptionItem.from(getHomeRowTitle(row, data), null, false, row));
            }
        }

        dialog.appendReorderCategory(getContext().getString(R.string.home_rows_order), options, items -> {
            List<Row> rows = new ArrayList<>();

            for (OptionItem item : items) {
                rows.add((Row) item.getData());
            }

            data.setRows(rows);
        });
    }

    private String getHomeRowTitle(Row row, HomeRowsData data) {
        switch (row.type) {
            case Row.TYPE_YOUTUBE:
                return getContext().getString(data.isYouTubeOrdered() ? R.string.home_rows_other : R.string.home_rows_youtube);
            case Row.TYPE_SUBSCRIPTIONS:
                return getContext().getString(R.string.header_subscriptions);
            case Row.TYPE_CHANNEL:
                return row.title != null ? row.title : row.channelId;
            case Row.TYPE_CHANNEL_GROUP:
                // It can be renamed
                ItemGroup group = ChannelGroupServiceWrapper.instance(getContext()).findChannelGroupById(row.channelGroupId);
                return group != null ? group.getTitle() : row.title != null ? row.title : row.channelGroupId;
            default:
                return getContext().getString(getHomeRowKindTitle(row.kind));
        }
    }

    private static int getHomeRowKindTitle(int kind) {
        switch (kind) {
            case MediaGroup.ROW_KIND_RECOMMENDED:
                return R.string.recommended;
            case MediaGroup.ROW_KIND_RECENTLY_UPLOADED:
                return R.string.recently_uploaded;
            case MediaGroup.ROW_KIND_CONTINUE_WATCHING:
                return R.string.continue_watching;
            case MediaGroup.ROW_KIND_WATCH_LATER:
                return R.string.watch_later;
            case MediaGroup.ROW_KIND_SHOWS:
                return R.string.shows;
            case MediaGroup.ROW_KIND_TOP_CHANNELS:
                return R.string.top_channels;
            case MediaGroup.ROW_KIND_SEARCH_TOPICS:
                return R.string.explore_topics;
            case MediaGroup.ROW_KIND_SHORTS:
                return R.string.header_shorts;
            default:
                return R.string.home_rows_other;
        }
    }

    /**
     * The Context menu card of the User interface settings, in General (was in the General panel): the menus, each with its
     * items and their order (see MainUIData.MENU_VIDEOS...)
     */
    public void showContextMenuItems() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.context_menu),
                this::appendContextMenuItemsRows, null);
    }

    /**
     * The rows of the panel showContextMenuItems shows (see SettingsPanel)
     */
    public void appendContextMenuItemsRows(SettingsRows settingsPresenter) {
        for (int[] menu : new int[][] {
                {MainUIData.MENU_VIDEOS, R.string.context_menu_videos, R.string.context_menu_videos_desc},
                {MainUIData.MENU_SUBSCRIPTIONS, R.string.header_subscriptions, R.string.context_menu_subscriptions_desc},
                {MainUIData.MENU_HISTORY, R.string.header_history, 0},
                {MainUIData.MENU_PLAYLISTS, R.string.header_playlists, 0},
                {MainUIData.MENU_SIDEBAR, R.string.context_menu_sidebar, 0}
        }) {
            String title = getContext().getString(menu[1]);
            String description = menu[2] != 0 ? getContext().getString(menu[2]) : null;
            OptionItem contextMenu = UiOptionItem.from(title, description, option -> showContextMenu(menu[0], title));
            // Opens a list: its rows are found by the settings search (see setPanel)
            contextMenu.setMenu(true);
            contextMenu.setPanel(rows -> appendContextMenuRows(rows, menu[0]));
            settingsPresenter.appendSingleButton(contextMenu);
        }
    }

    private void showContextMenu(int menu, String title) {
        AppDialogPresenter dialog = AppDialogPresenter.instance(getContext());
        appendContextMenuRows(dialog, menu);
        dialog.showDialog(title);
    }

    private void appendContextMenuRows(SettingsRows dialog, int menu) {
        dialog.appendSingleButton(UiOptionItem.menu(UiOptionItem.from(getContext().getString(R.string.context_menu_items),
                option -> showContextMenuItemsList(menu))));
        // In a menu itself: the settings search finds the row, not the items of its list (it looks one level down, see
        // SettingsCatalog)
        dialog.appendSingleButton(UiOptionItem.menu(UiOptionItem.from(getContext().getString(R.string.context_menu_order),
                option -> showContextMenuOrder(menu))));
    }

    private void showContextMenuItemsList(int menu) {
        AppDialogPresenter dialog = AppDialogPresenter.instance(getContext());
        appendContextMenuItemsCategory(dialog, menu);
        dialog.showDialog();
    }

    /**
     * The enabled items of the menu put in order with the remote (see OptionCategory.reorderList). Read again each time it's opened.
     */
    private void showContextMenuOrder(int menu) {
        List<OptionItem> options = new ArrayList<>();

        Map<Long, Integer> menuNames = getMenuNames();

        // The disabled ones come after them (see MainUIData.setMenuItemsOrder)
        for (Long menuItem : mMainUIData.getMenuItemsOrdered(menu)) {
            Integer nameResId = menuNames.get(menuItem);

            if (nameResId != null && mMainUIData.isMenuItemEnabled(menu, menuItem)) {
                options.add(UiOptionItem.from(getContext().getString(nameResId), null, false, menuItem));
            }
        }

        AppDialogPresenter dialog = AppDialogPresenter.instance(getContext());
        dialog.appendReorderCategory(getContext().getString(R.string.context_menu_order), options, items -> {
            List<Long> menuItems = new ArrayList<>();

            for (OptionItem item : items) {
                menuItems.add((Long) item.getData());
            }

            mMainUIData.setMenuItemsOrder(menu, menuItems);
        });
        dialog.showDialog();
    }

    /**
     * The Android channels card of the User interface settings: the app's own channels (History, My videos...),
     * then the playlists of the Playlists section, shown as channels of the launcher's home screen. The ones added that aren't
     * there (deleted since) come after them.
     */
    public void showHomeScreenChannels() {
        MessageHelpers.showMessage(getContext(), R.string.wait_data_loading);

        // Not getPlaylistsInfo: it has only the account's own playlists, not Liked videos and the saved ones
        RxHelper.execute(
                getContentService().getPlaylistsObserve(),
                this::showHomeScreenChannels,
                error -> showHomeScreenChannels(null) // the added ones still can be removed
        );
    }

    private void showHomeScreenChannels(MediaGroup myPlaylists) {
        HomeScreenPlaylistsData data = HomeScreenPlaylistsData.instance(getContext());
        Map<String, String> added = data.getPlaylists();
        boolean[] isChanged = {false};
        Map<String, String> playlists = new LinkedHashMap<>();
        List<MediaItem> mediaItems = myPlaylists != null ? myPlaylists.getMediaItems() : null;

        if (mediaItems != null) {
            for (MediaItem mediaItem : mediaItems) {
                Video video = Video.from(mediaItem);
                String playlistId = video != null ? video.findPlaylistId() : null;

                if (playlistId == null) {
                    continue;
                }

                String title = video.getTitle() != null ? video.getTitle() : playlistId;
                playlists.put(playlistId, title);

                // Renamed somewhere else
                if (added.containsKey(playlistId) && !title.equals(added.get(playlistId))) {
                    isChanged[0] |= data.rename(playlistId, title);
                }
            }
        }

        for (Entry<String, String> playlist : added.entrySet()) {
            if (!playlists.containsKey(playlist.getKey())) {
                playlists.put(playlist.getKey(), playlist.getValue());
            }
        }

        List<OptionItem> options = new ArrayList<>();

        // The app's own channels, named as in the launcher's list (sorted by name)
        appendHomeScreenChannel(options, data, R.string.header_history, ClipService.HISTORY_PROVIDER_ID, isChanged);
        appendHomeScreenChannel(options, data, R.string.my_videos, ClipService.MY_VIDEOS_PROVIDER_ID, isChanged);
        appendHomeScreenChannel(options, data, R.string.my_videos_shorts, ClipService.MY_SHORTS_PROVIDER_ID, isChanged);
        appendHomeScreenChannel(options, data, R.string.recommended, ClipService.RECOMMENDED_PROVIDER_ID, isChanged);
        appendHomeScreenChannel(options, data, R.string.header_subscriptions, ClipService.SUBSCRIPTIONS_PROVIDER_ID, isChanged);

        if (!playlists.isEmpty()) {
            OptionItem header = UiOptionItem.from(getContext().getString(R.string.header_playlists));
            header.setNote(true);
            options.add(header);
        }

        for (Entry<String, String> playlist : playlists.entrySet()) {
            options.add(UiOptionItem.from(playlist.getValue(), optionItem -> {
                if (optionItem.isSelected()) {
                    data.add(playlist.getKey(), playlist.getValue());
                } else {
                    data.remove(playlist.getKey());
                }

                isChanged[0] = true;
            }, added.containsKey(playlist.getKey())));
        }

        MessageHelpers.cancelToasts();

        String title = getContext().getString(R.string.home_screen_channels);
        String accountName = data.getAccountName();

        AppDialogPresenter dialog = AppDialogPresenter.instance(getContext());
        // Whose channels these are, named as in the launcher: it shows every account's
        dialog.appendToggleCategory(accountName != null ? String.format("%s - %s", title, accountName) : title, options);
        // Shown after the playlists came, so the card can't hand its action over as the rebuild (see SettingsItem.setRebuildable):
        // built again from the same playlists, the checks follow the channels changed by the storage sync
        dialog.setRebuild(() -> showHomeScreenChannels(myPlaylists));
        dialog.showDialog(title, () -> {
            // Once for all the changes
            if (isChanged[0]) {
                Utils.updateChannels(getContext());
            }
        });
    }

    private void appendHomeScreenChannel(List<OptionItem> options, HomeScreenPlaylistsData data, int titleResId, String providerId,
                                         boolean[] isChanged) {
        options.add(UiOptionItem.from(getContext().getString(titleResId), optionItem -> {
            data.setChannelEnabled(providerId, optionItem.isSelected());
            isChanged[0] = true;
        }, data.isChannelEnabled(providerId)));
    }

    private void showCategory(int titleResId, SettingsPanel panel) {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(titleResId), panel, mOnFinish);
    }

    /**
     * The sections, then the subscription groups: unchecked, a group is out of the sidebar but kept
     */
    private void appendEnabledSections(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        Map<Integer, Integer> sections = mSidebarService.getDefaultSections();

        for (Entry<Integer, Integer> section : sections.entrySet()) {
            int sectionResId = section.getKey();
            int sectionId = section.getValue();

            if (sectionId == MediaGroup.TYPE_SETTINGS) {
                continue;
            }

            options.add(UiOptionItem.from(getContext().getString(sectionResId), optionItem -> {
                BrowsePresenter.instance(getContext()).enableSection(sectionId, optionItem.isSelected());
            }, mSidebarService.isSectionPinned(sectionId)));
        }

        List<OptionItem> groupOptions = new ArrayList<>();

        for (ItemGroup group : ChannelGroupServiceWrapper.instance(getContext()).getChannelGroups()) {
            if (group == null || group.getId() == null) {
                continue;
            }

            Video item = Video.from(group);
            groupOptions.add(UiOptionItem.from(group.getTitle(), optionItem -> {
                if (optionItem.isSelected()) {
                    BrowsePresenter.instance(getContext()).pinItem(item);
                } else {
                    BrowsePresenter.instance(getContext()).unpinItem(item);
                }
            }, mSidebarService.isPinned(item)));
        }

        appendHomeRowsSection(options, R.string.subscription_groups, groupOptions);

        settingsPresenter.appendToggleCategory(getContext().getString(R.string.side_panel_sections), options);
    }

    /**
     * Only the items the menu can have
     */
    private void appendContextMenuItemsCategory(SettingsRows settingsPresenter, int menu) {
        List<OptionItem> options = new ArrayList<>();

        Map<Long, Integer> menuNames = getMenuNames();

        for (Long menuItem : mMainUIData.getMenuItemsOrdered(menu)) {
            Integer nameResId = menuNames.get(menuItem);

            if (nameResId == null) {
                continue;
            }

            options.add(UiOptionItem.from(getContext().getString(nameResId), optionItem -> {
                if (optionItem.isSelected()) {
                    mMainUIData.setMenuItemEnabled(menu, menuItem);
                } else {
                    mMainUIData.setMenuItemDisabled(menu, menuItem);
                }
            }, mMainUIData.isMenuItemEnabled(menu, menuItem)));
        }

        settingsPresenter.appendToggleCategory(getContext().getString(R.string.context_menu_items), options);
    }

    /**
     * First section, then the sections and pinned items in the order of the sidebar. First section is checked when the boot
     * section isn't in the sidebar too: it's booted to then (see BrowsePresenter.refreshSections).
     */
    private void appendBootToSection(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        int bootSectionId = mSidebarService.getBootSectionId();
        boolean isBootSectionShown = false;

        for (Video item : mSidebarService.getPinnedItems()) {
            String title = getSectionTitle(item);

            if (title == null || (item.sectionId == MediaGroup.TYPE_SETTINGS && !mSidebarService.isSettingsSectionEnabled())) {
                continue;
            }

            // As the section's id (see BrowsePresenter.createPinnedSection)
            int sectionId = item.sectionId != -1 ? item.sectionId : item.getId();
            isBootSectionShown |= sectionId == bootSectionId;

            options.add(UiOptionItem.from(title, optionItem -> mSidebarService.setBootSectionId(sectionId), sectionId == bootSectionId));
        }

        options.add(0, UiOptionItem.from(getContext().getString(R.string.boot_to_first_section),
                optionItem -> mSidebarService.setBootSectionId(SidebarService.BOOT_SECTION_FIRST), !isBootSectionShown));

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.boot_to_section), options);
    }

    private Map<Long, Integer> getMenuNames() {
        Map<Long, Integer> menuNames = new HashMap<>();
        menuNames.put(MainUIData.MENU_ITEM_EXCLUDE_FROM_CONTENT_BLOCK, R.string.content_block_exclude_channel);
        menuNames.put(MainUIData.MENU_ITEM_MARK_AS_WATCHED, R.string.mark_as_watched);
        menuNames.put(MainUIData.MENU_ITEM_RESET_PROGRESS, R.string.reset_progress);
        menuNames.put(MainUIData.MENU_ITEM_OPEN_CHANNEL, R.string.open_channel);
        menuNames.put(MainUIData.MENU_ITEM_UPDATE_CHECK, R.string.check_for_updates);
        menuNames.put(MainUIData.MENU_ITEM_CLEAR_HISTORY, R.string.clear_history);
        menuNames.put(MainUIData.MENU_ITEM_TOGGLE_HISTORY, R.string.disable_history);
        menuNames.put(MainUIData.MENU_ITEM_PLAYLIST_ORDER, R.string.playlist_order);
        menuNames.put(MainUIData.MENU_ITEM_PLAY_NEXT, R.string.play_next);
        menuNames.put(MainUIData.MENU_ITEM_ADD_TO_QUEUE, R.string.add_remove_from_playback_queue);
        menuNames.put(MainUIData.MENU_ITEM_SHOW_QUEUE, R.string.action_playback_queue);
        menuNames.put(MainUIData.MENU_ITEM_STREAM_REMINDER, R.string.set_stream_reminder);
        menuNames.put(MainUIData.MENU_ITEM_SUBSCRIBE, R.string.subscribe_unsubscribe_from_channel);
        menuNames.put(MainUIData.MENU_ITEM_SAVE_REMOVE_PLAYLIST, R.string.add_delete_playlist);
        menuNames.put(MainUIData.MENU_ITEM_CREATE_PLAYLIST, R.string.create_playlist);
        menuNames.put(MainUIData.MENU_ITEM_CREATE_LOCAL_PLAYLIST, R.string.create_local_playlist);
        menuNames.put(MainUIData.MENU_ITEM_RENAME_PLAYLIST, R.string.rename_playlist);
        menuNames.put(MainUIData.MENU_ITEM_COPY_PLAYLIST_TO_YOUTUBE, R.string.copy_playlist_to_youtube);
        menuNames.put(MainUIData.MENU_ITEM_MERGE_PLAYLIST, R.string.merge_playlist);
        menuNames.put(MainUIData.MENU_ITEM_ADD_TO_WATCH_LATER, R.string.add_remove_from_watch_later);
        menuNames.put(MainUIData.MENU_ITEM_LIKE, R.string.like_remove_like);
        menuNames.put(MainUIData.MENU_ITEM_ADD_TO_NEW_PLAYLIST, R.string.add_video_to_new_playlist);
        menuNames.put(MainUIData.MENU_ITEM_ADD_TO_PLAYLIST, R.string.dialog_add_to_playlist);
        menuNames.put(MainUIData.MENU_ITEM_RECENT_PLAYLIST, R.string.add_remove_from_recent_playlist);
        menuNames.put(MainUIData.MENU_ITEM_PLAY_VIDEO, R.string.play_video);
        menuNames.put(MainUIData.MENU_ITEM_PLAY_VIDEO_INCOGNITO, R.string.play_video_incognito);
        menuNames.put(MainUIData.MENU_ITEM_PLAY_FROM_START, R.string.play_from_start);
        menuNames.put(MainUIData.MENU_ITEM_PLAY_AS_REGULAR_VIDEO, R.string.play_as_regular_video);
        menuNames.put(MainUIData.MENU_ITEM_NOT_INTERESTED, R.string.not_interested);
        menuNames.put(MainUIData.MENU_ITEM_NOT_RECOMMEND_CHANNEL, R.string.not_recommend_channel);
        menuNames.put(MainUIData.MENU_ITEM_REMOVE_FROM_HISTORY, R.string.remove_from_history);
        menuNames.put(MainUIData.MENU_ITEM_HIDE, R.string.hide_local);
        menuNames.put(MainUIData.MENU_ITEM_PIN_TO_SIDEBAR, R.string.pin_unpin_from_sidebar);
        menuNames.put(MainUIData.MENU_ITEM_ADD_TO_HOME_ROWS, R.string.add_remove_from_home_rows);
        menuNames.put(MainUIData.MENU_ITEM_ADD_TO_HOME_SCREEN, R.string.add_remove_from_home_screen);
        menuNames.put(MainUIData.MENU_ITEM_SHARE_LINK, R.string.share_link);
        menuNames.put(MainUIData.MENU_ITEM_SHARE_EMBED_LINK, R.string.share_embed_link);
        menuNames.put(MainUIData.MENU_ITEM_SHARE_QR_LINK, R.string.share_qr_link);
        menuNames.put(MainUIData.MENU_ITEM_SELECT_ACCOUNT, R.string.dialog_account_list);
        menuNames.put(MainUIData.MENU_ITEM_MOVE_SECTION_UP, R.string.move_section_up);
        menuNames.put(MainUIData.MENU_ITEM_MOVE_SECTION_DOWN, R.string.move_section_down);
        menuNames.put(MainUIData.MENU_ITEM_RENAME_SECTION, R.string.rename_section);
        menuNames.put(MainUIData.MENU_ITEM_OPEN_DESCRIPTION, R.string.action_video_info);
        menuNames.put(MainUIData.MENU_ITEM_OPEN_COMMENTS, R.string.open_comments);
        menuNames.put(MainUIData.MENU_ITEM_OPEN_PLAYLIST, R.string.open_playlist);
        menuNames.put(MainUIData.MENU_ITEM_SEARCH_PLAYLIST, R.string.search_in_playlist);
        // As the items are named in the menu and the search box (see BrowsePresenter.getSectionSearchName)
        menuNames.put(MainUIData.MENU_ITEM_SEARCH_HISTORY, R.string.search_box_history);
        menuNames.put(MainUIData.MENU_ITEM_SEARCH_SUBSCRIPTIONS, R.string.search_box_subscriptions);
        menuNames.put(MainUIData.MENU_ITEM_SEARCH_MY_VIDEOS, R.string.search_box_my_videos);
        menuNames.put(MainUIData.MENU_ITEM_BLOCK_CHANNEL, R.string.dialog_block_channel);
        menuNames.put(MainUIData.MENU_ITEM_REPORT_AI_CHANNEL, R.string.report_ai_channel);
        menuNames.put(MainUIData.MENU_ITEM_HIDE_KEYWORDS, R.string.keyword_filter_hide_words);
        menuNames.put(MainUIData.MENU_ITEM_EXCLUDE_CHANNEL_FROM_HIDING, R.string.exclude_channel_from_hiding);
        menuNames.put(MainUIData.MENU_ITEM_REFRESH_SECTION, R.string.refresh_section);

        for (ContextMenuProvider provider : new ContextMenuManager(getContext()).getProviders()) {
            menuNames.put(provider.getId(), provider.getTitleResId());
        }

        return menuNames;
    }

    private void appendTopButtonsCategory(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        for (int[] pair : new int[][] {
                {R.string.settings_search, MainUIData.TOP_BUTTON_SEARCH},
                {R.string.settings_language_country, MainUIData.TOP_BUTTON_CHANGE_LANGUAGE},
                {R.string.settings_accounts, MainUIData.TOP_BUTTON_BROWSE_ACCOUNTS}}) {
            options.add(UiOptionItem.from(getContext().getString(pair[0]), optionItem -> {
                if (optionItem.isSelected()) {
                    mMainUIData.setTopButtonEnabled(pair[1]);
                } else {
                    mMainUIData.setTopButtonDisabled(pair[1]);
                }
            }, mMainUIData.isTopButtonEnabled(pair[1])));
        }

        settingsPresenter.appendToggleCategory(getContext().getString(R.string.settings_buttons_options), options);
    }

    private void appendColorScheme(SettingsRows settingsPresenter) {
        List<ColorScheme> colorSchemes = mMainUIData.getColorSchemes();

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.color_scheme), fromColorSchemes(colorSchemes));
    }

    private List<OptionItem> fromColorSchemes(List<ColorScheme> colorSchemes) {
        List<OptionItem> styleOptions = new ArrayList<>();

        boolean isClassic = mMainUIData.getSkinId() == MainUIData.SKIN_CLASSIC;

        for (ColorScheme colorScheme : colorSchemes) {
            // The classic skin has no gradients: shows them as Dark Grey, so only the one picked stays in its list
            if (isClassic && colorScheme.isGradient() && !colorScheme.equals(mMainUIData.getColorScheme())) {
                continue;
            }

            OptionItem schemeOption = UiOptionItem.from(
                    getContext().getString(colorScheme.nameResId),
                    // The screen behind the panel takes the new colors at once, the others as they come back (see MotherActivity).
                    // Custom as any other: its theme, the default one until one is made (Customize theme, below the list).
                    option -> {
                        mMainUIData.setColorScheme(colorScheme);
                        MotherActivity.onThemePicked(getContext());
                    },
                    colorScheme.equals(mMainUIData.getColorScheme()));
            // The modern settings page shows the schemes as tiles of their colors (see ModernDialogPageView)
            schemeOption.setSwatchId(colorScheme.id);
            styleOptions.add(schemeOption);
        }

        return styleOptions;
    }

    private void appendSkins(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        for (int skinId : Skins.getSkinIds()) {
            options.add(UiOptionItem.from(
                    getContext().getString(Skins.getSkinNameResId(skinId)),
                    // The screen behind the panel takes the new skin at once, the others as they come back (see MotherActivity)
                    option -> {
                        mMainUIData.setSkinId(skinId);
                        MotherActivity.onThemePicked(getContext());
                    },
                    skinId == mMainUIData.getSkinId()));
        }

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.settings_skins), options);
    }

    /**
     * The account button of the classic skin (top left) goes from the last account back to the first, never to None
     */
    private void appendHideNoneAccount(SettingsRows settingsPresenter) {
        AccountsData accountsData = AccountsData.instance(getContext());

        settingsPresenter.appendSingleSwitch(UiOptionItem.from(getContext().getString(R.string.hide_none_account,
                getContext().getString(R.string.dialog_account_none), getContext().getString(R.string.skin_classic)),
                option -> accountsData.setNoneAccountHidden(option.isSelected()), accountsData.isNoneAccountHidden()));
    }

    private void appendCardPreviews(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        for (int[] pair : new int[][] {
                {R.string.option_disabled, MainUIData.CARD_PREVIEW_DISABLED},
                {R.string.card_preview_full, MainUIData.CARD_PREVIEW_FULL},
                {R.string.card_preview_muted, MainUIData.CARD_PREVIEW_MUTED}}) {
            options.add(UiOptionItem.from(getContext().getString(pair[0]), optionItem -> {
                mMainUIData.setCardPreviewType(pair[1]);
            }, mMainUIData.getCardPreviewType() == pair[1]));
        }

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.card_preview), options);
    }

    private void appendCardStyle(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        OptionItem multilineTitle = UiOptionItem.from(getContext().getString(R.string.card_multiline_title),
                option -> mMainUIData.setCardMultilineTitleEnabled(option.isSelected()), mMainUIData.isCardMultilineTitleEnabled());

        OptionItem multilineSubtitle = UiOptionItem.from(getContext().getString(R.string.card_multiline_subtitle),
                option -> mMainUIData.setCardMultilineSubtitleEnabled(option.isSelected()), mMainUIData.isCardMultilineSubtitleEnabled());

        OptionItem autoScrolledTitle = UiOptionItem.from(getContext().getString(R.string.card_auto_scrolled_title),
                option -> mMainUIData.setCardTextAutoScrollEnabled(option.isSelected()), mMainUIData.isCardTextAutoScrollEnabled());

        OptionItem unlocalizedTitle = UiOptionItem.from(getContext().getString(R.string.card_unlocalized_titles),
                option -> mMainUIData.setUnlocalizedTitlesEnabled(option.isSelected()), mMainUIData.isUnlocalizedTitlesEnabled());

        OptionItem shortsDate = UiOptionItem.from(getContext().getString(R.string.card_shorts_date),
                option -> mMainUIData.setShortsDateEnabled(option.isSelected()), mMainUIData.isShortsDateEnabled());

        OptionItem roundedCardCorners = UiOptionItem.from(getContext().getString(R.string.rounded_card_corners),
                option -> {
                    if (option.isSelected()) {
                        mMainUIData.setUiTweakEnabled(MainUIData.UI_TWEAK_ROUNDED_CORNERS);
                    } else {
                        mMainUIData.setUiTweakDisabled(MainUIData.UI_TWEAK_ROUNDED_CORNERS);
                    }
                    mRestartApp = true;
                },
                mMainUIData.isUiTweakEnabled(MainUIData.UI_TWEAK_ROUNDED_CORNERS));
        
        options.add(multilineTitle);
        // Not in a skin whose cards always show the channel and the views or the date on two lines
        if (!Skins.getTraits().hasFixedCardSubtitle()) {
            options.add(multilineSubtitle);
        }
        if (Build.VERSION.SDK_INT > 19) {
            options.add(autoScrolledTitle);
        }
        options.add(unlocalizedTitle);
        options.add(shortsDate);
        // Only a skin whose cards have them
        if (Skins.getTraits().hasCardBadges()) {
            options.add(UiOptionItem.from(getContext().getString(R.string.card_badges), getContext().getString(R.string.card_badges_desc),
                    option -> mMainUIData.setCardBadgesEnabled(option.isSelected()), mMainUIData.isCardBadgesEnabled()));
            // Not where no decoder plays YouTube's HDR as HDR (e.g. a Shield): it would never show (see HdrBadges)
            if (HdrBadges.isHdrDecodable()) {
                options.add(UiOptionItem.from(getContext().getString(R.string.card_hdr_badge), getContext().getString(R.string.card_hdr_badge_desc),
                        option -> mMainUIData.setCardHdrBadgeEnabled(option.isSelected()), mMainUIData.isCardHdrBadgeEnabled()));
            }
        }
        options.add(roundedCardCorners);

        lockUnlocalizedTitles(unlocalizedTitle, options);

        settingsPresenter.appendToggleCategory(getContext().getString(R.string.cards_style), options);
    }

    /**
     * The unlocalized titles and DeArrow's crowdsourced ones aren't on together: off, the item is greyed out while those are on, with a
     * note that says where they are (see AppDialogUtil#lockWhileOtherIsOn). In this panel and in DeArrow's (see
     * DeArrowSettingsPresenter#appendSwitches): this one turned DeArrow's off unseen (SmartTube #6693), another turned on both.
     */
    private void lockUnlocalizedTitles(OptionItem unlocalizedTitles, List<OptionItem> options) {
        AppDialogUtil.lockWhileOtherIsOn(getContext(), unlocalizedTitles, mDeArrowData.isReplaceTitlesEnabled(),
                getContext().getString(R.string.crowdsoursed_titles),
                AppDialogUtil.settingsPath(getContext(), R.string.settings_main_ui, R.string.dearrow_provider), options);
    }

    private void appendCardTitleLines(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        for (int linesNum : new int[] {1, 2, 3, 4}) {
            options.add(UiOptionItem.from(String.format("%s", linesNum),
                    optionItem -> mMainUIData.setCartTitleLinesNum(linesNum),
                    linesNum == mMainUIData.getCardTitleLinesNum()));
        }

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.card_title_lines_num), options);
    }

    private void appendThumbSource(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        for (int[] pair : new int[][] {
                {R.string.thumb_quality_default, ClickbaitRemover.THUMB_QUALITY_DEFAULT},
                {R.string.thumb_quality_start, ClickbaitRemover.THUMB_QUALITY_START},
                {R.string.thumb_quality_middle, ClickbaitRemover.THUMB_QUALITY_MIDDLE},
                {R.string.thumb_quality_end, ClickbaitRemover.THUMB_QUALITY_END}}) {
            options.add(UiOptionItem.from(getContext().getString(pair[0]),
                    optionItem -> mMainUIData.setThumbQuality(pair[1]),
                    mMainUIData.getThumbQuality() == pair[1]
                    ));
        }

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.card_content), options);
    }

    private void appendChannelSortingCategory(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        for (int[] pair : new int[][] {
                {R.string.sorting_most_relevant, MainUIData.CHANNEL_SORTING_MOST_RELEVANT},
                {R.string.sorting_alphabetically, MainUIData.CHANNEL_SORTING_NAME},
                {R.string.sorting_by_new_content, MainUIData.CHANNEL_SORTING_NEW_CONTENT}}) {
            options.add(UiOptionItem.from(getContext().getString(pair[0]), optionItem -> {
                mMainUIData.setChannelCategorySorting(pair[1]);
                BrowsePresenter.instance(getContext()).updateChannelSorting();
            }, mMainUIData.getChannelCategorySorting() == pair[1]));
        }

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.channels_section_sorting), options);
    }

    /**
     * By title, so that they don't move around, or as YouTube gives them, the latest edited first (see BrowsePresenter.updatePlaylistsStyle).
     * Under its label, the order a playlist's videos are in: YouTube's saved one, or the one picked for it with Sort playlist (see
     * PlaylistOrderKeeper).<br/>
     * Two groups of radio rows in one list (see setRadioGroup).
     */
    private void appendPlaylistsSortingCategory(SettingsRows settingsPresenter) {
        List<OptionItem> sortings = new ArrayList<>();

        for (int[] pair : new int[][] {
                {R.string.sorting_alphabetically, MainUIData.PLAYLISTS_SORTING_NAME},
                {R.string.sorting_last_edited, MainUIData.PLAYLISTS_SORTING_LAST_EDITED}}) {
            sortings.add(UiOptionItem.from(getContext().getString(pair[0]), optionItem -> {
                if (onRadioSelect(optionItem, sortings)) {
                    mMainUIData.setPlaylistsSorting(pair[1]);
                    BrowsePresenter.instance(getContext()).updatePlaylistsStyle();
                }
            }, mMainUIData.getPlaylistsSorting() == pair[1]));
        }

        List<OptionItem> orderSources = new ArrayList<>();

        for (int[] triple : new int[][] {
                {R.string.playlist_order_source_youtube, R.string.playlist_order_source_youtube_desc, MainUIData.PLAYLIST_ORDER_YOUTUBE},
                {R.string.playlist_order_source_local, R.string.playlist_order_source_local_desc, MainUIData.PLAYLIST_ORDER_LOCAL}}) {
            orderSources.add(UiOptionItem.from(getContext().getString(triple[0]), getContext().getString(triple[1]), optionItem -> {
                if (onRadioSelect(optionItem, orderSources)) {
                    mMainUIData.setPlaylistOrderSource(triple[2]);
                }
            }, mMainUIData.getPlaylistOrderSource() == triple[2]));
        }

        setRadioGroup(sortings);
        setRadioGroup(orderSources);

        List<OptionItem> options = new ArrayList<>(sortings);

        OptionItem separator = UiOptionItem.from("");
        separator.setSeparator(true);
        options.add(separator);

        OptionItem label = UiOptionItem.from(getContext().getString(R.string.playlist_order_source));
        label.setLabel(true);
        options.add(label);
        options.addAll(orderSources);

        settingsPresenter.appendCheckedCategory(getContext().getString(R.string.playlists_section_sorting), options);
    }

    /**
     * A group of radio rows in a checked list, one of them always checked: checking a row unchecks the others, which are told first
     * (see onRadioSelect)
     */
    private static void setRadioGroup(List<OptionItem> group) {
        for (OptionItem item : group) {
            List<OptionItem> others = new ArrayList<>(group);
            others.remove(item);
            item.setRadio(others.toArray(new OptionItem[0]));
        }
    }

    /**
     * @return true when the row was checked: its setting is the one picked, and the others of the group are unchecked. Unchecked, it
     * stays checked (the list backs the change out, see AppPreferenceManager): clicking the checked row keeps it, and checking another
     * row unchecks it right after.
     */
    private static boolean onRadioSelect(OptionItem item, List<OptionItem> group) {
        if (!item.isSelected()) {
            item.setSelected(true);
            return false;
        }

        for (OptionItem other : group) {
            if (other != item) {
                other.setSelected(false);
            }
        }

        return true;
    }

    /**
     * By title, so that they don't move around, or as YouTube gives them, the latest edited first (see AppDialogUtil.createPlaylistOptions)
     */
    private void appendAddToPlaylistSortingCategory(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        for (int[] pair : new int[][] {
                {R.string.sorting_alphabetically, MainUIData.ADD_TO_PLAYLIST_SORTING_NAME},
                {R.string.sorting_last_edited, MainUIData.ADD_TO_PLAYLIST_SORTING_LAST_EDITED}}) {
            options.add(UiOptionItem.from(getContext().getString(pair[0]), optionItem -> mMainUIData.setAddToPlaylistSorting(pair[1]),
                    mMainUIData.getAddToPlaylistSorting() == pair[1]));
        }

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.add_to_playlist_sorting), options);
    }

    private void appendPlaylistsCategoryStyle(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        for (int[] pair : new int[][] {
                {R.string.playlists_style_grid, MainUIData.PLAYLISTS_STYLE_GRID},
                {R.string.playlists_style_rows, MainUIData.PLAYLISTS_STYLE_ROWS}}) {
            options.add(UiOptionItem.from(getContext().getString(pair[0]), optionItem -> {
                mMainUIData.setPlaylistsStyle(pair[1]);
                BrowsePresenter.instance(getContext()).updatePlaylistsStyle();
            }, mMainUIData.getPlaylistsStyle() == pair[1]));
        }

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.playlists_style), options);
    }

    private void appendScaleUI(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        for (float scale : new float[] {0.4f, 0.5f, 0.6f, 0.65f, 0.7f, 0.75f, 0.8f, 0.85f, 0.9f, 0.95f, 1.0f, 1.05f, 1.1f, 1.15f, 1.2f, 1.25f, 1.3f, 1.35f, 1.4f}) {
            options.add(UiOptionItem.from(String.format("%sx", scale),
                    optionItem -> {
                        mMainUIData.setUIScale(scale);
                        mRestartApp = true;
                    },
                    Helpers.floatEquals(scale, mMainUIData.getUIScale())));
        }

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.scale_ui), options);
    }

    private void appendCardTextScrollSpeed(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        for (float factor : new float[] {1, 1.5f, 2, 2.5f, 3, 3.5f, 4, 4.5f, 5, 5.5f, 6, 6.5f, 7, 7.5f, 8}) {
            options.add(UiOptionItem.from(String.format("%sx", Helpers.formatFloat(factor)),
                    optionItem -> mMainUIData.setCardTextScrollSpeed(factor),
                    Helpers.floatEquals(factor, mMainUIData.getCardTextScrollSpeed())));
        }

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.card_text_scroll_factor), options);
    }

    private void appendVideoGridScale(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        for (float scale : new float[] {0.5f, 0.6f, 0.7f, 0.8f, 0.9f, 1.0f, 1.1f, 1.2f, 1.25f, 1.3f, 1.35f, 1.4f, 1.5f}) {
            options.add(UiOptionItem.from(String.format("%sx", scale),
                    optionItem -> {
                        mMainUIData.setVideoGridScale(scale);
                        mRestartApp = true;
                    },
                    Helpers.floatEquals(scale, mMainUIData.getVideoGridScale())));
        }

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.video_grid_scale), options);
    }

    private void appendTimeFormatCategory(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        options.add(UiOptionItem.from(
                getContext().getString(R.string.time_format_24),
                option -> {
                    mGeneralData.set24HourLocaleEnabled(true);
                    mRestartApp = true;
                },
                mGeneralData.is24HourLocaleEnabled()));

        options.add(UiOptionItem.from(
                getContext().getString(R.string.time_format_12),
                option -> {
                    mGeneralData.set24HourLocaleEnabled(false);
                    mRestartApp = true;
                },
                !mGeneralData.is24HourLocaleEnabled()));

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.time_format), options);
    }

    private void appendMiscCategory(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        OptionItem unlocalizedTitles = UiOptionItem.from(getContext().getString(R.string.card_unlocalized_titles),
                option -> mMainUIData.setUnlocalizedTitlesEnabled(option.isSelected()),
                mMainUIData.isUnlocalizedTitlesEnabled());
        options.add(unlocalizedTitles);

        options.add(UiOptionItem.from(getContext().getString(R.string.fullscreen_mode),
                option -> {
                    mGeneralData.setFullscreenModeEnabled(option.isSelected());
                    mRestartApp = true;
                },
                mGeneralData.isFullscreenModeEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.pinned_channel_rows),
                optionItem -> {
                    mMainUIData.setPinnedChannelRowsEnabled(optionItem.isSelected());
                    mRestartApp = true;
                },
                mMainUIData.isPinnedChannelRowsEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.playlists_rows),
                optionItem -> {
                    mMainUIData.setPlaylistsStyle(optionItem.isSelected() ? MainUIData.PLAYLISTS_STYLE_ROWS : MainUIData.PLAYLISTS_STYLE_GRID);
                    BrowsePresenter.instance(getContext()).updatePlaylistsStyle();
                },
                mMainUIData.getPlaylistsStyle() == MainUIData.PLAYLISTS_STYLE_ROWS));

        lockUnlocalizedTitles(unlocalizedTitles, options);

        settingsPresenter.appendToggleCategory(getContext().getString(R.string.settings_misc_options), options);
    }
}
