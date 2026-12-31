package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.source.sabr.GoogleVideoHosts;
import com.google.android.exoplayer2.source.sabr.parser.SabrStream;
import com.google.android.exoplayer2.upstream.Loader;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * When each media network (the sn-... part of a googlevideo server's name, see GoogleVideoHosts#getNetwork) last failed to answer, or
 * sent a SABR request elsewhere (a redirect), kept across runs. Told on a start's connect and opening rows (see Connections), e.g.
 * "network failed 6 min ago", "network redirected 40 s ago": 7FK3424J, 3MQRCX39 and FE3H8Z7Z had 4 s hangs of an init chunk on a video's
 * first server, some in a new process, and eleven redirects from it, and nothing told whether it was the same network each time. The
 * failures are also given back to GoogleVideoHosts by a new process, which skipped none of them before (see GoogleVideoHosts.Store).
 * The names are kept on the device only: a row tells how long ago, not which network. Where a redirect sent its stream is told on a
 * row of the start it came in (see InitResends#onRedirect), and kept for the next streams by GoogleVideoHosts, for this run (see
 * GoogleVideoHosts#markNetworkRedirected: one whose first network just redirected is started where the last one ended up, when it can
 * be).
 */
public final class MediaNetworks {
    private static final String PREFS = "media_networks";
    private static final String KEY_FAILED = "failed:";
    private static final String KEY_REDIRECTED = "redirected:";
    private static final String KEY_LEFT = "left:";
    /**
     * How long a network that failed was skipped for at that failure (see GoogleVideoHosts#markNetworkFailed): a network that fails
     * again is skipped longer, across runs too
     */
    private static final String KEY_SKIP = "skip:";
    /**
     * The networks kept of each, the ones told longest ago dropped past it
     */
    @VisibleForTesting
    static final int MAX_NETWORKS = 32;
    @VisibleForTesting
    static HostRecency.Clock sClock = System::currentTimeMillis;
    @Nullable
    private static Context sContext;
    @Nullable
    private static SharedPreferences sPrefs;
    /**
     * By network, when it last failed or redirected (wall clock), the longest ago first
     */
    private static final LinkedHashMap<String, Long> sFailed = new LinkedHashMap<>();
    private static final LinkedHashMap<String, Long> sRedirected = new LinkedHashMap<>();
    /**
     * By network, when a stall's reload last left it for its loads crawling there (see #onLeft), the longest ago first
     */
    private static final LinkedHashMap<String, Long> sLeft = new LinkedHashMap<>();
    /**
     * By network of sFailed, how long it was skipped for at that failure
     */
    private static final Map<String, Long> sSkipMs = new HashMap<>();

    private MediaNetworks() {
    }

    /**
     * Kept by the runs before, read at the first use (on its thread). Till it's called, nothing is kept or told.
     */
    public static void init(Context context) {
        synchronized (MediaNetworks.class) {
            if (context != null) {
                sContext = context.getApplicationContext() != null ? context.getApplicationContext() : context;
            }
        }

        GoogleVideoHosts.setStore(new GoogleVideoHosts.Store() {
            @Override
            public void onNetworkFailed(String network) {
                MediaNetworks.onFailed(network);
            }

            @Override
            public void onNetworkFailed(String network, long skipMs) {
                MediaNetworks.onFailed(network, skipMs);
            }

            @Override
            public Map<String, Long> getFailedAgoMs() {
                return MediaNetworks.getFailedAgoMs();
            }

            @Override
            public Map<String, Long> getSkipMs() {
                return MediaNetworks.getSkipMs();
            }

            @Override
            public Map<String, Long> getLeftAgoMs() {
                return MediaNetworks.getLeftAgoMs();
            }
        });
        SabrStream.setRedirectListener((fromUrl, toUrl) -> {
            onRedirected(fromUrl);
            // Where to, a row of the start's: on the load's thread, which names the load whose answer said so
            InitResends.onRedirect(Loader.getCurrentLoadable(), fromUrl, toUrl);
        });
    }

    /**
     * The network failed to answer now (see GoogleVideoHosts#markNetworkFailed)
     */
    @VisibleForTesting
    static synchronized void onFailed(@Nullable String network) {
        put(sFailed, KEY_FAILED, network);
    }

    /**
     * As #onFailed(String), skipped for skipMs (see GoogleVideoHosts.Store#getSkipMs)
     */
    @VisibleForTesting
    static synchronized void onFailed(@Nullable String network, long skipMs) {
        put(sFailed, KEY_FAILED, network);
        SharedPreferences prefs = sPrefs;

        // Of a network still kept: put drops the ones told longest ago past MAX_NETWORKS
        if (prefs == null || network == null || !sFailed.containsKey(network)) {
            return;
        }

        sSkipMs.put(network, skipMs);
        prefs.edit().putLong(KEY_SKIP + network, skipMs).apply();
    }

    /**
     * A SABR request to the URL was sent elsewhere now: its network's (see SabrStream.RedirectListener)
     */
    @VisibleForTesting
    static synchronized void onRedirected(@Nullable String fromUrl) {
        put(sRedirected, KEY_REDIRECTED, GoogleVideoHosts.getNetwork(GoogleVideoHosts.getHost(fromUrl)));
    }

    /**
     * A stall's reload left the host's network for its loads crawling there, with the formats fetched again (see the app's
     * VideoLoaderController#leaveCrawlingServer): told on the rows of the starts that come back to it (see #describe). PEXQ65WF #18,
     * #19: both reloads' streams went straight back to the server left, and their rows said only "network redirected 0 s ago".
     */
    public static synchronized void onLeft(@Nullable String host) {
        put(sLeft, KEY_LEFT, GoogleVideoHosts.getNetwork(host));
    }

    /**
     * Of the host's network, what it did before, e.g. "network failed 6 min ago", "network redirected 40 s ago", "network failed 2 h
     * ago, redirected 6 min ago", "network left for a crawl 20 s ago". Null for one with nothing kept, another server than a googlevideo
     * one, or none known (see #init).
     */
    @Nullable
    public static synchronized String describe(@Nullable String host) {
        load();
        String network = GoogleVideoHosts.getNetwork(host);

        if (sPrefs == null || network == null) {
            return null;
        }

        long now = sClock.now();
        Long failedMs = sFailed.get(network);
        Long redirectedMs = sRedirected.get(network);
        Long leftMs = sLeft.get(network);
        List<String> parts = new ArrayList<>(3);

        if (failedMs != null) {
            parts.add("failed " + HostRecency.describeAgo(Math.max(0, now - failedMs)) + " ago");
        }

        if (redirectedMs != null) {
            parts.add("redirected " + HostRecency.describeAgo(Math.max(0, now - redirectedMs)) + " ago");
        }

        if (leftMs != null) {
            parts.add("left for a crawl " + HostRecency.describeAgo(Math.max(0, now - leftMs)) + " ago");
        }

        return parts.isEmpty() ? null : "network " + TextUtils.join(", ", parts);
    }

    /**
     * Each network that failed, with how long ago (see GoogleVideoHosts.Store#getFailedAgoMs)
     */
    private static synchronized Map<String, Long> getFailedAgoMs() {
        return getAgoMs(sFailed);
    }

    /**
     * Each network left for a crawl, with how long ago (see GoogleVideoHosts.Store#getLeftAgoMs)
     */
    private static synchronized Map<String, Long> getLeftAgoMs() {
        return getAgoMs(sLeft);
    }

    /**
     * Under the class's lock
     */
    private static Map<String, Long> getAgoMs(Map<String, Long> networks) {
        load();
        Map<String, Long> result = new HashMap<>();
        long now = sClock.now();

        for (Map.Entry<String, Long> network : networks.entrySet()) {
            result.put(network.getKey(), Math.max(0, now - network.getValue()));
        }

        return result;
    }

    /**
     * Of each network of #getFailedAgoMs whose skip was kept, how long it was skipped for (see GoogleVideoHosts.Store#getSkipMs)
     */
    private static synchronized Map<String, Long> getSkipMs() {
        load();

        return new HashMap<>(sSkipMs);
    }

    /**
     * Under the class's lock
     */
    private static void put(LinkedHashMap<String, Long> networks, String keyPrefix, @Nullable String network) {
        load();
        SharedPreferences prefs = sPrefs;

        if (prefs == null || network == null) {
            return;
        }

        long now = sClock.now();
        networks.remove(network);
        networks.put(network, now);
        SharedPreferences.Editor editor = prefs.edit().putLong(keyPrefix + network, now);
        Iterator<String> oldest = networks.keySet().iterator();

        while (networks.size() > MAX_NETWORKS && oldest.hasNext()) {
            String dropped = oldest.next();
            editor.remove(keyPrefix + dropped);
            oldest.remove();

            // A failure's skip goes with it
            if (networks == sFailed) {
                sSkipMs.remove(dropped);
                editor.remove(KEY_SKIP + dropped);
            }
        }

        editor.apply();
    }

    /**
     * Under the class's lock
     */
    private static void load() {
        Context context = sContext;

        if (sPrefs != null || context == null) {
            return;
        }

        sPrefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        List<Map.Entry<String, ?>> entries = new ArrayList<>(sPrefs.getAll().entrySet());
        Collections.sort(entries, (a, b) -> Long.compare(toLong(a.getValue()), toLong(b.getValue())));
        sFailed.clear();
        sRedirected.clear();
        sLeft.clear();
        sSkipMs.clear();

        for (Map.Entry<String, ?> entry : entries) {
            String key = entry.getKey();

            if (key.startsWith(KEY_FAILED)) {
                sFailed.put(key.substring(KEY_FAILED.length()), toLong(entry.getValue()));
            } else if (key.startsWith(KEY_REDIRECTED)) {
                sRedirected.put(key.substring(KEY_REDIRECTED.length()), toLong(entry.getValue()));
            } else if (key.startsWith(KEY_LEFT)) {
                sLeft.put(key.substring(KEY_LEFT.length()), toLong(entry.getValue()));
            } else if (key.startsWith(KEY_SKIP)) {
                sSkipMs.put(key.substring(KEY_SKIP.length()), toLong(entry.getValue()));
            }
        }
    }

    private static long toLong(Object value) {
        return value instanceof Long ? (Long) value : 0;
    }

    /**
     * The state of a test, or of a run before it
     */
    @VisibleForTesting
    static void resetForTesting() {
        // Out of the class's lock: GoogleVideoHosts asks the store under its own
        GoogleVideoHosts.setStore(null);
        SabrStream.setRedirectListener(null);

        synchronized (MediaNetworks.class) {
            if (sPrefs != null) {
                sPrefs.edit().clear().apply();
            }

            sPrefs = null;
            sContext = null;
            sFailed.clear();
            sRedirected.clear();
            sLeft.clear();
            sSkipMs.clear();
            sClock = System::currentTimeMillis;
        }
    }
}
