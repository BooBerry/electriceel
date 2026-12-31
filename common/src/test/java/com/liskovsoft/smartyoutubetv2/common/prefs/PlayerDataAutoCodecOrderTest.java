package com.liskovsoft.smartyoutubetv2.common.prefs;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.AutoQuality;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.Collections;

import static org.junit.Assert.assertEquals;

/**
 * The Auto preset's codec order: moved out of the player's string, where SmartTube's next setting goes to its index
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PlayerDataAutoCodecOrderTest {
    @After
    public void tearDown() {
        getData().setAutoCodecOrder(AutoQuality.ORDER_AV1_VP9_AVC);
        getData().setAutoMaxSize(AutoQuality.MAX_SIZE_DISPLAY);
        getData().setAutoHdrCodecOrder(AutoQuality.HDR_ORDER_SAME);
        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    @Test
    public void theOldOneIsTakenOver_once() {
        PlayerData data = getData();
        // The max size saved alone, as before
        getPrefs().setProfileData(PlayerData.AUTO_MAX_SIZE_DATA, Helpers.mergeData(3840));
        setPlayersIndex67(AutoQuality.ORDER_AVC_FIRST);

        data.onProfileChanged();
        assertEquals(AutoQuality.ORDER_AVC_FIRST, data.getAutoCodecOrder());
        assertEquals(3840, data.getAutoMaxSize());

        // SmartTube's own value there since
        setPlayersIndex67(AutoQuality.ORDER_VP9_AV1_AVC);
        data.onProfileChanged();
        assertEquals(AutoQuality.ORDER_AVC_FIRST, data.getAutoCodecOrder());
    }

    @Test
    public void theDefaultIsKeptToo() {
        PlayerData data = getData();
        getPrefs().setProfileData(PlayerData.AUTO_MAX_SIZE_DATA, "");
        getPrefs().setProfileData(PlayerData.VIDEO_PLAYER_DATA, Helpers.mergeData((Object[]) new String[67]));
        data.onProfileChanged();

        setPlayersIndex67(AutoQuality.ORDER_AVC_FIRST);
        data.onProfileChanged();

        assertEquals(AutoQuality.ORDER_AV1_VP9_AVC, data.getAutoCodecOrder());
    }

    @Test
    public void notInThePlayersString() {
        PlayerData data = getData();
        data.setAutoCodecOrder(AutoQuality.ORDER_VP9_AV1_AVC);
        data.persistNow();
        ShadowLooper.shadowMainLooper().idle();

        assertEquals(67, Helpers.splitData(getPrefs().getProfileData(PlayerData.VIDEO_PLAYER_DATA)).length);

        data.onProfileChanged();
        assertEquals(AutoQuality.ORDER_VP9_AV1_AVC, data.getAutoCodecOrder());
    }

    @Test
    public void theHdrOrderIsItsOwn() {
        PlayerData data = getData();
        // Saved before it was there
        getPrefs().setProfileData(PlayerData.AUTO_MAX_SIZE_DATA, Helpers.mergeData(3840, AutoQuality.ORDER_AV1_VP9_AVC));
        data.onProfileChanged();
        assertEquals(AutoQuality.HDR_ORDER_SAME, data.getAutoHdrCodecOrder());

        data.setAutoHdrCodecOrder(AutoQuality.ORDER_VP9_AV1_AVC);
        data.onProfileChanged();

        assertEquals(AutoQuality.ORDER_VP9_AV1_AVC, data.getAutoHdrCodecOrder());
        assertEquals(AutoQuality.ORDER_AV1_VP9_AVC, data.getAutoCodecOrder());
        assertEquals(3840, data.getAutoMaxSize());
    }

    /**
     * There, but couldn't be read (e.g. too many files open): the defaults aren't saved over it, nor with the next change
     */
    @Test
    public void unreadableOnesAreKept() {
        PlayerData data = getData();
        getPrefs().onAccountChanged(null);
        getPrefs().setProfileData(PlayerData.VIDEO_PLAYER_DATA, Helpers.mergeData((Object[]) new String[67]));
        String saved = Helpers.mergeData(1920, AutoQuality.ORDER_VP9_AV1_AVC, AutoQuality.ORDER_VP9_AV1_AVC);

        TestAccounts.makeUnreadable(getPrefs(), PlayerData.AUTO_MAX_SIZE_DATA);
        data.onProfileChanged();
        TestAccounts.assertNotSaved(getPrefs(), PlayerData.AUTO_MAX_SIZE_DATA);

        // Still unreadable when one is changed
        data.setAutoCodecOrder(AutoQuality.ORDER_AVC_FIRST);
        assertEquals(AutoQuality.ORDER_AVC_FIRST, data.getAutoCodecOrder());
        TestAccounts.assertNotSaved(getPrefs(), PlayerData.AUTO_MAX_SIZE_DATA);

        TestAccounts.makeReadable(getPrefs(), PlayerData.AUTO_MAX_SIZE_DATA, saved);
        data.setAutoCodecOrder(AutoQuality.ORDER_AVC_FIRST);

        assertEquals(Helpers.mergeData(1920, AutoQuality.ORDER_AVC_FIRST, AutoQuality.ORDER_VP9_AV1_AVC),
                getPrefs().getProfileData(PlayerData.AUTO_MAX_SIZE_DATA));
    }

    /**
     * Changed while they can't be read, two of them: both are kept, and saved with the third with the player's next save
     */
    @Test
    public void changesWhileUnreadableAreSavedLater() {
        PlayerData data = getData();
        getPrefs().onAccountChanged(null);
        getPrefs().setProfileData(PlayerData.VIDEO_PLAYER_DATA, Helpers.mergeData((Object[]) new String[67]));
        String saved = Helpers.mergeData(1920, AutoQuality.ORDER_VP9_AV1_AVC, AutoQuality.ORDER_VP9_AV1_AVC);
        TestAccounts.makeUnreadable(getPrefs(), PlayerData.AUTO_MAX_SIZE_DATA);
        data.onProfileChanged();

        data.setAutoCodecOrder(AutoQuality.ORDER_AVC_FIRST);
        data.setAutoMaxSize(3840);
        assertEquals(AutoQuality.ORDER_AVC_FIRST, data.getAutoCodecOrder());
        TestAccounts.assertNotSaved(getPrefs(), PlayerData.AUTO_MAX_SIZE_DATA);

        TestAccounts.makeReadable(getPrefs(), PlayerData.AUTO_MAX_SIZE_DATA, saved);
        data.persistNow();
        ShadowLooper.shadowMainLooper().idle();

        assertEquals(Helpers.mergeData(3840, AutoQuality.ORDER_AVC_FIRST, AutoQuality.ORDER_VP9_AV1_AVC),
                getPrefs().getProfileData(PlayerData.AUTO_MAX_SIZE_DATA));
    }

    /**
     * Another one changed once they can be read: the first change stays, not only shown till then
     */
    @Test
    public void anotherChangeOnceReadableKeepsTheFirst() {
        PlayerData data = getData();
        getPrefs().onAccountChanged(null);
        TestAccounts.makeUnreadable(getPrefs(), PlayerData.AUTO_MAX_SIZE_DATA);
        data.onProfileChanged();
        data.setAutoCodecOrder(AutoQuality.ORDER_AVC_FIRST);
        assertEquals(AutoQuality.ORDER_AVC_FIRST, data.getAutoCodecOrder());

        TestAccounts.makeReadable(getPrefs(), PlayerData.AUTO_MAX_SIZE_DATA,
                Helpers.mergeData(1920, AutoQuality.ORDER_VP9_AV1_AVC, AutoQuality.ORDER_VP9_AV1_AVC));
        data.setAutoMaxSize(2560);

        assertEquals(Helpers.mergeData(2560, AutoQuality.ORDER_AVC_FIRST, AutoQuality.ORDER_VP9_AV1_AVC),
                getPrefs().getProfileData(PlayerData.AUTO_MAX_SIZE_DATA));
        assertEquals(AutoQuality.ORDER_AVC_FIRST, data.getAutoCodecOrder());
    }

    /**
     * The storage sync reads the same account's settings again, with the Auto preset's readable by then or not yet
     */
    @Test
    public void aSyncKeepsTheChangesWhileUnreadable() {
        PlayerData data = getData();

        for (boolean isReadableBefore : new boolean[] {true, false}) {
            int maxSize = isReadableBefore ? 1920 : 2560; // the same value isn't written twice (see AppPrefs)
            String saved = Helpers.mergeData(maxSize, AutoQuality.ORDER_VP9_AV1_AVC, AutoQuality.ORDER_VP9_AV1_AVC);
            getPrefs().onAccountChanged(null);
            getPrefs().setProfileData(PlayerData.VIDEO_PLAYER_DATA, Helpers.mergeData((Object[]) new String[67]));
            TestAccounts.makeUnreadable(getPrefs(), PlayerData.AUTO_MAX_SIZE_DATA);
            data.onProfileChanged();
            data.setAutoCodecOrder(AutoQuality.ORDER_AVC_FIRST);

            if (isReadableBefore) {
                TestAccounts.makeReadable(getPrefs(), PlayerData.AUTO_MAX_SIZE_DATA, saved);
            }

            data.persistPendingData();

            if (isReadableBefore) {
                assertEquals(Helpers.mergeData(maxSize, AutoQuality.ORDER_AVC_FIRST, AutoQuality.ORDER_VP9_AV1_AVC),
                        getPrefs().getProfileData(PlayerData.AUTO_MAX_SIZE_DATA));
            }

            data.onProfileDataSynced(Collections.singleton(PlayerData.VIDEO_PLAYER_DATA));
            assertEquals(AutoQuality.ORDER_AVC_FIRST, data.getAutoCodecOrder());

            if (!isReadableBefore) {
                TestAccounts.assertNotSaved(getPrefs(), PlayerData.AUTO_MAX_SIZE_DATA);
                TestAccounts.makeReadable(getPrefs(), PlayerData.AUTO_MAX_SIZE_DATA, saved);
                data.persistPendingData();
            }

            assertEquals(Helpers.mergeData(maxSize, AutoQuality.ORDER_AVC_FIRST, AutoQuality.ORDER_VP9_AV1_AVC),
                    getPrefs().getProfileData(PlayerData.AUTO_MAX_SIZE_DATA));
        }
    }

    /**
     * Told again, as when another account is removed: the changes stay. Another one selected: they're neither its own nor kept.
     */
    @Test
    public void onlyTheSameAccountKeepsTheChangesWhileUnreadable() {
        PlayerData data = getData();
        String others = Helpers.mergeData(3840, AutoQuality.ORDER_AV1_VP9_AVC, AutoQuality.HDR_ORDER_SAME);
        String othersKey = TestAccounts.FIRST.getProfileName() + "_" + PlayerData.AUTO_MAX_SIZE_DATA;

        try {
            for (boolean isSame : new boolean[] {true, false}) {
                int maxSize = isSame ? 1920 : 2560; // the same value isn't written twice (see AppPrefs)
                getPrefs().onAccountChanged(null);
                getPrefs().setProfileData(PlayerData.VIDEO_PLAYER_DATA, Helpers.mergeData((Object[]) new String[67]));
                getPrefs().setData(othersKey, others);
                TestAccounts.makeUnreadable(getPrefs(), PlayerData.AUTO_MAX_SIZE_DATA);
                data.onProfileChanged();
                data.setAutoCodecOrder(AutoQuality.ORDER_AVC_FIRST);

                getPrefs().onAccountChanged(isSame ? null : TestAccounts.FIRST);
                assertEquals(isSame ? AutoQuality.ORDER_AVC_FIRST : AutoQuality.ORDER_AV1_VP9_AVC, data.getAutoCodecOrder());
                TestAccounts.assertNotSaved(getPrefs(), PlayerData.AUTO_MAX_SIZE_DATA);

                TestAccounts.makeReadable(getPrefs(), PlayerData.AUTO_MAX_SIZE_DATA,
                        Helpers.mergeData(maxSize, AutoQuality.ORDER_VP9_AV1_AVC, AutoQuality.ORDER_VP9_AV1_AVC));
                getPrefs().persistPendingData();
                assertEquals(others, getPrefs().getData(othersKey));
                getPrefs().onAccountChanged(null);

                int order = isSame ? AutoQuality.ORDER_AVC_FIRST : AutoQuality.ORDER_VP9_AV1_AVC;
                assertEquals(order, data.getAutoCodecOrder());
                assertEquals(Helpers.mergeData(maxSize, order, AutoQuality.ORDER_VP9_AV1_AVC),
                        getPrefs().getProfileData(PlayerData.AUTO_MAX_SIZE_DATA));
            }
        } finally {
            getPrefs().onAccountChanged(null);
            getPrefs().setData(othersKey, "");
        }
    }

    /**
     * Not saved to another account
     */
    @Test
    public void changesWhileUnreadableStayTheAccounts() {
        PlayerData data = getData();
        getPrefs().onAccountChanged(null);
        String saved = Helpers.mergeData(1920, AutoQuality.ORDER_VP9_AV1_AVC, AutoQuality.ORDER_VP9_AV1_AVC);
        TestAccounts.makeUnreadable(getPrefs(), PlayerData.AUTO_MAX_SIZE_DATA);
        data.onProfileChanged();
        data.setAutoCodecOrder(AutoQuality.ORDER_AVC_FIRST);

        // As another account's
        data.onProfileChanged();
        TestAccounts.makeReadable(getPrefs(), PlayerData.AUTO_MAX_SIZE_DATA, saved);
        data.setAutoMaxSize(3840);

        assertEquals(Helpers.mergeData(3840, AutoQuality.ORDER_VP9_AV1_AVC, AutoQuality.ORDER_VP9_AV1_AVC),
                getPrefs().getProfileData(PlayerData.AUTO_MAX_SIZE_DATA));
    }

    @Test
    public void theOldOneUnreadable_isTakenOverLater() {
        PlayerData data = getData();
        getPrefs().onAccountChanged(null);
        getPrefs().setProfileData(PlayerData.AUTO_MAX_SIZE_DATA, Helpers.mergeData(3840));
        TestAccounts.makeUnreadable(getPrefs(), PlayerData.VIDEO_PLAYER_DATA);

        data.onProfileChanged();
        assertEquals(Helpers.mergeData(3840), getPrefs().getProfileData(PlayerData.AUTO_MAX_SIZE_DATA));

        String[] player = new String[68];
        player[67] = String.valueOf(AutoQuality.ORDER_AVC_FIRST);
        TestAccounts.makeReadable(getPrefs(), PlayerData.VIDEO_PLAYER_DATA, Helpers.mergeData((Object[]) player));
        data.onProfileChanged();
        assertEquals(AutoQuality.ORDER_AVC_FIRST, data.getAutoCodecOrder());
    }

    /**
     * Each of them as the first one used, and before a video is opened. Not off the main thread, where the player picks its format.
     */
    @Test
    public void usedOnceReadable() throws InterruptedException {
        PlayerData data = getData();
        getPrefs().onAccountChanged(null);
        String saved = Helpers.mergeData(1920, AutoQuality.ORDER_VP9_AV1_AVC, AutoQuality.ORDER_AV1_VP9_AVC);

        for (int i = 0; i < 4; i++) {
            TestAccounts.makeUnreadable(getPrefs(), PlayerData.AUTO_MAX_SIZE_DATA);
            data.onProfileChanged();
            assertEquals(AutoQuality.MAX_SIZE_DISPLAY, data.getAutoMaxSize());
            TestAccounts.makeReadable(getPrefs(), PlayerData.AUTO_MAX_SIZE_DATA, saved);

            if (i == 0) {
                assertEquals(1920, data.getAutoMaxSize());
            } else if (i == 1) {
                assertEquals(AutoQuality.ORDER_VP9_AV1_AVC, data.getAutoCodecOrder());
            } else if (i == 2) {
                assertEquals(AutoQuality.ORDER_AV1_VP9_AVC, data.getAutoHdrCodecOrder());
            }

            for (boolean isOpened : new boolean[] {false, true}) {
                if (isOpened) {
                    data.readAutoIfReadable();
                }

                int[] maxSize = new int[1];
                Thread player = new Thread(() -> maxSize[0] = data.getAutoMaxSize());
                player.start();
                player.join();
                assertEquals(i < 3 || isOpened ? 1920 : AutoQuality.MAX_SIZE_DISPLAY, maxSize[0]);
            }
        }
    }

    /**
     * The codec order still in the player's string, which can't be read: taken over once it can be
     */
    @Test
    public void theOldOneUnreadable_usedOnceReadable() {
        PlayerData data = getData();
        getPrefs().onAccountChanged(null);
        getPrefs().setProfileData(PlayerData.AUTO_MAX_SIZE_DATA, Helpers.mergeData(3840));
        TestAccounts.makeUnreadable(getPrefs(), PlayerData.VIDEO_PLAYER_DATA);
        data.onProfileChanged();
        assertEquals(AutoQuality.ORDER_AV1_VP9_AVC, data.getAutoCodecOrder());

        String[] player = new String[68];
        player[67] = String.valueOf(AutoQuality.ORDER_AVC_FIRST);
        TestAccounts.makeReadable(getPrefs(), PlayerData.VIDEO_PLAYER_DATA, Helpers.mergeData((Object[]) player));
        assertEquals(AutoQuality.ORDER_AVC_FIRST, data.getAutoCodecOrder());
        assertEquals(3840, data.getAutoMaxSize());
    }

    /**
     * The codec order still in the player's string, the max size saved alone and not to be read: the player saved meanwhile keeps the
     * order there till it's moved. One in the new file goes before it.
     */
    @Test
    public void thePlayerSavedBeforeTheMove_keepsTheOldOne() {
        PlayerData data = getData();
        getPrefs().onAccountChanged(null);

        for (boolean isRestarted : new boolean[] {false, true}) {
            for (boolean isMovedAlready : new boolean[] {false, true}) {
                TestAccounts.clearSaved(getPrefs(), PlayerData.AUTO_MAX_SIZE_DATA);
                setPlayersIndex67(AutoQuality.ORDER_AVC_FIRST);
                TestAccounts.makeUnreadable(getPrefs(), PlayerData.AUTO_MAX_SIZE_DATA);
                data.onProfileChanged();
                assertEquals(AutoQuality.ORDER_AVC_FIRST, data.getAutoCodecOrder());

                for (int i = 0; i < 2; i++) {
                    data.setClockEnabled(!data.isClockEnabled());
                    ShadowLooper.shadowMainLooper().idle();

                    if (isRestarted) {
                        data.onProfileChanged(); // read as at a start
                    }
                }

                TestAccounts.makeReadable(getPrefs(), PlayerData.AUTO_MAX_SIZE_DATA, isMovedAlready
                        ? Helpers.mergeData(3840, AutoQuality.ORDER_VP9_AV1_AVC, AutoQuality.HDR_ORDER_SAME) : Helpers.mergeData(3840));
                data.persistPendingData();

                int order = isMovedAlready ? AutoQuality.ORDER_VP9_AV1_AVC : AutoQuality.ORDER_AVC_FIRST;
                assertEquals(order, data.getAutoCodecOrder());
                assertEquals(3840, data.getAutoMaxSize());

                // Moved: gone from there with the next save, which leaves the index to SmartTube
                data.setClockEnabled(!data.isClockEnabled());
                ShadowLooper.shadowMainLooper().idle();
                assertEquals(67, Helpers.splitData(getPrefs().getProfileData(PlayerData.VIDEO_PLAYER_DATA)).length);
                data.onProfileChanged();
                assertEquals(order, data.getAutoCodecOrder());
            }
        }
    }

    private void setPlayersIndex67(int value) {
        String[] player = new String[68];
        player[67] = String.valueOf(value);
        getPrefs().setProfileData(PlayerData.VIDEO_PLAYER_DATA, Helpers.mergeData((Object[]) player));
    }

    private static AppPrefs getPrefs() {
        return AppPrefs.instance(RuntimeEnvironment.getApplication());
    }

    private static PlayerData getData() {
        return PlayerData.instance(RuntimeEnvironment.getApplication());
    }
}
