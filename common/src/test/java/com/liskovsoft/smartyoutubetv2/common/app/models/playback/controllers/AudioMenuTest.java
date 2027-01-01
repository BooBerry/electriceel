package com.liskovsoft.smartyoutubetv2.common.app.models.playback.controllers;

import android.content.Context;

import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionCategory;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.OptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.PlaybackView;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.AutoAudio;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.ExoFormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.TrackSelectorManager;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlaybackRules;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * The player's Audio button (see HQDialogController#onAudioClicked)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class AudioMenuTest {
    private static final int VOICE_BOOST = 0;
    private static final int STABLE_VOLUME = 1;
    private static final int SURROUND = 2;
    private static final int CODEC_ORDER = 3;
    private static final FormatItem OPUS = audio("251", "opus", 160_000, "en", false, false);
    private static final FormatItem OPUS_DRC = audio("251", "opus", 160_000, "en", true, false);
    private static final FormatItem OPUS_VB = audio("251", "opus", 160_000, "en", false, true);
    private static final FormatItem GERMAN_VB = audio("251", "opus", 160_000, "de", false, true);
    private static final FormatItem AC3 = audio("380", "ac-3", 384_000, "en", false, false);

    private FormatItem mSet;
    private int mPicks;
    private FormatItem mPlaying = OPUS;
    private List<FormatItem> mFormats = Arrays.asList(FormatItem.NO_AUDIO, OPUS, OPUS_DRC, OPUS_VB, AC3);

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
    public void youTubesOrder_nothingChangedByOpeningIt() {
        List<OptionCategory> menu = open();

        assertEquals(getContext().getString(R.string.audio_voice_boost), titleOf(menu, VOICE_BOOST));
        assertEquals("Stable volume (DRC)", titleOf(menu, STABLE_VOLUME));
        assertEquals(getContext().getString(R.string.audio_surround), titleOf(menu, SURROUND));
        assertEquals(getContext().getString(R.string.audio_codec_order), menu.get(CODEC_ORDER).title);
        assertEquals(getContext().getString(R.string.audio_language), menu.get(4).title);

        for (int i = 0; i <= SURROUND; i++) {
            assertFalse(item(menu, i).isSelected());
            assertTrue(item(menu, i).isEnabled());
        }

        assertNull(mSet);
        assertEquals(0, mPicks);
        assertEquals(getData().getDefaultAudioFormat(), getData().getSavedAudioFormat());
    }

    @Test
    public void turnedOn_isPlayedAndKept() {
        getData().setTempAudioFormat(OPUS); // picked for this video
        getData().setSoundOff(true);

        item(open(), STABLE_VOLUME).onSelect(true);

        assertTrue(AutoAudio.isAuto(mSet));
        assertTrue(AutoAudio.isAuto(getData().getSavedAudioFormat()));
        assertNull(getData().getTempAudioFormat());
        assertFalse(getData().isSoundOff());
        assertEquals(AutoAudio.VARIANT_STABLE_VOLUME, getData().getAudioVariant());
        assertTrue(item(open(), STABLE_VOLUME).isSelected());
        assertEquals("the error fixer's AAC goes", 1, mPicks);
    }

    @Test
    public void oneAtATime() {
        List<OptionCategory> menu = open();
        boolean[] isShownAgain = {false};
        item(menu, VOICE_BOOST).setOnDescriptionChange(() -> isShownAgain[0] = true);

        item(menu, VOICE_BOOST).onSelect(true);
        assertEquals(AutoAudio.VARIANT_VOICE_BOOST, getData().getAudioVariant());

        item(menu, STABLE_VOLUME).onSelect(true);
        assertEquals(AutoAudio.VARIANT_STABLE_VOLUME, getData().getAudioVariant());
        assertFalse(item(menu, VOICE_BOOST).isSelected());
        assertTrue(isShownAgain[0]);

        item(menu, STABLE_VOLUME).onSelect(false);
        assertEquals(AutoAudio.VARIANT_NONE, getData().getAudioVariant());
        assertTrue(AutoAudio.isAuto(mSet));
    }

    @Test
    public void notInTheVideo_isGreyedOut() {
        mFormats = Arrays.asList(OPUS, OPUS_DRC, GERMAN_VB); // the voice boost of another language only

        List<OptionCategory> menu = open();

        assertFalse(item(menu, VOICE_BOOST).isEnabled());
        assertEquals(getContext().getString(R.string.audio_not_available), item(menu, VOICE_BOOST).getDescription());
        assertTrue(item(menu, STABLE_VOLUME).isEnabled());
        assertFalse(item(menu, SURROUND).isEnabled());

        // On for the other videos: can be turned off here
        getData().setFormat(FormatItem.AUDIO_AUTO_QUALITY);
        getData().setAudioVariant(AutoAudio.VARIANT_VOICE_BOOST);
        menu = open();
        assertTrue(item(menu, VOICE_BOOST).isSelected());
        assertTrue(item(menu, VOICE_BOOST).isEnabled());
    }

    /**
     * What plays is shown, e.g. a DRC format picked, and it's what the change starts from
     */
    @Test
    public void anotherFormatPlaying() {
        getData().setAudioVariant(AutoAudio.VARIANT_VOICE_BOOST); // of before, not in use
        mPlaying = OPUS_DRC;

        List<OptionCategory> menu = open();

        assertFalse(item(menu, VOICE_BOOST).isSelected());
        assertTrue(item(menu, STABLE_VOLUME).isSelected());

        for (OptionItem order : menu.get(CODEC_ORDER).options) {
            assertFalse(order.isSelected());
        }

        item(menu, SURROUND).onSelect(true);
        assertTrue(getData().isSurroundSoundEnabled());
        assertEquals(AutoAudio.VARIANT_STABLE_VOLUME, getData().getAudioVariant());
    }

    @Test
    public void codecPicked() {
        open().get(CODEC_ORDER).options.get(1).onSelect(true);

        assertEquals(AutoAudio.ORDER_AAC_OPUS, getData().getAudioCodecOrder());
        assertTrue(AutoAudio.isAuto(mSet));
        assertTrue(open().get(CODEC_ORDER).options.get(1).isSelected());
    }

    /**
     * From another format: with the switches as shown, not as saved before
     */
    @Test
    public void codecPicked_takesTheSwitchesShown() {
        getData().setAudioVariant(AutoAudio.VARIANT_VOICE_BOOST);
        getData().setSurroundSoundEnabled(true);
        mPlaying = OPUS_DRC;
        List<OptionCategory> menu = open();
        assertTrue(item(menu, STABLE_VOLUME).isSelected());
        assertFalse(item(menu, SURROUND).isSelected());

        menu.get(CODEC_ORDER).options.get(1).onSelect(true);

        assertEquals(AutoAudio.ORDER_AAC_OPUS, getData().getAudioCodecOrder());
        assertEquals(AutoAudio.VARIANT_STABLE_VOLUME, getData().getAudioVariant());
        assertFalse(getData().isSurroundSoundEnabled());
        menu = open();
        assertFalse(item(menu, VOICE_BOOST).isSelected());
        assertTrue(item(menu, STABLE_VOLUME).isSelected());
        assertFalse(item(menu, SURROUND).isSelected());
    }

    /**
     * The channel's own is shown and changed, the other channels' stays
     */
    @Test
    public void ofAChannelWithItsOwnAudio() {
        PlaybackRules rules = PlaybackRules.instance(getContext());

        try {
            rules.changeChannelRule("UCone", "One", rule -> rule.withAudioVariant(AutoAudio.VARIANT_VOICE_BOOST));
            rules.setVideo("video", "UCone", "One");
            List<OptionCategory> menu = open();
            assertTrue(item(menu, VOICE_BOOST).isSelected());

            item(menu, STABLE_VOLUME).onSelect(true);

            assertTrue(AutoAudio.isAuto(mSet));
            assertEquals(AutoAudio.VARIANT_STABLE_VOLUME, getData().getPlayingAudioVariant());
            assertEquals(AutoAudio.VARIANT_NONE, getData().getAudioVariant());
            assertEquals(getData().getDefaultAudioFormat(), getData().getSavedAudioFormat());
        } finally {
            rules.changeChannelRule("UCone", null, rule -> new PlaybackRules.ChannelRule("UCone", null, null, PlaybackRules.SAME, PlaybackRules.SAME));
            rules.onNewVideo(false);
        }
    }

    /**
     * Automatic plays for Night mode only: shown as it is, and the format saved stays unless Automatic is asked for
     */
    @Test
    public void atNight_overAFormatSaved() {
        PlaybackRules rules = PlaybackRules.instance(getContext());

        try {
            getData().setFormat(OPUS);
            startNight(rules);
            mFormats = Arrays.asList(OPUS, OPUS_VB); // no stable volume: on all the same
            List<OptionCategory> menu = open();
            assertTrue(item(menu, STABLE_VOLUME).isSelected());
            assertTrue(item(menu, CODEC_ORDER).isSelected());

            menu.get(CODEC_ORDER).options.get(1).onSelect(true);
            assertEquals(AutoAudio.ORDER_AAC_OPUS, getData().getAudioCodecOrder());
            assertTrue(rules.isStableVolumePlaying());
            assertTrue(AutoAudio.isAuto(mSet));
            assertEquals(OPUS, getData().getSavedAudioFormat());

            item(menu, STABLE_VOLUME).onSelect(false);
            assertFalse(rules.isStableVolumePlaying());
            assertEquals(OPUS, mSet);
            assertEquals(OPUS, getData().getSavedAudioFormat());

            // The codec alone changed: a voice boost or stable volume track saved stays too
            for (FormatItem saved : Arrays.asList(OPUS_VB, OPUS_DRC)) {
                getData().setFormat(saved);
                startNight(rules);
                open().get(CODEC_ORDER).options.get(0).onSelect(true);
                assertEquals(AutoAudio.ORDER_OPUS_AAC, getData().getAudioCodecOrder());
                assertTrue(AutoAudio.isAuto(mSet));
                assertEquals(saved, getData().getSavedAudioFormat());
                open().get(CODEC_ORDER).options.get(1).onSelect(true);
            }

            rules.setNightEnabled(false);
            rules.onNewVideo(false);
            assertEquals("the day's", OPUS_DRC, getData().getSavedAudioFormat());
            assertFalse(AutoAudio.isAuto(getData().getFormat(FormatItem.TYPE_AUDIO)));
            assertEquals(AutoAudio.ORDER_AAC_OPUS, getData().getAudioCodecOrder());
            getData().setFormat(OPUS);

            // Automatic's own
            startNight(rules);
            item(open(), SURROUND).onSelect(true);
            assertTrue(AutoAudio.isAuto(getData().getSavedAudioFormat()));
            assertTrue(getData().isPlayingSurroundSound());

            // The format saved has the stable volume: turned off, not played again
            getData().setSurroundSoundEnabled(false);
            getData().setFormat(OPUS_DRC);
            startNight(rules);
            item(open(), STABLE_VOLUME).onSelect(false);
            assertTrue(AutoAudio.isAuto(mSet));
        } finally {
            rules.setNightEnabled(false);
            rules.onNewVideo(false);
        }
    }

    private static void startNight(PlaybackRules rules) {
        rules.setNightEnabled(true);
        rules.setNightStart(0);
        rules.setNightEnd(0);
        rules.onNewVideo(false);
        rules.setVideo("video", null, null);
    }

    private List<OptionCategory> open() {
        HQDialogController controller = new HQDialogController() {
            private final PlaybackView mView = createPlayer();

            {
                setAltContext(AudioMenuTest.getContext());
            }

            @Override
            public PlaybackView getPlayer() {
                return mView;
            }

            @Override
            public Video getVideo() {
                return new Video();
            }

            @Override
            protected <T extends com.liskovsoft.smartyoutubetv2.common.app.models.playback.listener.PlayerEventListener> T getController(
                    Class<T> clazz) {
                return clazz == ErrorFixerController.class ? clazz.cast(new ErrorFixerController() {
                    @Override
                    public void onAudioFormatPicked() {
                        mPicks++;
                    }
                }) : null;
            }
        };
        controller.onInit();
        controller.onButtonClicked(R.id.action_audio, 0);

        return AppDialogPresenter.instance(getContext()).getCategories();
    }

    private static OptionItem item(List<OptionCategory> menu, int index) {
        return menu.get(index).options.get(0);
    }

    private static String titleOf(List<OptionCategory> menu, int index) {
        return item(menu, index).getTitle().toString();
    }

    private PlaybackView createPlayer() {
        return (PlaybackView) Proxy.newProxyInstance(PlaybackView.class.getClassLoader(), new Class<?>[]{PlaybackView.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "setFormat":
                            mSet = (FormatItem) args[0];
                            return null;
                        case "getAudioFormat":
                            return mPlaying;
                        case "getAudioFormats":
                            return mFormats;
                        case "containsMedia":
                            return true;
                    }

                    Class<?> type = method.getReturnType();

                    return type == boolean.class ? (Object) false : type == int.class ? (Object) 0 : type == long.class ? (Object) 0L
                            : type == float.class ? (Object) 0f : null;
                });
    }

    private static FormatItem audio(String id, String codecs, int bitrate, String language, boolean isDrc, boolean isVb) {
        return ExoFormatItem.from(FormatItem.TYPE_AUDIO, TrackSelectorManager.RENDERER_INDEX_AUDIO, id, codecs, -1, -1, -1, language,
                false, bitrate, isDrc, isVb);
    }

    private static void reset() {
        PlayerData data = getData();
        data.setSoundOff(false);
        data.setFormat(data.getDefaultAudioFormat());
        data.setAudioCodecOrder(AutoAudio.ORDER_OPUS_AAC);
        data.setAudioVariant(AutoAudio.VARIANT_NONE);
        data.setSurroundSoundEnabled(false);
    }

    private static PlayerData getData() {
        return PlayerData.instance(getContext());
    }

    private static Context getContext() {
        return RuntimeEnvironment.getApplication();
    }
}
