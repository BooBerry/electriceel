package com.liskovsoft.smartyoutubetv2.tv.ui.dialogs;

import android.os.Bundle;

import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;
import com.liskovsoft.smartyoutubetv2.common.autoframerate.ModeSyncManager;

// Android 8 fallback
public class AppDialogActivityOpaque extends AppDialogActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // FIX: opaque, it covers the screen below and its window decides the display mode: asking for none, it took the display out of
        // the mode kept after the player (see ModeSyncManager#keepMode). Not over the player: its mode is the AFR's.
        if (PlaybackPresenter.instance(this).getView() == null) {
            ModeSyncManager.instance().register(this);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ModeSyncManager.instance().unregister(this);
    }
}
