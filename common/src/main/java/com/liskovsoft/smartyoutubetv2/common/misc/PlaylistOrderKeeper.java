package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;

import androidx.annotation.Nullable;

import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData;
import com.liskovsoft.youtubeapi.service.YouTubeMediaItemService;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import io.reactivex.Observable;

/**
 * With the local order of each playlist (see MainUIData#PLAYLIST_ORDER_LOCAL, in Settings - Sort options - Order of playlist contents),
 * sends YouTube the order picked for a playlist in the Playlist order menu (see AppDialogUtil.showPlaylistOrderDialog) again:
 * before the playlist is read, and after a video is added to it in the app. YouTube doesn't keep it: a Watch later set to newest
 * added first on 2026-11-22 was back to oldest added first by 2026-12-07, with the videos added since at the bottom.<br/>
 * The order is a sort that YouTube applies whenever the playlist is read, so sending it again puts every video in place, also the
 * ones added while it was lost.<br/>
 * At most once per {@link #RESEND_PERIOD_MS} for each account and playlist, so reopening or refreshing a playlist costs nothing.<br/>
 * It also undoes a change made in another app, which YouTube's saved order (MainUIData#PLAYLIST_ORDER_YOUTUBE) keeps: nothing is sent
 * again then (#290).
 */
public final class PlaylistOrderKeeper {
    private static final String TAG = PlaylistOrderKeeper.class.getSimpleName();
    static final long RESEND_PERIOD_MS = 10 * 60 * 1_000;
    // When the order was last sent, or is being sent, by account and playlist (see getKey)
    private static final Map<String, Long> sSentTimes = new ConcurrentHashMap<>();
    private static Sender sSender = (playlistId, playlistOrder) ->
            YouTubeMediaItemService.instance().setPlaylistOrderObserve(playlistId, playlistOrder);
    private static AccountSource sAccountSource = () -> WatchLaterManager.getAccountKey(MediaServiceManager.instance().getSelectedAccount());

    interface Sender {
        Observable<Void> send(String playlistId, int playlistOrder);
    }

    interface AccountSource {
        /**
         * @return the signed-in account or null
         */
        @Nullable
        String getAccount();
    }

    private PlaylistOrderKeeper() {
    }

    /**
     * @param playlistId the playlist the load reads (e.g. Video.findPlaylistId), or null when it's none
     * @return the load, after the saved order of the playlist is sent again when it's due. The load runs also when that fails.
     */
    public static <T> Observable<T> beforeLoad(@Nullable Context context, @Nullable String playlistId, Observable<T> load) {
        // The load is kept by presenters that outlive an activity (e.g. BrowsePresenter's sections)
        Context appContext = context != null ? context.getApplicationContext() : null;

        return Observable.defer(() -> {
            Observable<Void> send = sendIfDue(appContext, playlistId);

            return send == null ? load : send.ignoreElements().onErrorComplete().andThen(load);
        });
    }

    /**
     * A video was added to the playlist (true) or removed from it in the app. Only an add sends the order, in the background.
     */
    public static void onPlaylistEdited(@Nullable Context context, @Nullable String playlistId, boolean isAdded) {
        if (!isAdded) {
            return;
        }

        Observable<Void> send = sendIfDue(context, playlistId);

        if (send != null) {
            // The error is logged in sendIfDue
            RxHelper.execute(send, error -> {});
        }
    }

    @Nullable
    private static Observable<Void> sendIfDue(@Nullable Context context, @Nullable String playlistId) {
        // No context before the app is initialized (GlobalPreferences)
        if (context == null || playlistId == null) {
            return null;
        }

        if (MainUIData.instance(context).getPlaylistOrderSource() != MainUIData.PLAYLIST_ORDER_LOCAL) {
            return null;
        }

        int playlistOrder = GeneralData.instance(context).getPlaylistOrder(playlistId);
        String account = sAccountSource.getAccount();

        if (playlistOrder == -1 || account == null) {
            return null;
        }

        String key = getKey(account, playlistId);
        long now = System.currentTimeMillis();
        Long sentTime = sSentTimes.get(key);

        if (sentTime != null && now - sentTime < RESEND_PERIOD_MS) {
            return null;
        }

        // Also while it's sent: loads at the same time send it once
        sSentTimes.put(key, now);
        Log.d(TAG, "Sending the order %s of the playlist %s again", playlistOrder, playlistId);

        // Not sent, so sent again by the next load or add
        return sSender.send(playlistId, playlistOrder)
                .doOnError(error -> {
                    sSentTimes.remove(key, now);
                    Log.e(TAG, "The order of the playlist %s wasn't sent: %s", playlistId, error.getMessage());
                })
                // e.g. the section was left: disposing cancels the request
                .doOnDispose(() -> sSentTimes.remove(key, now));
    }

    private static String getKey(String account, String playlistId) {
        return account + "\n" + playlistId;
    }

    static void setForTesting(Sender sender, AccountSource accountSource) {
        sSender = sender;
        sAccountSource = accountSource;
        sSentTimes.clear();
    }

    static void setSentTimeForTesting(String account, String playlistId, long agoMs) {
        sSentTimes.put(getKey(account, playlistId), System.currentTimeMillis() - agoMs);
    }
}
