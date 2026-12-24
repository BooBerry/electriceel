package com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs;

import android.content.Context;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection;
import com.liskovsoft.smartyoutubetv2.common.prefs.AiSListFilterData;
import com.liskovsoft.smartyoutubetv2.common.prefs.ChannelGroupFilterData;
import com.liskovsoft.smartyoutubetv2.common.prefs.CollaborationsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.smartyoutubetv2.common.prefs.HideContentData;
import com.liskovsoft.smartyoutubetv2.common.prefs.HomeRowsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.OldVideosData;
import com.liskovsoft.smartyoutubetv2.common.prefs.OpenedVideosData;
import com.liskovsoft.smartyoutubetv2.common.prefs.SectionFilterData;
import com.liskovsoft.smartyoutubetv2.common.prefs.StreamedData;
import com.liskovsoft.smartyoutubetv2.common.prefs.WatchLaterData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.service.internal.MediaServiceData;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Which quick toggles the button has: it's shown with one, toggles it alone, opens the panel with more
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class QuickTogglePresenterTest {
    @Before
    public void setUp() {
        disableAll();
    }

    @After
    public void tearDown() {
        disableAll();
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void noButtonWithoutQuickToggles() {
        QuickTogglePresenter presenter = getPresenter();

        assertFalse(presenter.isEnabled());
        assertEquals(-1, presenter.getSingleToggle());
    }

    /**
     * Marked or shown, the videos of a filter of Hide or mark content wouldn't change: its quick toggle waits for Hide
     */
    @Test
    public void filterOfHideOrMarkContentNeedsHide() {
        WatchLaterData data = WatchLaterData.instance(getContext());
        data.setQuickToggleEnabled(true);

        assertFalse(getPresenter().isToggleEnabled(QuickTogglePresenter.TOGGLE_WATCH_LATER));
        assertFalse(getPresenter().isEnabled());

        data.setMode(SectionFilterData.MODE_HIDE);

        assertTrue(getPresenter().isToggleEnabled(QuickTogglePresenter.TOGGLE_WATCH_LATER));
        assertEquals(QuickTogglePresenter.TOGGLE_WATCH_LATER, getPresenter().getSingleToggle());

        data.setMode(SectionFilterData.MODE_SHOW);

        assertFalse(getPresenter().isEnabled());
    }

    @Test
    public void aiNeedsAListSetToHide() {
        AiSListFilterData data = AiSListFilterData.instance(getContext());
        data.setQuickToggleEnabled(true);

        assertFalse(getPresenter().isToggleEnabled(QuickTogglePresenter.TOGGLE_AI));

        data.setHideEnabled(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.SECTION_HOME, true);

        assertTrue(getPresenter().isToggleEnabled(QuickTogglePresenter.TOGGLE_AI));
        assertEquals(QuickTogglePresenter.TOGGLE_AI, getPresenter().getSingleToggle());
    }

    /**
     * The one toggle is for AiSList's lists and YouTube's AI label together: the label alone shows it, where the label hides
     */
    @Test
    public void aiToggleCountsYouTubeLabel() {
        AiSListFilterData data = AiSListFilterData.instance(getContext());
        data.setQuickToggleEnabled(true);
        BrowseSection home = new BrowseSection(MediaGroup.TYPE_HOME, "Home", BrowseSection.TYPE_ROW, 0);
        BrowseSection history = new BrowseSection(MediaGroup.TYPE_HISTORY, "History", BrowseSection.TYPE_GRID, 0);

        data.setHideEnabled(AiSListFilterData.LIST_YOUTUBE_LABEL, AiSListFilterData.SECTION_HOME, true);
        data.setHideEnabled(AiSListFilterData.LIST_YOUTUBE_LABEL, AiSListFilterData.SECTION_HISTORY, true);

        assertTrue(getPresenter().isToggleEnabled(QuickTogglePresenter.TOGGLE_AI));
        assertEquals(QuickTogglePresenter.TOGGLE_AI, getPresenter().getSingleToggle());
        assertTrue(getPresenter().appliesTo(QuickTogglePresenter.TOGGLE_AI, home));
        // Only marked there
        assertFalse(getPresenter().appliesTo(QuickTogglePresenter.TOGGLE_AI, history));

        // Marked everywhere: the toggle would change nothing
        data.setMarkMode(AiSListFilterData.LIST_YOUTUBE_LABEL, AiSListFilterData.MARK_MODE_ALL);

        assertFalse(getPresenter().isToggleEnabled(QuickTogglePresenter.TOGGLE_AI));
    }

    /**
     * Without a watched option on, the toggle would change nothing
     */
    @Test
    public void watchedNeedsAWatchedOption() {
        MediaServiceData.instance().setWatchedQuickToggleEnabled(true);

        assertFalse(getPresenter().isToggleEnabled(QuickTogglePresenter.TOGGLE_WATCHED));
        assertFalse(getPresenter().isEnabled());

        MediaServiceData.instance().setContentHidden(MediaServiceData.CONTENT_WATCHED_SUBSCRIPTIONS, true);

        assertTrue(getPresenter().isToggleEnabled(QuickTogglePresenter.TOGGLE_WATCHED));
        assertEquals(QuickTogglePresenter.TOGGLE_WATCHED, getPresenter().getSingleToggle());
    }

    /**
     * Each watched option the toggle turns off and on is enough
     */
    @Test
    public void eachWatchedOptionEnablesTheToggle() {
        MediaServiceData.instance().setWatchedQuickToggleEnabled(true);
        Runnable[] options = {
                () -> MediaServiceData.instance().setContentHidden(MediaServiceData.CONTENT_WATCHED_HOME, true),
                () -> MediaServiceData.instance().setContentHidden(MediaServiceData.CONTENT_WATCHED_SHORTS, true),
                () -> MediaServiceData.instance().setContentHidden(MediaServiceData.CONTENT_WATCHED_SUBSCRIPTIONS, true),
                () -> ChannelGroupFilterData.instance(getContext()).setWatchedHidden(true),
                () -> OpenedVideosData.instance(getContext()).setHidden(true)
        };

        for (int i = 0; i < options.length; i++) {
            disableWatchedOptions();
            options[i].run();

            assertTrue("option " + i, getPresenter().isToggleEnabled(QuickTogglePresenter.TOGGLE_WATCHED));
        }
    }

    /**
     * Hide watched videos from Shorts filters the Shorts section: the watched toggle is there to show them again
     */
    @Test
    public void watchedToggleAppliesToTheShortsSection() {
        MediaServiceData.instance().setWatchedQuickToggleEnabled(true);
        MediaServiceData.instance().setContentHidden(MediaServiceData.CONTENT_WATCHED_SHORTS, true);
        BrowseSection shorts = new BrowseSection(MediaGroup.TYPE_SHORTS, "Shorts", BrowseSection.TYPE_SHORTS_GRID, 0);

        assertTrue(getPresenter().isToggleEnabled(QuickTogglePresenter.TOGGLE_WATCHED));
        assertTrue(getPresenter().appliesTo(QuickTogglePresenter.TOGGLE_WATCHED, shorts));
    }

    /**
     * Notifications removes the notifications on YouTube: the toggle couldn't bring them back, it's left out
     */
    @Test
    public void notificationsAloneDontEnableTheWatchedToggle() {
        MediaServiceData.instance().setWatchedQuickToggleEnabled(true);
        GeneralData.instance(getContext()).setHideWatchedFromNotificationsEnabled(true);

        assertFalse(getPresenter().isToggleEnabled(QuickTogglePresenter.TOGGLE_WATCHED));
    }

    @Test
    public void watchedStateFollowsItsQuickToggle() {
        HideContentData data = HideContentData.instance(getContext());
        data.setContentHidden(MediaServiceData.CONTENT_WATCHED_HOME, true);
        data.setWatchedQuickToggleEnabled(true);
        data.setWatchedQuickToggleHiding(true);

        QuickTogglePresenter presenter = getPresenter();

        assertTrue(presenter.isHiding(QuickTogglePresenter.TOGGLE_WATCHED));
        assertEquals("Hiding watched videos", presenter.getState(QuickTogglePresenter.TOGGLE_WATCHED));

        data.setWatchedQuickToggleHiding(false);

        assertFalse(presenter.isHiding(QuickTogglePresenter.TOGGLE_WATCHED));
        assertTrue(MediaServiceData.instance().isWatchedQuickToggleShowing());
        assertFalse(MediaServiceData.instance().isContentHidden(MediaServiceData.CONTENT_WATCHED_HOME));
        // The option stays as it's set
        assertTrue(MediaServiceData.instance().isContentHiddenInSettings(MediaServiceData.CONTENT_WATCHED_HOME));
        assertEquals("Showing watched videos", presenter.getState(QuickTogglePresenter.TOGGLE_WATCHED));
    }

    @Test
    public void severalQuickTogglesOpenThePanel() {
        enableHiding(StreamedData.instance(getContext()));
        enableHiding(CollaborationsData.instance(getContext()));
        OldVideosData.instance(getContext()).setQuickToggleEnabled(true);

        QuickTogglePresenter presenter = getPresenter();

        assertTrue(presenter.isEnabled());
        assertEquals(-1, presenter.getSingleToggle());
        assertTrue(presenter.isToggleEnabled(QuickTogglePresenter.TOGGLE_OLD_VIDEOS));
        assertTrue(presenter.isToggleEnabled(QuickTogglePresenter.TOGGLE_STREAMED));
        assertTrue(presenter.isToggleEnabled(QuickTogglePresenter.TOGGLE_COLLABORATIONS));
        assertFalse(presenter.isToggleEnabled(QuickTogglePresenter.TOGGLE_SHORTS));
    }

    /**
     * The state of the button (its icon and tooltip) follows the filter's quick toggle
     */
    @Test
    public void stateFollowsTheFilter() {
        CollaborationsData data = CollaborationsData.instance(getContext());
        enableHiding(data);

        QuickTogglePresenter presenter = getPresenter();

        assertTrue(presenter.isHiding(QuickTogglePresenter.TOGGLE_COLLABORATIONS));
        assertEquals("Hiding collaborations", presenter.getState(QuickTogglePresenter.TOGGLE_COLLABORATIONS));

        data.setQuickToggleHiding(false);

        assertFalse(presenter.isHiding(QuickTogglePresenter.TOGGLE_COLLABORATIONS));
        assertEquals("Marking collaborations", presenter.getState(QuickTogglePresenter.TOGGLE_COLLABORATIONS));
        // Still the button's toggle: the filter is set to hide
        assertEquals(QuickTogglePresenter.TOGGLE_COLLABORATIONS, presenter.getSingleToggle());
    }

    /**
     * Home is reloaded for a filter that changes one of its rows that goes by another section: the Subscriptions row, the rows of
     * the subscription groups (see VideoGroup.getFilterSectionId)
     */
    @Test
    public void homeFollowsTheSectionsOfItsRows() {
        CollaborationsData data = CollaborationsData.instance(getContext());
        HomeRowsData homeRows = HomeRowsData.instance(getContext());
        BrowseSection home = new BrowseSection(MediaGroup.TYPE_HOME, "Home", BrowseSection.TYPE_ROW, 0);
        BrowseSection subscriptions = new BrowseSection(MediaGroup.TYPE_SUBSCRIPTIONS, "Subscriptions", BrowseSection.TYPE_GRID, 0);
        data.setMode(SectionFilterData.MODE_SHOW);
        data.setMode(MediaGroup.TYPE_SUBSCRIPTIONS, SectionFilterData.MODE_HIDE);

        try {
            assertTrue(getPresenter().appliesTo(QuickTogglePresenter.TOGGLE_COLLABORATIONS, subscriptions));
            assertFalse(getPresenter().appliesTo(QuickTogglePresenter.TOGGLE_COLLABORATIONS, home));

            homeRows.setSubscriptionsAdded(true);

            assertTrue(getPresenter().appliesTo(QuickTogglePresenter.TOGGLE_COLLABORATIONS, home));

            homeRows.setSubscriptionsAdded(false);
            homeRows.addChannelGroup("group", "Climbing");

            assertFalse(getPresenter().appliesTo(QuickTogglePresenter.TOGGLE_COLLABORATIONS, home));

            data.setMode(SectionFilterData.SECTION_CHANNEL_GROUPS, SectionFilterData.MODE_HIDE);

            assertTrue(getPresenter().appliesTo(QuickTogglePresenter.TOGGLE_COLLABORATIONS, home));
        } finally {
            homeRows.setSubscriptionsAdded(false);
            homeRows.removeChannelGroup("group");
        }
    }

    private static void enableHiding(SectionFilterData data) {
        data.setMode(SectionFilterData.MODE_HIDE);
        data.setQuickToggleEnabled(true);
    }

    private static void disableAll() {
        Context context = getContext();

        for (SectionFilterData data : new SectionFilterData[] {WatchLaterData.instance(context), StreamedData.instance(context),
                CollaborationsData.instance(context)}) {
            data.setMode(SectionFilterData.MODE_MARK);
            data.setQuickToggleEnabled(false);
            data.setQuickToggleHiding(true);
        }

        AiSListFilterData aiData = AiSListFilterData.instance(context);
        aiData.setQuickToggleEnabled(false);
        aiData.setQuickToggleHiding(true);
        for (int list = 0; list < AiSListFilterData.LIST_COUNT; list++) {
            aiData.setMarkMode(list, AiSListFilterData.MARK_MODE_OFF);
            aiData.setEverythingEnabled(list, false);
            for (int section = 0; section < AiSListFilterData.SECTION_COUNT; section++) {
                aiData.setHideEnabled(list, section, false);
            }
        }

        OldVideosData.instance(context).setQuickToggleEnabled(false);
        MediaServiceData.instance().setShortsQuickToggleEnabled(false);
        // The account's copy too (see HideContentData)
        HideContentData hideContentData = HideContentData.instance(context);
        hideContentData.setWatchedQuickToggleEnabled(false);
        hideContentData.setWatchedQuickToggleHiding(false);
        disableWatchedOptions();
        GeneralData.instance(context).setHideWatchedFromNotificationsEnabled(false);
    }

    private static void disableWatchedOptions() {
        Context context = getContext();

        HideContentData.instance(context).setContentHidden(MediaServiceData.CONTENT_WATCHED_ALL, false);
        ChannelGroupFilterData.instance(context).setWatchedHidden(false);
        OpenedVideosData.instance(context).setHidden(false);
    }

    private static QuickTogglePresenter getPresenter() {
        return QuickTogglePresenter.instance(getContext());
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }
}
