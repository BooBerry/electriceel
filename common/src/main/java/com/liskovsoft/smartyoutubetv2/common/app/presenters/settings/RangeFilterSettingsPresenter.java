package com.liskovsoft.smartyoutubetv2.common.app.presenters.settings;

import android.content.Context;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsRows;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.base.BasePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.service.SidebarService;
import com.liskovsoft.smartyoutubetv2.common.misc.DurationFilter;
import com.liskovsoft.smartyoutubetv2.common.misc.ViewsFilter;
import com.liskovsoft.smartyoutubetv2.common.prefs.DurationData;
import com.liskovsoft.smartyoutubetv2.common.prefs.FilterExclusionData;
import com.liskovsoft.smartyoutubetv2.common.prefs.RangeFilterData;
import com.liskovsoft.smartyoutubetv2.common.prefs.SectionFilterData;
import com.liskovsoft.smartyoutubetv2.common.prefs.ViewsData;

import java.util.ArrayList;
import java.util.List;
import java.util.Map.Entry;
import java.util.function.IntFunction;
import java.util.function.IntPredicate;

/**
 * The Hide videos by duration and Hide videos by view count menus of the Hide content setting (see RangeFilterData)
 */
public class RangeFilterSettingsPresenter extends BasePresenter<Void> {
    private final SidebarService mSidebarService;
    private final RangeFilterData mData;
    private final int mTitleResId;
    private final IntFunction<String> mLowerTitle;
    private final IntFunction<String> mUpperTitle;
    private final IntPredicate mIsSupportedSection;
    private final int mExclusionFilter;
    private final int mNoteResId;

    /**
     * @param lowerTitle the row of a lower value, e.g. "Shorter than 4 minutes"
     * @param upperTitle the row of an upper value
     * @param isSupportedSection the section can be picked
     * @param exclusionFilter the filter channels are excluded from (FilterExclusionData.FILTER_*)
     */
    private RangeFilterSettingsPresenter(Context context, RangeFilterData data, int titleResId, IntFunction<String> lowerTitle,
                                         IntFunction<String> upperTitle, IntPredicate isSupportedSection, int exclusionFilter,
                                         int noteResId) {
        super(context);
        mSidebarService = SidebarService.instance(context);
        mData = data;
        mTitleResId = titleResId;
        mLowerTitle = lowerTitle;
        mUpperTitle = upperTitle;
        mIsSupportedSection = isSupportedSection;
        mExclusionFilter = exclusionFilter;
        mNoteResId = noteResId;
    }

    public static RangeFilterSettingsPresenter duration(Context context) {
        return new RangeFilterSettingsPresenter(context, DurationData.instance(context), R.string.hide_videos_by_duration,
                minutes -> context.getString(R.string.hide_videos_shorter_than, DurationFilter.getDurationTitle(context, minutes)),
                minutes -> context.getString(R.string.hide_videos_longer_than, DurationFilter.getDurationTitle(context, minutes)),
                DurationFilter::isSupportedSection, FilterExclusionData.FILTER_DURATION, R.string.hide_videos_by_duration_desc);
    }

    public static RangeFilterSettingsPresenter views(Context context) {
        return new RangeFilterSettingsPresenter(context, ViewsData.instance(context), R.string.hide_videos_by_views,
                count -> context.getString(R.string.hide_videos_fewer_views, ViewsFilter.getCountTitle(context, count)),
                count -> context.getString(R.string.hide_videos_more_views, ViewsFilter.getCountTitle(context, count)),
                ViewsFilter::isSupportedSection, FilterExclusionData.FILTER_VIEWS, R.string.hide_videos_by_views_desc);
    }

    /**
     * The values of each side are radio buttons. Pressing the checked one turns that side off.
     */
    public void show() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(mTitleResId), this::appendRows, null);
    }

    /**
     * The rows of the panel show shows (see SettingsPanel): the quick toggle, the sections, the values of each side, the note, then
     * the channels excluded from the hiding when there are some
     */
    public void appendRows(SettingsRows presenter) {
        List<OptionItem> options = new ArrayList<>();

        OptionItem quickToggle = UiOptionItem.from(getContext().getString(R.string.quick_toggle),
                option -> {
                    if (option.isSelected()) {
                        // Starts on: the values apply as before
                        mData.setQuickToggleHiding(true);
                    }

                    mData.setQuickToggleEnabled(option.isSelected());
                },
                mData.isQuickToggleEnabled());
        quickToggle.setToggle(true);
        options.add(quickToggle);

        OptionItem sections = UiOptionItem.from(getContext().getString(R.string.hide_old_videos_sections), option -> showSectionsMenu());
        sections.setMenu(true);
        options.add(sections);

        options.addAll(createSideItems(mData.getLowerChoices(), mLowerTitle, true));
        options.addAll(createSideItems(mData.getUpperChoices(), mUpperTitle, false));

        OptionItem note = UiOptionItem.from(getContext().getString(mNoteResId));
        note.setNote(true);
        options.add(note);

        // Last: the rows above stay where they are with it or without it
        if (!FilterExclusionData.instance(getContext()).getChannels(mExclusionFilter).isEmpty()) {
            OptionItem excluded = UiOptionItem.from(getContext().getString(R.string.excluded_channels), option -> showExcludedChannelsMenu());
            excluded.setMenu(true);
            options.add(excluded);
        }

        presenter.appendCheckedCategory(getContext().getString(mTitleResId), options);
    }

    /**
     * The values of a side, each a radio button of the others
     */
    private List<OptionItem> createSideItems(int[] choices, IntFunction<String> title, boolean isLower) {
        List<OptionItem> items = new ArrayList<>();

        for (int value : choices) {
            items.add(UiOptionItem.from(title.apply(value),
                    option -> {
                        if (option.isSelected()) {
                            setSide(isLower, value);
                        } else if (getSide(isLower) == value) {
                            // Unchecked, or another value is being checked (it sets that side again)
                            setSide(isLower, 0);
                        }
                    },
                    getSide(isLower) == value));
        }

        for (OptionItem item : items) {
            List<OptionItem> others = new ArrayList<>(items);
            others.remove(item);
            item.setRadio(others.toArray(new OptionItem[0]));
        }

        return items;
    }

    private int getSide(boolean isLower) {
        return isLower ? mData.getLower() : mData.getUpper();
    }

    private void setSide(boolean isLower, int value) {
        if (isLower) {
            mData.setLower(value);
        } else {
            mData.setUpper(value);
        }
    }

    /**
     * The sidebar sections the filter can apply to, with the subscription groups after Subscriptions: their sections and their rows
     * of Home as one (see SectionFilterData.SECTION_CHANNEL_GROUPS)
     */
    private void showSectionsMenu() {
        AppDialogPresenter presenter = AppDialogPresenter.instance(getContext());

        List<OptionItem> options = new ArrayList<>();

        for (Entry<Integer, Integer> section : mSidebarService.getDefaultSections().entrySet()) {
            int sectionId = section.getValue();

            if (mIsSupportedSection.test(sectionId)) {
                options.add(createSectionItem(section.getKey(), sectionId));
            }

            if (sectionId == MediaGroup.TYPE_SUBSCRIPTIONS) {
                options.add(createSectionItem(R.string.subscription_groups, SectionFilterData.SECTION_CHANNEL_GROUPS));
            }
        }

        String title = getContext().getString(R.string.hide_old_videos_sections);
        presenter.appendCheckedCategory(title, options);
        presenter.showDialog(title);
    }

    private OptionItem createSectionItem(int titleResId, int sectionId) {
        return UiOptionItem.from(getContext().getString(titleResId),
                option -> mData.setSectionEnabled(sectionId, option.isSelected()),
                mData.isSectionEnabled(sectionId));
    }

    /**
     * Unchecking a channel includes it again (see VideoMenuPresenter for excluding one)
     */
    private void showExcludedChannelsMenu() {
        AppDialogPresenter presenter = AppDialogPresenter.instance(getContext());
        String title = getContext().getString(R.string.excluded_channels);
        presenter.appendCheckedCategory(title, FilterExclusionSettingsPresenter.createExcludedChannelItems(getContext(), mExclusionFilter));
        presenter.showDialog(title);
    }
}
