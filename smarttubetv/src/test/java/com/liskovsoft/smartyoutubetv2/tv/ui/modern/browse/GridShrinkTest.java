package com.liskovsoft.smartyoutubetv2.tv.ui.modern.browse;

import android.app.Activity;
import android.app.Application;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;

import androidx.leanback.widget.ArrayObjectAdapter;
import androidx.leanback.widget.BaseGridView;
import androidx.leanback.widget.ItemBridgeAdapter;
import androidx.leanback.widget.Presenter;
import androidx.leanback.widget.VerticalGridView;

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
 * A grid of several columns that loses the cards on the screen (e.g. a filter hides them) while it isn't aligned to the focused card: it
 * goes on with the cards left, rather than asking for the ones that are gone (see GridLayoutManager.onLayoutChildren)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w960dp-h540dp-mdpi")
// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
public class GridShrinkTest {
    private static final int CARD_SIZE = 100;
    private static final int COLUMNS = 3;
    private static final int CARDS = 30;
    private static final int CARDS_LEFT = 4;
    private VerticalGridView mGrid;
    private ArrayObjectAdapter mCards;

    @Before
    public void setUp() {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        mCards = new ArrayObjectAdapter(new CardPresenter());
        mGrid = new VerticalGridView(activity);
        mGrid.setNumColumns(COLUMNS);
        mGrid.setAdapter(new ItemBridgeAdapter(mCards));
        activity.setContentView(mGrid, new ViewGroup.LayoutParams(COLUMNS * CARD_SIZE, 3 * CARD_SIZE));
        addCards(CARDS);
        idle();
        mGrid.requestFocus();
        mGrid.setSelectedPosition(CARDS - 1);
        idle();
        assertFocused(CARDS - 1);
    }

    @Test
    public void cardsThatGoAsTheKeyWaitsForTheNextOnes() {
        addCards(COLUMNS);
        press(View.FOCUS_DOWN);

        assertGoesOnWithTheCardsLeft();
    }

    @Test
    public void cardsThatGoFromAGridThatStaysInPlace() {
        // As the grids of the dialogs
        mGrid.setKeyFocusScrollStrategy(BaseGridView.FOCUS_SCROLL_ITEM);

        assertGoesOnWithTheCardsLeft();
    }

    private void assertGoesOnWithTheCardsLeft() {
        mCards.removeItems(CARDS_LEFT, mCards.size() - CARDS_LEFT);
        idle();
        assertFocused(CARDS_LEFT - 1);

        press(View.FOCUS_UP);
        idle();
        assertFocused(CARDS_LEFT - 1 - COLUMNS);

        press(View.FOCUS_DOWN);
        idle();
        assertFocused(CARDS_LEFT - 1);
    }

    private void assertFocused(int position) {
        View card = mGrid.getFocusedChild();

        assertEquals(position, mGrid.getChildAdapterPosition(card));
        assertEquals(position, mGrid.getSelectedPosition());
        assertTrue("The card is at " + card.getTop(), card.getTop() >= 0 && card.getBottom() <= mGrid.getHeight());
    }

    /**
     * As the framework does (see ViewRootImpl.performFocusNavigation)
     */
    private void press(int direction) {
        View focused = mGrid.findFocus();
        View next = focused.focusSearch(direction);

        if (next != null && next != focused) {
            next.requestFocus(direction);
        }
    }

    private void addCards(int count) {
        for (int i = 0; i < count; i++) {
            mCards.add("card " + i);
        }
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
            card.setLayoutParams(new ViewGroup.LayoutParams(CARD_SIZE, CARD_SIZE));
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
