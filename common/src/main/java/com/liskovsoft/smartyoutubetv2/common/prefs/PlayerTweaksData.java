package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.annotation.SuppressLint;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.LiveEdge;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.StartBuffer;
import com.liskovsoft.smartyoutubetv2.common.prefs.common.PendingSave;
import android.content.Context;
import android.text.TextUtils;
import android.os.Build.VERSION;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.AudioKeepAlive;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs.ProfileChangeListener;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.service.internal.MediaServiceData;
import com.liskovsoft.youtubeapi.websignin.WebSignInService;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class PlayerTweaksData implements ProfileChangeListener {
    static final String VIDEO_PLAYER_TWEAKS_DATA = "video_player_tweaks_data";
    public static final int PLAYER_DATA_SOURCE_DEFAULT = 0;
    public static final int PLAYER_DATA_SOURCE_OKHTTP = 1;
    public static final int PLAYER_DATA_SOURCE_CRONET = 2;
    public static final int PLAYER_BUTTON_VIDEO_ZOOM = 1;
    public static final int PLAYER_BUTTON_SEARCH = 1 << 1;
    public static final int PLAYER_BUTTON_PIP = 1 << 2;
    //public static final int PLAYER_BUTTON_SCREEN_OFF = 1 << 3;
    public static final int PLAYER_BUTTON_PLAYBACK_QUEUE = 1 << 4;
    public static final int PLAYER_BUTTON_VIDEO_SPEED = 1 << 5;
    public static final int PLAYER_BUTTON_VIDEO_STATS = 1 << 6;
    public static final int PLAYER_BUTTON_OPEN_CHANNEL = 1 << 7;
    public static final int PLAYER_BUTTON_SUBTITLES = 1 << 8;
    public static final int PLAYER_BUTTON_SUBSCRIBE = 1 << 9;
    public static final int PLAYER_BUTTON_LIKE = 1 << 10;
    public static final int PLAYER_BUTTON_DISLIKE = 1 << 11;
    public static final int PLAYER_BUTTON_ADD_TO_PLAYLIST = 1 << 12;
    public static final int PLAYER_BUTTON_PLAY_PAUSE = 1 << 13;
    public static final int PLAYER_BUTTON_REPEAT_MODE = 1 << 14;
    public static final int PLAYER_BUTTON_NEXT = 1 << 15;
    public static final int PLAYER_BUTTON_PREVIOUS = 1 << 16;
    public static final int PLAYER_BUTTON_HIGH_QUALITY = 1 << 17;
    public static final int PLAYER_BUTTON_VIDEO_INFO = 1 << 18;
    public static final int PLAYER_BUTTON_SHARE = 1 << 19;
    public static final int PLAYER_BUTTON_SEEK_INTERVAL = 1 << 20;
    public static final int PLAYER_BUTTON_CONTENT_BLOCK = 1 << 21;
    public static final int PLAYER_BUTTON_CHAT = 1 << 22;
    public static final int PLAYER_BUTTON_VIDEO_ROTATE = 1 << 23;
    public static final int PLAYER_BUTTON_SCREEN_DIMMING = 1 << 24;
    public static final int PLAYER_BUTTON_SOUND_OFF = 1 << 25;
    public static final int PLAYER_BUTTON_AFR = 1 << 26;
    public static final int PLAYER_BUTTON_VIDEO_FLIP = 1 << 27;
    public static final int PLAYER_BUTTON_NEXT_FRAME = 1 << 28;
    public static final int PLAYER_BUTTON_TIMESTAMPS = 1 << 29;
    // NOTE: 1 << 30 marks the old format (see updateDefaultValues). 1 << 3 may still be on in the old values. 1 << 31 is the sign. So
    // the buttons after 1 << 29 are in the second field, from 1L << 32 (see PLAYER_BUTTONS2_DATA).
    public static final long PLAYER_BUTTON_VIDEO_LINKS = 1L << 32;
    /**
     * Turns the auto-hide of the top right corner clocks on or off for the video playing (see PlayerUIController). Turned on and
     * off in Time options too, not on by default. Shown only while one of the corner clocks is.
     */
    public static final long PLAYER_BUTTON_CLOCKS = 1L << 33;
    /**
     * Turns the video track off and on (see PlayerUIController#applyAudioOnly): its formats aren't downloaded while it's off. Not on by
     * default, but shown while the video is off (see VideoPlayerGlue#isButtonShown).
     */
    public static final long PLAYER_BUTTON_AUDIO_ONLY = 1L << 34;
    /**
     * Makes the live indicator of a live stream (the dot and LIVE) a button while it's behind its live position, the dot grey: pressed,
     * to the live position, as Next (see VideoStateController). Not on by default: a label only, as it was. Electric Eel's: a bit far
     * from upstream's next ones, saved apart (see LIVE_BUTTON_DATA).
     */
    public static final long PLAYER_BUTTON_LIVE = 1L << 62;
    /**
     * The audio options of the video playing, kept for the next ones (see HQDialogController#onAudioClicked). Not on by default.
     * Saved apart from upstream's, as the Live one (see AUDIO_BUTTON_DATA).
     */
    public static final long PLAYER_BUTTON_AUDIO = 1L << 61;
    /**
     * Picks SABR or DASH for the video playing, the one it plays with checked (see HQDialogController#onStreamTypeClicked,
     * VideoLoaderController#pickStreamType). Not on by default.
     */
    public static final long PLAYER_BUTTON_STREAM_TYPE = 1L << 35;
    /**
     * Hypes the video playing (see HypePresenter). By default on with the web sign-in it needs, off without (see isHypeDefault): on here
     * is one turned on without the sign-in.
     */
    public static final long PLAYER_BUTTON_HYPE = 1L << 36;
    /**
     * Not a button: {@link #PLAYER_BUTTON_HYPE} was turned off with the web sign-in
     */
    private static final long PLAYER_BUTTON_HYPE_OFF = 1L << 37;
    public static final long PLAYER_BUTTON_DEFAULT = PLAYER_BUTTON_SEARCH | PLAYER_BUTTON_PIP | PLAYER_BUTTON_SCREEN_DIMMING | PLAYER_BUTTON_VIDEO_SPEED |
            PLAYER_BUTTON_VIDEO_STATS | PLAYER_BUTTON_OPEN_CHANNEL | PLAYER_BUTTON_SUBTITLES | PLAYER_BUTTON_SUBSCRIBE |
            PLAYER_BUTTON_LIKE | PLAYER_BUTTON_DISLIKE | PLAYER_BUTTON_ADD_TO_PLAYLIST | PLAYER_BUTTON_PLAY_PAUSE |
            PLAYER_BUTTON_REPEAT_MODE | PLAYER_BUTTON_NEXT | PLAYER_BUTTON_PREVIOUS | PLAYER_BUTTON_HIGH_QUALITY |
            PLAYER_BUTTON_VIDEO_INFO | PLAYER_BUTTON_CHAT | PLAYER_BUTTON_CONTENT_BLOCK | PLAYER_BUTTON_TIMESTAMPS | PLAYER_BUTTON_VIDEO_LINKS;
    /**
     * The buttons on by default that came after the buttons were first saved: the saved ones don't have them (see addNewDefaultButtons).
     * Not Video links: the second field came with it, so a saved one has it already (turned off, if it's off). Its mark isn't synced,
     * so with it here an account's off from another device would be turned on again where the account wasn't loaded yet.
     */
    private static final long PLAYER_BUTTONS_NEW_DEFAULT = PLAYER_BUTTON_TIMESTAMPS;
    /**
     * Which of the first field's {@link #PLAYER_BUTTONS_NEW_DEFAULT} were turned on already. Kept apart from
     * {@link #VIDEO_PLAYER_TWEAKS_DATA}: SmartTube adds its values at the end of that one.
     */
    static final String PLAYER_BUTTONS_ADDED_DATA = "player_buttons_added_data";
    /**
     * The second field of the buttons, from 1L << 32: the first is an int of {@link #VIDEO_PLAYER_TWEAKS_DATA}, which SmartTube shares
     */
    static final String PLAYER_BUTTONS2_DATA = "player_buttons2_data";
    /**
     * Which of the second field's {@link #PLAYER_BUTTONS_NEW_DEFAULT} were turned on already. Not with the first field's: a version
     * before the second field reads that one as an int.
     */
    static final String PLAYER_BUTTONS2_ADDED_DATA = "player_buttons2_added_data";
    /**
     * The next decoder tried when one can't start (see #isDecoderFallbackEnabled), Electric Eel's: kept apart from
     * {@link #VIDEO_PLAYER_TWEAKS_DATA}, where SmartTube adds its values at the end. The account's, as the other settings (see
     * AppPrefs#PROFILE_DATA_KEYS), but not synced to its other devices (see SyncedSettings): it's for this one's decoders.
     */
    static final String DECODER_FALLBACK_DATA = "decoder_fallback_data";
    /**
     * The kinds of videos Tunneled video playback isn't for (see #isTunneled), Electric Eel's, not synced: for this box's decoders
     */
    static final String NOT_TUNNELED_DATA = "not_tunneled_data";
    /**
     * The position of Shorts remembered (see #isRememberPositionOfShortsEnabled), Electric Eel's: kept apart from
     * {@link #VIDEO_PLAYER_TWEAKS_DATA}, where SmartTube adds its values at the end. The account's, synced as the other settings of
     * the player (see SyncedSettings).
     */
    static final String SHORTS_POSITION_DATA = "shorts_position_data";
    /**
     * The badges of the playing tracks in the player (see #isPlayerBadgesEnabled), Electric Eel's: kept apart from
     * {@link #VIDEO_PLAYER_TWEAKS_DATA}, where SmartTube adds its values at the end. The account's, synced as the other settings of
     * the player (see SyncedSettings).
     */
    static final String PLAYER_BADGES_DATA = "player_badges_data";
    /**
     * The modern player's controls open on the progress bar (see #isSeekbarFocusEnabled), Electric Eel's: kept apart from
     * {@link #VIDEO_PLAYER_TWEAKS_DATA}, where SmartTube adds its values at the end. The account's, synced as the other settings of
     * the player (see SyncedSettings).
     */
    static final String SEEKBAR_FOCUS_DATA = "seekbar_focus_data";
    /**
     * The button held for the stats overlay (see #getHoldStatsKey) and its rows (see #isFullStatsEnabled), Electric Eel's: kept apart from {@link #VIDEO_PLAYER_TWEAKS_DATA},
     * where SmartTube adds its values at the end. The account's, synced as the other settings of the player (see SyncedSettings).
     */
    static final String HOLD_STATS_DATA = "hold_stats_data";
    /**
     * No button held for the stats overlay (the default), OK, or play/pause where OK's long presses don't work well
     */
    public static final int HOLD_STATS_OFF = 0;
    public static final int HOLD_STATS_OK = 1;
    public static final int HOLD_STATS_PLAY_PAUSE = 2;
    /**
     * The controls open on play/pause (the default), on the progress bar, or on the control focused when they were shown last
     */
    public static final int CONTROLS_FOCUS_PLAY_PAUSE = 0;
    public static final int CONTROLS_FOCUS_SEEKBAR = 1;
    public static final int CONTROLS_FOCUS_LAST = 2;
    /**
     * Live stream buffer (see #getLiveBufferMs), Electric Eel's: kept apart from {@link #VIDEO_PLAYER_TWEAKS_DATA}, where SmartTube adds
     * its values at the end. Not saved yet, automatic, whatever "Disable buffer on streams" there was. 15 s saved without the
     * 2nd value, the default then: automatic too. The account's, but not synced to
     * its other devices, as the other buffers (see SyncedSettings): it's for this one's network.
     */
    static final String LIVE_BUFFER_DATA = "live_buffer_data";
    /**
     * Buffer before playback (see #getStartBufferMs), Electric Eel's, not synced: for this box's network, as the other buffers
     */
    static final String START_BUFFER_DATA = "start_buffer_data";
    /**
     * How far a resumed video goes back (see #getResumeBackMs), Electric Eel's
     */
    static final String RESUME_BACK_DATA = "resume_back_data";
    /**
     * By how long ago the video was left
     */
    public static final int RESUME_BACK_BY_TIME = -1;
    /**
     * FIX (fork): the live indicator as a button (see PLAYER_BUTTON_LIVE), apart from {@link #PLAYER_BUTTONS2_DATA}, which upstream's
     * devices share: it was 1L << 35 there, upstream's stream type, which was 1L << 36 here. Synced (see SyncedSettings).
     */
    static final String LIVE_BUTTON_DATA = "live_button_data";
    /**
     * See PLAYER_BUTTON_AUDIO
     */
    static final String AUDIO_BUTTON_DATA = "audio_button_data";
    private static final long OLD_BUTTON_LIVE = 1L << 35;
    private static final long OLD_BUTTON_STREAM_TYPE = 1L << 36;
    /**
     * The order of the buttons of each player, at its index (see {@link PlayerButtons#PLAYER_CLASSIC}): empty while it was never
     * changed
     */
    static final String PLAYER_BUTTONS_ORDER_DATA = "player_buttons_order_data";
    /**
     * The engine picked for the player's connections, empty till one is: OkHttp then, on every install. It was in
     * {@link #VIDEO_PLAYER_TWEAKS_DATA}, saved with the other values whether it was picked or the default of its time (Cronet, or the
     * device's own engine): no telling which, so that one isn't read anymore.
     */
    static final String PLAYER_ENGINE_DATA = "player_engine_data";
    /**
     * The chat, then the comments, put on the right by the user. {@link #VIDEO_PLAYER_TWEAKS_DATA} has only the left, and not chosen isn't
     * the right in a right-to-left language (see {@link #isChatPlacedLeft()}). Not in there: its next fields are SmartTube's.
     */
    static final String PLAYER_PLACES_DATA = "player_places_data";
    /**
     * The audio kept awake (see #isKeepAudioAliveEnabled), Electric Eel's: kept apart from {@link #VIDEO_PLAYER_TWEAKS_DATA}, where
     * SmartTube adds its values at the end. The account's, as the other settings (see AppPrefs#PROFILE_DATA_KEYS), but not synced to its
     * other devices (see SyncedSettings): it's for this one's soundbar or receiver.
     */
    static final String KEEP_AUDIO_ALIVE_DATA = "keep_audio_alive_data";
    public static final int DNS_TYPE_SYSTEM = GlobalPreferences.DNS_TYPE_SYSTEM;
    public static final int DNS_TYPE_IPV4 = GlobalPreferences.DNS_TYPE_IPV4;
    public static final int DNS_TYPE_GOOGLE = GlobalPreferences.DNS_TYPE_GOOGLE;
    public static final int DNS_TYPE_CLOUDFLARE = GlobalPreferences.DNS_TYPE_CLOUDFLARE;
    public static final int DNS_TYPE_QUAD9 = GlobalPreferences.DNS_TYPE_QUAD9;
    public static final int DNS_TYPE_ADGUARD = GlobalPreferences.DNS_TYPE_ADGUARD;
    public static final int DNS_TYPE_CUSTOM = GlobalPreferences.DNS_TYPE_CUSTOM;
    public static final int DNS_PROTOCOL_PLAIN = GlobalPreferences.DNS_PROTOCOL_PLAIN;
    public static final int DNS_PROTOCOL_DOH = GlobalPreferences.DNS_PROTOCOL_DOH;
    @SuppressLint("StaticFieldLeak")
    private static PlayerTweaksData sInstance;

    interface WebSignInState {
        /**
         * @return the account in use has the web sign-in (see WebSignInService)
         */
        boolean isSignedIn();
    }

    private final AppPrefs mPrefs;
    private WebSignInState mWebSignIn = () -> WebSignInService.isSignedIn(MediaServiceManager.instance().getSelectedAccount());
    private boolean mIsAmlogicFixEnabled;
    private boolean mIsAmazonFrameDropFixEnabled;
    private boolean mIsSonyFrameDropFixEnabled;
    private boolean mIsSnapToVsyncDisabled;
    private boolean mIsProfileLevelCheckSkipped;
    private boolean mIsSWDecoderForced;
    private boolean mIsTextureViewEnabled;
    private boolean mIsSetOutputSurfaceWorkaroundEnabled;
    private boolean mIsAudioSyncFixEnabled;
    private boolean mIsLiveButtonEnabled;
    /**
     * A file of the buttons couldn't be read (see restoreMovableButtons), the old ones may not be moved yet: none is saved till it can be
     */
    private boolean mIsButtonsMovePutOff;
    /**
     * Changed and not saved yet, kept over the ones read again (see restoreKeepingEdits): the buttons, and the players whose order was
     */
    private long mEditedButtons;
    private final Set<Integer> mEditedOrders = new HashSet<>();
    private final UnreadGuard mUnreadGuard;
    // Each with its own file (see SettingsRecord)
    private final SettingsRecord mKeepAudioAlive;
    private final SettingsRecord mDecoderFallback;
    private final SettingsRecord mShortsPosition;
    private final SettingsRecord mPlayerBadges;
    private final SettingsRecord mHoldStats;
    private final SettingsRecord mControlsFocus; // on the seekbar (before the choices), and the choice
    private final SettingsRecord mLiveBuffer; // and whether it's saved since the default isn't 15 s
    private final SettingsRecord mStartBuffer;
    private final SettingsRecord mNotTunneled;
    private final SettingsRecord mResumeBack;
    private final SettingsRecord mPlayerPlaces; // the chat on the right, the comments on the right
    private final SettingsRecord mPlayerEngine; // saved only once picked
    private final SettingsRecord mAudioButton;
    private final SettingsRecord[] mRecords;
    private boolean mIsSameAccount; // read again (see restoreKeepingEdits)
    private boolean mIsKeepFinishedActivityEnabled;
    private boolean mIsHlsStreamsForced;
    private boolean mIsDashUrlStreamsForced;
    private boolean mIsPlaybackNotificationsDisabled;
    private boolean mIsTunneledPlaybackEnabled;
    private int mPlayerButtons;
    /**
     * The second field of the buttons (see {@link #PLAYER_BUTTONS2_DATA}), shifted down by 32
     */
    private int mPlayerButtons2;
    /**
     * The buttons of each player in order, all of them (see {@link PlayerButtons#getButtons}). Empty for a player whose order was
     * never changed: it has its default one.
     */
    private final List<List<Long>> mPlayerButtonsOrder = new ArrayList<>();
    private boolean mIsAltPresetsEnabled;
    private boolean mIsRememberPositionOfShortVideosEnabled;
    private boolean mIsRememberPositionOfLiveVideosEnabled;
    private boolean mIsSuggestionsDisabled;
    private boolean mIsAvcOverVp9Preferred;
    private boolean mIsChatPlacedLeft;
    private boolean mIsCommentsPlacedLeft;
    private boolean mIsRealChannelIconEnabled;
    private float mPixelRatio;
    private boolean mIsQualityInfoBitrateEnabled;
    private boolean mIsAudioTimeStretchingEnabled;
    private boolean mIsSpeedButtonOldBehaviorEnabled;
    private boolean mIsButtonLongClickEnabled;
    private boolean mIsLongSpeedListEnabled;
    private boolean mIsExtraLongSpeedListEnabled;
    private boolean mUnlockAllFormats;
    private boolean mIsSectionPlaylistEnabled;
    private boolean mIsScreenOffTimeoutEnabled;
    private boolean mIsBootScreenOffEnabled;
    private int mScreenOffTimeoutSec;
    private int mScreenOffDimmingPercents;
    private boolean mIsUIAnimationsEnabled;
    private boolean mIsLikesCounterEnabled;
    private boolean mIsChapterNotificationEnabled;
    private boolean mIsPlayerUiOnNextEnabled;
    private boolean mIsPlayerAutoVolumeEnabled;
    private boolean mIsSyncRowButtonIndexEnabled;
    private boolean mIsUnsafeAudioFormatsEnabled;
    private boolean mIsLoopShortsEnabled;
    private boolean mIsQuickSkipShortsEnabled;
    private boolean mIsQuickSkipShortsAltEnabled;
    private boolean mIsQuickSkipVideosEnabled;
    private boolean mIsQuickSkipVideosAltEnabled;
    private boolean mIsQuickSkipChaptersEnabled;
    private boolean mIsOculusQuestFixEnabled;
    private boolean mIsAudioFocusEnabled;
    private boolean mIsNetworkErrorFixingDisabled;
    private boolean mIsDontResizeVideoToFitDialogEnabled;
    private boolean mIsSuggestionsHorizontallyScrolled;
    private boolean mIsQueueRespectsPlaybackMode;
    private final PendingSave mPersistDataInt = new PendingSave(this::persistDataInt);

    private PlayerTweaksData(Context context) {
        mPrefs = AppPrefs.instance(context);
        mUnreadGuard = new UnreadGuard(mPrefs, VIDEO_PLAYER_TWEAKS_DATA, this::getTweaks,
                () -> restoreKeepingEdits(this::onProfileChanged)).withBits(13); // the buttons
        mKeepAudioAlive = new SettingsRecord(mPrefs, KEEP_AUDIO_ALIVE_DATA, false);
        mDecoderFallback = new SettingsRecord(mPrefs, DECODER_FALLBACK_DATA, false);
        mShortsPosition = new SettingsRecord(mPrefs, SHORTS_POSITION_DATA, false);
        mPlayerBadges = new SettingsRecord(mPrefs, PLAYER_BADGES_DATA, true);
        mHoldStats = new SettingsRecord(mPrefs, HOLD_STATS_DATA, HOLD_STATS_OFF, false);
        mControlsFocus = new SettingsRecord(mPrefs, SEEKBAR_FOCUS_DATA, false, CONTROLS_FOCUS_PLAY_PAUSE) {
            @Override
            protected String[] convert(String[] saved) {
                // The switch's before the choices: seekbar or play/pause
                return saved.length == 1 && Helpers.parseBoolean(saved[0])
                        ? new String[] {saved[0], String.valueOf(CONTROLS_FOCUS_SEEKBAR)} : saved;
            }
        };
        mLiveBuffer = new SettingsRecord(mPrefs, LIVE_BUFFER_DATA, LiveEdge.AUTO_BUFFER, true) {
            @Override
            protected String[] convert(String[] saved) {
                return Helpers.parseInt(saved, 0, 0) == LiveEdge.OFFICIAL_BUFFER_MS && !Helpers.parseBoolean(saved, 1, false)
                        ? null : new String[] {saved[0]};
            }
        };
        mStartBuffer = new SettingsRecord(mPrefs, START_BUFFER_DATA, 0);
        mNotTunneled = new SettingsRecord(mPrefs, NOT_TUNNELED_DATA, 0);
        mResumeBack = new SettingsRecord(mPrefs, RESUME_BACK_DATA, 0);
        mPlayerPlaces = new SettingsRecord(mPrefs, PLAYER_PLACES_DATA, false, false);
        mPlayerEngine = new SettingsRecord(mPrefs, PLAYER_ENGINE_DATA, PLAYER_DATA_SOURCE_OKHTTP);
        mAudioButton = new SettingsRecord(mPrefs, AUDIO_BUTTON_DATA, false);
        mRecords = new SettingsRecord[] {mKeepAudioAlive, mDecoderFallback, mShortsPosition, mPlayerBadges, mHoldStats, mControlsFocus,
                mLiveBuffer, mStartBuffer, mResumeBack, mPlayerPlaces, mAudioButton, mNotTunneled};
        mPrefs.addListener(this);
        restoreData();
    }

    public static PlayerTweaksData instance(Context context) {
        if (sInstance == null) {
            sInstance = new PlayerTweaksData(context.getApplicationContext());
        }

        return sInstance;
    }

    public boolean isAmlogicFixEnabled() {
        return mIsAmlogicFixEnabled;
    }

    public void setAmlogicFixEnabled(boolean enable) {
        mIsAmlogicFixEnabled = enable;
        persistData();
    }

    public boolean isAmazonFrameDropFixEnabled() {
        return mIsAmazonFrameDropFixEnabled;
    }

    public void setAmazonFrameDropFixEnabled(boolean enable) {
        mIsAmazonFrameDropFixEnabled = enable;
        persistData();
    }

    public boolean isSonyFrameDropFixEnabled() {
        return mIsSonyFrameDropFixEnabled;
    }

    public void setSonyFrameDropFixEnabled(boolean enable) {
        mIsSonyFrameDropFixEnabled = enable;
        persistData();
    }

    public boolean isSnappingToVsyncDisabled() {
        return mIsSnapToVsyncDisabled;
    }

    public void setSnappingToVsyncDisabled(boolean disable) {
        mIsSnapToVsyncDisabled = disable;
        persistData();
    }

    public boolean isProfileLevelCheckSkipped() {
        return mIsProfileLevelCheckSkipped;
    }

    public void setProfileLevelCheckSkipped(boolean enable) {
        mIsProfileLevelCheckSkipped = enable;
        persistData();
    }

    public boolean isSWDecoderForced() {
        return mIsSWDecoderForced;
    }

    public void setSWDecoderForced(boolean force) {
        mIsSWDecoderForced = force;
        persistData();
    }

    public boolean isTextureViewEnabled() {
        return mIsTextureViewEnabled;
    }

    public void setTextureViewEnabled(boolean enable) {
        mIsTextureViewEnabled = enable;
        persistData();
    }

    public boolean isSetOutputSurfaceWorkaroundEnabled() {
        return mIsSetOutputSurfaceWorkaroundEnabled;
    }

    /**
     * Need to be enabled on older version of ExoPlayer (e.g. 2.10.6).<br/>
     * It's because there's no tweaks for modern devices.
     */
    public void setSetOutputSurfaceWorkaroundEnabled(boolean enable) {
        mIsSetOutputSurfaceWorkaroundEnabled = enable;
        persistData();
    }

    public boolean isAudioSyncFixEnabled() {
        return mIsAudioSyncFixEnabled;
    }

    public void setAudioSyncFixEnabled(boolean enable) {
        mIsAudioSyncFixEnabled = enable;
        persistData();
    }

    /**
     * Silence plays while the app is open and no video plays sound, so the audio output, and a soundbar or receiver after it, doesn't go
     * idle (see AudioKeepAlive)
     */
    public boolean isKeepAudioAliveEnabled() {
        return mKeepAudioAlive.getBoolean(0);
    }

    public void setKeepAudioAliveEnabled(boolean enable) {
        mKeepAudioAlive.set(0, enable);
        persistData();
    }

    /**
     * A decoder that can't start makes the player try the format's next one, usually the software decoder, instead of failing (see
     * CustomOverridesRenderersFactory). Off by default: a software decoder may stutter at sizes the hardware one plays.
     */
    public boolean isDecoderFallbackEnabled() {
        return mDecoderFallback.getBoolean(0);
    }

    public void setDecoderFallbackEnabled(boolean enable) {
        mDecoderFallback.set(0, enable);
        persistData();
    }

    /**
     * Fix crashes on chinese projectors
     */
    public boolean isKeepFinishedActivityEnabled() {
        return mIsKeepFinishedActivityEnabled;
    }

    /**
     * Fix crashes on chinese projectors
     */
    public void setKeepFinishedActivityEnabled(boolean enable) {
        mIsKeepFinishedActivityEnabled = enable;
        persistData();
    }

    public boolean isHlsStreamsForced() {
        return mIsHlsStreamsForced;
    }

    public void setHlsStreamsForced(boolean enable) {
        mIsHlsStreamsForced = enable;
        mIsDashUrlStreamsForced = false;
        persistData();
    }

    public boolean isDashUrlStreamsForced() {
        return mIsDashUrlStreamsForced;
    }

    public void setDashUrlStreamsForced(boolean enable) {
        mIsDashUrlStreamsForced = enable;
        mIsHlsStreamsForced = false;
        persistData();
    }

    public boolean isPlaybackNotificationsDisabled() {
        return mIsPlaybackNotificationsDisabled;
    }

    public void setPlaybackNotificationsDisabled(boolean disable) {
        mIsPlaybackNotificationsDisabled = disable;
        persistData();
    }

    public boolean isTunneledPlaybackEnabled() {
        return mIsTunneledPlaybackEnabled;
    }

    /**
     * Tunneled video playback, while it's on, is for this kind of videos: for all of them by default
     *
     * @param kind see TunneledKinds
     */
    public boolean isTunneled(int kind) {
        return (mNotTunneled.getInt(0) & kind) == 0;
    }

    public void setTunneled(int kind, boolean enable) {
        int kinds = mNotTunneled.getInt(0);
        mNotTunneled.set(0, enable ? kinds & ~kind : kinds | kind);
        persistData();
    }

    public void setTunneledPlaybackEnabled(boolean enable) {
        mIsTunneledPlaybackEnabled = enable;
        persistData();
    }

    public boolean isUnsafeAudioFormatsEnabled() {
        return mIsUnsafeAudioFormatsEnabled;
    }

    public void setUnsafeAudioFormatsEnabled(boolean enable) {
        mIsUnsafeAudioFormatsEnabled = enable;
        persistData();
    }

    public boolean isPlayerButtonEnabled(long menuItems) {
        readButtonsIfReadable();
        long buttons = getPlayerButtons();

        if ((menuItems & PLAYER_BUTTON_HYPE) != 0 && (buttons & (PLAYER_BUTTON_HYPE | PLAYER_BUTTON_HYPE_OFF)) == 0 && isHypeDefault()) {
            buttons |= PLAYER_BUTTON_HYPE;
        }

        return (buttons & menuItems) == menuItems;
    }

    public void setPlayerButtonEnabled(long playerButtons) {
        retryButtonsMove();
        setPlayerButtons(withHype(getPlayerButtons() | playerButtons, playerButtons, true));
        noteEditedButtons(playerButtons);
        editAudioButton(playerButtons, true);
        persistData();
    }

    public void setPlayerButtonDisabled(long playerButtons) {
        retryButtonsMove();
        setPlayerButtons(withHype(getPlayerButtons() & ~playerButtons, playerButtons, false));
        noteEditedButtons(playerButtons);
        editAudioButton(playerButtons, false);
        persistData();
    }

    /**
     * The buttons of a new user
     */
    public void setPlayerButtonsDefault() {
        retryButtonsMove();
        setPlayerButtons(PLAYER_BUTTON_DEFAULT);
        noteEditedButtons(~0L);
        editAudioButton(PLAYER_BUTTON_AUDIO, false);
        persistData();
    }

    /**
     * A record of its own, not one of setPlayerButtons
     */
    private void editAudioButton(long changed, boolean isEnabled) {
        if ((changed & PLAYER_BUTTON_AUDIO) != 0) {
            mAudioButton.set(0, isEnabled);
        }
    }

    /**
     * Hype turned on or off is saved only where it's not the default: the same as the default, it goes on following the web sign-in
     *
     * @param changed the buttons turned on or off, maybe without Hype
     */
    private long withHype(long buttons, long changed, boolean isEnabled) {
        if ((changed & PLAYER_BUTTON_HYPE) == 0) {
            return buttons;
        }

        buttons &= ~(PLAYER_BUTTON_HYPE | PLAYER_BUTTON_HYPE_OFF);

        if (isEnabled == isHypeDefault()) {
            return buttons;
        }

        return buttons | (isEnabled ? PLAYER_BUTTON_HYPE : PLAYER_BUTTON_HYPE_OFF);
    }

    /**
     * With the web sign-in of the account in use, but not in the child mode: its buttons are the ones it has itself (see
     * GeneralSettingsPresenter)
     */
    private boolean isHypeDefault() {
        return mWebSignIn.isSignedIn() && !GeneralData.instance(mPrefs.getContext()).isChildModeEnabled();
    }

    @VisibleForTesting
    void setWebSignIn(WebSignInState webSignIn) {
        mWebSignIn = webSignIn;
    }

    /**
     * Both fields of the buttons, the second from 1L << 32
     */
    private long getPlayerButtons() {
        return toLong(mPlayerButtons, mPlayerButtons2) | (mIsLiveButtonEnabled ? PLAYER_BUTTON_LIVE : 0)
                | (mAudioButton.getBoolean(0) ? PLAYER_BUTTON_AUDIO : 0);
    }

    private void setPlayerButtons(long playerButtons) {
        mIsLiveButtonEnabled = (playerButtons & PLAYER_BUTTON_LIVE) != 0;
        mPlayerButtons = (int) playerButtons;
        mPlayerButtons2 = (int) ((playerButtons & ~(PLAYER_BUTTON_LIVE | PLAYER_BUTTON_AUDIO)) >>> 32);
    }

    private static long toLong(int first, int second) {
        return (first & 0xFFFFFFFFL) | ((long) second << 32);
    }

    /**
     * All the buttons of the player in their order, the ones off too. Each row of the player shows its buttons in this order (see
     * {@link PlayerButtons#getRows}).
     *
     * @param player {@link PlayerButtons#PLAYER_CLASSIC} or {@link PlayerButtons#PLAYER_MODERN}
     */
    public List<Long> getPlayerButtonsOrder(int player) {
        readButtonsIfReadable();
        List<Long> order = mPlayerButtonsOrder.get(player);
        return Collections.unmodifiableList(order.isEmpty() ? PlayerButtons.getButtons(player) : order);
    }

    /**
     * @param row e.g. {@link PlayerButtons#CLASSIC_TOP_ROW}
     * @return false while the buttons of the row are in their default order
     */
    public boolean isPlayerButtonsRowReordered(int player, int row) {
        List<Long> rowButtons = PlayerButtons.getRows(player).get(row).buttons;
        List<Long> ordered = new ArrayList<>();

        for (Long button : getPlayerButtonsOrder(player)) {
            if (rowButtons.contains(button)) {
                ordered.add(button);
            }
        }

        return !ordered.equals(rowButtons);
    }

    /**
     * Buttons of the player in a new order, e.g. the ones on of a row: they take the places they had between them, the others stay
     * where they are. Left as they are when one isn't a button of the player or one is there twice.
     */
    public void setPlayerButtonsOrder(int player, List<Long> buttons) {
        retryButtonsMove();
        List<Long> order = getPlayerButtonsOrder(player);

        if (buttons == null || !order.containsAll(buttons) || new HashSet<>(buttons).size() != buttons.size()) {
            return;
        }

        List<Long> result = new ArrayList<>(order);
        int next = 0;

        for (int i = 0; i < result.size(); i++) {
            if (buttons.contains(result.get(i))) {
                result.set(i, buttons.get(next++));
            }
        }

        // Unchanged: a player never put in order keeps following the default one
        if (result.equals(order)) {
            return;
        }

        mPlayerButtonsOrder.set(player, result);

        mEditedOrders.add(player);
        persistData();
    }

    private void restorePlayerButtonsOrder(@Nullable String data, boolean isOld) {
        String[] split = Helpers.splitData(data);

        mPlayerButtonsOrder.clear();

        for (int player = 0; player < PlayerButtons.PLAYER_COUNT; player++) {
            List<Long> saved = new ArrayList<>(Helpers.parseLongList(split, player));

            if (isOld) {
                Collections.replaceAll(saved, OLD_BUTTON_STREAM_TYPE, PLAYER_BUTTON_STREAM_TYPE);
            }

            mPlayerButtonsOrder.add(withNewButtons(saved, PlayerButtons.getButtons(player)));
        }
    }

    /**
     * The saved order of a player's buttons with the ones that came after it was saved, each after the one it follows by default
     * (first when it's the first). Empty when there's none saved.
     */
    private static List<Long> withNewButtons(List<Long> saved, List<Long> defaultOrder) {
        List<Long> result = new ArrayList<>();

        for (Long button : saved) {
            if (defaultOrder.contains(button) && !result.contains(button)) {
                result.add(button);
            }
        }

        if (result.isEmpty()) {
            return result;
        }

        for (int i = 0; i < defaultOrder.size(); i++) {
            Long button = defaultOrder.get(i);

            // The one before it by default is there already: saved, or added just before
            if (!result.contains(button)) {
                result.add(i > 0 ? result.indexOf(defaultOrder.get(i - 1)) + 1 : 0, button);
            }
        }

        return result;
    }

    /**
     * Each player's order, at its index. An empty one is saved as a space (see Helpers.merge), so the next stays at its index.
     */
    private String mergePlayerButtonsOrder() {
        Object[] orders = new Object[PlayerButtons.PLAYER_COUNT];

        for (int player = 0; player < PlayerButtons.PLAYER_COUNT; player++) {
            orders[player] = Helpers.mergeList(mPlayerButtonsOrder.get(player));
        }

        return Helpers.mergeData(orders);
    }

    /**
     * The engine picked. The player's is OkHttp while something needs it (see Utils#getPlayerDataSource).
     */
    public int getPlayerDataSource() {
        return mPlayerEngine.getInt(0);
    }

    public void setPlayerDataSource(int dataSource) {
        mPlayerEngine.set(0, dataSource);
        mPlayerEngine.save();
        persistData();
    }

    public boolean isAltPresetsEnabled() {
        return mIsAltPresetsEnabled;
    }

    public void setAltPresetsEnabled(boolean enable) {
        mIsAltPresetsEnabled = enable;
        persistData();
    }

    public boolean isAvcOverVp9Preferred() {
        return mIsAvcOverVp9Preferred;
    }

    public void setAvcOverVp9Preferred(boolean prefer) {
        mIsAvcOverVp9Preferred = prefer;
        persistData();
    }

    /**
     * Shorts resume where they were left. Off: a Short starts from its beginning, as YouTube's (see VideoStateController). Only Shorts
     * (see Video#isShorts), not a normal video as short (see #isRememberPositionOfShortVideosEnabled).
     */
    public boolean isRememberPositionOfShortsEnabled() {
        return mShortsPosition.getBoolean(0);
    }

    public void setRememberPositionOfShortsEnabled(boolean enable) {
        mShortsPosition.set(0, enable);
        persistData();
    }

    /**
     * The badges of the playing tracks under the title and info (resolution, HDR, frame rate, codecs), in the skins that have them
     * (see SkinTraits#hasPlayerBadges)
     */
    public boolean isPlayerBadgesEnabled() {
        return mPlayerBadges.getBoolean(0);
    }

    public void setPlayerBadgesEnabled(boolean enable) {
        mPlayerBadges.set(0, enable);
        persistData();
    }

    /**
     * The button held for 2 seconds with the controls hidden that turns the stats overlay on or off (see StatsHold): one of the
     * HOLD_STATS_ ones
     */
    public int getHoldStatsKey() {
        return mHoldStats.getInt(0);
    }

    public void setHoldStatsKey(int key) {
        mHoldStats.set(0, key);
        persistData();
    }

    /**
     * The stats overlay with each value on its own row, also one that isn't known, else the short one (see DebugInfoManager)
     */
    public boolean isFullStatsEnabled() {
        return mHoldStats.getBoolean(1);
    }

    public void setFullStatsEnabled(boolean enable) {
        mHoldStats.set(1, enable);
        persistData();
    }

    /**
     * The modern player's controls open with the focus on the progress bar, else on play/pause (see SkinTraits#hasModernPlayer)
     */
    public boolean isSeekbarFocusEnabled() {
        return getControlsFocus() == CONTROLS_FOCUS_SEEKBAR;
    }

    public void setSeekbarFocusEnabled(boolean enable) {
        setControlsFocus(enable ? CONTROLS_FOCUS_SEEKBAR : CONTROLS_FOCUS_PLAY_PAUSE);
    }

    /**
     * Where the modern player's controls open (see SkinTraits#hasModernPlayer): one of the CONTROLS_FOCUS_ ones
     */
    public int getControlsFocus() {
        return mControlsFocus.getInt(1);
    }

    public void setControlsFocus(int focus) {
        mControlsFocus.set(0, focus == CONTROLS_FOCUS_SEEKBAR);
        mControlsFocus.set(1, focus);
        persistData();
    }

    public boolean isRememberPositionOfShortVideosEnabled() {
        return mIsRememberPositionOfShortVideosEnabled;
    }

    public void setRememberPositionOfShortVideosEnabled(boolean enable) {
        mIsRememberPositionOfShortVideosEnabled = enable;
        persistData();
    }

    public boolean isRememberPositionOfLiveVideosEnabled() {
        return mIsRememberPositionOfLiveVideosEnabled;
    }

    public void setRememberPositionOfLiveVideosEnabled(boolean enable) {
        mIsRememberPositionOfLiveVideosEnabled = enable;
        persistData();
    }

    public boolean isSuggestionsDisabled() {
        return mIsSuggestionsDisabled;
    }

    public void setSuggestionsDisabled(boolean disable) {
        mIsSuggestionsDisabled = disable;
        persistData();
    }

    /**
     * The left of the screen, in every language. Till a side is chosen, it's the one opposite the video's title: the right, the left in a
     * right-to-left language.
     */
    public boolean isChatPlacedLeft() {
        return mIsChatPlacedLeft || (!mPlayerPlaces.getBoolean(0) && Utils.isAppRtl());
    }

    public void setChatPlacedLeft(boolean left) {
        mIsChatPlacedLeft = left;
        mPlayerPlaces.set(0, !left);
        persistData();
    }

    /**
     * As {@link #isChatPlacedLeft()}
     */
    public boolean isCommentsPlacedLeft() {
        return mIsCommentsPlacedLeft || (!mPlayerPlaces.getBoolean(1) && Utils.isAppRtl());
    }

    public void setCommentsPlacedLeft(boolean left) {
        mIsCommentsPlacedLeft = left;
        mPlayerPlaces.set(1, !left);
        persistData();
    }

    public boolean isRealChannelIconEnabled() {
        return mIsRealChannelIconEnabled;
    }

    public void setRealChannelIconEnabled(boolean enable) {
        mIsRealChannelIconEnabled = enable;
        persistData();
    }

    public float getPixelRatio() {
        return mPixelRatio;
    }

    public void setPixelRatio(float pixelRatio) {
        mPixelRatio = pixelRatio;
        persistData();
    }

    public boolean isQualityInfoBitrateEnabled() {
        return mIsQualityInfoBitrateEnabled;
    }

    public void setQualityInfoBitrateEnabled(boolean enable) {
        mIsQualityInfoBitrateEnabled = enable;
        persistData();
    }

    public boolean isAudioTimeStretchingEnabled() {
        return mIsAudioTimeStretchingEnabled;
    }

    public void setAudioTimeStretchingEnabled(boolean enable) {
        mIsAudioTimeStretchingEnabled = enable;
        persistData();
    }

    public boolean isSpeedButtonOldBehaviorEnabled() {
        return mIsSpeedButtonOldBehaviorEnabled;
    }

    public void setSpeedButtonOldBehaviorEnabled(boolean enable) {
        mIsSpeedButtonOldBehaviorEnabled = enable;
        persistData();
    }

    public boolean isOculusQuestFixEnabled() {
        return mIsOculusQuestFixEnabled;
    }

    public void setOculusQuestFixEnabled(boolean enable) {
        mIsOculusQuestFixEnabled = enable;
        persistData();
    }

    public boolean isButtonLongClickEnabled() {
        return mIsButtonLongClickEnabled;
    }

    public void setButtonLongClickEnabled(boolean enable) {
        mIsButtonLongClickEnabled = enable;
        persistData();
    }

    public boolean isLongSpeedListEnabled() {
        return mIsLongSpeedListEnabled;
    }

    public void setLongSpeedListEnabled(boolean enable) {
        mIsExtraLongSpeedListEnabled = false;
        mIsLongSpeedListEnabled = enable;
        persistData();
    }

    public boolean isExtraLongSpeedListEnabled() {
        return mIsExtraLongSpeedListEnabled;
    }

    public void setExtraLongSpeedListEnabled(boolean enable) {
        mIsLongSpeedListEnabled = false;
        mIsExtraLongSpeedListEnabled = enable;
        persistData();
    }

    public boolean isAllFormatsUnlocked() {
        return mUnlockAllFormats;
    }

    public void setAllFormatsUnlocked(boolean unlock) {
        mUnlockAllFormats = unlock;
        persistData();
    }

    /**
     * How far behind the end of its window a live stream is played (see LiveEdge): AUTO_BUFFER by default; 0, no buffer
     * (was "Disable buffer on streams")
     */
    public int getLiveBufferMs() {
        return Math.min(mLiveBuffer.getInt(0), LiveEdge.MAX_BUFFER_MS); // 60 s saved before
    }

    public void setLiveBufferMs(int bufferMs) {
        mLiveBuffer.set(0, bufferMs);
        persistData();
    }

    /**
     * How much a video buffers before it starts to play (see StartBuffer), 0 for the player's own
     */
    public int getStartBufferMs() {
        return Math.min(mStartBuffer.getInt(0), StartBuffer.MAX_CHOICE_MS); // 15 or 20 s, saved before
    }

    public void setStartBufferMs(int bufferMs) {
        mStartBuffer.set(0, bufferMs);
        persistData();
    }

    /**
     * How far before the place it was left at a resumed video starts, 0 for none, or RESUME_BACK_BY_TIME
     */
    public int getResumeBackMs() {
        return mResumeBack.getInt(0);
    }

    public void setResumeBackMs(int backMs) {
        mResumeBack.set(0, backMs);
        persistData();
    }

    public boolean isSectionPlaylistEnabled() {
        return mIsSectionPlaylistEnabled;
    }

    public void setSectionPlaylistEnabled(boolean enable) {
        mIsSectionPlaylistEnabled = enable;
        persistData();
    }

    public boolean isScreenOffTimeoutEnabled() {
        return mIsScreenOffTimeoutEnabled;
    }

    public void setScreenOffTimeoutEnabled(boolean enable) {
        mIsScreenOffTimeoutEnabled = enable;
        persistData();
    }

    public int getScreenOffTimeoutSec() {
        return mScreenOffTimeoutSec;
    }

    public void setScreenOffTimeoutSec(int timeoutSec) {
        mScreenOffTimeoutSec = timeoutSec;
        mIsScreenOffTimeoutEnabled = mIsScreenOffTimeoutEnabled && timeoutSec > 0;
        persistData();
    }

    public int getScreenOffDimmingPercents() {
        return mScreenOffDimmingPercents;
    }

    public void setScreenOffDimmingPercents(int percents) {
        mScreenOffDimmingPercents = percents;
        persistData();
    }

    public boolean isBootScreenOffEnabled() {
        return mIsBootScreenOffEnabled && !isScreenOffTimeoutEnabled();
    }

    public void setBootScreenOffEnabled(boolean enable) {
        mIsBootScreenOffEnabled = enable;
        persistData();
    }

    public boolean isUIAnimationsEnabled() {
        return mIsUIAnimationsEnabled;
    }

    public void setUIAnimationsEnabled(boolean enable) {
        mIsUIAnimationsEnabled = enable;
        persistData();
    }

    public boolean isLikesCounterEnabled() {
        return mIsLikesCounterEnabled;
    }

    public void setLikesCounterEnabled(boolean enable) {
        mIsLikesCounterEnabled = enable;
        persistData();
    }

    public boolean isChapterNotificationEnabled() {
        return mIsChapterNotificationEnabled;
    }

    public void setChapterNotificationEnabled(boolean enable) {
        mIsChapterNotificationEnabled = enable;
        persistData();
    }

    public boolean isPlayerUiOnNextEnabled() {
        return mIsPlayerUiOnNextEnabled;
    }

    public void setPlayerUiOnNextEnabled(boolean enable) {
        mIsPlayerUiOnNextEnabled = enable;
        persistData();
    }

    public boolean isPlayerAutoVolumeEnabled() {
        return mIsPlayerAutoVolumeEnabled;
    }

    public void setPlayerAutoVolumeEnabled(boolean enable) {
        mIsPlayerAutoVolumeEnabled = enable;
        persistData();
    }

    public boolean isAudioFocusEnabled() {
        return mIsAudioFocusEnabled;
    }

    public void setAudioFocusEnabled(boolean enable) {
        mIsAudioFocusEnabled = enable;
        persistData();
    }

    public boolean isSyncRowButtonIndexEnabled() {
        return mIsSyncRowButtonIndexEnabled;
    }

    public void setSyncRowButtonIndexEnabled(boolean enable) {
        mIsSyncRowButtonIndexEnabled = enable;
        persistData();
    }

    public boolean isLoopShortsEnabled() {
        return mIsLoopShortsEnabled;
    }

    public void setLoopShortsEnabled(boolean enable) {
        mIsLoopShortsEnabled = enable;
        persistData();
    }

    public boolean isQuickSkipShortsEnabled() {
        return mIsQuickSkipShortsEnabled;
    }

    /**
     * On, it turns off the Shorts' up and down: off, it leaves them. The key remapping list unchecks a row as another one is checked
     * (see GeneralSettingsPresenter#appendKeyRemappingCategory): turned off then, it turned off those too, unseen.
     */
    public void setQuickSkipShortsEnabled(boolean enable) {
        if (enable) {
            resetSkipShortsSettings();
        }
        mIsQuickSkipShortsEnabled = enable;
        persistData();
    }

    public boolean isQuickSkipShortsAltEnabled() {
        return mIsQuickSkipShortsAltEnabled;
    }

    /**
     * As {@link #setQuickSkipShortsEnabled}: on, it turns off the Shorts' left and right
     */
    public void setQuickSkipShortsAltEnabled(boolean enable) {
        if (enable) {
            resetSkipShortsSettings();
        }
        mIsQuickSkipShortsAltEnabled = enable;
        persistData();
    }

    private void resetSkipShortsSettings() {
        mIsQuickSkipShortsEnabled = false;
        mIsQuickSkipShortsAltEnabled = false;
    }

    public boolean isQuickSkipVideosEnabled() {
        return mIsQuickSkipVideosEnabled;
    }

    /**
     * As {@link #setQuickSkipShortsEnabled}: on, it turns off the videos' up and down
     */
    public void setQuickSkipVideosEnabled(boolean enable) {
        if (enable) {
            resetQuickSkipVideosSettings();
        }
        mIsQuickSkipVideosEnabled = enable;
        persistData();
    }

    public boolean isQuickSkipVideosAltEnabled() {
        return mIsQuickSkipVideosAltEnabled;
    }

    /**
     * As {@link #setQuickSkipShortsEnabled}: on, it turns off the videos' left and right, and the next chapter
     */
    public void setQuickSkipVideosAltEnabled(boolean enable) {
        if (enable) {
            resetQuickSkipVideosSettings();
            mIsQuickSkipChaptersEnabled = false; // up skips to the next chapter with it
        }
        mIsQuickSkipVideosAltEnabled = enable;
        persistData();
    }

    /**
     * Up skips to the next chapter of a regular video, or to its end after the last one (see PlayerUIController#handleUpSkip)
     */
    public boolean isQuickSkipChaptersEnabled() {
        return mIsQuickSkipChaptersEnabled;
    }

    /**
     * Only turning it on turns off the other one: the key remapping list unchecks that one too (see
     * GeneralSettingsPresenter#appendKeyRemappingCategory)
     */
    public void setQuickSkipChaptersEnabled(boolean enable) {
        if (enable) {
            mIsQuickSkipVideosAltEnabled = false; // up skips to the previous video with it
        }
        mIsQuickSkipChaptersEnabled = enable;
        persistData();
    }

    private void resetQuickSkipVideosSettings() {
        mIsQuickSkipVideosEnabled = false;
        mIsQuickSkipVideosAltEnabled = false;
    }

    public void resetDpadLeftRightSettings() {
        mIsQuickSkipShortsEnabled = false;
        mIsQuickSkipVideosEnabled = false;
        persistData();
    }

    public void resetDpadUpDownSettings() {
        mIsQuickSkipShortsAltEnabled = false;
        mIsQuickSkipVideosAltEnabled = false;
        mIsQuickSkipChaptersEnabled = false;
        persistData();
    }

    public boolean isHighBitrateFormatsEnabled() {
        return MediaServiceData.instance().isFormatEnabled(MediaServiceData.FORMATS_EXTENDED_HLS);
    }

    public void setHighBitrateFormatsEnabled(boolean enable) {
        MediaServiceData.instance().setFormatEnabled(MediaServiceData.FORMATS_EXTENDED_HLS, enable);
    }

    public int getPreferredDnsType() {
        return GlobalPreferences.instance(mPrefs.getContext()).getPreferredDnsType();
    }

    public void setPreferredDnsType(int dnsType) {
        GlobalPreferences.instance(mPrefs.getContext()).setPreferredDnsType(dnsType);
    }

    /**
     * Asked by the app itself (see PreferredDns in SharedModules): the system's DNS (System, System IPv4-first, a type of a newer
     * version) isn't. Of OkHttp only: the other network engines ask the system's.
     */
    public static boolean isPublicDns(int dnsType) {
        switch (dnsType) {
            case DNS_TYPE_GOOGLE:
            case DNS_TYPE_CLOUDFLARE:
            case DNS_TYPE_QUAD9:
            case DNS_TYPE_ADGUARD:
            case DNS_TYPE_CUSTOM:
                return true;
            default:
                return false;
        }
    }

    public int getPreferredDnsProtocol() {
        return GlobalPreferences.instance(mPrefs.getContext()).getPreferredDnsProtocol();
    }

    public void setPreferredDnsProtocol(int protocol) {
        GlobalPreferences.instance(mPrefs.getContext()).setPreferredDnsProtocol(protocol);
    }

    public String getCustomDnsPrimary() {
        return GlobalPreferences.instance(mPrefs.getContext()).getCustomDnsPrimary();
    }

    public void setCustomDnsPrimary(String address) {
        GlobalPreferences.instance(mPrefs.getContext()).setCustomDnsPrimary(address);
    }

    public String getCustomDnsSecondary() {
        return GlobalPreferences.instance(mPrefs.getContext()).getCustomDnsSecondary();
    }

    public void setCustomDnsSecondary(String address) {
        GlobalPreferences.instance(mPrefs.getContext()).setCustomDnsSecondary(address);
    }

    public String getCustomDohUrl() {
        return GlobalPreferences.instance(mPrefs.getContext()).getCustomDohUrl();
    }

    public void setCustomDohUrl(String url) {
        GlobalPreferences.instance(mPrefs.getContext()).setCustomDohUrl(url);
    }

    /**
     * The error fixing may switch the DNS to Google's when the player's lookups fail, whatever DNS is chosen (see ErrorFixerController)
     */
    public boolean isDnsFixEnabled() {
        return GlobalPreferences.instance(mPrefs.getContext()).isDnsFixEnabled();
    }

    public void setDnsFixEnabled(boolean enable) {
        GlobalPreferences.instance(mPrefs.getContext()).setDnsFixEnabled(enable);
    }

    public boolean isIpv6TestEnabled() {
        return GlobalPreferences.instance(mPrefs.getContext()).isIpv6TestEnabled();
    }

    public void setIpv6TestEnabled(boolean enable) {
        GlobalPreferences.instance(mPrefs.getContext()).setIpv6TestEnabled(enable);
    }

    public boolean isNetworkErrorFixingDisabled() {
        return mIsNetworkErrorFixingDisabled;
    }

    public void setNetworkErrorFixingDisabled(boolean disabled) {
        mIsNetworkErrorFixingDisabled = disabled;
        persistData();
    }

    public boolean isDontResizeVideoToFitDialogEnabled() {
        return mIsDontResizeVideoToFitDialogEnabled;
    }

    public void setDontResizeVideoToFitDialogEnabled(boolean enable) {
        mIsDontResizeVideoToFitDialogEnabled = enable;
        persistData();
    }

    public boolean isSuggestionsHorizontallyScrolled() {
        return mIsSuggestionsHorizontallyScrolled;
    }

    public void setSuggestionsHorizontallyScrolled(boolean enable) {
        mIsSuggestionsHorizontallyScrolled = enable;
        persistData();
    }

    public boolean isQueueRespectsPlaybackMode() {
        return mIsQueueRespectsPlaybackMode;
    }

    public void setQueueRespectsPlaybackMode(boolean enable) {
        mIsQueueRespectsPlaybackMode = enable;
        persistData();
    }

    private void restoreData() {
        String data = mUnreadGuard.read(mIsSameAccount);

        String[] split = Helpers.splitData(data);

        mIsAmlogicFixEnabled = Helpers.parseBoolean(split, 0, false);
        mIsAmazonFrameDropFixEnabled = Helpers.parseBoolean(split, 1, false);
        mIsSnapToVsyncDisabled = Helpers.parseBoolean(split, 2, false);
        mIsProfileLevelCheckSkipped = Helpers.parseBoolean(split, 3, false);
        mIsSWDecoderForced = Helpers.parseBoolean(split, 4, false);
        // TextureView could fix ExoPlayer crashes on older Android
        mIsTextureViewEnabled = Helpers.parseBoolean(split, 5, VERSION.SDK_INT <= 19);
        // Need to be enabled (?) on older version of ExoPlayer (e.g. 2.10.6).
        // It's because there's no tweaks for modern devices.
        mIsSetOutputSurfaceWorkaroundEnabled = Helpers.parseBoolean(split, 7, true);
        mIsAudioSyncFixEnabled = Helpers.parseBoolean(split, 8, false);
        mIsKeepFinishedActivityEnabled = Helpers.parseBoolean(split, 9, false);
        mIsHlsStreamsForced = Helpers.parseBoolean(split, 10, false);
        mIsPlaybackNotificationsDisabled = Helpers.parseBoolean(split, 11, false);
        mIsTunneledPlaybackEnabled = Helpers.parseBoolean(split, 12, false);
        mPlayerButtons = Helpers.parseInt(split, 13, (int) PLAYER_BUTTON_DEFAULT);
        // Buffering fix was there.
        mIsAltPresetsEnabled = Helpers.parseBoolean(split, 15, false);
        mIsRememberPositionOfShortVideosEnabled = Helpers.parseBoolean(split, 16, false);
        mIsSuggestionsDisabled = Helpers.parseBoolean(split, 17, false);
        mIsAvcOverVp9Preferred = Helpers.parseBoolean(split, 18, false);
        mIsChatPlacedLeft = Helpers.parseBoolean(split, 19, false);
        mIsRealChannelIconEnabled = Helpers.parseBoolean(split, 20, true);
        mPixelRatio = Helpers.parseFloat(split, 21, 1.0f);
        mIsQualityInfoBitrateEnabled = Helpers.parseBoolean(split, 22, false);
        mIsSpeedButtonOldBehaviorEnabled = Helpers.parseBoolean(split, 23, false);
        mIsButtonLongClickEnabled = Helpers.parseBoolean(split, 24, true);
        mIsLongSpeedListEnabled = Helpers.parseBoolean(split, 25, true);
        // 26 is the engine for SmartTube, which reads it there (see PLAYER_ENGINE_DATA)
        mUnlockAllFormats = Helpers.parseBoolean(split, 27, false);
        mIsDashUrlStreamsForced = Helpers.parseBoolean(split, 28, false);
        mIsSonyFrameDropFixEnabled = Helpers.parseBoolean(split, 29, false);
        // 30 follows #getLiveBufferMs (see persistDataInt)
        // Cause severe garbage collector stuttering
        mIsSectionPlaylistEnabled = Helpers.parseBoolean(split, 31, Utils.isEnoughRam());
        mIsScreenOffTimeoutEnabled = Helpers.parseBoolean(split, 32, false);
        mScreenOffTimeoutSec = Helpers.parseInt(split, 33, 0);
        mIsUIAnimationsEnabled = Helpers.parseBoolean(split, 34, false);
        mIsLikesCounterEnabled = Helpers.parseBoolean(split, 35, true);
        mIsChapterNotificationEnabled = Helpers.parseBoolean(split, 36, false);
        mScreenOffDimmingPercents = Helpers.parseInt(split, 37, 100);
        mIsBootScreenOffEnabled = Helpers.parseBoolean(split, 38, false);
        mIsPlayerUiOnNextEnabled = Helpers.parseBoolean(split, 39, false);
        mIsPlayerAutoVolumeEnabled = Helpers.parseBoolean(split, 40, false);
        mIsSyncRowButtonIndexEnabled = Helpers.parseBoolean(split, 41, true);
        mIsUnsafeAudioFormatsEnabled = Helpers.parseBoolean(split, 42, true);
        //mIsHighBitrateFormatsEnabled = Helpers.parseBoolean(split, 43, false);
        mIsLoopShortsEnabled = Helpers.parseBoolean(split, 44, true);
        mIsQuickSkipShortsEnabled = Helpers.parseBoolean(split, 45, true);
        mIsRememberPositionOfLiveVideosEnabled = Helpers.parseBoolean(split, 46, true);
        mIsOculusQuestFixEnabled = Helpers.parseBoolean(split, 47, Utils.isOculusQuest());
        // mPlayerDataSource was here
        // Cronet is buffering too, unfortunately, so leave the default as a safest method (e.g. for "strtarmenia")
        // mPlayerDataSource = Helpers.parseInt(split, 48, PLAYER_DATA_SOURCE_DEFAULT);
        mIsExtraLongSpeedListEnabled = Helpers.parseBoolean(split, 49, false);
        mIsQuickSkipVideosEnabled = Helpers.parseBoolean(split, 50, false);
        mIsNetworkErrorFixingDisabled = Helpers.parseBoolean(split, 51, false);
        mIsCommentsPlacedLeft = Helpers.parseBoolean(split, 52, false);
        //mIsPersistentAntiBotFixEnabled = Helpers.parseBoolean(split, 53, false);
        mIsAudioFocusEnabled = Helpers.parseBoolean(split, 54, true);
        mIsDontResizeVideoToFitDialogEnabled = Helpers.parseBoolean(split, 55, false);
        mIsSuggestionsHorizontallyScrolled = Helpers.parseBoolean(split, 56, false);
        mIsQuickSkipShortsAltEnabled = Helpers.parseBoolean(split, 57, false);
        mIsQuickSkipVideosAltEnabled = Helpers.parseBoolean(split, 58, false);
        mIsAudioTimeStretchingEnabled = Helpers.parseBoolean(split, 59, true);
        mIsQueueRespectsPlaybackMode = Helpers.parseBoolean(split, 60, false);
        // 61 and 62 are SmartTube's (SABR live, Keep up with live): this one is where it keeps it too
        mIsQuickSkipChaptersEnabled = Helpers.parseBoolean(split, 63, false);

        for (SettingsRecord record : mRecords) {
            record.read(mIsSameAccount);
        }

        mPlayerEngine.read(mIsSameAccount);
        // Another account's
        mEditedButtons = 0;
        mEditedOrders.clear();
        // Before anything is saved (addNewDefaultButtons): saving saves them too
        restoreMovableButtons();

        updateDefaultValues();
        mUnreadGuard.onRestored();

        // Not marked as added to the ones not read yet
        if (!mUnreadGuard.isUnread()) {
            addNewDefaultButtons();
        }
    }

    public void persistNow() {
        mPersistDataInt.post();
    }

    private void persistData() {
        mPersistDataInt.post();
    }

    private void persistDataInt() {
        retryButtonsMove();

        if (mUnreadGuard.readBeforeSave()) {
            mPrefs.setProfileData(VIDEO_PLAYER_TWEAKS_DATA, getTweaks());
        }

        // FIX (fork): not the defaults over the ones that couldn't be read, nor the old ones, they'd be taken for moved
        if (!mIsButtonsMovePutOff) {
            persistMovableButtons();
        }

        for (SettingsRecord record : mRecords) {
            if (record != mShortsPosition || isShortsPositionSavable()) {
                record.save();
            }
        }

        mPlayerEngine.saveEdits();
    }

    private String getTweaks() {
        return Helpers.mergeData(
                mIsAmlogicFixEnabled, mIsAmazonFrameDropFixEnabled, mIsSnapToVsyncDisabled,
                mIsProfileLevelCheckSkipped, mIsSWDecoderForced, mIsTextureViewEnabled,
                null, mIsSetOutputSurfaceWorkaroundEnabled, mIsAudioSyncFixEnabled, mIsKeepFinishedActivityEnabled, mIsHlsStreamsForced,
                mIsPlaybackNotificationsDisabled, mIsTunneledPlaybackEnabled, mPlayerButtons,
                null, mIsAltPresetsEnabled, mIsRememberPositionOfShortVideosEnabled, mIsSuggestionsDisabled,
                mIsAvcOverVp9Preferred, mIsChatPlacedLeft, mIsRealChannelIconEnabled, mPixelRatio, mIsQualityInfoBitrateEnabled,
                mIsSpeedButtonOldBehaviorEnabled, mIsButtonLongClickEnabled, mIsLongSpeedListEnabled, getPlayerDataSource(), mUnlockAllFormats,
                mIsDashUrlStreamsForced, mIsSonyFrameDropFixEnabled,
                getLiveBufferMs() == 0, // "Disable buffer on streams" to SmartTube, so a backup means the same there
                mIsSectionPlaylistEnabled,
                mIsScreenOffTimeoutEnabled, mScreenOffTimeoutSec, mIsUIAnimationsEnabled, mIsLikesCounterEnabled, mIsChapterNotificationEnabled,
                mScreenOffDimmingPercents, mIsBootScreenOffEnabled, mIsPlayerUiOnNextEnabled, mIsPlayerAutoVolumeEnabled, mIsSyncRowButtonIndexEnabled,
                mIsUnsafeAudioFormatsEnabled, null, mIsLoopShortsEnabled, mIsQuickSkipShortsEnabled, mIsRememberPositionOfLiveVideosEnabled,
                mIsOculusQuestFixEnabled, null, mIsExtraLongSpeedListEnabled, mIsQuickSkipVideosEnabled, mIsNetworkErrorFixingDisabled, mIsCommentsPlacedLeft,
                null, mIsAudioFocusEnabled, mIsDontResizeVideoToFitDialogEnabled, mIsSuggestionsHorizontallyScrolled,
                mIsQuickSkipShortsAltEnabled, mIsQuickSkipVideosAltEnabled, mIsAudioTimeStretchingEnabled, mIsQueueRespectsPlaybackMode, null,
                null, mIsQuickSkipChaptersEnabled
                );
    }

    /**
     * FIX (fork): not the first time while the buttons can't be read: SmartTube's would be taken for old ones, and moved
     */
    private boolean isShortsPositionSavable() {
        return !mIsButtonsMovePutOff || !TextUtils.isEmpty(mPrefs.getProfileData(SHORTS_POSITION_DATA));
    }

    /**
     * FIX (fork): the changes that waited for their file, or the buttons', to be read
     */
    private void saveRecordEdits() {
        for (SettingsRecord record : mRecords) {
            if (record != mShortsPosition) {
                record.saveEdits();
            }
        }

        mPlayerEngine.saveEdits();

        if (mShortsPosition.hasEdits() && isShortsPositionSavable()) {
            // Before it, as in persistDataInt: without their mark, the buttons would be taken for old ones
            if (!mIsButtonsMovePutOff) {
                persistMovableButtons();
            }

            mShortsPosition.saveEdits();
        }
    }

    /**
     * The buttons in the second field, the Live button and the order. The ones saved by this app before LIVE_BUTTON_DATA are moved, once
     * (it always saved SHORTS_POSITION_DATA, upstream's never does): the bits of then aren't the ones of now.
     * <p>
     * FIX (fork): what they become is saved first, in one file with the mark that they're moved: cut short in between, it's finished from
     * that next time, the bits moved already not moved again. Only their own files are saved, not the other settings, which may not have
     * been read. While one of the files is there and can't be read none is saved, moved already or not (see mIsButtonsMovePutOff): the
     * defaults would replace the user's.
     */
    private void restoreMovableButtons() {
        String buttons2 = mPrefs.getProfileDataIfReadable(PLAYER_BUTTONS2_DATA);
        String live = mPrefs.getProfileDataIfReadable(LIVE_BUTTON_DATA);
        String order = mPrefs.getProfileDataIfReadable(PLAYER_BUTTONS_ORDER_DATA);
        String shorts = mPrefs.getProfileDataIfReadable(SHORTS_POSITION_DATA);

        String[] liveButton = Helpers.splitData(live);
        boolean isCutShort = liveButton != null && liveButton.length > 1;
        boolean isOld = live != null && live.isEmpty() && !TextUtils.isEmpty(shorts);
        boolean isUnknown = live == null || (live.isEmpty() && shorts == null);

        mPlayerButtons2 = isCutShort ? Helpers.parseInt(liveButton, 1)
                : Helpers.parseInt(Helpers.splitData(buttons2), 0, (int) (PLAYER_BUTTON_DEFAULT >>> 32));
        mIsLiveButtonEnabled = Helpers.parseBoolean(liveButton, 0, false);
        restorePlayerButtonsOrder(order, isOld || isCutShort);

        if (isOld) {
            moveOldButtonBits();
        }

        mIsButtonsMovePutOff = isUnknown || buttons2 == null || order == null;

        if ((isOld || isCutShort) && !mIsButtonsMovePutOff) {
            mPrefs.setProfileData(LIVE_BUTTON_DATA, Helpers.mergeData(mIsLiveButtonEnabled, mPlayerButtons2));
            persistMovableButtons();
        }
    }

    /**
     * The mark last: see restoreMovableButtons
     */
    private void persistMovableButtons() {
        mPrefs.setProfileData(PLAYER_BUTTONS2_DATA, Helpers.mergeData(mPlayerButtons2));
        mPrefs.setProfileData(PLAYER_BUTTONS_ORDER_DATA, mergePlayerButtonsOrder());
        mPrefs.setProfileData(LIVE_BUTTON_DATA, Helpers.mergeData(mIsLiveButtonEnabled));
        mEditedButtons = 0;
        mEditedOrders.clear();
    }

    /**
     * Before a button is changed and before the buttons are saved. FIX (fork): the ones changed since they couldn't be read are kept.
     */
    private void retryButtonsMove() {
        if (mIsButtonsMovePutOff) {
            restoreKeepingEdits(this::restoreMovableButtons);
        }
    }

    /**
     * FIX (fork): at each use, so the user's buttons are there as soon as they can be read
     */
    private void readButtonsIfReadable() {
        // The Shorts' only for the old ones (see restoreMovableButtons)
        if (mIsButtonsMovePutOff && mPrefs.isProfileDataReadable(PLAYER_BUTTONS2_DATA, LIVE_BUTTON_DATA, PLAYER_BUTTONS_ORDER_DATA)
                && (!TextUtils.isEmpty(mPrefs.getProfileData(LIVE_BUTTON_DATA)) || mPrefs.isProfileDataReadable(SHORTS_POSITION_DATA))) {
            retryButtonsMove();
        }
    }

    /**
     * @param restore reads the buttons, or all the settings, of the same account
     */
    private void restoreKeepingEdits(Runnable restore) {
        long buttons = getPlayerButtons();
        List<List<Long>> orders = new ArrayList<>(mPlayerButtonsOrder);
        long editedButtons = mEditedButtons;
        Set<Integer> editedOrders = new HashSet<>(mEditedOrders);
        mIsSameAccount = true;
        restore.run();
        mIsSameAccount = false;

        mEditedButtons = editedButtons;
        mEditedOrders.addAll(editedOrders);
        setPlayerButtons((getPlayerButtons() & ~mEditedButtons) | (buttons & mEditedButtons));

        for (int player : mEditedOrders) {
            mPlayerButtonsOrder.set(player, orders.get(player));
        }

        if (!mIsButtonsMovePutOff && (mEditedButtons != 0 || !mEditedOrders.isEmpty())) {
            persistMovableButtons();
        }

        saveRecordEdits();
    }

    /**
     * @param changed the buttons turned on or off
     */
    private void noteEditedButtons(long changed) {
        // Not those of the first field: saved with the other settings
        mEditedButtons |= ((changed & PLAYER_BUTTON_HYPE) != 0 ? changed | PLAYER_BUTTON_HYPE_OFF : changed) & ~0xFFFFFFFFL;
    }

    private void moveOldButtonBits() {
        long old = toLong(mPlayerButtons, mPlayerButtons2);
        long buttons = old & ~(OLD_BUTTON_LIVE | OLD_BUTTON_STREAM_TYPE);

        if ((old & OLD_BUTTON_LIVE) != 0) {
            buttons |= PLAYER_BUTTON_LIVE;
        }

        if ((old & OLD_BUTTON_STREAM_TYPE) != 0) {
            buttons |= PLAYER_BUTTON_STREAM_TYPE;
        }

        setPlayerButtons(buttons);
    }

    private void updateDefaultValues() {
        // Enable only certain buttons (not all, like it was)
        if (mPlayerButtons >>> 30 == 0b1) { // check leftmost bit (old format)
            int bits = 32 - 24;
            mPlayerButtons = mPlayerButtons << bits >>> bits; // remove auto enabled bits
        }
    }

    /**
     * A button on by default that came after the account's buttons were saved is turned on, once: turned off afterwards, it stays
     * off. The buttons not saved yet are the defaults, which have it already.
     */
    private void addNewDefaultButtons() {
        String added1 = mPrefs.getProfileDataIfReadable(PLAYER_BUTTONS_ADDED_DATA);
        String added2 = mPrefs.getProfileDataIfReadable(PLAYER_BUTTONS2_ADDED_DATA);

        // FIX (fork): not known which ones were: left for the next start, the ones turned off since would be turned on again
        if (added1 == null || added2 == null) {
            return;
        }

        long added = toLong(Helpers.parseInt(added1, 0), Helpers.parseInt(added2, 0));
        long newButtons = getNewButtons(PLAYER_BUTTONS_NEW_DEFAULT, added, mIsButtonsMovePutOff);

        if (newButtons == 0) {
            return;
        }

        long buttons = getPlayerButtons() | newButtons;

        // Saved before it's marked as added: cut short in between, it's turned on again next time
        if (buttons != getPlayerButtons()) {
            setPlayerButtons(buttons);
            persistDataInt();
        }

        added |= newButtons;

        if ((int) newButtons != 0) {
            mPrefs.setProfileData(PLAYER_BUTTONS_ADDED_DATA, String.valueOf((int) added));
        }

        if ((int) (newButtons >>> 32) != 0) {
            mPrefs.setProfileData(PLAYER_BUTTONS2_ADDED_DATA, String.valueOf((int) (added >>> 32)));
        }
    }

    /**
     * FIX (fork): not the second field's while it isn't saved (see mIsButtonsMovePutOff): marked as added, it would be lost
     */
    @VisibleForTesting
    static long getNewButtons(long newDefaults, long added, boolean isSecondFieldPutOff) {
        long newButtons = newDefaults & ~added;

        return isSecondFieldPutOff ? newButtons & 0xFFFFFFFFL : newButtons;
    }

    @Override
    public void onProfileChanged() {
        mPersistDataInt.cancel();
        restoreData();
        // Another account's setting is applied at once, not once an activity or a player changed
        AudioKeepAlive.onSettingChanged();
    }

    /**
     * FIX (fork): its changes not saved yet stay (see retryButtonsMove)
     */
    @Override
    public void onProfileSelectedAgain() {
        restoreKeepingEdits(this::onProfileChanged);
    }

    @Override
    public void persistPendingData() {
        mPersistDataInt.flush();
        mUnreadGuard.readBeforeSave();
        // FIX (fork): the save of the buttons changed while they couldn't be read has run already
        retryButtonsMove();
        saveRecordEdits();
    }

    @Override
    public void onProfileDataSynced(Set<String> keys) {
        if (keys.contains(VIDEO_PLAYER_TWEAKS_DATA) || keys.contains(PLAYER_BUTTONS2_DATA) || keys.contains(SHORTS_POSITION_DATA)
                || keys.contains(PLAYER_BADGES_DATA) || keys.contains(SEEKBAR_FOCUS_DATA) || keys.contains(PLAYER_BUTTONS_ORDER_DATA)
                || keys.contains(HOLD_STATS_DATA) || keys.contains(LIVE_BUTTON_DATA) || keys.contains(AUDIO_BUTTON_DATA)
                || keys.contains(PLAYER_PLACES_DATA) || keys.contains(RESUME_BACK_DATA)) {
            // The same account's: its changes not saved yet stay
            restoreKeepingEdits(this::onProfileChanged);
        }
    }

    /**
     * The next instance reads the saved values again
     */
    static void resetInstanceForTesting() {
        sInstance = null;
    }
}
