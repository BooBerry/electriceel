package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.mediaserviceinterfaces.data.MediaFormat;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.DeviceCapabilities;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TrackSelectorUtil;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The "HDR" chip of the cards (see MainUIData#isCardHdrBadgeEnabled): YouTube's cards don't say it, the video's formats do. Told from
 * the formats the app fetches anyway, a focused card's fetched ahead (see VideoLoaderController#prefetchFocused) and a played video's:
 * no request of its own. Only an HDR the device decodes as HDR (none on a Shield, see TrackSelectorUtil#isVP9HdrDecodable). Kept for
 * the videos told, so their cards show it again at once. Shown only while the display shows HDR (see isHdrShown). On the main thread.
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

    public interface Listener {
        void onHdrTold(String videoId);
    }

    private HdrBadges() {
    }

    /**
     * Its formats are known: whether it's HDR is told to the cards
     */
    public static void onFormats(@Nullable String videoId, @Nullable MediaItemFormatInfo formatInfo) {
        if (videoId == null || formatInfo == null || formatInfo.isUnplayable() || sHdr.containsKey(videoId)) {
            return;
        }

        boolean isHdr = isHdrPlayable(formatInfo.getAdaptiveFormats(), TrackSelectorUtil.isVP9HdrDecodable(),
                TrackSelectorUtil.isAV1HdrDecodable());
        sHdr.put(videoId, isHdr);

        if (isHdr) {
            for (Listener listener : new ArrayList<>(sListeners)) {
                listener.onHdrTold(videoId);
            }
        }
    }

    public static boolean isHdr(@Nullable String videoId) {
        return videoId != null && Boolean.TRUE.equals(sHdr.get(videoId));
    }

    /**
     * Its chip: an HDR video, on a display that shows HDR (an SDR TV gets it tone mapped to SDR). The display is asked each time, as
     * the box can be moved to another TV, and only for an HDR video.
     */
    public static boolean isHdrShown(Context context, @Nullable String videoId) {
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

        return TrackSelectorUtil.isHdrFormat(format.getITag(), null) || (label != null && label.toUpperCase(Locale.US).contains(LABEL));
    }

    @VisibleForTesting
    static void setHdr(String videoId, boolean isHdr) {
        sHdr.put(videoId, isHdr);
    }

    @VisibleForTesting
    static void reset() {
        sHdr.clear();
        sListeners.clear();
    }
}
