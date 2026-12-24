package com.liskovsoft.smartyoutubetv2.common.exoplayer.selector;

import androidx.annotation.Nullable;

import com.google.android.exoplayer2.Format;

import java.util.List;

/**
 * The video's format a step up or down by a key (see HQDialogController#stepVideoFormat, #161): the next higher or lower resolution
 * in the codec that plays. Of the formats at that resolution, the one most like the format playing: HDR or not as it is, then a real
 * one before an upscaled one (see TrackSelectorUtil#isSr), then the nearest frame rate, then the formats dialog's order (the higher
 * bitrate first, see TrackSelectorManager). The resolution is the quality as YouTube names it (see
 * TrackSelectorUtil#getQualityHeight), so a Short's 1080x1920 is 1080p.
 */
public final class VideoFormatStep {
    private VideoFormatStep() {
    }

    /**
     * @param formats the video's formats, as the formats dialog lists them (see PlayerEngine#getVideoFormats)
     * @param current the format playing (see PlayerEngine#getVideoFormat)
     * @return null when there's none higher (or lower) in its codec, or no video plays (e.g. audio only)
     */
    @Nullable
    public static FormatItem pick(@Nullable List<FormatItem> formats, @Nullable FormatItem current, boolean up) {
        Format playing = getFormat(current);
        String codec = getCodec(current);
        int height = getHeight(playing);

        if (formats == null || codec == null || height <= 0) {
            return null;
        }

        FormatItem best = null;
        int bestHeight = -1;

        for (FormatItem item : formats) {
            Format format = getFormat(item);

            if (format == null || !codec.equals(TrackSelectorUtil.codecNameShort(format.codecs))) {
                continue;
            }

            int itemHeight = getHeight(format);

            if (itemHeight <= 0 || (up ? itemHeight <= height : itemHeight >= height)) {
                continue;
            }

            boolean isNearer = best == null || (up ? itemHeight < bestHeight : itemHeight > bestHeight);

            if (isNearer || (itemHeight == bestHeight && isMoreAlike(playing, format, getFormat(best)))) {
                best = item;
                bestHeight = itemHeight;
            }
        }

        return best;
    }

    /**
     * The codec of the format playing as the formats dialog names it, e.g. "vp9", "avc"
     *
     * @return null when no video plays, or its codec isn't known
     */
    @Nullable
    public static String getCodec(@Nullable FormatItem current) {
        Format format = getFormat(current);

        return format != null ? TrackSelectorUtil.codecNameShort(format.codecs) : null;
    }

    /**
     * Of two formats at the same resolution, the first is more like the one playing: HDR or not as it is, then real, not upscaled,
     * then the nearer frame rate. Neither: the list's order, the one before stays.
     */
    private static boolean isMoreAlike(Format playing, Format format, @Nullable Format best) {
        if (best == null) {
            return true;
        }

        boolean isHdr = TrackSelectorUtil.isHdrFormat(playing);
        boolean isFormatHdrAlike = TrackSelectorUtil.isHdrFormat(format) == isHdr;
        boolean isBestHdrAlike = TrackSelectorUtil.isHdrFormat(best) == isHdr;

        if (isFormatHdrAlike != isBestHdrAlike) {
            return isFormatHdrAlike;
        }

        boolean isUpscaled = TrackSelectorUtil.isSr(format);

        if (isUpscaled != TrackSelectorUtil.isSr(best)) {
            return !isUpscaled;
        }

        return Math.abs(format.frameRate - playing.frameRate) < Math.abs(best.frameRate - playing.frameRate);
    }

    @Nullable
    private static Format getFormat(@Nullable FormatItem item) {
        return item != null && item.getTrack() != null ? item.getTrack().format : null;
    }

    private static int getHeight(@Nullable Format format) {
        return format != null ? TrackSelectorUtil.getQualityHeight(format.width, format.height) : -1;
    }
}
