package com.liskovsoft.smartyoutubetv2.common.exoplayer.selector;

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
        TrackGroup[] groups = new TrackGroup[formats.length];

        for (int i = 0; i < formats.length; i++) {
            groups[i] = new TrackGroup(formats[i]);
        }

        TrackSelectorManager manager = new TrackSelectorManager(RuntimeEnvironment.getApplication());
        getData().setFormat(FormatItem.AUDIO_AUTO_QUALITY);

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
