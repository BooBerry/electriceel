package com.liskovsoft.smartyoutubetv2.tv.ui.mod.leanback.playerglue.tweaks;

import android.app.Activity;
import android.app.Application;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.view.ContextThemeWrapper;
import android.view.KeyEvent;
import android.view.View;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.liskovsoft.smartyoutubetv2.tv.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/**
 * Live indicator as a button: the live indicator (dot and LIVE) is a button behind the live position, the dot grey, in both skins.
 * Off, at the live position or on a video, a label as before: Up from the progress bar closes the controls (the top edge).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class, qualifiers = "w960dp-h540dp-land-television-xhdpi")
@ConscryptMode(ConscryptMode.Mode.OFF)
public class LiveButtonTest {
    private Activity mActivity;
    private PlaybackTransportRowPresenter.ViewHolder mHolder;
    private TextView mLive;
    private View mProgress;
    private int mTopEdgeFocused;
    private int mLiveClicks;
    // Held here: the row holds them weakly, and one collected meanwhile isn't told
    private final PlaybackTransportRowPresenter.TopEdgeFocusListener mTopEdgeListener = () -> mTopEdgeFocused++;
    private final PlaybackTransportRowPresenter.LiveClickListener mLiveClickListener = () -> mLiveClicks++;
    private final List<Integer> mUnhandledKeys = new ArrayList<>();

    // Modern skin: LIVE above the end of the progress bar

    @Test
    public void modern_offByDefault_aLabel_upClosesTheControls() {
        open(true);
        mHolder.setLiveState(PlaybackTransportRowPresenter.LIVE_BEHIND);

        assertLabel();
        assertClosesOnUp();
    }

    @Test
    public void modern_atTheLivePosition_aLabel_upClosesTheControls() {
        open(true);
        mHolder.setLiveButtonEnabled(true);
        mHolder.setLiveState(PlaybackTransportRowPresenter.LIVE_AT_EDGE);

        assertLabel();
        assertClosesOnUp();
    }

    /**
     * A video: no live state told, nor the option (its click listener makes a view clickable, and so focusable)
     */
    @Test
    public void modern_aVideoAsOpened_aLabel_upClosesTheControls() {
        open(true);

        assertLabel();
        assertClosesOnUp();
    }

    @Test
    public void classic_aVideoAsOpened_aLabel() {
        open(false);

        assertLabel();
    }

    @Test
    public void modern_onAVideo_aLabel() {
        open(true);
        mHolder.setLiveButtonEnabled(true);
        mHolder.setLiveState(PlaybackTransportRowPresenter.LIVE_NONE);

        assertLabel();
        assertClosesOnUp();
    }

    @Test
    public void modern_behind_upFromTheProgressBarIsLive_upAgainClosesTheControls() {
        openBehind(true);

        assertTrue(mLive.isFocusable());
        assertTrue(mLive.isClickable());
        assertSame(mLive, move(View.FOCUS_UP));
        assertEquals(0, mTopEdgeFocused);

        move(View.FOCUS_UP);
        assertEquals(1, mTopEdgeFocused);
    }

    @Test
    public void modern_behind_downFromLiveIsTheProgressBar_sidewaysStays() {
        openBehind(true);
        move(View.FOCUS_UP);

        assertSame(mLive, move(View.FOCUS_LEFT));
        assertSame(mLive, move(View.FOCUS_RIGHT));
        assertSame(mProgress, move(View.FOCUS_DOWN));
        assertEquals(0, mTopEdgeFocused);
    }

    @Test
    public void modern_okOnLive_goesToTheLivePosition_notToThePlayer() {
        openBehind(true);
        move(View.FOCUS_UP);

        pressOk();

        assertEquals(1, mLiveClicks);
        // The player's own handling (the pause toggle of OK on the progress bar) isn't reached
        assertFalse(mUnhandledKeys.contains(KeyEvent.KEYCODE_DPAD_CENTER));
    }

    /**
     * Focused as it stops being a button: the focus to the progress bar, the controls stay
     */
    @Test
    public void modern_focusedAtTheLivePosition_theFocusGoesToTheProgressBar() {
        openBehind(true);
        addFocusableBefore();
        assertSame(mLive, move(View.FOCUS_UP));

        mHolder.setLiveState(PlaybackTransportRowPresenter.LIVE_AT_EDGE);

        assertSame(mProgress, focused());
        assertFalse(mLive.isFocusable());
        assertEquals(0, mTopEdgeFocused);
    }

    @Test
    public void modern_focusedAsTheStreamEnds_theFocusGoesToTheProgressBar() {
        openBehind(true);
        addFocusableBefore();
        assertSame(mLive, move(View.FOCUS_UP));

        mHolder.setLiveState(PlaybackTransportRowPresenter.LIVE_NONE);

        assertSame(mProgress, focused());
        assertEquals(0, mTopEdgeFocused);
    }

    @Test
    public void modern_focusedAsTheOptionIsTurnedOff_theFocusGoesToTheProgressBar() {
        openBehind(true);
        addFocusableBefore();
        assertSame(mLive, move(View.FOCUS_UP));

        mHolder.setLiveButtonEnabled(false);

        assertSame(mProgress, focused());
        assertLabel();
        assertEquals(0, mTopEdgeFocused);
    }

    /**
     * Grey again (fallen behind), a button again
     */
    @Test
    public void modern_behindAgain_aButtonAgain() {
        openBehind(true);
        mHolder.setLiveState(PlaybackTransportRowPresenter.LIVE_AT_EDGE);
        mHolder.setLiveState(PlaybackTransportRowPresenter.LIVE_BEHIND);

        assertSame(mLive, move(View.FOCUS_UP));
    }

    /**
     * The light pill of the player's focused buttons, the text dark on it, the grey dot darker: drawn around the label, which stays where
     * it was, no padding added
     */
    @Test
    public void modern_focusedLook_theLabelStaysWhereItIs() {
        open(true);
        mHolder.setLiveState(PlaybackTransportRowPresenter.LIVE_BEHIND);
        mHolder.setLiveButtonEnabled(true);
        layout();
        Rect label = bounds(mLive);
        int textColor = mLive.getCurrentTextColor();

        move(View.FOCUS_UP);
        layout();

        assertEquals(label, bounds(mLive));
        assertNotNull(focusDrawable());
        assertEquals(ContextCompat.getColor(mActivity, R.color.modern_text_secondary), textColor);
        assertEquals(ContextCompat.getColor(mActivity, R.color.modern_on_light), mLive.getCurrentTextColor());
        ColorStateList dot = ((GradientDrawable) mLive.getCompoundDrawables()[0]).getColor();
        assertEquals(ContextCompat.getColor(mActivity, R.color.modern_text_on_light_secondary),
                dot.getColorForState(new int[] {android.R.attr.state_focused}, 0));
        assertEquals(ContextCompat.getColor(mActivity, R.color.player_live_dot_behind), dot.getDefaultColor());

        move(View.FOCUS_DOWN);

        assertNull(focusDrawable());
        assertEquals(textColor, mLive.getCurrentTextColor());
    }

    /**
     * Not a button: pressed (a touch, a mouse), nothing, and a touch isn't taken from the controls
     */
    @Test
    public void notAButton_aPressDoesNothing() {
        open(true);
        mHolder.setLiveState(PlaybackTransportRowPresenter.LIVE_BEHIND);

        mLive.performClick();
        mHolder.setLiveButtonEnabled(true);
        mHolder.setLiveState(PlaybackTransportRowPresenter.LIVE_AT_EDGE);
        mLive.performClick();

        assertEquals(0, mLiveClicks);
        assertFalse(mLive.isClickable());
    }

    // Classic skin: LIVE at the end of the row of buttons under the progress bar

    @Test
    public void classic_offByDefault_aLabel() {
        open(false);
        mHolder.setLiveState(PlaybackTransportRowPresenter.LIVE_BEHIND);
        View button = addLowerButton();

        assertLabel();
        button.requestFocus();
        assertSame(button, move(View.FOCUS_RIGHT));
    }

    @Test
    public void classic_behind_rightFromTheLastButtonIsLive_backLeft_upToTheProgressBar() {
        openBehind(false);
        View button = addLowerButton();
        button.requestFocus();

        assertSame(mLive, move(View.FOCUS_RIGHT));
        assertSame(button, move(View.FOCUS_LEFT));

        move(View.FOCUS_RIGHT);
        assertSame(mProgress, move(View.FOCUS_UP));
        assertEquals(0, mTopEdgeFocused);
    }

    @Test
    public void classic_okOnLive_goesToTheLivePosition() {
        openBehind(false);
        mLive.requestFocus();

        pressOk();

        assertEquals(1, mLiveClicks);
        assertFalse(mUnhandledKeys.contains(KeyEvent.KEYCODE_DPAD_CENTER));
    }

    @Test
    public void classic_focusedAtTheLivePosition_theFocusGoesToTheProgressBar() {
        openBehind(false);
        addFocusableBefore();
        assertTrue(mLive.requestFocus());

        mHolder.setLiveState(PlaybackTransportRowPresenter.LIVE_AT_EDGE);

        assertSame(mProgress, focused());
        assertEquals(0, mTopEdgeFocused);
    }

    /**
     * The translucent white of the player's focused buttons, the text as it was: drawn around the label, which stays where it was
     */
    @Test
    public void classic_focusedLook_theLabelStaysWhereItIs() {
        open(false);
        mHolder.setLiveState(PlaybackTransportRowPresenter.LIVE_BEHIND);
        mHolder.setLiveButtonEnabled(true);
        layout();
        Rect label = bounds(mLive);
        int textColor = mLive.getCurrentTextColor();
        int dotColor = ((GradientDrawable) mLive.getCompoundDrawables()[0]).getColor().getDefaultColor();

        mLive.requestFocus();
        layout();

        assertEquals(label, bounds(mLive));
        assertNotNull(focusDrawable());
        assertEquals(ContextCompat.getColor(mActivity, R.color.player_live_focus_text), mLive.getCurrentTextColor());
        assertEquals(dotColor, ((GradientDrawable) mLive.getCompoundDrawables()[0]).getColor()
                .getColorForState(new int[] {android.R.attr.state_focused}, 0));
    }

    private void openBehind(boolean modern) {
        open(modern);
        mHolder.setLiveButtonEnabled(true);
        mHolder.setLiveState(PlaybackTransportRowPresenter.LIVE_BEHIND);
        layout();
    }

    /**
     * The row of the player's controls, as the skin's player shows it, the progress bar focused
     */
    private void open(boolean modern) {
        mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        ContextThemeWrapper themed = new ContextThemeWrapper(mActivity, modern ? R.style.Theme_Modern_Player : R.style.App_Theme_Leanback_Player);
        FrameLayout parent = new FrameLayout(themed);
        mActivity.setContentView(parent);

        PlaybackTransportRowPresenter presenter = new PlaybackTransportRowPresenter();

        if (modern) {
            presenter.setLayouts(R.layout.modern_playback_transport_row, R.layout.modern_control_bar);
        }

        mHolder = (PlaybackTransportRowPresenter.ViewHolder) presenter.createRowViewHolder(parent);
        parent.addView(mHolder.view);
        mHolder.setTopEdgeFocusListener(mTopEdgeListener);
        mHolder.setLiveClickListener(mLiveClickListener);
        mHolder.setOnKeyListener((v, keyCode, event) -> {
            mUnhandledKeys.add(keyCode);
            return false;
        });
        mLive = mHolder.view.findViewById(R.id.total_time);
        mProgress = mHolder.view.findViewById(androidx.leanback.R.id.playback_progress);
        layout();
        assertTrue(mProgress.requestFocus());
    }

    /**
     * Another view of the window, focusable, first in it but below the row (e.g. the player's other views): where Android would put
     * the focus given up (see View#clearFocus), the progress bar not being the first focusable there
     */
    private void addFocusableBefore() {
        ViewGroup parent = (ViewGroup) mHolder.view.getParent();
        View view = new View(mActivity);
        view.setFocusable(true);
        view.setFocusableInTouchMode(true);
        parent.addView(view, 0, new FrameLayout.LayoutParams(10, 10, Gravity.BOTTOM));
        layout();
    }

    /**
     * A button of the row under the progress bar (Classic), the last one
     */
    private View addLowerButton() {
        ViewGroup dock = mHolder.view.findViewById(androidx.leanback.R.id.secondary_controls_dock);
        View button = new View(mActivity);
        button.setFocusable(true);
        int size = Math.round(40 * mActivity.getResources().getDisplayMetrics().density);
        dock.addView(button, new FrameLayout.LayoutParams(size, size));
        layout();
        return button;
    }

    private android.graphics.drawable.Drawable focusDrawable() {
        android.graphics.drawable.Drawable bg = mLive.getBackground();
        if (bg instanceof LiveFocusDrawable) {
            bg = ((LiveFocusDrawable) bg).getPill();
        }
        return bg != null ? bg.getCurrent() : null;
    }

    private void assertLabel() {
        assertFalse(mLive.isFocusable());
        assertFalse(mLive.isClickable());
        // Nothing drawn for it
        assertNull(focusDrawable());
    }

    private void assertClosesOnUp() {
        layout();
        move(View.FOCUS_UP);
        assertEquals(1, mTopEdgeFocused);
    }

    /**
     * As the window moves the focus on a key of the remote (ViewRootImpl): the next view in its direction asked to take it
     */
    private View move(int direction) {
        View focused = focused();
        View next = focused.focusSearch(direction);

        if (next != null && next != focused) {
            ViewGroup root = (ViewGroup) mActivity.getWindow().getDecorView();
            Rect rect = new Rect();
            focused.getFocusedRect(rect);
            root.offsetDescendantRectToMyCoords(focused, rect);
            root.offsetRectIntoDescendantCoords(next, rect);
            next.requestFocus(direction, rect);
        }

        return focused();
    }

    private void pressOk() {
        mHolder.view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER));
        mHolder.view.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER));
    }

    private View focused() {
        return mActivity.getWindow().getDecorView().findFocus();
    }

    private void layout() {
        ShadowLooper.idleMainLooper();
    }

    private Rect bounds(View view) {
        int[] location = new int[2];
        view.getLocationInWindow(location);
        return new Rect(location[0], location[1], location[0] + view.getWidth(), location[1] + view.getHeight());
    }
}
