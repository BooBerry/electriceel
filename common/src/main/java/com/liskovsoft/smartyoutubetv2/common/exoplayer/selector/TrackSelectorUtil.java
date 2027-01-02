package com.liskovsoft.smartyoutubetv2.common.exoplayer.selector;

import android.content.Context;
import android.media.MediaCodecInfo.CodecProfileLevel;
import android.text.TextUtils;
import android.util.Pair;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.audio.AudioCapabilities;
import com.google.android.exoplayer2.mediacodec.MediaCodecInfo;
import com.google.android.exoplayer2.mediacodec.MediaCodecUtil;
import com.google.android.exoplayer2.mediacodec.MediaCodecUtil.DecoderQueryException;
import com.google.android.exoplayer2.util.MimeTypes;
import com.liskovsoft.sharedutils.helpers.DeviceHelpers;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.SubtitleTrack;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;

public class TrackSelectorUtil {
    private static final String CODEC_PREFIX_AV1 = "av01";
    private static final String CODEC_PREFIX_AVC = "avc";
    private static final String CODEC_PREFIX_VP9 = "vp9";
    private static final String CODEC_PREFIX_VP09 = "vp09";
    private static final String CODEC_PREFIX_MP4A = "mp4a";
    private static final String CODEC_PREFIX_VORBIS = "vorbis";
    private static final String CODEC_PREFIX_VP9_HDR = "vp9.2";
    private static final String CODEC_SUFFIX_AV1_HDR = "10.0.110.09.18.09.0";
    private static final String CODEC_SUFFIX_AV1_HDR2 = "10.0.110.09.16.09.0";
    private static final String CODEC_SHORT_AV1 = "av1";
    private static final String HDR_PROFILE_ENDING = "hdr";
    // The profiles YouTube's HDR formats are in (see isHdrFormat), with the HDR flags or without, as CodecProfileLevel has them:
    // VP9Profile2, VP9Profile2HDR, VP9Profile2HDR10Plus and AV1ProfileMain10, AV1ProfileMain10HDR10, AV1ProfileMain10HDR10Plus
    // (the numbers: the constants are Android 7's and 10's)
    private static final int[] VP9_HDR_PROFILES = {0x4, 0x1000, 0x4000};
    private static final int[] AV1_HDR_PROFILES = {0x2, 0x1000, 0x2000};
    private static Boolean sIsVP9HdrDecodable;
    private static Boolean sIsAV1HdrDecodable;
    private static final String SEPARATOR = ", ";
    private static final HashMap<Integer, Integer> mResolutionMap = new HashMap<>();
    // Unicode chars: https://symbl.cc/en/search/?q=mark
    public static final String HIGH_BITRATE_MARK = "\uD83D\uDC8E"; // diamond
    private static final String[] PREMIUM_ITAGS = {"356", "712", "721"}; // see isHighBitrateITag
    private static final String PREMIUM_LABEL = "Premium";
    private static final String DRC_MARK = "DRC";
    private static String sDrcMark = DRC_MARK;
    private static String sVoiceBoostMark = "";
    private static String sUpscaledMark = "";

    // Try to amplify resolution of aspect ratios that differ from 16:9
    static {
        mResolutionMap.put(256, 144);
        mResolutionMap.put(426, 240);
        mResolutionMap.put(640, 360);
        mResolutionMap.put(854, 480);
        mResolutionMap.put(1280, 720);
        mResolutionMap.put(1920, 1080);
        mResolutionMap.put(2048, 1440); // Tom Zanetti - Didn't Know
        mResolutionMap.put(2560, 1440);
        mResolutionMap.put(3120, 2160); // Мастерская Синдиката - Мы собрали суперкар КУВАЛДОЙ!
        mResolutionMap.put(3840, 2160);
        mResolutionMap.put(7680, 4320);
    }

    /**
     * Builds a track name for display.
     *
     * @param format {@link Format} of the track.
     * @return a generated name specific to the track.
     */
    public static CharSequence buildTrackNameShort(Format format) {
        String trackName;
        if (MimeTypes.isVideo(format.sampleMimeType)) {
            trackName = joinWithSeparator(buildResolutionShortString(format), buildFPSString(format), buildBitrateString(format),
                    extractCodec(format), buildHDRString(format), buildHighBitrateMark(format), buildUpscaledMark(format));
        } else if (MimeTypes.isAudio(format.sampleMimeType)) {
            trackName = joinWithSeparator(buildLanguageString(format), buildAudioPropertyString(format), buildBitrateString(format),
                    extractCodec(format), buildChannels(format), buildDrcMark(format), buildVbMark(format));
        } else if (MimeTypes.isText(format.sampleMimeType)) {
            trackName = buildSubtitleName(format);
        } else {
            trackName = joinWithSeparator(buildLanguageString(format), buildBitrateString(format), extractCodec(format));
        }
        return trackName.length() == 0 ? "unknown" : trackName;
    }

    /**
     * Neither a decoder nor the audio output (passthrough) takes it, e.g. Dolby on a box without its decoder on a stereo TV. Not when
     * the decoders can't be read.
     */
    public static boolean isAudioUnplayable(Context context, @Nullable Format format) {
        String mimeType = format == null ? null : format.sampleMimeType != null ? format.sampleMimeType : MimeTypes.getMediaMimeType(format.codecs);

        return mimeType != null && isAudioUnplayable(context, mimeType, format.channelCount);
    }

    private static boolean isAudioUnplayable(Context context, String mimeType, int channelCount) {
        if (!MimeTypes.isAudio(mimeType) || !hasNoDecoder(getDecoderInfos(mimeType), getDecoderInfos(MimeTypes.AUDIO_AAC))) {
            return false;
        }

        AudioCapabilities capabilities = AudioCapabilities.getCapabilities(context);

        if (MimeTypes.AUDIO_E_AC3_JOC.equals(mimeType)) { // Plays as E-AC-3 too (see MediaCodecAudioRenderer#getPassthroughEncoding)
            return !isPassthrough(capabilities, C.ENCODING_E_AC3_JOC, channelCount)
                    && isAudioUnplayable(context, MimeTypes.AUDIO_E_AC3, channelCount);
        }

        return !isPassthrough(capabilities, MimeTypes.getEncoding(mimeType), channelCount);
    }

    /**
     * FIX (fork): as the player's own check, the channels too (see DefaultAudioSink#supportsOutput): a 5.1 track was offered to an output
     * that takes its codec in stereo only
     */
    private static boolean isPassthrough(AudioCapabilities capabilities, int encoding, int channelCount) {
        return encoding != C.ENCODING_INVALID && capabilities.supportsEncoding(encoding)
                && (channelCount == Format.NO_VALUE || channelCount <= capabilities.getMaxChannelCount());
    }

    /**
     * Name of an audio format of the settings, e.g. "0.16Mbps, opus, DRC". Like the name of a track, without its language.
     */
    public static CharSequence buildAudioFormatName(Format format) {
        String name = joinWithSeparator(buildBitrateString(format), extractCodec(format), buildChannels(format),
                buildDrcMark(format), buildVbMark(format));
        return name.length() == 0 ? "unknown" : name;
    }

    /**
     * Add high bitrate (Premium) mark
     */
    public static String buildHighBitrateMark(Format format) {
        // Unicode chars: https://symbl.cc/en/search/?q=mark
        return isHighBitrateFormat(format) ? HIGH_BITRATE_MARK : "";
    }

    /**
     * 1080p Premium. Over DASH and SABR by YouTube's quality label ("1080p Premium", "1080p60 Premium"), the format's label in both
     * manifest parsers, or by the itag (see #isHighBitrateITag). An HLS variant has neither: its id is its position in the playlist,
     * "15" for the Premium one.
     */
    public static boolean isHighBitrateFormat(Format format) {
        if (format == null) {
            return false;
        }

        return Helpers.equalsAny(format.id, "15") || isHighBitrateITag(format.id)
                || (format.label != null && format.label.contains(PREMIUM_LABEL));
    }

    /**
     * FIX (fork): YouTube's own Premium formats: 356 (VP9), 721 and 712 (AV1). Copies of them too ("-drc", "-vb", see #getITag).
     */
    public static boolean isHighBitrateITag(@Nullable String id) {
        return Helpers.equalsAny(getITag(id), PREMIUM_ITAGS);
    }

    public static boolean isHlsFormat(Format format) {
        return format != null && format.containerMimeType == null && format.height >= 1080;
    }

    public static String buildHDRString(Format format) {
        if (format == null) {
            return "";
        }

        return isHdrFormat(format) ? "HDR" : "";
    }

    private static String buildFPSString(Format format) {
        return format.frameRate == Format.NO_VALUE ? "" : Helpers.formatFloat(format.frameRate) + "fps";
    }

    /**
     * Build short resolution: e.g. 720p, 1080p etc<br/>
     * Try to amplify resolution of aspect ratios that differ from 16:9
     */
    private static String buildResolutionShortString(Format format) {
        return getResolutionLabel(format);
    }

    private static String buildAudioPropertyString(Format format) {
        return format.channelCount == Format.NO_VALUE || format.sampleRate == Format.NO_VALUE ? "" :
                format.channelCount + "ch, " + format.sampleRate + "Hz";
    }

    /**
     * A subtitle track's name as YouTube gives it, e.g. "German (Germany)", "Russian (auto-generated)": its label (see
     * DashManifestParser2, SabrManifestParser), as its language is kept in lower case (see Util#normalizeLanguageCode). The language
     * when it has none. Capitalized.
     */
    private static String buildSubtitleName(Format format) {
        String name = !TextUtils.isEmpty(format.label) ? SubtitleTrack.trimIfAuto(format.label) : buildLanguageString(format);

        return name.isEmpty() ? name : name.substring(0, 1).toUpperCase(Locale.getDefault()) + name.substring(1);
    }

    private static String buildLanguageString(Format format) {
        return TextUtils.isEmpty(format.language) || "und".equals(format.language) ? "" : SubtitleTrack.trimIfAuto(format.language);
    }

    private static String buildBitrateString(Format format) {
        double bitrateMB = Helpers.round(format.bitrate / 1_000_000f, 2);
        return format.bitrate == Format.NO_VALUE || bitrateMB == 0 ? "" : String.format("%sMbps", Helpers.formatFloat(bitrateMB));
    }

    private static String joinWithSeparator(String... items) {
        StringBuilder result = new StringBuilder();

        for (String item : items) {
            if (item == null || item.isEmpty()) {
                continue;
            }

            if (result.length() > 0) {
                result.append(SEPARATOR);
            }

            result.append(item);
        }

        return result.toString();
    }

    /**
     * Add html color tag
     */
    private static String color(String input, String color) {
        return String.format("<font color=\"%s\">%s</font>", color, input);
    }

    /**
     * E.g. av01.0.09M.08 of video/mp4; codecs="av01.0.09M.08", null for none
     */
    @Nullable
    public static String getCodecs(@Nullable String mimeType) {
        int start = mimeType != null ? mimeType.indexOf("codecs=\"") : -1;
        int end = start != -1 ? mimeType.indexOf('"', start + 8) : -1;

        return end != -1 ? mimeType.substring(start + 8, end) : null;
    }

    public static boolean isHdrFormat(Format format) {
        if (format == null) {
            return false;
        }

        // FIX (fork): a stream that says it's PQ or HLG too
        return isHdrFormat(format.id, format.codecs) || format.colorInfo != null
                && (format.colorInfo.colorTransfer == C.COLOR_TRANSFER_ST2084 || format.colorInfo.colorTransfer == C.COLOR_TRANSFER_HLG);
    }

    public static boolean isHdrFormat(String id, String codecs) {
        return (id != null ? isHdrFormat(id) : isHdrCodec(codecs)) || isHdrTransfer(codecs);
    }

    /**
     * FIX (fork): the codecs say it's PQ (16) or HLG (18), whatever the id: an HLS variant's is its place in the list. E.g.
     * "vp09.02.51.10.01.09.16.09.00", "av01.0.13M.10.0.110.09.16.09.0".
     */
    private static boolean isHdrTransfer(@Nullable String codecs) {
        if (codecs == null) {
            return false;
        }

        for (String codec : codecs.split(",")) {
            String[] parts = codec.trim().split("\\.");
            // None of "."
            String name = parts.length > 0 ? parts[0] : "";
            int index = name.equals("vp09") ? 6 : name.equals("av01") ? 7 : -1;

            if (index != -1 && parts.length > index && (parts[index].equals("16") || parts[index].equals("18"))) {
                return true;
            }
        }

        return false;
    }

    private static boolean isHdrCodec(String codec) {
        if (codec == null) {
            return false;
        }

        return codec.equals(CODEC_PREFIX_VP9_HDR) || Helpers.endsWithAny(codec, CODEC_SUFFIX_AV1_HDR, CODEC_SUFFIX_AV1_HDR2, HDR_PROFILE_ENDING);
    }

    private static boolean isHdrFormat(String id) {
        if (id == null) {
            return false;
        }

        // webm hdr range: 330-337
        // mp4 hdr range: 694-701

        int parsed = Helpers.parseInt(getITag(id));

        return (parsed >= 330 && parsed <= 337) || (parsed >= 694 && parsed <=701);
    }

    public static String extractCodec(Format format) {
        if (format.codecs == null) {
            return "";
        }

        return codecNameShort(format.codecs);
    }

    public static String extractBitrate(Format format, int places) {
        double bitrateMB = Helpers.round(format.bitrate / 1_000_000f, places);
        return format.bitrate == Format.NO_VALUE || bitrateMB == 0 ? "" : Helpers.formatFloat(bitrateMB);
    }

    /**
     * Of a short codec name (see #codecNameShort): AV1's
     */
    public static boolean isAv1Codec(@Nullable String codecNameShort) {
        return CODEC_SHORT_AV1.equals(codecNameShort);
    }

    /**
     * Of a short codec name (see #codecNameShort): AVC's
     */
    public static boolean isAvcCodec(@Nullable String codecNameShort) {
        return CODEC_PREFIX_AVC.equals(codecNameShort);
    }

    public static String codecNameShort(String codecNameFull) {
        if (codecNameFull == null) {
            return null;
        }

        String codec = codecNameFull.toLowerCase();

        String[] codecNames = {CODEC_PREFIX_AV1, CODEC_PREFIX_AVC, CODEC_PREFIX_VP9, CODEC_PREFIX_VP09, CODEC_PREFIX_MP4A, CODEC_PREFIX_VORBIS};

        for (String codecName : codecNames) {
            if (codec.contains(codecName)) {
                return fixShortCodecName(codecName);
            }
        }

        return codec;
    }

    /**
     * The codec as the HDR presets name it (see AppDataSourceManager), AV1's or VP9's: a limit of this name takes HDR formats, one of the
     * short name takes SDR ones only (see VideoTrack#inBounds)
     */
    public static String codecNameHdr(String codecNameFull) {
        return CODEC_SHORT_AV1.equals(codecNameShort(codecNameFull)) ? CODEC_PREFIX_AV1 + "." + HDR_PROFILE_ENDING : CODEC_PREFIX_VP9_HDR;
    }

    private static String fixShortCodecName(String shortCodecName) {
        if (shortCodecName == null) {
            return null;
        }

        switch (shortCodecName) {
            case CODEC_PREFIX_AV1:
                return CODEC_SHORT_AV1;
            case CODEC_PREFIX_VP09:
                return CODEC_PREFIX_VP9;
        }

        return shortCodecName;
    }

    public static String buildChannels(Format format) {
        return is51Audio(format) ? "5.1" : "";
    }

    public static String buildDrcMark(Format format) {
        return isDrc(format) ? sDrcMark : "";
    }

    /**
     * YouTube's name of it, from the string resources
     */
    public static void setDrcMark(String mark) {
        sDrcMark = mark != null ? mark : DRC_MARK;
    }

    public static boolean isDrc(Format format) {
        return format != null && (Helpers.endsWithAny(format.id, "drc") || format.isDrc);
    }

    /**
     * The voice boost mark is a word, not an acronym, so it comes from the string resources.
     */
    public static void setVoiceBoostMark(String mark) {
        sVoiceBoostMark = mark != null ? mark : "";
    }

    public static String buildVbMark(Format format) {
        return isVb(format) ? sVoiceBoostMark : "";
    }

    /**
     * Voice boost audio variant: speech enhanced, music and ambience lowered.<br/>
     * The parsers set {@link Format#isVb}. A manifest built by the MPD builder marks it with "-vb" in the id.
     */
    public static boolean isVb(Format format) {
        return format != null && (format.isVb || (format.id != null && format.id.contains("-vb")));
    }

    /**
     * Voice boost is opt-in. It's only wanted when the origin is voice boost too.
     */
    public static boolean isUnwantedVb(Format origin, Format format) {
        return isVb(format) && !isVb(origin);
    }

    /**
     * As the voice boost mark, a word of the string resources
     */
    public static void setUpscaledMark(String mark) {
        sUpscaledMark = mark != null ? mark : "";
    }

    public static String buildUpscaledMark(Format format) {
        return isSr(format) ? sUpscaledMark : "";
    }

    /**
     * Upscaled by YouTube's servers from a lower resolution ("super resolution"), e.g. the 1080p of a video uploaded in 720p.<br/>
     * The parsers set {@link Format#isSr}. A manifest built by the MPD builder marks it with "-sr" in the id.
     */
    public static boolean isSr(Format format) {
        return format != null && (format.isSr || (format.id != null && format.id.endsWith("-sr")));
    }

    /**
     * An upscaled video has no more detail than the real format it's made from. It's only wanted when the origin is upscaled too: the
     * user picked one.
     */
    public static boolean isUnwantedSr(Format origin, Format format) {
        return isSr(format) && !isSr(origin);
    }

    /**
     * A copy the origin doesn't ask for: voice boost or upscaled
     */
    public static boolean isUnwantedVariant(Format origin, Format format) {
        return isUnwantedVb(origin, format) || isUnwantedSr(origin, format);
    }

    /**
     * Copies of the same itag: original, DRC or voice boost, or a video's real and upscaled ones.<br/>
     * The parsers' copies share the id. The MPD builder adds "-sr", "-vb" and "-drc" to it.
     */
    public static boolean isSameITag(Format format1, Format format2) {
        if (format1 == null || format2 == null) {
            return false;
        }

        return Helpers.equals(getITag(format1.id), getITag(format2.id));
    }

    private static String getITag(String id) {
        if (id == null) {
            return null;
        }

        String result = id.endsWith("-drc") ? id.substring(0, id.length() - "-drc".length()) : id;

        result = result.endsWith("-vb") ? result.substring(0, result.length() - "-vb".length()) : result;

        return result.endsWith("-sr") ? result.substring(0, result.length() - "-sr".length()) : result;
    }

    /**
     * Same audio variant: original, DRC or voice boost.
     */
    public static boolean isSameVariant(Format format1, Format format2) {
        if (format1 == null || format2 == null) {
            return false;
        }

        return isDrc(format1) == isDrc(format2) && isVb(format1) == isVb(format2);
    }

    public static boolean is51Audio(Format format) {
        if (format == null) {
            return false;
        }

        // FIX (fork): the bitrate is a guess for the formats without their channels: a stereo track may have as much
        return format.channelCount > 0 ? format.channelCount > 2 : format.bitrate > 300000;
    }

    public static boolean is48KAudio(Format format) {
        if (format == null) {
            return false;
        }

        return format.sampleRate >= 48000;
    }

    public static boolean isVideo(Format format) {
        return MimeTypes.isVideo(format.sampleMimeType);
    }

    public static boolean isAudio(Format format) {
        return MimeTypes.isAudio(format.sampleMimeType);
    }

    public static String stateToString(int playbackState) {
        return playbackState == Player.STATE_BUFFERING ? "STATE_BUFFERING" :
                playbackState == Player.STATE_READY ? "STATE_READY" :
                playbackState == Player.STATE_IDLE ? "STATE_IDLE" :
                "STATE_ENDED";
    }

    /**
     * Check widescreen: 16:9, 16:8, 16:7 etc<br/>
     */
    public static boolean isWideScreenOld(Format format) {
        if (format == null) {
            return false;
        }

        return format.width / (float) format.height >= 1.77;
    }

    /**
     * MOD: Mimic official behavior (handle low res shorts etc)
     */
    public static boolean isWideScreen(Format format) {
        if (format == null) {
            return false;
        }

        return format.width / (float) format.height > 1;
    }

    public static boolean is4to3Screen(Format format) {
        if (format == null) {
            return false;
        }

        float ratio = format.width / (float) format.height;
        float targetRatio = 4 / (float) 3;

        return Math.abs(ratio - targetRatio) < 0.2;
    }

    public static String getResolutionLabel(Format format) {
        Pair<String, String> labels = getResolutionPrefixAndHeight(format);

        if (labels == null) {
            return null;
        }

        String prefix = labels.first != null ? "(" + labels.first + ") " : "";

        return prefix + labels.second + "p";
    }

    public static String getShortResolutionLabel(Format format) {
        Pair<String, String> labels = getResolutionPrefixAndHeight(format);

        if (labels == null) {
            return null;
        }

        return labels.first != null ? labels.first : labels.second;
    }

    private static int getOriginHeight(int height) {
        int originHeight = height;

        // Non-regular examples
        // Мастерская Синдиката - Мы собрали суперкар КУВАЛДОЙ! - 2560x1182
        // [AMATORY] ALL STARS: LIVE IN MOSCOW 2021 - 2560x1088
        // Dream Theater - Night Terror (Official Video) - 2560x1066

        if (height < 160) { // 256x144
            originHeight = 144;
        } else if (height < 260) { // 426x240
            originHeight = 240;
        } else if (height < 380) { // 640x360
            originHeight = 360;
        } else if (height < 500) { // 854x480
            originHeight = 480;
        } else if (height < 750) { // 1280x720
            originHeight = 720;
        } else if (height < 1085) { // 1920x1080
            originHeight = 1080;
        } else if (height < 1500) { // 2560x1440
            originHeight = 1440;
        } else if (height < 2200) { // 3840x2160
            originHeight = 2160;
        } else if (height < 4400) { // 7680x4320
            originHeight = 4320;
        }

        return originHeight;
    }

    private static int getHeightByWidth(int width) {
        int originHeight = -1;

        if (width < 280) { // 256x144
            originHeight = 144;
        } else if (width < 440) { // 426x240
            originHeight = 240;
        } else if (width < 650) { // 640x360
            originHeight = 360;
        } else if (width < 870) { // 854x480
            originHeight = 480;
        } else if (width < 1300) { // 1280x720
            originHeight = 720;
        } else if (width < 2000) { // 1920x1080
            originHeight = 1080;
        } else if (width < 2600) { // 2560x1440
            originHeight = 1440;
        } else if (width < 3900) { // 3840x2160
            originHeight = 2160;
        } else if (width < 7700) { // 7680x4320
            originHeight = 4320;
        }

        return originHeight;
    }

    /**
     * A decoder of the video's type plays its size, and none declares its frame rate there: e.g. a VP9 decoder that declares 2160p30
     * and not 2160p60 (J7VJY9TH, a HiSilicon Hi3798MV200: 4K60 dropped 215 frames and stalled 11.4 s, then 1080p60 played clean).
     * Not when no decoder declares the size: the height checks cover that, and some TVs declare their screen's only (see
     * DeviceHelpers#isVP9ResolutionSupported). The decoders' list is ExoPlayer's, read once (see MediaCodecUtil#getDecoderInfos).
     * Of the video's own type only, Dolby Vision's too: ExoPlayer 2.10's renderer takes no other (see
     * MediaCodecVideoRenderer#getDecoderInfos), not the HEVC ones Media3 falls back to for its base layer.
     */
    public static boolean isFrameRateBeyondDecoder(@Nullable Format format) {
        if (format == null || !MimeTypes.isVideo(format.sampleMimeType) || format.width <= 0 || format.height <= 0
                || format.frameRate <= 0) {
            return false;
        }

        try {
            return isFrameRateBeyondDecoder(format, MediaCodecUtil.getDecoderInfos(format.sampleMimeType, false, false));
        } catch (DecoderQueryException e) {
            return false;
        }
    }

    @VisibleForTesting
    static boolean isFrameRateBeyondDecoder(Format format, List<MediaCodecInfo> decoders) {
        boolean isSizeSupported = false;

        for (MediaCodecInfo decoder : decoders) {
            if (decoder.isVideoSizeAndRateSupportedV21(format.width, format.height, format.frameRate)) {
                return false;
            }

            isSizeSupported |= decoder.isVideoSizeAndRateSupportedV21(format.width, format.height, Format.NO_VALUE);
        }

        return isSizeSupported;
    }

    /**
     * The device has decoders of the video's type, and none declares its size, e.g. 8K AV1 on a TV whose decoder declares 4096x2304
     * (2VBBTSYQ: played with every format unlocked, it died 2-5 s in, each time). Some TVs declare their screen's only and play more
     * (see #isFrameRateBeyondDecoder): it says something of a decoder that failed on it, not before. False when not known.
     */
    public static boolean isSizeBeyondDecoder(@Nullable Format format) {
        if (format == null || !MimeTypes.isVideo(format.sampleMimeType) || format.width <= 0 || format.height <= 0) {
            return false;
        }

        List<MediaCodecInfo> decoders = getDecoderInfos(format.sampleMimeType);

        if (decoders == null || decoders.isEmpty()) {
            return false;
        }

        for (MediaCodecInfo decoder : decoders) {
            if (decoder.isVideoSizeAndRateSupportedV21(format.width, format.height, Format.NO_VALUE)) {
                return false;
            }
        }

        return true;
    }

    /**
     * The device has no decoder at all for the video's type, e.g. AV1 on a box that has none: the player fails it at decoder init
     * ("Decoder init failed: [-49999]", no decoder). HYWXH932 #1-#3 and S8QDF2PJ #1-#3: an AV1 720p30 preset on a Proeletronic box
     * (Allwinner, no video/av01), chosen over the VP9 and AVC of its size, failed 9 times till the user picked another by hand.
     * No setting makes it play, so it's left out even with every format unlocked (see PlayerTweaksData#isAllFormatsUnlocked). Not
     * Dolby Vision's, which plays on HEVC and AVC decoders. A list that can't be read, or lists no AVC decoder either (it says
     * nothing, e.g. a test's): shown, as before.
     */
    public static boolean hasNoDecoder(@Nullable Format format) {
        if (format == null || !MimeTypes.isVideo(format.sampleMimeType) || MimeTypes.VIDEO_DOLBY_VISION.equals(format.sampleMimeType)) {
            return false;
        }

        return hasNoDecoder(getDecoderInfos(format.sampleMimeType), getDecoderInfos(MimeTypes.VIDEO_H264));
    }

    @VisibleForTesting
    static boolean hasNoDecoder(@Nullable List<MediaCodecInfo> decoders, @Nullable List<MediaCodecInfo> avcDecoders) {
        return decoders != null && decoders.isEmpty() && avcDecoders != null && !avcDecoders.isEmpty();
    }

    /**
     * What the device decodes can be told: its list has an AVC decoder, as each device does. One that has none, or can't be read, says
     * nothing (see hasNoDecoder).
     */
    public static boolean areDecodersKnown() {
        List<MediaCodecInfo> avcDecoders = getDecoderInfos(MimeTypes.VIDEO_H264);

        return avcDecoders != null && !avcDecoders.isEmpty();
    }

    /**
     * A hardware VP9 decoder takes profile 2, the one of YouTube's HDR in VP9 (itags 330-337, see isHdrFormat). A Shield's take
     * profile 0 only (shield2, a darcy on Android 11: OMX.Nvidia.vp9.decode and its .secure list 1/512, profile 0 at level 5.1),
     * and the player gave them the HDR anyway, as ExoPlayer 2.10 can't read a VP9 or AV1 profile (see
     * MediaCodecUtil#getCodecProfileAndLevel): it failed, "Unexpected playback error null" (yuliskov/SmartTube#5751). The software
     * decoders don't count, as for the sizes (see DeviceHelpers#isVP9ResolutionSupported): the Shield's lists profile 2, at
     * 2048x2048 at most, in 8-bit colours.
     */
    public static boolean isVP9HdrDecodable() {
        if (sIsVP9HdrDecodable == null) {
            sIsVP9HdrDecodable = isVP9HdrDecodable(getDecoderInfos(MimeTypes.VIDEO_VP9));
        }

        return sIsVP9HdrDecodable;
    }

    @VisibleForTesting
    static boolean isVP9HdrDecodable(@Nullable List<MediaCodecInfo> decoders) {
        return hasHardwareDecoder(decoders, VP9_HDR_PROFILES);
    }

    /**
     * A hardware AV1 decoder takes Main 10, the profile of YouTube's HDR in AV1 (itags 694-701), as for VP9 (see
     * isVP9HdrDecodable)
     */
    public static boolean isAV1HdrDecodable() {
        if (sIsAV1HdrDecodable == null) {
            sIsAV1HdrDecodable = isAV1HdrDecodable(getDecoderInfos(MimeTypes.VIDEO_AV1));
        }

        return sIsAV1HdrDecodable;
    }

    @VisibleForTesting
    static boolean isAV1HdrDecodable(@Nullable List<MediaCodecInfo> decoders) {
        return hasHardwareDecoder(decoders, AV1_HDR_PROFILES);
    }

    /**
     * ExoPlayer's list, read once (see MediaCodecUtil#getDecoderInfos), null when it can't be read
     */
    @Nullable
    private static List<MediaCodecInfo> getDecoderInfos(String mimeType) {
        try {
            return MediaCodecUtil.getDecoderInfos(mimeType, false, false);
        } catch (DecoderQueryException e) {
            return null;
        }
    }

    /**
     * A hardware decoder lists one of the profiles, or lists none at all: it says nothing, so it's given the benefit of the doubt,
     * as ExoPlayer gives it for a codec it can't read (see MediaCodecInfo#isCodecSupported). The decoders that can't be read: the
     * formats are shown, as before.
     */
    private static boolean hasHardwareDecoder(@Nullable List<MediaCodecInfo> decoders, int[] profiles) {
        if (decoders == null) {
            return true;
        }

        for (MediaCodecInfo decoder : decoders) {
            if (!DeviceHelpers.isHardwareAccelerated(decoder.name)) {
                continue;
            }

            CodecProfileLevel[] profileLevels = decoder.getProfileLevels();

            if (profileLevels.length == 0) {
                return true;
            }

            for (CodecProfileLevel profileLevel : profileLevels) {
                for (int profile : profiles) {
                    if (profileLevel.profile == profile) {
                        return true;
                    }
                }
            }
        }

        return false;
    }

    /**
     * Get the height in terms like it's understandable by the codec.
     */
    public static int getRealHeight(Format format) {
        if (format == null) {
            return -1;
        }

        int height = format.height;
        int width = format.width;

        if (width == Format.NO_VALUE || height == Format.NO_VALUE) {
            return -1;
        }

        // Make resolution calculation of the vertical videos more closer to the official app.
        //boolean isUltraWide = (float) width/height >= 2.1; // maybe 2.3???
        //int originHeight = isUltraWide ? getHeightByWidth(width) : getOriginHeight(Math.min(height, width));
        boolean isUltraWide = (float) width/height >= 2; // maybe 2.1
        int originHeight = isUltraWide ? getHeightByWidth(width) : getOriginHeight(height);

        return originHeight;
    }

    /**
     * The size's quality as YouTube names it, whatever its shape: 720 for 1280x720, 720x1280 (a Short), 960x720 (4:3) and 1280x536
     * (ultrawide). The higher of what its short side and its long side say. -1 when not known.
     */
    public static int getQualityHeight(int width, int height) {
        if (width <= 0 || height <= 0) {
            return -1;
        }

        return Math.max(getOriginHeight(Math.min(width, height)), getHeightByWidth(Math.max(width, height)));
    }

    /**
     * FIX (fork): as shown: a vertical video by its short side, as YouTube names it (1080p for 1080x1920, it was 4K)
     */
    public static int getLabelHeight(Format format) {
        return format != null && format.width > 0 && format.height > format.width ? getQualityHeight(format.width, format.height)
                : getRealHeight(format);
    }

    private static String getResolutionPrefix(int originHeight) {
        String prefix = null;

        if (originHeight == 1440) {
            prefix = "2K";
        } else if (originHeight == 2160) {
            prefix = "4K";
        } else if (originHeight == 4320) {
            prefix = "8K";
        }

        return prefix;
    }

    private static Pair<String, String> getResolutionPrefixAndHeight(Format format) {
        int originHeight = getLabelHeight(format);

        if (originHeight == -1) {
            return null;
        }

        String prefix = getResolutionPrefix(originHeight);

        return new Pair<>(prefix, String.valueOf(originHeight));
    }
}
