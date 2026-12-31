package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.net.Uri;
import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.upstream.DataSource;
import com.google.android.exoplayer2.upstream.DataSpec;
import com.google.android.exoplayer2.upstream.Loader;
import com.google.android.exoplayer2.upstream.TransferListener;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * The player's requests being loaded now, each with how far it got: when it was made, when its answer's headers came, the bytes read of
 * it and when the last came (see #track). A stall tells by them whether the load it waits for trickles in or stopped. XA3TBZEF #1: no
 * video load finished for 13 s of a 16.9 s stall at 22.2 Mbps of a 27.1 Mbps format; its quality was lowered for being too slow, and
 * the reload at the lower one didn't play in 8 s either, where a load that had stopped would have wanted another connection. Whatever
 * the engine. Only the loads' requests (see Loader#getCurrentLoadable): a prefetch isn't waited for.
 */
public final class LoadsInFlight {
    /**
     * The most told, oldest first: a track's load and the other's, a few more
     */
    @VisibleForTesting
    static final int MAX_TOLD = 8;
    /**
     * The most kept: every request is closed when it ends (see DataSource#close), this keeps one that wasn't from piling up
     */
    private static final int MAX_KEPT = 16;
    /**
     * A request's read speed is told after it has read this long (see #getReadKbps)
     */
    @VisibleForTesting
    static final long READ_RATE_MIN_MS = 2_000;
    private static final List<Load> sLoads = new ArrayList<>();
    /**
     * The manifests read lately, the oldest first (see #takeManifestReadMs)
     */
    private static final ArrayDeque<Load> sEndedManifests = new ArrayDeque<>();
    @VisibleForTesting
    static VideoStarts.Clock sClock = SystemClock::elapsedRealtime;

    /**
     * Written on the load's thread alone: no lock for its progress
     */
    private static final class Load {
        final long startMs;
        @Nullable
        final String load;
        /**
         * The server's name, null when not known
         */
        @Nullable
        final String host;
        volatile long openedMs = -1;
        volatile long bytes;
        volatile long lastByteMs = -1;
        /**
         * How long its reads waited for bytes: the rest since its headers came is what's done with them, a manifest's parsing
         */
        volatile long readMs;

        Load(long startMs, @Nullable String load, @Nullable String host) {
            this.startMs = startMs;
            this.load = load;
            this.host = host;
        }
    }

    /**
     * How far a request being loaded has got (see #getProgress)
     */
    static final class Progress {
        final long startMs;
        /**
         * How long its answer's headers took, -1 till they come
         */
        final long answeredMs;
        final long bytes;
        @Nullable
        final String host;

        Progress(long startMs, long answeredMs, long bytes, @Nullable String host) {
            this.startMs = startMs;
            this.answeredMs = answeredMs;
            this.bytes = bytes;
            this.host = host;
        }
    }

    private LoadsInFlight() {
    }

    /**
     * Its requests are told while they're loaded (see #describe)
     */
    public static DataSource track(DataSource dataSource) {
        return new Tracker(dataSource);
    }

    /**
     * For a stall (see FormatAttempts#addStallDetails): each request loaded now, oldest first, as {load (e.g. "video chunk"), ms (since it
     * was made), openedMs (when its answer's headers came, after it was made; null till they do), bytes (read of its body), byteAgoMs
     * (since the last of them came; null for none)}, and a manifest's readMs, how long its reads waited for bytes: the rest since its
     * headers came is its parsing (TSXEVZD3 #28-#46: playlists of 4.6-5.0 MB, 10-13 s each on a slow box, and nothing told whether the
     * line or the box took them). Null for none.
     */
    @Nullable
    public static synchronized JSONArray describe() {
        long now = sClock.now();
        JSONArray result = new JSONArray();

        try {
            for (int i = 0; i < sLoads.size() && i < MAX_TOLD; i++) {
                Load load = sLoads.get(i);
                long openedMs = load.openedMs;
                long lastByteMs = load.lastByteMs;
                JSONObject item = new JSONObject();
                item.put("load", load.load != null ? load.load : JSONObject.NULL);
                item.put("ms", Math.max(0, now - load.startMs));
                item.put("openedMs", openedMs >= 0 ? Math.max(0, openedMs - load.startMs) : JSONObject.NULL);
                item.put("bytes", load.bytes);
                item.put("byteAgoMs", lastByteMs >= 0 ? Math.max(0, now - lastByteMs) : JSONObject.NULL);

                if (Connections.LOAD_MANIFEST.equals(load.load)) {
                    item.put("readMs", load.readMs);
                }

                result.put(item);
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }

        return result.length() > 0 ? result : null;
    }

    /**
     * A request whose load begins with it (e.g. Connections#TRACK_SUBTITLE: a subtitle file, chunk or init chunk) is being loaded now
     */
    public static synchronized boolean isLoading(String loadStart) {
        for (Load item : sLoads) {
            if (item.load != null && item.load.startsWith(loadStart)) {
                return true;
            }
        }

        return false;
    }

    /**
     * A request of the load (e.g. "video chunk", see Connections#describeLoad) being loaded now has its answer, and a byte of it came
     * within the last ms given: it reads, it doesn't hang (see VideoStarts#isStuckLoadReading)
     */
    public static synchronized boolean isReading(String load, long withinMs) {
        long now = sClock.now();

        for (Load item : sLoads) {
            long lastByteMs = item.lastByteMs;

            if (load.equals(item.load) && item.openedMs >= 0 && lastByteMs >= 0 && now - lastByteMs <= withinMs) {
                return true;
            }
        }

        return false;
    }

    /**
     * Every video and audio request being loaded now receives, one or more: its answer came, a byte of it within the last ms given, at
     * the kbps given or more from its headers to now. One made within those ms has had no time to: it's counted only when it brought
     * what that rate brings in all of them. A start whose loads do waits for a slow line, not for a client that hangs (see
     * ErrorFixerController#waitForSlowLoad).
     */
    public static synchronized boolean isReceiving(long withinMs, long minKbps) {
        long now = sClock.now();
        boolean isReceiving = false;

        for (Load item : sLoads) {
            if (item.load != null && item.load.startsWith(Connections.TRACK_SUBTITLE)) {
                continue;
            }

            long openedMs = item.openedMs;
            long lastByteMs = item.lastByteMs;
            boolean isNew = now - item.startMs <= withinMs;

            if (openedMs >= 0 && lastByteMs >= 0 && now - lastByteMs <= withinMs
                    && item.bytes * 8 / Math.max(isNew ? withinMs : 1, now - openedMs) >= minKbps) {
                isReceiving = true;
            } else if (!isNew) {
                return false;
            }
        }

        return isReceiving;
    }

    /**
     * What the requests whose load begins with it (e.g. Connections#TRACK_VIDEO: its init and its chunks) being loaded now have read
     */
    public static synchronized long getReadBytes(String loadStart) {
        long result = 0;

        for (Load item : sLoads) {
            if (item.load != null && item.load.startsWith(loadStart)) {
                result += item.bytes;
            }
        }

        return result;
    }

    /**
     * Of the requests of the load (e.g. "video chunk") being loaded now, the oldest made at sinceMs or after: null for none
     */
    @Nullable
    static synchronized Progress getProgress(String load, long sinceMs) {
        for (Load item : sLoads) {
            if (load.equals(item.load) && item.startMs >= sinceMs) {
                long openedMs = item.openedMs;

                return new Progress(item.startMs, openedMs >= 0 ? openedMs - item.startMs : -1, item.bytes, item.host);
            }
        }

        return null;
    }

    /**
     * How fast the requests of the load (e.g. "video chunk") being loaded now read, from their answer's headers to now: the fastest's
     * kbps (a load sent again beside its first try is read from the one that answers, see HedgedDataSource), of the ones answered
     * READ_RATE_MIN_MS ago or more (one just answered reads slowly at first); -1 for none (see VideoStarts#getStuckLoadReadKbps)
     */
    public static synchronized long getReadKbps(String load) {
        long now = sClock.now();
        long result = -1;

        for (Load item : sLoads) {
            long openedMs = item.openedMs;

            if (load.equals(item.load) && openedMs >= 0 && now - openedMs >= READ_RATE_MIN_MS) {
                result = Math.max(result, item.bytes * 8 / (now - openedMs));
            }
        }

        return result;
    }

    /**
     * How much longer the newest request of the load (e.g. "video chunk") is too young to say it doesn't help: one with no answer till it
     * has waited the ms given, one answered till its speed is told (see #getReadKbps). 0 for none being loaded, or one past it.
     */
    public static synchronized long getTooYoungMs(String load, long unansweredMs) {
        long now = sClock.now();

        for (int i = sLoads.size() - 1; i >= 0; i--) {
            Load item = sLoads.get(i);

            if (load.equals(item.load)) {
                long openedMs = item.openedMs;

                return Math.max(0, openedMs < 0 ? unansweredMs - (now - item.startMs) : READ_RATE_MIN_MS - (now - openedMs));
            }
        }

        return 0;
    }

    private static synchronized void keepManifest(Load load) {
        sEndedManifests.addLast(load);

        if (sEndedManifests.size() > MAX_KEPT) {
            sEndedManifests.removeFirst();
        }
    }

    /**
     * Of the manifest whose load ended at the time (see Loader, which tells it with its first request's start): how long it waited for its
     * headers and its bytes, the rest being its parsing. Taken once; -1 when it isn't known. Two may load at once, the video's and the
     * audio's: told by their bytes.
     */
    static synchronized long takeManifestReadMs(long bytes) {
        for (Iterator<Load> loads = sEndedManifests.descendingIterator(); loads.hasNext(); ) {
            Load load = loads.next();

            if (load.bytes == bytes) {
                loads.remove();
                return load.openedMs - load.startMs + load.readMs;
            }
        }

        return -1;
    }

    @VisibleForTesting
    static synchronized void reset() {
        sLoads.clear();
        sEndedManifests.clear();
    }

    private static synchronized void add(Load load) {
        sLoads.add(load);

        if (sLoads.size() > MAX_KEPT) {
            sLoads.remove(0);
        }
    }

    private static synchronized void remove(Load load) {
        sLoads.remove(load);
    }

    private static final class Tracker implements DataSource {
        private final DataSource mDataSource;
        /**
         * Of the request open, null for none (e.g. not a load's, not a network one)
         */
        @Nullable
        private Load mLoad;

        Tracker(DataSource dataSource) {
            mDataSource = dataSource;
        }

        @Override
        public void addTransferListener(TransferListener transferListener) {
            mDataSource.addTransferListener(transferListener);
        }

        @Override
        public long open(DataSpec dataSpec) throws IOException {
            end();
            Loader.Loadable loadable = Loader.getCurrentLoadable();
            Load load = loadable != null && isNetwork(dataSpec)
                    ? new Load(sClock.now(), Connections.describeLoad(loadable), dataSpec.uri.getHost()) : null;

            if (load != null) {
                mLoad = load;
                add(load);
            }

            try {
                long length = mDataSource.open(dataSpec);

                if (load != null) {
                    load.openedMs = sClock.now();
                }

                return length;
            } catch (IOException | RuntimeException e) {
                // A try of its load that ended (see LoadErrors)
                end();
                throw e;
            }
        }

        @Override
        public int read(byte[] buffer, int offset, int readLength) throws IOException {
            Load load = mLoad;
            long startMs = load != null ? sClock.now() : -1;
            int read = mDataSource.read(buffer, offset, readLength);

            if (load != null) {
                long nowMs = sClock.now();
                load.readMs += nowMs - startMs;

                if (read > 0) {
                    load.bytes += read;
                    load.lastByteMs = nowMs;
                }
            }

            return read;
        }

        @Nullable
        @Override
        public Uri getUri() {
            return mDataSource.getUri();
        }

        @Override
        public Map<String, List<String>> getResponseHeaders() {
            return mDataSource.getResponseHeaders();
        }

        @Override
        public void close() throws IOException {
            try {
                mDataSource.close();
            } finally {
                end();
            }
        }

        private void end() {
            Load load = mLoad;
            mLoad = null;

            if (load != null) {
                remove(load);

                if (Connections.LOAD_MANIFEST.equals(load.load) && load.openedMs >= 0) {
                    keepManifest(load);
                }
            }
        }

        /**
         * A file or an asset isn't a request
         */
        private static boolean isNetwork(DataSpec dataSpec) {
            String scheme = dataSpec.uri.getScheme();

            return "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
        }
    }
}
