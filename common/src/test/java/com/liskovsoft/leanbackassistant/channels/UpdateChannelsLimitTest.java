package com.liskovsoft.leanbackassistant.channels;

import com.liskovsoft.leanbackassistant.media.AccountChannels;
import com.liskovsoft.leanbackassistant.media.Playlist;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * electriceel 3VJH4Y29 #1: a process with no screen ran 38 minutes till it died with its heap full, the home channels' update the one
 * job that fetches rows with no screen. A run is bounded: it ends before its next row once its time is over or its worker is stopped,
 * and a run that ended so deletes no channel. The module has no tests of its own: here, in its package.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class UpdateChannelsLimitTest {
    private final long[] mNow = {1_000_000};
    private final boolean[] mStopped = {false};
    private final List<String> mUpdated = new ArrayList<>();
    private final AccountChannels mFirst = account("first");
    private final AccountChannels mSecond = account("second");
    /**
     * Each row takes a minute
     */
    private final UpdateChannelsTask.Rows mRows = new UpdateChannelsTask.Rows() {
        @Override
        public List<Playlist> getChannels(AccountChannels account) {
            return Arrays.asList(playlist(account, "subscriptions"), playlist(account, "recommended"), playlist(account, "history"));
        }

        @Override
        public void update(AccountChannels account, Playlist playlist) {
            mNow[0] += 60_000;
            mUpdated.add(playlist.getPlaylistId());
        }
    };

    @Test
    public void aRunWithinItsLimitComesToEveryRow() {
        UpdateRunLimit limit = new UpdateRunLimit(() -> mStopped[0], () -> mNow[0], 10 * 60_000);

        UpdateChannelsTask.RowsResult result = UpdateChannelsTask.updateRows(Arrays.asList(mFirst, mSecond), mRows, new RowOrder(Collections.emptyList()), limit);

        assertTrue(result.isComplete);
        assertEquals(6, result.rows);
        assertEquals(6, result.providerIds.size());
        assertNull(limit.getReached());
    }

    /**
     * Honoured between rows: the row going on as the time ends is finished, the next one isn't begun, and the run isn't complete (its
     * caller deletes no channel: the ones not come to would go with the ones not chosen)
     */
    @Test
    public void aRunEndsBeforeTheRowAfterItsTimeLimit() {
        UpdateRunLimit limit = new UpdateRunLimit(() -> mStopped[0], () -> mNow[0], 3 * 60_000 + 30_000);

        UpdateChannelsTask.RowsResult result = UpdateChannelsTask.updateRows(Arrays.asList(mFirst, mSecond), mRows, new RowOrder(Collections.emptyList()), limit);

        assertFalse(result.isComplete);
        assertEquals(Arrays.asList("first-subscriptions", "first-recommended", "first-history", "second-subscriptions"), mUpdated);
        assertEquals(4, result.rows);
        assertEquals(new HashSet<>(mUpdated), result.providerIds);
        assertEquals(UpdateRunLimit.REACHED_TIME_LIMIT, limit.getReached());
    }

    @Test
    public void aStoppedWorkersRunEndsBeforeItsNextRow() {
        UpdateRunLimit limit = new UpdateRunLimit(() -> mUpdated.size() >= 2, () -> mNow[0], 10 * 60_000);

        UpdateChannelsTask.RowsResult result = UpdateChannelsTask.updateRows(Arrays.asList(mFirst, mSecond), mRows, new RowOrder(Collections.emptyList()), limit);

        assertFalse(result.isComplete);
        assertEquals(2, result.rows);
        assertEquals(UpdateRunLimit.REACHED_STOPPED, limit.getReached());
    }

    /**
     * A row that can't be updated (e.g. offline) is kept and the next one is come to, as before
     */
    @Test
    public void aRowThatFailsIsKeptAndTheRunGoesOn() {
        UpdateRunLimit limit = new UpdateRunLimit(() -> false, () -> mNow[0], 10 * 60_000);
        UpdateChannelsTask.Rows failing = new UpdateChannelsTask.Rows() {
            @Override
            public List<Playlist> getChannels(AccountChannels account) {
                return mRows.getChannels(account);
            }

            @Override
            public void update(AccountChannels account, Playlist playlist) throws Exception {
                throw new java.io.IOException("offline");
            }
        };

        UpdateChannelsTask.RowsResult result = UpdateChannelsTask.updateRows(Collections.singletonList(mFirst), failing, new RowOrder(Collections.emptyList()), limit);

        assertTrue(result.isComplete);
        assertEquals(3, result.providerIds.size());
    }

    /**
     * Once reached, a limit stays: a stop taken back, or a clock set back, doesn't start the rows again
     */
    @Test
    public void aLimitReachedStays() {
        UpdateRunLimit limit = new UpdateRunLimit(() -> mStopped[0], () -> mNow[0], 60_000);

        assertFalse(limit.isReached());
        assertNull(limit.getReached());

        mNow[0] += 60_000;
        assertTrue(limit.isReached());

        mNow[0] -= 60_000;
        mStopped[0] = true;
        assertTrue(limit.isReached());
        assertEquals(UpdateRunLimit.REACHED_TIME_LIMIT, limit.getReached());
    }

    /**
     * Under the 10 minutes WorkManager gives a worker
     */
    @Test
    public void theLimitOfARunIsFiveMinutes() {
        assertEquals(5 * 60_000, UpdateRunLimit.MAX_RUN_MS);
    }

    private static AccountChannels account(String id) {
        return new AccountChannels(null, id, id, Collections.emptyMap(), Collections.emptySet());
    }

    private static Playlist playlist(AccountChannels account, String name) {
        return new Playlist(name, account.getId() + "-" + name, null);
    }
}
