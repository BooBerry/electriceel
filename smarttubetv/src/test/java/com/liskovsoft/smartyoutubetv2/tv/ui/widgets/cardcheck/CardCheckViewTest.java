package com.liskovsoft.smartyoutubetv2.tv.ui.widgets.cardcheck;

import android.app.Activity;
import android.app.Application;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.VideoGroup;
import com.liskovsoft.smartyoutubetv2.common.misc.CardSelection;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.util.ArrayList;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * A card shows its check while cards are being chosen, without being bound again
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
public class CardCheckViewTest {
    private final Video mVideo = video("a");
    private final Video mOther = video("b");
    private VideoGroup mGrid;
    private FrameLayout mParent;
    private CardCheckView mCheck;

    @Before
    public void setUp() {
        mGrid = VideoGroup.from(new ArrayList<>(Arrays.asList(mVideo, mOther)));
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        mParent = new FrameLayout(activity);
        activity.setContentView(mParent);
        mCheck = new CardCheckView(activity);
        mParent.addView(mCheck, new FrameLayout.LayoutParams(400, 225));
        mCheck.setVideo(mVideo);
    }

    @After
    public void tearDown() {
        CardSelection.instance().end();
    }

    /**
     * Its place is kept on every card: none moves as it shows
     */
    @Test
    public void invisibleWhileNoneAreChosen() {
        assertEquals(View.INVISIBLE, mCheck.getVisibility());

        CardSelection.instance().start(mGrid, mOther);

        assertEquals(View.VISIBLE, mCheck.getVisibility());

        CardSelection.instance().end();

        assertEquals(View.INVISIBLE, mCheck.getVisibility());
    }

    @Test
    public void followsTheChoice() {
        CardSelection.instance().start(mGrid, mOther);
        assertFalse(isChecked());

        CardSelection.instance().toggle(mVideo);
        assertTrue(isChecked());

        CardSelection.instance().toggle(mVideo);
        assertFalse(isChecked());
    }

    /**
     * Recycled for another card, and scrolled out while the choice changes
     */
    @Test
    public void showsTheChoiceOfTheCardItIsOn() {
        CardSelection.instance().start(mGrid, mVideo);
        assertTrue(isChecked());

        mCheck.setVideo(mOther);
        assertFalse(isChecked());

        mParent.removeView(mCheck);
        CardSelection.instance().toggle(mOther);
        mParent.addView(mCheck);
        assertTrue(isChecked());

        mCheck.setVideo(null);
        assertEquals(View.INVISIBLE, mCheck.getVisibility());
    }

    private boolean isChecked() {
        AccessibilityNodeInfo info = AccessibilityNodeInfo.obtain();
        mCheck.onInitializeAccessibilityNodeInfo(info);

        return info.isChecked();
    }

    private static Video video(String videoId) {
        Video video = new Video();
        video.videoId = videoId;

        return video;
    }
}
