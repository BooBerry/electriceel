package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import android.content.Context;

import androidx.annotation.Nullable;

import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TrackSelectorUtil;

/**
 * Faster than 1x on a device that dropped frames there, some of an AVC video's frames aren't decoded (see AvcFrameThinner): 60 fps at 2x is
 * 120 frames a second to decode, for a display that shows 60. The TVs that dropped them kept up with 60 a second in any codec (0-0.2 %
 * dropped), and dropped 1-90 % of 75 or more in every one: a Sansui's 1080p50 at 1.5x, a Changhong's and a Sony's 1080p60 at 2x. The
 * fix before was a smaller size: 720p30 for 1080p60 at 2x.
 * <p>
 * Only where the screen gets fewer new pictures than it would get thinned (see STARTS_BELOW): frames dropped late aren't what's seen. A
 * Fire TV Stick 4K (AFTKRT) dropped 54 of 180 frames a second of AVC 1080p60 at 3x, and its 60 Hz screen got a new picture at 92 % of
 * its refreshes; thinned to 60, almost none late and 83 %. Its software decoder, 720p60 at 2x, gave 9 new pictures a second, and 45
 * thinned to 45.
 * <p>
 * First TARGETS[0] frames a second, then the next one when it leaves the screen short too. What did is kept (see FrameDropCodecs) as a
 * codec of its own: "avc/short 1080p120" for every frame of 1080p60 at 2x, "avc/60 1080p120" for it thinned to 60.
 * <p>
 * For the video playing, set on the main thread, its target read by the renderer on the playback one.
 */
public final class FrameThinning {
    /**
     * Frames a second decoded: what a display shows, then fewer. Of YouTube's 60 fps AVC at 2x, 43-45 are reference frames, which
     * can't be left out.
     */
    private static final int[] TARGETS = {60, 45};
    /**
     * New pictures a second a 60 Hz screen gets at each target, on a decoder that keeps up with it: 48-53 and 44-46 on the Fire TV Stick
     * 4K, two frames being for the same refresh now and then. With as many or more, fewer frames decoded would show fewer.
     */
    private static final float[] STARTS_BELOW = {50, 44};
    /**
     * The last target left the screen short too: well below what it gives
     */
    private static final float SPENT_BELOW = 33;
    /**
     * The screen's the above are of. A slower one gets fewer in proportion, a faster one no more: the frames decoded are as many.
     */
    private static final float REFRESH_RATE = 60;
    /**
     * Still more frames a second decoded than this: the ones left are reference frames, a lower target leaves out no more
     */
    private static final float MAX_THINNED_RATE = 75;
    /**
     * And more of the video's frames than this: it has too few that can be left out (e.g. a live stream, made with none)
     */
    private static final float MAX_THINNED_SHARE = 0.8f;
    /**
     * 0 for every frame
     */
    private static volatile int sTarget;
    /**
     * Frames a second decoded with the target, -1 when not known yet
     */
    private static volatile float sDecodedRate = -1;
    /**
     * Too few of the video's frames can be left out (see MAX_THINNED_SHARE)
     */
    private static boolean sIsUnthinnable;
    /**
     * The last target left the screen short too, or no lower one would leave out more
     */
    private static boolean sIsSpent;

    private FrameThinning() {
    }

    /**
     * Another video: every frame is decoded till one of the starts below
     */
    public static void onNewVideo() {
        setTarget(0);
        sIsUnthinnable = false;
        sIsSpent = false;
    }

    /**
     * Frames a second to decode of a video thinned, 0 for every frame
     */
    public static int getTarget() {
        return sTarget;
    }

    /**
     * On the playback thread: the frames a second decoded with the target
     */
    public static void onDecodedRate(float framesPerSecond) {
        sDecodedRate = framesPerSecond;
    }

    /**
     * More frames a second at the speed than the first target
     */
    public static boolean isBeyond(float frameRate, float speed) {
        return speed > 1.01f && frameRate > 0 && frameRate * speed > TARGETS[0] + 1;
    }

    /**
     * The format would be decoded with fewer frames at the speed
     *
     * @param codec short (see TrackSelectorUtil#codecNameShort)
     */
    public static boolean canThin(@Nullable String codec, float frameRate, float speed) {
        return !sIsUnthinnable && TrackSelectorUtil.isAvcCodec(codec) && isBeyond(frameRate, speed);
    }

    /**
     * The format is decoded with fewer frames now, when it's the one playing
     */
    public static boolean isThinned(@Nullable String codec, float frameRate, float speed) {
        return sTarget > 0 && canThin(codec, frameRate, speed);
    }

    /**
     * The screen gets fewer new pictures than it would with the video thinned
     *
     * @param newPictures a second, -1 when not known: not short then
     * @param refreshRate the screen's
     */
    public static boolean isShort(float newPictures, float refreshRate) {
        return isBelow(STARTS_BELOW[0], newPictures, refreshRate);
    }

    private static boolean isBelow(float limit, float newPictures, float refreshRate) {
        return newPictures >= 0 && refreshRate > 0 && newPictures < limit * Math.min(refreshRate, REFRESH_RATE) / REFRESH_RATE;
    }

    /**
     * A format of any codec dropped frames at the speed with all of them decoded, and left the screen short (see #isShort): counted, for
     * the videos to come (see #wasShort)
     */
    public static void addShort(@Nullable Context context, String videoId, @Nullable String codec, int size, float frameRate, float speed) {
        if (codec != null && size > 0 && isBeyond(frameRate, speed)) {
            FrameDropCodecs.add(context, shortKindOf(codec, size, frameRate, speed), videoId);
        }
    }

    /**
     * The format left the screen short on the device at the speed (see #addShort), of this run or one before
     */
    public static boolean wasShort(@Nullable Context context, @Nullable String codec, int size, float frameRate, float speed) {
        return codec != null && size > 0 && isBeyond(frameRate, speed)
                && FrameDropCodecs.hasDropped(context, shortKindOf(codec, size, frameRate, speed));
    }

    private static String shortKindOf(String codec, int size, float frameRate, float speed) {
        return FrameDropCodecs.kindOf(codec + "/short", size, frameRate, speed);
    }

    /**
     * Nothing more to try for the frames dropped (see #onDropped): the last target left the screen short, or few can be left out
     */
    public static boolean isSpent() {
        return sIsSpent || sIsUnthinnable;
    }

    /**
     * The kind of FrameDropCodecs the format is played as: its own, or of the target it's thinned to, when it's thinned now or would be
     * as it left the screen short on the device (see #startIfShort)
     */
    public static String kindOf(@Nullable Context context, String codec, int size, float frameRate, float speed) {
        return isThinned(codec, frameRate, speed) || canThin(codec, frameRate, speed) && wasShort(context, codec, size, frameRate, speed)
                ? thinnedKindOf(context, size, frameRate, speed) : FrameDropCodecs.kindOf(codec, size, frameRate, speed);
    }

    /**
     * As #kindOf, of an AVC format thinned from its start, e.g. in place of another codec that left the screen short. Of the one playing
     * too: the targets above its own did (see #onDropped).
     */
    public static String thinnedKindOf(@Nullable Context context, int size, float frameRate, float speed) {
        return kindOf(findTarget(context, size, frameRate, speed), size, frameRate, speed);
    }

    private static String kindOf(int target, int size, float frameRate, float speed) {
        return FrameDropCodecs.kindOf("avc/" + target, size, frameRate, speed);
    }

    /**
     * The first target that hasn't left the screen short on the device at the size and rate: the last one when they all have
     */
    private static int findTarget(@Nullable Context context, int size, float frameRate, float speed) {
        for (int target : TARGETS) {
            if (!FrameDropCodecs.hasDropped(context, kindOf(target, size, frameRate, speed))) {
                return target;
            }
        }

        return TARGETS[TARGETS.length - 1];
    }

    /**
     * An AVC format is about to play in place of one that left the screen short: thinned from its start
     */
    public static void start(@Nullable Context context, int size, float frameRate, float speed) {
        sIsSpent = false;
        setTarget(findTarget(context, size, frameRate, speed));
    }

    /**
     * The format plays at the speed: thinned at once when it left the screen short on the device before, or when the video is already (its
     * target is picked again, the speed may be another one)
     */
    public static void startIfShort(@Nullable Context context, @Nullable String codec, int size, float frameRate, float speed) {
        if (canThin(codec, frameRate, speed) && (sTarget > 0 || wasShort(context, codec, size, frameRate, speed))) {
            start(context, size, frameRate, speed);
        }
    }

    /**
     * The format playing dropped frames at the speed, as it's decoded now. Left short of new pictures by it, the screen gets more with
     * fewer frames decoded from now on, and it's counted (see FrameDropCodecs). Nothing changes when it has more than that would give it
     * (see STARTS_BELOW), or with nothing more to try (see #isSpent).
     *
     * @param newPictures the screen got a second, -1 when not known
     * @param refreshRate the screen's
     * @return the frames a second to decode from now on, 0 when nothing changed
     */
    public static int onDropped(@Nullable Context context, String videoId, @Nullable String codec, int size, float frameRate, float speed,
            float newPictures, float refreshRate) {
        if (sIsSpent || !canThin(codec, frameRate, speed)) {
            return 0;
        }

        int current = sTarget;
        boolean isAllReferences = current > 0 && sDecodedRate > MAX_THINNED_RATE;

        if (isAllReferences && sDecodedRate > MAX_THINNED_SHARE * frameRate * speed) {
            // Dropped as it is, not as thinned: counted by its own kind from now on (see #kindOf)
            sIsUnthinnable = true;
            setTarget(0);
            return 0;
        }

        int next = isAllReferences ? 0 : current > 0 ? findLower(current) : findTarget(context, size, frameRate, speed);

        if (!isBelow(getLimit(next), newPictures, refreshRate)) {
            return 0;
        }

        if (current > 0) {
            FrameDropCodecs.add(context, kindOf(current, size, frameRate, speed), videoId);
        } else {
            addShort(context, videoId, codec, size, frameRate, speed);
        }

        if (next <= 0) {
            sIsSpent = true;
            return 0;
        }

        setTarget(next);

        return next;
    }

    /**
     * The new pictures a second below which the target is worth it, 0 for none left
     */
    private static float getLimit(int target) {
        for (int i = 0; i < TARGETS.length; i++) {
            if (TARGETS[i] == target) {
                return STARTS_BELOW[i];
            }
        }

        return SPENT_BELOW;
    }

    /**
     * 0 for none
     */
    private static int findLower(int current) {
        for (int target : TARGETS) {
            if (target < current) {
                return target;
            }
        }

        return 0;
    }

    private static void setTarget(int target) {
        if (target != sTarget) {
            sDecodedRate = -1;
            sTarget = target;
        }
    }
}
