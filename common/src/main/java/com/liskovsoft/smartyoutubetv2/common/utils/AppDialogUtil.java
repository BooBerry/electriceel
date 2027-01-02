package com.liskovsoft.smartyoutubetv2.common.utils;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.Format;
import com.liskovsoft.mediaserviceinterfaces.MediaItemService;
import com.liskovsoft.mediaserviceinterfaces.data.ItemGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.mediaserviceinterfaces.data.PlaylistInfo;
import com.liskovsoft.sharedutils.helpers.DeviceHelpers;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.helpers.PermissionHelpers;
import com.liskovsoft.sharedutils.okhttp.OkHttpManager;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsRows;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Playlist;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SimpleMediaItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerConstants;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerManager;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.BrowsePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.QrCodePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu.VideoMenuPresenter.VideoMenuCallback;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu.providers.channelgroup.ChannelGroupServiceWrapper;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.app.views.ViewManager;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlayerCommands;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.Plays;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.SubtitleManager.SubtitleStyle;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.AutoAudio;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.AutoQuality;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem.VideoPreset;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TrackSelectorUtil;
import com.liskovsoft.smartyoutubetv2.common.misc.AppDataSourceManager;
import com.liskovsoft.smartyoutubetv2.common.misc.BackupAndRestoreHelper;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.smartyoutubetv2.common.misc.MotherActivity;
import com.liskovsoft.smartyoutubetv2.common.misc.MusicAutoplayManager;
import com.liskovsoft.smartyoutubetv2.common.misc.PlaylistOrderKeeper;
import com.liskovsoft.smartyoutubetv2.common.misc.WatchLaterManager;
import com.liskovsoft.smartyoutubetv2.common.prefs.CensoredWordsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.SentenceSubtitlesData;
import com.liskovsoft.smartyoutubetv2.common.prefs.CaptionStylesData;
import com.liskovsoft.smartyoutubetv2.common.prefs.SponsorBlockData;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.smartyoutubetv2.common.prefs.MainUIData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlaybackRules;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.youtubeapi.common.helpers.AppClient;
import com.liskovsoft.youtubeapi.service.internal.MediaServiceData;
import com.liskovsoft.youtubeapi.service.YouTubeMediaItemService;
import com.liskovsoft.youtubeapi.playlist.impl.YouTubePlaylistInfo;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.TreeSet;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;

import arte.programar.materialfile.MaterialFilePicker;
import arte.programar.materialfile.ui.FilePickerActivity;
import arte.programar.materialfile.utils.FileUtils;
import io.reactivex.Observable;
import io.reactivex.disposables.Disposable;

public class AppDialogUtil {
    private static final String TAG = AppDialogUtil.class.getSimpleName();
    private static final int VIDEO_BUFFER_ID = 134;
    private static final int BACKGROUND_PLAYBACK_ID = 135;
    private static final int VIDEO_PRESETS_ID = 136;
    private static final int AUDIO_DELAY_ID = 137;
    private static final int AUDIO_LANGUAGE_ID = 138;
    private static final int PLAYER_SCREEN_TIMEOUT_ID = 139;
    private static final int PLAYER_SCREEN_DIMMING_ID = 140;
    private static final int PLAYER_SPEED_LIST_ID = 141;
    private static final int PLAYER_REMEMBER_SPEED_ID = 142;
    private static final int PLAYER_SPEED_MISC_ID = 143;
    private static final int PITCH_EFFECT_ID = 144;
    private static final int AUDIO_VOLUME_ID = 145;
    private static final int PLAYER_REPEAT_ID = 146;
    private static final int PLAYER_ENGINE_ID = 147;
    private static final int IGNORE_DURATION_ID = 148;
    private static final int SLEEP_TIMER_ID = 149;
    public static final int AUDIO_FORMATS_ID = 150;
    private static final int MIN_VIDEO_HEIGHT_ID = 154;
    private static final int AUTO_CODEC_ORDER_ID = 155;
    private static final int AUTO_MAX_SIZE_ID = 156;
    private static final int AUTO_HDR_CODEC_ORDER_ID = 157;
    private static final int AUDIO_CODEC_ORDER_ID = 158;
    private static final int SUBTITLE_STYLES_ID = 45;
    private static final int SUBTITLE_SIZE_ID = 46;
    private static final int SUBTITLE_POSITION_ID = 47;
    private static final int FILE_PICKER_REQUEST_CODE = 205;
    private static final String CRONET = "Cronet";
    private static final String OKHTTP = "OkHttp";

    /**
     * Adds share link items to existing dialog.
     */
    public static void appendShareLinkDialogItem(Context context, AppDialogPresenter dialogPresenter, Video video) {
        appendShareLinkDialogItem(context, dialogPresenter, video, -1);
    }

    /**
     * Adds share link items to existing dialog.
     */
    public static void appendShareLinkDialogItem(Context context, AppDialogPresenter dialogPresenter, Video video, int positionSec) {
        if (video == null) {
            return;
        }

        if (video.videoId == null && video.channelId == null) {
            return;
        }

        dialogPresenter.appendSingleButton(
                UiOptionItem.from(context.getString(R.string.share_link), optionItem -> {
                    if (video.videoId != null) {
                        Utils.displayShareVideoDialog(context, video.videoId, positionSec == -1 ? Utils.toSec(video.getPositionMs()) : positionSec);
                    } else if (video.playlistId != null) {
                        Utils.displaySharePlaylistDialog(context, video.playlistId);
                    } else if (video.channelId != null) {
                        Utils.displayShareChannelDialog(context, video.channelId);
                    }
                }));
    }

    /**
     * Adds share link items to existing dialog.
     */
    public static void appendShareEmbedLinkDialogItem(Context context, AppDialogPresenter dialogPresenter, Video video) {
        appendShareEmbedLinkDialogItem(context, dialogPresenter, video, -1);
    }

    /**
     * Adds share link items to existing dialog.
     */
    public static void appendShareEmbedLinkDialogItem(Context context, AppDialogPresenter dialogPresenter, Video video, int positionSec) {
        if (video == null) {
            return;
        }

        if (video.videoId == null) {
            return;
        }

        dialogPresenter.appendSingleButton(
                UiOptionItem.from(context.getString(R.string.share_embed_link), optionItem -> {
                    if (video.videoId != null) {
                        Utils.displayShareEmbedVideoDialog(context, video.videoId, positionSec == -1 ? Utils.toSec(video.getPositionMs()) : positionSec);
                    }
                }));
    }

    /**
     * Adds QR code item to existing dialog.
     */
    public static void appendShareQRLinkDialogItem(Context context, AppDialogPresenter dialogPresenter, Video video) {
        appendShareQRLinkDialogItem(context, dialogPresenter, video, -1);
    }

    /**
     * Adds QR code item to existing dialog.
     */
    public static void appendShareQRLinkDialogItem(Context context, AppDialogPresenter dialogPresenter, Video video, int positionSec) {
        if (video == null) {
            return;
        }

        if (video.videoId == null) {
            return;
        }

        dialogPresenter.appendSingleButton(
                UiOptionItem.from(context.getString(R.string.share_qr_link), optionItem -> {
                    dialogPresenter.closeDialog(); // pause bg video
                    if (video.videoId != null) {
                        QrCodePresenter.instance(context).show(
                                Utils.convertToFullVideoUrl(video.videoId, positionSec == -1 ? Utils.toSec(video.getPositionMs()) : positionSec).toString());
                    }
                }));
    }

    public static OptionCategory createBackgroundPlaybackCategory(Context context, PlayerData playerData, GeneralData generalData) {
        return createBackgroundPlaybackCategory(context, playerData, generalData, () -> {});
    }

    public static OptionCategory createBackgroundPlaybackCategory(Context context, PlayerData playerData, GeneralData generalData, Runnable onSetCallback) {
        String categoryTitle = context.getString(R.string.category_background_playback);

        List<OptionItem> options = new ArrayList<>();
        options.add(UiOptionItem.from(context.getString(R.string.option_background_playback_off),
                optionItem -> {
                    playerData.setBackgroundMode(PlayerData.BACKGROUND_MODE_DEFAULT);
                    generalData.setBackgroundPlaybackShortcut(GeneralData.BACKGROUND_PLAYBACK_SHORTCUT_HOME);
                    onSetCallback.run();
                }, playerData.getBackgroundMode() == PlayerData.BACKGROUND_MODE_DEFAULT));

        if (Helpers.isPictureInPictureSupported(context)) {
            String pip = context.getString(R.string.option_background_playback_pip);
            options.add(UiOptionItem.from(String.format("%s (%s)", pip, context.getString(R.string.pressing_home)),
                    optionItem -> {
                        playerData.setBackgroundMode(PlayerData.BACKGROUND_MODE_PIP);
                        generalData.setBackgroundPlaybackShortcut(GeneralData.BACKGROUND_PLAYBACK_SHORTCUT_HOME);
                        onSetCallback.run();
                    }, playerData.getBackgroundMode() == PlayerData.BACKGROUND_MODE_PIP &&
                    generalData.getBackgroundPlaybackShortcut() == GeneralData.BACKGROUND_PLAYBACK_SHORTCUT_HOME));

            options.add(UiOptionItem.from(String.format("%s (%s)", pip, context.getString(R.string.pressing_home_back)),
                    optionItem -> {
                        playerData.setBackgroundMode(PlayerData.BACKGROUND_MODE_PIP);
                        generalData.setBackgroundPlaybackShortcut(GeneralData.BACKGROUND_PLAYBACK_SHORTCUT_HOME_BACK);
                        onSetCallback.run();
                    }, playerData.getBackgroundMode() == PlayerData.BACKGROUND_MODE_PIP &&
                    generalData.getBackgroundPlaybackShortcut() == GeneralData.BACKGROUND_PLAYBACK_SHORTCUT_HOME_BACK));

            options.add(UiOptionItem.from(String.format("%s (%s)", pip, context.getString(R.string.pressing_back)),
                    optionItem -> {
                        playerData.setBackgroundMode(PlayerData.BACKGROUND_MODE_PIP);
                        generalData.setBackgroundPlaybackShortcut(GeneralData.BACKGROUND_PLAYBACK_SHORTCUT_BACK);
                        onSetCallback.run();
                    }, playerData.getBackgroundMode() == PlayerData.BACKGROUND_MODE_PIP &&
                            generalData.getBackgroundPlaybackShortcut() == GeneralData.BACKGROUND_PLAYBACK_SHORTCUT_BACK));
        }

        String audio = context.getString(R.string.option_background_playback_only_audio);
        options.add(UiOptionItem.from(String.format("%s (%s)", audio, context.getString(R.string.pressing_home)),
                optionItem -> {
                    playerData.setBackgroundMode(PlayerData.BACKGROUND_MODE_SOUND);
                    generalData.setBackgroundPlaybackShortcut(GeneralData.BACKGROUND_PLAYBACK_SHORTCUT_HOME);
                    onSetCallback.run();
                }, playerData.getBackgroundMode() == PlayerData.BACKGROUND_MODE_SOUND &&
                    generalData.getBackgroundPlaybackShortcut() == GeneralData.BACKGROUND_PLAYBACK_SHORTCUT_HOME));
        options.add(UiOptionItem.from(String.format("%s (%s)", audio, context.getString(R.string.pressing_home_back)),
                optionItem -> {
                    playerData.setBackgroundMode(PlayerData.BACKGROUND_MODE_SOUND);
                    generalData.setBackgroundPlaybackShortcut(GeneralData.BACKGROUND_PLAYBACK_SHORTCUT_HOME_BACK);
                    onSetCallback.run();
                }, playerData.getBackgroundMode() == PlayerData.BACKGROUND_MODE_SOUND &&
                    generalData.getBackgroundPlaybackShortcut() == GeneralData.BACKGROUND_PLAYBACK_SHORTCUT_HOME_BACK));
        options.add(UiOptionItem.from(String.format("%s (%s)", audio, context.getString(R.string.pressing_back)),
                optionItem -> {
                    playerData.setBackgroundMode(PlayerData.BACKGROUND_MODE_SOUND);
                    generalData.setBackgroundPlaybackShortcut(GeneralData.BACKGROUND_PLAYBACK_SHORTCUT_BACK);
                    onSetCallback.run();
                }, playerData.getBackgroundMode() == PlayerData.BACKGROUND_MODE_SOUND &&
                        generalData.getBackgroundPlaybackShortcut() == GeneralData.BACKGROUND_PLAYBACK_SHORTCUT_BACK));

        if (Helpers.isAndroidTV(context) && Build.VERSION.SDK_INT < 26) { // useful only for pre-Oreo UI
            String behind = context.getString(R.string.option_background_playback_behind);
            options.add(UiOptionItem.from(String.format("%s (%s - %s)", behind, "Android TV 5,6,7", context.getString(R.string.pressing_home)),
                    optionItem -> {
                        playerData.setBackgroundMode(PlayerData.BACKGROUND_MODE_PLAY_BEHIND);
                        generalData.setBackgroundPlaybackShortcut(GeneralData.BACKGROUND_PLAYBACK_SHORTCUT_HOME);
                        onSetCallback.run();
                    }, playerData.getBackgroundMode() == PlayerData.BACKGROUND_MODE_PLAY_BEHIND &&
                        generalData.getBackgroundPlaybackShortcut() == GeneralData.BACKGROUND_PLAYBACK_SHORTCUT_HOME));
            options.add(UiOptionItem.from(String.format("%s (%s - %s)", behind, "Android TV 5,6,7", context.getString(R.string.pressing_home_back)),
                    optionItem -> {
                        playerData.setBackgroundMode(PlayerData.BACKGROUND_MODE_PLAY_BEHIND);
                        generalData.setBackgroundPlaybackShortcut(GeneralData.BACKGROUND_PLAYBACK_SHORTCUT_HOME_BACK);
                        onSetCallback.run();
                    }, playerData.getBackgroundMode() == PlayerData.BACKGROUND_MODE_PLAY_BEHIND &&
                        generalData.getBackgroundPlaybackShortcut() == GeneralData.BACKGROUND_PLAYBACK_SHORTCUT_HOME_BACK));
        }

        return OptionCategory.from(BACKGROUND_PLAYBACK_ID, OptionCategory.TYPE_RADIO_LIST, categoryTitle, options);
    }

    public static OptionCategory createVideoPresetsCategory(Context context) {
        return createVideoPresetsCategory(context, () -> {});
    }

    public static OptionCategory createVideoPresetsCategory(Context context, Runnable onFormatSelected) {
        return OptionCategory.from(
                VIDEO_PRESETS_ID,
                OptionCategory.TYPE_RADIO_LIST,
                context.getString(R.string.title_video_presets),
                fromPresets(
                        context,
                        AppDataSourceManager.instance().getVideoPresets(),
                        onFormatSelected
                )
        );
    }

    private static List<OptionItem> fromPresets(Context context, VideoPreset[] presets, Runnable onFormatSelected) {
        List<OptionItem> result = new ArrayList<>();

        PlayerData playerData = PlayerData.instance(context);
        PlayerTweaksData playerTweaksData = PlayerTweaksData.instance(context);
        // The one chosen, with the video off too (audio only, see PlayerData#setVideoOff): picked, it turns the video on again
        FormatItem selectedFormat = playerData.getSavedVideoFormat();
        boolean isPresetSelection = selectedFormat != null && selectedFormat.isPreset();
        boolean isAllFormatsUnlocked = playerTweaksData.isAllFormatsUnlocked();
        boolean isHdrHidden = false;
        boolean isHdrShown = false;

        for (VideoPreset preset : presets) {
            if (!isAllFormatsUnlocked && !Utils.isPresetSupported(preset)) {
                isHdrHidden |= Utils.isHdrUndecodable(preset);
                continue;
            }

            isHdrShown |= preset.isHdrPreset();

            result.add(0, UiOptionItem.from(preset.name,
                    option -> setFormat(context, preset.format, playerData, onFormatSelected),
                    isPresetSelection && preset.format.equals(selectedFormat)));
        }

        //FormatItem noVideo = ExoFormatItem.from(MediaTrack.forRendererIndex(TrackSelectorManager.RENDERER_INDEX_VIDEO), true);
        //result.add(0, UiOptionItem.from(
        //        context.getString(R.string.video_disabled),
        //        optionItem ->
        //                setFormat(noVideo, playerData, onFormatSelected),
        //        isPresetSelection && Helpers.equals(noVideo, selectedFormat)));

        OptionItem auto = UiOptionItem.from(
                context.getString(R.string.video_preset_auto),
                optionItem -> setFormat(context, FormatItem.VIDEO_AUTO_QUALITY, playerData, onFormatSelected),
                isPresetSelection && AutoQuality.isAuto(selectedFormat), FormatItem.VIDEO_AUTO_QUALITY);
        auto.setDescription(context.getString(R.string.video_preset_auto_desc));
        result.add(0, auto);

        // Above Automatic, as in the audio formats. No preset: the device's default format (see PlayerData#getDefaultVideoFormat)
        result.add(0, UiOptionItem.from(
                context.getString(R.string.audio_format_default),
                optionItem -> setFormat(context, playerData.getDefaultVideoFormat(), playerData, onFormatSelected),
                !isPresetSelection));

        // Not with some HDR left: e.g. vp9+hdr shown and av01+hdr hidden on a device without an AV1 decoder
        if (isHdrHidden && !isHdrShown) {
            result.add(0, createHdrNotDecodableNote(context));
        }

        return result;
    }

    /**
     * The line above the presets or the formats when their HDR ones are hidden and none is left, so HDR not working on e.g. a
     * Shield isn't taken for a bug (see TrackSelectorUtil#isVP9HdrDecodable). It can't be focused or chosen.
     */
    public static OptionItem createHdrNotDecodableNote(Context context) {
        OptionItem note = UiOptionItem.from(context.getString(R.string.hdr_not_decodable));
        note.setNote(true);
        return note;
    }

    public static OptionCategory createVideoBufferCategory(Context context) {
        return createVideoBufferCategory(context, () -> {});
    }

    private static void setFormat(Context context, FormatItem formatItem, PlayerData playerData, Runnable onFormatSelected) {
        if (playerData.isLegacyCodecsForced()) {
            playerData.setLegacyCodecsForced(false);
        }
        boolean isVideoOff = playerData.isVideoOff();
        playerData.setFormat(formatItem);

        // In the player a command of its play, as a format picked is (see HQDialogController)
        if (playerData.isVideoOff() != isVideoOff) {
            PlaybackView player = PlaybackPresenter.instance(context).getPlayer();
            Plays.onVideoOff(!isVideoOff, Plays.VIDEO_OFF_BY_PRESET, player != null ? player.getPositionMs() : -1);
        }

        onFormatSelected.run();
    }

    /**
     * The audio format of every video. A format picked in the player is for that video only.
     */
    public static OptionCategory createAudioFormatsCategory(Context context) {
        PlayerData playerData = PlayerData.instance(context);
        FormatItem savedFormat = playerData.getSavedAudioFormat();
        FormatItem defaultFormat = playerData.getDefaultAudioFormat();
        List<OptionItem> options = new ArrayList<>();

        // Set by the player, the settings may be opened before it
        TrackSelectorUtil.setVoiceBoostMark(context.getString(R.string.audio_voice_boost));
        TrackSelectorUtil.setDrcMark(context.getString(R.string.audio_stable_volume));

        boolean isDefault = isSameAudioFormat(defaultFormat, savedFormat);
        boolean isAuto = AutoAudio.isAuto(savedFormat);
        boolean isFound = isDefault || isAuto;

        options.add(UiOptionItem.from(context.getString(R.string.audio_format_default),
                option -> playerData.setFormat(defaultFormat), isDefault));
        OptionItem auto = UiOptionItem.from(context.getString(R.string.audio_format_auto),
                option -> playerData.setFormat(FormatItem.AUDIO_AUTO_QUALITY), isAuto, FormatItem.AUDIO_AUTO_QUALITY);
        auto.setDescription(context.getString(R.string.audio_format_auto_desc));
        options.add(auto);

        for (FormatItem format : AppDataSourceManager.instance().getAudioFormats()) {
            boolean isSelected = !isFound && isSameAudioFormat(format, savedFormat);
            isFound |= isSelected;
            options.add(UiOptionItem.from(TrackSelectorUtil.buildAudioFormatName(format.getTrack().format),
                    option -> playerData.setFormat(format), isSelected));
        }

        // Saved by an older version (picked in the player) or by an error fix
        if (!isFound && savedFormat != null && savedFormat.getTrack() != null && savedFormat.getTrack().format != null) {
            options.add(2, UiOptionItem.from(TrackSelectorUtil.buildAudioFormatName(savedFormat.getTrack().format),
                    option -> playerData.setFormat(savedFormat), true));
        }

        return OptionCategory.from(AUDIO_FORMATS_ID, OptionCategory.TYPE_RADIO_LIST, context.getString(R.string.audio_formats), options);
    }

    /**
     * The codec the Automatic audio format prefers (see PlayerData#getAudioCodecOrder)
     *
     * @param isActive the order chosen is checked. Not e.g. while another format plays.
     */
    public static OptionCategory createAudioCodecOrderCategory(Context context, boolean isActive, Runnable onSet) {
        PlayerData playerData = PlayerData.instance(context);
        List<OptionItem> options = new ArrayList<>();
        int[] orders = {AutoAudio.ORDER_OPUS_AAC, AutoAudio.ORDER_AAC_OPUS};
        String[] titles = {"Opus, AAC", "AAC, Opus"};

        for (int i = 0; i < orders.length; i++) {
            int order = orders[i];
            options.add(UiOptionItem.from(titles[i], option -> {
                playerData.setAudioCodecOrder(order);
                onSet.run();
            }, isActive && playerData.getAudioCodecOrder() == order));
        }

        return OptionCategory.from(AUDIO_CODEC_ORDER_ID, OptionCategory.TYPE_RADIO_LIST, context.getString(R.string.audio_codec_order), options);
    }

    /**
     * Surround sound of the Automatic audio format, in the settings
     */
    public static OptionItem createSurroundSwitch(Context context) {
        PlayerData playerData = PlayerData.instance(context);

        return UiOptionItem.from(context.getString(R.string.audio_surround), context.getString(R.string.audio_surround_desc),
                option -> playerData.setSurroundSoundEnabled(option.isSelected()), playerData.isSurroundSoundEnabled());
    }

    /**
     * The switches of the video playing: voice boost and stable volume (one at a time, in YouTube's order), surround sound. What's shown
     * may not be what's saved (another format plays, or its channel's own, see PlayerData#setPlayingAudio), so all of it is saved once
     * one is changed.
     *
     * @param variant the one shown on (see AutoAudio)
     */
    public static List<OptionItem> createAudioSwitches(Context context, int variant, boolean isSurround, Runnable onSet) {
        OptionItem[] items = new OptionItem[3];

        for (int i = 0; i < 2; i++) {
            boolean isVoiceBoost = i == 0;
            int own = isVoiceBoost ? AutoAudio.VARIANT_VOICE_BOOST : AutoAudio.VARIANT_STABLE_VOLUME;
            int other = 1 - i;

            items[i] = UiOptionItem.from(context.getString(isVoiceBoost ? R.string.audio_voice_boost : R.string.audio_stable_volume),
                    context.getString(isVoiceBoost ? R.string.audio_voice_boost_desc : R.string.audio_stable_volume_desc),
                    option -> {
                        if (option.isSelected() && items[other].isSelected()) {
                            items[other].setSelected(false);
                            items[other].setDescription(items[other].getDescription()); // its row is shown again
                        }

                        saveAudioSwitches(context, Arrays.asList(items));
                        onSet.run();
                    }, variant == own);
        }

        items[2] = UiOptionItem.from(context.getString(R.string.audio_surround), context.getString(R.string.audio_surround_desc),
                option -> {
                    saveAudioSwitches(context, Arrays.asList(items));
                    onSet.run();
                }, isSurround);

        return Arrays.asList(items);
    }

    /**
     * All of them as they're shown, as Automatic takes over from another format: the ones saved before may differ
     *
     * @param switches of #createAudioSwitches
     */
    public static void saveAudioSwitches(Context context, List<OptionItem> switches) {
        PlayerData.instance(context).setPlayingAudio(switches.get(0).isSelected() ? AutoAudio.VARIANT_VOICE_BOOST
                : switches.get(1).isSelected() ? AutoAudio.VARIANT_STABLE_VOLUME : AutoAudio.VARIANT_NONE, switches.get(2).isSelected());
    }

    /**
     * Same itag and copy (original, DRC, voice boost), whatever the bitrate and the language
     */
    private static boolean isSameAudioFormat(FormatItem format1, FormatItem format2) {
        Format first = format1 != null && format1.getTrack() != null ? format1.getTrack().format : null;
        Format second = format2 != null && format2.getTrack() != null ? format2.getTrack().format : null;

        if (first == null || second == null) {
            return false;
        }

        return TrackSelectorUtil.isSameITag(first, second) && TrackSelectorUtil.isSameVariant(first, second)
                && Helpers.equals(TrackSelectorUtil.codecNameShort(first.codecs), TrackSelectorUtil.codecNameShort(second.codecs));
    }

    public static OptionCategory createVideoBufferCategory(Context context, Runnable onBufferSelected) {
        PlayerData playerData = PlayerData.instance(context);
        String videoBufferTitle = context.getString(R.string.video_buffer);
        List<OptionItem> optionItems = new ArrayList<>();
        optionItems.add(createVideoBufferOption(context, playerData, R.string.video_buffer_size_low, 10, PlayerData.BUFFER_LOW, onBufferSelected));
        optionItems.add(createVideoBufferOption(context, playerData, R.string.video_buffer_size_med, 30, PlayerData.BUFFER_MEDIUM, onBufferSelected));
        optionItems.add(createVideoBufferOption(context, playerData, R.string.video_buffer_size_high, 50, PlayerData.BUFFER_HIGH, onBufferSelected));
        optionItems.add(createVideoBufferOption(context, playerData, R.string.video_buffer_size_highest, 100, PlayerData.BUFFER_HIGHEST, onBufferSelected));
        return OptionCategory.from(VIDEO_BUFFER_ID, OptionCategory.TYPE_RADIO_LIST, videoBufferTitle, optionItems);
    }

    /**
     * @param sec the most it loads ahead (see ExoPlayerInitializer#createLoadControl): less when the memory for it is full
     */
    private static OptionItem createVideoBufferOption(Context context, PlayerData playerData, int titleResId, int sec, int type,
            Runnable onBufferSelected) {
        return UiOptionItem.from(
                context.getString(R.string.video_buffer_size, context.getString(titleResId),
                        context.getResources().getQuantityString(R.plurals.seconds, sec, String.valueOf(sec))),
                optionItem -> {
                    playerData.setVideoBufferType(type);
                    onBufferSelected.run();
                },
                playerData.getVideoBufferType() == type);
    }

    /**
     * The lowest quality the app lowers a video to by itself (see PlayerData#getMinVideoHeight)
     */
    public static OptionCategory createMinVideoHeightCategory(Context context) {
        PlayerData playerData = PlayerData.instance(context);
        List<OptionItem> options = new ArrayList<>();

        for (int height : PlayerData.MIN_VIDEO_HEIGHTS) {
            options.add(UiOptionItem.from(height + "p", optionItem -> playerData.setMinVideoHeight(height),
                    playerData.getMinVideoHeight() == height));
        }

        return OptionCategory.from(MIN_VIDEO_HEIGHT_ID, OptionCategory.TYPE_RADIO_LIST, context.getString(R.string.min_video_resolution),
                options);
    }

    /**
     * The codecs the Auto preset prefers (see PlayerData#getAutoCodecOrder)
     */
    public static OptionCategory createAutoCodecOrderCategory(Context context) {
        return createAutoCodecOrderCategory(context, DeviceHelpers.isAV1ResolutionSupported(144));
    }

    /**
     * Without an AV1 decoder (e.g. a Shield) Auto never picks AV1 (see TrackSelectorManager#findAutoQuality): VP9 or AVC first, the
     * AV1 one shown as VP9's
     */
    @VisibleForTesting
    static OptionCategory createAutoCodecOrderCategory(Context context, boolean isAV1Decodable) {
        PlayerData playerData = PlayerData.instance(context);
        List<OptionItem> options = new ArrayList<>();
        int[] orders = isAV1Decodable ? new int[] {AutoQuality.ORDER_AV1_VP9_AVC, AutoQuality.ORDER_VP9_AV1_AVC, AutoQuality.ORDER_AVC_FIRST}
                : new int[] {AutoQuality.ORDER_VP9_AV1_AVC, AutoQuality.ORDER_AVC_FIRST};
        String[] titles = isAV1Decodable ? new String[] {"AV1, VP9, AVC", "VP9, AV1, AVC", "AVC, VP9, AV1"}
                : new String[] {"VP9, AVC", "AVC, VP9"};
        int selected = playerData.getAutoCodecOrder();

        if (!isAV1Decodable && selected == AutoQuality.ORDER_AV1_VP9_AVC) {
            selected = AutoQuality.ORDER_VP9_AV1_AVC;
        }

        for (int i = 0; i < orders.length; i++) {
            int order = orders[i];
            options.add(UiOptionItem.from(titles[i], optionItem -> playerData.setAutoCodecOrder(order), selected == order));
        }

        return OptionCategory.from(AUTO_CODEC_ORDER_ID, OptionCategory.TYPE_RADIO_LIST, context.getString(R.string.auto_codec_order),
                options);
    }

    /**
     * The codec the Auto preset prefers for HDR videos (see PlayerData#getAutoHdrCodecOrder). For a box with a choice only (see
     * AutoQuality#hasHdrCodecChoice).
     */
    public static OptionCategory createAutoHdrCodecOrderCategory(Context context) {
        PlayerData playerData = PlayerData.instance(context);
        List<OptionItem> options = new ArrayList<>();
        int[] orders = {AutoQuality.HDR_ORDER_SAME, AutoQuality.ORDER_AV1_VP9_AVC, AutoQuality.ORDER_VP9_AV1_AVC};
        String[] titles = {context.getString(R.string.auto_hdr_codec_order_same), "AV1, VP9", "VP9, AV1"};

        for (int i = 0; i < orders.length; i++) {
            int order = orders[i];
            options.add(UiOptionItem.from(titles[i], optionItem -> playerData.setAutoHdrCodecOrder(order),
                    playerData.getAutoHdrCodecOrder() == order));
        }

        return OptionCategory.from(AUTO_HDR_CODEC_ORDER_ID, OptionCategory.TYPE_RADIO_LIST,
                context.getString(R.string.auto_hdr_codec_order), options);
    }

    /**
     * The largest the Auto preset plays (see PlayerData#getAutoMaxSize): the display's, or more for a box whose display modes stop
     * below the TV's (e.g. 1080p ones on a 4K TV)
     */
    public static OptionCategory createAutoMaxSizeCategory(Context context) {
        PlayerData playerData = PlayerData.instance(context);
        List<OptionItem> options = new ArrayList<>();
        String[] titles = {context.getString(R.string.auto_max_size_display), "4K", "1440p", "1080p"};

        for (int i = 0; i < AutoQuality.MAX_SIZES.length; i++) {
            int size = AutoQuality.MAX_SIZES[i];
            options.add(UiOptionItem.from(titles[i], optionItem -> playerData.setAutoMaxSize(size), playerData.getAutoMaxSize() == size));
        }

        return OptionCategory.from(AUTO_MAX_SIZE_ID, OptionCategory.TYPE_RADIO_LIST, context.getString(R.string.auto_max_size), options);
    }

    /**
     * Auto's settings greyed out while Auto isn't the preset chosen (see OptionItem#setRequired)
     */
    public static void requireAutoPreset(OptionCategory presets, OptionCategory... autoSettings) {
        for (OptionItem preset : presets.options) {
            if (preset.getData() == FormatItem.VIDEO_AUTO_QUALITY || preset.getData() == FormatItem.AUDIO_AUTO_QUALITY) {
                for (OptionCategory category : autoSettings) {
                    for (OptionItem option : category.options) {
                        option.setRequired(preset);
                    }
                }
                return;
            }
        }
    }

    public static OptionCategory createAudioLanguageCategory(Context context) {
        return createAudioLanguageCategory(context, () -> {});
    }

    public static OptionCategory createAudioLanguageCategory(Context context, Runnable onSetCallback) {
        PlayerData playerData = PlayerData.instance(context);
        String title = context.getString(R.string.audio_language);

        List<OptionItem> options = new ArrayList<>();

        List<String> addedCodes = new ArrayList<>();
        List<String> lastLanguages = playerData.getLastAudioLanguages();

        for (Locale locale : Locale.getAvailableLocales()) {
            String languageCode = locale.getLanguage().toLowerCase();

            if (addedCodes.contains(languageCode) || lastLanguages.contains(languageCode)) {
                continue;
            }

            options.add(UiOptionItem.from(locale.getDisplayLanguage(),
                    optionItem -> {
                        playerData.setAudioLanguage(languageCode);
                        onSetCallback.run();
                    },
                    languageCode.equals(playerData.getAudioLanguage())));
            addedCodes.add(languageCode);
        }

        // NOTE: Comparator.comparing API >= 24
        // Alphabetical order
        Collections.sort(options, (o1, o2) -> ((String) o1.getTitle()).compareTo((String) o2.getTitle()));

        int idx = 0;

        for (String languageCode : lastLanguages) {
            if (TextUtils.isEmpty(languageCode)) { // original
                continue;
            }

            Locale locale = new Locale(languageCode);

            options.add(idx++, UiOptionItem.from(locale.getDisplayLanguage(),
                    optionItem -> {
                        playerData.setAudioLanguage(languageCode);
                        onSetCallback.run();
                    },
                    languageCode.equals(playerData.getAudioLanguage())));
        }

        options.add(0, UiOptionItem.from(context.getString(R.string.original_lang),
                optionItem -> {
                    playerData.setAudioLanguage("");
                    onSetCallback.run();
                },
                "".equals(playerData.getAudioLanguage())));

        return OptionCategory.from(AUDIO_LANGUAGE_ID, OptionCategory.TYPE_RADIO_LIST, title, options);
    }

    public static OptionCategory createAudioDelayCategory(Context context) {
        return createAudioDelayCategory(context, () -> {});
    }

    public static OptionCategory createAudioDelayCategory(Context context, Runnable onSetCallback) {
        PlayerData playerData = PlayerData.instance(context);
        String title = context.getString(R.string.audio_shift);
        String dialogTitle = context.getResources().getQuantityString(R.plurals.seconds, 10, context.getString(R.string.audio_shift));

        List<OptionItem> items = new ArrayList<>();

        Runnable showDelayDialog = () -> {
            AppDialogPresenter.instance(context).closeDialog();
            int delayMs = playerData.getAudioDelayMs();
            float delaySec = delayMs / 1_000f;
            SimpleEditDialog.show(
                    context,
                    dialogTitle,
                    Helpers.toString(delaySec),
                    newValue -> {
                        Integer newDelayMs = parseAudioDelayMs(newValue);

                        if (newDelayMs == null) {
                            return false;
                        }

                        // The same value turns a delay that's off on again. Else nothing changes: the player isn't restarted for it.
                        if (newDelayMs == delayMs && playerData.isAudioDelayEnabled() == (newDelayMs != 0)) {
                            return true;
                        }

                        playerData.setAudioDelayMs(newDelayMs);
                        playerData.setAudioDelayEnabled(newDelayMs != 0);
                        onSetCallback.run();
                        return true;
                    }
            );
        };

        OptionItem enableSwitch = UiOptionItem.from(context.getString(R.string.enable), item -> {
            if (playerData.getAudioDelayMs() != 0) {
                playerData.setAudioDelayEnabled(item.isSelected());
                onSetCallback.run();
            } else if (item.isSelected()) {
                // No delay to turn on yet: it's asked for
                showDelayDialog.run();
            }
        }, playerData.isAudioDelayEnabled());

        OptionItem audioDelay = UiOptionItem.from(title, item -> showDelayDialog.run(), playerData.isAudioDelayEnabled());

        items.add(enableSwitch);
        items.add(audioDelay);

        return OptionCategory.toggleList(AUDIO_DELAY_ID, title, items);
    }

    /**
     * The audio delay typed in seconds, in ms. With a comma too: the keyboards of many languages type it as the decimal separator. Null
     * for what isn't a number, or a delay under 1 ms or over a minute (see PlayerData#isAudioDelayInRange).
     */
    @VisibleForTesting
    @Nullable
    static Integer parseAudioDelayMs(@Nullable String value) {
        String normalized = value != null ? value.trim().replace(',', '.') : null;

        if (!Helpers.isNumeric(normalized)) {
            return null;
        }

        float delaySec;

        try {
            delaySec = Helpers.parseFloat(normalized);
        } catch (NumberFormatException e) { // Digits of another script (e.g. ٠.٥), which isNumeric takes and parseFloat doesn't
            return null;
        }

        int delayMs = (int) (delaySec * 1_000);

        if (delayMs == 0 && delaySec != 0) { // lower than 1ms
            return null;
        }

        if (!PlayerData.isAudioDelayInRange(delayMs)) {
            return null;
        }

        return delayMs;
    }

    public static OptionCategory createAudioVolumeCategory(Context context) {
        return createAudioVolumeCategory(context, () -> {});
    }

    public static OptionCategory createAudioVolumeCategory(Context context, Runnable onSetCallback) {
        PlayerData playerData = PlayerData.instance(context);
        //PlayerTweaksData playerTweaksData = PlayerTweaksData.instance(context);
        String title = context.getString(R.string.player_volume);

        List<OptionItem> options = new ArrayList<>();

        for (int scalePercent : Helpers.range(0, 300, 5)) {
            float scale = scalePercent / 100f;
            options.add(UiOptionItem.from(String.format("%s%%", scalePercent),
                    optionItem -> {
                        playerData.setPlayerVolume(scale);
                        //playerTweaksData.setPlayerAutoVolumeEnabled(scalePercent == 100);

                        float limit = PlaybackRules.instance(context).getVolumeLimit();

                        if (scale > limit) {
                            MessageHelpers.showLongMessage(context, context.getString(R.string.night_mode_volume_limited, Math.round(limit * 100)));
                        } else if (scalePercent > 100) {
                            MessageHelpers.showLongMessage(context, R.string.volume_boost_warning);
                        }

                        onSetCallback.run();
                    },
                    Helpers.floatEquals(scale, playerData.getPlayerVolume())));
        }

        return OptionCategory.from(AUDIO_VOLUME_ID, OptionCategory.TYPE_RADIO_LIST, title, options);
    }

    public static OptionCategory createPitchEffectCategory(Context context) {
        String title = context.getString(R.string.pitch_effect);

        List<OptionItem> options = new ArrayList<>();

        addPitches(context, options, Helpers.range(0.025f, 0.975f, 0.025f));
        addPitches(context, options, new float[]{ 0.985f, 0.990f, 0.995f }); // Custom pitches
        addPitches(context, options, Helpers.range(1f, 2f, 0.025f));

        return OptionCategory.from(PITCH_EFFECT_ID, OptionCategory.TYPE_RADIO_LIST, title, options);
    }

    private static void addPitches(Context context, List<OptionItem> options, float[] pitchList) {
        PlayerManager playerManager = PlaybackPresenter.instance(context).getPlayer();
        PlayerData playerData = PlayerData.instance(context);

        for (float pitch : pitchList) {
            options.add(UiOptionItem.from(Helpers.toString(pitch),
                    optionItem -> {
                        playerManager.setPitch(pitch);
                        playerData.setPitch(pitch);
                    },
                    Helpers.floatEquals(pitch, playerManager.getPitch())));
        }
    }

    public static OptionCategory createSubtitleStylesCategory(Context context) {
        String subtitleStyleTitle = context.getString(R.string.subtitle_style);

        return OptionCategory.from(SUBTITLE_STYLES_ID, OptionCategory.TYPE_RADIO_LIST, subtitleStyleTitle, createSubtitleStyles(context));
    }

    public static OptionItem createSubtitleChannelOption(Context context) {
        PlayerData playerData = PlayerData.instance(context);
        return UiOptionItem.from(context.getString(R.string.subtitle_remember),
                optionItem -> playerData.setSubtitlesPerChannelEnabled(optionItem.isSelected()),
                playerData.isSubtitlesPerChannelEnabled()
        );
    }

    public static OptionItem createSentenceSubtitlesOption(Context context) {
        SentenceSubtitlesData data = SentenceSubtitlesData.instance(context);
        return UiOptionItem.from(context.getString(R.string.subtitle_sentences),
                context.getString(R.string.subtitle_sentences_desc),
                optionItem -> data.setEnabled(optionItem.isSelected()),
                data.isEnabled()
        );
    }

    /**
     * @param isShownStyled the captions shown now have colors, italics or places of their own (see StyledCaptions#isTrackStyled)
     */
    public static OptionItem createCaptionStylesOption(Context context, boolean isShownStyled) {
        CaptionStylesData data = CaptionStylesData.instance(context);
        return UiOptionItem.from(context.getString(R.string.caption_styles),
                context.getString(R.string.caption_styles_desc),
                optionItem -> data.setEnabled(optionItem.isSelected()),
                data.isEnabled(isShownStyled)
        );
    }

    public static OptionItem createMuteCensoredWordsOption(Context context) {
        CensoredWordsData data = CensoredWordsData.instance(context);
        return UiOptionItem.from(context.getString(R.string.mute_censored_words),
                context.getString(R.string.mute_censored_words_desc),
                optionItem -> data.setMuteEnabled(optionItem.isSelected()),
                data.isMuteEnabled()
        );
    }

    @TargetApi(19)
    private static List<OptionItem> createSubtitleStyles(Context context) {
        PlayerData playerData = PlayerData.instance(context);
        List<SubtitleStyle> subtitleStyles = playerData.getSubtitleStyles();
        List<OptionItem> styleOptions = new ArrayList<>();

        for (SubtitleStyle subtitleStyle : subtitleStyles) {
            styleOptions.add(UiOptionItem.from(
                    context.getString(subtitleStyle.nameResId),
                    option -> {
                        playerData.setSubtitleStyle(subtitleStyle);
                        Utils.showPlayerControls(context, false);
                    },
                    subtitleStyle.equals(playerData.getSubtitleStyle())));
        }

        return styleOptions;
    }

    public static OptionCategory createSubtitleSizeCategory(Context context) {
        PlayerData playerData = PlayerData.instance(context);
        List<OptionItem> options = new ArrayList<>();

        for (int scalePercent : Helpers.range(10, 200, 10)) {
            float scale = scalePercent / 100f;
            options.add(UiOptionItem.from(String.format("%sx", scale),
                    optionItem -> {
                        playerData.setSubtitleScale(scale);
                        Utils.showPlayerControls(context, false);
                    },
                    Helpers.floatEquals(scale, playerData.getSubtitleScale())));
        }

        return OptionCategory.from(SUBTITLE_SIZE_ID, OptionCategory.TYPE_RADIO_LIST, context.getString(R.string.subtitle_scale), options);
    }

    public static OptionCategory createSubtitlePositionCategory(Context context) {
        PlayerData playerData = PlayerData.instance(context);
        List<OptionItem> options = new ArrayList<>();

        for (float positionPercent : Helpers.range(0, 100, 2.5f)) {
            float position = positionPercent / 100f;
            options.add(UiOptionItem.from(String.format("%s%%", Helpers.formatFloat(positionPercent)),
                    optionItem -> {
                        playerData.setSubtitlePosition(position);
                        Utils.showPlayerControls(context, false);
                    },
                    Helpers.floatEquals(position, playerData.getSubtitlePosition())));
        }

        return OptionCategory.from(SUBTITLE_POSITION_ID, OptionCategory.TYPE_RADIO_LIST, context.getString(R.string.subtitle_position), options);
    }

    public static OptionCategory createVideoZoomCategory(Context context) {
        return createVideoZoomCategory(context, () -> {});
    }

    public static OptionCategory createVideoZoomCategory(Context context, Runnable onSelectZoomMode) {
        PlayerData playerData = PlayerData.instance(context);
        List<OptionItem> options = new ArrayList<>();

        for (int[] pair : new int[][] {
                {R.string.video_zoom_default, PlayerData.RESIZE_MODE_DEFAULT},
                {R.string.video_zoom_fit_width, PlayerData.RESIZE_MODE_FIT_WIDTH},
                {R.string.video_zoom_fit_height, PlayerData.RESIZE_MODE_FIT_HEIGHT},
                {R.string.video_zoom_fit_both, PlayerData.RESIZE_MODE_FIT_BOTH},
                {R.string.video_zoom_stretch, PlayerData.RESIZE_MODE_STRETCH}}) {
            options.add(UiOptionItem.from(context.getString(pair[0]),
                    optionItem -> {
                        playerData.setResizeMode(pair[1]);
                        playerData.setZoomPercents(-1);
                        onSelectZoomMode.run();
                    },
                    playerData.getResizeMode() == pair[1] && playerData.getZoomPercents() == -1));
        }

        // Zoom above 100% has centering problems with 2K-4K videos
        int[][] zoomRanges = {
            Helpers.range(50, 95, 5),  // from 50 to 95 in steps of 5
            Helpers.range(96, 100, 1), // from 96 to 100 in steps of 1
            Helpers.range(105, 300, 5) // from 105 to 300 in steps of 5
        };

        for (int[] zoomRange : zoomRanges) {
            for (int zoomPercents : zoomRange) {
                options.add(UiOptionItem.from(String.format("%s%%", zoomPercents),
                        optionItem -> {
                            playerData.setZoomPercents(zoomPercents);
                            playerData.setResizeMode(PlayerData.RESIZE_MODE_DEFAULT);
                            onSelectZoomMode.run();
                        },
                        playerData.getZoomPercents() == zoomPercents));
            }
        }

        String videoZoomTitle = context.getString(R.string.video_zoom);

        return OptionCategory.from(SUBTITLE_STYLES_ID, OptionCategory.TYPE_RADIO_LIST, videoZoomTitle, options);
    }

    public static OptionCategory createVideoAspectCategory(Context context, PlayerData playerData, Runnable onSelectAspectMode) {
        List<OptionItem> options = new ArrayList<>();

        Map<String, Float> pairs = new LinkedHashMap<>();
        pairs.put(context.getString(R.string.video_zoom_default), PlayerData.ASPECT_RATIO_DEFAULT);
        pairs.put("1:1", PlayerData.ASPECT_RATIO_1_1);
        pairs.put("4:3", PlayerData.ASPECT_RATIO_4_3);
        pairs.put("5:4", PlayerData.ASPECT_RATIO_5_4);
        pairs.put("16:9", PlayerData.ASPECT_RATIO_16_9);
        pairs.put("16:10", PlayerData.ASPECT_RATIO_16_10);
        pairs.put("21:9 (2.33:1)", PlayerData.ASPECT_RATIO_21_9);
        pairs.put("64:27 (2.37:1)", PlayerData.ASPECT_RATIO_64_27);
        pairs.put("2.21:1", PlayerData.ASPECT_RATIO_221_1);
        pairs.put("2.35:1", PlayerData.ASPECT_RATIO_235_1);
        pairs.put("2.39:1", PlayerData.ASPECT_RATIO_239_1);

        for (Entry<String, Float> entry: pairs.entrySet()) {
            options.add(UiOptionItem.from(entry.getKey(),
                    optionItem -> {
                        playerData.setAspectRatio(entry.getValue());
                        onSelectAspectMode.run();
                    }, Helpers.floatEquals(playerData.getAspectRatio(), entry.getValue())));
        }

        String videoZoomTitle = context.getString(R.string.video_aspect);

        return OptionCategory.from(SUBTITLE_STYLES_ID, OptionCategory.TYPE_RADIO_LIST, videoZoomTitle, options);
    }

    public static OptionCategory createVideoRotateCategory(Context context, PlayerData playerData, Runnable onRotate) {
        List<OptionItem> options = new ArrayList<>();

        for (int angle : new int[] {0, 90, 180, 270}) {
            options.add(UiOptionItem.from(String.valueOf(angle),
                    optionItem -> {
                        playerData.setRotationAngle(angle);
                        onRotate.run();
                    }, playerData.getRotationAngle() == angle));
        }

        String videoRotateTitle = context.getString(R.string.video_rotate);

        return OptionCategory.from(SUBTITLE_STYLES_ID, OptionCategory.TYPE_RADIO_LIST, videoRotateTitle, options);
    }

    public static OptionCategory createPlayerScreenOffDimmingCategory(Context context, Runnable onApply) {
        PlayerTweaksData playerTweaksData = PlayerTweaksData.instance(context);
        List<OptionItem> options = new ArrayList<>();

        for (int dimPercents : Helpers.range(10, 100, 10)) {
            options.add(UiOptionItem.from(dimPercents + "%",
                    optionItem -> {
                        playerTweaksData.setScreenOffDimmingPercents(dimPercents);
                        if (onApply != null) {
                            onApply.run();
                        }
                    },
                    playerTweaksData.getScreenOffDimmingPercents() == dimPercents));
        }

        String title = context.getString(R.string.screen_dimming_amount);

        return OptionCategory.from(PLAYER_SCREEN_DIMMING_ID, OptionCategory.TYPE_RADIO_LIST, title, options);
    }

    @SuppressLint("StringFormatMatches")
    public static OptionCategory createPlayerScreenOffTimeoutCategory(Context context, Runnable onApply) {
        PlayerTweaksData playerTweaksData = PlayerTweaksData.instance(context);
        List<OptionItem> options = new ArrayList<>();

        for (int timeoutSec : Helpers.range(0, 10, 1)) {
            options.add(UiOptionItem.from(timeoutSec == 0 ? context.getString(R.string.option_never) : context.getString(R.string.ui_hide_timeout_sec, timeoutSec),
                    optionItem -> {
                        playerTweaksData.setScreenOffTimeoutSec(timeoutSec);
                        if (onApply != null) {
                            onApply.run();
                        }
                    },
                    playerTweaksData.getScreenOffTimeoutSec() == timeoutSec));
        }

        for (int min : Helpers.range(30, 180, 30)) {
            int timeoutSec = min * 60;
            options.add(UiOptionItem.from(
                    context.getString(R.string.screen_dimming_timeout_min, min),
                    option -> {
                        playerTweaksData.setScreenOffTimeoutSec(timeoutSec);
                        if (onApply != null) {
                            onApply.run();
                        }
                    },
                    playerTweaksData.getScreenOffTimeoutSec() == timeoutSec));
        }

        String title = context.getString(R.string.screen_dimming_timeout);

        return OptionCategory.from(PLAYER_SCREEN_TIMEOUT_ID, OptionCategory.TYPE_RADIO_LIST, title, options);
    }

    public static OptionItem createExcludeFromContentBlockButton(
            Context context,  Video video, MediaServiceManager serviceManager, Runnable onClose) {
        return UiOptionItem.from(
                context.getString(
                        SponsorBlockData.instance(context).isChannelExcluded(video.channelId) ?
                                R.string.content_block_stop_excluding_channel :
                                R.string.content_block_exclude_channel),
                optionItem -> {
                    if (video.hasChannel()) {
                        SponsorBlockData.instance(context).toggleExcludeChannel(video.channelId);
                        if (onClose != null) {
                            onClose.run();
                        }
                    } else {
                        MessageHelpers.showMessage(context, R.string.wait_data_loading);

                        serviceManager.loadMetadata(
                                video,
                                metadata -> {
                                    video.sync(metadata);
                                    SponsorBlockData.instance(context).excludeChannel(video.channelId);
                                    if (onClose != null) {
                                        onClose.run();
                                    }
                                }
                        );
                    }
                });
    }

    public static OptionCategory createSpeedListCategory(Context context, PlayerManager playbackController) {
        PlayerData playerData = PlayerData.instance(context);
        List<OptionItem> items = new ArrayList<>();

        PlayerTweaksData data = PlayerTweaksData.instance(context);
        for (float speed : data.isLongSpeedListEnabled() ? Utils.SPEED_LIST_LONG :
                data.isExtraLongSpeedListEnabled() ? Utils.SPEED_LIST_EXTRA_LONG : Utils.SPEED_LIST_SHORT) {
            items.add(UiOptionItem.from(
                    String.valueOf(speed),
                    optionItem -> {
                        if (playbackController != null) {
                            //playerData.setSpeed(playbackController.getVideo().channelId, speed);
                            playbackController.setSpeed(speed);
                        } else {
                            playerData.setSpeed(speed);
                        }
                    },
                    (playbackController != null ? playbackController.getSpeed() : playerData.getSpeed()) == speed));
        }

        return OptionCategory.from(PLAYER_SPEED_LIST_ID, OptionCategory.TYPE_RADIO_LIST, context.getString(R.string.video_speed), items);
    }

    public static OptionCategory createRememberSpeedCategory(Context context) {
        PlayerData playerData = PlayerData.instance(context);
        List<OptionItem> options = new ArrayList<>();

        options.add(UiOptionItem.from(context.getString(R.string.player_remember_speed_none),
                optionItem -> {
                    playerData.setAllSpeedEnabled(false);
                    playerData.setSpeedPerVideoEnabled(false);
                    playerData.setSpeedPerChannelEnabled(false);
                },
                !playerData.isAllSpeedEnabled() && !playerData.isSpeedPerVideoEnabled()));

        options.add(UiOptionItem.from(context.getString(R.string.player_remember_speed_all),
                optionItem -> playerData.setAllSpeedEnabled(true),
                playerData.isAllSpeedEnabled()));

        options.add(UiOptionItem.from(context.getString(R.string.player_remember_speed_each),
                optionItem -> playerData.setSpeedPerVideoEnabled(true),
                playerData.isSpeedPerVideoEnabled()));

        options.add(UiOptionItem.from(context.getString(R.string.player_speed_per_channel),
                option -> playerData.setSpeedPerChannelEnabled(option.isSelected()),
                playerData.isSpeedPerChannelEnabled()));

        String title = context.getString(R.string.player_remember_speed);

        return OptionCategory.from(PLAYER_REMEMBER_SPEED_ID, OptionCategory.TYPE_RADIO_LIST, title, options);
    }

    public static OptionCategory createSpeedMiscCategory(Context context) {
        PlayerTweaksData playerTweaksData = PlayerTweaksData.instance(context);
        List<OptionItem> options = new ArrayList<>();

        options.add(UiOptionItem.from(context.getString(R.string.player_long_speed_list),
                option -> playerTweaksData.setLongSpeedListEnabled(option.isSelected()),
                playerTweaksData.isLongSpeedListEnabled()));

        options.add(UiOptionItem.from(context.getString(R.string.player_extra_long_speed_list),
                option -> playerTweaksData.setExtraLongSpeedListEnabled(option.isSelected()),
                playerTweaksData.isExtraLongSpeedListEnabled()));

        String title = context.getString(R.string.player_other);

        return OptionCategory.toggleList(PLAYER_SPEED_MISC_ID, title, options);
    }

    public static OptionCategory createPlaybackModeCategory(Context context) {
        return createPlaybackModeCategory(context, null, () -> {});
    }

    /**
     * @param video the mode of a music video is its own with Music autoplay on (see MusicAutoplayManager), null for the other videos
     */
    public static OptionCategory createPlaybackModeCategory(Context context, Video video, Runnable onModeSelected) {
        int playbackMode = MusicAutoplayManager.getPlaybackMode(context, video);
        List<OptionItem> options = new ArrayList<>();

        for (int[] pair : new int[][] {
                {R.string.repeat_mode_all, PlayerConstants.PLAYBACK_MODE_ALL},
                {R.string.repeat_mode_one, PlayerConstants.PLAYBACK_MODE_ONE},
                {R.string.repeat_mode_shuffle, PlayerConstants.PLAYBACK_MODE_SHUFFLE},
                {R.string.repeat_mode_pause_alt, PlayerConstants.PLAYBACK_MODE_LIST},
                {R.string.repeat_mode_reverse_list, PlayerConstants.PLAYBACK_MODE_REVERSE_LIST},
                {R.string.repeat_mode_pause, PlayerConstants.PLAYBACK_MODE_PAUSE},
                {R.string.repeat_mode_none, PlayerConstants.PLAYBACK_MODE_CLOSE}
        }) {
            options.add(UiOptionItem.from(context.getString(pair[0]),
                    optionItem -> {
                        MusicAutoplayManager.setPlaybackMode(context, video, pair[1]);
                        onModeSelected.run();
                    },
                    playbackMode == pair[1]
            ));
        }

        return OptionCategory.from(
                PLAYER_REPEAT_ID,
                OptionCategory.TYPE_RADIO_LIST,
                context.getString(MusicAutoplayManager.isMusicVideo(context, video) ? R.string.music_playback_mode : R.string.action_repeat_mode),
                options
        );
    }

    /**
     * The YouTube client's name, as the clients' order shows it: the ones that are signed in (TV, TV_SAMSUNG and TV_DOWNGRADED) say so,
     * and the VR clients with their own sign-in (see MediaServiceData#isSignedInClient)
     *
     * @param client e.g. TV, one of the order's (see MediaServiceData#getClientOrder)
     */
    public static String getClientTitle(Context context, String client) {
        if (AppClient.valueOf(client).isAuthSupported()) {
            return context.getString(R.string.client_signed_in, client);
        }

        return MediaServiceData.instance().isSignedInClient(client) ? context.getString(R.string.vr_signed_in, client) : client;
    }

    /**
     * The user's pick of the engine, a command of the video playing (see PlayerCommands#onEngine)
     */
    private static void onEnginePicked(Context context, int dataSource) {
        PlaybackView player = PlaybackPresenter.instance(context).getPlayer();
        PlayerCommands.onEngine(Utils.getNetworkEngineId(dataSource), PlayerCommands.SOURCE_APP,
                player != null ? player.getPositionMs() : -1);
    }

    /**
     * Each choice names the engines used with it, and what for (see getNetworkEngineTitle). They were named alone, as if the one picked
     * was for everything. The note says what the uses are.
     */
    public static OptionCategory createNetworkEngineCategory(Context context, Runnable onModeSelected) {
        PlayerTweaksData playerTweaksData = PlayerTweaksData.instance(context);
        // Not the one picked while something needs OkHttp: that's the one used then, and shown
        int dataSource = Utils.getPlayerDataSource(context);
        List<OptionItem> options = new ArrayList<>();

        options.add(UiOptionItem.from(getNetworkEngineTitle(context, context.getString(R.string.default_lang)),
                context.getString(R.string.default_stack_desc),
                option -> {
                    playerTweaksData.setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_DEFAULT);
                    onEnginePicked(context, PlayerTweaksData.PLAYER_DATA_SOURCE_DEFAULT);
                    onModeSelected.run();
                },
                dataSource == PlayerTweaksData.PLAYER_DATA_SOURCE_DEFAULT));

        options.add(UiOptionItem.from(getNetworkEngineTitle(context, CRONET),
                context.getString(R.string.cronet_desc),
                option -> {
                    playerTweaksData.setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_CRONET);
                    onEnginePicked(context, PlayerTweaksData.PLAYER_DATA_SOURCE_CRONET);
                    onModeSelected.run();
                },
                dataSource == PlayerTweaksData.PLAYER_DATA_SOURCE_CRONET));

        options.add(UiOptionItem.from(getNetworkEngineTitle(context, OKHTTP),
                context.getString(R.string.okhttp_desc),
                option -> {
                    playerTweaksData.setPlayerDataSource(PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP);
                    onEnginePicked(context, PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP);
                    onModeSelected.run();
                },
                dataSource == PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP));

        // Something needs OkHttp: nothing's left to pick till it's off (see OptionCategory#isLocked), and the note says where it is. It
        // switched the engine unseen (SmartTube #6693).
        String lock = getNetworkEngineLock(context);

        if (lock != null) {
            for (OptionItem option : options) {
                option.setEnabled(false);
            }
        }

        OptionItem usesNote = UiOptionItem.from(context.getString(R.string.network_engine_note, context.getString(R.string.default_lang)));
        usesNote.setNote(true);
        options.add(usesNote);

        if (lock != null) {
            OptionItem note = UiOptionItem.from(lock);
            note.setNote(true);
            options.add(note);
        }

        return OptionCategory.from(
                PLAYER_ENGINE_ID,
                OptionCategory.TYPE_RADIO_LIST,
                context.getString(R.string.player_network_stack),
                options
        );
    }

    /**
     * The engines used while one is picked, each with what for, e.g. "Cronet (videos) / OkHttp (browsing) / Default (thumbnails)": the
     * videos go over the one picked (see ExoMediaSourceFactory#getDataSource), the app's own requests over OkHttp, and the thumbnails over
     * the device's own, or over OkHttp once IPv6 failed its test (see Ipv6AwareUrlLoader)
     */
    private static String getNetworkEngineTitle(Context context, String picked) {
        Map<String, String> uses = new LinkedHashMap<>();
        addNetworkUse(uses, picked, context.getString(R.string.network_use_videos));
        addNetworkUse(uses, OKHTTP, context.getString(R.string.network_use_browsing));
        addNetworkUse(uses, OkHttpManager.isIpv6Disabled() ? OKHTTP : context.getString(R.string.default_lang),
                context.getString(R.string.network_use_thumbnails));

        List<String> engines = new ArrayList<>();

        for (Entry<String, String> engine : uses.entrySet()) {
            engines.add(String.format("%s (%s)", engine.getKey(), engine.getValue()));
        }

        return TextUtils.join(" / ", engines);
    }

    private static void addNetworkUse(Map<String, String> uses, String engine, String use) {
        String others = uses.get(engine);
        uses.put(engine, others != null ? others + ", " + use : use);
    }

    /**
     * The same as a row, for the end of the list the greyed-out Network engine is in. Null while the engine can be changed.
     */
    @Nullable
    public static OptionItem createNetworkEngineLockNote(Context context) {
        String lock = getNetworkEngineLock(context);

        if (lock == null) {
            return null;
        }

        OptionItem note = UiOptionItem.from(lock, option -> {});
        note.setNote(true);

        return note;
    }

    /**
     * What needs the player's engine to be OkHttp (see Utils#getPlayerDataSource), told as what to change and where to unlock the engine.
     * The first of them: the next one is told once it's off. Null for none.
     */
    @Nullable
    public static String getNetworkEngineLock(Context context) {
        String engine = context.getString(R.string.player_network_stack);

        // Only OkHttp can leave IPv6 out: kept once it's picked. Another engine picked stays the one used, and any can be picked (see
        // ExoMediaSourceFactory#getDataSource). Off, the test's answer is forgotten too (see GlobalPreferences#setIpv6TestEnabled).
        if (OkHttpManager.isIpv6Disabled()
                && PlayerTweaksData.instance(context).getPlayerDataSource() == PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP) {
            return context.getString(R.string.setting_needs_other_off, context.getString(R.string.ipv6_test),
                    settingsPath(context, R.string.settings_system, R.string.settings_network), engine);
        }

        // A proxy with a login works over OkHttp only
        if (GeneralData.instance(context).isProxyEnabled()) {
            return context.getString(R.string.setting_needs_other_off, context.getString(R.string.enable_web_proxy),
                    settingsPath(context, R.string.settings_system, R.string.settings_network), engine);
        }

        // A DNS of the app's own too. Not the system's with IPv4 first, the default: the engine was greyed out for everyone.
        if (PlayerTweaksData.isPublicDns(PlayerTweaksData.instance(context).getPreferredDnsType())) {
            return context.getString(R.string.setting_needs_other_picked, context.getString(R.string.dns_system),
                    settingsPath(context, R.string.settings_system, R.string.settings_network, R.string.settings_dns, R.string.dns_server),
                    engine);
        }

        return null;
    }

    /**
     * An item greyed out while another setting is on, that it can't be on with, and a note at the end of its list that says which to
     * turn off, and where (see R.string.setting_needs_other_off). They used to turn each other off unseen, the other often in another
     * panel (SmartTube #6693). A panel is built as it's opened: the other's state is read then. The note is last in the list: the rows
     * above stay where they are (as FilteringSettingsPresenter#appendCategoriesKeyNote). Checked, the item stays enabled, to be turned
     * off: both on, from before they were kept apart.
     *
     * @param otherPath where the other is (see settingsPath)
     * @param options the item's list, the note is added to its end
     */
    public static void lockWhileOtherIsOn(Context context, OptionItem item, boolean isOtherOn, CharSequence otherTitle, CharSequence otherPath,
                                          List<OptionItem> options) {
        if (!isOtherOn || item.isSelected()) {
            return;
        }

        item.setEnabled(false);
        OptionItem note = UiOptionItem.from(context.getString(R.string.setting_needs_other_off, otherTitle, otherPath, item.getTitle()));
        note.setNote(true);
        options.add(note);
    }

    /**
     * Where a setting is, from the settings' first page: its section, card... "Player > General > Fix options"
     */
    public static String settingsPath(Context context, int... titleIds) {
        StringBuilder path = new StringBuilder();

        for (int titleId : titleIds) {
            if (path.length() > 0) {
                path.append(" > ");
            }

            path.append(context.getString(titleId));
        }

        return path.toString();
    }

    public static OptionCategory createIgnoreShortSegmentsCategory(Context context) {
        return createIgnoreShortSegmentsCategory(context, () -> {});
    }

    public static OptionCategory createIgnoreShortSegmentsCategory(Context context, Runnable onSetCallback) {
        SponsorBlockData sponsorBlockData = SponsorBlockData.instance(context);
        String title = context.getString(R.string.ignore_short_segments);

        List<OptionItem> options = new ArrayList<>();

        for (int durationMs : Helpers.range(0, 20_000, 500)) {
            float sec = durationMs / 1_000f;
            options.add(UiOptionItem.from(
                    durationMs == 0 ? context.getString(R.string.option_disabled)
                            : context.getResources().getQuantityString(R.plurals.seconds, (int) sec, Helpers.toString(sec)),
                    optionItem -> {
                        sponsorBlockData.setIgnoredDurationMs(durationMs);
                        onSetCallback.run();
                    },
                    durationMs == sponsorBlockData.getIgnoredDurationMs()));
        }

        return OptionCategory.from(IGNORE_DURATION_ID, OptionCategory.TYPE_RADIO_LIST, title, options);
    }

    /**
     * Counts from the last key press. The one-time one: see PlaybackRulesDialogs#createOneTimeSleepTimerCategory
     */
    public static OptionCategory createSleepTimerCategory(Context context) {
        PlayerData playerData = PlayerData.instance(context);
        String title = context.getString(R.string.sleep_timer_no_keys);
        // One of the half hours that were choices too, saved before, stays one
        TreeSet<Float> choices = new TreeSet<>(Arrays.asList(0f, 1f, 2f, 3f, 4f, 6f, 8f));
        choices.add(playerData.getSleepTimerHours());

        List<OptionItem> options = new ArrayList<>();

        for (float sleepHours : choices) {
            options.add(UiOptionItem.from(
                    sleepHours == 0 ? context.getString(R.string.option_disabled)
                            : context.getResources().getQuantityString(R.plurals.hours, (int) sleepHours, Helpers.toString(sleepHours)),
                    option -> playerData.setSleepTimerHours(sleepHours),
                    Helpers.floatEquals(playerData.getSleepTimerHours(), sleepHours)));
        }

        return OptionCategory.from(SLEEP_TIMER_ID, OptionCategory.TYPE_RADIO_LIST, title, options);
    }

    public static OptionItem createSubscriptionsBackupButton(Context context) {
        AppDialogPresenter dialogPresenter = AppDialogPresenter.instance(context);
        List<OptionItem> options = new ArrayList<>();

        // Import from the file
        String filePickerTitle = context.getString(R.string.import_subscriptions_group) + " (GrayJay/PocketTube/NewPipe)";
        OptionItem item = UiOptionItem.from(filePickerTitle, optionItem -> {
            dialogPresenter.closeDialog();

            if (!(context instanceof MotherActivity)) {
                return;
            }

            MotherActivity activity = (MotherActivity) context;

            // Before 11 the storage permission is enough. Since 13 it can't be granted, and since 11 a file of another app (e.g. a
            // .json downloaded or copied from another device) isn't listed without All files access, as for the playlists' import
            // (see PlaylistsBackupPresenter#importPlaylists): the picker opened on an empty folder, or not at all.
            if (Build.VERSION.SDK_INT < 30) {
                if (PermissionHelpers.hasStoragePermissions(activity)) {
                    runFilePicker(activity, filePickerTitle);
                } else {
                    activity.addOnPermissions((requestCode, permissions, grantResults) -> {
                        if (requestCode == PermissionHelpers.REQUEST_EXTERNAL_STORAGE) {
                            if (grantResults.length >= 1 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                                runFilePicker(activity, filePickerTitle);
                            }
                        }
                    });
                    PermissionHelpers.verifyStoragePermissions(activity);
                }
                return;
            }

            BackupAndRestoreHelper helper = new BackupAndRestoreHelper(activity);

            // Posted: a result listener added while the result is handed out is dropped (see MotherActivity.onActivityResult)
            if (helper.hasAllFilesAccess() || !helper.requestAllFilesAccess(() -> Utils.post(() -> runFilePicker(activity, filePickerTitle)))) {
                runFilePicker(activity, filePickerTitle);
            }
        });

        return item;
    }

    /**
     * The picked file is imported. Its result listener is added here, not before asking for All files access: the result of that
     * page is handed out first, and the listeners are dropped with it (see MotherActivity.onActivityResult).
     */
    private static void runFilePicker(MotherActivity activity, String title) {
        File filesDir = FileUtils.getFile(activity, null);

        if (filesDir == null) {
            Log.e(TAG, "Storage device is unavailable");
            return;
        }

        ChannelGroupServiceWrapper service = ChannelGroupServiceWrapper.instance(activity);

        activity.addOnResult((requestCode, resultCode, data) -> {
            String filePath = data != null ? data.getStringExtra(FilePickerActivity.RESULT_FILE_PATH) : null;

            if (FILE_PICKER_REQUEST_CODE == requestCode && resultCode == Activity.RESULT_OK && filePath != null) {
                RxHelper.execute(service.importGroupsObserve(new File(filePath)), result -> pinGroups(activity, result),
                        error -> MessageHelpers.showLongMessage(activity, ErrorMessages.isEmptyResult(error) ?
                                // None of the importers read it: not a GrayJay, PocketTube or NewPipe export
                                activity.getString(R.string.nothing_found) : ErrorMessages.describe(error)));
            }
        });

        new MaterialFilePicker()
                .withActivity(activity)
                .withTitle(title)
                .withRootPath(filesDir.getAbsolutePath())
                .start(FILE_PICKER_REQUEST_CODE);
    }

    private static void pinGroups(Context context, @NonNull List<ItemGroup> newGroups) {
        if (newGroups.isEmpty()) {
            // Already added to Subscriptions section
            MessageHelpers.showMessage(context, context.getString(R.string.msg_done));
            return;
        }

        for (ItemGroup group : newGroups) {
            BrowsePresenter.instance(context).pinItem(Video.from(group));
        }
        MessageHelpers.showMessage(context, context.getString(R.string.pinned_to_sidebar));
    }

    public static void showConfirmationDialog(Context context, String title, Runnable onConfirm) {
        showConfirmationDialog(context, title, onConfirm, () -> {});
    }

    public static void showConfirmationDialog(Context context, String title, Runnable onConfirm, Runnable onCancel) {
        AppDialogPresenter settingsPresenter = AppDialogPresenter.instance(context);

        List<OptionItem> options = new ArrayList<>();

        options.add(UiOptionItem.from(context.getString(R.string.cancel_dialog),
                option -> {
                    settingsPresenter.goBack();
                    onCancel.run();
                }));

        options.add(UiOptionItem.from(context.getString(R.string.btn_confirm),
                option -> {
                    settingsPresenter.goBack();
                    onConfirm.run();
                }));

        settingsPresenter.appendStringsCategory(title, options);

        settingsPresenter.showDialog(title);
    }

    public static void appendSeekIntervalDialogItems(Context context, SettingsRows dialogPresenter, PlayerData playerData, boolean closeOnSelect) {
        List<OptionItem> options = new ArrayList<>();

        for (int intervalMs : new int[] {1_000, 2_000, 3_000, 5_000, 7_000, 10_000, 15_000, 20_000, 30_000, 60_000}) {
            options.add(UiOptionItem.from(context.getString(R.string.seek_interval_sec, Helpers.toString(intervalMs / 1_000f)),
                    optionItem -> {
                        playerData.setSeekIncrementMs(intervalMs);
                        if (playerData.getSeekPreviewMode() == PlayerData.SEEK_PREVIEW_CAROUSEL_SLOW) {
                            Utils.showNotCompatibleMessage(context, R.string.player_seek_preview_carousel_slow);
                        }
                        if (closeOnSelect) {
                            AppDialogPresenter.instance(context).closeDialog();
                        }
                    },
                    intervalMs == playerData.getSeekIncrementMs()));
        }

        dialogPresenter.appendRadioCategory(context.getString(R.string.seek_interval), options);
    }

    public static void showAddToPlaylistDialog(Context context, Video video, VideoMenuCallback callback) {
        if (video == null) {
            return;
        }

        MediaItemService itemManager = YouTubeMediaItemService.instance();

        Disposable playlistsInfoAction = itemManager.getPlaylistsInfoObserve(video.videoId)
                .subscribe(
                        videoPlaylistInfos -> showAddToPlaylistDialog(context, video, callback, videoPlaylistInfos, null),
                        error -> {
                            // Fallback to something on error
                            Log.e(TAG, "Get playlists error: %s", error.getMessage());
                            MessageHelpers.showMessage(context, R.string.section_is_empty);
                        }
                );
    }

    public static void showAddToPlaylistDialog(Context context, Video video, VideoMenuCallback callback, List<PlaylistInfo> playlistInfos, Runnable onFinish) {
        // The player might have no video yet (see PlayerUIController)
        if (video == null) {
            return;
        }

        if (playlistInfos == null) {
            MessageHelpers.showMessage(context, R.string.msg_signed_users_only);
            return;
        }

        AppDialogPresenter dialogPresenter = AppDialogPresenter.instance(context);

        appendPlaylistDialogContent(context, video, callback, dialogPresenter, playlistInfos);
        dialogPresenter.showDialog(context.getString(R.string.dialog_add_to_playlist), onFinish);
    }

    private static void appendPlaylistDialogContent(
            Context context, Video video, VideoMenuCallback callback, AppDialogPresenter dialogPresenter, List<PlaylistInfo> playlistInfos) {
        dialogPresenter.appendCheckedCategory(context.getString(R.string.dialog_add_to_playlist),
                createPlaylistOptions(context, video, callback, playlistInfos));
    }

    /**
     * The playlists of Add/Remove from playlist, Watch later on top
     */
    @VisibleForTesting
    static List<OptionItem> createPlaylistOptions(Context context, Video video, VideoMenuCallback callback, List<PlaylistInfo> playlistInfos) {
        List<OptionItem> options = new ArrayList<>();
        // YouTube never marks Watch later as selected
        boolean isInWatchLater = WatchLaterManager.instance(context).isInWatchLater(video.videoId);
        YouTubeMediaItemService itemService = YouTubeMediaItemService.instance();
        OptionItem watchLater = null;

        // As YouTube gives them, the latest edited first, or by title, so that they don't move around (Sort options). A new list:
        // the player keeps the one given for the next time (see PlayerUIController).
        if (MainUIData.instance(context).getAddToPlaylistSorting() == MainUIData.ADD_TO_PLAYLIST_SORTING_NAME) {
            playlistInfos = itemService.sortPlaylistsByTitle(playlistInfos);
        }

        for (PlaylistInfo playlistInfo : playlistInfos) {
            boolean isWatchLater = WatchLaterManager.WATCH_LATER_PLAYLIST_ID.equals(playlistInfo.getPlaylistId());
            boolean isSelected = isInPlaylist(itemService, video, playlistInfo, isInWatchLater);

            OptionItem option = UiOptionItem.from(
                    playlistInfo.getTitle(),
                    // Apart from one on YouTube of the same title: they're separate playlists
                    itemService.isKeptOnDevice(playlistInfo) ? context.getString(R.string.on_this_device) : null,
                    (item) -> {
                        addRemoveFromPlaylist(context, video, callback, playlistInfo, item.isSelected());
                        GeneralData.instance(context).setLastPlaylistId(playlistInfo.getPlaylistId());
                        GeneralData.instance(context).setLastPlaylistTitle(playlistInfo.getTitle());
                    },
                    isSelected);

            if (isWatchLater && watchLater == null) {
                watchLater = option;
            } else {
                options.add(option);
            }
        }

        // Watch later on top, set apart from the other playlists (see PlaylistOrder)
        if (watchLater != null) {
            if (!options.isEmpty()) {
                OptionItem separator = UiOptionItem.from("");
                separator.setSeparator(true);
                options.add(0, separator);
            }

            options.add(0, watchLater);
        }

        return options;
    }

    /**
     * The video is in one of the playlists, as Add/Remove from playlist shows them checked (see isInPlaylist): the player's button
     * shows the same
     */
    public static boolean isInAnyPlaylist(Context context, Video video, @Nullable List<PlaylistInfo> playlistInfos) {
        if (video == null || playlistInfos == null) {
            return false;
        }

        boolean isInWatchLater = WatchLaterManager.instance(context).isInWatchLater(video.videoId);
        YouTubeMediaItemService itemService = YouTubeMediaItemService.instance();

        for (PlaylistInfo playlistInfo : playlistInfos) {
            if (isInPlaylist(itemService, video, playlistInfo, isInWatchLater)) {
                return true;
            }
        }

        return false;
    }

    /**
     * Checked in Add/Remove from playlist. An edit made in the app comes first: YouTube tells about it late, and the video keeps the
     * playlist it's opened from until it's taken out of it. YouTube never marks Watch later as selected.
     *
     * @param isInWatchLater the video is in Watch later (see WatchLaterManager.isInWatchLater)
     */
    private static boolean isInPlaylist(YouTubeMediaItemService itemService, Video video, PlaylistInfo playlistInfo, boolean isInWatchLater) {
        Boolean recentEdit = itemService.getRecentPlaylistEdit(playlistInfo.getPlaylistId(), video.videoId);

        if (recentEdit != null) {
            return recentEdit;
        }

        return playlistInfo.isSelected() || Helpers.equals(playlistInfo.getPlaylistId(), video.playlistId)
                || (isInWatchLater && WatchLaterManager.WATCH_LATER_PLAYLIST_ID.equals(playlistInfo.getPlaylistId()));
    }

    private static void addRemoveFromPlaylist(Context context, Video video, VideoMenuCallback callback, PlaylistInfo playlistInfo, boolean add) {
        if (video == null) {
            return;
        }

        String playlistId = playlistInfo.getPlaylistId();
        // The player keeps the list for the next time
        setSelected(playlistInfo, add);

        Observable<Void> editObserve;
        MediaItemService itemManager = YouTubeMediaItemService.instance();

        if (add) {
            MediaItem mediaItem = video.mediaItem != null ? video.mediaItem : SimpleMediaItem.from(video);
            editObserve = itemManager.addToPlaylistObserve(playlistId, mediaItem);
        } else {
            // Check that the current video belongs to the right section
            if (callback != null && Helpers.equals(video.playlistId, playlistId)) {
                callback.onItemAction(video, VideoMenuCallback.ACTION_REMOVE_FROM_PLAYLIST);
            }
            editObserve = itemManager.removeFromPlaylistObserve(playlistId, video.videoId);
        }

        // Handle error: Maximum playlist size exceeded (> 5000 items)
        RxHelper.execute(editObserve, error -> {
                    setSelected(playlistInfo, !add);
                    MessageHelpers.showLongMessage(context, ErrorMessages.describe(error));
                },
                () -> {
                    WatchLaterManager.onPlaylistEdited(context, playlistId, video, add);
                    PlaylistOrderKeeper.onPlaylistEdited(context, playlistId, add);
                });
    }

    private static void setSelected(PlaylistInfo playlistInfo, boolean isSelected) {
        if (playlistInfo instanceof YouTubePlaylistInfo) {
            ((YouTubePlaylistInfo) playlistInfo).setSelected(isSelected);
        }
    }

    public static void showPlaylistOrderDialog(Context context, Video video, Runnable onClose) {
        if (video == null) {
            return;
        }

        if (video.hasPlaylist()) {
            showPlaylistOrderDialog(context, video.playlistId, onClose);
        } else if (video.belongsToUserPlaylists()) {
            MediaServiceManager.instance().loadChannelUploads(video, group -> {
                if (group.getMediaItems() == null || group.getMediaItems().isEmpty()) {
                    return;
                }

                MediaItem first = group.getMediaItems().get(0);
                String playlistId = first.getPlaylistId();

                showPlaylistOrderDialog(context, playlistId, onClose);
            });
        }
    }

    public static void showPlaylistOrderDialog(Context context, String playlistId, Runnable onClose) {
        AppDialogPresenter dialogPresenter = AppDialogPresenter.instance(context);

        GeneralData generalData = GeneralData.instance(context);

        List<OptionItem> options = new ArrayList<>();

        for (int[] pair : new int[][] {
                {R.string.playlist_order_added_date_newer_first, MediaItemService.PLAYLIST_ORDER_ADDED_DATE_NEWER_FIRST},
                {R.string.playlist_order_added_date_older_first, MediaItemService.PLAYLIST_ORDER_ADDED_DATE_OLDER_FIRST},
                {R.string.playlist_order_popularity, MediaItemService.PLAYLIST_ORDER_POPULARITY},
                {R.string.playlist_order_published_date_newer_first, MediaItemService.PLAYLIST_ORDER_PUBLISHED_DATE_NEWER_FIRST},
                {R.string.playlist_order_published_date_older_first, MediaItemService.PLAYLIST_ORDER_PUBLISHED_DATE_OLDER_FIRST}
        }) {
            options.add(UiOptionItem.from(context.getString(pair[0]), optionItem -> {
                if (optionItem.isSelected()) {
                    RxHelper.execute(
                            YouTubeMediaItemService.instance().setPlaylistOrderObserve(playlistId, pair[1]),
                            (error) -> MessageHelpers.showMessage(context, R.string.owned_playlist_warning),
                            () -> {
                                generalData.setPlaylistOrder(playlistId, pair[1]);
                                ViewManager.instance(context).refreshCurrentView();
                                if (onClose != null) {
                                    dialogPresenter.closeDialog();
                                    onClose.run();
                                }
                                MessageHelpers.showMessage(context, R.string.msg_done);
                            }
                    );
                }
            }, generalData.getPlaylistOrder(playlistId) == pair[1]));
        }

        dialogPresenter.appendRadioCategory(context.getString(R.string.playlist_order), options);

        dialogPresenter.showDialog(context.getString(R.string.playlist_order));
    }

    public interface OnVideoClick {
        void onClick(Video item);
    }

    public static void showPlaybackQueueDialog(Context context, OnVideoClick onClick) {
        String playbackQueueCategoryTitle = context.getString(R.string.playback_queue_category_title);

        AppDialogPresenter settingsPresenter = AppDialogPresenter.instance(context);

        List<OptionItem> options = new ArrayList<>();

        Playlist playlist = Playlist.instance();

        for (Video video : playlist.getAll()) {
            String title = video.getTitle();
            String author = video.getAuthor();
            //options.add(0, UiOptionItem.from( // Add to start (recent videos on top)
            options.add(UiOptionItem.from( // Add to end (like on mobile client)
                    String.format("%s - %s", title != null ? title : "...", author != null ? author : "..."),
                    optionItem -> {
                        video.fromQueue = true;
                        onClick.onClick(video);
                        settingsPresenter.closeDialog();
                    },
                    video == playlist.getCurrent())
            );
        }

        settingsPresenter.appendRadioCategory(playbackQueueCategoryTitle, options);

        settingsPresenter.showDialog(playbackQueueCategoryTitle);
    }
}
