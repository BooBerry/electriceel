package com.liskovsoft.smartyoutubetv2.common.exoplayer.selector;

import androidx.annotation.Nullable;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.util.MimeTypes;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The badges of the tracks played, in the Modern skin's player under the title and info: resolution, HDR, frame rate, video codec,
 * audio codec. Each left out when its track doesn't tell it (e.g. no video track: audio only).
 */
public final class QualityBadges {
    private QualityBadges() {
    }

    public static List<String> of(@Nullable Format video, @Nullable Format audio) {
        List<String> badges = new ArrayList<>();

        if (video != null) {
            add(badges, resolution(video));
            add(badges, isHdr(video) ? "HDR" : null);
            add(badges, fps(video));
            add(badges, videoCodec(video));
        }

        if (audio != null) {
            add(badges, audioCodec(audio));
        }

        return Collections.unmodifiableList(badges);
    }

    /**
     * As the quality list names it (see TrackSelectorUtil#getRealHeight): a wide video by its width
     */
    static String resolution(Format video) {
        int height = TrackSelectorUtil.getRealHeight(video);

        if (height <= 0) {
            return null;
        }

        if (height == 4320) {
            return "8K";
        }

        if (height == 2160) {
            return "4K";
        }

        return height + "p";
    }

    /**
     * YouTube's HDR formats (see TrackSelectorUtil#isHdrFormat), or a stream that says it's PQ or HLG
     */
    static boolean isHdr(Format video) {
        if (TrackSelectorUtil.isHdrFormat(video)) {
            return true;
        }

        return video.colorInfo != null
                && (video.colorInfo.colorTransfer == C.COLOR_TRANSFER_ST2084 || video.colorInfo.colorTransfer == C.COLOR_TRANSFER_HLG);
    }

    /**
     * Grouped: 23.976 (or 23) as 24, 29.97 (29) as 30, 47.952 (47) as 48, 59.94 (59) as 60. Another rate as it rounds.
     */
    static String fps(Format video) {
        // None told (NO_VALUE)
        if (video.frameRate <= 0) {
            return null;
        }

        int fps = Math.round(video.frameRate);

        switch (fps) {
            case 23:
            case 29:
            case 47:
            case 59:
                fps++;
                break;
        }

        return fps + " FPS";
    }

    static String videoCodec(Format video) {
        String codec = videoCodec(video.sampleMimeType);
        return codec != null ? codec : videoCodec(MimeTypes.getMediaMimeType(video.codecs));
    }

    static String audioCodec(Format audio) {
        String codec = audioCodec(audio.sampleMimeType);
        return codec != null ? codec : audioCodec(MimeTypes.getMediaMimeType(audio.codecs));
    }

    /**
     * Of what the decoder is given, else of what the codecs string says (e.g. "vp9.2", "mp4a.40.2"): a container's type tells none
     */
    private static String videoCodec(@Nullable String mimeType) {
        if (MimeTypes.VIDEO_VP9.equals(mimeType)) {
            return "VP9";
        }

        if (MimeTypes.VIDEO_AV1.equals(mimeType)) {
            return "AV1";
        }

        if (MimeTypes.VIDEO_H264.equals(mimeType)) {
            return "AVC";
        }

        return null;
    }

    private static String audioCodec(@Nullable String mimeType) {
        if (MimeTypes.AUDIO_OPUS.equals(mimeType)) {
            return "OPUS";
        }

        if (MimeTypes.AUDIO_AAC.equals(mimeType)) {
            return "MP4A";
        }

        if (MimeTypes.AUDIO_E_AC3.equals(mimeType) || MimeTypes.AUDIO_E_AC3_JOC.equals(mimeType)) {
            return "EC-3";
        }

        if (MimeTypes.AUDIO_AC3.equals(mimeType)) {
            return "AC-3";
        }

        return null;
    }

    private static void add(List<String> badges, @Nullable String badge) {
        if (badge != null) {
            badges.add(badge);
        }
    }
}
