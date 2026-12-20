package com.liskovsoft.smartyoutubetv2.common.diagnostics;

import android.text.TextUtils;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * The player's last surface changes (see the app's ExoPlayerController: AnalyticsListener#onSurfaceSizeChanged): what size it went to and
 * when. A renderer's error in a surface change (a codec that threw while it was released for the new surface) says which changes came
 * just before (see ErrorFixerController#onEngineError). GFPDXMFC #5: a HiSilicon codec threw in MediaCodec.stop from setSurface, and
 * nothing told what had changed the surface. Of the main thread.
 */
public final class SurfaceChanges {
    /**
     * Changes kept, and told with an error within this long of them
     */
    private static final int MAX_KEPT = 4;
    @VisibleForTesting
    static final long TOLD_MS = 10_000;
    private static final ArrayDeque<long[]> sChanges = new ArrayDeque<>();

    private SurfaceChanges() {
    }

    /**
     * @param width 0 with height 0 for no surface, -1 for a size not known yet
     * @param nowMs elapsed realtime
     */
    public static synchronized void onChanged(int width, int height, long nowMs) {
        sChanges.addLast(new long[]{nowMs, width, height});

        while (sChanges.size() > MAX_KEPT) {
            sChanges.removeFirst();
        }
    }

    /**
     * The changes of the last TOLD_MS, the newest first, e.g. "1920x1080 0.2 s ago, none 1.4 s ago": null for none
     *
     * @param nowMs elapsed realtime
     */
    @Nullable
    public static synchronized String describe(long nowMs) {
        List<String> parts = new ArrayList<>(MAX_KEPT);

        for (Iterator<long[]> it = sChanges.descendingIterator(); it.hasNext(); ) {
            long[] change = it.next();
            long agoMs = nowMs - change[0];

            if (agoMs < 0 || agoMs > TOLD_MS) {
                continue;
            }

            String size = change[1] == 0 && change[2] == 0 ? "none" : change[1] < 0 ? "size not known" : change[1] + "x" + change[2];
            parts.add(String.format(Locale.US, "%s %.1f s ago", size, agoMs / 1_000f));
        }

        return parts.isEmpty() ? null : TextUtils.join(", ", parts);
    }

    @VisibleForTesting
    static synchronized void reset() {
        sChanges.clear();
    }
}
