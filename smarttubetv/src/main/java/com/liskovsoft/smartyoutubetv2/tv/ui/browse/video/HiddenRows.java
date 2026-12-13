package com.liskovsoft.smartyoutubetv2.tv.ui.browse.video;

import java.util.ArrayList;
import java.util.List;

/**
 * The rows of a screen that show no video (see VideoGroupObjectAdapter.showsNoVideo), kept off the screen to show again in their place
 * when the filters change (see ShownVideoFilter): every row in its order, the hidden ones too. A row shown again goes before the first
 * row shown that came after it.<br/>
 * Rows the screen has that aren't kept here (e.g. the header of a channel) are left where they are.
 *
 * @param <R> a row of the screen
 */
public class HiddenRows<R> {
    private final Rows<R> mRows;
    // Every row in its order, the hidden ones too
    private final List<R> mAll = new ArrayList<>();
    private final List<R> mHidden = new ArrayList<>();

    /**
     * The rows on the screen
     */
    public interface Rows<R> {
        int size();
        R get(int index);
        void add(int index, R row);
        void remove(int index);
    }

    public HiddenRows(Rows<R> rows) {
        mRows = rows;
    }

    /**
     * The row was added to the screen: in its order, before the row shown after it
     */
    public void onShown(R row) {
        int index = indexOf(mRows, row);

        if (index == -1 || contains(mAll, row)) {
            return;
        }

        insertBefore(findKept(index + 1), row);
    }

    /**
     * A row that shows no video yet: kept in the order it would have at the index of the screen
     */
    public void addHidden(R row, int index) {
        if (contains(mAll, row)) {
            return;
        }

        insertBefore(findKept(index), row);
        mHidden.add(row);
    }

    /**
     * Takes the row off the screen, keeping its place
     */
    public void hide(R row) {
        int index = indexOf(mRows, row);

        if (index == -1 || contains(mHidden, row)) {
            return;
        }

        mRows.remove(index);
        mHidden.add(row);

        // A row the screen added before it was kept here
        if (!contains(mAll, row)) {
            insertBefore(findKept(index), row);
        }
    }

    /**
     * Puts the row back on the screen, before the first row shown that came after it
     */
    public void show(R row) {
        int hiddenIndex = indexOf(mHidden, row);

        if (hiddenIndex == -1) {
            return;
        }

        mHidden.remove(hiddenIndex);

        int index = mRows.size();
        int order = indexOf(mAll, row);

        for (int i = order + 1; i < mAll.size(); i++) {
            int shownIndex = indexOf(mRows, mAll.get(i));

            if (shownIndex != -1) {
                index = shownIndex;
                break;
            }
        }

        mRows.add(index, row);
    }

    public boolean isHidden(R row) {
        return contains(mHidden, row);
    }

    /**
     * The row is gone for good (e.g. removed from the screen)
     */
    public void remove(R row) {
        int index = indexOf(mAll, row);

        if (index != -1) {
            mAll.remove(index);
        }

        index = indexOf(mHidden, row);

        if (index != -1) {
            mHidden.remove(index);
        }
    }

    public void clear() {
        mAll.clear();
        mHidden.clear();
    }

    /**
     * The first row kept here that's on the screen from the index on, or null
     */
    private R findKept(int from) {
        for (int i = Math.max(from, 0); i < mRows.size(); i++) {
            R row = mRows.get(i);

            if (contains(mAll, row)) {
                return row;
            }
        }

        return null;
    }

    private void insertBefore(R next, R row) {
        int index = next != null ? indexOf(mAll, next) : -1;

        mAll.add(index != -1 ? index : mAll.size(), row);
    }

    private boolean contains(List<R> rows, R row) {
        return indexOf(rows, row) != -1;
    }

    /**
     * By reference: rows of the same title are different rows
     */
    private static <R> int indexOf(List<R> rows, R row) {
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i) == row) {
                return i;
            }
        }

        return -1;
    }

    private static <R> int indexOf(Rows<R> rows, R row) {
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i) == row) {
                return i;
            }
        }

        return -1;
    }
}
