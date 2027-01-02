package com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.renderer;

import android.content.Context;
import android.os.Handler;
import androidx.annotation.Nullable;
import com.google.android.exoplayer2.audio.AudioRendererEventListener;
import com.google.android.exoplayer2.audio.AudioSink;
import com.google.android.exoplayer2.audio.DefaultAudioSink;
import com.google.android.exoplayer2.audio.MediaCodecAudioRenderer;
import com.google.android.exoplayer2.drm.DrmSessionManager;
import com.google.android.exoplayer2.drm.FrameworkMediaCrypto;
import com.google.android.exoplayer2.mediacodec.MediaCodecSelector;

public class DelayMediaCodecAudioRenderer extends MediaCodecAudioRenderer {
    private static final String TAG = DelayMediaCodecAudioRenderer.class.getSimpleName();
    private long mDelayUs;
    private final AudioSink mAudioSink;
    private boolean mIsAudioSyncFixEnabled;

    // Exo 2.9
    //public CustomMediaCodecAudioRenderer(Context context, MediaCodecSelector mediaCodecSelector,
    //                                           @Nullable DrmSessionManager<FrameworkMediaCrypto> drmSessionManager,
    //                                           boolean playClearSamplesWithoutKeys, @Nullable Handler eventHandler,
    //                                           @Nullable AudioRendererEventListener eventListener, AudioSink audioSink) {
    //    super(context, mediaCodecSelector, drmSessionManager, playClearSamplesWithoutKeys, eventHandler, eventListener, audioSink);
    //}

    // Exo 2.10, 2.11
    public DelayMediaCodecAudioRenderer(Context context, MediaCodecSelector mediaCodecSelector,
                                        @Nullable DrmSessionManager<FrameworkMediaCrypto> drmSessionManager,
                                        boolean playClearSamplesWithoutKeys, boolean enableDecoderFallback, @Nullable Handler eventHandler,
                                        @Nullable AudioRendererEventListener eventListener, AudioSink audioSink) {
        super(context, mediaCodecSelector, drmSessionManager, playClearSamplesWithoutKeys, enableDecoderFallback, eventHandler, eventListener, audioSink);
        mAudioSink = audioSink;
    }

    // Exo 2.12, 2.13
    //public DelayMediaCodecAudioRenderer(Context context, MediaCodecSelector mediaCodecSelector,
    //                                        boolean enableDecoderFallback, @Nullable Handler eventHandler,
    //                                        @Nullable AudioRendererEventListener eventListener, AudioSink audioSink) {
    //    super(context, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener, audioSink);
    //}

    @Override
    public long getPositionUs() {
        return super.getPositionUs() + mDelayUs;
    }

    public void setAudioDelayMs(int delayMs) {
        mDelayUs = delayMs * 1_000L; // FIX (fork): an int turned a delay over 35 minutes into the opposite one

        // FIX (fork): tunneled, the position below doesn't time the video
        if (mAudioSink instanceof DefaultAudioSink) {
            ((DefaultAudioSink) mAudioSink).setTunnelingAudioDelayUs(mDelayUs);
        }
    }

    public int getAudioDelayMs() {
        return (int) (mDelayUs / 1_000);
    }

    /**
     * Disables the use of AudioTrack.getTimestamp for all the tracks to come, a seek or the next video making a new one. The position goes
     * by AudioTrack.getPlaybackHeadPosition instead, which might help if the first one drifts but the second one doesn't.
     */
    public void enableAudioSyncFix(boolean enable) {
        mIsAudioSyncFixEnabled = enable;

        if (mAudioSink instanceof DefaultAudioSink) {
            ((DefaultAudioSink) mAudioSink).setAudioTimestampsDisabled(enable);
        }
    }

    public boolean isAudioSyncFixEnabled() {
        return mIsAudioSyncFixEnabled;
    }
}
