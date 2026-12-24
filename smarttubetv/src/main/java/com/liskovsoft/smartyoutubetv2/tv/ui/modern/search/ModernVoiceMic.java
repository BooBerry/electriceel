package com.liskovsoft.smartyoutubetv2.tv.ui.modern.search;

import android.animation.ValueAnimator;
import android.view.animation.LinearInterpolator;
import android.widget.ImageView;

import androidx.core.widget.ImageViewCompat;

import com.liskovsoft.smartyoutubetv2.tv.ui.modern.common.ModernColorScheme;

/**
 * The mic of the voice search (the search page and the search inside a channel): in the accent while it listens, focused or
 * not, and throbbing. The throb is steady, whatever the mic hears: a quiet room, or a recognizer that reports no sound level,
 * still shows it listening.<br/>
 * The throb is a scale: it moves nothing around the mic, and its row lets it grow past its edges (see modern_search and
 * modern_channel). It ends at exactly 1, and with the system animations off it stays there (the accent still shows it).
 */
public final class ModernVoiceMic {
    /**
     * Largest scale of a throb: the 36dp mic grows 2.7dp on each side, within the 9dp gap to the search box
     */
    static final float SCALE_MAX = 1.15f;
    /**
     * One throb, out and back
     */
    static final long THROB_MS = 1200;
    private final ImageView mMic;
    private ValueAnimator mThrob;

    public ModernVoiceMic(ImageView mic) {
        mMic = mic;
        mic.setBackground(ModernColorScheme.micBackground(mic.getContext()));
        ImageViewCompat.setImageTintList(mic, ModernColorScheme.micTint(mic.getContext()));
    }

    public void setListening(boolean listening) {
        mMic.setActivated(listening);

        if (listening) {
            startThrob();
        } else {
            stopThrob();
        }
    }

    private void startThrob() {
        if (mThrob != null) {
            return;
        }

        mThrob = ValueAnimator.ofFloat(0f, 1f);
        mThrob.setDuration(THROB_MS);
        mThrob.setInterpolator(new LinearInterpolator());
        mThrob.setRepeatCount(ValueAnimator.INFINITE);
        mThrob.addUpdateListener(animation -> setScale(scaleAt((float) animation.getAnimatedValue())));
        mThrob.start();
    }

    private void stopThrob() {
        if (mThrob != null) {
            mThrob.cancel();
            mThrob = null;
        }

        setScale(1f);
    }

    /**
     * Out and back once a throb, easing at both ends (a cosine): 1 where a throb starts and where it ends
     */
    static float scaleAt(float phase) {
        return 1f + (SCALE_MAX - 1f) * (1f - (float) Math.cos(2 * Math.PI * phase)) / 2f;
    }

    private void setScale(float scale) {
        mMic.setScaleX(scale);
        mMic.setScaleY(scale);
    }
}
