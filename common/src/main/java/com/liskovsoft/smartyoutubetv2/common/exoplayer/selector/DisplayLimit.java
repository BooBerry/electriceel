package com.liskovsoft.smartyoutubetv2.common.exoplayer.selector;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.exoplayer2.Format;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.MediaTrack;

/**
 * The kind of video format, bigger than the display, that dropped frames on it (see ErrorFixerController#limitToDisplayAtStart): a video
 * whose format would be of it starts at the display's size instead. Applied as the player selects the video's tracks, the first moment
 * the video's own formats are known. Lowered after, the init of the bigger one was asked for, dropped, and the lower one's asked for
 * again, 0.13 s of each start (BH03C940: 21 starts of a 720p TV).
 */
public final class DisplayLimit {
    /**
     * The frame rates of a kind are told apart by at least this (e.g. 59.94 and 60 are one)
     */
    private static final float FRAME_RATE_MARGIN = 1;
    /**
     * What a stream that doesn't say its frame rate is taken for (see ExoFormatItem#from)
     */
    private static final float DEFAULT_FRAME_RATE = 30;
    private final String mCodec;
    private final int mSize;
    private final float mFrameRate;
    private final int mDisplaySize;
    private final int mMinHeight;
    // Set by the playback thread, read by the main one
    private volatile boolean mIsApplied;

    /**
     * @param codec the short name (see TrackSelectorUtil#codecNameShort)
     * @param size the shorter side of the format that dropped frames
     * @param frameRate its: a lower one didn't drop
     * @param displaySize the longest side of the display's biggest mode
     * @param minHeight the least quality it's lowered to
     */
    public DisplayLimit(@NonNull String codec, int size, float frameRate, int displaySize, int minHeight) {
        mCodec = codec;
        mSize = size;
        mFrameRate = frameRate;
        mDisplaySize = displaySize;
        mMinHeight = minHeight;
    }

    /**
     * A track was selected instead of a bigger one
     */
    public boolean isApplied() {
        return mIsApplied;
    }

    void onApplied() {
        mIsApplied = true;
    }

    /**
     * Of the video's tracks, the one to start at instead: the biggest the display shows, of the same codec, HDR as it is, not faster nor
     * upscaled by YouTube's servers. Null when the track isn't of the kind that dropped, or none is offered.
     */
    @Nullable
    MediaTrack findLower(@NonNull MediaTrack[][] mediaTracks, @NonNull MediaTrack track) {
        Format format = track.format;

        if (format == null || !isOfKind(format)) {
            return null;
        }

        MediaTrack result = null;

        for (MediaTrack[] trackGroup : mediaTracks) {
            if (trackGroup == null) {
                continue;
            }

            for (MediaTrack other : trackGroup) {
                if (other == null || other.format == null || !isLowerOf(other.format, format)) {
                    continue;
                }

                if (result == null || isBetter(other.format, result.format)) {
                    result = other;
                }
            }
        }

        return result;
    }

    private boolean isOfKind(Format format) {
        return getLongestSide(format) > mDisplaySize && Math.min(format.width, format.height) == mSize
                && mCodec.equals(TrackSelectorUtil.codecNameShort(format.codecs))
                && getFrameRate(format) >= mFrameRate - FRAME_RATE_MARGIN;
    }

    private boolean isLowerOf(Format format, Format from) {
        int size = getLongestSide(format);

        return size > 0 && size <= mDisplaySize
                && TrackSelectorUtil.getQualityHeight(format.width, format.height) >= mMinHeight
                && mCodec.equals(TrackSelectorUtil.codecNameShort(format.codecs))
                && TrackSelectorUtil.isHdrFormat(format) == TrackSelectorUtil.isHdrFormat(from)
                && !TrackSelectorUtil.isUnwantedSr(from, format)
                && getFrameRate(format) <= getFrameRate(from) + FRAME_RATE_MARGIN;
    }

    private static boolean isBetter(Format format, Format than) {
        int sizeDiff = getLongestSide(format) - getLongestSide(than);

        if (sizeDiff != 0) {
            return sizeDiff > 0;
        }

        float rateDiff = getFrameRate(format) - getFrameRate(than);

        return rateDiff != 0 ? rateDiff > 0 : format.bitrate > than.bitrate;
    }

    private static int getLongestSide(Format format) {
        return Math.max(format.width, format.height);
    }

    private static float getFrameRate(Format format) {
        return format.frameRate > 0 ? format.frameRate : DEFAULT_FRAME_RATE;
    }
}
