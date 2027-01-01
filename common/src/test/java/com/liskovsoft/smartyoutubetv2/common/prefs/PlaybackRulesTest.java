package com.liskovsoft.smartyoutubetv2.common.prefs;

import android.content.Context;

import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.AutoAudio;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.ExoFormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlaybackRules.ChannelRule;
import com.liskovsoft.smartyoutubetv2.common.utils.PlaybackRulesDialogs;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * What plays in place of the settings, which stay as they are: the channel's own quality and audio, Night mode's sound, picture and volume
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class PlaybackRulesTest {
    private static final String CHANNEL = "UCone";
    private static final String OTHER = "UCother";
    private static final FormatItem PRESET = ExoFormatItem.fromVideoSpec("1920,1080,60,avc", true);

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
    public void hoursOverMidnight() {
        assertTrue(PlaybackRules.isBetween(22 * 60, 22 * 60, 7 * 60));
        assertTrue(PlaybackRules.isBetween(0, 22 * 60, 7 * 60));
        assertTrue(PlaybackRules.isBetween(7 * 60 - 1, 22 * 60, 7 * 60));
        assertFalse(PlaybackRules.isBetween(7 * 60, 22 * 60, 7 * 60));
        assertFalse(PlaybackRules.isBetween(22 * 60 - 1, 22 * 60, 7 * 60));
        assertTrue(PlaybackRules.isBetween(13 * 60, 13 * 60, 15 * 60));
        assertFalse(PlaybackRules.isBetween(15 * 60, 13 * 60, 15 * 60));
        assertTrue("the whole day", PlaybackRules.isBetween(5, 60, 60));
    }

    @Test
    public void offByDefault() {
        play("v", CHANNEL);
        assertFalse(rules().isNight());
        assertFalse(rules().isStableVolumePlaying());
        assertFalse(rules().isSdrPlaying());
        assertEquals(Float.POSITIVE_INFINITY, rules().getVolumeLimit(), 0);
        assertSame(data().getSavedVideoFormat(), data().getFormat(FormatItem.TYPE_VIDEO));
        assertSame(data().getSavedAudioFormat(), data().getFormat(FormatItem.TYPE_AUDIO));
    }

    @Test
    public void onlyTheChannelHasItsOwn() {
        FormatItem saved = data().getSavedVideoFormat();
        save(rule().withVideoFormat(PRESET).withAudioVariant(AutoAudio.VARIANT_VOICE_BOOST));
        restart();

        play("v", CHANNEL);
        assertEquals(PRESET, data().getFormat(FormatItem.TYPE_VIDEO));
        assertTrue(data().getFormat(FormatItem.TYPE_VIDEO).isPreset());
        assertTrue(AutoAudio.isAuto(data().getFormat(FormatItem.TYPE_AUDIO)));
        assertEquals(AutoAudio.VARIANT_VOICE_BOOST, data().getPlayingAudioVariant());
        assertEquals(AutoAudio.VARIANT_NONE, data().getAudioVariant());
        assertEquals("One", rules().getChannelRules().get(0).name);

        data().setVideoOff(true);
        data().setSoundOff(true);
        assertSame(FormatItem.NO_VIDEO, data().getFormat(FormatItem.TYPE_VIDEO));
        assertSame(FormatItem.NO_AUDIO, data().getFormat(FormatItem.TYPE_AUDIO));
        data().setVideoOff(false);
        data().setSoundOff(false);

        play("v2", OTHER);
        assertEquals(saved, data().getFormat(FormatItem.TYPE_VIDEO));
        assertFalse(AutoAudio.isAuto(data().getFormat(FormatItem.TYPE_AUDIO)));
        assertEquals(AutoAudio.VARIANT_NONE, data().getPlayingAudioVariant());

        // Till its formats come, a new video has no channel
        play("v", CHANNEL);
        rules().onNewVideo(false);
        assertEquals(saved, data().getFormat(FormatItem.TYPE_VIDEO));
    }

    @Test
    public void theAutoQualityOfAChannelIsKept() {
        save(rule().withVideoFormat(FormatItem.VIDEO_AUTO_QUALITY));
        restart();
        play("v", CHANNEL);
        assertEquals(FormatItem.VIDEO_AUTO_QUALITY, data().getFormat(FormatItem.TYPE_VIDEO));
        assertFalse("its audio is the settings'", data().hasChannelAudio());
    }

    @Test
    public void backToTheOthers_removed() {
        save(rule().withSurround(1));
        save(new ChannelRule(OTHER, "Other, 2", null, AutoAudio.VARIANT_NONE, PlaybackRules.SAME));
        assertEquals(2, rules().getChannelRules().size());

        save(rules().getChannelRule(CHANNEL, null).withSurround(PlaybackRules.SAME));
        restart();

        assertEquals(1, rules().getChannelRules().size());
        assertEquals("Other, 2", rules().getChannelRules().get(0).name);
        play("v", OTHER);
        assertTrue("the standard track is a choice too", data().hasChannelAudio());
    }

    /**
     * Automatic plays for the rule only: its options left from before aren't in use
     */
    @Test
    public void optionsOfTheAutomaticFormatNotInUse() {
        data().setAudioVariant(AutoAudio.VARIANT_VOICE_BOOST);
        data().setSurroundSoundEnabled(true);
        save(rule().withAudioVariant(AutoAudio.VARIANT_STABLE_VOLUME));
        play("v", CHANNEL);
        assertFalse(data().isPlayingSurroundSound());

        data().setFormat(FormatItem.AUDIO_AUTO_QUALITY);
        assertTrue(data().isPlayingSurroundSound());
    }

    @Test
    public void nightSoundAndPicture() {
        startNight();
        rules().setNightSdrEnabled(true);
        play("v", OTHER);
        assertTrue(rules().isSdrPlaying());
        assertTrue(AutoAudio.isAuto(data().getFormat(FormatItem.TYPE_AUDIO)));
        assertEquals(AutoAudio.VARIANT_STABLE_VOLUME, data().getPlayingAudioVariant());
        assertEquals(AutoAudio.VARIANT_NONE, data().getAudioVariant());

        rules().setNightSdrEnabled(false);
        rules().setNightStableVolumeEnabled(false);
        assertFalse(rules().isSdrPlaying());
        assertFalse(AutoAudio.isAuto(data().getFormat(FormatItem.TYPE_AUDIO)));
        rules().setNightStableVolumeEnabled(true);

        // The channel's own is over it
        save(rule().withAudioVariant(AutoAudio.VARIANT_VOICE_BOOST));
        play("v2", CHANNEL);
        assertEquals(AutoAudio.VARIANT_VOICE_BOOST, data().getPlayingAudioVariant());
    }

    /**
     * It starts and ends with a video, not while one plays or is reloaded
     */
    @Test
    public void nightSoundOfTheVideosStart() {
        play("v", CHANNEL);
        startNight();
        play("v", CHANNEL);
        assertFalse(rules().isStableVolumePlaying());

        rules().onNewVideo(true); // opened again
        play("v", CHANNEL);
        assertTrue(rules().isStableVolumePlaying());

        notNow();
        play("v", CHANNEL);
        assertTrue(rules().isStableVolumePlaying());
        play("v2", CHANNEL);
        assertFalse(rules().isStableVolumePlaying());
    }

    @Test
    public void nightVolume() {
        data().setPlayerVolume(1);
        startNight();
        assertEquals(0.5f, data().getPlayingVolume(), 0);
        rules().setNightVolumeLimit(20);
        assertEquals(0.2f, data().getPlayingVolume(), 0);
        data().setPlayerVolume(0.1f);
        assertEquals("lower already", 0.1f, data().getPlayingVolume(), 0);

        data().setPlayerVolume(2);
        rules().setNightVolumeLimit(PlaybackRules.NO_VOLUME_LIMIT);
        assertEquals("no limit is none, not 100%", 2, data().getPlayingVolume(), 0);
        rules().setNightVolumeLimit(20);
        notNow();
        assertEquals(2, data().getPlayingVolume(), 0);
        assertEquals(2, data().getPlayerVolume(), 0);
    }

    @Test
    public void pickedWhileTheVideoPlays() {
        // Night mode's Stable volume stays its own
        startNight();
        play("v", OTHER);
        data().setPlayingAudio(AutoAudio.VARIANT_STABLE_VOLUME, true);
        assertEquals(AutoAudio.VARIANT_NONE, data().getAudioVariant());
        assertTrue(data().isSurroundSoundEnabled());
        assertTrue(rules().isStableVolumePlaying());

        // Turned off: for this video
        data().setPlayingAudio(AutoAudio.VARIANT_NONE, false);
        assertFalse(rules().isStableVolumePlaying());
        play("v2", OTHER);
        assertTrue(rules().isStableVolumePlaying());

        // The channel's
        save(rule().withAudioVariant(AutoAudio.VARIANT_VOICE_BOOST));
        play("v3", CHANNEL);
        data().setPlayingAudio(AutoAudio.VARIANT_NONE, true);
        assertEquals(AutoAudio.VARIANT_NONE, data().getPlayingAudioVariant());
        assertTrue(data().isPlayingSurroundSound());
        assertFalse(data().isSurroundSoundEnabled());
    }

    /**
     * The channel's own surround sound changed in the player: the rest is still the other channels', Night mode's isn't saved for the day
     */
    @Test
    public void pickedForTheChannel_theRestStaysAsTheOthers() {
        save(rule().withSurround(0));
        startNight();
        play("v", CHANNEL);
        assertEquals(AutoAudio.VARIANT_STABLE_VOLUME, data().getPlayingAudioVariant());

        data().setPlayingAudio(data().getPlayingAudioVariant(), true);
        assertTrue(data().isPlayingSurroundSound());
        rules().setNightEnabled(false);
        play("v2", CHANNEL);
        assertEquals(AutoAudio.VARIANT_NONE, data().getPlayingAudioVariant());
        data().setAudioVariant(AutoAudio.VARIANT_VOICE_BOOST);
        assertEquals(AutoAudio.VARIANT_VOICE_BOOST, data().getPlayingAudioVariant());

        data().setPlayingAudio(AutoAudio.VARIANT_NONE, true);
        assertEquals("picked", AutoAudio.VARIANT_NONE, data().getPlayingAudioVariant());

        save(new ChannelRule(OTHER, "Other", null, AutoAudio.VARIANT_NONE, PlaybackRules.SAME));
        play("v3", OTHER);
        data().setPlayingAudio(AutoAudio.VARIANT_STABLE_VOLUME, data().isPlayingSurroundSound());
        assertEquals(AutoAudio.VARIANT_STABLE_VOLUME, rules().getChannelRule(OTHER, null).audioVariant);
        assertEquals(PlaybackRules.SAME, rules().getChannelRule(OTHER, null).surround);
    }

    /**
     * Files there but not to be read at the start: not taken for none, what's changed meanwhile is kept
     */
    @Test
    public void unreadable_notReplaced() {
        save(rule().withSurround(1));
        startNight();
        rules().setNightVolumeLimit(30);
        String channels = prefs().getProfileData(PlaybackRules.CHANNEL_RULES_DATA);
        String night = prefs().getProfileData(PlaybackRules.NIGHT_MODE_DATA);
        TestAccounts.makeUnreadable(prefs(), PlaybackRules.CHANNEL_RULES_DATA);
        TestAccounts.makeUnreadable(prefs(), PlaybackRules.NIGHT_MODE_DATA);
        restart();
        assertFalse(rules().isNight());

        save(new ChannelRule(OTHER, "Other", null, AutoAudio.VARIANT_VOICE_BOOST, PlaybackRules.SAME));
        rules().setNightSdrEnabled(true);
        TestAccounts.assertNotSaved(prefs(), PlaybackRules.CHANNEL_RULES_DATA);
        TestAccounts.assertNotSaved(prefs(), PlaybackRules.NIGHT_MODE_DATA);

        TestAccounts.makeReadable(prefs(), PlaybackRules.CHANNEL_RULES_DATA, channels);
        TestAccounts.makeReadable(prefs(), PlaybackRules.NIGHT_MODE_DATA, night);
        rules().persistPendingData();
        restart();

        assertEquals(2, rules().getChannelRules().size());
        assertTrue(rules().isNight());
        assertEquals(30, rules().getNightVolumeLimit());
        assertTrue(rules().isNightSdrEnabled());
    }

    /**
     * The channel's other ones stay as saved, what's put back to the other channels' isn't one not read
     */
    @Test
    public void unreadable_theSameChannel() {
        save(rule().withVideoFormat(PRESET).withAudioVariant(AutoAudio.VARIANT_STABLE_VOLUME).withSurround(0));
        save(new ChannelRule(OTHER, "Other", null, AutoAudio.VARIANT_VOICE_BOOST, 1));
        String channels = prefs().getProfileData(PlaybackRules.CHANNEL_RULES_DATA);
        TestAccounts.makeUnreadable(prefs(), PlaybackRules.CHANNEL_RULES_DATA);
        restart();

        PlaybackRulesDialogs.showChannelDialog(getContext(), CHANNEL, "One", () -> {}, () -> {});
        List<OptionCategory> rows = AppDialogPresenter.instance(getContext()).getCategories();
        rows.get(2).options.get(1).onSelect(true); // surround
        rows.get(1).options.get(2).onSelect(true); // voice boost
        rows.get(1).options.get(0).onSelect(true); // as the other channels

        TestAccounts.makeReadable(prefs(), PlaybackRules.CHANNEL_RULES_DATA, channels);
        rules().persistPendingData();
        restart();

        ChannelRule saved = rules().getChannelRule(CHANNEL, null);
        assertEquals(PRESET, saved.videoFormat);
        assertEquals(PlaybackRules.SAME, saved.audioVariant);
        assertEquals(1, saved.surround);
        assertEquals(AutoAudio.VARIANT_VOICE_BOOST, rules().getChannelRule(OTHER, null).audioVariant);
        assertEquals(1, rules().getChannelRule(OTHER, null).surround);
    }

    /**
     * A card's preview has its own channel: loaded again, the player's video has its own back before its formats come
     */
    @Test
    public void backFromAPreview() {
        play("v", CHANNEL);
        rules().onLoad("v", null, null); // a reload
        assertEquals(CHANNEL, rules().getChannelId());

        rules().onNewVideo(false);
        play("preview", OTHER);
        rules().onLoad("v", CHANNEL, "One");
        assertEquals(CHANNEL, rules().getChannelId());

        play("preview", OTHER);
        rules().onLoad("v", null, null);
        assertNull("not known yet", rules().getChannelId());
    }

    @Test
    public void eachAccountsOwn() {
        prefs().onAccountChanged(TestAccounts.FIRST);
        save(rule().withSurround(1));
        startNight();
        ShadowLooper.shadowMainLooper().idle();

        prefs().onAccountChanged(TestAccounts.SECOND);
        assertTrue(rules().getChannelRules().isEmpty());
        assertFalse(rules().isNightEnabled());

        prefs().onAccountChanged(TestAccounts.FIRST);

        assertEquals(1, rules().getChannelRules().size());
        assertTrue(rules().isNightEnabled());
    }

    @Test
    public void theDialogs() {
        int[] changes = {0, 0};
        PlaybackRulesDialogs.showChannelDialog(getContext(), CHANNEL, "One", () -> changes[0]++, () -> changes[1]++);
        List<OptionCategory> rows = AppDialogPresenter.instance(getContext()).getCategories();
        assertEquals(3, rows.size());

        for (OptionCategory row : rows) {
            assertTrue("as the others", row.options.get(0).isSelected());
        }

        rows.get(0).options.get(1).onSelect(true);
        rows.get(1).options.get(2).onSelect(true);
        rows.get(2).options.get(1).onSelect(true);
        assertEquals(1, changes[0]);
        assertEquals(2, changes[1]);
        play("v", CHANNEL);
        assertEquals(FormatItem.VIDEO_AUTO_QUALITY, data().getFormat(FormatItem.TYPE_VIDEO));
        assertEquals(AutoAudio.VARIANT_VOICE_BOOST, data().getPlayingAudioVariant());
        assertTrue(data().isPlayingSurroundSound());

        List<OptionCategory> channels = new ArrayList<>();
        PlaybackRulesDialogs.appendChannelsRows(getContext(), channels::add);
        assertEquals("One", channels.get(1).options.get(0).getTitle().toString());

        rows.get(0).options.get(0).onSelect(true);
        rows.get(1).options.get(0).onSelect(true);
        rows.get(2).options.get(0).onSelect(true);
        assertTrue(rules().getChannelRules().isEmpty());

        List<OptionCategory> night = new ArrayList<>();
        PlaybackRulesDialogs.appendNightModeRows(getContext(), night::add);
        assertEquals(48, night.get(1).options.size());
        assertTrue("10 PM", night.get(1).options.get(44).isSelected());
        assertTrue("7 AM", night.get(2).options.get(14).isSelected());
        night.get(2).options.get(15).onSelect(true);
        assertEquals(7 * 60 + 30, rules().getNightEnd());
    }

    private static ChannelRule rule() {
        return rules().getChannelRule(CHANNEL, "One");
    }

    private static void save(ChannelRule changed) {
        rules().changeChannelRule(changed.channelId, changed.name, rule -> changed);
    }

    private static void play(String videoId, String channelId) {
        rules().setVideo(videoId, channelId, "One");
    }

    private static void startNight() {
        rules().setNightEnabled(true);
        rules().setNightStart(0);
        rules().setNightEnd(0);
    }

    private static void notNow() {
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        rules().setNightStart((hour + 2) % 24 * 60);
        rules().setNightEnd((hour + 3) % 24 * 60);
    }

    private static void restart() {
        PlaybackRules.resetInstanceForTesting();
    }

    private static void reset() {
        prefs().onAccountChanged(null);
        TestAccounts.clearSaved(prefs(), PlaybackRules.CHANNEL_RULES_DATA);
        TestAccounts.clearSaved(prefs(), PlaybackRules.NIGHT_MODE_DATA);
        restart();
        data().setVideoOff(false);
        data().setSoundOff(false);
        data().setPlayerVolume(1);
        data().setFormat(data().getDefaultAudioFormat());
        data().setAudioVariant(AutoAudio.VARIANT_NONE);
        data().setSurroundSoundEnabled(false);
        assertNull(rules().getChannelId());
    }

    private static PlaybackRules rules() {
        return PlaybackRules.instance(getContext());
    }

    private static PlayerData data() {
        return PlayerData.instance(getContext());
    }

    private static AppPrefs prefs() {
        return AppPrefs.instance(getContext());
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }
}
