package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.audio.AudioTrackCounts;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * The AudioTracks the app's players built, and the ones the device refused, since the device booted, every process of the app's
 * counted. A Shield refused every track about 1.5 days after each restart till the next one (FARAJV5R #16, #101; RHV02ZE3): after
 * about as many tracks each time, the app's own churn fills the device (each seek builds a new one); after about as long, it's the
 * time. And when the last one opened, with how long the device slept since: the failures are seen, not when they began.
 * <p>
 * And the starts whose tracks gave no timestamps: a Shield's stopped giving them 1.7 to 11 h before it refused every track, on each of
 * four boots, and never gave them again till the next one (5VFH2DDV, QK8RZ9BG). No other device of 48 had a start without them.
 */
public final class AudioTracksSinceBoot {
    @VisibleForTesting
    static final String PREFS = "diagnostics_audio_tracks_since_boot";
    private static final String KEY_BOOT_COUNT = "bootCount";
    private static final String KEY_BOOT_WALL_MS = "bootWallMs";
    private static final String KEY_SINCE_MS = "sinceMs";
    private static final String KEY_SAVED_MS = "savedMs";
    private static final String KEY_BUILT = "built";
    private static final String KEY_REFUSED = "refused";
    private static final String KEY_FAILED = "failed";
    private static final String KEY_LAST_BUILT_MS = "lastBuiltMs";
    private static final String KEY_LAST_BUILT_SLEPT_MS = "lastBuiltSleptMs";
    private static final String KEY_FIRST_FAILED_MS = "firstFailedMs";
    private static final String KEY_BUILT_BEFORE_FIRST_FAILED = "builtBeforeFirstFailed";
    private static final String KEY_FAILED_IN_ROW = "failedInRow";
    private static final String KEY_REFUSALS = "refusals";
    private static final String KEY_LAST_REFUSAL_END_MS = "lastRefusalEndMs";
    private static final String KEY_LAST_REFUSAL_MS = "lastRefusalMs";
    private static final String KEY_BUILT_BEFORE_LAST_REFUSAL = "builtBeforeLastRefusal";
    private static final String KEY_HAD_TIMESTAMPS = "hadTimestamps";
    private static final String KEY_NO_TIMESTAMP_STARTS = "noTimestampStarts";
    private static final String KEY_TIMESTAMPS_GONE_MS = "timestampsGoneMs";
    private static final String KEY_BUILT_BEFORE_TIMESTAMPS_GONE = "builtBeforeTimestampsGone";
    private static final String KEY_WARNED = "warned";
    /**
     * Over the boots, unlike the others: the ones that ended with every track refused
     */
    private static final String KEY_REFUSING_BOOTS = "refusingBoots";
    /**
     * AudioTimestampPoller's states, as a start's first seconds end (see PlaybackHealth.StartAudioClock): the others tell nothing
     * (still initializing, or a timestamp rejected)
     */
    private static final int TIMESTAMP_STATE_ADVANCING = 2;
    private static final int TIMESTAMP_STATE_NONE = 3;
    /**
     * A start that played less has no timestamps yet, maybe
     */
    private static final long TIMESTAMP_START_MS = 4_000;
    /**
     * One alone was followed by 17 starts with timestamps (5VFH2DDV, 12-21)
     */
    private static final int NO_TIMESTAMP_STARTS_TO_WARN = 3;
    /**
     * Without a boot count (the setting unreadable): the same boot if it booted this close to the time saved, the clock's corrections
     * allowed
     */
    private static final long BOOT_WALL_TOLERANCE_MS = 60_000;
    @Nullable
    private static SharedPreferences sPrefs;
    private static int sBootCount = -1;
    private static long sBootWallMs;
    /**
     * Since the device booted (elapsed realtime) the counting began: the app's first process of the boot that counted
     */
    private static long sSinceMs;
    private static long sBuilt;
    private static long sRefused;
    private static long sFailed;
    /**
     * When the last one opened (elapsed realtime), and how long the device had slept since it booted by then, -1 for none
     */
    private static long sLastBuiltMs = -1;
    private static long sLastBuiltSleptMs = -1;
    /**
     * Of the refusal going on: when the first was refused past the retries (elapsed realtime), and the ones built before it, -1 for
     * none, and how many were. Begun again once one is built: sound came back by itself twice in 57S0RKB8's boot, and the first
     * refusal's kept for the boot told neither the next one's start nor whose it was (see #isRefusing), nor let its warning come (see
     * #onStartTimestamps).
     */
    private static long sFirstFailedMs = -1;
    private static long sBuiltBeforeFirstFailed = -1;
    private static long sFailedInRow;
    /**
     * This boot's refusals that ended by themselves (two or more tracks refused, then one built), and the last one's end (elapsed
     * realtime), how long it went on, and the tracks built before it, -1 for none
     */
    private static int sRefusals;
    private static long sLastRefusalEndMs = -1;
    private static long sLastRefusalMs = -1;
    private static long sBuiltBeforeLastRefusal = -1;
    /**
     * Refused this many times with none built between: the device refuses them. One alone may be the app's own (a seek briefly holds two
     * tracks).
     */
    private static final int REFUSING_FAILURES = 2;
    /**
     * A start of this boot had timestamps, and how many in a row had none since, with when the first of those was told (elapsed
     * realtime) and the tracks built by then, -1 for none
     */
    private static boolean sHadTimestamps;
    private static int sNoTimestampStarts;
    private static long sTimestampsGoneMs = -1;
    private static long sBuiltBeforeTimestampsGone = -1;
    /**
     * The user was told this boot (see #onStartTimestamps)
     */
    private static boolean sIsWarned;
    private static int sRefusingBoots;
    @VisibleForTesting
    static String sManufacturer = Build.MANUFACTURER;
    @VisibleForTesting
    static VideoStarts.Clock sClock = SystemClock::elapsedRealtime;
    /**
     * Doesn't run while the device sleeps: elapsed realtime minus this is the sleep since the device booted
     */
    @VisibleForTesting
    static VideoStarts.Clock sUptime = SystemClock::uptimeMillis;
    @VisibleForTesting
    static VideoStarts.Clock sWallClock = System::currentTimeMillis;

    private static final AudioTrackCounts.Listener LISTENER = new AudioTrackCounts.Listener() {
        @Override
        public void onBuilt() {
            AudioTracksSinceBoot.onBuilt();
        }

        @Override
        public void onRefused() {
            AudioTracksSinceBoot.onRefused();
        }

        @Override
        public void onFailed() {
            AudioTracksSinceBoot.onFailed();
        }
    };

    private AudioTracksSinceBoot() {
    }

    /**
     * When the process starts (see MainApplication): the counts so far this boot are read, another boot's dropped, and the players'
     * tracks counted from now on
     */
    public static synchronized void init(Context context) {
        if (sPrefs != null || context == null) {
            return;
        }

        Context appContext = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        SharedPreferences prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int bootCount = readBootCount(appContext.getContentResolver());
        long nowMs = sClock.now();
        long bootWallMs = sWallClock.now() - nowMs;

        if (isSameBoot(prefs, bootCount, bootWallMs, nowMs)) {
            sBootCount = prefs.getInt(KEY_BOOT_COUNT, -1);
            sBootWallMs = prefs.getLong(KEY_BOOT_WALL_MS, bootWallMs);
            sSinceMs = prefs.getLong(KEY_SINCE_MS, nowMs);
            sBuilt = prefs.getLong(KEY_BUILT, 0);
            sRefused = prefs.getLong(KEY_REFUSED, 0);
            sFailed = prefs.getLong(KEY_FAILED, 0);
            sLastBuiltMs = prefs.getLong(KEY_LAST_BUILT_MS, -1);
            sLastBuiltSleptMs = prefs.getLong(KEY_LAST_BUILT_SLEPT_MS, -1);
            sFirstFailedMs = prefs.getLong(KEY_FIRST_FAILED_MS, -1);
            sBuiltBeforeFirstFailed = prefs.getLong(KEY_BUILT_BEFORE_FIRST_FAILED, -1);
            sFailedInRow = getFailedInRow(prefs);

            if (sFailedInRow == 0) {
                // An older app's, kept for the boot after one was built: over
                sFirstFailedMs = -1;
                sBuiltBeforeFirstFailed = -1;
            }

            sRefusals = prefs.getInt(KEY_REFUSALS, 0);
            sLastRefusalEndMs = prefs.getLong(KEY_LAST_REFUSAL_END_MS, -1);
            sLastRefusalMs = prefs.getLong(KEY_LAST_REFUSAL_MS, -1);
            sBuiltBeforeLastRefusal = prefs.getLong(KEY_BUILT_BEFORE_LAST_REFUSAL, -1);
            sHadTimestamps = prefs.getBoolean(KEY_HAD_TIMESTAMPS, false);
            sNoTimestampStarts = prefs.getInt(KEY_NO_TIMESTAMP_STARTS, 0);
            sTimestampsGoneMs = prefs.getLong(KEY_TIMESTAMPS_GONE_MS, -1);
            sBuiltBeforeTimestampsGone = prefs.getLong(KEY_BUILT_BEFORE_TIMESTAMPS_GONE, -1);
            sIsWarned = prefs.getBoolean(KEY_WARNED, false);
            sRefusingBoots = prefs.getInt(KEY_REFUSING_BOOTS, 0);
        } else {
            // The boot before, as it was left: refused more than once, and none built since the first
            boolean isRefusedAtEnd = getFailedInRow(prefs) >= REFUSING_FAILURES;
            sRefusingBoots = prefs.getInt(KEY_REFUSING_BOOTS, 0) + (isRefusedAtEnd ? 1 : 0);
            sBootCount = bootCount;
            sBootWallMs = bootWallMs;
            sSinceMs = nowMs;
            sBuilt = 0;
            sRefused = 0;
            sFailed = 0;
            sLastBuiltMs = -1;
            sLastBuiltSleptMs = -1;
            sFirstFailedMs = -1;
            sBuiltBeforeFirstFailed = -1;
            sFailedInRow = 0;
            sRefusals = 0;
            sLastRefusalEndMs = -1;
            sLastRefusalMs = -1;
            sBuiltBeforeLastRefusal = -1;
            sHadTimestamps = false;
            sNoTimestampStarts = 0;
            sTimestampsGoneMs = -1;
            sBuiltBeforeTimestampsGone = -1;
            sIsWarned = false;
        }

        sPrefs = prefs;
        save();
        AudioTrackCounts.setListener(LISTENER);
    }

    /**
     * Since the counting began this boot: e.g. {"countedMs": 129600000, "built": 5210, "refused": 31, "failed": 3,
     * "firstFailureMsAgo": 4100, "builtBeforeFirstFailure": 5210, "lastBuiltMsAgo": 4300, "sleptMsSinceLastBuilt": 0}. A time is
     * null with none. The first failure is the first since the last track was built: null once one is. Null before init.<br/>
     * With refusals of the boot that ended by themselves, "endedRefusals": 2, and the last one's "refusalEndedMsAgo": 60000,
     * "refusalMs": 5580000 (from its first failure to the next track built) and "builtBeforeRefusal": 54.<br/>
     * With starts without timestamps after ones that had them, those in a row up to now: "startsWithoutTimestamps": 22,
     * "timestampsGoneMsAgo": 39600000, "builtBeforeTimestampsGone": 96, and "refusingBoots", the boots before this one that ended
     * with every track refused, when there were any.
     */
    @Nullable
    public static synchronized JSONObject build() throws JSONException {
        if (sPrefs == null) {
            return null;
        }

        long nowMs = sClock.now();
        JSONObject result = new JSONObject();
        result.put("countedMs", nowMs - sSinceMs);
        result.put("built", sBuilt);
        result.put("refused", sRefused);
        result.put("failed", sFailed);
        result.put("firstFailureMsAgo", sFirstFailedMs >= 0 ? nowMs - sFirstFailedMs : JSONObject.NULL);
        result.put("builtBeforeFirstFailure", sFirstFailedMs >= 0 ? sBuiltBeforeFirstFailed : JSONObject.NULL);
        result.put("lastBuiltMsAgo", sLastBuiltMs >= 0 ? nowMs - sLastBuiltMs : JSONObject.NULL);
        result.put("sleptMsSinceLastBuilt", sLastBuiltMs >= 0 ? getSleptMs() - sLastBuiltSleptMs : JSONObject.NULL);

        if (sRefusals > 0) {
            result.put("endedRefusals", sRefusals);
            result.put("refusalEndedMsAgo", nowMs - sLastRefusalEndMs);
            result.put("refusalMs", sLastRefusalMs);
            result.put("builtBeforeRefusal", sBuiltBeforeLastRefusal);
        }

        if (sTimestampsGoneMs >= 0) {
            result.put("startsWithoutTimestamps", sNoTimestampStarts);
            result.put("timestampsGoneMsAgo", nowMs - sTimestampsGoneMs);
            result.put("builtBeforeTimestampsGone", sBuiltBeforeTimestampsGone);
        }

        if (sRefusingBoots > 0) {
            result.put("refusingBoots", sRefusingBoots);
        }

        return result;
    }

    /**
     * The device refused the last two tracks or more past the retries, whatever the app's process, with none built between or since
     */
    public static synchronized boolean isRefusing() {
        return sPrefs != null && sFailedInRow >= REFUSING_FAILURES;
    }

    /**
     * How the timestamps of a video's track were at the end of its first seconds (see VideoStarts#onFrames).
     *
     * @return whether to tell the user, once a boot, that the device's sound is about to go: this boot had timestamps, and its last
     * three starts have none. On a Shield, or a device that refused every track at the end of a boot before.
     */
    public static synchronized boolean onStartTimestamps(long playedMs, int timestampState) {
        if (sPrefs == null || playedMs < TIMESTAMP_START_MS) {
            return false;
        }

        if (timestampState == TIMESTAMP_STATE_ADVANCING) {
            if (sHadTimestamps && sNoTimestampStarts == 0) {
                return false;
            }

            sHadTimestamps = true;
            sNoTimestampStarts = 0;
            sTimestampsGoneMs = -1;
            sBuiltBeforeTimestampsGone = -1;
            save();

            return false;
        }

        // None from the boot's first start on: how the device or its output is (e.g. passed through), nothing that stopped
        if (timestampState != TIMESTAMP_STATE_NONE || !sHadTimestamps) {
            return false;
        }

        sNoTimestampStarts++;

        if (sTimestampsGoneMs < 0) {
            sTimestampsGoneMs = sClock.now();
            sBuiltBeforeTimestampsGone = sBuilt;
        }

        // Refused already: the user is told that (see ErrorFixerController#applyDeviceAudioRefusal)
        boolean isWarning = !sIsWarned && sFirstFailedMs < 0 && sNoTimestampStarts >= NO_TIMESTAMP_STARTS_TO_WARN
                && (sRefusingBoots > 0 || "NVIDIA".equalsIgnoreCase(sManufacturer));

        if (isWarning) {
            sIsWarned = true;
        }

        save();

        return isWarning;
    }

    @VisibleForTesting
    static synchronized void onBuilt() {
        long nowMs = sClock.now();

        if (sFailedInRow >= REFUSING_FAILURES) {
            // Sound is back without a restart of the device: what comes before the next refusal is told anew
            sRefusals++;
            sLastRefusalEndMs = nowMs;
            sLastRefusalMs = nowMs - sFirstFailedMs;
            sBuiltBeforeLastRefusal = sBuiltBeforeFirstFailed;
            sNoTimestampStarts = 0;
            sTimestampsGoneMs = -1;
            sBuiltBeforeTimestampsGone = -1;
            sIsWarned = false;
        }

        sFirstFailedMs = -1;
        sBuiltBeforeFirstFailed = -1;
        sFailedInRow = 0;
        sBuilt++;
        sLastBuiltMs = nowMs;
        sLastBuiltSleptMs = getSleptMs();
        save();
    }

    @VisibleForTesting
    static synchronized void onRefused() {
        sRefused++;
        save();
    }

    @VisibleForTesting
    static synchronized void onFailed() {
        sFailed++;
        sFailedInRow++;

        if (sFirstFailedMs < 0) {
            sFirstFailedMs = sClock.now();
            sBuiltBeforeFirstFailed = sBuilt;
        }

        save();
    }

    /**
     * Since the device booted
     */
    private static long getSleptMs() {
        return Math.max(0, sClock.now() - sUptime.now());
    }

    /**
     * The counts saved are this boot's: its boot count, or else the time it booted, the same, and saved before now (a time past now is
     * a boot's before this one, e.g. restored from a backup)
     */
    private static boolean isSameBoot(SharedPreferences prefs, int bootCount, long bootWallMs, long nowMs) {
        if (!prefs.contains(KEY_SAVED_MS) || prefs.getLong(KEY_SAVED_MS, Long.MAX_VALUE) > nowMs) {
            return false;
        }

        int savedBootCount = prefs.getInt(KEY_BOOT_COUNT, -1);

        if (bootCount >= 0 || savedBootCount >= 0) {
            return bootCount == savedBootCount;
        }

        return Math.abs(prefs.getLong(KEY_BOOT_WALL_MS, Long.MIN_VALUE / 2) - bootWallMs) <= BOOT_WALL_TOLERANCE_MS;
    }

    /**
     * As saved: an older app's counts say it only when none was built since the first failure
     */
    private static long getFailedInRow(SharedPreferences prefs) {
        long failed = prefs.getLong(KEY_FAILED, 0);

        return prefs.getLong(KEY_FAILED_IN_ROW,
                prefs.getLong(KEY_BUILT, 0) == prefs.getLong(KEY_BUILT_BEFORE_FIRST_FAILED, -1) ? failed : 0);
    }

    private static int readBootCount(ContentResolver resolver) {
        try {
            return Settings.Global.getInt(resolver, Settings.Global.BOOT_COUNT, -1);
        } catch (RuntimeException e) {
            return -1;
        }
    }

    /**
     * Each change: a process killed loses none of them. Async, a small file.
     */
    private static void save() {
        if (sPrefs == null) {
            return;
        }

        sPrefs.edit()
                .putInt(KEY_BOOT_COUNT, sBootCount)
                .putLong(KEY_BOOT_WALL_MS, sBootWallMs)
                .putLong(KEY_SINCE_MS, sSinceMs)
                .putLong(KEY_SAVED_MS, sClock.now())
                .putLong(KEY_BUILT, sBuilt)
                .putLong(KEY_REFUSED, sRefused)
                .putLong(KEY_FAILED, sFailed)
                .putLong(KEY_LAST_BUILT_MS, sLastBuiltMs)
                .putLong(KEY_LAST_BUILT_SLEPT_MS, sLastBuiltSleptMs)
                .putLong(KEY_FIRST_FAILED_MS, sFirstFailedMs)
                .putLong(KEY_BUILT_BEFORE_FIRST_FAILED, sBuiltBeforeFirstFailed)
                .putLong(KEY_FAILED_IN_ROW, sFailedInRow)
                .putInt(KEY_REFUSALS, sRefusals)
                .putLong(KEY_LAST_REFUSAL_END_MS, sLastRefusalEndMs)
                .putLong(KEY_LAST_REFUSAL_MS, sLastRefusalMs)
                .putLong(KEY_BUILT_BEFORE_LAST_REFUSAL, sBuiltBeforeLastRefusal)
                .putBoolean(KEY_HAD_TIMESTAMPS, sHadTimestamps)
                .putInt(KEY_NO_TIMESTAMP_STARTS, sNoTimestampStarts)
                .putLong(KEY_TIMESTAMPS_GONE_MS, sTimestampsGoneMs)
                .putLong(KEY_BUILT_BEFORE_TIMESTAMPS_GONE, sBuiltBeforeTimestampsGone)
                .putBoolean(KEY_WARNED, sIsWarned)
                .putInt(KEY_REFUSING_BOOTS, sRefusingBoots)
                .apply();
    }

    /**
     * Not counting, nothing in memory: the next init reads what's saved, as a new process does
     */
    @VisibleForTesting
    static synchronized void resetForTesting() {
        AudioTrackCounts.setListener(null);
        sPrefs = null;
        sClock = SystemClock::elapsedRealtime;
        sUptime = SystemClock::uptimeMillis;
        sWallClock = System::currentTimeMillis;
        sManufacturer = Build.MANUFACTURER;
    }
}
