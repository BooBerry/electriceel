package com.liskovsoft.smartyoutubetv2.tv.ui.settingscards;

import android.content.Context;

import com.liskovsoft.smartyoutubetv2.common.prefs.GeneralData;
import com.liskovsoft.smartyoutubetv2.common.utils.SimpleEditDialog;
import com.liskovsoft.smartyoutubetv2.common.utils.Utils;
import com.liskovsoft.smartyoutubetv2.tv.R;

/**
 * The settings password (General settings), asked the same on every settings screen: before each card of the Settings section,
 * and each setting the settings search opens (child mode is turned off in the settings)
 */
public final class SettingsPassword {
    private SettingsPassword() {
    }

    /**
     * Runs it once the settings password is typed in, right away when there's none
     */
    public static void run(Context context, Runnable open) {
        String password = GeneralData.instance(context).getSettingsPassword();

        if (password == null) {
            open.run();
            return;
        }

        SimpleEditDialog.showPassword(
                context,
                context.getString(R.string.enter_settings_password),
                null,
                newValue -> {
                    if (Utils.passwordMatch(password, newValue)) {
                        open.run();
                        return true;
                    }
                    return false;
                });
    }
}
