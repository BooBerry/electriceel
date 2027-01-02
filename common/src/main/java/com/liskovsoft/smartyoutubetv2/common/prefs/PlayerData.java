package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.annotation.SuppressLint;
import com.liskovsoft.smartyoutubetv2.common.prefs.common.PendingSave;
import android.content.Context;
import android.os.Looper;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Build.VERSION;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.exoplayer2.text.CaptionStyleCompat;
import com.liskovsoft.sharedutils.helpers.DeviceHelpers;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.locale.LocaleUtility;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerEngine;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerConstants;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.ModeSyncManager;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.UhdHelper;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.DeviceCapabilities;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.SubtitleManager.SubtitleStyle;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.AutoAudio;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.AutoQuality;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.SettingsLog;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.ExoFormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.MediaTrack;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs.ProfileChangeListener;
import com.liskovsoft.smartyoutubetv2.common.prefs.common.DataChangeBase;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class PlayerData extends DataChangeBase implements PlayerConstants, ProfileChangeListener {
    static final String VIDEO_PLAYER_DATA = "video_player_data";
    /**
     * The AFR keep mode's own field (see #isAfrKeepModeEnabled), not an index of VIDEO_PLAYER_DATA: SmartTube adds its own there, and
     * one of its backups restored would turn it on. The account's, as the other settings.
     */
    static final String AFR_KEEP_MODE_DATA = "afr_keep_mode_data";
    /**
     * The Auto preset's max resolution (see #getAutoMaxSize) and codec orders (see #getAutoCodecOrder), a field of their own as the keep
     * mode's: the box's, as its display and its decoders, not synced
     */
    static final String AUTO_MAX_SIZE_DATA = "auto_max_size_data";
    /**
     * The frame rates and refresh rates the AFR skips (see #getAfrSkipFrameRates), the account's, on their own as the keep mode
     */
    static final String AFR_SKIP_RATES_DATA = "afr_skip_rates_data";
    /**
     * The Automatic audio format's settings (see #getAudioCodecOrder), on their own as the keep mode: the box's, as the audio format,
     * not synced
     */
    static final String AUTO_AUDIO_DATA = "auto_audio_data";
    /**
     * Prefer DRC and Prefer Voice boost (see #isDrcPreferred, #isVoiceBoostPreferred), the account's, on their own as the keep mode
     */
    static final String AUDIO_COPIES_DATA = "audio_copies_data";
    /**
     * The videos the error fixer turned the subtitles off for (see #setSubtitlesOffFor), by video ID, till when (wall clock): kept apart
     * from the profile's data, which is synced
     */
    private static final String SUBTITLES_OFF_PREFS = "subtitles_off_videos";
    /**
     * A rate limit of their server lasts a while: 32 min and more for eXUgFSMAd5U (EQ82C19S, then 5BNBH1NN)
     */
    static final long SUBTITLES_OFF_KEEP_MS = 24 * 60 * 60 * 1_000L;
    /**
     * The ones that end last are kept
     */
    static final int MAX_SUBTITLES_OFF_VIDEOS = 50;
    /**
     * The default video formats capped at the display's size (see capToSize): of a 4K one, the 1440p, 1080p and 720p one of the same
     * codec and frame rate
     */
    private static final FormatItem VIDEO_QHD_VP9_60 = ExoFormatItem.fromVideoSpec("2560,1440,60,vp9", false);
    private static final FormatItem VIDEO_HD_VP9_60 = ExoFormatItem.fromVideoSpec("1280,720,60,vp9", false);
    private static final FormatItem VIDEO_HD_AVC_60 = ExoFormatItem.fromVideoSpec("1280,720,60,avc", false);
    /**
     * The longest sides of the displays a default is capped at (see capToSize)
     */
    private static final int[] CAP_SIZES = {2560, 1920, 1280};
    public static final int OK_ONLY_UI = 0;
    public static final int OK_UI_AND_PAUSE = 1;
    public static final int OK_ONLY_PAUSE = 2;
    public static final int OK_TOGGLE_SPEED = 3;
    public static final int AUTO_HIDE_NEVER = 0;
    /**
     * The seek bar and its preview alone (see getSeekUiHideTimeoutMs) hide after the controls' own timeout
     */
    public static final int SEEK_UI_HIDE_SAME_AS_CONTROLS = -1;
    /**
     * The timeouts offered for the seek bar and its preview (see getSeekUiHideTimeoutMs): from one step to the longest, by the step
     */
    public static final int SEEK_UI_HIDE_STEP_MS = 250;
    public static final int SEEK_UI_HIDE_MAX_MS = 3_000;
    /**
     * The lowest quality the app lowers a video to by itself (see getMinVideoHeight), unless the user sets another
     */
    public static final int MIN_VIDEO_HEIGHT_DEFAULT = 720;
    /**
     * The minimum qualities offered (see getMinVideoHeight): 360p is the lowest a lowering for the line's speed went to before there
     * was a setting
     */
    public static final int[] MIN_VIDEO_HEIGHTS = {360, 480, 720, 1080, 1440, 2160};
    public static final int SEEK_PREVIEW_NONE = 0;
    public static final int SEEK_PREVIEW_SINGLE = 1;
    public static final int SEEK_PREVIEW_CAROUSEL_SLOW = 2;
    public static final int SEEK_PREVIEW_CAROUSEL_FAST = 3;
    private static final int OLD_AUTO_CODEC_ORDER_INDEX = 67;
    private static final int AUTO_CODEC_ORDER = 1;
    private static final int AUTO_HDR_CODEC_ORDER = 1 << 1;
    private static final int AUTO_MAX_SIZE = 1 << 2;
    @SuppressLint("StaticFieldLeak")
    private static PlayerData sInstance;
    private final AppPrefs mPrefs;
    private int mOKButtonBehavior;
    private int mUiHideTimeoutSec;
    private int mSeekUiHideTimeoutMs;
    private int mMinVideoHeight;
    private int mAutoCodecOrder;
    private boolean mIsAutoUnread;
    /**
     * The codec order where it was before AUTO_MAX_SIZE_DATA (see restoreAuto), null for none
     */
    private String mOldAutoCodecOrder;
    /**
     * Of the Auto preset's settings, the ones changed while they couldn't be read (see readAutoAgain): AUTO_ ones
     */
    private int mAutoEdits;
    private int mAutoHdrCodecOrder;
    private int mAutoMaxSize;
    private boolean mIsSeekConfirmPauseEnabled;
    private boolean mIsClockEnabled;
    private boolean mIsGlobalClockEnabled;
    private boolean mIsRemainingTimeEnabled;
    private int mBackgroundMode;
    private FormatItem mVideoFormat;
    private FormatItem mTempVideoFormat;
    private boolean mIsVideoOff;
    /**
     * See #setSubtitlesOffFor: till when (wall clock), by video ID. Read from its file once, when first asked.
     */
    @Nullable
    private Map<String, Long> mSubtitlesOffUntil;
    private FormatItem mAudioFormat;
    private FormatItem mTempAudioFormat;
    private boolean mIsSoundOff;
    private FormatItem mSubtitleFormat;
    private int mVideoBufferType;
    private final List<SubtitleStyle> mSubtitleStyles = new ArrayList<>();
    private final Map<String, FormatItem> mDefaultVideoFormats = new HashMap<>();
    private int mSubtitleStyleIndex;
    private int mResizeMode;
    private int mZoomPercents;
    private float mAspectRatio;
    private int mRotationAngle;
    private boolean mIsVideoFlipEnabled;
    private int mSeekPreviewMode;
    private float mSpeed;
    private float mLastSpeed;
    private boolean mIsAfrEnabled;
    private boolean mIsAfrFpsCorrectionEnabled;
    private boolean mIsAfrResSwitchEnabled;
    private int mAfrPauseMs;
    private int mAudioDelayMs;
    private String mAudioLanguage;
    private String mSubtitleLanguage;
    private boolean mIsAllSpeedEnabled;
    private int mPlaybackMode;
    private float mSleepTimerHours;
    private boolean mIsQualityInfoEnabled;
    private boolean mIsSpeedPerVideoEnabled;
    private boolean mIsTimeCorrectionEnabled;
    private boolean mIsGlobalEndingTimeEnabled;
    private boolean mIsEndingTimeEnabled;
    private boolean mIsDoubleRefreshRateEnabled;
    private boolean mIsSeekConfirmPlayEnabled;
    private int mSeekIncrementMs;
    private float mSubtitleScale;
    private float mPlayerVolume;
    private boolean mIsTooltipsEnabled;
    private float mSubtitlePosition;
    private boolean mIsNumberKeySeekEnabled;
    private boolean mIsSkip24RateEnabled;
    private boolean mIsSkipShortsEnabled;
    private final UnreadGuard mUnreadGuard;
    private final SettingsRecord mAfrKeepMode; // on, the lowest rate
    private final SettingsRecord mAfrSkipRates; // the lists of the frame rates, of the refresh rates
    private final SettingsRecord mAutoAudio; // the codec order, the variant (once, see moveAudioVariant), surround
    private final SettingsRecord mAudioCopies; // Prefer DRC, Prefer Voice boost
    private boolean mIsSameAccount; // read again (see restoreKeepingAutoEdits)
    private boolean mIsLiveChatEnabled;
    private List<FormatItem> mLastSubtitleFormats;
    private List<String> mEnabledSubtitlesPerChannel;
    private boolean mIsSubtitlesPerChannelEnabled;
    private boolean mIsSpeedPerChannelEnabled;
    private final Map<String, SpeedItem> mSpeeds = new HashMap<>();
    private float mPitch;
    private long mAfrSwitchTimeMs;
    private List<String> mLastAudioLanguages;
    private final PendingSave mPersistStateInt = new PendingSave(this::persistStateInt);
    private final Runnable mReplaceUnplayablePreset = this::replaceUnplayablePreset;
    private boolean mIsLegacyCodecsForced;
    private boolean mIsAudioDelayEnabled;

    private static class SpeedItem {
        public String channelId;
        public float speed;

        public SpeedItem(String channelId, float speed) {
            this.channelId = channelId;
            this.speed = speed;
        }

        public static SpeedItem fromString(String specs) {
            String[] split = Helpers.splitObj(specs);

            if (split == null || split.length != 2) {
                return new SpeedItem(null, 1);
            }

            return new SpeedItem(Helpers.parseStr(split[0]), Helpers.parseFloat(split[1]));
        }

        @NonNull
        @Override
        public String toString() {
            return Helpers.mergeObj(channelId, speed);
        }
    }

    private PlayerData(Context context) {
        mPrefs = AppPrefs.instance(context);
        mUnreadGuard = new UnreadGuard(mPrefs, VIDEO_PLAYER_DATA, this::getState, this::readUnreadState)
                .withLists(54).withNewestFirst(47, 60).withKeys("&vi;", 57); // see restoreState, SpeedItem
        mAfrKeepMode = new SettingsRecord(mPrefs, AFR_KEEP_MODE_DATA, false, 0);
        mAfrSkipRates = new SettingsRecord(mPrefs, AFR_SKIP_RATES_DATA, Helpers.mergeList(new ArrayList<>()),
                Helpers.mergeList(new ArrayList<>()));
        mAutoAudio = new SettingsRecord(mPrefs, AUTO_AUDIO_DATA, AutoAudio.ORDER_OPUS_AAC, AutoAudio.VARIANT_NONE, false);
        mAudioCopies = new SettingsRecord(mPrefs, AUDIO_COPIES_DATA, false, false);
        PlaybackRules.instance(context); // read on the player's thread later
        mPrefs.addListener(this);
        initSubtitleStyles();
        initDefaultFormats();
        restoreState();
        DebuggingData.instance(context); // the log is on once it's read
        SettingsLog.record("App started: AFR " + SettingsLog.toOnOff(mIsAfrEnabled) + " was saved");
        replaceUnplayablePreset();
    }

    /**
     * Read again, told in the log when it changes the AFR
     */
    private void restoreStateAgain(String reason) {
        boolean wasEnabled = mIsAfrEnabled;

        mPersistStateInt.cancel();
        restoreState();

        if (wasEnabled != mIsAfrEnabled) {
            SettingsLog.record("Read again (" + reason + "): AFR " + SettingsLog.toOnOff(mIsAfrEnabled) + ", was "
                    + SettingsLog.toOnOff(wasEnabled));
        }
    }

    /**
     * A saved preset the device can't play (e.g. vp9+hdr on a Shield, saved before such presets were hidden, or av01 in a backup of a
     * device that has AV1) becomes the one the player plays for it (see Utils#getPlayablePreset), now shown checked among the presets.
     * Saved with the next change, as the legacy sound off is (see restoreState): a save unasked would write the values never saved too,
     * and the storage sync would take them for changes (see PendingSave). Each time the saved one is read again (see onProfileChanged,
     * onProfileDataSynced). At once: a list of the presets may be what made this instance, and shows the one checked right after. What
     * the device decodes was read at the app's start (see DeviceHelpers#prefetchCodecCapabilities).
     */
    private void replaceUnplayablePreset() {
        // Not read: the default's, which would be taken for the user's change (see UnreadGuard)
        if (mUnreadGuard.isUnread() || PlayerTweaksData.instance(mPrefs.getContext()).isAllFormatsUnlocked()) {
            return;
        }

        FormatItem playable = Utils.getPlayablePreset(mVideoFormat);

        if (playable != null) {
            mVideoFormat = playable;
        }
    }

    public static PlayerData instance(Context context) {
        if (sInstance == null) {
            sInstance = new PlayerData(context.getApplicationContext());
        }

        return sInstance;
    }

    public int getOKButtonBehavior() {
        return mOKButtonBehavior;
    }

    public void setOKButtonBehavior(int option) {
        mOKButtonBehavior = option;
        persistState();
    }

    public int getUiHideTimeoutSec() {
        return mUiHideTimeoutSec;
    }

    public void setUiHideTimeoutSec(int timeoutSec) {
        mUiHideTimeoutSec = timeoutSec;
        persistState();
    }

    /**
     * How long the seek bar and its preview stay on the screen alone (the rest of the controls leave while the arrows seek, see
     * PlayerUI#isSeekUiShown) once a seek ends, so they can go sooner than the controls (#177). While the video is paused they
     * stay, as the controls do.
     * @return in ms, or AUTO_HIDE_NEVER, or SEEK_UI_HIDE_SAME_AS_CONTROLS for the controls' timeout (see getUiHideTimeoutSec)
     */
    public int getSeekUiHideTimeoutMs() {
        return mSeekUiHideTimeoutMs;
    }

    /**
     * @param timeoutMs a multiple of SEEK_UI_HIDE_STEP_MS up to SEEK_UI_HIDE_MAX_MS, AUTO_HIDE_NEVER or SEEK_UI_HIDE_SAME_AS_CONTROLS
     */
    public void setSeekUiHideTimeoutMs(int timeoutMs) {
        mSeekUiHideTimeoutMs = timeoutMs;
        persistState();
    }

    /**
     * The lowest quality the app lowers a video to by itself, for a connection too slow for it or a decoder that drops its frames (see
     * ErrorFixerController#lowerVideoFormat), e.g. 720 for 720p. A quality the user picks is played whatever it is. One of
     * MIN_VIDEO_HEIGHTS.
     */
    public int getMinVideoHeight() {
        return mMinVideoHeight;
    }

    public void setMinVideoHeight(int height) {
        mMinVideoHeight = height;
        persistState();
    }

    /**
     * The codecs the Auto preset prefers, of the same size and frame rate (see AutoQuality): one of AutoQuality's ORDER_ ones
     */
    public int getAutoCodecOrder() {
        readAutoIfReadable();
        return mAutoCodecOrder;
    }

    public void setAutoCodecOrder(int order) {
        readAutoAgain();
        mAutoCodecOrder = order;
        persistAutoEdit(AUTO_CODEC_ORDER);
    }

    /**
     * As #getAutoCodecOrder, of HDR videos played in HDR: ORDER_AV1_VP9_AVC or ORDER_VP9_AV1_AVC (there's no HDR in AVC),
     * HDR_ORDER_SAME for the order of the others. E.g. a Homatics Box R 4K Plus plays VP9 HDR well, and struggles with AV1 HDR.
     */
    public int getAutoHdrCodecOrder() {
        readAutoIfReadable();
        return mAutoHdrCodecOrder;
    }

    public void setAutoHdrCodecOrder(int order) {
        readAutoAgain();
        mAutoHdrCodecOrder = order;
        persistAutoEdit(AUTO_HDR_CODEC_ORDER);
    }

    /**
     * The largest the Auto preset plays, the longest side: one of AutoQuality's MAX_SIZES, MAX_SIZE_DISPLAY for the display's
     */
    public int getAutoMaxSize() {
        readAutoIfReadable();
        return mAutoMaxSize;
    }

    public void setAutoMaxSize(int size) {
        readAutoAgain();
        mAutoMaxSize = size;
        persistAutoEdit(AUTO_MAX_SIZE);
    }

    /**
     * @param edited the one changed, an AUTO_ one
     */
    private void persistAutoEdit(int edited) {
        // FIX (fork): still not read: the others would be saved as the defaults. Saved once they are.
        if (mIsAutoUnread) {
            mAutoEdits |= edited;
        } else {
            persistAuto();
        }
    }

    private void persistAuto() {
        mPrefs.setProfileData(AUTO_MAX_SIZE_DATA, Helpers.mergeData(mAutoMaxSize, mAutoCodecOrder, mAutoHdrCodecOrder));
    }

    /**
     * FIX (fork): the codec order was the index 67 of VIDEO_PLAYER_DATA, the next one SmartTube adds. Read from there once: its own field
     * has it from then on, the default too. Not saved when either is there and can't be read: the defaults would replace the user's.
     */
    private void restoreAuto() {
        String data = mPrefs.getProfileDataIfReadable(AUTO_MAX_SIZE_DATA);
        String[] auto = Helpers.splitData(data);
        mIsAutoUnread = data == null;
        mAutoMaxSize = Helpers.parseInt(auto, 0, AutoQuality.MAX_SIZE_DISPLAY);
        mAutoCodecOrder = Helpers.parseInt(auto, 1, -1);
        mAutoHdrCodecOrder = Helpers.parseInt(auto, 2, AutoQuality.HDR_ORDER_SAME);

        if (mAutoCodecOrder == -1) {
            String playerData = mPrefs.getProfileDataIfReadable(VIDEO_PLAYER_DATA);
            int order = Helpers.parseInt(Helpers.splitData(playerData), OLD_AUTO_CODEC_ORDER_INDEX, AutoQuality.ORDER_AV1_VP9_AVC);
            mAutoCodecOrder = order == AutoQuality.ORDER_VP9_AV1_AVC || order == AutoQuality.ORDER_AVC_FIRST ? order : AutoQuality.ORDER_AV1_VP9_AVC;
            mIsAutoUnread |= playerData == null;

            if (!mIsAutoUnread) {
                persistAuto();
            }
        }
    }

    /**
     * Before one of them is changed: they're saved together, the others would be saved as the defaults. And before the player's settings
     * are saved: the ones changed meanwhile are kept, and saved with the others once they're read.
     */
    private void readAutoAgain() {
        if (mIsAutoUnread) {
            restoreKeepingAutoEdits(this::restoreAuto);
        }
    }

    /**
     * FIX (fork): at each use, and before a video is opened: the player picks its format on its own thread, where they aren't read
     */
    public void readAutoIfReadable() {
        if (mIsAutoUnread && Looper.myLooper() == Looper.getMainLooper() && isAutoReadable()) {
            readAutoAgain();
        }
    }

    private boolean isAutoReadable() {
        // The player's too while the codec order is still there (see restoreAuto)
        return mPrefs.isProfileDataReadable(AUTO_MAX_SIZE_DATA)
                && (Helpers.parseInt(Helpers.splitData(mPrefs.getProfileData(AUTO_MAX_SIZE_DATA)), 1, -1) != -1
                || mPrefs.isProfileDataReadable(VIDEO_PLAYER_DATA));
    }

    /**
     * @param restore reads them, of the same account
     */
    private void restoreKeepingAutoEdits(Runnable restore) {
        int codecOrder = mAutoCodecOrder;
        int hdrCodecOrder = mAutoHdrCodecOrder;
        int maxSize = mAutoMaxSize;
        int edits = mAutoEdits;
        mIsSameAccount = true;
        restore.run();
        mIsSameAccount = false;
        mAfrKeepMode.saveEdits();
        mAfrSkipRates.saveEdits();
        mAutoAudio.saveEdits();
        mAudioCopies.saveEdits();

        mAutoEdits = edits;
        mAutoCodecOrder = (mAutoEdits & AUTO_CODEC_ORDER) != 0 ? codecOrder : mAutoCodecOrder;
        mAutoHdrCodecOrder = (mAutoEdits & AUTO_HDR_CODEC_ORDER) != 0 ? hdrCodecOrder : mAutoHdrCodecOrder;
        mAutoMaxSize = (mAutoEdits & AUTO_MAX_SIZE) != 0 ? maxSize : mAutoMaxSize;

        if (!mIsAutoUnread && mAutoEdits != 0) {
            mAutoEdits = 0;
            persistAuto();
        }
    }

    public int getSeekPreviewMode() {
        return mSeekPreviewMode;
    }

    public void setSeekPreviewMode(int mode) {
        mSeekPreviewMode = mode;
        persistState();
    }

    public boolean isSeekConfirmPauseEnabled() {
        return mIsSeekConfirmPauseEnabled;
    }

    public void setSeekConfirmPauseEnabled(boolean enable) {
        mIsSeekConfirmPauseEnabled = enable;
        persistState();
    }

    public boolean isSeekConfirmPlayEnabled() {
        return mIsSeekConfirmPlayEnabled;
    }

    public void setSeekConfirmPlayEnabled(boolean enable) {
        mIsSeekConfirmPlayEnabled = enable;
        persistState();
    }

    public boolean isClockEnabled() {
        return mIsClockEnabled;
    }

    public void setClockEnabled(boolean enable) {
        mIsClockEnabled = enable;
        persistState();
    }

    public boolean isGlobalClockEnabled() {
        return mIsGlobalClockEnabled;
    }

    public void setGlobalClockEnabled(boolean enable) {
        mIsGlobalClockEnabled = enable;
        persistState();
    }

    public boolean isGlobalEndingTimeEnabled() {
        return mIsGlobalEndingTimeEnabled;
    }

    public void setGlobalEndingTimeEnabled(boolean enable) {
        mIsGlobalEndingTimeEnabled = enable;
        persistState();
    }

    public boolean isRemainingTimeEnabled() {
        return mIsRemainingTimeEnabled;
    }

    public void setRemainingTimeEnabled(boolean enable) {
        mIsRemainingTimeEnabled = enable;
        persistState();
    }

    public boolean isEndingTimeEnabled() {
        return mIsEndingTimeEnabled;
    }

    public void setEndingTimeEnabled(boolean enable) {
        mIsEndingTimeEnabled = enable;
        persistState();
    }

    public boolean isQualityInfoEnabled() {
        return mIsQualityInfoEnabled;
    }

    public void setQualityInfoEnabled(boolean enable) {
        mIsQualityInfoEnabled = enable;
        persistState();
    }

    public void setBackgroundMode(int type) {
        mBackgroundMode = type;
        persistState();
    }

    public int getBackgroundMode() {
        return mBackgroundMode;
    }

    public void setPlaybackMode(int mode) {
        mPlaybackMode = mode;
        persistState();
    }

    public int getPlaybackMode() {
        return mPlaybackMode;
    }

    public boolean isAllSpeedEnabled() {
        return mIsAllSpeedEnabled;
    }

    public void setAllSpeedEnabled(boolean enable) {
        mIsAllSpeedEnabled = enable;
        mIsSpeedPerVideoEnabled = false;
        mIsSpeedPerChannelEnabled = false;
        persistState();
    }

    public boolean isSpeedPerVideoEnabled() {
        return mIsSpeedPerVideoEnabled;
    }

    public void setSpeedPerVideoEnabled(boolean enable) {
        mIsSpeedPerVideoEnabled = enable;
        mIsAllSpeedEnabled = false;
        mIsSpeedPerChannelEnabled = false;
        persistState();
    }

    public boolean isLegacyCodecsForced() {
        return mIsLegacyCodecsForced;
    }

    public void setLegacyCodecsForced(boolean forced) {
        mIsLegacyCodecsForced = forced;
        persistState();
    }

    public boolean isAfrEnabled() {
        return mIsAfrEnabled;
    }

    public void setAfrEnabled(boolean enabled) {
        SettingsLog.recordWithSource("AFR set: " + SettingsLog.toOnOff(enabled) + ", was "
                + SettingsLog.toOnOff(mIsAfrEnabled));
        mIsAfrEnabled = enabled;
        persistState();
    }

    public boolean isAfrFpsCorrectionEnabled() {
        return mIsAfrFpsCorrectionEnabled;
    }

    public void setAfrFpsCorrectionEnabled(boolean enabled) {
        mIsAfrFpsCorrectionEnabled = enabled;
        persistState();
    }

    public boolean isAfrResSwitchEnabled() {
        return mIsAfrResSwitchEnabled;
    }

    public void setAfrResSwitchEnabled(boolean enabled) {
        mIsAfrResSwitchEnabled = enabled;
        persistState();
    }

    /**
     * The AFR pause "Automatic": the playback waits for the display to report the switch, then a margin for the TV to show it (see
     * AutoFrameRateController#AUTO_PAUSE_MARGIN_MS)
     */
    public static final int AFR_PAUSE_AUTO = -1;

    public int getAfrPauseMs() {
        return mAfrPauseMs;
    }

    public void setAfrPauseMs(int pauseSec) {
        mAfrPauseMs = pauseSec;
        persistState();
    }

    public boolean isDoubleRefreshRateEnabled() {
        return mIsDoubleRefreshRateEnabled;
    }

    public void setDoubleRefreshRateEnabled(boolean enabled) {
        mIsDoubleRefreshRateEnabled = enabled;
        persistState();
    }

    public boolean isTooltipsEnabled() {
        return mIsTooltipsEnabled;
    }

    public void setTooltipsEnabled(boolean enable) {
        mIsTooltipsEnabled = enable;
        persistState();
    }

    public boolean isNumberKeySeekEnabled() {
        return mIsNumberKeySeekEnabled;
    }

    public void setNumberKeySeekEnabled(boolean enable) {
        mIsNumberKeySeekEnabled = enable;
        persistState();
    }

    /**
     * The audio format asks for the DRC and voice boost copies too, when they're preferred (see #isDrcPreferred)
     */
    public FormatItem getFormat(int type) {
        FormatItem format = null;

        switch (type) {
            case FormatItem.TYPE_VIDEO:
                format = mIsVideoOff ? FormatItem.NO_VIDEO : getPlayingVideoFormat();
                break;
            case FormatItem.TYPE_AUDIO:
                format = mIsSoundOff ? FormatItem.NO_AUDIO : getPlayingAudioFormat();

                // FIX (fork): Automatic looks for them itself (see #getPlayingAudioVariant)
                if (!mIsSoundOff && !AutoAudio.isAuto(format)) {
                    format = ExoFormatItem.withAudioCopies(format, isDrcPreferred(), isVoiceBoostPreferred());
                }
                break;
            case FormatItem.TYPE_SUBTITLE:
                format = mSubtitleFormat;
                break;
        }

        MediaTrack track = FormatItem.toMediaTrack(format);
        if (track != null) {
            track.isSaved = true;
        }

        return FormatItem.checkFormat(format, type);
    }

    public void setFormat(FormatItem format) {
        //if (format == null || Helpers.equalsAny(format, mVideoFormat, mAudioFormat, mSubtitleFormat)) {
        if (format == null) {
            return;
        }

        switch (format.getType()) {
            case FormatItem.TYPE_VIDEO:
                // No video (e.g. Disabled in the video formats of the player): audio only, the video format chosen stays. A format
                // picked turns the video on again.
                if (format.isDefault()) {
                    mIsVideoOff = true;
                } else {
                    mVideoFormat = format;
                    mIsVideoOff = false;
                }
                // Not overridden by a temp format (e.g. a decoder error fallback) on the next engine restart
                mTempVideoFormat = null;
                break;
            case FormatItem.TYPE_AUDIO:
                mAudioFormat = format;
                mTempAudioFormat = null;
                break;
            case FormatItem.TYPE_SUBTITLE:
                setLastSubtitleFormat(format);
                mSubtitleFormat = format;
                // The user's pick in the player is over the error fixer's for the video (see clearSubtitlesOffFor)
                break;
        }

        persistState();
    }

    /**
     * The error fixer turned the subtitles off for the video only (e.g. their server answered 429 too many requests, for now): its
     * reloads, and its opens for SUBTITLES_OFF_KEEP_MS, play without them, the other videos with the user's. Saved, not kept in memory
     * only: a new process played eXUgFSMAd5U with them again, and 108 more requests failed (5BNBH1NN after EQ82C19S). Each video its
     * own: another video's restore, a card's preview among them, turned it back on (see VideoStateController#restoreSubtitleFormat).
     * The user's pick for the video turns it back on (see #clearSubtitlesOffFor).
     *
     * @param videoId null for none
     */
    public void setSubtitlesOffFor(@Nullable String videoId) {
        if (videoId == null) {
            return;
        }

        Map<String, Long> offUntil = getSubtitlesOffUntil();
        long nowMs = System.currentTimeMillis();
        SharedPreferences.Editor editor = getSubtitlesOffPrefs().edit();
        removeExpiredSubtitlesOff(offUntil, nowMs, editor);
        offUntil.put(videoId, nowMs + SUBTITLES_OFF_KEEP_MS);
        editor.putLong(videoId, nowMs + SUBTITLES_OFF_KEEP_MS);

        // The one that ends first out
        while (offUntil.size() > MAX_SUBTITLES_OFF_VIDEOS) {
            String first = null;

            for (Map.Entry<String, Long> entry : offUntil.entrySet()) {
                if (first == null || entry.getValue() < offUntil.get(first)) {
                    first = entry.getKey();
                }
            }

            offUntil.remove(first);
            editor.remove(first);
        }

        editor.apply();
    }

    public boolean isSubtitlesOffFor(@Nullable String videoId) {
        if (videoId == null) {
            return false;
        }

        Map<String, Long> offUntil = getSubtitlesOffUntil();
        Long untilMs = offUntil.get(videoId);

        if (untilMs == null) {
            return false;
        }

        if (untilMs > System.currentTimeMillis()) {
            return true;
        }

        clearSubtitlesOffFor(videoId);

        return false;
    }

    /**
     * The user picked the subtitles of the video (on or off) in the player: the error fixer's off for it is over (see #setSubtitlesOffFor)
     */
    public void clearSubtitlesOffFor(@Nullable String videoId) {
        if (videoId == null || getSubtitlesOffUntil().remove(videoId) == null) {
            return;
        }

        getSubtitlesOffPrefs().edit().remove(videoId).apply();
    }

    private Map<String, Long> getSubtitlesOffUntil() {
        if (mSubtitlesOffUntil == null) {
            mSubtitlesOffUntil = new HashMap<>();
            SharedPreferences prefs = getSubtitlesOffPrefs();
            SharedPreferences.Editor editor = prefs.edit();

            for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
                if (entry.getValue() instanceof Long) {
                    mSubtitlesOffUntil.put(entry.getKey(), (Long) entry.getValue());
                } else {
                    editor.remove(entry.getKey()); // not one of these
                }
            }

            removeExpiredSubtitlesOff(mSubtitlesOffUntil, System.currentTimeMillis(), editor);
            editor.apply();
        }

        return mSubtitlesOffUntil;
    }

    private static void removeExpiredSubtitlesOff(Map<String, Long> offUntil, long nowMs, SharedPreferences.Editor editor) {
        for (Iterator<Map.Entry<String, Long>> entries = offUntil.entrySet().iterator(); entries.hasNext(); ) {
            Map.Entry<String, Long> entry = entries.next();

            if (entry.getValue() <= nowMs) {
                editor.remove(entry.getKey());
                entries.remove();
            }
        }
    }

    private SharedPreferences getSubtitlesOffPrefs() {
        return mPrefs.getContext().getSharedPreferences(SUBTITLES_OFF_PREFS, Context.MODE_PRIVATE);
    }

    public void setTempVideoFormat(FormatItem format) {
        mTempVideoFormat = format;
    }

    public FormatItem getTempVideoFormat() {
        return mTempVideoFormat;
    }

    /**
     * The video format chosen in the settings, kept while the video is off
     */
    public FormatItem getSavedVideoFormat() {
        return mVideoFormat;
    }

    /**
     * FIX (fork): what the video playing is asked for, by its channel or the settings (see PlaybackRules), kept while the video is off
     */
    public FormatItem getRequestedVideoFormat() {
        return getPlayingVideoFormat();
    }

    public boolean isVideoOff() {
        return mIsVideoOff;
    }

    /**
     * Audio only: no video for every video, till it's on again. Its formats aren't downloaded (the player's video renderer is
     * disabled, see TrackSelectorManager#setSelection). The video format chosen in the settings stays.
     */
    public void setVideoOff(boolean videoOff) {
        mIsVideoOff = videoOff;
        persistState();
    }

    /**
     * The format picked in the player for the video playing, or a decoder error fallback.<br/>
     * Like the temp video format: kept between engine restarts, not saved
     */
    public void setTempAudioFormat(FormatItem format) {
        mTempAudioFormat = format;
    }

    public FormatItem getTempAudioFormat() {
        return mTempAudioFormat;
    }

    /**
     * The audio format chosen in the settings, kept while the sound is off, without the copies preferred (see #isDrcPreferred)
     */
    public FormatItem getSavedAudioFormat() {
        return mAudioFormat;
    }

    /**
     * The codec the Automatic audio format prefers: one of AutoAudio's ORDER_
     */
    public int getAudioCodecOrder() {
        return mAutoAudio.getInt(0);
    }

    public void setAudioCodecOrder(int order) {
        mAutoAudio.set(0, order);
        mAutoAudio.save();
    }

    /**
     * Prefer Voice boost or Prefer DRC (see #isVoiceBoostPreferred, #isDrcPreferred) as one of AutoAudio's VARIANT_: voice boost with
     * both on
     */
    public int getAudioVariant() {
        return isVoiceBoostPreferred() ? AutoAudio.VARIANT_VOICE_BOOST : isDrcPreferred() ? AutoAudio.VARIANT_STABLE_VOLUME : AutoAudio.VARIANT_NONE;
    }

    /**
     * One of them alone. Not changed, both stay on.
     */
    public void setAudioVariant(int variant) {
        if (variant != getAudioVariant()) {
            mAudioCopies.set(0, variant == AutoAudio.VARIANT_STABLE_VOLUME);
            mAudioCopies.set(1, variant == AutoAudio.VARIANT_VOICE_BOOST);
            mAudioCopies.save();
        }
    }

    /**
     * Voice boost and DRC were the Automatic audio format's own before SmartTube had Prefer DRC and Prefer Voice boost: moved there once,
     * while that format is the one chosen, and nothing is saved there yet
     */
    private void moveAudioVariant() {
        int variant = mAutoAudio.getInt(1);

        if (variant != AutoAudio.VARIANT_NONE && AutoAudio.isAuto(mAudioFormat) && !mAudioCopies.hasEdits()
                && "".equals(mPrefs.getProfileDataIfReadable(AUDIO_COPIES_DATA))) {
            setAudioVariant(variant);
        }
    }

    /**
     * The Automatic audio format takes the 5.1 track of the videos that have one
     */
    public boolean isSurroundSoundEnabled() {
        return mAutoAudio.getBoolean(2);
    }

    public void setSurroundSoundEnabled(boolean enable) {
        mAutoAudio.set(2, enable);
        mAutoAudio.save();
    }

    /**
     * FIX (fork): these are for the video playing: its channel's own, Night mode's, or the settings' (see PlaybackRules)
     */
    private FormatItem getPlayingVideoFormat() {
        PlaybackRules.ChannelRule rule = getRules().getPlayingChannelRule();

        return rule != null && rule.videoFormat != null ? rule.videoFormat : mVideoFormat;
    }

    private FormatItem getPlayingAudioFormat() {
        return hasChannelAudio() || getRules().isStableVolumePlaying() ? FormatItem.AUDIO_AUTO_QUALITY : mAudioFormat;
    }

    /**
     * @param hasVoiceBoost without it, DRC plays when it's preferred too
     */
    public int getPlayingAudioVariant(boolean hasVoiceBoost) {
        PlaybackRules.ChannelRule rule = getRules().getPlayingChannelRule();
        boolean isOfRules = rule != null && rule.audioVariant != PlaybackRules.SAME || getRules().isStableVolumePlaying();

        return !isOfRules && !hasVoiceBoost && isDrcPreferred() ? AutoAudio.VARIANT_STABLE_VOLUME : getPlayingAudioVariant();
    }

    public int getPlayingAudioVariant() {
        PlaybackRules.ChannelRule rule = getRules().getPlayingChannelRule();

        if (rule != null && rule.audioVariant != PlaybackRules.SAME) {
            return rule.audioVariant;
        }

        if (getRules().isStableVolumePlaying()) {
            return AutoAudio.VARIANT_STABLE_VOLUME;
        }

        return getAudioVariant();
    }

    public boolean isPlayingSurroundSound() {
        PlaybackRules.ChannelRule rule = getRules().getPlayingChannelRule();

        if (rule != null && rule.surround != PlaybackRules.SAME) {
            return rule.surround == 1;
        }

        return !isAudioOfRulesOnly() && isSurroundSoundEnabled();
    }

    /**
     * Automatic plays for the channel or Night mode only: its Surround sound in the settings isn't in use, it may be of before
     */
    private boolean isAudioOfRulesOnly() {
        return !AutoAudio.isAuto(mAudioFormat) && AutoAudio.isAuto(getPlayingAudioFormat());
    }

    public boolean hasChannelVideo() {
        PlaybackRules.ChannelRule rule = getRules().getPlayingChannelRule();

        return rule != null && rule.videoFormat != null;
    }

    public boolean hasChannelAudio() {
        PlaybackRules.ChannelRule rule = getRules().getPlayingChannelRule();

        return rule != null && rule.hasAudio();
    }

    /**
     * Picked while the video plays: its channel's, when it has its own
     */
    public void setPlayingAudio(int variant, boolean isSurround) {
        if (hasChannelAudio()) {
            // Not picked, only shown: still as the other channels', or Night mode's
            boolean isVariantSame = variant == getPlayingAudioVariant();
            boolean isSurroundSame = isSurround == isPlayingSurroundSound();

            getRules().changeChannelRule(getRules().getChannelId(), getRules().getChannelName(), rule -> rule
                    .withAudioVariant(isVariantSame && rule.audioVariant == PlaybackRules.SAME ? PlaybackRules.SAME : variant)
                    .withSurround(isSurroundSame && rule.surround == PlaybackRules.SAME ? PlaybackRules.SAME : isSurround ? 1 : 0));
        } else {
            boolean isNightVariant = getRules().isStableVolumePlaying() && variant == AutoAudio.VARIANT_STABLE_VOLUME;

            // Not changed: Night mode's isn't saved for the day
            if (!isNightVariant) {
                setAudioVariant(variant);
                getRules().dropNightSound();
            }

            setSurroundSoundEnabled(isSurround);
        }
    }

    /**
     * The volume of the settings, no more than Night mode's limit
     */
    public float getPlayingVolume() {
        return Math.min(mPlayerVolume, getRules().getVolumeLimit());
    }

    private PlaybackRules getRules() {
        return PlaybackRules.instance(mPrefs.getContext());
    }

    /**
     * Videos play in their DRC copy of the audio format chosen, if they have one, before a higher bitrate. A track picked in the
     * player goes before it, for its video. Off, only a DRC format chosen in the settings does.
     */
    public boolean isDrcPreferred() {
        return mAudioCopies.getBoolean(0);
    }

    public void setDrcPreferred(boolean prefer) {
        mAudioCopies.set(0, prefer);
        mAudioCopies.save();
    }

    /**
     * As DRC (see #isDrcPreferred), and before it with both on
     */
    public boolean isVoiceBoostPreferred() {
        return mAudioCopies.getBoolean(1);
    }

    public void setVoiceBoostPreferred(boolean prefer) {
        mAudioCopies.set(1, prefer);
        mAudioCopies.save();
    }

    public boolean isSoundOff() {
        return mIsSoundOff;
    }

    /**
     * No audio for every video, till the sound is on again. The audio format chosen in the settings stays.
     */
    public void setSoundOff(boolean soundOff) {
        mIsSoundOff = soundOff;
        persistState();
    }

    public FormatItem getLastSubtitleFormat() {
        return !mLastSubtitleFormats.isEmpty() ? mLastSubtitleFormats.get(0) : FormatItem.SUBTITLE_NONE;
    }

    public List<FormatItem> getLastSubtitleFormats() {
        return mLastSubtitleFormats;
    }

    private void setLastSubtitleFormat(FormatItem format) {
        if (format != null && !format.isDefault()) {
            mLastSubtitleFormats.remove(format);
            mLastSubtitleFormats.add(0, format);
        } else if (mSubtitleFormat != null && !mSubtitleFormat.isDefault()) {
            mLastSubtitleFormats.remove(mSubtitleFormat);
            mLastSubtitleFormats.add(0, mSubtitleFormat);
        }
    }

    public void enableSubtitlesPerChannel(String channelId) {
        // Once: every pick of a language added the channel again, and turning the subtitles off took one of them out. They came back
        // with the next load.
        if (!mEnabledSubtitlesPerChannel.contains(channelId)) {
            mEnabledSubtitlesPerChannel.add(channelId);
        }

        persistState();
    }

    public void disableSubtitlesPerChannel(String channelId) {
        // All: settings saved before have it more than once
        mEnabledSubtitlesPerChannel.removeAll(Collections.singleton(channelId));
        persistState();
    }

    public boolean isSubtitlesPerChannelEnabled(String channelId) {
        if (channelId == null) {
            return false;
        }

        return mEnabledSubtitlesPerChannel.contains(channelId);
    }

    public boolean isSubtitlesPerChannelEnabled() {
        return mIsSubtitlesPerChannelEnabled;
    }

    public void setSubtitlesPerChannelEnabled(boolean enable) {
        mIsSubtitlesPerChannelEnabled = enable;
        persistState();
    }

    public void setVideoBufferType(int type) {
        mVideoBufferType = type;
        persistState();
    }

    public int getVideoBufferType() {
        return mVideoBufferType;
    }

    public List<SubtitleStyle> getSubtitleStyles() {
        return mSubtitleStyles;
    }

    public SubtitleStyle getSubtitleStyle() {
        return mSubtitleStyles.get(mSubtitleStyleIndex);
    }

    public void setSubtitleStyle(SubtitleStyle subtitleStyle) {
        mSubtitleStyleIndex = mSubtitleStyles.indexOf(subtitleStyle);
        persistState();
    }

    public float getSubtitleScale() {
        return mSubtitleScale;
    }

    public void setSubtitleScale(float scale) {
        mSubtitleScale = scale;
        persistState();
    }

    public float getSubtitlePosition() {
        return mSubtitlePosition;
    }

    public void setSubtitlePosition(float position) {
        mSubtitlePosition = position;
        persistState();
    }

    public float getPlayerVolume() {
        return mPlayerVolume;
    }

    public void setPlayerVolume(float scale) {
        mPlayerVolume = scale;
        persistState();
    }

    public int getResizeMode() {
        return mResizeMode;
    }

    public void setResizeMode(int mode) {
        mResizeMode = mode;
        persistState();
    }

    public int getZoomPercents() {
        return mZoomPercents;
    }

    public void setZoomPercents(int percents) {
        mZoomPercents = percents;
        persistState();
    }

    public float getAspectRatio() {
        return mAspectRatio;
    }

    public void setAspectRatio(float ratio) {
        mAspectRatio = ratio;
        persistState();
    }

    public int getRotationAngle() {
        return mRotationAngle;
    }

    public void setRotationAngle(int angle) {
        mRotationAngle = angle;
        persistState();
    }

    public boolean isVideoFlipEnabled() {
        return mIsVideoFlipEnabled;
    }

    public void setVideoFlipEnabled(boolean enabled) {
        mIsVideoFlipEnabled = enabled;
        persistState();
    }

    /**
     * The player opens with its video in a TextureView, not a SurfaceView: the "Ambilight ratio fix" setting, a rotation or the mirror
     * (a SurfaceView can't be turned)
     */
    public boolean isTextureViewNeeded() {
        return PlayerTweaksData.instance(mPrefs.getContext()).isTextureViewEnabled() || mRotationAngle != 0 || mIsVideoFlipEnabled;
    }

    public float getSpeed() {
        return getSpeed(null);
    }

    public void setSpeed(float speed) {
        setSpeed(null, speed);
    }

    public float getSpeed(String channelId) {
        SpeedItem speed = null;

        if (isSpeedPerChannelEnabled() && channelId != null) {
            speed = mSpeeds.get(channelId);
            mSpeed = 1.0f; // reset speed if the channel not found
        }

        if (speed != null) {
            mSpeed = speed.speed;
        }

        return mSpeed;
    }

    public void setSpeed(String channelId, float speed) {
        if (mSpeed == speed && channelId == null) {
            return;
        }

        if (isSpeedPerChannelEnabled() && channelId != null) {
            if (Helpers.floatEquals(speed, 1.0f)) {
                mSpeeds.remove(channelId);
            } else {
                mSpeeds.put(channelId, new SpeedItem(channelId, speed));
            }
        }
        setLastSpeed(speed);
        mSpeed = speed;
        persistState();
    }

    public float getLastSpeed() {
        return mLastSpeed;
    }

    public void setLastSpeed(float speed) {
        if (speed > 0 && !Helpers.floatEquals(speed, 1.0f)) {
            mLastSpeed = speed;
        } else if (mSpeed > 0 && !Helpers.floatEquals(mSpeed, 1.0f)) {
            mLastSpeed = mSpeed;
        }
    }

    public boolean isSpeedPerChannelEnabled() {
        return mIsSpeedPerChannelEnabled;
    }

    public void setSpeedPerChannelEnabled(boolean enable) {
        mIsSpeedPerChannelEnabled = enable;
        mIsSpeedPerVideoEnabled = false;
        mIsAllSpeedEnabled = false;
        persistState();
    }

    public boolean isAudioDelayEnabled() {
        return mIsAudioDelayEnabled;
    }

    public void setAudioDelayEnabled(boolean enabled) {
        mIsAudioDelayEnabled = enabled;
        persistState();
    }

    /**
     * FIX (fork): a minute at most, either way. More is a typo: the video wouldn't play in sync with anything.
     */
    public static boolean isAudioDelayInRange(int delayMs) {
        return delayMs >= -60_000 && delayMs <= 60_000;
    }

    public int getAudioDelayMs() {
        return mAudioDelayMs;
    }

    public void setAudioDelayMs(int delayMs) {
        mAudioDelayMs = delayMs;
        persistState();
    }

    public float getPitch() {
        return mPitch;
    }

    public void setPitch(float pitch) {
        mPitch = pitch;
        persistState();
    }

    public String getAudioLanguage() {
        return mAudioLanguage;
    }

    public void setAudioLanguage(String language) {
        mAudioLanguage = language;
        setLastAudioLanguage(language);
        persistState();
    }

    public List<String> getLastAudioLanguages() {
        return mLastAudioLanguages;
    }

    private void setLastAudioLanguage(String language) {
        mLastAudioLanguages.remove(language);
        mLastAudioLanguages.add(0, language);
    }

    public String getSubtitleLanguage() {
        return mSubtitleLanguage;
    }

    public void setSubtitleLanguage(String language) {
        mSubtitleLanguage = language;
        persistState();
    }

    public float getSleepTimerHours() {
        return mSleepTimerHours;
    }

    public void setSleepTimerHours(float hours) {
        mSleepTimerHours = hours;
        persistState();
    }

    public boolean isTimeCorrectionEnabled() {
        return mIsTimeCorrectionEnabled;
    }

    public void setTimeCorrectionEnabled(boolean enable) {
        mIsTimeCorrectionEnabled = enable;
        persistState();
    }

    public boolean isSkip24RateEnabled() {
        return mIsSkip24RateEnabled;
    }

    public void setSkip24RateEnabled(boolean enable) {
        mIsSkip24RateEnabled = enable;
        persistState();
    }

    /**
     * AFR: the app's other screens keep the video's display mode after the player (see ModeSyncManager#keepMode)
     */
    public boolean isAfrKeepModeEnabled() {
        return mAfrKeepMode.getBoolean(0);
    }

    public void setAfrKeepModeEnabled(boolean enable) {
        mAfrKeepMode.set(0, enable);
        mAfrKeepMode.save();
    }

    /**
     * AFR keep mode: the lowest refresh rate kept after the player, in Hz, 0 for any (see ModeSyncManager#isKeptRate). A mode below
     * it lets the display go back to its own.
     */
    public int getAfrKeepModeMinRate() {
        return mAfrKeepMode.getInt(1);
    }

    public void setAfrKeepModeMinRate(int minRateHz) {
        mAfrKeepMode.set(1, Math.max(minRateHz, 0));
        mAfrKeepMode.save();
    }

    /**
     * AFR: the video frame rates the display isn't switched for, in thousandths of fps (e.g. 48000), each its NTSC twin too (47.952,
     * see AutoFrameRateController#isListedFrameRate). For a device that can't show them well (e.g. a black screen at 48 fps).
     */
    public List<Integer> getAfrSkipFrameRates() {
        return getSkipRates(0);
    }

    public void setAfrSkipFrameRate(int rateMilli, boolean skip) {
        changeSkipRates(0, rates -> setListed(rates, rateMilli, skip));
    }

    /**
     * AFR: the display refresh rates it isn't switched to, in thousandths of Hz (e.g. 47952): the next rate the display has for the
     * video is taken (see DisplaySyncHelper#setSkippedRefreshRates), the AFR skipped for it only with none left (see
     * AutoFrameRateController#getRefreshRateSkipped). Nor is a mode at one kept after the player (see ModeSyncManager#isKeptRate).
     */
    public List<Integer> getAfrSkipRefreshRates() {
        return getSkipRates(1);
    }

    public void setAfrSkipRefreshRate(int rateMilli, boolean skip) {
        // FIX (fork): and the ones it's the same as (see UhdHelper#isSameRate): the display may tell 59.94 Hz as 59.939 since, which was
        // shown not skipped, and couldn't be let go of
        changeSkipRates(1, rates -> {
            for (int i = rates.size() - 1; i >= 0; i--) {
                if (UhdHelper.isSameRate(rates.get(i) / 1000f, rateMilli / 1000f)) {
                    rates.remove(i);
                }
            }

            setListed(rates, rateMilli, skip);
        });
    }

    private static void setListed(List<Integer> list, int value, boolean listed) {
        list.remove(Integer.valueOf(value));

        if (listed) {
            list.add(value);
        }
    }

    private List<Integer> getSkipRates(int index) {
        return Collections.unmodifiableList(parseRates(mAfrSkipRates.get(index)));
    }

    private static List<Integer> parseRates(String rates) {
        return Helpers.parseIntList(new String[] {rates}, 0);
    }

    private interface RatesChange {
        void apply(List<Integer> rates);
    }

    /**
     * FIX (fork): the change of one rate, not the list: the others may not be read yet
     */
    private void changeSkipRates(int index, RatesChange change) {
        mAfrSkipRates.change(index, value -> {
            List<Integer> rates = new ArrayList<>(parseRates(value));
            change.apply(rates);
            return Helpers.mergeList(rates);
        });
        mAfrSkipRates.save();
    }

    public boolean isSkipShortsEnabled() {
        return mIsSkipShortsEnabled;
    }

    public void setSkipShortsEnabled(boolean enable) {
        mIsSkipShortsEnabled = enable;
        persistState();
    }

    public boolean isLiveChatEnabled() {
        return mIsLiveChatEnabled;
    }

    public void setLiveChatEnabled(boolean enable) {
        mIsLiveChatEnabled = enable;
        persistState();
    }

    public FormatItem getDefaultAudioFormat() {
        // Android 4 (probably some others) doesn't support opus (ac3 will be reverted to opus)
        // Note, 5.1 mp4a doesn't work in 5.1 mode
        // Use opus (ac3 fallback) on modern devices. vp9 and opus should be supported at the same time?
        return DeviceHelpers.isVP9ResolutionSupported(2160) ? FormatItem.AUDIO_51_AC3 : FormatItem.AUDIO_HQ_MP4A;
    }

    /**
     * The device's (see getDeviceDefaultVideoFormat), not above the display's largest mode (see DeviceCapabilities#getLargestModeSize):
     * a box with a 1080p-only panel defaulted to 4K60, 22 of its 23 4K starts were slow, and both its frame drops and both its stalls
     * were 4K (X1VT1GQG, MN33MSW2). The user's pick isn't capped: it's not the default.
     */
    public FormatItem getDefaultVideoFormat() {
        return capToSize(getDeviceDefaultVideoFormat(), DeviceCapabilities.getLargestModeSize(mPrefs.getContext()));
    }

    /**
     * The one of the same codec and frame rate at the size (a display's longest side, e.g. 1920 for 1080p), when the format is larger.
     * As it is for a size not known (-1), or a format without a smaller one.
     */
    private static FormatItem capToSize(FormatItem format, int size) {
        if (size <= 0 || format == null || Math.max(format.getWidth(), format.getHeight()) <= size) {
            return format;
        }

        if (size >= 2560) {
            return FormatItem.VIDEO_4K_VP9_60.equals(format) ? VIDEO_QHD_VP9_60 : format;
        }

        if (size >= 1920) {
            return FormatItem.VIDEO_4K_VP9_60.equals(format) ? FormatItem.VIDEO_FHD_VP9_60 : format;
        }

        if (size >= 1280) {
            if (FormatItem.VIDEO_4K_VP9_60.equals(format) || FormatItem.VIDEO_FHD_VP9_60.equals(format)) {
                return VIDEO_HD_VP9_60;
            }

            if (FormatItem.VIDEO_FHD_AVC_60.equals(format)) {
                return VIDEO_HD_AVC_60;
            }

            if (FormatItem.VIDEO_FHD_AVC_30.equals(format)) {
                return FormatItem.VIDEO_HD_AVC_30;
            }
        }

        return format;
    }

    /**
     * The device's default, saved with the other values (e.g. before the default was capped, or capped at another display): the user
     * never picked one
     */
    private boolean isDeviceDefaultVideoFormat(FormatItem format) {
        if (format.getFormatId() != null) {
            // A track the user picked in the player (it has an itag). The defaults have none, and a VP9 track ("vp9") of the same
            // size and fps would otherwise equal one.
            return false;
        }

        FormatItem deviceDefault = getDeviceDefaultVideoFormat();

        if (deviceDefault.equals(format)) {
            return true;
        }

        for (int size : CAP_SIZES) {
            if (capToSize(deviceDefault, size).equals(format)) {
                return true;
            }
        }

        return false;
    }

    /**
     * Of the device, whatever its display (see getDefaultVideoFormat)
     */
    private FormatItem getDeviceDefaultVideoFormat() {
        FormatItem formatItem = mDefaultVideoFormats.get(Build.MODEL);

        if (formatItem == null) {
            if (VERSION.SDK_INT <= 19) { // Android 4 playback crash fix (memory leak?)
                formatItem = FormatItem.VIDEO_SD_AVC_30;
            } else if (VERSION.SDK_INT <= 23 && DeviceHelpers.isVP9ResolutionSupported(1080)) {
                formatItem = FormatItem.VIDEO_FHD_VP9_60;
            } else if (DeviceHelpers.isVP9ResolutionSupported(2160)) {
                formatItem = FormatItem.VIDEO_4K_VP9_60;
            } else if (DeviceHelpers.isVP9ResolutionSupported(1080)) {
                formatItem = FormatItem.VIDEO_FHD_VP9_60;
            }
        }

        return formatItem != null ? formatItem : FormatItem.VIDEO_HD_AVC_30;
    }

    public FormatItem getDefaultSubtitleFormat() {
        return FormatItem.SUBTITLE_NONE;
    }

    public int getSeekIncrementMs() {
        return mSeekIncrementMs;
    }

    public void setSeekIncrementMs(int seekIncrementMs) {
        mSeekIncrementMs = seekIncrementMs;
        persistState();
    }

    public void setAfrSwitchTimeMs(long timeMillis) {
        mAfrSwitchTimeMs = timeMillis;
    }

    public long getAfrSwitchTimeMs() {
        return mAfrSwitchTimeMs;
    }

    private void initSubtitleStyles() {
        mSubtitleStyles.add(new SubtitleStyle(R.string.subtitle_white_transparent, R.color.light_grey, R.color.transparent, CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW));
        mSubtitleStyles.add(new SubtitleStyle(R.string.subtitle_white_semi_transparent, R.color.light_grey, R.color.semi_transparent, CaptionStyleCompat.EDGE_TYPE_OUTLINE));
        mSubtitleStyles.add(new SubtitleStyle(R.string.subtitle_white_black, R.color.light_grey, R.color.black, CaptionStyleCompat.EDGE_TYPE_OUTLINE));
        mSubtitleStyles.add(new SubtitleStyle(R.string.subtitle_yellow_transparent, R.color.yellow, R.color.transparent, CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW));
        mSubtitleStyles.add(new SubtitleStyle(R.string.subtitle_yellow_semi_transparent, R.color.yellow, R.color.semi_transparent, CaptionStyleCompat.EDGE_TYPE_OUTLINE));
        mSubtitleStyles.add(new SubtitleStyle(R.string.subtitle_yellow_black, R.color.yellow, R.color.black, CaptionStyleCompat.EDGE_TYPE_OUTLINE));

        if (VERSION.SDK_INT >= 19) {
            mSubtitleStyles.add(new SubtitleStyle(R.string.subtitle_system));
        }
    }

    /**
     * Overrides for auto detected values
     */
    private void initDefaultFormats() {
        mDefaultVideoFormats.put("SHIELD Android TV", FormatItem.VIDEO_4K_VP9_60);
        mDefaultVideoFormats.put("AFTMM", FormatItem.VIDEO_4K_VP9_60); // Stick 4K 2018
        mDefaultVideoFormats.put("AFTKA", FormatItem.VIDEO_4K_VP9_60); // Stick 4K Max 2021
        mDefaultVideoFormats.put("P1", FormatItem.VIDEO_FHD_AVC_60); // Chinese projector (see annoying emails)
    }

    private void restoreState() {
        String data = mUnreadGuard.read(mIsSameAccount);

        String[] split = Helpers.splitData(data);
        // reset on profile change
        mSpeeds.clear();

        int yellowOnSemiBgSubIdx = 4;
        mOKButtonBehavior = Helpers.parseInt(split, 0, OK_ONLY_UI);
        mUiHideTimeoutSec = Helpers.parseInt(split, 1, 3);
        // mIsAbsoluteDateEnabled
        mSeekPreviewMode = Helpers.parseInt(split, 3, SEEK_PREVIEW_SINGLE);
        mIsSeekConfirmPauseEnabled = Helpers.parseBoolean(split, 4, false);
        mIsClockEnabled = Helpers.parseBoolean(split, 5, true);
        mIsRemainingTimeEnabled = Helpers.parseBoolean(split, 6, true);
        mBackgroundMode = Helpers.parseInt(split, 7, PlayerEngine.BACKGROUND_MODE_DEFAULT);
        // afrData was there
        FormatItem savedVideoFormat = ExoFormatItem.from(Helpers.parseStr(split, 9));
        // Never picked: the device's default saved with the other values is the default as it is now, capped at the display (see
        // getDefaultVideoFormat). The default 4K60 of a box with a 1080p panel was saved as if picked (X1VT1GQG, MN33MSW2).
        mVideoFormat = savedVideoFormat == null || isDeviceDefaultVideoFormat(savedVideoFormat)
                ? getDefaultVideoFormat() : savedVideoFormat;
        // No video was saved as the video format (Disabled in the video formats of the player)
        boolean isLegacyVideoOff = mVideoFormat.isDefault();
        if (isLegacyVideoOff) {
            mVideoFormat = getDefaultVideoFormat();
        }
        mAudioFormat = Helpers.firstNonNull(ExoFormatItem.from(Helpers.parseStr(split, 10)), getDefaultAudioFormat());
        // Sound off was saved as the audio format
        boolean isLegacySoundOff = mAudioFormat.isDefault();
        if (isLegacySoundOff) {
            mAudioFormat = getDefaultAudioFormat();
        }
        mSubtitleFormat = Helpers.firstNonNull(ExoFormatItem.from(Helpers.parseStr(split, 11)), getDefaultSubtitleFormat());
        mVideoBufferType = Helpers.parseInt(split, 12, PlayerEngine.BUFFER_MEDIUM);
        mSubtitleStyleIndex = Helpers.parseInt(split, 13, yellowOnSemiBgSubIdx);
        mResizeMode = Helpers.parseInt(split, 14, PlayerEngine.RESIZE_MODE_DEFAULT);
        mSpeed = Helpers.parseFloat(split, 15, 1.0f);
        mIsAfrEnabled = Helpers.parseBoolean(split, 16, false);
        mIsAfrFpsCorrectionEnabled = Helpers.parseBoolean(split, 17, true);
        mIsAfrResSwitchEnabled = Helpers.parseBoolean(split, 18, false);
        // old afr delay sec was there
        int audioDelayMs = Helpers.parseInt(split, 20, 0);
        mAudioDelayMs = isAudioDelayInRange(audioDelayMs) ? audioDelayMs : 0;
        mIsAllSpeedEnabled = Helpers.parseBoolean(split, 21, false);
        // repeat mode was here
        // didn't remember what was there
        mIsLegacyCodecsForced = Helpers.parseBoolean(split, 24, false);
        mSleepTimerHours = Helpers.parseFloat(split, 25, 0);
        // old player tweaks
        mIsQualityInfoEnabled = Helpers.parseBoolean(split, 28, true);
        mIsSpeedPerVideoEnabled = Helpers.parseBoolean(split, 29, false);
        mAspectRatio = Helpers.parseFloat(split, 30, PlayerEngine.ASPECT_RATIO_DEFAULT);
        mIsGlobalClockEnabled = Helpers.parseBoolean(split, 31, true);
        mIsTimeCorrectionEnabled = Helpers.parseBoolean(split, 32, true);
        mIsGlobalEndingTimeEnabled = Helpers.parseBoolean(split, 33, true);
        mIsEndingTimeEnabled = Helpers.parseBoolean(split, 34, false);
        mIsDoubleRefreshRateEnabled = Helpers.parseBoolean(split, 35, true);
        mIsSeekConfirmPlayEnabled = Helpers.parseBoolean(split, 36, false);
        mSeekIncrementMs = Helpers.parseInt(split, 37, 10_000);
        // old subs size px
        mSubtitleScale = Helpers.parseFloat(split, 39, 1.0f);
        mPlayerVolume = Helpers.parseFloat(split, 40, 1.0f);
        mIsTooltipsEnabled = Helpers.parseBoolean(split, 41, true);
        mSubtitlePosition = Helpers.parseFloat(split, 42, 0.1f);
        mIsNumberKeySeekEnabled = Helpers.parseBoolean(split, 43, true);
        mIsSkip24RateEnabled = Helpers.parseBoolean(split, 44, false);
        mAfrPauseMs = Helpers.parseInt(split, 45, 0);
        mIsLiveChatEnabled = Helpers.parseBoolean(split, 46, false);
        mLastSubtitleFormats = Helpers.parseList(split, 47, ExoFormatItem::from);
        mLastSpeed = Helpers.parseFloat(split, 48, 1.0f);
        mRotationAngle = Helpers.parseInt(split, 49, 0);
        mZoomPercents = Helpers.parseInt(split, 50, -1);
        mPlaybackMode = Helpers.parseInt(split, 51, PlayerConstants.PLAYBACK_MODE_ALL);
        mAudioLanguage = Helpers.parseStr(split, 52, LocaleUtility.getCurrentLanguage(mPrefs.getContext()));
        mSubtitleLanguage = Helpers.parseStr(split, 53, LocaleUtility.getCurrentLanguage(mPrefs.getContext()));
        mEnabledSubtitlesPerChannel = Helpers.parseStrList(split, 54);
        mIsSubtitlesPerChannelEnabled = Helpers.parseBoolean(split, 55, true);
        mIsSpeedPerChannelEnabled = Helpers.parseBoolean(split, 56, true);
        String[] speeds = Helpers.parseArray(split, 57);
        mPitch = Helpers.parseFloat(split, 58, 1.0f);
        mIsSkipShortsEnabled = Helpers.parseBoolean(split, 59, false);
        mLastAudioLanguages = Helpers.parseStrList(split, 60);
        mIsVideoFlipEnabled = Helpers.parseBoolean(split, 61, false);
        mIsAudioDelayEnabled = Helpers.parseBoolean(split, 62, false);
        mIsSoundOff = Helpers.parseBoolean(split, 63, isLegacySoundOff);
        mIsVideoOff = Helpers.parseBoolean(split, 64, isLegacyVideoOff);
        mSeekUiHideTimeoutMs = Helpers.parseInt(split, 65, SEEK_UI_HIDE_SAME_AS_CONTROLS);
        mMinVideoHeight = Helpers.parseInt(split, 66, MIN_VIDEO_HEIGHT_DEFAULT);
        mOldAutoCodecOrder = split != null && split.length > OLD_AUTO_CODEC_ORDER_INDEX ? split[OLD_AUTO_CODEC_ORDER_INDEX] : null;
        mAutoEdits = 0; // another account's
        restoreAuto();
        mAfrKeepMode.read(mIsSameAccount);
        mAfrSkipRates.read(mIsSameAccount);
        mAutoAudio.read(mIsSameAccount);
        mAudioCopies.read(mIsSameAccount);
        moveAudioVariant();

        if (speeds != null) {
            for (String speedSpec : speeds) {
                SpeedItem item = SpeedItem.fromString(speedSpec);
                mSpeeds.put(item.channelId, item);
            }
        }

        if (!mIsAllSpeedEnabled) {
            mSpeed = 1.0f;
        }

        if (mSubtitleStyleIndex >= mSubtitleStyles.size()) {
            mSubtitleStyleIndex = yellowOnSemiBgSubIdx;
        }

        mUnreadGuard.onRestored();
    }

    private void readUnreadState() {
        restoreKeepingAutoEdits(() -> restoreStateAgain("couldn't be read before"));
        replaceUnplayablePreset();
        onDataChange();
    }

    public void persistNow() {
        mPersistStateInt.post();
    }

    private void persistState() {
        onDataChange();
        mPersistStateInt.post();
    }

    private void persistStateInt() {
        readAutoAgain();
        mAfrKeepMode.saveEdits();
        mAfrSkipRates.saveEdits();
        mAutoAudio.saveEdits();
        mAudioCopies.saveEdits();

        if (mUnreadGuard.readBeforeSave()) {
            mPrefs.setProfileData(VIDEO_PLAYER_DATA, getState());
        }
    }

    private String getState() {
        String data = Helpers.mergeData(mOKButtonBehavior, mUiHideTimeoutSec, null,
                mSeekPreviewMode, mIsSeekConfirmPauseEnabled, mIsClockEnabled, mIsRemainingTimeEnabled, mBackgroundMode, null,
                mVideoFormat, mAudioFormat, mSubtitleFormat, mVideoBufferType, mSubtitleStyleIndex, mResizeMode, mSpeed,
                mIsAfrEnabled, mIsAfrFpsCorrectionEnabled, mIsAfrResSwitchEnabled, null, mAudioDelayMs, mIsAllSpeedEnabled, null, null,
                mIsLegacyCodecsForced, mSleepTimerHours, null, null, mIsQualityInfoEnabled, mIsSpeedPerVideoEnabled, mAspectRatio,
                mIsGlobalClockEnabled, mIsTimeCorrectionEnabled, mIsGlobalEndingTimeEnabled, mIsEndingTimeEnabled, mIsDoubleRefreshRateEnabled,
                mIsSeekConfirmPlayEnabled, mSeekIncrementMs, null, mSubtitleScale, mPlayerVolume, mIsTooltipsEnabled, mSubtitlePosition,
                mIsNumberKeySeekEnabled, mIsSkip24RateEnabled, mAfrPauseMs, mIsLiveChatEnabled, mLastSubtitleFormats, mLastSpeed, mRotationAngle,
                mZoomPercents, mPlaybackMode, mAudioLanguage, mSubtitleLanguage, mEnabledSubtitlesPerChannel, mIsSubtitlesPerChannelEnabled,
                mIsSpeedPerChannelEnabled, Helpers.mergeArray(mSpeeds.values().toArray()), mPitch, mIsSkipShortsEnabled, mLastAudioLanguages,
                mIsVideoFlipEnabled, mIsAudioDelayEnabled, mIsSoundOff, mIsVideoOff, mSeekUiHideTimeoutMs, mMinVideoHeight
        );

        // FIX (fork): not moved yet, its new file can't be read: dropped from here, it'd be lost
        if (mIsAutoUnread && mOldAutoCodecOrder != null) {
            data = Helpers.mergeData(data, mOldAutoCodecOrder);
        }

        return data;
    }

    @Override
    public void onProfileChanged() {
        restoreStateAgain("account changed");
        clearKeptModeIfOff();
        // Once every listener has read the new profile: PlayerTweaksData, and its unlock, may come after this one
        Utils.post(mReplaceUnplayablePreset);
    }

    /**
     * FIX (fork): its changes not saved yet stay (see readAutoAgain)
     */
    @Override
    public void onProfileSelectedAgain() {
        restoreKeepingAutoEdits(this::onProfileChanged);
    }

    /**
     * FIX: the mode kept after the player is the app's, the AFR and the keep option the account's: another account's with either off
     * left the app's screens in the video's mode till a video played. On the main thread: the windows are changed (the account may
     * change on another).
     */
    private void clearKeptModeIfOff() {
        Utils.post(() -> {
            ModeSyncManager modeSyncManager = ModeSyncManager.instance();

            if (!mIsAfrEnabled || !isAfrKeepModeEnabled()) {
                modeSyncManager.clearKeptMode();
            } else {
                // FIX: or a mode below this account's lowest rate kept, or of a refresh rate it skips
                modeSyncManager.clearKeptModeIfNotKept(getAfrKeepModeMinRate(), getAfrSkipRefreshRates());
            }
        });
    }

    @Override
    public void persistPendingData() {
        mPersistStateInt.flush();
        // FIX (fork): no save waits for the ones changed while they couldn't be read
        mUnreadGuard.readBeforeSave();
        readAutoAgain();
        mAfrKeepMode.saveEdits();
        mAfrSkipRates.saveEdits();
        mAutoAudio.saveEdits();
        mAudioCopies.saveEdits();
    }

    @Override
    public void onProfileDataSynced(Set<String> keys) {
        // The AFR's settings and the audio format are the device's, not synced (see SyncedSettings): nor are AFR_KEEP_MODE_DATA,
        // AFR_SKIP_RATES_DATA and AUDIO_COPIES_DATA
        if (keys.contains(VIDEO_PLAYER_DATA)) {
            // The same account's: its changes not saved yet stay
            restoreKeepingAutoEdits(() -> restoreStateAgain("settings synced"));
            // The same profile, its unlock already read (and not synced, see SyncedSettings)
            replaceUnplayablePreset();
            onDataChange();
        }
    }
}
