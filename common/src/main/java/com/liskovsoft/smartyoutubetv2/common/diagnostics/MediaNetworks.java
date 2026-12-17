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
            public Map<String, Long> getFailedAgoMs() {
                return MediaNetworks.getFailedAgoMs();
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
     * A SABR request to the URL was sent elsewhere now: its network's (see SabrStream.RedirectListener)
     */
    @VisibleForTesting
    static synchronized void onRedirected(@Nullable String fromUrl) {
        put(sRedirected, KEY_REDIRECTED, GoogleVideoHosts.getNetwork(GoogleVideoHosts.getHost(fromUrl)));
    }

    /**
     * Of the host's network, what it did before, e.g. "network failed 6 min ago", "network redirected 40 s ago", "network failed 2 h
     * ago, redirected 6 min ago". Null for one with nothing kept, another server than a googlevideo one, or none known (see #init).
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
        List<String> parts = new ArrayList<>(2);

        if (failedMs != null) {
            parts.add("failed " + HostRecency.describeAgo(Math.max(0, now - failedMs)) + " ago");
        }

        if (redirectedMs != null) {
            parts.add("redirected " + HostRecency.describeAgo(Math.max(0, now - redirectedMs)) + " ago");
        }

        return parts.isEmpty() ? null : "network " + TextUtils.join(", ", parts);
    }

    /**
     * Each network that failed, with how long ago (see GoogleVideoHosts.Store#getFailedAgoMs)
     */
    private static synchronized Map<String, Long> getFailedAgoMs() {
        load();
        Map<String, Long> result = new HashMap<>();
        long now = sClock.now();

        for (Map.Entry<String, Long> failed : sFailed.entrySet()) {
            result.put(failed.getKey(), Math.max(0, now - failed.getValue()));
        }

        return result;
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
            editor.remove(keyPrefix + oldest.next());
            oldest.remove();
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

        for (Map.Entry<String, ?> entry : entries) {
            String key = entry.getKey();

            if (key.startsWith(KEY_FAILED)) {
                sFailed.put(key.substring(KEY_FAILED.length()), toLong(entry.getValue()));
            } else if (key.startsWith(KEY_REDIRECTED)) {
                sRedirected.put(key.substring(KEY_REDIRECTED.length()), toLong(entry.getValue()));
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
            sClock = System::currentTimeMillis;
        }
    }
}
