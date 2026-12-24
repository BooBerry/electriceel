package com.liskovsoft.smartyoutubetv2.common.misc;

import android.view.InputDevice;
import android.view.KeyEvent;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

/**
 * A key the device gives no Android key code, read from its scan code (see ScanCodeKeys). #161: a CM311-1A-YST (aml-keypad) sends
 * Channel Up/Down as scan codes 402/403 with no key code.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ScanCodeKeysTest {
    private static final int DEVICE_ID = 7;
    private static final long DOWN_TIME = 1_000;
    // A vendor's own key code, past Android's last
    private static final int VENDOR_KEY_CODE = KeyEvent.getMaxKeyCode() + 100;

    @Test
    public void cm311ChannelKeys_readAsChannelUpDown() {
        KeyEvent up = ScanCodeKeys.read(key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_UNKNOWN, 402));
        KeyEvent down = ScanCodeKeys.read(key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_UNKNOWN, 403));

        assertEquals(KeyEvent.KEYCODE_CHANNEL_UP, up.getKeyCode());
        assertEquals(KeyEvent.KEYCODE_CHANNEL_DOWN, down.getKeyCode());
    }

    /**
     * The same press: its action, scan code, device, source and times. The release too, so a press decided as it went down ends.
     */
    @Test
    public void readKey_keepsThePress() {
        KeyEvent event = key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_UNKNOWN, 402);
        KeyEvent read = ScanCodeKeys.read(event);

        assertEquals(KeyEvent.KEYCODE_CHANNEL_UP, read.getKeyCode());
        assertEquals(KeyEvent.ACTION_UP, read.getAction());
        assertEquals(402, read.getScanCode());
        assertEquals(DEVICE_ID, read.getDeviceId());
        assertEquals(DOWN_TIME, read.getDownTime());
        assertEquals(event.getEventTime(), read.getEventTime());
        assertEquals(InputDevice.SOURCE_KEYBOARD, read.getSource());
    }

    @Test
    public void vendorKeyCode_readFromScanCode() {
        assertEquals(KeyEvent.KEYCODE_CHANNEL_DOWN, ScanCodeKeys.read(key(KeyEvent.ACTION_DOWN, VENDOR_KEY_CODE, 403)).getKeyCode());
    }

    /**
     * The device named it: whatever its scan code, it stays the key it is
     */
    @Test
    public void namedKey_keptAsItIs() {
        KeyEvent event = key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP, 402);

        assertSame(event, ScanCodeKeys.read(event));
        assertEquals(KeyEvent.KEYCODE_UNKNOWN, ScanCodeKeys.getReadKeyCode(event));
    }

    @Test
    public void unknownScanCode_keptAsItIs() {
        KeyEvent unlisted = key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_UNKNOWN, 999);
        // Sent by software: no scan code
        KeyEvent none = key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_UNKNOWN, 0);

        assertSame(unlisted, ScanCodeKeys.read(unlisted));
        assertSame(none, ScanCodeKeys.read(none));
        assertEquals(KeyEvent.KEYCODE_UNKNOWN, ScanCodeKeys.getReadKeyCode(unlisted));
    }

    /**
     * Home and Power: no app gets them, so none is read as them
     */
    @Test
    public void systemKeys_notRead() {
        assertEquals(KeyEvent.KEYCODE_UNKNOWN, ScanCodeKeys.getKeyCode(102)); // KEY_HOME, MOVE_HOME in Generic.kl
        assertEquals(KeyEvent.KEYCODE_UNKNOWN, ScanCodeKeys.getKeyCode(116)); // KEY_POWER
        assertEquals(KeyEvent.KEYCODE_UNKNOWN, ScanCodeKeys.getKeyCode(172)); // KEY_HOMEPAGE
    }

    /**
     * As frameworks/base/data/keyboards/Generic.kl names them
     */
    @Test
    public void remoteKeys_asGenericKl() {
        assertEquals(KeyEvent.KEYCODE_DPAD_UP, ScanCodeKeys.getKeyCode(103));
        assertEquals(KeyEvent.KEYCODE_DPAD_CENTER, ScanCodeKeys.getKeyCode(353));
        assertEquals(KeyEvent.KEYCODE_PAGE_UP, ScanCodeKeys.getKeyCode(104));
        assertEquals(KeyEvent.KEYCODE_PAGE_DOWN, ScanCodeKeys.getKeyCode(109));
        assertEquals(KeyEvent.KEYCODE_MEDIA_NEXT, ScanCodeKeys.getKeyCode(163));
        assertEquals(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, ScanCodeKeys.getKeyCode(164));
        assertEquals(KeyEvent.KEYCODE_MEDIA_STOP, ScanCodeKeys.getKeyCode(166));
        assertEquals(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, ScanCodeKeys.getKeyCode(208));
        assertEquals(KeyEvent.KEYCODE_0, ScanCodeKeys.getKeyCode(11));
        assertEquals(KeyEvent.KEYCODE_9, ScanCodeKeys.getKeyCode(10));
        assertEquals(KeyEvent.KEYCODE_PROG_RED, ScanCodeKeys.getKeyCode(398));
        assertEquals(KeyEvent.KEYCODE_LAST_CHANNEL, ScanCodeKeys.getKeyCode(405));
    }

    /**
     * The key remapping matches the key as read: Channel Up/Down's action runs for the CM311's nameless key, which no mapping
     * could match before
     */
    @Test
    public void translator_remapsReadKey() {
        AtomicInteger runs = new AtomicInteger();
        KeyTranslator translator = new KeyTranslator() {
            @Override
            protected void initKeyMapping() {
                getKeyMapping().put(KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS);
            }

            @Override
            protected void initActionMapping() {
                getActionMapping().put(KeyEvent.KEYCODE_CHANNEL_UP, new KeyAction(0, runs::incrementAndGet));
            }
        };
        translator.apply();

        // An action takes the key
        assertNull(translator.translate(key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_UNKNOWN, 402)));
        assertNull(translator.translate(key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_UNKNOWN, 402)));
        assertEquals(1, runs.get());

        KeyEvent previous = translator.translate(key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_UNKNOWN, 403));
        assertNotNull(previous);
        assertEquals(KeyEvent.KEYCODE_MEDIA_PREVIOUS, previous.getKeyCode());

        // No mapping for it: on as the key it was read as
        KeyEvent guide = translator.translate(key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_UNKNOWN, 362));
        assertNotNull(guide);
        assertEquals(KeyEvent.KEYCODE_GUIDE, guide.getKeyCode());
    }

    private static KeyEvent key(int action, int keyCode, int scanCode) {
        return new KeyEvent(DOWN_TIME, DOWN_TIME + 50, action, keyCode, 0, 0, DEVICE_ID, scanCode, 0, InputDevice.SOURCE_KEYBOARD);
    }
}
