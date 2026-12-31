package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.sharedutils.helpers.Helpers;

import java.util.ArrayList;
import java.util.List;

/**
 * The last lowering for the line's speed (see ErrorFixerController#applyLineCap): the limit it set, when, how long it holds, and the
 * network it was measured on. Kept across runs: a process that ended took it along, and the next one started 4K on the same slow line
 * again. B9RHP23Z #1 lowered a 4K25 to 1440p on a 5.5 Mbps line at 11:38; the process ended, and HAHBEMM7 #1 at 12:00 started a 4K60
 * on 4.0 Mbps, a 15.1 s start. Only on the network it was measured on (e.g. not on the Ethernet after a slow Wi-Fi's).
 */
public final class LineCaps {
    private static final String PREFS = "line_cap";
    private static final String KEY_LIMIT = "limit";
    private static final String KEY_TIME = "time";
    private static final String KEY_KEEP_MS = "keep_ms";
    private static final String KEY_NETWORK = "network";
    /**
     * Of the last lowering, kept after its cap is over (see #getLoweredAgoMs)
     */
    private static final String KEY_LOWERED_TIME = "lowered_time";
    private static final String KEY_LOWERED_NETWORK = "lowered_network";
    /**
     * The slowdowns of the last week, the newest last, each "<time> <network>" (see #countSlowdown)
     */
    private static final String KEY_SLOWDOWNS = "slowdowns";
    private static final long SLOWDOWNS_KEPT_MS = 7 * 24 * 60 * 60 * 1_000L;
    /**
     * Lowerings this close are one slowdown of the line: a video goes down more than once at it
     */
    private static final long SAME_SLOWDOWN_MS = 10 * 60 * 1_000;
    private static final int MAX_SLOWDOWNS = 30;
    @VisibleForTesting
    static Clock sClock = System::currentTimeMillis;

    @VisibleForTesting
    interface Clock {
        long now();
    }

    /**
     * A cap kept: its limit and how long it's held still
     */
    public static final class Cap {
        /**
         * As ExoFormatItem#fromVideoSpec reads it, e.g. "2560,1440,60,vp9"
         */
        public final String limit;
        public final long leftMs;
        public final long keepMs;

        private Cap(String limit, long leftMs, long keepMs) {
            this.limit = limit;
            this.leftMs = leftMs;
            this.keepMs = keepMs;
        }
    }

    private LineCaps() {
    }

    /**
     * @param limit as ExoFormatItem#fromVideoSpec reads it
     * @param keepMs how long it holds from now
     * @param network the transport it was measured on (see DeviceCapabilities#getNetworkTransport)
     */
    public static synchronized void remember(@Nullable Context context, @Nullable String limit, long keepMs, @Nullable String network) {
        if (context == null || limit == null || keepMs <= 0) {
            return;
        }

        getPrefs(context).edit()
                .putString(KEY_LIMIT, limit)
                .putLong(KEY_TIME, sClock.now())
                .putLong(KEY_KEEP_MS, keepMs)
                .putString(KEY_NETWORK, network)
                .putLong(KEY_LOWERED_TIME, sClock.now())
                .putString(KEY_LOWERED_NETWORK, network)
                .apply();
    }

    /**
     * A format is lowered for the line's speed on the network given, now.
     *
     * @return how many times the line slowed down on it in the last week, this one too: lowerings within SAME_SLOWDOWN_MS of one counted
     * are that one
     */
    public static synchronized int countSlowdown(@Nullable Context context, @Nullable String network) {
        if (context == null) {
            return 1;
        }

        SharedPreferences prefs = getPrefs(context);
        String saved = prefs.getString(KEY_SLOWDOWNS, null);
        String name = network != null ? network : "";
        long now = sClock.now();
        List<String> kept = new ArrayList<>();
        int count = 0;
        long lastTime = -1;

        for (String line : saved != null ? saved.split("\n") : new String[0]) {
            int space = line.indexOf(' ');
            long time = space > 0 ? Helpers.parseLong(line.substring(0, space)) : -1;

            // Past now: the clock was set back since
            if (time <= 0 || time > now || now - time > SLOWDOWNS_KEPT_MS) {
                continue;
            }

            kept.add(line);

            if (name.equals(line.substring(space + 1))) {
                count++;
                lastTime = time;
            }
        }

        if (lastTime < 0 || now - lastTime > SAME_SLOWDOWN_MS) {
            kept.add(now + " " + name);
            count++;
        }

        int from = Math.max(0, kept.size() - MAX_SLOWDOWNS);
        prefs.edit().putString(KEY_SLOWDOWNS, TextUtils.join("\n", kept.subList(from, kept.size()))).apply();

        return count;
    }

    /**
     * How long ago a format was last lowered for the line's speed on the network given, whether its cap holds still or not: -1 for never,
     * or not known
     */
    public static synchronized long getLoweredAgoMs(@Nullable Context context, @Nullable String network) {
        if (context == null) {
            return -1;
        }

        SharedPreferences prefs = getPrefs(context);
        long loweredTime = prefs.getLong(KEY_LOWERED_TIME, -1);

        if (loweredTime < 0 || !isSame(network, prefs.getString(KEY_LOWERED_NETWORK, null))) {
            return -1;
        }

        // Before it: the clock was set back since
        return Math.max(-1, sClock.now() - loweredTime);
    }

    /**
     * The one kept, while it holds, measured on the network given: null for none
     */
    @Nullable
    public static synchronized Cap get(@Nullable Context context, @Nullable String network) {
        if (context == null) {
            return null;
        }

        SharedPreferences prefs = getPrefs(context);
        String limit = prefs.getString(KEY_LIMIT, null);
        long keepMs = prefs.getLong(KEY_KEEP_MS, 0);
        long leftMs = prefs.getLong(KEY_TIME, 0) + keepMs - sClock.now();

        // A clock set back since (e.g. by the network's time) gives more than it was kept for: not trusted
        if (limit == null || leftMs <= 0 || leftMs > keepMs || !isSame(network, prefs.getString(KEY_NETWORK, null))) {
            return null;
        }

        return new Cap(limit, leftMs, keepMs);
    }

    public static synchronized void forget(@Nullable Context context) {
        if (context != null) {
            getPrefs(context).edit().remove(KEY_LIMIT).remove(KEY_TIME).remove(KEY_KEEP_MS).remove(KEY_NETWORK).apply();
        }
    }

    private static boolean isSame(@Nullable String network, @Nullable String kept) {
        return network != null ? network.equals(kept) : kept == null;
    }

    private static SharedPreferences getPrefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    @VisibleForTesting
    static synchronized void resetForTesting(Context context) {
        getPrefs(context).edit().clear().commit();
    }
}
