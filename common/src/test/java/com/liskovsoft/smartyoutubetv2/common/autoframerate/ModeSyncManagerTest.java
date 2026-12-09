package com.liskovsoft.smartyoutubetv2.common.autoframerate;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.os.SystemClock;

import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.ExoFormatItem;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.time.Duration;

/**
 * What a screen of the app resuming asks for (see LeanbackActivity#onResume)
 */
@RunWith(RobolectricTestRunner.class)
public class ModeSyncManagerTest {
    private ModeSyncManager mManager;
    private Activity mActivity;

    @Before
    public void setUp() {
        AutoFrameRateHelper.resetInstance();
        mManager = ModeSyncManager.instance();
        mManager.setAfrHelper(AutoFrameRateHelper.instance(RuntimeEnvironment.getApplication()));
        mActivity = Robolectric.buildActivity(Activity.class).get();
        assertEquals("nothing posted yet", Duration.ZERO, nextTask());
    }

    @After
    public void tearDown() {
        mManager.save(null);
        mManager.setAfrHelper(null);
        AutoFrameRateHelper.resetInstance();
    }

    @Test
    public void withNothingSavedTheScreenIsntHeld() {
        mManager.save(null);

        mManager.restore(mActivity);

        assertEquals("no runnable holding the screen for a second", Duration.ZERO, nextTask());
    }

    @Test
    public void aSavedFormatIsAppliedToTheScreen() {
        mManager.save(ExoFormatItem.fromVideoSpec("1920,1080,24,avc1", false));

        mManager.restore(mActivity);

        assertTrue("applied a second later", nextTask().toMillis() >= SystemClock.uptimeMillis() + 1_000);
    }

    private static Duration nextTask() {
        return shadowOf(Looper.getMainLooper()).getNextScheduledTaskTime();
    }
}
