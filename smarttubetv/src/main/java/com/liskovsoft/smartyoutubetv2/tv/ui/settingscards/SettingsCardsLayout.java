package com.liskovsoft.smartyoutubetv2.tv.ui.settingscards;

import android.graphics.Rect;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.leanback.widget.VerticalGridView;
import androidx.recyclerview.widget.RecyclerView;

import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsItem;
import com.liskovsoft.smartyoutubetv2.tv.R;

/**
 * The settings cards between their title and the description of the focused card, placed the same on every screen that has
 * them (the Settings section, a settings section on its own screen), so both land on the same pixels.<br/>
 * The description is always two lines high at the bottom of the screen, and the grid ends above it (see settings_cards).
 * Whatever the number of rows, they stay where the grid scrolls three when the second has focus: the third row ends as far from
 * the description as the title starts from the top, and moving between three rows doesn't scroll them. The title moves up to a
 * row spacing above them. When it reaches the top of the screen, the rows stop under it instead.<br/>
 * The search bar under the title, when it's shown (see SettingsSearchBar), is part of the title's block: the rows are a row
 * spacing below the bar.<br/>
 * The title's block stays when the rows scroll. They're cut under it, as they are above the description: none is drawn behind
 * either. The shadow of a focused card of the last row, with no row left to cut under it, ends over the description's place.
 */
public class SettingsCardsLayout {
    private final VerticalGridView mGrid;
    private final TextView mTitleView;
    private final TextView mDescriptionView;
    private final View mSearchBar;
    private final View mSearchField;
    private final int mSearchGap;
    private final int mDefaultRowsTop;
    private final int mDefaultTitleTop;
    private final int[] mGridLocation = new int[2];
    private final int[] mTitleLocation = new int[2];
    private final Rect mRowsClip = new Rect();
    // Before the draw, so the rows and the title are drawn once, where they land
    private final ViewTreeObserver.OnPreDrawListener mOnPreDraw = () -> !update();

    private SettingsCardsLayout(View root, VerticalGridView grid) {
        mGrid = grid;
        mTitleView = root.findViewById(R.id.settings_cards_title);
        mDescriptionView = root.findViewById(R.id.settings_cards_description);
        mSearchBar = root.findViewById(R.id.settings_search);
        mSearchField = root.findViewById(R.id.settings_search_field);
        mSearchGap = root.getResources().getDimensionPixelSize(R.dimen.settings_search_title_gap);
        mDefaultRowsTop = grid.getPaddingTop();
        mDefaultTitleTop = mTitleView.getPaddingTop();
        // What's drawn past the grid is up to its own cut (see cutRows)
        for (ViewParent parent = grid.getParent(); parent instanceof ViewGroup; parent = parent.getParent()) {
            ((ViewGroup) parent).setClipChildren(false);

            if (parent == root) {
                break;
            }
        }
    }

    /**
     * @param gridView the view of the grid fragment
     * @return the view of the fragment: the grid under the title, above the description
     */
    public static View wrap(LayoutInflater inflater, @Nullable ViewGroup container, View gridView) {
        View root = inflater.inflate(R.layout.settings_cards, container, false);
        FrameLayout gridContainer = root.findViewById(R.id.settings_cards_grid);
        gridContainer.addView(gridView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        return root;
    }

    /**
     * Places the cards and the title until {@link #detach()}
     *
     * @param root the view made by {@link #wrap}
     */
    public static SettingsCardsLayout attach(View root, VerticalGridView grid) {
        SettingsCardsLayout layout = new SettingsCardsLayout(root, grid);
        grid.getViewTreeObserver().addOnPreDrawListener(layout.mOnPreDraw);

        return layout;
    }

    public void detach() {
        mGrid.getViewTreeObserver().removeOnPreDrawListener(mOnPreDraw);
    }

    public void setTitle(CharSequence title) {
        mTitleView.setText(title);
    }

    /**
     * @param item the focused card, null for none: the description is emptied, its place stays
     */
    public void setDescription(@Nullable Object item) {
        String description = item instanceof SettingsItem ? ((SettingsItem) item).getDescription() : null;
        mDescriptionView.setText(description);
    }

    /**
     * @return a padding changed, the screen is laid out again before it's drawn
     */
    private boolean update() {
        if (mGrid.getChildCount() == 0) {
            return false;
        }

        int margin = mDefaultTitleTop;
        int spacing = mGrid.getVerticalSpacing();
        int rowHeight = mGrid.getChildAt(0).getHeight();
        int threeRowsHeight = 3 * rowHeight + 2 * spacing;
        // The title's text, and the search bar under it when it's shown
        int titleHeight = mTitleView.getHeight() - mTitleView.getPaddingTop() - mTitleView.getPaddingBottom();

        if (mSearchBar != null && mSearchField != null && mSearchBar.getVisibility() == View.VISIBLE) {
            titleHeight += mSearchGap + mSearchField.getHeight();
        }

        mGrid.getLocationInWindow(mGridLocation);
        mTitleView.getLocationInWindow(mTitleLocation);
        int titleOffset = mTitleLocation[1] - mGridLocation[1];

        int rowsTop = Math.min(mDefaultRowsTop, mGrid.getHeight() - margin - threeRowsHeight);
        int titleTop = Math.max(0, Math.min(margin, rowsTop - spacing - titleHeight - titleOffset));
        int titleBottom = titleOffset + titleTop + titleHeight;
        rowsTop = Math.max(rowsTop, titleBottom + spacing);
        int rowsBottom = mGrid.getHeight() - rowsTop - threeRowsHeight;
        // The focused row stops in the middle of the grid, and under it when it's so high that it would go up under the title's
        // block there (e.g. the largest interface sizes): where the first row starts
        int focusOffset = Math.max(0, rowsTop + rowHeight / 2 - mGrid.getHeight() / 2);

        if (rowsBottom >= 0) {
            // Less than the margin when the rows stopped under the title: three still fit, they don't scroll
            rowsBottom = Math.min(margin, rowsBottom);
        } else {
            // Three don't fit: the last three stop where the grid has the second of them when it's focused. Moving to the last
            // doesn't scroll them, and its focused card isn't cut above the description.
            int centered = (mGrid.getHeight() - threeRowsHeight) / 2 - focusOffset;
            rowsBottom = centered > 0 ? centered : spacing / 2;
        }

        // Above the shadow of a focused card of the first row, which reaches over most of the spacing
        cutRows(titleBottom + spacing / 4);

        boolean isChanged = false;

        if (mGrid.getPaddingTop() != rowsTop || mGrid.getPaddingBottom() != rowsBottom) {
            mGrid.setPaddingRelative(mGrid.getPaddingStart(), rowsTop, mGrid.getPaddingEnd(), rowsBottom);
            isChanged = true;
        }

        if (mGrid.getWindowAlignmentOffset() != focusOffset) {
            mGrid.setWindowAlignmentOffset(focusOffset);
            isChanged = true;
        }

        if (mTitleView.getPaddingTop() != titleTop) {
            mTitleView.setPaddingRelative(mTitleView.getPaddingStart(), titleTop, mTitleView.getPaddingEnd(), mTitleView.getPaddingBottom());
            isChanged = true;
        }

        return isChanged;
    }

    /**
     * Nothing of the rows is drawn above the top, nor under the grid while a row goes on there. Once the last row is in the
     * grid, only the shadow of its focused card is under it: whole, as in the other rows.
     *
     * @param top in the grid
     */
    private void cutRows(int top) {
        int bottom = mGrid.getHeight() + (isLastRowInGrid() ? mDescriptionView.getHeight() : 0);

        if (mRowsClip.top == top && mRowsClip.right == mGrid.getWidth() && mRowsClip.bottom == bottom) {
            return;
        }

        mRowsClip.set(0, top, mGrid.getWidth(), bottom);
        mGrid.setClipBounds(mRowsClip);
    }

    private boolean isLastRowInGrid() {
        View last = mGrid.getChildAt(mGrid.getChildCount() - 1);
        RecyclerView.Adapter<?> adapter = mGrid.getAdapter();

        return last != null && adapter != null && mGrid.getChildAdapterPosition(last) == adapter.getItemCount() - 1
                && last.getBottom() <= mGrid.getHeight();
    }
}
