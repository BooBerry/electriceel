package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.text.TextUtils;

import com.liskovsoft.mediaserviceinterfaces.oauth.Account;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The Timestamps and Video links buttons are on by default: for the buttons saved before they came too, but only once. Video links
 * is in the second field of the buttons.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PlayerTweaksDataButtonsTest {
    private static final Account FIRST_ACCOUNT = TestAccounts.FIRST;
    private static final Account SECOND_ACCOUNT = TestAccounts.SECOND;
    /**
     * Saved by a version before the Timestamps button: the defaults of then, without the button
     */
    private static final int OLD_BUTTONS = (int) (PlayerTweaksData.PLAYER_BUTTON_DEFAULT & ~PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS);
    private static final int BUTTONS_INDEX = 13;

    @Before
    public void setUp() {
        getPrefs().onAccountChanged(null); // the anonymous account
        clearSaved();
    }

    @After
    public void tearDown() {
        Utils.sHandler.removeCallbacksAndMessages(null);
        getPrefs().onAccountChanged(null);
        clearSaved();
    }

    @Test
    public void onForANewUser() {
        assertTrue(getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS));
        // Only the defaults: nothing to save (the storage sync would take the defaults for changes made here)
        assertTrue(TextUtils.isEmpty(getPrefs().getProfileData(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA)));
    }

    @Test
    public void turnedOnForTheSavedButtons() {
        saveButtons(OLD_BUTTONS | PlayerTweaksData.PLAYER_BUTTON_NEXT_FRAME);

        PlayerTweaksData data = getData();

        assertTrue(data.isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS));
        // The others stay as they were
        assertTrue(data.isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_NEXT_FRAME));
        assertFalse(data.isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_PLAYBACK_QUEUE));
        // Saved right away
        assertEquals(OLD_BUTTONS | PlayerTweaksData.PLAYER_BUTTON_NEXT_FRAME | PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS, savedButtons());
    }

    @Test
    public void turnedOffStaysOff() {
        saveButtons(OLD_BUTTONS);
        getData().setPlayerButtonDisabled(PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS);
        restart();

        assertFalse(getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS));
    }

    /**
     * Which ones were added can't be read: a button turned off since isn't turned on again
     */
    @Test
    public void turnedOffStaysOff_addedUnreadable() {
        for (String key : new String[] {PlayerTweaksData.PLAYER_BUTTONS_ADDED_DATA, PlayerTweaksData.PLAYER_BUTTONS2_ADDED_DATA}) {
            saveButtons(OLD_BUTTONS);
            getData().setPlayerButtonDisabled(PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS | PlayerTweaksData.PLAYER_BUTTON_VIDEO_LINKS);
            restart();
            String added = getPrefs().getProfileData(key);
            TestAccounts.makeUnreadable(getPrefs(), key);
            PlayerTweaksData.resetInstanceForTesting();
            getData();
            restart();
            TestAccounts.assertNotSaved(getPrefs(), key);
            TestAccounts.makeReadable(getPrefs(), key, added);
            PlayerTweaksData.resetInstanceForTesting();

            assertFalse(getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS));
            assertFalse(getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_VIDEO_LINKS));
        }
    }

    /**
     * SmartTube's buttons can't be read at the first start: another setting saved doesn't mark them as this app's old ones, to be moved
     */
    @Test
    public void smartTubesUnreadableButtonsAreNotMarkedAsOld() {
        TestAccounts.makeUnreadable(getPrefs(), PlayerTweaksData.PLAYER_BUTTONS2_DATA);
        PlayerTweaksData.resetInstanceForTesting();
        getData().setLongSpeedListEnabled(!getData().isLongSpeedListEnabled());
        restart();

        assertTrue(TextUtils.isEmpty(getPrefs().getProfileData(PlayerTweaksData.SHORTS_POSITION_DATA)));
        TestAccounts.makeReadable(getPrefs(), PlayerTweaksData.PLAYER_BUTTONS2_DATA, "0");
    }

    /**
     * Nor does Shorts' position changed then: it waits for them, over a sync and the account picked again too, and is saved as they're
     * read. SmartTube's bits stay as they are: 1 | 3 << 3 has the ones the old Live and stream type buttons had.
     */
    @Test
    public void shortsPositionChangedWhileTheButtonsAreUnreadableIsKept() {
        int smartTubes = 1 | 3 << 3;

        for (int savedBy = 0; savedBy < 3; savedBy++) {
            clearSaved();
            TestAccounts.makeUnreadable(getPrefs(), PlayerTweaksData.PLAYER_BUTTONS2_DATA);
            PlayerTweaksData.resetInstanceForTesting();
            getData().setRememberPositionOfShortsEnabled(true);
            ShadowLooper.shadowMainLooper().idle();
            getData().onProfileDataSynced(Collections.singleton(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA));
            getPrefs().onAccountChanged(null);
            assertTrue(getData().isRememberPositionOfShortsEnabled());
            assertTrue(TextUtils.isEmpty(getPrefs().getProfileData(PlayerTweaksData.SHORTS_POSITION_DATA)));

            TestAccounts.makeReadable(getPrefs(), PlayerTweaksData.PLAYER_BUTTONS2_DATA, String.valueOf(smartTubes));

            if (savedBy == 0) {
                getPrefs().persistPendingData();
            } else if (savedBy == 1) {
                getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_LIVE); // read again at its use
            } else {
                getPrefs().onAccountChanged(null);
            }

            for (int i = 0; i < 2; i++) {
                PlayerTweaksData.resetInstanceForTesting();
                assertTrue(getData().isRememberPositionOfShortsEnabled());
                assertEquals(smartTubes, Helpers.parseInt(getPrefs().getProfileData(PlayerTweaksData.PLAYER_BUTTONS2_DATA)) & smartTubes);
                assertFalse(getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_LIVE));
            }
        }
    }

    /**
     * The main file can't be read, the ones of the buttons can: reading it again reads them too, before what's changed is saved
     */
    @Test
    public void changedWhileOnlyTheMainFileIsUnreadable_kept() {
        int[] players = {PlayerButtons.PLAYER_CLASSIC, PlayerButtons.PLAYER_MODERN};

        // Read again by: the save, once it's readable before it, the next save, the time, a sync, the account picked again
        for (int way = 0; way < 5; way++) {
            // Live, stream type, the order of each player, one of the main file
            for (int change = 0; change < 5; change++) {
                String name = way + " " + change;
                clearSaved();
                PlayerTweaksData.resetInstanceForTesting();
                getData().setPlayerButtonDisabled(PlayerTweaksData.PLAYER_BUTTON_LIVE | PlayerTweaksData.PLAYER_BUTTON_STREAM_TYPE);
                getData().setPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_PIP);
                getData().setSonyFrameDropFixEnabled(true);
                restart();
                String main = getPrefs().getProfileData(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA);
                TestAccounts.makeUnreadable(getPrefs(), PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA);
                PlayerTweaksData.resetInstanceForTesting();
                PlayerTweaksData data = getData();
                List<List<Long>> orders = new ArrayList<>();

                for (int player : players) {
                    orders.add(new ArrayList<>(data.getPlayerButtonsOrder(player)));
                }

                if (way == 0) {
                    TestAccounts.makeReadable(getPrefs(), PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA, main);
                }

                if (change == 0) {
                    data.setPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_LIVE);
                } else if (change == 1) {
                    data.setPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_STREAM_TYPE);
                } else if (change == 4) {
                    data.setPlayerButtonDisabled(PlayerTweaksData.PLAYER_BUTTON_LIKE);
                } else {
                    List<Long> order = orders.get(change - 2);
                    data.setPlayerButtonsOrder(players[change - 2], Arrays.asList(order.get(1), order.get(0)));
                    Collections.swap(order, 0, 1);
                }

                if (way != 3) {
                    ShadowLooper.shadowMainLooper().idle();
                }

                if (way != 0) {
                    TestAccounts.makeReadable(getPrefs(), PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA, main);
                }

                if (way == 1) {
                    data.persistNow();
                } else if (way == 2) {
                    ShadowLooper.shadowMainLooper().idleFor(Duration.ofSeconds(11));
                } else if (way == 3) {
                    // Before its save has run
                    data.onProfileDataSynced(Collections.singleton(PlayerTweaksData.PLAYER_BUTTONS2_DATA));
                } else if (way == 4) {
                    getPrefs().onAccountChanged(null);
                }

                ShadowLooper.shadowMainLooper().idle();

                // Another account doesn't get it
                getPrefs().onAccountChanged(FIRST_ACCOUNT);
                assertFalse(name, getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_LIVE));
                assertFalse(name, getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_STREAM_TYPE));
                getPrefs().onAccountChanged(null);
                PlayerTweaksData.resetInstanceForTesting();

                assertEquals(name, change == 0, getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_LIVE));
                assertEquals(name, change == 1, getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_STREAM_TYPE));
                assertEquals(name, change != 4, getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_LIKE));
                assertEquals(name, orders.get(0), getData().getPlayerButtonsOrder(players[0]));
                assertEquals(name, orders.get(1), getData().getPlayerButtonsOrder(players[1]));
                assertTrue(name, getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_PIP));
                assertTrue(name, getData().isSonyFrameDropFixEnabled());
            }
        }
    }

    /**
     * Saved: a layout synced afterwards isn't replaced with it
     */
    @Test
    public void savedChangeIsNotKeptOverALaterSync() {
        getData().setPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_LIVE);
        ShadowLooper.shadowMainLooper().idle();
        getPrefs().setProfileData(PlayerTweaksData.LIVE_BUTTON_DATA, "false");
        getData().onProfileDataSynced(Collections.singleton(PlayerTweaksData.LIVE_BUTTON_DATA));
        assertFalse(getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_LIVE));
    }

    /**
     * A new user that turns it off: the defaults had it, so it was never turned on, but it's marked as added all the same
     */
    @Test
    public void turnedOffByANewUserStaysOff() {
        getData().setPlayerButtonDisabled(PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS);
        restart();

        assertFalse(getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS));
    }

    @Test
    public void eachAccountTurnsItOnOnce() {
        AppPrefs prefs = getPrefs();

        prefs.onAccountChanged(FIRST_ACCOUNT);
        saveButtons(OLD_BUTTONS);
        getData().setPlayerButtonDisabled(PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS);
        ShadowLooper.shadowMainLooper().idle(); // saved before the account changes

        prefs.onAccountChanged(SECOND_ACCOUNT);
        saveButtons(OLD_BUTTONS);

        // Turned on for this one too, though the other one turned it off
        assertTrue(getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS));

        prefs.onAccountChanged(FIRST_ACCOUNT);

        assertFalse(getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS));
    }

    /**
     * Copying another account's settings copies whether it was turned on already: turned off there, it stays off, though this
     * account's settings are from a version before the button
     */
    @Test
    public void copiedSettingsKeepItOff() {
        AppPrefs prefs = getPrefs();

        prefs.onAccountChanged(FIRST_ACCOUNT);
        getData().setPlayerButtonDisabled(PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS);
        ShadowLooper.shadowMainLooper().idle(); // saved before the account changes

        prefs.onAccountChanged(SECOND_ACCOUNT);
        saveButtons(OLD_BUTTONS);
        prefs.setProfileData(PlayerTweaksData.PLAYER_BUTTONS_ADDED_DATA, "");
        prefs.copyProfileData(FIRST_ACCOUNT);

        assertFalse(getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS));
    }

    @Test
    public void videoLinksOnForANewUser() {
        assertTrue(getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_VIDEO_LINKS));
        // Only the defaults: nothing to save
        assertTrue(TextUtils.isEmpty(getPrefs().getProfileData(PlayerTweaksData.PLAYER_BUTTONS2_DATA)));
    }

    /**
     * Saved by the version of the Timestamps button, which was turned off: Video links is on, Timestamps stays off
     */
    @Test
    public void videoLinksOnForTheButtonsOfTheTimestampsVersion() {
        saveTimestampsVersionButtons(OLD_BUTTONS);

        PlayerTweaksData data = getData();

        assertTrue(data.isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_VIDEO_LINKS));
        assertFalse(data.isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS));
        assertEquals(OLD_BUTTONS, savedButtons());
    }

    @Test
    public void videoLinksTurnedOffStaysOff() {
        saveTimestampsVersionButtons(OLD_BUTTONS | PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS);
        getData().setPlayerButtonDisabled(PlayerTweaksData.PLAYER_BUTTON_VIDEO_LINKS);
        restart();

        PlayerTweaksData data = getData();

        assertFalse(data.isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_VIDEO_LINKS));
        // The first field is kept as it was
        assertTrue(data.isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS));
        assertEquals(OLD_BUTTONS | PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS, savedButtons());
        assertEquals("0", getPrefs().getProfileData(PlayerTweaksData.PLAYER_BUTTONS2_DATA));
    }

    /**
     * The clocks button isn't on by default (turned on in Time options or the player buttons), and is saved in the second field
     */
    @Test
    public void clocksButtonOffByDefaultAndSavedInTheSecondField() {
        assertFalse(getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_CLOCKS));

        getData().setPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_CLOCKS);
        restart();

        PlayerTweaksData data = getData();

        assertTrue(data.isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_CLOCKS));
        assertTrue(data.isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_VIDEO_LINKS));
        assertEquals(String.valueOf((PlayerTweaksData.PLAYER_BUTTON_CLOCKS | PlayerTweaksData.PLAYER_BUTTON_VIDEO_LINKS) >>> 32),
                getPrefs().getProfileData(PlayerTweaksData.PLAYER_BUTTONS2_DATA));
    }

    /**
     * Upstream's new buttons take the next bit, as this fork's do: the stream type's was the live indicator's, one turned on with the other
     */
    @Test
    public void eachButtonHasItsOwnBit() throws Exception {
        long bits = 0;

        for (java.lang.reflect.Field field : PlayerTweaksData.class.getFields()) {
            if (!field.getName().startsWith("PLAYER_BUTTON_") || field.getName().equals("PLAYER_BUTTON_DEFAULT")) {
                continue;
            }

            long bit = field.getLong(null);
            assertEquals(field.getName(), 0, bits & bit);
            bits |= bit;
        }

        assertEquals(PlayerTweaksData.PLAYER_BUTTON_STREAM_TYPE, bits & PlayerTweaksData.PLAYER_BUTTON_STREAM_TYPE);
    }

    /**
     * The stream type button (SABR or DASH, #244) isn't on by default, and is saved in the second field
     */
    @Test
    public void streamTypeButtonOffByDefaultAndSavedInTheSecondField() {
        assertFalse(getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_STREAM_TYPE));

        getData().setPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_STREAM_TYPE);
        restart();

        PlayerTweaksData data = getData();

        assertTrue(data.isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_STREAM_TYPE));
        assertEquals(String.valueOf((PlayerTweaksData.PLAYER_BUTTON_STREAM_TYPE | PlayerTweaksData.PLAYER_BUTTON_VIDEO_LINKS) >>> 32),
                getPrefs().getProfileData(PlayerTweaksData.PLAYER_BUTTONS2_DATA));
    }

    /**
     * The Hype button (#279) follows the web sign-in it needs until it's turned on or off against it. Nothing is saved for it.
     */
    @Test
    public void hypeButtonFollowsTheWebSignIn() {
        assertFalse(isHypeEnabled(false));
        assertTrue(isHypeEnabled(true));
        assertFalse(isHypeEnabled(false));
        assertTrue(TextUtils.isEmpty(getPrefs().getProfileData(PlayerTweaksData.PLAYER_BUTTONS2_DATA)));
    }

    @Test
    public void hypeButtonTurnedOffWithTheWebSignInStaysOff() {
        isHypeEnabled(true);
        getData().setPlayerButtonDisabled(PlayerTweaksData.PLAYER_BUTTON_HYPE);
        restart();

        assertFalse(isHypeEnabled(true));
        assertFalse(isHypeEnabled(false));
        assertTrue(getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_VIDEO_LINKS));
    }

    @Test
    public void hypeButtonTurnedOnWithoutTheWebSignInStaysOn() {
        isHypeEnabled(false);
        getData().setPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_HYPE);
        restart();

        assertTrue(isHypeEnabled(false));
        assertTrue(isHypeEnabled(true));
    }

    /**
     * Turned off and on again: the same as never touched
     */
    @Test
    public void hypeButtonBackToItsDefaultFollowsTheWebSignIn() {
        isHypeEnabled(true);
        getData().setPlayerButtonDisabled(PlayerTweaksData.PLAYER_BUTTON_HYPE);
        getData().setPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_HYPE);
        restart();

        assertTrue(isHypeEnabled(true));
        assertFalse(isHypeEnabled(false));
    }

    /**
     * Child mode turns every button off, then a few on: not this one, web sign-in or not. The defaults are back after it.
     */
    @Test
    public void hypeButtonOffInTheChildMode() {
        GeneralData general = GeneralData.instance(RuntimeEnvironment.getApplication());
        isHypeEnabled(true);

        try {
            general.setChildModeEnabled(true);
            getData().setPlayerButtonDisabled(Long.MAX_VALUE);

            assertFalse(isHypeEnabled(true));

            general.setChildModeEnabled(false);
            getData().setPlayerButtonDisabled(Long.MAX_VALUE);
            getData().setPlayerButtonsDefault();

            assertTrue(isHypeEnabled(true));
            assertFalse(isHypeEnabled(false));
            assertTrue(getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_DEFAULT));
        } finally {
            general.setChildModeEnabled(false);
        }
    }

    /**
     * A button of one field turned off keeps the buttons of the other
     */
    @Test
    public void fieldsApart() {
        PlayerTweaksData data = getData();

        data.setPlayerButtonDisabled(PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS);

        assertTrue(data.isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_VIDEO_LINKS));

        data.setPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS);
        data.setPlayerButtonDisabled(PlayerTweaksData.PLAYER_BUTTON_VIDEO_LINKS);

        assertTrue(data.isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS));
        assertFalse(data.isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS | PlayerTweaksData.PLAYER_BUTTON_VIDEO_LINKS));
    }

    /**
     * All of them off (as Child mode does), then the defaults back
     */
    @Test
    public void allOffAndTheDefaultsBack() {
        PlayerTweaksData data = getData();

        data.setPlayerButtonDisabled(Long.MAX_VALUE);

        assertFalse(data.isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_VIDEO_LINKS));
        assertFalse(data.isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_SEARCH));

        data.setPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_DEFAULT);

        assertTrue(data.isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_DEFAULT));
    }

    /**
     * The first field's marks stay an int: a version before the second field reads them. Video links isn't marked: the second field
     * came with it, so it's never turned on again.
     */
    @Test
    public void addedMarksOfEachField() {
        saveButtons(OLD_BUTTONS);
        getData();

        assertEquals(String.valueOf(PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS), getPrefs().getProfileData(PlayerTweaksData.PLAYER_BUTTONS_ADDED_DATA));
        assertTrue(TextUtils.isEmpty(getPrefs().getProfileData(PlayerTweaksData.PLAYER_BUTTONS2_ADDED_DATA)));
    }

    /**
     * The storage sync wrote the second field (see SyncedSettings): read again
     */
    @Test
    public void secondFieldSynced() {
        PlayerTweaksData data = getData();

        getPrefs().setProfileData(PlayerTweaksData.PLAYER_BUTTONS2_DATA, "0");
        getPrefs().onProfileDataSynced(Collections.singleton(PlayerTweaksData.PLAYER_BUTTONS2_DATA));
        ShadowLooper.shadowMainLooper().idle();

        assertFalse(data.isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_VIDEO_LINKS));
    }

    /**
     * Live indicator as a button: off, a label as before, for a new user and for the buttons saved before it came (not turned on as
     * the new default buttons are)
     */
    @Test
    public void theLiveIndicatorIsntAButtonByDefault() {
        assertEquals(0, PlayerTweaksData.PLAYER_BUTTON_DEFAULT & PlayerTweaksData.PLAYER_BUTTON_LIVE);
        assertFalse(getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_LIVE));

        saveButtons(OLD_BUTTONS);

        assertFalse(getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_LIVE));
    }

    /**
     * Saved apart: both fields of the buttons, which upstream shares, as they were
     */
    @Test
    public void theLiveIndicatorAsAButtonIsKept() {
        getData().setPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_LIVE);
        restart();

        assertTrue(getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_LIVE));
        assertEquals((int) (PlayerTweaksData.PLAYER_BUTTON_DEFAULT >>> 32),
                Helpers.parseInt(getPrefs().getProfileData(PlayerTweaksData.PLAYER_BUTTONS2_DATA), -1));
        assertEquals((int) PlayerTweaksData.PLAYER_BUTTON_DEFAULT, savedButtons());

        getData().setPlayerButtonDisabled(PlayerTweaksData.PLAYER_BUTTON_LIVE);
        restart();

        assertFalse(getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_LIVE));
    }

    /**
     * Upstream's stream type (8 of the second field) is the stream type here
     */
    @Test
    public void upstreamsStreamTypeIsTheStreamType() {
        assertEquals(1L << 35, PlayerTweaksData.PLAYER_BUTTON_STREAM_TYPE);
        saveButtons(OLD_BUTTONS);
        getPrefs().setProfileData(PlayerTweaksData.PLAYER_BUTTONS2_DATA, "8");
        getPrefs().setProfileData(PlayerTweaksData.KEEP_AUDIO_ALIVE_DATA, "false"); // upstream's too
        getPrefs().setProfileData(PlayerTweaksData.SHORTS_POSITION_DATA, ""); // nothing saved by this app
        getPrefs().setProfileData(PlayerTweaksData.LIVE_BUTTON_DATA, "");
        restart();

        assertButtons(false, true);

        // Synced later too
        getData().setPlayerButtonDisabled(PlayerTweaksData.PLAYER_BUTTON_STREAM_TYPE);
        getData().setPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_LIVE);
        ShadowLooper.shadowMainLooper().idle();
        getPrefs().setProfileData(PlayerTweaksData.PLAYER_BUTTONS2_DATA, "8");
        getPrefs().onProfileDataSynced(Collections.singleton(PlayerTweaksData.PLAYER_BUTTONS2_DATA));
        ShadowLooper.shadowMainLooper().idle();

        assertButtons(true, true);
        restart();
        assertButtons(true, true);
    }

    /**
     * Upstream's Hype, 16 there as the stream type once was here, is Hype
     */
    @Test
    public void upstreamsHypeIsntTheStreamType() {
        assertEquals(1L << 36, PlayerTweaksData.PLAYER_BUTTON_HYPE);
        saveButtons(OLD_BUTTONS);
        getPrefs().setProfileData(PlayerTweaksData.PLAYER_BUTTONS2_DATA, "16");
        getPrefs().setProfileData(PlayerTweaksData.KEEP_AUDIO_ALIVE_DATA, "false");
        getPrefs().setProfileData(PlayerTweaksData.SHORTS_POSITION_DATA, "");
        getPrefs().setProfileData(PlayerTweaksData.LIVE_BUTTON_DATA, "");
        restart();

        assertButtons(false, false);
        assertTrue(getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_HYPE));
    }

    /**
     * Saved by this app with the live indicator as 8 and the stream type as 16: each is kept, once, and its place in the order
     */
    @Test
    public void theButtonsOfBeforeAreMoved() {
        for (int old = 0; old < 4; old++) {
            boolean isLive = (old & 1) != 0;
            boolean isStreamType = (old & 2) != 0;
            clearSaved();
            saveButtons(OLD_BUTTONS);
            List<Long> order = new ArrayList<>(PlayerButtons.getButtons(PlayerButtons.PLAYER_MODERN));
            order.remove(PlayerTweaksData.PLAYER_BUTTON_STREAM_TYPE);
            order.add(0, 1L << 36);
            getPrefs().setProfileData(PlayerTweaksData.PLAYER_BUTTONS_ORDER_DATA, Helpers.mergeData(" ", Helpers.mergeList(order)));
            getPrefs().setProfileData(PlayerTweaksData.PLAYER_BUTTONS2_DATA, String.valueOf(1 | old << 3));
            getPrefs().setProfileData(PlayerTweaksData.SHORTS_POSITION_DATA, "false");
            getPrefs().setProfileData(PlayerTweaksData.LIVE_BUTTON_DATA, "");
            PlayerTweaksData.resetInstanceForTesting();

            assertButtons(isLive, isStreamType);
            assertEquals(String.valueOf(isStreamType ? 9 : 1), getPrefs().getProfileData(PlayerTweaksData.PLAYER_BUTTONS2_DATA));
            assertEquals(String.valueOf(isLive), getPrefs().getProfileData(PlayerTweaksData.LIVE_BUTTON_DATA));
            assertEquals(PlayerTweaksData.PLAYER_BUTTON_STREAM_TYPE, (long) getData().getPlayerButtonsOrder(PlayerButtons.PLAYER_MODERN).get(0));

            restart();
            assertButtons(isLive, isStreamType);
        }
    }

    /**
     * The app ended while they were moved: after what they become was saved, after each file since, or before that was cleared. Finished
     * at the next start, not moved again.
     */
    @Test
    public void theButtonsMovedInPartAreFinished() {
        for (int old = 0; old < 4; old++) {
            for (int written = 0; written < 4; written++) {
                boolean isLive = (old & 1) != 0;
                boolean isStreamType = (old & 2) != 0;
                int moved = isStreamType ? 9 : 1;
                clearSaved();
                saveButtons(OLD_BUTTONS);
                List<Long> order = new ArrayList<>(PlayerButtons.getButtons(PlayerButtons.PLAYER_MODERN));
                order.remove(PlayerTweaksData.PLAYER_BUTTON_STREAM_TYPE);
                order.add(0, written >= 3 ? PlayerTweaksData.PLAYER_BUTTON_STREAM_TYPE : 1L << 36);
                getPrefs().setProfileData(PlayerTweaksData.PLAYER_BUTTONS_ORDER_DATA, Helpers.mergeData(" ", Helpers.mergeList(order)));
                getPrefs().setProfileData(PlayerTweaksData.PLAYER_BUTTONS2_DATA, String.valueOf(written >= 2 ? moved : 1 | old << 3));
                getPrefs().setProfileData(PlayerTweaksData.SHORTS_POSITION_DATA, "false");
                getPrefs().setProfileData(PlayerTweaksData.LIVE_BUTTON_DATA, written >= 1 ? Helpers.mergeData(isLive, moved) : "");

                // The 2nd: finished
                for (int start = 0; start < 2; start++) {
                    PlayerTweaksData.resetInstanceForTesting();

                    assertButtons(isLive, isStreamType);
                    assertEquals(String.valueOf(moved), getPrefs().getProfileData(PlayerTweaksData.PLAYER_BUTTONS2_DATA));
                    assertEquals(String.valueOf(isLive), getPrefs().getProfileData(PlayerTweaksData.LIVE_BUTTON_DATA));
                    assertEquals(PlayerTweaksData.PLAYER_BUTTON_STREAM_TYPE,
                            (long) getData().getPlayerButtonsOrder(PlayerButtons.PLAYER_MODERN).get(0));
                }
            }
        }
    }

    /**
     * Moved already, but that couldn't be read (e.g. too many files open): not moved again, Hype isn't taken for the stream type
     */
    @Test
    public void unreadableMovedButtonsAreNotMovedAgain() {
        for (long button : new long[] {PlayerTweaksData.PLAYER_BUTTON_STREAM_TYPE, PlayerTweaksData.PLAYER_BUTTON_HYPE}) {
            clearSaved();
            saveButtons(OLD_BUTTONS);
            getData().setPlayerButtonEnabled(button);
            restart();
            String buttons = getPrefs().getProfileData(PlayerTweaksData.PLAYER_BUTTONS2_DATA);

            TestAccounts.makeUnreadable(getPrefs(), PlayerTweaksData.LIVE_BUTTON_DATA);
            PlayerTweaksData.resetInstanceForTesting();
            getData();
            TestAccounts.makeReadable(getPrefs(), PlayerTweaksData.LIVE_BUTTON_DATA, "false");
            PlayerTweaksData.resetInstanceForTesting();

            assertEquals(buttons, getPrefs().getProfileData(PlayerTweaksData.PLAYER_BUTTONS2_DATA));
            assertTrue(getData().isPlayerButtonEnabled(button));
        }
    }

    /**
     * The old buttons couldn't be read: moved once they can be, the defaults aren't in their place
     */
    @Test
    public void unreadableOldButtonsAreMovedLater() {
        saveButtons(OLD_BUTTONS);
        getData();
        restart();
        getPrefs().setProfileData(PlayerTweaksData.SHORTS_POSITION_DATA, "false");
        getPrefs().setProfileData(PlayerTweaksData.LIVE_BUTTON_DATA, "");
        TestAccounts.makeUnreadable(getPrefs(), PlayerTweaksData.PLAYER_BUTTONS2_DATA);
        PlayerTweaksData.resetInstanceForTesting();
        getData();
        assertTrue(TextUtils.isEmpty(getPrefs().getProfileData(PlayerTweaksData.LIVE_BUTTON_DATA)));

        TestAccounts.makeReadable(getPrefs(), PlayerTweaksData.PLAYER_BUTTONS2_DATA, String.valueOf(1 | 3 << 3));
        PlayerTweaksData.resetInstanceForTesting();
        assertButtons(true, true);
    }

    /**
     * Any setting saved meanwhile doesn't mark them as moved
     */
    @Test
    public void aSaveBeforeTheMoveKeepsItPutOff() {
        for (String key : new String[] {PlayerTweaksData.PLAYER_BUTTONS2_DATA, PlayerTweaksData.PLAYER_BUTTONS_ORDER_DATA,
                PlayerTweaksData.LIVE_BUTTON_DATA, PlayerTweaksData.SHORTS_POSITION_DATA}) {
            clearSaved();
            saveOldLiveAndStreamType();
            String data = getPrefs().getProfileData(key);

            TestAccounts.makeUnreadable(getPrefs(), key);
            PlayerTweaksData.resetInstanceForTesting();
            getData().setLongSpeedListEnabled(!getData().isLongSpeedListEnabled());
            restart();
            TestAccounts.makeReadable(getPrefs(), key, data);
            PlayerTweaksData.resetInstanceForTesting();

            assertButtons(true, true);
        }
    }

    /**
     * Moved already: the defaults aren't saved over the ones that couldn't be read, nor over the others
     */
    @Test
    public void unreadableButtonsAreKept() {
        for (String key : new String[] {PlayerTweaksData.PLAYER_BUTTONS2_DATA, PlayerTweaksData.PLAYER_BUTTONS_ORDER_DATA}) {
            clearSaved();
            getData().setPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_LIVE);
            getData().setPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_STREAM_TYPE);
            List<Long> order = new ArrayList<>(getData().getPlayerButtonsOrder(PlayerButtons.PLAYER_MODERN));
            Collections.reverse(order);
            getData().setPlayerButtonsOrder(PlayerButtons.PLAYER_MODERN, order);
            restart();
            String data = getPrefs().getProfileData(key);

            TestAccounts.makeUnreadable(getPrefs(), key);
            PlayerTweaksData.resetInstanceForTesting();
            getData().setLongSpeedListEnabled(!getData().isLongSpeedListEnabled());
            restart();
            TestAccounts.assertNotSaved(getPrefs(), key);
            TestAccounts.makeReadable(getPrefs(), key, data);
            PlayerTweaksData.resetInstanceForTesting();

            assertButtons(true, true);
            assertEquals(order, getData().getPlayerButtonsOrder(PlayerButtons.PLAYER_MODERN));
        }
    }

    /**
     * No save, no other account, no restart: the buttons and their order are there at their next use
     */
    @Test
    public void unreadableButtonsAreUsedOnceReadable() {
        getData().setPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_LIVE);
        getData().setPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_STREAM_TYPE);
        List<Long> order = new ArrayList<>(getData().getPlayerButtonsOrder(PlayerButtons.PLAYER_MODERN));
        Collections.reverse(order);
        getData().setPlayerButtonsOrder(PlayerButtons.PLAYER_MODERN, order);
        restart();

        for (String key : new String[] {PlayerTweaksData.PLAYER_BUTTONS2_DATA, PlayerTweaksData.LIVE_BUTTON_DATA,
                PlayerTweaksData.PLAYER_BUTTONS_ORDER_DATA}) {
            for (boolean isOrderFirst : new boolean[] {false, true}) {
                String data = getPrefs().getProfileData(key);
                TestAccounts.makeUnreadable(getPrefs(), key);
                PlayerTweaksData.resetInstanceForTesting();
                getData();
                TestAccounts.makeReadable(getPrefs(), key, data);

                if (isOrderFirst) {
                    assertEquals(order, getData().getPlayerButtonsOrder(PlayerButtons.PLAYER_MODERN));
                }

                assertButtons(true, true);
                assertEquals(order, getData().getPlayerButtonsOrder(PlayerButtons.PLAYER_MODERN));
            }
        }
    }

    /**
     * Read again before a button is changed, so the change is kept too
     */
    @Test
    public void aButtonChangedBeforeTheMoveIsKept() {
        saveOldLiveAndStreamType();
        TestAccounts.makeUnreadable(getPrefs(), PlayerTweaksData.PLAYER_BUTTONS2_DATA);
        PlayerTweaksData.resetInstanceForTesting();
        getData();
        TestAccounts.makeReadable(getPrefs(), PlayerTweaksData.PLAYER_BUTTONS2_DATA, String.valueOf(1 | 3 << 3));

        getData().setPlayerButtonDisabled(PlayerTweaksData.PLAYER_BUTTON_STREAM_TYPE);

        assertButtons(true, false);
        restart();
        assertButtons(true, false);
    }

    /**
     * Changed while they still can't be read: kept over the ones read later, and saved with the next change of any player tweak
     */
    @Test
    public void changesWhileUnreadableAreSavedLater() {
        for (boolean isOld : new boolean[] {false, true}) {
            clearSaved();

            if (isOld) {
                saveOldLiveAndStreamType();
            } else {
                getData().setPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_LIVE);
                getData().setPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_STREAM_TYPE);
                restart();
            }

            String data = getPrefs().getProfileData(PlayerTweaksData.PLAYER_BUTTONS2_DATA);
            TestAccounts.makeUnreadable(getPrefs(), PlayerTweaksData.PLAYER_BUTTONS2_DATA);
            PlayerTweaksData.resetInstanceForTesting();
            List<Long> order = new ArrayList<>(getData().getPlayerButtonsOrder(PlayerButtons.PLAYER_MODERN));
            Collections.reverse(order);

            getData().setPlayerButtonDisabled(PlayerTweaksData.PLAYER_BUTTON_LIVE);
            getData().setPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_CLOCKS);
            getData().setPlayerButtonsOrder(PlayerButtons.PLAYER_MODERN, order);
            ShadowLooper.shadowMainLooper().idle();
            assertFalse(getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_LIVE));
            TestAccounts.assertNotSaved(getPrefs(), PlayerTweaksData.PLAYER_BUTTONS2_DATA);

            TestAccounts.makeReadable(getPrefs(), PlayerTweaksData.PLAYER_BUTTONS2_DATA, data);
            getData().setLongSpeedListEnabled(!getData().isLongSpeedListEnabled());
            restart();

            assertButtons(false, true);
            assertTrue(getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_CLOCKS));
            assertEquals(order, getData().getPlayerButtonsOrder(PlayerButtons.PLAYER_MODERN));
        }
    }

    /**
     * The order alone couldn't be read, and can be before the save posted by the change: the Live button read again then doesn't undo it
     */
    @Test
    public void theOrderReadableBeforeTheSaveKeepsTheLiveButton() {
        getData().setPlayerButtonsOrder(PlayerButtons.PLAYER_MODERN, reversedOrder());
        restart();
        List<Long> saved = getData().getPlayerButtonsOrder(PlayerButtons.PLAYER_MODERN);
        String data = getPrefs().getProfileData(PlayerTweaksData.PLAYER_BUTTONS_ORDER_DATA);
        assertButtons(false, false);
        TestAccounts.makeUnreadable(getPrefs(), PlayerTweaksData.PLAYER_BUTTONS_ORDER_DATA);
        PlayerTweaksData.resetInstanceForTesting();

        getData().setPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_LIVE);
        TestAccounts.makeReadable(getPrefs(), PlayerTweaksData.PLAYER_BUTTONS_ORDER_DATA, data);
        ShadowLooper.shadowMainLooper().idle();

        assertButtons(true, false);
        assertEquals("true", getPrefs().getProfileData(PlayerTweaksData.LIVE_BUTTON_DATA));
        restart();
        assertButtons(true, false);
        assertEquals(saved, getData().getPlayerButtonsOrder(PlayerButtons.PLAYER_MODERN));
    }

    /**
     * The storage sync reads the same account's settings again, with the order readable by then or not yet. A button of the first field,
     * saved already, is the synced one's.
     */
    @Test
    public void aSyncKeepsTheChangesWhileUnreadable() {
        for (boolean isReadableBefore : new boolean[] {true, false}) {
            clearSaved();
            getData().setPlayerButtonsOrder(PlayerButtons.PLAYER_MODERN, reversedOrder());
            restart();
            List<Long> saved = getData().getPlayerButtonsOrder(PlayerButtons.PLAYER_MODERN);
            String order = getPrefs().getProfileData(PlayerTweaksData.PLAYER_BUTTONS_ORDER_DATA);
            String settings = getPrefs().getProfileData(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA);
            TestAccounts.makeUnreadable(getPrefs(), PlayerTweaksData.PLAYER_BUTTONS_ORDER_DATA);
            PlayerTweaksData.resetInstanceForTesting();
            getData().setPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_LIVE);
            getData().setPlayerButtonDisabled(PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS);
            ShadowLooper.shadowMainLooper().idle(); // its save has run

            if (isReadableBefore) {
                TestAccounts.makeReadable(getPrefs(), PlayerTweaksData.PLAYER_BUTTONS_ORDER_DATA, order);
            }

            getData().persistPendingData();
            assertEquals(isReadableBefore, "true".equals(getPrefs().getProfileData(PlayerTweaksData.LIVE_BUTTON_DATA)));
            getPrefs().setProfileData(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA, settings);
            getData().onProfileDataSynced(Collections.singleton(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA));
            assertButtons(true, false);
            assertTrue(getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS));

            if (!isReadableBefore) {
                TestAccounts.makeReadable(getPrefs(), PlayerTweaksData.PLAYER_BUTTONS_ORDER_DATA, order);
                getData().persistPendingData();
            }

            restart();
            assertButtons(true, false);
            assertEquals(saved, getData().getPlayerButtonsOrder(PlayerButtons.PLAYER_MODERN));
        }
    }

    /**
     * Told again, as when another account is removed: the changes stay. Another one selected: they're neither its own nor kept.
     */
    @Test
    public void onlyTheSameAccountKeepsTheChangesWhileUnreadable() {
        String othersKey = TestAccounts.FIRST.getProfileName() + "_" + PlayerTweaksData.LIVE_BUTTON_DATA;

        try {
            for (boolean isSame : new boolean[] {true, false}) {
                getPrefs().onAccountChanged(null);
                clearSaved();
                getData().setPlayerButtonsOrder(PlayerButtons.PLAYER_MODERN, reversedOrder());
                restart();
                List<Long> saved = getData().getPlayerButtonsOrder(PlayerButtons.PLAYER_MODERN);
                String order = getPrefs().getProfileData(PlayerTweaksData.PLAYER_BUTTONS_ORDER_DATA);
                getPrefs().setData(othersKey, "false");
                TestAccounts.makeUnreadable(getPrefs(), PlayerTweaksData.PLAYER_BUTTONS_ORDER_DATA);
                PlayerTweaksData.resetInstanceForTesting();
                getData().setPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_LIVE);
                ShadowLooper.shadowMainLooper().idle(); // its save has run

                getPrefs().onAccountChanged(isSame ? null : TestAccounts.FIRST);
                assertButtons(isSame, false);

                TestAccounts.makeReadable(getPrefs(), PlayerTweaksData.PLAYER_BUTTONS_ORDER_DATA, order);
                getPrefs().persistPendingData();
                assertEquals("false", getPrefs().getData(othersKey));
                getPrefs().onAccountChanged(null);
                restart();

                assertButtons(isSame, false);
                assertEquals(saved, getData().getPlayerButtonsOrder(PlayerButtons.PLAYER_MODERN));
            }
        } finally {
            getPrefs().onAccountChanged(null);
            TestAccounts.clearProfiles(getPrefs());
        }
    }

    /**
     * Not saved to another account
     */
    @Test
    public void changesWhileUnreadableStayTheAccounts() {
        getData().setPlayerButtonsOrder(PlayerButtons.PLAYER_MODERN, reversedOrder());
        getData().setPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_STREAM_TYPE);
        restart();
        List<Long> saved = getData().getPlayerButtonsOrder(PlayerButtons.PLAYER_MODERN);
        String buttons = getPrefs().getProfileData(PlayerTweaksData.PLAYER_BUTTONS2_DATA);
        String order = getPrefs().getProfileData(PlayerTweaksData.PLAYER_BUTTONS_ORDER_DATA);
        TestAccounts.makeUnreadable(getPrefs(), PlayerTweaksData.PLAYER_BUTTONS2_DATA);
        TestAccounts.makeUnreadable(getPrefs(), PlayerTweaksData.PLAYER_BUTTONS_ORDER_DATA);
        PlayerTweaksData.resetInstanceForTesting();
        getData().setPlayerButtonDisabled(PlayerTweaksData.PLAYER_BUTTON_STREAM_TYPE);
        List<Long> two = new ArrayList<>(getData().getPlayerButtonsOrder(PlayerButtons.PLAYER_MODERN).subList(0, 2));
        Collections.reverse(two);
        getData().setPlayerButtonsOrder(PlayerButtons.PLAYER_MODERN, two);

        // As another account's
        getData().onProfileChanged();
        TestAccounts.makeReadable(getPrefs(), PlayerTweaksData.PLAYER_BUTTONS2_DATA, buttons);
        TestAccounts.makeReadable(getPrefs(), PlayerTweaksData.PLAYER_BUTTONS_ORDER_DATA, order);
        getData().setLongSpeedListEnabled(!getData().isLongSpeedListEnabled());
        restart();

        assertButtons(false, true);
        assertEquals(saved, getData().getPlayerButtonsOrder(PlayerButtons.PLAYER_MODERN));
    }

    private static List<Long> reversedOrder() {
        List<Long> order = new ArrayList<>(getData().getPlayerButtonsOrder(PlayerButtons.PLAYER_MODERN));
        Collections.reverse(order);
        return order;
    }

    /**
     * Only the buttons' files are saved, from the start or finished: the other settings may not have been read, they'd be the defaults
     */
    @Test
    public void theMoveDoesntSaveTheOtherSettings() {
        for (String live : new String[] {"", Helpers.mergeData(true, 9)}) {
            clearSaved();
            saveOldLiveAndStreamType();
            getPrefs().setProfileData(PlayerTweaksData.LIVE_BUTTON_DATA, live);
            String settings = getPrefs().getProfileData(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA);
            PlayerTweaksData.resetInstanceForTesting();

            assertButtons(true, true);
            assertEquals("true", getPrefs().getProfileData(PlayerTweaksData.LIVE_BUTTON_DATA));
            assertEquals(settings, getPrefs().getProfileData(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA));
        }
    }

    /**
     * Both on, as this app saved them before they were moved
     */
    private static void saveOldLiveAndStreamType() {
        saveButtons(OLD_BUTTONS);
        getPrefs().setProfileData(PlayerTweaksData.PLAYER_BUTTONS_ADDED_DATA, String.valueOf(PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS));
        getPrefs().setProfileData(PlayerTweaksData.PLAYER_BUTTONS2_DATA, String.valueOf(1 | 3 << 3));
        getPrefs().setProfileData(PlayerTweaksData.PLAYER_BUTTONS_ORDER_DATA, Helpers.mergeData(" ", " "));
        getPrefs().setProfileData(PlayerTweaksData.SHORTS_POSITION_DATA, "false");
        getPrefs().setProfileData(PlayerTweaksData.LIVE_BUTTON_DATA, "");
    }

    private static void assertButtons(boolean isLive, boolean isStreamType) {
        assertEquals(isLive, getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_LIVE));
        assertEquals(isStreamType, getData().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_STREAM_TYPE));
    }

    /**
     * The buttons of the current account, as a version before the Timestamps button saved them: not marked as added
     */
    private static void saveButtons(int buttons) {
        String[] values = new String[BUTTONS_INDEX + 1];
        values[BUTTONS_INDEX] = String.valueOf(buttons);
        getPrefs().setProfileData(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA, Helpers.mergeData((Object[]) values));
        getPrefs().setProfileData(PlayerTweaksData.PLAYER_BUTTONS_ADDED_DATA, "");
        getPrefs().setProfileData(PlayerTweaksData.PLAYER_BUTTONS2_DATA, "");
        getPrefs().setProfileData(PlayerTweaksData.PLAYER_BUTTONS2_ADDED_DATA, "");
        restart();
    }

    /**
     * As the version of the Timestamps button saved them, before the second field: Timestamps marked as added
     */
    private static void saveTimestampsVersionButtons(int buttons) {
        String[] values = new String[BUTTONS_INDEX + 1];
        values[BUTTONS_INDEX] = String.valueOf(buttons);
        getPrefs().setProfileData(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA, Helpers.mergeData((Object[]) values));
        getPrefs().setProfileData(PlayerTweaksData.PLAYER_BUTTONS_ADDED_DATA, String.valueOf(PlayerTweaksData.PLAYER_BUTTON_TIMESTAMPS));
        getPrefs().setProfileData(PlayerTweaksData.PLAYER_BUTTONS2_DATA, "");
        getPrefs().setProfileData(PlayerTweaksData.PLAYER_BUTTONS2_ADDED_DATA, "");
        restart();
    }

    private static boolean isHypeEnabled(boolean isWebSignedIn) {
        PlayerTweaksData data = getData();
        data.setWebSignIn(() -> isWebSignedIn);

        return data.isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_HYPE);
    }

    private static int savedButtons() {
        String[] split = Helpers.splitData(getPrefs().getProfileData(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA));
        return Helpers.parseInt(split, BUTTONS_INDEX, -1);
    }

    private static void restart() {
        ShadowLooper.shadowMainLooper().idle();
        PlayerTweaksData.resetInstanceForTesting();
    }

    private static void clearSaved() {
        AppPrefs prefs = getPrefs();
        TestAccounts.clearSaved(prefs, PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA);
        TestAccounts.clearSaved(prefs, PlayerTweaksData.PLAYER_BUTTONS_ADDED_DATA);
        TestAccounts.clearSaved(prefs, PlayerTweaksData.PLAYER_BUTTONS2_DATA);
        TestAccounts.clearSaved(prefs, PlayerTweaksData.PLAYER_BUTTONS2_ADDED_DATA);
        TestAccounts.clearSaved(prefs, PlayerTweaksData.LIVE_BUTTON_DATA);
        TestAccounts.clearSaved(prefs, PlayerTweaksData.KEEP_AUDIO_ALIVE_DATA);
        TestAccounts.clearSaved(prefs, PlayerTweaksData.SHORTS_POSITION_DATA);
        TestAccounts.clearSaved(prefs, PlayerTweaksData.PLAYER_BUTTONS_ORDER_DATA);
        PlayerTweaksData.resetInstanceForTesting();
    }

    private static AppPrefs getPrefs() {
        return AppPrefs.instance(RuntimeEnvironment.getApplication());
    }

    private static PlayerTweaksData getData() {
        return PlayerTweaksData.instance(RuntimeEnvironment.getApplication());
    }
}
