package com.liskovsoft.smartyoutubetv2.common.exoplayer.other;

import com.google.android.exoplayer2.C;
import com.google.android.exoplayer2.ExoPlaybackException;
import com.google.android.exoplayer2.Format;
import com.google.android.exoplayer2.FormatHolder;
import com.google.android.exoplayer2.RendererConfiguration;
import com.google.android.exoplayer2.decoder.DecoderInputBuffer;
import com.google.android.exoplayer2.source.SampleStream;
import com.google.android.exoplayer2.text.Cue;
import com.google.android.exoplayer2.text.Subtitle;
import com.google.android.exoplayer2.text.SubtitleDecoderException;
import com.google.android.exoplayer2.text.TextRenderer;
import com.google.android.exoplayer2.util.MimeTypes;
import com.google.android.exoplayer2.util.Util;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * A second subtitle track shown under the first (issue yuliskov/SmartTube#6635): one subtitle of both, the second's cues marked
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SecondSubtitlesTest {
    private static final String ENGLISH =
            "WEBVTT\n\n"
                    + "00:00:01.000 --> 00:00:03.000\nHello there.\n\n"
                    + "00:00:05.000 --> 00:00:07.000\nHow are you?\n\n";
    // A cue of its own between the first's: from 4 s, while the first shows nothing
    private static final String GERMAN =
            "WEBVTT\n\n"
                    + "00:00:01.000 --> 00:00:03.000\nHallo.\n\n"
                    + "00:00:04.000 --> 00:00:07.000\nWie geht es dir?\n\n";

    @Test
    public void merged_hasTheEventsOfBoth_eachOnce() throws Exception {
        SecondSubtitles.Merged merged = new SecondSubtitles.Merged(decode(ENGLISH), decode(GERMAN));

        assertEquals(Arrays.asList(1_000_000L, 3_000_000L, 4_000_000L, 5_000_000L, 7_000_000L), eventTimesOf(merged));
        assertEquals(2, merged.getNextEventTimeIndex(3_500_000));
        assertEquals(C.INDEX_UNSET, merged.getNextEventTimeIndex(7_000_000));
    }

    @Test
    public void merged_cuesAreTheFirstsThenTheSeconds() throws Exception {
        SecondSubtitles.Merged merged = new SecondSubtitles.Merged(decode(ENGLISH), decode(GERMAN));
        List<Cue> first = new ArrayList<>();
        List<Cue> second = new ArrayList<>();
        SecondSubtitles.split(merged.getCues(2_000_000), first, second);

        assertEquals(Arrays.asList("Hello there."), textsOf(first));
        assertEquals(Arrays.asList("Hallo."), textsOf(second));
    }

    @Test
    public void merged_showsTheSecondAlone_whileTheFirstShowsNothing() throws Exception {
        SecondSubtitles.Merged merged = new SecondSubtitles.Merged(decode(ENGLISH), decode(GERMAN));
        List<Cue> cues = merged.getCues(4_500_000);

        assertEquals(1, cues.size());
        assertTrue(cues.get(0) instanceof SecondSubtitles.SecondCue);
        // Whatever reads the cues without knowing of the second shows its text
        assertEquals("Wie geht es dir?", cues.get(0).text.toString());
    }

    @Test
    public void merged_withoutSecondCues_givesTheFirstsAsTheyAre() throws Exception {
        Subtitle english = decode(ENGLISH);
        SecondSubtitles.Merged merged = new SecondSubtitles.Merged(english, decode(GERMAN));

        assertEquals(textsOf(english.getCues(8_000_000)), textsOf(merged.getCues(8_000_000)));
        assertTrue(merged.getCues(0).isEmpty());
    }

    @Test(expected = SubtitleDecoderException.class)
    public void decode_ofAFileThatIsntSubtitles_fails() throws Exception {
        SecondSubtitles.decode(Util.getUtf8Bytes("<html></html>"), "text/html");
    }

    /**
     * Through the player's text renderer: the second's events show too, the first's alone again once it's gone
     */
    @Test
    public void renderer_showsTheSecondUnderTheFirst_tillItsGone() throws Exception {
        SentenceSubtitles subtitles = new SentenceSubtitles(RuntimeEnvironment.application);
        List<List<Cue>> outputs = new ArrayList<>();
        TextRenderer renderer = subtitles.createRenderer(outputs::add, null);
        subtitles.setSecond(decode(GERMAN));
        Format format = Format.createTextContainerFormat(null, null, MimeTypes.TEXT_VTT, MimeTypes.TEXT_VTT, null, Format.NO_VALUE, 0, 0,
                "en");
        renderer.enable(RendererConfiguration.DEFAULT, new Format[] {format}, new FileStream(format, Util.getUtf8Bytes(ENGLISH)), 0,
                false, 0);
        renderer.setCurrentStreamFinal();
        renderer.start();

        List<Cue> shown = renderUntilShown(renderer, outputs, 2_000_000);
        List<Cue> first = new ArrayList<>();
        List<Cue> second = new ArrayList<>();
        SecondSubtitles.split(shown, first, second);
        assertEquals(Arrays.asList("Hello there."), textsOf(first));
        assertEquals(Arrays.asList("Hallo."), textsOf(second));

        // The second's own event
        outputs.clear();
        renderer.render(4_500_000, 0);
        assertEquals(1, outputs.size());
        assertEquals(Arrays.asList("Wie geht es dir?"), textsOf(outputs.get(0)));
        assertTrue(outputs.get(0).get(0) instanceof SecondSubtitles.SecondCue);

        // Gone (with no player, at once): the subtitle's shown again as its events are now
        subtitles.setSecond(null);
        outputs.clear();
        renderer.handleMessage(TextRenderer.MSG_REFRESH, null);
        renderer.render(4_500_000, 0);
        assertEquals(1, outputs.size());
        assertTrue(outputs.get(0).isEmpty());

        outputs.clear();
        renderer.render(5_500_000, 0);
        assertEquals(1, outputs.size());
        assertEquals(Arrays.asList("How are you?"), textsOf(outputs.get(0)));
        assertFalse(outputs.get(0).get(0) instanceof SecondSubtitles.SecondCue);
    }

    @Test
    public void split_givesTheSecondsAsTheyWere() throws Exception {
        Cue second = decode(GERMAN).getCues(2_000_000).get(0);
        Cue first = new Cue("Hello there.");
        List<Cue> firsts = new ArrayList<>();
        List<Cue> seconds = new ArrayList<>();
        SecondSubtitles.split(Arrays.asList(first, new SecondSubtitles.SecondCue(second)), firsts, seconds);

        assertEquals(1, firsts.size());
        assertSame(first, firsts.get(0));
        assertEquals(1, seconds.size());
        assertSame(second, seconds.get(0));
    }

    /**
     * The cues shown once the file's decoded: the renderer shows none first, as it's enabled
     */
    private static List<Cue> renderUntilShown(TextRenderer renderer, List<List<Cue>> outputs, long positionUs) throws Exception {
        // The decoder has a thread of its own
        for (int i = 0; i < 400 && !isShown(outputs); i++) {
            renderer.render(positionUs, 0);

            if (!isShown(outputs)) {
                Thread.sleep(5);
            }
        }

        if (!isShown(outputs)) {
            throw new AssertionError("Not shown");
        }

        return outputs.get(outputs.size() - 1);
    }

    private static boolean isShown(List<List<Cue>> outputs) {
        return !outputs.isEmpty() && !outputs.get(outputs.size() - 1).isEmpty();
    }

    private static Subtitle decode(String webvtt) throws SubtitleDecoderException {
        return SecondSubtitles.decode(Util.getUtf8Bytes(webvtt), MimeTypes.TEXT_VTT);
    }

    private static List<Long> eventTimesOf(Subtitle subtitle) {
        List<Long> times = new ArrayList<>();

        for (int i = 0; i < subtitle.getEventTimeCount(); i++) {
            times.add(subtitle.getEventTime(i));
        }

        return times;
    }

    private static List<String> textsOf(List<Cue> cues) {
        List<String> texts = new ArrayList<>();

        for (Cue cue : cues) {
            texts.add(String.valueOf(cue.text));
        }

        return texts;
    }

    /**
     * A whole subtitle file, as a video's comes: its format, the file as one sample, then its end
     */
    private static final class FileStream implements SampleStream {
        private final Format mFormat;
        private final byte[] mData;
        private int mRead;

        private FileStream(Format format, byte[] data) {
            mFormat = format;
            mData = data;
        }

        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public void maybeThrowError() {
        }

        @Override
        public int readData(FormatHolder formatHolder, DecoderInputBuffer buffer, boolean formatRequired) {
            if (formatRequired || mRead == 0) {
                formatHolder.format = mFormat;
                mRead = Math.max(mRead, 1);
                return C.RESULT_FORMAT_READ;
            }

            if (mRead == 1) {
                buffer.ensureSpaceForWrite(mData.length);
                buffer.data.put(mData);
                buffer.timeUs = 0;
                buffer.setFlags(C.BUFFER_FLAG_KEY_FRAME);
                mRead = 2;
                return C.RESULT_BUFFER_READ;
            }

            buffer.setFlags(C.BUFFER_FLAG_END_OF_STREAM);
            return C.RESULT_BUFFER_READ;
        }

        @Override
        public int skipData(long positionUs) {
            return 0;
        }
    }
}
