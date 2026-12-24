package com.liskovsoft.smartyoutubetv2.tv.ui.playback.previewtimebar;

import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Which sheet (an image of several preview frames) of a storyboard to load next. A held key asks for new frames about twenty times a
 * second, each often on another sheet: one sheet loads at a time, then the one of the frame asked for last. The frames that left the
 * screen meanwhile aren't loaded, only those of the sheet that loads already are still given: a preview a bit behind the held key, not
 * one that stands still. With no frame to load, the sheets next to the last one are, in the direction of the seek.<br/>
 * Main thread only.
 *
 * @param <T> what a frame is asked with, given back once its sheet is there
 */
final class StoryboardSheetQueue<T> {
    static final int NONE = -1;
    static final int MAX_SHEETS_AHEAD = 3;
    // By the frame's index, the one asked for last at the end
    private final Map<Integer, Frame<T>> mFrames = new LinkedHashMap<>();
    // The ones loaded ahead aren't loaded twice, those that failed (e.g. 404) neither
    private final Set<Integer> mStartedSheets = new HashSet<>();
    private int mFirstShown;
    private int mLastShown = Integer.MAX_VALUE;
    private int mLastSheet = NONE;
    private int mCurrentSheet = NONE;
    private int mLoadingSheet = NONE;
    private boolean mIsForward = true;

    private static final class Frame<T> {
        final int sheet;
        final T request;

        Frame(int sheet, T request) {
            this.sheet = sheet;
            this.request = request;
        }
    }

    /**
     * Another storyboard: the load that runs is to be cancelled
     *
     * @param lastSheet nothing is loaded ahead past it, {@link #NONE} without a storyboard
     */
    void reset(int lastSheet) {
        mFrames.clear();
        mStartedSheets.clear();
        mLastSheet = lastSheet;
        mCurrentSheet = NONE;
        mLoadingSheet = NONE;
        mIsForward = true;
    }

    /**
     * The frames that are on the screen now: the other ones asked for aren't loaded anymore
     */
    void setShownFrames(int first, int last) {
        mFirstShown = first;
        mLastShown = last;
        dropHiddenFrames(mLoadingSheet);
    }

    /**
     * @param keptSheet its frames stay, {@link #NONE} for no such sheet
     */
    private void dropHiddenFrames(int keptSheet) {
        Iterator<Map.Entry<Integer, Frame<T>>> iterator = mFrames.entrySet().iterator();

        while (iterator.hasNext()) {
            Map.Entry<Integer, Frame<T>> entry = iterator.next();
            int index = entry.getKey();

            if ((index < mFirstShown || index > mLastShown) && entry.getValue().sheet != keptSheet) {
                iterator.remove();
            }
        }
    }

    void add(int index, int sheet, T request) {
        // Put at the end, also when it's there already
        mFrames.remove(index);
        mFrames.put(index, new Frame<>(sheet, request));

        if (mCurrentSheet != sheet) {
            mIsForward = mCurrentSheet < sheet;
            mCurrentSheet = sheet;
        }
    }

    /**
     * The sheet of the frame asked for last
     */
    int getCurrentSheet() {
        return mCurrentSheet;
    }

    /**
     * @return the sheet to load now, till {@link #finish} is told of it. {@link #NONE} while another one loads, or with nothing to load.
     */
    int start() {
        if (mLoadingSheet != NONE) {
            return NONE;
        }

        int sheet = nextSheet();

        if (sheet != NONE) {
            mLoadingSheet = sheet;
            mStartedSheets.add(sheet);
        }

        return sheet;
    }

    private int nextSheet() {
        int sheet = NONE;

        for (Frame<T> frame : mFrames.values()) {
            sheet = frame.sheet; // the last one wins
        }

        if (sheet != NONE || mCurrentSheet == NONE) {
            return sheet;
        }

        for (int i = 1; i <= MAX_SHEETS_AHEAD; i++) {
            int ahead = mIsForward ? mCurrentSheet + i : mCurrentSheet - i;

            if (ahead >= 0 && ahead <= mLastSheet && !mStartedSheets.contains(ahead)) {
                return ahead;
            }
        }

        return NONE;
    }

    /**
     * The load has ended, a failed one too: its frames aren't tried again by themselves
     *
     * @return what the frames of the sheet were asked with, by their index. They aren't waited for anymore.
     */
    Map<Integer, T> finish(int sheet) {
        if (mLoadingSheet == sheet) {
            mLoadingSheet = NONE;
        }

        return removeFrames(sheet);
    }

    /**
     * The sheet of the frame asked for last is there already
     *
     * @return see {@link #finish}
     */
    Map<Integer, T> take(int sheet) {
        Map<Integer, T> result = removeFrames(sheet);

        // The latest frame is shown now: one from before it, of the sheet that loads, would replace it
        dropHiddenFrames(NONE);

        return result;
    }

    /**
     * @return what the frames that wait for a sheet were asked with, by their index
     */
    Map<Integer, T> getFrames() {
        Map<Integer, T> result = new LinkedHashMap<>();

        for (Map.Entry<Integer, Frame<T>> entry : mFrames.entrySet()) {
            result.put(entry.getKey(), entry.getValue().request);
        }

        return result;
    }

    private Map<Integer, T> removeFrames(int sheet) {
        Map<Integer, T> result = new LinkedHashMap<>();
        Iterator<Map.Entry<Integer, Frame<T>>> iterator = mFrames.entrySet().iterator();

        while (iterator.hasNext()) {
            Map.Entry<Integer, Frame<T>> entry = iterator.next();

            if (entry.getValue().sheet == sheet) {
                result.put(entry.getKey(), entry.getValue().request);
                iterator.remove();
            }
        }

        return result;
    }
}
