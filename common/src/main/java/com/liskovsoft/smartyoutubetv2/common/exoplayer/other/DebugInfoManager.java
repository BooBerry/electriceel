package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.ActivityManager;
import android.annotation.TargetApi;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.os.Build;
import android.os.SystemClock;
import android.graphics.Color;
import android.graphics.Paint;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.Build.VERSION;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.util.Pair;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.ExoPlaybackException;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.PlaybackParameters;
import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.util.MimeTypes;
import com.google.android.exoplayer2.SimpleExoPlayer;
import com.google.android.exoplayer2.Timeline;
import com.google.android.exoplayer2.decoder.DecoderCounters;
import com.google.android.exoplayer2.mediacodec.MediaCodecInfo;
import com.google.android.exoplayer2.source.TrackGroupArray;
import com.google.android.exoplayer2.source.dash.manifest.DashManifest;
import com.google.android.exoplayer2.source.sabr.manifest.SabrManifest;
import com.google.android.exoplayer2.trackselection.TrackSelection;
import com.google.android.exoplayer2.trackselection.TrackSelectionArray;
import com.google.android.exoplayer2.video.MediaCodecVideoRenderer;
import com.liskovsoft.sharedutils.helpers.AppInfoHelpers;
import com.liskovsoft.sharedutils.helpers.DeviceHelpers;
import com.liskovsoft.sharedutils.helpers.FileHelpers;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.sharedutils.querystringparser.UrlQueryStringFactory;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.LiveBufferController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.LiveEdge;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers.SecondSubtitlesController;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.AutoFrameRateHelper;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.DisplayHolder.Mode;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.UhdHelper;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.AfrStatus;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.controller.ExoPlayerController;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.ExoUtils;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.app.models.AppInfo;
import com.liskovsoft.youtubeapi.common.helpers.AppClient;
import com.liskovsoft.youtubeapi.service.internal.MediaServiceData;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

// NOTE: original file taken from
// https://github.com/google/ExoPlayer/blob/release-v2/library/ui/src/main/java/com/google/android/exoplayer2/ui/DebugTextViewHelper.java

/**
 * A helper class for periodically updating a {@link TextView} with debug information obtained from
 * a {@link SimpleExoPlayer}.
 */
public final class DebugInfoManager implements Runnable, Player.EventListener {
    private static final String TAG = DebugInfoManager.class.getSimpleName();
    private static final int REFRESH_INTERVAL_MS = 1000;
    /**
     * The disk cache's size is read at most this often, on a thread of the pool (see #readCacheSizeIfDue)
     */
    private static final long CACHE_SIZE_INTERVAL_MS = 30_000;
    private static final String NOT_AVAILABLE = "none";
    private static final String DISABLED = "Disabled";
    private static final String DISPLAY_ROW = "UI resolution / DPI";
    private static final long MB = 1024 * 1024;
    private static final double GB = 1024.0 * 1024 * 1024;
    /**
     * How much smaller the text is made each try till the rows fit the screen (see fitTextSize), in pixels
     */
    private static final float TEXT_SIZE_STEP_PX = 0.5f;
    /**
     * The text's size when the rows fit (see R.dimen.debug_text_size), in pixels: made smaller when they don't (see fitTextSize)
     */
    private final float mTextSize;

    private final SimpleExoPlayer mPlayer;
    private final ViewGroup mDebugViewGroup;
    private final ExoPlayerInitializer mPlayerInitializer;
    private final Context mContext;
    /**
     * The disk cache's size, -1 till it's read (see #readCacheSizeIfDue)
     */
    private volatile long mCacheSizeMb = -1;
    private volatile boolean mIsCacheSizeReading;
    private long mCacheSizeReadMs = -1;

    private boolean mStarted;
    private LinearLayout column1;
    private LinearLayout column2;
    private UhdHelper mUhdHelper;
    @Nullable
    private MediaCodecVideoRenderer mVideoRenderer;
    /**
     * Of the player: its video and its subtitles (see setPlayerController). Null when not known.
     */
    @Nullable
    private ExoPlayerController mPlayerController;
    /**
     * Read once each time the overlay is shown (see create), not at each refresh: the user's "Match content frame rate" (-1 if not
     * known), and whether a mode of the display has seamless rates (see UhdHelper#hasSeamlessRates). Android 12+.
     */
    private int mMatchContentPreference = -1;
    private boolean mHasSeamlessRates;
    /**
     * The display's mode as the overlay read it last (see updateDisplayInfo), for the AFR status too: not read again for it
     */
    @Nullable
    private Mode mCurrentMode;
    private final List<Pair<String, String>> mVideoInfo = new ArrayList<>();
    private final List<Pair<String, String>> mDisplayInfo = new ArrayList<>();
    /**
     * The rows that had a value since the overlay is shown (see isRowShown)
     */
    private final Set<String> mShownRows = new HashSet<>();
    /**
     * Each value on its own row, also one that isn't known: the overlay as upstream has it (see PlayerTweaksData#isFullStatsEnabled)
     */
    private boolean mIsFull;

    /**
     * @param debugViewGroup The container that should be updated to display the information.
     * @param player      The {@link SimpleExoPlayer} from which debug information should be obtained.
     * @param playerInitializer The {@link ExoPlayerInitializer} from which debug information should be obtained.
     */
    public DebugInfoManager(ViewGroup debugViewGroup, SimpleExoPlayer player, ExoPlayerInitializer playerInitializer) {
        mContext = debugViewGroup.getContext();
        mDebugViewGroup = debugViewGroup;
        mPlayer = player;
        mPlayerInitializer = playerInitializer;
        mTextSize = mContext.getResources().getDimension(R.dimen.debug_text_size);
        inflate();
    }

    private void inflate() {
        mDebugViewGroup.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(mContext);
        inflater.inflate(R.layout.debug_view, mDebugViewGroup, true);
        column1 = mDebugViewGroup.findViewById(R.id.debug_view_column1);
        column2 = mDebugViewGroup.findViewById(R.id.debug_view_column2);
    }

    /**
     * The video renderer of the player, for what its surface tells the display (see appendAfrInfo). Null when not known.
     */
    public void setVideoRenderer(@Nullable MediaCodecVideoRenderer renderer) {
        mVideoRenderer = renderer;
    }

    /**
     * The controller of the player, for its video's id and the subtitles it shows (see appendVideoId, appendSubtitles). Null when not
     * known.
     */
    public void setPlayerController(@Nullable ExoPlayerController controller) {
        mPlayerController = controller;
    }

    public void show(boolean show) {
        if (show) {
            create();
        } else {
            destroy();
        }
    }

    public boolean isShown() {
        return mStarted;
    }

    /**
     * Starts periodic updates of the {@link TextView}. Must be called from the application's main
     * thread.
     */
    private void create() {
        if (mStarted) {
            return;
        }

        mStarted = true;
        mShownRows.clear();
        mDebugViewGroup.setVisibility(View.VISIBLE);
        mUhdHelper = new UhdHelper(mContext);
        // FIX: read from the system once, not each second while the overlay shows
        if (VERSION.SDK_INT >= 31) {
            mMatchContentPreference = getMatchContentFrameRatePreference();
            mHasSeamlessRates = mUhdHelper.hasSeamlessRates();
        }
        mPlayer.addListener(this);
        updateAndPost();
    }

    /**
     * Stops periodic updates of the {@link TextView}. Must be called from the application's main
     * thread.
     */
    private void destroy() {
        if (!mStarted) {
            return;
        }

        mStarted = false;
        mDebugViewGroup.setVisibility(View.GONE);
        mPlayer.removeListener(this);
        mDebugViewGroup.removeCallbacks(this);
        mUhdHelper = null;
        mCurrentMode = null;
    }

    // Player.EventListener implementation.

    @Override
    public void onLoadingChanged(boolean isLoading) {
        // NOP
    }

    @Override
    public void onPlayerStateChanged(boolean playWhenReady, int playbackState) {
        // NOP
    }

    @Override
    public void onRepeatModeChanged(int repeatMode) {
        // NOP
    }

    @Override
    public void onPositionDiscontinuity(int reason) {
        // NOP
    }

    @Override
    public void onPlaybackParametersChanged(PlaybackParameters playbackParameters) {
        // NOP
    }

    @Override
    public void onTimelineChanged(Timeline timeline, Object manifest, int reason) {
        // Do nothing.
    }

    @Override
    public void onPlayerError(ExoPlaybackException error) {
        // Do nothing.
    }

    @Override
    public void onTracksChanged(TrackGroupArray tracks, TrackSelectionArray selections) {
        // NOP
    }

    // Runnable implementation.

    @Override
    public void run() {
        updateAndPost();
    }

    // Private methods.

    @SuppressLint("SetTextI18n")
    private void updateAndPost() {
        column1.removeAllViews();
        column2.removeAllViews();

        mIsFull = PlayerTweaksData.instance(mContext).isFullStatsEnabled();
        updateRareChangedValues();

        // FIX (fork): a row whose value isn't known isn't there (see isRowShown), e.g. a box without a boot resolution. One that had a
        // value stays, "none" (e.g. no formats while the next video loads): rows that came and went moved the ones under them.
        // Only short values share a row: together no wider than the widest of the others. Not so in the full overlay (see mIsFull).
        appendVideoId();
        appendVideoInfo();
        appendRuntimeInfo();
        appendPlayerState();
        appendDisplayInfo();
        //appendPlayerWindowIndex();
        appendVersion();
        appendDeviceName();
        appendMemoryInfo();
        //appendWebViewInfo();
        //appendClientType();
        appendWebClientInfo();
        appendPlayerVersion();
        appendAccountInfo();
        // Near the end: turning the AFR on or off moves no row above
        appendAfrInfo();
        // Last: they're there only while subtitles show, and turning them on or off moves no other row
        appendSubtitles();
        // E.g. the AFR's rows on Android 14 with subtitles: 35 rows, where 32 fit
        fitTextSize();

        // Schedule next update
        mDebugViewGroup.removeCallbacks(this);
        mDebugViewGroup.postDelayed(this, REFRESH_INTERVAL_MS);
    }

    private void updateRareChangedValues() {
        updateVideoInfo();
        updateDisplayInfo();
    }

    /**
     * The video's id, e.g. dQw4w9WgXcQ, as the player has it (see ExoPlayerController#getVideo)
     */
    private void appendVideoId() {
        Video video = mPlayerController != null ? mPlayerController.getVideo() : null;
        appendRow("Video id", video != null && video.videoId != null ? video.videoId : NOT_AVAILABLE);
    }

    private void appendVideoInfo() {
        for (Pair<String, String> pair : mVideoInfo) {
            appendRow(pair.first, pair.second);
        }
    }

    /**
     * Told without formats too (e.g. while the next video loads, or a start buffers): "none" for what isn't known. The rows
     * went when the video's or the audio's format wasn't known, and the rows under them moved up.
     */
    private void updateVideoInfo() {
        mVideoInfo.clear();

        Format video = mPlayer.getVideoFormat();
        Format audio = mPlayer.getAudioFormat();

        mVideoInfo.add(new Pair<>("Video resolution", video != null ? getVideoResolution(video) : NOT_AVAILABLE));
        mVideoInfo.add(new Pair<>("Video / Audio codecs", describeCodec(video) + " / " + describeCodec(audio)));
        mVideoInfo.add(new Pair<>("Video / Audio container",
                describeContainer(mPlayer, C.TRACK_TYPE_VIDEO) + " / " + describeContainer(mPlayer, C.TRACK_TYPE_AUDIO)));
        mVideoInfo.add(new Pair<>("Video / Audio bitrate", String.format(
                "%s / %s",
                video != null ? toHumanReadable(video.bitrate) : NOT_AVAILABLE,
                audio != null ? toHumanReadable(audio.bitrate) : NOT_AVAILABLE
        )));
        // Aspect info is not valid since we're using custom views
        //String par = video.pixelWidthHeightRatio == Format.NO_VALUE ||
        //        video.pixelWidthHeightRatio == 1f ?
        //        DEFAULT : String.format(Locale.US, "%.02f", video.pixelWidthHeightRatio);
        //mVideoInfo.add(new Pair<>("Aspect Ratio", par));
        String videoCodecName = video != null ? getVideoDecoderNameV2() : null;
        mVideoInfo.add(new Pair<>("Video decoder name", videoCodecName != null ? videoCodecName : NOT_AVAILABLE));
        mVideoInfo.add(new Pair<>("Audio sample rate / channels", String.format(Locale.US, "%s / %s",
                audio != null && audio.sampleRate != Format.NO_VALUE ? audio.sampleRate + " Hz" : NOT_AVAILABLE,
                audio != null && audio.channelCount != Format.NO_VALUE ? String.valueOf(audio.channelCount) : NOT_AVAILABLE)));
        //mVideoInfo.add(new Pair<>("Hardware accelerated", String.valueOf(DeviceHelpers.isHardwareAccelerated(videoCodecName))));

        //String transferFunction = getColorTransferString(video.colorInfo.colorTransfer);
        //if (!transferFunction.equals(NOT_AVAILABLE)) {
        //    mVideoInfo.add(new Pair<>("Transfer function", transferFunction));
        //}
        //String colorSpace = getColorSpaceString(video.colorInfo.colorSpace);
        //if (!colorSpace.equals(NOT_AVAILABLE)) {
        //    mVideoInfo.add(new Pair<>("Color space", colorSpace));
        //}

        String colors = NOT_AVAILABLE;

        // A format without color info: "none", not a row less
        if (video != null && video.colorInfo != null) {
            String transferFunction = getColorTransferString(video.colorInfo.colorTransfer);
            String colorSpace = getColorSpaceString(video.colorInfo.colorSpace);
            String colorRange = getColorRangeString(video.colorInfo.hdrStaticInfo);
            colors = transferFunction + " / " + colorSpace + " / " + colorRange;
        }

        mVideoInfo.add(new Pair<>("Transfer / Space / Range", colors));
    }

    /**
     * E.g. "x-vnd.on2.vp9(315)", "opus(251)": "none" without a format
     */
    private String describeCodec(@Nullable Format format) {
        return format != null ? getFormatMimeType(format) + "(" + getFormatId(format) + ")" : NOT_AVAILABLE;
    }

    /**
     * E.g. "webm", "mp4", "hls": the track selected tells it, and its reader is chosen by it. The format playing doesn't have it.
     */
    @VisibleForTesting
    static String describeContainer(Player player, int trackType) {
        TrackSelectionArray selections = player.getCurrentTrackSelections();

        for (int i = 0; i < selections.length && i < player.getRendererCount(); i++) {
            TrackSelection selection = selections.get(i);

            if (selection == null || player.getRendererType(i) != trackType) {
                continue;
            }

            String mimeType = selection.getSelectedFormat().containerMimeType;

            if (mimeType != null) {
                return MimeTypes.APPLICATION_M3U8.equals(mimeType) ? "hls" : mimeType.substring(mimeType.indexOf('/') + 1);
            }
        }

        return NOT_AVAILABLE;
    }

    /**
     * The row without a video renderer's counters too (e.g. while the next video loads): its frames "none" then
     */
    private void appendRuntimeInfo() {
        DecoderCounters counters = mPlayer.getVideoDecoderCounters();
        String frames = NOT_AVAILABLE + " / " + NOT_AVAILABLE;

        if (counters != null) {
            counters.ensureUpdated();
            frames = counters.droppedBufferCount + " / " + counters.renderedOutputBufferCount;
        }

        long bufferSec = (mPlayer.getBufferedPosition() - mPlayer.getCurrentPosition()) / 1_000;

        if (mIsFull) {
            appendRow("Dropped / Rendered frames", counters != null ? frames : NOT_AVAILABLE);
            appendRow("Buffer size (seconds)", String.valueOf(bufferSec));
        } else {
            // E.g. 0 / 17104 / 3s
            appendRow("Dropped / Rendered / Buffer", frames + " / " + bufferSec + "s");
        }

        appendLiveInfo();
    }

    /**
     * On a live stream only: its latency mode, and how far behind live it plays beside the Live stream buffer in use (see LiveEdge). Under
     * it, once it stalled, how many times and why (see LiveBufferController).
     */
    private void appendLiveInfo() {
        Video video = mPlayerController != null ? mPlayerController.getVideo() : null;

        if (video == null || !video.isLive) {
            return;
        }

        String latency = LiveEdge.getLatency();
        long durationMs = mPlayer.getDuration();
        appendRow("Live (Type / Now / Set)", (latency != null ? latency : NOT_AVAILABLE) + " / "
                + (durationMs > 0 ? LiveEdge.describeBehind(durationMs, mPlayer.getCurrentPosition(),
                PlayerTweaksData.instance(mContext).getLiveBufferMs()) : NOT_AVAILABLE));

        String stalls = LiveBufferController.getStalls();

        if (stalls != null) {
            appendRow("Live stalls (Count / Last)", stalls);
        }
    }

    private void appendPlayerState() {
        //appendRow("Player paused", !mPlayer.getPlayWhenReady());

        String state;
        switch (mPlayer.getPlaybackState()) {
            case Player.STATE_BUFFERING:
                state = "buffering";
                break;
            case Player.STATE_ENDED:
                state = "ended";
                break;
            case Player.STATE_IDLE:
                state = "idle";
                break;
            case Player.STATE_READY:
                state = "ready";
                break;
            default:
                state = "unknown";
                break;
        }
        //appendRow("Playback state", state);
        float boost = mPlayerInitializer.getVolumeBoost();
        float volume = PlayerData.instance(mContext).getPlayerVolume();
        String normalized = Helpers.formatFloat(boost * mPlayer.getVolume());

        if (mIsFull) {
            appendRow("Playback info", String.format("paused=%s, state=%s", !mPlayer.getPlayWhenReady(), state));
            appendRow("Volume", String.format("original=%s, normalized=%s", volume, normalized));
        } else {
            // E.g. "playing, ready / 1.0 / 0.85"
            appendRow("Playback / Volume", String.format("%s, %s / %s / %s", mPlayer.getPlayWhenReady() ? "playing" : "paused", state,
                    volume, normalized));
        }
    }

    /**
     * E.g. "3840x2160@59.94 / 320", and the id of the display's mode and how many it has, e.g. "1264 / 33"
     */
    private void updateDisplayInfo() {
        mDisplayInfo.clear();
        String dpi = String.valueOf(Helpers.getDeviceDpi(mContext));

        if (mUhdHelper == null) {
            addUiResolution(NOT_AVAILABLE, dpi);
            return;
        }

        Mode currentMode = mUhdHelper.getCurrentMode();
        mCurrentMode = currentMode;
        Mode[] supportedModes = mUhdHelper.getSupportedModes();

        String bootResolution = AppPrefs.instance(mContext).getBootResolution();

        String modeId = currentMode != null ? String.valueOf(currentMode.getModeId()) : NOT_AVAILABLE;
        String modeLength = supportedModes != null ? String.valueOf(supportedModes.length) : NOT_AVAILABLE;
        addUiResolution(currentMode == null ? NOT_AVAILABLE : mIsFull ? UhdHelper.toResolution(currentMode)
                : describeResolution(currentMode.getPhysicalWidth(), currentMode.getPhysicalHeight(), currentMode.getRefreshRate()), dpi);
        mDisplayInfo.add(new Pair<>("Boot resolution", bootResolution != null ? bootResolution : NOT_AVAILABLE));
        mDisplayInfo.add(new Pair<>("Display mode (ID / Length)", modeId + " / " + modeLength));
    }

    private void addUiResolution(String resolution, String dpi) {
        if (mIsFull) {
            mDisplayInfo.add(new Pair<>("Display DPI", dpi));
            mDisplayInfo.add(new Pair<>("UI resolution", resolution));
        } else {
            mDisplayInfo.add(new Pair<>(DISPLAY_ROW, resolution + " / " + dpi));
        }
    }

    /**
     * E.g. 3840x2160@60 of a mode of 60.000004 Hz, 3840x2160@59.94 of 59.940063
     */
    @VisibleForTesting
    static String describeResolution(int width, int height, float refreshRate) {
        return width + "x" + height + "@" + new DecimalFormat("#.###", DecimalFormatSymbols.getInstance(Locale.US)).format(refreshRate);
    }

    /**
     * The auto frame rate (AFR): the way the display is to follow the video (see AfrStatus), what the app's mode switching last did,
     * what the video surface told the display, and whether the display follows the video now: its refresh rate a whole multiple of
     * the frame rate the video plays at. No row with the AFR turned off (its status alone in the full
     * overlay): the app does nothing for the display then.
     */
    private void appendAfrInfo() {
        if (!PlayerData.instance(mContext).isAfrEnabled()) {
            if (mIsFull) {
                appendRow("AFR status", DISABLED);
            }

            return;
        }

        String match = getAfrMatch();
        appendRow("AFR status", match != null ? match : NOT_AVAILABLE);

        boolean isSurfaceFrameRateUsable = VERSION.SDK_INT < 31
                || AfrStatus.isSurfaceFrameRateUsable(mMatchContentPreference, mHasSeamlessRates);
        String backend = AfrStatus.describeBackend(AfrStatus.getBackend(), isSurfaceFrameRateUsable);
        appendRow("AFR backend", backend != null ? backend : NOT_AVAILABLE);

        if (VERSION.SDK_INT >= 31) {
            appendRow("Match content frame rate", AfrStatus.describeMatchContentPreference(mMatchContentPreference));
        }

        // FIX: always there, as the rows below it: they moved down and back with each switch
        String modeSwitch = AfrStatus.getModeSwitch();
        appendRow("AFR mode switch", modeSwitch != null ? modeSwitch : "None");

        // 59.94 or 60 fps: YouTube tells both as 60 (see FrameRateMeter)
        String frameRate = getAfrFrameRate();
        appendRow("AFR frame rate", frameRate != null ? frameRate : NOT_AVAILABLE);

        MediaCodecVideoRenderer renderer = mVideoRenderer;

        // The app tells the surface its frame rate on Android 12+ only (see AutoFrameRateController#getFrameRateHint). Only for a
        // seamless switch, which can't be made without seamless rates or with "Match content frame rate" Never: "Not used" then.
        if (VERSION.SDK_INT >= 31) {
            String surfaceFrameRate;

            if (!isSurfaceFrameRateUsable) {
                // FIX: a call Android refused is told all the same: it was "Not used"
                surfaceFrameRate = renderer != null && renderer.isSurfaceFrameRateFailed() ? AfrStatus.describeSurfaceFrameRate(
                        renderer.getSurfaceFrameRate(), renderer.getSurfaceFrameRateStrategy(), true) : "Not used";
            } else if (renderer != null) {
                surfaceFrameRate = AfrStatus.describeSurfaceFrameRate(renderer.getSurfaceFrameRate(),
                        renderer.getSurfaceFrameRateStrategy(), renderer.isSurfaceFrameRateFailed());
            } else {
                surfaceFrameRate = NOT_AVAILABLE;
            }

            appendRow("Surface frame rate", surfaceFrameRate);
        }

        // Android 14+ ignores the window's mode while a panel over the player closes: its refresh rate keeps the display's (see
        // UhdHelper#syncPreferredRefreshRate)
        Activity activity = VERSION.SDK_INT >= 34 ? Utils.findActivity(mContext) : null;

        if (activity != null) {
            WindowManager.LayoutParams params = activity.getWindow().getAttributes();

            // No mode asked for: nothing to keep
            if (mIsFull || params.preferredDisplayModeId != 0) {
                appendRow("Rate when panels close", AfrStatus.describePanelRefreshRate(params.preferredDisplayModeId,
                        params.preferredRefreshRate));
            }
        }
    }

    /**
     * The user's "Match content frame rate" (Android 12+), -1 if not known. Read as the overlay is shown, not on the playback path.
     */
    @TargetApi(31)
    private int getMatchContentFrameRatePreference() {
        try {
            DisplayManager displayManager = (DisplayManager) mContext.getSystemService(Context.DISPLAY_SERVICE);
            return displayManager != null ? displayManager.getMatchContentFrameRateUserPreference() : -1;
        } catch (RuntimeException e) {
            return -1;
        }
    }

    /**
     * See AfrStatus#describeFrameRate
     */
    @Nullable
    private String getAfrFrameRate() {
        Format video = mPlayer.getVideoFormat();

        return video != null ? AfrStatus.describeFrameRate(video.frameRate, getMeasuredFrameRate(video),
                PlayerData.instance(mContext).isAfrFpsCorrectionEnabled()) : null;
    }

    /**
     * Timed from the video's frames (see FrameRateMeter): 0 if not known, -1 if not timed
     */
    private float getMeasuredFrameRate(Format video) {
        FrameRateMeter meter = FrameRateMeter.of(mVideoRenderer);

        return meter != null ? meter.getFrameRate(video.id, video.frameRate) : -1;
    }

    /**
     * See AfrStatus#describeMatch. The frame rate as the AFR takes it (timed from the frames, or corrected if the user turned the fps
     * correction on, see AutoFrameRateHelper#getPlayFrameRate), at the playback speed.<br/>
     * FIX: the display's mode as read for the rows above (see mCurrentMode), not read from the system a second time each second
     */
    @Nullable
    private String getAfrMatch() {
        Format video = mPlayer.getVideoFormat();
        Mode mode = mCurrentMode;

        if (video == null || mode == null || !(video.frameRate > 0)) {
            return null;
        }

        float frameRate = AutoFrameRateHelper.getPlayFrameRate(video.frameRate, getMeasuredFrameRate(video),
                PlayerData.instance(mContext).isAfrFpsCorrectionEnabled()) * mPlayer.getPlaybackParameters().speed;

        return AfrStatus.describeMatch(frameRate, mode.getRefreshRate());
    }

    private void appendDisplayInfo() {
        for (Pair<String, String> pair : mDisplayInfo) {
            appendRow(pair.first, pair.second);
        }
    }

    private void appendPlayerWindowIndex() {
        appendRow("Window index", mPlayer.getCurrentWindowIndex());
    }

    private void appendVersion() {
        //appendRow("ExoPlayer version", ExoPlayerLibraryInfo.VERSION);
        String engine = getEngineLabel(Utils.getEffectiveNetworkEngine(mContext));
        String protocol;
        Object manifest = mPlayer.getCurrentManifest();
        if (manifest == null) {
            protocol = "NONE";
        } else if (manifest instanceof DashManifest) {
            protocol = "DASH";
        } else if (manifest instanceof SabrManifest) {
            protocol = "SABR";
        } else {
            protocol = "HLS";
        }

        if (mIsFull) {
            appendRow("ExoPlayer", "engine=" + engine + ", protocol=" + protocol);
            appendRow("Network", getNetworkType());
        } else {
            // E.g. OkHttp / SABR / IPv4/IPv6
            appendRow("Engine / Protocol / Network", engine + " / " + protocol + " / " + getNetworkType());
        }

        //appendRow("Cronet version", ApiVersion.getCronetVersion());
        //appendRow("OkHttp version", Version.userAgent());
        String appVersion = AppInfoHelpers.getAppVersionName(mContext);
        String appName = mContext.getString(R.string.app_name);

        if (mIsFull) {
            appendRow(appName + " version", appVersion);
        } else {
            // E.g. 33.07.2 / 14 (34)
            appendRow(appName + " / Android", (appVersion != null ? appVersion : NOT_AVAILABLE) + " / " + VERSION.RELEASE
                    + " (" + VERSION.SDK_INT + ")");
        }
    }

    /**
     * Without IPv6 the engine is OkHttp too: that IPv6 is off is told by the network after it (see getNetworkType), not after the engine's name
     */
    private static String getEngineLabel(String engineId) {
        switch (engineId) {
            case Utils.NETWORK_ENGINE_OKHTTP_NO_IPV6:
            case Utils.NETWORK_ENGINE_OKHTTP:
                return "OkHttp";
            case Utils.NETWORK_ENGINE_CRONET:
                return "Cronet";
            default:
                return "Default";
        }
    }

    /**
     * IPv4, IPv6 or IPv4/IPv6: the kinds of address the device has on its network (a VPN's while it's on), not counting loopback and
     * link-local ones. IPv4 only when the player is on OkHttp and IPv6 didn't connect this app run (see OkHttpManager#isIpv6Disabled):
     * its lookups give IPv4 only then, the other engines' don't. "none" without a network.
     */
    private String getNetworkType() {
        LinkProperties properties = getActiveLinkProperties();

        if (properties == null) {
            return NOT_AVAILABLE;
        }

        boolean hasIpv4 = false;
        boolean hasIpv6 = false;

        for (LinkAddress linkAddress : properties.getLinkAddresses()) {
            InetAddress address = linkAddress.getAddress();

            if (address == null || address.isLoopbackAddress() || address.isLinkLocalAddress()) {
                continue;
            }

            hasIpv4 |= address instanceof Inet4Address;
            hasIpv6 |= address instanceof Inet6Address;
        }

        if (Utils.NETWORK_ENGINE_OKHTTP_NO_IPV6.equals(Utils.getEffectiveNetworkEngine(mContext))) {
            return "IPv4";
        }

        return describeNetworkType(hasIpv4, hasIpv6);
    }

    static String describeNetworkType(boolean hasIpv4, boolean hasIpv6) {
        if (hasIpv4 && hasIpv6) {
            return "IPv4/IPv6";
        }

        return hasIpv4 ? "IPv4" : hasIpv6 ? "IPv6" : NOT_AVAILABLE;
    }

    /**
     * Of the network the device is on (a VPN's while it's on): null without a network
     */
    @Nullable
    private LinkProperties getActiveLinkProperties() {
        try {
            ConnectivityManager manager = (ConnectivityManager) mContext.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network network = manager != null ? manager.getActiveNetwork() : null;
            return network != null ? manager.getLinkProperties(network) : null;
        } catch (RuntimeException e) {
            // E.g. a SecurityException of a firmware that asks for more than ACCESS_NETWORK_STATE
            return null;
        }
    }

    private void appendDeviceName() {
        appendRow("Device name", getDeviceName());

        if (mIsFull) {
            // E.g. 11 / 30
            appendRow("Android (Version / SDK)", VERSION.RELEASE + " / " + VERSION.SDK_INT);
        }
    }

    /**
     * The device's brand, then its model and product (see Helpers#getDeviceName), e.g. NVIDIA SHIELD Android TV (darcy). The brand once
     * when the model starts with it. Here only: Helpers#getDeviceName tells devices apart elsewhere (e.g. Utils#isOculusQuest).
     */
    private static String getDeviceName() {
        return describeDeviceName(Build.BRAND, Build.MODEL, Helpers.getDeviceName());
    }

    static String describeDeviceName(@Nullable String brand, @Nullable String model, String deviceName) {
        if (brand == null || brand.trim().isEmpty()) {
            return deviceName;
        }

        if (model != null && model.toLowerCase(Locale.ROOT).startsWith(brand.toLowerCase(Locale.ROOT))) {
            return deviceName;
        }

        return brand + " " + deviceName;
    }

    /**
     * The cache's folders walked on a thread of the pool, at most every CACHE_SIZE_INTERVAL_MS: walked on the main thread at each
     * refresh (every second), they held it 1.46 s (SJ94TT3N, 17 s before a 4K stall's report)
     */
    private void readCacheSizeIfDue() {
        long nowMs = SystemClock.elapsedRealtime();

        if (mIsCacheSizeReading || mCacheSizeReadMs >= 0 && nowMs - mCacheSizeReadMs < CACHE_SIZE_INTERVAL_MS) {
            return;
        }

        mIsCacheSizeReading = true;
        mCacheSizeReadMs = nowMs;
        Context context = mContext;

        RxHelper.runAsync(() -> {
            try {
                mCacheSizeMb = (FileHelpers.getDirSize(FileHelpers.getCacheDir(context)) + FileHelpers.getDirSize(FileHelpers.getExternalCacheDir(context)))
                        / 1024 / 1024;
            } finally {
                mIsCacheSizeReading = false;
            }
        });
    }

    /**
     * The app's heap in use and its limit, the device's memory free and its whole, and the disk cache's size, e.g. "166 of 512mb / 1.1 of
     * 2.9gb / 45mb". The heap in use, not its size (see DeviceHelpers#getAllocatedHeapMemoryMB), whose free part counted too.
     */
    private void appendMemoryInfo() {
        //appendRow("Max heap memory (MB)", DeviceHelpers.getMaxHeapMemoryMB()); // Growth Limit
        //appendRow("Allocated heap memory (MB)", DeviceHelpers.getAllocatedHeapMemoryMB());
        Runtime runtime = Runtime.getRuntime();
        long usedMb = (runtime.totalMemory() - runtime.freeMemory()) / MB;
        String cache = mCacheSizeMb >= 0 ? mCacheSizeMb + "mb" : "…";

        if (mIsFull) {
            appendRow("Disk cache", cache);
            appendRow("Memory (Use / Max)", usedMb + "mb / " + DeviceHelpers.getMaxHeapMemoryMB() + "mb");
            appendRow("System memory (Free / Total)", getSystemMemory());
        } else {
            appendRow("Memory (App / Free / Cache)", usedMb + " of " + DeviceHelpers.getMaxHeapMemoryMB() + "mb / "
                    + getSystemMemory().replace("gb / ", " of ") + " / " + cache);
        }

        readCacheSizeIfDue();
    }

    /**
     * E.g. 1.1gb / 2.9gb: "none" when not known
     */
    private String getSystemMemory() {
        try {
            ActivityManager manager = (ActivityManager) mContext.getSystemService(Context.ACTIVITY_SERVICE);

            if (manager == null) {
                return NOT_AVAILABLE;
            }

            ActivityManager.MemoryInfo info = new ActivityManager.MemoryInfo();
            manager.getMemoryInfo(info);

            return describeSystemMemory(info.availMem, info.totalMem);
        } catch (RuntimeException e) {
            return NOT_AVAILABLE;
        }
    }

    static String describeSystemMemory(long availBytes, long totalBytes) {
        if (totalBytes <= 0) {
            return NOT_AVAILABLE;
        }

        return String.format(Locale.US, "%.1fgb / %.1fgb", availBytes / GB, totalBytes / GB);
    }

    private void appendWebViewInfo() {
        appendRow("Pot supported", MediaServiceData.instance().isPotSupported());
    }

    private void appendClientType() {
        int videoInfoType = MediaServiceData.instance().getVideoInfoType();
        String clientType = videoInfoType != -1 && videoInfoType < AppClient.values().length ? AppClient.values()[videoInfoType].name() : "default";

        appendRow("Client type", clientType);
    }

    private void appendPlayerVersion() {
        AppInfo appInfo = Helpers.firstNonNull(MediaServiceData.instance().getFailedAppInfo(), MediaServiceData.instance().getAppInfo());
        String playerUrl = appInfo != null ? appInfo.getPlayerUrl() : null;
        if (playerUrl != null) {
            String playerVersion = UrlQueryStringFactory.parse(Uri.parse(playerUrl)).get("player");
            String shortPlayerUrl = playerVersion != null ? playerUrl.split(playerVersion)[1] : null;
            boolean isFailed = MediaServiceData.instance().getFailedAppInfo() != null;
            //appendRow("Player version", isFailed ? Utils.color(playerVersion, Color.RED) : playerVersion);
            //appendRow("Player url", isFailed ? Utils.color(shortPlayerUrl, Color.RED) : shortPlayerUrl);

            shortPlayerUrl = shortPlayerUrl != null ? shortPlayerUrl.split("/")[1] : null;
            // A URL without its player's version or type: "none" for it. Colored as null, it threw at each refresh (see SpannableString).
            String version = playerVersion != null ? playerVersion : NOT_AVAILABLE;
            String type = shortPlayerUrl != null ? shortPlayerUrl : NOT_AVAILABLE;
            CharSequence coloredVersion = isFailed ? Utils.color(version, Color.RED) : version;
            CharSequence coloredType = isFailed ? Utils.color(type, Color.RED) : type;
            appendRow("Web player (Version / Type)", TextUtils.concat(coloredVersion, " / ", coloredType));
        } else {
            // Not known yet: the row's there all the same, the ones under it don't move
            appendRow("Web player (Version / Type)", NOT_AVAILABLE);
        }
    }

    /**
     * The client and its place in the order the clients are tried (see MediaServiceData#getClientOrder), e.g. client=TV (1 / 11), and
     * whether the device can make a web poToken (see PoTokenGate#isPotSupported)
     */
    private void appendWebClientInfo() {
        String clientType = getClientType();
        //CharSequence playerVersion = getPlayerVersion();
        boolean potSupported = MediaServiceData.instance().isPotSupported();

        appendRow("Web info", "client=" + describeClient(clientType, MediaServiceData.instance().getClientOrder()) + ", poToken="
                + potSupported);
    }

    /**
     * E.g. TV (1 / 11): the client alone when it isn't in the order (e.g. "default")
     */
    static String describeClient(String client, @Nullable List<String> order) {
        if (order == null) {
            return client;
        }

        int index = order.indexOf(client);

        return index >= 0 ? client + " (" + (index + 1) + " / " + order.size() + ")" : client;
    }

    private void appendAccountInfo() {
        appendRow("Account info", MediaServiceManager.instance().printAccountDebugInfo());
    }

    /**
     * Only while subtitles show: the player's, e.g. English autogenerated to Slovak (vtt) of the file it loaded (see
     * ExoPlayerController#getLoadedSubtitles), their track's name till then; and the second ones under them, e.g. English to Slovak (vtt)
     * (see SecondSubtitlesController#getShownSubtitles)
     */
    private void appendSubtitles() {
        Format subtitles = getSelectedTextFormat();

        if (subtitles == null) {
            return;
        }

        String loaded = mPlayerController != null ? mPlayerController.getLoadedSubtitles(subtitles) : null;
        appendRow("Subtitles", loaded != null ? loaded : subtitles.language != null ? subtitles.language : "…");

        SecondSubtitlesController secondSubtitles = PlaybackPresenter.instance(mContext).getController(SecondSubtitlesController.class);
        String second = secondSubtitles != null ? secondSubtitles.getShownSubtitles() : null;

        if (second != null) {
            appendRow("Second subtitles", second);
        }
    }

    /**
     * The text track the player plays, null when subtitles are off (their renderer is disabled then, see TrackSelectorManager). Read
     * from the player: asked of the track selector (see ExoPlayerController#getSubtitleFormat), each refresh could set its renderers up
     * from the source before's tracks while the next one prepares.
     */
    @Nullable
    private Format getSelectedTextFormat() {
        TrackSelectionArray selections = mPlayer.getCurrentTrackSelections();

        for (int i = 0; i < selections.length && i < mPlayer.getRendererCount(); i++) {
            TrackSelection selection = selections.get(i);

            if (selection != null && mPlayer.getRendererType(i) == C.TRACK_TYPE_TEXT) {
                return selection.getSelectedFormat();
            }
        }

        return null;
    }

    /**
     * The text of every row made smaller, the same size for all, when the rows at mTextSize are taller than the screen: they went off its
     * bottom (e.g. 33 rows with the AFR on Android 14, where 32 fit). At each refresh, from the rows' count: a row more or less (e.g.
     * subtitles on or off) makes them all smaller or larger.
     */
    private void fitTextSize() {
        int rows = column1.getChildCount();
        int availableHeight = getAvailableHeight();

        if (rows == 0 || availableHeight <= 0) {
            return;
        }

        TextPaint paint = ((TextView) column1.getChildAt(0)).getPaint();
        float size = fitTextSize(textSize -> getRowHeight(paint, textSize), mTextSize, rows, availableHeight);

        if (size < mTextSize) {
            setTextSize(column1, size);
            setTextSize(column2, size);
        }
    }

    /**
     * A row's height in pixels at a text size in pixels (see getRowHeight)
     */
    interface RowHeight {
        int at(float textSize);
    }

    /**
     * A size at which the rows fit the height: maxSize when they fit at it, else the size in step with the height, made smaller in
     * TEXT_SIZE_STEP_PX steps till they fit. One TEXT_SIZE_STEP_PX at least.
     */
    static float fitTextSize(RowHeight rowHeight, float maxSize, int rows, int availableHeight) {
        int maxRowHeight = rowHeight.at(maxSize);

        if (maxRowHeight <= 0 || rows * maxRowHeight <= availableHeight) {
            return maxSize;
        }

        // A row's height is about in step with its text's size: from there, smaller till they fit (the font's heights are whole pixels)
        float size = Math.min(maxSize, maxSize * availableHeight / (rows * maxRowHeight));

        while (size > TEXT_SIZE_STEP_PX && rows * rowHeight.at(size) > availableHeight) {
            size -= TEXT_SIZE_STEP_PX;
        }

        return Math.max(size, TEXT_SIZE_STEP_PX);
    }

    /**
     * A row's height at the size: a line of a TextView with its font's padding (TextView#setIncludeFontPadding is on), from the top of
     * its font's highest glyph to the bottom of its lowest
     */
    static int getRowHeight(TextPaint paint, float size) {
        TextPaint sized = new TextPaint(paint);
        sized.setTextSize(size);
        Paint.FontMetricsInt metrics = sized.getFontMetricsInt();

        return metrics.bottom - metrics.top;
    }

    /**
     * The height the rows have: the screen's (the player's whole view), without the overlay's padding
     */
    private int getAvailableHeight() {
        View parent = mDebugViewGroup.getParent() instanceof View ? (View) mDebugViewGroup.getParent() : null;
        int height = parent != null && parent.getHeight() > 0
                ? parent.getHeight() : mContext.getResources().getDisplayMetrics().heightPixels;

        return height - mDebugViewGroup.getPaddingTop() - mDebugViewGroup.getPaddingBottom();
    }

    private static void setTextSize(LinearLayout column, float size) {
        for (int i = 0; i < column.getChildCount(); i++) {
            View child = column.getChildAt(i);

            if (child instanceof TextView) {
                ((TextView) child).setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
            }
        }
    }

    /**
     * Not one whose value was never known since the overlay is shown: "none", or "none / none" of more than one. Each is in the full overlay.
     */
    private boolean isRowShown(String name, CharSequence val) {
        for (String part : val.toString().split(" / ")) {
            if (!NOT_AVAILABLE.equalsIgnoreCase(part)) {
                mShownRows.add(name);
                break;
            }
        }

        return mIsFull || mShownRows.contains(name);
    }

    private void appendRow(String name, boolean val) {
        appendNameColumn(createTextView(name));
        appendValueColumn(createTextView(val));
    }

    private void appendRow(String name, @Nullable CharSequence val) {
        if (val == null) {
            val = NOT_AVAILABLE;
        }

        if (!isRowShown(name, val)) {
            return;
        }

        appendNameColumn(createTextView(name));
        appendValueColumn(createTextView(val));
    }

    private void appendRow(String name, int val) {
        appendNameColumn(createTextView(name));
        appendValueColumn(createTextView(val));
    }

    private void appendNameColumn(TextView content) {
        content.setGravity(Gravity.END);
        column1.addView(content);
    }

    private void appendValueColumn(TextView content) {
        column2.addView(content);
    }

    private TextView createTextView(CharSequence name) {
        TextView textView = new TextView(mContext);
        textView.setText(name);
        textView.setTextSize(TypedValue.COMPLEX_UNIT_PX, mTextSize);
        return textView;
    }

    private TextView createTextView(boolean val) {
        TextView textView = new TextView(mContext);
        textView.setText(String.valueOf(val));
        textView.setTextSize(TypedValue.COMPLEX_UNIT_PX, mTextSize);
        return textView;
    }

    private TextView createTextView(int val) {
        TextView textView = new TextView(mContext);
        textView.setText(String.valueOf(val));
        textView.setTextSize(TypedValue.COMPLEX_UNIT_PX, mTextSize);
        return textView;
    }

    private String toHumanReadable(int bitrate) {
        if (bitrate < 0) {
            return NOT_AVAILABLE;
        }

        float mbit = ((float) bitrate) / 1_000_000;
        return String.format(Locale.ENGLISH, "%.2fMbps", mbit);
    }

    private String getFormatId(Format video) {
        return video.id;
    }

    private String getFormatMimeType(Format video) {
        if (video == null || video.sampleMimeType == null) {
            return null;
        }

        return video.sampleMimeType.replace("video/", "").replace("audio/", "");
    }

    private String getVideoResolution(Format video) {
        String result = video.width + "x" + video.height;
        if (video.frameRate > 0) {
            result += "@" + ((int) video.frameRate);
        }
        return result;
    }

    // NOTE: Be aware. This info isn't real! It's like caps or something like that. To get real info use method below.
    private String getVideoDecoderNameV1(Format format) {
        if (format == null) {
            return null;
        }

        MediaCodecInfo info = ExoUtils.getCapsDecoderInfo(format.sampleMimeType);

        return info != null ? info.name : null;
    }

    private String getVideoDecoderNameV2() {
        return ExoUtils.getVideoDecoderName();
    }

    private String getColorTransferString(int colorTransfer) {
        if (colorTransfer == Format.NO_VALUE) {
            return NOT_AVAILABLE;
        }

        switch (colorTransfer) {
            case C.COLOR_TRANSFER_SDR:
                return "Gamma";
            case C.COLOR_TRANSFER_ST2084:
                return "PQ (ST.2084)";
            case C.COLOR_TRANSFER_HLG:
                return "HLG";
            default:
                return NOT_AVAILABLE;
        }
    }

    private String getColorSpaceString(int colorSpace) {
        if (colorSpace == Format.NO_VALUE) {
            return NOT_AVAILABLE;
        }

        switch (colorSpace) {
            case C.COLOR_SPACE_BT601:
                return "BT.601";
            case C.COLOR_SPACE_BT709:
                return "BT.709";
            case C.COLOR_SPACE_BT2020:
                return "BT.2020";
            default:
                return NOT_AVAILABLE;
        }
    }

    private String getColorRangeString(byte[] hdrInfo) {
        return hdrInfo != null ? "HDR" : "SDR";
    }

    private String getClientType() {
        int videoInfoType = MediaServiceData.instance().getVideoInfoType();
        String clientType = videoInfoType != -1 && videoInfoType < AppClient.values().length ? AppClient.values()[videoInfoType].name() : "default";

        return clientType;
    }

    private CharSequence getPlayerVersion() {
        CharSequence result = NOT_AVAILABLE;
        AppInfo appInfo = Helpers.firstNonNull(MediaServiceData.instance().getFailedAppInfo(), MediaServiceData.instance().getAppInfo());
        String playerUrl = appInfo != null ? appInfo.getPlayerUrl() : null;
        if (playerUrl != null) {
            String playerVersion = UrlQueryStringFactory.parse(Uri.parse(playerUrl)).get("player");
            boolean isFailed = MediaServiceData.instance().getFailedAppInfo() != null;
            result = isFailed ? Utils.color(playerVersion, Color.RED) : playerVersion;
        }

        return result;
    }
}
