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

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * Search inside History (#187) or Subscriptions: the section read a page at a time, its videos matched by their title and their channel's
 * name, as a playlist's are (see PlaylistSearchTest)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SectionSearchTest {
    @Before
    public void setUp() {
        GlobalPreferences.instance(RuntimeEnvironment.getApplication());
    }

    /**
     * The short of the report: YouTube's search of History left it out for "blue"
     */
    @Test
    public void findsEveryVideoWithTheWordInItsTitle() {
        SectionSearch history = new SectionSearch(true, false);
        history.addPage(page("next", item("v1", "Testing Illegal Blue Lasers", "styropyro", false),
                item("v2", "Many pro mechanics don't know this.", "High Performance Academy", false),
                item("s1", "Blue V7", "Nathan Grennan", true)));

        assertEquals(Arrays.asList("v1", "s1"), find(history, "blue", 0));
    }

    @Test
    public void readsHistoryAPageAtATimeTillItsLastPage() {
        SectionSearch history = new SectionSearch(true, false);
        MediaGroup first = page("next", item("v1", "Minecraft survival", "Builder", false));
        MediaGroup last = page(null, item("v2", "Minecraft cooking", "Chef Anna", false));

        assertNull(history.getLastPage());
        assertFalse(history.isComplete());

        history.addPage(first);

        assertSame(first, history.getLastPage());
        assertFalse(history.isComplete());

        int from = history.size();
        history.addPage(last);

        assertSame(last, history.getLastPage());
        assertTrue(history.isComplete());
        // The page just read alone, then all of it
        assertEquals(Collections.singletonList("v2"), find(history, "minecraft", from));
        assertEquals(Arrays.asList("v1", "v2"), find(history, "minecraft", 0));
    }

    /**
     * Every word of the query, anywhere in the title or the channel, without case or accents (see PlaylistSearch)
     */
    @Test
    public void matchesAsThePlaylistSearch() {
        SectionSearch history = new SectionSearch(true, false);
        history.addPage(page(null, item("v1", "Café de Paris", "Baker", false),
                item("v2", "Minecraft cooking", "Chef Anna", false)));

        assertEquals(Collections.singletonList("v1"), find(history, "CAFE"));
        assertEquals(Collections.singletonList("v2"), find(history, "craft anna"));
        assertEquals(Collections.emptyList(), find(history, "craft paris"));
    }

    @Test
    public void aCardWithoutAVideoIsLeftOut() {
        SectionSearch history = new SectionSearch(true, false);
        history.addPage(page(null, item(null, "Minecraft deleted", "Builder", false), item("v2", "Minecraft", "Builder", false)));

        assertEquals(1, history.size());
        assertEquals(Collections.singletonList("v2"), find(history, "minecraft"));
    }

    /**
     * As History's row of shorts tells them: by their tile, or by what YouTubeHelper.isShorts reads (here the thumbnail of a short)
     */
    @Test
    public void marksTheShortsAsHistorysRowsDo() {
        SectionSearch history = new SectionSearch(true, false);
        Video byThumbnail = video("s2", "Minecraft trees", "Builder");
        byThumbnail.cardImageUrl = "https://i.ytimg.com/vi/s2/oardefault.jpg?sqp=-oaymwEmCIAFEOAD8quKqQMa8AEB-AHOBYAC";
        history.addPage(page(null, item("v1", "Minecraft survival", "Builder", false), item("s1", "Minecraft houses", "Builder", true),
                SimpleMediaItem.from(byThumbnail)));

        List<Video> found = history.find(PlaylistSearch.getQueryWords("minecraft"), 0);

        assertFalse(found.get(0).isShorts);
        assertTrue(found.get(1).isShorts);
        assertTrue(found.get(2).isShorts);
    }

    /**
     * Subscriptions has one grid, its cards as the section has them: a short by its tile, not by what YouTubeHelper.isShorts reads
     */
    @Test
    public void leavesTheCardsAsTheyAreWithoutMarkingTheShorts() {
        SectionSearch subscriptions = new SectionSearch(false, false);
        Video byThumbnail = video("s2", "Minecraft trees", "Builder");
        byThumbnail.cardImageUrl = "https://i.ytimg.com/vi/s2/oardefault.jpg?sqp=-oaymwEmCIAFEOAD8quKqQMa8AEB-AHOBYAC";
        subscriptions.addPage(page(null, item("v1", "Minecraft survival", "Builder", false), item("s1", "Minecraft houses", "Builder", true),
                SimpleMediaItem.from(byThumbnail)));

        List<Video> found = subscriptions.find(PlaylistSearch.getQueryWords("minecraft"), 0);

        assertEquals(3, found.size());
        assertFalse(found.get(0).isShorts);
        assertTrue(found.get(1).isShorts);
        assertFalse(found.get(2).isShorts);
    }

    /**
     * No next page to read (e.g. it came back empty), or none at all
     */
    @Test
    public void completeWithoutAPage() {
        SectionSearch history = new SectionSearch(true, false);
        history.addPage(null);

        assertTrue(history.isComplete());
        assertEquals(0, history.size());

        SectionSearch other = new SectionSearch(true, false);
        other.addPage(page("next", item("v1", "Minecraft", "Builder", false)));
        other.setComplete();

        assertTrue(other.isComplete());
    }

    private static MediaGroup page(String nextPageKey, MediaItem... items) {
        YouTubeMediaGroup group = new YouTubeMediaGroup(MediaGroup.TYPE_HISTORY);
        group.setMediaItems(new ArrayList<>(Arrays.asList(items)));
        group.setNextPageKey(nextPageKey);

        return group;
    }

    /**
     * @param isShorts the tile of a short (SimpleMediaItem never is one)
     */
    private static MediaItem item(String videoId, String title, String author, boolean isShorts) {
        MediaItem item = SimpleMediaItem.from(video(videoId, title, author));

        if (!isShorts) {
            return item;
        }

        return (MediaItem) Proxy.newProxyInstance(MediaItem.class.getClassLoader(), new Class<?>[] {MediaItem.class},
                (proxy, method, args) -> "isShorts".equals(method.getName()) ? Boolean.TRUE : method.invoke(item, args));
    }

    private static Video video(String videoId, String title, String author) {
        Video video = new Video();
        video.videoId = videoId;
        video.title = title;
        video.author = author;

        return video;
    }

    private static List<String> find(SectionSearch history, String query) {
        return find(history, query, 0);
    }

    private static List<String> find(SectionSearch history, String query, int from) {
        List<String> result = new ArrayList<>();

        for (Video video : history.find(PlaylistSearch.getQueryWords(query), from)) {
            result.add(video.videoId);
        }

        return result;
    }
}
