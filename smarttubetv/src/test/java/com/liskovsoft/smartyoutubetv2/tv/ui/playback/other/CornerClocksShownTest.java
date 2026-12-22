package com.liskovsoft.smartyoutubetv2.tv.ui.playback.other;

import android.app.Application;
import android.content.Context;

import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerClockData;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The clocks button of the player: there while anything is in the corner, the date alone too
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class CornerClocksShownTest {
    private final Context mContext = RuntimeEnvironment.getApplication();

    @After
    public void tearDown() {
        PlayerClockData.instance(mContext).setDateEnabled(false);
    }

    @Test
    public void theDateAlone() {
        PlayerData.instance(mContext).setGlobalClockEnabled(false);
        PlayerData.instance(mContext).setGlobalEndingTimeEnabled(false);
        assertFalse(VideoPlayerGlue.hasCornerClocks(mContext));

        PlayerClockData.instance(mContext).setDateEnabled(true);
        assertTrue(VideoPlayerGlue.hasCornerClocks(mContext));
    }
}
