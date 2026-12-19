package com.liskovsoft.smartyoutubetv2.tv.ui.modern.widgets;

import android.app.Application;
import android.view.View.MeasureSpec;
import android.view.ViewGroup.LayoutParams;
import android.widget.FrameLayout;
import android.widget.ImageView;

import com.bumptech.glide.request.target.SizeReadyCallback;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * The thumbnail is decoded at the size the host gives the card (see BucketImageViewTarget). The load starts while the presenter binds,
 * before the host's listener sizes the card's frame (ItemBridgeAdapter), and a recycled card's image view, match_parent in its frame,
 * still has its last size then.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class BucketImageViewTargetTest {
    /**
     * A video's card recycled for a Short
     */
    @Test
    public void recycledLandscape_sizedPortraitAfterBind() {
        Card card = new Card(528, 297);
        List<int[]> sizes = new ArrayList<>();

        card.target.getSize((width, height) -> sizes.add(new int[] {width, height}));
        assertTrue("Not at the last size, while binding", sizes.isEmpty());

        card.sizeFrame(270, 480); // the host's listener
        ShadowLooper.shadowMainLooper().idle();

        assertEquals(1, sizes.size());
        assertArrayEquals(new int[] {360, 640}, sizes.get(0));
    }

    /**
     * A Short's card recycled for a video
     */
    @Test
    public void recycledPortrait_sizedLandscapeAfterBind() {
        Card card = new Card(270, 480);
        List<int[]> sizes = new ArrayList<>();

        card.target.getSize((width, height) -> sizes.add(new int[] {width, height}));
        assertTrue(sizes.isEmpty());

        card.sizeFrame(528, 297);
        ShadowLooper.shadowMainLooper().idle();

        assertEquals(1, sizes.size());
        assertArrayEquals(new int[] {720, 405}, sizes.get(0));
    }

    /**
     * A load cleared before the card is sized isn't told its size
     */
    @Test
    public void clearedBeforeSized_notCalled() {
        Card card = new Card(528, 297);
        List<int[]> sizes = new ArrayList<>();
        SizeReadyCallback cb = (width, height) -> sizes.add(new int[] {width, height});

        card.target.getSize(cb);
        card.target.removeCallback(cb);
        card.sizeFrame(270, 480);
        ShadowLooper.shadowMainLooper().idle();

        assertTrue(sizes.isEmpty());
    }

    /**
     * A host that gives no size: Glide's measure of the view
     */
    @Test
    public void noSizeGiven_measured() {
        FrameLayout frame = new FrameLayout(RuntimeEnvironment.getApplication());
        ImageView view = new ImageView(RuntimeEnvironment.getApplication());
        frame.addView(view, new FrameLayout.LayoutParams(528, 297));
        BucketImageViewTarget target = new BucketImageViewTarget(view, () -> null);
        List<int[]> sizes = new ArrayList<>();

        target.getSize((width, height) -> sizes.add(new int[] {width, height}));
        ShadowLooper.shadowMainLooper().idle();

        assertEquals(1, sizes.size());
        assertArrayEquals(new int[] {720, 405}, sizes.get(0));
    }

    /**
     * A card's frame laid out at a size, its image view match_parent in it, as modern_video_card.xml
     */
    private static class Card {
        final FrameLayout frame;
        final ImageView view;
        final BucketImageViewTarget target;

        Card(int width, int height) {
            frame = new FrameLayout(RuntimeEnvironment.getApplication());
            view = new ImageView(RuntimeEnvironment.getApplication());
            frame.addView(view, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            frame.setLayoutParams(new LayoutParams(width, height));
            layout();
            // As a card's: the size its host gave it (see ModernVideoCard#getThumbDecodeSize)
            target = new BucketImageViewTarget(view, () -> new int[] {frame.getLayoutParams().width, frame.getLayoutParams().height});
        }

        void sizeFrame(int width, int height) {
            frame.setLayoutParams(new LayoutParams(width, height));
        }

        private void layout() {
            LayoutParams params = frame.getLayoutParams();
            frame.measure(MeasureSpec.makeMeasureSpec(params.width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(params.height, MeasureSpec.EXACTLY));
            frame.layout(0, 0, params.width, params.height);
        }
    }
}
