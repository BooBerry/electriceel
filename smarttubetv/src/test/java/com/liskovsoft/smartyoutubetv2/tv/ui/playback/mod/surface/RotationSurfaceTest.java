package com.liskovsoft.smartyoutubetv2.tv.ui.playback.mod.surface;

import android.app.Application;
import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;

import com.google.android.exoplayer2.ui.AspectRatioFrameLayout;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerTweaksData;
import com.liskovsoft.smartyoutubetv2.tv.ui.playback.PlaybackFragment;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.assertEquals;

/**
 * A rotation needs a TextureView. Back at 0 the video is in a SurfaceView again, unless something else needs the TextureView.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
public class RotationSurfaceTest {
    private TestFragment mFragment;

    @Before
    public void setUp() {
        PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).setTextureViewEnabled(false);
        mFragment = new TestFragment();
    }

    @After
    public void tearDown() {
        PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).setTextureViewEnabled(false);
    }

    @Test
    public void aFullTurnGoesBackToTheSurfaceView() {
        rotate(90, true, 1);
        rotate(180, true, 1);
        rotate(270, true, 1);
        rotate(0, false, 2);
        rotate(0, false, 2);
        rotate(90, true, 3);
    }

    @Test
    public void theMirrorKeepsTheTextureView() {
        mFragment.setVideoFlipEnabled(true);
        rotate(90, true, 1);
        rotate(0, true, 1);

        mFragment.setVideoFlipEnabled(false);
        assertEquals(false, mFragment.isTextureView());
        assertEquals(2, mFragment.mRestarts);
    }

    @Test
    public void theSettingKeepsTheTextureView() {
        rotate(90, true, 1);
        PlayerTweaksData.instance(RuntimeEnvironment.getApplication()).setTextureViewEnabled(true);
        rotate(0, true, 1);
    }

    private void rotate(int angle, boolean isTextureView, int restarts) {
        mFragment.setRotationAngle(angle);
        assertEquals(angle, mFragment.mRoot.getRotation(), 0);
        assertEquals(angle + "", isTextureView, mFragment.isTextureView());
        assertEquals(1, mFragment.mRoot.getChildCount());
        assertEquals(restarts, mFragment.mRestarts);
    }

    public static class TestFragment extends PlaybackFragment {
        private final Context mContext = RuntimeEnvironment.getApplication();
        private final FrameLayout mView = new FrameLayout(mContext);
        private final AspectRatioFrameLayout mRoot = new AspectRatioFrameLayout(mContext);
        private int mRestarts;

        public TestFragment() {
            mView.addView(mRoot);
            SurfaceViewWrapper wrapper = new SurfaceViewWrapper(mContext, mView);
            mRoot.addView(wrapper.getSurfaceView());
            ReflectionHelpers.setField(SurfacePlaybackFragment.class, this, "mVideoSurfaceWrapper", wrapper);
            ReflectionHelpers.setField(SurfacePlaybackFragment.class, this, "mVideoSurfaceRoot", mRoot);
        }

        @Override
        public Context getContext() {
            return mContext;
        }

        @Override
        public View getView() {
            return mView;
        }

        @Override
        public void restartEngine() {
            mRestarts++;
        }
    }
}
