package com.liskovsoft.smartyoutubetv2.common.prefs;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The subtitles turned off on a channel stay off. Every pick of a language added the channel again, and turning them off took one of
 * them out: after two picks they came back with the channel's next video, or with the same one loaded again.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PlayerDataSubtitlesPerChannelTest {
    private static final String CHANNEL = "UC_channel";
    private static final String OTHER_CHANNEL = "UC_other";
    /**
     * Of the channels in the player's settings (see PlayerData#restoreState)
     */
    private static final int CHANNELS_INDEX = 54;

    @After
    public void tearDown() {
        getData().disableSubtitlesPerChannel(CHANNEL);
        getData().disableSubtitlesPerChannel(OTHER_CHANNEL);
        ShadowLooper.shadowMainLooper().idle(); // saved
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void offAfterSeveralPicks_staysOff() {
        PlayerData data = getData();
        data.enableSubtitlesPerChannel(CHANNEL);
        data.enableSubtitlesPerChannel(CHANNEL);
        assertTrue(data.isSubtitlesPerChannelEnabled(CHANNEL));

        data.disableSubtitlesPerChannel(CHANNEL);

        assertFalse(data.isSubtitlesPerChannelEnabled(CHANNEL));

        ShadowLooper.shadowMainLooper().idle(); // saved
        data.onProfileChanged(); // restored

        assertFalse(data.isSubtitlesPerChannelEnabled(CHANNEL));
    }

    /**
     * Saved more than once by a version before the fix
     */
    @Test
    public void offOfAChannelSavedTwice_staysOff_theOthersStayOn() {
        PlayerData data = getData();
        restore(CHANNEL, OTHER_CHANNEL, CHANNEL);
        assertTrue(data.isSubtitlesPerChannelEnabled(CHANNEL));

        data.disableSubtitlesPerChannel(CHANNEL);

        assertFalse(data.isSubtitlesPerChannelEnabled(CHANNEL));
        assertTrue(data.isSubtitlesPerChannelEnabled(OTHER_CHANNEL));
    }

    /**
     * The settings as they are, with these channels
     */
    private static void restore(String... channels) {
        PlayerData data = getData();
        AppPrefs prefs = AppPrefs.instance(RuntimeEnvironment.getApplication());
        data.setSubtitlesPerChannelEnabled(data.isSubtitlesPerChannelEnabled());
        ShadowLooper.shadowMainLooper().idle(); // saved

        String[] saved = Helpers.splitData(prefs.getProfileData(PlayerData.VIDEO_PLAYER_DATA));
        saved[CHANNELS_INDEX] = Helpers.mergeArray((Object[]) channels);
        prefs.setProfileData(PlayerData.VIDEO_PLAYER_DATA, Helpers.mergeData((Object[]) saved));
        data.onProfileChanged();
    }

    private static PlayerData getData() {
        return PlayerData.instance(RuntimeEnvironment.getApplication());
    }
}
