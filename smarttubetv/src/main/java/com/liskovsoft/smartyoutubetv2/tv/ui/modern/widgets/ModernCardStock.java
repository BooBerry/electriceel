package com.liskovsoft.smartyoutubetv2.tv.ui.modern.widgets;

import android.content.Context;
import android.os.Looper;
import android.os.MessageQueue;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.Nullable;

import com.liskovsoft.smartyoutubetv2.tv.R;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Cards made before the rows that show them come, one each time the main thread has nothing else to do.<br/>
 * A row makes all its cards in one layout. The player's, while a video started, held the main thread for 341-723 ms in 14 failures,
 * with the remote and the controls waiting (BNW1E8B1, 546W2E1Q, 84D5PDKT). Cards made before are only bound then.
 * <p>
 * Main thread only.
 */
public class ModernCardStock {
    /**
     * Two rows of the player's tiles, as many as it lays out at first. The cards after them are the rows' own, used again from one
     * video to the next (see PlaybackFragment's card pool).
     */
    private static final int SIZE = 8;
    private final Deque<ModernVideoCard> mCards = new ArrayDeque<>();
    private final MessageQueue.IdleHandler mMakeOne = this::makeOne;
    /**
     * The list the rows are in, null when no more are made: a card gets its layout params from it, of the same kind as a row's
     */
    @Nullable
    private ViewGroup mParent;
    private int mMadeCount;

    /**
     * Cards are made from now on, once for this stock
     */
    public void fill(@Nullable ViewGroup parent) {
        if (parent == null || mParent != null || mMadeCount >= SIZE) {
            return;
        }

        mParent = parent;
        Looper.myQueue().addIdleHandler(mMakeOne);
    }

    /**
     * No more are made, and those left are dropped: the screen they're for goes
     */
    public void clear() {
        Looper.myQueue().removeIdleHandler(mMakeOne);
        mParent = null;
        mMadeCount = 0;
        mCards.clear();
    }

    /**
     * @return a card for a row with this context, as inflated in it, or null for none: the row makes its own
     */
    @Nullable
    ModernVideoCard take(Context context) {
        ModernVideoCard card = mCards.peek();

        // Another context can have another theme
        if (card == null || card.getContext() != context) {
            return null;
        }

        return mCards.poll();
    }

    /**
     * @return whether another is to be made, the next time there's nothing to do
     */
    private boolean makeOne() {
        if (mParent == null) {
            return false;
        }

        mCards.add(inflate(mParent));
        mMadeCount++;

        if (mMadeCount >= SIZE) {
            mParent = null;
            return false;
        }

        return true;
    }

    static ModernVideoCard inflate(ViewGroup parent) {
        return (ModernVideoCard) LayoutInflater.from(parent.getContext()).inflate(R.layout.modern_video_card, parent, false);
    }
}
