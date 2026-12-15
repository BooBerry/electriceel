package com.liskovsoft.smartyoutubetv2.common.utils;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import androidx.appcompat.app.AlertDialog;
import com.liskovsoft.sharedutils.helpers.MessageHelpers;
import com.liskovsoft.smartyoutubetv2.common.R;
import com.liskovsoft.smartyoutubetv2.common.misc.Skins;

/**
 * The password prompts of the app: typed on the keyboard, or with the remote's arrow keys (see {@link RemotePinDialog}), which
 * keeps it from a watcher of the screen.
 */
public class PasswordDialog {
    private PasswordDialog() {
    }

    /**
     * Asks for the password in the style it was set with
     *
     * @param stored what was saved, null when there's nothing to check against (a new password)
     */
    public static void showCheck(Context context, String title, String stored, SimpleEditDialog.OnChange onChange, Runnable onDismiss) {
        if (RemotePinDialog.isPin(stored)) {
            RemotePinDialog.show(context, title, false, onChange, onDismiss);
        } else {
            SimpleEditDialog.showPassword(context, title, null, onChange, onDismiss);
        }
    }

    public static void showCheck(Context context, String title, String stored, SimpleEditDialog.OnChange onChange) {
        showCheck(context, title, stored, onChange, null);
    }

    /**
     * Asks which way the new password is entered, then for it. The question is the password prompt itself (its title, look and
     * buttons), the two ways in the place of its field.
     */
    public static void showNew(Context context, String title, SimpleEditDialog.OnChange onChange) {
        DialogLook look = Skins.getTraits().getDialogLook(context);
        AlertDialog.Builder builder = new AlertDialog.Builder(context, look != null ? look.getTheme() : R.style.AppDialog);
        View content = LayoutInflater.from(context).inflate(R.layout.password_style_dialog, null);

        AlertDialog dialog = builder
                .setTitle(title)
                .setView(content)
                .setNegativeButton(android.R.string.cancel, (d, which) -> { })
                .create();

        // A way picked goes on to its prompt at once
        content.findViewById(R.id.password_style_keyboard).setOnClickListener(view -> {
            dialog.dismiss();
            SimpleEditDialog.showPassword(context, title, null, onChange);
        });
        content.findViewById(R.id.password_style_remote).setOnClickListener(view -> {
            dialog.dismiss();
            RemotePinDialog.show(context, title, true, onChange, null);
        });

        try {
            dialog.show();
        } catch (RuntimeException e) {
            // BadTokenException: Unable to add window -- token null is not for an application
            e.printStackTrace();
            MessageHelpers.showMessage(context, e.getMessage());
            return;
        }

        if (look != null) {
            look.apply(dialog, (ViewGroup) content);
        }

        // On the first way, as the prompt opens on its field: nothing has the focus otherwise, and the first press would only give it
        content.findViewById(R.id.password_style_keyboard).requestFocus();
    }
}
