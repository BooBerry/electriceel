package com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu;

import android.content.Context;
import android.text.TextUtils;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.reactivex.Observable;
import io.reactivex.subjects.AsyncSubject;

/**
 * Removes videos from History: Remove from history (see VideoMenuPresenter) and Remove several from history (see
 * BrowsePresenter.chooseHistoryItems)
 */
public final class HistoryRemover {
    private static final String TAG = HistoryRemover.class.getSimpleName();
    // The ones YouTube is asked about now: a button pressed twice before its menu is gone asks once. By reference, as the cards are.
    private static final Set<Video> sRemoving = Collections.newSetFromMap(new IdentityHashMap<>());
    // YouTube's answer to come for each token it's asked about: the other card of a video (the account's, or the one watched here) has
    // the same one, and waits for it
    private static final Map<String, Observable<Answer>> sAnswers = new HashMap<>();

    public interface OnFinish {
        /**
         * @param removed the videos removed, none when it failed
         */
        void onFinish(List<Video> removed);
    }

    interface Service {
        Observable<List<String>> remove(List<String> tokens);
    }

    private static final class Answer {
        final Set<String> removedTokens = new HashSet<>();
        @Nullable
        Throwable error;

        Answer(Collection<String> removedTokens, @Nullable Throwable error) {
            this.removedTokens.addAll(removedTokens);
            this.error = error;
        }

        Answer add(Answer other) {
            removedTokens.addAll(other.removedTokens);
            error = error != null ? error : other.error;
            return this;
        }
    }

    private HistoryRemover() {
    }

    /**
     * From the account's history first, and the videos watched here with them, once YouTube took them out. The ones it didn't stay, and
     * the user is told. The ones it's removing already are left to the request before.
     * @param onFinish takes the cards out, on the main thread: none when they're all being removed already. Null when there are no
     *                 cards: the user is told it's removed.
     */
    public static void remove(Context context, List<Video> videos, @Nullable OnFinish onFinish) {
        remove(context, videos, onFinish, YouTubeServiceManager.instance().getSignInService().isSigned() ?
                tokens -> YouTubeServiceManager.instance().getMediaItemService().removeFromHistoryObserve(tokens) : null);
    }

    /**
     * @param service asks YouTube to remove the tokens, null when signed out
     */
    @VisibleForTesting
    static void remove(Context context, List<Video> chosen, @Nullable OnFinish onFinish, @Nullable Service service) {
        // FIX: only the new ones are asked about, and let go of once done: with one new video, the ones on their way were sent again
        List<Video> videos = new ArrayList<>();

        for (Video video : chosen) {
            if (sRemoving.add(video)) {
                videos.add(video);
            }
        }

        if (videos.isEmpty()) {
            if (onFinish != null) {
                onFinish.onFinish(videos); // e.g. takes the progress bar away
            }
            return;
        }

        // Signed out, History is the videos watched here
        // FIX (fork): each card's token is read once: a card can be in another group by the answer (History loaded again), and was taken
        // for one YouTube wasn't asked about, removed here after a failed request, or for one it didn't remove
        Map<Video, String> tokens = service != null ? getTokens(videos) : Collections.emptyMap();

        if (tokens.isEmpty()) {
            finish(context, videos, videos, null, onFinish);
            return;
        }

        // FIX (fork): a token is asked about once: selected with the account's card, the one watched here sent it again
        List<String> newTokens = new ArrayList<>();
        Set<Observable<Answer>> answers = new LinkedHashSet<>();

        // Two cards of a video have the same one
        for (Video video : videos) {
            String token = tokens.get(video);

            if (token == null || newTokens.contains(token)) {
                continue;
            }

            Observable<Answer> answer = sAnswers.get(token);

            if (answer != null) {
                answers.add(answer);
            } else {
                newTokens.add(token);
            }
        }

        AsyncSubject<Answer> newAnswer = AsyncSubject.create();

        if (!newTokens.isEmpty()) {
            answers.add(newAnswer);

            for (String token : newTokens) {
                sAnswers.put(token, newAnswer);
            }
        }

        RxHelper.execute(Observable.concat(answers).reduce(new Answer(Collections.emptyList(), null), Answer::add).toObservable(),
                answer -> finish(context, videos, getRemoved(videos, tokens, answer.removedTokens), answer.error, onFinish),
                error -> Log.e(TAG, "Remove from history error: %s", error.getMessage()));

        if (!newTokens.isEmpty()) {
            RxHelper.execute(service.remove(newTokens),
                    removedTokens -> onAnswer(newTokens, newAnswer, new Answer(removedTokens, null)),
                    error -> {
                        Log.e(TAG, "Remove from history error: %s", error.getMessage());
                        onAnswer(newTokens, newAnswer, new Answer(Collections.emptyList(), error));
                    });
        }
    }

    private static void onAnswer(List<String> tokens, AsyncSubject<Answer> subject, Answer answer) {
        if (subject.hasComplete()) {
            return;
        }

        // First: they can be tried again
        sAnswers.keySet().removeAll(tokens);
        subject.onNext(answer);
        subject.onComplete();
    }

    private static void finish(Context context, List<Video> videos, List<Video> removed, @Nullable Throwable error, @Nullable OnFinish onFinish) {
        for (Video video : videos) {
            sRemoving.remove(video);
        }

        VideoStateService stateService = VideoStateService.instance(context);

        for (Video video : removed) {
            stateService.removeByVideoId(video.videoId);
        }

        if (onFinish != null) {
            onFinish.onFinish(removed);
        }

        int failedCount = videos.size() - removed.size();

        if (failedCount > 0) {
            MessageHelpers.showLongMessage(context, getMessage(context, removed.size(), failedCount, error));
        } else if (videos.size() > 1) {
            MessageHelpers.showMessage(context, getMessage(context, removed.size(), 0, null));
        } else if (onFinish == null) {
            MessageHelpers.showMessage(context, R.string.removed_from_history);
        }
    }

    /**
     * What YouTube removes the videos by. A video watched here that the account's history hasn't got has none.
     */
    static Map<Video, String> getTokens(List<Video> videos) {
        Map<Video, String> result = new IdentityHashMap<>(); // by reference, as the cards are

        for (Video video : videos) {
            String token = getToken(video);

            if (token != null) {
                result.put(video, token);
            }
        }

        return result;
    }

    /**
     * @param tokens the videos' when YouTube was asked (see getTokens)
     * @param removedTokens the ones YouTube removed (see MediaItemService.removeFromHistory)
     * @return the videos that are removed: the ones of the tokens, and the ones YouTube wasn't asked about
     */
    static List<Video> getRemoved(List<Video> videos, Map<Video, String> tokens, Collection<String> removedTokens) {
        List<Video> result = new ArrayList<>();

        for (Video video : videos) {
            String token = tokens.get(video);

            if (token == null || removedTokens.contains(token)) {
                result.add(video);
            }
        }

        return result;
    }

    /**
     * How many videos were removed, and how many weren't and why, when it's known. A line each, without the one of none.
     */
    static String getMessage(Context context, int removedCount, int failedCount, @Nullable Throwable error) {
        List<String> lines = new ArrayList<>();

        if (removedCount > 0) {
            lines.add(context.getResources().getQuantityString(R.plurals.videos_removed_from_history, removedCount, removedCount));
        }

        if (failedCount > 0) {
            String failed = context.getResources().getQuantityString(R.plurals.videos_not_removed_from_history, failedCount, failedCount);
            String reason = ErrorMessages.describe(error);
            lines.add(reason != null ? failed + ": " + reason : failed);
        }

        return TextUtils.join("\n", lines);
    }

    /**
     * Of a video watched here (see VideoGroup.isLocal), the one of the account's card of it, if there's one: its own media item is of
     * where it was played from, and so is its token (e.g. a card of Subscriptions has the one that hides it from there)
     */
    @Nullable
    private static String getToken(Video video) {
        VideoGroup group = video.getGroup(); // read once: a weak reference

        if (group == null || !group.isLocal(video)) {
            return video.mediaItem != null ? video.mediaItem.getFeedbackToken() : null;
        }

        for (Video item : group.getVideos()) {
            if (Helpers.equals(item.videoId, video.videoId) && !group.isLocal(item) && item.mediaItem != null) {
                return item.mediaItem.getFeedbackToken();
            }
        }

        return null;
    }
}
