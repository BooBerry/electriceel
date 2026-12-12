package com.liskovsoft.smartyoutubetv2.tv.ui.widgets.chat;

import android.content.Context;
import android.text.TextUtils;

import com.liskovsoft.mediaserviceinterfaces.data.ChatItem;
import com.liskovsoft.mediaserviceinterfaces.data.CommentItem;
import com.liskovsoft.sharedutils.helpers.Helpers;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.googlecommon.common.helpers.ServiceHelper;
import com.stfalcon.chatkit.commons.models.IMessage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;

public class ChatItemMessage implements IMessage {
    private static final int MAX_LENGTH = 700;
    private static final int LINE_LENGTH = 30;
    private String mId;
    private CharSequence mText;
    private ChatItemAuthor mAuthor;
    private Date mCreatedAt;
    private CommentItem mCommentItem;

    public static ChatItemMessage from(ChatItem chatItem) {
        ChatItemMessage message = new ChatItemMessage();
        message.mId = chatItem.getId();
        if (chatItem.getMessage() != null && !chatItem.getMessage().trim().isEmpty()) {
            message.mText = TextUtils.concat(Utils.bold(chatItem.getAuthorName()), ": ", chatItem.getMessage());
        }
        message.mAuthor = ChatItemAuthor.from(chatItem);
        message.mCreatedAt = new Date();

        return message;
    }

    public static ChatItemMessage from(Context context, CommentItem commentItem) {
        ChatItemMessage message = new ChatItemMessage();
        message.mId = commentItem.getId();
        if (commentItem.getMessage() != null && !commentItem.getMessage().trim().isEmpty()) {
            CharSequence header = ServiceHelper.combineItems(
                    " " + Video.TERTIARY_TEXT_DELIM + " ",
                    commentItem.getAuthorName(),
                    commentItem.getLikeCount() != null ? String.format("%s %s", commentItem.getLikeCount(), Helpers.THUMB_UP) : null,
                    commentItem.getPublishedDate(),
                    commentItem.getReplyCount(),
                    commentItem.isLiked() ? String.format("(%s)", context.getString(R.string.you_liked)) : null);
            message.mText = TextUtils.concat(Utils.bold(header), "\n", Utils.createSmallNewLine(), commentItem.getMessage());
        }
        message.mAuthor = ChatItemAuthor.from(commentItem);
        message.mCreatedAt = new Date();
        message.mCommentItem = commentItem;

        return message;
    }

    public static List<ChatItemMessage> fromSplit(Context context, CommentItem commentItem) {
        if (shouldSplit(commentItem)) {
            List<String> comments = splitByWidth(commentItem.getMessage(), getRealMaxLen(commentItem.getMessage()));
            List<ChatItemMessage> result = new ArrayList<>();
            for (int i = 0; i < comments.size(); i++) {
                String prefix = i > 0 ? "..." : "";
                String postfix = i < (comments.size() - 1) ? "..." : "";
                String comment = prefix + comments.get(i) + postfix;
                result.add(from(context, new CommentItem() {
                    public String getId() {
                        return String.valueOf(comment.hashCode());
                    }

                    public String getMessage() {
                        return comment;
                    }

                    public String getAuthorName() {
                        return commentItem.getAuthorName();
                    }

                    public String getAuthorPhoto() {
                        return commentItem.getAuthorPhoto();
                    }

                    public String getPublishedDate() {
                        return commentItem.getPublishedDate();
                    }

                    public String getNestedCommentsKey() {
                        return commentItem.getNestedCommentsKey();
                    }

                    public boolean isLiked() {
                        return commentItem.isLiked();
                    }

                    public String getLikeCount() {
                        return commentItem.getLikeCount();
                    }

                    public String getReplyCount() {
                        return commentItem.getReplyCount();
                    }

                    @Override
                    public boolean isEmpty() {
                        return commentItem.isEmpty();
                    }
                }));
            }
            return result;
        }

        return Collections.singletonList(from(context, commentItem));
    }

    public static boolean shouldSplit(CommentItem commentItem) {
        return commentItem != null && commentItem.getMessage() != null && width(commentItem.getMessage()) > getRealMaxLen(commentItem.getMessage());
    }

    /**
     * How much of the text fits a card, in display width (see {@link #width}): each line of it takes at least a line of the card
     */
    private static int getRealMaxLen(String text) {
        if (text == null) {
            return -1;
        }

        String[] split = text.split("\n");

        if (split.length == 1) {
            return MAX_LENGTH;
        }

        int realCount = 0;
        int fakeCount = 0;

        for (String line : split) {
            int lineWidth = width(line);
            int lines = Math.max(1, (lineWidth + LINE_LENGTH - 1) / LINE_LENGTH);
            realCount += lineWidth;
            fakeCount += lines * LINE_LENGTH;

            if (fakeCount > MAX_LENGTH) {
                return realCount;
            }
        }

        return MAX_LENGTH;
    }

    /**
     * Display width: CJK (Chinese, Japanese, Korean) and other full-width characters take about twice the room of Latin ones. Counted
     * in characters, a Japanese comment that fit the limit didn't fit its card.
     */
    static int width(CharSequence text) {
        return width(text, 0, text.length());
    }

    private static int width(CharSequence text, int start, int end) {
        int result = 0;

        for (int i = start; i < end; ) {
            int codePoint = Character.codePointAt(text, i);
            result += width(codePoint);
            i += Character.charCount(codePoint);
        }

        return result;
    }

    private static int width(int codePoint) {
        return isWide(codePoint) ? 2 : 1;
    }

    private static boolean isWide(int codePoint) {
        return (codePoint >= 0x1100 && codePoint <= 0x115F) // Hangul Jamo
                || (codePoint >= 0x2E80 && codePoint <= 0xA4CF) // CJK radicals and symbols, Hiragana, Katakana, Bopomofo, ideographs, Yi
                || (codePoint >= 0xAC00 && codePoint <= 0xD7A3) // Hangul syllables
                || (codePoint >= 0xF900 && codePoint <= 0xFAFF) // CJK compatibility ideographs
                || (codePoint >= 0xFE30 && codePoint <= 0xFE4F) // CJK compatibility forms
                || (codePoint >= 0xFF00 && codePoint <= 0xFF60) // Full-width forms
                || (codePoint >= 0xFFE0 && codePoint <= 0xFFE6) // Full-width signs
                || codePoint > 0xFFFF; // Emoji and the CJK ideographs beyond the BMP
    }

    /**
     * Pieces of at most maxWidth (see {@link #width}). A piece ends at its last space when that's in its latter half; otherwise it's cut
     * inside the text, as CJK has no spaces (split at spaces only, a Japanese comment stayed in one piece), and an early space (e.g.
     * "Great video! " before the Japanese) made a piece of a few words. Never inside a character: an emoji cut in two showed as garbage.
     */
    static List<String> splitByWidth(String text, int maxWidth) {
        List<String> result = new ArrayList<>();

        if (maxWidth <= 0) {
            result.add(text);
            return result;
        }

        int length = text.length();
        int start = 0;

        while (start < length) {
            // The end of the longest piece that fits, at least one character
            int end = start;
            int pieceWidth = 0;

            while (end < length) {
                int codePoint = text.codePointAt(end);
                int codePointWidth = width(codePoint);

                if (end > start && pieceWidth + codePointWidth > maxWidth) {
                    break;
                }

                pieceWidth += codePointWidth;
                end += Character.charCount(codePoint);
            }

            if (end >= length) {
                result.add(text.substring(start));
                break;
            }

            int next = end;

            if (!Character.isWhitespace(text.charAt(end))) {
                int space = lastSpace(text, start, end);

                if (space != -1 && width(text, start, space) >= maxWidth / 2) {
                    end = space;
                    next = space;
                }
            }

            result.add(text.substring(start, end));

            // The next piece starts at a word, not at the spaces between
            while (next < length && Character.isWhitespace(text.charAt(next))) {
                next++;
            }

            start = next;
        }

        return result;
    }

    /**
     * Of a space (a line end too) in text from start to end, -1 for none. Spaces are never half of an emoji, so the chars are scanned.
     */
    private static int lastSpace(String text, int start, int end) {
        for (int i = end - 1; i > start; i--) {
            if (Character.isWhitespace(text.charAt(i))) {
                return i;
            }
        }

        return -1;
    }

    @Override
    public String getId() {
        return mId;
    }

    @Override
    public CharSequence getText() {
        return mText;
    }

    @Override
    public ChatItemAuthor getUser() {
        return mAuthor;
    }

    @Override
    public Date getCreatedAt() {
        return mCreatedAt;
    }

    public CommentItem getCommentItem() {
        return mCommentItem;
    }
}
