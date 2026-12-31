package com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.renderer;

import android.content.Context;
import android.media.MediaCodec;
import android.os.Build.VERSION;
import android.os.Handler;
import android.os.SystemClock;
import android.view.Surface;
import androidx.annotation.Nullable;
import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.ExoPlaybackException;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.decoder.DecoderInputBuffer;
import com.google.android.exoplayer2.drm.DrmSessionManager;
import com.google.android.exoplayer2.drm.FrameworkMediaCrypto;
import com.google.android.exoplayer2.mediacodec.MediaCodecInfo;
import com.google.android.exoplayer2.mediacodec.MediaCodecSelector;
import com.google.android.exoplayer2.source.SampleStream;
import com.google.android.exoplayer2.source.chunk.ChunkSampleStream;
import com.google.android.exoplayer2.util.MimeTypes;
import com.google.android.exoplayer2.video.MediaCodecVideoRenderer;
import com.google.android.exoplayer2.video.VideoRendererEventListener;
import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.smartyoutubetv2.common.diagnostics.TunneledFrames;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.FrameThinning;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.other.KeyframeResume;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.ExoUtils;

import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public class DebugInfoMediaCodecVideoRenderer extends MediaCodecVideoRenderer {
    /**
     * Told, on the playback thread, of the keyframe the decoder started from to reach a position (see #setKeyframeListener)
     */
    public interface KeyframeListener {
        /**
         * @param keyframeUs its time, as a seek's (the period's)
         * @param positionUs the position it's decoded to, as a seek's
         * @param isTunneled told as the keyframe is given to a tunneled decoder, which shows no frame on its way to the position:
         *                   of every position it's sent to, however near its keyframe is (see #onQueueInputBuffer)
         */
        void onDecodedFromKeyframe(long keyframeUs, long positionUs, boolean isTunneled);
    }

    @Nullable
    private volatile KeyframeListener mKeyframeListener;
    /**
     * The codec goes when the renderer is disabled next (see MSG_RELEASE_CODEC). On the playback thread.
     */
    private boolean mIsCodecReleaseAsked;
    private static final String TAG = DebugInfoMediaCodecVideoRenderer.class.getSimpleName();
    /**
     * Shows the next decoded frame while paused. Payload: the request number, see {@link #getLastFrameStepRequest()}.
     */
    public static final int MSG_FRAME_STEP = C.MSG_CUSTOM_BASE + 1;
    /**
     * Does nothing, but wakes the paused playback loop, which otherwise renders once a second.
     */
    public static final int MSG_FRAME_STEP_WAKE = C.MSG_CUSTOM_BASE + 2;
    /**
     * Releases the codec as the renderer is disabled next (a stop, see ExoPlayerController#releaseVideoDecoderOnReset), or now when it
     * is already: not kept for the next source, as foreground mode keeps it.
     */
    public static final int MSG_RELEASE_CODEC = C.MSG_CUSTOM_BASE + 3;
    /**
     * The tunneled decoders that reported a frame past the first (see {@link #isRenderedCountKnown()})
     */
    private static final Set<String> sFrameReportingDecoders = Collections.synchronizedSet(new HashSet<>());
    private int mFrameIndex;
    private boolean mIsSetOutputSurfaceWorkaroundEnabled;
    // Playback thread only
    private int mPendingFrameSteps;
    // Read by the main thread
    private volatile boolean mHasPendingFrameSteps;
    private volatile int mLastFrameStepRequest;
    private volatile long mFrameStepPresentationTimeUs = C.TIME_UNSET;
    private volatile int mFrameStepRequest;
    private volatile int mFrameStepCount;
    private volatile boolean mIsFrameStepSupported;
    /**
     * Of the frames decoded only to reach the position (e.g. a resume's, from the keyframe before it), since the renderer was enabled
     * or its position reset: how many, and when the first was ({@link SystemClock#elapsedRealtime()}, -1 for none). Read by the main
     * thread at the first frame (see VideoStarts#onFirstFrame).
     */
    private volatile int mSkippedToPosition;
    private volatile long mSkipStartMs = -1;
    /**
     * A frame at or past the position came out of the decoder since the renderer was enabled or its position reset: it got there (see
     * #hasReachedPosition). Read by the main thread.
     */
    private volatile boolean mHasReachedPosition;
    /**
     * Tunneled, how far past the position the decoder is given samples: the rest waits in the renderer's queue (see
     * {@link #shouldFeedInput})
     */
    private static final long TUNNELED_FEED_AHEAD_US = 2_000_000;
    // Playback thread, read by the main one
    private volatile boolean mIsTunneling;
    @Nullable
    private String mDecoderName;
    // Read by the main thread
    private volatile boolean mIsRenderedCountKnown = true;
    /**
     * See #setMinInputSize, null for none. Set on the main thread, read on the playback one.
     */
    @Nullable
    private static volatile MinInputSize sMinInputSize;
    /**
     * In the renderer's time ({@link C#TIME_UNSET} for none): the position it was last rendered at, the last sample given to the decoder
     * since its codec was flushed, and the last frame a tunneled decoder said it showed since the renderer was enabled, with when it
     * said so ({@link SystemClock#elapsedRealtime()}, -1 for none). Set on the playback thread, read by the main one too (see
     * {@link #getTunneledFrames()}).
     */
    private volatile long mPositionUs = C.TIME_UNSET;
    private volatile long mLastQueuedUs = C.TIME_UNSET;
    private volatile long mLastShownUs = C.TIME_UNSET;
    private volatile long mLastShownAtMs = -1;
    /**
     * {@link C#TIME_UNSET} for none: the position it was last sent to (a seek, or where it was enabled), in the renderer's time, and,
     * tunneled, that less the first sample given to the decoder since: how far before it the keyframe the decoder goes from is. Set on
     * the playback thread, the second read by the main one too (see {@link #getTunneledFrames()}).
     */
    private long mResetPositionUs = C.TIME_UNSET;
    private volatile long mKeyframeBehindUs = C.TIME_UNSET;
    /**
     * Of the stream it reads: what's added to its samples' time to get the renderer's (see BaseRenderer#readSource). Playback thread.
     */
    private long mStreamOffsetUs;
    /**
     * As it was last rendered: how far past the position the video track's samples are loaded (see {@link #getBufferedAheadUs()}). Set
     * on the playback thread, read by the main one.
     */
    private volatile long mBufferedAheadUs = C.TIME_UNSET;
    /**
     * Of the frame decoded and held for its time (see #processOutputBuffer): how far ahead of the position it was, and when that was
     * ({@link SystemClock#elapsedRealtime()}); {@link C#TIME_UNSET} for none. Set on the playback thread, read by the main one.
     */
    private volatile long mHeldFrameEarlyUs = C.TIME_UNSET;
    private volatile long mHeldFrameAtMs = -1;
    /**
     * The frames left out before they're decoded, faster than 1x (see #shouldDropInputBuffer), the target and the speed they were last
     * picked for, and the format of the samples read. Playback thread.
     */
    private final AvcFrameThinner mThinner = new AvcFrameThinner();
    private int mThinnedTarget;
    private float mThinnedSpeed;
    @Nullable
    private Format mInputFormat;
    /**
     * Since the position was set, in the period's time ({@link C#TIME_UNSET} for none): the last frame given to the surface, and the
     * latest one left out (see #getFrameBeforeLeftOutUs). Set on the playback thread, read by the main one.
     */
    private volatile long mLastRenderedUs = C.TIME_UNSET;
    private volatile long mLastLeftOutUs = C.TIME_UNSET;
    private final NewPictureCounter mNewPictures = new NewPictureCounter();

    // Exo 2.9
    //public DebugInfoMediaCodecVideoRenderer(Context context, MediaCodecSelector mediaCodecSelector, long allowedJoiningTimeMs,
    //                                     @Nullable DrmSessionManager<FrameworkMediaCrypto> drmSessionManager, boolean playClearSamplesWithoutKeys,
    //                                     @Nullable Handler eventHandler, @Nullable VideoRendererEventListener eventListener,
    //                                     int maxDroppedFramesToNotify) {
    //    super(context, mediaCodecSelector, allowedJoiningTimeMs, drmSessionManager, playClearSamplesWithoutKeys, eventHandler, eventListener,
    //            maxDroppedFramesToNotify);
    //}

    // Exo 2.10, 2.11
    public DebugInfoMediaCodecVideoRenderer(Context context, MediaCodecSelector mediaCodecSelector, long allowedJoiningTimeMs,
                                            @Nullable DrmSessionManager<FrameworkMediaCrypto> drmSessionManager, boolean playClearSamplesWithoutKeys, boolean enableDecoderFallback, @Nullable Handler eventHandler, @Nullable VideoRendererEventListener eventListener, int maxDroppedFramesToNotify) {
        super(context, mediaCodecSelector, allowedJoiningTimeMs, drmSessionManager, playClearSamplesWithoutKeys, enableDecoderFallback, eventHandler, eventListener, maxDroppedFramesToNotify);
    }

    // Exo 2.12, 2.13
    //public DebugInfoMediaCodecVideoRenderer(Context context, MediaCodecSelector mediaCodecSelector, long allowedJoiningTimeMs,
    //                                     boolean enableDecoderFallback, @Nullable Handler eventHandler,
    //                                     @Nullable VideoRendererEventListener eventListener, int maxDroppedFramesToNotify) {
    //    super(context, mediaCodecSelector, allowedJoiningTimeMs, enableDecoderFallback, eventHandler, eventListener, maxDroppedFramesToNotify);
    //}

    @Override
    protected CodecMaxValues getCodecMaxValues(
            MediaCodecInfo codecInfo, Format format, Format[] streamFormats) {
        ExoUtils.updateVideoDecoderInfo(codecInfo);

        CodecMaxValues values = super.getCodecMaxValues(codecInfo, format, streamFormats);
        MinInputSize min = sMinInputSize;

        // A sample of its type and size was bigger than the input buffer before (see #setMinInputSize): room for it
        if (min == null || min.bytes <= values.inputSize || !min.mimeType.equals(format.sampleMimeType)
                || (long) values.width * values.height < min.pixels) {
            return values;
        }

        return new CodecMaxValues(values.width, values.height, min.bytes);
    }

    /**
     * The decoders of the type configured from now on for pictures of the size or bigger take input samples of this size at least (in
     * bytes; a type null for ExoPlayer's own estimate again). ExoPlayer
     * sizes a 4K VP9 or HEVC decoder's input at pixels x 3/8, 3.1 MB (see MediaCodecVideoRenderer#getCodecMaxInputSize), and a sample
     * bigger failed the player, "Buffer too small (3145728 < 3567728)": MZX5291X #67, #126 and E9VB38VG #1 (5.4 MB) were each lowered to
     * 1440p for one big frame of a 4K the box plays (see ErrorFixerController).
     */
    public static void setMinInputSize(@Nullable String mimeType, int width, int height, int bytes) {
        sMinInputSize = mimeType != null && width > 0 && height > 0 && bytes > 0
                ? new MinInputSize(mimeType, (long) width * height, bytes) : null;
    }

    /**
     * Of the decoders of the type whose pictures are this many pixels or more (as configured, see #getCodecMaxValues): the others keep
     * ExoPlayer's estimate, a 360p AVC's buffers aren't a 4K VP9's
     */
    private static final class MinInputSize {
        final String mimeType;
        final long pixels;
        final int bytes;

        MinInputSize(String mimeType, long pixels, int bytes) {
            this.mimeType = mimeType;
            this.pixels = pixels;
            this.bytes = bytes;
        }
    }

    // Measure real fps.
    // Note, that you can't accurate measure frame rate because actual frame rate is the average frame rate for the whole video track!
    // 29.97fps test: https://www.youtube.com/watch?v=LXb3EKWsInQ (Costa Rica)
    // More info: https://github.com/google/ExoPlayer/issues/4088
    //@Override
    //protected void renderOutputBuffer(MediaCodec codec, int index, long presentationTimeUs) {
    //    super.renderOutputBuffer(codec, index, presentationTimeUs);
    //}
    //
    //@Override
    //protected void renderOutputBufferV21(MediaCodec codec, int index, long presentationTimeUs, long releaseTimeNs) {
    //    super.renderOutputBufferV21(codec, index, presentationTimeUs, releaseTimeNs);
    //
    //    mFrameIndex++;
    //
    //    Log.d(TAG, "Real fps: %s", 1_000_000f / (presentationTimeUs / mFrameIndex));
    //}

    @Override
    protected boolean codecNeedsSetOutputSurfaceWorkaround(String name) {
        // Null surface error on Android 9 (VERSION.SDK_INT >= 28) and above (appears on background audio playback)
        // Need to be enabled on older version of ExoPlayer (e.g. 2.10.6).
        // It's because there's no tweaks for modern devices.
        return mIsSetOutputSurfaceWorkaroundEnabled || super.codecNeedsSetOutputSurfaceWorkaround(name);
    }

    /**
     * Null surface error on Android 9 (VERSION.SDK_INT >= 28) and above (appears on background audio playback)<br/>
     * Need to be enabled on older version of ExoPlayer (e.g. 2.10.6).<br/>
     * It's because there's no tweaks for modern devices.
     */
    public void enableSetOutputSurfaceWorkaround(boolean enable) {
        mIsSetOutputSurfaceWorkaroundEnabled = enable;
    }

    @Override
    public void handleMessage(int messageType, @Nullable Object message) throws ExoPlaybackException {
        if (messageType == MSG_FRAME_STEP) {
            if (mIsFrameStepSupported) {
                setPendingFrameSteps(mPendingFrameSteps + 1);
            }
            mLastFrameStepRequest = (Integer) message;
        } else if (messageType == MSG_RELEASE_CODEC) {
            if (getState() == STATE_DISABLED) {
                releaseCodec();
            } else {
                mIsCodecReleaseAsked = true;
            }
        } else if (messageType != MSG_FRAME_STEP_WAKE) {
            super.handleMessage(messageType, message);
        }
    }

    @Override
    protected void onEnabled(boolean joining) throws ExoPlaybackException {
        super.onEnabled(joining);

        mIsTunneling = getConfiguration().tunnelingAudioSessionId != C.AUDIO_SESSION_ID_UNSET;
        // Tunneled frames go straight from the decoder to the display, so there's no decoded frame to hold back and release
        mIsFrameStepSupported = !mIsTunneling;
        mIsRenderedCountKnown = !mIsTunneling;
        resetSkippedToPosition();
        mPositionUs = C.TIME_UNSET;
        mLastQueuedUs = C.TIME_UNSET;
        mHeldFrameEarlyUs = C.TIME_UNSET;
        mLastShownUs = C.TIME_UNSET;
        mLastShownAtMs = -1;
        mBufferedAheadUs = C.TIME_UNSET;
    }

    @Override
    protected void onStreamChanged(Format[] formats, long offsetUs) throws ExoPlaybackException {
        super.onStreamChanged(formats, offsetUs);
        mStreamOffsetUs = offsetUs;
    }

    @Override
    public void render(long positionUs, long elapsedRealtimeUs) throws ExoPlaybackException {
        mPositionUs = positionUs;
        long bufferedUs = getStreamBufferedUs();
        mBufferedAheadUs = bufferedUs == C.TIME_UNSET || bufferedUs == C.TIME_END_OF_SOURCE ? bufferedUs : bufferedUs - positionUs;
        super.render(positionUs, elapsedRealtimeUs);
    }

    /**
     * Where the video track's samples are loaded to, in the renderer's time: {@link C#TIME_END_OF_SOURCE} to its end, {@link C#TIME_UNSET}
     * when its stream doesn't tell (a DASH or SABR one does, see ChunkSampleStream). Here, on the playback thread: its stream isn't
     * made to be read on another.
     */
    private long getStreamBufferedUs() {
        SampleStream stream = getStream();

        if (!(stream instanceof ChunkSampleStream)) {
            return C.TIME_UNSET;
        }

        long bufferedUs;

        try {
            bufferedUs = ((ChunkSampleStream<?>) stream).getBufferedPositionUs();
        } catch (RuntimeException e) {
            // Only told: the playback goes on whatever it is
            return C.TIME_UNSET;
        }

        return bufferedUs == C.TIME_END_OF_SOURCE || bufferedUs == C.TIME_UNSET ? bufferedUs : bufferedUs + mStreamOffsetUs;
    }

    /**
     * Tunneled, the decoder shows what it's given itself, when the clock gets there, and was given whatever it had room for: one that
     * frees its input as soon as it takes it would get all that's loaded of a stream of few small frames. The renderer then had no
     * sample left in its queue and wasn't ready, while the buffer counted as full and nothing more loaded: the player waited for good
     * (96YV3AK4: 6 fps at 160 kbps, 30-35 s buffered and nothing loaded for 20 s, each reload played 2 s more and stalled again). Given
     * no more than that past the position, the rest stays in the queue: the renderer is ready as an untunneled one is, and loading goes
     * on as the position nears what's buffered. At usual frame rates the decoder's own input buffers run out well before.
     */
    @Override
    protected boolean shouldFeedInput(long positionUs) {
        long queuedUs = mLastQueuedUs;

        return !mIsTunneling || queuedUs == C.TIME_UNSET || queuedUs - positionUs < TUNNELED_FEED_AHEAD_US;
    }

    @Override
    protected void onInputFormatChanged(Format newFormat) throws ExoPlaybackException {
        super.onInputFormatChanged(newFormat);
        mInputFormat = newFormat;
        mThinner.reset();
    }

    /**
     * Faster than 1x on a device that dropped frames there, some of an AVC video's aren't decoded (see FrameThinning, AvcFrameThinner).
     * Only while it plays: paused, a frame step shows each one (see #MSG_FRAME_STEP, #getFrameBeforeLeftOutUs), and a resume decodes to
     * its position as always (its pace is learnt, see KeyframeResume). Not tunneled: the decoder shows the frames itself, at 1x only (see
     * ExoPlayerController#applyTunnelingForSpeed).
     */
    @Override
    protected boolean shouldDropInputBuffer(DecoderInputBuffer buffer) {
        int target = FrameThinning.getTarget();
        float speed = getRendererOperatingRate();
        Format format = mInputFormat;

        if (target <= 0 || mIsTunneling || getState() != STATE_STARTED || buffer.isDecodeOnly() || buffer.data == null || format == null
                || !MimeTypes.VIDEO_H264.equals(format.sampleMimeType) || !FrameThinning.isBeyond(format.frameRate, speed)) {
            return false;
        }

        if (target != mThinnedTarget || speed != mThinnedSpeed) {
            mThinnedTarget = target;
            mThinnedSpeed = speed;
            mThinner.resetMeasure();
        }

        boolean isReference = buffer.isKeyFrame() || !AvcFrameThinner.isNonReference(buffer.data);
        boolean isDropped = mThinner.shouldDrop(buffer.timeUs, isReference, format.frameRate, speed, target);
        float keptShare = mThinner.getKeptShare();

        if (keptShare >= 0) {
            FrameThinning.onDecodedRate(keptShare * format.frameRate * speed);
        }

        if (isDropped) {
            mLastLeftOutUs = Math.max(mLastLeftOutUs, buffer.timeUs - mStreamOffsetUs);
        }

        return isDropped;
    }

    /**
     * The frame on screen, in the period's time, when frames after it were left out (see #shouldDropInputBuffer): the decoder holds the
     * next ones without them, and a frame step would skip them (see FrameStepper). {@link C#TIME_UNSET} for none left out.
     */
    public long getFrameBeforeLeftOutUs() {
        long renderedUs = mLastRenderedUs;

        return renderedUs != C.TIME_UNSET && mLastLeftOutUs > renderedUs ? renderedUs : C.TIME_UNSET;
    }

    @Override
    protected void renderOutputBufferV21(MediaCodec codec, int index, long presentationTimeUs, long releaseTimeNs) {
        super.renderOutputBufferV21(codec, index, presentationTimeUs, releaseTimeNs);
        mLastRenderedUs = presentationTimeUs;
        // One that's late is shown now, as one with no time is (see TweaksMediaCodecVideoRenderer)
        mNewPictures.onFrame(Math.max(releaseTimeNs, System.nanoTime()));
    }

    /**
     * @param refreshRate the screen's now, -1 when not known (see #getNewPictures)
     */
    public void setRefreshRate(float refreshRate) {
        mNewPictures.setRefreshRate(refreshRate);
    }

    /**
     * The screen's refreshes that got a new picture so far (see NewPictureCounter), -1 when not known: tunneled, the decoder shows the
     * frames itself
     */
    public long getNewPictures() {
        return mIsTunneling ? -1 : mNewPictures.getCount();
    }

    @Override
    protected void onQueueInputBuffer(DecoderInputBuffer buffer) {
        super.onQueueInputBuffer(buffer);

        if (mIsTunneling) {
            long queuedUs = mLastQueuedUs;
            mLastQueuedUs = queuedUs == C.TIME_UNSET ? buffer.timeUs : Math.max(queuedUs, buffer.timeUs);

            // The first since the position was set: the keyframe before it (see BaseRenderer#onPositionReset). The decoder goes from
            // there to the position, and processOutputBuffer, which tells the frames it took, doesn't run in tunneling: 4 of 7 tunneled
            // starts sent to a position froze, and how far each had to decode couldn't be told (H5B64KBE, Y1D66CNW).
            if (mKeyframeBehindUs == C.TIME_UNSET && mResetPositionUs != C.TIME_UNSET) {
                mKeyframeBehindUs = mResetPositionUs - buffer.timeUs;
                // Told here, the only place a tunneled decoder's keyframe is known: a resume goes back to it (see
                // ExoPlayerController#setResumePositionMs). 3ZDV41CQ #1: sent to 0:32 with its keyframe 4.5 s before, the picture
                // stood still 2.5 s with the sound on, and tunneling was turned off for it. The sample's time is the stream's and
                // its offset (see BaseRenderer#readSource), the position the renderer's: both less the offset are the period's.
                KeyframeListener listener = mKeyframeListener;

                if (listener != null) {
                    listener.onDecodedFromKeyframe(buffer.timeUs - mStreamOffsetUs, mResetPositionUs - mStreamOffsetUs, true);
                }
            }
        }
    }

    @Override
    protected void releaseCodec() {
        try {
            super.releaseCodec();
        } finally {
            // What it was given went with it
            mLastQueuedUs = C.TIME_UNSET;
            mHeldFrameEarlyUs = C.TIME_UNSET;
        mHeldFrameEarlyUs = C.TIME_UNSET;
        }
    }

    @Override
    protected boolean flushOrReleaseCodec() {
        try {
            return super.flushOrReleaseCodec();
        } finally {
            mLastQueuedUs = C.TIME_UNSET;
            mHeldFrameEarlyUs = C.TIME_UNSET;
        mHeldFrameEarlyUs = C.TIME_UNSET;
        }
    }

    @Override
    protected void onCodecInitialized(String name, long initializedTimestampMs, long initializationDurationMs) {
        super.onCodecInitialized(name, initializedTimestampMs, initializationDurationMs);

        mDecoderName = name;
        mIsRenderedCountKnown = !mIsTunneling || sFrameReportingDecoders.contains(name);
    }

    @Override
    protected void onProcessedTunneledBuffer(long presentationTimeUs) {
        super.onProcessedTunneledBuffer(presentationTimeUs);
        mLastShownUs = presentationTimeUs;
        mLastShownAtMs = SystemClock.elapsedRealtime();

        // A frame at or past the position it was sent to: it got there (see #hasReachedPosition). One before it isn't: the decoder
        // showed the frames from its keyframe on while the player buffered, then none till it caught up (3ZDV41CQ #1).
        if (mResetPositionUs != C.TIME_UNSET && presentationTimeUs >= mResetPositionUs) {
            mHasReachedPosition = true;
        }

        // Counted once the decoder has reported a frame past the first: it reports the frames it shows
        if (!mIsRenderedCountKnown && decoderCounters.renderedOutputBufferCount > 1) {
            if (mDecoderName != null) {
                sFrameReportingDecoders.add(mDecoderName);
            }

            mIsRenderedCountKnown = true;
        }
    }

    @Override
    protected void onStarted() {
        super.onStarted();
        setPendingFrameSteps(0); // a step is only for the frame on screen right now
    }

    @Override
    protected void onPositionReset(long positionUs, boolean joining) throws ExoPlaybackException {
        super.onPositionReset(positionUs, joining);
        setPendingFrameSteps(0);
        mThinner.reset();
        mLastRenderedUs = C.TIME_UNSET;
        mLastLeftOutUs = C.TIME_UNSET;
        resetSkippedToPosition();
        // The codec was flushed: what it was given is gone
        mLastQueuedUs = C.TIME_UNSET;
        mHeldFrameEarlyUs = C.TIME_UNSET;
        mResetPositionUs = positionUs;
        mKeyframeBehindUs = C.TIME_UNSET;
    }

    @Override
    protected void onDisabled() {
        super.onDisabled();

        // Asked to go with this stop (see MSG_RELEASE_CODEC): the flush that keeps it is undone
        if (mIsCodecReleaseAsked) {
            mIsCodecReleaseAsked = false;
            releaseCodec();
        }

        setPendingFrameSteps(0);
        mPositionUs = C.TIME_UNSET;
        mLastQueuedUs = C.TIME_UNSET;
        mHeldFrameEarlyUs = C.TIME_UNSET;
        mResetPositionUs = C.TIME_UNSET;
        mKeyframeBehindUs = C.TIME_UNSET;
        mBufferedAheadUs = C.TIME_UNSET;
    }

    @Override
    protected boolean processOutputBuffer(long positionUs, long elapsedRealtimeUs, MediaCodec codec, ByteBuffer buffer, int bufferIndex,
                                          int bufferFlags, long bufferPresentationTimeUs, boolean isDecodeOnlyBuffer, boolean isLastBuffer,
                                          Format format) throws ExoPlaybackException {
        // Skipped by the renderer at once: decoded only to get to the position
        if (isDecodeOnlyBuffer && !isLastBuffer) {
            if (mSkipStartMs < 0) {
                mSkipStartMs = SystemClock.elapsedRealtime();
                // The first frame decoded since the position was set: the keyframe before it
                KeyframeListener listener = mKeyframeListener;

                if (listener != null) {
                    long offsetUs = getOutputStreamOffsetUs();
                    // The position it was sent to, as the tunneled path tells it, not the clock's: an audio delay moves the clock (see
                    // DelayMediaCodecAudioRenderer#getPositionUs), and every resume read as "decoded to another position" and never
                    // went back to its keyframe. 8HZX9306, H83C8Z9R: with a 148 ms delay, 9 resumes decoded 1.1-4.1 s to the position
                    // (14.5 s in one hour), where 36 resumes on devices with no delay went back.
                    long sentToUs = mResetPositionUs != C.TIME_UNSET ? mResetPositionUs : positionUs;
                    listener.onDecodedFromKeyframe(bufferPresentationTimeUs - offsetUs, sentToUs - offsetUs, false);
                }
            }

            mSkippedToPosition++;
        } else if (!isDecodeOnlyBuffer) {
            if (!mHasReachedPosition && mSkipStartMs >= 0) {
                // The decoder's pace to the position, for the next resume's decision
                KeyframeResume.onReached(format != null ? format.height : Format.NO_VALUE, mSkippedToPosition,
                        SystemClock.elapsedRealtime() - mSkipStartMs);
            }

            mHasReachedPosition = true;
        }

        if (super.processOutputBuffer(positionUs, elapsedRealtimeUs, codec, buffer, bufferIndex, bufferFlags, bufferPresentationTimeUs,
                isDecodeOnlyBuffer, isLastBuffer, format)) {
            mHeldFrameEarlyUs = C.TIME_UNSET;
            return true;
        }

        // Decoded, and held for its time: the picture stays till then (see #getNextFrameDueInMs)
        if (!isDecodeOnlyBuffer) {
            mHeldFrameEarlyUs = toPlayoutTimeUs(bufferPresentationTimeUs - positionUs);
            mHeldFrameAtMs = SystemClock.elapsedRealtime();
        }

        if (mPendingFrameSteps == 0 || isDecodeOnlyBuffer || getState() == STATE_STARTED) {
            return false;
        }

        // Paused, so this decoded frame would wait for playback to reach it. Show it now: a step that needs no seek.
        long presentationTimeUs = bufferPresentationTimeUs - getOutputStreamOffsetUs();
        renderOutputBufferV21(codec, bufferIndex, presentationTimeUs, System.nanoTime());
        mFrameStepPresentationTimeUs = presentationTimeUs;
        mFrameStepRequest = mLastFrameStepRequest;
        mFrameStepCount++;
        setPendingFrameSteps(mPendingFrameSteps - 1);

        return true;
    }

    /**
     * In how long the frame decoded and held for its time is due, in ms: the picture stands still till then, the stream's own frame
     * spacing, not a freeze. 7ZBXTZ05 #2: a static picture's video, "6 fps" at 21 kbps, put out a frame every 0.2-1 s, and 3 s of one
     * picture were reported as a start freeze. -1 for none held (e.g. a decoder that gave nothing yet), or one due.
     */
    public long getNextFrameDueInMs() {
        long earlyUs = mHeldFrameEarlyUs;
        long atMs = mHeldFrameAtMs;

        if (earlyUs == C.TIME_UNSET || atMs < 0) {
            return -1;
        }

        long dueInMs = earlyUs / 1_000 - (SystemClock.elapsedRealtime() - atMs);

        return dueInMs > 0 ? dueInMs : -1;
    }

    /**
     * Whether the frames rendered are counted (see DecoderCounters#renderedOutputBufferCount). Tunneled frames are counted as the
     * decoder reports them shown (see MediaCodec.OnFrameRenderedListener), which Android doesn't promise for each frame: a decoder
     * that reported only the first leaves the count standing still while the picture moves. Not known till the decoder in use has
     * reported a frame past the first, in this run of the app.
     */
    public boolean isRenderedCountKnown() {
        return mIsRenderedCountKnown;
    }

    /**
     * The decoder shows the frames itself, in step with the audio (see Configuration#tunnelingAudioSessionId)
     */
    public boolean isTunneling() {
        return mIsTunneling;
    }

    /**
     * Where a tunneled decoder is at against the position, null when it isn't tunneled: the frames it shows aren't the renderer's to
     * see, only what it says it showed (see MediaCodec.OnFrameRenderedListener). A picture that stands still while the position moves
     * is told apart by it: the frames given ahead and not shown (late, dropped by the decoder), or none given.
     */
    @Nullable
    public TunneledFrames getTunneledFrames() {
        if (!mIsTunneling) {
            return null;
        }

        long positionUs = mPositionUs;
        long shownUs = mLastShownUs;
        long shownAtMs = mLastShownAtMs;
        long queuedUs = mLastQueuedUs;
        long keyframeBehindUs = mKeyframeBehindUs;
        boolean hasPosition = positionUs != C.TIME_UNSET;

        return new TunneledFrames(
                hasPosition && shownUs != C.TIME_UNSET ? (positionUs - shownUs) / 1_000 : null,
                shownAtMs >= 0 ? SystemClock.elapsedRealtime() - shownAtMs : null,
                hasPosition && queuedUs != C.TIME_UNSET ? (queuedUs - positionUs) / 1_000 : null,
                keyframeBehindUs != C.TIME_UNSET ? keyframeBehindUs / 1_000 : null);
    }

    /**
     * As it was last rendered, how far past the position the video track's samples are loaded, the video's alone (the player's buffered
     * position is the least of its tracks): {@link C#TIME_END_OF_SOURCE} to its end, {@link C#TIME_UNSET} when unknown (e.g. HLS, the
     * URL list's). Negative behind it. Of a decoder given nothing for a while, none means it had nothing to take, more that it took
     * nothing (T26RECBZ #1: no input for 2.1 s, 32 s buffered after).
     */
    public long getBufferedAheadUs() {
        return mBufferedAheadUs;
    }

    /**
     * E.g. a resume goes back to the keyframe (see ExoPlayerController#setResumePositionMs). In tunneling, where the decoder shows the
     * frames itself, it's told as the keyframe is given to the decoder (see #onQueueInputBuffer).
     */
    public void setKeyframeListener(@Nullable KeyframeListener listener) {
        mKeyframeListener = listener;
    }

    /**
     * The frames decoded only to reach the position since it was set (e.g. a resume's, from the keyframe before it)
     */
    public int getSkippedToPosition() {
        return mSkippedToPosition;
    }

    /**
     * When the first of them was decoded ({@link SystemClock#elapsedRealtime()}), -1 for none
     */
    public long getSkipStartMs() {
        return mSkipStartMs;
    }

    /**
     * The decoder got to the position it was sent to (e.g. a resume's): a frame there came out of it, and is shown as the playback
     * reaches it, at once for the first one. Going back to the keyframe before it then (see ExoPlayerController#setResumePositionMs)
     * saves nothing. Tunneled, a frame at or past the position was shown (see #onProcessedTunneledBuffer).
     */
    public boolean hasReachedPosition() {
        return mHasReachedPosition;
    }

    private void resetSkippedToPosition() {
        mSkipStartMs = -1;
        mSkippedToPosition = 0;
        mHasReachedPosition = false;
    }

    public boolean hasPendingFrameSteps() {
        return mHasPendingFrameSteps;
    }

    public int getLastFrameStepRequest() {
        return mLastFrameStepRequest;
    }

    /**
     * Presentation time (period time) of the frame the last step showed.
     */
    public long getFrameStepPresentationTimeUs() {
        return mFrameStepPresentationTimeUs;
    }

    /**
     * The last request received before the frame the last step showed.
     */
    public int getFrameStepRequest() {
        return mFrameStepRequest;
    }

    /**
     * Number of frames shown by steps so far. Bumped after the other frame step values are updated.
     */
    public int getFrameStepCount() {
        return mFrameStepCount;
    }

    private void setPendingFrameSteps(int count) {
        mPendingFrameSteps = count;
        mHasPendingFrameSteps = count > 0;
    }
}
