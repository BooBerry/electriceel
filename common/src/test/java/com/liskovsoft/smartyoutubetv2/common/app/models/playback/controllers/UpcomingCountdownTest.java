package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import android.content.Context;

import com.liskovsoft.sharedutils.helpers.DateHelper;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Calendar;
import java.util.TimeZone;

import static org.junit.Assert.assertEquals;

/**
 * The words of a premiere or live stream yet to start, before its second line in the player, and when they change
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class UpcomingCountdownTest {
    private static final long SECOND_MS = 1_000;
    private static final long MINUTE_MS = 60 * SECOND_MS;
    private static final long HOUR_MS = 60 * MINUTE_MS;
    private static final long DAY_MS = 24 * HOUR_MS;
    private TimeZone mTimeZone;
    /**
     * 2026-12-19 10:00:00 in the device's time
     */
    private long mNowMs;

    @Before
    public void setUp() {
        mTimeZone = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        Calendar calendar = Calendar.getInstance();
        calendar.clear();
        calendar.set(2026, Calendar.DECEMBER, 19, 10, 0, 0);
        mNowMs = calendar.getTimeInMillis();
    }

    @After
    public void tearDown() {
        TimeZone.setDefault(mTimeZone);
    }

    /**
     * Its last two hours, by the second, always h:mm:ss (the rest of the line doesn't move as the digits go)
     */
    @Test
    public void lastTwoHoursAreCountedDown() {
        assertEquals("Starts in 1:23:45", describe(mNowMs + HOUR_MS + 23 * MINUTE_MS + 45 * SECOND_MS));
        assertEquals("Starts in 2:00:00", describe(mNowMs + 2 * HOUR_MS));
        // A part of a second left counts as one
        assertEquals("Starts in 0:00:02", describe(mNowMs + 1_500));
    }

    @Test
    public void laterTheSameDayIsInHoursAndToday() {
        long startMs = mNowMs + 5 * HOUR_MS + 15 * MINUTE_MS;

        assertEquals("Starts in 5 hours • today at " + DateHelper.toShortTime(startMs), describe(startMs));
    }

    @Test
    public void nextDayIsTomorrow() {
        long startMs = mNowMs + 23 * HOUR_MS;

        assertEquals("Starts in 23 hours • tomorrow at " + DateHelper.toShortTime(startMs), describe(startMs));
    }

    @Test
    public void twoDaysOnAreInDaysWithTheDate() {
        long startMs = mNowMs + 3 * DAY_MS + HOUR_MS;

        assertEquals("Starts in 3 days • " + DateHelper.toShortDate(startMs, true, false, false) + " at " + DateHelper.toShortTime(startMs),
                describe(startMs));
    }

    @Test
    public void pastItsStartIsStartingSoon() {
        assertEquals("Starting soon", describe(mNowMs));
        assertEquals("Starting soon", describe(mNowMs - 10 * MINUTE_MS));
    }

    /**
     * Just past the moment the words change: the next second of the countdown, else the next minute before the start
     */
    @Test
    public void wordsChangeOnTheirSecondOrMinute() {
        assertEquals(270, UpcomingCountdown.getNextTickMs(mNowMs + HOUR_MS + 250, mNowMs));
        assertEquals(1_020, UpcomingCountdown.getNextTickMs(mNowMs + HOUR_MS, mNowMs));
        assertEquals(30_020, UpcomingCountdown.getNextTickMs(mNowMs + 3 * HOUR_MS + 30 * SECOND_MS, mNowMs));
        assertEquals(60_020, UpcomingCountdown.getNextTickMs(mNowMs + 3 * HOUR_MS, mNowMs));
        // The countdown begins on a minute
        assertEquals(10_020, UpcomingCountdown.getNextTickMs(mNowMs + UpcomingCountdown.COUNT_DOWN_MS + 10 * SECOND_MS, mNowMs));
        assertEquals(-1, UpcomingCountdown.getNextTickMs(mNowMs, mNowMs));
    }

    private String describe(long startMs) {
        Context context = RuntimeEnvironment.getApplication();
        return UpcomingCountdown.describe(context, startMs, mNowMs);
    }
}
