package com.liskovsoft.leanbackassistant.channels;

import android.content.Context;

import com.liskovsoft.leanbackassistant.media.AccountChannels;
import com.liskovsoft.leanbackassistant.media.Playlist;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * electriceel #271: a run that ends at its limit comes to the first rows only. The next one begins with the rest: the playlists the user
 * added are the last of each account's rows. The module has no tests of its own: here, in its package.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class RowOrderTest {
    private final Context mContext = RuntimeEnvironment.getApplication();
    private final List<String> mUpdated = new ArrayList<>();
    private List<String> mRows = Arrays.asList("subscriptions", "history", "watchLater");

    @Test
    public void theRowsARunDidntComeToAreTheFirstOfTheNext() {
        AccountChannels first = account("first");
        AccountChannels second = account("second");

        assertFalse(run(4, first, second));
        assertEquals(Arrays.asList("first-subscriptions", "first-history", "first-watchLater", "second-subscriptions"), mUpdated);

        assertFalse(run(4, first, second));
        assertEquals(Arrays.asList("second-history", "second-watchLater", "first-subscriptions", "first-history"), mUpdated);

        assertFalse(run(4, first, second));
        assertEquals(Arrays.asList("first-watchLater", "second-subscriptions", "second-history", "second-watchLater"), mUpdated);
    }

    @Test
    public void aRowJustAddedIsTheFirst() {
        AccountChannels account = account("first");
        assertTrue(run(10, account));

        mRows = Arrays.asList("subscriptions", "history", "watchLater", "added");
        assertTrue(run(10, account));

        assertEquals(Arrays.asList("first-added", "first-subscriptions", "first-history", "first-watchLater"), mUpdated);
    }

    /**
     * Taken off the home screen, then added again: as one just added
     */
    @Test
    public void aRowThatIsGoneIsForgotten() {
        AccountChannels account = account("first");
        assertTrue(run(10, account));
        mRows = Arrays.asList("subscriptions", "history");
        assertTrue(run(10, account));

        mRows = Arrays.asList("subscriptions", "history", "watchLater");
        assertTrue(run(10, account));

        assertEquals(Arrays.asList("first-watchLater", "first-subscriptions", "first-history"), mUpdated);
    }

    /**
     * E.g. a playlist that's gone: it's tried at its turn, not first each time
     */
    @Test
    public void aRowThatFailsHasHadItsTurn() {
        AccountChannels account = account("first");
        mRows = Arrays.asList("failing", "history", "watchLater");

        assertFalse(run(1, account));
        assertFalse(run(1, account));
        assertEquals(Collections.singletonList("first-history"), mUpdated);

        assertFalse(run(1, account));
        assertEquals(Collections.singletonList("first-watchLater"), mUpdated);
    }

    /**
     * A run of a process that's gone since: the order is read each time
     *
     * @param maxRows the ones it has the time for
     * @return it came to every row
     */
    private boolean run(int maxRows, AccountChannels... accounts) {
        mUpdated.clear();
        RowOrder order = RowOrder.read(mContext);
        UpdateRunLimit limit = new UpdateRunLimit(() -> mUpdated.size() >= maxRows, () -> 0, 1);
        UpdateChannelsTask.RowsResult result = UpdateChannelsTask.updateRows(Arrays.asList(accounts), new UpdateChannelsTask.Rows() {
            @Override
            public List<Playlist> getChannels(AccountChannels account) {
                List<Playlist> result = new ArrayList<>();

                for (String row : mRows) {
                    result.add(new Playlist(row, account.getId() + "-" + row, null));
                }

                return result;
            }

            @Override
            public void update(AccountChannels account, Playlist playlist) throws Exception {
                mUpdated.add(playlist.getPlaylistId());

                if (playlist.getName().equals("failing")) {
                    throw new IOException("HTTP 404 (www.youtube.com)");
                }
            }
        }, order, limit);
        order.save(mContext);
        assertEquals(new HashSet<>(mUpdated), result.providerIds);

        return result.isComplete;
    }

    private static AccountChannels account(String id) {
        return new AccountChannels(null, id, id, Collections.emptyMap(), Collections.emptySet());
    }
}
