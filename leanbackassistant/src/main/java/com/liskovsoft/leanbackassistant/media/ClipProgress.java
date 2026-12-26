package com.liskovsoft.leanbackassistant.media;

import android.content.Intent;

import androidx.annotation.Nullable;

import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;

/**
 * How far a video was watched, and when that was known
 */
public final class ClipProgress {
    private static final int FULLY_WATCHED_PERCENT = 100;
    private static final String PERCENT_KEY = "PERCENT";
    private static final String START_TIME_KEY = "START_TIME";
    private static final String DURATION_KEY = "DURATION";
    private static final String TIME_KEY = "TIME";
    /**
     * As YouTube tells it (see MediaItem#getPercentWatched), -1 for not told
     */
    public final int percentWatched;
    /**
     * Where the video is resumed from (see MediaItem#getStartTimeSeconds), 0 or less for not told
     */
    public final int startTimeSeconds;
    public final long durationMs;
    public final long timeMs;

    ClipProgress(int percentWatched, int startTimeSeconds, long durationMs, long timeMs) {
        this.percentWatched = percentWatched;
        this.startTimeSeconds = startTimeSeconds;
        this.durationMs = durationMs;
        this.timeMs = timeMs;
    }

    /**
     * As YouTube tells it with the row
     */
    static ClipProgress from(MediaItem item, long timeMs) {
        return new ClipProgress(item.getPercentWatched(), item.getStartTimeSeconds(), item.getDurationMs(), timeMs);
    }

    /**
     * As the player left the video. At its end it's fully watched: it has no place to resume from.
     */
    public static ClipProgress from(long positionMs, long durationMs, long timeMs) {
        if (positionMs >= durationMs) {
            return new ClipProgress(FULLY_WATCHED_PERCENT, 0, durationMs, timeMs);
        }

        return new ClipProgress((int) (positionMs * 100 / durationMs), (int) (positionMs / 1_000), durationMs, timeMs);
    }

    /**
     * @param prefix of the extras' names: an intent has more than one (see CardProgress)
     */
    @Nullable
    static ClipProgress from(Intent intent, String prefix) {
        if (!intent.hasExtra(prefix + TIME_KEY)) {
            return null;
        }

        return new ClipProgress(
                intent.getIntExtra(prefix + PERCENT_KEY, -1),
                intent.getIntExtra(prefix + START_TIME_KEY, -1),
                intent.getLongExtra(prefix + DURATION_KEY, -1),
                intent.getLongExtra(prefix + TIME_KEY, 0));
    }

    void putTo(Intent intent, String prefix) {
        intent.putExtra(prefix + PERCENT_KEY, percentWatched);
        intent.putExtra(prefix + START_TIME_KEY, startTimeSeconds);
        intent.putExtra(prefix + DURATION_KEY, durationMs);
        intent.putExtra(prefix + TIME_KEY, timeMs);
    }

    static void removeFrom(Intent intent, String prefix) {
        intent.removeExtra(prefix + PERCENT_KEY);
        intent.removeExtra(prefix + START_TIME_KEY);
        intent.removeExtra(prefix + DURATION_KEY);
        intent.removeExtra(prefix + TIME_KEY);
    }

    /**
     * The end of the card's progress bar, 0 for no bar
     */
    public long getPositionMs() {
        if (durationMs <= 0) {
            return 0;
        }

        if (percentWatched >= FULLY_WATCHED_PERCENT) {
            return durationMs;
        }

        if (startTimeSeconds > 0) {
            return Math.min(startTimeSeconds * 1_000L, durationMs);
        }

        return percentWatched > 0 ? durationMs * percentWatched / 100 : 0;
    }

    boolean isSamePlace(ClipProgress other) {
        return percentWatched == other.percentWatched && startTimeSeconds == other.startTimeSeconds;
    }

    ClipProgress withDuration(long durationMs) {
        return new ClipProgress(percentWatched, startTimeSeconds, durationMs, timeMs);
    }
}
