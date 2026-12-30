package com.liskovsoft.smartyoutubetv2.common.utils;

import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;

import com.liskovsoft.googlecommon.common.helpers.ServiceHelper;
import com.liskovsoft.googlecommon.common.helpers.YouTubeHelper;
import com.liskovsoft.sharedutils.helpers.Helpers;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.text.Bidi;
import java.util.Locale;

import static org.junit.Assert.assertEquals;

/**
 * The counts of the player's info line are next to their own symbols, as they're seen on the screen, in either direction
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class InfoLineTest {
    private static final String COMMENTS = "\uD83D\uDCAC";
    private Locale mLocale;

    @Before
    public void setUp() {
        mLocale = Locale.getDefault();
    }

    @After
    public void tearDown() {
        Locale.setDefault(mLocale);
    }

    @Test
    public void english_noMarks() {
        Locale.setDefault(Locale.ENGLISH);
        assertEquals("Blender • 23M views • 111.1K\u00A0👍 • 18.8K\u00A0👎 • 5.2K\u00A0💬 • 1.26M\u00A0subscribers",
                line("23M views", "111.1K", "18.8K", "5.2K", "1.26M\u00A0subscribers").toString());
    }

    /**
     * The counts of the likes are the app's own, with nothing around them. YouTube puts marks around the one of the comments.
     */
    @Test
    public void hebrew_eachCountByItsSymbol() {
        Locale.setDefault(new Locale("iw"));
        assertEquals("מנויים 1.26M • 💬 5.2K • 👎 18.8K • 👍 111.1K • צפיות 23M • Blender",
                seen(line("\u202B23M\u200F\u202C צפיות", "111.1K", "18.8K", "\u202B5.2K\u200F\u202C", "\u202B1.26M\u200F\u202C\u00A0מנויים")));
    }

    /**
     * The count of the comments starts with digits alone here, which go along with a latin letter before them
     */
    @Test
    public void arabic_eachCountByItsSymbol() {
        Locale.setDefault(new Locale("ar"));
        assertEquals("مشترك مليون 1.26 • 💬 ألف 5.2 • 👎 18.8K • 👍 111.1K • مشاهدة مليون 23 • Blender",
                seen(line("23 مليون مشاهدة", "111.1K", "18.8K", "5.2 ألف", "1.26 مليون مشترك")));
    }

    /**
     * Android can draw the letter at the other side of Arabic digits when they're two runs of text, so they have to be one
     */
    @Test
    public void arabicDigits_oneRunWithTheirLetter() {
        for (String language : new String[] {"ar", "fa"}) {
            Locale.setDefault(new Locale(language));

            for (String count : new String[] {"\u0661\u0661\u0661\u066B\u0661K", "\u06F1\u06F1\u06F1\u066B\u06F1K", "111.1K"}) {
                String line = InfoLine.addCount(YouTubeHelper.createInfo("Blender", "2014"), count, Helpers.THUMB_UP).toString();
                Bidi bidi = new Bidi(line, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT);
                int start = line.indexOf(count);

                for (int i = 1; i < count.length(); i++) {
                    assertEquals(count, bidi.getLevelAt(start), bidi.getLevelAt(start + i));
                }
            }
        }
    }

    @Test
    public void countWithSpace_keptInOnePiece() {
        Locale.setDefault(new Locale("ru"));
        assertEquals("Blender • 1,1\u00A0тыс.\u00A0👍", InfoLine.addCount("Blender", "1,1 тыс.", Helpers.THUMB_UP).toString());
    }

    @Test
    public void colorIsKept() {
        Locale.setDefault(new Locale("iw"));
        SpannableString live = new SpannableString("LIVE");
        live.setSpan(new ForegroundColorSpan(0xFFFF0000), 0, live.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        Spanned line = (Spanned) InfoLine.add("Blender", live);
        ForegroundColorSpan[] spans = line.getSpans(0, line.length(), ForegroundColorSpan.class);

        assertEquals(1, spans.length);
        assertEquals("LIVE", line.subSequence(line.getSpanStart(spans[0]), line.getSpanEnd(spans[0])).toString());
    }

    private static CharSequence line(String views, String likes, String dislikes, String comments, String subscribers) {
        CharSequence line = YouTubeHelper.createInfo("Blender", views);
        line = InfoLine.addCount(line, likes, Helpers.THUMB_UP);
        line = InfoLine.addCount(line, dislikes, Helpers.THUMB_DOWN);
        line = InfoLine.addCount(line, comments, COMMENTS);
        return InfoLine.add(line, subscribers);
    }

    /**
     * The line from left to right on the screen, the letters of each word in the order they're read
     */
    private static String seen(CharSequence line) {
        String text = line.toString();
        Bidi bidi = new Bidi(text, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT);
        int[] starts = new int[text.length()];
        int count = 0;

        // A word or a space each, all of one level
        for (int i = 0; i < text.length(); i++) {
            if (i == 0 || isSpace(text.charAt(i)) || isSpace(text.charAt(i - 1)) || bidi.getLevelAt(i) != bidi.getLevelAt(i - 1)) {
                starts[count++] = i;
            }
        }

        byte[] levels = new byte[count];
        String[] words = new String[count];

        for (int i = 0; i < count; i++) {
            levels[i] = (byte) bidi.getLevelAt(starts[i]);
            words[i] = text.substring(starts[i], i + 1 < count ? starts[i + 1] : text.length());
        }

        Bidi.reorderVisually(levels, 0, words, 0, count);
        return ServiceHelper.removeDirectionMarks(String.join("", words)).replace('\u00A0', ' ');
    }

    private static boolean isSpace(char c) {
        return c == ' ' || c == '\u00A0';
    }
}
