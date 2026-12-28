package com.liskovsoft.leanbackassistant.channels;

import android.app.Application;
import android.content.ComponentName;
import android.content.ContentProvider;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.Color;
import android.media.tv.TvContract;
import android.media.tv.TvContract.PreviewPrograms;
import android.net.Uri;

import com.liskovsoft.leanbackassistant.media.CardProgress;
import com.liskovsoft.leanbackassistant.media.Clip;
import com.liskovsoft.leanbackassistant.media.ClipProgress;
import com.liskovsoft.leanbackassistant.utils.AppUtil;
import com.liskovsoft.sharedutils.helpers.GlobalConstants;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowPackageManager;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * electriceel #260: the progress and the account of the home screen cards, as the launcher's provider gets them. The module has no tests
 * of its own: here, in its package.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ChannelsProviderProgressTest {
    private static final long DURATION_MS = 600_000;
    private static final long FIRST_CHANNEL = 1;
    private static final long SECOND_CHANNEL = 2;
    private static final String FIRST = "First";
    private static final String SECOND = "Second#2";
    private Application mContext;
    private FakeTvProvider mProvider;

    @Before
    public void setUp() {
        mContext = RuntimeEnvironment.getApplication();
        mProvider = Robolectric.setupContentProvider(FakeTvProvider.class, TvContract.AUTHORITY);

        // The cards open the app's launcher activity
        ShadowPackageManager packageManager = Shadows.shadowOf(mContext.getPackageManager());
        ComponentName launcher = new ComponentName(mContext, "com.example.Launcher");
        IntentFilter filter = new IntentFilter(Intent.ACTION_MAIN);
        filter.addCategory(Intent.CATEGORY_LAUNCHER);
        packageManager.addActivityIfNotPresent(launcher);
        packageManager.addIntentFilterForActivity(launcher, filter);
    }

    @Test
    public void aCardHasItsProgressAndItsAccount() throws Exception {
        publish(FIRST_CHANNEL, FIRST, clip("videoA", 300_000, 1_000), clip("videoB", 0, 1_000));

        ContentValues watched = card(FIRST_CHANNEL, "videoA");
        ContentValues notWatched = card(FIRST_CHANNEL, "videoB");

        assertBar(watched, 300_000);
        assertNull("no bar", notWatched.getAsInteger(PreviewPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS));
        assertEquals(FIRST, intent(watched).getStringExtra(AppUtil.ATV_ACCOUNT_ID));
        assertTrue(intent(watched).getBooleanExtra(GlobalConstants.ATV_INTENT, false));
        assertEquals("https://www.youtube.com/watch?v=videoA", intent(watched).getDataString());
        assertEquals(300, CardProgress.from(intent(watched)).getYouTube().startTimeSeconds);
    }

    /**
     * The same video in the rows of two accounts, and another one: only the card of the account it was played as
     */
    @Test
    public void aVideoLeftIsShownOnItsAccountsCard() throws Exception {
        publish(FIRST_CHANNEL, FIRST, clip("videoA", 300_000, 1_000), clip("videoB", 60_000, 1_000));
        publish(SECOND_CHANNEL, SECOND, clip("videoA", 120_000, 1_000));

        ChannelsProvider.updateProgress(mContext, SECOND, left("videoA", 480_000, 2_000));

        assertBar(card(FIRST_CHANNEL, "videoA"), 300_000);
        assertBar(card(FIRST_CHANNEL, "videoB"), 60_000);
        assertBar(card(SECOND_CHANNEL, "videoA"), 480_000);

        // Still opened as before: the account, YouTube's place, the video
        Intent intent = intent(card(SECOND_CHANNEL, "videoA"));
        assertEquals(SECOND, intent.getStringExtra(AppUtil.ATV_ACCOUNT_ID));
        assertTrue(intent.getBooleanExtra(GlobalConstants.ATV_INTENT, false));
        assertEquals("https://www.youtube.com/watch?v=videoA", intent.getDataString());
        assertEquals(120, CardProgress.from(intent).getYouTube().startTimeSeconds);
    }

    /**
     * The first progress of a card without any, and the bar gone back to the start
     */
    @Test
    public void aCardGetsABarAndLosesIt() throws Exception {
        publish(FIRST_CHANNEL, FIRST, clip("videoA", 0, 1_000));

        ChannelsProvider.updateProgress(mContext, FIRST, left("videoA", 90_000, 2_000));
        assertBar(card(FIRST_CHANNEL, "videoA"), 90_000);

        ChannelsProvider.updateProgress(mContext, FIRST, left("videoA", DURATION_MS, 3_000));
        assertBar(card(FIRST_CHANNEL, "videoA"), (int) DURATION_MS);

        ChannelsProvider.updateProgress(mContext, FIRST, left("videoA", 0, 4_000));
        assertBar(card(FIRST_CHANNEL, "videoA"), 0);
    }

    /**
     * Every 15 minutes the row is deleted and published again: with YouTube's place of before, the video's place isn't lost
     */
    @Test
    public void aRowPublishedAgainKeepsThePlayersPlace() throws Exception {
        publish(FIRST_CHANNEL, FIRST, clip("videoA", 300_000, 1_000));
        publish(SECOND_CHANNEL, SECOND, clip("videoA", 300_000, 1_000));
        ChannelsProvider.updateProgress(mContext, FIRST, left("videoA", 480_000, 2_000));

        publish(FIRST_CHANNEL, FIRST, clip("videoB", 0, 3_000), clip("videoA", 300_000, 3_000));

        assertBar(card(FIRST_CHANNEL, "videoA"), 480_000);
        assertEquals(2, cards(FIRST_CHANNEL).size());
        assertBar(card(SECOND_CHANNEL, "videoA"), 300_000);

        // Watched on, on another device
        publish(FIRST_CHANNEL, FIRST, clip("videoA", 540_000, 4_000));

        assertBar(card(FIRST_CHANNEL, "videoA"), 540_000);
    }

    /**
     * Published by a version before the progress: left as it is till the row is published again
     */
    @Test
    public void anOlderCardIsLeftAlone() throws Exception {
        ContentValues values = new ContentValues();
        values.put(PreviewPrograms.COLUMN_CHANNEL_ID, FIRST_CHANNEL);
        values.put(PreviewPrograms.COLUMN_INTENT_URI,
                AppUtil.getInstance(mContext).createAppIntent("https://www.youtube.com/watch?v=videoA").toUri(Intent.URI_INTENT_SCHEME));
        mProvider.insert(PreviewPrograms.CONTENT_URI, values);

        ChannelsProvider.updateProgress(mContext, FIRST, left("videoA", 480_000, 2_000));

        assertFalse(card(FIRST_CHANNEL, "videoA").containsKey(PreviewPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS));

        publish(FIRST_CHANNEL, FIRST, clip("videoA", 300_000, 3_000));

        assertBar(card(FIRST_CHANNEL, "videoA"), 300_000);
    }

    /**
     * Google's launcher draws no bar on these cards: it's in the picture, as long as there's one (see CardPictures). With no place beside
     * it (see FakeTvProvider).
     */
    @Test
    public void googlesLauncherGetsTheBarInThePicture() throws Exception {
        CardPicturesTest.setHome(mContext, CardPictures.GOOGLE_LAUNCHER);
        CardPicturesTest.store(mContext, thumbnail("videoA"));
        CardPicturesTest.store(mContext, thumbnail("videoB"));
        publish(FIRST_CHANNEL, FIRST, pictured("videoA", 300_000, 1_000), pictured("videoB", 0, 1_000));

        assertPicture("videoA", 500);
        assertPicture("videoB", 0);

        ChannelsProvider.updateProgress(mContext, FIRST, left("videoA", 480_000, 2_000));
        ChannelsProvider.updateProgress(mContext, FIRST, left("videoB", 60_000, 2_000));

        assertPicture("videoA", 800);
        assertPicture("videoB", 100);

        // YouTube still tells the older place
        publish(FIRST_CHANNEL, FIRST, pictured("videoA", 300_000, 3_000), pictured("videoB", 0, 3_000));

        assertPicture("videoA", 800);
        assertPicture("videoB", 100);

        ChannelsProvider.removeProgress(mContext, FIRST, Collections.singleton("videoA"));

        assertPicture("videoA", 0);
        assertPicture("videoB", 100);
    }

    /**
     * YouTube tells the video's place with the row: its thumbnail isn't here yet
     */
    @Test
    public void aRowsThumbnailsAreDownloaded() throws Exception {
        CardPicturesTest.setHome(mContext, CardPictures.GOOGLE_LAUNCHER);

        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread answer = answerOnce(server, () -> {});
            publish(FIRST_CHANNEL, FIRST, clip("videoA", thumbnail(server), 300_000, 1_000));
            answer.join(5_000);
        }

        assertDownloaded(card(FIRST_CHANNEL, "videoA"), 500);
    }

    /**
     * The app may be exiting: the video's cards have its place before the thumbnail is asked for, which may take a while. Their bars
     * follow it.
     */
    @Test
    public void theThumbnailIsDownloadedAfterThePlaceIsKept() throws Exception {
        CardPicturesTest.setHome(mContext, CardPictures.GOOGLE_LAUNCHER);
        List<Integer> shownOnRequest = Collections.synchronizedList(new ArrayList<>());

        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            publish(FIRST_CHANNEL, FIRST, clip("videoA", thumbnail(server), 0, 1_000));
            publish(SECOND_CHANNEL, FIRST, clip("videoA", thumbnail(server), 0, 1_000));

            Thread answer = answerOnce(server, () -> {
                for (ContentValues card : mProvider.mPrograms.values()) {
                    shownOnRequest.add(card.getAsInteger(PreviewPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS));
                }
            });
            ChannelsProvider.updateProgress(mContext, FIRST, left("videoA", 480_000, 2_000));
            answer.join(5_000);
        }

        assertEquals("asked for once, for both", Arrays.asList(480_000, 480_000), shownOnRequest);
        assertDownloaded(card(FIRST_CHANNEL, "videoA"), 800);
        assertDownloaded(card(SECOND_CHANNEL, "videoA"), 800);
        assertBar(card(FIRST_CHANNEL, "videoA"), 0);
        assertBar(card(SECOND_CHANNEL, "videoA"), 0);
    }

    /**
     * Every card has its address in the row again once another launcher is the home screen
     */
    @Test
    public void anotherLauncherGetsTheThumbnail() throws Exception {
        CardPicturesTest.store(mContext, thumbnail("videoA"));
        publish(FIRST_CHANNEL, FIRST, pictured("videoA", 300_000, 1_000));

        assertPicture("videoA", 0);

        ChannelsProvider.updateProgress(mContext, FIRST, left("videoA", 480_000, 2_000));

        assertPicture("videoA", 0);
        assertBar(card(FIRST_CHANNEL, "videoA"), 480_000);
    }

    /**
     * The launcher draws a bar there, from a card's place. It copies the card as it is, and tells nobody: the copy has one bar from the
     * start, the one in its picture, and keeps it.
     */
    @Test
    public void aCardAddedToPlayNextHasOneBar() throws Exception {
        CardPicturesTest.setHome(mContext, CardPictures.GOOGLE_LAUNCHER);
        CardPicturesTest.store(mContext, thumbnail("videoA"));
        CardPicturesTest.store(mContext, thumbnail("videoB"));
        publish(FIRST_CHANNEL, FIRST, pictured("videoA", 300_000, 1_000), pictured("videoB", 300_000, 1_000), pictured("videoC", 0, 1_000));

        for (String videoId : new String[]{"videoC", "videoB"}) {
            mProvider.mPlayNext.add(new ContentValues(card(FIRST_CHANNEL, videoId)));
        }

        ContentValues notWatched = mProvider.mPlayNext.get(0);
        ContentValues watched = mProvider.mPlayNext.get(1);
        assertPicture(watched, "videoB", 500);

        mProvider.mUpdates = 0;
        assertFalse(ChannelsProvider.updatePlayNext(mContext));

        assertPicture(notWatched, "videoC", 0);
        assertPicture(watched, "videoB", 500);
        assertEquals("nothing to change", 0, mProvider.mUpdates);

        ChannelsProvider.updateProgress(mContext, FIRST, left("videoB", 480_000, 2_000));

        assertPicture(watched, "videoB", 800);
        assertPicture("videoA", 500);
        assertPicture("videoB", 800);

        // On another device
        publish(FIRST_CHANNEL, FIRST, pictured("videoB", 540_000, 3_000));
        ChannelsProvider.updatePlayNext(mContext);

        assertPicture(watched, "videoB", 900);

        ChannelsProvider.removeProgress(mContext, FIRST, null);

        assertPicture(watched, "videoB", 0);
        assertBar(watched, 0);
    }

    /**
     * No picture can be made anymore: the launcher draws the bar, once the picture with the one in it is gone
     */
    @Test
    public void aCardInPlayNextLosesItsPicture() throws Exception {
        CardPicturesTest.setHome(mContext, CardPictures.GOOGLE_LAUNCHER);
        CardPicturesTest.store(mContext, thumbnail("videoA"));
        publish(FIRST_CHANNEL, FIRST, pictured("videoA", 300_000, 1_000));
        ContentValues card = new ContentValues(card(FIRST_CHANNEL, "videoA"));
        mProvider.mPlayNext.add(card);
        assertTrue(CardPictures.getFile(mContext, thumbnail("videoA")).delete());

        assertTrue("the place is left", ChannelsProvider.updatePlayNext(mContext));

        assertPicture(card, "videoA", 0);
        assertBar(card, 0);

        assertFalse(ChannelsProvider.updatePlayNext(mContext));

        assertPicture(card, "videoA", 0);
        assertBar(card, 300_000);

        mProvider.mUpdates = 0;
        assertFalse(ChannelsProvider.updatePlayNext(mContext));
        assertEquals("nothing to change", 0, mProvider.mUpdates);

        CardPicturesTest.store(mContext, thumbnail("videoA"));
        ChannelsProvider.updatePlayNext(mContext);

        assertPicture(card, "videoA", 500);
    }

    /**
     * Also the picture of a card the user added to Play Next, gone from its row since
     */
    @Test
    public void thePicturesOfCardsAreKept() throws Exception {
        CardPicturesTest.setHome(mContext, CardPictures.GOOGLE_LAUNCHER);

        for (String videoId : new String[]{"videoA", "videoB", "videoC"}) {
            CardPicturesTest.store(mContext, thumbnail(videoId));
        }

        publish(FIRST_CHANNEL, FIRST, pictured("videoA", 300_000, 1_000), pictured("videoB", 300_000, 1_000),
                pictured("videoC", 300_000, 1_000));
        Uri inRow = picture("videoA");
        Uri inPlayNext = picture("videoB");
        Uri gone = picture("videoC");
        mProvider.mPlayNext.add(new ContentValues(card(FIRST_CHANNEL, "videoB")));
        publish(FIRST_CHANNEL, FIRST, pictured("videoA", 300_000, 1_000));
        CardPicturesTest.makeOld(mContext);

        mProvider.mIsFailing = true;
        ChannelsProvider.deleteUnusedPictures(mContext);
        assertNotNull("the cards aren't known", CardPictures.getThumbnail(mContext, gone));

        mProvider.mIsFailing = false;
        ChannelsProvider.deleteUnusedPictures(mContext);

        assertNotNull(CardPictures.getThumbnail(mContext, inRow));
        assertNotNull(CardPictures.getThumbnail(mContext, inPlayNext));
        assertNull(CardPictures.getThumbnail(mContext, gone));
    }

    /**
     * One request only: a second one isn't answered
     */
    private static Thread answerOnce(ServerSocket server, Runnable onRequest) {
        Thread result = new Thread(() -> {
            try (Socket socket = server.accept()) {
                onRequest.run();
                byte[] body = CardPicturesTest.jpeg(Color.BLACK);
                OutputStream out = socket.getOutputStream();
                out.write(("HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Length: " + body.length + "\r\n\r\n").getBytes());
                out.write(body);
                out.flush();
                socket.shutdownOutput();

                while (socket.getInputStream().read() != -1) {
                    // the request, read: else the answer may be lost with it
                }
            } catch (IOException e) {
                // the test fails: nothing was asked, or nothing came
            }
        });
        result.start();

        return result;
    }

    private static String thumbnail(ServerSocket server) {
        return "http://127.0.0.1:" + server.getLocalPort() + "/thumbnail.jpg";
    }

    private void assertDownloaded(ContentValues card, int progress) {
        Uri picture = Uri.parse(card.getAsString(PreviewPrograms.COLUMN_POSTER_ART_URI));
        assertEquals(progress, CardPictures.getProgress(picture));
        assertNotNull(CardPictures.getThumbnail(mContext, picture));
    }

    private static String thumbnail(String videoId) {
        // Not one of i.ytimg.com's: no sharper one is asked for (see WidescreenThumbnail)
        return "https://example.com/" + videoId + ".jpg";
    }

    private Uri picture(String videoId) throws Exception {
        return Uri.parse(card(FIRST_CHANNEL, videoId).getAsString(PreviewPrograms.COLUMN_POSTER_ART_URI));
    }

    /**
     * @param progress of ProgressPicture#MAX_PROGRESS, 0 for the thumbnail itself
     */
    private void assertPicture(String videoId, int progress) throws Exception {
        assertPicture(card(FIRST_CHANNEL, videoId), videoId, progress);
    }

    private void assertPicture(ContentValues card, String videoId, int progress) {
        Uri picture = Uri.parse(card.getAsString(PreviewPrograms.COLUMN_POSTER_ART_URI));

        if (progress == 0) {
            assertEquals(thumbnail(videoId), picture.toString());
        } else {
            assertEquals(progress, CardPictures.getProgress(picture));
            assertNotNull(CardPictures.getThumbnail(mContext, picture));
        }
    }

    private void publish(long channelId, String accountId, Clip... clips) {
        ChannelsProvider.addClipsToChannel(mContext, channelId, Arrays.asList(clips), accountId);
    }

    /**
     * @param positionMs as YouTube tells it
     */
    private static Clip clip(String videoId, long positionMs, long timeMs) {
        return clip(videoId, null, positionMs, timeMs);
    }

    private static Clip pictured(String videoId, long positionMs, long timeMs) {
        return clip(videoId, thumbnail(videoId), positionMs, timeMs);
    }

    private static Clip clip(String videoId, String cardUrl, long positionMs, long timeMs) {
        Clip clip = new Clip(videoId, null, DURATION_MS, null, cardUrl, "https://www.youtube.com/watch?v=" + videoId, null, false, false,
                null, videoId, null, PreviewPrograms.ASPECT_RATIO_16_9);
        clip.setProgress(ClipProgress.from(positionMs, DURATION_MS, timeMs));

        return clip;
    }

    private static Map<String, ClipProgress> left(String videoId, long positionMs, long timeMs) {
        return Collections.singletonMap(videoId, ClipProgress.from(positionMs, DURATION_MS, timeMs));
    }

    private static void assertBar(ContentValues card, int positionMs) {
        assertEquals(positionMs, (int) card.getAsInteger(PreviewPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS));
        assertEquals(DURATION_MS, (int) card.getAsInteger(PreviewPrograms.COLUMN_DURATION_MILLIS));
    }

    private ContentValues card(long channelId, String videoId) throws Exception {
        for (ContentValues card : cards(channelId)) {
            if (videoId.equals(intent(card).getData().getQueryParameter("v"))) {
                return card;
            }
        }

        throw new AssertionError("No card of " + videoId);
    }

    private List<ContentValues> cards(long channelId) {
        List<ContentValues> result = new ArrayList<>();

        for (ContentValues card : mProvider.mPrograms.values()) {
            if (card.getAsLong(PreviewPrograms.COLUMN_CHANNEL_ID) == channelId) {
                result.add(card);
            }
        }

        return result;
    }

    private static Intent intent(ContentValues card) throws Exception {
        return Intent.parseUri(card.getAsString(PreviewPrograms.COLUMN_INTENT_URI), Intent.URI_INTENT_SCHEME);
    }

    /**
     * The launcher's programs. As the system's, it refuses an app's selection. No card may have two bars at any time: the one in its
     * picture, and a place the launcher draws one from.
     */
    public static class FakeTvProvider extends ContentProvider {
        private final Map<Long, ContentValues> mPrograms = new LinkedHashMap<>();
        private final List<ContentValues> mPlayNext = new ArrayList<>();
        private boolean mIsFailing;
        private int mUpdates;
        private long mLastId;

        @Override
        public boolean onCreate() {
            return true;
        }

        @Override
        public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
            refuseSelection(selection);
            MatrixCursor cursor = new MatrixCursor(projection);

            if (mIsFailing) {
                throw new IllegalStateException("Not now");
            }

            if (uri.equals(TvContract.WatchNextPrograms.CONTENT_URI)) {
                for (int i = 0; i < mPlayNext.size(); i++) {
                    cursor.addRow(getRow(projection, i, mPlayNext.get(i)));
                }

                return cursor;
            }

            for (Map.Entry<Long, ContentValues> program : new ArrayList<>(mPrograms.entrySet())) {
                if (isOf(uri, program.getKey(), program.getValue())) {
                    cursor.addRow(getRow(projection, program.getKey(), program.getValue()));
                }
            }

            return cursor;
        }

        @Override
        public Uri insert(Uri uri, ContentValues values) {
            refuseTwoBars(values);
            mPrograms.put(++mLastId, new ContentValues(values));
            return ContentUris.withAppendedId(PreviewPrograms.CONTENT_URI, mLastId);
        }

        @Override
        public int delete(Uri uri, String selection, String[] selectionArgs) {
            refuseSelection(selection);
            int size = mPrograms.size();
            mPrograms.entrySet().removeIf(program -> isOf(uri, program.getKey(), program.getValue()));

            return size - mPrograms.size();
        }

        @Override
        public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
            refuseSelection(selection);
            mUpdates++;

            if (uri.toString().startsWith(TvContract.WatchNextPrograms.CONTENT_URI.toString())) {
                ContentValues program = mPlayNext.get((int) ContentUris.parseId(uri));
                program.putAll(values);
                refuseTwoBars(program);
                return 1;
            }

            int updated = 0;

            for (Map.Entry<Long, ContentValues> program : mPrograms.entrySet()) {
                if (isOf(uri, program.getKey(), program.getValue())) {
                    program.getValue().putAll(values);
                    refuseTwoBars(program.getValue());
                    updated++;
                }
            }

            return updated;
        }

        @Override
        public String getType(Uri uri) {
            return null;
        }

        private static boolean isOf(Uri uri, long id, ContentValues values) {
            String channelId = uri.getQueryParameter("channel");

            if (channelId != null) {
                return channelId.equals(values.getAsString(PreviewPrograms.COLUMN_CHANNEL_ID));
            }

            return uri.getPathSegments().size() < 2 || ContentUris.parseId(uri) == id;
        }

        private static Object[] getRow(String[] projection, long id, ContentValues program) {
            Object[] row = new Object[projection.length];

            for (int i = 0; i < projection.length; i++) {
                row[i] = PreviewPrograms._ID.equals(projection[i]) ? (Object) id : program.get(projection[i]);
            }

            return row;
        }

        private static void refuseTwoBars(ContentValues program) {
            String picture = program.getAsString(PreviewPrograms.COLUMN_POSTER_ART_URI);
            Integer positionMs = program.getAsInteger(PreviewPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS);

            if (picture != null && picture.startsWith("content://") && positionMs != null && positionMs > 0) {
                throw new AssertionError("Two bars: " + program);
            }
        }

        private static void refuseSelection(String selection) {
            if (selection != null) {
                throw new SecurityException("Selection not allowed");
            }
        }
    }
}
