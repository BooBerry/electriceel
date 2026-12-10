package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * A failed /next answer's body is kept as its text: what the server said (NBFFQG45's 403s had none of it)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class NextRequestsTest {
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

    @Test
    public void aLongBodyIsCut() {
        StringBuilder body = new StringBuilder();

        for (int i = 0; i < 100; i++) {
            body.append("word ");
        }

        String text = NextRequests.bodyText(body.toString(), "text/plain");

        assertEquals(NextRequests.MAX_BODY_CHARS + 1, text.length());
        assertTrue(text.endsWith("…"));
    }

    @Test
    public void noBodyIsNone() {
        assertNull(NextRequests.bodyText(null, "application/json"));
        assertNull(NextRequests.bodyText(" \n ", "application/json"));
    }
}
