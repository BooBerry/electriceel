package com.liskovsoft.smartyoutubetv2.common.exoplayer.selector;

import androidx.annotation.Nullable;

import com.google.android.exoplayer2.Format;

/**
 * FIX (fork): the kinds of videos Tunneled video playback is for (see PlayerTweaksData#isTunneled): a box may need it for one only, and
 * has its downsides (e.g. freezes) in the others too. The ones that are much work, and the rest. Each video is of one kind.
 */
public final class TunneledKinds {
    public static final int UHD_60_HDR = 1;
    public static final int UHD_HDR = 1 << 1;
    public static final int UHD_60 = 1 << 2;
    public static final int OTHER = 1 << 3;
    /**
     * In the order they're listed
     */
    public static final int[] KINDS = {UHD_60_HDR, UHD_HDR, UHD_60, OTHER};
    /**
     * The longest side above 1440p's: a 4K one may be a few pixels short of 3840
     */
    private static final int MAX_QHD_SIZE = 2560;
    /**
     * 48, 50 and 59.94 fps are as much work, about
     */
    private static final int MIN_HIGH_FPS = 40;

    private TunneledKinds() {
    }

    /**
     * @param format the video's playing, OTHER when it isn't known
     */
    public static int getKind(@Nullable Format format) {
        if (format == null || Math.max(format.width, format.height) <= MAX_QHD_SIZE) {
            return OTHER;
        }

        boolean isHdr = TrackSelectorUtil.isHdrFormat(format);
        boolean isHighFps = format.frameRate > MIN_HIGH_FPS;

        return isHdr ? isHighFps ? UHD_60_HDR : UHD_HDR : isHighFps ? UHD_60 : OTHER;
    }
}
