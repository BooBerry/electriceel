package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.os.Looper;

import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.time.Duration;

import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

/**
 * GBA6VF5G #1, 8NVP9A7A #1: a start's health sample ran 1.6 s late and frames dropped after, with nothing telling what held the main
 * thread. The longest message since the source's prepare is told with a health failure.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class MainThreadHoldsTest {
    private final long[] mNow = {1_000_000};
    private int mSavedEngine;

    @Before
    public void setUp() {
        // Cronet can't load under Robolectric
        mSavedEngine = PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).getPlayerDataSource();
        PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP);
    }

    @After
    public void tearDown() {
        MainThreadHolds.resetForTesting();
        PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).setPlayerDataSource(mSavedEngine);
    }

    @Test
    public void theLongestMessageSinceThePrepareIsTold() {
        MainThreadHolds.onPrepare();
        MainThreadHolds.sClock = () -> mNow[0];

        dispatch("Handler (android.view.Choreographer$FrameHandler) {1a2b3c} android.view.Choreographer$FrameDisplayEventReceiver@4d5e6f: 0",
                16);
        dispatch("Handler (android.app.ActivityThread$H) {7a8b9c} null: 159", 1_628);
        dispatch("Handler (android.os.Handler) {aabbcc} com.example.Ticker@1: 0", 40);

        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_FRAME_DROPS);
        MainThreadHolds.addDetails(failure);

        assertEquals(1_628L, failure.getDetail("mainThreadHoldMs"));
        assertEquals("Handler (android.app.ActivityThread$H) {7a8b9c} null: 159", failure.getDetail("mainThreadHeldBy"));
    }

    /**
     * FBHSKBXY #1, #12, #13: each drop came with a 0.7-1.0 s Choreographer frame on the Allwinner box, and what the screen showed wasn't
     * known; #13 came 44 min in, its hold the start's. What it showed as the hold ended is told, and how long ago that was.
     */
    @Test
    public void aHoldTellsWhatTheScreenShowedAndWhen() {
        String[] ui = {"overlay,controls"};
        MainThreadHolds.UiDescriber describer = () -> ui[0];
        MainThreadHolds.setUiDescriber(describer);
        MainThreadHolds.onPrepare();
        MainThreadHolds.sClock = () -> mNow[0];

        dispatch("Handler (android.view.Choreographer$FrameHandler) {1a2b3c} android.view.Choreographer$FrameDisplayEventReceiver@4d5e6f: 0",
                1_045);
        ui[0] = "video";
        mNow[0] += 7_000;

        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_FRAME_DROPS);
        MainThreadHolds.addDetails(failure);

        assertEquals(1_045L, failure.getDetail("mainThreadHoldMs"));
        assertEquals("overlay,controls", failure.getDetail("mainThreadHoldUi"));
        assertEquals(7_000L, failure.getDetail("mainThreadHoldAgoMs"));
    }

    /**
     * Short ones aren't told
     */
    @Test
    public void shortMessagesArentTold() {
        MainThreadHolds.onPrepare();
        MainThreadHolds.sClock = () -> mNow[0];

        dispatch("Handler (android.os.Handler) {aabbcc} com.example.Ticker@1: 0", 40);

        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_FRAME_DROPS);
        MainThreadHolds.addDetails(failure);

        assertEquals(null, failure.getDetail("mainThreadHoldMs"));
    }

    /**
     * Another source prepared: the hold of the one before is forgotten
     */
    @Test
    public void aPrepareForgetsTheHoldBefore() {
        MainThreadHolds.onPrepare();
        MainThreadHolds.sClock = () -> mNow[0];
        dispatch("Handler (android.app.ActivityThread$H) {7a8b9c} null: 159", 1_628);

        MainThreadHolds.onPrepare();

        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_FRAME_DROPS);
        MainThreadHolds.addDetails(failure);

        assertEquals(null, failure.getDetail("mainThreadHoldMs"));
    }

    /**
     * The looper's lines stop once the watch is over: no printer left for every message after
     */
    @Test
    public void theWatchEnds() {
        MainThreadHolds.onPrepare();

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(MainThreadHolds.WATCH_MS + 1));

        // A dispatch the looper would no longer tell: nothing kept
        MainThreadHolds.sClock = () -> mNow[0];
        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_FRAME_DROPS);
        MainThreadHolds.addDetails(failure);

        assertEquals(null, failure.getDetail("mainThreadHoldMs"));
    }

    /**
     * 35T6R91C: the player screen took 5.1 s and 7.7 s+ at a run's first video. The longest message while it opened is told, the one
     * it's told from (going on) too, without the hash codes.
     */
    @Test
    public void theScreensLongestMessageIsTold() {
        MainThreadHolds.sClock = () -> mNow[0];
        MainThreadHolds.onScreenOpening();

        dispatch("Handler (android.view.Choreographer$FrameHandler) {1a2b3c} android.view.Choreographer$FrameDisplayEventReceiver@4d5e6f: 0",
                1_079);
        dispatch("Handler (android.os.Handler) {aabbcc} com.example.Ticker@1: 0", 40);

        assertEquals("held 1.1 s by Handler (android.view.Choreographer$FrameHandler) android.view.Choreographer$FrameDisplayEventReceiver: 0",
                MainThreadHolds.takeScreenHold());

        MainThreadHolds.onScreenOpening();
        MainThreadHolds.onLine(">>>>> Dispatching to Handler (android.app.ActivityThread$H) {7a8b9c} null: 159");
        mNow[0] += 4_600;

        assertEquals("held 4.6 s by Handler (android.app.ActivityThread$H) null: 159", MainThreadHolds.takeScreenHold());
        // Taken: not watched till the next screen
        assertEquals(null, MainThreadHolds.takeScreenHold());
    }

    /**
     * The screen's watch and the source's are apart: one taken leaves the other's
     */
    @Test
    public void theScreensWatchLeavesTheSourcesHold() {
        MainThreadHolds.sClock = () -> mNow[0];
        MainThreadHolds.onScreenOpening();
        MainThreadHolds.onPrepare();
        dispatch("Handler (android.app.ActivityThread$H) {7a8b9c} null: 159", 1_628);
        MainThreadHolds.takeScreenHold();

        PlayerFailure failure = PlayerFailure.create(RuntimeEnvironment.getApplication(), PlaybackHealth.KIND_FRAME_DROPS);
        MainThreadHolds.addDetails(failure);

        assertEquals(1_628L, failure.getDetail("mainThreadHoldMs"));
    }

    /**
     * HSF08C05: 10-13 messages ran ahead of an open's ready formats, 150 ms more since 32.80.9.5, and the count and the longest one
     * didn't say what they were. Each is told in the order it ran with its time, after what was left of the message the engine came
     * up in.
     */
    @Test
    public void eachMessageAheadOfTheFormatsIsTold() {
        MainThreadHolds.sClock = () -> mNow[0];
        MainThreadHolds.onFormatsWaiting();
        // The message the watch began in goes on for 12 ms: no message of the queue
        mNow[0] += 12;
        MainThreadHolds.onLine("<<<<< Finished to Handler (android.app.ActivityThread$H) {7a8b9c} null: 159");

        dispatch("Handler (android.app.ActivityThread$H) {7a8b9c} null: 114", 3);
        dispatch("Handler (android.view.Choreographer$FrameHandler) {1a2b3c} android.view.Choreographer$FrameDisplayEventReceiver@4d5e6f: 0",
                86);
        dispatch("Handler (android.os.Handler) {aabbcc} com.example.Ticker@1f: 0", 4);

        assertEquals("3 messages before, the longest 86 ms by Handler (android.view.Choreographer$FrameHandler) "
                + "android.view.Choreographer$FrameDisplayEventReceiver: 0; 12 ms left of the engine's message, then ActivityThread$H 114 "
                + "3 ms, Choreographer$FrameHandler Choreographer$FrameDisplayEventReceiver 86 ms, Handler Ticker 4 ms",
                MainThreadHolds.takeFormatsWait());
        // Taken: not watched till the next engine
        assertEquals(null, MainThreadHolds.takeFormatsWait());
    }

    /**
     * Brought at the front of the queue (see VideoLoaderController#takeFormatInfoObserve), nothing runs ahead of the formats but the
     * rest of the engine's own message: that's told, so a start says the wait was that message's
     */
    @Test
    public void formatsBroughtNextTellWhatWasLeftOfTheEnginesMessage() {
        MainThreadHolds.sClock = () -> mNow[0];
        MainThreadHolds.onFormatsWaiting();
        mNow[0] += 35;
        MainThreadHolds.onLine("<<<<< Finished to Handler (android.app.ActivityThread$H) {7a8b9c} null: 159");
        // The message that brings them, going on
        MainThreadHolds.onLine(">>>>> Dispatching to Handler (android.os.Handler) {aabbcc} "
                + "com.liskovsoft.smartyoutubetv2.common.utils.MainFrontHandlerScheduler$ScheduledRunnable@1f: 0");
        mNow[0] += 2;

        assertEquals("no messages before, 35 ms left of the engine's message", MainThreadHolds.takeFormatsWait());
    }

    /**
     * Brought inside the message the watch began in: nothing to tell
     */
    @Test
    public void formatsBroughtInsideTheEnginesMessageTellNothing() {
        MainThreadHolds.sClock = () -> mNow[0];
        MainThreadHolds.onFormatsWaiting();
        mNow[0] += 5;

        assertEquals(null, MainThreadHolds.takeFormatsWait());
    }

    /**
     * A message another watch saw begin (the source's, going on since a video before) is the engine's own too, not one of the queue
     */
    @Test
    public void aMessageBegunBeforeTheFormatsWatchIsTheEnginesOwn() {
        MainThreadHolds.sClock = () -> mNow[0];
        MainThreadHolds.onPrepare();
        MainThreadHolds.onLine(">>>>> Dispatching to Handler (android.app.ActivityThread$H) {7a8b9c} null: 159");
        mNow[0] += 200;
        MainThreadHolds.onFormatsWaiting();
        mNow[0] += 20;
        MainThreadHolds.onLine("<<<<< Finished to Handler (android.app.ActivityThread$H) {7a8b9c} null: 159");
        dispatch("Handler (android.os.Handler) {aabbcc} com.example.Ticker@1f: 0", 4);

        assertEquals("1 message before, the longest 4 ms by Handler (android.os.Handler) com.example.Ticker: 0; 20 ms left of the "
                + "engine's message, then Handler Ticker 4 ms", MainThreadHolds.takeFormatsWait());
    }

    /**
     * The first FORMATS_EACH_MAX are told, the rest counted: a start's row stays a line
     */
    @Test
    public void theMessagesAheadOfTheFormatsAreToldUpToALimit() {
        MainThreadHolds.sClock = () -> mNow[0];
        MainThreadHolds.onFormatsWaiting();

        for (int i = 0; i < MainThreadHolds.FORMATS_EACH_MAX + 7; i++) {
            dispatch("Handler (android.os.Handler) {aabbcc} com.example.Ticker@1f: 0", 1);
        }

        String wait = MainThreadHolds.takeFormatsWait();

        assertEquals(true, wait.startsWith((MainThreadHolds.FORMATS_EACH_MAX + 7) + " messages before, the longest 1 ms by "));
        assertEquals(true, wait.endsWith("Handler Ticker 1 ms, 7 more"));
        assertEquals(MainThreadHolds.FORMATS_EACH_MAX, wait.split("Handler Ticker 1 ms", -1).length - 1);
    }

    /**
     * A message by its handler and what it runs: the what of one without a callback, an Rx task's subscriber, and the looper's own
     * words for one that reads as neither
     */
    @Test
    public void aMessageIsToldByItsHandlerAndWhatItRuns() {
        assertEquals("ActivityThread$H 159", MainThreadHolds.brief("Handler (android.app.ActivityThread$H) {7a8b9c} null: 159"));
        assertEquals("Choreographer$FrameHandler Choreographer$FrameDisplayEventReceiver", MainThreadHolds.brief(
                "Handler (android.view.Choreographer$FrameHandler) {1a2b3c} android.view.Choreographer$FrameDisplayEventReceiver@4d5e6f: 0"));
        assertEquals("Handler HandlerScheduler$ScheduledRunnable (PlaybackPresenter$$ExternalSyntheticLambda3)", MainThreadHolds.brief(
                "Handler (android.os.Handler) {aabbcc} io.reactivex.android.schedulers.HandlerScheduler$ScheduledRunnable@1f: 0 "
                        + "(com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter$$ExternalSyntheticLambda3)"));
        assertEquals("something else", MainThreadHolds.brief("something else"));
        assertEquals("a message not known", MainThreadHolds.brief(null));
    }

    private void dispatch(String message, long heldMs) {
        MainThreadHolds.onLine(">>>>> Dispatching to " + message);
        mNow[0] += heldMs;
        MainThreadHolds.onLine("<<<<< Finished to " + message);
    }
}
