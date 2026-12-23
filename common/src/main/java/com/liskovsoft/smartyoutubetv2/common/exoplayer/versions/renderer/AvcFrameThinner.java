package com.liskovsoft.smartyoutubetv2.common.exoplayer.versions.renderer;

import com.google.android.exoplayer2.C;

import java.nio.ByteBuffer;

/**
 * Picks the AVC frames left out before they're decoded, faster than 1x on a device that can't decode them all (see FrameThinning). Only
 * frames no other is decoded from (nal_ref_idc 0, 63-64 % of YouTube's 1080p60 AVC): the ones decoded are bit for bit the same without
 * them. Not VP9's nor AV1's: 0.4-2 % and 4-7 % of their frames are ones nothing refers to.
 * <p>
 * Between two reference frames, as many of the others as fit the target are kept, evenly spaced, what doesn't fit carried over to the
 * next ones: at 60 frames a second a 60 fps video at 1.5x and 2x gave a 60 Hz screen a new picture at 80-89 % of its refreshes (a Fire TV
 * Stick 4K's), two frames being for the same one now and then. The reference frame after a frame comes to the decoder before it, so both
 * are known by then.
 * <p>
 * Used on the playback thread.
 */
final class AvcFrameThinner {
    private static final int NAL_TYPE_SLICE = 1;
    private static final int NAL_TYPE_IDR_SLICE = 5;
    /**
     * The latest reference frames known: more than the ones a frame may come to the decoder after
     */
    private static final int MAX_REFERENCES = 16;
    /**
     * The rate decoded is told over this many frames (see #getKeptShare)
     */
    private static final int MEASURED_FRAMES = 120;
    /**
     * Their times, the earliest first
     */
    private final long[] mReferencesUs = new long[MAX_REFERENCES];
    private int mReferenceCount;
    /**
     * Of the frames between the last two reference frames looked at ({@link C#TIME_UNSET} for none): the times of these, how many frame
     * times apart they are, and how many of the frames between are kept
     */
    private long mFromUs = C.TIME_UNSET;
    private long mToUs = C.TIME_UNSET;
    private int mLength;
    private int mKeptBetween;
    /**
     * Frames that would have fit before, or were too many when negative
     */
    private double mCarry;
    private int mSeen;
    private int mKept;
    private float mKeptShare = -1;

    /**
     * Whether no other frame is decoded from the one of the sample, in Annex B (start codes, as ExoPlayer's extractors give it). By its
     * first slice: all the slices of a picture say the same.
     *
     * @param data from 0 to its position
     */
    static boolean isNonReference(ByteBuffer data) {
        int end = data.position();
        int zeros = 0;

        for (int i = 0; i + 1 < end; i++) {
            byte value = data.get(i);

            if (value == 0) {
                zeros++;
                continue;
            }

            if (value == 1 && zeros >= 2) {
                int header = data.get(i + 1);
                int type = header & 0x1F;

                if (type == NAL_TYPE_SLICE || type == NAL_TYPE_IDR_SLICE) {
                    return (header & 0x60) == 0;
                }
            }

            zeros = 0;
        }

        return false;
    }

    /**
     * The next frame, in the decoder's order
     *
     * @param frameRate the video's
     * @param speed the playback's
     * @param target the frames to decode a second
     * @return whether it's left out, never a reference one
     */
    boolean shouldDrop(long timeUs, boolean isReference, float frameRate, float speed, int target) {
        boolean isKept = isReference || shouldKeep(timeUs, frameRate, frameRate * speed / target);

        if (isReference) {
            addReference(timeUs);
        }

        mSeen++;
        mKept += isKept ? 1 : 0;

        if (mSeen >= MEASURED_FRAMES) {
            mKeptShare = (float) mKept / mSeen;
            mSeen = 0;
            mKept = 0;
        }

        return !isKept;
    }

    /**
     * Of the last MEASURED_FRAMES frames, the ones kept: 0-1, -1 till that many came. More than asked for when the stream has too few
     * frames that can be left out.
     */
    float getKeptShare() {
        return mKeptShare;
    }

    /**
     * The frames to come aren't of the ones before (e.g. a seek)
     */
    void reset() {
        mReferenceCount = 0;
        mFromUs = C.TIME_UNSET;
        mToUs = C.TIME_UNSET;
        mCarry = 0;
        resetMeasure();
    }

    /**
     * Another target or speed: the share kept is told anew
     */
    void resetMeasure() {
        mSeen = 0;
        mKept = 0;
        mKeptShare = -1;
    }

    /**
     * @param slot of the frames decoded, how many frame times one is after another
     */
    private boolean shouldKeep(long timeUs, float frameRate, double slot) {
        int next = 0;

        while (next < mReferenceCount && mReferencesUs[next] <= timeUs) {
            next++;
        }

        // Not between two known ones (e.g. the first frames after a seek)
        if (next == 0 || next == mReferenceCount) {
            return true;
        }

        long fromUs = mReferencesUs[next - 1];
        long toUs = mReferencesUs[next];

        if (fromUs != mFromUs || toUs != mToUs) {
            // The reference frames since the last ones looked at, with no frame between that could be left out
            if (mToUs != C.TIME_UNSET && fromUs > mToUs) {
                int references = 0;

                for (int i = 0; i < next; i++) {
                    references += mReferencesUs[i] > mToUs ? 1 : 0;
                }

                carry(toFrames(fromUs - mToUs, frameRate) / slot - references);
            }

            mFromUs = fromUs;
            mToUs = toUs;
            mLength = toFrames(toUs - fromUs, frameRate);
            double fitting = mLength / slot - 1 + mCarry;
            mKeptBetween = (int) Math.max(0, Math.min(mLength - 1, Math.floor(fitting + 1e-6)));
            mCarry = 0;
            carry(fitting - mKeptBetween);
        }

        int index = toFrames(timeUs - fromUs, frameRate);

        for (int i = 1; i <= mKeptBetween; i++) {
            if (Math.round((double) i * mLength / (mKeptBetween + 1)) == index) {
                return true;
            }
        }

        return false;
    }

    private void carry(double frames) {
        mCarry = Math.max(-1, Math.min(1, mCarry + frames));
    }

    private static int toFrames(long durationUs, float frameRate) {
        return Math.round(durationUs * frameRate / C.MICROS_PER_SECOND);
    }

    private void addReference(long timeUs) {
        // Back before all of the known ones: another place of the video
        if (mReferenceCount > 0 && timeUs < mReferencesUs[0]) {
            mReferenceCount = 0;
            mFromUs = C.TIME_UNSET;
            mToUs = C.TIME_UNSET;
        }

        if (mReferenceCount == MAX_REFERENCES) {
            System.arraycopy(mReferencesUs, 1, mReferencesUs, 0, --mReferenceCount);
        }

        int index = mReferenceCount;

        while (index > 0 && mReferencesUs[index - 1] > timeUs) {
            mReferencesUs[index] = mReferencesUs[index - 1];
            index--;
        }

        mReferencesUs[index] = timeUs;
        mReferenceCount++;
    }
}
