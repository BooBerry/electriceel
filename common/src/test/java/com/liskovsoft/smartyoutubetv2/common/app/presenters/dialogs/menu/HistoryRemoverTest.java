package com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu;

import android.content.Context;

import com.liskovsoft.googlecommon.common.helpers.NoAnswerException;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu.VideoMenuPresenter.VideoMenuCallback;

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
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

/**
 * Remove from history and Remove several from history: what YouTube is asked to remove, and what's told of it
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class HistoryRemoverTest {
    private Context mContext;

    @Before
    public void setUp() {
        mContext = RuntimeEnvironment.getApplication();
        GlobalPreferences.instance(mContext);
    }

    /**
     * A video watched here that the account's history hasn't got: nothing to ask YouTube
     */
    @Test
    public void onlyTheVideosOfTheAccountAreAskedAbout() {
        Video first = video("a", "token-a");
        Video noItem = video("c", null);
        noItem.mediaItem = null;
        Video last = video("d", "token-d");
        Map<Video, String> tokens = HistoryRemover.getTokens(Arrays.asList(first, video("b", null), noItem, last));

        assertEquals(2, tokens.size());
        assertEquals("token-a", tokens.get(first));
        assertEquals("token-d", tokens.get(last));
    }

    @Test
    public void theVideosYouTubeDidntTakeStay() {
        Video taken = video("a", "token-a");
        Video refused = video("b", "token-b");
        Video local = video("c", null);
        List<Video> videos = Arrays.asList(taken, refused, local);
        Map<Video, String> tokens = HistoryRemover.getTokens(videos);

        assertEquals(Arrays.asList(taken, local), HistoryRemover.getRemoved(videos, tokens, Collections.singletonList("token-a")));
        assertEquals(Collections.singletonList(local), HistoryRemover.getRemoved(videos, tokens, Collections.emptyList()));
        assertEquals(videos, HistoryRemover.getRemoved(videos, tokens, Arrays.asList("token-b", "token-a")));
    }

    /**
     * Played from Subscriptions, on top of a History that hasn't got it (see BrowsePresenter.appendLocalHistory): its token would hide it
     * from Subscriptions. Its account's card, when there's one, has the right one.
     */
    @Test
    public void aVideoWatchedHereIsntAskedAboutWithTheTokenOfWhereItWasPlayedFrom() {
        Video account = video("a", "history-a");
        Video localToo = video("a", "hide-from-subscriptions-a");
        Video localOnly = video("b", "hide-from-subscriptions-b");
        VideoGroup group = VideoGroup.from(new ArrayList<>(Collections.singletonList(account)));
        group.addLocal(localOnly);
        group.addLocal(localToo);

        Map<Video, String> tokens = HistoryRemover.getTokens(Arrays.asList(localToo, localOnly, account));

        assertEquals("history-a", tokens.get(localToo));
        assertFalse(tokens.containsKey(localOnly));
        assertEquals("history-a", tokens.get(account));
        // Nothing YouTube has to take out: it's removed here
        assertEquals(Collections.singletonList(localOnly),
                HistoryRemover.getRemoved(Collections.singletonList(localOnly), tokens, Collections.emptyList()));
    }

    @Test
    public void tellsHowManyWereRemovedAndWhyTheOthersWerent() {
        assertEquals("1 video has been removed from history", HistoryRemover.getMessage(mContext, 1, 0, null));
        assertEquals("3 videos have been removed from history", HistoryRemover.getMessage(mContext, 3, 0, null));
        assertEquals("2 videos have been removed from history\nCan't remove 1 video from history", HistoryRemover.getMessage(mContext, 2, 1, null));
        assertEquals("Can't remove 3 videos from history: HTTP 429 (www.youtube.com)",
                HistoryRemover.getMessage(mContext, 0, 3, new NoAnswerException("HTTP 429 (www.youtube.com)")));
    }

    /**
     * A screen that knows nothing of several (e.g. the player's rows): each one as Remove from history
     */
    @Test
    public void aScreenTakesThemOutOneByOneByDefault() {
        List<String> removed = new ArrayList<>();
        VideoMenuCallback callback = (video, action) -> removed.add(video.videoId + ":" + action);

        callback.onRemovedFromHistory(Arrays.asList(video("a", null), video("b", null)));

        assertEquals(Arrays.asList("a:" + VideoMenuCallback.ACTION_REMOVE, "b:" + VideoMenuCallback.ACTION_REMOVE), removed);
    }

    /**
     * An item with the feedback token and the defaults (false, 0, null) for the rest
     */
    private static Video video(String videoId, String feedbackToken) {
        Video video = new Video();
        video.videoId = videoId;
        video.title = "Title of " + videoId;
        video.mediaItem = (MediaItem) Proxy.newProxyInstance(MediaItem.class.getClassLoader(), new Class<?>[] {MediaItem.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "getFeedbackToken":
                    return feedbackToken;
                case "hashCode":
                    return System.identityHashCode(proxy);
                case "equals":
                    return proxy == args[0];
                default:
                    break;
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
        });

        return video;
    }
}
