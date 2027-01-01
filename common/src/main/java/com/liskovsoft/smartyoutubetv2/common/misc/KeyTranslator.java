package com.liskovsoft.smartyoutubetv2.common.misc;

import android.view.KeyEvent;

import androidx.annotation.Nullable;

import com.liskovsoft.sharedutils.mylogger.Log;
import com.liskovsoft.sharedutils.rx.RxHelper;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.AppDialogPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;

import java.util.HashMap;
import java.util.Map;

public abstract class KeyTranslator {
    private static final String TAG = KeyTranslator.class.getSimpleName();
    private final Map<Integer, Integer> mKeyMapping = new HashMap<>();
    private final Map<Integer, KeyAction> mActionMapping = new HashMap<>();
    private boolean mIsChecked;

    /**
     * What a key does instead of its own: an action with a name, so the key tester can tell it (see KeyDescriber)
     */
    public static final class KeyAction {
        private final int mLabelResId;
        private final Runnable mRunnable;

        public KeyAction(int labelResId, Runnable runnable) {
            mLabelResId = labelResId;
            mRunnable = runnable;
        }

        public int getLabelResId() {
            return mLabelResId;
        }

        public void run() {
            mRunnable.run();
        }
    }

    /**
     * What the key remapping does with a key (see {@link #describe})
     */
    public static final class Mapping {
        private final int mActionLabelResId;
        private final int mKeyCode;
        private final boolean mIsWhilePlaying;

        Mapping(int actionLabelResId, int keyCode, boolean isWhilePlaying) {
            mActionLabelResId = actionLabelResId;
            mKeyCode = keyCode;
            mIsWhilePlaying = isWhilePlaying;
        }

        /**
         * The name of the action it runs, 0 when the key acts as another
         */
        public int getActionLabelResId() {
            return mActionLabelResId;
        }

        /**
         * The key it acts as, KEYCODE_UNKNOWN for an action
         */
        public int getKeyCode() {
            return mKeyCode;
        }

        /**
         * Only while a video plays with the controls and dialogs hidden (see checkEvent)
         */
        public boolean isWhilePlaying() {
            return mIsWhilePlaying;
        }
    }

    /**
     * Before the action of a key runs
     */
    protected void onActionKey() {
    }

    /**
     * NOTE: 'sendKey' won't work with Android 13
     */
    public final boolean translateOld(KeyEvent event) {
        boolean handled = false;

        KeyAction action = mActionMapping.get(event.getKeyCode());
        if (action != null && checkEvent(event)) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                onActionKey();
                action.run();
            }
            handled = true;
        }

        if (!handled) {
            Integer newKeyCode = mKeyMapping.get(event.getKeyCode());
            KeyEvent newKeyEvent = translate(event, newKeyCode);
            if (newKeyEvent != event && checkEvent(event)) {
                RxHelper.runAsync(() -> Utils.sendKey(newKeyEvent));
                handled = true;
            }
        }

        return handled;
    }

    public final KeyEvent translate(KeyEvent event) {
        // A key the device gives no Android key code, as its scan code names it: else no mapping can match it (see ScanCodeKeys)
        event = ScanCodeKeys.read(event);

        KeyAction action = mActionMapping.get(event.getKeyCode());
        if (action != null && checkEvent(event)) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                onActionKey();
                action.run();
            }
            KeyTrace.onRemapped(event, null, action.getLabelResId());
            return null; // handled
        }

        Integer newKeyCode = mKeyMapping.get(event.getKeyCode());
        KeyEvent newKeyEvent = translate(event, newKeyCode);
        if (newKeyEvent != event && checkEvent(event)) {
            KeyTrace.onRemapped(event, newKeyEvent, 0);
            return newKeyEvent;
        }

        return event;
    }

    /**
     * What {@link #translate} does with the key, as the settings are now: its action first, else the key it acts as
     *
     * @return null when the key is left as it is
     */
    @Nullable
    public final Mapping describe(int keyCode) {
        boolean isWhilePlaying = isDpadKey(keyCode);
        KeyAction action = mActionMapping.get(keyCode);

        if (action != null) {
            return new Mapping(action.getLabelResId(), KeyEvent.KEYCODE_UNKNOWN, isWhilePlaying);
        }

        Integer newKeyCode = mKeyMapping.get(keyCode);

        if (newKeyCode != null) {
            return new Mapping(0, newKeyCode, isWhilePlaying);
        }

        return null;
    }

    private KeyEvent translate(KeyEvent origin, Integer newKeyCode) {
        if (newKeyCode == null) {
            return origin;
        }

        KeyEvent newKey = new KeyEvent(
                origin.getDownTime(),
                origin.getEventTime(),
                origin.getAction(),
                newKeyCode,
                origin.getRepeatCount(),
                origin.getMetaState(),
                origin.getDeviceId(),
                origin.getScanCode(),
                origin.getFlags(),
                origin.getSource()
        );

        Log.d(TAG, "Translating %s to %s", origin, newKey);

        return newKey;
    }

    private boolean checkEvent(KeyEvent event) {
        // Fix Volume binding when UI hide
        // A release ends the press decided here: the release of one taken before the remapping (e.g. by the modern player's arrow
        // keys, see ModernPlaybackActivity) goes on to the player, else its controller drops the next press (see
        // VideoPlayerGlue#isSingleKeyDown). Not by the down time: HDMI-CEC remotes give a release its own.
        if (event.getAction() == KeyEvent.ACTION_UP) {
            boolean isChecked = mIsChecked;
            mIsChecked = false;
            return isChecked;
        }

        mIsChecked = !isDpadKey(event.getKeyCode()) ||
                (PlaybackPresenter.instance(null).isPlaying() &&
                        !PlaybackPresenter.instance(null).isOverlayShown() &&
                        !AppDialogPresenter.instance(null).isDialogShown());

        return mIsChecked;
    }

    /**
     * Remapped only while a video plays with the controls and dialogs hidden: else they move the focus (see checkEvent)
     */
    private static boolean isDpadKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
                keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT;
    }

    protected abstract void initKeyMapping();
    protected abstract void initActionMapping();

    protected Map<Integer, Integer> getKeyMapping() {
        return mKeyMapping;
    }

    protected Map<Integer, KeyAction> getActionMapping() {
        return mActionMapping;
    }

    /**
     * The mappings as the settings are now. Run again as a screen comes back (see LeanbackActivity#onResume): a remapping
     * turned off goes with it, not only a new one comes, and one changed from an action to another key (e.g. Channel Up/Down
     * from Volume to Next/Previous) isn't left behind the new one, as actions are looked up first.
     */
    public void apply() {
        mKeyMapping.clear();
        mActionMapping.clear();
        initKeyMapping();
        initActionMapping();
    }
}
