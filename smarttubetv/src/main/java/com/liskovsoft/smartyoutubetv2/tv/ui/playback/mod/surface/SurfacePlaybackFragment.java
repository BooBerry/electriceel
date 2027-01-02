package com.liskovsoft.smartyoutubetv2.tv.ui.playback.mod.surface;

import android.os.Bundle;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.core.content.ContextCompat;
import androidx.leanback.app.PlaybackSupportFragment;
import com.google.android.exoplayer2.ui.AspectRatioFrameLayout;
import com.google.android.exoplayer2.ui.AspectRatioFrameLayout.ResizeMode;
import com.google.android.exoplayer2.ui.SubtitleView;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.manager.PlayerEngine;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.tv.util.ViewUtil;

/**
 * Subclass of {@link PlaybackSupportFragment} that is responsible for providing a {@link SurfaceView}
 * and rendering video.
 */
public class SurfacePlaybackFragment extends PlaybackSupportFragment {
    private SurfaceWrapper mVideoSurfaceWrapper;
    private AspectRatioFrameLayout mVideoSurfaceRoot;
    /**
     * Over the surface (see lb_playback_fragment): null in a layout without one
     */
    private View mVideoSurfaceCover;
    private SubtitleView mLeanbackSubtitles;
    private int mSubtitlesPadding;
    private int mBackgroundResId;
    private float mAspectRatio;
    private float mPixelRatio = 1.0f;
    private float mVideoAspectRatio;

    @Override
    public View onCreateView(
            LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        ViewGroup root = (ViewGroup) super.onCreateView(inflater, container, savedInstanceState);
        if (root == null) {
            throw new IllegalStateException("Can't create root of SurfacePlaybackFragment");
        }
        // The mirror too: applied when the player opens (see PlayerUIController#onInit), as a rotation is, with no swap of the surface
        mVideoSurfaceWrapper = PlayerData.instance(getContext()).isTextureViewNeeded() ?
                new TextureViewWrapper(getContext(), root) : new SurfaceViewWrapper(getContext(), root);
        mVideoSurfaceRoot = root.findViewById(com.liskovsoft.smartyoutubetv2.tv.R.id.surface_root);
        mVideoSurfaceRoot.addView(mVideoSurfaceWrapper.getSurfaceView(), 0);
        mVideoSurfaceCover = root.findViewById(com.liskovsoft.smartyoutubetv2.tv.R.id.video_surface_cover);
        mVideoSurfaceRoot.setAspectRatioListener((targetAspectRatio, naturalAspectRatio, aspectRatioMismatch) -> scaleIfNeeded());
        mLeanbackSubtitles = root.findViewById(com.liskovsoft.smartyoutubetv2.tv.R.id.leanback_subtitles);
        mSubtitlesPadding = mLeanbackSubtitles.getPaddingLeft();
        setBackgroundType(PlaybackSupportFragment.BG_LIGHT);
        return root;
    }

    /**
     * Adds {@link SurfaceHolder.Callback} to {@link SurfaceView}.
     */
    public void setSurfaceHolderCallback(SurfaceHolder.Callback callback) {
        if (mVideoSurfaceWrapper != null) {
            mVideoSurfaceWrapper.setSurfaceHolderCallback(callback);
        }
    }

    @Override
    protected void onVideoSizeChanged(int width, int height) {
        mVideoAspectRatio = ((float) width) / height;
        mVideoSurfaceRoot.setAspectRatio(calculateAspectRatio());
    }

    /**
     * Returns the surface view.
     */
    public View getSurfaceView() {
        return mVideoSurfaceWrapper.getSurfaceView();
    }

    /**
     * The video is in a TextureView (the mirror, a rotation, the "Ambilight ratio fix" setting), not a SurfaceView
     */
    protected boolean isTextureView() {
        return mVideoSurfaceWrapper instanceof TextureViewWrapper;
    }

    /**
     * Covered with no video track (audio only, see PlayerData#setVideoOff): a surface keeps its last frame on the screen otherwise, a
     * still picture for as long as the audio plays. Uncovered by the video's first frame once it's on again (see
     * PlaybackFragment#onRenderedFirstFrame), not by the video turned on: the frame from before isn't shown meanwhile. FIX: covered,
     * not hidden: a hidden surface is destroyed, and the player isn't prepared without one (see LeanbackPlayerAdapter#isPrepared): the
     * time read "-- / --" and the progress bar stood still, for as long as the video was off.
     */
    protected void setSurfaceVisible(boolean visible) {
        if (mVideoSurfaceWrapper == null) {
            return;
        }

        if (visible) {
            mVideoSurfaceWrapper.getSurfaceView().setVisibility(View.VISIBLE);
        } else if (mVideoSurfaceCover != null) {
            mVideoSurfaceCover.setBackgroundColor(
                    ContextCompat.getColor(mVideoSurfaceCover.getContext(), com.liskovsoft.smartyoutubetv2.tv.R.color.player_background));
            mVideoSurfaceCover.setVisibility(View.VISIBLE);
        } else {
            mVideoSurfaceWrapper.getSurfaceView().setVisibility(View.INVISIBLE);
        }
    }

    @Override
    public void onDestroyView() {
        mVideoSurfaceWrapper = null;
        mVideoSurfaceCover = null;
        super.onDestroyView();
    }

    /** Returns the {@link ResizeMode}. */
    protected @ResizeMode int getResize() {
        return mVideoSurfaceRoot.getResizeMode();
    }

    /**
     * Sets the {@link ResizeMode}.
     *
     * @param resizeMode The {@link ResizeMode}.
     */
    protected void setResize(@ResizeMode int resizeMode) {
        mVideoSurfaceRoot.setResizeMode(resizeMode);
    }

    protected void setZoom(int percents) {
        mVideoSurfaceRoot.setZoom(percents);
    }

    protected void setAspect(float aspectRatio) {
        mAspectRatio = aspectRatio;
        mVideoSurfaceRoot.setAspectRatio(calculateAspectRatio());
    }

    protected void setRotation(int angle) {
        if (Helpers.floatEquals(mVideoSurfaceRoot.getRotation(), angle) || mVideoSurfaceWrapper == null) {
            return;
        }

        mVideoSurfaceRoot.setRotation(angle);

        // FIX (fork): and back to the SurfaceView at 0, as the mirror turned off
        boolean isTextureViewNeeded = isTextureViewKept() || mVideoSurfaceRoot.getScaleX() < 0;

        if (isTextureViewNeeded != isTextureView()) {
            replaceSurface(isTextureViewNeeded ? new TextureViewWrapper(getContext(), (ViewGroup) getView())
                    : new SurfaceViewWrapper(getContext(), (ViewGroup) getView()));

            ((PlayerEngine) this).restartEngine();
        }
    }

    /**
     * Mirrored by the scale of a TextureView (a SurfaceView can't be turned): the mirror swaps the SurfaceView for one, and swaps it back
     * when it's turned off, unless a rotation or the "Ambilight ratio fix" setting keeps the TextureView. The video stayed in the
     * TextureView after the mirror was off before, and VP9 on an onn 2K, which breaks up in one, went on breaking up till the player was
     * opened again.
     */
    protected void setFlipEnabled(boolean enabled) {
        if (mVideoSurfaceWrapper == null) {
            return;
        }

        float scaleX = enabled ? -1f : 1f;
        boolean isTextureView = mVideoSurfaceWrapper instanceof TextureViewWrapper;

        if (enabled == isTextureView || (isTextureView && isTextureViewKept())) {
            mVideoSurfaceRoot.setScaleX(scaleX);
            return;
        }

        replaceSurface(enabled ? new TextureViewWrapper(getContext(), (ViewGroup) getView())
                : new SurfaceViewWrapper(getContext(), (ViewGroup) getView()));
        mVideoSurfaceRoot.setScaleX(scaleX);

        ((PlayerEngine) this).restartEngine();
    }

    /**
     * The TextureView stays with the mirror off: the "Ambilight ratio fix" setting or a rotation needs it
     */
    private boolean isTextureViewKept() {
        return PlayerTweaksData.instance(getContext()).isTextureViewEnabled() || !Helpers.floatEquals(mVideoSurfaceRoot.getRotation(), 0);
    }

    /**
     * A new surface of the same kind: a decoder that didn't let the one before go holds it still. Between two engines (see
     * PlaybackFragment#restartEngine).
     */
    protected void renewSurface() {
        if (mVideoSurfaceWrapper == null) {
            return;
        }

        replaceSurface(isTextureView() ? new TextureViewWrapper(getContext(), (ViewGroup) getView())
                : new SurfaceViewWrapper(getContext(), (ViewGroup) getView()));
    }

    /**
     * The video goes to the given surface. The caller makes the player again, for it (see PlayerEngine#restartEngine).
     */
    private void replaceSurface(SurfaceWrapper surfaceWrapper) {
        mVideoSurfaceRoot.removeView(mVideoSurfaceWrapper.getSurfaceView());
        mVideoSurfaceWrapper = surfaceWrapper;
        mVideoSurfaceRoot.addView(mVideoSurfaceWrapper.getSurfaceView(), 0);
    }

    private void scaleIfNeeded() {
        if (!(mVideoSurfaceWrapper instanceof TextureViewWrapper)) {
            return;
        }

        if (mVideoSurfaceRoot.getWidth() == 0 || mVideoSurfaceRoot.getHeight() == 0) {
            return;
        }

        float angle = mVideoSurfaceRoot.getRotation();

        int width, height;

        if (Helpers.floatEquals(angle, 90) || Helpers.floatEquals(angle, 270)) {
            float ratio = mVideoSurfaceRoot.getWidth() / ((float) mVideoSurfaceRoot.getHeight());

            width = mVideoSurfaceRoot.getHeight();
            height = (int) (mVideoSurfaceRoot.getHeight() / ratio);
        } else {
            width = mVideoSurfaceRoot.getWidth();
            height = mVideoSurfaceRoot.getHeight();
        }

        // https://stackoverflow.com/questions/52196362/how-resize-textureview-to-fullscreen-when-rotation-90
        View textureView = mVideoSurfaceWrapper.getSurfaceView();
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) textureView.getLayoutParams();
        params.width = width;
        params.height = height;
        params.gravity = Gravity.CENTER;
        textureView.setLayoutParams(params);
    }

    protected void setPixelRatio(float pixelRatio) {
        mPixelRatio = pixelRatio;
    }

    /**
     * Setup player's background used when controls are showed.
     * @param resId background
     */
    protected void setBackgroundResource(int resId) {
        if (resId <= 0 || mBackgroundResId == resId) {
            return;
        }

        View backgroundView = (View) Helpers.getField(this, "mBackgroundView");

        if (backgroundView != null) {
            backgroundView.setBackgroundResource(resId);
            mBackgroundResId = resId;
        }
    }

    protected void setGravity(int gravity) {
        ViewUtil.setGravity(mVideoSurfaceRoot, gravity);

        scaleSubtitles(gravity);
    }

    private void scaleSubtitles(int gravity) {
        if ((gravity & Gravity.START) == Gravity.START) {
            scaleSubtitles(scaleSubsWidth(), scaleSubsPadding(), Gravity.START);
        } else if ((gravity & Gravity.END) == Gravity.END) {
            scaleSubtitles(scaleSubsWidth(), scaleSubsPadding(), Gravity.END);
        } else if ((gravity & Gravity.CENTER) == Gravity.CENTER) {
            scaleSubtitles(ViewGroup.LayoutParams.MATCH_PARENT, mSubtitlesPadding, Gravity.CENTER);
        }
    }

    private void scaleSubtitles(int width, int padding, int gravity) {
        ViewUtil.setWidth(mLeanbackSubtitles, width);
        ViewUtil.setPadding(mLeanbackSubtitles, padding);
        ViewUtil.setGravity(mLeanbackSubtitles, gravity);
    }

    private int scaleSubsWidth() {
        View parent = (View) mLeanbackSubtitles.getParent();
        return parent.getWidth() / 100 * calculateZoom();
    }

    private int scaleSubsPadding() {
        return mSubtitlesPadding / 100 * calculateZoom();
    }

    private int calculateZoom() {
        View parent = (View) mLeanbackSubtitles.getParent();
        int widthRatio = mVideoSurfaceRoot.getWidth() * 100 / parent.getWidth();
        return mVideoSurfaceRoot.getZoom() * widthRatio / 100;
    }

    private float calculateAspectRatio() {
        return (mAspectRatio == 0 ? mVideoAspectRatio : mAspectRatio) * mPixelRatio;
    }
}
