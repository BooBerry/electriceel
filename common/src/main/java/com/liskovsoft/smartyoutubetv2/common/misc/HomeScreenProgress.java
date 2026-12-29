package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;

import androidx.annotation.Nullable;

import com.liskovsoft.leanbackassistant.channels.ChannelsProvider;
import com.liskovsoft.leanbackassistant.media.ClipProgress;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.prefs.HomeScreenPlaylistsData;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Map.Entry;

/**
 * Where the videos were left, for their cards on the launcher's home screen: shown as the player is left (see show), not once the
 * channels are updated, when YouTube may still tell the older place. On the main thread.
 */
public final class HomeScreenProgress {
    /**
     * Not shown yet: of each account (see HomeScreenPlaylistsData.getAccountId), by the video's id. As the video is saved: the account
     * may change before the player is left.
     */
    private static final Map<String, Map<String, ClipProgress>> sProgress = new HashMap<>();

    private HomeScreenProgress() {
    }

    /**
     * @param positionMs the video's length: watched to its end
     */
    public static void add(Context context, Video video, long positionMs, long durationMs) {
        // Not a live stream's: its place in its window says nothing later
        if (context == null || video == null || video.videoId == null || video.isLive || !HomeScreenPlaylistsData.isSupported(context)) {
            return;
        }

        String accountId = HomeScreenPlaylistsData.getAccountId(MediaServiceManager.instance().getSelectedAccount());
        Map<String, ClipProgress> progress = sProgress.get(accountId);

        if (progress == null) {
            progress = new HashMap<>();
            sProgress.put(accountId, progress);
        }

        progress.put(video.videoId, ClipProgress.from(positionMs, durationMs, System.currentTimeMillis()));
    }

    /**
     * The videos were taken out of the account's history. A place of one not shown yet (see add) is older than this: it won't be.
     *
     * @param videoIds null for every video
     */
    public static void remove(Context context, @Nullable Collection<String> videoIds) {
        if (context == null || !HomeScreenPlaylistsData.isSupported(context)) {
            return;
        }

        Context appContext = context.getApplicationContext();
        String accountId = HomeScreenPlaylistsData.getAccountId(MediaServiceManager.instance().getSelectedAccount());

        RxHelper.runAsync(() -> ChannelsProvider.removeProgress(appContext, accountId, videoIds));
    }

    /**
     * Off the main thread: the launcher's data is another process's
     */
    public static void show(Context context) {
        if (context == null || sProgress.isEmpty()) {
            return;
        }

        Context appContext = context.getApplicationContext();
        Map<String, Map<String, ClipProgress>> progress = new HashMap<>(sProgress);
        sProgress.clear();

        RxHelper.runAsync(() -> {
            for (Entry<String, Map<String, ClipProgress>> account : progress.entrySet()) {
                ChannelsProvider.updateProgress(appContext, account.getKey(), account.getValue());
            }
        });
    }
}
