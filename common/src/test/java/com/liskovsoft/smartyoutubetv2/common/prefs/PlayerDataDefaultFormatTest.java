package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.Display;

import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.ExoFormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TrackSelectorManager;
import com.liskovsoft.smartyoutubetv2.common.misc.MediaServiceManager;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowBuild;
import org.robolectric.shadows.ShadowDisplayManager;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.lang.reflect.Field;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The default video format is capped at the display's largest mode, and a track picked in the player is the user's even when it looks
 * like a default. The subtitles the error fixer turned off for a video stay off for it (see PlayerData#setSubtitlesOffFor).
 *
 * Each test has a PlayerData and settings of its own, on its own application: the display a default is capped at is read through the
 * settings' context (see DeviceCapabilities#getLargestModeSize), and the shared settings keep the context of the test that made them,
 * whose display isn't this test's. The shared ones are put back after it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PlayerDataDefaultFormatTest {
    /**
     * A box with a default of its own, 4K60 VP9, whatever its decoders (see PlayerData#initDefaultFormats)
     */
    private static final String MODEL_4K = "SHIELD Android TV";
    /**
     * One whose default is 1080p60 AVC
     */
    private static final String MODEL_FHD_AVC = "P1";
    /**
     * Tracks picked in the player: VP9's ("vp9"), with their itag, of the size and frame rate of a default
     */
    private static final FormatItem VP9_2160P60 = videoTrack("315", 3840, 2160);
    private static final FormatItem VP9_1080P60 = videoTrack("303", 1920, 1080);
    /**
     * See PlayerData#SUBTITLES_OFF_PREFS
     */
    private static final String SUBTITLES_OFF_PREFS = "subtitles_off_videos";
    private AppPrefs mSharedPrefs;
    private PlayerData mSharedData;

    @Before
    public void setUp() throws Exception {
        // Made with the shared settings, as it would be without this test
        PlayerTweaksData.instance(getContext());
        mSharedPrefs = (AppPrefs) swapInstance(AppPrefs.class, null);
        mSharedData = (PlayerData) swapInstance(PlayerData.class, null);
        ShadowBuild.setModel(MODEL_4K);
    }

    @After
    public void tearDown() throws Exception {
        PlayerData data = (PlayerData) swapInstance(PlayerData.class, mSharedData);
        AppPrefs prefs = (AppPrefs) swapInstance(AppPrefs.class, mSharedPrefs);

        if (prefs != null) {
            if (data != null) {
                prefs.removeListener(data);
            }

            MediaServiceManager.instance().removeAccountListener(prefs);
        }

        Utils.sHandler.removeCallbacksAndMessages(null);
    }

    /**
     * X1VT1GQG, MN33MSW2: a box with a 1080p-only panel defaulted to 4K60; 22 of its 23 4K starts were slow, both its frame drops and
     * both its stalls were 4K. Its default is capped at the display's largest mode, not the one in use: a 4K TV in a 1080p mode can
     * switch to 4K.
     */
    @Test
    public void theDefaultIsCappedAtTheDisplaysLargestMode() {
        setDisplayModes(mode(1920, 1080), mode(1280, 720));

        assertEquals(FormatItem.VIDEO_FHD_VP9_60, getData().getDefaultVideoFormat());
        // Never picked: the default
        assertEquals(FormatItem.VIDEO_FHD_VP9_60, getData().getFormat(FormatItem.TYPE_VIDEO));

        setDisplayModes(mode(1920, 1080), mode(3840, 2160));

        assertEquals(FormatItem.VIDEO_4K_VP9_60, getData().getDefaultVideoFormat());
    }

    /**
     * Of the same codec and frame rate, at the display's size. One with no smaller one is as it is.
     */
    @Test
    public void eachDisplayGetsTheDefaultOfItsSize() {
        setDisplayModes(mode(2560, 1440));

        assertEquals(ExoFormatItem.fromVideoSpec("2560,1440,60,vp9", false), getData().getDefaultVideoFormat());

        setDisplayModes(mode(1280, 720));

        assertEquals(ExoFormatItem.fromVideoSpec("1280,720,60,vp9", false), getData().getDefaultVideoFormat());

        ShadowBuild.setModel(MODEL_FHD_AVC);

        assertEquals(ExoFormatItem.fromVideoSpec("1280,720,60,avc", false), getData().getDefaultVideoFormat());

        setDisplayModes(mode(1024, 576));

        assertEquals(FormatItem.VIDEO_FHD_AVC_60, getData().getDefaultVideoFormat());
    }

    /**
     * The default saved with the other values (4K60, saved before it was capped) was never picked: it's the default as it is now
     */
    @Test
    public void theDefaultSavedBeforeIsCappedToo() {
        setDisplayModes(mode(1920, 1080));
        saveVideoFormat(FormatItem.VIDEO_4K_VP9_60);

        getData().onProfileChanged();

        assertEquals(FormatItem.VIDEO_FHD_VP9_60, getData().getFormat(FormatItem.TYPE_VIDEO));
    }

    /**
     * Capped at another display (a 1080p TV) and saved: on a 4K one, the default is 4K again
     */
    @Test
    public void aDefaultCappedAtAnotherDisplayIsTheDefaultAgain() {
        setDisplayModes(mode(3840, 2160));
        saveVideoFormat(FormatItem.VIDEO_FHD_VP9_60);

        getData().onProfileChanged();

        assertEquals(FormatItem.VIDEO_4K_VP9_60, getData().getFormat(FormatItem.TYPE_VIDEO));
    }

    /**
     * A VP9 track picked in the player ("vp9", itag 315) has the codec, size and frame rate of the 4K default: it's the user's, and the
     * next start keeps it
     */
    @Test
    public void aTrackPickedLikeTheDefaultIsKept() {
        setDisplayModes(mode(3840, 2160));
        getData().setFormat(VP9_2160P60);

        ShadowLooper.shadowMainLooper().idle(); // saved
        getData().onProfileChanged(); // restored

        assertEquals("315", getData().getFormat(FormatItem.TYPE_VIDEO).getFormatId());
    }

    /**
     * On a 1080p display: a 1080p60 VP9 track looks like the capped default, a 4K one is above the cap. Picked, each is kept as it is.
     */
    @Test
    public void aTrackPickedIsntTakenForTheCappedDefaultNorCapped() {
        setDisplayModes(mode(1920, 1080));
        getData().setFormat(VP9_1080P60);
        ShadowLooper.shadowMainLooper().idle();
        getData().onProfileChanged();

        assertEquals("303", getData().getFormat(FormatItem.TYPE_VIDEO).getFormatId());

        getData().setFormat(VP9_2160P60);
        ShadowLooper.shadowMainLooper().idle();
        getData().onProfileChanged();
        FormatItem restored = getData().getFormat(FormatItem.TYPE_VIDEO);

        assertEquals("315", restored.getFormatId());
        assertEquals(3840, restored.getWidth());
    }

    /**
     * 5BNBH1NN after EQ82C19S: a new process played eXUgFSMAd5U with the subtitles the error fixer had turned off for it (their
     * server's 429), and 108 more requests failed. The off of a video is saved, for SUBTITLES_OFF_KEEP_MS: a new process has it.
     */
    @Test
    public void subtitlesOffForAVideoOutliveTheProcess() throws Exception {
        long beforeMs = System.currentTimeMillis();
        getData().setSubtitlesOffFor("eXUgFSMAd5U");
        long afterMs = System.currentTimeMillis();

        newProcess();

        assertTrue(getData().isSubtitlesOffFor("eXUgFSMAd5U"));
        assertFalse(getData().isSubtitlesOffFor("other"));
        long untilMs = getSubtitlesOffPrefs().getLong("eXUgFSMAd5U", 0);
        assertTrue(String.valueOf(untilMs), untilMs >= beforeMs + PlayerData.SUBTITLES_OFF_KEEP_MS
                && untilMs <= afterMs + PlayerData.SUBTITLES_OFF_KEEP_MS);
    }

    /**
     * Each video its own: another video's off, or a restore that asked for none (a card's preview among them), doesn't turn it back on
     */
    @Test
    public void subtitlesOffIsEachVideosOwn() {
        getData().setSubtitlesOffFor("first");
        getData().setSubtitlesOffFor(null);
        getData().setSubtitlesOffFor("second");

        assertTrue(getData().isSubtitlesOffFor("first"));
        assertTrue(getData().isSubtitlesOffFor("second"));
        assertFalse(getData().isSubtitlesOffFor("third"));
        assertFalse(getData().isSubtitlesOffFor(null));
    }

    /**
     * The user picked the video's subtitles in the player (on or off): the error fixer's off for it is over, in the next process too.
     * The other videos' stay.
     */
    @Test
    public void theUsersPickEndsTheVideosSubtitlesOff() throws Exception {
        getData().setSubtitlesOffFor("first");
        getData().setSubtitlesOffFor("second");

        getData().clearSubtitlesOffFor("first");

        assertFalse(getData().isSubtitlesOffFor("first"));
        assertTrue(getData().isSubtitlesOffFor("second"));

        newProcess();

        assertFalse(getData().isSubtitlesOffFor("first"));
        assertTrue(getData().isSubtitlesOffFor("second"));
    }

    /**
     * Saved by a process before: one still on is kept; one past its time is on again, dropped from the file when it's read
     */
    @Test
    public void subtitlesOffSavedBeforeIsReadWithItsTime() {
        long nowMs = System.currentTimeMillis();
        getSubtitlesOffPrefs().edit()
                .putLong("ended", nowMs - 60_000)
                .putLong("going", nowMs + 3_600_000)
                .commit();

        assertTrue(getData().isSubtitlesOffFor("going"));
        assertFalse(getSubtitlesOffPrefs().contains("ended"));
        assertFalse(getData().isSubtitlesOffFor("ended"));
    }

    /**
     * Its time over while the process runs: on again, and dropped from the file
     */
    @Test
    public void subtitlesOffEndsWithItsTime() throws Exception {
        getData().setSubtitlesOffFor("eXUgFSMAd5U");
        // Its time is up: no clock to move, the time it ends is set back
        subtitlesOffUntil().put("eXUgFSMAd5U", System.currentTimeMillis() - 1);

        assertFalse(getData().isSubtitlesOffFor("eXUgFSMAd5U"));
        assertFalse(getSubtitlesOffPrefs().contains("eXUgFSMAd5U"));
    }

    /**
     * MAX_SUBTITLES_OFF_VIDEOS kept: the one that ends first goes
     */
    @Test
    public void theSubtitlesOffThatEndsFirstGoesPastTheMost() {
        getSubtitlesOffPrefs().edit().putLong("ends first", System.currentTimeMillis() + 3_600_000).commit();

        for (int i = 0; i < PlayerData.MAX_SUBTITLES_OFF_VIDEOS; i++) {
            getData().setSubtitlesOffFor("video" + i);
        }

        assertFalse(getData().isSubtitlesOffFor("ends first"));
        assertFalse(getSubtitlesOffPrefs().contains("ends first"));

        for (int i = 0; i < PlayerData.MAX_SUBTITLES_OFF_VIDEOS; i++) {
            assertTrue("video" + i, getData().isSubtitlesOffFor("video" + i));
        }
    }

    private static FormatItem videoTrack(String itag, int width, int height) {
        return ExoFormatItem.from(FormatItem.TYPE_VIDEO, TrackSelectorManager.RENDERER_INDEX_VIDEO, itag, "vp9", width, height, 60, null,
                false, -1, false, false);
    }

    /**
     * The video format, saved with the other values as an older version did
     */
    private static void saveVideoFormat(FormatItem format) {
        String[] data = new String[10];
        data[9] = format.toString();
        AppPrefs.instance(getContext()).setProfileData(PlayerData.VIDEO_PLAYER_DATA, Helpers.mergeData((Object[]) data));
    }

    /**
     * The display's modes, e.g. a 1080p TV's. The first is the one in use: its id is the display's mode's (0), which Display#getMode
     * looks for.
     */
    private static void setDisplayModes(int[]... sizes) {
        Display.Mode[] modes = new Display.Mode[sizes.length];

        for (int i = 0; i < sizes.length; i++) {
            modes[i] = ReflectionHelpers.callConstructor(Display.Mode.class,
                    ClassParameter.from(int.class, i),
                    ClassParameter.from(int.class, sizes[i][0]),
                    ClassParameter.from(int.class, sizes[i][1]),
                    ClassParameter.from(float.class, 60f));
        }

        ShadowDisplayManager.setSupportedModes(Display.DEFAULT_DISPLAY, modes);
    }

    /**
     * {width, height}
     */
    private static int[] mode(int width, int height) {
        return new int[]{width, height};
    }

    /**
     * A new process: the PlayerData before is gone, what it saved stays
     */
    private static void newProcess() throws Exception {
        PlayerData old = (PlayerData) swapInstance(PlayerData.class, null);

        if (old != null) {
            AppPrefs.instance(getContext()).removeListener(old);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Long> subtitlesOffUntil() throws Exception {
        Field field = PlayerData.class.getDeclaredField("mSubtitlesOffUntil");
        field.setAccessible(true);

        return (Map<String, Long>) field.get(getData());
    }

    /**
     * @return the one before
     */
    private static Object swapInstance(Class<?> clazz, Object instance) throws Exception {
        Field field = clazz.getDeclaredField("sInstance");
        field.setAccessible(true);
        Object old = field.get(null);
        field.set(null, instance);

        return old;
    }

    private static SharedPreferences getSubtitlesOffPrefs() {
        return getContext().getSharedPreferences(SUBTITLES_OFF_PREFS, Context.MODE_PRIVATE);
    }

    private static PlayerData getData() {
        return PlayerData.instance(getContext());
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }
}
