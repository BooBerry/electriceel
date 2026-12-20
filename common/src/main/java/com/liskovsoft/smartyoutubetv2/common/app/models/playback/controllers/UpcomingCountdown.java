package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import android.content.Context;
import android.content.res.Resources;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.sharedutils.helpers.DateHelper;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.BasePlayerController;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import java.util.Calendar;
import java.util.Locale;

/**
 * The countdown of a premiere or a live stream yet to start, before the video's second line in the player (see PlayerUI#setWaitingText),
 * as YouTube's TV app says it on its waiting screen: how far off it is and when, in the device's time ("Starts in 2 days • Tue Dec 22 at
 * 9:15 PM", "Starts in 5 hours • today at 9:15 PM"), its last two hours counted down by the second ("Starts in 1:23:45"), "Starting soon"
 * past it. Its words change once a minute, in the last two hours once a second.<br/>
 * The video plays by itself once it starts: reloaded on VideoLoaderController's schedule (see getEmptyFormatsReloadMs).
 */
class UpcomingCountdown {
    private static final long MINUTE_MS = 60_000;
    private static final long HOUR_MS = 60 * MINUTE_MS;
    private static final long DAY_MS = 24 * HOUR_MS;
    /**
     * Within this of its start, counted down by the second
     */
    @VisibleForTesting
    static final long COUNT_DOWN_MS = 2 * HOUR_MS;
    /**
     * Past the moment the words change, so they're of the next second or minute when written
     */
    private static final long TICK_MARGIN_MS = 20;
    private final BasePlayerController mController;
    private final Runnable mTick = this::tick;
    @Nullable
    private String mVideoId;
    private long mStartMs;

    UpcomingCountdown(BasePlayerController controller) {
        mController = controller;
    }

    /**
     * Shown for the video playing, that its formats say starts at startMs (see VideoLoaderController#isUpcoming), till stopped
     */
    void start(@NonNull String videoId, long startMs) {
        Utils.removeCallbacks(mTick);
        mVideoId = videoId;
        mStartMs = startMs;
        tick();
    }

    /**
     * Taken away: the video has formats to play, another one opens or the player closes
     */
    void stop() {
        Utils.removeCallbacks(mTick);

        if (mVideoId == null) {
            return;
        }

        mVideoId = null;
        PlaybackView player = mController.getPlayer();

        if (player != null) {
            player.setWaitingText(null);
        }
    }

    /**
     * The video counted down to, null for none
     */
    @Nullable
    String getVideoId() {
        return mVideoId;
    }

    private void tick() {
        PlaybackView player = mController.getPlayer();
        Video video = mController.getVideo();

        if (player == null || video == null || !Helpers.equals(video.videoId, mVideoId)) {
            stop();
            return;
        }

        long nowMs = System.currentTimeMillis();
        player.setWaitingText(describe(mController.getContext(), mStartMs, nowMs));
        long delayMs = getNextTickMs(mStartMs, nowMs);

        if (delayMs > 0) {
            Utils.postDelayed(mTick, delayMs);
        }
    }

    /**
     * How far off a start at startMs is, as of nowMs, and when: whole days from two days on, else whole hours, then the day and time; in
     * its last two hours the time left (h:mm:ss: the same width as it counts down, so the rest of the line stays where it is)
     */
    @VisibleForTesting
    static String describe(Context context, long startMs, long nowMs) {
        long leftMs = startMs - nowMs;

        if (leftMs <= 0) {
            return context.getString(R.string.upcoming_starting_soon);
        }

        if (leftMs <= COUNT_DOWN_MS) {
            return context.getString(R.string.upcoming_starts_in_time, toClock((leftMs + 999) / 1_000));
        }

        Resources resources = context.getResources();
        String off;

        if (leftMs >= 2 * DAY_MS) {
            int days = (int) (leftMs / DAY_MS);
            off = resources.getQuantityString(R.plurals.upcoming_starts_in_days, days, days);
        } else {
            int hours = (int) (leftMs / HOUR_MS);
            off = resources.getQuantityString(R.plurals.upcoming_starts_in_hours, hours, hours);
        }

        String time = DateHelper.toShortTime(startMs);
        long days = Math.round((getMidnightMs(startMs) - getMidnightMs(nowMs)) / (double) DAY_MS); // a day of 23 or 25 h too
        String when = days == 0 ? context.getString(R.string.upcoming_today_at, time)
                : days == 1 ? context.getString(R.string.upcoming_tomorrow_at, time)
                : context.getString(R.string.upcoming_date_at, DateHelper.toShortDate(startMs, true, false, false), time);

        return off + " " + Video.TERTIARY_TEXT_DELIM + " " + when;
    }

    /**
     * When its words change next, from nowMs: the next second of the countdown, else the next minute before the start (the hours and the
     * countdown begin on one). -1 once it's past the start: "Starting soon" stays.
     */
    @VisibleForTesting
    static long getNextTickMs(long startMs, long nowMs) {
        long leftMs = startMs - nowMs;

        if (leftMs <= 0) {
            return -1;
        }

        long stepMs = leftMs <= COUNT_DOWN_MS ? 1_000 : MINUTE_MS;
        long untilMs = leftMs % stepMs;

        return (untilMs == 0 ? stepMs : untilMs) + TICK_MARGIN_MS;
    }

    private static String toClock(long seconds) {
        return String.format(Locale.US, "%d:%02d:%02d", seconds / 3_600, seconds % 3_600 / 60, seconds % 60);
    }

    private static long getMidnightMs(long timeMs) {
        Calendar calendar = Calendar.getInstance();
        calendar.setTimeInMillis(timeMs);
        calendar.set(Calendar.HOUR_OF_DAY, 0);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);

        return calendar.getTimeInMillis();
    }
}
