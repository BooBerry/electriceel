package com.liskovsoft.smartyoutubetv2.common.app.presenters.settings;

import android.content.Context;
import android.util.Pair;

import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsRows;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.base.BasePresenter;
import com.liskovsoft.smartyoutubetv2.common.misc.AiSListManager;
import com.liskovsoft.smartyoutubetv2.common.prefs.AiSListFilterData;
import com.liskovsoft.smartyoutubetv2.common.prefs.FilterExclusionData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import java.util.ArrayList;
import java.util.List;

/**
 * AiSList of AI filtering (see AiFilteringSettingsPresenter): its two lists, the reports and the state of the lists.
 * Also the menu of a list, which YouTube's AI label has too: where it applies, whether it marks instead of hiding, the marker color.
 * The label's menu also has the channels excluded from its hiding.<br/>
 * A list's menu has lists only, no switch: the modern and hybrid skins show a page of menus as cards, and one with a switch as
 * rows (see ModernDialogPageView.isMenus), so a switch in the label's menu made it look unlike the menus of AiSList's lists.
 */
public class AiSListSettingsPresenter extends BasePresenter<Void> {
    private static final int[][] SECTIONS = {
            {AiSListFilterData.SECTION_HOME, R.string.header_home},
            {AiSListFilterData.SECTION_SEARCH, R.string.title_search},
            {AiSListFilterData.SECTION_SUBSCRIPTIONS, R.string.header_subscriptions},
            {AiSListFilterData.SECTION_SUGGESTIONS, R.string.suggestions},
            {AiSListFilterData.SECTION_CHANNELS, R.string.header_channels},
            {AiSListFilterData.SECTION_HISTORY, R.string.header_history},
            {AiSListFilterData.SECTION_PLAYLISTS, R.string.header_playlists},
            {AiSListFilterData.SECTION_WATCH_LATER, R.string.aislist_watch_later},
            {AiSListFilterData.SECTION_CHANNEL_GROUPS, R.string.subscription_groups}
    };
    private static final int[][] MARK_MODES = {
            {R.string.aislist_mark_off, AiSListFilterData.MARK_MODE_OFF},
            {R.string.aislist_mark_in_mark_only, AiSListFilterData.MARK_MODE_MARK_ONLY_SECTIONS},
            {R.string.aislist_mark_instead_of_hide, AiSListFilterData.MARK_MODE_ALL}
    };
    private static final int[][] REPORT_AS = {
            {R.string.aislist_report_as_anonymous, AiSListFilterData.REPORT_AS_ANONYMOUS},
            {R.string.aislist_report_as_account_name, AiSListFilterData.REPORT_AS_ACCOUNT_NAME}
    };
    // Also the colors of the Collaborations and Watch later labels (see SectionFilterSettingsPresenter)
    static final int[][] MARK_COLORS = {
            {R.string.aislist_mark_color_off, AiSListFilterData.MARK_COLOR_OFF},
            {R.string.aislist_color_red, AiSListFilterData.MARK_COLOR_RED},
            {R.string.aislist_color_orange, AiSListFilterData.MARK_COLOR_ORANGE},
            {R.string.aislist_color_yellow, AiSListFilterData.MARK_COLOR_YELLOW},
            {R.string.aislist_color_green, AiSListFilterData.MARK_COLOR_GREEN},
            {R.string.aislist_color_blue, AiSListFilterData.MARK_COLOR_BLUE},
            {R.string.aislist_color_purple, AiSListFilterData.MARK_COLOR_PURPLE}
    };
    private final AiSListFilterData mFilterData;

    private AiSListSettingsPresenter(Context context) {
        super(context);
        mFilterData = AiSListFilterData.instance(context);
    }

    public static AiSListSettingsPresenter instance(Context context) {
        return new AiSListSettingsPresenter(context);
    }

    public void show(Runnable onFinish) {
        // As it opens, not as its rows are made (the settings search makes them too): e.g. the download at start failed
        AiSListManager.instance(getContext()).loadIfNeeded();
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.aislist_provider),
                this::appendRows, onFinish);
    }

    /**
     * The rows of the panel show shows (see SettingsPanel)
     */
    public void appendRows(SettingsRows settingsPresenter) {
        appendListMenu(settingsPresenter, AiSListFilterData.LIST_BLOCKLIST, R.string.aislist_blocklist, null);
        appendListMenu(settingsPresenter, AiSListFilterData.LIST_WARNLIST, R.string.aislist_warnlist, null);
        appendReportsMenu(settingsPresenter);
        appendStatus(settingsPresenter);
        appendLinks(settingsPresenter);
    }

    public void show() {
        show(null);
    }

    /**
     * A list's own menu: where it applies, whether it marks instead of hiding, and the marker color
     * @param list one of AiSListFilterData.LIST_*
     * @param description what the list is, under its title, or null
     */
    void appendListMenu(SettingsRows settingsPresenter, int list, int titleResId, CharSequence description) {
        String title = getContext().getString(titleResId);
        OptionItem listMenu = UiOptionItem.from(title, description, option -> showListMenu(list, title));
        // Opens a list: its rows are found by the settings search (see setPanel)
        listMenu.setMenu(true);
        listMenu.setPanel(rows -> appendListMenuRows(rows, list));
        settingsPresenter.appendSingleButton(listMenu);
    }

    /**
     * The button on the main screen that turns the hiding of every list off and on (see QuickTogglePresenter).
     * Shown there while a list is set to hide.
     */
    void appendQuickToggleSwitch(SettingsRows settingsPresenter) {
        settingsPresenter.appendSingleSwitch(UiOptionItem.from(getContext().getString(R.string.quick_toggle),
                option -> {
                    if (option.isSelected()) {
                        // Starts on: the videos are hidden as before
                        mFilterData.setQuickToggleHiding(true);
                    }

                    mFilterData.setQuickToggleEnabled(option.isSelected());
                },
                mFilterData.isQuickToggleEnabled()));
    }

    private void showListMenu(int list, String title) {
        AppDialogPresenter dialogPresenter = AppDialogPresenter.instance(getContext());
        appendListMenuRows(dialogPresenter, list);
        dialogPresenter.showDialog(title);
    }

    /**
     * The rows of the menu showListMenu shows (see SettingsPanel)
     */
    private void appendListMenuRows(SettingsRows settingsPresenter, int list) {
        appendSectionsCategory(settingsPresenter, list);
        OptionItem[] markModes = appendMarkMode(settingsPresenter, list);
        appendMarkColor(settingsPresenter, list, markModes);

        if (list == AiSListFilterData.LIST_YOUTUBE_LABEL) {
            appendExcludedChannelsCategory(settingsPresenter);
        }
    }

    /**
     * The player says a video is labelled when it starts, in a toast (see SuggestionsController), while the label is on somewhere.
     * Off until turned on.
     * AiSList's lists have none: a channel's listing isn't said in the player.<br/>
     * Next to the label's menu (see AiFilteringSettingsPresenter), not in it: a list's menu has lists only.
     */
    void appendLabelNoticeSwitch(SettingsRows settingsPresenter) {
        settingsPresenter.appendSingleSwitch(UiOptionItem.from(getContext().getString(R.string.ai_label_notification),
                optionItem -> mFilterData.setLabelNoticeEnabled(optionItem.isSelected()),
                mFilterData.isLabelNoticeEnabled()));
    }

    /**
     * The channels excluded from the hiding of YouTube's AI label in the video context menu (see FilterExclusionSettingsPresenter),
     * only when there's one. Unchecking includes a channel again. It stays in the list until the list is opened again, so it can be
     * checked back. AiSList's lists have none: they're lists of channels.
     */
    private void appendExcludedChannelsCategory(SettingsRows settingsPresenter) {
        FilterExclusionData data = FilterExclusionData.instance(getContext());
        List<Pair<String, String>> channels = data.getChannels(FilterExclusionData.FILTER_AI_LABEL);

        if (channels.isEmpty()) {
            return;
        }

        List<OptionItem> options = new ArrayList<>();

        for (Pair<String, String> channel : channels) {
            options.add(UiOptionItem.from(channel.second != null ? channel.second : channel.first,
                    option -> data.setExcluded(FilterExclusionData.FILTER_AI_LABEL, channel.first, channel.second, option.isSelected()),
                    true));
        }

        settingsPresenter.appendCheckedCategory(getContext().getString(R.string.excluded_channels), options);
    }

    private void appendSectionsCategory(SettingsRows settingsPresenter, int list) {
        List<OptionItem> options = new ArrayList<>();

        // Everything is first. The other choices are greyed out while it's checked.
        OptionItem everything = UiOptionItem.from(getContext().getString(R.string.aislist_everything),
                optionItem -> mFilterData.setEverythingEnabled(list, optionItem.isSelected()),
                mFilterData.isEverythingEnabled(list));
        options.add(everything);

        for (int[] pair : SECTIONS) {
            OptionItem section = UiOptionItem.from(getSectionTitle(pair[0], pair[1]),
                    optionItem -> mFilterData.setHideEnabled(list, pair[0], optionItem.isSelected()),
                    mFilterData.isSectionChecked(list, pair[0]));
            section.setDisabledBy(everything);
            options.add(section);
        }

        settingsPresenter.appendCheckedCategory(getContext().getString(R.string.aislist_sections), options);
    }

    private String getSectionTitle(int section, int titleResId) {
        String title = getContext().getString(titleResId);

        return AiSListFilterData.isMarkOnly(section) ? getContext().getString(R.string.aislist_mark_only, title) : title;
    }

    /**
     * @return the modes that mark videos
     */
    private OptionItem[] appendMarkMode(SettingsRows settingsPresenter, int list) {
        List<OptionItem> options = new ArrayList<>();
        List<OptionItem> markingModes = new ArrayList<>();

        for (int[] pair : MARK_MODES) {
            // Blocked AI Channels has the channels of AiSList's lists only
            String description = pair[1] == AiSListFilterData.MARK_MODE_ALL && list != AiSListFilterData.LIST_YOUTUBE_LABEL ?
                    getContext().getString(R.string.aislist_mark_instead_of_hide_desc) : null;
            OptionItem option = UiOptionItem.from(getContext().getString(pair[0]), description,
                    optionItem -> mFilterData.setMarkMode(list, pair[1]),
                    mFilterData.getMarkMode(list) == pair[1]);
            options.add(option);

            if (pair[1] != AiSListFilterData.MARK_MODE_OFF) {
                markingModes.add(option);
            }
        }

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.aislist_mark_videos), options);
        return markingModes.toArray(new OptionItem[0]);
    }

    /**
     * Greyed out while the list's marking is off
     */
    private void appendMarkColor(SettingsRows settingsPresenter, int list, OptionItem[] markModes) {
        List<OptionItem> options = new ArrayList<>();

        for (int[] pair : MARK_COLORS) {
            OptionItem option = UiOptionItem.from(getContext().getString(pair[0]),
                    optionItem -> mFilterData.setMarkColor(list, pair[1]),
                    mFilterData.getMarkColor(list) == pair[1]);
            option.setRequired(markModes);
            options.add(option);
        }

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.aislist_mark_color), options);
    }

    /**
     * How the channels reported from the context menu are sent (see AiSListReportPresenter)
     */
    private void appendReportsMenu(SettingsRows settingsPresenter) {
        String title = getContext().getString(R.string.aislist_reports);
        OptionItem reportsMenu = UiOptionItem.from(title, option -> showReportsMenu(title));
        // Opens a list: its rows are found by the settings search (see setPanel)
        reportsMenu.setMenu(true);
        reportsMenu.setPanel(this::appendReportsMenuRows);
        settingsPresenter.appendSingleButton(reportsMenu);
    }

    private void showReportsMenu(String title) {
        AppDialogPresenter dialogPresenter = AppDialogPresenter.instance(getContext());
        appendReportsMenuRows(dialogPresenter);
        dialogPresenter.showDialog(title);
    }

    /**
     * The rows of the menu showReportsMenu shows (see SettingsPanel)
     */
    private void appendReportsMenuRows(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        for (int[] pair : REPORT_AS) {
            String description = pair[1] == AiSListFilterData.REPORT_AS_ACCOUNT_NAME ?
                    getContext().getString(R.string.aislist_report_as_account_name_desc) : null;
            options.add(UiOptionItem.from(getContext().getString(pair[0]), description,
                    optionItem -> mFilterData.setReportAs(pair[1]),
                    mFilterData.getReportAs() == pair[1]));
        }

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.aislist_report_as), options);

        settingsPresenter.appendSingleSwitch(UiOptionItem.from(getContext().getString(R.string.aislist_block_on_report),
                getContext().getString(R.string.aislist_block_on_report_desc),
                optionItem -> mFilterData.setBlockOnReportEnabled(optionItem.isSelected()),
                mFilterData.isBlockOnReportEnabled()));
    }

    private void appendStatus(SettingsRows settingsPresenter) {
        AiSListManager manager = AiSListManager.instance(getContext());

        String status = manager.getUpdatedTimeMs() > 0 ?
                getContext().getString(R.string.aislist_status, manager.getBlocklistSize(), manager.getWarnlistSize()) :
                getContext().getString(R.string.aislist_status_not_loaded);

        settingsPresenter.appendSingleButton(UiOptionItem.from(status, option -> {}));
    }

    private void appendLinks(SettingsRows settingsPresenter) {
        OptionItem webSiteOption = UiOptionItem.from(getContext().getString(R.string.aislist_about),
                option -> Utils.openLink(getContext(), getContext().getString(R.string.aislist_provider_url)));

        settingsPresenter.appendSingleButton(webSiteOption);
    }
}
