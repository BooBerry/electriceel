package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;

import com.liskovsoft.mediaserviceinterfaces.MediaItemService;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import io.reactivex.Observable;

import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PlaylistOrderKeeperTest {
    private static final String ACCOUNT = "one@example.com";
    private static final String OTHER_ACCOUNT = "two@example.com";
    private static final String WATCH_LATER = WatchLaterManager.WATCH_LATER_PLAYLIST_ID;
    private static final String PLAYLIST = "PLclimbing";
    private static final long MINUTE_MS = 60 * 1_000;
    // What happened, in order: "send <playlist> <order>" and "load"
    private final List<String> mEvents = new ArrayList<>();
    private Context mContext;
    private GeneralData mGeneralData;
    private MainUIData mMainUIData;
    private String mAccount = ACCOUNT;
    private boolean mIsSendFailing;

    @Before
    public void setUp() {
        mContext = RuntimeEnvironment.getApplication();
        GlobalPreferences.instance(mContext);
        mGeneralData = GeneralData.instance(mContext);
        mMainUIData = MainUIData.instance(mContext);
        mMainUIData.setPlaylistOrderSource(MainUIData.PLAYLIST_ORDER_LOCAL);
        PlaylistOrderKeeper.setForTesting((playlistId, playlistOrder) -> Observable.create(emitter -> {
            mEvents.add("send " + playlistId + " " + playlistOrder);

            if (mIsSendFailing) {
                emitter.onError(new IOException("Unable to resolve host"));
            } else {
                emitter.onComplete();
            }
        }), () -> mAccount);
    }

    @After
    public void tearDown() {
        mGeneralData.setPlaylistOrder(WATCH_LATER, -1);
        mGeneralData.setPlaylistOrder(PLAYLIST, -1);
        // Back to the default for the next tests
        mMainUIData.setPlaylistOrderSource(MainUIData.PLAYLIST_ORDER_YOUTUBE);
    }

    @Test
    public void noOrderPicked_onlyLoads() {
        load(WATCH_LATER);

        assertEquals(Collections.singletonList("load"), mEvents);
    }

    @Test
    public void pickedOrder_isSentBeforeTheLoad() {
        mGeneralData.setPlaylistOrder(WATCH_LATER, MediaItemService.PLAYLIST_ORDER_ADDED_DATE_NEWER_FIRST);

        load(WATCH_LATER);

        assertEquals(Arrays.asList("send WL 1", "load"), mEvents);
    }

    @Test
    public void reloadSoonAfter_doesNotSendAgain() {
        mGeneralData.setPlaylistOrder(WATCH_LATER, MediaItemService.PLAYLIST_ORDER_ADDED_DATE_NEWER_FIRST);

        load(WATCH_LATER);
        load(WATCH_LATER);
        PlaylistOrderKeeper.setSentTimeForTesting(ACCOUNT, WATCH_LATER, 9 * MINUTE_MS);
        load(WATCH_LATER);

        assertEquals(Arrays.asList("send WL 1", "load", "load", "load"), mEvents);
    }

    @Test
    public void reloadAfterThePeriod_sendsAgain() {
        mGeneralData.setPlaylistOrder(WATCH_LATER, MediaItemService.PLAYLIST_ORDER_ADDED_DATE_NEWER_FIRST);
        PlaylistOrderKeeper.setSentTimeForTesting(ACCOUNT, WATCH_LATER, 11 * MINUTE_MS);

        load(WATCH_LATER);

        assertEquals(Arrays.asList("send WL 1", "load"), mEvents);
    }

    @Test
    public void failedSend_stillLoads_andTheNextLoadSendsAgain() {
        mGeneralData.setPlaylistOrder(WATCH_LATER, MediaItemService.PLAYLIST_ORDER_ADDED_DATE_NEWER_FIRST);
        mIsSendFailing = true;

        load(WATCH_LATER);
        mIsSendFailing = false;
        load(WATCH_LATER);

        assertEquals(Arrays.asList("send WL 1", "load", "send WL 1", "load"), mEvents);
    }

    @Test
    public void eachAccountAndPlaylist_isSentOnItsOwn() {
        mGeneralData.setPlaylistOrder(WATCH_LATER, MediaItemService.PLAYLIST_ORDER_ADDED_DATE_NEWER_FIRST);
        mGeneralData.setPlaylistOrder(PLAYLIST, MediaItemService.PLAYLIST_ORDER_PUBLISHED_DATE_OLDER_FIRST);

        load(WATCH_LATER);
        load(PLAYLIST);
        mAccount = OTHER_ACCOUNT;
        load(WATCH_LATER);

        assertEquals(Arrays.asList("send WL 1", "load", "send PLclimbing 5", "load", "send WL 1", "load"), mEvents);
    }

    @Test
    public void signedOut_orNoPlaylist_onlyLoads() {
        mGeneralData.setPlaylistOrder(WATCH_LATER, MediaItemService.PLAYLIST_ORDER_ADDED_DATE_NEWER_FIRST);

        load(null);
        mAccount = null;
        load(WATCH_LATER);

        assertEquals(Arrays.asList("load", "load"), mEvents);
    }

    @Test
    public void add_sendsTheOrder_removeDoesNot() {
        mGeneralData.setPlaylistOrder(WATCH_LATER, MediaItemService.PLAYLIST_ORDER_ADDED_DATE_NEWER_FIRST);

        PlaylistOrderKeeper.onPlaylistEdited(mContext, WATCH_LATER, false);
        PlaylistOrderKeeper.onPlaylistEdited(null, WATCH_LATER, true);
        assertEquals(Collections.emptyList(), mEvents);

        PlaylistOrderKeeper.onPlaylistEdited(mContext, WATCH_LATER, true);
        PlaylistOrderKeeper.onPlaylistEdited(mContext, WATCH_LATER, true);
        load(WATCH_LATER);

        assertEquals(Arrays.asList("send WL 1", "load"), mEvents);
    }

    /**
     * YouTube's saved order: a change made in another app stays (#290). Sending again picks up where it left off once local is picked.
     */
    @Test
    public void youTubeOrder_isNotSentAgain_untilLocalIsPicked() {
        mGeneralData.setPlaylistOrder(PLAYLIST, MediaItemService.PLAYLIST_ORDER_POPULARITY);
        mMainUIData.setPlaylistOrderSource(MainUIData.PLAYLIST_ORDER_YOUTUBE);

        load(PLAYLIST);
        PlaylistOrderKeeper.onPlaylistEdited(mContext, PLAYLIST, true);
        assertEquals(Collections.singletonList("load"), mEvents);

        mMainUIData.setPlaylistOrderSource(MainUIData.PLAYLIST_ORDER_LOCAL);
        load(PLAYLIST);

        assertEquals(Arrays.asList("load", "send PLclimbing 3", "load"), mEvents);
    }

    private void load(String playlistId) {
        PlaylistOrderKeeper.beforeLoad(mContext, playlistId, Observable.fromCallable(() -> mEvents.add("load")))
                .blockingSubscribe();
    }
}
