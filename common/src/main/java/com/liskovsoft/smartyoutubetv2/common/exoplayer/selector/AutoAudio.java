package com.liskovsoft.smartyoutubetv2.common.exoplayer.selector;

import android.content.Context;

import androidx.annotation.Nullable;

import com.google.android.exoplayer2.Format;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.MediaTrack;

/**
 * The Automatic audio format: the best track the device plays. By the variant chosen (voice boost or stable volume), then surround or
 * not, then the codec preferred, then the bitrate. The language is chosen before (see TrackSelectorManager#filterByLanguage).
 */
public final class AutoAudio {
    /**
     * See PlayerData#getAudioCodecOrder
     */
    public static final int ORDER_OPUS_AAC = 0;
    public static final int ORDER_AAC_OPUS = 1;
    /**
     * See PlayerData#getAudioVariant: one plays at a time, YouTube has no track with both
     */
    public static final int VARIANT_NONE = 0;
    public static final int VARIANT_VOICE_BOOST = 1;
    public static final int VARIANT_STABLE_VOLUME = 2;

    private AutoAudio() {
    }

    public static boolean isAuto(@Nullable FormatItem format) {
        return format != null && format.getType() == FormatItem.TYPE_AUDIO && AutoQuality.isAuto(format);
    }

    /**
     * @return null for no tracks
     */
    @Nullable
    public static MediaTrack pick(@Nullable Iterable<MediaTrack> tracks, int variant, boolean isSurround, int codecOrder) {
        if (tracks == null) {
            return null;
        }

        MediaTrack best = null;

        for (MediaTrack track : tracks) {
            if (track != null && track.format != null
                    && (best == null || compare(track.format, best.format, variant, isSurround, codecOrder) > 0)) {
                best = track;
            }
        }

        return best;
    }

    private static int compare(Format format1, Format format2, int variant, boolean isSurround, int codecOrder) {
        int result = getVariantRank(format1, variant) - getVariantRank(format2, variant);

        // Without the option: only when there's nothing else
        if (result == 0 && isSurround(format1) != isSurround(format2)) {
            result = isSurround(format1) == isSurround ? 1 : -1;
        }

        if (result == 0) {
            result = getCodecRank(format1, codecOrder) - getCodecRank(format2, codecOrder);
        }

        return result != 0 ? result : Integer.compare(format1.bitrate, format2.bitrate);
    }

    /**
     * The one chosen, then the normal track, then a copy that wasn't asked for
     */
    private static int getVariantRank(Format format, int variant) {
        int own = getVariant(format);

        return own == variant ? 2 : own == VARIANT_NONE ? 1 : 0;
    }

    public static boolean hasVoiceBoost(Iterable<MediaTrack> tracks) {
        for (MediaTrack track : tracks) {
            if (getVariant(track.format) == VARIANT_VOICE_BOOST) {
                return true;
            }
        }

        return false;
    }

    public static int getVariant(@Nullable Format format) {
        return TrackSelectorUtil.isVb(format) ? VARIANT_VOICE_BOOST : TrackSelectorUtil.isDrc(format) ? VARIANT_STABLE_VOLUME : VARIANT_NONE;
    }

    private static int getCodecRank(Format format, int codecOrder) {
        if (Helpers.contains(format.codecs, "opus")) {
            return codecOrder == ORDER_AAC_OPUS ? 1 : 2;
        }

        if (Helpers.contains(format.codecs, "mp4a")) {
            return codecOrder == ORDER_AAC_OPUS ? 2 : 1;
        }

        return 0;
    }

    /**
     * More than two channels. Not told: Dolby's, or the AAC and Opus ones by their bitrate.
     */
    public static boolean isSurround(@Nullable Format format) {
        return TrackSelectorUtil.is51Audio(format) || format != null && format.channelCount <= 0
                && (Helpers.startsWith(format.codecs, "ac-3") || Helpers.startsWith(format.codecs, "ec-3"));
    }

    /**
     * The video playing has such a track, in the language playing
     *
     * @param formats the player's (see PlayerManager#getAudioFormats)
     * @param playing null for any language
     */
    public static boolean hasVariant(@Nullable Iterable<FormatItem> formats, @Nullable FormatItem playing, int variant) {
        return hasFormat(formats, playing, format -> getVariant(format) == variant);
    }

    public static boolean hasSurround(Context context, @Nullable Iterable<FormatItem> formats, @Nullable FormatItem playing) {
        return hasFormat(formats, playing, format -> isSurround(format) && !TrackSelectorUtil.isAudioUnplayable(context, format));
    }

    @Nullable
    public static Format getFormat(@Nullable FormatItem item) {
        return item != null && item.getTrack() != null ? item.getTrack().format : null;
    }

    private interface Filter {
        boolean matches(Format format);
    }

    private static boolean hasFormat(@Nullable Iterable<FormatItem> formats, @Nullable FormatItem playing, Filter filter) {
        if (formats == null) {
            return false;
        }

        Format current = getFormat(playing);

        for (FormatItem item : formats) {
            Format format = getFormat(item);

            if (format != null && (current == null || Helpers.equals(format.language, current.language)) && filter.matches(format)) {
                return true;
            }
        }

        return false;
    }
}
