package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * A failed /next answer's body is kept as its text: what the server said (NBFFQG45's 403s had none of it)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class NextRequestsTest {
    private static final long WALL_TS = 1_795_125_600_000L;

    @After
    public void tearDown() {
        NextRequests.resetForTesting();
    }

    @Test
    public void aJsonErrorIsKeptWithItsSpacesMadeOne() {
        assertEquals("{ \"error\": { \"code\": 403, \"message\": \"The caller does not have permission\" } }",
                NextRequests.bodyText("{\n  \"error\": {\n    \"code\": 403,\n    \"message\": \"The caller does not have permission\"\n  }\n}\n",
                        "application/json"));
    }

    /**
     * A page in place of the answer: its text, not its markup, its scripts and styles
     */
    @Test
    public void anHtmlPageIsKeptAsItsText() {
        String page = "<!DOCTYPE html><html><head><title>Sorry...</title><style>body { color: red }</style>"
                + "<script>var a = '<b>';</script></head><body><p>We&#39;re sorry, but your computer &amp; network may be sending "
                + "automated queries.</p><div>IP address: 203.0.113.7</div></body></html>";

        assertEquals("Sorry... We're sorry, but your computer & network may be sending automated queries. IP address: <ip>",
                NextRequests.bodyText(page, "text/html"));
    }

    /**
     * The whole of a page in place of the answer (PEXG2QKG's "Sorry" page was cut after "See Google Help for more"), its links'
     * targets without their queries. The page here is an example made like it, not the one that came.
     */
    @Test
    public void aPageIsKeptWholeWithItsLinksTargetsWithoutTheirQueries() {
        String page = "<html><head><title>Sorry...</title><style>body { font-family: verdana }</style></head><body><div><b>"
                + "<font color=#4285f4>G</font><font color=#ea4335>o</font></b> Sorry...</div><h1>We're sorry...</h1><p>... but your "
                + "computer or network may be sending automated queries. To protect our users, we can't process your request right "
                + "now.</p><div>See <a href=\"https://support.google.com/websearch/answer/86640?hl=en&amp;ip=203.0.113.7\">Google "
                + "Help</a> for more information.</div><div>IP address: 203.0.113.7<br>URL: https://www.youtube.com/youtubei/v1/next"
                + "?key=abc&amp;t=xyz</div><a href='/sorry/index?continue=https://www.youtube.com/&q=EgQ'>Retry</a></body></html>";

        assertEquals("Sorry... G o Sorry... We're sorry... ... but your computer or network may be sending automated queries. To "
                + "protect our users, we can't process your request right now. See [https://support.google.com/websearch/answer/86640] "
                + "Google Help for more information. IP address: <ip> URL: https://www.youtube.com/youtubei/v1/next?… [/sorry/index] "
                + "Retry",
                NextRequests.bodyText(page, "text/html"));
    }

    @Test
    public void aLongBodyIsCutAtItsWholeMostAndItsStartAtItsShortMost() {
        StringBuilder body = new StringBuilder();

        for (int i = 0; i < 1_000; i++) {
            body.append("word ");
        }

        String text = NextRequests.bodyText(body.toString(), "text/plain");

        assertEquals(NextRequests.MAX_WHOLE_BODY_CHARS + 1, text.length());
        assertTrue(text.endsWith("…"));

        String start = NextRequests.shortBody(text);

        assertEquals(NextRequests.MAX_BODY_CHARS + 1, start.length());
        assertTrue(start.endsWith("…"));
        assertEquals("{ \"error\": 403 }", NextRequests.shortBody("{ \"error\": 403 }"));
    }

    /**
     * An address is taken out before the body is cut: one cut in two isn't an address any more, and part of it would be left
     */
    @Test
    public void anAddressAtTheCutIsTakenOutWhole() {
        StringBuilder body = new StringBuilder();

        while (body.length() < NextRequests.MAX_WHOLE_BODY_CHARS - 5) {
            body.append('x');
        }

        String text = NextRequests.bodyText(body + " 203.0.113.7 and more", "text/plain");

        assertFalse(text, text.contains("203.0"));
    }

    /**
     * PEXG2QKG: none of its metadata /next was refused before its first playlist walk (18 pages in 14 s), 4 of 14 after. A request
     * has the last walk begun before it.
     */
    @Test
    public void aRequestHasTheLastPlaylistWalkBegunBeforeIt() throws Exception {
        AtomicLong now = new AtomicLong(WALL_TS);
        NextRequests.sWallClock = now::get;

        for (int i = 0; i < 20; i++) {
            NextRequests.onPlaylistWalkPage(i == 0);
            now.addAndGet(500);
        }

        // Its last page at 9.5 s
        JSONObject after = walkOf(new NextRequests.Request(WALL_TS + 9_500 + 300_000, "metadata", "video", NextRequests.RESULT_HTTP_ERROR));
        assertEquals(20, after.getInt("walkPages"));
        assertEquals(300_000, after.getLong("sinceWalkMs"));

        JSONObject during = walkOf(new NextRequests.Request(WALL_TS + 2_000, "suggestions", null, NextRequests.RESULT_OK));
        assertEquals(20, during.getInt("walkPages"));
        assertEquals("the walk was still going", 0, during.getLong("sinceWalkMs"));

        JSONObject before = walkOf(new NextRequests.Request(WALL_TS - 1, "metadata", "video", NextRequests.RESULT_OK));
        assertFalse(before.has("walkPages"));
        assertFalse(before.has("sinceWalkMs"));
    }

    /**
     * Another walk begins on its first page, or a page over a minute after the last: a walk stopped by a failed page didn't end
     */
    @Test
    public void aWalkBeginsOnItsFirstPageOrAMinuteAfterTheLast() throws Exception {
        AtomicLong now = new AtomicLong(WALL_TS);
        NextRequests.sWallClock = now::get;

        NextRequests.onPlaylistWalkPage(true);
        NextRequests.onPlaylistWalkPage(false);
        now.addAndGet(NextRequests.WALK_GAP_MS + 1);
        NextRequests.onPlaylistWalkPage(false);

        JSONObject second = walkOf(new NextRequests.Request(now.get() + 1_000, "metadata", "video", NextRequests.RESULT_OK));
        assertEquals(1, second.getInt("walkPages"));
        assertEquals(1_000, second.getLong("sinceWalkMs"));

        now.addAndGet(5_000);
        NextRequests.onPlaylistWalkPage(true);

        JSONObject third = walkOf(new NextRequests.Request(now.get(), "metadata", "video", NextRequests.RESULT_OK));
        assertEquals(1, third.getInt("walkPages"));
        assertEquals(0, third.getLong("sinceWalkMs"));
    }

    @Test
    public void noBodyIsNone() {
        assertNull(NextRequests.bodyText(null, "application/json"));
        assertNull(NextRequests.bodyText(" \n ", "application/json"));
    }

    private static JSONObject walkOf(NextRequests.Request request) throws Exception {
        NextRequests.putWalk(request);

        return NextRequests.toJson(request, true);
    }

    /**
     * XDTX0R74 #1-#9: every /next to www.youtube.com timed out through a 15-minute outage of the googlevideo servers too. The last /next
     * failed on its connection lately tells the whole connection is down; one that answered since, or long ago, doesn't.
     */
    @Test
    public void aRecentConnectionFailureOfTheLastNextIsTold() {
        java.util.concurrent.atomic.AtomicLong now = new java.util.concurrent.atomic.AtomicLong(1_792_000_000_000L);
        NextRequests.sWallClock = now::get;
        NextRequests.Request failed = new NextRequests.Request(now.get() - 7_000, "metadata", "NhBzcb6HlQk", NextRequests.RESULT_FAILED);
        failed.ms = 6_000;
        failed.error = "timed out (www.youtube.com)";
        failed.isConnectionFailure = true;
        NextRequests.setLastForTesting(failed);

        assertEquals("timed out (www.youtube.com)", NextRequests.describeConnectionFailureWithin(90_000));

        now.addAndGet(90_000);
        assertNull(NextRequests.describeConnectionFailureWithin(90_000));

        NextRequests.setLastForTesting(new NextRequests.Request(now.get(), "metadata", "NhBzcb6HlQk", NextRequests.RESULT_OK));
        assertNull(NextRequests.describeConnectionFailureWithin(90_000));
    }
}
