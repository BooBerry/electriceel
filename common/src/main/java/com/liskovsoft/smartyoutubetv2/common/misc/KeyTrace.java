package com.liskovsoft.smartyoutubetv2.common.misc;

import android.app.Activity;
import android.content.Context;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.View;

import androidx.annotation.Nullable;

import com.liskovsoft.smartyoutubetv2.common.R;

import java.util.ArrayList;
import java.util.List;

/**
 * Show key presses (Key remapping, Debugging): the last keys pressed and what the app did with them, at the top of every screen
 * (see MotherActivity#updateKeyTrace), until the app restarts. The key remapping tells what it did with a key (see
 * KeyTranslator#translate), then the screen that got it tells whether it took the key or passed it on to the system (e.g. a
 * volume key the app leaves to Android), or Android moved the focus with it. "Taken" is Android's "consumed": the screen
 * used the key, or only kept it from the system.<br/>
 * On the main thread, as the keys come: a screen's dispatch of a key runs at once, from the key remapping to its end.
 */
public final class KeyTrace {
    public static final int MAX_LINES = 3;
    private static boolean sIsShown;
    // The newest first
    private static final List<Line> sLines = new ArrayList<>();
    // What the key remapping did with the key that's being dispatched: read once the screen got it (see begin)
    @Nullable
    private static Remapped sRemapped;

    private KeyTrace() {
    }

    private static final class Remapped {
        private final KeyEvent mOriginal;
        @Nullable
        private final KeyEvent mTranslated;
        private final int mActionLabelResId;

        private Remapped(KeyEvent original, @Nullable KeyEvent translated, int actionLabelResId) {
            mOriginal = original;
            mTranslated = translated;
            mActionLabelResId = actionLabelResId;
        }
    }

    /**
     * A press of a key, as a screen got it (see {@link #begin}). Its values are read at once: Android reuses the event's object
     * after the dispatch.
     */
    public static final class Press {
        private final int mKeyCode;
        private final int mDeviceId;
        private final long mDownTime;
        private final int mRepeatCount;
        @Nullable
        private final String mDeviceName;
        private final int mActionLabelResId;
        private final int mActsAsKeyCode;

        private Press(KeyEvent original, int actionLabelResId, int actsAsKeyCode) {
            mKeyCode = original.getKeyCode();
            mDeviceId = original.getDeviceId();
            mDownTime = original.getDownTime();
            mRepeatCount = original.getRepeatCount();
            InputDevice device = original.getDevice();
            mDeviceName = device != null ? device.getName() : null;
            mActionLabelResId = actionLabelResId;
            mActsAsKeyCode = actsAsKeyCode;
        }
    }

    private static final class Line {
        private final int mKeyCode;
        private final int mDeviceId;
        private final long mDownTime;
        private final String mDeviceName;
        private String mOutcome;
        private int mRepeats;

        private Line(Press press, String deviceName, String outcome) {
            mKeyCode = press.mKeyCode;
            mDeviceId = press.mDeviceId;
            mDownTime = press.mDownTime;
            mDeviceName = deviceName;
            mOutcome = outcome;
            mRepeats = press.mRepeatCount;
        }

        private boolean isSamePress(Press press) {
            return mKeyCode == press.mKeyCode && mDeviceId == press.mDeviceId && mDownTime == press.mDownTime;
        }
    }

    public static boolean isShown() {
        return sIsShown;
    }

    /**
     * On or off for every screen, until the app restarts: never saved, so it isn't left on
     */
    public static void setShown(boolean shown) {
        sIsShown = shown;
        sLines.clear();
        sRemapped = null;
        MotherActivity.updateKeyTraces();
    }

    /**
     * The key remapping did something with a key (see KeyTranslator#translate)
     *
     * @param translated the key it acts as, null when an action took it
     * @param actionLabelResId the name of the action, 0 for a key it acts as
     */
    static void onRemapped(KeyEvent original, @Nullable KeyEvent translated, int actionLabelResId) {
        if (!sIsShown) {
            return;
        }

        sRemapped = new Remapped(original, translated, actionLabelResId);
    }

    /**
     * A screen gets a key (see MotherActivity#dispatchKeyEvent): the press it is, with what the key remapping did with it before
     *
     * @param event as the screen got it: null when an action of the key remapping took it
     * @return null when the presses aren't shown, or for a release
     */
    @Nullable
    static Press begin(@Nullable KeyEvent event) {
        Remapped remapped = sRemapped;
        sRemapped = null;

        if (!sIsShown) {
            return null;
        }

        // The key remapping's own event (or none, for an action): the original is the press
        boolean isRemapped = remapped != null && remapped.mTranslated == event;
        KeyEvent original = isRemapped ? remapped.mOriginal : event;

        if (original == null || original.getAction() != KeyEvent.ACTION_DOWN) {
            return null;
        }

        return new Press(original, isRemapped ? remapped.mActionLabelResId : 0,
                isRemapped && event != null ? event.getKeyCode() : KeyEvent.KEYCODE_UNKNOWN);
    }

    /**
     * The screen's answer to a press (see {@link #begin}): it took the key, or passed it on to the system
     */
    static void end(Activity activity, @Nullable Press press, boolean isTaken) {
        if (press == null || !sIsShown) {
            return;
        }

        String outcome = getOutcome(activity, press, isTaken, false);
        Line last = sLines.isEmpty() ? null : sLines.get(0);
        Line line = null;

        if (last != null && last.isSamePress(press)) {
            // Held: the same line, its repeats counted. The same event again is a screen it was handed to (a notification
            // dialog passes the navigation keys on to the player, see AppDialogActivity#handleNavigation): the first line stays.
            if (press.mRepeatCount > last.mRepeats) {
                last.mRepeats = press.mRepeatCount;
                last.mOutcome = outcome;
                line = last;
            }
        } else {
            String deviceName = press.mDeviceName != null && !press.mDeviceName.isEmpty() ? press.mDeviceName
                    : activity.getString(R.string.key_tester_no_device);
            line = new Line(press, deviceName, outcome);
            sLines.add(0, line);

            while (sLines.size() > MAX_LINES) {
                sLines.remove(sLines.size() - 1);
            }
        }

        if (line != null && !isTaken) {
            checkFocusMoved(activity, press, line);
        }

        if (activity instanceof MotherActivity) {
            ((MotherActivity) activity).updateKeyTrace();
        }
    }

    /**
     * A screen took the key before the key remapping or its own dispatch got it (e.g. the end screen's cards, a dialog's
     * navigation)
     */
    public static void onTaken(Activity activity, @Nullable KeyEvent event) {
        if (!sIsShown) {
            return;
        }

        end(activity, begin(event), true);
    }

    /**
     * The lines to show, the newest first, e.g. "CHANNEL_UP · 166 · aml_keypad → Volume up (Key remapping)"
     */
    static List<String> getLines(Context context) {
        List<String> lines = new ArrayList<>();

        for (Line line : sLines) {
            String key = KeyDescriber.getKey(context, line.mKeyCode);

            if (line.mRepeats > 0) {
                key += KeyDescriber.SEPARATOR + context.getResources().getQuantityString(R.plurals.key_tester_held, line.mRepeats, line.mRepeats);
            }

            lines.add(context.getString(R.string.key_trace_line, key, line.mDeviceName, line.mOutcome));
        }

        return lines;
    }

    /**
     * An arrow key no view took: Android moves the focus with it once the screen's dispatch is over (ViewRootImpl), so the line
     * tells it then. Else it said "passed on to the system" for a key that moved the focus before the user's eyes.
     */
    private static void checkFocusMoved(Activity activity, Press press, Line line) {
        int keyCode = press.mActsAsKeyCode != KeyEvent.KEYCODE_UNKNOWN ? press.mActsAsKeyCode : press.mKeyCode;
        boolean isFocusKey = keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
                keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || keyCode == KeyEvent.KEYCODE_TAB;
        View decorView = activity.getWindow() != null ? activity.getWindow().peekDecorView() : null;

        if (!isFocusKey || decorView == null) {
            return;
        }

        View focusBefore = activity.getCurrentFocus();

        decorView.post(() -> {
            if (!sIsShown || !sLines.contains(line) || activity.isFinishing() || activity.getCurrentFocus() == focusBefore) {
                return;
            }

            line.mOutcome = getOutcome(activity, press, false, true);

            if (activity instanceof MotherActivity) {
                ((MotherActivity) activity).updateKeyTrace();
            }
        });
    }

    private static String getOutcome(Context context, Press press, boolean isTaken, boolean isFocusMoved) {
        if (press.mActionLabelResId != 0) {
            return context.getString(R.string.key_tester_remapped, context.getString(press.mActionLabelResId));
        }

        String taken = context.getString(isFocusMoved ? R.string.key_trace_focus_moved
                : isTaken ? R.string.key_trace_taken : R.string.key_trace_passed);

        if (press.mActsAsKeyCode == KeyEvent.KEYCODE_UNKNOWN) {
            return taken;
        }

        String actsAs = context.getString(R.string.key_tester_acts_as, KeyDescriber.getKeyNameOrCode(press.mActsAsKeyCode));

        return context.getString(R.string.key_trace_then, context.getString(R.string.key_tester_remapped, actsAs), taken);
    }
}
