package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;

import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.sharedutils.helpers.FileHelpers;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.prefs.AiSListFilterData;
import com.liskovsoft.smartyoutubetv2.common.prefs.CollaborationsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.KeywordFilterData;
import com.liskovsoft.smartyoutubetv2.common.prefs.WatchLaterData;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import io.reactivex.Observable;
import io.reactivex.disposables.CompositeDisposable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * #270: only some of the titles of a row were the original ones, and never the player's
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class UnlocalizedTitleManagerTest {
    private static final BrowseSection HOME = new BrowseSection(MediaGroup.TYPE_HOME, "Home", BrowseSection.TYPE_ROW, 0);
    @Rule
    public final UnlocalizedTitlesRule mTitles = new UnlocalizedTitlesRule();
    private final Context mContext = RuntimeEnvironment.getApplication();
    private final List<Video> mUpdatedCards = new ArrayList<>();
    private final CompositeDisposable mLateLookups = new CompositeDisposable();
    private UnlocalizedTitleProcessor mProcessor;

    @Before
    public void setUp() {
        mProcessor = new UnlocalizedTitleProcessor(mContext, mUpdatedCards::add);
        clearKeywords(mContext);
        disableOtherLookups(mContext);
    }

    @After
    public void tearDown() {
        mProcessor.dispose();
        ShownVideoFilter.setApplier(null);
        clearKeywords(mContext);
    }

    /**
     * One private video in the row, and the titles of the cards after it were never looked up
     */
    @Test
    public void aFailedLookupLeavesTheOtherCardsTitled() {
        VideoGroup row = createGroup("a", "private", "b", "c", "d", "e");

        mProcessor.process(row);
        mTitles.fail("private", UnlocalizedTitlesRule.PRIVATE);

        for (String videoId : new String[] {"a", "b", "c", "d", "e"}) {
            mTitles.answer(videoId, "Original " + videoId);
        }

        assertEquals(Arrays.asList("Original a", "Translated private", "Original b", "Original c", "Original d", "Original e"), getTitles(row));
        assertEquals(5, mUpdatedCards.size());
    }

    @Test
    public void aLostConnectionIsTriedAgain() {
        VideoGroup row = createGroup("a");

        mProcessor.process(row);
        mTitles.fail("a", UnlocalizedTitlesRule.TIMED_OUT);
        mTitles.advance(UnlocalizedTitleManager.RETRY_MS[0]);
        mTitles.fail("a", UnlocalizedTitlesRule.TIMED_OUT);
        mTitles.advance(UnlocalizedTitleManager.RETRY_MS[1]);
        assertEquals(Arrays.asList("a", "a", "a"), mTitles.takeAsked());

        mTitles.answer("a", "Original a");

        assertEquals("Original a", row.get(0).getTitle());
        assertEquals(1, mUpdatedCards.size());
    }

    /**
     * After the last try the card stays as it is, and the next page with the video asks again
     */
    @Test
    public void theNextPageAsksAgainForALostConnection() {
        mProcessor.process(createGroup("a"));

        for (long retryMs : UnlocalizedTitleManager.RETRY_MS) {
            mTitles.fail("a", UnlocalizedTitlesRule.TIMED_OUT);
            mTitles.advance(retryMs);
        }

        mTitles.fail("a", UnlocalizedTitlesRule.TIMED_OUT);
        mTitles.takeAsked();

        VideoGroup row = createGroup("a");
        mProcessor.process(row);
        mTitles.answer("a", "Original a");

        assertEquals("Original a", row.get(0).getTitle());
    }

    @Test
    public void aVideoWithoutATitleIsAskedAgainAfterAPause() {
        assertPause("private", UnlocalizedTitlesRule.PRIVATE, UnlocalizedTitleManager.REFUSED_PAUSE_MS);
    }

    @Test
    public void aBusyServerIsAskedAgainAfterAPause() {
        assertPause("busy", UnlocalizedTitlesRule.TOO_MANY, UnlocalizedTitleManager.BUSY_PAUSE_MS);
    }

    private void assertPause(String videoId, String error, long pauseMs) {
        mProcessor.process(createGroup(videoId));
        mTitles.fail(videoId, error);
        assertEquals(Collections.singletonList(videoId), mTitles.takeAsked());

        mTitles.advance(pauseMs - 1);
        mProcessor.process(createGroup(videoId));
        assertTrue(mTitles.takeAsked().isEmpty());

        mTitles.advance(1);
        mProcessor.process(createGroup(videoId));
        assertEquals(Collections.singletonList(videoId), mTitles.takeAsked());
    }

    @Test
    public void aPageIsHeldUntilItsTitlesAreKnown() {
        List<MediaGroup> shown = new ArrayList<>();

        resolve(createPage("a", "b")).subscribe(shown::add);
        mTitles.answer("a", "Original a");
        assertTrue(shown.isEmpty());

        mTitles.answer("b", "Original b");

        assertEquals(1, shown.size());
        assertEquals(Arrays.asList("Original a", "Original b"), getTitles(VideoGroup.from(shown.get(0), HOME)));
    }

    /**
     * The title found after the wait changes its card, and isn't asked for twice
     */
    @Test
    public void aPageIsHeldASecondAtMost() {
        List<MediaGroup> shown = new ArrayList<>();

        resolve(createPage("quick", "slow")).subscribe(shown::add);
        mTitles.answer("quick", "Original quick");
        mTitles.advance(UnlocalizedTitleManager.MAX_HOLD_MS - 1);
        assertTrue(shown.isEmpty());

        mTitles.advance(1);
        assertEquals(1, shown.size());

        VideoGroup row = VideoGroup.from(shown.get(0), HOME);
        mProcessor.process(row);
        assertEquals(Arrays.asList("Original quick", "Translated slow"), getTitles(row));

        mTitles.answer("slow", "Original slow");

        assertEquals("Original slow", row.get(1).getTitle());
        assertEquals(Collections.singletonList(row.get(1)), mUpdatedCards);
        assertEquals(Arrays.asList("quick", "slow"), mTitles.takeAsked());
    }

    @Test
    public void knownTitlesDontHoldThePage() {
        mTitles.setTitle("a", "Original a");
        resolve(createPage("a")).subscribe();
        mTitles.takeAsked();
        List<MediaGroup> shown = new ArrayList<>();

        resolve(createPage("a")).subscribe(shown::add);

        assertEquals(1, shown.size());
        assertEquals(Collections.singletonList("Original a"), getTitles(VideoGroup.from(shown.get(0), HOME)));
        assertTrue(mTitles.takeAsked().isEmpty());
    }

    /**
     * Its channel may have renamed it: the page isn't held for that
     */
    @Test
    public void aTitleOfHoursAgoIsShownAndLookedUpAgain() {
        mTitles.setTitle("a", "Original a");
        resolve(createPage("a")).subscribe();
        mTitles.takeAsked();
        mTitles.advance(UnlocalizedTitleManager.MAX_AGE_MS - 1);

        mProcessor.process(createGroup("a"));
        assertTrue(mTitles.takeAsked().isEmpty());

        mTitles.advance(1);
        mTitles.setTitle("a", "Renamed a");
        List<MediaGroup> shown = new ArrayList<>();
        resolve(createPage("a")).subscribe(shown::add);
        assertEquals(1, shown.size());
        assertTrue(mTitles.takeAsked().isEmpty());

        VideoGroup row = VideoGroup.from(shown.get(0), HOME);
        assertEquals("Original a", row.get(0).getTitle());
        mProcessor.process(row);

        assertEquals("Renamed a", row.get(0).getTitle());
        assertEquals(1, mUpdatedCards.size());
        assertEquals(Collections.singletonList("a"), mTitles.takeAsked());
    }

    /**
     * The title it had stays when it can't be looked up again
     */
    @Test
    public void aTitleStaysWhenItsRefreshFails() {
        mTitles.setTitle("a", "Original a");
        resolve(createPage("a")).subscribe();
        mTitles.advance(UnlocalizedTitleManager.MAX_AGE_MS);
        mTitles.setTitle("a", " ");
        VideoGroup row = createGroup("a");

        mProcessor.process(row);

        assertEquals("Original a", row.get(0).getTitle());
        assertEquals("Original a", createGroup("a").get(0).getTitle());
    }

    @Test
    public void aVideoOnSeveralCardsIsAskedOnce() {
        VideoGroup first = createGroup("a");
        VideoGroup second = createGroup("a");

        mProcessor.process(first);
        mProcessor.process(second);
        // A page added to the row: its cards before are looked at again
        mProcessor.process(first);
        mTitles.answer("a", "Original a");

        assertEquals(Collections.singletonList("a"), mTitles.takeAsked());
        assertEquals("Original a", first.get(0).getTitle());
        assertEquals("Original a", second.get(0).getTitle());
        assertEquals(2, mUpdatedCards.size());
    }

    @Test
    public void theFirstCardsOfEveryRowAreAskedFirst() {
        MediaGroup first = createPage("a1", "a2", "a3", "a4", "a5", "a6", "a7");
        MediaGroup second = createPage("b1", "b2");

        HiddenVideoResolver.resolveGroups(mContext, Observable.just(Arrays.asList(first, second)), HOME, mLateLookups).subscribe();

        assertEquals(Arrays.asList("a1", "a2", "a3", "a4"), mTitles.takeAsked());

        for (int i = 1; i <= 5; i++) {
            mTitles.answer("a" + i, "Original a" + i);
        }

        assertEquals(Arrays.asList("a5", "a6", "b1", "b2", "a7"), mTitles.takeAsked());
    }

    /**
     * Another section was opened: the cards of the one before don't hold up its own
     */
    @Test
    public void theCardsThatAreGoneArentAsked() {
        mProcessor.process(createGroup("a1", "a2", "a3", "a4", "a5", "a6"));
        mProcessor.dispose();
        mProcessor.process(createGroup("b1"));
        mTitles.takeAsked();

        mTitles.answer("a1", "Original a1");

        assertEquals(Collections.singletonList("b1"), mTitles.takeAsked());
        // Asked already: kept for the next time
        assertEquals("Original a1", createGroup("a1").get(0).getTitle());
    }

    @Test
    public void theVideoPlayingIsAskedBeforeTheCards() {
        mProcessor.process(createGroup("a1", "a2", "a3", "a4", "a5", "a6"));
        mTitles.takeAsked();

        mTitles.getManager().followFirst(createVideo("a6")).subscribe();
        mTitles.answer("a1", "Original a1");

        assertEquals(Collections.singletonList("a6"), mTitles.takeAsked());
    }

    @Test
    public void titlesAreKeptOnDisk() {
        mTitles.setTitle("a", "Original\ta\n");
        mTitles.setTitle("none", " ");
        resolve(createPage("a", "none")).subscribe();
        mTitles.takeAsked();

        mTitles.getManager().saveTitlesForTesting();
        mTitles.getManager().restoreTitlesForTesting();
        ShadowLooper.shadowMainLooper().idle();
        VideoGroup row = createGroup("a", "none");
        mProcessor.process(row);

        assertEquals(Arrays.asList("Original a", "Translated none"), getTitles(row));
        // The one without a title is asked again next session
        assertEquals(Collections.singletonList("none"), mTitles.takeAsked());
    }

    @Test
    public void brokenLinesOnDiskAreSkipped() {
        long dueMs = UnlocalizedTitleManager.MAX_AGE_MS / 2;
        FileHelpers.stringToFile("a\t" + dueMs + "\tOriginal a\nbroken\n\t" + dueMs + "\tNo id\nempty\t" + dueMs + "\t\nnotime\tx\tOriginal notime\n",
                mTitles.getManager().getTitlesFileForTesting());

        mTitles.getManager().restoreTitlesForTesting();
        ShadowLooper.shadowMainLooper().idle();
        VideoGroup row = createGroup("a", "broken", "empty", "notime");
        mProcessor.process(row);

        assertEquals(Arrays.asList("Original a", "Translated broken", "Translated empty", "Original notime"), getTitles(row));
        assertEquals(Arrays.asList("broken", "empty", "notime"), mTitles.takeAsked());
    }

    @Test
    public void theCardsHaveYouTubesTitlesWithTheOptionOff() {
        mTitles.setTitle("a", "Original a");
        resolve(createPage("a")).subscribe();
        VideoGroup row = createGroup("a");
        mTitles.takeAsked();

        mTitles.setEnabled(false);
        List<MediaGroup> shown = new ArrayList<>();
        resolve(createPage("b")).subscribe(shown::add);
        mProcessor.process(createGroup("b"));

        assertEquals(1, shown.size());
        assertTrue(mTitles.takeAsked().isEmpty());
        // The cards already shown too (see ShownVideoFilter)
        assertEquals(Collections.singleton(row.get(0)), row.refilter(null));
        assertEquals("Translated a", row.get(0).getTitle());

        mTitles.setEnabled(true);
        row.refilter(null);
        assertEquals("Original a", row.get(0).getTitle());
    }

    /**
     * Turned on in the settings: the cards behind them were made without a lookup
     */
    @Test
    public void theCardsShownGetTheirTitlesOnceTheOptionIsTurnedOn() {
        mTitles.setEnabled(false);
        VideoGroup row = createGroup("a", "b", "c");
        List<Integer> updatedCounts = new ArrayList<>();
        ShownVideoFilter.setApplier(kept -> {
            updatedCounts.add(row.refilter(kept).size());
            return Collections.singletonList(row);
        });
        mTitles.setEnabled(true);

        ShownVideoFilter.apply(mContext);
        assertEquals(Arrays.asList("a", "b", "c"), mTitles.takeAsked());
        ShadowLooper.shadowMainLooper().idle();
        updatedCounts.clear();

        // The ones found within a second go on the cards together
        mTitles.answer("a", "Original a");
        mTitles.answer("b", "Original b");
        assertTrue(updatedCounts.isEmpty());
        mTitles.advance(UnlocalizedTitleManager.MAX_HOLD_MS);
        assertEquals(Collections.singletonList(2), updatedCounts);

        mTitles.answer("c", "Original c");
        assertEquals(Arrays.asList(2, 1), updatedCounts);
        assertEquals(Arrays.asList("Original a", "Original b", "Original c"), getTitles(row));

        // Back from another screen: asked once
        ShownVideoFilter.apply(mContext);
        assertTrue(mTitles.takeAsked().isEmpty());
    }

    /**
     * The card of a mix has the id of the first video it plays: that video's title isn't the mix's
     */
    @Test
    public void aMixKeepsItsOwnTitle() {
        Video mix = createVideo("a");
        mix.itemType = MediaItem.TYPE_PLAYLIST;
        mTitles.setTitle("a", "Original a");
        VideoGroup row = VideoGroup.from(HiddenVideoResolverTest.createGroup(MediaGroup.TYPE_HOME, null, createVideo("a")), HOME);
        mProcessor.process(row);
        assertEquals("Original a", row.get(0).getTitle());

        mTitles.getManager().addTitle(mix);

        assertFalse(UnlocalizedTitleManager.isCandidate(mix));
        assertEquals("Translated a", mix.getTitle());
        // The player shows the video's
        assertEquals("Original a", mix.getTitleFull());
    }

    /**
     * A page may have hundreds of videos no card shows
     */
    @Test
    public void hiddenCardsArentAsked() {
        KeywordFilterData.instance(mContext).addKeyword("hidden");
        List<MediaGroup> shown = new ArrayList<>();

        resolve(createPage("hidden")).subscribe(shown::add);

        assertEquals(1, shown.size());
        assertTrue(mTitles.takeAsked().isEmpty());
    }

    /**
     * The hidden word is in the title as it's shown: the video never appears
     */
    @Test
    public void aHiddenWordOfTheOriginalTitleHidesTheCard() {
        KeywordFilterData.instance(mContext).addKeyword("reaction");
        mTitles.setTitle("a", "Reaction to a");
        mTitles.setTitle("b", "Original b");
        List<MediaGroup> shown = new ArrayList<>();

        resolve(createPage("a", "b")).subscribe(shown::add);

        assertEquals(Collections.singletonList("Original b"), getTitles(VideoGroup.from(shown.get(0), HOME)));
    }

    /**
     * A search inside History reads thousands of videos to show a few
     */
    @Test
    public void aPageThatIsOnlyReadIsntAskedFor() {
        List<MediaGroup> read = new ArrayList<>();

        HiddenVideoResolver.resolveGroupWithoutTitles(mContext, Observable.just(createPage("a", "b")), HOME, mLateLookups).subscribe(read::add);

        assertEquals(1, read.size());
        assertTrue(mTitles.takeAsked().isEmpty());
    }

    private Observable<MediaGroup> resolve(MediaGroup page) {
        return HiddenVideoResolver.resolveGroup(mContext, Observable.just(page), HOME, mLateLookups);
    }

    /**
     * Nothing else holds the cards (see HiddenVideoResolver)
     */
    private static void disableOtherLookups(Context context) {
        CollaborationsData.instance(context).setMode(CollaborationsData.MODE_SHOW);
        WatchLaterData.instance(context).setMode(WatchLaterData.MODE_SHOW);
        AiSListFilterData aiSListData = AiSListFilterData.instance(context);

        // YouTube's AI label too: another test's may be on the disk still, and is read again when the account changes
        for (int list = 0; list < AiSListFilterData.LIST_COUNT; list++) {
            aiSListData.setEverythingEnabled(list, false);

            for (int section = 0; section < AiSListFilterData.SECTION_COUNT; section++) {
                aiSListData.setHideEnabled(list, section, false);
            }
        }
    }

    static void clearKeywords(Context context) {
        KeywordFilterData data = KeywordFilterData.instance(context);

        for (String keyword : new ArrayList<>(data.getKeywords())) {
            data.removeKeyword(keyword);
        }
    }

    static List<String> getTitles(VideoGroup group) {
        List<String> result = new ArrayList<>();

        for (Video video : group.getVideos()) {
            result.add(video.getTitle());
        }

        return result;
    }

    private static VideoGroup createGroup(String... videoIds) {
        return VideoGroup.from(createPage(videoIds), HOME);
    }

    static MediaGroup createPage(String... videoIds) {
        Video[] videos = new Video[videoIds.length];

        for (int i = 0; i < videoIds.length; i++) {
            videos[i] = createVideo(videoIds[i]);
        }

        return HiddenVideoResolverTest.createGroup(MediaGroup.TYPE_HOME, null, videos);
    }

    private static Video createVideo(String videoId) {
        Video video = new Video();
        video.videoId = videoId;
        video.title = "Translated " + videoId;
        video.secondTitle = "Some Channel • 5K views • 3 weeks ago";
        return video;
    }
}
