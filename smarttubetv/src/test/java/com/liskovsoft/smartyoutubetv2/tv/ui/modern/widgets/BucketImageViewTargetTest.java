package com.liskovsoft.smartyoutubetv2.tv.ui.modern.widgets;

import android.app.Application;
import android.view.ViewGroup.LayoutParams;
import android.view.ViewTreeObserver;
import android.widget.ImageView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.lang.reflect.Method;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertNull;

/**
 * The thumbnail is decoded at the card's size once the host has sized it, after the presenter bound it and started the load (see
 * BucketImageViewTarget): a Short's portrait card isn't decoded at a landscape size
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class BucketImageViewTargetTest {
    /**
     * The host sizes the card after the load started (ItemBridgeAdapter: the presenter, then the adapter listener)
     */
    @Test
    public void sizedByTheHostAfterBind_portrait() {
        ImageView view = new ImageView(RuntimeEnvironment.getApplication());
        view.setLayoutParams(new LayoutParams(528, 297)); // a fresh card's default, landscape
        BucketImageViewTarget target = new BucketImageViewTarget(view);

        view.setLayoutParams(new LayoutParams(270, 480)); // the Shorts shelf sizes it

        int[][] size = new int[1][];
        target.getSize((width, height) -> size[0] = new int[] {width, height});

        assertArrayEquals(new int[] {360, 640}, size[0]);
    }

    /**
     * A recycled Short's card sized for a video
     */
    @Test
    public void sizedByTheHostAfterBind_landscape() {
        ImageView view = new ImageView(RuntimeEnvironment.getApplication());
        view.setLayoutParams(new LayoutParams(270, 480));
        BucketImageViewTarget target = new BucketImageViewTarget(view);

        view.setLayoutParams(new LayoutParams(528, 297));

        int[][] size = new int[1][];
        target.getSize((width, height) -> size[0] = new int[] {width, height});

        assertArrayEquals(new int[] {720, 405}, size[0]);
    }

    /**
     * A load cleared before the card is sized isn't told its size
     */
    @Test
    public void removedBeforeSized_notCalled() throws Exception {
        ImageView view = new ImageView(RuntimeEnvironment.getApplication());
        BucketImageViewTarget target = new BucketImageViewTarget(view);

        int[][] size = new int[1][];
        com.bumptech.glide.request.target.SizeReadyCallback cb = (width, height) -> size[0] = new int[] {width, height};
        target.getSize(cb);
        target.removeCallback(cb);

        view.setLayoutParams(new LayoutParams(528, 297));
        Method dispatch = ViewTreeObserver.class.getDeclaredMethod("dispatchOnPreDraw");
        dispatch.setAccessible(true);
        dispatch.invoke(view.getViewTreeObserver());

        assertNull(size[0]);
    }
}
