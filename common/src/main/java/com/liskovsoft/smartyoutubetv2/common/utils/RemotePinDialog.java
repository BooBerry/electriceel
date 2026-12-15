package com.liskovsoft.smartyoutubetv2.common.utils;

import android.content.Context;
import android.text.method.PasswordTransformationMethod;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import androidx.annotation.VisibleForTesting;
import androidx.appcompat.app.AlertDialog;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.misc.Skins;

/**
 * A password typed with the remote's arrow keys, as the Fire TV's PIN is: nothing but a dot per press shows on the screen, so a
 * watcher can't read it (the on-screen keyboard's highlight moves with every letter).
 * <p>
 * Up, down, left and right (and the number keys) add to the PIN, OK sends it, Back takes the last press back (Back on an empty PIN
 * closes the dialog). The PIN is kept as an ordinary password text, prefixed with {@link #PREFIX}, so the stored value and the
 * matching stay the same as the keyboard's.
 * <p>
 * It's the keyboard's password prompt ({@link SimpleEditDialog#showPassword}): its layout, its look and its buttons, the field
 * showing a dot per press and taking no keyboard.
 */
public class RemotePinDialog {
    /**
     * What a stored PIN starts with, telling it from a keyboard password
     */
    @VisibleForTesting
    static final String PREFIX = "pin:";
    /**
     * Presses a new PIN needs at least: four keys make a short PIN
     */
    @VisibleForTesting
    static final int MIN_LENGTH = 6;
    private static final int MAX_LENGTH = 32;
    /**
     * What the field holds per press. It's shown masked; the system's "show the last character typed" shows this one, never the key.
     */
    private static final char PRESS = '•';

    private RemotePinDialog() {
    }

    public static boolean isPin(String password) {
        return password != null && password.startsWith(PREFIX);
    }

    /**
     * The symbol of a key, or 0 for one that's not part of a PIN
     */
    @VisibleForTesting
    static char symbolOf(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
                return 'U';
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return 'D';
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return 'L';
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return 'R';
            default:
                if (keyCode >= KeyEvent.KEYCODE_0 && keyCode <= KeyEvent.KEYCODE_9) {
                    return (char) ('0' + keyCode - KeyEvent.KEYCODE_0);
                }
                return 0;
        }
    }

    /**
     * @param isNew a PIN being set: it needs {@link #MIN_LENGTH} presses. Not a check of a PIN set before, whatever its length.
     * @param onChange gets the PIN as a password text; false keeps the dialog open with the PIN cleared
     * @param onDismiss once it's closed, null for nothing
     */
    public static void show(Context context, String dialogTitle, boolean isNew, SimpleEditDialog.OnChange onChange, Runnable onDismiss) {
        DialogLook look = Skins.getTraits().getDialogLook(context);
        AlertDialog.Builder builder = new AlertDialog.Builder(context, look != null ? look.getTheme() : R.style.AppDialog);
        View content = LayoutInflater.from(context).inflate(R.layout.simple_edit_dialog, null);

        EditText field = content.findViewById(R.id.simple_edit_value);
        // No keyboard and no typing: the presses are the dialog's (below). Keeps the focus, so it's drawn as the prompt's field.
        field.setKeyListener(null);
        field.setFocusable(true);
        field.setShowSoftInputOnFocus(false);
        field.setCursorVisible(false);
        field.setLongClickable(false);
        field.setTransformationMethod(PasswordTransformationMethod.getInstance());
        field.setHint(R.string.remote_pin_hint);

        StringBuilder pin = new StringBuilder();
        // The Back press taken back as a press: its release is the dialog's too, or it would close it
        boolean[] isBackTaken = {false};

        AlertDialog dialog = builder
                .setTitle(dialogTitle)
                .setView(content)
                .setPositiveButton(android.R.string.ok, (d, which) -> { })
                .setNegativeButton(android.R.string.cancel, (d, which) -> { })
                .create();

        if (onDismiss != null) {
            dialog.setOnDismissListener(d -> onDismiss.run());
        }

        Runnable submit = () -> {
            if (pin.length() == 0 || (isNew && pin.length() < MIN_LENGTH)) {
                if (pin.length() > 0) {
                    MessageHelpers.showMessage(context,
                            context.getResources().getQuantityString(R.plurals.remote_pin_too_short, MIN_LENGTH, MIN_LENGTH));
                }
                return;
            }

            if (onChange.onChange(PREFIX + pin)) {
                dialog.dismiss();
            } else {
                pin.setLength(0);
                showPresses(field, 0);
            }
        };

        dialog.setOnKeyListener((d, keyCode, event) -> {
            boolean isDown = event.getAction() == KeyEvent.ACTION_DOWN;

            if (keyCode == KeyEvent.KEYCODE_BACK) {
                // A press taken back; Back on an empty PIN closes the dialog as usual
                if (isDown) {
                    if (pin.length() == 0) {
                        isBackTaken[0] = false;
                        return false;
                    }
                    isBackTaken[0] = true;
                    if (event.getRepeatCount() == 0) {
                        pin.setLength(pin.length() - 1);
                        showPresses(field, pin.length());
                    }
                    return true;
                }
                return isBackTaken[0];
            }

            if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                if (isDown && event.getRepeatCount() == 0) {
                    submit.run();
                }
                return true;
            }

            char symbol = symbolOf(keyCode);

            if (symbol == 0) {
                return false;
            }

            if (isDown && event.getRepeatCount() == 0 && pin.length() < MAX_LENGTH) {
                pin.append(symbol);
                showPresses(field, pin.length());
            }

            return true;
        });

        try {
            dialog.show();
        } catch (RuntimeException e) {
            // BadTokenException: Unable to add window -- token null is not for an application
            e.printStackTrace();
            MessageHelpers.showMessage(context, e.getMessage());
            return;
        }

        // The buttons of a touch screen or a mouse: the arrow keys never reach them
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> submit.run());
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(view -> dialog.dismiss());

        if (look != null) {
            look.apply(dialog, (ViewGroup) content);
        }
    }

    private static void showPresses(EditText field, int count) {
        StringBuilder presses = new StringBuilder();
        for (int i = 0; i < count; i++) {
            presses.append(PRESS);
        }
        field.setText(presses);
    }
}
