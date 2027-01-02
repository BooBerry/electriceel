package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;

import com.liskovsoft.googlecommon.common.locale.LocaleManager;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.BrowseSection;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.misc.CollaborationManager.Answer;
import com.liskovsoft.smartyoutubetv2.common.misc.CollaborationManager.Verdict;
import com.liskovsoft.smartyoutubetv2.common.prefs.CollaborationsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.FilterExclusionData;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.reactivex.Observable;
import io.reactivex.subjects.PublishSubject;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class CollaborationManagerTest {
    private static final String COLLABORATION = "Sidemen and Jesser";
    private static final String DUO = "Dan and Phil"; // one channel
    // What the channel search finds: similar channels too, the exact name only for real channels
    private static final Map<String, List<String>> SEARCH_RESULTS = new HashMap<>();

    static {
        SEARCH_RESULTS.put("Sidemen and Jesser", Arrays.asList("Sidemen", "Jesser", "Sidemen Reacts"));
        SEARCH_RESULTS.put("Sidemen", Arrays.asList("Sidemen", "MoreSidemen", "SidemenReacts"));
        SEARCH_RESULTS.put("Jesser", Arrays.asList("Jesser", "Team Jesser", "Jesser Gaming"));
        SEARCH_RESULTS.put("Dan and Phil", Arrays.asList("Dan and Phil", "DanAndPhilGAMES"));
        SEARCH_RESULTS.put("Dan", Arrays.asList("Dan", "Dan TDM"));
        SEARCH_RESULTS.put("Phil", Arrays.asList("Phil", "Phil Swift"));
        SEARCH_RESULTS.put("Live Aid and Friends", Collections.singletonList("Live Aid"));
        SEARCH_RESULTS.put("Live Aid", Arrays.asList("Live Aid", "LIVE AID 85"));
        SEARCH_RESULTS.put("Friends", Arrays.asList("Friends TV", "Friends Forever"));
    }

    private CollaborationManager mManager;
    private CollaborationsData mData;
    private final List<String> mSearches = new ArrayList<>();
    // What the search finds now, a test can change it (e.g. a channel too new to be found)
    private final Map<String, List<String>> mResults = new HashMap<>(SEARCH_RESULTS);
    private final Map<String, PublishSubject<List<String>>> mHeldSearches = new HashMap<>();
    private boolean mIsSearchFailing;
    // Video id -> the channel that uploaded it. YouTube doesn't tell of the others, as of every card here but where a test says so.
    private final Map<String, String> mUploaderNames = new HashMap<>();
    private final List<String> mAskedVideoIds = new ArrayList<>();
    private final Map<String, PublishSubject<String>> mHeldAsks = new HashMap<>(); // end when the test says
    private String mUploadersReason = "HTTP 401 (www.youtube.com)"; // why it doesn't tell
    private long mNowMs = 1_700_000_000_000L;

    @Before
    public void setUp() {
        Context context = RuntimeEnvironment.getApplication();
        GlobalPreferences.instance(context);
        mData = CollaborationsData.instance(context);
        setMode(mData, CollaborationsData.MODE_SHOW);
        mManager = CollaborationManager.instance(context);
        mManager.resetForTesting(this::search, this::getUploaderName, () -> mNowMs);
    }

    @After
    public void tearDown() {
        LocaleManager.unhold();
        mData.setMode(CollaborationsData.MODE_SHOW);
        getExclusions().setExcluded(FilterExclusionData.FILTER_COLLABORATIONS, "UCsidemen", "Sidemen", false);
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void bothSidesMustBeChannels() {
        assertEquals(Boolean.TRUE, judge(COLLABORATION, "Sidemen", "Jesser").isCollaboration);
        assertEquals(Boolean.FALSE, judge("Live Aid and Friends", "Live Aid").isCollaboration);
        assertEquals(Boolean.FALSE, judge("Friends and Live Aid", "Live Aid").isCollaboration);
    }

    @Test
    public void oneChannelWithAndInItsNameIsNotACollaboration() {
        Map<String, Boolean> known = new HashMap<>();
        known.put(DUO, true);
        known.put("Dan", true);
        known.put("Phil", true);

        assertEquals(Boolean.FALSE, CollaborationManager.judge(DUO, known::get).isCollaboration);
    }

    @Test
    public void namesAreNeededInOrder() {
        Map<String, Boolean> known = new HashMap<>();

        assertEquals(COLLABORATION, CollaborationManager.judge(COLLABORATION, known::get).neededName);

        known.put(COLLABORATION, false);
        assertEquals("Sidemen", CollaborationManager.judge(COLLABORATION, known::get).neededName);

        known.put("Sidemen", true);
        assertEquals("Jesser", CollaborationManager.judge(COLLABORATION, known::get).neededName);

        known.put("Jesser", true);
        Verdict verdict = CollaborationManager.judge(COLLABORATION, known::get);
        assertEquals(Boolean.TRUE, verdict.isCollaboration);
        assertNull(verdict.neededName);
    }

    @Test
    public void secondSideIsSkippedWhenTheFirstIsNoChannel() {
        Map<String, Boolean> known = new HashMap<>();
        known.put("Friends and Live Aid", false);
        known.put("Friends", false);

        assertEquals(Boolean.FALSE, CollaborationManager.judge("Friends and Live Aid", known::get).isCollaboration);
    }

    @Test
    public void eachAndIsTried() {
        // A collaborator with "and" in its own name
        String author = "Rock and Roll and Jesser";
        Map<String, Boolean> known = new HashMap<>();
        known.put(author, false);

        assertEquals("Rock", CollaborationManager.judge(author, known::get).neededName);

        known.put("Rock", false);
        assertEquals("Rock and Roll", CollaborationManager.judge(author, known::get).neededName);

        known.put("Rock and Roll", true);
        known.put("Jesser", true);
        assertEquals(Boolean.TRUE, CollaborationManager.judge(author, known::get).isCollaboration);
    }

    @Test
    public void onlyTheLanguagesAndIsACandidate() {
        assertTrue(CollaborationManager.isCandidate(COLLABORATION));
        assertFalse(CollaborationManager.isCandidate("Sidemen y Jesser"));
        assertFalse(CollaborationManager.isCandidate("Sidemen & Jesser"));
        assertFalse(CollaborationManager.isCandidate("Brandon Andrews"));
        assertFalse(CollaborationManager.isCandidate("Sidemen"));
        assertFalse(CollaborationManager.isCandidate(null));

        // Never looked up
        assertEquals(Boolean.FALSE, CollaborationManager.judge("Sidemen", name -> null).isCollaboration);

        LocaleManager.instance().setLanguage("es-ES");

        assertTrue(CollaborationManager.isCandidate("Sidemen y Jesser"));
        assertFalse(CollaborationManager.isCandidate(COLLABORATION));
    }

    /**
     * The uploader's name and the searches have neither the mark nor the no-break space of the card's
     */
    @Test
    public void collaborationIsToldInAnotherLanguage() {
        LocaleManager.instance().setLanguage("ar");
        String arabic = "\u202bSidemen وJesser";
        setUploader(arabic, "Jesser");

        assertTrue(resolve(arabic));
        assertEquals(Boolean.TRUE, mManager.getCachedResult(arabic));

        LocaleManager.instance().setLanguage("cs");
        String czech = "Sidemen a\u00a0Jesser";

        assertTrue(resolve(czech));
        assertEquals(Arrays.asList(czech, "Sidemen", "Jesser"), mSearches);
        assertEquals(Boolean.TRUE, mManager.getCachedResult(czech));
    }

    /**
     * YouTube ties the last words of the card: the channel's own name has a plain space
     */
    @Test
    public void channelNamesAreAlsoThereWithPlainSpaces() {
        LocaleManager.instance().setLanguage("pt-BR");

        assertEquals(Arrays.asList("Sidemen", "Nick\u00a0DiGiovanni", "Nick DiGiovanni"),
                CollaborationManager.getChannelNames("Sidemen e Nick\u00a0DiGiovanni"));
    }

    @Test
    public void channelNamesAreTheSidesOfEachAnd() {
        assertEquals(Arrays.asList("Sidemen", "Jesser"), CollaborationManager.getChannelNames(COLLABORATION));
        assertEquals(Arrays.asList("Rock", "Roll and Jesser", "Rock and Roll", "Jesser"),
                CollaborationManager.getChannelNames("Rock and Roll and Jesser"));
        assertTrue(CollaborationManager.getChannelNames("Sidemen").isEmpty());
        assertTrue(CollaborationManager.getChannelNames(null).isEmpty());
    }

    @Test
    public void onlyTheExactNameIsAChannel() {
        assertTrue(CollaborationManager.containsName(Arrays.asList("Team Jesser", "JESSER "), "Jesser"));
        assertTrue(CollaborationManager.containsName(Collections.singletonList("Live Aid"), "Live Aid"));
        assertFalse(CollaborationManager.containsName(Arrays.asList("Jesser Gaming", "Team Jesser"), "Jesser"));
        assertFalse(CollaborationManager.containsName(Collections.emptyList(), "Jesser"));
    }

    @Test
    public void namesAreSearchedOnce() {
        assertTrue(resolve(COLLABORATION));
        assertEquals(Arrays.asList(COLLABORATION, "Sidemen", "Jesser"), mSearches);
        assertEquals(Boolean.TRUE, mManager.getCachedResult(COLLABORATION));

        // Known now
        assertTrue(resolve(COLLABORATION));
        assertEquals(3, mSearches.size());
    }

    /**
     * The channel the uploader collaborated with (see AiSListManager)
     */
    @Test
    public void otherSideOfCollaborationIsFound() {
        assertEquals("Jesser", CollaborationManager.getOtherChannelName(COLLABORATION, "sidemen"));
        assertEquals("Sidemen", CollaborationManager.getOtherChannelName(COLLABORATION, "Jesser"));
        assertEquals("Rock and Roll", CollaborationManager.getOtherChannelName("Rock and Roll and Jesser", "Jesser"));
        assertNull(CollaborationManager.getOtherChannelName(COLLABORATION, "MoreSidemen"));
        assertNull(CollaborationManager.getOtherChannelName("Sidemen", "Sidemen"));
        assertNull(CollaborationManager.getOtherChannelName(COLLABORATION, null));
    }

    @Test
    public void namesAreSearchedAtOnce() {
        PublishSubject<List<String>> wholeSearch = PublishSubject.create(); // ends when the test says
        mManager.resetForTesting(query -> COLLABORATION.equals(query) ? wholeSearch : search(query));
        List<Boolean> done = new ArrayList<>();

        mManager.resolve(toCards(COLLABORATION)).subscribe(done::add);

        // The sides don't wait for the whole name
        assertEquals(Arrays.asList("Sidemen", "Jesser"), mSearches);
        assertTrue(done.isEmpty());

        wholeSearch.onNext(SEARCH_RESULTS.get(COLLABORATION));
        wholeSearch.onComplete();

        assertEquals(Collections.singletonList(true), done);
        assertEquals(Boolean.TRUE, mManager.getCachedResult(COLLABORATION));
    }

    /**
     * Its sides are searched together with it: they aren't needed in the end, but they're kept
     */
    @Test
    public void duoChannelIsSearchedWithItsSides() {
        assertTrue(resolve(DUO));

        assertEquals(Arrays.asList(DUO, "Dan", "Phil"), mSearches);
        assertEquals(Boolean.FALSE, mManager.getCachedResult(DUO));
    }

    @Test
    public void namesAreSharedBetweenCards() {
        assertTrue(resolve(COLLABORATION, "Jesser and Sidemen"));

        // "Sidemen" and "Jesser" aren't searched again
        assertEquals(Arrays.asList(COLLABORATION, "Sidemen", "Jesser", "Jesser and Sidemen"), mSearches);
        assertEquals(Boolean.TRUE, mManager.getCachedResult("Jesser and Sidemen"));
    }

    @Test
    public void failedSearchIsNotRepeated() {
        mIsSearchFailing = true;

        // Completes all the same: the cards are shown
        assertTrue(resolve(COLLABORATION));
        assertTrue(resolve(COLLABORATION));

        // Each name once, all at once
        assertEquals(Arrays.asList(COLLABORATION, "Sidemen", "Jesser"), mSearches);
        assertNull(mManager.getCachedResult(COLLABORATION));
    }

    /**
     * YouTube refuses the network, not the name: the names left would only be refused too, each after seconds
     */
    @Test
    public void namesLeftAreNotSearchedOnceOneIsRefused() {
        PublishSubject<List<String>> whole = hold(COLLABORATION);
        PublishSubject<List<String>> sidemen = hold("Sidemen");
        PublishSubject<List<String>> jesser = hold("Jesser");
        PublishSubject<List<String>> duo = hold(DUO);
        List<Boolean> done = new ArrayList<>();
        mManager.resolve(toCards(COLLABORATION, DUO)).subscribe(done::add);

        // "Dan" and "Phil" wait for their turn
        assertEquals(Arrays.asList(COLLABORATION, "Sidemen", "Jesser", DUO), mSearches);

        refuse(whole, 403);
        // The ones running may still answer
        assertTrue(done.isEmpty());
        end(sidemen, "Sidemen");
        end(jesser, "Jesser");
        refuse(duo, 429);

        assertEquals(4, mSearches.size());
        assertEquals(Collections.singletonList(true), done);

        // The answers that came are kept
        mHeldSearches.clear();
        mSearches.clear();
        mNowMs += CollaborationManager.REFUSED_PAUSE_MS;
        assertTrue(resolve(COLLABORATION));
        assertEquals(Collections.singletonList(COLLABORATION), mSearches);
        assertEquals(Boolean.TRUE, mManager.getCachedResult(COLLABORATION));
    }

    @Test
    public void namesAreSearchedAgainAfterTheRefusalsPause() {
        PublishSubject<List<String>> refused = hold(COLLABORATION);
        resolve(COLLABORATION);
        refuse(refused, 403);
        mHeldSearches.clear();
        mSearches.clear();

        // Shown at once, unknown: neither the refused name nor new ones are searched
        mNowMs += CollaborationManager.REFUSED_PAUSE_MS - 1;
        assertTrue(resolve(COLLABORATION, DUO));
        assertTrue(mSearches.isEmpty());
        assertNull(mManager.getCachedResult(COLLABORATION));

        mNowMs += 1;
        assertTrue(resolve(COLLABORATION));
        assertEquals(Collections.singletonList(COLLABORATION), mSearches);
        assertEquals(Boolean.TRUE, mManager.getCachedResult(COLLABORATION));
    }

    /**
     * The clock was wrong when YouTube refused: not paused until then
     */
    @Test
    public void refusalFromTheFutureDoesNotPause() {
        PublishSubject<List<String>> refused = hold(COLLABORATION);
        resolve(COLLABORATION);
        refuse(refused, 403);
        mHeldSearches.clear();

        mNowMs -= 1;
        assertTrue(resolve(COLLABORATION));
        assertEquals(Boolean.TRUE, mManager.getCachedResult(COLLABORATION));
    }

    /**
     * A search that failed on its way says nothing of the others
     */
    @Test
    public void namesLeftAreSearchedAfterAnotherFailure() {
        PublishSubject<List<String>> whole = hold(COLLABORATION);
        hold("Sidemen");
        hold("Jesser");
        hold(DUO);
        mManager.resolve(toCards(COLLABORATION, DUO)).subscribe();
        assertEquals(Arrays.asList(COLLABORATION, "Sidemen", "Jesser", DUO), mSearches);

        whole.onError(new IllegalStateException("fromNullable result is null: timed out (www.youtube.com)"));

        assertEquals(Arrays.asList(COLLABORATION, "Sidemen", "Jesser", DUO, "Dan", "Phil"), mSearches);
    }

    /**
     * Two pages with the same name: the second one's turn for it comes after the first one's answer
     */
    @Test
    public void nameAnotherPageLearnedIsNotSearchedAgain() {
        PublishSubject<List<String>> whole = hold(COLLABORATION);
        PublishSubject<List<String>> sidemen = hold("Sidemen");
        PublishSubject<List<String>> jesser = hold("Jesser");
        PublishSubject<List<String>> duo = hold(DUO);
        PublishSubject<List<String>> dan = hold("Dan");
        List<Boolean> done = new ArrayList<>();
        mManager.resolve(toCards(COLLABORATION, DUO)).subscribe(done::add);
        mManager.resolve(toCards(DUO)).subscribe();
        // "Phil" is the second page's: it doesn't wait for its turn there
        assertEquals(Arrays.asList(COLLABORATION, "Sidemen", "Jesser", DUO, "Dan", "Phil"), mSearches);

        end(whole, COLLABORATION);
        end(sidemen, "Sidemen");
        end(jesser, "Jesser");
        end(duo, DUO);
        end(dan, "Dan");

        assertEquals(6, mSearches.size());
        assertEquals(Collections.singletonList(true), done);
    }

    @Test
    public void runningSearchIsShared() {
        PublishSubject<List<String>> firstSearch = PublishSubject.create(); // ends when the test says
        List<String> started = new ArrayList<>();
        mManager.resetForTesting(query -> {
            started.add(query);
            return COLLABORATION.equals(query) ? firstSearch : search(query);
        });

        List<Boolean> done = new ArrayList<>();
        mManager.resolve(toCards(COLLABORATION)).subscribe(done::add);
        mManager.resolve(toCards(COLLABORATION)).subscribe(done::add);

        assertTrue(done.isEmpty());

        firstSearch.onNext(SEARCH_RESULTS.get(COLLABORATION));
        firstSearch.onComplete();

        assertEquals(Arrays.asList(true, true), done);
        assertEquals(Arrays.asList(COLLABORATION, "Sidemen", "Jesser"), started);
    }

    @Test
    public void knownCollaborationIsHiddenOnlyInPickedSections() {
        learn(COLLABORATION);
        setMode(mData, CollaborationsData.MODE_HIDE);

        VideoGroup home = createGroup(MediaGroup.TYPE_HOME);
        home.add(createVideo("collab", COLLABORATION));
        home.add(createVideo("solo", "Sidemen"));

        VideoGroup gaming = createGroup(MediaGroup.TYPE_GAMING);
        gaming.add(createVideo("collab", COLLABORATION));

        assertEquals(1, home.getSize());
        assertEquals("solo", home.get(0).videoId);
        assertEquals(1, gaming.getSize());
        assertFalse(gaming.get(0).isCollaboration);
    }

    /**
     * One of its channels is excluded from the hiding in the context menu (see FilterExclusionData): the card only has "X and Y"
     */
    @Test
    public void collaborationWithAnExcludedChannelIsMarkedInHideMode() {
        learn(COLLABORATION);
        learn("Phil and Jesser");
        setMode(mData, CollaborationsData.MODE_HIDE);
        getExclusions().setExcluded(FilterExclusionData.FILTER_COLLABORATIONS, "UCsidemen", "Sidemen", true);

        VideoGroup home = createGroup(MediaGroup.TYPE_HOME);
        home.add(createVideo("collab", COLLABORATION));
        home.add(createVideo("other", "Phil and Jesser"));

        assertEquals(1, home.getSize());
        assertEquals("collab", home.get(0).videoId);
        assertTrue(home.get(0).isCollaboration);
    }

    @Test
    public void knownCollaborationIsMarkedInMarkMode() {
        learn(COLLABORATION);
        learn(DUO);
        setMode(mData, CollaborationsData.MODE_MARK);

        VideoGroup home = createGroup(MediaGroup.TYPE_HOME);
        home.add(createVideo("collab", COLLABORATION));
        home.add(createVideo("duo", DUO));

        assertEquals(2, home.getSize());
        assertTrue(home.get(0).isCollaboration);
        assertFalse(home.get(1).isCollaboration);
    }

    @Test
    public void showModeLeavesCollaborationsAlone() {
        learn(COLLABORATION);

        VideoGroup home = createGroup(MediaGroup.TYPE_HOME);
        home.add(createVideo("collab", COLLABORATION));

        assertEquals(1, home.getSize());
        assertFalse(home.get(0).isCollaboration);
    }

    /**
     * The names are looked up before the group is created (see HiddenVideoResolverTest)
     */
    @Test
    public void groupOnlyReadsTheCache() {
        setMode(mData, CollaborationsData.MODE_HIDE);

        VideoGroup home = createGroup(MediaGroup.TYPE_HOME);
        home.add(createVideo("collab", COLLABORATION));

        assertEquals(1, home.getSize());
        assertTrue(mSearches.isEmpty()); // the group only reads the cache
    }

    /**
     * A channel days old isn't found by its name yet (e.g. "Will Tenny" in its first collaboration), later it is
     */
    @Test
    public void newChannelIsFoundOnceItsAnswerIsStale() {
        mResults.put("Jesser", Arrays.asList("Jesser Gaming", "Team Jesser"));
        learn(COLLABORATION);
        assertEquals(Boolean.FALSE, mManager.getCachedResult(COLLABORATION));
        mResults.put("Jesser", SEARCH_RESULTS.get("Jesser"));

        mNowMs += CollaborationManager.RECHECK_MS - 1;
        assertTrue(resolve(COLLABORATION));
        assertTrue(mSearches.isEmpty());

        mNowMs += 1;
        assertTrue(resolve(COLLABORATION));

        // The "not a channel" answers the verdict read
        assertEquals(Arrays.asList(COLLABORATION, "Jesser"), mSearches);
        assertEquals(Boolean.TRUE, mManager.getCachedResult(COLLABORATION));

        // Fresh again
        assertTrue(resolve(COLLABORATION));
        assertEquals(2, mSearches.size());
    }

    @Test
    public void staleAnswersAreSearchedAgainOneAtATimeAfterTheCardsAreShown() {
        mResults.put("Jesser", Collections.singletonList("Jesser Gaming"));
        learn(COLLABORATION);
        mResults.put("Jesser", SEARCH_RESULTS.get("Jesser"));
        mNowMs += CollaborationManager.RECHECK_MS;
        PublishSubject<List<String>> wholeSearch = hold(COLLABORATION);

        // The cards don't wait, a second load doesn't add a search
        assertTrue(resolve(COLLABORATION));
        assertTrue(resolve(COLLABORATION));
        assertEquals(Boolean.FALSE, mManager.getCachedResult(COLLABORATION));
        assertEquals(Collections.singletonList(COLLABORATION), mSearches);

        wholeSearch.onNext(SEARCH_RESULTS.get(COLLABORATION));
        wholeSearch.onComplete();

        assertEquals(Arrays.asList(COLLABORATION, "Jesser"), mSearches);
        assertEquals(Boolean.TRUE, mManager.getCachedResult(COLLABORATION));
    }

    @Test
    public void channelIsNotSearchedAgain() {
        learn(COLLABORATION);
        mNowMs += 10 * CollaborationManager.RECHECK_MS;

        assertTrue(resolve(COLLABORATION));

        // Only the whole name, not a channel
        assertEquals(Collections.singletonList(COLLABORATION), mSearches);
        assertEquals(Boolean.TRUE, mManager.getCachedResult(COLLABORATION));
    }

    @Test
    public void failedSearchKeepsTheStaleAnswer() {
        mResults.put("Jesser", Collections.singletonList("Jesser Gaming"));
        learn(COLLABORATION);
        mNowMs += CollaborationManager.RECHECK_MS;
        mIsSearchFailing = true;

        assertTrue(resolve(COLLABORATION));
        assertTrue(resolve(COLLABORATION));

        // Each once this session, the queue goes on after a failure
        assertEquals(Arrays.asList(COLLABORATION, "Jesser"), mSearches);
        assertEquals(Boolean.FALSE, mManager.getCachedResult(COLLABORATION));
    }

    /**
     * The stale answers left aren't sent into the same refusal: the cards that have them queue them again
     */
    @Test
    public void staleAnswersAreNotSearchedAgainDuringTheRefusalsPause() {
        mResults.put("Jesser", Collections.singletonList("Jesser Gaming"));
        learn(COLLABORATION);
        mResults.put("Jesser", SEARCH_RESULTS.get("Jesser"));
        mNowMs += CollaborationManager.RECHECK_MS;
        PublishSubject<List<String>> wholeSearch = hold(COLLABORATION);
        assertTrue(resolve(COLLABORATION));

        refuse(wholeSearch, 403);
        mHeldSearches.clear();
        assertTrue(resolve(COLLABORATION));
        assertEquals(Collections.singletonList(COLLABORATION), mSearches);
        assertEquals(Boolean.FALSE, mManager.getCachedResult(COLLABORATION));

        mNowMs += CollaborationManager.REFUSED_PAUSE_MS;
        assertTrue(resolve(COLLABORATION));
        assertEquals(Arrays.asList(COLLABORATION, COLLABORATION, "Jesser"), mSearches);
        assertEquals(Boolean.TRUE, mManager.getCachedResult(COLLABORATION));
    }

    @Test
    public void answersAreSavedWithTheirTime() {
        Map<String, Answer> answers = new LinkedHashMap<>();
        answers.put("sidemen", new Answer(true, 5));
        answers.put("jesser", new Answer(false, 7));

        String content = CollaborationManager.writeNames(answers);
        assertEquals("sidemen\t1\t5\njesser\t0\t7\n", content);

        Map<String, Answer> read = new LinkedHashMap<>();
        read.put("jesser", new Answer(true, 9)); // searched while the file was read
        CollaborationManager.readNames(content, read);

        assertEquals(Arrays.asList("jesser", "sidemen"), new ArrayList<>(read.keySet()));
        assertTrue(read.get("sidemen").isChannel);
        assertEquals(5, read.get("sidemen").checkedMs);
        assertTrue(read.get("jesser").isChannel);
        assertEquals(9, read.get("jesser").checkedMs);
    }

    /**
     * Saved before the answers had a time, or with a broken one: its "not a channel" is searched again
     */
    @Test
    public void answerWithoutItsTimeIsStale() {
        Map<String, Answer> read = new LinkedHashMap<>();
        CollaborationManager.readNames("will tenny\t0\nwill tennyson\t1\nbroken\t0\tsoon\nunknown\t3\t5\n\n", read);

        assertTrue(read.get("will tenny").isStale(mNowMs));
        assertFalse(read.get("will tennyson").isStale(mNowMs));
        assertTrue(read.get("broken").isStale(mNowMs));
        assertNull(read.get("unknown"));
    }

    @Test
    public void answerFromTheFutureIsStale() {
        assertTrue(new Answer(false, mNowMs + 1).isStale(mNowMs));
        assertFalse(new Answer(false, mNowMs).isStale(mNowMs));
        assertFalse(new Answer(true, 0).isStale(mNowMs));
    }

    @Test
    public void uploaderTellsTheCollaboration() {
        String guestFirst = "Jesser and Sidemen";
        String andMore = "Sidemen and 2 more"; // the names alone never tell this one: "2 more" is no channel
        setUploader(COLLABORATION, "Sidemen");
        setUploader(guestFirst, "Sidemen");
        setUploader(andMore, "sidemen");

        assertTrue(resolve(COLLABORATION, guestFirst, andMore));

        assertEquals(Boolean.TRUE, mManager.getCachedResult(COLLABORATION));
        assertEquals(Boolean.TRUE, mManager.getCachedResult(guestFirst));
        assertEquals(Boolean.TRUE, mManager.getCachedResult(andMore));
        assertTrue(mSearches.isEmpty());

        // Known now, for good
        mNowMs += 10 * CollaborationManager.RECHECK_MS;
        assertTrue(resolve(COLLABORATION, guestFirst, andMore));
        assertEquals(3, mAskedVideoIds.size());
        assertTrue(mSearches.isEmpty());
    }

    @Test
    public void uploaderTellsTheDuoChannel() {
        setUploader(DUO, DUO);

        assertTrue(resolve(DUO));

        assertEquals(Boolean.FALSE, mManager.getCachedResult(DUO));
        assertTrue(mSearches.isEmpty());
    }

    @Test
    public void uploaderOnNoSideTellsNothing() {
        assertNull(CollaborationManager.tell(COLLABORATION, "MoreSidemen", mNowMs));
        setUploader(COLLABORATION, "MoreSidemen"); // e.g. renamed since

        assertTrue(resolve(COLLABORATION));

        assertEquals(Arrays.asList(COLLABORATION, "Sidemen", "Jesser"), mSearches);
        assertEquals(Boolean.TRUE, mManager.getCachedResult(COLLABORATION));
    }

    /**
     * A plain HTTP 403 too: it's the video's, the uploaders of the others are still asked
     */
    @Test
    public void refusedVideoIsSearchedForAndNotAskedAgain() {
        for (String reason : new String[]{"HTTP 401 (www.youtube.com)", "HTTP 403 (www.youtube.com)", "HTTP 404 (www.youtube.com)"}) {
            mManager.resetForTesting(this::search, this::getUploaderName, () -> mNowMs);
            mSearches.clear();
            mAskedVideoIds.clear();
            mUploadersReason = reason;
            mIsSearchFailing = true;
            setUploader(DUO, DUO);

            assertTrue(resolve(COLLABORATION));
            assertEquals(reason, Arrays.asList(COLLABORATION, "Sidemen", "Jesser"), mSearches);
            assertTrue(resolve(COLLABORATION, DUO));

            assertEquals(reason, Arrays.asList(toVideoId(COLLABORATION), toVideoId(DUO)), mAskedVideoIds);
            assertNull(mManager.getCachedResult(COLLABORATION));
            assertEquals(Boolean.FALSE, mManager.getCachedResult(DUO));
        }
    }

    /**
     * The network is refused, not the video: none is asked for a while, the names are searched for instead
     */
    @Test
    public void refusedUploadersPause() {
        for (String reason : new String[]{"HTTP 429 (www.youtube.com)", "HTTP 403 automated queries (www.youtube.com)"}) {
            mManager.resetForTesting(this::search, this::getUploaderName, () -> mNowMs);
            mSearches.clear();
            mAskedVideoIds.clear();
            mUploaderNames.clear();
            mUploadersReason = reason;
            mIsSearchFailing = true; // the cards stay unknown

            assertTrue(resolve(COLLABORATION));
            assertEquals(reason, Arrays.asList(COLLABORATION, "Sidemen", "Jesser"), mSearches);

            setUploader(COLLABORATION, "Sidemen");
            mNowMs += CollaborationManager.REFUSED_PAUSE_MS - 1;
            assertTrue(resolve(COLLABORATION));
            assertEquals(reason, 1, mAskedVideoIds.size());
            assertNull(mManager.getCachedResult(COLLABORATION));

            mNowMs += 1;
            assertTrue(resolve(COLLABORATION));
            assertEquals(reason, 2, mAskedVideoIds.size());
            assertEquals(reason, Boolean.TRUE, mManager.getCachedResult(COLLABORATION));
        }
    }

    /**
     * As on the network whose signed-out searches were all refused
     */
    @Test
    public void uploadersAreAskedDuringTheSearchesPause() {
        PublishSubject<List<String>> refused = hold(COLLABORATION);
        resolve(COLLABORATION);
        refuse(refused, 403);
        mSearches.clear();
        setUploader(DUO, DUO);
        setUploader("Sidemen and 2 more", "Sidemen");

        assertTrue(resolve(COLLABORATION, DUO, "Sidemen and 2 more"));

        assertTrue(mSearches.isEmpty());
        assertNull(mManager.getCachedResult(COLLABORATION));
        assertEquals(Boolean.FALSE, mManager.getCachedResult(DUO));
        assertEquals(Boolean.TRUE, mManager.getCachedResult("Sidemen and 2 more"));
    }

    @Test
    public void runningAskIsShared() {
        PublishSubject<String> ask = holdAsk(COLLABORATION);
        List<Boolean> done = new ArrayList<>();
        mManager.resolve(toCards(COLLABORATION)).subscribe(done::add);
        mManager.resolve(toCards(COLLABORATION)).subscribe(done::add);

        // The names wait for the uploader
        assertTrue(done.isEmpty());
        assertTrue(mSearches.isEmpty());

        ask.onNext("Sidemen");
        ask.onComplete();

        assertEquals(Arrays.asList(true, true), done);
        assertEquals(1, mAskedVideoIds.size());
        assertTrue(mSearches.isEmpty());
        assertEquals(Boolean.TRUE, mManager.getCachedResult(COLLABORATION));
    }

    /**
     * A playlist's card: its video may be another channel's
     */
    @Test
    public void cardWithoutItsVideoIsSearchedFor() {
        List<Boolean> done = new ArrayList<>();
        mManager.resolve(Collections.singletonMap(COLLABORATION, null)).subscribe(done::add);

        assertEquals(Collections.singletonList(true), done);
        assertTrue(mAskedVideoIds.isEmpty());
        assertEquals(Arrays.asList(COLLABORATION, "Sidemen", "Jesser"), mSearches);
        assertEquals(Boolean.TRUE, mManager.getCachedResult(COLLABORATION));
    }

    /**
     * Another page has the name on a playlist's card, searched for meanwhile: "not a channel" doesn't replace what the uploader told
     */
    @Test
    public void searchDoesNotReplaceWhatTheUploaderTold() {
        String andMore = "Sidemen and 2 more";
        PublishSubject<List<String>> whole = hold(andMore);
        mManager.resolve(Collections.singletonMap(andMore, null)).subscribe();
        setUploader(andMore, "Sidemen");
        assertTrue(resolve(andMore));

        whole.onNext(Collections.singletonList("Sidemen"));
        whole.onComplete();

        assertEquals(Boolean.TRUE, mManager.getCachedResult(andMore));
    }

    /**
     * E.g. "X and 2 more", which the searches alone took for no collaboration
     */
    @Test
    public void staleCardIsToldByItsUploaderFirst() {
        String andMore = "Sidemen and 2 more";
        mManager.resolve(Collections.singletonMap(andMore, null)).subscribe();
        assertEquals(Boolean.FALSE, mManager.getCachedResult(andMore));
        mSearches.clear();
        setUploader(andMore, "Sidemen");

        // Fresh yet
        assertTrue(resolve(andMore));
        assertTrue(mAskedVideoIds.isEmpty());

        mNowMs += CollaborationManager.RECHECK_MS;
        PublishSubject<String> ask = holdAsk(andMore);
        // The card doesn't wait
        assertTrue(resolve(andMore));
        assertEquals(Boolean.FALSE, mManager.getCachedResult(andMore));

        ask.onNext("Sidemen");
        ask.onComplete();

        assertEquals(Boolean.TRUE, mManager.getCachedResult(andMore));
        assertTrue(mSearches.isEmpty());
    }

    @Test
    public void collaborationIsSavedAndNeverStale() {
        Map<String, Answer> answers = new LinkedHashMap<>();
        answers.put("sidemen and jesser", CollaborationManager.tell(COLLABORATION, "Jesser", 5));
        answers.put("dan and phil", CollaborationManager.tell(DUO, DUO, 7));

        String content = CollaborationManager.writeNames(answers);
        assertEquals("sidemen and jesser\t2\t5\ndan and phil\t1\t7\n", content);

        Map<String, Answer> read = new LinkedHashMap<>();
        CollaborationManager.readNames(content, read);
        Answer collaboration = read.get("sidemen and jesser");

        assertTrue(collaboration.isCollaboration);
        assertFalse(collaboration.isChannel);
        assertEquals(5, collaboration.checkedMs);
        assertFalse(collaboration.isStale(mNowMs));
        assertTrue(read.get("dan and phil").isChannel);
        assertFalse(read.get("dan and phil").isCollaboration);
    }

    /**
     * The search of the name ends when the test says
     */
    private PublishSubject<List<String>> hold(String query) {
        PublishSubject<List<String>> search = PublishSubject.create();
        mHeldSearches.put(query, search);
        return search;
    }

    private static void end(PublishSubject<List<String>> search, String query) {
        search.onNext(SEARCH_RESULTS.get(query));
        search.onComplete();
    }

    /**
     * As a search the server refused fails (see RxHelper.NULL_RESULT)
     */
    private static void refuse(PublishSubject<List<String>> search, int httpCode) {
        search.onError(new IllegalStateException("fromNullable result is null: HTTP " + httpCode + " (www.youtube.com)"));
    }

    private Observable<List<String>> search(String query) {
        mSearches.add(query);
        PublishSubject<List<String>> held = mHeldSearches.get(query);

        if (held != null) {
            return held;
        }

        if (mIsSearchFailing) {
            return Observable.error(new IllegalStateException("No network"));
        }

        List<String> names = mResults.get(query);

        return Observable.just(names != null ? names : Collections.emptyList());
    }

    /**
     * The ask for the card's uploader ends when the test says
     */
    private PublishSubject<String> holdAsk(String author) {
        PublishSubject<String> ask = PublishSubject.create();
        mHeldAsks.put(toVideoId(author), ask);
        return ask;
    }

    private void setUploader(String author, String uploader) {
        mUploaderNames.put(toVideoId(author), uploader);
    }

    private Observable<String> getUploaderName(String videoId) {
        mAskedVideoIds.add(videoId);
        PublishSubject<String> held = mHeldAsks.get(videoId);

        if (held != null) {
            return held;
        }

        String uploader = mUploaderNames.get(videoId);

        return uploader != null ? Observable.just(uploader) :
                Observable.error(new IllegalStateException("fromNullable result is null: " + mUploadersReason));
    }

    private static String toVideoId(String author) {
        return "video of " + author;
    }

    /**
     * Each with a video of its own (see CollaborationManager.resolve)
     */
    private static Map<String, String> toCards(String... authors) {
        Map<String, String> cards = new LinkedHashMap<>();

        for (String author : authors) {
            cards.put(author, toVideoId(author));
        }

        return cards;
    }

    /**
     * @return the lookups ended
     */
    private boolean resolve(String... authors) {
        List<Boolean> done = new ArrayList<>();
        mManager.resolve(toCards(authors)).subscribe(done::add);
        return done.equals(Collections.singletonList(true));
    }

    /**
     * Looks the card up, then forgets the searches made
     */
    private void learn(String author) {
        resolve(author);
        mSearches.clear();
    }

    private static Verdict judge(String author, String... channels) {
        List<String> names = Arrays.asList(channels);

        return CollaborationManager.judge(author, name -> names.contains(name));
    }

    private static VideoGroup createGroup(int type) {
        return VideoGroup.from(new BrowseSection(type, "Section", BrowseSection.TYPE_GRID, 0));
    }

    private static FilterExclusionData getExclusions() {
        return FilterExclusionData.instance(RuntimeEnvironment.getApplication());
    }

    private static Video createVideo(String videoId, String author) {
        Video video = new Video();
        video.videoId = videoId;
        video.title = "Video " + videoId;
        video.author = author;
        video.secondTitle = author + " • 5K views • 3 weeks ago";
        return video;
    }

    /**
     * Every section has the mode, but Gaming: left out of the setting (Show)
     */
    private static void setMode(SectionFilterData data, int mode) {
        data.setMode(mode);
        data.setMode(MediaGroup.TYPE_GAMING, SectionFilterData.MODE_SHOW);
    }
}
