package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * 835A3C7V #2: a browse error's "HTTP 401 (www.youtube.com)" said nothing of the server's answer: it's found by the told error's host
 * (see ErrorAnswers)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class BrowseErrorsTest {
    @Test
    public void theHostIsTheToldErrorsLast() {
        assertEquals("www.youtube.com", BrowseErrors.hostOfTold("HTTP 401 (www.youtube.com)"));
        assertEquals("www.youtube.com", BrowseErrors.hostOfTold("TLS failed, answered with B31s's certificate (www.youtube.com)"));
        assertNull(BrowseErrors.hostOfTold("fromNullable result is null"));
        assertNull(BrowseErrors.hostOfTold("Something (not a host)"));
        assertNull(BrowseErrors.hostOfTold(null));
    }
}
