package com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu;

import android.content.Context;
import android.text.TextUtils;

import androidx.annotation.Nullable;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService;
import com.liskovsoft.smartyoutubetv2.common.misc.HomeScreenProgress;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Removes videos from History: Remove from history (see VideoMenuPresenter) and Remove several from history (see
 * BrowsePresenter.chooseHistoryItems)
 */
public final class HistoryRemover {
    private static final String TAG = HistoryRemover.class.getSimpleName();
    // The ones that wait for YouTube's answers, in the order they were asked for. On the main thread, where the answers come too.
    private static final List<Removal> sRemovals = new ArrayList<>();

    public interface OnFinish {
        /**
         * @param removed the videos removed, none when it failed
         */
        void onFinish(List<Video> removed);
    }

    /**
     * What the user asked for at once: done when YouTube answered for each of its videos, the ones asked about for a removal before it too
     */
    private static final class Removal {
        private final Context context;
        private final List<Video> videos;
        /**
         * What YouTube removes each video by, as it was when it was asked (see getTokens)
         */
        private final Map<Video, String> tokens;
        @Nullable
        private final OnFinish onFinish;
        /**
         * The tokens YouTube hasn't answered for yet
         */
        private final Set<String> unanswered;
        private final Set<String> removedTokens = new HashSet<>();
        /**
         * Nothing was asked for it: the removals before it have all its videos, and tell the user
         */
        private boolean isRepeated;
        @Nullable
        private Throwable error;

        private Removal(Context context, List<Video> videos, Map<Video, String> tokens, @Nullable OnFinish onFinish) {
            this.context = context;
            this.videos = videos;
            this.tokens = tokens;
            this.onFinish = onFinish;
            this.unanswered = new HashSet<>(tokens.values());
        }
    }

    private HistoryRemover() {
    }

    /**
     * From the account's history first, and the videos watched here with them, once YouTube took them out. The ones it didn't stay, and
     * the user is told. YouTube is asked once about a video: one it's removing already (e.g. a button pressed twice before its menu is
     * gone, or chosen again) waits for that answer.
     * @param onFinish takes the cards out, on the main thread, always called. Null when there are none: the user is told it's removed.
     */
    public static void remove(Context context, List<Video> videos, @Nullable OnFinish onFinish) {
        // Signed out, History is the videos watched here
        Map<Video, String> tokens = YouTubeServiceManager.instance().getSignInService().isSigned() ? getTokens(videos) : Collections.emptyMap();
        Removal removal = new Removal(context, videos, tokens, onFinish);

        if (tokens.isEmpty()) {
            finish(removal);
            return;
        }

        List<String> asked = getUnasked(videos, tokens);
        removal.isRepeated = asked.isEmpty() && tokens.size() == videos.size();
        sRemovals.add(removal);

        if (asked.isEmpty()) {
            return;
        }

        RxHelper.execute(YouTubeServiceManager.instance().getMediaItemService().removeFromHistoryObserve(asked),
                removedTokens -> onAnswer(asked, removedTokens, null),
                error -> {
                    Log.e(TAG, "Remove from history error: %s", error.getMessage());
                    onAnswer(asked, Collections.emptyList(), error);
                });
    }

    /**
     * The tokens to ask YouTube about, in the order of the videos: each once (the account's card and the one watched here of a video
     * share it, see getToken), without the ones it's asked about already
     */
    private static List<String> getUnasked(List<Video> videos, Map<Video, String> tokens) {
        Set<String> result = new LinkedHashSet<>();

        for (Video video : videos) {
            String token = tokens.get(video);

            if (token != null) {
                result.add(token);
            }
        }

        for (Removal removal : sRemovals) {
            result.removeAll(removal.unanswered);
        }

        return new ArrayList<>(result);
    }

    /**
     * YouTube answered about the tokens, for each removal that waits for one of them
     */
    private static void onAnswer(List<String> asked, Collection<String> removedTokens, @Nullable Throwable error) {
        List<Removal> done = new ArrayList<>();

        for (Removal removal : sRemovals) {
            if (!removal.unanswered.removeAll(asked)) {
                continue;
            }

            removal.removedTokens.addAll(removedTokens);

            if (error != null) {
                removal.error = error;
            }

            if (removal.unanswered.isEmpty()) {
                done.add(removal);
            }
        }

        // Before any is told: what it does then may ask for another removal
        sRemovals.removeAll(done);

        for (Removal removal : done) {
            finish(removal);
        }
    }

    private static void finish(Removal removal) {
        Context context = removal.context;
        List<Video> removed = getRemoved(removal.videos, removal.tokens, removal.removedTokens);
        VideoStateService stateService = VideoStateService.instance(context);
        Set<String> removedIds = new HashSet<>();

        for (Video video : removed) {
            stateService.removeByVideoId(video.videoId);

            if (video.videoId != null) {
                removedIds.add(video.videoId);
            }
        }

        if (!removedIds.isEmpty()) {
            HomeScreenProgress.remove(context, removedIds);
        }

        if (removal.onFinish != null) {
            removal.onFinish.onFinish(removed);
        }

        if (removal.isRepeated) {
            return;
        }

        int failedCount = removal.videos.size() - removed.size();

        if (failedCount > 0) {
            MessageHelpers.showLongMessage(context, getMessage(context, removed.size(), failedCount, removal.error));
        } else if (removal.videos.size() > 1) {
            MessageHelpers.showMessage(context, getMessage(context, removed.size(), 0, null));
        } else if (removal.onFinish == null) {
            MessageHelpers.showMessage(context, R.string.removed_from_history);
        }
    }

    /**
     * What YouTube removes the videos by. A video watched here that the account's history hasn't got has none.<br/>
     * Read once, before it's asked: History can load again while it answers, and the account's card of a video watched here is gone from
     * its group then (see getToken). Read again, such a video had no token, so it counted as one YouTube wasn't asked about: it was
     * removed, with where it was left, also when the request failed.
     * @return by reference, as the cards are: two of them can be of one video
     */
    static Map<Video, String> getTokens(List<Video> videos) {
        Map<Video, String> result = new IdentityHashMap<>();

        for (Video video : videos) {
            String token = getToken(video);

            if (token != null) {
                result.put(video, token);
            }
        }

        return result;
    }

    /**
     * @param tokens the ones the videos had when YouTube was asked (see getTokens)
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
