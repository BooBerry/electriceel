package com.liskovsoft.smartyoutubetv2.common.exoplayer.errors;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.ParserException;
import com.google.android.exoplayer2.upstream.DefaultLoadErrorHandlingPolicy;
import com.google.android.exoplayer2.upstream.HttpDataSource.InvalidResponseCodeException;
import com.google.android.exoplayer2.upstream.Loader.UnexpectedLoaderException;

import java.io.FileNotFoundException;
import java.io.IOException;

public class DashDefaultLoadErrorHandlingPolicy extends DefaultLoadErrorHandlingPolicy {
    /**
     * Copied from the parent class!
     */
    @Override
    public long getBlacklistDurationMsFor(int dataType, long loadDurationMs, IOException exception, int errorCount) {
        if (exception instanceof InvalidResponseCodeException) {
            int responseCode = ((InvalidResponseCodeException) exception).responseCode;
            return responseCode == 404 // HTTP 404 Not Found.
                    || responseCode == 410 // HTTP 410 Gone.
                    ? DEFAULT_TRACK_BLACKLIST_MS
                    : C.TIME_UNSET;
        }
        return C.TIME_UNSET;
    }

    /**
     * Copied from the parent class!
     */
    @Override
    public long getRetryDelayMsFor(int dataType, long loadDurationMs, IOException exception, int errorCount) {
        // The media server refused the request (HTTP 401 or 403): sent again, it's refused again, as SABR's is (see
        // SabrDefaultLoadErrorHandlingPolicy). The retries at 0, 1 and 2 s only held the start: a refusing DASH client cost 3.4-5 s
        // before the next one played (RFH1606Q #47, #89-#91; N888ND4C #9-#15). The host fallback doesn't take an HTTP error either
        // (see GoogleVideoFallbackDataSource#isHostFailure): ErrorFixerController picks the fix.
        if (isRefusedResponse(exception)) {
            return C.TIME_UNSET; // fatal, no retry
        }

        return exception instanceof ParserException
                || exception instanceof FileNotFoundException
                || exception instanceof UnexpectedLoaderException
                ? C.TIME_UNSET
                : Math.min((errorCount - 1) * 1000, 5000);
    }

    /**
     * HTTP 401 or 403 (see SabrDefaultLoadErrorHandlingPolicy#isRefused, the same)
     */
    private static boolean isRefusedResponse(IOException exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof InvalidResponseCodeException) {
                int responseCode = ((InvalidResponseCodeException) cause).responseCode;
                return responseCode == 401 || responseCode == 403;
            }
        }

        return false;
    }
}
