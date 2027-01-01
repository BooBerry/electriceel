package com.liskovsoft.smartyoutubetv2.common.exoplayer.selector;

import android.content.Context;

import androidx.annotation.Nullable;

import com.google.android.exoplayer2.Format;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.DeviceCapabilities;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.MediaTrack;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlaybackRules;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The Auto video preset: the best track the device plays, as YouTube's own Auto. By size, then frame rate, then HDR (on an HDR
 * display only), then the codec preferred, then the bitrate. No bigger than the display, or the size chosen.
 */
public final class AutoQuality {
    /**
     * The preset's codec field: the spec it's saved as (see FormatItem#VIDEO_AUTO_QUALITY)
     */
    public static final String CODEC = "auto";
    public static final int ORDER_AV1_VP9_AVC = 0;
    public static final int ORDER_VP9_AV1_AVC = 1;
    public static final int ORDER_AVC_FIRST = 2;
    /**
     * Of HDR formats (see PlayerData#getAutoHdrCodecOrder): as the codec order of the others
     */
    public static final int HDR_ORDER_SAME = -1;
    /**
     * The largest Auto plays, the longest side (see PlayerData#getAutoMaxSize): the display's, else 4K, 1440p or 1080p. Above the
     * display's for a box whose display modes stop below the TV's, the picture downscaled.
     */
    public static final int MAX_SIZE_DISPLAY = 0;
    public static final int[] MAX_SIZES = {MAX_SIZE_DISPLAY, 3840, 2560, 1920};

    private AutoQuality() {
    }

    public static boolean isAuto(@Nullable FormatItem format) {
        return format != null && isAuto(format.getTrack());
    }

    public static boolean isAuto(@Nullable MediaTrack track) {
        return track != null && track.format != null && CODEC.equals(track.format.codecs);
    }

    /**
     * The longest side Auto plays: the one chosen (see PlayerData#getAutoMaxSize), else the display's largest mode's (-1 for no limit)
     */
    public static int getMaxSize(Context context) {
        int chosen = PlayerData.instance(context).getAutoMaxSize();

        return chosen > 0 ? chosen : DeviceCapabilities.getLargestModeSize(context);
    }

    /**
     * FIX (fork): Night mode may prefer SDR (see PlaybackRules)
     */
    public static boolean isHdrPreferred(Context context) {
        return DeviceCapabilities.isHdrDisplay(context) && !PlaybackRules.instance(context).isSdrPlaying();
    }

    /**
     * FIX (fork): Night mode prefers SDR: a smaller or slower one too, all of them when none fits (see #pick)
     *
     * @param tracks the ones the device plays
     */
    public static List<MediaTrack> withoutNightHdr(Context context, List<MediaTrack> tracks) {
        if (!PlaybackRules.instance(context).isSdrPlaying()) {
            return tracks;
        }

        int maxSize = getMaxSize(context);
        List<MediaTrack> result = new ArrayList<>();
        boolean isFitting = false;

        for (MediaTrack track : tracks) {
            if (!TrackSelectorUtil.isHdrFormat(track.format)) {
                result.add(track);
                isFitting |= getSize(track.format) > 0 && (maxSize <= 0 || getSize(track.format) <= maxSize);
            }
        }

        return isFitting ? result : tracks;
    }

    /**
     * The box plays YouTube's HDR in both codecs, on an HDR display: only then has it an HDR codec to choose (not e.g. a Shield, which
     * plays neither)
     */
    public static boolean hasHdrCodecChoice(Context context) {
        return TrackSelectorUtil.isAV1HdrDecodable() && TrackSelectorUtil.isVP9HdrDecodable() && DeviceCapabilities.isHdrDisplay(context);
    }

    /**
     * @param maxSize the longest side the display shows, -1 for no limit
     * @param hdrCodecOrder the codec order of two HDR formats, HDR_ORDER_SAME for codecOrder
     * @return the best of the tracks, the smallest when none fits the display, one of unknown size when none has one (FIX: none left
     * the video renderer without a track: sound over a black screen), null for none
     */
    @Nullable
    public static MediaTrack pick(@Nullable Iterable<MediaTrack> tracks, int maxSize, boolean isHdrDisplay, int codecOrder,
            int hdrCodecOrder) {
        if (tracks == null) {
            return null;
        }

        MediaTrack best = null;
        MediaTrack smallest = null;
        MediaTrack unsized = null;

        for (MediaTrack track : tracks) {
            if (track == null || track.format == null) {
                continue;
            }

            if (getSize(track.format) <= 0) {
                if (unsized == null) {
                    unsized = track;
                }

                continue;
            }

            // FIX (fork): the best of that size, not the first
            if (smallest == null || getSize(track.format) < getSize(smallest.format) || getSize(track.format) == getSize(smallest.format)
                    && compare(track, smallest, isHdrDisplay, codecOrder, hdrCodecOrder) > 0) {
                smallest = track;
            }

            if (maxSize > 0 && getSize(track.format) > maxSize) {
                continue;
            }

            if (best == null || compare(track, best, isHdrDisplay, codecOrder, hdrCodecOrder) > 0) {
                best = track;
            }
        }

        return best != null ? best : smallest != null ? smallest : unsized;
    }

    /**
     * Auto picks AV1 of these, whatever VP9 or AVC formats of their sizes and frame rates are added to them (e.g. the high-bitrate HLS
     * ones, see VideoLoaderController#isHlsMergeWorthIt)
     *
     * @param tracks the ones the device plays
     * @param maxSize see #pick
     */
    public static boolean isAv1Certain(@Nullable Iterable<MediaTrack> tracks, int maxSize, boolean isHdrDisplay, int codecOrder,
            int hdrCodecOrder) {
        MediaTrack best = pick(tracks, maxSize, isHdrDisplay, codecOrder, hdrCodecOrder);

        if (best == null || !best.isAV1Codec() || maxSize > 0 && getSize(best.format) > maxSize) {
            return false;
        }

        // The best one that may be added: of the biggest size and the highest frame rate there are, in HDR if there's any for the display
        int width = 0;
        int height = 0;
        float frameRate = 0;
        boolean isHdr = false;

        for (MediaTrack track : tracks) {
            if (track == null || track.format == null || maxSize > 0 && getSize(track.format) > maxSize) {
                continue;
            }

            if (getSize(track.format) > Math.max(width, height)) {
                width = track.format.width;
                height = track.format.height;
            }

            frameRate = Math.max(frameRate, track.format.frameRate);
            isHdr |= isHdrDisplay && TrackSelectorUtil.isHdrFormat(track.format);
        }

        MediaTrack rival = MediaTrack.forRendererIndex(TrackSelectorManager.RENDERER_INDEX_VIDEO);

        for (String codecs : new String[] {isHdr ? "vp9.2" : "vp9", "avc1"}) {
            rival.format = Format.createVideoSampleFormat(null, null, codecs, Integer.MAX_VALUE, Format.NO_VALUE, width, height, frameRate,
                    null, null);

            if (compare(best, rival, isHdrDisplay, codecOrder, hdrCodecOrder) <= 0) {
                return false;
            }
        }

        return true;
    }

    /**
     * Above 0 when the first is the better
     */
    static int compare(MediaTrack a, MediaTrack b, boolean isHdrDisplay, int codecOrder, int hdrCodecOrder) {
        int result = Integer.compare(getSize(a.format), getSize(b.format));

        if (result != 0) {
            return result;
        }

        // FIX (fork): of the same size, the real one over YouTube's AI upscale (see TrackSelectorUtil#isSr)
        result = Boolean.compare(TrackSelectorUtil.isSr(b.format), TrackSelectorUtil.isSr(a.format));

        if (result != 0) {
            return result;
        }

        result = Integer.compare(getFps(a.format), getFps(b.format));

        if (result != 0) {
            return result;
        }

        // An SDR display shows HDR washed out: the SDR one there
        boolean isHdrA = TrackSelectorUtil.isHdrFormat(a.format);
        boolean isHdrB = TrackSelectorUtil.isHdrFormat(b.format);

        if (isHdrA != isHdrB) {
            return isHdrA == isHdrDisplay ? 1 : -1;
        }

        // Both HDR or neither here
        int order = isHdrA && hdrCodecOrder != HDR_ORDER_SAME ? hdrCodecOrder : codecOrder;
        result = Integer.compare(getCodecRank(a.format.codecs, order), getCodecRank(b.format.codecs, order));

        if (result != 0) {
            return result;
        }

        return Integer.compare(a.format.bitrate, b.format.bitrate);
    }

    /**
     * Higher is preferred
     */
    static int getCodecRank(@Nullable String codecs, int codecOrder) {
        String codec = codecs != null ? codecs.toLowerCase(Locale.US) : "";
        boolean isAv1 = codec.contains("av01");
        boolean isVp9 = codec.contains("vp9") || codec.contains("vp09");
        boolean isAvc = codec.contains("avc");

        switch (codecOrder) {
            case ORDER_VP9_AV1_AVC:
                return isVp9 ? 3 : isAv1 ? 2 : isAvc ? 1 : 0;
            case ORDER_AVC_FIRST:
                return isAvc ? 3 : isVp9 ? 2 : isAv1 ? 1 : 0;
            default:
                return isAv1 ? 3 : isVp9 ? 2 : isAvc ? 1 : 0;
        }
    }

    /**
     * The longest side, as the display's (see DeviceCapabilities#getLargestModeSize)
     */
    private static int getSize(Format format) {
        return Math.max(format.width, format.height);
    }

    /**
     * 59.94 is 60
     */
    private static int getFps(Format format) {
        return format.frameRate > 0 ? Math.round(format.frameRate) : 0;
    }
}
