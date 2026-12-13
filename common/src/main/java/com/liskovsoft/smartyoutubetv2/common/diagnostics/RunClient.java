package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;

import java.util.Locale;

/**
 * When and how the run's client last changed (see YouTubeServiceManager#setRunClientListener): a start fetched with it says so (see
 * VideoLoaderController#describeClientReason), and its failure is found by its action and time. 5YFMM1P1: two starts on VISIONOS as
 * "the run's client", the settings saying TV, and nothing told what had switched it.
 */
public final class RunClient {
    @Nullable
    private static String sClient;
    @Nullable
    private static String sHow;
    private static long sChangedMs = -1;
    @VisibleForTesting
    static VideoStarts.Clock sClock = SystemClock::elapsedRealtime;

    private RunClient() {
    }

    static void init() {
        YouTubeServiceManager.setRunClientListener(RunClient::onChanged);
    }

    @VisibleForTesting
    static synchronized void onChanged(@Nullable String client, String how) {
        sClient = client;
        sHow = how;
        sChangedMs = sClock.now();
    }

    /**
     * E.g. " (switch_next_client_now to VISIONOS 12 min ago)", "" when it didn't change in this run
     */
    public static synchronized String describe() {
        if (sChangedMs < 0 || sHow == null) {
            return "";
        }

        long agoS = Math.max(0, sClock.now() - sChangedMs) / 1_000;
        String ago = agoS < 60 ? agoS + " s" : agoS < 3_600 ? agoS / 60 + " min" : String.format(Locale.US, "%.1f h", agoS / 3_600f);

        return " (" + sHow + (sClient != null ? " to " + sClient : "") + " " + ago + " ago)";
    }

    @VisibleForTesting
    static synchronized void reset() {
        sClient = null;
        sHow = null;
        sChangedMs = -1;
        sClock = SystemClock::elapsedRealtime;
    }
}
