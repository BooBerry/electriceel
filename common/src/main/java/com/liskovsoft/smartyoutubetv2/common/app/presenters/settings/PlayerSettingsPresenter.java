package com.liskovsoft.smartyoutubetv2.common.app.presenters.settings;

import android.annotation.SuppressLint;
import android.content.Context;
import android.util.Pair;
import android.view.View;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.locale.LocaleUtility;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsPanel;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsRows;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.LiveEdge;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.base.BasePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.service.SidebarService;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.AudioKeepAlive;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.TunnelingFallback;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TunneledKinds;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.StartBuffer;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.AutoQuality;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TrackSelectorUtil;
import com.liskovsoft.smartyoutubetv2.common.misc.Skins;
import com.liskovsoft.smartyoutubetv2.common.misc.VideoCategoryManager;
import com.liskovsoft.smartyoutubetv2.common.prefs.AutoChaptersData;
import com.liskovsoft.smartyoutubetv2.common.prefs.AutoDubsData;
import com.liskovsoft.smartyoutubetv2.common.prefs.EndScreenData;
import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.smartyoutubetv2.common.prefs.InfoCardData;
import com.liskovsoft.smartyoutubetv2.common.prefs.MostReplayedData;
import com.liskovsoft.smartyoutubetv2.common.prefs.MusicAutoplayData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerButtons;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerClockData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.common.prefs.SearchData;
import com.liskovsoft.smartyoutubetv2.common.utils.AppDialogUtil;
import com.liskovsoft.smartyoutubetv2.common.utils.PlaybackRulesDialogs;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.service.internal.MediaServiceData;

import java.text.Collator;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class PlayerSettingsPresenter extends BasePresenter<Void> {
    private final PlayerData mPlayerData;
    private final PlayerTweaksData mPlayerTweaksData;
    private final SearchData mSearchData;
    private final GeneralData mGeneralData;
    private final SidebarService mSidebarService;
    private final MediaServiceData mMediaServiceData;
    private boolean mRestartApp;
    private final Runnable mOnFinish = () -> {
        if (mRestartApp) {
            mRestartApp = false;
            MessageHelpers.showLongMessage(getContext(), R.string.msg_restart_app);
        }
    };

    private PlayerSettingsPresenter(Context context) {
        super(context);
        mPlayerData = PlayerData.instance(context);
        mPlayerTweaksData = PlayerTweaksData.instance(context);
        mSearchData = SearchData.instance(context);
        mGeneralData = GeneralData.instance(context);
        mSidebarService = SidebarService.instance(context);
        mMediaServiceData = MediaServiceData.instance();
    }

    public static PlayerSettingsPresenter instance(Context context) {
        return new PlayerSettingsPresenter(context);
    }

    /**
     * The Playback mode card of the Player settings, in General (was in the General panel)
     */
    public void showPlaybackMode() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.action_repeat_mode),
                this::appendPlaybackModeRows, mOnFinish);
    }

    /**
     * The rows of the panel showPlaybackMode shows (see SettingsPanel)
     */
    public void appendPlaybackModeRows(SettingsRows rows) {
        appendPlaybackModeCategory(rows);
    }

    /**
     * The Music autoplay card of the Player settings, in General. Plays on from a music video where the playback mode stops.
     */
    public void showMusicAutoplay() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.music_autoplay),
                this::appendMusicAutoplayRows, mOnFinish);
    }

    /**
     * The rows of the panel showMusicAutoplay shows (see SettingsPanel)
     */
    public void appendMusicAutoplayRows(SettingsRows rows) {
        appendMusicAutoplayCategory(rows);
    }

    /**
     * The YouTube clients' order card of the Player settings, in General: the clients are tried in turn to get the formats of a
     * video, until one plays
     */
    public void showClientOrder() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.client_order),
                this::appendClientOrderRows, mOnFinish);
    }

    /**
     * The rows of the panel showClientOrder shows (see SettingsPanel)
     */
    public void appendClientOrderRows(SettingsRows rows) {
        appendClientOrderCategory(rows);
    }

    /**
     * The Auto-hide options card of the Player settings, in General (was in the General panel)
     */
    public void showUIAutoHide() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.settings_auto_hide_options),
                this::appendUIAutoHideRows, mOnFinish);
    }

    /**
     * The rows of the panel showUIAutoHide shows (see SettingsPanel)
     */
    public void appendUIAutoHideRows(SettingsRows rows) {
        appendUIAutoHideCategory(rows);
        appendSeekUIAutoHideCategory(rows);
    }

    /**
     * The Pixel ratio card of the Player settings, in General (was in the General panel)
     */
    public void showPixelRatio() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.player_pixel_ratio),
                this::appendPixelRatioRows, mOnFinish);
    }

    /**
     * The rows of the panel showPixelRatio shows (see SettingsPanel)
     */
    public void appendPixelRatioRows(SettingsRows rows) {
        appendPixelRatioCategory(rows);
    }

    /**
     * The Time options card of the Player settings, in General: the time of the controls bar (was in Show options) and the top
     * right corner clocks (were in the Time options of the User interface)
     */
    public void showTime() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.settings_time_options),
                this::appendTimeRows, mOnFinish);
    }

    /**
     * The rows of the panel showTime shows (see SettingsPanel)
     */
    public void appendTimeRows(SettingsRows rows) {
        appendEndingTimeCategory(rows);
        appendCornerClocksRows(rows);
    }

    /**
     * The Sleep timer card of the Player settings, in General (was in the General panel)
     */
    public void showSleepTimer() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.player_sleep_timer),
                this::appendSleepTimerRows, mOnFinish);
    }

    /**
     * The rows of the panel showSleepTimer shows (see SettingsPanel)
     */
    public void appendSleepTimerRows(SettingsRows rows) {
        rows.appendCategory(PlaybackRulesDialogs.createOneTimeSleepTimerCategory(getContext()));
        appendSleepTimerCategory(rows);
    }

    /**
     * The Night mode card of the Player settings, in General (see PlaybackRules)
     */
    public void showNightMode() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.night_mode),
                this::appendNightModeRows, mOnFinish);
    }

    /**
     * The rows of the panel showNightMode shows (see SettingsPanel)
     */
    public void appendNightModeRows(SettingsRows rows) {
        PlaybackRulesDialogs.appendNightModeRows(getContext(), rows);
    }

    /**
     * The Channel settings card of the Player settings, in General: the channels with a quality or an audio of their own
     */
    public void showChannels() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.channel_settings),
                this::appendChannelsRows, mOnFinish);
    }

    /**
     * The rows of the panel showChannels shows (see SettingsPanel)
     */
    public void appendChannelsRows(SettingsRows rows) {
        PlaybackRulesDialogs.appendChannelsRows(getContext(), rows);
    }

    /**
     * The Video card of the Player settings (was in General)
     */
    public void showVideo() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.settings_video),
                this::appendVideoRows, mOnFinish);
    }

    /**
     * The rows of the panel showVideo shows (see SettingsPanel)
     */
    public void appendVideoRows(SettingsRows settingsPresenter) {
        OptionCategory presets = AppDialogUtil.createVideoPresetsCategory(getContext());
        settingsPresenter.appendCategory(presets);
        OptionCategory codecOrder = AppDialogUtil.createAutoCodecOrderCategory(getContext());
        OptionCategory maxSize = AppDialogUtil.createAutoMaxSizeCategory(getContext());
        AppDialogUtil.requireAutoPreset(presets, codecOrder, maxSize);
        settingsPresenter.appendCategory(codecOrder);
        if (AutoQuality.hasHdrCodecChoice(getContext())) {
            OptionCategory hdrCodecOrder = AppDialogUtil.createAutoHdrCodecOrderCategory(getContext());
            AppDialogUtil.requireAutoPreset(presets, hdrCodecOrder);
            settingsPresenter.appendCategory(hdrCodecOrder);
        }
        settingsPresenter.appendCategory(maxSize);
        appendVideoBufferCategory(settingsPresenter);
        appendLiveBufferCategory(settingsPresenter);
        appendStartBufferCategory(settingsPresenter);
        appendMinVideoHeightCategory(settingsPresenter);
        appendTunnelingCategory(settingsPresenter);
        appendVideoZoomCategory(settingsPresenter);
        appendVideoSpeedCategory(settingsPresenter);
    }

    /**
     * The Audio card of the Player settings (was in General and its Misc)
     */
    public void showAudio() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.settings_audio),
                this::appendAudioRows, mOnFinish);
    }

    /**
     * The rows of the panel showAudio shows (see SettingsPanel), alphabetical as the cards are (see SettingsCardsPresenter)
     */
    public void appendAudioRows(SettingsRows settingsPresenter) {
        List<OptionCategory> categories = SettingsPanel.collect(rows -> {
            appendAudioFormatsCategory(rows);
            appendAudioLanguageCategory(rows);
            appendAudioDelayCategory(rows);
            appendMasterVolumeCategory(rows);
            appendAudioOptionsCategory(rows);
        });

        Collator collator = createTitleCollator();
        Collections.sort(categories, (row1, row2) -> collator.compare(row1.title.toString(), row2.title.toString()));

        for (OptionCategory category : categories) {
            settingsPresenter.appendCategory(category);

            if (category.id == AppDialogUtil.AUDIO_FORMATS_ID) {
                appendAutoAudioCategories(settingsPresenter, category);
            }
        }
    }

    /**
     * FIX (fork): the Automatic audio format's own, right under the formats: greyed out while another one is chosen there
     */
    private void appendAutoAudioCategories(SettingsRows settingsPresenter, OptionCategory formats) {
        OptionCategory codecOrder = AppDialogUtil.createAudioCodecOrderCategory(getContext(), true, () -> {});
        // Voice boost and DRC are for every format (see appendAudioOptionsCategory)
        OptionCategory surround = OptionCategory.singleSwitch(AppDialogUtil.createSurroundSwitch(getContext()));
        AppDialogUtil.requireAutoPreset(formats, codecOrder, surround);
        settingsPresenter.appendCategory(codecOrder);
        settingsPresenter.appendCategory(surround);
    }

    /**
     * Compares titles in the language of the app
     */
    private static Collator createTitleCollator() {
        Collator collator = Collator.getInstance();
        collator.setStrength(Collator.SECONDARY);
        return collator;
    }

    /**
     * The Show options card of the Player settings: what the controls show (was in General and its Misc)
     */
    public void showShows() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.settings_show_options),
                this::appendShowsRows, mOnFinish);
    }

    /**
     * The rows of the panel showShows shows (see SettingsPanel)
     */
    public void appendShowsRows(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        // No clock and quality info options: the controls show neither (see PlaybackTransportRowPresenter)

        options.add(UiOptionItem.from(getContext().getString(R.string.player_ui_on_next),
                option -> mPlayerTweaksData.setPlayerUiOnNextEnabled(option.isSelected()),
                mPlayerTweaksData.isPlayerUiOnNextEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.player_likes_count),
                option -> mPlayerTweaksData.setLikesCounterEnabled(option.isSelected()),
                mPlayerTweaksData.isLikesCounterEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.player_show_tooltips),
                option -> mPlayerData.setTooltipsEnabled(option.isSelected()),
                mPlayerData.isTooltipsEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.real_channel_icon),
                option -> mPlayerTweaksData.setRealChannelIconEnabled(option.isSelected()),
                mPlayerTweaksData.isRealChannelIconEnabled()));

        // Only a skin whose player has them
        if (Skins.getTraits().hasPlayerBadges()) {
            options.add(UiOptionItem.from(getContext().getString(R.string.player_badges), getContext().getString(R.string.player_badges_desc),
                    option -> mPlayerTweaksData.setPlayerBadgesEnabled(option.isSelected()),
                    mPlayerTweaksData.isPlayerBadgesEnabled()));
        }

        EndScreenData endScreenData = EndScreenData.instance(getContext());
        options.add(UiOptionItem.from(getContext().getString(R.string.player_end_screen),
                getContext().getString(R.string.player_end_screen_desc),
                option -> endScreenData.setShowEnabled(option.isSelected()),
                endScreenData.isShowEnabled()));

        InfoCardData infoCardData = InfoCardData.instance(getContext());
        options.add(UiOptionItem.from(getContext().getString(R.string.player_info_cards),
                getContext().getString(R.string.player_info_cards_desc),
                option -> infoCardData.setShowEnabled(option.isSelected()),
                infoCardData.isShowEnabled()));

        // Taken by the next video
        MostReplayedData mostReplayedData = MostReplayedData.instance(getContext());
        options.add(UiOptionItem.from(getContext().getString(R.string.player_most_replayed),
                getContext().getString(R.string.player_most_replayed_desc),
                option -> mostReplayedData.setShowEnabled(option.isSelected()),
                mostReplayedData.isShowEnabled()));

        // Taken by the next video
        AutoChaptersData autoChaptersData = AutoChaptersData.instance(getContext());
        options.add(UiOptionItem.from(getContext().getString(R.string.player_auto_chapters),
                getContext().getString(R.string.player_auto_chapters_desc),
                option -> autoChaptersData.setShowEnabled(option.isSelected()),
                autoChaptersData.isShowEnabled()));

        settingsPresenter.appendToggleCategory(getContext().getString(R.string.settings_show_options), options);
    }

    /**
     * The Place to the left card of the Player settings, in General: chat and comments on the left (was in Misc)
     */
    public void showPlaces() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.settings_places),
                this::appendPlacesRows, mOnFinish);
    }

    /**
     * The rows of the panel showPlaces shows (see SettingsPanel)
     */
    public void appendPlacesRows(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        options.add(UiOptionItem.from(getContext().getString(R.string.place_chat_left),
                option -> mPlayerTweaksData.setChatPlacedLeft(option.isSelected()),
                mPlayerTweaksData.isChatPlacedLeft()));

        options.add(UiOptionItem.from(getContext().getString(R.string.place_comments_left),
                option -> mPlayerTweaksData.setCommentsPlacedLeft(option.isSelected()),
                mPlayerTweaksData.isCommentsPlacedLeft()));

        String title = getContext().getString(R.string.settings_places);
        settingsPresenter.appendToggleCategory(title, options);
    }

    /**
     * The Disable options card of the Player settings (was in General: Misc and Developer options)
     */
    public void showDisables() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.settings_disable_options),
                this::appendDisablesRows, mOnFinish);
    }

    /**
     * The rows of the panel showDisables shows (see SettingsPanel)
     */
    public void appendDisablesRows(SettingsRows rows) {
        List<OptionItem> options = new ArrayList<>();

        options.add(UiOptionItem.from(getContext().getString(R.string.player_disable_suggestions),
                option -> mPlayerTweaksData.setSuggestionsDisabled(option.isSelected()),
                mPlayerTweaksData.isSuggestionsDisabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.playback_notifications_fix),
                getContext().getString(R.string.playback_notifications_fix_desc),
                option -> mPlayerTweaksData.setPlaybackNotificationsDisabled(option.isSelected()),
                mPlayerTweaksData.isPlaybackNotificationsDisabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.disable_network_error_fixing),
                getContext().getString(R.string.disable_network_error_fixing_desc),
                option -> mPlayerTweaksData.setNetworkErrorFixingDisabled(option.isSelected()),
                mPlayerTweaksData.isNetworkErrorFixingDisabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.disable_vsync),
                getContext().getString(R.string.disable_vsync_desc),
                option -> mPlayerTweaksData.setSnappingToVsyncDisabled(option.isSelected()),
                mPlayerTweaksData.isSnappingToVsyncDisabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.disable_channels_service),
                option -> {
                    GlobalPreferences.instance(getContext()).setChannelsServiceEnabled(!option.isSelected());
                    // Cancels the channels update work when disabled, starts it now when enabled
                    Utils.updateChannels(getContext());
                },
                !GlobalPreferences.instance(getContext()).isChannelsServiceEnabled()));

        rows.appendToggleCategory(getContext().getString(R.string.settings_disable_options), options);
    }

    /**
     * The Unlock options card of the Player settings (was in General: Misc and Developer options)
     */
    public void showUnlocks() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.settings_unlock_options),
                this::appendUnlocksRows, mOnFinish);
    }

    /**
     * The rows of the panel showUnlocks shows (see SettingsPanel)
     */
    public void appendUnlocksRows(SettingsRows rows) {
        List<OptionItem> options = new ArrayList<>();

        options.add(UiOptionItem.from(getContext().getString(R.string.unlock_high_bitrate_formats) + " " + TrackSelectorUtil.HIGH_BITRATE_MARK,
                option -> mPlayerTweaksData.setHighBitrateFormatsEnabled(option.isSelected()),
                mPlayerTweaksData.isHighBitrateFormatsEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.unlock_all_formats),
                getContext().getString(R.string.unlock_all_formats_desc),
                option -> mPlayerTweaksData.setAllFormatsUnlocked(option.isSelected()),
                mPlayerTweaksData.isAllFormatsUnlocked()));

        rows.appendToggleCategory(getContext().getString(R.string.settings_unlock_options), options);
    }

    /**
     * The Frame options card of the Player settings (was in General: Misc and Developer options)
     */
    public void showFrameDrops() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.settings_frame_options),
                this::appendFrameDropsRows, mOnFinish);
    }

    /**
     * The rows of the panel showFrameDrops shows (see SettingsPanel)
     */
    public void appendFrameDropsRows(SettingsRows rows) {
        List<OptionItem> options = new ArrayList<>();

        options.add(UiOptionItem.from(getContext().getString(R.string.amlogic_fix),
                getContext().getString(R.string.amlogic_fix_desc),
                option -> mPlayerTweaksData.setAmlogicFixEnabled(option.isSelected()),
                mPlayerTweaksData.isAmlogicFixEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.sony_frame_drop_fix),
                getContext().getString(R.string.sony_frame_drop_fix_desc),
                option -> mPlayerTweaksData.setSonyFrameDropFixEnabled(option.isSelected()),
                mPlayerTweaksData.isSonyFrameDropFixEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.amazon_frame_drop_fix),
                getContext().getString(R.string.amazon_frame_drop_fix_desc),
                option -> mPlayerTweaksData.setAmazonFrameDropFixEnabled(option.isSelected()),
                mPlayerTweaksData.isAmazonFrameDropFixEnabled()));

        rows.appendToggleCategory(getContext().getString(R.string.settings_frame_options), options);
    }

    /**
     * The Fix options card of the Player settings (was in General: Misc and Developer options)
     */
    public void showFixes() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.settings_fix_options),
                this::appendFixesRows, mOnFinish);
    }

    /**
     * The rows of the panel showFixes shows (see SettingsPanel)
     */
    public void appendFixesRows(SettingsRows rows) {
        List<OptionItem> options = new ArrayList<>();

        // Oculus Quest fix: back button not closing the activity
        options.add(UiOptionItem.from(getContext().getString(R.string.oculus_quest_fix),
                option -> {
                    mPlayerTweaksData.setOculusQuestFixEnabled(option.isSelected());
                    mRestartApp = true;
                },
                mPlayerTweaksData.isOculusQuestFixEnabled()));

        // Greyed out while Tunneled video playback is on (see lockWhileOtherIsOn)
        OptionItem ambilightFix = UiOptionItem.from(getContext().getString(R.string.ambilight_ratio_fix),
                getContext().getString(R.string.ambilight_ratio_fix_desc),
                option -> mPlayerTweaksData.setTextureViewEnabled(option.isSelected()),
                mPlayerTweaksData.isTextureViewEnabled());
        options.add(ambilightFix);

        options.add(UiOptionItem.from(getContext().getString(R.string.live_stream_fix),
                getContext().getString(R.string.live_stream_fix_desc),
                option -> {
                    mPlayerTweaksData.setHlsStreamsForced(option.isSelected());
                },
                mPlayerTweaksData.isHlsStreamsForced()));

        options.add(UiOptionItem.from(getContext().getString(R.string.live_stream_fix_4k),
                getContext().getString(R.string.live_stream_fix_4k_desc),
                option -> {
                    mPlayerTweaksData.setDashUrlStreamsForced(option.isSelected());
                },
                mPlayerTweaksData.isDashUrlStreamsForced()));

        // Off by default: the clients that give DASH (e.g. VISIONOS) fail more often than TV, whose live streams are SABR's
        options.add(UiOptionItem.from(getContext().getString(R.string.prefer_dash_live_streams),
                getContext().getString(R.string.prefer_dash_live_streams_desc),
                option -> mMediaServiceData.setLiveDashPreferred(option.isSelected()),
                mMediaServiceData.isLiveDashPreferred()));

        options.add(UiOptionItem.from(getContext().getString(R.string.fix_empty_subs_and_channels),
                option -> mMediaServiceData.setLegacyUIEnabled(option.isSelected()),
                mMediaServiceData.isLegacyUIEnabled()));

        lockWhileOtherIsOn(ambilightFix, mPlayerTweaksData.isTunneledPlaybackEnabled(), R.string.tunneled_video_playback, options,
                R.string.settings_player, R.string.settings_video, R.string.settings_tunneling);

        rows.appendToggleCategory(getContext().getString(R.string.settings_fix_options), options);
    }

    /**
     * The Button options card of the Player settings, in General: the player buttons and what OK does (was in General)
     */
    public void showButtons() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.settings_button_options),
                this::appendButtonsRows, mOnFinish);
    }

    /**
     * The rows of the panel showButtons shows (see SettingsPanel)
     */
    public void appendButtonsRows(SettingsRows settingsPresenter) {
        appendPlayerButtonsCategory(settingsPresenter);
        appendPlayerButtonsOrderButton(settingsPresenter);
        appendOKButtonCategory(settingsPresenter);
        appendControlsFocusCategory(settingsPresenter);
    }

    private void appendControlsFocusCategory(SettingsRows settingsPresenter) {
        // The classic player's open on it already
        if (Skins.getTraits().hasModernPlayer()) {
            List<OptionItem> focusOptions = new ArrayList<>();
            int[] focuses = {PlayerTweaksData.CONTROLS_FOCUS_PLAY_PAUSE, PlayerTweaksData.CONTROLS_FOCUS_SEEKBAR,
                    PlayerTweaksData.CONTROLS_FOCUS_LAST};
            int[] titles = {R.string.controls_focus_play_pause, R.string.controls_focus_seekbar, R.string.controls_focus_last};

            for (int i = 0; i < focuses.length; i++) {
                int focus = focuses[i];
                focusOptions.add(UiOptionItem.from(getContext().getString(titles[i]),
                        option -> mPlayerTweaksData.setControlsFocus(focus), mPlayerTweaksData.getControlsFocus() == focus));
            }

            settingsPresenter.appendRadioCategory(getContext().getString(R.string.seekbar_focus), focusOptions);
        }
    }

    public void showStats() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.settings_stats_overlay),
                this::appendStatsRows, mOnFinish);
    }

    public void appendStatsRows(SettingsRows rows) {
        appendHoldStatsCategory(rows);
    }

    /**
     * The Misc options card of the Player settings, in General (was Misc in General)
     */
    public void showMisc() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.settings_misc_options),
                this::appendMiscRows, mOnFinish);
    }

    /**
     * The rows of the panel showMisc shows (see SettingsPanel)
     */
    public void appendMiscRows(SettingsRows settingsPresenter) {
        appendMiscCategory(settingsPresenter);
    }

    /**
     * The Developer options card of the Player settings, in General (was Developer options in General)
     */
    public void showDeveloper() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.player_tweaks),
                this::appendDeveloperRows, mOnFinish);
    }

    /**
     * The rows of the panel showDeveloper shows (see SettingsPanel)
     */
    public void appendDeveloperRows(SettingsRows settingsPresenter) {
        appendDeveloperCategory(settingsPresenter);
    }

    /**
     * The Seek options card of the Player settings (was in General and its Misc)
     */
    public void showSeeks() {
        AppDialogPresenter.instance(getContext()).showPanel(getContext().getString(R.string.settings_seek_options),
                this::appendSeeksRows, mOnFinish);
    }

    /**
     * The rows of the panel showSeeks shows (see SettingsPanel)
     */
    public void appendSeeksRows(SettingsRows settingsPresenter) {
        appendSeekTypeCategory(settingsPresenter);
        appendSeekingPreviewCategory(settingsPresenter);
        AppDialogUtil.appendSeekIntervalDialogItems(getContext(), settingsPresenter, mPlayerData, false);

        // A switch right in the list
        settingsPresenter.appendSingleSwitch(UiOptionItem.from(getContext().getString(R.string.player_number_key_seek),
                option -> mPlayerData.setNumberKeySeekEnabled(option.isSelected()),
                mPlayerData.isNumberKeySeekEnabled()));
        PlaybackRulesDialogs.appendResumeBackRows(getContext(), settingsPresenter);
    }

    private void appendAudioOptionsCategory(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        // Taken by the next video
        AutoDubsData autoDubsData = AutoDubsData.instance(getContext());
        options.add(UiOptionItem.from(getContext().getString(R.string.prevent_auto_dubs),
                getContext().getString(R.string.prevent_auto_dubs_desc),
                option -> autoDubsData.setPreventEnabled(option.isSelected()),
                autoDubsData.isPreventEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.player_audio_focus),
                option -> mPlayerTweaksData.setAudioFocusEnabled(option.isSelected()),
                mPlayerTweaksData.isAudioFocusEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.player_auto_volume),
                option -> mPlayerTweaksData.setPlayerAutoVolumeEnabled(option.isSelected()),
                mPlayerTweaksData.isPlayerAutoVolumeEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.player_time_stretching),
                getContext().getString(R.string.player_time_stretching_desc),
                option -> mPlayerTweaksData.setAudioTimeStretchingEnabled(option.isSelected()),
                mPlayerTweaksData.isAudioTimeStretchingEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.audio_sync_fix),
                getContext().getString(R.string.audio_sync_fix_desc),
                option -> mPlayerTweaksData.setAudioSyncFixEnabled(option.isSelected()),
                mPlayerTweaksData.isAudioSyncFixEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.keep_audio_alive),
                getContext().getString(R.string.keep_audio_alive_desc),
                option -> {
                    mPlayerTweaksData.setKeepAudioAliveEnabled(option.isSelected());
                    AudioKeepAlive.onSettingChanged();
                },
                mPlayerTweaksData.isKeepAudioAliveEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.audio_prefer_drc),
                getContext().getString(R.string.audio_prefer_drc_desc),
                option -> mPlayerData.setDrcPreferred(option.isSelected()),
                mPlayerData.isDrcPreferred()));

        options.add(UiOptionItem.from(getContext().getString(R.string.audio_prefer_voice_boost),
                getContext().getString(R.string.audio_prefer_voice_boost_desc),
                option -> mPlayerData.setVoiceBoostPreferred(option.isSelected()),
                mPlayerData.isVoiceBoostPreferred()));

        options.add(UiOptionItem.from(getContext().getString(R.string.unlock_high_bitrate_audio_formats),
                option -> mPlayerTweaksData.setUnsafeAudioFormatsEnabled(option.isSelected()),
                mPlayerTweaksData.isUnsafeAudioFormatsEnabled()));

        // Alphabetical, as the rows of the panel
        Collator collator = createTitleCollator();
        Collections.sort(options, (option1, option2) -> collator.compare(option1.getTitle().toString(), option2.getTitle().toString()));

        settingsPresenter.appendToggleCategory(getContext().getString(R.string.settings_audio_options), options);
    }

    private void appendOKButtonCategory(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        options.add(UiOptionItem.from(
                getContext().getString(R.string.player_only_ui),
                option -> mPlayerData.setOKButtonBehavior(PlayerData.OK_ONLY_UI),
                mPlayerData.getOKButtonBehavior() == PlayerData.OK_ONLY_UI));

        options.add(UiOptionItem.from(
                getContext().getString(R.string.player_ui_and_pause),
                option -> mPlayerData.setOKButtonBehavior(PlayerData.OK_UI_AND_PAUSE),
                mPlayerData.getOKButtonBehavior() == PlayerData.OK_UI_AND_PAUSE));

        options.add(UiOptionItem.from(
                getContext().getString(R.string.player_only_pause),
                option -> mPlayerData.setOKButtonBehavior(PlayerData.OK_ONLY_PAUSE),
                mPlayerData.getOKButtonBehavior() == PlayerData.OK_ONLY_PAUSE));

        options.add(UiOptionItem.from(
                getContext().getString(R.string.player_toggle_speed),
                option -> mPlayerData.setOKButtonBehavior(PlayerData.OK_TOGGLE_SPEED),
                mPlayerData.getOKButtonBehavior() == PlayerData.OK_TOGGLE_SPEED));

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.player_ok_button_behavior), options);
    }

    /**
     * The button held for 2 seconds for the stats overlay (see PlayerTweaksData#getHoldStatsKey), and the overlay's rows
     */
    private void appendHoldStatsCategory(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();
        int[] keys = {PlayerTweaksData.HOLD_STATS_OFF, PlayerTweaksData.HOLD_STATS_OK, PlayerTweaksData.HOLD_STATS_PLAY_PAUSE};
        int[] titles = {R.string.hold_stats_off, R.string.hold_stats_ok, R.string.hold_stats_play_pause};

        for (int i = 0; i < keys.length; i++) {
            int key = keys[i];
            options.add(UiOptionItem.from(getContext().getString(titles[i]),
                    key != PlayerTweaksData.HOLD_STATS_OFF ? getContext().getString(R.string.hold_stats_key_desc) : null,
                    option -> mPlayerTweaksData.setHoldStatsKey(key),
                    mPlayerTweaksData.getHoldStatsKey() == key));
        }

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.hold_stats), options);

        settingsPresenter.appendSingleSwitch(UiOptionItem.from(getContext().getString(R.string.full_stats),
                getContext().getString(R.string.full_stats_desc),
                option -> mPlayerTweaksData.setFullStatsEnabled(option.isSelected()),
                mPlayerTweaksData.isFullStatsEnabled()));
    }

    @SuppressLint("StringFormatMatches")
    private void appendUIAutoHideCategory(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        options.add(UiOptionItem.from(
                getContext().getString(R.string.option_never),
                option -> mPlayerData.setUiHideTimeoutSec(PlayerData.AUTO_HIDE_NEVER),
                mPlayerData.getUiHideTimeoutSec() == PlayerData.AUTO_HIDE_NEVER));

        for (int i = 1; i <= 15; i++) {
            int timeoutSec = i;
            options.add(UiOptionItem.from(
                    getContext().getString(R.string.ui_hide_timeout_sec, i),
                    option -> mPlayerData.setUiHideTimeoutSec(timeoutSec),
                    mPlayerData.getUiHideTimeoutSec() == i));
        }

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.player_ui_hide_behavior), options);
    }

    /**
     * The seek bar and its preview, on the screen alone while the arrows seek (see PlayerUI#isSeekUiShown): a timeout of their
     * own, in fractions of a second, so they can go sooner than the controls (#177)
     */
    private void appendSeekUIAutoHideCategory(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();
        int timeoutMs = mPlayerData.getSeekUiHideTimeoutMs();

        options.add(UiOptionItem.from(
                getContext().getString(R.string.seek_ui_hide_same_as_controls),
                option -> mPlayerData.setSeekUiHideTimeoutMs(PlayerData.SEEK_UI_HIDE_SAME_AS_CONTROLS),
                timeoutMs == PlayerData.SEEK_UI_HIDE_SAME_AS_CONTROLS));

        options.add(UiOptionItem.from(
                getContext().getString(R.string.option_never),
                option -> mPlayerData.setSeekUiHideTimeoutMs(PlayerData.AUTO_HIDE_NEVER),
                timeoutMs == PlayerData.AUTO_HIDE_NEVER));

        // In the app's language: 0.25 or 0,25
        NumberFormat seconds = NumberFormat.getNumberInstance(LocaleUtility.getCurrentLocale(getContext()));
        seconds.setMaximumFractionDigits(2);

        int[] timeoutsMs = Helpers.range(PlayerData.SEEK_UI_HIDE_STEP_MS, PlayerData.SEEK_UI_HIDE_MAX_MS, PlayerData.SEEK_UI_HIDE_STEP_MS);

        for (int optionMs : timeoutsMs) {
            options.add(UiOptionItem.from(
                    getContext().getString(R.string.ui_hide_timeout_sec, seconds.format(optionMs / 1_000.0)),
                    option -> mPlayerData.setSeekUiHideTimeoutMs(optionMs),
                    timeoutMs == optionMs));
        }

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.player_seek_ui_hide_behavior), options);
    }

    private void appendVideoBufferCategory(SettingsRows settingsPresenter) {
        OptionCategory category = AppDialogUtil.createVideoBufferCategory(getContext());
        settingsPresenter.appendCategory(category);
    }

    private void appendMinVideoHeightCategory(SettingsRows settingsPresenter) {
        settingsPresenter.appendCategory(AppDialogUtil.createMinVideoHeightCategory(getContext()));
    }

    /**
     * How far behind live a stream plays (see LiveEdge), under the Video buffer: on a live stream it's as much as can be loaded ahead.
     * Was "Disable buffer on streams" in the Disable options.
     */
    private void appendLiveBufferCategory(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();
        int savedMs = mPlayerTweaksData.getLiveBufferMs();
        options.add(UiOptionItem.from(getContext().getString(R.string.live_stream_buffer_auto),
                getContext().getString(R.string.live_stream_buffer_auto_desc),
                option -> mPlayerTweaksData.setLiveBufferMs(LiveEdge.AUTO_BUFFER),
                savedMs == LiveEdge.AUTO_BUFFER));

        for (int bufferMs : LiveEdge.BUFFER_CHOICES_MS) {
            int sec = bufferMs / 1_000;
            // The latency modes whose streams play no nearer than it
            int titleResId = 0;
            int descResId = 0;

            switch (bufferMs) {
                case LiveEdge.NORMAL_LATENCY_BUFFER_MS:
                    titleResId = R.string.live_stream_buffer_normal;
                    descResId = R.string.live_stream_buffer_normal_desc;
                    break;
                case LiveEdge.LOW_LATENCY_BUFFER_MS:
                    titleResId = R.string.live_stream_buffer_low;
                    descResId = R.string.live_stream_buffer_low_desc;
                    break;
                case LiveEdge.NEAREST_BUFFER_MS:
                    titleResId = R.string.live_stream_buffer_nearest;
                    descResId = R.string.live_stream_buffer_nearest_desc;
                    break;
            }

            String title = getContext().getResources().getQuantityString(R.plurals.seconds, sec, String.valueOf(sec));
            options.add(UiOptionItem.from(titleResId != 0 ? getContext().getString(titleResId, title) : title,
                    descResId != 0 ? getContext().getString(descResId) : null,
                    option -> mPlayerTweaksData.setLiveBufferMs(bufferMs),
                    // 1 s or no buffer, saved before
                    savedMs != LiveEdge.AUTO_BUFFER && Math.max(savedMs, LiveEdge.NEAREST_BUFFER_MS) == bufferMs));
        }

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.live_stream_buffer), options);
    }

    /**
     * How much a video buffers before it plays (see StartBuffer), from the next one opened
     */
    private void appendStartBufferCategory(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        for (int bufferMs : StartBuffer.CHOICES_MS) {
            int sec = bufferMs / 1_000;
            options.add(UiOptionItem.from(bufferMs == 0 ? getContext().getString(R.string.start_buffer_default)
                            : getContext().getResources().getQuantityString(R.plurals.seconds, sec, String.valueOf(sec)),
                    bufferMs == StartBuffer.MAX_CHOICE_MS ? getContext().getString(R.string.start_buffer_max_desc) : null,
                    option -> mPlayerTweaksData.setStartBufferMs(bufferMs),
                    mPlayerTweaksData.getStartBufferMs() == bufferMs));
        }

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.start_buffer), options);
    }

    private void appendVideoZoomCategory(SettingsRows settingsPresenter) {
        OptionCategory category = AppDialogUtil.createVideoZoomCategory(getContext());
        settingsPresenter.appendCategory(category);
    }

    private void appendAudioFormatsCategory(SettingsRows settingsPresenter) {
        OptionCategory category = AppDialogUtil.createAudioFormatsCategory(getContext());
        settingsPresenter.appendCategory(category);
    }

    private void appendAudioLanguageCategory(SettingsRows settingsPresenter) {
        OptionCategory category = AppDialogUtil.createAudioLanguageCategory(getContext());
        settingsPresenter.appendCategory(category);
    }

    private void appendAudioDelayCategory(SettingsRows settingsPresenter) {
        OptionCategory category = AppDialogUtil.createAudioDelayCategory(getContext());
        settingsPresenter.appendCategory(category);
    }

    private void appendMasterVolumeCategory(SettingsRows settingsPresenter) {
        OptionCategory category = AppDialogUtil.createAudioVolumeCategory(getContext());
        settingsPresenter.appendCategory(category);
    }

    private void appendSeekingPreviewCategory(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        for (int[] pair : new int[][] {
                {R.string.player_seek_preview_none, PlayerData.SEEK_PREVIEW_NONE},
                {R.string.player_seek_preview_single, PlayerData.SEEK_PREVIEW_SINGLE},
                {R.string.player_seek_preview_carousel_slow, PlayerData.SEEK_PREVIEW_CAROUSEL_SLOW},
                {R.string.player_seek_preview_carousel_fast, PlayerData.SEEK_PREVIEW_CAROUSEL_FAST}}) {
            options.add(UiOptionItem.from(getContext().getString(pair[0]),
                    optionItem -> mPlayerData.setSeekPreviewMode(pair[1]),
                    mPlayerData.getSeekPreviewMode() == pair[1]));
        }

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.player_seek_preview), options);
    }

    private void appendRememberSpeedCategory(SettingsRows settingsPresenter) {
        OptionCategory category = AppDialogUtil.createRememberSpeedCategory(getContext());

        settingsPresenter.appendRadioCategory(category.title, category.options);
    }

    private void appendVideoSpeedCategory(SettingsRows settingsPresenter) {
        settingsPresenter.appendSingleButton(UiOptionItem.menu(UiOptionItem.from(getContext().getString(R.string.video_speed), optionItem -> {
            AppDialogPresenter settingsPresenter2 = AppDialogPresenter.instance(getContext());
            settingsPresenter2.appendCategory(AppDialogUtil.createSpeedListCategory(getContext(), null));
            settingsPresenter2.appendCategory(AppDialogUtil.createRememberSpeedCategory(getContext()));
            settingsPresenter2.appendCategory(AppDialogUtil.createSpeedMiscCategory(getContext()));
            settingsPresenter2.showDialog(getContext().getString(R.string.video_speed));
        })));
    }

    private void appendScreenOffTimeoutCategory(SettingsRows settingsPresenter) {
        OptionCategory category = AppDialogUtil.createPlayerScreenOffTimeoutCategory(getContext(), null);

        settingsPresenter.appendRadioCategory(category.title, category.options);
    }

    private void appendPlayerButtonsCategory(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        for (long button : new long[] {
                PlayerTweaksData.PLAYER_BUTTON_AFR,
                PlayerTweaksData.PLAYER_BUTTON_SOUND_OFF,
                PlayerTweaksData.PLAYER_BUTTON_AUDIO_ONLY,
                PlayerTweaksData.PLAYER_BUTTON_AUDIO,
                PlayerTweaksData.PLAYER_BUTTON_STREAM_TYPE,
                PlayerTweaksData.PLAYER_BUTTON_HYPE,
                PlayerTweaksData.PLAYER_BUTTON_VIDEO_ROTATE,
                PlayerTweaksData.PLAYER_BUTTON_VIDEO_FLIP,
                PlayerTweaksData.PLAYER_BUTTON_CHAT,
                PlayerTweaksData.PLAYER_BUTTON_CONTENT_BLOCK,
                PlayerTweaksData.PLAYER_BUTTON_SEEK_INTERVAL,
                PlayerTweaksData.PLAYER_BUTTON_NEXT_FRAME,
                PlayerTweaksData.PLAYER_BUTTON_SHARE,
                PlayerTweaksData.PLAYER_BUTTON_VIDEO_INFO,
                PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS,
                PlayerTweaksData.PLAYER_BUTTON_VIDEO_LINKS,
                PlayerTweaksData.PLAYER_BUTTON_CLOCKS,
                PlayerTweaksData.PLAYER_BUTTON_VIDEO_STATS,
                PlayerTweaksData.PLAYER_BUTTON_PLAYBACK_QUEUE,
                PlayerTweaksData.PLAYER_BUTTON_SCREEN_DIMMING,
                PlayerTweaksData.PLAYER_BUTTON_VIDEO_ZOOM,
                PlayerTweaksData.PLAYER_BUTTON_OPEN_CHANNEL,
                PlayerTweaksData.PLAYER_BUTTON_SEARCH,
                PlayerTweaksData.PLAYER_BUTTON_PIP,
                PlayerTweaksData.PLAYER_BUTTON_VIDEO_SPEED,
                PlayerTweaksData.PLAYER_BUTTON_SUBTITLES,
                PlayerTweaksData.PLAYER_BUTTON_SUBSCRIBE,
                PlayerTweaksData.PLAYER_BUTTON_LIKE,
                PlayerTweaksData.PLAYER_BUTTON_DISLIKE,
                PlayerTweaksData.PLAYER_BUTTON_ADD_TO_PLAYLIST,
                PlayerTweaksData.PLAYER_BUTTON_PLAY_PAUSE,
                PlayerTweaksData.PLAYER_BUTTON_REPEAT_MODE,
                PlayerTweaksData.PLAYER_BUTTON_NEXT,
                PlayerTweaksData.PLAYER_BUTTON_PREVIOUS,
                PlayerTweaksData.PLAYER_BUTTON_HIGH_QUALITY,
                PlayerTweaksData.PLAYER_BUTTON_LIVE
        }) {
            options.add(UiOptionItem.from(getContext().getString(PlayerButtons.getTitle(button)), optionItem -> {
                if (optionItem.isSelected()) {
                    mPlayerTweaksData.setPlayerButtonEnabled(button);
                } else {
                    mPlayerTweaksData.setPlayerButtonDisabled(button);
                }
            }, mPlayerTweaksData.isPlayerButtonEnabled(button)));
        }

        settingsPresenter.appendToggleCategory(getContext().getString(R.string.player_buttons), options);
    }

    private void appendPlayerButtonsOrderButton(SettingsRows settingsPresenter) {
        OptionItem order = UiOptionItem.from(getContext().getString(R.string.player_buttons_order), option -> showPlayerButtonsOrder());
        // Opens a list: its items are found by the settings search (see setPanel)
        order.setMenu(true);
        order.setPanel(this::appendPlayerButtonsOrderRows);
        settingsPresenter.appendSingleButton(order);
    }

    /**
     * The buttons that are on put in order with the remote (see OptionCategory.reorderList), a list for each row of the player of
     * the skin: each player has its own order (see PlayerButtons). Read again each time it's opened.
     */
    private void showPlayerButtonsOrder() {
        AppDialogPresenter dialog = AppDialogPresenter.instance(getContext());
        appendPlayerButtonsOrderRows(dialog);
        dialog.showDialog(getContext().getString(R.string.player_buttons_order));
    }

    private void appendPlayerButtonsOrderRows(SettingsRows dialog) {
        int player = Skins.getTraits().hasModernPlayer() ? PlayerButtons.PLAYER_MODERN : PlayerButtons.PLAYER_CLASSIC;
        List<Long> order = mPlayerTweaksData.getPlayerButtonsOrder(player);
        // The sides of the modern player are mirrored (see ModernControlBar)
        boolean isRtl = getContext().getResources().getConfiguration().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;

        for (PlayerButtons.Row row : PlayerButtons.getRows(player)) {
            List<OptionItem> options = new ArrayList<>();

            // The ones off keep their places between the others (see PlayerTweaksData.setPlayerButtonsOrder)
            for (Long button : order) {
                if (row.buttons.contains(button) && mPlayerTweaksData.isPlayerButtonEnabled(button)) {
                    options.add(UiOptionItem.from(getContext().getString(PlayerButtons.getTitle(button)), null, false, button));
                }
            }

            // None of the row's buttons is on
            if (options.isEmpty()) {
                continue;
            }

            dialog.appendReorderCategory(getContext().getString(row.getTitleResId(isRtl)), options, items -> {
                List<Long> buttons = new ArrayList<>();

                for (OptionItem item : items) {
                    buttons.add((Long) item.getData());
                }

                mPlayerTweaksData.setPlayerButtonsOrder(player, buttons);
            });
        }
    }

    private void appendSeekTypeCategory(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        options.add(UiOptionItem.from(getContext().getString(R.string.player_seek_regular),
                option -> {
                    mPlayerData.setSeekConfirmPauseEnabled(false);
                    mPlayerData.setSeekConfirmPlayEnabled(false);
                },
                !mPlayerData.isSeekConfirmPauseEnabled() && !mPlayerData.isSeekConfirmPlayEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.player_seek_confirmation_pause),
                option -> {
                    mPlayerData.setSeekConfirmPauseEnabled(true);
                    mPlayerData.setSeekConfirmPlayEnabled(false);
                },
                mPlayerData.isSeekConfirmPauseEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.player_seek_confirmation_play),
                option -> {
                    mPlayerData.setSeekConfirmPauseEnabled(false);
                    mPlayerData.setSeekConfirmPlayEnabled(true);
                },
                mPlayerData.isSeekConfirmPlayEnabled()));

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.player_seek_type), options);
    }

    private void appendEndingTimeCategory(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        options.add(UiOptionItem.from(getContext().getString(R.string.option_disabled),
                option -> {
                    mPlayerData.setRemainingTimeEnabled(false);
                    mPlayerData.setEndingTimeEnabled(false);
                },
                !mPlayerData.isRemainingTimeEnabled() && !mPlayerData.isEndingTimeEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.controls_bar_time_remaining),
                option -> {
                    mPlayerData.setRemainingTimeEnabled(true);
                    mPlayerData.setEndingTimeEnabled(false);
                },
                mPlayerData.isRemainingTimeEnabled() && !mPlayerData.isEndingTimeEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.controls_bar_time_ending),
                option -> {
                    mPlayerData.setEndingTimeEnabled(true);
                    mPlayerData.setRemainingTimeEnabled(false);
                },
                mPlayerData.isEndingTimeEnabled() && !mPlayerData.isRemainingTimeEnabled()));

        // Both: "Ends at 12:15 PM • Remaining: 2:35"
        options.add(UiOptionItem.from(getContext().getString(R.string.controls_bar_time_both),
                option -> {
                    mPlayerData.setEndingTimeEnabled(true);
                    mPlayerData.setRemainingTimeEnabled(true);
                },
                mPlayerData.isEndingTimeEnabled() && mPlayerData.isRemainingTimeEnabled()));

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.controls_bar_time), options);
    }

    /**
     * The clock and the ending time in the top right corner of the player (see PlaybackFragment.updateCornerClocks): switches of
     * the panel itself, beside the time of the controls bar
     */
    private void appendCornerClocksRows(SettingsRows settingsPresenter) {
        PlayerClockData clockData = PlayerClockData.instance(getContext());

        settingsPresenter.appendSingleSwitch(UiOptionItem.from(getContext().getString(R.string.player_corner_clock),
                option -> mPlayerData.setGlobalClockEnabled(option.isSelected()),
                mPlayerData.isGlobalClockEnabled()));

        settingsPresenter.appendSingleSwitch(UiOptionItem.from(getContext().getString(R.string.player_corner_date),
                option -> clockData.setDateEnabled(option.isSelected()),
                clockData.isDateEnabled()));

        settingsPresenter.appendSingleSwitch(UiOptionItem.from(getContext().getString(R.string.player_corner_ending_time),
                option -> mPlayerData.setGlobalEndingTimeEnabled(option.isSelected()),
                mPlayerData.isGlobalEndingTimeEnabled()));

        settingsPresenter.appendSingleSwitch(UiOptionItem.from(getContext().getString(R.string.player_corner_clocks_auto_hide),
                option -> clockData.setAutoHideEnabled(option.isSelected()),
                clockData.isAutoHideEnabled()));

        // The button's switch of Button options: auto-hide on or off for the video playing
        settingsPresenter.appendSingleSwitch(UiOptionItem.from(getContext().getString(R.string.player_corner_clocks_button),
                option -> {
                    if (option.isSelected()) {
                        mPlayerTweaksData.setPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_CLOCKS);
                    } else {
                        mPlayerTweaksData.setPlayerButtonDisabled(PlayerTweaksData.PLAYER_BUTTON_CLOCKS);
                    }
                },
                mPlayerTweaksData.isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_CLOCKS)));
    }

    private void appendPixelRatioCategory(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        ArrayList<Pair<String, Float>> pairs = new ArrayList<>();
        pairs.add(new Pair<>("1:1 (16:9 display)", 1.0f));
        pairs.add(new Pair<>("1.11111:1 (16:10 display)", 1.11111f));
        pairs.add(new Pair<>("1.3333:1 (4:3 display)", 1.3333f));
        // There is no display with exact 21:9 proportion???
        //pairs.add(new Pair<>("0.7619:1 (21:9 display)", 0.7619f));
        pairs.add(new Pair<>("0.75:1 (64:27 display)", 0.75f));
        pairs.add(new Pair<>("0.7442:1 (43:18 display)", 0.7442f));
        pairs.add(new Pair<>("0.7407:1 (12:5 display)", 0.7407f));

        for (Pair<String, Float> pair : pairs) {
            options.add(UiOptionItem.from(pair.first,
                    optionItem -> mPlayerTweaksData.setPixelRatio(pair.second),
                    Helpers.floatEquals(mPlayerTweaksData.getPixelRatio(), pair.second)));
        }

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.player_pixel_ratio), options);
    }

    private void appendPlaybackModeCategory(SettingsRows settingsPresenter) {
        OptionCategory category = AppDialogUtil.createPlaybackModeCategory(getContext());
        settingsPresenter.appendCategory(category);
    }

    /**
     * Only with the user's own Data API key (see VideoCategoryManager), the option keeps its state without one
     */
    private void appendMusicAutoplayCategory(SettingsRows settingsPresenter) {
        MusicAutoplayData musicAutoplayData = MusicAutoplayData.instance(getContext());
        List<OptionItem> options = new ArrayList<>();

        OptionItem musicAutoplay = UiOptionItem.from(getContext().getString(R.string.music_autoplay_enable),
                getContext().getString(R.string.music_autoplay_description),
                option -> musicAutoplayData.setEnabled(option.isSelected()),
                musicAutoplayData.isEnabled());
        options.add(musicAutoplay);

        if (!VideoCategoryManager.isAvailable()) {
            musicAutoplay.setEnabled(false);
            OptionItem note = UiOptionItem.from(getContext().getString(R.string.music_autoplay_needs_key));
            note.setNote(true);
            options.add(note);
        }

        settingsPresenter.appendToggleCategory(getContext().getString(R.string.music_autoplay), options);
    }

    /**
     * The clients put in order with the remote (see OptionCategory.reorderList). Read again each time it's opened. The order chosen, the
     * VR clients where they were put even when they aren't asked for want of their sign-in (see MediaServiceData#getChosenClientOrder).
     */
    private void appendClientOrderCategory(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        for (String client : mMediaServiceData.getChosenClientOrder()) {
            options.add(UiOptionItem.from(AppDialogUtil.getClientTitle(getContext(), client), null, false, client));
        }

        settingsPresenter.appendReorderCategory(getContext().getString(R.string.client_order), options, items -> {
            List<String> clients = new ArrayList<>();

            for (OptionItem item : items) {
                clients.add((String) item.getData());
            }

            mMediaServiceData.setClientOrder(clients);
        });
    }

    private void appendPlayerExitCategory(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        for (int[] pair : new int[][] {
                {R.string.app_double_back_exit, GeneralData.EXIT_DOUBLE_BACK},
                {R.string.app_single_back_exit, GeneralData.EXIT_SINGLE_BACK}}) {
            options.add(UiOptionItem.from(getContext().getString(pair[0]),
                    optionItem -> mGeneralData.setPlayerExitShortcut(pair[1]),
                    mGeneralData.getPlayerExitShortcut() == pair[1]));
        }

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.player_exit_shortcut), options);
    }

    private void appendSleepTimerCategory(SettingsRows settingsPresenter) {
        OptionCategory category = AppDialogUtil.createSleepTimerCategory(getContext());
        settingsPresenter.appendCategory(category);
    }

    private void appendMiscCategory(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        options.add(UiOptionItem.from(getContext().getString(R.string.suggestions_horizontally_scrolled),
                option -> mPlayerTweaksData.setSuggestionsHorizontallyScrolled(option.isSelected()),
                mPlayerTweaksData.isSuggestionsHorizontallyScrolled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.dont_resize_video_to_fit_dialog),
                option -> mPlayerTweaksData.setDontResizeVideoToFitDialogEnabled(option.isSelected()),
                mPlayerTweaksData.isDontResizeVideoToFitDialogEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.player_section_playlist),
                option -> mPlayerTweaksData.setSectionPlaylistEnabled(option.isSelected()),
                mPlayerTweaksData.isSectionPlaylistEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.player_chapter_notification2),
                option -> mPlayerTweaksData.setChapterNotificationEnabled(option.isSelected()),
                mPlayerTweaksData.isChapterNotificationEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.search_background_playback),
                option -> mSearchData.setTempBackgroundModeEnabled(option.isSelected()),
                mSearchData.isTempBackgroundModeEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.player_loop_shorts),
                option -> mPlayerTweaksData.setLoopShortsEnabled(option.isSelected()),
                mPlayerTweaksData.isLoopShortsEnabled()));

        //options.add(UiOptionItem.from(getContext().getString(R.string.app_corner_clock),
        //        option -> {
        //            mGeneralData.enableGlobalClock(option.isSelected());
        //            mRestartApp = true;
        //        },
        //        mGeneralData.isGlobalClockEnabled()));
        //
        //options.add(UiOptionItem.from(getContext().getString(R.string.player_corner_clock),
        //        option -> mPlayerData.enableGlobalClock(option.isSelected()),
        //        mPlayerData.isGlobalClockEnabled()));
        //
        //options.add(UiOptionItem.from(getContext().getString(R.string.player_corner_ending_time),
        //        option -> mPlayerData.enableGlobalEndingTime(option.isSelected()),
        //        mPlayerData.isGlobalEndingTimeEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.remember_position_of_live_videos),
                option -> mPlayerTweaksData.setRememberPositionOfLiveVideosEnabled(option.isSelected()),
                mPlayerTweaksData.isRememberPositionOfLiveVideosEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.remember_position_of_shorts),
                option -> mPlayerTweaksData.setRememberPositionOfShortsEnabled(option.isSelected()),
                mPlayerTweaksData.isRememberPositionOfShortsEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.remember_position_of_short_videos),
                option -> mPlayerTweaksData.setRememberPositionOfShortVideosEnabled(option.isSelected()),
                mPlayerTweaksData.isRememberPositionOfShortVideosEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.player_speed_button_old_behavior),
                option -> mPlayerTweaksData.setSpeedButtonOldBehaviorEnabled(option.isSelected()),
                mPlayerTweaksData.isSpeedButtonOldBehaviorEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.player_global_focus),
                getContext().getString(R.string.player_global_focus_desc),
                option -> mPlayerTweaksData.setSyncRowButtonIndexEnabled(option.isSelected()),
                mPlayerTweaksData.isSyncRowButtonIndexEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.player_ui_animations),
                option -> mPlayerTweaksData.setUIAnimationsEnabled(option.isSelected()),
                mPlayerTweaksData.isUIAnimationsEnabled()));

        // See: Utils.updateTooltip
        //options.add(UiOptionItem.from(getContext().getString(R.string.player_show_tooltips) + ": " + getContext().getString(R.string.long_press_for_options),
        //        option -> {
        //            mGeneralData.enableFirstUseTooltip(option.isSelected());
        //            mRestartApp = true;
        //        },
        //        mGeneralData.isFirstUseTooltipEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.player_button_long_click),
                option -> mPlayerTweaksData.setButtonLongClickEnabled(option.isSelected()),
                mPlayerTweaksData.isButtonLongClickEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.queue_respects_playback_mode),
                option -> mPlayerTweaksData.setQueueRespectsPlaybackMode(option.isSelected()),
                mPlayerTweaksData.isQueueRespectsPlaybackMode()));

        settingsPresenter.appendToggleCategory(getContext().getString(R.string.settings_misc_options), options);
    }

    private void appendDeveloperCategory(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        options.add(UiOptionItem.from(getContext().getString(R.string.force_legacy_codecs),
                getContext().getString(R.string.force_legacy_codecs_desc),
                option -> mPlayerData.setLegacyCodecsForced(option.isSelected()),
                mPlayerData.isLegacyCodecsForced()));

        options.add(UiOptionItem.from(getContext().getString(R.string.alt_presets_behavior),
                getContext().getString(R.string.alt_presets_behavior_desc),
                option -> mPlayerTweaksData.setAltPresetsEnabled(option.isSelected()),
                mPlayerTweaksData.isAltPresetsEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.prefer_avc_over_vp9),
                getContext().getString(R.string.prefer_avc_over_vp9_desc),
                option -> mPlayerTweaksData.setAvcOverVp9Preferred(option.isSelected()),
                mPlayerTweaksData.isAvcOverVp9Preferred()));

        options.add(UiOptionItem.from(getContext().getString(R.string.skip_codec_profile_check),
                getContext().getString(R.string.skip_codec_profile_check_desc),
                option -> mPlayerTweaksData.setProfileLevelCheckSkipped(option.isSelected()),
                mPlayerTweaksData.isProfileLevelCheckSkipped()));

        options.add(UiOptionItem.from(getContext().getString(R.string.force_sw_codec),
                getContext().getString(R.string.force_sw_codec_desc),
                option -> mPlayerTweaksData.setSWDecoderForced(option.isSelected()),
                mPlayerTweaksData.isSWDecoderForced()));

        options.add(UiOptionItem.from(getContext().getString(R.string.decoder_fallback),
                getContext().getString(R.string.decoder_fallback_desc),
                option -> mPlayerTweaksData.setDecoderFallbackEnabled(option.isSelected()),
                mPlayerTweaksData.isDecoderFallbackEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.keep_finished_activities),
                option -> mPlayerTweaksData.setKeepFinishedActivityEnabled(option.isSelected()),
                mPlayerTweaksData.isKeepFinishedActivityEnabled()));

        options.add(UiOptionItem.from(getContext().getString(R.string.hide_settings_section),
                option -> {
                    mSidebarService.enableSettingsSection(!option.isSelected());
                    mRestartApp = true;
                },
                !mSidebarService.isSettingsSectionEnabled()));

        // Disabled inside RetrofitHelper
        //options.add(UiOptionItem.from("Prefer IPv4 DNS",
        //        option -> GlobalPreferences.instance(getContext()).preferIPv4Dns(option.isSelected()),
        //        GlobalPreferences.instance(getContext()).isIPv4DnsPreferred()));
        //
        //options.add(UiOptionItem.from("Enable DNS over HTTPS",
        //        option -> GlobalPreferences.instance(getContext()).enableDnsOverHttps(option.isSelected()),
        //        GlobalPreferences.instance(getContext()).isDnsOverHttpsEnabled()));

        // Need to be enabled on older version of ExoPlayer (e.g. 2.10.6).
        // It's because there's no tweaks for modern devices.
        //options.add(UiOptionItem.from("Enable set output surface workaround",
        //        option -> mPlayerTweaksData.enableSetOutputSurfaceWorkaround(option.isSelected()),
        //        mPlayerTweaksData.isSetOutputSurfaceWorkaroundEnabled()));

        settingsPresenter.appendToggleCategory(getContext().getString(R.string.player_tweaks), options);
    }

    /**
     * FIX (fork): Tunneled video playback, in Video (was in Developer options), and the videos it's for, greyed out while it's off
     */
    private void appendTunnelingCategory(SettingsRows settingsPresenter) {
        List<OptionItem> options = new ArrayList<>();

        // On, but suspended on the device after it froze the picture in two runs (see TunnelingFallback): said, and set again, tried again
        // till it freezes once more (see TunnelingFallback#reset, which keeps when)
        boolean isTunnelingSuspended = mPlayerTweaksData.isTunneledPlaybackEnabled() && TunnelingFallback.isSuspended(getContext());
        // Greyed out while the Ambilight fix is on (see lockWhileOtherIsOn)
        OptionItem tunneling = UiOptionItem.from(getContext().getString(R.string.tunneled_video_playback),
                getContext().getString(isTunnelingSuspended ? R.string.tunneled_video_playback_suspended_desc
                        : R.string.tunneled_video_playback_desc),
                option -> {
                    mPlayerTweaksData.setTunneledPlaybackEnabled(option.isSelected());
                    TunnelingFallback.reset(getContext());
                },
                mPlayerTweaksData.isTunneledPlaybackEnabled());
        options.add(tunneling);

        OptionItem label = UiOptionItem.from(getContext().getString(R.string.tunneled_kinds));
        label.setLabel(true);
        options.add(label);

        int[] titles = {R.string.tunneled_kind_uhd_60_hdr, R.string.tunneled_kind_uhd_hdr, R.string.tunneled_kind_uhd_60,
                R.string.tunneled_kind_other};

        for (int i = 0; i < titles.length; i++) {
            int kind = TunneledKinds.KINDS[i];
            OptionItem item = UiOptionItem.from(getContext().getString(titles[i]),
                    option -> mPlayerTweaksData.setTunneled(kind, option.isSelected()), mPlayerTweaksData.isTunneled(kind));
            item.setRequired(tunneling);
            options.add(item);
        }

        lockWhileOtherIsOn(tunneling, mPlayerTweaksData.isTextureViewEnabled(), R.string.ambilight_ratio_fix, options,
                R.string.settings_player, R.string.settings_general, R.string.settings_fix_options);

        settingsPresenter.appendToggleCategory(getContext().getString(R.string.settings_tunneling), options);
    }

    /**
     * The Ambilight fix (the video in a TextureView) and Tunneled video playback (shown on a SurfaceView only) aren't on together: the
     * one off is greyed out while the other is on (see AppDialogUtil#lockWhileOtherIsOn), in two panels. Both on, from before, the
     * video isn't tunneled (see ExoPlayerController#isTunnelingAllowed).
     *
     * @param otherTitleId the other's title
     * @param otherPathIds the titles of where the other is
     */
    private void lockWhileOtherIsOn(OptionItem item, boolean isOtherOn, int otherTitleId, List<OptionItem> options, int... otherPathIds) {
        AppDialogUtil.lockWhileOtherIsOn(getContext(), item, isOtherOn, getContext().getString(otherTitleId),
                AppDialogUtil.settingsPath(getContext(), otherPathIds), options);
    }
}
