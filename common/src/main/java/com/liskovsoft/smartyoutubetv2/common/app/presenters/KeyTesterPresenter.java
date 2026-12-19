package com.liskovsoft.smartyoutubetv2.common.app.presenters;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.SystemClock;
import android.view.KeyEvent;

import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.SettingsRows;
import com.liskovsoft.smartyoutubetv2.common.app.models.playback.ui.UiOptionItem;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.base.BasePresenter;
import com.liskovsoft.smartyoutubetv2.common.app.views.KeyTesterView;
import com.liskovsoft.smartyoutubetv2.common.misc.GlobalKeyTranslator;
import com.liskovsoft.smartyoutubetv2.common.misc.KeyDescriber;
import com.liskovsoft.smartyoutubetv2.common.misc.KeyTrace;
import com.liskovsoft.smartyoutubetv2.common.misc.KeyTranslator;
import com.liskovsoft.smartyoutubetv2.common.misc.PlayerKeyTranslator;
import com.liskovsoft.smartyoutubetv2.common.misc.ScanCodeKeys;

import java.util.ArrayList;
import java.util.List;

/**
 * Key remapping → Key tester (also in Debugging): each key pressed, on a screen that keeps every key, so none does anything
 * there. It tells what the key is (its name and code), where it came from (the input device, the remote's scan code, and a
 * remote, a gamepad, HDMI-CEC or software), and what the key remapping does with it in the player and elsewhere: from the
 * same tables the keys go through (see KeyTranslator#describe). A key with no Android key code is told as the app reads it from
 * its scan code, if it can (see ScanCodeKeys). A key the device takes before the app (e.g. Home) never shows
 * up: the screen says so. Back twice in a row leaves.
 */
public class KeyTesterPresenter extends BasePresenter<KeyTesterView> {
    public static final int MAX_ROWS = 4;
    // The second Back within it leaves
    private static final long EXIT_PRESS_MS = 2_000;
    @SuppressLint("StaticFieldLeak")
    private static KeyTesterPresenter sInstance;
    // The newest first
    private final List<Press> mPresses = new ArrayList<>();
    // The key remapping as it was set when the tester opened: for the player's screens, and for the others
    private KeyTranslator mPlayerTranslator;
    private KeyTranslator mGlobalTranslator;
    // When the last press was Back: 0 when it wasn't
    private long mExitPressMs;
    // Back pressed the second time: it leaves as it's released
    private boolean mIsLeaving;

    /**
     * A row of the tester, in words
     */
    public static final class Row {
        public final String key;
        public final String origin;
        public final String inPlayer;
        public final String elsewhere;

        private Row(String key, String origin, String inPlayer, String elsewhere) {
            this.key = key;
            this.origin = origin;
            this.inPlayer = inPlayer;
            this.elsewhere = elsewhere;
        }
    }

    /**
     * A press, in words as it came: Android reuses the event's object after the dispatch
     */
    private static final class Press {
        private final int mKeyCode;
        private final int mDeviceId;
        private final long mDownTime;
        private final String mKey;
        private final String mOrigin;
        private final String mInPlayer;
        private final String mElsewhere;
        private int mRepeats;

        private Press(Context context, KeyEvent event, KeyTranslator playerTranslator, KeyTranslator globalTranslator) {
            mKeyCode = event.getKeyCode();
            mDeviceId = event.getDeviceId();
            mDownTime = event.getDownTime();
            mOrigin = KeyDescriber.getOrigin(context, event);
            // A key the device gives no Android key code: the app reads it from its scan code, as the remapping gets it (see
            // ScanCodeKeys)
            int readKeyCode = ScanCodeKeys.getReadKeyCode(event);
            int keyCode = mKeyCode;

            if (readKeyCode != KeyEvent.KEYCODE_UNKNOWN) {
                keyCode = readKeyCode;
                mKey = KeyDescriber.getKey(context, mKeyCode) + KeyDescriber.SEPARATOR
                        + context.getString(R.string.key_tester_read_as, KeyDescriber.getKeyNameOrCode(readKeyCode));
            } else {
                mKey = KeyDescriber.getKey(context, mKeyCode);
            }

            if (keyCode == KeyEvent.KEYCODE_UNKNOWN) {
                // The device's key layout gives it no name, nor its scan code one: every key it doesn't know is the same key to apps
                mInPlayer = context.getString(R.string.key_tester_unknown);
                mElsewhere = context.getString(R.string.key_tester_unknown_remapping);
            } else {
                mInPlayer = context.getString(R.string.key_tester_in_player, describe(context, playerTranslator, keyCode));
                mElsewhere = context.getString(R.string.key_tester_elsewhere, describe(context, globalTranslator, keyCode));
            }
        }

        private boolean isSamePress(KeyEvent event) {
            return mKeyCode == event.getKeyCode() && mDeviceId == event.getDeviceId() && mDownTime == event.getDownTime();
        }
    }

    private KeyTesterPresenter(Context context) {
        super(context);
    }

    public static KeyTesterPresenter instance(Context context) {
        if (sInstance == null) {
            sInstance = new KeyTesterPresenter(context);
        }

        sInstance.setContext(context);

        return sInstance;
    }

    /**
     * The rows that open the tester and turn Show key presses on or off, in Key remapping and Debugging. Only appended:
     * nothing runs as they're made (see SettingsPanel).
     */
    public static void appendRows(Context context, SettingsRows rows) {
        rows.appendSingleButton(UiOptionItem.menu(UiOptionItem.from(context.getString(R.string.key_tester),
                context.getString(R.string.key_tester_desc),
                option -> instance(context).show())));

        rows.appendSingleSwitch(UiOptionItem.from(context.getString(R.string.key_trace),
                context.getString(R.string.key_trace_desc),
                option -> KeyTrace.setShown(option.isSelected()),
                KeyTrace.isShown()));
    }

    /**
     * Opens the tester, empty, with the key remapping as it's set now
     */
    public void show() {
        mPresses.clear();
        mExitPressMs = 0;
        mIsLeaving = false;
        mPlayerTranslator = null;
        mGlobalTranslator = null;

        // Still open (e.g. the activity is reused)
        if (getView() != null) {
            getView().update(getRows());
        }

        getViewManager().startView(KeyTesterView.class);
    }

    @Override
    public void onViewInitialized() {
        if (getView() != null) {
            getView().update(getRows());
        }
    }

    /**
     * A key the tester got, before anything else did (see KeyTesterActivity): a new row for a press, its repeats counted on
     * its row while it's held
     *
     * @return the screen closes: Back pressed twice in a row, as the second is released (else the release would be the next
     * screen's)
     */
    public boolean onKey(KeyEvent event) {
        // As the app reads it: a Back the device gives no key code leaves here too, as it goes back everywhere else (see ScanCodeKeys)
        boolean isExitKey = isExitKey(ScanCodeKeys.read(event).getKeyCode());

        if (event.getAction() == KeyEvent.ACTION_UP) {
            if (mIsLeaving && isExitKey) {
                mIsLeaving = false;
                mExitPressMs = 0;
                return !event.isCanceled();
            }

            return false;
        }

        if (event.getAction() != KeyEvent.ACTION_DOWN) {
            return false;
        }

        if (event.getRepeatCount() > 0) {
            Press last = mPresses.isEmpty() ? null : mPresses.get(0);

            if (last != null && last.isSamePress(event)) {
                last.mRepeats = event.getRepeatCount();
                updateView();
            }

            return false;
        }

        long nowMs = SystemClock.elapsedRealtime();

        if (isExitKey && mExitPressMs != 0 && nowMs - mExitPressMs <= EXIT_PRESS_MS) {
            mIsLeaving = true;
            return false;
        }

        mIsLeaving = false;
        mExitPressMs = isExitKey ? nowMs : 0;

        Context context = getContext();

        if (context == null) {
            return false;
        }

        initTranslators(context);
        mPresses.add(0, new Press(context, event, mPlayerTranslator, mGlobalTranslator));

        while (mPresses.size() > MAX_ROWS) {
            mPresses.remove(mPresses.size() - 1);
        }

        updateView();

        return false;
    }

    /**
     * Back, and the keys the app takes as Back (see GlobalKeyTranslator)
     */
    private static boolean isExitKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE || keyCode == KeyEvent.KEYCODE_BUTTON_B;
    }

    /**
     * The same tables as the screens': the player's (see PlaybackActivity), and the others' (e.g. Home). Of the application:
     * they're kept while the tester is open, never run.
     */
    private void initTranslators(Context context) {
        Context appContext = context.getApplicationContext() != null ? context.getApplicationContext() : context;

        if (mPlayerTranslator == null) {
            mPlayerTranslator = new PlayerKeyTranslator(appContext);
            mPlayerTranslator.apply();
        }

        if (mGlobalTranslator == null) {
            mGlobalTranslator = new GlobalKeyTranslator(appContext);
            mGlobalTranslator.apply();
        }
    }

    /**
     * E.g. "Volume up (Key remapping)", "Volume up (Key remapping), while a video plays with the controls hidden" for a D-pad
     * key, "no remapping"
     */
    private static String describe(Context context, KeyTranslator translator, int keyCode) {
        KeyTranslator.Mapping mapping = translator.describe(keyCode);

        if (mapping == null) {
            return context.getString(R.string.key_tester_no_remapping);
        }

        String remapped = context.getString(R.string.key_tester_remapped, KeyDescriber.getMappingName(context, mapping));

        return mapping.isWhilePlaying() ? context.getString(R.string.key_tester_while_playing, remapped) : remapped;
    }

    private void updateView() {
        if (getView() != null) {
            getView().update(getRows());
        }
    }

    private List<Row> getRows() {
        Context context = getContext();
        List<Row> rows = new ArrayList<>();

        for (Press press : mPresses) {
            String key = press.mKey;

            if (press.mRepeats > 0 && context != null) {
                key += KeyDescriber.SEPARATOR + context.getResources().getQuantityString(R.plurals.key_tester_held, press.mRepeats, press.mRepeats);
            }

            rows.add(new Row(key, press.mOrigin, press.mInPlayer, press.mElsewhere));
        }

        return rows;
    }
}
