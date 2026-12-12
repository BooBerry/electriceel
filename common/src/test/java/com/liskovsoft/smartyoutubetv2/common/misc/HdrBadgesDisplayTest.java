package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.view.Display;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * The cards' "HDR" chip only on a display that shows HDR: an SDR TV gets the video tone mapped
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class HdrBadgesDisplayTest {
    private final Context mContext = RuntimeEnvironment.getApplication();

    @After
    public void tearDown() {
        HdrBadges.reset();
    }

    @Test
    public void hdrDisplay_shown() {
        setHdrDisplay(true);
        HdrBadges.setHdr("hdr", true);

        assertTrue(HdrBadges.isHdrShown(mContext, "hdr"));
    }

    @Test
    public void sdrDisplay_notShown() {
        setHdrDisplay(false);
        HdrBadges.setHdr("hdr", true);

        assertFalse(HdrBadges.isHdrShown(mContext, "hdr"));
    }

    /**
     * The box moved to an HDR TV: shown from then on
     */
    @Test
    public void theDisplayChanged_askedAgain() {
        setHdrDisplay(false);
        HdrBadges.setHdr("hdr", true);
        assertFalse(HdrBadges.isHdrShown(mContext, "hdr"));

        setHdrDisplay(true);

        assertTrue(HdrBadges.isHdrShown(mContext, "hdr"));
    }

    @Test
    public void sdrVideo_notShown() {
        setHdrDisplay(true);
        HdrBadges.setHdr("sdr", false);

        assertFalse(HdrBadges.isHdrShown(mContext, "sdr"));
        assertFalse(HdrBadges.isHdrShown(mContext, "unknown"));
        assertFalse(HdrBadges.isHdrShown(mContext, null));
    }

    private void setHdrDisplay(boolean hdr) {
        DisplayManager displayManager = (DisplayManager) mContext.getSystemService(Context.DISPLAY_SERVICE);
        Display display = displayManager.getDisplay(Display.DEFAULT_DISPLAY);

        if (hdr) {
            shadowOf(display).setDisplayHdrCapabilities(Display.DEFAULT_DISPLAY, 1000f, 500f, 0.05f,
                    Display.HdrCapabilities.HDR_TYPE_HDR10);
        } else {
            shadowOf(display).setDisplayHdrCapabilities(Display.DEFAULT_DISPLAY, 0f, 0f, 0f);
        }
    }
}
