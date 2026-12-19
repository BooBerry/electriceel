package com.liskovsoft.smartyoutubetv2.common.misc;

import android.view.KeyEvent;

import androidx.annotation.Nullable;

/**
 * A key the device's key layout gives no Android key code, read from its scan code: the Linux key code its driver sent, named as
 * Android's own key layout names it (frameworks/base/data/keyboards/Generic.kl). Only the keys of a remote: not Home or Power,
 * which no app gets. A key with an Android key code is left as it is, whatever its scan code.<br/>
 * #161: a CM311-1A-YST (aml-keypad) sends Channel Up/Down as scan codes 402/403 (KEY_CHANNELUP/KEY_CHANNELDOWN) with no key
 * code, as its own key layout leaves them out: no key remapping could match them (see KeyTranslator#translate).
 */
public final class ScanCodeKeys {
    private ScanCodeKeys() {
    }

    /**
     * The key code the app reads the key as, from its scan code (see {@link #getKeyCode(int)})
     *
     * @return KEYCODE_UNKNOWN when the key has an Android key code (it's read as it is), or when its scan code isn't a remote's
     * key Generic.kl names
     */
    public static int getReadKeyCode(@Nullable KeyEvent event) {
        if (event == null || !hasNoName(event.getKeyCode())) {
            return KeyEvent.KEYCODE_UNKNOWN;
        }

        return getKeyCode(event.getScanCode());
    }

    /**
     * The key as the app reads it: itself, or for a key the device gives no Android key code, the same press with the key code
     * its scan code names (see {@link #getReadKeyCode}). Its scan code, device and times are kept.
     */
    public static KeyEvent read(KeyEvent event) {
        int keyCode = getReadKeyCode(event);

        if (keyCode == KeyEvent.KEYCODE_UNKNOWN) {
            return event;
        }

        return new KeyEvent(
                event.getDownTime(),
                event.getEventTime(),
                event.getAction(),
                keyCode,
                event.getRepeatCount(),
                event.getMetaState(),
                event.getDeviceId(),
                event.getScanCode(),
                event.getFlags(),
                event.getSource()
        );
    }

    /**
     * Android has no name for it: the unknown key, or a vendor's own key code past Android's last (see KeyDescriber#getKeyName,
     * which names every one up to it)
     */
    private static boolean hasNoName(int keyCode) {
        return keyCode <= KeyEvent.KEYCODE_UNKNOWN || keyCode > KeyEvent.getMaxKeyCode();
    }

    /**
     * A remote's key, as Generic.kl names its Linux key code
     *
     * @return KEYCODE_UNKNOWN for one it doesn't name, or that isn't a remote's
     */
    public static int getKeyCode(int scanCode) {
        switch (scanCode) {
            case 1: // KEY_ESC
                return KeyEvent.KEYCODE_ESCAPE;
            case 2: // KEY_1
                return KeyEvent.KEYCODE_1;
            case 3:
                return KeyEvent.KEYCODE_2;
            case 4:
                return KeyEvent.KEYCODE_3;
            case 5:
                return KeyEvent.KEYCODE_4;
            case 6:
                return KeyEvent.KEYCODE_5;
            case 7:
                return KeyEvent.KEYCODE_6;
            case 8:
                return KeyEvent.KEYCODE_7;
            case 9:
                return KeyEvent.KEYCODE_8;
            case 10: // KEY_9
                return KeyEvent.KEYCODE_9;
            case 11: // KEY_0
                return KeyEvent.KEYCODE_0;
            case 28: // KEY_ENTER
                return KeyEvent.KEYCODE_ENTER;
            case 103: // KEY_UP
                return KeyEvent.KEYCODE_DPAD_UP;
            case 104: // KEY_PAGEUP
                return KeyEvent.KEYCODE_PAGE_UP;
            case 105: // KEY_LEFT
                return KeyEvent.KEYCODE_DPAD_LEFT;
            case 106: // KEY_RIGHT
                return KeyEvent.KEYCODE_DPAD_RIGHT;
            case 108: // KEY_DOWN
                return KeyEvent.KEYCODE_DPAD_DOWN;
            case 109: // KEY_PAGEDOWN
                return KeyEvent.KEYCODE_PAGE_DOWN;
            case 113: // KEY_MUTE
                return KeyEvent.KEYCODE_VOLUME_MUTE;
            case 114: // KEY_VOLUMEDOWN
                return KeyEvent.KEYCODE_VOLUME_DOWN;
            case 115: // KEY_VOLUMEUP
                return KeyEvent.KEYCODE_VOLUME_UP;
            case 128: // KEY_STOP
            case 166: // KEY_STOPCD
                return KeyEvent.KEYCODE_MEDIA_STOP;
            case 139: // KEY_MENU
                return KeyEvent.KEYCODE_MENU;
            case 158: // KEY_BACK
                return KeyEvent.KEYCODE_BACK;
            case 163: // KEY_NEXTSONG
                return KeyEvent.KEYCODE_MEDIA_NEXT;
            case 164: // KEY_PLAYPAUSE
                return KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
            case 165: // KEY_PREVIOUSSONG
                return KeyEvent.KEYCODE_MEDIA_PREVIOUS;
            case 167: // KEY_RECORD
                return KeyEvent.KEYCODE_MEDIA_RECORD;
            case 168: // KEY_REWIND
                return KeyEvent.KEYCODE_MEDIA_REWIND;
            case 200: // KEY_PLAYCD
            case 207: // KEY_PLAY
                return KeyEvent.KEYCODE_MEDIA_PLAY;
            case 201: // KEY_PAUSECD
                return KeyEvent.KEYCODE_MEDIA_PAUSE;
            case 208: // KEY_FASTFORWARD
                return KeyEvent.KEYCODE_MEDIA_FAST_FORWARD;
            case 217: // KEY_SEARCH
                return KeyEvent.KEYCODE_SEARCH;
            case 353: // KEY_SELECT
                return KeyEvent.KEYCODE_DPAD_CENTER;
            case 362: // KEY_PROGRAM
                return KeyEvent.KEYCODE_GUIDE;
            case 370: // KEY_SUBTITLE
                return KeyEvent.KEYCODE_CAPTIONS;
            case 398: // KEY_RED
                return KeyEvent.KEYCODE_PROG_RED;
            case 399: // KEY_GREEN
                return KeyEvent.KEYCODE_PROG_GREEN;
            case 400: // KEY_YELLOW
                return KeyEvent.KEYCODE_PROG_YELLOW;
            case 401: // KEY_BLUE
                return KeyEvent.KEYCODE_PROG_BLUE;
            case 402: // KEY_CHANNELUP
                return KeyEvent.KEYCODE_CHANNEL_UP;
            case 403: // KEY_CHANNELDOWN
                return KeyEvent.KEYCODE_CHANNEL_DOWN;
            case 405: // KEY_LAST
                return KeyEvent.KEYCODE_LAST_CHANNEL;
            default:
                return KeyEvent.KEYCODE_UNKNOWN;
        }
    }
}
