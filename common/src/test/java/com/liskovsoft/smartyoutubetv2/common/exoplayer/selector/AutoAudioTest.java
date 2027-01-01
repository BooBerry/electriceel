package com.liskovsoft.smartyoutubetv2.common.exoplayer.selector;

import android.content.Intent;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.util.Pair;

import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.mediacodec.MediaCodecInfo;
import com.google.android.exoplayer2.mediacodec.MediaCodecUtil;
import com.google.android.exoplayer2.source.TrackGroup;
import com.google.android.exoplayer2.source.TrackGroupArray;
import com.google.android.exoplayer2.trackselection.DefaultTrackSelector;
import com.google.android.exoplayer2.trackselection.TrackSelection.Definition;
import com.google.android.exoplayer2.util.MimeTypes;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.MediaTrack;
import com.liskovsoft.smartyoutubetv2.common.prefs.PlayerData;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * The Automatic audio format's pick
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class AutoAudioTest {
    private static final Format OPUS_LOW = opus("249", 50_000, "en", false, false);
    private static final Format OPUS = opus("251", 140_000, "en", false, false);
    private static final Format OPUS_DRC = opus("251", 130_000, "en", true, false);
    private static final Format OPUS_VB = opus("251", 130_000, "en", false, true);
    private static final Format AAC = aac("140", 128_000, false);
    private static final Format AAC_HIGH = aac("141", 256_000, false);
    private static final Format AAC_DRC = aac("140", 128_000, true);
    private static final Format AC3 = audio("380", MimeTypes.AUDIO_AC3, "ac-3", 384_000, 6, "en", false, false);
    private static final Format EC3 = audio("328", MimeTypes.AUDIO_E_AC3, "ec-3", 256_000, -1, "en", false, false);
    private static final Format AAC_51 = audio("258", MimeTypes.AUDIO_AAC, "mp4a.40.2", 200_000, 6, "en", false, false);

    @Before
    @After
    public void reset() {
        PlayerData data = getData();
        data.setAudioCodecOrder(AutoAudio.ORDER_OPUS_AAC);
        data.setAudioVariant(AutoAudio.VARIANT_NONE);
        data.setSurroundSoundEnabled(false);
        data.setAudioLanguage("");
    }

    @Test
    public void codecFirstThenBitrate() {
        assertPick(OPUS, AutoAudio.VARIANT_NONE, false, AutoAudio.ORDER_OPUS_AAC, OPUS_LOW, AAC_HIGH, OPUS, AAC);
        assertPick(AAC_HIGH, AutoAudio.VARIANT_NONE, false, AutoAudio.ORDER_AAC_OPUS, OPUS_LOW, AAC, OPUS, AAC_HIGH);
        assertPick(AAC, AutoAudio.VARIANT_NONE, false, AutoAudio.ORDER_OPUS_AAC, AAC);
        assertPick(OPUS, AutoAudio.VARIANT_NONE, false, AutoAudio.ORDER_AAC_OPUS, OPUS);
    }

    @Test
    public void copiesOnlyWhenChosen() {
        assertPick(OPUS_LOW, AutoAudio.VARIANT_NONE, false, AutoAudio.ORDER_OPUS_AAC, OPUS_DRC, OPUS_VB, OPUS_LOW);
        assertPick(OPUS_DRC, AutoAudio.VARIANT_STABLE_VOLUME, false, AutoAudio.ORDER_OPUS_AAC, OPUS, OPUS_VB, OPUS_DRC, AAC_DRC);
        assertPick(OPUS_VB, AutoAudio.VARIANT_VOICE_BOOST, false, AutoAudio.ORDER_AAC_OPUS, OPUS, OPUS_VB, OPUS_DRC, AAC_HIGH);
        // The video has none: the normal track, not the other copy
        assertPick(OPUS, AutoAudio.VARIANT_VOICE_BOOST, false, AutoAudio.ORDER_OPUS_AAC, OPUS_DRC, OPUS, AAC);
        // Nothing else
        assertPick(OPUS_DRC, AutoAudio.VARIANT_NONE, false, AutoAudio.ORDER_OPUS_AAC, OPUS_DRC);
    }

    @Test
    public void surroundOnlyWhenChosen() {
        for (Format surround : new Format[] {AC3, EC3, AAC_51}) {
            assertPick(OPUS, AutoAudio.VARIANT_NONE, false, AutoAudio.ORDER_OPUS_AAC, surround, OPUS);
            assertPick(AAC, AutoAudio.VARIANT_NONE, false, AutoAudio.ORDER_AAC_OPUS, surround, AAC);
            assertPick(surround, AutoAudio.VARIANT_NONE, true, AutoAudio.ORDER_OPUS_AAC, OPUS, surround);
            assertPick(surround, AutoAudio.VARIANT_NONE, false, AutoAudio.ORDER_OPUS_AAC, surround);
        }

        // No surround track has it
        assertPick(OPUS_DRC, AutoAudio.VARIANT_STABLE_VOLUME, true, AutoAudio.ORDER_OPUS_AAC, AC3, OPUS, OPUS_DRC);
        assertPick(OPUS, AutoAudio.VARIANT_NONE, true, AutoAudio.ORDER_OPUS_AAC, OPUS, AAC);
        assertFalse(AutoAudio.isSurround(AAC_HIGH));
    }

    /**
     * Through the player's selection, with the saved settings
     */
    @Test
    public void selectedByTheSettings() {
        assertSame(OPUS, select(AAC_HIGH, OPUS_DRC, OPUS));

        getData().setAudioCodecOrder(AutoAudio.ORDER_AAC_OPUS);
        assertSame(AAC_HIGH, select(AAC_HIGH, OPUS_DRC, OPUS));

        getData().setAudioVariant(AutoAudio.VARIANT_STABLE_VOLUME);
        assertSame(OPUS_DRC, select(AAC_HIGH, OPUS_DRC, OPUS));

        getData().setAudioVariant(AutoAudio.VARIANT_NONE);
        assertSame(AAC_HIGH, select(AC3, AAC_HIGH));

        getData().setSurroundSoundEnabled(true);
        assertSame(AC3, select(AC3, AAC_HIGH));
    }

    /**
     * SmartTube's Prefer DRC and Prefer Voice boost: of Automatic too. Both on, voice boost goes first, DRC without it.
     */
    @Test
    public void thePreferredCopies() {
        getData().setDrcPreferred(true);
        assertSame(OPUS_DRC, select(OPUS, OPUS_DRC, OPUS_VB));
        getData().setVoiceBoostPreferred(true);
        assertSame(OPUS_VB, select(OPUS, OPUS_DRC, OPUS_VB));
        assertSame(OPUS_DRC, select(OPUS, OPUS_DRC));
        getData().setDrcPreferred(false);
        assertSame(OPUS, select(OPUS, OPUS_DRC));

        // A format chosen, its copy
        getData().setDrcPreferred(true);
        getData().setVoiceBoostPreferred(false);
        assertSame(OPUS_DRC, select(false, ExoFormatItem.from(FormatItem.TYPE_AUDIO, TrackSelectorManager.RENDERER_INDEX_AUDIO, OPUS.id,
                OPUS.codecs, -1, -1, -1, "en", false, OPUS.bitrate, false, false), new Format[][] {{OPUS, OPUS_DRC, OPUS_VB}}));
    }

    /**
     * No Dolby decoder, and a TV without Dolby: silent if it was picked
     */
    @Test
    public void aTrackTheDeviceDoesNotPlayIsSkipped() throws Exception {
        getData().setSurroundSoundEnabled(true);
        Map<Object, Object> cache = ReflectionHelpers.getStaticField(MediaCodecUtil.class, "decoderInfosCache");
        Map<Object, Object> saved = new HashMap<>(cache);

        try {
            cache.put(key(MimeTypes.AUDIO_AAC), Collections.singletonList(MediaCodecInfo.newPassthroughInstance("aac")));
            cache.put(key(MimeTypes.AUDIO_AC3), Collections.emptyList());
            assertSame(AAC, select(AC3, AAC));
            assertFalse(AutoAudio.hasSurround(RuntimeEnvironment.getApplication(), Collections.singletonList(item(AC3)), null));
            // Nothing else: tried
            assertSame(AC3, select(AC3));

            cache.put(key(MimeTypes.AUDIO_AC3), Collections.singletonList(MediaCodecInfo.newPassthroughInstance("ac3")));
            assertSame(AC3, select(AC3, AAC));
            assertTrue(AutoAudio.hasSurround(RuntimeEnvironment.getApplication(), Collections.singletonList(item(AC3)), null));
        } finally {
            cache.clear();
            cache.putAll(saved);
        }
    }

    private static Object key(String mimeType) throws Exception {
        Class<?> type = Class.forName(MediaCodecUtil.class.getName() + "$CodecKey");
        Constructor<?> constructor = type.getDeclaredConstructor(String.class, boolean.class, boolean.class);
        constructor.setAccessible(true);
        return constructor.newInstance(mimeType, false, false);
    }

    private static FormatItem item(Format format) {
        return ExoFormatItem.from(FormatItem.TYPE_AUDIO, TrackSelectorManager.RENDERER_INDEX_AUDIO, format.id, format.codecs, -1, -1, -1,
                format.language, false, format.bitrate, false, false);
    }

    /**
     * Over the codec and the bitrate
     */
    @Test
    public void theLanguageComesFirst() {
        Format original = opus("251", 140_000, "en (original)", false, false);
        Format originalLow = opus("249", 50_000, "en (original)", false, false);
        Format german = opus("249", 50_000, "de (dubbed)", false, false);
        Format french = opus("251", 160_000, "fr (dubbed)", false, false);

        assertSame(original, select(french, german, originalLow, original));

        getData().setAudioLanguage("de");
        assertSame(german, select(french, german, originalLow, original));
    }

    /**
     * Whatever the groups: all in one, by codec, or one each
     */
    @Test
    public void theLanguageComesFirst_inFewGroups() {
        Format original = opus("251", 140_000, "en (original)", false, false);
        Format low = opus("249", 50_000, "de (dubbed)", false, false);
        Format high = opus("251", 160_000, "de (dubbed)", false, false);
        Format highVb = opus("251", 160_000, "de (dubbed)", false, true);

        for (Format german : new Format[] {low, high}) {
            for (Format[][] groups : new Format[][][] {{{original, german}}, {{german, original}}, {{original}, {german}}, {{german}, {original}},
                    {{original}, {german}, {opus("250", 70_000, "fr (dubbed)", false, false)}}}) {
                getData().setAudioLanguage("");
                assertSame(original, select(false, FormatItem.AUDIO_AUTO_QUALITY, groups));
                getData().setAudioLanguage("de");
                assertSame(german, select(false, FormatItem.AUDIO_AUTO_QUALITY, groups));
                getData().setAudioLanguage("ja"); // the video has none
                assertSame(original, select(false, FormatItem.AUDIO_AUTO_QUALITY, groups));
            }
        }

        // A fixed format too
        getData().setAudioLanguage("");
        assertSame(original, select(false, FormatItem.AUDIO_HQ_MP4A, new Format[][] {{highVb, high, original}}));

        // The copy chosen, in another language only
        getData().setAudioVariant(AutoAudio.VARIANT_VOICE_BOOST);
        assertSame(original, select(false, FormatItem.AUDIO_AUTO_QUALITY, new Format[][] {{highVb, original}}));

        // No labels: as before
        Format unlabelled = opus("251", 140_000, null, false, false);
        assertSame(unlabelled, select(false, FormatItem.AUDIO_AUTO_QUALITY, new Format[][] {{opus("249", 50_000, null, false, false), unlabelled}}));
    }

    /**
     * "en" is the audio description's language too
     */
    @Test
    public void theAudioDescriptionOnlyWhenPicked() {
        Format regular = opus("251", 140_000, "en (original)", false, false);
        Format low = opus("251", 120_000, "en (descriptive)", false, false);
        Format high = opus("251", 160_000, "en (descriptive)", false, false);
        Format german = opus("251", 140_000, "de (dubbed)", false, false);

        for (Format descriptive : new Format[] {low, high}) {
            for (Format[][] groups : new Format[][][] {{{regular, descriptive}}, {{descriptive, regular}}, {{descriptive}, {regular}},
                    {{descriptive}, {regular}, {german}}}) {
                for (String language : new String[] {"en", ""}) {
                    getData().setAudioLanguage(language);
                    assertSame(regular, select(false, FormatItem.AUDIO_AUTO_QUALITY, groups));
                }

                assertSame(descriptive, selectPicked(descriptive, groups));
            }

            // Nothing else in the language
            getData().setAudioLanguage("en");
            assertSame(descriptive, select(false, FormatItem.AUDIO_AUTO_QUALITY, new Format[][] {{german}, {descriptive}}));
        }
    }

    /**
     * The regular one isn't for the device: the description plays, in any order. Both do: the regular one.
     */
    @Test
    public void theAudioDescriptionOverATrackTheDeviceDoesNotPlay() throws Exception {
        Format regular = audio("380", MimeTypes.AUDIO_AC3, "ac-3", 384_000, 6, "en (original)", false, false);
        Format descriptive = audio("140", MimeTypes.AUDIO_AAC, "mp4a.40.2", 128_000, 2, "en (descriptive)", false, false);
        Map<Object, Object> cache = ReflectionHelpers.getStaticField(MediaCodecUtil.class, "decoderInfosCache");
        Map<Object, Object> saved = new HashMap<>(cache);

        try {
            for (Format[][] groups : new Format[][][] {{{regular, descriptive}}, {{descriptive, regular}}, {{regular}, {descriptive}},
                    {{descriptive}, {regular}}}) {
                getData().setAudioLanguage("en");
                cache.put(key(MimeTypes.AUDIO_AAC), Collections.singletonList(MediaCodecInfo.newPassthroughInstance("aac")));
                cache.put(key(MimeTypes.AUDIO_AC3), Collections.emptyList());
                assertSame(descriptive, select(false, FormatItem.AUDIO_AUTO_QUALITY, groups));

                cache.put(key(MimeTypes.AUDIO_AC3), Collections.singletonList(MediaCodecInfo.newPassthroughInstance("ac3")));
                assertSame(regular, select(false, FormatItem.AUDIO_AUTO_QUALITY, groups));
            }

            // Neither plays: the regular one
            Format dolby = audio("380", MimeTypes.AUDIO_AC3, "ac-3", 448_000, 6, "en (descriptive)", false, false);
            cache.put(key(MimeTypes.AUDIO_AC3), Collections.emptyList());
            assertSame(regular, select(false, FormatItem.AUDIO_AUTO_QUALITY, new Format[][] {{dolby, regular}}));
        } finally {
            cache.clear();
            cache.putAll(saved);
        }
    }

    /**
     * A 5.1 track isn't for an output that takes its codec in stereo only
     */
    @Test
    public void surroundOverTheOutputsChannelsIsSkipped() throws Exception {
        getData().setSurroundSoundEnabled(true);
        Map<Object, Object> cache = ReflectionHelpers.getStaticField(MediaCodecUtil.class, "decoderInfosCache");
        Map<Object, Object> saved = new HashMap<>(cache);
        Format unknown = audio("380", MimeTypes.AUDIO_AC3, "ac-3", 384_000, Format.NO_VALUE, "en", false, false);
        Format joc = audio("328", MimeTypes.AUDIO_E_AC3_JOC, "ec+3", 384_000, 6, "en", false, false);

        try {
            cache.put(key(MimeTypes.AUDIO_AAC), Collections.singletonList(MediaCodecInfo.newPassthroughInstance("aac")));

            for (String mimeType : new String[] {MimeTypes.AUDIO_AC3, MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC}) {
                cache.put(key(mimeType), Collections.emptyList());
            }

            plugHdmi(2);
            assertSame(AAC, select(AC3, AAC));
            assertSame(AAC, select(joc, AAC));
            assertSame("the channels aren't told", unknown, select(unknown, AAC));

            plugHdmi(6);
            assertSame(AC3, select(AC3, AAC));
            assertSame("as E-AC-3", joc, select(joc, AAC));

            // Decoded by the box: whatever the output takes
            plugHdmi(2);
            cache.put(key(MimeTypes.AUDIO_AC3), Collections.singletonList(MediaCodecInfo.newPassthroughInstance("ac3")));
            assertSame(AC3, select(AC3, AAC));
        } finally {
            cache.clear();
            cache.putAll(saved);
            RuntimeEnvironment.getApplication().removeStickyBroadcast(new Intent(AudioManager.ACTION_HDMI_AUDIO_PLUG));
        }
    }

    private static void plugHdmi(int maxChannels) {
        RuntimeEnvironment.getApplication().sendStickyBroadcast(new Intent(AudioManager.ACTION_HDMI_AUDIO_PLUG)
                .putExtra(AudioManager.EXTRA_AUDIO_PLUG_STATE, 1)
                .putExtra(AudioManager.EXTRA_ENCODINGS, new int[] {AudioFormat.ENCODING_AC3, AudioFormat.ENCODING_E_AC3})
                .putExtra(AudioManager.EXTRA_MAX_CHANNEL_COUNT, maxChannels));
    }

    /**
     * The channels told are over the bitrate's guess
     */
    @Test
    public void highBitrateStereoIsntSurround() {
        Format stereo = audio("251", MimeTypes.AUDIO_OPUS, "opus", 320_000, 2, "en", false, false);
        Format surround = audio("338", MimeTypes.AUDIO_OPUS, "opus", 256_000, 6, "en", false, false);
        Format unknown = audio("338", MimeTypes.AUDIO_OPUS, "opus", 480_000, Format.NO_VALUE, "en", false, false);

        assertPick(surround, AutoAudio.VARIANT_NONE, true, AutoAudio.ORDER_OPUS_AAC, stereo, surround);
        assertPick(stereo, AutoAudio.VARIANT_NONE, false, AutoAudio.ORDER_OPUS_AAC, surround, stereo);
        assertPick(stereo, AutoAudio.VARIANT_NONE, false, AutoAudio.ORDER_OPUS_AAC, unknown, stereo);
        assertTrue(AutoAudio.isSurround(unknown));
        assertFalse(AutoAudio.isSurround(null));
    }

    /**
     * On merged sources, at the same bitrate
     */
    @Test
    public void mergedSource_keepsSurroundAndStereo() {
        Format stereo = audio("251", MimeTypes.AUDIO_OPUS, "opus", 256_000, 2, "en", false, false);
        Format surround = audio("338", MimeTypes.AUDIO_OPUS, "opus", 256_000, 6, "en", false, false);

        for (Format[] group : new Format[][] {{stereo, surround}, {surround, stereo}}) {
            getData().setSurroundSoundEnabled(false);
            assertSame(stereo, select(true, FormatItem.AUDIO_AUTO_QUALITY, group));
            getData().setSurroundSoundEnabled(true);
            assertSame(surround, select(true, FormatItem.AUDIO_AUTO_QUALITY, group));
        }

        // Doubles, their channels told by one source only
        for (Format[] group : new Format[][] {{stereo, audio("251", MimeTypes.AUDIO_OPUS, "opus", 256_000, -1, "en", false, false)},
                {AC3, audio("380", MimeTypes.AUDIO_AC3, "ac-3", 384_000, -1, "en", false, false)}}) {
            TrackSelectorManager manager = new TrackSelectorManager(RuntimeEnvironment.getApplication());
            manager.setMergedSource(true);
            manager.selectTrack(FormatItem.AUDIO_AUTO_QUALITY.getTrack());
            manager.onSelectAudioTrack(new TrackGroupArray(new TrackGroup(group)), DefaultTrackSelector.Parameters.DEFAULT);
            assertEquals("and the no audio one", 2, manager.getAudioTracks().size());
        }
    }

    private static Format selectPicked(Format picked, Format[]... formats) {
        TrackGroup[] groups = new TrackGroup[formats.length];

        for (int i = 0; i < formats.length; i++) {
            groups[i] = new TrackGroup(formats[i]);
        }

        TrackSelectorManager manager = new TrackSelectorManager(RuntimeEnvironment.getApplication());
        MediaTrack track = MediaTrack.forRendererIndex(TrackSelectorManager.RENDERER_INDEX_AUDIO);
        track.format = picked;
        manager.selectTrack(track);
        return manager.onSelectAudioTrack(new TrackGroupArray(groups), DefaultTrackSelector.Parameters.DEFAULT).second.format;
    }

    /**
     * A track without a language picked in the player, beside one labelled original
     */
    @Test
    public void aTrackPickedWithoutALanguageStays() {
        Format original = opus("251", 140_000, "en (original)", false, false);
        Format unlabelled = opus("249", 50_000, null, false, false);
        TrackSelectorManager manager = new TrackSelectorManager(RuntimeEnvironment.getApplication());
        MediaTrack picked = MediaTrack.forRendererIndex(TrackSelectorManager.RENDERER_INDEX_AUDIO);
        picked.format = unlabelled;
        manager.selectTrack(picked);

        assertSame(unlabelled, manager.onSelectAudioTrack(new TrackGroupArray(new TrackGroup(original, unlabelled)),
                DefaultTrackSelector.Parameters.DEFAULT).second.format);
    }

    /**
     * Merged sources drop doubles: the normal track and its DRC copy aren't
     */
    @Test
    public void mergedSource_keepsBothCopies() {
        Format normal = opus("251", 140_000, "en", false, false);

        for (int bitrate : new int[] {140_000, 133_000, 147_000}) {
            Format drc = opus("251", bitrate, "en", true, false);

            for (Format[] group : new Format[][] {{normal, drc}, {drc, normal}}) {
                getData().setAudioVariant(AutoAudio.VARIANT_NONE);
                assertSame(normal, select(true, FormatItem.AUDIO_AUTO_QUALITY, group));
                getData().setAudioVariant(AutoAudio.VARIANT_STABLE_VOLUME);
                assertSame(drc, select(true, FormatItem.AUDIO_AUTO_QUALITY, group));
            }
        }

        // A real double is dropped still
        for (boolean isDrc : new boolean[] {false, true}) {
            TrackSelectorManager manager = new TrackSelectorManager(RuntimeEnvironment.getApplication());
            manager.setMergedSource(true);
            manager.selectTrack(FormatItem.AUDIO_AUTO_QUALITY.getTrack());
            manager.onSelectAudioTrack(new TrackGroupArray(new TrackGroup(opus("251", 140_000, "en", isDrc, false),
                    opus("251-1", 140_000, "en", isDrc, false))), DefaultTrackSelector.Parameters.DEFAULT);
            assertEquals("and the no audio one", 2, manager.getAudioTracks().size());
        }
    }

    @Test
    public void noTracks() {
        assertNull(AutoAudio.pick(null, AutoAudio.VARIANT_NONE, false, AutoAudio.ORDER_OPUS_AAC));
        assertNull(AutoAudio.pick(new ArrayList<>(), AutoAudio.VARIANT_NONE, false, AutoAudio.ORDER_OPUS_AAC));
    }

    @Test
    public void savedAndReadAgain() {
        FormatItem read = ExoFormatItem.from(FormatItem.AUDIO_AUTO_QUALITY.toString());

        assertEquals(FormatItem.AUDIO_AUTO_QUALITY, read);
        assertTrue(AutoAudio.isAuto(read));
        assertFalse(AutoAudio.isAuto(FormatItem.VIDEO_AUTO_QUALITY));
        assertFalse(AutoAudio.isAuto(FormatItem.AUDIO_HQ_MP4A));
    }

    private static void assertPick(Format expected, int variant, boolean isSurround, int order, Format... formats) {
        List<MediaTrack> tracks = new ArrayList<>();

        for (Format format : formats) {
            MediaTrack track = MediaTrack.forRendererIndex(TrackSelectorManager.RENDERER_INDEX_AUDIO);
            track.format = format;
            tracks.add(track);
        }

        assertSame(expected, AutoAudio.pick(tracks, variant, isSurround, order).format);
    }

    private static Format select(Format... formats) {
        Format[][] groups = new Format[formats.length][];

        for (int i = 0; i < formats.length; i++) {
            groups[i] = new Format[] {formats[i]};
        }

        return select(false, FormatItem.AUDIO_AUTO_QUALITY, groups);
    }

    private static Format select(boolean isMerged, FormatItem saved, Format[]... formats) {
        TrackGroup[] groups = new TrackGroup[formats.length];

        for (int i = 0; i < formats.length; i++) {
            groups[i] = new TrackGroup(formats[i]);
        }

        TrackSelectorManager manager = new TrackSelectorManager(RuntimeEnvironment.getApplication());
        manager.setMergedSource(isMerged);
        getData().setFormat(saved);

        try {
            manager.selectTrack(FormatItem.toMediaTrack(getData().getFormat(FormatItem.TYPE_AUDIO)));
            Pair<Definition, MediaTrack> selection =
                    manager.onSelectAudioTrack(new TrackGroupArray(groups), DefaultTrackSelector.Parameters.DEFAULT);
            return selection.second.format;
        } finally {
            getData().setFormat(getData().getDefaultAudioFormat());
        }
    }

    private static Format opus(String id, int bitrate, String language, boolean isDrc, boolean isVb) {
        return audio(id, MimeTypes.AUDIO_OPUS, "opus", bitrate, 2, language, isDrc, isVb);
    }

    private static Format aac(String id, int bitrate, boolean isDrc) {
        return audio(id, MimeTypes.AUDIO_AAC, "mp4a.40.2", bitrate, 2, "en", isDrc, false);
    }

    private static Format audio(String id, String mimeType, String codecs, int bitrate, int channels, String language, boolean isDrc,
            boolean isVb) {
        return Format.createAudioSampleFormat(id, mimeType, codecs, bitrate, Format.NO_VALUE, channels, 48_000, null, null, 0, language,
                isDrc, isVb);
    }

    private static PlayerData getData() {
        return PlayerData.instance(RuntimeEnvironment.getApplication());
    }
}
