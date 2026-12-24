package com.google.android.exoplayer2.source.sabr.manifest;

/**
 * Why a stream's host is left (see SabrManifest#maybeUseNextCdn)
 */
public enum HostFailure {
    /**
     * A request failed before a byte of its answer came: no connection, or none that answers
     */
    CONNECTION,
    /**
     * A request has no answer yet, and is sent again on another host while it's still waited for (see SabrNextHost#moveToNextHost)
     */
    UNANSWERED,
    /**
     * It answers, slowly: it was slow to connect to, or a response stood still or crawled
     */
    SLOW
}
