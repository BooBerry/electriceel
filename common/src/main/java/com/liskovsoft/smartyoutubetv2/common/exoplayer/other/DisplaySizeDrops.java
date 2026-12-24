package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

/**
 * The format bigger than the display that last dropped frames on it (see ErrorFixerController#applyDisplaySizeLowering): its codec, size
 * and frame rate, and the display's size then. Kept across runs, as the kinds of FrameDropCodecs are: the display and the decoder are the
 * same in every run, and each run paid a video of drops to learn it again. An HKC 720p TV with 903 MB, whose runs last about an hour,
 * dropped frames on AVC 1080p seven times in two days (9WYQHBKT #3, 6QD5CYSK #1, ZKVH81BK #1, 5V8MA9ZF #1-#2, 6MA40PDA #1, MR5Y9GWG
 * #1: the last two five hours apart), lowered to 720p each time it was caught; a Skyworth 720p TV twice (WECNAS0Y #1, N72E5HEY #3).
 * Kept KEEP_MS (e.g. a firmware update may mend the decoder), and for the display it was told on: another one has its own.
 */
public final class DisplaySizeDrops {
    private static final String PREFS = "display_size_drops";
    private static final String KEY_CODEC = "codec";
    private static final String KEY_SIZE = "size";
    private static final String KEY_FRAME_RATE = "frame_rate";
    private static final String KEY_DISPLAY_SIZE = "display_size";
    private static final String KEY_TIME = "time";
    @VisibleForTesting
    static final long KEEP_MS = 30L * 24 * 60 * 60 * 1_000;
    @VisibleForTesting
    static Clock sClock = System::currentTimeMillis;

    @VisibleForTesting
    interface Clock {
        long now();
    }

    /**
     * Of a format that dropped frames on a display smaller than it
     */
    public static final class Drop {
        public final String codec;
        /**
         * The format's shorter side, as 1080 of 1920x1080
         */
        public final int size;
        public final float frameRate;

        private Drop(String codec, int size, float frameRate) {
            this.codec = codec;
            this.size = size;
            this.frameRate = frameRate;
        }
    }

    private DisplaySizeDrops() {
    }

    /**
     * @param size the format's shorter side
     * @param displaySize the longest side of the display's biggest mode (see DeviceCapabilities#getLargestModeSize)
     */
    public static synchronized void remember(@Nullable Context context, @Nullable String codec, int size, float frameRate, int displaySize) {
        if (context == null || codec == null || size <= 0 || displaySize <= 0) {
            return;
        }

        getPrefs(context).edit()
                .putString(KEY_CODEC, codec)
                .putInt(KEY_SIZE, size)
                .putFloat(KEY_FRAME_RATE, frameRate)
                .putInt(KEY_DISPLAY_SIZE, displaySize)
                .putLong(KEY_TIME, sClock.now())
                .apply();
    }

    /**
     * The one kept for the display, within KEEP_MS: null for none
     *
     * @param displaySize as #remember's
     */
    @Nullable
    public static synchronized Drop get(@Nullable Context context, int displaySize) {
        if (context == null || displaySize <= 0) {
            return null;
        }

        SharedPreferences prefs = getPrefs(context);
        String codec = prefs.getString(KEY_CODEC, null);
        int size = prefs.getInt(KEY_SIZE, -1);
        long time = prefs.getLong(KEY_TIME, 0);

        if (codec == null || size <= 0 || prefs.getInt(KEY_DISPLAY_SIZE, -1) != displaySize || sClock.now() - time > KEEP_MS) {
            return null;
        }

        return new Drop(codec, size, prefs.getFloat(KEY_FRAME_RATE, 0));
    }

    private static SharedPreferences getPrefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    @VisibleForTesting
    static synchronized void resetForTesting(Context context) {
        getPrefs(context).edit().clear().commit();
    }
}
