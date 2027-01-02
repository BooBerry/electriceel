package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import androidx.annotation.Nullable;

import com.google.android.exoplayer2.Format;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.BasePlayerController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.FormatAttempts;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlayerCommands;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlayerFailure;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.Plays;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.AutoAudio;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.VideoFormatStep;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.MediaTrack;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlaybackRules;
import com.liskovsoft.smartyoutubetv2.common.utils.AppDialogUtil;
import com.liskovsoft.smartyoutubetv2.common.utils.PlaybackRulesDialogs;
import com.liskovsoft.youtubeapi.service.internal.MediaServiceData;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class HQDialogController extends BasePlayerController {
    private static final String TAG = HQDialogController.class.getSimpleName();
    private static final int VIDEO_FORMATS_ID = 132;
    private static final int AUDIO_FORMATS_ID = 133;
    private static final int CLIENT_ID = 153;
    private static final int STREAM_TYPE_ID = 156;
    /**
     * Not offered for a SABR video (see #addClientCategory)
     */
    private static final String CLIENT_IOS = "IOS";
    // NOTE: using map, because same item could be changed time to time
    private final Map<Integer, OptionCategory> mCategories = new LinkedHashMap<>();
    private final Map<Integer, OptionCategory> mCategoriesInt = new LinkedHashMap<>();
    private final Set<Runnable> mHideListeners = new HashSet<>();
    private AppDialogPresenter mAppDialogPresenter;
    private VideoLoaderController mVideoLoaderController;

    @Override
    public void onInit() {
        mAppDialogPresenter = AppDialogPresenter.instance(getContext());
        mVideoLoaderController = getController(VideoLoaderController.class);
    }

    @Override
    public void onViewResumed() {
        //updateBackgroundPlayback();
    }

    @Override
    public void onButtonClicked(int buttonId, int buttonState) {
        if (buttonId == R.id.lb_control_high_quality) {
            onHighQualityClicked();
        } else if (buttonId == R.id.action_stream_type) {
            onStreamTypeClicked();
        } else if (buttonId == R.id.action_audio) {
            onAudioClicked();
        }
    }

    /**
     * YouTube's Audio menu (Voice boost, Stable volume), with the other choices of the Automatic audio format (see AutoAudio). Changed,
     * the video plays with it at once and so do the next ones: the audio format becomes Automatic.
     */
    private void onAudioClicked() {
        if (getPlayer() == null || getVideo() == null) {
            return;
        }

        fitVideoIntoDialog();

        FormatItem playing = getPlayer().getAudioFormat();
        List<FormatItem> formats = getPlayer().getAudioFormats();
        // Else what plays is shown: a format picked, for every video or this one
        PlaybackRules rules = PlaybackRules.instance(getContext());
        FormatItem saved = getPlayerData().getSavedAudioFormat();
        boolean isActive = (AutoAudio.isAuto(saved) || getPlayerData().hasChannelAudio() || rules.isStableVolumePlaying())
                && getPlayerData().getTempAudioFormat() == null;
        // Automatic plays for Night mode only
        boolean isNightOnly = isActive && !AutoAudio.isAuto(saved) && !getPlayerData().hasChannelAudio();
        boolean isNormalSaved = AutoAudio.getVariant(AutoAudio.getFormat(saved)) == AutoAudio.VARIANT_NONE;
        Format format = AutoAudio.getFormat(playing);
        List<OptionItem> switches = AppDialogUtil.createAudioSwitches(getContext(),
                isActive ? getPlayerData().getPlayingAudioVariant() : AutoAudio.getVariant(format),
                isActive ? getPlayerData().isPlayingSurroundSound() : AutoAudio.isSurround(format),
                // Stable volume off, with nothing Automatic is needed for: the track saved, if it's a normal one
                () -> applyAutoAudio(isNightOnly && isNormalSaved && getPlayerData().getAudioVariant() == AutoAudio.VARIANT_NONE
                        && !getPlayerData().isSurroundSoundEnabled()));
        boolean[] isAvailable = {
                AutoAudio.hasVariant(formats, playing, AutoAudio.VARIANT_VOICE_BOOST),
                AutoAudio.hasVariant(formats, playing, AutoAudio.VARIANT_STABLE_VOLUME),
                AutoAudio.hasSurround(getContext(), formats, playing)
        };

        for (int i = 0; i < isAvailable.length; i++) {
            OptionItem option = switches.get(i);

            if (!isAvailable[i]) {
                option.setDescription(getContext().getString(R.string.audio_not_available));
                // On for the other videos: it can be turned off
                option.setEnabled(option.isSelected());
            }

            mAppDialogPresenter.appendSingleSwitch(option);
        }

        mAppDialogPresenter.appendCategory(AppDialogUtil.createAudioCodecOrderCategory(getContext(), isActive, () -> {
            // FIX (fork): the codec alone changed: the switches as shown, not as saved before
            if (!isActive) {
                AppDialogUtil.saveAudioSwitches(getContext(), switches);
            }

            applyAutoAudio(isNightOnly && rules.isStableVolumePlaying());
        }));
        mAppDialogPresenter.appendCategory(createAudioLanguageCategory());
        mAppDialogPresenter.showDialog(getContext().getString(R.string.settings_audio));
    }

    /**
     * @param isSavedKept the format saved stays, for when Night mode is over
     */
    private void applyAutoAudio(boolean isSavedKept) {
        if (getPlayer() == null) {
            return;
        }

        // Over a format picked for this video
        if (isSavedKept || getPlayerData().hasChannelAudio()) {
            getPlayerData().setTempAudioFormat(null); // the other channels' stays
        } else {
            getPlayerData().setFormat(FormatItem.AUDIO_AUTO_QUALITY);
        }

        playAudioFormat();
    }

    /**
     * The one the settings ask for now
     */
    private void playAudioFormat() {
        if (getPlayerData().isSoundOff()) {
            getPlayerData().setSoundOff(false);
        }

        FormatItem format = getPlayerData().getFormat(FormatItem.TYPE_AUDIO);
        FormatAttempts.onSelected(FormatAttempts.REASON_USER_SELECTED);
        PlayerCommands.onFormat(PlayerCommands.SOURCE_APP, FormatAttempts.REASON_USER_SELECTED, format, getPlayer().getPositionMs());
        getPlayer().setFormat(format);
        onAudioFormatPicked();

        if (!getPlayer().containsMedia()) {
            getPlayer().reloadPlayback();
        }
    }

    /**
     * SABR and DASH, the one the video plays with checked: the app's pick, or the user's (none for another, e.g. HLS). The other one
     * picked fetches its formats again for it, for this video only (see VideoLoaderController#pickStreamType).
     */
    private void onStreamTypeClicked() {
        if (getPlayer() == null || getVideo() == null || mVideoLoaderController == null) {
            return;
        }

        fitVideoIntoDialog();

        String current = VideoLoaderController.toStreamType(mVideoLoaderController.getFormatProtocol());
        List<OptionItem> options = new ArrayList<>();
        options.add(UiOptionItem.from(getContext().getString(R.string.stream_type_sabr),
                option -> pickStreamType(PlayerFailure.PROTOCOL_SABR), PlayerFailure.PROTOCOL_SABR.equals(current)));
        options.add(UiOptionItem.from(getContext().getString(R.string.stream_type_dash),
                option -> pickStreamType(PlayerFailure.PROTOCOL_DASH), PlayerFailure.PROTOCOL_DASH.equals(current)));

        String title = getContext().getString(R.string.player_stream_type);
        mAppDialogPresenter.appendCategory(OptionCategory.from(STREAM_TYPE_ID, OptionCategory.TYPE_RADIO_LIST, title, options));
        mAppDialogPresenter.showDialog(title);
    }

    private void pickStreamType(String streamType) {
        if (mVideoLoaderController == null) {
            return;
        }

        String picked = mVideoLoaderController.getPickedStreamType();

        // Playing that way already, as the app picks or as picked. Not the other type picked, which no client had: its fetches would ask
        // every client for it again.
        if (streamType.equals(VideoLoaderController.toStreamType(mVideoLoaderController.getFormatProtocol()))
                && (picked == null || picked.equals(streamType))) {
            return;
        }

        // The video reloads: it's seen
        mAppDialogPresenter.closeDialog();
        mVideoLoaderController.pickStreamType(streamType);
    }

    private void onHighQualityClicked() {
        fitVideoIntoDialog();

        addQualityCategories();
        addAudioLanguage();
        addPresetsCategory();
        addVideoZoomCategory();
        addNetworkEngine();
        addClientCategory();
        addVideoBufferCategory();
        addAudioDelayCategory();
        addPitchEffectCategory();
        addSleepTimerCategory();
        //addBackgroundPlaybackCategory();

        appendOptions(mCategoriesInt);
        appendOptions(mCategories);
        appendChannelButton();

        // Last, so no row moves: why Network engine is greyed out
        OptionItem lockNote = AppDialogUtil.createNetworkEngineLockNote(getContext());

        if (lockNote != null && getPlayer() != null) {
            mAppDialogPresenter.appendSingleButton(lockNote);
        }

        mAppDialogPresenter.showDialog(getContext().getString(R.string.playback_settings), this::onDialogHide);
    }

    /**
     * FIX (fork): what the video's channel has in place of the settings (see PlaybackRules)
     */
    private void appendChannelButton() {
        PlaybackRules rules = PlaybackRules.instance(getContext());
        String channelId = rules.getChannelId();

        if (getPlayer() == null || channelId == null) {
            return;
        }

        mAppDialogPresenter.appendSingleButton(UiOptionItem.menu(UiOptionItem.from(getContext().getString(R.string.channel_settings_this),
                option -> PlaybackRulesDialogs.showChannelDialog(getContext(), channelId, rules.getChannelName(), () -> {
                    getPlayerData().setTempVideoFormat(null);
                    playVideoFormat(getPlayerData().getFormat(FormatItem.TYPE_VIDEO));
                }, () -> {
                    getPlayerData().setTempAudioFormat(null);
                    playAudioFormat();
                }))));
    }

    private void addQualityCategories() {
        if (getPlayer() == null) {
            return;
        }

        List<FormatItem> videoFormats = getPlayer().getVideoFormats();
        String videoFormatsTitle = getContext().getString(R.string.title_video_formats);

        List<FormatItem> audioFormats = getPlayer().getAudioFormats();
        String audioFormatsTitle = getContext().getString(R.string.title_audio_formats);

        List<OptionItem> videoOptions = UiOptionItem.from(videoFormats, this::selectFormatOption, getContext().getString(R.string.option_disabled));

        if (videoOptions != null && getPlayer().hasHiddenHdrFormats()) {
            videoOptions.add(0, AppDialogUtil.createHdrNotDecodableNote(getContext()));
        }

        addCategoryInt(OptionCategory.from(
                VIDEO_FORMATS_ID,
                OptionCategory.TYPE_RADIO_LIST,
                videoFormatsTitle,
                videoOptions));
        addCategoryInt(OptionCategory.from(
                AUDIO_FORMATS_ID,
                OptionCategory.TYPE_RADIO_LIST,
                audioFormatsTitle,
                UiOptionItem.from(audioFormats, this::selectFormatOption, getContext().getString(R.string.option_disabled))));
    }

    private void selectFormatOption(OptionItem option) {
        if (getPlayer() == null) {
            return;
        }

        if (selectFormat(UiOptionItem.toFormat(option))) {
            // Preset currently active. Show warning about format reset.
            MessageHelpers.showMessage(getContext(), R.string.video_preset_enabled);
        }
    }

    /**
     * Channel Up/Down as Video format up/down (see PlayerKeyTranslator, #161): the next higher or lower resolution in the codec
     * that plays (see VideoFormatStep), taken as a pick in the formats dialog is. It tells the format, or that there's none
     * higher (lower) in the codec. Nothing while no video plays (e.g. audio only), nor for a card's preview (e.g. a dialog over
     * Browse): it takes no format (see EmbedPlayerView#setFormat), and the pick would be kept for every video.
     */
    public void stepVideoFormat(boolean up) {
        if (getPlayer() == null || isEmbedPlayer()) {
            return;
        }

        FormatItem current = getPlayer().getVideoFormat();
        FormatItem next = VideoFormatStep.pick(getPlayer().getVideoFormats(), current, up);

        if (next == null) {
            String codec = VideoFormatStep.getCodec(current);

            if (codec != null) {
                MessageHelpers.showMessage(getContext(), up ? R.string.video_format_none_higher : R.string.video_format_none_lower, codec);
            }

            return;
        }

        String title = String.valueOf(next.getTitle());

        // One message: the next would take the place of the first
        MessageHelpers.showMessage(getContext(),
                selectFormat(next) ? title + "\n" + getContext().getString(R.string.video_preset_enabled) : title);
    }

    /**
     * The user's pick of a format: in the formats dialog, or by a key (see #stepVideoFormat)
     *
     * @return a preset is active, and the format of the next video is the preset's: not when the pick caps the next videos
     */
    private boolean selectFormat(FormatItem formatItem) {
        // The user's pick: the formats it changes to aren't a fallback of the app's (see FormatAttempts#REASON_USER_SELECTED)
        FormatAttempts.onSelected(FormatAttempts.REASON_USER_SELECTED);
        PlayerCommands.onFormat(PlayerCommands.SOURCE_APP, FormatAttempts.REASON_USER_SELECTED, formatItem, getPlayer().getPositionMs());
        getPlayer().setFormat(formatItem);
        boolean isVideoOff = getPlayerData().isVideoOff();
        persistFormat(formatItem);

        // 8TRPP6JA: 13 of the 16 times the picture came back, a format picked here had turned it on, and nothing said so
        if (getPlayerData().isVideoOff() != isVideoOff) {
            Plays.onVideoOff(!isVideoOff, Plays.VIDEO_OFF_BY_FORMAT, getPlayer().getPositionMs());
        }

        if (formatItem.getType() == FormatItem.TYPE_AUDIO) {
            onAudioFormatPicked();
        }

        boolean isCap = formatItem.getType() == FormatItem.TYPE_VIDEO && onVideoFormatPicked(formatItem);
        boolean isPreset = !isCap && getPlayerData().getFormat(formatItem.getType()).isPreset();

        if (!getPlayer().containsMedia()) {
            getPlayer().reloadPlayback();
        }

        // Make result easily be spotted by the user
        if (formatItem.getType() == FormatItem.TYPE_VIDEO) {
            getPlayer().showOverlay(false);
        }

        return isPreset;
    }

    /**
     * The user picked the video's format, or a preset: the error fixer's video fallback for this video goes (see
     * ErrorFixerController#onVideoFormatPicked), so the video's next reload keeps the pick. EQ82C19S: the user's VP9 720p25 became AVC
     * 720p50 at the next reload.
     *
     * @param format the one picked, null for a preset: what the next videos are asked for too
     * @return whether the next videos start no higher than it
     */
    private boolean onVideoFormatPicked(@Nullable FormatItem format) {
        ErrorFixerController errorFixer = getController(ErrorFixerController.class);

        return errorFixer != null && errorFixer.onVideoFormatPicked(format);
    }

    private void onAudioFormatPicked() {
        ErrorFixerController errorFixer = getController(ErrorFixerController.class);

        if (errorFixer != null) {
            errorFixer.onAudioFormatPicked();
        }
    }

    private void persistFormat(FormatItem formatItem) {
        if (formatItem.getType() == FormatItem.TYPE_VIDEO) {
            PlaybackRules.instance(getContext()).dropNightPicture();

            if (formatItem.isDefault()) {
                // Disabled: audio only for every video, as the audio only button, the preset or the format chosen stays
                getPlayerData().setVideoOff(true);
            } else if (!getPlayerData().getSavedVideoFormat().isPreset() && !getPlayerData().hasChannelVideo()) {
                // The video on again
                getPlayerData().setFormat(formatItem);
            } else {
                getPlayerData().setVideoOff(false);
                getPlayerData().setTempVideoFormat(formatItem);
            }
        } else if (formatItem.getType() == FormatItem.TYPE_AUDIO) {
            // For this video only. The audio format of the other videos is in the settings.
            getPlayerData().setTempAudioFormat(formatItem);

            // A track picked: the sound is on
            if (!formatItem.isDefault() && getPlayerData().isSoundOff()) {
                getPlayerData().setSoundOff(false);
            }
        } else {
            getPlayerData().setFormat(formatItem);
        }
    }

    private void addVideoBufferCategory() {
        if (getPlayer() == null) {
            return;
        }
        addCategoryInt(AppDialogUtil.createVideoBufferCategory(getContext(),
                () -> restartEngineFor("video buffer")));
    }

    private void addAudioDelayCategory() {
        if (getPlayer() == null) {
            return;
        }
        addCategoryInt(AppDialogUtil.createAudioDelayCategory(getContext(),
                () -> restartEngineFor("audio delay")));
    }

    private void addPitchEffectCategory() {
        if (getPlayer() == null) {
            return;
        }
        addCategoryInt(AppDialogUtil.createPitchEffectCategory(getContext()));
    }

    private void addSleepTimerCategory() {
        addCategoryInt(PlaybackRulesDialogs.createOneTimeSleepTimerCategory(getContext()));
        addCategoryInt(AppDialogUtil.createSleepTimerCategory(getContext()));
    }

    private void addAudioLanguage() {
        if (getPlayer() == null) {
            return;
        }
        addCategoryInt(createAudioLanguageCategory());
    }

    private OptionCategory createAudioLanguageCategory() {
        return AppDialogUtil.createAudioLanguageCategory(getContext(),
                () -> {
                    // The format picked for this video goes on in the language chosen
                    MediaTrack track = FormatItem.toMediaTrack(getPlayerData().getTempAudioFormat());
                    if (track != null) {
                        track.isSaved = true;
                    }

                    restartEngineFor("audio language");
                });
    }

    private void addNetworkEngine() {
        if (getPlayer() == null) {
            return;
        }
        addCategoryInt(AppDialogUtil.createNetworkEngineCategory(getContext(),
                () -> restartEngineFor("network engine")));
    }

    /**
     * The player made again for a setting changed in its menu, timed as a reload with the setting as its reason (see
     * VideoLoaderController#restartEngine(int, String), VideoStarts#onReload). P15NCQBS: four engine restarts 20 s apart showed only as
     * "restorePosition, resume" seeks with a metadata load each, nothing saying what made them, and none was timed.
     */
    private void restartEngineFor(String setting) {
        if (mVideoLoaderController != null) {
            mVideoLoaderController.restartEngine(0, "settings: " + setting);
        } else if (getPlayer() != null) {
            getPlayer().restartEngine();
        }
    }

    /**
     * The YouTube clients in their order, the one the video's formats came from checked. Another one picked fetches them again from it,
     * for this video only (see VideoLoaderController#pickClient).
     */
    private void addClientCategory() {
        if (getPlayer() == null || getVideo() == null || mVideoLoaderController == null) {
            return;
        }

        String current = mVideoLoaderController.getFormatClient();
        List<OptionItem> options = new ArrayList<>();

        // A SABR video's formats: not IOS, whose requests send no poToken, which SABR's server wants. 3YX0TGGG #2: IOS picked on a
        // SABR video was refused at once (sabr.no_video_selected, protection PENDING_MISSING) and the pick dropped; no IOS session
        // played in the 69 submissions before it.
        boolean isSabr = PlayerFailure.PROTOCOL_SABR.equals(mVideoLoaderController.getFormatProtocol());

        for (String client : MediaServiceData.instance().getClientOrder()) {
            if (isSabr && CLIENT_IOS.equals(client) && !client.equals(current)) {
                continue;
            }

            options.add(UiOptionItem.from(AppDialogUtil.getClientTitle(getContext(), client),
                    option -> pickClient(client), client.equals(current)));
        }

        addCategoryInt(OptionCategory.from(CLIENT_ID, OptionCategory.TYPE_RADIO_LIST, getContext().getString(R.string.player_client),
                options));
    }

    private void pickClient(String client) {
        // Playing from it already
        if (mVideoLoaderController == null || client.equals(mVideoLoaderController.getFormatClient())) {
            return;
        }

        // The video reloads: it's seen
        mAppDialogPresenter.closeDialog();
        mVideoLoaderController.pickClient(client);
    }

    private void onDialogHide() {
        //updateBackgroundPlayback();

        for (Runnable listener : mHideListeners) {
            listener.run();
        }

        mHideListeners.clear();
        mCategories.clear();
        mCategoriesInt.clear();
    }

    //private void updateBackgroundPlayback() {
    //    ViewManager.instance(getContext()).blockTop(null);
    //
    //    if (getPlayer() != null) {
    //        getPlayer().setBackgroundMode(getPlayerData().getBackgroundMode());
    //    }
    //}

    //private void addBackgroundPlaybackCategory() {
    //    OptionCategory category =
    //            AppDialogUtil.createBackgroundPlaybackCategory(getContext(), getPlayerData(), GeneralData.instance(getContext()), this::updateBackgroundPlayback);
    //
    //    addCategoryInt(category);
    //}

    private void addPresetsCategory() {
        addCategoryInt(AppDialogUtil.createVideoPresetsCategory(
                getContext(), () -> {
                    if (getPlayer() == null) {
                        return;
                    }

                    PlaybackRules.instance(getContext()).dropNightPicture();
                    FormatItem format = getPlayerData().getSavedVideoFormat();

                    // Over the channel's own, for this video
                    if (getPlayerData().hasChannelVideo()) {
                        getPlayerData().setTempVideoFormat(format);
                    }

                    playVideoFormat(format);
                }
        ));
    }

    private void playVideoFormat(FormatItem format) {
        if (getPlayer() == null) {
            return;
        }

        getPlayer().setFormat(format);
        onVideoFormatPicked(null);

        if (!getPlayer().containsMedia()) {
            getPlayer().reloadPlayback();
        }

        // Make result easily be spotted by the user
        getPlayer().showOverlay(false);
    }

    private void addVideoZoomCategory() {
        if (getPlayer() == null) {
            return;
        }

        addCategoryInt(AppDialogUtil.createVideoZoomCategory(
                getContext(), () -> {
                    getPlayer().setResizeMode(getPlayerData().getResizeMode());
                    getPlayer().setZoomPercents(getPlayerData().getZoomPercents());

                    // Make result easily be spotted by the user
                    getPlayer().showOverlay(false);
                }));
    }

    private void removeCategoryInt(int id) {
        mCategoriesInt.remove(id);
    }

    private void addCategoryInt(OptionCategory category) {
        mCategoriesInt.put(category.id, category);
    }

    public void removeCategory(int id) {
        mCategories.remove(id);
    }

    public void addCategory(OptionCategory category) {
        mCategories.put(category.id, category);
    }

    public void addOnDialogHide(Runnable listener) {
        mHideListeners.add(listener);
    }

    public void removeOnDialogHide(Runnable listener) {
        mHideListeners.remove(listener);
    }

    private void appendOptions(Map<Integer, OptionCategory> categories) {
        for (OptionCategory category : categories.values()) {
            mAppDialogPresenter.appendCategory(category);
        }
    }
}
