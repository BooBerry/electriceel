package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import android.os.SystemClock;

import android.annotation.SuppressLint;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.Uri;
import android.text.TextUtils;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.ParserException;
import com.google.android.exoplayer2.audio.AudioSink;
import com.google.android.exoplayer2.audio.AudioTrackCounts;
import com.google.android.exoplayer2.mediacodec.MediaCodecRenderer.DecoderErrorException;
import com.google.android.exoplayer2.mediacodec.MediaCodecRenderer.DecoderInitializationException;
import com.google.android.exoplayer2.mediacodec.VideoDecoderCounts;
import com.google.android.exoplayer2.source.sabr.DefaultSabrChunkSource.LiveAdHold;
import com.google.android.exoplayer2.source.sabr.SabrRefusedRequest;
import com.google.android.exoplayer2.source.sabr.parser.exceptions.BrokenResponseError;
import com.google.android.exoplayer2.source.sabr.parser.exceptions.PoTokenError;
import com.google.android.exoplayer2.source.sabr.parser.exceptions.SabrBackoffError;
import com.google.android.exoplayer2.source.sabr.parser.exceptions.SabrProtocolError;
import com.google.android.exoplayer2.source.sabr.parser.exceptions.SabrReloadPlayerError;
import com.google.android.exoplayer2.source.sabr.parser.parts.PoTokenStatusSabrPart.PoTokenStatus;
import com.google.android.exoplayer2.upstream.DataSpec;
import com.google.android.exoplayer2.upstream.HttpDataSource.HttpDataSourceException;
import com.google.android.exoplayer2.upstream.HttpDataSource.InvalidResponseCodeException;
import com.google.android.exoplayer2.util.MimeTypes;
import com.liskovsoft.googlecommon.common.helpers.ConnectionErrors;
import com.liskovsoft.googlecommon.common.helpers.RetrofitHelper;
import com.liskovsoft.mediaserviceinterfaces.MediaItemService;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.renderer.DebugInfoMediaCodecVideoRenderer;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.BasePlayerController;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.app.views.ViewManager;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.AudioOutputProbe;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.AudioTracksSinceBoot;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.Connections;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.LoadsInFlight;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.DeviceCapabilities;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.FormatAttempts;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.InitResends;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.LiveAdHolds;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.LiveHeadWaits;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.LoadErrors;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.LoadHolds;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.MainThreadHolds;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.NameLookups;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.NextRequests;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlayerCommands;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlayerFailure;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlayerFailureLog;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.Plays;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlaybackHealth;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.PlaybackSpeed;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.ProtectionStatuses;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.RendererWaits;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.SilenceDetector;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.StreamRefreshes;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.SubtitleLoads;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.SurfaceChanges;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.VideoBuffer;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.VideoDecoderState;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.VideoStart;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.VideoStarts;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.RestartableDataSource;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.errors.DecoderErrorFallback;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.errors.SabrDefaultLoadErrorHandlingPolicy;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.AudioKeepAlive;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.DisplaySizeDrops;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.FrameDropCodecs;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.FrameThinning;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.LineCaps;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.SoundCodecs;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.TunnelingFallback;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.AutoQuality;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.DisplayLimit;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.ExoFormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.SubtitleTrack;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TrackSelectorUtil;
import com.liskovsoft.smartyoutubetv2.common.misc.BufferingDetector;
import com.liskovsoft.smartyoutubetv2.common.misc.BufferingDetector.OnLongBuffering;
import com.liskovsoft.smartyoutubetv2.common.misc.MembersVideos;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlaybackRules;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.common.utils.NetworkEngineFallback;
import com.liskovsoft.smartyoutubetv2.common.utils.NetworkReturn;
import com.liskovsoft.smartyoutubetv2.common.utils.ErrorMessages;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.youtubeapi.common.helpers.AppClient;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;
import com.liskovsoft.youtubeapi.service.YouTubeSignInService;
import com.liskovsoft.youtubeapi.service.internal.MediaServiceData;
import com.liskovsoft.youtubeapi.videoinfo.V2.ClientAttempts;

import io.reactivex.Observable;
import io.reactivex.disposables.Disposable;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.EOFException;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.Matcher;

public class ErrorFixerController extends BasePlayerController implements OnLongBuffering {
    private static final String TAG = ErrorFixerController.class.getSimpleName();
    private static final long STREAM_END_THRESHOLD_MS = 180_000;
    /**
     * A video stalled this close to its end has ended: nothing's left to load there (e.g. its whole-second length is past its
     * media), and a reload played it again from 0:00
     */
    private static final long VIDEO_END_THRESHOLD_MS = 2_000;
    /**
     * Buffered up to this near the video's end: loaded to it (see #capAfterEnd)
     */
    private static final long LOADED_TO_END_MS = 500;
    /**
     * A video that failed this close to its end has ended: its fix takes longer than what's left (97MSK8B6 #8: WEB's SABR refused it
     * 2.4 s before its end, and four clients in 15 s didn't play it)
     */
    private static final long VIDEO_END_ERROR_THRESHOLD_MS = 5_000;
    private static final int MAX_SABR_ERROR_FIX_ATTEMPTS = 3;
    private static final int MAX_NETWORK_ERROR_RELOADS = 3;
    /**
     * A video's network reloads are counted anew once this long passed since its last: it played on in between. JAWT8HYC #5: reloaded
     * once at 2:57, it played 6 min on another client, and its break at 9:57 began at "2/3".
     */
    private static final long NETWORK_RELOAD_WINDOW_MS = 5 * 60_000;
    /**
     * A stall that nothing tells the connections of is the network's this long after the video's loads failed on their connection
     * (see #getNetworkErrorAgoMs)
     */
    @VisibleForTesting
    static final long NETWORK_TROUBLE_MS = 5 * 60_000;
    /**
     * How long after a stall's or a failure's network wait the video's connection failures wait with it (see applyOutageWait): two of
     * its reloads at most, MAX_RETRY_MS apart
     */
    private static final long OUTAGE_WAIT_MS = 60_000;
    /**
     * The clients one video is moved to for its connection failing on each, before it waits for the network where it is (see
     * applyConnectionLapEnd): as a refused one's (see MAX_FORBIDDEN_PICKS)
     */
    private static final int MAX_CONNECTION_PICKS = 3;
    /**
     * Stalled long again within this: the quality is lowered rather than reloading again
     */
    private static final long REPEATED_STALL_MS = 3 * 60 * 1_000;
    /**
     * Refused again within this after its player response was fetched again: the fresh one didn't help
     */
    private static final long REPEATED_SABR_ERROR_MS = 3 * 60 * 1_000;
    private static final long AUDIO_PLAYED_MS = 1_000;
    private static final int UNPLAYABLE_RELOAD_MS = 30_000;
    /**
     * Of a video refused for a bot check, the user not signed in: each reload asks ten clients or so again, from an address YouTube
     * distrusts already
     */
    private static final int BOT_CHECK_RELOAD_MS = 2 * 60_000;
    /**
     * Why an unplayable one won't play in a while either (see getLastingCause): the start of its action's name, e.g. "members_next"
     */
    private static final String LASTING_MEMBERS = "members";
    private static final String LASTING_AGE_GATED = "age_gated";
    /**
     * Not played in the request's country (see ClientAttempts.Attempt#regionBlocked): told apart from another "unplayable" or "gone",
     * and named with the age gate when it's both (21ex9zU6iWg: age_gated_region_blocked)
     */
    private static final String LASTING_REGION_BLOCKED = "region_blocked";
    private static final String LASTING_GONE = "gone";
    private static final String LASTING_UNPLAYABLE = "unplayable";
    private static final String LASTING_SIGN_IN = "sign_in";
    /**
     * How long ago a client played a video for its sign-in refusal of another to be that video's (see isSignInRefusedByPlayingClient)
     */
    private static final long PLAYED_CLIENT_MS = 15 * 60 * 1_000;
    /**
     * The playability status of a video that's gone, e.g. removed by the uploader or private
     */
    private static final String STATUS_ERROR = "ERROR";
    /**
     * Of a video the client says can't be played, e.g. "This live stream recording is not available", or blocked in the country
     */
    private static final String STATUS_UNPLAYABLE = "UNPLAYABLE";
    private static final String STATUS_LOGIN_REQUIRED = "LOGIN_REQUIRED";
    private static final long AUDIO_PLAYED_CHECK_MS = 2_000;
    /**
     * Of a reload or an engine restart, as before: the player's error passes first
     */
    private static final long RETRY_MS = 1_000;
    /**
     * The longest wait before a fix is tried again (see RetryBackoff)
     */
    private static final long MAX_RETRY_MS = 30_000;
    /**
     * Between two reloads of a network that came back (see #onNetworkReturned)
     */
    private static final long NETWORK_RETURN_GAP_MS = 5_000;
    /**
     * What failed on its connection may have met the outage the last network wait was for, this long after it
     */
    private static final long OUTAGE_OVER_MS = 2 * 60 * 1_000;
    /**
     * Refused AudioTracks of a video, with nothing left to fall back to, restarted at once: past them, each restart waits longer
     */
    private static final int MAX_AUDIO_INIT_RESTARTS = 2;
    /**
     * Of mDeviceAudioRetries: the device's, whatever the video
     */
    private static final String DEVICE_AUDIO_RETRY_KEY = "device";
    /**
     * Of the start the player's restart makes once the device builds an AudioTrack again (see VideoStart#reason)
     */
    private static final String REASON_DEVICE_AUDIO_BACK = "device_audio_back";
    /**
     * A load failed on its connection this recently: the connection is what fails a start that hangs (see LoadErrors)
     */
    private static final long CONNECTION_ERROR_WINDOW_MS = 30_000;
    /**
     * The video's own subtitles, or YouTube's translations of subtitles, refused with HTTP 429 this many times within
     * SUBTITLE_REFUSALS_MS are the network's (see isOwnSubtitlesRefusedOften, isTranslationsRefusedOften)
     */
    private static final int SUBTITLE_REFUSALS = 3;
    private static final long SUBTITLE_REFUSALS_MS = 30 * 60_000;
    /**
     * A /next that failed on its connection this recently, with a video server's own failures, is the whole connection's (see
     * tellServerUnreachable): one is asked about every 50 s while a video waits (XDTX0R74)
     */
    private static final long API_FAILURE_WINDOW_MS = 90_000;
    /**
     * YouTube's media networks that failed on their connection this recently, with none answering since, are blocked together (see
     * tellServerUnreachable)
     */
    private static final long NETWORKS_BLOCKED_WINDOW_MS = 10 * 60_000;
    /**
     * Servers whose names didn't resolve this recently are the network's DNS failing (see applyNoAddressWait)
     */
    private static final long NO_ADDRESS_WINDOW_MS = 60_000;
    /**
     * A stall while the player has held its loading back this long has its buffer full: it waits for a renderer that has nothing to
     * play (see runLongBufferingAction)
     */
    private static final long LOAD_HELD_STALL_MS = 5_000;
    /**
     * A start's video decoder that has given nothing out this long, with input taken, the video loaded seconds past the position and
     * the audio ready, is stuck: fixed then, not once the loading is held LOAD_HELD_STALL_MS (see #isStartDecoderStuck). YB67TAES #3:
     * a reload's kept AV1 decoder had 16 buffers from 1.7 s and showed nothing, the audio was in at 4.0 s, 30 s buffered at 4.4 s;
     * the loading was held 5 s only at 10.2 s, where the engine's restart played 2.4 s later.
     */
    @VisibleForTesting
    static final long DECODER_STUCK_MS = 3_000;
    /**
     * A start that buffers is first checked for a stuck decoder this long after it began (no sooner can it be told, see
     * DECODER_STUCK_MS), and again every HELD_LOAD_RECHECK_MS (see checkHeldLoad)
     */
    private static final long HELD_LOAD_CHECK_MS = DECODER_STUCK_MS;
    private static final long HELD_LOAD_RECHECK_MS = 1_000;
    /**
     * A picture that stands still while it plays with its decoder taking no sample this long is the decoder's: flushed (see
     * #applyDecoderFlush). Short of a freeze's 5 s by more than the 2 s between two samples of the decoder (see VideoDecoderState).
     */
    @VisibleForTesting
    static final long DECODER_NO_INPUT_MS = 3_000;
    /**
     * A new connection of the player still in its lookup or connecting after this long (the connect timeout): the network's (see
     * Connections#getStuckConnection)
     */
    private static final long STUCK_CONNECTION_MS = 5_000;
    /**
     * A start's connection still connecting (its TLS handshake too) this long hangs: the start is acted on before its long buffering's
     * 20 s (see #isStartHung). XJHG3WD3 #1-#3: TLS handshakes to the video's servers hung 12 s each, the start waited 20 s a time.
     */
    private static final long HUNG_CONNECT_MS = 8_000;
    /**
     * A live stall with a wait for the stream's head this recent stands at the head (see isLiveHeadStill): the server asks the next
     * request to wait 5 s at most
     */
    private static final long LIVE_HEAD_WAIT_WINDOW_MS = 10_000;
    /**
     * A live stream that stood still this close to the end of its window, or closer, stands at the stream's head (see isLiveHeadStill):
     * played at the head, it's 5-15 s behind (see LiveEdge), a stand there began 5-25 s behind. One farther behind waits for a "head"
     * the server put far behind the end: SQYN4WQX #1-#3 stood at 1:25:59.9 of a 2:33:09 timeline for 18 min, ILQQpgV2bcU 39 min before
     * its end, and RFH1606Q #73, #77, #82 (lives just started, opened at 0:00.1 of a 35 s timeline) played only once reloaded.
     */
    private static final long LIVE_HEAD_NEAR_MS = 30_000;
    /**
     * A live stream that buffers near its end is checked for its end this soon, and again as often till its server tells of a wait for
     * the head (see checkLiveHeadEnd)
     */
    private static final long LIVE_HEAD_END_CHECK_MS = 2_000;
    /**
     * The client a live stream is moved to when its own is held for an ad break (see applyAdHold): its server sends it the break's segments
     * as any others, TV's and IOS's don't get them (electriceel #300, GTaENpC2aF0: 52 of 52 through a break of 190 s)
     */
    private static final String AD_BREAK_CLIENT = AppClient.VISIONOS.name();
    /**
     * A stream that stays on its held client is sent past the break again this long after the last time, still held (see leaveAdBreak)
     */
    private static final long AD_BREAK_RETRY_MS = 15_000;
    /**
     * As AD_BREAK_RETRY_MS, for a break whose end isn't told: it's looked for at the live position
     */
    private static final long AD_BREAK_NO_END_RETRY_MS = 30_000;
    /**
     * Within the first segment after the break, whose times are rounded
     */
    private static final long AD_BREAK_END_MARGIN_MS = 500;
    /**
     * A live stream played this far behind its head is played from its DVR window: its loads aren't paced by the stream (see
     * isLiveBehindHead). A few segments of the longest, past the live buffer of the official app (15 s).
     */
    private static final long LIVE_BEHIND_HEAD_MS = 60_000;
    /**
     * A SABR refusal this soon after the stream fetched the player response again (see SabrProtocolError#getSessionAgeMs): the fresh
     * one was refused, another fetch gets the same
     */
    private static final long FRESH_SABR_SESSION_MS = 60_000;
    /**
     * Played on the client this long before a SABR refusal, it's the stream's, not the client's (see applySabrProtocolErrorAction): a
     * client that refuses each request after its first answer isn't kept on and on. 0CW972QK's TV played 15-40 s each time.
     */
    private static final long SABR_PLAYED_MS = 5_000;
    /**
     * A live stream's metadata is read again at most this often for a video (see checkLiveEnd)
     */
    private static final long LIVE_END_CHECK_MS = 60_000;
    /**
     * This often while it stands at its head, its server telling it to wait for it (see recheckLiveHeadEnd): the metadata says a stream
     * ended some time after its media stops, 30 KB a time. J1XWPBMV #1: read 2 s, 20 s and 80 s into the stand, the first two still said
     * live, and the picture stood for 81 s; 2JCHA4H5 and 84XTSEC8 42 s and 61 s.
     */
    private static final long LIVE_STAND_END_CHECK_MS = 15_000;
    /**
     * For so long from the stand's beginning, then every LIVE_END_CHECK_MS again: a head can stand for many minutes (GWS5HG2H: 10 min)
     */
    private static final long LIVE_STAND_CHECKS_MS = 3 * 60_000;
    /**
     * A live stream's formats aren't fetched again sooner for the video: the ones fetched may be of the stream still live, its segments
     * still gone (see onLiveSegmentsGone)
     */
    private static final long LIVE_REFETCH_MS = 60_000;
    /**
     * The clients tried for one video whose stream refused it before it played, before the next client for all is the fix
     */
    private static final int MAX_FORBIDDEN_PICKS = 3;
    /**
     * The action of a switch of the run's client, before its name (see switchNextClient)
     */
    private static final String ACTION_SWITCH_NEXT_CLIENT = "switch_next_client:";
    /**
     * A renderer's error of media that's protected (DRM), which the player has no keys for (see isProtectedMedia)
     */
    private static final String PROTECTED_MEDIA_ERROR = "Media requires a DrmSessionManager";
    /**
     * Played this far past where the attestation wall stopped it, a client got past it: its lap starts over (see countWallSwitch)
     */
    private static final long WALL_PASSED_MS = 10_000;
    /**
     * No switch counted for this long, its lap was left (e.g. the video closed and opened again later): another starts (see
     * countWallSwitch). 97Z1YWD3's switches came 5-15 s apart.
     */
    private static final long WALL_LAP_GAP_MS = 120_000;
    /**
     * The attestation pending this long, the server's grace period is over: it sends no more media (65FDWR9C #1: 58.6 s; 97Z1YWD3
     * stopped at 0:59.9). Sooner, a request that got no answer is the network's.
     */
    private static final long ATTESTATION_GRACE_MS = 50_000;
    private final BufferingDetector mBufferingDetector = new BufferingDetector(this);
    private VideoLoaderController mVideoLoaderController;
    /**
     * The video whose live stream's metadata was read again last, and when (elapsed realtime): see checkLiveEnd
     */
    private String mLiveEndCheckVideoId;
    private long mLiveEndCheckTimeMs;
    /**
     * The last check of the live end was made as it buffered (see checkLiveHeadEnd), not for a stall
     */
    private boolean mIsLiveEndCheckEarly;
    /**
     * The video that left a client with no poToken made in time, and the client (see applyTokenClientReturn). Null for none.
     */
    @Nullable
    private String mTokenlessVideoId;
    @Nullable
    private String mTokenlessClient;
    /**
     * The video that went back to such a client: once a video
     */
    @Nullable
    private String mTokenReturnVideoId;
    /**
     * The metadata load of the live end's check (see loadMetadata)
     */
    @Nullable
    private Disposable mLiveEndMetadataAction;
    private int mDecoderErrorCount;
    /**
     * The video the decoder error count and fallbacks are for (see applyDecoderErrorFallback)
     */
    private String mDecoderErrorVideoId;
    private FormatItem mVideoFallback;
    /**
     * Dropping frames on this many videos on a codec at a rate, the next ones try another (see onHealthFailure, applySpeedCodec)
     */
    private static final int FRAME_DROP_VIDEOS = 2;
    /**
     * New pictures a second: fewer, and drops are acted on at their first report (see isPictureNearlyStill), once the video has played
     * this long
     */
    private static final int FEW_NEW_PICTURES = 15;
    private static final long DROPS_START_MS = 10_000;
    /**
     * The lowest quality a step down for anything but the line's speed lowers to (see #lowerVideoFormat): 720p, or the user's minimum
     * when higher (see PlayerData#getMinVideoHeight). For the speed, the user's minimum.
     */
    private static final int MIN_LOWERED_HEIGHT = 720;
    /**
     * Frames a second at the playback's speed that a frame-drop fix keeps within when the speed makes a format's too many (see
     * #applyDropsLowering): the most a TV decoder declares for HD
     */
    private static final int MAX_KEPT_FRAME_RATE = 60;
    /**
     * A rate that two codecs dropped frames at goes down to this one at most (see #findSlowerThanDropped): the other one YouTube offers
     */
    private static final int MAX_SLOW_FRAME_RATE = 30;
    /**
     * Past this many frames a second at the speed, the frame rate goes down before the size, whatever the device kept up with (see
     * isRateFirst): 60 fps at 2x
     */
    private static final int RATE_FIRST_FRAME_RATE = 90;
    /**
     * The least a format played below the user's minimum already (the user's pick of a lower one, a video with nothing higher) is
     * lowered to for the line's speed, as every format was before the minimum was a setting (see #getMinLoweredHeight)
     */
    private static final int BELOW_MINIMUM_LOWERED_HEIGHT = 360;
    /**
     * Stalls of a video on a line too slow for the user's minimum before it plays below the minimum (see #onTooSlowForMinimum)
     */
    private static final int MINIMUM_STALLS = 2;
    /**
     * A stall left to its loads is left to them again only when they buffered this much more since (see #keepLoading)
     */
    private static final long KEPT_LOADING_MIN_MS = 500;
    /**
     * A load receives at this rate or more: far slower than any format plays, it isn't told from one that hangs (see
     * LoadsInFlight#isReceiving, #waitForSlowLoad)
     */
    private static final long RECEIVING_MIN_KBPS = 50;
    /**
     * And when a byte of it came this lately: its answer comes in TLS records of up to 16 KB, each read once it's whole, 2.6 s apart at
     * RECEIVING_MIN_KBPS. So does one ended for crawling this lately (see CrawlCutDataSource): the request for the rest has too few
     * bytes to tell.
     */
    private static final long RECEIVING_BYTE_MS = 3_000;
    /**
     * A start is left to a slow load this many times in a row before it's reloaded with the same client (see #waitForSlowLoad)
     */
    private static final int SLOW_LOAD_WAITS = 2;
    /**
     * A lowering for the line's speed caps the videos opened this long after it (see applyLineCap)
     */
    private static final long LINE_CAP_MS = 10 * 60 * 1_000;
    /**
     * A lowering for a line far below the format's bitrate (see LINE_CAP_FAR_BELOW) caps the videos this long: such a line doesn't come
     * back in minutes. The Hisense of B9RHP23Z, HAHBEMM7 and 84P22K7G: 4K on 4-8 Mbps at 11:38, 12:00 and 15:22, lowered each time,
     * the cap gone by the next video 22 min after the first. A raise lifts it as the line keeps up (see checkRaise). So does a line that
     * needed a lowering LINE_LOWERED_AGAIN_MS before or less.
     */
    private static final long LINE_CAP_LONG_MS = 60 * 60 * 1_000;
    /**
     * From this many slowdowns of the network's line in a week on (see LineCaps#countSlowdown), a lowering caps the videos for a day: it's
     * how the line is. D0A9SWZZ #1-#4 and 4AZ9TAGF #2, after ZMRGTQ7C and MVA33YD6: a TV on 2-15 Mbps lowered from 4K at 13:32 and
     * 13:53, tried again at 13:49, 15:19 (a 13.3 s start) and the next day (7.9 s), the cap gone each time. checkRaise lifts it as the
     * line keeps up.
     */
    private static final int LINE_CAP_DAY_SLOWDOWNS = 3;
    private static final long LINE_CAP_DAY_MS = 24 * 60 * 60 * 1_000;
    /**
     * ZMRGTQ7C #2, #4, #6: 4K on 10-17 Mbps at 17:49, 18:25 and 19:15, each time 56-69% of what it needs, stood still 5-8 s and lowered,
     * the 10 min cap gone by the next video
     */
    private static final long LINE_LOWERED_AGAIN_MS = 3 * 60 * 60 * 1_000;
    /**
     * Of the bitrate of the format lowered from: a line that kept up with less is far below it (see LINE_CAP_LONG_MS)
     */
    private static final double LINE_CAP_FAR_BELOW = 0.5;
    /**
     * What a video capped under the auto quality is raised up to (see applyLineCap): any size the stream has
     */
    private static final int AUTO_RAISE_SIZE = 7680;
    /**
     * After a lowering for the line's speed, a stall or a raise: this long before the next raise is tried (see #checkRaise)
     */
    private static final long RAISE_WAIT_MS = 2 * 60 * 1_000;
    /**
     * A raise needs the line to keep up with this many times the higher format's bitrate (see #checkRaise)
     */
    private static final double RAISE_MARGIN = 1.5;
    /**
     * Lowered again this soon after a raise: the line doesn't keep up after all, no more raises for the video (see #noteLoweredForLine)
     */
    private static final long RAISE_HOLD_MS = 5 * 60 * 1_000;
    /**
     * A video reloaded for its loads crawling (see #isCrawlAfterFastPlay) is reloaded so again this long after: a crawl sooner is lowered
     * for, the line slowed rather than one connection or session
     */
    private static final long CRAWL_RELOAD_AGAIN_MS = 10 * 60 * 1_000;
    /**
     * A pause this long leaves the video's session and poToken old: a poToken error on resuming is theirs (see applySabrPoTokenAction)
     */
    private static final long LONG_PAUSE_MS = 30 * 60 * 1_000;
    /**
     * Away from the app this long or more, with less than this buffered, the formats without a poToken are fetched again (see
     * prepareReturn); they're used for as long
     */
    private static final long RETURN_REFETCH_MS = 60_000;
    private static final long RETURN_BUFFERED_MS = 30_000;
    /**
     * Played again after a pause this long or more, the video's loading is checked to go on (see #checkLoadsAfterPause), every
     * LOADS_AFTER_PAUSE_CHECK_MS while it holds since before the play. Played on with LOADS_AFTER_PAUSE_AHEAD_MS or less ahead, it
     * doesn't load again. 8JH4YXGS #2: paused 7m16s with its loading held, 10.4 s buffered; no load was made after the play, and it
     * stalled 3.8 s in, for 20 s.
     */
    private static final long PAUSE_LOADS_CHECK_MS = 2 * 60 * 1_000;
    private static final long LOADS_AFTER_PAUSE_CHECK_MS = 1_000;
    private static final long LOADS_AFTER_PAUSE_AHEAD_MS = 3_000;
    /**
     * The formats fetched again for a silent start name the servers that don't answer (see #onStartUnanswered): the requests sent to them
     * have this much longer before the reload throws them away
     */
    private static final long SAME_SERVERS_WAIT_MS = 3_000;
    /**
     * The engine's restarts for a video whose decoder is refused while another one holds the surface (see isSurfaceHeldByDecoder)
     */
    private static final int MAX_SURFACE_HELD_RESTARTS = 5;
    /**
     * A format that played this long is decoded by the device, whatever size its decoder declares (see applyDeclaredSizeFallback)
     */
    private static final long DECODED_PLAYED_MS = 10_000;
    /**
     * AudioTrack.ERROR_DEAD_OBJECT (API 24), and the native status it comes from (see #isAudioOutputGone)
     */
    private static final int AUDIO_TRACK_DEAD_OBJECT = -6;
    private static final int NATIVE_DEAD_OBJECT = -32;
    /**
     * Played again after a long pause, a poToken error this long after is the pause's
     */
    private static final long RESUME_WINDOW_MS = 2 * 60 * 1_000;
    /**
     * Buffering this long at the video's end, it ended (see checkEndStall)
     */
    private static final long END_STALL_MS = 3_000;
    /**
     * How long the video's request made after a crawl cut is waited for at a stall's start (see applyStallStartCrawlReload)
     */
    private static final long STALL_START_ANSWER_MS = 1_500;
    /**
     * How often a start is looked at for a line too slow for its format (see #checkSlowStart). With SLOW_START_MAX_AHEAD_MS of its 2.5 s
     * buffered it begins in a moment, sooner than another format would.
     */
    private static final long SLOW_START_CHECK_MS = 500;
    /**
     * A live stream's start is looked at this often (see checkLiveStart). The user is told of its media server at this many failed loads
     */
    private static final long LIVE_START_CHECK_MS = 1_000;
    private static final int LIVE_SERVER_FAILURES = 2;
    /**
     * A live stream's start that got nothing at its head for this long goes back to where the server has segments (see checkLiveStart)
     */
    private static final long LIVE_START_GO_BACK_MS = 3_000;
    /**
     * This soon after a video's client was changed for its server's HTTP 5xx, the same from a live stream's same server is every client's,
     * and its playlists were asked for again already (see applyLiveServerWait), and the same from a client that already failed the video so
     * is every client's (see applyServerErrorWait)
     */
    private static final long SERVER_FAULT_MS = 10 * 60_000;
    private static final long SLOW_START_MAX_AHEAD_MS = 1_500;
    /**
     * A stall is looked at from this far into it, every SLOW_START_CHECK_MS, for a lower format that ends it SLOW_STALL_GAIN_MS sooner or
     * more (see #checkSlowStall)
     */
    private static final long SLOW_STALL_CHECK_MS = 1_000;
    private static final long SLOW_STALL_GAIN_MS = 2_000;
    /**
     * What a stall is played again from (see ExoPlayerInitializer, bufferForPlaybackAfterRebufferMs), and how long a lower format's first
     * request takes to answer, about
     */
    private static final long REBUFFER_MS = 5_000;
    private static final long LOWER_ANSWER_MS = 500;
    /**
     * A stall's lowering keeps the player for this much audio loaded ahead or more (see #applyLineLowering)
     */
    private static final long KEPT_AUDIO_MS = 5_000;
    /**
     * "Buffer too small (3145728 < 3567728)": the buffer's size and the sample's (see applyInputSizeRaise)
     */
    private static final Pattern BUFFER_TOO_SMALL = Pattern.compile("Buffer too small \\((\\d+) < (\\d+)\\)");
    /**
     * The biggest input buffer asked of a decoder (see applyInputSizeRaise): 16 MB
     */
    private static final long MAX_INPUT_SIZE = 16L * 1024 * 1024;
    /**
     * A format the user left by the menu dropped this many frames, and this share of the ones it played, to count as its codec's drops
     * (see recordLeftCodecDrops): as a frame drops failure's least (see PlaybackHealth#DROPS_MIN), and a few in a hundred. BQJTQQ6T's AV1
     * at 1.6x dropped 9-16 %.
     */
    private static final int LEFT_DROPS_MIN = 30;
    private static final double LEFT_DROPS_RATIO = 0.05;
    /**
     * The video whose codec was picked for the playback speed (see applySpeedCodec): once a video, the user's pick after it stays
     */
    @Nullable
    private String mSpeedCodecVideoId;
    /**
     * The video started on another format than one that dropped frames in this process, at the normal speed (see applySpeedCodec)
     */
    @Nullable
    private String mDroppedLatelyVideoId;
    /**
     * The video format the tracks last told (see onTrackChanged): the one left when they change
     */
    @Nullable
    private FormatItem mTrackedVideoFormat;
    private FormatItem mAudioFallback;
    /**
     * Refused AudioTracks on the video in mDecoderErrorVideoId, since its sound last played
     */
    private int mAudioInitErrorCount;
    /**
     * Of the video, the engine restarts for refused AudioTracks past MAX_AUDIO_INIT_RESTARTS: the device refused each track for 20
     * minutes (FARAJV5R #16–#41), restarted 40 times a minute
     */
    private final RetryBackoff mAudioInitRetries = new RetryBackoff(2 * RETRY_MS, MAX_RETRY_MS);
    /**
     * The device refuses every AudioTrack, not the app's (see applyDeviceAudioRefusal), till a video's sound plays: whatever video
     */
    private boolean mIsAudioRefusedByDevice;
    /**
     * The checks for a track while the device refuses every AudioTrack (see #checkDeviceAudio): one wait growing across the videos, not
     * each video's own
     */
    private final RetryBackoff mDeviceAudioRetries = new RetryBackoff(2 * RETRY_MS, MAX_RETRY_MS);
    /**
     * The track the device refused last (see applyDeviceAudioRefusal), checked for again and again. Null for no check going on: one
     * whose answer comes after that is dropped.
     */
    @Nullable
    private AudioSink.InitializationException mRefusedTrack;
    private final Runnable mCheckDeviceAudio = this::checkDeviceAudio;
    /**
     * Of the video, the fetches of its formats that failed, till its formats come (see onSourceChanged): 55 fetches a minute for 15
     * minutes while the network was down (FARAJV5R #47–#99)
     */
    private final RetryBackoff mFetchRetries = new RetryBackoff(RETRY_MS, MAX_RETRY_MS);
    /**
     * Of the video, the reloads of a start that hangs on a connection that fails (see runLongBufferingAction), or of a request that
     * failed on a network that's down (see applyNetworkDownWait), till it plays
     */
    private final RetryBackoff mStallRetries = new RetryBackoff(RETRY_MS, MAX_RETRY_MS);
    /**
     * The DNS the DNS fix switched from (see runLongBufferingAction), till a video plays, -1 for none: put back when the player's
     * connections fail the same way with Google's (it didn't help). Before, it stayed after the same timeouts went on (S4PGCB6X
     * #7–#19), each lookup 500 ms longer from then on.
     */
    private int mDnsFixFrom = -1;
    /**
     * A DNS fix was undone: not tried again (see mDnsFixFrom)
     */
    private boolean mIsDnsFixRefuted;
    private String mSabrErrorFixVideoId;
    private int mSabrErrorFixAttempts;
    /**
     * The live stream the user was told its head stands still (see runLongBufferingAction): once a video
     */
    private String mLiveHeadWaitVideoId;
    /**
     * The first stall of a live head stand (see holdLiveHeadStand), recorded once the stand ends with how many checks found it standing
     * after it, its video and when it was told (elapsed realtime): null for none
     */
    @Nullable
    private PlayerFailure mLiveHeadStand;
    @Nullable
    private String mLiveHeadStandVideoId;
    private long mLiveHeadStandMs;
    private int mLiveHeadStandRepeats;
    /**
     * The ad break a live stream was moved to another client for (see moveOffAdHold): once a break. The one the user was told of (see
     * waitForAdBreakEnd). Each by its video and its name (see getAdBreakKey), null for none.
     */
    @Nullable
    private String mAdBreakMovedKey;
    @Nullable
    private String mAdBreakToldKey;
    /**
     * The ad break the live stream stands in, or before, on its held client, null for none since it played: how many times it was sent past
     * it, and when it was last, or when it was found standing there (elapsed realtime, see leaveAdBreak)
     */
    @Nullable
    private String mAdBreakStandKey;
    private int mAdBreakTries;
    private long mAdBreakTryMs;
    private final Runnable mApplyAdHold = this::applyAdHold;
    /**
     * When the player last began to buffer (elapsed realtime), -1 when it isn't: its position has stood since (see getLiveStandGapMs)
     */
    private long mBufferingSinceMs = -1;
    /**
     * The live stream sent to the end of its window for a head far behind it (see applyLiveEndSeek), and when
     */
    @Nullable
    private String mLiveEndSeekVideoId;
    private long mLiveEndSeekMs;
    /**
     * The live stream sent to the end of its window, then fetched again and reloaded, that stood far behind all the same (see
     * applyLiveEndSeek): it waits in place from then on (see isLiveHeadStill)
     */
    @Nullable
    private String mLiveEndSeekSpentVideoId;
    /**
     * A live stream buffering near its end with its server telling of waits for the head: its end is checked at once (see
     * checkLiveHeadEnd)
     */
    private final Runnable mCheckLiveHeadEnd = this::checkLiveHeadEnd;
    private final Runnable mRecheckLiveHeadEnd = this::recheckLiveHeadEnd;
    private final Runnable mCheckEndStall = this::checkEndStall;
    private final Runnable mCheckStallStartCrawl = this::applyStallStartCrawlReload;
    private final Runnable mCheckSlowStart = this::checkSlowStart;
    private final Runnable mCheckSlowStall = this::checkSlowStall;
    private final Runnable mCheckLiveStart = this::checkLiveStart;
    /**
     * The video the user was told a lowering for the line of (see #tellLoweredForLine): once a video
     */
    @Nullable
    private String mLoweredToldVideoId;
    /**
     * The video whose start was lowered for the line's speed (see #checkSlowStart): once a video
     */
    @Nullable
    private String mSlowStartVideoId;
    /**
     * The video reloaded for a video decoder that took input and showed nothing while the player held its loading (see
     * runLongBufferingAction): stuck again, its other codec plays (see applyStuckDecoderCodec)
     */
    @Nullable
    private String mStuckDecoderVideoId;
    /**
     * The video whose decoder was flushed for a picture that stood still with no input taken (see applyDecoderFlush): once a video
     */
    @Nullable
    private String mDecoderFlushVideoId;
    /**
     * The video whose engine was restarted for a decoder that stood again after its flush (see applyFlushedDecoderRestart): once a video
     */
    @Nullable
    private String mDecoderRestartVideoId;
    /**
     * The video whose subtitles the user was told were turned off (see tellSubtitlesOff): once a video
     */
    @Nullable
    private String mSubtitlesOffToldVideoId;
    /**
     * When the video's own subtitles (not a translation) were refused with HTTP 429 lately, elapsed realtime, oldest first (see
     * onSubtitleLoadError)
     */
    private final ArrayDeque<Long> mOwnSubtitleRefusals = new ArrayDeque<>();
    /**
     * When the user was told YouTube refuses the network's subtitles (see tellSubtitlesRefusedToNetwork), elapsed realtime, -1 for not
     * yet
     */
    private long mSubtitlesRefusedToldMs = -1;
    /**
     * When YouTube's translations of subtitles were refused with HTTP 429 lately, none loaded since, elapsed realtime, oldest first (see
     * isTranslationsRefusedOften)
     */
    private final ArrayDeque<Long> mTranslationRefusals = new ArrayDeque<>();
    /**
     * When the user was told YouTube refuses the network's subtitle translations (see tellTranslationsRefusedToNetwork), elapsed
     * realtime, -1 for not yet
     */
    private long mTranslationsRefusedToldMs = -1;
    /**
     * The video the reloads on a broken connection are counted for (see applyNetworkErrorReload)
     */
    private String mNetworkErrorVideoId;
    private int mNetworkErrorReloads;
    private long mNetworkErrorReloadMs;
    /**
     * The video whose loads last failed on their connection or broke (see #applyNetworkErrorReload), and when (elapsed realtime, 0 for
     * never): whether or not a reload was made for it
     */
    private String mConnectionErrorVideoId;
    private long mConnectionErrorMs;
    /**
     * The video moved from client to client for its connection failing on each before it played, and how many times (see
     * applyConnectionLapEnd); the video the user was told its servers can't be reached
     */
    @Nullable
    private String mConnectionPickVideoId;
    private int mConnectionPicks;
    @Nullable
    private String mUnreachableToldVideoId;
    /**
     * Since its source was opened, the live stream's start was sent back from its head, or couldn't be (see checkLiveStart)
     */
    private boolean mIsLiveStartSentBack;
    /**
     * The live stream whose media server answered HTTP 5xx, and when it last did: its playlists were asked for again (see
     * applyLiveServerWait). And the server its client was changed for since, null for none yet.
     */
    @Nullable
    private String mServerFaultVideoId;
    @Nullable
    private String mServerFaultHost;
    private long mServerFaultMs;
    /**
     * The clients whose servers failed the video in mFaultedClientsVideoId with HTTP 5xx, the last one when, till it plays or the player
     * closes (see applyServerErrorWait)
     */
    private final Set<String> mFaultedClients = new HashSet<>();
    @Nullable
    private String mFaultedClientsVideoId;
    private long mFaultedClientMs;
    /**
     * The video the user was told that no video server is reached for, and when (see tellServerUnreachable). Null and -1 for none.
     */
    @Nullable
    private String mNetworksBlockedToldVideoId;
    private long mNetworksBlockedToldMs = -1;
    /**
     * The video the user was told the whole connection is down for, YouTube's API failing too (see tellServerUnreachable)
     */
    @Nullable
    private String mInternetDownToldVideoId;
    /**
     * The last SabrError fixed, and when (see applySabrProtocolErrorAction)
     */
    private String mSabrProtocolErrorVideoId;
    private long mSabrProtocolErrorTimeMs;
    /**
     * The video and the client it played on since the last SabrError fixed, and when it began to (see applySabrProtocolErrorAction),
     * null for none
     */
    private String mSabrPlayedVideoId;
    private String mSabrPlayedClient;
    /**
     * The video whose player response a SABR refusal fetched again (refetch_player), and how many segments had brought media then (see
     * FormatAttempts#getMediaLoads): played since without one more, the fresh session loaded nothing
     */
    @Nullable
    private String mProtocolRefetchVideoId;
    private long mProtocolRefetchLoads;
    private long mSabrPlayedMs;
    /**
     * The video that played last, its client, and when it began to (see getPlayedClient)
     */
    @Nullable
    private String mPlayedVideoId;
    @Nullable
    private String mPlayedClient;
    private long mPlayedMs;
    /**
     * The video reloaded once for a first segment that never came (see runLongBufferingAction)
     */
    private String mStuckLoadVideoId;
    /**
     * The video whose one hung request was asked again alone (see #restartStuckLoad): once a video
     */
    @Nullable
    private String mRestartedLoadVideoId;
    /**
     * The video whose formats were fetched again for a start none of its servers answered (see #onStartUnanswered): once a video
     */
    @Nullable
    private String mSilentServersVideoId;
    /**
     * The video last reloaded for its loads crawling (see #isCrawlAfterFastPlay), and when (elapsed realtime): lowered when it crawls
     * again within CRAWL_RELOAD_AGAIN_MS
     */
    private String mCrawlReloadVideoId;
    private long mCrawlReloadMs;
    /**
     * A network wait's reload is to come: it runs as soon as a network comes back (see #waitForNetwork)
     */
    private boolean mIsNetworkWaiting;
    /**
     * When the last network wait's reload was moved up for a network that came back (elapsed realtime), -1 for never
     */
    private long mNetworkReturnedMs = -1;
    private final NetworkReturn.Listener mNetworkReturnListener = this::onNetworkReturned;
    /**
     * Held here: MainThreadHolds keeps it weakly
     */
    private final MainThreadHolds.UiDescriber mUiDescriber = this::describeUi;
    /**
     * The video whose stream was last refused before it played (403), and how many clients it was moved to (see
     * applyForbiddenClientPick)
     */
    @Nullable
    private String mForbiddenVideoId;
    private int mForbiddenPicks;
    /**
     * By client: the video its stream last refused before it played, with no video played on the client since (see onPlay). Another
     * video refused next is the client's, whenever that is (see applyForbiddenClientPick).
     */
    private final Map<String, String> mRefusedNeverPlayed = new HashMap<>();
    /**
     * The video a stall switched the client for, as a client that hangs at start (see runLongBufferingAction): undone if its next
     * failure is the network's (see undoStallClientSwitch)
     */
    private String mStallSwitchVideoId;
    /**
     * The video whose video format the user picked in the player (see onVideoFormatPicked): a stall it's too slow for isn't lowered
     */
    @Nullable
    private String mFormatPickedVideoId;
    @Nullable
    private String mTooSlowToldVideoId;
    /**
     * The video that stalled on a line too slow for the user's minimum, how often (see #onTooSlowForMinimum), and whether it's lowered
     * past the minimum since
     */
    @Nullable
    private String mMinimumStallVideoId;
    private int mMinimumStalls;
    @Nullable
    private String mBelowMinimumVideoId;
    /**
     * The stall left to its loads (see #keepLoading): its video, where it stands, and what it had buffered and had read of the video's
     * loads when it was
     */
    @Nullable
    private String mKeptLoadingVideoId;
    private long mKeptLoadingPositionMs;
    private long mKeptLoadingBufferedMs;
    private long mKeptLoadingReadMs;
    /**
     * The start left to its slow load (see #waitForSlowLoad), and how many times in a row
     */
    @Nullable
    private String mSlowLoadVideoId;
    private int mSlowLoadWaits;
    /**
     * The video whose frame drops at a speed the user's minimum leaves no fix for were told (see tellDropsAtMinimum): once a video
     */
    @Nullable
    private String mDropsAtMinimumToldVideoId;
    /**
     * The format a lowering for the line's speed went down from, of mRaiseVideoId, to go back up to as the line keeps up again (see
     * #checkRaise): null for none
     */
    @Nullable
    private FormatItem mRaiseTo;
    @Nullable
    private String mRaiseVideoId;
    /**
     * The limit the lowering for the line's speed set (see #lowerVideoFormat), let go when a raise goes back to mRaiseTo
     */
    @Nullable
    private FormatItem mLineLimit;
    /**
     * Elapsed realtime from which a raise may be tried: RAISE_WAIT_MS after a lowering, a stall or a raise
     */
    private long mRaiseAfterMs;
    /**
     * Elapsed realtime of the last raise, -1 for none of mRaiseVideoId
     */
    private long mRaisedAtMs = -1;
    private boolean mIsRaiseBlocked;
    /**
     * The video whose format the user picked a frame-drop fix went over, once (see #allowDropsFixOverPick)
     */
    @Nullable
    private String mDropsPickOverVideoId;
    /**
     * The format last lowered to for the line's speed, and when (elapsed realtime): the next videos start no higher for LINE_CAP_MS
     * (see applyLineCap)
     */
    @Nullable
    private FormatItem mLineCap;
    private long mLineCapMs;
    /**
     * How long mLineCap holds from mLineCapMs: LINE_CAP_MS, or LINE_CAP_LONG_MS on a line far below the format, or lowered for lately, or
     * LINE_CAP_DAY_MS on one that's slow again and again
     */
    private long mLineCapKeepMs = LINE_CAP_MS;
    /**
     * The video the cap was looked at for before its channel was known, and what it was asked for by then (see #onChannelKnown)
     */
    @Nullable
    private String mLineCapVideoId;
    @Nullable
    private FormatItem mLineCapAsked;
    /**
     * The limit the cap set for the video then, null for none
     */
    @Nullable
    private FormatItem mLineCapLimit;
    /**
     * The cap kept by a run before was read (see restoreLineCap): once a run
     */
    private boolean mIsLineCapRestored;
    /**
     * The biggest format the line was too slow for in mLineStallVideoId (see #noteLineStall): a smaller one the user picks there is the
     * next videos' cap (see #capAtPick)
     */
    @Nullable
    private FormatItem mLineStalled;
    @Nullable
    private String mLineStallVideoId;
    /**
     * Of a format bigger than the display that dropped frames this run (see applyDisplaySizeLowering): its codec, size (the shorter
     * side) and frame rate, null codec for none. The next videos of the kind start at the display's size (see applyDisplaySizeAtStart).
     */
    @Nullable
    private String mDisplayDropCodec;
    private int mDisplayDropSize;
    private float mDisplayDropFps;
    /**
     * The video started at the display's size (see applyDisplaySizeAtStart): once a video
     */
    @Nullable
    private String mDisplaySizeVideoId;
    /**
     * The one kept by the runs before was read (see DisplaySizeDrops, applyDisplaySizeAtStart): once a run
     */
    private boolean mIsDisplayDropRead;
    /**
     * What the player starts the videos at the display's size by (see limitToDisplayAtStart), null for none
     */
    @Nullable
    private DisplayLimit mDisplayLimit;
    /**
     * The video reloaded once for loads that slowed below its bitrate after a long play (see onHealthFailure)
     */
    @Nullable
    private String mSessionReloadVideoId;
    /**
     * The video whose decoders were released once for one that couldn't be made for want of memory (see applyEngineErrorAction)
     */
    @Nullable
    private String mDecoderMemoryVideoId;
    /**
     * The video whose AVC decoder couldn't be made or started, the decoders released for it (see isDecoderUnavailable): once a video
     */
    private String mDecoderAvcVideoId;
    /**
     * How many times the engine was restarted for the video, its decoder refused while another one held the surface (see
     * isSurfaceHeldByDecoder)
     */
    private int mSurfaceHeldRestarts;
    /**
     * A start that never played buffers with its loading held back and its video decoder showing nothing: its stall is called now
     * (see checkHeldLoad)
     */
    private final Runnable mCheckHeldLoad = this::checkHeldLoad;
    private final Runnable mCheckLoadsAfterPause = this::checkLoadsAfterPause;
    /**
     * Played again after a pause of PAUSE_LOADS_CHECK_MS or more (see #checkLoadsAfterPause): when (elapsed realtime), how long it was
     * paused, and the video
     */
    private long mPlayAfterPauseMs = -1;
    private long mPauseLengthMs;
    @Nullable
    private String mPlayAfterPauseVideoId;
    /**
     * Since when the video is paused (elapsed realtime), -1 when it isn't; when a pause of LONG_PAUSE_MS or more ended, and when it
     * began (see isPendingSinceLongPause), -1 for none; the video refreshed for a poToken error after one (see applySabrPoTokenAction)
     */
    private long mPausedSinceMs = -1;
    private long mLongPauseEndMs = -1;
    private long mLongPauseStartMs = -1;
    /**
     * Since when the video's player is gone with the video not paused (elapsed realtime, see onEngineReleased), -1 when it isn't: the
     * same video played again LONG_PAUSE_MS or more later is resumed as after a pause that long (see onPlay)
     */
    private long mReleasedSinceMs = -1;
    @Nullable
    private String mResumeRefreshVideoId;
    /**
     * The video the decoders' input size was raised for (see applyInputSizeRaise)
     */
    @Nullable
    private String mInputSizeVideoId;
    /**
     * A stop's message is held as the player's title (see holdStopTitle)
     */
    private boolean mIsStopTitleHeld;
    /**
     * The video reloaded with the same client at the end of an outage (see runLongBufferingAction): once, its next stall is the client's
     */
    @Nullable
    private String mOutageEndVideoId;
    /**
     * The video that waited for the network (see waitForNetwork) and hasn't played since
     */
    @Nullable
    private String mNetworkWaitVideoId;
    /**
     * When a stall or a failure last asked for a network wait (see waitForNetwork), not an outage wait itself (see applyOutageWait)
     */
    private long mNetworkWaitAtMs;
    /**
     * The last long stall (see isRepeatedStall)
     */
    private String mStallVideoId;
    private long mStallTimeMs;
    /**
     * The live stream whose formats were last fetched again for its segments gone, and when (see onLiveSegmentsGone)
     */
    private String mLiveRefetchVideoId;
    private long mLiveRefetchMs;
    /**
     * Where the playback started (see onPlay)
     */
    private long mPlayStartPositionMs;
    /**
     * When the player's source last opened (see onSourceChanged), before its streams' first request: a protection status told
     * before is of a stream before (see isAttestationPending)
     */
    private long mSourceChangedMs;
    /**
     * The video stopped at the attestation wall (see countWallSwitch), where it stopped, and the clients its formats came from at the
     * switches made for it since: null for none
     */
    private String mWallVideoId;
    private long mWallPositionMs;
    private final List<String> mWallClients = new ArrayList<>();
    private int mWallSwitches;
    private long mWallSwitchMs;
    /**
     * A tunneled freeze the user paused, of this video: turned off, its player restarted once it plays again (see onPlay)
     */
    private String mTunnelingRestartVideoId;
    /**
     * A client of the wall's lap asked for a sign-in, not for the viewer's age: a bot check (see isSignInAsked)
     */
    private boolean mIsWallSignInAsked;
    /**
     * The video whose SABR request was refused after it played, and when its player response was fetched again for it (see
     * applySabrRefusedRefetch)
     */
    private String mSabrRefetchVideoId;
    private long mSabrRefetchMs;
    /**
     * The video SABR refused before it played (see applySabrProtocolErrorAction), and the clients whose fresh session or repeated request
     * was refused for it since it last played: one of them come round again, every client had its try (see countSabrRefusal)
     */
    @Nullable
    private String mSabrRefusedVideoId;
    private final List<String> mSabrRefusedClients = new ArrayList<>();
    /**
     * The video whose own client was dropped for failing it (see applyClientPickDrop): once a video
     */
    @Nullable
    private String mPickDropVideoId;
    /**
     * The video none of whose formats the device decodes, asked of another client for that (see onNoPlayableVideo): once a video
     */
    @Nullable
    private String mNoPlayableVideoId;
    /**
     * The video whose fix was picked when a segment of it was refused, its buffer still playing (see onMediaRefused): of the source
     * opened at mRefusalFixSourceMs, picked at mRefusalFixMs (elapsed realtime). Its engine error only reloads it (see
     * applyPreparedRefusalFix). Null for none.
     */
    @Nullable
    private String mRefusalFixVideoId;
    private long mRefusalFixSourceMs;
    private long mRefusalFixMs;
    /**
     * Till when it's one, elapsed realtime: formats fetched as the app came back (see prepareReturn) are old themselves after a while
     */
    private long mRefusalFixUntilMs;
    /**
     * The card's preview whose refusal was counted (see countPreviewRefusal), by when its source opened (see mSourceChangedMs): -1 for none
     */
    private long mPreviewRefusedSourceMs = -1;
    /**
     * The app went to the background (elapsed realtime), -1 for not since it came back
     */
    private long mViewPausedMs = -1;
    /**
     * The decoded buffers with sound in them when it last played (see SilenceDetector#getSoundBuffers): more by the check, its codec was
     * heard (see SoundCodecs)
     */
    private long mSoundBuffersAtPlay;
    /**
     * Still playing and its clock moved on: the audio's clock is the player's, so its sound is output (see FormatAttempts)
     */
    private final Runnable mCheckAudioPlayed = () -> {
        if (getPlayer() != null && getPlayer().isPlaying() && getPlayer().getPositionMs() - mPlayStartPositionMs >= AUDIO_PLAYED_MS) {
            // Heard: the codec plays with sound on the device, a stream of it silent from its start is the video's (see
            // applySilentAudioFallback)
            if (SilenceDetector.getSoundBuffers() > mSoundBuffersAtPlay) {
                SoundCodecs.onSound(getContext(), getMimeType(getPlayer().getAudioFormat()));
            }

            FormatAttempts.onAudioPlayed();
            // A track refused after this is another time's
            mAudioInitErrorCount = 0;
            mAudioInitRetries.reset();
            mIsAudioRefusedByDevice = false;
            mDeviceAudioRetries.reset();
        }
    };


    @Override
    public void onInit() {
        mVideoLoaderController = getController(VideoLoaderController.class);
        MainThreadHolds.setUiDescriber(mUiDescriber);
        LiveAdHolds.setListener(() -> Utils.post(mApplyAdHold));
    }

    /**
     * What the screen shows over the video, for a hold of the main thread and the playback's health failures (see MainThreadHolds): e.g.
     * "overlay,controls", "card preview", "video" for nothing over it. Another screen on top of the player is named first (e.g.
     * "SettingsView"). The Allwinner box's drops came with a 0.4-1.0 s Choreographer frame each time (FBHSKBXY #1, #12, #13; S1AVSRBN's
     * 18), and what it drew wasn't known.
     */
    @Nullable
    String describeUi() {
        List<String> shown = new ArrayList<>();
        Context context = getContext();
        Class<?> top = context != null ? ViewManager.instance(context).getTopView() : null;

        if (top != null && top != PlaybackView.class) {
            shown.add(top.getSimpleName());
        }

        PlaybackView player = getPlayer();

        if (player == null) {
            shown.add("no player");
        } else {
            if (isEmbedPlayer()) {
                shown.add("card preview");
            }

            if (player.isOverlayShown()) {
                shown.add("overlay");
            }

            if (player.isControlsShown()) {
                shown.add("controls");
            }

            if (player.isSuggestionsShown()) {
                shown.add("suggestions");
            }

            if (player.isInfoCardShown()) {
                shown.add("info card");
            }
        }

        return shown.isEmpty() ? "video" : TextUtils.join(",", shown);
    }

    @Override
    public void onEngineError(int type, int rendererIndex, Throwable error) {
        Log.e(TAG, "Player error occurred: %s. Trying to fix…", type);

        PlayerFailure failure = newFailure(PlayerFailure.KIND_ENGINE_ERROR).engineError(type, rendererIndex, error);

        if (type == PlayerEventListener.ERROR_TYPE_SOURCE) {
            addSourceErrorDetails(failure, error);
        } else if (!isEmbedPlayer()) {
            // The surface's last changes, the newest first (see SurfaceChanges): GFPDXMFC #5, a codec that threw in MediaCodec.stop as
            // it was released for a new surface, and nothing told what had changed it
            failure.detail("surfaceChanges", SurfaceChanges.describe(SystemClock.elapsedRealtime()));
        }

        // A card's preview refused: how old its formats were, whether cached, and its fetch's answers (3FE9JHPQ #7)
        if (isEmbedPlayer() && isRefused(error)) {
            FormatAttempts.addRefusedPreviewDetails(failure, getVideo() != null ? getVideo().videoId : FormatAttempts.getVideoId());
        }

        mBufferingDetector.reset();
        stopBufferingChecks();
        // Before this one's: the stand it may end was told first
        endLiveHeadStand("error");
        Utils.removeCallbacks(mCheckAudioPlayed);
        FormatAttempts.onPlaying(false);
        Plays.onPlaying(false, getPositionMs());
        markFailedStream(type, rendererIndex, error);

        if (type != PlayerEventListener.ERROR_TYPE_SOURCE) {
            // A renderer's error, or an unexpected one, resets the renderers whatever the foreground mode (see
            // ExoPlayerImplInternal#stopInternal): the decoders went with it, the one just told failed too. The next attempt's are new.
            FormatAttempts.onDecodersReleased();
        }

        try {
            runEngineErrorAction(type, rendererIndex, error, failure);
        } finally {
            failure.record();
        }
    }

    /**
     * What the source failed on, as a stall tells it (see onLongBuffering): where its tracks' last loads end and how fast they came, what's
     * buffered, the loads that failed since it last played with each try's time and error (see LoadErrors#describeSincePlay), and the
     * number of the server the failed request went to (see FormatAttempts#getHostNumber). R71TW3F4 #1-#13: a read that timed out every
     * 40 s, 13 times, and nothing told which load hung, how its tries went, nor on which server. A SABR request refused with HTTP 401 or
     * 403 says what it asked for and how old its session was, as a SabrProtocolError does (see applySabrProtocolErrorAction): WVE7ZKDD #2,
     * a 403 on a rewind, couldn't tell whether the seek or a server change drew it. Diagnostics only: the fix goes on without them.
     */
    private void addSourceErrorDetails(PlayerFailure failure, @Nullable Throwable error) {
        try {
            failure.clientAttempts(getSkippedClientAttempts());

            if (getPlayer() != null) {
                long positionMs = getPlayer().getPositionMs();
                long bufferedPositionMs = getPlayer().getBufferedPositionMs();
                FormatAttempts.addStallDetails(failure, positionMs);
                failure.buffered(bufferedPositionMs, positionMs);
            }

            failure.detail("loadErrors", LoadErrors.describeSincePlay());
            String host = getFailedHost(error);
            int hostNumber = FormatAttempts.getHostNumber(host != null ? host : LoadErrors.getHost(error));
            failure.detail("hostNumber", hostNumber > 0 ? hostNumber : null);
            NameLookups.addDetails(failure, error);
            SabrRefusedRequest refused = SabrRefusedRequest.of(error);

            if (refused != null) {
                failure.detail("sabrRequest", refused.request);
                failure.detail("sabrSessionAgeMs", refused.sessionAgeMs >= 0 ? refused.sessionAgeMs : null);
                addSabrPoToken(failure, refused.poToken);
            }
        } catch (RuntimeException e) {
            Log.e(TAG, "Can't read what the source failed on: %s", e.getMessage());
        }
    }

    /**
     * Of a refused SABR request: sabrPoToken, whether it carried a poToken, and sabrPoTokenAgeMs, how long ago that was made, when it's
     * known (see SabrRefusedRequest#poToken). Never the token.
     */
    private static void addSabrPoToken(PlayerFailure failure, @Nullable String poToken) {
        failure.detail("sabrPoToken", poToken != null);
        long ageMs = poToken != null ? YouTubeServiceManager.instance().getPoTokenAgeMs(poToken) : -1;
        failure.detail("sabrPoTokenAgeMs", ageMs >= 0 ? ageMs : null);
    }

    /**
     * Of the video's last fetch (the one the stream's formats came from, or a prefetch's, see FormatInfoWrapper#selectPlaybackFormatInfo),
     * when a client before the one that gave them failed: why they're that client's. Signed out, autoplay went
     * on WEB after ten videos on TV, and the 217 errors of the attestation wall that followed didn't say what TV had answered (EENAQFZF
     * #1-#65). Null when the first client tried gave them: the player's client says as much.
     */
    @Nullable
    private List<ClientAttempts.Attempt> getSkippedClientAttempts() {
        Video video = getVideo();
        List<ClientAttempts.Attempt> attempts = video != null ? ClientAttempts.get(video.videoId) : null;

        if (attempts == null) {
            return null;
        }

        for (ClientAttempts.Attempt attempt : attempts) {
            if (!ClientAttempts.RESULT_OK.equals(attempt.result)) {
                return attempts;
            }
        }

        return null;
    }

    /**
     * The server's name of the request the error is of (see HttpDataSourceException#dataSpec), null when not known
     */
    @Nullable
    private static String getFailedHost(@Nullable Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof HttpDataSourceException) {
                DataSpec dataSpec = ((HttpDataSourceException) cause).dataSpec;
                return dataSpec != null && dataSpec.uri != null ? dataSpec.uri.getHost() : null;
            }

            if (cause.getCause() == cause) {
                break;
            }
        }

        return null;
    }

    @Override
    public void onLongBuffering() {
        if (getPlayer() == null) {
            return;
        }

        // Paused while it buffered (e.g. by the remote's media key): ExoPlayer tells no pause in its buffering state, so the timer ran
        // on. The user's wait, not a stall, and a reload would play it again (QYZPW0FN #2: 19 s after a pause, its reload unpaused
        // the video). Played again, its buffering is timed anew (see onBuffering).
        if (!getPlayer().getPlayWhenReady()) {
            Log.d(TAG, "Long buffering while paused: not a stall");
            return;
        }

        // It plays: the timer outlived the buffering it was started for, with no play told after it to stop it (a seek that ended with
        // the player already playing, see onSeekEnd). ZEWM787N #3, #5, #6, #8-#10: six videos, each "stalled" 20 s after the user went
        // back to 0:00, playing with 30-40 s buffered, and each was reloaded for it.
        if (getPlayer().isPlaying()) {
            Log.d(TAG, "Long buffering while playing: not a stall");
            return;
        }

        // A raise waits for the line to play without one (see #checkRaise)
        mRaiseAfterMs = SystemClock.elapsedRealtime() + RAISE_WAIT_MS;
        PlayerFailure failure = newFailure(PlayerFailure.KIND_STALL);
        // Not reported again as a long stall once it plays (see FormatAttempts#onStallFailure)
        FormatAttempts.onStallFailure();
        // A start found hung before its 20 s (see #isStartHung): how long it had loaded
        long hungStartMs = mBufferingDetector.takeHungStartMs();

        if (hungStartMs >= 0) {
            failure.detail("hungStartMs", hungStartMs);
        }

        // A stall whose loads were found too slow for it before its 20 s (see #isStallHopeless): how long it had gone on
        long hopelessStallMs = mBufferingDetector.takeHopelessStallMs();

        if (hopelessStallMs >= 0) {
            failure.detail("hopelessStallMs", hopelessStallMs);
        }
        long positionMs = getPlayer().getPositionMs();
        long bufferedPositionMs = getPlayer().getBufferedPositionMs();
        FormatAttempts.addStallDetails(failure, positionMs);
        // What the player has past the position, the least of its tracks: where the last segments loaded end (see
        // FormatAttempts#addStallDetails) isn't, a stall with "33 s" of video loaded ahead didn't tell why it waited (J9T6DZWN #2)
        failure.buffered(bufferedPositionMs, positionMs);
        // Why nothing loads, and what the video decoder was given and showed: a stall with 30-35 s buffered and nothing loaded for 20 s
        // didn't tell whether the player held its loading back or a decoder had taken it all (96YV3AK4)
        LoadHolds.addDetails(failure);
        VideoDecoderState.addDetails(failure);
        RendererWaits.addDetails(failure);
        // A live stream's: how far behind its end it stalled, and what its loads still in flight brought (see addLiveStallDetails)
        addLiveStallDetails(failure, positionMs);
        boolean isHeld = false;

        try {
            isHeld = runLongBufferingAction(failure);
        } finally {
            // Held as a live head stand's, or counted on its first (see holdLiveHeadStand): recorded when the stand ends
            if (!isHeld) {
                // Another fix than the head's wait: the stand it was in is over, and told first
                endLiveHeadStand("other_fix");
                failure.record();
            }
        }
    }

    /**
     * Every server the start's request was sent to is silent, their connections made (see InitResends#isSilent): the session's, which new
     * formats end. Fetched at once beside the loads, which go on, and the video is reloaded with them once they came, unless a server
     * answered meanwhile: on a network that's down they don't come, and nothing is thrown away. Once a video, then the hung start's fixes
     * (see #isStartHung). K06D7ST9 #2, #3, #5, #6, #19, #34: 9.3-9.8 s on every host, where the reload at 10 s played in 1-2 s, or came
     * 0.7 s before the picture; NBKZ7JQT #1 and 4BHEPKH4 #1, two silent hosts, reloaded at 14 and 16 s.
     */
    @Override
    public boolean onStartUnanswered() {
        Video video = getVideo();

        if (!isOfflineVideo() || video == null || getPlayer() == null || Helpers.equals(video.videoId, mSilentServersVideoId)) {
            return true;
        }

        if (!isStartSilent()) {
            return false;
        }

        mSilentServersVideoId = video.videoId;
        String silent = InitResends.describeSilent();
        Log.d(TAG, "The start's servers don't answer (%s): its formats are fetched again", silent);
        long askedMs = SystemClock.elapsedRealtime();

        mVideoLoaderController.refetchForReload(isSameServers -> {
            long fetchedMs = SystemClock.elapsedRealtime() - askedMs;
            Runnable reload = () -> reloadSilentStart(video, silent, fetchedMs, isSameServers);

            // The same servers: a request sent to them since may be answered (HG9ASG7C #83, #84: thrown away in flight)
            if (isSameServers) {
                Utils.postDelayed(reload, SAME_SERVERS_WAIT_MS);
            } else {
                reload.run();
            }
        });

        return true;
    }

    /**
     * The start is reloaded with the formats fetched again, still unanswered
     */
    private void reloadSilentStart(Video video, String silent, long fetchedMs, boolean isSameServers) {
        if (getVideo() != video || !isStartSilent()) {
            return;
        }

        PlayerFailure failure = newFailure(PlayerFailure.KIND_STALL);
        FormatAttempts.onStallFailure();
        FormatAttempts.addStallDetails(failure, getPlayer().getPositionMs());
        failure.detail("silentServers", silent);
        failure.detail("formatsFetchedMs", fetchedMs);
        failure.detail("formatsOnSameServers", isSameServers);
        failure.action("silent_servers_refetch").action("reload_video");
        mBufferingDetector.reset();
        mVideoLoaderController.reloadWithPrefetch(failure.getKind());
        failure.record();
    }

    private boolean isStartSilent() {
        return getPlayer() != null && getPlayer().getPlayWhenReady() && !getPlayer().isPlaying() && !mBufferingDetector.isPlayable()
                && !mVideoLoaderController.isFixPending() && InitResends.isSilent();
    }

    /**
     * The start hangs where a wait doesn't help: acted on before its long buffering's 20 s (see BufferingDetector#HUNG_START_MS), as one
     * of its full time is. One track's first segment came and the other's request hangs, the first time for the video (its one reload,
     * see #isFirstStuckLoad: DMSTNYZ2 #1, WJC1078J #1, the reload after 20 s played in 0.8 s), or, with neither come, a connection
     * still connects HUNG_CONNECT_MS on (a network wait's reload on new connections: XJHG3WD3 #1-#3, TLS handshakes that hung 12 s). Not
     * a lookup that hangs: the DNS fix goes by the 20 s as before.
     * <p>
     * A live stream's start too, for its connections (see #applyLiveUnreachableWait): Z16EV9TS #2, #3, eight segment openings that
     * timed out in TLS at 8 s each, 46 s and 24 s of spinner. Not for one of its tracks loaded and the other not: at its head, a
     * track's request is held by its server till the segment exists.
     */
    @Override
    public boolean isStartHung() {
        Video video = getVideo();
        boolean isLive = isLiveStream();

        if (!(isOfflineVideo() || isLive) || video == null || !getPlayer().getPlayWhenReady() || getPlayer().isPlaying()
                || mVideoLoaderController.isFixPending()) {
            return false;
        }

        // Not a stuck chunk that reads (see VideoStarts#isStuckLoadReading): it's still coming, and the start has its full 20 s. Unless
        // it crawls on its server (see #isStuckLoadCrawling).
        if (!isLive && VideoStarts.isOneTrackStuck() && (!VideoStarts.isStuckLoadReading() || isStuckLoadCrawling())) {
            return !Helpers.equals(video.videoId, mStuckLoadVideoId);
        }

        String stuckConnection = Connections.getStuckConnection(HUNG_CONNECT_MS);

        return stuckConnection != null && stuckConnection.startsWith(Connections.STUCK_CONNECT);
    }

    /**
     * A start's stuck chunk reads, slower than its format plays and at a quarter or less of what the line has proven in the last hours
     * (see FormatAttempts#isReadCrawlOnProvenLine), with no slow connect since the player was prepared: its server crawls, and the
     * reload that leaves it at 10 s beats a wait for the 20 s (see #runLongBufferingAction). WJTBS6E6 #2: a 4K30 start's first video
     * chunk read at 5.6 Mbps for 10 s, the next server then loaded at 35.9 Mbps; the reading rule (see VideoStarts#isStuckLoadReading)
     * would have waited 20 s. Not DC36KVQY #1 (9.2 Mbps against a 6.2 Mbps format), nor C07Y4AGE #3 (connects of 4-5 s: the network).
     */
    private static boolean isStuckLoadCrawling() {
        return !Connections.isSlowConnectSincePrepared() && FormatAttempts.isReadCrawlOnProvenLine(VideoStarts.getStuckLoadReadKbps());
    }

    /**
     * A start's stuck chunk reads (see VideoStarts#isStuckLoadReading) at RECEIVING_MIN_KBPS or more, and it's the line that is slow, not
     * its server (see #isStuckLoadCrawling, FormatAttempts#isCrawlBeatenByLine): the segment is on its way
     */
    private static boolean isStuckLoadArriving() {
        return VideoStarts.isStuckLoadReading() && VideoStarts.getStuckLoadReadKbps() >= RECEIVING_MIN_KBPS && !isStuckLoadCrawling()
                && !FormatAttempts.isCrawlBeatenByLine() && !FormatAttempts.isCrawlBeatenByProvenLine();
    }

    /**
     * A stall of a video that played, not a live stream's: its loads come slower than its format plays (see FormatAttempts#isTooSlow),
     * and aren't failing on their connection nor stuck in one (see #isConnectionTooSlow; 7GQ6ESED #2 was a stall of TLS handshakes), so
     * a wait doesn't catch up. Acted on before its long buffering's 20 s (see BufferingDetector#HOPELESS_STALL_MS), as one of its full
     * time is (see runLongBufferingAction: a lowering, a crawl's reload). 0A4V80D1 #1: 21.7 s frozen on a 4K60 load that came at a
     * quarter of real time, then lowered at 20 s to 1440p, which played with no stall.
     */
    @Override
    public boolean isStallHopeless() {
        return isOfflineVideo() && getVideo() != null && getPlayer() != null && getPlayer().getPlayWhenReady() && !getPlayer().isPlaying()
                && !mVideoLoaderController.isFixPending() && !LoadErrors.hasConnectionErrorWithin(CONNECTION_ERROR_WINDOW_MS)
                && Connections.getStuckConnection(STUCK_CONNECTION_MS) == null && FormatAttempts.isTooSlow();
    }

    /**
     * The playback goes wrong without an error (see PlaybackHealth), before its failure is recorded: it stalls again and again on a
     * connection slower than the format plays (J9T6DZWN #3, #4, #6: 4K60, 3 stalls in a minute each time, with no fix), or drops frames
     * at a frame rate no decoder declares for its size (J7VJY9TH #1: 4K60 on a decoder that declares 2160p30, 215 frames dropped).
     * A lower quality, for this video only, as a repeated long stall gets (see runLongBufferingAction), in the player that plays (see
     * setLowerFormat). A connection that stops answering isn't one too slow (see FormatAttempts#isTooSlow, #isLoadStopped): a lower
     * quality stalls the same way. A picture that freezes through a tunneled decoder plays on without tunneling (see TunnelingFallback).
     */
    @Override
    public void onHealthFailure(String kind, PlayerFailure failure) {
        if (PlaybackHealth.KIND_STALLS.equals(kind)) {
            // A raise waits for the line to play without them (see #checkRaise)
            mRaiseAfterMs = SystemClock.elapsedRealtime() + RAISE_WAIT_MS;
        }

        // What its loads did, whatever's done: lowered for stalls, it didn't tell whether a server was slow or the format too big for the
        // connection (93HXRTB5 #1: 3 stalls of a 4K VP9 at 8.3 Mbps, lowered to 1440p, which played 48 min). As a long stall's.
        if (PlaybackHealth.KIND_STALLS.equals(kind) && getPlayer() != null) {
            FormatAttempts.addStallDetails(failure, getPlayer().getPositionMs());
            addLiveStallDetails(failure, getPlayer().getPositionMs());
        }

        // What the screen showed as the frames dropped: the main thread's hold tells what it showed then (see MainThreadHolds)
        if (PlaybackHealth.KIND_FRAME_DROPS.equals(kind)) {
            failure.detail("uiShown", describeUi());

            // The frames a second decoded of an AVC video thinned for the speed (see FrameThinning): what dropped them wasn't all of them
            if (isPlayingThinned()) {
                failure.detail("thinnedTo", FrameThinning.getTarget());
            }
        }

        // Not over a fix already asked for (e.g. a long stall's reload)
        if (mVideoLoaderController.isFixPending()) {
            return;
        }

        // Nothing to show it on (see PlaybackHealth#onSample): not the format's, no format fixes it
        if (PlaybackHealth.KIND_NO_VIDEO.equals(kind) && Boolean.FALSE.equals(failure.getDetail("hasSurface"))) {
            return;
        }

        // A picture that stands still at the video's end, or past it, is the end: its decoder never told it (a tunneled one shows the
        // frames itself). ZN893J9B #117: the clock ran on to 3:54.8 of a 3:49.7 video, the audio done at 3:32.5, and the engine was
        // restarted without tunneling for a freeze, at the end of the video. Not one the user paused (see PlaybackHealth): ended, the
        // next video would play over the pause.
        if ((PlaybackHealth.KIND_VIDEO_FROZEN.equals(kind) || PlaybackHealth.KIND_NO_VIDEO.equals(kind)) && isOfflineVideo()
                && !Boolean.TRUE.equals(failure.getDetail("endedByPause")) && isAtVideoEnd(VIDEO_END_THRESHOLD_MS)) {
            failure.action("play_end");
            getMainController().onPlayEnd();
            return;
        }

        // One skip to a keyframe: the renderer was late once by more than half a second (the device or its main thread held up), a jump
        // in the picture rather than drops that go on (see PlaybackHealth#isDropsOneSkip). No fix of the format: ZEWM787N #7, one
        // 113-frame jump after 16 min, was counted as the codec's drops and restarted the engine on another; 671PQG5E #3 restarted a live
        // stream to 720p for one 40-frame jump. Not drops reported again after a report with no fix (dropsAgain): they went on, and a
        // decoder too slow for the rate skips to a keyframe every few seconds. E2S887JN #2: VP9 4K60 at 2x, 676 of 735 dropped in its
        // re-report, read as one skip and let go. One long after that report is another moment's (see PlaybackHealth#DROPS_AGAIN_MS).
        if (PlaybackHealth.KIND_FRAME_DROPS.equals(kind) && Boolean.TRUE.equals(failure.getDetail("oneSkip"))
                && (!Boolean.TRUE.equals(failure.getDetail("dropsAgain")) || isDropsLongAfterReport(failure))) {
            return;
        }

        // Dropped while the device held: its main thread held 500 ms or more, its playback thread 400 ms or more, its surface was lost,
        // a health sample came 1 s late or more, or the picture stood still (see ExoPlayerController#isDropsAtHold). The device's, not
        // the decoder's: not counted as the codec's drops (see FrameDropCodecs), and no fix of the codec, the frame rate or the quality.
        // Each start's burst on the Proeletronic box came with a 0.5-1.1 s Choreographer frame, and so did A82ZMX0Z #9-#12 and #15 (each a
        // 1.6-4.6 s reload); MGVXCBXR #2, #3 came after a still picture. Counted, they put VP9 and AVC 720p60 in FrameDropCodecs for 30
        // days, and every 720p60 video there would have restarted at 30 fps. MJVAAQGF #1, #3 (a surface loss at the end screen, a 466 ms
        // playback-thread hold at a subtitle switch) sent AVC 720p60 to VP9.
        if (PlaybackHealth.KIND_FRAME_DROPS.equals(kind) && Boolean.TRUE.equals(failure.getDetail("dropsAtHold"))) {
            failure.action("drops_at_hold");
            return;
        }

        // A live stream's too: C2TJMVW6's was one
        if (applyDisplaySizeLowering(kind, failure)) {
            return;
        }

        // An AVC video faster than 1x that leaves the screen short of new pictures: fewer of its frames decoded, before anything else
        // changes (see applyFrameThinning)
        if (applyFrameThinning(kind, failure)) {
            return;
        }

        // Reported again after a report with no fix (see PlaybackHealth#onDropsUnfixed), or dropped still as thinned as it gets: they went
        // on in the same play. Or hardly a new picture is shown: nothing to wait for (see isPictureNearlyStill).
        boolean isDropsGoingOn = PlaybackHealth.KIND_FRAME_DROPS.equals(kind)
                && (Boolean.TRUE.equals(failure.getDetail("dropsAgain")) || isPlayingThinned() || isPictureNearlyStill(failure));

        // A live stream played well behind its head (its DVR window): its segments are there already, so loads slower than it plays are
        // the connection's, as a video's are. QPQQ7BYA #1: 3.4 h behind, 1.66 Mbps for a 2.9 Mbps stream, 8 stalls in 36 min and no
        // fix. Not at its head: its loads come as fast as the stream is made (61AE6ETQ #1: 367 kbps of a 373 kbps stream). Lowered in
        // the player that plays, as #applyDisplaySizeLowering does.
        // Nearer its end too, when its video is loaded no further than the playhead (see isLiveLoadedBehindPlayhead): 6J5HH7NN #1, 15 s
        // behind its end, 609 kbps of a 2.9 Mbps stream with the video 8.4 s behind the playhead, 35.9 s of stalls in 41 s and no fix,
        // 720p offered; #2 (1355 of 2056 kbps) and XZ10DNFN #1 (16 s behind, one response at 563 kbps of 2056) the same.
        // Over a format the user picked in the player too, unlike a video's (see below): a live stream can't wait for its loads.
        if (!isOfflineVideo() && PlaybackHealth.KIND_STALLS.equals(kind) && (isLiveBehindHead() || isLiveLoadedBehindPlayhead(failure))
                && isTooSlowToKeepUp()) {
            FormatItem lower = lowerVideoFormatToThroughput();

            if (lower != null) {
                failure.action("lower_quality");
                setLowerFormat(lower);
                return;
            }

            // Only sizes below the user's minimum are lower (see PlayerData#getMinVideoHeight): told why it stalls, as a start too slow
            // for the minimum is (see runLongBufferingAction)
            if (isBelowMinimumOffered()) {
                FormatItem below = onTooSlowForMinimum(failure);

                if (below != null) {
                    setLowerFormat(below);
                }

                return;
            }
        }

        // A live stream's clock stands still at a "head" its server tells far behind the end of its window: SQYN4WQX #3 stood at
        // 1:25:59.9 of a 2:33:09 timeline, ready with 1 frame, for 18m39s, with no fix (a live stream got none past this). Sent to the end
        // of the window (see applyLiveEndSeek). Not one the user paused.
        if (PlaybackHealth.KIND_VIDEO_FROZEN.equals(kind) && Boolean.TRUE.equals(failure.getDetail("clockStill"))
                && !Boolean.TRUE.equals(failure.getDetail("endedByPause")) && isLiveHeadFarBehind(getLongDetail(failure, "frozenMs"))
                && !isLiveEndSeekSpent()) {
            applyLiveEndSeek(failure);
            return;
        }

        // A live stream's frame drops that went on after a report with no fix (dropsAgain): the next size down, or the same size at a
        // lower frame rate, in the player that plays, as a video's are (see applyDropsLowering). No engine restart for another codec:
        // a live stream's reload starts again from its head. 0HSR38HD #8, #9: VP9 4K60 live at 1.5x, 87% of its frames dropped in 6.6 s
        // and nothing done; GKYQP9J5 #1, #2: the same 4K60 live at 2x, then at the user's 1x, 906 of 993 dropped in 14 s, with 1440p60
        // and 1080p60 offered (a live stream got no fix of its drops past here).
        if (getPlayer() != null && getVideo() != null && !isOfflineVideo() && !isEmbedPlayer() && isDropsGoingOn) {
            FormatItem playing = getPlayer().getVideoFormat();

            if (allowDropsFixOverPick(failure, playing)) {
                List<String> dropKinds = new ArrayList<>();

                try {
                    applyDropsLowering(playing, failure, dropKinds);
                } finally {
                    if (!dropKinds.isEmpty()) {
                        failure.detail("frameDropKinds", TextUtils.join(", ", dropKinds));
                    }
                }
            }

            return;
        }

        // A live stream's gets its decoder's fixes, as a video's does, and no other from here on. The shield's VP9 decoder made to stand
        // after 1 frame of a live start (22 buffers taken, 32 s buffered, 2027-01-01): the picture stood for good with the sound on, its
        // freeze recorded and nothing done.
        boolean isLive = isLiveStream();

        if (!isOfflineVideo() && !isLive) {
            return;
        }

        // The picture stands still while the sound plays on, through a tunneled decoder: the setting is the user's (off by default),
        // and a restart that kept it froze again 13 s later (18CK8PQ0 #2, #3). All 7 freezes of that device were of its tunneled VP9
        // decoder: after a resume's seek, a switch from AVC, or mid-play. A clock that stands still isn't the decoder's.
        boolean isClockStill = Boolean.TRUE.equals(failure.getDetail("clockStill"));
        // The user paused the frozen picture (see PlaybackHealth): the freeze is over, and a restart or a reload would play it again
        boolean isEndedByPause = Boolean.TRUE.equals(failure.getDetail("endedByPause"));

        // Whether this player tunnels, not whether the fallback was on: a start's freeze, or one the user paused, turned it off without
        // a restart, and this player tunnels still
        if (PlaybackHealth.KIND_VIDEO_FROZEN.equals(kind) && !isClockStill && VideoDecoderState.isTunneling()) {
            applyTunnelingOff(failure, !isEndedByPause, TunnelingFallback.turnOff(getContext()));
            // Paused, restarted once it plays again: the picture may stand still then too, and it's reported once for the format
            Video video = getVideo();
            mTunnelingRestartVideoId = isEndedByPause && video != null ? video.videoId : null;
            return;
        }

        // A tunneled decoder took input and showed no frame at all: the freeze's fix, as its picture never came. ZN893J9B #44, #50, #53,
        // #84, #97: 0 frames from 110 buffers in 6.4 s after a format pick, the keyframe 3 s behind, and nothing was done. Only of a
        // decoder whose frames are counted (see VideoDecoderState#isRenderedCountKnown): one that reports none of the frames it shows
        // has no first frame told either, on every play, and tunneling that works would be turned off for it.
        if (PlaybackHealth.KIND_NO_VIDEO.equals(kind) && VideoDecoderState.isTunneling() && VideoDecoderState.isRenderedCountKnown()) {
            applyTunnelingOff(failure, true, TunnelingFallback.turnOff(getContext()));
            return;
        }

        // A tunneled decoder whose frames aren't counted took no sample for DECODER_NO_INPUT_MS while it played: it stands, as a decoder
        // that takes nothing does (see applyDecoderFlush, not tunneled). By its input, not its frames, which such a decoder never tells:
        // one that works takes its samples as it plays. NSY5ACZ7 #7: AV1 720x1280 tunneled, 8 input buffers after 6.4 s played with the
        // sound on, its input 6.1 s behind the playhead, and nothing done till the user replaced it 27.5 s in.
        if (PlaybackHealth.KIND_NO_VIDEO.equals(kind) && VideoDecoderState.isTunneling() && !VideoDecoderState.isRenderedCountKnown()
                && VideoDecoderState.getInputStillMs() >= DECODER_NO_INPUT_MS) {
            applyTunnelingOff(failure, true, TunnelingFallback.turnOff(getContext()));
            return;
        }

        // A start's picture stood still through a tunneled decoder, and it's over: no restart, the next player is made without it (see
        // ExoPlayerController#setTrackSelector), and it counts toward its suspension. Y1D66CNW #1: 3.5 s still after a restore seek, the
        // device's fourth such freeze, all of them a start's, and the fallback heard of none.
        if (PlaybackHealth.KIND_START_FROZEN.equals(kind) && !isClockStill && VideoDecoderState.isTunneling()) {
            // Off already, by a start's freeze before (the player is kept from video to video): this one tunnels still, restarted
            boolean isTurnedOff = TunnelingFallback.turnOff(getContext());
            applyTunnelingOff(failure, !isTurnedOff, isTurnedOff);

            return;
        }

        // The picture and the clock stand still, with the poToken's attestation pending: the server holds back the media, as a stall of
        // it does (see runLongBufferingAction), and the player stays ready. 97Z1YWD3 #13: reloaded at 0:59.9, 3 frames in 8.5 s, and
        // 58 s more of it till the user left. Not one the user paused: the reload would play it.
        if (!isLive && PlaybackHealth.KIND_VIDEO_FROZEN.equals(kind) && isClockStill && !isEndedByPause && isAtAttestationWall()) {
            applyAttestationWallSwitch(failure);
            return;
        }

        // The picture stands still while the sound plays on, through a decoder that doesn't tunnel, after this video was reloaded for that
        // decoder taking input and showing nothing (see runLongBufferingAction): the same decoder fails it again, its other codec plays.
        // AX3FKJJ1 #1-#2: OMX.amlogic.vp9.decoder.awesome2 took 35 buffers and showed nothing in 20 s, and its reload showed 10 frames, then
        // none for 8.3 s, with no fix, while avc1 1080p30 was offered. 1 of 106 plays of vp9 1080p30 there failed: this video's.
        if (PlaybackHealth.KIND_VIDEO_FROZEN.equals(kind) && !isClockStill && !isEndedByPause && !VideoDecoderState.isTunneling()
                && isStuckDecoderAgain()) {
            applyStuckDecoderCodec(failure);
            return;
        }

        // The picture stands still while the sound plays on, and its decoder, not tunneled, takes no sample: flushed, once a video, and
        // the engine restarted if it stands again (see applyDecoderFlush). After the stuck decoder's other codec above: a video
        // restarted for its decoder already gets that.
        if (PlaybackHealth.KIND_VIDEO_FROZEN.equals(kind) && !isClockStill && !isEndedByPause && !VideoDecoderState.isTunneling()
                && applyDecoderFlush(failure)) {
            return;
        }

        // No picture at all, the sound playing (see applyNoPictureRestart)
        if ((PlaybackHealth.KIND_NO_VIDEO.equals(kind) || PlaybackHealth.KIND_STALLS.equals(kind)) && applyNoPictureRestart(failure)) {
            return;
        }

        if (isLive) {
            return;
        }

        // Silent for all it played: the stream's. A sound that came and went is the video's.
        if (PlaybackHealth.KIND_AUDIO_SILENT.equals(kind)) {
            if (Boolean.TRUE.equals(failure.getDetail("silentFromStart"))) {
                applySilentAudioFallback(failure);
            }

            return;
        }

        FormatItem video = getPlayer().getVideoFormat();
        Format format = video != null && video.getTrack() != null ? video.getTrack().format : null;
        // Not a stall whose loads failed on their connection lately, or with one stuck (see isConnectionTooSlow): the time with nothing
        // that came counts as a slow line once the stall is over (the loads stopped is only seen while it buffers). 7GQ6ESED #2: a 19.5 s
        // stall of TLS handshakes that timed out, told 35 ms after it ended, read 391 kbps against 1.2 Mbps and was lowered to 720p,
        // with the new load at hand coming fast; raised back 2m10s later, 720p having loaded at 2.2 Mbps and the 1080p at 12 Mbps.
        boolean isTooSlow = PlaybackHealth.KIND_STALLS.equals(kind) && isConnectionTooSlow(failure);
        boolean isBeyondDecoder = PlaybackHealth.KIND_FRAME_DROPS.equals(kind) && TrackSelectorUtil.isFrameRateBeyondDecoder(format);
        Video stalled = getVideo();

        if (PlaybackHealth.KIND_STALLS.equals(kind) && !isTooSlow && capAfterEnd(failure)) {
            return;
        }

        // SABR's loads slowed below the format's bitrate after it had played long on loads several times faster (see
        // FormatAttempts#isSlowedAfterLongPlay): the stream's session, not the line. A new one first, once a video: AQ20EQG9 #1 and
        // QC3559PG #1-#2, one four-hour video, 1.4 Mbps at 44:54 and 3.8 Mbps at 3h14m of a 4.3 Mbps format on a line that had
        // averaged 21-25 Mbps; each reload loaded at 20 Mbps again and played on with no stall. Lowered, it would have stayed lowered.
        if (isTooSlow && isSessionReloadDue(stalled)) {
            mSessionReloadVideoId = stalled.videoId;
            failure.action("session_reload").action("refetch_formats").action("reload_video");
            YouTubeServiceManager.instance().invalidateFormatCache();
            mVideoLoaderController.reloadVideo(0, failure.getKind());
            return;
        }
        // One load crawls after a long play on fast ones (see FormatAttempts#isFastOverLongPlay): reloaded on new requests first, not
        // lowered to the crawl's speed (8PPXEJY1 #2: 1080p lowered to 360p, which loaded at 14.8 Mbps). Lowered if it crawls again.
        if (isTooSlow && isCrawlAfterFastPlay()) {
            failure.action("crawl_reload").action("reload_video");
            leaveCrawlingServer(failure);
            mVideoLoaderController.reloadVideo(0, failure.getKind());
            return;
        }

        // The user picked the format in the player for this video: not lowered for the line's speed, told why it stalls, as a start too
        // slow for it is (see runLongBufferingAction)
        if (isTooSlow && isFormatPickedForVideo()) {
            failure.action("too_slow_for_pick");
            tellTooSlowForPick();
            return;
        }

        if (isBeyondDecoder && !allowDropsFixOverPick(failure, video)) {
            return;
        }

        // Beyond the decoder at a speed that makes the frame rate too many (see #isRateFirst): a lower frame rate first, as the drops'
        // own lowering does (see applyDropsLowering). KPPJA1QV #5: AVC 1080p60 at 1.5x (90 frames a second) went to 720p60, still 90
        // at 1.5x, which dropped 553 frames in 15 min, where 720p30 was offered (and was the user's pick before a reload).
        if (isBeyondDecoder && isRateFirst(video, getSpeed())) {
            List<String> rateKinds = new ArrayList<>();
            FormatItem keptRate = findKeptRateFormat(video, getSpeed(), isScreenShort(failure), rateKinds);

            if (keptRate != null) {
                applyKeptRateFormat(keptRate, video, failure, rateKinds);

                if (!rateKinds.isEmpty()) {
                    failure.detail("frameDropKinds", TextUtils.join(", ", rateKinds));
                }

                return;
            }
        }

        // Lowered in the player that plays, as #applyDisplaySizeLowering does, not by an engine restart: AX3FKJJ1 #5's restart for a
        // 5 s stall took a 2322 ms start of its own and dropped 17 s of buffered audio, and the user left 1.3 s into it
        FormatItem lower = isTooSlow ? lowerVideoFormatToThroughput() : isBeyondDecoder ? lowerVideoFormat(Integer.MAX_VALUE) : null;

        if (lower != null) {
            failure.action("lower_quality");
            setLowerFormat(lower);
            return;
        }

        // Too slow for it, and only sizes below the user's minimum are lower (see PlayerData#getMinVideoHeight): told why it stalls, as
        // a format the user picked is above. TT9GX87Y #2: VP9 1080p60 at 3.96 Mbps on a 2.3 Mbps line with a 1080 minimum, nothing done
        // and nothing said; NSY5ACZ7 #19, 4K at its 2160 minimum on 12.5 Mbps, the same.
        if (isTooSlow && isBelowMinimumOffered()) {
            FormatItem below = onTooSlowForMinimum(failure);

            if (below != null) {
                setLowerFormat(below);
            }

            return;
        }

        // A codec the decoder declares for this frame rate, dropping frames on video after video at the rate it's decoded at (the video's
        // times the speed, see FrameDropCodecs): another one of the same size, for this video only (0HCC641V #2: AVC 1080p50 at 1.5x
        // dropped 80 of 120 frames, the second such video; VP9 at 1.5x then dropped 9 of 808 in its first 10 s, 150 in 13m44s). The rate
        // isn't the decoder's declared one: VP9 kept up with 75 frames a second where every decoder there declares 1080p60, and the quality
        // lowered to 720p (see isBeyondDecoder) would have been the worse fix. A first video's drops may be its own (436Q6MET: a 4K60 start
        // dropped 151 frames in its first 10 s, then none in 32 min). The drops of a decoder catching up to where a seek or a resume sent
        // it are left out by PlaybackHealth, only the ones that went on past its catch-up are reported (see
        // PlaybackHealth#isDropsAfterCatchUp): MD8RQZM2 #1's start resumed at 0:02 dropped 75 of 83 frames 1.1-1.6 s in, on a device whose
        // AV1 2160p60 had played 69 times with no failure, and two such would have sent its 4K60 to VP9. A start from where the player was
        // has nothing to catch up on: its drops are the codec's (EY23XNK9: VP9 60fps starts dropped 48-57 frames in their first 10 s,
        // AV1 0-1).
        // Not a card's preview: its drops on a small surface over the UI say nothing of the codec in the player.
        // The kinds of FrameDropCodecs that decided, told with the fix (see addFrameDropKind): H39TZ5YD #1 and EQ82C19S #2, #3 went to AVC
        // 720p30 over the VP9 720p30 offered, which the user put back by hand (14 dropped in 15 min), and nothing told what FrameDropCodecs
        // held for VP9.
        List<String> dropKinds = new ArrayList<>();
        boolean isCodecDropping = PlaybackHealth.KIND_FRAME_DROPS.equals(kind) && !isBeyondDecoder && !isEmbedPlayer()
                && isDroppingOnVideoAfterVideo(video, dropKinds);

        // Reported again after a report with no fix (see PlaybackHealth#onDropsUnfixed): the drops went on in the same play. Not waited
        // for a second video: the next size down, or the same size at a lower frame rate, in the player that plays. VW3JXSR4 #1:
        // 4K60 dropped 160 more frames in 7.7 s after its first report, and the user left; 0MN3HFCF #1: VP9 1080p50 at 1.5x, the
        // start's own pick for AV1 and AVC dropping at that rate, dropped a quarter of its frames till the user changed it by hand;
        // 28DKREDG #1: 4K60 at 2x, 3067 dropped in 48 s.
        boolean isDropsAgain = !isCodecDropping && isDropsGoingOn && !isBeyondDecoder && !isEmbedPlayer();

        if (!isCodecDropping && !isDropsAgain) {
            return;
        }

        if (!allowDropsFixOverPick(failure, video)) {
            return;
        }

        try {
            if (isDropsAgain) {
                applyDropsLowering(video, failure, dropKinds);
            } else {
                applyCodecDropsFix(video, failure, dropKinds);
            }
        } finally {
            if (!dropKinds.isEmpty()) {
                failure.detail("frameDropKinds", TextUtils.join(", ", dropKinds));
            }
        }
    }

    /**
     * An AVC video dropped frames faster than 1x, and the screen got fewer new pictures than it would with fewer frames decoded: they are
     * from now on (see FrameThinning), the first video too, in the player that plays: its size and codec stay, and nothing reloads.
     * P48M563T: 720p60 at 1.75-2x dropped 8754 frames in 14 min before it went to 720p30. Short again, fewer still, then the fixes of the
     * format, as for one whose screen gets enough. Not at a frame rate no decoder declares for the size: thinned to 60 a second, it's still
     * beyond it. Not over a user's minimum or pick: neither is left.
     * <p>
     * Another codec's that left the screen short is counted (see FrameThinning#addShort): thinned AVC may play in its place, now (see
     * #findThinnedOfSize) and from the start of the videos to come (see #applySpeedCodec).
     *
     * @return whether fewer are decoded from now on: no other fix is made
     */
    private boolean applyFrameThinning(String kind, PlayerFailure failure) {
        Video video = getVideo();
        FormatItem playing = getPlayer() != null ? getPlayer().getVideoFormat() : null;

        if (!PlaybackHealth.KIND_FRAME_DROPS.equals(kind) || playing == null || video == null || video.videoId == null || isEmbedPlayer()
                || VideoDecoderState.isTunneling() || TrackSelectorUtil.isFrameRateBeyondDecoder(getTrackFormat(playing))) {
            return false;
        }

        float speed = getSpeed();
        String codec = getCodecName(playing);
        int size = Math.min(playing.getWidth(), playing.getHeight());
        float frameRate = getToldFrameRate(playing);

        if (!TrackSelectorUtil.isAvcCodec(codec)) {
            if (isScreenShort(failure)) {
                FrameThinning.addShort(getContext(), video.videoId, codec, size, frameRate, speed);
            }

            return false;
        }

        int target = FrameThinning.onDropped(getContext(), video.videoId, codec, size, frameRate, speed,
                getFloatDetail(failure, "newPicturesPerSecond"), getFloatDetail(failure, "refreshRate"));

        if (target <= 0) {
            return false;
        }

        Log.d(TAG, "%s left the screen short at %sx: %s frames a second decoded from now on", playing, speed, target);
        failure.action("thin_frames:" + target);

        return true;
    }

    /**
     * Of frame drops: the screen got fewer new pictures than it would with an AVC video thinned (see FrameThinning#isShort). Not when it
     * isn't known.
     */
    private static boolean isScreenShort(PlayerFailure failure) {
        return FrameThinning.isShort(getFloatDetail(failure, "newPicturesPerSecond"), getFloatDetail(failure, "refreshRate"));
    }

    /**
     * -1 when it has none
     */
    private static float getFloatDetail(PlayerFailure failure, String name) {
        Object value = failure.getDetail(name);

        return value instanceof Number ? ((Number) value).floatValue() : -1;
    }

    /**
     * The frames dropped leave the screen under FEW_NEW_PICTURES new ones a second, and under half of the video's own rate (a slideshow's
     * 10 fps isn't drops): the decoder is far from keeping up, and a second report only comes 6 s later. HGQ3663D #1: 8.5 a second of a
     * 4K50 AV1 at 2x, nothing done, and the user had picked 720p as the second report's fix came. Not in a start's first seconds: the
     * burst of a decoder that catches up is over by itself (2VBBTSYQ: 16 of 19 starts at 4K60).
     */
    private boolean isPictureNearlyStill(PlayerFailure failure) {
        float newPictures = getFloatDetail(failure, "newPicturesPerSecond");
        FormatItem playing = getPlayer() != null ? getPlayer().getVideoFormat() : null;

        return newPictures >= 0 && newPictures < FEW_NEW_PICTURES && playing != null && newPictures < playing.getFrameRate() / 2
                && getLongDetail(failure, "playedMs") >= DROPS_START_MS;
    }

    /**
     * The format playing is AVC with fewer of its frames decoded for the speed (see FrameThinning)
     */
    private boolean isPlayingThinned() {
        return getPlayer() != null && !isEmbedPlayer() && isThinned(getPlayer().getVideoFormat(), getSpeed());
    }

    private static boolean isThinned(@Nullable FormatItem playing, float speed) {
        return playing != null && FrameThinning.isThinned(getCodecName(playing), getToldFrameRate(playing), speed);
    }

    /**
     * The format's frame rate, -1 when its stream doesn't tell it (e.g. some live ones): FormatItem#getFrameRate takes 30 then, and none
     * of its frames are left out (see DebugInfoMediaCodecVideoRenderer#shouldDropInputBuffer)
     */
    private static float getToldFrameRate(FormatItem format) {
        Format trackFormat = getTrackFormat(format);

        return trackFormat != null && trackFormat.frameRate > 0 ? format.getFrameRate() : -1;
    }

    /**
     * The playback's speed, 1 with no player
     */
    private float getSpeed() {
        return getPlayer() != null ? getPlayer().getSpeed() : 1;
    }

    /**
     * In place of the format playing, which drops frames at the speed, this one could play with fewer of its frames decoded (see
     * FrameThinning): AVC of too high a rate at the speed, another codec's or size's, that its decoder declares. Not a live stream's:
     * most are made with no frames to leave out.
     */
    private boolean canPlayThinned(FormatItem format, FormatItem playing, float speed) {
        String codec = getCodecName(format);
        boolean isPlaying = codec != null && codec.equals(getCodecName(playing))
                && Math.max(format.getWidth(), format.getHeight()) == Math.max(playing.getWidth(), playing.getHeight());

        return !isPlaying && isOfflineVideo() && FrameThinning.canThin(codec, getToldFrameRate(format), speed)
                && !TrackSelectorUtil.isFrameRateBeyondDecoder(getTrackFormat(format));
    }

    /**
     * Of the size and frame rate playing, too many frames a second at the speed, the AVC format: thinned (see FrameThinning) it keeps the
     * size where every codec of it drops frames. A Sansui's 1080p50 at 1.5x dropped up to 28 % in AV1, 27 % in VP9 and 19 % in AVC
     * (M9VD87Y0, 0MN3HFCF, 1FYC7KC1), and went from one to the other, then to 720p. Null for none, or one that dropped frames thinned on
     * the device.
     *
     * @param dropKinds the kind that blocked it is added to it (see addFrameDropKind)
     */
    @Nullable
    private FormatItem findThinnedOfSize(@Nullable FormatItem playing, float speed, List<String> dropKinds) {
        List<FormatItem> videoFormats = getPlayer() != null ? getPlayer().getVideoFormats() : null;

        if (playing == null || videoFormats == null || !isRateBeyondAtSpeed(playing, speed)) {
            return null;
        }

        int size = Math.max(playing.getWidth(), playing.getHeight());

        for (FormatItem format : videoFormats) {
            if (Math.max(format.getWidth(), format.getHeight()) != size || Math.abs(format.getFrameRate() - playing.getFrameRate()) > 1
                    || !canPlayThinned(format, playing, speed)) {
                continue;
            }

            return isDroppingAsKept(format, true, speed, dropKinds) ? null : format;
        }

        return null;
    }

    /**
     * The format dropped frames on the device at the speed, as it would be played: thinned (see FrameThinning), or all of its frames
     *
     * @param dropKinds its kind is added to it if so
     */
    private boolean isDroppingAsKept(FormatItem format, boolean isThinned, float speed, List<String> dropKinds) {
        String kind = isThinned ? FrameThinning.thinnedKindOf(getContext(), Math.min(format.getWidth(), format.getHeight()),
                format.getFrameRate(), speed) : getFrameDropKind(format, getCodecName(format), speed);
        int dropped = FrameDropCodecs.count(getContext(), kind);

        // Told once: the list has a format of a kind for each of its bitrates
        if (dropped > 0 && !dropKinds.contains(kind + " dropped " + dropped)) {
            addFrameDropKind(dropKinds, kind, "dropped " + dropped);
        }

        return dropped > 0;
    }

    /**
     * The format found by #findKeptRateFormat or #findThinnedOfSize plays in the player that plays, for this video only: thinned from its
     * start when its rate is too many at the speed
     */
    private void applyKeptRateFormat(FormatItem format, @Nullable FormatItem playing, PlayerFailure failure, List<String> dropKinds) {
        float speed = getSpeed();

        if (isRateBeyondAtSpeed(format, speed)) {
            startThinned(format, speed);

            if (!Helpers.equals(getCodecName(format), getCodecName(playing))) {
                failure.action("other_codec:" + getCodecName(format));
            }

            if (playing != null && getQualityHeight(format) < getQualityHeight(playing)) {
                failure.action("lower_quality");
            }

            failure.action("thin_frames:" + FrameThinning.getTarget());
        } else {
            failure.action("lower_fps:" + Math.round(format.getFrameRate()));
        }

        applyLowerFrameRateLimit(format, dropKinds);
        setLowerFormat(format);
    }

    private void startThinned(FormatItem format, float speed) {
        FrameThinning.start(getContext(), Math.min(format.getWidth(), format.getHeight()), format.getFrameRate(), speed);
    }

    /**
     * The codec playing drops frames at its rate on video after video (see onHealthFailure): another codec of the same size, or with every
     * other one of the size dropping at its rate too (or none), the next size down, else the same size at a lower frame rate. For this
     * video only.
     *
     * @param dropKinds the kinds of FrameDropCodecs that blocked an option or were chosen are added to it (see addFrameDropKind)
     */
    private void applyCodecDropsFix(@Nullable FormatItem video, PlayerFailure failure, List<String> dropKinds) {
        float speed = getPlayer() != null ? getPlayer().getSpeed() : 1;
        FormatItem thinned = isScreenShort(failure) ? findThinnedOfSize(video, speed, dropKinds) : null;

        if (thinned != null) {
            applyKeptRateFormat(thinned, video, failure, dropKinds);
            return;
        }

        // Dropped at 45 frames a second: not another codec at all of them
        if (isThinned(video, speed)) {
            applyDropsLowering(video, failure, dropKinds);
            return;
        }

        FormatItem other = findOtherVideoCodec(video, speed, dropKinds);
        String otherKind = other != null ? getFrameDropKind(other, getCodecName(other), speed) : null;

        // Every other codec of the size dropped at its rate too: another one drops as well, the next size down (BQJTQQ6T #3: AVC 1080p50
        // at 1.6x went to VP9, which dropped 130 of 807 frames, as AV1 had). In the player that plays, as #applyDisplaySizeLowering does.
        boolean isEveryCodecDropping = other == null || FrameDropCodecs.hasDropped(getContext(), otherKind);

        if (isEveryCodecDropping) {
            applyDropsLowering(video, failure, dropKinds);
            return;
        }

        if (applyVideoCodecLimit(other)) {
            addFrameDropKind(dropKinds, otherKind, "chosen");
            failure.action("other_codec:" + getCodecName(other)).action("restart_engine");
            mVideoLoaderController.restartEngine(failure.getKind());
        }
    }

    /**
     * No other codec to play the size on (see applyCodecDropsFix), or its drops went on with no fix (see onHealthFailure): the next size
     * down, in the player that plays, as #applyDisplaySizeLowering does; with nothing smaller allowed, the same size at a lower frame
     * rate. At a speed that makes the frame rate too many (see #isRateBeyondAtSpeed), a lower frame rate first. For this video only.
     */
    private void applyDropsLowering(@Nullable FormatItem video, PlayerFailure failure, List<String> dropKinds) {
        // The frame rate at the speed is the decoder's load, at any size: 60 fps at 2x is 120. A format of a rate that keeps under it,
        // the biggest, before any size down at 60 fps. E2S887JN #1-#6: 4K60 at 2x went 4K, 1440p, 1080p, 720p at 60 fps, each dropping
        // 25-45% of its frames, before 720p30, which dropped 10 in 10 s; 0PH4WF62 #4, #6, #8 the same at 720p.
        // Where the screen is short of new pictures, an AVC one of too high a rate counts as one that keeps under it, thinned (see
        // FrameThinning): 1080p60 before 720p30.
        float speed = getSpeed();
        boolean isShort = isScreenShort(failure);
        FormatItem keptRate = isRateFirst(video, speed) ? findKeptRateFormat(video, speed, isShort, dropKinds)
                : isShort ? findThinnedOfSize(video, speed, dropKinds) : null;

        if (keptRate != null) {
            applyKeptRateFormat(keptRate, video, failure, dropKinds);
            return;
        }

        FormatItem lower = lowerVideoFormat(Integer.MAX_VALUE);

        if (lower != null) {
            failure.action("lower_quality");
            setLowerFormat(lower);
            return;
        }

        // Nothing smaller allowed (720p or the user's minimum, see lowerVideoFormat): the same size at a lower frame rate the video
        // offers, else no fix. Another codec that dropped too went back and forth: S1AVSRBN's 720p60 videos went VP9 to AVC and back on
        // the same video 8-10 s apart, 13 engine restarts in 4.5 h, while VP9 720p30 (offered for them) dropped 1 of 327 frames. In the
        // player that plays, as the size down is: an engine restart reloads from the network, and 0PH4WF62's two restarts for 720p30
        // never played, their connects hanging.
        FormatItem slower = applyLowerFrameRate(video, dropKinds);

        if (slower != null) {
            failure.action("lower_fps:" + Math.round(slower.getFrameRate()));
            setLowerFormat(slower);
        } else if (tellDropsAtMinimum(video)) {
            failure.action("drops_at_minimum");
        }
    }

    /**
     * Frame drops at a speed that nothing the user's minimum allows fixes (see applyDropsLowering, applySpeedCodec), and a format below it
     * would keep up (see #findKeptRateFormatBelowMinimum): told once a video, not lowered past it. The user set it: P48M563T set 1080 after
     * 18 lowerings at 2x of videos that offer 1080p at 60 fps only, where 1080p60 at 2x dropped 50-90 % of its frames and 720p30 almost
     * none.
     *
     * @return whether it was told
     */
    private boolean tellDropsAtMinimum(@Nullable FormatItem playing) {
        Video video = getVideo();
        Context context = getContext();

        if (playing == null || video == null || context == null || isEmbedPlayer() || !isRateBeyondAtSpeed(playing, getSpeed())
                || Helpers.equals(video.videoId, mDropsAtMinimumToldVideoId)) {
            return false;
        }

        FormatItem below = findKeptRateFormatBelowMinimum(playing);

        if (below == null) {
            return false;
        }

        mDropsAtMinimumToldVideoId = video.videoId;
        MessageHelpers.showLongMessage(context, context.getString(R.string.msg_drops_at_minimum, describeQuality(playing),
                describeSpeed(getPlayer().getSpeed()), describeQuality(below), getPlayerData().getMinVideoHeight() + "p"));

        return true;
    }

    /**
     * As findKeptRateFormat, of the formats below the user's minimum: the biggest whose frame rate at the speed keeps within
     * MAX_KEPT_FRAME_RATE and that hasn't dropped frames on the device at its rate. Null for none.
     */
    @Nullable
    private FormatItem findKeptRateFormatBelowMinimum(FormatItem playing) {
        List<FormatItem> videoFormats = getPlayer() != null ? getPlayer().getVideoFormats() : null;

        if (videoFormats == null) {
            return null;
        }

        float speed = getPlayer().getSpeed();
        int minHeight = getMinLoweredHeight(playing);
        FormatItem kept = null;
        int keptSize = -1;

        for (FormatItem format : videoFormats) {
            String codec = getCodecName(format);
            int formatSize = Math.max(format.getWidth(), format.getHeight());

            if (codec == null || formatSize <= keptSize || format.getFrameRate() <= 0
                    || format.getFrameRate() * speed > MAX_KEPT_FRAME_RATE + 1 || getQualityHeight(format) >= minHeight
                    || FrameDropCodecs.count(getContext(), getFrameDropKind(format, codec, speed)) > 0) {
                continue;
            }

            kept = format;
            keptSize = formatSize;
        }

        return kept;
    }

    /**
     * E.g. "1080p60" for a message
     */
    private static String describeQuality(FormatItem format) {
        return getQualityHeight(format) + "p" + Math.round(format.getFrameRate());
    }

    /**
     * E.g. "2x", "1.5x" for a message
     */
    private static String describeSpeed(float speed) {
        float rounded = Math.round(speed * 100) / 100f;

        return (rounded == (int) rounded ? String.valueOf((int) rounded) : String.valueOf(rounded)) + "x";
    }

    /**
     * At the speed, a lower frame rate before a smaller size (see findKeptRateFormat): past RATE_FIRST_FRAME_RATE frames a second, or past
     * MAX_KEPT_FRAME_RATE when the next size down of the codec at the same rate dropped frames on the device at it (its FrameDropCodecs
     * kind), or there's none. NNF0PYTN #1, #4, FZC0NPQA #1: at 1.5x on a 913 MB TV every 1080p50 (75 frames/s) dropped 30-40 %, and AVC
     * 720p50 played 15 min twice with 0.2 % dropped, where the rate first gives 720p25. At 2x (120 frames/s) 720p60 dropped 13-40 % too
     * (P48M563T), and VP9 720p30 kept up (QSWZQWT2 #2: 9 dropped in 19 s).
     */
    private boolean isRateFirst(@Nullable FormatItem video, float speed) {
        if (!isRateBeyondAtSpeed(video, speed)) {
            return false;
        }

        if (video.getFrameRate() * speed > RATE_FIRST_FRAME_RATE) {
            return true;
        }

        FormatItem smaller = findNextSizeDownAtRate(video);
        String kind = smaller != null ? getFrameDropKind(smaller, getCodecName(smaller), speed) : null;

        return kind == null || FrameDropCodecs.count(getContext(), kind) > 0;
    }

    /**
     * Of the stream's formats of the codec and frame rate playing, the biggest smaller than it, not below the user's minimum: null for none
     */
    @Nullable
    private FormatItem findNextSizeDownAtRate(FormatItem playing) {
        List<FormatItem> videoFormats = getPlayer() != null ? getPlayer().getVideoFormats() : null;
        String codec = getCodecName(playing);

        if (videoFormats == null || codec == null) {
            return null;
        }

        int size = Math.max(playing.getWidth(), playing.getHeight());
        int minHeight = getMinLoweredHeight(playing);
        FormatItem result = null;
        int resultSize = -1;

        for (FormatItem format : videoFormats) {
            int formatSize = Math.max(format.getWidth(), format.getHeight());

            if (codec.equals(getCodecName(format)) && formatSize > resultSize && formatSize < size
                    && Math.abs(format.getFrameRate() - playing.getFrameRate()) <= 1 && getQualityHeight(format) >= minHeight) {
                result = format;
                resultSize = formatSize;
            }
        }

        return result;
    }

    /**
     * The format playing is past MAX_KEPT_FRAME_RATE frames a second at the playback's speed (e.g. 60 fps at 1.5x)
     */
    private static boolean isRateBeyondAtSpeed(@Nullable FormatItem video, float speed) {
        return video != null && speed > 1.01f && video.getFrameRate() > 0 && video.getFrameRate() * speed > MAX_KEPT_FRAME_RATE + 1;
    }

    /**
     * Of the stream's formats no bigger than the one playing and not below the user's minimum, the biggest whose frame rate at the speed
     * keeps within MAX_KEPT_FRAME_RATE and that hasn't dropped frames on the device at its rate (see FrameDropCodecs): of the codec
     * playing first. Null for none.
     *
     * @param isShort the one playing leaves the screen short of new pictures (see FrameThinning): an AVC one keeps within it at any rate,
     *                thinned. Of its size, one that needs no thinning first, its frames are evenly spaced.
     * @param dropKinds the kinds that blocked an option are added to it
     */
    @Nullable
    private FormatItem findKeptRateFormat(@Nullable FormatItem playing, float speed, boolean isShort, List<String> dropKinds) {
        List<FormatItem> videoFormats = getPlayer() != null ? getPlayer().getVideoFormats() : null;

        if (playing == null || videoFormats == null) {
            return null;
        }

        int size = Math.max(playing.getWidth(), playing.getHeight());
        int minHeight = getMinLoweredHeight(playing);
        String playingCodec = getCodecName(playing);
        FormatItem kept = null;
        int keptSize = -1;
        boolean isKeptThinned = false;

        for (FormatItem format : videoFormats) {
            String codec = getCodecName(format);
            int formatSize = Math.max(format.getWidth(), format.getHeight());
            boolean isThinned = isRateBeyondAtSpeed(format, speed);

            if (codec == null || formatSize <= 0 || formatSize > size || format.getFrameRate() <= 0
                    || isThinned && !(isShort && canPlayThinned(format, playing, speed)) || getQualityHeight(format) < minHeight
                    || isDroppingAsKept(format, isThinned, speed, dropKinds)) {
                continue;
            }

            boolean isBetterOfSize = isThinned == isKeptThinned ? codec.equals(playingCodec) && !codec.equals(getCodecName(kept))
                    : isKeptThinned;

            if (formatSize > keptSize || formatSize == keptSize && isBetterOfSize) {
                kept = format;
                keptSize = formatSize;
                isKeptThinned = isThinned;
            }
        }

        return kept;
    }

    /**
     * The format, or of its size the one at the next frame rate down that hasn't dropped frames on the device at its rate (see
     * FrameDropCodecs), of its codec first: the format itself when none of them hasn't
     *
     * @param dropKinds the kinds that blocked an option are added to it, and the one chosen instead
     */
    private FormatItem findNotDroppingRate(FormatItem format, List<String> dropKinds) {
        List<FormatItem> videoFormats = getPlayer() != null ? getPlayer().getVideoFormats() : null;
        float speed = getPlayer() != null ? getPlayer().getSpeed() : 1;
        String codec = getCodecName(format);
        FormatItem candidate = format;

        while (candidate != null && videoFormats != null) {
            String kind = getFrameDropKind(candidate, getCodecName(candidate), speed);
            int dropped = kind != null ? FrameDropCodecs.count(getContext(), kind) : 0;

            if (dropped <= 0) {
                if (candidate != format) {
                    addFrameDropKind(dropKinds, kind, "chosen");
                }

                return candidate;
            }

            addFrameDropKind(dropKinds, kind, "dropped " + dropped);
            candidate = findSlowerOfSize(videoFormats, candidate, codec);
        }

        return format;
    }

    /**
     * For the failure's frameDropKinds: a kind of FrameDropCodecs consulted for a fix of frame drops, e.g. "vp9 720p30 dropped 2" for one
     * that blocked an option (on 2 videos), "avc 720p30 chosen"
     */
    private static void addFrameDropKind(@Nullable List<String> dropKinds, @Nullable String kind, String state) {
        if (dropKinds != null && kind != null) {
            dropKinds.add(kind + " " + state);
        }
    }

    /**
     * Bigger than the display can show, dropping frames: its size there looks the same and is less to decode, for this video, the first
     * one too, and the run's next videos of its kind from their start (see applyDisplaySizeAtStart). C2TJMVW6 #1, #2: a live stream's
     * VP9 1080p60 on a 720p TV dropped 102 of 182 frames, then 137 of 214, on a decoder that declares 1080p60, and the user left
     * after 35 s and 8 s; 3TKGJY3Z #1: VP9 1080p25 on a 720p TV, 31 of 91. Not a card's preview: its surface is small whatever the
     * display.
     * <p>
     * Switched in the player that plays (as #applySpeedCodec does), not by an engine restart: CQ4YADYT #1's restart took 5.2 s, the reload
     * was still buffering at 9.1 s, and the user left. Not for drops after the clock stood still (see PlaybackHealth#isDropsAfterStillClock):
     * the device held, not the decoder (CQ4YADYT #1 too).
     *
     * @return whether it was lowered, or left at the user's pick in the player (see allowDropsFixOverPick): no other fix is made
     */
    private boolean applyDisplaySizeLowering(String kind, PlayerFailure failure) {
        if (!PlaybackHealth.KIND_FRAME_DROPS.equals(kind) || getPlayer() == null || getVideo() == null || isEmbedPlayer()
                || Boolean.TRUE.equals(failure.getDetail("afterStillClock"))) {
            return false;
        }

        FormatItem video = getPlayer().getVideoFormat();
        int displaySize = getDisplaySize();
        FormatItem lower = displaySize > 0 && video != null && Math.max(video.getWidth(), video.getHeight()) > displaySize
                ? lowerVideoFormat(displaySize) : null;

        if (lower == null) {
            return false;
        }

        // Over the user's pick in the player for the video once, told why, as the other drop fixes are (see allowDropsFixOverPick): the
        // user's pick again after it stays. H83C8Z9R #2 and SV499798 #6: 1080p picked again after a lowering to the display's 720p was
        // lowered again within a second, each time. Handled: no other fix goes over it either.
        if (!allowDropsFixOverPick(failure, video)) {
            return true;
        }

        // Not to a rate that dropped frames on the device at that size: the same size at a lower one that hasn't (see FrameDropCodecs),
        // as the other drop fixes never go to one that has (S1AVSRBN, see findOtherVideoCodec). SV499798 #4, #6: lowered to AVC 720p60,
        // listed before 720p30, right after #5 had found it dropping and lowered it to 720p30, which played 2m18s with 4 drops.
        List<String> dropKinds = new ArrayList<>();
        lower = findNotDroppingRate(lower, dropKinds);

        if (!dropKinds.isEmpty()) {
            failure.detail("frameDropKinds", TextUtils.join(", ", dropKinds));
        }

        failure.action("lower_to_display");
        FormatAttempts.onSelected(FormatAttempts.REASON_DISPLAY_SIZE);
        PlayerCommands.onFormat(PlayerCommands.SOURCE_APP, FormatAttempts.REASON_DISPLAY_SIZE, lower, getPlayer().getPositionMs());
        getPlayer().setFormat(lower);
        // The next videos of the kind start at the display's size (see applyDisplaySizeAtStart), in the runs after this one too (see
        // DisplaySizeDrops)
        mDisplayDropCodec = getCodecName(video);
        mDisplayDropSize = Math.min(video.getWidth(), video.getHeight());
        mDisplayDropFps = video.getFrameRate();
        mDisplaySizeVideoId = getVideo().videoId;
        mIsDisplayDropRead = true;
        DisplaySizeDrops.remember(getContext(), mDisplayDropCodec, mDisplayDropSize, mDisplayDropFps, displaySize);

        return true;
    }

    /**
     * A format bigger than the display dropped frames on it this run (see applyDisplaySizeLowering): the next videos of its codec and
     * size, at its frame rate or above, start at the display's size before they drop. HQ5FT4V7 #1: the user's pick, AVC 1080p60, dropped
     * 109 of 422 frames in 7 s on a 720p TV before it was lowered, and each 1080p60 video after would have done the same. Not at a lower
     * frame rate: AVC 1080p30 played there with none dropped. Not over the user's pick in the player for the video, nor a card's preview.
     * <p>
     * The player starts most of them there itself (see #limitToDisplayAtStart): this is for the rest, e.g. none of the codec at that size.
     */
    private void applyDisplaySizeAtStart() {
        readDisplayDrop();

        String codec = mDisplayDropCodec;
        Video video = getVideo();

        if (codec == null || getPlayer() == null || video == null || video.videoId == null || isEmbedPlayer()
                || video.videoId.equals(mDisplaySizeVideoId) || video.videoId.equals(mFormatPickedVideoId)) {
            return;
        }

        FormatItem playing = getPlayer().getVideoFormat();
        int displaySize = getDisplaySize();

        if (playing == null || displaySize <= 0 || Math.max(playing.getWidth(), playing.getHeight()) <= displaySize
                || !codec.equals(getCodecName(playing)) || Math.min(playing.getWidth(), playing.getHeight()) != mDisplayDropSize
                || playing.getFrameRate() < mDisplayDropFps - 1) {
            return;
        }

        FormatItem lower = lowerVideoFormat(displaySize);

        if (lower == null) {
            return;
        }

        mDisplaySizeVideoId = video.videoId;
        Log.d(TAG, "%s dropped frames on the display before: %s instead", playing, lower);
        FormatAttempts.onSelected(FormatAttempts.REASON_DISPLAY_SIZE);
        PlayerCommands.onFormat(PlayerCommands.SOURCE_APP, FormatAttempts.REASON_DISPLAY_SIZE, lower, getPlayer().getPositionMs());
        getPlayer().setFormat(lower);
    }

    /**
     * What the runs before learnt of this display, once (see DisplaySizeDrops): MR5Y9GWG #1's TV dropped a quarter of the first ten
     * seconds of two 1080p60 starts, five hours and three runs after the lowering before it
     */
    private void readDisplayDrop() {
        if (mIsDisplayDropRead || getContext() == null) {
            return;
        }

        mIsDisplayDropRead = true;
        DisplaySizeDrops.Drop kept = DisplaySizeDrops.get(getContext(), getDisplaySize());

        if (kept != null && mDisplayDropCodec == null) {
            mDisplayDropCodec = kept.codec;
            mDisplayDropSize = kept.size;
            mDisplayDropFps = kept.frameRate;
        }
    }

    /**
     * As #applyDisplaySizeAtStart, by the player as it selects the video's tracks: before the bigger format's init is asked for, not after
     * (see DisplayLimit)
     */
    private void limitToDisplayAtStart(@Nullable String videoId) {
        if (getPlayer() == null || isEmbedPlayer()) {
            return;
        }

        readDisplayDrop();
        int displaySize = mDisplayDropCodec != null ? getDisplaySize() : -1;
        // The user's minimum, as any lowering's (see #lowerVideoFormat)
        int minHeight = getPlayerData().getMinVideoHeight();
        boolean isLimited = displaySize > 0 && mDisplayDropSize > Math.max(MIN_LOWERED_HEIGHT, minHeight)
                && videoId != null && !videoId.equals(mFormatPickedVideoId);

        setDisplayLimit(isLimited ? new DisplayLimit(mDisplayDropCodec, mDisplayDropSize, mDisplayDropFps, displaySize, minHeight) : null);
    }

    private void setDisplayLimit(@Nullable DisplayLimit limit) {
        // None, as before
        if (limit == null && mDisplayLimit == null) {
            return;
        }

        mDisplayLimit = limit;

        if (getPlayer() != null) {
            getPlayer().setDisplayLimit(limit);
        }
    }

    /**
     * The player started the video at the display's size (see #limitToDisplayAtStart): told once, as #applyDisplaySizeAtStart tells its own
     */
    private void noteStartedAtDisplaySize() {
        Video video = getVideo();

        if (mDisplayLimit == null || !mDisplayLimit.isApplied() || getPlayer() == null || video == null || video.videoId == null
                || video.videoId.equals(mDisplaySizeVideoId)) {
            return;
        }

        mDisplaySizeVideoId = video.videoId;
        FormatAttempts.onSelected(FormatAttempts.REASON_DISPLAY_SIZE);
        PlayerCommands.onFormat(PlayerCommands.SOURCE_APP, FormatAttempts.REASON_DISPLAY_SIZE, getPlayer().getVideoFormat(),
                getPlayer().getPositionMs());
    }

    /**
     * Frames were dropped on the kind of the format playing (its codec, size and frame rate, see FrameDropCodecs) in another video
     * before, of this run or one before
     *
     * @param dropKinds the kind playing is added to it, with the videos it dropped on (see addFrameDropKind)
     */
    private boolean isDroppingOnVideoAfterVideo(@Nullable FormatItem format, List<String> dropKinds) {
        String kind = getFrameDropKind(format, getCodecName(format));
        Video video = getVideo();

        if (kind == null || video == null || video.videoId == null) {
            return false;
        }

        int videos = FrameDropCodecs.add(getContext(), kind, video.videoId);
        addFrameDropKind(dropKinds, kind, "playing, dropped " + videos);

        return videos >= FRAME_DROP_VIDEOS;
    }

    /**
     * Of a video format with the codec, at the rate it's decoded at: e.g. "av1 1080p75" for 1080p50 at 1.5x (see FrameDropCodecs), null
     * when its codec or size isn't known. An AVC one that left the screen short there is played thinned, another kind (see
     * FrameThinning#kindOf).
     */
    @Nullable
    private String getFrameDropKind(@Nullable FormatItem format, @Nullable String codec) {
        return getFrameDropKind(format, codec, getPlayer() != null ? getPlayer().getSpeed() : 1);
    }

    /**
     * @param speed the playback's: the player's own reads the speed before the last set till its playback thread takes it (see
     *              #onSpeedChanged)
     */
    @Nullable
    private String getFrameDropKind(@Nullable FormatItem format, @Nullable String codec, float speed) {
        int size = format != null ? Math.min(format.getWidth(), format.getHeight()) : -1;

        if (codec == null || size <= 0) {
            return null;
        }

        return getToldFrameRate(format) > 0 ? FrameThinning.kindOf(getContext(), codec, size, format.getFrameRate(), speed)
                : FrameDropCodecs.kindOf(codec, size, format.getFrameRate(), speed);
    }

    /**
     * Mostly faster than 1x, the codec playing dropped frames at the rate it's decoded at on FRAME_DROP_VIDEOS other videos (see
     * FrameDropCodecs): another one of the same size that hasn't, from the start, as onHealthFailure picks after the drops and an engine
     * restart. 0HCC641V: each 1080p50 video at 1.5x played AV1 for 13-20 s of drops (6-14 % of its frames) till the user picked AVC in
     * the menu, which dropped too; VP9 kept up at that rate (9 of 808 frames in its first 10 s). At 1x the same codecs dropped none
     * (27XPFNZC), so at 1x only by what dropped in this process (see FrameDropCodecs#hasDroppedLately): E4BHS0RP #29-#38, five videos in
     * a row started at AVC 720p60, dropped most of their frames, and were lowered to 720p30 1.5 s in, which played clean. Once a video
     * (see #mSpeedCodecVideoId): the user's pick after it stays. Not a card's preview.<br/>
     * At 1x, a rate that two codecs dropped on one video goes down first (see #findSlowerThanDropped).
     */
    private void applySpeedCodec(float speed) {
        Video video = getVideo();

        if (getPlayer() == null || video == null || video.videoId == null || isEmbedPlayer()) {
            return;
        }

        FormatItem playing = getPlayer().getVideoFormat();
        boolean isFaster = speed > 1;

        // AVC that left the screen short of new pictures on the device at the rate: fewer frames decoded from its start (see
        // FrameThinning), the user's pick too, its format stays
        if (isFaster && playing != null && !TrackSelectorUtil.isFrameRateBeyondDecoder(getTrackFormat(playing))) {
            FrameThinning.startIfShort(getContext(), getCodecName(playing), Math.min(playing.getWidth(), playing.getHeight()),
                    getToldFrameRate(playing), speed);
        }

        if (video.videoId.equals(mSpeedCodecVideoId) || !isFaster && video.videoId.equals(mDroppedLatelyVideoId)) {
            return;
        }

        String kind = getFrameDropKind(playing, getCodecName(playing), speed);
        FormatItem slowerRate = !isFaster ? findSlowerThanDropped(playing, kind, speed) : null;

        if (slowerRate != null && applyLowerFrameRateLimit(slowerRate, new ArrayList<>())) {
            noteDropsAvoided(video.videoId, false);
            Log.d(TAG, "%s dropped frames, and another codec at its rate on the same video: %s instead", kind, slowerRate);
            FormatAttempts.onSelected(FormatAttempts.REASON_DROPPED_LATELY);
            PlayerCommands.onFormat(PlayerCommands.SOURCE_APP, FormatAttempts.REASON_DROPPED_LATELY, slowerRate,
                    getPlayer().getPositionMs());
            getPlayer().setFormat(slowerRate);
            return;
        }

        // On FRAME_DROP_VIDEOS videos, or on this one before: its own drops at the rate aren't another video's quirk. QERERR7C: a new
        // process re-opened A0pu-h9qjDc at 2x on AV1 1440p60 after the one before had lowered it three times for its drops, and it dropped
        // 45,214 frames.
        if (kind == null || FrameDropCodecs.count(getContext(), kind) < FRAME_DROP_VIDEOS
                && !(isFaster && FrameDropCodecs.hasVideo(getContext(), kind, video.videoId))) {
            return;
        }

        if (!isFaster && !FrameDropCodecs.hasDroppedLately(kind)) {
            return;
        }

        // Too many frames a second at the speed at any size (see #isRateBeyondAtSpeed): the biggest format whose rate keeps up, before
        // another codec at the same rate. AVC does thinned (see FrameThinning) where this one left the screen short of new pictures, of the
        // size playing at a rate that isn't too many yet.
        boolean isShort = isFaster && FrameThinning.wasShort(getContext(), getCodecName(playing),
                Math.min(playing.getWidth(), playing.getHeight()), getToldFrameRate(playing), speed);
        FormatItem keptRate = isRateFirst(playing, speed) ? findKeptRateFormat(playing, speed, isShort, new ArrayList<>())
                : isShort ? findThinnedOfSize(playing, speed, new ArrayList<>()) : null;

        if (keptRate != null && applyLowerFrameRateLimit(keptRate, new ArrayList<>())) {
            mSpeedCodecVideoId = video.videoId;

            if (isRateBeyondAtSpeed(keptRate, speed)) {
                startThinned(keptRate, speed);
            }

            Log.d(TAG, "%s drops frames at %sx: %s instead", kind, speed, keptRate);
            String reason = getQualityHeight(keptRate) == getQualityHeight(playing)
                    && Math.abs(keptRate.getFrameRate() - playing.getFrameRate()) <= 1 ? FormatAttempts.REASON_SPEED_CODEC
                    : FormatAttempts.REASON_SPEED_QUALITY;
            FormatAttempts.onSelected(reason);
            PlayerCommands.onFormat(PlayerCommands.SOURCE_APP, reason, keptRate, getPlayer().getPositionMs());
            getPlayer().setFormat(keptRate);
            return;
        }

        // Not at all of the frames for one that dropped them thinned
        FormatItem other = isThinned(playing, speed) ? null : findOtherVideoCodec(playing, speed, null);

        // Every other one of the size dropped frames at its rate too, or there's none: the next size down, for this video only. BQJTQQ6T:
        // at 1.6x AV1, AVC and VP9 1080p50 all dropped (VP9 130 of 807 frames in its first 10 s).
        if (other == null || FrameDropCodecs.hasDropped(getContext(), getFrameDropKind(other, getCodecName(other), speed))) {
            FormatItem lower = lowerVideoFormat(Integer.MAX_VALUE);

            if (lower != null) {
                // Not at a rate that dropped at that size (see #applyDisplaySizeLowering): E4BHS0RP's 1080p60 went to 720p60 first
                FormatItem slower = findNotDroppingRate(lower, new ArrayList<>());

                if (slower != lower && applyLowerFrameRateLimit(slower, new ArrayList<>())) {
                    lower = slower;
                }
            } else {
                // The smallest size allowed: at a lower frame rate, as the drops' own lowering does (see #applyDropsLowering)
                lower = applyLowerFrameRate(playing, new ArrayList<>());
            }

            if (lower != null) {
                noteDropsAvoided(video.videoId, isFaster);
                Log.d(TAG, "%s drops frames at %sx, as every codec of its size: %s instead", kind, speed, lower);
                String reason = isFaster ? FormatAttempts.REASON_SPEED_QUALITY : FormatAttempts.REASON_DROPPED_LATELY;
                FormatAttempts.onSelected(reason);
                PlayerCommands.onFormat(PlayerCommands.SOURCE_APP, reason, lower, getPlayer().getPositionMs());
                getPlayer().setFormat(lower);
            } else {
                // Nothing smaller the user's minimum allows: told what would keep up below it
                tellDropsAtMinimum(playing);
            }

            return;
        }

        noteDropsAvoided(video.videoId, isFaster);

        if (applyVideoCodecLimit(other)) {
            Log.d(TAG, "%s drops frames at %sx: %s instead", kind, speed, getCodecName(other));
            String reason = isFaster ? FormatAttempts.REASON_SPEED_CODEC : FormatAttempts.REASON_DROPPED_LATELY;
            FormatAttempts.onSelected(reason);
            PlayerCommands.onFormat(PlayerCommands.SOURCE_APP, reason, other, getPlayer().getPositionMs());
            getPlayer().setFormat(other);
        }
    }

    /**
     * The format playing is of a rate past MAX_SLOW_FRAME_RATE that another codec dropped frames at too, on the same video, lately (see
     * FrameDropCodecs#hasVideoOfBoth): the rate is what goes, not the codec or the size at that rate. Of the stream's formats of
     * MAX_SLOW_FRAME_RATE at most that haven't dropped frames on the device, the biggest, of the codec playing first: of the size playing,
     * or the next one down, down to the user's minimum itself. Null for none, and when sizes in between are offered: 4K60 isn't given
     * up for 720p30.<br/>
     * F3J3SVVA #23, #24: a live's 1080p60 dropped on VP9, then on AVC. #26-#29, the next video, 9 h later in another process: VP9 1080p60,
     * AVC 1080p60 and AVC 720p60 dropped one after the other for 34 s, and the user picked 720p30, which kept up.
     *
     * @param kind of the format playing (see #getFrameDropKind)
     */
    @Nullable
    private FormatItem findSlowerThanDropped(@Nullable FormatItem playing, @Nullable String kind, float speed) {
        List<FormatItem> videoFormats = getPlayer() != null ? getPlayer().getVideoFormats() : null;

        if (playing == null || kind == null || videoFormats == null || playing.getFrameRate() <= MAX_SLOW_FRAME_RATE + 1
                || !isRateDroppedByAnotherCodec(playing, kind, speed, videoFormats)) {
            return null;
        }

        int size = Math.max(playing.getWidth(), playing.getHeight());
        int minHeight = getMinLoweredHeight(playing);
        String playingCodec = getCodecName(playing);
        FormatItem slower = null;
        int slowerSize = -1;
        int nextSize = -1;

        for (FormatItem format : videoFormats) {
            String codec = getCodecName(format);
            int formatSize = Math.max(format.getWidth(), format.getHeight());

            if (codec == null || formatSize <= 0 || formatSize > size || getQualityHeight(format) < minHeight) {
                continue;
            }

            if (formatSize < size) {
                nextSize = Math.max(nextSize, formatSize);
            }

            if (format.getFrameRate() <= 0 || format.getFrameRate() > MAX_SLOW_FRAME_RATE + 1
                    || FrameDropCodecs.hasDropped(getContext(), getFrameDropKind(format, codec, speed))) {
                continue;
            }

            if (formatSize > slowerSize || formatSize == slowerSize && codec.equals(playingCodec)
                    && !codec.equals(getCodecName(slower))) {
                slower = format;
                slowerSize = formatSize;
            }
        }

        return slowerSize == size || slowerSize == nextSize ? slower : null;
    }

    /**
     * Another codec of the stream's, at the size and rate playing, dropped frames on a video this one did (see
     * FrameDropCodecs#hasVideoOfBoth)
     */
    private boolean isRateDroppedByAnotherCodec(FormatItem playing, String kind, float speed, List<FormatItem> videoFormats) {
        String playingCodec = getCodecName(playing);
        Set<String> codecs = new HashSet<>();

        for (FormatItem format : videoFormats) {
            String codec = getCodecName(format);

            if (codec != null && !codec.equals(playingCodec) && codecs.add(codec)
                    && FrameDropCodecs.hasVideoOfBoth(getContext(), kind, getFrameDropKind(playing, codec, speed))) {
                return true;
            }
        }

        return false;
    }

    /**
     * Once a video (see #applySpeedCodec): one picked for the normal speed is looked at again when it goes faster
     */
    private void noteDropsAvoided(String videoId, boolean isFaster) {
        if (isFaster) {
            mSpeedCodecVideoId = videoId;
        } else {
            mDroppedLatelyVideoId = videoId;
        }
    }

    /**
     * The size playing at a lower frame rate the video offers (e.g. 720p30 of a 720p60 video), for this video only: one that hasn't
     * dropped frames on the device at its rate (see FrameDropCodecs), of the codec playing first, else the list's first. A limit, as the
     * quality lowered is. H39TZ5YD #1 and EQ82C19S #2, #3 went from VP9 720p60 to AVC 720p30, not to the VP9 720p30 offered: so a VP9 720p
     * kind of 30 fps or less was in FrameDropCodecs (it counts the lower rates of a codec and size too, see FrameDropCodecs#count), most
     * likely a start's burst at a main thread's hold, which aren't counted anymore (see onHealthFailure). What blocked each option is
     * told now (see addFrameDropKind).
     *
     * @param dropKinds the kinds that blocked an option, and the one chosen, are added to it
     * @return the format, of the stream's list, null for none
     */
    @Nullable
    private FormatItem applyLowerFrameRate(@Nullable FormatItem playing, List<String> dropKinds) {
        if (getPlayer() == null || playing == null || playing.getFrameRate() <= 0) {
            return null;
        }

        List<FormatItem> videoFormats = getPlayer().getVideoFormats();
        int size = Math.max(playing.getWidth(), playing.getHeight());

        if (videoFormats == null || size <= 0) {
            return null;
        }

        float speed = getPlayer().getSpeed();
        String playingCodec = getCodecName(playing);
        int playingRate = Math.round(playing.getFrameRate());
        FormatItem lower = null;

        for (FormatItem format : videoFormats) {
            String codec = getCodecName(format);

            if (codec == null || Math.max(format.getWidth(), format.getHeight()) != size || format.getFrameRate() <= 0
                    || Math.round(format.getFrameRate()) >= playingRate) {
                continue;
            }

            String kind = getFrameDropKind(format, codec, speed);
            int dropped = FrameDropCodecs.count(getContext(), kind);

            if (dropped > 0) {
                // Told once: the list has a format of a kind for each of its bitrates
                if (!dropKinds.contains(kind + " dropped " + dropped)) {
                    addFrameDropKind(dropKinds, kind, "dropped " + dropped);
                }

                continue;
            }

            if (lower == null || codec.equals(playingCodec) && !codec.equals(getCodecName(lower))) {
                lower = format;
            }
        }

        if (lower == null || !applyLowerFrameRateLimit(lower, dropKinds)) {
            return null;
        }

        return lower;
    }

    /**
     * The format, of a lower frame rate, as the video's limit (see #applyLowerFrameRate): kept through its reloads, as a lowered
     * quality is
     *
     * @param dropKinds the one chosen is added to it
     * @return false when no limit could be made of it
     */
    private boolean applyLowerFrameRateLimit(FormatItem lower, List<String> dropKinds) {
        float speed = getPlayer() != null ? getPlayer().getSpeed() : 1;
        int frameRate = Math.round(lower.getFrameRate());
        FormatItem limit = ExoFormatItem.fromVideoSpec(String.format(Locale.US, "%d,%d,%d,%s", lower.getWidth(), lower.getHeight(),
                frameRate, getCodecName(lower)), false);

        if (limit == null) {
            return false;
        }

        addFrameDropKind(dropKinds, getFrameDropKind(lower, getCodecName(lower), speed), "chosen");
        getPlayerData().setTempVideoFormat(limit);
        mVideoFallback = limit;

        return true;
    }

    /**
     * The format of another codec than the one playing, of the same size and frame rate (see #applyCodecDropsFix), the first of the list,
     * as it prefers, that hasn't dropped frames on the device at its size and the rate it's decoded at (see FrameDropCodecs), else the
     * list's first of them: null for none. Never one that has: S1AVSRBN went VP9 to AVC and back, both dropping at 720p60 (see
     * #applyLowerFrameRate). 0HCC641V #2: with AVC preferred over VP9, AV1's other codec at 1.5x was AVC, which dropped frames too; once it
     * had on two videos, AVC's was VP9.
     * <p>
     * Not one of a lower frame rate: its drops aren't the ones of the rate the limit plays (see #applyVideoCodecLimit). S1AVSRBN: AVC 720p30
     * hadn't dropped, so VP9 720p60 went to AVC, which played 720p60 and dropped, and back. Nor of a higher one: twice the frames to decode
     * on a decoder that dropped. D5ZZKPFW #2: the user played VP9 720p30, set 1.5x, and the speed's swap (see #applySpeedCodec) went to
     * AVC 720p60, listed before AVC 720p30, which dropped 43 of 49 frames. A frame rate that isn't known (e.g. a live stream's) is any.
     *
     * @param speed the playback's, of the rates the drops are of (see FrameDropCodecs)
     * @param dropKinds the kinds that blocked an option are added to it, null for none (see addFrameDropKind)
     */
    @Nullable
    private FormatItem findOtherVideoCodec(@Nullable FormatItem playing, float speed, @Nullable List<String> dropKinds) {
        String codec = getCodecName(playing);

        if (getPlayer() == null || codec == null) {
            return null;
        }

        List<FormatItem> videoFormats = getPlayer().getVideoFormats();
        int size = Math.max(playing.getWidth(), playing.getHeight());

        if (videoFormats == null || size <= 0) {
            return null;
        }

        FormatItem other = null;
        int playingRate = Math.round(playing.getFrameRate());

        for (FormatItem format : videoFormats) {
            String otherCodec = getCodecName(format);

            if (otherCodec == null || otherCodec.equals(codec) || Math.max(format.getWidth(), format.getHeight()) != size
                    || playingRate > 0 && format.getFrameRate() > 0 && Math.round(format.getFrameRate()) != playingRate) {
                continue;
            }

            if (other == null) {
                other = format;
            }

            String kind = getFrameDropKind(format, otherCodec, speed);
            int dropped = FrameDropCodecs.count(getContext(), kind);

            if (kind == null || dropped == 0) {
                other = format;
                break;
            }

            // Told once: the list has a format of a kind for each of its bitrates
            if (dropKinds != null && !dropKinds.contains(kind + " dropped " + dropped)) {
                addFrameDropKind(dropKinds, kind, "dropped " + dropped);
            }
        }

        return other;
    }

    /**
     * The video plays at most the format's size and frame rate, of its codec, for this video only: kept through its reloads (see
     * #reapplyDecoderErrorFallback). Its frame rate, not 60 fps: the codec's highest up to 60 fps played a frame rate the one left didn't
     * (D5ZZKPFW #2: VP9 720p30 at 1.5x went to AVC 720p60, see #findOtherVideoCodec). 60 when it isn't known.
     *
     * @return false when the limit couldn't be made
     */
    private boolean applyVideoCodecLimit(FormatItem other) {
        int frameRate = other.getFrameRate() > 0 ? Math.round(other.getFrameRate()) : 60;
        FormatItem limit = ExoFormatItem.fromVideoSpec(String.format(Locale.US, "%d,%d,%d,%s", other.getWidth(), other.getHeight(),
                frameRate, getCodecName(other)), false);

        if (limit == null) {
            return false;
        }

        getPlayerData().setTempVideoFormat(limit);
        mVideoFallback = limit;

        return true;
    }

    /**
     * Of a long stall (see onLongBuffering): the video renderer wasn't ready, its decoder had taken input, and the audio one was ready
     * (or not told): the video decoder took what it was given and showed nothing
     */
    private static boolean isVideoDecoderStuck(PlayerFailure failure) {
        return Boolean.FALSE.equals(failure.getDetail("videoRendererReady"))
                && !Boolean.FALSE.equals(failure.getDetail("audioRendererReady"))
                && getLongDetail(failure, "videoInputBuffers") > 0;
    }

    /**
     * Of a start that never played, told from what its decoder has, not from the loading being held (see LOAD_HELD_STALL_MS): the
     * audio renderer is ready, the video's isn't, and its decoder, not tunneled, has taken input and shown no frame, with nothing out
     * of it for DECODER_STUCK_MS while seconds of the video were loaded past the position (see VideoDecoderState#getNoOutputMs).
     * Nothing it waits for comes later. Not a decoder on its way to a position: the frames it decodes to get there come out, however
     * slowly. Nor one with nothing to take: its media isn't loaded.
     *
     * @param failure with the decoder's and the renderers' details (see VideoDecoderState#addDetails, RendererWaits#addDetails)
     */
    @VisibleForTesting
    static boolean isStartDecoderStuck(PlayerFailure failure) {
        return isVideoDecoderStuck(failure)
                && Boolean.TRUE.equals(failure.getDetail("audioRendererReady"))
                && !Boolean.TRUE.equals(failure.getDetail("tunneled"))
                && (getLongDetail(failure, "videoRenderedFrames") == 0 || Boolean.TRUE.equals(failure.getDetail("videoFlushedInVain")))
                && getLongDetail(failure, "videoNoOutputMs") >= DECODER_STUCK_MS;
    }

    /**
     * It hasn't played yet, or its decoder was flushed and has shown nothing since (see applyDecoderFlush): a decoder that stands is
     * told by what it has then (see isStartDecoderStuck)
     */
    private boolean isWaitingForFirstFrame() {
        return !mBufferingDetector.isPlayable() || VideoDecoderState.isFlushedInVain();
    }

    /**
     * A start, or a picture flushed (see #isWaitingForFirstFrame), waits for a video decoder that stands: told by what it has (see
     * #isStartDecoderStuck), or by the loading held back with its buffer full LOAD_HELD_STALL_MS and the decoder showing nothing (see
     * #isVideoDecoderStuck)
     */
    private boolean isStartHeldByDecoder(PlayerFailure failure) {
        return isWaitingForFirstFrame() && (isStartDecoderStuck(failure)
                || LoadHolds.getHeldMs() >= LOAD_HELD_STALL_MS && isVideoDecoderStuck(failure));
    }

    /**
     * No picture came while the sound plays, and the video decoder, not tunneled, takes its input and gives nothing out: the engine is
     * restarted, as for a start that waits for such a decoder (see runLongBufferingAction). XEP8D10X #5: 1,453 buffers taken in 16 s of
     * sound and no frame, reported only as stalls, and nothing done till the user left. Once for the video, then its other codec.
     *
     * @return whether something was done
     */
    private boolean applyNoPictureRestart(PlayerFailure failure) {
        Video video = getVideo();

        if (video == null || video.videoId == null || isEmbedPlayer() || VideoDecoderState.isTunneling()
                || getLongDetail(failure, "renderedFrames") != 0 || VideoDecoderState.getNoOutputMs() < DECODER_STUCK_MS) {
            return false;
        }

        if (isStuckDecoderAgain()) {
            return applyStuckDecoderCodec(failure);
        }

        mStuckDecoderVideoId = video.videoId;
        failure.action("restart_engine");
        mVideoLoaderController.restartEngine(failure.getKind());

        return true;
    }

    /**
     * The picture stands still while the sound plays on, and the video decoder, not tunneled, has taken no sample for
     * DECODER_NO_INPUT_MS (see VideoDecoderState#getInputStillMs): the player plays, so its media is there to take, and the decoder
     * stands. Sent 1 ms on: the decoder is flushed and fed again from the keyframe before, inside the buffer (a seek to where it is
     * does nothing, see restartDecoderAfterPause). KWBGDHPX #39-#41, #48: OMX.realtek.video.decoder showed 8-11 frames of four AVC
     * starts, then its input stood at 54, 76, 102 and 25 buffers for 8 s with 5-9 s buffered and the sound on, and nothing was done;
     * #48 came back by itself 9.5 s in, with 132 frames dropped. Once for the video: a decoder that stands again after its flush isn't
     * helped by another, the engine is restarted then (see applyFlushedDecoderRestart). How long its input stood is recorded with the
     * freeze (videoInputStillMs), flushed or not.
     *
     * @return whether it was flushed, or the engine restarted
     */
    private boolean applyDecoderFlush(PlayerFailure failure) {
        long inputStillMs = VideoDecoderState.getInputStillMs();

        if (inputStillMs >= 0) {
            failure.detail("videoInputStillMs", inputStillMs);
        }

        Video video = getVideo();
        boolean isFlushedBefore = video != null && video.videoId != null && video.videoId.equals(mDecoderFlushVideoId);

        // Stood again after the flush, whatever its input did since
        if (isFlushedBefore) {
            failure.detail("afterDecoderFlush", true);
        }

        if (inputStillMs < DECODER_NO_INPUT_MS || getPlayer() == null || video == null || video.videoId == null) {
            return false;
        }

        if (isFlushedBefore) {
            return applyFlushedDecoderRestart(failure, video);
        }

        long positionMs = getPlayer().getPositionMs();
        long durationMs = getPlayer().getDurationMs();

        // Not past a video's end. A live stream's moves on, and it plays near it.
        if (positionMs < 0 || (isOfflineVideo() && durationMs > 0 && positionMs + 1 >= durationMs)) {
            return false;
        }

        mDecoderFlushVideoId = video.videoId;
        VideoDecoderState.onFlushed();
        failure.action("flush_decoder");
        Log.d(TAG, "The picture stands still, its decoder took no sample for %s ms: fed again from %s ms", inputStillMs, positionMs);
        getPlayer().setPositionMs(positionMs + 1);

        return true;
    }

    /**
     * The picture stood still again after its decoder was flushed (see applyDecoderFlush), the decoder taking no sample again: the
     * engine's restart releases it, as for a start's stuck decoder (see runLongBufferingAction). A freeze is reported once more after
     * the flush (see PlaybackHealth#onDecoderFlushed): a freeze is reported once for the format tried, and the flush's seek keeps it,
     * so one after the flush was never reported and nothing more was done. Its freeze has afterDecoderFlush. Once for the video. Not a
     * card's preview: it has no engine restart (see EmbedPlayerView).
     *
     * @return whether the engine was restarted
     */
    private boolean applyFlushedDecoderRestart(PlayerFailure failure, Video video) {
        if (video.videoId.equals(mDecoderRestartVideoId) || isEmbedPlayer()) {
            return false;
        }

        mDecoderRestartVideoId = video.videoId;
        failure.action("restart_engine");
        Log.d(TAG, "The picture stands still again after its decoder's flush, no sample taken: the engine is restarted");
        mVideoLoaderController.restartEngine(failure.getKind());

        return true;
    }

    /**
     * This video was reloaded for its video decoder taking input and showing nothing (see runLongBufferingAction), not in a card's
     * preview
     */
    private boolean isStuckDecoderAgain() {
        Video video = getVideo();

        return video != null && video.videoId != null && video.videoId.equals(mStuckDecoderVideoId) && !isEmbedPlayer();
    }

    /**
     * The video decoder took input and showed nothing again after the video's reload (see isStuckDecoderAgain), not tunneled: another
     * codec of the size and frame rate plays, for this video only (AX3FKJJ1 #1-#2: VP9 1080p30, avc1 1080p30 offered), even one that
     * dropped frames on the device (see FrameDropCodecs): its drops beat a picture that stands. Once for the video.
     *
     * @return whether its other codec plays, false for none
     */
    private boolean applyStuckDecoderCodec(PlayerFailure failure) {
        if (getPlayer() == null) {
            return false;
        }

        FormatItem other = findOtherVideoCodec(getPlayer().getVideoFormat(), getPlayer().getSpeed(), null);

        if (other == null || !applyVideoCodecLimit(other)) {
            return false;
        }

        mStuckDecoderVideoId = null;
        failure.action("other_codec:" + getCodecName(other)).action("restart_engine");
        mVideoLoaderController.restartEngine(failure.getKind());

        return true;
    }

    /**
     * The sound played silent from the start, for 15 s: AAC in the language of the track for this video, as for an audio decoder's
     * error, unless it's AAC already. The format is marked failed already (see ExoPlayerController#recordHealthFailure), and the
     * restart plays the video from here. Not for a track too small to carry a sound (RF6HBNNH #5 and #7: Opus at 3 and 4 kbps, which
     * is a video with no sound): its silence is the video's, and another format of it is as silent. Nor for a codec the device played with
     * sound lately (see SoundCodecs): its decoding and output work, the silence is the video's, e.g. a silent intro (CQHM6BGP #1: 2
     * minutes of it, reported at 15 s; it played AAC already, but on Opus, which had played 74 times there, it would have swapped to AAC
     * and restarted the engine for nothing). Not checking the sound again later instead: that intro was still silent at 30 s, and a
     * stream that's silent on the device would wait longer for its fix. The trade-off: a codec heard before whose stream of this video
     * alone is silent (none seen so far) stays silent.
     */
    private void applySilentAudioFallback(PlayerFailure failure) {
        FormatItem audio = getPlayer().getAudioFormat();
        Format format = audio != null && audio.getTrack() != null ? audio.getTrack().format : null;

        if (format != null && PlaybackHealth.isSoundlessBitrate(format.bitrate)) {
            return;
        }

        long heardAgoMs = SoundCodecs.getHeardAgoMs(getContext(), format != null ? format.sampleMimeType : null);

        if (heardAgoMs >= 0) {
            failure.detail("codecHeardAgoMs", heardAgoMs);
            return;
        }

        FormatItem fallback = applyAudioFallback(format);

        // None: AAC is played already, or its format isn't known. Nothing else to go on with.
        if (fallback == null) {
            return;
        }

        failure.action("audio_fallback:" + getFallbackName(fallback)).action("restart_engine");
        mVideoLoaderController.restartEngine(failure.getKind());
    }

    /**
     * A live stream's segments answer 404 on both tracks, and none came since, for a while (see LiveSegmentsGone): the stream ended,
     * or its URLs aren't served anymore. A reload asks for the same URLs, it takes the formats cached (FVNAAYZD: a stream that stopped
     * at 1:00:01 answered 404 for two minutes, through three stall reloads). Its formats are fetched again instead: of a stream still
     * live, they have new URLs; of one that ended, they aren't live anymore (see Video#sync(MediaItemFormatInfo)), it plays to its end,
     * and its metadata then says it ended (see SuggestionsController#onVideoLoaded); of one taken down, its reason shows. Not again for
     * the video within LIVE_REFETCH_MS.
     */
    @Override
    public void onLiveSegmentsGone(PlayerFailure failure) {
        Video video = getVideo();

        // Not over a fix already asked for (e.g. a stall's reload): its 404s come again after it, and are told again
        if (video == null || !video.isLive || mVideoLoaderController.isFixPending()) {
            return;
        }

        long nowMs = SystemClock.elapsedRealtime();

        if (Helpers.equals(video.videoId, mLiveRefetchVideoId) && nowMs - mLiveRefetchMs < LIVE_REFETCH_MS) {
            return;
        }

        mLiveRefetchVideoId = video.videoId;
        mLiveRefetchMs = nowMs;

        failure.action("refetch_formats").action("reload_video");
        YouTubeServiceManager.instance().invalidateFormatCache();
        mVideoLoaderController.reloadVideo(failure.getKind());
    }

    /**
     * A media segment of a video that plays was refused (HTTP 401 or 403), and isn't asked again (see
     * DashDefaultLoadErrorHandlingPolicy): the player plays what it has buffered, then fails with the refusal, and only then was the
     * fix picked and its formats fetched. 901AMFKK #1-#3: VISIONOS's DASH refused an audio and a video segment 8 s into a play, the
     * video played on 18.5 s to 0:59.9, and the reload after its engine error spent 7.0 s on the next client's formats. The fix that
     * error gets is picked now (see applyEngineErrorAction: the video's own client dropped, else the next client or the client's
     * poToken made again), and the formats it leads to are fetched while the buffer plays out (see
     * VideoLoaderController#prefetchForReload): the reload at the stop opens with them (see applyPreparedRefusalFix).<br/>
     * Once a source: the other track's refusal follows the first. Not a video that never played (its error comes at once, and has
     * fixes of its own), a live stream, a card's preview, one whose end is buffered (it ends, see runEngineErrorAction), nor over a fix
     * asked for already. Only the video formats' DASH: its 401 and 403 aren't sent again (see DashDefaultLoadErrorHandlingPolicy), the
     * stop is sure to come. SABR's refusals have fixes of their own: the refetch is made ready (see applySabrRefusedRefetch), the
     * wall's switch isn't. Not a merged source's HLS nor a URL list's file, whose fixes begin with other things.<br/>
     * A card's preview has no reload to make ready, but its client is counted all the same (see countPreviewRefusal).
     */
    @Override
    public void onMediaRefused(PlayerFailure failure) {
        Video video = getVideo();

        if (isEmbedPlayer()) {
            countPreviewRefusal(video, failure);
            return;
        }

        if (!isRefusalFixToPrepare(video)) {
            return;
        }

        if (PlayerFailure.PROTOCOL_SABR.equals(mVideoLoaderController.getFormatProtocol())) {
            if (!isAttestationPending() && !isSabrRefetchedLately(video)) {
                failure.action("refetch_player").action("prefetch_formats");
                prepareSabrRefetch(video);
            }

            return;
        }

        if (!PlayerFailure.PROTOCOL_DASH.equals(mVideoLoaderController.getFormatProtocol())) {
            return;
        }

        applyRefusedClientSwitch(failure);
        failure.action("prefetch_formats");
        prefetchForRefusal(video);
    }

    /**
     * The client whose DASH was refused isn't asked again: the video's own dropped, else the next client, or the client's poToken made
     * again
     */
    private void applyRefusedClientSwitch(PlayerFailure failure) {
        // Asked last by the formats' next fetch, unless its poToken is made again (see VideoInfoService#switchNextFormat). FH9JT01X
        // #5-#7: TV_SAMSUNG, the next one, was at the bot check, and the fetch came back with VISIONOS's formats, refused 3 s after the
        // reload.
        mVideoLoaderController.onClientRefused(mVideoLoaderController.getFormatClient());

        if (!applyClientPickDrop(failure) && !applyFallbackClientPick(failure)) {
            failure.action(switchNextClient());
        }
    }

    /**
     * A segment of a card's preview was refused, of the video formats' DASH: the client's servers refuse this network, as they would the
     * next video opened. E0DJGVMV #1, #2: VISIONOS's DASH, without a poToken, was refused past its first 35 s in a preview, and nothing
     * was made of it; 2.5 minutes later a video the user opened met the same refusal at a seek (#3-#5), 4.0 s without a picture. The
     * preview itself plays what it buffered, and ends (see runEngineErrorAction). Once a source, as onMediaRefused. Not SABR's: its
     * refusals may be of a poToken still being made, which moves no run (see applyAttestationWallSwitch).
     */
    private void countPreviewRefusal(@Nullable Video video, PlayerFailure failure) {
        if (video == null || video.videoId == null || video.isLive || mVideoLoaderController.isFixPending()
                || !PlayerFailure.PROTOCOL_DASH.equals(mVideoLoaderController.getFormatProtocol())
                || mPreviewRefusedSourceMs == mSourceChangedMs) {
            return;
        }

        mPreviewRefusedSourceMs = mSourceChangedMs;
        applyRefusedClientSwitch(failure);
    }

    /**
     * SABR's server refused a segment with an error of its own, which the player fails with once its buffer is played out: the player
     * response that fixes it (see applySabrProtocolErrorAction) is fetched meanwhile, as a DASH refusal's formats are (see
     * onMediaRefused). VJ5ETJKP #1: a session the server had asked for was refused sabr.no_video_selected with 66 s buffered, and the
     * fetch began as they ended, 1.04 s of black screen. Not when the client is the one that refuses the video: another is asked then.
     */
    @Override
    public void onSabrRefused(SabrProtocolError error) {
        Video video = getVideo();

        if (!isRefusalFixToPrepare(video) || !PlayerFailure.PROTOCOL_SABR.equals(mVideoLoaderController.getFormatProtocol())
                || isSabrClientRefusing(video, error)) {
            return;
        }

        prepareSabrRefetch(video);
    }

    /**
     * The video plays what it buffered, its source is refused, and nothing was made ready for the reload at its stop
     */
    private boolean isRefusalFixToPrepare(@Nullable Video video) {
        PlaybackView player = getPlayer();

        // A live stream that ended, played as a video over DASH, too: J1XWPBMV #2-#4: VISIONOS's was refused past 1:00, the buffer played
        // out, and only then was the next client asked, 2.9 s without a picture. SABR's has its own fixes for its end.
        boolean isEndedOverSabr = video != null && video.isLiveEnd
                && PlayerFailure.PROTOCOL_SABR.equals(mVideoLoaderController.getFormatProtocol());

        if (video == null || video.videoId == null || video.isLive || isEndedOverSabr || player == null || isEmbedPlayer()
                || !mBufferingDetector.isPlayable() || mVideoLoaderController.isFixPending() || isRefusalFixPrepared(video)) {
            return false;
        }

        long durationMs = player.getDurationMs();

        return durationMs <= 0 || player.getBufferedPositionMs() < durationMs - VIDEO_END_ERROR_THRESHOLD_MS;
    }

    private void prepareSabrRefetch(Video video) {
        YouTubeServiceManager.instance().reloadPlayerResponse(video.videoId, null);
        prefetchForRefusal(video);
    }

    private void prefetchForRefusal(Video video) {
        mRefusalFixVideoId = video.videoId;
        mRefusalFixSourceMs = mSourceChangedMs;
        mRefusalFixMs = SystemClock.elapsedRealtime();
        mRefusalFixUntilMs = Long.MAX_VALUE;
        mVideoLoaderController.prefetchForReload();
    }

    /**
     * Back in the app after a while, with a DASH video whose formats have no poToken (VISIONOS's) and little of it buffered: its server
     * may refuse the first request, its URLs served for about a minute then. Its formats are fetched again beside that request, and a
     * refusal is fixed with them at once, on the same client. Q7VV14QQ #1-#3: a live stream left 145 s was refused on the return, the
     * run's client was switched, and it played again 6.3 s later. When the server still serves them, nothing changes.
     */
    private void prepareReturn(long awayMs) {
        Video video = getVideo();
        PlaybackView player = getPlayer();

        if (awayMs < RETURN_REFETCH_MS || video == null || video.videoId == null || player == null || isEmbedPlayer()
                || !mBufferingDetector.isPlayable() || mVideoLoaderController.isFixPending() || isRefusalFixPrepared(video)
                || !PlayerFailure.PROTOCOL_DASH.equals(mVideoLoaderController.getFormatProtocol())
                || !mVideoLoaderController.isWithoutPoToken()
                || player.getBufferedPositionMs() - player.getPositionMs() >= RETURN_BUFFERED_MS) {
            return;
        }

        Log.d(TAG, "Back after " + awayMs / 1_000 + " s: fetching the formats again beside the video's first request");
        YouTubeServiceManager.instance().invalidateFormatCache();
        prefetchForRefusal(video);
        mRefusalFixUntilMs = mRefusalFixMs + RETURN_REFETCH_MS;
    }

    /**
     * The player response was fetched while the buffer played out (see prepareSabrRefetch): the video is reloaded with it. Else it's
     * fetched again by the reload, asked for here.
     *
     * @return whether it was made ready: the video is reloaded already
     */
    private boolean applyPreparedSabrRefetch(Video video, PlayerFailure failure) {
        failure.action("refetch_player");

        if (!isRefusalFixPrepared(video)) {
            YouTubeServiceManager.instance().reloadPlayerResponse(video.videoId, null);
            return false;
        }

        reloadWithPreparedFix(failure);

        return true;
    }

    /**
     * The device decodes none of the video's formats, e.g. VP9 and AV1 alone on a box without their decoders: its sound played over a
     * black screen, with nothing said, nor recorded (PlaybackHealth checks a video format's picture, and none is selected). The next
     * client is asked for this video first, once a video: it may have it in AVC, which every device decodes. The formats of that one
     * not decoded either, or no client to ask: the sound plays on, and the user is told why there's no picture. A card's preview ends.
     */
    @Override
    public void onNoPlayableVideo(boolean isLocked) {
        if (getVideo() == null || getPlayer() == null) {
            return;
        }

        PlayerFailure failure = newFailure(PlaybackHealth.KIND_NO_VIDEO).detail("noPlayableFormat", true);

        try {
            applyNoPlayableVideoAction(getVideo(), isLocked, failure);
        } finally {
            failure.record();
        }
    }

    private void applyNoPlayableVideoAction(Video video, boolean isLocked, PlayerFailure failure) {
        if (isEmbedPlayer()) {
            failure.action("finish_embed");
            getPlayer().finish();
            return;
        }

        if (mVideoLoaderController.isFixPending()) {
            failure.action("fix_pending");
            return;
        }

        // FIX (fork): the formats the player has are another video's (the next one is loading): not this one's to retry or tell of
        if (!mVideoLoaderController.isFormatOfVideo()) {
            failure.action("ignored_formats_of_other_video");
            return;
        }

        if (!Helpers.equals(video.videoId, mNoPlayableVideoId)) {
            mNoPlayableVideoId = video.videoId;
            String picked = mVideoLoaderController.pickNextClientForVideo();

            if (picked != null) {
                mVideoLoaderController.markPickNeedsVideoFrame();
                failure.action("client_for_video:" + picked).action("reload_video");
                mVideoLoaderController.reloadVideo(0, failure.getKind());
                return;
            }
        }

        failure.action("tell_no_picture");
        // Its sound plays on the client asked for it: that isn't remembered as the one that plays the video (see
        // VideoLoaderController#confirmClientPick), or it would be asked first for a week, with no picture either
        mVideoLoaderController.forgetWallClientPick();
        Context context = getContext();

        if (context != null) {
            MessageHelpers.showLongMessage(context, isLocked ?
                    context.getString(R.string.msg_no_playable_video_locked, context.getString(R.string.unlock_all_formats)) :
                    context.getString(R.string.msg_no_playable_video));
        }
    }

    /**
     * The video's fix was picked when a segment of the source playing was refused (see onMediaRefused), and no source opened since
     */
    private boolean isRefusalFixPrepared(@Nullable Video video) {
        return video != null && video.videoId != null && video.videoId.equals(mRefusalFixVideoId)
                && mRefusalFixSourceMs == mSourceChangedMs && SystemClock.elapsedRealtime() < mRefusalFixUntilMs;
    }

    /**
     * The refusal the player fails with, its buffer played out, had its fix picked when the segment was refused (see onMediaRefused):
     * nothing more is switched, the video is reloaded at once with the formats fetched since (see
     * VideoLoaderController#reloadWithPrefetch). The picture stands still till then: no second's wait.
     *
     * @return whether it was: the caller neither switches nor reloads
     */
    private boolean applyPreparedRefusalFix(Throwable error, PlayerFailure failure) {
        if (!isRefused(error) || !isRefusalFixPrepared(getVideo())
                || PlayerFailure.PROTOCOL_SABR.equals(mVideoLoaderController.getFormatProtocol())) {
            // SABR's: see applySabrRefusedRefetch
            return false;
        }

        reloadWithPreparedFix(failure);

        return true;
    }

    private void reloadWithPreparedFix(PlayerFailure failure) {
        mRefusalFixVideoId = null;
        // How long the formats' fetch had before the stop
        failure.detail("fixPreparedMsAgo", SystemClock.elapsedRealtime() - mRefusalFixMs);
        failure.action("prepared_fix").action("reload_video");
        mVideoLoaderController.reloadWithPrefetch(failure.getKind());
    }

    /**
     * @return the failure is held as a live head stand's, or counted on the stand's first (see holdLiveHeadStand): not recorded now
     */
    private boolean runLongBufferingAction(PlayerFailure failure) {
        boolean isHeld = false;
        // Of a line too slow for the format (see applyLineLowering)
        FormatItem lower = null;
        // The fixes below go on: a live stream that goes on is reloaded as before
        checkLiveEnd(failure);

        if (isStreamEnded() || isAtVideoEnd(VIDEO_END_THRESHOLD_MS)) {
            failure.action("play_end");
            getMainController().onPlayEnd();
        } else if (isOfflineVideo() && isAttestationPending()) {
            // Past its grace period, the server withholds the media while the poToken's attestation is pending: stalled at 0:59,
            // the same client's reload froze there (51AQC7FS). The SABR stream tells it as a PoTokenError (see
            // applySabrPoTokenAction): this is a stall it didn't tell. The same client once more first, where that error gets it too
            // (see applyStallPoTokenRefresh).
            if (!applyStallPoTokenRefresh(failure)) {
                applyAttestationWallSwitch(failure);
            }
        } else if (isOfflineVideo() && isSubtitlesEnabled() && LoadsInFlight.isLoading(Connections.TRACK_SUBTITLE)) {
            // Long loading subtitles cause hangs: their file or chunk still loading holds the start (see Connections#LOAD_SUBTITLE). Only then, and
            // off for the video only: with any subtitles on, every stall turned them off in the settings for good, whatever it waited
            // for (MZX5291X #108-#109, 2M97DBJ5 x8: a video chunk that never opened, and the user's subtitles are off since).
            failure.action("disable_subtitles_for_video").action("reload_video");
            disableSubtitlesForVideo();
            tellSubtitlesOff(getVideo(), null, false);
            mVideoLoaderController.reloadVideo(failure.getKind());
        } else if (isOfflineVideo() && LoadHolds.getHeldMs() >= LOAD_HELD_STALL_MS
                || (isOfflineVideo() || isLiveStream()) && isStartHeldByDecoder(failure)) {
            // The player holds its loading back, its buffer full, and waits all the same: what's buffered is past what a renderer has
            // to play. Not the connection, a wait doesn't help (96YV3AK4: 30-35 s buffered and nothing loaded for 20 s, a network wait
            // and a reload played 2 s more each time, six times), likely a tunneled decoder given all of it. It's given no more than
            // 2 s ahead now (see DebugInfoMediaCodecVideoRenderer#shouldFeedInput); should it happen anyway, the engine plays without
            // tunneling from now on.
            // Or a start that never played, whose decoder, not tunneled, stands with its media loaded and the audio ready, the loading
            // held or not (see isStartDecoderStuck, checkHeldLoad): the same fix, by what the decoder has. A live stream's too:
            // E2QP8JY9 #1, 74 buffers taken and no frame with 36 s buffered, was looked at for the stream's end and reloaded at 17 s.
            boolean isDecoderStuck = isVideoDecoderStuck(failure);

            if (VideoDecoderState.isTunneling()) {
                applyTunnelingOff(failure, true, TunnelingFallback.turnOff(getContext()));
            } else if (isDecoderStuck && isStuckDecoderAgain() && applyStuckDecoderCodec(failure)) {
                Log.d(TAG, "The video decoder took input and showed nothing again after a reload: its other codec");
            } else {
                // The video decoder took input and showed nothing (AX3FKJJ1 #1: 35 buffers, no frame in 20 s): reloaded once, then its
                // other codec (see applyStuckDecoderCodec)
                if (isDecoderStuck && getVideo() != null) {
                    mStuckDecoderVideoId = getVideo().videoId;
                }

                if (isDecoderStuck && !isEmbedPlayer()) {
                    // A reload keeps the decoders (see ExoPlayerController#resetPlayerState): only flushed, the stuck codec would play
                    // again. A stall's reload makes the video's anew (see VideoLoaderController#isStallReason), but the engine's restart
                    // releases the audio's too, as a reload did before. Not a card's preview: its reload releases them (its player isn't
                    // in foreground mode), and it has no engine restart (see EmbedPlayerView).
                    failure.action("restart_engine");
                    mVideoLoaderController.restartEngine(failure.getKind());
                } else {
                    failure.action("reload_video");
                    mVideoLoaderController.reloadVideo(failure.getKind());
                }
            }
        } else if (isOfflineVideo() && !mBufferingDetector.isPlayable() && isFirstStuckLoad()) {
            // One track's first segment came and the other's request hangs: the name resolved and the client's formats load, so
            // neither the DNS nor the client is to blame. Reloaded once for the video, then the fixes below. Not when the connection is
            // far too slow for the format: its request crawls rather than hangs, and the reload loads the same way (RK5CCPXB #1: 4K60
            // at 1.1 Mbps of 26.5 Mbps, the reload's first video chunk still loading 14.7 s in, the user left at 37 s). A load that
            // stopped (see FormatAttempts#isLoadStopped) hangs, it doesn't crawl. Nor when its crawls were cut on a line proven fast
            // enough for the format (see FormatAttempts#isCrawlBeatenByLine): the servers', left below, not the line's (C07Y4AGE #1).
            // Nor when the line proved fast enough in the last hours, with no cut since (see FormatAttempts#isCrawlBeatenByProvenLine:
            // WJTBS6E6 #4, lowered to 720p for a server's crawl, which then loaded at 46 Mbps).
            boolean isLineTooSlow = FormatAttempts.isFarTooSlow() && !FormatAttempts.isLoadStopped()
                    && !FormatAttempts.isCrawlBeatenByLine() && !FormatAttempts.isCrawlBeatenByProvenLine();

            if (isLineTooSlow && isFormatPickedForVideo()) {
                // The user picked the format in the player for this video: not lowered, told why, as the stalls below. C933VEE6 #6: 1440p
                // VP9 picked on 1.0 Mbps of its 8.8 was lowered to 720p without a word, and picked again in AV1 11 s later.
                failure.action("too_slow_for_pick");
                tellTooSlowForPick();

                if (keepLoading(failure)) {
                    mStuckLoadVideoId = null; // asked again or reloaded yet, should it stop
                    return false;
                }

                failure.action("reload_video");
                leaveCrawlingServer(failure);
                mVideoLoaderController.reloadVideo(failure.getKind());
            } else if (isLineTooSlow && lowerVideoQualityToThroughput()) {
                failure.action("lower_quality").action("restart_engine");
                mVideoLoaderController.restartEngine(failure.getKind());
            } else if (isStuckLoadArriving() && waitForSlowLoad(failure)) {
                // It still comes, no slower than the line: asked again, its media would come as slowly from the segment's beginning.
                // 4AZ9TAGF #4: 1.96 MB of a start's first 2.2 MB at 0.8 Mbps, the last byte 71 ms before, reloaded: 20.7 s again.
                mStuckLoadVideoId = null; // asked again or reloaded yet, should it stop
                return false;
            } else if (restartStuckLoad(failure)) {
                Log.d(TAG, "One track's request hangs: asked again alone, the other track stays loaded");
            } else {
                failure.action("stuck_load_reload").action("reload_video");
                // Not onto the server whose request hangs or crawls (F5D7BVNY #2: 4K at 549 kbps, the reload on the same server at
                // 348 kbps, and the user's pick a minute later at 21.6 Mbps on another)
                leaveCrawlingServer(failure);
                mVideoLoaderController.reloadVideo(failure.getKind());
            }
        } else if (isOfflineVideo() && !mBufferingDetector.isPlayable()) {
            int customDns = PlayerTweaksData.DNS_TYPE_GOOGLE;
            // What the player's new connections say of their lookup: only OkHttp's are told (the DNS setting is OkHttp's too), so
            // another engine's hang has nothing to go by, and the DNS isn't touched for it (S4PGCB6X #7: Cronet, the same timeouts
            // after the switch)
            Connections.Lookup lookup = Connections.getLookup();
            failure.detail("lookup", lookup.name().toLowerCase(Locale.US));

            // The DNS fix may be turned off in the DNS settings: the DNS chosen stays whatever happens (#93)
            if (lookup == Connections.Lookup.FAILING && getPlayerTweaksData().getPreferredDnsType() != customDns
                    && !mIsDnsFixRefuted && !getPlayerTweaksData().isNetworkErrorFixingDisabled()
                    && getPlayerTweaksData().isDnsFixEnabled()) {
                // The formats came, so the network is up, and the player's lookups failed or gave addresses none of which answer:
                // Google's DNS may give working ones. Kept if a video plays, put back if they fail the same way with it.
                // The DNS is read at each lookup (see PreferredDns in SharedModules): the engine's restart applies it, not the app's
                MessageHelpers.showLongMessage(getContext(), "Fixing incorrect DNS resolution...");
                mDnsFixFrom = getPlayerTweaksData().getPreferredDnsType();
                failure.action("dns_google").action("restart_engine");
                getPlayerTweaksData().setPreferredDnsType(customDns);
                mVideoLoaderController.restartEngine(failure.getKind());
            } else {
                // The DNS fix of the last start that hung didn't help: the lookups fail the same way with Google's
                if (lookup == Connections.Lookup.FAILING) {
                    undoDnsFix(failure);
                }

                long delayMs = RETRY_MS;
                // Its connections still in their lookup or connecting: no load error yet, the network all the same (QYZPW0FN #3: the
                // lookups hung 20 s, and the client was switched on a network that was down)
                String stuckConnection = Connections.getStuckConnection(STUCK_CONNECTION_MS);
                failure.detail("stuckConnection", stuckConnection);

                // One track's first segment came in this player and the other's never did (see VideoStarts#isOneTrackStuck): the
                // network is there, whatever its other connections did. V6Q9HA5D #3-#5, #7: the video loaded 2.2 MB at 100 Mbps each
                // time, the audio's init got nothing from its server, and the resets of the fallback host it was sent to next read as
                // an outage: four network waits (reloads after 0, 4, 8 and 16 s) in 2m33s, and no other client was ever asked.
                boolean isOneTrackLoaded = VideoStarts.isOneTrackStuck();
                failure.detail("oneTrackLoaded", isOneTrackLoaded ? true : null);

                if (!isOneTrackLoaded && (lookup == Connections.Lookup.FAILING
                        || LoadErrors.hasConnectionErrorWithin(CONNECTION_ERROR_WINDOW_MS) || stuckConnection != null)) {
                    // A load's connection failed (it didn't connect, or no answer came): every client streams from the same servers,
                    // another one wouldn't help (FARAJV5R #46, S4PGCB6X #10, #11, #15). Tried again later each time. Lookups that
                    // fail are the connection's too, before a load has failed on them: a reload's were still going 9.7 s in, and
                    // the stall after the next reload had no load error to go by while the network was down (QYZPW0FN #3: the
                    // client was switched, and the videos opened half an hour later still came from it).
                    failure.action("network_wait");
                    undoStallClientSwitch(failure);
                    waitForNetwork();
                    tellServerUnreachable(failure, lookup);
                    delayMs = getNetworkWaitMs(mStallRetries, getVideo().videoId);
                } else if (Helpers.equals(getVideo().videoId, mNetworkWaitVideoId)
                        && !Helpers.equals(getVideo().videoId, mOutageEndVideoId)) {
                    // The video waited for the network (network_wait) and hasn't played since: the lookups work again and its loads
                    // still crawl, the outage's end, not a client that hangs. Reloaded once more with the same client. V5MZD2W1 #10:
                    // after six network waits of one video, the stall as the network came back switched the client, and the next 27
                    // starts, over 6 hours, went to TV_SAMSUNG.
                    failure.action("outage_end_reload");
                    mOutageEndVideoId = getVideo().videoId;
                    undoStallClientSwitch(failure);
                } else if (isTooSlowToKeepUp() && Helpers.equals(getVideo().videoId, mFormatPickedVideoId)) {
                    // Its loads crawl, slower than the format plays (a load in flight counts, see FormatAttempts#isTooSlow): not a
                    // client that hangs, another streams from the same line. The user picked the format in the player for this video,
                    // so it isn't lowered: told why it doesn't play, and tried again later. KWF356ZZ #4-#6: the user put 4K back on a
                    // 3 Mbps line, and three client switches went round TV, TV_SAMSUNG, VISIONOS and TV_DOWNGRADED at 4K.
                    failure.action("too_slow_for_pick");
                    tellTooSlowForPick();

                    // What it loaded goes on, as a stall's does below: a reload loads the same format as slowly, from nothing
                    if (keepLoading(failure)) {
                        return false;
                    }

                    delayMs = mStallRetries.next(getVideo().videoId);
                } else if (isTooSlowToKeepUp() && lowerVideoQualityToThroughput()) {
                    // Its loads crawl: the size the line keeps up with, for this video, rather than another client at the same size
                    failure.action("lower_quality").action("restart_engine");
                    mVideoLoaderController.restartEngine(failure.getKind());
                    return false;
                } else if (isTooSlowToKeepUp() && isBelowMinimumOffered()) {
                    // Its loads crawl, and only sizes below the user's minimum are lower (see PlayerData#getMinVideoHeight): the line,
                    // not a client that hangs. Told why it doesn't play, and tried again later, as a format the user picked is.
                    if (onTooSlowForMinimum(failure) != null) {
                        failure.action("restart_engine");
                        mVideoLoaderController.restartEngine(failure.getKind());
                        return false;
                    }

                    // A start with 1.7 s of the 2.5 s it plays from was reloaded 27 s in, and took 10.5 s more
                    if (keepLoading(failure)) {
                        return false;
                    }

                    delayMs = mStallRetries.next(getVideo().videoId);
                } else if (lookup == Connections.Lookup.UNKNOWN && getNetworkErrorAgoMs() >= 0) {
                    // Nothing tells of its connections (the default and Cronet engines tell nothing, see Connections#getLookup), and
                    // the video's loads failed on their connection a short while ago: a hang of the network's, not the client's.
                    // PEXG2QKG #10: on the default engine, 42 s after the video's network reload for a connect timeout, minutes after
                    // five network waits, the stall moved it to VISIONOS, which stalled again 19 s later. The waits alone don't count:
                    // a stall after an outage's end is the client's (see outage_end_reload).
                    failure.action("network_wait");
                    failure.detail("networkErrorAgoMs", getNetworkErrorAgoMs());
                    undoStallClientSwitch(failure);
                    waitForNetwork();
                    delayMs = getNetworkWaitMs(mStallRetries, getVideo().videoId);
                } else if (isOneTrackLoaded && Connections.hasConnectTimeout(STUCK_CONNECTION_MS)) {
                    // One track loaded, and the player's connects time out (their TLS handshakes too): a network that lets them
                    // through to some servers only, whichever client asks. V621CS34 #2, KZT4NKF7 #14-#17: TLS to googlevideo timed out,
                    // the stall moved the video to another client, and the DASH clients after it failed worse (HTTP 403 on both
                    // tracks, the redirector refused). Waited for, reloaded on new connections, the user told which server.
                    failure.action("network_wait");
                    failure.detail("connectTimedOut", true);
                    undoStallClientSwitch(failure);
                    waitForNetwork();
                    tellServerUnreachable(failure, lookup);
                    delayMs = getNetworkWaitMs(mStallRetries, getVideo().videoId);
                } else if (!isOneTrackLoaded && (LoadsInFlight.isReceiving(RECEIVING_BYTE_MS, RECEIVING_MIN_KBPS)
                        || FormatAttempts.isCrawlCutWithin(RECEIVING_BYTE_MS, RECEIVING_MIN_KBPS))) {
                    // Its loads receive, only slowly (or did till one was just ended for it, and the rest asked for again): the line's,
                    // another client streams from the same one, and may not play the video at all. Left to them, then reloaded with the
                    // same client. BXN084BZ #8: the one client whose file played had read 320 KB in 20 s, 1.4 s of the video, with
                    // nothing lower to play; the stall left it for WEB (LOGIN_REQUIRED), and the fetch went through six clients back
                    // to one that was refused (403): 44 s lost.
                    if (waitForSlowLoad(failure)) {
                        return false;
                    }

                    leaveCrawlingServer(failure);
                } else {
                    // Also, some clients like ANDROID_REEL may just hang at start. The next client for this video only, as a SABR
                    // refusal's (see applySabrProtocolErrorAction): N888ND4C #4 switched the whole run off TV's SABR for a start that
                    // hung on a slow network, and the next 12 starts went to TV_SAMSUNG, whose DASH refused two of them (#9-#15). The
                    // next client for all of them, as before, with no other one to pick (e.g. the order has one client).
                    MessageHelpers.showLongMessage(getContext(), "Fixing stalled client...");
                    String picked = mVideoLoaderController.pickNextClientForVideo();

                    if (picked != null) {
                        failure.action("client_for_video:" + picked);
                    } else {
                        failure.action("switch_next_client_now");
                        YouTubeServiceManager.instance().switchNextClientNow();
                        mStallSwitchVideoId = getVideo().videoId;
                    }
                }

                failure.action(delayed("reload_video", delayMs));
                mVideoLoaderController.reloadVideo((int) delayMs, failure.getKind());
            }
        } else if (isOfflineVideo() && isRepeatedStall()) {
            // A reload didn't help. Its loads failed on their connection (they didn't connect, or no answer came), or they came faster
            // than the format plays: the connection stops answering, it isn't too slow for the format, and a lower one stalls the same
            // way (KKSJMSQX #2: neither track loaded for 20 s at 30.7 Mbps of a 20.3 Mbps format; 1440p was lowered for the video, and
            // the read timed out again at 1080p, #4). Tried again later each time instead. So are loads that stopped (see
            // FormatAttempts#isLoadStopped): no byte for seconds isn't a connection too slow for the format (6BX0H5B1 #7: no segment
            // for 18 s, and the same 4K's reload played 12m55s at 27 Mbps).
            boolean hasConnectionError = LoadErrors.hasConnectionErrorWithin(CONNECTION_ERROR_WINDOW_MS);
            failure.detail("loadConnectionError", hasConnectionError);
            String stuckConnection = Connections.getStuckConnection(STUCK_CONNECTION_MS);
            failure.detail("stuckConnection", stuckConnection);
            // Whether the loads stopped is a stall's detail already (see FormatAttempts#addStallDetails)
            boolean isLoadStopped = FormatAttempts.isLoadStopped();

            if (hasConnectionError || stuckConnection != null || isLoadStopped || FormatAttempts.isFastEnough()) {
                failure.action("network_wait");
                undoStallClientSwitch(failure);
                waitForNetwork();
                tellServerUnreachable(failure, Connections.getLookup());
                reloadLater(failure, getNetworkWaitMs(mStallRetries, getVideo() != null ? getVideo().videoId : null));
            } else if (isFormatPickedForVideo()) {
                // The user picked the format in the player for this video: not lowered, told why, as a start too slow for it is
                failure.action("too_slow_for_pick");
                tellTooSlowForPick();

                if (keepLoading(failure)) {
                    return false;
                }

                failure.action("reload_video");
                leaveCrawlingServer(failure);
                mVideoLoaderController.reloadVideo(failure.getKind());
            } else if ((lower = lowerVideoFormatToThroughput()) != null) {
                // The connection can't keep up with this format right now. For this video only.
                applyLineLowering(failure, lower);
            } else {
                // Its loads crawl, and nothing lower is left to play: not onto the server that crawled (F5D7BVNY #54-#57: four
                // attempts of one video on server 1 at 276-640 kbps, and the user's pick of another client at 39 Mbps on another).
                // Only sizes below the user's minimum are lower: told why, as a format the user picked is above (TT9GX87Y #3: a
                // 1080 minimum on a 2.3 Mbps line, reloaded at 1080p again without a word).
                if (isBelowMinimumOffered() && onTooSlowForMinimum(failure) != null) {
                    failure.action("restart_engine");
                    mVideoLoaderController.restartEngine(failure.getKind());
                    return false;
                }

                if (keepLoading(failure)) {
                    return false;
                }

                failure.action("reload_video");
                leaveCrawlingServer(failure);
                mVideoLoaderController.reloadVideo(failure.getKind());
            }
        } else if (isOfflineVideo() && isConnectionTooSlow(failure) && isCrawlAfterFastPlay()) {
            // The first stall, and one load crawls after a long play on fast ones (see FormatAttempts#isFastOverLongPlay): the
            // connection's, reloaded on new requests. P7RH14PQ #1: 13m28s at 43.6 Mbps of an 18.6 Mbps 4K, then one load at 240 kbps,
            // lowered to 360p; the user put 4K back and it played at 17 Mbps. Lowered below if it crawls again.
            failure.action("crawl_reload").action("reload_video");
            leaveCrawlingServer(failure);
            mVideoLoaderController.reloadVideo(0, failure.getKind());
        } else if (isOfflineVideo() && isFormatPickedForVideo() && isConnectionTooSlow(failure)) {
            // The user picked the format in the player for this video: not lowered, told why, reloaded, as a start too slow for it is.
            // APEQH09X #15: the user put 1080p60 back after a lowering to 360p, and this stall lowered it again 15 s later; put back
            // again, it played 42 min at 14.1 Mbps.
            failure.action("too_slow_for_pick");
            tellTooSlowForPick();

            if (keepLoading(failure)) {
                return false;
            }

            failure.action("reload_video");
            leaveCrawlingServer(failure);
            mVideoLoaderController.reloadVideo(failure.getKind());
        } else if (isOfflineVideo() && isConnectionTooSlow(failure) && (lower = lowerVideoFormatToThroughput()) != null) {
            // The first stall, and its loads came slower than the format plays: a reload loads the same format as slowly (7QAT714C
            // #1: 4K at 9.9 Mbps of a 15.3 Mbps format, its reload didn't play in 5 s and the user left; #3: 4K at 15.4 of 26.0, the
            // reload stalled again, and two lowerings later it played at 1080p, three minutes on). For this video only.
            applyLineLowering(failure, lower);
        } else if (isOfflineVideo() && isConnectionTooSlow(failure) && isBelowMinimumOffered()) {
            // Too slow for it, and only sizes below the user's minimum are lower (see PlayerData#getMinVideoHeight): told why, not
            // onto the server that crawled, and reloaded, as a format the user picked is above. TT9GX87Y #1: VP9 1080p60 at 3.96 Mbps
            // on a line giving 1.7 Mbps, with a 1080 minimum and 720p offered, fell to the plain reload below and was told nothing;
            // NSY5ACZ7 #20, #21: 4K at the user's 2160 minimum on a 12.5 Mbps line, the same.
            if (onTooSlowForMinimum(failure) != null) {
                failure.action("restart_engine");
                mVideoLoaderController.restartEngine(failure.getKind());
                return false;
            }

            if (keepLoading(failure)) {
                return false;
            }

            failure.action("reload_video");
            leaveCrawlingServer(failure);
            mVideoLoaderController.reloadVideo(failure.getKind());
        } else if (isLiveStream() && mBufferingDetector.isPlayable() && (isLiveBehindLiveBuffer() || isLiveLoadedBehindPlayhead(failure))
                && isConnectionTooSlow(failure) && lowerVideoQualityToThroughput()) {
            // A live stream that played stalls with what it waits for made already (behind its live buffer, or its video loaded no
            // further than the playhead), its loads slower than it plays: the line's, as a video's is above, and lowered as a live
            // stream's health stalls are (see onHealthFailure). A plain reload loads the same size as slowly. W19QGGWQ #1: a 4K60 live
            // stream (18 Mbps) 33 s behind its end on 5.4 Mbps, reloaded at 4K, stalled again 18 min later and was lowered only then
            // (#2); PEXQ65WF #13: 1080p60 of 11.2 Mbps on 7.5 Mbps, reloaded, lowered at the next stall (#14).
            failure.action("lower_quality").action("restart_engine");
            mVideoLoaderController.restartEngine(failure.getKind());
        } else if (applyTokenClientReturn(failure)) {
            Log.d(TAG, "A live stream left its client for a poToken it has by now: that client again");
        } else if (isLiveStream() && PlayerFailure.PROTOCOL_HLS.equals(mVideoLoaderController.getFormatProtocol())
                && LoadsInFlight.isReceiving(RECEIVING_BYTE_MS, RECEIVING_MIN_KBPS) && waitForSlowLoad(failure)) {
            // Its playlists or segments still arrive, only slowly: a reload asks for the playlists from their beginning. TSXEVZD3
            // #28-#49: a one-hour window of 1 s segments has playlists of 5 MB, 10-13 s each there, and a reload every 20 s threw them
            // away half loaded: 19 records in 10 min, and one picture.
            Log.d(TAG, "A live stream's playlists still arrive: left to them");
        } else if (getLiveAdHold() != null) {
            // Its server holds it for an ad break, and no other client plays it: a reload goes back to the same place. Waited in place, and
            // sent past the break once it's over (see waitForAdBreakEnd, which runs as it buffers). One record for the stand.
            addAdBreakDetails(failure, getLiveAdHold());
            failure.action("ad_break_wait");
            mBufferingDetector.onStartBuffering();
            isHeld = holdLiveHeadStand(failure);
        } else if (applyLiveUnreachableWait(failure)) {
            Log.d(TAG, "A live stream's start can't reach its server: waiting for the network");
        } else if (isLiveHeadFarBehind(getBufferingMs()) && !isLiveEndSeekSpent()) {
            // The server's "head" is far behind the end of the window: waited there, it stood 18 min (SQYN4WQX #1-#3, reloaded to the
            // same place twice first). Sent to the end of the window instead (see applyLiveEndSeek).
            applyLiveEndSeek(failure);
        } else if (isLiveHeadStill()) {
            // The live stream's head stands still: its server answers the next segment isn't there yet, and goes on so. A reload seeks to
            // where the head would be by now and waits the same, from a black screen (GWS5HG2H #1-#3: 10 min at the head of a 24 h
            // stream, then a reload every 21 s, each with only the server's 5 s waits for the head, till the user left a minute later).
            // Waited in place: the picture stays, the player asks for the head as the server says (see DefaultSabrChunkSource), and
            // plays once it moves. Checked again a stall later (the detector is reset before this), the user told once, and one record
            // for the stand (see holdLiveHeadStand).
            failure.action("live_head_wait");
            Video video = getVideo();

            if (video != null && !Helpers.equals(video.videoId, mLiveHeadWaitVideoId)) {
                mLiveHeadWaitVideoId = video.videoId;
                MessageHelpers.showLongMessage(getContext(), R.string.msg_live_head_wait);
            }

            mBufferingDetector.onStartBuffering();
            isHeld = holdLiveHeadStand(failure);
        } else {
            // SABR may hang if the server issues a high backoffTime
            failure.action("reload_video");
            mVideoLoaderController.reloadVideo(failure.getKind());
        }

        return isHeld;
    }

    /**
     * A live stream that hasn't played since it was opened, its loads failing on their connection (they didn't connect, or no answer
     * came) or still connecting STUCK_CONNECTION_MS on: the network's, as a video's start that hangs so is (see runLongBufferingAction),
     * and a reload at once meets the same connections. Waited for, each wait longer, reloaded on new connections, and the user told
     * which server, `<why> (<host>)`, once a stream (see tellServerUnreachable). Z16EV9TS #2, #3: eight segment openings of a live
     * stream timed out in TLS at 8 s each while others to the same servers connected in 0.1 s; two reloads met the same handshakes, and
     * 46 s and 24 s of spinner said nothing of the server. Not one that played: its stall is reloaded as before.
     *
     * @return whether it waits: nothing more to do for the stall
     */
    private boolean applyLiveUnreachableWait(PlayerFailure failure) {
        Video video = getVideo();

        if (video == null || !isLiveStream() || mBufferingDetector.isPlayable()) {
            return false;
        }

        boolean hasConnectionError = LoadErrors.hasConnectionErrorWithin(CONNECTION_ERROR_WINDOW_MS);
        String stuckConnection = Connections.getStuckConnection(STUCK_CONNECTION_MS);
        // Or its server answers HTTP 5xx: a reload at once is sent to the same one (8SZW6VFJ, D44FYG3D)
        String serverFault = LoadErrors.describeLastServerFault(CONNECTION_ERROR_WINDOW_MS);

        if (!hasConnectionError && stuckConnection == null && serverFault == null) {
            return false;
        }

        Connections.Lookup lookup = Connections.getLookup();
        failure.detail("lookup", lookup.name().toLowerCase(Locale.US));
        failure.detail("loadConnectionError", hasConnectionError);
        failure.detail("stuckConnection", stuckConnection);
        failure.action("network_wait");
        undoStallClientSwitch(failure);
        waitForNetwork();
        tellServerUnreachable(failure, lookup);
        reloadLater(failure, getNetworkWaitMs(mStallRetries, video.videoId));

        return true;
    }

    /**
     * The user was told why the live stream stands (see LiveBufferController): not again once its stall is called
     */
    void onLiveHeadWaitTold(Video video) {
        mLiveHeadWaitVideoId = video.videoId;
    }

    /**
     * A live stream's stall at its head: its server told the player's requests in the last LIVE_HEAD_WAIT_WINDOW_MS that the next
     * segment isn't there yet, none of its loads failed on its connection, and it stood near the end of its window (see
     * LIVE_HEAD_NEAR_MS), or how near isn't known (see runLongBufferingAction). Far from it too once the seek to its end was spent
     * (see isLiveEndSeekSpent): the gap is the stream's own, and a reload would put it back there every stall.
     */
    private boolean isLiveHeadStill() {
        if (!isLiveHeadWaiting()) {
            return false;
        }

        long gapMs = getLiveStandGapMs(getBufferingMs());

        return gapMs < 0 || gapMs <= getLiveHeadNearMs() || isLiveEndSeekSpent();
    }

    /**
     * A live stream stands at a "head" its server tells (see isLiveHeadWaiting) farther than LIVE_HEAD_NEAR_MS behind the end of its
     * window, when it began to stand
     *
     * @param stoodMs how long its position has stood, -1 when not known: then it isn't
     */
    private boolean isLiveHeadFarBehind(long stoodMs) {
        return stoodMs >= 0 && isLiveHeadWaiting() && getLiveStandGapMs(stoodMs) > getLiveHeadNearMs();
    }

    /**
     * A live stream's server told the player's requests in the last LIVE_HEAD_WAIT_WINDOW_MS that the next segment isn't there yet, or
     * that it holds it for an ad break (see getLiveAdHold), and none of its loads failed on its connection
     */
    private boolean isLiveHeadWaiting() {
        Video video = getVideo();

        return getPlayer() != null && video != null && video.isLive && !video.isLiveEnd
                && (LiveHeadWaits.countWithin(LIVE_HEAD_WAIT_WINDOW_MS) > 0 || getLiveAdHold() != null)
                && !LoadErrors.hasConnectionErrorWithin(CONNECTION_ERROR_WINDOW_MS)
                && Connections.getStuckConnection(STUCK_CONNECTION_MS) == null;
    }

    /**
     * LIVE_HEAD_NEAR_MS, farther for a stream played farther behind (FIX: a 60 s Live stream buffer stands 60 s behind at its head, and
     * a wait for the next segment there was taken for a stand far behind: sought to the end, or reloaded)
     */
    private long getLiveHeadNearMs() {
        return LiveEdge.getPastBufferMs(LIVE_HEAD_NEAR_MS, getPlayerTweaksData().getLiveBufferMs(), getLiveWindowMs());
    }

    /**
     * LIVE_BEHIND_HEAD_MS, farther for a stream played farther behind (see getLiveHeadNearMs)
     */
    private long getLiveBehindHeadMs() {
        return LiveEdge.getPastBufferMs(LIVE_BEHIND_HEAD_MS, getPlayerTweaksData().getLiveBufferMs(), getLiveWindowMs());
    }

    private long getLiveWindowMs() {
        return getPlayer() != null ? getPlayer().getDurationMs() : -1;
    }

    /**
     * How far behind the end of its window a live stream was when its position began to stand: the window's end runs on with the clock
     * while the position stands (T9ZRj_81DDk #122-#125: at 5:32.7 for 100 s while the end ran from 6:09 to 7:49), so a stand at the head
     * reads 35-40 s behind 20 s in (6BX0H5B1 #140: 37 s). -1 when not known.
     *
     * @param stoodMs how long the position has stood, -1 when not known
     */
    private long getLiveStandGapMs(long stoodMs) {
        if (getPlayer() == null || stoodMs < 0) {
            return -1;
        }

        long durationMs = getPlayer().getDurationMs();
        long positionMs = getPlayer().getPositionMs();

        if (durationMs <= 0 || positionMs < 0) {
            return -1;
        }

        return Math.max(0, durationMs - positionMs - stoodMs);
    }

    /**
     * How long the player has buffered since it last began to (see onBuffering), -1 when it isn't buffering, or when it began isn't known
     */
    private long getBufferingMs() {
        return mBufferingSinceMs >= 0 ? SystemClock.elapsedRealtime() - mBufferingSinceMs : -1;
    }

    /**
     * Of a failure's detail, e.g. frozenMs: -1 when it has none
     */
    private static long getLongDetail(PlayerFailure failure, String name) {
        Object value = failure.getDetail(name);

        return value instanceof Number ? ((Number) value).longValue() : -1;
    }

    /**
     * A live stream stands at a "head" its server tells far behind the end of its window (see isLiveHeadFarBehind): sent to the end of the
     * window, where a stream still live has its media, and one that ended stands near its end, where its end is checked (see
     * checkLiveEnd). Sent there again within LIVE_REFETCH_MS, its formats are fetched again and it's reloaded, as segments that are gone
     * (see onLiveSegmentsGone); fetched again lately too, only reloaded.
     */
    private void applyLiveEndSeek(PlayerFailure failure) {
        Video video = getVideo();

        if (video == null || getPlayer() == null) {
            return;
        }

        long nowMs = SystemClock.elapsedRealtime();
        boolean isSought = Helpers.equals(video.videoId, mLiveEndSeekVideoId) && nowMs - mLiveEndSeekMs < LIVE_REFETCH_MS;

        if (!isSought) {
            mLiveEndSeekVideoId = video.videoId;
            mLiveEndSeekMs = nowMs;
            failure.action("seek_live_end");
            getPlayer().setPositionMs(Math.max(0, getLivePositionMs()));
            return;
        }

        boolean isRefetched = Helpers.equals(video.videoId, mLiveRefetchVideoId) && nowMs - mLiveRefetchMs < LIVE_REFETCH_MS;

        if (!isRefetched) {
            mLiveRefetchVideoId = video.videoId;
            mLiveRefetchMs = nowMs;
            failure.action("refetch_formats");
            YouTubeServiceManager.instance().invalidateFormatCache();
        }

        // Sought and reloaded: standing far behind after this, the gap is the stream's own (e.g. a head behind the clock's end, or a
        // reload put back where it stood), and a seek, a refetch and a reload every stall would go round as GWS5HG2H's reloads did
        mLiveEndSeekSpentVideoId = video.videoId;
        failure.action("reload_video");
        mVideoLoaderController.reloadVideo(failure.getKind());
    }

    /**
     * The live stream went through a seek to its end and a reload for a head far behind (see applyLiveEndSeek): it waits in place now
     */
    private boolean isLiveEndSeekSpent() {
        Video video = getVideo();

        return video != null && video.videoId != null && video.videoId.equals(mLiveEndSeekSpentVideoId);
    }

    /**
     * The first stall of a live head stand is held, not recorded, and the checks a stall later that find it standing still are counted
     * on it: the re-armed detector wrote a live_head_wait stall every 20 s, 6 records in 100 s for T9ZRj_81DDk #122-#125, and a 17 min
     * stand as kdzde6WEifE's would have written about 50. It's recorded when the stand ends (see endLiveHeadStand), at the time it was
     * told.
     *
     * @return it's held, or counted on the stand's first: not recorded now
     */
    private boolean holdLiveHeadStand(PlayerFailure failure) {
        Video video = getVideo();

        if (video == null || video.videoId == null) {
            return false;
        }

        if (mLiveHeadStand != null && video.videoId.equals(mLiveHeadStandVideoId)) {
            mLiveHeadStandRepeats++;
            return true;
        }

        endLiveHeadStand("other_video");
        mLiveHeadStand = failure.at(System.currentTimeMillis());
        mLiveHeadStandVideoId = video.videoId;
        mLiveHeadStandMs = SystemClock.elapsedRealtime();
        mLiveHeadStandRepeats = 0;

        return true;
    }

    /**
     * The live head stand held (see holdLiveHeadStand) is over: recorded, with how many checks found it standing after it
     * (headStandRepeats), how long it stood since it was told (headStandMs), how it ended (headStandEnd, e.g. "played"), the last head
     * its server told (see LiveHeadWaits#addHeadDetails) and what it waited for meanwhile (headStandWaits, e.g. "head 12, init 1")
     */
    private void endLiveHeadStand(String how) {
        PlayerFailure stand = mLiveHeadStand;

        if (stand == null) {
            return;
        }

        mLiveHeadStand = null;
        mLiveHeadStandVideoId = null;
        stand.detail("headStandRepeats", mLiveHeadStandRepeats)
                .detail("headStandMs", SystemClock.elapsedRealtime() - mLiveHeadStandMs)
                .detail("headStandEnd", how)
                .detail("headStandWaits", LiveHeadWaits.describeSince(mLiveHeadStandMs));
        LiveHeadWaits.addHeadDetails(stand, mLiveHeadStandMs, false);
        stand.record();
    }

    @Override
    public void onBuffering() {
        mBufferingDetector.onStartBuffering();
        FormatAttempts.onBuffering();
        Plays.onPlaying(false, getPositionMs());
        startBufferingChecks();

        // At the video's end: its stall is the end, called sooner (see checkEndStall)
        if (isOfflineVideo() && isAtVideoEnd(VIDEO_END_THRESHOLD_MS)) {
            Utils.removeCallbacks(mCheckEndStall);
            Utils.postDelayed(mCheckEndStall, END_STALL_MS);
            return;
        }

        applyStallStartCrawlReload();
    }

    /**
     * A stall begins while the video's loads crawl on a line that proved fast (see FormatAttempts#isCrawlOnFastLine): reloaded on new
     * requests now, as the stall's fixes would later (see #isCrawlAfterFastPlay), not after a stalls report's 5 s or a long buffering's
     * 20 s. KQTV8EAX #2: 4K60 at 48 Mbps for 3m32s, then responses at 5.5 Mbps, 1.85 Mbps and 280 kbps; the stall lasted 6.1 s, its fix
     * lowered the video to 720p in the player, whose load crawled at 185 kbps for 20 s more, and the reload after that played at once, on
     * other servers. #1: a 4K stalled 8.9 s at 1:30 after cuts at 5.3 and 1.9 Mbps on a line that had come at 36.4 Mbps.
     * Recorded as a stall, as it begins. Not a card's preview's, nor a start's or a seek's buffering (see FormatAttempts#isStalling).
     * <p>
     * Not while the request made after the cut may still bring it (see LoadsInFlight#getTooYoungMs): looked at again then. A reload costs
     * its own requests and more. 14HBHJ4Y #2: the new request was 0.36 s old on a line that took 0.4 s to answer, and the reload took
     * 9.8 s; ZMRGTQ7C #5: its first bytes had come 0.12 s before, 4.9 s. One not answered in STALL_START_ANSWER_MS is given up (#1: 3.0 s).
     * <p>
     * On a line that needed a lowering lately, lowered instead: ZMRGTQ7C #5 came back at 4K on 11 Mbps, stalled again 5 s later and was
     * lowered then (#6). In the player that plays when its loads arrive (see #applyLineLowering): 22V0DZ2T #2-#4 restarted the engine for
     * it, with its audio loaded well ahead.
     */
    private void applyStallStartCrawlReload() {
        Utils.removeCallbacks(mCheckStallStartCrawl);
        PlaybackView player = getPlayer();
        Video video = getVideo();

        if (player == null || video == null || !isOfflineVideo() || isEmbedPlayer() || !mBufferingDetector.isPlayable()
                || mVideoLoaderController.isFixPending() || !FormatAttempts.isStalling() || !isCrawlReloadAllowed(video)
                || !FormatAttempts.isCrawlOnFastLine()) {
            return;
        }

        long waitMs = LoadsInFlight.getTooYoungMs(FormatAttempts.LOAD_VIDEO_CHUNK, STALL_START_ANSWER_MS);

        if (waitMs > 0) {
            Utils.postDelayed(mCheckStallStartCrawl, waitMs);
            return;
        }

        // The new request reads as fast as the video plays or faster: it's what a reload would get
        if (FormatAttempts.isFastEnough(LoadsInFlight.getReadKbps(FormatAttempts.LOAD_VIDEO_CHUNK))) {
            return;
        }

        PlayerFailure failure = newFailure(PlayerFailure.KIND_STALL);
        long positionMs = player.getPositionMs();
        long bufferedPositionMs = player.getBufferedPositionMs();
        FormatAttempts.addStallDetails(failure, positionMs);
        failure.buffered(bufferedPositionMs, positionMs);
        failure.detail("atStallStart", true);

        // FIX (fork): not under the Auto preset: it starts each video at its best, whatever was lowered before (see AutoQuality)
        FormatItem lower = !isAutoRequested() && isLoweredForLineLately() && !isFormatPickedForVideo() ? lowerVideoFormatToThroughput() : null;

        if (lower != null) {
            applyLineLowering(failure, lower);
            failure.record();
            return;
        }

        onCrawlReload(video);
        failure.action("crawl_reload").action("reload_video");
        leaveCrawlingServer(failure);
        mVideoLoaderController.reloadVideo(0, failure.getKind());
        failure.record();
    }

    /**
     * It still buffers at the video's end END_STALL_MS after it began: the stream's end, its video track done short of the duration it
     * told, ended now rather than at the long stall's 20 s (see onLongBuffering, runLongBufferingAction's play_end). Z7MEBTAK #1: stalled
     * 0.2 s before the end, its video renderer never ready, the audio's ready and the loads done; the user sat 20 s on the last frame.
     */
    private void checkEndStall() {
        if (getPlayer() == null || !getPlayer().getPlayWhenReady() || getPlayer().isPlaying() || mBufferingSinceMs < 0
                || !isOfflineVideo() || !isAtVideoEnd(VIDEO_END_THRESHOLD_MS) || mVideoLoaderController.isFixPending()) {
            return;
        }

        mBufferingDetector.reset();
        onLongBuffering();
    }

    /**
     * It buffers: its position stands from now (see getLiveStandGapMs), told again while it buffers it's the same stand. A live stream's
     * end is checked as it buffers, not only once its stall is called 20 s on (see checkLiveHeadEnd).
     */
    private void startBufferingChecks() {
        if (mBufferingSinceMs < 0) {
            mBufferingSinceMs = SystemClock.elapsedRealtime();
            Utils.removeCallbacks(mCheckHeldLoad, mCheckSlowStart, mCheckSlowStall);
            Utils.postDelayed(mCheckHeldLoad, HELD_LOAD_CHECK_MS);

            if (!mBufferingDetector.isPlayable()) {
                Utils.postDelayed(mCheckSlowStart, SLOW_START_CHECK_MS);
                Utils.removeCallbacks(mCheckLiveStart);
                Utils.postDelayed(mCheckLiveStart, LIVE_START_CHECK_MS);
            } else {
                Utils.postDelayed(mCheckSlowStall, SLOW_STALL_CHECK_MS);
            }
        }

        Video video = getVideo();

        if (video != null && video.isLive && !video.isLiveEnd) {
            Utils.removeCallbacks(mCheckLiveHeadEnd, mRecheckLiveHeadEnd);
            Utils.postDelayed(mCheckLiveHeadEnd, LIVE_HEAD_END_CHECK_MS);
        }
    }

    /**
     * It doesn't buffer anymore, or its position moved (e.g. it played, a seek, another video): what's timed of the buffering stops
     */
    private void stopBufferingChecks() {
        mBufferingSinceMs = -1;
        Utils.removeCallbacks(mCheckLiveHeadEnd, mRecheckLiveHeadEnd, mCheckEndStall, mCheckHeldLoad, mCheckStallStartCrawl,
                mCheckSlowStart, mCheckSlowStall, mCheckLiveStart);
    }

    /**
     * A start's first video segment comes slower than it plays (see FormatAttempts#isStartTooSlow): lowered now, in the player that plays,
     * to what the line keeps up with, and what's loaded of its audio stays. Waited for, it begins late and stalls soon after, and is
     * lowered then. 5A1R2CAP: 4K60 HDR of 30.8 Mbps on a line giving 15, its first frame 1.6 s in, played at 5.5 s, stalled 4.3 s later
     * for 4.2 s; HG9ASG7C #79: 57 Mbps on 9.8, a stall of 5.7 s after the start's reload; 69Z0C7VA #1: 27 Mbps on 11.4, 10 s. The next
     * videos start no higher for a while, and it's raised again as the line keeps up (see #lowerVideoFormat, #checkRaise). Once a video.
     * Not a format the user picked for it in the player, nor one that begins in a moment.
     */
    private void checkSlowStart() {
        PlaybackView player = getPlayer();
        Video video = getVideo();

        if (player == null || video == null || mBufferingSinceMs < 0 || mBufferingDetector.isPlayable() || !isOfflineVideo()
                || isEmbedPlayer() || isFormatPickedForVideo() || Helpers.equals(video.videoId, mSlowStartVideoId)) {
            return;
        }

        long aheadMs = player.getBufferedPositionMs() - player.getPositionMs();

        if (!player.getPlayWhenReady() || player.isPlaying() || mVideoLoaderController.isFixPending()
                || aheadMs >= SLOW_START_MAX_AHEAD_MS || !FormatAttempts.isStartTooSlow()) {
            Utils.postDelayed(mCheckSlowStart, SLOW_START_CHECK_MS);
            return;
        }

        PlayerFailure failure = newFailure(PlayerFailure.KIND_STALL);
        FormatAttempts.addStallDetails(failure, player.getPositionMs());
        failure.buffered(player.getBufferedPositionMs(), player.getPositionMs());
        failure.detail("atStart", true);
        mSlowStartVideoId = video.videoId;
        FormatItem lower = lowerVideoFormatToThroughput();

        // Nothing lower to play: its loads go on, as before
        if (lower == null) {
            return;
        }

        failure.action("lower_quality");
        setLowerFormat(lower);
        failure.record();
    }

    /**
     * A stall of a video that played, on a line too slow for its format: lowered now, in the player that plays, when a lower format fills
     * the REBUFFER_MS it's played again from SLOW_STALL_GAIN_MS sooner or more than the loads going on do. Waited for, it was lowered at
     * 10 s (see #isStallHopeless), or once it was over (see #onHealthFailure): C933VEE6 #1, #7, #11 stood 16.1, 16.1 and 11.0 s on 4K of
     * 14-18 Mbps with 2.8-3.9 Mbps, where 720p takes 4.5; 6VVX64KF #2, 8TRPP6JA #2. Of 38 such stalls 13 were 2-12 s longer for it.
     * Not a format the user picked in the player, nor a crawl of the servers' or the session's, which a reload leaves (see
     * #isCrawlReloadDue, FormatAttempts#isCrawlBeatenByLine). Asked again while it stalls.
     */
    private void checkSlowStall() {
        PlaybackView player = getPlayer();
        Video video = getVideo();

        if (player == null || video == null || mBufferingSinceMs < 0 || !mBufferingDetector.isPlayable() || !isOfflineVideo()
                || isEmbedPlayer() || isFormatPickedForVideo()) {
            return;
        }

        // Nor while the video's newest request is too young to tell: it may bring it (see #applyStallStartCrawlReload)
        boolean isSlow = FormatAttempts.isStalling() && isStallHopeless()
                && LoadsInFlight.getTooYoungMs(FormatAttempts.LOAD_VIDEO_CHUNK, STALL_START_ANSWER_MS) <= 0
                && !isCrawlReloadDue(video) && !isSessionReloadDue(video)
                && !FormatAttempts.isCrawlBeatenByLine() && !FormatAttempts.isCrawlBeatenByProvenLine();
        long keptUpKbps = isSlow ? FormatAttempts.getKeptUpKbps() : -1;
        // The Auto preset's own (see #lowerVideoFormatToThroughput)
        Lowering lowering = keptUpKbps <= 0 ? null : isAutoStep() ? findLowering(Integer.MAX_VALUE, -1, true)
                : findLowering(Integer.MAX_VALUE, keptUpKbps, false);
        long waitMs = lowering != null ? getStallLeftMs() : -1;
        long lowerWaitMs = lowering != null ? getLowerWaitMs(lowering.lower) : -1;

        if (waitMs < 0 || lowerWaitMs < 0 || waitMs - lowerWaitMs < SLOW_STALL_GAIN_MS) {
            Utils.postDelayed(mCheckSlowStall, SLOW_START_CHECK_MS);
            return;
        }

        PlayerFailure failure = newFailure(PlayerFailure.KIND_STALL);
        FormatAttempts.addStallDetails(failure, player.getPositionMs());
        failure.buffered(player.getBufferedPositionMs(), player.getPositionMs());
        // How long it had stood, and how long it would have gone on, with the format playing and with the lower one
        failure.detail("stoodMs", getBufferingMs()).detail("waitLeftMs", waitMs).detail("lowerWaitMs", lowerWaitMs);
        FormatItem lower = lowerVideoFormatToThroughput();

        if (lower == null) {
            return;
        }

        failure.action("lower_quality");
        setLowerFormat(lower);
        failure.record();
    }

    /**
     * How long the stall goes on with the loads it has: till REBUFFER_MS of the video is loaded, at the speed it loads at now. -1 when not
     * known.
     */
    private long getStallLeftMs() {
        long loadKbps = FormatAttempts.getLoadKbps();
        int neededKbps = FormatAttempts.getNeededKbps();

        if (loadKbps <= 0 || neededKbps <= 0) {
            return -1;
        }

        float speed = Math.max(0.1f, getSpeed());
        long aheadMs = Math.max(0, Math.round((getPlayer().getBufferedPositionMs() - getPlayer().getPositionMs()) / speed));
        // A segment's first bytes aren't buffered till its init is in (see #keepLoading): the more of the two
        long loadedMs = Math.max(aheadMs, FormatAttempts.getPlayedMsOf(LoadsInFlight.getReadBytes(Connections.TRACK_VIDEO)));

        return Math.max(0, REBUFFER_MS - loadedMs) * neededKbps / loadKbps;
    }

    /**
     * How long the lower format takes to load REBUFFER_MS of itself from nothing, at the speed the video loads at now: -1 when not known
     */
    private long getLowerWaitMs(FormatItem lower) {
        long loadKbps = FormatAttempts.getLoadKbps();
        Format format = getTrackFormat(lower);
        int averageKbps = format != null ? FormatAttempts.getFormatAverageKbps(format.id) : -1;
        int lowerKbps = averageKbps > 0 ? averageKbps : getBitrate(lower) / 1_000;

        return loadKbps > 0 && lowerKbps > 0 ? LOWER_ANSWER_MS + Math.round(REBUFFER_MS * lowerKbps * getSpeed() / loadKbps) : -1;
    }

    /**
     * A live stream's start gets nothing:
     * <p>
     * From its media server, which hangs or answers HTTP 5xx, LIVE_SERVER_FAILURES times now: the user is told which one and why, once a
     * stream (see tellServerUnreachable), while the player asks it again. 8SZW6VFJ: an internet provider's cache server hung every
     * segment for 8 s or answered 503, 94 s of black screen in three opens, and nothing was said.
     * <p>
     * At its head, where the server tells the player to wait for the next segment: after LIVE_START_GO_BACK_MS it's played from the last
     * segments there are, once an open (see VideoStateController#goBackFromLiveHead). PT6MCVCH: a stream whose head stood still, opened
     * twice with a 1 s live buffer, showed nothing for 19 and 13 s, with the segments a few seconds back never asked for.
     */
    private void checkLiveStart() {
        if (!isLiveStream() || mBufferingDetector.isPlayable() || getPlayer().isPlaying()) {
            return;
        }

        if (LoadErrors.countServerFailures() >= LIVE_SERVER_FAILURES) {
            tellServerUnreachable(null, Connections.getLookup());
            return;
        }

        if (!mIsLiveStartSentBack && getBufferingMs() >= LIVE_START_GO_BACK_MS && getPlayer().getPlayWhenReady()
                && !mVideoLoaderController.isFixPending() && LiveHeadWaits.countWithin(LIVE_HEAD_WAIT_WINDOW_MS) > 0
                && getPlayer().getBufferedPositionMs() <= getPlayer().getPositionMs()) {
            VideoStateController stateController = getController(VideoStateController.class);
            // Before the seek: it begins the checks again
            mIsLiveStartSentBack = true;

            if (stateController != null && stateController.goBackFromLiveHead(LiveHeadWaits.getHeadPositionMs())) {
                Log.d(TAG, "Nothing at the live stream's head: played from the segments before it");
                return;
            }
        }

        Utils.postDelayed(mCheckLiveStart, LIVE_START_CHECK_MS);
    }

    /**
     * A stall on a line too slow for the format, lowered (see #lowerVideoFormatToThroughput): in the player that plays when its loads
     * still arrive and the audio is loaded well ahead, which the engine's restart throws away with the rest. RR8299Q4 #2: 14 s of audio
     * loaded again, and 7.5 s for two init requests this line held 4-6 s each. Else on a new engine, with new connections.
     */
    private void applyLineLowering(PlayerFailure failure, FormatItem lower) {
        failure.action("lower_quality");

        if (getPlayer() != null && FormatAttempts.getAudioLoadedAheadMs(getPlayer().getPositionMs()) >= KEPT_AUDIO_MS
                && LoadsInFlight.isReceiving(RECEIVING_BYTE_MS, RECEIVING_MIN_KBPS)) {
            setLowerFormat(lower);
            return;
        }

        failure.action("restart_engine");
        mVideoLoaderController.restartEngine(failure.getKind());
    }

    /**
     * A start that never played still buffers, the player holds its loading back with its buffer full (see LoadHolds), and its video
     * decoder was given input and shows nothing while the audio's is ready (see isVideoDecoderStuck): the long stall's fix now (see
     * runLongBufferingAction), not at its 20 s. Nothing it waits for comes later. D5K48RVN #2: an Allwinner VP9 decoder took 875
     * buffers and showed no frame, the loading held from 6.0 s with 35 s buffered; the engine's restart at 20 s played 0.9 s later.
     * Asked again while it buffers: the hold may begin later.
     * <p>
     * Sooner, by what the decoder has, whether the loading is held or not (see isStartDecoderStuck): the hold only begins once the
     * buffer is full, which a slow server puts off, and then has to last LOAD_HELD_STALL_MS. YB67TAES #3: restarted 10.2 s in, with all
     * of it true from 4.4 s.
     */
    private void checkHeldLoad() {
        if (getPlayer() == null || !getPlayer().getPlayWhenReady() || getPlayer().isPlaying() || mBufferingSinceMs < 0
                || !isOfflineVideo() && !isLiveStream() || !isWaitingForFirstFrame() || mVideoLoaderController.isFixPending()) {
            return;
        }

        boolean isDecoderStuck = false;
        boolean isLoadHeld = LoadHolds.getHeldMs() >= LOAD_HELD_STALL_MS;

        // The renderers' state is read only once the loading is held, or the decoder has stood long enough: the failure it's read into
        // reads the settings and the engine in use as it's made, on the main thread, and this runs every HELD_LOAD_RECHECK_MS of a
        // start that buffers
        if (isLoadHeld || VideoDecoderState.getNoOutputMs() >= DECODER_STUCK_MS) {
            PlayerFailure probe = newFailure(PlayerFailure.KIND_STALL);
            VideoDecoderState.addDetails(probe);
            RendererWaits.addDetails(probe);
            isDecoderStuck = isLoadHeld ? isVideoDecoderStuck(probe) : isStartDecoderStuck(probe);
        }

        if (!isDecoderStuck) {
            Utils.postDelayed(mCheckHeldLoad, HELD_LOAD_RECHECK_MS);
            return;
        }

        mBufferingDetector.reset();
        onLongBuffering();
    }

    /**
     * A live stream buffers near the end of its timeline, and its server tells of waits for the head (see LiveHeadWaits): it may have
     * ended, and its metadata is read at once (see checkLiveEnd). Each of RFH1606Q's 9 ends froze the picture 20 s first, till the
     * stall was called (#92, #94, #106, #109: on #109 the play ended 0.9 s after the check). Asked again while it buffers till its server
     * tells a wait: a stream that buffers far from its end isn't checked (see checkLiveEnd), nor one checked lately (see
     * getLiveEndCheckMs). Then again while it stands there (see recheckLiveHeadEnd). One its server holds for an ad break is looked after
     * here too, for as long as it stands (see waitForAdBreakEnd).
     */
    private void checkLiveHeadEnd() {
        Video video = getVideo();

        if (getPlayer() == null || video == null || !video.isLive || video.isLiveEnd || getPlayer().isPlaying()
                || !getPlayer().getPlayWhenReady() || mVideoLoaderController.isFixPending()) {
            return;
        }

        if (waitForAdBreakEnd()) {
            Utils.removeCallbacks(mRecheckLiveHeadEnd);
            Utils.postDelayed(mCheckLiveHeadEnd, LIVE_HEAD_END_CHECK_MS);
            return;
        }

        if (LiveHeadWaits.countWithin(LIVE_HEAD_WAIT_WINDOW_MS) > 0) {
            if (applyBehindHeadRefetch()) {
                return;
            }

            checkLiveEnd(null);
            Utils.postDelayed(mRecheckLiveHeadEnd, LIVE_STAND_END_CHECK_MS);
            return;
        }

        Utils.postDelayed(mCheckLiveHeadEnd, LIVE_HEAD_END_CHECK_MS);
    }

    /**
     * A live stream's server told a request of the player that it holds its media back for the broadcaster's ad break (see LiveAdHolds),
     * which the official app fills with its own ads. Told as the first segment of the break is asked for, 10-15 s before the picture would
     * stand still: the stream goes to the client that gets the break's segments, and plays what it has buffered till that one's formats
     * came. K7D9RQA1: a news channel stood still at each of its breaks, 2-4 min, and after them too, till it was opened again: TV gets no
     * media for a place before a break's end, however long the break is over.<br/>
     * Not while it's paused: it's told again as it plays on. Nor a card's preview.
     */
    @VisibleForTesting
    void applyAdHold() {
        LiveAdHold hold = getLiveAdHold();

        if (hold == null || mPausedSinceMs >= 0 || mVideoLoaderController.isFixPending() || moveOffAdHold(hold)) {
            return;
        }

        // It stands already, its server's waits for the head taken for its end's (see checkLiveHeadEnd): the break's are looked for now
        if (getBufferingMs() >= LIVE_HEAD_END_CHECK_MS) {
            checkLiveHeadEnd();
        }
    }

    /**
     * The last hold for an ad break the server of the live stream told since it plays from here (see LiveAdHolds), as lately as a wait for
     * the head counts, null for none
     */
    @Nullable
    private LiveAdHold getLiveAdHold() {
        Video video = getVideo();

        return isLiveStream() && video.videoId != null ? LiveAdHolds.getLast(video.videoId, LIVE_HEAD_WAIT_WINDOW_MS) : null;
    }

    /**
     * FIX (fork): for the live buffer (see LiveBufferController): its stalls aren't the connection's, nor a buffer's to bridge
     */
    boolean isHeldForAdBreak() {
        return getLiveAdHold() != null;
    }

    private static String getAdBreakKey(LiveAdHold hold) {
        return hold.videoId + " " + hold.breakId;
    }

    /**
     * To AD_BREAK_CLIENT, for this video, remembered for it once it plays there (see VideoLoaderController#confirmClientPick). Once a
     * break: back on a held client in it, that one couldn't play it. The user is told of the setting that saves the move.
     *
     * @return whether the video is reloaded there
     */
    private boolean moveOffAdHold(LiveAdHold hold) {
        String breakKey = getAdBreakKey(hold);

        if (isEmbedPlayer() || breakKey.equals(mAdBreakMovedKey)
                || !mVideoLoaderController.moveToClientForVideo(AD_BREAK_CLIENT, VideoStart.REASON_AD_BREAK)) {
            return false;
        }

        mAdBreakMovedKey = breakKey;
        PlayerFailure failure = newFailure(PlayerFailure.KIND_STALL);
        failure.buffered(getPlayer().getBufferedPositionMs(), getPlayer().getPositionMs());
        addAdBreakDetails(failure, hold);
        failure.action("client_for_video:" + AD_BREAK_CLIENT).action("reload_video");
        failure.record();
        MessageHelpers.showLongMessage(getContext(), getLiveDashSuggestion());

        return true;
    }

    /**
     * "Prefer DASH for live streams" plays a live stream from a client that isn't held for an ad break from its start on (see
     * MediaServiceData#isLiveDashPreferred). By its name in the settings.
     *
     * @return null when it's on already: no client had DASH for this one
     */
    @Nullable
    private String getLiveDashSuggestion() {
        return MediaServiceData.instance().isLiveDashPreferred() ? null
                : getContext().getString(R.string.msg_live_ad_break_dash, getContext().getString(R.string.prefer_dash_live_streams));
    }

    /**
     * The live stream stands, its server holding it for an ad break, and it can't be moved off its client (see moveOffAdHold): the user is
     * told, once a break, and it's sent past the break once that's over.
     *
     * @return false when it isn't held
     */
    private boolean waitForAdBreakEnd() {
        LiveAdHold hold = getLiveAdHold();

        if (hold == null) {
            return false;
        }

        if (moveOffAdHold(hold)) {
            return true;
        }

        String breakKey = getAdBreakKey(hold);

        if (!breakKey.equals(mAdBreakStandKey)) {
            mAdBreakStandKey = breakKey;
            mAdBreakTries = 0;
            mAdBreakTryMs = SystemClock.elapsedRealtime();
        }

        if (isAdBreakLeaveDue(hold)) {
            leaveAdBreak(hold);
        } else if (!isEmbedPlayer() && !breakKey.equals(mAdBreakToldKey)) {
            mAdBreakToldKey = breakKey;
            String message = getContext().getString(R.string.msg_live_ad_break);
            String suggestion = getLiveDashSuggestion();
            // One message: a second one takes the first one's place
            MessageHelpers.showLongMessage(getContext(), suggestion != null ? message + "\n" + suggestion : message);
        }

        return true;
    }

    /**
     * The break is over for a viewer at the live position: its end is there to be played. Of one whose end isn't told, now and then.
     */
    private boolean isAdBreakLeaveDue(LiveAdHold hold) {
        long sinceMs = SystemClock.elapsedRealtime() - mAdBreakTryMs;
        long livePositionMs = getLivePositionMs();

        if (hold.endPositionMs < 0) {
            return livePositionMs >= 0 && sinceMs >= AD_BREAK_NO_END_RETRY_MS;
        }

        return livePositionMs >= hold.endPositionMs && (mAdBreakTries == 0 || sinceMs >= AD_BREAK_RETRY_MS);
    }

    /**
     * From a place before the break's end its server sends nothing, after the break too: the player goes to the first segment after it, or
     * to the live position when the end isn't told. Held there all the same, it's reloaded from there.
     */
    private void leaveAdBreak(LiveAdHold hold) {
        boolean isSought = mAdBreakTries > 0;
        mAdBreakTries++;
        mAdBreakTryMs = SystemClock.elapsedRealtime();

        if (isSought && hold.endPositionMs >= 0) {
            PlayerFailure failure = newFailure(PlayerFailure.KIND_STALL);
            addAdBreakDetails(failure, hold);
            failure.action("reload_video");
            endLiveHeadStand("reload");
            mVideoLoaderController.reloadVideo(0, VideoStart.REASON_AD_BREAK);
            failure.record();
            return;
        }

        Log.d(TAG, "The live stream's ad break is over: playing on after it");
        endLiveHeadStand("ad_break_end");
        getPlayer().setPositionMs(hold.endPositionMs >= 0 ? hold.endPositionMs + AD_BREAK_END_MARGIN_MS : getLivePositionMs());
    }

    /**
     * How long the break is (adBreakMs), and how long till its end is at the live position (adBreakLeftMs, below 0 once it's past it)
     */
    private void addAdBreakDetails(PlayerFailure failure, LiveAdHold hold) {
        failure.detail("adBreakMs", hold.durationMs >= 0 ? hold.durationMs : null);
        long livePositionMs = getLivePositionMs();
        failure.detail("adBreakLeftMs", hold.endPositionMs >= 0 && livePositionMs >= 0 ? hold.endPositionMs - livePositionMs : null);
    }

    /**
     * Where a live stream joined now is played from (see LiveEdge), -1 when its window isn't known
     */
    private long getLivePositionMs() {
        long durationMs = getPlayer().getDurationMs();

        return durationMs > 0 ? Math.max(0, durationMs - LiveEdge.getBufferMs(getPlayerTweaksData().getLiveBufferMs(), durationMs)) : -1;
    }

    /**
     * It still stands at its head: its end is looked for again (see LIVE_STAND_END_CHECK_MS), till it plays or its buffering ends another
     * way (see stopBufferingChecks). Only its end: the window's end runs on while it stands, so it's soon LIVE_BEHIND_HEAD_MS behind (see
     * applyBehindHeadRefetch).
     */
    private void recheckLiveHeadEnd() {
        Video video = getVideo();

        if (getPlayer() == null || video == null || !video.isLive || video.isLiveEnd || getPlayer().isPlaying()
                || !getPlayer().getPlayWhenReady() || mVideoLoaderController.isFixPending()
                || getBufferingMs() < 0 || getBufferingMs() >= LIVE_STAND_CHECKS_MS) {
            return;
        }

        if (LiveHeadWaits.countWithin(LIVE_HEAD_WAIT_WINDOW_MS) > 0) {
            checkLiveEnd(null);
        }

        // A stall's own check meanwhile puts this one off: the next is as long after that one
        long sinceCheckMs = SystemClock.elapsedRealtime() - mLiveEndCheckTimeMs;
        long delayMs = sinceCheckMs >= 0 && sinceCheckMs < LIVE_STAND_END_CHECK_MS ? LIVE_STAND_END_CHECK_MS - sinceCheckMs
                : LIVE_STAND_END_CHECK_MS;
        Utils.postDelayed(mRecheckLiveHeadEnd, Math.max(LIVE_HEAD_END_CHECK_MS, delayMs));
    }

    /**
     * Its server waits "for the head" while the position is LIVE_BEHIND_HEAD_MS or more behind the end of its window, where the segments
     * exist: not the head's wait, but a stream that ended (or whose session did) answered with empty segments. Its formats are fetched
     * again, as when its segments are gone (see onLiveSegmentsGone): an ended stream's are a video's. KZQW70NM: a DVR resume 32 min
     * behind the end got 0 KB first chunks, then six "live head" waits, and the user left at 16.8 s, before any stall was called.
     *
     * @return whether its formats are fetched again
     */
    private boolean applyBehindHeadRefetch() {
        Video video = getVideo();

        if (getPlayer() == null || video == null || !video.isLive || video.isLiveEnd) {
            return false;
        }

        long durationMs = getPlayer().getDurationMs();
        long positionMs = getPlayer().getPositionMs();
        long nowMs = SystemClock.elapsedRealtime();
        boolean isRefetchedLately = Helpers.equals(video.videoId, mLiveRefetchVideoId) && nowMs - mLiveRefetchMs < LIVE_REFETCH_MS;

        if (durationMs <= 0 || positionMs < 0 || durationMs - positionMs < getLiveBehindHeadMs() || isRefetchedLately) {
            return false;
        }

        mLiveRefetchVideoId = video.videoId;
        mLiveRefetchMs = nowMs;
        PlayerFailure failure = newFailure(PlayerFailure.KIND_STALL);
        failure.detail("behindLiveEndMs", durationMs - positionMs);
        failure.detail("liveHeadWaits", LiveHeadWaits.countWithin(LIVE_HEAD_WAIT_WINDOW_MS));
        failure.action("behind_head_refetch").action("refetch_formats").action("reload_video");
        YouTubeServiceManager.instance().invalidateFormatCache();
        mVideoLoaderController.reloadVideo(failure.getKind());
        failure.record();

        return true;
    }

    @Override
    public void onSeekEnd() {
        boolean isUserSeek = PlayerCommands.takeUserSeek();

        // Not a start's that hasn't played yet: its loading is timed from where it began (see BufferingDetector#onStartBuffering), the
        // resume's seek and its keyframe's are part of it. The user's is a wait begun again (see BufferingDetector#onStartUserSeek).
        if (!mBufferingDetector.isStartBuffering()) {
            mBufferingDetector.reset();
        } else if (isUserSeek) {
            mBufferingDetector.onStartUserSeek();
        } else if (FormatAttempts.isVideoRendered()) {
            // It showed a frame, and seeks to its keyframe: some time is left for it (see BufferingDetector#AFTER_FIRST_FRAME_MS)
            mBufferingDetector.onStartSeekAfterFrame();
        }
        // At another position: a stand there is another one, and the head's waits so far aren't its
        LiveHeadWaits.onSeek();
        LiveAdHolds.clear();
        stopBufferingChecks();
        endLiveHeadStand("seek");
        // Needed to detect additional buffering (e.g. hanged clients).
        // Don't worry this event will be canceled by subsequent onPlay() or onPause() if everything is ok.
        // Only when it plays: paused where it never gets ready (e.g. past the media), neither comes, and the "stall" reloaded the
        // video from 0:00. Played from there, its buffering is checked (see onBuffering()). Not when it plays already: the seek ended
        // ready, no play is told after it, and nothing would stop the timer (ZEWM787N #3: a rewind to 0:00 "stalled" 20 s later).
        if (getPlayer() != null && getPlayer().getPlayWhenReady() && !getPlayer().isPlaying()) {
            mBufferingDetector.onStartBuffering();
            startBufferingChecks();
        }

        // The jump isn't the audio playing: measured from here
        if (getPlayer() != null) {
            mPlayStartPositionMs = getPlayer().getPositionMs();
        }

        FormatAttempts.onSeek();
    }

    @Override
    public void onSeekPositionChanged(long positionMs) {
        // Its buffering isn't a stall
        FormatAttempts.onSeek();
    }

    @Override
    public void onPlay() {
        long nowMs = SystemClock.elapsedRealtime();
        long pausedMs = mPausedSinceMs >= 0 ? nowMs - mPausedSinceMs : -1;

        if (pausedMs >= LONG_PAUSE_MS) {
            mLongPauseStartMs = mPausedSinceMs;
            mLongPauseEndMs = nowMs;
            mPausedSinceMs = -1;
            restartDecoderAfterPause();
        } else if (mReleasedSinceMs >= 0 && nowMs - mReleasedSinceMs >= LONG_PAUSE_MS) {
            // Its player went while it played (e.g. the TV slept) and it plays again hours later in a new one: no pause was told, and
            // the poToken is as old as after one (see isAfterLongPause). The decoder is new: not fed again. KWBGDHPX #85, #122, #147:
            // woken after 32 h, 11 h and 19 h with no pause before, PENDING_MISSING on the reload, and the run left TV each time.
            mLongPauseStartMs = mReleasedSinceMs;
            mLongPauseEndMs = nowMs;
        }

        mReleasedSinceMs = -1;

        if (pausedMs >= PAUSE_LOADS_CHECK_MS) {
            mPlayAfterPauseMs = nowMs;
            mPauseLengthMs = pausedMs;
            mPlayAfterPauseVideoId = getVideo() != null ? getVideo().videoId : null;
            Utils.removeCallbacks(mCheckLoadsAfterPause);
            Utils.postDelayed(mCheckLoadsAfterPause, LOADS_AFTER_PAUSE_CHECK_MS);
        }

        mPausedSinceMs = -1;
        mNetworkWaitVideoId = null;
        releaseStopTitle();
        mBufferingDetector.onStopBuffering();
        stopBufferingChecks();
        endLiveHeadStand("played");
        // It plays: no network to wait for, and no reload at the end of the wait (see reloadLater)
        stopNetworkWait();

        if (mVideoLoaderController.cancelWaitReload()) {
            Log.d(TAG, "Plays again: the reload at the end of the wait is dropped");
        }
        // A source failure after this tells the loads that failed since (see addSourceErrorDetails)
        LoadErrors.onPlay();
        mSabrErrorFixAttempts = 0;
        mStallRetries.reset();
        mAdBreakStandKey = null;
        // A video played after it: the DNS fix stays
        mDnsFixFrom = -1;
        // It came: stuck again another time (e.g. opened again), it's reloaded again
        mStuckLoadVideoId = null;
        mRestartedLoadVideoId = null;
        mSilentServersVideoId = null;
        mServerFaultVideoId = null;
        mFaultedClients.clear();
        // Of the player that plays: another (e.g. a card's preview) may have played at its own speed since
        if (getPlayer() != null) {
            PlaybackSpeed.onChanged(getPlayer().getSpeed());
        }

        FormatAttempts.onPlaying(true);
        Plays.onPlaying(true, getPositionMs());
        Video video = getVideo();
        String videoId = video != null ? video.videoId : null;
        String client = mVideoLoaderController.getFormatClient();

        // A tunneled freeze the user paused (see onHealthFailure): played again, the player is made without tunneling
        if (mTunnelingRestartVideoId != null) {
            boolean isSameVideo = mTunnelingRestartVideoId.equals(videoId);
            mTunnelingRestartVideoId = null;

            if (isSameVideo && VideoDecoderState.isTunneling()) {
                mVideoLoaderController.restartEngine(PlaybackHealth.KIND_VIDEO_FROZEN);
            }
        }

        // Played again after a pause or a seek: from when it first played since the refusal
        if (!Helpers.equals(videoId, mSabrPlayedVideoId) || !Helpers.equals(client, mSabrPlayedClient)) {
            mSabrPlayedVideoId = videoId;
            mSabrPlayedClient = client;
            mSabrPlayedMs = SystemClock.elapsedRealtime();
        }

        if (client != null) {
            mPlayedVideoId = videoId;
            mPlayedClient = client;
            mPlayedMs = SystemClock.elapsedRealtime();
            // It plays a video: the one it refused before isn't followed by another (see applyForbiddenClientPick)
            mRefusedNeverPlayed.remove(client);
        }

        if (getPlayer() != null) {
            mPlayStartPositionMs = getPlayer().getPositionMs();
            mSoundBuffersAtPlay = SilenceDetector.getSoundBuffers();
            Utils.removeCallbacks(mCheckAudioPlayed);
            Utils.postDelayed(mCheckAudioPlayed, AUDIO_PLAYED_CHECK_MS);
        }
    }

    /**
     * It ended by itself: the end's stall check is over (see checkEndStall), else it would end it again
     */
    @Override
    public void onPlayEnd() {
        Utils.removeCallbacks(mCheckEndStall);
    }

    @Override
    public void onPause() {
        mPausedSinceMs = SystemClock.elapsedRealtime();
        mBufferingDetector.onStopBuffering();
        stopBufferingChecks();
        Utils.removeCallbacks(mCheckLoadsAfterPause);
        endLiveHeadStand("paused");
        Utils.removeCallbacks(mCheckAudioPlayed);
        FormatAttempts.onPaused();
        Plays.onPlaying(false, getPositionMs());
    }

    /**
     * The formats reached the player: a fetch that fails after this is another time's
     */
    @Override
    public void onSourceChanged(Video item) {
        mFetchRetries.reset();
        mSourceChangedMs = SystemClock.elapsedRealtime();
        // Of the source before, maybe another client's
        LiveAdHolds.clear();
        mIsLiveStartSentBack = false;
        Utils.removeCallbacks(mCheckLiveStart);

        // From here, not from its buffering: that's told once it's to play, and an HLS stream's play waits for its tracks, known with its
        // first segment. 8SZW6VFJ's three starts, on a server that hung, never got that far.
        if (item != null && item.isLive) {
            Utils.postDelayed(mCheckLiveStart, LIVE_START_CHECK_MS);
        }
    }

    @Override
    public void onNewVideo(Video item) {
        mBufferingDetector.start();
        stopBufferingChecks();
        Utils.removeCallbacks(mCheckLoadsAfterPause);
        // Before the formats tried are another video's: the stand's record has the ones it stood with
        endLiveHeadStand(item != null && Helpers.equals(item.videoId, mLiveHeadStandVideoId) ? "reload" : "other_video");
        // The format left is of the video before
        mTrackedVideoFormat = null;
        // The same video reloaded too: it makes its own track, and refused again it's checked for anew
        stopDeviceAudioCheck();
        FormatAttempts.onNewVideo(getContext(), item != null ? item.videoId : null);
        PlayerCommands.onNewVideo(item != null ? item.videoId : null);
        Plays.onNewVideo(item != null ? item.videoId : null);
        // OkHttp was for the video it was asked for: the chosen engine again for another one
        NetworkEngineFallback.onNewVideo(item != null ? item.videoId : null);

        if (item != null && item.videoId != null && item.videoId.equals(mDecoderErrorVideoId)) {
            // The same video reloaded (e.g. on a SABR error). The reload cleared the temp formats, the fallback still applies.
            reapplyDecoderErrorFallback();
        } else {
            mDecoderErrorVideoId = item != null ? item.videoId : null;
            forgetLineOfVideo();
            restoreStallClientSwitch(item);
            releaseStopTitle();
            mPausedSinceMs = -1;
            mLongPauseEndMs = -1;
            mLongPauseStartMs = -1;
            mReleasedSinceMs = -1;
            mOutageEndVideoId = null;
            mNetworkWaitVideoId = null;
            mDecoderErrorCount = 0;
            mAudioInitErrorCount = 0;
            mVideoFallback = null;
            mAudioFallback = null;
            mSpeedCodecVideoId = null;
            mDroppedLatelyVideoId = null;
            // At a card's preview too: its video opened in the player isn't another one here, and would go on as the one before it was
            // thinned
            FrameThinning.onNewVideo();
            mStuckDecoderVideoId = null;
            mDecoderFlushVideoId = null;
            mDecoderRestartVideoId = null;
            mLiveEndSeekSpentVideoId = null;
            mSabrRefusedVideoId = null;
            mSabrRefusedClients.clear();
            mPickDropVideoId = null;
            mSessionReloadVideoId = null;
            mDecoderMemoryVideoId = null;
            mDecoderAvcVideoId = null;
            mSurfaceHeldRestarts = 0;
            mCrawlReloadVideoId = null;
            mNoPlayableVideoId = null;
            // After its fallbacks are cleared: the line's cap is the video's starting limit
            applyLineCap(item);
        }

        limitToDisplayAtStart(item != null ? item.videoId : null);
    }

    /**
     * FIX (fork): what the line did to the video before, and the user's pick in it (gone too, see VideoStateController#onNewVideo): opened
     * again after another one, it was taken for picked still, and neither capped nor lowered for a slow line; its stall of then made the
     * next videos' cap of a pick; it wasn't raised again, and was lowered below the user's minimum at once. The cap stays (see LineCaps).
     */
    private void forgetLineOfVideo() {
        mFormatPickedVideoId = null;
        mLineStallVideoId = null;
        mLineStalled = null;
        mRaiseVideoId = null;
        mRaiseTo = null;
        mLineLimit = null;
        mMinimumStallVideoId = null;
        mBelowMinimumVideoId = null;
    }

    /**
     * The player opened for the video, told before it was there (see #onNewVideo), or was made again: its tracks aren't selected yet
     */
    @Override
    public void onEngineInitialized() {
        limitToDisplayAtStart(mDecoderErrorVideoId);
    }

    /**
     * The user picked a video format in the quality menu (see HQDialogController): the error fixer's video fallback for this video (a
     * codec, frame rate or quality limit, or a decoder error's) is dropped, and its decoder errors are counted anew, so the next reload of
     * the video plays the user's pick. EQ82C19S: the user picked VP9 720p25 (0 drops), and #20's reload put back #5's other_codec limit
     * (see reapplyDecoderErrorFallback), which won over the pick (see VideoStateController#restoreVideoFormat): AVC 720p50, 135 frames
     * dropped in 15 min.
     */
    public void onVideoFormatPicked() {
        onVideoFormatPicked(null);
    }

    /**
     * See #onVideoFormatPicked()
     *
     * @param format the one picked, null for a preset
     * @return whether the next videos start no higher than it, rather than at what's asked for (see #capAtPick)
     */
    public boolean onVideoFormatPicked(@Nullable FormatItem format) {
        // The user's pick: the next videos start at what's asked for again, and no raise goes over it. Unless it's a smaller one on a line
        // too slow for the bigger (see #capAtPick).
        boolean isCap = capAtPick(format);

        if (!isCap) {
            clearLineCap(format != null && !format.isDefault() ? "a pick of " + getQualityHeight(format) + "p" : "a pick");
        }

        mRaiseTo = null;
        mDisplayDropCodec = null;
        setDisplayLimit(null);
        Video picked = getVideo();
        mFormatPickedVideoId = picked != null ? picked.videoId : null;
        mVideoFallback = null;
        mDecoderErrorCount = 0;
        // Nor swapped for the playback speed when its tracks are told again (e.g. the reload's, see applySpeedCodec): the user's pick
        // stays, as it does after the speed's own swap
        Video video = getVideo();
        mSpeedCodecVideoId = video != null ? video.videoId : mSpeedCodecVideoId;

        return isCap;
    }

    /**
     * FIX (fork): the user picked an audio format, or the Automatic one: the AAC put in after an earlier failure of this video goes, else
     * the video's next reload plays it over the pick. Failed again, it's put in again.
     */
    public void onAudioFormatPicked() {
        mAudioFallback = null;
    }

    @Override
    public void onFinish() {
        releaseStopTitle();
        stopDeviceAudioCheck();
        mBufferingDetector.reset();
        stopBufferingChecks();
        // Before the formats tried are ended: the stand's record has the ones it stood with
        endLiveHeadStand("closed");
        stopNetworkWait();
        RxHelper.disposeActions(mLiveEndMetadataAction);
        // Opened again, the same live stream is another viewing: its end may be sought again, first (see applyLiveEndSeek)
        mLiveEndSeekVideoId = null;
        mLiveEndSeekSpentVideoId = null;
        // ...and an ad break it's in may move it, be told of and be left anew (see waitForAdBreakEnd)
        mAdBreakMovedKey = null;
        mAdBreakToldKey = null;
        mAdBreakStandKey = null;
        // Opened again, a video has every client asked without a wait first (see applyServerErrorWait)
        mFaultedClients.clear();
        Utils.removeCallbacks(mCheckAudioPlayed);
        FormatAttempts.end(getContext());
        Plays.onFinish(getPositionMs());
    }

    /**
     * The diagnostics kept in memory are written: in the background the app may be killed
     */
    @Override
    public void onViewPaused() {
        endLiveHeadStand("background");
        flushDiagnostics();
        Plays.onViewPaused(getPositionMs());
        mViewPausedMs = SystemClock.elapsedRealtime();
    }

    @Override
    public void onViewResumed() {
        Plays.onViewResumed();

        if (mViewPausedMs >= 0) {
            prepareReturn(SystemClock.elapsedRealtime() - mViewPausedMs);
            mViewPausedMs = -1;
        }
    }

    /**
     * Where the video is, -1 when not known (e.g. the player is gone)
     */
    private long getPositionMs() {
        return getPlayer() != null ? getPlayer().getPositionMs() : -1;
    }

    private void flushDiagnostics() {
        Context context = getContext();

        if (context == null) {
            return;
        }

        try {
            FormatAttempts.flush(context, false);
            PlayerFailureLog.instance(context).flush();
        } catch (RuntimeException e) {
            Log.e(TAG, "Can't write the diagnostics: %s", e.getMessage());
        }
    }

    /**
     * The formats the player tries, for the failures of the video (see FormatAttempts)
     */
    @Override
    public void onTrackChanged(FormatItem track) {
        if (getPlayer() == null) {
            return;
        }

        noteStartedAtDisplaySize();

        try {
            // A card's preview's are told as such (see FormatAttempts#REASON_PREVIEW)
            FormatAttempts.onTracks(getPlayer().getVideoFormat(), getPlayer().getAudioFormat(), isEmbedPlayer());
            FormatAttempts.onOffered(getPlayer().getVideoFormats(), getPlayer().getAudioFormats());
        } catch (RuntimeException e) {
            // Diagnostics only: the playback goes on without them
            Log.e(TAG, "Can't read the formats tried: %s", e.getMessage());
        }

        recordLeftCodecDrops(mTrackedVideoFormat);
        mTrackedVideoFormat = getPlayer().getVideoFormat();

        // The video's codec is known now: one that drops frames at this speed is swapped before it plays (the speed may be set before)
        applySpeedCodec(getPlayer().getSpeed());
        // A kind bigger than the display that dropped on it before starts at the display's size
        applyDisplaySizeAtStart();
    }

    /**
     * The user left the video format by the quality menu, faster than 1x, after it had dropped frames at its rate: its codec drops at
     * that rate (see FrameDropCodecs), as a failure of its drops would have told. BQJTQQ6T: each 1.6x video played AV1 1080p50 for
     * 10-13 s of drops (168 in 13 s), then the user picked AVC, and the failure was AVC's: AV1's drops were never counted, so no video
     * started on another codec (see #applySpeedCodec).
     *
     * @param left the video format playing before the tracks changed, null for none
     */
    private void recordLeftCodecDrops(@Nullable FormatItem left) {
        FormatAttempts.Left attempt = FormatAttempts.getLeft();
        Video video = getVideo();
        float speed = getPlayer() != null ? getPlayer().getSpeed() : 1;

        if (attempt == null || left == null || video == null || video.videoId == null || isEmbedPlayer() || speed <= 1
                || !FormatAttempts.REASON_USER_SELECTED.equals(attempt.nextReason) || left.getFrameRate() <= 0) {
            return;
        }

        // Thinned, its drops were counted as they came, for what was decoded then (see FrameThinning#onDropped)
        if (isThinned(left, speed)) {
            return;
        }

        // The video format stayed (e.g. the user picked another audio format): its codec wasn't left
        FormatItem current = getPlayer() != null ? getPlayer().getVideoFormat() : null;

        if (current != null && Helpers.equals(getCodecName(left), getCodecName(current))
                && Math.max(left.getWidth(), left.getHeight()) == Math.max(current.getWidth(), current.getHeight())) {
            return;
        }

        // The frames it played: the time times the rate it was decoded at
        double frames = attempt.playedMs / 1_000d * left.getFrameRate() * speed;

        if (attempt.droppedFrames < LEFT_DROPS_MIN || attempt.droppedFrames < frames * LEFT_DROPS_RATIO) {
            return;
        }

        String kind = getFrameDropKind(left, getCodecName(left), speed);

        if (kind != null) {
            Log.d(TAG, "%s left by the user after %s dropped frames: counted", kind, attempt.droppedFrames);
            FrameDropCodecs.add(getContext(), kind, video.videoId);
        }
    }

    /**
     * Faster now, the codec playing may drop frames at the rate (see #applySpeedCodec): its tracks may be known before. The speed told,
     * not the player's: it reads the one before till its playback thread takes it (ExoPlayerImpl#getPlaybackParameters), and the
     * switch didn't come at 1.5x on the emulator.
     */
    @Override
    public void onSpeedChanged(float speed) {
        applySpeedCodec(speed);
    }

    @Override
    public void onEngineReleased() {
        stopDeviceAudioCheck();
        mBufferingDetector.reset();
        stopBufferingChecks();
        endLiveHeadStand("released");
        Utils.removeCallbacks(mCheckAudioPlayed);
        // A stall going on ends here, as at a pause: nothing loads till the player is back. RZ64QH3B #6: the user was in the VPN's app for
        // 48 s of a "50 s stall", which counted toward the stalls' fixes.
        FormatAttempts.onPausedInBuffering();
        // Still there: where the video was when its player went (see PlaybackFragment#releasePlayer)
        Plays.onPlaying(false, getPositionMs());

        // Not paused: gone with its player from now (see onPlay). A pause before it counts from when it began.
        if (mPausedSinceMs < 0 && mReleasedSinceMs < 0 && getVideo() != null) {
            mReleasedSinceMs = SystemClock.elapsedRealtime();
        }
    }

    /**
     * The error is of the video or the audio of the formats tried (see FormatAttempts). Others (e.g. a 403 of the whole stream)
     * tell nothing of either. Nor does an AudioTrack the device refused (AudioSink.InitializationException): the device's, or the app's
     * tracks that fill it, not the stream's. GCGHXXNM #1-#6 and 5P95ZQRE: a Shield that refused every track marked the mp4a of each
     * video it refused failed, and vp9 720p30 + mp4a read 465 of 1186 audio failed after 179 h played. One the device refuses for its
     * config is marked when its fallback is played (see applyEngineErrorAction). Nor does a track whose output went away (see
     * #isAudioOutputGone): QNXHB8CA #1 marked Opus failed for a TV that dropped its HDMI sink.
     */
    private static void markFailedStream(int type, int rendererIndex, Throwable error) {
        // Nor protected media (see isProtectedMedia): the video's, every format of it fails so, and the format plays other videos.
        // KWBGDHPX #1, #2, #67, #68 marked VP9 1080p24 and AVC 1080p24 failed for two films.
        if (error instanceof AudioSink.InitializationException || isAudioOutputGone(error) || isProtectedMedia(error)) {
            return;
        }

        Boolean isVideo = null;

        String decoderName = null;

        if (error instanceof DecoderErrorException) {
            int trackType = ((DecoderErrorException) error).trackType;
            isVideo = trackType == C.TRACK_TYPE_VIDEO ? Boolean.TRUE : trackType == C.TRACK_TYPE_AUDIO ? Boolean.FALSE : null;
            decoderName = ((DecoderErrorException) error).decoderName;
        } else if (error instanceof DecoderInitializationException) {
            String mimeType = ((DecoderInitializationException) error).mimeType;
            isVideo = MimeTypes.isVideo(mimeType) ? Boolean.TRUE : MimeTypes.isAudio(mimeType) ? Boolean.FALSE : null;
            // Null: no decoder takes it
            String name = ((DecoderInitializationException) error).decoderName;
            decoderName = name != null ? name : "none";
        } else if (error instanceof AudioSink.WriteException || error instanceof AudioSink.ConfigurationException) {
            isVideo = false;
        } else if (type == PlayerEventListener.ERROR_TYPE_RENDERER || type == PlayerEventListener.ERROR_TYPE_SOURCE) {
            isVideo = rendererIndex == PlayerEventListener.RENDERER_INDEX_VIDEO ? Boolean.TRUE :
                    rendererIndex == PlayerEventListener.RENDERER_INDEX_AUDIO ? Boolean.FALSE : null;
        }

        if (isVideo != null) {
            FormatAttempts.onDecoder(isVideo, decoderName);
            FormatAttempts.onStreamFailed(isVideo);
        }
    }

    /**
     * An AudioTrack write the platform refused because the track is dead (AudioTrack.ERROR_DEAD_OBJECT, -6; the native DEAD_OBJECT,
     * -32): its output went away under it, e.g. a TV that went off took its HDMI sink, or the audio server restarted. Not the stream's
     * nor the format's.
     */
    @VisibleForTesting
    static boolean isAudioOutputGone(@Nullable Throwable error) {
        if (!(error instanceof AudioSink.WriteException)) {
            return false;
        }

        int code = ((AudioSink.WriteException) error).errorCode;

        return code == AUDIO_TRACK_DEAD_OBJECT || code == NATIVE_DEAD_OBJECT;
    }

    private void runEngineErrorAction(int type, int rendererIndex, Throwable error, PlayerFailure failure) {
        // Hide begin errors in embed mode (e.g. wrong date/time: unable to connect to...)
        if (isEmbedPlayer() && getPlayer() != null && getPlayer().getPositionMs() == 0) {
            failure.action("finish_embed");
            getPlayer().finish();
            return;
        }

        if (isStreamEnded() || isAtVideoEnd(VIDEO_END_ERROR_THRESHOLD_MS)) {
            // Url no longer works (e.g. live stream ended), or a video failed in its last seconds (e.g. draining its sound at the end
            // of the stream): it ended. A restart there plays nothing more, and its error message is about a video that played.
            failure.action("play_end");
            getMainController().onPlayEnd();
            return;
        }

        checkLiveEnd(failure);

        if (applySabrReloadPlayerAction(error, failure)) {
            return;
        }

        if (applySabrBackoffAction(error, failure)) {
            return;
        }

        if (applySabrPoTokenAction(error, failure)) {
            return;
        }

        if (applySabrRefusedAction(error, failure)) {
            return;
        }

        if (applySabrProtocolErrorAction(error, failure)) {
            return;
        }

        if (mVideoLoaderController.isFixPending()) {
            // The player a reload or a restart replaces failed on its way out, e.g. its load that hung timed out (KKSJMSQX #3: 565 ms
            // after a stall's restart was asked for). The fix asked for covers it: another one put the restart off and showed the
            // error.
            failure.action("fix_pending");
            return;
        }

        if (applySabrTimeoutAction(error, failure)) {
            return;
        }

        applyEngineErrorAction(type, rendererIndex, error, failure);
    }

    /**
     * SABR server sent ReloadPlayerResponse: at a start, the next client is asked at once, as for a refusal. The player response fetched
     * again for it was refused at its first request in each of the 8 starts that tell (XXYQ9VD0 #1: 2.4 s before the next client's
     * formats). Else it's one that asked again after its session was fetched anew while the video played (see
     * DefaultSabrChunkSource#onChunkLoadError): the player response is fetched with the server's token.
     */
    private boolean applySabrReloadPlayerAction(Throwable error, PlayerFailure failure) {
        SabrReloadPlayerError reloadError = null;
        Video video = getVideo();

        Throwable cause = error.getCause();
        if (cause instanceof SabrReloadPlayerError) {
            reloadError = (SabrReloadPlayerError) cause;
        }

        if (reloadError == null || video == null) {
            return false;
        }

        if (!Helpers.equals(video.videoId, mSabrErrorFixVideoId)) {
            mSabrErrorFixVideoId = video.videoId;
            mSabrErrorFixAttempts = 0;
        }

        // Reload doesn't help. Fallback to the common error handling (switch the client).
        if (++mSabrErrorFixAttempts > MAX_SABR_ERROR_FIX_ATTEMPTS) {
            return false;
        }

        if (!mBufferingDetector.isPlayable()) {
            boolean isMoved = applyClientPickDrop(failure);

            if (!isMoved) {
                String picked = mVideoLoaderController.pickNextClientForVideo();
                isMoved = picked != null;

                if (isMoved) {
                    failure.action("client_for_video:" + picked);
                }
            }

            if (isMoved) {
                failure.action("reload_video");
                reloadOnNextClient(failure);

                return true;
            }
        }

        // The first is the server's routine ask (e.g. its session expired in a long pause): reloaded, it plays on without a word
        if (mSabrErrorFixAttempts > 1) {
            // With the media server that asked (see ErrorMessages#describe)
            MessageHelpers.showLongMessage(getContext(), "%s. Attempt: %s", ErrorMessages.describe(reloadError), mSabrErrorFixAttempts);
        }

        failure.action("sabr_reload " + mSabrErrorFixAttempts + "/" + MAX_SABR_ERROR_FIX_ATTEMPTS).action("reload_video");
        YouTubeServiceManager.instance().reloadPlayerResponse(video.videoId, reloadError.reloadPlaybackToken);
        // At once: the error came when the buffer ran out, the picture stands still till the video plays again. A second's wait was
        // more than the reload took (FARAJV5R #100: 674 ms to its first frame).
        mVideoLoaderController.reloadVideo(0, failure.getKind());

        return true;
    }

    /**
     * The server told us to back off, honor it instead of re-requesting
     * immediately - otherwise we burn exactly the waiting period the server asked for.
     */
    private boolean applySabrBackoffAction(Throwable error, PlayerFailure failure) {
        SabrBackoffError backoffError = null;
        Video video = getVideo();

        Throwable cause = error.getCause();
        if (cause instanceof SabrBackoffError) {
            backoffError = (SabrBackoffError) cause;
        }

        if (backoffError == null || video == null) {
            return false;
        }

        if (!Helpers.equals(video.videoId, mSabrErrorFixVideoId)) {
            mSabrErrorFixVideoId = video.videoId;
            mSabrErrorFixAttempts = 0;
        }

        // Reload doesn't help. Fallback to the common error handling (switch the client).
        if (++mSabrErrorFixAttempts > MAX_SABR_ERROR_FIX_ATTEMPTS) {
            return false;
        }

        MessageHelpers.showLongMessage(getContext(), "%s. Attempt: %s", ErrorMessages.describe(backoffError), mSabrErrorFixAttempts);

        failure.action("sabr_backoff " + mSabrErrorFixAttempts + "/" + MAX_SABR_ERROR_FIX_ATTEMPTS).action("reload_video");
        // SABR may hang if the server issues a high backoffTime
        mVideoLoaderController.reloadVideo(failure.getKind());

        return true;
    }

    /**
     * SABR server requires attestation, or it's still pending: it won't send media past its grace period (about a minute) with this
     * poToken, at the same position after every reload. A TV token it rejects goes (e.g. the WebView's BotGuard makes bad ones): the
     * client streams without one, like before it had any. Otherwise another client: a pending TV token was a fresh one (51AQC7FS,
     * 0KPV79TF: the app had run under a minute), and without one the server required one (5V8J002W #11). Counted toward the wall's lap
     * (see countWallSwitch).
     */
    private boolean applySabrPoTokenAction(Throwable error, PlayerFailure failure) {
        Throwable cause = error.getCause();

        if (!(cause instanceof PoTokenError) || getVideo() == null) {
            return false;
        }

        PoTokenStatus status = ((PoTokenError) cause).status;
        // What the server made of it, as the error says: the protection statuses told may be of another stream (97Z1YWD3: PENDING on
        // the web clients, PENDING_MISSING on IOS, which sends none)
        failure.detail("poTokenStatus", status != null ? status.name() : null);
        // The TV make can't connect (BotGuard's server refused, its TLS failed): made again now it fails the same way, and the client
        // with no token is the wall's (see applyAttestationWallSwitch). 7R8WXK5J #1: potoken_refresh 4-5 s after the warm-up's BotGuard
        // request to www.google.com was refused, then #2 switched to VISIONOS 1.8 s later, which played.
        boolean isMakeUnreachable = isPoTokenMakeUnreachable(failure, status == PoTokenStatus.PENDING_MISSING);

        if (status == PoTokenStatus.INVALID && YouTubeServiceManager.instance().rejectPoToken(mVideoLoaderController.getFormatClient())) {
            failure.action("reject_potoken").action("reload_video");
            mVideoLoaderController.reloadVideo(failure.getKind());
        } else if (!applyPoTokenRefresh(failure, isAfterLongPause(), status == PoTokenStatus.PENDING_MISSING && !isMakeUnreachable)) {
            if (status == PoTokenStatus.MISSING || status == PoTokenStatus.PENDING_MISSING) {
                mTokenlessVideoId = getVideo().videoId;
                mTokenlessClient = mVideoLoaderController.getFormatClient();
            }

            applyAttestationWallSwitch(failure);
        }

        return true;
    }

    /**
     * The same client once more before the wall's switches (see applyAttestationWallSwitch), its poToken made again and the formats
     * fetched anew, a new session: once a video, for a PoTokenError (see applySabrPoTokenAction) and for a stall the stream told none of
     * (see applyStallPoTokenRefresh).<br/>
     * Resumed after hours (resume_refresh): the session and poToken the video began with are hours old, not the client's. One
     * same-client reload fixed every session expiry seen. 20TP218P #3: paused 4h58m, PENDING_MISSING on resuming, switched to
     * TV_SAMSUNG, where nothing played again.<br/>
     * Or the order's first client sent no poToken where it sends one (potoken_refresh): it had none (its make failed or backed off, or
     * the one it began with went with a stop the pause's timer never saw), not the wall. Not a client that makes none (e.g. IOS, always
     * PENDING_MISSING): there's no token to make again, the switch would be the wall's without its count, and the client wouldn't be
     * asked after the others in the next runs (see applyAttestationWallSwitch). JP3QJBR5 #1 and Z80AQZR9 #1: TV's first make failed
     * while the box was busy after its start ("none: PoTokenException", "backed off, timeout"), and the run left TV for TV_SAMSUNG on
     * its first video; the next run made it in 3-4 s and TV played. B4R9NVFV #2: resumed after the box slept 20 h with the video
     * stopped, the run went TV > TV_SAMSUNG (403) > TV_DOWNGRADED.
     *
     * @param isAfterLongPause the failure is a long pause's (see isAfterLongPause, isPendingSinceLongPause)
     * @param isTokenMissing the server's word is that it wants a poToken and none was sent (PENDING_MISSING), and the token's make
     *                       isn't known to fail on its connection (see YouTubeServiceManager#isPoTokenMakeUnreachable)
     * @return whether the video is reloaded on the same client: false leaves it to the wall's switch
     */
    private boolean applyPoTokenRefresh(PlayerFailure failure, boolean isAfterLongPause, boolean isTokenMissing) {
        Video video = getVideo();

        if (video == null || Helpers.equals(video.videoId, mResumeRefreshVideoId)) {
            return false;
        }

        String client = mVideoLoaderController.getFormatClient();
        boolean isWebViewMissing = isWebViewMissing();
        // Without a WebView there's no token to make: asked again, TV stopped at the same place 7.5 s later (089YZ04F #1, #2)
        String refresh = isAfterLongPause ? "resume_refresh"
                : isTokenMissing && !isWebViewMissing && isOrderFirstClient(client) && isPoTokenClient(client) ? "potoken_refresh" : null;

        if (refresh == null) {
            return false;
        }

        mResumeRefreshVideoId = video.videoId;
        failure.action(refresh);

        if (isWebViewMissing) {
            // Its session is what's old
            failure.action("refetch_player");
            YouTubeServiceManager.instance().reloadPlayerResponse(video.videoId, null);
        } else {
            failure.action(switchNextClient());
        }

        failure.action("reload_video");
        mVideoLoaderController.reloadVideo(failure.getKind());

        return true;
    }

    /**
     * A live stream left its client because no poToken was made in time (see applySabrPoTokenAction), its HLS stalls on the next one, and
     * the token is there by now: back to that client, for this video, once a video. TSXEVZD3 #27-#49: TV's token failed on two warm-ups
     * of a busy box, and the stream stayed on VISIONOS's HLS for 40 min, 5 MB of playlists at a time, where TV's SABR needed 1 Mbps.
     *
     * @return whether the video is reloaded on it
     */
    private boolean applyTokenClientReturn(PlayerFailure failure) {
        Video video = getVideo();
        String client = mTokenlessClient;

        if (video == null || !isLiveStream() || client == null || !Helpers.equals(video.videoId, mTokenlessVideoId)
                || Helpers.equals(video.videoId, mTokenReturnVideoId)
                || !PlayerFailure.PROTOCOL_HLS.equals(mVideoLoaderController.getFormatProtocol())
                || !VideoLoaderController.isTvPoTokenClient(client) || !YouTubeServiceManager.instance().isPoTokenReady()
                || !mVideoLoaderController.pickClientForVideo(client)) {
            return false;
        }

        mTokenReturnVideoId = video.videoId;
        mTokenlessVideoId = null;
        mTokenlessClient = null;
        failure.action("client_for_video:" + client).action("reload_video");
        reloadOnNextClient(failure);

        return true;
    }

    /**
     * A stall with the poToken's attestation pending, which the stream told no PoTokenError of (see runLongBufferingAction): the same
     * client once more first, as that error gets (see applyPoTokenRefresh), not the wall's switch at once. KWBGDHPX #122, #147: woken
     * after 11 h and 19 h, PENDING_MISSING at the resume, stalled 40 s on, and the run was switched to TV_SAMSUNG (whose DASH then refused
     * every video) and to VISIONOS (the next day's 92 starts), with a token 19 h old and the client fine. FQDZE97J #1, the same after six
     * days but told as a PoTokenError, played 3.7 s after waking on the same client. KWBGDHPX #103: PENDING_MISSING from the start of
     * the first video after boot, stalled at the wall at 0:59.9, and the run left TV.<br/>
     * Not over a fix asked for already, nor for a card's preview: the wall's switch answers those (see applyAttestationWallSwitch).
     *
     * @return whether the video is reloaded on the same client
     */
    private boolean applyStallPoTokenRefresh(PlayerFailure failure) {
        Video video = getVideo();

        if (video == null || mVideoLoaderController.isFixPending() || isEmbedPlayer()) {
            return false;
        }

        // The stream's last word, where a PoTokenError has its own status
        boolean isTokenMissing = ProtectionStatuses.isTokenMissing(video.videoId, mSourceChangedMs);
        boolean isMakeUnreachable = isPoTokenMakeUnreachable(failure, isTokenMissing);

        return applyPoTokenRefresh(failure, isPendingSinceLongPause(), isTokenMissing && !isMakeUnreachable);
    }

    /**
     * The poToken the server wants wasn't sent because its make can't connect, and made again now it would fail the same way: told with
     * the failure. Not when the video had waited for the network just before: the make met the same outage, and the network is back.
     * C8N23PZK #2: a TV woken after 44 h, nothing resolved for 5 s; the make failed in it, the video's formats came after it, and the run
     * was moved to TV_DOWNGRADED for the next 14.6 h.
     */
    private boolean isPoTokenMakeUnreachable(PlayerFailure failure, boolean isTokenMissing) {
        if (!isTokenMissing || !YouTubeServiceManager.instance().isPoTokenMakeUnreachable()) {
            return false;
        }

        failure.detail("poTokenMakeUnreachable", true);

        return mNetworkWaitAtMs <= 0 || SystemClock.elapsedRealtime() - mNetworkWaitAtMs > OUTAGE_OVER_MS;
    }

    /**
     * The attestation pending now is a long pause's: the video is paused LONG_PAUSE_MS or more, or played again within RESUME_WINDOW_MS
     * (see isAfterLongPause), or the server's word turned to pending between such a pause's start and RESUME_WINDOW_MS after its end,
     * whenever the stall of it comes. The server sends on for its grace period, and what's buffered plays out, before it stalls: a
     * minute and more after the resume, 20 s more till it's told. Not one pending since before the pause (e.g. IOS, always
     * PENDING_MISSING): that's the client's.
     */
    private boolean isPendingSinceLongPause() {
        if (isAfterLongPause()) {
            return true;
        }

        Video video = getVideo();

        if (video == null || mLongPauseEndMs < 0) {
            return false;
        }

        long pendingMs = ProtectionStatuses.getPendingMs(video.videoId, mSourceChangedMs);
        long pendingSinceMs = SystemClock.elapsedRealtime() - pendingMs;

        return pendingMs >= 0 && pendingSinceMs >= mLongPauseStartMs && pendingSinceMs <= mLongPauseEndMs + RESUME_WINDOW_MS;
    }

    /**
     * The client is the order's first: the run's own, where no fix moved it
     */
    private static boolean isOrderFirstClient(@Nullable String client) {
        List<String> order = MediaServiceData.instance().getClientOrder();

        return client != null && !order.isEmpty() && client.equals(order.get(0));
    }

    /**
     * The client sends a poToken it makes (see AppClient#isWebPotRequired, #isTvPotRequired): false for one that sends none (e.g. IOS),
     * or one not known
     */
    private static boolean isPoTokenClient(@Nullable String client) {
        if (client == null) {
            return false;
        }

        try {
            AppClient appClient = AppClient.valueOf(client);

            return appClient.isWebPotRequired() || appClient.isTvPotRequired();
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * Played again after a pause of LONG_PAUSE_MS or more: sent 1 ms on, its decoder flushed and fed again from the keyframe before (a
     * seek to where it is does nothing, see ExoPlayerImplInternal#seekToInternal). N8TJN6Y6 #4: after a 1h14m pause a MediaTek AVC
     * decoder took no input for 7.7 s, the picture still with the sound on. Not a live stream's, nor over a fix asked for already (e.g. a
     * reload of streams that expired).
     */
    private void restartDecoderAfterPause() {
        Video video = getVideo();

        if (getPlayer() == null || video == null || video.isLive || mVideoLoaderController.isFixPending()) {
            return;
        }

        long positionMs = getPlayer().getPositionMs();
        long durationMs = getPlayer().getDurationMs();

        if (positionMs < 0 || (durationMs > 0 && positionMs + 1 >= durationMs)) {
            return;
        }

        Log.d(TAG, "Played again after a long pause: its decoder fed again from %s ms", positionMs);
        getPlayer().setPositionMs(positionMs + 1);
    }

    /**
     * Played again after a pause of PAUSE_LOADS_CHECK_MS or more, the player still holds its loading back since before the play (see
     * LoadHolds), and what's buffered ahead runs out: its loading doesn't go on again. The engine is restarted at the position before the
     * stall (8JH4YXGS #2: the restart at the 20 s stall played 3.8 s later), and why is recorded (action loads_after_pause, with
     * pausedMs). Checked again while the hold goes on; not when the hold ended (it loads), nor with the video's end loaded.
     */
    private void checkLoadsAfterPause() {
        Video video = getVideo();
        PlaybackView player = getPlayer();

        if (player == null || video == null || video.isLive || isEmbedPlayer() || !Helpers.equals(video.videoId, mPlayAfterPauseVideoId)
                || !player.getPlayWhenReady() || mVideoLoaderController.isFixPending()) {
            return;
        }

        long sincePlayMs = SystemClock.elapsedRealtime() - mPlayAfterPauseMs;

        // It loaded since the play, or loads
        if (LoadHolds.getHeldMs() <= sincePlayMs) {
            return;
        }

        long positionMs = player.getPositionMs();
        long bufferedPositionMs = player.getBufferedPositionMs();
        long durationMs = player.getDurationMs();

        // Its end is loaded: nothing more to load
        if (durationMs > 0 && bufferedPositionMs >= durationMs - VIDEO_END_THRESHOLD_MS) {
            return;
        }

        long aheadMs = bufferedPositionMs - positionMs;

        if (aheadMs > LOADS_AFTER_PAUSE_AHEAD_MS) {
            Utils.postDelayed(mCheckLoadsAfterPause, LOADS_AFTER_PAUSE_CHECK_MS);
            return;
        }

        mPlayAfterPauseVideoId = null;
        PlayerFailure failure = newFailure(PlayerFailure.KIND_STALL);
        FormatAttempts.addStallDetails(failure, positionMs);
        LoadHolds.addDetails(failure);
        failure.buffered(bufferedPositionMs, positionMs)
                .detail("pausedMs", mPauseLengthMs)
                .detail("sincePlayMs", sincePlayMs);
        failure.action("loads_after_pause").action("restart_engine");
        Log.d(TAG, "No load since the play after a pause of %s ms, %s ms ahead: the engine restarted", mPauseLengthMs, aheadMs);
        mVideoLoaderController.restartEngine(failure.getKind());
        failure.record();
    }

    /**
     * The video is paused for LONG_PAUSE_MS or more, or played again after such a pause within RESUME_WINDOW_MS
     */
    private boolean isAfterLongPause() {
        long nowMs = SystemClock.elapsedRealtime();

        return (mPausedSinceMs >= 0 && nowMs - mPausedSinceMs >= LONG_PAUSE_MS)
                || (mLongPauseEndMs >= 0 && nowMs - mLongPauseEndMs <= RESUME_WINDOW_MS);
    }

    /**
     * SABR's media server refused the request (HTTP 401 or 403, see SabrDefaultLoadErrorHandlingPolicy#isRefused) while the poToken's
     * attestation was pending: past its grace period, the server refuses it at the same position after every retry and app restart
     * (CX17FXZW #1-#4: 401s 7 times a minute, protection PENDING since 23 s before). The server holding back its media this way is a
     * PoTokenError of its own (see applySabrPoTokenAction): another client, counted toward the wall's lap (see countWallSwitch). Refused
     * otherwise, see applySabrRefusedRefetch.
     */
    private boolean applySabrRefusedAction(Throwable error, PlayerFailure failure) {
        if (getVideo() == null || !SabrDefaultLoadErrorHandlingPolicy.isRefused(error) || !isAttestationPending()) {
            return false;
        }

        applyAttestationWallSwitch(failure);

        return true;
    }

    /**
     * A SABR request got no answer (e.g. its read timed out, see isConnectionError) while the poToken's attestation was pending: the
     * server holding back the media, as a stall of it is (see runLongBufferingAction), not the network. 65FDWR9C #1: protection went
     * from OK to PENDING 58.6 s before, in a 21 h pause, and the engine restart on the same client played 0 ms before the user left.
     * After a fix asked for already (see runEngineErrorAction): the player it replaces may time out on its way out.
     */
    private boolean applySabrTimeoutAction(Throwable error, PlayerFailure failure) {
        // Within the grace period the server still sends: a timeout then is the network's, reloaded as one (see applyEngineErrorAction)
        if (!isConnectionError(error) || !isAtAttestationWall()) {
            return false;
        }

        applyAttestationWallSwitch(failure);

        return true;
    }

    /**
     * SABR's server holds back the media while the poToken's attestation is pending, past its grace period (see isAttestationPending):
     * the next client, and the video again, counted toward the wall's lap (see countWallSwitch). Every client had its try: it stops
     * there, and says why.
     */
    private void applyAttestationWallSwitch(PlayerFailure failure) {
        // The player a switch asked for a moment ago replaces failed on its way out: its formats are the client counted already, and
        // counting it again would end the lap after one client
        if (mVideoLoaderController.isFixPending()) {
            failure.action("fix_pending");
            return;
        }

        // A card's preview: ended, as its errors at its start are (see runEngineErrorAction), and the run's client stays. Z80AQZR9 #1: a
        // preview 76 s after boot, TV's poToken not made yet, moved every video of the run to TV_SAMSUNG.
        if (isEmbedPlayer() && getPlayer() != null) {
            failure.action("finish_embed");
            getPlayer().finish();
            return;
        }

        // The video's own client (see applyClientPickDrop): its wall isn't the run's
        if (applyClientPickDrop(failure)) {
            failure.action("reload_video");
            reloadOnNextClient(failure);
            return;
        }

        // Before the lap forgets it (see countWallSwitch)
        boolean isMovedForVideo = mVideoLoaderController.isMovedForVideo();

        if (!countWallSwitch(failure)) {
            stopAtAttestationWall(failure);
            return;
        }

        // Asked after the others for a while, in the runs after this one too: the DuneHD's WEB never got its attestation, and each open
        // began at it again (0VE934JH #1, EZTWPPQ3 #1, 5VDGKNSN #1, see VideoInfoService#onAttestationWall)
        YouTubeServiceManager.instance().onAttestationWall(mVideoLoaderController.getFormatClient());

        // No poToken is made on this device, for any client: the others that need one stop at the same place, each after a reload and
        // the server's two waits of 4.8 s (089YZ04F #8-#13: 57 s and five reloads for 5 s of the same picture; 1JG8XFYF #3-#9, 62 s). One
        // that needs none is asked, for this video, or it stops here, told why.
        if (isWebViewMissing()) {
            failure.detail("webView", false);
            String picked = mVideoLoaderController.pickClientWithoutPoTokenForVideo();

            if (picked == null) {
                stopAtAttestationWall(failure);
                return;
            }

            failure.action("client_for_video:" + picked).action("reload_video");
            reloadOnNextClient(failure);
            return;
        }

        // Moved by a fix, with no client left to move it to: every one had its try, before the lap comes round (see applyWallLapEnd)
        if (isMovedForVideo && applyWallLapEnd(failure)) {
            return;
        }

        // A client the video was moved to by a fix (see VideoLoaderController#pickNextClientForVideo): the next one for the video too,
        // the lap counted the same, and the run's client stays. JAWT8HYC #11, #13: a lap for a connection that failed on every client
        // reached WEB_SAFARI and MWEB, whose walls switched the run's client twice, signed in, with TV at no wall.
        String picked = isMovedForVideo ? mVideoLoaderController.pickNextClientForVideo() : null;

        if (picked != null) {
            failure.action("client_for_video:" + picked).action("reload_video");
        } else {
            failure.action("switch_next_client_now").action("reload_video");
            YouTubeServiceManager.instance().switchNextClientNow();
        }

        reloadOnNextClient(failure);
    }

    /**
     * The server refused the video on its client, and another one is asked: at once. The second a reload waits otherwise is for the
     * same servers asked again, and another client's session is a new request to others: 48 of 50 refused starts on 23 submissions waited
     * it out with nothing going on (e.g. XXYQ9VD0 #1, KQJRZY6Y #2-#7), and in 100 client changes no other error came within it. The
     * number of clients tried is limited all the same (see countWallSwitch, countSabrRefusal, MAX_FORBIDDEN_PICKS).
     */
    private void reloadOnNextClient(PlayerFailure failure) {
        mVideoLoaderController.reloadVideo(0, failure.getKind());
    }

    /**
     * The client that failed the video is the video's own, not the run's: picked for it in the player, or remembered from when it was
     * moved to it in a run before (see VideoLoaderController#dropClientPick). Its failure says nothing of the run's client, which the
     * fixes for a client that fails would move every video off. The pick is dropped and the video asked of the order's clients again,
     * once a video: failing there too, it's fixed as any other. KX3NEPNX #1-#7: WEB picked in the player for a video TV was playing
     * hit the wall at once, and the run went WEB_SAFARI, IOS, MWEB, ANDROID_VR, each refused, 19 s before TV played it again. MB3MT5W3
     * #3: VISIONOS, remembered for a video since the day before, was refused at 0:59.9 and the run moved from TV, which had played the
     * seven videos before, to TV_DOWNGRADED and WEB.
     *
     * @return whether it was dropped: the caller reloads the video
     */
    private boolean applyClientPickDrop(PlayerFailure failure) {
        Video video = getVideo();

        if (video == null || video.videoId == null || Helpers.equals(video.videoId, mPickDropVideoId)) {
            return false;
        }

        String dropped = mVideoLoaderController.dropClientPick();

        if (dropped == null) {
            return false;
        }

        mPickDropVideoId = video.videoId;
        failure.action("drop_client_pick:" + dropped);

        return true;
    }

    /**
     * The client that refused the video was asked only because the run's gave nothing for this video (see
     * VideoLoaderController#isFallbackForVideo, e.g. TV's "unplayable OK post_live_sabr_only" for a live stream that had just ended):
     * the next client for this video only, the run's client kept. K420W0RT #1: VISIONOS, this video's fallback, answered 403 at 34 s,
     * and the switch moved the run off TV, whose SABR had played the videos before it and played the four after it on TV_SAMSUNG.
     *
     * @return whether a client was picked for the video
     */
    private boolean applyFallbackClientPick(PlayerFailure failure) {
        if (!mVideoLoaderController.isFallbackForVideo()) {
            return false;
        }

        String picked = mVideoLoaderController.pickNextClientForVideo();

        if (picked == null) {
            return false;
        }

        failure.action("client_for_video:" + picked);

        return true;
    }

    /**
     * The client is switched for the attestation wall: past its grace period (about the video's first minute), SABR's server holds back
     * the media of a poToken whose attestation is pending, and IOS's fresh sessions are refused. Counted for the video while it never
     * plays past where it stopped. Signed out, every client of the order failed it: the TV ones asked for a sign-in, the web ones'
     * attestation stayed pending, IOS's sessions were refused; the app went from client to client at 0:59.9, a reload each time, for 2
     * and 3.5 minutes till the user left (97Z1YWD3 #1-#23, 45 errors). Both MediaServiceCore's switch and the client picked for the video
     * (see VideoLoaderController#pickNextClientForVideo) go round the order: once a client its formats came from comes round again,
     * every client of it had its try.
     *
     * @return false when every client had its try: the caller stops (see stopAtAttestationWall), it neither switches nor reloads
     */
    private boolean countWallSwitch(PlayerFailure failure) {
        Video video = getVideo();

        if (video == null || video.videoId == null) {
            return true;
        }

        long positionMs = getPlayer() != null ? getPlayer().getPositionMs() : -1;
        long nowMs = SystemClock.elapsedRealtime();

        // Another video, this one played past the wall since, or its lap left long ago: a lap of its own
        if (!video.videoId.equals(mWallVideoId) || positionMs > mWallPositionMs + WALL_PASSED_MS || nowMs - mWallSwitchMs > WALL_LAP_GAP_MS) {
            resetWall();
            mWallVideoId = video.videoId;
        }

        mWallSwitchMs = nowMs;

        mWallPositionMs = Math.max(mWallPositionMs, positionMs);
        mIsWallSignInAsked |= isSignInAsked(ClientAttempts.get(video.videoId));
        // What it played on the client was the server's grace, not the client playing it
        mVideoLoaderController.forgetWallClientPick();

        String client = mVideoLoaderController.getFormatClient();
        boolean isLapDone = client != null && mWallClients.contains(client)
                || mWallSwitches >= MediaServiceData.instance().getClientOrder().size();

        if (!isLapDone) {
            mWallSwitches++;

            if (client != null) {
                mWallClients.add(client);
                // Not the client another fix moves the video to next (see VideoLoaderController#onClientRefused): a 403 or a stall on
                // a client after it would pick by the order alone, and go back to one of its own lap
                mVideoLoaderController.onClientRefused(client);
            }
        }

        // The clients of its lap so far, this one's included
        failure.detail("wallClients", new JSONArray(mWallClients));

        return !isLapDone;
    }

    /**
     * The video's wall lap goes on (see countWallSwitch), a fix is about to move it to the next client, and there's none left to move
     * it to: every other client of the order stopped it at the wall, refused it, couldn't play it or is at the bot check (see
     * VideoLoaderController#isNoClientLeftForVideo). The next one would be a client of its own lap: it stops here, told as when the lap
     * comes round (see stopAtAttestationWall). 901AMFKK #5-#13, signed out: WEB, WEB_SAFARI and MWEB at the wall, the TV clients at the
     * bot check, WEB_EMBED and GEO unplayable, IOS's session and ANDROID_VR's stream refused; VISIONOS's 403 then moved the video to
     * WEB again (#12), and the sign-in message came 6.7 s later (#13), 34 s after the lap began.
     *
     * @return whether it stopped: the caller neither switches nor reloads
     */
    private boolean applyWallLapEnd(PlayerFailure failure) {
        Video video = getVideo();

        if (video == null || video.videoId == null || !video.videoId.equals(mWallVideoId)
                || SystemClock.elapsedRealtime() - mWallSwitchMs > WALL_LAP_GAP_MS || mVideoLoaderController.isFixPending()
                || !mVideoLoaderController.isNoClientLeftForVideo()) {
            return false;
        }

        mIsWallSignInAsked |= isSignInAsked(ClientAttempts.get(video.videoId));
        failure.detail("wallClients", new JSONArray(mWallClients));
        failure.detail("noClientLeft", true);
        stopAtAttestationWall(failure);

        return true;
    }

    /**
     * Every client had its try at the attestation wall (see countWallSwitch): nothing more is reloaded, and the user is told why, paused
     * where it stopped. Signed out, or asked by a client for a sign-in (a bot check), to sign in: signed in on the same box, TV played
     * every start (97Z1YWD3). Played or opened again, it has another lap.
     */
    private void stopAtAttestationWall(PlayerFailure failure) {
        boolean isSignInToTell = mIsWallSignInAsked || !isSignedIn();
        failure.action(isSignInToTell ? "attestation_stop_sign_in" : "attestation_stop");
        resetWall();
        Context context = getContext();

        if (context == null) {
            return;
        }

        // Why it's this device's: signed out, a TV with no WebView stopped each video after a minute, and nothing said so (089YZ04F,
        // 1JG8XFYF, FH9JT01X)
        String message = context.getString(isWebViewMissing()
                ? (isSignInToTell ? R.string.msg_no_webview_sign_in : R.string.msg_no_webview)
                : isSignInToTell ? R.string.msg_attestation_sign_in : R.string.msg_attestation_wall);
        MessageHelpers.showLongMessage(context, message);

        if (getPlayer() != null) {
            getPlayer().setPlayWhenReady(false);
            // In place of the error's title: what the user can do about it, kept when the video's details come again (see
            // releaseStopTitle)
            holdStopTitle(message);
            getPlayer().showProgressBar(false);
            // The title is seen only with the controls
            getPlayer().showOverlay(true);
        }
    }

    private void resetWall() {
        mWallVideoId = null;
        mWallPositionMs = -1;
        mWallClients.clear();
        mWallSwitches = 0;
        mIsWallSignInAsked = false;
    }

    /**
     * A client asked for a sign-in, not for the viewer's age: a bot check (97Z1YWD3, signed out: TV, TV_SAMSUNG and TV_DOWNGRADED, "sign
     * in to confirm you're not a bot")
     */
    private static boolean isSignInAsked(@Nullable List<ClientAttempts.Attempt> attempts) {
        if (attempts == null) {
            return false;
        }

        for (ClientAttempts.Attempt attempt : attempts) {
            if (!attempt.ageGated && STATUS_LOGIN_REQUIRED.equals(attempt.status)) {
                return true;
            }
        }

        return false;
    }

    /**
     * The clients that asked for a sign-in, two or more, all said the same: a bot check's words are the session's (Q8XV24M5, SEQ76YBC,
     * 7PMYG9VS). A private video's are each client's own ("Please sign in", "Private video", "This video is private": YYPVQBK7 #1), and
     * the reason shown for it stays YouTube's. Compared, not matched: they're in the user's language.
     */
    private static boolean isBotCheck(@Nullable List<ClientAttempts.Attempt> attempts) {
        if (attempts == null) {
            return false;
        }

        String words = null;
        int clients = 0;

        for (ClientAttempts.Attempt attempt : attempts) {
            if (attempt.ageGated || !STATUS_LOGIN_REQUIRED.equals(attempt.status)) {
                continue;
            }

            String described = attempt.describe();

            if (words != null && !words.equals(described)) {
                return false;
            }

            words = described;
            clients++;
        }

        return clients > 1;
    }

    /**
     * No poToken is made on this device. Not the service's: a test's.
     */
    boolean isWebViewMissing() {
        return !MediaServiceData.instance().isWebViewSupported();
    }

    /**
     * An account is signed in. Not the account manager's: a test's.
     */
    boolean isSignedIn() {
        return YouTubeSignInService.instance().isSigned();
    }

    /**
     * SABR's server refused the request with a SabrError (see SabrProtocolError), e.g. sabr.malformed_config: the player response's
     * ustreamer config no longer applies, and every request after it is refused. Sent again, the request gets the same answer: the
     * player response is fetched again, with the same client. Refused again soon after, or refused with a player response the stream
     * had just fetched again itself (the server asked it to, see SabrManifest#requestSessionRefresh), the fresh one didn't help: the
     * next client right away, for this video only (see VideoLoaderController#pickNextClientForVideo). Not its poToken first (see
     * YouTubeServiceManager#switchNextClient): that one may be reset again a minute later, so a client refused each time after that
     * was never left.<br/>
     * Unless the video played on the client since the refusal before: that's of the stream, not of the client. 0CW972QK and H8ZP1GPV:
     * TV played Hf-CqpBeDs0 15-40 s at a time, each time refused 38-95 ms into a session the stream had just swapped in (see
     * SabrManifest#refreshSession), during a burst of seeks, and the clients it was moved to failed it (503s, a poToken pending) for
     * 6-15 s a lap. The player response is fetched again and the video reloaded on it: a whole new stream. Refused again before it
     * played, the next client.<br/>
     * Not reset when it plays: a refused player response plays what it loaded before.
     */
    private boolean applySabrProtocolErrorAction(Throwable error, PlayerFailure failure) {
        Throwable cause = error.getCause();
        Video video = getVideo();

        if (!(cause instanceof SabrProtocolError) || video == null) {
            return false;
        }

        SabrProtocolError protocolError = (SabrProtocolError) cause;
        // What the refused request asked for, and how fresh its session was (see SabrManifest#describeRequest)
        failure.detail("sabrRequest", protocolError.getRequest());
        long sessionAgeMs = protocolError.getSessionAgeMs();
        failure.detail("sabrSessionAgeMs", sessionAgeMs >= 0 ? sessionAgeMs : null);
        addSabrPoToken(failure, protocolError.getPoToken());

        long nowMs = SystemClock.elapsedRealtime();
        boolean isRepeated = isSabrErrorRepeated(video, nowMs);
        boolean isFreshSessionRefused = isFreshSessionRefused(protocolError);
        String client = mVideoLoaderController.getFormatClient();
        boolean hasPlayedOnClient = hasPlayedOnSabrClient(video, nowMs);
        mSabrPlayedVideoId = null;
        mSabrPlayedClient = null;
        mProtocolRefetchVideoId = null;

        if (hasPlayedOnClient) {
            // It played: the refusals before it are another lap's (see countSabrRefusal), whatever this one is. One kept through a
            // refusal that's neither repeated nor of a fresh session (the first after minutes of play) ended the lap after it a
            // client early, on the one that refused the video before it played.
            mSabrRefusedClients.clear();
        }

        if ((isRepeated || isFreshSessionRefused) && hasPlayedOnClient) {
            failure.detail("sabrPlayedOnClient", true);
        }

        boolean isClientChanged = false;

        if ((isRepeated || isFreshSessionRefused) && !hasPlayedOnClient) {
            // A fresh session refused with the attestation pending is the wall's (see countWallSwitch): 97Z1YWD3's IOS, which sends no
            // poToken (PENDING_MISSING), was refused sabr.no_video_selected 30-200 ms into each, ten times
            if (isFreshSessionRefused && isAtAttestationWall() && !mVideoLoaderController.isFixPending() && !countWallSwitch(failure)) {
                stopAtAttestationWall(failure);
                return true;
            }

            // The player a fix asked for a moment ago replaces: its client is counted already
            boolean isFixPending = mVideoLoaderController.isFixPending();

            // The client refused this video already, and the clients tried since came back to it: every one had its try
            if (!isFixPending && !countSabrRefusal(video, client, failure)) {
                stopSabrRefusedLap(video, cause, failure);
                return true;
            }

            MessageHelpers.showLongMessage(getContext(), ErrorMessages.describe(cause));

            // Its fresh session refused before it played anything: asked after the order's others for a while, as a client at the
            // wall is (see VideoInfoService#onAttestationWall), so a fetch that walks the order doesn't come back with it first. Not
            // the order's first, which plays the other videos. No IOS session played in 69 submissions (0 of 35 starts, 207 refusals
            // on 4 devices, signed in or not), and the fetch gave it back as playable 118 times.
            if (isFreshSessionRefused && !isFixPending && client != null && !isOrderFirstClient(client)) {
                YouTubeServiceManager.instance().onAttestationWall(client);
            }

            if (applyClientPickDrop(failure)) {
                Log.d(TAG, "SABR refused the video's own client: the order's clients again");
            } else {
                // The client refuses this video: the next one for it only, remembered for when it's opened again. The other videos
                // play on the order's first (89HAAW4J: TV played the others, and the switch kept TV_SAMSUNG for all of them).
                String picked = mVideoLoaderController.pickNextClientForVideo();

                if (picked != null) {
                    failure.action("client_for_video:" + picked);
                } else {
                    failure.action("switch_next_client_now");
                    YouTubeServiceManager.instance().switchNextClientNow();
                }
            }

            isClientChanged = true;
        } else {
            mProtocolRefetchVideoId = video.videoId;
            mProtocolRefetchLoads = FormatAttempts.getMediaLoads();
            mSabrProtocolErrorVideoId = video.videoId;
            mSabrProtocolErrorTimeMs = nowMs;

            if (applyPreparedSabrRefetch(video, failure)) {
                return true;
            }
        }

        mSabrProtocolErrorVideoId = video.videoId;
        mSabrProtocolErrorTimeMs = nowMs;
        failure.action("reload_video");

        if (isClientChanged) {
            reloadOnNextClient(failure);
        } else {
            mVideoLoaderController.reloadVideo(failure.getKind());
        }

        return true;
    }

    private boolean isSabrErrorRepeated(Video video, long nowMs) {
        return Helpers.equals(video.videoId, mSabrProtocolErrorVideoId) && nowMs - mSabrProtocolErrorTimeMs <= REPEATED_SABR_ERROR_MS;
    }

    /**
     * The server had asked for the player response again, the stream fetched it, and the fresh one was refused too: fetched once more,
     * it's refused the same (89HAAW4J, XWR8QQN7, F0SVV9N8: refused, refetched, refused again, 1.8 s each time)
     */
    private static boolean isFreshSessionRefused(SabrProtocolError error) {
        return error.getSessionAgeMs() >= 0 && error.getSessionAgeMs() <= FRESH_SABR_SESSION_MS;
    }

    /**
     * Once per play: refused again before it plays a while, it's the client's. After a refetch, a play of what was buffered before it
     * doesn't count: the fresh session has to have loaded media. KZT4NKF7 #11-#13: refused 35 ms into each refetched session, which
     * loaded nothing, the video played its 5-6 s buffered each time, and it was refetched three times in 70 s before the client was left
     * (1m46s in all).
     */
    private boolean hasPlayedOnSabrClient(Video video, long nowMs) {
        String client = mVideoLoaderController.getFormatClient();
        boolean hasLoadedSinceRefetch = !Helpers.equals(video.videoId, mProtocolRefetchVideoId)
                || FormatAttempts.getMediaLoads() > mProtocolRefetchLoads;

        return client != null && mSabrPlayedVideoId != null && mSabrPlayedVideoId.equals(video.videoId)
                && client.equals(mSabrPlayedClient) && nowMs - mSabrPlayedMs >= SABR_PLAYED_MS && hasLoadedSinceRefetch;
    }

    /**
     * The refusal is the client's: another one is asked (see applySabrProtocolErrorAction), not the player response again
     */
    private boolean isSabrClientRefusing(Video video, SabrProtocolError error) {
        long nowMs = SystemClock.elapsedRealtime();

        return (isSabrErrorRepeated(video, nowMs) || isFreshSessionRefused(error)) && !hasPlayedOnSabrClient(video, nowMs);
    }

    /**
     * SABR refused the video on the client before it played there: counted for the video, with the clients that refused it before. The
     * client picked for it next (see VideoLoaderController#pickNextClientForVideo) is asked first, and the fetch goes on along the order
     * when that one can't play it, so it may come back with a client that refused it already, which is refused again, and picked past
     * again. ZM31BP8G #13-#111 and G1VTVZX2 #7-#29, signed out: IOS's session was refused 30-160 ms in, GEO was picked, the fetch
     * answered "GEO, ANDROID_VR, VISIONOS, WEB_EMBED unplayable, IOS ok", and IOS was refused again, every 3 s till the user left: 205
     * errors, 35 starts that never played, the run's client left on IOS. JAWT8HYC #16: a lap of ten clients came back to TV, refused as
     * it had been 7 min before, and went on to TV_SAMSUNG again.
     *
     * @return false when the client refused it before in this lap: the caller stops (see stopSabrRefusedLap)
     */
    private boolean countSabrRefusal(Video video, @Nullable String client, PlayerFailure failure) {
        if (!Helpers.equals(video.videoId, mSabrRefusedVideoId)) {
            mSabrRefusedVideoId = video.videoId;
            mSabrRefusedClients.clear();
        }

        boolean isLapDone = client != null && mSabrRefusedClients.contains(client);

        if (client != null && !isLapDone) {
            mSabrRefusedClients.add(client);
            // Not the client another fix moves the video to next, as one that stopped it at the wall (see countWallSwitch)
            mVideoLoaderController.onClientRefused(client);
        }

        failure.detail("sabrRefusedClients", new JSONArray(mSabrRefusedClients));

        return !isLapDone;
    }

    /**
     * Every client the video was asked of refused it or couldn't play it (see countSabrRefusal): nothing more is reloaded, the user is
     * told why, and the run's client is the order's first again, not the one the lap ended on. Signed out, or asked by a client for a
     * sign-in (a bot check), to sign in (see stopAtAttestationWall); else that YouTube refused it, with the refusal (see
     * stopRefusedVideo). Played or opened again, it has another lap.
     */
    private void stopSabrRefusedLap(Video video, Throwable cause, PlayerFailure failure) {
        mSabrRefusedVideoId = null;
        mSabrRefusedClients.clear();
        // A lap's switches may have moved it (see applyAttestationWallSwitch): ZM31BP8G and G1VTVZX2 began their next runs on IOS
        failure.action("reset_client");
        YouTubeServiceManager.instance().resetClient();

        if (!isSignedIn() || isSignInAsked(ClientAttempts.get(video.videoId))) {
            mIsWallSignInAsked = true;
            stopAtAttestationWall(failure);
        } else {
            stopRefusedVideo(ErrorMessages.describe(cause), failure);
        }
    }

    /**
     * Tunneling was turned off (see TunnelingFallback#turnOff): the engine restarts without it, or with a freeze that's over (a start's,
     * see onHealthFailure), the next player is made without it. Turned off in another run before, it's suspended on the device from now
     * on, and the message says so.
     *
     * @param isRestarted the engine restarts now
     * @param isTurnedOff it was on till now (see TunnelingFallback#turnOff): the user is told, once
     */
    private void applyTunnelingOff(PlayerFailure failure, boolean isRestarted, boolean isTurnedOff) {
        boolean isSuspended = TunnelingFallback.isSuspended(getContext());
        failure.action(isSuspended ? "tunneling_suspended" : "tunneling_off");

        if (isTurnedOff) {
            MessageHelpers.showLongMessage(getContext(), isSuspended ? R.string.msg_tunneling_suspended : R.string.msg_tunneling_off);
        }

        if (isRestarted) {
            failure.action("restart_engine");
            mVideoLoaderController.restartEngine(failure.getKind());
        }
    }

    /**
     * The video's stall switched the client as one that hangs at start (see runLongBufferingAction), and its failure now is the
     * network's: the switch was the outage's, the first client again (QYZPW0FN: switched to VISIONOS during an outage, kept for every
     * video of the run after it)
     */
    private void undoStallClientSwitch(PlayerFailure failure) {
        Video video = getVideo();

        if (video == null || mStallSwitchVideoId == null || !mStallSwitchVideoId.equals(video.videoId)) {
            return;
        }

        mStallSwitchVideoId = null;
        failure.action("reset_client");
        YouTubeServiceManager.instance().resetClient();
    }

    /**
     * Why the video stopped, in place of its title till it plays again or another one opens (see releaseStopTitle). Set as a plain
     * title, the reload's metadata put the video's title back moments later, and only the toast had said why (forbidden_stop on the
     * emulator, 2026-12-08).
     */
    private void holdStopTitle(String message) {
        getPlayer().holdTitle(message);
        mIsStopTitleHeld = true;
    }

    /**
     * The video plays again, another one opens or the player closes: its own title again
     */
    private void releaseStopTitle() {
        if (!mIsStopTitleHeld) {
            return;
        }

        mIsStopTitleHeld = false;

        if (getPlayer() != null) {
            getPlayer().holdTitle(null);
        }
    }

    /**
     * A lowering for the line's speed (see #lowerVideoFormat): the format it went down from is gone back to, step by step, as the line
     * keeps up again (see #checkRaise). Lowered again soon after a raise, the line doesn't keep up after all: no more raises for the video.
     */
    private void noteLoweredForLine(FormatItem from, FormatItem limit) {
        Video video = getVideo();

        if (video == null || video.videoId == null) {
            return;
        }

        long nowMs = SystemClock.elapsedRealtime();

        if (!video.videoId.equals(mRaiseVideoId)) {
            mRaiseVideoId = video.videoId;
            mRaiseTo = from;
            mRaisedAtMs = -1;
            mIsRaiseBlocked = false;
        } else if (mRaiseTo == null || getQualityHeight(from) > getQualityHeight(mRaiseTo)) {
            mRaiseTo = from;
        }

        if (mRaisedAtMs >= 0 && nowMs - mRaisedAtMs < RAISE_HOLD_MS) {
            mIsRaiseBlocked = true;
        }

        mLineLimit = limit;
        mRaiseAfterMs = nowMs + RAISE_WAIT_MS;
    }

    /**
     * Once a minute: a video lowered for the line's speed goes one size up, in the player that plays, when the line keeps up with
     * RAISE_MARGIN times its bitrate, RAISE_WAIT_MS after the lowering, its last stall and its last raise, up to the format it was lowered
     * from. A lowering held for the rest of the video: KQTV8EAX #2-#3, a one-minute crawl on a line proven at 50 Mbps left 4K60 at 720p30
     * for 40 min; APEQH09X #14-#16, the user put 1080p back by hand three times. Not over a pick of the user's since (see
     * #onVideoFormatPicked).
     */
    @Override
    public void onTickle() {
        checkRaise();
    }

    @VisibleForTesting
    void checkRaise() {
        Video video = getVideo();
        FormatItem raiseTo = mRaiseTo;

        if (raiseTo == null || mIsRaiseBlocked || video == null || !Helpers.equals(video.videoId, mRaiseVideoId) || getPlayer() == null
                || !getPlayer().isPlaying() || isEmbedPlayer() || SystemClock.elapsedRealtime() < mRaiseAfterMs) {
            return;
        }

        FormatItem playing = getPlayer().getVideoFormat();
        // Not from a real 720p to a 1080p upscaled from it, unless it was lowered from an upscaled one. Nor from SDR to HDR, or back.
        List<FormatItem> videoFormats = ofSameRange(withoutUnwantedSr(getPlayer().getVideoFormats(), raiseTo), raiseTo);

        if (playing == null || videoFormats == null) {
            return;
        }

        // Another fix set the video's limit since (e.g. a lower frame rate for its drops): not raised over it
        if (mLineLimit == null || mLineLimit != mVideoFallback) {
            mRaiseTo = null;
            return;
        }

        int size = Math.max(playing.getWidth(), playing.getHeight());
        int toSize = Math.max(raiseTo.getWidth(), raiseTo.getHeight());

        // FIX (fork): lowered to a lower frame rate of its size (see lowerVideoFormat), e.g. 720p60 to 720p30: back to the one before too
        boolean isSlowerOfSize = size == toSize && playing.getFrameRate() > 0 && playing.getFrameRate() < raiseTo.getFrameRate() - 1;

        if (size >= toSize && !isSlowerOfSize) {
            mRaiseTo = null;
            return;
        }

        long keptUpKbps = FormatAttempts.getKeptUpKbps();
        int upSize = isSlowerOfSize ? toSize : findNextSizeUp(videoFormats, size, toSize);
        // FIX: the last step is to the very one it was lowered from, not the first of its size and codec (e.g. at a lower frame rate)
        int toIndex = upSize >= toSize ? videoFormats.indexOf(raiseTo) : -1;
        FormatItem up = toIndex >= 0 ? videoFormats.get(toIndex) : null;

        // FIX (fork): raised to what's asked for (see #applyLineCap), a preset, which isn't one of the video's formats
        if (up == null && upSize >= toSize) {
            up = findFasterOfSize(videoFormats, raiseTo, isSlowerOfSize ? playing : null);
        }

        if (up == null && upSize > 0 && !isSlowerOfSize) {
            up = findOfSize(videoFormats, upSize, raiseTo);
        }

        // What it ran at in this video when that's more than it says (see FormatAttempts#getShownKbps): PEXQ65WF #12-#14, a live
        // stream's 1080p60 declared at 2056 kbps had run 11.2 Mbps, was raised to on a line keeping up with 7.5 Mbps, and stalled at once
        int bitrate = up != null ? Math.max(getBitrate(up), FormatAttempts.getShownKbps(up) * 1_000) : -1;

        if (up == null || keptUpKbps <= 0 || bitrate <= 0 || bitrate / 1_000.0 * RAISE_MARGIN > keptUpKbps) {
            return;
        }

        long nowMs = SystemClock.elapsedRealtime();
        mRaisedAtMs = nowMs;
        mRaiseAfterMs = nowMs + RAISE_WAIT_MS;

        if (upSize >= toSize) {
            // The line keeps up with what the video was lowered from: the next videos start at what's asked for again
            clearLineCap("a raise to " + getQualityHeight(up) + "p");
            // Back where it was: the lowering's limit goes
            mVideoFallback = null;
            getPlayerData().setTempVideoFormat(null);
            mRaiseTo = null;
            mLineLimit = null;
        } else {
            // A limit, as the lowering's, kept through a reload of the video
            String spec = String.format(Locale.US, "%d,%d,%d,%s", up.getWidth(), up.getHeight(), 60, getCodecName(up));
            FormatItem limit = ExoFormatItem.fromVideoSpec(spec, false);

            if (limit != null) {
                getPlayerData().setTempVideoFormat(limit);
                mVideoFallback = limit;
                mLineLimit = limit;
                raiseLineCap(spec, limit);
            }
        }

        Log.d(TAG, "The line keeps up with %s kbps: raised to %s", keptUpKbps, up);
        FormatAttempts.onSelected(FormatAttempts.REASON_RAISED);
        PlayerCommands.onFormat(PlayerCommands.SOURCE_APP, FormatAttempts.REASON_RAISED, up, getPlayer().getPositionMs());
        getPlayer().setFormat(up);
    }

    /**
     * The formats without the ones upscaled by YouTube's servers, all of them when the one asked for is upscaled (see
     * TrackSelectorUtil#isUnwantedSr)
     */
    @Nullable
    private static List<FormatItem> withoutUnwantedSr(@Nullable List<FormatItem> videoFormats, FormatItem asked) {
        if (videoFormats == null) {
            return null;
        }

        Format askedFormat = asked.getTrack() != null ? asked.getTrack().format : null;
        List<FormatItem> result = new ArrayList<>();

        for (FormatItem format : videoFormats) {
            if (format.getTrack() == null || !TrackSelectorUtil.isUnwantedSr(askedFormat, format.getTrack().format)) {
                result.add(format);
            }
        }

        return result;
    }

    /**
     * The formats in the dynamic range of the one asked for, all of them when none is. FIX: an SDR video lowered for the line went back
     * up in HDR, which has the same codec name (see #getCodecName) and more bits, so it comes first.
     */
    @Nullable
    private static List<FormatItem> ofSameRange(@Nullable List<FormatItem> videoFormats, FormatItem asked) {
        if (videoFormats == null) {
            return null;
        }

        List<FormatItem> result = new ArrayList<>();

        for (FormatItem format : videoFormats) {
            if (isHdr(format) == isHdr(asked)) {
                result.add(format);
            }
        }

        return result.isEmpty() ? videoFormats : result;
    }

    private static boolean isHdr(FormatItem format) {
        return format.getTrack() != null && TrackSelectorUtil.isHdrFormat(format.getTrack().format);
    }

    /**
     * The smallest size (the longest side) of the formats above the one given and no bigger than the most, -1 for none
     */
    private static int findNextSizeUp(List<FormatItem> videoFormats, int size, int maxSize) {
        int result = -1;

        for (FormatItem format : videoFormats) {
            int formatSize = Math.max(format.getWidth(), format.getHeight());

            if (formatSize > size && formatSize <= maxSize && (result < 0 || formatSize < result)) {
                result = formatSize;
            }
        }

        return result;
    }

    /**
     * The user picked the video format playing in the player for this video (see #onVideoFormatPicked)
     */
    private boolean isFormatPickedForVideo() {
        Video video = getVideo();

        return video != null && video.videoId != null && video.videoId.equals(mFormatPickedVideoId);
    }

    /**
     * A frame-drop fix over the format the user picked in the player for this video (see #onVideoFormatPicked): once a video, told why;
     * the user's pick after it stays (action drops_for_pick). 0PH4WF62 #4, #6, #8: each a few seconds after the user's pick of AV1
     * 1080p60 at 2x, the pick lowered three times; 8GM3WZN2 #4, #5 twice.
     *
     * @return whether the fix goes ahead
     */
    private boolean allowDropsFixOverPick(PlayerFailure failure, @Nullable FormatItem playing) {
        Video video = getVideo();

        if (!isFormatPickedForVideo()) {
            return true;
        }

        if (video.videoId.equals(mDropsPickOverVideoId)) {
            failure.action("drops_for_pick");
            return false;
        }

        mDropsPickOverVideoId = video.videoId;
        Context context = getContext();

        if (context != null && playing != null && !isEmbedPlayer()) {
            float speed = getPlayer() != null ? getPlayer().getSpeed() : 1;
            String quality = getQualityHeight(playing) + "p" + Math.round(playing.getFrameRate())
                    + (speed > 1.01f ? " · " + Helpers.formatFloat(speed) + "x" : "");
            MessageHelpers.showLongMessage(context, context.getString(R.string.msg_drops_at_pick, quality));
        }

        return true;
    }

    /**
     * A network wait whose loads failed on their connection, or hang in it, while the names resolve: the video's server can't be reached,
     * and the network is up (the video's formats came). Told once a video, as `<why> (<host>)` (serverUnreachable): the user may know
     * their network, proxy or VPN blocks it. XJHG3WD3 #1-#3, DMSTNYZ2 #1: TLS handshakes to googlevideo servers hung, and the start
     * waited a minute saying nothing; CXDK96NY, KZT4NKF7, V621CS34, 6DB0YCMK, 1K5VE07T the same. Not when the network is down (a
     * name that doesn't resolve, "no network"). Addresses that were given and don't answer are the server's, though their lookup counts
     * as failing (see Connections.Lookup#FAILING): CYF8RXR1 waited six times in 3 min for servers its network blocked, 1VF7JFVM once,
     * and nothing was said. A server that answered HTTP 5xx is reached and fails: said as that, not as a network that blocks it.
     *
     * @param failure given what the user is told, null for none recorded for it (see checkLiveStart)
     */
    private void tellServerUnreachable(@Nullable PlayerFailure failure, Connections.Lookup lookup) {
        Video video = getVideo();
        Context context = getContext();

        if (video == null || context == null || isEmbedPlayer()
                || lookup == Connections.Lookup.FAILING && Connections.isNameUnresolved()) {
            return;
        }

        String serverFault = LoadErrors.describeLastServerFault(CONNECTION_ERROR_WINDOW_MS);

        if (serverFault != null) {
            addDetail(failure, "serverFault", serverFault);

            if (!Helpers.equals(video.videoId, mUnreachableToldVideoId)) {
                mUnreachableToldVideoId = video.videoId;
                MessageHelpers.showLongMessage(context, context.getString(R.string.msg_video_server_fails, serverFault));
            }

            return;
        }

        String reason = LoadErrors.describeLastConnectionError(CONNECTION_ERROR_WINDOW_MS);

        if (reason == null) {
            reason = Connections.describeStuckConnect(STUCK_CONNECTION_MS);
        }

        if (reason == null || reason.startsWith(ConnectionErrors.NO_ADDRESS) || reason.startsWith(ConnectionErrors.DISCONNECTED)) {
            return;
        }

        addDetail(failure, "serverUnreachable", reason);
        // YouTube's API failing on its connection too (see NextRequests#describeConnectionFailureWithin): the whole connection is down,
        // not the video's server. XDTX0R74 #1-#9: every /next to www.youtube.com timed out through a 15-minute outage, and the user was
        // told only the video server's host, and that YouTube answers. Told once more when it comes after the video server's message.
        String apiFailure = NextRequests.describeConnectionFailureWithin(API_FAILURE_WINDOW_MS);

        if (apiFailure != null) {
            addDetail(failure, "apiUnreachable", apiFailure);

            if (!Helpers.equals(video.videoId, mInternetDownToldVideoId)) {
                mInternetDownToldVideoId = video.videoId;
                mUnreachableToldVideoId = video.videoId;
                MessageHelpers.showLongMessage(context, context.getString(R.string.msg_internet_unreachable, reason + ", " + apiFailure));
            }

            return;
        }

        // None of the video servers tried is reached, on two of their networks or more, while YouTube itself answers: said at the second
        // wait of the video, or the first of the next one. G031RDHM #3-#7, 1PN0ZWJH, 8NGGD16X, 1VF7JFVM, CYF8RXR1, DQ2EXGR6: a network in
        // Russia let no connection to googlevideo.com through for two hours, and the user sent four reports in 35 min, told one server's
        // name each time.
        int networks = LoadErrors.countNetworksUnreachableWithin(NETWORKS_BLOCKED_WINDOW_MS);
        long nowMs = SystemClock.elapsedRealtime();
        boolean isToldLately = mNetworksBlockedToldMs >= 0 && nowMs - mNetworksBlockedToldMs < NETWORKS_BLOCKED_WINDOW_MS;
        boolean isServerTold = Helpers.equals(video.videoId, mUnreachableToldVideoId);

        if (networks >= 2) {
            addDetail(failure, "networksUnreachable", networks);

            if ((isServerTold || isToldLately) && !Helpers.equals(video.videoId, mNetworksBlockedToldVideoId)) {
                mNetworksBlockedToldVideoId = video.videoId;
                mNetworksBlockedToldMs = nowMs;
                mUnreachableToldVideoId = video.videoId;
                MessageHelpers.showLongMessage(context, context.getString(R.string.msg_video_servers_blocked, reason));
                return;
            }
        }

        if (isServerTold) {
            return;
        }

        mUnreachableToldVideoId = video.videoId;
        MessageHelpers.showLongMessage(context, context.getString(R.string.msg_server_unreachable, reason));
    }

    private static void addDetail(@Nullable PlayerFailure failure, String name, Object value) {
        if (failure != null) {
            failure.detail(name, value);
        }
    }

    /**
     * The format the user picked in the player loads slower than it plays (see runLongBufferingAction): told once a video, with the
     * line's speed and what the format needs
     */
    private void tellTooSlowForPick() {
        Video video = getVideo();
        Context context = getContext();

        noteLineStall(getPlayer() != null ? getPlayer().getVideoFormat() : null);

        if (video == null || context == null || isEmbedPlayer() || Helpers.equals(video.videoId, mTooSlowToldVideoId)) {
            return;
        }

        mTooSlowToldVideoId = video.videoId;
        MessageHelpers.showLongMessage(context, context.getString(R.string.msg_too_slow_for_format, getKeptUpSpeed()));
    }

    /**
     * The video stalls on a line too slow for the user's minimum, and only sizes below it are lower: told why the first time, and from
     * the MINIMUM_STALLS-th on it plays below the minimum, for this video only, and that's told. The minimum keeps a moment's crawl from
     * lowering a video for good, it isn't worth a video that doesn't play: MVA33YD6, a 1080 minimum on a line of 0.3-1.6 Mbps, stood
     * still for 3 of 10 minutes over nine reloads at 1080p, and played 13m46s with no stall once the user had picked 720p by hand.
     *
     * @return the format lowered to, for the caller to apply as any lowering's; null for none, told
     */
    @Nullable
    private FormatItem onTooSlowForMinimum(PlayerFailure failure) {
        failure.action("too_slow_for_minimum");
        Video video = getVideo();

        if (video == null) {
            return null;
        }

        if (!Helpers.equals(video.videoId, mMinimumStallVideoId)) {
            mMinimumStallVideoId = video.videoId;
            mMinimumStalls = 0;
        }

        mMinimumStalls++;
        noteLineStall(getPlayer() != null ? getPlayer().getVideoFormat() : null);

        if (mMinimumStalls >= MINIMUM_STALLS) {
            // The least a lowering goes to from now on (see #getMinLoweredHeight)
            mBelowMinimumVideoId = video.videoId;
            String speed = getKeptUpSpeed();
            FormatItem lower = lowerVideoFormatToThroughput();

            if (lower != null) {
                failure.action("lower_below_minimum");
                Context context = getContext();

                if (context != null && !isEmbedPlayer()) {
                    MessageHelpers.showLongMessage(context, context.getString(R.string.msg_playing_below_minimum, speed,
                            getPlayerData().getMinVideoHeight() + "p", getQualityHeight(lower) + "p"));
                }

                return lower;
            }
        }

        tellTooSlowForMinimum();

        return null;
    }

    /**
     * A stall on a line too slow for the format, with nothing lower to play: left to its loads while they fill the buffer, a reload
     * throws away what they brought. MVA33YD6: eight stalls' reloads dropped 2.5-4.8 s of the 5.0 s the player waits for, and took
     * 4.8-19.5 s to a picture. Checked again a stall later (see BufferingDetector#HOPELESS_STALL_MS), and reloaded once less than
     * KEPT_LOADING_MIN_MS came since. Not when the line proved faster than the load: its server's crawl, left by the reload.
     * <p>
     * What the video's loads in flight have read counts too: an init's answer brings the first segment, buffered only once it's whole.
     * 4AZ9TAGF #3: 556 KB of a 1.1 MB segment had come at 0.5 Mbps, nothing was buffered, and the reload took 15.8 s to load it again.
     *
     * @return whether it's left to them: nothing more to do for the stall
     */
    private boolean keepLoading(PlayerFailure failure) {
        Video video = getVideo();

        if (video == null || getPlayer() == null || FormatAttempts.isLoadStopped() || FormatAttempts.isCrawlBeatenByLine()
                || FormatAttempts.isCrawlBeatenByProvenLine()) {
            return false;
        }

        long positionMs = getPlayer().getPositionMs();
        long bufferedMs = Math.max(0, getPlayer().getBufferedPositionMs() - positionMs);
        boolean isSameStall = Helpers.equals(video.videoId, mKeptLoadingVideoId)
                && Math.abs(positionMs - mKeptLoadingPositionMs) < KEPT_LOADING_MIN_MS;

        long readMs = FormatAttempts.getPlayedMsOf(LoadsInFlight.getReadBytes(Connections.TRACK_VIDEO));
        // Less than then: another request's, all of it since
        long keptReadMs = isSameStall && readMs >= mKeptLoadingReadMs ? mKeptLoadingReadMs : 0;

        if (bufferedMs - (isSameStall ? mKeptLoadingBufferedMs : 0) < KEPT_LOADING_MIN_MS && readMs - keptReadMs < KEPT_LOADING_MIN_MS) {
            return false;
        }

        mKeptLoadingVideoId = video.videoId;
        mKeptLoadingPositionMs = positionMs;
        mKeptLoadingBufferedMs = bufferedMs;
        mKeptLoadingReadMs = readMs;
        failure.action("keep_loading");
        // Reset before this (see BufferingDetector#onLongBuffering)
        mBufferingDetector.onStartBuffering();

        return true;
    }

    /**
     * A start whose loads receive, only slowly (see LoadsInFlight#isReceiving): left to them SLOW_LOAD_WAITS times in a row, then
     * reloaded, with the client it has
     *
     * @return whether it's left to them: nothing more to do for the stall
     */
    private boolean waitForSlowLoad(PlayerFailure failure) {
        String videoId = getVideo() != null ? getVideo().videoId : null;

        if (!Helpers.equals(videoId, mSlowLoadVideoId)) {
            mSlowLoadVideoId = videoId;
            mSlowLoadWaits = 0;
        }

        if (mSlowLoadWaits >= SLOW_LOAD_WAITS) {
            mSlowLoadWaits = 0;
            failure.action("slow_load_reload");
            return false;
        }

        mSlowLoadWaits++;
        failure.action("slow_load_wait");
        // Reset before this (see BufferingDetector#onLongBuffering)
        mBufferingDetector.onStartBuffering();

        return true;
    }

    /**
     * Too slow for the user's minimum resolution (see runLongBufferingAction): told once a video, as a format picked is (see
     * tellTooSlowForPick), with the minimum and where it's set
     */
    private void tellTooSlowForMinimum() {
        Video video = getVideo();
        Context context = getContext();

        if (video == null || context == null || isEmbedPlayer() || Helpers.equals(video.videoId, mTooSlowToldVideoId)) {
            return;
        }

        mTooSlowToldVideoId = video.videoId;
        MessageHelpers.showLongMessage(context, context.getString(R.string.msg_too_slow_for_minimum, getKeptUpSpeed(),
                getPlayerData().getMinVideoHeight() + "p"));
    }

    /**
     * The bitrate the connection keeps up with, e.g. "1.2 Mbps"; "?" when not known
     */
    private static String getKeptUpSpeed() {
        long keptUpKbps = FormatAttempts.getKeptUpKbps();

        return keptUpKbps > 0 ? formatMbps(keptUpKbps) : "?";
    }

    private static String formatMbps(long kbps) {
        return String.format(Locale.US, "%.1f Mbps", kbps / 1000f);
    }

    /**
     * Another video opens after a stall switched the run's client as one that hangs at start, with no client to pick for that video
     * alone (see runLongBufferingAction): the switch was that video's, the order's first client again. V5MZD2W1 #10 and VFTA5QQT #1:
     * one video's stall moved the run to TV_SAMSUNG for 27 starts over 6 hours, and 23 starts overnight.
     */
    private void restoreStallClientSwitch(@Nullable Video item) {
        if (mStallSwitchVideoId == null || item == null || mStallSwitchVideoId.equals(item.videoId)) {
            return;
        }

        mStallSwitchVideoId = null;
        Log.d(TAG, "Another video after a stall's client switch: the order's first client again");
        YouTubeServiceManager.instance().resetClient();
    }

    /**
     * The start hangs on a first segment that never came while the other track's did (see VideoStarts#isOneTrackStuck), the first
     * time for this video
     */
    private boolean isFirstStuckLoad() {
        Video video = getVideo();

        if (video == null || Helpers.equals(video.videoId, mStuckLoadVideoId) || !VideoStarts.isOneTrackStuck()) {
            return false;
        }

        mStuckLoadVideoId = video.videoId;

        return true;
    }

    /**
     * The start's track whose request hangs asks again alone, of another server, and what the other track loaded stays (see
     * RestartableDataSource): once a video, before the video's reload (see #isFirstStuckLoad), which comes HUNG_START_MS later if the track
     * hangs on.
     *
     * @return whether it was asked again: nothing more to do for the stall
     */
    private boolean restartStuckLoad(PlayerFailure failure) {
        Video video = getVideo();
        Boolean isVideoStuck = VideoStarts.isVideoStuck();

        if (video == null || isVideoStuck == null || Helpers.equals(video.videoId, mRestartedLoadVideoId)
                || !RestartableDataSource.restart(isVideoStuck)) {
            return false;
        }

        mRestartedLoadVideoId = video.videoId;
        mStuckLoadVideoId = null; // its reload is still to come, should this not help
        failure.action("restart_stuck_load:" + (isVideoStuck ? "video" : "audio"));
        // Reset before this (see BufferingDetector#onLongBuffering)
        mBufferingDetector.onStartBuffering();

        return true;
    }

    /**
     * The connection to the server broke, or the response it sent did, not its answer (e.g. a read timeout, not a 403): another
     * client would stream from the same servers. Up to MAX_NETWORK_ERROR_RELOADS reloads a video, then the client is switched.
     */
    private boolean applyNetworkErrorReload(Throwable error, PlayerFailure failure) {
        return applyNetworkErrorReload(error, failure, false);
    }

    /**
     * @param isHostFailure the request couldn't connect to its server, or its connection failed (see applyEngineErrorAction), not a
     *                      response that broke on the way. Such a start that never played is reloaded once at most, and not at all when
     *                      the stream had moved to another of its servers within the player already (the failure's hostNumber is 2 or
     *                      more): the reload asks the same servers the same way. Of the Russian Shield's 21 network reloads of starts
     *                      that never played (65HFXBQ0 to 89M8PDMQ), the two that helped were the first for the video, after its
     *                      first server failed (P04T4DPF #1, 3ZDR703B #1: the reload began on the second, and played); the 11 after a
     *                      failure on the stream's second server, and every second and third one, repeated the same resets 4-15 s
     *                      each before the client that played was picked (Q8RKTFP7 #6-#11: three reloads a video, five videos).
     */
    private boolean applyNetworkErrorReload(Throwable error, PlayerFailure failure, boolean isHostFailure) {
        Video video = getVideo();

        if (video == null || !(isConnectionError(error) || isBrokenResponse(error))) {
            return false;
        }

        long nowMs = SystemClock.elapsedRealtime();
        mConnectionErrorVideoId = video.videoId;
        mConnectionErrorMs = nowMs;

        if (!Helpers.equals(video.videoId, mNetworkErrorVideoId) || nowMs - mNetworkErrorReloadMs > NETWORK_RELOAD_WINDOW_MS) {
            mNetworkErrorVideoId = video.videoId;
            mNetworkErrorReloads = 0;
        }

        if (isHostFailure && !mBufferingDetector.isPlayable()
                && (mNetworkErrorReloads >= 1 || FormatAttempts.getHostNumber(getFailedHost(error)) >= 2)) {
            return false;
        }

        if (++mNetworkErrorReloads > MAX_NETWORK_ERROR_RELOADS) {
            return false;
        }

        mNetworkErrorReloadMs = nowMs;
        failure.action("network_reload " + mNetworkErrorReloads + "/" + MAX_NETWORK_ERROR_RELOADS);

        if (isBrokenResponse(error)) {
            // 15 of the 16 broken SABR responses whose commands were known came 52-786 ms after a seek, OkHttp's too (see
            // PlayerCommands#getMsSinceSeek): said with each, not read from the commands
            long msSinceSeek = PlayerCommands.getMsSinceSeek();
            failure.detail("msSinceSeek", msSinceSeek >= 0 ? msSinceSeek : null);
            applyOkHttpFallback(video, failure);

            // The SABR session it broke in isn't played on: the reload fetches the formats again, a new session. N2AZGES8 #1-#2: the
            // reload after an UnknownPartError reused the 3m37s-old formats, loaded video 209 s behind the position with two
            // EOFExceptions, and never played till the stall's client switch 21 s later.
            if (PlayerFailure.PROTOCOL_SABR.equals(mVideoLoaderController.getFormatProtocol())) {
                failure.action("refetch_formats");
                YouTubeServiceManager.instance().invalidateFormatCache();
            }
        } else if (isHostFailure && isLiveStream() && PlayerFailure.PROTOCOL_HLS.equals(mVideoLoaderController.getFormatProtocol())) {
            // The same playlists name the same server (see applyLiveServerWait): 2359PG8E #17, reloaded onto the one that had hung
            failure.action("refetch_formats");
            YouTubeServiceManager.instance().invalidateFormatCache();
        }

        return true;
    }

    /**
     * The video waits for the network now (a stall's or a failure's network wait, see waitForNetwork), and its connection failed again
     * before it played: the outage's, not its client's. It waits again rather than move to another client, as a stall's client switch
     * made in an outage is undone (QYZPW0FN, see undoStallClientSwitch). BWA1P6Z1 #21: 8 minutes into an outage, after 18 network waits
     * of the video, its connection's failure moved it to TV_DOWNGRADED, a second before www.youtube.com stopped resolving.
     * Within OUTAGE_WAIT_MS of the wait's last ask only, which its own waits don't renew: a wait on a network that never changes (e.g. a
     * proxy refusing one client's servers) ends in no return, and the video would wait on that client for good, never moved.
     *
     * @return whether it waits: nothing more to do for the failure
     */
    private boolean applyOutageWait(PlayerFailure failure) {
        Video video = getVideo();

        if (video == null || video.videoId == null || !mIsNetworkWaiting || !video.videoId.equals(mNetworkWaitVideoId)
                || SystemClock.elapsedRealtime() - mNetworkWaitAtMs > OUTAGE_WAIT_MS) {
            return false;
        }

        // Waiting already (see waitForNetwork), not asked again
        failure.action("network_wait");
        tellServerUnreachable(failure, Connections.getLookup());
        reloadLater(failure, mStallRetries.next(video.videoId));

        return true;
    }

    /**
     * The video was moved to MAX_CONNECTION_PICKS clients for its connection failing, and failed on each before it played: the clients
     * stream from the same servers, and the ones left would fail the same way. It waits for the network where it is, each wait longer,
     * as a start that hangs on its connection does (see runLongBufferingAction), and the user is told why, once. Q8RKTFP7 #16-#24:
     * eight clients in 75 s on a network that reset every host, WEB's poToken and two walls among them, and it gave up on its 11th;
     * 89M8PDMQ: the same video played 78 s later, once its servers were others.
     *
     * @return whether it waits: nothing more to do for the failure
     */
    private boolean applyConnectionLapEnd(PlayerFailure failure) {
        Video video = getVideo();

        if (video == null || video.videoId == null) {
            return false;
        }

        // Another video, or this one played since: a lap of its own
        if (!video.videoId.equals(mConnectionPickVideoId) || mBufferingDetector.isPlayable()) {
            mConnectionPickVideoId = video.videoId;
            mConnectionPicks = 0;
        }

        if (++mConnectionPicks <= MAX_CONNECTION_PICKS) {
            return false;
        }

        failure.action("network_wait");
        undoStallClientSwitch(failure);
        waitForNetwork();

        if (!video.videoId.equals(mUnreachableToldVideoId) && !isEmbedPlayer()) {
            mUnreachableToldVideoId = video.videoId;
            MessageHelpers.showLongMessage(getContext(), R.string.msg_servers_unreachable);
        }

        reloadLater(failure, mStallRetries.next(video.videoId));

        return true;
    }

    /**
     * The player's request failed on its connection while the device has no network, or the request says it has none (Cronet's
     * ERR_INTERNET_DISCONNECTED, see ConnectionErrors#DISCONNECTED): no engine or client is to blame, and the engine switches of
     * applyEngineErrorAction are saved in the settings. 3TKGJY3Z #3-#5: a Wi-Fi drop of about 30 s, no network in each failure's state;
     * Cronet's ERR_INTERNET_DISCONNECTED set the default engine, the default's name that didn't resolve switched it to OkHttp, and the
     * user's Cronet was gone for good. Waited out instead, as a fetch that can't connect is (see loadFormatInfo), each wait longer
     * till it plays. A connection that fails with the network up is fixed as before.
     */
    private boolean applyNetworkDownWait(Throwable error, PlayerFailure failure) {
        Video video = getVideo();

        if (video == null || !LoadErrors.isConnectionError(error)
                || (hasActiveNetwork() && !ConnectionErrors.DISCONNECTED.equals(ConnectionErrors.describe(error)))) {
            return false;
        }

        failure.action("network_wait");
        undoStallClientSwitch(failure);
        waitForNetwork();
        reloadLater(failure, getNetworkWaitMs(mStallRetries, video.videoId));

        return true;
    }

    /**
     * Its server's name didn't resolve, nor another server's of the video's loads lately (see LoadErrors#countHostsFailedWithin): the
     * network's DNS, not the client's, whose streams are on servers of the same domain, and whose fetch asks www.youtube.com. Waited for,
     * as a network that's down (see applyNetworkDownWait), not moved to the next client. YBVDMEDF #4: r2---sn-q4fl6nds didn't resolve for
     * 30 s, then the reload's fallback host didn't either, and the video was moved to VISIONOS, whose /player didn't resolve
     * www.youtube.com (#5-#13); it stayed there once the network came back. A refusal is fixed as before (N3DNK9GZ #2: TV's hosts refused
     * Cronet in 4-24 ms, and VISIONOS's answered).
     */
    private boolean applyNoAddressWait(Throwable error, PlayerFailure failure) {
        Video video = getVideo();

        if (video == null || !ConnectionErrors.NO_ADDRESS.equals(ConnectionErrors.describe(error))) {
            return false;
        }

        int hosts = LoadErrors.countHostsFailedWithin(ConnectionErrors.NO_ADDRESS, NO_ADDRESS_WINDOW_MS);

        if (hosts < 2) {
            return false;
        }

        failure.detail("noAddressHosts", hosts);
        failure.action("network_wait");
        undoStallClientSwitch(failure);
        waitForNetwork();
        reloadLater(failure, getNetworkWaitMs(mStallRetries, video.videoId));

        return true;
    }

    /**
     * The wait before a network wait's reload (see waitForNetwork), the next of the retries': with no network at all, MAX_RETRY_MS at
     * least, the reload running as soon as one comes back (see onNetworkReturned). A reload at once meets no network the same way within
     * seconds, and records its failure again: PEXQ65WF #1/#2, #3/#4, #5/#6, the internet gone three nights running, each time a second
     * engine_error 3 s after the first ("no network" ×8), its reload_video_2s the same.
     */
    private long getNetworkWaitMs(RetryBackoff retries, @Nullable String videoId) {
        long delayMs = retries.next(videoId);

        return hasActiveNetwork() ? delayMs : Math.max(delayMs, MAX_RETRY_MS);
    }

    /**
     * The reload asked for after a network wait runs as soon as a network comes back (see NetworkReturn), not when its wait ends.
     * FBHSKBXY #2-#11: a 6 min Wi-Fi outage, 10 reloads ~33 s apart, and it played again up to 30 s after the network came back.
     */
    private void waitForNetwork() {
        Context context = getContext();
        // Its video waited for the network, till it plays (see runLongBufferingAction's outage_end_reload)
        Video video = getVideo();
        mNetworkWaitVideoId = video != null ? video.videoId : null;
        mNetworkWaitAtMs = SystemClock.elapsedRealtime();

        reloadOnNetworkChange();
    }

    /**
     * How long ago the video's loads last failed on their connection (see #applyNetworkErrorReload): -1 when longer than
     * NETWORK_TROUBLE_MS, never, or another video's
     */
    private long getNetworkErrorAgoMs() {
        Video video = getVideo();

        if (video == null || mConnectionErrorMs <= 0 || !Helpers.equals(video.videoId, mConnectionErrorVideoId)) {
            return -1;
        }

        long agoMs = SystemClock.elapsedRealtime() - mConnectionErrorMs;

        return agoMs <= NETWORK_TROUBLE_MS ? agoMs : -1;
    }

    private void stopNetworkWait() {
        if (!mIsNetworkWaiting) {
            return;
        }

        mIsNetworkWaiting = false;
        NetworkReturn.removeListener(mNetworkReturnListener);
    }

    /**
     * A network came back during a network wait: its reload, if it's still to come, runs now. Not while the app can't use it, and
     * NETWORK_RETURN_GAP_MS after the last such reload at the soonest: each of a network's that comes and goes, or only seems to come
     * back, fails and waits again (TMGWMHG0 #1-#46: 40-53 reloads a second for hours, see NetworkReturn).
     */
    @VisibleForTesting
    void onNetworkReturned() {
        if (!mIsNetworkWaiting || !hasActiveNetwork()) {
            return;
        }

        stopNetworkWait();
        long nowMs = SystemClock.elapsedRealtime();
        long delayMs = mNetworkReturnedMs >= 0 ? Math.max(0, mNetworkReturnedMs + NETWORK_RETURN_GAP_MS - nowMs) : 0;

        if (delayMs > 0 ? mVideoLoaderController.runPendingReloadIn(delayMs) : mVideoLoaderController.runPendingReloadNow()) {
            mNetworkReturnedMs = nowMs + delayMs;
            Log.d(TAG, "The network came back: reloading in %s ms", delayMs);
        }
    }

    /**
     * The device has a network, validated or not (a network that never validates, its check blocked, still plays): true when it can't
     * be told. Not the system's: a test's.
     */
    boolean hasActiveNetwork() {
        Context context = getContext();
        ConnectivityManager manager = context != null ? (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE) : null;

        if (manager == null) {
            return true;
        }

        try {
            Network network = manager.getActiveNetwork();

            return network != null && manager.getNetworkCapabilities(network) != null;
        } catch (RuntimeException e) { // e.g. a SecurityException of a vendor's build: unknown, as before
            return true;
        }
    }

    /**
     * A SABR response read out of step happened with Cronet or the default engine 20 times in 628 plays, and with OkHttp none in 679
     * (2026-11-19's submissions: FVNAAYZD, RF6HBNNH, F8DMFX2M, 84ENEA2S, 2Q5RK79E, DMQEWB9B), so the video's reload read with OkHttp.
     * OkHttp did it too: Z6R2NPPX #2-#4 (32.70.5, 32.71.3, okhttp_no_ipv6), 0.2-0.3 s after a seek each, as 15 of those 16 whose
     * commands were known. Their cause was a load a seek cancelled reading on into the next response, whatever the engine, fixed in
     * 32.80.1 (see SabrExtractorInput). From 32.80.1 on, the 18 submissions of 2026-11-25 had none in about 200 SABR starts on Cronet
     * and 230 on OkHttp. Kept for the one in 16 that came with no seek, till more of them say whether any is left on another engine:
     * it does nothing till one is, for one video, and a response broken again on OkHttp says it isn't the engine's (its failure has the
     * engine in use). For this video only, the engine saved in the settings is the user's (see NetworkEngineFallback). The reload builds
     * the player's connections anew (see ExoMediaSourceFactory#releaseIfEngineChanged).
     */
    private void applyOkHttpFallback(Video video, PlayerFailure failure) {
        if (getPlayerTweaksData().isNetworkErrorFixingDisabled()) {
            return;
        }

        String engine = null;

        try {
            engine = Utils.getEffectiveNetworkEngine(getContext());
        } catch (RuntimeException e) {
            // Cronet couldn't be checked: it's not OkHttp that's in use
        }

        if (Helpers.equalsAny(engine, Utils.NETWORK_ENGINE_OKHTTP, Utils.NETWORK_ENGINE_OKHTTP_NO_IPV6)) {
            return;
        }

        failure.action("engine_okhttp_for_video");
        NetworkEngineFallback.useOkHttpFor(video.videoId);
        PlayerCommands.onEngineFix(Utils.NETWORK_ENGINE_OKHTTP, getPositionMs());
    }

    /**
     * The response read had bytes its format doesn't start with, broken on the way or read out of step, not the client's formats: a
     * SABR one no part starts with (see SabrStream#nextKnownUMPPart), a part whose size can't be skipped or whose payload isn't its
     * protobuf (DMQEWB9B #1, FVNAAYZD #13 and #15: these were the client's switch), or a segment the extractor can't parse once the
     * video played (CX17FXZW #13: "Skipping atom with length > 2147483647" in a DASH segment, right after a 17.7 s stall at 706 kbps).
     * One that fails the same way each time is the client's after MAX_NETWORK_ERROR_RELOADS. A response that ends inside a sample too
     * (see #isEndedInSample).
     */
    private static boolean isBrokenResponse(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof BrokenResponseError || cause instanceof ParserException) {
                return true;
            }
        }

        return isEndedInSample(error);
    }

    /**
     * The response read ended inside a sample: an EOFException of the extractor, not of the connection (an HttpDataSourceException's is,
     * see #isConnectionError). A82ZMX0Z #1: a SABR audio chunk whose media parts ended before its trun's sample did (SabrExtractorInput's
     * END_OF_INPUT), tried 8 times in 41 s, then fatal. It went to switchNextClient, which stayed on TV and made its poToken again: 5.0 s
     * of a 10.25 s reload, with the protection OK. The reload's new session played on: reloaded as a broken response, with the poToken
     * kept (see applyNetworkErrorReload).
     */
    private static boolean isEndedInSample(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof HttpDataSourceException) {
                return false;
            }

            if (cause instanceof EOFException) {
                return true;
            }

            if (cause.getCause() == cause) {
                break;
            }
        }

        return false;
    }

    /**
     * The data source failed on the connection: an I/O error under it. An answer of the server (a response code, a content type)
     * has none. SABR wraps it in an IllegalStateException (see UMPDecoder).
     */
    private static boolean isConnectionError(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof HttpDataSourceException) {
                return cause.getCause() instanceof IOException;
            }
        }

        return false;
    }

    /**
     * The stream's server failed its segments (HTTP 5xx, e.g. 503): the next client for this video only, as a SABR refusal's (see
     * applySabrProtocolErrorAction), remembered once it plays there. The other videos keep the order's first client. A switch of the
     * client for all of them kept the run on the client it ended on (97MSK8B6 #2, #4, #7: TV_SAMSUNG's, VISIONOS's and
     * TV_DOWNGRADED's DASH answered 503, and every video after them played on WEB, each start waiting 4–4.8 s for its server's
     * backoff, where TV's SABR waited none in 1,488 starts).
     *
     * @return whether a client was picked, false for none to pick (e.g. the order has one client)
     */
    private boolean applyServerErrorClientPick(Throwable error, PlayerFailure failure) {
        if (getVideo() == null || !isServerError(error)) {
            return false;
        }

        String picked = mVideoLoaderController.pickNextClientForVideo();

        if (picked == null) {
            return false;
        }

        failure.action("client_for_video:" + picked);

        return true;
    }

    /**
     * The client's server failed the video (HTTP 5xx) for the second time, and it hasn't played since: every client was asked (see
     * applyServerErrorClientPick), or there's no other one. The next one is still asked, one of them may play first, after a wait (see
     * waitForServer). On the emulator, 2026-12-30: with every server of a live stream's DASH and SABR answering 503, the next client was
     * asked every 5 s for as long as they did, behind a black screen.
     *
     * @return whether it waits: nothing more to do for the failure
     */
    private boolean applyServerErrorWait(Throwable error, PlayerFailure failure) {
        Video video = getVideo();
        String client = mVideoLoaderController.getFormatClient();

        if (video == null || video.videoId == null || client == null || !isServerError(error)) {
            return false;
        }

        long nowMs = SystemClock.elapsedRealtime();

        if (!video.videoId.equals(mFaultedClientsVideoId) || nowMs - mFaultedClientMs > SERVER_FAULT_MS) {
            mFaultedClients.clear();
        }

        mFaultedClientsVideoId = video.videoId;
        mFaultedClientMs = nowMs;

        if (mFaultedClients.add(client)) {
            return false;
        }

        applyServerErrorClientPick(error, failure);
        waitForServer(video.videoId, failure);

        return true;
    }

    /**
     * A live HLS stream's server failed its segments (HTTP 5xx): its playlists are asked for again first, on the same client. They name
     * the server, and a segment's URL is refused on any other (see GoogleVideoHosts#toFallbackUrl). 2359PG8E: six clients were asked for
     * 11 min, each sent to one server that failed, and what played was a client's playlist asked for again, which named another.<br/>
     * Failed again, the client is changed (see applyServerErrorClientPick). And once the next one's fails on the same server too: every
     * client's media is on that server, the internet provider's cache say, and the next one's would be. It waits for it (see
     * waitForServer). D44FYG3D: TV, TV_DOWNGRADED, WEB and TV_SAMSUNG asked one after another for one stream,
     * each sent to the same server, which hung or answered 503, 10-20 s of probes with each. HLS only: a client's DASH was refused so
     * where another's SABR played (97MSK8B6 #2, #4, #7).
     *
     * @return whether it's reloaded or waits: nothing more to do for the failure
     */
    private boolean applyLiveServerWait(Throwable error, PlayerFailure failure) {
        Video video = getVideo();

        if (video == null || video.videoId == null || !isLiveStream() || !isServerError(error)
                || !PlayerFailure.PROTOCOL_HLS.equals(mVideoLoaderController.getFormatProtocol())) {
            return false;
        }

        String host = getFailedHost(error);
        long nowMs = SystemClock.elapsedRealtime();
        boolean isRefetched = video.videoId.equals(mServerFaultVideoId) && nowMs - mServerFaultMs <= SERVER_FAULT_MS;
        mServerFaultVideoId = video.videoId;
        mServerFaultMs = nowMs;

        if (!isRefetched) {
            mServerFaultHost = null;
            failure.action("refetch_formats").action("reload_video");
            YouTubeServiceManager.instance().invalidateFormatCache();
            mVideoLoaderController.reloadVideo(failure.getKind());

            return true;
        }

        boolean isSameServer = host != null && host.equals(mServerFaultHost);
        mServerFaultHost = host;

        if (!isSameServer) {
            return false;
        }

        failure.detail("sameServerAsClientBefore", true);
        waitForServer(video.videoId, failure);

        return true;
    }

    /**
     * The video's server fails it, whatever client it's asked of: it's reloaded after a wait, as for a network (see waitForNetwork), each
     * longer than the one before, with the user told which server and why.
     */
    private void waitForServer(String videoId, PlayerFailure failure) {
        failure.action("network_wait");
        undoStallClientSwitch(failure);
        waitForNetwork();
        tellServerUnreachable(failure, Connections.getLookup());
        reloadLater(failure, getNetworkWaitMs(mStallRetries, videoId));
    }

    /**
     * The stream refused a video that never played (a 403): the next client for this video only. The next client for all of them, as
     * before, once the client refused another video before this one with no video played on it between (its n param, say, wrong for
     * every video), the video was moved MAX_FORBIDDEN_PICKS times, or there's no client to move it to. 35D4G55J #2: one 403 of TV's
     * SABR on a fallback host moved every video after it to TV_SAMSUNG, then VISIONOS, whose DASH refused 9 more (#3-#14), their starts
     * 3.2-10.6 s where TV's were 2.6-3.7 s.<br/>
     * Whenever the refusal before was: only one in the last 10 min counted, and a client that refused every video it was given stayed
     * the run's while the videos came farther apart. KWBGDHPX #86-#98, #123-#127: TV_SAMSUNG's DASH refused five videos in 4 h, three
     * of them 70 min apart, each moved alone after 3.3 s, and the run left it only at two within 6 min (#99-#101, #128-#130). A video
     * that plays on the client ends its row (see onPlay). Not a client the video was moved to by a fix (see
     * VideoLoaderController#isMovedForVideo): the run's client didn't refuse it, and stays; the video moves on.
     *
     * @return whether a client was picked for the video
     */
    private boolean applyForbiddenClientPick(PlayerFailure failure) {
        Video video = getVideo();
        String client = mVideoLoaderController.getFormatClient();

        if (video == null || video.videoId == null || client == null) {
            return false;
        }

        boolean isSameVideo = video.videoId.equals(mForbiddenVideoId);
        String refusedBefore = mRefusedNeverPlayed.put(client, video.videoId);
        boolean isOtherVideoRefused = refusedBefore != null && !refusedBefore.equals(video.videoId)
                && !mVideoLoaderController.isMovedForVideo();
        mForbiddenPicks = isSameVideo ? mForbiddenPicks + 1 : 1;
        mForbiddenVideoId = video.videoId;

        if (isOtherVideoRefused) {
            // Why the run's client moves: the video it refused before this one
            failure.detail("clientRefusedBefore", refusedBefore);
        }

        if (isOtherVideoRefused || mForbiddenPicks > MAX_FORBIDDEN_PICKS) {
            return false;
        }

        String picked = mVideoLoaderController.pickNextClientForVideo();

        if (picked == null) {
            return false;
        }

        failure.action("client_for_video:" + picked);

        return true;
    }

    /**
     * The clients whose stream refused a video before it played, with none played on them since: the formats they gave for the next one
     * before it opens aren't used (see VideoLoaderController#loadFormatInfo)
     */
    Collection<String> getRefusingClients() {
        return mRefusedNeverPlayed.keySet();
    }

    /**
     * The video was moved to MAX_FORBIDDEN_PICKS clients (see applyForbiddenClientPick), and the stream refused it on each: it's the
     * video's (its region, a block), not any client's. Nothing more is reloaded, the run's client stays, and the user is told why, as at
     * the attestation wall (see stopAtAttestationWall). VKTHSY1C #1-#32: 403 on 9 clients, SABR's and DASH's; after the per-video picks
     * the run's client was switched 12 times in 50 s, and left wherever the cycle stopped. Played or opened again, it has another lap.
     *
     * @param reason the error as the user's told it, its host with it (see ErrorMessages#describe)
     */
    private void stopRefusedVideo(@Nullable String reason, PlayerFailure failure) {
        failure.action("forbidden_stop");
        mForbiddenPicks = 0;
        mForbiddenVideoId = null;
        // The video's, not its clients': their refusals of it say nothing of the next video's (see applyForbiddenClientPick)
        Video refused = getVideo();

        for (Iterator<String> it = mRefusedNeverPlayed.values().iterator(); refused != null && it.hasNext(); ) {
            if (it.next().equals(refused.videoId)) {
                it.remove();
            }
        }

        Context context = getContext();

        if (context == null) {
            return;
        }

        String message = context.getString(R.string.msg_refused_on_every_client, reason != null ? reason : "HTTP 403");
        MessageHelpers.showLongMessage(context, message);

        if (getPlayer() != null) {
            getPlayer().setPlayWhenReady(false);
            // In place of the error's title: what the user can do about it, kept when the video's details come again (see
            // releaseStopTitle)
            holdStopTitle(message);
            getPlayer().showProgressBar(false);
            // The title is seen only with the controls
            getPlayer().showOverlay(true);
        }
    }

    /**
     * The media is protected (DRM): "Media requires a DrmSessionManager", thrown by a renderer given a format with DRM data and no
     * keys to play it with (see MediaCodecRenderer#onInputFormatChanged). By its text, in the error or its causes.
     */
    @VisibleForTesting
    static boolean isProtectedMedia(@Nullable Throwable error) {
        int depth = 0;

        for (Throwable cause = error; cause != null && depth < 10; cause = cause.getCause(), depth++) {
            String message = cause.getMessage();

            if (message != null && message.contains(PROTECTED_MEDIA_ERROR)) {
                return true;
            }
        }

        return false;
    }

    /**
     * The video's media is protected (see isProtectedMedia), e.g. a film to rent or buy: the app has no keys for it, on any client and
     * in any format, its AVC too. No fallback format, no reload, nothing more is tried for it: the user is told it can't be played
     * here, as a video stopped at the attestation wall is told (see stopAtAttestationWall). KWBGDHPX #1, #2, #67, #68: two films went
     * temp_video_avc > reload_video 11 times in 15 s and 14 times in 17 s, till the user left. A card's preview ends without a word.
     * Also when its formats came all protected, before the player is given them (see VideoLoaderController#processFormatInfo).
     */
    void stopProtectedMedia(PlayerFailure failure) {
        failure.action("protected_stop");
        // One asked for before this (e.g. the reload of its first failure) would only fail the same way
        mVideoLoaderController.cancelPendingFixes();

        if (isEmbedPlayer() && getPlayer() != null) {
            failure.action("finish_embed");
            getPlayer().finish();
            return;
        }

        Context context = getContext();

        if (context == null) {
            return;
        }

        String message = context.getString(R.string.msg_protected_media);
        MessageHelpers.showLongMessage(context, message);

        if (getPlayer() != null) {
            getPlayer().setPlayWhenReady(false);
            // In place of the error's title, kept when the video's details come again (see releaseStopTitle)
            holdStopTitle(message);
            getPlayer().showProgressBar(false);
            // The title is seen only with the controls
            getPlayer().showOverlay(true);
        }
    }

    /**
     * A sample bigger than the video decoder's input buffer, "Buffer too small (3145728 < 3567728)": the decoders of its format's type
     * and size are configured with room for it and a quarter more (see DebugInfoMediaCodecVideoRenderer#setMinInputSize), for the rest
     * of the run, and the engine
     * restarted, once a video. MZX5291X #67, #126 and E9VB38VG #1 lowered 4K VP9 to 1440p, on boxes that play it, for one big frame.
     * Again for the video, or a size not told: the quality's lowered, as before.
     *
     * @return whether the input size was raised
     */
    private boolean applyInputSizeRaise(@Nullable String errorContent, PlayerFailure failure) {
        Video video = getVideo();
        Matcher matcher = errorContent != null ? BUFFER_TOO_SMALL.matcher(errorContent) : null;

        if (video == null || matcher == null || !matcher.find() || Helpers.equals(video.videoId, mInputSizeVideoId)) {
            return false;
        }

        long needed;

        try {
            needed = Long.parseLong(matcher.group(2));
        } catch (NumberFormatException e) {
            return false;
        }

        // Of the format that failed: the decoders of its type and size get the room, not every one
        FormatItem videoFormat = getPlayer() != null ? getPlayer().getVideoFormat() : null;
        Format format = videoFormat != null && videoFormat.getTrack() != null ? videoFormat.getTrack().format : null;

        // A preset's has its codec only
        String mimeType = format == null ? null
                : format.sampleMimeType != null ? format.sampleMimeType : MimeTypes.getVideoMediaMimeType(format.codecs);

        if (needed <= 0 || needed > MAX_INPUT_SIZE || mimeType == null || format.width <= 0 || format.height <= 0) {
            return false;
        }

        mInputSizeVideoId = video.videoId;
        int size = (int) Math.min(MAX_INPUT_SIZE, needed + needed / 4);
        DebugInfoMediaCodecVideoRenderer.setMinInputSize(mimeType, format.width, format.height, size);
        failure.action("raise_input_size:" + size);

        return true;
    }

    /**
     * The server refused the stream's request: HTTP 401 or 403
     */
    private static boolean isRefused(@Nullable Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof InvalidResponseCodeException) {
                int code = ((InvalidResponseCodeException) cause).responseCode;
                return code == 401 || code == 403;
            }
        }

        return false;
    }

    /**
     * The server answered the stream's request with an HTTP 5xx code
     */
    @VisibleForTesting
    static boolean isServerError(@Nullable Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof InvalidResponseCodeException) {
                int code = ((InvalidResponseCodeException) cause).responseCode;
                return code >= 500 && code < 600;
            }
        }

        return false;
    }

    /**
     * SABR's server refused a request (HTTP 401 or 403) of a video that played, its poToken's attestation not pending (see
     * applySabrRefusedAction): its player response is fetched again first, with the same poToken, as a SabrError's is (see
     * applySabrProtocolErrorAction). WVE7ZKDD #2: refused on a rewind 87 s into a session whose protection was OK; switch_next_client
     * made TV's poToken again, 2.2 s of a 5.3 s reload, and the reload played 15 min on TV. Refused again within REPEATED_SABR_ERROR_MS,
     * the poToken is made again or the client switched (see switchNextClient).
     */
    private boolean applySabrRefusedRefetch(Throwable error, PlayerFailure failure) {
        Video video = getVideo();

        if (video == null || !PlayerFailure.PROTOCOL_SABR.equals(mVideoLoaderController.getFormatProtocol())
                || !SabrDefaultLoadErrorHandlingPolicy.isRefused(error)) {
            return false;
        }

        if (isSabrRefetchedLately(video)) {
            return false;
        }

        mSabrRefetchVideoId = video.videoId;
        mSabrRefetchMs = SystemClock.elapsedRealtime();

        return true;
    }

    private boolean isSabrRefetchedLately(Video video) {
        return Helpers.equals(video.videoId, mSabrRefetchVideoId)
                && SystemClock.elapsedRealtime() - mSabrRefetchMs <= REPEATED_SABR_ERROR_MS;
    }

    /**
     * The next client for every video, or the same client with its poToken made again when it can be (see
     * YouTubeServiceManager#switchNextClientOrPoToken): the action says which. It read switch_next_client when the reload stayed on TV
     * with a new poToken (WVE7ZKDD #2), as 65FDWR9C #2-#7's first one stayed on WEB.
     *
     * @return the action, e.g. "switch_next_client:WEB", "reset_potoken:TV"
     */
    private String switchNextClient() {
        String client = mVideoLoaderController.getFormatClient();
        String next = switchNextClientOrPoToken();

        return next != null ? ACTION_SWITCH_NEXT_CLIENT + next : "reset_potoken" + (client != null ? ":" + client : "");
    }

    /**
     * See YouTubeServiceManager#switchNextClientOrPoToken. Not the service's: a test's.
     */
    @Nullable
    String switchNextClientOrPoToken() {
        return YouTubeServiceManager.instance().switchNextClientOrPoToken();
    }

    private void applyEngineErrorAction(int type, int rendererIndex, Throwable error, PlayerFailure failure) {
        boolean restartEngine = true;
        long restartDelayMs = RETRY_MS;
        boolean showMessage = true;
        boolean isClientChanged = false; // for a refusal (see reloadOnNextClient)
        String errorContent = error != null ? error.getMessage() : null;
        String errorTitle = getErrorTitle(type, rendererIndex, error);
        // What the user is told: why, and the host of the server it came from ("HTTP 403 (rr3---sn-4g5e6nzl.googlevideo.com)"), not
        // "Response code: 403", nor the whole URL of "Unable to connect to" (see ErrorMessages#describe). The decisions below go by
        // the error's own message.
        String errorShown = error != null ? ErrorMessages.describe(error) : null;
        String errorMessage = errorTitle + "\n" + errorShown;
        Log.e(TAG, errorTitle + "\n" + errorContent);

        // Protected media: the video's, whatever its format or client. Before anything is tried for it (see stopProtectedMedia).
        if (isProtectedMedia(error)) {
            stopProtectedMedia(failure);
            return;
        }

        if (applyNetworkDownWait(error, failure)) {
            return;
        }

        boolean isUnableToConnect = Helpers.startsWithAny(errorContent, "Unable to connect to");
        boolean isCronetError = Helpers.containsAny(errorContent, "Exception in CronetUrlRequest");
        // The connection's, as its own causes tell (see ConnectionErrors): it reset, timed out, failed its TLS, was refused. No engine
        // nor client is shown at fault, and the engine switches below were saved in the settings: XPE94F8T #3, #4, #13-#17 (a VPN that
        // reset the video's connections while the audio's loaded at 25-50 Mbps) turned the user's OkHttp to Cronet, the default and
        // back seven times in 10 minutes, and none played; 20AMXTSY #1 left Cronet in the settings hours later.
        boolean isNetworkFailure = (isUnableToConnect || isCronetError) && LoadErrors.isConnectionError(error);

        if (isNetworkFailure || (isUnableToConnect && mBufferingDetector.isPlayable() && isConnectionError(error))) {
            // Its connection broke, played or not: not the device's date nor no internet. Counted for the video and reloaded without
            // a word, as a broken connection of the source is (see applyNetworkErrorReload), then the next client for this video only.
            // R71TW3F4 #1-#13: WEB's server timed out every 40 s, and 13 engine restarts with nothing changed played 40 s each, with
            // ~7 s of black screen and an error toast every time; TV played that video 17 min on the same device. The engine stays.
            restartEngine = false;
            showMessage = false;

            if (!applyNetworkErrorReload(error, failure, true)) {
                if (applyOutageWait(failure) || applyConnectionLapEnd(failure) || applyNoAddressWait(error, failure)) {
                    return;
                }

                String picked = mVideoLoaderController.pickNextClientForVideo();

                if (picked != null) {
                    failure.action("client_for_video:" + picked);
                } else {
                    // No other client (e.g. the order has one): restarted, told
                    restartEngine = true;
                    showMessage = true;
                }
            }
        } else if (isUnableToConnect) {
            // Not a connection's failure by its causes (e.g. a wrong date on the device): no engine is shown at fault either. Restarted
            // as before, with the user's engine.
            Log.d(TAG, "Unable to connect, not by its connection: restarted with the engine kept");
        } else if (error instanceof OutOfMemoryError || (error != null && error.getCause() instanceof OutOfMemoryError)) {
            // The engine stays: OkHttp's is the default one. It was switched from in the settings, for good.
            if (getPlayerData().getVideoBufferType() == PlayerData.BUFFER_HIGH || getPlayerData().getVideoBufferType() == PlayerData.BUFFER_HIGHEST) {
                failure.action("lower_buffer");
                getPlayerData().setVideoBufferType(PlayerData.BUFFER_MEDIUM);
            } else {
                failure.action("lower_quality");
                lowerVideoQuality(); // NOTE: restart engine required
            }
        } else if (isCronetError && !getPlayerTweaksData().isNetworkErrorFixingDisabled()) {
            // Cronet's own, not its connection's (e.g. QUIC's protocol, XPE94F8T #4, on a network that breaks QUIC): OkHttp for this
            // video only (see NetworkEngineFallback), the user's engine kept in the settings. It set the default engine for good.
            if (getVideo() != null && !getVideo().isLive) { // Finished live stream may provoke errors in Cronet
                applyOkHttpFallback(getVideo(), failure);
            } else {
                restartEngine = false;
            }
        } else if (type == PlayerEventListener.ERROR_TYPE_SOURCE && rendererIndex == PlayerEventListener.RENDERER_INDEX_UNKNOWN) {
            // NOTE: Starts with any (url deciphered incorrectly)
            // "Response code: 403" (poToken error, forbidden)
            // "Response code: 404" (not sure whether below helps)
            // "Response code: 503" (not sure whether below helps)
            // "Response code: 400" (not sure whether below helps)
            // "Response code: 429" (subtitle error, too many requests)
            // "Response code: 500" (subtitle error, generic server error)

            // NOTE: Fixing too many requests or network issues
            // NOTE: All these errors have unknown renderer (-1)
            // "Unable to connect to", "Invalid NAL length", "Response code: 421",
            // "Response code: 404", "Response code: 429", "Invalid integer size",
            // "Unexpected ArrayIndexOutOfBoundsException", "Unexpected IndexOutOfBoundsException"

            restartEngine = false;
            showMessage = false;

            boolean isGeneralError = Helpers.startsWithAny(errorContent, "Response code: 429", "Response code: 500");
            if (isGeneralError && isSubtitlesEnabled()) {
                failure.action("disable_subtitles_for_video");
                disableSubtitlesForVideo(); // Response code: 429
                // Told, not turned off without a word: EQ82C19S's subtitles came back 86 s, 4 min and 13 s after each of three, most likely
                // the user's CC button, and the 429s with them
                tellSubtitlesOff(getVideo(), ErrorMessages.describe(error), false);
            } else if (isGeneralError && getPlayerTweaksData().isHighBitrateFormatsEnabled()) {
                failure.action("disable_high_bitrate");
                getPlayerTweaksData().setHighBitrateFormatsEnabled(false); // Response code: 429
            } else if (applyLiveServerWait(error, failure) || applyServerErrorWait(error, failure)) {
                // Response code: 503, of every client's server
                return;
            } else if (applyServerErrorClientPick(error, failure)) {
                // Response code: 503
                Log.d(TAG, "Server error of the video's stream: the next client for it only");
            } else if (!mBufferingDetector.isPlayable()) { // Response code: 403
                // Not the client the video moves to next, whatever moves it (see VideoLoaderController#isRefusedForVideo)
                if (isRefused(error)) {
                    mVideoLoaderController.onClientRefused(mVideoLoaderController.getFormatClient());
                }

                // Its wall lap goes on, and there's no client left to move it to: it stops here (see applyWallLapEnd)
                if (applyWallLapEnd(failure)) {
                    return;
                }

                // The stream fails instantly if nParam isn't correct.
                // Note, nParam generation strictly tied to the client but some reported that OkHttp could help.
                // The next client for this video first: one refusal moved every video after it (see applyForbiddenClientPick). The
                // video's own client dropped before that (see applyClientPickDrop): the order's clients again.
                if (!applyClientPickDrop(failure) && !applyForbiddenClientPick(failure)) {
                    if (mForbiddenPicks > MAX_FORBIDDEN_PICKS) {
                        stopRefusedVideo(errorShown, failure);
                        return;
                    }

                    failure.action("switch_next_client_now");
                    YouTubeServiceManager.instance().switchNextClientNow();
                }

                isClientChanged = isRefused(error);
                showMessage = true;
            } else if (applyPreparedRefusalFix(error, failure)) {
                // Its fix was picked when the segment was refused, and its formats fetched since: reloaded with them there
                return;
            } else if (applySabrRefusedRefetch(error, failure)) {
                // Response code: 401, 403 of SABR
                Log.d(TAG, "SABR refused a request of a video that played: its player response fetched again");

                if (applyPreparedSabrRefetch(getVideo(), failure)) {
                    return;
                }
            } else {
                // Refused after it played: not the client the video moves to next either, as one that refused it before it played isn't
                // (see VideoLoaderController#isRefusedForVideo). G0FRXNDH #2: VISIONOS's 403 9 s into the video dropped its pick and
                // marked nothing, and TV's 403 two seconds later walked the video back to VISIONOS, which refused it again (#5, #6).
                if (isRefused(error)) {
                    mVideoLoaderController.onClientRefused(mVideoLoaderController.getFormatClient());
                }

                // A broken connection (e.g. a read timeout) or response (see isBrokenResponse) is only reloaded, with the same
                // client. The video's own client that refused it after it played is dropped for the order's (see
                // applyClientPickDrop), and one it was asked of only after the run's gave nothing moves the video alone (see
                // applyFallbackClientPick).
                if (!applyNetworkErrorReload(error, failure)) {
                    boolean isMoved = applyClientPickDrop(failure) || applyFallbackClientPick(failure);

                    if (!isMoved) {
                        String action = switchNextClient(); // Response code: 403
                        failure.action(action);
                        isMoved = action.startsWith(ACTION_SWITCH_NEXT_CLIENT); // not its poToken made again
                    }

                    isClientChanged = isMoved && isRefused(error);
                }
            }
        } else if (type == PlayerEventListener.ERROR_TYPE_RENDERER && rendererIndex == PlayerEventListener.RENDERER_INDEX_SUBTITLE) {
            // "Response code: 429" (subtitle error)
            // "Response code: 500" (subtitle error)
            failure.action("disable_subtitles_for_video");
            disableSubtitlesForVideo();
            restartEngine = false;
            // Why they're off, in place of the error's text (see tellSubtitlesOff)
            showMessage = false;
            tellSubtitlesOff(getVideo(), ErrorMessages.describe(error), false);
        } else if (type == PlayerEventListener.ERROR_TYPE_RENDERER && rendererIndex == PlayerEventListener.RENDERER_INDEX_VIDEO
                && isSurfaceHeldByDecoder(error) && mSurfaceHeldRestarts < MAX_SURFACE_HELD_RESTARTS) {
            // A decoder of the engine before hasn't let its surface go, and the new one was refused for it: nothing is wrong with the
            // format. The same one on the next engine, which gets a new surface (see PlaybackFragment#restartEngine): at once the first
            // time. E2QP8JY9 #6-#8, #10-#12: taken for a format the device can't decode, in AV1 and in AVC alike, two Shorts went to
            // AVC 480p over eight reloads, each on the surface still held.
            failure.action("decoder_surface_held");
            restartDelayMs = mSurfaceHeldRestarts++ == 0 ? 0 : RETRY_MS;
            showMessage = false;
        } else if (type == PlayerEventListener.ERROR_TYPE_RENDERER && rendererIndex == PlayerEventListener.RENDERER_INDEX_VIDEO
                && isDecoderUnavailable(error) && getVideo() != null && !Helpers.equals(getVideo().videoId, mDecoderMemoryVideoId)) {
            // No memory for the decoder (CodecException 0xfffffff4), or it failed to start ("start failed"), once a video: the player
            // before still holds one (a reload keeps the decoders, see ExoPlayerController#resetPlayerState), and the engine's restart
            // below releases them all. The same format again, before anything is given up. ZN893J9B #1, #45, #51, #54: 4K VP9 failed
            // so right after a client or format change, and the video went on as AVC 1080p on a TV that had played 4K 187 times.
            // 7QXAA7J8 #36: 4K VP9 failed to start after the user's audio picks, 38 s into its play.
            mDecoderMemoryVideoId = getVideo().videoId;
            failure.action("release_decoders");
            showMessage = false;
        } else if (type == PlayerEventListener.ERROR_TYPE_RENDERER && rendererIndex == PlayerEventListener.RENDERER_INDEX_VIDEO
                && isDecoderUnavailable(error) && isVideoAvc() && getVideo() != null
                && !Helpers.equals(getVideo().videoId, mDecoderAvcVideoId)) {
            // AVC, the fallback below, can't be made or started either, once a video: falling back to AVC from AVC reloads with the
            // decoders kept, and it failed the same way. 7QXAA7J8 #37-#38: AVC 1080p failed to start 16 times in 17 s, a temp_video_avc
            // reload each time, after the 4K VP9 that failed to start was left with its decoder. The engine's restart releases them.
            mDecoderAvcVideoId = getVideo().videoId;
            failure.action("release_decoders");
            showMessage = false;
        } else if (type == PlayerEventListener.ERROR_TYPE_RENDERER && rendererIndex == PlayerEventListener.RENDERER_INDEX_VIDEO
                && applyDeclaredSizeFallback(getTrackFormat(getPlayer() != null ? getPlayer().getVideoFormat() : null), failure)) {
            // Bigger than its decoder declares: a size it does, not AVC
            showMessage = false;
        } else if (type == PlayerEventListener.ERROR_TYPE_RENDERER && rendererIndex == PlayerEventListener.RENDERER_INDEX_VIDEO) {
            failure.action("temp_video_avc");
            getPlayerData().setTempVideoFormat(FormatItem.VIDEO_FHD_AVC_30);
            // Through the reload asked for below too, which clears the temp formats (see onNewVideo): without it the reload played the
            // same format again, and failed the same way. MZX5291X #84-#86: 24 reloads of a VP9 4K30 the decoder had no memory for, in
            // a minute; HYWXH932 #1-#3: 9 of an AV1 720p30 with no AV1 decoder.
            mVideoFallback = FormatItem.VIDEO_FHD_AVC_30;
            if (getPlayerTweaksData().isSWDecoderForced()) {
                failure.action("disable_sw_decoder");
                getPlayerTweaksData().setSWDecoderForced(false);
            } else {
                restartEngine = false;
            }
        } else if (type == PlayerEventListener.ERROR_TYPE_RENDERER && error instanceof AudioSink.InitializationException) {
            // Whose refusal it is, why, and whether the device would take another config (see AudioOutputProbe)
            AudioSink.InitializationException refusal = (AudioSink.InitializationException) error;
            JSONObject audioOutput = AudioOutputProbe.probe(getContext(), refusal.sampleRate, refusal.channelConfig, refusal.bufferSize);
            failure.detail("audioOutput", audioOutput);
            // The silence's track let go (see AudioKeepAlive), which isn't one of AudioTrackCounts: it may be what the device had no room
            // beside. The probe above was made with it held, so it says nothing of the device: a reload without it first.
            boolean isSilenceHeld = AudioKeepAlive.onPlayerTrackRefused();
            // Told the device's at its first refusal (see getDeviceRefusalSign), null when it may be the app's own
            String deviceRefusal = !isSilenceHeld && !mIsAudioRefusedByDevice && AudioTrackCounts.getOpen() == 0
                    ? getDeviceRefusalSign(audioOutput) : null;
            failure.detail("deviceAudioRefusal", deviceRefusal);

            // The device refused a new AudioTrack even after DefaultAudioSink retried (see AudioTrackInitRetry). Once, it can be the
            // app's own: a seek briefly holds two tracks. The format plays fine, so don't save another one. A reload frees the old
            // track; if this video keeps failing, restart the engine to free everything the player holds. Refused by the device
            // already (see applyDeviceAudioRefusal), a reload is no use.
            if (++mAudioInitErrorCount == 1 && !mIsAudioRefusedByDevice && deviceRefusal == null || isSilenceHeld) {
                failure.action("audio_reload");
                restartEngine = false;
                showMessage = false;
            } else if (mAudioInitErrorCount == 1 && deviceRefusal != null) {
                // The device's at its first refusal, with none of the app's tracks open: no reload, nor another format, helps. GCGHXXNM #1
                // and 5P95ZQRE #1 each took a reload refused the same 1.7-1.9 s later before the user was told.
                applyDeviceAudioRefusal(refusal, failure);
                return;
            } else {
                // Or the device refuses this audio config (e.g. passthrough): go on with AAC until another video opens
                FormatItem audioFormat = getPlayer() != null ? getPlayer().getAudioFormat() : null;
                FormatItem fallback = applyAudioFallback(audioFormat != null && audioFormat.getTrack() != null ? audioFormat.getTrack().format : null);
                failure.action("audio_fallback:" + getFallbackName(fallback));

                // The format's on the device, as its fallback says: its stream is marked failed (see markFailedStream)
                if (fallback != null) {
                    FormatAttempts.onStreamFailed(false);
                }

                if (fallback == null && AudioTrackCounts.getOpen() == 0) {
                    applyDeviceAudioRefusal(refusal, failure);
                    return;
                } else if (fallback == null && mAudioInitErrorCount > MAX_AUDIO_INIT_RESTARTS && getVideo() != null) {
                    // Nothing left to change, and refused again: each restart waits longer for the device to have room for a track
                    // (FARAJV5R #17–#35: 40 restarts a minute for 10 minutes). Told once.
                    restartDelayMs = mAudioInitRetries.next(getVideo().videoId);
                    showMessage = mAudioInitRetries.getCount(getVideo().videoId) == 1;
                }
            }
        } else if (type == PlayerEventListener.ERROR_TYPE_RENDERER && isAudioOutputGone(error)) {
            // The AudioTrack died under the player: its output went away (see #isAudioOutputGone). The output's, not the stream's: a
            // new track on the output there now, the formats kept. QNXHB8CA #1: "AudioTrack write failed: -6" as the TV dropped its HDMI
            // sink (the media output the built-in speaker, the player made again around it as the TV went off and on), and
            // audio_hq_mp4a saved AAC over the user's Opus 160k for good, on a device that had played Opus 293 times.
            failure.action("audio_reload");
            restartEngine = false;
            showMessage = false;
        } else if (type == PlayerEventListener.ERROR_TYPE_RENDERER && rendererIndex == PlayerEventListener.RENDERER_INDEX_AUDIO) {
            // For this video only, not the user's format: saved, one failed write left AAC in the settings for good (QNXHB8CA #1, a
            // dead track as above). Through the reload asked for below too, as the video's fallback is (see temp_video_avc).
            // W1PJ6SBR #24, #25: an AC-3 track's write failed, and again 7 s later on the reload of the same video.
            failure.action("audio_hq_mp4a");
            mAudioFallback = FormatItem.AUDIO_HQ_MP4A;
            getPlayerData().setTempAudioFormat(FormatItem.AUDIO_HQ_MP4A);
            restartEngine = false;
        } else if (error instanceof DecoderErrorException && ((DecoderErrorException) error).trackType == C.TRACK_TYPE_VIDEO
                && applyDeclaredSizeFallback(((DecoderErrorException) error).format, failure)) {
            // Bigger than its decoder declares: the same again fails the same way, and AVC gives up more than it has to
            showMessage = false;
        } else if (error instanceof DecoderErrorException) {
            // The decoder failed even after the renderer re-initialized it. A restart may be enough, but once the video fails again it
            // goes on with a format most devices decode, until another video opens. The saved formats stay.
            if (++mDecoderErrorCount > 1) {
                failure.action("decoder_fallback:" + getFallbackName(applyDecoderErrorFallback((DecoderErrorException) error)));
            }
        } else if (type == PlayerEventListener.ERROR_TYPE_UNEXPECTED) {
            if (error instanceof NullPointerException) {
                // SABR extractor throws NPE on subtitle error
                // NOTE: the engine should be restarted
                // Off for the video only, and only when they're on: any NPE turned them off in the settings for good, the subtitles per
                // channel with them, whether they were on or not
                if (isSubtitlesEnabled()) {
                    failure.action("disable_subtitles_for_video");
                    disableSubtitlesForVideo();
                }
            } else if (Helpers.startsWithAny(errorContent, "Buffer too small") && applyInputSizeRaise(errorContent, failure)) {
                // IllegalStateException: Buffer too small (5242880 < 7208383): room for the sample, the engine restarted with it
                Log.d(TAG, "Input buffer too small: the decoder configured again with room for the sample");
            } else if (Helpers.startsWithAny(errorContent,
                    "Buffer too small", "Invalid to call at Released state; only valid in executing state")) {
                // IllegalStateException: Buffer too small (5242880 < 7208383)
                // NOTE: The bug. Avoid calling reloadVideo() after lowering the quality.
                // This will change current format to 'Disabled'. Do restartEngine() instead.
                failure.action("lower_quality");
                lowerVideoQuality(); // NOTE: restart engine required
            }
        }

        if (showMessage) {
            MessageHelpers.showLongMessage(getContext(), errorMessage);
            if (getPlayer() != null) {
                getPlayer().setTitle(errorShown);
            }
        }

        if (restartEngine) {
            failure.action(delayed("restart_engine", restartDelayMs));
            mVideoLoaderController.restartEngine((int) restartDelayMs, failure.getKind());
        } else {
            // Need at least to reload the video because the player becomes idle after error
            failure.action("reload_video");

            if (isClientChanged) {
                reloadOnNextClient(failure);
            } else {
                mVideoLoaderController.reloadVideo(failure.getKind());
            }
        }
    }

    /**
     * The decoder couldn't be made or started: no memory for it (see #isDecoderOutOfMemory), or "CodecException: start failed" in the
     * error's causes, a hardware instance still held (7QXAA7J8 #36-#38)
     */
    @VisibleForTesting
    static boolean isDecoderUnavailable(@Nullable Throwable error) {
        if (isDecoderOutOfMemory(error)) {
            return true;
        }

        int depth = 0;

        for (Throwable cause = error; cause != null && depth < 10; cause = cause.getCause(), depth++) {
            String text = cause.toString();

            if (text.contains("CodecException") && text.contains("start failed")) {
                return true;
            }
        }

        return false;
    }

    /**
     * MediaCodec refused the new video decoder's configuration, and a decoder made before is open still (see VideoDecoderCounts; the
     * refused one is released already): most likely the surface is connected to that one. By the exception's origin: its message is empty.
     */
    @VisibleForTesting
    static boolean isSurfaceHeldByDecoder(@Nullable Throwable error) {
        if (VideoDecoderCounts.getOpen().isEmpty()) {
            return false;
        }

        int depth = 0;

        for (Throwable cause = error; cause != null && depth < 10; cause = cause.getCause(), depth++) {
            StackTraceElement[] stack = cause instanceof IllegalArgumentException ? cause.getStackTrace() : null;

            if (stack != null && stack.length > 0 && "android.media.MediaCodec".equals(stack[0].getClassName())) {
                return true;
            }
        }

        return false;
    }

    /**
     * The video format playing is AVC (H.264): the one the decoder fallback goes to (see temp_video_avc)
     */
    private boolean isVideoAvc() {
        FormatItem video = getPlayer() != null ? getPlayer().getVideoFormat() : null;
        Format format = video != null && video.getTrack() != null ? video.getTrack().format : null;

        return format != null && (MimeTypes.VIDEO_H264.equals(format.sampleMimeType) || format.codecs != null && format.codecs.startsWith("avc"));
    }

    /**
     * The decoder couldn't be made, or failed, for want of memory: "CodecException: Error 0xfffffff4" (NO_MEMORY) somewhere in the
     * error's causes. By their text: the exception's class isn't there on every Android version the app runs on.
     */
    @VisibleForTesting
    static boolean isDecoderOutOfMemory(@Nullable Throwable error) {
        int depth = 0;

        for (Throwable cause = error; cause != null && depth < 10; cause = cause.getCause(), depth++) {
            String text = cause.toString();

            if (text.contains("0xfffffff4") || text.contains("NO_MEMORY")) {
                return true;
            }
        }

        return false;
    }

    @SuppressLint("StringFormatMatches")
    private String getErrorTitle(int type, int rendererIndex, Throwable error) {
        String errorTitle;
        int msgResId;

        switch (type) {
            // Some ciphered data could be outdated.
            // Might happen when the app wasn't used quite a long time.
            case PlayerEventListener.ERROR_TYPE_SOURCE:
                switch (rendererIndex) {
                    case PlayerEventListener.RENDERER_INDEX_VIDEO:
                        msgResId = R.string.msg_player_error_video_source;
                        break;
                    case PlayerEventListener.RENDERER_INDEX_AUDIO:
                        msgResId = R.string.msg_player_error_audio_source;
                        break;
                    case PlayerEventListener.RENDERER_INDEX_SUBTITLE:
                        msgResId = R.string.msg_player_error_subtitle_source;
                        break;
                    default:
                        msgResId = R.string.unknown_source_error;
                }
                errorTitle = getContext().getString(msgResId);
                break;
            case PlayerEventListener.ERROR_TYPE_RENDERER:
                if (error instanceof AudioSink.InitializationException) {
                    // Rarely a format problem (see applyEngineErrorAction)
                    errorTitle = getContext().getString(R.string.msg_player_error, type);
                    break;
                }
                switch (rendererIndex) {
                    case PlayerEventListener.RENDERER_INDEX_VIDEO:
                        msgResId = R.string.msg_player_error_video_renderer;
                        break;
                    case PlayerEventListener.RENDERER_INDEX_AUDIO:
                        msgResId = R.string.msg_player_error_audio_renderer;
                        break;
                    case PlayerEventListener.RENDERER_INDEX_SUBTITLE:
                        msgResId = R.string.msg_player_error_subtitle_renderer;
                        break;
                    default:
                        msgResId = R.string.unknown_renderer_error;
                }
                errorTitle = getContext().getString(msgResId);
                break;
            case PlayerEventListener.ERROR_TYPE_UNEXPECTED:
                errorTitle = getContext().getString(R.string.player_unexpected_error);
                break;
            default:
                errorTitle = getContext().getString(R.string.msg_player_error, type);
                break;
        }

        return errorTitle;
    }

    public void runFormatErrorAction(Throwable error) {
        if (getPlayer() == null) {
            return;
        }

        List<ClientAttempts.Attempt> attempts = getVideo() != null ? ClientAttempts.get(getVideo().videoId) : null;
        ClientAttempts.Attempt unplayable = getUnplayable(attempts);
        PlayerFailure failure = newFailure(unplayable != null ? PlayerFailure.KIND_UNPLAYABLE : PlayerFailure.KIND_FORMAT_ERROR)
                .clientAttempts(attempts);

        // Every client said it can't be played: the error is only that no formats came ("fromNullable result is null"), and it said
        // nothing the playability doesn't (19 of 8E1WXX00's 31 failures, a chain of members-only videos). Not recorded as one.
        if (unplayable == null || !isEmptyResult(error)) {
            failure.error(error);
        }

        // The start ends at the failed fetch, not when the user leaves (see VideoStarts#onFormatsFailed)
        if (getVideo() != null) {
            VideoStarts.onFormatsFailed(getVideo().videoId, unplayable != null);
        }

        try {
            if (unplayable != null) {
                failure.playability(unplayable.status, unplayable.reason);
                runUnplayableAction(unplayable, getLastingCause(attempts, getPlayedClient(getVideo())), isBotCheck(attempts), failure);
            } else {
                runFormatErrorAction(error, attempts, failure);
            }
        } finally {
            failure.record();
        }
    }

    /**
     * The fetch of the formats gave none: RxHelper's error for a null result, with or without why (see ErrorMessages#isNullResult)
     */
    private static boolean isEmptyResult(@Nullable Throwable error) {
        return error != null && Helpers.containsAny(error.getMessage(), "fromNullable result is null");
    }

    /**
     * Every client that answered said the video can't be played: the first one's why. One that couldn't connect (see
     * ClientAttempts.Attempt#connectionError) answered nothing, e.g. its poToken's request to another host failed (N888ND4C #25-#36: four
     * TV clients said the video is blocked in the country, and WEB's poToken failing TLS to www.google.com made it a network failure,
     * reloaded every 2-30 s). Null when one gave formats or failed some other way, or none answered (e.g. no network).
     */
    @VisibleForTesting
    @Nullable
    static ClientAttempts.Attempt getUnplayable(@Nullable List<ClientAttempts.Attempt> attempts) {
        if (attempts == null) {
            return null;
        }

        ClientAttempts.Attempt first = null;

        for (ClientAttempts.Attempt attempt : attempts) {
            if (ClientAttempts.RESULT_UNPLAYABLE.equals(attempt.result)) {
                if (first == null) {
                    first = attempt;
                }
            } else if (!ClientAttempts.RESULT_NULL_RESPONSE.equals(attempt.result) && attempt.connectionError == null) {
                return null;
            }
        }

        return first;
    }

    /**
     * Why it won't play in a while either, null when it may: a client said only the channel's members watch it (see
     * ClientAttempts.Attempt#members), and the account isn't one; one refused it for the viewer's age (see #ageGated: every client
     * asked for a sign-in did so for the age, 6ABPRYGH); or each one said it's gone (status ERROR, e.g. removed by the uploader or
     * private, BG2Y27G3); or each one said it can't be played (status UNPLAYABLE) or it's gone, every client tried answering so
     * (6BX0H5B1 #109: "This live stream recording is not available" on 9 clients, ERROR on WEB_EMBED and GEO, all 11 asked again every
     * 30 s); or each one asked for a sign-in, the client a video played on minutes ago too (see isSignInRefusedByPlayingClient). A bot
     * check (a sign-in asked for not for the age, of every video) or an upcoming stream isn't one of them, nor an UNPLAYABLE while a
     * client tried didn't answer (e.g. it couldn't connect, N888ND4C #25-#36): that one may play it.
     * <p>
     * One not played in the request's country (see ClientAttempts.Attempt#regionBlocked) is told so: region_blocked for an unplayable or
     * gone one, age_gated_region_blocked when it's age gated too (21ex9zU6iWg: WEB_EMBED's age gate, ten clients' "not available in
     * your country", read as age_gated only). Whether it's lasting is decided as without it.
     *
     * @param playedClient the client a video played on lately (see getPlayedClient), null for none
     */
    @VisibleForTesting
    @Nullable
    static String getLastingCause(@Nullable List<ClientAttempts.Attempt> attempts, @Nullable String playedClient) {
        if (attempts == null) {
            return null;
        }

        boolean isAgeGated = false;
        boolean isLoginRequired = false;
        boolean isRegionBlocked = false;

        for (ClientAttempts.Attempt attempt : attempts) {
            if (attempt.members) {
                return LASTING_MEMBERS;
            }

            isAgeGated |= attempt.ageGated;
            isLoginRequired |= !attempt.ageGated && STATUS_LOGIN_REQUIRED.equals(attempt.status);
            isRegionBlocked |= attempt.regionBlocked;
        }

        if (isAgeGated) {
            if (isLoginRequired) {
                return null;
            }

            return isRegionBlocked ? LASTING_AGE_GATED + "_" + LASTING_REGION_BLOCKED : LASTING_AGE_GATED;
        }

        String cause = getLastingRefusal(attempts, playedClient, isLoginRequired);

        return isRegionBlocked && (LASTING_UNPLAYABLE.equals(cause) || LASTING_GONE.equals(cause)) ? LASTING_REGION_BLOCKED : cause;
    }

    /**
     * Of one not age gated nor a members' one (see getLastingCause): sign_in, unplayable or gone, null when it may play
     *
     * @param isLoginRequired a client asked for a sign-in not for the age
     */
    @Nullable
    private static String getLastingRefusal(List<ClientAttempts.Attempt> attempts, @Nullable String playedClient,
                                            boolean isLoginRequired) {
        if (isLoginRequired && isSignInRefusedByPlayingClient(attempts, playedClient)) {
            return LASTING_SIGN_IN;
        }

        // A client that doesn't send the account asking for a sign-in doesn't say otherwise when one that sends it said it's gone: a
        // private video (YYPVQBK7 #1: TV, TV_SAMSUNG and TV_DOWNGRADED said "This video is private", VISIONOS and the web clients asked
        // for a sign-in, and all 11 were asked again every 30 s). A bot check asks the ones that send it too.
        boolean isGone = false;
        boolean isUnplayable = false;
        boolean isRefusedWithAccount = false;
        boolean isSignInAsked = false;
        boolean isUnanswered = false;

        for (ClientAttempts.Attempt attempt : attempts) {
            // E.g. it couldn't connect, or answered nothing (see getUnplayable)
            if (!ClientAttempts.RESULT_UNPLAYABLE.equals(attempt.result)) {
                isUnanswered = true;
                continue;
            }

            if (STATUS_ERROR.equals(attempt.status)) {
                isGone = true;
                isRefusedWithAccount |= isAccountAttempt(attempt);
            } else if (STATUS_UNPLAYABLE.equals(attempt.status)) {
                isUnplayable = true;
                isRefusedWithAccount |= isAccountAttempt(attempt);
            } else if (STATUS_LOGIN_REQUIRED.equals(attempt.status) && !isAccountAttempt(attempt)) {
                isSignInAsked = true;
            } else {
                return null;
            }
        }

        if (isSignInAsked && !isRefusedWithAccount) {
            return null;
        }

        if (isUnplayable) {
            return isUnanswered ? null : LASTING_UNPLAYABLE;
        }

        return isGone ? LASTING_GONE : null;
    }

    /**
     * The attempt's request went with the account: a TV client's (see isAccountClient), or a VR client's with its own sign-in (see
     * ClientAttempts.Attempt#signedIn)
     */
    private static boolean isAccountAttempt(ClientAttempts.Attempt attempt) {
        return attempt.signedIn || isAccountClient(attempt.client);
    }

    /**
     * The client sends the signed-in account with its requests (see AppClient#isAuthSupported): false for one not known
     */
    private static boolean isAccountClient(@Nullable String client) {
        if (client == null) {
            return false;
        }

        try {
            return AppClient.valueOf(client).isAuthSupported();
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * Each client that answered asked for a sign-in, and one of them is the client a video played on minutes ago: the session isn't
     * refused (a bot check refuses every video), this video is, e.g. a private one (7QAT714C #2: all 11 clients asked for a sign-in,
     * "This video is private" said TV; VISIONOS had played another video 10 min before). The reasons are in the user's language, the
     * client that played isn't.
     */
    private static boolean isSignInRefusedByPlayingClient(List<ClientAttempts.Attempt> attempts, @Nullable String playedClient) {
        if (playedClient == null) {
            return false;
        }

        boolean isRefusedByIt = false;

        for (ClientAttempts.Attempt attempt : attempts) {
            if (!ClientAttempts.RESULT_UNPLAYABLE.equals(attempt.result)) {
                continue;
            }

            if (attempt.ageGated || !STATUS_LOGIN_REQUIRED.equals(attempt.status)) {
                return false;
            }

            isRefusedByIt |= playedClient.equals(attempt.client);
        }

        return isRefusedByIt;
    }

    /**
     * The client another video played on last, if it began to within PLAYED_CLIENT_MS: null for none. Not the video's own: one that
     * played and is refused now (e.g. its reload's fetch, an hour on) was refused for the session, not for what it is.
     */
    @Nullable
    private String getPlayedClient(@Nullable Video video) {
        if (mPlayedClient == null || video == null || Helpers.equals(video.videoId, mPlayedVideoId)) {
            return null;
        }

        return SystemClock.elapsedRealtime() - mPlayedMs <= PLAYED_CLIENT_MS ? mPlayedClient : null;
    }

    /**
     * Its reason is shown, and it's tried again in a while: each second asked every client again (about 20 requests a second).
     * One that won't play in a while either isn't tried again (see getLastingCause): 6ABPRYGH's age-restricted ones asked 10 clients
     * again every 30 s, as did BG2Y27G3's removed one. The next video plays when it came next (autoplay, the Next button, see
     * VideoLoaderController.skipMembersVideo). Its reason shows till then: what's next may be known only once its metadata loaded. A
     * members' one is remembered (see MembersVideos).
     *
     * @param lastingCause why it won't play in a while either, null when it may (see getLastingCause)
     * @param isBotCheck the session is refused, not the video (see #isBotCheck)
     */
    private void runUnplayableAction(ClientAttempts.Attempt unplayable, @Nullable String lastingCause, boolean isBotCheck,
                                     PlayerFailure failure) {
        if (isEmbedPlayer()) {
            failure.action("finish_embed");
            getPlayer().finish();
            return;
        }

        String reason = unplayable.reason != null ? unplayable.reason : unplayable.status;
        Log.e(TAG, "Unplayable on every client: %s", reason);

        if (reason != null) {
            getPlayer().setTitle(reason);
        }

        getPlayer().showProgressBar(false);
        // The reason is the title, seen only with the controls: up, or the screen stays black. Nothing plays, so they don't hide
        getPlayer().showOverlay(true);

        if (lastingCause != null) {
            Video video = getVideo();

            if (video != null) {
                if (LASTING_MEMBERS.equals(lastingCause)) {
                    MembersVideos.add(video.videoId);
                }

                // The reason stays the title when its metadata loads (see below, VideoLoaderController.skipMembersVideo)
                video.syncUnplayable(reason);
            }

            if (mVideoLoaderController.skipMembersVideo(video)) {
                failure.action(lastingCause + "_next");
                return;
            }

            failure.action(lastingCause + "_stay");
            // Its suggestions, and the next video of the Next button, come with its metadata: that loads once a video plays (see
            // SuggestionsController.onVideoLoaded)
            SuggestionsController suggestions = getController(SuggestionsController.class);

            if (suggestions != null && video != null) {
                suggestions.loadSuggestions(video);
            }

            return;
        }

        int reloadMs = UNPLAYABLE_RELOAD_MS;

        if (isBotCheck && !isSignedIn()) {
            reloadMs = BOT_CHECK_RELOAD_MS;
            tellBotCheck();
            reloadOnNetworkChange();
        }

        failure.action("reload_video_" + reloadMs / 1_000 + "s");
        mVideoLoaderController.reloadVideo(reloadMs, failure.getKind());
    }

    /**
     * What helps against a bot check of a user who isn't signed in, in place of YouTube's own words, which name only the sign-in: a VPN's
     * address is what YouTube distrusts, more often than not. Q8XV24M5 #1-#3: a new user behind a VPN was asked to confirm they weren't a
     * bot on every client, restarted, updated, and played a minute after the VPN was off.
     */
    private void tellBotCheck() {
        Context context = getContext();
        PlaybackView player = getPlayer();

        if (context == null || player == null) {
            return;
        }

        String transport = DeviceCapabilities.getNetworkTransport(context);
        boolean isVpn = transport != null && transport.endsWith("+vpn");
        player.setTitle(context.getString(R.string.msg_attestation_sign_in));

        if (isVpn) {
            // Not in the title: that's one line, and the VPN was in the part cut off
            MessageHelpers.showLongMessage(context, R.string.msg_bot_check_vpn);
        }
    }

    /**
     * The reload asked for runs as soon as the network is another one (e.g. the VPN was turned off), not when its wait ends (see
     * onNetworkReturned)
     */
    private void reloadOnNetworkChange() {
        Context context = getContext();

        if (context == null || mIsNetworkWaiting) {
            return;
        }

        mIsNetworkWaiting = true;
        NetworkReturn.addListener(context, mNetworkReturnListener);
    }

    /**
     * @param attempts of the fetch that failed, each client's (see ClientAttempts)
     */
    private void runFormatErrorAction(Throwable error, @Nullable List<ClientAttempts.Attempt> attempts, PlayerFailure failure) {
        if (isEmbedPlayer()) {
            failure.action("finish_embed");
            getPlayer().finish();
            return;
        }

        String message = error.getMessage();
        String className = error.getClass().getSimpleName();
        String fullMsg = String.format("loadFormatInfo error: %s: %s", className, Utils.getStackTraceAsString(error));
        Log.e(TAG, fullMsg);
        String videoId = getVideo() != null ? getVideo().videoId : null;
        // Told by the failures themselves, not by what failed before: the fetch's error didn't connect or got no answer (e.g. FARAJV5R
        // #55: something else answered for youtube.com), or every client's attempt didn't (a refused one gives no exception, see
        // RetrofitHelper#takeConnectException). The poToken's WebView keeps what its request failed with (see
        // PoTokenWebView#keepInitError): a broken WebView isn't one that couldn't connect. Another client wouldn't help. Not when a client
        // answered: YouTube was reached, and what failed to connect was another host (e.g. www.google.com, a poToken's, N888ND4C #25-#36).
        boolean isNetworkDown = (LoadErrors.isConnectionError(error) && !hasAnyAnswer(attempts)) || isEveryAttemptUnconnected(attempts);

        // Not one that gave nothing and doesn't say why. One whose requests failed does, e.g. "refused (www.youtube.com)": the player
        // stayed black with every client refused, saying nothing.
        if (!ErrorMessages.isEmptyResult(error)) {
            // Why, and the host of the server it failed with (see ErrorMessages#describe), e.g. "loadFormatInfo error: timed out
            // (www.youtube.com)": the stack trace shown named a host only when its message had a URL. The log has the trace.
            String shownMsg = "loadFormatInfo error: " + ErrorMessages.describe(error);

            // Once a run, not each time it's tried again (a stack trace a second for 15 minutes)
            if (mFetchRetries.getCount(videoId) == 0) {
                MessageHelpers.showLongMessage(getContext(), shownMsg);
            }

            if (getPlayer() != null) {
                getPlayer().setTitle(shownMsg);
            }
        }

        // A name that didn't resolve ("No address associated with hostname") is one of these, as the network's: the DNS isn't switched
        // to IPv4 and the app restarted for it anymore. Every DNS type ends in the system's lookup, which had just failed (IPv4 is the
        // system's, its addresses reordered; Google's falls back to it), and the DNS is read at each lookup.
        if (isNetworkDown) {
            failure.action("network_wait");
            undoStallClientSwitch(failure);
            waitForNetwork();
            reloadLater(failure, getNetworkWaitMs(mFetchRetries, videoId));
        } else if (Helpers.containsAny(message, "Unexpected token", "Syntax error", "invalid argument") || // temporal fix
                Helpers.equalsAny(className, "PoTokenException", "BadWebViewException")) {
            failure.action(switchNextClient()).action("reload_video");
            mVideoLoaderController.reloadVideo(failure.getKind());
        } else if (Helpers.containsAny(message, "is not defined")) {
            failure.action("invalidate_cache").action("reload_video");
            YouTubeServiceManager.instance().invalidateCache();
            mVideoLoaderController.reloadVideo(failure.getKind());
        } else {
            Log.e(TAG, "Probably no internet connection");
            reloadLater(failure, mFetchRetries.next(videoId));
        }
    }

    /**
     * A client tried got an answer: a response, playable or not (not one that failed on its connection or got none)
     */
    @VisibleForTesting
    static boolean hasAnyAnswer(@Nullable List<ClientAttempts.Attempt> attempts) {
        if (attempts == null) {
            return false;
        }

        for (ClientAttempts.Attempt attempt : attempts) {
            if (!ClientAttempts.RESULT_EXCEPTION.equals(attempt.result) && !ClientAttempts.RESULT_NULL_RESPONSE.equals(attempt.result)) {
                return true;
            }
        }

        return false;
    }

    /**
     * Each client tried failed on its connection (see ClientAttempts.Attempt#connectionError): none got an answer
     */
    private static boolean isEveryAttemptUnconnected(@Nullable List<ClientAttempts.Attempt> attempts) {
        if (attempts == null || attempts.isEmpty()) {
            return false;
        }

        for (ClientAttempts.Attempt attempt : attempts) {
            if (attempt.connectionError == null) {
                return false;
            }
        }

        return true;
    }

    /**
     * The video loaded again, after the wait (see RetryBackoff), unless it plays before (see onPlay)
     */
    private void reloadLater(PlayerFailure failure, long delayMs) {
        failure.action(delayed("reload_video", delayMs));
        mVideoLoaderController.reloadVideoAfterWait((int) delayMs, failure.getKind());
    }

    /**
     * For the failure's actions: e.g. "reload_video", "reload_video_4s" for a wait longer than the usual one (see RETRY_MS)
     */
    private static String delayed(String action, long delayMs) {
        return delayMs > RETRY_MS ? action + "_" + delayMs / 1_000 + "s" : action;
    }

    /**
     * The DNS the DNS fix switched from (see mDnsFixFrom) is put back, and the fix isn't tried again. A lookup reads it, so the reload
     * after this applies it.
     */
    private void undoDnsFix(PlayerFailure failure) {
        if (mDnsFixFrom < 0) {
            return;
        }

        failure.action("dns_revert");
        getPlayerTweaksData().setPreferredDnsType(mDnsFixFrom);
        mDnsFixFrom = -1;
        mIsDnsFixRefuted = true;
    }

    private boolean isSubtitlesEnabled() {
        return getPlayer() != null && !FormatItem.SUBTITLE_NONE.equals(getPlayer().getSubtitleFormat());
    }

    /**
     * Off for the video only: a 429 (too many requests) or a 500 is their server's, for now. They were turned off in the settings, and
     * one rate limit left the user without subtitles from then on. Its reloads play without them (see
     * VideoStateController#restoreSubtitleFormat), the next video with the user's.
     */
    private void disableSubtitlesForVideo() {
        Video video = getVideo();
        getPlayerData().setSubtitlesOffFor(video != null ? video.videoId : null);

        if (getPlayer() != null) {
            getPlayer().setFormat(FormatItem.SUBTITLE_NONE);
        }
    }

    /**
     * A subtitle load failed with an HTTP 429, 500, 502, 503 or 504 (see ExoPlayerController#onHttpError), recorded after: they're off
     * for the video now, in the player that plays (see disableSubtitlesForVideo), and the user is told why, once a video and on each of
     * their own picks refused (see tellSubtitlesOff, tellSubtitlesOriginal). ExoPlayer tried the load again every ~5.4 s while the
     * player was ready (the text renderer is always ready), and the next buffering (a seek, a SponsorBlock skip, an audio pick) made it
     * fatal: EQ82C19S's timedtext answered 429 219 times in 23 min, 5BNBH1NN's 108 times, with 5 reloads and starts of 10-34 s. Not
     * again when they're off already (e.g. a load in flight when they were turned off).
     *
     * @param uri the refused request's, null when not known: its server (e.g. www.youtube.com) is told to the user with the answer
     */
    @Override
    public void onSubtitleLoadError(PlayerFailure failure, int responseCode, @Nullable Uri uri) {
        Video video = getVideo();

        if (video == null || !isSubtitlesEnabled()) {
            return;
        }

        FormatItem subtitles = getPlayer().getSubtitleFormat();
        boolean isTranslated = subtitles != null && SubtitleTrack.isAuto(subtitles.getLanguage());
        // Whether YouTube's translation was refused, or the captions themselves
        failure.detail("subtitlesTranslated", isTranslated);

        // A translation's refusal after the subtitles shown were put in its place, not of theirs: the player asks for the file again at
        // once, and both refusals can wait for the main thread. Taken for the original subtitles', the second turned them off for the
        // video, and the third such told the network's subtitles refused (each translation picked on the emulator, 2026-12-22).
        if (!isTranslated && SubtitleLoads.isTranslated(uri)) {
            return;
        }

        FormatItem original = isTranslated && responseCode == 429 ? findOriginalSubtitles() : null;
        // The user's pick refused, not a reload's restore or the player's retry: told each time (see tellSubtitlesOriginal)
        boolean isUserPick = PlayerCommands.takeUserSubtitles();
        // E.g. "HTTP 429 (www.youtube.com)": the user can see it's their network that's refused
        String reason = RetrofitHelper.withHost("HTTP " + responseCode, uri != null ? uri.getHost() : null);
        // Counted whatever is shown in their place
        boolean isTranslationsRefused = isTranslated && responseCode == 429 && isTranslationsRefusedOften();

        // Looked for: what was found, or that none was, and how many tracks the video offers. AX2YDTBM #1-#3 were turned off three times,
        // nothing saying whether the video had no captions of its own or the lookup missed them.
        if (isTranslated && responseCode == 429) {
            List<FormatItem> offered = getPlayer().getSubtitleFormats();
            failure.detail("originalSubtitles", original != null ? original.getLanguage() : "none");
            failure.detail("subtitleTracks", offered != null ? offered.size() : 0);
        }

        if (original != null) {
            // The translation's rate limit, not the captions': the ones it translates, for the video. MZX5291X, E9VB38VG and 20TP218P
            // asked for auto-translated subtitles, refused with 429 on many videos, and had none on them since 32.80.9.
            failure.action("original_subtitles");
            getPlayer().setFormat(original);

            // The network's translations refused again and again: told once for all its videos (see
            // tellTranslationsRefusedToNetwork), then the user's picks only, not once a video
            if (!isTranslationsRefused) {
                tellSubtitlesOriginal(video, reason, isUserPick);
            } else if (!tellTranslationsRefusedToNetwork(reason) && isUserPick) {
                tellSubtitlesOriginal(video, reason, true);
            }

            return;
        }

        failure.action("disable_subtitles_for_video");
        disableSubtitlesForVideo();

        // The video's own captions refused again and again: the network's, told once for all its videos (see
        // tellSubtitlesRefusedToNetwork), then the user's picks only, not once a video
        if (responseCode == 429 && !isTranslated && isOwnSubtitlesRefusedOften(failure)) {
            if (!tellSubtitlesRefusedToNetwork(reason) && isUserPick) {
                tellSubtitlesOff(video, reason, true);
            }
        } else {
            tellSubtitlesOff(video, reason, isUserPick);
        }
    }

    /**
     * The video's own subtitles were refused with HTTP 429 now, and SUBTITLE_REFUSALS times or more in the last SUBTITLE_REFUSALS_MS
     * with it: YouTube refuses the network's captions for now, not the video's. Told in the failure as ownSubtitleRefusals.
     */
    private boolean isOwnSubtitlesRefusedOften(PlayerFailure failure) {
        long nowMs = SystemClock.elapsedRealtime();
        mOwnSubtitleRefusals.addLast(nowMs);

        while (!mOwnSubtitleRefusals.isEmpty() && nowMs - mOwnSubtitleRefusals.peekFirst() > SUBTITLE_REFUSALS_MS) {
            mOwnSubtitleRefusals.removeFirst();
        }

        failure.detail("ownSubtitleRefusals", mOwnSubtitleRefusals.size());

        return mOwnSubtitleRefusals.size() >= SUBTITLE_REFUSALS;
    }

    /**
     * The user is told YouTube refuses the network's subtitles for now, with the answer and its host (e.g. "HTTP 429
     * (www.youtube.com)"), once in SUBTITLE_REFUSALS_MS: off for each video they're refused on. AE7JK8ER #6-#14, #17: a signed-out LTE
     * network's own captions refused on five videos in 27 min, the user turning them on again five times on one, a message each video.
     *
     * @return it was told now
     */
    private boolean tellSubtitlesRefusedToNetwork(String reason) {
        long nowMs = SystemClock.elapsedRealtime();
        Context context = getContext();

        if (context == null || isEmbedPlayer() || mSubtitlesRefusedToldMs >= 0 && nowMs - mSubtitlesRefusedToldMs <= SUBTITLE_REFUSALS_MS) {
            return false;
        }

        mSubtitlesRefusedToldMs = nowMs;
        MessageHelpers.showLongMessage(context, context.getString(R.string.msg_subtitles_refused_network, reason));

        return true;
    }

    /**
     * YouTube's translation of the subtitles was refused with HTTP 429 now, and SUBTITLE_REFUSALS times or more in the last
     * SUBTITLE_REFUSALS_MS with it, none loaded since the first of them (see SubtitleLoads#getTranslatedLoadedMs): YouTube refuses the
     * network's translations for now, not the video's. SEQ76YBC: a VPN's translations into German, Russian and Ukrainian refused 14
     * times on five videos, none loaded since the app started, the videos' own subtitles loaded each time.
     */
    private boolean isTranslationsRefusedOften() {
        long nowMs = SystemClock.elapsedRealtime();
        long loadedMs = SubtitleLoads.getTranslatedLoadedMs();
        mTranslationRefusals.addLast(nowMs);

        // Too old, or one loaded after it
        while (!mTranslationRefusals.isEmpty() && (nowMs - mTranslationRefusals.peekFirst() > SUBTITLE_REFUSALS_MS
                || mTranslationRefusals.peekFirst() < loadedMs)) {
            mTranslationRefusals.removeFirst();
        }

        return mTranslationRefusals.size() >= SUBTITLE_REFUSALS;
    }

    /**
     * The user is told YouTube refuses the network's subtitle translations for now, with the answer and its host (e.g. "HTTP 429
     * (www.youtube.com)"), once in SUBTITLE_REFUSALS_MS: the video's own subtitles are shown in their place (see onSubtitleLoadError).
     * Before, it was told once a video, as if each video's translations were refused alone (SEQ76YBC).
     *
     * @return it was told now
     */
    private boolean tellTranslationsRefusedToNetwork(String reason) {
        long nowMs = SystemClock.elapsedRealtime();
        Context context = getContext();

        if (context == null || isEmbedPlayer()
                || mTranslationsRefusedToldMs >= 0 && nowMs - mTranslationsRefusedToldMs <= SUBTITLE_REFUSALS_MS) {
            return false;
        }

        mTranslationsRefusedToldMs = nowMs;
        MessageHelpers.showLongMessage(context, context.getString(R.string.msg_subtitle_translations_refused_network, reason));

        return true;
    }

    /**
     * The video's subtitles that aren't a translation (see SubtitleTrack#isAuto), the first offered: YouTube lists a video's own captions
     * before the translations of them. Null for none.
     */
    @Nullable
    private FormatItem findOriginalSubtitles() {
        List<FormatItem> formats = getPlayer() != null ? getPlayer().getSubtitleFormats() : null;

        if (formats == null) {
            return null;
        }

        for (FormatItem format : formats) {
            if (format != null && !FormatItem.SUBTITLE_NONE.equals(format) && format.getLanguage() != null
                    && !SubtitleTrack.isAuto(format.getLanguage())) {
                return format;
            }
        }

        return null;
    }

    /**
     * The user is told the subtitles shown are the original ones, and why, e.g. "HTTP 429 (www.youtube.com)" (see onSubtitleLoadError):
     * once a video, and each time the user's own pick is refused. SEQ76YBC #34-#35: German picked four times in half a minute, each
     * refused with 429 and the English subtitles shown in its place without a word, the video told already.
     *
     * @param isUserPick the subtitles refused were the user's pick just now (see PlayerCommands#takeUserSubtitles)
     */
    private void tellSubtitlesOriginal(@Nullable Video video, String reason, boolean isUserPick) {
        Context context = getContext();

        if (context == null || video == null || isEmbedPlayer() || !isUserPick && Helpers.equals(video.videoId, mSubtitlesOffToldVideoId)) {
            return;
        }

        mSubtitlesOffToldVideoId = video.videoId;
        MessageHelpers.showLongMessage(context, context.getString(R.string.msg_subtitles_original_for_video, reason));
    }

    /**
     * The user is told the subtitles are off for the video (see disableSubtitlesForVideo), and why when it's known, e.g. "HTTP 429
     * (www.youtube.com)": once a video, and each time the user's own pick is refused. Off without a word, they came back, most likely by
     * the user's CC button, and failed again (EQ82C19S: 86 s, 4 min and 13 s after each of three). Not in a card's preview.
     *
     * @param reason null when it isn't known (e.g. a stall with a subtitle load in flight)
     * @param isUserPick the subtitles refused were the user's pick just now (see PlayerCommands#takeUserSubtitles)
     */
    private void tellSubtitlesOff(@Nullable Video video, @Nullable String reason, boolean isUserPick) {
        Context context = getContext();

        if (context == null || video == null || isEmbedPlayer() || !isUserPick && Helpers.equals(video.videoId, mSubtitlesOffToldVideoId)) {
            return;
        }

        mSubtitlesOffToldVideoId = video.videoId;
        MessageHelpers.showLongMessage(context, reason != null ? context.getString(R.string.msg_subtitles_off_for_video_reason, reason)
                : context.getString(R.string.msg_subtitles_off_for_video));
    }

    private boolean isStreamEnded() {
        if (getPlayer() == null || getVideo() == null) {
            return false;
        }

        return getVideo().isLiveEnd && getPlayer().getDurationMs() > 0
                && getPlayer().getDurationMs() - getPlayer().getPositionMs() < STREAM_END_THRESHOLD_MS;
    }

    /**
     * A live stream stalls, or fails to load, close to the end of its timeline: it may have ended while it played. Its metadata knows
     * (see Video#sync): that is read at the first and a minute after, while the fix below goes on. A stream the server calls live
     * isn't touched. Once its stream ended, its reloads load segments past the end that 404 and stall again, 7 failures and 3 minutes in
     * FVNAAYZD #29–#35, and what the video's metadata said was only read again once a reload had loaded it, as in #9 and #10 (21 s).
     * Checked as it buffers too, before a stall is called (see checkLiveHeadEnd).
     *
     * @param failure of the stall or the error, null for a check as it buffers
     */
    private void checkLiveEnd(@Nullable PlayerFailure failure) {
        Video video = getVideo();

        if (video == null || getPlayer() == null || !video.isLive || video.isLiveEnd) {
            return;
        }

        long durationMs = getPlayer().getDurationMs();

        // A live stream stalling at its head is a connection's, not an end: only the last minutes of its timeline are checked
        if (durationMs <= 0 || durationMs - getPlayer().getPositionMs() >= STREAM_END_THRESHOLD_MS) {
            return;
        }

        long nowMs = SystemClock.elapsedRealtime();

        boolean isCheckedLately = Helpers.equals(video.videoId, mLiveEndCheckVideoId)
                && nowMs - mLiveEndCheckTimeMs < getLiveEndCheckMs();

        // Checked as it buffered, the stall's check is made all the same, once: the metadata says it ended some time after the media
        // stops (RFH1606Q #109: at the 20 s stall), and the early "live" would have put the next check off a minute
        if (isCheckedLately && !(failure != null && mIsLiveEndCheckEarly)) {
            // Checked lately: the metadata said it's live, or hasn't come yet
            if (failure != null) {
                failure.detail("liveEndCheckedMsAgo", nowMs - mLiveEndCheckTimeMs);
            }

            return;
        }

        mLiveEndCheckVideoId = video.videoId;
        mLiveEndCheckTimeMs = nowMs;
        mIsLiveEndCheckEarly = failure == null;

        if (failure != null) {
            failure.action("live_end_check");
        } else {
            Log.d(TAG, "A live stream buffers near its end, its server waiting for the head: its end is checked");
        }

        loadMetadata(video, metadata -> onLiveEndChecked(video, metadata));
    }

    /**
     * How often a live stream's end is looked for: more often while it stands at its head (see LIVE_STAND_END_CHECK_MS)
     */
    private long getLiveEndCheckMs() {
        long bufferingMs = getBufferingMs();

        return bufferingMs >= 0 && bufferingMs < LIVE_STAND_CHECKS_MS && LiveHeadWaits.countWithin(LIVE_HEAD_WAIT_WINDOW_MS) > 0
                ? LIVE_STAND_END_CHECK_MS : LIVE_END_CHECK_MS;
    }

    /**
     * Not the player's own metadata load: a test's
     */
    void loadMetadata(Video video, MediaServiceManager.OnMetadata onMetadata) {
        // A load of its own: MediaServiceManager's are one at a time, a check as it buffers would drop a video menu's (e.g. a like's),
        // and a menu opened would drop the check
        RxHelper.disposeActions(mLiveEndMetadataAction);
        MediaItemService service = YouTubeServiceManager.instance().getMediaItemService();
        Observable<MediaItemMetadata> observable = video.mediaItem != null ? service.getMetadataObserve(video.mediaItem)
                : service.getMetadataObserve(video.videoId, video.getPlaylistId(), video.playlistIndex, video.playlistParams);
        mLiveEndMetadataAction = observable.subscribe(onMetadata::onMetadata,
                error -> Log.e(TAG, "The live end's metadata: %s", error.getMessage()));
    }

    /**
     * The metadata of a live stream that stalled near its end (see checkLiveEnd): not live any more, it ended, and the reload asked for
     * is of a stream with nothing left to play
     */
    private void onLiveEndChecked(Video video, @Nullable MediaItemMetadata metadata) {
        if (metadata == null || metadata.isLive() || getPlayer() == null || getVideo() != video) {
            return;
        }

        video.isLiveEnd = true;
        Log.d(TAG, "The live stream ended: " + video.videoId);

        if (mVideoLoaderController != null) {
            mVideoLoaderController.cancelPendingFixes();
        }

        VideoStateController stateController = getController(VideoStateController.class);

        if (stateController != null) {
            stateController.onLiveEnded(video);
        }

        getMainController().onPlayEnd();
    }

    /**
     * A video (not a live stream) that played, stalled or failed at its end: it ended. One that never played is stuck at its start
     *
     * @param thresholdMs what's left of it at most: of a short video, a tenth of it, VIDEO_END_THRESHOLD_MS at least (a 6 s clip that
     *                    failed 1.5 s in hasn't ended)
     */
    private boolean isAtVideoEnd(long thresholdMs) {
        if (getPlayer() == null || getVideo() == null || getVideo().isLive || !mBufferingDetector.isPlayable()) {
            return false;
        }

        long durationMs = getPlayer().getDurationMs();
        long endMs = Math.max(VIDEO_END_THRESHOLD_MS, Math.min(thresholdMs, durationMs / 10));

        return durationMs > 0 && durationMs - getPlayer().getPositionMs() < endMs;
    }

    /**
     * The server holds back the media for the attestation (see isAttestationPending): pending past its grace period, or the video's
     * wall lap goes on (see countWallSwitch), a reload's pending being new. Within the grace period it still sends: what fails then
     * isn't the wall, and a switch would be for every video after it, IOS's being always pending (PENDING_MISSING).
     */
    private boolean isAtAttestationWall() {
        Video video = getVideo();

        if (video == null || video.videoId == null || !isAttestationPending()) {
            return false;
        }

        boolean isInLap = video.videoId.equals(mWallVideoId) && SystemClock.elapsedRealtime() - mWallSwitchMs <= WALL_LAP_GAP_MS;

        return isInLap || ProtectionStatuses.getPendingMs(video.videoId, mSourceChangedMs) >= ATTESTATION_GRACE_MS;
    }

    /**
     * The video streams over SABR, and the server's last word on its poToken, since the source opened, is that the attestation is
     * pending (see ProtectionStatuses). Over another protocol, or told before, that word was of a stream before (e.g. the client
     * switched to VISIONOS's DASH, or to another SABR client whose requests got no answer yet).
     */
    private boolean isAttestationPending() {
        Video video = getVideo();

        return video != null && PlayerFailure.PROTOCOL_SABR.equals(mVideoLoaderController.getFormatProtocol())
                && ProtectionStatuses.isAttestationPending(video.videoId, mSourceChangedMs);
    }

    private boolean isOfflineVideo() {
        if (getPlayer() == null || getVideo() == null) {
            return false;
        }

        return !getVideo().isLive && !getVideo().isLiveEnd;
    }

    /**
     * Of a live stream's stall, after FormatAttempts#addStallDetails: how far behind the end of its window the playback is
     * (liveEndBehindMs), how far behind it its video is loaded to (liveLoadBehindMs: where its last segment loaded ends), and how much
     * video the loads still in flight have brought past that (inFlightVideoMs: what the video track has buffered past the position, see
     * VideoBuffer, less what its loads that finished cover). A request held at the stream's head and one that crawls behind it read
     * alike by their bytes: XZ10DNFN #1's response, 16.8 s in flight at 563 kbps, was 16 s behind the end with 12 s of media there
     * to send, PTVE2AZS #1's 6.2 s in flight was 4 s behind it, and neither record said so. The health failure's own durationMs is the
     * player's window (48 h of SABR), not the stream's end.
     */
    private void addLiveStallDetails(PlayerFailure failure, long positionMs) {
        if (!isLiveStream()) {
            return;
        }

        // What it asked for lately and of whom, where its server's head was as it began to wait, and what it waited for
        failure.detail("liveRequests", LoadsInFlight.describeLately());
        long sinceMs = mBufferingSinceMs >= 0 ? mBufferingSinceMs : SystemClock.elapsedRealtime() - LIVE_HEAD_WAIT_WINDOW_MS;
        LiveHeadWaits.addHeadDetails(failure, sinceMs, true);
        LiveHeadWaits.addHeadDetails(failure, sinceMs, false);
        failure.detail("liveWaits", LiveHeadWaits.describeSince(sinceMs));

        long liveEndMs = getPlayer().getDurationMs();

        if (liveEndMs <= 0 || positionMs < 0) {
            return;
        }

        long behindMs = liveEndMs - positionMs;
        failure.detail("liveEndBehindMs", behindMs);
        Object loadedAhead = failure.getDetail("videoLoadedAheadMs");

        if (!(loadedAhead instanceof Number)) {
            return;
        }

        long loadedAheadMs = ((Number) loadedAhead).longValue();
        failure.detail("liveLoadBehindMs", behindMs - loadedAheadMs);
        long bufferedAheadMs = VideoBuffer.getAheadMs();

        if (bufferedAheadMs >= 0) {
            failure.detail("inFlightVideoMs", Math.max(0, bufferedAheadMs - Math.max(0, loadedAheadMs)));
        }
    }

    /**
     * A live stream that goes on, in a player: not one that ended
     */
    private boolean isLiveStream() {
        Video video = getVideo();

        return getPlayer() != null && video != null && video.isLive && !video.isLiveEnd;
    }

    /**
     * The live stream's server told of a wait for the head lately (see LiveHeadWaits). FIX (fork): for the video (the sound, with it off).
     * The sound's loads keep up on a line too slow for the video's quality, and its waits at the head kept that from being lowered.
     */
    private boolean isLiveHeadToldLately() {
        return LiveHeadWaits.countWithin(getPlayerData().isVideoOff() ? C.TRACK_TYPE_AUDIO : C.TRACK_TYPE_VIDEO, LIVE_HEAD_WAIT_WINDOW_MS) > 0;
    }

    /**
     * A live stream played LIVE_BEHIND_HEAD_MS or more behind the end of its window, its server not telling of a wait for the head lately
     * (see LiveHeadWaits): what it loads is there already
     */
    private boolean isLiveBehindHead() {
        Video video = getVideo();

        if (getPlayer() == null || video == null || !video.isLive || video.isLiveEnd) {
            return false;
        }

        long durationMs = getPlayer().getDurationMs();
        long positionMs = getPlayer().getPositionMs();

        return durationMs > 0 && positionMs >= 0 && durationMs - positionMs >= getLiveBehindHeadMs()
                && !isLiveHeadToldLately() && getLiveAdHold() == null;
    }

    /**
     * A live stream played behind its live buffer (LiveEdge's threshold or more behind the end of its window), its server not telling of
     * a wait for the head lately (see LiveHeadWaits): what it waits for was made already, whatever its video is loaded to (unlike
     * #isLiveLoadedBehindPlayhead, which needs that known). On the emulator (2026-12-20, 4xDzrJKXOOY throttled to 250 kbps) a long stall
     * 48 s behind its end, just after a lowering whose format had loaded no segment yet, read as neither and was reloaded at the same
     * size.
     */
    private boolean isLiveBehindLiveBuffer() {
        Video video = getVideo();

        if (getPlayer() == null || video == null || !video.isLive || video.isLiveEnd) {
            return false;
        }

        long durationMs = getPlayer().getDurationMs();
        long positionMs = getPlayer().getPositionMs();

        return durationMs > 0 && positionMs >= 0
                && durationMs - positionMs >= LiveEdge.getThresholdMs(getPlayerTweaksData().getLiveBufferMs(), durationMs)
                && !isLiveHeadToldLately() && getLiveAdHold() == null;
    }

    private static boolean isDropsLongAfterReport(PlayerFailure failure) {
        Object againAfterMs = failure.getDetail("dropsAgainAfterMs");

        return againAfterMs instanceof Number && ((Number) againAfterMs).longValue() > PlaybackHealth.DROPS_AGAIN_MS;
    }

    /**
     * A live stream whose video is loaded no further than the playhead (the stall's videoLoadedAheadMs, see
     * FormatAttempts#addStallDetails: where its last segment loaded ends), its server not telling of a wait for the head lately (see
     * LiveHeadWaits). The playhead is behind the end of the stream, so what it waits for was made already, however near the end it
     * plays: its loads aren't paced by the stream, and ones slower than it plays are the connection's (see onHealthFailure). Not one
     * loaded past the playhead: PTVE2AZS #1, played 4 s behind its end with 1.7 s of video loaded ahead, waited for the stream itself,
     * and nothing lower comes sooner. False when where the video is loaded to isn't known.
     */
    private boolean isLiveLoadedBehindPlayhead(PlayerFailure failure) {
        Video video = getVideo();

        if (getPlayer() == null || video == null || !video.isLive || video.isLiveEnd) {
            return false;
        }

        Object loadedAheadMs = failure.getDetail("videoLoadedAheadMs");

        return loadedAheadMs instanceof Number && ((Number) loadedAheadMs).longValue() <= 0
                && !isLiveHeadToldLately() && getLiveAdHold() == null;
    }

    /**
     * The video format failed its decoder, and it's bigger than any decoder of its type declares (see
     * TrackSelectorUtil#isSizeBeyondDecoder): the biggest one of its codec that a decoder declares plays, for this video only, at its
     * first error, and the user is told. 2VBBTSYQ #3, #4, #7-#12: 8K AV1 picked on a decoder that declares 4096x2304 died, was tried
     * again and died again, then the video went on in AVC 1080p on a TV that had just played it in 4K AV1. Not one that played
     * DECODED_PLAYED_MS: its decoder does more than it declares.
     * <p>
     * NOTE: Applied with restartEngine() (see applyDecoderErrorFallback)
     *
     * @return false when there's none, or the format is no bigger than what's declared
     */
    private boolean applyDeclaredSizeFallback(@Nullable Format failed, PlayerFailure failure) {
        List<FormatItem> videoFormats = getPlayer() != null ? getPlayer().getVideoFormats() : null;

        if (videoFormats == null || !TrackSelectorUtil.isSizeBeyondDecoder(failed) || FormatAttempts.getPlayedMs() >= DECODED_PLAYED_MS) {
            return false;
        }

        FormatItem playing = getPlayer().getVideoFormat();
        FormatItem declared = null;

        for (FormatItem item : videoFormats) {
            Format format = getTrackFormat(item);

            if (format == null || !Helpers.equals(format.sampleMimeType, failed.sampleMimeType) || getCodecName(item) == null
                    || TrackSelectorUtil.isSizeBeyondDecoder(format) || TrackSelectorUtil.isFrameRateBeyondDecoder(format)) {
                continue;
            }

            int size = Math.max(item.getWidth(), item.getHeight());
            int declaredSize = declared != null ? Math.max(declared.getWidth(), declared.getHeight()) : 0;
            // Of a size, the one in the dynamic range that played
            boolean isOfRange = playing != null && declared != null && size == declaredSize && isHdr(item) == isHdr(playing)
                    && isHdr(declared) != isHdr(playing);

            if (size > 0 && size < Math.max(failed.width, failed.height) && (size > declaredSize || isOfRange)) {
                declared = item;
            }
        }

        if (declared == null) {
            return false;
        }

        // In its range too: a video in HDR may have its AV1 in HDR only (2VBBTSYQ's, from 4K down), and a limit by the codec's name alone
        // takes the SDR formats only, so VP9 in SDR would play for the 4K AV1 that played before. SDR when no hardware decodes its HDR.
        boolean isInHdr = isHdr(declared) && !Utils.isHdrUndecodable(declared.getTrack());
        String codec = isInHdr ? TrackSelectorUtil.codecNameHdr(declared.getTrack().format.codecs) : getCodecName(declared);
        // The fps is a limit, so 30 fps videos match too
        FormatItem limit = ExoFormatItem.fromVideoSpec(String.format(Locale.US, "%d,%d,%d,%s", declared.getWidth(), declared.getHeight(),
                60, codec), false);

        if (limit == null) {
            return false;
        }

        mVideoFallback = limit;
        getPlayerData().setTempVideoFormat(limit);
        failure.action("declared_size:" + getQualityName(declared, false));
        Context context = getContext();

        if (context != null && !isEmbedPlayer()) {
            MessageHelpers.showLongMessage(context, context.getString(R.string.msg_size_beyond_decoder,
                    TrackSelectorUtil.getQualityHeight(failed.width, failed.height) + "p", getQualityName(declared, false)));
        }

        return true;
    }

    /**
     * NOTE: Applied with restartEngine(). reloadVideo() resets the temp formats, so a reload of the same video applies it again
     * (see onNewVideo).
     */
    private FormatItem applyDecoderErrorFallback(DecoderErrorException error) {
        FormatItem fallback = null;

        if (error.trackType == C.TRACK_TYPE_VIDEO) {
            fallback = DecoderErrorFallback.getVideoFormat(error.format);

            if (fallback != null) {
                mVideoFallback = fallback;
                getPlayerData().setTempVideoFormat(fallback);
            }
        } else if (error.trackType == C.TRACK_TYPE_AUDIO) {
            fallback = applyAudioFallback(error.format);
        }

        // Null: nothing left to fall back to, the restart is all there is
        Log.e(TAG, "Decoder error fallback: %s", fallback != null ? fallback.getTrack().format : null);

        return fallback;
    }

    /**
     * AAC in the language of the failed track for the video in mDecoderErrorVideoId, unless the failed format is AAC already.<br/>
     * NOTE: Applied with restartEngine() (see applyDecoderErrorFallback).
     */
    private FormatItem applyAudioFallback(Format failed) {
        FormatItem audioFormat = getPlayerData().getFormat(FormatItem.TYPE_AUDIO);
        // The language of the failed track: the format picked for this video isn't saved
        String language = failed != null && failed.language != null ? failed.language
                : audioFormat != null ? audioFormat.getLanguage() : null;
        FormatItem fallback = DecoderErrorFallback.getAudioFormat(failed, language);

        if (fallback != null) {
            mAudioFallback = fallback;
            getPlayerData().setTempAudioFormat(fallback);
        }

        return fallback;
    }

    /**
     * Refused again with no AudioTrack of the app's open, and no other audio format to try: it's the device's, not the app's memory.
     * A Shield refused every 44.1 kHz track for 20 minutes and more, a new process's first one too, and played again once the
     * device was restarted (FARAJV5R #40–#41: a process 110 s old, the device booted at 07:53:57; #104: booted 23 s after it;
     * 9M6NBWN7: a process 18.7 s old). Or by itself, twice in one boot, once after 93 minutes (57S0RKB8). No restart of the player
     * helps: the user is told once what to do, and the player is left as it is while a track is checked for, with a wait growing across
     * the videos up to 30 s. The engine is restarted once the device builds one. 57S0RKB8 #1-#52: it was restarted at each try, 186
     * times in those 93 minutes, each with a new decoder, both inits, 1.3 MB of video and 0.2 s of picture, for what one track tells.
     */
    private void applyDeviceAudioRefusal(AudioSink.InitializationException refusal, PlayerFailure failure) {
        failure.action("device_audio_refused");

        if (!mIsAudioRefusedByDevice) {
            mIsAudioRefusedByDevice = true;
            MessageHelpers.showLongMessage(getContext(), R.string.msg_device_refuses_audio);
        }

        if (getPlayer() != null && getContext() != null) {
            // In place of the error's title: what the user can do about it. Held, till it plays again or another video opens (see
            // releaseStopTitle): set as a plain title, each engine restart's metadata put the video's title back a second or two
            // after it (14KKKM13 12:28:12, its metadata loaded at 12:28:14), and the toast is once a process. The user restarted the
            // app, not the device, 4 and 10 minutes after being told (5P95ZQRE, 9XQKDDTC's process).
            holdStopTitle(getContext().getString(R.string.msg_device_refuses_audio));
        }

        mRefusedTrack = refusal;
        long delayMs = mDeviceAudioRetries.next(DEVICE_AUDIO_RETRY_KEY);
        failure.action(delayed("audio_check", delayMs));
        Utils.postDelayed(mCheckDeviceAudio, delayMs);
    }

    /**
     * Whether the device builds a track like the one it refused (see applyDeviceAudioRefusal): the engine is restarted if it does, and
     * one is checked for again later if not. Off the main thread, as the device can take long to refuse one.
     */
    private void checkDeviceAudio() {
        AudioSink.InitializationException refusal = mRefusedTrack;

        if (refusal == null) {
            return;
        }

        RxHelper.execute(
                RxHelper.fromCallable(() -> AudioOutputProbe.isTrackBuilt(refusal.sampleRate, refusal.channelConfig, refusal.bufferSize)),
                isBuilt -> onDeviceAudioChecked(refusal, isBuilt),
                error -> onDeviceAudioChecked(refusal, false)
        );
    }

    private void onDeviceAudioChecked(AudioSink.InitializationException refusal, boolean isBuilt) {
        // Another video, a restart or the player's end came first (see stopDeviceAudioCheck)
        if (mRefusedTrack != refusal || getPlayer() == null) {
            return;
        }

        if (!isBuilt) {
            Utils.postDelayed(mCheckDeviceAudio, mDeviceAudioRetries.next(DEVICE_AUDIO_RETRY_KEY));
            return;
        }

        Log.d(TAG, "The device builds an AudioTrack again: restarting the engine");
        mRefusedTrack = null;
        mVideoLoaderController.restartEngine(0, REASON_DEVICE_AUDIO_BACK);
    }

    /**
     * What it was for is gone: another video, a reload, the engine made again, or the player closed
     */
    private void stopDeviceAudioCheck() {
        mRefusedTrack = null;
        Utils.removeCallbacks(mCheckDeviceAudio);
    }

    /**
     * Why an AudioTrack refused with none of the app's open is the device's at its first refusal (see applyEngineErrorAction): "probe"
     * when the probe's own tracks were all refused too, every rate, config and output it tried (see AudioOutputProbe); "boot" when the
     * device refused one before this one since it booted, and none was built between (see AudioTracksSinceBoot#isRefusing), e.g. in
     * the app's process before. Null for neither: once, it may be the app's own (a seek briefly holds two tracks). GCGHXXNM #1: the
     * probe refused 44.1 kHz, 48 kHz, the player's config, low-latency and float with 0 tracks of the app's open; 5P95ZQRE #1: a new
     * process's first track, refused in the boot GCGHXXNM's were, 247 built before the boot's first refusal and none since.
     */
    @Nullable
    private static String getDeviceRefusalSign(@Nullable JSONObject audioOutput) {
        if (isEveryProbeTrackRefused(audioOutput)) {
            return "probe";
        }

        // This one is counted already: the player is told of it after (see AudioTrackCounts#onFailed)
        return AudioTracksSinceBoot.isRefusing() ? "boot" : null;
    }

    /**
     * Each track the probe tried was refused (see AudioOutputProbe#probe: "track44100", "trackAsPlayer"…), and it tried one at least.
     * False for a probe that failed on its way (its "error"): what it would have told isn't known.
     */
    private static boolean isEveryProbeTrackRefused(@Nullable JSONObject audioOutput) {
        if (audioOutput == null || audioOutput.has("error")) {
            return false;
        }

        int refused = 0;
        Iterator<String> keys = audioOutput.keys();

        while (keys.hasNext()) {
            String key = keys.next();

            if (!key.startsWith("track")) {
                continue;
            }

            if (!"refused".equals(audioOutput.optString(key))) {
                return false;
            }

            refused++;
        }

        return refused > 0;
    }

    /**
     * For the failure's actions, e.g. "avc1"
     */
    private static String getFallbackName(FormatItem fallback) {
        Format format = fallback != null && fallback.getTrack() != null ? fallback.getTrack().format : null;

        if (format == null) {
            return "none";
        }

        return format.codecs != null ? format.codecs : String.valueOf(format.sampleMimeType);
    }

    /**
     * The video, where the player is at, its formats and where they're from
     */
    private PlayerFailure newFailure(String kind) {
        Video video = getVideo();
        PlayerFailure failure = PlayerFailure.create(getContext(), kind).video(video).embed(isEmbedPlayer());

        if (video == null) {
            // None at hand, e.g. the player is gone: the one the formats tried are of (DMQEWB9B #1 had no video ID at all)
            failure.videoId(FormatAttempts.getVideoId());
        }

        if (mVideoLoaderController != null) {
            failure.source(mVideoLoaderController.getFormatClient(), mVideoLoaderController.getFormatProtocol());
            mVideoLoaderController.addPickedClient(failure);
        }

        // Its streams fetched again while it played, lately (see StreamRefreshes)
        StreamRefreshes.addDetails(failure, video != null ? video.videoId : FormatAttempts.getVideoId());

        if (getPlayer() != null) {
            failure.playback(getPlayer().getPositionMs(), getPlayer().getDurationMs(), mBufferingDetector.isPlayable());

            try {
                // The player's are the video before's till this one's reached it (e.g. its fetch failed)
                if (mVideoLoaderController == null || mVideoLoaderController.isFormatOfVideo()) {
                    failure.formats(getPlayer().getVideoFormat(), getPlayer().getAudioFormat());
                }
            } catch (RuntimeException e) {
                // The engine may be released already: the fix goes on without them
                Log.e(TAG, "Can't read the formats of the failure: %s", e.getMessage());
            }
        }

        return failure;
    }

    private void reapplyDecoderErrorFallback() {
        if (mVideoFallback != null) {
            getPlayerData().setTempVideoFormat(mVideoFallback);
        }

        if (mAudioFallback != null) {
            getPlayerData().setTempAudioFormat(mAudioFallback);
        }
    }

    /**
     * NOTE: The bug. Avoid calling reloadVideo() after lowering the quality.<br/>
     * This will change current format to 'Disabled'. Do reloadEngine() instead.
     */
    private boolean lowerVideoQuality() {
        return lowerVideoQuality(Integer.MAX_VALUE);
    }

    /**
     * See lowerVideoQuality(): the biggest size down that's no bigger than the one given (e.g. the display's), at once
     *
     * @param maxSize the longest side's, e.g. 1280 for 720p
     */
    private boolean lowerVideoQuality(int maxSize) {
        return lowerVideoFormat(maxSize) != null;
    }

    /**
     * See lowerVideoQuality(): the connection is too slow for the format (see FormatAttempts#isTooSlow), the biggest size down whose
     * bitrate it keeps up with, down to the user's minimum (see PlayerData#getMinVideoHeight), not the next size down. 38SJBX4C #1: a 4K
     * VP9 stalled at 479 kbps, was lowered to 1440p (8.9 Mbps, still ~18 times the connection), and the reload's first video chunk was
     * still loading 18.4 s in when the user left. The next size down when the bitrate it keeps up with isn't known.
     */
    private boolean lowerVideoQualityToThroughput() {
        return lowerVideoFormatToThroughput() != null;
    }

    /**
     * See lowerVideoQualityToThroughput()
     *
     * @return the format of the size down picked, of the stream's list, null for none
     */
    @Nullable
    private FormatItem lowerVideoFormatToThroughput() {
        boolean isAutoStep = isAutoStep();
        FormatItem lower = isAutoStep ? lowerVideoFormat(Integer.MAX_VALUE, -1, true)
                : lowerVideoFormat(Integer.MAX_VALUE, FormatAttempts.getKeptUpKbps(), false);

        // Else told by its own message (see #tellLoweredForLine)
        if (lower != null && isAutoStep) {
            tellLoweredForBuffering(lower);
        }

        return lower;
    }

    /**
     * The Auto preset (see AutoQuality): one size down, unless the line is far too slow to play at all. Not for the next videos, and
     * back up as the line keeps up (see #checkRaise).
     */
    private boolean isAutoStep() {
        return isAutoRequested() && !FormatAttempts.isFarTooSlow();
    }

    /**
     * The Auto preset is asked for (see AutoQuality), whatever plays for this video
     */
    private boolean isAutoRequested() {
        return !getPlayerData().isVideoOff() && AutoQuality.isAuto(getPlayerData().getFormat(FormatItem.TYPE_VIDEO));
    }

    /**
     * E.g. "Buffering: lowered to 1440p". Not a card's preview.
     */
    private void tellLoweredForBuffering(FormatItem lower) {
        Context context = getContext();

        if (context == null || isEmbedPlayer()) {
            return;
        }

        int fps = Math.round(lower.getFrameRate());
        String quality = getQualityHeight(lower) + "p" + (fps > 30 ? fps : "");
        MessageHelpers.showLongMessage(context, context.getString(R.string.msg_lowered_for_buffering, quality));
    }

    /**
     * The format lowered to (see lowerVideoFormat, which keeps its limit for the video's reloads) is played in the player that plays, as
     * #applyDisplaySizeLowering does: the playback's health failures come while it plays, its engine needs no restart. Not after a long
     * stall: its player has stood for 20 s, its connections may hang, and an engine restart makes new ones.
     */
    private void setLowerFormat(FormatItem lower) {
        if (getPlayer() == null) {
            return;
        }

        // The app's, not a pick of the user's made a moment before: 0MN3HFCF #2's lowering read "user_selected"
        FormatAttempts.onSelected(FormatAttempts.REASON_LOWERED);
        PlayerCommands.onFormat(PlayerCommands.SOURCE_APP, FormatAttempts.REASON_LOWERED, lower, getPlayer().getPositionMs());
        getPlayer().setFormat(lower);
        // What it buffered so far was of the format it leaves, answered by this: the switch's own rebuffer isn't added to it.
        // 9WYQHBKT #2: a 19.1 s stall was answered by lowering the quality, and the switch's 0.9 s of buffering made the 20 s of a
        // long stall (see BufferingDetector), reloading a video that had just begun to play again.
        boolean isBuffering = getPlayer().getPlayWhenReady() && !getPlayer().isPlaying();
        mBufferingDetector.reset();

        if (isBuffering) {
            mBufferingDetector.onStartBuffering();
        }
    }

    /**
     * See lowerVideoQuality(int)
     *
     * @return the format of the size down picked, of the stream's list, null for none
     */
    @Nullable
    private FormatItem lowerVideoFormat(int maxSize) {
        return lowerVideoFormat(maxSize, -1, false);
    }

    /**
     * See lowerVideoQuality(int), #lowerVideoQualityToThroughput
     *
     * @param keptUpKbps the bitrate the connection keeps up with, -1 for the next size down whatever it is
     * @param isAutoStep the Auto preset's step (see #lowerVideoFormatToThroughput): the next size down to the user's minimum, not 720p
     * @return the format of the size down picked, of the stream's list, null for none
     */
    @Nullable
    private FormatItem lowerVideoFormat(int maxSize, long keptUpKbps, boolean isAutoStep) {
        Lowering lowering = findLowering(maxSize, keptUpKbps, isAutoStep);

        if (lowering == null) {
            return null;
        }

        // This helps to persist the format between engine restart
        getPlayerData().setTempVideoFormat(lowering.limit);
        // And a reload of the video (see onNewVideo). Till another video.
        mVideoFallback = lowering.limit;

        if (keptUpKbps > 0) {
            noteLineStall(lowering.from);
            tellLoweredForLine(lowering, keptUpKbps);
        }

        // FIX (fork): a short slowdown held the Auto preset's lowering for the rest of the video: raised again, though never a cap
        if (isAutoStep || keptUpKbps > 0 && (isAutoRequested() || rememberLineCap(lowering, keptUpKbps))) {
            noteLoweredForLine(lowering.from, lowering.limit);
        }

        return lowering.lower;
    }

    /**
     * A format to go down to (see #findLowering)
     */
    private static final class Lowering {
        /**
         * The one playing, and the one of the stream's list below it
         */
        final FormatItem from;
        final FormatItem lower;
        /**
         * What the videos are limited to for it (see ExoFormatItem#fromVideoSpec)
         */
        final String spec;
        final FormatItem limit;

        Lowering(FormatItem from, FormatItem lower, String spec, FormatItem limit) {
            this.from = from;
            this.lower = lower;
            this.spec = spec;
            this.limit = limit;
        }
    }

    /**
     * The line's: the next videos start no higher for a while (see applyLineCap), longer on a line far below the format or slow again and
     * again, and in the runs after this one too (see LineCaps). Not below the user's minimum, which holds for them. Not under the Auto
     * preset: the next video starts at its best again.
     *
     * @return whether it's kept
     */
    private boolean rememberLineCap(Lowering lowering, long keptUpKbps) {
        if (isAutoRequested()) {
            return false;
        }

        if (isBelowMinimumAllowed() && getQualityHeight(lowering.lower) < getPlayerData().getMinVideoHeight()) {
            return false;
        }

        int bitrate = getBitrate(lowering.from);
        setLineCap(lowering.limit, lowering.spec, bitrate > 0 && keptUpKbps < bitrate / 1_000.0 * LINE_CAP_FAR_BELOW);

        return true;
    }

    /**
     * @param spec the limit, as ExoFormatItem#fromVideoSpec reads it
     * @param isFarBelow the line is far below what it was too slow for: the cap holds longer
     */
    private void setLineCap(FormatItem limit, String spec, boolean isFarBelow) {
        mLineCap = limit;
        mLineCapMs = SystemClock.elapsedRealtime();
        Context context = getContext();
        String network = context != null ? DeviceCapabilities.getNetworkTransport(context) : null;
        mLineCapKeepMs = LineCaps.countSlowdown(context, network) >= LINE_CAP_DAY_SLOWDOWNS ? LINE_CAP_DAY_MS
                : isFarBelow || isLoweredForLineLately() ? LINE_CAP_LONG_MS : LINE_CAP_MS;
        LineCaps.remember(context, spec, mLineCapKeepMs, network);
    }

    /**
     * The video plays lower than asked for, the line too slow for its format: told once a video, with the line's speed, what the format
     * needs and the size that plays now. C933VEE6 #1, #4: lowered without a word, the user put 4K back within a minute, and changed the
     * network engine five times. Not below the user's minimum: that's told by its own message (see #onTooSlowForMinimum).
     */
    private void tellLoweredForLine(Lowering lowering, long keptUpKbps) {
        Video video = getVideo();
        Context context = getContext();

        if (video == null || context == null || isEmbedPlayer() || Helpers.equals(video.videoId, mLoweredToldVideoId)
                || isBelowMinimumAllowed() && getQualityHeight(lowering.lower) < getPlayerData().getMinVideoHeight()) {
            return;
        }

        mLoweredToldVideoId = video.videoId;
        // Of the video at 1x, as the line's speed is told
        long neededKbps = Math.round(FormatAttempts.getNeededKbps() / Math.max(0.1f, getSpeed()));
        neededKbps = neededKbps > keptUpKbps ? neededKbps : getBitrate(lowering.from) / 1_000;
        boolean isSameSize = getQualityHeight(lowering.from) == getQualityHeight(lowering.lower);
        String from = getQualityName(lowering.from, isSameSize);
        MessageHelpers.showLongMessage(context, context.getString(R.string.msg_playing_below_minimum, formatMbps(keptUpKbps),
                neededKbps > keptUpKbps ? from + " (" + formatMbps(neededKbps) + ")" : from, getQualityName(lowering.lower, isSameSize)));
    }

    /**
     * E.g. "1080p", "1080p60" with its frame rate
     */
    private static String getQualityName(FormatItem format, boolean hasFrameRate) {
        return getQualityHeight(format) + "p" + (hasFrameRate && format.getFrameRate() > 0 ? Math.round(format.getFrameRate()) : "");
    }

    /**
     * The line was too slow for the format in this video: it was lowered from it, or the user was told so
     */
    private void noteLineStall(@Nullable FormatItem format) {
        Video video = getVideo();

        if (video == null || video.videoId == null || format == null || isEmbedPlayer()) {
            return;
        }

        if (!video.videoId.equals(mLineStallVideoId) || mLineStalled == null || isBelowFormat(mLineStalled, format)) {
            mLineStallVideoId = video.videoId;
            mLineStalled = format;
        }
    }

    /**
     * The user picked a format smaller than the one the line was too slow for in this video, or while the line's cap was on, and smaller
     * than what every video is asked for: it's the next videos' cap, as a lowering of the app's is (see #applyLineCap). With a preset
     * saved a pick holds for one video only, and it let the cap go. C933VEE6 #4-#7, #11-#13: a 4K preset on 1.1-4.5 Mbps, picked down to
     * 1080p by hand in four videos, each next one at 4K again for 11-22 s of standing still; 0HSR38HD, F3J3SVVA the same. Not one below
     * the user's minimum, which holds for the next videos: a cap they have already stays as it is then.
     *
     * @return whether it is: the cap isn't let go
     */
    private boolean capAtPick(@Nullable FormatItem format) {
        Video video = getVideo();

        if (video == null || video.videoId == null || format == null || format.isDefault() || isEmbedPlayer()
                || Math.max(format.getWidth(), format.getHeight()) <= 0) {
            return false;
        }

        boolean isStalled = video.videoId.equals(mLineStallVideoId) && mLineStalled != null;
        boolean isCapOn = mLineCap != null && SystemClock.elapsedRealtime() - mLineCapMs <= mLineCapKeepMs;
        // FIX (fork): the channel's own too, as the lowerings. No cap under the Auto preset (see #applyLineCap).
        FormatItem asked = getPlayerData().getRequestedVideoFormat();

        if (!isStalled && !isCapOn || asked == null || AutoQuality.isAuto(asked) || !isBelowFormat(format, asked) || isStalled && !isBelowFormat(format, mLineStalled)) {
            return false;
        }

        if (getQualityHeight(format) < getPlayerData().getMinVideoHeight()) {
            return isCapOn && isBelowFormat(format, mLineCap);
        }

        // Of the size asked for, its frame rate is what makes it lower
        boolean isSlower = Math.max(format.getWidth(), format.getHeight()) == Math.max(asked.getWidth(), asked.getHeight());
        String spec = String.format(Locale.US, "%d,%d,%d,%s", format.getWidth(), format.getHeight(),
                isSlower ? Math.max(1, Math.round(format.getFrameRate())) : 60, getCodecName(format));
        FormatItem limit = ExoFormatItem.fromVideoSpec(spec, false);

        if (limit == null) {
            return false;
        }

        setLineCap(limit, spec, false);

        return true;
    }

    /**
     * Smaller than the other format, or of its size at a lower frame rate. One with no size (the auto quality) is above all of them.
     */
    private static boolean isBelowFormat(FormatItem format, FormatItem other) {
        int size = Math.max(format.getWidth(), format.getHeight());
        int otherSize = Math.max(other.getWidth(), other.getHeight());

        return otherSize <= 0 || size < otherSize || size == otherSize && format.getFrameRate() < other.getFrameRate() - 1;
    }

    /**
     * The video went one size up, not to what it was lowered from yet (see #checkRaise): the next videos start no higher than that, for as
     * long as the cap held already. Let go there, the next one was asked for at 4K again on a line proven for less: 22V0DZ2T #2-#4,
     * YFVN84HE #1, 8TRPP6JA #2, each stalled within its first minute.
     */
    private void raiseLineCap(String spec, FormatItem limit) {
        if (mLineCap == null || !isBelowFormat(mLineCap, limit)) {
            return;
        }

        mLineCap = limit;
        LineCaps.raise(getContext(), spec);
    }

    /**
     * Stalled again and again on a line hardly faster than the format, and told once the rest of the video was loaded: a lower one is of
     * no use to it, but the next videos start no higher for a while, as after a lowering (action line_cap). D0A9SWZZ #2: three stalls,
     * 6.5 s of 150 s, of a 4K on a line as fast as its bitrate, counted at the video's end. Played again 18 s later, it was 4K again and
     * stalled 14.7 s (#3). Not a format the user picked, nor on a connection that fails.
     *
     * @return whether the video was loaded to its end, nothing else to do for its stalls
     */
    private boolean capAfterEnd(PlayerFailure failure) {
        long durationMs = getPlayer().getDurationMs();

        if (isEmbedPlayer() || durationMs <= 0 || getPlayer().getBufferedPositionMs() < durationMs - LOADED_TO_END_MS) {
            return false;
        }

        // Set when the loads failed on their connection, hang on one or stopped (see isConnectionTooSlow)
        boolean isConnectionFailing = failure.getDetail("loadConnectionError") != null;
        long lineKbps = isConnectionFailing || isFormatPickedForVideo() ? -1 : FormatAttempts.getShortLineKbps(RAISE_MARGIN);
        // As a raise asks of it: a format it keeps up with that many times over
        long keptUpKbps = lineKbps > 0 ? Math.round(lineKbps / RAISE_MARGIN) : -1;
        Lowering lowering = keptUpKbps > 0 ? findLowering(Integer.MAX_VALUE, keptUpKbps, false) : null;

        if (lowering != null && rememberLineCap(lowering, keptUpKbps)) {
            failure.action("line_cap");
        }

        return true;
    }

    /**
     * What a lowering goes down to, nothing changed yet (see #lowerVideoFormat)
     *
     * @return null for nothing lower
     */
    @Nullable
    private Lowering findLowering(int maxSize, long keptUpKbps, boolean isAutoStep) {
        if (getPlayer() == null) {
            return null;
        }

        List<FormatItem> videoFormats = getPlayer().getVideoFormats();
        FormatItem videoFormat = getPlayer().getVideoFormat();

        if (videoFormats == null || videoFormat == null) {
            return null;
        }

        int size = Math.max(videoFormat.getWidth(), videoFormat.getHeight());
        boolean isByThroughput = keptUpKbps > 0;
        // The user's minimum: no lowering goes below it. Before the setting, a lowering for the line's speed went down to 360p, and the
        // user who saw a 4K video go to 360p at its first stall played it at 4K by hand with no stall.
        int minHeight = getMinLoweredHeight(videoFormat);
        // 720p, or the user's minimum when higher: a step down for anything but the line's speed (e.g. a decoder's limit) stops there,
        // and one for the speed tries the same size at a lower frame rate first (see the loop below)
        int fpsFirstHeight = isAutoStep ? minHeight : Math.max(MIN_LOWERED_HEIGHT, minHeight);

        if (getQualityHeight(videoFormat) <= fpsFirstHeight && !isByThroughput) {
            return null;
        }

        String playingCodec = getCodecName(videoFormat);
        int lowerSize = -1;
        FormatItem lower = null;

        if (getQualityHeight(videoFormat) <= fpsFirstHeight) {
            // At 720p or the user's minimum or below already: its own size first, at a lower frame rate (see the loop below)
            lowerSize = size;
            lower = videoFormat;
        } else {
            // The next size down: another codec of the same size wouldn't help. Of it, the codec playing, else the smallest (see
            // findOfSize).
            for (FormatItem format : videoFormats) {
                int formatSize = Math.max(format.getWidth(), format.getHeight());

                if (formatSize > 0 && formatSize < size && formatSize <= maxSize && formatSize > lowerSize) {
                    lowerSize = formatSize;
                }
            }

            // None below the one playing: a format whose size isn't known (-1) isn't it
            if (lowerSize <= 0) {
                return null;
            }

            lower = findOfSize(videoFormats, lowerSize, videoFormat);

            // Below the user's minimum (e.g. the display's size is, see applyDisplaySizeLowering)
            if (lower == null || getQualityHeight(lower) < minHeight) {
                return null;
            }
        }

        boolean isSlower = false;

        // Down to the biggest size whose bitrate the connection keeps up with. From 720p (or the user's minimum when higher) on, the same
        // size at a lower frame rate first, then the size down, the user's minimum the least: YAPGRCMY #109-#110, KWF356ZZ #8, N8TJN6Y6 #2
        // and 6EFMFJ69 #2-#3 stalled at 720p on lines too slow for it (1.5 Mbps against 720p60's 2.3), and were reloaded at 720p each
        // time. The smallest of those when none fits. One whose bitrate isn't known is kept.
        while (isByThroughput && lower != null && isBeyond(lower, keptUpKbps)) {
            if (getQualityHeight(lower) <= fpsFirstHeight) {
                FormatItem slower = findSlowerOfSize(videoFormats, lower, playingCodec);

                if (slower != null) {
                    lower = slower;
                    isSlower = true;
                    continue;
                }
            }

            int nextSize = findNextSizeDown(videoFormats, lowerSize);
            FormatItem next = nextSize > 0 ? findOfSize(videoFormats, nextSize, videoFormat) : null;

            if (next == null || getQualityHeight(next) < minHeight) {
                break;
            }

            lowerSize = nextSize;
            lower = next;
            isSlower = false;
        }

        String codec = getCodecName(lower);

        // Nothing lower than what plays (e.g. 720p at its lowest frame rate already, or nothing below it)
        if (codec == null || lower == videoFormat) {
            return null;
        }

        // A limit, as the decoder error fallback's, not the track: the track list is the stream's, and a reload makes another one. The
        // fps is a limit too, so 30 fps videos match: 60, or the lower frame rate picked at the same size.
        int fps = isSlower ? Math.max(1, Math.round(lower.getFrameRate())) : 60;
        String spec = String.format(Locale.US, "%d,%d,%d,%s", lower.getWidth(), lower.getHeight(), fps, codec);
        FormatItem limit = ExoFormatItem.fromVideoSpec(spec, false);

        return limit != null ? new Lowering(videoFormat, lower, spec, limit) : null;
    }

    /**
     * A video was lowered for the line's speed on this network in the last LINE_LOWERED_AGAIN_MS, in this run or one before
     */
    private boolean isLoweredForLineLately() {
        Context context = getContext();

        if (context == null) {
            return false;
        }

        long agoMs = LineCaps.getLoweredAgoMs(context, DeviceCapabilities.getNetworkTransport(context));

        return agoMs >= 0 && agoMs <= LINE_LOWERED_AGAIN_MS;
    }

    /**
     * Another video opens within mLineCapKeepMs of a lowering for the line's speed (see rememberLineCap): it starts no higher than the
     * format lowered to, in the codec asked for, for this video (as a lowering, see reapplyDecoderErrorFallback). Not when what's asked
     * for is no higher, nor after the user picked a format in the player. 2M97DBJ5: 26 stalls lowered 4K VP9 on a 0.4-20 Mbps line, each
     * for its video, and the next one started at 4K again (11 in 45 min); KWF356ZZ and 26H8MFRP #1 the same.
     */
    private void applyLineCap(@Nullable Video item) {
        mLineCapVideoId = item != null ? item.videoId : null;
        mLineCapAsked = getPlayerData().getRequestedVideoFormat();
        mLineCapLimit = null;
        restoreLineCap();
        FormatItem cap = mLineCap;

        if (cap == null || item == null || SystemClock.elapsedRealtime() - mLineCapMs > mLineCapKeepMs) {
            String cleared = cap == null && item != null ? LineCaps.getCleared(getContext(), LINE_CAP_LONG_MS) : null;

            // Said in the start's record too: it starts at what's asked for, soon after a lowering
            if (cleared != null) {
                VideoStarts.onLineCap(item.videoId, "none, let go by " + cleared);
            }

            clearLineCap(null);
            return;
        }

        FormatItem requested = getPlayerData().getFormat(FormatItem.TYPE_VIDEO);

        // The Auto preset starts each video at its best (see AutoQuality)
        if (requested == null || getPlayerData().isVideoOff() || AutoQuality.isAuto(requested)) {
            return;
        }

        // Below the least a lowering of what's asked for goes to now (the user's minimum, raised since the lowering): over
        if (getQualityHeight(cap) < getMinLoweredHeight(requested)) {
            clearLineCap("the minimum");
            return;
        }

        int capSize = Math.max(cap.getWidth(), cap.getHeight());
        int requestedSize = Math.max(requested.getWidth(), requested.getHeight());
        boolean isHigher = requestedSize <= 0 || requestedSize > capSize
                || (requestedSize == capSize && requested.getFrameRate() > cap.getFrameRate() + 1);

        if (!isHigher) {
            return;
        }

        String codec = getCodecName(requested);
        int fps = Math.max(1, Math.round(cap.getFrameRate()));
        FormatItem limit = ExoFormatItem.fromVideoSpec(String.format(Locale.US, "%d,%d,%d,%s", cap.getWidth(), cap.getHeight(), fps,
                codec != null ? codec : getCodecName(cap)), false);

        if (limit == null) {
            return;
        }

        Log.d(TAG, "Another video soon after a lowering for the line: no higher than %s", limit);
        getPlayerData().setTempVideoFormat(limit);
        mVideoFallback = limit;
        // Raised as the line keeps up, as the video lowered is (see checkRaise): a line that came back doesn't hold the next videos low
        // for the cap's time. Up to what's asked for, any size for the auto quality.
        mRaiseVideoId = item.videoId;
        mRaiseTo = requestedSize > 0 ? requested : ExoFormatItem.fromVideoSpec(String.format(Locale.US, "%d,%d,%d,%s",
                AUTO_RAISE_SIZE, AUTO_RAISE_SIZE, fps, codec != null ? codec : getCodecName(cap)), false);
        mRaisedAtMs = -1;
        mIsRaiseBlocked = false;
        mLineLimit = limit;
        mLineCapLimit = limit;
        mRaiseAfterMs = SystemClock.elapsedRealtime() + RAISE_WAIT_MS;
        // Said in the start's record: a lower format with no reason otherwise (0X2AC3EJ)
        VideoStarts.onLineCap(item.videoId, String.format(Locale.US, "%dp%d %s, lowered %d min ago", getQualityHeight(cap), fps,
                codec != null ? codec : getCodecName(cap), (SystemClock.elapsedRealtime() - mLineCapMs) / 60_000));
    }

    /**
     * FIX (fork): the video's channel is known once its formats come, before they're opened (see PlaybackRules): the cap was looked at by
     * the settings' format till then, and went over a lower one of the channel's, or its Auto preset. Once a video, by the first formats
     * that tell the channel. Not over another limit (e.g. a lowering since), nor a pick.
     */
    void onChannelKnown() {
        Video video = getVideo();
        FormatItem asked = getPlayerData().getRequestedVideoFormat();

        if (video == null || video.videoId == null || !video.videoId.equals(mLineCapVideoId)
                || PlaybackRules.instance(getContext()).getChannelId() == null) {
            return;
        }

        mLineCapVideoId = null;

        if (Helpers.equals(asked, mLineCapAsked)) {
            return;
        }

        FormatItem limit = getPlayerData().getTempVideoFormat();

        if (limit != null && limit == mLineCapLimit && limit == mVideoFallback) {
            getPlayerData().setTempVideoFormat(null);
            mVideoFallback = null;
            mLineLimit = null;
            mRaiseTo = null;
            VideoStarts.onLineCap(video.videoId, "none, the channel has its own format");
        }

        if (getPlayerData().getTempVideoFormat() == null && mVideoFallback == null && !isFormatPickedForVideo()) {
            applyLineCap(video);
            mLineCapVideoId = null;
        }
    }

    /**
     * The cap a run before kept (see LineCaps), on the network it was measured on: read once a run, as its first video opens
     */
    private void restoreLineCap() {
        Context context = getContext();

        if (mIsLineCapRestored || context == null) {
            return;
        }

        mIsLineCapRestored = true;
        LineCaps.Cap kept = mLineCap == null ? LineCaps.get(context, DeviceCapabilities.getNetworkTransport(context)) : null;
        FormatItem limit = kept != null ? ExoFormatItem.fromVideoSpec(kept.limit, false) : null;

        if (limit == null) {
            return;
        }

        mLineCap = limit;
        mLineCapKeepMs = kept.keepMs;
        mLineCapMs = SystemClock.elapsedRealtime() - (kept.keepMs - kept.leftMs);
    }

    /**
     * The line's cap is over (see applyLineCap): the next videos start at what's asked for, in this run and the next ones
     *
     * @param why what let it go before its time (see LineCaps#getCleared), null for its time over
     */
    private void clearLineCap(@Nullable String why) {
        if (mLineCap != null && why != null) {
            LineCaps.forget(getContext(), why);
        } else if (mLineCap != null) {
            LineCaps.forget(getContext());
        }

        mLineCap = null;
    }

    /**
     * The longest side of the biggest picture the display shows, of the modes it can switch to (see DeviceCapabilities): -1 when it
     * can't be told. Not the device's: a test's.
     */
    int getDisplaySize() {
        Context context = getContext();

        return context != null ? DeviceCapabilities.getLargestModeSize(context) : -1;
    }

    /**
     * Of the formats of that size (the longest side), the codec playing's, else the one of the fewest bits a second: the smaller is the
     * point on a connection too slow for the format (Z6R2NPPX #6: AV1 1080p was lowered to VP9 720p at 1213k, AV1 720p offered, usually
     * the smaller). The list's first when none says its bitrate. Null for none. FIX: of the codec's, the one in the dynamic range playing:
     * an SDR video was lowered to HDR, which has the same codec name and more bits, so it comes first.
     */
    @Nullable
    private static FormatItem findOfSize(List<FormatItem> videoFormats, int size, FormatItem playing) {
        String playingCodec = getCodecName(playing);
        FormatItem ofCodec = null;
        FormatItem result = null;

        for (FormatItem format : videoFormats) {
            if (Math.max(format.getWidth(), format.getHeight()) != size) {
                continue;
            }

            if (playingCodec != null && playingCodec.equals(getCodecName(format))) {
                if (isHdr(format) == isHdr(playing)) {
                    return format;
                }

                ofCodec = ofCodec != null ? ofCodec : format;
            }

            if (result == null || isLowerBitrate(format, result)) {
                result = format;
            }
        }

        return ofCodec != null ? ofCodec : result;
    }

    /**
     * Of the size of the one asked for, the highest frame rate up to its, in its codec, else the one playing. Null for none, or a frame
     * rate that isn't known.
     *
     * @param playing of the same size, at a lower frame rate: null for a smaller one
     */
    @Nullable
    private static FormatItem findFasterOfSize(List<FormatItem> videoFormats, FormatItem asked, @Nullable FormatItem playing) {
        int size = Math.max(asked.getWidth(), asked.getHeight());
        float minRate = playing != null ? playing.getFrameRate() + 1 : 0;

        for (String codec : new String[] {getCodecName(asked), getCodecName(playing)}) {
            FormatItem result = null;

            for (FormatItem format : videoFormats) {
                float frameRate = format.getFrameRate();

                if (codec != null && codec.equals(getCodecName(format)) && Math.max(format.getWidth(), format.getHeight()) == size
                        && frameRate > minRate && frameRate <= asked.getFrameRate() + 1
                        && (result == null || frameRate > result.getFrameRate())) {
                    result = format;
                }
            }

            if (result != null) {
                return result;
            }
        }

        return null;
    }

    /**
     * Of the format's size, the one at the next frame rate below its, of the codec playing else any: e.g. 720p30 for 720p60. Null for
     * none, or a frame rate that isn't known.
     */
    @Nullable
    private static FormatItem findSlowerOfSize(List<FormatItem> videoFormats, FormatItem format, @Nullable String playingCodec) {
        int size = Math.max(format.getWidth(), format.getHeight());
        float frameRate = format.getFrameRate();
        FormatItem result = null;

        if (frameRate <= 0) {
            return null;
        }

        for (FormatItem other : videoFormats) {
            float otherRate = other.getFrameRate();

            if (Math.max(other.getWidth(), other.getHeight()) != size || otherRate <= 0 || otherRate >= frameRate - 1) {
                continue;
            }

            boolean isPlayingCodec = playingCodec != null && playingCodec.equals(getCodecName(other));
            boolean isResultPlayingCodec = result != null && playingCodec != null && playingCodec.equals(getCodecName(result));

            if (result == null || otherRate > result.getFrameRate()
                    || (otherRate == result.getFrameRate() && isPlayingCodec && !isResultPlayingCodec)) {
                result = other;
            }
        }

        return result;
    }

    /**
     * The biggest size (the longest side) of the formats below the one given, -1 for none
     */
    private static int findNextSizeDown(List<FormatItem> videoFormats, int size) {
        int result = -1;

        for (FormatItem format : videoFormats) {
            int formatSize = Math.max(format.getWidth(), format.getHeight());

            if (formatSize > 0 && formatSize < size && formatSize > result) {
                result = formatSize;
            }
        }

        return result;
    }

    /**
     * Its quality as YouTube names it, whatever its shape (see TrackSelectorUtil#getQualityHeight): 720 for 1280x720 and 720x1280
     */
    private static int getQualityHeight(FormatItem format) {
        return TrackSelectorUtil.getQualityHeight(format.getWidth(), format.getHeight());
    }

    /**
     * The least a lowering from the format goes to: the user's minimum (see PlayerData#getMinVideoHeight), or
     * BELOW_MINIMUM_LOWERED_HEIGHT for a format below it already, which the minimum doesn't hold. A format whose size isn't known (e.g.
     * the auto quality asked for) isn't below it.
     */
    private int getMinLoweredHeight(FormatItem from) {
        int minHeight = getPlayerData().getMinVideoHeight();

        // The line is too slow for the minimum again and again (see #onTooSlowForMinimum): for this video, it doesn't hold
        if (isBelowMinimumAllowed()) {
            return Math.min(minHeight, BELOW_MINIMUM_LOWERED_HEIGHT);
        }

        int height = getQualityHeight(from);

        return height > 0 && height < minHeight ? Math.min(minHeight, BELOW_MINIMUM_LOWERED_HEIGHT) : minHeight;
    }

    /**
     * The video plays below the user's minimum, its line too slow for it (see #onTooSlowForMinimum)
     */
    private boolean isBelowMinimumAllowed() {
        return mBelowMinimumVideoId != null && getVideo() != null && mBelowMinimumVideoId.equals(getVideo().videoId);
    }

    /**
     * A size smaller than the one playing is offered below the user's minimum (see PlayerData#getMinVideoHeight): what kept a lowering
     * for the line's speed from going lower (see lowerVideoFormat)
     */
    private boolean isBelowMinimumOffered() {
        if (getPlayer() == null) {
            return false;
        }

        List<FormatItem> videoFormats = getPlayer().getVideoFormats();
        FormatItem videoFormat = getPlayer().getVideoFormat();

        if (videoFormats == null || videoFormat == null) {
            return false;
        }

        int size = Math.max(videoFormat.getWidth(), videoFormat.getHeight());
        int minHeight = getPlayerData().getMinVideoHeight();
        int height = getQualityHeight(videoFormat);

        // Played below the minimum already, or let below it: the minimum isn't what holds it (see #getMinLoweredHeight)
        if (height > 0 && height < minHeight || isBelowMinimumAllowed()) {
            return false;
        }

        for (FormatItem format : videoFormats) {
            int formatSize = Math.max(format.getWidth(), format.getHeight());

            if (formatSize > 0 && formatSize < size && getQualityHeight(format) < minHeight) {
                return true;
            }
        }

        return false;
    }

    /**
     * Its bitrate (the stream's, its peak) is more than the connection keeps up with; false when not known
     */
    private static boolean isBeyond(FormatItem format, long keptUpKbps) {
        int bitrate = getBitrate(format);

        return bitrate > 0 && bitrate / 1_000 > keptUpKbps;
    }

    /**
     * Of fewer bits a second than the other: its bitrate is known, and the other's isn't or is higher
     */
    private static boolean isLowerBitrate(FormatItem format, FormatItem other) {
        int bitrate = getBitrate(format);
        int otherBitrate = getBitrate(other);

        return bitrate > 0 && (otherBitrate <= 0 || bitrate < otherBitrate);
    }

    /**
     * Of the format's track, -1 when not known
     */
    private static int getBitrate(FormatItem format) {
        Format trackFormat = format.getTrack() != null ? format.getTrack().format : null;

        return trackFormat != null && trackFormat.bitrate > 0 ? trackFormat.bitrate : -1;
    }

    /**
     * Of the format's track, e.g. "audio/opus", null when not known
     */
    @Nullable
    private static String getMimeType(@Nullable FormatItem format) {
        Format trackFormat = format != null && format.getTrack() != null ? format.getTrack().format : null;

        return trackFormat != null ? trackFormat.sampleMimeType : null;
    }

    @Nullable
    private static Format getTrackFormat(@Nullable FormatItem format) {
        return format != null && format.getTrack() != null ? format.getTrack().format : null;
    }

    @Nullable
    private static String getCodecName(@Nullable FormatItem format) {
        // None (e.g. no size below the one playing, see lowerVideoQuality)
        if (format == null) {
            return null;
        }

        Format trackFormat = format.getTrack() != null ? format.getTrack().format : null;

        return trackFormat != null && trackFormat.codecs != null ? TrackSelectorUtil.codecNameShort(trackFormat.codecs) : null;
    }

    /**
     * The segments of the format came slower than it plays lately (see FormatAttempts#isTooSlow), and none of its loads failed on the
     * connection nor hangs on one: the connection keeps up with a lower one. One that stops answering isn't too slow (see the repeated
     * stall's, runLongBufferingAction), nor one with no segment lately (e.g. SABR's server asked it to back off), nor one whose loads
     * stopped (see FormatAttempts#isLoadStopped): it's reloaded instead. 6BX0H5B1 #7: no segment for 18 s, 1.8 Mbps over 30 s, and the
     * same 4K's reload played 12m55s at 27 Mbps; VDQAHNWA #1 and J987Q2G7 #2 lowered a dying connection's 1080p.
     */
    private boolean isConnectionTooSlow(PlayerFailure failure) {
        boolean hasConnectionError = LoadErrors.hasConnectionErrorWithin(CONNECTION_ERROR_WINDOW_MS);
        String stuckConnection = Connections.getStuckConnection(STUCK_CONNECTION_MS);
        boolean isLoadStopped = FormatAttempts.isLoadStopped();

        if (hasConnectionError || stuckConnection != null || isLoadStopped) {
            // Whether the loads stopped is a stall's detail already (see FormatAttempts#addStallDetails)
            failure.detail("loadConnectionError", hasConnectionError);
            failure.detail("stuckConnection", stuckConnection);
            return false;
        }

        return FormatAttempts.isTooSlow();
    }

    /**
     * The video's loads crawl after a long play on fast ones (see FormatAttempts#isFastOverLongPlay), or after a crawl cut on a line that
     * proved fast, whatever was played (see FormatAttempts#isCrawlOnFastLine; KQTV8EAX #2 was 3m32s in, and lowered), not within
     * CRAWL_RELOAD_AGAIN_MS of the video's last such reload: reloaded rather than lowered. Counted when true.
     */
    private boolean isCrawlAfterFastPlay() {
        Video video = getVideo();

        if (!isCrawlReloadDue(video)) {
            return false;
        }

        onCrawlReload(video);

        return true;
    }

    /**
     * See #isCrawlAfterFastPlay, not counted. Not once it crawled on two servers and a new session: the line slowed, and it's lowered
     * (see FormatAttempts#isLineSlowed).
     */
    private boolean isCrawlReloadDue(@Nullable Video video) {
        return video != null && isCrawlReloadAllowed(video) && !FormatAttempts.isLineSlowed()
                && (FormatAttempts.isFastOverLongPlay() || FormatAttempts.isCrawlOnFastLine());
    }

    /**
     * SABR's loads slowed after it had played long on fast ones (see FormatAttempts#isSlowedAfterLongPlay), and the video wasn't reloaded
     * on a new session for it yet. Not once a new session crawled too (see FormatAttempts#isLineSlowed).
     */
    private boolean isSessionReloadDue(@Nullable Video video) {
        return video != null && PlayerFailure.PROTOCOL_SABR.equals(mVideoLoaderController.getFormatProtocol())
                && FormatAttempts.isSlowedAfterLongPlay() && !FormatAttempts.isLineSlowed()
                && !Helpers.equals(video.videoId, mSessionReloadVideoId);
    }

    /**
     * Not reloaded for its loads crawling in the last CRAWL_RELOAD_AGAIN_MS (see #isCrawlAfterFastPlay)
     */
    private boolean isCrawlReloadAllowed(Video video) {
        return !Helpers.equals(video.videoId, mCrawlReloadVideoId) || SystemClock.elapsedRealtime() - mCrawlReloadMs >= CRAWL_RELOAD_AGAIN_MS;
    }

    private void onCrawlReload(Video video) {
        mCrawlReloadVideoId = video.videoId;
        mCrawlReloadMs = SystemClock.elapsedRealtime();
    }

    /**
     * Before a stall's reload of a video whose loads crawled, or whose one track's request hangs while the other loads: the reload
     * doesn't go to the server they were asked of (see VideoLoaderController#leaveCrawlingServer). F5D7BVNY: all 20 of its stalls'
     * reloads opened from the cached formats, the 14 on TV on the same first server (#2, #45, #54-#57), at 83-640 kbps, while the
     * user's own client picks got servers that answered at 8-39 Mbps the same minute. Told with the stall: leftServer, the number of
     * the server left, and leftServerBy, how (see VideoLoaderController#LEFT_BY_NEXT_HOST).
     */
    private void leaveCrawlingServer(PlayerFailure failure) {
        int server = FormatAttempts.getHostNumber(FormatAttempts.getLastHost());
        String leftBy = mVideoLoaderController.leaveCrawlingServer();

        if (leftBy != null) {
            failure.detail("leftServer", server > 0 ? server : null);
            failure.detail("leftServerBy", leftBy);
        }
    }

    /**
     * The segments of the format came slower than it plays lately (see FormatAttempts#isTooSlow), and its loads haven't stopped (see
     * FormatAttempts#isLoadStopped): a lower quality keeps up
     */
    private static boolean isTooSlowToKeepUp() {
        return FormatAttempts.isTooSlow() && !FormatAttempts.isLoadStopped();
    }

    /**
     * The video stalled long not long after the last time
     */
    private boolean isRepeatedStall() {
        String videoId = getVideo() != null ? getVideo().videoId : null;
        long nowMs = SystemClock.elapsedRealtime();
        boolean isRepeated = videoId != null && videoId.equals(mStallVideoId) && nowMs - mStallTimeMs <= REPEATED_STALL_MS;
        mStallVideoId = videoId;
        mStallTimeMs = nowMs;

        return isRepeated;
    }
}
