package com.liskovsoft.leanbackassistant.media;

import com.liskovsoft.mediaserviceinterfaces.ContentService;
import com.liskovsoft.mediaserviceinterfaces.MediaItemService;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * electriceel #271: which videos a home screen row gets, and whether it has none or they aren't known. The module has no tests of its own:
 * here, in its package.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PlaylistVideosTest {
    private static final String WATCH_LATER = "WL";
    private static final String PLAYLIST = "PLfirst";
    /**
     * What each request answers, by its method and its argument. Null, or not here: it failed.
     */
    private final Map<String, Object> mAnswers = new HashMap<>();
    private final List<String> mRequests = new ArrayList<>();
    private final ContentService mContentService = fake(ContentService.class);
    private final MediaItemService mMediaItemService = fake(MediaItemService.class);

    /**
     * Each page after the one before it. The first one's next page was read again and again.
     */
    @Test
    public void aRowIsFilledFromItsNextPages() {
        mAnswers.put("continueGroup key1", group("key2", items(10, 20)));
        mAnswers.put("continueGroup key2", group("key3", items(20, 45)));

        List<MediaItem> videos = Playlist.getMediaItems(mContentService, group("key1", items(0, 10)));

        assertEquals(Arrays.asList("continueGroup key1", "continueGroup key2"), mRequests);
        assertEquals(ids(items(0, 45)), ids(videos));
    }

    @Test
    public void aRowThatIsFullReadsNoNextPage() {
        assertEquals(40, Playlist.getMediaItems(mContentService, group("key1", items(0, 40))).size());
        assertEquals(3, Playlist.getMediaItems(mContentService, group(null, items(0, 3))).size());

        assertTrue(mRequests.isEmpty());
    }

    @Test
    public void aFailedNextPageLeavesTheVideosBeforeIt() {
        assertEquals(10, Playlist.getMediaItems(mContentService, group("key1", items(0, 10))).size());
        assertEquals(1, mRequests.size());
    }

    @Test
    public void theNextPagesReadAreLimited() {
        for (int i = 1; i < 10; i++) {
            mAnswers.put("continueGroup key" + i, group("key" + (i + 1), items(i, i + 1)));
        }

        assertEquals(4, Playlist.getMediaItems(mContentService, group("key1", items(0, 1))).size());
        assertEquals(3, mRequests.size());
    }

    @Test
    public void emptyIsNotTheSameAsNotKnown() {
        assertNull("failed", Playlist.getMediaItems(mContentService, null));
        assertTrue("none", Playlist.getMediaItems(mContentService, group(null, null)).isEmpty());
        assertTrue("none", Playlist.getMediaItems(mContentService, group(null, Collections.emptyList())).isEmpty());
        // The filters left none of the first page
        assertNull("the next page failed", Playlist.getMediaItems(mContentService, group("key1", Collections.emptyList())));

        mAnswers.put("continueGroup key1", group(null, items(0, 5)));
        assertEquals(5, Playlist.getMediaItems(mContentService, group("key1", Collections.emptyList())).size());

        mAnswers.put("continueGroup key1", group(null, null));
        assertTrue("none", Playlist.getMediaItems(mContentService, group("key1", null)).isEmpty());
    }

    @Test
    public void watchLaterIsTheOneOfItsSection() {
        MediaGroup watchLater = group(null, Collections.emptyList());
        mAnswers.put("getWatchLater", watchLater);

        assertSame("also with no videos", watchLater, getPlaylistGroup(WATCH_LATER));
        assertEquals(Collections.singletonList("getWatchLater"), mRequests);
    }

    @Test
    public void watchLaterIsThePlayersWhenItsSectionFails() {
        MediaGroup row = group(null, Collections.singletonList(item("video", WATCH_LATER)));
        mAnswers.put("getMetadata WL", metadata(row));

        assertSame(row, getPlaylistGroup(WATCH_LATER));

        mAnswers.clear();
        assertNull("not known", getPlaylistGroup(WATCH_LATER));
    }

    @Test
    public void aPlaylistIsThePlayersRow() {
        MediaGroup related = group(null, items(0, 5));
        MediaGroup row = group(null, Collections.singletonList(item("video", PLAYLIST)));
        mAnswers.put("getMetadata " + PLAYLIST, metadata(related, row));

        assertSame(row, getPlaylistGroup(PLAYLIST));
        assertEquals(Collections.singletonList("getMetadata " + PLAYLIST), mRequests);
    }

    /**
     * The player has no row of it, or no answer: the playlist itself tells whether it has no videos
     */
    @Test
    public void aPlaylistThePlayerHasNoRowOfIsAskedFor() {
        MediaGroup empty = group(null, Collections.emptyList());
        mAnswers.put("getPlaylist " + PLAYLIST, empty);

        assertSame("no answer", empty, getPlaylistGroup(PLAYLIST));

        mAnswers.put("getMetadata " + PLAYLIST, metadata(group(null, items(0, 5))));
        assertSame("no row", empty, getPlaylistGroup(PLAYLIST));

        mAnswers.remove("getPlaylist " + PLAYLIST);
        assertNull("not known", getPlaylistGroup(PLAYLIST));
    }

    private MediaGroup getPlaylistGroup(String playlistId) {
        return ClipService.getPlaylistGroup(mContentService, mMediaItemService, playlistId);
    }

    private <T> T fake(Class<T> type) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
            String request = method.getName();

            for (Object arg : args != null ? args : new Object[0]) {
                if (arg instanceof MediaGroup) {
                    request += " " + ((MediaGroup) arg).getNextPageKey();
                } else if (arg instanceof String) {
                    request += " " + arg;
                }
            }

            mRequests.add(request);

            return mAnswers.get(request);
        }));
    }

    private static MediaItemMetadata metadata(MediaGroup... suggestions) {
        return answering(MediaItemMetadata.class, Collections.singletonMap("getSuggestions", Arrays.asList(suggestions)));
    }

    private static MediaGroup group(String nextPageKey, List<MediaItem> items) {
        Map<String, Object> answers = new HashMap<>();
        answers.put("getNextPageKey", nextPageKey);
        answers.put("getMediaItems", items);

        return answering(MediaGroup.class, answers);
    }

    private static List<MediaItem> items(int from, int to) {
        List<MediaItem> result = new ArrayList<>();

        for (int i = from; i < to; i++) {
            result.add(item("video" + i, null));
        }

        // As the services': may not be added to
        return Collections.unmodifiableList(result);
    }

    private static MediaItem item(String videoId, String playlistId) {
        Map<String, Object> answers = new HashMap<>();
        answers.put("getVideoId", videoId);
        answers.put("getPlaylistId", playlistId);

        return answering(MediaItem.class, answers);
    }

    private static List<String> ids(List<MediaItem> items) {
        List<String> result = new ArrayList<>();

        for (MediaItem item : items) {
            result.add(item.getVideoId());
        }

        return result;
    }

    private static <T> T answering(Class<T> type, Map<String, Object> answers) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "equals":
                    return proxy == args[0];
                case "hashCode":
                    return System.identityHashCode(proxy);
                case "toString":
                    return type.getSimpleName() + answers;
                default:
                    return answers.get(method.getName());
            }
        }));
    }
}
