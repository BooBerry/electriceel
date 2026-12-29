package com.liskovsoft.smartyoutubetv2.common.app.models.data;

import com.liskovsoft.mediaserviceinterfaces.data.DislikeData;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class VideoTest {
    /**
     * Loaded by the same API as Home, so their videos get the Home feedback ("Not interested", "Don't recommend channel")
     */
    @Test
    public void sectionsLoadedLikeHomeAreHomeLike() {
        int[] types = {MediaGroup.TYPE_HOME, MediaGroup.TYPE_GAMING, MediaGroup.TYPE_MUSIC, MediaGroup.TYPE_NEWS,
                MediaGroup.TYPE_SPORTS, MediaGroup.TYPE_LIVE, MediaGroup.TYPE_MOVIES};

        for (int type : types) {
            VideoGroup group = createGroup(type);
            assertTrue("type " + type, createVideo(group).belongsToHomeLikeSection());
        }
    }

    /**
     * Not loaded like Home. Their own feedback, if any, is another action (e.g. History: "Remove from watch history", Subscriptions: "Hide")
     */
    @Test
    public void otherSectionsAreNotHomeLike() {
        int[] types = {MediaGroup.TYPE_SHORTS, MediaGroup.TYPE_SUBSCRIPTIONS, MediaGroup.TYPE_HISTORY, MediaGroup.TYPE_SEARCH,
                MediaGroup.TYPE_SUGGESTIONS, MediaGroup.TYPE_KIDS_HOME, MediaGroup.TYPE_CHANNEL,
                MediaGroup.TYPE_CHANNEL_UPLOADS, MediaGroup.TYPE_USER_PLAYLISTS, MediaGroup.TYPE_NOTIFICATIONS, MediaGroup.TYPE_MY_VIDEOS};

        for (int type : types) {
            VideoGroup group = createGroup(type);
            assertFalse("type " + type, createVideo(group).belongsToHomeLikeSection());
        }
    }

    @Test
    public void videoWithoutGroupIsNotHomeLike() {
        assertFalse(new Video().belongsToHomeLikeSection());
    }

    @Test
    public void playlistIdFoundFromItsOwn() {
        Video video = new Video();
        video.videoId = "video";
        video.playlistId = "PLplaylist";
        video.channelId = "UCchannel";

        assertEquals("PLplaylist", video.findPlaylistId());
    }

    /**
     * A card of the Playlists section is the playlist opened as a channel
     */
    @Test
    public void playlistIdFoundFromPlaylistOpenedAsChannel() {
        Video video = new Video();
        video.channelId = "VLPLplaylist";

        assertEquals("PLplaylist", video.findPlaylistId());
    }

    @Test
    public void noPlaylistIdForChannel() {
        Video channel = new Video();
        channel.channelId = "UCchannel";
        Video prefixOnly = new Video();
        prefixOnly.channelId = "VL";

        assertNull(channel.findPlaylistId());
        assertNull(prefixOnly.findPlaylistId());
        assertNull(new Video().findPlaylistId());
    }

    /**
     * The playability reason is the title of an unplayable video: the metadata that comes after (see SuggestionsController) keeps it
     */
    @Test
    public void unplayableVideoKeepsItsReasonAsTitle() {
        Video video = createVideo(createGroup(MediaGroup.TYPE_HOME));
        video.title = "Video";

        video.sync(formatInfo(true, "Video unavailable"));
        video.sync(metadata("Title of the video"));

        assertEquals("Video unavailable", video.getTitleFull());
    }

    @Test
    public void playableVideoTakesTheTitleOfItsMetadata() {
        Video video = createVideo(createGroup(MediaGroup.TYPE_HOME));
        video.title = "Video";

        video.sync(formatInfo(false, null));
        video.sync(metadata("Title of the video"));

        assertEquals("Title of the video", video.getTitleFull());
    }

    /**
     * A video that plays with a reason anyway (SmartTube #6675): the reason isn't its title, before its metadata comes either (the
     * media session's title is taken then)
     */
    @Test
    public void playableVideoWithReasonDoesNotTakeItAsTitle() {
        Video video = createVideo(createGroup(MediaGroup.TYPE_HOME));
        video.title = "Video";

        video.sync(playableFormatInfo("OK"));

        assertEquals("Video", video.getTitleFull());

        video.sync(metadata("Title of the video"));

        assertEquals("Title of the video", video.getTitleFull());
    }

    /**
     * Unplayable without a reason: nothing to keep
     */
    @Test
    public void unplayableVideoWithoutReasonTakesTheTitleOfItsMetadata() {
        Video video = createVideo(createGroup(MediaGroup.TYPE_HOME));
        video.title = "Video";

        video.sync(formatInfo(true, null));
        video.sync(metadata("Title of the video"));

        assertEquals("Title of the video", video.getTitleFull());
    }

    /**
     * Unlocalized titles (see UnlocalizedTitleManager): the title as its channel wrote it, also in the player over the translated one
     * of the metadata
     */
    @Test
    public void unlocalizedTitleGoesBeforeTheTranslatedOne() {
        Video video = createVideo(createGroup(MediaGroup.TYPE_HOME));
        video.title = "Titre traduit";
        video.unlocalizedTitle = "Original title";

        video.sync(formatInfo(false, null));
        video.sync(metadata("Titre traduit du lecteur"));

        assertEquals("Original title", video.getTitle());
        assertEquals("Original title", video.getTitleFull());
    }

    /**
     * Why it doesn't play is what the player says, not a title it can't show the video of
     */
    @Test
    public void theReasonOfAnUnplayableVideoGoesBeforeItsOriginalTitle() {
        Video video = createVideo(createGroup(MediaGroup.TYPE_HOME));
        video.title = "Titre traduit";
        video.unlocalizedTitle = "Original title";

        video.sync(formatInfo(true, "Video unavailable"));
        video.sync(metadata("Titre traduit du lecteur"));

        assertEquals("Video unavailable", video.getTitleFull());
        assertEquals("Original title", video.getTitle());

        // It plays after all, e.g. with another client
        video.sync(formatInfo(false, null));

        assertEquals("Original title", video.getTitleFull());
    }

    /**
     * The copy the player goes on with (e.g. in the background) shows the same titles (#270)
     */
    @Test
    public void aCopyKeepsTheOriginalTitle() {
        Video video = createVideo(createGroup(MediaGroup.TYPE_HOME));
        video.title = "Titre traduit";
        video.unlocalizedTitle = "Original title";
        video.sync(metadata("Titre traduit du lecteur"));

        assertEquals("Original title", video.copy().getTitle());
        assertEquals("Original title", video.copy().getTitleFull());

        video.syncUnplayable("Video unavailable");

        assertEquals("Video unavailable", video.copy().getTitleFull());
    }

    /**
     * Both on: DeArrow's title, its replacement of a clickbait title, goes first. Without one the original title is kept.
     */
    @Test
    public void deArrowTitleGoesBeforeTheUnlocalizedOne() {
        Video video = createVideo(createGroup(MediaGroup.TYPE_HOME));
        video.title = "Titre traduit";
        video.unlocalizedTitle = "Original title";

        assertEquals("Original title", video.getTitle());

        video.deArrowTitle = "Community title";

        assertEquals("Community title", video.getTitle());
        assertEquals("Community title", video.getTitleFull());
    }

    /**
     * Opened by its id alone (e.g. a link), it has no card: it takes the title of its metadata, and is kept in the history played
     * here with it (see VideoStateService)
     */
    @Test
    public void videoOpenedByIdTakesTheTitlesOfItsMetadata() {
        Video video = Video.from("video");

        video.sync(metadata("Title of the video", "Channel · 1K views"));
        Video kept = Video.fromString(video.toString());

        assertEquals("Title of the video", video.getTitle());
        assertEquals("Channel · 1K views", video.getSecondTitle().toString());
        assertEquals("Title of the video", kept.getTitle());
        assertEquals("Channel · 1K views", kept.getSecondTitle().toString());
    }

    /**
     * The card's own titles stay on the card: the metadata's are the player's (see getTitleFull)
     */
    @Test
    public void cardKeepsItsTitlesOverTheMetadatas() {
        Video video = createVideo(createGroup(MediaGroup.TYPE_HOME));
        video.title = "Video";
        video.secondTitle = "Channel";

        video.sync(metadata("Title of the video", "Channel · 1K views"));

        assertEquals("Video", video.getTitle());
        assertEquals("Channel", video.getSecondTitle().toString());
        assertEquals("Title of the video", video.getTitleFull());
    }

    /**
     * Return YouTube Dislike gave nothing (its request failed, or it has none for the video): the likes alone are shown, no dislike
     * count is made up of them
     */
    @Test
    public void noDislikeCountWithoutReturnYouTubeDislike() {
        Video video = Video.from("video");

        video.sync(metadataWithLikes("167.6K"));

        assertEquals("167.6K", video.likeCount);
        assertNull(video.dislikeCount);

        video.sync(dislikeData(null, null));

        assertEquals("167.6K", video.likeCount);
        assertNull(video.dislikeCount);
    }

    /**
     * The metadata of the video playing is loaded again (e.g. a live video's description): the count Return YouTube Dislike gave stays,
     * also when it doesn't answer this time
     */
    @Test
    public void laterMetadataKeepsTheDislikeCount() {
        Video video = Video.from("video");

        video.sync(metadataWithLikes("167.6K"));
        video.sync(dislikeData("168K", "2.1K"));

        assertEquals("168K", video.likeCount);
        assertEquals("2.1K", video.dislikeCount);

        video.sync(metadataWithLikes("167.7K"));

        assertEquals("167.7K", video.likeCount);
        assertEquals("2.1K", video.dislikeCount);
    }

    /**
     * The count is of the video it was asked for: neither what plays next nor a copy takes it
     */
    @Test
    public void dislikeCountIsNotCarriedOver() {
        Video video = Video.from("video");
        video.sync(dislikeData("168K", "2.1K"));
        Video next = Video.from("next");

        next.sync(video);
        next.sync(metadataWithLikes("5K"));

        assertNull(next.dislikeCount);
        assertNull(Video.from(video).dislikeCount);
        assertNull(video.copy().dislikeCount);
    }

    private static MediaItemMetadata metadataWithLikes(String likeCount) {
        Map<String, Object> values = new HashMap<>();
        values.put("getLikeCount", likeCount);

        return stub(MediaItemMetadata.class, values);
    }

    private static DislikeData dislikeData(String likeCount, String dislikeCount) {
        Map<String, Object> values = new HashMap<>();
        values.put("getLikeCount", likeCount);
        values.put("getDislikeCount", dislikeCount);

        return stub(DislikeData.class, values);
    }

    private static MediaItemFormatInfo formatInfo(boolean isUnplayable, String reason) {
        Map<String, Object> values = new HashMap<>();
        values.put("isUnplayable", isUnplayable);
        values.put("getPlayabilityReason", reason);

        return stub(MediaItemFormatInfo.class, values);
    }

    private static MediaItemFormatInfo playableFormatInfo(String reason) {
        Map<String, Object> values = new HashMap<>();
        values.put("containsMedia", true);
        values.put("getPlayabilityReason", reason);

        return stub(MediaItemFormatInfo.class, values);
    }

    private static MediaItemMetadata metadata(String title) {
        return metadata(title, null);
    }

    private static MediaItemMetadata metadata(String title, CharSequence secondTitle) {
        Map<String, Object> values = new HashMap<>();
        values.put("getTitle", title);
        values.put("getSecondTitle", secondTitle);

        return stub(MediaItemMetadata.class, values);
    }

    /**
     * By method name; the defaults (false, 0, null) for the others
     */
    private static <T> T stub(Class<T> type, Map<String, Object> values) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
            if (values.containsKey(method.getName())) {
                return values.get(method.getName());
            }

            Class<?> returned = method.getReturnType();

            if (returned == boolean.class) {
                return false;
            } else if (returned == int.class) {
                return 0;
            } else if (returned == long.class) {
                return 0L;
            } else if (returned == float.class) {
                return 0f;
            }

            return null;
        }));
    }

    private static VideoGroup createGroup(int type) {
        VideoGroup group = VideoGroup.from(new ArrayList<>());
        group.setType(type);
        return group;
    }

    private static Video createVideo(VideoGroup group) {
        Video video = new Video();
        video.videoId = "video";
        video.setGroup(group);
        return video;
    }
}
