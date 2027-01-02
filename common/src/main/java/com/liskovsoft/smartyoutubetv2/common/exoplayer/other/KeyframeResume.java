package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

/**
 * Whether a resume goes back to the keyframe before its position (see ExoPlayerController#setResumePositionMs): only when the decoder
 * would take longer to get to the position than going back costs. Going back flushes the decoder and shows a first frame again:
 * 54-116 ms on a Shield (CX17FXZW), 200-434 ms on an onn 4K Pro (6EZTNXBF). There, with every keyframe 500 ms or more before the
 * position gone back to, a 1080p60 resume whose 58 frames took 320 ms to decode played 282 ms later for it.
 */
public final class KeyframeResume {
    /**
     * The decoder would take at least this much longer to get to the position, for the resume to go back to the keyframe
     */
    static final long MIN_SAVED_MS = 500;
    /**
     * What a frame decoded only to get to the position takes, till the decoder has shown its own pace: up to 1080p (5.5 ms for
     * 1080p60 VP9 on an onn 4K Pro, 6EZTNXBF), and above it (7.9 ms for 4K60 VP9 on a Shield, AWHPECZK; 9-13 ms for 4K24 AV1 on an onn
     * 4K Pro, F8DMFX2M)
     */
    static final float FRAME_MS = 6;
    static final float LARGE_FRAME_MS = 9;
    private static final int LARGE_FRAME_HEIGHT = 1080;
    /**
     * Frames decoded, over this long at least, for the decoder's own pace to be gone by. An Amlogic box's AV1 decoder gave its first 14
     * frames of a 1080p25 resume at 4.5 ms each, then 13 ms each: 408 ms was told left, 1.3 s was (NBFFQG45 G1hi8wvhDjk). Its first
     * frames come out together, the ones it had decoded while it was given more.
     */
    static final int MIN_PACED_FRAMES = 15;
    static final long MIN_PACED_MS = 20;
    /**
     * The decoder's own pace is gone by alone only once it has decoded this long. Before, the slower of its pace and the usual one is
     * (see #getFrameMs): the frames that come out together at its start (see MIN_PACED_FRAMES) can be more than MIN_PACED_FRAMES. An
     * Amlogic box's AVC decoder gave the first frames of four 1080p30 resumes at 2-3 ms each, then 7-8.6 ms each: told "162 ms to go"
     * one took 608 ms, told "328 ms to go" another took 989 ms, and one went back to its keyframe only on its re-check, 816 ms in
     * (PQY6RA3A JjqlD2ilHPY).
     */
    static final long MIN_SETTLED_MS = 300;
    /**
     * Tunneled, a resume goes back to a keyframe this far or more before its position (see ExoPlayerController#setResumePositionMs):
     * the decoder shows the frames itself and none on its way to the position, so no pace tells how long it takes. The picture stood
     * still for it meanwhile, with the sound on: 2.5 s with the keyframe 4.5 s before, and tunneling was turned off for it (3ZDV41CQ #1).
     * So does a start sent to a position that isn't a resume, e.g. a timecode's (see ExoPlayerController#maybeResumeFromKeyframe).
     */
    public static final long TUNNELED_MIN_GAP_MS = 1_000;
    /**
     * A resume not gone back to is asked again once the time it was told left is up, and this much more (see #getRecheckDelayMs): the
     * decoder short of the position then took longer than it was told. At most this many times.
     */
    static final long RECHECK_MARGIN_MS = 100;
    public static final int MAX_RECHECKS = 3;
    /**
     * Of a video that doesn't tell its own
     */
    private static final float DEFAULT_FRAME_RATE = 30;
    /**
     * What a frame decoded only to get to the position took on this device of late, up to 1080p and above it (see #onReached): the
     * least of the resumes that got there, 0 for none yet. In place of FRAME_MS and LARGE_FRAME_MS till the decoder has shown its pace,
     * for LEARNED_KEEP_MS, and against the decoder's own while that may be its opening burst (see MIN_SETTLED_MS).
     * MR5Y9GWG: an HKC 720p TV's AVC decoder took 19-21 ms a 1080p frame, and six resumes told "319-393 ms to go" took 1.07-1.45 s,
     * 40-50 % of their starts.
     */
    private static volatile float sFrameMs;
    private static volatile float sLargeFrameMs;
    /**
     * A pace learnt is gone by this long from the last resume that told one, then the usual one again till a resume tells it anew (see
     * #getUsualFrameMs). A resume it sends back to its keyframe decodes no frame on the way and tells none, so a pace learnt too slow
     * would stay for the run: the least of the resumes that got there is still the network's when each of them waited for its media
     * (KX3NEPNX's 55 ms a frame would send every resume 10 frames or more past its keyframe back to it).
     */
    static final long LEARNED_KEEP_MS = 10 * 60_000;
    /**
     * When sFrameMs and sLargeFrameMs were last told, in the clock's time
     */
    private static volatile long sFrameAtMs;
    private static volatile long sLargeFrameAtMs;
    /**
     * Not the device's date, which may be set meanwhile. No Android dependency.
     */
    static Clock sClock = () -> System.nanoTime() / 1_000_000;

    interface Clock {
        long now();
    }

    private KeyframeResume() {
    }

    /**
     * The decoder got to a position (see DebugInfoMediaCodecVideoRenderer#processOutputBuffer): what its frames on the way took each
     * is its pace on this device, for the next resume's first decision. The least of them: one that waited for its media to load on
     * the way took longer than the decoder did (KX3NEPNX: 29 frames in 1588 ms with the first chunk still loading). Too few frames
     * tell none (see MIN_PACED_FRAMES).
     *
     * @param height of the video, 0 or less when not known
     * @param decodedFrames the frames decoded to get to the position
     * @param decodingMs from the first of them to the position's
     */
    public static void onReached(int height, int decodedFrames, long decodingMs) {
        if (decodedFrames < MIN_PACED_FRAMES || decodingMs < MIN_PACED_MS) {
            return;
        }

        float frameMs = (float) decodingMs / decodedFrames;
        long nowMs = sClock.now();

        if (height > LARGE_FRAME_HEIGHT) {
            sLargeFrameMs = isLearned(sLargeFrameMs, sLargeFrameAtMs, nowMs) ? Math.min(sLargeFrameMs, frameMs) : frameMs;
            sLargeFrameAtMs = nowMs;
        } else {
            sFrameMs = isLearned(sFrameMs, sFrameAtMs, nowMs) ? Math.min(sFrameMs, frameMs) : frameMs;
            sFrameAtMs = nowMs;
        }
    }

    /**
     * A pace was told, within LEARNED_KEEP_MS
     */
    private static boolean isLearned(float frameMs, long atMs, long nowMs) {
        return frameMs > 0 && nowMs - atMs <= LEARNED_KEEP_MS;
    }

    /**
     * What a frame decoded only to get to the position takes before the decoder has shown its pace: the device's own when a resume
     * told it within LEARNED_KEEP_MS (see #onReached), the usual one till then and after
     */
    private static float getUsualFrameMs(int height) {
        boolean isLarge = height > LARGE_FRAME_HEIGHT;
        float learned = isLarge ? sLargeFrameMs : sFrameMs;

        return isLearned(learned, isLarge ? sLargeFrameAtMs : sFrameAtMs, sClock.now()) ? learned : isLarge ? LARGE_FRAME_MS : FRAME_MS;
    }

    static void resetForTesting() {
        sFrameMs = 0;
        sLargeFrameMs = 0;
        sFrameAtMs = 0;
        sLargeFrameAtMs = 0;
    }

    /**
     * @param gapMs from the keyframe to the resume's position
     * @param frameRate of the video, 0 or less when not known
     * @param height of the video, 0 or less when not known
     * @param decodedFrames the frames decoded so far to get to the position (see DebugInfoMediaCodecVideoRenderer#getSkippedToPosition)
     * @param decodingMs since the first of them was decoded
     */
    public static boolean isWorthIt(long gapMs, float frameRate, int height, int decodedFrames, long decodingMs) {
        return getRemainingMs(gapMs, frameRate, height, decodedFrames, decodingMs) >= MIN_SAVED_MS;
    }

    /**
     * As #isWorthIt(long, float, int, int, long), with what the seek back costs on top: C933VEE6 #3 went back to a keyframe its audio
     * wasn't loaded from, and played 2.1 s later for the audio asked for again. So did 56 of 563 resumes that went back in the
     * submissions to 2027-01-01, each 0.5 s or more, 100 s in all.
     *
     * @param audioRequestMs the audio from the keyframe on isn't loaded: what asking for it takes, 0 for loaded
     */
    public static boolean isWorthIt(long gapMs, float frameRate, int height, int decodedFrames, long decodingMs, long audioRequestMs) {
        return getRemainingMs(gapMs, frameRate, height, decodedFrames, decodingMs) >= MIN_SAVED_MS + audioRequestMs;
    }

    /**
     * When a resume not gone back to is asked again (see MAX_RECHECKS), from now: the remaining time it was told, and a margin
     *
     * @param remainingMs as getRemainingMs told it
     */
    public static long getRecheckDelayMs(long remainingMs) {
        return Math.max(0, remainingMs) + RECHECK_MARGIN_MS;
    }

    /**
     * How long the decoder still takes to get to the position, as far as can be told (see #getFrameMs)
     */
    public static long getRemainingMs(long gapMs, float frameRate, int height, int decodedFrames, long decodingMs) {
        float remainingFrames = Math.max(0, gapMs * (frameRate > 0 ? frameRate : DEFAULT_FRAME_RATE) / 1_000 - decodedFrames);

        return Math.round(remainingFrames * getFrameMs(height, decodedFrames, decodingMs));
    }

    /**
     * What a frame on the way to the position is taken to cost: the usual one's till the decoder has shown a pace (see MIN_PACED_FRAMES,
     * #getUsualFrameMs), then the slower of its own and the usual one till it has decoded MIN_SETTLED_MS, its own from there. A pace
     * slower than the usual one counts as soon as it's shown: only a faster one may be its opening burst.
     */
    static float getFrameMs(int height, int decodedFrames, long decodingMs) {
        float usualMs = getUsualFrameMs(height);

        if (decodedFrames < MIN_PACED_FRAMES || decodingMs < MIN_PACED_MS) {
            return usualMs;
        }

        float ownMs = (float) decodingMs / decodedFrames;

        return decodingMs < MIN_SETTLED_MS ? Math.max(ownMs, usualMs) : ownMs;
    }

    /**
     * Tunneled (see TUNNELED_MIN_GAP_MS): the keyframe is far enough before the position to go back to
     *
     * @param gapMs from the keyframe to the resume's position
     */
    public static boolean isTunneledWorthIt(long gapMs) {
        return gapMs >= TUNNELED_MIN_GAP_MS;
    }
}
