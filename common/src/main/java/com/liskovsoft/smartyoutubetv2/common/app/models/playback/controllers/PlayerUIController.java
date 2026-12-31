package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.googlecommon.common.helpers.ServiceHelper;
import com.liskovsoft.mediaserviceinterfaces.MediaItemService;
import com.liskovsoft.mediaserviceinterfaces.ServiceManager;
import com.liskovsoft.mediaserviceinterfaces.data.Collaborator;
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata;
import com.liskovsoft.mediaserviceinterfaces.data.MediaSubtitle;
import com.liskovsoft.mediaserviceinterfaces.data.NotificationState;
import com.liskovsoft.mediaserviceinterfaces.data.PlaylistInfo;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.KeyHelpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.locale.LocaleUtility;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.BasePlayerController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerConstants;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerUI;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.BusyState;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCallback;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.ChannelPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.SearchPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.CollaboratorsPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.HypePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu.VideoMenuPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.dialogs.menu.VideoMenuPresenter.VideoMenuCallback;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.settings.AutoFrameRateSettingsPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlayerCommands;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.Plays;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.VideoStart;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.VideoStarts;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.StyledCaptions;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.ExoFormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.MediaTrack;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.SubtitleTrack;
import com.liskovsoft.smartyoutubetv2.common.misc.ChildModeManager;
import com.liskovsoft.smartyoutubetv2.common.misc.DescriptionTimestamps;
import com.liskovsoft.smartyoutubetv2.common.misc.DescriptionTimestamps.Timestamp;
import com.liskovsoft.smartyoutubetv2.common.misc.DescriptionVideoLinks;
import com.liskovsoft.smartyoutubetv2.common.misc.DescriptionVideoLinks.VideoLink;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.smartyoutubetv2.common.misc.MusicAutoplayManager;
import com.liskovsoft.smartyoutubetv2.common.misc.PlayerKeyTranslator;
import com.liskovsoft.smartyoutubetv2.common.misc.ScreensaverManager;
import com.liskovsoft.smartyoutubetv2.common.misc.SubscriptionsManager;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerClockData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.prefs.SearchData;
import com.liskovsoft.smartyoutubetv2.common.prefs.SecondSubtitlesData;
import com.liskovsoft.smartyoutubetv2.common.utils.AppDialogUtil;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;
import com.liskovsoft.youtubeapi.actions.ActionsServiceWrapper;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;
import com.liskovsoft.youtubeapi.service.YouTubeSignInService;
import io.reactivex.Observable;
import io.reactivex.disposables.Disposable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

public class PlayerUIController extends BasePlayerController {
    private static final String TAG = PlayerUIController.class.getSimpleName();
    private static final long SUGGESTIONS_RESET_TIMEOUT_MS = 500;
    /**
     * Of "English (auto-generated)", YouTube's last parenthesis (half or full width, e.g. "英语（自动生成）"): the language's name left
     */
    private static final Pattern AUTO_NAME_SUFFIX = Pattern.compile("\\s*[(（][^()（）]*[)）]\\s*$");
    private final Handler mHandler;
    private final MediaItemService mMediaItemService;
    private SuggestionsController mSuggestionsController;
    private SubtitlesLookupController mSubtitlesLookupController;
    private SecondSubtitlesController mSecondSubtitlesController;
    /**
     * The subtitle list shown last (see showSubtitleList), and whether it's of the automatic ones: shown again when subtitles
     * come while it's shown (see onSubtitlesFound)
     */
    private OptionCategory mShownSubtitleList;
    private boolean mIsShownSubtitleListAuto;
    /**
     * Of the subtitle list shown: its rows' titles, and the one it shows checked (see refreshSubtitleList)
     */
    private List<String> mShownSubtitleTitles;
    @Nullable
    private String mShownSubtitleChecked;
    /**
     * The subtitles the player had last, as the subtitles dialog or a list in it opened (see getDialogSubtitleFormats)
     */
    @Nullable
    private List<FormatItem> mDialogSubtitleFormats;
    /**
     * Of mOriginalSubtitlesVideoId's formats, its subtitles in the language it was made in (see MediaSubtitle#isOriginal), null for
     * none: the "Original language" row says their language (see getOriginalSubtitlesTitle)
     */
    @Nullable
    private MediaSubtitle mOriginalSubtitles;
    @Nullable
    private String mOriginalSubtitlesVideoId;
    private List<PlaylistInfo> mPlaylistInfos;
    private Disposable mPlaylistInfosAction;
    private boolean mEngineReady;
    private boolean mDebugViewEnabled;
    private boolean mIsMetadataLoaded;
    /**
     * The player video, once a load of its metadata failed and none answered: the rating and Subscribe work without it (see
     * onMetadataFailed)
     */
    @Nullable
    private String mMetadataFailedVideoId;
    private int mRatingCount; // the like and dislike presses
    private int mFailedRating; // the latest of the presses that failed
    private MediaItemMetadata mMetadata; // the player video's
    private int mConfirmedLikeStatus = -1; // the last rating YouTube took of the player video, -1 none
    private long mOverlayHideTimeMs;
    private final Runnable mSuggestionsResetHandler = () -> {
        if (getPlayer() == null) {
            return;
        }
        getPlayer().resetSuggestedPosition();
    };
    private final Runnable mUiAutoHideHandler = () -> {
        if (getPlayer() == null) {
            return;
        }

        // Playing the video and dialog overlay isn't shown
        if (getPlayer().isPlaying() && !getAppDialogPresenter().isDialogShown()) {
            if (getPlayer().isControlsShown()) { // don't hide when suggestions is shown
                getPlayer().showOverlay(false);
                mOverlayHideTimeMs = System.currentTimeMillis();
            }
        } else {
            // in seeking state? doing recheck...
            enableUiAutoHideTimeout();
        }
    };
    private final Runnable mSetSubtitleButtonState = this::setSubtitleButtonState;
    private final Runnable mSetPlaylistAddButtonState = this::setPlaylistAddButtonState;

    public PlayerUIController() {
        mHandler = new Handler(Looper.getMainLooper());

        ServiceManager service = YouTubeServiceManager.instance();
        mMediaItemService = service.getMediaItemService();
    }

    @Override
    public void onInit() {
        mSuggestionsController = getController(SuggestionsController.class);
        mSubtitlesLookupController = getController(SubtitlesLookupController.class);
        mSecondSubtitlesController = getController(SecondSubtitlesController.class);

        if (getPlayer() != null) {
            // Could be set once per activity creation (view layout stuff)
            getPlayer().setResizeMode(getPlayerData().getResizeMode());
            getPlayer().setZoomPercents(getPlayerData().getZoomPercents());
            getPlayer().setAspectRatio(getPlayerData().getAspectRatio());
            getPlayer().setRotationAngle(getPlayerData().getRotationAngle());
            // Saved, and shown mirrored again when the player opens: it wasn't, and the button's first press only turned the saved one off
            getPlayer().setVideoFlipEnabled(getPlayerData().isVideoFlipEnabled());
        }
    }

    @Override
    public void onNewVideo(Video item) {
        enableUiAutoHideTimeout();

        if (item != null && !item.equals(getVideo())) {
            mIsMetadataLoaded = false; // metadata isn't loaded yet at this point
            mMetadataFailedVideoId = null;
            // Of the video before: a press of this one that fails, without the metadata, would show it (see setYouTubeLikeButtons)
            mConfirmedLikeStatus = -1;
            resetButtonStates();
        }
    }

    @Override
    public void onControlsShown(boolean shown) {
        disableUiAutoHideTimeout();

        if (shown) {
            enableUiAutoHideTimeout();
        }
    }

    /**
     * The seek bar and its preview hide the time picked for them after the seek ends, not after the key that started it, and the
     * controls they turn back into get their own time again
     */
    @Override
    public void onSeekUiChanged() {
        if (getPlayer() == null || !getPlayer().isOverlayShown()) {
            return;
        }

        enableUiAutoHideTimeout();
    }

    @Override
    public boolean onKeyDown(int keyCode) {
        disableUiAutoHideTimeout();
        disableSuggestionsResetTimeout();

        if (getPlayer() == null) {
            return false;
        }

        boolean isHandled = handleBackKey(keyCode) || handleMenuKey(keyCode) ||
                handleConfirmKey(keyCode) || handleStopKey(keyCode) || handleNumKeys(keyCode) ||
                handlePlayPauseKey(keyCode) || handleNextFrameKey(keyCode) || handleLeftRightSkip(keyCode) || handleUpDownSkip(keyCode) ||
                handleUpSkip(keyCode);

        if (isHandled) {
            return true; // don't show UI
        }

        enableUiAutoHideTimeout();

        return false;
    }

    private void onSubtitleClicked(int buttonState) {
        if (getPlayer() == null) {
            return;
        }

        boolean enabled = buttonState == PlayerUI.BUTTON_ON;

        // First run
        if (FormatItem.SUBTITLE_NONE.equals(getPlayerData().getLastSubtitleFormat())) {
            onSubtitleLongClicked();
            return;
        }

        // Only default in the list
        if (getPlayer().getSubtitleFormats() == null || getPlayer().getSubtitleFormats().size() == 1) {
            // Not known yet whether there are others (see SubtitlesLookupController): the lists show it
            if (mSubtitlesLookupController.getBusyState().isBusy()) {
                onSubtitleLongClicked();
            }

            return;
        }

        FormatItem matchedFormat = null;
        List<FormatItem> formats = getPlayer().getSubtitleFormats();

        for (FormatItem item : getPlayerData().getLastSubtitleFormats()) {
            if (isOffered(formats, item)) {
                matchedFormat = item;
                break;
            }
        }

        // Match found
        if (matchedFormat != null) {
            FormatItem format = enabled ? FormatItem.SUBTITLE_NONE : matchedFormat;
            onSubtitlesPicked(format);
            getPlayer().setFormat(format);
            getPlayerData().setFormat(format);
            getPlayer().setButtonState(R.id.lb_control_closed_captioning, !FormatItem.SUBTITLE_NONE.equals(matchedFormat) && !enabled ? PlayerUI.BUTTON_ON : PlayerUI.BUTTON_OFF);
            enableSubtitleForChannel(!enabled);
        } else {
            // Match not found
            onSubtitleLongClicked();
        }
    }

    /**
     * The video has the subtitles picked: "Original language" (see FormatItem#SUBTITLE_ORIGINAL) when it has subtitles in the language
     * it was made in
     */
    private static boolean isOffered(@Nullable List<FormatItem> formats, @Nullable FormatItem format) {
        if (formats == null || format == null) {
            return false;
        }

        return SubtitleTrack.isOriginalChoice(format.getLanguage()) ? FormatItem.findOriginalSubtitles(formats, format) != null
                : formats.contains(format);
    }

    /**
     * The user picked the subtitles of the video, on or off: a command of the player's (see PlayerCommands#onSubtitles), and over the
     * error fixer's off for the video (see PlayerData#setSubtitlesOffFor)
     */
    private void onSubtitlesPicked(FormatItem format) {
        Video video = getVideo();
        PlaybackView player = getPlayer(); // read once: a weak reference (see getDialogSubtitleFormats)
        boolean isOn = format != null && !FormatItem.SUBTITLE_NONE.equals(format) && !format.isDefault();
        PlayerCommands.onSubtitles(PlayerCommands.SOURCE_APP, isOn, player != null ? player.getPositionMs() : -1);

        if (video != null) {
            getPlayerData().clearSubtitlesOffFor(video.videoId);
        }
    }

    private void onSubtitleLongClicked() {
        if (getPlayer() == null) {
            return;
        }

        fitVideoIntoDialog();

        mDialogSubtitleFormats = getPlayer().getSubtitleFormats();

        String subtitlesOrigCategoryTitle = getContext().getString(R.string.subtitle_category_title);
        String subtitlesAutoCategoryTitle = subtitlesOrigCategoryTitle + " (" + getContext().getString(R.string.autogenerated) + ")";

        AppDialogPresenter settingsPresenter = getAppDialogPresenter();

        settingsPresenter.appendSingleButton(UiOptionItem.from(subtitlesOrigCategoryTitle, optionItem -> showSubtitleList(false)));
        settingsPresenter.appendSingleButton(UiOptionItem.from(subtitlesAutoCategoryTitle, optionItem -> showSubtitleList(true)));
        settingsPresenter.appendSingleButton(UiOptionItem.from(getContext().getString(R.string.second_subtitles),
                getSecondSubtitlesName(), this::showSecondSubtitleList));

        settingsPresenter.appendSingleSwitch(AppDialogUtil.createSubtitleChannelOption(getContext()));
        settingsPresenter.appendSingleSwitch(AppDialogUtil.createSentenceSubtitlesOption(getContext()));
        settingsPresenter.appendSingleSwitch(AppDialogUtil.createCaptionStylesOption(getContext(),
                isSubtitleSelected() && StyledCaptions.isTrackStyled()));
        settingsPresenter.appendSingleSwitch(AppDialogUtil.createMuteCensoredWordsOption(getContext()));

        OptionCategory stylesCategory = AppDialogUtil.createSubtitleStylesCategory(getContext());
        settingsPresenter.appendRadioCategory(stylesCategory.title, stylesCategory.options);

        OptionCategory sizeCategory = AppDialogUtil.createSubtitleSizeCategory(getContext());
        settingsPresenter.appendRadioCategory(sizeCategory.title, sizeCategory.options);

        OptionCategory positionCategory = AppDialogUtil.createSubtitlePositionCategory(getContext());
        settingsPresenter.appendRadioCategory(positionCategory.title, positionCategory.options);

        settingsPresenter.showDialog(subtitlesOrigCategoryTitle, mSetSubtitleButtonState);
    }

    /**
     * The video's own subtitles, or the automatic ones and their translations. "Subtitles disabled" is tentative while another
     * client is asked for subtitles the client's answer left out: its row shows a spinner till it's known (see
     * SubtitlesLookupController).
     */
    private void showSubtitleList(boolean isAuto) {
        if (getPlayer() == null) {
            return;
        }

        String origTitle = getContext().getString(R.string.subtitle_category_title);
        String title = isAuto ? origTitle + " (" + getContext().getString(R.string.autogenerated) + ")" : origTitle;
        List<OptionItem> options = createSubtitleOptions(isAuto);
        OptionCategory list = OptionCategory.radioList(title, options);
        AppDialogPresenter settingsPresenter = getAppDialogPresenter();
        settingsPresenter.appendCategory(list);
        settingsPresenter.showDialog();
        mShownSubtitleList = list;
        mIsShownSubtitleListAuto = isAuto;
        mShownSubtitleTitles = getTitles(options);
        mShownSubtitleChecked = getCheckedTitle(options);
    }

    /**
     * The languages the second subtitles can be in, shown under the subtitles (see SecondSubtitlesController)
     *
     * @param button the button that shows the list: it says the language picked
     */
    private void showSecondSubtitleList(OptionItem button) {
        SecondSubtitlesData data = SecondSubtitlesData.instance(getContext());
        String picked = data.getLanguage();
        List<OptionItem> options = new ArrayList<>();
        options.add(UiOptionItem.from(getContext().getString(R.string.modern_off), option -> pickSecondSubtitles(null, null, button),
                picked == null));
        boolean isListed = false;

        for (SecondSubtitlesController.Language language : mSecondSubtitlesController.getLanguages()) {
            boolean isPicked = language.code.equals(picked);
            isListed |= isPicked;
            options.add(UiOptionItem.from(language.name, option -> pickSecondSubtitles(language.code, language.name, button), isPicked));
        }

        // Picked on a video that had it: still picked, for the videos that have it
        if (picked != null && !isListed) {
            String name = data.getName() != null ? data.getName() : picked;
            options.add(1, UiOptionItem.from(name, option -> pickSecondSubtitles(picked, name, button), true));
        }

        AppDialogPresenter settingsPresenter = getAppDialogPresenter();
        settingsPresenter.appendCategory(OptionCategory.radioList(getContext().getString(R.string.second_subtitles), options));
        settingsPresenter.showDialog();
    }

    private void pickSecondSubtitles(@Nullable String language, @Nullable String name, OptionItem button) {
        SecondSubtitlesData.instance(getContext()).setLanguage(language, name);
        button.setDescription(getSecondSubtitlesName());
    }

    /**
     * The language of the second subtitles, or "Off"
     */
    private String getSecondSubtitlesName() {
        String name = SecondSubtitlesData.instance(getContext()).getName();
        String language = SecondSubtitlesData.instance(getContext()).getLanguage();

        return language == null ? getContext().getString(R.string.modern_off) : name != null ? name : language;
    }

    /**
     * The player's subtitles, or without its engine the ones it had last: the opaque dialog of some Android 8.0 devices
     * (see MainApplication#getDialogClass) stops the player's screen, and that releases the engine with its tracks. The lists came
     * empty then, and picking "Subtitles" did nothing (SmartTube #6701). Only without the engine: one that has no tracks yet is
     * loading another video.
     */
    @Nullable
    private List<FormatItem> getDialogSubtitleFormats() {
        PlaybackView player = getPlayer(); // read once: a weak reference, and the screen stopped may be destroyed

        if (player != null && player.isEngineInitialized()) {
            mDialogSubtitleFormats = player.getSubtitleFormats();
        } else if (mDialogSubtitleFormats != null) {
            // Made again: a format tells whether its track was checked when it was made, and one may have been picked since
            List<FormatItem> formats = new ArrayList<>();

            for (FormatItem format : mDialogSubtitleFormats) {
                formats.add(ExoFormatItem.from(format.getTrack()));
            }

            mDialogSubtitleFormats = formats;
        }

        return mDialogSubtitleFormats;
    }

    /**
     * The player checks the track picked, but not without its engine: it takes the pick once it's back (see
     * VideoStateController#restoreSubtitleFormat). Till then the lists show it checked by this.
     */
    private void checkDialogSubtitleFormat(FormatItem picked) {
        PlaybackView player = getPlayer();

        if (player != null && player.isEngineInitialized() || mDialogSubtitleFormats == null) {
            return;
        }

        FormatItem shown = SubtitleTrack.isOriginalChoice(picked.getLanguage())
                ? FormatItem.findOriginalSubtitles(mDialogSubtitleFormats, picked) : picked;
        MediaTrack shownTrack = FormatItem.toMediaTrack(shown);

        for (FormatItem format : mDialogSubtitleFormats) {
            MediaTrack track = format.getTrack();
            track.isSelected = track == shownTrack;
        }
    }

    /**
     * The rows of a subtitle list, as the player has the tracks now (see getDialogSubtitleFormats)
     */
    @VisibleForTesting
    List<OptionItem> createSubtitleOptions(boolean isAuto) {
        List<FormatItem> allFormats = getDialogSubtitleFormats();
        List<FormatItem> formats = Helpers.filter(allFormats,
                value -> value.isDefault() || SubtitleTrack.isAuto(value.getLanguage()) == isAuto);
        reorderSubtitles(formats);
        OptionCallback onPicked = option -> {
            FormatItem format = UiOptionItem.toFormat(option);
            onSubtitlesPicked(format);
            enableSubtitleForChannel(!format.isDefault());

            // The player's view gone meanwhile (the list is an activity of its own, see PlaybackPresenter#getPlayer): the pick is
            // still saved, for the next video
            PlaybackView player = getPlayer();

            if (player != null) {
                player.setFormat(format);
            }

            getPlayerData().setFormat(format);
            checkDialogSubtitleFormat(format);
            // Checked in the list shown already: the player taking it isn't a change to show again (see refreshSubtitleList)
            mShownSubtitleChecked = String.valueOf(option.getTitle());
        };
        List<OptionItem> options = UiOptionItem.from(formats, onPicked, getContext().getString(R.string.subtitles_disabled));
        retitleAutoDubs(options, onPicked);
        addOriginalOption(options, allFormats, isAuto, onPicked);
        markTentative(options, mSubtitlesLookupController.getBusyState());

        return options;
    }

    /**
     * "English (auto-dub)": the transcript of an auto-dubbed audio track (see SubtitleTrack#isAutoDub), which YouTube names "English
     * (auto-generated)" as it does the video's own auto-generated subtitles
     */
    private void retitleAutoDubs(@Nullable List<OptionItem> options, OptionCallback onPicked) {
        if (options == null) {
            return;
        }

        for (int i = 0; i < options.size(); i++) {
            FormatItem format = UiOptionItem.toFormat(options.get(i));
            MediaTrack track = format != null ? format.getTrack() : null;

            if (track == null || !SubtitleTrack.isAutoDub(track.format) || format.getTitle() == null) {
                continue;
            }

            String language = AUTO_NAME_SUFFIX.matcher(format.getTitle()).replaceFirst("");
            String title = getContext().getString(R.string.subtitle_auto_dub, language.isEmpty() ? format.getTitle() : language);
            options.set(i, UiOptionItem.from(format, title, format.isSelected(), onPicked));
        }
    }

    /**
     * "Original language · Russian": of every video, its subtitles in the language it was made in, whichever video plays: in
     * "Subtitles" the uploaded ones (see FormatItem#SUBTITLE_ORIGINAL), in "Subtitles (autogenerated)" the auto-generated ones (see
     * FormatItem#SUBTITLE_ORIGINAL_AUTO). Under "Subtitles disabled", in place of the row of the subtitles it shows on this video (one
     * row for them, not two "Russian"), checked when they play. Not for a video whose language isn't known, nor in a list without
     * subtitles of its kind in it.
     *
     * @param isAuto the list is "Subtitles (autogenerated)" (see #showSubtitleList)
     */
    private void addOriginalOption(@Nullable List<OptionItem> options, @Nullable List<FormatItem> formats, boolean isAuto,
                                   OptionCallback onPicked) {
        FormatItem choice = isAuto ? FormatItem.SUBTITLE_ORIGINAL_AUTO : FormatItem.SUBTITLE_ORIGINAL;
        FormatItem original = FormatItem.findOriginalSubtitles(formats, choice);
        // Of the other kind when the video has none of this one (see MediaSubtitle#isOriginal): that list's row. Auto-generated ones are
        // named with the translate marker (see CaptionTrack#toName), as the lists are split.
        boolean isOfList = original != null && SubtitleTrack.isAuto(original.getLanguage()) == isAuto;
        String title = isOfList ? getOriginalSubtitlesTitle() : null;

        if (options == null || title == null) {
            return;
        }

        // The very row of the track (the list's formats are the player's, see createSubtitleOptions): the fuzzy equals would take others
        for (int i = 0; i < options.size(); i++) {
            if (UiOptionItem.toFormat(options.get(i)) == original) {
                options.remove(i);
                break;
            }
        }

        int index = 0;

        for (int i = 0; i < options.size(); i++) {
            FormatItem format = UiOptionItem.toFormat(options.get(i));

            if (format != null && format.isDefault()) {
                index = i + 1;
                break;
            }
        }

        options.add(index, UiOptionItem.from(choice, title, original.isSelected(), onPicked));
    }

    /**
     * "Original language · Russian". Null while the video's formats with them aren't known (see onFormatInfo).
     */
    @Nullable
    private String getOriginalSubtitlesTitle() {
        Video video = getVideo();
        MediaSubtitle subtitles = video != null && Helpers.equals(video.videoId, mOriginalSubtitlesVideoId) ? mOriginalSubtitles : null;
        String languageCode = subtitles != null ? subtitles.getLanguageCode() : null;

        if (languageCode == null || languageCode.isEmpty()) {
            return null;
        }

        String language = toLanguageName(languageCode, LocaleUtility.getCurrentLocale(getContext()));

        return getContext().getString(R.string.subtitle_original, language);
    }

    /**
     * "Russian" of "ru", "English" of "en-GB": in the app's language, as the audio languages are (see
     * AppDialogUtil#createAudioLanguageCategory). The code itself when the device doesn't know it.
     */
    private static String toLanguageName(String languageCode, Locale displayLocale) {
        String primary = languageCode.split("[-_]")[0];
        String name = new Locale(primary).getDisplayLanguage(displayLocale);

        if (name == null || name.isEmpty() || name.equalsIgnoreCase(primary)) {
            return languageCode;
        }

        return name.substring(0, 1).toUpperCase(displayLocale) + name.substring(1);
    }

    /**
     * Call before the player opens the video, after SubtitlesLookupController's (the subtitles it found are in the format info then):
     * the video's subtitles in the language it was made in, for the "Original language" row (see getOriginalSubtitlesTitle)
     */
    public void onFormatInfo(Video video, MediaItemFormatInfo formatInfo) {
        mOriginalSubtitlesVideoId = video.videoId;
        mOriginalSubtitles = null;
        List<MediaSubtitle> subtitles = formatInfo.getSubtitles();

        if (subtitles == null) {
            return;
        }

        // Either: they're in one language (see VideoInfo#markOriginalTrack)
        for (MediaSubtitle subtitle : subtitles) {
            if (subtitle != null && (subtitle.isOriginal() || subtitle.isOriginalAuto())) {
                mOriginalSubtitles = subtitle;
                return;
            }
        }
    }

    /**
     * "Subtitles disabled" (the default) shows the spinner of the lookup (see SubtitlesLookupController#getBusyState). Every time,
     * not only while it runs: the row keeps the spinner's room in both states, so nothing moves when it ends.
     */
    @VisibleForTesting
    static void markTentative(@Nullable List<OptionItem> options, BusyState lookup) {
        if (options == null) {
            return;
        }

        for (OptionItem option : options) {
            FormatItem format = UiOptionItem.toFormat(option);

            if (format != null && format.isDefault()) {
                option.setBusyState(lookup);
            }
        }
    }

    /**
     * Subtitles the client's answer left out were found, and the player has them now (see SubtitlesLookupController): a subtitle
     * list shown, which had only "Subtitles disabled", is shown again with them
     */
    void onSubtitlesFound() {
        refreshSubtitleList();
    }

    @Override
    public void onTrackChanged(FormatItem track) {
        // The player took another subtitle track after the list was built: e.g. the saved one, restored once the tracks are in the
        // player (see VideoStateController#restoreSubtitleFormat). The list built when the subtitles found came checked "Subtitles
        // disabled" while English showed.
        if (track != null && track.getType() == FormatItem.TYPE_SUBTITLE) {
            refreshSubtitleList();
        }
    }

    /**
     * The subtitle list shown (see showSubtitleList) is shown again when the player's tracks now differ from its rows: other titles,
     * or another checked than the one it shows (the one it was built with, or the user's pick in it). The titles in any order: a pick
     * puts its language first (see reorderSubtitles), and the list it was picked in isn't built again for that.
     */
    private void refreshSubtitleList() {
        OptionCategory shown = mShownSubtitleList;

        if (shown == null || getPlayer() == null || !getAppDialogPresenter().isListShown(shown)) {
            return;
        }

        List<OptionItem> fresh = createSubtitleOptions(mIsShownSubtitleListAuto);

        if (getTitles(fresh).equals(mShownSubtitleTitles) && Helpers.equals(getCheckedTitle(fresh), mShownSubtitleChecked)) {
            return;
        }

        getAppDialogPresenter().goBack();
        showSubtitleList(mIsShownSubtitleListAuto);
    }

    /**
     * Sorted
     */
    @VisibleForTesting
    static List<String> getTitles(@Nullable List<OptionItem> options) {
        List<String> titles = new ArrayList<>();

        if (options != null) {
            for (OptionItem option : options) {
                titles.add(String.valueOf(option.getTitle()));
            }
        }

        Collections.sort(titles);

        return titles;
    }

    /**
     * Null for none
     */
    @VisibleForTesting
    @Nullable
    static String getCheckedTitle(@Nullable List<OptionItem> options) {
        if (options != null) {
            for (OptionItem option : options) {
                if (option.isSelected()) {
                    return String.valueOf(option.getTitle());
                }
            }
        }

        return null;
    }

    private void onPlaylistAddClicked() {
        fitVideoIntoDialog();

        if (mPlaylistInfos == null) {
            AppDialogUtil.showAddToPlaylistDialog(getContext(), getVideo(),
                    null);
        } else {
            AppDialogUtil.showAddToPlaylistDialog(getContext(), getVideo(),
                    null, mPlaylistInfos, mSetPlaylistAddButtonState);
        }
    }

    private void onDebugInfoClicked(int buttonState) {
        if (getPlayer() == null) {
            return;
        }

        boolean enabled = buttonState == PlayerUI.BUTTON_ON;

        mDebugViewEnabled = !enabled;
        showDebugInfo();
    }

    @Override
    public void onEngineInitialized() {
        if (getPlayer() == null) {
            return;
        }

        mEngineReady = true;

        if (isEmbedPlayer()) {
            return;
        }

        // Activate debug infos/show ui after engine restarting (buffering, sound shift, error?).
        showDebugInfo();

        if (getPlayerTweaksData().isScreenOffTimeoutEnabled() || getPlayerTweaksData().isBootScreenOffEnabled()) {
            prepareScreenOff();
            applyScreenOff(PlayerUI.BUTTON_OFF);
            applyScreenOffTimeout(PlayerUI.BUTTON_OFF);
        }
    }

    @Override
    public void onVideoLoaded(Video item) {
        if (getPlayer() == null) {
            return;
        }

        getPlayer().updateEndingTime();
        applySoundOffButtonState();
        applyAudioOnlyButtonState();
        applyFlipButtonState();
    }

    @Override
    public void onSeekEnd() {
        if (getPlayer() == null) {
            return;
        }

        getPlayer().updateEndingTime();
    }

    @Override
    public void onPlay() {
        updateEndingTimeOnStateChange();
        loadLargeStoryboard();
    }

    /**
     * Not while the video starts: its request would run beside the start's own
     */
    private void loadLargeStoryboard() {
        PlaybackView player = getPlayer(); // read once: a weak reference

        if (player == null || !mIsMetadataLoaded || !player.isPlaying()
                || getPlayerData().getSeekPreviewMode() == PlayerData.SEEK_PREVIEW_NONE) {
            return;
        }

        player.loadLargeStoryboard();
    }

    @Override
    public void onPause() {
        updateEndingTimeOnStateChange();
    }

    @Override
    public void onBuffering() {
        updateEndingTimeOnStateChange();
    }

    /**
     * Paused or buffering, the ending time moves with the clock, while playing it stands still
     */
    private void updateEndingTimeOnStateChange() {
        PlaybackView player = getPlayer(); // read once: a weak reference

        if (player == null) {
            return;
        }

        player.updateEndingTime();
    }

    @Override
    public void onViewResumed() {
        if (getPlayer() == null) {
            return;
        }

        // Reset temp mode.
        getSearchData().setTempBackgroundModeClass(null);

        // Activate debug infos when restoring after PIP.
        showDebugInfo();
        getPlayer().showSubtitles(true);

        // Maybe dialog just closed. Reset timeout just in case.
        enableUiAutoHideTimeout();
        applySoundOffButtonState();
        applyAudioOnlyButtonState();
        applyAfrButtonState();
    }

    @Override
    public void onViewPaused() {
        if (getPlayer() != null && getPlayer().isInPIPMode()) {
            // UI couldn't be properly displayed in PIP mode
            getPlayer().showOverlay(false);
            getPlayer().showDebugInfo(false);
            getPlayer().setButtonState(R.id.action_video_stats, PlayerUI.BUTTON_OFF);
            getPlayer().showSubtitles(false);
        }
    }

    private void resetButtonStates() {
        if (getPlayer() == null) {
            return;
        }

        getPlayer().setButtonState(R.id.action_thumbs_up, PlayerUI.BUTTON_OFF);
        getPlayer().setButtonState(R.id.action_thumbs_down, PlayerUI.BUTTON_OFF);
        getPlayer().setChannelIcons(null);
        getPlayer().setButtonState(R.id.action_playlist_add, PlayerUI.BUTTON_OFF);
        getPlayer().setButtonState(R.id.lb_control_closed_captioning, PlayerUI.BUTTON_OFF);
        getPlayer().setButtonState(R.id.action_video_speed, PlayerUI.BUTTON_OFF);
        getPlayer().setButtonState(R.id.action_chat, PlayerUI.BUTTON_OFF);
        getPlayer().setButtonState(R.id.action_subscribe, PlayerUI.BUTTON_OFF);
        // The clocks button is for that video only: the next one starts with the setting
        applyClocksAutoHide(PlayerClockData.instance(getContext()).isAutoHideEnabled());
    }

    /**
     * Whether the top right corner clocks of the video playing show and hide with the controls, by the clocks button till the next
     * video. On (highlighted): they auto-hide.
     */
    private void applyClocksAutoHide(boolean autoHide) {
        if (getPlayer() == null) {
            return;
        }

        getPlayer().setCornerClocksAutoHide(autoHide);
        getPlayer().setButtonState(R.id.action_clocks, autoHide ? PlayerUI.BUTTON_ON : PlayerUI.BUTTON_OFF);
    }

    @Override
    public void onEngineReleased() {
        Log.d(TAG, "Engine released. Disabling all callbacks...");
        mEngineReady = false;

        disposeTimeouts();
    }

    @Override
    public void onMetadata(MediaItemMetadata metadata) {
        // Read once: a weak reference, and the metadata may come after the player's screen is gone
        PlaybackView player = getPlayer();

        if (player == null) {
            return;
        }

        mIsMetadataLoaded = true;
        if (getPlayerData().getSeekPreviewMode() != PlayerData.SEEK_PREVIEW_NONE) {
            player.loadStoryboard();
            loadLargeStoryboard();
        }
        mMetadata = metadata;
        mConfirmedLikeStatus = -1;
        setLikeButtons(metadata.getLikeStatus());
        if (getPlayerTweaksData().isRealChannelIconEnabled()) {
            player.setChannelIcons(getChannelIconUrls(metadata));
        }
        setPlaylistAddButtonStateCached();
        setSubtitleButtonState();
        player.setButtonState(R.id.action_rotate, getPlayerData().getRotationAngle() == 0 ? PlayerUI.BUTTON_OFF : PlayerUI.BUTTON_ON);
        player.setButtonState(R.id.action_subscribe, metadata.isSubscribed() ? PlayerUI.BUTTON_ON : PlayerUI.BUTTON_OFF);
        applyAfrButtonState();
    }

    @Override
    public void onSuggestionItemLongClicked(Video item) {
        VideoMenuPresenter.instance(getContext()).showMenu(item, (videoItem, action) -> {
            VideoGroup itemGroup = item.getGroup(); // read once: a weak reference

            if (getPlayer() == null || itemGroup == null)
                return;

            if (action == VideoMenuCallback.ACTION_REMOVE_FROM_PLAYLIST
                    || action == VideoMenuCallback.ACTION_REMOVE || action == VideoMenuCallback.ACTION_HIDE) {
                int id = itemGroup.getId();
                VideoGroup group = VideoGroup.from(videoItem);
                group.setId(id);
                getPlayer().removeSuggestions(group);
            } else if (action == VideoMenuCallback.ACTION_ADD_TO_QUEUE
                    || action == VideoMenuCallback.ACTION_REMOVE_FROM_QUEUE
                    || action == VideoMenuCallback.ACTION_PLAY_NEXT) {
                String title = getContext().getString(R.string.action_playback_queue);
                int id = title.hashCode();
                Video newItem = videoItem.copy();
                VideoGroup group = VideoGroup.from(newItem, 0);
                group.setTitle(title);
                group.setId(id);
                group.setType(MediaGroup.TYPE_PLAYBACK_QUEUE);
                newItem.setGroup(group);
                if (action == VideoMenuCallback.ACTION_PLAY_NEXT) {
                    group.setAction(VideoGroup.ACTION_PREPEND);
                }
                if (action == VideoMenuCallback.ACTION_REMOVE_FROM_QUEUE) {
                    getPlayer().removeSuggestions(group);
                } else {
                    getPlayer().updateSuggestions(group);
                    mSuggestionsController.showNextTitle(mSuggestionsController.getNext());
                }
            }
        });
    }

    private void onDislikeClicked(int buttonState) {
        if (getPlayer() == null)
            return;

        boolean dislike = buttonState == PlayerUI.BUTTON_ON;

        // The button changes only with a rating sent: else it showed one YouTube never got (see PlayerKeyTranslator). Sent without the
        // metadata once its load failed: the rating needs only the video (see onMetadataFailed).
        if (!mIsMetadataLoaded && !isMetadataFailed()) {
            SuggestionsController.showNoMetadataMessage(getContext(), mSuggestionsController);
            return;
        }

        if (!YouTubeSignInService.instance().isSigned()) {
            MessageHelpers.showMessage(getContext(), R.string.msg_signed_users_only);
            return;
        }

        getPlayer().setButtonState(R.id.action_thumbs_down, !dislike ? PlayerUI.BUTTON_ON : PlayerUI.BUTTON_OFF);

        if (!dislike) {
            rate(mMediaItemService::setDislikeObserve, MediaItemMetadata.LIKE_STATUS_DISLIKE);
        } else {
            rate(mMediaItemService::removeDislikeObserve, MediaItemMetadata.LIKE_STATUS_INDIFFERENT);
        }
    }

    private void onLikeClicked(int buttonState) {
        if (getPlayer() == null) {
            return;
        }

        boolean like = buttonState == PlayerUI.BUTTON_ON;

        // The button changes only with a rating sent: else it showed one YouTube never got (see PlayerKeyTranslator). Sent without the
        // metadata once its load failed: the rating needs only the video (see onMetadataFailed).
        if (!mIsMetadataLoaded && !isMetadataFailed()) {
            SuggestionsController.showNoMetadataMessage(getContext(), mSuggestionsController);
            return;
        }

        if (!YouTubeSignInService.instance().isSigned()) {
            MessageHelpers.showMessage(getContext(), R.string.msg_signed_users_only);
            return;
        }

        getPlayer().setButtonState(R.id.action_thumbs_up, !like ? PlayerUI.BUTTON_ON : PlayerUI.BUTTON_OFF);

        if (!like) {
            rate(mMediaItemService::setLikeObserve, MediaItemMetadata.LIKE_STATUS_LIKE);
        } else {
            rate(mMediaItemService::removeLikeObserve, MediaItemMetadata.LIKE_STATUS_INDIFFERENT);
        }
    }

    /**
     * Sends the rating the buttons show now (likeStatus). Once the last press failed, the buttons show the rating YouTube has, as
     * each press still sent is answered. Not after another video came.
     */
    private void rate(MediaItemObservable request, int likeStatus) {
        Video video = getVideo();

        if (video == null) {
            Log.e(TAG, "Seems that video isn't initialized yet. Cancelling...");
            return;
        }

        int rating = ++mRatingCount;
        String videoId = video.videoId;

        RxHelper.execute(request.call(video.mediaItem != null ? video.mediaItem : video.toMediaItem()), error -> {
            Log.e(TAG, "Can't rate the video: %s", error.getMessage());

            if (isPlayerVideo(videoId)) {
                mFailedRating = Math.max(mFailedRating, rating);

                if (mFailedRating == mRatingCount) {
                    setYouTubeLikeButtons(videoId);
                }
            }

            MessageHelpers.showLongMessage(getContext(), ErrorMessages.describe(error));
        }, () -> {
            if (!isPlayerVideo(videoId)) {
                return;
            }

            mConfirmedLikeStatus = likeStatus;

            // The last press failed before this one was answered
            if (mFailedRating == mRatingCount) {
                setYouTubeLikeButtons(videoId);
            }
        });
    }

    /**
     * The rating YouTube has: the last one it took since the metadata came, otherwise the metadata's. That one has the ratings
     * still sent and none that failed (see MediaItemMetadataImpl of MediaServiceCore), even when it came while one was sent.
     * Without the metadata (see onMetadataFailed), the last one it took of the video, otherwise the one the app knows.
     */
    private void setYouTubeLikeButtons(String videoId) {
        if (mConfirmedLikeStatus != -1) {
            setLikeButtons(mConfirmedLikeStatus);
        } else if (mMetadata != null && Helpers.equals(mMetadata.getVideoId(), videoId)) {
            setLikeButtons(mMetadata.getLikeStatus());
        } else {
            setLikeButtons(getKnownLikeStatus(videoId));
        }
    }

    /**
     * Without the metadata: the rating sent in the app in the last minutes, as the metadata would have it (see
     * ActionsServiceWrapper#getRecentLikeStatus), otherwise none. A failed one is already taken back by the time it's told.
     */
    private static int getKnownLikeStatus(String videoId) {
        Integer recentLikeStatus = ActionsServiceWrapper.getRecentLikeStatus(videoId);

        return recentLikeStatus != null ? recentLikeStatus : MediaItemMetadata.LIKE_STATUS_INDIFFERENT;
    }

    /**
     * A load of the player video's metadata failed (see SuggestionsController#onMetadataFailed). At the first, the rating buttons and
     * Subscribe work without it, as they need only the video and its channel (see onLikeClicked, onSubscribe): till then they wait for
     * it, which says what they are. They show what the app knows: the rating it sent in the last minutes, the channel subscribed to as
     * far as the card and the subscriptions list tell. ECARW981 (electriceel#228): every /next refused on a VPN, and Like said
     * "Please wait while data is loading…" for good.
     */
    public void onMetadataFailed(Video video) {
        PlaybackView player = getPlayer(); // read once: a weak reference, see onMetadata

        if (player == null || video == null || mIsMetadataLoaded || !isPlayerVideo(video.videoId)
                || Helpers.equals(mMetadataFailedVideoId, video.videoId)) {
            return;
        }

        mMetadataFailedVideoId = video.videoId;
        setLikeButtons(getKnownLikeStatus(video.videoId));
        player.setButtonState(R.id.action_subscribe, isKnownSubscribed(video) ? PlayerUI.BUTTON_ON : PlayerUI.BUTTON_OFF);
    }

    /**
     * The player video's metadata didn't come, and a load of it failed (see onMetadataFailed)
     */
    private boolean isMetadataFailed() {
        Video video = getVideo();

        return video != null && video.videoId != null && video.videoId.equals(mMetadataFailedVideoId);
    }

    /**
     * Without the metadata: the video's channel is subscribed to as far as the app knows. The card says it, it's a card of the
     * Subscriptions or of the Channels section (a subscribed channel's uploads, but not a playlist's, as the video's menu has it: see
     * VideoMenuPresenter.appendSubscribeButton), or the account's subscriptions list has it (see SubscriptionsManager, read only for
     * the filters that need it). Shown off on a Channels card, the first press sent a subscribe and the second an unsubscribe.
     */
    private boolean isKnownSubscribed(Video video) {
        Context context = getContext();

        return video.isSubscribed || video.belongsToSubscriptions() || (video.belongsToChannelUploads() && !video.hasPlaylist())
                || (context != null && SubscriptionsManager.instance(context).contains(video.channelId, video.getAuthor()));
    }

    private boolean isPlayerVideo(String videoId) {
        return getPlayer() != null && getVideo() != null && Helpers.equals(getVideo().videoId, videoId);
    }

    private void setLikeButtons(int likeStatus) {
        PlaybackView player = getPlayer(); // read once: a weak reference

        if (player == null) {
            return;
        }

        player.setButtonState(R.id.action_thumbs_up, likeStatus == MediaItemMetadata.LIKE_STATUS_LIKE ? PlayerUI.BUTTON_ON : PlayerUI.BUTTON_OFF);
        player.setButtonState(R.id.action_thumbs_down, likeStatus == MediaItemMetadata.LIKE_STATUS_DISLIKE ? PlayerUI.BUTTON_ON : PlayerUI.BUTTON_OFF);
    }

    private void onSeekInterval() {
        fitVideoIntoDialog();

        AppDialogPresenter settingsPresenter = getAppDialogPresenter();

        AppDialogUtil.appendSeekIntervalDialogItems(getContext(), settingsPresenter, getPlayerData(), true);

        settingsPresenter.showDialog();
    }

    private void onVideoInfoClicked() {
        fitVideoIntoDialog();

        if (!mIsMetadataLoaded) {
            SuggestionsController.showNoMetadataMessage(getContext(), mSuggestionsController);
            return;
        }

        Video video = getVideo();

        if (video == null) {
            return;
        }

        // With YouTube's "How this was made" of it, e.g. "Made with AI"
        String description = video.getFullDescription();

        if (description == null || description.isEmpty()) {
            MessageHelpers.showMessage(getContext(), R.string.description_not_found);
            return;
        }

        AppDialogPresenter dialogPresenter = getAppDialogPresenter();

        String title = String.format("%s - %s", video.getTitleFull(), video.getAuthor());

        dialogPresenter.appendLongTextCategory(title, UiOptionItem.from(description));

        dialogPresenter.showDialog(title);
    }

    /**
     * The time codes of the description, a line each: the one playing is selected, and one selected is played from
     */
    private void onTimestampsClicked() {
        if (!mIsMetadataLoaded) {
            SuggestionsController.showNoMetadataMessage(getContext(), mSuggestionsController);
            return;
        }

        Video video = getVideo();

        if (video == null || getPlayer() == null) {
            return;
        }

        List<Timestamp> timestamps = DescriptionTimestamps.parse(video.description, getPlayer().getDurationMs());

        if (timestamps.isEmpty()) {
            MessageHelpers.showMessage(getContext(), R.string.timestamps_not_found);
            return;
        }

        AppDialogPresenter dialogPresenter = getAppDialogPresenter();
        Timestamp current = DescriptionTimestamps.current(timestamps, getPlayer().getPositionMs());
        List<OptionItem> options = new ArrayList<>();

        for (Timestamp timestamp : timestamps) {
            options.add(UiOptionItem.from(timestamp.text, optionItem -> {
                dialogPresenter.closeDialog();

                if (getPlayer() != null) {
                    // As a chapter does (see PlaybackPresenter.setPosition)
                    getPlayer().setPositionMs(timestamp.positionMs);
                    getPlayer().setPlayWhenReady(true);
                    getPlayer().showOverlay(false);
                }
            }, timestamp == current));
        }

        // Only once there's a dialog: the hooks stay until a dialog closes, so the next one (e.g. a suggestion's menu) would get them
        fitVideoIntoDialog();

        dialogPresenter.appendRadioCategory(getContext().getString(R.string.action_timestamps), options);

        dialogPresenter.showDialog(video.getTitle());
    }

    /**
     * The links of the description to other videos, a line each: one selected is played, from its time if it has one
     */
    private void onVideoLinksClicked() {
        if (!mIsMetadataLoaded) {
            SuggestionsController.showNoMetadataMessage(getContext(), mSuggestionsController);
            return;
        }

        Video video = getVideo();

        if (video == null) {
            return;
        }

        List<VideoLink> links = DescriptionVideoLinks.parse(video.description, video.videoId);

        if (links.isEmpty()) {
            MessageHelpers.showMessage(getContext(), R.string.video_links_not_found);
            return;
        }

        AppDialogPresenter dialogPresenter = getAppDialogPresenter();
        List<OptionItem> options = new ArrayList<>();

        for (VideoLink link : links) {
            options.add(UiOptionItem.from(link.text, optionItem -> {
                dialogPresenter.closeDialog();
                // Not by the address, as a link of the description is (see Utils.openUrlInternally): one with a playlist (&list=)
                // would open the playlist
                getPlaybackPresenter().openVideo(link.videoId, false, link.positionMs, false, null, VideoStart.TRIGGER_OPEN);
            }));
        }

        // Only once there's a dialog: the hooks stay until a dialog closes, so the next one (e.g. a suggestion's menu) would get them
        fitVideoIntoDialog();

        dialogPresenter.appendStringsCategory(getContext().getString(R.string.action_video_links), options);

        dialogPresenter.showDialog(video.getTitle());
    }

    private void onShareLink() {
        fitVideoIntoDialog();

        Video video = getVideo();

        if (video == null) {
            return;
        }

        AppDialogPresenter dialogPresenter = getAppDialogPresenter();

        int positionSec = Utils.toSec(getPlayer().getPositionMs());
        AppDialogUtil.appendShareLinkDialogItem(getContext(), dialogPresenter, getVideo(), positionSec);
        AppDialogUtil.appendShareQRLinkDialogItem(getContext(), dialogPresenter, getVideo(), positionSec);
        AppDialogUtil.appendShareEmbedLinkDialogItem(getContext(), dialogPresenter, getVideo(), positionSec);

        dialogPresenter.showDialog(getVideo().getTitle());
    }

    private void onSearchClicked() {
        startTempBackgroundMode(SearchPresenter.class);
        SearchPresenter.instance(getContext()).startSearch(null);
    }
    
    private void onVideoZoom() {
        if (getPlayer() == null) {
            return;
        }

        OptionCategory videoZoomCategory = AppDialogUtil.createVideoZoomCategory(
                getContext(), () -> {
                    getPlayer().setResizeMode(getPlayerData().getResizeMode());
                    getPlayer().setZoomPercents(getPlayerData().getZoomPercents());
                    getPlayer().showControls(false);
                });

        OptionCategory videoAspectCategory = AppDialogUtil.createVideoAspectCategory(
                getContext(), getPlayerData(), () -> getPlayer().setAspectRatio(getPlayerData().getAspectRatio()));

        OptionCategory videoRotateCategory = AppDialogUtil.createVideoRotateCategory(
                getContext(), getPlayerData(), () -> getPlayer().setRotationAngle(getPlayerData().getRotationAngle()));

        AppDialogPresenter settingsPresenter = getAppDialogPresenter();
        settingsPresenter.appendRadioCategory(videoAspectCategory.title, videoAspectCategory.options);
        settingsPresenter.appendRadioCategory(videoZoomCategory.title, videoZoomCategory.options);
        settingsPresenter.appendRadioCategory(videoRotateCategory.title, videoRotateCategory.options);
        settingsPresenter.showDialog(getContext().getString(R.string.video_aspect));
    }

    private void onPipClicked() {
        if (getPlayer() == null) {
            return;
        }

        getPlayer().showOverlay(false);
        getPlayer().blockEngine(true);
        getPlayer().finish();
    }

    @Override
    public void onButtonClicked(int buttonId, int buttonState) {
        if (getPlayer() == null) {
            return;
        }

        if (buttonId == R.id.action_rotate) {
            onRotate();
        } else if (buttonId == R.id.action_flip) {
            onFlip();
        } else if (buttonId == R.id.action_screen_dimming) {
            prepareScreenOff();
            applyScreenOff(buttonState);
            applyScreenOffTimeout(buttonState);
        } else if (buttonId == R.id.action_subscribe) {
            onSubscribe(buttonState);
        } else if (buttonId == R.id.action_sound_off) {
            applySoundOff(buttonState);
        } else if (buttonId == R.id.action_audio_only) {
            applyAudioOnly(buttonState, Plays.VIDEO_OFF_BY_BUTTON);
        } else if (buttonId == R.id.action_clocks) {
            applyClocksAutoHide(buttonState == PlayerUI.BUTTON_OFF);
        } else if (buttonId == R.id.action_afr) {
            // FIX: from the setting, not the button's state: it may have been changed elsewhere (e.g. the player's menu)
            getPlayerData().setAfrEnabled(!getPlayerData().isAfrEnabled());
            applyAfr();
        } else if (buttonId == R.id.action_repeat) {
            applyRepeatMode(buttonState);
        } else if (buttonId == R.id.action_channel) {
            Video video = getVideo();

            if (video != null && video.hasCollaborators()) {
                showCollaborators(video);
            } else {
                openChannel();
            }
        } else if (buttonId == R.id.action_playback_queue) {
            AppDialogUtil.showPlaybackQueueDialog(getContext(), item -> {
                VideoStarts.start(item.videoId, VideoStart.TRIGGER_QUEUE);
                getMainController().onNewVideo(item);
            });
        } else if (buttonId == R.id.action_video_zoom) {
            onVideoZoom();
        } else if (buttonId == R.id.action_seek_interval) {
            onSeekInterval();
        } else if (buttonId == R.id.action_next_frame) {
            getPlayer().nextFrame();
        } else if (buttonId == R.id.action_share) {
            onShareLink();
        } else if (buttonId == R.id.action_info) {
            onVideoInfoClicked();
        } else if (buttonId == R.id.action_timestamps) {
            onTimestampsClicked();
        } else if (buttonId == R.id.action_video_links) {
            onVideoLinksClicked();
        } else if (buttonId == R.id.action_pip) {
            onPipClicked();
        } else if (buttonId == R.id.action_search) {
            onSearchClicked();
        } else if (buttonId == R.id.action_video_stats) {
            onDebugInfoClicked(buttonState);
        } else if (buttonId == R.id.action_playlist_add) {
            onPlaylistAddClicked();
        } else if (buttonId == R.id.lb_control_closed_captioning) {
            onSubtitleClicked(buttonState);
        } else if (buttonId == R.id.action_thumbs_down) {
            onDislikeClicked(buttonState);
        } else if (buttonId == R.id.action_thumbs_up) {
            onLikeClicked(buttonState);
        } else if (buttonId == R.id.action_hype) {
            HypePresenter.instance(getContext()).start(getVideo());
        }
    }

    @Override
    public void onButtonLongClicked(int buttonId, int buttonState) {
        if (buttonId == R.id.action_screen_dimming) {
            showScreenOffDialog();
        } else if (buttonId == R.id.action_subscribe || buttonId == R.id.action_channel) {
            showNotificationsDialog();
        } else if (buttonId == R.id.action_sound_off) {
            showSoundOffDialog();
        } else if (buttonId == R.id.action_afr) {
            AutoFrameRateSettingsPresenter.instance(getContext()).show(this::applyAfr);
        } else if (buttonId == R.id.action_repeat) {
            showPlaybackModeDialog();
        } else if (buttonId == R.id.lb_control_closed_captioning) {
            onSubtitleLongClicked();
        }
    }

    private void disableUiAutoHideTimeout() {
        Log.d(TAG, "Stopping auto hide ui timer...");
        mHandler.removeCallbacks(mUiAutoHideHandler);
    }

    private void enableUiAutoHideTimeout() {
        Log.d(TAG, "Starting auto hide ui timer...");
        disableUiAutoHideTimeout();
        long timeoutMs = getUiHideTimeoutMs();
        if (mEngineReady && timeoutMs > 0) {
            mHandler.postDelayed(mUiAutoHideHandler, timeoutMs);
        }
    }

    /**
     * The seek bar and its preview alone may have a timeout of their own (#177), the rest of the controls have the main one
     * @return 0 never
     */
    private long getUiHideTimeoutMs() {
        int seekUiTimeoutMs = getPlayerData().getSeekUiHideTimeoutMs();

        if (seekUiTimeoutMs != PlayerData.SEEK_UI_HIDE_SAME_AS_CONTROLS && getPlayer() != null && getPlayer().isSeekUiShown()) {
            return seekUiTimeoutMs;
        }

        return getPlayerData().getUiHideTimeoutSec() * 1_000L;
    }

    private void disableSuggestionsResetTimeout() {
        Log.d(TAG, "Stopping reset position timer...");
        mHandler.removeCallbacks(mSuggestionsResetHandler);
    }

    private void enableSuggestionsResetTimeout() {
        Log.d(TAG, "Starting reset position timer...");
        disableSuggestionsResetTimeout();
        if (mEngineReady) {
            mHandler.postDelayed(mSuggestionsResetHandler, SUGGESTIONS_RESET_TIMEOUT_MS);
        }
    }

    private void disposeTimeouts() {
        disableUiAutoHideTimeout();
        disableSuggestionsResetTimeout();
    }

    private void callMediaItemObservable(MediaItemObservable callable) {
        Video video = getVideo();

        if (video == null) {
            Log.e(TAG, "Seems that video isn't initialized yet. Cancelling...");
            return;
        }

        Observable<Void> observable = callable.call(video.mediaItem != null ? video.mediaItem : video.toMediaItem());

        RxHelper.execute(observable);
    }

    private boolean handleBackKey(int keyCode) {
        if (KeyHelpers.isBackKey(keyCode)) {
            enableSuggestionsResetTimeout();

            // Close unplayable videos with single back click
            // Cause the background playback bugs if not to check for upcoming or unplayable!!!
            // To reproduce the bug:
            // 1) Set bg black to "Only audio when pressing HOME"
            // 2) Enable "keep finished activities"
            // 3) Close the video when it fully finished and ready to skip to the next
            if (getVideo() != null && getPlayer() != null &&
                    (getVideo().isUnplayable || getVideo().isUpcoming) && getPlayer().isControlsShown()) {
                getPlayer().finish();
            }

            // Back key cooling
            if (System.currentTimeMillis() - mOverlayHideTimeMs < 1_000) {
                return true;
            }
        }

        return false;
    }

    private boolean handleMenuKey(int keyCode) {
        boolean controlsShown = getPlayer().isOverlayShown();
        boolean suggestionsShown = getPlayer().isSuggestionsShown();

        if (KeyHelpers.isMenuKey(keyCode) && !suggestionsShown) {
            getPlayer().showOverlay(!controlsShown);

            if (controlsShown) {
                enableSuggestionsResetTimeout();
            }
        }

        return false;
    }

    private boolean handleConfirmKey(int keyCode) {
        if (getPlayer() == null) {
            return false;
        }

        boolean controlsShown = getPlayer().isOverlayShown();

        if (KeyHelpers.isConfirmKey(keyCode) && !controlsShown) {
            switch (getPlayerData().getOKButtonBehavior()) {
                case PlayerData.OK_ONLY_UI:
                    getPlayer().showOverlay(true);
                    return true; // don't show ui
                case PlayerData.OK_UI_AND_PAUSE:
                    // NOP
                    break;
                case PlayerData.OK_ONLY_PAUSE:
                    getPlayer().setPlayWhenReady(!getPlayer().getPlayWhenReady());
                    return true; // don't show ui
                case PlayerData.OK_TOGGLE_SPEED:
                    getMainController().onButtonClicked(R.id.action_video_speed, getPlayer().getButtonState(R.id.action_video_speed));
                    float speed = getPlayerData().getSpeed();
                    MessageHelpers.showMessage(getContext(), String.format("%sx", speed));
                    return true;
            }
        }

        return false;
    }

    private boolean handleStopKey(int keyCode) {
        if (KeyHelpers.isStopKey(keyCode)) {
            if (getPlayer() != null) {
                getPlayer().finish();
                return true;
            }
        }

        return false;
    }

    /**
     * A digit that seeks is the player's, also when the seek is refused: a TV takes the ones the app leaves for the number of a channel,
     * and switched to it after the seek (Sony Bravia, SmartTube #6751)
     */
    private boolean handleNumKeys(int keyCode) {
        if (getPlayerData().isNumberKeySeekEnabled() && keyCode >= KeyEvent.KEYCODE_0 && keyCode <= KeyEvent.KEYCODE_9) {
            if (getPlayer() != null && getPlayer().getDurationMs() > 0) {
                float seekPercent = (keyCode - KeyEvent.KEYCODE_0) / 10f;
                long positionMs = (long) (getPlayer().getDurationMs() * seekPercent);
                enableUiAutoHideTimeout(); // stopped by the key (see onKeyDown): the controls shown would stay

                if (refuseRewind(positionMs)) {
                    return true;
                }

                getPlayer().setPositionMs(positionMs);
                getController(VideoStateController.class).onSeekPositionChanged(positionMs); // disable live window
                MessageHelpers.showMessage(getContext(), ServiceHelper.millisToTimeText(positionMs));
                return true;
            }
        }

        return false;
    }

    private boolean handlePlayPauseKey(int keyCode) {
        if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE && getPlayer() != null) {
            getPlayer().setPlayWhenReady(!getPlayer().getPlayWhenReady());
            enableUiAutoHideTimeout(); // TODO: move out somehow
            return true;
        }

        return false;
    }

    private boolean handleNextFrameKey(int keyCode) {
        if (PlayerKeyTranslator.isNextFrameKey(keyCode) && getPlayer() != null) {
            getPlayer().nextFrame();
            enableUiAutoHideTimeout();
            return true;
        }

        return false;
    }

    private boolean handleLeftRightSkip(int keyCode) {
        if (getPlayer() == null || getPlayer().isOverlayShown() || getVideo() == null ||
                (getVideo().belongsToShortsGroup() && !getPlayerTweaksData().isQuickSkipShortsEnabled() ||
                (!getVideo().belongsToShortsGroup() && !getPlayerTweaksData().isQuickSkipVideosEnabled()))) {
            return false;
        }

        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            getMainController().onNextClicked();
            return true; // hide ui
        }

        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            getMainController().onPreviousClicked();
            return true; // hide ui
        }

        return false;
    }

    private boolean handleUpDownSkip(int keyCode) {
        if (getPlayer() == null || getPlayer().isOverlayShown() || getVideo() == null ||
                (getVideo().belongsToShortsGroup() && !getPlayerTweaksData().isQuickSkipShortsAltEnabled() ||
                        (!getVideo().belongsToShortsGroup() && !getPlayerTweaksData().isQuickSkipVideosAltEnabled()))) {
            return false;
        }

        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            getMainController().onNextClicked();
            return true; // hide ui
        }

        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            getMainController().onPreviousClicked();
            return true; // hide ui
        }

        return false;
    }

    /**
     * Up skips to the next chapter of a regular video (see PlayerTweaksData#isQuickSkipChaptersEnabled). The cards and the Modern
     * player's controls leave it to this (see PlaybackFragment#isDpadUpNextChapter).
     */
    private boolean handleUpSkip(int keyCode) {
        if (getPlayer() == null || getPlayer().isOverlayShown() || getVideo() == null ||
                getVideo().belongsToShortsGroup() || !getPlayerTweaksData().isQuickSkipChaptersEnabled()) {
            return false;
        }

        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            mSuggestionsController.onNextChapter();
            return true; // hide ui
        }

        return false;
    }

    private interface MediaItemObservable {
        Observable<Void> call(MediaItem item);
    }

    private void setPlaylistAddButtonStateCached() {
        if (getVideo() == null) {
            return;
        }

        String videoId = getVideo().videoId;
        mPlaylistInfos = null;
        // The answer for the previous video, when it comes late, isn't this one's
        RxHelper.disposeActions(mPlaylistInfosAction);
        mPlaylistInfosAction =
                YouTubeServiceManager.instance().getMediaItemService().getPlaylistsInfoObserve(videoId)
                        .subscribe(
                                videoPlaylistInfos -> {
                                    if (getVideo() == null || !Helpers.equals(getVideo().videoId, videoId)) {
                                        return;
                                    }

                                    mPlaylistInfos = videoPlaylistInfos;
                                    setPlaylistAddButtonState();
                                },
                                error -> Log.e(TAG, "Add to recent playlist error: %s", error.getMessage())
                        );
    }

    /**
     * On while the video is in a playlist as Add/Remove from playlist shows it (see AppDialogUtil.isInAnyPlaylist): it's
     * in the playlist it's played from, in Watch later, or put in one in the app that YouTube doesn't tell about yet
     */
    private void setPlaylistAddButtonState() {
        PlaybackView player = getPlayer(); // read once: a weak reference

        if (mPlaylistInfos == null || player == null) {
            return;
        }

        boolean isSelected = AppDialogUtil.isInAnyPlaylist(getContext(), getVideo(), mPlaylistInfos);

        player.setButtonState(R.id.action_playlist_add, isSelected ? PlayerUI.BUTTON_ON : PlayerUI.BUTTON_OFF);
    }

    private void setSubtitleButtonState() {
        PlaybackView player = getPlayer(); // read once: a weak reference

        if (player == null) {
            return;
        }

        player.setButtonState(R.id.lb_control_closed_captioning, isSubtitleEnabled() && isSubtitleSelected() ? PlayerUI.BUTTON_ON : PlayerUI.BUTTON_OFF);
    }

    private void startTempBackgroundMode(Class<?> clazz) {
        SearchData searchData = getSearchData();
        if (searchData.isTempBackgroundModeEnabled()) {
            searchData.setTempBackgroundModeClass(clazz);
            onPipClicked();
        }
    }

    private boolean isSubtitleSelected() {
        PlaybackView player = getPlayer(); // read once: a weak reference

        if (player == null) {
            return false;
        }

        List<FormatItem> subtitleFormats = player.getSubtitleFormats();

        if (subtitleFormats == null) {
            return false;
        }

        boolean isSelected = false;

        for (FormatItem subtitle : subtitleFormats) {
            if (subtitle.isSelected() && !subtitle.isDefault()) {
                isSelected = true;
                break;
            }
        }

        return isSelected;
    }

    private boolean isSubtitleEnabled() {
        return !getPlayerData().isSubtitlesPerChannelEnabled() || getPlayerData().isSubtitlesPerChannelEnabled(getChannelId());
    }

    private void enableSubtitleForChannel(boolean enable) {
        if (getPlayer() == null || !getPlayerData().isSubtitlesPerChannelEnabled()) {
            return;
        }

        String channelId = getChannelId();
        if (enable) {
            getPlayerData().enableSubtitlesPerChannel(channelId);
        } else {
            getPlayerData().disableSubtitlesPerChannel(channelId);
        }
    }

    private String getChannelId() {
        Video video = getVideo(); // read once: a weak reference

        return video != null ? video.channelId : null;
    }

    private void applyScreenOff(int buttonState) {
        if (getPlayer() == null) {
            return;
        }

        ScreensaverManager manager = getScreensaverManager();

        if (manager == null) {
            return;
        }

        if (getPlayerTweaksData().getScreenOffTimeoutSec() == 0) {
            boolean isPartialDimming = getPlayerTweaksData().getScreenOffDimmingPercents() < 100;
            getPlayerTweaksData().setBootScreenOffEnabled(buttonState == PlayerUI.BUTTON_OFF && isPartialDimming);
            if (buttonState == PlayerUI.BUTTON_OFF) {
                manager.doScreenOff();
                manager.setBlocked(isPartialDimming);
                getPlayer().setButtonState(R.id.action_screen_dimming, isPartialDimming ? PlayerUI.BUTTON_ON : PlayerUI.BUTTON_OFF);
            }
        }
    }

    private void applyScreenOffTimeout(int buttonState) {
        if (getPlayer() == null) {
            return;
        }

        if (getPlayerTweaksData().getScreenOffTimeoutSec() > 0) {
            getPlayerTweaksData().setScreenOffTimeoutEnabled(buttonState == PlayerUI.BUTTON_OFF);
            getPlayer().setButtonState(R.id.action_screen_dimming, buttonState == PlayerUI.BUTTON_OFF ? PlayerUI.BUTTON_ON : PlayerUI.BUTTON_OFF);
        }
    }

    private void prepareScreenOff() {
        if (getPlayer() == null) {
            return;
        }

        ScreensaverManager manager = getScreensaverManager();

        if (manager == null) {
            return;
        }

        manager.setBlocked(false);
        manager.disable();
        getPlayer().setButtonState(R.id.action_screen_dimming, PlayerUI.BUTTON_OFF);
    }

    private void onRotate() {
        if (getPlayer() == null) {
            return;
        }

        int oldRotation = getPlayerData().getRotationAngle();
        int rotation = oldRotation == 0 ? 90 : oldRotation == 90 ? 180 : oldRotation == 180 ? 270 : 0;
        getPlayer().setRotationAngle(rotation);
        getPlayer().setButtonState(R.id.action_rotate, rotation == 0 ? PlayerUI.BUTTON_OFF : PlayerUI.BUTTON_ON);
        getPlayerData().setRotationAngle(rotation);
    }

    private void onFlip() {
        if (getPlayer() == null) {
            return;
        }

        getPlayerData().setVideoFlipEnabled(!getPlayerData().isVideoFlipEnabled());
        getPlayer().setVideoFlipEnabled(getPlayerData().isVideoFlipEnabled());
        applyFlipButtonState();
    }

    /**
     * On (highlighted) while the video is mirrored, read from the settings
     */
    private void applyFlipButtonState() {
        if (getPlayer() != null) {
            getPlayer().setButtonState(R.id.action_flip, getPlayerData().isVideoFlipEnabled() ? PlayerUI.BUTTON_ON : PlayerUI.BUTTON_OFF);
        }
    }

    private void onSubscribe(int buttonState) {
        Video video = getVideo();

        if (getPlayer() == null || video == null) {
            return;
        }

        // Without the metadata once its load failed, by the channel of the card (see onMetadataFailed). A video opened by a link may
        // have none: then it's told why the metadata isn't there.
        if (!mIsMetadataLoaded && (!isMetadataFailed() || video.channelId == null)) {
            SuggestionsController.showNoMetadataMessage(getContext(), mSuggestionsController);
            return;
        }

        boolean subscribe = buttonState == PlayerUI.BUTTON_OFF;

        if (mIsMetadataLoaded) {
            if (subscribe) {
                callMediaItemObservable(mMediaItemService::subscribeObserve);
            } else {
                callMediaItemObservable(mMediaItemService::unsubscribeObserve);
            }
        } else {
            // By the channel id alone, as the channel's page and its menu do: the card's item would send its own params along (see
            // Video#sync)
            RxHelper.execute(subscribe ? mMediaItemService.subscribeObserve(video.channelId) : mMediaItemService.unsubscribeObserve(video.channelId));
        }

        video.isSubscribed = subscribe;
        SubscriptionsManager.instance(getContext()).onSubscriptionChanged(video.channelId, video.getAuthor(), video.isSubscribed);
        syncCollaboratorSubscription(video);
        getPlayer().setButtonState(R.id.action_subscribe, subscribe ? PlayerUI.BUTTON_ON : PlayerUI.BUTTON_OFF);
    }

    private void applySoundOff(int buttonState) {
        if (getPlayer() == null) {
            return;
        }

        if (buttonState == PlayerUI.BUTTON_OFF) {
            getPlayer().setFormat(FormatItem.NO_AUDIO);
            getPlayerData().setSoundOff(true);
        } else if (getPlayerData().isSoundOff() || isNoAudio(getPlayer().getAudioFormat())) {
            // The audio format isn't saved here: it's the one of the settings, or the one picked for this video
            getPlayerData().setSoundOff(false);

            FormatItem tempFormat = getPlayerData().getTempAudioFormat();

            // No audio picked for this video
            if (tempFormat != null && tempFormat.isDefault()) {
                getPlayerData().setTempAudioFormat(null);
                tempFormat = null;
            }

            getPlayer().setFormat(tempFormat != null ? tempFormat : getPlayerData().getFormat(FormatItem.TYPE_AUDIO));
        }

        getPlayer().setButtonState(R.id.action_sound_off, buttonState == PlayerUI.BUTTON_OFF ? PlayerUI.BUTTON_ON : PlayerUI.BUTTON_OFF);
    }

    private static boolean isNoAudio(FormatItem audioFormat) {
        return audioFormat != null && audioFormat.isDefault();
    }

    private void applySoundOffButtonState() {
        if (getPlayer() != null && getPlayer().getAudioFormat() != null) {
            getPlayer().setButtonState(R.id.action_sound_off,
                    (getPlayer().getAudioFormat().isDefault() || getPlayerData().getPlayerVolume() == 0) ? PlayerUI.BUTTON_ON : PlayerUI.BUTTON_OFF);
        }
    }

    /**
     * Audio only: the video track off for every video, till it's on again (see PlayerData#setVideoOff). Its formats aren't downloaded
     * while it's off. Turned on again, it's the format picked for this video, or the one of the settings.
     *
     * @param by what turned it off or on (see Plays#onVideoOff)
     */
    private void applyAudioOnly(int buttonState, String by) {
        if (getPlayer() == null) {
            return;
        }

        Plays.onVideoOff(buttonState == PlayerUI.BUTTON_OFF, by, getPlayer().getPositionMs());

        if (buttonState == PlayerUI.BUTTON_OFF) {
            getPlayerData().setVideoOff(true);
            getPlayer().setFormat(FormatItem.NO_VIDEO);
            // FIX: no frames to match: the original mode restored, the surface's frame rate cleared (see AutoFrameRateController#skipAfr).
            // They stayed the video's.
            AutoFrameRateController afrController = getController(AutoFrameRateController.class);

            if (afrController != null && getPlayerData().isAfrEnabled()) {
                afrController.applyAfr();
            }
        } else {
            getPlayerData().setVideoOff(false);

            FormatItem tempFormat = getPlayerData().getTempVideoFormat();
            getPlayer().setFormat(tempFormat != null ? tempFormat : getPlayerData().getFormat(FormatItem.TYPE_VIDEO));
            // The display wasn't matched to a video loaded with no video track (see AutoFrameRateController#skipAfr). FIX: once the video
            // track is back (see AutoFrameRateController#onTrackChanged): applied here, there was none yet, and it stayed so.
        }

        applyAudioOnlyButtonState();
    }

    /**
     * The player plays on out of sight, not in PIP (e.g. Home pressed, see PlaybackFragment#onStop). With the background playback Only
     * audio, the video goes off as the player's Audio only button turns it off (see #applyAudioOnly): its formats aren't downloaded or
     * decoded, and it stays off, saved, till the button turns it on again. FIX: the video's track played on to a surface nobody saw.
     */
    public void onBackgroundPlayback() {
        if (getPlayer() == null || getPlayerData().getBackgroundMode() != PlayerData.BACKGROUND_MODE_SOUND
                || getPlayerData().isVideoOff()) {
            return;
        }

        applyAudioOnly(PlayerUI.BUTTON_OFF, Plays.VIDEO_OFF_BY_BACKGROUND);
    }

    /**
     * On (highlighted) while the video is off. Read from the settings, not from the track playing: the player's video track is none too
     * before its tracks are known.
     */
    private void applyAudioOnlyButtonState() {
        if (getPlayer() != null) {
            getPlayer().setButtonState(R.id.action_audio_only, getPlayerData().isVideoOff() ? PlayerUI.BUTTON_ON : PlayerUI.BUTTON_OFF);
        }
    }

    private void applyAfr() {
        if (getPlayer() == null) {
            return;
        }

        getController(AutoFrameRateController.class).applyAfr();
        applyAfrButtonState();
    }

    /**
     * Read from the settings: the AFR may be turned on or off elsewhere (e.g. the player's menu)
     */
    private void applyAfrButtonState() {
        if (getPlayer() != null) {
            getPlayer().setButtonState(R.id.action_afr, getPlayerData().isAfrEnabled() ? PlayerUI.BUTTON_ON : PlayerUI.BUTTON_OFF);
        }
    }

    private void applyRepeatMode(int buttonState) {
        if (getPlayer() == null) {
            return;
        }

        int nextMode = getNextRepeatMode(buttonState);

        // The mode of the music videos in a music video, with Music autoplay on
        MusicAutoplayManager.setPlaybackMode(getContext(), getVideo(), nextMode);
        getPlayer().setButtonState(R.id.action_repeat, nextMode);
        onPlaybackModeChanged();
    }

    /**
     * The next video of the video playing goes with the mode now, not from the video after it (SmartTube #6437): Shuffle picks a random one
     */
    private void onPlaybackModeChanged() {
        VideoLoaderController loader = getController(VideoLoaderController.class);

        if (loader != null) {
            loader.onPlaybackModeChanged();
        }
    }

    private void showPlaybackModeDialog() {
        if (getPlayer() == null) {
            return;
        }

        OptionCategory category = AppDialogUtil.createPlaybackModeCategory(
                getContext(), getVideo(), () -> {
                    // Picked later: the player may be gone (e.g. the opaque dialog of Android 8 stops it)
                    if (getPlayer() == null) {
                        return;
                    }

                    getPlayer().setButtonState(R.id.action_repeat, MusicAutoplayManager.getPlaybackMode(getContext(), getVideo()));
                    onPlaybackModeChanged();
                });

        AppDialogPresenter settingsPresenter = getAppDialogPresenter();
        settingsPresenter.appendRadioCategory(category.title, category.options);
        settingsPresenter.showDialog();
    }

    private int getNextRepeatMode(int buttonState) {
        Integer[] modeList = {PlayerConstants.PLAYBACK_MODE_ALL, PlayerConstants.PLAYBACK_MODE_ONE, PlayerConstants.PLAYBACK_MODE_SHUFFLE,
                PlayerConstants.PLAYBACK_MODE_LIST, PlayerConstants.PLAYBACK_MODE_REVERSE_LIST, PlayerConstants.PLAYBACK_MODE_PAUSE, PlayerConstants.PLAYBACK_MODE_CLOSE};
        int nextMode = Helpers.getNextValue(modeList, buttonState);
        return nextMode;
    }

    private void reorderSubtitles(List<FormatItem> subtitleFormats) {
        if (subtitleFormats == null || subtitleFormats.isEmpty()) {
            return;
        }

        // Move last format to the top
        int begin = subtitleFormats.get(0).isDefault() ? 1 : 0;
        List<FormatItem> topSubtitles = new ArrayList<>();
        for (FormatItem item : getPlayerData().getLastSubtitleFormats()) {
            if (item == null || item.getLanguage() == null) { // skip empty formats
                continue;
            }
            int index = 0;
            while (index != -1) {
                index = subtitleFormats.indexOf(item);
                if (index != -1) {
                    topSubtitles.add(subtitleFormats.remove(index));
                }
            }
        }
        subtitleFormats.addAll(subtitleFormats.size() < begin ? 0 : begin, topSubtitles);
    }

    private void showNotificationsDialog() {
        if (getPlayer() == null || getVideo() == null || getVideo().notificationStates == null) {
            return;
        }

        AppDialogPresenter settingsPresenter = getAppDialogPresenter();

        List<OptionItem> items = new ArrayList<>();

        for (NotificationState item : getVideo().notificationStates) {
            items.add(UiOptionItem.from(item.getTitle(), optionItem -> {
                if (optionItem.isSelected()) {
                    MediaServiceManager.instance().setNotificationState(item, error -> MessageHelpers.showMessage(getContext(), ErrorMessages.describe(error)));
                    // The player may be gone by the time a row is picked (the video is held weakly, see PlaybackPresenter.getVideo)
                    Video video = getVideo();
                    if (video != null) {
                        video.isSubscribed = true;
                        syncCollaboratorSubscription(video);
                    }
                    if (getPlayer() != null) {
                        getPlayer().setButtonState(R.id.action_subscribe, PlayerUI.BUTTON_ON);
                    }
                }
            }, item.isSelected()));
        }

        settingsPresenter.appendRadioCategory(getContext().getString(R.string.header_notifications), items);
        settingsPresenter.showDialog(getContext().getString(R.string.header_notifications));
    }

    private void showScreenOffDialog() {
        AppDialogPresenter settingsPresenter = getAppDialogPresenter();
        OptionCategory dimmingCategory =
                AppDialogUtil.createPlayerScreenOffDimmingCategory(getContext(), () -> {
                    prepareScreenOff();
                    applyScreenOff(PlayerUI.BUTTON_OFF);
                    applyScreenOffTimeout(PlayerUI.BUTTON_OFF);
                });
        OptionCategory category =
                AppDialogUtil.createPlayerScreenOffTimeoutCategory(getContext(), () -> {
                    prepareScreenOff();
                    applyScreenOff(PlayerUI.BUTTON_OFF);
                    applyScreenOffTimeout(PlayerUI.BUTTON_OFF);
                });
        settingsPresenter.appendRadioCategory(dimmingCategory.title, dimmingCategory.options);
        settingsPresenter.appendRadioCategory(category.title, category.options);
        settingsPresenter.showDialog(getContext().getString(R.string.screen_dimming));
    }

    private void showSoundOffDialog() {
        if (getPlayer() == null) {
            return;
        }

        AppDialogPresenter settingsPresenter = getAppDialogPresenter();
        OptionCategory audioVolumeCategory = AppDialogUtil.createAudioVolumeCategory(getContext(), () -> {
            applySoundOff(getPlayerData().getPlayerVolume() == 0 ? PlayerUI.BUTTON_OFF : PlayerUI.BUTTON_ON);
            // FIX (fork): as a video's start sets it: the one chosen alone dropped the normalization and the Shorts' half
            VideoStateController stateController = getController(VideoStateController.class);
            if (stateController != null) {
                stateController.restoreVolume();
            }
        });
        OptionCategory pitchEffectCategory = AppDialogUtil.createPitchEffectCategory(getContext());
        settingsPresenter.appendCategory(audioVolumeCategory);
        settingsPresenter.appendCategory(pitchEffectCategory);
        settingsPresenter.showDialog(getContext().getString(R.string.player_volume));
    }

    private void openChannel() {
        openChannel(getVideo());
    }

    /**
     * @param item the video, or a channel of its collaboration (see Video.collaborators)
     */
    private void openChannel(Video item) {
        // Child mode keeps to the subscribed channels. Checked before the player goes to the background.
        ChildModeManager.instance(getContext()).checkChannel(getContext(), item != null ? item.channelId : null, () -> {
            startTempBackgroundMode(ChannelPresenter.class);
            ChannelPresenter.instance(getContext()).openChannel(item);
        });
    }

    /**
     * The channels of the collaboration, as YouTube's Collaborators panel: each one opened, subscribed to or blocked
     */
    private void showCollaborators(Video video) {
        CollaboratorsPresenter.instance(getContext()).show(video.collaborators, new CollaboratorsPresenter.Listener() {
            @Override
            public void onOpenChannel(Video channel) {
                openChannel(channel);
            }

            @Override
            public void onSubscriptionChanged(Video channel) {
                // The Subscribe button is the uploader's
                if (getPlayer() != null && video == getVideo() && Helpers.equals(channel.channelId, video.channelId)) {
                    video.isSubscribed = channel.isSubscribed;
                    getPlayer().setButtonState(R.id.action_subscribe, video.isSubscribed ? PlayerUI.BUTTON_ON : PlayerUI.BUTTON_OFF);
                }
            }
        });
    }

    /**
     * The uploader's row of the Collaborators panel follows the Subscribe button
     */
    private static void syncCollaboratorSubscription(Video video) {
        for (Video channel : video.collaborators) {
            if (Helpers.equals(channel.channelId, video.channelId)) {
                channel.isSubscribed = video.isSubscribed;
            }
        }
    }

    /**
     * The uploader's avatar, or the first two of a collaboration's channels
     */
    private static List<String> getChannelIconUrls(MediaItemMetadata metadata) {
        List<String> urls = new ArrayList<>();

        for (Collaborator collaborator : metadata.getCollaborators()) {
            if (collaborator.getAvatarUrl() != null) {
                urls.add(collaborator.getAvatarUrl());
            }
        }

        if (urls.size() < 2) {
            urls.clear();

            if (metadata.getAuthorImageUrl() != null) {
                urls.add(metadata.getAuthorImageUrl());
            }
        }

        return urls;
    }

    private void showDebugInfo() {
        if (getPlayer() == null) {
            return;
        }

        getPlayer().showDebugInfo(mDebugViewEnabled);
        getPlayer().setButtonState(R.id.action_video_stats, mDebugViewEnabled ? PlayerUI.BUTTON_ON : PlayerUI.BUTTON_OFF);
    }
}
