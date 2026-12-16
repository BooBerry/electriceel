package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.prefs.ChannelGroupFilterData;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData;
import com.liskovsoft.smartyoutubetv2.common.prefs.MembersData;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.reactivex.Completable;
import io.reactivex.Observable;
import io.reactivex.android.schedulers.AndroidSchedulers;
import io.reactivex.schedulers.Schedulers;

/**
 * Holds each emission until what hides its videos after a lookup is known: the channel handles of AiSList,
 * the collaborations and Watch later, in the sections they apply to. The groups are then built without those videos (see VideoGroup),
 * so a hidden video never appears first and vanishes after. The categories of Home are held the same way (see VideoCategoryManager).<br/>
 * The dates of shorts are held too (see ShortsDateManager): the card never gets its date after it's shown, and Hide old videos reads it.
 * So are the live streams that ended in History (see StreamedManager): its cards come without the date that tells them.
 * So are the videos YouTube labels as made with AI, where its list applies (see AiLabelManager): no card tells it.
 * So are the channels of the cards that have their name alone, everywhere, while a channel is blocked with its id (see BlockedChannelManager).<br/>
 * So are the cards with a members' video while Member videos hides them, until the account's memberships are read (see MembershipManager).<br/>
 * So are the cards of a section that hides the subscribed channels or the channels of the subscription groups, until the subscriptions
 * are known (see SubscriptionsManager): a card with the name alone is told by them.<br/>
 * A failed lookup doesn't hold the group back: its videos are shown.
 */
public class HiddenVideoResolver {
    private static final String TAG = HiddenVideoResolver.class.getSimpleName();
    // The lookups of an emission start while the one before is still held, they come out in their order.
    // More at once would crowd the requests of the rows being filled (see GroupFiller).
    static final int MAX_RESOLVING_EMISSIONS = 2;
    // What the filters look up for a group (see getLookups)
    private static final int LOOKUP_AISLIST = 1;
    private static final int LOOKUP_COLLABORATIONS = 1 << 1;
    private static final int LOOKUP_WATCH_LATER = 1 << 2;
    private static final int LOOKUP_STREAMED = 1 << 3;
    private static final int LOOKUP_BLOCKED_CHANNELS = 1 << 4;
    private static final int LOOKUP_SUBSCRIPTIONS = 1 << 5;
    private static final int LOOKUP_MEMBERSHIPS = 1 << 6;
    private static final int LOOKUP_SHORTS_DATES = 1 << 7;
    private static final int LOOKUP_CATEGORIES = 1 << 8;
    private static final int LOOKUP_AI_LABELS = 1 << 9;

    /**
     * @param section the sidebar section of the groups built from the emission or null (e.g. search, a channel)
     */
    public static Observable<List<MediaGroup>> resolveGroups(Context context, Observable<List<MediaGroup>> groups, BrowseSection section) {
        if (groups == null) {
            return null;
        }

        return groups.concatMapEager(mediaGroups -> resolve(context, mediaGroups, section).map(unused -> mediaGroups),
                MAX_RESOLVING_EMISSIONS, 1);
    }

    /**
     * @param section the sidebar section of the group built from the emission or null (e.g. search, a channel)
     */
    public static Observable<MediaGroup> resolveGroup(Context context, Observable<MediaGroup> group, BrowseSection section) {
        if (group == null) {
            return null;
        }

        return group.concatMap(mediaGroup -> resolve(context, Collections.singletonList(mediaGroup), section).map(unused -> mediaGroup));
    }

    private static Observable<Boolean> resolve(Context context, List<MediaGroup> mediaGroups, BrowseSection section) {
        // No context before the app is initialized (GlobalPreferences)
        if (context == null || mediaGroups == null) {
            return Observable.just(true);
        }

        AiSListManager aiSListManager = AiSListManager.instance(context);
        CollaborationManager collaborationManager = CollaborationManager.instance(context);
        WatchLaterManager watchLaterManager = WatchLaterManager.instance(context);
        StreamedManager streamedManager = StreamedManager.instance(context);
        AiLabelManager aiLabelManager = AiLabelManager.instance(context);
        BlockedChannelManager blockedChannelManager = BlockedChannelManager.instance(context);
        // Blocked channels are hidden from every group
        boolean isBlockedChannelLookedUp = blockedChannelManager.isEnabled();
        Map<String, String> videoIdByKey = new LinkedHashMap<>();
        Set<String> authors = new LinkedHashSet<>();
        Set<String> streamedIds = new LinkedHashSet<>();
        Set<String> aiLabelIds = new LinkedHashSet<>();
        List<Video> blockedCandidates = new ArrayList<>();
        boolean isAiSListUsed = false;
        boolean isWatchLaterEnabled = false;

        for (MediaGroup mediaGroup : mediaGroups) {
            if (mediaGroup == null || mediaGroup.getMediaItems() == null) {
                continue;
            }

            // The sections VideoGroup finds for the group
            int aiSListSection = VideoGroup.getAiSListSection(mediaGroup.getType(), section, mediaGroup.getChannelId());
            int filterSectionId = VideoGroup.getFilterSectionId(section, aiSListSection);
            boolean isAiSListEnabled = aiSListManager.isSectionEnabled(aiSListSection);
            boolean isCollaborationEnabled = filterSectionId != -1 && collaborationManager.isEnabled(filterSectionId);
            isWatchLaterEnabled |= filterSectionId != -1 && watchLaterManager.isEnabled(filterSectionId);
            boolean isStreamedLookedUp = filterSectionId != -1 && streamedManager.isLookedUp(filterSectionId);
            // YouTube's label is the video's own: every video of the group is asked, not one per channel
            boolean isAiLabelLookedUp = aiSListManager.isLabelEnabled(aiSListSection);

            if (!isAiSListEnabled && !isCollaborationEnabled && !isStreamedLookedUp && !isBlockedChannelLookedUp && !isAiLabelLookedUp) {
                continue;
            }

            isAiSListUsed |= isAiSListEnabled;

            for (MediaItem item : mediaGroup.getMediaItems()) {
                // The card as the group sees it: the same channel name
                Video video = Video.from(item);

                // A channel card has no video to look up by: it uses the handles its name got on videos (see VideoGroup)
                if (video == null || video.videoId == null) {
                    continue;
                }

                // The name is looked up for the blocked channels too, AiSList left off: it neither marks nor hides then (see VideoGroup).
                // A collaboration's too when the card has its uploader's id: any of its channels may be the blocked one.
                boolean isBlockedCandidate = isBlockedChannelLookedUp
                        && (BlockedChannelManager.isCandidate(video) || BlockedChannelManager.isCollaborationCandidate(video));

                if (isBlockedCandidate) {
                    blockedCandidates.add(video);
                }

                if ((isAiSListEnabled && video.channelHandle == null) || isBlockedCandidate) {
                    String key = AiSListManager.getLookupKey(video);

                    if (key != null && !videoIdByKey.containsKey(key)) {
                        videoIdByKey.put(key, video.videoId);
                    }
                }

                String author = isCollaborationEnabled ? video.getAuthor() : null;

                if (CollaborationManager.isCandidate(author)) {
                    authors.add(author);
                }

                if (isStreamedLookedUp && StreamedManager.isCandidate(video)) {
                    streamedIds.add(video.videoId);
                }

                if (isAiLabelLookedUp && AiLabelManager.isCandidate(video)) {
                    aiLabelIds.add(video.videoId);
                }
            }
        }

        Observable<Boolean> shortsDates = ShortsDateManager.instance(context).resolve(mediaGroups);
        Observable<Boolean> streamed = streamedManager.resolve(streamedIds);
        Observable<Boolean> aiLabels = aiLabelManager.resolve(aiLabelIds);
        MembershipManager membershipManager = MembershipManager.instance(context);
        // Hidden members' videos appear when the account is a member (see MembersData.onMembershipsRead)
        Observable<Boolean> memberships = membershipManager.isNeededFor(mediaGroups) ? membershipManager.resolve() : Observable.just(true);
        Observable<Boolean> subscriptions = isSubscriptionsNeeded(context, section) ?
                SubscriptionsManager.instance(context).resolve() : Observable.just(true);

        if (!isAiSListUsed && authors.isEmpty() && !isWatchLaterEnabled && blockedCandidates.isEmpty()) {
            return Observable.zip(shortsDates, streamed, aiLabels, memberships, subscriptions,
                    (dates, streams, labels, members, subscribed) -> true);
        }

        return Observable.zip(
                // Known handles are checked against the lists too, e.g. at the first start
                isAiSListUsed ? aiSListManager.awaitLists() : Observable.just(true),
                // The cards that might be of a blocked channel are told once the ids of their names are known
                aiSListManager.resolveHandles(videoIdByKey).concatMap(handles -> blockedChannelManager.resolve(blockedCandidates)),
                collaborationManager.resolve(authors),
                isWatchLaterEnabled ? watchLaterManager.resolve() : Observable.just(true),
                shortsDates,
                streamed,
                aiLabels,
                memberships,
                subscriptions,
                (lists, handles, collaborations, watchLater, dates, streams, labels, members, subscribed) -> true)
                // Show the videos rather than nothing
                .onErrorReturn(error -> {
                    Log.e(TAG, "Can't resolve the hidden videos: %s", error.getMessage());
                    return true;
                });
    }

    /**
     * The lookups the filters of now need for the group's videos (see resolve), LOOKUP_* bits. A group made before a filter was turned
     * on didn't have its videos looked up for it: they are when the filters are applied again (see resolveShown).
     */
    public static int getLookups(Context context, VideoGroup group) {
        int aiSListSection = group.getAiSListSection();
        int filterSectionId = group.getFilterSectionId();
        int lookups = 0;

        if (AiSListManager.instance(context).isSectionEnabled(aiSListSection)) {
            lookups |= LOOKUP_AISLIST;
        }

        if (filterSectionId != -1 && CollaborationManager.instance(context).isEnabled(filterSectionId)) {
            lookups |= LOOKUP_COLLABORATIONS;
        }

        if (filterSectionId != -1 && WatchLaterManager.instance(context).isEnabled(filterSectionId)) {
            lookups |= LOOKUP_WATCH_LATER;
        }

        if (filterSectionId != -1 && StreamedManager.instance(context).isLookedUp(filterSectionId)) {
            lookups |= LOOKUP_STREAMED;
        }

        if (AiSListManager.instance(context).isLabelEnabled(aiSListSection)) {
            lookups |= LOOKUP_AI_LABELS;
        }

        if (BlockedChannelManager.instance(context).isEnabled()) {
            lookups |= LOOKUP_BLOCKED_CHANNELS;
        }

        if (isSubscriptionsNeeded(context, group.getSection())) {
            lookups |= LOOKUP_SUBSCRIPTIONS;
        }

        if (MembersData.instance(context).getMode() == MembersData.MODE_HIDE) {
            lookups |= LOOKUP_MEMBERSHIPS;
        }

        if (MainUIData.instance(context).isShortsDateEnabled()) {
            lookups |= LOOKUP_SHORTS_DATES;
        }

        if (VideoCategoryManager.instance(context).isGroupEnabled(group.getType())) {
            lookups |= LOOKUP_CATEGORIES;
        }

        return lookups;
    }

    /**
     * Looks up what the filters need for the cards shown of groups already made, as the pages they came in are (see resolve and
     * VideoCategoryManager.resolveGroups): e.g. after a filter that needs a lookup was turned on (see getLookups), or after hidden
     * cards showed again. A hidden card is looked up when it shows. The ones known already aren't asked again.
     * Completes on the main thread once they're known, also when a lookup fails.
     */
    public static Completable resolveShown(Context context, List<VideoGroup> groups) {
        // By the sidebar section of the groups (null: e.g. search, a channel), as they're resolved when they're made
        Map<BrowseSection, List<MediaGroup>> bySection = new IdentityHashMap<>();

        for (VideoGroup group : groups) {
            List<MediaGroup> mediaGroups = bySection.get(group.getSection());

            if (mediaGroups == null) {
                mediaGroups = new ArrayList<>();
                bySection.put(group.getSection(), mediaGroups);
            }

            mediaGroups.add(new ShownGroup(group));
        }

        List<Completable> lookups = new ArrayList<>();

        for (Map.Entry<BrowseSection, List<MediaGroup>> entry : bySection.entrySet()) {
            lookups.add(resolveGroups(context, VideoCategoryManager.instance(context).resolveGroups(Observable.just(entry.getValue())),
                    entry.getKey()).ignoreElements());
        }

        return Completable.merge(lookups)
                // Started off the main thread, as the lookups of a load are
                .subscribeOn(Schedulers.io())
                // Applied with what's known
                .onErrorComplete()
                .observeOn(AndroidSchedulers.mainThread());
    }

    /**
     * The cards shown of a group already made, as the page they came in (see resolveShown)
     */
    private static class ShownGroup implements MediaGroup {
        private final MediaGroup mPage;
        private final List<MediaItem> mItems = new ArrayList<>();
        private final int mType;

        ShownGroup(VideoGroup group) {
            mPage = group.getMediaGroup();
            mType = mPage != null ? mPage.getType() : group.getType();

            for (Video video : group.getVideos()) {
                if (video.mediaItem != null) {
                    mItems.add(video.mediaItem);
                }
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
            return mPage != null ? mPage.getTitle() : null;
        }

        @Override
        public String getChannelId() {
            return mPage != null ? mPage.getChannelId() : null;
        }

        @Override
        public String getParams() {
            return mPage != null ? mPage.getParams() : null;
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
            return mPage != null ? mPage.getChannelUrl() : null;
        }

        @Override
        public boolean isEmpty() {
            return mItems.isEmpty();
        }

        @Override
        public int getTopic() {
            return mPage != null ? mPage.getTopic() : TOPIC_NONE;
        }

        @Override
        public boolean isChannelRow() {
            return mPage != null && mPage.isChannelRow();
        }

        @Override
        public boolean isSearchTopicRow() {
            return mPage != null && mPage.isSearchTopicRow();
        }

        @Override
        public int getRowKind() {
            return mPage != null ? mPage.getRowKind() : ROW_KIND_NONE;
        }

        @Override
        public int getFilteredVideoCount() {
            return 0;
        }
    }

    /**
     * The section hides the subscribed channels, or the channels of the subscription groups: a card with the name alone is of a group's
     * channel by the id of the subscribed channel of the name (see ChannelGroupServiceWrapper.containsChannel)
     */
    private static boolean isSubscriptionsNeeded(Context context, BrowseSection section) {
        if (section == null) {
            return false;
        }

        ChannelGroupFilterData data = ChannelGroupFilterData.instance(context);
        int sectionId = section.getId();

        return data.isSubscribedHidden(sectionId) || data.isHidden(sectionId)
                || (sectionId == MediaGroup.TYPE_HOME && data.isHidden(ChannelGroupFilterData.AREA_HOME_SUBSCRIPTIONS_ROW));
    }
}
