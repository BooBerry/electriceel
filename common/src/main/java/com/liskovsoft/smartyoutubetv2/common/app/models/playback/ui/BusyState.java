package com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui;

import com.liskovsoft.sharedutils.misc.WeakHashSet;

/**
 * Whether the work a button starts is running (e.g. Check for updates, the waits of its retries included): the rows of the
 * buttons it's set on (see OptionItem#setBusyState) show a spinner while it is, wherever and whenever they're shown. On the main
 * thread.
 */
public final class BusyState {
    private final WeakHashSet<Runnable> mListeners = new WeakHashSet<>();
    private boolean mIsBusy;

    public boolean isBusy() {
        return mIsBusy;
    }

    public void setBusy(boolean isBusy) {
        if (mIsBusy == isBusy) {
            return;
        }

        mIsBusy = isBusy;
        mListeners.forEach(Runnable::run);
    }

    /**
     * Called with each change of isBusy. Held weakly: the row that shows the state keeps its listener for as long as it's shown,
     * and nothing here keeps the row.
     */
    public void addListener(Runnable onChange) {
        mListeners.add(onChange);
    }
}
