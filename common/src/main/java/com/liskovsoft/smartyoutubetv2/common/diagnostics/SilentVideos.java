package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The videos whose sound stayed silent from their start through a whole play of MIN_PLAYED_MS or more, the PCM decoded and none of it
 * with a sound (see ExoPlayerController#checkSilentVideo): the stream has none, whatever the format. Their next plays write no
 * audio_silent failure and don't mark the audio failed. 6BX0H5B1's O_UiaNLmAqQ, a live stream with no sound (AAC the only audio
 * offered), wrote 40 of them from 32.71.4 to 32.80.7, each 14-16 s into a start, and its AAC read "audio 34/57 failed"; plays of up to
 * 1h16m had no sound. Kept across runs, by the video's ID, KEEP_MS: a stream may get its sound back. One heard with a sound is forgotten.
 */
public final class SilentVideos {
    private static final String PREFS = "silent_videos";
    /**
     * Played this long, silent all along, it has no sound: a silent intro comes back in seconds. One longer than this (6BX0H5B1
     * am0avUfaOBI's sound came at 1m03s) is forgotten once its sound is heard.
     */
    public static final long MIN_PLAYED_MS = 60_000;
    @VisibleForTesting
    static final long KEEP_MS = 3L * 24 * 60 * 60 * 1_000;
    /**
     * The ones kept, the one found longest ago going first
     */
    @VisibleForTesting
    static final int MAX_VIDEOS = 50;
    @VisibleForTesting
    static Clock sClock = System::currentTimeMillis;
    /**
     * Reports silent from the start in a run that make a video known silent (see #onSilentStart)
     */
    @VisibleForTesting
    static final int SILENT_STARTS = 2;
    /**
     * The videos reported silent from their start in this run, and how many times, oldest first
     */
    private static final Map<String, Integer> sSilentStarts = new LinkedHashMap<>();

    @VisibleForTesting
    interface Clock {
        long now();
    }

    private SilentVideos() {
    }

    /**
     * Its sound stayed silent through a whole play
     */
    public static synchronized void add(@Nullable Context context, @Nullable String videoId) {
        if (context == null || videoId == null) {
            return;
        }

        SharedPreferences prefs = getPrefs(context);
        long now = sClock.now();
        SharedPreferences.Editor editor = prefs.edit();
        int kept = 0;
        String oldest = null;
        long oldestMs = Long.MAX_VALUE;

        for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
            long ms = toMs(entry.getValue());

            // Past its time, or not one of ours
            if (ms < 0 || now - ms > KEEP_MS) {
                editor.remove(entry.getKey());
                continue;
            }

            if (entry.getKey().equals(videoId)) {
                continue;
            }

            kept++;

            if (ms < oldestMs) {
                oldest = entry.getKey();
                oldestMs = ms;
            }
        }

        if (kept >= MAX_VIDEOS && oldest != null) {
            editor.remove(oldest);
        }

        editor.putLong(videoId, now).apply();
    }

    /**
     * Its play was reported silent from its start (see PlaybackHealth#isSilentFromStart) on an audio codec heard with a sound on the device
     * before (see SoundCodecs): the second time in a run, it's known silent at once, without a whole play of MIN_PLAYED_MS. Silent live
     * cameras, each play left before a minute: MZX5291X wrote 16 reports of them, E9VB38VG and 26H8MFRP #2 more, their AAC (the only
     * audio offered) marked failed every time.
     *
     * @return it's known silent now
     */
    public static synchronized boolean onSilentStart(@Nullable Context context, @Nullable String videoId) {
        if (context == null || videoId == null) {
            return false;
        }

        Integer count = sSilentStarts.remove(videoId);
        int reports = count != null ? count + 1 : 1;

        if (reports < SILENT_STARTS) {
            sSilentStarts.put(videoId, reports);

            // The oldest goes first
            if (sSilentStarts.size() > MAX_VIDEOS) {
                sSilentStarts.remove(sSilentStarts.keySet().iterator().next());
            }

            return false;
        }

        add(context, videoId);

        return true;
    }

    @VisibleForTesting
    static synchronized void resetSilentStarts() {
        sSilentStarts.clear();
    }

    /**
     * Its sound stayed silent through a whole play within KEEP_MS
     */
    public static synchronized boolean contains(@Nullable Context context, @Nullable String videoId) {
        if (context == null || videoId == null) {
            return false;
        }

        long ms = toMs(getPrefs(context).getAll().get(videoId));

        return ms >= 0 && sClock.now() - ms <= KEEP_MS;
    }

    /**
     * A sound of it was heard: not silent after all (e.g. a silent intro longer than MIN_PLAYED_MS, or its stream got its sound back)
     */
    public static synchronized void remove(@Nullable Context context, @Nullable String videoId) {
        if (context == null || videoId == null) {
            return;
        }

        SharedPreferences prefs = getPrefs(context);

        if (prefs.contains(videoId)) {
            prefs.edit().remove(videoId).apply();
        }
    }

    /**
     * When it was found, -1 for a value not ours
     */
    private static long toMs(@Nullable Object value) {
        return value instanceof Long ? (Long) value : -1;
    }

    private static SharedPreferences getPrefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
