package com.liskovsoft.smartyoutubetv2.tv.ui.modern.widgets;

import android.app.Activity;
import android.app.Application;
import android.view.LayoutInflater;
import android.view.View;
import android.view.View.MeasureSpec;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.liskovsoft.sharedutils.prefs.GlobalPreferences;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.prefs.AiSListFilterData;
import com.liskovsoft.smartyoutubetv2.tv.R;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import static org.junit.Assert.assertEquals;

/**
 * AiSList's mark may come after the card is shown (see AiSListLookups): it moves and resizes nothing, and the card looks as one that
 * came with it
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w960dp-h540dp-mdpi")
// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ModernVideoCardMarksTest {
    private static final int WIDTH = 297;
    private static final int THUMB_HEIGHT = 167;
    private static final int[] VIEWS = {R.id.modern_card_thumb_frame, R.id.modern_card_title, R.id.modern_card_line1,
            R.id.modern_card_line2_container};
    private Activity mActivity;

    @Before
    public void setUp() {
        mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        mActivity.setTheme(R.style.Theme_Modern);
        GlobalPreferences.instance(mActivity);
    }

    @Test
    public void lateMarkOfAVideoMovesNothing() {
        assertLateMark("Channel \u2022 5K views \u2022 3 weeks ago", getMark() + " \u2022 Channel", "5K views \u2022 3 weeks ago");
    }

    /**
     * It has no channel, so no first line: a mark on a line of its own would push its views down
     */
    @Test
    public void lateMarkOfAShortMovesNothing() {
        assertLateMark("5K views", "", getMark() + " \u2022 5K views");
    }

    private String getMark() {
        return mActivity.getString(R.string.aislist_mark);
    }

    private void assertLateMark(String secondTitle, String markedLine1, String markedLine2) {
        Video video = new Video();
        video.videoId = "video";
        video.title = "Title";
        video.secondTitle = secondTitle;
        ModernVideoCard card = createCard(video);
        String before = getBounds(card);

        video.aiMarkList = AiSListFilterData.LIST_BLOCKLIST;
        card.bindMarks(video);
        layout(card);

        assertEquals(before, getBounds(card));
        assertEquals(markedLine1, getText(card, R.id.modern_card_line1));
        assertEquals(markedLine2, getText(card, R.id.modern_card_line2));

        ModernVideoCard marked = createCard(video);
        assertEquals(before, getBounds(marked));
        assertEquals(markedLine1, getText(marked, R.id.modern_card_line1));
        assertEquals(markedLine2, getText(marked, R.id.modern_card_line2));
    }

    private ModernVideoCard createCard(Video video) {
        ModernVideoCard card = (ModernVideoCard) LayoutInflater.from(mActivity).inflate(R.layout.modern_video_card, new FrameLayout(mActivity), false);
        card.bind(video);
        card.setThumbSize(WIDTH, THUMB_HEIGHT);
        layout(card);

        return card;
    }

    private static void layout(View card) {
        card.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        card.layout(0, 0, card.getMeasuredWidth(), card.getMeasuredHeight());
    }

    /**
     * Of the card and of each view of it that shows
     */
    private static String getBounds(View card) {
        StringBuilder result = new StringBuilder(card.getWidth() + "x" + card.getHeight());

        for (int id : VIEWS) {
            View view = card.findViewById(id);
            result.append(' ').append(view.getVisibility() == View.VISIBLE ?
                    view.getLeft() + "," + view.getTop() + "-" + view.getRight() + "," + view.getBottom() : "none");
        }

        return result.toString();
    }

    private static String getText(View card, int id) {
        return ((TextView) card.findViewById(id)).getText().toString();
    }
}
