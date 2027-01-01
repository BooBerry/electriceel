package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.source.sabr.DefaultSabrChunkSource.LiveAdHold;
import com.liskovsoft.sharedutils.helpers.Helpers;

/**
 * A live stream's media held back by its server for the broadcaster's ad break (see
 * DefaultSabrChunkSource.LiveHeadWaitListener#onLiveAdHold): the last hold told, for the error fixer, which acts on it (see
 * ErrorFixerController#applyAdHold). Not a wait for the stream's head (see LiveHeadWaits): it ends neither as the head goes on nor as the
 * break is over, for a place before the break's end. Told on the loader's thread, read on the main one.
 */
public final class LiveAdHolds {
    @Nullable
    private static LiveAdHold sLast;
    private static long sLastMs;
    @Nullable
    private static volatile Runnable sListener;

    private LiveAdHolds() {
    }

    public static void onHold(LiveAdHold hold) {
        synchronized (LiveAdHolds.class) {
            sLast = hold;
            sLastMs = SystemClock.elapsedRealtime();
        }

        Runnable listener = sListener;

        if (listener != null) {
            listener.run();
        }
    }

    /**
     * @param listener run on the loader's thread after each hold told
     */
    public static void setListener(@Nullable Runnable listener) {
        sListener = listener;
    }

    /**
     * The last one of the video, told in the last ms given and since #clear, null for none
     */
    @Nullable
    public static synchronized LiveAdHold getLast(String videoId, long windowMs) {
        return sLast != null && Helpers.equals(sLast.videoId, videoId) && SystemClock.elapsedRealtime() - sLastMs <= windowMs ? sLast : null;
    }

    /**
     * The player went to another position, or plays another source: the holds told till now are of the one before
     */
    public static synchronized void clear() {
        sLast = null;
    }

    @VisibleForTesting
    public static void resetForTesting() {
        clear();
        sListener = null;
    }
}
