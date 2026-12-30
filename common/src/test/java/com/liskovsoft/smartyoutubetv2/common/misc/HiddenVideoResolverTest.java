package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;
import android.os.Looper;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SimpleMediaItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.prefs.AiSListFilterData;
import com.liskovsoft.smartyoutubetv2.common.prefs.BlockedChannelData;
import com.liskovsoft.smartyoutubetv2.common.prefs.ChannelGroupFilterData;
import com.liskovsoft.smartyoutubetv2.common.prefs.CollaborationsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.MembersData;
import com.liskovsoft.smartyoutubetv2.common.prefs.WatchLaterData;
import com.liskovsoft.smartyoutubetv2.common.prefs.SectionFilterData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import io.reactivex.Observable;
import io.reactivex.disposables.CompositeDisposable;
import io.reactivex.disposables.Disposable;
import io.reactivex.observers.TestObserver;
import io.reactivex.schedulers.TestScheduler;
import io.reactivex.subjects.PublishSubject;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class HiddenVideoResolverTest {
    private static final String COLLABORATION = "Sidemen and Jesser";
    private static final String DUO = "Dan and Phil"; // one channel
    private static final String AI_CHANNEL = "Slop Studio";
    private static final String AI_HANDLE = "@SlopStudio";
    private static final String HUMAN_CHANNEL = "Real Person";
    private static final String HUMAN_HANDLE = "@RealPerson";
    private static final String AI_COLLABORATION = HUMAN_CHANNEL + " and " + AI_CHANNEL; // the AI channel is the guest
    private static final String NEWS = "News";
    private static final String NEWS_ID = "UCnews";
    private static final Map<String, List<String>> SEARCH_RESULTS = new HashMap<>();
    private static final Map<String, Map<String, String>> HANDLES = new HashMap<>(); // video id -> its owners' handles -> their channel ids

    static {
        SEARCH_RESULTS.put(COLLABORATION, Arrays.asList("Sidemen", "Jesser"));
        SEARCH_RESULTS.put("Sidemen", Arrays.asList("Sidemen", "MoreSidemen"));
        SEARCH_RESULTS.put("Jesser", Arrays.asList("Jesser", "Team Jesser"));
        SEARCH_RESULTS.put(DUO, Collections.singletonList(DUO));
        HANDLES.put("ai", Collections.singletonMap(AI_HANDLE, "UCai"));
        HANDLES.put("ai2", Collections.singletonMap(AI_HANDLE, "UCai"));
        HANDLES.put("human", Collections.singletonMap(HUMAN_HANDLE, "UChuman"));
        Map<String, String> collaborators = new LinkedHashMap<>(); // the uploader first
        collaborators.put(HUMAN_HANDLE, "UChuman");
        collaborators.put(AI_HANDLE, "UCai");
        HANDLES.put("aicollab", collaborators);
        HANDLES.put("news", Collections.singletonMap("@News", NEWS_ID));
        HANDLES.put("renamed", Collections.singletonMap("@News", NEWS_ID)); // the channel is now "News Daily"
        HANDLES.put("fake", Collections.singletonMap("@FakeNews", "UCfake")); // another channel named "News"
    }

    private final Context mContext = RuntimeEnvironment.getApplication();
    private final List<String> mSearches = new ArrayList<>();
    private final List<String> mHandleLookups = new ArrayList<>();
    private int mWatchLaterLoads;
    private CollaborationsData mCollaborationsData;
    private WatchLaterData mWatchLaterData;
    private AiSListFilterData mAiSListData;
    private boolean mIsNetworkDown;
    private List<String> mMemberships = Collections.singletonList("UCmember");
    private PublishSubject<List<String>> mPendingMemberships; // the next reads end when the test says
    private int mMembershipReads;
    private PublishSubject<Map<String, String>> mPendingSubscriptions; // the next reads end when the test says
    private int mSubscriptionReads;
    // Times the longest wait of AiSList and the collaborations, and the answers that come after it (see AiSListLookups)
    private final TestScheduler mScheduler = new TestScheduler();
    private final Map<String, PublishSubject<Map<String, String>>> mPendingHandles = new LinkedHashMap<>(); // end when the test says
    private final Map<String, PublishSubject<List<String>>> mPendingSearches = new LinkedHashMap<>(); // end when the test says
    private final List<VideoGroup> mShownGroups = new ArrayList<>(); // on the screens
    private int mApplies; // of the filters, to the cards shown

    @Before
    public void setUp() {
        GlobalPreferences.instance(mContext);
        mCollaborationsData = CollaborationsData.instance(mContext);
        setMode(mCollaborationsData, CollaborationsData.MODE_SHOW);
        CollaborationManager.instance(mContext).resetForTesting(this::search);

        mWatchLaterData = WatchLaterData.instance(mContext);
        setMode(mWatchLaterData, WatchLaterData.MODE_SHOW);
        WatchLaterManager.instance(mContext).resetForTesting(this::loadWatchLater, () -> "one@example.com");

        mAiSListData = AiSListFilterData.instance(mContext);
        disableAiSList();
        // Toggling the mark mode also clears the channels collected for Blocked AI Channels
        mAiSListData.setMarkMode(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.MARK_MODE_ALL);
        mAiSListData.setMarkMode(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.MARK_MODE_OFF);
        AiSListManager aiSListManager = AiSListManager.instance(mContext);
        aiSListManager.setListsForTesting(new HashSet<>(Collections.singletonList(AI_HANDLE.toLowerCase())), Collections.emptySet());
        aiSListManager.setHandleLookupForTesting(this::lookupHandle);
        BlockedChannelData.instance(mContext).clear();
        BlockedChannelManager.instance(mContext).resetForTesting(this::lookupHandle);
        MembersData.clearForTesting(mContext);
        MembershipManager.instance(mContext).resetForTesting(this::readMemberships, () -> "one@example.com");
        SubscriptionsManager.instance(mContext).resetForTesting(this::readSubscriptions, () -> "one@example.com");
        AiLabelManager.instance(mContext).resetForTesting(videoIds -> Observable.just(Collections.emptyMap()));
        AiSListLookups.resetForTesting(mScheduler);
        ShownVideoFilter.setApplier(kept -> {
            mApplies++;

            for (VideoGroup group : mShownGroups) {
                group.refilter(kept);
            }

            return new ArrayList<>(mShownGroups);
        });
    }

    @After
    public void tearDown() {
        mCollaborationsData.setMode(CollaborationsData.MODE_SHOW);
        mWatchLaterData.setMode(WatchLaterData.MODE_SHOW);
        disableAiSList();
        mAiSListData.setMarkMode(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.MARK_MODE_OFF);
        BlockedChannelData.instance(mContext).clear();
        MembersData.clearForTesting(mContext);
        ChannelGroupFilterData channelGroups = ChannelGroupFilterData.instance(mContext);

        for (int area = 0; area <= ChannelGroupFilterData.AREA_HOME_SUBSCRIPTIONS_ROW; area++) {
            channelGroups.setHidden(area, false);
            channelGroups.setSubscribedHidden(area, false);
        }

        ShownVideoFilter.setApplier(null);
        AiSListLookups.resetForTesting(null);
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    /**
     * A card with the name alone is told by the subscriptions: they're read first
     */
    @Test
    public void subscribedChannelNeverAppears() {
        ChannelGroupFilterData.instance(mContext).setSubscribedHidden(MediaGroup.TYPE_HOME, true);
        PublishSubject<Map<String, String>> subscriptions = PublishSubject.create();
        mPendingSubscriptions = subscriptions;
        BrowseSection home = createSection(MediaGroup.TYPE_HOME);
        List<MediaGroup> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createRow(createVideo("fexl", "Fexl"), createVideo("human", HUMAN_CHANNEL))),
                home).subscribe(shown::add);

        assertTrue(shown.isEmpty());

        subscriptions.onNext(Collections.singletonMap("UCfexl", "Fexl"));
        subscriptions.onComplete();

        assertEquals(1, shown.size());
        VideoGroup group = VideoGroup.from(shown.get(0), home);
        assertEquals(1, group.getSize());
        assertEquals("human", group.get(0).videoId);
    }

    /**
     * A channel of a group may be there under another name (see ChannelGroupServiceWrapper.containsChannel): the subscriptions tell it.
     * The Subscriptions row added to Home is in Home.
     */
    @Test
    public void groupChannelsWaitForTheSubscriptions() {
        ChannelGroupFilterData.instance(mContext).setHidden(ChannelGroupFilterData.AREA_HOME_SUBSCRIPTIONS_ROW, true);
        List<MediaGroup> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createRow(createVideo("human", HUMAN_CHANNEL))),
                createSection(MediaGroup.TYPE_HOME)).subscribe(shown::add);

        assertEquals(1, shown.size());
        assertEquals(1, mSubscriptionReads);
    }

    @Test
    public void nothingWaitsForTheSubscriptionsWhereNoChannelIsHidden() {
        mPendingSubscriptions = PublishSubject.create();
        List<MediaGroup> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createRow(createVideo("human", HUMAN_CHANNEL))),
                createSection(MediaGroup.TYPE_HOME)).subscribe(shown::add);
        ChannelGroupFilterData.instance(mContext).setSubscribedHidden(MediaGroup.TYPE_HOME, true);
        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createRow(createVideo("human", HUMAN_CHANNEL))),
                createSection(MediaGroup.TYPE_GAMING)).subscribe(shown::add);
        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createRow(createVideo("human", HUMAN_CHANNEL))), null).subscribe(shown::add);

        assertEquals(3, shown.size());
        assertEquals(0, mSubscriptionReads);
    }

    /**
     * The account is a member of a channel: the members' video of the first group with one appears, once that's known
     */
    @Test
    public void membersVideoWaitsForTheMemberships() {
        PublishSubject<List<String>> memberships = PublishSubject.create();
        mPendingMemberships = memberships;
        BrowseSection home = createSection(MediaGroup.TYPE_HOME);
        List<MediaGroup> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createRow(createMembersVideo("members1"), createVideo("human", HUMAN_CHANNEL))),
                home).subscribe(shown::add);

        assertTrue(shown.isEmpty());

        memberships.onNext(mMemberships);
        memberships.onComplete();

        assertEquals(1, shown.size());
        VideoGroup group = VideoGroup.from(shown.get(0), home);
        assertEquals(2, group.getSize());
        assertEquals("members1", group.get(0).videoId);
    }

    @Test
    public void membersVideoStaysHiddenForNotAMember() {
        mMemberships = Collections.emptyList();
        BrowseSection home = createSection(MediaGroup.TYPE_HOME);
        List<MediaGroup> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createRow(createMembersVideo("members1"), createVideo("human", HUMAN_CHANNEL))),
                home).subscribe(shown::add);

        assertEquals(1, mMembershipReads);
        VideoGroup group = VideoGroup.from(shown.get(0), home);
        assertEquals(1, group.getSize());
        assertEquals("human", group.get(0).videoId);
    }

    /**
     * Nothing to wait for without a members' video
     */
    @Test
    public void otherVideosDontWaitForTheMemberships() {
        mPendingMemberships = PublishSubject.create();
        BrowseSection home = createSection(MediaGroup.TYPE_HOME);
        List<MediaGroup> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createRow(createVideo("human", HUMAN_CHANNEL))), home).subscribe(shown::add);

        assertEquals(1, shown.size());
        assertEquals(0, mMembershipReads);
    }

    /**
     * Also when the other lookups are needed (here the collaborations)
     */
    @Test
    public void membersVideoWaitsAlongTheOtherLookups() {
        setMode(mCollaborationsData, CollaborationsData.MODE_HIDE);
        PublishSubject<List<String>> memberships = PublishSubject.create();
        mPendingMemberships = memberships;
        BrowseSection home = createSection(MediaGroup.TYPE_HOME);
        List<MediaGroup> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createRow(createMembersVideo("members1"), createVideo("collab", COLLABORATION))),
                home).subscribe(shown::add);

        // The names were searched: held for the memberships alone
        assertTrue(mSearches.contains(COLLABORATION));
        assertTrue(shown.isEmpty());

        memberships.onNext(mMemberships);
        memberships.onComplete();

        VideoGroup group = VideoGroup.from(shown.get(0), home);
        assertEquals(1, group.getSize());
        assertEquals("members1", group.get(0).videoId);
    }

    @Test
    public void collaborationNeverAppears() {
        PublishSubject<List<String>> firstSearch = PublishSubject.create(); // ends when the test says
        CollaborationManager.instance(mContext).resetForTesting(query -> COLLABORATION.equals(query) ? firstSearch : search(query));
        setMode(mCollaborationsData, CollaborationsData.MODE_HIDE);
        BrowseSection home = createSection(MediaGroup.TYPE_HOME);
        List<MediaGroup> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createRow(createVideo("collab", COLLABORATION), createVideo("solo", "Sidemen"))), home)
                .subscribe(shown::add);

        // Held while the names are searched
        assertTrue(shown.isEmpty());

        firstSearch.onNext(SEARCH_RESULTS.get(COLLABORATION));
        firstSearch.onComplete();

        assertEquals(1, shown.size());
        VideoGroup group = VideoGroup.from(shown.get(0), home);
        assertEquals(1, group.getSize());
        assertEquals("solo", group.get(0).videoId);
    }

    @Test
    public void collaborationIsMarkedWhenShown() {
        setMode(mCollaborationsData, CollaborationsData.MODE_MARK);
        BrowseSection home = createSection(MediaGroup.TYPE_HOME);
        List<MediaGroup> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createRow(createVideo("collab", COLLABORATION), createVideo("duo", DUO))), home)
                .subscribe(shown::add);

        VideoGroup group = VideoGroup.from(shown.get(0), home);
        assertEquals(2, group.getSize());
        assertTrue(group.get(0).isCollaboration);
        assertFalse(group.get(1).isCollaboration);
    }

    /**
     * One request about the card's video in place of the searches for its names
     */
    @Test
    public void collaborationIsToldByItsUploader() {
        List<String> asked = askUploaders("Sidemen");
        setMode(mCollaborationsData, CollaborationsData.MODE_HIDE);
        BrowseSection home = createSection(MediaGroup.TYPE_HOME);
        List<MediaGroup> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createRow(createVideo("collab", COLLABORATION),
                createVideo("more", "Sidemen and 2 more"), createVideo("collab2", COLLABORATION), createVideo("solo", "Sidemen"))), home)
                .subscribe(shown::add);

        VideoGroup group = VideoGroup.from(shown.get(0), home);
        assertEquals(1, group.getSize());
        assertEquals("solo", group.get(0).videoId);
        assertEquals(Arrays.asList("collab", "more"), asked);
        assertTrue(mSearches.isEmpty());
    }

    /**
     * A playlist's card has its first video, maybe another channel's: the uploader of that one says nothing of the card's name
     */
    @Test
    public void playlistsVideoIsNotAskedForItsUploader() {
        List<String> asked = askUploaders("Sidemen");
        setMode(mCollaborationsData, CollaborationsData.MODE_MARK);
        Video playlist = createVideo("first", COLLABORATION);
        playlist.itemType = MediaItem.TYPE_PLAYLIST;
        Video duoPlaylist = createVideo("first2", DUO);
        duoPlaylist.itemType = MediaItem.TYPE_PLAYLIST;

        // The playlist first: the video's card of the same name is still asked with its own
        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createRow(playlist, createVideo("collab", COLLABORATION), duoPlaylist)),
                createSection(MediaGroup.TYPE_HOME)).subscribe();

        assertEquals(Collections.singletonList("collab"), asked);
        assertEquals(Arrays.asList(DUO, "Dan", "Phil"), mSearches);
        assertEquals(Boolean.TRUE, CollaborationManager.instance(mContext).getCachedResult(COLLABORATION));
        assertEquals(Boolean.FALSE, CollaborationManager.instance(mContext).getCachedResult(DUO));
    }

    @Test
    public void watchLaterVideoNeverAppears() {
        PublishSubject<List<String>> load = PublishSubject.create(); // ends when the test says
        WatchLaterManager.instance(mContext).resetForTesting(() -> load, () -> "one@example.com");
        setMode(mWatchLaterData, WatchLaterData.MODE_HIDE);
        BrowseSection home = createSection(MediaGroup.TYPE_HOME);
        List<MediaGroup> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createRow(createVideo("later", HUMAN_CHANNEL), createVideo("fresh", HUMAN_CHANNEL))), home)
                .subscribe(shown::add);

        // Held while Watch later is read
        assertTrue(shown.isEmpty());

        load.onNext(Collections.singletonList("later"));
        load.onComplete();

        assertEquals(1, shown.size());
        VideoGroup group = VideoGroup.from(shown.get(0), home);
        assertEquals(1, group.getSize());
        assertEquals("fresh", group.get(0).videoId);
    }

    @Test
    public void watchLaterVideoIsMarkedWhenShown() {
        setMode(mWatchLaterData, WatchLaterData.MODE_MARK);
        BrowseSection home = createSection(MediaGroup.TYPE_HOME);
        List<MediaGroup> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createRow(createVideo("later", HUMAN_CHANNEL), createVideo("fresh", HUMAN_CHANNEL))), home)
                .subscribe(shown::add);

        VideoGroup group = VideoGroup.from(shown.get(0), home);
        assertEquals(2, group.getSize());
        assertTrue(group.get(0).isInWatchLater);
        assertFalse(group.get(1).isInWatchLater);
    }

    @Test
    public void listedChannelNeverAppears() {
        PublishSubject<Map<String, String>> aiLookup = PublishSubject.create();
        AiSListManager.instance(mContext).setHandleLookupForTesting(videoId -> "ai".equals(videoId) ? aiLookup : lookupHandle(videoId));
        mAiSListData.setHideEnabled(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.SECTION_HOME, true);
        BrowseSection home = createSection(MediaGroup.TYPE_HOME);
        List<MediaGroup> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createRow(createVideo("ai", AI_CHANNEL), createVideo("human", HUMAN_CHANNEL))), home)
                .subscribe(shown::add);

        // Held while the handles are looked up
        assertTrue(shown.isEmpty());

        aiLookup.onNext(HANDLES.get("ai"));
        aiLookup.onComplete();

        assertEquals(1, shown.size());
        VideoGroup group = VideoGroup.from(shown.get(0), home);
        assertEquals(1, group.getSize());
        assertEquals("human", group.get(0).videoId);
    }

    @Test
    public void listedChannelNeverAppearsInSuggestions() {
        PublishSubject<Map<String, String>> aiLookup = PublishSubject.create();
        AiSListManager.instance(mContext).setHandleLookupForTesting(videoId -> "ai".equals(videoId) ? aiLookup : lookupHandle(videoId));
        mAiSListData.setHideEnabled(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.SECTION_SUGGESTIONS, true);
        MediaGroup suggestions = new TestMediaGroup(MediaGroup.TYPE_SUGGESTIONS, createVideo("ai", AI_CHANNEL), createVideo("human", HUMAN_CHANNEL));
        List<List<MediaGroup>> shown = new ArrayList<>();

        // The player's rows have no sidebar section (see SuggestionsController)
        HiddenVideoResolver.resolveGroups(mContext, Observable.just(Collections.singletonList(suggestions)), null).subscribe(shown::add);

        assertTrue(shown.isEmpty());

        aiLookup.onNext(HANDLES.get("ai"));
        aiLookup.onComplete();

        VideoGroup group = VideoGroup.from(shown.get(0).get(0));
        assertEquals(1, group.getSize());
        assertEquals("human", group.get(0).videoId);
    }

    @Test
    public void eachChannelIsLookedUpOnce() {
        mAiSListData.setHideEnabled(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.SECTION_HOME, true);
        setMode(mCollaborationsData, CollaborationsData.MODE_HIDE);
        BrowseSection home = createSection(MediaGroup.TYPE_HOME);
        MediaGroup row = createRow(createVideo("ai", AI_CHANNEL), createVideo("ai2", AI_CHANNEL), createVideo("human", HUMAN_CHANNEL));

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(row), home).subscribe();
        HiddenVideoResolver.resolveGroup(mContext, Observable.just(row), home).subscribe();

        // One lookup per channel name, not per card, and none the second time
        assertEquals(Arrays.asList("ai", "human"), mHandleLookups);
        // Channels without "and" are never searched
        assertTrue(mSearches.isEmpty());
    }

    @Test
    public void failedLookupsShowTheGroup() {
        mIsNetworkDown = true;
        mAiSListData.setHideEnabled(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.SECTION_HOME, true);
        setMode(mCollaborationsData, CollaborationsData.MODE_HIDE);
        setMode(mWatchLaterData, WatchLaterData.MODE_HIDE);
        BrowseSection home = createSection(MediaGroup.TYPE_HOME);
        List<MediaGroup> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createRow(createVideo("ai", AI_CHANNEL), createVideo("collab", COLLABORATION),
                createVideo("later", HUMAN_CHANNEL))), home)
                .subscribe(shown::add);

        assertEquals(1, shown.size());
        assertEquals(3, VideoGroup.from(shown.get(0), home).getSize());
    }

    @Test
    public void groupIsNotHeldWhereNothingApplies() {
        MediaGroup row = createRow(createVideo("ai", AI_CHANNEL), createVideo("collab", COLLABORATION));
        List<MediaGroup> shown = new ArrayList<>();

        // Both are off
        HiddenVideoResolver.resolveGroup(mContext, Observable.just(row), createSection(MediaGroup.TYPE_HOME)).subscribe(shown::add);

        // Not picked there: collaborations and Watch later only in Home, AiSList only in Search
        setMode(mCollaborationsData, CollaborationsData.MODE_HIDE);
        setMode(mWatchLaterData, WatchLaterData.MODE_HIDE);
        mAiSListData.setHideEnabled(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.SECTION_SEARCH, true);
        HiddenVideoResolver.resolveGroup(mContext, Observable.just(row), createSection(MediaGroup.TYPE_GAMING)).subscribe(shown::add);

        // No sidebar section, and neither search nor a channel page
        HiddenVideoResolver.resolveGroup(mContext, Observable.just(row), null).subscribe(shown::add);

        assertEquals(3, shown.size());
        assertTrue(mSearches.isEmpty());
        assertTrue(mHandleLookups.isEmpty());
        assertEquals(0, mWatchLaterLoads);
    }

    @Test
    public void rowsKeepTheirOrder() {
        PublishSubject<List<String>> firstSearch = PublishSubject.create();
        CollaborationManager.instance(mContext).resetForTesting(query -> COLLABORATION.equals(query) ? firstSearch : search(query));
        setMode(mCollaborationsData, CollaborationsData.MODE_HIDE);
        List<MediaGroup> first = Collections.singletonList(createRow(createVideo("collab", COLLABORATION)));
        List<MediaGroup> second = Collections.singletonList(createRow(createVideo("solo", "Sidemen")));
        List<List<MediaGroup>> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroups(mContext, Observable.just(first, second), createSection(MediaGroup.TYPE_HOME)).subscribe(shown::add);

        // The second needs nothing but waits for the first
        assertTrue(shown.isEmpty());

        firstSearch.onNext(SEARCH_RESULTS.get(COLLABORATION));
        firstSearch.onComplete();

        assertEquals(Arrays.asList(first, second), shown);
    }

    @Test
    public void nextRowsAreLookedUpWhileTheOnesBeforeAreHeld() {
        PublishSubject<Map<String, String>> aiLookup = PublishSubject.create(); // ends when the test says
        AiSListManager.instance(mContext).setHandleLookupForTesting(videoId -> "ai".equals(videoId) ? aiLookup : lookupHandle(videoId));
        mAiSListData.setHideEnabled(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.SECTION_HOME, true);
        List<MediaGroup> first = Collections.singletonList(createRow(createVideo("ai", AI_CHANNEL)));
        List<MediaGroup> second = Collections.singletonList(createRow(createVideo("human", HUMAN_CHANNEL)));
        List<MediaGroup> third = Collections.singletonList(createRow(createVideo("solo", "Sidemen")));
        List<List<MediaGroup>> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroups(mContext, Observable.just(first, second, third), createSection(MediaGroup.TYPE_HOME))
                .subscribe(shown::add);

        // The second is looked up meanwhile, the third waits for a place
        assertTrue(shown.isEmpty());
        assertTrue(mHandleLookups.contains("human"));
        assertFalse(mHandleLookups.contains("solo"));

        aiLookup.onNext(HANDLES.get("ai"));
        aiLookup.onComplete();

        // In their order, without the listed channel
        assertEquals(3, shown.size());
        assertEquals(0, VideoGroup.from(shown.get(0).get(0), createSection(MediaGroup.TYPE_HOME)).getSize());
        assertEquals(Arrays.asList(second, third), shown.subList(1, 3));
    }

    /**
     * Search and channel pages have no sidebar section: they're picked in the setting as their own sections
     */
    @Test
    public void collaborationIsMarkedInSearchAndOnChannelPages() {
        setMode(mCollaborationsData, CollaborationsData.MODE_MARK);
        List<List<MediaGroup>> shown = new ArrayList<>();
        MediaGroup search = createGroup(MediaGroup.TYPE_SEARCH, null, createVideo("collab", COLLABORATION), createVideo("duo", DUO));
        MediaGroup channel = createGroup(MediaGroup.TYPE_CHANNEL, "UCsidemen", createVideo("collab", COLLABORATION));

        HiddenVideoResolver.resolveGroups(mContext, Observable.just(Arrays.asList(search, channel)), null).subscribe(shown::add);

        VideoGroup searchGroup = VideoGroup.from(shown.get(0).get(0));
        assertEquals(2, searchGroup.getSize());
        assertTrue(searchGroup.get(0).isCollaboration);
        assertFalse(searchGroup.get(1).isCollaboration);
        assertTrue(VideoGroup.from(shown.get(0).get(1)).get(0).isCollaboration);
    }

    @Test
    public void collaborationNeverAppearsOnChannelPage() {
        setMode(mCollaborationsData, CollaborationsData.MODE_HIDE);
        List<MediaGroup> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createGroup(MediaGroup.TYPE_CHANNEL_UPLOADS, "UCsidemen",
                createVideo("collab", COLLABORATION), createVideo("solo", "Sidemen"))), null).subscribe(shown::add);

        VideoGroup group = VideoGroup.from(shown.get(0));
        assertEquals(1, group.getSize());
        assertEquals("solo", group.get(0).videoId);
    }

    @Test
    public void searchAndChannelPagesFollowTheirSwitches() {
        setMode(mCollaborationsData, CollaborationsData.MODE_MARK);
        mCollaborationsData.setMode(MediaGroup.TYPE_SEARCH, CollaborationsData.MODE_SHOW);
        mCollaborationsData.setMode(MediaGroup.TYPE_CHANNEL, CollaborationsData.MODE_SHOW);
        List<MediaGroup> shown = new ArrayList<>();

        try {
            HiddenVideoResolver.resolveGroup(mContext, Observable.just(createGroup(MediaGroup.TYPE_SEARCH, null, createVideo("collab", COLLABORATION))), null)
                    .subscribe(shown::add);
            HiddenVideoResolver.resolveGroup(mContext, Observable.just(createGroup(MediaGroup.TYPE_CHANNEL, "UCsidemen", createVideo("collab", COLLABORATION))), null)
                    .subscribe(shown::add);

            assertTrue(mSearches.isEmpty());
            assertFalse(VideoGroup.from(shown.get(0)).get(0).isCollaboration);
            assertFalse(VideoGroup.from(shown.get(1)).get(0).isCollaboration);
        } finally {
            mCollaborationsData.setMode(MediaGroup.TYPE_SEARCH, CollaborationsData.MODE_MARK);
            mCollaborationsData.setMode(MediaGroup.TYPE_CHANNEL, CollaborationsData.MODE_MARK);
        }
    }

    /**
     * A playlist page opens like a channel page: it's not a section of the setting
     */
    @Test
    public void playlistPagesAreNotChannelPages() {
        setMode(mCollaborationsData, CollaborationsData.MODE_HIDE);
        setMode(mWatchLaterData, WatchLaterData.MODE_HIDE);
        List<MediaGroup> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createGroup(MediaGroup.TYPE_CHANNEL_UPLOADS, "VLPLxxxx",
                createVideo("collab", COLLABORATION), createVideo("later", HUMAN_CHANNEL))), null).subscribe(shown::add);

        assertTrue(mSearches.isEmpty());
        assertEquals(0, mWatchLaterLoads);
        assertEquals(2, VideoGroup.from(shown.get(0)).getSize());
    }

    /**
     * The player's suggestions are a section of the settings of their own: looked up and hidden there. Not the videos of the playlist
     * playing (e.g. its playlist, its mix), left alone as on a playlist page.
     */
    @Test
    public void suggestionsAreLookedUpAndHidden() {
        setMode(mCollaborationsData, CollaborationsData.MODE_HIDE);
        setMode(mWatchLaterData, WatchLaterData.MODE_HIDE);
        Video collabInPlaylist = createVideo("collab2", COLLABORATION);
        collabInPlaylist.playlistId = "PLplaying";
        Video laterInPlaylist = createVideo("later", HUMAN_CHANNEL);
        laterInPlaylist.playlistId = "PLplaying";
        List<MediaGroup> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createGroup(MediaGroup.TYPE_SUGGESTIONS, null,
                createVideo("collab", COLLABORATION), createVideo("later", HUMAN_CHANNEL), createVideo("fresh", HUMAN_CHANNEL))), null)
                .subscribe(shown::add);
        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createGroup(MediaGroup.TYPE_SUGGESTIONS, null,
                collabInPlaylist, laterInPlaylist)), null).subscribe(shown::add);

        assertTrue(mSearches.contains(COLLABORATION));
        assertEquals(1, mWatchLaterLoads);
        VideoGroup suggestions = VideoGroup.from(shown.get(0));
        assertEquals(1, suggestions.getSize());
        assertEquals("fresh", suggestions.get(0).videoId);
        VideoGroup playlist = VideoGroup.from(shown.get(1));
        assertEquals(2, playlist.getSize());
        assertFalse(playlist.get(0).isCollaboration);
        assertFalse(playlist.get(1).isInWatchLater);
    }

    /**
     * Watch later edited while the player's suggestions are shown: their cards follow it when the filters are applied again
     * (see VideoGroup.refilter), not the videos of the playlist playing
     */
    @Test
    public void suggestionsFollowWatchLaterEdits() {
        setMode(mWatchLaterData, WatchLaterData.MODE_MARK);
        Video inPlaylist = createVideo("fresh2", HUMAN_CHANNEL);
        inPlaylist.playlistId = "PLplaying";
        VideoGroup suggestions = VideoGroup.from(createGroup(MediaGroup.TYPE_SUGGESTIONS, null, createVideo("fresh", HUMAN_CHANNEL),
                inPlaylist));
        Video fresh = suggestions.get(0);
        Video playing = suggestions.get(1);

        // The list is read, then both are added to it in the app
        WatchLaterManager.instance(mContext).resolve().subscribe();
        WatchLaterManager.onPlaylistEdited(mContext, WatchLaterManager.WATCH_LATER_PLAYLIST_ID, fresh, true);
        WatchLaterManager.onPlaylistEdited(mContext, WatchLaterManager.WATCH_LATER_PLAYLIST_ID, playing, true);

        Set<Video> changed = suggestions.refilter(null);

        assertTrue(changed.contains(fresh));
        assertTrue(fresh.isInWatchLater);
        assertFalse(changed.contains(playing));
        assertFalse(playing.isInWatchLater);

        setMode(mWatchLaterData, WatchLaterData.MODE_HIDE);
        suggestions.refilter(null);

        assertEquals(Collections.singletonList(playing), suggestions.getVideos());
    }

    /**
     * Issue #123: a video in Watch later has its label in the player's suggestions too, unless they're left out of the setting
     */
    @Test
    public void watchLaterVideoIsMarkedInSuggestions() {
        setMode(mWatchLaterData, WatchLaterData.MODE_MARK);
        List<MediaGroup> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createGroup(MediaGroup.TYPE_SUGGESTIONS, null,
                createVideo("later", HUMAN_CHANNEL), createVideo("fresh", HUMAN_CHANNEL))), null).subscribe(shown::add);

        VideoGroup group = VideoGroup.from(shown.get(0));
        assertTrue(group.get(0).isInWatchLater);
        assertFalse(group.get(1).isInWatchLater);

        mWatchLaterData.setMode(MediaGroup.TYPE_SUGGESTIONS, WatchLaterData.MODE_SHOW);

        try {
            VideoGroup leftOut = VideoGroup.from(shown.get(0));
            assertEquals(2, leftOut.getSize());
            assertFalse(leftOut.get(0).isInWatchLater);
        } finally {
            mWatchLaterData.setMode(MediaGroup.TYPE_SUGGESTIONS, WatchLaterData.MODE_MARK);
        }
    }

    @Test
    public void watchLaterVideoIsMarkedInSearch() {
        setMode(mWatchLaterData, WatchLaterData.MODE_MARK);
        List<MediaGroup> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createGroup(MediaGroup.TYPE_SEARCH, null,
                createVideo("later", HUMAN_CHANNEL), createVideo("fresh", HUMAN_CHANNEL))), null).subscribe(shown::add);

        VideoGroup group = VideoGroup.from(shown.get(0));
        assertTrue(group.get(0).isInWatchLater);
        assertFalse(group.get(1).isInWatchLater);
    }

    /**
     * A collaboration's owner links to no channel: each of its channels counts, the guest too
     */
    @Test
    public void collaborationWithListedGuestNeverAppears() {
        mAiSListData.setHideEnabled(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.SECTION_HOME, true);
        BrowseSection home = createSection(MediaGroup.TYPE_HOME);
        Video collaboration = createVideo("aicollab", AI_COLLABORATION);
        collaboration.channelId = "UChuman"; // the card has the uploader's
        List<MediaGroup> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createRow(collaboration, createVideo("human", HUMAN_CHANNEL))), home)
                .subscribe(shown::add);

        VideoGroup group = VideoGroup.from(shown.get(0), home);
        assertEquals(1, group.getSize());
        assertEquals("human", group.get(0).videoId);

        // Blocked AI Channels opens the guest, not the uploader of the card
        Video blocked = AiSListManager.instance(mContext).getBlockedChannels().get(0);
        assertEquals(AI_HANDLE, blocked.channelHandle);
        assertEquals("UCai", blocked.channelId);
        assertEquals(AI_HANDLE, blocked.title);
    }

    @Test
    public void collaborationWithListedGuestIsMarkedInSearch() {
        mAiSListData.setHideEnabled(AiSListFilterData.LIST_WARNLIST, AiSListFilterData.SECTION_SEARCH, true);
        mAiSListData.setMarkMode(AiSListFilterData.LIST_WARNLIST, AiSListFilterData.MARK_MODE_ALL);
        AiSListManager.instance(mContext).setListsForTesting(Collections.emptySet(), new HashSet<>(Collections.singletonList(AI_HANDLE.toLowerCase())));
        List<MediaGroup> shown = new ArrayList<>();

        try {
            HiddenVideoResolver.resolveGroup(mContext, Observable.just(createGroup(MediaGroup.TYPE_SEARCH, null,
                    createVideo("aicollab", AI_COLLABORATION), createVideo("human", HUMAN_CHANNEL))), null).subscribe(shown::add);

            VideoGroup group = VideoGroup.from(shown.get(0));
            assertEquals(2, group.getSize());
            assertEquals(AiSListFilterData.LIST_WARNLIST, group.get(0).aiMarkList);
            assertEquals(AI_HANDLE, group.get(0).channelHandle);
            assertEquals(-1, group.get(1).aiMarkList);
        } finally {
            mAiSListData.setMarkMode(AiSListFilterData.LIST_WARNLIST, AiSListFilterData.MARK_MODE_OFF);
        }
    }

    /**
     * A channel card has no video to look its handle up by, but its name was seen on a video
     */
    @Test
    public void channelCardIsMarkedByTheHandleOfItsName() {
        mAiSListData.setHideEnabled(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.SECTION_HOME, true);
        BrowseSection home = createSection(MediaGroup.TYPE_HOME);
        Video channel = new Video();
        channel.channelId = "UCai";
        channel.title = AI_CHANNEL;
        List<MediaGroup> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createRow(createVideo("ai", AI_CHANNEL), channel)), home).subscribe(shown::add);

        // The video is hidden, the channel only marked, though the list hides there
        mAiSListData.setMarkMode(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.MARK_MODE_MARK_ONLY_SECTIONS);

        try {
            VideoGroup group = VideoGroup.from(shown.get(0), home);
            assertEquals(1, group.getSize());
            assertEquals("UCai", group.get(0).channelId);
            assertEquals(AiSListFilterData.LIST_BLOCKLIST, group.get(0).aiMarkList);
            assertEquals(Collections.singletonList("ai"), mHandleLookups);
        } finally {
            mAiSListData.setMarkMode(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.MARK_MODE_OFF);
        }
    }

    /**
     * A Home card has the channel name alone: its id is found as AiSList finds the handle, the lists left off
     */
    @Test
    public void renamedBlockedChannelNeverAppears() {
        BlockedChannelData.instance(mContext).addChannel(NEWS_ID, NEWS);
        BrowseSection home = createSection(MediaGroup.TYPE_HOME);
        List<MediaGroup> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createRow(createVideo("renamed", "News Daily"),
                createVideo("human", HUMAN_CHANNEL))), home).subscribe(shown::add);

        VideoGroup group = VideoGroup.from(shown.get(0), home);
        assertEquals(1, group.getSize());
        assertEquals("human", group.get(0).videoId);
    }

    /**
     * Each card of the blocked name is told by its video
     */
    @Test
    public void otherChannelOfBlockedNameAppears() {
        BlockedChannelData.instance(mContext).addChannel(NEWS_ID, NEWS);
        BrowseSection home = createSection(MediaGroup.TYPE_HOME);
        List<MediaGroup> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createRow(createVideo("fake", NEWS), createVideo("news", NEWS))), home)
                .subscribe(shown::add);

        VideoGroup group = VideoGroup.from(shown.get(0), home);
        assertEquals(1, group.getSize());
        assertEquals("fake", group.get(0).videoId);
    }

    @Test
    public void cardOfBlockedNameIsHeldWhileItsVideoIsLookedUp() {
        PublishSubject<Map<String, String>> fakeLookup = PublishSubject.create();
        BlockedChannelManager.instance(mContext).resetForTesting(videoId -> "fake".equals(videoId) ? fakeLookup : lookupHandle(videoId));
        BlockedChannelData.instance(mContext).addChannel(NEWS_ID, NEWS);
        BrowseSection home = createSection(MediaGroup.TYPE_HOME);
        List<MediaGroup> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createRow(createVideo("fake", NEWS))), home).subscribe(shown::add);

        assertTrue(shown.isEmpty());

        fakeLookup.onNext(HANDLES.get("fake"));
        fakeLookup.onComplete();

        assertEquals(1, shown.size());
        assertEquals(1, VideoGroup.from(shown.get(0), home).getSize());
    }

    /**
     * As before the ids
     */
    @Test
    public void blockedNameIsHiddenWhenTheLookupFails() {
        BlockedChannelData.instance(mContext).addChannel(NEWS_ID, NEWS);
        mIsNetworkDown = true;
        BrowseSection home = createSection(MediaGroup.TYPE_HOME);
        List<MediaGroup> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createRow(createVideo("fake", NEWS), createVideo("human", HUMAN_CHANNEL))), home)
                .subscribe(shown::add);

        VideoGroup group = VideoGroup.from(shown.get(0), home);
        assertEquals(1, group.getSize());
        assertEquals("human", group.get(0).videoId);
    }

    /**
     * The names are looked up for a blocked channel: AiSList, being off, neither marks nor hides the listed channel
     */
    @Test
    public void aiSListOffNeitherMarksNorHides() {
        BlockedChannelData.instance(mContext).addChannel(NEWS_ID, NEWS);
        BrowseSection home = createSection(MediaGroup.TYPE_HOME);
        List<MediaGroup> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createRow(createVideo("ai", AI_CHANNEL), createVideo("human", HUMAN_CHANNEL))), home)
                .subscribe(shown::add);

        assertEquals(Arrays.asList("ai", "human"), mHandleLookups);
        VideoGroup group = VideoGroup.from(shown.get(0), home);
        assertEquals(2, group.getSize());
        assertEquals(-1, group.get(0).aiMarkList);
    }

    /**
     * Matched by the name whatever the id
     */
    @Test
    public void nothingIsLookedUpForChannelsBlockedByName() {
        BlockedChannelData.instance(mContext).addChannel(null, NEWS);
        BrowseSection home = createSection(MediaGroup.TYPE_HOME);
        List<MediaGroup> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createRow(createVideo("fake", NEWS), createVideo("human", HUMAN_CHANNEL))), home)
                .subscribe(shown::add);

        assertTrue(mHandleLookups.isEmpty());
        VideoGroup group = VideoGroup.from(shown.get(0), home);
        assertEquals(1, group.getSize());
        assertEquals("human", group.get(0).videoId);
    }

    /**
     * As a page of search results: it comes out with the last answer, not at the end of the longest wait
     */
    @Test
    public void pageComesOutOnceAllIsKnown() {
        markInSearch();
        setPendingHandles("ai", "human");
        List<MediaGroup> shown = new ArrayList<>();

        resolveSearch(null, createVideo("ai", AI_CHANNEL), createVideo("human", HUMAN_CHANNEL)).subscribe(shown::add);

        mScheduler.advanceTimeBy(2, TimeUnit.SECONDS);
        answer("ai");
        assertTrue(shown.isEmpty());

        answer("human");
        assertEquals(1, shown.size());
        VideoGroup group = show(shown.get(0));
        assertEquals(AiSListFilterData.LIST_BLOCKLIST, group.get(0).aiMarkList);
        assertEquals(-1, group.get(1).aiMarkList);

        // Nothing is left for after the wait
        mScheduler.advanceTimeBy(1, TimeUnit.MINUTES);
        assertEquals(1, shown.size());
        assertEquals(0, mApplies);
        assertEquals(Arrays.asList("ai", "human"), mHandleLookups);
    }

    /**
     * Nothing came: the page is shown without a mark, and its cards get theirs
     */
    @Test
    public void pageWithNothingKnownIsShownAfterTheLongestWait() {
        markInSearch();
        setPendingHandles("ai", "human");
        List<MediaGroup> shown = new ArrayList<>();

        resolveSearch(null, createVideo("ai", AI_CHANNEL), createVideo("human", HUMAN_CHANNEL)).subscribe(shown::add);

        mScheduler.advanceTimeBy(AiSListLookups.MAX_HOLD_MS - 1, TimeUnit.MILLISECONDS);
        assertTrue(shown.isEmpty());

        mScheduler.advanceTimeBy(1, TimeUnit.MILLISECONDS);
        assertEquals(1, shown.size());
        VideoGroup group = show(shown.get(0));
        assertEquals(2, group.getSize());
        assertEquals(-1, group.get(0).aiMarkList);

        answer("ai");
        advanceToApply();

        assertEquals(1, shown.size());
        assertEquals(2, group.getSize());
        assertEquals(AiSListFilterData.LIST_BLOCKLIST, group.get(0).aiMarkList);
        assertEquals(-1, group.get(1).aiMarkList);
    }

    /**
     * The end of the wait doesn't drop the names not asked yet (a few are at a time), nor asks the others again
     */
    @Test
    public void namesLeftAreLookedUpAfterThePageIsShown() {
        markInSearch();
        setPendingHandles("v1", "v2", "v3", "v4", "v5", "v6", "ai");
        List<MediaGroup> shown = new ArrayList<>();

        resolveSearch(null, createVideo("v1", "One"), createVideo("v2", "Two"), createVideo("v3", "Three"), createVideo("v4", "Four"),
                createVideo("v5", "Five"), createVideo("v6", "Six"), createVideo("ai", AI_CHANNEL)).subscribe(shown::add);

        answer("v1");
        assertEquals(Arrays.asList("v1", "v2", "v3", "v4", "v5"), mHandleLookups);

        advanceToTheEndOfTheWait();
        VideoGroup group = show(shown.get(0));
        assertEquals(7, group.getSize());
        assertEquals(5, mHandleLookups.size());

        answer("v2");
        answer("v3");
        assertEquals(Arrays.asList("v1", "v2", "v3", "v4", "v5", "v6", "ai"), mHandleLookups);

        answer("ai");
        advanceToApply();
        assertEquals(AiSListFilterData.LIST_BLOCKLIST, group.get(6).aiMarkList);
    }

    /**
     * Each time goes over every card of every screen
     */
    @Test
    public void answersAreAppliedTogether() {
        markInSearch();
        setPendingHandles("ai", "aicollab", "human");
        List<MediaGroup> shown = new ArrayList<>();

        resolveSearch(null, createVideo("ai", AI_CHANNEL), createVideo("aicollab", AI_COLLABORATION), createVideo("human", HUMAN_CHANNEL))
                .subscribe(shown::add);
        advanceToTheEndOfTheWait();
        VideoGroup group = show(shown.get(0));

        // On no list: the cards stay as they are
        answer("human");
        advanceToApply();
        assertEquals(0, mApplies);

        answer("ai");
        answer("aicollab");
        assertEquals(0, mApplies);

        advanceToApply();
        assertEquals(1, mApplies);
        assertEquals(AiSListFilterData.LIST_BLOCKLIST, group.get(0).aiMarkList);
        assertEquals(AiSListFilterData.LIST_BLOCKLIST, group.get(1).aiMarkList);

        mScheduler.advanceTimeBy(1, TimeUnit.MINUTES);
        assertEquals(1, mApplies);
    }

    /**
     * Where the list hides, its video goes from the page shown, and the others stay
     */
    @Test
    public void listedVideoFoundLateGoes() {
        mAiSListData.setHideEnabled(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.SECTION_HOME, true);
        setPendingHandles("ai");
        BrowseSection home = createSection(MediaGroup.TYPE_HOME);
        List<MediaGroup> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createRow(createVideo("human", HUMAN_CHANNEL), createVideo("ai", AI_CHANNEL),
                createVideo("human2", HUMAN_CHANNEL))), home).subscribe(shown::add);
        advanceToTheEndOfTheWait();
        VideoGroup group = VideoGroup.from(shown.get(0), home);
        mShownGroups.add(group);
        assertEquals(3, group.getSize());

        answer("ai");
        advanceToApply();

        assertEquals(2, group.getSize());
        assertEquals("human", group.get(0).videoId);
        assertEquals("human2", group.get(1).videoId);
        assertTrue(group.hasHiddenVideos());
        // As one hidden before it was shown
        assertEquals(1, AiSListManager.instance(mContext).getBlockedChannels().size());
    }

    @Test
    public void failedLateLookupLeavesItsVideo() {
        mAiSListData.setHideEnabled(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.SECTION_SEARCH, true);
        setPendingHandles("ai", "human");
        List<MediaGroup> shown = new ArrayList<>();

        resolveSearch(null, createVideo("ai", AI_CHANNEL), createVideo("human", HUMAN_CHANNEL)).subscribe(shown::add);
        advanceToTheEndOfTheWait();
        VideoGroup group = show(shown.get(0));

        mPendingHandles.get("ai").onError(new IllegalStateException("No network"));
        answer("human");
        advanceToApply();

        assertEquals(2, group.getSize());
        assertEquals(-1, group.get(0).aiMarkList);
    }

    /**
     * Left before it came out: as ever, the names not asked yet aren't
     */
    @Test
    public void pageLeftDuringTheWaitIsNotLookedUpAnyMore() {
        markInSearch();
        setPendingHandles("v1", "v2", "v3", "v4", "ai");
        List<MediaGroup> shown = new ArrayList<>();
        Disposable search = resolveSearch(new CompositeDisposable(), createVideo("v1", "One"), createVideo("v2", "Two"),
                createVideo("v3", "Three"), createVideo("v4", "Four"), createVideo("ai", AI_CHANNEL)).subscribe(shown::add);

        mScheduler.advanceTimeBy(2, TimeUnit.SECONDS);
        search.dispose();
        answer("v1");
        mScheduler.advanceTimeBy(1, TimeUnit.MINUTES);

        assertTrue(shown.isEmpty());
        assertEquals(Arrays.asList("v1", "v2", "v3", "v4"), mHandleLookups);
        assertEquals(0, mApplies);
    }

    /**
     * Another search, or the screen left: the rest of the page shown isn't looked up, and what comes still isn't applied
     */
    @Test
    public void pageGoneAfterItWasShownIsNotLookedUpAnyMore() {
        markInSearch();
        setPendingHandles("ai", "v2", "v3", "v4", "human");
        CompositeDisposable lateLookups = new CompositeDisposable();
        List<MediaGroup> shown = new ArrayList<>();

        resolveSearch(lateLookups, createVideo("ai", AI_CHANNEL), createVideo("v2", "Two"), createVideo("v3", "Three"),
                createVideo("v4", "Four"), createVideo("human", HUMAN_CHANNEL)).subscribe(shown::add);
        advanceToTheEndOfTheWait();
        VideoGroup group = show(shown.get(0));

        lateLookups.clear();
        answer("ai");
        mScheduler.advanceTimeBy(1, TimeUnit.MINUTES);

        assertEquals(Arrays.asList("ai", "v2", "v3", "v4"), mHandleLookups);
        assertEquals(0, mApplies);
        assertEquals(-1, group.get(0).aiMarkList);

        // The next search has the queue
        resolveSearch(lateLookups, createVideo("v2", "Two"), createVideo("ai2", AI_CHANNEL)).subscribe(shown::add);
        advanceToTheEndOfTheWait();
        assertEquals(AiSListFilterData.LIST_BLOCKLIST, show(shown.get(1)).get(1).aiMarkList);
        answer("v2");
        advanceToApply();
        assertEquals(1, mApplies);
    }

    /**
     * An answer waits to be applied with the others while the page goes
     */
    @Test
    public void answerOfAPageGoneIsNotApplied() {
        markInSearch();
        setPendingHandles("ai", "human");
        CompositeDisposable lateLookups = new CompositeDisposable();

        resolveSearch(lateLookups, createVideo("ai", AI_CHANNEL), createVideo("human", HUMAN_CHANNEL)).subscribe();
        advanceToTheEndOfTheWait();
        answer("ai");
        lateLookups.clear();
        advanceToApply();

        assertEquals(0, mApplies);
    }

    /**
     * The rows of Home come out one after another from one load: the end of the load doesn't end the lookups of the ones shown
     */
    @Test
    public void lookupsLeftGoOnWhenTheLoadEnds() {
        markInSearch();
        setPendingHandles("ai");
        PublishSubject<MediaGroup> load = PublishSubject.create();
        List<MediaGroup> shown = new ArrayList<>();

        Disposable action = HiddenVideoResolver.resolveGroup(mContext, load, null).subscribe(shown::add);
        load.onNext(createGroup(MediaGroup.TYPE_SEARCH, null, createVideo("ai", AI_CHANNEL)));
        advanceToTheEndOfTheWait();
        VideoGroup group = show(shown.get(0));
        action.dispose();

        answer("ai");
        advanceToApply();
        assertEquals(AiSListFilterData.LIST_BLOCKLIST, group.get(0).aiMarkList);
    }

    /**
     * The pages shown are looked up one after another: together they'd crowd the requests of the page still held
     */
    @Test
    public void pagesShownShareTheRequests() {
        markInSearch();
        setPendingHandles("v1", "v2", "v3", "v4", "v5", "v6", "v7", "v8", "v9", "v10");

        resolveSearch(null, createVideo("v1", "One"), createVideo("v2", "Two"), createVideo("v3", "Three"), createVideo("v4", "Four"),
                createVideo("v5", "Five")).subscribe();
        resolveSearch(null, createVideo("v6", "Six"), createVideo("v7", "Seven"), createVideo("v8", "Eight"), createVideo("v9", "Nine"),
                createVideo("v10", "Ten")).subscribe();
        advanceToTheEndOfTheWait();
        assertEquals(8, mHandleLookups.size());

        // Of the second page: its next name waits for the first page
        answer("v6");
        assertEquals(8, mHandleLookups.size());

        answer("v1");
        assertEquals("v5", mHandleLookups.get(8));
        answer("v2");
        answer("v3");
        answer("v4");
        assertEquals(9, mHandleLookups.size());

        answer("v5");
        assertEquals("v10", mHandleLookups.get(9));
    }

    /**
     * A blocked channel's video never appears: its page is held for the names of the blocked channels whatever they take
     */
    @Test
    public void namesOfBlockedChannelsHoldThePagePastTheLongestWait() {
        BlockedChannelData.instance(mContext).addChannel(NEWS_ID, NEWS);
        mAiSListData.setHideEnabled(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.SECTION_HOME, true);
        setPendingHandles("renamed", "ai");
        Video ai = createVideo("ai", AI_CHANNEL);
        ai.channelId = "UCaislopstudio0000000000"; // its card has the id: AiSList alone needs its name
        BrowseSection home = createSection(MediaGroup.TYPE_HOME);
        List<MediaGroup> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createRow(createVideo("renamed", "News Daily"), ai,
                createVideo("human", HUMAN_CHANNEL))), home).subscribe(shown::add);

        advanceToTheEndOfTheWait();
        mScheduler.advanceTimeBy(1, TimeUnit.MINUTES);
        assertTrue(shown.isEmpty());

        // Not for AiSList's
        answer("renamed");
        assertEquals(1, shown.size());
        VideoGroup group = VideoGroup.from(shown.get(0), home);
        mShownGroups.add(group);
        assertEquals(2, group.getSize());
        assertEquals("ai", group.get(0).videoId);

        answer("ai");
        advanceToApply();
        assertEquals(1, group.getSize());
        assertEquals("human", group.get(0).videoId);
    }

    /**
     * YouTube's labels come all at once
     */
    @Test
    public void labelFoundLateIsApplied() {
        PublishSubject<Map<String, Boolean>> labels = PublishSubject.create();
        List<List<String>> asked = new ArrayList<>();
        AiLabelManager.instance(mContext).resetForTesting(videoIds -> {
            asked.add(videoIds);
            return labels;
        });
        mAiSListData.setHideEnabled(AiSListFilterData.LIST_YOUTUBE_LABEL, AiSListFilterData.SECTION_SEARCH, true);
        List<MediaGroup> shown = new ArrayList<>();

        resolveSearch(null, createVideo("labelled", HUMAN_CHANNEL), createVideo("human", HUMAN_CHANNEL)).subscribe(shown::add);
        advanceToTheEndOfTheWait();
        VideoGroup group = show(shown.get(0));
        assertEquals(2, group.getSize());

        labels.onNext(Collections.singletonMap("labelled", true));
        labels.onComplete();
        advanceToApply();

        assertEquals(1, group.getSize());
        assertEquals("human", group.get(0).videoId);
        // The end of the wait didn't ask them again
        assertEquals(Collections.singletonList(Arrays.asList("labelled", "human")), asked);
    }

    /**
     * YouTube refused the channel searches after 6-17 s each: Subscriptions had only its spinner 29 s after its load
     */
    @Test
    public void refusedCollaborationsDontHoldThePagePastTheLongestWait() {
        setPendingSearches(COLLABORATION, "Sidemen", "Jesser");
        setMode(mCollaborationsData, CollaborationsData.MODE_HIDE);
        List<MediaGroup> shown = new ArrayList<>();

        resolveSubscriptions(null, createVideo("collab", COLLABORATION), createVideo("solo", "Sidemen")).subscribe(shown::add);

        mScheduler.advanceTimeBy(AiSListLookups.MAX_HOLD_MS - 1, TimeUnit.MILLISECONDS);
        assertTrue(shown.isEmpty());
        mScheduler.advanceTimeBy(1, TimeUnit.MILLISECONDS);
        assertEquals(1, shown.size());
        VideoGroup group = showSubscriptions(shown.get(0));
        assertEquals(2, group.getSize());

        for (PublishSubject<List<String>> search : mPendingSearches.values()) {
            search.onError(new IllegalStateException("fromNullable result is null: HTTP 403 (www.youtube.com)"));
        }

        advanceToApply();
        assertEquals(2, group.getSize());

        // The next page isn't held at all: nothing is searched for a while
        mSearches.clear();
        shown.clear();
        resolveSubscriptions(null, createVideo("collab2", COLLABORATION), createVideo("duo", DUO)).subscribe(shown::add);
        assertEquals(1, shown.size());
        assertTrue(mSearches.isEmpty());
    }

    @Test
    public void collaborationFoundLateGoes() {
        setPendingSearches(COLLABORATION);
        setMode(mCollaborationsData, CollaborationsData.MODE_HIDE);
        List<MediaGroup> shown = new ArrayList<>();

        resolveSubscriptions(null, createVideo("collab", COLLABORATION), createVideo("solo", "Sidemen")).subscribe(shown::add);
        advanceToTheEndOfTheWait();
        VideoGroup group = showSubscriptions(shown.get(0));
        assertEquals(2, group.getSize());

        answerSearch(COLLABORATION);
        advanceToApply();

        assertEquals(1, group.getSize());
        assertEquals("solo", group.get(0).videoId);
        assertTrue(group.hasHiddenVideos());
        // The end of the wait didn't search for them again
        assertEquals(Arrays.asList(COLLABORATION, "Sidemen", "Jesser"), mSearches);
    }

    @Test
    public void collaborationFoundLateIsMarked() {
        setPendingSearches(COLLABORATION);
        setMode(mCollaborationsData, CollaborationsData.MODE_MARK);
        List<MediaGroup> shown = new ArrayList<>();

        resolveSubscriptions(null, createVideo("collab", COLLABORATION), createVideo("solo", "Sidemen")).subscribe(shown::add);
        advanceToTheEndOfTheWait();
        VideoGroup group = showSubscriptions(shown.get(0));
        assertFalse(group.get(0).isCollaboration);

        answerSearch(COLLABORATION);
        advanceToApply();

        assertEquals(2, group.getSize());
        assertTrue(group.get(0).isCollaboration);
        assertFalse(group.get(1).isCollaboration);
    }

    /**
     * The section was left after its page was shown: its names not searched yet aren't
     */
    @Test
    public void collaborationsOfAPageGoneAreNotSearchedAnyMore() {
        setPendingSearches(COLLABORATION, "Sidemen", "Jesser", DUO);
        setMode(mCollaborationsData, CollaborationsData.MODE_HIDE);
        CompositeDisposable lateLookups = new CompositeDisposable();

        resolveSubscriptions(lateLookups, createVideo("collab", COLLABORATION), createVideo("duo", DUO)).subscribe();
        advanceToTheEndOfTheWait();
        // "Dan" and "Phil" wait for their turn
        assertEquals(Arrays.asList(COLLABORATION, "Sidemen", "Jesser", DUO), mSearches);

        lateLookups.clear();
        answerSearch(COLLABORATION);
        advanceToApply();

        assertEquals(4, mSearches.size());
        assertEquals(0, mApplies);
    }

    /**
     * The first start: the lists are being downloaded
     */
    @Test
    public void listsDownloadedLateAreApplied() {
        markInSearch();
        AiSListManager manager = AiSListManager.instance(mContext);
        manager.setListsForTesting(Collections.emptySet(), Collections.emptySet());
        manager.setListsPendingForTesting();
        List<MediaGroup> shown = new ArrayList<>();

        resolveSearch(null, createVideo("ai", AI_CHANNEL)).subscribe(shown::add);
        assertTrue(shown.isEmpty());
        advanceToTheEndOfTheWait();
        VideoGroup group = show(shown.get(0));
        assertEquals(-1, group.get(0).aiMarkList);

        manager.setListsForTesting(new HashSet<>(Collections.singletonList(AI_HANDLE.toLowerCase())), Collections.emptySet());
        advanceToApply();
        assertEquals(AiSListFilterData.LIST_BLOCKLIST, group.get(0).aiMarkList);
    }

    /**
     * A row of Home is made, then held while the rows are filled (see GroupFiller): the last answers may be applied meanwhile
     */
    @Test
    public void groupShownAfterTheAnswersHasThem() {
        markInSearch();
        setPendingHandles("ai");
        List<MediaGroup> shown = new ArrayList<>();

        resolveSearch(null, createVideo("ai", AI_CHANNEL)).subscribe(shown::add);
        advanceToTheEndOfTheWait();
        VideoGroup group = VideoGroup.from(shown.get(0));
        group.refilterIfMissed();
        assertEquals(-1, group.get(0).aiMarkList);

        answer("ai");
        advanceToApply();
        assertEquals(-1, group.get(0).aiMarkList);

        group.refilterIfMissed();
        assertEquals(AiSListFilterData.LIST_BLOCKLIST, group.get(0).aiMarkList);
    }

    /**
     * The cards already shown when the list is turned on: they don't wait longer than a page does, and get all of it too
     */
    @Test
    public void shownCardsAreLookedUpToTheEnd() {
        VideoGroup group = show(createGroup(MediaGroup.TYPE_SEARCH, null, createVideo("ai", AI_CHANNEL), createVideo("human", HUMAN_CHANNEL)));
        // The group's cards are looked up by the items they came with
        assertEquals(2, group.getSize());
        markInSearch();
        setPendingHandles("ai", "human");

        TestObserver<Void> lookup = HiddenVideoResolver.resolveShown(mContext, Collections.singletonList(group)).test();
        await(() -> mHandleLookups.size() == 2);
        assertFalse(lookup.isTerminated());

        advanceToTheEndOfTheWait();
        await(lookup::isTerminated);
        lookup.assertComplete();
        ShownVideoFilter.apply(mContext);
        assertEquals(-1, group.get(0).aiMarkList);

        answer("ai");
        advanceToApply();
        assertEquals(AiSListFilterData.LIST_BLOCKLIST, group.get(0).aiMarkList);
    }

    /**
     * The blocklist marks in search, and hides nowhere
     */
    private void markInSearch() {
        mAiSListData.setHideEnabled(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.SECTION_SEARCH, true);
        mAiSListData.setMarkMode(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.MARK_MODE_ALL);
    }

    private Observable<MediaGroup> resolveSearch(CompositeDisposable lateLookups, Video... videos) {
        return HiddenVideoResolver.resolveGroup(mContext, Observable.just(createGroup(MediaGroup.TYPE_SEARCH, null, videos)), null, lateLookups);
    }

    private Observable<MediaGroup> resolveSubscriptions(CompositeDisposable lateLookups, Video... videos) {
        return HiddenVideoResolver.resolveGroup(mContext, Observable.just(createGroup(MediaGroup.TYPE_SUBSCRIPTIONS, null, videos)),
                createSection(MediaGroup.TYPE_SUBSCRIPTIONS), lateLookups);
    }

    private VideoGroup showSubscriptions(MediaGroup page) {
        VideoGroup group = VideoGroup.from(page, createSection(MediaGroup.TYPE_SUBSCRIPTIONS));
        mShownGroups.add(group);
        return group;
    }

    private VideoGroup show(MediaGroup page) {
        VideoGroup group = VideoGroup.from(page);
        mShownGroups.add(group);
        return group;
    }

    /**
     * The handles of these videos come when the test says
     */
    private void setPendingHandles(String... videoIds) {
        for (String videoId : videoIds) {
            mPendingHandles.put(videoId, PublishSubject.create());
        }
    }

    private void answer(String videoId) {
        PublishSubject<Map<String, String>> pending = mPendingHandles.get(videoId);
        Map<String, String> handles = HANDLES.get(videoId);
        pending.onNext(handles != null ? handles : Collections.singletonMap("@" + videoId, null));
        pending.onComplete();
    }

    /**
     * The channel searches of these names end when the test says
     */
    private void setPendingSearches(String... names) {
        for (String name : names) {
            mPendingSearches.put(name, PublishSubject.create());
        }
    }

    private void answerSearch(String name) {
        PublishSubject<List<String>> pending = mPendingSearches.get(name);
        pending.onNext(SEARCH_RESULTS.get(name));
        pending.onComplete();
    }

    private void advanceToTheEndOfTheWait() {
        mScheduler.advanceTimeBy(AiSListLookups.MAX_HOLD_MS, TimeUnit.MILLISECONDS);
    }

    private void advanceToApply() {
        mScheduler.advanceTimeBy(AiSListLookups.APPLY_PERIOD_MS, TimeUnit.MILLISECONDS);
    }

    /**
     * What runs on another thread, then on the main one
     */
    private static void await(BooleanSupplier condition) {
        long endMs = System.currentTimeMillis() + 10_000;

        while (!condition.getAsBoolean() && System.currentTimeMillis() < endMs) {
            shadowOf(Looper.getMainLooper()).idle();
            Thread.yield();
        }

        assertTrue(condition.getAsBoolean());
    }

    private Observable<List<String>> search(String query) {
        mSearches.add(query);

        if (mIsNetworkDown) {
            return Observable.error(new IllegalStateException("No network"));
        }

        if (mPendingSearches.containsKey(query)) {
            return mPendingSearches.get(query);
        }

        List<String> names = SEARCH_RESULTS.get(query);

        return Observable.just(names != null ? names : Collections.emptyList());
    }

    /**
     * Every video was uploaded by the channel
     * @return gets the videos asked about
     */
    private List<String> askUploaders(String uploader) {
        List<String> asked = new ArrayList<>();
        CollaborationManager.instance(mContext).resetForTesting(this::search, videoId -> {
            asked.add(videoId);
            return Observable.just(uploader);
        }, System::currentTimeMillis);

        return asked;
    }

    private Observable<Map<String, String>> readSubscriptions() {
        mSubscriptionReads++;

        return mPendingSubscriptions != null ? mPendingSubscriptions : Observable.just(Collections.singletonMap("UCfexl", "Fexl"));
    }

    private Observable<List<String>> readMemberships() {
        mMembershipReads++;

        return mPendingMemberships != null ? mPendingMemberships : Observable.just(mMemberships);
    }

    private Observable<List<String>> loadWatchLater() {
        mWatchLaterLoads++;

        if (mIsNetworkDown) {
            return Observable.error(new IllegalStateException("No network"));
        }

        return Observable.just(Collections.singletonList("later"));
    }

    private Observable<Map<String, String>> lookupHandle(String videoId) {
        // Noted as it's asked: a few names are at a time
        if (mPendingHandles.containsKey(videoId)) {
            return Observable.defer(() -> {
                mHandleLookups.add(videoId);
                return mPendingHandles.get(videoId);
            });
        }

        mHandleLookups.add(videoId);

        if (mIsNetworkDown || !HANDLES.containsKey(videoId)) {
            return Observable.error(new IllegalStateException("No handle"));
        }

        return Observable.just(HANDLES.get(videoId));
    }

    private void disableAiSList() {
        // YouTube's AI label too: another test's may be on the disk still, and is read again when the account changes
        for (int list = 0; list < AiSListFilterData.LIST_COUNT; list++) {
            mAiSListData.setEverythingEnabled(list, false);

            for (int section = 0; section < AiSListFilterData.SECTION_COUNT; section++) {
                mAiSListData.setHideEnabled(list, section, false);
            }
        }
    }

    private static BrowseSection createSection(int type) {
        return new BrowseSection(type, "Section", BrowseSection.TYPE_GRID, 0);
    }

    private static MediaGroup createRow(Video... videos) {
        return new TestMediaGroup(MediaGroup.TYPE_HOME, videos);
    }

    /**
     * A search row or a channel page: no sidebar section
     */
    static MediaGroup createGroup(int type, String channelId, Video... videos) {
        return new TestMediaGroup(type, channelId, videos);
    }

    /**
     * A name-only card, as TV Home has: no handle
     */
    private static Video createVideo(String videoId, String author) {
        Video video = new Video();
        video.videoId = videoId;
        video.title = "Video " + videoId;
        video.author = author;
        video.secondTitle = author + " • 5K views • 3 weeks ago";
        return video;
    }

    private static Video createMembersVideo(String videoId) {
        Video video = createVideo(videoId, "Members Channel");
        video.membersLabel = "Members only";
        return video;
    }

    private static final class TestMediaGroup implements MediaGroup {
        private final int mType;
        private final String mChannelId;
        private final List<MediaItem> mItems = new ArrayList<>();

        TestMediaGroup(int type, Video... videos) {
            this(type, null, videos);
        }

        TestMediaGroup(int type, String channelId, Video... videos) {
            mType = type;
            mChannelId = channelId;

            for (Video video : videos) {
                mItems.add(SimpleMediaItem.from(video));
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
            return "Row";
        }

        @Override
        public String getChannelId() {
            return mChannelId;
        }

        @Override
        public String getParams() {
            return null;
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
            return null;
        }

        @Override
        public boolean isEmpty() {
            return mItems.isEmpty();
        }

        @Override
        public int getTopic() {
            return MediaGroup.TOPIC_NONE;
        }

        @Override
        public boolean isChannelRow() {
            return false;
        }

        @Override
        public boolean isSearchTopicRow() {
            return false;
        }

        @Override
        public int getRowKind() {
            return ROW_KIND_NONE;
        }

        @Override
        public int getFilteredVideoCount() {
            return 0;
        }
    }

    /**
     * Every section has the mode, but Gaming: left out of the setting (Show)
     */
    private static void setMode(SectionFilterData data, int mode) {
        data.setMode(mode);
        data.setMode(MediaGroup.TYPE_GAMING, SectionFilterData.MODE_SHOW);
    }
}
