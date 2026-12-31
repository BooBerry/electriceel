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

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.shadows.ShadowChoreographer;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.robolectric.Shadows.shadowOf;

/**
 * Up and down a grid of several columns in quick keys on a busy device (e.g. the color scheme tiles), whose late frames scroll far past
 * the row the keys go to: the first row rests at the top and the last one at the bottom, from every column (see
 * GridLayoutManager.PendingMoveSmoothScroller)
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w960dp-h540dp-mdpi")
// The app's Conscrypt has no native library here, and no TLS is used
@ConscryptMode(ConscryptMode.Mode.OFF)
public class GridEdgeRestTest {
    private static final int CARD_SIZE = 100;
    private static final int COLUMNS = 5;
    private static final int ROWS = 8;
    private static final int HEIGHT = 5 * CARD_SIZE;
    // From every frame in time to a few of them lost
    private static final int[] FRAMES_MS = {16, 48, 80, 112, 144, 200};
    private Duration mFrameDelay;
    private VerticalGridView mGrid;

    @Before
    public void setUp() {
        mFrameDelay = ShadowChoreographer.getFrameDelay();
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        ArrayObjectAdapter cards = new ArrayObjectAdapter(new CardPresenter());
        mGrid = new VerticalGridView(activity);
        mGrid.setNumColumns(COLUMNS);
        mGrid.setWindowAlignment(BaseGridView.WINDOW_ALIGN_BOTH_EDGE);
        mGrid.setWindowAlignmentOffsetPercent(35);
        mGrid.setAdapter(new ItemBridgeAdapter(cards));
        activity.setContentView(mGrid, new ViewGroup.LayoutParams(COLUMNS * CARD_SIZE, HEIGHT));

        for (int i = 0; i < ROWS * COLUMNS; i++) {
            cards.add("card " + i);
        }

        idle();
        mGrid.requestFocus();
    }

    @After
    public void tearDown() {
        ShadowChoreographer.setFrameDelay(mFrameDelay);
    }

    @Test
    public void firstRowRestsAtTheTop() {
        for (int frameMs : FRAMES_MS) {
            for (int column = 0; column < COLUMNS; column++) {
                scroll(column + (ROWS - 1) * COLUMNS, View.FOCUS_UP, frameMs);

                String message = "Column " + column + ", a frame each " + frameMs + " ms";
                assertEquals(message, column, mGrid.getSelectedPosition());
                assertEquals(message, 0, mGrid.getFocusedChild().getTop());
            }
        }
    }

    @Test
    public void lastRowRestsAtTheBottom() {
        for (int frameMs : FRAMES_MS) {
            for (int column = 0; column < COLUMNS; column++) {
                scroll(column, View.FOCUS_DOWN, frameMs);

                String message = "Column " + column + ", a frame each " + frameMs + " ms";
                assertEquals(message, column + (ROWS - 1) * COLUMNS, mGrid.getSelectedPosition());
                assertEquals(message, HEIGHT, mGrid.getFocusedChild().getBottom());
            }
        }
    }

    /**
     * From the card to the other end of its column in as many keys as it takes, each before the scroll of the one before is over: with
     * one more, the scroll goes on till the grid's end is known
     */
    private void scroll(int from, int direction, int frameMs) {
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
        mGrid.setSelectedPosition(from);
        idle();
        assertEquals(from, mGrid.getSelectedPosition());

        ShadowChoreographer.setFrameDelay(Duration.ofMillis(frameMs));

        for (int i = 0; i < ROWS - 1; i++) {
            press(direction);
        }

        idle();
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
