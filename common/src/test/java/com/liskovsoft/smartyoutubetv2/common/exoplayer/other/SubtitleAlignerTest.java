package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import com.google.android.exoplayer2.text.Cue;
import com.google.android.exoplayer2.text.Subtitle;
import com.google.android.exoplayer2.util.MimeTypes;
import com.google.android.exoplayer2.util.Util;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * A translation put in step with the first subtitles. The translations are as YouTube pours them over the original's cues: its
 * times, its words moved (Rick Astley's French on 2026-12-14: "et ne te ferai jamais de mal ♪ ♪ Je ne").
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SubtitleAlignerTest {
    private static final String SONG =
            "WEBVTT\n\n"
                    + "00:00:01.000 --> 00:00:03.000\n♪ Never gonna give you up ♪\n\n"
                    + "00:00:03.000 --> 00:00:05.000\n♪ Never gonna let you down ♪\n\n"
                    + "00:00:05.000 --> 00:00:08.000\n♪ Never gonna run around\nand desert you ♪\n\n"
                    + "00:00:08.000 --> 00:00:10.000\n♪ Never gonna make you cry ♪\n\n"
                    + "00:00:10.000 --> 00:00:12.000\n♪ Never gonna say goodbye ♪\n\n";
    private static final String SONG_FR =
            "WEBVTT\n\n"
                    + "00:00:01.000 --> 00:00:03.000\n♪ Je ne t'abandonnerai jamais ♪ ♪ Je ne te\n\n"
                    + "00:00:03.000 --> 00:00:05.000\nlaisserai jamais tomber ♪ ♪ Je ne te trahirai\n\n"
                    + "00:00:05.000 --> 00:00:08.000\njamais ♪ ♪ Je ne te ferai jamais pleurer ♪ ♪ Je\n\n"
                    + "00:00:08.000 --> 00:00:10.000\nne te dirai jamais adieu ♪\n\n"
                    + "00:00:10.000 --> 00:00:12.000\n♪\n\n";
    private static final String TALK =
            "WEBVTT\n\n"
                    + "00:00:00.000 --> 00:00:02.000\nSo I want to talk\n\n"
                    + "00:00:02.000 --> 00:00:04.000\nabout procrastination today.\n\n"
                    + "00:00:04.000 --> 00:00:06.000\nIt is a big problem for many people\n\n"
                    + "00:00:06.000 --> 00:00:09.000\naround the world, and honestly I am one of them, as you will see.\n\n"
                    + "00:00:09.000 --> 00:00:11.000\nThank you.\n\n";
    private static final String TALK_FR =
            "WEBVTT\n\n"
                    + "00:00:00.000 --> 00:00:02.000\nJe veux donc parler de la\n\n"
                    + "00:00:02.000 --> 00:00:04.000\nprocrastination aujourd'hui. C'est un gros\n\n"
                    + "00:00:04.000 --> 00:00:06.000\nproblème pour beaucoup de gens dans le monde, et honnêtement j'en\n\n"
                    + "00:00:06.000 --> 00:00:09.000\nfais partie, comme vous le verrez. Merci\n\n"
                    + "00:00:09.000 --> 00:00:11.000\n.\n\n";
    // Automatic captions: no punctuation, lines rolling
    private static final String AUTOMATIC =
            "WEBVTT\n\n"
                    + "00:00:00.000 --> 00:00:02.000\nso I want to talk\n\n"
                    + "00:00:02.000 --> 00:00:02.010\nso I want to talk\n\n"
                    + "00:00:02.010 --> 00:00:04.000\nso I want to talk\nabout procrastination today it\n\n"
                    + "00:00:04.000 --> 00:00:04.010\nabout procrastination today it\n\n"
                    + "00:00:04.010 --> 00:00:06.000\nabout procrastination today it\nis a big problem for many people\n\n";
    private static final String AUTOMATIC_FR =
            "WEBVTT\n\n"
                    + "00:00:00.000 --> 00:00:02.000\ndonc je veux parler\n\n"
                    + "00:00:02.010 --> 00:00:04.000\nde la procrastination aujourd'hui c'est\n\n"
                    + "00:00:04.010 --> 00:00:06.000\nun gros problème pour beaucoup de gens\n\n";

    @Test
    public void songLines_eachUnderItsOriginal() throws Exception {
        Subtitle aligned = SubtitleAligner.align(decode(SONG), decode(SONG_FR), false);

        assertNotNull(aligned);
        assertEquals("♪ Je ne t'abandonnerai jamais ♪", textAt(aligned, 2_000_000));
        assertEquals("♪ Je ne te laisserai jamais tomber ♪", textAt(aligned, 4_000_000));
        assertEquals("♪ Je ne te trahirai jamais ♪", textAt(aligned, 6_500_000));
        assertEquals("♪ Je ne te ferai jamais pleurer ♪", textAt(aligned, 9_000_000));
        assertEquals("♪ Je ne te dirai jamais adieu ♪", textAt(aligned, 11_000_000));
    }

    @Test
    public void talkSentences_endWithTheOriginals() throws Exception {
        Subtitle aligned = SubtitleAligner.align(decode(TALK), decode(TALK_FR), false);

        assertNotNull(aligned);
        // The first sentence over both of its cues, whole: short enough
        assertEquals("Je veux donc parler de la procrastination aujourd'hui.", textAt(aligned, 1_000_000));
        assertEquals("Je veux donc parler de la procrastination aujourd'hui.", textAt(aligned, 3_900_000));
        assertEquals("Merci .", textAt(aligned, 10_000_000));
    }

    /**
     * A long sentence over the original's cues, by their share of its text: its end with the original's
     */
    @Test
    public void longSentence_spreadOverTheOriginalsCues() throws Exception {
        Subtitle aligned = SubtitleAligner.align(decode(TALK), decode(TALK_FR), false);

        assertNotNull(aligned);
        String first = textAt(aligned, 5_000_000);
        String second = textAt(aligned, 8_000_000);
        assertTrue(first, first.startsWith("C'est un gros problème"));
        assertTrue(second, second.endsWith("comme vous le verrez."));
        assertEquals("C'est un gros problème pour beaucoup de gens dans le monde, et honnêtement j'en fais partie, comme vous le verrez.",
                first + " " + second);
    }

    @Test
    public void unpunctuatedAutomaticCaptions_leftAsTheyCame() throws Exception {
        assertNull(SubtitleAligner.align(decode(AUTOMATIC), decode(AUTOMATIC_FR), true));
    }

    @Test
    public void rollingLines_readOnce() throws Exception {
        List<SubtitleAligner.Segment> segments = SubtitleAligner.segments(decode(AUTOMATIC), true);
        List<String> texts = new ArrayList<>();

        for (SubtitleAligner.Segment segment : segments) {
            texts.add(segment.text);
        }

        assertEquals(Arrays.asList("so I want to talk", "about procrastination today it", "is a big problem for many people"), texts);
    }

    @Test
    public void sameLengths_pairedOneToOne() {
        List<int[][]> groups = SubtitleAligner.pair(new int[] {20, 30, 25, 40}, new int[] {22, 33, 27, 44});

        assertNotNull(groups);
        assertEquals(4, groups.size());

        for (int i = 0; i < 4; i++) {
            assertEquals(1, groups.get(i)[0].length);
            assertEquals(i, groups.get(i)[0][0]);
            assertEquals(i, groups.get(i)[1][0]);
        }
    }

    /**
     * A sentence translated as two (or a note dropped): one original unit with two of the translation's, the others one to one
     */
    @Test
    public void oneSplitInTwo_pairedWithBoth() {
        List<int[][]> groups = SubtitleAligner.pair(new int[] {20, 60, 25}, new int[] {21, 30, 32, 26});

        assertNotNull(groups);
        assertEquals(3, groups.size());
        assertEquals(Arrays.toString(new int[] {1}), Arrays.toString(groups.get(1)[0]));
        assertEquals(Arrays.toString(new int[] {1, 2}), Arrays.toString(groups.get(1)[1]));
    }

    /**
     * Thousands of sentences, not a square of costs: a 3 hour talk
     */
    @Test
    public void longTalk_pairedInTheBand() {
        int[] a = new int[6000];
        int[] b = new int[6100];
        Arrays.fill(a, 60);
        Arrays.fill(b, 59);

        assertNotNull(SubtitleAligner.pair(a, b));
    }

    /**
     * A TED talk's own translation that starts 8.5 s early: shown under its original, its cues as its translator made them
     */
    @Test
    public void ownCaptions_offByOneTime_shiftedIntoStep() throws Exception {
        Subtitle shifted = SubtitleAligner.shift(decode(captions("Sentence", 10_000, 731)), decode(captions("Phrase", 1_500, 731)), false);

        assertNotNull(shifted);
        assertEquals("Phrase 1", textAt(shifted, 10_500_000));
        // The second cue of both: from 10 s + 1.5 s + 731 ms
        assertEquals("Phrase 2", textAt(shifted, 12_500_000));
        assertNull(textAt(shifted, 9_000_000));
    }

    @Test
    public void ownCaptions_inStep_leftAsTheyCame() throws Exception {
        assertNull(SubtitleAligner.shift(decode(captions("Sentence", 10_000, 731)), decode(captions("Phrase", 10_000, 731)), false));
    }

    /**
     * Cut into cues otherwise by their translator (Kurzgesagt's): no one time puts them in step, they're left as they came
     */
    @Test
    public void ownCaptions_cutOtherwise_leftAsTheyCame() throws Exception {
        assertNull(SubtitleAligner.shift(decode(captions("Sentence", 10_000, 731)), decode(captions("Phrase", 10_000, 997)), false));
    }

    @Test
    public void units_byNotes_andBySentences() {
        assertEquals(2, SubtitleAligner.units("♪ Je ne t'abandonnerai jamais ♪ ♪ Je ne te ♪", true).size());
        assertEquals(4, SubtitleAligner.units("Hallo. Wie geht's? Գիտեմ։ گفت؟", false).size());
        assertEquals(0, SubtitleAligner.units("♪ ♪ ♪", true).size());
    }

    /**
     * 30 cues of uneven lengths, as people's captions are ("Phrase 1", "Phrase 2"...): each 1.5 s and a part of 2.5 s the step
     * picks
     */
    private static String captions(String word, long startMs, int step) {
        StringBuilder webvtt = new StringBuilder("WEBVTT\n\n");
        long timeMs = startMs;

        for (int i = 1; i <= 30; i++) {
            long endMs = timeMs + 1500 + (long) i * step % 2500;
            webvtt.append(timestamp(timeMs)).append(" --> ").append(timestamp(endMs)).append('\n')
                    .append(word).append(' ').append(i).append("\n\n");
            timeMs = endMs;
        }

        return webvtt.toString();
    }

    private static String timestamp(long ms) {
        return String.format(Locale.ROOT, "%02d:%02d:%02d.%03d", ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, ms % 1000);
    }

    private static Subtitle decode(String webvtt) throws Exception {
        return SecondSubtitles.decode(Util.getUtf8Bytes(webvtt), MimeTypes.TEXT_VTT);
    }

    private static String textAt(Subtitle subtitle, long timeUs) {
        List<Cue> cues = subtitle.getCues(timeUs);
        return cues.isEmpty() ? null : String.valueOf(cues.get(0).text);
    }
}
