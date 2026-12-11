package com.liskovsoft.smartyoutubetv2.common.prefs;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TrackSelectorUtil;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import static org.junit.Assert.assertEquals;

/**
 * The lowest quality the app lowers a video to by itself (see PlayerData#getMinVideoHeight)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PlayerDataMinVideoHeightTest {
    @After
    public void tearDown() {
        getData().setMinVideoHeight(PlayerData.MIN_VIDEO_HEIGHT_DEFAULT);
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    /**
     * Saved by a version before the setting: 720p
     */
    @Test
    public void minVideoHeight_defaultsTo720p() {
        PlayerData data = getData();
        String[] older = new String[66];
        older[12] = "1";
        AppPrefs.instance(RuntimeEnvironment.getApplication()).setProfileData(PlayerData.VIDEO_PLAYER_DATA, Helpers.mergeData((Object[]) older));

        data.onProfileChanged();

        assertEquals(720, data.getMinVideoHeight());
    }

    @Test
    public void minVideoHeight_isSaved() {
        PlayerData data = getData();
        data.setMinVideoHeight(1080);

        ShadowLooper.shadowMainLooper().idle(); // saved
        data.onProfileChanged(); // restored

        assertEquals(1080, data.getMinVideoHeight());
    }

    /**
     * The quality as YouTube names it, whatever the video's shape
     */
    @Test
    public void qualityHeight_isYouTubesName() {
        assertEquals(720, TrackSelectorUtil.getQualityHeight(1280, 720));
        assertEquals(720, TrackSelectorUtil.getQualityHeight(720, 1280));
        assertEquals(720, TrackSelectorUtil.getQualityHeight(960, 720));
        assertEquals(720, TrackSelectorUtil.getQualityHeight(1280, 536));
        assertEquals(1080, TrackSelectorUtil.getQualityHeight(1920, 800));
        assertEquals(1080, TrackSelectorUtil.getQualityHeight(1440, 1080));
        assertEquals(360, TrackSelectorUtil.getQualityHeight(640, 360));
        assertEquals(480, TrackSelectorUtil.getQualityHeight(854, 480));
        assertEquals(1440, TrackSelectorUtil.getQualityHeight(2560, 1440));
        assertEquals(2160, TrackSelectorUtil.getQualityHeight(3840, 2160));
        assertEquals(-1, TrackSelectorUtil.getQualityHeight(-1, -1));
    }

    private static PlayerData getData() {
        return PlayerData.instance(RuntimeEnvironment.getApplication());
    }
}
