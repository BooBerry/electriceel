package com.liskovsoft.smartyoutubetv2.common.app.models.data;

import android.content.Context;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService.State;
import com.liskovsoft.smartyoutubetv2.common.prefs.HomeRowsData.Row;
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
import static org.junit.Assert.assertTrue;

/**
 * Hide watched from Home or Subscriptions (see MediaServiceData.CONTENT_WATCHED_*) also hides the videos watched in the app.
 * YouTube's progress is filtered in MediaServiceCore (see MediaGroupOptions), but YouTube may still have a video played to the
 * end in the app as barely watched. Hide watched from Shorts goes by the app alone: YouTube's tiles of shorts have no progress.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class VideoGroupHideWatchedTest {
    private static final BrowseSection HOME = new BrowseSection(MediaGroup.TYPE_HOME, "Home", BrowseSection.TYPE_ROW, 0);
    private static final BrowseSection SHORTS = new BrowseSection(MediaGroup.TYPE_SHORTS, "Shorts", BrowseSection.TYPE_SHORTS_GRID, 0);
    private static final long DURATION_MS = 600_000;
    private static final long SHORT_DURATION_MS = 30_000;
    private MediaServiceData mMediaServiceData;
    private VideoStateService mStateService;
    private final List<String> mPlayedIds = new ArrayList<>();
    private int mVideoCount;

    @Before
    public void setUp() {
        Context context = RuntimeEnvironment.getApplication();
        GlobalPreferences.instance(context);
        mMediaServiceData = MediaServiceData.instance();
        mStateService = VideoStateService.instance(context);
    }

    @After
    public void tearDown() {
        // As in the other tests: MediaServiceData doesn't read its saved values in them
        mMediaServiceData.setHiddenContentInSettings(0);
        mMediaServiceData.setWatchedQuickToggleEnabled(false);
        mMediaServiceData.setWatchedQuickToggleHiding(false);

        for (String videoId : mPlayedIds) {
            mStateService.removeByVideoId(videoId);
        }

        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void videoWatchedInTheAppIsShownByDefault() {
        assertEquals(1, createSection(MediaGroup.TYPE_HOME, createWatchedInApp()).getSize());
        assertEquals(1, createSection(MediaGroup.TYPE_SUBSCRIPTIONS, createWatchedInApp()).getSize());
    }

    /**
     * YouTube's card says barely watched, or nothing (e.g. incognito, or history paused): the app played it to the end
     */
    @Test
    public void videoWatchedInTheAppIsHiddenFromHome() {
        mMediaServiceData.setContentHidden(MediaServiceData.CONTENT_WATCHED_HOME, true);

        Video barelyOnCard = createWatchedInApp();
        barelyOnCard.percentWatched = 5;
        Video started = createVideo(-1);
        savePlayed(started, DURATION_MS / 2);

        VideoGroup home = createSection(MediaGroup.TYPE_HOME, barelyOnCard, createWatchedInApp(), started, createVideo(-1));

        assertEquals(2, home.getSize());
        assertEquals(started.videoId, home.get(0).videoId);
    }

    @Test
    public void eachSectionGoesByItsOwnOption() {
        mMediaServiceData.setContentHidden(MediaServiceData.CONTENT_WATCHED_HOME, true);

        assertEquals(0, createSection(MediaGroup.TYPE_HOME, createWatchedInApp()).getSize());
        assertEquals(1, createSection(MediaGroup.TYPE_SUBSCRIPTIONS, createWatchedInApp()).getSize());

        mMediaServiceData.setHiddenContentInSettings(0);
        mMediaServiceData.setContentHidden(MediaServiceData.CONTENT_WATCHED_SUBSCRIPTIONS, true);

        assertEquals(1, createSection(MediaGroup.TYPE_HOME, createWatchedInApp()).getSize());
        assertEquals(0, createSection(MediaGroup.TYPE_SUBSCRIPTIONS, createWatchedInApp()).getSize());
    }

    /**
     * As MediaServiceCore filters it: by the feed, Subscriptions
     */
    @Test
    public void subscriptionsRowOfHomeGoesBySubscriptions() {
        mMediaServiceData.setContentHidden(MediaServiceData.CONTENT_WATCHED_SUBSCRIPTIONS, true);

        VideoGroup subscriptionsRow = VideoGroup.from(new TestMediaGroup(MediaGroup.TYPE_SUBSCRIPTIONS, createWatchedInApp()), HOME, 0,
                null, Row.subscriptions());

        assertEquals(0, subscriptionsRow.getSize());
    }

    @Test
    public void otherSectionsAreLeftAlone() {
        mMediaServiceData.setContentHidden(MediaServiceData.CONTENT_WATCHED_HOME, true);
        mMediaServiceData.setContentHidden(MediaServiceData.CONTENT_WATCHED_SUBSCRIPTIONS, true);

        int[] sections = {MediaGroup.TYPE_HISTORY, MediaGroup.TYPE_WATCH_LATER, MediaGroup.TYPE_USER_PLAYLISTS, MediaGroup.TYPE_GAMING,
                MediaGroup.TYPE_CHANNEL, MediaGroup.TYPE_SEARCH, MediaGroup.TYPE_SUGGESTIONS, MediaGroup.TYPE_SHORTS};

        for (int sectionId : sections) {
            assertEquals("section " + sectionId, 1, createSection(sectionId, createWatchedInApp()).getSize());
        }
    }

    /**
     * Watched past 95% on YouTube's card, in the top row of Home or among the player's suggestions: shown while Hide watched videos
     * from Home is off
     */
    @Test
    public void watchedSuggestionIsShownByDefault() {
        assertEquals(1, createHomeRow(0, createVideo(100)).getSize());
        assertEquals(1, createSection(MediaGroup.TYPE_SUGGESTIONS, createVideo(100)).getSize());
    }

    @Test
    public void watchedSuggestionIsHiddenWithHideWatchedFromHome() {
        mMediaServiceData.setContentHidden(MediaServiceData.CONTENT_WATCHED_HOME, true);

        assertEquals(0, createHomeRow(0, createVideo(100)).getSize());
        assertEquals(0, createSection(MediaGroup.TYPE_SUGGESTIONS, createVideo(100)).getSize());
    }

    /**
     * Only the top row of Home, as before
     */
    @Test
    public void watchedSuggestionIsShownBelowTheTopRowOfHome() {
        mMediaServiceData.setContentHidden(MediaServiceData.CONTENT_WATCHED_HOME, true);

        assertEquals(1, createHomeRow(1, createVideo(100)).getSize());
    }

    /**
     * Hide watched videos from Subscriptions alone doesn't hide them
     */
    @Test
    public void watchedSuggestionGoesByHome() {
        mMediaServiceData.setContentHidden(MediaServiceData.CONTENT_WATCHED_SUBSCRIPTIONS, true);

        assertEquals(1, createHomeRow(0, createVideo(100)).getSize());
        assertEquals(1, createSection(MediaGroup.TYPE_SUGGESTIONS, createVideo(100)).getSize());
    }

    /**
     * Played to the end in the player and back on Home (see VideoStateController.savePosition, ShownVideoFilter): the card stays
     * while Hide watched videos from Home is off, and goes when it's on
     */
    @Test
    public void videoPlayedToTheEndStaysInTheTopRowOfHome() {
        VideoGroup home = createHomeRow(0, createVideo(-1));
        home.get(0).markFullyViewed();
        home.refilter(null);

        assertEquals(1, home.getSize());

        mMediaServiceData.setContentHidden(MediaServiceData.CONTENT_WATCHED_HOME, true);
        home.refilter(null);

        assertEquals(0, home.getSize());
    }

    /**
     * A live stream, a chapter, and a card without a video (e.g. a channel or a playlist) are left alone
     */
    @Test
    public void onlyVideosAreHidden() {
        mMediaServiceData.setContentHidden(MediaServiceData.CONTENT_WATCHED_HOME, true);

        Video live = createWatchedInApp();
        live.isLive = true;
        Video chapter = createWatchedInApp();
        chapter.isChapter = true;
        Video playlist = new Video();
        playlist.itemType = MediaItem.TYPE_PLAYLIST;
        playlist.playlistId = "PLclimbing";
        playlist.title = "Climbing";

        assertEquals(3, createSection(MediaGroup.TYPE_HOME, live, chapter, playlist).getSize());
    }

    /**
     * A row left with only cards without a video isn't shown (see BrowsePresenter)
     */
    @Test
    public void hiddenWatchedVideosAreCounted() {
        mMediaServiceData.setContentHidden(MediaServiceData.CONTENT_WATCHED_HOME, true);

        Video channel = new Video();
        channel.itemType = MediaItem.TYPE_CHANNEL;
        channel.channelId = "UCclimbing";
        channel.title = "Climbing";

        VideoGroup home = createSection(MediaGroup.TYPE_HOME, createWatchedInApp(), channel);

        assertEquals(1, home.getSize());
        assertTrue(home.hasOnlyHiddenVideos());
    }

    @Test
    public void shortPlayedInTheAppIsShownByDefault() {
        assertEquals(1, createShortsSection(createPlayedShort()).getSize());
    }

    /**
     * Played however little: skipped after a moment, or left anywhere in its loop (see VideoStateController.savePosition). One whose
     * position was reset (see VideoStateController.resetPosition) and one never played stay.
     */
    @Test
    public void shortPlayedInTheAppIsHiddenFromShorts() {
        mMediaServiceData.setContentHidden(MediaServiceData.CONTENT_WATCHED_SHORTS, true);

        Video skipped = createShort();
        savePlayed(skipped, 2_000, SHORT_DURATION_MS);
        Video ended = createShort();
        savePlayed(ended, SHORT_DURATION_MS, SHORT_DURATION_MS);
        Video reset = createShort();
        savePlayed(reset, 0, SHORT_DURATION_MS);
        Video notPlayed = createShort();

        VideoGroup shorts = createShortsSection(skipped, ended, reset, notPlayed);

        assertEquals(2, shorts.getSize());
        assertEquals(reset.videoId, shorts.get(0).videoId);
        assertEquals(notPlayed.videoId, shorts.get(1).videoId);
    }

    /**
     * The feed of the Shorts section goes by its type, as MediaServiceCore makes it (see BrowseService2.getShorts)
     */
    @Test
    public void shortsFeedGoesByItsType() {
        mMediaServiceData.setContentHidden(MediaServiceData.CONTENT_WATCHED_SHORTS, true);

        VideoGroup feed = VideoGroup.from(new TestMediaGroup(MediaGroup.TYPE_SHORTS, createPlayedShort(), createShort()), SHORTS, 0,
                null, null);

        assertEquals(1, feed.getSize());
    }

    /**
     * Only the Shorts section: a video watched in the app stays in Home and Subscriptions
     */
    @Test
    public void hideWatchedFromShortsLeavesTheOtherSectionsAlone() {
        mMediaServiceData.setContentHidden(MediaServiceData.CONTENT_WATCHED_SHORTS, true);

        assertEquals(1, createSection(MediaGroup.TYPE_HOME, createWatchedInApp()).getSize());
        assertEquals(1, createSection(MediaGroup.TYPE_SUBSCRIPTIONS, createWatchedInApp()).getSize());
    }

    /**
     * Played in the player and back on the Shorts section (see ShownVideoFilter): the card goes without a reload
     */
    @Test
    public void shortPlayedInThePlayerGoesFromTheShownCards() {
        mMediaServiceData.setContentHidden(MediaServiceData.CONTENT_WATCHED_SHORTS, true);
        Video shortVideo = createShort();
        VideoGroup shorts = createShortsSection(shortVideo);

        assertEquals(1, shorts.getSize());

        savePlayed(shortVideo, 2_000, SHORT_DURATION_MS);
        shorts.refilter(null);

        assertEquals(0, shorts.getSize());
    }

    /**
     * Off, the watched quick toggle shows them, as the other watched options (see MediaServiceData.CONTENT_WATCHED_ALL)
     */
    @Test
    public void watchedQuickToggleOffShowsThePlayedShorts() {
        mMediaServiceData.setContentHidden(MediaServiceData.CONTENT_WATCHED_SHORTS, true);
        mMediaServiceData.setWatchedQuickToggleEnabled(true);

        assertEquals(1, createShortsSection(createPlayedShort()).getSize());

        mMediaServiceData.setWatchedQuickToggleHiding(true);

        assertEquals(0, createShortsSection(createPlayedShort()).getSize());
    }

    private static VideoGroup createShortsSection(Video... videos) {
        VideoGroup group = VideoGroup.from(SHORTS);

        for (Video video : videos) {
            group.add(video);
        }

        return group;
    }

    /**
     * Skipped after 2 seconds in the app, nothing on YouTube's tile
     */
    private Video createPlayedShort() {
        Video video = createShort();
        savePlayed(video, 2_000, SHORT_DURATION_MS);
        return video;
    }

    private Video createShort() {
        Video video = createVideo(-1);
        video.isShorts = true;
        return video;
    }

    private static VideoGroup createSection(int sectionId, Video... videos) {
        VideoGroup group = VideoGroup.from(new BrowseSection(sectionId, "Section", BrowseSection.TYPE_GRID, 0));

        for (Video video : videos) {
            group.add(video);
        }

        return group;
    }

    /**
     * A row of YouTube's Home, at its place among the rows (0: the top one)
     */
    private static VideoGroup createHomeRow(int position, Video... videos) {
        return VideoGroup.from(new TestMediaGroup(MediaGroup.TYPE_HOME, videos), HOME, position, null, null);
    }

    /**
     * Played to 90% in the app, nothing on YouTube's card
     */
    private Video createWatchedInApp() {
        Video video = createVideo(-1);
        savePlayed(video, DURATION_MS * 9 / 10);
        return video;
    }

    private void savePlayed(Video video, long positionMs) {
        savePlayed(video, positionMs, DURATION_MS);
    }

    private void savePlayed(Video video, long positionMs, long durationMs) {
        mStateService.save(new State(video, positionMs, durationMs));
        mPlayedIds.add(video.videoId);
    }

    private Video createVideo(float percentWatched) {
        mVideoCount++;
        Video video = new Video();
        video.itemType = MediaItem.TYPE_VIDEO;
        video.videoId = "watchedVideo" + mVideoCount;
        video.title = "Video " + mVideoCount;
        video.percentWatched = percentWatched;
        return video;
    }

    private static final class TestMediaGroup implements MediaGroup {
        private final int mType;
        private final List<MediaItem> mItems = new ArrayList<>();

        TestMediaGroup(int type, Video... videos) {
            mType = type;

            for (Video video : videos) {
                mItems.add(SimpleMediaItem.from(video));
            }
        }

        @Override
        public int getType() {
            return mType;
        }

        @Override
        public List<MediaItem> getMediaItems() {
            return mItems;
        }

        @Override
        public String getTitle() {
            return null;
        }

        @Override
        public String getChannelId() {
            return null;
        }

        @Override
        public String getParams() {
            return null;
        }

        @Override
        public String getReloadPageKey() {
            return null;
        }

        @Override
        public String getNextPageKey() {
            return null;
        }

        @Override
        public String getChannelUrl() {
            return null;
        }

        @Override
        public boolean isEmpty() {
            return mItems.isEmpty();
        }

        @Override
        public int getTopic() {
            return MediaGroup.TOPIC_NONE;
        }

        @Override
        public boolean isChannelRow() {
            return false;
        }

        @Override
        public boolean isSearchTopicRow() {
            return false;
        }

        @Override
        public int getRowKind() {
            return ROW_KIND_NONE;
        }

        @Override
        public int getFilteredVideoCount() {
            return 0;
        }
    }
}
