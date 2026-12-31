package com.liskovsoft.smartyoutubetv2.common.exoplayer;

import android.annotation.SuppressLint;
import android.content.Context;
import android.net.Uri;
import android.text.TextUtils;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.ext.cronet.CronetDataSourceFactory;
import com.google.android.exoplayer2.ext.cronet.CronetEngineWrapper;
import com.google.android.exoplayer2.ext.okhttp.OkHttpDataSourceFactory;
import com.google.android.exoplayer2.extractor.DefaultExtractorsFactory;
import com.google.android.exoplayer2.source.ExtractorMediaSource;
import com.google.android.exoplayer2.source.MediaSource;
import com.google.android.exoplayer2.source.dash.DashChunkSource;
import com.google.android.exoplayer2.source.dash.DashMediaSource;
import com.google.android.exoplayer2.source.dash.DefaultDashChunkSource;
import com.google.android.exoplayer2.source.dash.manifest.DashManifest;
import com.google.android.exoplayer2.source.dash.manifest.DashManifestParser;
import com.google.android.exoplayer2.source.dash.manifest.DashManifestParser2;
import com.google.android.exoplayer2.source.dash.manifest.Period;
import com.google.android.exoplayer2.source.dash.manifest.ProgramInformation;
import com.google.android.exoplayer2.source.dash.manifest.UtcTimingElement;
import com.google.android.exoplayer2.source.hls.HlsMediaSource;
import com.google.android.exoplayer2.source.sabr.DefaultSabrChunkSource;
import com.google.android.exoplayer2.source.sabr.SabrChunkSource;
import com.google.android.exoplayer2.source.sabr.SabrMediaSource;
import com.google.android.exoplayer2.source.sabr.parser.misc.SabrExtractorInput;
import com.google.android.exoplayer2.source.sabr.manifest.SabrManifest;
import com.google.android.exoplayer2.source.sabr.manifest.SabrManifestParser;
import com.google.android.exoplayer2.source.smoothstreaming.DefaultSsChunkSource;
import com.google.android.exoplayer2.source.smoothstreaming.SsMediaSource;
import com.google.android.exoplayer2.upstream.DataSource;
import com.google.android.exoplayer2.upstream.DefaultBandwidthMeter;
import com.google.android.exoplayer2.upstream.DefaultDataSourceFactory;
import com.google.android.exoplayer2.upstream.DefaultHttpDataSourceFactory;
import com.google.android.exoplayer2.upstream.HttpDataSource;
import com.google.android.exoplayer2.util.Util;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo;
import com.liskovsoft.sharedutils.cronet.CronetManager;
import com.liskovsoft.sharedutils.helpers.FileHelpers;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.okhttp.OkHttpManager;
import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.Connections;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.FormatAttempts;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.LoadsInFlight;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.errors.DashDefaultLoadErrorHandlingPolicy;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.errors.SabrDefaultLoadErrorHandlingPolicy;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.errors.TrackErrorFixer;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.common.utils.NetworkEngineFallback;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.googlecommon.common.helpers.DefaultHeaders;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.CancelableCalls;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.LiveStartBuffer;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.SabrLiveHeadFetcher;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.SabrDirectUrlFetcher;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.SabrSessionRefresher;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocketFactory;

public class ExoMediaSourceFactory {
    private static final String TAG = ExoMediaSourceFactory.class.getSimpleName();
    @SuppressLint("StaticFieldLeak")
    //private static ExoMediaSourceFactory sInstance;
    private static final int MAX_SEGMENTS_PER_LOAD = 1; // default - 1 (1-5)
    private static final int SABR_READ_TIMEOUT_MS = 4_000;
    private static final int SABR_WARMING_TIMEOUT_MS = 20_000;
    private static final int SABR_PIECE_TIMEOUT_MS = 1_500;
    /**
     * Of the segments of a video's formats: as SABR's. The default's 20 s is the long buffering's (see BufferingDetector), so a
     * request that hangs at the start was never retried before the error fixer changed the client or the DNS.
     */
    private static final int DASH_READ_TIMEOUT_MS = SABR_READ_TIMEOUT_MS;
    /**
     * See #getMediaSslSocketFactory
     */
    @Nullable
    private static SSLSocketFactory sMediaSslSocketFactory;
    /**
     * Of the live streams', HLS's and progressive URLs' requests (see #getMediaDataSourceFactory): Cronet's opening limit, which they
     * already play under (a live segment's server holds its answer till the segment exists, up to 5 s). OkHttp's TLS handshake waits on
     * the read timeout: at the default 20 s, a handshake that never finished took the whole long buffering, and the player's own retry on
     * a new connection never came before it (4MCWXHZB #1, #2, #6 and D4F2MAZ4 #2, #3: TLS timed out after 20.0-20.4 s on live HLS chunks,
     * where the same network's SABR requests gave up at 4 s). Not adaptive (see AdaptiveReadTimeout): a live segment held 4-5 s is
     * its server's usual, and would give every video's requests the long limit for minutes after.
     */
    private static final int LIVE_READ_TIMEOUT_MS = 8_000;
    private static final String USER_AGENT = DefaultHeaders.APP_USER_AGENT;
    @SuppressLint("StaticFieldLeak")
    private static final DefaultBandwidthMeter BANDWIDTH_METER = new DefaultBandwidthMeter();
    private final Context mContext;
    private static final Uri DASH_MANIFEST_URI = Uri.parse("https://example.com/test.mpd");
    private static final String DASH_MANIFEST_EXTENSION = "mpd";
    private static final String HLS_PLAYLIST_EXTENSION = "m3u8";
    private static final boolean USE_BANDWIDTH_METER = false;
    private TrackErrorFixer mTrackErrorFixer;
    private SabrSessionRefresher.Listener mStreamsRefreshListener;
    private DataSource.Factory mMediaDataSourceFactory;
    private DataSource.Factory mSabrMediaDataSourceFactory;
    private DataSource.Factory mSabrPrefetchDataSourceFactory;
    private DataSource.Factory mSabrPieceDataSourceFactory;
    private DataSource.Factory mSabrWarmingDataSourceFactory;
    private DataSource.Factory mDashMediaDataSourceFactory;
    /**
     * The engine the factories above were built for (see #getDataSource), -1 before the first: they're built again for another (e.g. the
     * one OkHttp a video's SABR response asked for, see NetworkEngineFallback, and the chosen one for the next video)
     */
    private int mBuiltDataSource = -1;
    /**
     * The engine the factories above were built with (see Utils#NETWORK_ENGINE_OKHTTP), null before the first: not always the one
     * chosen, nor the one that would be built now (see #getBuiltEngine)
     */
    @Nullable
    private String mBuiltEngine;

    /**
     * At the process start, before any video's formats are fetched: a live stream whose formats have no URLs is asked its head over
     * SABR (see SabrLiveHead)
     */
    public static void installSabrLiveHead() {
        SabrLiveHeadFetcher.install();
    }

    static {
        // The SABR init answer kept whole while new connections are slow: its connection is the first media chunk's then (see
        // AdaptiveReadTimeout#isConnectSlow)
        SabrExtractorInput.setInitReadPolicy(AdaptiveReadTimeout::isInitReadToEnd);
        // Why a session a crawl cut asked for wasn't swapped in, told with that cut (see FormatAttempts#onSessionRenewalFailed): from
        // the thread its answer came on to the player's
        SabrManifest.setSessionRenewalListener(reason -> Utils.post(() -> FormatAttempts.onSessionRenewalFailed(reason)));
    }

    public ExoMediaSourceFactory(Context context) {
        mContext = context;
        ValidatedNetworkState.install(context);
        // A canceled load's OkHttp call is aborted, e.g. on a seek (see CancelableCalls)
        CancelableCalls.install();
    }

    public MediaSource fromSabrFormatInfo(MediaItemFormatInfo formatInfo) {
        return buildSabrMediaSource(formatInfo);
    }

    public MediaSource fromDashFormatInfo(MediaItemFormatInfo formatInfo) {
        return buildDashMediaSource(formatInfo);
    }

    public MediaSource fromDashManifest(InputStream dashManifest) {
        return buildMPDMediaSource(DASH_MANIFEST_URI, dashManifest);
    }

    public MediaSource fromDashManifestUrl(String dashManifestUrl) {
        return buildMediaSource(Uri.parse(dashManifestUrl), DASH_MANIFEST_EXTENSION);
    }

    public MediaSource fromHlsPlaylist(String hlsPlaylist) {
        return buildMediaSource(Uri.parse(hlsPlaylist), HLS_PLAYLIST_EXTENSION);
    }

    /**
     * The high-bitrate HLS formats of a video, to merge into its DASH formats, which play its sound: prepared from its playlists alone
     * (YouTube's master playlist names each variant's codecs, size and frame rate), without the HLS sound. F3J3SVVA: the audio's playlist
     * and the first segment of the video and of the audio were loaded one after another before the DASH formats asked for anything:
     * 7.5 s (median) of 25 starts, for a sound DASH then played.
     */
    public MediaSource fromMergedHlsPlaylist(String hlsPlaylist) {
        // As a URL's (see buildMediaSource): its segments aren't known
        LiveStartBuffer.onSource(C.TIME_UNSET, false);

        return createHlsSource(Uri.parse(hlsPlaylist), true);
    }

    public MediaSource fromUrlList(List<String> urlList) {
        MediaSource[] mediaSources = new MediaSource[urlList.size()];

        for (int i = 0; i < urlList.size(); i++) {
            mediaSources[i] = buildMediaSource(Uri.parse(urlList.get(i)), null);
        }

        //return mediaSources.length == 1 ? mediaSources[0] : new ConcatenatingMediaSource(mediaSources); // or playlist
        return mediaSources[0]; // item with max resolution
    }

    private DataSource.Factory buildDataSourceFactory(boolean useBandwidthMeter, int readTimeoutMs) {
        DefaultBandwidthMeter bandwidthMeter = useBandwidthMeter ? BANDWIDTH_METER : null;
        HttpDataSource.Factory httpFactory = buildHttpDataSourceFactory(useBandwidthMeter, readTimeoutMs);
        DataSource.Factory factory = new DefaultDataSourceFactory(mContext, bandwidthMeter, httpFactory);

        // How far each request got while it's loaded, for a stall to tell (see LoadsInFlight). OkHttp's client times connections and
        // responses itself (see Connections#LISTENER).
        if (httpFactory instanceof OkHttpDataSourceFactory) {
            return () -> LoadsInFlight.track(factory.createDataSource());
        }

        // The default engine tells nothing of a request's DNS and connect: its lookup is timed apart (see Connections#timeOpeningsWithLookup)
        if (httpFactory instanceof DefaultHttpDataSourceFactory) {
            return () -> LoadsInFlight.track(Connections.timeOpeningsWithLookup(factory.createDataSource()));
        }

        // The video starts' timing of the other engines' requests
        return () -> LoadsInFlight.track(Connections.timeOpenings(factory.createDataSource()));
    }

    /**
     * The media's requests with the short read timeout, or the long one on a slow path (see AdaptiveReadTimeout)
     */
    private DataSource.Factory buildAdaptiveDataSourceFactory(int readTimeoutMs) {
        return AdaptiveReadTimeout.wrap(buildDataSourceFactory(USE_BANDWIDTH_METER, readTimeoutMs),
                buildDataSourceFactory(USE_BANDWIDTH_METER, AdaptiveReadTimeout.STRETCHED_MS), readTimeoutMs);
    }

    /**
     * The engine of the player's connections: the one of the settings (see Utils#getPlayerDataSource), unless a video's SABR response
     * asked for OkHttp (see NetworkEngineFallback). IPv6 that doesn't connect doesn't change it: that's for the app's own requests, and
     * for the player's while OkHttp is its engine (see OkHttpManager#isIpv6Disabled).
     */
    private int getDataSource() {
        return NetworkEngineFallback.isOkHttp() ? PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP : Utils.getPlayerDataSource(mContext);
    }

    /**
     * The factories are kept for the sources made, they're built for the engine of the time: another one is asked for (e.g. OkHttp for
     * a video, then the chosen one for the next) makes them anew
     */
    private void releaseIfEngineChanged() {
        if (mBuiltDataSource != -1 && mBuiltDataSource != getDataSource()) {
            release();
        }
    }

    /**
     * Returns a new HttpDataSource factory.
     *
     * @param useBandwidthMeter Whether to set {@link #BANDWIDTH_METER} as a listener to the new
     *                          DataSource factory.
     * @return A new HttpDataSource factory.
     */
    private HttpDataSource.Factory buildHttpDataSourceFactory(boolean useBandwidthMeter, int readTimeoutMs) {
        int source = getDataSource();
        mBuiltDataSource = source;
        DefaultBandwidthMeter bandwidthMeter = useBandwidthMeter ? BANDWIDTH_METER : null;

        if (source == PlayerTweaksData.PLAYER_DATA_SOURCE_OKHTTP) {
            mBuiltEngine = Utils.NETWORK_ENGINE_OKHTTP;
            return buildOkHttpDataSourceFactory(bandwidthMeter, readTimeoutMs);
        }

        if (source == PlayerTweaksData.PLAYER_DATA_SOURCE_CRONET && CronetManager.getEngine(mContext) != null) {
            mBuiltEngine = Utils.NETWORK_ENGINE_CRONET;
            return buildCronetDataSourceFactory(bandwidthMeter, readTimeoutMs);
        }

        mBuiltEngine = Utils.NETWORK_ENGINE_DEFAULT;
        return buildDefaultHttpDataSourceFactory(bandwidthMeter, readTimeoutMs);
    }

    /**
     * The engine the sources made go over, for a start's record (see VideoStarts#onPrepare): the one their factories were built with,
     * null when none is built. Read from the settings and the IPv6 test as they are when the player is prepared, it named OkHttp for
     * a start whose requests went over Cronet: IPv6 was found not to connect between the two (6EZTNXBF: "opening" rows, which only
     * the other engines have, and 833 ms to build the media source, under okhttp_no_ipv6). OkHttp without IPv6 is OkHttp built
     * either way: its lookups leave IPv6 out from then on (see Ipv6CheckDns in SharedModules).
     */
    @Nullable
    public String getBuiltEngine() {
        return Utils.NETWORK_ENGINE_OKHTTP.equals(mBuiltEngine) && OkHttpManager.isIpv6Disabled() ? Utils.NETWORK_ENGINE_OKHTTP_NO_IPV6
                : mBuiltEngine;
    }

    @SuppressWarnings("deprecation")
    private MediaSource buildMediaSource(Uri uri, String overrideExtension) {
        // A URL's segments aren't known: its start buffers as the player's own does (see LiveStartBuffer)
        LiveStartBuffer.onSource(C.TIME_UNSET, false);
        int type = TextUtils.isEmpty(overrideExtension) ? Util.inferContentType(uri) : Util.inferContentType("." + overrideExtension);
        switch (type) {
            case C.TYPE_SS:
                SsMediaSource ssSource =
                        new SsMediaSource.Factory(
                                getSsChunkSourceFactory(),
                                getMediaDataSourceFactory()
                        )
                                .createMediaSource(uri);
                if (mTrackErrorFixer != null) {
                    ssSource.addEventListener(Utils.sHandler, mTrackErrorFixer);
                }
                return ssSource;
            case C.TYPE_DASH:
                DashMediaSource dashSource =
                        new DashMediaSource.Factory(
                                getDashChunkSourceFactory(),
                                getMediaDataSourceFactory()
                        )
                                .setManifestParser(new LiveDashManifestParser()) // Don't make static! Need state reset for each live source.
                                .setLoadErrorHandlingPolicy(new DashDefaultLoadErrorHandlingPolicy())
                                .createMediaSource(uri);
                if (mTrackErrorFixer != null) {
                    dashSource.addEventListener(Utils.sHandler, mTrackErrorFixer);
                }
                return dashSource;
            case C.TYPE_HLS:
                return createHlsSource(uri, false);
            case C.TYPE_OTHER:
                ExtractorMediaSource extractorSource = new ExtractorMediaSource.Factory(getMediaDataSourceFactory())
                        .setExtractorsFactory(new DefaultExtractorsFactory())
                        .setLoadErrorHandlingPolicy(new DashDefaultLoadErrorHandlingPolicy()) // as HLS's
                        .createMediaSource(uri);
                if (mTrackErrorFixer != null) {
                    extractorSource.addEventListener(Utils.sHandler, mTrackErrorFixer);
                }
                return extractorSource;
            default: {
                throw new IllegalStateException("Unsupported type: " + type);
            }
        }
    }

    private MediaSource createHlsSource(Uri uri, boolean isMerged) {
        // A refused segment or playlist (HTTP 401 or 403) isn't asked for again, as DASH's isn't: the default's three more tries
        // held the start 3-6 s before the next client was asked
        HlsMediaSource hlsSource = new HlsMediaSource.Factory(getMediaDataSourceFactory())
                .setLoadErrorHandlingPolicy(new DashDefaultLoadErrorHandlingPolicy())
                .setAllowChunklessPreparation(isMerged)
                .setIgnoreAudioRenditions(isMerged)
                .createMediaSource(uri);
        if (mTrackErrorFixer != null) {
            hlsSource.addEventListener(Utils.sHandler, mTrackErrorFixer);
        }
        return hlsSource;
    }

    private MediaSource buildSabrMediaSource(MediaItemFormatInfo formatInfo) {
        SabrManifest manifest = getSabrManifest(formatInfo);
        // A live stream's start buffers a segment more when its server plays it at one position only (see LiveStartBuffer)
        LiveStartBuffer.onSource(manifest.isLive() ? manifest.liveSegmentTargetDurationSec * C.MICROS_PER_SECOND : C.TIME_UNSET,
                manifest.isPinnedToLiveEdge());

        // The server asks for the player response again, e.g. as the session expires about 6 h into a video: a new one is swapped in
        // while the video plays
        if (formatInfo.getVideoId() != null) {
            manifest.setSessionRefresher(new SabrSessionRefresher(formatInfo.getVideoId(), mStreamsRefreshListener));
            manifest.setDirectUrls(new SabrDirectUrlFetcher(formatInfo.getVideoId()));
        }

        // Are you using FrameworkSampleSource or ExtractorSampleSource when you build your player?
        SabrMediaSource sabrSource = new SabrMediaSource.Factory(
                getSabrChunkSourceFactory(),
                null
        )
                .setLoadErrorHandlingPolicy(new SabrDefaultLoadErrorHandlingPolicy())
                .createMediaSource(manifest);
        if (mTrackErrorFixer != null) {
            sabrSource.addEventListener(Utils.sHandler, mTrackErrorFixer);
        }
        return sabrSource;
    }

    private MediaSource buildDashMediaSource(MediaItemFormatInfo formatInfo) {
        // A live stream's start buffers a segment more when its first media came from its head (see LiveStartBuffer). Its format URLs
        // give the segment asked for, with its DVR off too (see MediaItemFormatInfo#isLiveDvrDisabled): not its head only.
        LiveStartBuffer.onSource(formatInfo.isLive() ? formatInfo.getSegmentDurationUs() : C.TIME_UNSET, false);
        // Are you using FrameworkSampleSource or ExtractorSampleSource when you build your player?
        DashChunkSource.Factory chunkSourceFactory;
        // A stream that ended and isn't processed yet: asked for by segment number as it was live, 1 s segments too
        LiveSegmentPrefetcher endedStreamPrefetcher = LiveSegmentPrefetcher.ofEndedStream(formatInfo, getDashMediaDataSourceFactory());
        if (endedStreamPrefetcher != null) {
            chunkSourceFactory = getEndedStreamPrefetchChunkSourceFactory(endedStreamPrefetcher);
        } else if (!formatInfo.isLive()) {
            chunkSourceFactory = getDashFormatsChunkSourceFactory();
        } else if (LiveSegmentPrefetcher.isNeeded(formatInfo.getSegmentDurationUs())) {
            chunkSourceFactory = getLivePrefetchChunkSourceFactory();
        } else {
            chunkSourceFactory = getDashChunkSourceFactory(); // see getDashFormatsChunkSourceFactory
        }
        DashMediaSource dashSource = new DashMediaSource.Factory(
                chunkSourceFactory,
                null
        )
                .setLoadErrorHandlingPolicy(new DashDefaultLoadErrorHandlingPolicy())
                .createMediaSource(getManifest(formatInfo));
        if (mTrackErrorFixer != null) {
            dashSource.addEventListener(Utils.sHandler, mTrackErrorFixer);
        }
        return dashSource;
    }

    private MediaSource buildMPDMediaSource(Uri uri, InputStream mpdContent) {
        LiveStartBuffer.onSource(C.TIME_UNSET, false); // a video's manifest
        // Are you using FrameworkSampleSource or ExtractorSampleSource when you build your player?
        DashMediaSource dashSource = new DashMediaSource.Factory(
                getDashChunkSourceFactory(),
                null
        )
                .setLoadErrorHandlingPolicy(new DashDefaultLoadErrorHandlingPolicy())
                .createMediaSource(getManifest(uri, mpdContent));
        if (mTrackErrorFixer != null) {
            dashSource.addEventListener(Utils.sHandler, mTrackErrorFixer);
        }
        return dashSource;
    }

    private MediaSource buildMPDMediaSource(Uri uri, String mpdContent) {
        if (mpdContent == null || mpdContent.isEmpty()) {
            Log.e(TAG, "Can't build media source. MpdContent is null or empty. " + mpdContent);
            return null;
        }

        LiveStartBuffer.onSource(C.TIME_UNSET, false); // a video's manifest

        // Are you using FrameworkSampleSource or ExtractorSampleSource when you build your player?
        DashMediaSource dashSource = new DashMediaSource.Factory(
                new DefaultDashChunkSource.Factory(getMediaDataSourceFactory()),
                null
        )
                .createMediaSource(getManifest(uri, mpdContent));
        if (mTrackErrorFixer != null) {
            dashSource.addEventListener(Utils.sHandler, mTrackErrorFixer);
        }
        return dashSource;
    }

    private SabrManifest getSabrManifest(MediaItemFormatInfo formatInfo) {
        SabrManifestParser parser = new SabrManifestParser();
        return parser.parse(formatInfo);
    }

    private DashManifest getManifest(MediaItemFormatInfo formatInfo) {
        DashManifestParser2 parser = new DashManifestParser2();
        return parser.parse(formatInfo);
    }

    private DashManifest getManifest(Uri uri, InputStream mpdContent) {
        DashManifestParser parser = new StaticDashManifestParser();
        DashManifest result;
        try {
            result = parser.parse(uri, mpdContent);
        } catch (IOException e) {
            throw new IllegalStateException("Malformed mpd file:\n" + mpdContent, e);
        }
        return result;
    }

    private DashManifest getManifest(Uri uri, String mpdContent) {
        DashManifestParser parser = new StaticDashManifestParser();
        DashManifest result;
        try {
            result = parser.parse(uri, FileHelpers.toStream(mpdContent));
        } catch (IOException e) {
            throw new IllegalStateException("Malformed mpd file:\n" + mpdContent, e);
        }
        return result;
    }

    /**
     * The addresses tried in the order the DNS setting gives them: with "IPv4 first" (OkHttpDNSSelector's IPV4_FIRST, see PreferredDns in
     * SharedModules), one after the other, IPv4's first, as before OkHttp 5. Its fast fallback (on by default since the upgrade to 5.5.1)
     * reorders them IPv6 first and races the next one 250 ms later (RouteSelector, reorderForHappyEyeballs), whatever the lookup's order:
     * TT9GX87Y's connects all went over IPv6 (169-923 ms) with "IPv4 first" set, and the Changhong's (0HSR38HD, C407H0FY) to the "::" a
     * filtering DNS answered first, its refusal named in the errors where IPv4 had timed out. Read when the source is built: a DNS switch
     * applies at the next player.
     */
    static OkHttpClient.Builder keepAddressOrder(OkHttpClient.Builder builder) {
        GlobalPreferences prefs = GlobalPreferences.sInstance;
        boolean isIpv4First = prefs != null && prefs.getPreferredDnsType() == GlobalPreferences.DNS_TYPE_IPV4;

        return builder.fastFallback(!isIpv4First);
    }

    /**
     * Use OkHttp for networking
     */
    private HttpDataSource.Factory buildOkHttpDataSourceFactory(DefaultBandwidthMeter bandwidthMeter, int readTimeoutMs) {
        // Shares the connection pool
        OkHttpClient.Builder builder = keepAddressOrder(OkHttpManager.instance().getClient().newBuilder())
                .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
                .eventListenerFactory(Connections.LISTENER);

        // The long limit's: its new connections' TLS handshakes under the short one (see HandshakeTimeout). Its pool is the same: OkHttp
        // keeps a connection for any client of it whatever its socket factory (Address#equalsNonHost).
        if (readTimeoutMs > SABR_READ_TIMEOUT_MS) {
            builder.socketFactory(HandshakeTimeout.socketFactory(SABR_READ_TIMEOUT_MS));
        }

        OkHttpClient client = builder.build();
        OkHttpDataSourceFactory dataSourceFactory = new OkHttpDataSourceFactory(new CancelableCalls(client), USER_AGENT,
                bandwidthMeter);
        addCommonHeaders(dataSourceFactory);
        return dataSourceFactory;
    }

    /**
     * With its fallback given: the overload that takes a user agent gives the timeouts to the fallback alone, and Cronet's sources read
     * with ExoPlayer's 8 s (see CronetDataSource#DEFAULT_READ_TIMEOUT_MILLIS), not SABR's 4 s. Their open keeps its 8 s: Cronet's
     * covers the wait for the answer's headers too, which a live stream's server holds till its segment exists (hang=1, up to 5 s),
     * where OkHttp's connect timeout ends at the connection (4ZGGSAYY: Cronet openings that answered in 5.4-7.5 s).
     */
    private HttpDataSource.Factory buildCronetDataSourceFactory(DefaultBandwidthMeter bandwidthMeter, int readTimeoutMs) {
        int connectTimeoutMs = (int) OkHttpManager.getConnectTimeoutMs();
        CronetDataSourceFactory dataSourceFactory =
                new CronetDataSourceFactory(
                        new CronetEngineWrapper(CronetManager.getEngine(mContext)),
                        Executors.newSingleThreadExecutor(),
                        null,
                        bandwidthMeter,
                        CronetDataSourceFactory.DEFAULT_CONNECT_TIMEOUT_MILLIS,
                        readTimeoutMs,
                        true,
                        new DefaultHttpDataSourceFactory(USER_AGENT, bandwidthMeter, connectTimeoutMs, readTimeoutMs, true));
        addCommonHeaders(dataSourceFactory);
        return dataSourceFactory;
    }

    /**
     * Use built-in component for networking
     */
    private HttpDataSource.Factory buildDefaultHttpDataSourceFactory(DefaultBandwidthMeter bandwidthMeter, int readTimeoutMs) {
        DefaultHttpDataSourceFactory dataSourceFactory = new DefaultHttpDataSourceFactory(
                USER_AGENT, bandwidthMeter, (int) OkHttpManager.getConnectTimeoutMs(),
                readTimeoutMs, true); // allowCrossProtocolRedirects = true
        // TLS handshakes under the short limit whatever the requests' (see HandshakeTimeout): one factory for the short and the long
        // sources, whose connections the engine keeps for each other's requests only with the same one
        dataSourceFactory.setSslSocketFactory(getMediaSslSocketFactory());

        addCommonHeaders(dataSourceFactory); // cause troubles for some users
        return dataSourceFactory;
    }

    /**
     * The default engine's TLS sockets for the media's requests, the device's own with their handshake under the short limit (see
     * HandshakeTimeout), null when none can be had
     */
    @Nullable
    private static synchronized SSLSocketFactory getMediaSslSocketFactory() {
        if (sMediaSslSocketFactory == null) {
            SSLSocketFactory platform = HttpsURLConnection.getDefaultSSLSocketFactory();
            sMediaSslSocketFactory = platform != null ? HandshakeTimeout.sslSocketFactory(platform, SABR_READ_TIMEOUT_MS) : null;
        }

        return sMediaSslSocketFactory;
    }

    private static void addCommonHeaders(HttpDataSource.Factory dataSourceFactory) {
        // Doesn't work
        // Trying to fix 429 error (too many requests)
        //String authorization = RetrofitOkHttpHelper.getAuthHeaders().get("Authorization");
        //
        //if (authorization != null) {
        //    dataSourceFactory.getDefaultRequestProperties().set("Authorization", authorization);
        //}

        //HeaderManager headerManager = new HeaderManager(context);
        //HashMap<String, String> headers = headerManager.getHeaders();

        // NOTE: "Accept-Encoding" should not be set manually (gzip is added by default).

        //for (String header : headers.keySet()) {
        //    if (EXO_HEADERS.contains(header)) {
        //        dataSourceFactory.getDefaultRequestProperties().set(header, headers.get(header));
        //    }
        //}

        // Emulate browser request
        //dataSourceFactory.getDefaultRequestProperties().set("accept", "*/*");
        //dataSourceFactory.getDefaultRequestProperties().set("accept-encoding", "identity"); // Next won't work: gzip, deflate, br
        //dataSourceFactory.getDefaultRequestProperties().set("accept-language", "en-US,en;q=0.9");
        //dataSourceFactory.getDefaultRequestProperties().set("dnt", "1");
        //dataSourceFactory.getDefaultRequestProperties().set("origin", "https://www.youtube.com");
        //dataSourceFactory.getDefaultRequestProperties().set("referer", "https://www.youtube.com/");
        //dataSourceFactory.getDefaultRequestProperties().set("sec-fetch-dest", "empty");
        //dataSourceFactory.getDefaultRequestProperties().set("sec-fetch-mode", "cors");
        //dataSourceFactory.getDefaultRequestProperties().set("sec-fetch-site", "cross-site");

        // WARN: Compression won't work with legacy streams.
        // "Accept-Encoding" should not be set manually (gzip is added by default).
        // Otherwise you should do decompression yourself.
        // Source: https://stackoverflow.com/questions/18898959/httpurlconnection-not-decompressing-gzip/42346308#42346308
        //dataSourceFactory.getDefaultRequestProperties().set("Accept-Encoding", AppConstants.ACCEPT_ENCODING_DEFAULT);
    }

    public void setTrackErrorFixer(TrackErrorFixer trackErrorFixer) {
        mTrackErrorFixer = trackErrorFixer;
    }

    /**
     * Told the formats of a SABR stream's new session, once swapped in (see SabrSessionRefresher)
     */
    public void setStreamsRefreshListener(SabrSessionRefresher.Listener listener) {
        mStreamsRefreshListener = listener;
    }

    public void release() {
        mMediaDataSourceFactory = null;
        mSabrMediaDataSourceFactory = null;
        mSabrPrefetchDataSourceFactory = null;
        mSabrPieceDataSourceFactory = null;
        mSabrWarmingDataSourceFactory = null;
        mDashMediaDataSourceFactory = null;
        mBuiltDataSource = -1;
        mBuiltEngine = null;
    }

    @NonNull
    private DefaultSsChunkSource.Factory getSsChunkSourceFactory() {
        return new DefaultSsChunkSource.Factory(getMediaDataSourceFactory());
    }

    @NonNull
    private SabrChunkSource.Factory getSabrChunkSourceFactory() {
        return new DefaultSabrChunkSource.Factory(getSabrMediaDataSourceFactory(), getSabrPrefetchDataSourceFactory(),
                getSabrPieceDataSourceFactory(), getSabrWarmingDataSourceFactory(), LoadsInFlight::track, MAX_SEGMENTS_PER_LOAD);
    }

    @NonNull
    private DashChunkSource.Factory getDashChunkSourceFactory() {
        return new DefaultDashChunkSource.Factory(getMediaDataSourceFactory(), MAX_SEGMENTS_PER_LOAD);
    }

    /**
     * SABR answers within milliseconds when healthy. A media network that doesn't answer
     * (e.g. an ISP cache node hanging on cache misses) must fail fast, so the chunk source
     * switches to the alternate network before the buffer runs dry. An init request whose first
     * try hasn't answered in a while is sent again at once (see SabrInitRetryDataSource). A video's
     * media response that crawls is ended where it got to, for the rest to be asked for again (see
     * CrawlCutDataSource). OkHttp's init requests each get a spare connection for the track's first
     * media request (see SabrSpareConnection).
     */
    private DataSource.Factory getSabrMediaDataSourceFactory() {
        releaseIfEngineChanged();

        if (mSabrMediaDataSourceFactory == null) {
            DataSource.Factory factory = buildAdaptiveDataSourceFactory(SABR_READ_TIMEOUT_MS);
            // The engine built just above (see #buildHttpDataSourceFactory): the spare connection is made in OkHttp's pool
            // The default engine's as well, in its own pool (see DefaultEngineSpareConnection), and Cronet's in its own, where it has no
            // HTTP/3 (see CronetSpareConnection)
            SabrInitRetryDataSource.SpareConnection spare = Utils.NETWORK_ENGINE_OKHTTP.equals(mBuiltEngine) ? new SabrSpareConnection()
                    : Utils.NETWORK_ENGINE_DEFAULT.equals(mBuiltEngine) ? new DefaultEngineSpareConnection(getMediaSslSocketFactory())
                    : Utils.NETWORK_ENGINE_CRONET.equals(mBuiltEngine) ? new CronetSpareConnection() : null;
            mSabrMediaDataSourceFactory = RestartableDataSource.wrap(CrawlCutDataSource.wrap(SabrInitRetryDataSource.wrap(factory, spare)));
        }

        return mSabrMediaDataSourceFactory;
    }

    /**
     * Of what's asked for ahead of a video over SABR (see SabrVodPrefetcher). Always OkHttp: it opens a connection for each response
     * (HTTP/1.1, see OkHttpCommons#fixStreamResetError). Cronet has them all share one (HTTP/3), and on a TV what was asked for ahead took
     * from the player's own there (yuliskov/SmartTube #6700, 2026-12-20). None of the player's own listeners: no load waits for its
     * connections, and a Cronet player's lookups and connects aren't OkHttp's.
     */
    private DataSource.Factory getSabrPrefetchDataSourceFactory() {
        if (mSabrPrefetchDataSourceFactory == null) {
            mSabrPrefetchDataSourceFactory = buildSabrPrefetchDataSourceFactory(SABR_READ_TIMEOUT_MS);
        }

        return mSabrPrefetchDataSourceFactory;
    }

    /**
     * Of what a video's edge has cached already, read by its direct URL (see SabrDirectSegment): its bytes come within 100 ms. One that
     * brings none for so long stands still, for up to 9 s (2026-12-24), and the other edge may have them. As long as the player's own on a
     * path whose answers take longer (2-3 s on the China paths, see AdaptiveReadTimeout): each piece would time out there.
     */
    private DataSource.Factory getSabrPieceDataSourceFactory() {
        if (mSabrPieceDataSourceFactory == null) {
            DataSource.Factory shortFactory = buildSabrPrefetchDataSourceFactory(SABR_PIECE_TIMEOUT_MS);
            DataSource.Factory longFactory = getSabrPrefetchDataSourceFactory();
            mSabrPieceDataSourceFactory = () -> (AdaptiveReadTimeout.getInitRetryMs(SABR_PIECE_TIMEOUT_MS) > SABR_PIECE_TIMEOUT_MS
                    ? longFactory : shortFactory).createDataSource();
        }

        return mSabrPieceDataSourceFactory;
    }

    /**
     * Of what a video's edge is made to cache (see SabrCacheWarmer): a block took up to 31 s to come (2026-12-23), asked for again it
     * comes no sooner, and nothing waits for the answer itself
     */
    private DataSource.Factory getSabrWarmingDataSourceFactory() {
        if (mSabrWarmingDataSourceFactory == null) {
            mSabrWarmingDataSourceFactory = buildSabrWarmingDataSourceFactory();
        }

        return mSabrWarmingDataSourceFactory;
    }

    /**
     * See #getSabrWarmingDataSourceFactory. For a video that isn't opened yet too (see NextVideoWarmer).
     */
    static DataSource.Factory buildSabrWarmingDataSourceFactory() {
        return buildSabrPrefetchDataSourceFactory(SABR_WARMING_TIMEOUT_MS);
    }

    /**
     * Of the first request of a video that isn't opened yet (see SabrHeldStart): answered as the player's own, or not needed. Its
     * connection stays in OkHttp's pool, for the start's.
     */
    static DataSource.Factory buildSabrAheadDataSourceFactory() {
        return buildSabrPrefetchDataSourceFactory(SABR_READ_TIMEOUT_MS);
    }

    private static DataSource.Factory buildSabrPrefetchDataSourceFactory(int readTimeoutMs) {
        OkHttpClient client = keepAddressOrder(OkHttpManager.instance().getClient().newBuilder())
                .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
                .build();
        // A segment read by its direct URL is, on its load's thread (see SabrDirectSegment): a seek ends it
        OkHttpDataSourceFactory dataSourceFactory = new OkHttpDataSourceFactory(new CancelableCalls(client), USER_AGENT);
        addCommonHeaders(dataSourceFactory);

        return dataSourceFactory;
    }

    /**
     * Of a video's formats (see #fromDashFormatInfo), not a live stream's: its segments may be answered late. One the server doesn't
     * have yet is held until it exists (hang=1), up to a segment's duration (5 s), and an edge that doesn't have one cached took 9 s at
     * times (upstream SmartTube #6009). Cut at 4 s, such a segment failed every retry and the playback with them.
     */
    private DashChunkSource.Factory getDashFormatsChunkSourceFactory() {
        return new DefaultDashChunkSource.Factory(getDashMediaDataSourceFactory(), MAX_SEGMENTS_PER_LOAD);
    }

    /**
     * Of a live stream with short segments (see LiveSegmentPrefetcher): a new one for each stream, as it keeps the stream's segments.
     * Not the formats' read timeout (see getDashFormatsChunkSourceFactory).
     */
    private DashChunkSource.Factory getLivePrefetchChunkSourceFactory() {
        return new DefaultDashChunkSource.Factory(new LiveSegmentPrefetcher(getMediaDataSourceFactory()), MAX_SEGMENTS_PER_LOAD);
    }

    /**
     * Of a stream that ended and isn't processed yet, with short segments (see LiveSegmentPrefetcher#ofEndedStream): a new one for each
     * stream, as it keeps the stream's segments. Its segments all exist, none is held: the formats' read timeout, as before it was
     * asked for ahead (see getDashFormatsChunkSourceFactory).
     */
    private static DashChunkSource.Factory getEndedStreamPrefetchChunkSourceFactory(LiveSegmentPrefetcher prefetcher) {
        return new DefaultDashChunkSource.Factory(prefetcher, MAX_SEGMENTS_PER_LOAD);
    }

    /**
     * A host that doesn't answer is left for the ones the YouTube app falls back to (see GoogleVideoFallback). An init chunk that hasn't
     * answered in a while is asked for again on another connection, and so is a media segment asked for while the player has nothing to
     * play, a first segment among them (see HedgedDataSource). A segment that crawls is ended where it got to and tried again from
     * there, under the fallback, which takes its cut for its host's failure (see CrawlCutDataSource).
     */
    private DataSource.Factory getDashMediaDataSourceFactory() {
        releaseIfEngineChanged();

        if (mDashMediaDataSourceFactory == null) {
            mDashMediaDataSourceFactory = RestartableDataSource.wrap(HedgedDataSource.wrap(GoogleVideoFallbackDataSource.wrapVod(
                    CrawlCutDataSource.wrap(buildAdaptiveDataSourceFactory(DASH_READ_TIMEOUT_MS)))));
        }

        return mDashMediaDataSourceFactory;
    }

    /**
     * Of the live streams, HLS and progressive URLs. A host that doesn't answer is left as the formats' (see
     * getDashMediaDataSourceFactory). Not SABR's (see getSabrMediaDataSourceFactory). Their read timeout under the long buffering's 20 s
     * (see #LIVE_READ_TIMEOUT_MS). A request whose opening hangs while the player has nothing to play is asked for again on another
     * connection, the first answer read (see HedgedDataSource#wrapWatched): Z16EV9TS #2, #3 and CVA62TES #4, a live stream's segment
     * openings that hung 8 s each in their handshake while others to the same servers took 0.1 s.
     */
    private DataSource.Factory getMediaDataSourceFactory() {
        releaseIfEngineChanged();

        if (mMediaDataSourceFactory == null) {
            mMediaDataSourceFactory = HedgedDataSource.wrapWatched(GoogleVideoFallbackDataSource.wrap(
                    buildDataSourceFactory(USE_BANDWIDTH_METER, LIVE_READ_TIMEOUT_MS)));
        }

        return mMediaDataSourceFactory;
    }

    // EXO: 2.10 - 2.12
    private static class StaticDashManifestParser extends DashManifestParser {
        @Override
        protected DashManifest buildMediaPresentationDescription(
                long availabilityStartTime,
                long durationMs,
                long minBufferTimeMs,
                boolean dynamic,
                long minUpdateTimeMs,
                long timeShiftBufferDepthMs,
                long suggestedPresentationDelayMs,
                long publishTimeMs,
                ProgramInformation programInformation,
                UtcTimingElement utcTiming,
                Uri location,
                List<Period> periods) {
            return new DashManifest(
                    availabilityStartTime,
                    durationMs,
                    minBufferTimeMs,
                    false,
                    minUpdateTimeMs,
                    timeShiftBufferDepthMs,
                    suggestedPresentationDelayMs,
                    publishTimeMs,
                    programInformation,
                    utcTiming,
                    location,
                    periods);
        }
    }

    // EXO: 2.13
    //private static class StaticDashManifestParser extends DashManifestParser {
    //    @Override
    //    protected DashManifest buildMediaPresentationDescription(
    //            long availabilityStartTime,
    //            long durationMs,
    //            long minBufferTimeMs,
    //            boolean dynamic,
    //            long minUpdateTimeMs,
    //            long timeShiftBufferDepthMs,
    //            long suggestedPresentationDelayMs,
    //            long publishTimeMs,
    //            @Nullable ProgramInformation programInformation,
    //            @Nullable UtcTimingElement utcTiming,
    //            @Nullable ServiceDescriptionElement serviceDescription,
    //            @Nullable Uri location,
    //            List<Period> periods) {
    //        return new DashManifest(
    //                availabilityStartTime,
    //                durationMs,
    //                minBufferTimeMs,
    //                false,
    //                minUpdateTimeMs,
    //                timeShiftBufferDepthMs,
    //                suggestedPresentationDelayMs,
    //                publishTimeMs,
    //                programInformation,
    //                utcTiming,
    //                serviceDescription,
    //                location,
    //                periods);
    //    }
    //}
}
