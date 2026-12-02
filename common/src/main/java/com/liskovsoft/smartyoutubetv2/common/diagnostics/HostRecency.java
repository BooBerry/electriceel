package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * When the device last looked up each server's name, kept across runs: a slow lookup of a name looked up an hour before and one of a
 * name never seen ask for different fixes (looking up the names seen lately ahead, or nothing to do). ZEWM787N and 671PQG5E: an open's
 * first lookup took 0.7-2.75 s, N52TDY3Z's 0.6-0.9 s, and nothing told whether the name had been looked up before. Kept by a hash of
 * the name, not the name; told as "host new" or "host seen 2 h ago" on a slow lookup's row (see Connections).
 */
public final class HostRecency {
    private static final String PREFS = "host_recency";
    /**
     * The names kept, the ones looked up longest ago dropped past it
     */
    @VisibleForTesting
    static final int MAX_HOSTS = 64;
    private static final long MINUTE_MS = 60_000;
    private static final long HOUR_MS = 60 * MINUTE_MS;
    private static final long DAY_MS = 24 * HOUR_MS;
    @VisibleForTesting
    static Clock sClock = System::currentTimeMillis;
    /**
     * Of the app, kept by #init: the names kept are read at the first lookup, off the main thread
     */
    @Nullable
    private static Context sContext;
    @Nullable
    private static SharedPreferences sPrefs;
    /**
     * By the name's key, when it was last looked up (wall clock), the longest ago first
     */
    private static final LinkedHashMap<String, Long> sSeen = new LinkedHashMap<>();

    /**
     * Of MediaNetworks too
     */
    interface Clock {
        long now();
    }

    private HostRecency() {
    }

    /**
     * The names kept by the runs before, read at the first lookup (on its thread). Till it's called, none is told.
     */
    public static synchronized void init(Context context) {
        if (context != null) {
            sContext = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        }
    }

    private static void load() {
        Context context = sContext;

        if (sPrefs != null || context == null) {
            return;
        }

        sPrefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        List<Map.Entry<String, ?>> entries = new ArrayList<>(sPrefs.getAll().entrySet());
        Collections.sort(entries, (a, b) -> Long.compare(toLong(a.getValue()), toLong(b.getValue())));
        sSeen.clear();

        for (Map.Entry<String, ?> entry : entries) {
            sSeen.put(entry.getKey(), toLong(entry.getValue()));
        }
    }

    /**
     * The name was looked up now: when before, e.g. "host new", "host seen 2 h ago". Null when not known (see #init) or with no name.
     */
    @Nullable
    public static synchronized String onLookup(@Nullable String host) {
        load();
        SharedPreferences prefs = sPrefs;

        if (prefs == null || host == null || host.isEmpty()) {
            return null;
        }

        String key = keyOf(host);
        long now = sClock.now();
        Long before = sSeen.remove(key);
        sSeen.put(key, now);
        SharedPreferences.Editor editor = prefs.edit().putLong(key, now);
        Iterator<String> oldest = sSeen.keySet().iterator();

        while (sSeen.size() > MAX_HOSTS && oldest.hasNext()) {
            editor.remove(oldest.next());
            oldest.remove();
        }

        editor.apply();

        return before == null ? "host new" : "host seen " + describeAgo(Math.max(0, now - before)) + " ago";
    }

    /**
     * E.g. "40 s", "12 min", "2 h", "3 d" (see MediaNetworks too)
     */
    static String describeAgo(long ms) {
        if (ms < MINUTE_MS) {
            return ms / 1_000 + " s";
        }

        if (ms < HOUR_MS) {
            return ms / MINUTE_MS + " min";
        }

        if (ms < 2 * DAY_MS) {
            return ms / HOUR_MS + " h";
        }

        return String.format(Locale.US, "%d d", ms / DAY_MS);
    }

    private static String keyOf(String host) {
        return Integer.toHexString(host.toLowerCase(Locale.US).hashCode());
    }

    private static long toLong(Object value) {
        return value instanceof Long ? (Long) value : 0;
    }

    /**
     * The state of a test, or of a run before it
     */
    @VisibleForTesting
    static synchronized void resetForTesting() {
        if (sPrefs != null) {
            sPrefs.edit().clear().apply();
        }

        sPrefs = null;
        sContext = null;
        sSeen.clear();
        sClock = System::currentTimeMillis;
    }
}
