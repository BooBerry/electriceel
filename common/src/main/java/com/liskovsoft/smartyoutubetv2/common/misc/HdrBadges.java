package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.mediaserviceinterfaces.data.MediaFormat;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.sharedutils.helpers.FileHelpers;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.DeviceCapabilities;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TrackSelectorUtil;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * The "HDR" chip of the cards (see MainUIData#isCardHdrBadgeEnabled): YouTube's cards don't say it, the video's formats do. Told from
 * the formats the app fetches anyway, a focused card's fetched ahead (see VideoLoaderController#prefetchFocused) and a played video's:
 * no request of its own. Only an HDR the device decodes as HDR (none on a Shield, see TrackSelectorUtil#isVP9HdrDecodable). Kept for
 * the videos told, so their cards show it again at once, and the last HDR ones on the disk, so they do after a restart too (see
 * load). Shown only while the display shows HDR (see isHdrShown). On the main thread.
 */
public final class HdrBadges {
    public static final String LABEL = "HDR";
    private static final int MAX_VIDEOS = 1_000;
    private static final Map<String, Boolean> sHdr = new LinkedHashMap<String, Boolean>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > MAX_VIDEOS;
        }
    };
    private static final List<Listener> sListeners = new ArrayList<>();
    /**
     * The HDR videos kept on the disk, the last told: a video id a line, the oldest first
     */
    @VisibleForTesting
    static final int MAX_SAVED = 500;
    /**
     * The last HDR videos told, the ones saved (see save). FIX: their own, not taken from sHdr: a run of SDR videos pushed them out of
     * it before they were saved, and their chips were gone after a restart.
     */
    private static final Map<String, Boolean> sSaved = new LinkedHashMap<String, Boolean>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > MAX_SAVED;
        }
    };
    private static final String FILE_NAME = "hdr_badges";
    // Off the main thread: a slow disk held it till the app was called not responding (see SharedPreferencesBase#writeInBackground)
    private static final ExecutorService sDisk = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "hdr-badges");
        thread.setDaemon(true);
        return thread;
    });
    // Made as the file's read, not as the class loads
    @Nullable
    private static Handler sMain;
    // Of the first card asked (see load): saved to when the formats come without a context (a focused card's prefetch)
    @Nullable
    private static File sFile;
    private static boolean sIsLoadStarted;
    private static boolean sIsLoaded;
    // Told before the file was read: saved once it is, with what it holds (a save before would drop it)
    private static boolean sIsSavePending;
    // A test's device: no decoders in it
    @VisibleForTesting
    static Boolean sIsHdrDecodable;

    public interface Listener {
        void onHdrTold(String videoId);

        /**
         * The ones a run before told, up to MAX_SAVED at once: a listener with one video asks for its own
         */
        default void onHdrLoaded(Set<String> videoIds) {
            for (String videoId : videoIds) {
                onHdrTold(videoId);
            }
        }
    }

    private HdrBadges() {
    }

    /**
     * Its formats are known: whether it's HDR is told to the cards. FIX: none listed (a prefetch's that came back short) is not known,
     * not "not HDR", and a video told not HDR is told again: one told HDR since, by the formats of its playback, shows the chip.
     */
    public static void onFormats(@Nullable Context context, @Nullable String videoId, @Nullable MediaItemFormatInfo formatInfo) {
        load(context);

        if (videoId == null || formatInfo == null || formatInfo.isUnplayable() || isHdr(videoId)) {
            return;
        }

        List<MediaFormat> formats = formatInfo.getAdaptiveFormats();

        if (formats == null || formats.isEmpty()) {
            return;
        }

        boolean isVP9 = sIsHdrDecodable != null ? sIsHdrDecodable : TrackSelectorUtil.isVP9HdrDecodable();
        boolean isAV1 = sIsHdrDecodable != null ? sIsHdrDecodable : TrackSelectorUtil.isAV1HdrDecodable();
        onTold(context, videoId, isHdrPlayable(formats, isVP9, isAV1));
    }

    @VisibleForTesting
    static void onTold(@Nullable Context context, String videoId, boolean isHdr) {
        load(context);

        // Told HDR, it stays: formats that say less (a short prefetch's) don't take the chip away
        if (!isHdr && isHdr(videoId)) {
            return;
        }

        sHdr.put(videoId, isHdr);

        if (isHdr) {
            sSaved.put(videoId, true);
            save(context);

            for (Listener listener : new ArrayList<>(sListeners)) {
                listener.onHdrTold(videoId);
            }
        }
    }

    public static boolean isHdr(@Nullable String videoId) {
        return videoId != null && (Boolean.TRUE.equals(sHdr.get(videoId)) || sSaved.containsKey(videoId));
    }

    /**
     * Its chip: an HDR video, on a display that shows HDR (an SDR TV gets it tone mapped to SDR). The display is asked each time, as
     * the box can be moved to another TV, and only for an HDR video.
     */
    public static boolean isHdrShown(Context context, @Nullable String videoId) {
        load(context);
        return isHdr(videoId) && DeviceCapabilities.isHdrDisplay(context);
    }

    /**
     * A decoder plays YouTube's HDR as HDR, of either codec: without one, no card ever shows the chip (e.g. a Shield)
     */
    public static boolean isHdrDecodable() {
        return TrackSelectorUtil.isVP9HdrDecodable() || TrackSelectorUtil.isAV1HdrDecodable();
    }

    public static void addListener(Listener listener) {
        if (!sListeners.contains(listener)) {
            sListeners.add(listener);
        }
    }

    public static void removeListener(Listener listener) {
        sListeners.remove(listener);
    }

    /**
     * Once a run, as the first card asks: the HDR videos a run before told, read off the main thread. Those told since are kept, as
     * the newer; the cards of the ones read are told (see Listener). None where no decoder plays HDR (e.g. a Shield).
     */
    private static void load(@Nullable Context context) {
        if (sIsLoadStarted || context == null) {
            return;
        }

        sIsLoadStarted = true;
        // Kept till it's read: the app's, not an activity's
        Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        File file = getFile(app);
        sFile = file;

        if (sMain == null) {
            sMain = new Handler(Looper.getMainLooper());
        }

        Handler main = sMain;

        sDisk.execute(() -> {
            try {
                String data = file != null ? FileHelpers.readFileContents(file) : null;
                main.post(() -> onLoaded(app, data));
            } catch (IOException e) {
                // FIX: there and can't be read: not none, a save would drop them. Read again at the next card, saved after it.
                main.post(() -> sIsLoadStarted = false);
            }
        });
    }

    private static void onLoaded(Context context, @Nullable String data) {
        if (!sIsLoadStarted) {
            // Reset since (a test's)
            return;
        }

        sIsLoaded = true;
        List<String> loaded = new ArrayList<>();

        if (data != null && (sIsHdrDecodable != null ? sIsHdrDecodable : isHdrDecodable())) {
            for (String videoId : data.split("\n")) {
                videoId = videoId.trim();

                if (!videoId.isEmpty() && !sSaved.containsKey(videoId)) {
                    loaded.add(videoId);
                }
            }
        }

        if (!loaded.isEmpty()) {
            // The ones read are the older: before those told this run
            Map<String, Boolean> told = new LinkedHashMap<>(sSaved);
            sSaved.clear();

            for (String videoId : loaded) {
                sSaved.put(videoId, true);
            }

            sSaved.putAll(told);

            Set<String> videoIds = new LinkedHashSet<>(loaded);

            for (Listener listener : new ArrayList<>(sListeners)) {
                listener.onHdrLoaded(videoIds);
            }
        }

        if (sIsSavePending) {
            sIsSavePending = false;
            save(context);
        }
    }

    /**
     * The last HDR videos told, written off the main thread
     */
    private static void save(@Nullable Context context) {
        if (!sIsLoaded) {
            sIsSavePending = true;
            return;
        }

        File file = context != null ? getFile(context) : sFile;

        if (file == null) {
            return;
        }

        String data = TextUtils.join("\n", new ArrayList<>(sSaved.keySet()));
        sDisk.execute(() -> FileHelpers.stringToFileAtomic(data, file));
    }

    @Nullable
    private static File getFile(@Nullable Context context) {
        File dir = context != null ? FileHelpers.getFilesDir(context) : null;
        return dir != null ? new File(dir, FILE_NAME) : null;
    }

    /**
     * The disk's reads and writes asked for so far are done
     */
    @VisibleForTesting
    static void awaitDisk() throws Exception {
        sDisk.submit(() -> { }).get(10, TimeUnit.SECONDS);
    }

    /**
     * An HDR format of a codec the device decodes as HDR
     */
    @VisibleForTesting
    static boolean isHdrPlayable(@Nullable List<MediaFormat> formats, boolean isVP9HdrDecodable, boolean isAV1HdrDecodable) {
        if (formats == null) {
            return false;
        }

        for (MediaFormat format : formats) {
            if (format == null || !isHdr(format)) {
                continue;
            }

            String mimeType = format.getMimeType() != null ? format.getMimeType().toLowerCase(Locale.US) : "";

            if (mimeType.contains("av01") ? isAV1HdrDecodable : Helpers.containsAny(mimeType, "vp9", "vp09") && isVP9HdrDecodable) {
                return true;
            }
        }

        return false;
    }

    private static boolean isHdr(MediaFormat format) {
        String label = format.getQualityLabel();

        // FIX (fork): by the codecs too, as the player's selection
        return TrackSelectorUtil.isHdrFormat(format.getITag(), TrackSelectorUtil.getCodecs(format.getMimeType()))
                || (label != null && label.toUpperCase(Locale.US).contains(LABEL));
    }

    @VisibleForTesting
    static void setHdr(String videoId, boolean isHdr) {
        sHdr.put(videoId, isHdr);
    }

    @VisibleForTesting
    static void reset() {
        sHdr.clear();
        sSaved.clear();
        sListeners.clear();
        sFile = null;
        sIsLoadStarted = false;
        sIsLoaded = false;
        sIsSavePending = false;
        sIsHdrDecodable = null;
    }
}
