package com.liskovsoft.smartyoutubetv2.common.misc;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SimpleMediaItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.youtubeapi.service.data.YouTubeMediaGroup;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

/**
 * Search inside a playlist (#156): YouTube has none, the playlist is read whole and its videos are matched by their title and
 * their channel's name
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PlaylistSearchTest {
    private static final String PLAYLIST_ID = "PLtest";

    @Before
    public void setUp() {
        GlobalPreferences.instance(RuntimeEnvironment.getApplication());
    }

    @Test
    public void findsEachWordAnywhereInTheTitleOrTheChannel() {
        PlaylistSearch.Videos playlist = playlist(
                item("v1", "Minecraft survival", "Builder"),
                item("v2", "Cooking pasta", "Chef Anna"),
                item("v3", "Minecraft cooking", "Chef Anna"));

        assertEquals(Arrays.asList("v1", "v3"), find(playlist, "craft"));
        assertEquals(Collections.singletonList("v3"), find(playlist, "minecraft anna"));
        assertEquals(Arrays.asList("v2", "v3"), find(playlist, "ANNA"));
        assertEquals(Collections.emptyList(), find(playlist, "craft pasta"));
    }

    @Test
    public void withoutCaseOrAccents() {
        PlaylistSearch.Videos playlist = playlist(
                item("v1", "Café de Paris", "Baker"),
                item("v2", "Street food", "İstanbul Lezzetleri"));

        assertEquals(Collections.singletonList("v1"), find(playlist, "cafe"));
        assertEquals(Collections.singletonList("v1"), find(playlist, "CAFÉ"));
        assertEquals(Collections.singletonList("v2"), find(playlist, "istanbul"));
    }

    /**
     * A word of the query is inside one word, never across two
     */
    @Test
    public void neverAcrossTwoWords() {
        PlaylistSearch.Videos playlist = playlist(item("v1", "Mine craft", "Builder"));

        assertEquals(Collections.emptyList(), find(playlist, "minecraft"));
        assertEquals(Collections.singletonList("v1"), find(playlist, "mine craft"));
    }

    @Test
    public void aQueryWithoutWordsFindsNothing() {
        PlaylistSearch.Videos playlist = playlist(item("v1", "Minecraft", "Builder"));

        assertEquals(Collections.emptyList(), PlaylistSearch.getQueryWords(" !? - "));
        assertEquals(Collections.emptyList(), PlaylistSearch.getQueryWords(null));
        assertEquals(Collections.emptyList(), find(playlist, " !? - "));
        assertFalse(PlaylistSearch.matches("minecraft", Collections.emptyList()));
    }

    /**
     * The channel of the card, as the app reads it (see Video#getAuthor): not the handle that follows it on a TV card, and not
     * the view count or the age of its second line, which every card has
     */
    @Test
    public void theChannelIsTheCardsChannelOnly() {
        MediaItem tvCard = item("v1", "Race highlights", "FORMULA 1 • @Formula1");
        Video deviceVideo = new Video();
        deviceVideo.videoId = "v2";
        deviceVideo.playlistId = PLAYLIST_ID;
        deviceVideo.title = "Pasta";
        // A video of a playlist kept on this device, saved before its channel was kept: the text it was saved with
        deviceVideo.secondTitle = "Chef • 260 views • 2 minutes ago";
        PlaylistSearch.Videos playlist = playlist(tvCard, SimpleMediaItem.from(deviceVideo));

        assertEquals(Collections.singletonList("v1"), find(playlist, "formula"));
        assertEquals(Collections.emptyList(), find(playlist, "formula1"));
        assertEquals(Collections.singletonList("v2"), find(playlist, "chef"));
        assertEquals(Collections.emptyList(), find(playlist, "views"));
    }

    @Test
    public void mixesAndLikedMusicArentSearched() {
        assertNull(PlaylistSearch.getSearchablePlaylistId(withPlaylist("RDMM")));
        assertNull(PlaylistSearch.getSearchablePlaylistId(withPlaylist("RDdQw4w9WgXcQ")));
        assertNull(PlaylistSearch.getSearchablePlaylistId(withPlaylist(Video.PLAYLIST_LIKED_MUSIC)));
        assertNull(PlaylistSearch.getSearchablePlaylistId(withPlaylist(null)));
        assertNull(PlaylistSearch.getSearchablePlaylistId(null));

        assertEquals("PLabc", PlaylistSearch.getSearchablePlaylistId(withPlaylist("PLabc")));
        assertEquals("WL", PlaylistSearch.getSearchablePlaylistId(withPlaylist("WL")));

        // A card of the Playlists section: the playlist opened as a channel
        Video card = new Video();
        card.channelId = "VLPLabc";
        assertEquals("PLabc", PlaylistSearch.getSearchablePlaylistId(card));
    }

    /**
     * The results are in the group of the whole playlist: the next video is the playlist's (see SuggestionsController), not the
     * next result
     */
    @Test
    public void theResultsAreInTheWholePlaylist() {
        PlaylistSearch.Videos playlist = playlist(
                item("v1", "Minecraft survival", "Builder"),
                item("v2", "Cooking pasta", "Chef"),
                item("v3", "Minecraft cooking", "Chef"));

        List<Video> found = playlist.find(PlaylistSearch.getQueryWords("minecraft"));

        assertEquals(Arrays.asList("v1", "v2", "v3"), ids(playlist.getGroup().getVideos()));
        assertSame(playlist.getGroup(), found.get(0).getGroup());
        assertSame(playlist.getGroup(), found.get(1).getGroup());
        assertEquals(MediaGroup.TYPE_CHANNEL_UPLOADS, playlist.getGroup().getType());
    }

    @Test
    public void aRemovedVideoIsFoundNoMoreAndDoesntPlayNext() {
        PlaylistSearch.Videos playlist = playlist(
                item("v1", "Minecraft survival", "Builder"),
                item("v2", "Cooking pasta", "Chef"),
                item("v3", "Minecraft cooking", "Chef"));

        playlist.remove("v1");

        assertEquals(Collections.singletonList("v3"), find(playlist, "minecraft"));
        assertEquals(Arrays.asList("v2", "v3"), ids(playlist.getGroup().getVideos()));
        assertEquals(2, playlist.size());
    }

    /**
     * A card without a video (e.g. a deleted one) has nothing to play
     */
    @Test
    public void cardsWithoutAVideoAreLeftOut() {
        PlaylistSearch.Videos playlist = playlist(item(null, "Deleted video", null), item("v2", "Minecraft", "Builder"));

        assertEquals(1, playlist.size());
        assertEquals(Collections.emptyList(), find(playlist, "deleted"));
        assertEquals(Collections.singletonList("v2"), find(playlist, "minecraft"));
    }

    /**
     * The videos found, looked up before they're shown (see HiddenVideoResolver): their items in their order, in a group of the cards'
     * type, as the filters of its section read it. Without an item, a video has nothing to look up.
     */
    @Test
    public void theVideosFoundAreAGroupOfTheirItems() {
        MediaItem first = item("v1", "Minecraft survival", "Builder");
        MediaItem second = item("v2", "Minecraft cooking", "Chef");
        Video withoutItem = new Video();
        withoutItem.videoId = "v3";

        MediaGroup group = PlaylistSearch.toMediaGroup(Arrays.asList(Video.from(first), withoutItem, Video.from(second)),
                MediaGroup.TYPE_WATCH_LATER);

        assertEquals(MediaGroup.TYPE_WATCH_LATER, group.getType());
        assertEquals(2, group.getMediaItems().size());
        assertSame(first, group.getMediaItems().get(0));
        assertSame(second, group.getMediaItems().get(1));
    }

    private static PlaylistSearch.Videos playlist(MediaItem... items) {
        YouTubeMediaGroup group = new YouTubeMediaGroup(MediaGroup.TYPE_CHANNEL_UPLOADS);
        group.setMediaItems(new ArrayList<>(Arrays.asList(items)));

        return new PlaylistSearch.Videos(group, "Test playlist");
    }

    private static MediaItem item(String videoId, String title, String author) {
        Video video = new Video();
        video.videoId = videoId;
        video.playlistId = PLAYLIST_ID;
        video.title = title;
        video.author = author;

        return SimpleMediaItem.from(video);
    }

    private static Video withPlaylist(String playlistId) {
        Video video = new Video();
        video.videoId = "v1";
        video.playlistId = playlistId;

        return video;
    }

    private static List<String> find(PlaylistSearch.Videos playlist, String query) {
        return ids(playlist.find(PlaylistSearch.getQueryWords(query)));
    }

    private static List<String> ids(List<Video> videos) {
        List<String> result = new ArrayList<>();

        for (Video video : videos) {
            result.add(video.videoId);
        }

        return result;
    }
}
