package com.liskovsoft.smartyoutubetv2.common.app.models.data;

import android.content.Context;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService.State;
import com.liskovsoft.smartyoutubetv2.common.prefs.ChannelGroupFilterData;
import com.liskovsoft.smartyoutubetv2.common.prefs.OpenedVideosData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.service.internal.MediaServiceData;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;

/**
 * The watched quick toggle (see QuickTogglePresenter.TOGGLE_WATCHED): off, the watched options don't apply. Home, Subscriptions and
 * the player's suggestions go by MediaServiceData.isContentHidden, the subscription groups and the opened videos are the app's own.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class VideoGroupWatchedQuickToggleTest {
    private static final long DURATION_MS = 600_000;
    private MediaServiceData mMediaServiceData;
    private ChannelGroupFilterData mChannelGroupData;
    private OpenedVideosData mOpenedVideosData;
    private VideoStateService mStateService;
    private final List<String> mPlayedIds = new ArrayList<>();
    private int mVideoCount;

    @Before
    public void setUp() {
        Context context = RuntimeEnvironment.getApplication();
        GlobalPreferences.instance(context);
        mMediaServiceData = MediaServiceData.instance();
        mChannelGroupData = ChannelGroupFilterData.instance(context);
        mOpenedVideosData = OpenedVideosData.instance(context);
        mStateService = VideoStateService.instance(context);
    }

    @After
    public void tearDown() {
        // The defaults. As in the other tests: MediaServiceData doesn't read its saved values in them.
        mMediaServiceData.setHiddenContentInSettings(0);
        mMediaServiceData.setWatchedQuickToggleEnabled(false);
        mMediaServiceData.setWatchedQuickToggleHiding(false);
        mChannelGroupData.setWatchedHidden(false);
        mOpenedVideosData.setHidden(false);

        for (String videoId : mPlayedIds) {
            mStateService.removeByVideoId(videoId);
        }

        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    /**
     * The toggle not enabled: its state, off by default, changes nothing
     */
    @Test
    public void watchedOptionsApplyWithoutTheQuickToggle() {
        hideWatchedEverywhere();

        assertAllHidden();
    }

    @Test
    public void quickToggleOnHidesAsTheOptionsAreSet() {
        hideWatchedEverywhere();
        mMediaServiceData.setWatchedQuickToggleEnabled(true);
        mMediaServiceData.setWatchedQuickToggleHiding(true);

        assertAllHidden();
    }

    @Test
    public void quickToggleOffShowsTheWatchedVideos() {
        hideWatchedEverywhere();
        mMediaServiceData.setWatchedQuickToggleEnabled(true);
        mMediaServiceData.setWatchedQuickToggleHiding(false);

        assertEquals(1, createSection(MediaGroup.TYPE_HOME, createWatchedInApp()).getSize());
        assertEquals(1, createSection(MediaGroup.TYPE_SUBSCRIPTIONS, createWatchedInApp()).getSize());
        assertEquals(1, createGroupGrid("Climbing", createVideo(100)).getSize());
        assertEquals(1, createSection(MediaGroup.TYPE_NOTIFICATIONS, createVideo(50)).getSize());
        // Watched past 95% on YouTube's card (see VideoGroup.isWatchedSuggestion)
        assertEquals(1, createSection(MediaGroup.TYPE_HOME, createVideo(100)).getSize());
        assertEquals(1, createSection(MediaGroup.TYPE_SUGGESTIONS, createVideo(100)).getSize());
    }

    /**
     * Back on, the options apply again, as they're set
     */
    @Test
    public void quickToggleBackOnHidesAgain() {
        hideWatchedEverywhere();
        mMediaServiceData.setWatchedQuickToggleEnabled(true);
        mMediaServiceData.setWatchedQuickToggleHiding(false);
        mMediaServiceData.setWatchedQuickToggleHiding(true);

        assertAllHidden();
    }

    private void hideWatchedEverywhere() {
        mMediaServiceData.setContentHidden(MediaServiceData.CONTENT_WATCHED_ALL, true);
        mChannelGroupData.setWatchedHidden(true);
        mOpenedVideosData.setHidden(true);
    }

    private void assertAllHidden() {
        assertEquals(0, createSection(MediaGroup.TYPE_HOME, createWatchedInApp()).getSize());
        assertEquals(0, createSection(MediaGroup.TYPE_SUBSCRIPTIONS, createWatchedInApp()).getSize());
        assertEquals(0, createGroupGrid("Climbing", createVideo(100)).getSize());
        // Only the opened videos hide videos from Notifications in VideoGroup
        assertEquals(0, createSection(MediaGroup.TYPE_NOTIFICATIONS, createVideo(50)).getSize());
        // Watched past 95% on YouTube's card: only Hide watched videos from Home hides it among the suggestions
        // (see VideoGroup.isWatchedSuggestion)
        assertEquals(0, createSection(MediaGroup.TYPE_SUGGESTIONS, createVideo(100)).getSize());
    }

    private static VideoGroup createSection(int sectionId, Video... videos) {
        VideoGroup group = VideoGroup.from(new BrowseSection(sectionId, "Section", BrowseSection.TYPE_GRID, 0));

        for (Video video : videos) {
            group.add(video);
        }

        return group;
    }

    private static VideoGroup createGroupGrid(String title, Video... videos) {
        Video pinned = new Video();
        pinned.channelGroupId = title;
        VideoGroup group = VideoGroup.from(new BrowseSection(title.hashCode(), title, BrowseSection.TYPE_GRID, 0, false, pinned));

        for (Video video : videos) {
            group.add(video);
        }

        return group;
    }

    /**
     * Played to 90% in the app, nothing on YouTube's card
     */
    private Video createWatchedInApp() {
        Video video = createVideo(-1);
        mStateService.save(new State(video, DURATION_MS * 9 / 10, DURATION_MS));
        mPlayedIds.add(video.videoId);
        return video;
    }

    private Video createVideo(float percentWatched) {
        mVideoCount++;
        Video video = new Video();
        video.itemType = MediaItem.TYPE_VIDEO;
        video.videoId = "toggleVideo" + mVideoCount;
        video.title = "Video " + mVideoCount;
        video.percentWatched = percentWatched;
        return video;
    }
}
