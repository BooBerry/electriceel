package com.liskovsoft.smartyoutubetv2.common.prefs;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.prefs.AppPrefs.ProfileChangeListener;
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
 * A big data file SmartTube shares, there but not to be read at the start (see UnreadGuard): one setting changed doesn't save the
 * defaults over the others
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class UnreadGuardTest {
    private interface Getter {
        Object get();
    }

    private static final class File {
        final String key;
        final ProfileChangeListener data;
        final Runnable change;
        final Runnable changeBack;
        final Getter changed;
        final Runnable setOther;
        final Getter other;

        /**
         * @param change a setting, the first one, from its default
         * @param setOther another one, not to its default
         */
        File(String key, ProfileChangeListener data, Runnable change, Runnable changeBack, Getter changed, Runnable setOther, Getter other) {
            this.key = key;
            this.data = data;
            this.change = change;
            this.changeBack = changeBack;
            this.changed = changed;
            this.setOther = setOther;
            this.other = other;
        }
    }

    private List<File> mFiles;

    @Before
    public void setUp() {
        getPrefs().onAccountChanged(null);
        TestAccounts.clearProfiles(getPrefs());
        mFiles = Arrays.asList(
                new File(PlayerData.VIDEO_PLAYER_DATA, player(), () -> player().setClockEnabled(!player().isClockEnabled()),
                        () -> player().setClockEnabled(!player().isClockEnabled()), () -> player().isClockEnabled(),
                        () -> player().setAfrEnabled(true), () -> player().isAfrEnabled()),
                new File(PlayerTweaksData.VIDEO_PLAYER_TWEAKS_DATA, tweaks(), () -> tweaks().setAmlogicFixEnabled(true),
                        () -> tweaks().setAmlogicFixEnabled(false), () -> tweaks().isAmlogicFixEnabled(),
                        () -> tweaks().setSonyFrameDropFixEnabled(true), () -> tweaks().isSonyFrameDropFixEnabled()),
                new File(MainUIData.MAIN_UI_DATA, ui(), () -> ui().setVideoGridScale(1.35f), () -> ui().setVideoGridScale(1.0f),
                        () -> ui().getVideoGridScale(), () -> ui().setTopButtonEnabled(MainUIData.TOP_BUTTON_CHANGE_LANGUAGE),
                        () -> ui().isTopButtonEnabled(MainUIData.TOP_BUTTON_CHANGE_LANGUAGE)),
                new File(GeneralData.GENERAL_DATA, general(), () -> general().setPageUpDownAction(3),
                        () -> general().setPageUpDownAction(GeneralData.ACTION_UNDEFINED), () -> general().getPageUpDownAction(),
                        () -> general().setSettingsPassword("1234"), () -> general().getSettingsPassword()));

        for (File file : mFiles) {
            file.data.onProfileChanged();
        }
    }

    @After
    public void tearDown() {
        Utils.sHandler.removeCallbacksAndMessages(null);
        getPrefs().onAccountChanged(null);
        TestAccounts.clearProfiles(getPrefs());

        for (File file : mFiles) {
            file.data.onProfileChanged();
        }
    }

    @Test
    public void oneChanged_theOthersStay() {
        for (File file : mFiles) {
            // Read again by: the next save, the account left, a sync, the account picked again, nothing but the time
            for (int way = 0; way < 5; way++) {
                for (boolean isBack : new boolean[] {false, true}) {
                    String name = file.key + " " + way + " " + isBack;
                    TestAccounts.clearSaved(getPrefs(), file.key);
                    file.data.onProfileChanged();
                    Object before = file.changed.get();
                    file.setOther.run();

                    // Saved changed: turned on and off again it's off, as the user left it
                    if (isBack) {
                        file.change.run();
                    }

                    idle();
                    // Some are written another way once read (the subtitles' format)
                    file.data.onProfileChanged();
                    saveNow();
                    String data = getPrefs().getProfileData(file.key);
                    TestAccounts.makeUnreadable(getPrefs(), file.key);
                    file.data.onProfileChanged(); // read as at a start
                    assertEquals(name, before, file.changed.get());

                    file.change.run();
                    Object after = file.changed.get();
                    idle();

                    if (isBack) {
                        file.changeBack.run();
                        after = before;
                        idle();
                    }

                    getPrefs().onAccountChanged(null);
                    assertEquals(name, after, file.changed.get());
                    TestAccounts.assertNotSaved(getPrefs(), file.key);
                    TestAccounts.makeReadable(getPrefs(), file.key, data);

                    if (way == 0) {
                        saveNow();
                    } else if (way == 1) {
                        file.data.persistPendingData();
                    } else if (way == 2) {
                        file.data.onProfileDataSynced(Collections.singleton(file.key));
                    } else if (way == 3) {
                        getPrefs().onAccountChanged(null);
                    } else {
                        ShadowLooper.shadowMainLooper().idleFor(Duration.ofSeconds(11));
                    }

                    for (int i = 0; i < 2; i++) {
                        assertEquals(name, after, file.changed.get());
                        assertOtherSet(name, file);
                        file.data.onProfileChanged(); // saved
                    }

                    assertOnlyOneChanged(name, data, getPrefs().getProfileData(file.key));
                }
            }
        }
    }

    /**
     * Not changed: read once it can be, and nothing's saved
     */
    @Test
    public void noneChanged_readOnceReadable() {
        for (File file : mFiles) {
            file.setOther.run();
            idle();
            String data = getPrefs().getProfileData(file.key);
            TestAccounts.makeUnreadable(getPrefs(), file.key);
            file.data.onProfileChanged();
            ShadowLooper.shadowMainLooper().idleFor(Duration.ofSeconds(25));
            TestAccounts.makeReadable(getPrefs(), file.key, data);
            ShadowLooper.shadowMainLooper().idleFor(Duration.ofSeconds(11));
            assertOtherSet(file.key, file);
            assertEquals(data, getPrefs().getProfileData(file.key));
        }
    }

    /**
     * What's changed isn't another account's
     */
    @Test
    public void anotherAccountPicked_hasItsOwn() {
        for (File file : mFiles) {
            Object before = file.changed.get();
            file.setOther.run();
            idle();
            String data = getPrefs().getProfileData(file.key);
            TestAccounts.makeUnreadable(getPrefs(), file.key);
            file.data.onProfileChanged();
            file.change.run();
            idle();
            getPrefs().onAccountChanged(TestAccounts.FIRST);
            idle();
            assertEquals(file.key, before, file.changed.get());
            TestAccounts.makeReadable(getPrefs(), file.key, data);
            getPrefs().onAccountChanged(null);
            assertOtherSet(file.key, file);
            assertEquals(file.key, before, file.changed.get());
        }
    }

    /**
     * An item added or taken out, the others of its list stay
     */
    @Test
    public void lists_onlyTheItemsChanged() {
        player().setSpeedPerChannelEnabled(true);
        player().setSpeed("first", 1.5f);
        player().setSpeed("second", 2f);
        player().enableSubtitlesPerChannel("first");
        player().setFormat(FormatItem.SUBTITLE_ORIGINAL);
        general().setPlaylistOrder("first", 1);
        general().setPlaylistOrder("second", 2);
        general().addPendingStream(video("first"));
        tweaks().setPlayerButtonDisabled(PlayerTweaksData.PLAYER_BUTTON_LIKE);
        tweaks().setPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_VIDEO_ZOOM);
        ui().setTopButtonDisabled(MainUIData.TOP_BUTTON_SEARCH);
        idle();
        String[] saved = new String[mFiles.size()];

        for (int i = 0; i < saved.length; i++) {
            saved[i] = getPrefs().getProfileData(mFiles.get(i).key);
            TestAccounts.makeUnreadable(getPrefs(), mFiles.get(i).key);
            mFiles.get(i).data.onProfileChanged();
        }

        player().setSpeedPerChannelEnabled(true);
        player().setSpeed("second", 1.25f);
        player().setSpeed("third", 1.75f);
        player().enableSubtitlesPerChannel("second");
        general().setPlaylistOrder("second", 3);
        general().setPlaylistOrder("third", 4);
        general().addPendingStream(video("second"));
        tweaks().setPlayerButtonDisabled(PlayerTweaksData.PLAYER_BUTTON_DISLIKE);
        ui().setTopButtonEnabled(MainUIData.TOP_BUTTON_CHANGE_LANGUAGE);
        idle();
        // Added, then taken out
        player().setSpeed("first", 3f);
        idle();
        player().setSpeed("first", 1f);
        idle();

        for (int i = 0; i < saved.length; i++) {
            TestAccounts.makeReadable(getPrefs(), mFiles.get(i).key, saved[i]);
            mFiles.get(i).data.persistPendingData();
            mFiles.get(i).data.onProfileChanged();
        }

        assertEquals(1f, player().getSpeed("first"), 0);
        assertEquals(1.25f, player().getSpeed("second"), 0);
        assertEquals(1.75f, player().getSpeed("third"), 0);
        assertTrue(player().isSubtitlesPerChannelEnabled("first"));
        // Not changed: the default is written another way once read, which isn't a change
        assertEquals(FormatItem.SUBTITLE_ORIGINAL, player().getFormat(FormatItem.TYPE_SUBTITLE));
        assertTrue(player().isSubtitlesPerChannelEnabled("second"));
        assertEquals(1, general().getPlaylistOrder("first"));
        assertEquals(3, general().getPlaylistOrder("second"));
        assertEquals(4, general().getPlaylistOrder("third"));
        assertTrue(general().containsPendingStream(video("first")));
        assertTrue(general().containsPendingStream(video("second")));
        assertFalse(tweaks().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_LIKE));
        assertFalse(tweaks().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_DISLIKE));
        assertTrue(tweaks().isPlayerButtonEnabled(PlayerTweaksData.PLAYER_BUTTON_VIDEO_ZOOM));
        assertFalse(ui().isTopButtonEnabled(MainUIData.TOP_BUTTON_SEARCH));
        assertTrue(ui().isTopButtonEnabled(MainUIData.TOP_BUTTON_CHANGE_LANGUAGE));
    }

    private static void assertOtherSet(String name, File file) {
        assertEquals(name, GeneralData.GENERAL_DATA.equals(file.key) ? "1234" : (Object) true, file.other.get());
    }

    private static void assertOnlyOneChanged(String name, String before, String after) {
        String[] from = Helpers.splitData(before);
        String[] to = Helpers.splitData(after);
        assertEquals(name, from.length, to.length);
        List<String> changed = new ArrayList<>();

        for (int i = 0; i < from.length; i++) {
            if (!from[i].equals(to[i])) {
                changed.add(i + ": " + from[i] + " -> " + to[i]);
            }
        }

        assertEquals(name + " " + changed, 1, changed.size());
    }

    private static Video video(String id) {
        Video video = new Video();
        video.videoId = id;
        video.title = id;
        return video;
    }

    private static void saveNow() {
        player().persistNow();
        tweaks().persistNow();
        ui().persistNow();
        general().persistNow();
        idle();
    }

    private static void idle() {
        ShadowLooper.shadowMainLooper().idle();
    }

    private static AppPrefs getPrefs() {
        return AppPrefs.instance(RuntimeEnvironment.getApplication());
    }

    private static PlayerData player() {
        return PlayerData.instance(RuntimeEnvironment.getApplication());
    }

    private static PlayerTweaksData tweaks() {
        return PlayerTweaksData.instance(RuntimeEnvironment.getApplication());
    }

    private static MainUIData ui() {
        return MainUIData.instance(RuntimeEnvironment.getApplication());
    }

    private static GeneralData general() {
        return GeneralData.instance(RuntimeEnvironment.getApplication());
    }
}
