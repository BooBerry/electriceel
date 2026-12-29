package com.liskovsoft.leanbackassistant.channels;

import android.app.Application;
import android.content.ComponentName;
import android.content.ContentValues;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.media.tv.TvContract;
import android.media.tv.TvContract.Channels;
import android.media.tv.TvContract.PreviewPrograms;
import android.net.Uri;

import com.liskovsoft.leanbackassistant.channels.ChannelsProviderProgressTest.FakeTvProvider;
import com.liskovsoft.leanbackassistant.media.Clip;
import com.liskovsoft.leanbackassistant.media.ClipProgress;
import com.liskovsoft.leanbackassistant.media.Playlist;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowPackageManager;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

/**
 * electriceel #271: the home screen rows are updated every few minutes. A row that shows its videos already isn't published again, one
 * that changed is, and one the user emptied is emptied. The module has no tests of its own: here, in its package.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ChannelsProviderUpdateTest {
    private static final long CHANNEL = 1;
    private static final long DURATION_MS = 600_000;
    private static final String ACCOUNT = "First";
    private Application mContext;
    private ChannelsTvProvider mProvider;

    @Before
    public void setUp() {
        mContext = RuntimeEnvironment.getApplication();
        mProvider = Robolectric.setupContentProvider(ChannelsTvProvider.class, TvContract.AUTHORITY);

        // The cards open the app's launcher activity
        ShadowPackageManager packageManager = Shadows.shadowOf(mContext.getPackageManager());
        ComponentName launcher = new ComponentName(mContext, "com.example.Launcher");
        IntentFilter filter = new IntentFilter(Intent.ACTION_MAIN);
        filter.addCategory(Intent.CATEGORY_LAUNCHER);
        packageManager.addActivityIfNotPresent(launcher);
        packageManager.addIntentFilterForActivity(launcher, filter);
    }

    @Test
    public void aRowThatShowsItsVideosIsLeftAlone() {
        publish(clip("videoA", 300_000, 1_000), clip("videoB", 0, 1_000));
        Set<Long> cards = cards();

        publish(clip("videoA", 300_000, 2_000), clip("videoB", 0, 2_000));

        assertEquals("the same cards", cards, cards());
        assertEquals(2, cards.size());
    }

    /**
     * The player's place is on the card (see ChannelsProvider#updateProgress), YouTube's is still the one of before
     */
    @Test
    public void aRowWithAVideoJustLeftIsLeftAlone() {
        publish(clip("videoA", 300_000, 1_000), clip("videoB", 0, 1_000));
        ChannelsProvider.updateProgress(mContext, ACCOUNT, Collections.singletonMap("videoA", ClipProgress.from(480_000, DURATION_MS, 2_000)));
        Set<Long> cards = cards();

        publish(clip("videoA", 300_000, 3_000), clip("videoB", 0, 3_000));

        assertEquals("the same cards", cards, cards());
    }

    @Test
    public void aRowThatChangedIsPublishedAgain() {
        Clip[][] rows = {
                {clip("videoA", 0, 1_000), clip("videoB", 0, 1_000)},
                // Another order
                {clip("videoB", 0, 2_000), clip("videoA", 0, 2_000)},
                // One more
                {clip("videoC", 0, 3_000), clip("videoB", 0, 3_000), clip("videoA", 0, 3_000)},
                // One less
                {clip("videoB", 0, 4_000), clip("videoA", 0, 4_000)},
                // One in place of another
                {clip("videoB", 0, 5_000), clip("videoC", 0, 5_000)},
                // Watched on another device
                {clip("videoB", 60_000, 6_000), clip("videoC", 0, 6_000)},
                // Another title
                {clip("videoB", 60_000, 7_000), titled("videoC", "Renamed")}};
        Set<Long> cards = cards();

        for (int i = 0; i < rows.length; i++) {
            publish(rows[i]);

            assertNotEquals("row " + i, cards, cards());
            assertEquals("row " + i, videos(rows[i]), shownVideos());
            cards = cards();
        }
    }

    /**
     * The cards of a row aren't told in its order
     */
    @Test
    public void theOrderOfTheProviderDoesntMatter() {
        publish(clip("videoA", 0, 1_000), clip("videoB", 0, 1_000), clip("videoC", 0, 1_000));
        Set<Long> cards = cards();
        mProvider.mIsReversed = true;

        publish(clip("videoA", 0, 2_000), clip("videoB", 0, 2_000), clip("videoC", 0, 2_000));

        assertEquals("the same cards", cards, cards());
    }

    @Test
    public void aRowThatCantBeReadIsPublishedAgain() {
        publish(clip("videoA", 0, 1_000));
        Set<Long> cards = cards();
        mProvider.mIsFailing = true;

        publish(clip("videoA", 0, 2_000));

        assertNotEquals(cards, cards());
        assertEquals(1, cards().size());
    }

    /**
     * E.g. a playlist: its row kept the videos taken out of it
     */
    @Test
    public void aRowTheUserEmptiedIsEmptied() {
        long channelId = createFilledChannel("first");
        Playlist emptied = playlist("first", group());
        emptied.setShownEmpty(true);

        ChannelsProvider.createOrUpdateChannel(mContext, emptied);

        assertTrue(cards(channelId).isEmpty());
        assertEquals("the channel stays", 1, mProvider.mChannels.size());
    }

    /**
     * E.g. offline: not known isn't empty
     */
    @Test
    public void aRowWhoseVideosArentKnownKeepsItsOwn() {
        long channelId = createFilledChannel("first");
        Playlist failed = playlist("first", null);
        failed.setShownEmpty(true);

        ChannelsProvider.createOrUpdateChannel(mContext, failed);

        assertEquals(1, cards(channelId).size());
    }

    /**
     * E.g. the subscriptions: nobody empties them
     */
    @Test
    public void anotherRowIsNeverEmptied() {
        long channelId = createFilledChannel("first");

        ChannelsProvider.createOrUpdateChannel(mContext, playlist("first", group()));

        assertEquals(1, cards(channelId).size());
    }

    /**
     * Its name and its logo: once for each process, and when they change (e.g. the app's language)
     */
    @Test
    public void aChannelIsWrittenWhenItChanges() {
        ChannelsProvider.createOrUpdateChannel(mContext, playlist("written", group()));
        assertEquals("created", 0, mProvider.mChannelUpdates);

        ChannelsProvider.createOrUpdateChannel(mContext, playlist("written", group()));
        assertEquals("the same", 0, mProvider.mChannelUpdates);

        for (int i = 0; i < 2; i++) {
            ChannelsProvider.createOrUpdateChannel(mContext, playlist("Renamed", "written", group()));
            assertEquals("renamed", 1, mProvider.mChannelUpdates);
        }

        assertEquals("Renamed", mProvider.mChannels.get(0).getAsString(Channels.COLUMN_DISPLAY_NAME));
    }

    private long createFilledChannel(String providerId) {
        ChannelsProvider.createOrUpdateChannel(mContext, playlist(providerId, group()));
        long channelId = mProvider.mChannels.get(0).getAsLong(Channels._ID);
        ChannelsProvider.addClipsToChannel(mContext, channelId, Collections.singletonList(clip("videoA", 0, 1_000)), ACCOUNT);
        assertEquals(1, cards(channelId).size());

        return channelId;
    }

    private static Playlist playlist(String providerId, MediaGroup group) {
        return playlist("Name of " + providerId, providerId, group);
    }

    private static Playlist playlist(String name, String providerId, MediaGroup group) {
        Playlist playlist = new Playlist(name, providerId, contentService -> group);
        playlist.setChannelKey(providerId);
        playlist.setPlaylistUrl("https://www.youtube.com/playlist?list=" + providerId);
        playlist.setLogoResId(-1); // none

        return playlist;
    }

    /**
     * Without videos
     */
    private static MediaGroup group() {
        return (MediaGroup) Proxy.newProxyInstance(MediaGroup.class.getClassLoader(), new Class<?>[]{MediaGroup.class},
                (proxy, method, args) -> "isEmpty".equals(method.getName()) ? (Object) true : null);
    }

    private void publish(Clip... clips) {
        ChannelsProvider.addClipsToChannel(mContext, CHANNEL, Arrays.asList(clips), ACCOUNT);
    }

    private static Clip clip(String videoId, long positionMs, long timeMs) {
        return clip(videoId, videoId, positionMs, timeMs);
    }

    private static Clip titled(String videoId, String title) {
        return clip(videoId, title, 0, 1_000);
    }

    /**
     * Its clip id is another one each time, as MediaItem#getId may be
     */
    private static Clip clip(String videoId, String title, long positionMs, long timeMs) {
        // Not one of i.ytimg.com's: no sharper one is asked for (see WidescreenThumbnail)
        Clip clip = new Clip(title, "Description", DURATION_MS, null, "https://example.com/" + videoId + ".jpg", url(videoId), null,
                false, false, null, videoId + timeMs, null, PreviewPrograms.ASPECT_RATIO_16_9);
        clip.setProgress(ClipProgress.from(positionMs, DURATION_MS, timeMs));

        return clip;
    }

    private static String url(String videoId) {
        return "https://www.youtube.com/watch?v=" + videoId;
    }

    private static List<String> videos(Clip... clips) {
        List<String> result = new ArrayList<>();

        for (Clip clip : clips) {
            result.add(clip.getTitle());
        }

        return result;
    }

    /**
     * By the place the launcher shows them at
     */
    private List<String> shownVideos() {
        List<ContentValues> cards = new ArrayList<>(mProvider.mPrograms.values());
        cards.sort((card1, card2) ->
                card2.getAsInteger(PreviewPrograms.COLUMN_WEIGHT).compareTo(card1.getAsInteger(PreviewPrograms.COLUMN_WEIGHT)));
        List<String> result = new ArrayList<>();

        for (ContentValues card : cards) {
            result.add(card.getAsString(PreviewPrograms.COLUMN_TITLE));
        }

        return result;
    }

    /**
     * The ids the launcher knows them by: others once they're published again
     */
    private Set<Long> cards() {
        return cards(CHANNEL);
    }

    private Set<Long> cards(long channelId) {
        Set<Long> result = new TreeSet<>();

        for (Long id : mProvider.mPrograms.keySet()) {
            if (mProvider.mPrograms.get(id).getAsLong(PreviewPrograms.COLUMN_CHANNEL_ID) == channelId) {
                result.add(id);
            }
        }

        return result;
    }

    /**
     * The launcher's channels too
     */
    public static class ChannelsTvProvider extends FakeTvProvider {
        private static final long FIRST_ID = 100;
        final List<ContentValues> mChannels = new ArrayList<>();
        int mChannelUpdates;
        boolean mIsReversed;

        @Override
        public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
            if (!isChannels(uri)) {
                Cursor cursor = super.query(uri, projection, selection, selectionArgs, sortOrder);
                return mIsReversed ? reverse(cursor) : cursor;
            }

            MatrixCursor cursor = new MatrixCursor(projection);

            for (ContentValues channel : mChannels) {
                Object[] row = new Object[projection.length];

                for (int i = 0; i < row.length; i++) {
                    row[i] = channel.get(projection[i]);
                }

                cursor.addRow(row);
            }

            return cursor;
        }

        private static Cursor reverse(Cursor cursor) {
            MatrixCursor result = new MatrixCursor(cursor.getColumnNames());

            for (boolean isRow = cursor.moveToLast(); isRow; isRow = cursor.moveToPrevious()) {
                Object[] row = new Object[cursor.getColumnCount()];

                for (int i = 0; i < row.length; i++) {
                    row[i] = cursor.getString(i);
                }

                result.addRow(row);
            }

            return result;
        }

        @Override
        public Uri insert(Uri uri, ContentValues values) {
            if (!isChannels(uri)) {
                return super.insert(uri, values);
            }

            ContentValues channel = new ContentValues(values);
            channel.put(Channels._ID, FIRST_ID + mChannels.size());
            mChannels.add(channel);

            return TvContract.buildChannelUri(channel.getAsLong(Channels._ID));
        }

        @Override
        public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
            if (!isChannels(uri)) {
                return super.update(uri, values, selection, selectionArgs);
            }

            mChannelUpdates++;
            mChannels.get((int) (Long.parseLong(uri.getLastPathSegment()) - FIRST_ID)).putAll(values);

            return 1;
        }

        private static boolean isChannels(Uri uri) {
            return "channel".equals(uri.getPathSegments().get(0));
        }
    }
}
