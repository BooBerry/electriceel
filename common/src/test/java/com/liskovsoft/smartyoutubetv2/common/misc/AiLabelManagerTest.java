package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata;
import com.liskovsoft.sharedutils.helpers.FileHelpers;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SimpleMediaItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.FilterExclusionSettingsPresenter;
import com.liskovsoft.smartyoutubetv2.common.prefs.AiSListFilterData;
import com.liskovsoft.smartyoutubetv2.common.prefs.CollaborationsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.FilterExclusionData;
import com.liskovsoft.smartyoutubetv2.common.prefs.StreamedData;
import com.liskovsoft.smartyoutubetv2.common.prefs.WatchLaterData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import io.reactivex.Observable;
import io.reactivex.subjects.PublishSubject;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The videos YouTube labels as made with AI: looked up before their cards are shown, then hidden or marked as the YouTube's AI label
 * list of AI filtering is set (see AiLabelManager)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class AiLabelManagerTest {
    private static final int LABEL = AiSListFilterData.LIST_YOUTUBE_LABEL;
    private static final String AI_HANDLE = "@AiSlopChannel";
    private static final String WARN_HANDLE = "@MaybeAi";
    private static final String CHANNEL_ID = "UCclimbing";
    private static final String CHANNEL_NAME = "World Climbing";
    private static final String CARD_INFO = CHANNEL_NAME + " • 161K views"; // TV cards have the channel's name
    private final Context mContext = RuntimeEnvironment.getApplication();
    private final List<List<String>> mLookups = new ArrayList<>();
    private final List<String> mHandleLookups = new ArrayList<>();
    private final Map<String, Boolean> mLabels = new HashMap<>();
    private AiSListFilterData mData;
    private int mCollaborationsMode;
    private int mWatchLaterMode;
    private int mStreamedMode;
    private AiLabelManager mManager;

    @Before
    public void setUp() {
        GlobalPreferences.instance(mContext);
        mData = AiSListFilterData.instance(mContext);
        disableAiFiltering();
        disableOtherLookups();
        AiSListManager aiSListManager = AiSListManager.instance(mContext);
        // Lists are stored lowercased
        aiSListManager.setListsForTesting(new HashSet<>(Collections.singletonList(AI_HANDLE.toLowerCase())),
                new HashSet<>(Collections.singletonList(WARN_HANDLE.toLowerCase())));
        aiSListManager.setHandleLookupForTesting(videoId -> {
            mHandleLookups.add(videoId);
            return Observable.error(new IllegalStateException("No handle"));
        });
        mManager = AiLabelManager.instance(mContext);
        mManager.resetForTesting(this::lookup);
        deleteVideosFile();
        mLabels.put("ai", true);
        mLabels.put("video", false);
    }

    @After
    public void tearDown() {
        // The defaults
        disableAiFiltering();
        FilterExclusionData.instance(mContext).setExcluded(FilterExclusionData.FILTER_AI_LABEL, CHANNEL_ID, CHANNEL_NAME, false);
        CollaborationsData.instance(mContext).setMode(mCollaborationsMode);
        WatchLaterData.instance(mContext).setMode(mWatchLaterMode);
        StreamedData.instance(mContext).setMode(mStreamedMode);
        deleteVideosFile();
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void labelledVideoNeverAppears() {
        mData.setHideEnabled(LABEL, AiSListFilterData.SECTION_HOME, true);
        PublishSubject<Map<String, Boolean>> lookup = PublishSubject.create(); // ends when the test says
        mManager.resetForTesting(videoIds -> lookup);
        BrowseSection home = createSection(MediaGroup.TYPE_HOME);
        List<MediaGroup> shown = new ArrayList<>();

        HiddenVideoResolver.resolveGroup(mContext, Observable.just(createRow(MediaGroup.TYPE_HOME, createVideo("ai"), createVideo("video"))), home)
                .subscribe(shown::add);

        // Held while it's looked up
        assertTrue(shown.isEmpty());

        lookup.onNext(mLabels);
        lookup.onComplete();

        assertEquals(1, shown.size());
        VideoGroup group = VideoGroup.from(shown.get(0), home);
        assertEquals(1, group.getSize());
        assertEquals("video", group.get(0).videoId);
        assertEquals(-1, group.get(0).aiMarkList);
    }

    @Test
    public void labelledVideoIsMarkedInMarkMode() {
        mData.setHideEnabled(LABEL, AiSListFilterData.SECTION_HOME, true);
        mData.setMarkMode(LABEL, AiSListFilterData.MARK_MODE_ALL);

        VideoGroup group = resolveGroup(MediaGroup.TYPE_HOME, createVideo("ai"), createVideo("video"));

        assertEquals(2, group.getSize());
        assertEquals(LABEL, group.get(0).aiMarkList);
        assertEquals(-1, group.get(1).aiMarkList);
    }

    /**
     * Every video is asked, not one per channel as for AiSList's lists: the label is the video's own
     */
    @Test
    public void everyVideoOfTheSectionIsLookedUp() {
        mData.setHideEnabled(LABEL, AiSListFilterData.SECTION_HOME, true);

        resolve(createRow(MediaGroup.TYPE_HOME, createVideo("ai"), createVideo("video"), createVideo("other")), MediaGroup.TYPE_HOME);

        assertEquals(Collections.singletonList(Arrays.asList("ai", "video", "other")), mLookups);
    }

    @Test
    public void onlySectionsTheListAppliesToAreLookedUp() {
        mData.setHideEnabled(LABEL, AiSListFilterData.SECTION_HOME, true);

        resolve(createRow(MediaGroup.TYPE_SUBSCRIPTIONS, createVideo("ai")), MediaGroup.TYPE_SUBSCRIPTIONS);
        resolve(createRow(MediaGroup.TYPE_SEARCH, createVideo("ai")), MediaGroup.TYPE_SEARCH);

        assertTrue(mLookups.isEmpty());

        mData.setEverythingEnabled(LABEL, true);
        resolve(createRow(MediaGroup.TYPE_SUBSCRIPTIONS, createVideo("ai")), MediaGroup.TYPE_SUBSCRIPTIONS);

        assertEquals(Collections.singletonList(Collections.singletonList("ai")), mLookups);
    }

    @Test
    public void nothingIsLookedUpWhileTheListIsOff() {
        VideoGroup group = resolveGroup(MediaGroup.TYPE_HOME, createVideo("ai"));

        assertTrue(mLookups.isEmpty());
        assertEquals(1, group.getSize());
        assertEquals(-1, group.get(0).aiMarkList);
    }

    /**
     * AiSList's lists look up the channels of the cards. YouTube's label alone doesn't.
     */
    @Test
    public void labelAloneLooksUpNoChannel() {
        mData.setHideEnabled(LABEL, AiSListFilterData.SECTION_HOME, true);

        resolve(createRow(MediaGroup.TYPE_HOME, createVideo("ai"), createVideo("video")), MediaGroup.TYPE_HOME);

        assertTrue(mHandleLookups.isEmpty());
        assertEquals(1, mLookups.size());
    }

    /**
     * Nothing is hidden from History: the label marks there in the modes that mark, and isn't looked up otherwise
     */
    @Test
    public void historyIsMarkOnly() {
        mData.setHideEnabled(LABEL, AiSListFilterData.SECTION_HISTORY, true);

        VideoGroup hidden = resolveGroup(MediaGroup.TYPE_HISTORY, createVideo("ai"));

        assertTrue(mLookups.isEmpty());
        assertEquals(1, hidden.getSize());
        assertEquals(-1, hidden.get(0).aiMarkList);

        mData.setMarkMode(LABEL, AiSListFilterData.MARK_MODE_MARK_ONLY_SECTIONS);
        VideoGroup marked = resolveGroup(MediaGroup.TYPE_HISTORY, createVideo("ai"));

        assertEquals(1, marked.getSize());
        assertEquals(LABEL, marked.get(0).aiMarkList);
    }

    @Test
    public void onlyVideoCardsAreLookedUp() {
        Video chapter = createCard("ai");
        chapter.isChapter = true;

        assertFalse(AiLabelManager.isCandidate(chapter));
        assertFalse(AiLabelManager.isCandidate(new Video()));
        assertTrue(AiLabelManager.isCandidate(createCard("ai")));
    }

    @Test
    public void videoIsLookedUpOnce() {
        mData.setHideEnabled(LABEL, AiSListFilterData.SECTION_HOME, true);

        resolve(createRow(MediaGroup.TYPE_HOME, createVideo("ai"), createVideo("video")), MediaGroup.TYPE_HOME);
        resolve(createRow(MediaGroup.TYPE_HOME, createVideo("ai"), createVideo("video"), createVideo("new")), MediaGroup.TYPE_HOME);

        assertEquals(Arrays.asList(Arrays.asList("ai", "video"), Collections.singletonList("new")), mLookups);
    }

    /**
     * Not known when its response doesn't tell: it's tried again with the next cards
     */
    @Test
    public void videoLeftOutIsTriedAgain() {
        mData.setHideEnabled(LABEL, AiSListFilterData.SECTION_HOME, true);

        resolve(createRow(MediaGroup.TYPE_HOME, createVideo("ai"), createVideo("unknown")), MediaGroup.TYPE_HOME);
        resolve(createRow(MediaGroup.TYPE_HOME, createVideo("ai"), createVideo("unknown")), MediaGroup.TYPE_HOME);

        assertEquals(Arrays.asList(Arrays.asList("ai", "unknown"), Collections.singletonList("unknown")), mLookups);
    }

    @Test
    public void failedLookupShowsTheCardsAndIsTriedAgain() {
        mData.setHideEnabled(LABEL, AiSListFilterData.SECTION_HOME, true);
        mManager.resetForTesting(videoIds -> {
            mLookups.add(videoIds);
            return Observable.error(new IllegalStateException("timed out (www.youtube.com)"));
        });
        MediaGroup row = createRow(MediaGroup.TYPE_HOME, createVideo("ai"));

        List<MediaGroup> shown = resolve(row, MediaGroup.TYPE_HOME);
        resolve(row, MediaGroup.TYPE_HOME);

        assertEquals(1, shown.size());
        assertEquals(1, VideoGroup.from(row, createSection(MediaGroup.TYPE_HOME)).getSize());
        assertEquals(2, mLookups.size());
    }

    @Test
    public void videosAreKeptOnDisk() {
        mData.setHideEnabled(LABEL, AiSListFilterData.SECTION_HOME, true);
        resolve(createRow(MediaGroup.TYPE_HOME, createVideo("ai"), createVideo("video")), MediaGroup.TYPE_HOME);

        mManager.saveVideosForTesting();
        mManager.restoreVideosForTesting();
        ShadowLooper.shadowMainLooper().idle();
        mLookups.clear();

        VideoGroup group = resolveGroup(MediaGroup.TYPE_HOME, createVideo("ai"), createVideo("video"));

        assertTrue(mLookups.isEmpty());
        assertEquals(1, group.getSize());
        assertEquals("video", group.get(0).videoId);
    }

    @Test
    public void brokenLinesOnDiskAreSkipped() {
        mData.setHideEnabled(LABEL, AiSListFilterData.SECTION_HOME, true);
        FileHelpers.stringToFile("ai\t1\nbroken\n\t1\nempty\t\nother\t2\n", mManager.getVideosFileForTesting());

        mManager.restoreVideosForTesting();
        ShadowLooper.shadowMainLooper().idle();
        resolve(createRow(MediaGroup.TYPE_HOME, createVideo("ai"), createVideo("broken"), createVideo("empty"), createVideo("other")),
                MediaGroup.TYPE_HOME);

        assertEquals(Collections.singletonList(Arrays.asList("broken", "empty", "other")), mLookups);
        assertTrue(mManager.isLabelled("ai"));
    }

    /**
     * The video's own data tells it in every language, whatever the list is set to
     */
    @Test
    public void openedVideoTellsItsLabel() {
        mManager.onMetadata(createMetadata("opened", true));

        assertTrue(mManager.isLabelled("opened"));
        assertFalse(mManager.isLabelled("another"));
        assertFalse(mManager.isLabelled(null));

        mData.setHideEnabled(LABEL, AiSListFilterData.SECTION_HOME, true);
        VideoGroup group = resolveGroup(MediaGroup.TYPE_HOME, createVideo("opened"));

        assertTrue(mLookups.isEmpty());
        assertEquals(0, group.getSize());
    }

    /**
     * A label taken off, or one put on since the lookup
     */
    @Test
    public void openedVideoReplacesWhatTheLookupFound() {
        mData.setHideEnabled(LABEL, AiSListFilterData.SECTION_HOME, true);
        resolve(createRow(MediaGroup.TYPE_HOME, createVideo("ai"), createVideo("video")), MediaGroup.TYPE_HOME);

        mManager.onMetadata(createMetadata("ai", false));
        mManager.onMetadata(createMetadata("video", true));

        assertFalse(mManager.isLabelled("ai"));
        assertTrue(mManager.isLabelled("video"));
    }

    /**
     * A lookup that was running when the video was opened doesn't replace what the video told
     */
    @Test
    public void lookupDoesNotReplaceTheOpenedVideo() {
        mData.setHideEnabled(LABEL, AiSListFilterData.SECTION_HOME, true);
        PublishSubject<Map<String, Boolean>> lookup = PublishSubject.create();
        mManager.resetForTesting(videoIds -> lookup);
        resolve(createRow(MediaGroup.TYPE_HOME, createVideo("ai")), MediaGroup.TYPE_HOME);

        mManager.onMetadata(createMetadata("ai", false));
        lookup.onNext(mLabels);
        lookup.onComplete();

        assertFalse(mManager.isLabelled("ai"));
    }

    @Test
    public void metadataWithoutVideoIsIgnored() {
        mManager.onMetadata(null);
        mManager.onMetadata(createMetadata(null, true));

        assertEquals(0, mManager.getVideoCountForTesting());
    }

    @Test
    public void leastRecentlySeenVideoIsDroppedFirst() {
        mManager.onMetadata(createMetadata("first", true));
        mManager.onMetadata(createMetadata("second", true));

        for (int i = 0; i < 9_998; i++) {
            mManager.onMetadata(createMetadata("video" + i, false));
        }

        // Seen again: the other one is the least recently seen now
        assertTrue(mManager.isLabelled("first"));
        mManager.onMetadata(createMetadata("last", false));

        assertEquals(10_000, mManager.getVideoCountForTesting());
        assertTrue(mManager.isLabelled("first"));
        assertFalse(mManager.isLabelled("second"));
    }

    /**
     * One labelled video doesn't make its channel an AI channel
     */
    @Test
    public void hiddenByLabelIsNotABlockedAiChannel() {
        mData.setHideEnabled(LABEL, AiSListFilterData.SECTION_HOME, true);
        mManager.onMetadata(createMetadata("ai", true));
        AiSListManager aiSListManager = AiSListManager.instance(mContext);
        int blockedBefore = aiSListManager.getBlockedChannels().size();

        VideoGroup home = createGroup(MediaGroup.TYPE_HOME);
        home.add(createCard("ai", "@SomeChannel"));

        assertEquals(0, home.getSize());
        assertEquals(blockedBefore, aiSListManager.getBlockedChannels().size());
    }

    /**
     * Hidden when any of its lists hides it. The channel's list that hides it puts the channel in Blocked AI Channels as before.
     */
    @Test
    public void listThatHidesWinsOverOneThatMarks() {
        mData.setHideEnabled(LABEL, AiSListFilterData.SECTION_HOME, true);
        mData.setMarkMode(LABEL, AiSListFilterData.MARK_MODE_ALL);
        mData.setHideEnabled(AiSListFilterData.LIST_WARNLIST, AiSListFilterData.SECTION_HOME, true);
        mManager.onMetadata(createMetadata("ai", true));

        VideoGroup home = createGroup(MediaGroup.TYPE_HOME);
        home.add(createCard("ai", WARN_HANDLE));

        assertEquals(0, home.getSize());
        assertEquals(WARN_HANDLE, AiSListManager.instance(mContext).getBlockedChannels().get(0).channelHandle);

        // The other way round: the warnlist marks, the label hides
        mData.setMarkMode(LABEL, AiSListFilterData.MARK_MODE_OFF);
        mData.setMarkMode(AiSListFilterData.LIST_WARNLIST, AiSListFilterData.MARK_MODE_ALL);
        VideoGroup again = createGroup(MediaGroup.TYPE_HOME);
        again.add(createCard("ai", WARN_HANDLE));

        assertEquals(0, again.getSize());
    }

    /**
     * The surest first: the blocklist, then YouTube's label, then the warnlist
     */
    @Test
    public void videoIsMarkedForItsSurestList() {
        for (int list = 0; list < AiSListFilterData.LIST_COUNT; list++) {
            mData.setHideEnabled(list, AiSListFilterData.SECTION_HOME, true);
            mData.setMarkMode(list, AiSListFilterData.MARK_MODE_ALL);
        }

        mManager.onMetadata(createMetadata("ai", true));
        mManager.onMetadata(createMetadata("ai2", true));
        mManager.onMetadata(createMetadata("ai3", true));
        VideoGroup home = createGroup(MediaGroup.TYPE_HOME);
        home.add(createCard("ai", AI_HANDLE));
        home.add(createCard("ai2", WARN_HANDLE));
        home.add(createCard("ai3", "@SomeChannel"));
        home.add(createCard("video", WARN_HANDLE));
        home.add(createCard("video2", "@SomeChannel"));

        assertEquals(5, home.getSize());
        assertEquals(AiSListFilterData.LIST_BLOCKLIST, home.get(0).aiMarkList);
        assertEquals(LABEL, home.get(1).aiMarkList);
        assertEquals(LABEL, home.get(2).aiMarkList);
        assertEquals(AiSListFilterData.LIST_WARNLIST, home.get(3).aiMarkList);
        assertEquals(-1, home.get(4).aiMarkList);
    }

    @Test
    public void labelHasItsOwnMarkerColor() {
        mData.setMarkColor(LABEL, AiSListFilterData.MARK_COLOR_ORANGE);

        assertEquals(AiSListFilterData.MARK_COLOR_ORANGE, mData.getMarkColor(LABEL));
        assertEquals(AiSListFilterData.MARK_COLOR_OFF, mData.getMarkColor(AiSListFilterData.LIST_BLOCKLIST));
        assertEquals(AiSListFilterData.MARK_COLOR_OFF, mData.getMarkColor(AiSListFilterData.LIST_WARNLIST));

        mData.setMarkColor(LABEL, AiSListFilterData.MARK_COLOR_OFF);
    }

    /**
     * Without a handle the channel is on no list of AiSList. The video is still told by its id.
     */
    @Test
    public void cardWithoutHandleIsToldByItsVideo() {
        mData.setHideEnabled(LABEL, AiSListFilterData.SECTION_HOME, true);
        mData.setHideEnabled(AiSListFilterData.LIST_BLOCKLIST, AiSListFilterData.SECTION_HOME, true);
        mManager.onMetadata(createMetadata("ai", true));

        VideoGroup home = createGroup(MediaGroup.TYPE_HOME);
        home.add(createCard("ai"));
        home.add(createCard("video"));

        assertEquals(1, home.getSize());
        assertEquals("video", home.get(0).videoId);
    }

    /**
     * The label is a video's: a channel card has none
     */
    @Test
    public void channelCardIsNotMarkedForTheLabel() {
        mData.setHideEnabled(LABEL, AiSListFilterData.SECTION_SEARCH, true);
        mData.setMarkMode(LABEL, AiSListFilterData.MARK_MODE_ALL);
        Video channel = new Video();
        channel.channelId = CHANNEL_ID;
        channel.title = CHANNEL_NAME;

        VideoGroup search = createGroup(MediaGroup.TYPE_SEARCH);
        search.add(channel);

        assertEquals(1, search.getSize());
        assertEquals(-1, search.get(0).aiMarkList);
    }

    /**
     * While the quick toggle is off, the label marks where it hid
     */
    @Test
    public void quickToggleOffMarksInsteadOfHiding() {
        mData.setHideEnabled(LABEL, AiSListFilterData.SECTION_HOME, true);
        mData.setQuickToggleEnabled(true);
        mData.setQuickToggleHiding(false);
        mManager.onMetadata(createMetadata("ai", true));

        VideoGroup home = createGroup(MediaGroup.TYPE_HOME);
        home.add(createCard("ai"));

        assertEquals(1, home.getSize());
        assertEquals(LABEL, home.get(0).aiMarkList);

        mData.setQuickToggleHiding(true);
        VideoGroup hiding = createGroup(MediaGroup.TYPE_HOME);
        hiding.add(createCard("ai"));

        assertEquals(0, hiding.getSize());
    }

    @Test
    public void labelCountsForTheQuickToggle() {
        assertFalse(mData.isSetToHide());
        assertFalse(AiSListManager.instance(mContext).isSetToHide(AiSListFilterData.SECTION_HOME));

        mData.setHideEnabled(LABEL, AiSListFilterData.SECTION_HOME, true);

        assertTrue(mData.isSetToHide());
        assertTrue(mData.isSetToHide(LABEL));
        assertTrue(AiSListManager.instance(mContext).isSetToHide(AiSListFilterData.SECTION_HOME));
        assertFalse(AiSListManager.instance(mContext).isSetToHide(AiSListFilterData.SECTION_SEARCH));
        // Only marked there
        assertFalse(AiSListManager.instance(mContext).isSetToHide(AiSListFilterData.SECTION_HISTORY));

        mData.setMarkMode(LABEL, AiSListFilterData.MARK_MODE_ALL);

        assertFalse(mData.isSetToHide());
        assertFalse(AiSListManager.instance(mContext).isSetToHide(AiSListFilterData.SECTION_HOME));
    }

    /**
     * Its channel is excluded from the hiding in the context menu (see FilterExclusionData)
     */
    @Test
    public void videoOfExcludedChannelIsMarkedInsteadOfHidden() {
        mData.setHideEnabled(LABEL, AiSListFilterData.SECTION_HOME, true);
        mManager.onMetadata(createMetadata("ai", true));
        mManager.onMetadata(createMetadata("ai2", true));
        FilterExclusionData.instance(mContext).setExcluded(FilterExclusionData.FILTER_AI_LABEL, CHANNEL_ID, CHANNEL_NAME, true);
        Video other = createCard("ai2");
        other.channelId = "UCanother";
        other.secondTitle = "Another Channel • 2K views";

        VideoGroup home = createGroup(MediaGroup.TYPE_HOME);
        home.add(createCard("ai"));
        home.add(other);

        assertEquals(1, home.getSize());
        assertEquals("ai", home.get(0).videoId);
        assertEquals(LABEL, home.get(0).aiMarkList);
    }

    /**
     * The context menu offers the exclusion while the label is set to hide (see FilterExclusionSettingsPresenter)
     */
    @Test
    public void exclusionIsOfferedWhileTheLabelHides() {
        assertFalse(FilterExclusionSettingsPresenter.getHidingFilters(mContext).contains(FilterExclusionData.FILTER_AI_LABEL));

        mData.setHideEnabled(LABEL, AiSListFilterData.SECTION_HOME, true);

        assertTrue(FilterExclusionSettingsPresenter.getHidingFilters(mContext).contains(FilterExclusionData.FILTER_AI_LABEL));

        mData.setMarkMode(LABEL, AiSListFilterData.MARK_MODE_ALL);

        assertFalse(FilterExclusionSettingsPresenter.getHidingFilters(mContext).contains(FilterExclusionData.FILTER_AI_LABEL));
    }

    /**
     * Excluded from another filter, not from this one
     */
    @Test
    public void exclusionFromAnotherFilterDoesNotCount() {
        mData.setHideEnabled(LABEL, AiSListFilterData.SECTION_HOME, true);
        mManager.onMetadata(createMetadata("ai", true));
        FilterExclusionData exclusions = FilterExclusionData.instance(mContext);
        exclusions.setExcluded(FilterExclusionData.FILTER_STREAMED, CHANNEL_ID, CHANNEL_NAME, true);

        VideoGroup home = createGroup(MediaGroup.TYPE_HOME);
        home.add(createCard("ai"));

        exclusions.setExcluded(FilterExclusionData.FILTER_STREAMED, CHANNEL_ID, CHANNEL_NAME, false);
        assertEquals(0, home.getSize());
    }

    private Observable<Map<String, Boolean>> lookup(List<String> videoIds) {
        mLookups.add(videoIds);
        Map<String, Boolean> result = new HashMap<>();

        for (String videoId : videoIds) {
            if (mLabels.containsKey(videoId)) {
                result.put(videoId, mLabels.get(videoId));
            }
        }

        return Observable.just(result);
    }

    private List<MediaGroup> resolve(MediaGroup row, int sectionType) {
        List<MediaGroup> shown = new ArrayList<>();
        HiddenVideoResolver.resolveGroup(mContext, Observable.just(row), createSection(sectionType)).subscribe(shown::add);
        return shown;
    }

    /**
     * The group as it's made once its cards are looked up
     */
    private VideoGroup resolveGroup(int sectionType, MediaItem... items) {
        MediaGroup row = createRow(sectionType, items);
        resolve(row, sectionType);
        return VideoGroup.from(row, createSection(sectionType));
    }

    private void disableAiFiltering() {
        mData.setQuickToggleEnabled(false);
        mData.setQuickToggleHiding(true);

        for (int list = 0; list < AiSListFilterData.LIST_COUNT; list++) {
            // Toggling the mark mode also clears the collected channels
            mData.setMarkMode(list, AiSListFilterData.MARK_MODE_ALL);
            mData.setMarkMode(list, AiSListFilterData.MARK_MODE_OFF);
            mData.setEverythingEnabled(list, false);

            for (int section = 0; section < AiSListFilterData.SECTION_COUNT; section++) {
                mData.setHideEnabled(list, section, false);
            }
        }
    }

    /**
     * Nothing else holds the cards (see HiddenVideoResolver)
     */
    private void disableOtherLookups() {
        CollaborationsData collaborationsData = CollaborationsData.instance(mContext);
        mCollaborationsMode = collaborationsData.getMode();
        collaborationsData.setMode(CollaborationsData.MODE_SHOW);
        WatchLaterData watchLaterData = WatchLaterData.instance(mContext);
        mWatchLaterMode = watchLaterData.getMode();
        watchLaterData.setMode(WatchLaterData.MODE_SHOW);
        // Streamed or Live looks up the cards of History (see StreamedManager): left on, its lookup would wait for the videos
        // it keeps on disk, and start in another test
        StreamedData streamedData = StreamedData.instance(mContext);
        mStreamedMode = streamedData.getMode();
        streamedData.setMode(StreamedData.MODE_SHOW);
    }

    private void deleteVideosFile() {
        File file = mManager.getVideosFileForTesting();

        if (file.exists()) {
            file.delete();
        }
    }

    private static BrowseSection createSection(int type) {
        return new BrowseSection(type, "Section", BrowseSection.TYPE_GRID, 0);
    }

    private static VideoGroup createGroup(int type) {
        return VideoGroup.from(createSection(type));
    }

    private static MediaGroup createRow(int type, MediaItem... items) {
        return new TestMediaGroup(type, Arrays.asList(items));
    }

    private static MediaItem createVideo(String videoId) {
        return SimpleMediaItem.from(createCard(videoId));
    }

    private static Video createCard(String videoId) {
        Video video = new Video();
        video.videoId = videoId;
        video.title = "Video " + videoId;
        video.secondTitle = CARD_INFO;
        video.channelId = CHANNEL_ID;
        return video;
    }

    private static Video createCard(String videoId, String handle) {
        Video video = createCard(videoId);
        video.channelHandle = handle;
        return video;
    }

    /**
     * Only what the manager reads, the rest is empty
     */
    private static MediaItemMetadata createMetadata(String videoId, boolean isAiLabelled) {
        return (MediaItemMetadata) Proxy.newProxyInstance(MediaItemMetadata.class.getClassLoader(), new Class<?>[] {MediaItemMetadata.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "getVideoId":
                            return videoId;
                        case "isAiLabelled":
                            return isAiLabelled;
                        case "equals":
                            return proxy == args[0];
                        case "hashCode":
                            return System.identityHashCode(proxy);
                        case "toString":
                            return "Metadata " + videoId;
                    }

                    Class<?> type = method.getReturnType();

                    if (type == boolean.class) {
                        return false;
                    } else if (type == int.class) {
                        return -1;
                    } else if (type == long.class) {
                        return -1L;
                    }

                    return null;
                });
    }

    private static final class TestMediaGroup implements MediaGroup {
        private final int mType;
        private final List<MediaItem> mItems;

        TestMediaGroup(int type, List<MediaItem> items) {
            mType = type;
            mItems = items;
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
            return null;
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
}
