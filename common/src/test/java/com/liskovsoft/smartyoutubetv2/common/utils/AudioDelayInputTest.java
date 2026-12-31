package com.liskovsoft.smartyoutubetv2.common.utils;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * The audio delay typed in its dialog (see AppDialogUtil#createAudioDelayCategory)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class AudioDelayInputTest {
    /**
     * The keyboards of many languages type a comma as the decimal separator: it was refused without a word
     */
    @Test
    public void aCommaIsADecimalSeparator() {
        assertEquals(Integer.valueOf(500), AppDialogUtil.parseAudioDelayMs("0,5"));
        assertEquals(Integer.valueOf(-250), AppDialogUtil.parseAudioDelayMs("-0,25"));
        assertEquals(Integer.valueOf(1500), AppDialogUtil.parseAudioDelayMs("1,5"));
    }

    @Test
    public void aDotAndWholeSecondsAsBefore() {
        assertEquals(Integer.valueOf(500), AppDialogUtil.parseAudioDelayMs("0.5"));
        assertEquals(Integer.valueOf(2000), AppDialogUtil.parseAudioDelayMs("2"));
        assertEquals(Integer.valueOf(0), AppDialogUtil.parseAudioDelayMs("0"));
        assertEquals(Integer.valueOf(500), AppDialogUtil.parseAudioDelayMs(" 0.5 "));
    }

    @Test
    public void notANumberOrUnderAMillisecondIsRefused() {
        assertNull(AppDialogUtil.parseAudioDelayMs(null));
        assertNull(AppDialogUtil.parseAudioDelayMs(""));
        assertNull(AppDialogUtil.parseAudioDelayMs("abc"));
        assertNull(AppDialogUtil.parseAudioDelayMs("0,5,1"));
        assertNull(AppDialogUtil.parseAudioDelayMs("0.0001"));
        // Over a minute
        assertEquals(Integer.valueOf(60_000), AppDialogUtil.parseAudioDelayMs("60"));
        assertEquals(Integer.valueOf(-60_000), AppDialogUtil.parseAudioDelayMs("-60"));
        assertNull(AppDialogUtil.parseAudioDelayMs("60.5"));
        assertNull(AppDialogUtil.parseAudioDelayMs("-2148"));
        assertNull(AppDialogUtil.parseAudioDelayMs("99999999999"));
        // Arabic-Indic digits: isNumeric takes them, Float.parseFloat throws
        assertNull(AppDialogUtil.parseAudioDelayMs("٠.٥"));
    }
}
