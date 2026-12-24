package com.liskovsoft.smartyoutubetv2.tv.ui.keytester;

import android.os.Bundle;
import android.view.KeyEvent;

import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.smartyoutubetv2.tv.ui.common.LeanbackActivity;

/**
 * The key tester (see KeyTesterPresenter): it keeps every key, so none does anything here
 */
public class KeyTesterActivity extends LeanbackActivity {
    private KeyTesterFragment mFragment;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.fragment_key_tester);

        mFragment = (KeyTesterFragment) getSupportFragmentManager().findFragmentById(R.id.key_tester_fragment);
    }

    /**
     * Every key is the tester's, as it comes: before the key remapping (see LeanbackActivity#dispatchKeyEvent) and the
     * screen's own keys. Back twice in a row leaves (see KeyTesterPresenter#onKey).
     */
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        // A key like any other: the screen doesn't dim meanwhile (see MotherActivity#dispatchKeyEvent)
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            getScreensaverManager().enable();
        }

        if (mFragment != null && mFragment.onKey(event)) {
            finish();
        }

        return true;
    }

    @Override
    protected boolean isKeyTraceAllowed() {
        // It shows the keys itself: not the panel of Show key presses as well
        return false;
    }

    @Override
    protected boolean isScreenshotKeysAllowed() {
        // Back and Up are keys to test here: they come as they are
        return false;
    }
}
