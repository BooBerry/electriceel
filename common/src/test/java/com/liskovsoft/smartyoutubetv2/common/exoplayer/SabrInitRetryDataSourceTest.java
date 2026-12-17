package com.liskovsoft.smartyoutubetv2.common.exoplayer;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.net.Uri;
import android.os.SystemClock;

import androidx.annotation.Nullable;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.source.sabr.GoogleVideoHosts;
import com.google.android.exoplayer2.source.sabr.SabrNextHost;
import com.google.android.exoplayer2.upstream.DataSource;
import com.google.android.exoplayer2.upstream.DataSpec;
import com.google.android.exoplayer2.upstream.Loader;
import com.google.android.exoplayer2.upstream.TransferListener;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.InitResends;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A SABR init request's first try is answered once its first bytes come, not its headers: 98JSRGK2 H99ONpx4W68 had its headers in 13 ms
 * and its body held 8 s ("then 8.0 s for 0 KB") on Cronet's HTTP/3, and the try that cut short only an open that hung waited it out.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SabrInitRetryDataSourceTest {
    private static final byte[] BODY = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10};
    private static final DataSpec INIT = new DataSpec(Uri.parse("https://rr1---sn-test.googlevideo.com/videoplayback"),
            DataSpec.HTTP_METHOD_POST, new byte[] {0}, 0, 0, C.LENGTH_UNSET, null, DataSpec.FLAG_INITIALIZATION);
    private static final DataSpec AFTER_SEEK = new DataSpec(Uri.parse("https://rr1---sn-test.googlevideo.com/videoplayback"),
            DataSpec.HTTP_METHOD_POST, new byte[] {0}, 0, 0, C.LENGTH_UNSET, null, DataSpec.FLAG_AFTER_SEEK);
    /**
     * The request's URL on the stream's next host (see SabrNextHost#moveToNextHost)
     */
    private static final String NEXT_URL = "https://rr2---sn-next.googlevideo.com/videoplayback?rn=2";
    /**
     * Seconds a step of another thread is waited for: only a failing test waits them out
     */
    private static final long WAIT_S = 30;
    /**
     * The first try's wait of a test whose first try answers, or fails, by itself: long past any time a busy machine takes to run its
     * thread, so the test never sees it sent again (ms)
     */
    private static final long LONG_WAIT_MS = 60_000;
    /**
     * A load of the player's, which a request made on its thread is of (see Loader#getCurrentLoadable): one of no kind Connections names
     */
    private static final Loader.Loadable LOADABLE = new Loader.Loadable() {
        @Override
        public void cancelLoad() {
        }

        @Override
        public void load() {
        }
    };
    /**
     * Each source left hanging is released after the test: its open ends, and the pool's thread with it
     */
    private final List<HungSource> mHung = new ArrayList<>();

    @Before
    public void setUp() {
        // The wait a first try that answered after all asked for (see AdaptiveReadTimeout#onInitRetryTooSoon)
        AdaptiveReadTimeout.reset();
        GoogleVideoHosts.clearFailedNetworks();
        InitResends.resetForTesting();
    }

    @After
    public void tearDown() {
        for (HungSource hung : mHung) {
            hung.release();
        }

        Loader.setCurrentLoad(null, null);
        AdaptiveReadTimeout.reset();
        GoogleVideoHosts.clearFailedNetworks();
        // The re-sends told to the start's record (see InitResends): a VideoStarts test reads them
        InitResends.resetForTesting();
    }

    @Test
    public void aBodyHeldAfterItsHeadersIsSentAgain() throws Exception {
        FakeSource held = new FakeSource(true);
        FakeSource answering = new FakeSource(false);
        DataSource source = SabrInitRetryDataSource.create(factory(held, answering), 200);

        source.open(INIT);

        assertArrayEquals(BODY, readAll(source));
        assertEquals(1, answering.mOpens);
        source.close();
        held.release();
    }

    @Test
    public void aBodyThatComesIsReadWhole() throws Exception {
        FakeSource answering = new FakeSource(false);
        FakeSource unused = new FakeSource(false);
        DataSource source = SabrInitRetryDataSource.create(factory(answering, unused), LONG_WAIT_MS);

        source.open(INIT);

        // A read smaller than what was read ahead: the rest after it
        byte[] buffer = new byte[3];
        assertEquals(3, source.read(buffer, 0, 3));
        assertArrayEquals(new byte[] {1, 2, 3}, buffer);
        ByteArrayOutputStream rest = new ByteArrayOutputStream();
        rest.write(buffer, 0, 3);
        rest.write(readAll(source));
        assertArrayEquals(BODY, rest.toByteArray());
        assertEquals(0, unused.mOpens);
        source.close();
    }

    /**
     * A first try with no headers (no connection, or one stuck in TLS) is sent again on the stream's next host, the same request
     * otherwise: on the same host it hung as the first did (GCGHXXNM lU4CBJN8QJc and F9roB6vIFBw: server 1 dead, server 2 answered in
     * 92-137 ms)
     */
    @Test
    public void anInitWithNoHeadersIsSentAgainOnTheNextHost() throws Exception {
        FakeSource answering = new FakeSource(false);
        DataSource source = SabrInitRetryDataSource.create(factory(hung(true), answering), 200);
        List<String> moves = new ArrayList<>();
        ((SabrNextHost.Receiver) source).setNextHost(url -> {
            moves.add(url);
            return NEXT_URL;
        });

        source.open(INIT);

        assertEquals(Collections.singletonList(INIT.uri.toString()), moves);
        DataSpec sent = answering.mOpenedSpec;
        assertEquals(Uri.parse(NEXT_URL), sent.uri);
        assertEquals(DataSpec.HTTP_METHOD_POST, sent.httpMethod);
        assertArrayEquals(INIT.httpBody, sent.httpBody);
        assertTrue(sent.isFlagSet(DataSpec.FLAG_INITIALIZATION));
        assertArrayEquals(BODY, readAll(source));
        source.close();
    }

    /**
     * A first try whose headers came, its body held, is sent again on the next host too: the same host held the try after it as well
     * (ZDE2XT95 wHkQTZDTu3A, BPK85E69 phSAiVI8BNY). Sent again where it was: one with no headers whose stream didn't move (offline, no
     * other host, see DefaultSabrChunkSource#moveToNextHost) or couldn't.
     */
    @Test
    public void aTryWithItsBodyHeldIsSentAgainOnTheNextHostAndWhereItWasWhenTheStreamDidntMove() throws Exception {
        FakeSource held = new FakeSource(true);
        FakeSource nextHost = new FakeSource(false);
        DataSource source = SabrInitRetryDataSource.create(factory(held, nextHost), 200);
        List<String> moves = new ArrayList<>();
        ((SabrNextHost.Receiver) source).setNextHost(url -> {
            moves.add(url);
            return NEXT_URL;
        });

        source.open(INIT);

        assertEquals(Collections.singletonList(INIT.uri.toString()), moves);
        assertEquals(Uri.parse(NEXT_URL), nextHost.mOpenedSpec.uri);
        source.close();
        held.release();

        SabrNextHost[] noMoves = {url -> null, url -> {
            throw new IllegalStateException("No manifest");
        }};

        for (SabrNextHost noMove : noMoves) {
            FakeSource again = new FakeSource(false);
            DataSource unmoved = SabrInitRetryDataSource.create(factory(hung(true), again), 200);
            ((SabrNextHost.Receiver) unmoved).setNextHost(noMove);

            unmoved.open(INIT);

            assertEquals(INIT.uri, again.mOpenedSpec.uri);
            assertArrayEquals(BODY, readAll(unmoved));
            unmoved.close();
        }
    }

    /**
     * The first media request after a seek is sent again the same way when its headers don't come: the playback waits for it as a start
     * waits for its init (Q3MW53RV #1: both loads after a seek unopened for 6.8 s and 9.6 s, the stall called 21 s in)
     */
    @Test
    public void theFirstMediaRequestAfterASeekWithNoHeadersIsSentAgainOnTheNextHost() throws Exception {
        FakeSource answering = new FakeSource(false);
        DataSource source = SabrInitRetryDataSource.create(factory(hung(true), answering), 200);
        ((SabrNextHost.Receiver) source).setNextHost(url -> NEXT_URL);

        source.open(AFTER_SEEK);

        assertEquals(Uri.parse(NEXT_URL), answering.mOpenedSpec.uri);
        assertTrue(answering.mOpenedSpec.isFlagSet(DataSpec.FLAG_AFTER_SEEK));
        assertArrayEquals(BODY, readAll(source));
        source.close();
    }

    /**
     * 8JH4YXGS fnM715jBiUg: a start's first audio and video chunks had their headers in 12-21 ms on HTTP/3, then "4.0 s for 0 KB", and
     * the start never played. As an init's, its answer is its first bytes: a body held is sent again, on a try of its own.
     */
    @Test
    public void theFirstMediaRequestWithItsBodyHeldIsSentAgain() throws Exception {
        FakeSource bodyHeld = new FakeSource(true);
        FakeSource answering = new FakeSource(false);
        DataSource source = SabrInitRetryDataSource.create(factory(bodyHeld, answering), 200);

        try {
            source.open(AFTER_SEEK);

            assertEquals(1, bodyHeld.mOpens);
            assertNotSame(Thread.currentThread(), bodyHeld.mOpenThread);
            assertEquals(1, answering.mOpens);
            assertArrayEquals(BODY, readAll(source));
            source.close();
        } finally {
            bodyHeld.release();
        }
    }

    /**
     * Its first bytes in time: read whole from the first try, as an init's
     */
    @Test
    public void theFirstMediaRequestWhoseBodyComesIsReadWhole() throws Exception {
        FakeSource answering = new FakeSource(false);
        FakeSource unused = new FakeSource(false);
        DataSource source = SabrInitRetryDataSource.create(factory(answering, unused), 200);

        source.open(AFTER_SEEK);

        assertArrayEquals(BODY, readAll(source));
        assertEquals(0, unused.mOpens);
        source.close();
    }

    /**
     * A first try moved off its host that answered after all, before the try sent again did: the host answers, slowly. The move marked
     * its network failed (see SabrCdnSelector#maybeAdvance): it's skipped no more by the next playbacks of this run.
     */
    @Test
    public void aHostMovedOffThatAnsweredFirstIsntSkipped() throws Exception {
        HungSource slow = hung(true);
        HungSource nextHost = hung(true);
        DataSource source = SabrInitRetryDataSource.create(factory(slow, nextHost), 200);
        ((SabrNextHost.Receiver) source).setNextHost(url -> NEXT_URL);
        GoogleVideoHosts.markNetworkFailed(INIT.uri.toString());
        // Asked once, at the first mark, check or clear after it's set: here the clear's, under the lock that the check below waits on
        CountDownLatch cleared = new CountDownLatch(1);
        GoogleVideoHosts.setStore(new GoogleVideoHosts.Store() {
            @Override
            public void onNetworkFailed(String network) {
            }

            @Override
            public Map<String, Long> getFailedAgoMs() {
                cleared.countDown();
                return Collections.emptyMap();
            }
        });
        Load load = new Load(source, INIT);
        load.start();
        assertTrue(nextHost.mOpening.await(WAIT_S, TimeUnit.SECONDS));
        assertEquals(Uri.parse(NEXT_URL), nextHost.mOpenedSpec.uri);

        slow.release();

        assertTrue(cleared.await(WAIT_S, TimeUnit.SECONDS));
        assertFalse(GoogleVideoHosts.isNetworkFailed(INIT.uri.toString()));
        nextHost.release();
        assertNull(load.end());
    }

    /**
     * The load cancelled while its first try waits (e.g. a seek, the loader interrupts its thread): the try's open is interrupted too.
     * Cronet's waits for its connection otherwise, holding its request and the pool's thread till the connect timeout, and no call
     * cancel reaches it as OkHttp's (see CancelableCalls).
     */
    @Test
    public void aLoadCancelledWhileItsFirstTryWaitsInterruptsIt() throws Exception {
        HungSource unanswered = hung(true);
        DataSource source = SabrInitRetryDataSource.create(factory(unanswered, new FakeSource(false)), 10_000);
        Load load = new Load(source, INIT);
        load.start();
        assertTrue(unanswered.mOpening.await(WAIT_S, TimeUnit.SECONDS));

        load.interrupt();

        assertTrue(load.end() instanceof InterruptedIOException);
        assertTrue(unanswered.mInterrupted.await(WAIT_S, TimeUnit.SECONDS));
    }

    /**
     * Cancelled while the try sent again opens: the first try's open, still waiting, is interrupted as well
     */
    @Test
    public void aLoadCancelledWhileItsSecondTryOpensInterruptsTheFirst() throws Exception {
        HungSource first = hung(true);
        HungSource second = hung(true);
        // The third: the source of the requests after it, both tries still on their threads
        DataSource source = SabrInitRetryDataSource.create(factory(first, second, new FakeSource(false)), 200);
        Load load = new Load(source, INIT);
        load.start();
        assertTrue(second.mOpening.await(WAIT_S, TimeUnit.SECONDS));

        load.interrupt();

        assertTrue(load.end() instanceof InterruptedIOException);
        // Each on a thread of its own, interrupted from the load's
        assertTrue(second.mInterrupted.await(WAIT_S, TimeUnit.SECONDS));
        assertTrue(first.mInterrupted.await(WAIT_S, TimeUnit.SECONDS));
    }

    /**
     * WE0VWJ64 12-16 13:44:22: a video init's first try answered 0.9 s after it was sent again, its answer was dropped, and the start
     * waited 8.0 s for the second try, which never answered. The one that answers first is read.
     */
    @Test
    public void aFirstTryThatAnswersBeforeTheOneSentAgainIsTheOneRead() throws Exception {
        HungSource slow = hung(true);
        HungSource never = hung(true);
        DataSource source = SabrInitRetryDataSource.create(factory(slow, never), 200);
        Load load = new Load(source, INIT);
        load.start();
        assertTrue(never.mOpening.await(WAIT_S, TimeUnit.SECONDS));

        slow.release();

        assertNull(load.end());
        assertArrayEquals(BODY, readAll(source));
        assertEquals(Collections.singletonList("sent again: no headers, on another connection, the first answered first"),
                InitResends.getRowsForTesting());
        // Closed by the caller, as any source it reads: the one sent again is left to end, and closes itself
        source.close();
        assertEquals(1, slow.mCloses.get());
        assertEquals(0, never.mCloses.get());
        never.release();
        assertTrue(never.mClosed.await(WAIT_S, TimeUnit.SECONDS));
    }

    /**
     * Before, one first try that answered after all left none cut short for 10 minutes, and the next request that went unanswered
     * waited the engine's whole timeout (WE0VWJ64: 8.0 s, four starts). The wait is lengthened instead, and the next one is sent
     * again all the same.
     */
    @Test
    public void aFirstTryThatAnsweredAfterAllLengthensTheWaitAndTheNextIsStillSentAgain() throws Exception {
        HungSource slow = hung(true);
        HungSource never = hung(true);
        DataSource source = SabrInitRetryDataSource.create(factory(slow, never), 200);
        Load load = new Load(source, INIT);
        load.start();
        assertTrue(never.mOpening.await(WAIT_S, TimeUnit.SECONDS));
        // The test's clock stands still by itself: its answer comes 400 ms after it was made
        SystemClock.sleep(400);
        slow.release();
        assertNull(load.end());
        source.close();

        long waitMs = AdaptiveReadTimeout.getInitRetryMs(200);
        assertEquals("Half as long again as its answer took", 600, waitMs);

        FakeSource answering = new FakeSource(false);
        DataSource next = SabrInitRetryDataSource.create(factory(hung(true), answering), 200);

        next.open(INIT);

        assertEquals(1, answering.mOpens);
        assertArrayEquals(BODY, readAll(next));
        next.close();
    }

    /**
     * A first try that fails while the one sent again goes on says nothing more: the second is the one waited for, and read
     */
    @Test
    public void aFirstTryThatFailsMeanwhileLeavesTheSecondWaitedFor() throws Exception {
        HungSource failing = hung(false);
        HungSource second = hung(true);
        DataSource source = SabrInitRetryDataSource.create(factory(failing, second), 200);
        Load load = new Load(source, INIT);
        load.start();
        assertTrue(second.mOpening.await(WAIT_S, TimeUnit.SECONDS));

        failing.release();
        assertTrue(failing.mClosed.await(WAIT_S, TimeUnit.SECONDS));
        second.release();

        assertNull(load.end());
        assertArrayEquals(BODY, readAll(source));
        assertEquals(Collections.singletonList("sent again: no headers, on another connection"), InitResends.getRowsForTesting());
        source.close();
    }

    /**
     * The try sent again failing is the load's failure, as before: the loader tries again on a new connection
     */
    @Test
    public void theSecondTrysFailureIsTheLoads() throws Exception {
        HungSource first = hung(true);
        IOException refused = new IOException("refused");
        DataSource source = SabrInitRetryDataSource.create(factory(first, new FailingSource(refused)), 200);
        Load load = new Load(source, INIT);
        load.start();

        assertEquals(refused, load.end());
        // The next request has a source that no thread uses: not the first try's, still opening
        first.release();
        assertTrue(first.mClosed.await(WAIT_S, TimeUnit.SECONDS));
    }

    /**
     * WE0VWJ64: four starts sat 8.0 s on one request, and their rows had only "timed out". A request that isn't one that's sent again
     * says so with its timeout.
     */
    @Test
    public void aRequestThatIsntSentAgainSaysWhyWhenItTimesOut() throws Exception {
        Loader.setCurrentLoad(LOADABLE, Thread.currentThread());
        DataSpec later = new DataSpec(INIT.uri, DataSpec.HTTP_METHOD_POST, new byte[] {0}, 0, 0, C.LENGTH_UNSET, null, 0);
        DataSource source = SabrInitRetryDataSource.create(factory(new FailingSource(new SocketTimeoutException("timeout"))), 200);

        try {
            source.open(later);
            fail("Timed out");
        } catch (SocketTimeoutException expected) {
            // The engine's
        }

        assertEquals(Collections.singletonList("not sent again: not a start's or a seek's first request"),
                InitResends.getRowsForTesting());
    }

    /**
     * Another failure than a timeout is told by its own row (see LoadErrors), and one of no load (e.g. a segment asked for ahead)
     * isn't a start's
     */
    @Test
    public void onlyALoadsTimeoutSaysWhyItWasntSentAgain() throws Exception {
        DataSpec later = new DataSpec(INIT.uri, DataSpec.HTTP_METHOD_POST, new byte[] {0}, 0, 0, C.LENGTH_UNSET, null, 0);

        try {
            SabrInitRetryDataSource.create(factory(new FailingSource(new SocketTimeoutException("timeout"))), 200).open(later);
            fail("Timed out");
        } catch (SocketTimeoutException expected) {
            // No load on this thread
        }

        Loader.setCurrentLoad(LOADABLE, Thread.currentThread());

        try {
            SabrInitRetryDataSource.create(factory(new FailingSource(new IOException("HTTP 403"))), 200).open(later);
            fail("Refused");
        } catch (IOException expected) {
            // Not a timeout
        }

        assertEquals(Collections.emptyList(), InitResends.getRowsForTesting());
    }

    /**
     * The engine gave up on a first try before the wait for it ended (its 4 s against a wait fitted to a slow path): not sent again,
     * and said so
     */
    @Test
    public void aFirstTryThatTimesOutBeforeItsWaitSaysSo() throws Exception {
        Loader.setCurrentLoad(LOADABLE, Thread.currentThread());
        DataSource source = SabrInitRetryDataSource.create(factory(new FailingSource(new SocketTimeoutException("timeout"))),
                LONG_WAIT_MS);

        try {
            source.open(INIT);
            fail("Timed out");
        } catch (SocketTimeoutException expected) {
            // The engine's
        }

        assertEquals(Collections.singletonList("not sent again: timed out before its wait of 60000 ms"), InitResends.getRowsForTesting());
    }

    /**
     * 4PPT8PRE: each start's first media requests opened a new connection (84-340 ms through its VPN) right after the init requests
     * ended, their own dropped with the answer cut at its init segment. A spare one is made beside each init request, once a host.
     */
    @Test
    public void anInitRequestGetsASpareConnectionOnceAHost() throws Exception {
        List<Uri> spares = new ArrayList<>();
        DataSource source = SabrInitRetryDataSource.create(
                factory(new FakeSource(false)), LONG_WAIT_MS, spares::add);

        source.open(INIT);
        source.close();
        // Asked again (e.g. its first answer had no init segment): the same host
        source.open(INIT);
        source.close();
        // A media request's answer is read to its end: its connection is kept
        source.open(AFTER_SEEK);
        source.close();

        assertEquals(Collections.singletonList(INIT.uri), spares);

        // Sent elsewhere by a redirect: the first media request goes there
        DataSpec redirected = INIT.withUri(Uri.parse(NEXT_URL));
        source.open(redirected);
        source.close();

        assertEquals(Arrays.asList(INIT.uri, redirected.uri), spares);
    }

    /**
     * On a path whose connections are slow to make the init answer is read whole and its connection kept (see
     * SabrExtractorInput#setInitReadPolicy): no spare one
     */
    @Test
    public void noSpareConnectionWhileTheInitAnswerIsReadWhole() throws Exception {
        List<Uri> spares = new ArrayList<>();
        AdaptiveReadTimeout.onConnected(AdaptiveReadTimeout.SLOW_CONNECT_MS);
        DataSource source = SabrInitRetryDataSource.create(factory(new FakeSource(false)), LONG_WAIT_MS, spares::add);

        source.open(INIT);
        source.close();

        assertEquals(Collections.emptyList(), spares);
    }

    /**
     * A spare connection that can't be made leaves the request as it was
     */
    @Test
    public void aSpareConnectionThatFailsToStartDoesntFailTheRequest() throws Exception {
        DataSource source = SabrInitRetryDataSource.create(factory(new FakeSource(false)), LONG_WAIT_MS, uri -> {
            throw new IllegalStateException("No client");
        });

        source.open(INIT);

        assertArrayEquals(BODY, readAll(source));
        source.close();
    }

    /**
     * A stream started on its other host for the redirects before it (see SabrCdnSelector) says so with its first init request
     */
    @Test
    public void aStreamStartedWhereTheLastWasRedirectedSaysSoOnce() throws Exception {
        GoogleVideoHosts.markNetworkRedirected("https://rr3---sn-first.googlevideo.com/videoplayback", INIT.uri.toString());
        GoogleVideoHosts.onRedirectFollowed(INIT.uri.toString(),
                GoogleVideoHosts.getRedirectEnd("https://rr3---sn-first.googlevideo.com/videoplayback"));
        DataSource source = SabrInitRetryDataSource.create(factory(new FakeSource(false)), LONG_WAIT_MS);

        source.open(INIT);
        source.close();
        source.open(INIT);
        source.close();

        assertEquals(Collections.singletonList(
                        "redirect followed: asked rr1---sn-test.googlevideo.com first: sn-first redirected there 0 s ago"),
                InitResends.getRowsForTesting());
    }

    /**
     * A first try that ended while the try sent again opened, and the load cancelled then: it was closed when it ended, and the cancel
     * doesn't close it again (see Attempt#abandon)
     */
    @Test
    public void aFirstTryThatEndedIsClosedOnceWhenTheLoadIsCancelled() throws Exception {
        HungSource first = hung(false);
        HungSource second = hung(true);
        // The third: the source of the requests after it, both tries still on their threads
        DataSource source = SabrInitRetryDataSource.create(factory(first, second, new FakeSource(false)), 200);
        Load load = new Load(source, INIT);
        load.start();
        assertTrue(second.mOpening.await(WAIT_S, TimeUnit.SECONDS));
        first.release();
        assertTrue(first.mClosed.await(WAIT_S, TimeUnit.SECONDS));

        load.interrupt();

        assertTrue(load.end() instanceof InterruptedIOException);
        assertEquals(1, first.mCloses.get());
    }

    /**
     * OkHttp's open interrupted by the cancel throws InterruptedException, though no Java open declares it (its Kotlin declares
     * none): the first try ends as an interrupted open, closed as abandoned, and the pool's thread lives. 9M7RCJD9 #1: it escaped
     * Attempt#run and ended the app.
     */
    @Test
    public void anUndeclaredInterruptOfTheFirstTryDoesntEscapeItsThread() throws Exception {
        List<Throwable> uncaught = Collections.synchronizedList(new ArrayList<>());
        Thread.UncaughtExceptionHandler before = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, e) -> uncaught.add(e));

        try {
            HungSource unanswered = hung(true);
            unanswered.mIsUndeclaredInterrupt = true;
            DataSource source = SabrInitRetryDataSource.create(factory(unanswered, new FakeSource(false)), 10_000);
            Load load = new Load(source, INIT);
            load.start();
            assertTrue(unanswered.mOpening.await(WAIT_S, TimeUnit.SECONDS));

            load.interrupt();

            assertTrue(load.end() instanceof InterruptedIOException);
            assertTrue(unanswered.mInterrupted.await(WAIT_S, TimeUnit.SECONDS));
            assertTrue("Closed as abandoned", unanswered.mClosed.await(WAIT_S, TimeUnit.SECONDS));
            assertEquals(Collections.emptyList(), uncaught);
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before);
        }
    }

    /**
     * Its sources, one for each the data source makes, in order
     */
    private static DataSource.Factory factory(DataSource... sources) {
        List<DataSource> left = Collections.synchronizedList(new ArrayList<>(Arrays.asList(sources)));
        return () -> left.remove(0);
    }

    /**
     * @param isAnswering when released: its headers then its body come, else its open fails
     */
    private HungSource hung(boolean isAnswering) {
        HungSource hung = new HungSource(isAnswering);
        mHung.add(hung);
        return hung;
    }

    private static byte[] readAll(DataSource source) throws IOException {
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        byte[] buffer = new byte[4];
        int read;

        while ((read = source.read(buffer, 0, buffer.length)) != C.RESULT_END_OF_INPUT) {
            result.write(buffer, 0, read);
        }

        return result.toByteArray();
    }

    /**
     * Its headers come at once; its body is BODY, or held till it's released
     */
    private static final class FakeSource implements DataSource {
        private final boolean mIsHeld;
        private final CountDownLatch mRelease = new CountDownLatch(1);
        private volatile int mOpens;
        @Nullable
        private volatile DataSpec mOpenedSpec;
        @Nullable
        private volatile Thread mOpenThread;
        private int mPosition;

        FakeSource(boolean isHeld) {
            mIsHeld = isHeld;
        }

        void release() {
            mRelease.countDown();
        }

        @Override
        public void addTransferListener(TransferListener transferListener) {
        }

        @Override
        public long open(DataSpec dataSpec) {
            mOpens++;
            mOpenedSpec = dataSpec;
            mOpenThread = Thread.currentThread();
            mPosition = 0;
            return C.LENGTH_UNSET;
        }

        @Override
        public int read(byte[] buffer, int offset, int readLength) throws IOException {
            if (mIsHeld) {
                try {
                    mRelease.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }

                throw new IOException("Held, then closed");
            }

            if (mPosition >= BODY.length) {
                return C.RESULT_END_OF_INPUT;
            }

            int length = Math.min(readLength, BODY.length - mPosition);
            System.arraycopy(BODY, mPosition, buffer, offset, length);
            mPosition += length;

            return length;
        }

        @Nullable
        @Override
        public Uri getUri() {
            return INIT.uri;
        }

        @Override
        public Map<String, List<String>> getResponseHeaders() {
            return Collections.emptyMap();
        }

        @Override
        public void close() {
        }
    }

    /**
     * Its open fails at once with the error given
     */
    private static final class FailingSource implements DataSource {
        private final IOException mError;

        FailingSource(IOException error) {
            mError = error;
        }

        @Override
        public void addTransferListener(TransferListener transferListener) {
        }

        @Override
        public long open(DataSpec dataSpec) throws IOException {
            throw mError;
        }

        @Override
        public int read(byte[] buffer, int offset, int readLength) {
            return C.RESULT_END_OF_INPUT;
        }

        @Nullable
        @Override
        public Uri getUri() {
            return null;
        }

        @Override
        public Map<String, List<String>> getResponseHeaders() {
            return Collections.emptyMap();
        }

        @Override
        public void close() {
        }
    }

    /**
     * No headers till it's released, as a host that doesn't answer: then they come and its body is BODY, or its open fails. Its open
     * interrupted throws an InterruptedIOException with the thread's interrupt kept, as Cronet's does (see CronetDataSource#open).
     */
    private static final class HungSource implements DataSource {
        private final boolean mIsAnswering;
        private final CountDownLatch mRelease = new CountDownLatch(1);
        private final CountDownLatch mOpening = new CountDownLatch(1);
        private final CountDownLatch mInterrupted = new CountDownLatch(1);
        private final CountDownLatch mClosed = new CountDownLatch(1);
        private final AtomicInteger mCloses = new AtomicInteger();
        @Nullable
        private volatile DataSpec mOpenedSpec;
        private int mPosition;
        /**
         * Its open interrupted throws the InterruptedException, undeclared, as OkHttp's Kotlin does
         */
        private volatile boolean mIsUndeclaredInterrupt;

        HungSource(boolean isAnswering) {
            mIsAnswering = isAnswering;
        }

        void release() {
            mRelease.countDown();
        }

        @Override
        public void addTransferListener(TransferListener transferListener) {
        }

        @Override
        public long open(DataSpec dataSpec) throws IOException {
            mOpenedSpec = dataSpec;
            mOpening.countDown();

            try {
                if (!mRelease.await(10, TimeUnit.SECONDS)) {
                    throw new IOException("Never answered");
                }
            } catch (InterruptedException e) {
                mInterrupted.countDown();

                if (mIsUndeclaredInterrupt) {
                    // As OkHttp's FastFallbackExchangeFinder#awaitTcpConnect: the InterruptedException itself
                    SabrInitRetryDataSourceTest.<RuntimeException>throwUndeclared(e);
                }

                Thread.currentThread().interrupt();
                throw new InterruptedIOException("Interrupted while opening");
            }

            if (!mIsAnswering) {
                throw new IOException("Released, then failed");
            }

            mPosition = 0;
            return C.LENGTH_UNSET;
        }

        @Override
        public int read(byte[] buffer, int offset, int readLength) {
            if (mPosition >= BODY.length) {
                return C.RESULT_END_OF_INPUT;
            }

            int length = Math.min(readLength, BODY.length - mPosition);
            System.arraycopy(BODY, mPosition, buffer, offset, length);
            mPosition += length;

            return length;
        }

        @Nullable
        @Override
        public Uri getUri() {
            DataSpec opened = mOpenedSpec;
            return opened != null ? opened.uri : null;
        }

        @Override
        public Map<String, List<String>> getResponseHeaders() {
            return Collections.emptyMap();
        }

        @Override
        public void close() {
            mCloses.incrementAndGet();
            mClosed.countDown();
        }
    }

    /**
     * Throws a checked exception the method doesn't declare, as Kotlin code may
     */
    @SuppressWarnings("unchecked")
    private static <T extends Throwable> void throwUndeclared(Throwable e) throws T {
        throw (T) e;
    }

    /**
     * The load's thread: its open, cancelled by an interrupt as the loader cancels a load (see Loader#cancelLoading)
     */
    private static final class Load extends Thread {
        private final DataSource mSource;
        private final DataSpec mDataSpec;
        @Nullable
        private volatile Exception mError;

        Load(DataSource source, DataSpec dataSpec) {
            super("Load");
            mSource = source;
            mDataSpec = dataSpec;
        }

        @Override
        public void run() {
            try {
                mSource.open(mDataSpec);
            } catch (IOException | RuntimeException e) {
                mError = e;
            }
        }

        /**
         * @return what its open threw, null for none
         */
        @Nullable
        Exception end() throws InterruptedException {
            join(TimeUnit.SECONDS.toMillis(WAIT_S));
            assertFalse("Its open ended", isAlive());

            return mError;
        }
    }
}
