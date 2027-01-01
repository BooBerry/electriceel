package com.liskovsoft.smartyoutubetv2.tv.ui.modern.browse;

import android.app.Activity;
import android.app.Application;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;

import androidx.leanback.widget.ArrayObjectAdapter;
import androidx.leanback.widget.BaseGridView;
import androidx.leanback.widget.HorizontalGridView;
import androidx.leanback.widget.ItemBridgeAdapter;
import androidx.leanback.widget.Presenter;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

/**
 * A row of the hybrid skin whose cards go or show again (e.g. a watched video hidden once the player is closed): it stays where it was
 * scrolled to, and the card that takes the focus is on the same pixels as the one that's gone (see GridLayoutManager.keepSelectedInPlace)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w960dp-h540dp-mdpi")
// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
public class RowKeepsPlaceTest {
    private static final int CARD_WIDTH = 200;
    // Three cards and a half
    private static final int ROW_WIDTH = 700;
    private static final int CARDS = 30;
    // The row is scrolled to show it, at its end
    private static final int SELECTED = 12;
    private HorizontalGridView mRow;
    private ArrayObjectAdapter mCards;

    @Before
    public void setUp() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        mCards = new ArrayObjectAdapter(new CardPresenter());
        mRow = new HorizontalGridView(activity);
        // As the rows of the hybrid skin (see ModernRowsView)
        mRow.setKeyFocusScrollStrategy(BaseGridView.FOCUS_SCROLL_ITEM);
        mRow.setExtraLayoutSpace(CARD_WIDTH);
        mRow.setWindowAlignment(BaseGridView.WINDOW_ALIGN_NO_EDGE);
        mRow.setWindowAlignmentOffset(0);
        mRow.setWindowAlignmentOffsetPercent(BaseGridView.WINDOW_ALIGN_OFFSET_PERCENT_DISABLED);
        mRow.setItemAlignmentOffset(0);
        mRow.setItemAlignmentOffsetPercent(0);
        mRow.setAdapter(new ItemBridgeAdapter(mCards));
        activity.setContentView(mRow, new ViewGroup.LayoutParams(ROW_WIDTH, 100));
    }

    @Test
    public void nextCardTakesThePlaceOfTheSelectedOne() {
        select(SELECTED, CARDS);

        mCards.removeItems(SELECTED, 1);
        idle();

        assertFocused("card 13", ROW_WIDTH - CARD_WIDTH);
        assertCardBefore("card 11");
    }

    @Test
    public void nextCardTakesThePlaceInTheMiddleOfTheRow() {
        select(SELECTED, CARDS);
        press(View.FOCUS_LEFT);
        assertFocused("card 11", ROW_WIDTH - 2 * CARD_WIDTH);

        mCards.removeItems(SELECTED - 1, 1);
        idle();

        assertFocused("card 12", ROW_WIDTH - 2 * CARD_WIDTH);
        assertCardBefore("card 10");
    }

    @Test
    public void nextCardTakesThePlaceInARightToLeftRow() {
        mRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        select(SELECTED, CARDS);

        mCards.removeItems(SELECTED, 1);
        idle();

        assertFocused("card 13", 0);
    }

    @Test
    public void cardBeforeTakesThePlaceOfTheLastOne() {
        select(SELECTED, SELECTED + 1);

        mCards.removeItems(SELECTED, 1);
        idle();

        assertFocused("card 11", ROW_WIDTH - CARD_WIDTH);
        assertCardBefore("card 10");
    }

    @Test
    public void shortRowStaysAtItsStart() {
        select(2, 3);

        mCards.removeItems(2, 1);
        idle();

        assertFocused("card 1", CARD_WIDTH);
        assertCardBefore("card 0");
    }

    @Test
    public void selectedCardStaysAsOthersGo() {
        select(SELECTED, CARDS);

        // After it, on the screen before it, and off the screen
        mCards.removeItems(SELECTED + 1, 1);
        mCards.removeItems(SELECTED - 2, 1);
        mCards.removeItems(1, 1);
        idle();

        assertFocused("card 12", ROW_WIDTH - CARD_WIDTH);
        assertCardBefore("card 11");
    }

    @Test
    public void selectedCardStaysAsMostOfTheOnesBeforeItGo() {
        select(25, CARDS);

        // Its place is now before the first one that was laid out
        mCards.removeItems(2, 15);
        idle();

        assertFocused("card 25", ROW_WIDTH - CARD_WIDTH);
        assertCardBefore("card 24");
    }

    @Test
    public void selectedCardStaysAsAHiddenOneShowsAgain() {
        select(SELECTED, CARDS);

        mCards.add(SELECTED, "shown again");
        idle();

        assertFocused("card 12", ROW_WIDTH - CARD_WIDTH);
        assertCardBefore("shown again");
    }

    /**
     * With the keys: the row scrolls only when the card would be out of sight
     */
    private void select(int position, int cards) {
        for (int i = 0; i < cards; i++) {
            mCards.add("card " + i);
        }

        idle();
        mRow.requestFocus();
        idle();

        for (int i = 0; i < position; i++) {
            press(mRow.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? View.FOCUS_LEFT : View.FOCUS_RIGHT);
        }

        assertEquals("card " + position, mRow.getFocusedChild().getTag());
    }

    /**
     * As the framework does (see ViewRootImpl.performFocusNavigation)
     */
    private void press(int direction) {
        View focused = mRow.findFocus();
        View next = focused.focusSearch(direction);

        if (next != null && next != focused) {
            next.requestFocus(direction);
        }

        idle();
    }

    private void assertFocused(String card, int left) {
        View focused = mRow.getFocusedChild();

        assertEquals(card, focused.getTag());
        assertEquals(mRow.getChildAdapterPosition(focused), mRow.getSelectedPosition());
        assertEquals(left, focused.getLeft());
    }

    private void assertCardBefore(String card) {
        View before = mRow.findViewHolderForAdapterPosition(mRow.getSelectedPosition() - 1).itemView;

        assertEquals(card, before.getTag());
        assertEquals(mRow.getFocusedChild().getLeft(), before.getRight());
    }

    private static void idle() {
        // The animations too
        shadowOf(Looper.getMainLooper()).idleFor(5, TimeUnit.SECONDS);
    }

    private static final class CardPresenter extends Presenter {
        @Override
        public ViewHolder onCreateViewHolder(ViewGroup parent) {
            View card = new View(parent.getContext());
            card.setFocusable(true);
            card.setFocusableInTouchMode(true);
            card.setLayoutParams(new ViewGroup.LayoutParams(CARD_WIDTH, 100));
            return new ViewHolder(card);
        }

        @Override
        public void onBindViewHolder(ViewHolder viewHolder, Object item) {
            viewHolder.view.setTag(item);
        }

        @Override
        public void onUnbindViewHolder(ViewHolder viewHolder) {
            // NOP
        }
    }
}
