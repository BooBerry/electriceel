package com.liskovsoft.smartyoutubetv2.common.screenshots;

import android.view.KeyEvent;

import androidx.annotation.Nullable;

/**
 * The screenshot keys: Back and Up at once, on any screen (see ScreenshotWindowCallback). Android TV keeps Back and OK (a bug report)
 * and Back and Down (the accessibility shortcut) for itself; Fire TV's remotes Back and Right (a factory reset), Back and Menu, and
 * Back and Fast forward. Back and Up is no one's.<br/>
 * Many screens act on Back as it goes down (e.g. the Shorts overlay, the settings search): Back's press is kept from the screen till
 * Back comes up, when the screen gets it and its release as one press, or till Up comes, when neither key reaches the screen. Held,
 * Back goes on being kept: one Back as it comes up, not one per repeat. Up first, then Back: Up has moved the focus by then, and the
 * screenshot is taken all the same.<br/>
 * In touch mode (after a mouse, an air mouse or a touch) Android takes the first press of a D-pad key to leave it: Up's press never
 * comes, only its release. Touch mode left while Back is held tells that a key went down unseen; its release says which one, Up's
 * being the chord's. Back's release is kept for it when it comes first.<br/>
 * On the main thread, as the keys come. One per window: the keys go to the one that has the focus.
 */
public final class ScreenshotChord {
    /**
     * The screen's own dispatch of a key
     */
    public interface Screen {
        boolean dispatch(KeyEvent event);
    }

    /**
     * The window's touch mode, now
     */
    public interface TouchMode {
        boolean isInTouchMode();
    }

    private final Runnable mOnChord;
    private final TouchMode mTouchMode;
    /**
     * Back's press, kept from the screen till Back comes up or Up comes
     */
    @Nullable
    private KeyEvent mHeldBack;
    /**
     * Back's release, kept with its press while the key that went down unseen meanwhile isn't known yet (see isKeyUnseen)
     */
    @Nullable
    private KeyEvent mHeldBackUp;
    /**
     * As Back went down
     */
    private boolean mWasInTouchMode;
    /**
     * Up's press went to the screen, its release hasn't
     */
    private boolean mIsUpDown;
    /**
     * Back's events are the chord's till it comes up: the screen never got its press
     */
    private boolean mIsBackTaken;
    /**
     * Up's events are the chord's till it comes up
     */
    private boolean mIsUpTaken;

    /**
     * @param onChord run as the second key goes down (as it comes up, when Android took its press, see TouchMode)
     */
    public ScreenshotChord(Runnable onChord, TouchMode touchMode) {
        mOnChord = onChord;
        mTouchMode = touchMode;
    }

    /**
     * @return true when the chord took the key, else what the screen's dispatch returned
     */
    public boolean onKey(KeyEvent event, Screen screen) {
        int keyCode = event.getKeyCode();
        int action = event.getAction();

        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            return onUp(event, action, screen);
        }

        // Back came up while the key that went down unseen wasn't known, and this isn't Up's release: a Back of its own, first
        if (mHeldBackUp != null) {
            releaseHeldBack(screen);
        }

        if (keyCode == KeyEvent.KEYCODE_BACK) {
            return onBack(event, action, screen);
        }

        if (action == KeyEvent.ACTION_DOWN) {
            // Another key while Back is held (e.g. Back and Down, the accessibility shortcut): Back's press goes first, as it came
            releaseHeldBack(screen);
        } else if (action == KeyEvent.ACTION_UP && isKeyUnseen()) {
            // The key that went down unseen was this one, not Up
            mWasInTouchMode = false;
        }

        return screen.dispatch(event);
    }

    /**
     * The window lost the focus: the keys go to another one now. A press kept is dropped, its release goes to the other window.
     */
    public void reset() {
        clearHeldBack();
        mIsUpDown = false;
        mIsBackTaken = false;
        mIsUpTaken = false;
    }

    private boolean onBack(KeyEvent event, int action, Screen screen) {
        if (mIsBackTaken) {
            if (action == KeyEvent.ACTION_UP) {
                mIsBackTaken = false;
            }
            return true;
        }

        if (action == KeyEvent.ACTION_DOWN) {
            if (event.getRepeatCount() > 0) {
                // Held: still kept with its press, the screen gets one Back as it comes up
                return mHeldBack != null || screen.dispatch(event);
            }

            if (mIsUpDown) {
                // Up, then Back
                mIsBackTaken = true;
                mOnChord.run();
                return true;
            }

            // A copy: Android reuses the event's object after the dispatch
            mHeldBack = new KeyEvent(event);
            mWasInTouchMode = mTouchMode.isInTouchMode();
            return true;
        }

        if (action == KeyEvent.ACTION_UP && mHeldBack != null) {
            if (event.isCanceled()) {
                // Cancelled by the system (e.g. the focus went elsewhere): no Back, and the screen never saw it start
                clearHeldBack();
                return true;
            }

            if (isKeyUnseen()) {
                // Kept too: the key that went down unseen may be Up, whose release comes after Back's
                mHeldBackUp = new KeyEvent(event);
                return true;
            }

            // A Back of its own: the screen gets its press, then its release, in the dispatch of the release
            releaseHeldBack(screen);
        }

        return screen.dispatch(event);
    }

    private boolean onUp(KeyEvent event, int action, Screen screen) {
        if (mIsUpTaken) {
            if (action == KeyEvent.ACTION_UP) {
                mIsUpTaken = false;
            }
            return true;
        }

        if (action == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0 && mHeldBack != null && mHeldBackUp == null) {
            // Back, then Up: neither reaches the screen
            clearHeldBack();
            mIsBackTaken = true;
            mIsUpTaken = true;
            mOnChord.run();
            return true;
        }

        if (action == KeyEvent.ACTION_UP && !mIsUpDown && (mHeldBackUp != null || isKeyUnseen())) {
            // Back, then Up, whose press Android took to leave touch mode: only its release comes. Back may have come up first.
            mIsBackTaken = mHeldBackUp == null;
            clearHeldBack();
            mOnChord.run();
            return true;
        }

        // Back came up and Up wasn't the key that went down unseen: a Back of its own, first
        if (mHeldBackUp != null) {
            releaseHeldBack(screen);
        }

        if (action == KeyEvent.ACTION_DOWN) {
            mIsUpDown = true;
        } else if (action == KeyEvent.ACTION_UP) {
            mIsUpDown = false;
        }

        return screen.dispatch(event);
    }

    /**
     * Back is held and the window left touch mode meanwhile: a key went down that never reached the window, its press taken by
     * Android to leave it
     */
    private boolean isKeyUnseen() {
        return mHeldBack != null && mWasInTouchMode && !mTouchMode.isInTouchMode();
    }

    /**
     * Back's press, and its release when it's kept, to the screen
     */
    private void releaseHeldBack(Screen screen) {
        KeyEvent heldBack = mHeldBack;
        KeyEvent heldBackUp = mHeldBackUp;
        clearHeldBack();

        if (heldBack != null) {
            screen.dispatch(heldBack);
        }

        if (heldBackUp != null) {
            screen.dispatch(heldBackUp);
        }
    }

    private void clearHeldBack() {
        mHeldBack = null;
        mHeldBackUp = null;
        mWasInTouchMode = false;
    }
}
