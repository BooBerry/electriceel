package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.annotation.TargetApi;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.SystemClock;
import android.graphics.Color;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.Build.VERSION;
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
import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.ExoPlaybackException;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.PlaybackParameters;
import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.SimpleExoPlayer;
import com.google.android.exoplayer2.Timeline;
import com.google.android.exoplayer2.decoder.DecoderCounters;
import com.google.android.exoplayer2.mediacodec.MediaCodecInfo;
import com.google.android.exoplayer2.source.TrackGroupArray;
import com.google.android.exoplayer2.source.dash.manifest.DashManifest;
import com.google.android.exoplayer2.source.sabr.manifest.SabrManifest;
import com.google.android.exoplayer2.trackselection.TrackSelectionArray;
import com.google.android.exoplayer2.video.MediaCodecVideoRenderer;
import com.liskovsoft.sharedutils.helpers.AppInfoHelpers;
import com.liskovsoft.sharedutils.helpers.DeviceHelpers;
import com.liskovsoft.sharedutils.helpers.FileHelpers;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.sharedutils.querystringparser.UrlQueryStringFactory;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.AutoFrameRateHelper;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.DisplayHolder.Mode;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.UhdHelper;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.AfrStatus;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.ExoUtils;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.app.models.AppInfo;
import com.liskovsoft.youtubeapi.common.helpers.AppClient;
import com.liskovsoft.youtubeapi.service.internal.MediaServiceData;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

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
     * Read once each time the overlay is shown (see create), not at each refresh: the user's "Match content frame rate" (-1 if not
     * known), and whether a mode of the display has seamless rates (see UhdHelper#hasSeamlessRates). Android 12+.
     */
    private int mMatchContentPreference = -1;
    private boolean mHasSeamlessRates;
    /**
     * The display's mode as the overlay read it last (see updateDisplayModeId), for the AFR status too: not read again for it
     */
    @Nullable
    private Mode mCurrentMode;
    private final List<Pair<String, String>> mVideoInfo = new ArrayList<>();
    private final List<Pair<String, String>> mDisplayModeId = new ArrayList<>();
    private final List<Pair<String, String>> mDisplayInfo = new ArrayList<>();
    private final String mAppVersion;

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
        mAppVersion = String.format("%s version", mContext.getString(R.string.app_name));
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

        updateRareChangedValues();

        appendVideoInfo();
        appendRuntimeInfo();
        appendPlayerState();
        appendDisplayInfo();
        appendDisplayModeId();
        //appendPlayerWindowIndex();
        appendVersion();
        appendDeviceNameSDKCache();
        appendMemoryInfo();
        //appendWebViewInfo();
        //appendClientType();
        appendWebClientInfo();
        appendPlayerVersion();
        appendAccountInfo();
        // Last, its status first: turning the AFR on or off adds or takes away the rows under it only, the overlay's end. The rows above
        // stay where they are.
        appendAfrInfo();

        // Schedule next update
        mDebugViewGroup.removeCallbacks(this);
        mDebugViewGroup.postDelayed(this, REFRESH_INTERVAL_MS);
    }

    private void updateRareChangedValues() {
        updateVideoInfo();
        updateDisplayModeId();
        updateDisplayInfo();
    }

    private void appendVideoInfo() {
        for (Pair<String, String> pair : mVideoInfo) {
            appendRow(pair.first, pair.second);
        }
    }

    private void updateVideoInfo() {
        mVideoInfo.clear();

        Format video = mPlayer.getVideoFormat();
        Format audio = mPlayer.getAudioFormat();
        if (video == null || audio == null) {
            return;
        }

        String videoRes = getVideoResolution(video);

        mVideoInfo.add(new Pair<>("Video resolution", videoRes));
        mVideoInfo.add(new Pair<>("Video/Audio codecs", String.format(
                "%s(%s)/%s(%s)",
                getFormatMimeType(video),
                getFormatId(video),
                getFormatMimeType(audio),
                getFormatId(audio)
        )));
        mVideoInfo.add(new Pair<>("Video/Audio bitrate", String.format(
                "%s/%s",
                toHumanReadable(video.bitrate),
                toHumanReadable(audio.bitrate)
        )));
        // Aspect info is not valid since we're using custom views
        //String par = video.pixelWidthHeightRatio == Format.NO_VALUE ||
        //        video.pixelWidthHeightRatio == 1f ?
        //        DEFAULT : String.format(Locale.US, "%.02f", video.pixelWidthHeightRatio);
        //mVideoInfo.add(new Pair<>("Aspect Ratio", par));
        String videoCodecName = getVideoDecoderNameV2();
        mVideoInfo.add(new Pair<>("Video decoder name", videoCodecName));
        mVideoInfo.add(new Pair<>("Audio sample rate/channels", String.format(Locale.US, "%s/%s",
                audio.sampleRate != Format.NO_VALUE ? audio.sampleRate + " Hz" : NOT_AVAILABLE,
                audio.channelCount != Format.NO_VALUE ? String.valueOf(audio.channelCount) : NOT_AVAILABLE)));
        //mVideoInfo.add(new Pair<>("Hardware accelerated", String.valueOf(DeviceHelpers.isHardwareAccelerated(videoCodecName))));
        
        if (video.colorInfo != null) {
            //String transferFunction = getColorTransferString(video.colorInfo.colorTransfer);
            //if (!transferFunction.equals(NOT_AVAILABLE)) {
            //    mVideoInfo.add(new Pair<>("Transfer function", transferFunction));
            //}
            //String colorSpace = getColorSpaceString(video.colorInfo.colorSpace);
            //if (!colorSpace.equals(NOT_AVAILABLE)) {
            //    mVideoInfo.add(new Pair<>("Color space", colorSpace));
            //}

            String transferFunction = getColorTransferString(video.colorInfo.colorTransfer);
            String colorSpace = getColorSpaceString(video.colorInfo.colorSpace);
            String colorRange = getColorRangeString(video.colorInfo.hdrStaticInfo);

            mVideoInfo.add(new Pair<>("Transfer/Space/Range", transferFunction + "/" + colorSpace + "/" + colorRange));
        }
    }

    private void appendRuntimeInfo() {
        DecoderCounters counters = mPlayer.getVideoDecoderCounters();
        if (counters == null)
            return;

        counters.ensureUpdated();
        appendRow("Dropped/Rendered frames", counters.droppedBufferCount + "/" + counters.renderedOutputBufferCount);
        appendRow("Buffer size (seconds)", (int)(mPlayer.getBufferedPosition() - mPlayer.getCurrentPosition()) / 1_000);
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
        appendRow("Playback info", String.format("paused=%s;state=%s", !mPlayer.getPlayWhenReady(), state));
        appendRow("Volume",
                String.format("original=%s;normalized=%s", PlayerData.instance(mContext).getPlayerVolume(), Helpers.formatFloat(boost * mPlayer.getVolume())));
    }

    private void appendDisplayModeId() {
        for (Pair<String, String> pair : mDisplayModeId) {
            appendRow(pair.first, pair.second);
        }
    }

    private void updateDisplayModeId() {
        if (mUhdHelper == null) {
            return;
        }

        mDisplayModeId.clear();

        Mode currentMode = mUhdHelper.getCurrentMode();
        mCurrentMode = currentMode;
        Mode[] supportedModes = mUhdHelper.getSupportedModes();

        String bootResolution = AppPrefs.instance(mContext).getBootResolution();
        String currentResolution = UhdHelper.toResolution(currentMode);

        mDisplayModeId.add(new Pair<>("UI resolution", currentResolution != null ? currentResolution : NOT_AVAILABLE));
        mDisplayModeId.add(new Pair<>("Boot resolution", bootResolution != null ? bootResolution : NOT_AVAILABLE));

        //mDisplayModeId.add(new Pair<>("Display mode ID", currentMode != null ? String.valueOf(currentMode.getModeId()) : NOT_AVAILABLE));
        //mDisplayModeId.add(new Pair<>("Display modes length", supportedModes != null ? String.valueOf(supportedModes.length) : NOT_AVAILABLE));
        String modeId = currentMode != null ? String.valueOf(currentMode.getModeId()) : NOT_AVAILABLE;
        String modeLength = supportedModes != null ? String.valueOf(supportedModes.length) : NOT_AVAILABLE;
        mDisplayModeId.add(new Pair<>("Display mode (ID/Length)", modeId + "/" + modeLength));
    }

    /**
     * The auto frame rate (AFR): the way the display is to follow the video (see AfrStatus), what the app's mode switching last did,
     * what the video surface told the display, and whether the display follows the video now: its refresh rate a whole multiple of
     * the frame rate the video plays at. With the AFR turned off its status alone: the app does nothing for the display then, nothing
     * is worked out for the other rows. The status first, the rows the AFR adds under it (see updateAndPost).
     */
    private void appendAfrInfo() {
        if (!PlayerData.instance(mContext).isAfrEnabled()) {
            appendRow("AFR status", DISABLED);
            return;
        }

        // First, where it is with the AFR off too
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
        Activity activity = VERSION.SDK_INT >= 34 ? getActivity(mContext) : null;

        if (activity != null) {
            WindowManager.LayoutParams params = activity.getWindow().getAttributes();
            appendRow("Rate when panels close", AfrStatus.describePanelRefreshRate(params.preferredDisplayModeId,
                    params.preferredRefreshRate));
        }
    }

    /**
     * The activity of the context (a view's may wrap it, e.g. for a theme), null if none
     */
    @Nullable
    private static Activity getActivity(Context context) {
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) {
                return (Activity) context;
            }

            context = ((ContextWrapper) context).getBaseContext();
        }

        return null;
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

    private void updateDisplayInfo() {
        mDisplayInfo.clear();

        mDisplayInfo.add(new Pair<>("Display DPI", String.valueOf(Helpers.getDeviceDpi(mContext))));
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
        appendRow("ExoPlayer", "engine=" + engine + ";protocol=" + protocol);
        //appendRow("Cronet version", ApiVersion.getCronetVersion());
        //appendRow("OkHttp version", Version.userAgent());
        appendRow(mAppVersion, AppInfoHelpers.getAppVersionName(mContext));
    }

    private static String getEngineLabel(String engineId) {
        switch (engineId) {
            case Utils.NETWORK_ENGINE_OKHTTP_NO_IPV6:
                return "OkHttp (no IPv6)";
            case Utils.NETWORK_ENGINE_OKHTTP:
                return "OkHttp";
            case Utils.NETWORK_ENGINE_CRONET:
                return "Cronet";
            default:
                return "Default";
        }
    }

    private void appendDeviceNameSDKCache() {
        appendRow("Device name", Helpers.getDeviceName());
        appendRow("Android SDK", VERSION.SDK_INT);
        appendRow("Disk cache size (MB)", mCacheSizeMb >= 0 ? String.valueOf(mCacheSizeMb) : "…");
        readCacheSizeIfDue();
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

    private void appendMemoryInfo() {
        //appendRow("Max heap memory (MB)", DeviceHelpers.getMaxHeapMemoryMB()); // Growth Limit
        //appendRow("Allocated heap memory (MB)", DeviceHelpers.getAllocatedHeapMemoryMB());
        appendRow("Memory (Alloc/Max, MB)", DeviceHelpers.getAllocatedHeapMemoryMB() + "/" + DeviceHelpers.getMaxHeapMemoryMB());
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
            CharSequence coloredVersion = isFailed ? Utils.color(playerVersion, Color.RED) : playerVersion;
            CharSequence coloredType = isFailed ? Utils.color(shortPlayerUrl, Color.RED) : shortPlayerUrl;
            appendRow("Web player (Version/Type)", TextUtils.concat(coloredVersion, "/", coloredType));
        }
    }

    private void appendWebClientInfo() {
        String clientType = getClientType();
        //CharSequence playerVersion = getPlayerVersion();
        boolean potSupported = MediaServiceData.instance().isPotSupported();

        appendRow("Web info", "client=" + clientType + ";pot=" + potSupported);
    }

    private void appendAccountInfo() {
        appendRow("Account info", MediaServiceManager.instance().printAccountDebugInfo());
    }

    private void appendRow(String name, boolean val) {
        appendNameColumn(createTextView(name));
        appendValueColumn(createTextView(val));
    }

    private void appendRow(String name, CharSequence val) {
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
