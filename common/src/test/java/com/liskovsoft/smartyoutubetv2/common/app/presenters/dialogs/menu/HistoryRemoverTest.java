package com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu;

import android.content.Context;

import com.liskovsoft.googlecommon.common.helpers.NoAnswerException;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService;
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

import io.reactivex.subjects.PublishSubject;

import static org.junit.Assert.assertEquals;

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
        Video noItem = video("c", null);
        noItem.mediaItem = null;

        assertEquals(Arrays.asList("token-a", "token-d"),
                getTokens(Arrays.asList(video("a", "token-a"), video("b", null), noItem, video("d", "token-d"))));
    }

    @Test
    public void theVideosYouTubeDidntTakeStay() {
        Video taken = video("a", "token-a");
        Video refused = video("b", "token-b");
        Video local = video("c", null);
        List<Video> videos = Arrays.asList(taken, refused, local);

        assertEquals(Arrays.asList(taken, local), getRemoved(videos, Collections.singletonList("token-a")));
        assertEquals(Collections.singletonList(local), getRemoved(videos, Collections.emptyList()));
        assertEquals(videos, getRemoved(videos, Arrays.asList("token-b", "token-a")));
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

        assertEquals(Collections.singletonList("history-a"), getTokens(Collections.singletonList(localToo)));
        assertEquals(Collections.emptyList(), getTokens(Collections.singletonList(localOnly)));
        assertEquals(Collections.singletonList("history-a"), getTokens(Collections.singletonList(account)));
        // Nothing YouTube has to take out: it's removed here
        assertEquals(Collections.singletonList(localOnly), getRemoved(Collections.singletonList(localOnly), Collections.emptyList()));
    }

    /**
     * A second selection over the first one, its answer still to come: only the new video is asked about, whichever answers first
     */
    @Test
    public void aVideoOnItsWayIsntAskedAboutAgain() {
        for (boolean firstAnswersFirst : new boolean[] {true, false}) {
            Video a = video("a", "token-a");
            Video b = video("b", "token-b");
            Video c = video("c", "token-c");
            List<List<String>> requests = new ArrayList<>();
            List<PublishSubject<List<String>>> answers = new ArrayList<>();
            HistoryRemover.Service service = tokens -> {
                requests.add(tokens);
                answers.add(PublishSubject.create());
                return answers.get(answers.size() - 1);
            };
            List<List<Video>> first = new ArrayList<>();
            List<List<Video>> second = new ArrayList<>();
            List<List<Video>> same = new ArrayList<>();

            HistoryRemover.remove(mContext, Arrays.asList(a, b), first::add, service);
            HistoryRemover.remove(mContext, Arrays.asList(b, c), second::add, service);
            HistoryRemover.remove(mContext, Arrays.asList(a, b), same::add, service);

            assertEquals(Arrays.asList(Arrays.asList("token-a", "token-b"), Collections.singletonList("token-c")), requests);
            // Told, so its progress bar goes
            assertEquals(Collections.singletonList(Collections.emptyList()), same);

            if (firstAnswersFirst) {
                answers.get(0).onNext(Collections.singletonList("token-a")); // not b
                answers.get(1).onNext(Collections.singletonList("token-c"));
            } else {
                answers.get(1).onNext(Collections.singletonList("token-c"));
                // Still the first one's
                HistoryRemover.remove(mContext, Collections.singletonList(b), null, service);
                assertEquals(2, requests.size());
                answers.get(0).onNext(Collections.singletonList("token-a"));
            }

            assertEquals(Collections.singletonList(Collections.singletonList(a)), first);
            assertEquals(Collections.singletonList(Collections.singletonList(c)), second);

            // The one YouTube didn't take can be tried again, after an error too
            HistoryRemover.remove(mContext, Collections.singletonList(b), null, service);
            answers.get(2).onError(new IllegalStateException("HTTP 500"));
            HistoryRemover.remove(mContext, Collections.singletonList(b), null, service);
            assertEquals(4, requests.size());
            answers.get(3).onNext(Collections.singletonList("token-b"));
        }
    }

    /**
     * The account's card of a video and the one watched here, chosen together or one after the other: YouTube is asked once, and both
     * go or stay by its answer
     */
    @Test
    public void theTwoCardsOfAVideoAreAskedAboutOnce() {
        Video account = video("a", "token-a");
        Video local = video("a", "hide-from-subscriptions-a");
        Video other = video("b", "token-b");
        VideoGroup group = VideoGroup.from(new ArrayList<>(Arrays.asList(account, other)));
        group.addLocal(local);
        List<List<String>> requests = new ArrayList<>();
        List<PublishSubject<List<String>>> answers = new ArrayList<>();
        HistoryRemover.Service service = tokens -> {
            requests.add(tokens);
            answers.add(PublishSubject.create());
            return answers.get(answers.size() - 1);
        };
        List<List<Video>> together = new ArrayList<>();
        List<List<Video>> first = new ArrayList<>();
        List<List<Video>> second = new ArrayList<>();

        // Together: refused, then tried again
        HistoryRemover.remove(mContext, Arrays.asList(account, local), together::add, service);
        assertEquals(Collections.singletonList(Collections.singletonList("token-a")), requests);
        answers.get(0).onError(new IllegalStateException("HTTP 500"));
        assertEquals(Collections.singletonList(Collections.emptyList()), together);

        HistoryRemover.remove(mContext, Arrays.asList(account, local), together::add, service);
        assertEquals(2, requests.size());
        answers.get(1).onNext(Collections.singletonList("token-a"));
        assertEquals(Arrays.asList(account, local), together.get(1));

        // One after the other: only the other video is new
        HistoryRemover.remove(mContext, Collections.singletonList(account), first::add, service);
        HistoryRemover.remove(mContext, Arrays.asList(local, other), second::add, service);
        assertEquals(Arrays.asList("token-a", "token-b"), Arrays.asList(requests.get(2).get(0), requests.get(3).get(0)));
        assertEquals(1, requests.get(3).size());

        answers.get(3).onNext(Collections.singletonList("token-b"));
        assertEquals("Waits for the answer to come", 0, second.size());
        answers.get(2).onNext(Collections.singletonList("token-a"));
        assertEquals(Collections.singletonList(Collections.singletonList(account)), first);
        assertEquals(Collections.singletonList(Arrays.asList(local, other)), second);
        assertEquals(4, requests.size());
    }

    /**
     * The cards are in another History by the answer (loaded again, see BrowsePresenter.appendLocalHistory), without the account's card,
     * or with one of another token: they go or stay by the token YouTube was asked about
     */
    @Test
    public void aCardMovedToAnotherHistoryGoesByTheTokenAskedAbout() {
        for (boolean isRemoved : new boolean[] {false, true}) {
            for (String newToken : new String[] {null, "token-new"}) {
                VideoStateService states = VideoStateService.instance(mContext);
                states.clear();
                Video local = video("a", "hide-from-subscriptions-a");
                states.save(new VideoStateService.State(local, 60_000, 600_000));
                VideoGroup before = VideoGroup.from(new ArrayList<>(Collections.singletonList(video("a", "token-a"))));
                before.addLocal(local);
                PublishSubject<List<String>> answer = PublishSubject.create();
                List<List<Video>> removed = new ArrayList<>();

                HistoryRemover.remove(mContext, Collections.singletonList(local), removed::add, tokens -> answer);
                VideoGroup after = VideoGroup.from(new ArrayList<>(
                        Collections.singletonList(newToken != null ? video("a", newToken) : video("b", "token-b"))));
                after.addLocal(local);

                if (isRemoved) {
                    answer.onNext(Collections.singletonList("token-a"));
                } else {
                    answer.onError(new IllegalStateException("HTTP 500"));
                }

                String name = "removed " + isRemoved + ", now " + newToken;
                assertEquals(name, Collections.singletonList(isRemoved ? Collections.singletonList(local) : Collections.emptyList()), removed);
                assertEquals(name, isRemoved ? -1 : 60_000, states.getByVideoId("a") != null ? states.getByVideoId("a").positionMs : -1);
            }
        }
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

    private static List<String> getTokens(List<Video> videos) {
        Map<Video, String> tokens = HistoryRemover.getTokens(videos);
        List<String> result = new ArrayList<>();

        for (Video video : videos) {
            if (tokens.containsKey(video)) {
                result.add(tokens.get(video));
            }
        }

        return result;
    }

    private static List<Video> getRemoved(List<Video> videos, List<String> removedTokens) {
        return HistoryRemover.getRemoved(videos, HistoryRemover.getTokens(videos), removedTokens);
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
