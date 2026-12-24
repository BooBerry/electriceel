package com.liskovsoft.smartyoutubetv2.common.exoplayer;

import java.net.SocketTimeoutException;

/**
 * A media response ended for crawling (see CrawlCutDataSource): a timeout of its read, as the engine's, so a SABR chunk ends with what
 * came and a DASH one is tried again from the byte it got to, each on its stream's next host. Not the connection failing (see
 * LoadErrors#isConnectionError): it answered, slowly.
 */
public final class CrawlCutException extends SocketTimeoutException {
    public CrawlCutException(String message) {
        super(message);
    }
}
