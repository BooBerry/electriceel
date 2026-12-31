package com.liskovsoft.smartyoutubetv2.tv.ui.dialogs.other;

import android.view.KeyEvent;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.core.view.OneShotPreDrawListener;
import androidx.leanback.widget.OnChildViewHolderSelectedListener;
import androidx.leanback.widget.VerticalGridView;
import androidx.recyclerview.widget.RecyclerView;

import java.util.function.IntPredicate;

/**
 * The rows of a settings list that never take the focus: a note, a label, a setting greyed out in a panel. A list scrolls to the focused row
 * only: the ones before its first row that takes the focus, or after its last, could stay out of sight. They come in sight with
 * that row, as far as it stays whole, and Up and Down scroll on to what's left of them.<br/>
 * A focused row too high for its place in the list (e.g. a long description with the largest interface sizes) is shown from its top.
 */
public final class UnfocusableRows {
    private final VerticalGridView mGrid;
    private final int mFadeLength;
    private final IntPredicate mTakesFocus;
    /**
     * Up or Down is being handled: the focus moves by then, if it does. Not a later one, e.g. in the page opened from the search bar
     * Up went to.
     */
    private boolean mIsPressed;
    /**
     * The focus is moved by a key: the list scrolls with it. At once otherwise, e.g. as a page opens on its last row.
     */
    private boolean mIsMoved;

    /**
     * @param fadeLength where the list fades out at its top edge: the focused row stays under it, 0 for none
     * @param takesFocus the row at this position of the list's adapter can have the focus
     */
    public static void keepInSight(VerticalGridView grid, int fadeLength, IntPredicate takesFocus) {
        UnfocusableRows rows = new UnfocusableRows(grid, fadeLength, takesFocus);
        grid.setOnKeyInterceptListener(rows::onKey);
        grid.addOnChildViewHolderSelectedListener(new OnChildViewHolderSelectedListener() {
            @Override
            public void onChildViewHolderSelected(RecyclerView parent, @Nullable RecyclerView.ViewHolder child, int position, int subposition) {
                rows.mIsMoved |= rows.mIsPressed;
                showBeforeDrawn();
            }

            /**
             * After each layout too, e.g. a switch turned on: the list may be back at the focused row
             */
            @Override
            public void onChildViewHolderSelectedAndPositioned(RecyclerView parent, @Nullable RecyclerView.ViewHolder child, int position,
                    int subposition) {
                showBeforeDrawn();
            }

            /**
             * Once the list has started its own scroll to the row: this one replaces it and goes further
             */
            private void showBeforeDrawn() {
                OneShotPreDrawListener.add(grid, rows::showWithFocused);
            }
        });
    }

    private UnfocusableRows(VerticalGridView grid, int fadeLength, IntPredicate takesFocus) {
        mGrid = grid;
        mFadeLength = fadeLength;
        mTakesFocus = takesFocus;
    }

    private boolean onKey(KeyEvent event) {
        boolean isDown = event.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN;

        if (event.getAction() != KeyEvent.ACTION_DOWN || (!isDown && event.getKeyCode() != KeyEvent.KEYCODE_DPAD_UP)) {
            return false;
        }

        mIsPressed = true;
        mGrid.post(() -> mIsPressed = false);
        int hidden = getHidden(isDown);

        if (hidden == 0) {
            return false;
        }

        // Half a screen at a time: none of them is skipped
        int distance = Math.min(hidden, mGrid.getHeight() / 2);
        mGrid.smoothScrollBy(0, isDown ? distance : -distance);
        return true;
    }

    private void showWithFocused() {
        boolean isMoved = mIsMoved;
        mIsMoved = false;
        View focused = mGrid.getFocusedChild();

        if (focused == null || mGrid.isInTouchMode()) {
            return;
        }

        int distance = getDistance(focused);

        if (distance == 0) {
            return;
        }

        if (isMoved || mGrid.getScrollState() != RecyclerView.SCROLL_STATE_IDLE) {
            mGrid.smoothScrollBy(0, distance);
        } else {
            mGrid.scrollBy(0, distance);
        }
    }

    /**
     * @return how far the list has to scroll from where it is now, up when negative, 0 to leave it to its own scroll
     */
    private int getDistance(View focused) {
        int after = getHidden(true);
        int before = getHidden(false);
        int roomAbove = focused.getTop() - mGrid.getPaddingTop() - mFadeLength;
        int roomBelow = mGrid.getHeight() - mGrid.getPaddingBottom() - focused.getBottom();

        // On both sides of the only row that takes the focus: Up and Down get to them
        if (after > 0 && before == 0 && roomAbove > 0) {
            return Math.min(after, roomAbove);
        }

        if (before > 0 && after == 0 && roomBelow > 0) {
            return -Math.min(before, roomBelow);
        }

        // The list brings its middle to this line
        int line = mGrid.getWindowAlignmentOffset() + (int) (mGrid.getHeight() * mGrid.getWindowAlignmentOffsetPercent() / 100);

        if (focused.getHeight() / 2 <= line - mGrid.getPaddingTop() - mFadeLength) {
            return 0;
        }

        // Up into where the list fades out, when it's whole only there
        int past = focused.getHeight() + mFadeLength - (mGrid.getHeight() - mGrid.getPaddingTop());

        return past > 0 && past <= mFadeLength ? roomAbove + past : roomAbove;
    }

    /**
     * @return how far the list goes on out of sight on this side of the focused row, 0 when a row there takes the focus
     */
    private int getHidden(boolean isAfter) {
        View focused = mGrid.getFocusedChild();
        RecyclerView.Adapter<?> adapter = mGrid.getAdapter();
        int position = focused != null ? mGrid.getChildAdapterPosition(focused) : RecyclerView.NO_POSITION;

        if (adapter == null || position == RecyclerView.NO_POSITION || position == (isAfter ? adapter.getItemCount() - 1 : 0)) {
            return 0;
        }

        for (int i = isAfter ? position + 1 : position - 1; i >= 0 && i < adapter.getItemCount(); i += isAfter ? 1 : -1) {
            if (mTakesFocus.test(i)) {
                return 0;
            }
        }

        View edge = mGrid.getChildAt(isAfter ? mGrid.getChildCount() - 1 : 0);

        if (mGrid.getChildAdapterPosition(edge) != (isAfter ? adapter.getItemCount() - 1 : 0)) {
            // Its last ones aren't laid out yet: the list stops at its end by itself
            return mGrid.getHeight();
        }

        return Math.max(0, isAfter ? edge.getBottom() - (mGrid.getHeight() - mGrid.getPaddingBottom()) :
                mGrid.getPaddingTop() - edge.getTop());
    }
}
