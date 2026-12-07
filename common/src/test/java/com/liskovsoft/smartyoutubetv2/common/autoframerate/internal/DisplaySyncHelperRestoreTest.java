package com.liskovsoft.smartyoutubetv2.common.autoframerate.internal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.view.Window;

import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.DisplayHolder.Mode;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * The original mode restored (see DisplaySyncHelper#restoreOriginalState)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class DisplaySyncHelperRestoreTest {
    private static final Mode UHD_60 = new Mode(1, 3840, 2160, 60f);
    private static final Mode UHD_24 = new Mode(2, 3840, 2160, 24f);

    private FakeUhdHelper mUhdHelper;
    private TestHelper mHelper;
    private Window mWindow;
    private final List<String> mEvents = new ArrayList<>();

    @Before
    public void setUp() {
        mUhdHelper = new FakeUhdHelper(RuntimeEnvironment.getApplication());
        mHelper = new TestHelper(RuntimeEnvironment.getApplication(), mUhdHelper);
        mHelper.setDoubleRefreshRateEnabled(false);
        mHelper.setListener(new DisplaySyncHelper.AutoFrameRateListener() {
            @Override
            public void onModeStart(Mode newMode, boolean seamless) {
                mEvents.add("start " + newMode.getModeId());
            }

            @Override
            public void onModeError(Mode newMode) {
                mEvents.add("error");
            }

            @Override
            public void onModeCancel(String reason) {
                mEvents.add("cancel " + reason);
            }

            @Override
            public void onModeEnd(boolean reported) {
                mEvents.add("end");
            }
        });
        mWindow = Robolectric.buildActivity(Activity.class).setup().get().getWindow();
    }

    @Test
    public void aRestoreIsNeededInAnotherModeOnly() {
        mUhdHelper.set(UHD_60, UHD_60, UHD_24);
        mHelper.saveOriginalState();

        assertFalse(mHelper.isRestoreNeeded());

        mUhdHelper.mCurrent = UHD_24;

        assertTrue(mHelper.isRestoreNeeded());
    }

    /**
     * A switch away in progress (e.g. the video left before it), cancelled by the restore of the mode the display is still in, is told:
     * what waits for it waited for the timeout
     */
    @Test
    public void aSwitchCancelledByTheRestoreIsTold() {
        mUhdHelper.set(UHD_60, UHD_60, UHD_24);
        mHelper.saveOriginalState();
        mHelper.syncDisplayMode(mWindow, 3840, 24f);

        mHelper.restoreOriginalState(mWindow);

        assertEquals("cancel in original mode", mEvents.get(mEvents.size() - 1));
    }

    @Test
    public void aRestoreWithNothingInProgressTellsNothing() {
        mUhdHelper.set(UHD_60, UHD_60, UHD_24);
        mHelper.saveOriginalState();

        mHelper.restoreOriginalState(mWindow);

        assertTrue(mEvents.isEmpty());
    }

    private static class TestHelper extends DisplaySyncHelper {
        private final UhdHelper mUhdHelper;

        private TestHelper(Context context, UhdHelper uhdHelper) {
            super(context);
            mUhdHelper = uhdHelper;
        }

        @Override
        protected UhdHelper getUhdHelper() {
            return mUhdHelper;
        }
    }

    /**
     * The display: its modes and the one it's in. Records the mode asked for, and switches nothing.
     */
    private static class FakeUhdHelper extends UhdHelper {
        private Mode[] mModes = new Mode[0];
        private Mode mCurrent;
        private int mRequestedModeId;

        private FakeUhdHelper(Context context) {
            super(context);
        }

        private void set(Mode current, Mode... modes) {
            mCurrent = current;
            mModes = modes;
        }

        @Override
        public Mode[] getSupportedModes() {
            return mModes.clone();
        }

        @Override
        public Mode getCurrentMode() {
            return mCurrent;
        }

        @Override
        public void setPreferredDisplayModeId(Window targetWindow, int modeId, boolean allowOverlayDisplay) {
            mRequestedModeId = modeId;
        }

        @Override
        public Predicate<Mode> getSeamlessSwitchTest() {
            return target -> false;
        }

        @Override
        public boolean isSwitchPending(Window window, int modeId) {
            return false;
        }

        @Override
        public void cancelPendingSwitch() {
        }
    }
}
