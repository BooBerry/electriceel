package com.liskovsoft.smartyoutubetv2.common.app.presenters.settings;

import android.app.Application;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsPanel;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.service.SidebarServiceTesting;
import com.liskovsoft.smartyoutubetv2.common.prefs.CategoryFilterData;
import com.liskovsoft.smartyoutubetv2.common.prefs.CollaborationsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.SectionFilterData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * A row per section, each with the mode picked for it (Show, Mark or Hide), and a single mode for a filter of one section
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SectionFilterSettingsPresenterTest {
    private Application mApp;
    private CollaborationsData mData;

    @Before
    public void setUp() {
        mApp = RuntimeEnvironment.getApplication();
        mData = CollaborationsData.instance(mApp);
        mData.setMode(SectionFilterData.MODE_MARK); // the default
    }

    /**
     * The panels made the sidebar: dropped, or it writes its sidebar into the profiles of the tests run after this one
     */
    @After
    public void tearDown() {
        mData.setMode(SectionFilterData.MODE_MARK);
        mData.setQuickToggleEnabled(false);

        for (CategoryFilterData category : CategoryFilterData.all(mApp)) {
            category.setMode(SectionFilterData.MODE_SHOW);
        }

        SidebarServiceTesting.reset();
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void eachSectionHasARowOfItsMode() {
        mData.setMode(MediaGroup.TYPE_HOME, SectionFilterData.MODE_HIDE);
        mData.setMode(MediaGroup.TYPE_SEARCH, SectionFilterData.MODE_SHOW);
        List<OptionCategory> rows = collaborationsRows();

        assertModes(find(rows, R.string.header_home), R.string.collaborations_hide);
        assertModes(find(rows, R.string.header_subscriptions), R.string.collaborations_mark);
        assertModes(find(rows, R.string.subscription_groups), R.string.collaborations_mark);
        assertModes(find(rows, R.string.title_search), R.string.collaborations_show);
        assertModes(find(rows, R.string.channel_pages), R.string.collaborations_mark);
        assertModes(find(rows, R.string.suggestions), R.string.collaborations_mark);
        // A filter of several sections has no mode of its own
        assertNull(find(rows, R.string.content_block_action_type));
    }

    /**
     * Nothing is hidden from History: its row has no Hide
     */
    @Test
    public void historyHasNoHide() {
        OptionCategory history = find(collaborationsRows(), R.string.header_history);

        assertNotNull(history);
        assertEquals(Arrays.asList(mApp.getString(R.string.collaborations_show), mApp.getString(R.string.collaborations_mark)),
                titles(history));
    }

    @Test
    public void pickedModeIsTheSectionsOnly() {
        OptionCategory home = find(collaborationsRows(), R.string.header_home);

        option(home, R.string.collaborations_hide).onSelect(true);

        assertEquals(SectionFilterData.MODE_HIDE, mData.getMode(MediaGroup.TYPE_HOME));
        assertEquals(SectionFilterData.MODE_MARK, mData.getMode(MediaGroup.TYPE_SUBSCRIPTIONS));

        option(find(collaborationsRows(), R.string.header_subscriptions), R.string.collaborations_show).onSelect(true);

        assertEquals(SectionFilterData.MODE_SHOW, mData.getMode(MediaGroup.TYPE_SUBSCRIPTIONS));
        assertEquals(SectionFilterData.MODE_HIDE, mData.getMode(MediaGroup.TYPE_HOME));
    }

    /**
     * The quick toggle needs a section set to Hide, any of them; the label color a section set to Mark
     */
    @Test
    public void quickToggleNeedsAHideAndColorAMark() {
        List<OptionCategory> rows = collaborationsRows();
        List<OptionItem> hides = new ArrayList<>();
        List<OptionItem> marks = new ArrayList<>();

        for (OptionCategory row : rows) {
            if (row.type == OptionCategory.TYPE_RADIO_LIST && option(row, R.string.collaborations_mark) != null) {
                marks.add(option(row, R.string.collaborations_mark));
                OptionItem hide = option(row, R.string.collaborations_hide);

                if (hide != null) {
                    hides.add(hide);
                }
            }
        }

        OptionItem quickToggle = null;

        for (OptionCategory row : rows) {
            if (row.type == OptionCategory.TYPE_SINGLE_SWITCH && mApp.getString(R.string.quick_toggle).equals(row.options.get(0).getTitle().toString())) {
                quickToggle = row.options.get(0);
            }
        }

        assertNotNull(quickToggle);
        assertTrue(hides.size() > 5);
        assertEquals(marks.size() - 1, hides.size()); // all but History's
        assertEquals(hides, Arrays.asList(quickToggle.getRequired()));

        OptionCategory colors = find(rows, R.string.aislist_mark_color);

        for (OptionItem color : colors.options) {
            assertEquals(marks, Arrays.asList(color.getRequired()));
        }
    }

    /**
     * A category of Home has a section of its own alone: a single mode, the filter's
     */
    @Test
    public void filterOfOneSectionHasOneMode() {
        CategoryFilterData music = CategoryFilterData.all(mApp)[0];
        List<OptionCategory> rows = SettingsPanel.collect(SectionFilterSettingsPresenter.category(mApp, music)::appendRows);
        OptionCategory mode = find(rows, R.string.content_block_action_type);

        assertNotNull(mode);
        assertNull(find(rows, R.string.header_home));

        option(mode, R.string.categories_mark).onSelect(true);

        assertEquals(SectionFilterData.MODE_MARK, music.getMode(MediaGroup.TYPE_HOME));
        assertEquals(SectionFilterData.MODE_MARK, music.getMode());
    }

    private List<OptionCategory> collaborationsRows() {
        return SettingsPanel.collect(SectionFilterSettingsPresenter.collaborations(mApp)::appendRows);
    }

    /**
     * The one option of the row checked: the mode picked for the section
     */
    private void assertModes(OptionCategory row, int checkedResId) {
        assertNotNull(row);
        assertEquals(OptionCategory.TYPE_RADIO_LIST, row.type);

        for (OptionItem option : row.options) {
            assertEquals(option.getTitle().toString(), mApp.getString(checkedResId).equals(option.getTitle().toString()), option.isSelected());
        }

        assertFalse(row.options.isEmpty());
    }

    private OptionCategory find(List<OptionCategory> rows, int titleResId) {
        for (OptionCategory row : rows) {
            if (row.title != null && mApp.getString(titleResId).equals(row.title.toString())) {
                return row;
            }
        }

        return null;
    }

    private OptionItem option(OptionCategory row, int titleResId) {
        for (OptionItem option : row.options) {
            if (mApp.getString(titleResId).equals(option.getTitle().toString())) {
                return option;
            }
        }

        return null;
    }

    private static List<String> titles(OptionCategory row) {
        List<String> titles = new ArrayList<>();

        for (OptionItem option : row.options) {
            titles.add(option.getTitle().toString());
        }

        return titles;
    }
}
