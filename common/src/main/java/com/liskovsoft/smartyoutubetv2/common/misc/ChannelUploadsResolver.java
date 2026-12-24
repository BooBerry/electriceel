package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.ChannelUploadsPresenter;
import com.liskovsoft.smartyoutubetv2.common.utils.LoadingManager;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.reactivex.Observable;
import io.reactivex.disposables.Disposable;

/**
 * The channel of a card of the Channels section (see Video.belongsToChannelUploads), for its Open channel and Unsubscribe. The card
 * has the channel's name alone, and its row of uploads has the collaborations the channel is in, uploaded by the other channel: "World
 * of Drives Europe and World of Drives" is in the row of "World of Drives" (#147). The channel is the subscription of the name, else
 * the uploader of a video of the channel alone, else the channel of the name among the channels of a collaboration. When none of
 * them is called that, the collaboration's channels are picked from, as in the menu of a video (see VideoMenuPresenter.blockChannel).
 * Unsubscribe picks from the channels of the collaborations the channel is in whenever its uploads have one, as the player's
 * Collaborators panel does (see CollaboratorsPresenter).
 */
public final class ChannelUploadsResolver {
    private static final String TAG = ChannelUploadsResolver.class.getSimpleName();
    // The collaborations whose channels are read (a request each), of the first of the uploads
    private static final int MAX_COLLABORATIONS = 5;
    private static Disposable sResolveAction;

    public interface Callback {
        void onChannelId(String channelId);

        /**
         * Channels of collaborations: one is picked (see CollaboratorsPresenter.pickChannel)
         */
        void onCollaborators(List<Video> collaborators);
    }

    /**
     * The channel, or the channels to pick it from
     */
    @VisibleForTesting
    static final class Result {
        final String channelId;
        final List<Video> collaborators;

        private Result(String channelId, List<Video> collaborators) {
            this.channelId = channelId;
            this.collaborators = collaborators;
        }

        static Result of(String channelId) {
            return new Result(channelId, Collections.emptyList());
        }

        static Result pick(List<Video> collaborators) {
            return new Result(null, collaborators);
        }
    }

    private ChannelUploadsResolver() {
    }

    /**
     * Once the subscriptions are known (see SubscriptionsManager.resolve). A newer call takes the place of a running one.
     *
     * @param context the shown one: the loading is shown in its view (see LoadingManager)
     */
    public static void resolve(Context context, Video card, Callback callback) {
        if (card == null) {
            return;
        }

        RxHelper.disposeActions(sResolveAction);

        if (card.channelId != null) {
            callback.onChannelId(card.channelId);
            return;
        }

        String name = getName(card);
        LoadingManager.showLoading(context, true);

        sResolveAction = SubscriptionsManager.instance(context).resolve()
                .take(1)
                .concatMap(known -> {
                    String channelId = findSubscribedId(SubscriptionsManager.instance(context).getChannelIds(name));

                    return channelId != null ? Observable.just(Result.of(channelId)) : resolveByUploads(context, card, name);
                })
                .take(1)
                .doFinally(() -> LoadingManager.showLoading(context, false))
                .subscribe(
                        result -> deliver(result, callback),
                        error -> Log.e(TAG, "Can't resolve the channel of %s: %s", name, error.getMessage())
                );
    }

    /**
     * For Unsubscribe: the channels of the collaborations the card's channel is in among its uploads, it first, to pick from; the
     * channel alone (as {@link #resolve}) when its uploads have none. Once the subscriptions are known, in place of a running call.
     *
     * @param context the shown one: the loading is shown in its view (see LoadingManager)
     */
    public static void resolveChannels(Context context, Video card, Callback callback) {
        if (card == null) {
            return;
        }

        RxHelper.disposeActions(sResolveAction);

        String name = getName(card);
        LoadingManager.showLoading(context, true);

        sResolveAction = SubscriptionsManager.instance(context).resolve()
                .take(1)
                .concatMap(known -> {
                    Observable<MediaGroup> uploads = ChannelUploadsPresenter.instance(context).obtainUploadsObservable(card);

                    return uploads != null ? uploads.take(1) : Observable.<MediaGroup>empty();
                })
                .concatMap(group -> resolveChannels(context, group, card, name))
                .take(1)
                .doFinally(() -> LoadingManager.showLoading(context, false))
                .subscribe(
                        result -> deliver(result, callback),
                        error -> Log.e(TAG, "Can't resolve the channels of %s: %s", name, error.getMessage())
                );
    }

    private static Observable<Result> resolveChannels(Context context, MediaGroup group, Video card, String name) {
        List<MediaItem> collaborations = findCollaborations(group.getMediaItems(), name);
        Observable<Result> alone = Observable.defer(() -> resolveAlone(context, group, card, name));

        if (collaborations.isEmpty()) {
            return alone;
        }

        // Read at once, kept in their order
        return Observable.fromIterable(collaborations)
                .concatMapEager(video -> YouTubeServiceManager.instance().getMediaItemService().getMetadataObserve(video)
                        .map(metadata -> Video.fromCollaborators(metadata.getCollaborators()))
                        // One that can't be read leaves its channels out
                        .onErrorReturnItem(Collections.emptyList()))
                .toList()
                .toObservable()
                .concatMap(found -> {
                    List<Video> channels = mergeChannels(found, name);

                    return channels.size() > 1 ? Observable.just(Result.pick(channels)) : alone;
                });
    }

    /**
     * The channel alone: its own id, its subscription, else as its uploads tell it
     */
    private static Observable<Result> resolveAlone(Context context, MediaGroup group, Video card, String name) {
        if (card.channelId != null) {
            return Observable.just(Result.of(card.channelId));
        }

        String channelId = findSubscribedId(SubscriptionsManager.instance(context).getChannelIds(name));

        return channelId != null ? Observable.just(Result.of(channelId)) : resolveByGroup(group, card, name);
    }

    private static void deliver(Result result, Callback callback) {
        if (result.channelId != null) {
            callback.onChannelId(result.channelId);
        } else if (!result.collaborators.isEmpty()) {
            callback.onCollaborators(result.collaborators);
        }
    }

    /**
     * The card of the channel among the cards of the Channels section the given one is in, null when it isn't one of them
     */
    @Nullable
    public static Video findCard(Video card, Video channel) {
        if (card == null || channel == null) {
            return null;
        }

        if (isCardOf(card, channel)) {
            return card;
        }

        VideoGroup group = card.getGroup();
        List<Video> cards = group != null ? group.getVideos() : null;

        if (cards != null) {
            for (Video other : cards) {
                if (other != null && other.belongsToChannelUploads() && isCardOf(other, channel)) {
                    return other;
                }
            }
        }

        return null;
    }

    private static boolean isCardOf(Video card, Video channel) {
        return card.channelId != null ? card.channelId.equals(channel.channelId) : CollaborationManager.isSameName(getName(card), channel.getAuthor());
    }

    /**
     * The channel's own id when the row of uploads has it, else as a video of the row tells it
     */
    private static Observable<Result> resolveByUploads(Context context, Video card, String name) {
        Observable<MediaGroup> uploads = ChannelUploadsPresenter.instance(context).obtainUploadsObservable(card);

        if (uploads == null) {
            return Observable.empty();
        }

        return uploads.concatMap(group -> resolveByGroup(group, card, name));
    }

    private static Observable<Result> resolveByGroup(MediaGroup group, Video card, String name) {
        if (group.getChannelId() != null) {
            // Kept on the card, as before: the channel's page has it (e.g. the menu of its Subscribe). Only then: the id is a part
            // of the card's identity (see Video.hashCode).
            card.channelId = group.getChannelId();
            return Observable.just(Result.of(group.getChannelId()));
        }

        MediaItem video = findVideo(group.getMediaItems(), name);

        if (video == null) {
            return Observable.empty();
        }

        // A video of the channel alone: its uploader
        if (video.getChannelId() != null && CollaborationManager.isSameName(video.getAuthor(), name)) {
            return Observable.just(Result.of(video.getChannelId()));
        }

        return YouTubeServiceManager.instance().getMediaItemService().getMetadataObserve(video)
                .map(metadata -> toResult(metadata, name));
    }

    private static Result toResult(MediaItemMetadata metadata, String name) {
        return toResult(Video.fromCollaborators(metadata.getCollaborators()), metadata.getChannelId(), name);
    }

    /**
     * The uploader of a video of one channel, else the channel of the name among a collaboration's, else its channels to pick from
     */
    @VisibleForTesting
    static Result toResult(List<Video> collaborators, @Nullable String uploaderId, @Nullable String name) {
        // One channel's, e.g. a "Dan and Phil" one
        if (collaborators.isEmpty()) {
            return Result.of(uploaderId);
        }

        for (Video collaborator : collaborators) {
            if (CollaborationManager.isSameName(collaborator.getAuthor(), name)) {
                return Result.of(collaborator.channelId);
            }
        }

        return Result.pick(collaborators);
    }

    /**
     * The video whose metadata tells the channel: one of the channel alone, else a collaboration the channel is in, else the first
     */
    @VisibleForTesting
    static MediaItem findVideo(@Nullable List<MediaItem> videos, @Nullable String name) {
        if (videos == null) {
            return null;
        }

        MediaItem first = null;
        MediaItem collaboration = null;

        for (MediaItem video : videos) {
            if (video == null) {
                continue;
            }

            if (CollaborationManager.isSameName(video.getAuthor(), name)) {
                return video;
            }

            if (first == null) {
                first = video;
            }

            if (collaboration == null && name != null && CollaborationManager.containsName(CollaborationManager.getChannelNames(video.getAuthor()), name)) {
                collaboration = video;
            }
        }

        return collaboration != null ? collaboration : first;
    }

    /**
     * The collaborations the channel is in (its name a side of "X and Y"), one of each pair of channels, the first {@link
     * #MAX_COLLABORATIONS} of them
     */
    @VisibleForTesting
    static List<MediaItem> findCollaborations(@Nullable List<MediaItem> videos, @Nullable String name) {
        List<MediaItem> collaborations = new ArrayList<>();

        if (videos == null || name == null) {
            return collaborations;
        }

        Set<String> authors = new HashSet<>();

        for (MediaItem video : videos) {
            if (collaborations.size() == MAX_COLLABORATIONS) {
                break;
            }

            String author = video != null ? video.getAuthor() : null;

            if (CollaborationManager.containsName(CollaborationManager.getChannelNames(author), name) && authors.add(CollaborationManager.getKey(author))) {
                collaborations.add(video);
            }
        }

        return collaborations;
    }

    /**
     * The channels of the collaborations, each once: the channel of the name first, then the others as they were found
     */
    @VisibleForTesting
    static List<Video> mergeChannels(List<List<Video>> found, @Nullable String name) {
        Map<String, Video> channels = new LinkedHashMap<>();

        for (List<Video> collaborators : found) {
            for (Video channel : collaborators) {
                if (CollaborationManager.isSameName(channel.getAuthor(), name) && !channels.containsKey(channel.channelId)) {
                    Map<String, Video> first = new LinkedHashMap<>();
                    first.put(channel.channelId, channel);
                    first.putAll(channels);
                    channels = first;
                } else if (!channels.containsKey(channel.channelId)) {
                    channels.put(channel.channelId, channel);
                }
            }
        }

        return new ArrayList<>(channels.values());
    }

    /**
     * The one subscribed channel of the name: two of one name tell neither
     */
    @VisibleForTesting
    static String findSubscribedId(Collection<String> channelIds) {
        return channelIds.size() == 1 ? channelIds.iterator().next() : null;
    }

    private static String getName(Video card) {
        return Helpers.firstNonNull(card.getAuthor(), card.getTitle());
    }
}
