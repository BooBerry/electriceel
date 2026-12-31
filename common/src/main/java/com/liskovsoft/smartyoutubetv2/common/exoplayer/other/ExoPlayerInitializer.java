package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import android.content.Context;
import android.os.Build;
import android.os.Handler;
import androidx.annotation.Nullable;
import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.DefaultLoadControl;
import com.google.android.exoplayer2.DefaultRenderersFactory;
import com.google.android.exoplayer2.ExoPlayerFactory;
import com.google.android.exoplayer2.SeekParameters;
import com.google.android.exoplayer2.SimpleExoPlayer;
import com.google.android.exoplayer2.audio.AudioAttributes;
import com.google.android.exoplayer2.drm.DefaultDrmSessionManager;
import com.google.android.exoplayer2.drm.DrmSessionManager;
import com.google.android.exoplayer2.drm.ExoMediaDrm.KeyRequest;
import com.google.android.exoplayer2.drm.ExoMediaDrm.ProvisionRequest;
import com.google.android.exoplayer2.drm.FrameworkMediaCrypto;
import com.google.android.exoplayer2.drm.MediaDrmCallback;
import com.google.android.exoplayer2.drm.UnsupportedDrmException;
import com.google.android.exoplayer2.source.sabr.DefaultSabrChunkSource;
import com.google.android.exoplayer2.trackselection.DefaultTrackSelector;
import com.google.android.exoplayer2.upstream.BandwidthMeter;
import com.google.android.exoplayer2.upstream.TransferListener;
import com.liskovsoft.sharedutils.helpers.DeviceHelpers;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.HeapContents;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.LoadHolds;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;

import java.util.UUID;

public class ExoPlayerInitializer {
    private final int mMaxBufferBytes;
    private int mMaxBufferMs;
    private final PlayerData mPlayerData;
    private final PlayerTweaksData mPlayerTweaksData;
    private VolumeBooster mVolumeBooster;
    private float mVolumeBoost;
    private SimpleExoPlayer mPlayer;
    private static AudioAttributes sAudioAttributes;

    public ExoPlayerInitializer(Context context) {
        mPlayerData = PlayerData.instance(context);
        mPlayerTweaksData = PlayerTweaksData.instance(context);

        long deviceRam = DeviceHelpers.getDeviceRam(context);

        // If ram is too big, bigger then max int value DeviceRam will return a negative number...
        // use 196MB as that can only happens if device has more than 17GB of RAM, so 196 is enough and safe
        // https://github.com/yuliskov/SmartYouTubeTV/issues/532
        long ramBytes = deviceRam <= 0 ? 196_000_000 : deviceRam / 18;
        // The buffer is allocated on the app's heap, not the device's RAM: a third of it at most. 8 GB of RAM gave 442 MB for a 384 MB
        // heap, and a 4K60 video ran it out of memory at 383 MB (9E8WV5TE).
        long heapBytes = Runtime.getRuntime().maxMemory() / 3;
        mMaxBufferBytes = (int) Math.min(ramBytes, heapBytes);
    }

    public SimpleExoPlayer createPlayer(Context context, DefaultRenderersFactory renderersFactory, DefaultTrackSelector trackSelector) {
        DefaultLoadControl loadControl = createLoadControl();

        // HDR fix?
        //trackSelector.setParameters(trackSelector.buildUponParameters().setTunnelingAudioSessionId(C.generateAudioSessionIdV21(context)));

        // Old initializer. Its decisions not to load are timed in video starts (see VideoStarts).
        TimedLoadControl timedLoadControl = new TimedLoadControl(loadControl, mMaxBufferBytes);
        SimpleExoPlayer player = ExoPlayerFactory.newSimpleInstance(context, renderersFactory, trackSelector, timedLoadControl);
        // Told when the player buffers with play asked: a hold is let through then (see TimedLoadControl#isStarvedLoad)
        player.addListener(timedLoadControl);
        timedLoadControl.getStartBuffer().onLimits(mMaxBufferMs);
        StartBuffer.onPlayerMade(player, timedLoadControl.getStartBuffer());
        // Its buffer is the heap's: counted with what else the heap holds (see HeapContents)
        HeapContents.onPlayerMade(player, loadControl.getAllocator());

        // New initializer
        //SimpleExoPlayer player = ExoPlayerFactory.newSimpleInstance(
        //        context, renderersFactory, trackSelector, loadControl,
        //        null, new DummyBandwidthMeter(), new AnalyticsCollector.Factory(), Util.getLooper()
        //);

        //enableAudioFocus(player);

        // Lead to numbered errors
        //player.setRepeatMode(Player.REPEAT_MODE_ONE);

        // Fix still image while audio is playing (happens after format change or exit from sleep)
        //player.setPlayWhenReady(true);

        applyPlaybackFixes(player);

        // The video's real frame rate, 59.94 or 60, for the AFR (see AutoFrameRateHelper#getPlayFrameRate)
        FrameRateMeter.install(context);

        setupAudioFocus(player);

        setupVolumeBoost(player);

        mPlayer = player;

        return player;
    }

    private static AudioAttributes getAudioAttributes() {
        if (sAudioAttributes == null) {
            sAudioAttributes = new AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.CONTENT_TYPE_MOVIE)
                    .build();
        }

        return sAudioAttributes;
    }

    /**
     * Increase player's min/max buffer size to 60 secs
     * @return load control
     */
    private DefaultLoadControl createLoadControl() {
        DefaultLoadControl.Builder baseBuilder = new DefaultLoadControl.Builder();

        // Default values
        //DefaultLoadControl.DEFAULT_MIN_BUFFER_MS // 15_000
        //DefaultLoadControl.DEFAULT_MAX_BUFFER_MS // 50_000
        //DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS // 2_500
        //DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS // 5_000

        // Default values
        int minBufferMs = 30_000;
        int maxBufferMs = 30_000;
        int bufferForPlaybackMs = 2_500;
        int bufferForPlaybackAfterRebufferMs = 5_000;

        // The samples from the keyframe before the position are kept: a resume goes back to it inside the buffer, rather than loading
        // its segment again (see ExoPlayerController#setResumePositionMs). Up to a keyframe interval of video played.
        baseBuilder.setBackBuffer(0, true);

        switch (mPlayerData.getVideoBufferType()) {
            case PlayerData.BUFFER_HIGHEST:
                minBufferMs = 50_000;
                maxBufferMs = 100_000;
                // Infinite buffer works awfully on live streams. Constant stuttering.
                //maxBufferMs = 36_000_000; // technical infinity, recommended here a very high number, the max will be based on setTargetBufferBytes() value
                applyByteLimit(baseBuilder);
                break;
            case PlayerData.BUFFER_HIGH:
                minBufferMs = 50_000;
                maxBufferMs = 50_000;
                applyByteLimit(baseBuilder);
                break;
            case PlayerData.BUFFER_MEDIUM:
                //minBufferMs = 30_000;
                //maxBufferMs = 30_000;
                // 30 s of a 4K60 scene of 100 Mbps are 375 MB. The responses asked for ahead (see SabrVodPrefetcher) load such scenes
                // faster than before, and count toward the same bytes.
                applyByteLimit(baseBuilder);
                break;
            case PlayerData.BUFFER_LOW:
                minBufferMs = 5_000; // LIVE fix
                // A segment above the minimum (it was 5 s too). A SABR chunk's times are its request's guess, one segment long: with
                // min = max, an answer with no media read as 5 s buffered, the loading was held on it at once, and nothing asked the
                // source again till the position ran into it (KWBGDHPX's 47 held stalls, see TimedLoadControl#isStarvedLoad). With a
                // segment's room the load goes on after such an answer whenever under 5 s of media are ahead, and the same request
                // is made again while it still plays. The rest are let through when a renderer starves.
                maxBufferMs = 10_000;
                //bufferForPlaybackMs = 1_000;
                //bufferForPlaybackAfterRebufferMs = 1_000;
                break;
        }

        baseBuilder
                .setBufferDurationsMs(minBufferMs, maxBufferMs, bufferForPlaybackMs, bufferForPlaybackAfterRebufferMs);
        // Told with a stall while the loading is held (see LoadHolds#addDetails)
        LoadHolds.onLimits(minBufferMs, maxBufferMs);
        mMaxBufferMs = maxBufferMs;
        // What's asked for ahead of a video over SABR (see SabrVodPrefetcher): within the same buffer, its time and its bytes
        DefaultSabrChunkSource.setBufferLimits(maxBufferMs, mMaxBufferBytes);
        // A live stream's start at its head needs a segment more than these (see LiveStartBuffer)
        LiveStartBuffer.onLimits(bufferForPlaybackMs, bufferForPlaybackAfterRebufferMs);

        // Decrease buffer size?
        //baseBuilder.setAllocator(new DefaultAllocator(true, 16 * 1024));

        return baseBuilder.createDefaultLoadControl();
    }

    /**
     * The high and medium buffers' durations, held to the bytes the heap has room for (see mMaxBufferBytes). The durations alone let
     * a 4K60 video at 44 Mbps buffer 275 MB ahead, and as much again behind with the 50 s back buffer these kept, on a 384 MB heap:
     * HD8DF2S4 #2 ran out of memory at 383 MB (on the main thread, its subtitles' menu the victim). The byte target is the limit
     * below the minimum duration too: ExoPlayer's default puts the time first and loads to the minimum whatever the bytes (the
     * target only applied past 50 s, as HIGHEST's did). But for a track that would run out (see TimedLoadControl#MIN_LOADED_US). The
     * back buffer is only the keyframe before the position, as the others': the bytes behind count toward the same target, and 50 s
     * of them at such a bitrate would fill it alone, leaving nothing to load ahead.
     */
    private void applyByteLimit(DefaultLoadControl.Builder builder) {
        builder.setTargetBufferBytes(mMaxBufferBytes);
        builder.setPrioritizeTimeOverSizeThresholds(false);
    }

    private void setupVolumeBoost(SimpleExoPlayer player) {
        // 5.1 audio cannot be boosted (format isn't supported error)
        // also, other 2.0 tracks in 5.1 group is already too loud. so cancel them too.
        float volume = getWantedVolume();
        if (volume > 1f && Build.VERSION.SDK_INT >= 19) {
            mVolumeBooster = new VolumeBooster(true, volume, player);
            player.addAudioListener(mVolumeBooster);
        }
        mVolumeBoost = Math.max(volume, 1f);
    }

    private float getWantedVolume() {
        return mPlayerTweaksData.isPlayerAutoVolumeEnabled() ? mPlayerData.getPlayingVolume() * 2.0f : mPlayerData.getPlayingVolume();
    }

    /**
     * FIX (fork): the player's volume changed while it plays: the boost was only set as the player was made, so one from 200% to 100%
     * stayed boosted, and one from 100% to 200% wasn't
     */
    public void updateVolumeBoost() {
        if (mPlayer == null) {
            return;
        }

        float volume = getWantedVolume();

        if (volume <= 1f) {
            releaseVolumeBooster();
            mVolumeBoost = 1f;
        } else if (mVolumeBooster != null) {
            mVolumeBooster.setVolume(volume);
            mVolumeBoost = volume;
        } else {
            setupVolumeBoost(mPlayer);

            // The session is told as it's made only
            if (mVolumeBooster != null && mPlayer.getAudioSessionId() != C.AUDIO_SESSION_ID_UNSET) {
                mVolumeBooster.onAudioSessionId(mPlayer.getAudioSessionId());
            }
        }
    }

    private void releaseVolumeBooster() {
        if (mVolumeBooster == null) {
            return;
        }

        mVolumeBooster.release();

        if (mPlayer != null) {
            mPlayer.removeAudioListener(mVolumeBooster);
        }

        mVolumeBooster = null;
    }

    /**
     * Manage audio focus. E.g. use Spotify when audio is disabled.
     */
    private void setupAudioFocus(SimpleExoPlayer player) {
        if (player != null && mPlayerTweaksData.isAudioFocusEnabled()) {
            try {
                player.setAudioAttributes(getAudioAttributes(), true);
            } catch (SecurityException e) { // uid 10390 not allowed to perform TAKE_AUDIO_FOCUS
                e.printStackTrace();
            }
        }
    }

    private void applyPlaybackFixes(SimpleExoPlayer player) {
        // Try to fix decoder error on Nvidia Shield 2019.
        // Init resources as early as possible.
        //player.setForegroundMode(true);
        // NOTE: Avoid using seekParameters. ContentBlock hangs because of constant skipping to the segment start.
        // ContentBlock hangs on the last segment: https://www.youtube.com/watch?v=pYymRbfjKv8

        // Fix seeking on TextureView (some devices only)
        if (mPlayerTweaksData.isTextureViewEnabled()) {
            // Also, live stream (dash) seeking fix
            player.setSeekParameters(SeekParameters.CLOSEST_SYNC);
        }
    }

    public float getVolumeBoost() {
        return mVolumeBoost;
    }

    public void release() {
        releaseVolumeBooster();
        mPlayer = null;
    }

    private DrmSessionManager<FrameworkMediaCrypto> createDrmManager() {
        try {
            return DefaultDrmSessionManager.newWidevineInstance(new MediaDrmCallback() {
                @Override
                public byte[] executeProvisionRequest(UUID uuid, ProvisionRequest request) {
                    return new byte[0];
                }

                @Override
                public byte[] executeKeyRequest(UUID uuid, KeyRequest request) {
                    return new byte[0];
                }
            }, null);
        } catch (UnsupportedDrmException e) {
            e.printStackTrace();
        }

        return null;
    }

    private static final class DummyBandwidthMeter implements BandwidthMeter {
        @Override
        public long getBitrateEstimate() {
            return 0;
        }

        @Nullable
        @Override
        public TransferListener getTransferListener() {
            return null;
        }

        @Override
        public void addEventListener(Handler eventHandler, EventListener eventListener) {
            // Do nothing.
        }

        @Override
        public void removeEventListener(EventListener eventListener) {
            // Do nothing.
        }
    }
}
