package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * What a start's SABR requests met on their way, as rows of its buffering (see InitResends). WE0VWJ64: four starts sat 8.0 s on one
 * request with only "timed out" in their rows, and 35 of 72 were redirected with nothing told of where to.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class InitResendsTest {
    private static final String FROM_URL = "https://rr1---sn-4gxb5u-qo3l.googlevideo.com/videoplayback?expire=1762756396&id=SECRETID"
            + "&mn=sn-4gxb5u-qo3l%2Csn-3c27sn7y&fvip=8&sig=AOq0QJ8SECRET&rn=4";
    private static final String TO_URL = "https://rr4---sn-ab5l6nrr.googlevideo.com/videoplayback?expire=1762756396&id=SECRETID"
            + "&redirect_counter=1&rm=sn-4gxb5u-qo3l&mn=sn-ab5l6nrr&lsig=SECRET2";
    private final long[] mNow = {50_000};

    @Before
    public void setUp() {
        InitResends.resetForTesting(() -> mNow[0]);
    }

    @After
    public void tearDown() {
        InitResends.resetForTesting();
    }

    @Test
    public void aRequestNotSentAgainSpansItsWaitAndSaysWhy() {
        InitResends.onNotResent(null, 8_007, InitResends.REASON_NOT_FIRST);

        List<VideoStart.Stage> stages = InitResends.take(0, 100_000);

        assertEquals(1, stages.size());
        VideoStart.Stage stage = stages.get(0);
        assertEquals("not sent again", stage.name);
        assertEquals("not a start's or a seek's first request", stage.detail);
        assertEquals(1, stage.depth);
        assertEquals(41_993, stage.startMs);
        assertEquals(50_000, stage.endMs);
    }

    /**
     * Where the server sent the stream, and the networks a stream of the URL asked can be started on: what tells whether the next
     * video could have been started there. Hosts and network names only: never the URLs' queries (ids, signatures).
     */
    @Test
    public void aRedirectTellsBothHostsAndTheUrlsNetworksNeverItsQuery() {
        InitResends.onRedirect(null, FROM_URL, TO_URL);

        assertEquals(Collections.singletonList("redirect: rr1---sn-4gxb5u-qo3l.googlevideo.com to rr4---sn-ab5l6nrr.googlevideo.com, "
                + "its networks sn-4gxb5u-qo3l, sn-3c27sn7y"), InitResends.getRowsForTesting());
        String row = InitResends.getRowsForTesting().get(0);
        assertFalse(row, row.contains("SECRET"));
        assertFalse(row, row.contains("?"));
    }

    @Test
    public void aRedirectOfAUrlThatNamesNoNetworksTellsItsHosts() {
        InitResends.onRedirect(null, "https://rr1---sn-a.googlevideo.com/videoplayback",
                "https://rr2---sn-b.googlevideo.com/videoplayback");
        // Nothing to tell of one with no host
        InitResends.onRedirect(null, null, TO_URL);
        InitResends.onRedirect(null, FROM_URL, "not a url");

        assertEquals(Collections.singletonList("redirect: rr1---sn-a.googlevideo.com to rr2---sn-b.googlevideo.com"),
                InitResends.getRowsForTesting());
    }

    @Test
    public void aRedirectFollowedTellsTheHostAskedFirstAndHowLongAgo() {
        InitResends.onRedirectFollowed(null, "r8---sn-3c27sn7y.googlevideo.com", "sn-4gxb5u-qo3l", 125_000);

        assertEquals(Collections.singletonList(
                        "redirect followed: asked r8---sn-3c27sn7y.googlevideo.com first: sn-4gxb5u-qo3l redirected there 2 min ago"),
                InitResends.getRowsForTesting());
    }

    /**
     * A spare connection's row runs from its start to its answer, and names its host with how it ended (see the networking errors'
     * rule): one not answered yet is told as far as the start got
     */
    @Test
    public void aSpareConnectionTellsHowItEndedWithItsHost() {
        InitResends.Note ready = InitResends.onSpareConnection(null, "rr1---sn-a.googlevideo.com");
        mNow[0] += 310;
        ready.onEnded("ready (rr1---sn-a.googlevideo.com)");
        InitResends.Note failed = InitResends.onSpareConnection(null, "rr1---sn-a.googlevideo.com");
        mNow[0] += 5_000;
        failed.onEnded("timed out (rr1---sn-a.googlevideo.com)");
        InitResends.onSpareConnection(null, "rr2---sn-b.googlevideo.com");
        mNow[0] += 40;

        List<VideoStart.Stage> stages = InitResends.take(0, mNow[0]);

        assertEquals(Arrays.asList("ready (rr1---sn-a.googlevideo.com)", "timed out (rr1---sn-a.googlevideo.com)",
                "rr2---sn-b.googlevideo.com, still going"), details(stages));
        assertEquals("spare connection", stages.get(0).name);
        assertEquals(50_000, stages.get(0).startMs);
        assertEquals(50_310, stages.get(0).endMs);
        assertEquals(55_310, stages.get(1).endMs);
        // Still going: to the start's end
        assertEquals(55_310, stages.get(2).startMs);
        assertEquals(55_350, stages.get(2).endMs);
    }

    /**
     * Only the rows of the start's own time: the ones before it are another start's
     */
    @Test
    public void onlyTheRowsOfTheTimeAskedForAreTold() {
        InitResends.onNotResent(null, 1_000, InitResends.REASON_NOT_FIRST);
        mNow[0] += 10_000;
        InitResends.onRedirect(null, FROM_URL, TO_URL);
        mNow[0] += 10_000;
        InitResends.onRedirectFollowed(null, "r8---sn-3c27sn7y.googlevideo.com", "sn-4gxb5u-qo3l", 2_000);

        List<VideoStart.Stage> stages = InitResends.take(55_000, 65_000);

        assertEquals(1, stages.size());
        assertEquals("redirect", stages.get(0).name);
        assertEquals(60_000, stages.get(0).startMs);
        assertEquals(60_000, stages.get(0).endMs);
    }

    /**
     * With the requests sent again, which were the only rows before
     */
    @Test
    public void theNotesComeWithTheRequestsSentAgain() {
        InitResends.onResent(null, 2_500, false, null).onFirstAnswered();
        InitResends.onNotResent(null, 4_000, "timed out before its wait of 5150 ms");

        List<String> rows = InitResends.getRowsForTesting();

        assertEquals(2, rows.size());
        assertTrue(rows.toString(), rows.contains("sent again: no headers, on another connection, the first answered first"));
        assertTrue(rows.toString(), rows.contains("not sent again: timed out before its wait of 5150 ms"));
    }

    @Test
    public void onlyTheLastNotesAreKept() {
        for (int i = 0; i < 40; i++) {
            InitResends.onNotResent(null, 0, "reason " + i);
        }

        List<String> rows = InitResends.getRowsForTesting();

        assertEquals(32, rows.size());
        assertEquals("not sent again: reason 8", rows.get(0));
        assertEquals("not sent again: reason 39", rows.get(31));
    }

    private static List<String> details(List<VideoStart.Stage> stages) {
        List<String> result = new ArrayList<>();

        for (VideoStart.Stage stage : stages) {
            result.add(stage.detail);
        }

        return result;
    }
}
