package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;

import androidx.annotation.Nullable;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.HomeLoads;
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
import io.reactivex.disposables.CompositeDisposable;
import io.reactivex.schedulers.Schedulers;

/**
 * Holds each emission until what hides its videos after a lookup is known, e.g. Watch later, in the sections it applies
 * to. The groups are then built without those videos (see VideoGroup), so a video they hide never appears first and vanishes after.
 * The categories of Home are held the same way (see VideoCategoryManager).<br/>
 * What AiSList needs is held for too, the channel handles and the videos YouTube labels as made with AI (no card tells it, see
 * AiLabelManager), and so are the collaborations (see CollaborationManager), but {@value AiSListLookups#MAX_HOLD_MS} ms at most: then the
 * emission comes out with what's known, and the rest is applied to its cards as it's found (see AiSListLookups). Until then a video they
 * hide may be shown, and goes after.<br/>
 * The dates of shorts are held too (see ShortsDateManager): the card never gets its date after it's shown, and Hide old videos reads it.
 * So are the live streams that ended in History (see StreamedManager): its cards come without the date that tells them.
 * So are the channels of the cards that have their name alone, everywhere, while a channel is blocked with its id (see
 * BlockedChannelManager): whatever they take, also when AiSList needs the same names, so a blocked channel's video never appears.<br/>
 * So are the cards with a members' video while Member videos hides them, until the account's memberships are read (see MembershipManager).<br/>
 * So are the cards of a section that hides the subscribed channels or the channels of the subscription groups, until the subscriptions
 * are known (see SubscriptionsManager): a card with the name alone is told by them.<br/>
 * Once what's hidden is known, the cards left are held for their titles with the Unlocalized video titles option, but
 * {@value UnlocalizedTitleManager#MAX_HOLD_MS} ms at most: the titles left change after (see UnlocalizedTitleManager). Not for a page
 * that's only read, e.g. by a search: most of its cards never show. Nor for rows that are filled first (see TitleHold).<br/>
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
    private static final int LOOKUP_TITLES = 1 << 10;

    /**
     * What's still looked up for an emission that came out goes on till it's known (see AiSListLookups)
     * @param section the sidebar section of the groups built from the emission or null (e.g. search, a channel)
     */
    public static Observable<List<MediaGroup>> resolveGroups(Context context, Observable<List<MediaGroup>> groups, BrowseSection section) {
        return resolveGroups(context, groups, section, null);
    }

    /**
     * @param section the sidebar section of the groups built from the emission or null (e.g. search, a channel)
     * @param lateLookups what's still looked up for the emissions that came out (see AiSListLookups), to be cleared once their cards
     *                    are gone (e.g. another search): not while they're shown, nothing would look them up again. Null when it isn't.
     */
    public static Observable<List<MediaGroup>> resolveGroups(Context context, Observable<List<MediaGroup>> groups, BrowseSection section,
                                                             @Nullable CompositeDisposable lateLookups) {
        return resolveGroups(context, groups, section, lateLookups, null, true);
    }

    /**
     * As {@link #resolveGroups(Context, Observable, BrowseSection, CompositeDisposable)}, but the groups aren't held for the titles of
     * their cards: they're filled before they're shown (see TitleHold), or not shown (e.g. read for the first video of a playlist)
     * @param homeLoad the load of Home the emissions are of, to time how long they're held for each lookup, null when they're of another
     *                 section
     */
    public static Observable<List<MediaGroup>> resolveGroupsWithoutTitles(Context context, Observable<List<MediaGroup>> groups,
                                                                          BrowseSection section, @Nullable CompositeDisposable lateLookups,
                                                                          @Nullable HomeLoads.Recorder homeLoad) {
        return resolveGroups(context, groups, section, lateLookups, homeLoad, false);
    }

    private static Observable<List<MediaGroup>> resolveGroups(Context context, Observable<List<MediaGroup>> groups, BrowseSection section,
                                                              @Nullable CompositeDisposable lateLookups,
                                                              @Nullable HomeLoads.Recorder homeLoad, boolean isHeldForTitles) {
        if (groups == null) {
            return null;
        }

        return groups.concatMapEager(mediaGroups -> resolve(context, mediaGroups, section, lateLookups, homeLoad, isHeldForTitles)
                        .map(unused -> mediaGroups),
                MAX_RESOLVING_EMISSIONS, 1);
    }

    /**
     * What's still looked up for an emission that came out goes on till it's known (see AiSListLookups)
     * @param section the sidebar section of the group built from the emission or null (e.g. search, a channel)
     */
    public static Observable<MediaGroup> resolveGroup(Context context, Observable<MediaGroup> group, BrowseSection section) {
        return resolveGroup(context, group, section, null);
    }

    /**
     * @param section the sidebar section of the group built from the emission or null (e.g. search, a channel)
     * @param lateLookups as in {@link #resolveGroups(Context, Observable, BrowseSection, CompositeDisposable)}
     */
    public static Observable<MediaGroup> resolveGroup(Context context, Observable<MediaGroup> group, BrowseSection section,
                                                      @Nullable CompositeDisposable lateLookups) {
        return resolveGroup(context, group, section, lateLookups, true);
    }

    /**
     * As {@link #resolveGroup(Context, Observable, BrowseSection, CompositeDisposable)}, but the group isn't held for the titles of its
     * cards: it fills a row before it's shown (see TitleHold), or it's read for something else than its cards (e.g. by a search)
     */
    public static Observable<MediaGroup> resolveGroupWithoutTitles(Context context, Observable<MediaGroup> group, BrowseSection section,
                                                                   @Nullable CompositeDisposable lateLookups) {
        return resolveGroup(context, group, section, lateLookups, false);
    }

    private static Observable<MediaGroup> resolveGroup(Context context, Observable<MediaGroup> group, BrowseSection section,
                                                       @Nullable CompositeDisposable lateLookups, boolean isHeldForTitles) {
        if (group == null) {
            return null;
        }

        return group.concatMap(mediaGroup -> resolve(context, Collections.singletonList(mediaGroup), section, lateLookups, null,
                isHeldForTitles).map(unused -> mediaGroup));
    }

    /**
     * How many times what was looked up late was applied to the cards shown (see VideoGroup.refilterIfMissed)
     */
    public static int getLateApplyCount() {
        return AiSListLookups.getApplyCount();
    }

    private static Observable<Boolean> resolve(Context context, List<MediaGroup> mediaGroups, BrowseSection section,
                                               @Nullable CompositeDisposable lateLookups, @Nullable HomeLoads.Recorder homeLoad,
                                               boolean isHeldForTitles) {
        // No context before the app is initialized (GlobalPreferences)
        if (context == null || mediaGroups == null) {
            return Observable.just(true);
        }

        Observable<Boolean> hidden = resolveHidden(context, mediaGroups, section, lateLookups, homeLoad);
        UnlocalizedTitleManager titleManager = UnlocalizedTitleManager.instance(context);

        if (!isHeldForTitles || !titleManager.isEnabled()) {
            return hidden;
        }

        // After what's hidden is known: each title takes a request, and a page may have no card to show at all (see HiddenPageSkipper)
        return hidden.concatMap(known -> titleManager.resolve(createGroups(mediaGroups, section), lateLookups));
    }

    /**
     * The groups as they'll be made, to tell the cards they'll show
     */
    static List<VideoGroup> createGroups(List<MediaGroup> mediaGroups, BrowseSection section) {
        List<VideoGroup> result = new ArrayList<>();

        for (MediaGroup mediaGroup : mediaGroups) {
            if (mediaGroup != null) {
                result.add(VideoGroup.from(mediaGroup, section));
            }
        }

        return result;
    }

    private static Observable<Boolean> resolveHidden(Context context, List<MediaGroup> mediaGroups, BrowseSection section,
                                                     @Nullable CompositeDisposable lateLookups, @Nullable HomeLoads.Recorder homeLoad) {
        AiSListManager aiSListManager = AiSListManager.instance(context);
        CollaborationManager collaborationManager = CollaborationManager.instance(context);
        WatchLaterManager watchLaterManager = WatchLaterManager.instance(context);
        StreamedManager streamedManager = StreamedManager.instance(context);
        BlockedChannelManager blockedChannelManager = BlockedChannelManager.instance(context);
        // Blocked channels are hidden from every group
        boolean isBlockedChannelLookedUp = blockedChannelManager.isEnabled();
        // The channel names to look up (see AiSListManager.getLookupKey) -> a video of the channel: the ones the blocked channels need,
        // and the ones AiSList alone does
        Map<String, String> blockedNames = new LinkedHashMap<>();
        Map<String, String> aiSListNames = new LinkedHashMap<>();
        // The channel names that might be a collaboration's -> a video of theirs, null for none
        Map<String, String> authors = new LinkedHashMap<>();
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
                    Map<String, String> names = isBlockedCandidate ? blockedNames : aiSListNames;

                    if (key != null && !names.containsKey(key)) {
                        names.put(key, video.videoId);
                    }
                }

                String author = isCollaborationEnabled ? video.getAuthor() : null;

                if (CollaborationManager.isCandidate(author) && authors.get(author) == null) {
                    // A playlist's card has its first video: it may be another channel's. A mix's too: "Tool and more" has one of Tool's.
                    // TV search gives mixes as lockups, which aren't of the playlists' type.
                    boolean isMix = video.playlistId != null && video.isMix();
                    authors.put(author, VideoGroup.isHideableCard(video) && !isMix ? video.videoId : null);
                }

                if (isStreamedLookedUp && StreamedManager.isCandidate(video)) {
                    streamedIds.add(video.videoId);
                }

                if (isAiLabelLookedUp && AiLabelManager.isCandidate(video)) {
                    aiLabelIds.add(video.videoId);
                }
            }
        }

        // Each is timed for the load of Home the page is of, if it's of one
        Observable<Boolean> shortsDates = HomeLoads.track(homeLoad, mediaGroups, HomeLoads.WAIT_SHORTS_DATES,
                ShortsDateManager.instance(context).resolve(mediaGroups));
        Observable<Boolean> streamed = HomeLoads.track(homeLoad, mediaGroups, HomeLoads.WAIT_STREAMED, streamedManager.resolve(streamedIds));
        MembershipManager membershipManager = MembershipManager.instance(context);
        // Hidden members' videos appear when the account is a member (see MembersData.onMembershipsRead)
        Observable<Boolean> memberships = membershipManager.isNeededFor(mediaGroups) ?
                HomeLoads.track(homeLoad, mediaGroups, HomeLoads.WAIT_MEMBERSHIPS, membershipManager.resolve()) : Observable.just(true);
        Observable<Boolean> subscriptions = isSubscriptionsNeeded(context, section) ?
                HomeLoads.track(homeLoad, mediaGroups, HomeLoads.WAIT_SUBSCRIPTIONS, SubscriptionsManager.instance(context).resolve()) :
                Observable.just(true);

        // A name both need is held for
        aiSListNames.keySet().removeAll(blockedNames.keySet());

        if (!blockedNames.isEmpty() && !aiSListNames.isEmpty()) {
            // Looked up one after the other, but with the user's Data API key they're asked together
            Map<String, String> names = new LinkedHashMap<>(blockedNames);
            names.putAll(aiSListNames);
            aiSListManager.startBatchLookup(names);
        }

        Observable<Boolean> blockedHandles = aiSListManager.resolveHandles(blockedNames);
        AiSListLookups aiSListLookups = new AiSListLookups(context, isAiSListUsed, aiSListNames, aiLabelIds, authors, lateLookups);
        aiSListLookups.timeFor(homeLoad, mediaGroups);
        // Not longer than AiSListLookups.MAX_HOLD_MS. The names the page is held for come first.
        Observable<Boolean> aiSList = aiSListLookups.hold(blockedHandles);

        if (!isAiSListUsed && authors.isEmpty() && !isWatchLaterEnabled && blockedCandidates.isEmpty()) {
            return Observable.zip(shortsDates, streamed, aiSList, memberships, subscriptions,
                    (dates, streams, ai, members, subscribed) -> true)
                    .doOnNext(known -> aiSListLookups.onPageOut())
                    .doOnDispose(aiSListLookups::onLoadDisposed);
        }

        return Observable.zip(
                aiSList,
                // The cards that might be of a blocked channel are told once the ids of their names are known
                HomeLoads.track(homeLoad, mediaGroups, HomeLoads.WAIT_BLOCKED_CHANNELS,
                        blockedHandles.concatMap(handles -> blockedChannelManager.resolve(blockedCandidates))),
                isWatchLaterEnabled ? HomeLoads.track(homeLoad, mediaGroups, HomeLoads.WAIT_WATCH_LATER, watchLaterManager.resolve()) :
                        Observable.just(true),
                shortsDates,
                streamed,
                memberships,
                subscriptions,
                (ai, handles, watchLater, dates, streams, members, subscribed) -> true)
                .doOnNext(known -> aiSListLookups.onPageOut())
                .doOnDispose(aiSListLookups::onLoadDisposed)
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

        // Of the cards themselves, not of a filter
        if (UnlocalizedTitleManager.instance(context).isEnabled()) {
            lookups |= LOOKUP_TITLES;
        }

        return lookups;
    }

    /**
     * Looks up what the filters need for the cards shown of groups already made, as the pages they came in are (see resolve and
     * VideoCategoryManager.resolveGroups): e.g. after a filter that needs a lookup was turned on (see getLookups), or after hidden
     * cards showed again. A hidden card is looked up when it shows. The ones known already aren't asked again.
     * Completes on the main thread once they're known, also when a lookup fails. As for a page, what's still looked up after the
     * longest wait is applied to the cards as it's found (see AiSListLookups). Not their titles (see UnlocalizedTitleManager.findShown).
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
            lookups.add(resolveGroupsWithoutTitles(context,
                    VideoCategoryManager.instance(context).resolveGroups(Observable.just(entry.getValue())), entry.getKey(), null, null)
                    .ignoreElements());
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
