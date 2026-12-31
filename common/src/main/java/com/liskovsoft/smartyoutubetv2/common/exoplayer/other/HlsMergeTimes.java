package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

/**
 * How long the high-bitrate HLS formats took to prepare, merged into a video's DASH ones (see ExoPlayerController#openMerged): nothing of
 * the video loads before both are prepared. Where that's slow, the video plays its DASH formats alone (see
 * VideoLoaderController#isHlsMergeWorthIt): the same video again in this run, and every video for HELD_MS on the network it was slow on
 * twice in a row. F3J3SVVA: 25 dash+hls starts of a slow box took 12.6 s (median), 7.5 s of them the HLS formats' preparation, its plain
 * DASH ones 3.4 s, and a stall's reload went through the same preparation again (26 s).<br/>
 * Kept across runs: most of that box's starts were a run's first. Main thread only.
 */
public final class HlsMergeTimes {
    private static final String PREFS = "hls_merge";
    /**
     * Preparations in a row that were slow, on KEY_NETWORK, the last at KEY_TIME
     */
    private static final String KEY_SLOW = "slow";
    private static final String KEY_TIME = "time";
    private static final String KEY_NETWORK = "network";
    /**
     * Two playlists, connection and all: 1-2 s on a usual line. The DASH formats alone start in less than this on the box above.
     */
    @VisibleForTesting
    static final long SLOW_MS = 5_000;
    private static final int SLOW_TIMES = 2;
    private static final long HELD_MS = 12 * 60 * 60 * 1_000L;
    @VisibleForTesting
    static Clock sClock = System::currentTimeMillis;
    /**
     * How long a preparation takes: the network's time may set the other one meanwhile, right after a boot
     */
    @VisibleForTesting
    static Clock sElapsedClock = SystemClock::elapsedRealtime;
    /**
     * The merged source being prepared (in sElapsedClock's time): -1 when none is
     */
    private static long sOpenedMs = -1;
    @Nullable
    private static String sOpenedVideoId;
    @Nullable
    private static String sOpenedNetwork;
    /**
     * The last video whose preparation was slow, in this run
     */
    @Nullable
    private static String sSlowVideoId;

    @VisibleForTesting
    interface Clock {
        long now();
    }

    private HlsMergeTimes() {
    }

    /**
     * A source is opened in the player. The merged one before it that isn't prepared yet (e.g. a stall's reload, the next video) ends: it
     * was slow when it had SLOW_MS.
     *
     * @param isMerged the HLS formats are merged in
     * @param network the transport (see DeviceCapabilities#getNetworkTransport)
     */
    public static void onOpened(@Nullable Context context, @Nullable String videoId, boolean isMerged, @Nullable String network) {
        if (sOpenedMs != -1 && sElapsedClock.now() - sOpenedMs >= SLOW_MS) {
            end(context);
        }

        sOpenedMs = isMerged ? sElapsedClock.now() : -1;
        sOpenedVideoId = isMerged ? videoId : null;
        sOpenedNetwork = isMerged ? network : null;
    }

    /**
     * The source's tracks are known: both parts are prepared
     */
    public static void onPrepared(@Nullable Context context) {
        if (sOpenedMs != -1) {
            end(context);
        }
    }

    /**
     * The player is let go: a source that isn't prepared yet ends, as one before another (e.g. a stall's restart of the engine)
     */
    public static void onReleased(@Nullable Context context) {
        onOpened(context, null, false, null);
    }

    public static boolean isSlow(@Nullable Context context, @Nullable String videoId, @Nullable String network) {
        // A stall's or an error's reload of the video, while its source is being prepared still or after
        if (videoId != null && (videoId.equals(sSlowVideoId)
                || (videoId.equals(sOpenedVideoId) && sOpenedMs != -1 && sElapsedClock.now() - sOpenedMs >= SLOW_MS))) {
            return true;
        }

        if (context == null) {
            return false;
        }

        SharedPreferences prefs = getPrefs(context);
        long agoMs = sClock.now() - prefs.getLong(KEY_TIME, 0);

        // Before it: the clock was set back since
        return prefs.getInt(KEY_SLOW, 0) >= SLOW_TIMES && agoMs >= 0 && agoMs < HELD_MS
                && isSame(network, prefs.getString(KEY_NETWORK, null));
    }

    private static void end(@Nullable Context context) {
        boolean isSlow = sElapsedClock.now() - sOpenedMs >= SLOW_MS;
        String videoId = sOpenedVideoId;
        String network = sOpenedNetwork;
        clearOpened();

        if (isSlow) {
            sSlowVideoId = videoId;
        }

        if (context == null) {
            return;
        }

        SharedPreferences prefs = getPrefs(context);
        int slowBefore = isSame(network, prefs.getString(KEY_NETWORK, null)) ? prefs.getInt(KEY_SLOW, 0) : 0;

        if (isSlow) {
            prefs.edit().putInt(KEY_SLOW, slowBefore + 1).putLong(KEY_TIME, sClock.now()).putString(KEY_NETWORK, network).apply();
        } else if (slowBefore > 0) {
            prefs.edit().clear().apply();
        }
    }

    private static void clearOpened() {
        sOpenedMs = -1;
        sOpenedVideoId = null;
        sOpenedNetwork = null;
    }

    private static boolean isSame(@Nullable String network, @Nullable String kept) {
        return network != null ? network.equals(kept) : kept == null;
    }

    private static SharedPreferences getPrefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    @VisibleForTesting
    static void resetForTesting(Context context) {
        clearOpened();
        sSlowVideoId = null;
        getPrefs(context).edit().clear().commit();
    }
}
