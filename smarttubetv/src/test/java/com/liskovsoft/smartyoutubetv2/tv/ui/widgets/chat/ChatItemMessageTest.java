package com.liskovsoft.smartyoutubetv2.tv.ui.widgets.chat;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * How a long comment is split into cards (see ChatItemMessage#splitByWidth)
 */
public class ChatItemMessageTest {
    private static final int MAX_WIDTH = 700;

    /**
     * Japanese has no spaces: split at spaces only, it stayed in one piece. Each kana counts twice.
     */
    @Test
    public void cjk_isSplitInsideTheText() {
        String text = repeat("これは日本語のコメントです", 150); // 1950 chars, 3900 wide

        List<String> pieces = ChatItemMessage.splitByWidth(text, MAX_WIDTH);

        assertEquals(6, pieces.size());
        assertEquals(text, String.join("", pieces));

        for (String piece : pieces) {
            assertTrue(piece, ChatItemMessage.width(piece) <= MAX_WIDTH);
        }

        assertEquals(MAX_WIDTH, ChatItemMessage.width(pieces.get(0)));
    }

    /**
     * An emoji is two chars (a surrogate pair): cut between them, it showed as garbage on both cards
     */
    @Test
    public void cjkWithEmoji_isntCutInsideAnEmoji() {
        String text = repeat("あいう😀", 1000);

        List<String> pieces = ChatItemMessage.splitByWidth(text, MAX_WIDTH);

        assertTrue(pieces.size() > 1);
        assertEquals(text, String.join("", pieces));

        for (String piece : pieces) {
            assertFalse(piece, Character.isHighSurrogate(piece.charAt(piece.length() - 1)));
            assertFalse(piece, Character.isLowSurrogate(piece.charAt(0)));
            assertTrue(piece, ChatItemMessage.width(piece) <= MAX_WIDTH);
        }
    }

    /**
     * A few English words before the Japanese: cut at their space, the first card was just "Great video!"
     */
    @Test
    public void earlySpace_doesntMakeATinyPiece() {
        String text = "Great video! " + repeat("日本", 600);

        List<String> pieces = ChatItemMessage.splitByWidth(text, MAX_WIDTH);

        assertTrue(pieces.get(0), pieces.get(0).startsWith("Great video! 日本"));
        // Full but for the room of one more kana (13 + 2 × 343 = 699)
        assertEquals(MAX_WIDTH - 1, ChatItemMessage.width(pieces.get(0)));
        assertEquals(text, String.join("", pieces));
    }

    /**
     * English is still cut at a space, between whole words, the space dropped
     */
    @Test
    public void english_isSplitBetweenWords() {
        String text = repeat("The quick brown fox jumps over the lazy dog. ", 50).trim(); // 2249 chars

        List<String> pieces = ChatItemMessage.splitByWidth(text, MAX_WIDTH);

        assertEquals(4, pieces.size());
        assertEquals(text, String.join(" ", pieces));

        for (String piece : pieces) {
            assertTrue(piece, piece.length() <= MAX_WIDTH);
            assertFalse(piece, piece.startsWith(" ") || piece.endsWith(" "));
        }

        assertTrue(pieces.get(0), pieces.get(0).length() >= MAX_WIDTH / 2);
    }

    @Test
    public void width_countsFullWidthTwice() {
        assertEquals(5, ChatItemMessage.width("Hello"));
        assertEquals(4, ChatItemMessage.width("日本"));
        assertEquals(4, ChatItemMessage.width("한국"));
        assertEquals(2, ChatItemMessage.width("😀"));
    }

    private static String repeat(String text, int times) {
        StringBuilder builder = new StringBuilder();

        for (int i = 0; i < times; i++) {
            builder.append(text);
        }

        return builder.toString();
    }
}
