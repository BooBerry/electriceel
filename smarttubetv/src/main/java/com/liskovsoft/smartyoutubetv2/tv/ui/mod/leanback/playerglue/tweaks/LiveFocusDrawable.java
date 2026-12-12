package com.liskovsoft.smartyoutubetv2.tv.ui.mod.leanback.playerglue.tweaks;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * The background of the live indicator, a button to the live position (#135): the layout's own background of the label (a pill shown
 * while it's focused, see player_live_focus), drawn past the right edge of the label and above and below it. The label itself stays
 * where it is, its text still at the end of the seek bar: the pill takes no room of the layout. Its parents don't clip it
 * (clipChildren in the layouts).<br/>
 * The space before the text is the label's own (its padding, see PlaybackTransportRowPresenter.ViewHolder#setLiveState), so the
 * pill is as wide on both sides of the text.
 */
final class LiveFocusDrawable extends Drawable implements Drawable.Callback {
    private final Drawable mPill;
    private final int mOverhangEnd;
    private final int mMinHeight;
    private final Rect mPillBounds = new Rect();

    /**
     * @param pill        the pill, as the layout has it
     * @param overhangEnd how far the pill goes past the right edge of the label
     * @param minHeight   the least height of the pill, centered on the label
     */
    LiveFocusDrawable(@NonNull Drawable pill, int overhangEnd, int minHeight) {
        mPill = pill;
        mOverhangEnd = overhangEnd;
        mMinHeight = minHeight;
        mPill.setCallback(this);
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        Rect bounds = getBounds();
        int height = Math.max(bounds.height(), mMinHeight);
        int top = bounds.centerY() - height / 2;

        mPillBounds.set(bounds.left, top, bounds.right + mOverhangEnd, top + height);
        mPill.setBounds(mPillBounds);
        mPill.draw(canvas);
    }

    @Override
    public boolean isStateful() {
        return mPill.isStateful();
    }

    /**
     * The pill is the focused state (player_live_focus, modern_player_live_focus): the platform's default focus highlight isn't drawn
     * over it (View#isDefaultFocusHighlightNeeded)
     */
    @Override
    public boolean hasFocusStateSpecified() {
        return true;
    }

    @Override
    protected boolean onStateChange(@NonNull int[] state) {
        return mPill.setState(state);
    }

    @Override
    public void jumpToCurrentState() {
        mPill.jumpToCurrentState();
    }

    @Override
    public boolean setVisible(boolean visible, boolean restart) {
        boolean changed = super.setVisible(visible, restart);
        mPill.setVisible(visible, restart);
        return changed;
    }

    @Override
    public void setAlpha(int alpha) {
        mPill.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
        mPill.setColorFilter(colorFilter);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    @Override
    public void invalidateDrawable(@NonNull Drawable who) {
        invalidateSelf();
    }

    @Override
    public void scheduleDrawable(@NonNull Drawable who, @NonNull Runnable what, long when) {
        scheduleSelf(what, when);
    }

    @Override
    public void unscheduleDrawable(@NonNull Drawable who, @NonNull Runnable what) {
        unscheduleSelf(what);
    }

    Drawable getPill() {
        return mPill;
    }
}
