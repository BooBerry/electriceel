package com.liskovsoft.smartyoutubetv2.common.misc;

import android.app.Application;
import android.content.ComponentName;
import android.content.ContentValues;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.media.tv.TvContract;
import android.media.tv.TvContract.PreviewPrograms;

import com.liskovsoft.leanbackassistant.channels.ChannelsProviderProgressTest.FakeTvProvider;
import com.liskovsoft.leanbackassistant.media.CardProgress;
import com.liskovsoft.leanbackassistant.media.ClipProgress;
import com.liskovsoft.leanbackassistant.utils.AppUtil;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.service.VideoStateService;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu.VideoMenuPresenter;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowPackageManager;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.assertEquals;

/**
 * electriceel #260: the card of a video shows where it was left as the player is left, not once the row is updated
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class HomeScreenProgressTest {
    private static final long DURATION_MS = 600_000;
    private static final String VIDEO_ID = "dQw4w9WgXcQ";
    private static final String OTHER_VIDEO_ID = "9lKpEOEbr0U";
    private Application mContext;

    @Before
    public void setUp() {
        mContext = RuntimeEnvironment.getApplication();
        setAndroidTVLauncher(true);
        Robolectric.setupContentProvider(FakeTvProvider.class, TvContract.AUTHORITY);

        // The cards open the app's launcher activity
        ShadowPackageManager packageManager = Shadows.shadowOf(mContext.getPackageManager());
        ComponentName launcher = new ComponentName(mContext, "com.example.Launcher");
        IntentFilter filter = new IntentFilter(Intent.ACTION_MAIN);
        filter.addCategory(Intent.CATEGORY_LAUNCHER);
        packageManager.addActivityIfNotPresent(launcher);
        packageManager.addIntentFilterForActivity(launcher, filter);

        publish(VIDEO_ID);
        publish(OTHER_VIDEO_ID);
    }

    @After
    public void tearDown() {
        setAndroidTVLauncher(null); // checked again
    }

    /**
     * Two videos played before the player was left, the first one saved twice
     */
    @Test
    public void theVideosLeftAreShownOnceThePlayerIsLeft() throws InterruptedException {
        HomeScreenProgress.add(mContext, video(VIDEO_ID), 100_000, DURATION_MS);
        HomeScreenProgress.add(mContext, video(VIDEO_ID), 300_000, DURATION_MS);
        HomeScreenProgress.add(mContext, video(OTHER_VIDEO_ID), DURATION_MS, DURATION_MS);

        Thread.sleep(50);
        assertEquals("not yet", 0, getBar(VIDEO_ID));

        HomeScreenProgress.show(mContext);

        waitForBar(VIDEO_ID, 300_000);
        waitForBar(OTHER_VIDEO_ID, DURATION_MS);
    }

    /**
     * Reset progress, of a video whose length its menu knows, and of one it doesn't
     */
    @Test
    public void aProgressResetIsOffTheCards() throws InterruptedException {
        HomeScreenProgress.add(mContext, video(VIDEO_ID), 300_000, DURATION_MS);
        HomeScreenProgress.add(mContext, video(OTHER_VIDEO_ID), 300_000, DURATION_MS);
        HomeScreenProgress.show(mContext);
        waitForBar(VIDEO_ID, 300_000);
        waitForBar(OTHER_VIDEO_ID, 300_000);
        VideoStateService service = VideoStateService.instance(mContext);
        service.save(new VideoStateService.State(video(VIDEO_ID), 300_000, DURATION_MS));

        VideoMenuPresenter.resetProgress(mContext, video(VIDEO_ID));
        waitForBar(VIDEO_ID, 0);
        VideoMenuPresenter.resetProgress(mContext, video(OTHER_VIDEO_ID));
        waitForBar(OTHER_VIDEO_ID, 0);

        service.removeByVideoId(VIDEO_ID);
        service.removeByVideoId(OTHER_VIDEO_ID);
    }

    /**
     * Its place in its window says nothing later
     */
    @Test
    public void aLiveStreamIsNotShown() throws InterruptedException {
        Video live = video(VIDEO_ID);
        live.isLive = true;

        HomeScreenProgress.add(mContext, live, 300_000, DURATION_MS);
        HomeScreenProgress.add(mContext, video(OTHER_VIDEO_ID), 60_000, DURATION_MS);
        HomeScreenProgress.show(mContext);

        waitForBar(OTHER_VIDEO_ID, 60_000);
        assertEquals(0, getBar(VIDEO_ID));
    }

    /**
     * One that has the channels (see HomeScreenPlaylistsData#isSupported)
     */
    private static void setAndroidTVLauncher(Boolean isAndroidTVLauncher) {
        ReflectionHelpers.setStaticField(Helpers.class, "sIsAndroidTVLauncher", isAndroidTVLauncher);
    }

    private static Video video(String videoId) {
        Video video = new Video();
        video.videoId = videoId;
        return video;
    }

    /**
     * A card of the signed out row, not watched
     */
    private void publish(String videoId) {
        Intent intent = AppUtil.getInstance(mContext).createChannelIntent("https://www.youtube.com/watch?v=" + videoId, "anonymous",
                CardProgress.update(null, ClipProgress.from(0, DURATION_MS, 1_000)));
        ContentValues card = new ContentValues();
        card.put(PreviewPrograms.COLUMN_CHANNEL_ID, 1);
        card.put(PreviewPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS, 0);
        card.put(PreviewPrograms.COLUMN_INTENT_URI, intent.toUri(Intent.URI_INTENT_SCHEME));
        mContext.getContentResolver().insert(PreviewPrograms.CONTENT_URI, card);
    }

    /**
     * Shown off the main thread
     */
    private void waitForBar(String videoId, long positionMs) throws InterruptedException {
        long deadlineMs = System.currentTimeMillis() + 5_000;

        while (getBar(videoId) != positionMs && System.currentTimeMillis() < deadlineMs) {
            Thread.sleep(5);
        }

        assertEquals(positionMs, getBar(videoId));
    }

    private long getBar(String videoId) {
        String[] columns = {PreviewPrograms.COLUMN_INTENT_URI, PreviewPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS};

        try (Cursor cursor = mContext.getContentResolver().query(PreviewPrograms.CONTENT_URI, columns, null, null, null)) {
            while (cursor.moveToNext()) {
                if (cursor.getString(0).contains(videoId)) {
                    return cursor.getLong(1);
                }
            }
        }

        throw new AssertionError("No card of " + videoId);
    }
}
