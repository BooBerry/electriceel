package com.liskovsoft.smartyoutubetv2.common.prefs;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.ExoFormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Audio only (the video off) is saved on its own: the video format chosen in the settings stays
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PlayerDataVideoOffTest {
    private static final FormatItem AV1_FHD = ExoFormatItem.fromVideoSpec("1920,1080,60,av01", false);

    @Before
    public void setUp() {
        reset();
    }

    @After
    public void tearDown() {
        reset();
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void videoOff_keepsTheSavedFormat() {
        PlayerData data = getData();
        data.setFormat(AV1_FHD);

        data.setVideoOff(true);

        assertTrue(data.getFormat(FormatItem.TYPE_VIDEO).isDefault());
        assertEquals(AV1_FHD, data.getSavedVideoFormat());

        data.setVideoOff(false);

        assertEquals(AV1_FHD, data.getFormat(FormatItem.TYPE_VIDEO));
    }

    @Test
    public void videoOff_isSaved() {
        PlayerData data = getData();
        data.setFormat(AV1_FHD);
        data.setVideoOff(true);

        ShadowLooper.shadowMainLooper().idle(); // saved
        data.onProfileChanged(); // restored

        assertTrue(data.isVideoOff());
        assertEquals(AV1_FHD, data.getSavedVideoFormat());
    }

    /**
     * Disabled in the video formats of the player: audio only, the format chosen stays
     */
    @Test
    public void noVideoFormat_turnsTheVideoOff() {
        PlayerData data = getData();
        data.setFormat(AV1_FHD);
        data.setTempVideoFormat(FormatItem.VIDEO_SD_AVC_30);

        data.setFormat(FormatItem.NO_VIDEO);

        assertTrue(data.isVideoOff());
        assertEquals(AV1_FHD, data.getSavedVideoFormat());
        assertNull(data.getTempVideoFormat());
    }

    @Test
    public void aFormatPicked_turnsTheVideoOn() {
        PlayerData data = getData();
        data.setVideoOff(true);

        data.setFormat(AV1_FHD);

        assertFalse(data.isVideoOff());
        assertEquals(AV1_FHD, data.getFormat(FormatItem.TYPE_VIDEO));
    }

    /**
     * An older version saved Disabled of the video formats as the video format
     */
    @Test
    public void legacyVideoOff_isMigrated() {
        PlayerData data = getData();
        String[] legacy = new String[10];
        legacy[9] = FormatItem.NO_VIDEO.toString();
        AppPrefs.instance(RuntimeEnvironment.getApplication()).setProfileData(PlayerData.VIDEO_PLAYER_DATA, Helpers.mergeData((Object[]) legacy));

        data.onProfileChanged();

        assertTrue(data.isVideoOff());
        assertTrue(data.getFormat(FormatItem.TYPE_VIDEO).isDefault());
        assertEquals(data.getDefaultVideoFormat(), data.getSavedVideoFormat());
    }

    @Test
    public void legacyFormat_isKept() {
        PlayerData data = getData();
        String[] legacy = new String[10];
        legacy[9] = AV1_FHD.toString();
        AppPrefs.instance(RuntimeEnvironment.getApplication()).setProfileData(PlayerData.VIDEO_PLAYER_DATA, Helpers.mergeData((Object[]) legacy));

        data.onProfileChanged();

        assertFalse(data.isVideoOff());
        assertEquals(AV1_FHD, data.getFormat(FormatItem.TYPE_VIDEO));
    }

    private static void reset() {
        PlayerData data = getData();
        data.setVideoOff(false);
        data.setFormat(data.getDefaultVideoFormat());
        data.setTempVideoFormat(null);
    }

    private static PlayerData getData() {
        return PlayerData.instance(RuntimeEnvironment.getApplication());
    }
}
