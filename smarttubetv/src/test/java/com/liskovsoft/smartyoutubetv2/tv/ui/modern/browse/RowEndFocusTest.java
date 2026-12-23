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
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

/**
 * Right at the last card of a row as the row's next cards come (e.g. a held key and the next page): the card that takes the focus is
 * scrolled to, and the key goes on from there (see GridLayoutManager.onLayoutCompleted)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w960dp-h540dp-mdpi")
// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
public class RowEndFocusTest {
    private static final int CARD_WIDTH = 200;
    // They fill the row: the next one is off the screen
    private static final int CARDS = 4;
    private HorizontalGridView mRow;
    private ArrayObjectAdapter mCards;

    @Before
    public void setUp() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        mCards = new ArrayObjectAdapter(new CardPresenter());
        mRow = new HorizontalGridView(activity);
        mRow.setAdapter(new ItemBridgeAdapter(mCards));
        activity.setContentView(mRow, new ViewGroup.LayoutParams(CARDS * CARD_WIDTH, 100));
        addCards(CARDS);
    }

    @Test
    public void cardThatComesAsTheKeyWaitsForItIsScrolledTo() {
        // As the rows of the hybrid skin
        mRow.setKeyFocusScrollStrategy(BaseGridView.FOCUS_SCROLL_ITEM);
        mRow.setExtraLayoutSpace(CARD_WIDTH);

        assertKeyGoesOnToTheCardsThatCome();
    }

    @Test
    public void cardThatComesAsTheKeyWaitsForItIsAligned() {
        // As the rows of the other skins: the focused card at the start
        mRow.setWindowAlignment(BaseGridView.WINDOW_ALIGN_NO_EDGE);
        mRow.setWindowAlignmentOffset(0);
        mRow.setWindowAlignmentOffsetPercent(BaseGridView.WINDOW_ALIGN_OFFSET_PERCENT_DISABLED);
        mRow.setItemAlignmentOffset(0);
        mRow.setItemAlignmentOffsetPercent(0);

        assertKeyGoesOnToTheCardsThatCome();

        assertEquals(0, mRow.getFocusedChild().getLeft());
    }

    private void assertKeyGoesOnToTheCardsThatCome() {
        mRow.requestFocus();
        mRow.setSelectedPosition(CARDS - 1);
        idle();
        assertFocused(CARDS - 1);

        // The next page, not laid out yet
        mCards.add("next");
        mCards.add("the one after");
        pressRight();
        idle();
        assertFocused(CARDS);

        pressRight();
        idle();
        assertFocused(CARDS + 1);
    }

    private void assertFocused(int position) {
        View card = mRow.getFocusedChild();

        assertEquals(position, mRow.getChildAdapterPosition(card));
        assertEquals(position, mRow.getSelectedPosition());
        assertTrue("The card is at " + card.getLeft(), card.getLeft() >= 0 && card.getRight() <= mRow.getWidth());
    }

    /**
     * As the framework does (see ViewRootImpl.performFocusNavigation)
     */
    private void pressRight() {
        View focused = mRow.findFocus();
        View next = focused.focusSearch(View.FOCUS_RIGHT);

        if (next != null && next != focused) {
            next.requestFocus(View.FOCUS_RIGHT);
        }
    }

    private void addCards(int count) {
        for (int i = 0; i < count; i++) {
            mCards.add("card " + i);
        }

        idle();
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
            // NOP
        }

        @Override
        public void onUnbindViewHolder(ViewHolder viewHolder) {
            // NOP
        }
    }
}
