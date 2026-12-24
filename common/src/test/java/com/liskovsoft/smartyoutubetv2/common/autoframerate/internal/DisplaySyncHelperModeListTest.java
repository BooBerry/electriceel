package com.liskovsoft.smartyoutubetv2.common.autoframerate.internal;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.view.Window;
import android.view.WindowManager;

import com.liskovsoft.smartyoutubetv2.common.autoframerate.internal.DisplayHolder.Mode;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;

/**
 * Modes the display doesn't list (any more), and switches it lists but doesn't make
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class DisplaySyncHelperModeListTest {
    private static final Mode UHD_60 = new Mode(1, 3840, 2160, 60f);
    private static final Mode UHD_24 = new Mode(2, 3840, 2160, 24f);
    private static final Mode UHD_50 = new Mode(3, 3840, 2160, 50f);
    private static final Mode UHD_30 = new Mode(4, 3840, 2160, 30f);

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
                mEvents.add(reported ? "end" : "end false");
            }
        });
        mWindow = Robolectric.buildActivity(Activity.class).setup().get().getWindow();
    }

    /**
     * The original mode is found again by its size and rate when the display gave its modes other ids (e.g. the HDMI link made again)
     */
    @Test
    public void theOriginalModeIsFoundAgainByItsSizeAndRate() {
        mUhdHelper.set(UHD_60, UHD_60, UHD_24);
        mHelper.saveOriginalState();

        // Id 1 is another mode now, and the original one is id 7
        Mode fhd60 = new Mode(1, 1920, 1080, 60f);
        Mode uhd60 = new Mode(7, 3840, 2160, 60f);
        mUhdHelper.set(UHD_24, fhd60, uhd60, UHD_24);

        mHelper.restoreOriginalState(mWindow);

        assertEquals(7, mUhdHelper.mRequestedModeId);
        assertEquals("start 7", mEvents.get(0));
    }

    @Test
    public void anOriginalModeNoLongerListedIsntAskedFor() {
        mUhdHelper.set(UHD_60, UHD_60, UHD_24);
        mHelper.saveOriginalState();
        mUhdHelper.set(UHD_24, UHD_24, UHD_50);

        mHelper.restoreOriginalState(mWindow);

        assertEquals(0, mUhdHelper.mRequestedModeId);
        assertEquals("cancel original 3840x2160@60 not listed", mEvents.get(0));
    }

    /**
     * With the double refresh rate off on a display that switches seamlessly (HDMI QMS), a 30 fps video at 30 Hz stays there: it went to
     * 60 Hz, the next one back to 30 Hz, and so on, each start held for a switch it didn't need
     */
    @Test
    public void theVideosRateStaysWhenTheDisplayIsInIt() {
        mUhdHelper.mAllSeamless = true;
        mUhdHelper.set(UHD_30, UHD_60, UHD_30);

        mHelper.syncDisplayMode(mWindow, 3840, 30f);

        assertNotEquals(UHD_60.getModeId(), mUhdHelper.mRequestedModeId);
        assertFalse(mEvents.toString(), mEvents.contains("start " + UHD_60.getModeId()));
    }

    /**
     * 59.94 fps falls back to 29.97 Hz before 30, with the double refresh rate off as on: it had no 29.97 Hz, and played on 30 Hz
     */
    @Test
    public void ntsc60FallsBackToNtsc30() {
        Mode uhd2997 = new Mode(5, 3840, 2160, UhdHelper.NTSC_30);
        Mode uhd30 = new Mode(6, 3840, 2160, 30f);
        mUhdHelper.set(uhd30, uhd30, uhd2997);

        mHelper.syncDisplayMode(mWindow, 3840, UhdHelper.NTSC_60);

        assertEquals(5, mUhdHelper.mRequestedModeId);
    }

    /**
     * 24.975 and 49.95 fps (NTSC 25 and 50) have their modes, as with the double refresh rate on: with it off they had none
     */
    @Test
    public void ntsc25And50HaveTheirModes() {
        Mode uhd2497 = new Mode(5, 3840, 2160, UhdHelper.NTSC_25);
        Mode uhd4994 = new Mode(6, 3840, 2160, UhdHelper.NTSC_50);
        mUhdHelper.set(UHD_60, UHD_60, UHD_50, uhd2497, uhd4994);

        mHelper.syncDisplayMode(mWindow, 3840, UhdHelper.NTSC_25);
        assertEquals(5, mUhdHelper.mRequestedModeId);

        mUhdHelper.mRequestedModeId = 0;
        mHelper.syncDisplayMode(mWindow, 3840, UhdHelper.NTSC_50);
        assertEquals(6, mUhdHelper.mRequestedModeId);

        mHelper.setDoubleRefreshRateEnabled(true);
        mUhdHelper.mRequestedModeId = 0;
        mHelper.syncDisplayMode(mWindow, 3840, UhdHelper.NTSC_50);
        assertEquals(6, mUhdHelper.mRequestedModeId);
    }

    /**
     * "Skip 24 fps" plays a 24 fps video in the original mode: after a 25 fps video it stayed at 50 Hz
     */
    @Test
    public void skip24PlaysInTheOriginalMode() {
        mUhdHelper.set(UHD_60, UHD_60, UHD_24, UHD_50);
        mHelper.saveOriginalState();
        mHelper.setSkip24RateEnabled(true);
        mUhdHelper.set(UHD_50, UHD_60, UHD_24, UHD_50); // the previous video's 25 fps

        mHelper.syncDisplayMode(mWindow, 3840, 24f);

        assertEquals(1, mUhdHelper.mRequestedModeId);
    }

    /**
     * Turned on during a 24 fps video at 24 Hz: back to the original mode, not kept at 24 Hz
     */
    @Test
    public void skip24TurnedOnAt24HzGoesBackToTheOriginalMode() {
        mUhdHelper.set(UHD_60, UHD_60, UHD_24);
        mHelper.saveOriginalState();
        mUhdHelper.set(UHD_24, UHD_60, UHD_24);
        mHelper.setSkip24RateEnabled(true);

        mHelper.syncDisplayMode(mWindow, 3840, 24f);

        assertEquals(1, mUhdHelper.mRequestedModeId);
    }

    /**
     * A mode refused before any switch, as the display doesn't list it any more, is said so: not a failed switch
     */
    @Test
    public void aModeNoLongerListedIsSaidSo() {
        mUhdHelper.set(UHD_60, UHD_60, UHD_24);
        mHelper.syncDisplayMode(mWindow, 3840, 24f);
        mUhdHelper.set(UHD_60, UHD_60);

        mHelper.onModeChanged(null);

        assertEquals("cancel 3840x2160@24 not listed", mEvents.get(1));
        assertEquals(2, mEvents.size()); // no end: cancelled
    }

    /**
     * A mode the display lists but didn't switch to twice is skipped: the video plays in the mode the display is in
     */
    @Test
    public void aModeTheDisplayDidntSwitchToTwiceIsSkipped() {
        mUhdHelper.set(UHD_60, UHD_60, UHD_24);

        for (int i = 0; i < DisplaySyncHelper.FAILED_SWITCHES_TO_SKIP; i++) {
            assertTrue(mHelper.syncDisplayMode(mWindow, 3840, 24f));
            mHelper.onModeChanged(null); // timed out, still at 60 Hz
        }

        mEvents.clear();
        mUhdHelper.mRequestedModeId = 0;

        mHelper.syncDisplayMode(mWindow, 3840, 24f);

        assertEquals(0, mUhdHelper.mRequestedModeId);
        assertEquals("cancel no mode for 24 fps (60 Hz; failed: 3840x2160@24)", mEvents.get(0));
    }

    /**
     * Once, it's tried again: a display may miss one
     */
    @Test
    public void aModeTheDisplayDidntSwitchToOnceIsTriedAgain() {
        mUhdHelper.set(UHD_60, UHD_60, UHD_24);
        mHelper.syncDisplayMode(mWindow, 3840, 24f);
        mHelper.onModeChanged(null);
        mUhdHelper.mRequestedModeId = 0;

        mHelper.syncDisplayMode(mWindow, 3840, 24f);

        assertEquals(2, mUhdHelper.mRequestedModeId);
    }

    /**
     * A switch made but not reported (timed out in the mode asked for) isn't a failed one
     */
    @Test
    public void aSwitchMadeButNotReportedIsntCounted() {
        mUhdHelper.set(UHD_60, UHD_60, UHD_24);

        for (int i = 0; i < DisplaySyncHelper.FAILED_SWITCHES_TO_SKIP; i++) {
            mUhdHelper.mCurrent = UHD_60;
            mHelper.syncDisplayMode(mWindow, 3840, 24f);
            mUhdHelper.mCurrent = UHD_24;
            mHelper.onModeChanged(null);
        }

        mUhdHelper.mCurrent = UHD_60;
        mUhdHelper.mRequestedModeId = 0;
        mHelper.syncDisplayMode(mWindow, 3840, 24f);

        assertEquals(2, mUhdHelper.mRequestedModeId);
    }

    /**
     * Other modes (e.g. another TV) forget the failed switches
     */
    @Test
    public void otherModesForgetTheFailedSwitches() {
        mUhdHelper.set(UHD_60, UHD_60, UHD_24);

        for (int i = 0; i < DisplaySyncHelper.FAILED_SWITCHES_TO_SKIP; i++) {
            mHelper.syncDisplayMode(mWindow, 3840, 24f);
            mHelper.onModeChanged(null);
        }

        mUhdHelper.set(UHD_60, UHD_60, UHD_24, UHD_50);
        mUhdHelper.mRequestedModeId = 0;
        mHelper.syncDisplayMode(mWindow, 3840, 24f);

        assertEquals(2, mUhdHelper.mRequestedModeId);
    }

    /**
     * The player opened again while the display is still going back from the last video's mode: that mode isn't saved as the original
     */
    @Test
    public void theLastModeSwitchedToIsntSavedAsTheOriginal() {
        mUhdHelper.set(UHD_60, UHD_60, UHD_24);
        mHelper.saveOriginalState();
        mHelper.syncDisplayMode(mWindow, 3840, 24f);
        mUhdHelper.mCurrent = UHD_24;
        mHelper.onModeChanged(UHD_24);
        mHelper.onDisplayGoingBack();

        mHelper.saveOriginalState();

        assertEquals(UHD_60, mHelper.getOriginalMode());
    }

    /**
     * The player left during the switch, before the display reported it (the switch called off, see cancelPendingSwitch), and opened
     * again while the display was in it: it isn't saved as the original. It was, and each video's restore went back to it.
     */
    @Test
    public void aModeLeftDuringItsSwitchIsntSavedAsTheOriginal() {
        mUhdHelper.set(UHD_60, UHD_60, UHD_24);
        mHelper.saveOriginalState();
        mHelper.syncDisplayMode(mWindow, 3840, 24f);
        mHelper.cancelPendingSwitch(); // the player left: no report
        mHelper.onDisplayGoingBack();
        mUhdHelper.mCurrent = UHD_24; // made all the same, on its way back

        mHelper.saveOriginalState();

        assertEquals(UHD_60, mHelper.getOriginalMode());
    }

    /**
     * The video's mode made by the system, with no switch asked for (e.g. for the surface's frame rate, seamless on HDMI QMS): the window
     * asks for it, as for a switch, and it isn't saved as the original after
     */
    @Test
    public void aModeTheSystemMadeIsAskedForAndIsntSavedAsTheOriginal() {
        mUhdHelper.set(UHD_60, UHD_60, UHD_24);
        mHelper.saveOriginalState();
        mUhdHelper.mCurrent = UHD_24; // the system's switch

        mHelper.syncDisplayMode(mWindow, 3840, 24f);

        assertEquals(UHD_24.getModeId(), mWindow.getAttributes().preferredDisplayModeId);
        assertEquals("cancel 3840x2160@24 matches 24 fps", mEvents.get(0));

        mHelper.onDisplayGoingBack();
        mHelper.saveOriginalState();

        assertEquals(UHD_60, mHelper.getOriginalMode());
    }

    /**
     * In the original mode the window asks for none, as before: the display stays the system's to choose
     */
    @Test
    public void theOriginalModeKeptIsntAskedFor() {
        mUhdHelper.set(UHD_60, UHD_60, UHD_24);
        mHelper.saveOriginalState();

        mHelper.syncDisplayMode(mWindow, 3840, 60f);

        assertEquals(0, mWindow.getAttributes().preferredDisplayModeId);
    }

    /**
     * The doubled rate skipped, the mode the display is in shows the frames evenly: told as kept, with the mode skipped. It was "no mode
     * for 24 fps".
     */
    @Test
    public void aMatchingModeKeptForASkippedOneIsToldAsKept() {
        Mode uhd48 = new Mode(5, 3840, 2160, 48f);
        mHelper.setDoubleRefreshRateEnabled(true);
        mUhdHelper.set(UHD_60, UHD_60, UHD_24, uhd48);

        for (int i = 0; i < DisplaySyncHelper.FAILED_SWITCHES_TO_SKIP; i++) {
            mHelper.syncDisplayMode(mWindow, 3840, 24f);
            mHelper.onModeChanged(null); // timed out, still at 60 Hz
        }

        mUhdHelper.mCurrent = UHD_24;
        mEvents.clear();

        mHelper.syncDisplayMode(mWindow, 3840, 24f);

        assertEquals("cancel 3840x2160@24 matches 24 fps (failed: 3840x2160@48)", mEvents.get(0));
    }

    /**
     * Another mode (e.g. the user's new default) is saved
     */
    @Test
    public void anotherModeIsSavedAsTheOriginal() {
        mUhdHelper.set(UHD_60, UHD_60, UHD_24, UHD_50);
        mHelper.saveOriginalState();
        mHelper.syncDisplayMode(mWindow, 3840, 24f);
        mUhdHelper.mCurrent = UHD_24;
        mHelper.onModeChanged(UHD_24);
        mUhdHelper.mCurrent = UHD_50;

        mHelper.saveOriginalState();

        assertEquals(UHD_50, mHelper.getOriginalMode());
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

    /**
     * A read of no modes (it failed, e.g. during an HDMI renegotiation) isn't other modes: the failed switches are kept
     */
    @Test
    public void aFailedReadOfTheModesKeepsTheFailedSwitches() {
        mUhdHelper.set(UHD_60, UHD_60, UHD_24);

        for (int i = 0; i < DisplaySyncHelper.FAILED_SWITCHES_TO_SKIP; i++) {
            mHelper.syncDisplayMode(mWindow, 3840, 24f);
            mHelper.onModeChanged(null);
        }

        mUhdHelper.set(UHD_60);
        mHelper.syncDisplayMode(mWindow, 3840, 24f);

        mEvents.clear();
        mUhdHelper.set(UHD_60, UHD_60, UHD_24);
        mUhdHelper.mRequestedModeId = 0;
        mHelper.syncDisplayMode(mWindow, 3840, 24f);

        assertEquals(0, mUhdHelper.mRequestedModeId);
        assertEquals("cancel no mode for 24 fps (60 Hz; failed: 3840x2160@24)", mEvents.get(0));
    }

    private static class TestHelper extends DisplaySyncHelper {
        private final UhdHelper mUhdHelper;
        private long mTimeMs = 1_000;

        private TestHelper(Context context, UhdHelper uhdHelper) {
            super(context);
            mUhdHelper = uhdHelper;
        }

        @Override
        protected UhdHelper getUhdHelper() {
            return mUhdHelper;
        }

        @Override
        protected long getTimeMs() {
            return mTimeMs;
        }
    }

    /**
     * The display: its modes and the one it's in. Records the mode asked for, and switches nothing.
     */
    private static class FakeUhdHelper extends UhdHelper {
        private Mode[] mModes = new Mode[0];
        private Mode mCurrent;
        private int mRequestedModeId;
        private boolean mShown = true;
        /**
         * As Android 12+ with seamless rates (HDMI QMS): every mode
         */
        private boolean mAllSeamless;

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

        /**
         * As Android 12+ without seamless rates (no HDMI QMS): the mode the display is in only (nothing to switch)
         */
        @Override
        public Predicate<Mode> getSeamlessSwitchTest() {
            Mode current = mCurrent;
            return target -> target != null && (mAllSeamless || current != null && target.getModeId() == current.getModeId());
        }

        @Override
        public boolean isSwitchPending(Window window, int modeId) {
            return false;
        }

        @Override
        public void cancelPendingSwitch() {
        }

        @Override
        public boolean isTargetWindowShown() {
            return mShown;
        }
    }
    /**
     * Not switched while the player wasn't shown (e.g. Home with background playback): not the display's refusal, tried again
     */
    @Test
    public void aSwitchNotMadeWithThePlayerHiddenIsntCounted() {
        mUhdHelper.set(UHD_60, UHD_60, UHD_24);
        mUhdHelper.mShown = false;

        for (int i = 0; i < DisplaySyncHelper.FAILED_SWITCHES_TO_SKIP; i++) {
            mHelper.syncDisplayMode(mWindow, 3840, 24f);
            mHelper.onModeChanged(null);
        }

        mUhdHelper.mShown = true;
        mUhdHelper.mRequestedModeId = 0;
        mHelper.syncDisplayMode(mWindow, 3840, 24f);

        assertEquals(2, mUhdHelper.mRequestedModeId);
    }

    /**
     * A switch back to the original mode not made isn't counted: the mode stays for the videos that need it
     */
    @Test
    public void aFailedSwitchBackToTheOriginalIsntCounted() {
        mUhdHelper.set(UHD_60, UHD_60, UHD_24);
        mHelper.saveOriginalState();
        mUhdHelper.mCurrent = UHD_24;

        for (int i = 0; i < DisplaySyncHelper.FAILED_SWITCHES_TO_SKIP; i++) {
            mHelper.restoreOriginalState(mWindow);
            mHelper.onModeChanged(null); // timed out, still at 24 Hz
        }

        mUhdHelper.mRequestedModeId = 0;
        mHelper.syncDisplayMode(mWindow, 3840, 60f);

        assertEquals(1, mUhdHelper.mRequestedModeId);
    }

    /**
     * The display in a mode listed twice that's the original's size and rate: the window asks for the mode it's in, not the original's
     * id (a needless switch to the other)
     */
    @Test
    public void aRestoreInTheOriginalsTwinKeepsTheModeItsIn() {
        Mode uhd60Twin = new Mode(5, 3840, 2160, 60f);
        mUhdHelper.set(UHD_60, UHD_60, uhd60Twin, UHD_24);
        mHelper.saveOriginalState();
        mUhdHelper.mCurrent = uhd60Twin;
        WindowManager.LayoutParams params = mWindow.getAttributes();
        params.preferredDisplayModeId = UHD_24.getModeId();
        mWindow.setAttributes(params);

        mHelper.restoreOriginalState(mWindow);

        assertEquals(5, mWindow.getAttributes().preferredDisplayModeId);
    }

    /**
     * Not made with the player hidden: no switch, not a failure (no pause, no "Failed" on the overlay)
     */
    @Test
    public void aSwitchNotMadeWithThePlayerHiddenIsToldAsNoSwitch() {
        mUhdHelper.set(UHD_60, UHD_60, UHD_24);
        mUhdHelper.mShown = false;
        mHelper.syncDisplayMode(mWindow, 3840, 24f);
        mEvents.clear();

        mHelper.onModeChanged(null);

        assertEquals(Collections.singletonList("cancel player hidden"), mEvents);
    }

    /**
     * A switch back to the original mode not made: no switch, not a failure
     */
    @Test
    public void aSwitchBackToTheOriginalNotMadeIsToldAsNoSwitch() {
        mUhdHelper.set(UHD_60, UHD_60, UHD_24);
        mHelper.saveOriginalState();
        mUhdHelper.mCurrent = UHD_24;
        mHelper.restoreOriginalState(mWindow);
        mEvents.clear();

        mHelper.onModeChanged(null);

        assertEquals(Collections.singletonList("cancel original mode not made"), mEvents);
    }

    /**
     * Found made once the wait timed out: an end not reported
     */
    @Test
    public void aSwitchFoundMadeAtTheTimeoutIsntReported() {
        mUhdHelper.set(UHD_60, UHD_60, UHD_24);
        mHelper.syncDisplayMode(mWindow, 3840, 24f);
        mUhdHelper.mCurrent = UHD_24;
        mEvents.clear();

        mHelper.onModeChanged(null);

        assertEquals(Collections.singletonList("end false"), mEvents);
    }

    /**
     * Without the double refresh rate, 30 fps is played at 30 Hz as before: the 60 Hz the display is in doesn't go first
     */
    @Test
    public void thirtyFpsSwitchesToThirtyHzWithoutTheDoubleRate() {
        mUhdHelper.set(UHD_60, UHD_60, UHD_30);

        assertTrue(mHelper.syncDisplayMode(mWindow, 3840, 30f));

        assertEquals(4, mUhdHelper.mRequestedModeId);
    }

    /**
     * Kept only as the video's mode is skipped: told so, and the window isn't pointed back to the mode the display reports. Told as
     * kept, as it shows the frames evenly (30 fps on 60 Hz): it was "no mode for 30 fps".
     */
    @Test
    public void aModeKeptAsTheVideosIsSkippedLeavesTheWindow() {
        mUhdHelper.set(UHD_60, UHD_60, UHD_30);

        for (int i = 0; i < DisplaySyncHelper.FAILED_SWITCHES_TO_SKIP; i++) {
            mHelper.syncDisplayMode(mWindow, 3840, 30f);
            mHelper.onModeChanged(null); // timed out, still at 60 Hz
        }

        mEvents.clear();
        mUhdHelper.mRequestedModeId = 0;
        // The window still asks for the mode (the fake display switches nothing)
        WindowManager.LayoutParams params = mWindow.getAttributes();
        params.preferredDisplayModeId = UHD_30.getModeId();
        mWindow.setAttributes(params);

        mHelper.syncDisplayMode(mWindow, 3840, 30f);

        assertEquals(0, mUhdHelper.mRequestedModeId);
        assertEquals(UHD_30.getModeId(), mWindow.getAttributes().preferredDisplayModeId);
        assertEquals(Collections.singletonList("cancel 3840x2160@60 matches 30 fps (failed: 3840x2160@30)"), mEvents);
    }

    /**
     * Once the switch back to the original had its time, the display in the last video's mode is there for another reason: saved
     */
    @Test
    public void theLastModeSwitchedToIsSavedOnceTheSwitchBackHadItsTime() {
        mUhdHelper.set(UHD_60, UHD_60, UHD_24);
        mHelper.saveOriginalState();
        mHelper.syncDisplayMode(mWindow, 3840, 24f);
        mUhdHelper.mCurrent = UHD_24;
        mHelper.onModeChanged(UHD_24);
        mHelper.restoreOriginalState(mWindow);

        mHelper.mTimeMs += DisplaySyncHelper.RESTORE_GUARD_MS - 1;
        mHelper.saveOriginalState();
        assertEquals(UHD_60, mHelper.getOriginalMode());

        mHelper.mTimeMs += 1;
        mHelper.saveOriginalState();
        assertEquals(UHD_24, mHelper.getOriginalMode());
    }

    /**
     * The player left, the display going back by itself (no restore asked): once it had its time, the mode it's in is saved
     */
    @Test
    public void theLastModeSwitchedToIsSavedOnceThePlayerLeftLongAgo() {
        mUhdHelper.set(UHD_60, UHD_60, UHD_24);
        mHelper.saveOriginalState();
        mHelper.syncDisplayMode(mWindow, 3840, 24f);
        mUhdHelper.mCurrent = UHD_24;
        mHelper.onModeChanged(UHD_24);
        mHelper.onDisplayGoingBack();

        mHelper.mTimeMs += DisplaySyncHelper.RESTORE_GUARD_MS;
        mHelper.saveOriginalState();

        assertEquals(UHD_24, mHelper.getOriginalMode());
    }

    /**
     * A restore asked long ago doesn't end the wait for the display going back after the player left now
     */
    @Test
    public void aRestoreLongAgoDoesntEndTheWaitForTheDisplayGoingBack() {
        mUhdHelper.set(UHD_60, UHD_60, UHD_24);
        mHelper.saveOriginalState();
        mHelper.syncDisplayMode(mWindow, 3840, 24f);
        mUhdHelper.mCurrent = UHD_24;
        mHelper.onModeChanged(UHD_24);
        mHelper.restoreOriginalState(mWindow); // not made: the next video plays at 24 Hz, no switch

        mHelper.mTimeMs += 10 * DisplaySyncHelper.RESTORE_GUARD_MS;
        mHelper.onDisplayGoingBack();
        mHelper.saveOriginalState();

        assertEquals(UHD_60, mHelper.getOriginalMode());
    }

    /**
     * Kept as the video's mode is skipped, with the window asking for another mode (e.g. the previous video's): pointed back to the
     * mode the display is in
     */
    @Test
    public void aModeKeptAsTheVideosIsSkippedTakesBackAnotherModeOnTheWindow() {
        mUhdHelper.set(UHD_60, UHD_60, UHD_30, UHD_24);

        for (int i = 0; i < DisplaySyncHelper.FAILED_SWITCHES_TO_SKIP; i++) {
            mHelper.syncDisplayMode(mWindow, 3840, 30f);
            mHelper.onModeChanged(null);
        }

        setWindowMode(UHD_24.getModeId());

        mHelper.syncDisplayMode(mWindow, 3840, 30f);

        assertEquals(UHD_60.getModeId(), mWindow.getAttributes().preferredDisplayModeId);
    }

    /**
     * No mode for the video, with the window asking for another mode (e.g. the previous video's): pointed back to the mode the display
     * is in
     */
    @Test
    public void noModeForTheVideoTakesBackAnotherModeOnTheWindow() {
        mUhdHelper.set(UHD_60, UHD_60, UHD_24);
        setWindowMode(UHD_24.getModeId());

        mHelper.syncDisplayMode(mWindow, 3840, 50f);

        assertEquals(UHD_60.getModeId(), mWindow.getAttributes().preferredDisplayModeId);
    }

    /**
     * With the double refresh rate on, 23.976 fps is switched to 47.952 Hz from the 23.976 Hz the display is in (e.g. kept from the
     * video before): it stayed in it, as it showed the frames as evenly
     */
    @Test
    public void theDoubleRateIsSwitchedToFromTheSingleRateTheDisplayIsIn() {
        Mode uhd47 = new Mode(5, 3840, 2160, 48_000f / 1_001f);
        Mode uhd23 = new Mode(6, 3840, 2160, 24_000f / 1_001f);
        mUhdHelper.set(uhd23, UHD_60, uhd47, uhd23);
        mHelper.setDoubleRefreshRateEnabled(true);

        mHelper.syncDisplayMode(mWindow, 3840, 24_000f / 1_001f);

        assertEquals(uhd47.getModeId(), mUhdHelper.mRequestedModeId);
    }

    /**
     * A refresh rate the user skips isn't switched to: the next rate the display has for the video is, as if it didn't have it (e.g.
     * 23.976 Hz for 23.976 fps with 24 Hz skipped)
     */
    @Test
    public void aSkippedRefreshRateGivesWayToTheNextRate() {
        Mode uhd23 = new Mode(6, 3840, 2160, 24_000f / 1_001f);
        mUhdHelper.set(UHD_60, UHD_60, UHD_24, uhd23);
        mHelper.setSkippedRefreshRates(Collections.singletonList(24_000));

        mHelper.syncDisplayMode(mWindow, 3840, 24f);

        assertEquals(uhd23.getModeId(), mUhdHelper.mRequestedModeId);
    }

    /**
     * With the double refresh rate on, a doubled rate skipped gives way to the single rate: 23.976 fps with 47.952 Hz skipped is played
     * at 23.976 Hz. Before 48 Hz too, which doesn't show the frames evenly (see DisplaySyncHelper#findCloserMode).
     */
    @Test
    public void aSkippedDoubleRateGivesWayToTheSingleRate() {
        Mode uhd47 = new Mode(5, 3840, 2160, 48_000f / 1_001f);
        Mode uhd48 = new Mode(7, 3840, 2160, 48f);
        Mode uhd23 = new Mode(6, 3840, 2160, 24_000f / 1_001f);
        mUhdHelper.set(UHD_60, UHD_60, uhd47, uhd23);
        mHelper.setDoubleRefreshRateEnabled(true);
        mHelper.setSkippedRefreshRates(Collections.singletonList(47_952));

        assertEquals(uhd23, mHelper.getTargetMode(3840, 24_000f / 1_001f));
        assertEquals(uhd47, mHelper.getTargetMode(3840, 24_000f / 1_001f, false));

        mUhdHelper.set(UHD_60, UHD_60, uhd47, uhd48, uhd23);

        assertEquals(uhd23, mHelper.getTargetMode(3840, 24_000f / 1_001f));
    }

    /**
     * With no rate left for the video but one skipped, there's no mode for it: the one it would have without the rates skipped is told
     * apart (see AutoFrameRateController#getRefreshRateSkipped)
     */
    @Test
    public void noRateLeftButASkippedOneIsNoModeForTheVideo() {
        Mode uhd48 = new Mode(5, 3840, 2160, 48_000f / 1_001f);
        mUhdHelper.set(UHD_60, UHD_60, uhd48);
        mHelper.setDoubleRefreshRateEnabled(true);
        mHelper.setSkippedRefreshRates(Collections.singletonList(47_952));

        assertNull(mHelper.getTargetMode(3840, 24_000f / 1_001f));
        assertEquals(uhd48, mHelper.getTargetMode(3840, 24_000f / 1_001f, false));
    }

    /**
     * The display in a rate skipped (e.g. its original mode) isn't kept in it for a video either
     */
    @Test
    public void theModeTheDisplayIsInIsntKeptAtASkippedRate() {
        mUhdHelper.set(UHD_24, UHD_60, UHD_24);
        mHelper.setSkippedRefreshRates(Collections.singletonList(24_000));

        assertEquals(UHD_60, mHelper.getTargetMode(3840, 24f));
    }

    private void setWindowMode(int modeId) {
        WindowManager.LayoutParams params = mWindow.getAttributes();
        params.preferredDisplayModeId = modeId;
        mWindow.setAttributes(params);
    }
}
