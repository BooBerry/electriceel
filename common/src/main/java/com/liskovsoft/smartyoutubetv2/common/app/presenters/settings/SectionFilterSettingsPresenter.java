package com.liskovsoft.smartyoutubetv2.common.app.presenters.settings;

import android.content.Context;
import android.util.Pair;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsRows;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.base.BasePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.service.SidebarService;
import com.liskovsoft.smartyoutubetv2.common.prefs.CategoryFilterData;
import com.liskovsoft.smartyoutubetv2.common.prefs.CollaborationsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.ExploreTopicsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.FilterExclusionData;
import com.liskovsoft.smartyoutubetv2.common.prefs.SectionFilterData;
import com.liskovsoft.smartyoutubetv2.common.prefs.MembersData;
import com.liskovsoft.smartyoutubetv2.common.prefs.ShowsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.StreamedData;
import com.liskovsoft.smartyoutubetv2.common.prefs.TopChannelsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.WatchLaterData;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map.Entry;

/**
 * A card of the Content Filtering settings that shows, marks or hides a filter's videos, each section as picked for it, the color of
 * the label, the channels excluded from the hiding and the quick toggle of the hiding
 * (e.g. Collaborations, Watch later, Shows, Member videos, Streamed or Live, Top channels you watch, Explore more topics, a category of Home)
 */
public class SectionFilterSettingsPresenter extends BasePresenter<Void> {
    // Outside the sidebar: the title, the section id the filter knows it by (see VideoGroup.getFilterSectionId)
    private static final int[][] PAGE_SECTIONS = {
            {R.string.title_search, MediaGroup.TYPE_SEARCH},
            {R.string.channel_pages, MediaGroup.TYPE_CHANNEL},
            {R.string.suggestions, MediaGroup.TYPE_SUGGESTIONS}
    };
    private final SectionFilterData mData;
    private final SidebarService mSidebarService;
    private final int mTitleResId;
    private final int[][] mModes; // the title of each mode, the mode
    private final int mMarkDescResId;
    private final boolean mHasSections; // false for a filter of a single section: its mode is the filter's
    private final boolean mHasPageSections; // also in search, on channel pages and in the player's suggestions
    private final int mExclusionFilter; // the FilterExclusionData.FILTER_* channels are excluded from, or 0
    private final boolean mHasQuickToggle; // the button on the main screen turns the hiding off and on (see QuickTogglePresenter)

    private SectionFilterSettingsPresenter(Context context, SectionFilterData data, int titleResId,
                                           int showResId, int markResId, int markDescResId, int hideResId, boolean hasSections,
                                           boolean hasPageSections, int exclusionFilter, boolean hasQuickToggle) {
        super(context);
        mData = data;
        mSidebarService = SidebarService.instance(context);
        mTitleResId = titleResId;
        mModes = new int[][] {
                {showResId, SectionFilterData.MODE_SHOW},
                {markResId, SectionFilterData.MODE_MARK},
                {hideResId, SectionFilterData.MODE_HIDE}
        };
        mMarkDescResId = markDescResId;
        mHasSections = hasSections;
        mHasPageSections = hasPageSections;
        mExclusionFilter = exclusionFilter;
        mHasQuickToggle = hasQuickToggle;
    }

    public static SectionFilterSettingsPresenter collaborations(Context context) {
        return new SectionFilterSettingsPresenter(context, CollaborationsData.instance(context), R.string.collaborations,
                R.string.collaborations_show, R.string.collaborations_mark, R.string.collaborations_mark_desc, R.string.collaborations_hide,
                true, true, FilterExclusionData.FILTER_COLLABORATIONS, true);
    }

    public static SectionFilterSettingsPresenter watchLater(Context context) {
        return new SectionFilterSettingsPresenter(context, WatchLaterData.instance(context), R.string.watch_later,
                R.string.watch_later_show, R.string.watch_later_mark, R.string.watch_later_mark_desc, R.string.watch_later_hide,
                true, true, FilterExclusionData.FILTER_WATCH_LATER, true);
    }

    public static SectionFilterSettingsPresenter shows(Context context) {
        return new SectionFilterSettingsPresenter(context, ShowsData.instance(context), R.string.shows,
                R.string.shows_show, R.string.shows_mark, R.string.shows_mark_desc, R.string.shows_hide,
                true, true, 0, false);
    }

    /**
     * Hidden by default (see MembersData)
     */
    public static SectionFilterSettingsPresenter members(Context context) {
        return new SectionFilterSettingsPresenter(context, MembersData.instance(context), R.string.members,
                R.string.members_show, R.string.members_mark, R.string.members_mark_desc, R.string.members_hide,
                true, true, 0, false);
    }

    public static SectionFilterSettingsPresenter streamed(Context context) {
        return new SectionFilterSettingsPresenter(context, StreamedData.instance(context), R.string.streamed,
                R.string.streamed_show, R.string.streamed_mark, R.string.streamed_mark_desc, R.string.streamed_hide,
                true, true, FilterExclusionData.FILTER_STREAMED, true);
    }

    public static SectionFilterSettingsPresenter topChannels(Context context) {
        return new SectionFilterSettingsPresenter(context, TopChannelsData.instance(context), R.string.top_channels,
                R.string.top_channels_show, R.string.top_channels_mark, R.string.top_channels_mark_desc, R.string.top_channels_hide,
                true, false, 0, false);
    }

    /**
     * Home only (see CategoryFilterData)
     */
    public static SectionFilterSettingsPresenter category(Context context, CategoryFilterData data) {
        return new SectionFilterSettingsPresenter(context, data, data.getTitleResId(),
                R.string.categories_show, R.string.categories_mark, data.getMarkDescResId(), R.string.categories_hide,
                false, false, 0, false);
    }

    public static SectionFilterSettingsPresenter exploreTopics(Context context) {
        return new SectionFilterSettingsPresenter(context, ExploreTopicsData.instance(context), R.string.explore_topics,
                R.string.explore_topics_show, R.string.explore_topics_mark, R.string.explore_topics_mark_desc, R.string.explore_topics_hide,
                true, false, 0, false);
    }

    public void show() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(mTitleResId), this::appendRows, null);
    }

    /**
     * The rows of the panel show shows (see SettingsPanel)
     */
    public void appendRows(SettingsRows presenter) {
        List<OptionItem> hideModes = new ArrayList<>();
        List<OptionItem> markModes = new ArrayList<>();
        List<OptionCategory> modeCategories = mHasSections ? createSectionCategories(hideModes, markModes)
                : Collections.singletonList(createModeCategory(hideModes, markModes));

        appendQuickToggleSwitch(presenter, hideModes);

        for (OptionCategory category : modeCategories) {
            presenter.appendCategory(category);
        }

        appendMarkColorCategory(presenter, markModes);
        appendExcludedChannelsCategory(presenter);
    }

    /**
     * The mode of a filter of a single section, the filter's
     */
    private OptionCategory createModeCategory(List<OptionItem> hideModes, List<OptionItem> markModes) {
        List<OptionItem> options = new ArrayList<>();

        for (int[] pair : mModes) {
            OptionItem option = UiOptionItem.from(getContext().getString(pair[0]), getModeDescription(pair[1]),
                    optionItem -> mData.setMode(pair[1]),
                    mData.getMode() == pair[1]);
            options.add(option);
            addMode(option, pair[1], hideModes, markModes);
        }

        // Titled as SponsorBlock's: not the filter's own name, which its page is titled with (e.g. a category of Home)
        return OptionCategory.radioList(getContext().getString(R.string.content_block_action_type), options);
    }

    /**
     * A row per section, the mode picked for it: the same sections as Hide videos older than, then Search, Channel pages and the
     * player's Suggestions for a filter of videos found there too, as far as it applies there (see SectionFilterData.isFilteredSection).
     * Such a filter has the sections of the subscription groups too, after Subscriptions.
     * History has no Hide: nothing is hidden from it, its videos are marked instead.
     */
    private List<OptionCategory> createSectionCategories(List<OptionItem> hideModes, List<OptionItem> markModes) {
        List<int[]> titledSections = new ArrayList<>();

        for (Entry<Integer, Integer> section : mSidebarService.getDefaultSections().entrySet()) {
            if (mData.isFilteredSection(section.getValue())) {
                titledSections.add(new int[] {section.getKey(), section.getValue()});
            }

            if (mHasPageSections && section.getValue() == MediaGroup.TYPE_SUBSCRIPTIONS) {
                titledSections.add(new int[] {R.string.subscription_groups, SectionFilterData.SECTION_CHANNEL_GROUPS});
            }
        }

        if (mHasPageSections) {
            for (int[] section : PAGE_SECTIONS) {
                if (mData.isFilteredSection(section[1])) {
                    titledSections.add(section);
                }
            }
        }

        List<OptionCategory> categories = new ArrayList<>();

        for (int[] section : titledSections) {
            int sectionId = section[1];
            List<OptionItem> options = new ArrayList<>();

            for (int[] pair : mModes) {
                if (pair[1] == SectionFilterData.MODE_HIDE && sectionId == MediaGroup.TYPE_HISTORY) {
                    continue;
                }

                OptionItem option = UiOptionItem.from(getContext().getString(pair[0]), getModeDescription(pair[1]),
                        optionItem -> {
                            mData.setMode(sectionId, pair[1]);

                            // A pick selects only the option picked: the others of the row are read later, when another row
                            // changes, to grey out the quick toggle and the label color (see their requirements)
                            for (OptionItem other : options) {
                                if (other != optionItem) {
                                    other.setSelected(false);
                                }
                            }
                        },
                        mData.getMode(sectionId) == pair[1]);
                options.add(option);
                addMode(option, pair[1], hideModes, markModes);
            }

            categories.add(OptionCategory.radioList(getContext().getString(section[0]), options));
        }

        return categories;
    }

    private String getModeDescription(int mode) {
        return mode == SectionFilterData.MODE_MARK ? getContext().getString(mMarkDescResId) : null;
    }

    private static void addMode(OptionItem option, int mode, List<OptionItem> hideModes, List<OptionItem> markModes) {
        if (mode == SectionFilterData.MODE_HIDE) {
            hideModes.add(option);
        } else if (mode == SectionFilterData.MODE_MARK) {
            markModes.add(option);
        }
    }

    /**
     * The button on the main screen that turns the hiding off and on, only for a filter that has one.
     * Greyed out while no section is set to Hide.
     */
    private void appendQuickToggleSwitch(SettingsRows presenter, List<OptionItem> hideModes) {
        if (!mHasQuickToggle) {
            return;
        }

        OptionItem quickToggle = UiOptionItem.from(getContext().getString(R.string.quick_toggle),
                option -> {
                    if (option.isSelected()) {
                        // Starts on: the videos are hidden as before
                        mData.setQuickToggleHiding(true);
                    }

                    mData.setQuickToggleEnabled(option.isSelected());
                },
                mData.isQuickToggleEnabled());
        quickToggle.setRequired(hideModes.toArray(new OptionItem[0]));
        presenter.appendSingleSwitch(quickToggle);
    }

    /**
     * The colors of the AiSList marker. Greyed out while no section is set to Mark.
     */
    private void appendMarkColorCategory(SettingsRows presenter, List<OptionItem> markModes) {
        OptionItem[] required = markModes.toArray(new OptionItem[0]);
        List<OptionItem> options = new ArrayList<>();

        for (int[] pair : AiSListSettingsPresenter.MARK_COLORS) {
            OptionItem option = UiOptionItem.from(getContext().getString(pair[0]),
                    optionItem -> mData.setMarkColor(pair[1]),
                    mData.getMarkColor() == pair[1]);
            option.setRequired(required);
            options.add(option);
        }

        presenter.appendRadioCategory(getContext().getString(R.string.aislist_mark_color), options);
    }

    /**
     * The channels excluded from the hiding in the video context menu (see FilterExclusionSettingsPresenter), only when there's one.
     * Unchecking includes a channel again. It stays in the list until the list is opened again, so it can be checked back.
     */
    private void appendExcludedChannelsCategory(SettingsRows presenter) {
        if (mExclusionFilter == 0) {
            return;
        }

        FilterExclusionData data = FilterExclusionData.instance(getContext());
        List<Pair<String, String>> channels = data.getChannels(mExclusionFilter);

        if (channels.isEmpty()) {
            return;
        }

        List<OptionItem> options = new ArrayList<>();

        for (Pair<String, String> channel : channels) {
            options.add(UiOptionItem.from(channel.second != null ? channel.second : channel.first,
                    option -> data.setExcluded(mExclusionFilter, channel.first, channel.second, option.isSelected()),
                    true));
        }

        presenter.appendCheckedCategory(getContext().getString(R.string.excluded_channels), options);
    }
}
