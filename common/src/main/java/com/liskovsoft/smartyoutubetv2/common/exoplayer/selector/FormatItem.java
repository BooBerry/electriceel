package com.liskovsoft.smartyoutubetv2.common.exoplayer.selector;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.MediaTrack;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.SubtitleTrack;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.VideoTrack;

import java.util.List;

public interface FormatItem {
    FormatItem NO_VIDEO = ExoFormatItem.from(MediaTrack.forRendererIndex(TrackSelectorManager.RENDERER_INDEX_VIDEO));
    FormatItem NO_AUDIO = ExoFormatItem.from(MediaTrack.forRendererIndex(TrackSelectorManager.RENDERER_INDEX_AUDIO));
    FormatItem VIDEO_AUTO = ExoFormatItem.fromVideoParams(-1, -1, -1);
    /**
     * The Auto preset: the best track the device plays (see AutoQuality)
     */
    FormatItem VIDEO_AUTO_QUALITY = ExoFormatItem.fromVideoSpec("7680,4320,60," + AutoQuality.CODEC, true);
    FormatItem VIDEO_SUB_SD_AVC_30 = ExoFormatItem.fromVideoSpec("426,240,30,avc", false);
    FormatItem VIDEO_SD_AVC_30 = ExoFormatItem.fromVideoSpec("640,360,30,avc", false);
    FormatItem VIDEO_HD_AVC_30 = ExoFormatItem.fromVideoSpec("1280,720,30,avc", false);
    FormatItem VIDEO_FHD_AVC_30 = ExoFormatItem.fromVideoSpec("1920,1080,30,avc", false);
    FormatItem VIDEO_FHD_AVC_60 = ExoFormatItem.fromVideoSpec("1920,1080,60,avc", false);
    FormatItem VIDEO_FHD_VP9_60 = ExoFormatItem.fromVideoSpec("1920,1080,60,vp9", false);
    FormatItem VIDEO_4K_VP9_60 = ExoFormatItem.fromVideoSpec("3840,2160,60,vp9", false);
    FormatItem SUBTITLE_NONE = ExoFormatItem.fromSubtitleParams(null);
    /**
     * "Original language" of the uploaded subtitles: of every video, its subtitles in the language it was made in (see
     * SubtitleTrack#ORIGINAL)
     */
    FormatItem SUBTITLE_ORIGINAL = ExoFormatItem.originalSubtitles(SubtitleTrack.ORIGINAL);
    /**
     * "Original language" of the auto-generated subtitles: of every video, its auto-generated subtitles in the language it was made in
     * (see SubtitleTrack#ORIGINAL_AUTO)
     */
    FormatItem SUBTITLE_ORIGINAL_AUTO = ExoFormatItem.originalSubtitles(SubtitleTrack.ORIGINAL_AUTO);
    /**
     * The best audio track, by the user's preferences (see AutoAudio)
     */
    FormatItem AUDIO_AUTO_QUALITY = ExoFormatItem.fromAudioSpecs(AutoQuality.CODEC + ",null");
    FormatItem AUDIO_HQ_MP4A = ExoFormatItem.fromAudioSpecs(String.format("%s,null", "mp4a")); // Note, 5.1 mp4a doesn't work in 5.1 mode
    FormatItem AUDIO_51_EC3 = ExoFormatItem.fromAudioSpecs(String.format("%s,null", "ec-3")); // Note, 5.1 mp4a doesn't work in 5.1 mode
    FormatItem AUDIO_51_AC3 = ExoFormatItem.fromAudioSpecs(String.format("%s,null", "ac-3")); // Note, 5.1 mp4a doesn't work in 5.1 mode
    int TYPE_VIDEO = 0;
    int TYPE_AUDIO = 1;
    int TYPE_SUBTITLE = 2;
    int getId();
    String getFormatId();
    CharSequence getTitle();
    boolean isDefault();
    boolean isSelected();
    boolean isPreset();
    float getFrameRate();
    /**
     * Timed from the video's frames (see FrameRateMeter): e.g. 59.94 for one told as 60. 0 while not known, -1 if not timed (e.g. the
     * AFR off as the video loaded).
     */
    default float getMeasuredFrameRate() {
        return -1;
    }
    String getLanguage();
    int getWidth();
    int getHeight();
    int getType();
    MediaTrack getTrack();

    static FormatItem checkFormat(FormatItem format, int type) {
        return format != null && format.getType() == type ? format : null;
    }

    static @NonNull FormatItem fromLanguage(String langCode) {
        return ExoFormatItem.fromSubtitleParams(langCode);
    }

    static MediaTrack toMediaTrack(FormatItem item) {
        return item != null ? item.getTrack() : null;
    }

    /**
     * Of a video's subtitles, the ones an "Original language" pick shows (see #SUBTITLE_ORIGINAL, #SUBTITLE_ORIGINAL_AUTO): in the
     * language it was made in (see SubtitleTrack#isOriginal, SubtitleTrack#isOriginalAuto). Null for none.
     */
    @Nullable
    static FormatItem findOriginalSubtitles(@Nullable List<FormatItem> formats, @Nullable FormatItem choice) {
        if (formats == null || choice == null || !SubtitleTrack.isOriginalChoice(choice.getLanguage())) {
            return null;
        }

        boolean isAuto = SubtitleTrack.ORIGINAL_AUTO.equals(choice.getLanguage());

        for (FormatItem format : formats) {
            MediaTrack track = toMediaTrack(format);

            if (track != null && (isAuto ? SubtitleTrack.isOriginalAuto(track.format) : SubtitleTrack.isOriginal(track.format))) {
                return format;
            }
        }

        return null;
    }

    class VideoPreset {
        public final String name;
        public final FormatItem format;

        public VideoPreset(String presetName, String presetSpec) {
            this.name = presetName;
            // "2560,1440,30,vp9"
            this.format = ExoFormatItem.fromVideoSpec(presetSpec, true);
        }

        public boolean isVP9Preset() {
            return name != null && name.contains("vp9");
        }

        public boolean isAV1Preset() {
            return name != null && name.contains("av01");
        }

        /**
         * E.g. "vp9+hdr", "av01+hdr"
         */
        public boolean isHdrPreset() {
            return name != null && name.contains("+hdr");
        }

        public int getWidth() {
            return format != null ? format.getWidth() : -1;
        }

        public int getHeight() {
            return format != null ? format.getHeight() : -1;
        }
    }
}
