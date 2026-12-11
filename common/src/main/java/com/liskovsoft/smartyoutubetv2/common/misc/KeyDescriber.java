package com.liskovsoft.smartyoutubetv2.common.misc;

import android.content.Context;
import android.text.TextUtils;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;

import androidx.annotation.Nullable;

import com.liskovsoft.smartyoutubetv2.common.R;

import java.util.ArrayList;
import java.util.List;

/**
 * A key in words: what it is, where it came from and what the key remapping does with it (see KeyTesterPresenter, KeyTrace)
 */
public final class KeyDescriber {
    private static final String KEYCODE_PREFIX = "KEYCODE_";
    public static final String SEPARATOR = " · ";

    private KeyDescriber() {
    }

    /**
     * E.g. "CHANNEL_UP", "UNKNOWN" for key code 0
     *
     * @return null for a key code Android has no name for (e.g. a vendor's own)
     */
    @Nullable
    public static String getKeyName(int keyCode) {
        String name = KeyEvent.keyCodeToString(keyCode);

        return name != null && name.startsWith(KEYCODE_PREFIX) ? name.substring(KEYCODE_PREFIX.length()) : null;
    }

    /**
     * E.g. "CHANNEL_UP", the number for a key code Android has no name for
     */
    public static String getKeyNameOrCode(int keyCode) {
        String name = getKeyName(keyCode);

        return name != null ? name : String.valueOf(keyCode);
    }

    /**
     * E.g. "CHANNEL_UP · 166", "402 · no Android name"
     */
    public static String getKey(Context context, int keyCode) {
        String name = getKeyName(keyCode);

        return name != null ? name + SEPARATOR + keyCode : keyCode + SEPARATOR + context.getString(R.string.key_tester_no_name);
    }

    /**
     * The input device's name, e.g. "aml_keypad", "SHIELD Remote"
     */
    public static String getDeviceName(Context context, KeyEvent event) {
        InputDevice device = event.getDevice();
        String name = device != null ? device.getName() : null;

        return !TextUtils.isEmpty(name) ? name : context.getString(R.string.key_tester_no_device);
    }

    /**
     * Where the key came from, e.g. "aml_keypad · scan code 402 · remote or keyboard". The scan code is the remote's own
     * number for the key, before the device's key layout names it: left out when there's none (e.g. sent by software).
     */
    public static String getOrigin(Context context, KeyEvent event) {
        List<String> parts = new ArrayList<>();
        parts.add(getDeviceName(context, event));

        if (event.getScanCode() != 0) {
            parts.add(context.getString(R.string.key_tester_scan_code, event.getScanCode()));
        }

        parts.add(context.getString(getSourceResId(event)));

        return TextUtils.join(SEPARATOR, parts);
    }

    /**
     * HDMI-CEC first (the keys of the TV's remote): Android sends them from a virtual device too
     */
    private static int getSourceResId(KeyEvent event) {
        int source = event.getSource();

        if ((source & InputDevice.SOURCE_HDMI) == InputDevice.SOURCE_HDMI) {
            return R.string.key_tester_source_hdmi;
        }

        InputDevice device = event.getDevice();

        if (event.getDeviceId() == KeyCharacterMap.VIRTUAL_KEYBOARD || (device != null && device.isVirtual())) {
            return R.string.key_tester_source_software;
        }

        if ((source & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                || (source & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK) {
            return R.string.key_tester_source_gamepad;
        }

        return R.string.key_tester_source_remote;
    }

    /**
     * What the key remapping does with a key (see KeyTranslator#describe), e.g. "Volume up", "acts as MEDIA_NEXT"
     */
    public static String getMappingName(Context context, KeyTranslator.Mapping mapping) {
        return mapping.getActionLabelResId() != 0 ? context.getString(mapping.getActionLabelResId())
                : context.getString(R.string.key_tester_acts_as, getKeyNameOrCode(mapping.getKeyCode()));
    }
}
