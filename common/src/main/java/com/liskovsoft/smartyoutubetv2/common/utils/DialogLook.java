package com.liskovsoft.smartyoutubetv2.common.utils;

import android.view.ViewGroup;

import androidx.annotation.StyleRes;
import androidx.appcompat.app.AlertDialog;

/**
 * How the app's own dialogs look (an alert over a layout of fields: SimpleEditDialog, WebProxyDialog) in place of AppDialog's
 * flat panel: the skin's (see SkinTraits#getDialogLook), or a screen's of its own (e.g. the custom theme editor's, in the colors of
 * the theme edited). What they do is as in any other: only their views change.
 */
public interface DialogLook {
    /**
     * Its theme, in place of AppDialog's (whose panel color is the background of every view in it)
     */
    @StyleRes
    int getTheme();

    /**
     * Once it's shown, before it's drawn: its window, its buttons and the views of its layout (the fields, the choices, the texts)
     *
     * @param content its layout, under the title: views can be added to it
     */
    void apply(AlertDialog dialog, ViewGroup content);
}
